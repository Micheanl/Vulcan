package com.micheanl.vulcan.client.vulkan;

import com.micheanl.vulcan.Vulcan;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.LongBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties;
import org.lwjgl.vulkan.VkPipelineCacheCreateInfo;

public final class PipelineCacheStore {
	private static final Path FILE = CacheIo.DIR.resolve("pipeline_cache.bin");
	private static final int HEADER_SIZE = 32;
	private static final int HEADER_VERSION_OFFSET = 4;
	private static final int HEADER_VERSION_ONE = 1;
	private static final int VENDOR_ID_OFFSET = 8;
	private static final int DEVICE_ID_OFFSET = 12;
	private static final int UUID_OFFSET = 16;
	private static final int UUID_SIZE = 16;

	private PipelineCacheStore() {
	}

	public static long create(VkDevice device) {
		ByteBuffer initialData = load(device);

		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkPipelineCacheCreateInfo createInfo = VkPipelineCacheCreateInfo.calloc(stack).sType$Default().pInitialData(initialData);
			LongBuffer handle = stack.callocLong(1);
			if (VK12.vkCreatePipelineCache(device, createInfo, null, handle) != VK12.VK_SUCCESS) {
				Vulcan.LOGGER.warn("Failed to create Vulkan pipeline cache, pipeline compiles will not be reused");
				return 0L;
			}

			return handle.get(0);
		} finally {
			MemoryUtil.memFree(initialData);
		}
	}

	public static void save(VkDevice device, long cache) {
		if (cache == 0L) {
			return;
		}

		try (MemoryStack stack = MemoryStack.stackPush()) {
			PointerBuffer size = stack.callocPointer(1);
			if (VK12.vkGetPipelineCacheData(device, cache, size, null) != VK12.VK_SUCCESS || size.get(0) == 0L) {
				return;
			}

			ByteBuffer data = MemoryUtil.memAlloc((int)size.get(0));

			try {
				if (VK12.vkGetPipelineCacheData(device, cache, size, data) == VK12.VK_SUCCESS) {
					write(data, (int)size.get(0));
				}
			} finally {
				MemoryUtil.memFree(data);
			}
		}
	}

	public static void destroy(VkDevice device, long cache) {
		if (cache != 0L) {
			VK12.vkDestroyPipelineCache(device, cache, null);
		}
	}

	private static @Nullable ByteBuffer load(VkDevice device) {
		if (!Files.isRegularFile(FILE)) {
			return null;
		}

		byte[] bytes;

		try {
			bytes = Files.readAllBytes(FILE);
		} catch (IOException e) {
			Vulcan.LOGGER.warn("Failed to read Vulkan pipeline cache from {}", FILE, e);
			return null;
		}

		if (bytes.length < HEADER_SIZE || !headerMatches(device, bytes)) {
			Vulcan.LOGGER.info("Discarding incompatible Vulkan pipeline cache ({} bytes)", bytes.length);
			return null;
		}

		Vulcan.LOGGER.info("Restored Vulkan pipeline cache ({} bytes)", bytes.length);
		ByteBuffer data = MemoryUtil.memAlloc(bytes.length);
		data.put(bytes).flip();
		return data;
	}

	private static boolean headerMatches(VkDevice device, byte[] bytes) {
		ByteBuffer header = ByteBuffer.wrap(bytes, 0, HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN);

		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkPhysicalDeviceProperties properties = VkPhysicalDeviceProperties.calloc(stack);
			VK12.vkGetPhysicalDeviceProperties(device.getPhysicalDevice(), properties);
			if (header.getInt(HEADER_VERSION_OFFSET) != HEADER_VERSION_ONE
				|| header.getInt(VENDOR_ID_OFFSET) != properties.vendorID()
				|| header.getInt(DEVICE_ID_OFFSET) != properties.deviceID()) {
				return false;
			}

			ByteBuffer uuid = properties.pipelineCacheUUID();

			for (int i = 0; i < UUID_SIZE; i++) {
				if (bytes[UUID_OFFSET + i] != uuid.get(i)) {
					return false;
				}
			}

			return true;
		}
	}

	private static void write(ByteBuffer data, int size) {
		byte[] bytes = new byte[size];
		data.get(0, bytes);

		try {
			CacheIo.atomicWrite(FILE, bytes);
			Vulcan.LOGGER.info("Saved Vulkan pipeline cache ({} bytes)", size);
		} catch (IOException e) {
			Vulcan.LOGGER.warn("Failed to save Vulkan pipeline cache to {}", FILE, e);
		}
	}
}
