package com.micheanl.vulcan.client.vulkan.cull;

import com.micheanl.vulcan.Vulcan;
import com.mojang.blaze3d.systems.CommandEncoderBackend;
import com.mojang.blaze3d.systems.GpuQueryPool;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import java.util.OptionalLong;

final class CullStats {
	private static final String PROPERTY = "vulcan.gpucull.stats";
	static final boolean ENABLED = Boolean.getBoolean(PROPERTY);
	private static final int MAX_PASSES = 4;
	private static final long LOG_INTERVAL_NANOS = 2_000_000_000L;
	private static final float SMOOTHING = 0.05f;
	private static final float NANOS_PER_MICRO = 1_000.0F;

	private static GpuQueryPool pool;
	private static float timestampPeriod;
	private static final int[] passes = new int[GpuCull.FRAMES];
	private static long frameCpuNanos;
	private static int frameRegions;
	private static int frameCommands;
	private static float gpuEma;
	private static float cpuEma;
	private static float regionsEma;
	private static float commandsEma;
	private static long lastLogNanos;

	private CullStats() {
	}

	static void begin(CommandEncoderBackend backend, int frame) {
		if (!ENABLED || passes[frame] >= MAX_PASSES || !ensurePool()) {
			return;
		}

		backend.writeTimestamp(pool, slot(frame, passes[frame]));
	}

	static void end(CommandEncoderBackend backend, int frame) {
		if (!ENABLED || passes[frame] >= MAX_PASSES || pool == null) {
			return;
		}

		backend.writeTimestamp(pool, slot(frame, passes[frame]) + 1);
		passes[frame]++;
	}

	static void addCpu(long nanos, int regions, int commands) {
		if (ENABLED) {
			frameCpuNanos += nanos;
			frameRegions += regions;
			frameCommands += commands;
		}
	}

	static void rotate(int frame) {
		if (!ENABLED) {
			return;
		}

		if (frameRegions > 0) {
			cpuEma = ema(cpuEma, frameCpuNanos);
			regionsEma = ema(regionsEma, frameRegions);
			commandsEma = ema(commandsEma, frameCommands);
		}

		frameCpuNanos = 0L;
		frameRegions = 0;
		frameCommands = 0;
		readBack(frame);
		log();
	}

	static void destroy() {
		if (pool != null) {
			pool.close();
			pool = null;
		}
	}

	private static void readBack(int frame) {
		int count = passes[frame];
		passes[frame] = 0;
		if (pool == null || count == 0) {
			return;
		}

		long totalTicks = 0L;

		for (int pass = 0; pass < count; pass++) {
			OptionalLong[] values = pool.getValues(slot(frame, pass), 2);
			if (values[0].isEmpty() || values[1].isEmpty()) {
				return;
			}

			totalTicks += values[1].getAsLong() - values[0].getAsLong();
		}

		gpuEma = ema(gpuEma, totalTicks * timestampPeriod);
	}

	private static void log() {
		long now = System.nanoTime();
		if (now - lastLogNanos < LOG_INTERVAL_NANOS || regionsEma == 0.0F) {
			return;
		}

		lastLogNanos = now;
		Vulcan.LOGGER.info(
			"GPU cull [{}]: gpu={}us cpu={}us regions={} commands={}",
			GpuCull.modeName(),
			String.format("%.0f", gpuEma / NANOS_PER_MICRO),
			String.format("%.0f", cpuEma / NANOS_PER_MICRO),
			Math.round(regionsEma),
			Math.round(commandsEma)
		);
	}

	private static boolean ensurePool() {
		if (pool != null) {
			return true;
		}

		VulkanDevice device = CullPipeline.device();
		if (device == null) {
			return false;
		}

		pool = device.createTimestampQueryPool(GpuCull.FRAMES * MAX_PASSES * 2);
		timestampPeriod = device.getDeviceInfo().timestampPeriod();
		return true;
	}

	private static int slot(int frame, int pass) {
		return (frame * MAX_PASSES + pass) * 2;
	}

	private static float ema(float current, float sample) {
		return current == 0.0F ? sample : current + (sample - current) * SMOOTHING;
	}
}
