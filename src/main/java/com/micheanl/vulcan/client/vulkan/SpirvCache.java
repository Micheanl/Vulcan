package com.micheanl.vulcan.client.vulkan;

import com.micheanl.vulcan.Vulcan;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

public final class SpirvCache {
	private static final Path DIR = CacheIo.DIR.resolve("spirv");
	private static final String EXTENSION = ".spv";
	private static final String FORMAT_VERSION = "1";
	private static final String DIGEST_ALGORITHM = "SHA-256";
	private static final int SPIRV_MAGIC = 0x07230203;
	private static final int SPIRV_HEADER_SIZE = 20;

	private SpirvCache() {
	}

	public static @Nullable ByteBuffer load(String source, String kind) {
		Path file = file(source, kind);
		if (!Files.isRegularFile(file)) {
			return null;
		}

		byte[] bytes;

		try {
			bytes = Files.readAllBytes(file);
		} catch (IOException e) {
			Vulcan.LOGGER.warn("Failed to read cached SPIR-V from {}", file, e);
			return null;
		}

		if (bytes.length < SPIRV_HEADER_SIZE
			|| bytes.length % 4 != 0
			|| ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(0) != SPIRV_MAGIC) {
			invalidate(source, kind);
			return null;
		}

		ByteBuffer spirv = MemoryUtil.memAlloc(bytes.length);
		spirv.put(bytes).flip();
		return spirv;
	}

	public static void store(String source, String kind, ByteBuffer spirv) {
		byte[] bytes = new byte[spirv.remaining()];
		spirv.get(0, bytes);
		Path file = file(source, kind);

		try {
			CacheIo.atomicWrite(file, bytes);
		} catch (IOException e) {
			Vulcan.LOGGER.warn("Failed to cache SPIR-V to {}", file, e);
		}
	}

	public static void invalidate(String source, String kind) {
		Path file = file(source, kind);

		try {
			Files.deleteIfExists(file);
		} catch (IOException e) {
			Vulcan.LOGGER.warn("Failed to delete stale SPIR-V cache {}", file, e);
		}
	}

	private static Path file(String source, String kind) {
		MessageDigest digest;

		try {
			digest = MessageDigest.getInstance(DIGEST_ALGORITHM);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}

		digest.update(FORMAT_VERSION.getBytes(StandardCharsets.UTF_8));
		digest.update(kind.getBytes(StandardCharsets.UTF_8));
		digest.update(source.getBytes(StandardCharsets.UTF_8));
		return DIR.resolve(HexFormat.of().formatHex(digest.digest()) + EXTENSION);
	}
}
