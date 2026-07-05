package com.micheanl.vulcan.client.vulkan;

import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.vulkan.init.VulkanFeature;
import com.mojang.blaze3d.vulkan.init.VulkanPNextStruct;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.util.vma.VmaAllocatorCreateInfo;
import org.lwjgl.vulkan.EXTMemoryPriority;
import org.lwjgl.vulkan.EXTPageableDeviceLocalMemory;
import org.lwjgl.vulkan.KHRMaintenance4;
import org.lwjgl.vulkan.VkPhysicalDeviceMaintenance4Features;
import org.lwjgl.vulkan.VkPhysicalDeviceMemoryPriorityFeaturesEXT;
import org.lwjgl.vulkan.VkPhysicalDevicePageableDeviceLocalMemoryFeaturesEXT;

public final class MemoryTuning {
	public static final String MEMORY_PRIORITY_EXTENSION = EXTMemoryPriority.VK_EXT_MEMORY_PRIORITY_EXTENSION_NAME;
	public static final String PAGEABLE_MEMORY_EXTENSION = EXTPageableDeviceLocalMemory.VK_EXT_PAGEABLE_DEVICE_LOCAL_MEMORY_EXTENSION_NAME;
	public static final String MAINTENANCE4_EXTENSION = KHRMaintenance4.VK_KHR_MAINTENANCE_4_EXTENSION_NAME;
	public static final VulkanFeature MEMORY_PRIORITY = new VulkanFeature(
		new VulkanPNextStruct(
			EXTMemoryPriority.VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MEMORY_PRIORITY_FEATURES_EXT, VkPhysicalDeviceMemoryPriorityFeaturesEXT.SIZEOF
		),
		"memoryPriority",
		VkPhysicalDeviceMemoryPriorityFeaturesEXT.MEMORYPRIORITY
	);
	public static final VulkanFeature PAGEABLE_MEMORY = new VulkanFeature(
		new VulkanPNextStruct(
			EXTPageableDeviceLocalMemory.VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PAGEABLE_DEVICE_LOCAL_MEMORY_FEATURES_EXT,
			VkPhysicalDevicePageableDeviceLocalMemoryFeaturesEXT.SIZEOF
		),
		"pageableDeviceLocalMemory",
		VkPhysicalDevicePageableDeviceLocalMemoryFeaturesEXT.PAGEABLEDEVICELOCALMEMORY
	);
	public static final VulkanFeature MAINTENANCE4 = new VulkanFeature(
		new VulkanPNextStruct(KHRMaintenance4.VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MAINTENANCE_4_FEATURES_KHR, VkPhysicalDeviceMaintenance4Features.SIZEOF),
		"maintenance4",
		VkPhysicalDeviceMaintenance4Features.MAINTENANCE4
	);
	private static final float ATTACHMENT_PRIORITY = 1.0F;
	private static final int MIN_DEDICATED_PIXELS = 256 * 256;
	private static int allocatorFlags;

	private MemoryTuning() {
	}

	public static void setAllocatorFlags(boolean memoryPriority, boolean maintenance4) {
		allocatorFlags = (memoryPriority ? Vma.VMA_ALLOCATOR_CREATE_EXT_MEMORY_PRIORITY_BIT : 0)
			| (maintenance4 ? Vma.VMA_ALLOCATOR_CREATE_KHR_MAINTENANCE4_BIT : 0);
	}

	public static VmaAllocatorCreateInfo tuneAllocator(VmaAllocatorCreateInfo createInfo) {
		return createInfo.flags(createInfo.flags() | allocatorFlags);
	}

	public static VmaAllocationCreateInfo tuneTextureAllocation(VmaAllocationCreateInfo createInfo, int usage, int width, int height) {
		if ((usage & GpuTexture.USAGE_RENDER_ATTACHMENT) != 0) {
			createInfo.priority(ATTACHMENT_PRIORITY);
			if (width * height >= MIN_DEDICATED_PIXELS) {
				createInfo.flags(createInfo.flags() | Vma.VMA_ALLOCATION_CREATE_DEDICATED_MEMORY_BIT);
			}
		}

		return createInfo;
	}
}
