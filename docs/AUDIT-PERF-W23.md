# W23 性能审计（0.6.0Beta）

> 来源：用户 m00521「帮我审计代码并修复，检查潜在性能漏洞」；m00528「不要向我询问，此次对话，存疑就先记录不管他」。
> 本文是**唯一**审计台账：已修复项、已判定为误报项、存疑未改项，三类分开记。
> 扫描基线：433 个 java 文件；脚本 `build/perf-scan.py` → `build/perf-scan.txt`（931 行，12 类模式）。

## 0. 结论摘要

- **唯一确证的内存泄漏**：`src/main/java/com/deltanexus/system/loot/LootSearchService.java` 的三张容器登记表（`CONTAINER_POSITIONS` / `CONTAINER_TABLES` / `POSITION_IDS`）无界增长。
- **每 tick 无谓分配**：`MatchManager.instances()` 每 tick 被 3 个调用点各调一次，每次都重新排序复制；`RaidDefinition.allowedExtractPoints(String)` 在 `ExtractService.tick` 的**玩家循环内**每次重建去重列表。
- 其余 `STATIC_MAP`（62 张静态表）逐条核对，**均有清理点**，不构成泄漏。
- 扫描器报出的 `NEW_IN_RENDER` / `BLOCKENTITY_LOOKUP_LOOP` / `LEVEL_GETBLOCKSTATE` / `SYNCHRONIZED` 四类**全部判定为误报或非热路径**（依据见 §3）。

## 1. 已修复

| # | 位置 | 问题 | 修法 |
| --- | --- | --- | --- |
| P-1 | `src/main/java/com/deltanexus/system/match/core/MatchManager.java:85-89` `instances()` | 每次调用 `new ArrayList` + `sort` + `List.copyOf`；被 `tickAll`(`:113`)、`MatchEvents.onServerTick`(`src/main/java/com/deltanexus/system/match/core/MatchEvents.java:236`)、`ExtractService.tick`(`src/main/java/com/deltanexus/system/extract/ExtractService.java:111`) 每 tick 各调一次 → 每 tick ≥3 次排序分配 | 排序快照缓存（`volatile SNAPSHOT` + `synchronized (INSTANCES)` 双重检查），`register`/`unregister`/`clear` 三处失效；新增诊断 `snapshotRebuilds()` |
| P-2 | `src/main/java/com/deltanexus/system/match/raid/RaidDefinition.java:580-602` `allowedExtractPoints(String)` | 队伍点非空时每次调用新建 `ArrayList` + `HashSet` 去重合并；调用点在 `ExtractService.tick`(`:128`) 的玩家循环内，且 `statesFor`(`:202`) 每帧 HUD 拉取 | 构造期预计算 `teamAllowedExtractPoints`（不可变 Map，同一 teamId 返回同一实例）；未配置/null/空白仍返回 `extractPoints` 字段本身 |
| P-3 | `src/main/java/com/deltanexus/system/loot/LootSearchService.java:87/97/106` | `CONTAINER_POSITIONS` / `CONTAINER_TABLES` / `POSITION_IDS` 只在 `/dn loot reset` 或冷却过期时清理，`clearPlayer`(`:1074`) 完全不动它们 → 玩家每开一个新容器永久多 3 条 | `tick` 里每 `PRUNE_INTERVAL_TICKS = 600L` 调 `pruneIdleContainers()`：收集仍有进度（`SEARCHED`/`PAUSED`/`LEFTOVERS`/`COOLDOWN_UNTIL`/`SESSIONS`）的容器 id，回收其余；`registered <= live + PRUNE_SLACK(256)` 时跳过遍历；`unregisterContainer` 补 `POSITION_IDS` 反向清理 |
| P-4 | `src/main/java/com/deltanexus/system/DeltaNexus.java:205-228` `onServerTick` | `ServerLifecycleHooks.getCurrentServer()` 取 4 次、`System.currentTimeMillis()` 取 3 次 | 提为两个局部变量复用，调用顺序与 null 语义不变 |

## 2. 存疑未改（按用户 m00528 要求只记录）

| # | 位置 | 观察 | 为何不动 |
| --- | --- | --- | --- |
| Q-1 | `src/main/java/com/deltanexus/system/loot/LootSearchService.java:450-471` `revealDue` | 每揭开一格调一次 `playRevealSound(player)`（`player.playNotifySound(SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5F, 1.0F)`），最多 54 声 | 属**手感设计**（PhatLoots 逐格反馈），不是性能缺陷；改动会改变用户已验收的体验 |
| Q-2 | `src/main/java/com/deltanexus/system/loot/LootSearchService.java:90` `SEARCHED` | 已搜格在容器被回收后仍保留（只有 reset / 冷却过期才清） | **不能动**：若随容器登记一起回收，会变成「开满 N 个箱子就能刷新战利品」的刷金漏洞。已搜格是**玩法状态**，不是缓存 |
| Q-3 | `src/main/java/com/deltanexus/system/grid/core/GridLockManager.java:53` `MONITORS` | 锁对象表，未见清理点；未验证是否随玩家登出增长 | 锁对象生命周期与并发语义绑定，无证据表明泄漏，擅自加清理可能引入竞态 |
| Q-4 | `src/main/java/com/deltanexus/system/loot/LootSearchService.java:416` `tick` | 每 tick `new ArrayList<>(SESSIONS.keySet())` 一次 | 会话数通常个位数，开销可忽略；改成 `forEach` 需处理 `pause`/`finish` 的并发移除，收益不抵风险 |
| Q-5 | `src/main/java/com/deltanexus/system/extract/ExtractService.java:99-178` `tick` | 每 tick 建 `Set<Key> seen` + `Set<UUID> phaseChanged`，末尾 `CELLS.keySet().retainAll(seen)` | 已按 `PROBE_INTERVAL = 10` 节流（`point.contains` / `requirementSatisfied` 只在 probe tick 或首帧算）；`seen` 是 `retainAll` 的正确性前提，不能省 |
| Q-6 | `src/main/java/com/deltanexus/system/loot/LootSearchService.java:581-586` `unregisterContainer` | 生产路径**无任何调用点**（只有 `src/main/java/com/deltanexus/system/test/LootServiceTests.java:540-541` 用） | 容器关闭时注销需要挂 `containerMenu` 生命周期，牵涉 B1 的 capability 语义；已用 P-3 的定期回收覆盖同一问题，不另开链路 |

## 3. 判定为误报 / 非热路径（附依据）

- **`NEW_IN_RENDER` (1)** 误报：`src/main/java/com/deltanexus/system/match/core/MatchHookRunner.java:111` `List<String> rendered = new ArrayList<>(templates.size())` 属**指令钩子执行**，不是渲染帧。
- **`BLOCKENTITY_LOOKUP_LOOP` (7)** 全在**单次事件路径**：`src/main/java/com/deltanexus/system/loot/LootBinding.java:56/221`、`src/main/java/com/deltanexus/system/match/raid/DeathBoxService.java:117/259/272`、两处测试。不在循环内。
- **`LEVEL_GETBLOCKSTATE` (20)** 全在事件/指令/测试路径：`ExtractLeverService.java:73`（方块事件）、`LootBinderItem.java:174`、`LootContainerEvents.java:121`、`DeathBoxService.java:223/235/265/275`、`LootCommand.java:260`、`SpawnerService.java:436/441`（生成时）、`ToolStickItem.java:853`。**无每 tick 调用**。
- **`SYNCHRONIZED` (81)** 集中在各 Config 类的懒加载（`BulletConfig.java:210/230/488`、`MagazineConfig.java:95/115/204/226/241/275`、`TradePriceIndex.java:48`、`TradeSellIndex.java:65`、`DnHudConfig.java:109`、`DfsCompat.java:97/250/284`、`InfiniverseBridge.java:167/381/547`、`ConfigPaths.java:276/318`、`GlobalLoreConfig.java:109`、`PuzzleContainerConfig.java:167/263/277/295`）→ 懒加载一次性。
- **`STREAM_IN_TICK` (19)** 多数在 `src/main/java/com/deltanexus/system/test/*`。
- **`FILE_IO 232` / `SYNC_SAVE 71`** 多为 Config save 路径（指令/事件触发），非每 tick。
- **`STATIC_MAP` 62 张逐条核对**，除 P-3 三张外均有清理点：`MatchEvents.java:51 LAST_PHASE`（`:298-300` 超 64 条 `removeIf`）、`BombShopService.java:48 BOUGHT`（回合 `clear`）、`RaidInventoryService.java:37 SNAPSHOTS`（`:287 clear`）、`DeathBoxService.java:65 RECORDS`（`:192 clear`）、`JsonConfigWriter.java:39 PENDING`（写任务完成即移除）、`ExtractLeverProgress.java:18 TRIGGERED`（`ExtractService.clearLeversForRaid`）、`RaidSpawnerDriver.java:58 SESSIONS`（战局结束清）、`TaczBulletSync.java:49 LAST_SIGNATURE`（有 clear）、`WorldRuleService.java:31 CACHE`（随配置失效）、`MENU_IDS`（`WeakHashMap` 弱键）等。
- **已核实不是问题的 tick 节流**：`TradeService.onServerTick`（`src/main/java/com/deltanexus/system/server/TradeService.java:930`）自带 `now - lastTick < 1000` 节流；`ManufacturingService.java:44` 注释明写「严禁使用 ServerTickEvent 轮询」、`:1058`「绝不注册 ServerTickEvent」。

## 4. 验证证据（2026-11-06）

**先红后绿的三条新用例**（均插在既有测试类末尾，未新建测试类 → 不需要 `DeltaNexus` 构造器注册、不需要新增 `.empty.snbt` 模板）：

| 用例 | 文件:行 | 锁住的契约 |
| --- | --- | --- |
| `match_instances_snapshot_cache` | `src/main/java/com/deltanexus/system/test/MatchCoreTests.java:1106` | `instances()` 稳态返回同一实例、重建计数只 +1、字典序不变、register/unregister 各自失效一次 |
| `extract_team_allowed_points_cached` | `src/main/java/com/deltanexus/system/test/ExtractServiceTests.java:572` | 同一 teamId（大小写不敏感）返回同一实例；未配置/null/空白返回 `extractPoints()` 字段本身；去重保序语义不变 |
| `loot_container_registry_pruned` | `src/main/java/com/deltanexus/system/test/LootServiceTests.java:564` | 闲置容器登记被回收，但有冷却/已搜格/暂停会话/剩货的容器绝不能被回收 |

**红状态确证**（写测试后、改生产代码前）：`python build/check-javac.py` → `FILES=433 EXIT=1`，10 个错误全部是「找不到符号」，且只指向三个尚未存在的方法：`LootServiceTests.java:578/579/590/592` → `containerRegistrySize()`、`:586` → `isRegisteredContainer(UUID)`、`MatchCoreTests.java:1113/1117/1119/1131/1134` → `snapshotRebuilds()`。用例 2 编译可过、运行必红（旧实现每次新建列表，实例相等断言必失败）。

**绿状态（本轮实测）**：

- 类型检查：`python build/check-javac.py` → `FILES=433 EXIT=0`（`build/check-javac.log`，17:19；只剩既有 deprecation / removal 与 `ModConfig` 的 unchecked 注记）。
- 全量 GameTest：`build/w23perf-gametest.log:1149` 与 `run/logs/latest.log:229` → `All 398 required tests passed :)`（17:52:27）。批次计数 `defaultBatch:1` 100 + `:2` 100 + `:3` 100 + `:4` 98 = **398**，与基线 395 + 新增 3 例吻合（GameTest 成功时日志不逐条打印用例名，故用批次求和核对，不靠名字搜索）。
- 打包：`build/w23perf-build.log:39` → `BUILD SUCCESSFUL in 2m 2s`（`--offline --no-daemon`，18:07）；`build/libs/deltanexus-0.6.0Beta.jar` = **3,709,634 B / 1433 条目**（较 W19–W22 验收的 3,706,197 B 增 3,437 B，与四处修复的代码增量相符）；jar 内 `assets/deltanexus/lang/zh_cn.json` 与 `en_us.json` 均 **951 键**（本轮未动语言文件）。
- 版本号仍 `0.6.0Beta`（`gradle.properties:34`），协议仍 `dn6`，网络包注册项仍 **72**（C2S 42 + S2C 30）——本轮四处修复未触碰网络层与配置格式。

**修复后行号锚点（供后续核对，均为改后文件）**：

- `src/main/java/com/deltanexus/system/match/core/MatchManager.java:29` `volatile SNAPSHOT`、`:32 SNAPSHOT_REBUILDS`、`:38 invalidateSnapshot()`、`:55`（register）/`:68`（unregister）/`:173`（clear）三处失效、`:108-125` 双重检查 `instances()`、`:128 snapshotRebuilds()`。
- `src/main/java/com/deltanexus/system/match/raid/RaidDefinition.java:160 teamAllowedExtractPoints`、`:201` 构造期赋值、`:610 buildTeamAllowed(...)`。
- `src/main/java/com/deltanexus/system/loot/LootSearchService.java:64 PRUNE_INTERVAL_TICKS = 600L`、`:67 PRUNE_SLACK = 256`、`:423-424` tick 内触发、`:1108 pruneIdleContainers()`、`:1132 collectContainerIds(...)`、`:1169 containerRegistrySize()`、`:1177 isRegisteredContainer(UUID)`、`:595` unregisterContainer 补 `POSITION_IDS` 反向清理。
- `src/main/java/com/deltanexus/system/DeltaNexus.java:210-225` `onServerTick` 局部变量复用。

**未做（不阻断本轮）**：无头环境无法做界面目视手测；`docs/DECISIONS.md` 已补 D-38 记录四处修复的取舍理由。
