# 搜打撤（Raid）完整配置教程

> 适用版本：**0.6.0Beta**（MC 1.20.1 / Forge 47.x）
> 本文目标：让一个从没配过这个模组的人，按顺序做完就能开出一局**能进、能搜、能撤离**的搜打撤。
> 写作口径：只写**经过源码与运行时配置核对**的东西。凡本文说「必须」，都是少了它就跑不通的；说「建议」，是少了它能跑但体验会怪。

---

## 目录

- [§0 这份教程怎么用](#0-这份教程怎么用)
  - [0.1 三种配置入口，选一个就够](#01-三种配置入口选一个就够)
  - [0.2 编辑器能改到什么程度](#02-编辑器能改到什么程度)
  - [0.3 改完怎么生效](#03-改完怎么生效)
- [§1 系统地图：什么必配、什么可选](#1-系统地图什么必配什么可选)
- [§2 最小可玩闭环（照着抄 10 分钟）](#2-最小可玩闭环照着抄-10-分钟)
- [§3 逐系统详解](#3-逐系统详解)
  - [3.1 战局定义 `match/raids/<id>.json`](#31-战局定义-matchraidsidjson)
  - [3.2 撤离点 `extract/points.json`](#32-撤离点-extractpointsjson)
  - [3.3 战局全局 `match/global.json`](#33-战局全局-matchglobaljson)
  - [3.4 世界规则 `world_rules.json`](#34-世界规则-world_rulesjson)
  - [3.5 战利品表 `loot/tables.json`](#35-战利品表-loottablesjson)
  - [3.6 物品价值 `value/item_values.json`](#36-物品价值-valueitem_valuesjson)
  - [3.7 刷兵 `spawners.json` / `pointgroups.json`](#37-刷兵-spawnersjson--pointgroupsjson)
  - [3.8 权限 `permissions.json`](#38-权限-permissionsjson)
  - [3.9 网格背包 `grid/*`](#39-网格背包-grid)
  - [3.10 弹甲分级 `ballistic/*`](#310-弹甲分级-ballistic)
  - [3.11 解谜容器 `container/puzzle_containers.json`](#311-解谜容器-containerpuzzle_containersjson)
  - [3.12 交易行 `trade.json`](#312-交易行-tradejson)
- [§4 完整实战：从零建「废弃工厂」](#4-完整实战从零建废弃工厂)
- [§5 自检清单](#5-自检清单)
- [§6 排错表：症状 → 原因 → 改法](#6-排错表症状--原因--改法)
- [§7 附录：字段速查](#7-附录字段速查)

---

## §0 这份教程怎么用

### 0.1 三种配置入口，选一个就够

同一份配置有三个入口，**改哪个都一样**（都落到同一批 JSON 文件）：

| 入口 | 怎么进 | 适合谁 |
| --- | --- | --- |
| **游戏内终端** | 按 **P** → 点「搜打撤战局」/「撤离点」 | 想边看边改、不想记 JSON 的人 |
| **指令** | `/dn config edit raid`（或 `bomb` / `extract` / `loot` …） | 已经习惯指令的人 |
| **Web 编辑器** | `/dn web on` → 浏览器打开 | 要批量改、要复制粘贴的人 |
| **直接改 JSON** | 编辑 `config/deltanexus/...` 后 `/dn reload` | 要写脚本生成、或要改界面没暴露的字段 |

> 终端里的 22 个入口是 B10 改版后的样子：**只放配置，不放功能**。仓库/工作台/交易行这些功能入口各自有按键，不占终端的位置。

### 0.2 编辑器能改到什么程度

游戏内编辑器是 **schema 驱动**的：服务端把「当前 JSON + 字段结构」下发，客户端按字段类型画控件。
所以「编辑器里有没有这个字段」等价于「schema 里声明没声明」，不是「文件里有没有」。

| 能力 | 说明 |
| --- | --- |
| ✅ 标量字段 | 布尔 / 数字 / 字符串 / 枚举全部可改，数字有上下限夹取 |
| ✅ 嵌套对象 | 递归展开成 `§6` 分组标题，一路改到底 |
| ✅ 数组增删 | `+ 新增一项` / `§c✕` 删除；对象元素展开成多行子字段 |
| ✅ 字典增删 | `+ 新增键`（自动生成 `new_key` 占位键）/ `§c✕` 删除 |
| ⚠️ 数组项改名 | **不支持**。改名 = 删旧 + 加新，中途失败会丢数据 |
| ⚠️ 自由对象 | `by_dimension` 这类「键名任意、值结构任意」的对象只做只读展示 |

> 本节记录一个已经修掉的坑：B10 之前 `raid` 页的 schema 漏了 `team_extract_points`
> 和六个 `spawner_*`，导致**游戏内编辑器改不了刷兵**（Web 编辑器能改）。
> 现在已补齐，两边能力对齐。如果你在旧版本里遇到「编辑器里找不到刷兵」，那是这个 bug。

### 0.3 改完怎么生效

- **游戏内编辑器 / Web 编辑器**：点保存即生效，不用重启。编辑器保存时服务端会拿该模块自己的解析器**跑一遍往返校验**，校验不过直接拒写盘并把错误回给你——所以你不可能存进去一份「能写不能读」的配置。
- **手改 JSON**：必须 `/dn reload`（重载全部配置）。注意 `loot` 有单独入口 `/dn loot reload`。
- **`/dn raid create` / `extract create` 这类指令**：自己会 reload 对应文件，不用再敲一次。

> ⚠️ **战局定义改完要重启该局才生效**。正在跑的战局实例在启动那一刻就把定义拷进内存了，改文件不会热更到运行中的实例——先 `/dn raid stop <id>`，改，再 `/dn raid start <id>`。

---

## §1 系统地图：什么必配、什么可选

| 系统 | 文件 | 必配？ | 少了会怎样 |
| --- | --- | --- | --- |
| **战局定义** | `match/raids/<id>.json` | 🔴 **必配** | 大厅里没有这一局 |
| **撤离点** | `extract/points.json` | 🔴 **必配** | 进得去、出不来，只能等时长到被踢 |
| **战局全局** | `match/global.json` | 🔴 **必配** | 死亡盒、多开上限、手动退出全用出厂值（能跑，但你可能不知道规则） |
| **世界规则** | `world_rules.json` | 🔴 **必配** | `raid` / `extract` / `loot` 三位默认开，但一旦被人关过就全崩 |
| **战利品表** | `loot/tables.json` | 🔴 **必配** | 容器搜开是空的 |
| **物品价值** | `value/item_values.json` | 🔴 **必配** | 准入价值、撤离结算价值、战利品价值全是 100 |
| **刷兵** | `saves/<世界>/deltanexus/spawners.json` | 🟡 建议 | 局里没有 AI，纯 PVP 图可以不配 |
| **权限** | `permissions.json` | 🟡 建议 | 全部默认 true，谁都进得去 |
| **网格背包** | `grid/*.json` | 🟡 建议 | 用原版 3×3 背包，网格系统形同虚设 |
| **弹甲分级** | `ballistic/*.json` | 🟢 可选 | 不装 TACZ 就无所谓 |
| **解谜容器** | `container/puzzle_containers.json` | 🟢 可选 | 只有电脑/保险箱两种方块用到 |
| **交易行** | `trade.json` | 🟢 可选 | 交易行是空的 |

**一句话版本**：`raids` + `points` + `tables` + `item_values` 这四份是骨架，其余是血肉。

---

## §2 最小可玩闭环（照着抄 10 分钟）

目标：**一局、两个撤离点、一个能搜的箱子、一套能算的价值**。全部用指令，不用手写 JSON。

### 第 1 步：造一个战局壳子

```bash
/dn raid create factory
```

产出 `config/deltanexus/match/raids/factory.json`，**注意 `enabled` 是 `false`**——新战局默认关闭，这是故意的：让你先配完再开，避免半成品出现在大厅里。

```bash
/dn raid info factory
```

看一遍出厂值：时长 600 秒、单队伍 1~4 人、出生点 `(0.5, 64, 0.5)`、准入 `0 ~ 9223372036854775807`（= 不限）。

### 第 2 步：站到出生点，把出生点打进去

```bash
# 站到你想要的开局位置
/dn tool raid factory        # 拿一根「战局出生点棒」
# 右键脚下的方块
```

出生点棒**右键方块 = 追加一个出生点**，把你站的位置、朝向、俯仰全记下来。多打几个点就是多个出生位置。

> 为什么不用 `raid edit` 改坐标：`spawns` 是数组，`edit` 只能改标量字段。坐标请用**棒子**或**游戏内编辑器**。

### 第 3 步：造两个撤离点

```bash
/dn raid extract create north_gate
/dn raid extract create sewer

# 走到北门，站定
/dn raid extract pos north_gate
# 走到下水道口，站定
/dn raid extract pos sewer
```

`pos` 会用**你当前位置**画一个 11×11×5 的盒子（水平半径 5、高 4），并把形状锁定成 `box`。

> ⚠️ `pos` 只取水平半径 5，够「门口」不够「大区域」。要画大范围请用**撤离点棒**：`/dn tool extract north_gate` → 右键两个对角方块。

### 第 4 步：把撤离点挂到战局上

**这一步最容易漏，漏了就等于没有撤离点。**

```bash
/dn config edit raid factory
```

进编辑器后找到 **`extract_points`** 这一组，点 **「+ 新增一项」**，输入框里填 `north_gate`；
再点一次新增，填 `sewer`。保存。

> ⚠️ **`extract_points` 不能用 `/dn raid edit` 改**——它是数组，而 `edit` 只处理标量字段
> （`MatchCommand.applyEdit` 里没有数组分支，命中就返回失败）。`spawns` / `spawner_groups` /
> `hooks` 同理。数组只有三条路：**游戏内编辑器**、**Web 编辑器**、**直接改 JSON + `/dn reload`**。
>
> 撤离点是**全局定义**（`points.json` 里所有点），但**只有被战局 `extract_points` 引用的才在这个局里生效**。想让某队专属，用 `team_extract_points`（见 §3.1）。

### 第 5 步：给一个能搜的箱子

```bash
/dn loot table list          # 看有哪些表（出厂有一张 factory_lockers）
/dn loot binder factory_lockers   # 拿绑定器
# 右键一个带方块实体的容器（箱子/木桶/漏斗都行）
```

**绑定要求方块有方块实体**——纯方块（比如石头）绑不上，会报 `invalid_block`。

搜出来的内容来自 `loot/tables.json` 的 `factory_lockers`，出厂配置是一条 `currency` 80% 概率、500~2000。

### 第 6 步：开

```bash
/dn raid edit factory enabled true
/dn raid start factory
```

`start` 之后：

1. 大厅（按 **M**）里能看到 `factory`；
2. 点「加入」→ 服务端判准入价值 → 传送进局 → 执行 `hooks.on_join`；
3. 倒计时 `queue_min_wait_seconds`（出厂 30 秒，**最低 3 秒**）后进入 `RUNNING`；
4. 此时站进撤离点范围，HUD 右侧会出撤离点条目 + 方向箭头 + 距离；
5. `stay_seconds` 待满 → 自动结算撤离。

### 第 7 步：确认这七件事

跑一局，对着看：

- [ ] 大厅能看到 `factory`，人数区间是 `1-4`
- [ ] 能加入，进局后出现在你打的出生点上
- [ ] 箱子里能搜出东西（没钱 = `item_values` 没配，见 §3.6）
- [ ] HUD 右侧有撤离点、有箭头和距离
- [ ] 站进撤离点有「等待中 → 撤离中 N 秒 → 已撤离」的进度
- [ ] 撤离后背包战利品进了仓库（`loot_to_warehouse = true`）
- [ ] 时长到了没撤离 = 算阵亡（战利品按 `keep_on_death` 处理）

七条全绿，最小闭环就通了。剩下的是调优。

---

## §3 逐系统详解

### 3.1 战局定义 `match/raids/<id>.json`

**位置**：`config/deltanexus/match/raids/<id>.json`，一局一个文件，文件名 = 战局 id。

**出厂内容**（`/dn raid create` 写出来的就是这份，只是 `enabled` 为 `false`）：

```json
{
  "id": "factory",
  "display_name": "示例战局",
  "enabled": false,
  "dimension": "minecraft:overworld",
  "spawns": [
    { "x": 0.5, "y": 64.0, "z": 0.5, "yaw": 0.0, "pitch": 0.0, "weight": 1 }
  ],
  "extract_points": [],
  "duration_seconds": 600,
  "invulnerable_seconds": 0,
  "spawn_strategy": "random",
  "mid_join": { "enabled": true, "deadline_second": 300 },
  "death_rejoin": { "enabled": false, "max_times": 0 },
  "access_value": { "min": 0, "max": 9223372036854775807 },
  "team": {
    "min_teams": 1, "max_teams": 4,
    "min_size": 1, "max_size": 4,
    "queue_min_wait_seconds": 30
  },
  "multi_open": { "enabled": false, "max_concurrent": 1 },
  "inventory": {
    "snapshot_on_join": true,
    "keep_on_death": false,
    "loot_to_warehouse": true
  },
  "team_extract_points": {},
  "spawner_enabled": false,
  "spawner_world": "",
  "spawner_start_seconds": 0,
  "spawner_interval_seconds": 60,
  "spawner_groups": [],
  "spawner_max_alive": 0,
  "hooks": {
    "on_join": [], "on_start": [], "on_extract": [], "on_death": [], "on_end": []
  }
}
```

#### 必配字段

| 字段 | 含义 | 怎么改 | 坑 |
| --- | --- | --- | --- |
| `id` | 战局 id，`[a-z0-9_-]{1,64}` | 改文件名 = 改 id | 别用大写或中文 |
| `display_name` | 大厅里显示的名字 | `edit <id> display_name 废弃工厂` | **写人话，不写翻译键**（旧版写 `match.raid.xxx.name` 会被当字面量显示） |
| `enabled` | 是否出现在大厅 | `edit <id> enabled true` | 新建默认 `false` |
| `dimension` | 在哪个维度开 | `edit <id> dimension minecraft:overworld` | 写完整资源位置 |
| `spawns` | 出生点数组 | **用棒子**，别手改 | 空数组 = 玩家落在世界原点 |
| `extract_points` | 本局可用的撤离点 id | **编辑器**「+ 新增一项」（数组，`edit` 改不了） | **漏了这步 = 没有撤离点** |
| `duration_seconds` | 局时长（秒） | `edit <id> duration_seconds 900` | 出厂 600；最短 1，可到 `Integer.MAX_VALUE` |
| `team.*` | 队伍与人数 | `edit <id> team.min_teams 2`（点号可下钻一层） | **人数没有独立配置项**，见下 |

#### `team` 与人数的关系（常被问）

代码里没有 `min_players` / `max_players` 这两个字段，人数是**算出来的**：

```
minPlayers = min_teams × min_size
maxPlayers = max_teams × max_size
```

出厂 `1×1 = 1` 到 `4×4 = 16`，也就是**大厅显示「人数 1-16」**。

想「必须 4 人才能开」→ `min_teams 1` + `min_size 4`。
想「最多 8 人」→ `max_teams 2` + `max_size 4`。

> `queue_min_wait_seconds` 是**开局前的准备倒计时**（`IDLE → QUEUED → PREPARING → RUNNING` 里 PREPARING 那段），不是「排队等多久凑人」。代码里它是 `prepareDurationMs = max(3000, queue_min_wait_seconds × 1000)`——**最低 3 秒**，写 0 也是 3 秒。

#### 强烈建议配的字段

| 字段 | 出厂 | 说明 |
| --- | --- | --- |
| `spawn_strategy` | `random` | `random` 按 `weight` 加权随机；`sequential` 按数组顺序第 n 人拿 `spawns[n % size]`；`team` 同队整队从一处出。**别轻易改缺省值**——老图升级后出生点分布会变，玩家会以为地图变了 |
| `access_value.min` / `.max` | `0` / `Long.MAX_VALUE` | 准入价值区间。**只有 `min>0` 或 `max>0` 才真正设门槛**，两个都是 0 等于不限制。带进局的物品价值必须落在 `[min, max]` 内 |
| `invulnerable_seconds` | `0` | 开局无敌秒数，防「刚落地就被人架死」 |
| `mid_join` | 开 / 300 秒 | 允许开局 300 秒内中途加入。超过 `deadline_second` 就加不进来了 |
| `inventory.loot_to_warehouse` | `true` | 撤离时战利品**入库**（推荐）。设 `false` 就留在背包里带走 |
| `inventory.keep_on_death` | `false` | 死亡是否保留物品。`false` = 全掉（硬核），`true` = 保留（休闲） |
| `inventory.snapshot_on_join` | `true` | 进局时拍背包快照，撤离时「当前背包 − 快照」= 战利品增量。**关掉会导致带进去的东西被当成战利品入库** |

#### 可选字段

| 字段 | 出厂 | 说明 |
| --- | --- | --- |
| `death_rejoin` | 关 / 0 | 死亡后能否重入，`max_times` 是次数上限 |
| `multi_open` | 关 / 1 | 同一战局能否同时开多局，`max_concurrent` 上限受 `match/global.json` 的 `max_concurrent_instances` 二次限制 |
| `team_extract_points` | `{}` | 队伍专属撤离点，形状 `{"team-1": ["sewer"], "team-2": ["north_gate"]}`。语义是**追加**：实际可用 = 全局 `extract_points` ∪ 该队专属 |
| `hooks.*` | 空 | 见下 |

#### `hooks`：五个时机的指令钩子

```json
"hooks": {
  "on_join":    ["say %player% 进入了 %match%"],
  "on_start":   ["title @a title \"行动开始\""],
  "on_extract": ["say %player% 带着 %value% 撤离了"],
  "on_death":   ["say %player% 阵亡"],
  "on_end":     ["say 战局 %match% 结束"]
}
```

可用占位符：`%player%` `%match%` `%team%` `%dimension%` `%x%` `%y%` `%z%` `%value%`。

> 这些指令以**服务端控制台权限**执行，`hooks` 是给管理员用的，别开放给玩家编辑入口。

#### 刷兵字段（扁平的六个）

```json
"spawner_enabled": true,
"spawner_world": "",
"spawner_start_seconds": 10,
"spawner_interval_seconds": 60,
"spawner_groups": ["factory_mobs"],
"spawner_max_alive": 30
```

- `spawner_groups` 里的组名来自 `pointgroups.json`（§3.7），**不是**刷兵器名；
- 生效条件是 `enabled = true` **且** `groups` 非空，两个缺一个都不刷；
- `spawner_world` 留空 = 跟随战局 `dimension`；
- 这几个字段是**扁平**写在战局根上的，不是嵌套对象（历史原因，别照抄成 `"spawner": {...}`）。

---

### 3.2 撤离点 `extract/points.json`

**位置**：`config/deltanexus/extract/points.json`，全部撤离点在一份文件里。

**结构**：

```json
{
  "version": 1,
  "points": {
    "north_gate": {
      "display_name": "北门",
      "dimension": "minecraft:overworld",
      "shape": "box",
      "box": { "min_x": 100.0, "min_y": 64.0, "min_z": 100.0,
               "max_x": 110.0, "max_y": 70.0, "max_z": 110.0 },
      "enabled": true,
      "requirement": {
        "mode": "none",
        "levers": { "point_group": "", "need_all": false, "need_count": 0, "points": [] },
        "items": { "entries": [], "consume": false },
        "currency": { "amount": 0, "consume": false }
      },
      "time": { "warmup_seconds": 0, "open_seconds": 120, "stay_seconds": 5 },
      "settlement": "stay"
    }
  }
}
```

#### 形状：两种

| `shape` | 字段 | 判定 |
| --- | --- | --- |
| `box` | `box.min_x/min_y/min_z/max_x/max_y/max_z` | 六个值**缺一不可**，闭区间 `x∈[min,max]` 且 `y` 且 `z` |
| `cylinder` | `cylinder.x/y/z/radius/height` | 水平距离 `√(dx²+dz²) ≤ radius` 且 `y ∈ [y, y+height]` |

切换形状时**旧形状对象不会被自动清理**，但判定只看 `shape` 指定的那个，所以不影响；想干净就手动删。

#### 计时三段（`time`）

| 字段 | 出厂 | 含义 |
| --- | --- | --- |
| `warmup_seconds` | `0` | 玩家进入区域后，**开启前**要等的秒数。离开区域即从头计 |
| `open_seconds` | `120` | 开启后持续多少秒。**写 `0` = 永久开启** |
| `stay_seconds` | `5` | `settlement = stay` 时，需求满足后要**连续待满**多少秒 |

状态机是四段，HUD 会如实显示：

```
WAITING_WARMUP（暖机中）
      ↓ warmup 走完
WAITING_REQUIREMENT（等前置条件）
      ↓ 条件满足
COUNTING（撤离中 N 秒）
      ↓ stay 待满
DONE（已撤离）
```

**任何一步被打断都清零**：离开区域 → 回暖机；前置条件丢失（比如把需要的物品丢地上）→ 回 `WAITING_REQUIREMENT`，`stay` 计时立刻归零重来。

#### 前置条件（`requirement.mode`）

四种模式，**同一时刻只有一种生效**：

| `mode` | 用到的字段 | 说明 |
| --- | --- | --- |
| `none` | 无 | 无条件撤离。**新手图推荐这个** |
| `currency` | `currency.amount` + `consume` | 交钱撤离。`consume = true` 会真的扣钱 |
| `item` | `items.entries[{item, count}]` + `consume` | 交物品撤离，可要求多种物品 |
| `lever` | `levers.*` | 拉闸/按钮，见下 |

**`lever` 模式的两个来源**（B5 起）：

1. **自带坐标**（推荐）：`levers.points` 里直接写坐标，脱离刷兵点位组独立工作

   ```json
   "levers": {
     "point_group": "",
     "need_all": false,
     "need_count": 2,
     "points": [
       { "name": "lever_a", "x": 105.0, "y": 64.0, "z": 103.0, "radius": 3.0, "enabled": true },
       { "name": "lever_b", "x": 108.0, "y": 64.0, "z": 107.0, "radius": 3.0, "enabled": true }
     ]
   }
   ```

   判据：`need_all = true` 要全部触发；否则要触发满 `need_count` 个。

2. **回落点位组**：`point_group` 指向 `pointgroups.json` 里的组名。**只有自带坐标为空时才走这条路**。

加坐标用指令最省事：

```bash
/dn raid extract lever north_gate add lever_a          # 用你看向的方块
/dn raid extract lever north_gate add lever_b 108 64 107   # 或直接写坐标
/dn raid extract lever north_gate radius lever_a 3.0
/dn raid extract lever north_gate list
```

#### 结算方式（`settlement`）

| 值 | 含义 |
| --- | --- |
| `stay` | 待满 `stay_seconds` 就地撤离（**常用**） |
| `round_end` | 待满后不算撤离，等战局结束统一结算 |

#### 撤离时的固定动作顺序（改配置前必须知道）

1. **先扣成本**（`items.consume` / `currency.consume`）——所以「交出去的物品」不会被算成带出的战利品；
2. 算战利品增量 = 当前背包 − 进局快照；
3. 按 `inventory.loot_to_warehouse` 决定入库还是留包；
4. 清快照；
5. 把玩家移出战局；
6. 执行 `hooks.on_extract`；
7. 下发结果提示（HUD 显示 8 秒）。

> **玩家不需要按任何键**。撤离是服务端 `tick` 自动结算的——站进去、等，就行。客户端会通过 B8 的 HUD 显示方向箭头与距离，跨维度时不指引（显示「其他维度」）。

#### 只能通过编辑器改的字段

`/dn raid extract edit` 只认这几个：`display_name`、`enabled`、`dimension`、`shape`、`requirement.mode`、`time.warmup_seconds`、`time.open_seconds`、`time.stay_seconds`、`settlement`。

**`box.*`、`cylinder.*`、`requirement.currency.amount`、`requirement.items.entries`、`levers.*` 改不了**——坐标用 `pos` 或棒子，其余用游戏内编辑器 / Web / 手改 JSON。

---

### 3.3 战局全局 `match/global.json`

**位置**：`config/deltanexus/match/global.json`。这一份是**所有战局共享的**，改一次影响全部。

```json
{
  "raid": {
    "allow_manual_leave": false,
    "reset_skills_on_start": true,
    "max_concurrent_instances": 1
  },
  "bomb": {
    "allow_mid_leave": false,
    "reset_skill_cd_per_round": true
  },
  "death_box": {
    "enabled": true,
    "block": "minecraft:chest",
    "contents": "all",
    "owner_only": false,
    "owner_only_seconds": 0,
    "despawn_seconds": 0,
    "marker_glow": true,
    "fallback": "drop"
  }
}
```

| 段 | 字段 | 说明 |
| --- | --- | --- |
| `raid` | `allow_manual_leave` | 玩家能否主动退出战局。`false` = 只能撤离或阵亡（**硬核默认**） |
| | `reset_skills_on_start` | 开局是否重置技能（TACZ 等软依赖） |
| | `max_concurrent_instances` | **全局**同时开几局上限。战局自己的 `multi_open.max_concurrent` 是第二道闸，两个都过才开 |
| `death_box` | `enabled` | 死亡是否生成盒子。**这是本模组的死亡盒，与原版掉落独立** |
| | `block` | 盒子用什么方块，要写完整 id |
| | `contents` | `all` / 其它取值见编辑器下拉 |
| | `owner_only` + `owner_only_seconds` | 仅本人可开，以及多久后解禁。`0` = 永久仅本人 |
| | `despawn_seconds` | 多久后消失，`0` = 不消失 |
| | `marker_glow` | 是否发光标记 |
| | `fallback` | 盒子生成失败时的兜底（`drop` = 直接掉落） |

> 另外还有第 4 段 `match_permissions`（战局内禁用权限九类），**出厂文件里没有**，靠 `fromJson` 补默认值。要在文件里出现，用编辑器打开一次「战局·全局」页保存即可。

---

### 3.4 世界规则 `world_rules.json`

**位置**：`config/deltanexus/world_rules.json`。

```json
{
  "version": 1,
  "default": {
    "warehouse": true, "trade": true, "workbench": true, "special": true,
    "safe_box": true, "gear": true, "lore": true, "grid": true,
    "raid": true, "bomb": true, "loot": true, "extract": true,
    "ballistic": true, "bullet": true, "loot_search": true,
    "container": true, "manufacture": true
  },
  "by_dimension": {}
}
```

**17 个开关**，按维度可覆盖。搜打撤直接依赖三位：

| 开关 | 关掉的后果 |
| --- | --- |
| `raid` | 玩家点「加入战局」直接被拒 |
| `extract` | 撤离点不响应，**拉闸也不响应** |
| `loot` | 容器打不开/不搜刮 |

改法：

```bash
/dn world list                                     # 看全部 17 位当前值
/dn world set minecraft:overworld raid true        # 单维度改一位
/dn world reset minecraft:overworld                # 该维度全部恢复默认
/dn raid world list                                # 只看搜打撤相关的三位
```

`by_dimension` 里**只写与默认不同的位**，缺位跟随 `default`：

```json
"by_dimension": {
  "minecraft:the_nether": { "raid": false, "extract": false }
}
```

> 这一位是**运行时现查**的，改完立即生效，不用重启战局。

---

### 3.5 战利品表 `loot/tables.json`

**位置**：`config/deltanexus/loot/tables.json`。当前是 **v4** 结构（PhatLoots 式递归树）。

```json
{
  "version": 4,
  "tables": {
    "factory_lockers": {
      "display_name": "工厂储物柜",
      "reset_seconds": 3600,
      "global": false,
      "loot_list": [
        {
          "type": "collection",
          "name": "主池",
          "probability": 100.0,
          "lower_number_of_loots": 1,
          "upper_number_of_loots": 3,
          "roll_for_each": false,
          "loot_list": [
            { "type": "item", "probability": 50.0,
              "item": { "id": "minecraft:iron_ingot", "count_min": 1, "count_max": 4 } },
            { "type": "item", "probability": 20.0,
              "item": { "id": "minecraft:diamond", "count_min": 1, "count_max": 1 } },
            { "type": "currency", "probability": 80.0,
              "amount_min": 500, "amount_max": 2000 }
          ]
        }
      ]
    }
  }
}
```

#### 表级字段

| 字段 | 出厂 | 说明 |
| --- | --- | --- |
| `display_name` | 缺省 = 表 id | 容器标题。**写人话**，不写翻译键 |
| `reset_seconds` | 缺省 | 搜空后多久重置。**`0` = 永不重置**。上限 86400 |
| `global` | 缺省 `false` | `false` = **每人独立**（A 搜完 B 还能搜）；`true` = 全服共享一份 |
| `loot_list` | — | 唯一被识别的树。v3 的 `auto_loot` / `break_and_respawn` / `loot_conditions` / `triggers_default` **已删除**，写了也不认 |

#### 节点类型（`type`）

| `type` | 必填 | 说明 |
| --- | --- | --- |
| `collection` | `loot_list` + `lower/upper_number_of_loots` + `roll_for_each` | 子池。可以无限嵌套 |
| `item` | `item.id`、`count_min/count_max` | 发物品。可选 `item.name` / `item.lore` / `item.nbt`、`tiered`、`auto_enchant`、`generate_name` |
| `currency` | `amount_min/amount_max` | 发钱 |
| `command` | `command` | 执行指令，`%player%` 替换成玩家名 |

#### 概率语义（**这里最容易理解错**）

- `probability` 是 **0~100 的百分数**，不是 0~1；
- 在 `roll_for_each = true` 的集合里：每个子项**各自**按自己的概率独立判定一次；
- 在 `roll_for_each = false`（**默认**）的集合里：先随机抽 `lower..upper` 次，每次以子项 `probability` 当**权重**挑一个。

所以上面那个例子：`roll_for_each = false`、`1~3` 次，权重 50/20/80 → 大约每次 33%/13%/53%。**把 `probability` 当成「权重」而不是「出率」**。

想「每项独立按概率出」→ 把 `roll_for_each` 改成 `true`，此时 `lower/upper` 不再起作用。

#### 绑定到方块

```bash
/dn loot bind factory_lockers            # 绑定你看向的方块
/dn loot bind factory_lockers 100 64 100 minecraft:overworld   # 或指定坐标
/dn loot unbind                          # 解绑
/dn loot info                            # 查看看向的方块绑了哪张表
```

绑定关系存在**方块实体的 capability** 里，随方块 NBT 存盘，不写 config。

**要求方块有方块实体**：箱子、木桶、漏斗、熔炉都可以；石头、玻璃不行。

#### 打开方式（`openmode`）

```bash
/dn loot openmode direct    # 直接开（默认）
/dn loot openmode lock      # 需要撬锁
/dn loot openmode decrypt   # 需要解密
```

#### 试抽与重置

```bash
/dn loot table list                       # 全部表
/dn loot table info factory_lockers       # 单表详情
/dn loot table reset-seconds factory_lockers 3600
/dn loot table global factory_lockers true
/dn tool loot factory_lockers             # 拿试抽棒：右键方块只回显，不真发放
/dn loot reset                            # 清看向方块的搜刮记录（冷却也清）
/dn loot reset <pos> <pos2>               # 清两角围成的盒子里所有容器
/dn loot reset minecraft:overworld        # 清整个维度
```

---

### 3.6 物品价值 `value/item_values.json`

**位置**：`config/deltanexus/value/item_values.json`。**这套数值同时驱动三件事**：准入价值判定、撤离结算价值、战利品价值汇总。不配，全是 100。

```json
{
  "version": 1,
  "default": 100,
  "by_id": {
    "minecraft:diamond": 5000,
    "minecraft:netherite_ingot": 8000,
    "minecraft:emerald": 1200,
    "minecraft:gold_ingot": 800,
    "minecraft:iron_ingot": 300
  },
  "by_tag": {
    "#minecraft:logs": 20,
    "#minecraft:planks": 15,
    "#forge:ores": 120
  },
  "by_size": [
    { "w": 3, "h": 3, "value": 800 },
    { "w": 2, "h": 2, "value": 300 }
  ],
  "from_trade_price": { "enabled": true, "ratio": 0.5 }
}
```

#### 查表优先级（从上到下，命中即停）

```
by_id  >  by_tag  >  by_size  >  from_trade_price  >  default
```

- `by_id`：精确物品 id；
- `by_tag`：物品标签，写 `#` 前缀。**多条 tag 同时命中时取字典序最小者**（保证结果与集合迭代顺序无关）；
- `by_size`：按**网格面积 `w × h`** 精确匹配，不是「小于等于」；
- `from_trade_price`：按交易行价 × `ratio` 折算，`ratio` 夹在 `[0,1]`；
- `default`：兜底。

#### 配置准入门槛

`item_values.json` 只给单件价值，**门槛在战局里**：

```bash
/dn raid edit factory access_value.min 0
/dn raid edit factory access_value.max 200000
```

判定逻辑（`meetsAccess`）：

```
carried < min              → 拒绝（REASON_VALUE）
max == Long.MAX_VALUE      → 放行
carried <= max             → 放行
否则                        → 拒绝
```

> `carried` 是玩家**带进局**的全部物品价值之和。想让「富哥进不了新手图」，就设 `max`；想让「光屁股进不了高级图」，就设 `min`。

---

### 3.7 刷兵 `spawners.json` / `pointgroups.json`

**位置**：`saves/<世界名>/deltanexus/spawners.json` 与 `pointgroups.json`。

> ⚠️ 这两个文件**不在 `config/` 下**，在**存档目录**里。所以：换存档 = 换刷兵配置；同一个 `config` 配多存档，各存档的刷兵互不影响。

#### `pointgroups.json`：组 → 点位名

```json
{
  "factory_mobs": ["spot_a", "spot_b", "spot_c"],
  "boss_room": ["spot_boss"]
}
```

#### 与战局接线

战局的 `spawner_groups` 填**组名**（不是点位名）：

```bash
/dn config edit raid factory
```

进「刷兵」分组后：

| 字段 | 填什么 |
| --- | --- |
| 启用刷兵 | 打开 |
| 刷兵点位组 | `+ 新增一项` → `factory_mobs` |
| 刷兵间隔（秒） | `60` |
| 存活上限 | `30` |

> ⚠️ **不能用 `/dn raid edit`**：`spawner_groups` 是数组，`edit` 只认标量字段，
> 命中数组一律返回失败。另外五个刷兵字段虽然都是标量、`edit` 技术上能改，
> 但为了口径统一，**刷兵一律走编辑器 / Web / 直接改 JSON**。

生效条件：`spawner_enabled = true` **且** `spawner_groups` 非空。

#### 运行期入口（B5 恢复的，只读）

```bash
/dn spawner list                # 全部刷兵器
/dn spawner info factory_mobs   # 单器详情
/dn spawner run factory_mobs    # 立即触发一次
/dn spawner dry-run factory_mobs  # 试运行，不真刷
/dn spawner log                 # 刷兵日志
```

> **刷兵的增删改不在指令里**——B5 只恢复了运行入口，配置编辑走 Web 编辑器 + 标记棒。这是刻意的：刷兵数据结构复杂（点位/组/规则），指令树表达不了。

---

### 3.8 权限 `permissions.json`

**位置**：`config/deltanexus/permissions.json`。

```json
{
  "op_exempt": true,
  "default_warehouse": true,
  "default_workbench": true,
  "default_special": true,
  "default_safe_box": true,
  "default_trade": true,
  "default_gear": true,
  "default_match_play": true,
  "default_match_admin": false,
  "default_key_pack_edit": false,
  "players": {}
}
```

搜打撤相关的两位：

| 位 | 出厂 | 作用 |
| --- | --- | --- |
| `default_match_play` | `true` | 普通玩家能否进战局 |
| `default_match_admin` | `false` | 普通玩家能否用战局管理指令 |

单人/小服想「所有人都能开局」→ 把 `default_match_admin` 改 `true`，或者给 OP。

> 这一层之外还有**战局内禁用权限九类**（`match_permissions`），是另一套闸，配在 `match/global.json` 与战局 JSON 里。两套是**叠加**关系，不是替代。

---

### 3.9 网格背包 `grid/*`

搜打撤的「搜刮 → 背包 → 撤离入库」全链路都走网格系统。**不配能用原版 3×3，但那就没有这个模组的意义了。**

| 文件 | 作用 | 必配项 |
| --- | --- | --- |
| `grid/deltanexus-sizes.json` | 物品占格 `{"minecraft:iron_ingot":{"w":1,"h":1}}` | 常用大件（枪、甲）的尺寸 |
| `grid/grid_classes.json` | 稀有度颜色 + 每件物品归类 + 搜刮时长 | `classes` 四档 RGB |
| `grid/upgrade_tree.json` | 仓库/安全箱升级曲线 | 至少一级，否则升不了 |
| `grid/gear.json` | 胸挂/背包装备定义 | 要让玩家有容器可换 |
| `grid/recipes/<组>/<配方>.json` | 制造配方 | 要用工作台才配 |

`grid_classes.json` 的 `classes` 是 **RGB 三元组**（0~255），不是 ARGB：

```json
"classes": {
  "common":    [92, 96, 104],
  "rare":      [52, 110, 190],
  "epic":      [150, 86, 210],
  "legendary": [214, 158, 60]
}
```

> `search_seconds`（搜刮单格耗时）是 `items` 里的**独立键**，不要塞进 `classes` 的颜色数组里（W21 踩过）。

---

### 3.10 弹甲分级 `ballistic/*`

**不装 TACZ 就整段跳过。**

| 文件 | 内容 |
| --- | --- |
| `ballistic/bullets.json` | 弹种 × 等级 → 穿甲/肉伤倍率，外加 6×6 矩阵与爆头/四肢倍率 |
| `ballistic/magazines.json` | 弹匣/枪械允许装什么弹、容量覆盖 |

`bullets.json` 的数值是**倍率**，不是定值：

- `armor_penetration` / `armor_damage` / `flesh_damage` 在 `tiers[]` 里；
- `matrix[]` 是 6×6 的「弹药等级 × 护甲等级」交叉表，每格给 `flesh_multiplier` 与 `armor_damage_multiplier`；
- `headshot_multiplier`（出厂 1.5）/ `limb_multiplier`（出厂 0.75）是全局乘数。

`magazines.json` 的规则：

```json
{
  "version": 1,
  "default_allow": true,
  "magazines": [
    { "id": "tacz:ak47", "ammo_ids": ["tacz:762x39"], "ammo_tags": [], "capacity": 30 }
  ]
}
```

- `id` = **弹匣或枪械的物品 id**；
- `ammo_ids` / `ammo_tags` 都空 = 不限制；
- `capacity > 0` 覆盖 TACZ 自己的容量；
- `default_allow = false` 时，**没命中任何规则的物品一律禁止装填**（想做成「只允许白名单」就靠这个）。

---

### 3.11 解谜容器 `container/puzzle_containers.json`

**位置**：`config/deltanexus/container/puzzle_containers.json`。键是**方块 id**。

出厂两个：`deltanexus:computer`（数字解密）与 `deltanexus:safe`（转盘锁）。

```json
{
  "version": 1,
  "containers": {
    "deltanexus:computer": {
      "kind": "computer_decrypt",
      "loot_table": "factory_lockers",
      "slots": 27,
      "attempts": 3,
      "lockout_seconds": 60,
      "puzzle": { "digits": 4, "auto_crack_ms": 60000, "max_misses": 0 }
    },
    "deltanexus:safe": {
      "kind": "safe_lock",
      "loot_table": "factory_lockers",
      "slots": 27,
      "attempts": 3,
      "lockout_seconds": 60,
      "puzzle": {
        "columns": 5, "rows": 6, "target_row": 2, "hint": "active",
        "rows_per_second": 2.2, "speed_gain_per_column": 0.15,
        "perfect_tolerance_rows": 0.28, "hit_window_rows": 0.5,
        "max_misses": 0, "miss_cooldown_ms": 800, "auto_unlock_ms": 60000,
        "alphabet": "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
      }
    }
  }
}
```

| 字段 | 说明 |
| --- | --- |
| `kind` | `computer_decrypt` / `safe_lock`，决定用哪套小游戏 |
| `loot_table` | 解谜成功后开哪张战利品表（**必须存在于 `loot/tables.json`**） |
| `slots` | 容器格数 |
| `attempts` | 允许失败几次，用完进入 `lockout_seconds` 冷却 |
| `puzzle.digits` | 电脑密码位数 |
| `puzzle.columns/rows` | 保险箱转盘网格 |
| `puzzle.target_row` | 目标行（对齐到这一行才算对） |
| `puzzle.hint` | `active` = 显示提示 |
| `puzzle.rows_per_second` | 基础滚动速度 |
| `puzzle.speed_gain_per_column` | 每对一列加速多少 |
| `puzzle.perfect_tolerance_rows` | 完美判定容差 |
| `puzzle.hit_window_rows` | 命中窗口宽度 |
| `puzzle.auto_unlock_ms` | 多久后自动解锁（`0` = 永不） |
| `puzzle.alphabet` | 生成密码用的字符集 |

> 这两个方块 `deltanexus:computer` / `deltanexus:safe` 在 0.6.0 已从注册表移除，但配置条目仍在加载时被**过滤保留**——`container/computer` 与 `container/safe` 的历史条目不会报错，也不会生效。要真用解谜容器，得自己注册方块。

---

### 3.12 交易行 `trade.json`

**位置**：`config/deltanexus/trade.json`（**在根下，不在 `trade/` 子目录**——B7 踩过这个坑）。

```json
{
  "version": 1,
  "settings": {
    "multiplier": 1.0,
    "feed_refresh_interval_s": 600,
    "eval_timeout_ms": 20,
    "sell_enabled": true,
    "sell_spread_guard": "warn",
    "refill_amount": 1,
    "empty_refill_enabled": false,
    "empty_refill_amount": 1,
    "empty_refill_interval_s": 60,
    "timer_refill_enabled": false,
    "timer_refill_amount": 1,
    "timer_refill_interval_s": 600
  },
  "categories": [],
  "goods": []
}
```

对搜打撤最相关的两项：

- **`sell_enabled`**：玩家能不能卖东西。搜打撤「搜完卖钱」的循环靠它；
- **`multiplier`**：全局价格倍率。调经济不动单件价，动这里。

补货三段（`refill` / `empty_refill` / `timer_refill`）是三个独立机制，可以同时开，也可以全关（= 卖完就没了）。

---

## §4 完整实战：从零建「废弃工厂」

目标：**双撤离点、一个免费一个收费、带刷兵、带钩子**。全部指令可直接粘贴，坐标按你的地图改。

### 4.1 建战局

```bash
/dn raid create abandoned_factory
/dn raid edit abandoned_factory display_name 废弃工厂
/dn raid edit abandoned_factory dimension minecraft:overworld
/dn raid edit abandoned_factory duration_seconds 900
/dn raid edit abandoned_factory invulnerable_seconds 5
/dn raid edit abandoned_factory spawn_strategy sequential
/dn raid edit abandoned_factory team.min_teams 1
/dn raid edit abandoned_factory team.max_teams 4
/dn raid edit abandoned_factory team.min_size 1
/dn raid edit abandoned_factory team.max_size 4
/dn raid edit abandoned_factory team.queue_min_wait_seconds 20
/dn raid edit abandoned_factory access_value.min 0
/dn raid edit abandoned_factory access_value.max 200000
/dn raid edit abandoned_factory mid_join.deadline_second 300
/dn raid edit abandoned_factory inventory.loot_to_warehouse true
```

此时 `/dn raid info abandoned_factory` 应显示：时长 900、人数 1-16、准入 0~200000。

### 4.2 打三个出生点

```bash
/dn tool raid abandoned_factory
# 站到位置 A，右键脚下方块
# 站到位置 B，右键脚下方块
# 站到位置 C，右键脚下方块
```

`spawn_strategy = sequential` 时，第 1/2/3 个人依次从 A/B/C 出，第 4 个人回到 A。

### 4.3 建两个撤离点

**北门（免费，快速）**：

```bash
/dn raid extract create north_gate
# 走到北门，站定
/dn raid extract pos north_gate
/dn raid extract edit north_gate display_name 北门
/dn raid extract edit north_gate time.stay_seconds 5
/dn raid extract edit north_gate time.open_seconds 0
```

`open_seconds = 0` = **永久开启**，随时能走。

**下水道（收费，慢但安全）**：

```bash
/dn raid extract create sewer
# 走到下水道口，站定
/dn raid extract pos sewer
/dn raid extract edit sewer display_name 下水道
/dn raid extract edit sewer time.warmup_seconds 5
/dn raid extract edit sewer time.stay_seconds 10
/dn raid extract edit sewer time.open_seconds 300
```

收费这一项 `edit` 改不了，进编辑器改：

```
P → 撤离点 → sewer → requirement.mode = currency
                    → requirement.currency.amount = 500
                    → requirement.currency.consume = true
```

或者直接改 JSON（`points.json` 里 `sewer` 的 `requirement` 段）。

### 4.4 挂到战局

```bash
/dn config edit raid abandoned_factory
```

在编辑器里把 `extract_points` 新增两项：`north_gate`、`sewer`，保存。

然后回游戏 `/dn raid info abandoned_factory` 复核——`extract_points` 必须是 `2`（info 打的是**个数**，
不是 id 列表；要核对 id 用编辑器或直接看 `match/raids/abandoned_factory.json`）。**漏了这步，两个点都白建。**

> 为什么不给 `edit` 加数组支持：数组的「改第几项」需要客户端与服务端对下标达成一致，
> 而配置随时可能被另一端改动，下标错位会静默改错元素。编辑器的增删走独立包
> （`C2SCfgArrayPacket`），只传「哪个数组 + 第几项」，服务端自己决定新元素内容。

#### 4.4.1 想让两队走不同的撤离点（可选）

假设你想要「进攻方只能走北门，防守方只能走下水道」，用 `team_extract_points`：

```bash
/dn config edit raid abandoned_factory
```

在 `队伍专属撤离点` 分组里：

1. 点 `+ 新增键` → 出现占位键 `new_key`
2. 进 `match/raids/abandoned_factory.json` 把它改成 `team-1`（编辑器不支持改键名，见 §0.2）
3. 展开 `team-1` 的数组 → `+ 新增一项` → `north_gate`
4. 再加一个键 `team-2`，数组里加 `sewer`

结果长这样：

```json
"extract_points": ["north_gate", "sewer"],
"team_extract_points": {
  "team-1": ["north_gate"],
  "team-2": ["sewer"]
}
```

语义是**追加不是替换**：实际可用 = 全局 `extract_points` ∪ 该队专属。
所以上面这样配，两队其实都能用两个点——想真正隔离，全局那个要留空：

```json
"extract_points": [],
"team_extract_points": {
  "team-1": ["north_gate"],
  "team-2": ["sewer"]
}
```

队伍 id 形如 `team-1`、`team-2`（`TeamAllocator.TEAM_ID_PREFIX = "team-"`，按分配顺序递增）。
注意 `/dn raid info` **不打印队伍 id 列表**，它打的是 `team` 的人数区间（`1-4/1-4`）；
要核对队伍 id 只能进局看 HUD，或直接看 `match/raids/abandoned_factory.json` 里自己写的键。

写错的队伍 id 不会报错，只是那一队拿不到额外撤离点（回落全局）。

### 4.5 配战利品

```bash
/dn loot table name factory_lockers 废弃工厂储物柜
/dn loot table reset-seconds factory_lockers 3600
/dn loot binder factory_lockers
# 右键每个要能搜的箱子
```

要给这局单独的池子就新建一张表（编辑器 → 战利品 → 新增表），然后 `/dn loot bind <新表id>`。

### 4.6 配价值与准入

```bash
# 确认价值表不是全 100
/dn tool value
# 右键手上物品，看估算值
```

如果全 100，说明 `item_values.json` 没配（§3.6）。

### 4.7 接刷兵（可选）

```bash
# 刷兵在编辑器里改（spawner_groups 是数组，/dn raid edit 改不了）
/dn config edit raid abandoned_factory
#   → 启用刷兵 = 开
#   → 刷兵点位组 = + 新增一项 → factory_mobs
#   → 开局延迟 = 10
#   → 刷兵间隔 = 90
#   → 存活上限 = 24
```

前提是 `pointgroups.json` 里有 `factory_mobs` 这个组，且组里的点位名在 `spawners.json` 里真实存在。

### 4.8 接钩子（可选）

编辑器 → 搜打撤战局 → `abandoned_factory` → `hooks.on_extract`，加一条：

```
say %player% 带着 %value% 的价值从 %match% 撤离了
```

### 4.9 开

```bash
/dn raid edit abandoned_factory enabled true
/dn raid start abandoned_factory
```

### 4.10 验收

| 检查项 | 期望 |
| --- | --- |
| `/dn raid info abandoned_factory` | 时长 900、准入 0~200000、两个撤离点 |
| 大厅（M） | 显示「废弃工厂」，人数 1-16 |
| 加入后 | 落在 A/B/C 之一，按顺序分配 |
| 开局前 | 20 秒准备倒计时（不是 3 秒说明 `queue_min_wait_seconds` 生效了） |
| 箱子 | 搜得出铁/钻石/钱 |
| 北门 | 直接「撤离中 5 秒」 |
| 下水道 | 先暖机 5 秒 → 要 500 块 → 撤离中 10 秒 |
| 撤离后 | 战利品进仓库，HUD 显示结算 8 秒 |
| 阵亡 | 生成死亡盒（`death_box.enabled = true`） |

---

## §5 自检清单

上线前逐条打勾。**每一条都对应一个真实踩过的坑。**

### 战局

- [ ] `enabled = true`（新建默认是 `false`）
- [ ] `spawns` 非空，且坐标在你地图的可行走面上
- [ ] `dimension` 写的是**完整资源位置**（`minecraft:overworld`，不是 `overworld`）
- [ ] `display_name` 是**人话**，不是翻译键
- [ ] 人数区间算过了：`min_teams × min_size` 到 `max_teams × max_size`
- [ ] `queue_min_wait_seconds` 不是 0（会被夹到 3 秒，但别指望更短）
- [ ] `extract_points` 里至少一个点，且 id 拼写与 `points.json` 完全一致

### 撤离点

- [ ] `enabled = true`（出厂 `true`，但 `run/config` 里的 `example` 是 `false`，别照抄）
- [ ] `dimension` 与战局一致（不一致永远判定不在范围内）
- [ ] `box` 六个值齐全，`min < max`
- [ ] `shape` 与存在的对象匹配（`shape = cylinder` 但只写了 `box` → 判定失败）
- [ ] `time.open_seconds` 不是 0 以外的小数（它是整数秒）
- [ ] `requirement.mode` 不是 `lever` 却留着 `point_group` → 无害但会误导
- [ ] 用了 `lever` 模式：`points` 非空，或 `point_group` 指向真实存在的组

### 世界规则

- [ ] `raid` / `extract` / `loot` 三位在你跑图的维度上是 `true`
- [ ] `by_dimension` 里没有意外的 `false`
- [ ] 改完不需要重启，但 `/dn world list` 要复查一遍

### 战利品

- [ ] 表 id 与 `/dn loot bind` 用的一致
- [ ] 绑定的方块**有方块实体**
- [ ] `loot_list` 里至少一个非空 `collection`
- [ ] `probability` 是 0~100，不是 0~1（写 0.5 等于 0.5%）
- [ ] `roll_for_each = false` 时把 `probability` 当**权重**理解
- [ ] `reset_seconds = 0` 是不是你想要的（= 永不重置）

### 价值

- [ ] `by_id` 里至少覆盖你的主要战利品
- [ ] `by_size` 是**精确面积**匹配，不是上限
- [ ] 准入 `min`/`max` 没有两个都是 0（那是「不限制」）
- [ ] `max` 是 `9223372036854775807` 时表示无限

### 生效

- [ ] 手改 JSON 后 `/dn reload` 了
- [ ] 改战局定义后 `/dn raid stop` + `/dn raid start` 了
- [ ] 看服务端日志有没有 `[DN] 摸金战局定义解析失败，已跳过`（有 = 这份 JSON 语法错，整局消失）

---

## §6 排错表：症状 → 原因 → 改法

| 症状 | 最可能的原因 | 改法 |
| --- | --- | --- |
| 大厅里看不到战局 | `enabled = false`，或 JSON 解析失败 | `edit <id> enabled true`；查日志 `摸金战局定义解析失败` |
| 大厅能看到但点加入没反应 | `world_rules.raid` 被关 | `/dn world list` 确认；`/dn world set <维度> raid true` |
| 加入被拒，提示价值 | `access_value` 区间不含你的携带价值 | 调 `access_value.min/max`，或清背包 |
| 加入被拒，提示人数满 | `maxPlayers = max_teams × max_size` 算小了 | 调 `max_teams` 或 `max_size` |
| 加入被拒，提示阶段 | 战局不在 `IDLE/QUEUED`，且 `mid_join` 窗口已过 | 等下一局，或调 `mid_join.deadline_second` |
| 进局后掉在世界原点 | `spawns` 空 | 用出生点棒打点 |
| 站进撤离点没反应 | 该点没被 `extract_points` 引用 | 编辑器里给 `extract_points` 新增该点 id（`edit` 改不了数组） |
| 站进撤离点没反应（2） | `world_rules.extract` 被关 | `/dn world set <维度> extract true` |
| 站进撤离点没反应（3） | 维度或坐标对不上 | `/dn raid extract info <点id>` 核对 |
| HUD 显示「其他维度」 | 撤离点与玩家不在同一维度 | 改 `dimension` |
| 一直「等待中」不进入撤离 | 前置条件没满足（钱/物品/拉闸） | 看 HUD 的需求摘要；`/dn raid extract lever <id> list` 查拉闸进度 |
| 撤离中反复归零 | 中途离开了区域，或需求物品被丢 | 站定别动，别丢东西 |
| 撤离了但背包是空的 | `loot_to_warehouse = true` 且没开仓库 | 打开仓库（默认键需自己设，或 `/dn open warehouse`） |
| 带进去的东西被当成战利品 | `snapshot_on_join = false` | 改回 `true` |
| 容器搜开是空的 | 表没绑、表是空的、或 `world_rules.loot` 被关 | `/dn loot info` 查绑定；`/dn loot table info` 查内容 |
| 绑不上方块 | 方块没有方块实体 | 换成箱子/木桶/漏斗 |
| 搜过就再也不能搜 | `reset_seconds = 0` | 设成 3600 之类；或 `/dn loot reset` 手动清 |
| 搜刮后别人搜不到 | `global = true` | 改 `false` 让每人独立 |
| 价值全是 100 | `item_values.json` 没配或解析失败 | 补 `by_id`；查日志 |
| 局里没有 AI | `spawner_enabled = false` 或 `spawner_groups` 空 | 两个都要配；组名要存在于 `pointgroups.json` |
| 改了战局配置没生效 | 运行中的实例用的是启动时快照 | `stop` 再 `start` |
| 撤离点坐标改了但判定没变 | `edit` 改不了坐标 | 用 `pos` 或撤离点棒 |
| 终端里找不到某页 | B10 后终端只放配置，功能入口在按键上 | 功能用对应按键；配置在终端 22 个入口里 |

---

## §7 附录：字段速查

### 战局 `match/raids/<id>.json`

| 路径 | 类型 | 出厂 | 范围/取值 |
| --- | --- | --- | --- |
| `id` | string | — | `[a-z0-9_-]{1,64}` |
| `display_name` | string | 「示例战局」 | 人话 |
| `enabled` | bool | `false` | — |
| `dimension` | string | `minecraft:overworld` | 资源位置 |
| `spawns[]` | array | 1 个点 | `x/y/z/yaw/pitch/weight` |
| `spawns[].weight` | int | `1` | ≥0 |
| `extract_points[]` | string[] | `[]` | 撤离点 id |
| `team_extract_points` | object | `{}` | `{teamId: [点id]}`，每队 ≤64 个、≤64 队 |
| `duration_seconds` | int | `600` | 1 ~ `Integer.MAX_VALUE` |
| `invulnerable_seconds` | int | `0` | 0 ~ 86400 |
| `spawn_strategy` | enum | `random` | `random` / `sequential` / `team` |
| `mid_join.enabled` | bool | `true` | — |
| `mid_join.deadline_second` | int | `300` | 0 ~ MAX |
| `death_rejoin.enabled` | bool | `false` | — |
| `death_rejoin.max_times` | int | `0` | 0 ~ 1024 |
| `access_value.min` | long | `0` | ≥0 |
| `access_value.max` | long | `Long.MAX_VALUE` | ≥min |
| `team.min_teams` | int | `1` | 1 ~ 1024（编辑器 1~64） |
| `team.max_teams` | int | `4` | 1 ~ 1024 |
| `team.min_size` | int | `1` | 1 ~ 1024 |
| `team.max_size` | int | `4` | 1 ~ 1024 |
| `team.queue_min_wait_seconds` | int | `30` | 0 ~ 86400（实际最低 3 秒） |
| `multi_open.enabled` | bool | `false` | — |
| `multi_open.max_concurrent` | int | `1` | 1 ~ 1024 |
| `inventory.snapshot_on_join` | bool | `true` | — |
| `inventory.keep_on_death` | bool | `false` | — |
| `inventory.loot_to_warehouse` | bool | `true` | — |
| `spawner_enabled` | bool | `false` | — |
| `spawner_world` | string | `""` | 空 = 跟随 `dimension` |
| `spawner_start_seconds` | int | `0` | 0 ~ 604800 |
| `spawner_interval_seconds` | int | `60` | 0 ~ 604800 |
| `spawner_groups[]` | string[] | `[]` | 组名 |
| `spawner_max_alive` | int | `0` | ≥0 |
| `hooks.on_join/on_start/on_extract/on_death/on_end` | string[] | `[]` | 指令模板 |

### 撤离点 `extract/points.json` → `points.<id>`

| 路径 | 类型 | 出厂 | 说明 |
| --- | --- | --- | --- |
| `display_name` | string | 点 id 美化 | HUD 显示 |
| `dimension` | string | `minecraft:overworld` | 必须与战局一致 |
| `enabled` | bool | `true` | — |
| `shape` | enum | `box` | `box` / `cylinder` |
| `box.min_x/min_y/min_z/max_x/max_y/max_z` | double | `0,64,0 → 10,70,10` | 六个缺一不可 |
| `cylinder.x/y/z` | double | — | 底面圆心 |
| `cylinder.radius` | double | — | 水平半径 |
| `cylinder.height` | double | — | 从 `y` 往上 |
| `requirement.mode` | enum | `none` | `none`/`lever`/`item`/`currency` |
| `requirement.levers.point_group` | string | `""` | 回落用组名 |
| `requirement.levers.need_all` | bool | `false` | 全部触发？ |
| `requirement.levers.need_count` | int | `0` | 需要几个 |
| `requirement.levers.points[]` | array | `[]` | `name/x/y/z/radius/enabled` |
| `requirement.items.entries[]` | array | `[]` | `{item, count}`，count 1~64 |
| `requirement.items.consume` | bool | `false` | 是否扣掉 |
| `requirement.currency.amount` | long | `0` | ≥0 |
| `requirement.currency.consume` | bool | `false` | 是否扣钱 |
| `time.warmup_seconds` | int | `0` | 0 ~ 86400 |
| `time.open_seconds` | int | `120` | 0 = 永久 |
| `time.stay_seconds` | int | `5` | 0 ~ 86400 |
| `settlement` | enum | `stay` | `stay` / `round_end` |

### 世界规则 17 位（顺序即位图契约，不可插中间）

```
1  warehouse      仓库
2  trade          交易行
3  workbench      工作台
4  special        特勤处
5  safe_box       安全箱
6  gear           背包装备
7  lore           全局 lore
8  grid           网格背包
9  raid           搜打撤
10 bomb           爆破
11 loot           战利品
12 extract        撤离点
13 ballistic      弹甲
14 bullet         子弹分级
15 loot_search    搜刮
16 container      解谜容器
17 manufacture    制造
```

### 常用指令速查

```bash
# 战局
/dn raid list
/dn raid info <id>
/dn raid create <id>
/dn raid delete <id>
/dn raid start <id> | stop <id> | reset <id>
/dn raid edit <id> <字段> <值>
/dn raid kick <id> <玩家>
/dn raid forcejoin <id> <玩家>

# 撤离点
/dn raid extract list
/dn raid extract info <id>
/dn raid extract create <id>
/dn raid extract delete <id>
/dn raid extract pos <id>
/dn raid extract enable|disable <id>
/dn raid extract edit <id> <字段> <值>
/dn raid extract lever <id> list|add|remove|radius|enable|disable|clear

# 战利品
/dn loot table list | info <id> | reload
/dn loot table name <id> <名字> | clear-name <id>
/dn loot table reset-seconds <id> <秒>
/dn loot table global <id> <true|false>
/dn loot bind <表id> [坐标] [维度]
/dn loot unbind [坐标] [维度]
/dn loot info [坐标] [维度]
/dn loot openmode <direct|lock|decrypt> [坐标] [维度]
/dn loot binder <表id>
/dn loot reset [坐标] [坐标2] [维度]

# 世界规则
/dn world list | help
/dn world set <维度> <功能id> <true|false>
/dn world reset <维度>
/dn raid world list|set|reset

# 工具棒
/dn tool raid <战局id>
/dn tool extract <撤离点id>
/dn tool loot <表id>
/dn tool spawner <刷兵器名>
/dn tool value
/dn tool rule <维度> <功能id>
/dn tool teleport <撤离点id>

# 刷兵运行入口（只读）
/dn spawner list | info <名> | run <名> | dry-run <名> | log

# 配置入口
/dn config edit raid          # 搜打撤战局
/dn config edit extract       # 撤离点
/dn config edit loot          # 战利品
/dn config edit value         # 物品价值
/dn config edit worldrules    # 世界规则
/dn config edit matchglobal   # 战局·全局
/dn config edit ballistic     # 弹甲
/dn config edit magazines     # 弹夹
/dn config edit puzzle        # 解谜容器
/dn config edit trade         # 交易行
/dn config edit gridclass     # 网格分类
/dn config edit upgrade       # 升级树
/dn config edit sizes         # 物品尺寸
/dn reload                    # 重载全部
```

---

## 写在最后

这份教程覆盖的是「一局能跑通」的完整链路。还有两块**没有**展开，因为它们不属于搜打撤本身：

- **网格背包的完整规则**（占格、装备容器、升级树）——单独一篇；
- **战局内禁用权限九类**（`match_permissions`）——那是权限系统的分支。

如果按本文配完还有哪一步跑不通，先去 §6 排错表对症状，再查服务端日志里有没有 `[DN]` 开头的 WARN——配置解析失败**不会崩服**，只会安静地把那份定义跳过，这是刻意的设计，也意味着你必须看日志。
