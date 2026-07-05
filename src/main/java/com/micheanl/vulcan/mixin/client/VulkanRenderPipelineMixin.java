package com.micheanl.vulcan.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import com.micheanl.vulcan.client.vulkan.PipelineCacheHolder;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import com.mojang.blaze3d.vulkan.VulkanRenderPipeline;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(VulkanRenderPipeline.class)
public abstract class VulkanRenderPipelineMixin {
	@ModifyArg(
		method = "compile",
		at = @At(
			value = "INVOKE",
			target = "Lorg/lwjgl/vulkan/VK12;vkCreateGraphicsPipelines(Lorg/lwjgl/vulkan/VkDevice;JLorg/lwjgl/vulkan/VkGraphicsPipelineCreateInfo$Buffer;Lorg/lwjgl/vulkan/VkAllocationCallbacks;Ljava/nio/LongBuffer;)I"
		),
		index = 1,
		require = 2
	)
	private static long vulcan$useCache(long cache, @Local(argsOnly = true) VulkanDevice device) {
		return ((PipelineCacheHolder)device).vulcan$pipelineCache();
	}
}
