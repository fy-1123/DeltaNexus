# DeltaNexus 状态表（STATUS）

> 用途：记录**哪些结论在当前工作树下可用**，避免反复跑 gradle。每次交付/大改后更新。
> 最近更新：2026-10-25（W18 收尾：ModularUI 转必需前置、勾选框配色事故修复、0.6.0 清单归档）。版本号 `0.6.0Beta`（`gradle.properties:34`，W13–W18 均未改动）。

## 0. 快照

| 项 | 值 |
| --- | --- |
| 版本 | `0.6.0Beta`（未升版） |
| 分支 / 最后提交 | `main` / `0eec160 v0.5.1Beta`；W1–W18 全部改动**未提交**（用户未要求提交） |
| 最近全量 GameTest 绿 | `build/ref-docs-gametest.log` → `All 384 required tests passed :)`（2026-10-25，`REF-EVACHUD.md` 与 `AGENTS.md`/`docs/STATUS.md` 登记后复跑；纯文档改动，基线仍 384。上一份 `build/w18-gametest.log` 亦 384 绿） |
| 最近打包 | `build/w18-build.log` → `build/libs/deltanexus-0.6.0Beta.jar`（3,639,915 B，2026-10-24 23:55） |
| 语言键 | zh_cn = en_us = **879**，键集一致 |
| 迭代期类型检查 | `python build/check-javac.py` → `FILES=430 EXIT=0` |
| Web 内联脚本 | `node --check` 通过（209,404 字符内联脚本） |

## 1. 状态图例

- ✅ 当前工作树可用（有最近一次成功记录）
- 🟡 部分可用 / 需要重跑
- ⛔ 不可用或结果已过期
- ⏸ 本轮未执行（不是失败）

## 2. 验证结果表

| 检查 | 状态 | 证据 / 当时条件 | 何时需要重跑 |
| --- | --- | --- | --- |
| 离线全量类型检查 | ✅ | `python build/check-javac.py`，`FILES=430 EXIT=0`（2026-10-24 W17 收尾） | 任意 `.java` 改动后 |
| 语言键一致 + 占位符审计 | ✅ | `python build/w13-lang-check.py` → `zh=879 en=879 PASS` | 任意 lang 改动后 |
| 全量 GameTest（384 用例） | ✅ | `build/w17-gametest3.log`（源码最后改动后复跑）；W16 那 3 例（改开关包往返 / 未装 ModularUI 降级 / 配置页文案键）仍绿 | 任意 `src/main`/`src/test` 改动后（每轮最多 1 次） |
| 打包 jar | ✅ | `build/w17-build4.log`，`build/libs/deltanexus-0.6.0Beta.jar` 3,639,505 B；版本字段仍 0.6.0Beta | 交付前 |
| 指令/管理端烟测（裸 JVM 可执行断言） | ✅ | `python build/w14-smoke/run-smoke.py` → `SMOKE pass=169 fail=0`（W15 未改指令树） | `/dn` 指令树或 help/reload 改动后 |
| Web 静态检查 | ✅ | `node --check` 通过；W15 Web 拆分/帮助抽屉/战利品摘要行/long 输入已落地 | `web/index.html` 或 `WebEditorServer.java` 改动后 |
| Web 人工浏览器回归 | ⏸ | 未执行（无头环境）；建议装新 jar 后人工点一次全部页面 | 交付验收时 |
| 服务端/客户端 UI 手测（HUD 三面板/大厅/撤离点） | ⏸ | 未执行；HUD 面板由客户端代码控制，无 GameTest 覆盖 | 交付验收时 |
| 游戏内配置页（`/dn config world`，ModularUI） | ⏸ | 未做目视手测；GameTest 只覆盖「未装库降级」与「改开关包往返」，界面渲染、W17 配色与 W18 勾选框「暗金底 + 金框」需装 jar 人工点一次 | 交付验收时 |
| 移动端布局（C 批） | ⏸ | 未做（用户明确本轮不做 C） | 后续轮次 |

## 3. 测试注册与基线（384）

- 注册入口：`DeltaNexus` 构造器测试注册块（`XxxTests.register()`）。
- 新增测试类必须**两处**放结构模板：`src/main/resources/data/deltanexus/structures/<类名小写>.empty.snbt` 与 `run/gameteststructures/<类名小写>.empty.snbt`（`run/` 被 gitignore，换机/清档后需重建，否则 `runGameTestServer` 启动即崩）。
- W16 新增：`WorldRuleTests.worldrule_set_packet_roundtrip`（`C2SSetWorldRulePacket` 编解码往返）、`WorldRuleTests.worldrule_config_ui_degrades_without_modularui`（未装 ModularUI 时探测/入口不抛、返回 false）、`I18nTests.i18n_w16_config_ui_keys_present`（`msg.dn.config.*` 配置页文案键齐备）。全部加在既有已注册类里，未新建测试类、无需新结构模板。
- W15 新增：`RaidMatchTests.raid_definition_team_extract_points`、`ExtractServiceTests.extract_team_allowed_points`、`MatchRegistryTests.w15LobbyValueRangeFromDefinition`（未新建测试类，无需新结构模板）。
- 历史转发注册：`RaidMatchTests.register()` 内转发 `RaidSpawnerTests`（18 例）；`InfiniverseCompatTests`（6 例）已显式注册；W13 起显式注册 `ToolSelectTests`/`ToolStickTests`/`PointMarkerTests`/`ItemValueLoreTests`。

## 4. W16 关键结论（当前可用）

- **ModularUI 3.3.1 是必需前置**（W18 起 `mods.toml` `mandatory=true` + `side="CLIENT"` + `[3.3,)`）：客户端缺库/版本过低启动失败属预期；专用服务端与 `runGameTestServer` 不装库仍可跑。`ModularUIRuntime` 不含任何 `brachy.*` 引用（探测与兜底保留），库类型只出现在 `ModularUIBridge` 与被它打开的 Screen 里。
- **编译必须用 `-dev.jar`**（`libs/modularui-mc1.20.1-3.3.1-dev.jar`，official 映射）；`build/check-javac.py` 的 extra 列表已含它。
- **`/dn config world`** 打开世界规则 16 开关页（按通用/搜打撤/爆破三段分组，组内顺序 = 位图位序）；改动经 C2S `C2SSetWorldRulePacket` 回写，服务端四步 `setDimension → save() → invalidate() → sendToAll()`。
- **协议为 `dn6`**（29 包 = C2S 15 + S2C 14）；旧客户端会被 Version test 拒绝，属预期。
- 语言键 879/879；GameTest 384。

## 4a. W17 关键结论（当前可用）

- **配色统一到仓库色系**：`client/modularui/DnModularTheme` 以 **Java 侧注册** `dn` 主题（`IThemeApi.get().registerTheme`），颜色全部引用 `DnUiTheme` 常量，不另抄色号；父主题 `DEFAULT`（不用 `vanilla`，避免带回原版贴图）。
- **登记必须在 `FMLCommonSetupEvent`**（`ClientSetup.java:39-42`）：放 `FMLClientSetupEvent` 会与 `ThemeManager#apply` 在第一次资源重载里并发，晚一步主题就丢一次。
- **两个坑**：①每个 widget 主题必须成对写 `:hover`（否则悬停背景被标成 `"none"`、回退到常规态背景，悬停毫无视觉反馈）；②开关外观必须界面显式传 `background(...)`（state 背景优先于主题背景，主题里的 `toggleButton` 不会被画）。
- **分层未破**：`ModularUIRuntime` 内 `grep -c "brachy\."` = 0；主题类也只在探测通过后被类加载。

## 4b. W15 关键结论（历史，仍可用）

- HUD 三面板独立：`DnHudOverlay`（右上战局信息）、`ExtractHudOverlay`（右侧撤离点纯文字）、`BulletLevelHudOverlay`（左侧子弹等级数字）。
- `M` 只开搜打撤大厅；`key.dn.open_bomb_lobby`（默认未绑定）只开爆破大厅；`MatchLobbyScreen` 无页签。
- 大厅价值区间取战局定义 `access_value`（不再恒为 0）。
- `team_extract_points` 队伍专属撤离点：tick/statesFor/interact/拉杆 4 处统一 `allowedExtractPoints(teamId)`。
- Web 战局/爆破独立页；战利品页条目摘要 + 高级字段收起；`access_value.max` 64 位按十进制字符串读写。

## 4c. 参考库分析文档（当前可用，只读参考，不影响构建）

`docs/ref-libs/` 6 份第三方插件/模组分析已完成，全部**只读参考**：不改源码、不参与 `check-javac`/GameTest/打包，因此**无状态依赖**，随时可用。

| 文档 | 行数 / 字节 | 覆盖 | 反编译源码 |
| --- | --- | --- | --- |
| `docs/ref-libs/REF-PHATLOOTS.md` | 563 / 57,323 | 战利品表（PhatLoots 语义：表/物品/品质/绑定容器） | `.lib/_extract/_src/phatloots/` |
| `docs/ref-libs/REF-RAIDCORE.md` | 584 / 82,010 | 搜打撤战局核心（arena 配置、队伍、准入、刷兵、结算） | `.lib/_extract/_src/raidcore/` |
| `docs/ref-libs/REF-EXTRACTION.md` | 380 / 53,948 | 撤离点（点位/拉杆/倒计时/条件/队伍专属） | `.lib/_extract/_src/extraction/` |
| `docs/ref-libs/REF-BOMBDEFUSE.md` | 359 / 55,733 | 爆破拆弹（安放点/计时/拆线/结算） | `.lib/_extract/_src/bombdefuse/` |
| `docs/ref-libs/REF-KEYACCESS.md` | 431 / 48,952 | 门禁/钥匙（门锁配对、权限、消耗） | `.lib/_extract/_src/keyaccess/` |
| `docs/ref-libs/REF-EVACHUD.md` | 404 / 33,406 | **撤离点 HUD 渲染与排版 + Forge 1.20.1 接入**（布局常量、状态机、动画、编辑器） | `.lib/_extract/_src/evachud/`（core 50 类）+ `.lib/_extract/_src/evachud-forge-1.20.1/`（7 类） |

**`REF-EVACHUD.md` 的特殊性**：它的 Forge 胶水（`MinecraftHudCanvas` / `EvacHudForgeClient` / `HudEditorScreenBase`）**不在共享 core 里**，而在 `universal.jar` 的 `META-INF/evachud/adapters/<sha256>.payload`（36 个，每个 payload 是个 zip，内含 `.bin` = class）。重看源码需先解 payload 再打包成 jar 交给 CFR——步骤见该文档 §0。

**唯一对 0.6.0 重构有直接结论的**：`REF-EVACHUD.md` §9「可借鉴 / 不建议照搬」+ §10「0.6.0 重构清单（P0 拆层 → P1 动画/文字 → P2 失败反馈/编辑器 → P3 标题条）」。其余 5 份是配置语义与功能边界的参照，**尚未立项**。

## 5. 待办 / 已知限制

- 服务端/客户端 UI 目视手测未做（无头环境）。
- `PuzzleContainerBlockEntity` / `PuzzleContainerMenu` / `PuzzleSessionService` 为死代码（无入口），未删。
- C 批（命令树压缩、Web 页合并、移动端布局）未做。
- 游戏内配置页目前只有「世界规则」一页；战局/撤离点/战利品/弹甲等仍在 Web 编辑器，后续按 `ModularUIBridge` 分层逐页加。
- 旧界面（仓库/交易行/背包/特勤处等 20+ 个原版 Screen）未迁移到 ModularUI，本轮不做。
