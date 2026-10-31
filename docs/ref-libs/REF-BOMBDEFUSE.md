# WarZBombDefuse 1.2.2 分析（参考库）

> 一句话定位：Bukkit/Paper/Purpur/Folia 服务端上的**CS 风格爆破模式（Defuse）**完整对局插件——竞技场配置 + 等待/倒计时/冻结/进行中/回合结束/比赛结束六态状态机 + C4 安放拆除进度条 + 回合经济与 GUI 商店 + 计分板/BossBar/ActionBar 可视化，用一套 `SchedulerAdapter` 抽象同时跑在 Bukkit 与 Folia 上。

## 0. 事实卡

| 项 | 值 |
| --- | --- |
| 原始 jar | `.lib/WarZBombDefuse-1.2.2.jar`（168,802 B） |
| 解包配置 | `.lib/_extract/WarZBombDefuse-1.2.2/`（`config.yml` 280 行 / `arenas.yml` 59 / `shop.yml` 225 / `messages.yml` 118 / `sounds.yml` 33 / `plugin.yml` 61，共 776 行，全部带作者中文注释） |
| 反编译源码 | `.lib/_extract/_src/bombdefuse/com/warz/bombdefuse/`（CFR 0.152，可读） |
| 平台 / 版本 | Paper 系 1.20+（`plugin.yml` `api-version: "1.20"`）/ `folia-supported: true` / Java 17 目标 |
| 自研类数 / 总行数 | 50 个 `.java` / 7406 行（最大 `arena/ArenaSession.java` 1776 行、`shop/ShopManager.java` 1415 行） |
| 依赖方式 | soft：`TacZSpigotBridge`、`PlaceholderAPI`、`Multiverse-Core`、`My_Worlds`（`plugin.yml:28-32`；全部运行时探测，无编译期依赖） |
| 许可 | 闭源商业插件（反编译仅供内部参考，勿分发） |

`plugin.yml` 要点：主命令 `/wbd`（别名 `csgo`、`defuse`）；权限 `warzbombdefuse.use`(true)、`warzbombdefuse.admin`(op)、`warzbombdefuse.teamselect`(true)、`warzbombdefuse.shop.*`(op)。

## 1. 它解决什么问题（设计意图）

它把"CS 爆破局"这一整套玩法协议落成一个**自洽的竞技场状态机**，服主只需配坐标：

1. **一局 = 若干回合**：先到 `rounds-to-win` 者胜，中途按 `side-switch-round` 换边。
2. **回合内两种胜利路径**：T 方安放 C4 并让它炸，或 CT 方拆除它；以及传统的"全歼对方""时间耗尽"。
3. **安放/拆除不是瞬发**：靠"站桩进度条"给对手留出反应窗口（默认安 4 秒、拆 10 秒、带拆弹器 5 秒），移动/换手/切快捷栏/丢物品/死亡任一发生即中断。
4. **回合经济**：起始 800，胜方 3250、败方 1400 起并按连败递增（上限 3400），击杀/安包/拆包各 300，钱只能花在购买时间 + 购买区内的 GUI 商店。
5. **平台中立**：同一份对局逻辑通过 `SchedulerAdapter` 同时跑在 Bukkit 主线程模型与 Folia 区域线程模型上。

它**不做**的事：不内置枪械逻辑（枪械交给 TACZ 等外部插件，见 §7）、不持久化任何玩家数据（见 §8）、不做加时赛（源码确证，无 overtime 代码路径）。

## 2. 架构分层

| 包 | 职责 |
| --- | --- |
| `com.warz.bombdefuse` | `WarZBombDefusePlugin`（`JavaPlugin`）：装配全部服务、探测软依赖、注册命令与监听器、启动横幅 |
| `arena` | 对局核心：`ArenaManager`（竞技场注册表与重载）、`ArenaSession`（**单个竞技场 = 一个 session，全部状态机/回合/经济/炸弹/观战逻辑都在这里**）、`BombState`、`ProgressAction`、`PlayerRecord`、`PlayerSnapshot`、`RoundRules` |
| `model` | 纯数据/枚举：`GameState`、`RoundEndReason`、`Team`、`JoinMode`、`BombSite`、`Boundary`、`ItemSpec` |
| `config` | `ConfigManager`（`config.yml` + `arenas.yml` 读写）、`PluginSettings`（纯 public 字段配置对象）、`MessageService`、`SoundService`、`ArenaConfig` |
| `command` | `WbdCommand`：`/wbd` 全部子命令（含 `/wbd setup` 坐标向导）与 tab 补全 |
| `listener` | `GameListener`：唯一的 Bukkit 事件入口（交互/伤害/移动/掉落/拾取/背包/饥饿/退出） |
| `shop` | `ShopItem`（商品模型）、`ShopManager`（购买校验 + 分页 GUI + **内置 GUI 商店编辑器**，写回 `shop.yml`） |
| `scoreboard` | `ScoreboardService`：侧边栏计分板 + 队友名牌 |
| `placeholder` | `WbdPlaceholderExpansion`：`%wbd_*%` 7 个变量 |
| `scheduler` | `SchedulerAdapter` 接口 + `BukkitSchedulerAdapter` / `FoliaSchedulerAdapter` + `SchedulerFactory` + `TaskHandle` |
| `tacz` | `TacZBridgeListener`：纯反射挂 TACZ 的枪伤前置事件 |
| `util` | `ItemUtil`（PDC 物品标记）、`ActionBars`、`LocationUtil`、`Text`、`TimeText` |
| `api` | 13 个对局事件（2 个可取消），对外扩展面 |

调用链（一次成功的 T 方安包，全部在一个 `ArenaSession` 内）：

```
GameListener.onInteract (右手 c4)            listener/GameListener.java:88-100
  └─ ArenaSession.tryPlant(player)           arena/ArenaSession.java:304
      ├─ 校验：T / alive / LIVE / !planted / 无进行中进度 / 主手 c4 marker / nearestBombSite 在 siteRadius 内
      ├─ WbdBombPlantStartEvent（可取消）     api/WbdBombPlantStartEvent.java
      └─ progress.put(uuid, new ProgressAction(PLANT, …, plantTicks=80, bossBar))

ArenaSession.tick（每 tick）                 arena/ArenaSession.java:554
  └─ tickProgress()                          :708
      └─ scheduler.runEntity(player, tickProgressAction(action))   :714
          ├─ hasMoved() / hasSwitchedItem() → cancelProgress("interrupted")
          ├─ action.addTick(); bossBar.setProgress(); ActionBars.send(actions.plant)
          └─ elapsed >= total → completeProgress()   :747
                └─ completePlant(action)             :753
                    ├─ runRegion 生成 ItemDisplay(planted_c4) + TextDisplay("C4 45")
                    ├─ bomb.plant(siteId, loc, 900t)
                    ├─ addMoney(300); roundTicksRemaining = bombTimerTicks
                    ├─ broadcast game.bomb-planted; sounds bomb-planted
                    └─ WbdBombPlantCompleteEvent
```

## 3. 数据结构（配置 + 内存模型）

### 3.1 `config.yml` → `PluginSettings`（`config/ConfigManager.java:234-300`；`seconds(s)` = `Math.max(1,s)*20`，`:326-328`）

| 键 | 类型 | 默认 | 语义 / 单位 |
| --- | --- | --- | --- |
| `settings.countdown-seconds` | int | 15 | 等待大厅凑够人后的倒计时，秒（→300 tick） |
| `settings.freeze-seconds` | int | 8 | 回合开始冻结期（FREEZE），秒；**此阶段可购买、可动（X/Z 锁死）** |
| `settings.round-seconds` | int | 120 | 回合常规时长，秒；**安包后被 C4 计时器覆盖** |
| `settings.round-end-seconds` | int | 8 | ROUND_END 展示时长，秒 |
| `settings.match-end-seconds` | int | 12 | MATCH_END 展示时长，秒 |
| `settings.rounds-to-win` | int | 8 | 先到 N 回合胜场即赢整场 |
| `settings.side-switch-round` | int | 6 | 第 N 回合后换边（默认第 7 回合开始前）；`<=0` 关闭 |
| `settings.buy-seconds` | int | 30 | LIVE 开局后仍可购买的秒数；FREEZE 全程可买 |
| `settings.spectator-boundary-check-ticks` | int | 20 | 观战者越界拉回检测频率，tick |
| `settings.queued-spectator-reminder-seconds` | int | 5 | "下回合参战"提醒间隔，秒 |
| `settings.scoreboard-update-ticks` | int | 20 | 计分板刷新间隔，tick |
| `settings.teammate-marker-ticks` / `-range` | int / double | 20 / 96.0 | 队友粒子标记刷新 tick / 生效半径（格） |
| `settings.teammate-name-tag-enabled` / `-prefix` | bool / str | true / `"&a[队友] &f"` | 队友名牌（计分板 team prefix） |
| `settings.cancel-friendly-fire` | bool | true | 同队伤害取消（含 TACZ 桥接） |
| `settings.broadcast-join-to-server` | bool | true | 加入时全服广播 |
| `settings.clear-glowing-effect` | bool | true | 回合前清发光 |
| `settings.manage-game-mode` | bool | true | 是否接管 gamemode |
| `settings.lobby/round/spectator-game-mode` | enum | SURVIVAL / SURVIVAL / SPECTATOR | `KEEP\|NONE\|CURRENT` → null = 不接管（`:330-345`） |
| `settings.restore-inventory-on-leave` / `restore-location-on-leave` | bool | true / true | 离场还原快照 |
| `settings.restore-location-on-reload` | bool | false | **重载时是否把玩家传回原位**（默认不传，留在原地） |
| `settings.preserve-survivor-inventory` | bool | true | 回合间存活者保留背包 |
| `settings.clear-survivor-inventory-on-side-switch` | bool | true | 换边回合清背包 |
| `settings.auto-restart-after-match` / `auto-leave-after-match` | bool | false / true | 整场结束后自动连战 / 自动离场 |
| `settings.player-max-health` | double | 20.0 | 回合开始把 `GENERIC_MAX_HEALTH` baseValue 设为此值并满血 |
| `bomb.plant-seconds` | int | 4 | **安包进度条时长**，秒（→80 tick） |
| `bomb.defuse-seconds` | int | 10 | **拆包时长（无拆弹器）**，秒（→200 tick） |
| `bomb.defuse-kit-seconds` | int | 5 | **拆包时长（有拆弹器）**，秒（→100 tick） |
| `bomb.timer-seconds` | int | 45 | **C4 倒计时**，秒（→900 tick，直接覆盖 `roundTicksRemaining`） |
| `bomb.explosion-damage-enabled` | bool | **false** | 爆炸是否造成伤害（默认关） |
| `bomb.explosion-radius` / `-max-damage` | double | 6.0 / 20.0 | 爆炸半径（格）/ 中心最大伤害 |
| `bomb.site-radius` | double | 4.0 | 判定"站在炸弹点内可安包"的半径，格 |
| `bomb.interact-radius` | double | 2.5 | 拆包需距 C4 的半径，格；**也是进度中断的距离阈值** |
| `bomb.c4-slot` | int | 4 | C4 发放槽位；`-1` = 找空位 |
| `bomb.keep-c4-with-carrier` | bool | true | C4 是否强制留在携带者身上（防配装清包丢 C4） |
| `bomb.allow-c4-drop-to-teammates` | bool | true | T 方能否丢 C4 给队友 |
| `bomb.c4-restore-check-ticks` | int | 10 | C4 丢失检查间隔，tick |
| `bomb.c4-item` | section | SLIME_BALL / `"&cC4 炸弹"` / cmd 0 / lore `"&7在 A 点或 B 点安放。"` | C4 物品外观 |
| `bomb.defuse-kit-item` | section | SHEARS / `"&b拆弹器"` | 拆弹器外观（`hasDefuseKit` 也按 material 兜底判） |
| `money.start` / `max` | int | 800 / 16000 | 初始钱 / 上限 |
| `money.kill` / `bomb-plant` / `bomb-defuse` | int | 300 / 300 / 300 | 击杀 / 安包 / 拆包奖励 |
| `money.round-win` | int | 3250 | 胜方每人每回合 |
| `money.round-lose-base` / `-step` / `-max` | int | 1400 / 500 / 3400 | 败方基础 + 每多一连败 +500，封顶 3400 |
| `display.bossbar-color-plant` / `-defuse` | enum | RED / BLUE | 安/拆 BossBar 颜色 |
| `display.bossbar-style` | enum | SEGMENTED_10 | BossBar 样式 |
| `display.teammate-marker-particle` | enum | REDSTONE | 队友标记粒子 |
| `display.t-color` / `ct-color` | enum | RED / AQUA | 队伍配色 |
| `scoreboard.title` | str | `"&6WBD &7| &f爆破模式"` | 计分板标题（`config.yml:246`） |
| `scoreboard.lines` | list | 14 行（`config.yml:266-279`） | 计分板内容，**最多 15 行**，超出忽略 |

### 3.2 `arenas.yml` → `ArenaConfig`（`config/ArenaConfig.java`；解析 `config/ConfigManager.java:169-221`）

| 键 | 类型 | 默认 | 语义 |
| --- | --- | --- | --- |
| `arenas.<id>.enabled` | bool | false | 启用开关；`/wbd enable` 前会校验 `isValid()` |
| `arenas.<id>.name` | str | = id | 显示名 |
| `min-players` / `max-players` | int | 2 / 10 | 开局最小人数 / 上限（**不含纯观战**）；setter 夹 `max(1,..)` / `max(2,..)` |
| `lobby` | Location 串 | — | 等待大厅点，格式 `world,x,y,z,yaw,pitch` |
| `boundary.world` / `boundary.min` / `boundary.max` | str / `x,y,z` / `x,y,z` | — | 场地边界（观战者越界拉回）；构造时自动 min/max 归一（`model/Boundary.java:26-31`） |
| `t-spawns` / `ct-spawns` | list\<Location\> | — | 出生点列表，按回合与玩家序号轮转 |
| `buy-zones.t` / `buy-zones.ct` | list\<str\> | — | 购买区，元素 `world,x,y,z,yaw,pitch,radius`（≥7 段，radius 默认 6.0）；**留空 = 全场可买** |
| `bomb-sites.<ID>` | Location 串 | — | 炸弹点，键自动 `toUpperCase`（示例 A/B） |
| `fireworks` | list\<Location\> | [] | 回合胜利烟花位置 |

`ArenaConfig.isValid()`（`config/ArenaConfig.java:40-42`）= lobby + boundary + T/CT 出生点非空 + bombSites 非空，**四项全需满足**。

### 3.3 内存模型

- `model/BombSite.java:11-27`：`id` + `Location location` —— **炸弹点是一个单点坐标，不是区域**；"在点内"由 `site-radius` 半径判定（`nearestBombSite`，`arena/ArenaSession.java:1445`）。
- `model/Boundary.java:15-50`：`world, minX/Y/Z, maxX/Y/Z`；`contains()` 需世界同名 + 6 轴闭区间（`:34-39`）；`clamp()` 向内缩 x/z ±0.5、y +1/-1（`:46-48`）。
- `arena/PlayerRecord.java:9-27`：`uuid, name, team, alive, queuedForNextRound, money, kills, deaths, plants, defuses`（构造时 `alive=false`、`queued=team.isPlaying()`）。
- `arena/PlayerSnapshot.java:23-84`：进场快照 —— inventory contents/armor/offHand、gameMode、health、maxHealth（`Attribute.GENERIC_MAX_HEALTH` baseValue）、food、exp、level、location、activePotionEffects；`restore(player, restoreGameMode, restoreLocation)` 先清药水再全量还原。
- `arena/BombState.java:17-99`：`planted, siteId, location, ticksRemaining, itemDisplay(ItemDisplay), textDisplay(TextDisplay)`；`plant()` 设 `Display.Billboard.CENTER`；`updateDisplay()` 文本 `"C4 " + ticksRemaining/20`（`:97`）。
- `arena/ProgressAction.java:17-79`：`type(PLANT|DEFUSE), player, startLocation, startItem(clone), siteId, totalTicks, elapsedTicks, bossBar`；`progress()` = `clamp(elapsed/total)`。
- `arena/RoundRules.RoundResult`：`hasWinner()/getWinner()/getReason()`。
- `ArenaSession` 状态字段：`state`、`stateTicksRemaining`、`roundTicksRemaining`、`roundNumber`、`score EnumMap<Team,Integer>`、`tLossStreak/ctLossStreak`、`progress Map<UUID,ProgressAction>`、`roundPurchaseCounts`、`spectators`、`roundSpawnTargets`、`currentBombCarrier`、`roundEndingLocked`、`postMatchPaused`、`invalidSetupPaused`、`bombGeneration`。

## 4. 主流程 / 状态机

### 4.0 四个核心枚举（逐字）

| 枚举 | 取值 | 说明 |
| --- | --- | --- |
| `model/GameState.java:6-12` | `WAITING, COUNTDOWN, FREEZE, LIVE, ROUND_END, MATCH_END` | 竞技场六态；**炸弹安放/拆除不占状态位** |
| `model/RoundEndReason.java:6-12` | `BOMB_EXPLODED, BOMB_DEFUSED, T_ELIMINATED, CT_ELIMINATED, TIME_EXPIRED, ADMIN` | 回合结束原因；`ADMIN` 实际被复用为"玩家退出致某队空" |
| `model/Team.java:6-9` | `T, CT, SPECTATOR` | `isPlaying()` = `T \|\| CT`（`:12`）；`opposite()`（`:16`）；`fromInput` 认 `T\|TERRORIST\|RED`、`CT\|COUNTERTERRORIST\|BLUE`、`SPEC\|SPECTATE\|SPECTATOR`（`:26-41`） |
| `model/JoinMode.java:6-11` | `AUTO, RANDOM, T, CT, SPECTATE` | `fromInput` 空串→AUTO、`"SPECTATOR"`→SPECTATE、其它非法值→AUTO（`:14-28`） |

`arena/ProgressAction.Type`（`arena/ProgressAction.java:81-84`）只有两个值：`PLANT, DEFUSE` —— 进度条复用同一套结构。

### 4.1 状态枚举与转移

`model/GameState.java:6-12`：`WAITING, COUNTDOWN, FREEZE, LIVE, ROUND_END, MATCH_END`。
**注意：没有独立的"炸弹已安放 / 已拆除"状态**——炸弹是 LIVE 内部子状态（`BombState.planted`），`RoundEndReason` 才区分两种结束原因。

| 状态 | 进入动作 | 谁在 tick | 转移条件 |
| --- | --- | --- | --- |
| `WAITING` | `resetToWaiting()`（`arena/ArenaSession.java:916-938`）：清 progress/限购/观战/出生点表，逐人 `prepareLobbyPlayer` | `tickWaiting()`:597 | `tryStartCountdown()` 成功 → `startCountdown()`:609（`stateTicksRemaining = countdownTicks`） |
| `COUNTDOWN` | 每秒广播 `game.countdown` + 播 `countdown` 音 | `tickCountdown()`:614 | 归零 → `startRound()`:630 |
| `FREEZE` | `startRound()`：`++roundNumber`、`roundTicksRemaining=roundTicks`、`resetBomb()`、清 progress/限购、`rotateSidesIfNeeded()`、`prepareRoundPlayers()`、广播 `game.round-start`、`WbdRoundStartEvent` | `tickFreeze()`:658 | `stateTicksRemaining<=0` → `state = LIVE`（无其它副作用） |
| `LIVE` | — | `tickLive()`:665 | 炸弹已安放：C4 倒计时归零 → `detonateBomb()`:826；未安放：`roundTicksRemaining` 归零或 `RoundRules` 判定有胜方 → `endRound()`:801 |
| `ROUND_END` | `endRound(winner, reason)`：锁 `roundEndingLocked`、全员 `cancelProgress("round_end")`、`resetBomb()`、加分、`rewardTeams()`、`stateTicksRemaining = roundEndTicks`、广播胜负、放烟花、`WbdRoundEndEvent` | `tickRoundEnd()`:688 | 归零后：`score>=roundsToWin` → `endMatch()`；否则 `startRound()` |
| `MATCH_END` | `endMatch(winner)`：广播 `game.match-win` + 比赛总结（MVP） | `tickMatchEnd()`:701 | 归零 → `resetMatch()`:873 |

`resetMatch()`（`:873-893`）：`!autoRestartAfterMatch && autoLeaveAfterMatch` → `leavePlayersAfterMatch()`（`:895`，广播 `game.match-auto-leave` 后逐个 `leave`）；否则 `clearMatchProgress()`（`:908`，round=0、比分与连败清零）+ 每人 `money = startMoney` + 重置 alive/queued/统计；`postMatchPaused = !autoRestartAfterMatch`；`resetToWaiting()`；autoRestart 时再 `tryStartCountdown()`，否则广播 `game.match-return-lobby`。

**调度结构**（`startTasks()`，`arena/ArenaSession.java:143-148`）：每个 `ArenaSession` 起三个 **global** 定时器，全部 `runGlobalTimer(runnable, 20L, period)`：

| 定时器 | 首次延迟 | 周期 | 内容 |
| --- | --- | --- | --- |
| `tickTask` | 20 tick | **1 tick** | `tick()` —— 状态机推进 + 进度条推进 |
| `scoreboardTask` | 20 tick | `max(1, scoreboard-update-ticks)` | `scoreboardService.updateAll()` |
| `markerTask` | 20 tick | `max(1, teammate-marker-ticks)` | `tickMarkers()` 队友粒子标记 |

`tick()`（`:554-595`）内部再按状态分派，并在 FREEZE/LIVE 追加 `tickC4CarrierRestore()`、在 FREEZE/LIVE/ROUND_END 追加 `enforceSpectatorState()`，最后统一 `tickQueuedSpectatorReminders()` + `tickProgress()`。

### 4.2 回合制参数

| 项 | 值 | 定位 |
| --- | --- | --- |
| 一局回合数 | 先到 `rounds-to-win`（默认 **8**）者胜；无总回合上限 | `tickRoundEnd()`，`arena/ArenaSession.java:688-699` |
| 半场交换 | `isSideSwitchRound()` = `sideSwitchRound>0 && roundNumber == sideSwitchRound+1`（默认**第 7 回合**开始前） | `rotateSidesIfNeeded()`:1235、`isSideSwitchRound()`:1252 |
| 换边做什么 | 全员 `T↔CT` 互换、`money` 重置为 `startMoney`、**比分 T/CT 数值互换** | `rotateSidesIfNeeded()`:1235-1250 |
| 比分累计 | `score.put(winner, score+1)` | `endRound()`:801-824 |
| 加时 | **无**（无 overtime 代码路径，源码确证） | — |
| 出生点轮转 | `offset = Math.floorMod(roundNumber-1, spawns.size())`，第 i 人取 `spawns[(offset+i) % size]` | `assignTeamRoundSpawns()`:1071-1083 |

`model/RoundEndReason.java:6-12` 全部取值与判定条件（`RoundRules.evaluate`，`arena/RoundRules.java:13-30`，**判定顺序即优先级**）：

| 顺序 | 条件 | 结果 |
| --- | --- | --- |
| 1 | `planted && ctAlive<=0 && !ctDefusing` | `(T, CT_ELIMINATED)` |
| 2 | `planted`（其余情况） | 无胜方 —— **已安放后不再因 T 全灭或时间到结束**，只等爆炸/拆除 |
| 3 | `!planted && ctAlive<=0` | `(T, CT_ELIMINATED)` |
| 4 | `tAlive<=0` | `(CT, T_ELIMINATED)` |
| 5 | `roundTicksRemaining<=0` | `(CT, TIME_EXPIRED)` |
| 6 | 其它 | 无胜方 |

`BOMB_EXPLODED` 由 `detonateBomb()` 直接给出，`BOMB_DEFUSED` 由 `completeDefuse()` 给出，`ADMIN` 用于"某队 alive+queued 归零"（玩家退出，`leave()`:240-276）。

### 4.3 炸弹流程（`BombState` 子状态机）

```
[无 C4] --prepareRoundPlayers 随机选一名 T--> [携带]  (giveC4，按 c4-slot)
   │                                            │
   │  tryPlant 通过校验 → ProgressAction(PLANT, 80t)
   │                                            ↓
   │                                      [安放中] --中断--> [携带]（物品还原在手上）
   │                                            │ 80t 完成
   │                                            ↓
   │                                      [已安放] (BombState.plant, 900t, ItemDisplay+TextDisplay)
   │                                            │
   │                          ┌─────────────────┴──────────────────┐
   │                    900t 归零                            拆包 200t/100t 完成
   │                          ↓                                    ↓
   └──────────────────── [爆炸] endRound(T, BOMB_EXPLODED)   [已拆除] endRound(CT, BOMB_DEFUSED)
```

- **携带**：`prepareRoundPlayers()` 随机挑一名 T 作 `currentBombCarrier`；`giveC4()`（`:1657-1671`）按 `c4Slot` 放入（冲突则 addItem 或强塞）；`tickC4CarrierRestore()`（`:1547-1580`）在 `keepC4WithCarrier && !planted` 时每 `c4-restore-check-ticks`(10) 检查一次——携带者失效则 `assignC4ToAliveTerrorist(excluding)`（`:1673`）转移，有效但手上没 C4 则补发。
- **安放**：`tryPlant()`（`:304-326`）前置：T 队 / alive / `state==LIVE` / `!bomb.isPlanted()` / 无进行中进度 / 主手带 `c4` PDC marker / `nearestBombSite()` 在 `site-radius`(4.0) 内。创建 BossBar（`bossbar-color-plant` / `bossbar-style`，标题空）+ `ProgressAction(PLANT, loc.clone(), 主手物品 clone, siteId, plantTicks=80)`，播 `bomb-plant-start`。
- **拆除**：`tryDefuse()`（`:328-346`）前置：CT 队 / alive / LIVE / `bomb.isPlanted()` / 无进度 / 距 C4 ≤ `interact-radius`(2.5)。tick 数 = `hasDefuseKit() ? 100 : 200`（`:1457-1463` 判 `defuse_kit` marker 或 `defuseKitItem` 材质）。BossBar 用 `bossbar-color-defuse`。
- **安放完成** `completePlant()`（`:753-778`）：`location = site.getLocation().clone().add(0, 0.2, 0)`；`runRegion` 内 spawn `ITEM_DISPLAY`（带 `planted_c4` marker 的 c4 物品）+ `TEXT_DISPLAY`（`"C4 " + timer/20`，y+0.8）；`bomb.plant(siteId, loc, 900t, item, text)`；`currentBombCarrier=null`；清空主手；`record.addPlant()`；`addMoney(300)`；**`roundTicksRemaining = bombTimerTicks`（C4 计时器直接接管回合时钟）**；广播 `game.bomb-planted`(site) + 播 `bomb-planted`。
- **倒计时表现**：`tickLive()`（`:665-686`）在 `remaining<=200 || remaining%40==0` 时播 `bomb-beep`（即最后 10 秒每 2 秒一次 + 最后 10 秒每秒一次）。
- **爆炸**：`detonateBomb()`（`:826-846`）用 `bombDetonationScheduled` 去重；仅当 `explosion-damage-enabled && radius>0 && maxDamage>0` 才 `applyExplosionDamage()` 并 `runGlobalLater(2L)` 复查 `generation/state/planted` 后 `endRound(T, BOMB_EXPLODED)`；否则直接结算。
- **拆除完成** `completeDefuse()`（`:780-792`）：`!planted || roundEndingLocked` → return；`addDefuse()`；`addMoney(300)`；`endRound(CT, BOMB_DEFUSED)`。
- **多炸弹点**：`ArenaConfig.bombSites` 是 `LinkedHashMap<String,BombSite>`，可配 A/B/C 任意多个；安包时取**距离最近且在 `site-radius` 内**的点（`nearestBombSite()`:1445），不是"点在哪个区域"。
- **C4 掉落/拾取**：`GameListener.onDrop`（`:234-249`）对 `c4` marker 走 `handleC4Drop()`，成功则 `setPickupDelay(0)` + `setUnlimitedLifetime(true)` 并提示 `actions.c4-dropped`；`onPickup`/`onInventoryPickup` 走 `handleC4Pickup()`（失败发 `actions.c4-pickup-denied`）；`canTransferC4()`（`:1582-1585`）要求 `allow-c4-drop-to-teammates` + FREEZE|LIVE + T 队 alive + 非观战 + `!planted`。**CT、观战、死者、漏斗/容器都拿不到 C4**。

## 5. 关键算法

**① 进度条推进与中断（`tickProgressAction`，`arena/ArenaSession.java:714-741`）** —— 这是全插件最值得抄的一段：

```
progress 已被移除            → return
record==null / !alive / !online / state!=LIVE  → cancelProgress("invalid")
hasMoved() || hasSwitchedItem()               → cancelProgress("interrupted")
DEFUSE 且 (!planted || distance² > interactRadius²) → cancelProgress("distance")
action.addTick(); bossBar.setProgress(action.progress()); bossBar.setTitle("&c正在安放 C4" / "&b正在拆除 C4")
ActionBars.send(actions.plant|actions.defuse, {bar: progressBar(progress), seconds: ceil(ticksLeft/20)})
elapsedTicks >= totalTicks → completeProgress(action)
```

- **不需要持续按键、不需要潜行**：进度由 tick 自动推进，唯一的"参与"是站在原地不动物。
- **移动阈值**：`hasMoved()`（`:1430-1434`）= `distanceSquared > 0.09`，即**位移超过 0.3 格即取消**（含 y 轴）。
- **切手**：`hasSwitchedItem()`（`:1436-1443`）= 主手 `!startItem.isSimilar(current)`。
- **其它中断源**：切快捷栏（`GameListener.onHeld`:226-231 → `cancelProgress("held_item")`）、丢物品（`onDrop` → `"drop"`）、死亡（`eliminate()` → `"death"`）、回合结束（`endRound()` → `"round_end"`）。
- **进度条渲染** `progressBar(double)`（`:1473-1480`）：`filled = Math.round(progress*10)`，拼 10 个 `&a|`/`&7|` 后 `Text.color`。
- **中断的取消事件**：`cancelProgress()`（`:348`）会触发 `WbdBombPlantCancelEvent` / `WbdBombDefuseCancelEvent`（带 `reason` 字符串）、播 `cancel` 音、发 `actions.cancelled`。

**② 爆炸伤害线性衰减**（`applyExplosionDamage()`，`:848-863`）：
`damage = explosionMaxDamage * max(0, 1 - distance/radius)`，跳过死者/观战/异世界/`distance²>radius²`；`>0` 才 `runEntity(player, () -> player.damage(damage))`。**不破坏方块**（无任何 block break 调用，源码确证）——所以"爆炸只炸人不炸地形"。

**③ 连败补偿经济**（`rewardTeams()`，`:1710-1725`）：
`loseMoney = Math.min(roundLoseMax, roundLoseBase + Math.max(0, lossStreak-1) * roundLoseStep)`；胜方每人 `roundWin`。默认曲线：首败 1400 → 1500 → 1900 → 2400 → 2900 → 封顶 3400。

**④ 金钱增减都走事件**（`:416-438`）：`addMoney` 夹 `[0, max]` 后触发 `WbdMoneyChangeEvent(player, arenaId, old, next, delta)`；`takeMoney` 余额不足返回 false，成功触发负数 delta。

**⑤ 购买时间窗**（`isBuyTime()`，`:412-414`）：`state==FREEZE || (state==LIVE && roundTicks - roundTicksRemaining <= buyTicks)`。
**⑥ 购买区判定**（`isInBuyZone()`，`:396-410`）：该队 `buy-zones` 为空时**返回 true（全场可买）**；否则任一 `BuyZone` 的 `distanceSquared <= radius*radius`。
**⑦ 每回合限购**：`canBuyShopItem()`/`recordShopPurchase()` 记在 `roundPurchaseCounts`，`startRound()` 清空。

**⑧ 传送的健壮性**（`teleportPlayer()`:1176-1199 + `verifyRoundTeleport()`:1151-1170）：优先 `player.teleportAsync(target)`，catch `IllegalStateException | LinkageError | UnsupportedOperationException` 回退同步 `teleport`；传送后 10 tick 复查 `isNear(current, expected, 9.0)`（3 格内），不达标 warning 并重试，**最多 3 次**。

**⑨ MVP 评分**（`mvpScore()`，`:1389`）：`max(0, kills*100 + defuses*80 + plants*60 - deaths*20)`；同分依次比 kills → defuses → plants → deaths 少者胜（`isBetterMvp()`:1371）。

**⑩ 观战越界拉回**（`enforceSpectatorBounds()`，`:1488-1505`）：每个 LIVE tick 对每个观战者 `runEntity`，不在 `Boundary.contains` 内则 `teleportPlayer(boundary.clamp(loc), "spectator-boundary")`。

## 6. 界面 / 交互

### 6.1 侧边栏计分板（`scoreboard/ScoreboardService.java`）

- 每人独立 scoreboard + objective `"wbd"`（`"dummy"`）+ `DisplaySlot.SIDEBAR`（`:50-57`）。
- 刷新：`scoreboardTask` 每 `scoreboard-update-ticks`(20) 调 `updateAll()`（`:64`），逐人 `runEntity`；**每次先 `resetScores` 清空全部 entry 再重画**（`:87-96`），避免行文本变动导致的闪烁/残行。
- 行数上限 `Math.min(15, lines.size())`（`:93`）；每行文本经 `unique(text, score)` 追加 `ChatColor.values()[abs(line)%len]` 后缀保证 entry 唯一（`:258-262`）；文本 trim 38 字符、标题 trim 64。
- 默认 14 行（`defaultLines()`，`:151-168`，与 `config.yml:266-279` 一致）：`&8&m----------------` / `&7地图 &f%arena%` / `&cT &f%t_score% &7| &bCT &f%ct_score%` / `&7状态 &f%state%` / `&7回合 &f%round% &8| &7时间 &f%round_time%` / `&7C4 &f%bomb_state% &8| &f%bomb_time%` / T 存活阵亡 / CT 存活阵亡 / 空行 / `&7金钱 &6$%money%` / `&7K/D &f%kills%&7/&f%deaths%` / `&7队伍 &f%team%` / `&a%spectator_status%` / 分隔线。
- **计分板占位符共 27 个**（`placeholders()`，`:170-200`，`grep -c 'values.put('` = 27）：`arena, id, state, state_raw, state_time, round, round_time, bomb_state, bomb_time, t_score, ct_score, t_alive, ct_alive, t_dead, ct_dead, players, min, max, buy_status, buy_time, team, money, kills, deaths, plants, defuses, spectator_status`。其中 `bomb_state` 输出"已安放/未安放"、`bomb_time` 未安放时输出 `--:--`、`buy_status` 输出"可购买/已关闭"、`spectator_status` 输出"下回合参战/观战中/空"。
- `stateName()` 中文映射（`:230-252`）：WAITING→等待、COUNTDOWN→倒计时、FREEZE→冻结、LIVE→进行中、ROUND_END→回合结束、MATCH_END→比赛结束。
- **队友名牌**：独立 scoreboard team `"wbd_teammates"`，`NAME_TAG_VISIBILITY=ALWAYS`，prefix = `teammate-name-tag-prefix`（trim 64），entries = 同队存活玩家名；变更后 `setScoreboard(main)` → `setScoreboard(board)` 强刷一次（`:99-137`）。

### 6.2 其它可视化

| 载体 | 内容 | 定位 |
| --- | --- | --- |
| BossBar | 安包/拆包进度条；颜色 RED/BLUE、样式 SEGMENTED_10、标题 `"&c正在安放 C4"` / `"&b正在拆除 C4"` | `arena/ArenaSession.java:734`、`config/ConfigManager.java` 的 `display.*` |
| ActionBar | 安/拆进度：`actions.plant` / `actions.defuse`（10 格 bar + 剩余秒）；`actions.next-round-queued`；`actions.c4-dropped`/`c4-pickup-denied` | `util/ActionBars.java`、`messages.yml` |
| 粒子 | 队友头顶标记（`display.teammate-marker-particle`，默认 REDSTONE）；按 `Particle.getDataType()` 分 DustOptions/DustTransition/Void/其它（兜底 `VILLAGER_HAPPY`） | `tickMarkers()`:1506、`spawnTeammateMarker()`:1698 |
| 实体显示 | C4 已安放：`ItemDisplay`（`planted_c4` marker）+ `TextDisplay`（`"C4 45"`） | `completePlant()`:753-778 |
| 烟花 | 回合胜利在 `arenas.<id>.fireworks` 各点生成 `BALL_LARGE` + trail 烟花 | `spawnFireworks()`:1727-1738 |
| 聊天 | `messages.yml` 全部文案（带 prefix） | `config/MessageService.java` |

**音效 9 键**（`sounds.yml`，逐字）：`countdown: BLOCK_NOTE_BLOCK_PLING`、`round-start: ENTITY_PLAYER_LEVELUP`、`bomb-plant-start: BLOCK_NOTE_BLOCK_HAT`、`bomb-planted: ENTITY_WITHER_SPAWN`、`bomb-beep: BLOCK_NOTE_BLOCK_HAT`、`bomb-defused: ENTITY_PLAYER_LEVELUP`、`bomb-explode: ENTITY_GENERIC_EXPLODE`、`buy: ENTITY_EXPERIENCE_ORB_PICKUP`、`cancel: BLOCK_NOTE_BLOCK_BASS`。`SoundService` 先试 `Sound.valueOf(大写)`，失败按字符串当自定义音效名播放，音量/音高 1.0f；留空 `""` 等于关闭。

### 6.3 商店 GUI（**唯一的 GUI 菜单**）

- 结构：`shop.size`（默认 54，clamp 9..54 且须 9 倍数，否则回退 54）、`shop.pages`（默认 3，clamp 1..99）；每页 `previous-slot 45 / info-slot 49 / next-slot 53`（注释：槽位已有商品时自动找空槽放翻页按钮）；商品按 `page` + `slot` 摆放。
- **打开商店的物品** `shop.open-item`：`material: EMERALD`、`name: "&a装备菜单"`、`slot: 8`（`shop.yml:23-30`）；代码默认名是 `"&a购买菜单"`（`shop/ShopManager.java:145`，配置文件优先）。每回合 `prepareRoundPlayer()` 会把它塞回背包（`giveRoundShopItem()`:1129）。
- 标题占位符：`%page%`、`%pages%`、`%team%`、`%team_name%`（`shop.yml:38` 注释）。公共 `shop.items` + `shop.team-shops.T/.CT`（同 ID 覆盖公共）。
- 每件商品 lore 自动追加 `&8ID: <id>`（`shop/ShopManager.java:226-240`）。
- **内置 GUI 编辑器**：`/wbd shopedit [T|CT]`，标题 `"&8[&6WBD&8] &f商店编辑器"`（`:86`）；编辑器内**拦截一切非普通点击**（shift、数字键、SWAP_OFFHAND、DOUBLE_CLICK、DROP、CONTROL_DROP、MIDDLE、CREATIVE、UNKNOWN、MOVE_TO_OTHER_INVENTORY、HOTBAR_MOVE_AND_READD、HOTBAR_SWAP、COLLECT_TO_CURSOR、DROP_*、CLONE_STACK），并用 1500ms 快照封锁 + 1200ms 提示节流（`actions.shop-editor-blocked`）；关界面即 `saveEditorInventory()`（`:559`）→ `buildShopYaml()`（`:600`，生成带中文注释的 `shop.yml`）→ `validateYaml()`（`:595`）→ `Files.writeString`（`:577`）→ `reload()` → 提示 `shop.editor-saved`(count)。

### 6.4 消息键（`messages.yml`，118 行）

`prefix`；`errors`: `no-permission / player-only / arena-not-found / arena-disabled / already-in-arena / not-in-arena / full / setup-usage`；`game`: `join / join-global / join-next-round / join-match-ending / join-spectator / leave / waiting / countdown / round-start / eliminated / bomb-planted / bomb-defused / bomb-exploded / t-win / ct-win / match-win / not-enough-teams / invalid-spawns / spawn-missing / match-return-lobby / match-auto-leave` + `match-summary.{header,map,score,mvp,mvp-stats,mvp-none,footer}`；`actions`: `shop-editor-blocked / next-round-queued / plant / defuse / cancelled / c4-dropped / c4-pickup-denied`；`shop`: `bought / no-money / limit-reached / wrong-team / not-buy-time / not-playing / not-in-zone / editor-open / editor-saved / editor-save-failed`。

## 7. 扩展与联动

### 7.1 事件 API（`api/`，13 个，全部 `extends Event` 且带 `static getHandlerList()`）

**可取消（仅 2 个）**：`WbdBombPlantStartEvent(Player, arenaId, siteId)`、`WbdBombDefuseStartEvent(Player, arenaId, siteId)` —— 外部插件可以 veto 安包/拆包开始。

不可取消：`WbdBombPlantCompleteEvent(Player, arenaId, siteId)`、`WbdBombDefuseCompleteEvent`(同)、`WbdBombPlantCancelEvent(Player, arenaId, siteId, String reason)`、`WbdBombDefuseCancelEvent`(同 + reason)、`WbdMoneyChangeEvent(Player, arenaId, int oldMoney, int newMoney, int delta)`、`WbdPlayerEliminatedEvent(Player victim, Player killer, String arenaId, Team victimTeam)`、`WbdPlayerJoinArenaEvent(Player, arenaId, Team)`、`WbdPlayerLeaveArenaEvent`(同)、`WbdRoundStartEvent(String arenaId, int round)`、`WbdRoundEndEvent(arenaId, round, Team winner, RoundEndReason reason, int tScore, int ctScore)`、`WbdMatchEndEvent(arenaId, Team winner, int tScore, int ctScore)`。

### 7.2 占位符（`placeholder/WbdPlaceholderExpansion.java`）

identifier `"wbd"`、`persist()=true`；非玩家或不在竞技场一律返回 `""`。**仅 7 个变量**（`:59-82`）：`%wbd_arena%`（竞技场 id）、`%wbd_team%`、`%wbd_money%`、`%wbd_round%`、`%wbd_t_alive%`、`%wbd_ct_alive%`、`%wbd_state%`（枚举名，非中文）；未匹配 `return null`。注意：**计分板的 27 个占位符不能用在 PlaceholderAPI 里**，两套是独立的。

### 7.3 TACZ 联动（`tacz/TacZBridgeListener.java`，161 行）

- **纯反射 + 运行时动态注册，无编译期依赖**：`registerDynamicListeners()`（`:40-46`）用 `classExists("com.tacz.bridge.spigot.api.event.TacZEntityHurtPreBridgeEvent")` 探测；命中才 `Bukkit.getPluginManager().registerEvent(eventClass, this, EventPriority.HIGHEST, (l,e)->handleHurtPre(e), plugin, true)`（`:59`）。
- **拦的是什么**：TACZ 枪械伤害**前置**事件（`TacZEntityHurtPreBridgeEvent`）。反射读 `getLogicalSide`（非 SERVER 直接 return）、`getHurtEntity`、`getAttacker`、`getBaseAmount`、`isHeadShot`、`getHeadshotMultiplier`；反射写 `setCancelled(boolean)`、`setBaseAmount(float)`。
- **处理逻辑**（`:66-112`）：受害者是 Player 且在竞技场内 → ①record 无效/已死/观战 → cancel + amount 0；②同队且 `cancel-friendly-fire` → cancel + amount 0（**枪伤友伤拦截**）；③`damage = baseAmount * (headshot ? max(0,multiplier) : 1)`（自己按头部倍率重算）；④若 `victim.health - damage <= 0` → cancel + amount 0 + `session.eliminate(victim, attacker)` —— **击杀归属与淘汰判定由插件接管，绝不让 TACZ 真把玩家打死**。
- **降级路径**：类不存在 → `ready=false`，启动横幅打印 `"TACZ桥接: 未检测到"`（`WarZBombDefusePlugin.java:122`）；注册抛异常只 `warning("TacZ 桥接监听器注册失败: ")`；`handleHurtPre` 外层 `catch (Exception) {}` 全吞，永不影响主流程。
- 同一套"血量将归零就自己接管"的模式也在普通 Bukkit 伤害里做了一遍：`GameListener.handleDamage`（`listener/GameListener.java:300-310`）`victim.getHealth() - event.getFinalDamage() <= 0` → cancel + `session.eliminate()`。

### 7.4 其它软依赖

`Multiverse-Core` / `My_Worlds` 仅用于"尽量等它们先加载世界，减少 `/reload` 后跨世界出生点解析失败"（`plugin.yml:25-27` 注释）；`util/LocationUtil` 在"世界不存在但目录存在"时会 `Bukkit.createWorld(new WorldCreator(name))` 兜底。

## 8. 运维与稳定性

**重载 = 清场。** `WarZBombDefusePlugin.reloadPlugin()`（`:77-83`）顺序：`configManager.reload → messages.reload → sounds.reload → shopManager.reload → arenaManager.reload()`；而 `ArenaManager.reload()`（`arena/ArenaManager.java:25-33`）是 `shutdown(restoreLocationOnReload)` + `sessions.clear()` + 逐竞技场 `new ArenaSession(...).startTasks()`。也就是说 **`/wbd reload` 会终止所有进行中的对局**，玩家按 `restore-location-on-reload`（默认 false）决定是否传回原位。这是它的运维短板（对比 `REF-EXTRACTION.md` §9.3 里同一条反面教材）。

**持久化**：全插件只有三处写盘 ——
1. `config/ConfigManager.java:50` `plugin.saveDefaultConfig()`（`config.yml` 缺失时落默认）；
2. `config/ConfigManager.java:317-323` `saveArenas()` → `arenasConfig.save(arenasFile)`（`/wbd setup` 后写 `arenas.yml`，catch IOException → warning `"无法保存 arenas.yml: "`）；
3. `shop/ShopManager.java:577` `Files.writeString`（GUI 编辑器保存 `shop.yml`，先 `validateYaml` 再写）。

**没有任何玩家数据持久化**：`money`/`kills`/`deaths`/`plants`/`defuses` 全在 `PlayerRecord` 内存里，服务器重启或 session 重建即清零；无 `SavedData`/数据库/存档文件。

**中断与退出**：
- 玩家退出：`GameListener.onQuit`（`:293-298`）→ `session.leave(player, true)`；`leave()`（`:240-276`）会转移 C4、清进度/观战/计分板、按 `restore-inventory-on-leave` 还原快照、触发 `WbdPlayerLeaveArenaEvent`；空场则 `resetEmptyArena()`；**某队 alive+queued 归零 → `endRound(另一队, ADMIN)`**。
- 比赛中加入：`alive=false` + 进 spectators + 发 `game.join-next-round` / `game.join-match-ending` + ActionBar `actions.next-round-queued`，等下一回合 `prepareRoundPlayer()` 复活。
- 配置不完整：`startRound()` 前置 `ensurePlayableTeams()`（`:1275`）失败 → `resetToWaiting()` + `game.not-enough-teams`；`hasConfiguredRoundSpawns()`（`:1142`）失败 → `invalidSetupPaused=true` + warning `"竞技场 <id> 无法开始：缺少 T 或 CT 出生点。请使用 /wbd setup <id> tspawn 和 /wbd setup <id> ctspawn 设置。"`。
- 观战兜底：`applySpectatorState()` + `verifySpectatorMode()`（5 tick 重试）+ 每 tick `enforceSpectatorState()`（仅在 `manage-game-mode` 时）+ 每 LIVE tick `enforceSpectatorBounds()`（越界 clamp 拉回）+ `spectatorEntryLocation(team)`（队伍出生点+1y → 炸弹点+2y → T/CT 出生点 → lobby）。
- 诊断：`settings.debug` 开关；启动横幅（`printStartupBanner()`:113-125）打印版本、作者 `Crazy_Jky`、平台（`Folia` / `Bukkit / Paper / Purpur`）、竞技场数、TACZ 桥接状态、PlaceholderAPI 状态、作者联系方式。
- **无崩服恢复**：没有事务/回滚；`PlayerSnapshot` 只在内存，崩服后玩家背包状态可能丢失。

## 9. 可借鉴 / 不建议照搬

### 9.1 平台特有，**不能**照搬（DeltaNexus 是 Forge 1.20.1 模组）

| 项 | 为什么不能抄 |
| --- | --- |
| `InventoryHolder` + `InventoryClickEvent` 商店 GUI 与 GUI 编辑器 | Forge 侧是 `AbstractContainerMenu`/`Screen`（我们已有 `ModularUI` 3.3.1 + `dn` 主题，见 AGENTS §3 第 16 条）。**"用 GUI 编辑配置并写回文件"这个产品思路可借，Bukkit API 不可借** |
| `PlaceholderAPI` 的 `PlaceholderExpansion` | Forge 无此概念；对应物是我们自己的 `S2C` 状态包 + 客户端 HUD |
| `Scoreboard`/`Team`/`BossBar`/`ActionBar` API | 全部是 Bukkit 服务端侧对象；Forge 侧对应 `BossEvent`/自定义 HUD 渲染（我们走 `BombHudOverlay`） |
| `SchedulerAdapter` + Folia `RegionizedServer` 探测 | Forge 单主线程模型，不需要；**但接口形状（`runGlobal/runRegion/runEntity/runAsync`）值得作为分层范例** |
| `Vault`/`money` 整数经济 + `%player%` 控制台命令发放商品 | 我们的 `BombEconomy` 是自建 `Map<UUID,Integer>`，商品是 `ShopEntry.Kind.ITEM/COMMAND` + `BombPayloadParser`，不需要 Vault |
| 纯反射挂 `TacZEntityHurtPreBridgeEvent`（Spigot 桥接插件） | Forge 侧我们有 TACZ 的编译期 jar（`libs/tacz-1.20.1-1.1.8-hotfix.jar`）与 `compat/` 软依赖层，直接用事件/API 比反射稳 |
| `Firework` / `Particle` / `ItemDisplay`/`TextDisplay` 生成 | 都是 Bukkit 实体 API；Forge 侧是 `FireworkRocketEntity`/`ParticleOptions`/`Display` 实体（语义近似但类型不同） |

### 9.2 平台无关，**可以直接借**

| 机制 | 定位 | 价值 |
| --- | --- | --- |
| **六态 `GameState` + 单一 `tick()` 分派** | `arena/ArenaSession.java:554-595` | 状态机集中在一处 `switch`，每个状态一个 `tickXxx`，转移全在状态末尾判定——比"事件驱动 + 分散定时器"好调试得多 |
| **`RoundRules.evaluate` 的判定优先级**（尤其"已安放后不因时间到/T 全灭结束"） | `arena/RoundRules.java:13-30` | 纯函数、无副作用、易单测；我们的 `BombRoundState.tick` 已同构，但**判定顺序值得逐条对齐** |
| **进度条"站桩"模型**（tick 累加 + 位移 >0.3 格中断 + 换手/切栏/丢弃/死亡中断 + 距离复查） | `tickProgressAction()`:714-741、`hasMoved()`:1430 | 我们 `BombService.MOVE_TOLERANCE_SQ=0.25`（0.5 格）已是同思路；可借"**每 tick 复查距离 + 阶段变化**"与"**中断原因字符串**"（便于日志与本地化） |
| **安包完成即用 C4 计时器覆盖回合时钟** | `completePlant()`:753-778 | 一个字段（`roundTicksRemaining = bombTimerTicks`）就让"回合剩余时间"与"C4 倒计时"合一，UI 只需读一个值 |
| **连败递增经济** | `rewardTeams()`:1710 | `min(max, base + (streak-1)*step)`，三参数就够，比"按经济差动态"简单可控 |
| **`money` 增减必发事件** | `addMoney()`:416 / `takeMoney()`:428 | 便于外部记账/成就/反作弊；我们 `BombEconomy.add` 目前无事件，可补 |
| **"血量将归零即接管"的伤害拦截** | `GameListener.handleDamage`:300-310 | 让插件掌控死亡时机（死亡 = 转观战 + 触发淘汰事件），而不是等原版死亡事件后补救 |
| **出生点按回合轮转** | `assignTeamRoundSpawns()`:1071 | `floorMod(roundNumber-1, n)` 偏移 + 玩家序号，天然打散；我们 `teleportToTeamSpawn` 用 `uuid.hashCode()` 固定选点（更稳定但少了变化） |
| **传送 + 10 tick 复查重试（最多 3 次）** | `verifyRoundTeleport()`:1151 | 传送失败（跨维度/区块未载）是真实痛点，这个"发出去再验一遍"的模式值得移植 |
| **MVP 评分公式** | `mvpScore()`:1389 | `kills*100 + defuses*80 + plants*60 - deaths*20`，无需复杂统计即可出结算榜 |
| **C4 防丢恢复循环** | `tickC4CarrierRestore()`:1547 | 针对"外部配装插件清空背包导致 C4 消失"的真实兼容问题，每 N tick 补发 |
| **GUI 编辑器写回配置** | `ShopManager.saveEditorInventory`:559 + `buildShopYaml`:600 | "可视化编辑 → 校验 → 写文件 → 重载"四步闭环，正是我们 W16 起 `ModularUI` 配置页要走的路 |

### 9.3 反面教材（别学）

| 问题 | 定位 | 教训 |
| --- | --- | --- |
| `/wbd reload` 无条件终止所有对局 | `ArenaManager.reload()`:25-33 | 重载要有"进行中的对局怎么办"策略（保留/暂停/提示后清） |
| 玩家数据零持久化 | 全插件无存档写入 | 经济/统计重启即清零，做不了赛季/榜单 |
| `ADMIN` 结束原因被用于"玩家退出导致某队空" | `leave()`:240-276 | 语义混用；应区分 `PLAYER_LEFT` 与管理员强制结束 |
| 安/拆 BossBar 标题硬编码中文 | `arena/ArenaSession.java:734` | 绕过了 `messages.yml`，服主改不了 |
| 无加时赛 | 无 overtime 代码 | 8:8 平局只能靠 `rounds-to-win` 提前锁死，玩法上缺一口气 |
| `saveArenas()` 吞 IOException 只 warning | `config/ConfigManager.java:317-323` | 写盘失败必须让管理员看见（我们已用"写后回读校验"规避） |
| `shop.yml` 编辑器直接 `Files.writeString`，无原子写/备份 | `ShopManager.java:577` | 崩服可能写出半截 YAML（先写临时文件再 move 更安全） |

## 10. 对我们的具体落点

我们的 `match/bomb/` 现状（`src/main/java/com/deltanexus/system/match/bomb/`，14 类 4848 行）：`BombCatalog`(439)、`BombDefinition`(1035)、`BombEconomy`(288)、`BombEvent`(172)、`BombItems`(66)、`BombMatchInstance`(806)、`BombPayloadParser`(166)、`BombPlantPoints`(126)、`BombPurchaseGuard`(119)、`BombRoundPhase`(46)、`BombRoundState`(438)、`BombService`(766)、`BombShopService`(321)、`BombTeam`(60)；配置 `match/bomb/*.json`（`example.json` 默认 `enabled=false`）；客户端 `client/bomb/ClientBombCommand`、`client/gui/BombHudOverlay`；网络 `C2SBombPlantPacket`/`C2SBombDefusePacket`（带 `boolean active`）/`C2SBombBuyPacket`/`S2CBombStatePacket`/`S2CBombShopPacket`。

**我们的状态机已对齐且更细**：`BombRoundPhase` = `WAITING, PREP, ROUND, BOMB_PLANTED, ROUND_END, MATCH_END`（序数即协议序号，禁止重排）——比 WarZ 多一个显式的 `BOMB_PLANTED`，WarZ 把已安放藏在 LIVE 里。**不要为了"像参考库"把它退化成 6 态。**

| 我们的模块 | 可借鉴点 | 优先级 |
| --- | --- | --- |
| `BombRoundState.evaluate/tick` 的胜负判定 | 逐条对齐 `RoundRules.evaluate`（`arena/RoundRules.java:13-30`）的**优先级顺序**，特别是"已安放后 T 全灭不算结束"与"CT 全灭但正在拆包时不算结束"（`ctDefusing` 这一条我们需确认是否已覆盖） | **高** |
| `BombService.tickDefuse` / `BombMatchInstance.defuseTick` | 借"**每 tick 复查距离 + 阶段**"（`tickProgressAction` 的 `distance` 分支）：我们目前只在 `tickDefuse` 查 `phase` 与 `moved()`，**缺"离炸弹太远"的显式取消原因**（`msg.dn.bomb.defuse.fail.*` 可加一条 `too_far`） | **高** |
| 进度中断原因本地化 | 借 WarZ 的 reason 字符串（`invalid/interrupted/distance/held_item/drop/death/round_end`）与对应 `WbdBomb*CancelEvent`：我们的 `PENDING.remove` 是静默的，**玩家不知道为什么失败**；建议给 `C2SBombPlantPacket`/`C2SBombDefusePacket` 的失败回一条带 reason 的 S2C 消息 | **高** |
| `BombService.requestPlant` 的 `PLANT_ZONE_RADIUS=5.0` | WarZ 用 `site-radius`(默认 4.0) 且支持**多炸弹点取最近**（`nearestBombSite`）。我们 `BombPlantPoints` 走 `SpawnerWorldStore` 点位组；若要支持 A/B 双点+就近判定，可借这个"多点到最近点"的语义 | 中 |
| 安包完成即覆盖回合时钟 | `completePlant()`:753-778 的 `roundTicksRemaining = bombTimerTicks`：我们 `BombRoundState.plant` 是 `phaseEndMs = now + fuseSeconds`，效果等价——**保持现写法**，但确认 HUD 显示的是 `fuseSecondsLeft` 而非回合剩余 | 中 |
| `BombEconomy` | 借"连败递增"（`rewardTeams()`:1710）与"金额变更必发事件"（`WbdMoneyChangeEvent`）。我们 `BombEconomy.resetRound` 只发 `round_base` 底薪，**没有胜负方差异化奖励**——这是玩法缺口 | 中 |
| `BombPurchaseGuard` | 我们的校验序（SHOP_DISABLED → DISABLED_ENTRY → UNKNOWN → PHASE → NO_MONEY → LIMIT）与 WarZ（not-playing → wrong-team → permission → not-buy-time → not-in-zone → limit → no-money）**顺序不同**；WarZ 把 `permission` 放在扣钱之前、`limit` 放在 `no-money` 之前，值得对齐（避免"钱不够但先报限购"） | 中 |
| `BombShopService` 的退款路径 | WarZ 没有退款概念（`takeMoney` 后发放失败不回滚）；**我们已有 `grant` 失败退款 + 撤销限购计数，比参考库更稳，保持** | — |
| `BombService.syncState` | 我们每 20 tick 全量 `S2CBombStatePacket`；WarZ 的 BossBar/ActionBar 是**每 tick 逐人推送**。20 tick 足够，**不要**改成每 tick | 低 |
| `BombHudOverlay` | 借 WarZ 计分板的**信息分层**（比分/状态/时间/C4/存活/经济 6 组）与 `bomb_time` 未安放时 `--:--` 的占位习惯 | 低 |
| 观战越界拉回 / 传送重试 | 借 `enforceSpectatorBounds()`:1488 与 `verifyRoundTeleport()`:1151：我们的爆破局目前**没有"死亡观战者飞出场地"的兜底**，也没传送复查 | 中 |
| C4 防丢恢复 | 借 `tickC4CarrierRestore()`:1547：我们 `BombItems.C4` 是 `stacksTo(16)` 的普通物品，若外部配装/整理会丢；可加"每 N tick 检查携带者手上有没有 C4，没有就补" | 中 |
| 商品发放 | WarZ 用"控制台命令 + `%player%/%uuid%/%item%` 替换 + `command-repeat` 1..64"来发第三方枪械；我们 `ShopEntry.Kind.COMMAND` + `BombPayloadParser` 已是同类设计，**无需改** | — |
| 商店/配置 GUI | **不要**抄 Bukkit `InventoryHolder`；按 AGENTS §3 第 16 条用 `ModularUI` + `dn` 主题做 `BombDefinition` 编辑页，借 WarZ 的"编辑 → `validateYaml` → 写盘 → reload"四步闭环 | 中 |
| 重载策略 | **反面教材**：我们 `BombCatalog.reload()`（`BombCatalog.java:123`）只重建内存表、不影响运行中实例——**这一点比 WarZ 好，保持** | — |
| 加时赛 | WarZ 无。若我们要做（`winScore` 到 13 但 12:12 平），需自己设计，**参考库无此内容** | 低 |

## 11. 关键源码位置

源码根 `.lib/_extract/_src/bombdefuse/com/warz/bombdefuse/`，配置根 `.lib/_extract/WarZBombDefuse-1.2.2/`。

**入口与装配**
- `WarZBombDefusePlugin.java:46-68` — `onEnable`（SchedulerFactory → Config → Messages → Sounds → Shop → Arena → `reloadPlugin()` → GameListener → TacZ → PlaceholderAPI → 命令 → 横幅）；`:57-59` PlaceholderAPI 探测；`:70` `onDisable`；`:113-125` `printStartupBanner`（`:122` TACZ 状态、`:123` PAPI 状态）；`:77-83` `reloadPlugin`
- `arena/ArenaManager.java:25-33` `reload()`（shutdown 全部 session）；`:35` / `:39` `shutdown`；`:45` / `:49` `getSession`；`:60` `getSessions`；`:64` `refreshArena`
- `plugin.yml:1-61`（命令/权限/softdepend）；`config.yml`（`settings:8`、`bomb:133`、`money:198`、`display:226`、`scoreboard:245`）

**枚举与模型**
- `model/GameState.java:6-12`；`model/RoundEndReason.java:6-12`；`model/Team.java:6-9,12,16,26-41`；`model/JoinMode.java:6-11,14-28`
- `model/BombSite.java:11-27`；`model/Boundary.java:15-50`（`:26-31` 归一、`:34-39` `contains`、`:46-48` `clamp`）；`model/ItemSpec.java:13-28`
- `arena/PlayerRecord.java:9-27`；`arena/PlayerSnapshot.java:23-84`；`arena/BombState.java:17-99`（`:97` 文本）；`arena/ProgressAction.java:17-79`、`:81-84` Type；`arena/RoundRules.java:13-30`；`config/ArenaConfig.java:40-42, 121-123`

**状态机与回合（`arena/ArenaSession.java`）**
- `:143-148` `startTasks`（三个 global timer）；`:554-595` `tick()`；`:597` `tickWaiting`；`:609` `startCountdown`；`:614` `tickCountdown`；`:630-656` `startRound`；`:658` `tickFreeze`；`:665-686` `tickLive`；`:688-699` `tickRoundEnd`；`:701` `tickMatchEnd`
- `:794` `evaluateRoundEnd`；`:801-824` `endRound`；`:826-846` `detonateBomb`；`:848-863` `applyExplosionDamage`；`:873-893` `resetMatch`；`:895` `leavePlayersAfterMatch`；`:902` `resetEmptyArena`；`:908` `clearMatchProgress`；`:916-938` `resetToWaiting`；`:1235-1250` `rotateSidesIfNeeded`；`:1252` `isSideSwitchRound`；`:1275` `ensurePlayableTeams`
- `:1046` `prepareRoundPlayers`；`:1071-1083` `assignTeamRoundSpawns`；`:1085-1123` `prepareRoundPlayer`；`:1142` `hasConfiguredRoundSpawns`；`:1151-1170` `verifyRoundTeleport`；`:1176-1199` `teleportPlayer`
- `:174-234` `join`；`:240-276` `leave`；`:278-302` `eliminate`；`:1256-1273` `chooseTeam`

**炸弹与进度**
- `:304-326` `tryPlant`；`:328-346` `tryDefuse`；`:348` `cancelProgress`；`:708-712` `tickProgress`；`:714-741` `tickProgressAction`；`:747-752` `completeProgress`；`:753-778` `completePlant`；`:780-792` `completeDefuse`；`:1430-1434` `hasMoved`；`:1436-1443` `hasSwitchedItem`；`:1445` `nearestBombSite`；`:1457-1463` `hasDefuseKit`；`:1473-1480` `progressBar`；`:1547-1580` `tickC4CarrierRestore`；`:1582-1585` `canTransferC4`；`:1657-1671` `giveC4`；`:1673` `assignC4ToAliveTerrorist`；`:1740-1756` `resetBomb`
- `listener/GameListener.java:88-100`（交互）、`:170-185`（友伤）、`:208-223`（FREEZE 锁位）、`:226-231`（切手中断）、`:234-268`（C4 丢/拾）、`:286-290`（饥饿）、`:293-298`（退出）、`:300-321`（伤害接管）

**经济与商店**
- `arena/ArenaSession.java:396-410` `isInBuyZone`；`:412-414` `isBuyTime`；`:416-426` `addMoney`；`:428-438` `takeMoney`；`:440-452` 限购；`:506-515` `getBuyTicksRemaining`；`:1710-1725` `rewardTeams`
- `shop/ShopManager.java:86-89`（标题/marker 前缀）、`:121-150` `reload`、`:167-197` `loadItems`、`:199` `open`、`:287-355` `handleClick`、`:464` `blockEditorSnapshot`、`:501` `isUnsafeEditorClick`、`:559` `saveEditorInventory`、`:577` `Files.writeString`、`:595` `validateYaml`、`:600` `buildShopYaml`；`shop/ShopItem.java:16-33`
- `util/ItemUtil.java:99-101`（PDC `item_marker`）；marker 值 `c4`/`defuse_kit`/`shop_open`/`planted_c4`/`shop:<id>`/`shop_edit:<id>`/`shop_nav:<page|previous|next|info>`

**界面**
- `scoreboard/ScoreboardService.java:50-57` `create`、`:64` `updateAll`、`:87-96` 重画、`:99-137` 队友名牌、`:151-168` `defaultLines`、`:170-200` `placeholders`（27 个）、`:230-252` `stateName`、`:258-262` `unique`
- `placeholder/WbdPlaceholderExpansion.java:59-82`（7 个 `%wbd_*%`）
- `util/ActionBars.java`、`util/TimeText.java`、`util/LocationUtil.java`、`config/MessageService.java`、`config/SoundService.java`
- `tacz/TacZBridgeListener.java:40-46`（探测）、`:59`（动态注册）、`:66-112`（伤害处理）

**调度**
- `scheduler/SchedulerAdapter.java:14-33`；`scheduler/TaskHandle.java:6-10`；`scheduler/SchedulerFactory.java:18-23, 25-33`；`scheduler/BukkitSchedulerAdapter.java:52-74`；`scheduler/FoliaSchedulerAdapter.java:53-77, 80-89, 91-98, 105-108`

**事件**
- `api/WbdBombPlantStartEvent.java`、`api/WbdBombDefuseStartEvent.java`（仅这两个可取消）；其余 11 个同名类在 `api/` 下

**配置全文**
- `.lib/_extract/WarZBombDefuse-1.2.2/config.yml:1-280`（`settings:8-131`、`bomb:133-197`、`money:198-224`、`display:226-243`、`scoreboard:245-279`）
- `.lib/_extract/WarZBombDefuse-1.2.2/arenas.yml:1-59`；`shop.yml:1-225`；`messages.yml:1-118`；`sounds.yml:1-33`；`plugin.yml:1-61`
