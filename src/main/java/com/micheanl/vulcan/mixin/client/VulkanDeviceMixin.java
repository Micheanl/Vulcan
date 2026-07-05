package com.micheanl.vulcan.mixin.client;

import com.micheanl.vulcan.client.vulkan.PipelineCacheHolder;
import com.micheanl.vulcan.client.vulkan.PipelineCacheStore;
import com.micheanl.vulcan.client.vulkan.cull.ArenaPool;
import com.micheanl.vulcan.client.vulkan.cull.CullPipeline;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import net.fabricmc.loader.api.FabricLoader;
import org.lwjgl.vulkan.VkDevice;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VulkanDevice.class)
public abstract class VulkanDeviceMixin implements PipelineCacheHolder {
	@Unique
	private static final String SODIUM_ID = "sodium";

	@Shadow
	@Final
	private VkDevice vkDevice;

	@Unique
	private long vulcan$cache;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void vulcan$createCache(CallbackInfo ci) {
		this.vulcan$cache = PipelineCacheStore.create(this.vkDevice);
		CullPipeline.init((VulkanDevice)(Object)this, this.vulcan$cache);
	}

	@Inject(method = "clearPipelineCache", at = @At("HEAD"))
	private void vulcan$flushCache(CallbackInfo ci) {
		PipelineCacheStore.save(this.vkDevice, this.vulcan$cache);
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void vulcan$destroyCache(CallbackInfo ci) {
		if (FabricLoader.getInstance().isModLoaded(SODIUM_ID)) {
			ArenaPool.drain();
		}

		CullPipeline.shutdown((VulkanDevice)(Object)this);
		PipelineCacheStore.save(this.vkDevice, this.vulcan$cache);
		PipelineCacheStore.destroy(this.vkDevice, this.vulcan$cache);
		this.vulcan$cache = 0L;
	}

	@Override
	public long vulcan$pipelineCache() {
		return this.vulcan$cache;
	}
}
