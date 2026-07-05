package com.micheanl.vulcan.client.vulkan;

import com.mojang.blaze3d.buffers.GpuBufferSlice;

public interface IndirectCountPass {
	void vulcan$drawIndexedIndirectCount(GpuBufferSlice commands, GpuBufferSlice count, int maxDrawCount);
}
