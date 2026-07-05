package com.micheanl.vulcan.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import com.micheanl.vulcan.client.vulkan.MemoryTuning;
import com.mojang.blaze3d.vulkan.VulkanGpuTexture;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(VulkanGpuTexture.class)
public abstract class VulkanGpuTextureMixin {
	@ModifyArg(
		method = "<init>",
		at = @At(
			value = "INVOKE",
			target = "Lorg/lwjgl/util/vma/Vma;vmaCreateImage(JLorg/lwjgl/vulkan/VkImageCreateInfo;Lorg/lwjgl/util/vma/VmaAllocationCreateInfo;Ljava/nio/LongBuffer;Lorg/lwjgl/PointerBuffer;Lorg/lwjgl/util/vma/VmaAllocationInfo;)I"
		),
		index = 2
	)
	private VmaAllocationCreateInfo vulcan$tuneAllocation(
		VmaAllocationCreateInfo createInfo,
		@Local(argsOnly = true, ordinal = 0) int usage,
		@Local(argsOnly = true, ordinal = 1) int width,
		@Local(argsOnly = true, ordinal = 2) int height
	) {
		return MemoryTuning.tuneTextureAllocation(createInfo, usage, width, height);
	}
}
