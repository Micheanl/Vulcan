package com.micheanl.vulcan.mixin.client.sodium;

import com.micheanl.vulcan.client.vulkan.cull.CullBatch;
import com.micheanl.vulcan.client.vulkan.cull.GpuCull;
import net.caffeinemc.mods.sodium.client.gpu.device.batch.VKIndirectDrawBatch;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VKIndirectDrawBatch.class)
public abstract class VKIndirectDrawBatchMixin implements CullBatch {
	@Unique
	private static final int BOUNDS_ALIGNMENT = 32;

	@Shadow
	@Final
	private long pCommands;

	@Unique
	private long vulcan$pBounds;

	@Unique
	private int vulcan$slot;

	@Unique
	private long vulcan$offset;

	@Unique
	private int vulcan$inputBase;

	@Unique
	private int vulcan$inputCount;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void vulcan$allocBounds(int capacity, CallbackInfo ci) {
		this.vulcan$pBounds = MemoryUtil.nmemAlignedAlloc(BOUNDS_ALIGNMENT, (long)capacity * CullBatch.BOUNDS_STRIDE);
		this.vulcan$slot = CullBatch.NONE;
		this.vulcan$inputBase = CullBatch.NONE;
	}

	@Inject(method = "delete", at = @At("TAIL"))
	private void vulcan$freeBounds(CallbackInfo ci) {
		GpuCull.release(this);
		MemoryUtil.nmemAlignedFree(this.vulcan$pBounds);
	}

	@Override
	public long vulcan$commands() {
		return this.pCommands;
	}

	@Override
	public long vulcan$bounds() {
		return this.vulcan$pBounds;
	}

	@Override
	public void vulcan$mark(int slot, long commandOffset) {
		this.vulcan$slot = slot;
		this.vulcan$offset = commandOffset;
	}

	@Override
	public int vulcan$slot() {
		return this.vulcan$slot;
	}

	@Override
	public long vulcan$commandOffset() {
		return this.vulcan$offset;
	}

	@Override
	public int vulcan$inputBase() {
		return this.vulcan$inputBase;
	}

	@Override
	public int vulcan$inputCount() {
		return this.vulcan$inputCount;
	}

	@Override
	public void vulcan$setInput(int base, int count) {
		this.vulcan$inputBase = base;
		this.vulcan$inputCount = count;
	}
}
