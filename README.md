# 三角联结（DeltaNexus）

Minecraft 1.20.1 / Forge 47.4.x 的搜打撤 + 制造 + 仓储整合模组，缩写 `dn`，兼容 Mohist。  
当前版本 **`0.6.38`**（正式版）；模组 ID `deltanexus`；指令前缀 `/dn`；配置目录 `config/deltanexus/`；网络协议 `dn6`。

## 功能总览

- **仓库 / 安全箱**：仓库按行滚动（默认 12 行，上限 64 行 = 576 格），0 级初始解锁 9 格，升级树逐级解锁，界面内嵌安全箱；安全箱默认 1×1、最大 3×3，按行×列解锁，支持 NBT 限制。
- **格式背包 / 网格内核**：玩家背包、仓库、安全箱与注册容器由 `GridStore`（只存锚点）管理；物品按占用尺寸占格、跨格渲染，`R` 旋转，同类可叠加，锁定格不可落位；未配置尺寸一律 1×1。快捷栏 1–9 格无视尺寸，主背包前 5 格只收 1×1 普通物品。物品尺寸与类背景色可配。
- **装备物品化**：胸挂（默认 4×3）/ 背包（默认 6×4）是自带网格容器的装备物品，内容随 NBT 携带；容器界面内右键装备可弹浮动窗口；可嵌套（最多 7 层，只接受胸挂 / 背包）。手搓装备用 `/dn gear` 登记。
- **特勤处**（顶栏最后一页，两个子标签）：**设施升级**（仓库 / 安全箱升级，材料不足可一键补全）与**制作台**（选工作台 → 配方 → 详情；制造 / 制造中 / 领取三态，离线计时，从背包与仓库扣料）。
- **交易行**：系统商店，目录默认空，管理员逐件上架；支持 NBT 规格与 key 匹配、耐久要求、公式价格（Rhino 沙箱）、库存上下限与补货；卖出在仓库界面完成（可回收已装备容器内部）。货币四选一：`scoreboard`（默认 `dn_money`）/ `vault` / `playerpoints` / `nexus`（模组内置 **N币**，余额存 `saves/<世界>/deltanexus/economy.json`，long 存储、无外部依赖；`/dn econ` 查看 / 转账，管理员 `/dn econ give|take|set`，`/dn setting currency nexus` 切换）。
- **物品 Lore（虚 lore）**：客户端 `ItemTooltipEvent` 实时渲染，不写物品 NBT；含按交易行现价追加的价格行与 `core/global_lore.json` 全局规则。
- **搜打撤战局**：`match/raids/<id>.json` 定义（出生点 / 撤离点 / 时长 / 准入价值 / 队伍 / `spawner_*` 刷兵 / `bot_fill_enabled` + `bot_pool` 人机）；服务端权威匹配；开局时把圈定的 `bounds` 复制到 `deltanexus:matches` 空维度，每局一格（默认间距 1024）；同一战局同一时间只允许一个实例（旧 `multi_open` / `max_concurrent_instances` 已移除）。局内 HUD 显示阶段 / 剩余时间 / 队伍 / 准入价值。出生点策略默认「同队共用一处」（每队随机抽点，不同队尽量不撞）；撤离点支持 `extract_probabilities` 概率（每局至少保留 1 个必出，其余按概率随机启用）。
- **撤离点与结算**：`extract/points.json` 支持 box / cylinder 区域，需求（无 / 拉杆 / 物品 / 货币），warmup / open / stay 三段时间 + `round_seconds`（round_end 倒计时），stay / round_end 两种结算：`stay` = 连续停留达标自动撤离；`round_end` = 满足需求（仅拉杆模式）后开窗，拉闸即开始共享倒计时，到点后仍在撤离点范围内的全部在局玩家一起撤离，每局最多开启 `max_opens` 次（默认 1，≤0 不限制，次数用完该点本局关闭）。35 期起每个出生点可带可选 `extract_points` 白名单，玩家从该出生点出生后只能使用白名单里的撤离点（空 = 不限制；队伍专属撤离点 `team_extract_points` 已移除）。撤离点与拉闸点画在 **Xaero 世界地图**上：左键点图标 = 标记/取消，点另一个 = 切换；屏幕保留已标记点图标与距离。连续停留达标自动结算（扣成本 → 战利品入库或计价 → 离局 → 执行 `on_extract`）。玩家站进撤离点范围时屏幕上方中央出现「即将撤离」提示框：暖机 / 停留阶段用绿色七段数码管显示剩余倒计时（分:秒），等待条件阶段显示「等待中…」；离开范围或结算后立即消失，不需要先标记该点。提示框位置与大小可在 HUD 编辑器里直接拖动预览或调偏移 / 缩放（50%–200%，存 `hud.json` 的 `extract_prompt_offset_x` / `extract_prompt_offset_y` / `extract_prompt_scale`）。地图配置详情页有「图形编辑」入口：全屏 2D 俯视画布，可视化摆出生点、撤离点（框 / 圆柱）、记录边界与概率。
- **战利品（v4）与绑定容器**：`loot/tables.json`（表级 `display_name` / `reset_seconds` / `reset_mode` / `global` / `auto_bind` + `loot_list`）；绑定存方块实体 capability `deltanexus:loot_binding`，用绑定器或 `/dn loot bind`；右键打开后自动逐格揭开（真物品留在槽里自己拿）。**自动绑定**：表上 `auto_bind` 列出方块 id（或 `#方块标签`）时，未手动绑定的该种方块玩家第一次右键就会自动绑定并打开（已手动绑定的不覆盖，仅带方块实体的方块生效）；可在战利品表编辑页「自动绑定」栏或 `/dn loot table auto-bind <id> <方块 id…>` 配置。刷新方式三选一：`time` 搜空后按 `reset_seconds` 冷却、`match` 每局一次（开局与终局自动清空本局记录，一局内同一个箱子只能搜一次）、`never` 永不刷新。`global=true` 时本局 / 冷却与剩货全服共享，`false` 时每人各自一次。打开方式：`direct` / `lock`（密码锁）/ `decrypt`（电脑解密）。默认示例表只带物品 / 货币掉落，不再附带 `command` 掉落。
- **小游戏**：保险箱密码锁（5 列滚动文字压线锁定，5 列全固定开锁；`lock_demo.json`）、电脑解密（摩斯电码转数字；`decrypt_demo.json`）；两者都有可关闭的自动解锁进度条。
- **DFS 联动**：未装自动隐藏；`dfs/dfs_link.json` 四个开关——`raid_enabled` / `home_takeover` / `special_ops_disabled` / `unlimited_reselect`，与改枪台总开关 / 兑换比 / 兑换上下限（`dfs/dfs_workbench.json`）一起在「设置 → DFS 联动」页编辑（开关点一下立即提交，数字按保存提交）；装了 DFS 且未禁用 DFS 特勤处时，顶栏出现「干员」页签：在本模组界面内直接列出 DFS 干员（立绘预览 / 技能说明 / 选择确认），不再跳转到 DFS 整屏；战局进行中该页签不可打开（战局结束后恢复）。
- **人机预设**：`match/bot_presets.json`（最多 128 个；干员 / 数量 / 权重 / 难度倍率 / 属性覆盖），`/dn botpreset` 管理；开局按权重从 `bot_pool` 抽，只填空队，改完下一局生效。
- **刷兵 / 刷怪器**：数据层在配置目录 `spawner/`（`spawners.json` 刷兵器 + `groups.json` 点池：`points` 命名点、`groups` 点名组，刷兵器的 `points` 用点名或 `g:组名` 引用，`count` 只接受固定值 / 区间）；由战局 `spawner_*` 字段调度（`RaidSpawnerDriver`）。管理入口「设置 → 刷怪器管理」（OP2，三页签：刷兵器 / 点池 / 2D 画布，支持新建 / 删除 / 启用 / 试运行），旧指令 `/dn spawner help|list|info|run|dry-run|log` 保留并与管理页共用同一份数据。旧世界存档 `saves/<世界>/deltanexus/spawners.json` + `pointgroups.json` 首次加载时自动迁移进配置目录（内联点并入点池、旧 `point:` / `pointgroups` 拆成点组引用），旧文件原地只读保留不删不改名；坏配置拒绝加载并保留原文件，不会把原文件覆盖成空配置。
- **门禁**：`/dn config door` 管理受管门与卡定义；耐久卡的发卡回执与动作栏提示正确显示「数量 + 卡名」，物品提示里显示「耐久：剩余/上限」（旧卡无上限时只显示剩余）。
- **配置棒单页表单（33/34/36 期）**：36 期起配置棒只剩搜打撤组 4 根（撤离点 / 战局出生点 / 刷兵点 / 门卡绑定），战利品组（战利品试抽棒、物品价值查询棒）与世界组（世界规则快捷棒、传送标记棒）已删除。撤离点棒 / 刷兵点棒右键空气打开**一张单页表单**（下拉选择框、文本框、开关、按钮、信息行一屏排开）；撤离点棒只保留「选战局 → 选该战局的撤离点（或新建）→ 切形状 / 圈选区域 / 打开详细配置」，详细配置在地图配置页（J）选中撤离点后点「详细配置」（显示名 / 启用 / 形状 / 坐标 / 需求 / 结算 / 时间四项 / 每局次数 / 出现概率）；刷兵点棒表单选刷兵器 / 录入模式（单点或矩形区域）/ 区域步长并显示已有点位。写盘后立即推送地图快照并刷新全息预览；单列表选择界面只服务战利品绑定器 / 战局出生点棒 / 门卡绑定棒。
- **界面与入口**：`H` 打开**开始游戏**页。顶栏常驻五个页签：**开始游戏 / 仓库 / 干员（条件显示）/ 交易行 / 特勤处**，右侧齿轮「**设置**」（HUD 编辑器 + OP2 管理员：地图配置、物品属性、世界规则、基本设置、交易行管理、刷怪器管理、战利品表、门禁、DFS 联动、其他配置页）。开始游戏页左侧为当前战局详情，右侧为队伍面板（建队 / 申请 / 审批 / 准备 / 离开 / 分队 / 解散），右下「战局选择 / 战备 / 匹配」。交易行管理页的列表带实时搜索栏（按 id / 名称 / 物品 / 分类过滤，忽略大小写）；地图配置详情页有「图形编辑」按钮进入 2D 出生点 / 撤离点编辑器。深色主题，GUI 无文字阴影（HUD 叠层保留）。
- **管理员物品属性**：设置 → 物品属性：搜索物品或 TACZ 变体（枪 / 子弹 / 配件，按 NBT 区分）、改占格尺寸（1–9）、登记 / 取消胸挂或背包容器、上架交易行（匹配方式 id / full_nbt / partial_nbt）；选中项 = 物品 id + 可编辑的 NBT 模板（「主手导入」/「应用」）；立即生效并同步在线客户端。
- **世界规则**：`world_rules.json` 按维度启用 / 禁用 14 项功能（`warehouse` / `trade` / `workbench` / `special` / `safe_box` / `gear` / `lore` / `grid` / `raid` / `loot` / `extract` / `loot_search` / `container` / `manufacture`）；`/dn world ...` 或 `/dn config world`。
- **配置编辑**：Web 编辑器与 P 键终端已废除。配置走顶栏「设置」页、`/dn config <world|loot|door|dfs|edit <页> [文件]>`（18 个通用配置页；设置页「其他配置页」只列没有专属管理页的页，专属页入口优先）、标记棒与指令。
- **已移除**：Web 编辑器、P 键终端、子弹分级 / 弹甲、爆破战局、ModularUI、InfiniVerse、电脑 / 保险箱方块（改为战利品容器 `open_mode`）。

## 按键

| 按键 | 功能 |
|:---|:---|
| **H** | 打开**开始游戏**页（顶栏五个页签 + 右侧设置） |
| **R** | 旋转光标物品（格式背包界面内） |

键名中英已翻译，可在 `选项 → 控制 → 三角联结` 修改。

## 指令

权限要求 2（部分 4 / OP4）；带 `*` 的为客户端指令；子指令与多数 id 参数支持 TAB 补全（缺补全的以补全列表为准），`/dn help` 一行一指令。

```text
* /dn raid [list|refresh|join <id>|ready [true|false]|leave]   打开开始游戏页 / 战局客户端操作
* /dn config [world|loot|door|dfs|edit <页> [文件]]             打开游戏内配置页（`edit` 必须给页 id，页 id 见补全）
* /dn hud [toggle|anchor|offset|info|reload|save]               HUD 布局编辑器与配置

/dn open <warehouse|special|manufacture|trade>                打开仓库 / 特勤处 / 工作台总览 / 交易行
/dn raid list|info|create|delete|start|stop|reset|kick|forcejoin|edit ...   战局管理（OP2，操作留痕）
/dn raid bounds <战局id> pos1|pos2|clear|show                 圈定 / 清除 / 查看战局源世界范围
/dn raid perm <战局id> list|set <类型> <allow|deny|inherit>|reset          战局内功能权限覆盖
/dn raid extract list|info|create|delete|enable|disable|pos|edit|lever ... 撤离点管理（OP2）
/dn world list|set|reset                                      世界功能开关（按维度）
/dn loot table list|info|reload|name|clear-name|reset-seconds|reset-mode|global|auto-bind ... 战利品表（OP2）
/dn loot bind|unbind|info|openmode|reset|binder ...           绑定 / 打开方式 / 清进度 / 绑定器
/dn trade ...                                                 交易行：分类 / 商品 / 价格 / 库存 / 补货 / 设置（OP2）
/dn gear set|remove|list|equip|unequip|open <...>              手搓规格装备（OP2）
/dn grid list|size|remove|hotbar|setclass|containers|register|unregister ...  网格与类颜色（OP2）
/dn class list|set|remove|setclass|unsetclass ...             物品类（OP2）
/dn warehouse rows|slots / dn safe ... / dn workbench ... / dn recipe ... / dn tree ... / dn data ...  配置与玩家数据（OP2）
/dn perm ... / dn feature ... / dn setting ...                权限、功能总开关、全局设置（OP2/OP4）
/dn econ [get <玩家>|give <玩家> <数量>|take <玩家> <数量>|set <玩家> <数量>|pay <玩家> <数量>]  模组内置 N币（查他人与增删改需 OP2，pay 玩家可用）
/dn botpreset list|info|create|remove|character|count|weight|difficulty|name   人机预设（OP2）
/dn dfs link [raid|home|special|reselect] [true|false]        DFS 联动开关（OP4）
/dn lore ...                                                  全局 lore 规则
/dn tool extract|raid|spawner|give ...    4 种搜打撤配置标记棒（OP2）；撤离点 / 刷兵点棒右键空气打开单页表单；撤离点棒圈选区域时世界右键两次圈范围；门卡绑定棒（/dn tool give door_card_stick）：右键受管门登记并绑定所选卡 / 潜行右键解除登记 / 右键空气选卡
/dn spawner help|list|info|run|dry-run|log ...                刷兵运行入口（OP2）
/dn migrate config                                            重跑旧配置分目录迁移（幂等）
/dn reload / dn export / dn info / dn help                    热重载 / 导出备份 / 配置概览 / 帮助（OP4 等）
/dn admin <子指令>                                            管理指令镜像入口（权限同各子指令）
```

## 配置目录

`config/deltanexus/`，JSON 热加载。

| 文件 | 内容 |
|:---|:---|
| `permissions.json` | 全局默认 + 玩家覆盖权限 |
| `global.json` / `logging.json` | 刷兵全局保护 / 刷兵运行日志开关 |
| `spawner/spawners.json` / `spawner/groups.json` | 刷怪器（0.6.28 起重构；旧数据在 `saves/<世界>/deltanexus/`，首次加载自动迁移） |
| `world_rules.json` | 世界功能开关（`default` + `by_dimension`，14 项） |
| `trade.json` / `trade-stock.json` | 交易行设置 / 分类 / 商品；运行时库存 |
| `lock_demo.json` / `decrypt_demo.json` | 密码锁 / 电脑解密盘面（需手动创建，缺省内置） |
| `core/hud.json` | 统一 HUD 布局（锚点 / 偏移 / 元素开关 / `extract_show_range` / `extract_show_marker` / `extract_show_prompt` 撤离点内提示开关，默认开 / `extract_prompt_offset_x` / `extract_prompt_offset_y` / `extract_prompt_scale`） |
| `core/global_lore.json` | 全局物品 lore 规则 |
| `core/safe_box_restrictions.json` | 安全箱 NBT 限制 |
| `core/workbenches.json`、`grid/recipes/` | 工作台注册表、配方 |
| `core/map_preview.json` | 上次查看的地图（全息预览恢复） |
| `grid/upgrade_tree.json` | 仓库 + 安全箱升级树 |
| `grid/deltanexus-sizes.json` | 物品占用尺寸 |
| `grid/grid_classes.json` | 物品类颜色 / 归属 / 搜刮单格时长 |
| `grid/gear.json` | 手搓装备容器登记 |
| `match/global.json` | 战局全局规则（`world.*` 地图复制、权限默认、`death_box`） |
| `match/raids/<id>.json` | 战局定义（出生点 / 撤离点 / `bounds` / 刷兵 `spawner_*` / 人机池等） |
| `match/bot_presets.json` | 人机预设库（`version` + `presets`，上限 128） |
| `extract/points.json` | 撤离点配置 |
| `loot/tables.json` | 战利品表（**v4**：`reset_mode` = `time` / `match` / `never`，`auto_bind` = 自动绑定方块 id / `#标签` 列表） |
| `value/item_values.json` | 物品价值表 |
| `container/puzzle_containers.json` | 解谜容器旧配置（加载时过滤旧条目） |
| `dfs/dfs_link.json` / `dfs/dfs_workbench.json` | DFS 联动开关 / 改枪台兑换规则（同在「设置 → DFS 联动」页编辑） |
| `backup/` | `/dn export` 与死亡备份输出 |

刷怪器数据层在配置目录 `config/deltanexus/spawner/spawners.json` 与 `groups.json`（0.6.28 起；旧世界存档数据首次加载自动迁移，原文件只读保留）；内置 N币 余额在 `saves/<世界>/deltanexus/economy.json`；战利品绑定存在方块实体 capability 里，不写 config。
旧版平铺配置在首次启动时自动迁到子目录，旧文件改名 `<名>.legacy.bak` 保留。

## 网格背包要点

- 内核 `GridStore` 只存锚点，占用由 footprint 现算；写入口只有 `place / take / move / rotate / compact`，提交前校验守恒与重叠。
- 点击跨格物品任意格与点击主格同一路径（左键 / 右键 / Shift / 数字键 / Q / 拖拽）。
- 放置校验：足迹完整落位，越界 / 重叠拒绝，冲突自动重排，无处可放回指针。
- 外部写入（漏斗 / 管道等）在 `insertItem` / `isItemValid` 拒绝写进足迹内。
- 锁定格：仓库未解锁槽位 / 安全箱未解锁格不可落位、不可被跨越。

## 构建与许可

```bat
gradlew build
```

产物：`build/libs/deltanexus-0.6.38.jar`

- 本项目以 **MIT License** 发布（保留版权声明，无担保）。
- 第三方组件：**Rhino 1.7.15**（MPL 2.0 / GPL 双许可，交易行价格引擎 JS 沙箱，以已编译类内置）；Minecraft Forge / MCP 等 MDK 模板文件沿用原始授权。
- 客户端**不需要**任何界面前置库（ModularUI 已移除）；DFS、Xaero 地图、TACZ 等为可选软依赖。

## 版本历史

**0.6.38（2026-12-31）**：36 期配置棒收口——① 删除战利品组与世界组 4 根配置棒（战利品试抽棒、物品价值查询棒、世界规则快捷棒、传送标记棒）：物品注册 / 创造页条目 / 模型 / 语言键 / `/dn tool loot|value|rule|teleport` 子指令 / 对应选择界面 kind 与测试全部下线，`/dn tool` 只余 `extract` / `raid` / `spawner` / `give`；② 配置棒只留搜打撤组 4 根（撤离点、战局出生点、刷兵点、门卡绑定），`ToolGroup` 只余 `RAID`、单列表选择 kind 只余门卡；底层世界规则配置页、物品价值计算、战利品/试抽逻辑类保留；③ 中英文案清理死键并同步 `/dn tool` 帮助；README / AGENTS 版本与配置棒说明同步。

**0.6.37（2026-12-31）**：35 期出生点绑定撤离点——① 每个出生点新增可选 `extract_points` 白名单：玩家本局可用撤离点 = 战局 `extract_points` × 概率掷骰结果 ∩ 该玩家出生点白名单（空 = 不限制，旧战局零变化）；例如 14 个出生点前 7 个填撤离点 A、后 7 个填撤离点 B，则各自只能从对应点撤离；② 地图配置页出生点行新增「撤离」开关表单（按该战局撤离点逐个开/关，全开自动回到不限制），并同步 `CfgSchemas` 的 `spawns[*].extract_points` 与 JSON / 完整配置；③ **移除队伍专属撤离点 `team_extract_points`**（配置解析 / 写盘 / schema / 提示 / 运行时 / 旧测试全部下线，玩家可用撤离点只由出生点白名单决定）；④ 撤离状态、拉闸、结算、HUD 状态全部改为按玩家计算可用撤离点；README / 中英文案同步。

**0.6.36（2026-12-31）**：34 期撤离点管理收口——① 撤离点详细配置搬到战局管理员页：地图配置页选中撤离点点「详细配置」打开单页表单（显示名 / 启用 / 形状 / 坐标 / 需求 / 结算 / 时间四项 / 每局次数 / 出现概率），改完即时刷新面板与全息；② 取消「挂进战局 / 移出战局」：撤离点天然归属当前战局，棒与管理员页共用同一份战局点位列表，新建自动归属；③ 撤离点按战局独立一份：旧配置中共享的撤离点在打开配置时自动按战局复制为新 id（`<战局id>_ex_<n>`）并改写引用与概率，编辑前再兜底分家，互不影响；④ 撤离点棒瘦身为「选战局 → 选该战局的撤离点（或新建）→ 切形状 / 圈选区域 / 打开详细配置」，圈选校验战局维度；⑤ 修复单页表单下拉框再次点击收不起来（点击当前字段整行即收起）；表单新增任意字符串文本框与返回父界面支持；中英文案 / README 同步。

**0.6.35（2026-12-31）**：33 期配置棒单页表单——① 撤离点棒 / 世界规则棒 / 刷兵点棒改为一张单页表单（无标签页）：下拉选择框、文本框、开关、按钮、信息行混排，一屏改完所有项；② 数据以真实配置为准：撤离点表单直接读写 `extract/points.json` 与战局 JSON（挂进 / 移出 / `extract_probabilities` / 时间 / 次数 / 形状 / 需求 / 结算 / 启用），切换撤离点即显示该点自己的配置与区域摘要；世界规则棒读写 `world_rules.json`（维度 + 功能 + 默认 / 覆盖），刷兵点棒读世界刷兵存储点位并写棒上的刷兵器 / 录入模式 / 步长；③ 新增 `S2CToolFormPacket`（字段列表）与 `C2SToolFormActionPacket`（set / toggle / save / button / close），新增 `ToolFormService` 与 `ToolFormScreen`；删除 32 期 `S2CToolPanelPacket`、标签页面板、`ToolNumberInputScreen` 与旧撤离点编辑 kind（`ToolSelectScreen` 只保留单列表）；④ 撤离点圈区域只改几何（不再用棒 NBT 覆盖点位配置与概率），tooltip 状态改读点位真实配置；删除撤离点二次确认并自动从各战局摘除引用；⑤ 中英文案与 `ToolSelectTests`（表单包 / 动作包往返、数值解析）同步更新。

**0.6.34（2026-12-28）**：32 期配置棒标签页化——① 撤离点 / 世界规则 / 刷兵点三种需要多级菜单的配置棒改为「一块面板 + 顶部标签页」：撤离点棒（撤离点 / 战局 / 形状 / 需求 / 时间 / 结算 / 概率 / 次数 / 启用）、世界规则棒（维度 / 功能）、刷兵点棒（刷兵器 / 模式），右键一次即可切换所有页；② 点选项立即生效、面板原地刷新并停在当前页，数值项仍弹输入框；每行右侧显示当前值、当前项高亮；③ 新增 `S2CToolPanelPacket` 下发标签页与摘要（每页带独立 `kind` / `current`），`ToolSelectScreen` 同时支持标签页面板与旧单列表；新增 `KIND_EXTRACT_ENABLED`（启用 / 停用页）；窄窗口下标签栏自动折行；④ 默认页：撤离点棒未选战局停在「战局」，否则「撤离点」；中英文案与 `ToolSelectTests` 编解码用例同步补齐。

**0.6.33（2026-12-28）**：31 期无用资产清理（调研文档 P0）——① 删除 4 个孤儿物品模型（`bomb_defuse_stick` / `bomb_plant_stick` / `c4` / `pliers`）与 3 个孤儿贴图（`lock_icon` / `slot_locked` / `warehouse_gui`）；② 清理死亡语言键 63 条（中英同步）：孤儿物品名、多余的 `cfg.field.*`、`gui.dn.*` 死文案等，语言键 2543 → 2480；③ 删除 MDK 残留（根 `README.txt` / `changelog.txt` / `META-INF/`）、`tools/*.class`（`.gitignore` 增加 `*.class`）、过期的根 `diagrams/`、空目录 `web/` / `grid/enchantment/` / `src/test/java|resources`、过期文档 `docs/ref-libs/REF-BOMBDEFUSE.md`；④ 17 期修改文档状态标注「已落地」。；⑤ **P1 客户端边界**：12 个 S2C 包不再直接 import 客户端类，改为 `ClientPacketRegistry` + 客户端 `ClientPacketHandlers` 分发；`GearMenu` / `GearEquipContainer` / `LoadoutMenu` / `WarehouseMenu` 改为服务端经工厂构造、不再持有客户端类；`PlayerLayout` / `DnUiLayout` 与 `GearClientState` 归位客户端，`DnTokens` 下沉 `common`，`SafeBoxSlot` 只依赖共享 `SafeBoxView`；`LockPuzzle` / `LockPuzzleFactory` 抽到 `lock` 共享包；⑥ **P2 网络包去业务化**：61 个 C2S 包只做编解码与转发，业务逻辑搬到 `server/handler/*` 与 `ServerPacketRegistry`；`PacketHandler` 按域拆分到 `network/registration/*`（仓库 / 交易 / 战局 / 工具 / 配置 / 战利品 / 刷兵）；大厅 / 组队列表广播迁到服务端 handler，`network.packet` 对 `server`、泛 domain 对 `client` 的依赖全部清零。

**0.6.32（2026-12-28）**：30 期全面逐屏打磨——① **战局 / 撤离 / 流程收尾**：`/dn match stop`、全员离场回 IDLE、死亡不可重入统一走终局收尾（送玩家回大厅、清背包快照与人机、清拉闸 / 撤离点倒计时 / 战利品锁、清客户端状态）；入局前查 `byPlayer`，同一玩家不能同时挂两个战局；CopyJob 用战局定义里的源维度、空气格也写入（修掉复用格位残留）、按区块边界推进并复用已加载区块、`isReady` 语义修正；撤离结算先离场成功再扣费入库（失败回滚并回包），`round_end` 到点多人结算分批进行、统一用传入的 `nowMs`，计时结算失败回包保留进度；撤离状态只推给在局玩家、`LAST_SENT_SIZE` 按玩家清理；② **性能热路径**：刷怪（实体数上限按 tick 缓存、区块上限不再逐实体 `getChunk`+AABB、NBT 模板解析缓存 + 只做一次 copy、`execute` 加主线程 / 阶段守卫且保留试运行与手动指令）、刷怪驱动（缓存 groupPoints / 轻量剪枝）、`MatchManager.byPlayer` 索引表、战利品搜索结束后清记录、界面列表 / 布局 / 物品栈 / 文本宽度按帧缓存；③ **配置体系**：`gridclass / upgrade / lore / safebox / sizes / workbenches` 保存后补重载；schema 补 `auto_bind`、`attributes`、`enabled`/`entity_pool`/`nbt`、`search_seconds` 等字段，`classes` 不再写死；世界规则补 `gui.dn.world.feature.*` 中英文案；值域统一、大整数走独立路径；8 页补默认骨架、B7 测试不再跳过空页；写入往返校验补齐 6 页；`legacy 迁移清单`补到 29 条（`ConfigPaths.KNOWN_FILES`，`match/global.json` 不再与刷兵 `global.json` 混淆）；设置页双入口去重；④ **界面统一**：管理页标题高度统一 `DnConfigChrome.HEADER_BAR_H`、通用配置页状态文案走语言键、刷怪 / 交易管理页删除二次确认、基本设置页滚动；配装 / 物品选择 / 工具选择 / 大厅滚动条 / 数字输入框负号 / 装备界面颜色等交互 bug 修复；窄窗口夹取（大厅 / HUD / 干员 / 保险箱 / 固定尺寸面板 `uiScale`）；特勤处 / 仓库 / 干员 / 保险箱 / 装备窗口 / HUD 文案走语言键与 `DnTokens`；地图创建 / DFS 改枪台重建保留输入；防连点与覆盖层拦截滚轮；删仓库死代码 `ScrollInterceptor`；⑤ **指令 / 文本 / 文档**：补 13 个缺失语言键（战利品表编辑 / 刷怪管理 / 物品选择等）并清理死键；`/dn gear set` 夹取尺寸真正写盘、`equip` 失败给原因；`/dn extract` 损坏 JSON 不再覆盖原文件、`info/edit` 补 `round_seconds` / `max_opens`、负数报错、id 参数补全；`/dn gear` / `/dn lore` / `/dn open` 裸命令给 help；`botpreset` 进 `/dn help` 与 `/dn admin`；客户端配置 `reset()` 清待弹截止时间、`PAGE_IDS` 改为从 `CfgSchemas.pageIds()` 派生、`/dn config edit` 无页给帮助；gear / lore / `/dn info` / `/dn grid` / `/dn class` 中文硬编码抽语言键；README 更正（OP2、`unequip|open`、`core/global_lore.json`、TAB 补全说法）。

**0.6.31（2026-12-27）**：29 期反馈与打磨——① 工具选择界面每行右侧直接显示当前值（形状 / 需求 / 时间 / 结算 / 概率 / 次数 / 启用 / 所属战局，如 `100%`、`开启`、`1`、`round_end` 等可读文本），不再需要看底栏：底栏只在行内无值时显示；② 战利品表新增**自动绑定**：`tables.json` 的 `auto_bind` 列出方块 id 或 `#方块标签`，该种方块未被手动绑定时玩家首次右键自动绑定到该表并打开（多表命中按表 id 字典序取第一个；已绑定不覆盖；只对带方块实体的方块生效）；战利品表编辑页新增「自动绑定」输入栏（逗号 / 空格分隔，服务端校验非法 id 并整包拒绝），指令新增 `/dn loot table auto-bind <id> <方块 id…>` 与 `... clear`，`/dn loot table info` 显示 auto_bind；③ 修复战利品表「保存表设置」后界面一直等回包不刷新的问题：保存成功即回下发最新表清单与表详情；④ 表设置 / 自动绑定下发、指令回执语言键等同步补齐。

**0.6.30（2026-12-27）**：28 期反馈——① 撤离点棒写完撤离点后立即推送地图配置快照并切到该战局全息预览（选战局时也立刻预览），新建/改动的撤离点不再要重开面板才显示；② 工具选择界面只显示可读名称（不再在右侧叠英文 id），底栏当前值映射为可读名并自动省略超宽文本；撤离点摘要与设置提示全中文；③ 撤离点时间（等待 / 开启 / 停留 / 倒计时）、出现概率、每局最多次数改为「点开输入框填任意整数」（保留原有快捷档位），并补齐设置提示、tooltip 中的形状 / 需求 / 规则功能 / 传送点可读名。④ 撤离点选择与提示显示可读中文名：新建撤离点默认名为「撤离点 N」（配置了 display_name 时用配置名），「已选择」提示、列表、底栏与 tooltip 不再只出现 xtract_1 这类裸 id。

**0.6.29（2026-12-27）**：27 期反馈——① 修复复制战局方块（`CopyJob` / `VoidMatchWorldProvider`）时邻域区块未加载导致复制崩溃的问题：复制前把目标网格覆盖的区块范围外扩一圈并按 `ChunkStatus.FULL` 预加载；② 撤离点结算补全 `round_end` 模式：拉闸后开启共享倒计时（独立字段 `round_seconds`，默认 60 秒），到点后仍在撤离点内的在局玩家全部结算撤离，每局最多开启 `max_opens` 次（默认 1，≤0 不限，用完本局关闭该点），到点未触发可再次拉闸重开；③ 撤离点配置棒重做：战局绑定式流程（选战局 → 选 / 新建撤离点 → 两次右键圈范围），写盘时同时挂进战局 `extract_points` 并写入概率，菜单新增结算方式 / 概率 / 每局次数 / 所属战局 / round 时间选项；④ 通用配置页 `extract` 增加 `max_opens` 与 `time.round_seconds` 字段并自动补默认值。

**0.6.28（2026-12-27）**：刷怪器系统重构——① 数据层从世界存档迁到配置目录 `config/deltanexus/spawner/spawners.json` + `groups.json`（`points` 命名点、`groups` 点名组，刷兵器 `points` 用 `g:组名` 引用；旧内联点、旧 `pointgroups.json` 自动迁移，旧文件只读保留）；② 模型收窄：`count` 改为固定值 / 区间解析（不再跑 Rhino 表达式），`behavior.tags` 合并发光 / 持久 / 静默 / 无 AI 标签，其余字段兼容旧 JSON；③ 新增「设置 → 刷怪器管理」管理页（OP2，三页签：刷兵器新删改 / 点池与点组 / 2D 画布，画布支持拖动点、缩放平移、加点删点，含试运行）；④ 坏配置拒绝加载、保留原文件、禁止覆盖写盘；⑤ 旧指令 `/dn spawner ...` 保留并与管理页共用同一份数据；⑥ 通用配置页新增 `spawner` / `spawngroups` 两页 schema。

**0.6.27（2026-12-26）**：26 期反馈——① 地图配置详情页列表可滚动，并新增「图形编辑」2D 画布编辑器（俯视画布摆出生点 / 拖框 / 拖圆柱 / 改概率，直接写盘并广播）；② 交易行管理页（商品与分类列表）加实时搜索栏（id / 名称 / 物品 / 分类，忽略大小写，清空恢复全量）；③ 出生点策略默认改为「同队共用一处」（队伍分散：每队随机抽一个点，不同队尽量不撞）；④ 撤离点支持 `extract_probabilities` 概率配置（每局随机启用，至少保留 1 个必出）；⑤ 新物品「门卡绑定棒」（`door_card_stick`，`/dn tool door_card`）：右键受管门登记并绑定所选门禁卡、潜行右键解除登记、右键空气打开选卡界面；⑥ 出生点棒（`raid_spawn_stick`）写完出生点立即向该玩家推送最新地图配置快照并切到全息预览。

**0.6.26（2026-12-26）**：① 移除地图 / 战局范围（bounds）的体积上限 8,000,000（地图配置记录边界、直接改坐标、`/dn raid bounds <id> pos2`、战局 JSON 解析均不再拦截；多实例复制仍按 `world.blocks_per_tick` 分帧推进，大范围只是铺得久，且复制游标改为 long 防超大体积溢出）；② 移除配置编辑器的新手引导（删除 `TutorialScreen` / `TutorialState`，打开通用配置编辑器不再先弹教程，对应语言键同步清理）。

**0.6.25（2026-12-26）**：25 期清理与管理员编辑页——① 清掉已删除功能留下的死代码（旧组队界面 `PartyScreen`、本地静态谜题源 `LocalLockPuzzleSource` / `StaticLockPuzzleSource` / `StaticDecryptPuzzleSource`，现统一走 `NetworkLockPuzzleSource` / `NetworkDecryptPuzzleSource`）与多处过时注释/文案（HUD 编辑器里的旧元素说明、`/dn config` 帮助与注释里不存在的旧页面出口、README 旧描述）；② 设置页新增管理员页「基本设置」（货币类型 / 计分板键 / 说明关键词 / 数值模式 / 倍率 / 队列上限 / 写盘延迟 / 仓库行数 / 基础槽位 / 安全箱尺寸 / 界面白名单，带只读与失败提示）与「交易行管理」（全局 12 项开关数字、商品列表 + 详情 + 增删库存 + 启停 + 可买卖 + 主手上架、分类新建 / 改名 / 删除、全部补货；改完即时落盘并广播交易行），新增 `AdminSettingsTests` 快照守卫。

**0.6.24（2026-12-26）**：新增模组内置货币「N币」（`currency_type = nexus`，显示名 N币，无外部插件依赖）：余额按 **long** 存 `saves/<世界>/deltanexus/economy.json`（每次写盘回读校验、失败回滚，文件损坏自动备份，溢出 / 负数拒绝），`/dn setting currency nexus` 切换；`/dn econ` 查自己余额，`/dn econ get <玩家>`（查他人需 OP2）、`give|take|set <玩家> <数量>`（OP2）、`pay <玩家> <数量>` 玩家间原子转账；仓库 / 特勤处同步包的余额字段由 int 扩为 long，界面余额不再截断；`/dn info` 与帮助同步显示新货币。

更早版本见 [docs/HISTORY.md](docs/HISTORY.md)。

## 版本号纪律

- 改了会被打进 jar 的 `src/main/java` 或 `src/main/resources` → `gradle.properties` 的 `mod_version` 末位 +1；只改文档 / 注释 / 构建脚本的轮次不加。不写 `Beta` 后缀。
- 所有文档与提交信息里的版本号以 `gradle.properties` 为准。
- `dn6` 是网络协议号，与模组版本号无关。
