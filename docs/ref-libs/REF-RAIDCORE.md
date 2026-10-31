# WarZRaidCore 1.3.0 分析（参考库）

> 一句话定位：搜打撤（extraction shooter）玩法的**战局导演层**——不实现枪械/背包/掉落，只负责把玩家从大厅带进战局、跑完「入队 → 匹配 → 倒计时 → 出生 → 保护期 → 搜刮交火 → 封锁 → 撤离/死亡 → 清理复位」这条闭环。

## 0. 事实卡

| 项 | 值 |
| --- | --- |
| 原始 jar | `.lib/WarZRaidCore-1.3.0.jar` |
| 解包配置 | `.lib/_extract/WarZRaidCore-1.3.0/`（`config.yml` / `gui.yml` / `messages.yml` / `sounds.yml` / `arenas/default.yml` / `plugin.yml`） |
| 反编译源码 | `.lib/_extract/_src/raidcore/`（CFR 0.152），根包 `online.warz.warzraidcore` |
| 平台 / 版本 | Bukkit 系：Spigot/Paper/**Folia**；`plugin.yml` 声明 `api-version: 1.13`、`folia-supported: true`；代码以 Java 8 编译，兼容 1.12.2 启动 |
| 自研类数 / 总行数 | 54 个 `.java` / 约 11 960 行（含注释） |
| 依赖方式 | 全部 soft：PlaceholderAPI / WarZTeam / PhatLoots / WarZExtraction / WarZRandomTeleport / BackpackValueMatch / WarZKeyAccess / MythicMobs |
| 许可 | 未在 jar 内声明（作者 Crazy_Jky） |

## 1. 它解决什么问题（设计意图）

搜打撤玩法的难点不在"枪"，在**战局生命周期**：什么时候开一局、谁来、怎么分队、出生在哪、什么时候不能再进人、什么时候必须收场、收场后地图怎么还原。WarZRaidCore 把这一层抽出来做成**导演**，其余全部交给软依赖：

| 职责 | 交给谁 | 本插件做什么 |
| --- | --- | --- |
| 枪械/伤害/子弹 | 外部（未声明依赖） | 不碰 |
| 队伍 | `WarZTeam`，缺失时用自己的 `PartyManager` 兜底 | 只读队伍 id/队长/成员 |
| 撤离点判定 | `WarZExtraction`（第三方），或内置 `builtin-extraction` 长方体区域 | 调 `findBuiltinExtractionRegion` 或监听第三方撤离成功事件 |
| 背包价值 | `BackpackValueMatch`，否则扫物品 lore 里的 `价值:` 关键字 | `HookManager.getBackpackValue` |
| 战利品 | `PhatLoots`（表 + 预生成 roll） | 开局预生成、撤离领取、死亡丢弃 |
| 刷怪 | `MythicMobs`（按 id + level 生成） | 按阶段/距离触发，记 UUID 回收 |
| 钥匙/奖励 | `WarZKeyAccess` | 结算时给 key id |
| 随机传送 | `WarZRandomTeleport` | 出生点改写 |
| 占位符 | `PlaceholderAPI` | 注册 `%warzraid_*%` |

作者在 `config.yml` 顶部把设计意图写成一句话闭环（原文）：**入队 -> 匹配 -> 倒计时 -> 出生 -> 保护期 -> 搜刮交火 -> 封锁 -> 撤离/死亡 -> 清理复位**。这九个词就是整份源码的组织轴。

**关键设计取舍（源码确证）**：
- **一切状态在内存 + 每 tick 轮询**，没有事件驱动的状态推进；`RaidManager.tick()` 每 20 tick（1 秒）遍历所有 session（`manager/RaidManager.java:124-130`、`:819-824`）。
- **不做"真正的地图快照"**：`RaidRecoveryManager` 只存"结算事实"，不存方块/实体/掉落。`config.yml` 注释原文：「只持久化结算事实，不恢复地图现场、怪物或地面掉落」。
- **降级优先于报错**：8 个软依赖全部有 fallback（队伍 → 本地 Party，价值 → lore 扫描，撤离 → 内置区域，刷怪 → 直接不刷）。

## 2. 架构分层

### 2.1 包 → 职责

| 包 | 类 | 职责 |
| --- | --- | --- |
| `online.warz.warzraidcore` | `WarZRaidCore`(288) | `JavaPlugin` 入口；14 个 manager 的构造与装配顺序；`onEnable`/`onDisable`/`reloadPluginConfig`；把 `RaidService` 注册进 `ServicesManager`（`WarZRaidCore.java:118`） |
| `api` / `api.event` | `RaidService`(49)、`WarZRaidAPI`(23)、13 个 `Raid*Event` + 基类 `RaidEvent`(31) | 对外只读接口 + 静态门面；事件全部走 `Bukkit.getPluginManager().callEvent(...)` |
| `model` | `RaidArena`(684)、`RaidSession`(197)、`RaidParticipant`(119)、`MobSpawnPoint`(126)、`CuboidRegion`(99)、`LocationData`(99)、`RaidTeamEntry`(34)、`RaidHookContext`(36)、5 个枚举 | 纯数据；`RaidArena.fromConfig` 是唯一的配置→对象入口 |
| `manager` | `RaidManager`(2480)、`SetupManager`(816)、`RaidRecoveryManager`(785)、`StatsManager`(420)、`PartyManager`(426)、`RaidScoreboardManager`(404)、`MobSpawnManager`(221)、`PlayerRaidStats`(206)、`EffectManager`(96)、`CooldownManager`(95)、`DiagnosticsManager`(90) | 全部业务逻辑集中在这 11 个类 |
| `config` | `ConfigManager`(520)、`MessageManager`(99)、`SoundManager`(84) | 加载 `config.yml` + `arenas/*.yml` + `messages.yml` + `sounds.yml` |
| `gui` | `GuiManager`(452)、`RaidGuiHolder`(73) | 大厅 GUI（`InventoryHolder` 模式） |
| `hook` | `HookManager`(1005) | 8 个软依赖的**唯一**接触面 |
| `command` | `RaidCommand`(580) | `/raid`、`/wr`、`/warzraid` 的全部子命令 |
| `listener` | `PlayerListener`(136) | 死亡/重生/退服/进服/移动/友伤 6 个入口 |
| `papi` | `RaidPlaceholderExpansion`(122) | `%warzraid_*%` |
| `util` | `SchedulerUtil`(169)、`ItemUtil`(143)、`CommandUtil`(102)、`TextUtil`(54) | 平台适配与文本/命令工具 |

### 2.2 一条完整调用链（源码确证）

```
PlayerListener.onDeath(PlayerDeathEvent)                     listener/PlayerListener.java:52
  └─ RaidManager.handleDeath(entity, killer, "death")        manager/RaidManager.java:611
       ├─ markDead(session, participant, player, "death", killer)  :1550
       │    ├─ CooldownManager.apply(player, arena, "DEAD")        manager/CooldownManager.java:51
       │    ├─ recordKillIfValid(...)                              manager/RaidManager.java:1647
       │    │    ├─ StatsManager.recordKill(...)
       │    │    ├─ MessageManager.send(player, "kill", ph)
       │    │    ├─ executeRewardAction(rewards.onKill, ...)
       │    │    ├─ CommandUtil.execute(commands.onKill, ...)
       │    │    └─ callEvent(RaidPlayerKillEvent)
       │    ├─ recordDeath(...) → StatsManager.recordDeath(...)
       │    ├─ HookManager.discardPhatLoot(preparedLootSessionId)
       │    ├─ EffectManager.apply(arena, "on-death", player)
       │    ├─ CommandUtil.execute(commands.onDeath, ...)
       │    ├─ callEvent(RaidPlayerDeathEvent)
       │    └─ persistSession(...) → RaidRecoveryManager.saveSession
       └─ if (session.isFinishedForAllPlayers()) endSession(session, "finished")  :625
            ├─ 对每个 ALIVE/DISCONNECTED 调 markDead(...)
            ├─ rewardMvp(session)                                :1681
            ├─ callEvent(RaidEndEvent)
            ├─ changeState(session, ENDING)                      :1861
            └─ if (cleanupDelaySeconds <= 0) cleanupSession(...) :1505
                 ├─ changeState(session, CLEANUP)
                 ├─ RaidScoreboardManager.clear(session)
                 ├─ runResetActions(arena, session)               :1236
                 ├─ MobSpawnManager.clearSession(id)
                 ├─ cleanupInstanceWorld(session)                 :2036
                 └─ closePersistedSession(session)
```

**要点**：`RaidManager` 是**唯一的写状态者**；其余 manager 都是被它调用的"执行器"。`HookManager` 是软依赖的防火墙——只有它 `import` 第三方类，其余类只见到 `HookManager.TeamInfo` / `HookManager.HookStatus` 这类内部类型。

## 3. 数据结构（配置 + 内存模型）

### 3.1 `config.yml`（全局，318 行）

| 键 | 类型 | 默认 | 语义 / 单位 |
| --- | --- | --- | --- |
| `debug` | bool | `false` | 打开后刷怪/恢复等打 info 日志（`WarZRaidCore.isDebug()`） |
| `settings.default-arena` | string | `default` | `/raid join` 不带参数时的战局 id |
| `settings.auto-open-gui-on-join` | bool | `false` | 进服自动开大厅 GUI |
| `settings.disconnect-timeout-action` | enum | `FORFEIT` | `FORFEIT` / `DEATH` / `KEEP`，见 `getDisconnectTimeoutAction()`（`manager/RaidManager.java:1638`） |
| `settings.disconnect-grace-seconds` | int | `60` | 掉线保留秒数，到期按上面动作处理 |
| `settings.spectate-after-death` | bool | `false` | 死后转 `SPECTATING` 而不是 `DEAD` |
| `settings.lore-value-keyword` | string | `价值:` | 无 `BackpackValueMatch` 时扫 lore 的价值前缀 |
| `settings.scan-offhand-value` | bool | `true` | 副手也计入价值 |
| `settings.bossbar-enabled` | bool | `true` | BossBar HUD |
| `settings.actionbar-enabled` | bool | `true` | ActionBar HUD |
| `settings.bossbar-enabled-on-folia` | bool | `false` | Folia 上默认关 BossBar（Folia 无全局 BossBar） |
| `settings.scoreboard-enabled` | bool | `false` | 侧边栏计分板 |
| `settings.command-extract-requires-region` | bool | `true` | `/raid extract` 必须站在撤离区内 |
| `settings.recovery.enabled` / `.sqlite-file` / `.settlement-retention-days` | bool / string / int | `true` / `raid-recovery.db` / `30` | 崩服恢复总开关 / SQLite 文件名（相对插件目录） / 已完成结算行保留天数 |
| `settings.maintenance.enabled` / `.timezone` / `.restart-times` | bool / string / list | `false` / `Asia/Shanghai` / `["04:00"]` | 计划重启保护 / 时区 / 每日重启时刻 `HH:mm` |
| `settings.maintenance.safety-seconds` / `.force-interrupt-seconds` / `.post-restart-lock-seconds` | int / int / int | `120` / `60` / `300` | 距重启不足"整局时长 + 该值"禁止入队 / 距重启 ≤ 该值强断 / 重启后锁入队（秒） |
| `settings.party-fallback.enabled` / `.max-size` / `.invite-timeout-seconds` / `.force-when-warzteam-present` | bool / int / long / bool | `true` / `4` / `60` / `false` | 本地队伍兜底 / 上限（`Math.max(1,…)`，`manager/PartyManager.java:131`）/ 邀请有效期（`Math.max(10L,…)`，`:136`）/ 装了 `WarZTeam` 仍强制本地 |
| `settings.friendly-fire-protection.enabled` / `.apply-when-warzteam-present` | bool / bool | `false` / `false` | 友伤保护 / 是否作用于第三方队伍 |
| `settings.cooldowns.enabled` / `.after-extract-seconds` / `.after-death-seconds` / `.after-leave-seconds` | bool / long / long / long | `true` / `60` / `120` / `30` | 冷却总开关（战局内 `cooldowns.*` 可覆盖）与三档秒数 |
| `settings.rotation.enabled` / `.interval-minutes` | bool / int | `false` / `60` | 战局轮换总开关 / 槽位时长（分钟） |
| `stats.enabled` / `.storage` / `.yaml-file` / `.sqlite-file` | bool / enum / string / string | `true` / `YAML` / `stats.yml` / `warzraid-stats.db` | 战绩统计与两种存储 |
| `integrations.<Name>.enabled` | bool | `true` | 7 个软依赖各自的开关（`WarZTeam`/`PhatLoots`/`WarZExtraction`/`WarZRandomTeleport`/`BackpackValueMatch`/`WarZKeyAccess`/`MythicMobs`；PlaceholderAPI 走 `plugin.yml` 的 `softdepend` 而非 `integrations`） |

**格式约定（逐字）**：
- 坐标 `"世界名,x,y,z,yaw,pitch"`（`LocationData.parse`，`model/LocationData.java:36`）
- 撤离区 `"区域ID|世界名,x1,y1,z1,x2,y2,z2"`；旧格式 `"世界名,x1,y1,z1,x2,y2,z2"` 仍兼容（`CuboidRegion.parse`，`model/CuboidRegion.java:36`，`indexOf(124)` 找 `|`）
- 命令钩子 `[console] 指令` / `[player] 指令` / `[message] 文本`
- 药水效果 `效果名:持续秒数:等级:ambient:particles`（等级从 0 开始）

### 3.2 `arenas/default.yml`（单战局，536 行）→ `RaidArena` 逐字段

`RaidArena.fromConfig(id, section)` 在 `model/RaidArena.java:93-213`。下表 `键` 是 YAML 键，`字段` 是 Java 字段。

| 键 | 字段 | 类型 | 默认 | 语义 |
| --- | --- | --- | --- | --- |
| `enabled` | `enabled` | bool | `true` | 战局是否开放 |
| `display-name` | `displayName` | String | 回退 `id` | 显示名，支持 `&` 色码 |
| `world` | `worldName` | String | `world` | 静态世界名 |
| `match-mode` | `matchMode` | `MatchMode` | `MIXED` | `SOLO`/`TEAM`/`MIXED` |
| `spawn-strategy` | `spawnStrategy` | `SpawnStrategy` | `SPLIT` | 出生点分配策略 |
| `spawn-cluster-radius` | （运行时读，不存字段） | double | `2.0` | CLUSTER 螺旋半径，见 `manager/RaidManager.java:2002-2003` |
| `min-players` | `minPlayers` | int | `1`（`max(1,…)`） | 开局最少人 |
| `max-players` | `maxPlayers` | int | `8`（`max(minPlayers,8)`） | 单局最多人 |
| `min-team-size` | `minTeamSize` | int | `1` | 队伍最少人 |
| `max-team-size` | `maxTeamSize` | int | `4`（`max(minTeamSize,4)`） | 队伍最多人 |
| `require-ready` | `requireReady` | bool | `false` | 是否必须全员 ready 才开 |
| `wait-timeout-seconds` | `waitTimeoutSeconds` | int | `30`（`max(1,…)`） | 等人超时，到点即开 |
| `countdown-seconds` | `countdownSeconds` | int | `15`（`max(0,…)`） | 倒计时秒数，`0` 表示瞬开 |
| `grace-seconds` | `graceSeconds` | int | `10` | 保护期（PvP/伤害屏蔽）秒数 |
| `duration-seconds` | `durationSeconds` | int | `1200`（`max(30,…)`） | 正式局时长 |
| `lockdown-seconds` | `lockdownSeconds` | int | `180` | 封锁期时长（只出不进） |
| `cleanup-delay-seconds` | `cleanupDelaySeconds` | int | `10` | ENDING 到 CLEANUP 的延迟 |
| `instance.max-instances` | `maxInstances` | int | `1`（`max(1,…)`；兼容旧键 `max-instances`） | 同战局并发实例上限 |
| `instance.require-template-copy` | `requireTemplateForParallel` | bool | `true` | 无 `TEMPLATE_COPY` 时并发上限被压回 1，见 `manager/RaidManager.java:992-1004` |
| `min-value` | `minValue` | long | `0` | 准入最低背包价值 |
| `max-value-difference` | `maxValueDifference` | long | `0` | 同队最大价值差，`0` = 不校验 |
| `lobby` | `lobby` | `LocationData` | — | 大厅/回城点 |
| `spectator` | `spectator` | `LocationData` | — | 观战点 |
| `spawns` | `spawns` | `List<LocationData>` | — | 出生点列表 |
| `spawn-groups.<组id>` | `spawnGroups` | `List<List<LocationData>>` | — | FIXED_GROUP 用 |
| `builtin-extraction.enabled` / `.countdown-seconds` / `.auto-start` / `.cancel-on-leave` | `builtinExtractionEnabled` / `extractionCountdownSeconds` / `extractionAutoStart` / `extractionCancelOnLeave` | bool / int / bool / bool | `true` / `0`（`max(0,…)`；yml 里写 5）/ `true` / `true` | 启用内置撤离 / 站区内读条秒数（`0`=瞬时）/ 进区自动读条 / 离区取消 |
| `builtin-extraction.regions` | `extractionRegions` | `List<CuboidRegion>` | — | 撤离长方体；无 ID 时自动 `region_1..n` |
| `warz-extraction.enabled` / `.reset-world` | `warzExtractionEnabled` / `warzExtractionResetWorld` | bool / String | `true` / 回退 `worldName` | 联动第三方撤离插件 / 复位哪个世界 |
| `warz-random-teleport.enabled` / `.map` | `warzRandomTeleportEnabled` / `warzRandomTeleportMap` | bool / String | `false` / 回退 `worldName` | 出生改为随机传送 / 地图名 |
| `phatloots.reset-tables` / `.prepared-reward-table` | `phatLootResetTables` / `phatLootPreparedRewardTable` | `List<String>` / String | `[]` / `""` | 复位时清空的表 / 开局预生成的奖励表 |
| `phatloots.claim-prepared-on-extract` / `.discard-prepared-on-death` / `.discard-prepared-on-forfeit` / `.discard-prepared-on-interruption` | `claimPreparedOnExtract` / `discardPreparedOnDeath` / `discardPreparedOnForfeit` / `discardPreparedOnInterruption` | bool ×4 | `true` / `true` / 回退 death / 回退 death | 撤离领取 / 死亡丢弃 / 放弃丢弃 / 中断丢弃 |
| `reset.strategies` / `.template-world` / `.instance-world-prefix` / `.delete-instance-after-cleanup` | `resetStrategies` / `templateWorld` / `instanceWorldPrefix` / `deleteInstanceAfterCleanup` | `List<ResetStrategy>` / String / String / bool | `[STATIC, COMMAND]` / `""` / `raid_<id>_` / `true` | 复位策略组合 / 母本世界 / 实例名前缀 / 清理后删目录 |
| `matchmaking.value-bands.enabled` | `valueBandsEnabled` | bool | `false` | 按价值分段匹配 |
| `matchmaking.value-bands.ranges` | `valueBands` | `List<ValueBand>` | — | 格式 `"档位ID|最低-最高"` |
| `matchmaking.team-value-mode` | `teamValueMode` | String | `PER_PLAYER`（`trim().toUpperCase(Locale.ROOT)`） | `PER_PLAYER`/`TEAM_AVERAGE`/`TEAM_TOTAL` |
| `matchmaking.balance-team-sizes` | `balanceTeamSizes` | bool | `false` | 队伍人数平衡校验 |
| `matchmaking.max-team-size-difference` | `maxTeamSizeDifference` | int | `2`（`max(0,…)`） | 平衡容差 |
| `schedule.enabled` | `scheduleEnabled` | bool | `false` | 定时开放 |
| `schedule.days` | `scheduleDays` | `List<String>` | `[ALL]` | `ALL` 或 `MONDAY`… 或 `1`…`7` |
| `schedule.start` / `.end` | `scheduleStart`/`scheduleEnd` | String | `"00:00"`/`"23:59"` | 时间窗（支持跨零点） |
| `schedule.timezone` | `scheduleTimezone` | String | `Asia/Shanghai` | 时区 |
| `rotation.group` | `rotationGroup` | String | `""` | 轮换组 id |
| `rotation.weight` | `rotationWeight` | int | `1`（`max(1,…)`） | 组内权重 |
| `cooldowns.*` | （CooldownManager 直读） | long | 见 §3.1 | 战局级冷却覆盖 |
| `commands.<14 键>` | `commands`（`CommandSet`） | `List<String>` | 见 §3.4 | 命令钩子 |
| `rewards.<9 键>` | `rewards`（`RewardSet`） | `RewardAction` | 全空 | 奖励钩子 |
| `effects.<5 键>` + `clear-on-exit` | （EffectManager 直读） | `List<String>` | 全空 / `false` | 药水效果 |
| `mob-spawns.enabled` / `.check-interval-seconds` | `mobSpawnsEnabled` / `mobSpawnCheckIntervalSeconds` | bool / int | `true` / `1`（`max(1,…)`） | 刷怪总开关 / 扫描节流（`model/RaidArena.java:153-154`） |
| `mob-spawns.spawns.<点id>` | `mobSpawnPoints` | `List<MobSpawnPoint>` | 示例点 `example_camp` | 刷怪点集合，逐点字段见 §5.2（`model/RaidArena.java:155-162`） |

**枚举解析不抛异常**：`parseEnum(Class<T>, String, T)`（`model/RaidArena.java:217-227`）对非法值返回默认值。

### 3.3 内存模型

`RaidSession`（`model/RaidSession.java:16-30`）：

| 字段 | 类型 | 初值 | 语义 |
| --- | --- | --- | --- |
| `id` | String | `"raid-<arenaId>-<index>-<millis>"`（`manager/RaidManager.java:965`） | 会话 id |
| `arena` | RaidArena | — | 定义 |
| `instanceIndex` | int | `max(1, n)` | 实例序号，决定实例世界名后缀 |
| `participants` | `LinkedHashMap<UUID,RaidParticipant>` | — | 保持入队顺序（分配出生点靠这个顺序） |
| `state` | RaidState | `PREPARING` | 当前状态 |
| `createdAt` | long | now | 用于 `wait-timeout-seconds` 判定 |
| `stateChangedAt` | long | now | **每次 `setState` 重置**（`:58-61`），所有 `getTimeLeft` 基于它 |
| `raidStartedAt` | long | `0` | 开局时刻 |
| `endAt` | long | `0` | 预留字段（源码内未使用） |
| `graceEndCommandsExecuted` / `lockdownCommandsExecuted` | bool | `false` | 阶段钩子只跑一次的幂等位 |
| `activeWorldName` | String | `arena.getWorldName()` | 实际世界（可能是实例世界） |
| `valueBandId` | String | `null` | 价值档位；`"out_of_band"` 表示无档可归 |

`RaidParticipant`（`model/RaidParticipant.java:10-21`）：

| 字段 | 类型 | 初值 | 语义 |
| --- | --- | --- | --- |
| `uuid` / `name` / `teamId` | — | — | `teamId` 为 `null` 表示单人（SOLO 或被强制拆散） |
| `state` | ParticipantState | `QUEUED` | — |
| `value` | long | 入队时的背包价值 | 准入校验与统计用 |
| `disconnectedAt` | long | `0` | 掉线时刻，配合 `disconnect-grace-seconds` |
| `preparedLootSessionId` | String | `null` | PhatLoots 预生成奖励句柄 |
| `extractionRegionId` / `extractionSource` / `extractionStartedAt` | — | `null`/`null`/`0` | 撤离读条状态；`isExtracting()` = `extractionStartedAt > 0`（`:99-101`） |
| `statsStartRecorded` / `statsEndRecorded` | bool | `false` | 统计幂等位（防止中断/结束重复计一次） |

`MobSpawnPoint`（`model/MobSpawnPoint.java:18-30`）字段：`id`、`mobType`（`mob` 或旧键 `type`）、`level`（`max(0.0,…)`，默认 `1.0`）、`amount`（`max(1,…)`，默认 `1`）、`location`（LocationData）、`triggerRange`（`max(1.0,…)`，默认 `16.0`）、`spawnRadius`（`max(0.0,…)`，默认 `2.0`）、`respawn`（默认 `true`）、`respawnEvenIfAlive`（默认 `false`）、`respawnDelaySeconds`（`max(0,…)`，默认 `60`）、`activePhases`（`Set<RaidState>`，默认 `{GRACE, RUNNING, LOCKDOWN}`）、`message`。

### 3.4 阶段钩子的 14 个命令键 / 9 个奖励键（逐字）

命令（`RaidArena.CommandSet`）：`on-queue-join`、`on-queue-leave`、`on-start`、`on-grace-end`、`on-lockdown`、`on-extract`、`on-kill`、`on-death`、`on-disconnect-death`、`on-forfeit`、`on-interrupted`、`on-end`、`on-mvp`、`on-reset`。

奖励（`RaidArena.RewardSet`，每个含 `phatloots` / `keys` / `commands` 三键）：`on-start`、`on-grace-end`、`on-lockdown`、`on-extract`、`on-kill`、`on-death`、`on-end`、`on-mvp`、`on-reset`。

效果（`EffectManager`，格式 `效果名:持续秒数:等级:ambient:particles`）：`on-start`、`on-grace-end`、`on-lockdown`、`on-extract`、`on-death`，外加 `clear-on-exit`。

## 4. 主流程 / 状态机

### 4.1 `RaidState` 8 状态：进入 / 退出各自做了什么

所有转移都经 `changeState(session, newState)`（`manager/RaidManager.java:1861-1869`）：**幂等（相同状态直接 return）→ 写 `state` 与 `stateChangedAt` → `persistSession` → 抛 `RaidPhaseChangeEvent(arena, session, oldState, newState)`**。这是唯一的状态变更出口，也是外部监听状态变化的唯一钩子。

| 状态 | 进入时做什么 | 由谁触发 | 退出条件（全部在 `processSession`，`manager/RaidManager.java:826-897`） |
| --- | --- | --- | --- |
| `WAITING` | `createSession` 建会话并 `setState(WAITING)`（`:967`）；`evaluateQueue` 人不够也回到这里 | 新会话创建 / 人数跌破 `min-players` | `queuedCount >= minPlayers` 且（不需要 ready 或已全员 ready）→ 视情况进 `PREPARING` 或直接 `beginCountdown` |
| `PREPARING` | 仅当 `require-ready=true` 且未全员 ready 时停留；每次 tick 调 `evaluateQueue` + `updateHud` | `evaluateQueue`（`:899-919`） | 全员 ready 或 `wait-timeout-seconds` 到期或满员 → `beginCountdown` |
| `COUNTDOWN` | `beginCountdown`（`:1261`）：给队列内所有人在线者发 `raid-starting` 文案 + 播 `match-success` 音效；`countdownSeconds <= 0` 时**立刻** `startSession` | `evaluateQueue` / `/raid begin` / `startArena` | 人跌破 `min-players` → 回 `WAITING`；`getTimeLeft() <= 0` → `startSession` |
| `GRACE` | `startSession`（`:1274`）已完成传送/发奖/标题；本状态每秒 `playGraceCues`（`:1721-1733`，`getTimeLeft() > 5` 时每 5 秒一次、否则每秒，给 `ALIVE` 者发 `grace` **文案**，不播音效） | `startSession` 且 `graceSeconds > 0` | `isFinishedForAllPlayers()` → `endSession`；时间到 → `runGraceEnd`（只跑一次，`graceEndCommandsExecuted` 幂等）+ 转 `RUNNING` |
| `RUNNING` | 每秒 `processExtractionCountdowns`、`updateHud`、刷怪 | `GRACE` 结束 | 全员终态 → `endSession("finished")`；时间到 → `runLockdown` + 转 `LOCKDOWN` |
| `LOCKDOWN` | `runLockdown`（`:1357`）：发 `lockdown` 文案、播 `phase` 音效、`on-lockdown` 效果/奖励/命令，`lockdownCommandsExecuted` 幂等 | `RUNNING` 时间到 | 全员终态 → `endSession`；时间到 → `endSession("timeout")` |
| `ENDING` | `endSession`（`:1476`）：把仍 ALIVE/DISCONNECTED 的人 `markDead` 并传送回 lobby、给其余人发 `raid-end`、`on-end` 奖励/命令、`rewardMvp`、抛 `RaidEndEvent` | 全员终态 / 超时 / 管理员 `/raid stop` / `interruptSession` | `cleanupDelaySeconds <= 0` 立即 `cleanupSession`，否则 `getTimeLeft() <= 0` 时 `cleanupSession` |
| `CLEANUP` | `cleanupSession`（`:1505`）：清计分板 → `runResetActions` → `MobSpawnManager.clearSession` → `cleanupInstanceWorld` → 移除所有 `playerSessions` → 清 BossBar → 从 `sessions` 移除 → `closePersistedSession` | `ENDING` 到期 / 维护取消 / 手动 reset / 崩服恢复 | **终态**，会话对象被删除 |

补充：`isJoinable(session)` = 状态 ∈ `{WAITING, PREPARING, COUNTDOWN}`（`manager/RaidManager.java:2281-2284`）。也就是说**倒计时期间仍可入队**，只是 `requestBegin` 会回 `raid-starting`。

### 4.2 `ParticipantState` 9 状态：转移表

| 从 | 到 | 触发点（源码位置） | 副作用 |
| --- | --- | --- | --- |
| — | `QUEUED` | `joinQueue` 构造 `RaidParticipant`（`model/RaidParticipant.java:28`） | 发 `queue-join`、播 `queue-join` 音效、`on-queue-join` 命令、抛 `RaidQueueJoinEvent` |
| `QUEUED` ↔ `READY` | — | `setReady`（`manager/RaidManager.java:392-413`）/ `toggleReady`（`:451`） | 发 `ready`/`not-ready`、抛 `RaidReadyChangeEvent`、重算 `evaluateQueue` |
| `QUEUED`/`READY` | （移除） | `leaveQueue`（`:340-389`）：队长退队会带走整队 | 发 `queue-leave`、`CooldownManager.apply(..., "LEFT")`、`on-queue-leave`、抛 `RaidQueueLeaveEvent`；会话空则直接销毁 |
| `QUEUED`/`READY` | `ALIVE` | `startSession`（`:1282`） | 传送出生点、`prepareReward`、`on-start` 效果/奖励/命令、`raid-start` 文案、`start` 音效、标题 |
| `QUEUED`/`READY` | `DISCONNECTED` | `startSession` 时玩家已离线（`:1285-1288`） | 记 `disconnectedAt`，无传送 |
| `ALIVE` | `EXTRACTED` | `extract`（`:476`） | 写 `lastResult=EXTRACTED`、`commitExtraction`（失败则回滚到 `ALIVE` 并提示 `extract-save-failed`）、`recordExtract`、冷却 `EXTRACTED`、领预生成奖励、`on-extract` 奖励/命令/效果、`clearOnExit`、`player.saveData()`、抛 `RaidPlayerExtractEvent`、传送回 lobby、清计分板 |
| `ALIVE` | `DEAD` | `markDead`（`:1550-1588`），`spectate-after-death=false` | 清撤离读条、`lastResult=DEAD`、冷却 `DEAD`、`recordKillIfValid`+`recordDeath`、丢弃预生成奖励、`death` 文案、`death` 音效、`on-death` 效果/奖励/命令、抛 `RaidPlayerDeathEvent` |
| `ALIVE` | `SPECTATING` | `markDead`，`spectate-after-death=true` 且非 `disconnect` 且状态非 ENDING/CLEANUP（`:1552`） | 同上但不死；重生时传送观战点（`:693-696`） |
| `ALIVE` | `DISCONNECTED` | `handleQuit`（`:648-654`） | 记 `disconnectedAt`、`lastResult=DISCONNECTED`、抛 `RaidPlayerDisconnectEvent` |
| `DISCONNECTED` | `ALIVE` | `handleJoin`（`:670-676`） | 清 `disconnectedAt`、`lastResult=RUNNING`、发 `status` |
| `DISCONNECTED` | `FORFEITED` | `expireDisconnectedPlayers`（`:1599-1601`），`disconnect-timeout-action=FORFEIT` | 见下 |
| `DISCONNECTED` | `DEAD` | 同上，动作 = `DEATH` | 走 `markDead(..., "disconnect")`，命令用 `on-disconnect-death` |
| `DISCONNECTED` | 保持 | 动作 = `KEEP`（`:1592-1594` 直接 return） | 一直挂着，直到战局结束 |
| `ALIVE`/`DISCONNECTED` | `INTERRUPTED` | `markInterrupted`（`:1429-1458`），由 `interruptSession`（`:1401`，维护强断）调用 | 清撤离、移除 `playerSessions`、`lastResult=INTERRUPTED`、`recordTerminalResult`、按 `discardPreparedOnInterruption` 丢弃奖励、`queueRecovery`、`on-interrupted` 命令、`raid-interrupted` 文案、传送回 lobby、抛 `RaidPlayerInterruptedEvent`、`completeRecovery` |
| `ALIVE`/`DISCONNECTED` | `DEAD` | `endSession`（`:1482-1486`），战局自然结束 | `markDead(..., reason)` + 传送回 lobby |
| 任意终态 | — | `hasActiveParticipant`（`:1871-1878`）只看 `QUEUED/READY/ALIVE/DISCONNECTED/SPECTATING` | 终态（`EXTRACTED/DEAD/FORFEITED/INTERRUPTED`）不再参与 `isFinishedForAllPlayers` |

**`isFinishedForAllPlayers()`**（`model/RaidSession.java:156-163`）：只要还有 `ALIVE` 或 `DISCONNECTED` 就返回 `false`——注意 `SPECTATING` **不算**"未结束"，所以全员阵亡转观战会立即结束战局。

### 4.3 时间轴：从入队到复位的秒级线

配置默认值取自 `arenas/default.yml`（除注明外），单位秒。**唯一 tick 源**：`RaidManager.start()` 用 `SchedulerUtil.runTimer(plugin, tick, 20L, 20L)`（`:124-130`）——即 1 秒一次；`getTimeLeft` 靠 `stateChangedAt` 差值算，不靠计数器自增。

```
T+0      joinQueue：价值校验 → 找/建 session → 加入 → 抛 RaidQueueJoinEvent
        evaluateQueue：若已满员 / 已全员 ready / 已等满 wait-timeout-seconds(30) → beginCountdown
T+0      COUNTDOWN(15s)：每秒 playCountdownCues（`getTimeLeft() > 5` 时每 10 秒一次、≤5s 每秒一次，播 `countdown` 音效）
        queuedCount < min-players(1) → 退回 WAITING（整个倒计时重来）
T+15     startSession：prepareInstanceWorld → allocateSpawnLocations → 逐个 spawnPlayer
        → prepareReward(PhatLoots) → on-start 效果/奖励/命令 → RaidStartEvent
T+15     GRACE(10s)：playGraceCues（>5s 每 5 秒发 `grace` 文案，≤5s 每秒）
        每秒 expireDisconnectedPlayers + processExtractionCountdowns + updateHud
T+25     runGraceEnd（幂等）：grace-end 文案 + phase 音效 + on-grace-end 钩子 → RUNNING
T+25     RUNNING(1200s)：每秒刷怪检查（check-interval-seconds 1）、撤离读条、HUD
        期间 builtin-extraction：站进区域 → 读条 countdown-seconds(5) → extract
T+1225   runLockdown（幂等）：lockdown 文案 + phase 音效 + on-lockdown 钩子 → LOCKDOWN
T+1225   LOCKDOWN(180s)：只出不进（isJoinable 早已为 false）
T+1405   endSession("timeout")：ALIVE/DISCONNECTED 一律 markDead → 回 lobby → RaidEndEvent
        → ENDING
T+1415   cleanupSession（cleanup-delay-seconds 10）：复位 + 抛 RaidResetEvent → CLEANUP → 会话删除
```

**总时长（默认配置）**：`30(等人) + 15 + 10 + 1200 + 180 + 10 = 1445 秒 ≈ 24 分 05 秒`（等满 30 秒的最坏情况）。若 `wait-timeout-seconds` 未等满就满员开局，最短 `15+10+1200+180+10 = 1415 秒 ≈ 23 分 35 秒`。

**提前结束的捷径**：任何时刻 `isFinishedForAllPlayers()` 为真（全员撤离或阵亡/观战）→ 立刻 `endSession("finished")`，跳过剩余时间。

**维护窗口的影响**（见 §8）：距重启 `< 整局时长 + safety-seconds(120)` 时**拒绝入队**；距重启 `≤ force-interrupt-seconds(60)` 时**强制中断**；重启后 `post-restart-lock-seconds(300)` 内继续拒绝入队。

## 5. 关键算法

### 5.1 出生点分配：`SpawnStrategy` 三算法

入口 `allocateSpawnLocations(session)`（`manager/RaidManager.java:1962-1991`）：`spawns` 为空直接返回空 map；`SPLIT` 时按**入队顺序** `spawns.get(n++ % size)` 轮转；其余两种先按 `teamId`（单人用 `uuid.toString()`）分组，再用「组序号 + 组内序号」查 `resolveGroupedSpawn`（`:1993-2009`）。

| 策略 | 算法（源码确证） |
| --- | --- |
| `SPLIT` | 完全无视队伍，`index % spawns.size()` 轮转，队内成员被撒到不同点 |
| `FIXED_GROUP` | `spawnGroups.get(组序号 % 组数).get(组内序号 % 组大小)`——组与组按入队顺序轮转，组内成员按加入顺序占位；`spawn-groups` 为空时**静默回退 CLUSTER** |
| `CLUSTER` | 以 `spawns.get(组序号 % size)` 为圆心，`angle = 0.7853981633974483 * 组内序号`（**45° 步进**），`offset(cos(angle)*r, 0, sin(angle)*r)`；`r = spawn-cluster-radius`（默认 `2.0`，运行时从 `ConfigurationSection` 读，非 `RaidArena` 字段） |

注意 CLUSTER 的 `cos/sin` 只有 8 个方向，**组内第 9 人起会与第 1 人重合**（推测：作者默认队伍规模 ≤ `max-team-size: 4`，未考虑重叠）。

### 5.2 刷怪点调度：`MobSpawnManager` 的 60° 扇形与三重门禁

**`MobSpawnPoint` 12 字段**（`model/MobSpawnPoint.java:18-30` 声明、`:43-70` 解析，默认值逐字）：

| 键 | 字段 | 类型 | 默认 | 语义 |
| --- | --- | --- | --- | --- |
| 节点名 | `id` | String | — | 点 id，空则整条丢弃 |
| `mob`（兼容旧键 `type`） | `mobType` | String | `""` | MythicMobs 怪物 id；空则整条丢弃 |
| `level` | `level` | double | `1.0`（`max(0,…)`） | 传给 MythicMobs 的等级 |
| `amount` | `amount` | int | `1`（`max(1,…)`） | 每次触发生成几只 |
| `location` | `location` | `LocationData` | — | 解析失败整条丢弃 |
| `trigger-range` | `triggerRange` | double | `16.0`（`max(1.0,…)`） | 触发半径（**只算水平距离**） |
| `spawn-radius` | `spawnRadius` | double | `2.0`（`max(0,…)`） | 多只怪 60° 扇形散开半径 |
| `respawn` | `respawn` | bool | **`true`** | 是否可重复触发 |
| `respawn-even-if-alive` | `respawnEvenIfAlive` | bool | `false` | 上批还活着时是否照刷 |
| `respawn-delay-seconds` | `respawnDelaySeconds` | int | `60`（`max(0,…)`） | 两次触发最小间隔 |
| `active-phases` | `activePhases` | `Set<RaidState>` | `[GRACE, RUNNING, LOCKDOWN]` | 允许触发的战局阶段；写了就以写的为准，非法值逐个忽略，**全非法则回退默认三态** |
| `message` | `message` | String | `""` | 触发提示，支持 `%mob% %amount% %level% %point%` |

`processSession`（`manager/MobSpawnManager.java:39-72`）三重前置门禁，任一不满足直接 return：`arena.isMobSpawnsEnabled()` && `!mobSpawnPoints.isEmpty()` && `HookManager.isHooked("MythicMobs")`。之后：

1. **节流**：`now - lastCheckAt < checkIntervalSeconds * 1000` 则跳过（`mob-spawns.check-interval-seconds`，默认 `1` 秒）。
2. **阶段过滤**：`isPhaseActive(session.getState())`——`activePhases` 默认 `[GRACE, RUNNING, LOCKDOWN]`。
3. **触发判定** `canTrigger`（`:117-135`）：从未触发 → `true`；`respawn=false` → `false`；未到 `respawnDelaySeconds` → `false`；`respawnEvenIfAlive=true` → `true`；否则还有活实体 → `false`。
4. **邻近判定** `findNearbyParticipants`（`:137-153`）：只看 `ALIVE` 且在线、同世界，**水平距离** `dx² + dz² <= triggerRange²`（**忽略 y**，所以楼上楼下会互相触发）。
5. **落点** `applySpawnOffset`（`:167-173`）：`angle = 1.0471975511965976 * i`（**60° 步进**），`i == 0` 或 `radius <= 0` 则原地生成。
6. **生成** `trigger`（`:92-115`）：循环 `amount` 次调 `HookManager.spawnMythicMob(mobType, location, level)`，收集返回的实体 UUID 存入 `SessionSpawnState.entities`；全失败打 warning：`"MythicMobs mob '<id>' failed to spawn at point '<point>' in world <world>; check the mob id and MythicMobs status."`；成功则把 `message` 模板的 `%mob%`/`%amount%`/`%level%`/`%point%` 替换后发给邻近玩家。
7. **回收** `clearSession`（`:74-84`）：对记录的所有 UUID 调 `HookManager.removeEntity`。

**为什么记 UUID 而不是记"刷过没"**：因为要能精确回收，避免实例世界卸载后残留实体。

### 5.3 价值分段匹配：`matchmaking.value-bands` 三档

`ValueBand.parse("档位ID|最低-最高")`（`model/RaidArena.java` 内嵌类）：`indexOf(124)` 找 `|`，`split("-")` 至少 2 段，`NumberFormatException` 返回 `null`（整条丢弃，不报错）。`contains(long)` = `l >= min && l <= max`。

- `resolveValueBand`（`manager/RaidManager.java:1019-1028`）：未启用或档位为空 → `null`；命中 → `band.getId()`；**未命中任何档 → 返回字面量 `"out_of_band"`**（所以"超出所有档位"的玩家会自成一档，互相能匹配）。
- `resolveEntryValue`（`:1006-1017`）：`team-value-mode=TEAM_TOTAL` → 全队价值和；`TEAM_AVERAGE` → 总和/人数；`PER_PLAYER`（默认）→ 取该玩家自己的值，取不到时退化为平均值。
- `findJoinableSession`（`:947-958`）：同一 `arena` + `isJoinable` + 人数够 + **双方 `valueBandId` 均非 null 且不相等则跳过**；若会话 `valueBandId` 为 null，则**用本次入队者的档位把它写死**（先到先定档）。
- `isTeamSizeBalanced`（`:1030-1047`）：`balance-team-sizes=false` 或 `maxTeamSizeDifference<=0` 或 `queuedCount<=0` → `true`；按 `teamId`（单人用 uuid）计数，任一 `abs(count - n) > maxTeamSizeDifference` → `false` → 回 `team-size-unbalanced`。

### 5.4 实例并发上限：`max-instances` × `require-template-copy` 的耦合

`getActiveInstanceLimit(arena)`（`manager/RaidManager.java:992-1004`）四段判定，这是全插件最容易配错的地方：

```
limit = max(1, instance.max-instances)
if (limit <= 1)                    return 1;      // 单实例，直接锁死
if (!requireTemplateForParallel)   return limit;  // 允许"共享同一张地图"的并发
if (有 TEMPLATE_COPY && templateWorld 非空) return limit;  // 每个实例独立世界，安全
return 1;                                          // 想要并发但没给模板 → 压回 1
```

也就是说 `instance.max-instances: 4` 单写无效——必须同时满足「`reset.strategies` 含 `TEMPLATE_COPY`」+「`reset.template-world` 指向真实目录」+「`instance.require-template-copy: true`（默认）」，否则**静默降级为 1 实例**。

### 5.5 撤离读条：`builtin-extraction` 的进入/取消/完成

`processExtractionCountdowns`（`manager/RaidManager.java:1733-1787`）每秒跑：

1. 遍历 `isExtracting() && state == ALIVE` 的参与者；
2. 玩家离线 → `clearExtraction()`（静默）；
3. `cancelOnLeave && (不在区域 || regionId 变了)` → `clearExtraction()` + 发 `extract-cancelled`；
4. `n2 = extractionCountdownSeconds - (now - extractionStartedAt)/1000`；`n2 <= 0` → 记 `extractionSource` 后 `clearExtraction()` + `extract(player, source)`；
5. 否则每秒刷 `extract-countdown` ActionBar（`%extract_time%` + `%extract_region%`）。

`beginExtractionCountdown`（`:1741-1760`）：`countdown-seconds <= 0` → **直接 `extract`**；已在该区读条 → `true`（幂等）；否则 `startExtraction(regionId, source)` + 发 `extract-start` + 立刻推一次 ActionBar。

**区域判定**：`CuboidRegion.contains(player.getLocation(), session.getActiveWorldName())`（`:1892-1905`）——**同时比世界名**，所以实例世界里的同名区域坐标不会误判。

### 5.6 冷却秒数解析：先战局、后全局

`CooldownManager.resolveSeconds(arena, result)`（`manager/CooldownManager.java:79-89`）：优先读**战局 yml** 的 `cooldowns.after-extract-seconds`(60)/`after-leave-seconds`(30)/`after-death-seconds`(120)，缺失才回退 `settings.cooldowns.*`。结果字符串映射：

- `"EXTRACTED"` → extract 冷却
- `"LEFT"` → leave 冷却
- **其他一切（`DEAD` / `DISCONNECTED` / `FORFEITED`）→ death 冷却**

冷却键是 `uuid + ":" + arenaId.toLowerCase()`（`:91-93`），**纯内存、不持久化**——重启即清空。

### 5.7 维护窗口：三段式时间算法

见 §8.4（这是全文最复杂的算法，单独展开）。

### 5.8 轮换：按分钟槽位取模

`isArenaRotationOpen(arena)`（`manager/RaidManager.java:1215-1234`）：`settings.rotation.enabled=false` 或 `rotation.group` 为空 → `true`；否则取同组所有 `enabled` 战局按 id 排序，`total = Σ max(1, weight)`，`slot = (now / 60000 / interval-minutes) % total`，逐段减 weight 找到归属者，比对当前 arena。**效果**：同一时刻同组只有一张图开放，按权重分配开放时长。

### 5.9 定时开放：跨零点支持

`isArenaScheduleOpen`（`:1160-1197`）：`days` 空或含 `ALL` 或含当天（`MONDAY`… 或 `1`…`7`，`dayNumber = DayOfWeek.getValue()`）；`start == end` → `true`（全天）；`start < end` → 在 `[start, end]` 内；跨零点 → `>= start || <= end`。

## 6. 界面 / 交互

### 6.1 `gui.yml` 的五个菜单

`gui.yml` 的**顶层键就是菜单 id**，共 5 个（`gui.yml:68` `player:`、`:187` `admin:`、`:250` `hooks:`、`:299` `players:`、`:331` `setup:`）：

| 菜单 id | 行号 | `size` | 用途 |
| --- | --- | --- | --- |
| `player` | `gui.yml:68` | 54（6 行） | 大厅：`arena-slots` 铺战局卡片 + `status`(45) + `leave`(48) + `ready`(49) + `begin`(50) + `admin`(51) + `pane`(填充玻璃) |
| `admin` | `gui.yml:187` | 54 | 管理面板：同 `arena-slots` 的战局卡片 + `back`(49) + `hooks`(48) |
| `hooks` | `gui.yml:250` | 27（3 行） | 软依赖挂钩状态，`slots: "10,11,12,13,14,15,16"`（**7 项**：WarZTeam / PhatLoots / WarZExtraction / WarZRandomTeleport / BackpackValueMatch / WarZKeyAccess / PlaceholderAPI——MythicMobs 不在这一页），`enabled-item`(EMERALD)/`disabled-item`(REDSTONE) + `back`(22) |
| `players` | `gui.yml:299` | 54 | `/raid players <arena>` 的参与者列表，`slots` 同 `arena-slots`，`item.material: PLAYER_HEAD` + `back`(49) |
| `setup` | `gui.yml:331` | 27 | 战局设置向导：`set-world`(10 GRASS_BLOCK) / `set-lobby`(11 OAK_DOOR) / `set-spectator`(12 ENDER_EYE) / `add-spawn`(13 COMPASS) / `wand`(14 BLAZE_ROD) / `add-extract`(15 EMERALD_BLOCK) / `back`(22) |

**通用字段（逐字）**：`slot`（0=左上角，53=6 行右下角）、`size`（9 的倍数，9–54）、`material`（Bukkit 材质名，**旧版本不存在会自动降级**）、`custom-model-data`、`name`（支持 `&` 色码与全部战局占位符）、`lore`（`List<String>`，逐行占位符替换）、`glow`（附魔光效）、`amount`。

### 6.2 `InventoryHolder` 模式与自定义点击动作

`gui/RaidGuiHolder.java:13-70`：`implements InventoryHolder`，字段为 `Type type`（枚举 `PLAYER`/`ADMIN`/`HOOKS`/`SETUP`/`PLAYERS`，`:57-63`）、`String selectedArena`、`Map<Integer,String> arenaSlots`（槽位→战局 id）、`Map<Integer,String> customSlots`（槽位→gui.yml 路径）、`Inventory inventory`。**它自己不存"动作字符串"**——动作靠"槽位→arenaId"与"槽位→配置路径"两张映射反查 `gui.yml`。

`GuiManager` 注册为 `Listener`（`WarZRaidCore.java:113`），`onClick`（`gui/GuiManager.java:176`）分派顺序：

```
topInventory.getHolder() instanceof RaidGuiHolder   // :183 只有自己开的 GUI 才处理
  → event.setCancelled(true)                        // :186 阻止物品被拿走
  → rawSlot 越界 return                              // :187
  → holder.getCustomPathAt(rawSlot) 命中 → runGuiActions(path)  // :192-194 自定义按钮优先，且只跑自定义
  → 否则按 holder.getType() 分派 handlePlayerClick(:211) / handleAdminClick(:257)
       / handleHooksClick(:300) / handleSetupClick(:307) / handlePlayersClick(:351)
```

**动作全部来自 `gui.yml` 的字符串**：每个按钮节点可带 `actions`（按 `any`/`left`/`right`/`shift-left`/`shift-right`/`middle` 分键）与 `action-mode`。`runGuiActions`（`:370-388`）把 `any` + 当前点击类型的指令拼成列表交 `CommandUtil.execute`，再 `return "OVERRIDE".equalsIgnoreCase(action-mode)`——**返回 `true` 表示"已接管，跳过内置逻辑"**（`APPEND` 默认则继续跑内置）。点击类型判定在 `clickKey`（`:390-404`），优先级 `MIDDLE` → `shift-left` → `shift-right` → `right` → 兜底 `left`。

**自定义按钮的写法**（`gui.yml:172-184` 原样，挂在 `player` 菜单下）：

```yaml
custom-buttons:
  stats:                      # 按钮 id，仅作可读名
    slot: 52
    material: PAPER
    name: "&b我的战绩"
    lore:
      - "&7查看总参战、撤离率、最高价值等记录。"
    action-mode: OVERRIDE     # OVERRIDE=只跑下面 actions；APPEND=先跑 actions 再跑内置
    actions:
      left:
        - "[player] raid stats"
```

要点：①`custom-buttons` 是**菜单级**键，与内置按钮同级；②`action-mode: OVERRIDE` 意味着点这个格子**完全不走** `handlePlayerClick` 的内置分支——这就是"零代码加按钮"的机制；③`actions` 的子键就是点击类型，`[player]`/`[console]`/`[message]` 三种前缀与命令钩子完全一致（同一套 `CommandUtil`）。

### 6.3 三种 HUD 并存，各有开关

| HUD | 开关 | 实现 | 平台限制 |
| --- | --- | --- | --- |
| BossBar | `settings.bossbar-enabled`（默认 `true`） | `Bukkit.createBossBar(title, BarColor.YELLOW, BarStyle.SOLID)`，`setProgress` 按 `getTimeLeft()/基数` 归一化（`manager/RaidManager.java:1801-1859`） | **Folia 上默认关**（`bossbar-enabled-on-folia: false`） |
| ActionBar | `settings.actionbar-enabled` | `player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(...))`（`:2339-2375`） | **Spigot/Paper 专有 API**；Folia 可用 |
| 侧边栏计分板 | `settings.scoreboard-enabled`（默认 `false`） | `RaidScoreboardManager` 用 Team 前缀/后缀拼 15 行（`MAX_LINES = 15`），渲染前做 32 字符标题截断与 16 字符 team 分片（`manager/RaidScoreboardManager.java:41,254,284-288`） | **Folia 上直接禁用**并打一次 warning：`"Scoreboard HUD is unavailable on Folia and has been disabled; use ActionBar instead."`（`:58-64`） |

**三者的文案源是同一个占位符 map**：`placeholders(arena, session, player)`（`manager/RaidManager.java:782-810`）产出 24 个键，`MessageManager.raw("hud", map)` 渲染。ActionBar 在撤离读条期间**让位**给 `extract-countdown`（`sendActionBar` 里 `EXTRACTION` 与 `HUD` 两种 `ActionBarKind`，`:2474-2478`）。

**BossBar 的进度基数**（`resolveProgress`，`:1817-1830`）：COUNTDOWN→`countdownSeconds`、GRACE→`graceSeconds`、RUNNING→`durationSeconds`、LOCKDOWN→`lockdownSeconds`、ENDING→`cleanupDelaySeconds`、WAITING/PREPARING→`waitTimeoutSeconds`；基数 `<= 0` 时返回 `1.0`，否则 `clamp(timeLeft / base, 0, 1)`。

### 6.4 音效：名字可写"语义键"也可写 Bukkit 枚举

`sounds.yml`（99 行）由 `SoundManager`（84 行）加载，每个场景是**四字段节点**（不是单行字符串）：`enabled`(bool) / `sound`(Bukkit `Sound` 枚举名) / `volume`(1.0) / `pitch`(1.0)。语义键含 `queue-join`（`ENTITY_EXPERIENCE_ORB_PICKUP`，volume 1.0 / pitch 1.2）、`match-success`、`countdown`、`grace`、`phase`、`start`、`extract`、`death`、`reset` 等。

**降级策略**（`config/SoundManager.java:58-83`）：`resolve` 先 `toUpperCase` → `match`（`Sound.valueOf`，`catch (Throwable)` 返回 null）；失败后只有**两条硬编码改写**——`BLOCK_NOTE_BLOCK_` 前缀换成 `BLOCK_NOTE_`（兼容 1.8/1.12 旧名），`UI_TOAST_CHALLENGE_COMPLETE` 换成 `ENTITY_PLAYER_LEVELUP`；再失败返回 null，`play` 直接 return **静默不播**。播放走 `SchedulerUtil.runForPlayer`（`:40`）而非直接调，这是 Folia 纪律的体现。

### 6.5 文本：`messages.yml` 556 行 / 146 个顶层键

- 大多数消息自动加 `prefix`（`messages.yml:44`，默认 `"&f[&6&lWarZ&f&lRaid&f] "`）；**`hud`(:530) / `title-start`(:533) / `subtitle-start` / `scoreboard.*`(:543) 是 raw，不加前缀**（`messages.yml:13` 注释明说）。
- 列表消息用 `sendList` 逐行发（`help`:86、`admin-help`:98、`setup-guide`、`setup-check`、`setup-help`、`stats`、`dashboard`、`party-help`、`party-info`、`scoreboard.lines`）。
- 所有 `%xxx%` 由 `TextUtil`/`MessageManager` 一次性替换；未提供的键保留原样（不会变成 `null`）。
- 文案风格统一：`&a✔` 成功 / `&c✘` 失败 / `&e⚠` 警告 / `&e⌛` 等待 / `&e↩` 返回，符号在行首（如 `queue-join: "&a✔ &f已加入 &e%arena% &f队列 &8(&a%players%&7/&f%max%&8)&f，保持战备，等待开局。"`，`messages.yml:123`）。

## 7. 扩展与联动

### 7.1 事件 API：13 个事件（+1 基类），**全部不可取消**

`api/event/` 共 **14 个文件**：1 个抽象基类 `RaidEvent` + **13 个具体事件**（任务描述里写的"17 个"与实测不符，已按实际清点）。`api/event/RaidEvent.java:13-27` 是 `abstract class`，字段 `arena` + `session`，只提供 `getArena()`/`getSession()`/`getHandlers()`/`static getHandlerList()`。**没有任何子类实现 `Cancellable`**——所有事件都是**只读观察点**，外部插件无法阻止撤离/死亡/开局/结束。这是它与多数 Bukkit 插件 API 的显著差异，也是它"导演层"定位的直接体现：编排权不外放。

| 事件类 | 触发点（源码位置） | 携带字段 |
| --- | --- | --- |
| `RaidStartEvent` | `startSession` 末尾（`manager/RaidManager.java:1301`） | `arena`, `session` |
| `RaidEndEvent` | `endSession`(:1498)、`interruptSession`(:1424)、`cancelQueuedSessionForMaintenance`(:1393, reason=`"maintenance"`)、`evacuateSessionForManualReset`(:1540, reason=`"reset"`) | `arena`, `session`, `String reason` |
| `RaidResetEvent` | `runResetActions`(:1252) | `arena`, `session` |
| `RaidPhaseChangeEvent` | `changeState`(:1868) | `arena`, `session`, `RaidState oldState`, `RaidState newState` |
| `RaidQueueJoinEvent` | `joinQueue`(:332) | `arena`, `session`, `Player` |
| `RaidQueueLeaveEvent` | `leaveQueue`(:375) | `arena`, `session`, `Player` |
| `RaidReadyChangeEvent` | `setReady`(:410) | `arena`, `session`, `Player`, `boolean ready` |
| `RaidPlayerExtractEvent` | `extract`(:503) | `arena`, `session`, `Player`, `String source`（默认 `"manual"`） |
| `RaidPlayerDeathEvent` | `markDead`(:1577) | `arena`, `session`, `Player`, `String reason` |
| `RaidPlayerKillEvent` | `recordKillIfValid`(:1678) | `arena`, `session`, `Player killer`, `Player victim` |
| `RaidPlayerDisconnectEvent` | `handleQuit`(:653) | `arena`, `session`, `UUID playerId` |
| `RaidPlayerForfeitEvent` | `markForfeited`(:1634) | `arena`, `session`, `UUID`, `String playerName`, `String reason` |
| `RaidPlayerInterruptedEvent` | `markInterrupted`(:1454) | `arena`, `session`, `UUID`, `String playerName`, `String reason` |

另有对外服务接口 `api/RaidService.java`（49 行）经 `ServicesManager` 注册（`WarZRaidCore.java:118`），`api/WarZRaidAPI.java`（23 行）是静态门面。

### 7.2 `%warzraid_*%` 占位符清单（**注意：与 `placeholders()` 不是同一套**）

`papi/RaidPlaceholderExpansion.java`：`getIdentifier()` = `"warzraid"`、`getAuthor()` = `"Crazy_Jky"`、`getVersion()` = 插件版本、`persist()` = `true`。`onPlaceholderRequest(player, params)`（`:43-121`）先把 params `toLowerCase()`，然后逐个 `equals` 判定——**没有 switch，没有 map，未知参数一律返回 `""`**。

会话相关（11 个）：`state`、`time_left`、`wait_left`、`queue_size`、`alive`、`ready`、`arena`、`instance`、`active_world`、`result`、`team_ready`。

统计相关（11 组别名，每组两个名等价，`:86-118`）：`stats_total|total_raids`、`stats_extracts|extracts`、`stats_deaths|deaths`、`stats_disconnects|disconnect_deaths`、`stats_kills|kills`、`stats_pvp_deaths|pvp_deaths`、`stats_kd|kd`（`%.2f`）、`stats_best_killstreak|best_killstreak`、`stats_extract_rate|extract_rate`（`%.1f`）、`stats_best_value|best_value`、`stats_last_result|last_result`、`stats_last_arena|last_arena`。

**两处容易踩的差异**（源码确证）：
- `arena` 返回的是**战局 id**（`session.getArena().getId()`），不是 `displayName`——而 `placeholders()` 的 `%arena%` 返回 `displayName`。
- `wait_left` 与 `time_left` 是**同一行代码**（`:53-59` 两处都写 `getTimeLeft(session)`），所以队列里查 `%warzraid_wait_left%` 拿到的是当前状态剩余时间而非"等待开局剩余"——这是实现瑕疵，别当语义区分用。
- `queue_size` / `alive` 在**没有 session 时**回退到 `configManager.getDefaultArenaId()` 查询；其余参数无 session 直接给 `0`/`""`。
- `%maintenance_left%` / `%maintenance_time%` **不在 PAPI 里**，只在 `maintenancePlaceholders()`（`manager/RaidManager.java:1141-1147`）中，仅用于 `arena-maintenance` / `maintenance-queue-cancelled` 两条消息。

### 7.3 `HookManager`（1005 行）对 8 个软依赖的具体调用点与降级

**统一机制**：全部走 `Class.forName` + `getMethod` 反射（`hook/HookManager.java:781-822`），零编译期 import。`isHooked(name)`（`:137`）是唯一门禁。`reload()` 把每个 hook 的判定拆成三段：**配置开 / 插件在 / API 完整**，逐段产出中文诊断（`:650-668`），GUI 的 `hooks` 菜单直接渲染这份诊断。

| 软依赖 | 调用点 | 降级 |
| --- | --- | --- |
| `PlaceholderAPI` | `registerPlaceholderExpansion()`（`WarZRaidCore.java:126`） | 不注册，占位符无效 |
| `WarZTeam` | `getTeamInfo(player)` → `TeamInfo{id, leader, members}`（`manager/RaidManager.java:1944-1960`） | `PartyManager.shouldUseFallback()` 时用本地队伍，id 前缀 `local:` |
| `PhatLoots` | `claimPhatLoot` / `discardPhatLoot` / `rollPhatLootToPlayer` / `resetPhatLoot` | 全部空操作；撤离时若领取失败发 `extract-reward-pending` 并打 warning |
| `WarZExtraction` | `registerExtractionSuccessListener(raidManager)`（`WarZRaidCore.java:122`） | 用内置 `builtin-extraction` 长方体区域 |
| `WarZRandomTeleport` | `randomTeleport(map)`（`manager/RaidManager.java:1315-1339`） | **回退到固定出生点传送**（失败不阻断开局） |
| `BackpackValueMatch` | `getBackpackValue(player)` | 扫物品 lore 里的 `价值:` 关键字（`settings.lore-value-keyword`），含副手（`scan-offhand-value`） |
| `WarZKeyAccess` | `giveKey(player, keyId)` | 空操作 |
| `MythicMobs` | `spawnMythicMob(mobType, loc, level)` / `removeEntity(uuid)` | **整个刷怪系统静默关闭**（`MobSpawnManager` 三重门禁之一） |

`RaidHookContext`（`model/RaidHookContext.java`，36 行）只有三个字段 `RaidArena arena` / `RaidSession session` / `Player player` 与对应 getter，**设计意图**是给 hook 调用传只读上下文以免 `HookManager` 反向依赖 `RaidManager`。但 `grep -rn "RaidHookContext"` 在全部 54 个 .java 中**只命中它自己**——`HookManager` 的各个 hook 方法直接收 `Player`/`Location` 参数，这个类是**未被使用的预留类（死代码）**。抄它的"上下文对象"思路可以，但别以为作者真在用。

### 7.4 三个"钩子面"的取舍

插件给了运维三种注入方式，**优先级与用途分明**：

1. **`commands`（14 键）**——最轻，`[console]`/`[player]`/`[message]` 三种前缀，走 `CommandUtil.execute`（`util/CommandUtil.java:28`），支持占位符替换。
2. **`rewards`（9 键，每键含 `phatloots`/`keys`/`commands`）**——结构化，能直接发 PhatLoots 表和 WarZKeyAccess 钥匙，走 `executeRewardAction`（`manager/RaidManager.java:2109-2127`）。
3. **`effects`（5 键 + `clear-on-exit`）**——药水效果，格式 `效果名:持续秒数:等级:ambient:particles`，走 `EffectManager.apply`（`manager/EffectManager.java:27`）。

三者在同一阶段点**顺序执行**：`effects` → `rewards` → `commands`（以 `extract` 为例，`manager/RaidManager.java:486-503`）。

## 8. 运维与稳定性

### 8.1 三层持久化，各管各的

| 层 | 存储 | 表/文件 | 内容 | 保留 |
| --- | --- | --- | --- | --- |
| 战局现场 | **SQLite** `raid-recovery.db` | 4 表 2 索引 | 运行中的 session/参与者、待恢复结算、已提交撤离 | 结算行 `settlement-retention-days`（默认 30 天） |
| 战绩 | **YAML** `stats.yml` 或 **SQLite** `warzraid-stats.db` | 1 表 | 玩家累计统计 | 永久（除非 `/raid statsreset`） |
| 战局定义 | YAML | `config.yml` + `arenas/*.yml` | 配置 | — |

**恢复库的 4 张表**（`manager/RaidRecoveryManager.java:371-376`，逐字）：

```sql
CREATE TABLE IF NOT EXISTS raid_sessions (session_id TEXT PRIMARY KEY, arena_id TEXT NOT NULL, state TEXT NOT NULL, active_world TEXT, updated_at INTEGER NOT NULL)
CREATE TABLE IF NOT EXISTS raid_participants (session_id TEXT NOT NULL, player_uuid TEXT NOT NULL, player_name TEXT, value INTEGER NOT NULL, state TEXT NOT NULL, disconnected_at INTEGER NOT NULL, prepared_loot_id TEXT, updated_at INTEGER NOT NULL, PRIMARY KEY (session_id, player_uuid))
CREATE TABLE IF NOT EXISTS raid_pending_recovery (player_uuid TEXT PRIMARY KEY, player_name TEXT, session_id TEXT, arena_id TEXT, value INTEGER NOT NULL, result TEXT NOT NULL, prepared_loot_id TEXT, processed INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL)
CREATE TABLE IF NOT EXISTS raid_extractions (settlement_id TEXT PRIMARY KEY, session_id TEXT NOT NULL, player_uuid TEXT NOT NULL, arena_id TEXT NOT NULL, state TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)
CREATE INDEX IF NOT EXISTS idx_raid_pending_processed ON raid_pending_recovery(processed)
CREATE INDEX IF NOT EXISTS idx_raid_extractions_state ON raid_extractions(state)
```

**战绩表**（`manager/StatsManager.java:298`，逐字）：`player_stats (uuid TEXT PRIMARY KEY, name TEXT, total_raids INTEGER, extracts INTEGER, deaths INTEGER, disconnect_deaths INTEGER, best_value INTEGER, last_arena TEXT, last_result TEXT, last_played_at INTEGER)`；后续版本追加 `kills`/`pvp_deaths`/`best_killstreak`/`current_killstreak` 四列，靠 `addColumnIfMissing`（`:399-406` 的 `ALTER TABLE player_stats ADD COLUMN ...`）做**向前兼容迁移**——这是老服升级不丢数据的做法，值得抄。

### 8.2 崩服恢复：`reconcileInterruptedSessions` 的四步

`load()`（`:35-62`）的顺序：

1. `Class.forName("org.sqlite.JDBC")` + `DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath())`；任何 `Throwable` → `enabled = false` + 打 warning `"Could not initialize raid recovery storage: " + msg`，**插件继续跑，只是没有恢复能力**（降级而非崩溃）。
2. `initializeSchema()` 建表。
3. `reconcileInterruptedSessions()`（`:386-424`）——**崩服恢复的核心**：先 `loadRecoveredSessions()`（`:426-445`，`SELECT session_id, arena_id, state, active_world, updated_at FROM raid_sessions` 读进 `recoveredSessions`，供复位用），再把 `raid_participants INNER JOIN raid_sessions` 的每一行**转成一条 `raid_pending_recovery`**（`insertPending`，`:412`；`result` 由 `recoveryResult(state)` 决定：`EXTRACTED→"EXTRACTED"`、`DEAD/SPECTATING→"DEAD"`、`FORFEITED→"FORFEITED"`、`QUEUED/READY→"CANCELLED"`、其余→`"INTERRUPTED"`，`:550-568`），然后 `clearRuntimeRows()`（`:448`）清空 `raid_participants` 与 `raid_sessions`。
4. `pruneSettlements()`（`:590-601`）：`DELETE FROM raid_extractions WHERE state = 'COMPLETED' AND updated_at < ?`（截止时间 = now - `settlement-retention-days` 天）；`countIncompleteSettlements()` 统计未 `COMPLETED` 的行数，启动时打 warning `"Detected N extraction settlement(s) requiring review; committed extractions remain valid."`（`WarZRaidCore.java:101-103`）。

**玩家下次上线**：`handleJoin` → `recoverPendingPlayer`（`manager/RaidManager.java:2213-2261`）按 `result` 分派：`EXTRACTED` 且 `preparedLootId` 非空时**补领** PhatLoots（失败打 warning）；清计分板；有 arena 则 `clearOnExit` + `CooldownManager.apply` + 传送回 lobby，无 arena 则 `teleportToServerSpawn`；按结果发 `recovery-extracted`/`recovery-extracted-reward-review`/`recovery-dead`/`recovery-forfeited`/`recovery-cancelled`/`recovery-interrupted`；最后 `completeRecovery`（`DELETE FROM raid_pending_recovery WHERE player_uuid=?`）。

**已恢复会话的地图复位**：`processPendingRecoveries`（`:2161-2196`）对 `getRecoveredSessions()` 用 `runLater(40L)` 调 `resetRecoveredSessions`（`:2198-2211`）——构造临时 `RaidSession`、`setState(CLEANUP)`、`runResetActions`、`cleanupInstanceWorld`（arena 已被删则 warning 跳过）。

**幂等保护**：`claimPendingProcessing`（`manager/RaidRecoveryManager.java:322-344`）= `UPDATE raid_pending_recovery SET processed = 1 WHERE player_uuid = ? AND processed = 0`，返回受影响行数 > 0 才执行命令钩子——**用 SQL 的原子更新防重复发奖**。这是全文最值得抄的一处工程细节。

### 8.3 撤离结算的"两阶段提交"

`commitExtraction`（`:106-155`）先 `INSERT` 一条 `raid_extractions`（`state='COMMITTED'`）返回 `settlement_id`；`completeExtraction(settlement_id)`（`:156-177`）再 `UPDATE ... SET state='COMPLETED'`。`RaidManager.extract` 的顺序是：

```
setState(EXTRACTED) → commitExtraction 返回 null 则回滚 setState(ALIVE) + 删 lastResult + 发 extract-save-failed + return false
→ 领奖励 → 执行钩子 → 抛事件 → 传送 → completeExtraction → persistSession
```

**设计意图（源码确证 + 推测）**：`COMMITTED` 到 `COMPLETED` 之间如果崩服，那条结算停在 `COMMITTED`，下次启动的 `countIncompleteSettlements` 会把它报出来让管理员人工核对——**宁可让人看一眼，也不重复发奖**。

### 8.4 计划重启保护：三段式时间窗

配置：`enabled`(false) / `timezone`("Asia/Shanghai") / `restart-times`(["04:00"]) / `safety-seconds`(120) / `force-interrupt-seconds`(60) / `post-restart-lock-seconds`(300)。

`secondsUntilNextRestart()`（`manager/RaidManager.java:1100-1115`）：遍历 `restart-times`，`LocalTime.parse`（异常跳过该条），当天时刻若不晚于现在则 +1 天，取最小 `Duration` 秒；空列表 → `-1`。

| 判定 | 公式（`manager/RaidManager.java:1053-1098`） | 效果 |
| --- | --- | --- |
| `isMaintenanceJoinOpen` | `l < 0` → `true`；`postLock` → `false`；否则 `l > (waitTimeout + countdown + grace + duration + lockdown + cleanupDelay) + max(0, safety-seconds)` | 距下次重启不足「**一整局最长时长 + 安全余量**」时**拒绝入队**（发 `arena-maintenance`，带 `%maintenance_left%`） |
| `isMaintenanceForceInterrupt` | `postLock` → `true`；`0 <= l <= max(0, force-interrupt-seconds)` | 距重启 ≤ 60 秒**强制中断所有战局**（`interruptSession`，按 `INTERRUPTED` 结算，不计死亡） |
| `isWithinMaintenancePostLock` | 对每个重启时刻，若晚于现在则 -1 天，`Duration` 落在 `[0, post-restart-lock-seconds]` | 重启后 5 分钟内**继续拒绝入队** |

默认配置下"最长一局"= `30+15+10+1200+180+10 = 1445` 秒，加 `safety-seconds 120` = **1565 秒 ≈ 26 分钟**。也就是说 04:00 重启的话，**03:33:55 之后就不再开新局**，03:59:00 起强断，04:05:00 才重新放人。

`maintenanceZone()`：`ZoneId.of(timezone)`，异常回退 `systemDefault`（不抛）。

### 8.5 `SchedulerUtil`：Folia 兼容的反射垫层

`util/SchedulerUtil.java`（169 行）是**唯一**处理 Folia 差异的类：

- `isFolia()`（`:122-130`）：`Class.forName("io.papermc.paper.threadedregions.RegionizedServer")` 成功即 `true`。
- `runTimer`（`:23-43`）：Folia → 反射取 `Bukkit.getGlobalRegionScheduler()` 再 `runAtFixedRate(Plugin, Consumer, long, long)`；**任何 `Throwable` 吞掉后回退** `Bukkit.getScheduler().runTaskTimer`。返回 `TaskHandle`（`ReflectiveTaskHandle` 反射 cancel / `BukkitTaskHandle` 直接 cancel）。
- `runLater`（`:45-64`）：Folia → `getGlobalRegionScheduler().runDelayed`。
- `runForPlayer`（`:66-90`）：player 为 null → `runLater(1L)`；Folia → **实体调度器** `player.getScheduler().run(Plugin, Consumer, Runnable)`；否则 `runTask`。
- `runForPlayerLater`（`:92-120`）：`l <= 0` 转 `runForPlayer`；Folia → `player.getScheduler().runDelayed(...)`。

**关键约束**：所有跨线程操作（传送、ActionBar、计分板、BossBar）都必须包在 `runForPlayer` 里，且**回调内二次校验**（`sendActionBar`，`manager/RaidManager.java:2339-2375`：session 同一、participant 存在、`EXTRACTION` 还要 `ALIVE` + `extractionStartedAt` 未变 + regionId 一致）。这是 Folia 上不炸的必要条件。

### 8.6 诊断与统计

**`DiagnosticsManager`**（90 行，`manager/DiagnosticsManager.java:27-66`）的 `validate(arena)` 返回**中文警告列表**，共 **11** 条规则（`arena == null` 时立即返回单条）：

| 检查 | 文案 |
| --- | --- |
| arena 为 null | `战局不存在` |
| 世界既不在 `Bukkit.getWorld` 也不在 `worldContainer` | `世界不存在: <name>` |
| `lobby == null` | `未设置大厅/回城点` |
| `spawns.isEmpty()` | `未设置出生点` |
| 启用内置撤离但 `regions` 空 | `启用了内置撤离，但没有撤离区` |
| `minPlayers > maxPlayers` | `最小人数大于最大人数` |
| `maxTeamSize > maxPlayers` | `队伍最大人数大于战局最大人数` |
| `duration <= 0 && lockdown <= 0` | `战局没有有效限时` |
| `maxInstances > 1 && requireTemplate && templateWorld 空` | `多实例要求模板复制，但 reset.template-world 为空` |
| `rtp 开启但未挂钩` | `启用了 WarZRandomTeleport，但插件未挂钩` |
| `warzExtraction 开启但未挂钩` | `启用了 WarZExtraction 联动，但插件未挂钩，将使用内置撤离或命令降级` |

`cleanupRuntime()`（`:68-72`）= `CooldownManager.cleanup()` + `PartyManager.cleanup()`，返回清掉的过期冷却条数。`summarizeQueue(arena)`（`:74-80`）输出一行：`队列 x/max | 准备 n | 状态 S | 实例 i | 分段 band`；`sessions()`（`:82-87`）把全部战局的会话摊平成一个集合。

**`StatsManager`**（420 行）5 个记录入口（`:94-142`）：`recordStart` / `recordExtract` / `recordDeath(..., boolean disconnect)` / `recordResult(..., String result)` / `recordKill(victimUuid, victimName, killerUuid, killerName)`——**注意 `recordKill` 的前两个参数是"被杀者"，后两个是"击杀者"**，与直觉相反（`manager/RaidManager.java:1658` 的调用点证实：`StatsManager.recordKill(victimUuid, victimName, killerUuid, arenaId)`）。

**`PlayerRaidStats`** 的 13 个维度（`manager/PlayerRaidStats.java:9-22`）：`totalRaids`、`extracts`、`deaths`、`disconnectDeaths`、`kills`、`pvpDeaths`、`bestKillStreak`、`currentKillStreak`、`bestValue`、`lastArena`、`lastResult`、`lastPlayedAt`（+ `uuid`/`name`）。`messages.yml` 的 `stats` 展示块据此渲染 `%total_raids%`/`%extracts%`/`%deaths%`/`%extract_rate%`/`%disconnect_deaths%`/`%kills%`/`%pvp_deaths%`/`%kd%`/`%best_killstreak%`/`%best_value%`/`%last_arena%`/`%last_result%`。

### 8.7 复位：`ResetStrategy` 三种实现

`resetStrategies` 是**列表**（默认 `[STATIC, COMMAND]`），`runResetActions`（`manager/RaidManager.java:1236-1259`）遍历并逐个执行：

| 策略 | 实现（源码确证） |
| --- | --- |
| `STATIC` | **`continue` 跳过**——什么都不做，地图原地复用（靠 PhatLoots 表重置 + 第三方插件清理） |
| `COMMAND` | `CommandUtil.execute(commands.onReset, null, placeholders)`——执行 `commands.on-reset` 里的命令（默认 `["[console] loot reset all"]`） |
| `TEMPLATE_COPY` | **`runResetActions` 里是空分支**（`if (object != TEMPLATE_COPY) continue;` 之后无语句）；实际工作在 `prepareInstanceWorld`（`:2011`，开局前复制母本）与 `cleanupInstanceWorld`（`:2036`，结束时卸载+删除）完成 |

之后统一执行：`executeRewardAction(rewards.onReset)` → 对每个 `phatLootResetTables` 调 `HookManager.resetPhatLoot` → `warzExtractionEnabled` 时 `resetWarZExtraction(resetWorld)` → 抛 `RaidResetEvent` → 给在线参与者发 `reset-complete`。

**`cleanupInstanceWorld` 的安全校验**（`:2036-2080`）：`activeWorldName` 为空 / 等于静态世界 / 不以 `instanceWorldPrefix` 开头 → **直接 return 不删**；先踢出世界内玩家再 `Bukkit.unloadWorld(world, false)`，失败则 20 tick 后重试最多 5 次；`deleteInstanceAfterCleanup` 才删目录，且**先校验 `getParentFile().equals(worldContainer)` 与前缀**，否则打 warning `"Refusing to delete unsafe raid instance path"`。`copyTemplateWorld`（`:2396-2417`）复制时**跳过 `uid.dat` 与 `session.lock`**（否则新世界会继承旧世界的 uid 冲突）。

### 8.8 优雅停机

`onDisable`（`WarZRaidCore.java:135-164`）顺序：`raidManager.prepareForShutdown()`（对每个 session `recoveryManager.saveSession`，`:151-158`）→ `raidManager.stop()`（取消 tick；Folia 且 `bossbar-enabled-on-folia=false` 时只 clear map 不 `removeAll`）→ `mobSpawnManager.shutdown()` → `scoreboardManager.clearAll()` → 反注册 `RaidService` → `statsManager.shutdown()` → `recoveryManager.shutdown()` → `HandlerList.unregisterAll`。

## 9. 可借鉴 / 不建议照搬

DeltaNexus 是 **Forge 1.20.1 模组**（Java 17、Gradle 47.x），不是 Bukkit 插件。所以这一章按"平台无关的玩法逻辑"与"Bukkit 平台特有的实现手段"分两栏。

### 9.1 平台无关、可直接借的（玩法与数据层）

| 点 | 源码依据 | 为什么能借 |
| --- | --- | --- |
| **8 状态战局机 + 9 状态参与者机** | `model/RaidState.java`、`model/ParticipantState.java` | 纯枚举 + `switch`，与平台无关。DeltaNexus 的 `match/raid` 若要做完整战局，这套状态划分（尤其 `GRACE`/`LOCKDOWN`/`INTERRUPTED` 三态）比现在更完整 |
| **`stateChangedAt` 驱动的时间轴** | `RaidSession.setState`（`:58-61`）+ `getTimeLeft`（`:753-775`） | 不维护倒计时计数器，只用「进入状态的时间戳 + 该状态的时长」算差值。**避免 tick 丢帧导致倒计时漂移**，Forge 的 `ServerTickEvent` 同样适用 |
| **`value-bands` 分段匹配 + `out_of_band` 兜底** | `manager/RaidManager.java:1019-1028` | 让"贫民"和"富豪"不互撞，且超档玩家自成一档而不是被拒绝。DeltaNexus 的 `match` 准入价值目前只有 `access_value` 单阈值（W15 修过），这套分段是下一步 |
| **`SpawnStrategy` 三算法** | `manager/RaidManager.java:1962-2009` | SPLIT/CLUSTER/FIXED_GROUP 对应"散排/小队抱团/固定小队位"，`45°` 与 `60°` 步进的偏移算法可直接复用 |
| **刷怪三重门禁 + UUID 回收** | `manager/MobSpawnManager.java:39-72,92-115` | `spawner` 模块的 `RaidSpawnerDriver` 目前是"按时间刷、按组刷"，缺「**邻近触发**（`triggerRange`）+ 阶段过滤（`activePhases`）+ 存活检测（`respawnEvenIfAlive`）」这三条。这是最值得抄的一处 |
| **两阶段提交 + `processed` 原子位** | `manager/RaidRecoveryManager.java:106-177,322-344` | 崩服不重复发奖。DeltaNexus 的 `loot`/`extract` 结算目前没有等价保护 |
| **`reconcileInterruptedSessions` 崩服归一化** | `manager/RaidRecoveryManager.java:386-424` | 「崩服后未结束的一律 `INTERRUPTED`，已提交的撤离继续有效」这条规则本身与平台无关 |
| **维护窗口三段式** | `manager/RaidManager.java:1053-1147` | 「距重启不足一局最长时长 + 余量就不开新局」的公式可直接移植到 Forge 的定时重启（`dn` 目前没有） |
| **`resetStrategies` 组合而非单选** | `RaidArena.resetStrategies` | 允许 `[STATIC, COMMAND]` 同时生效：原地复用 + 跑命令清理。比"单选一个策略"灵活 |
| **`commands`/`rewards`/`effects` 三层钩子 + `[console]/[player]/[message]` 前缀** | `RaidArena.CommandSet`/`RewardSet`、`EffectManager` | DeltaNexus 的 `match/raids/*.json` 已有 `spawner_*` 与奖励字段，但缺"14 个阶段点 × 3 类动作"这种正交结构 |
| **`gui.yml` 动作字符串化** | `gui/RaidGuiHolder.java` + `GuiManager` | 菜单结构全在配置、代码只认动作前缀。DeltaNexus 的 ModularUI 页面目前是硬编码 Java，若要做"配置驱动界面"这是参考 |

### 9.2 Bukkit 平台特有、**不能**照搬的

| 手段 | 源码位置 | 为什么不能搬 |
| --- | --- | --- |
| `InventoryHolder` 模式 GUI | `gui/RaidGuiHolder.java`、`gui/GuiManager.java:176` | DeltaNexus 用 **ModularUI 3.3.1**（`CustomModularScreen` + `ListWidget` + `ToggleButton`），没有 `Inventory`/`InventoryClickEvent` 概念。可借的是"槽位+材质+动作字符串"这套**数据形状**，不是实现 |
| `PlaceholderAPI` `%warzraid_*%` | `papi/RaidPlaceholderExpansion.java` | Forge 侧没有 PAPI。等价物是 HUD（`hud` 模块）+ 我们自己的 `%xxx%` 文本替换（`BulletText`/`MatchNames` 已有类似做法） |
| `player.spigot().sendMessage(ACTION_BAR, ...)` | `manager/RaidManager.java:2339-2375` | Paper/Spigot 专有。Forge 用 `Player#displayClientMessage(Component, true)`（actionbar） |
| `Bukkit.createBossBar` | `manager/RaidManager.java:1801-1859` | Forge 没有 BossBar API，要自己发 `ClientboundBossEventPacket` 或改用 HUD 自绘（`hud` 模块已是自绘） |
| `Scoreboard` + `Team` 前缀后缀拼行 | `manager/RaidScoreboardManager.java:41,284-288` | 纯 Bukkit 侧边栏。Forge 侧边栏要自己发 `ClientboundSetObjectivePacket`，且 DeltaNexus 的 `hud` 是**自绘 HUD**，不该引入原版侧边栏 |
| **Folia 反射调度** | `util/SchedulerUtil.java` 全文 | Forge 只有主线程 + `ServerTickEvent`，没有 region 线程。可借的是**"所有跨线程 UI 操作都封一层 + 回调内二次校验"**这个纪律，不是反射代码 |
| `Bukkit.unloadWorld` / `copyDirectory` 做实例世界 | `manager/RaidManager.java:2036-2080,2396-2417` | Forge 侧要动 `ServerLevel` 与 `DimensionType` 注册表，成本高一个量级。DeltaNexus 走的是 **InfiniVerse 动态维度**（`match/global.json` 的 `dynamic_dimensions`），思路等价但实现完全不同 |
| 药水效果 `PotionEffectType.getByName` | `EffectManager.java` | Forge 用 `MobEffect` + `MobEffectInstance`（`BuiltInRegistries.MOB_EFFECT`），名字查找方式不同 |
| `YAML`（Bukkit `YamlConfiguration`）做配置 | `ConfigManager` 全文 | DeltaNexus 统一 **JSON**（`JsonConfigWriter`，见 AGENTS.md §3.3）。可借的是**注释密度**（作者在 `config.yml`/`arenas/default.yml` 里逐键写中文说明与"为什么"），不可借格式 |
| `SQLite` 独立持久化 | `RaidRecoveryManager`、`StatsManager` | DeltaNexus 目前是 JSON + `SavedData`，没有 SQLite 依赖。若要抄两阶段提交，得先引入 SQLite 或改用 `SavedData` 模拟（后者做不到原子 `UPDATE ... WHERE processed=0`） |

## 10. 对我们的具体落点

| 我们的模块 | 可借鉴点 | 优先级 |
| --- | --- | --- |
| `match/raid`（战局核心） | ①补 `GRACE`/`LOCKDOWN`/`INTERRUPTED` 三态与完整 8 态机（当前状态偏少）；②`stateChangedAt` 时间戳算法替代 tick 计数；③`value-bands` 分段匹配替代单阈值 `access_value`；④`SpawnStrategy` 三算法接进 `RaidSpawnerDriver` | **P0** |
| `match/core`（`MatchRegistry`） | `RaidArena` 的**逐字段默认值兜底 + 非法枚举静默回退**写法（`parseEnum` 不抛异常）；`CommandSet`/`RewardSet` 的 14×3 阶段钩子结构 | **P0** |
| `spawner`（刷兵数据层） | `MobSpawnPoint` 的 `triggerRange`（水平距离）+ `activePhases`（按战局阶段过滤）+ `respawnEvenIfAlive`（存活检测）+ `spawnRadius` 的 60° 扇形偏移；**刷出的实体记 UUID 以便回收** | **P0** |
| `extract`（撤离点） | ①`builtin-extraction` 的「区域 + 读条 + `cancel-on-leave`」三参数；②`CuboidRegion.contains(loc, worldName)` **同时比世界名**（防动态维度串区）；③撤离读条期间 ActionBar/HUD **让位** | **P0** |
| `loot`（战利品） | ①`prepared-reward` 开局预生成 + 撤离领取 + 死亡/放弃/中断三路丢弃；②两阶段提交（`COMMITTED`→`COMPLETED`）防重复发奖 | **P1** |
| `match/world`（复位/动态维度） | `resetStrategies` 组合式复位（`STATIC` 跳过 + `COMMAND` 跑清理 + `TEMPLATE_COPY` 复制）；**删除实例目录前的三重安全校验**（父目录 + 前缀 + 世界名） | **P1** |
| `match/worldrule` | 维护窗口三段式（`safety-seconds` / `force-interrupt-seconds` / `post-restart-lock-seconds`）——`dn` 目前完全没有"重启前不开新局"的概念 | **P1** |
| `hud` | 占位符 map 单一事实源（`placeholders()` 产 **24 键**：`%arena% %arena_id% %player% %state% %session_id% %instance% %active_world% %instances% %max_instances% %value_band% %time% %time_left% %players% %queued% %ready% %team_ready% %alive% %max% %min% %min_value% %mode% %wait_left% %result% %cooldown%`，HUD/BossBar/计分板/GUI/消息**全用同一份**）；HUD 与撤离读条**互斥让位** | **P2** |
| `web`（配置编辑器） | `gui.yml` 的「槽位/材质/文案/动作」数据形状 → 可做配置驱动的界面描述（但要换成 ModularUI 渲染） | **P2** |
| `compat`（软依赖） | `HookManager` 的「配置开 / 插件在 / API 完整」三段诊断 + `isHooked` 唯一门禁 + 中文诊断串 | **P2** |
| 全局（运维） | `DiagnosticsManager.validate` 的 10 条中文警告（尤其"多实例要模板但模板为空"这条，DeltaNexus 的 InfiniVerse 动态维度有同类坑）；`StatsManager.addColumnIfMissing` 的向前兼容迁移 | **P2** |

**不建议做的**：不要在 Forge 侧复刻 `SchedulerUtil` 的反射 Folia 垫层、`InventoryHolder` GUI、PAPI 占位符、原版 Scoreboard 侧边栏——这些在 DeltaNexus 已有等价且更合适的实现（ModularUI / HUD 自绘 / InfiniVerse 动态维度 / JSON 配置）。

## 11. 关键源码位置

路径前缀：`.lib/_extract/_src/raidcore/online/warz/warzraidcore/`

**状态机 / 时间轴**：`model/RaidState.java:6-14`（8 态）、`model/ParticipantState.java:6-15`（9 态）、`model/RaidSession.java:58-61`（`setState` 重置 `stateChangedAt`）、`model/RaidSession.java:156-163`（`isFinishedForAllPlayers`，`SPECTATING` 不算未结束）、`manager/RaidManager.java:1861-1869`（`changeState` 唯一出口 + 事件）、`manager/RaidManager.java:826-897`（`processSession` 每秒分发）、`manager/RaidManager.java:753-775`（`getTimeLeft` 按状态取基数）、`manager/RaidManager.java:899-919`（`evaluateQueue`）、`manager/RaidManager.java:1261-1303`（`beginCountdown`/`startSession`）、`manager/RaidManager.java:1709-1731`（`playCountdownCues`/`playGraceCues`）

**入队 / 匹配**：`manager/RaidManager.java:222-337`（`joinQueue` 19 步）、`:947-972`（`findJoinableSession`/`createSession`）、`:992-1004`（`getActiveInstanceLimit`，`max-instances` × `require-template-copy`）、`:1006-1028`（`resolveEntryValue`/`resolveValueBand`）、`:1030-1047`（`isTeamSizeBalanced`）、`:1915-1960`（`resolveEntrants`/`resolveTeamInfo`）、`model/RaidArena.java` 内嵌 `ValueBand`（`"档位ID|最低-最高"`）

**出生 / 刷怪**：`manager/RaidManager.java:1962-2009`（`allocateSpawnLocations` + `resolveGroupedSpawn`）、`model/SpawnStrategy.java:6-9`、`model/MobSpawnPoint.java:18-30`（12 字段）、`manager/MobSpawnManager.java:39-72`（三重门禁 + 节流）、`:117-135`（`canTrigger`）、`:137-153`（`findNearbyParticipants` 水平距离）、`:167-173`（`applySpawnOffset` 60°）

**撤离 / 结算**：`manager/RaidManager.java:461-533`（`extract` 12 步）、`:1733-1787`（读条进入/取消/完成）、`:1892-1905`（`findBuiltinExtractionRegion`）、`:1550-1588`（`markDead`，DEAD vs SPECTATING）、`:1607-1636`（`markForfeited`）、`:1429-1458`（`markInterrupted`）、`:1476-1518`（`endSession`/`cleanupSession`）、`:1638-1645`（`getDisconnectTimeoutAction` 旧键兼容）、`:1647-1707`（`recordKillIfValid`/`rewardMvp`）

**持久化 / 恢复**：`manager/RaidRecoveryManager.java:35-62`（`load` 失败降级不崩）、`:371-376`（4 表 2 索引 DDL）、`:386-424`（`reconcileInterruptedSessions`）、`:106-177`（`commitExtraction`/`completeExtraction` 两阶段）、`:322-344`（`claimPendingProcessing` 原子位）、`:550-568`（`recoveryResult`）、`:590-601`（`pruneSettlements`）、`manager/RaidManager.java:2213-2261`（`recoverPendingPlayer`）、`:2198-2211`（`resetRecoveredSessions`）、`manager/StatsManager.java:298`（`player_stats` DDL）、`:399-406`（`addColumnIfMissing`）、`manager/PlayerRaidStats.java:9-22`（13 维度）

**复位**：`model/ResetStrategy.java:6-9`、`manager/RaidManager.java:1236-1259`（`runResetActions`）、`:2011-2034`（`prepareInstanceWorld`）、`:2036-2080`（`cleanupInstanceWorld` 三重校验）、`:2396-2417`（`copyTemplateWorld` 跳过 `uid.dat`/`session.lock`）

**GUI / HUD**：`gui/RaidGuiHolder.java:13-70`（`InventoryHolder`，5 种 `Type` + 两张槽位映射）、`gui/GuiManager.java:176-209`（`onClick` 分派）、`:370-404`（`runGuiActions`/`clickKey`）、`manager/RaidManager.java:782-810`（`placeholders()` 24 键，四端同源）、`:1789-1859`（`updateHud`/`updateBossBar`/`resolveProgress`）、`:2339-2394`（`sendActionBar`/`sendTitle` 含回调二次校验）、`manager/RaidScoreboardManager.java:58-64`（Folia 禁用计分板）、`manager/RaidManager.java:2474-2478`（`ActionBarKind`）

**联动 / API**：`hook/HookManager.java:137`（`isHooked` 唯一门禁）、`:650-668`（三段式中文诊断）、`:781-822`（反射调用）、`api/event/RaidEvent.java:13-27`（基类，**无 `Cancellable`**）、`api/RaidService.java` + `api/WarZRaidAPI.java`、`papi/RaidPlaceholderExpansion.java`（24 + 2 全局键）

**运维**：`manager/RaidManager.java:1053-1147`（维护窗口三段式）、`:1100-1115`（`secondsUntilNextRestart`）、`:1149-1197`（`isArenaScheduleOpen`）、`:1215-1234`（`isArenaRotationOpen`）、`manager/DiagnosticsManager.java:27-66`（10 条中文警告）、`:68-80`（`cleanupRuntime`/`summarizeQueue`）、`util/SchedulerUtil.java:23-130`（Folia 反射垫层）、`WarZRaidCore.java:71-133`（`onEnable` 装配）、`:135-164`（`onDisable` 停机）、`listener/PlayerListener.java:51-116`（6 个监听入口：`onDeath`:52 / `onFriendlyFire`:57 / `onQuit`:80 / `onJoin`:85 / `onRespawn`:106 / `onMove`:111）

**配置 / 文本**：`config.yml`（318 行）、`arenas/default.yml`（536 行）、`gui.yml`（393 行）、`messages.yml`（556 行）、`sounds.yml`、`model/RaidArena.java:93-227`（`fromConfig` 默认值 + `parseEnum`）、`model/LocationData.java:36` + `model/CuboidRegion.java:36`（坐标/区域解析）
