package com.micheanl.vulcan.mixin.client.sodium;

import com.micheanl.vulcan.client.vulkan.cull.CullBatch;
import com.micheanl.vulcan.client.vulkan.cull.GpuCull;
import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiDrawBatch.class)
public abstract class MultiDrawBatchMixin {
	@Inject(method = "clear", at = @At("HEAD"))
	private void vulcan$release(CallbackInfo ci) {
		if (this instanceof CullBatch batch) {
			GpuCull.release(batch);
		}
	}
}
