# 三角联结（DeltaNexus）

Minecraft 1.20.1 / Forge 47.4.x 的搜打撤 + 制造 + 仓储整合模组，缩写 `dn`，兼容 Mohist。  
当前版本 **`0.6.24`**（正式版）；模组 ID `deltanexus`；指令前缀 `/dn`；配置目录 `config/deltanexus/`；网络协议 `dn6`。

## 功能总览

- **仓库 / 安全箱**：仓库按行滚动（默认 12 行，上限 64 行 = 576 格），0 级初始解锁 9 格，升级树逐级解锁，界面内嵌安全箱；安全箱默认 1×1、最大 3×3，按行×列解锁，支持 NBT 限制。
- **格式背包 / 网格内核**：玩家背包、仓库、安全箱与注册容器由 `GridStore`（只存锚点）管理；物品按占用尺寸占格、跨格渲染，`R` 旋转，同类可叠加，锁定格不可落位；未配置尺寸一律 1×1。快捷栏 1–9 格无视尺寸，主背包前 5 格只收 1×1 普通物品。物品尺寸与类背景色可配。
- **装备物品化**：胸挂（默认 4×3）/ 背包（默认 6×4）是自带网格容器的装备物品，内容随 NBT 携带；容器界面内右键装备可弹浮动窗口；可嵌套（最多 7 层，只接受胸挂 / 背包）。手搓装备用 `/dn gear` 登记。
- **特勤处**（顶栏最后一页，两个子标签）：**设施升级**（仓库 / 安全箱升级，材料不足可一键补全）与**制作台**（选工作台 → 配方 → 详情；制造 / 制造中 / 领取三态，离线计时，从背包与仓库扣料）。
- **交易行**：系统商店，目录默认空，管理员逐件上架；支持 NBT 规格与 key 匹配、耐久要求、公式价格（Rhino 沙箱）、库存上下限与补货；卖出在仓库界面完成（可回收已装备容器内部）。货币四选一：`scoreboard`（默认 `dn_money`）/ `vault` / `playerpoints` / `nexus`（模组内置 **N币**，余额存 `saves/<世界>/deltanexus/economy.json`，long 存储、无外部依赖；`/dn econ` 查看 / 转账，管理员 `/dn econ give|take|set`，`/dn setting currency nexus` 切换）。
- **物品 Lore（虚 lore）**：客户端 `ItemTooltipEvent` 实时渲染，不写物品 NBT；含按交易行现价追加的价格行与 `global_lore.json` 全局规则。
- **搜打撤战局**：`match/raids/<id>.json` 定义（出生点 / 撤离点 / 时长 / 准入价值 / 队伍 / 多开 / `spawner_*` 刷兵 / `bot_fill_enabled` + `bot_pool` 人机）；服务端权威匹配；开启多实例后把圈定的 `bounds` 复制到 `deltanexus:matches` 空维度，每局一格（默认间距 1024）。局内 HUD 显示阶段 / 剩余时间 / 队伍 / 准入价值。
- **撤离点与结算**：`extract/points.json` 支持 box / cylinder 区域，需求（无 / 拉杆 / 物品 / 货币），warmup / open / stay 三段时间，stay / round_end 结算；`team_extract_points` 给队伍专属撤离点。撤离点与拉闸点画在 **Xaero 世界地图**上：左键点图标 = 标记/取消，点另一个 = 切换；屏幕保留已标记点图标与距离。连续停留达标自动结算（扣成本 → 战利品入库或计价 → 离局 → 执行 `on_extract`）。玩家站进撤离点范围时屏幕上方中央出现「即将撤离」提示框：暖机 / 停留阶段用绿色七段数码管显示剩余倒计时（分:秒），等待条件阶段显示「等待中…」；离开范围或结算后立即消失，不需要先标记该点。提示框位置与大小可在 HUD 编辑器里直接拖动预览或调偏移 / 缩放（50%–200%，存 `hud.json` 的 `extract_prompt_offset_x` / `extract_prompt_offset_y` / `extract_prompt_scale`）。
- **战利品（v4）与绑定容器**：`loot/tables.json`（表级 `display_name` / `reset_seconds` / `reset_mode` / `global` + `loot_list`）；绑定存方块实体 capability `deltanexus:loot_binding`，用绑定器或 `/dn loot bind`；右键打开后自动逐格揭开（真物品留在槽里自己拿）。刷新方式三选一：`time` 搜空后按 `reset_seconds` 冷却、`match` 每局一次（开局与终局自动清空本局记录，一局内同一个箱子只能搜一次）、`never` 永不刷新。`global=true` 时本局 / 冷却与剩货全服共享，`false` 时每人各自一次。打开方式：`direct` / `lock`（密码锁）/ `decrypt`（电脑解密）。默认示例表只带物品 / 货币掉落，不再附带 `command` 掉落。
- **小游戏**：保险箱密码锁（5 列滚动文字压线锁定，5 列全固定开锁；`lock_demo.json`）、电脑解密（摩斯电码转数字；`decrypt_demo.json`）；两者都有可关闭的自动解锁进度条。
- **DFS 联动**：未装自动隐藏；`dfs/dfs_link.json` 四个开关——`raid_enabled` / `home_takeover` / `special_ops_disabled` / `unlimited_reselect`，与改枪台总开关 / 兑换比 / 兑换上下限（`dfs/dfs_workbench.json`）一起在「设置 → DFS 联动」页编辑（开关点一下立即提交，数字按保存提交）；装了 DFS 且未禁用 DFS 特勤处时，顶栏出现「干员」页签：在本模组界面内直接列出 DFS 干员（立绘预览 / 技能说明 / 选择确认），不再跳转到 DFS 整屏；战局进行中该页签不可打开（战局结束后恢复）。
- **人机预设**：`match/bot_presets.json`（最多 128 个；干员 / 数量 / 权重 / 难度倍率 / 属性覆盖），`/dn botpreset` 管理；开局按权重从 `bot_pool` 抽，只填空队，改完下一局生效。
- **刷兵**：数据层在世界存档 `spawner/`（`spawners.json` / `pointgroups.json`），由战局 `spawner_*` 字段调度（`RaidSpawnerDriver`）；运行入口 `/dn spawner`。
- **门禁**：`/dn config door` 管理受管门与卡定义；耐久卡的发卡回执与动作栏提示正确显示「数量 + 卡名」，物品提示里显示「耐久：剩余/上限」（旧卡无上限时只显示剩余）。
- **界面与入口**：`H` 打开**开始游戏**页。顶栏常驻五个页签：**开始游戏 / 仓库 / 干员（条件显示）/ 交易行 / 特勤处**，右侧齿轮「**设置**」（HUD 编辑器 + OP2 管理员：地图配置、物品属性、世界规则、战利品表、门禁、DFS 联动、其他配置页）。开始游戏页左侧为当前战局详情，右侧为队伍面板（建队 / 申请 / 审批 / 准备 / 离开 / 分队 / 解散），右下「战局选择 / 战备 / 匹配」。深色主题，GUI 无文字阴影（HUD 叠层保留）。
- **管理员物品属性**：设置 → 物品属性：搜索物品或 TACZ 变体（枪 / 子弹 / 配件，按 NBT 区分）、改占格尺寸（1–9）、登记 / 取消胸挂或背包容器、上架交易行（匹配方式 id / full_nbt / partial_nbt）；选中项 = 物品 id + 可编辑的 NBT 模板（「主手导入」/「应用」）；立即生效并同步在线客户端。
- **世界规则**：`world_rules.json` 按维度启用 / 禁用 14 项功能（`warehouse` / `trade` / `workbench` / `special` / `safe_box` / `gear` / `lore` / `grid` / `raid` / `loot` / `extract` / `loot_search` / `container` / `manufacture`）；`/dn world ...` 或 `/dn config world`。
- **配置编辑**：Web 编辑器与 P 键终端已废除。配置走顶栏「设置」页、`/dn config <world|loot|door|dfs|edit <页> [文件]>`（15 个通用配置页）、标记棒与指令。
- **已移除**：Web 编辑器、P 键终端、子弹分级 / 弹甲、爆破战局、ModularUI、InfiniVerse、电脑 / 保险箱方块（改为战利品容器 `open_mode`）。

## 按键

| 按键 | 功能 |
|:---|:---|
| **H** | 打开**开始游戏**页（顶栏五个页签 + 右侧设置） |
| **R** | 旋转光标物品（格式背包界面内） |

键名中英已翻译，可在 `选项 → 控制 → 三角联结` 修改。

## 指令

权限要求 2（部分 4 / OP4）；带 `*` 的为客户端指令；全部支持 TAB 补全，`/dn help` 一行一指令。

```text
* /dn raid [list|refresh|join <id>|ready [true|false]|leave]   打开开始游戏页 / 战局客户端操作
* /dn config [world|loot|door|dfs|edit <页> [文件]]             打开游戏内配置页（页 id 见补全）
* /dn hud [toggle|anchor|offset|info|reload|save]               HUD 布局编辑器与配置

/dn open <warehouse|special|manufacture|trade>                打开仓库 / 特勤处 / 工作台总览 / 交易行
/dn raid list|info|create|delete|start|stop|reset|kick|forcejoin|edit ...   战局管理（OP4，操作留痕）
/dn raid bounds <战局id> pos1|pos2|clear|show                 圈定 / 清除 / 查看战局源世界范围
/dn raid perm <战局id> list|set <类型> <allow|deny|inherit>|reset          战局内功能权限覆盖
/dn raid extract list|info|create|delete|enable|disable|pos|edit|lever ... 撤离点管理（OP4）
/dn world list|set|reset                                      世界功能开关（按维度）
/dn loot table list|info|reload|name|clear-name|reset-seconds|reset-mode|global ... 战利品表（OP2）
/dn loot bind|unbind|info|openmode|reset|binder ...           绑定 / 打开方式 / 清进度 / 绑定器
/dn trade ...                                                 交易行：分类 / 商品 / 价格 / 库存 / 补货 / 设置（OP2）
/dn gear set|remove|list|equip <...>                          手搓规格装备（OP2）
/dn grid list|size|remove|hotbar|setclass|containers|register|unregister ...  网格与类颜色（OP2）
/dn class list|set|remove|setclass|unsetclass ...             物品类（OP2）
/dn warehouse rows|slots / dn safe ... / dn workbench ... / dn recipe ... / dn tree ... / dn data ...  配置与玩家数据（OP2）
/dn perm ... / dn feature ... / dn setting ...                权限、功能总开关、全局设置（OP2/OP4）
/dn econ [get <玩家>|give <玩家> <数量>|take <玩家> <数量>|set <玩家> <数量>|pay <玩家> <数量>]  模组内置 N币（查他人与增删改需 OP2，pay 玩家可用）
/dn botpreset list|info|create|remove|character|count|weight|difficulty|name   人机预设（OP2）
/dn dfs link [raid|home|special|reselect] [true|false]        DFS 联动开关（OP4）
/dn lore ...                                                  全局 lore 规则
/dn tool extract|raid|spawner|loot|value|rule|teleport ...    7 种配置标记棒（OP2）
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
| `match/global.json` | 战局全局规则（多实例 `world.*`、权限默认、`death_box`） |
| `match/raids/<id>.json` | 战局定义（出生点 / 撤离点 / `bounds` / 刷兵 `spawner_*` / 人机池等） |
| `match/bot_presets.json` | 人机预设库（`version` + `presets`，上限 128） |
| `extract/points.json` | 撤离点配置 |
| `loot/tables.json` | 战利品表（**v4**：`reset_mode` = `time` / `match` / `never`） |
| `value/item_values.json` | 物品价值表 |
| `container/puzzle_containers.json` | 解谜容器旧配置（加载时过滤旧条目） |
| `dfs/dfs_link.json` / `dfs/dfs_workbench.json` | DFS 联动开关 / 改枪台兑换规则（同在「设置 → DFS 联动」页编辑） |
| `backup/` | `/dn export` 与死亡备份输出 |

刷兵数据层在存档目录 `saves/<世界>/deltanexus/spawners.json` 与 `pointgroups.json`；内置 N币 余额在 `saves/<世界>/deltanexus/economy.json`；战利品绑定存在方块实体 capability 里，不写 config。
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

产物：`build/libs/deltanexus-0.6.24.jar`

- 本项目以 **MIT License** 发布（保留版权声明，无担保）。
- 第三方组件：**Rhino 1.7.15**（MPL 2.0 / GPL 双许可，交易行价格引擎 JS 沙箱，以已编译类内置）；Minecraft Forge / MCP 等 MDK 模板文件沿用原始授权。
- 客户端**不需要**任何界面前置库（ModularUI 已移除）；DFS、Xaero 地图、TACZ 等为可选软依赖。

## 版本历史

**0.6.24（2026-12-26）**：新增模组内置货币「N币」（`currency_type = nexus`，显示名 N币，无外部插件依赖）：余额按 **long** 存 `saves/<世界>/deltanexus/economy.json`（每次写盘回读校验、失败回滚，文件损坏自动备份，溢出 / 负数拒绝），`/dn setting currency nexus` 切换；`/dn econ` 查自己余额，`/dn econ get <玩家>`（查他人需 OP2）、`give|take|set <玩家> <数量>`（OP2）、`pay <玩家> <数量>` 玩家间原子转账；仓库 / 特勤处同步包的余额字段由 int 扩为 long，界面余额不再截断；`/dn info` 与帮助同步显示新货币。

**0.6.23（2026-12-26）**：21 期反馈三条：① HUD 编辑器清掉已过时的条目（撤离点方向箭头 / 距离开关、撤离点分页与翻页间隔、只会画不生效的 `extract_points` 元素行），`/dn hud page` 指令同步移除；「即将撤离」提示框可在编辑器里拖动预览或调 X/Y 偏移与缩放（50%–200%，存 `hud.json`），显示器 / GUI 缩放变了也能拖进屏幕。② 设置页「DFS 改枪台」改名「DFS 联动」，页内并入 `dfs_link.json` 四个联动开关（搜打撤战局 / 接管可进入地区 / 禁用特勤处界面 / 换角色不需浮木），与改枪台总开关 / 兑换比 / 兑换上下限同页编辑、保存一起提交。③ 默认示例战利品表 `example` 不再带 `say %player% 摸到了战利品` 的 `command` 词条（已生成在用户盘上的 `tables.json` 本身不会被改写，需要时手动删那一行；`/dn reload` 或删掉 `loot/tables.json` 重新生成可去掉）。

**0.6.22（2026-12-26）**：战利品表新增表级刷新方式 `reset_mode`（`time` 时间冷却 / `match` 每局一次 / `never` 永不刷新），战利品配置页可循环切换三档、`/dn loot table reset-mode <id> <time|match|never>` 与 `info` 同步支持；`match` 表一局内同一个箱子只能搜一次（搜空后重开不能重掷；没拿走的东西可重开取回），开局与终局都会清空本局搜刮记录，多实例战局按各自复制区域的坐标范围清理；`global=true` 时本局机会全服共享、`global=false` 时每人各自一次；旧 `reset_seconds` 配置（正数 = `time`、缺省 = `never`）自动兼容。

**0.6.21（2026-12-26）**：撤离点内提示——站进任意可撤离范围时屏幕上方中央显示「即将撤离」提示框，暖机 / 停留阶段用七段数码管显示剩余倒计时（分:秒），等待条件阶段显示「等待中…」，离开或结算立即消失，无需先标记；HUD 编辑器新增「撤离点内提示」总开关（`hud.json` 的 `extract_show_prompt`，默认开）。20 期反馈修复：发卡动作栏提示占位符未替换（「已发放 %s 张「%s」」补上数量与卡名）；门禁卡物品提示显示「耐久：剩余/上限」（发卡时写入上限 NBT）；战局进行中「干员」页签与干员页被禁用；配置枚举字段（出生点策略等）不再把提示键当成选项值，补齐枚举标签与提示翻译。

**0.6.20（2026-12-26）**：修复地图配置「保存失败」——出生点写盘带 float 朝向，回读校验把 float 的 doubleValue 和十进制回读值判成不一致（文件其实已写入），改为按写出文本归一后再比；地图配置「返回」按钮挪到标题栏右侧，不再压住标题。

**0.6.19（2026-12-25）**：战利品表与门禁配置改成全屏页（左侧搜索 + 列表，右侧详情）；门禁拆成「受管门 / 门禁卡」两个子标签，卡定义可新建 / 删除 / 发我一张，外壳物品从物品选择器选；战利品表可新建 / 删除表并逐行编辑掉落，掉落项从物品选择器选（按 TACZ 变体 / NBT 模板挑）。

**0.6.18（2026-12-25）**：干员页立绘按贴图真实尺寸渲染（列表与详情不再拉花）；仓库面板下移让出顶栏，标题与格子不再重叠；切页改发关容器包、不再抢鼠标回屏幕中心。

**0.6.17（2026-12-24）**：修复设置页卡片重叠；「干员」页签改成本模组内干员页（立绘 / 技能 / 选择确认，不再跳 DFS 整屏）；物品属性后台支持 NBT 变体（TACZ 枪 / 子弹 / 配件、主手导入 NBT 模板、交易行匹配方式选择）。

**0.6.16（2026-12-23）**：顶栏精简为 5 页签 + 设置齿轮；开始游戏页并入队伍、右下角「战局选择 / 战备 / 匹配」；特勤处 = 设施升级 + 制作台两子标签；深色主题 + 全 GUI 去文字阴影；设置子页 ESC 统一回设置。

**0.6.15（2026-12-23）**：仓库 / 交易行 / 战局大厅常驻顶栏；`H` 打开开始游戏页；容器界面可直接切页。

**0.6.14（2026-12-22）**：管理员物品属性后台（尺寸 / 装备容器 / 上架）；全息预览持久化；地图边界校验。

**0.6.13（2026-12-22）**：`H` 打开统一功能大厅；管理员页签由服务端回包决定（OP2）。

更早版本见 [docs/HISTORY.md](docs/HISTORY.md)。

## 版本号纪律

- 改了会被打进 jar 的 `src/main/java` 或 `src/main/resources` → `gradle.properties` 的 `mod_version` 末位 +1；只改文档 / 注释 / 构建脚本的轮次不加。不写 `Beta` 后缀。
- 所有文档与提交信息里的版本号以 `gradle.properties` 为准。
- `dn6` 是网络协议号，与模组版本号无关。
