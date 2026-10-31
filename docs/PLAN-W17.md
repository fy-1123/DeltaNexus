# W17 计划（用户 m01452）：游戏内配置页配色统一到仓库色系

> 状态：**已完成**（2026-10-24；验证证据见 §5）。版本号保持 `0.6.0Beta`，不升版（`gradle.properties:34`）。
> 承接 W16（`docs/PLAN-W16.md`）：W16 只把 ModularUI 接通、页面能开能改，但用的是库默认主题（原版灰按钮），与项目仓库 / 背包 / 交易行那套配色完全不搭。

## 1. 用户需求（m01452）

用户说（m01452）: "有点太丑了吧，可以与当前仓库色系统一吗"

拆成两件事：

1. **配色统一**：游戏内配置页（`/dn config world`）必须用项目既有色板（`client/gui/DnUiTheme`）——半透明深色战术面板 + 立体边 + 金色强调，而不是 ModularUI 自带的原版灰。
2. **单一事实源**：颜色不许在主题里另抄一份 16 个色号；必须直接引用 `DnUiTheme` 常量，改色板时配置页自动跟着变。

## 2. 决策

| # | 决策 | 理由 |
| --- | --- | --- |
| D1 | 用 **Java 侧注册**（`IThemeApi.get().registerTheme("dn", json)`），不用资源包 JSON | 颜色可以直接引用 `DnUiTheme` 常量（单一事实源）；资源包 JSON 只能写字面色号，改色板时要两处同步。 |
| D2 | 父主题 = `DEFAULT`（库的绝对兜底），不是 `vanilla` | `vanilla` 会带原版贴图（按钮/边框九宫格），与本项目「纯色矩形 + 1px 边」的画法冲突。 |
| D3 | 登记时机 = **`FMLCommonSetupEvent`**，不是 `FMLClientSetupEvent` | 见 §4.1：Forge 的 `ClientModLoader#onResourceReload` 把 mod 加载拆成两半，`FMLClientSetupEvent` 与 `ThemeManager.apply` 在第一次资源重载里并发，可能晚一步导致主题第一次重载就丢。 |
| D4 | 每个 widget 主题都**成对**写 `:hover` | 见 §4.3：`ThemeJson#parse` 在「只定义常规态、没定义 hover 态」时把 hover 的 `background` 标成 `"none"`，`Widget#getThemeBackground` 回退到常规态背景，结果是悬停没有视觉反馈。 |
| D5 | 开关外观由**界面显式传** `background(true/false, ...)`，不指望主题 | 见 §4.4：`AbstractCycleButtonWidget#getCurrentBackground` 优先返回 state 背景，主题里的 `toggleButton` 背景永远不会被画出来。 |
| D6 | 面板底色 alpha 抬到 `0xF0` | 世界浮窗用 `DnUiTheme.PANEL_BACKGROUND`（`0x65101920`，alpha `0x65`）会透出世界太花；只抬透明度，RGB 不变。 |

## 3. 写作用域

本轮由 Lead 单人完成，写作用域：

| 作用域 | 内容 |
| --- | --- |
| `src/main/java/com/deltanexus/system/client/modularui/DnModularTheme.java`（新建） | 主题 `dn` 的 Java 侧登记与 JSON 组装（D1–D4、D6） |
| `src/main/java/com/deltanexus/system/client/modularui/WorldRuleConfigScreen.java` | `useTheme("dn")` + 开关背景显式传（D5）+ 分组分隔线 |
| `src/main/java/com/deltanexus/system/client/ClientSetup.java` | 登记时机改到 `FMLCommonSetupEvent`（D3） |
| `docs/**`、`HANDOVER.md`、`README.md`、`AGENTS.md` | 文档同步 |

约束：不改版本号；不动 W16 的分层（`ModularUIRuntime` 仍零 `brachy.*` 引用）；文档用断言式 patch（`build/w17-docs-patch.py`，每条替换断言恰好命中 1 次，失败不写盘）。

## 4. 实现（以代码实际为准）

### 4.1 登记时机（`ClientSetup.java:39-42`）

```java
@SubscribeEvent
public static void onCommonSetup(FMLCommonSetupEvent event) {
    event.enqueueWork(com.deltanexus.system.client.modularui.ModularUIRuntime::registerTheme);
}
```

为什么不能放 `FMLClientSetupEvent`：Forge 的 `ClientModLoader#onResourceReload` 自己就是资源重载监听器，它把 mod 加载拆成两半——`loadMods`（含 `FMLCommonSetupEvent`）跑在 `stage.wait` **之前**，`finishMods`（含 `FMLClientSetupEvent`）跑在**之后**；而 `ThemeManager#apply` 也是过屏障之后才执行，两者在第一次资源重载里并发。放 `FMLClientSetupEvent` 就可能晚于 `apply`，主题第一次重载时丢一次（要等 `/mui reload_themes` 才回来）。放 `FMLCommonSetupEvent` 严格早于屏障，必然早于任何 `apply`。

`ThemeManager` 每次重载都会 `ThemeAPI.onReload()` 清空**已解析**主题，但**不清** `ThemeAPI.INSTANCE.defaultThemes`（Java 侧登记表）；重载时 `apply` 会把「Java 登记过但没有同名 JSON 文件」的主题补进去。所以早登记一次就永久有效。

### 4.2 主题内容（`DnModularTheme.build()`）

| 键 | 值 | 来源 |
| --- | --- | --- |
| `parent` | `DEFAULT` | 库绝对兜底主题 |
| 根 `textColor` / `textShadow` | `DnUiTheme.TEXT_PRIMARY` / `true` | 兜底文字色（所有没单独定义的控件，含 `TextWidget`） |
| 根 `color` | `0xFFFFFFFF` | 背景着色乘数（白 = 不变色） |
| `panel` / `panel:hover` | 实心 `0xF0101920` + `Rectangle.hollow(1)` `DnUiTheme.EDGE_LIGHT` | 面板底 + 1px 亮边 |
| `toggleButton` / `:hover` | 关：`0xFF14181D` + `0xFF4F5D61` 细框；开：`DnUiTheme.HOVER_BORDER` 金色实心 | 与槽位悬停框同一强调色 |
| `scrollbar` / `:hover` | `Scrollbar.DEFAULT` + `color` `0xFF7A828C` | 偏冷灰轨道 |
| 分组分隔线 `divider()` | 1px 矩形 `0xFF30383A` | `DnUiTheme.HEADER_BACKGROUND` 的 RGB，改为不透明 |

常量：`THEME_ID = "dn"`、`PANEL_BG = 0xF0101920`、`HEADER_BG = 0xFF30383A`、`TOGGLE_OFF_BG = 0xFF14181D`、`TOGGLE_OFF_EDGE = 0xFF4F5D61`、`SCROLLBAR_TINT = 0xFF7A828C`。`register()` 由 `registered` 布尔守卫，幂等。

### 4.3 为什么每个 widget 主题都要成对写 `:hover`

`ThemeManager.ThemeJson#parse` 在「只定义了常规态、没定义 hover 态」时，会把 hover 的 `background` 标成 `"none"`（`ThemeManager.java:385`）。随后 `Widget#getThemeBackground`（`Widget.java:311-320`）在悬停时看到 `NONE` 就回退到常规态背景——所以**不会消失，而是悬停毫无视觉反馈**，鼠标移上去像「点不到」。对一个没有子控件、只靠背景显形的开关来说这是致命的，所以 `panel` / `toggleButton` / `scrollbar` 三个都成对定义。

### 4.4 为什么开关背景必须界面显式传

`ToggleButton.background(boolean, IDrawable)` 内部会调用 `disableThemeBackground(true)` 并写 **state** 背景；`AbstractCycleButtonWidget#getCurrentBackground` 优先返回 state 背景——主题里的 `toggleButton` 背景因此永远不会被画出来。所以「开关长什么样」由界面给出（`DnModularTheme.toggleBackground(on)` / `toggleHoverBackground(on)`），主题只负责面板底、文字色、滚动条。颜色仍全部取自 `DnUiTheme`，保持单一事实源。

### 4.5 界面接线（`WorldRuleConfigScreen.java`）

- 构造器 `:60` `useTheme(DnModularTheme.THEME_ID);`（否则是库默认原版灰面板）。
- `buildFeatureList()` `:96` 三组之间插 `new IDrawable.DrawableWidget(DnModularTheme.divider()).height(1).widthRel(1f).marginTop(3)`，避免三组连成一片。
- `featureRow()` `:135` 传 `background(true/false, ...)` + `hoverBackground(true/false, ...)`（D5）。
- 文字色：标题 `DnUiTheme.SECTION_TEXT`、维度 `TEXT_PRIMARY`、两条提示 `TEXT_MUTED`。

## 5. 验证结果（2026-10-24）

| 检查 | 结果 |
| --- | --- |
| 离线类型检查 | `python build/check-javac.py` → `FILES=430 EXIT=0`（W16 为 429，新增 `DnModularTheme.java`） |
| 全量 GameTest | `build/w17-gametest3.log` → `All 384 required tests passed :)`（2026-10-24 18:02:54，源码最后改动后复跑；基线仍 384，W17 未加用例；主题是纯客户端渲染，无 GameTest 覆盖面） |
| 语言键 | `python build/w13-lang-check.py` → `zh=879 en=879` 键集一致 PASS（W17 未加键） |
| 打包 | `build/w17-build4.log` → `build/libs/deltanexus-0.6.0Beta.jar`（3,639,505 B，2026-10-24 17:57:36）；`jar tf` 见 `client/modularui/{DnModularTheme,ModularUIBridge,ModularUIRuntime,WorldRuleConfigScreen}.class` |
| 分层断言 | `ModularUIRuntime.java` 内 `grep -c "brachy\."` = 0（主题类也只在探测通过后被类加载） |
| 版本号 | `gradle.properties:34` 仍 `mod_version=0.6.0Beta` |
| 未做 | 界面渲染仍需装 ModularUI 人工点一次（无头环境无法目视）；主题是否「好看」只能人眼判定 |

## 6. 源码树说明（`.lib`，不入库）

`.lib/` 被 `.gitignore:17` 忽略，其中两份 ModularUI 目录**不是同一个东西**：

| 目录 | 实际身份 | 用途 |
| --- | --- | --- |
| `.lib/ModularUI-3.3.1-src/` | **真源码**：`META-INF/MANIFEST.MF` 写 `Implementation-Title: modularui-mc1.20.1` / `Implementation-Version: 3.3.1`，`META-INF/mods.toml` 写 `modId="modularui"` / `loaderVersion="[47,)"` / issueTracker `brachy84/ModularUI-Modern` | W17 的 API 全部在这份上核实 |
| `.lib/ModularUI/` | **另一个仓库**：git remote `SymmetricDevs/ModularUI`，`gradle.properties` 写 `modGroup=com.cleanroommc.modularui` / `mcVersion=1.12.2` / `modVersion=3.1.6` | 对 1.20.1 **无用**（包名都不是 `brachy.*`），勿混淆 |

`ModularUI-3.3.1-src` 未经反编译：503 个 `.java`（jar 内 740 个 class，差额为内部类/匿名类）、167 个文件带 Lombok 注解、`grep -rl "Decompiled with\|CFR\|fernflower\|Procyon"` 命中 0；与 jar 二进制交叉验证一致（`ListWidget.java:259/263/275` 的 `scrollDirection(GuiAxis)`/`scrollDirection(ScrollData)`/`children(Iterable)` 在 `javap` 打 jar 内 `ListWidget.class` 同样存在）。

## 7. 后续路线（不在本轮承诺）

1. 界面目视手测：装 `modularui-mc1.20.1-3.3.1.jar` 进 `mods/`，点一次 `/dn config world`，确认配色与仓库界面观感一致。
2. 战局 / 撤离点 / 战利品 / 弹甲配置页（`/dn config <page>`），照 W16 §4.2 三步加，直接复用 `dn` 主题。
3. 挑 1~2 个旧界面（仓库 / 交易行）试点迁移到 ModularUI。
