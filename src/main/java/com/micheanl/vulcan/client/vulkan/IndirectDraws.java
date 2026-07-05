package com.micheanl.vulcan.client.vulkan;

import com.mojang.blaze3d.vulkan.VulkanBackend;
import com.mojang.blaze3d.vulkan.init.VulkanFeature;
import org.lwjgl.vulkan.VkPhysicalDeviceVulkan12Features;

public final class IndirectDraws {
	public static final VulkanFeature FEATURE = new VulkanFeature(
		VulkanBackend.VK12_FEATURES_STRUCT, "drawIndirectCount", VkPhysicalDeviceVulkan12Features.DRAWINDIRECTCOUNT
	);
	private static boolean supported;

	private IndirectDraws() {
	}

	public static void setSupported(boolean value) {
		supported = value;
	}

	public static boolean supported() {
		return supported;
	}
}
