package com.micheanl.vulcan.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vulkan.VulkanGpuSurface;
import org.lwjgl.vulkan.VkSurfaceCapabilitiesKHR;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(VulkanGpuSurface.class)
public abstract class VulkanGpuSurfaceMixin {
	@ModifyArg(
		method = "configure",
		at = @At(
			value = "INVOKE",
			target = "Lorg/lwjgl/vulkan/VkSwapchainCreateInfoKHR;minImageCount(I)Lorg/lwjgl/vulkan/VkSwapchainCreateInfoKHR;"
		)
	)
	private int vulcan$clampImageCount(int requested, @Local VkSurfaceCapabilitiesKHR capabilities) {
		int max = capabilities.maxImageCount();
		return max > 0 ? Math.min(requested, max) : requested;
	}
}
