package com.micheanl.vulcan.client.vulkan.cull;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.vulkan.VulkanGpuBuffer;

public final class RawGpuBuffer extends VulkanGpuBuffer {
	public RawGpuBuffer(long vkBuffer, int usage, long size) {
		super(vkBuffer, usage, size);
	}

	@Override
	public void destroy() {
	}

	@Override
	public boolean isClosed() {
		return false;
	}

	@Override
	public void close() {
	}

	@Override
	public GpuBufferSlice.MappedView map(long offset, long length, boolean read, boolean write) {
		throw new UnsupportedOperationException();
	}
}
