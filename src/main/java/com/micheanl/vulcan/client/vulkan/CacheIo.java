package com.micheanl.vulcan.client.vulkan;

import com.micheanl.vulcan.Vulcan;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.loader.api.FabricLoader;

public final class CacheIo {
	public static final Path DIR = FabricLoader.getInstance().getGameDir().resolve(".cache").resolve(Vulcan.MOD_ID);
	private static final String TEMP_SUFFIX = ".tmp";

	private CacheIo() {
	}

	public static void atomicWrite(Path file, byte[] bytes) throws IOException {
		Files.createDirectories(file.getParent());
		Path temp = file.resolveSibling(file.getFileName() + TEMP_SUFFIX);
		Files.write(temp, bytes);
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}
}
