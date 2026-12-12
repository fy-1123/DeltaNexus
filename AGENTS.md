# AGENTS.md — DeltaNexus 开发辅助文档

> 核心原则：**少猜多问**；先勘察、再小步验证；每轮只做必要的最小改动并验证。
>
> **重要信息不靠上下文**：构建/验证状态在 `docs/STATUS.md`，决策记录在 `docs/DECISIONS.md`，
> 架构与用户可见说明在 `HANDOVER.md` / `README.md`。
> **0.6.x 到底改了什么**看 `docs/CHANGELOG-0.6.0.md`（按批次 + 风险清单 + 用户原话）；
> **某个老批次当时怎么做的**看 `docs/HISTORY-0.6.0.md`。接手先读 STATUS / DECISIONS / CHANGELOG 三份。

## 0. 文档索引（docs/）

| 文件 | 内容 |
| --- | --- |
| `docs/STATUS.md` | **当前状态唯一事实源**：构建/测试/打包数字 + 每批的关键结论（§3m–§3zn）+ 待办 |
| `docs/DECISIONS.md` | 关键设计决策记录（D-1 … D-74，为什么这样做） |
| `docs/HISTORY-0.6.0.md` | **0.6.0 历史台账**：B1–B11-5e 批次表原文 + W13–W23 / B2–B10c 完成摘要。日常不用读，只在「查某个老批次当时怎么做的」时翻 |
| `docs/PLAN-W13.md` ~ `PLAN-W18.md` / `REVIEW-0.6.0.md` / `AUDIT-admin-web.md` / `AUDIT-client-ux.md` / `ACCEPTANCE-B11.md` | 0.6.0 期间各轮的方案、双视角审计、B11 真机验收清单。**全部已归档**，只在追溯历史时看 |
| `docs/CHANGELOG-0.6.0.md` | **0.6.x 到底改了什么**：按**批次**列的玩家可感知变化总表 + 风险清单 + 用户原话。**历史的唯一总账**（README / HANDOVER / STATUS 都只保留最近几批并指向它） |
| `docs/V0.6-FULL-CHANGES.md` | **0.6.x 全量变更（按功能域）**：与 CHANGELOG 互补——CHANGELOG 按批次时间线，这份按**功能域**（配置基座 / 战局内核 / 外围系统 / 管理侧 / 新增清单 / 改动清单 / 删除清单 / 破坏性风险）。含与 0.5.1Beta 发布提交 `0eec160` 的逐项实测对照。**想知道「某功能现在长什么样、相比 0.5.1Beta 变了什么」看这份** |
| `docs/CONFIG-TOOLS-INVENTORY.md` | **配置工具现状清单（2026-12-08 实测）**：五个入口（终端 / `/dn config` / `/dn admin` / Web / 7 根棒）各能改什么、15 个 schema 页的字段数与目标文件、4 个专用页、17 个 Web 页签、**七个没有游戏内编辑界面的配置文件**、编辑器缺的八项能力、7 根棒 + 9 种选择界面、缺口汇总。**要规划配置工具需求时先看这份** |
| `docs/V0.6-OVERVIEW.html` | **0.6.x 全景图（给人看的）**：单文件 HTML，不用技术名词，按「六大新系统 / 局内 / 场外 / 界面外观 / 管理员工具 / 联动 / 删掉了什么 / 版本号规则 / 未验证项」十节，每项可折叠。**要给非开发同学讲这一版加了什么时发这份**（浏览器直接打开，无外部依赖） |
| `docs/GUIDE-RAID-CONFIG.md` | **搜打撤完整配置教程**（面向使用者，1400+ 行）：12 个系统的必配/建议/可选分档、逐系统字段详解、从零建「废弃工厂」的完整实操、30 条自检清单、25 行排错表、字段速查附录。**改搜打撤相关配置前先看它** |
| `docs/0.6.0REBUILD-PLAN.md` | **重建计划（需求文档）**：逐条可溯源的现状核对（✅/🔧/❌/⚠ + 文件:行号）+ §5 已拍板决策表 + **§8 批次表（全部已完成，逐批状态以它为准）**。**开工前必读**，见 §0.6 |
| `docs/LEAD-PROMPT.md` | **Lead 工作规范**：角色边界与做/派阈值、派活七要素与模板、三层验收、状态表八列、skills 路由、上下文纪律。**派活与验收一律按它执行** |
| `HANDOVER.md` | 项目架构、模块、配置、指令、测试基线总览 |
| `README.md` | 面向使用者的功能/指令/配置说明 |

## 0.6 批次纪律与版本号规则（B1 – B14-A 全部完成，当前 `0.6.2`）

`docs/0.6.0REBUILD-PLAN.md` §8 是批次内容的唯一事实源（逐条对到文件与行号）；**已完成批次的原文摘要搬到了 `docs/HISTORY-0.6.0.md`**，本文件只留还在被引用的近期批次与活规矩。

**★ 活规矩**：`LocalPlayer.getPermissionLevel()` 在联机服务器恒 0（只有 `IntegratedServer.publishServer` 会写），**任何权限判定都不要放客户端**——单人看着正常、联机全员失效。终端面板（P 键 / 裸 `/dn`）因此走服务端判 OP 2（`server/TerminalService` + `C2STerminalOpenPacket`），见 `docs/STATUS.md` §3zg / D-67。

**批次纪律（用户 m00441 拍板）**：

**已完成批次（原文见 `docs/HISTORY-0.6.0.md` 第一节）**：B1 / W19 / B2 / B3 / B4 / B5 / B6 / B7 /
B10 / B11-5 / B11c / B11b / B11a / B11-5b / B11-5c / B11-5d / B11-5e / B10g / B10f / B10e2 / B10e /
B10d / B10c / B8 —— 全部完成，各自当时改了什么、踩了什么坑、验证数字是多少，全在那份文件里。

**近期批次（还在被引用，摘要留在本节）**：见下面这张表。更早的一律去 `docs/HISTORY-0.6.0.md`。

| 批次 | 一句话 | 状态 |
| --- | --- | --- |
| **B14-A** | 两个 DFS 开关（用户 m20931）：`special_ops_disabled` 拦 `DFGUI_MAIN.openToOperator()` 一处堵住 8 个调用方 + `GtiSpecialOperationsScreen.open()`；`unlimited_reselect` 拦 `CharacterSelectionManager.hasCharacterReselection`（放 `"mixins"` 让服务端也认），**不往存档写标记**。详见 `docs/STATUS.md` §3zn / D-74 | ✅ 2026-12-12 |
| **B13** | 删爆破（26 文件 8,267 行）+ 移除 InfiniVerse（改模组自带数据包维度）+ 空维度多实例（`MatchDefinition.Bounds` 对角坐标 + `VoidMatchWorldProvider` 分帧复制 + 边界间 ≥1024 格 + `/dn raid bounds`）+ 转正式版 `0.6.1`。★ `MatchWorldProvider.forDefinition` 按「这一局有没有 bounds」选世界——只看全局开关会让老战局集体开不了局。详见 `docs/STATUS.md` §3zm / D-73 | ✅ 2026-12-08 |
| **B12-A ~ B12-E** | 砍子弹分级与弹甲（9,594 行）→ 设计令牌 `DnTokens` + 移除 ModularUI → 四界面重画 → 颜色清零修重影 → 配置场景。详见 `docs/STATUS.md` §3zi–§3zl / D-68–D-72 | ✅ 2026-12-06/07 |

批次内容以 `docs/0.6.0REBUILD-PLAN.md` §8 为准（该表是摘要，冲突时以计划文件为准）。

**每批必须走完的闭环**（不得跳步）：

1. 先写会失败的测试（GameTest），跑一次确认红。
2. 改代码，`python build/check-javac.py` 到 `EXIT=0`。
3. 全量 GameTest 到 `All N required tests passed`（每批最多跑 1 次）。
4. `./gradlew build` 出 jar，抽查资源。
5. 更新 `docs/STATUS.md`（结论可用性）、`docs/DECISIONS.md`（决策理由）、`docs/0.6.0REBUILD-PLAN.md`（该批状态改为已完成）、`HANDOVER.md` / `README.md`（用户可见部分）。
6. **停下来等用户验收**，得到确认后再开下一批（用户 m00441 明确要求）。
7. 验收后 `git commit` 存档点（用户要求提交但不推送）。

**版本号规则（用户 m18420 拍板，2026-12-07 起生效）**：**每次改动代码，`gradle.properties` 的 `mod_version` 末位 +1**——`0.6.1` → `0.6.2` → `0.6.3` …，不再逐次征求授权。判据是「有没有动 `src/main/java` 或 `src/main/resources` 下会被打进 jar 的东西」：只改 `docs/`、注释、提交信息、测试脚本的轮次**不加**。升完必须同步三处：`docs/STATUS.md` §0 快照表的「版本」行、`README.md` 版本历史、`HANDOVER.md` 版本历史。
**B13-D 起去掉 `Beta` 后缀**（用户 m18615「从这个版本起，模组不再使用 beta 状态，成为正式版」）：当前 `0.6.2`，下一次改代码升 `0.6.3`（不写 `0.6.2Beta`）。**去后缀不等于升主次版本**——`0.6.x` 不是 `1.0.0`，玩法还在重建中。

**本轮不动的东西**：协议 `PROTOCOL` 保持 `dn6`（用户 m00441 拍板「当前版本没公开，不用升级协议版本」）。

## 0.5 外部参考文档库（本地离线，不在本仓库内）

用户提供的只读知识库，查官方 API 时**先查这里，不要凭记忆猜**：

| 库 | 路径 | 内容 |
| --- | --- | --- |
| Forge 1.20.1 官方文档 | `C:\CodeSpace\Java\forgedocs` | 官网 `docs.minecraftforge.net` 1.20.1 全量 70 篇 Markdown（英文原文）；入口 `knowledge/forge-1.20.1/_INDEX.md`，状态 `docs/status.md` |

- 典型用法：Forge 侧查 `knowledge/forge-1.20.1/<章节>/*.md`。**ModularUI 那套（`modularUIdocs` 与 `.lib/ModularUI-3.3.1-src/`）在 B12-B 已整块移除，只剩考古价值**——不要照着它写新界面代码，当前实现在 `client/gui/Dn*`（见 `docs/DECISIONS.md` D-69）。
- 本仓库 `docs/ref-libs/` 放的是**我们自己写的**第三方库分析（模板 `_TEMPLATE.md`），与上面两份外部库不是一回事。现有 6 份（源 jar 都在 `.lib/`，反编译源码在 `.lib/_extract/_src/`）：
  `REF-PHATLOOTS.md`（战利品）、`REF-RAIDCORE.md`（搜打撤战局）、`REF-EXTRACTION.md`（撤离）、`REF-BOMBDEFUSE.md`（爆破拆弹）、`REF-KEYACCESS.md`（门禁/钥匙）、`REF-EVACHUD.md`（撤离点 HUD 渲染与排版，含 Forge 1.20.1 接入）。
  **`REF-EVACHUD.md` 的 Forge 胶水在 per-target payload 里**：`META-INF/evachud/adapters/<sha256>.payload` 各是一个 zip，内含 `.bin`（实为 class）；反编译步骤见该文档 §0。

## 1. 项目概况

- Minecraft **Forge 1.20.1**（47.x）模组，Java 17，Gradle 构建；版本号 **0.6.2**（`gradle.properties:34`；B13-D 起去 `Beta` 后缀，B14-A 按末位 +1 升到 `0.6.2`）。
- **版本号规则**见 §0.6 末尾（每次改代码 `mod_version` 末位 +1，只改文档/注释/脚本的轮次不加）。
- 主要包：`src/main/java/com/deltanexus/system/`（功能模块）、`.../client/`（客户端 UI/HUD/键位）、`.../network/packet/`（C2S/S2C 包）、`.../test/`（GameTest）、`src/main/resources/assets/deltanexus/web/index.html`（Web 编辑器单页）。
- 模块划分：match（战局：raid/core/world/worldrule；**B13-A 删掉 `bomb`**）、extract（撤离点）、loot（战利品，只服务绑定容器）、container（解谜容器，电脑/保险箱已移除）、grid（网格背包）、warehouse/gear/trade/workbench/recipe/tree/class（仓储/装备/交易/工作台/配方/升级树/物品分类）、spawner（刷兵数据层，W13 起由 raid 的 `RaidSpawnerDriver` 调度）、compat（只剩 DFS 软依赖；**B12-A 删 TACZ 联动与子弹分级/弹甲、B13-B 删 InfiniVerse**）、hud、web（Web 编辑器）、tool（7 种配置标记棒）。
- **入口划分**：玩家/管理指令直接挂 `/dn` 根：`/dn raid ...`（搜打撤，含 `/dn raid world`、`/dn raid extract`、`/dn raid bounds`）、`/dn world`（全部世界规则分组视图）、`/dn spawner ...`（B5 恢复的**运行入口**：list/info/run/dry-run/log，配置编辑仍走 Web + 标记棒）。（`/dn bomb ...` 整棵指令树随 B13-A 删除。）

## 2. 构建 / 测试（每轮只跑必要次数）

```bash
# 迭代期类型检查（秒级，替代反复 gradle compileJava；改完一批跑一次）
python build/check-javac.py

# 交付前单次 gradle 编译（改完一批再跑，约 1–2.5 分钟）
./gradlew compileJava --offline --console=plain > build/xx-compile.log 2>&1; echo EXIT=$?

# 全量 GameTest（每轮最多 1 次；约 2–3 分钟；基线随用例数变化）
./gradlew runGameTestServer --offline --console=plain > build/xx-gametest.log 2>&1

# 打包（产出 build/libs/deltanexus-0.6.2.jar）
./gradlew build --offline --console=plain > build/xx-build.log 2>&1
```

- Windows 下 `pwsh` 的 `>` 重定向会写成 UTF-16：要么用 `2>&1 | Out-File -Encoding utf8`，要么让 Python 依次尝试 `utf-8-sig/utf-8/utf-16/gbk` 解码。
- **`check-javac.py` 的额外 classpath**：脚本内 extra 列表硬编码**两个** jar（`build/relocated/deltanexus-rhino-*-relocated.jar`（用通配 glob，跟着 `mod_version` 走）、`libs/tacz-1.20.1-1.1.8-hotfix.jar`）——**B12-A 删 TACZ 编译期依赖、B12-B 删 ModularUI 后只剩这两个**（rhino 是 Web 编辑器的 JS 引擎，仍必需）。新增/更换第三方编译期 jar 时**必须同步这个列表**，否则类型检查看不到库（W16 踩过）。
- **`runServer` 与 `runGameTestServer` 不能同时跑**：`run/` 世界目录有 `DirectoryLock`，前者不退出后者会报 `IOException: 另一个程序正在使用此文件`。验证完 Web 页面后**立刻 kill 后台 job**。
- GameTest 日志成功标志：`All N required tests passed :)`。**当前基线 455 用例**（2026-12-12 14:01:11，B14-A 后；`run/logs/latest.log:1111`）。**基线的历史演化（462 → 466 → 481 → 491 → 497 → 502 → 503 → 506 → 508 → 510 → 475 → 483 → 492 → 455）见 `docs/STATUS.md` §0 与 `docs/HISTORY-0.6.0.md`**，本文件只记当前值。**读 GameTest 失败原因必须用 `python build/gt-grep.py <关键字>`**——`run/logs/latest.log` 是 GBK，`grep` 直接跑中文会假阴性，`exit value 2/3` 也常常只是「用例红了」而不是「启动崩了」，失败名单在被截断的中间段（`required tests failed` 之后逐条列）。
- **新增测试类必须**：① 在 `DeltaNexus` 构造器测试注册块显式 `XxxTests.register()`；② 在 `src/main/resources/data/deltanexus/structures/<类名小写>.empty.snbt` 与 `run/gameteststructures/<类名小写>.empty.snbt` 各放一份结构模板，否则 `runGameTestServer` 启动即崩（W13 踩过）。

## 3. 硬性技术约束（踩过的坑）

1. **运行期禁止 `new Item(...)` / `new Block(...)` / 任何 `BuiltInRegistries` 写入**：Forge 1.20.1 的 `Item` 构造器会调用 `BuiltInRegistries.ITEM.createIntrusiveHolder(this)`，GameTest 期注册表已冻结 → `Registry is already frozen`。测试里要用物品，取 `DeferredRegister` 的 `RegistryObject.get()`（如 `LootItems.LOOT_BINDER.get()`）。
2. 服务端逻辑一律判 `level.isClientSide`；网络包服务端处理用 `DnPacket.runOnServer(player, msg)` 包一层（自带主线程调度）。
3. 配置写盘统一走 `com.deltanexus.system.config.JsonConfigWriter`（pretty-print，**吞 IOException**）→ 写完必须**回读校验**（文件存在 + 能解析 + 关键字段在）。
4. 权限：管理指令 `requires(s -> s.hasPermission(2/4))`，个别子命令再校验；玩家功能开关先看 `WorldRuleService.enabled(level, WorldFeature.XXX)`。
5. 语言文件 `zh_cn.json` / `en_us.json` **键集必须一致**（用脚本断言数量相等）；改 lang 用 Python 读写（`ensure_ascii=False, indent=2`，末尾换行），不要手改大文件。
6. 事件订阅：Forge 总线用 `@Mod.EventBusSubscriber(modid = DeltaNexus.MODID)`；mod 总线注册集中在 `DeltaNexus` 构造器（如 `ToolItems.register(modBus)`）。
7. **战局/撤离点等动态名称（`display_name`）直接写用户可读字面量**（如 `示例战局`），不要再写翻译键；旧配置里的 `match.*`/`*.name` 键由 `MatchNames` 回退成 id（用户反馈 m00001 #13）。语言键只用于物品名、界面固定文本等静态内容。
8. 新增/修改配置字段要同步：解析（默认值兜底）、默认 JSON 写出、Web 表单、`HANDOVER.md` 配置表、`README.md` 配置目录。
9. **tooltip 统一**：物品栏/箱子/JEI/其它 mod 界面的附加信息（价格 lore、全局 lore）统一由模组客户端 `ItemTooltipEvent` handler 渲染，**不写物品 NBT**。
11. **子弹相关的东西本模组一概不管**（B12-A 删 `bullet/` + `ballistic/` + `compat/tacz/`，伤害交回 TACZ）：不要再读也不要再写 `dn.BulletTier` / `dn.BulletAmmo` / `dn.MagLevels` / `dn.MagAmmo` 这些 NBT 键（旧存档残留会被忽略）。
12. **新测试类默认不会被执行**：忘记注册或缺少结构模板都静默不跑/直接崩，见 §2 两条硬性要求。
13. GameTest 假玩家没有连接对象：改坐标用 `player.setPos(...)`，**不要用 `moveTo`**（会走 `resetPosition` → NPE）。
14. **刷兵数据层不能删**：`SpawnerWorldStore` 的 points/groups 仍被 `RaidSpawnerDriver` 与标记棒使用；删掉的只是 `/dn spawner` 的**配置编辑**入口（运行入口 list/info/run/dry-run/log 仍在）。
15. **开关（`ToggleButton`）的边框色必须与填充色不同**——填充 = 边框时多开几个开关就连成一片纯色，数不清开了几个（用户 m02470 原话「勾选框的边框颜色要和勾选颜色不同，不然 config world 的界面连着一片黄色方块」）。现开态 = 暗金底 `DnTokens.TOGGLE_ON_BG` + 金框 `TOGGLE_ON_EDGE`，悬停提亮到 `TOGGLE_ON_HOVER_BG`；**改色时必须断言 `TOGGLE_ON_BG != TOGGLE_ON_EDGE`**，任何「填充 = 边框」的样式都算回归。双重守卫：`DnTokenTests.toggleFillDiffersFromEdge` 断言常量互异，`build/check-ui-tokens.py` 禁止界面文件出现手写色值（零容忍，6 位 RGB 也拦）——理由见 `docs/STATUS.md` §3zk / D-71。
16. **本模组零界面前置库**（B12-B 起，ModularUI 已整块移除）。**判据**：`grep -rn "client.modularui\|brachy\." --include=*.java src/main/java/` 必须零命中；有人想把库引回来，须先在 `docs/DECISIONS.md` 推翻 D-69。★ 顺带一条 GameTest 铁律：**GameTest 里不能调用任何客户端类的方法**（`RuntimeDistCleaner` 会在专用服务端拦下），只能引用它的 `static final` 编译期常量——`DnTokenTests` 首跑就是这么红的。
17. **API / 引擎行为一律不许凭记忆判断，必须取三处证据之一（用户要求，m01517）**：
    - ① **反编译字节码**（原版/Forge 交互顺序、方法调用先后、返回值语义）：`build/fg_cache/net/minecraftforge/forge/1.20.1-47.4.10_mapped_official_1.20.1/forge-1.20.1-47.4.10_mapped_official_1.20.1.jar` 单解目标 class 到 `build/javap/`，跑 `javap -p -c` 读 offset 顺序。**原版交互顺序只能这样读，不能从记忆或文档里推**。
    - ② **本地参考文档库**（§0.5）：Forge 官方文档 `C:\CodeSpace\Java\forgedocs`（入口 `knowledge/forge-1.20.1/_INDEX.md`）；`docs/ref-libs/` 里的第三方库分析。
    - ③ **联网查**（前两处都没有时）：Forge/NeoForge 官方文档、GitHub 源码、Modrinth/CurseForge 页面。
    - **禁止的做法**：凭印象说「原版会先 X 再 Y」「这个 API 应该是这样」；更禁止**第一次结论被自己怀疑后，用另一个推理去修补**而不是去验证（W19 事故：箱子抢占绑定器的根因连错两次，各浪费约半小时，第三次 `javap` 两分钟就定案）。一旦发现自己没有证据，**立刻停下来取证，不要在推理上叠加推理**。

## 4. 配置文件位置（运行时 `run/config/deltanexus/`，测试在 `build/` 对应目录）

| 文件 | 读取类 |
| --- | --- |
| `permissions.json` / `global.json`（刷兵保护）/ `logging.json`（刷兵日志）/ `trade.json` / `trade-stock.json` | `server/PermissionManager`、`spawner/GlobalConfig`、`spawner/LogConfig`、`trade/TradeConfig` |
| `world_rules.json`、`match/raids/*.json`、`match/global.json`、`extract/points.json`、`loot/tables.json`、`core/hud.json`、`web-editor.yml` | 见下方各模块 `*Config`（W14 起 `web-editor.yml` 新建默认 `enabled:false` + `127.0.0.1`） |
| `world_rules.json`（**14** 个功能开关，按 `WorldFeature.system()` 分 通用/搜打撤 两组；最后一位 `manufacture` 为 B6 新增，B12-A 删 `ballistic` / `bullet`、B13-A 删 `bomb` 后成为第 14 位） | `match/worldrule/WorldRuleConfig` |
| `loot/tables.json`（**v4**，PhatLoots 语义；只有绑定容器会用它；表级 `display_name` / `reset_seconds` / `global` 可缺省，缺省时不写盘） | `loot/LootConfig` |
| `extract/points.json` | `extract/ExtractConfig` |
| `match/raids/*.json`（含 `spawner_enabled/spawner_world/spawner_start_seconds/spawner_interval_seconds/spawner_groups/spawner_max_alive`，以及 **`bounds`** 长方体对角坐标） | `match/core/MatchRegistry` |
| `match/global.json`（`world.multi_instance/void_dimension/min_spacing/blocks_per_tick/clear_on_release` = 空维度多实例；B13-B 删掉 InfiniVerse 三键） | `match/core/MatchGlobalConfig` |
| `saves/<world>/deltanexus/spawners.json` + `pointgroups.json`（刷兵数据层，供 raid 刷兵与标记棒使用） | `spawner/SpawnerWorldStore` |
| 战利品方块绑定 | **方块实体 capability**（`deltanexus:loot_binding`，B1 起；随方块 NBT 存盘，不写 config、不写世界存档 SavedData；旧 `deltanexus_loot_links.dat` 已废弃） |

**旧文件不清理**：0.6.0 未发布，历史配置按「大胆切割」原则**不删除也不读取**（`ammo_tiers.json` / `armor_tiers.json` / `rules.json` 等）；例外是 `container/puzzle_containers.json` 里 `deltanexus:computer|safe` 旧条目在加载时过滤。

## 5. 工作方式（用户反馈的提速约定，m07972）

- **少猜多问**：需求有歧义先问（ask_user_question 给选项），不要猜着做一大轮。
- 批量改完只跑 **1 次 `compileJava`**；每轮最多 **1 次全量 GameTest**；两者之间不要反复小跑。
- 起服务端验证 UI 后立刻 kill；能静态验证的先静态验证（Web 内联脚本 extract 后 `node --check`、grep 断言）。
- 独立任务并行：用 `send_message` 让现有 teammate / `subagent` 做相互独立的模块（loot / web / tests），Lead 只做集成与验证。
- 大文件按行范围读（`HANDOVER.md` ~1100 行、`README.md` ~500 行、`index.html` 6000+ 行），不要整读。
- 文档改动用「断言式 patch 脚本」（`build/*-docs-patch.py`：每条替换断言恰好命中 1 次，失败不写盘），避免手滑。
- 改完功能后同步：`HANDOVER.md`（版本历史/功能总览/指令大全/配置表/测试基线/已知问题）、`README.md`（功能/指令/配置目录/版本历史）、`.dnplan/` 方案文档、`docs/STATUS.md`。

## 6. 交付前自检清单

- [ ] `python build/check-javac.py` → EXIT=0（只有既有 deprecation 警告）。
- [ ] 全量 GameTest `All N required tests passed`（当前基线 455）。
- [ ] `build/libs/deltanexus-0.6.2.jar` 重新产出，`jar tf` 抽查新资源（模型/lang/Web 页），版本号与 `gradle.properties` 的 `mod_version` 一致（现 `0.6.2`）。
- [ ] `python build/check-ui-tokens.py` → `UI TOKEN CHECK: PASS`（B12-D 起**零容忍**：`client/gui/` 下每个文件零颜色字面量，只豁免 `DnTokens.java`；8 位 ARGB / 6 位 RGB / 大负数色值三条都拦）。
- [ ] zh/en lang 键数相等（`python build/lang-check.py` 断言键集一致），无界面裸键。
- [ ] 文档计数（测试数、语言键数、功能 id 数）与实际一致。
- [ ] 没有残留字样、没有残留已删除功能的指令/按键说明（历史行除外；`/dn spawner`、computer/safe 应只剩历史说明）。
- [ ] Web 页面：无「配置文件/（未加载）」RAW 编辑、布局无溢出（≥1024 宽）、对比度达 WCAG AA；`node --check` 通过。
- [ ] 未提交/未授权的大范围重构不做；向用户汇报时逐条对应其反馈。

## 7. 跨批踩坑总表（反复踩到，不属于上面任何一节）

- **`check-javac` 的 `ERRORS=0` 是统计口径问题，必须看 `EXIT`。** 报「找不到符号」时 `ERRORS` 仍可能是 0。`build/check-javac.log` 是 GBK 且中文已成 `锟斤拷`（`decode('gbk', errors='replace')` 救不回来），只能靠 `'.java:' in line` 抓行号、读 ASCII 末行。
- **`RaidDefinition` 在 `com.deltanexus.system.match.raid`，不在 `match.core`。**
- **`WorldRuleService.enabled(String, WorldFeature)` 不存在**——按维度 id 查要用 `enabledByDimension(String, WorldFeature)`。
- **Minecraft 自带 gson 里 `JsonObject` / `JsonArray` 没有 `isEmpty()`**（`check-javac.py` 的独立 gson 有，`mc_gradle` 真跑报「找不到符号」）→ 一律 `size() == 0`。
- **`CfgField.integer(...)` 的范围参数是 `Integer`**，`decimal(...)` 才是 `Double`。
- **`build/classes/java/main` 会落后于源码**——覆盖率报告这类读 class 的脚本，跑前必须先 `mc_gradle compileJava`。
- **深层嵌套 `List.of(...)` 手数括号必错**（B7 在 `extract()` / `loot()` / `trade()` 连翻三次）→ 拆成私有方法，改完先跑 `python build/paren.py '<起始行片段>'`。
- **接线不能只看「有没有加判定」，要 grep 那个方法在不在调用链上——零调用 = 死代码。**（B6 第 17 位最初挂在 `ManufacturingService#openManufacture` 上，而它全仓无调用者；真实入口是 `startTask`。）
- **测试红了先问「代码错还是断言错」**：B10c 首跑红是断言在测 `start` 本该允许的行为，B10b 首跑红是测试抓出了真 bug。两种情况修法完全相反。
- **写「配置教程」这类文档必须先跑一遍真实配置再动笔**：B10b 凭 `edit` 的字段名列表推出的三处说法全是错的（`applyEdit` 的 switch 根本不认数组）。
- **切 Java 方法体用花括号深度，别用正则匹配缩进闭合括号**（方法内部有同缩进的嵌套块）。
- **复现 bug 用只读探针**（`build/ProbeHooksBug.java` / `ProbeRebase.java`）比改代码试错快得多，且能留下证据。
- **`runGameTestServer` 不能只靠 `--offline`**（缺 `net.minecraftforge:srgutils:0.4.11`）。
- **`build/patch_src.py` 的 `patch_many` 必须按文件累积应用**（第一版每条各读一次原文件，后一条覆盖前一条）。
- **`node` 不在 bash PATH**（用 `/c/Program Files/nodejs/node.exe`）。
