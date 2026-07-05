package com.micheanl.vulcan.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.micheanl.vulcan.client.vulkan.IndirectCountPass;
import com.micheanl.vulcan.client.vulkan.IndirectDraws;
import com.mojang.blaze3d.IndexType;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vulkan.VulkanGpuBuffer;
import com.mojang.blaze3d.vulkan.VulkanRenderPass;
import com.mojang.blaze3d.vulkan.VulkanRenderPipeline;
import java.util.HashMap;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDrawIndexedIndirectCommand;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(VulkanRenderPass.class)
public abstract class VulkanRenderPassMixin implements IndirectCountPass {
	@Shadow
	protected @Nullable VulkanRenderPipeline pipeline;

	@Shadow
	@Final
	protected HashMap<String, GpuBufferSlice> uniforms;

	@Shadow
	@Final
	private VkCommandBuffer commandBuffer;

	@Shadow
	private void pushDescriptors() {
		throw new AssertionError();
	}

	@Unique
	private final HashMap<String, GpuTextureView> vulcan$boundViews = new HashMap<>();

	@Unique
	private final HashMap<String, GpuSampler> vulcan$boundSamplers = new HashMap<>();

	@Unique
	private final GpuBufferSlice[] vulcan$vertexBuffers = new GpuBufferSlice[RenderPass.MAX_VERTEX_BUFFERS];

	@Unique
	private @Nullable GpuBuffer vulcan$indexBuffer;

	@Unique
	private @Nullable IndexType vulcan$indexType;

	@WrapMethod(method = "setPipeline")
	private void vulcan$skipRedundantPipeline(RenderPipeline pipeline, Operation<Void> original) {
		if (this.pipeline == null || this.pipeline.info() != pipeline) {
			original.call(pipeline);
		}
	}

	@WrapMethod(method = "setUniform(Ljava/lang/String;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V")
	private void vulcan$skipRedundantUniform(String name, GpuBufferSlice value, Operation<Void> original) {
		if (!value.equals(this.uniforms.get(name))) {
			original.call(name, value);
		}
	}

	@WrapMethod(method = "setUniform(Ljava/lang/String;Lcom/mojang/blaze3d/buffers/GpuBuffer;)V")
	private void vulcan$skipRedundantUniformBuffer(String name, GpuBuffer value, Operation<Void> original) {
		if (!value.slice().equals(this.uniforms.get(name))) {
			original.call(name, value);
		}
	}

	@WrapMethod(method = "bindTexture")
	private void vulcan$skipRedundantTexture(
		String name, @Nullable GpuTextureView textureView, @Nullable GpuSampler sampler, Operation<Void> original
	) {
		if (textureView != null && sampler != null && this.vulcan$boundViews.get(name) == textureView && this.vulcan$boundSamplers.get(name) == sampler) {
			return;
		}

		original.call(name, textureView, sampler);
		if (textureView != null) {
			this.vulcan$boundViews.put(name, textureView);
			this.vulcan$boundSamplers.put(name, sampler);
		} else {
			this.vulcan$boundViews.remove(name);
			this.vulcan$boundSamplers.remove(name);
		}
	}

	@WrapMethod(method = "setIndexBuffer")
	private void vulcan$skipRedundantIndexBuffer(GpuBuffer indexBuffer, IndexType indexType, Operation<Void> original) {
		if (indexBuffer == this.vulcan$indexBuffer && indexType == this.vulcan$indexType) {
			return;
		}

		original.call(indexBuffer, indexType);
		this.vulcan$indexBuffer = indexBuffer;
		this.vulcan$indexType = indexType;
	}

	@WrapMethod(method = "setVertexBuffer")
	private void vulcan$skipRedundantVertexBuffer(int slot, @Nullable GpuBufferSlice vertexBuffer, Operation<Void> original) {
		boolean tracked = slot >= 0 && slot < this.vulcan$vertexBuffers.length;
		if (tracked && Objects.equals(this.vulcan$vertexBuffers[slot], vertexBuffer)) {
			return;
		}

		original.call(slot, vertexBuffer);
		if (tracked) {
			this.vulcan$vertexBuffers[slot] = vertexBuffer;
		}
	}

	@Override
	public void vulcan$drawIndexedIndirectCount(GpuBufferSlice commands, GpuBufferSlice count, int maxDrawCount) {
		if (!IndirectDraws.supported()) {
			throw new IllegalStateException("drawIndirectCount is not supported by this device");
		}

		if (this.pipeline == null || !this.pipeline.isValid()) {
			throw new IllegalStateException("Pipeline is missing or not valid");
		}

		this.pushDescriptors();
		VK12.vkCmdDrawIndexedIndirectCount(
			this.commandBuffer,
			((VulkanGpuBuffer)commands.buffer()).vkBuffer(),
			commands.offset(),
			((VulkanGpuBuffer)count.buffer()).vkBuffer(),
			count.offset(),
			maxDrawCount,
			VkDrawIndexedIndirectCommand.SIZEOF
		);
	}
}
