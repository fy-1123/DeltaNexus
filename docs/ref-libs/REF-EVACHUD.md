# mtkv_evachud（MinecraftTKV-EVACHUD）分析（参考库）

> 一句话定位：一个**纯客户端**的「逃离塔科夫式」撤离点 HUD 模组——靠自定义二进制通道从服务端拉战局数据，自己光栅化字体、自己算布局、自己画半透明面板。
>
> **本文范围（用户 m00201 限定）**：只写 **Forge 侧接入 + HUD 渲染与排版**。字体光栅化、时间/天气图标、多加载器构建、协议 15 种消息格式**不展开**，需要时只给结论。
> 目的：给 DeltaNexus 0.6.0 的撤离点 HUD（`ExtractHudOverlay`）重构提供可直接抄的数值与算法。

## 0. 事实卡

| 项 | 值 |
| --- | --- |
| 原始 jar | `.lib/mtkv_evachud-1.01.0005-universal.jar`（20,715,944 B） |
| 解包 | `.lib/_extract/mtkv_evachud-1.01.0005-universal/` |
| 共享 core 源码 | `.lib/_extract/_src/evachud/`（50 类 / 4437 行，CFR 0.152） |
| **Forge 1.20.1 胶水源码** | `.lib/_extract/_src/evachud-forge-1.20.1/`（7 类 / 754 行）← 本次新反编译 |
| 许可 | MIT |
| 依赖 | 无硬前置（Fabric 侧 `fabric-api`） |

**为什么以前只看到 50 个类**：`universal.jar` 里 298 个 entry，`META-INF/evachud/adapters/<sha256>.payload` 共 **36 个**，每个 payload 本身就是个 zip，内含 `.bin`（实为 class）。Forge 1.20.1 的渲染胶水（`MinecraftHudCanvas`、`EvacHudForgeClient`、`HudEditorScreenBase`）只在这层 payload 里，共享 core 里根本没有 → 想看清「怎么挂到 Forge 上」必须拆 payload。

## 1. 它解决什么问题（设计意图）

原版 HUD 画不了「一排带倒计时和条件说明的撤离点列表」，而撤离点数量随战局变化、状态实时变（等待/倒计时/已完成/失败原因）。它的做法：

1. **服务端是唯一事实源**：HUD 不自算，只渲染服务端下发的 manifest + 分页点位；客户端另有 `LOCAL_ONLY` 降级态（协商超时后只用本地世界时间/天气，不显示点位）。
2. **一屏最多 11 个点**，超出**服务端分页**下发（每页 11 条，客户端预取下一页）。
3. **展示是"事件"不是"常驻"**：默认只显示 140px 的紧凑倒计时块；按一下键才展开成完整列表，自动轮播完所有页后自动收回——避免长期挡住视野。
4. 一切尺寸按 **1920×1080 设计稿**缩放，与 GUI Scale 解耦。

## 2. 架构分层（只列与渲染相关的）

```
HudCanvas（接口：guiWidth/guiHeight/deviceScale/textWidth/fill/pushClip/popClip/drawText/drawTexture）
   ↑ 唯一实现
MinecraftHudCanvas（GuiGraphics + Minecraft.font 适配，坐标 floor/ceil + 设备像素 snap）
   ↓ 被调用
HudPainter（纯绘制逻辑：紧凑块 / 标题 / 列表行 / 天气；不认识 Minecraft）
   ↑ 输入
HudLayout（纯计算：把 1920×1080 设计稿换算成屏幕矩形，含用户偏移/缩放）
HudVisualState + FailureVisual（纯数据：进度 0..1 与闪烁强度 0..1）
   ↑ 由
HudController（状态机：12 个相位、相位时长、缓动、可见性、页码推进/预取）
```

**关键设计**：`HudPainter`/`HudLayout`/`HudController` **完全不 import 任何 `net.minecraft.*`**（`render/`、`hud/`、`model/` 目录可 grep 验证）。所以：

- 同一套绘制逻辑能跑 Fabric/Forge/NeoForge（各平台只提供一份 `HudCanvas` 实现）；
- 编辑器可以拿同一套 `HudPainter` 画预览（`HudEditorPreview` 直接喂假数据）；
- 单元测试不需要启动游戏。

**对 DN 的启示**：`ExtractHudOverlay` 目前把「取数据 + 排版 + 绘制 + 分页计时」全揉在 242 行的静态 `render` 里。可照这个分层拆成 `ExtractHudLayout`（纯算矩形）+ `ExtractHudPainter`（只吃数据）+ `ExtractHudAnimator`（相位/进度），`GuiGraphics` 只出现在最外层的 adapter 里。

## 3. 数据结构（配置 + 内存模型）

### 3.1 配置 `HudSettings`（record，7 字段）

`.lib/_extract/_src/evachud/sun/tomlol/mtkv_evachud/config/HudSettings.java:183`

```java
public record HudSettings(double mainX, double mainY, double weatherX, double weatherY,
                          double size, double opacity, HudPalette palette) {
    public static final HudSettings DEFAULT = new HudSettings(0,0,0,0, 1.0, 1.0, HudPalette.DEFAULT);
```

构造器强制夹取（**所有非法值静默回落到默认**，不抛异常，这是 HUD 配置该有的行为）：

| 字段 | 区间 | 回落 |
| --- | --- | --- |
| `mainX`/`mainY`/`weatherX`/`weatherY` | `[-1.0, 1.0]`（相对屏幕的**比例**偏移，不是像素） | `0.0` |
| `size` | `[0.25, 2.0]` | `1.0` |
| `opacity` | `[0.1, 1.0]` | `1.0` |

非有限值（NaN/Inf）→ 直接回落默认（`bounded()` 先 `Double.isFinite`）。

### 3.2 色板 `HudPalette`（record，9 槽位 + 4 预设）

槽位顺序固定（0..8）：`header / background / timer / weatherBackground / text / visited / failure / weatherText / title`；`color(int index)` 与 `withColor(int index, int value)` 按 index 读写，index 越界抛 `IllegalArgumentException("Invalid color slot")`。

预设 4 套：`DEFAULT`、`BLUE`、`AMBER`、`MONO`。**DEFAULT 的实际颜色（换算成 8 位十六进制，含 alpha）**：

| 槽位 | 常量 | ARGB |
| --- | --- | --- |
| header 标题条底 | `-646929657` | `0xD970A307`（A=217 半透明琥珀） |
| background 列表行底 | `-1946157056` | `0x8C000000`（A=140 纯黑） |
| timer 倒计时块底 | `-1723316411` | `0x99484745`（A=153 灰） |
| weatherBackground | `Integer.MIN_VALUE` | `0x80000000` |
| text 正常文字 | `-4800057` | `0xFFB6C1C7` |
| visited 已访问文字 | `-8402094` | `0xFF7FCB52`（绿） |
| failure 失败文字 | `-15801` | `0xFFFFC247`（琥珀） |
| weatherText | `-1842218` | `0xFFE3E3D6` |
| title 标题文字 | `-16777216` | `0xFF000000`（黑） |

> 观感总结：**深色半透明底 + 单一琥珀色强调 + 绿色表"已完成"**。与 DN 的 `DnUiTheme`（半透明深色面板、`HOVER_BORDER=0xFFE3B653` 金）色系相近，可以复用 DN 主题常量而不必引入色板。

### 3.3 渲染输入 `HudRenderData`（record）

`render/HudRenderData.java:31`：`(HudVisualState visualState, RaidManifest manifest, PointPage page, WeatherTimeIcon weatherIcon, String worldTime, long serverNowEpochMs, long animationNowNanos)`

**注意**：`HudPainter.paint(canvas, data, failureVisual, settings)` 的第三个参数是 `Function<String, FailureVisual>`（按 pointId 查闪烁状态），不是全局状态——**每行可以有不同的闪烁强度**。

### 3.4 布局结果 `HudLayout`（record，9 个矩形）

`hud/HudLayout.java:8`：`(double scale, Rect compactTimer, Rect header, Rect headerTitle, Rect listClip, Rect weatherPanel, Rect weatherIcon, Point weatherTextOrigin, double rowHeight)`

## 4. 布局算法（`HudLayout`，可直接抄的数值）

### 4.1 设计稿常量（全部 double，单位=设计像素）

`hud/HudLayout.java:9-20`

```java
DESIGN_WIDTH = 1920.0;  DESIGN_HEIGHT = 1080.0;
PANEL_WIDTH = 572.0;    HEADER_HEIGHT = 56.0;   TITLE_WIDTH = 432.0;
TIMER_WIDTH = 140.0;    ROW_HEIGHT = 52.0;      ROW_GAP = 4.0;  COLUMN_GAP = 4.0;
MIN_RASTER_SAFE_ROW_GAP = 2.0;
WEATHER_WIDTH = 140.0;  WEATHER_HEIGHT = 48.0;
```

**11 行正好铺满列表区**：`11 × ROW_HEIGHT(52) = 572 = PANEL_WIDTH` → 列表区是个 **572×572 的正方形**（`row(i)` 的 `rowIndex` 合法区间硬编码为 `[0, 11)`，越界抛异常）。

### 4.2 缩放：两道夹取（**这是最值得抄的一处**）

`hud/HudLayout.java:33-35`

```java
double scale = Math.min(guiW * guiScale / 1920.0, guiH * guiScale / 1080.0) * settings.size();
double maxHeightScale = Math.max(0.0, guiH - 2.0) / 795.0;
scale = Math.min(scale, Math.min(guiW / 572.0, maxHeightScale));
```

- 第一道：按设计稿比例取 `min(宽比, 高比)`，乘用户 `size`。
- 第二道：**再夹一次**，保证面板宽度不超过屏幕（`guiW/572`）、高度留 2px 边距。
- 效果：4K/1080p/GUI Scale 2/3 下都不会溢出，也不会因为屏幕太宽而无限放大。

### 4.3 右上角锚定 + 标题条"从右往左长出来"

`hud/HudLayout.java:36-42`

```java
double right = guiW, top = 0.0;
double timerWidth = 140.0 * scale;
Rect timer = new Rect(right - timerWidth, top, timerWidth, 56.0 * scale);
double visibleTitleWidth = 432.0 * scale * clamp(headerProgress);      // 0..432*scale
Rect header = new Rect(timer.x() - visibleTitleWidth, top, visibleTitleWidth + timerWidth, 56.0*scale);
Rect title  = new Rect(timer.x() - visibleTitleWidth, top, visibleTitleWidth, 56.0*scale);
```

`visibleTitleWidth` 由 `headerProgress`（0→1）驱动，**矩形本身变宽**，配合绘制时的 `pushClip(title)` 实现"标题条从右向左展开"——**不是位移，是裁剪扩张**，所以标题文字和图标在展开过程中位置不动，只是逐步被揭示出来。

列表区：`clip = new Rect(right - 572*scale, top + 56*scale + rowGap, 572*scale, 572*scale)`，`rowGap = max(4*scale, 2.0)`（**最小 2 物理像素**，防止高 GUI Scale 下行间距被压成 0 导致行粘在一起）。

### 4.4 用户偏移：比例 → 像素 + 双向夹取

`hud/HudLayout.java:52-56, 70-72`

```java
private static double clampOffset(double origin, double extent, double viewport, double fraction) {
    return Math.max(0.0, Math.min(viewport - extent, origin + fraction * viewport)) - origin;
}
```

`fraction ∈ [-1,1]`（配置里），乘 `viewport` 得到像素位移，再保证**面板整体不越界**。返回值是**相对默认位置的 delta**，最后统一 `rect.translate(dx, dy)`。主面板与天气块各自独立偏移。

### 4.5 行矩形

`hud/HudLayout.java:63-68`

```java
Rect row(int rowIndex) {   // rowIndex ∈ [0, 11)
    return new Rect(listClip.x(), listClip.y() + rowIndex * rowHeight,
                    listClip.width(), rowHeight - effectiveRowGap(scale));
}
```

`rowHeight = 52*scale`，**行高里已含 gap**，画行底时要减掉 gap → 视觉上行与行之间有 4px 缝。

## 5. 状态机（`HudController`，12 相位）

### 5.1 相位与时长（纳秒常量，逐字）

`hud/HudController.java:17-27`

```java
COMPACT_IN_NANOS   =   400_000_000L;   // 0.40s 紧凑块淡入
COMPACT_HOLD_NANOS = 5_000_000_000L;   // 5.0s  紧凑块停留
HEADER_IN_NANOS    =   520_000_000L;   // 0.52s 标题条展开
LIST_IN_NANOS      =   640_000_000L;   // 0.64s 列表擦出
PAGE_HOLD_NANOS    = 8_000_000_000L;   // 8.0s  每页停留
PAGE_PREFETCH_NANOS= 6_000_000_000L;   // 6.0s  停留到 6s 时预取下一页
PAGE_FADE_NANOS    =   180_000_000L;   // 0.18s 翻页淡出/淡入（各一次）
LIST_OUT_NANOS     =   560_000_000L;   // 0.56s 列表收回
HEADER_OUT_NANOS   =   480_000_000L;   // 0.48s 标题条收回
COMPACT_OUT_NANOS  =   400_000_000L;   // 0.40s 紧凑块淡出
FAILURE_FLASH_NANOS= 2_500_000_000L;   // 2.5s  失败闪烁总时长
```

`HudPhase` 枚举顺序（`hud/HudPhase.java:145`）：`HIDDEN → COMPACT_IN → COMPACT_HOLD → HEADER_IN → LIST_IN → PAGE_HOLD → PAGE_OUT → PAGE_IN → (PAGE_HOLD…) → LIST_OUT → HEADER_OUT → COMPACT_RETURN_HOLD → COMPACT_OUT → HIDDEN`。

**完整一轮时间线**（用户按一下键、共 3 页）：`0.4 + 0.52 + 0.64 + (8+0.18+0.18)×3 + 0.56 + 0.48 + 5 + 0.4 ≈ 33.9s`，其中**列表可见约 25s**。停留 5s 的 `COMPACT_RETURN_HOLD` 是"收回到紧凑块后还能再看一眼倒计时"。

### 5.2 `advance()` 的收敛式状态机

`hud/HudController.java:197-336` 是一个 `for (guard = 0; guard < 16; ++guard)` 的循环：每次算出 `elapsed`，若相位到期就 `transition` 到下一相位并 `continue`，**同一个 tick 内可连跳多个相位**（避免掉帧时卡在过期相位）；超过 16 次仍不收敛就抛 `IllegalStateException("HUD state transition loop did not converge")`。

**相位推进时把 `phaseStartedNanos` 设为"理论边界"而不是 `now`**（如 `transition(COMPACT_HOLD, phaseStartedNanos + 400_000_000L)`）——这样长时间卡顿后的动画不会整体漂移。

### 5.3 可见性：`HudVisualState`（每帧算，不存）

`hud/HudController.java:347-419`

| 相位 | compactAlpha | headerProgress | listProgress | pageAlpha |
| --- | --- | --- | --- | --- |
| `COMPACT_IN` | `easeOutQuad(p)` | 0 | 0 | 0 |
| `COMPACT_HOLD` / `COMPACT_RETURN_HOLD` | 1 | 0 | 0 | 0 |
| `HEADER_IN` | 1 | `easeOutCubic(p)` | 0 | 0 |
| `LIST_IN` | 1 | 1 | `easeOutCubic(p)` | 同 list |
| `PAGE_HOLD` | 1 | 1 | 1 | 1 |
| `PAGE_OUT` | 1 | 1 | 1 | `1 - easeInOutQuad(p)` |
| `PAGE_IN` | 1 | 1 | 1 | `easeInOutQuad(p)` |
| `LIST_OUT` | 1 | 1 | `1 - easeInCubic(p)` | 同 list |
| `HEADER_OUT` | 1 | `1 - easeInCubic(p)` | 1 | 0 |
| `COMPACT_OUT` | `1 - easeInQuad(p)` | — | — | — |

缓动函数（`hud/HudController.java:567-586`）：

```java
easeOutQuad  = 1-(1-v)^2;      easeInQuad  = v^2;
easeOutCubic = 1-(1-v)^3;      easeInCubic = v^3;
easeInOutQuad= v<0.5 ? 2v² : 1-(-2v+2)²/2;
```

`weatherVisible = allowed && compactAlpha > 0`；`raidTimerVisible = permission==SERVER_ON && manifest!=null && compactAlpha>0`（**紧凑块里的战局倒计时只认服务端**）。

### 5.4 翻页：预取 + 焦点页

- `PAGE_HOLD` 到 **6s** 时（`elapsed >= PAGE_PREFETCH_NANOS && pageCount() > 1`）把 `requestedPage = nextSequentialPage()` 交出去预取 → **留 2s 网络余量**，翻页时不出现空页。
- 目标页不可用（`pageAvailable.test` 返回 false）时**原地等**，只把 `requestedPage` 再要一遍，**不推进相位**（不会翻到空页）。
- `pagesCompleted >= pageCount()` 才进入 `LIST_OUT`（轮播完整一轮后自动收）。
- `focusPagePending`：失败事件要求跳到某页时，优先在 `PAGE_HOLD/LIST_OUT/HEADER_OUT` 三个相位插入跳转（`PAGE_OUT` 到目标页）。

## 6. 绘制细节（`HudPainter`，最值得抄的部分）

### 6.1 基线居中常量（**解决"中文垂直不居中"**）

`render/HudPainter.java:83-87`

```java
TITLE_INK_CENTER_FROM_BASELINE      = -3.0;   // 26px 标题
PREFIX_INK_CENTER_FROM_BASELINE     = -1.5;   // 22px「撤离点01 」
BODY_INK_CENTER_FROM_BASELINE       =  1.0;   // 18px 正文
LARGE_TIMER_INK_CENTER_FROM_BASELINE= -1.5;   // 24px 大倒计时
SMALL_TIMER_INK_CENTER_FROM_BASELINE=  0.0;   // 20px 小倒计时
```

`render/HudPainter.java:291-296`

```java
static double centeredBaseline(Rect box, double inkCenterFromBaseline, double textScale) {
    if (textScale <= 0.0) throw new IllegalArgumentException("textScale must be positive");
    return box.y() + box.height() / 2.0 - inkCenterFromBaseline * textScale;
}
```

原理：Minecraft 的 `drawString(x, y)` 里 `y` 是**基线**，而字形墨迹中心不在基线上（中文尤其偏上）。把"墨迹中心相对基线的偏移"写成常量并按 `textScale` 缩放，就能让任意行高下文字都精确居中，**不用手调 +N 像素**。

> DN 现状：`ExtractHudOverlay` 直接用 `textY` 逐行 `+= LINE_H`（`ExtractHudOverlay.java:135-144`），文字在 10px 行高里靠肉眼对齐；`DnUiTheme.drawPanel` 的标题固定 `y + 8`。抄这 5 个常量能直接消掉"标题/正文/数字各偏 1px"的观感问题。

### 6.2 标题条：裁剪扩张 + 固定内容

`render/HudPainter.java:130-143`

```java
canvas.fill(visible.x(), visible.y(), max(0, visible.width() - columnGap), visible.height(), headerColor);
canvas.pushClip(visible.x(), visible.y(), visible.width(), visible.height());
double fullLeft = layout.compactTimer().x() - 432.0 * layout.scale();   // 展开后的左边界（固定）
double iconSize = 30.0 * layout.scale();
canvas.drawTexture(EVAC, fullLeft + 16*scale, iconY, iconSize, iconSize, alpha);
canvas.drawText(CHINESE_TITLE, headerText(page), fullLeft + 56*scale, centeredBaseline(visible,-3.0,scale), 26*scale, titleColor);
canvas.popClip();
```

**内容坐标永远按"完全展开"算**（`fullLeft`），再用逐帧变宽的 `pushClip` 揭示 → 动画期间文字不抖、不改字距。`columnGap=4*scale` 让标题条与倒计时块之间留 4px 缝。

标题文案是**状态推导**而非固定（`render/HudPainter.java:145-150`）：页内任一点 `visited` → 「停留在撤离点内」，否则「找到撤离点」。

### 6.3 列表"擦出"：垂直裁剪高度 = 行数 × 行高 × progress

`render/HudPainter.java:152-168`

```java
double visibleHeight = page.items().size() * layout.rowHeight() * visual.listProgress();
if (visibleHeight <= 0) return;
canvas.pushClip(clip.x(), clip.y(), clip.width(), visibleHeight);   // 只露出前 N 行的一部分
for (int i = 0; i < items.size(); i++) drawRow(canvas, layout, layout.row(i), items.get(i), ...);
canvas.popClip();
```

配合 `listProgress` 的 `easeOutCubic`（0.64s）→ 列表**自上而下展开**，且行内容不做位移（与标题条同一套思路：**只动裁剪，不动内容**）。

### 6.4 单行三段布局

`render/HudPainter.java:170-213`

```
[row.x ──────────────────────── timerX ───── row.right]
 │ ← 16*scale ─→│「撤离点01 」22px│ 名称+原因 18px │←140*scale→│ 小倒计时 20px │
                                 ↑ 左侧块宽 = timerX - 4*scale - row.x
```

- 左块（名称区）底 = `palette.background`；右侧 140*scale 宽的倒计时块底 = `palette.timer`，**但 `TimerMode.UNKNOWN` 时也用 `background`**（`render/HudPainter.java:178`）→ 视觉上"没有倒计时就不画色块"。
- 前缀用 `String.format("撤离点%02d ", ordinal + 1)`（**两位补零**，序号稳定不跳动）。
- 文字色：`visited ? palette.visited : palette.text`；有失败闪烁时用 `HudColors.mixArgb(base, palette.failure, flash)` 逐帧混色。

### 6.5 名称与原因的自适应：省略号二分 + 原因区滚动

`render/HudPainter.java:219-261`

```java
// 1) 名称 + "(原因)" 都放得下 → 全画
if (nameWidth + reasonWidth <= maxWidth) return new FittedBody(name, suffix, reasonWidth, false);
// 2) 放不下 → 名称最多占一半宽度，二分截断加 "…"；原因区拿剩余宽度
double availableNameWidth = Math.max(0.0, maxWidth / 2.0);
String fittedName = ellipsize(canvas, name, size, availableNameWidth);
double reasonViewportWidth = Math.max(0.0, maxWidth - fittedNameWidth);
boolean scrolls = reasonWidth > reasonViewportWidth;
```

`ellipsize` 用**按 code point 的二分**（`value.codePointCount(0, len)` + `offsetByCodePoints`），不是 `substring(0, n)` —— 避免把 emoji/代理对截成半个字：

```java
int low = 0, high = value.codePointCount(0, value.length());
while (low < high) {
    int middle = low + high + 1 >>> 1;
    String candidate = value.substring(0, value.offsetByCodePoints(0, middle));
    if (canvas.textWidth(..., candidate, size) <= available) low = middle; else high = middle - 1;
}
return value.substring(0, value.offsetByCodePoints(0, low)) + "…";
```

原因超宽时**不截断而是横向滚动**（`render/HudPainter.java:263-272`）：

```java
static double conditionScrollOffset(double overflow, long elapsedNanos) {
    if (overflow <= 0 || elapsedNanos <= 1_000_000_000L) return 0.0;   // 先停 1s
    if (elapsedNanos >= 7_000_000_000L) return overflow;               // 7s 时已滚到底
    return overflow * (elapsedNanos - 1e9) / 6.0e9;                    // 1→7s 线性滚完
}
```

绘制时 `pushClip(reasonX, row.y(), reasonViewportWidth, row.height())` 再画 `reasonX - offset`。

> 这条对 DN 很有用：撤离点「条件未满足 / 需要支付 5000」这类原因文本在中英混排下经常超宽，现在 `ExtractHudOverlay` 是 `DnUiTheme.truncatePx` 硬截断（`ExtractHudOverlay.java:139-140`），信息会丢。

### 6.6 失败闪烁：`sin²` 脉冲

`hud/HudController.java:421-436`

```java
long elapsed = nowNanos - flashStartedNanos;
if (elapsed < 0 || elapsed >= 2_500_000_000L) return new FailureVisual(failureReasonVisible, 0.0);
double angle = Math.PI * elapsed / 5.0e8;     // 5e8 ns = 0.5s 半周期
double sine = Math.sin(angle);
return new FailureVisual(failureReasonVisible, sine * sine);   // 0→1→0→1→0… 共 5 个半周期 = 2.5s
```

`sin²` 的好处：**两端斜率平滑**（不会像方波那样硬切），且 2.5s 内闪 2.5 次（正脉冲 2 次 + 半次收尾），不会晃眼。

### 6.7 透明度模型

`hud/HudColors.java:322-326`

```java
public static int withAlpha(int argb, double alphaMultiplier) {
    int alpha = argb >>> 24 & 0xFF;
    int adjusted = (int) Math.round(alpha * clamp01(alphaMultiplier));
    return argb & 0xFFFFFF | adjusted << 24;
}
```

**乘在已有 alpha 上**（不是覆盖）。所以 `0x8C000000` 的行底 × `pageAlpha(0.5)` × `settings.opacity(0.8)` = `A=56`。每帧每个元素都重新算，不缓存 int。

## 7. Forge 1.20.1 接入（`EvacHudForgeClient`，145 行讲完全部接线）

`.lib/_extract/_src/evachud-forge-1.20.1/sun/tomlol/mtkv_evachud/forge/EvacHudForgeClient.java:238-321`

| 接入点 | 写法 | 说明 |
| --- | --- | --- |
| 通道 | `NetworkRegistry.ChannelBuilder.named(id).networkProtocolVersion(()->"1").clientAcceptedVersions(v->true).serverAcceptedVersions(v->true).eventNetworkChannel()` | 裸 `EventNetworkChannel`，**不走 SimpleChannel**；`addListener(this::onPayload)` |
| 渲染 | `@SubscribeEvent onRender(RenderGuiEvent.Post)` → `runtime.render(new MinecraftHudCanvas(event.getGuiGraphics()), System.nanoTime(), MinecraftHudSettings.get())` | 直接拿 `GuiGraphics` 包一层 canvas，**不用 `RegisterGuiOverlaysEvent`** |
| Tick | `TickEvent.ClientTickEvent` + `if (event.phase != Phase.END) return;` | 只在 END 推进状态机，避免一帧两次 |
| 键位 | `RegisterKeyMappingsEvent` 注册两个 `KeyMapping`：`toggle`=O(79)、`editor`=K(75) | 键位在**编辑器打开时被屏蔽** |
| 进出世界 | `ClientPlayerNetworkEvent.LoggingIn/LoggingOut` → `onWorldJoined/onWorldLeft` | 状态机复位 |
| 收包 | `buffer.readableBytes() <= 24576` 才读，`context.enqueueWork(...)` 回主线程，最后 `setPacketHandled(true)` | **超长包直接丢弃**（不抛异常） |
| 发包 | `client.getConnection().send(new ServerboundCustomPayloadPacket(CHANNEL_ID, new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes))))` | 手动包，不用 SimpleChannel 的 `sendToServer` |

**三个值得注意的细节**：

1. **渲染前置条件四连**（`EvacHudForgeClient.java:291`）：
   ```java
   if (client.player == null || client.level == null
       || HudEditorScreen.currentScreen() != null   // 编辑器开着就不画正式 HUD
       || HudEditorScreen.hudHidden()) return;      // F1 隐藏 GUI 时也不画
   ```

2. **按键只吃"按下沿"**（`EvacHudForgeClient.java:280-284`）：
   ```java
   boolean down = HudEditorScreen.currentScreen() == null && this.toggle.isDown();
   if (down != this.wasKeyDown) { this.runtime.onKeyState(down, System.nanoTime()); this.wasKeyDown = down; }
   ```
   而 `HudController.onKeyState` 内部还有一层 `keyArmed`（松开才重新武装，`hud/HudController.java:121-131`）→ **双层防抖**，连按不会连触发。

3. **编辑键用 `while (editorKey.consumeClick())`**（`EvacHudForgeClient.java:276-279`）：`consumeClick` 是队列式，长按不会刷出一堆 Screen。

> **与 DN 的差异**：DN 用 `RegisterGuiOverlaysEvent` + `event.registerAboveAll`（`ExtractHudOverlay.java:76-79`），好处是能和其他 overlay 一起被 Forge 排序/隐藏，坏处是只能拿到 `(gui, graphics, partialTick, screenWidth, screenHeight)`。两边都可，DN 现有做法更符合 1.20.1 惯例，不必改。

## 8. 配置落盘与编辑器（`HudSettingsStore` / `HudEditorScreenBase`）

### 8.1 落盘：`.properties` + 原子替换

`config/HudSettingsStore.java:62-91`：写临时文件 → `Files.move(tmp, target, ATOMIC_MOVE, REPLACE_EXISTING)` → 不支持原子移动则退回普通 `move`；`finally` 里 `deleteIfExists(tmp)`。文件位置 `config/mtkv_evachud-hud.properties`（`minecraft/MinecraftHudSettings.java:23`）。

读的时候**逐字段容错**（`HudSettingsStore.java:34-44`）：每个 `color.N` 单独 `try/catch NumberFormatException` 跳过，`number()` 对 `null`/非法值回落默认 → 配置文件被手改坏也不会整个 HUD 不显示。读失败时记 `loadError`，编辑器会提示 `mtkv_evachud.editor.load_error`。

> DN 对应物是 `DnHudConfig`（`config/deltanexus/core/hud.json`），走 `JsonConfigWriter` 且**首次加载写回默认文件**。DN 的 `hud.json` 更符合"配置可手改"，无需换成 properties；但 evachud 的**逐字段容错**值得学——DN 现在是整份 JSON 解析失败就整体回落默认。

### 8.2 编辑器三页（`HudEditorScreenBase`，289 行）

`.lib/_extract/_src/evachud-forge-1.20.1/sun/tomlol/mtkv_evachud/minecraft/HudEditorScreenBase.java`

| 页 | 控件 | 备注 |
| --- | --- | --- |
| 页 0 位置 | 主/天气切换、X/Y 各一对 `-`/`+`（步进 **0.02**）、「拖拽」进入拖拽模式、「重置位置」 | 拖拽模式下先给两个面板画 `outline`（1px 琥珀框），点击面板内任意点开始拖 |
| 页 1 尺寸 | `size` ±0.05、`opacity` ±0.05、色板预设循环（DEFAULT→BLUE→AMBER→MONO）、重置 | 预设按 `HudPalette.equals` 反查当前索引 |
| 页 2 颜色 | 9 槽位循环选择 + `EditBox` 输入 `%08X`（正则 `[0-9a-fA-F]{8}`）+ 实时色块预览 | 非法输入时 `save` 按钮 `active=false`；输入框边框变红 |

拖拽核心（`config/HudEditorModel.java:163-173`）：

```java
HudSettings neutral = draft.withPosition(false,0,0).withPosition(true,0,0);   // 归零，求"基准矩形"
HudLayout layout = HudLayout.calculate(width, height, guiScale, 1.0, neutral);
Rect base = weather ? layout.weatherPanel() : layout.mainBounds();
double left = clamp(x - grabX, 0, width - base.width());
double top  = clamp(y - grabY, 0, height - base.height());
draft = draft.withPosition(weather, (left - base.x())/width, (top - base.y())/height);
```

**用"归零后的布局"当基准，存比例而不是像素** → 换分辨率/换 GUI Scale 后位置仍然合理。这是 HUD 编辑器该有的做法。

DN 的 `HudEditorScreen`（271 行）目前是**锚点循环 + 像素偏移 ±1 微调**（`src/main/java/com/deltanexus/system/client/hud/HudEditorScreen.java`，锚点 4 种、`offset_x/offset_y` 夹取 ±64），**没有拖拽、没有缩放、没有不透明度、没有色板**。这是最值得照搬的一整块。

## 9. 可借鉴 / 不建议照搬

### 9.1 直接可抄（成本低、收益明确）

| # | 项 | 为什么 |
| --- | --- | --- |
| 1 | **5 个基线居中常量** + `centeredBaseline()` | 一行公式消掉所有"文字不居中"，DN 现在全靠手调 |
| 2 | **设计稿缩放两道夹取**（`min(1920/1080 比) * size`，再夹 `guiW/572` 与 `(guiH-2)/795`） | DN `ExtractHudOverlay` 面板宽度是 `clamp(内容宽, 150, 260)` 像素硬夹，大屏/高 GUI Scale 下比例会飘 |
| 3 | **只动裁剪、不动内容**的展开动画（标题条 + 列表擦出） | 实现简单（两个 `pushClip`），观感提升明显；DN 现在是瞬现 |
| 4 | **翻页 8s 停留 + 6s 预取 + 180ms `easeInOutQuad` 淡出淡入** | DN 现在 `(System.currentTimeMillis()/interval) % pages` 硬切（`ExtractHudOverlay.java:107`），切页无过渡且**与动画时间轴无关**（改间隔会让页码跳变） |
| 5 | **省略号 code-point 二分** + **原因区横向滚动**（停 1s → 6s 滚完 → 停在底） | DN `truncatePx` 硬截断会丢信息 |
| 6 | **`sin²` 失败闪烁**（2.5s / 0.5s 半周期） | DN 只有静态 `TEXT_WARNING` 色，没有"刚刚失败"的即时反馈 |
| 7 | **`withAlpha` 乘在已有 alpha 上** + 每帧现算 | 便于统一做淡入淡出（DN 的 `DnUiTheme` 常量是固定 alpha） |
| 8 | **HUD 编辑器：拖拽 + 比例存储 + size/opacity + 色板预设** | DN 编辑器缺这一整块 |

### 9.2 不要照搬

| 项 | 原因 |
| --- | --- |
| **自研字体光栅化**（`FontRasterization` + 5 个自定义 `FontRole` + `mtkv_evachud:chinese_regular` 等字体资源） | 它这么做是因为要在 3 个加载器 × 66 个 target 上保证中文字形一致。DN 是单一 Forge 1.20.1，原版 `Font` + `Component` 就够；引入自定义字体会带来 20MB 资源与 `zh_cn.json` 键集不一致风险 |
| **自定义二进制协议（15 种消息、`MessageCodec`/`FrameCodec`、时间校准 `ServerClock`）** | DN 已有 `dn6` 包体系（29 包 = C2S 15 + S2C 14）与 `ClientExtractState`，重造一套没有收益 |
| **每 target 一个 `.payload` 的构建方式** | 多加载器专用；DN 单平台不需要 |
| **`11` 这个硬编码**（`PointPage` 最多 11 条、`rowIndex ∈ [0,11)`） | 它是被 572×572 面板尺寸锁死的。DN `DnHudConfig` 的 `extract_page_size` 可配 1..8，**保持可配**，把行高做成"面板高 / 页大小" |
| **`.properties` 配置** | DN 统一 `hud.json` + `JsonConfigWriter`，不引入第二种格式 |
| **`RenderGuiEvent.Post` 直接画** | DN 用 `RegisterGuiOverlaysEvent`，更符合 1.20.1 惯例且能被 `hideGui` 统一管理 |

## 10. 对我们的具体落点（0.6.0 重构清单）

现状：`src/main/java/com/deltanexus/system/client/gui/ExtractHudOverlay.java`（242 行）——右侧竖直居中纯文字面板，`HEADER_H=28 / LINE_H=10 / PAD=5 / MARGIN=6 / MIN_W=150 / MAX_W=260 / RESULT_SHOW_MS=8000`，按 `pointId` 升序 + `extractPageSize`/`extractPageIntervalSeconds` 分页，数据只读 `ClientExtractState`。

建议按以下顺序改（每步独立可验证，不必一次全上）：

1. **P0 拆层**：把 `render()` 里的"排序 + 分页 + 面板尺寸计算"抽成 `ExtractHudLayout`（纯算矩形，`record`），"画标题/行/结果"抽成 `ExtractHudPainter`（只吃 `List<Entry>` + `Rect`）。目标：`GuiGraphics` 只出现在 adapter 一处，为后续单测留口。
2. **P1 动画**：引入 `ExtractHudPhase`（`HIDDEN/COMPACT_IN/COMPACT_HOLD/HEADER_IN/LIST_IN/PAGE_HOLD/PAGE_OUT/PAGE_IN/LIST_OUT/HEADER_OUT`）+ 每帧 `visualState()`；分页改成**状态机驱动**（8s 停留、6s 预取、180ms `easeInOutQuad` 淡出淡入），替换现在的 `System.currentTimeMillis()/interval % pages` 取模。**保留** `extractPageIntervalSeconds` 作为"停留秒数"的配置来源，默认从 5 调到 8。
3. **P1 文字**：抄 5 个基线常量；名称/状态改为"名称最多占一半 + 原因区滚动"，替换 `truncatePx` 硬截断。
4. **P2 失败反馈**：`ClientExtractState.Result` 里"失败"类结果（death/timeout）触发 2.5s `sin²` 闪烁（混色 `TEXT_WARNING`）。
5. **P2 编辑器**：`HudEditorScreen` 加"拖拽模式 + 比例存储 + size/opacity + 色板（复用 `DnUiTheme` 常量做预设）"，配置字段加到 `hud.json`（`extract_x/extract_y/extract_scale/extract_opacity`，全部带区间夹取与逐字段容错）。
6. **P3 可选**：标题条展开动画（`pushClip` 变宽）+ 列表自上而下擦出。

**不动**：`ClientExtractState` 数据结构、网络包、`ExtractNames.resolve` 回退逻辑、`DnUiTheme.drawPanel` 外观（配色已统一到 W17 的 `dn` 主题）。

## 11. 关键源码位置

| 内容 | 路径 | 行 |
| --- | --- | --- |
| Forge 全部接入点 | `.lib/_extract/_src/evachud-forge-1.20.1/sun/tomlol/mtkv_evachud/forge/EvacHudForgeClient.java` | 238-321 |
| `GuiGraphics` → canvas 适配（clip 栈、snap、blit alpha） | `.lib/_extract/_src/evachud-forge-1.20.1/sun/tomlol/mtkv_evachud/minecraft/MinecraftHudCanvas.java` | 31-176 |
| 编辑器三页 + 拖拽 | `.lib/_extract/_src/evachud-forge-1.20.1/sun/tomlol/mtkv_evachud/minecraft/HudEditorScreenBase.java` | 37-289 |
| 绘制抽象接口 | `.lib/_extract/_src/evachud/sun/tomlol/mtkv_evachud/render/HudCanvas.java` | 6-57 |
| 布局算法（全部常量在此） | `.lib/_extract/_src/evachud/sun/tomlol/mtkv_evachud/hud/HudLayout.java` | 8-112 |
| 状态机 + 相位时长 + 缓动 | `.lib/_extract/_src/evachud/sun/tomlol/mtkv_evachud/hud/HudController.java` | 16-336, 347-436, 567-586 |
| 绘制逻辑（基线/擦出/省略号/滚动） | `.lib/_extract/_src/evachud/sun/tomlol/mtkv_evachud/render/HudPainter.java` | 80-300 |
| 颜色混合 / alpha 乘法 | `.lib/_extract/_src/evachud/sun/tomlol/mtkv_evachud/hud/HudColors.java` | 307-346 |
| 配置 record + 区间夹取 | `.lib/_extract/_src/evachud/sun/tomlol/mtkv_evachud/config/HudSettings.java` | 183-215 |
| 色板 4 预设 | `.lib/_extract/_src/evachud/sun/tomlol/mtkv_evachud/config/HudPalette.java` | 222-250 |
| 配置原子落盘 + 逐字段容错 | `.lib/_extract/_src/evachud/sun/tomlol/mtkv_evachud/config/HudSettingsStore.java` | 21-101 |
| 编辑预览（喂假数据） | `.lib/_extract/_src/evachud/sun/tomlol/mtkv_evachud/render/HudEditorPreview.java` | 197-214 |
| **DN 现状对照** | `src/main/java/com/deltanexus/system/client/gui/ExtractHudOverlay.java` | 全文 242 行 |
| **DN 配置** | `src/main/java/com/deltanexus/system/client/hud/DnHudConfig.java` | 全文 298 行 |
| **DN 编辑器** | `src/main/java/com/deltanexus/system/client/hud/HudEditorScreen.java` | 全文 271 行 |
| **DN 主题常量** | `src/main/java/com/deltanexus/system/client/gui/DnUiTheme.java` | 29-52 |
