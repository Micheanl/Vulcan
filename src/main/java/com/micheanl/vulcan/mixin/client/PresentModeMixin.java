package com.micheanl.vulcan.mixin.client;

import com.mojang.blaze3d.systems.GpuSurface;
import java.util.Collection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GpuSurface.PresentMode.class)
public abstract class PresentModeMixin {
	@Inject(method = "getSupportedVsyncMode", at = @At("HEAD"), cancellable = true)
	private static void vulcan$preferMailbox(
		Collection<GpuSurface.PresentMode> supportedModes, boolean vsync, CallbackInfoReturnable<GpuSurface.PresentMode> cir
	) {
		if (!vsync && supportedModes.contains(GpuSurface.PresentMode.MAILBOX)) {
			cir.setReturnValue(GpuSurface.PresentMode.MAILBOX);
		}
	}
}
