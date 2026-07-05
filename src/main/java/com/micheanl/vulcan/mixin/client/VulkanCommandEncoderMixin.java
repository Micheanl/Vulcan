package com.micheanl.vulcan.mixin.client;

import com.micheanl.vulcan.client.vulkan.cull.EncoderAccess;
import com.mojang.blaze3d.vulkan.VulkanCommandEncoder;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(VulkanCommandEncoder.class)
public abstract class VulkanCommandEncoderMixin implements EncoderAccess {
	@Shadow
	private VkCommandBuffer commandBuffer() {
		throw new AssertionError();
	}

	@Override
	public VkCommandBuffer vulcan$commandBuffer() {
		return this.commandBuffer();
	}
}
