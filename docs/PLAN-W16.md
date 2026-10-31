# W16 计划（用户 m00001）：引入 UI 前置库 ModularUI + 首个游戏内配置页

> 状态：**已完成**（2026-10-24 收尾；验证证据见 §5）。版本号保持 `0.6.0Beta`，不升版（`gradle.properties:34`）。
> 用户需求原文见 §1，决策见 §2，实现细节见 §4，后续路线见 §6。

## 1. 用户需求（m00001）

用户说（m00001）: "我想给你项目引入UI框架前置库用于更好的开发UI，并为后续的配置游戏内可视化做准备"。

拆成两件事：

1. **接一个 UI 前置库**：让以后写界面不用再手绘原版 `Screen`（项目现有 20+ 个界面全是 `GuiGraphics` 手绘 + `DnUiTheme` 色板）。
2. **为配置游戏内可视化铺路**：本轮不追求把所有配置搬进游戏，但必须**用真实的一页证明整条链路可用**（打开界面 → 读当前值 → 改 → 回写服务端 → 同步回来）。

## 2. 决策（已与用户确认）

| # | 决策 | 理由 |
| --- | --- | --- |
| D1 | 选 **ModularUI 3.3.1**（LGPL-3.0） | 逐个实测候选：Cloth Config 本质是「配置屏生成器」不是通用 UI 框架；ConfigUI / MidnightLib 功能面窄或需额外前置；ModularUI 是 Forge 1.20.1 原生、硬依赖只有 forge/minecraft，可选依赖 jei/emi/rei/curios 全 `mandatory=false` → **不需要额外前置**。 |
| D2 | **软依赖**（`compileOnly` + `mods.toml` 可选依赖） | 库体积大且是 LGPL-3.0，打包进本模组 jar 有许可与体积负担；现有 20+ 个界面与它无关，强制所有玩家多装一个前置没有收益。 |
| D3 | 编译用 **`-dev.jar`**（`libs/modularui-mc1.20.1-3.3.1-dev.jar`） | 本工程 `mapping_channel=official`；生产 jar 里 `ModularScreen#render` 是 SRG 名 `m_88315_(GuiGraphics,int,int,float)`，用它编译任何 `extends CustomModularScreen` 的子类都会报「未实现抽象方法 render」。 |
| D4 | 界面入口 = **`/dn config world`**（新开 `/dn config` 根） | 以后战局/撤离点/战利品等配置页并列挂在同一根下；**不新增键位**（W14 约定：除 R 外默认全部不绑定）。 |
| D5 | 页面范围 = **只放 16 个世界规则开关**，不做「恢复本维度默认」按钮 | 示范页只证明链路；重置继续用 `/dn world reset <维度>`。 |
| D6 | 分层隔离：`ModularUIRuntime`（零 `brachy.*` 引用）→ `ModularUIBridge`（唯一引用库类型）→ Screen | 未装库时 Bridge 永不类加载，不会 `NoClassDefFoundError`。 |
| D7 | 改开关走 C2S 回写 + **乐观更新** | 配置权威在服务端；界面先翻位图让颜色立刻变，服务端下一次 `S2CWorldRulesPacket` 覆盖权威值。 |
| D8 | 16 个开关顺序 = `WorldFeature.valuesCopy()` 枚举序 | 枚举序 = `S2CWorldRulesPacket` 位图位序，**禁止重排**（重排会让已存配置与位图错位）。 |
| D9 | 功能名复用既有 `gui.dn.tool.feature.<id>` 16 键 | 标记棒 tooltip 已在用，不新增重复键。 |
| D10 | 协议 `dn5` → `dn6` | 新增 C2S 包必须升协议，旧客户端会被 Version test 拒绝（属预期）。 |

## 3. 分工与写作用域

本轮由 Lead 单人完成（任务规模小，未开 teammate），写作用域：

| 作用域 | 内容 |
| --- | --- |
| `gradle.properties`、`build.gradle`、`build/check-javac.py` | 依赖接入（D2/D3）+ 类型检查 classpath |
| `src/main/resources/META-INF/mods.toml` | 可选依赖声明 |
| `src/main/java/com/deltanexus/system/network/packet/C2SSetWorldRulePacket.java`（新建）、`network/PacketHandler.java` | 回写通道 + 协议升 dn6（D7/D10） |
| `src/main/java/com/deltanexus/system/client/modularui/`（3 个新文件）、`client/config/ClientConfigCommand.java`（新建）、`client/DnClientCommands.java` | 界面与入口（D4/D6） |
| `src/main/resources/assets/deltanexus/lang/{zh_cn,en_us}.json` | 7 个新文案键（D9 之外的部分） |
| `src/main/java/com/deltanexus/system/test/{WorldRuleTests,I18nTests}.java` | 3 个新用例（加在既有已注册类里，不新建测试类 → 无需新结构模板） |
| `docs/**`、`HANDOVER.md`、`README.md`、`AGENTS.md` | 文档同步 |

约束：迭代期只用 `python build/check-javac.py`；每轮最多 1 次全量 GameTest；不改版本号；lang 改动必须脚本化（`build/w16-lang-add.py`）并断言 zh/en 键数一致；文档改动用断言式 patch（`build/w16-docs-patch.py`）。

## 4. 实现（以代码实际为准）

### 4.1 依赖接入

- `gradle.properties` 末尾：`modularui_dev_jar_path=libs/modularui-mc1.20.1-3.3.1-dev.jar`（注释说明为何必须 dev jar）。
- `build.gradle:241`：`compileOnly files(modularui_dev_jar_path)`（ForgeGradle 的 `fg.deobf(files(...))` 不接受 `files(...)` 依赖，同 TACZ 的处理）。
- `src/main/resources/META-INF/mods.toml:95-100`：`modId="modularui"` / `mandatory=false` / `versionRange="[3.0,)"` / `ordering="AFTER"` / `side="CLIENT"`。
- `build/check-javac.py` extra 列表加第三项 `libs/modularui-mc1.20.1-3.3.1-dev.jar`（否则离线类型检查看不到库）。
- 两个 jar（prod 2,388,562 B + dev 2,378,315 B）都在 `libs/`；`libs/` 被 `.gitignore` 忽略，**不入库**，换机需手动放回。

### 4.2 分层（重要约定，后续加页照此走）

```
ClientConfigCommand (/dn config world)
  └─ ModularUIRuntime.openWorldRuleConfig()      # 零 brachy.* 引用；ModList.isLoaded("modularui") 探测 + 兜底
       └─ ModularUIBridge.openWorldRuleConfig()  # 唯一引用 ModularUI 类型的类；ClientGUI.open(new WorldRuleConfigScreen())
            └─ WorldRuleConfigScreen extends CustomModularScreen
```

以后每加一个配置页三步：① `ModularUIBridge` 加 `openXxx()`；② `ModularUIRuntime` 加同名入口（含探测与 try/catch）；③ `ClientConfigCommand.node()` 挂 `.then(Commands.literal("xxx")...)`。

### 4.3 界面 `WorldRuleConfigScreen`

- `extends CustomModularScreen`，构造 `super(DeltaNexus.MODID)`；实现 `public ModularPanel<?> buildUI(ModularGuiContext context)`。
- 面板：`ModularPanel.defaultPanel("dn_world_rules", 260, 240).padding(6)`（默认 176×166 放不下 16 行，故显式给尺寸）。
- 布局：`Flow.col().widthRel(1f).childPadding(3)` → 标题（粗体）/ 当前维度 / 操作提示 / 颜色说明（`toggle_hint`，灰色）/ `ListWidget`。
- 列表：`new ListWidget<>().widthRel(1f).height(174).children(rows)`，`rows` = 三组小标题 + 组内行。
- **分组**：按 `WorldFeature.system()` 分「通用（`WorldSystem.BOTH`）/ 搜打撤（`RAID`）/ 爆破（`BOMB`）」三段，与 Web 编辑器世界规则三栏一致；组内顺序仍为 `WorldFeature` 枚举序（**枚举序 = 位图位序，禁止重排**）；分组只影响展示，`setFeature` 始终按 `feature.ordinal()` 定位位。组标题复用既有 `msg.dn.world.system.{both,raid,bomb}`。
- 每行：`Flow.row().coverChildrenHeight().childPadding(4)` → `ToggleButton`（12×12，`background(true, GuiTextures.CHECK_BOX_FULL)` / `background(false, GuiTextures.CHECK_BOX_EMPTY)`，`value(new BoolValue.Dynamic(() -> ClientWorldRuleState.isEnabled(feature), v -> setFeature(feature, v)))`）+ `TextWidget<>(Component.translatable("gui.dn.tool.feature." + feature.id()))`。
- `setFeature(...)`：先 `long bit = 1L << feature.ordinal();` 改 `ClientWorldRuleState` 位图（乐观更新），再 `PacketHandler.sendToServer(new C2SSetWorldRulePacket(dimensionId, feature.id(), enabled))`。

### 4.4 回写通道 `C2SSetWorldRulePacket`

- 字段 `dimensionId` / `featureId` / `enabled`；`encode`/`decode` 用 `writeUtf`/`readUtf`/`writeBoolean`/`readBoolean`。
- `handle` → `DnPacket.runOnServer`，依次校验：`PermissionManager.canUseFeatures(player)` → `player.hasPermissions(2)` → `WorldFeature.byId(featureId) != null` → `dimensionId.trim()` 非空；任一不过直接 return（**静默丢弃**，不报错）。
- 通过后 `apply(...)` 走既有四步：`WorldRuleConfig.get().setDimension(...)` → `config.save()` → `WorldRuleService.invalidate()` → `WorldRuleService.sendToAll(player.getServer())`，并记日志 `[DN] 世界规则改自游戏内界面：维度 {} 功能 {} → {}`。

### 4.5 语言键（+7，复用 16）

新增：`msg.dn.config.prefix`、`msg.dn.config.no_player`、`msg.dn.config.modularui_missing`、`msg.dn.config.world.title`、`msg.dn.config.world.dimension`、`msg.dn.config.world.hint`、`msg.dn.config.world.toggle_hint`。
复用：`gui.dn.tool.feature.<id>` × 16（`WorldFeature` 每个枚举一个）。872 → **879**。

### 4.6 测试（+3，全在既有已注册类里）

- `WorldRuleTests.worldrule_set_packet_roundtrip`（`WorldRuleTests.java:436`）：`FriendlyByteBuf` 往返 `C2SSetWorldRulePacket`，断言三字段、`readableBytes()==0`、`WorldFeature.byId` 还原。
- `WorldRuleTests.worldrule_config_ui_degrades_without_modularui`（`WorldRuleTests.java:482`）：未装库时探测/入口不抛、返回 false。
- `I18nTests.i18n_w16_config_ui_keys_present`（`I18nTests.java:256`）：`msg.dn.config.*` 7 键 + 16 个 `gui.dn.tool.feature.*` 在 zh/en 都齐备。

## 5. 验证结果（2026-10-24 收尾）

| 检查 | 结果 |
| --- | --- |
| 离线类型检查 | `python build/check-javac.py` → `FILES=429 EXIT=0`（W15 为 424，新增 5 个源文件） |
| gradle 编译 | `./gradlew compileJava --offline` 成功（`build/w16-compile2.log`，复审修正后） |
| 全量 GameTest | `build/w16-gametest2.log` → `384 GAME TESTS COMPLETE` / `All 384 required tests passed`（基线 381 → 384；复审修正后复跑） |
| 语言键 | `python build/w13-lang-check.py` → `zh=879 en=879` 键集一致 PASS |
| 打包 | `build/w16-build2.log` → `build/libs/deltanexus-0.6.0Beta.jar`（3,636,706 B）；`jar tf` 见 `client/modularui/{ModularUIRuntime,ModularUIBridge,WorldRuleConfigScreen}.class`、`client/config/ClientConfigCommand.class`、`network/packet/C2SSetWorldRulePacket.class` |
| 协议 | `PacketHandler.PROTOCOL == "dn6"`（:98）；29 包 = C2S 15 + S2C 14 |
| 分层断言 | `ModularUIRuntime.java` 内 grep 不到任何 `brachy.` 字样 |
| 红绿记录 | 先写 `worldrule_set_packet_roundtrip` → `check-javac.py` 报 `找不到符号: 类 C2SSetWorldRulePacket`（EXIT=1，RED）→ 建包类后同一命令 EXIT=0（GREEN） |
| 复审 | 对抗性复审发现两处「文档与代码不符」并已修正：①文档四处写「按通用/搜打撤/爆破分组」而代码是平铺 16 行 → 代码改为按 `WorldFeature.system()` 三段分组；②`msg.dn.config.world.toggle_hint` 已加键但界面未用 → 界面加灰色说明行。修正后 `check-javac` 429/EXIT=0、GameTest 384 全绿、打包成功 |
| 未做 | 界面渲染需装 ModularUI 人工点一次（无头环境无法目视）；旧界面未迁移 |

## 6. 后续路线（不在本轮承诺）

1. 战局配置页（`/dn config raid`）：读 `match/raids/*.json`，本轮已把 `ModularUIBridge` 分层铺好，照 4.2 三步加。
2. 撤离点配置页（`/dn config extract`）、战利品表页（`/dn config loot`）、弹甲页（`/dn config bullet`）。
3. 挑 1~2 个旧界面（如仓库 / 交易行）试点迁移到 ModularUI，验证「新框架也能写复杂容器界面」。
4. 界面渲染目视手测（装 `modularui-mc1.20.1-3.3.1.jar` 进 `mods/` 点一次 `/dn config world`）。
