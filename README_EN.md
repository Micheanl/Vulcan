<div align="center">

<img src="src/main/resources/assets/vulcan/icon.png" width="128" alt="Vulcan">

# Vulcan

**GPU-driven rendering optimizations for Minecraft's native Vulkan backend**

<p>
  <img src="https://img.shields.io/badge/Minecraft-26.2-3A7D44?style=for-the-badge" alt="Minecraft 26.2">
  <img src="https://img.shields.io/badge/Vulkan-1.2%2B-A41E22?style=for-the-badge&logo=vulkan&logoColor=white" alt="Vulkan 1.2+">
  <img src="https://img.shields.io/badge/Java-25-437291?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 25">
  <img src="https://img.shields.io/badge/Fabric-0.19.3%2B-DBD0B4?style=for-the-badge" alt="Fabric Loader">
  <img src="https://img.shields.io/badge/License-MIT-555555?style=for-the-badge" alt="MIT">
</p>

<p>
  <img src="https://cdn.simpleicons.org/vulkan" height="34" alt="Vulkan" title="Vulkan API">&nbsp;&nbsp;&nbsp;
  <img src="https://cdn.simpleicons.org/openjdk" height="34" alt="OpenJDK" title="Java 25">&nbsp;&nbsp;&nbsp;
  <img src="https://cdn.simpleicons.org/gradle" height="34" alt="Gradle" title="Gradle">&nbsp;&nbsp;&nbsp;
  <img src="https://fabricmc.net/assets/logo.png" height="34" alt="Fabric" title="Fabric">&nbsp;&nbsp;&nbsp;
  <img src="https://cdn.modrinth.com/data/AANobbMI/icon.png" height="34" alt="Sodium" title="Sodium">
</p>

<a href="README.md">简体中文</a> &nbsp;|&nbsp; <b>English</b>

</div>

---

Vulcan is a Fabric client mod that hooks deep into Minecraft 26.2's native Vulkan backend (blaze3d) and moves terrain rendering from full per-frame CPU submission to GPU self-driving: frustum culling runs in a compute shader, draw counts are decided by GPU atomics and consumed directly through `vkCmdDrawIndexedIndirectCount`, and command data lives in device memory with zero steady-state copies. It also ships a set of zero-configuration pipeline optimizations covering state deduplication, pipeline and shader caching, memory tuning, and low-latency presentation.

> [!NOTE]
> Every feature probes device capabilities at startup and silently falls back to the vanilla path when unsupported: no crashes, nothing to switch off manually.

## Features

| Feature | Description |
| :--- | :--- |
| **GPU terrain culling** | Cooperates with Sodium's `VK_INDIRECT` backend. One `vkCmdDispatch` per render pass: the compute shader frustum-tests every draw command against its section bounds, compacts survivors through atomic counters, and the frame is drawn by `vkCmdDrawIndexedIndirectCount` with GPU-side counts. Commands and bounds reside in device memory, managed by a first-fit arena allocator and re-uploaded only when chunks rebuild. |
| **Render state deduplication** | Intercepts the native render pass's `setPipeline` / `setUniform` / `bindTexture` / `setIndexBuffer` / `setVertexBuffer` and skips the whole call chain when the value is unchanged, removing repeated descriptor and pipeline binds. |
| **Persistent pipeline cache** | Saves and restores the `VkPipelineCache` across launches, validated against vendor / device / pipelineCacheUUID, so pipeline compilation hits the cache from the second launch on. |
| **SPIR-V shader cache** | GLSL compilation output is stored on disk keyed by the SHA-256 of the source, skipping repeated shaderc work; files are magic-number checked and corrupt entries invalidate themselves. |
| **Memory and device tuning** | Detects and enables `VK_EXT_memory_priority` / `VK_EXT_pageable_device_local_memory` / `VK_KHR_maintenance4` plus Vulkan 1.2 `drawIndirectCount`; render attachments get top residency priority and large attachments receive dedicated allocations. |
| **Low-latency presentation** | Prefers the `MAILBOX` present mode when vsync is off: tear-free with lower latency. |

## The Culling Pipeline

```mermaid
flowchart LR
    RL["Sodium render lists"] --> RC["record<br>32 B of metadata per region"]
    RC -. "upload only on chunk rebuild" .-> AR[("resident device memory<br>commands and bounds")]
    AR --> CS["single vkCmdDispatch<br>frustum test and atomic compaction"]
    RC --> CS
    CS --> DR["vkCmdDrawIndexedIndirectCount<br>drawn with GPU-side counts"]
    classDef cpu fill:#0F172A,stroke:#334155,color:#E2E8F0
    classDef gpu fill:#A41E22,stroke:#7F1519,color:#FFFFFF
    classDef mem fill:#334155,stroke:#64748B,color:#F1F5F9
    class RL,RC cpu
    class CS,DR gpu
    class AR mem
```

The CPU's per-frame job shrinks to writing region metadata and recording one dispatch; culling happens on the GPU against the exact current frustum, and commands outside it are discarded before they ever reach the draw stage.

## Optimization Comparison

### Against the stock Sodium path

| Per-frame work | Stock Sodium (VK backend) | Vulcan GPU culling |
| :--- | :--- | :--- |
| Command data transfer | Every visible region `memcpy`s all commands into a mapped ring buffer each frame | Resident in device memory, zero steady-state copies, uploaded only on chunk rebuild |
| Frustum culling | CPU, section-level, while building render lists | Adds GPU per-command culling on top, matching the exact frustum every frame |
| Draw count | Fixed on CPU (`vkCmdDrawIndexedIndirect`) | Counted atomically on GPU (`vkCmdDrawIndexedIndirectCount`) |
| Commands outside the frustum | Still submitted to the GPU | Discarded during the dispatch |
| CPU bytes written per region per frame | Full command array | 32 bytes of metadata |

### Three architecture iterations

Fixed per-pass cost (N = visible regions):

| Cost | v1: dispatch per region | v2: single dispatch | v3: resident memory |
| :--- | :---: | :---: | :---: |
| `vkCmdDispatch` | N | 1 | 1 |
| Descriptor updates (push descriptor) | N | 1 | 1 |
| Push constant writes | N | 1 | 1 |
| Command and bounds upload | Full, every frame | Full, every frame | 0 at steady state |

v2 replaces per-region binding with a region metadata table plus an in-shader binary search; v3 moves the input buffers into a resident device-memory arena where freed ranges are reclaimed two frames late, strictly aligned with the double-buffer parity.

### Measured Numbers

<div align="center">
<table>
  <tr>
    <td align="center"><h3>~29 µs</h3><sub>GPU culling per frame<br>44 regions / 1200 commands</sub></td>
    <td align="center"><h3>+81%</h3><sub>total GPU time growth<br>across a 300x command increase</sub></td>
    <td align="center"><h3>0 copies</h3><sub>steady-state command<br>upload per frame</sub></td>
    <td align="center"><h3>1</h3><sub>dispatch and memory barrier<br>per render pass</sub></td>
  </tr>
</table>
</div>

The main menu scene (2 regions / 4 commands) culls in about 16 µs of GPU time; the first frame after world load spikes to 284 µs of CPU time for the full resident upload, then settles to a steady 37 to 44 µs.

> [!NOTE]
> All numbers were collected with Vulkan validation layers enabled throughout; real gameplay overhead is lower. They vary with hardware and scene and are meant for path-to-path comparison.

## Getting Started

| Dependency | Version |
| :--- | :--- |
| Minecraft | 26.2 (Vulkan backend) |
| Fabric Loader | ≥ 0.19.3 |
| Java | ≥ 25 |
| Fabric API | any matching version |
| Sodium | 0.9.0+mc26.2 |

```bash
./gradlew build
```

The jar lands in `build/libs/vulcan-0.01-fabric.jar`; drop it into `.minecraft/mods/`.

> [!TIP]
> GPU culling is off by default. Enable it with the JVM argument `-Dvulcan.gpucull=cull`, and add `-Dvulcan.gpucull.stats=true` for live timing statistics.

## Runtime Configuration

| System property | Value | Effect |
| :--- | :--- | :--- |
| `vulcan.gpucull` | `cull` | Enable GPU frustum culling with indirect count draws |
| | `copy` | GPU pass-through copy mode without culling, for A/B debugging |
| | unset | GPU culling off; all other optimizations stay active |
| `vulcan.gpucull.stats` | `true` | Log GPU and CPU timings plus culling scale every 2 seconds |

## Compatibility and Fallback Behavior

- If the device lacks `drawIndirectCount`, GPU culling disables itself entirely and terrain takes Sodium's stock path.
- Translucent passes keep the CPU-sorted path under culling mode and never go through GPU compaction, preserving blend order.
- Memory extensions are probed individually; a missing one only disables its own tuning while everything else stays active.
- Pipeline and SPIR-V caches self-invalidate on corruption or a GPU change; no manual cleanup needed.

## License and Author

Developed by **Micheanl Chen** and released under the [MIT License](LICENSE): free to use, modify, and distribute, as long as the copyright notice is kept.

<div align="center">

<img src="https://www.khronos.org/assets/images/api_logos/vulkan.svg" height="44" alt="Vulkan">

<sub>Vulkan and the Vulkan logo are registered trademarks of the Khronos Group Inc. Minecraft is a trademark of Mojang Studios; this project is not affiliated with Mojang.</sub>

</div>
