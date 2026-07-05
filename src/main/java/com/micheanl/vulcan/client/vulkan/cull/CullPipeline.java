package com.micheanl.vulcan.client.vulkan.cull;

import com.micheanl.vulcan.Vulcan;
import com.micheanl.vulcan.client.vulkan.SpirvCache;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import com.mojang.blaze3d.vulkan.VulkanUtils;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.vulkan.KHRPushDescriptor;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkComputePipelineCreateInfo;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo;
import org.lwjgl.vulkan.VkPushConstantRange;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;

public final class CullPipeline {
	public static final int PUSH_CONSTANT_SIZE = 128;
	public static final int BINDING_COUNT = 5;
	private static final String SHADER_RESOURCE = "/assets/vulcan/shaders/cull.comp";
	private static final String SHADER_NAME = "vulcan:cull.comp";
	private static final String SPIRV_KIND = "COMPUTE";
	private static final String ENTRY_POINT = "main";
	private static @Nullable CullPipeline instance;
	private static @Nullable VulkanDevice device;

	private final long shaderModule;
	private final long setLayout;
	private final long pipelineLayout;
	private final long pipeline;

	private CullPipeline(long shaderModule, long setLayout, long pipelineLayout, long pipeline) {
		this.shaderModule = shaderModule;
		this.setLayout = setLayout;
		this.pipelineLayout = pipelineLayout;
		this.pipeline = pipeline;
	}

	public static void init(VulkanDevice vulkanDevice, long pipelineCache) {
		try {
			instance = create(vulkanDevice, pipelineCache);
			device = vulkanDevice;
			Vulcan.LOGGER.info("Vulkan cull compute pipeline ready");
		} catch (Exception e) {
			Vulcan.LOGGER.warn("Cull compute pipeline unavailable, GPU culling disabled", e);
			instance = null;
			device = null;
		}
	}

	public static void shutdown(VulkanDevice vulkanDevice) {
		GpuCull.destroy();
		if (instance != null) {
			instance.destroy(vulkanDevice);
			instance = null;
		}

		device = null;
	}

	public static @Nullable CullPipeline get() {
		return instance;
	}

	public static @Nullable VulkanDevice device() {
		return device;
	}

	public long pipeline() {
		return this.pipeline;
	}

	public long pipelineLayout() {
		return this.pipelineLayout;
	}

	private static CullPipeline create(VulkanDevice device, long pipelineCache) throws IOException {
		String source = loadSource();
		ByteBuffer spirv = SpirvCache.load(source, SPIRV_KIND);
		long shaderModule = 0L;
		long setLayout = 0L;
		long pipelineLayout = 0L;

		try (MemoryStack stack = MemoryStack.stackPush()) {
			if (spirv == null) {
				spirv = compile(source);
				SpirvCache.store(source, SPIRV_KIND, spirv);
			}

			LongBuffer handle = stack.callocLong(1);
			VkShaderModuleCreateInfo moduleInfo = VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(spirv);
			throwIfFailure(VK12.vkCreateShaderModule(device.vkDevice(), moduleInfo, null, handle), "vkCreateShaderModule");
			shaderModule = handle.get(0);

			VkDescriptorSetLayoutBinding.Buffer bindings = VkDescriptorSetLayoutBinding.calloc(BINDING_COUNT, stack);

			for (int i = 0; i < BINDING_COUNT; i++) {
				bindings.get(i)
					.binding(i)
					.descriptorType(VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
					.descriptorCount(1)
					.stageFlags(VK12.VK_SHADER_STAGE_COMPUTE_BIT);
			}

			VkDescriptorSetLayoutCreateInfo setLayoutInfo = VkDescriptorSetLayoutCreateInfo.calloc(stack)
				.sType$Default()
				.flags(KHRPushDescriptor.VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR)
				.pBindings(bindings);
			throwIfFailure(VK12.vkCreateDescriptorSetLayout(device.vkDevice(), setLayoutInfo, null, handle), "vkCreateDescriptorSetLayout");
			setLayout = handle.get(0);

			VkPushConstantRange.Buffer pushRange = VkPushConstantRange.calloc(1, stack)
				.stageFlags(VK12.VK_SHADER_STAGE_COMPUTE_BIT)
				.offset(0)
				.size(PUSH_CONSTANT_SIZE);
			VkPipelineLayoutCreateInfo layoutInfo = VkPipelineLayoutCreateInfo.calloc(stack)
				.sType$Default()
				.pSetLayouts(stack.longs(setLayout))
				.pPushConstantRanges(pushRange);
			throwIfFailure(VK12.vkCreatePipelineLayout(device.vkDevice(), layoutInfo, null, handle), "vkCreatePipelineLayout");
			pipelineLayout = handle.get(0);

			VkPipelineShaderStageCreateInfo stage = VkPipelineShaderStageCreateInfo.calloc(stack)
				.sType$Default()
				.stage(VK12.VK_SHADER_STAGE_COMPUTE_BIT)
				.module(shaderModule)
				.pName(stack.UTF8(ENTRY_POINT));
			VkComputePipelineCreateInfo.Buffer pipelineInfo = VkComputePipelineCreateInfo.calloc(1, stack)
				.sType$Default()
				.stage(stage)
				.layout(pipelineLayout);
			throwIfFailure(VK12.vkCreateComputePipelines(device.vkDevice(), pipelineCache, pipelineInfo, null, handle), "vkCreateComputePipelines");
			return new CullPipeline(shaderModule, setLayout, pipelineLayout, handle.get(0));
		} catch (Exception e) {
			if (pipelineLayout != 0L) {
				VK12.vkDestroyPipelineLayout(device.vkDevice(), pipelineLayout, null);
			}

			if (setLayout != 0L) {
				VK12.vkDestroyDescriptorSetLayout(device.vkDevice(), setLayout, null);
			}

			if (shaderModule != 0L) {
				VK12.vkDestroyShaderModule(device.vkDevice(), shaderModule, null);
			}

			throw e;
		} finally {
			MemoryUtil.memFree(spirv);
		}
	}

	private void destroy(VulkanDevice device) {
		VK12.vkDestroyPipeline(device.vkDevice(), this.pipeline, null);
		VK12.vkDestroyPipelineLayout(device.vkDevice(), this.pipelineLayout, null);
		VK12.vkDestroyDescriptorSetLayout(device.vkDevice(), this.setLayout, null);
		VK12.vkDestroyShaderModule(device.vkDevice(), this.shaderModule, null);
	}

	private static String loadSource() throws IOException {
		try (InputStream stream = CullPipeline.class.getResourceAsStream(SHADER_RESOURCE)) {
			if (stream == null) {
				throw new IOException("Missing shader resource " + SHADER_RESOURCE);
			}

			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static ByteBuffer compile(String source) {
		long compiler = Shaderc.shaderc_compiler_initialize();
		long options = Shaderc.shaderc_compile_options_initialize();
		ByteBuffer sourceBuffer = MemoryUtil.memUTF8(source, false);
		ByteBuffer nameBuffer = MemoryUtil.memUTF8(SHADER_NAME);
		ByteBuffer entryBuffer = MemoryUtil.memUTF8(ENTRY_POINT);
		long result = 0L;

		try {
			Shaderc.shaderc_compile_options_set_target_env(options, Shaderc.shaderc_target_env_vulkan, Shaderc.shaderc_env_version_vulkan_1_2);
			result = Shaderc.shaderc_compile_into_spv(compiler, sourceBuffer, Shaderc.shaderc_compute_shader, nameBuffer, entryBuffer, options);
			if (Shaderc.shaderc_result_get_compilation_status(result) != Shaderc.shaderc_compilation_status_success) {
				throw new IllegalStateException("Couldn't compile cull shader: " + Shaderc.shaderc_result_get_error_message(result));
			}

			ByteBuffer spirv = Shaderc.shaderc_result_get_bytes(result);
			ByteBuffer copy = MemoryUtil.memAlloc(spirv.remaining());
			MemoryUtil.memCopy(spirv, copy);
			return copy;
		} finally {
			if (result != 0L) {
				Shaderc.shaderc_result_release(result);
			}

			MemoryUtil.memFree(entryBuffer);
			MemoryUtil.memFree(nameBuffer);
			MemoryUtil.memFree(sourceBuffer);
			Shaderc.shaderc_compile_options_release(options);
			Shaderc.shaderc_compiler_release(compiler);
		}
	}

	private static void throwIfFailure(int result, String operation) {
		if (result != VK12.VK_SUCCESS) {
			throw new IllegalStateException(operation + " failed: " + VulkanUtils.resultToString(result));
		}
	}
}
