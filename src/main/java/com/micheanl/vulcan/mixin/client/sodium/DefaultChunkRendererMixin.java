package com.micheanl.vulcan.mixin.client.sodium;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.micheanl.vulcan.client.vulkan.IndirectCountPass;
import com.micheanl.vulcan.client.vulkan.cull.CullBatch;
import com.micheanl.vulcan.client.vulkan.cull.EncoderAccess;
import com.micheanl.vulcan.client.vulkan.cull.GpuCull;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuSampler;
import java.nio.FloatBuffer;
import java.util.Iterator;
import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.gpu.device.context.DrawContext;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import net.caffeinemc.mods.sodium.mixin.core.CommandEncoderAccessor;
import net.caffeinemc.mods.sodium.mixin.core.RenderPassAccessor;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DefaultChunkRenderer.class)
public abstract class DefaultChunkRendererMixin {
	@Unique
	private static final int PLANE_COUNT = 6;

	@Unique
	private static final int SECTION_SHIFT = 4;

	@Unique
	private static final Matrix4f vulcan$viewProjection = new Matrix4f();

	@Unique
	private static final Vector4f vulcan$plane = new Vector4f();

	@Unique
	private static int vulcan$sectionIndex;

	@Inject(method = "rotate", at = @At("HEAD"))
	private void vulcan$rotate(CallbackInfo ci) {
		GpuCull.rotate();
	}

	@ModifyExpressionValue(
		method = "fillCommandBuffer",
		at = @At(value = "INVOKE", target = "Lnet/caffeinemc/mods/sodium/client/util/iterator/ByteIterator;nextByteAsInt()I")
	)
	private static int vulcan$captureSection(int sectionIndex) {
		vulcan$sectionIndex = sectionIndex;
		return sectionIndex;
	}

	@WrapOperation(
		method = "fillCommandBuffer",
		at = {
			@At(
				value = "INVOKE",
				target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/DefaultChunkRenderer;addLocalIndexedDrawCommands(Lnet/caffeinemc/mods/sodium/client/gpu/device/batch/MultiDrawBatch;JI)V"
			),
			@At(
				value = "INVOKE",
				target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/DefaultChunkRenderer;addSharedIndexedDrawCommands(Lnet/caffeinemc/mods/sodium/client/gpu/device/batch/MultiDrawBatch;JI)V"
			)
		}
	)
	private static void vulcan$captureBounds(MultiDrawBatch batch, long pMeshData, int mask, Operation<Void> original) {
		int start = batch.size;
		original.call(batch, pMeshData, mask);
		if (batch instanceof CullBatch cull) {
			GpuCull.writeBounds(
				cull,
				start,
				batch.size,
				LocalSectionIndex.unpackX(vulcan$sectionIndex) << SECTION_SHIFT,
				LocalSectionIndex.unpackY(vulcan$sectionIndex) << SECTION_SHIFT,
				LocalSectionIndex.unpackZ(vulcan$sectionIndex) << SECTION_SHIFT
			);
		}
	}

	@Inject(
		method = "render",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/blaze3d/systems/RenderPass;"
		)
	)
	private void vulcan$dispatch(
		ChunkRenderMatrices matrices,
		ChunkRenderListIterable renderLists,
		TerrainRenderPass renderPass,
		CameraTransform camera,
		FogParameters parameters,
		boolean indexedRenderingEnabled,
		GpuSampler terrainSampler,
		GpuBuffer uniformData,
		GpuBuffer sectionTimeInfo,
		CallbackInfo ci
	) {
		if (!GpuCull.active()) {
			return;
		}

		long startNanos = System.nanoTime();
		int regions = 0;
		int commands = 0;
		var backend = ((CommandEncoderAccessor)RenderSystem.getDevice().createCommandEncoder()).sodium$getBackend();
		VkCommandBuffer commandBuffer = ((EncoderAccess)backend).vulcan$commandBuffer();
		boolean translucent = renderPass.isTranslucent();
		GpuCull.beginPass(backend);

		try (MemoryStack stack = MemoryStack.stackPush()) {
			FloatBuffer planes = stack.mallocFloat(PLANE_COUNT * 4);
			vulcan$viewProjection.set(matrices.projection()).mul(matrices.modelView());

			for (int i = 0; i < PLANE_COUNT; i++) {
				vulcan$viewProjection.frustumPlane(i, vulcan$plane);
				planes.put(vulcan$plane.x()).put(vulcan$plane.y()).put(vulcan$plane.z()).put(vulcan$plane.w());
			}

			Iterator<ChunkRenderList> iterator = renderLists.iterator(translucent);

			while (iterator.hasNext()) {
				ChunkRenderList renderList = iterator.next();
				var region = renderList.getRegion();
				if (region.getStorage(renderPass) == null) {
					continue;
				}

				MultiDrawBatch batch = region.getCachedBatch(renderPass);
				if (batch.isEmpty() || !(batch instanceof CullBatch cull)) {
					continue;
				}

				float x = (region.getOriginX() - camera.intX) - camera.fracX;
				float y = (region.getOriginY() - camera.intY) - camera.fracY;
				float z = (region.getOriginZ() - camera.intZ) - camera.fracZ;
				if (GpuCull.record(cull, batch.size, translucent, x, y, z)) {
					regions++;
					commands += batch.size;
				}
			}

			GpuCull.dispatch(commandBuffer, planes);
		}

		GpuCull.endPass(backend, System.nanoTime() - startNanos, regions, commands);
	}

	@WrapOperation(
		method = "render",
		at = @At(
			value = "INVOKE",
			target = "Lnet/caffeinemc/mods/sodium/client/gpu/device/batch/MultiDrawBatch;draw(Lnet/caffeinemc/mods/sodium/client/gpu/device/context/DrawContext;)V"
		)
	)
	private void vulcan$draw(MultiDrawBatch batch, DrawContext context, Operation<Void> original) {
		if (batch instanceof CullBatch cull && cull.vulcan$slot() != CullBatch.NONE) {
			IndirectCountPass pass = (IndirectCountPass)((RenderPassAccessor)context.getPass()).getBackend();
			pass.vulcan$drawIndexedIndirectCount(
				GpuCull.commandsSlice(cull.vulcan$commandOffset(), batch.size),
				GpuCull.countSlice(cull.vulcan$slot()),
				batch.size
			);
			cull.vulcan$mark(CullBatch.NONE, 0L);
		} else {
			original.call(batch, context);
		}
	}
}
