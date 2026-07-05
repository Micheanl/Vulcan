package com.micheanl.vulcan.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import com.micheanl.vulcan.Vulcan;
import com.micheanl.vulcan.client.vulkan.IndirectDraws;
import com.micheanl.vulcan.client.vulkan.MemoryTuning;
import com.mojang.blaze3d.shaders.GpuDebugOptions;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.vulkan.VulkanBackend;
import com.mojang.blaze3d.vulkan.VulkanPhysicalDevice;
import com.mojang.blaze3d.vulkan.init.VulkanFeature;
import java.util.Set;
import org.lwjgl.util.vma.VmaAllocatorCreateInfo;
import org.lwjgl.vulkan.VkPhysicalDevice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(VulkanBackend.class)
public abstract class VulkanBackendMixin {
	@Shadow
	private static boolean isFeatureSupported(VkPhysicalDevice vkPhysicalDevice, VulkanFeature feature) {
		throw new AssertionError();
	}

	@Inject(
		method = "createDevice(JLcom/mojang/blaze3d/shaders/ShaderSource;Lcom/mojang/blaze3d/shaders/GpuDebugOptions;Ljava/lang/Runnable;)Lcom/mojang/blaze3d/systems/GpuDevice;",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/blaze3d/vulkan/VulkanBackend;createDevice(Ljava/util/Collection;Lcom/mojang/blaze3d/vulkan/VulkanPhysicalDevice;Ljava/util/Set;)Lorg/lwjgl/vulkan/VkDevice;"
		)
	)
	private void vulcan$enableMemoryExtensions(
		long window,
		ShaderSource defaultShaderSource,
		GpuDebugOptions debugOptions,
		Runnable criticalShaderLoader,
		CallbackInfoReturnable<GpuDevice> cir,
		@Local VulkanPhysicalDevice physicalDevice,
		@Local(ordinal = 0) Set<String> deviceExtensions,
		@Local(ordinal = 1) Set<VulkanFeature> enabledFeatures
	) {
		boolean priority = this.vulcan$enableIfSupported(
			physicalDevice, deviceExtensions, enabledFeatures, MemoryTuning.MEMORY_PRIORITY_EXTENSION, MemoryTuning.MEMORY_PRIORITY
		);
		boolean pageable = priority
			&& this.vulcan$enableIfSupported(
				physicalDevice, deviceExtensions, enabledFeatures, MemoryTuning.PAGEABLE_MEMORY_EXTENSION, MemoryTuning.PAGEABLE_MEMORY
			);
		boolean maintenance4 = this.vulcan$enableIfSupported(
			physicalDevice, deviceExtensions, enabledFeatures, MemoryTuning.MAINTENANCE4_EXTENSION, MemoryTuning.MAINTENANCE4
		);
		boolean indirectCount = isFeatureSupported(physicalDevice.vkPhysicalDevice(), IndirectDraws.FEATURE);
		if (indirectCount) {
			enabledFeatures.add(IndirectDraws.FEATURE);
		}

		IndirectDraws.setSupported(indirectCount);
		MemoryTuning.setAllocatorFlags(priority, maintenance4);
		Vulcan.LOGGER.info(
			"Vulkan device tuning: memoryPriority={}, pageableDeviceLocalMemory={}, maintenance4={}, drawIndirectCount={}",
			priority,
			pageable,
			maintenance4,
			indirectCount
		);
	}

	@Unique
	private boolean vulcan$enableIfSupported(
		VulkanPhysicalDevice physicalDevice, Set<String> extensions, Set<VulkanFeature> features, String extension, VulkanFeature feature
	) {
		if (physicalDevice.hasDeviceExtension(extension) && isFeatureSupported(physicalDevice.vkPhysicalDevice(), feature)) {
			extensions.add(extension);
			features.add(feature);
			return true;
		}

		return false;
	}

	@ModifyArg(
		method = "createVma",
		at = @At(
			value = "INVOKE",
			target = "Lorg/lwjgl/util/vma/Vma;vmaCreateAllocator(Lorg/lwjgl/util/vma/VmaAllocatorCreateInfo;Lorg/lwjgl/PointerBuffer;)I"
		),
		index = 0
	)
	private static VmaAllocatorCreateInfo vulcan$tuneAllocator(VmaAllocatorCreateInfo createInfo) {
		return MemoryTuning.tuneAllocator(createInfo);
	}
}
