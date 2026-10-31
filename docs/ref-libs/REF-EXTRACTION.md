# WarZExtraction 1.2.9 分析（参考库）

> 一句话定位：Bukkit/Paper/Folia 服务端的**撤离点（Extraction Point）**插件——在指定世界坐标区域内站桩倒计时，达标后判定"撤离成功"并执行命令；提供四种撤离点类型（普通 / 付费 / 物品 / 拉闸）与一套区域选区 + 向导 + GUI 管理工具。

## 0. 事实卡

| 项 | 值 |
| --- | --- |
| 原始 jar | `.lib/WarZExtraction-1.2.9.jar` |
| 解包配置 | `.lib/_extract/WarZExtraction-1.2.9/` |
| 反编译源码 | `.lib/_extract/_src/extraction/`（CFR 0.152） |
| 平台 / 版本 | Paper 1.13+（`plugin.yml` `api-version: 1.13`）/ Java 17 目标 / `folia-supported: true` |
| 自研类数 / 总行数 | 31 / 3731 |
| 依赖方式 | soft：`Vault`、`PlaceholderAPI`（`plugin.yml:7` 的 `softdepend`）；`MythicMobs` 未写进 `softdepend`，只在 `MythicMobsHook.init()` 里运行时探测（`hooks/MythicMobsHook.java:21-25`） |
| 许可 | 闭源商业插件（反编译仅供内部参考） |

`plugin.yml`（`.lib/_extract/WarZExtraction-1.2.9/plugin.yml:1-22`）要点：主命令 `/extract`（别名 `ext`、`extraction`），权限 `warze.admin`（`default: op`）管全部命令，`warze.use`（`default: true`）为玩家默认使用权限。

## 1. 它解决什么问题（设计意图）

搜打撤（Extraction Shooter）玩法需要一条"打够了就带东西跑"的出口。该插件把出口抽象成**带状态的区域**：

1. **区域判定**：`Cuboid` 立方体，玩家位置在盒内即"进入"。
2. **站桩计时**：进入后连续待满 `enter-delay` 秒才算撤离成功，中途离开即取消。
3. **准入条件**：不同子类实现不同门槛——无条件（NORMAL）、扣钱（PAID）、扣物品（ITEM）、需要先拉闸（SWITCH）。
4. **区域生命周期**：点本身有 `LOCKED / COUNTDOWN / OPEN / COOLDOWN` 四态，拉闸点会从"锁"走到"倒计时"再到"开放窗口"最后"冷却复位"。

插件不做"撤离后把玩家传送到哪里"这类业务，而是把结果交给 `commands` 列表（控制台执行）与三个 API 事件，由外部插件（如 WarZRaidCore）消费。

## 2. 架构分层

| 包 | 职责 |
| --- | --- |
| `com.warz.extraction` | `WarZExtraction`（JavaPlugin）：环境探测、调度器选择、hook 初始化、注册监听器与命令 |
| `api` | `ExtractionPoint`（抽象基类，含全部可配置字段与状态）、`ExtractionState`、`ExtractionType`、`event/*` 三个事件 |
| `core` | `ExtractionManager`（tick 主循环 + 随机组控制）、`SelectionManager`（选区/绑定开关的内存态）、`WizardManager`（聊天分步向导） |
| `core.impl` | `NormalExtractionPoint` / `PaidExtractionPoint` / `ItemExtractionPoint` / `SwitchExtractionPoint` |
| `config` | `ConfigManager`：每个点一个 `extractions/<id>.yml`，负责读写 |
| `compat` | `TaskScheduler` 接口 + `FoliaScheduler` / `SpigotScheduler` |
| `listener` | `AdminListener`（选区/绑开关）、`SwitchListener`（拉闸交互）、`GUIListener`（管理界面点击）、`WorldListener`（进出服/换世界 → 世界激活时间与自动复位） |
| `gui` | `ExtractionGUI`：54 格箱子列出全部点 |
| `hooks` | `VaultHook`（经济）、`MythicMobsHook`（自定义物品） |
| `utils` | `Cuboid`、`ConfigUpgradeUtils`（缺键补齐）、`MessageUtils`、`SoundUtils`、`VisualUtils`（Title/ActionBar/BossBar） |

调用链（一次成功的普通撤离）：

```
ExtractionManager.tick (每 10 tick)
  └─ checkPlayer(Player)            core/ExtractionManager.java:254
      └─ findContainingPoint(Location)  :402  → Cuboid.contains
      ├─ handleEnter(...)             :323   → ExtractionStartEvent（可取消）
      └─ handleStay(...)              :356   → 累计 elapsed >= enterDelay
            ├─ canExtract(player)
            ├─ ExtractionSuccessEvent
            ├─ point.onExtract(player)      → Title/音效/聊天
            └─ dispatchCommand(console, point.getCommands())
```

### 2.1 Folia 兼容：`TaskScheduler` 抽象（`compat/`）

`TaskScheduler` 是 **8 个方法的接口**（`compat/TaskScheduler.java:16-32`）：`runLater(Plugin,Runnable,long)`、`runLater(Plugin,Runnable,long,TimeUnit)`、`runTimer(Plugin,Runnable,long,long)`、`runAsync`、`runAtEntity`、`runAtLocation`、`runAtLocationLater`、`cancel(int)`。

探测方式（`WarZExtraction.java:53-62`）：`Class.forName("io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler")` 成功即 Folia（`:54-56`），`ClassNotFoundException` 则 Spigot/Paper（`:57-60`）；随后 `this.scheduler = this.isFolia ? new FoliaScheduler() : new SpigotScheduler()`（`:62`）。**用类存在性探测而非版本号字符串**，这是跨端最稳的做法。

| 方法 | `FoliaScheduler`（`compat/FoliaScheduler.java`） | `SpigotScheduler`（`compat/SpigotScheduler.java`） |
| --- | --- | --- |
| `runLater` | `Bukkit.getGlobalRegionScheduler().runDelayed`（`:22-24`） | `server.getScheduler().runTaskLater`（`:20-22`） |
| `runLater(TimeUnit)` | `unit.toSeconds(delay)*20L` 后同上（`:27-30`） | 同换算后转调本地 `runLater`（`:25-28`） |
| `runTimer` | `getGlobalRegionScheduler().runAtFixedRate`（`:33-35`，**全局区域**，不受单个区域卡死影响） | `runTaskTimer`（`:31-33`） |
| `runAsync` | `Bukkit.getAsyncScheduler().runNow`（`:38-40`） | `runTaskAsynchronously`（`:36-38`） |
| `runAtEntity` | `entity.getScheduler().run(plugin, t -> task.run(), null)`（`:43-45`，跟随实体所在区域） | `isPrimaryThread()` 为真直接 `task.run()`，否则 `runTask`（`:41-47`） |
| `runAtLocation` | `Bukkit.getRegionScheduler().run(plugin, location, ...)`（`:48-50`） | 同 `runAtEntity` 的主线程判断（`:50-56`） |
| `runAtLocationLater` | `getRegionScheduler().runDelayed(..., delayTicks)`（`:53-55`） | 退化为 `runLater(plugin, task, delayTicks)`（`:59-61`） |
| `cancel` | **空实现**（`:58-59`） | **空实现**（`:64-65`） |

要点：`cancel(int)` 两边都是空方法——**定时器一旦启动就无法取消**，只靠插件卸载时由服务端回收（这也是 `ExtractionManager` 只 `startTask()` 一次、重载靠 `clearAll()` 换数据的原因）。`runAtEntity` 在 Folia 上会随实体迁移区域自动重新调度，在 Spigot 上退化为"回主线程"，语义近似但不保证顺序。

## 3. 数据结构（配置 + 内存模型）

### 3.1 `ExtractionPoint` 基类字段（`api/ExtractionPoint.java:20-32`）

| 字段 | 类型 | 默认值 | 语义 |
| --- | --- | --- | --- |
| `id` | `String` | 构造传入 | 点 ID，同时是 yml 文件名 |
| `type` | `ExtractionType` | 构造传入 | 四种类型之一 |
| `displayName` | `String` | 等于 `id`（`:37`） | 展示名（支持 `&` 颜色码） |
| `region` | `Cuboid` | `null` | 区域；为 null 时该点永不触发 |
| `enterDelay` | `int` | `10` | 站桩倒计时秒数 |
| `openDelay` | `int` | `0` | 拉闸后到开放的等待秒数（COUNTDOWN 时长） |
| `cooldown` | `int` | `0` | 冷却秒数 |
| `state` | `ExtractionState` | `OPEN` | 见第 4 章 |
| `stateChangeTime` | `long` | `0L` | 状态切换时的 `System.currentTimeMillis()` |
| `activePlayers` | `Set<UUID>` | 空集 | **声明了但全插件未使用**（死字段） |
| `commands` | `List<String>` | 空表 | 成功后以控制台身份执行的命令 |
| `permission` | `String` | `""` | 使用权限（空 = 不校验） |
| `countdownSound` | `String` | `""` | 倒计时最后 5 秒播放的音效名 |

### 3.2 单点 yml（`extractions/<id>.yml`，`config/ConfigManager.java:131-172`）

| 键 | 类型 | 读默认值 | 语义 |
| --- | --- | --- | --- |
| `type` | `String` | 无（缺失则整个文件跳过，`:61-62`） | `NORMAL`/`PAID`/`ITEM`/`SWITCH` |
| `display-name` | `String` | `id`（`:110`） | 展示名 |
| `world` | `String` | 无 | 区域所在世界名 |
| `region.min` / `region.max` | `String` `"x,y,z"` | 无 | 逗号分隔整数三元组（`:122-124`） |
| `timing.enter-delay` | `int` | `10`（`:111`） | 站桩秒数 |
| `timing.open-delay` | `int` | `60`（`:112`） | 拉闸等待秒数 |
| `timing.cooldown` | `int` | `0`（`:113`） | 冷却秒数 |
| `timing.open-duration` | `int` | `60`（`:115`，仅 SWITCH） | 开放窗口秒数 |
| `permission` | `String` | `""` | 使用权限 |
| `sound` | `String` | `""` | 倒计时音效 |
| `commands` | `List<String>` | 空表 | 成功后执行的命令（支持 `%player%` / `{player}` 占位） |
| `price` | `double` | `0.0`（`:73`，仅 PAID） | 撤离费用 |
| `item.material` | `String` | `"DIAMOND"`（`:79`） | 物品材质名；解析失败退回 `STONE`（`:86-88`） |
| `item.amount` | `int` | `1`（`:91`） | 需求数量 |
| `item.mythic-item` | `String` | `null`（`:92`） | MythicMobs 物品 ID；非空时**覆盖** `item.material` |
| `switch.require-all` | `boolean` | `false`（`:98`） | 是否要求激活全部开关 |
| `switch.triggers` | `List<String>` | 空 | 开关坐标，格式 `世界名,blockX,blockY,blockZ`（`:44`） |
| `switch.random-points` | `List<String>` | 空 | 拉闸后随机开放的候选点 ID |

### 3.3 `config.yml` 全局字段（`.lib/_extract/WarZExtraction-1.2.9/config.yml:1-89`）

| 键 | 类型 | 默认值 | 语义 / 单位 |
| --- | --- | --- | --- |
| `debug` | bool | `false` | 打印世界激活日志 |
| `defaults.open-delay` / `enter-delay` / `cooldown` | int | `60` / `10` / `300` | 秒。**这三个键全库零引用**（`grep 'defaults\.'` 无命中）；真实兜底硬编码在 `config/ConfigManager.java:111-113`：`timing.enter-delay`→`10`、`timing.open-delay`→`60`、`timing.cooldown`→`0`。即 yml 里的 `cooldown: 300` 与代码兜底 `0` **不一致** |
| `messages.prefix` | String | `"&f[§6§lWarZ§f§lExtraction§f] "` | 聊天前缀 |
| `messages.*`（55 个键，`config.yml:14-68`） | String | 见文件 | 全部文案；占位符 `%time%`、`{second}`、`%point%`、`%amount%`、`%item%`、`%player%`、`%controller%` |
| `visuals.bossbar` / `title` / `actionbar` | bool | `true` | 三个总开关**代码全部未读取** |
| `visuals.switch-countdown` | bool | `true` | 拉闸倒计时 BossBar 全服可见性总开关（`ExtractionManager.java:423`） |
| `visuals.switch-countdown-world-only` | bool | `true` | 只给拉闸所在世界的玩家显示（`MessageUtils.java:60-69`） |
| `visuals.broadcast-world-only` | bool | `false` | 广播只发给点所在世界（`MessageUtils.java:49-58`） |
| `world-cooldowns.<世界名>` | int | 无 | 秒。该世界"第一名玩家进入"后多久内撤离点不可用（`ExtractionManager.java:309`） |
| `auto-reset.enabled` | bool | `false` | 世界无人时自动复位（`WorldListener.java:59`） |
| `auto-reset.log` | bool | `true` | 复位时打日志（`WorldListener.java:70`） |
| `auto-reset.worlds` | List | `["world_match"]` | 白名单；空表 = 全部世界（`WorldListener.java:62-65`） |

> `visuals.bossbar/title/actionbar` 与 `defaults.*` 共 6 个键在源码中无任何读取点（全库 grep 仅命中 config.yml 本身）——属于"写了但没接线"的配置。
>
> 另有 **7 个 `messages.*` 键同样零引用**（逐键 grep 全库无命中）：`error-escape-title`、`no-permission`、`reload`、`countdown-start`、`extraction-success`、`extraction-failed`、`switch-activated`——即"没权限""重载成功""撤离成功/失败"这些文案都是死键，实际文案由各子类硬编码或另有键。
>
> **唯一的旧键→新键兼容逻辑**（源码确证，本插件对旧配置的全部迁移就在这里）：`MessageUtils.isWorldOnlyBroadcast()`（`utils/MessageUtils.java:49-58`）先看 `visuals.broadcast-world-only` **是否存在**，不存在才回退到顶层旧键 `broadcast-world-only`（兜底 `false`）；`isSwitchCountdownWorldOnly()`（`utils/MessageUtils.java:60-69`）同理，`visuals.switch-countdown-world-only` 缺失时回退顶层 `switch-countdown-world-only`（兜底 `true`）。`ConfigUpgradeUtils` **不做任何键重命名映射**，只按行插缺失键（见 §8.1）。

## 4. 主流程 / 状态机

### 4.1 `ExtractionState`（`api/ExtractionState.java:6-10`）

```java
public enum ExtractionState { LOCKED, COUNTDOWN, OPEN, COOLDOWN; }
```

**只有四个值，没有 `IDLE` / `ACTIVE` / `IN_USE`**。"某玩家正在撤离中"不建模为点的状态，而是 `ExtractionManager.playerInPoint`（`Map<UUID,String>`）这份**玩家级**追踪表。四种类型的初始态不同：NORMAL/PAID/ITEM 继承基类默认 `OPEN`（`api/ExtractionPoint.java:27`），SWITCH 在构造器里显式 `setState(LOCKED)`（`core/impl/SwitchExtractionPoint.java:40`）。

| 状态 | 含义 | 进入条件 | 离开条件 |
| --- | --- | --- | --- |
| `LOCKED` | 不可用；玩家进入只看到"已锁定"提示 | SWITCH 构造（`:40`）、`reset()`（`:191`）、被随机组锁为候选（`ExtractionManager.java:241`）、COOLDOWN 到期且非普通三类（`:176`） | 拉闸 → `COUNTDOWN`（`:119`） |
| `COUNTDOWN` | 已触发，等待 `openDelay` 秒 | `SwitchExtractionPoint.startCountdown()`（`:119`）、`ExtractionManager.startRandomExtraction`（`:192-193`） | `elapsed >= openDelay` → `OPEN`（`ExtractionManager.java:157-162`） |
| `OPEN` | 可撤离 | 上述 | SWITCH：`elapsed >= openDuration` → `COOLDOWN`（`:163-171`）；NORMAL/PAID/ITEM 不会自行离开 OPEN |
| `COOLDOWN` | 冷却中 | 仅 SWITCH 的开放窗口结束（`:168`） | `elapsed >= cooldown` → SWITCH 走 `reset()`（回 LOCKED）；其余类型先置 `LOCKED` 再被 `:178-180` 覆盖回 `OPEN` |

> 关键细节：`ExtractionManager.java:172-181` 的 COOLDOWN 到期分支逻辑冗余——先把非 SWITCH 置 `LOCKED`，紧接着条件 `!(isRandomTargetPoint || type != NORMAL && type != PAID && type != ITEM)` 又把它改回 `OPEN`。净效果：**NORMAL/PAID/ITEM 的 COOLDOWN 到期后永远回到 OPEN，`cooldown` 字段对这三类实质无效**（它们也几乎不会进入 COOLDOWN）。

### 4.2 谁在 tick

`ExtractionManager.startTask()`（`core/ExtractionManager.java:116-118`）：

```java
this.plugin.getScheduler().runTimer(this.plugin, this::tick, 20L, 10L);
```

即**延迟 20 tick 启动、每 10 tick（0.5 秒）跑一次**的全局定时器。`tick()`（`:120-144`）顺序做四件事，且**每层都套 `try/catch`**（`:126`、`:132-135`、`:136-139`、`:141-143`）：

1. 遍历 `snapshotPlayers(Bukkit.getOnlinePlayers())`（`:510-512` 先拷贝成 `ArrayList`，规避并发修改）→ `checkPlayer`。
2. 遍历所有点 → `tickPoint`（推进 COUNTDOWN/OPEN/COOLDOWN 计时）。
3. `updateBossBars()`：给每个玩家找"当前生效的拉闸点"并刷 BossBar。

### 4.3 拉闸 → 随机组的转移（`ExtractionManager.java:184-236`）

`startRandomExtraction(controller)`（`:184`）：
1. `selectRandomTarget`（`:198-209`）从 `controller.randomTargets` 里筛出**状态为 LOCKED、有 region、未被其它组占用**的候选，`ThreadLocalRandom` 等概率抽一个。
2. 抽不到 → `controller.reset()` + 播 `messages.switch-random-none`。
3. 抽到 → 双向置 `COUNTDOWN`，登记 `randomTargetControllers.put(候选Id, 控制组Id)`，广播 `switch-random-countdown`。

之后 `tickPoint` 对"被随机组接管"的点直接 `return`（`:149-151`），改由 `tickRandomController`（`:211-236`）统一推进：控制组与目标点同步 `COUNTDOWN → OPEN → COOLDOWN`，冷却结束后目标点回 `LOCKED`、解除登记、控制组 `reset()`。

## 5. 关键算法

### 5.1 区域判定（`utils/Cuboid.java`）

- 两个构造器：`Cuboid(Location, Location)`（`:24-35`，不同世界直接 `throw new IllegalArgumentException("Locations must be in the same world")`）与 `Cuboid(String worldName, int x1..z2)`（`:37-45`，供反序列化）。两者都对 min/max 做 `Math.min/Math.max` 归一化，所以 A/B 两点顺序无所谓。
- **判定用方块整数坐标**，端点**闭区间**（`Cuboid.java:47-55`）：

```java
return x >= this.minX && x <= this.maxX && y >= this.minY && y <= this.maxY && z >= this.minZ && z <= this.maxZ;
```

  即 `max` 那一格**算在内**，区域体积是 `(maxX-minX+1)×(maxY-minY+1)×(maxZ-minZ+1)` 个方块。
- 世界不匹配直接 `false`（`:48-50`）——**天然支持多世界**，每个点只绑定一个世界。
- `getCenter()`（`:57-63`）返回 `((minX+maxX)/2+0.5, (minY+maxY)/2, (minZ+maxZ)/2+0.5)`，即水平居中、**Y 取盒中面**（GUI 传送用，`:48`）。
- **一个点只有一个 Cuboid**，不支持多点/多区域组合；想要"一个撤离点多个房间"只能靠拉闸组的 `random-points` 或复制点。

### 5.2 站桩计时（`ExtractionManager.handleStay`，`core/ExtractionManager.java:356-400`）

进度是**纯时间戳推导**，不是每 tick 累加的计数器：

```java
long elapsed = (System.currentTimeMillis() - enterTime) / 1000L;
long remaining = (long)point.getEnterDelay() - elapsed;
double progress = point.getEnterDelay() <= 0 ? 1.0 : (double)elapsed / (double)point.getEnterDelay();
```

- `enterTime` 存在 `playerEnterTime`（`:47`），由 `handleEnter` 在**通过 `ExtractionStartEvent` 且未被取消**后写入（`:338-339`）。
- 每 10 tick 重算一次，`remaining > 0` 时刷 BossBar（`:365-367`，文案 `messages.escape-bossbar`，进度 = `elapsed/enterDelay`）。
- `remaining <= 5 && remaining > 0` 时额外发 Title（`messages.escape-title`，`{second}` 替换）并播 `point.getCountdownSound()`（`:368-382`）。
- `elapsed >= enterDelay` → 若 `canExtract(player)` 通过则结算（`:383-395`）。

**离开是否重置**：是，完全重置。`checkPlayer` 里一旦 `actualPoint` 与 `currentPoint` 不再一致就 `handleLeave`（`:274-277`），`handleLeave`（`:343-354`）会 `playerEnterTime.remove(...)`。回来时重新 `handleEnter` → 新的 `enterTime`，进度从 0 开始。

**中断条件**（源码确证）：

| 事件 | 处理 | 定位 |
| --- | --- | --- |
| 走出区域 | `handleLeave` + 发 `ExtractionFailEvent(LEFT_REGION)` + `removeBossBar` | `ExtractionManager.java:274-277, 343-354` |
| 死亡 | `checkPlayer` 开头 `if (player.isDead())` → `handleLeave`，并清 `playerInRegion` / `playerCompletedPoint` | `:257-264` |
| 切世界 | 区域判定世界不匹配 → 视为离开 | `Cuboid.java:48-50` + `:274` |
| 断线 | 无 `PlayerQuitEvent` 处理；`tick` 遍历的是在线玩家，离线后条目**静默残留**，直到重登再次进区才被覆盖 | `:122`（无 quit 清理） |
| 受击 / 移动 / 潜行 | **不中断**——源码没有任何 `EntityDamageEvent`、`PlayerMoveEvent`、潜行检测；唯一条件是"仍在盒内" | 全库无对应监听器 |

**没有"按住某键"或"必须潜行"的要求**——只要人站在盒子里。

### 5.3 成功后（`handleStay:383-395`）

```java
if (point.canExtract(player)) {
    ExtractionSuccessEvent successEvent = new ExtractionSuccessEvent(player, point);
    Bukkit.getPluginManager().callEvent(successEvent);
    point.onExtract(player);
    this.playerCompletedPoint.put(player.getUniqueId(), point.getId());
    for (String cmd : point.getCommands()) { Bukkit.dispatchCommand(Bukkit.getConsoleSender(), finalCmd); }
}
this.playerInPoint.remove(...); this.playerEnterTime.remove(...); VisualUtils.removeBossBar(player);
```

- `ExtractionSuccessEvent` **不可取消**（不实现 `Cancellable`）。
- 命令里 `%player%` / `{player}` 会被替换成玩家名（`:391`）。
- 结算后写入 `playerCompletedPoint`，`checkPlayer` 中若玩家**仍站在同一盒内**会直接 `return`（`:290-292`），避免每 10 tick 重复结算；走出盒子或换点后该标记被清（`:271-273`）。

### 5.4 世界冷却（`checkWorldCooldown`，`:303-321`）

`worldActivationTimes` 记录"该世界第一名玩家进入的时刻"（`WorldListener.java:49-56`），`config.yml` 的 `world-cooldowns.<世界>` 为秒数。`elapsed < cooldown` 时拒绝进入并播 `messages.world-cooldown`（`%time%` = 剩余秒）。若该世界无记录或配置为 0，则放行。

### 5.5 四类实现对比（核心）

| 维度 | NORMAL | PAID | ITEM | SWITCH |
| --- | --- | --- | --- | --- |
| 类（行数） | `core/impl/NormalExtractionPoint.java`（48） | `core/impl/PaidExtractionPoint.java`（83） | `core/impl/ItemExtractionPoint.java`（113） | `core/impl/SwitchExtractionPoint.java`（230） |
| 初始状态 | `OPEN`（继承基类 `:27`） | `OPEN` | `OPEN` | `LOCKED`（`:40`） |
| 触发条件 | 站进区域 | 站进区域 **且余额 ≥ price** | 站进区域 **且背包满足物品×数量** | 点必须已 `OPEN`（`:152-154`）；需先在世界里右键绑定的开关方块（`listener/SwitchListener.java:47-53`） |
| 消耗 | 无 | 钱（`withdrawPlayer`，`:53`） | 物品（`:59-62`，Mythic 物品走 `MythicMobsHook.removeItem`） | 无（时间成本：等 `openDelay` 秒开门 + 窗口期） |
| 配置键 | 通用键 | `price` | `item.material` / `item.amount` / `item.mythic-item` | `switch.require-all` / `switch.triggers` / `switch.random-points` / `timing.open-duration` |
| 准入失败 | 不可能失败（`canExtract` 恒 `true`，`:23-25`） | Title `paid-missing-title` + 聊天 `not-enough-money`，`return false`（`:30-43`） | Title `item-missing-title` + 聊天 `item-required`（`:83-87`） | 状态非 OPEN 时 `handleEnter` 提前 `return`（`ExtractionManager.java:324`）；若已进区则 `onEnter` 播"已锁定/即将开启"（`:164-177`） |
| 成功动作 | Title + 音效 `TOAST` + 聊天（`:28-32`） | 扣钱 + 聊天 `-$price` + Title/音效（`:51-59`） | 扣物品 + Title/音效（`:57-66`） | Title/音效/聊天（`:157-161`） |
| 成功后复位 | 无状态变化（点保持 OPEN，可被他人反复使用） | 同左 | 同左 | 开放窗口到期 → `COOLDOWN` → `cooldown` 秒后 `reset()` 回 `LOCKED`，开关激活记录清空（`:186-192`） |

补充细节：

- **PAID 在 Vault 缺失时降级为免费**：`PaidExtractionPoint.java:31-33` `if (VaultHook.getEconomy() == null) return true;` —— 未装经济插件时付费点直接放行，且 `onExtract` 的扣款被 `if` 包住（`:52`）。
- **`canStartExtraction` 双钩子**：基类默认 `return true`（`api/ExtractionPoint.java:42-44`），`handleEnter` 在**开始计时前**调一次（带 `notifyFailure`），`canExtract` 在**计时结束时**再调一次（`PaidExtractionPoint.java:46-48` / `ItemExtractionPoint.java:52-54` 直接转调）。所以余额/物品是**进出两道都验**，但只在第二道之后真正扣除。
- **物品判定用 `containsAtLeast`**：`ItemExtractionPoint.java:42` `player.getInventory().containsAtLeast(new ItemStack(this.requiredMaterial), this.requiredAmount)`；扣除用 `removeItem`（`:61`）。MythicMobs 分支靠遍历背包 + `getMythicTypeFromItem` 计数（`hooks/MythicMobsHook.java:45-56`）。
- **SWITCH 的 `requireAll`**（`:100-112`）：`false`（默认）时**任意一个开关**就能开门；`true` 时需 `activatedTriggers.size() >= triggers.size()` 全满。`activateTrigger`（`:52-98`）里已激活的开关在 `requireAll=false` 时会被**再次点击取消**（`:61-68`），即可以反复拉。
- **SWITCH 开关是"方块坐标精确匹配"**：`世界名,blockX,blockY,blockZ` 字符串（`:44`、`:48`），不看方块类型；绑定由管理员 `/extract switch bind <ID>` + 右键方块完成（`listener/AdminListener.java:57-70`）。
- **SWITCH 支持"随机撤离组"**：配了 `switch.random-points` 后，拉闸不直接开自己，而是从候选里随机抽一个开（`:114-118` → `ExtractionManager.startRandomExtraction`）。候选点由 `lockRandomTargetPoints`（`ExtractionManager.java:238-243`）统一压成 `LOCKED`，`ConfigManager.loadAll()` 结束时也调一次（`config/ConfigManager.java:54`）。

## 6. 界面 / 交互

### 6.1 `VisualUtils`（`utils/VisualUtils.java`）

| 方法 | 表现 | 定位 |
| --- | --- | --- |
| `sendTitle(player, title, subtitle, fadeIn, stay, fadeOut)` | 屏幕 Title；`NoSuchMethodError` 时退化为两条聊天（`:76-83`） | `:32-39` |
| `sendActionBar(player, message)` | 用 `player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent...)`（BungeeCord Chat API，Paper 内置） | `:41-48` |
| `setBossBar(player, message, progress)` | 每玩家一条绿色实心 BossBar，`progress` 夹到 `[0,1]`（`:109`）；BossBar 不可用时降级为 ActionBar + 百分比（`:51-53`） | `:50-62` |
| `removeBossBar(player)` | 移除并 `removePlayer` | `:64-74` |

`bossBars` 是 `Map<UUID, Object>`（`:29`，故意用 `Object` 规避旧版本编译问题），`useBossBar` 静态标志由 `static{}` 块探测 `org.bukkit.boss.BossBar` 是否存在（`:88-95`）。**没有粒子、没有全息/告示牌、没有 Scoreboard**——视觉全部是 Title + ActionBar + BossBar。

### 6.2 音效（`utils/SoundUtils.java:14-20`）

| 常量 | 首选名 → 回退链 | 用途 |
| --- | --- | --- |
| `PLING` | `BLOCK_NOTE_BLOCK_PLING` → `BLOCK_NOTE_PLING` → `NOTE_PLING` | 开关激活、向导提示 |
| `BASS` | `BLOCK_NOTE_BLOCK_BASS` → `BLOCK_NOTE_BASS` → `NOTE_BASS` | 失败/离开/余额不足 |
| `CLICK` | `UI_BUTTON_CLICK` → `CLICK` | 向导步骤 |
| `EXP_PICKUP` | `ENTITY_EXPERIENCE_ORB_PICKUP` → `ORB_PICKUP` | 进入区域 |
| `TOAST` | `UI_TOAST_CHALLENGE_COMPLETE` | 撤离成功 |
| `LEVER_CLICK` | `BLOCK_LEVER_CLICK` | 拉闸 |
| `CHEST_LOCKED` | `BLOCK_CHEST_LOCKED` → `CHEST_LOCKED` | 进入锁定点 |

`get(String... names)` 逐个 `Sound.valueOf` 试，全失败返回 `null`（`:22-31`）；`play` 对 `null` 静默跳过（`:33-37`）——跨版本兼容写法。

### 6.3 管理 GUI（`gui/ExtractionGUI.java` + `listener/GUIListener.java`）

- `/extract gui` 打开 **54 格箱子**，标题字面量 `撤离点列表`（`ExtractionGUI.java:35`）。
- 每个点一个 `Material.COMPASS`，`displayName` = 点 ID（带绿色），lore 四行：类型、状态、世界、以及"左键传送 / 右键删除"（`:44-54`）。
- 点击处理（`GUIListener.java:32-60`）：整体 `setCancelled(true)`；**左键**传送到 `region.getCenter()`（`:48`），**右键**直接 `removePoint` + 删 yml 并关界面（`:54-57`）。**删除没有二次确认**，且用 `ChatColor.stripColor(displayName)` 反解 ID（`:43`）——ID 里若含颜色码字符会解析错。
- 注意：`ExtractionGUI` 实例**每次 `/extract gui` 新建**（`ExtractCommand.java:366`），`refresh()` 只在构造时跑一次，所以界面数据是打开那一刻的快照。

### 6.4 文本占位符（`utils/MessageUtils.java`）

`colorize` 用 `ChatColor.translateAlternateColorCodes('&', ...)`（`:18-23`）；`getPrefix` 读 `messages.prefix`（`:25-31`）；`prefixed` 拼前缀（`:45-47`）。运行时替换的占位符：`%time%`、`{second}`、`%point%`、`%point_id%`、`%controller%`、`%controller_id%`、`%amount%`、`%item%`、`%player%`。**没有 PlaceholderAPI 实际调用**（虽然 `plugin.yml` 声明了 `softdepend`，源码无对应 hook 类）。

## 7. 扩展与联动

### 7.1 三个 API 事件（`api/event/`）

| 事件 | 可取消 | 字段 | 触发时机 | 定位 |
| --- | --- | --- | --- | --- |
| `ExtractionStartEvent` | **是**（`implements Cancellable`） | `player`、`point`、`cancelled` | `handleEnter` 通过状态/世界冷却/`canStartExtraction` 之后、写入 `playerInPoint` 之前；取消则**不开始计时** | `api/event/ExtractionStartEvent.java:18-24`；调用点 `core/ExtractionManager.java:333-337` |
| `ExtractionSuccessEvent` | 否 | `player`、`point` | `canExtract` 通过后、`onExtract` 之前 | `api/event/ExtractionSuccessEvent.java:16-25`；调用点 `core/ExtractionManager.java:385-386` |
| `ExtractionFailEvent` | 否 | `player`、`point`、`reason` | **只在"已在撤离中又离开"时**发（`handleLeave` 内 `if playerInPoint.containsKey`） | `api/event/ExtractionFailEvent.java:16-27`；调用点 `core/ExtractionManager.java:344-347` |

`ExtractionFailEvent.Reason` 枚举（`ExtractionFailEvent.java:49-55`）有 `LEFT_REGION`、`DIED`、`CANCELLED`、`CONDITION_FAILED` **四个值，但源码只用了 `LEFT_REGION`**——死亡路径（`ExtractionManager.java:257-264`）调 `handleLeave` 时同样传 `LEFT_REGION`，`DIED`/`CANCELLED`/`CONDITION_FAILED` 从未被构造。

三个事件都是**同步** `Event`（非 `AsyncEvent`），在 tick 主线程抛。

### 7.2 Vault（`hooks/VaultHook.java:18-28`）

```java
if (Bukkit.getServer().getPluginManager().getPlugin("Vault") == null) return false;
RegisteredServiceProvider rsp = Bukkit.getServer().getServicesManager().getRegistration(Economy.class);
if (rsp == null) return false;
economy = (Economy)rsp.getProvider();
```

`onEnable` 里调一次（`WarZExtraction.java:63-67`），失败只打一行警告"付费撤离功能将禁用"。**但源码并未真的禁用**——见 §5.5，`getEconomy() == null` 时付费点免费放行。

### 7.3 MythicMobs（`hooks/MythicMobsHook.java`）

`init()` 只判断 `Bukkit.getPluginManager().getPlugin("MythicMobs") != null`（`:21-25`），实际用到的 API：`MythicBukkit.inst().getItemManager().getItem(id)`（`:35`）、`getItemStack(id)`（`:42`）、`getMythicTypeFromItem(itemStack)`（`:52`、`:67`）。用途：让 ITEM 类型的"需求物品"可以是 MythicMobs 自定义物品而非原版 `Material`；`/extract set <ID> item mm:<id>` 前缀语法（`ExtractCommand.java:205-218`）。

### 7.4 命令钩子

`point.getCommands()` 在成功后被**逐条以控制台身份** `dispatchCommand`（`ExtractionManager.java:389-394`），占位符 `%player%` / `{player}`。这是插件与外部系统（发奖励、传送、记分）唯一的"出口"。

### 7.5 外部插件复位（WarZRaidCore 场景）

插件**不提供**复位 API 方法，但外部插件可组合使用：
- 监听 `ExtractionSuccessEvent` → 自己决定何时复位。
- 复位手段：`ExtractionPoint.reset()`（`api/ExtractionPoint.java:68-70`，置 OPEN；SWITCH 覆写为清激活记录 + 置 LOCKED，`SwitchExtractionPoint.java:186-192`）或 `ExtractionManager.resetPoints(worldName)`（`core/ExtractionManager.java:75-92`，遍历该世界全部点、重新 `lockRandomTargetPoints`、刷新世界激活时间）。
- 或直接让管理员 `/extract reset <世界名>`（`ExtractCommand.java:387-402`）。

## 8. 运维与稳定性

### 8.1 重载

`/extract reload`（`ExtractCommand.java:378-386`）三步：`plugin.reloadMainConfig()` → `extractionManager.clearAll()` → `configManager.loadAll()`。`clearAll()`（`ExtractionManager.java:102-110`）会**清空全部点与全部玩家追踪表**——在线玩家正在撤离的进度被**静默丢弃**（无事件、无提示）。

`reloadMainConfig()`（`WarZExtraction.java:120-127`）额外调 `ConfigUpgradeUtils.syncMissingConfigKeys`，返回补全的键数；补全后 `reloadConfig()` 再读一遍。

### 8.2 并发：两个玩家同时撤离同一点

**允许，互不影响**。追踪表全部是"玩家 → 点"方向（`playerInPoint` / `playerEnterTime` / `playerCompletedPoint`），点本身没有任何"占用/租约"字段（`activePlayers` 声明了但未使用）。每个玩家各自算 `elapsed`，各自结算；PAID/ITEM 各自扣各自的钱/物品。**唯一的冲突点是 SWITCH 的状态**：一旦窗口关闭（`COOLDOWN`），正在计时但未满的玩家会在下一 tick 因 `handleStay` 的 `canExtract` 返回 false 而**什么也没发生**（不报错、不发事件），随后 `playerInPoint` 被清（`ExtractionManager.java:396`）——即"静默失败"。

### 8.3 断线 / 死亡

- **死亡**：`checkPlayer` 开头判 `isDead()`，走 `handleLeave`（`ExtractionManager.java:257-264`），发 `ExtractionFailEvent(LEFT_REGION)`、清 BossBar、清 `playerInRegion` 与 `playerCompletedPoint`。
- **断线**：**没有任何 `PlayerQuitEvent` 清理**（`listener/WorldListener.java:38-41` 的 `onPlayerQuit` 只做世界无人复位，不碰玩家追踪表）。`playerInPoint` / `playerEnterTime` 里的残留条目要等玩家重登并再次离开区域才被清；期间 `tick` 不会遍历到该玩家，所以不会误结算，只是内存泄漏。

### 8.4 持久化

- **点位配置**：一点一文件 `extractions/<id>.yml`，`ConfigManager.save` 每次改动全量重写（`:131-172`），并做了 `replaceAll("(?m)^(\\s*)- ", "$1  - ")` 的列表缩进美化（`:166`）。
- **状态不持久化**：`state` / `stateChangeTime` / `activatedTriggers` / `lastActivationWorldName` 都不落盘；重启后按构造器默认重建（NORMAL/PAID/ITEM = `OPEN`，SWITCH = `LOCKED`）。
- **写入无原子性**：`Files.write` 直接覆盖（`:167`），`IOException` 只 `printStackTrace()`（`:169-171`）。

### 8.5 自动复位（`listener/WorldListener.java`）

| 事件 | 行为 | 定位 |
| --- | --- | --- |
| `PlayerJoinEvent` | 若该世界**正好 1 人** → 记 `worldActivationTimes`（世界冷却起点） | `:34-36` → `:49-56` |
| `PlayerQuitEvent` | `checkWorld(world, offset=1)`：`auto-reset.enabled` 且世界在白名单且 `人数-1 <= 0` → `runLater 20L` 后再判一次是否真空，是则 `resetPoints(worldName)` | `:38-41` → `:58-76` |
| `PlayerChangedWorldEvent` | 对**离开的世界** `checkWorld(from, 0)`，对**进入的世界** `checkWorldActivation(to, 1)` | `:43-47` |

`auto-reset` 默认 `enabled: false`，白名单默认 `["world_match"]`；白名单为空表时**所有世界**都参与（`:63`）。延时 20 tick 再复查是为了躲开"瞬间换世界"造成的误判。

### 8.6 管理工具

- **选区**（`core/SelectionManager.java`）：纯内存 `Map<UUID, Location>`。`toggleSelectionMode`（`:38-40`）开关选区态；`AdminListener` 在选区态下**左键设 pos1、右键设 pos2**（`listener/AdminListener.java:45-56`），并 `setCancelled(true)`；绑定模式（`setBindMode`，`:46-48`）下右键方块把该方块登记为 SWITCH 开关（`:57-70`）。选区态/绑定态**不持久化、不超时**——忘了关就一直拦右键。
- **向导**（`core/WizardManager.java`）：`/extract wizard` 进会话，靠 `AsyncPlayerChatEvent` 捕获输入并 `setCancelled(true)`（`:50-54`）。**5 步**：`ID`（查重，`:64-74`）→ `类型`（`ExtractionType.valueOf`，`:75-87`）→ `显示名`（`:88-96`）→ 选区 + 输入 `done`（`:97-118`）→ `enterDelay`（`:119-129`），最后 `finish`（`:133-161`）注册 + 落盘。任意步输入 `cancel` 退出（`:57-61`）。
- **命令**（`command/ExtractCommand.java`，权限统一走 `plugin.yml` 的 `warze.admin`，代码内**不再逐子命令校验**）：

| 子命令 | 用法 | 行为 | 定位 |
| --- | --- | --- | --- |
| `create` | `/extract create <ID> <类型>` | 查重 → `ExtractionType.valueOf(args[2].toUpperCase())` → new 对应子类 → 注册 + 落盘 + **自动进选区模式** | `:81-130` |
| `set` | `/extract set <ID> <参数> <值>` | 参数：`region`、`enterdelay`、`opendelay`、`cooldown`、`openduration`(仅 SWITCH)、`price`(仅 PAID)、`item`(仅 ITEM，第 5 参数为数量)、`requireall`(仅 SWITCH)、`randompoints`、`permission`（`none` 清空）、`sound`、`commands add/clear` | `:131-299` |
| `switch bind` | `/extract switch bind <ID>` | 进绑定模式，右键方块登记开关 | `:300-319` |
| `test` | `/extract test <ID>` | **只打印一行"正在模拟进入撤离点..."，无实际逻辑** | `:320-337` |
| `delete` | `/extract delete <ID>` | 内存移除 + 删 yml | `:338-352` |
| `wizard` | `/extract wizard` | 启动向导 | `:353-360` |
| `gui` | `/extract gui` | 打开管理界面 | `:361-368` |
| `list` | `/extract list` | 列出全部点（ID + 类型） | `:369-377` |
| `reload` | `/extract reload` | 重载（见 §8.1） | `:378-386` |
| `reset` | `/extract reset <世界名>` | `resetPoints(worldName)` | `:387-402` |
| （无参数） | `/extract` | 打印帮助横幅 | `:483-501` |

  `onTabComplete`（`:503-553`）覆盖子命令、点 ID、类型名、参数名、`add/clear`、`add/remove/clear/list`、世界名。

## 9. 可借鉴 / 不建议照搬

### 9.1 平台差异——**不可照搬**（Bukkit 特有）

| 东西 | 为什么不能照搬 | DeltaNexus（Forge 1.20.1）的对应做法 |
| --- | --- | --- |
| `VaultHook` + `Economy.withdrawPlayer` | Vault 是 Bukkit 服务端插件 API；Forge 模组没有统一经济层 | `ExtractRequirement.Currency` 目前只做"是否满足"的抽象，实际扣款需要模组自己的货币实现（`ExtractSettlement`） |
| `ExtractionGUI`（`InventoryHolder` + 54 格箱子 + `InventoryClickEvent`） | Bukkit `Inventory` API 在 Forge 要换成 `AbstractContainerMenu` / `Screen`，且我们没有该交互模型 | 用 `ModularUI`（W16/W17 已接入）或 `/dn raid extract` 子命令 |
| `VisualUtils` 的 `player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent)` | 依赖 Spigot 的 BungeeCord Chat 实现 | Forge 用 `Player#displayClientMessage(..., true)` / 自定义 HUD 包（我们已有 `hud` 模块与 `HudElement.EXTRACT_POINTS`） |
| `Bukkit.createBossBar(...)` | Bukkit `BossBar` API | Forge 有 `ServerBossEvent`，但我们的 HUD 已改用自绘面板（W15），不必引入 BossBar |
| `Bukkit.dispatchCommand(consoleSender, cmd)` | Bukkit 命令系统 | Forge 用 `server.getCommands().performPrefixedCommand(...)` |
| `Player.sendTitle(...)` | Bukkit 便捷方法 | Forge 需发包 `ClientboundSetTitleTextPacket` |
| `AsyncPlayerChatEvent` 做向导输入 | Bukkit 事件 | Forge 用 `ServerChatEvent` 或（更好）图形界面 |
| `PlaceholderAPI` / `MythicMobsHook` 两个软依赖 | 都是 Bukkit 生态的插件 API | 无关；`PlaceholderAPI` 在源码里一次都没调用；我们用原版 `ItemStack` + 物品 id 字符串 |
| `world-cooldowns` 按世界名 + `auto-reset` 按"世界人数" | 是 Bukkit"多世界常驻"模型 | 我们是**战局实例**模型：撤离点按 `matchId` 隔离，不用"世界没人就复位" |

### 9.2 机制——**值得直接借**

| 机制 | 出处 | 为什么值得 |
| --- | --- | --- |
| **四种撤离点类型的分层设计** | `core/impl/*` 四个子类 | 基类管状态/区域/计时/文案，子类只实现 `canExtract` / `canStartExtraction` / `onExtract` / `onEnter` / `onLeave` 五个钩子。我们的 `ExtractRequirement.Mode`（`none`/`lever`/`item`/`currency`）已经是同构的枚举化版本，可把"双钩子（进入前验 + 结算前验）"补进去 |
| **时间戳推算式进度** | `ExtractionManager.java:362-364` | 不累加 tick 计数，只用 `(now - enterTime)/1000` 与 `enterDelay` 比较。天然对"tick 不稳定/跳 tick/服务器卡顿"鲁棒。我们 `ExtractTimer` 已是同一思路（`phaseStart` + `nowMs`），确认无需改 |
| **离开即重置、回来从 0 开始** | `ExtractionManager.java:274-277, 343-354` | 简单可靠，不需要"暂停/恢复"状态机。我们 `ExtractTimer.advance` 的 `!inRegion → new State(WAITING_WARMUP, now, 0L)`（`ExtractTimer.java:114`）已等价 |
| **`completedPoint` 防重复结算** | `ExtractionManager.java:271-273, 290-292` | 玩家结算后仍站在盒内，若不设标记会每 0.5 秒重复触发。我们的 `ExtractService.tick` 是 `CELLS.remove(key)` 后再结算（`ExtractService.java:150`），等效但要确认"结算失败"时是否也移除（会丢进度） |
| **闭区间整数方块判定** | `Cuboid.java:47-55` | 用 `getBlockX/Y/Z` 而非浮点，端点包含。我们 `ExtractShape.BOX` 是浮点 AABB（`min_x..max_z` double），语义不同——若要做"标记棒框选"，整数闭区间更好理解，可考虑加一档 |
| **`LOCKED → COUNTDOWN → OPEN → COOLDOWN` 四态 + 开放窗口** | `ExtractionManager.java:157-181` | "拉闸后只开 N 秒，过期要重拉"是搜打撤的核心压力来源。我们 `ExtractTime.open_seconds`（`0` = 永久）+ `ExtractSettlementMode.ROUND_END` 已覆盖，但**缺少"窗口过期自动关闭"的显式状态**，可借这个四态命名 |
| **随机撤离组（拉闸 → 随机开一个候选点）** | `ExtractionManager.java:184-236` | 极好的玩法：多个候选点压成 LOCKED，拉闸随机激活一个，全服广播。我们的 `ExtractRequirement.Levers` 有 `point_group`/`need_all`/`need_count`，但没有"随机开一个"语义，这是**最值得补的一条** |
| **`requireAll` 与"可反复拉闸取消"** | `SwitchExtractionPoint.java:100-112, 61-68` | 多开关点位的两种玩法：全拉齐 vs 任一。我们的 `need_all` / `need_count` 已对应，但"再拉一次取消"没做 |
| **世界冷却（开局 N 秒内点不可用）** | `ExtractionManager.java:303-321` | 防止开局瞬撤。我们对应的是 `warmup_seconds`（`ExtractTime.java:11`），语义已覆盖，无需另建世界表 |
| **`config.yml` 缺键自动补齐** | `ConfigUpgradeUtils.java:34-55` | 纯文本行插入（保留用户注释与顺序），而不是 `saveDefaultConfig` 全量覆盖。我们的 `JsonConfigWriter` 是整文件重写，升级时用户自定义会被冲掉——这个"按行插缺失键"的思路可移植到 JSON（插 key 而非重排） |
| **`TaskScheduler` 抽象 + Folia/Spigot 双实现** | `compat/*` | 见 §10；对 Forge 而言等价物是"主线程 vs 区域线程"的抽象，我们暂无 Folia 需求，但**接口形状**（`runLater`/`runTimer`/`runAsync`/`runAtEntity`/`runAtLocation`）是好的分层范例 |
| **每层 try/catch 的 tick 主循环** | `ExtractionManager.java:120-144` | 一个点/一个玩家抛异常不会拖垮整个 tick。我们的 `ExtractService.tick` 没有这种隔离，一个坏点位的 `contains` 抛错会中断全战局 tick——**建议补** |

### 9.3 反面教材——**别学**

| 问题 | 定位 | 教训 |
| --- | --- | --- |
| 6 个配置键 + 7 个消息键写了但从不读取（`defaults.*`、`visuals.bossbar/title/actionbar`、`messages.error-escape-title/no-permission/reload/countdown-start/extraction-success/extraction-failed/switch-activated`） | `config.yml:7-10, 14-68, 71-74` | 配置项必须有人读，否则管理员改了没效果还以为是 bug |
| `activePlayers` 字段声明未使用 | `api/ExtractionPoint.java:29` | 别留"看起来有用"的死字段 |
| `ExtractionFailEvent.Reason` 四值只用一个 | `api/event/ExtractionFailEvent.java:49-55` | 枚举值要么实现要么删 |
| `visuals.*` 开关不生效但 `switch-countdown` 生效 | `ExtractionManager.java:423` | 同类开关行为要一致 |
| 付费点在经济缺失时静默免费 | `PaidExtractionPoint.java:31-33` | 降级必须显式报错或禁用该点，不能"看起来能撤但没扣钱" |
| `/extract test` 只打印一行假消息 | `ExtractCommand.java:320-337` | 空壳命令会误导管理员 |
| 重载清空全部玩家进度且无提示 | `ExtractionManager.java:102-110` | 重载要有"正在撤离的玩家怎么办"的策略 |
| GUI 右键删除无确认 | `listener/GUIListener.java:53-57` | 破坏性操作要二次确认 |
| 断线不清追踪表 | 无 `PlayerQuitEvent` 处理 | 玩家级追踪必须有退出钩子 |
| `Files.write` 无原子写 | `config/ConfigManager.java:167` | 崩服可能写出半截 yml |

## 10. 对我们的具体落点

我们的 `extract/` 模块现状（`src/main/java/com/deltanexus/system/extract/`，13 类 2755 行）：

- `ExtractPoint.java`（478 行）：`display_name` / `dimension` / `shape`(`box`|`cylinder`) / `box` / `cylinder` / `enabled` / `requirement` / `time` / `settlement`，`points.json` 存 `{"version":1,"points":{...}}`。
- `ExtractRequirement.java`（359 行）：`Mode` = `none`/`lever`/`item`/`currency`；`levers.{point_group,need_all,need_count}`、`items.entries[].{item,count}` + `items.consume`、`currency.{amount,consume}`。
- `ExtractTime.java`（150 行）：`warmup_seconds`（进入后开启前等待）、`open_seconds`（拉闸后开放时长，`0`=永久）、`stay_seconds`（缺省 5）。
- `ExtractSettlementMode.java`：`stay` / `round_end`（仅 lever）。
- `ExtractTimer.java`（217 行）：`Phase` = `WAITING_WARMUP` / `WAITING_REQUIREMENT` / `COUNTING` / `DONE`，`advance(prev, nowMs, warmupMs, stayMs, inRegion, requirementOk)`。
- `ExtractService.java`（516 行）：`PROBE_INTERVAL = 10`，`CELLS` 按 `(matchId, playerId, pointId)` 追踪，`tick` 只跑 `MatchPhase.RUNNING` 的战局，按 `allowedExtractPoints(teamId)` 过滤（W15 队伍规则）。
- `ExtractLeverService.java`（251 行）+ `ExtractLeverProgress.java`（97 行）：右键方块拉闸，复用 `pointgroups.json` / `spawners.json` 的点位组。
- `ExtractNames.java`（61 行）：`display_name` 缺省名回退。

对照结论：

| 我们的模块 | 可借鉴点 | 优先级 |
| --- | --- | --- |
| `ExtractPoint` / `ExtractShape` | WarZ 的 `Cuboid` 用**整数方块 + 闭区间**（`utils/Cuboid.java:47-55`），语义比我们的浮点 AABB 更"像方块区域"。可考虑给 `box` 增加 `integer_block` 选项或统一改成整数闭区间，便于标记棒框选对齐 | 中 |
| `ExtractPoint` 的"一点一区域" | WarZ 每点只有一个 `Cuboid`（`api/ExtractionPoint.java:23`），多房间靠随机组。我们已支持 `box`+`cylinder` 双形状，**不需要**多点组合 | — |
| `ExtractRequirement` / `ExtractSettlement` | 借"**双钩子**"：WarZ 在**开始计时前**（`canStartExtraction`，`core/ExtractionManager.java:330`）和**结算前**（`canExtract`，`:384`）各验一次条件。我们 `requirementSatisfied` 只在 tick 的 probe 里算一次（`ExtractService.java:142`），**结算瞬间不再复验**——玩家可能靠"先满足后撤走物品"白嫖。建议在 `ExtractSettlement.settle` 前补一次校验 | **高** |
| `ExtractSettlementMode` | 新增 `random_group` 语义：`lever` 需求配 `random_open_count`，拉闸后从 `point_group` 随机抽 N 个点开放（对齐 WarZ `switch.random-points` + `ExtractionManager.selectRandomTarget`，`:198-209`）。这是**当前玩法缺口**，且实现成本低（复用现有点位组） | **高** |
| `ExtractTimer` | 保持现有"时间戳推导"（与 WarZ `:362-364` 同构，已验证鲁棒）；但需检查 `WAITING_REQUIREMENT` 状态下 `open_seconds` 是否会被"需求未满足"无限拉长——WarZ 的做法是 COUNTDOWN 的计时从**拉闸那一刻**开始（`SwitchExtractionPoint.java:119` `setState` 同时打 `stateChangeTime`），与需求是否满足无关 | 中 |
| `ExtractService.tick` | 借 WarZ 的**每层 try/catch**（`ExtractionManager.java:126, 132-135, 136-139`）：一个坏点位不能中断整个战局 tick。同时借 `playerCompletedPoint` 的**防重复结算**思路核对 `CELLS.remove(key)` 时机（`ExtractService.java:150`） | **高** |
| `ExtractService` 冷却/复位 | WarZ 的"开放窗口到期 → COOLDOWN → 冷却结束 reset"（`ExtractionManager.java:163-181`）对应我们的 `open_seconds`。我们缺"窗口关闭时对正在计时的玩家给出反馈"——WarZ 是**静默失败**（反面教材），我们要显式提示"撤离点已关闭" | 中 |
| `ExtractLeverService` / `ExtractLeverProgress` | 借 `requireAll` 的"**可反复拉闸取消**"（`SwitchExtractionPoint.java:61-68`）：`need_all=false` 时再点一次取消激活。我们 `ExtractLeverProgress` 目前只累加不撤销 | 中 |
| `ExtractLeverService` | 借"开关是**方块坐标字符串** `世界名,blockX,blockY,blockZ`"（`SwitchExtractionPoint.java:44`）做开关持久化格式——比存 BlockState 简单，但要注意方块被破坏后开关失效（WarZ 未处理，我们的点位组已有点位名→坐标映射） | 低 |
| 管理工具 | WarZ 的 `/extract create` 后**自动进选区模式**（`ExtractCommand.java:128`）体验很顺；向导 5 步（`WizardManager.java:63-129`）可参考做 `/dn raid extract wizard`，但**别用聊天事件**（Forge 侧用 ModularUI 表单更好） | 低 |
| 管理 GUI | **不要**照搬 Bukkit `InventoryHolder`（§9.1）；用 W16/W17 的 `ModularUI` + `dn` 主题做撤离点列表页，左键传送/右键删除改成"选中 → 详情面板 → 删除按钮 + 确认" | 低 |
| 配置升级 | 借 `ConfigUpgradeUtils` 的"**按行插缺失键**"思路（`ConfigUpgradeUtils.java:34-55`）：我们的 `points.json` 若新增字段（如 `random_open_count`），应在加载时**补齐到已有条目**而不是只写默认文件 | 中 |
| 世界/战局隔离 | **不借** `world-cooldowns` + `auto-reset`（`listener/WorldListener.java`）：那是 Bukkit 多世界常驻模型；我们的隔离维度是 `matchId`，`ExtractService` 已按 `raid.id()` 分 `CELLS` 键（`ExtractService.java:138`） | — |
| 断线处理 | WarZ **没做**（反面教材）。我们的 `ExtractService.clearPlayer(UUID)`（`ExtractService.java:432`）已有出口，需确认 `PlayerEvent.PlayerLoggedOutEvent` 真的调了它 | 中 |

## 11. 关键源码位置

源码根 `.lib/_extract/_src/extraction/com/warz/extraction/`（下文写全路径，便于直接 `grep -n`），配置根 `.lib/_extract/WarZExtraction-1.2.9/`。

- **入口与装配**：`.lib/_extract/_src/extraction/com/warz/extraction/WarZExtraction.java:44-98`（`onEnable`：`:53-62` Folia 探测、`:63-67` Vault、`:68-71` MythicMobs、`:72-77` 缺键补齐、`:78` `new ExtractionManager`、`:82` `loadAll()`、`:83-87` 监听器、`:88` 命令）；`:120-127`（`reloadMainConfig`）
- **配置文件**：`.lib/_extract/WarZExtraction-1.2.9/plugin.yml:1-22`（命令与权限）；`.lib/_extract/WarZExtraction-1.2.9/config.yml:1-89`（`defaults` `:7-10`、`messages` `:14-68`、`visuals` `:71-77`、`world-cooldowns` `:80-82`、`auto-reset` `:85-89`）
- **枚举与基类**：`.lib/_extract/_src/extraction/com/warz/extraction/api/ExtractionState.java:6-10`；`.lib/_extract/_src/extraction/com/warz/extraction/api/ExtractionType.java:6-10`；`.lib/_extract/_src/extraction/com/warz/extraction/api/ExtractionPoint.java:20-32`（字段与默认值）、`:34-37`（构造）、`:42-44`（`canStartExtraction` 默认 `true`）、`:52-55`（`setState`）、`:57-66`（`getTimeRemaining`）、`:68-70`（`reset`）
- **四种实现**：`.lib/_extract/_src/extraction/com/warz/extraction/core/impl/NormalExtractionPoint.java:23-25, 28-32, 35-39, 42-46`；`.lib/_extract/_src/extraction/com/warz/extraction/core/impl/PaidExtractionPoint.java:23, 30-43, 46-48, 51-59`；`.lib/_extract/_src/extraction/com/warz/extraction/core/impl/ItemExtractionPoint.java:23-25, 32-49, 57-66, 83-87`；`.lib/_extract/_src/extraction/com/warz/extraction/core/impl/SwitchExtractionPoint.java:30-36, 40, 43-50, 52-98, 100-112, 114-131, 152-154, 186-192`
- **主循环**：`.lib/_extract/_src/extraction/com/warz/extraction/core/ExtractionManager.java:116-118`（`runTimer(..., 20L, 10L)`）、`:120-144`（`tick` 四层 try/catch）、`:146-182`（`tickPoint` 四态推进）、`:184-236`（随机组三方法）、`:238-252`（`lockRandomTargetPoints` / `isRandomTargetPoint`）、`:102-110`（`clearAll`）、`:75-92`（`resetPoints`）、`:254-301`（`checkPlayer`）、`:303-321`（`checkWorldCooldown`）、`:323-341`（`handleEnter`，`ExtractionStartEvent` 调用点）、`:343-354`（`handleLeave`，`ExtractionFailEvent` 调用点）、`:356-400`（`handleStay`：进度 / Title / 结算 / 命令）、`:422-462`（`updateBossBars`）
- **区域与配置**：`.lib/_extract/_src/extraction/com/warz/extraction/utils/Cuboid.java:24-45, 47-55, 57-63, 101-107`；`.lib/_extract/_src/extraction/com/warz/extraction/config/ConfigManager.java:40-55, 57-129, 131-172`；`.lib/_extract/_src/extraction/com/warz/extraction/utils/ConfigUpgradeUtils.java:34-55, 86-94, 150-178`
- **表现层**：`.lib/_extract/_src/extraction/com/warz/extraction/utils/VisualUtils.java:32-39, 41-48, 50-62, 64-74, 88-95`；`.lib/_extract/_src/extraction/com/warz/extraction/utils/SoundUtils.java:14-20, 22-31, 33-37`；`.lib/_extract/_src/extraction/com/warz/extraction/utils/MessageUtils.java:18-23, 25-31, 41-47, 49-58, 60-69`
- **管理工具**：`.lib/_extract/_src/extraction/com/warz/extraction/command/ExtractCommand.java:81-130, 131-299, 300-319, 338-352, 361-368, 378-386, 387-402, 483-501, 503-553`；`.lib/_extract/_src/extraction/com/warz/extraction/core/SelectionManager.java:22-56`；`.lib/_extract/_src/extraction/com/warz/extraction/core/WizardManager.java:42-47, 50-131, 133-161`；`.lib/_extract/_src/extraction/com/warz/extraction/listener/AdminListener.java:32-71`；`.lib/_extract/_src/extraction/com/warz/extraction/listener/SwitchListener.java:31-54`；`.lib/_extract/_src/extraction/com/warz/extraction/listener/WorldListener.java:34-47, 49-56, 58-76`；`.lib/_extract/_src/extraction/com/warz/extraction/listener/GUIListener.java:32-60`；`.lib/_extract/_src/extraction/com/warz/extraction/gui/ExtractionGUI.java:33-37, 39-58, 60-62`
- **联动与事件**：`.lib/_extract/_src/extraction/com/warz/extraction/hooks/VaultHook.java:18-28`；`.lib/_extract/_src/extraction/com/warz/extraction/hooks/MythicMobsHook.java:21-25, 31-36, 45-56, 58-79`；`.lib/_extract/_src/extraction/com/warz/extraction/api/event/ExtractionStartEvent.java:18-24`；`.lib/_extract/_src/extraction/com/warz/extraction/api/event/ExtractionSuccessEvent.java:16-25`；`.lib/_extract/_src/extraction/com/warz/extraction/api/event/ExtractionFailEvent.java:16-27, 49-55`
- **Folia 兼容**：`.lib/_extract/_src/extraction/com/warz/extraction/compat/TaskScheduler.java:16-32`；`.lib/_extract/_src/extraction/com/warz/extraction/compat/FoliaScheduler.java:22-59`；`.lib/_extract/_src/extraction/com/warz/extraction/compat/SpigotScheduler.java:20-65`
