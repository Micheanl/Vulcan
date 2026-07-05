package com.micheanl.vulcan.mixin.client.sodium;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.micheanl.vulcan.client.vulkan.cull.GpuCull;
import com.mojang.blaze3d.systems.RenderSystem;
import net.caffeinemc.mods.sodium.client.gpu.device.backend.DrawBackend;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DrawBackend.class)
public abstract class DrawBackendMixin {
	@ModifyReturnValue(method = "chooseBackend", at = @At("RETURN"))
	private static DrawBackend vulcan$preferIndirect(DrawBackend backend) {
		if (backend == DrawBackend.VK_MULTIDRAW && GpuCull.active() && RenderSystem.getDevice().getDeviceInfo().features().multiDrawIndirect()) {
			return DrawBackend.VK_INDIRECT;
		}

		return backend;
	}
}
