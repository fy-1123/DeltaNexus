# AGENTS.md — DeltaNexus 开发辅助文档

> 核心原则：**少猜多问**；先勘察、再小步验证；每轮只做必要的最小改动并验证。
>
> **重要信息不靠上下文**：当前任务台账在 `docs/PLAN-W18.md`（历史轮次见 `docs/PLAN-W13.md`、`docs/PLAN-W14.md`、`docs/PLAN-W15.md`、`docs/PLAN-W16.md`、`docs/PLAN-W17.md`），构建/验证状态在
> `docs/STATUS.md`，决策记录在 `docs/DECISIONS.md`，架构与历史在 `HANDOVER.md` / `README.md`。
> **0.6.0Beta 到底改了什么**看 `docs/CHANGELOG-0.6.0.md`（按批次总表 + 风险清单 + 用户原话）。接手先读这些。

## 0. 文档索引（docs/）

| 文件 | 内容 |
| --- | --- |
| `docs/PLAN-W13.md` | 当前轮（0.6.0Beta W13）用户 14 项反馈的逐项方案、分工、验证协议 |
| `docs/STATUS.md` | 构建/测试/打包状态表（哪些结论在什么状态下可用） |
| `docs/DECISIONS.md` | 关键设计决策记录（为什么这样做） |
| `docs/REVIEW-0.6.0.md` | 0.6.0Beta 全面评审（管理/玩家双视角的优化项与待拍板问题，2026-10-21） |
| `docs/PLAN-W14.md` | W14（0.6.0Beta A+B 批）方案、范围、验证结果 |
| `docs/AUDIT-admin-web.md` / `docs/AUDIT-client-ux.md` | W14 双视角审计明细（指令/Web/配置、客户端 UX/i18n） |
| `docs/PLAN-W15.md` | W15（HUD 重做、入口拆分、撤离点队伍规则、Web 拆分与引导、价值区间修复）方案与验证 |
| `docs/PLAN-W16.md` | W16（UI 前置库 ModularUI 接入 + 游戏内世界规则开关页）方案与验证 |
| `docs/PLAN-W17.md` | W17（游戏内配置页配色统一到仓库色系：`dn` ModularUI 主题）方案与验证 |
| `docs/PLAN-W18.md` | W18（ModularUI 转必需前置、勾选框配色事故、参考文档库登记、0.6.0 清单归档）方案与验证 |
| `docs/CHANGELOG-0.6.0.md` | **0.6.0Beta 到底改了什么**：按批次（W1–W18）列的玩家可感知变化总表 + 风险清单 + 用户原话 |
| `docs/0.6.0REBUILD-PLAN.md` | **0.6.0 重建计划（当前主线）**：逐条可溯源的现状核对（✅/🔧/❌/⚠ + 文件:行号）、26 条已拍板决策、B1–B6 实施批次。**开工前必读**，见 §0.6 |
| `docs/LEAD-PROMPT.md` | **Lead 工作规范**：角色边界与做/派阈值、派活七要素与模板、三层验收、状态表八列、skills 路由、上下文纪律。**派活与验收一律按它执行** |
| `HANDOVER.md` | 项目架构、模块、配置、指令、测试基线总览 |
| `README.md` | 面向使用者的功能/指令/配置说明 |

## 0.6 当前主线：0.6.0 重建计划（B1–B6）

`docs/0.6.0REBUILD-PLAN.md` 是 0.6.0 剩余工作的唯一事实源。它把「原插件有哪些坑、我们现状到哪、还要改什么」逐条对到文件与行号上。

**批次纪律（用户 m00441 拍板）**：

| 批次 | 内容 | 状态 |
| --- | --- | --- |
| B1 | 战利品绑定从 SavedData 改为挂在方块实体上的 capability + 绑定容器 `open_mode`（direct/lock/decrypt） | ✅ 已完成（2026-10-31 实现 + 2026-11-01 验收缺陷修复，**2026-11-02 二次验收后接 W19**） |
| **W19** | 用户 m01413 七条反馈（不属于 B1–B6 划分）：Web 不自动启动 / 六类 W1–W18 遗留彻底删除 / 容器标题可配置 / 搜空冷却 / openmode 补齐 / 游戏内第二配置页 `/dn config loot` / Web 文案瘦身 | ✅ 已完成（2026-11-02，待用户验收） |
| B2 | 门禁子系统（坐标表登记的门 + 一次性/耐久/永久卡 + 钥匙包容器物品 + Web 门禁页） | ✅ 已完成（2026-11-08，待用户验收；**Web 门禁页未做，留 B6**；游戏内配置页 `/dn config door` 已按 m08439 补齐） |
| B3 | 战局内禁用权限 9 类（全局默认 + 战局覆盖 + 新权限位 `key_pack_edit`） | ✅ 已完成（2026-11-10，待用户验收；**未做游戏内配置页**，留 B6 骨架批次；Web「战局·全局」页已做） |
| B4 | 出生点三策略（顺序 / 随机 / 同队共用一处） | 未开始 |
| B5 | 撤离点激活组自带坐标 + 刷兵独立入口 | 未开始 |
| B6 | 世界规则第 17 位（`manufacture`）+ 11 个没接线的位接线 + 配置 GUI 骨架三件套 + 工具棒按场景重组 | 未开始 |

批次内容以 `docs/0.6.0REBUILD-PLAN.md` §8 为准（该表是摘要，冲突时以计划文件为准）。

**每批必须走完的闭环**（不得跳步）：

1. 先写会失败的测试（GameTest），跑一次确认红。
2. 改代码，`python build/check-javac.py` 到 `EXIT=0`。
3. 全量 GameTest 到 `All N required tests passed`（每批最多跑 1 次）。
4. `./gradlew build` 出 jar，抽查资源。
5. 更新 `docs/STATUS.md`（结论可用性）、`docs/DECISIONS.md`（决策理由）、`docs/0.6.0REBUILD-PLAN.md`（该批状态改为已完成）、`HANDOVER.md` / `README.md`（用户可见部分）。
6. **停下来等用户验收**，得到确认后再开下一批（用户 m00441 明确要求）。
7. 验收后 `git commit` 存档点（用户要求提交但不推送）。

**本轮不动的东西**：`mod_version` 保持 `0.6.0Beta`；协议 `PROTOCOL` 保持 `dn6`（用户 m00441 前一轮拍板「当前版本没公开，不用升级协议版本」）。

## 0.5 外部参考文档库（本地离线，不在本仓库内）

用户提供的两份只读知识库，查官方/库 API 时**先查这里，不要凭记忆猜**：

| 库 | 路径 | 内容 |
| --- | --- | --- |
| Forge 1.20.1 官方文档 | `C:\CodeSpace\Java\forgedocs` | 官网 `docs.minecraftforge.net` 1.20.1 全量 70 篇 Markdown（英文原文）；入口 `knowledge/forge-1.20.1/_INDEX.md`，状态 `docs/status.md` |
| ModularUI 3.3.1 API | `C:\CodeSpace\Java\modularUIdocs` | 497 类 / 7975 条成员索引（`api/api-index.tsv`）+ 9 份分册（`docs/00-索引.md` … `docs/08-踩坑与约定.md`）；Agent 入口 `AGENT.md` |

- 典型用法：`rg "WidgetTheme" C:/CodeSpace/Java/modularUIdocs/api/api-index.tsv` 拿精确签名；Forge 侧查 `knowledge/forge-1.20.1/<章节>/*.md`。
- ModularUI **源码**在 `.lib/ModularUI-3.3.1-src/`（`.gitignore:17` 忽略，只读、不修改），文档与源码冲突时以源码为准。
- 本仓库 `docs/ref-libs/` 放的是**我们自己写的**第三方库分析（模板 `_TEMPLATE.md`），与上面两份外部库不是一回事。现有 6 份（源 jar 都在 `.lib/`，反编译源码在 `.lib/_extract/_src/`）：
  `REF-PHATLOOTS.md`（战利品）、`REF-RAIDCORE.md`（搜打撤战局）、`REF-EXTRACTION.md`（撤离）、`REF-BOMBDEFUSE.md`（爆破拆弹）、`REF-KEYACCESS.md`（门禁/钥匙）、`REF-EVACHUD.md`（撤离点 HUD 渲染与排版，含 Forge 1.20.1 接入）。
  **`REF-EVACHUD.md` 的 Forge 胶水在 per-target payload 里**：`META-INF/evachud/adapters/<sha256>.payload` 各是一个 zip，内含 `.bin`（实为 class）；反编译步骤见该文档 §0。

## 1. 项目概况

- Minecraft **Forge 1.20.1**（47.x）模组，Java 17，Gradle 构建；版本号 **0.6.0Beta**（`gradle.properties:34`）。
- **不要擅自升版本号**（用户明确要求：未授权不得改 `mod_version`，版本历史行也不得加新版本）。
- 主要包：`src/main/java/com/deltanexus/system/`（功能模块）、`.../client/`（客户端 UI/HUD/键位）、`.../network/packet/`（C2S/S2C 包）、`.../test/`（GameTest）、`src/main/resources/assets/deltanexus/web/index.html`（Web 编辑器单页）。
- 模块划分：match（战局：raid/bomb/core/world/worldrule）、extract（撤离点）、loot（战利品，只服务绑定容器）、container（解谜容器，电脑/保险箱已移除）、grid（网格背包）、warehouse/gear/trade/workbench/recipe/tree/class（仓储/装备/交易/工作台/配方/升级树/物品分类）、spawner（刷兵数据层，W13 起由 raid 的 `RaidSpawnerDriver` 调度）、ballistic（弹甲）、bullet（子弹分级：弹种×等级）、compat（TACZ/DFS/InfiniVerse 软依赖）、hud、web（Web 编辑器）、tool（9 种配置标记棒）。
- **入口划分**：玩家/管理指令直接挂 `/dn` 根：`/dn raid ...`（搜打撤，含 `/dn raid world`、`/dn raid extract`）、`/dn bomb ...`（爆破，含 `/dn bomb world`）、`/dn world`（全部世界规则分组视图）。**没有 `/dn spawner`**（刷兵已并入战局配置）。

## 2. 构建 / 测试（每轮只跑必要次数）

```bash
# 迭代期类型检查（秒级，替代反复 gradle compileJava；改完一批跑一次）
python build/check-javac.py

# 交付前单次 gradle 编译（改完一批再跑，约 1–2.5 分钟）
./gradlew compileJava --offline --console=plain > build/xx-compile.log 2>&1; echo EXIT=$?

# 全量 GameTest（每轮最多 1 次；约 2–3 分钟；基线随用例数变化）
./gradlew runGameTestServer --offline --console=plain > build/xx-gametest.log 2>&1

# 打包（产出 build/libs/deltanexus-0.6.0Beta.jar）
./gradlew build --offline --console=plain > build/xx-build.log 2>&1
```

- Windows 下 `pwsh` 的 `>` 重定向会写成 UTF-16：要么用 `2>&1 | Out-File -Encoding utf8`，要么让 Python 依次尝试 `utf-8-sig/utf-8/utf-16/gbk` 解码。
- **`check-javac.py` 的额外 classpath**：脚本内 extra 列表硬编码三个 jar（`libs/tacz-1.20.1-1.1.8-hotfix.jar`、`build/relocated/deltanexus-rhino-0.6.0Beta-relocated.jar`、`libs/modularui-mc1.20.1-3.3.1-dev.jar`）——新增/更换第三方编译期 jar 时**必须同步这个列表**，否则类型检查看不到库（W16 踩过）。
- **`runServer` 与 `runGameTestServer` 不能同时跑**：`run/` 世界目录有 `DirectoryLock`，前者不退出后者会报 `IOException: 另一个程序正在使用此文件`。验证完 Web 页面后**立刻 kill 后台 job**。
- GameTest 日志成功标志：`All N required tests passed :)`。**当前基线 424 用例**（`run/logs/latest.log:221`，2026-11-10 03:35，B3 战局内禁用权限后；417 + 新增 `MatchPermissionTests` 7 例）。历史：417（`run/logs/latest.log:220`，2026-11-09 02:26，DFS 改枪台后；405 + 新增 `DfsWorkbenchTests` 12 例）。历史：405（`run/logs/latest.log:227`，2026-11-08 01:42，B2 门禁后；398 + B2 新增 7 例门禁用例）。历史：398（`run/logs/latest.log:229`，2026-11-06 17:52，W23 性能审计后；395 + W23 新增 3 例）。**成功日志不逐条打印用例名**——核对用例是否真跑过要用「批次求和」（`defaultBatch:1..N` 各条数量相加），用名字 grep 返回空不能证明没跑（W23 踩过）。历史：395（`run/logs/latest.log:212`，2026-11-05，W22 随机铺格/搜过可开/类时长优先级 + m07096 冷却取货修复后；392 + W22 新增 3 例）。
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
9. **tooltip 统一**：物品栏/箱子/JEI/其它 mod 界面的附加信息（价格 lore、全局 lore、弹甲分级、分级子弹等级）统一由模组客户端 `ItemTooltipEvent` handler 渲染，**不写物品 NBT**。
10. **子弹分级数值是倍率**（`armor_damage_multiplier`/`flesh_damage_multiplier`，基于当前枪械基础伤害），不是定值；改公式时同步 `BulletMath`/`BulletText`/Web 弹夹页/文档。
11. **子弹身份 = (弹药物品 id, 等级)**（W13 #7）：`BulletConfig.tierFor(itemId, level)` 精确→物品默认等级→等级表；逐发 NBT `dn.BulletTier`+`dn.BulletAmmo`，弹匣 `dn.MagLevels`+`dn.MagAmmo`；旧按等级 API 必须保留兼容。
12. **新测试类默认不会被执行**：忘记注册或缺少结构模板都静默不跑/直接崩，见 §2 两条硬性要求。
13. GameTest 假玩家没有连接对象：改坐标用 `player.setPos(...)`，**不要用 `moveTo`**（会走 `resetPosition` → NPE）。
14. **刷兵数据层不能删**：`SpawnerWorldStore` 的 points/groups 仍被 `RaidSpawnerDriver`、炸弹安放点、标记棒使用；只删了 `/dn spawner` 指令入口与独立 Web 页。
15. **勾选框（`ToggleButton`）的边框色必须与填充色不同**（W18 事故，用户 m02470 原话「勾选框的边框颜色要和勾选颜色不同，不然 config world 的界面连着一片黄色方块」）：旧 `DnModularTheme` 开态是 `fill(HOVER_BORDER)` + `frame(HOVER_BORDER)` 整块纯金，16 行开关多开几个就连成一片黄、数不清开了几个。现在开态 = 暗金底 `TOGGLE_ON_BG=0xFF3A2F14` + 金框 `TOGGLE_ON_EDGE=DnUiTheme.HOVER_BORDER`，悬停只把填充提亮到 `TOGGLE_ON_HOVER_BG=0xFF4E3F1B`。**改色时必须断言 `TOGGLE_ON_BG != TOGGLE_ON_EDGE`**；任何「填充 = 边框」的开关样式都算回归。
16. **ModularUI 是必需前置**（W18 起）：`mods.toml` 里 `mandatory=true` + `side="CLIENT"` + `versionRange="[3.3,)"`。客户端缺库/版本过低直接启动失败（这是预期）；专用服务端与 `runGameTestServer` 不装库也必须能跑，所以 `ModularUIRuntime` 的探测与兜底**不许删**。
17. **API / 引擎行为一律不许凭记忆判断，必须取三处证据之一（用户要求，m01517）**：
    - ① **反编译字节码**（原版/Forge 交互顺序、方法调用先后、返回值语义）：`build/fg_cache/net/minecraftforge/forge/1.20.1-47.4.10_mapped_official_1.20.1/forge-1.20.1-47.4.10_mapped_official_1.20.1.jar` 单解目标 class 到 `build/javap/`，跑 `javap -p -c` 读 offset 顺序。**原版交互顺序只能这样读，不能从记忆或文档里推**。
    - ② **本地参考文档库**（§0.5）：Forge 官方文档 `C:\CodeSpace\Java\forgedocs`（入口 `knowledge/forge-1.20.1/_INDEX.md`）、ModularUI 3.3.1 的 `C:\CodeSpace\Java\modularUIdocs`（`api/api-index.tsv` 拿精确签名）；`docs/ref-libs/` 里的第三方库分析。
    - ③ **联网查**（前两处都没有时）：Forge/NeoForge 官方文档、GitHub 源码、Modrinth/CurseForge 页面。
    - **禁止的做法**：凭印象说「原版会先 X 再 Y」「这个 API 应该是这样」；更禁止**第一次结论被自己怀疑后，用另一个推理去修补**而不是去验证（W19 事故：箱子抢占绑定器的根因连错两次，各浪费约半小时，第三次 `javap` 两分钟就定案）。一旦发现自己没有证据，**立刻停下来取证，不要在推理上叠加推理**。

## 4. 配置文件位置（运行时 `run/config/deltanexus/`，测试在 `build/` 对应目录）

| 文件 | 读取类 |
| --- | --- |
| `permissions.json` / `global.json`（刷兵保护）/ `logging.json`（刷兵日志）/ `trade.json` / `trade-stock.json` | `server/PermissionManager`、`spawner/GlobalConfig`、`spawner/LogConfig`、`trade/TradeConfig` |
| `world_rules.json`、`match/raids/*.json`、`match/global.json`、`match/bomb/*.json`、`extract/points.json`、`loot/tables.json`、`ballistic/bullets.json`、`core/hud.json`、`web-editor.yml` | 见下方各模块 `*Config`（W14 起 `web-editor.yml` 新建默认 `enabled:false` + `127.0.0.1`） |
| `world_rules.json`（16 个功能开关，按 `WorldFeature.system()` 分 通用/搜打撤/爆破 三组） | `match/worldrule/WorldRuleConfig` |
| `loot/tables.json`（**v4**，PhatLoots 语义；只有绑定容器会用它；表级 `display_name` / `reset_seconds` / `global` 可缺省，缺省时不写盘） | `loot/LootConfig` |
| `ballistic/bullets.json`（tiers：同等级可多条、按 `items` 区分弹种；matrix/tooltip/reload 配置） | `bullet/BulletConfig`（`ballistic/BallisticConfig` W19 起只是空壳，方法签名保留但不再读写任何文件） |
| `extract/points.json` | `extract/ExtractConfig` |
| `match/raids/*.json`（含 `spawner_enabled/spawner_world/spawner_start_seconds/spawner_interval_seconds/spawner_groups/spawner_max_alive`）、`match/bomb/*.json` | `match/core/MatchRegistry`、`match/bomb/BombCatalog` |
| `match/global.json`（`world.dynamic_dimensions/dynamic_dimension_prefix/release_on_match_end` = InfiniVerse 动态维度） | `match/core/MatchGlobalConfig` |
| `saves/<world>/deltanexus/spawners.json` + `pointgroups.json`（刷兵数据层，供 raid 刷兵/炸弹安放点/标记棒使用） | `spawner/SpawnerWorldStore` |
| 战利品方块绑定 | **方块实体 capability**（`deltanexus:loot_binding`，B1 起；随方块 NBT 存盘，不写 config、不写世界存档 SavedData；旧 `deltanexus_loot_links.dat` 已废弃） |

**旧文件自动清理**：**W19 起全部取消**——`BallisticConfig#cleanupLegacyFilesOnce` 已删，`ammo_tiers.json` / `armor_tiers.json` / `rules.json` 不再被删除也不被读取（0.6.0 未发布，旧文件按「大胆切割」原则直接不管）；`container/puzzle_containers.json` 里 `deltanexus:computer|safe` 旧条目仍在加载时过滤。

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
- [ ] 全量 GameTest `All N required tests passed`（当前基线 424）。
- [ ] `build/libs/deltanexus-0.6.0Beta.jar` 重新产出，`jar tf` 抽查新资源（模型/lang/Web 页），版本号仍为 0.6.0Beta。
- [ ] zh/en lang 键数相等（脚本断言；W22 类时长指令后 951/951），无界面裸键。
- [ ] 文档计数（测试数、语言键数、功能 id 数）与实际一致。
- [ ] 没有残留字样、没有残留已删除功能的指令/按键说明（历史行除外；`/dn spawner`、computer/safe 应只剩历史说明）。
- [ ] Web 页面：无「配置文件/（未加载）」RAW 编辑、布局无溢出（≥1024 宽）、对比度达 WCAG AA；`node --check` 通过。
- [ ] 未提交/未授权的大范围重构不做；向用户汇报时逐条对应其反馈。

## 7. W13 完成摘要（重要，勿依赖上下文）

- 14 项用户反馈全部闭环，逐项证据见 `docs/PLAN-W13.md` §1；决策理由见 `docs/DECISIONS.md`。
- 关键架构变化：刷兵并入战局（`RaidSpawnerDriver` 读 `RaidDefinition.SpawnerSettings`，无 `/dn spawner`）；世界规则按系统分组（`/dn world` 三组 + `/dn raid world` + `/dn bomb world`，Web 分栏）；InfiniVerse 动态维度接线完成（开局 prepare / 传送取 level / 结束 release，失败回退固定维度）；子弹按（弹种, 等级）结算且逐发记录；战局名改字面量；电脑/保险箱方块资源与旧配置清理；旧弹甲配置加载时自动删。
- 验证：`build/w13-gametest5.log` 376 用例全绿；`build/w13-build.log` 打包成功；jar 已抽查。
- 未做/留给后续：服务端 UI 手测（用户可用新 jar 自测大厅/标记棒）；`PuzzleContainerBlockEntity` 死代码类（无入口、被测试引用）未删；Web 页面未做人工浏览器回归。

## 8. W14 完成摘要（0.6.0Beta A+B 批）

- **来源**：用户 m01425「遍历 0.6.0 全部内容，从管理者/用户角度找可优化点」；台账 `docs/PLAN-W14.md`，审计 `docs/REVIEW-0.6.0.md` / `docs/AUDIT-admin-web.md` / `docs/AUDIT-client-ux.md`。
- **A 正确性已完成**：撤离点拉杆/按钮真正生效（`extract/ExtractLeverService` + `match/core/ExtractLeverProgress`，永久开启不回退）；撤离点名改字面量（`extract/ExtractNames`）；`/dn help` 重写 + `/dn help <module>`；重载统一到 `server/DnReloadService.reloadAll()`；Web 默认关闭且只监听回环；`permissions.json` 缺项自动补全。
- **B 体验已完成**：术语统一；`/dn raid` 回执文案；HUD 字面量名/维度回退；键位仅 R 保留；大厅空提示；创造页拆两页 + `/dn tool give` 9 种 + tooltip 中英；可见硬编码中文清零。
- **验证**：`python build/check-javac.py` FILES=424 EXIT=0；`python build/w13-lang-check.py` 885/885 PASS；`./gradlew runGameTestServer` **378 全绿**（`build/w14-gametest4.log`，2026-10-22）；`./gradlew build` 成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,616,947 B）。版本号保持 `0.6.0Beta`。
- **未做**：C 批（命令树压缩、Web 页合并、移动端布局重构）；服务端 UI 手测建议用新 jar 自测一次。

## 9. W15 完成摘要（0.6.0Beta）

- **来源**：用户 m02081「HUD 重做、战局/爆破入口彻底拆分、撤离点队伍规则、Web 拆分与引导、价值区间修复」；台账 `docs/PLAN-W15.md`。
- **HUD**：`HudElement` = `RAID_INFO/EXTRACT_POINTS/BULLET_TIER`；世界状态整块删除；子弹等级改为左侧中部小方框（只显数字、持枪才显）；撤离点改为右侧独立纯文字面板（照 `.lib/mtkv_evachud` 观感，无图标/天气，分页）。
- **入口**：`M` 只开搜打撤大厅；新增 `key.dn.open_bomb_lobby`（默认未绑定）；`MatchLobbyScreen` 删页签；`/dn raid`、`/dn bomb` 分别打开两个大厅。
- **撤离点队伍规则**：`RaidDefinition.team_extract_points`（队伍专属点只追加）+ `allowedExtractPoints(teamId)`，tick/statesFor/interact/拉杆 4 处统一过滤；Web 战局页可编辑。
- **Web**：战局/爆破独立导航页 + 每页提示条/帮助抽屉；战利品页条目摘要 + 高级字段收起；准入价值 64 位按字符串读写。
- **修复**：大厅价值区间在战局未创建时恒为 0（改读战局定义 access_value）。
- **验证**：`python build/check-javac.py` FILES=424 EXIT=0；`python build/w13-lang-check.py` 872/872 PASS；`./gradlew runGameTestServer` **381 全绿**（`build/w15-gametest2.log`）；`./gradlew build` 成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,624,668 B）；Web 内联脚本 `node --check` 通过。版本号保持 `0.6.0Beta`。
- **未做**：服务端/客户端 UI 目视手测（无头环境）建议装新 jar 自测一次。

## 10. W16 完成摘要（0.6.0Beta）

- **来源**：用户 m00001「引入 UI 框架前置库用于更好的开发 UI，并为后续的配置游戏内可视化做准备」；台账 `docs/PLAN-W16.md`。
- **选型**：**ModularUI 3.3.1**（LGPL-3.0，Forge 1.20.1 原生支持，无需额外前置；对比 Cloth Config / ConfigUI / MidnightLib 逐一实测后选定）。
- **接法（W16 当时为软依赖；W18 起已转必需前置，见 §12）**：`gradle.properties` 加 `modularui_dev_jar_path=libs/modularui-mc1.20.1-3.3.1-dev.jar`；`build.gradle` 用 `compileOnly files(modularui_dev_jar_path)`；`mods.toml` 声明 `modularui` 可选依赖（`mandatory=false`、`[3.0,)`、`ordering=AFTER`、`side=CLIENT`）；未装库时模组照常运行，只在该页面入口给一条提示。
- **必须用 `-dev.jar` 而不是生产 jar**：项目是 `mapping_channel=official`，生产 jar 里 `ModularScreen` 是 SRG 名（`m_88315_`），用生产 jar 编译会因「未实现 `render(GuiGraphics,int,int,float)`」失败。两个 jar 都在 `libs/`（已被 `.gitignore` 忽略，不入库）。
- **分层（重要约定）**：`client/modularui/ModularUIRuntime` **不含任何 `brachy.*` 引用**（探测 `ModList.isLoaded("modularui")` + 兜底）；`client/modularui/ModularUIBridge` 是**唯一**引用 ModularUI 类型的类，只在探测通过后被调用 → 未装库时它永远不会被类加载，不会 `NoClassDefFoundError`。以后每加一个配置页：Bridge 加 `openXxx()`、Runtime 加入口、`ClientConfigCommand` 挂子节点。
- **已落地的两页**：`/dn config world`（`WorldRuleConfigScreen`，16 个世界规则开关）、`/dn config loot`（`LootConfigScreen`，W19 新增：表 id 下拉 + 容器标题 + 搜空冷却 + 全服共享 + 保存）。**第二页的数据流是「先请求后开界面」**——`buildUI` 由父构造器调用一次、拿不到服务端数据，所以 `ClientConfigCommand.openLoot` 先发 `C2SLootConfigRequestPacket`，`ClientConfigCommand.tick()` 在 2 秒内等 `S2CLootTablesPacket` 到达再调 `ModularUIRuntime.openLootConfig()`。以后再加需要服务端数据的页，照这个模式写，不要在 `buildUI` 里同步查。
- **示范界面**：`/dn config world`（客户端指令）打开 `client/modularui/WorldRuleConfigScreen`（`extends CustomModularScreen`）——16 个世界功能开关按 `WorldFeature.system()` 分「通用/搜打撤/爆破」三段列在 `ListWidget` 里（组内顺序 = `WorldFeature` 枚举序 = 网络位图位序，禁止重排），每行 `ToggleButton` 绑 `BoolValue.Dynamic`（读 `ClientWorldRuleState.isEnabled`）。
- **回写通道**：新增 C2S `C2SSetWorldRulePacket`（`dimensionId`/`featureId`/`enabled`），服务端校验「玩家功能开关 + OP2 + 合法 feature id + 非空维度」后走四步 `WorldRuleConfig.setDimension → save() → WorldRuleService.invalidate() → sendToAll()`；**协议 `dn5` → `dn6`**（29 包 = C2S 15 + S2C 14）。
- **验证**：`python build/check-javac.py` FILES=429 EXIT=0；`./gradlew compileJava` 成功；`./gradlew runGameTestServer` **384 全绿**（`build/w16-gametest2.log`，复审修正后复跑）；`python build/w13-lang-check.py` 879/879 PASS；`./gradlew build` 成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,636,706 B，版本号仍 `0.6.0Beta`）。
- **未做**：只做了世界规则一页；战局/撤离点/战利品等配置页仍在 Web 端，后续按同一分层逐页加。旧界面（仓库/交易行/背包等）未迁移。

## 11. W17 完成摘要（0.6.0Beta）

- **来源**：用户 m01452「有点太丑了吧，可以与当前仓库色系统一吗」——W16 页面能用但用的是库默认原版灰主题；台账 `docs/PLAN-W17.md`。
- **做法**：新建 `client/modularui/DnModularTheme.java`，用 **Java 侧注册**（`IThemeApi.get().registerTheme("dn", json)`）而不是资源包 JSON——颜色直接引用 `DnUiTheme` 常量（`PANEL_BACKGROUND`/`EDGE_LIGHT`/`HOVER_BORDER`/`TEXT_PRIMARY`/`TEXT_MUTED`/`SECTION_TEXT`），单一事实源。父主题 `DEFAULT`（不用 `vanilla`，避免带回原版九宫格贴图）。
- **登记时机（关键坑）**：必须放 **`FMLCommonSetupEvent`**（`ClientSetup.java:39-42` `event.enqueueWork(ModularUIRuntime::registerTheme)`），不能放 `FMLClientSetupEvent`——Forge 的 `ClientModLoader#onResourceReload` 把 mod 加载拆成两半，`FMLClientSetupEvent` 与 `ThemeManager#apply` 在第一次资源重载里并发，晚一步主题就丢一次（要等 `/mui reload_themes` 才回来）。
- **两个必须成对/显式写的坑**：①每个 widget 主题都要成对写 `:hover`——`ThemeManager.ThemeJson#parse` 在「有常规态无悬停态」时会把 hover 的 `background` 标成 `"none"`，`Widget#getThemeBackground` 随即回退到常规态背景，结果是**悬停毫无视觉反馈**（不是消失）；②开关外观必须由界面显式传 `background(true/false, ...)`——`AbstractCycleButtonWidget#getCurrentBackground` 优先返回 state 背景，主题里的 `toggleButton` 背景永远不会被画出来。
- **验证**：`python build/check-javac.py` FILES=430 EXIT=0；`./gradlew runGameTestServer` **384 全绿**（`build/w17-gametest3.log`，基线未变，W17 未加用例——主题是纯客户端渲染）；`python build/w13-lang-check.py` 879/879 PASS；`./gradlew build` 成功（`build/w17-build4.log`，`build/libs/deltanexus-0.6.0Beta.jar` 3,639,505 B）；`ModularUIRuntime.java` 内 `grep -c "brachy\."` = 0（分层未破）。版本号保持 `0.6.0Beta`。
- **未做**：界面目视手测（无头环境），配色是否「好看」只能人眼判定；其它配置页、旧界面迁移未动。

## 12. W18 完成摘要（0.6.0Beta）

- **来源**：用户 m02470「把 modularui 做成必需前置 / 勾选框边框色要和勾选色不同并写入工程谨记 / 两个文档库登记 / 确认 0.6.0 都更了什么」+ m02607「结果需要写入文档」；台账 `docs/PLAN-W18.md`。
- **必需前置**：`src/main/resources/META-INF/mods.toml:99-104` 改 `mandatory=true`、`versionRange="[3.3,)"`、`ordering="AFTER"`、`side="CLIENT"`。`side` 用 `CLIENT` 而非 `BOTH` 是因为服务端从不加载 `brachy.*`（写 `BOTH` 会把纯客户端 UI 的代价强加给服主）；版本收紧到 `3.3` 是因为 `DnModularTheme` 用到 `IThemeApi.registerTheme(String, JsonBuilder)`，低版本会在类加载期炸而不是给清晰提示。`ModularUIRuntime` 探测保留（服务端/GameTest/库被跳过时仍须安全空操作）。
- **勾选框事故**：`client/modularui/DnModularTheme` 开态由「整块纯金」改为「暗金底 `0xFF3A2F14` + 金框 `0xFFE3B653`」，悬停填充 `0xFF4E3F1B`；事故原因与「改色必须断言填充≠边框」写进 `AGENTS.md` §3 第 15 条与 `docs/DECISIONS.md` D-32。
- **0.6.0 清单**：新建 `docs/CHANGELOG-0.6.0.md`（§0 一句话总结 → §1 按 W1–W18 十一批次的玩家可感知变化 → §2 四类分类 → §3「用户要求 vs 实际交付」→ §4 风险清单（协议 dn1→dn6 / 被删功能 / 被改语义配置 / 已知问题）→ §5 需用户逐项指认的 8 条 → §6 用户原话）。
- **验证**：`python build/check-javac.py` FILES=430 EXIT=0；`./gradlew runGameTestServer` **384 全绿**（`build/w18-gametest.log`，基线未变——配色是纯客户端渲染，加不了用例）；`python build/w13-lang-check.py` 879/879 PASS；`./gradlew build` 成功（`build/w18-build.log`，`build/libs/deltanexus-0.6.0Beta.jar` 3,639,915 B）；`ModularUIRuntime.java` 内 `brachy.` 计数 = 0。版本号保持 `0.6.0Beta`。
- **未做**：界面目视手测（无头环境）；0.6.0 清单里用户不满意的条目**待其逐项指认**；其它配置页与旧界面迁移未动。

## 13. W19 完成摘要（0.6.0Beta）

- **来源**：用户 m01413 七条反馈（B1 二次验收后提出）：「web编辑器重启后不要自动启动」「游戏内的配置入口呢？我不是说了游戏内配置人口要和web，指令提供的基本相同吗？」「W1~W18旧版本的东西可不要，因为没有发布，大胆切割」「我要的可以绑定/配置模式的东西呢？怎么指令也没有了」「还是没有刷新表的内容，像插件一样来个冷却间隔与提示，还有容器标题是图一，要改成可配置的东西」「图二描述的过于长了」；两张截图 m01409（标题栏裸键 `container.deltanexus.loot`）、m01411（Web 战利品页 318 字长说明）。用户六问拍板：Web 彻底删 `enabled` 字段 / 游戏内建通用骨架且本批只做战利品页 / 六类遗留全删 / 表级 `reset_seconds` + `global` / 表级 `display_name` / openmode 缺的是「tab 补全和 help」。
- **A1 Web 永不自动启动**：`web/WebConfig` 的 `enabled` 字段整体删除（默认值常量、load/save 行、访问器一并删）；`DeltaNexus` 构造期只打一行提示，不再 `WebEditorServer.start()`；`/dn web on|off` 只管本次进程、不写盘；`WebEditorServer` 的 `web_enabled` 改读 `isRunning()`。
- **A2–A7 六类遗留彻底删除**：`loot/LootTrigger` 枚举 + Web `by_trigger` 校验；`loot/LootService` 四个 `@Deprecated` 空壳及 4 处调用点；`ballistic/BallisticConfig.cleanupLegacyFilesOnce`（`BallisticConfig` 退化为空壳但保留签名）；`PuzzleContainerBlockEntity` + `PuzzleContainerMenu` + `PuzzleContainerScreen` + `PUZZLE_CONTAINER_MENU` 别名；v1/v2/v3 战利品结构迁移（只认 `loot_list`，`version != 4` 直接重写）；Web「高级 · 条件与旧版字段」折叠区与全部旧字段展示。
- **A8 容器标题可配置**：`LootTable` 加 `display_name`；`LootContainerMenu.titleFor(tableId)` 三级回落（表级字面量 → `container.deltanexus.loot`「战利品容器」→ 绝不裸 id/裸键）。
- **搜空冷却**：`LootTable` 加 `reset_seconds`（0 = 不冷却，上限 86 400）+ `global`；`LootSearchService` 新增 `COOLDOWN_UNTIL` / `startCooldown` / `cooldownRemainingMs` / `expireCooldown` / `announceCooldown` / `durationComponent` / `resetContainerAt` / `cooldownRemainingAt`；`reveal` 搜空时启动冷却并提示，`startSlot` 与 `openBoundContainer` 两处拦截（**W21 起 `reveal`/`startSlot` 已删，改 `beginLoot` + `finish`**）。冷却只存内存（重启重置，理由见 `DECISIONS.md` D-34 决策 5）。
- **openmode 补齐**：命令本体早就在，补的是 `msg.dn.help.loot` 加 `openmode` / `reset` 两行、`/dn loot info` 加 `cooldown` / `reset_seconds` / `global` / `display_name` 四行、新增 `/dn loot reset [pos] [world]`、`mode` 补全 `direct|lock|decrypt`。
- **Web 战利品页瘦身**：318 字说明改两句；帮助抽屉 5 条；表属性卡片加三个字段输入（默认值不写盘，与服务端 `toJson` 一致）；删 `lootRenderLegacy` / `lootIsV3` / `lootCondAdd|Del` / 7 条 `.dn-adv*` 死 CSS。
- **游戏内第二配置页 `/dn config loot`**：新建 `client/modularui/LootConfigScreen`，两个页签——「表级字段」与「掉落条目」。数据流「先请求后开界面」（`C2SLootConfigRequestPacket` → `S2CLootTablesPacket` → `ClientLootConfigState` → `ClientConfigCommand.tick()` 2 秒内等包再开）；表级写回 `C2SSetLootTableFieldsPacket` → `LootConfig.updateTableFields`（OP2 校验、越界拒绝、写盘失败回滚）。**W19 UI 重做（用户 m03567「丑死了」「编辑表项也加上」）把条目编辑搬进游戏内**：条目树按表懒加载（`C2SLootTableDetailRequestPacket` → `S2CLootTableDetailPacket` 下发 `loot_list` JSON → `ClientLootConfigState.setDetail`），界面用 `LootTreeEdit` 做树变换（替换/删除/加子项/JSON 往返），整棵写回 `C2SSetLootTableLootListPacket` → `LootConfig.updateTableLootList`；单节点编辑走 `Dialog` 二级面板（`IPanelHandler.simple` + `deleteCachedPanel()` 复用）。**游戏内页仍不能新建表**（只能改已有表的字段与条目）。`ModularUIRuntime` 内 `brachy.` 计数保持 0。
- **协议**：仍 `dn6`；注册项 69 → **76**（C2S 44 + S2C 32；W19 追加 4 个包含 `S2COpenLootConfigPacket`，UI 重做再追加 3 个条目编辑包）。**W21 删除 4 个搜索包（`C2SSearchStartPacket` / `C2SSearchCancelPacket` / `S2CSearchProgressPacket` / `S2CLootRevealPacket`）→ 72（C2S 42 + S2C 30）。**（W19/W20 的 76 是历史值，当前以 72 为准。）
- **验证**：`python build/check-javac.py` FILES=439 EXIT=0；`./gradlew runGameTestServer` **398 全绿**（`run/logs/latest.log`，2026-11-03 23:22，基线 397 → 398）；`python build/w13-lang-check.py` **942/942** PASS；`./gradlew build` 成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,707,595 B）；`node --check` 通过（内联脚本 208,272 字符）。版本号保持 `0.6.0Beta`。
- **未做**：界面目视手测（无头环境）；Web 战利品页仍未暴露 `open_mode`（方块级，归 B6 的 Web 门禁页）；战局/撤离点/弹甲配置页仍在 Web。

## 14. W20 完成摘要：战利品容器三问（0.6.0Beta）

- **来源**：用户 m04977「打开战利品容器没有东西，reset提示没有搜刮记录，reset除了【指标】【维度】还要【角1】【角2】【维度】与【维度】这两种方式」。决策见 `docs/DECISIONS.md` D-35。
- **① 打开容器空 = 覆盖层门控 bug**：`client/gui/DnContainerScreen.render` 原 `if (!containerMode() || !ClientLootSearchState.hasAny()) return;` —— 新开容器时服务端只 `replayReveals` 补发**已揭示**格，无历史即 0 包 → `hasAny()` 恒 false → 整块搜索覆盖层不画（无压暗、无提示，只看到 54 个空槽位）。**修法：只判 `containerMode()`**。战利品容器槽位本来就是 `SimpleContainer(54)` 空占位（物品搜出时直接进背包），槽位空是设计。
- **② reset「没有搜刮记录」= 维度键缺失**：`LootSearchService.POSITION_IDS` 原为 `Map<BlockPos, UUID>`，跨维度同坐标共用 UUID，且 `LootCommand.resetAt` 收了 `level` 却完全没用。现改为 `Map<PositionKey, UUID>`（`PositionKey = record(ResourceLocation dimension, BlockPos pos)`，维度取 `level.dimension().location()`，null 兜底 `minecraft:overworld`）；`resetContainerAt` / `cooldownRemainingAt` 都改收 `Level` 参数。
- **③ reset 四种形态**：`reset`（视线所指）/ `reset <pos> [world]` / `reset <pos> <pos2> [world]`（双角盒，角点顺序任意）/ `reset <world>`（整维度）。`pos`（`BlockPosArgument`）与 `world`（`DimensionArgument`）同级同名但类型不重叠，Brigadier 能区分。批量结果走新增 `ResetReport(int containers, int removed)` + `isEmpty()`。
- **`BlockPos` 在 1.20.1 没有 `min`/`max`**（javap 核实，只有 `betweenClosed` / `betweenClosedStream` / `randomBetweenClosed`）→ 盒归一必须手写 `Math.min`/`Math.max` 逐轴算 `minX/minY/minZ/maxX/maxY/maxZ`，再 `inside(...)`（含边界）。
- **测试**：`LootServiceTests.loot_reset_single_box_and_dimension`（新增 1 例，覆盖单点/双角盒/整维度/空盒/不同坐标 UUID 不撞）。**坑**：`cooldownRemainingAt` 只在表 `resets()`（`reset_seconds > 0`）时才有冷却可查，用例必须装带 `reset_seconds` 的配置（新增 `RESET_CONFIG_JSON`），否则「reset 后无冷却」的断言恒真而假绿。另：`containerIdOf(player, pos)` 以 `player.containerMenu` 为键，同玩家同菜单对两坐标调用会复用 UUID，测试里造两个坐标要用两个玩家。
- **lang**：新增 4 键 `msg.dn.loot.admin.reset.ok.box` / `reset.none.box` / `reset.ok.dimension` / `reset.none.dimension`；`msg.dn.help.loot` 的 reset 说明由 1 行拆成 3 行（单点 / 双角盒 / 整维度）。脚本 `build/w20-lang-reset.py`（断言式）。
- **验证**：`python build/check-javac.py` FILES=439 EXIT=0；`mc_gradle runGameTestServer` **398 全绿**（`run/logs/latest.log:213`，2026-11-03 23:22，基线 397 → 398）；`python build/w13-lang-check.py` **942/942** PASS；`mc_gradle build --offline` 成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,707,595 B，1439 条目）。版本号保持 `0.6.0Beta`，协议仍 `dn6`，注册项仍 76。
- **未做**：界面目视手测（无头环境）；`LootBinding.markGenerated` 仍零调用点（「只生成一次」是死代码）；`LootCommand.java:276` 有一行排版残留。
## 15. W21 完成摘要：搜刮改成「开箱自动逐格揭开」（0.6.0Beta）

- **来源**：用户 m05640「搜刮我不是要这种，要和插件的效果一样」——指 PhatLoots 那种手感。三问澄清结果：① 流程 = 开箱即自动逐格揭开（没有长按、没有进度条）；② 物品去向 = 留在容器槽里玩家自己拿；③ 单格时长 = 按物品稀有度，在背包 grid 的物品类 `class` 里加对应属性。决策见 `docs/DECISIONS.md` D-36。
- **服务端流程**（`loot/LootSearchService`）：`beginLoot(player, pos, tableId, now)` 开箱即 `LootService.prepareForContainer`（整表掷一次）→ 切成 ≤54 堆铺进容器 → `LootSearchSession` 按每格时长排时间轴 → `tick` 里 `nextDueSlot` 到点 `revealSlot` 并把真物品 `container.setItem(slot, real)` → 全部揭开后 `finish`（表 `resets()` 时启动 W20 的冷却）。**`ServerPlayer` 每 tick 自动 `broadcastChanges`，服务端改容器内容无需手动广播**（javap 核实 `ServerPlayer.tick` offset 41-45）。
- **`LootSearchSession` 重写**：从「线性进度 + `record Progress`」改成「`contents` + `slotSeconds[]` + `revealAtMs[]` + `BitSet revealed`」的绝对时间轴；`nextDueSlot` / `revealSlot` / `pause` / `resume` / `revealAllRemaining`。**空格不占时间**（`scheduleFrom` 只排有内容的格，否则 54 格里只掉 3 件也要等 54 格走完）。
- **`LootContainerMenu` 成为真实内容源**：54 格改由服务端 `SimpleContainer` 持有；新增 `public static class LootSlot extends Slot`，`mayPickup` / `allowModification` 对占位物返回 false，`quickMoveStack` 对占位格直接返回 `ItemStack.EMPTY`（**javap 核实 `AbstractContainerMenu` 字节码里 `Slot.mayPickup` 出现在 5 处 `doClick` 分支**）；`removed(Player)` 由 `cancel` 改为 `pause`。
- **占位物 `deltanexus:loot_search_item`**：`LootItems.LOOT_SEARCH_ITEM`（`stacksTo(1)` + `Rarity.EPIC`）+ `LootItems.searchPlaceholder()`（名字走 lang 键）；模型 `assets/deltanexus/models/item/loot_search_item.json` 只写 `{"parent":"minecraft:item/compass"}`，不新增纹理。**踩坑：`LootItems.register(IEventBus)` 一度被整段漏掉，`DeltaNexus.java:61` 报「找不到符号」——改 `LootItems` 时必须保留这个注册方法。**
- **单格时长在 `GridClassConfig` 用独立键**：`grid_classes.json` 新增 `search_seconds`（类名 → 秒数），**不塞进 `classes` 的 `[R,G,B,A]` 数组**（否则破坏颜色解析）；`toJsonString` 只在非空时写该键，老文件字节等价。默认 `common 0.4 / rare 0.8 / epic 1.2 / legendary 1.8`，未配类兜底 `DEFAULT_SEARCH_SECONDS=0.5`，夹在 `[0.05, 30]`。
- **删掉的链路**：4 个网络包（`C2SSearchStartPacket` / `C2SSearchCancelPacket` / `S2CSearchProgressPacket` / `S2CLootRevealPacket`）、客户端状态机 `ClientLootSearchState` 与其 8 个单测、`DnContainerScreen` 的长按/进度条/发包全部逻辑（现在只对占位格压暗 + 画一行 `gui.dn.loot.hint`）。注册项 76 → **72**（C2S 42 + S2C 30）。
- **验证**：`python build/check-javac.py` `FILES=433 EXIT=0`；`mc_gradle runGameTestServer` **392 全绿**（`run/logs/latest.log:298`，2026-11-04 16:50，基线 398 → 392 = 删 8 例）；`python build/w13-lang-check.py` **942/942** PASS；`mc_gradle build --offline --no-daemon` 成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,697,856 B，1433 条目）。版本号保持 `0.6.0Beta`，协议仍 `dn6`。
- **`build --offline` 前两次超时**（600s 报 `Gradle build daemon disappeared unexpectedly`、900s 无输出）→ 第三次加 `--no-daemon` 2m37s 成功。**以后打包直接用 `--no-daemon`。**

## 16. W22 完成摘要：搜刮细节（随机铺格 / 搜过可开 / 不可跳过 / 每人独立进度 / 类时长优先级）

- **来源**：用户 m06308「物品的位置要随机分布，不要排在一起，容器被搜索过了也要可以打开，确保搜索无法被一下跳过：打开容器后马上关闭再打开不会跳过搜索（原插件有这个bug），别人打开过的我再打开不会跳过（即每一个独立搜索进度）」+ m06309「物品类与默认搜索时间的优先级可调」。决策见 `docs/DECISIONS.md` D-37。
- **随机铺格**：`LootService.prepare` 新增 `shuffledSlots(int, RandomSource)`（Fisher-Yates），先把 0..53 洗牌再逐堆落位。**测试不能假定内容在第 0 格**——`LootBindingCapabilityTests` 例 6 的硬断言已改成扫格找占位格。
- **搜过的容器可打开**：新增静态表 `LEFTOVERS`（键 `containerId|playerId`），`beginLoot` 在 `SEARCHED` 非空时按快照摆回自己没拿走的东西；`snapshotOf` 跳过占位物；`pause`（关箱，含「无会话但已搜完」的情况）与 `finish`（揭完）都刷新快照。
- **不能跳过搜索**：`pause` 不推进时间轴、`resume(nowMs)` 直接 `scheduleFrom(nowMs)` 重排剩余格。**这是故意的**——保存「已走毫秒」正是原插件的 bug。
- **每人独立进度**：`SEARCHED` / `PAUSED` / `LEFTOVERS` 键都带 `playerId`；清理用 `endsWith('|'+playerId)` / `startsWith(containerId+'|')`，**改键格式必须同步这三处**。
- **类时长优先级**：`GridClassConfig` 新增 `searchClassSecondsEnabled`（缺省 true）+ `searchDefaultSeconds`（缺省 0.5）；`searchSecondsOf` 在类没配时长时**一定回落兜底**（不秒搜）；`toJsonString` 只在偏离默认时写两个新键。
- **指令 `/dn class search`**：`search` / `time <类> <秒>` / `clear <类>` / `default <秒>` / `on|off` / `help`，`/dn grid class search` 等价；写成功后 `ManufacturingService.broadcastGridConfig()`。`/dn class list` 每类显示搜刮时长。
- **冷却只拦「再搜」，不拦「取货」**（用户 m07096「搜过的容器打不开，提示搜空等待冷却」）：`beginLoot` / `openBoundContainer` 的冷却门控是 `cooling > 0L && !hasLeftovers(containerId, playerId)`——容器里还有剩货就照常打开。
- **`containerIdOf(ServerPlayer, BlockPos)` 必须坐标优先**（m07096 的第三个根因）：旧实现把 `player.containerMenu`（右键瞬间还是 `InventoryMenu`）`computeIfAbsent` 进 `MENU_IDS`，导致**背包菜单被永久绑到第一个容器的 UUID**，一个箱子进冷却会连累别的箱子。现在 `POSITION_IDS` 是唯一事实源，`MENU_IDS` 只做「当前菜单 → 刚才那个坐标」的桥。**以后任何「按菜单取容器身份」的写法都要先想这一步的菜单是谁。**
- **`GridClassConfig` 没有 `clearForTests()`**：GameTest 调 setter 会写真实 `run/config/deltanexus/grid/grid_classes.json`，所以类时长用例只做只读断言。
- **验证**：`python build/check-javac.py` `FILES=433 EXIT=0`；`mc_gradle runGameTestServer` **395 全绿**（`run/logs/latest.log:212`，2026-11-05 19:28，392 → 395 = 新增 3 例；m07096 修复后复跑仍 395）；`python build/w13-lang-check.py` **951/951** PASS；`mc_gradle build --offline --no-daemon` 成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,706,198 B，1433 条目）。版本号保持 `0.6.0Beta`，协议仍 `dn6`，注册项仍 72（C2S 42 + S2C 30）。
## 17. W23 完成摘要：性能审计（四处热路径修复 + 六项存疑只记录）

- **来源**：用户 m00521「帮我审计代码并修复，检查潜在性能漏洞」；m00528「不要向我询问，此次对话，存疑就先记录不管他」（本会话禁用 ask_user_question，不确定项只进台账）。台账 `docs/AUDIT-PERF-W23.md`，决策 `docs/DECISIONS.md` D-38。
- **方法**：先静态扫描（`build/perf-scan.py` 扫 433 个 java 文件、12 类模式 → `build/perf-scan.txt` 931 行），再对候选逐条取代码证据，最后**先写会失败的 GameTest 再改代码**（红 → 绿）。`STATIC_MAP` 62 张静态表逐条判定后，**唯一确证泄漏**是 `LootSearchService` 的 `CONTAINER_POSITIONS` / `CONTAINER_TABLES` / `POSITION_IDS`（`clearPlayer` 完全不动它们）。
- **P-1 `MatchManager.instances()` 每 tick 重排**：`tickAll` / `MatchEvents` / `ExtractService` 三处每 tick 各调一次，每次 `new ArrayList` + `sort` + `List.copyOf`。改为 `volatile SNAPSHOT` + 双检锁缓存（`MatchManager.java:29/32/38/108-125`），`register`(`:55`)/`unregister`(`:68`)/`clear`(`:173`) 失效缓存，诊断探针 `snapshotRebuilds()`(`:128`)。**稳态返回同一实例**，字典序语义不变（`MatchCoreTests.java:721` 仍绿）。
- **P-2 `RaidDefinition.allowedExtractPoints` 在玩家循环内重建列表**：构造期预计算 `teamAllowedExtractPoints`（`RaidDefinition.java:160/201`，`buildTeamAllowed`(`:610`) 全局在前→专属追加→去重保序→`List.copyOf`→`Map.copyOf`），`allowedExtractPoints`(`:594-601`) 变纯查表；未配/null/空白仍返回 `extractPoints` 字段本身。**不要改成惰性 `ConcurrentHashMap`**——该类 javadoc 明写「实例创建后不可变」。
- **P-3 三张容器登记表无界增长（唯一确证泄漏）**：`tick` 每 `PRUNE_INTERVAL_TICKS = 600L`（`LootSearchService.java:64`）调 `pruneIdleContainers()`(`:1108`)；`registered <= live.size() + PRUNE_SLACK(256)`(`:67`) 直接早退不遍历；`unregisterContainer`(`:595`) 补 `POSITION_IDS.values().removeIf(...)`。**`SEARCHED` 绝不随登记回收**（否则是「开满 N 个箱子就能刷新战利品」的刷金漏洞）；`COOLDOWN_UNTIL` 有裸 UUID（global）与 `containerId|playerId` 两种键形态，解析要都吃得下（`collectContainerIds`(`:1132`)）。
- **P-4 `DeltaNexus.onServerTick` 重复取值**：`ServerLifecycleHooks.getCurrentServer()` 4 次 + `System.currentTimeMillis()` 3 次 → 提为两个局部变量（`DeltaNexus.java:211-213`），**调用顺序与 null 语义逐字不变**（`BombService` 依赖 `tickAll` 之后的时刻）。
- **判定为误报（记进台账别再翻）**：`NEW_IN_RENDER` 是 `MatchHookRunner.java:111` 指令钩子非渲染；`BLOCKENTITY_LOOKUP_LOOP` 7 处全单次事件路径；`LEVEL_GETBLOCKSTATE` 20 处无每 tick 调用；`SYNCHRONIZED` 81 处是各 Config 懒加载。
- **存疑只记录（Q-1..Q-6）**：每格 `playRevealSound` 是手感设计；`SEARCHED` 不回收（见上）；`GridLockManager.MONITORS` 锁对象表无泄漏证据；`tick` 里 `new ArrayList<>(SESSIONS.keySet())` 会话数个位数；`ExtractService` 两个 `HashSet` 是 `retainAll` 正确性前提且已按 `PROBE_INTERVAL = 10` 节流；`unregisterContainer` 生产路径无调用点（已由 P-3 覆盖）。
- **验证**：`python build/check-javac.py` `FILES=433 EXIT=0`（17:19）；`./gradlew runGameTestServer --offline --console=plain` **398 全绿**（`build/w23perf-gametest.log:1149` 与 `run/logs/latest.log:229`，17:52:27）；`./gradlew build --offline --no-daemon` 成功（`build/w23perf-build.log:39` `BUILD SUCCESSFUL in 2m 2s`，`build/libs/deltanexus-0.6.0Beta.jar` 3,709,634 B / 1433 条目，较前增 3,437 B）；jar 内 zh/en 均 951 键。版本号保持 `0.6.0Beta`，协议仍 `dn6`，注册项仍 72。
- **红状态怎么造**：先只写测试 → `check-javac` 报 10 条「找不到符号」且**只指向尚不存在的新方法**（`containerRegistrySize()` / `isRegisteredContainer(UUID)` / `snapshotRebuilds()`）。用例 2（缓存实例相等）不需要新符号，编译就能过、运行必红。
- **未做**：界面目视手测（无头环境）；集显/客户端渲染性能未测（本轮修复全在服务端逻辑，与显卡无关）。

## 18. B2 完成摘要：门禁子系统（0.6.0Beta，2026-11-08）

- **来源**：用户 m07644「搜空了也要可以打开+开始 B2 门禁子系统」的第二条；需求源 `docs/0.6.0REBUILD-PLAN.md` §5 第 1/2/8/25 条 + §8 的 B2 行；决策 `docs/DECISIONS.md` D-40；参照 `docs/ref-libs/REF-KEYACCESS.md`（只抄产品决策，不抄 Bukkit 基础设施）。
- **新建 `src/main/java/com/deltanexus/system/door/` 14 个类**：`DoorEntry`（门记录，只存坐标 + 认哪些卡 + 是否一次性）、`DoorCardDef`（卡定义，`Kind = PERMANENT|ONCE|DURABLE`）、`DoorWorldStore`（`doors.json` 读写，形状 `{"doors":{...},"cards":{...}}`）、`DoorManager`（按世界文件夹缓存的 store 管理器，照 `SpawnerManager`）、`DoorCards`（卡 NBT 读写，键 `deltanexus.keycard.id` / `.uses`）、`KeyPackItem`（钥匙包物品，NBT 键 `deltanexus.keypack.items`，9 格）、`KeyPackMenu`（`AbstractContainerMenu`，客户端从手上物品堆读 NBT、**不新增同步包**）、`KeyPackSlot`（内部类，只读时 `mayPlace`/`mayPickup`/`allowModification` 全 false）、`DoorItems`（`DeferredRegister<Item>` 只注册 `key_pack`）、`DoorMenus`（`DeferredRegister<MenuType<?>>`）、`DoorKeyPackService`（6 级查找 + `CardRef` 写回 + `editable`）、`DoorStateService`（战局级共享门状态 + `setDoorOpen` / `lowerHalf`）、`DoorEvents`（右键拦截 + 死亡不掉钥匙包）、`DoorCommand`（`/dn door` 子树）。
- **客户端**：`src/main/java/com/deltanexus/system/client/gui/KeyPackScreen.java`（`AbstractContainerScreen<KeyPackMenu>`，复用 `generic_54.png`）；`ClientSetup.java` 注册 `MenuScreens`。
- **资源**：`src/main/resources/assets/deltanexus/models/item/key_pack.json` = `{"parent": "minecraft:item/bundle"}`；结构模板 `doortests.empty.snbt` 两处（`src/main/resources/data/deltanexus/structures/` 与 `run/gameteststructures/`，各 3266 B）。
- **接线五处**：`DeltaNexus` 构造器加 `DoorItems.register(modBus)` + `DoorMenus.register(modBus)` 与测试注册 `DoorTests.register()`；`CommandDN` 加 `/dn door` 子树（`requires(s -> s.hasPermission(2))`）+ Tab 补全 + help 键映射；`MatchEvents` 的 raid ENDED 分支在 `clearLeversForRaid` 后调 `DoorStateService.clearForRaid`；`PermissionManager` 第 9 位 `TYPE_KEY_PACK_EDIT = 8` / `TYPE_COUNT = 9` / `TYPE_KEYS` 追加 `key_pack_edit` / 工厂默认 false。
- **两个必须记住的坑**：① **钥匙包里的卡改完必须写回 NBT**——`KeyPackItem.listOf` 给的是 `ItemStack` 副本，`CardRef` 要记 `pack` + `index`，改完 `list.set(index, card.save(...))`（空则 `remove`）再 `setList`；② **不受管的门绝不能 cancel 事件**——`store.doorAt(...)` 没命中就直接 return 交还原版，否则全世界的门都被吃掉。
- **`DoorBlock.setOpen` 自带幂等 + 音效 + `gameEvent`**（javap 核实），门开关一律走它，不要手写 `setBlock`。坐标一律存下半块（`HALF == LOWER`）。
- **红石会覆盖门禁开的门**：`neighborChanged` 里 `powered != OPEN` 就改 `OPEN`，当前不拦，**受管门不要接红石**。
- **未做**：Web 门禁页（§5 第 26 条，留 B6）；卡 tooltip 未接 `ItemTooltipEvent`；`/dn door` 卡 id 无 Tab 补全。
- **游戏内配置页（用户 m08439「门禁系统的相关配置：指令+游戏内可视化呢？」）**：`/dn config door` 与 `/dn config world` `/dn config loot` 并列。新增 5 个类：`C2SDoorConfigRequestPacket`（拉快照）/ `S2CDoorConfigPacket`（`DoorRow` + `CardRow`）/ `C2SDoorEditPacket`（6 种 action 合一）/ `client/door/ClientDoorConfigState`（`received` 显式标志 + `version` 计数）/ `client/modularui/DoorConfigScreen`（两个页签：门列表 + 卡列表）。注册项 72 → **75**，语言键 980 → **1009**，`FILES` 448 → **453**。
- **验证（配置页后复跑）**：`python build/check-javac.py` `FILES=453 EXIT=0`；`mc_gradle runGameTestServer` **405 全绿**（`run/logs/latest.log:225`，2026-11-08 10:56:17，用例数未变）；`python build/w13-lang-check.py` **1009/1009** PASS；`mc_gradle build --offline --no-daemon`（2m34s）成功（jar **3,794,015 B** / 1467 条目）。
- **验证（B2 本体）**：`python build/check-javac.py` `FILES=448 EXIT=0`；`mc_gradle runGameTestServer` **405 全绿**（`run/logs/latest.log:227`，2026-11-08 01:42:43，398 → 405 = 新增 `DoorTests` 7 例）；`python build/w13-lang-check.py` **980/980** PASS；`mc_gradle build --offline --no-daemon`（3m20s）成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,765,800 B / 1455 条目）。版本号仍 `0.6.0Beta`，协议仍 `dn6`，注册项仍 72（B2 未加网络包）。

## 19. DFS 改枪台兑换规则完成摘要（0.6.0Beta，2026-11-09）

- **来源**：用户 m09508「我的意思是，DFS 的改枪台她现在是降低1点可以提升2点，并且最多降低75%的，我需要把这些变成可以配置的，并且是热重载」+ m09514「不只是可配置兑换比，还有兑换上下限…可以设置为-1，即无限」。三问澄清：**只动 DeltaNexus**、入口 **json+指令+游戏内页+web**。决策见 `docs/DECISIONS.md` D-41。
- **新建 `src/main/java/com/deltanexus/system/compat/dfs/` 3 个类**：`DfsWorkbenchConfig`（配置层 + 三个纯算术方法 `balance` / `sacrificeLimit` / `improvementLimit`，零 Minecraft 依赖，可在专用服务端 GameTest 里直跑）、`DfsWorkbenchCompat`（Mixin 与配置的桥，反射读 `relative`/`inverse`/`step`）、`DfsWorkbenchCommand`（`/dn dfs workbench` 子树）。
- **新建 `src/main/java/com/deltanexus/system/mixin/dfs/` 2 个 Mixin**：`DfsWorkbenchDataMixin`（注入 `WorkbenchData.balance`）、`DfsWorkbenchStatMixin`（注入 `WorkbenchStat.sacrificeLimit` / `improvementLimit`）。**全部 `@Pseudo @Mixin(targets = "com.rzy...", remap = false)` + `@Inject(at = @At("HEAD"), cancellable = true, require = 0)`**。
- **新建网络三包 + 客户端两件**：`C2SDfsWorkbenchConfigRequestPacket` / `S2CDfsWorkbenchConfigPacket` / `C2SSetDfsWorkbenchConfigPacket`；`client/dfs/ClientDfsWorkbenchState` + `client/modularui/DfsWorkbenchConfigScreen`（360×200，总开关立即提交、三数值草稿 + 保存 + 恢复原版）。
- **接线**：`ConfigPaths.Module.DFS("dfs")` + `KNOWN_FILES` 一条；`DnReloadService.reloadAll` 加 `DfsWorkbenchConfig.reload()`；`DeltaNexus` 构造器加 `writeDefaultIfMissing()` + `reload()` + `DfsWorkbenchTests.register()`；`CommandDN` 加 `/dn dfs` 子树 + help 键；`ClientConfigCommand` 加 `dfs` 子节点 + `tickDfs()`；`ModularUIBridge` / `ModularUIRuntime` 各加 `openDfsWorkbenchConfig()`；`WebEditorServer` 四处分支 + `configValidateDfsWorkbench`；`index.html` 八处（nav / section / `DN_TIPS` / `DN_HELP` / `TABS` / `CFG_META` / `cfgOnTab` / `cfgRefresh`）+ `cfgSchemaDfsWorkbench` / `dfsDefaultDoc` / `dfsLoad` / `dfsWithDefaults`。
- **三个必须记住的坑**：① **`@Pseudo` + 字符串 `targets` + `require = 0` 是软依赖 Mixin 的唯一写法**，类字面量形式在目标类缺失时直接 `NoClassDefFoundError`；② **字符串 `targets` 下无法 `@Shadow` 字段**，`relative`/`inverse`/`step` 只能反射读；③ **`ConfigPaths.Module` 加枚举必须同步 `ConfigPathTests` 的硬断言**（13 → 14），否则 `configpathtests.moduledirectorymapping` 直接红。
- **五个物理硬上限不受配置影响**（`PIERCING` / `MULTISHOT` / `KNOCKBACK` / `GUN_ARMOR` / `GUN_RPM`），配置只调比例不调物理上限——放开等于让改枪台变成作弊器。
- **验证**：`python build/check-javac.py` `FILES=464 EXIT=0`；`mc_gradle runGameTestServer` **417 全绿**（`run/logs/latest.log:220`，2026-11-09 02:26:09，基线 405 → 417 = 新增 `DfsWorkbenchTests` 12 例，结构模板 `dfsworkbenchtests.empty.snbt` 两处）；`python build/w13-lang-check.py` **1036/1036** PASS；`mc_gradle build --offline --no-daemon`（1m 1s）成功，jar **3,830,686 B / 1484 条目**。版本号仍 `0.6.0Beta`，协议仍 `dn6`，注册项 75 → **78**。

## 20. B3 完成摘要：战局内禁用权限九类（0.6.0Beta，2026-11-10）

- **来源**：用户 m10087「总体验收通过，开始B3」；需求源 `docs/0.6.0REBUILD-PLAN.md` §5 决策 6/7/15/22 + §8 的 B3 行；决策 `docs/DECISIONS.md` D-42。
- **新建 `src/main/java/com/deltanexus/system/match/core/MatchPermissions.java`**（零 Minecraft 依赖，纯逻辑，可在专用服务端 GameTest 直跑）：九类下标常量 + `KEYS`（与 `PermissionManager.TYPE_KEYS` 同序同键）+ `FACTORY_ALLOWED = {false,false,true,true,false,true,true,true,false}`；`Global`（九位全量，缺键回落出厂）/ `Override`（`Boolean[]` 三态，`null` = 跟随全局）/ `allows(global, override, index)` 三级回落；`globalToJson` 九键全写、`overrideToJson` **只写已覆盖位**。
- **`MatchGlobalConfig` 加第 5 组**：字段 `permissions` + `permissions()` 访问器 + `toJson()` 末尾 `json.add(MatchPermissions.JSON_KEY, ...)`；**6 处 `new MatchGlobalConfig(...)` 全部补参**（`defaults()` / `writeDefaultIfMissing(Path)` / `load` 的 null 与 catch 分支 / `fromJson` 的 null 分支与末尾）。
- **`RaidDefinition` 加战局覆盖**：字段 `permissions`（null 落 `Override.EMPTY`）+ `permissions()` + `permitsInMatch(int)`（战局覆盖 → 全局 → 出厂）；`toJson()` **只在非空时写 `match_permissions`**（写空对象会把战局钉死在当前全局值）。
- **`DnGate` 加第三层**：`Feature` 每项带 `matchIndex()`；`check(...)` 在功能总开关与玩家权限之后追加 `inMatchAllowed(...)`，失败固定发 `msg.dn.perm.match_denied`；**`allowsSilent` 故意不加**（`ManufacturingService` 静默路径复用）。`inMatchAllowed` **每次现查不缓存**（§5 决策 7「管理员中途改动立即生效」）。
- **`DoorKeyPackService.editable` 改走新链路**：先查 `PermissionManager.getOverride(name, TYPE_KEY_PACK_EDIT)`（非 null 直接按它 = 管理员单人救场口），null 才落 `DnGate.inMatchAllowed(KEY_PACK_EDIT)`。
- **新建 `src/main/java/com/deltanexus/system/server/MatchPermissionCommand.java`**：`globalNode()` 挂 `/dn perm match`（`list` / `set <type> <allow|deny>` / `reset`）、`raidNode()` 挂 `/dn raid perm <id>`（`inherit` = 删这一位）；写盘 `JsonConfigWriter.writeJsonNow` + `MatchGlobalConfig.reload()` / `MatchRegistry.reload()`。
- **修掉 B2 遗留真 bug**：`CommandDN.PERM_LABELS` 只有 8 项而 `permPairLine` / `permDefaultLine` 按 `TYPE_COUNT`(=9) 循环 → 第 9 位 `ArrayIndexOutOfBoundsException`；现补「卡包编辑」，且 `MatchPermissionCommand` 不再维护本地数组，改 `Component.translatable("msg.dn.permission.type." + key)`。
- **Web「战局·全局」页**：后端 `match_global` 四处分支（`configModuleDir` / `configModuleLabel` / `configEnsureModule` / `configReloadModule`）+ `configValidateMatchGlobal`；前端 nav / section / `DN_TIPS` / `DN_HELP` / `TABS` / `CFG_META` / `cfgOnTab` / `cfgRefresh` / `cfgReopen` / `cfgSchemaFor` 十处 + `MATCH_PERM_TYPES` / `MATCH_PERM_FACTORY` / `matchGlobalDefaultDoc` / `cfgSchemaMatchGlobal` / `matchGlobalLoad` / `matchGlobalWithDefaults`。**`CFG_META` 的 `prefix` 必须是 `MatchGlobal`**（`cfgEl` 靠它拼 `cfgMatchGlobalForm` / `cfgMatchGlobalMsg`）。
- **顺带修的门禁两处验收缺陷**（同批）：`DoorCommand` 的 `CARD_ID_SUGGESTIONS` / `CARD_KIND_SUGGESTIONS` 挂到 `card set` / `card remove` / `card give`；`msg.dn.help.door` 重写（去掉行首多余的空行、配色统一 `§e/§a`、补全说明）。
- **B3 没有游戏内配置页**：§8 只要求 JSON + 指令 + Web；游戏内页要新增一对网络包 + 一个 `CustomModularScreen`，等 B6 骨架批次统一做。
- **验证**：`python build/check-javac.py` `FILES=467 EXIT=0`；`mc_gradle runGameTestServer --offline --console=plain` **`All 424 required tests passed :)`**（`run/logs/latest.log:221`，2026-11-10 03:35:42，417 → 424 = 新增 `MatchPermissionTests` 7 例；批次求和 100+100+100+100+24 = 424）；`python build/w13-lang-check.py` **1060/1060** PASS；`mc_gradle build --offline --no-daemon` `BUILD SUCCESSFUL in 2m 6s`，jar **3,858,720 B / 1490 条目**。版本号仍 `0.6.0Beta`，协议仍 `dn6`，注册项仍 **80**（B3 未加网络包）。
- **未做**：游戏内配置页（留 B6）；界面目视手测（无头环境）；DFS 两个验收缺陷（关总开关后需换配件才显真实数据、界面文字不跟配置走）仍未修。
