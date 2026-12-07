# 播放器调色、滤镜与美颜

本文是给播放器加「调色 / 滤镜 / 美颜」的设计方案与选型记录，先于编码提交评审。

## 实现状态（2026-12-03）

- 已落地 Tier A（mpv 均衡器 + 预设）、Tier B（色温/色调/vibrance/lift/gain/暗角/颗粒/锐化）
  与美颜 v1（磨皮/美白/红润）。
- 新增「画面」面板：底栏/设置入口、预设、滑块、美颜三档、去色带与重置；参数按设备本地保存。
- 两端均已通过 `:app:compileDebugKotlin` 与 `:desktopApp:compileKotlinDesktop`，新增
  `VideoEffectsTest` 通过。
- **仍待真机视觉验证**：SDR/HDR 实际观感、`vo=libmpv` 的纹理参数路径、4K 美颜帧率。
- 未实现：3D LUT、瘦脸/大眼与信息流美颜。

### 2026-12-04 修正

- 修复 `piko_scale()` 里 `HOOKED_size.x / 1280` 的 GLSL `float / int` 隐式转换错误。
  该错误会让整份着色器编译失败，表现为 Tier B 调色与美颜完全不生效；已用
  `glslangValidator` 对 uniform 与 texture 两条路径做过真实编译校验。
- 美颜从两遍半分辨率模糊改为单 pass 内联 9 抽样低频层，减少多 pass 失败面，
  同时提高默认磨皮/美白强度并放宽肤色窗口。
- 画面面板拆成「调色 / 美颜」两页，窄屏底栏常驻画面入口，竖屏面板降到约半屏，
  并加入「按住对比原片」与着色器状态提示。

### 2026-12-07 画面预览与 A/B

- **当前帧预设缩略图**：打开「画面」面板时后端截取一帧原片，预设置画廊用该帧做底，
  再叠加各风格的近似色彩矩阵。截图固定 `screenshot-sw=yes` + `video` 模式，
  不包含用户着色器、字幕与 OSD，因此缩略图不会被当前效果污染。
- **A/B 分屏**：着色器增加 `piko_split`（1 为关闭），左侧输出原片、右侧输出完整效果，
  中间做 2px 羽化。面板打开时开启，关闭面板后仍保留，画面顶部提供「退出 A/B」。
- **分屏与 Tier A**：`MAINPRESUB` 在 mpv 均衡器之前，若只比较着色器，左侧仍会被
  brightness/contrast/saturation/gamma/hue 影响。分屏期间后端把这五个属性清零，
  改由着色器内的同名参数执行；关闭分屏后恢复 mpv 均衡器，普通播放路径不变。
- **直方图推荐强度**：截帧后在小样本上计算 16 桶亮度直方图、均值、P5/P95 与高光/暗部
  裁剪比例。`PresetAdvisor` 按动态范围、亮度与裁剪比例给出保守建议，界面只显示
  「推荐 xx%」与一键采用，不自动改用户参数。
- **纹理参数路径**：Android `gpu-next` 用 `glsl-shader-opts` 更新分屏参数，不重写文件；
  桌面 `vo=libmpv` 仍走纹理参数，拖动分屏时按约 30Hz 节流写新着色器文件，文件轮转与
  清理沿用 `MpvEffectsShaderSession`。

## 结论

- **基础调色与滤镜：好弄。** 两端播放内核都是 mpv，mpv 自带亮度、对比度、饱和度、伽马、色相五个
  视频均衡器属性，由 GPU 色彩矩阵/libplacebo 在正确的色彩阶段执行，不打断硬解、不需要着色器文件。
  一套预设加上滑块，MVP 大约 `3–4 人日`（含双端 UI、五语言与测试）。
- **真正意义的滤镜（色温/色调、暗角、颗粒、锐化、胶片感）：中等。** 需要自定义 mpv 用户着色器，
  但仓库里已经有 VR 反投影着色器的完整先例（两条参数下发路径、pass 尺寸、文件轮转、和硬解共存），
  复用这套地基即可，不需要从零搭。`4–5 人日`。
- **磨皮 + 美白：中等偏难，但可做。** 成熟算法是「频率分离 + 肤色掩码 + Sobel 边缘门控 + 肤色区
  gamma 提亮」，有可直接参考的 MIT 实现。移动端要限 pass 分辨率。`3–5 人日`。
- **瘦脸 / 大眼：不建议放进首版。** 需要人脸关键点检测（ML Kit / MediaPipe）、帧回读、异步坐标
  映射，属于独立项目（`2–4 周`），且会引入模型依赖与延迟问题。
- **最关键的硬约束：Piko 两端打包的 FFmpeg 都没有视频滤镜。** Android `libavfilter.so` 只有
  155 KB、桌面 259 KB，均为桩库，`eq` / `unsharp` / `colorbalance` / `curves` 等滤镜全部不存在。
  网上大量 mpv 滤镜方案（`vf=eq`、`vf=unsharp`、`mpv-live-filters`）在 Piko 上**直接不可用**；
  而且即使有，`vf` 走 CPU 会把零拷贝硬解拉回内存，4K 必掉帧。
  所以路线必须是 **mpv 内置均衡器属性 + GPU 用户着色器**。

## 现状与硬约束

### 播放器栈

| 端 | 播放内核 | 视频输出 | 现状 |
| --- | --- | --- | --- |
| Android | `dev.jdtech.mpv:libmpv` 1.0.0（mpv 0.42.0 / libplacebo 7.387 / FFmpeg 9.0.2） | 默认 `vo=gpu`；VR 时 `vo=gpu-next,gpu` | 已有 VR 用户着色器、`gpu-dumb-mode=no` |
| Desktop | MediaMP 0.5.0（mpv 0.41.0） | `vo=libmpv`（MediaMP 托管窗口） | 同一套 VR 着色器，走纹理参数回退路径 |

现有可复用资产：

- `shared/.../media/player/PlaybackBackend.kt`：播放后端接口，VR 的 `supportsVrMode` / `vrMode` /
  `setVrMode` 是本次要照抄的接缝。
- `shared/.../jvmSharedMain/.../MpvVrShader.kt`：`MAINPRESUB` 着色器生成、`//!PARAM` 下发、
  `4x1 rgba8` 纹理参数回退、pass 尺寸限幅、`MpvVrShaderSession` 文件轮转与清理。
- `app/.../VrApplyQueue.kt`：高频更新压成单线程最新值的队列。
- `ui/.../player/PlayerSheets.kt`：`PlayerSettingsPanel` 的分节与滑块范式。

### 实测约束

1. **没有 FFmpeg 视频滤镜。** 两端 `libavfilter` 都是桩库，`vf` 里没有任何图像滤镜。
   不要在实现里引用 `vf=eq`、`unsharp`；`deband` 是 mpv 自带选项，另说。
2. **mpv 自带视频均衡器可用且是 GPU 侧执行。**
   `brightness` / `contrast` / `saturation` / `gamma` / `hue` 五个属性，范围 `-100..100`（float）。
   `vo_gpu` 在 YUV→RGB 的 `mp_csp_equalizer` 色彩矩阵里执行；`gpu-next` 交给 libplacebo 的
   `color_adjustment`。二者都在解码后的 GPU 管线内，**保持零拷贝硬解，不额外占 CPU**。
3. **用户着色器 `MAIN` / `MAINPRESUB` 的色彩空间：**
   libplacebo 文档明确为“转换到 RGB 之后、线性化与缩放之前”。SDR 片源在这里仍是
   源传递函数编码（近似 gamma 空间），正适合肤色掩码与磨皮；**HDR（PQ/HLG）在这里是 PQ/HLG
   编码，不是线性光**，肤色阈值会失准，美颜需要按 `video-params/gamma` 禁用或单独调参。
4. **`//!PARAM` 的运行时更新：**
   当前两端的 mpv 0.41/0.42 中，`vo=gpu` 与 `vo=gpu-next` 均支持 float/int 参数，通过 `glsl-shader-opts` 更新，
   暂停时也会重绘。桌面走 `vo=libmpv`，是否接受 `glsl-shader-opts` 需要在 P0 验证；不接受就沿用
   VR 的纹理回退。按文件名前缀可只更新指定着色器：`<shader>/<param>=<value>`。
5. **多着色器顺序。**
   `glsl-shaders` 是按列表顺序执行的。现有 VR 代码用 `change-list glsl-shaders set <单个路径>`，
   一旦叠加滤镜会把对方清掉，必须改成链式管理。
6. **字幕不受影响。**
   `MAINPRESUB` 在字幕叠加前执行；默认 `blend-subtitles` 未开启时字幕不会被调色。

## 方案选型

| 方案 | 可行性 | 代价 | 结论 |
| --- | --- | --- | --- |
| mpv 自带均衡器属性 | 两端都可用，GPU 侧，零拷贝 | 只有 5 个全局旋钮，无肤色/暗角/颗粒 | **基础调色首选** |
| mpv 用户着色器（`MAINPRESUB`） | 已有 VR 先例，两端都可用 | 需要着色器与参数下发基建 | **完整滤镜/美颜首选** |
| FFmpeg `vf` 滤镜 | Piko 打包里滤镜不存在；且打断硬解 | 不可用 | 否决 |
| 应用层自绘 GPU 图层 | 拿不到 mpv 的渲染帧 | 需要自己解码/合成 | 否决 |
| AndroidX Media3 Effect | 依赖迁移播放内核 | 与 mpv 栈不兼容 | 否决 |
| 人脸关键点美颜（GPUPixel/MediaPipe） | 需帧回读 + 推理 + 坐标映射 | 独立项目，延迟与包体成本 | 首版不做 |

推荐分两层落地：

- **Tier A（先做）**：mpv 五个均衡器属性 + 预设 + 滑块 + 持久化。风险极低，先把交互和验收跑通。
- **Tier B（再做）**：一个 `MAINPRESUB` 着色器，补齐色温/色调、vibrance、lift/gamma/gain、
  暗角、颗粒、锐化，以及磨皮/美白。与 Tier A 的五个属性共存：均衡器先做全局校准，着色器做风格化。

## 架构设计

### 状态模型

放在 `shared/src/commonMain/kotlin/dev/piko/shared/media/player/VideoEffects.kt`，与 `VrModeState`
同级、同样只读投影给 UI：

```kotlin
data class VideoEffects(
    val enabled: Boolean = false,
    val preset: GradePreset = GradePreset.Original,
    // Tier A：直接映射 mpv 属性，-1f..1f 在 UI 层展示为 -100..100
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val gamma: Float = 0f,
    val hue: Float = 0f,
    // Tier B：着色器参数，-1f..1f 或 0f..1f
    val temperature: Float = 0f,   // 蓝 <-> 琥珀
    val tint: Float = 0f,          // 绿 <-> 品红
    val vibrance: Float = 0f,
    val lift: Float = 0f,
    val gain: Float = 0f,
    val vignette: Float = 0f,
    val grain: Float = 0f,
    val sharpen: Float = 0f,
    val beauty: BeautyState = BeautyState(),
    val deband: Boolean = false,
)

data class BeautyState(
    val enabled: Boolean = false,
    val smooth: Float = 0.5f,   // 磨皮
    val whiten: Float = 0.3f,   // 美白
    val rosy: Float = 0f,       // 红润
    val quality: BeautyQuality = BeautyQuality.Auto,
)

enum class GradePreset { Original, Natural, Vivid, Cinematic, Warm, Cool, Vintage, Mono, Custom }
enum class BeautyQuality { Auto, PowerSaver, Standard, High }
```

约束：

- `normalized()` 统一限幅（照抄 `VrModeState.normalized()` 的写法），避免滑块越界/NaN。
- 预设 = 一组固定参数；用户拖动任一滑块即切到 `Custom`，与原预设解耦。
- 启用状态与参数跨集保留；是否跨进程记忆由设备本地偏好决定（见“持久化”）。

### 后端接缝

`PlaybackBackend` 增加与 VR 对称的成员：

```kotlin
val supportsVideoEffects: Boolean get() = false
val videoEffects: VideoEffects get() = VideoEffects()
fun setVideoEffects(effects: VideoEffects) = Unit
```

`PlayerScreenState` 持有 `videoEffects`，`updateVideoEffects()` 负责归一化后下发给后端；
换集时**不重置**（与 VR 的“换集回正”不同，调色是持续偏好）。UI 只读 `State`，不直接改后端。

### 着色器组合与执行顺序

不要把 VR 和调色合并成一份巨大的着色器文件，也不要让 VR 的 `set` 覆盖滤镜。新增一个很小的
着色器链管理器，固定顺序：

```text
[ piko_vr_<seq>.glsl ]  ->  [ piko_fx_<seq>.glsl ]
   反投影（仅 VR 开）          调色（+ 美颜多 pass）
```

原因：

- 调色与美颜要作用在**透视后的画面**上；肤色掩码、暗角、锐化在鱼眼/等距柱状源上都会失真。
- VR 与滤镜互不牵连，单独开关只重建自己那一份，减少重编译。
- VR 的代码可以原样保留，改动面最小。

链管理器（每个后端的 mpv 调用线程内）：

```kotlin
fun rebuildChain() {
    command("no-osd", "change-list", "glsl-shaders", "clr", "")
    if (vrLoaded) command("no-osd", "change-list", "glsl-shaders", "append", vrPath)
    if (fxLoaded) command("no-osd", "change-list", "glsl-shaders", "append", fxPath)
}
```

只在开关/投影/pass 尺寸变化时 `clr + append`；拖动滑块不碰列表。中间可能闪 1 帧，可接受。

### 滤镜着色器

一份文件内可以放多个 `HOOK` pass（按文件顺序执行），参数全局共享：

```glsl
//!PARAM piko_exposure ... (float, -1..1)
//!PARAM piko_temp ...
// 美颜参数...

// pass 1：半分辨率水平模糊（仅美颜开启时执行）
//!HOOK MAINPRESUB
//!BIND HOOKED
//!SAVE PIKO_BLUR_H
//!WIDTH  HOOKED.w 2 /
//!HEIGHT HOOKED.h 2 /
vec4 hook() { ... }

// pass 2：半分辨率垂直模糊
//!HOOK MAINPRESUB
//!BIND HOOKED
//!BIND PIKO_BLUR_H
//!SAVE PIKO_BLUR
//!WIDTH  HOOKED.w 2 /
//!HEIGHT HOOKED.h 2 /
vec4 hook() { ... }

// pass 3：调色 + 美颜合成
//!HOOK MAINPRESUB
//!BIND HOOKED
//!BIND PIKO_BLUR
vec4 hook() { ... }
```

实现要点：

- **调色顺序**：曝光 → 白平衡（温度/色调）→ 对比度（0.5 或亮度为轴）→ lift/gamma/gain →
  饱和度/vibrance → 暗角 → 颗粒 → 锐化。锐化放在最后，避免把颗粒放大。
- **磨皮**：频率分离。`low = 两次可分离高斯（半分辨率）`，`high = orig - low`，
  `out = low + high * (1 - 肤色 * (1 - 边缘) * 强度)`。
- **肤色掩码**：BT.601 YCbCr 窗口 `Cb 77..127`、`Cr 133..173`（255 制），窗口边缘做软过渡。
- **边缘门控**：亮度 Sobel，梯度大处（眉毛、眼镜框、发际线）不磨。
- **美白**：只对肤色区做 gamma 提亮（`gamma = 1 + (0.52 - 1) * 强度`），避免背景惨白。
- **红润**：在肤色区轻微加红/品红，权重同样乘肤色掩码。
- **关闭时早退**：`if (piko_beauty <= 0.001) return HOOKED_tex(HOOKED_pos);`，避免开关美颜触发重编译。
- **GLSL ES 约束**：不要在全局用 uniform 初始化变量；`asin/acos` 入参 clamp；避免动态循环；
  肤色阈值与 gamma 用 `highp`，模糊可用 `mediump`。

### 参数下发

两套，按后端实际能力选：

1. **`//!PARAM` + `glsl-shader-opts`（首选）**
   - `vo=gpu-next`：libplacebo 把参数当 uniform，更新只重绘当前帧，不重编译。
   - `vo=gpu`：mpv 0.41/0.42 支持 float/int 子集；P0 用真机验证。
   - 多着色器时用文件名前缀：`piko_fx_12/temperature=0.3,...`。
2. **`//!TEXTURE` 参数纹理（回退）**
   - 沿用 `MpvVrShader` 的 `rgba8` + 16-bit 定点编码，扩到 `8x2`（32 个 16-bit 槽位）。
   - 每次更新写新序号文件并 `clr/append`，保留最近 4 份，防渲染线程异步读取竞态。
   - 只适合低频更新；滑块更新压到 ~20–30 Hz。

参数编码必须用纯函数实现并单测（编码/解码对称、边界、NaN），不要依赖 GPU 结果做回归。

### 线程与节流

照搬 `VrApplyQueue`：

- 所有 mpv 调用都在后端的 mpv 调用线程上串行执行。
- 滑块每帧可能来多个事件，队列只保留**最新完整状态**，不排队、不丢开关标志。
- `refreshOutput`（换文件、窗口尺寸变化、进出 VR）单独置位，合并时不能被后续滑块覆盖。
- 拖动期间最多 ~60 Hz 下发；回退纹理路径压到 ~20–30 Hz，并在值未变化时跳过。

### 与 VR 共存

测试矩阵必须覆盖：

- VR 开 / 关 × 调色开 / 关 × 美颜开 / 关。
- 先进 VR 再开滤镜、先开滤镜再进 VR、播放中来回切。
- `gpu-next` 与 `gpu` 回退、硬解 / 兼容硬解 / 软解。
- 4K 源 + 1080p 窗口、竖屏、窗口缩放。

需要特别检查：

- 进入 VR 时现有代码会清 `keepaspect`、`panscan`、`video-zoom/pan`；滤镜链不能把这些重置掉。
- VR 的 pass 尺寸（屏幕 ×1.25，且不超过源分辨率）与滤镜的 pass 尺寸要分别计算；滤镜在 VR 之后，
  默认继承 VR 输出尺寸，避免二次放大。
- 退出 VR 时只移除 VR 着色器，滤镜保持。

### 性能与画质

- 调色单 pass 约 1–3 次采样 + 十几条 ALU，1080p 可忽略。
- 锐化 5 tap，1080p 约 1–2 ms（移动端量级）。
- 美颜：半分辨率两遍模糊 + 合成约 10–13 tap/像素当量；1080p 约 4–8 ms，4K 约 4 倍。
- 因此：
  - 美颜默认关闭；
  - pass 尺寸上限 = `min(屏幕 × 1.0, 源分辨率)`，移动端超过 1440p 自动降半分辨率；
  - 提供 `省电 / 标准 / 高清` 三档，`Auto` 按分辨率与是否硬解决定；
  - VR + 美颜 + 4K 同时开启时给一次提示，不静默掉帧。
- 所有效果只在 `MAINPRESUB` 做，保持硬解零拷贝；不要引入 `vf` 或 CPU 回读。

### HDR / 色彩空间

- Tier A 的均衡器由 mpv/libplacebo 在正确阶段应用，HDR 下可直接用。
- Tier B 的着色器在 `MAIN` 阶段拿到的是源传递函数编码（PQ/HLG 也是编码值）：
  - 色彩调整仍可用，但对比度/饱和度的手感与 SDR 不同，预设需要分 SDR/HDR 两套或按 gamma 缩放；
  - 美颜的肤色阈值按 SDR 设计，HDR 下应禁用并在 UI 说明，不要给出错误效果。
- 读取 `video-params/gamma`（`pq` / `hlg` / `bt.1886` / `srgb` …）做分流；未知时按 SDR 处理并记录一次日志。

### 持久化

这是**设备本地显示偏好**，不参与 `PikoSettingsSync`：

- 在 `PikoUserPreferences` 增加一个 JSON 字符串流（照 `localMountsFlow` / `jellyfinServersFlow` 的范式），
  内容为 `VideoEffects` 的序列化。
- 同步补三处实现：`PikoUserPreferences` 接口、Android `SessionManager`（DataStore）、
  `DesktopPikoPreferences`（`DesktopSettingsStore`）。
- 只记忆“上次使用的参数与开关”，不按文件记忆；换账号不影响（这是设备显示偏好）。
- 首次升级默认 `enabled=false`，不改变任何用户的现有观感。

## UI/UX

新增独立面板 `PlayerSheet.Picture`（“画面”），不要把所有滑块塞进现有“播放设置”：

- 入口：底栏新增“画面”按钮；已启用时高亮。窄屏收进“更多”。长按可直接重置。
- 面板结构：
  1. 总开关 + 预设 chips（原片 / 自然 / 鲜活 / 电影 / 暖阳 / 冷调 / 复古 / 黑白）。
  2. 基础滑块：亮度、对比度、饱和度、色温、色调、锐化。双击标签复位。
  3. 风格滑块（折叠）：暗角、颗粒、lift/gamma/gain、vibrance。
  4. 美颜：开关 + 磨皮 / 美白 / 红润 + 强度预设（自然 / 标准 / 强）+ 画质档位。
  5. 底部：`去色带` 开关、`重置`、`对比`（按住临时旁路）。
- 实时预览：滑块直接下参数，不重开文件、不黑帧。
- A/B 对比：按住时把所有参数置中性而不是卸载着色器，松手恢复；避免重编译造成卡顿。
- 文案全部走 `tr(简体, English, 日本語, 한국어, 繁體)` 五语言。
- 无障碍：滑块带可读标签与数值；颜色预设不能只靠色块区分。

## 分阶段实施

| 阶段 | 内容 | 产出 | 预估 |
| --- | --- | --- | --- |
| P0 技术验证 | 真机验证 `vo=gpu` 的 `//!PARAM`、`vo=libmpv` 的 `glsl-shader-opts`、`MAIN` 实际色彩空间、4K 美颜性能、VR 共存 | 一页验证记录 + 关键结论 | 1–2 人日 |
| P1 基础调色 | mpv 五属性 + 预设 + `PlayerSheet.Picture` + 持久化 + 五语言 + 单测 | 可用的调色/滤镜 MVP | 3–4 人日 |
| P2 着色器调色 | 色温/色调、vibrance、lift/gamma/gain、暗角、颗粒、锐化；链管理器与参数下发 | 完整调色能力 | 4–5 人日 |
| P3 美颜 | 磨皮/美白/红润、三档画质、HDR 禁用、性能与真机调参 | 美颜 v1 | 3–5 人日 |
| P4 3D LUT（可选） | `.cube` 解析、3D 纹理打包、LUT 选择/导入、预设管理 | 胶片 LUT | 3 人日 |
| 后续 | 人脸关键点（瘦脸/大眼）、信息流美颜 | 单独立项 | 2–4 周 |

口径：熟悉本仓库的开发者、不含真机反复调参与设计返工。MVP（P0+P1）约 `4–6 人日`；
完整调色 + 美颜（P0–P3）约 `11–16 人日`。

## 测试与验收

纯函数与状态：

- `VideoEffectsTest`：`normalized()` 限幅、预设展开、`Custom` 切换、参数编码/解码对称。
- 参数编码对 NaN/Inf/越界必须稳定，不能把坏值送进 mpv。

Android（真机/模拟器）：

- 打开测试片，逐个开启调色/美颜，断言无 `PlaybackBackendEvent.Error`。
- 截图取样：饱和度拉到 -100 后中心像素三通道应接近；对比度/亮度变化方向正确。
- 播放中拖动滑块，连续 10 秒无卡死、无 `glsl-shaders` 解析错误日志。
- VR 开/关前后切换滤镜，画面不黑、不闪退、字幕不被调色。
- 4K 片源开启美颜，记录 `frame-drop-count` 与主观流畅度。

Desktop：

- 扩展现有 `MediampProxyPlaybackSmokeTest`：`setVideoEffects` 后无异常、参数可读回。
- Windows/macOS/Linux 至少各跑一次（MediaMP 的 `vo=libmpv` 行为可能不同）。

UI：

- `:shots` 增加“画面”面板的宽/窄、深/浅色黄金截图。
- 五语言文案检查，长英文/日文不溢出。

构建门禁：

- `./gradlew :app:compileDebugKotlin`
- `./gradlew :desktopApp:compileKotlinDesktop`
- `./gradlew :shared:desktopTest`、`:ui:desktopTest`

## 风险与未决问题

| 风险 | 影响 | 缓解 |
| --- | --- | --- |
| 桌面 `vo=libmpv` 不接受 `glsl-shader-opts` | 滑块只能走文件轮转，更新频率受限 | P0 验证；保留纹理回退并压到 20–30 Hz |
| gpu-next 与 gpu 的 `MAIN` 色彩空间差异 | 磨皮阈值/对比度手感不一致 | P0 用灰阶测试图验证；按后端分别调参 |
| HDR 片源肤色掩码失准 | 美颜效果错误 | 按 `video-params/gamma` 禁用美颜或单独调参 |
| 移动端 4K 美颜掉帧 | 体验下降 | pass 限分辨率、半分辨率模糊、画质档位、默认关闭 |
| 肤色掩码命中木质/橙色背景 | 背景也被磨皮 | Sobel 门控 + 饱和度约束 + 默认中等强度；后续可加人脸检测 |
| VR 与滤镜链顺序错误 | 暗角/磨皮落在球面源上 | 固定 `[vr, fx]` 顺序，链管理器统一重建 |
| 着色器在部分 GLES 设备编译失败 | 黑屏 | 沿用 VR 的失败回退与日志；效果默认关闭；提供“关闭效果”恢复入口 |
| 直接复制 GPLv3 着色器 | 许可污染 | 公式自行实现；确需复制则按 AGPLv3 兼容性记入 `THIRD_PARTY_NOTICES.md` |

## GitHub 参考项目

| 项目 | 许可 | 可借鉴的点 |
| --- | --- | --- |
| [jdotcollins/mpv-hookdial](https://github.com/jdotcollins/mpv-hookdial) | MIT | **最值得看**：把 `//!PARAM` 变成实时滑块、`glsl-shader-opts` 按文件名前缀下发、预设保存/恢复、`DEFINE/CONSTANT` 的延迟重编译。与本次参数链路几乎一一对应 |
| [hdb/mpv-live-filters](https://github.com/hdb/mpv-live-filters) | MIT | 播放中增删/切换/撤销滤镜栈的命令组织；但 `vf` 滤镜在 Piko 打包里不存在，只能借结构不能借实现 |
| [praneetk96/mpv-filter-presets](https://github.com/praneetk96/mpv-filter-presets) | MIT | 一套完整的预设表（Cinematic / Warm / Cool / Vivid / Vintage…）用亮度/对比度/饱和度/伽马/色相实现，可直接作为 Tier A 的参数基准与“保存/还原”交互参考 |
| [butterw/bShaders](https://github.com/butterw/bShaders) | GPLv3（部分） | 轻量逐像素 look 着色器：曝光、lift、contrast、vibrance、s-curve、黑白。都是 `.hook` 形式，适合把 `#define` 改成 `//!PARAM` 后自研 |
| [wuxiwuhen/obs-beauty-filter](https://github.com/wuxiwuhen/obs-beauty-filter) | MIT | **美颜算法首选参考**：频率分离磨皮 + YCbCr 肤色窗口 + Sobel 边缘门控 + 肤色区 gamma 美白，附带完整参数与公式，移植到 mpv GLSL 成本低 |
| [pixpark/gpupixel](https://github.com/pixpark/gpupixel) | Apache-2.0 | 移动端 GPU 美颜/滤镜的完整功能分类与 GLES 管线（bilateral、美白、腮红、瘦脸），适合做能力盘点与性能预期，不建议直接引入 C++ 引擎 |
| [natural-harmonia-gropius/hdr-toys](https://github.com/natural-harmonia-gropius/hdr-toys) | MIT | gpu-next 下的色彩/传递函数着色器写法，HDR 分流与“不要覆盖 target-peak/icc-profile”的注意事项 |
| [azxcvn/mpv-android-anime4k](https://github.com/azxcvn/mpv-android-anime4k) | GPL-3.0 | Android 上随包分发用户着色器、路径与资源释放的工程做法（已归档，但结构仍可参考） |
| [Tigerest/Tigerest-Theater](https://github.com/Tigerest/Tigerest-Theater) | GPL-2.0 | Kotlin 桌面端嵌入 mpv + gpu-next 的集成方式，可对照 MediaMP 的属性/命令封装 |
| [hooke007/mpv_PlayKit](https://github.com/hooke007/mpv_PlayKit) | 混合 | 中文 mpv 配置与着色器合集，适合挑预设观感与测试片 |
| [mpv 官方文档](https://mpv.io/manual/master/) / [libplacebo custom-shaders](https://github.com/haasn/libplacebo/blob/master/docs/custom-shaders.md) | 文档 | `MAIN` = RGB 转换后、线性化前；`//!PARAM` / `//!TEXTURE` / `WIDTH/HEIGHT/WHEN` 的权威语义 |

## 待确认

1. 首版只做 Tier A（基础调色 + 预设）还是直接做 Tier B（完整滤镜）？
2. 美颜只覆盖主播放器，还是信息流也要？（信息流三播放器同时开效果成本高，建议只对当前活动段生效）
3. 是否需要 3D LUT / 导入 `.cube`？如果需要，建议放在 P4。
4. 瘦脸/大眼是否在路线图内？如果在，需要单独立项评估人脸检测与帧回读。
