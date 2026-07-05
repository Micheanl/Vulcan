<div align="center">

<img src="src/main/resources/assets/vulcan/icon.png" width="128" alt="Vulcan">

# Vulcan

**面向 Minecraft 原生 Vulkan 后端的 GPU-driven 渲染优化**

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

<b>简体中文</b> &nbsp;|&nbsp; <a href="README_EN.md">English</a>

</div>

---

Vulcan 是一个 Fabric 客户端 mod。它深度介入 Minecraft 26.2 原生 Vulkan 后端 blaze3d，把地形绘制从每帧 CPU 全量提交推进到 GPU 自主驱动：视锥剔除在 compute shader 中完成，绘制数量由 GPU 原子计数决定并经 `vkCmdDrawIndexedIndirectCount` 直接消费，命令数据常驻显存且稳态零拷贝。此外还附带一组零配置的管线级优化，覆盖状态去重，管线与着色器缓存，显存调优以及低延迟呈现。

> [!NOTE]
> 全部特性在启动时探测设备能力，不支持的项自动回退原版路径：不会崩溃，也无需手动关闭。

## 核心特性

| 特性 | 说明 |
| :--- | :--- |
| **GPU 地形剔除** | 与 Sodium 的 `VK_INDIRECT` 后端协同。每个渲染 pass 仅一次 `vkCmdDispatch`：compute shader 对每条绘制命令做 section 级视锥测试，通过原子计数压实命令流，最终由 `vkCmdDrawIndexedIndirectCount` 以 GPU 侧计数绘制。命令与包围盒常驻显存，由 first-fit 竞技场分配器管理，仅在区块重建时增量上传。 |
| **渲染状态去重** | 拦截原生 RenderPass 的 `setPipeline` / `setUniform` / `bindTexture` / `setIndexBuffer` / `setVertexBuffer`，值未变化时跳过整条调用链，消除重复的描述符与管线绑定。 |
| **管线缓存持久化** | `VkPipelineCache` 跨启动保存与恢复，按 vendor / device / pipelineCacheUUID 校验，二次启动起管线编译直接命中。 |
| **SPIR-V 着色器缓存** | GLSL 编译产物以源码 SHA-256 为键落盘，跳过 shaderc 重复编译；文件魔数校验，损坏自动失效重编。 |
| **显存与设备调优** | 自动探测并启用 `VK_EXT_memory_priority` / `VK_EXT_pageable_device_local_memory` / `VK_KHR_maintenance4` 与 Vulkan 1.2 `drawIndirectCount`；渲染附件获得最高驻留优先级，大尺寸附件独占专用分配。 |
| **低延迟呈现** | 关闭垂直同步时优先选择 `MAILBOX` 呈现模式，不撕裂且延迟更低。 |

## GPU 剔除管线

```mermaid
flowchart LR
    RL["Sodium 渲染列表"] --> RC["record<br>每 region 写入 32 B 元数据"]
    RC -. "仅区块重建时上传" .-> AR[("常驻显存<br>命令与包围盒")]
    AR --> CS["单次 vkCmdDispatch<br>视锥测试与原子压实"]
    RC --> CS
    CS --> DR["vkCmdDrawIndexedIndirectCount<br>按 GPU 计数绘制"]
    classDef cpu fill:#0F172A,stroke:#334155,color:#E2E8F0
    classDef gpu fill:#A41E22,stroke:#7F1519,color:#FFFFFF
    classDef mem fill:#334155,stroke:#64748B,color:#F1F5F9
    class RL,RC cpu
    class CS,DR gpu
    class AR mem
```

CPU 每帧的职责收缩为写入 region 元数据与录制一次 dispatch；剔除在 GPU 上贴着最新视锥逐命令进行，视锥外的命令在到达绘制阶段之前就被丢弃。

## 优化对比

### 与 Sodium 原生路径对比

| 每帧工作 | Sodium 原生（VK 后端） | Vulcan GPU 剔除 |
| :--- | :--- | :--- |
| 命令数据传输 | 每个可见 region 每帧 `memcpy` 全部命令到映射环形缓冲 | 常驻显存，稳态零拷贝，仅区块重建时上传 |
| 视锥剔除 | CPU 在构建渲染列表时做 section 级测试 | 在此之上追加 GPU 逐命令剔除，每帧贴合最新视锥 |
| 绘制数量 | CPU 固定计数（`vkCmdDrawIndexedIndirect`） | GPU 原子计数（`vkCmdDrawIndexedIndirectCount`） |
| 视锥外的命令 | 依然提交给 GPU | dispatch 阶段直接丢弃 |
| 每 region 每帧 CPU 写入 | 完整命令数组 | 32 字节元数据 |

### 三轮架构演进

每 pass 固定开销（N 为可见 region 数）：

| 开销项 | v1 逐 region dispatch | v2 单 dispatch | v3 常驻显存 |
| :--- | :---: | :---: | :---: |
| `vkCmdDispatch` | N | 1 | 1 |
| 描述符更新（push descriptor） | N | 1 | 1 |
| push constants 写入 | N | 1 | 1 |
| 命令与包围盒上传 | 每帧全量 | 每帧全量 | 稳态 0 |

v2 以 region 元数据表加 shader 内二分查找取代逐 region 绑定；v3 将输入缓冲迁入常驻显存竞技场，释放的区间延迟两帧回收，与双缓冲奇偶严格对齐。

### 实测数据

<div align="center">
<table>
  <tr>
    <td align="center"><h3>~29 µs</h3><sub>GPU 剔除耗时每帧<br>44 region / 1200 命令</sub></td>
    <td align="center"><h3>+81%</h3><sub>命令量增长 300 倍时<br>GPU 耗时的全部增幅</sub></td>
    <td align="center"><h3>0 拷贝</h3><sub>稳态每帧<br>命令数据上传</sub></td>
    <td align="center"><h3>1 次</h3><sub>每 pass 的 dispatch<br>与内存屏障</sub></td>
  </tr>
</table>
</div>

主菜单场景（2 region / 4 命令）GPU 耗时约 16 µs；进入世界首帧因常驻缓冲全量上传 CPU 达 284 µs，随后回落到 37 至 44 µs 的稳态。

> [!NOTE]
> 以上数据在 Vulkan validation layers 全程开启下采集，实际游玩开销更低；数值随硬件与场景变化，仅供路径对比参考。

## 快速开始

| 依赖 | 版本 |
| :--- | :--- |
| Minecraft | 26.2（Vulkan 后端） |
| Fabric Loader | ≥ 0.19.3 |
| Java | ≥ 25 |
| Fabric API | 任意匹配版本 |
| Sodium | 0.9.0+mc26.2 |

```bash
./gradlew build
```

产物位于 `build/libs/vulcan-0.01-fabric.jar`，放入 `.minecraft/mods/` 即可。

> [!TIP]
> GPU 剔除默认关闭。添加 JVM 参数 `-Dvulcan.gpucull=cull` 启用；配合 `-Dvulcan.gpucull.stats=true` 可查看实时耗时统计。

## 运行时配置

| 系统属性 | 取值 | 说明 |
| :--- | :--- | :--- |
| `vulcan.gpucull` | `cull` | 启用 GPU 视锥剔除与 indirect count 绘制 |
| | `copy` | GPU 直通复制模式，不剔除，用于对照调试 |
| | 未设置 | 关闭 GPU 剔除，其余优化保持生效 |
| `vulcan.gpucull.stats` | `true` | 每 2 秒输出一行 GPU 与 CPU 耗时及剔除规模统计 |

## 兼容性与降级行为

- 设备不支持 `drawIndirectCount` 时，GPU 剔除自动整体停用，地形走 Sodium 原生路径。
- 半透明 pass 在剔除模式下保留 CPU 排序路径，不参与 GPU 压实，保证混合顺序正确。
- 显存扩展逐项探测，任一缺失只影响对应调优项，其余照常生效。
- 管线与 SPIR-V 缓存在损坏或更换显卡后自动失效重建，无需手动清理。

## 许可与作者

由 **Micheanl Chen** 开发，以 [MIT 许可证](LICENSE)发布：可自由使用，修改与分发，保留版权声明即可。

<div align="center">

<img src="https://www.khronos.org/assets/images/api_logos/vulkan.svg" height="44" alt="Vulkan">

<sub>Vulkan 及其徽标是 Khronos Group Inc. 的注册商标。Minecraft 是 Mojang Studios 的商标，本项目与 Mojang 无关联。</sub>

</div>
