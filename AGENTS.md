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
| `HANDOVER.md` | 项目架构、模块、配置、指令、测试基线总览 |
| `README.md` | 面向使用者的功能/指令/配置说明 |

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
- GameTest 日志成功标志：`All N required tests passed :)`。**当前基线 384 用例**（`build/w17-gametest3.log`，2026-10-24）。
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

## 4. 配置文件位置（运行时 `run/config/deltanexus/`，测试在 `build/` 对应目录）

| 文件 | 读取类 |
| --- | --- |
| `permissions.json` / `global.json`（刷兵保护）/ `logging.json`（刷兵日志）/ `trade.json` / `trade-stock.json` | `server/PermissionManager`、`spawner/GlobalConfig`、`spawner/LogConfig`、`trade/TradeConfig` |
| `world_rules.json`、`match/raids/*.json`、`match/global.json`、`match/bomb/*.json`、`extract/points.json`、`loot/tables.json`、`ballistic/bullets.json`、`core/hud.json`、`web-editor.yml` | 见下方各模块 `*Config`（W14 起 `web-editor.yml` 新建默认 `enabled:false` + `127.0.0.1`） |
| `world_rules.json`（16 个功能开关，按 `WorldFeature.system()` 分 通用/搜打撤/爆破 三组） | `match/worldrule/WorldRuleConfig` |
| `loot/tables.json`（v3，PhatLoots 语义；**只有绑定容器会用它**） | `loot/LootConfig` |
| `ballistic/bullets.json`（tiers：同等级可多条、按 `items` 区分弹种；matrix/tooltip/reload 配置） | `bullet/BulletConfig`（旧 `ballistic/BallisticConfig` 只做兼容壳与旧文件清理） |
| `extract/points.json` | `extract/ExtractConfig` |
| `match/raids/*.json`（含 `spawner_enabled/spawner_world/spawner_start_seconds/spawner_interval_seconds/spawner_groups/spawner_max_alive`）、`match/bomb/*.json` | `match/core/MatchRegistry`、`match/bomb/BombCatalog` |
| `match/global.json`（`world.dynamic_dimensions/dynamic_dimension_prefix/release_on_match_end` = InfiniVerse 动态维度） | `match/core/MatchGlobalConfig` |
| `saves/<world>/deltanexus/spawners.json` + `pointgroups.json`（刷兵数据层，供 raid 刷兵/炸弹安放点/标记棒使用） | `spawner/SpawnerWorldStore` |
| 战利品方块绑定 | 世界存档 `SavedData`（`deltanexus_loot_links`，不写 config） |

**旧文件自动清理**：加载 `ballistic/` 配置时一次性删除废弃的 `ammo_tiers.json` / `armor_tiers.json` / `rules.json`（`BallisticConfig#cleanupLegacyFilesOnce`，仅限标准目录下的普通文件，删后回读校验）；`container/puzzle_containers.json` 里 `deltanexus:computer|safe` 旧条目加载时过滤。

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
- [ ] 全量 GameTest `All N required tests passed`（当前基线 384）。
- [ ] `build/libs/deltanexus-0.6.0Beta.jar` 重新产出，`jar tf` 抽查新资源（模型/lang/Web 页），版本号仍为 0.6.0Beta。
- [ ] zh/en lang 键数相等（脚本断言；W16 起 879/879），无界面裸键。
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
