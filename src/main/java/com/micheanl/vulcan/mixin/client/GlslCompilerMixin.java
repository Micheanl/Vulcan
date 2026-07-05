package com.micheanl.vulcan.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.micheanl.vulcan.client.vulkan.SpirvCache;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.vulkan.glsl.GlslCompiler;
import com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule;
import com.mojang.blaze3d.vulkan.glsl.ShaderCompileException;
import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(GlslCompiler.class)
public abstract class GlslCompilerMixin {
	@WrapMethod(method = "createIntermediary")
	private IntermediaryShaderModule vulcan$cacheSpirv(String filename, String source, ShaderType type, Operation<IntermediaryShaderModule> original) {
		ByteBuffer cached = SpirvCache.load(source, type.name());
		if (cached != null) {
			try {
				return IntermediaryShaderModule.createFromSpirv(filename, cached);
			} catch (ShaderCompileException e) {
				MemoryUtil.memFree(cached);
				SpirvCache.invalidate(source, type.name());
			}
		}

		IntermediaryShaderModule module = original.call(filename, source, type);
		ByteBuffer spirv = module.spirv();
		if (spirv != null) {
			SpirvCache.store(source, type.name(), spirv);
		}

		return module;
	}
}
