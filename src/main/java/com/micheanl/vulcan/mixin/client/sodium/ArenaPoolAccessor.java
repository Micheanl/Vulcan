package com.micheanl.vulcan.mixin.client.sodium;

import com.mojang.blaze3d.buffers.GpuBuffer;
import net.caffeinemc.mods.sodium.client.gpu.arena.GlBufferArena;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GlBufferArena.class)
public interface ArenaPoolAccessor {
	@Accessor("freeBuffers")
	static GpuBuffer[] vulcan$freeBuffers() {
		throw new AssertionError();
	}

	@Accessor("freeBufferCount")
	static void vulcan$setFreeBufferCount(int count) {
		throw new AssertionError();
	}
}
