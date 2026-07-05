package com.micheanl.vulcan.client.vulkan.cull;

import it.unimi.dsi.fastutil.longs.LongArrayList;

final class CullArena {
	private final LongArrayList free = new LongArrayList();

	CullArena(int capacity) {
		this.free.add(pack(0, capacity));
	}

	int alloc(int count) {
		for (int i = 0; i < this.free.size(); i++) {
			long range = this.free.getLong(i);
			int available = count(range);
			if (available < count) {
				continue;
			}

			int base = base(range);
			if (available == count) {
				this.free.removeLong(i);
			} else {
				this.free.set(i, pack(base + count, available - count));
			}

			return base;
		}

		return -1;
	}

	void release(long packed) {
		int base = base(packed);
		int count = count(packed);
		int index = 0;

		while (index < this.free.size() && base(this.free.getLong(index)) < base) {
			index++;
		}

		boolean mergePrev = index > 0 && base(this.free.getLong(index - 1)) + count(this.free.getLong(index - 1)) == base;
		boolean mergeNext = index < this.free.size() && base + count == base(this.free.getLong(index));

		if (mergePrev && mergeNext) {
			long prev = this.free.getLong(index - 1);
			this.free.set(index - 1, pack(base(prev), count(prev) + count + count(this.free.getLong(index))));
			this.free.removeLong(index);
		} else if (mergePrev) {
			long prev = this.free.getLong(index - 1);
			this.free.set(index - 1, pack(base(prev), count(prev) + count));
		} else if (mergeNext) {
			long next = this.free.getLong(index);
			this.free.set(index, pack(base, count + count(next)));
		} else {
			this.free.add(index, pack(base, count));
		}
	}

	static long pack(int base, int count) {
		return (long)base << 32 | count;
	}

	private static int base(long range) {
		return (int)(range >>> 32);
	}

	private static int count(long range) {
		return (int)range;
	}
}
