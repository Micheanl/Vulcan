package com.micheanl.vulcan.client.vulkan.cull;

public interface CullBatch {
	int NONE = -1;
	int BOUNDS_STRIDE = 16;

	long vulcan$commands();

	long vulcan$bounds();

	void vulcan$mark(int slot, long commandOffset);

	int vulcan$slot();

	long vulcan$commandOffset();

	int vulcan$inputBase();

	int vulcan$inputCount();

	void vulcan$setInput(int base, int count);
}
