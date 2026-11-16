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

## 0.6 当前主线：0.6.0 重建计划（B1–B7）

`docs/0.6.0REBUILD-PLAN.md` 是 0.6.0 剩余工作的唯一事实源。它把「原插件有哪些坑、我们现状到哪、还要改什么」逐条对到文件与行号上。

**批次纪律（用户 m00441 拍板）**：

| 批次 | 内容 | 状态 |
| --- | --- | --- |
| B1 | 战利品绑定从 SavedData 改为挂在方块实体上的 capability + 绑定容器 `open_mode`（direct/lock/decrypt） | ✅ 已完成（2026-10-31 实现 + 2026-11-01 验收缺陷修复，**2026-11-02 二次验收后接 W19**） |
| **W19** | 用户 m01413 七条反馈（不属于 B1–B6 划分）：Web 不自动启动 / 六类 W1–W18 遗留彻底删除 / 容器标题可配置 / 搜空冷却 / openmode 补齐 / 游戏内第二配置页 `/dn config loot` / Web 文案瘦身 | ✅ 已完成（2026-11-02，待用户验收） |
| B2 | 门禁子系统（坐标表登记的门 + 一次性/耐久/永久卡 + 钥匙包容器物品 + Web 门禁页） | ✅ 已完成（2026-11-08，待用户验收；**Web 门禁页未做，留 B6**；游戏内配置页 `/dn config door` 已按 m08439 补齐） |
| B3 | 战局内禁用权限 9 类（全局默认 + 战局覆盖 + 新权限位 `key_pack_edit`） | ✅ 已完成（2026-11-10，待用户验收；**未做游戏内配置页**，留 B6 骨架批次；Web「战局·全局」页已做） |
| B4 | 出生点三策略（顺序 / 随机 / 同队共用一处） | ✅ 已完成（2026-11-10，待用户验收；**未做游戏内配置页**，留 B6 骨架批次） |
| B5 | 撤离点激活组自带坐标 + 刷兵独立入口 | ✅ 已完成（2026-11-13，待用户验收；刷兵只恢复运行入口 list/info/run/dry-run/log，配置编辑仍走 Web + 标记棒） |
| B6 | 世界规则第 17 位（`manufacture`）+ 11 个没接线的位接线 + 配置 GUI 骨架三件套 + 工具棒按场景重组 + Web 门禁页 | ✅ 已完成（2026-11-16，待用户验收；`MANUFACTURE` 索引 16 + `DnGate` 四层判定 + LORE/GRID/RAID/BOMB/EXTRACT 五位接线 + `ToolGroup` 四组 + Web「门禁」页 + `B6WorldWiringTests` 7 例；顺带删「压暗的格子」提示、反转页签配色） |

| B7 | 游戏内通用配置编辑器（schema 驱动，18 页覆盖率 100%）+ 撤离点配置工具与 HUD 增强 + 指令树按使用场景改造 + ~~自有容器界面迁 ModularUI~~（**用户 m04866 取消**） | ✅ **已完成**（2026-11-16，待用户验收；配置编辑器提交 `dce6289`：`config/schema/` 8 类 + 4 个 Cfg 网络包 + `GenericConfigScreen` + `/dn config edit` + `B7ConfigSchemaTests` 6 例，覆盖率 463/463；撤离点工具+HUD 与指令树改造随 B8 完成；**界面迁移经用户 m04866「那算了不迁了」拍板取消**，决策 D-48） |
| B8 | 入口改造：主入口终端 GUI（默认键 P）+ 指令树收成 4 顶层（`/dn` / `/dn admin` / `/dn config` / `/dn help`）+ 引导教程（7 步）+ 撤离点 HUD 方向箭头与距离 | ✅ 已完成（2026-11-16，待用户验收；`TerminalScreen` 一屏 14 入口、`attachAdminMirror` 用 redirect 镜像 29 个子指令（不绕过权限，javap 核实）、`TutorialState` + `TutorialScreen`、`S2CExtractionStatesPacket` Entry 5 → 9 字段、`ExtractService.centerOf`、HUD 两个开关、`ExtractServiceTests` 4 例） |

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
- **入口划分**：玩家/管理指令直接挂 `/dn` 根：`/dn raid ...`（搜打撤，含 `/dn raid world`、`/dn raid extract`）、`/dn bomb ...`（爆破，含 `/dn bomb world`）、`/dn world`（全部世界规则分组视图）、`/dn spawner ...`（B5 恢复的**运行入口**：list/info/run/dry-run/log，配置编辑仍走 Web + 标记棒）。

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
- GameTest 日志成功标志：`All N required tests passed :)`。**当前基线 450 用例**（`run/logs/latest.log:284`，2026-11-16 14:25，B10 配置编辑器修复后；449 + 新增 `B7ConfigSchemaTests.emptyFileIdMeansServerPicks` 1 例）。历史：449（2026-11-16 13:36，B8 入口与引导后；445 + `ExtractServiceTests` 4 例）。历史：445（2026-11-16 12:29，B7 通用配置编辑器后；439 + `B7ConfigSchemaTests` 6 例）。历史：439（2026-11-16 10:46，B6 后；438 + `B6WorldWiringTests.toolSticksKeepIdsAndGetGroups` 1 例）。历史：432（`run/logs/latest.log:218`，2026-11-13 15:51，B5 后；428 + `ExtractLeverTests` 4 例）。历史：428（`run/logs/latest.log:210`，2026-11-10 15:37，B4 后；424 + `SpawnStrategyTests` 4 例）。历史：424（`run/logs/latest.log:221`，2026-11-10 03:35，B3 后；417 + `MatchPermissionTests` 7 例）。历史：417（`run/logs/latest.log:220`，2026-11-09 02:26，DFS 改枪台后；405 + `DfsWorkbenchTests` 12 例）。历史：405（`run/logs/latest.log:227`，2026-11-08 01:42，B2 门禁后；398 + 7 例门禁用例）。**成功日志不逐条打印用例名**——核对用例是否真跑过要用「批次求和」（`defaultBatch:1..N` 各条数量相加），用名字 grep 返回空不能证明没跑（W23 踩过）。**`runGameTestServer` 不能只加 `--offline`**：`minecraftCopy` 配置要 `net.minecraftforge:srgutils:0.4.11`，没缓存时报 `No cached version available for offline mode`，要联网跑（B6 踩过）。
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
| `world_rules.json`（**17** 个功能开关，按 `WorldFeature.system()` 分 通用/搜打撤/爆破 三组；第 17 位 `manufacture` 为 B6 新增） | `match/worldrule/WorldRuleConfig` |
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
- [ ] 全量 GameTest `All N required tests passed`（当前基线 450）。
- [ ] `build/libs/deltanexus-0.6.0Beta.jar` 重新产出，`jar tf` 抽查新资源（模型/lang/Web 页），版本号仍为 0.6.0Beta。
- [ ] zh/en lang 键数相等（脚本断言；W22 类时长指令后 951/951），无界面裸键。
- [ ] 文档计数（测试数、语言键数、功能 id 数）与实际一致。
- [ ] 没有残留字样、没有残留已删除功能的指令/按键说明（历史行除外；`/dn spawner`、computer/safe 应只剩历史说明）。
- [ ] Web 页面：无「配置文件/（未加载）」RAW 编辑、布局无溢出（≥1024 宽）、对比度达 WCAG AA；`node --check` 通过。
- [ ] 未提交/未授权的大范围重构不做；向用户汇报时逐条对应其反馈。

## 7–12. W13–W18 完成摘要（已归档，详见台账）

- 这六轮的完整摘要（来源用户原话、逐项改动、验证数字、未做项）已归档到对应台账，**本文件只留指针**，避免 AGENTS.md 超出工作区指令预算把最新批次挤出可见区。
- **W13**（刷兵并入战局 / 世界规则按系统分组 / InfiniVerse 动态维度 / 子弹按弹种×等级 / 战局名字面量 / 旧资源清理）：`docs/PLAN-W13.md`。
- **W14**（管理+玩家双视角审计 A 正确性 / B 体验两批）：`docs/PLAN-W14.md`，审计 `docs/REVIEW-0.6.0.md` / `docs/AUDIT-admin-web.md` / `docs/AUDIT-client-ux.md`。
- **W15**（HUD 重做 / 战局与爆破入口拆分 / 撤离点队伍规则 / Web 拆分与引导 / 价值区间修复）：`docs/PLAN-W15.md`。
- **W16**（接入 ModularUI 3.3.1 + 游戏内世界规则开关页；**必须用 `-dev.jar` 编译**；`ModularUIRuntime` 不含 `brachy.*`、`ModularUIBridge` 是唯一引用点；配置页数据流「先请求后开界面」）：`docs/PLAN-W16.md`。
- **W17**（`DnModularTheme` 用 Java 侧 `IThemeApi.registerTheme` 注册、父主题 `DEFAULT`；主题必须在 `FMLCommonSetupEvent` 里 `enqueueWork` 登记；每个 widget 要成对写 `:hover`；开关外观由界面显式 `background(...)`）：`docs/PLAN-W17.md`。
- **W18**（ModularUI 转必需前置 `mandatory=true`/`side=CLIENT`/`[3.3,)`；勾选框「填充≠边框」事故 → §3 第 15 条与 `docs/DECISIONS.md` D-32；`docs/CHANGELOG-0.6.0.md` 建立）：`docs/PLAN-W18.md`。

## 13–17. W19–W23 完成摘要（已归档，详见台账）

- 这五轮的完整摘要（来源用户原话、逐项改动、验证数字、未做项）已归档到 `docs/PLAN-W13.md`（W19 段）、`docs/STATUS.md` §3b–§3g / §3e、`docs/DECISIONS.md` D-34～D-38，**本文件只留指针与最易踩的坑**。
- **W19**（用户 m01413 七条反馈：Web 永不自动启动 / 六类 W1–W18 遗留彻底删除 / 容器标题可配置 / 搜空冷却 / openmode 补齐 / 第二配置页 `/dn config loot` / Web 文案瘦身）：`web-editor.yml` 的 `enabled` 字段整体删除，`/dn web on|off` 只管本次进程。**游戏内配置页必须「先请求后开界面」**（`CustomModularScreen.buildUI` 由父构造器调用一次、拿不到服务端数据），且**权限不足也必须回包（回空清单）**，否则界面永远打不开。
- **W20**（用户 m04977：容器打开没东西 / reset 没记录 / reset 要多两种形态）：根因是 `DnContainerScreen.render` 的 `!ClientLootSearchState.hasAny()` 门控——新开容器服务端只补发已揭示格，无历史即 0 包。**修法只判 `containerMode()`**。`POSITION_IDS` 改 `Map<PositionKey, UUID>`（维度 + 坐标），跨维度同坐标不再共用 UUID。
- **W21**（用户 m05640「搜刮要和插件的效果一样」）：改成 PhatLoots 式「开箱自动逐格揭开」，没有长按 / 进度条 / 客户端发包；单格时长按物品稀有度配在 `grid_classes.json` 的 `search_seconds`（**独立键，不塞进 `classes` 的 `[R,G,B,A]` 数组**）。删掉 4 个搜索包后注册项 76 → 72。
- **W22**（用户 m06308 + m06309）：随机铺格（Fisher-Yates，**测试不能假定内容在第 0 格**）；搜过的容器可开（`LEFTOVERS` 键 `containerId|playerId`）；**不能跳过搜索**（`pause` 不推进时间轴，保存「已走毫秒」正是原插件的 bug）；每人独立进度（三张表的键都带 `playerId`，改键格式要同步三处）；类时长优先级可调。**`containerIdOf` 必须坐标优先**——把 `player.containerMenu` 当键会把背包菜单永久绑到第一个容器，一个箱子进冷却连累别的箱子。
- **W23**（用户 m00521 性能审计，本会话禁用 `ask_user_question`，存疑只进台账）：唯一确证泄漏是 `LootSearchService` 三张容器登记表无界增长（`SEARCHED` **绝不随登记回收**，否则是刷金漏洞）。`MatchManager.instances()` 改双检锁缓存、`RaidDefinition` 构造期预计算 `teamAllowedExtractPoints`。**先写会失败的测试再改代码**，红状态靠 `check-javac` 报「找不到符号且只指向尚不存在的新方法」来造。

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

## 21. B4 完成摘要：出生点三策略（0.6.0Beta，2026-11-10）

- **来源**：用户 m11168「这部分内容有点少，你先git一下，然后呢，开B4吧，我到时候再和B4一起验收」；需求 `docs/0.6.0REBUILD-PLAN.md` §5 第 13/24 条 + §8 B4 行；决策 `docs/DECISIONS.md` D-43。
- **新建 `src/main/java/com/deltanexus/system/match/raid/SpawnStrategy.java`**：`SEQUENTIAL("sequential")` / `RANDOM("random")` / `TEAM("team")`，`DEFAULT = RANDOM`；`byId(String)` 容忍空白大小写 + 别名（`order`/`in_order`、`weighted`/`rand`、`group`/`team_group`/`shared`），未知/null 返回 null；`byIdOrDflt` 永不 null。
- **改 `SpawnAllocator.java`**：新主入口 `pick(spawns, playerIndex, seed, strategy, teamId)`；**旧三参 `pick` 保留并委托 `(RANDOM, null)`**（`RaidMatchTests` 4 处调用语义不变）；原加权随机逻辑整体搬进私有 `weightedRandom` 且逐字未改；新增 `sequential` / `teamShared` / `teamIndex`。`teamIndex` 对 `team-<n>` 取 `floorMod(n-1, size)`，其它用 `floorMod(hashCode, size)`，**队伍存在但无序号时不退化随机**（退化会让同队分散）。
- **改 `RaidDefinition.java`**：字段 + 构造器第 24 参 + `fromJson` 用 `SpawnStrategy.byIdOrDflt(strOr(json, "spawn_strategy", null))` + getter `spawnStrategy()` + `defaultJson`/`toJson` 恒写 `spawn_strategy`。
- **改 `RaidMatchInstance.java`**：`spawnFor` 传 `raid.spawnStrategy()` 与 `teamIdOf(player)`；队伍 id 每次现查（`assignTeams` 与 `spawnFor` 顺序不确定），未分队时退化随机、绝不返回 null。
- **改 `MatchCommand.java`**：`info` 加一行 `msg.dn.match.admin.raid.info.field.value`（新增 `spawnStrategyLabel`）；`applyEdit` 加 `case "spawn_strategy"`，用 `byId` 解析后写回 `strategy.id()`。
- **改 `WebEditorServer.java`**：`configValidateJson` 的 `match_raids` 分支在 `SpawnStrategy.byId(raw) == null` 时报错。
- **改 `web/index.html`**：`cfgSchemaRaid()` 里 `S.list('spawns', ...)` 之后加 `S.en('spawn_strategy', '出生点分配策略', ['random','sequential','team'], '…')`。
- **lang**：zh/en 1060 → **1064**（`msg.dn.match.spawn_strategy.random|sequential|team` + `msg.dn.match.admin.raid.info.field.value`；`msg.dn.help.raid` 补 `edit ... spawn_strategy` 一行）。
- **新建 `test/SpawnStrategyTests.java`**（4 例）+ 结构模板 `spawnstrategytests.empty.snbt` 两处 + `DeltaNexus` 构造器注册。
- **踩坑（必记）**：**GameTest 用例方法跑完必须显式 `helper.succeed()`**。只 `check(...)`/`helper.fail(...)` 而正常返回时框架不会上报，用例会挂到 `timeoutTicks` 报 `Didn't succeed or fail within 1200 ticks`——B4 首跑 4 例全红就是这个原因，与业务逻辑无关。
- **验证**：`python build/check-javac.py` → `FILES=469 EXIT=0`；`mc_gradle runGameTestServer --offline --console=plain` → `All 428 required tests passed :)`（`run/logs/latest.log:210`，2026-11-10 15:37:22，批次求和 100+100+100+100+28 = 428）；`python build/w13-lang-check.py` → 1064/1064 PASS；`mc_gradle build --offline --no-daemon` → jar **3,869,075 B / 1494 条目**（55s）。版本号仍 `0.6.0Beta`，协议仍 `dn6`，注册项仍 80（B4 未新增网络包）。
- **未做**：游戏内配置页（战局页整体在 Web，归 B6）；`/dn raid edit` 的 `field` 段 Tab 补全。

## 22. B5 完成摘要：撤离点自带拉闸坐标 + 刷兵独立运行入口（0.6.0Beta，2026-11-13）

- **来源**：用户 m10729「开B5B6」；需求 `docs/0.6.0REBUILD-PLAN.md` §5 第 5/9 条 + §8 B5 行；问答决策 m10826（刷兵「只恢复运行入口」、撤离点「指令逐点加 + Web 表单」）；决策 `docs/DECISIONS.md` D-44。
- **改 `extract/ExtractRequirement.java`**：新增 `public record LeverPoint(String name, double x, double y, double z, double radius, boolean enabled)`（`fromJson` 空名返回 null、`radius` 负数夹 0、`toJson` 写六键）；`Levers` 扩成四参 `(pointGroup, needAll, needCount, List<LeverPoint> points)`，新增 `hasOwnPoints()` / `enabledPointCount()` 与 `public static Levers fromJson(JsonObject)`，紧凑构造器丢 null/空名项并 `List.copyOf`。
- **改 `extract/ExtractLeverService.java`**：新增 `public record LeverTarget(key,x,y,z,radius)`；`ownTargets`（跳过停用/空名）/ `groupTargets(level, group)`（原 `groupPointNames`，改成直接产出坐标）/ `matchTarget(targets, pos)`（原 `matchPoint`，不再要 level）；`handle` 改成「自带坐标优先，没配才回落点位组」，**并删掉 `levers.pointGroup().isBlank()` 早退**——否则自带坐标配好也被跳过。四个成员改 `public` 供测试直接调用。
- **改 `server/ExtractCommand.java`**（460 → 780 行）：新增 `leverNode()` 子树（`list` / `add <name> [x y z]` / `remove` / `radius` / `enable` / `disable` / `clear`）+ `EXTRACT_IDS` / `LEVER_NAMES` 两个补全 provider + `mutateLevers` / `savePoint` / `leverArray` / `lookedAtBlock`（`LOOK_RANGE = 6.0D`）四个工具。**同名 `add` 覆盖并沿用旧 radius/enabled**，回执按 `overwritten` 选 `lever.add.replaced` / `lever.add.new`。
- **新建 `spawner/SpawnerCommand.java`**（约 180 行）：`help` / `list [pattern]` / `info <name>` / `run <name>` / `dry-run <name>` / `log [level]`，只调 `SpawnerManager.world` / `SpawnerService.run|preview` / `LogConfig.get`。**不含 `new/setup/set/nbt/point/group` 编辑子命令**（用户决策）。
- **改 `CommandDN.java`**：`/dn spawner` 挂在 `/dn dfs` 之后（OP2），`helpModule` 补 `case "spawner"`，`HELP_MODULES` 补建议项。
- **改 `extract/ExtractService.java`**：新增 `LANG_NEED_LEVERS_POINTS = "msg.dn.extract.need.levers.points"`，`requirementSummary` 在自带坐标时返回 `enabledPointCount|needAll|needCount`，老路径不变（客户端不解析该串，安全）。
- **lang**：zh/en 1064 → **1088**（`msg.dn.extract.admin.lever.*` 16 条 + `msg.dn.extract.need.levers.points` + `msg.dn.spawner.admin.*` 6 条 + `msg.dn.help.spawner`；`msg.dn.help.raid` 补 `extract lever` 一行）。
- **Web**：`cfgSchemaExtractPoint()` 的 `requirement.levers` 卡片把 `point_group` 标签改成「回落用」，并新增 `S.list('points', ...)` 子列表（name/x/y/z/radius/enabled）。
- **新建 `test/ExtractLeverTests.java`**（4 例：JSON 往返 / 目标过滤 / 半径与最近匹配 / 摘要键）+ 结构模板 `extractlevertests.empty.snbt` 两处 + `DeltaNexus` 构造器注册。**每个方法末尾都调 `helper.succeed()`**。
- **踩坑（必记）**：① `JsonArray` 在 Gson 2.10 **没有 `clear()`** → 倒序 `array.remove(i)`；② lambda 里引用被重新赋值的局部变量报「必须 final」→ 提成 `final boolean overwritten`；③ `Levers` 没有 `toJson()`（只有 `ExtractRequirement.toJson()`）→ 从 `point.requirement().toJson()` 取 `levers` 子对象。
- **验证**：`python build/check-javac.py` → `FILES=471 EXIT=0`；`mc_gradle runGameTestServer --offline --console=plain` → `All 432 required tests passed :)`（`run/logs/latest.log:218`，2026-11-13 15:51:17，批次求和 100+100+100+100+32 = 432）；`python build/w13-lang-check.py` → 1088/1088 PASS；`mc_gradle build --offline --no-daemon` → jar **3,892,365 B / 1499 条目**（1m 21s）。版本号仍 `0.6.0Beta`，协议仍 `dn6`，注册项仍 80（B5 未新增网络包）。
- **未做**：游戏内配置页（撤离点整体在 Web，归 B6）；`/dn spawner` 与 `/dn raid extract lever` 均无游戏内入口。

## 23. B6 完成摘要：世界规则第 17 位 + 十一处接线 + 工具棒分组 + Web 门禁页（0.6.0Beta，2026-11-16）

- **来源**：用户 m11649「提供，开B6，还有优化调不需要的文本：压暗的格子..；游戏内的UI标签页，当前的是金色的，非当前是灰色，反了，；然后给我出一份完整详细的0.6.0验收指南包括，验什么，怎么验，他的预期效果是什么」；需求 `docs/0.6.0REBUILD-PLAN.md` §5 决策 19/21/26 + 决策 6-5/6-6 + §8 B6 行；决策 `docs/DECISIONS.md` D-45。
- **`WorldFeature.MANUFACTURE`（第 17 位）**：加在 `CONTAINER` 之后（前 16 位是位图契约，`1L << 16 = 65536` 不溢出）；`toJson` 自动写 17 项，老配置缺键回落 `true`（无需迁移）。
- **`DnGate` 四层判定**：`Feature` 每项双参 `(matchIndex, worldFeature)` 共 7 项；`check` 顺序 = `canUseFeatures`（`msg.dn.feature.disabled`）→ `worldAllows`（`msg.dn.world.feature.disabled`）→ `canOpen`（`denyKey`）→ `inMatchAllowed`（`msg.dn.perm.match_denied`）。**`MANUFACTURE.matchIndex()` 借 `WORKBENCH`**（底层同一界面），`worldFeature()` 独立——这是 B6 的核心诉求。三个 `worldAllows` 重载（`Feature+ServerPlayer` / `WorldFeature+ServerPlayer` / `WorldFeature+Level`）对 null 一律放行。`allowsSilent` 也加了世界规则层，但**仍不含 `inMatchAllowed`**。
- **五个从未接线的位落地**：`LORE` → `LoreRuleService.buildFor(player, priceEnabled)`（`sendToAll` 改逐玩家按维度构建，不再共用快照）；`GRID` → `GridRegistry.isGridContainer` 开头维度级早退（**背包也回原版**，用 `Level` 重载）；`RAID` → `C2SMatchJoinPacket` 权限之后插判定 + 新增 `S2CMatchJoinResultPacket.REASON_WORLD`；`BOMB` → 三个 C2S 包（plant/defuse/buy）在 `canUseFeatures` 后静默返回；`EXTRACT` → `ExtractService.interact` + `ExtractLeverService.handle` 各早退（**拉闸也要拦**，否则是半个后门）。
- **工具棒分四组**：新建 `tool/ToolGroup`（`raid`/`loot`/`bomb`/`world` + `DISPLAY_ORDER` + `langKey()` = `gui.dn.tool.group.<id>`）；`ToolStickItem.Mode` 九项改双参 `(id, group)`，**枚举顺序与 item id 一个没动**（存档契约）；`appendHoverText` 第一行加分组行（`DARK_AQUA`）；`ModCreativeTabs` 创造页按组排序。
- **Web「门禁」页**：`doors.json` 在 `saves/<世界>/deltanexus/` 而**不在 `config/deltanexus/`**，所以后端加 `worldDoorDir()`（`currentServer.getWorldPath(LevelResource.ROOT).resolve("deltanexus")`）+ `isKnownConfigModule` 区分两种错误文案；`configValidateDoor` 逐字段校验；前端 nav/section/`DN_TIPS`/`DN_HELP`/`TABS`/`CFG_META`（**prefix 必须 `Door`**）/`cfgOnTab`/`cfgReopen`/`cfgRefresh`/`cfgSchemaFor` 十处 + `doorDefaultDoc`/`cfgSchemaDoor`/`doorLoad`/`doorWithDefaults`。
- **两处 UI 优化**（同一条反馈）：① 删 `DnContainerScreen.drawSearchOverlay` 末尾的提示行与 lang 键 `gui.dn.loot.hint`；② 页签配色反转——`DnModularTheme.tabBackground(boolean active)` + 两处 `tabRow` 显式 `PageButton.background(active, ...)`，**不动主题**（`ToggleButton` 是回归断言点）。
- **`/dn config` 收尾**：`ClientConfigCommand` 的 javadoc 与 `list` 补四入口引导（`msg.dn.config.hint`）；`tick()` 说明三个 `pendingXxxDeadline` 各自独立。
- **踩坑（必记）**：① **`runGameTestServer` 不能只靠 `--offline`**（缺 `net.minecraftforge:srgutils:0.4.11`）；② **`WorldRuleService.enabled(String, WorldFeature)` 不存在**，按维度 id 查要用 `enabledByDimension(String, WorldFeature)`；③ **`build/patch_src.py` 的 `patch_many` 必须按文件累积应用**（第一版每条各读一次原文件，后一条覆盖前一条）；④ **`node` 不在 bash PATH**（用 `/c/Program Files/nodejs/node.exe`）；⑤ **AGENTS.md 65536 B 硬预算**——加摘要前先量字节，历史轮次摘要要尽早改指针行。
- **验证**：`python build/check-javac.py` → `FILES=473 EXIT=0`；`mc_gradle runGameTestServer --console=plain` → `All 439 required tests passed :)`（`run/logs/latest.log:198`，2026-11-16 10:46:55，批次求和 100+100+100+100+39 = 439）；`python build/lang-check.py` → 1095/1095 PASS；`mc_gradle build --offline --no-daemon` → jar **3,907,058 B / 1502 条目**（21s）。版本号仍 `0.6.0Beta`，协议仍 `dn6`，注册项仍 80（B6 未新增网络包）。
- **补漏（2026-11-16 11:01）**：第 17 位最初挂在 `ManufacturingService#openManufacture` 上，但**那个方法全仓没有调用者**（真实入口 `startTask` 只判 `canUseFeatures`）→ 「单独关制造」并未生效。已改在 `startTask` 拦 `DnGate.Feature.MANUFACTURE`（语义 = 不许生产、允许浏览）。**教训：接线不能只看「有没有加判定」，要 grep 那个方法在不在调用链上，零调用 = 死代码。**
- **未做**：战局 / 撤离点 / 弹甲的游戏内配置页仍在 Web（B6 只补了四入口引导）；界面目视手测（无头环境）；DFS 两个验收缺陷仍未修；`docs/0.6.0` 完整验收指南待写（用户 m11649 第 4 条）。

## 24. B7 完成摘要：游戏内通用配置编辑器（0.6.0Beta，2026-11-16）

- **来源**：用户 m02161「实现游戏内可视化UI配置，要求：覆盖95%以上的配置，同时，从实际使用的角度出发，去改造现有指令树，排版UI，也可以加比如说撤离点配置等相关的工具，甚至是添加撤离点显示HUD系统等等」+ m02169「还有迁移游戏原版UI到modularui」；两问澄清：界面迁移**只迁自有容器界面**（不接管原版背包/箱子/熔炉）、顺序 = **配置UI → 撤离点工具+HUD → 指令树 → 界面迁移**；决策 `docs/DECISIONS.md` D-46。
- **新建 `config/schema/` 6 个类**：`CfgFieldType`（8 种类型，未知回落 STRING 不崩页）/ `CfgField`（record + 工厂，路径约定「相对根的点路径，数组 `[n]`」）/ `CfgJsonPath`（按路径读写 + clamp，越界不扩容、`null` 删键）/ `CfgSchema`（页面定义 record + `fieldCount()`）/ `CfgSchemaJson`（schema ↔ JSON，**短键名省带宽**）/ `CfgSchemas`（**18 页全部字段定义**，600+ 行）/ `CfgSchemaDiff`（diff + 覆盖率）/ `CfgSchemaProvider`（服务端读写 + 往返校验 + 热重载桥）。
- **四个 Cfg 网络包**：`C2SCfgRequestPacket` / `S2CCfgSchemaPacket`（schema + values + fileIds + errors）/ `C2SCfgEditPacket`（`List<Edit>`，`value == null` = 删键）/ `C2SCfgArrayPacket`（`key` 空 → 数组增删，非空 → 字典键增删）。**权限不足也必须回包（回空快照）**，否则界面永远打不开。
- **客户端两件**：`client/config/ClientCfgState`（`received` + `version` + `matches(page,file)` 防快速切页时旧回执盖新页）+ `client/modularui/GenericConfigScreen`（约 620 行通用渲染器：BOOL → ToggleButton / INT·DOUBLE → 带 pattern 的 TextField / STRING → TextField / ENUM → 点击循环的 ButtonWidget / OBJECT → `§6` 分组标题 + 递归 / LIST → `#n` 行 + `§c✕` 删 + `§a+ 新增一项` / MAP → 键名 + 删 + `§a+ 新增键`）。
- **入口**：`/dn config edit <页> [文件]`（18 个页 id 的 Tab 补全；`list()` 打一行说明 + 18 个 id）。沿用「先请求后开界面」：发 `C2SCfgRequestPacket` → 2 秒内等 `ClientCfgState.matches` 命中再开界面。
- **两个真 bug（顺带修）**：① `trade` 页 module 写的是 `TRADE`（→ `config/deltanexus/trade/`），真实文件在**根下** `trade.json`（`TradeConfig.java:134`），改 `ROOT`；**`ConfigPaths.Module.TRADE` 枚举不动**。② `worldrules` 页按 `WorldSystem` 分组时，`BOTH.includes(owner)` 对任何功能都返回 true（`WorldSystem.java:59-65`）→ BOTH 位同时进三组、判据永不成立 → **一个开关都不显示**；改平铺 17 位。
- **覆盖率算法重写**：两侧都归一到键路径（schema 侧 `[0]`→`[]`、`<id>`→`*`、自由对象→`path.**`；实际侧数组写 `[]`、`_` 开头注释键不计入分母），**glob 按段递归匹配**。第一版拼正则有两个系统性错：`**` 吞不掉 `loot_list[]` 这种带方括号的段、空数组比 schema 短一截 → 实测（`build/b7-glob-sim3.py` 9 条用例）后改分段比较。
- **字段标签两级回退**：完整键 → `cfg.field.<字段名>`（**216 条**通用标签，`build/b7-lang-cfg-fields.py` 内含「schema 里每个字段名都必须在表里」的断言）→ 原始键名。**以后新字段只要名字见过一次就自动有中文名**。
- **离线覆盖率报告**（新增，可反复用）：`build/CfgCoverageReport.java` + `build/b7-coverage-report.py`（**必须用 Minecraft 自带的 gson 2.10**；跑前必须先 `mc_gradle compileJava`，否则 `build/classes/java/main` 是旧的）。当前 **18 页全 1.00，`TOTAL 463/463`**。
- **踩坑（必记）**：① **Minecraft 自带 gson 里 `JsonObject` / `JsonArray` 没有 `isEmpty()`** —— `check-javac.py` 的独立 gson 有，`mc_gradle` 真跑报「找不到符号」，一律 `size() == 0`。② **`CfgField.integer(...)` 范围参数是 `Integer`**（`:65`），`decimal(...)` 才是 `Double`（`:77`）。③ **深层嵌套 `List.of(...)` 手数括号必错** —— 本轮在 `extract()` / `loot()` / `trade()` 连翻三次，最终 `extract` 拆 7 个私有方法、`trade` 拆出 `pricePolicy`；改完先跑 `python build/paren.py '<起始行片段>'`。④ **`build/classes/java/main` 会落后于源码**。⑤ **覆盖率报告的路径解析必须与 `CfgSchemaProvider.resolve` 同语义**（`file` 以 `/` 结尾时是子目录前缀）。
- **验证**：`python build/check-javac.py` 到 `FILES=488 EXIT=0`；`mc_gradle runGameTestServer --console=plain` 到 `All 445 required tests passed :)`（`run/logs/latest.log:198`，2026-11-16 12:29:29，439 到 445 = `B7ConfigSchemaTests` 6 例）；`python build/b7-coverage-report.py` 到 18 页全 1.00；`python build/lang-check.py` 到 1350/1350 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,004,176 B / 1529 条目；协议仍 `dn6`，注册项 80 到 84。
- **未做**：界面目视手测（无头环境）；自由对象只读展示；多文件页靠点标题循环切文件（无下拉）；撤离点 HUD 增强 / 指令树改造 / 自有容器界面迁 ModularUI 都还在后面（用户 m02243 定的顺序）。


## 25. B8 完成摘要：入口改造 + 引导教程 + 撤离点 HUD 增强（0.6.0Beta，2026-11-16）

- **来源**：用户 m03783「我不是让你改指令树吗，dn下有多少个子指令了；都改成游戏内UI了，怎么人口还是要指令」（「人口」= 入口）+ m03784「还有添加引导教程，以及HUD辅助/增强系统等」。三问澄清：① 指令树力度 = **收成 4 顶层 + 旧路径保留但隐藏**；② 主入口键 = **P**；③ 教程形态 = **首次打开可视化配置编辑器时分步引导，可跳过 + 可重来 + 覆盖广**。决策 `docs/DECISIONS.md` D-47。
- **根因**：`/dn` 下已堆 30 个顶层、598 个节点、339 个可执行叶子，而 10 个 `KeyMapping` 里只有 3 个有默认键（`ROTATE_ITEM` R / `BULLET_RELOAD` R / `OPEN_MATCH_LOBBY` M）——**功能做齐了但入口不在玩家手边**。
- **新建三件**：`client/gui/TerminalScreen`（一屏三段 14 入口，`buttonAt` 与 `actionAt` 共用扁平下标，命中后**先 `onClose()` 再 `action.run()`**）、`client/config/TutorialState`（`seen` / `replayRequested` / `step` 三个静态字段，**不写盘**）、`client/gui/TutorialScreen`（7 步，**独立 Screen 而非编辑器浮层**——编辑器收到快照会重建整张表单，浮层容易错位；且没装 ModularUI 时也能讲清「你得装库」；`Esc` 等同跳过）。
- **改七处**：`KeyBindings`（`OPEN_TERMINAL` = P，`checkConflicts` 8 项）、`ClientEvents`（P 键分支）、`DnClientCommands`（`/dn` 裸指令开终端，靠 `CommandNode.addChild` 同名节点只覆盖 `command` 字段压过服务端 `executes(help)`）、`ClientConfigCommand`（7 个无 source 公开入口 + `tickEdit` 里的教程首播分支）、`server/CommandDN`（`attachAdminMirror` 用 `redirect` 镜像 29 个子指令）、`S2CExtractionStatesPacket`（Entry 5 → 9 字段 + `safe(double)` 拦 NaN）、`ExtractService`（`centerOf` 算中心点）、`ClientExtractState`（`horizontalDistanceTo` / `bearingFrom`）、`ExtractHudOverlay`（箭头 + 距离列）、`DnHudConfig` + `HudEditorScreen`（两个开关）。
- **`redirect` 不绕过权限（javap 已确证）**：`CommandDispatcher.parseNodes` 进入每个子节点前先调 `CommandNode.canUse(source)`，跳转后走目标节点自己的 requirement。
- **旧路径摘不掉**：`CommandNode.children` 是 private final `Map` 无 remove API，`LiteralCommandBuilder.build()` 硬编码 `new LiteralCommandNode(...)`，`getCompletionSuggestions` 遍历父节点所有 children——纯 Brigadier 层做不到「补全里不出现」。用户选的方案就是保留可敲、不进 help。
- **一条老测试因设计演进变红，改断言不改代码**：`MatchRegistryTests.w12CommandTreeRaidBombWithoutAdmin` 原本断言 `/dn admin` **不存在**（W12 拆系统时删的），B8 把它加回来了。改成「`admin` 必须存在 + `admin.raid` 的 redirect 目标 **`==`** `/dn raid` 节点对象（证明是 redirect 不是复制）」。
- **踩坑**：① `build/b8-lang-*.py` 里 `KEY_PAIRS` 每项是**三元素**元组，`[(k, v[idx]) for k, v in ...]` 报 `ValueError: too many values to unpack`，要 `[(item[0], item[idx]) for item in ...]`；② `check-javac.py` 的 stderr 中文在 GBK 控制台是乱码，看末行 ASCII 即可；③ `runGameTestServer` 仍不能只加 `--offline`。
- **验证**：`python build/check-javac.py` 到 `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` 到 `All 449 required tests passed :)`（`run/logs/latest.log:205`，2026-11-16 13:36:46，445 到 449 = `ExtractServiceTests` 4 例）；`python build/lang-check.py` 到 1396/1396 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,029,271 B / 1534 条目；协议仍 `dn6`，注册项仍 84。
- **未做**：界面目视手测（无头环境）；DFS 两个验收缺陷仍未修。**自有容器界面迁 ModularUI 不再是未做项**——用户 m04866「那算了不迁了」拍板取消（决策 D-48）。

