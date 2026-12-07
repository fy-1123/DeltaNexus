# 配置工具现状清单（0.6.1，2026-12-08）

> **这份文档的用途**：给你一份「现在到底有哪些配置工具、各自能改什么、哪里改不了」的准确底稿，
> 你对着它提「我需要的配置工具列表」。
>
> **所有数字与清单都是本次实测**（`grep` / 逐文件读 / 实际配置文件内容），不是从旧文档抄的。
> 数据截止：`B13`（删爆破 + 空维度多实例 + 转正式版）之后、`docs/STATUS.md` 的最新状态。
>
> 如果你只想看结论，跳到 §7「缺口汇总」；想逐条勾，从 §2 开始。

---

## 0. 一句话现状

配置的**存储**已经很完整（15 个 schema 页 + 17 个 Web 页签 + 4 个专用页覆盖了绝大部分 JSON），
但配置的**入口**分散在五套互不相通的东西里：终端 GUI、`/dn config`、`/dn admin`、Web 编辑器、7 根工具棒。

- **能改的**：15 页字段级编辑 + 门禁/战利品/DFS/世界规则四个专用页 + 7 根棒的场景内操作。
- **只有 Web 能改的**：`permissions.json` / `grid/gear.json` / `trade-stock.json`（游戏内没有入口）。
- **完全没有界面的**：3 个 —— `global.json`（刷兵全局）/ `logging.json`（刷兵日志）/ `dfs/dfs_link.json`（DFS 联动，只有指令）。
- **难改的**：字段规模大的页（`raid` 58 项、`extract` 48 项、`trade` 41 项）只有「滚动 + 找」，没有搜索。
- **看不见的**：只有 `extract` / `raid` 两页会把对象画到世界上（B12-E），其余全靠脑补。

---

## 1. 五个入口一览

| 入口 | 怎么进 | 覆盖什么 | 权限 |
| --- | --- | --- | --- |
| **终端 GUI** | 按 `P` 或裸 `/dn` | 16 个配置页 + 3 个辅助（HUD 编辑器 / 教程 / 按键）= 19 个入口 | 服务端判 OP 2 |
| **`/dn config`** | `/dn config world\|loot\|door\|dfs\|edit <页> [文件]` | 4 个专用页 + 15 页通用编辑器 | 跟随各页 |
| **`/dn admin`** | `/dn admin <子指令>` | 镜像 29 个管理类指令（`open` / `raid` / `perm` / `world` / `spawner` / `tool` …；`bomb` 已随 B13-A 删除） | 各子指令自判 |
| **Web 编辑器** | `/dn web on` 后浏览器打开 | 17 个页签（7 个 `cfg*` + 10 个数据页） | `web-editor.yml` + 本进程开关 |
| **7 根工具棒** | 创造页「三角联结：辅助工具」取，右键 | 场景内就地增删改（撤离点 / 出生点 / 刷兵点 / 战利品表 / 价值 / 世界规则 / 传送；包点与拆弹点随 B13-A 删除） | OP 2 |

> ⚠️ **终端 GUI 的 19 个入口**：match 3 个（`raid` / `matchglobal` / `extract`）、
> items 7 个（`loot` / `value` / `puzzle` / `trade` / `gridclass` / `upgrade` / `sizes`）、
> system 6 个（`worldrules` / `lore` / `safebox` / `dfs` / `workbenches` / 门禁）、
> assist 3 个（HUD 编辑器 / 教程 / 按键）。
> 门禁走的是专用页 `DnDoorConfigScreen`，不是 schema 页。
> **`bomb` 入口已在 B13-A 随爆破一起删除**（原 match 4 个 → 3 个，总入口 20 → 19）。

---

## 2. 15 个 schema 页（游戏内通用编辑器 `/dn config edit <页>`）

字段数按 `CfgSchemas` 里 `CfgField.*(` 的实际调用数统计（含嵌套节点，所以比「顶层字段」多）。

| # | 页 id | 中文名 | 字段节点 | 目标文件 | 有世界场景 | 主要改什么 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | `raid` | 搜打撤战局 | **58** | `match/raids/*.json` | ✅ | 出生点、时长、队伍、准入价值、撤离点、多开与背包规则、**战局范围 `bounds`** |
| 2 | `matchglobal` | 战局·全局 | 18 | `match/global.json` | ❌ | 离场、技能重置、死亡盒、九类战局内禁用权限 |
| 3 | `extract` | 撤离点 | **48** | `extract/points.json` | ✅ | 坐标盒、暖机与倒计时、结算方式、拉闸需求 |
| 4 | `loot` | 战利品 | 29 | `loot/tables.json` | ❌ | 每张表的清单、刷新秒数、是否全局共享 |
| 5 | `worldrules` | 世界规则 | 5 | `world_rules.json` | ❌ | 14 个功能开关（默认 + 按维度覆盖） |
| 6 | `value` | 物品价值 | 11 | `value/item_values.json` | ❌ | 默认值、按 id、按标签、按尺寸 |
| 7 | `puzzle` | 解谜容器 | 9 | `container/puzzle_containers.json` | ❌ | 方块对应战利品表、格子数、尝试次数、冷却 |
| 8 | `trade` | 交易行 | **41** | `trade.json` | ❌ | 价格倍率、刷新间隔、买卖开关、补货规则 |
| 9 | `gridclass` | 网格分类 | 5 | `grid/grid_classes.json` | ❌ | 稀有度颜色、搜索时长、物品到分类映射 |
| 10 | `upgrade` | 升级树 | 20 | `grid/upgrade_tree.json` | ❌ | 仓库/安全箱每级费用、解锁格子、所需材料 |
| 11 | `lore` | 全局 lore | 10 | `core/global_lore.json` | ❌ | 按物品或标签追加说明行 |
| 12 | `safebox` | 安全箱限制 | 5 | `core/safe_box_restrictions.json` | ❌ | 哪些物品不能放、最多放几个 |
| 13 | `dfs` | DFS 改枪台 | 5 | `dfs/dfs_workbench.json` | ❌ | 总开关、兑换比、兑换上下限 |
| 14 | `sizes` | 物品尺寸 | 4 | `grid/deltanexus-sizes.json` | ❌ | 每个物品占几格（宽 × 高） |
| 15 | `workbenches` | 工作台 | 5 | `core/workbenches.json` | ❌ | id、显示名、配方目录 |

**合计 273 个字段节点。**

> **B13-A 删掉的是 `bomb` 页（56 项）**，所以 16 → 15 页、323 → 273 项。
> `raid` 从 49 涨到 58 是 B13-C 加的 `bounds` 六键（`min_x/min_y/min_z/max_x/max_y/max_z`）与同批补齐的字段；
> `matchglobal` 从 21 降到 18 是 B13-A 删掉了 `bomb` 那组（`allow_mid_leave` / `reset_skill_cd_per_round`）。

### 2.1 编辑器本身缺的能力（关键词实测，`DnConfigScreen.java` 1,074 行）

| 能力 | 有没有 | 证据 |
| --- | --- | --- |
| 搜索 / 筛选字段 | ❌ | `search` / `filter` 零命中 |
| 字段说明（hint） | ❌ | `hintKey` 零命中；schema 里 63 个 hint 键**一条都没显示** |
| 恢复默认值 | ❌ | 无 defaults 下发，`S2CCfgSchemaPacket` 只有 6 个字段 |
| 未保存标记 + 关闭确认 | ❌ | `dirty` 零命中；`onClose()` 直接 `super.onClose()` |
| 撤销 | ❌ | `undo` 零命中 |
| 范围可视化（滑块） | ❌ | `slider` 零命中；`min`/`max` 只用于保存时夹值 |
| 分组折叠 | ❌ | `collapse` / `expand` 零命中 |
| 校验提示 | ❌ | `validate` 零命中 |

> 面板尺寸 400×300，一屏约 13 行 → `raid`（58 项）要滚四屏半。

---

## 3. 4 个专用页（不走 schema）

| 入口 | 界面类 | 数据源 | 能做什么 |
| --- | --- | --- | --- |
| `/dn config world` | `DnWorldRuleScreen` | `ClientWorldRuleState` + `C2SSetWorldRulePacket` | 14 个开关，按「通用 / 搜打撤」两组；点即生效（乐观更新） |
| `/dn config loot` | `DnLootConfigScreen` | `ClientLootConfigState` + 4 个 Loot 包 | 两页签：表字段（标题/刷新/共享）+ 条目树（增删集合与条目、概率、数量） |
| `/dn config door` | `DnDoorConfigScreen` | `ClientDoorConfigState` + `C2SDoorEditPacket` | 两页签：登记受管门（瞄准登记 / 一次性开关 / 删除）+ 卡定义（保存/删除/给一张） |
| `/dn config dfs` | `DnDfsWorkbenchScreen` | `ClientDfsWorkbenchState` | 四字段：总开关、兑换比、最多降低、最多提升；「恢复原版」按钮 |

> **门禁的数据不在 config 目录**：存在 `saves/<世界>/deltanexus/doors.json`，是**世界存档数据**，
> 所以它不能走 `/dn config edit`（那套只读写 `config/deltanexus/`）。

---

## 4. Web 编辑器（17 个页签）

| 页签 | 中文名 | 改什么 |
| --- | --- | --- |
| `sec-settings` | 全局设置 | 服务器级默认值与开关（默认激活页） |
| `sec-grid` | 格式背包 | 容量与格子规则 |
| `sec-workbench` | 工作台管理 | 等级、解锁条件、配方可见性 |
| `sec-recipe` | 配方管理 | 材料、产出、解锁条件 |
| `sec-tree` | 升级树 | 前置、消耗、收益 |
| `sec-safe` | 安全箱 | 格子数量、放行类别、取出规则 |
| `sec-player` | 玩家数据 | 按在线列表或搜索定位玩家，直接改数值 |
| `sec-perm` | 权限管理 | 玩家 / 权限组与指令权限等级 |
| `sec-trade` | 交易行 | 商品、价格与库存 |
| `sec-lore` | 全局 lore | 按物品 id 追加说明行 |
| `sec-cfgmatch` | 搜打撤配置 | 选 raid 文件，编辑出生点、撤离点、队伍适用撤离点、准入价值 |
| `sec-cfgmatchglobal` | 战局全局 | 四组通用配置 + 九类战局内禁用权限 |
| `sec-cfgdoor` | 门禁 | 登记受管门与卡定义（需服务端在线） |
| `sec-cfgextract` | 撤离点 | 每个点一张卡片，可增删/复制/按玩家坐标一键取点 |
| `sec-cfgloot` | 战利品 | 选表 → 容器标题与冷却 → 掉落条目（点摘要行展开） |
| `sec-cfgdfs` | DFS 改枪台 | 兑换比与上下限（`-1` = 不限制、`-2` = 沿用原版公式） |
| `sec-cfgworldrules` | 世界规则 | 通用/搜打撤两组开关 |

> ⚠️ **Web 与游戏内覆盖面不重合**：Web 17 个页签里 7 个是 `cfg*`（对应游戏内的 `raid`/`matchglobal`/`extract`/`loot`/`worldrules`/`dfs` + 门禁专用页），
> 另外 10 个是「数据页」（`settings`/`grid`/`workbench`/`recipe`/`tree`/`safe`/`player`/`perm`/`trade`/`lore`）。
> **只有游戏内能改**：`value`（物品价值）/ `puzzle`（解谜容器）/ `gridclass`（网格分类）/ `upgrade`（升级树）/ `sizes`（物品尺寸）/ `workbenches`（工作台）。
> **只有 Web 能改**：`permissions.json` / `grid/gear.json` / `trade-stock.json` / 配方（`grid/recipes/*`）/ 玩家数据 / 全局设置。

---

## 5. ★ 七个没有游戏内编辑界面的配置（缺口清单）

> 其中 3 个连 Web 也没有，4 个只有 Web 或只有指令。

| 文件 | 现状内容 | 谁在读 | 现在怎么改 | 缺什么 |
| --- | --- | --- | --- | --- |
| `core/hud.json` | HUD 布局（锚点/偏移/面板宽/分页/四个显示开关） | `DnHudConfig` | `/dn hud anchor\|offset\|size\|page\|seconds\|toggle` 或 `HudEditorScreen` | **不在 `/dn config edit` 的 15 页里**；Web 也没有页 |
| `global.json` | 刷兵全局（`enabled` / 黑名单世界 / 四项上限） | `spawner/GlobalConfig` | **只能手改文件** | 无界面、无指令 |
| `logging.json` | 刷兵日志（级别 + 五个开关 + 文件路径） | `spawner/LogConfig` | `/dn spawner log [level]` **只能改级别** | 五个开关与路径无入口 |
| `dfs/dfs_link.json` | DFS 联动（`raid_enabled` / `home_takeover`） | `compat/dfs/DfsLinkConfig` | `/dn dfs link [raid\|home <bool>]` | 有指令，但不在任何界面里 |
| `grid/gear.json` | 胸挂与背包定义（**当前是空对象 `{}`**） | `grid/GearConfig` | Web `sec-grid`「装备（胸挂 / 背包）」段（`/api/gear/set`） | **游戏内无 schema 页**（只有 Web）；且没有示例条目 |
| `permissions.json` | 九类权限全局默认 + 玩家覆盖 | `server/PermissionManager` | `/dn perm ...` 或 Web `sec-perm` | **游戏内无 schema 页**（只有 Web） |
| `trade-stock.json` | 交易行各商品当前库存 | `trade/TradeStockStore` | Web `sec-trade` 的「全部补货 / 分类补货 / 单个补货」（`/api/trade/stock`、`/api/trade/refill`） | **游戏内无入口** |

> 另有 `match/raids/*.json` 之外的 `grid/recipes/<工作台>/<配方>.json` —— Web `sec-recipe` 能改，
> 游戏内没有对应页。

---

## 6. 7 根工具棒与 9 种选择界面

### 6.1 七根棒（`ToolStickItem.Mode`）

| 棒 | 物品 id | 分组 | 右键方块做什么 |
| --- | --- | --- | --- |
| 撤离点棒 | `extract_stick` | 搜打撤 | 在点上方登记/编辑撤离点 |
| 出生点棒 | `raid_spawn_stick` | 搜打撤 | 往战局的 `spawns` 里加一个出生点 |
| 刷兵点棒 | `spawner_point_stick` | 搜打撤 | 往刷兵点组里加一个点 |
| 战利品棒 | `loot_roll_stick` | 战利品 | 给方块绑定战利品表 / 掷一次 |
| 价值棒 | `value_stick` | 战利品 | 回显手持物品价值 |
| 世界规则棒 | `world_rule_stick` | 世界 | 对目标维度翻某一位 |
| 传送棒 | `teleport_stick` | 世界 | 直接传送到目标 |

### 6.2 ★ 七根棒都要先「绑定目标」

`ToolStickItem` 的类 javadoc 逐字：

> 目标信息写在物品 NBT（见 `TAG_*` 常量），既可由选择界面写、也可由 `/dn tool ...` 指令写，
> `useOn` 只认 NBT，两条路径完全一致。

含义：**棒子不知道「你现在想配哪个战局」**，必须先在选择界面挑一个（或先敲指令），
否则右键只会弹选择界面。这是「表单思维」留在物品上的最后一处。

### 6.3 9 种选择界面

| 类 | 常量 | 用途 |
| --- | --- | --- |
| `S2CToolSelectOptionsPacket` | `KIND_LOOT_TABLE = 0` | 选战利品表 |
| | `KIND_EXTRACT = 1` | 选撤离点 |
| | `KIND_RAID = 2` | 选战局 |
| | `KIND_SPAWNER = 3` | 选刷兵点组 |
| `ToolSelectKinds` | `KIND_EXTRACT_EDIT = 6` | 撤离点编辑动作 |
| | `KIND_EXTRACT_SHAPE = 7` | 撤离点形状 |
| | `KIND_EXTRACT_REQUIREMENT = 8` | 撤离点拉闸需求 |
| | `KIND_EXTRACT_TIME = 9` | 撤离点时间参数 |
| | `KIND_SPAWNER_MODE = 10` | 刷兵模式 |
| | `KIND_RULE_DIM = 13` | 选维度 |
| | `KIND_RULE_FEATURE = 14` | 选功能位 |
| | `KIND_TELEPORT = 15` | 传送目标 |
| | `KIND_LOOT_ROLL = 16` | 战利品掷取 |

> ★ **4 / 5 号是空洞**（原 `KIND_BOMB_SPAWNER` / `KIND_BOMB_GROUP`，B13-A 删除后改成 `KIND_RESERVED_4` / `KIND_RESERVED_5`）。**刻意不补**——`kind` 是线上编码，
> 挪号会让旧客户端把「选点位组」当成「选刷兵器」。11 / 12 同理（原两个 bomb 定义 kind），
> 现由 `ToolSelectKinds` 直接跳过，`isIntermediate` 里已无对应项。

### 6.4 点位显示

`PointMarkerService`（`TAG_ENABLED = "dn.point.markers"`，`REQUIRED_PERMISSION = 2`）：
`/dn tool` 打开开关后，世界里画出生点（金）/ 撤离点（绿）/ 刷兵点（灰），
最远 256 格、最多 64 个。（`PointMarkersTypes` 现只有 `TYPE_SPAWN = 0` / `TYPE_EXTRACT = 1` / `TYPE_SPAWNER = 2` 三种；包点 / 拆弹点 / 购买区随 B13-A 删除。）

---

## 7. ★ 缺口汇总（按「你现在想做什么」排列）

### 7.1 想改一个文件但找不到入口

| 想改 | 现在只能 | 建议 |
| --- | --- | --- |
| 刷兵全局上限 | 手改 `global.json` | 进 schema 或 Web |
| 刷兵日志五个开关 | 手改 `logging.json` | 扩 `/dn spawner log` 或进 Web |
| 胸挂背包定义（游戏内） | Web `sec-grid`（`/api/gear/set`） | 游戏内无入口；且 `gear.json` 无示例条目 |
| 交易行补货（游戏内） | Web `sec-trade` | 游戏内无入口 |
| 权限全局默认（游戏内） | `/dn perm` 或 Web | 游戏内加 schema 页 |
| HUD 布局（游戏内） | `/dn hud` 或 HUD 编辑器 | 已经能做，但不在 15 页清单里，容易找不到 |
| DFS 联动开关 | `/dn dfs link` | 有指令无界面 |

### 7.2 想在界面上做的事，现在做不到

| 想做的事 | 现状 |
| --- | --- |
| 在 58 项里找某个字段 | 只能滚（无搜索） |
| 知道这个字段是干什么的 | 看不到（63 个 hint 键一条没显示） |
| 改错了想恢复原值 | 没有「恢复默认」，也没有撤销 |
| 知道改了什么还没保存 | 没有 dirty 标记，ESC 直接丢 |
| 知道数字的合理范围 | 看不到 `min`/`max`，只有保存时静默夹值 |
| 把一大段折叠起来 | 无折叠，`raid` 页 23 个顶层字段全展开 |
| 在世界上看到战利品表/价值/分类配在哪 | 只有 `extract`/`raid` 两页有场景 |

### 7.3 想「就地配」但棒子要求先绑目标

七根棒全部要求先选目标（NBT），而不是「点哪儿配哪儿」。
方块 / 物品 / HUD 三种「载体」目前都还没做（B12-E 只做了「把已有配置画到世界上」）。

### 7.4 数据层面缺的东西

- `grid/gear.json` 是空对象 `{}`，没有示例条目 → 服主不知道该写什么格式（Web 能改，但界面是空的，得先自己填一条）。
- `defaultFor` 的 `worldrules` 分支返回**当前值**不是默认值，`default` 分支返回空对象
  → 想做「恢复默认」必须先补这两个分支。

---

## 8. 相关文档

| 想知道 | 看 |
| --- | --- |
| 每个字段的详细含义 | `docs/GUIDE-RAID-CONFIG.md`（1400+ 行，面向使用者） |
| 0.6.0 逐批次改了什么 | `docs/CHANGELOG-0.6.0.md` |
| 0.6.0 按功能域的现状 | `docs/V0.6-FULL-CHANGES.md` |
| 构建/测试/打包状态 | `docs/STATUS.md` |
| 为什么这样设计 | `docs/DECISIONS.md`（D-69 ModularUI 移除、D-70 四界面重画、D-71 颜色收敛、D-72 配置场景、**D-73 删爆破 + 空维度多实例**） |
| 架构与模块划分 | `HANDOVER.md` |
| 面向玩家的功能说明 | `README.md` |

---

## 附：本次顺带修掉的过时文案

写这份文档时发现 lang 里还有 B12-A 之前的计数，已一并改正（`build/b12f-lang-fix.py`）：

| 键 | 旧 | 新 |
| --- | --- | --- |
| `msg.dn.config.edit.title` | 通用配置编辑器（18 个配置页） | （15 个配置页，B13-A 再减 1） |
| `msg.dn.config.page.worldrules.desc` | 世界规则 17 个开关 | 世界规则 14 个开关（B13-A 再减 1） |
| `gui.dn.tutorial.s1.body` | 所以 18 个配置页共用同一套界面 | 所以 15 个配置页共用同一套界面 |
| `msg.dn.help` | 通用编辑器 18 页 / 世界规则开关（17 项） | 15 页 / 14 项 |

同步改了 `TutorialScreen.java:26` / `DeltaNexus.java:134` / `PacketHandler.java:381` 三处注释。
