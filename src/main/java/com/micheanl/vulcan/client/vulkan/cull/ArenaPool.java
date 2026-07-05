package com.micheanl.vulcan.client.vulkan.cull;

import com.micheanl.vulcan.mixin.client.sodium.ArenaPoolAccessor;
import com.mojang.blaze3d.buffers.GpuBuffer;

public final class ArenaPool {
	private ArenaPool() {
	}

	public static void drain() {
		GpuBuffer[] buffers = ArenaPoolAccessor.vulcan$freeBuffers();

		for (int i = 0; i < buffers.length; i++) {
			if (buffers[i] != null) {
				buffers[i].close();
				buffers[i] = null;
			}
		}

		ArenaPoolAccessor.vulcan$setFreeBufferCount(0);
	}
}
