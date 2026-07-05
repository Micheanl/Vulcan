package com.micheanl.vulcan.client.vulkan.cull;

import com.micheanl.vulcan.Vulcan;
import com.micheanl.vulcan.client.vulkan.IndirectDraws;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.CommandEncoderBackend;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.vulkan.KHRPushDescriptor;
import org.lwjgl.vulkan.KHRSynchronization2;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkBufferCreateInfo;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDependencyInfo;
import org.lwjgl.vulkan.VkDescriptorBufferInfo;
import org.lwjgl.vulkan.VkDrawIndexedIndirectCommand;
import org.lwjgl.vulkan.VkMemoryBarrier2;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

public final class GpuCull {
	private static final String MODE_PROPERTY = "vulcan.gpucull";
	private static final String MODE_COPY = "copy";
	private static final String MODE_CULL = "cull";
	private static final int SHADER_MODE_OFF = -1;
	private static final int SHADER_MODE_COPY = 0;
	private static final int SHADER_MODE_CULL = 1;
	private static final int MODE = parseMode();

	private static final int MAX_COMMANDS = 1 << 16;
	private static final int MAX_REGIONS = 1024;
	private static final int ARENA_CAPACITY = 1 << 17;
	static final int FRAMES = 2;
	private static final int COMMAND_STRIDE = VkDrawIndexedIndirectCommand.SIZEOF;
	private static final int COUNT_STRIDE = 256;
	private static final int REGION_STRIDE = 32;
	private static final int REGION_META_OFFSET = 16;
	private static final int WORKGROUP_SIZE = 128;
	private static final int PLANE_COUNT = 6;

	private static final long STAGE_TRANSFER = 0x1000L;
	private static final long STAGE_COMPUTE = 0x800L;
	private static final long STAGE_DRAW_INDIRECT = 0x2L;
	private static final long ACCESS_TRANSFER_WRITE = 0x1000L;
	private static final long ACCESS_SHADER_STORAGE_READ = 0x100000000L;
	private static final long ACCESS_SHADER_STORAGE_WRITE = 0x200000000L;
	private static final long ACCESS_INDIRECT_COMMAND_READ = 0x1L;

	private record Raw(long vkBuffer, long allocation, long hostPtr, RawGpuBuffer gpu) {
	}

	private static final Raw[] outputs = new Raw[FRAMES];
	private static final Raw[] counts = new Raw[FRAMES];
	private static final Raw[] regions = new Raw[FRAMES];
	private static final LongArrayList[] deferred = new LongArrayList[FRAMES];
	private static Raw inCommands;
	private static Raw inBounds;
	private static CullArena arena;
	private static boolean ready;

	static {
		for (int i = 0; i < FRAMES; i++) {
			deferred[i] = new LongArrayList();
		}
	}

	private static boolean failed;
	private static int frame;
	private static long commandCursor;
	private static int regionCursor;
	private static long passCommandStart;
	private static int passRegionStart;
	private static boolean frameBegun;

	private GpuCull() {
	}

	public static boolean active() {
		return MODE != SHADER_MODE_OFF && !failed && CullPipeline.get() != null && IndirectDraws.supported();
	}

	public static void writeBounds(CullBatch batch, int start, int end, int x, int y, int z) {
		if (!active()) {
			return;
		}

		long bounds = batch.vulcan$bounds();

		for (int i = start; i < end; i++) {
			long address = bounds + (long)i * CullBatch.BOUNDS_STRIDE;
			MemoryUtil.memPutFloat(address, x);
			MemoryUtil.memPutFloat(address + Float.BYTES, y);
			MemoryUtil.memPutFloat(address + 2L * Float.BYTES, z);
		}
	}

	public static void rotate() {
		frame = (frame + 1) % FRAMES;
		commandCursor = 0L;
		regionCursor = 0;
		passCommandStart = 0L;
		passRegionStart = 0;
		frameBegun = false;
		drainDeferred();
		CullStats.rotate(frame);
	}

	public static void release(CullBatch batch) {
		int base = batch.vulcan$inputBase();
		if (base != CullBatch.NONE) {
			deferred[frame].add(CullArena.pack(base, batch.vulcan$inputCount()));
			batch.vulcan$setInput(CullBatch.NONE, 0);
		}
	}

	private static void drainDeferred() {
		LongArrayList list = deferred[frame];
		if (arena != null) {
			for (int i = 0; i < list.size(); i++) {
				arena.release(list.getLong(i));
			}
		}

		list.clear();
	}

	public static void beginPass(CommandEncoderBackend backend) {
		CullStats.begin(backend, frame);
	}

	public static void endPass(CommandEncoderBackend backend, long cpuNanos, int regions, int commands) {
		CullStats.end(backend, frame);
		CullStats.addCpu(cpuNanos, regions, commands);
	}

	static String modeName() {
		return MODE == SHADER_MODE_CULL ? MODE_CULL : MODE_COPY;
	}

	public static boolean record(CullBatch batch, int size, boolean translucent, float x, float y, float z) {
		batch.vulcan$mark(CullBatch.NONE, 0L);
		if ((translucent && MODE == SHADER_MODE_CULL) || !ensureBuffers()) {
			return false;
		}

		long base = commandCursor;
		if (base + size > MAX_COMMANDS || regionCursor >= MAX_REGIONS) {
			return false;
		}

		int input = batch.vulcan$inputBase();
		if (input == CullBatch.NONE) {
			input = arena.alloc(size);
			if (input < 0) {
				return false;
			}

			MemoryUtil.memCopy(batch.vulcan$commands(), inCommands.hostPtr + (long)input * COMMAND_STRIDE, (long)size * COMMAND_STRIDE);
			MemoryUtil.memCopy(batch.vulcan$bounds(), inBounds.hostPtr + (long)input * CullBatch.BOUNDS_STRIDE, (long)size * CullBatch.BOUNDS_STRIDE);
			batch.vulcan$setInput(input, size);
		}

		commandCursor = base + size;
		int slot = regionCursor++;
		long region = regions[frame].hostPtr + (long)slot * REGION_STRIDE;
		MemoryUtil.memPutFloat(region, x);
		MemoryUtil.memPutFloat(region + Float.BYTES, y);
		MemoryUtil.memPutFloat(region + 2L * Float.BYTES, z);
		MemoryUtil.memPutInt(region + REGION_META_OFFSET, (int)base);
		MemoryUtil.memPutInt(region + REGION_META_OFFSET + Integer.BYTES, size);
		MemoryUtil.memPutInt(region + REGION_META_OFFSET + 2L * Integer.BYTES, slot);
		MemoryUtil.memPutInt(region + REGION_META_OFFSET + 3L * Integer.BYTES, input);
		batch.vulcan$mark(slot, base * COMMAND_STRIDE);
		return true;
	}

	public static void dispatch(VkCommandBuffer commandBuffer, FloatBuffer planes) {
		int firstRegion = passRegionStart;
		int regionCount = regionCursor - firstRegion;
		long firstCommand = passCommandStart;
		long commandCount = commandCursor - firstCommand;
		passCommandStart = commandCursor;
		passRegionStart = regionCursor;
		if (regionCount == 0) {
			return;
		}

		CullPipeline pipeline = CullPipeline.get();
		if (!frameBegun) {
			beginFrame(commandBuffer);
			frameBegun = true;
		}

		VK12.vkCmdBindPipeline(commandBuffer, VK12.VK_PIPELINE_BIND_POINT_COMPUTE, pipeline.pipeline());

		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(CullPipeline.BINDING_COUNT, stack);
			fillWrite(writes.get(0), 0, inCommands.vkBuffer, stack);
			fillWrite(writes.get(1), 1, inBounds.vkBuffer, stack);
			fillWrite(writes.get(2), 2, outputs[frame].vkBuffer, stack);
			fillWrite(writes.get(3), 3, counts[frame].vkBuffer, stack);
			fillWrite(writes.get(4), 4, regions[frame].vkBuffer, stack);
			KHRPushDescriptor.vkCmdPushDescriptorSetKHR(commandBuffer, VK12.VK_PIPELINE_BIND_POINT_COMPUTE, pipeline.pipelineLayout(), 0, writes);

			ByteBuffer pushData = stack.malloc(CullPipeline.PUSH_CONSTANT_SIZE);

			for (int i = 0; i < PLANE_COUNT * 4; i++) {
				pushData.putFloat(planes.get(i));
			}

			pushData.putInt((int)firstCommand).putInt((int)commandCount).putInt(firstRegion).putInt(regionCount);
			pushData.putInt(MODE).putInt(0).putInt(0).putInt(0);
			pushData.flip();
			VK12.vkCmdPushConstants(commandBuffer, pipeline.pipelineLayout(), VK12.VK_SHADER_STAGE_COMPUTE_BIT, 0, pushData);
		}

		VK12.vkCmdDispatch(commandBuffer, (int)((commandCount + WORKGROUP_SIZE - 1) / WORKGROUP_SIZE), 1, 1);
		barrier(commandBuffer, STAGE_COMPUTE, ACCESS_SHADER_STORAGE_WRITE, STAGE_DRAW_INDIRECT, ACCESS_INDIRECT_COMMAND_READ);
	}

	public static GpuBufferSlice commandsSlice(long offsetBytes, int size) {
		return new GpuBufferSlice(outputs[frame].gpu, offsetBytes, (long)size * COMMAND_STRIDE);
	}

	public static GpuBufferSlice countSlice(int slot) {
		return new GpuBufferSlice(counts[frame].gpu, (long)slot * COUNT_STRIDE, Integer.BYTES);
	}

	public static void destroy() {
		CullStats.destroy();
		VulkanDevice device = CullPipeline.device();
		if (device == null || !ready) {
			return;
		}

		destroyPartial(device);
		ready = false;
	}

	private static void beginFrame(VkCommandBuffer commandBuffer) {
		VK12.vkCmdFillBuffer(commandBuffer, counts[frame].vkBuffer, 0L, VK12.VK_WHOLE_SIZE, 0);
		barrier(commandBuffer, STAGE_TRANSFER, ACCESS_TRANSFER_WRITE, STAGE_COMPUTE, ACCESS_SHADER_STORAGE_READ | ACCESS_SHADER_STORAGE_WRITE);
	}

	private static void barrier(VkCommandBuffer commandBuffer, long srcStage, long srcAccess, long dstStage, long dstAccess) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkMemoryBarrier2.Buffer memoryBarrier = VkMemoryBarrier2.calloc(1, stack).sType$Default();
			memoryBarrier.srcStageMask(srcStage);
			memoryBarrier.srcAccessMask(srcAccess);
			memoryBarrier.dstStageMask(dstStage);
			memoryBarrier.dstAccessMask(dstAccess);
			VkDependencyInfo dependencyInfo = VkDependencyInfo.calloc(stack).sType$Default();
			dependencyInfo.pMemoryBarriers(memoryBarrier);
			KHRSynchronization2.vkCmdPipelineBarrier2KHR(commandBuffer, dependencyInfo);
		}
	}

	private static void fillWrite(VkWriteDescriptorSet write, int binding, long buffer, MemoryStack stack) {
		VkDescriptorBufferInfo.Buffer info = VkDescriptorBufferInfo.calloc(1, stack);
		info.buffer(buffer);
		info.offset(0L);
		info.range(VK12.VK_WHOLE_SIZE);
		write.sType$Default()
			.dstBinding(binding)
			.dstArrayElement(0)
			.descriptorCount(1)
			.descriptorType(VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
			.pBufferInfo(info);
	}

	private static boolean ensureBuffers() {
		if (ready) {
			return true;
		}

		if (failed) {
			return false;
		}

		VulkanDevice device = CullPipeline.device();
		if (device == null) {
			failed = true;
			return false;
		}

		try {
			int hostUsage = VK12.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
			int deviceUsage = VK12.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK12.VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT;
			inCommands = allocate(device, (long)ARENA_CAPACITY * COMMAND_STRIDE, hostUsage, true);
			inBounds = allocate(device, (long)ARENA_CAPACITY * CullBatch.BOUNDS_STRIDE, hostUsage, true);

			for (int i = 0; i < FRAMES; i++) {
				outputs[i] = allocate(device, (long)MAX_COMMANDS * COMMAND_STRIDE, deviceUsage, false);
				counts[i] = allocate(device, (long)MAX_REGIONS * COUNT_STRIDE, deviceUsage | VK12.VK_BUFFER_USAGE_TRANSFER_DST_BIT, false);
				regions[i] = allocate(device, (long)MAX_REGIONS * REGION_STRIDE, hostUsage, true);
			}

			arena = new CullArena(ARENA_CAPACITY);
			ready = true;
			Vulcan.LOGGER.info("GPU cull buffers ready, mode={}", modeName());
			return true;
		} catch (Exception e) {
			Vulcan.LOGGER.warn("Failed to allocate GPU cull buffers, GPU culling disabled", e);
			destroyPartial(device);
			failed = true;
			return false;
		}
	}

	private static Raw allocate(VulkanDevice device, long size, int usage, boolean mapped) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkBufferCreateInfo bufferCreateInfo = VkBufferCreateInfo.calloc(stack).sType$Default();
			bufferCreateInfo.size(size);
			bufferCreateInfo.usage(usage);
			bufferCreateInfo.sharingMode(VK12.VK_SHARING_MODE_EXCLUSIVE);
			bufferCreateInfo.pQueueFamilyIndices(null);
			VmaAllocationCreateInfo allocCreateInfo = VmaAllocationCreateInfo.calloc(stack);
			if (mapped) {
				allocCreateInfo.usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE);
				allocCreateInfo.requiredFlags(VK12.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK12.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
				allocCreateInfo.flags(Vma.VMA_ALLOCATION_CREATE_HOST_ACCESS_SEQUENTIAL_WRITE_BIT);
			} else {
				allocCreateInfo.usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE);
			}

			var bufferPtr = stack.callocLong(1);
			PointerBuffer allocationPtr = stack.callocPointer(1);
			int result = Vma.vmaCreateBuffer(device.vma(), bufferCreateInfo, allocCreateInfo, bufferPtr, allocationPtr, null);
			if (result != VK12.VK_SUCCESS) {
				throw new IllegalStateException("vmaCreateBuffer failed: " + result);
			}

			long hostPtr = 0L;
			if (mapped) {
				PointerBuffer hostPtrPtr = stack.callocPointer(1);
				result = Vma.vmaMapMemory(device.vma(), allocationPtr.get(0), hostPtrPtr);
				if (result != VK12.VK_SUCCESS) {
					Vma.vmaDestroyBuffer(device.vma(), bufferPtr.get(0), allocationPtr.get(0));
					throw new IllegalStateException("vmaMapMemory failed: " + result);
				}

				hostPtr = hostPtrPtr.get(0);
			}

			int gpuUsage = GpuBuffer.USAGE_INDIRECT_PARAMETERS | GpuBuffer.USAGE_COPY_DST;
			return new Raw(bufferPtr.get(0), allocationPtr.get(0), hostPtr, new RawGpuBuffer(bufferPtr.get(0), gpuUsage, size));
		}
	}

	private static void destroyPartial(VulkanDevice device) {
		free(device, inCommands);
		free(device, inBounds);
		inCommands = null;
		inBounds = null;
		arena = null;

		for (int i = 0; i < FRAMES; i++) {
			free(device, outputs[i]);
			free(device, counts[i]);
			free(device, regions[i]);
			outputs[i] = null;
			counts[i] = null;
			regions[i] = null;
			deferred[i].clear();
		}
	}

	private static void free(VulkanDevice device, @Nullable Raw raw) {
		if (raw != null) {
			if (raw.hostPtr != 0L) {
				Vma.vmaUnmapMemory(device.vma(), raw.allocation);
			}

			Vma.vmaDestroyBuffer(device.vma(), raw.vkBuffer, raw.allocation);
		}
	}

	private static int parseMode() {
		String value = System.getProperty(MODE_PROPERTY, "").toLowerCase(Locale.ROOT);
		return switch (value) {
			case MODE_COPY -> SHADER_MODE_COPY;
			case MODE_CULL -> SHADER_MODE_CULL;
			default -> SHADER_MODE_OFF;
		};
	}
}
