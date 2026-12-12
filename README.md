# 三角联结（DeltaNexus）

Minecraft 1.20.1 / Forge 47.4.x 的「制造 + 仓库」整合 Mod。缩写 `dn`，兼容 Mohist 混合服务端。  
当前版本 **`0.6.3`**（B13-D 起去掉 `Beta` 后缀，正式版；B14-B 按「每次改代码末位 +1」升到 `0.6.3`）；模组 ID `deltanexus`；中文名三角联结；指令前缀 `/dn`；日志前缀 `[DN]`；配置目录 `config/deltanexus/`；网络协议 `dn6`（W16 起）。  
核心设计：配置热加载、时间戳驱动、增量网络包。

## 功能总览

- **仓库**：行式滚动渲染，默认 12 行，上限 64 行 = 576 格；0 级初始解锁 9 格，升级树逐级解锁；界面内嵌安全箱。
- **制造台 / 配方**：三状态按钮（制造 / 制造中 / 领取），输入材料 NBT 精确匹配，从背包与仓库扣料，时间戳离线计时。
- **工作台总览**：G 键全屏三竖列：左选工作台、中选配方、右看详情。
- **特勤处**：V 键 / `/dn open special`，仓库与安全箱升级独立界面。
- **安全箱**：独立小仓储，默认 1x1，最大 3x3；等级 > 0 按行 x 列解锁；支持 NBT 限制。
- **格式背包**：≥9 格容器与背包按物品占用尺寸整理，跨格渲染，R 旋转，快捷栏分级，物品尺寸/类背景色可配。
- **装备物品化**：胸挂 `rig` 默认 4x3，背包 `backpack` 默认 6x4；内容随物品 NBT 携带；在内嵌网格中**右键**胸挂 / 背包可打开浮动窗口（Windows 风格，按住标题栏拖动、右上角关闭）查看与操作其内容，或用 `/dn gear` 管理；装备仅在**递归地**内部为空时可被放入另一件装备（装着一个空背包的背包同样算空），最多嵌套 7 层；套包（嵌套层）只接受胸挂/背包，普通物品一律拒绝；原版背包部分格由装备取代。
- **Web 网页编辑器**：`/dn web` 管理配置、工作台、配方、升级树、安全箱、玩家数据、权限、格式背包、交易行、战局/撤离点/战利品/物品价值/世界规则（含从在线玩家取点位坐标）；W13 起独立刷兵页移除，刷兵字段并入战局页。**B13-A 起「战局·爆破」页整页删除**，世界规则页只剩通用/搜打撤两栏。
- **货币三类型**：`scoreboard`（默认，目标 `dn_money`）/ `vault` / `playerpoints`；物品货币已移除。
- **交易行**：系统商店，不新增物品；商品目录默认为空，管理员逐件上架并自定价格；卖出在仓库界面完成，可回收来源含已装备的胸挂/背包内部。
- **物品 Lore（虚 lore）**：不改动物品 NBT，全部由客户端 `ItemTooltipEvent` 实时渲染——价格行在 `dnPriceLore` 开启时按交易行现价追加（关键字可配）；全局 lore 由 `global_lore.json` 按物品 ID + NBT 规则追加，可用 `/dn lore` 或 Web 编辑器「全局 lore」页管理。服务端登录/规则变更时下发规则快照（`SyncLoreRulesPacket`），客户端渲染，仅装本 mod 的客户端可见。
- **战局刷兵（W13 起为搜打撤子系统）**：刷兵器/点位组仍在世界存档 `spawners.json`/`pointgroups.json`，由战局 JSON 的 `spawner_enabled/spawner_world/spawner_start_seconds/spawner_interval_seconds/spawner_groups/spawner_max_alive` 调度（`RaidSpawnerDriver` 每 tick 判定「战局开始后 N 秒 / 间隔秒」）；没有 `/dn spawner` 指令，Web 独立刷兵页已移除。
- **保险箱密码锁**（0.6.0Beta，纯客户端）：左侧 5 列文字带自上而下循环滚动，每列 6 条候选；玩家在**当前列的正确文字压到金色锁定线**时按下按钮（空格 / 回车 / 点击「锁定」）固定该列，游标右移等待下一列，5 列全固定即开锁。与手动开锁**并行**还有一条**自动解锁进度条**（随时间增长，到点自动开锁，可关闭）。判定与时序完全在 `client/lock` 的纯逻辑内（无 Minecraft 依赖），界面只负责渲染与输入；盘面由 `config/deltanexus/lock_demo.json` 配置（明文密码 + 列数 / 行数 / 锁定行 / 速度 / **判定窗口** / PERFECT 容差 / 失误上限 / **按错冷却** / **自动解锁秒数** / 字符集）。入口：新按键 `key.dn.open_safe_lock`（默认不绑定）；W7 起旧客户端指令 `/dnlock` 已移除。
- **电脑解密**（0.6.0Beta，纯客户端）：终端界面上方显示一串**随机摩斯电码**（每次打开重新生成），左侧是 0-9 的摩斯→数字对照表，右侧是数字小键盘；玩家按对照表把摩斯逐位解成数字输入，输对全部位数即破解；**输错只把已输入的位数清零**（可配失误上限，超限锁定）。底部是与手动输入**并行**的**自动破解进度条**（到点自动破解，秒数可配、可关闭）。内核同样在 `client/decrypt` 的纯逻辑里（无 Minecraft 依赖），界面只负责渲染与输入；盘面由 `config/deltanexus/decrypt_demo.json` 配置（标题 / 位数 / 自动破解秒数 / 失误上限）。入口：新按键 `key.dn.open_decrypt`（默认不绑定）；W7 起旧客户端指令 `/dndecrypt` 已移除。
- **配置分目录基座**（0.6.0Beta / W1-A）：`config/deltanexus/` 由平铺改为按模块分目录（`core/ grid/ warehouse/ trade/ match/ extract/ value/ loot/ container/`）。启动时把 9 个已知配置从旧位置搬到新目录，**旧文件改名 `<名>.legacy.bak` 保留**（新位置已存在则以新为准、只告警；搬不动时回退旧路径，配置照常可用），迁移幂等。
- **世界功能开关**（0.6.0Beta / W1-B）：按维度启用/禁用已有功能——`/dn world list` 查看默认与各维度开关、`/dn world set <维度> <功能> <true|false>` 覆盖单项、`/dn world reset <维度>` 清除覆盖；配置 `config/deltanexus/world_rules.json`（`default` + `by_dimension` 两层），原生 gamerule `dnWorldRules` 为总开关，在线客户端会自动收到开关快照。功能 id（**14 项**）：`warehouse/trade/workbench/special/safe_box/gear/lore/grid/raid/loot/extract/loot_search/container/manufacture`（W7 收尾扩 4 项并接线到实际结算；B6 加 `manufacture`；**B12-A 删掉 `ballistic` / `bullet` 两位，17 → 15**；**B13-A 删掉 `bomb`，15 → 14**）；W13 起 `/dn world list` 与 Web 世界规则页按 **通用/搜打撤两组** 展示（B13-A 前是三组），另有 `/dn raid world …` 分系统视图（越权设置会报错）。
- **战局大厅（基座）**（0.6.0Beta / W1-C·D，网络协议 `dn4`）：`match/core` 提供战局注册表、生命周期状态机（idle → queued → preparing → running → settling → ended）、匹配队列与战局定义模型；按 `M` 或客户端 `/dn raid` 打开搜打撤大厅（列表 / 选中 / 加入 / 准备 / 离开 / 刷新，配色同 `DnUiTheme`）。**B13-A 起只有搜打撤一种战局，`/dn bomb` 与爆破大厅整块删除。****本轮只是基座：还没有真实战局实例（W2 才会从 `matches.json` 载入摸金/爆破两类战局），所以大厅列表为空属正常。**
- **摸金战局**（0.6.0Beta / W2）：战局定义改为 `config/deltanexus/match/raids/<id>.json`（权重出生点 / 撤离点 / 时长 / 无敌期 / 中途加入 / 死亡重入 / 准入价值 / 队伍 / 多开 / 背包规则 / 五个钩子），首次启动自动生成 `raids/example.json`（`enabled:false`）；管理用 `/dn raid list|info|create|delete|start|stop|reset|kick|forcejoin|edit`（含 `edit <id> spawn_strategy <random|sequential|team>`）（W13 起直接挂 `/dn` 根）（OP4，操作留痕 `logs/deltanexus/match/admin-<日期>.log`）；加入战局由服务端权威判定（权限 / 阶段 / 满员 / 准入价值）并回执失败原因；局内右上角 HUD 显示剩余时间 / 阶段 / 队伍 / 准入价值；`/dn reload` 热重载全部战局配置；W13 起新增 6 个 `spawner_*` 字段（战局刷兵，见下）。**B13-C 起战局可以跑在空维度里，一局一格**：管理员先用 `/dn raid bounds <战局id> pos1` / `pos2` 在源世界圈出「那块已经建好的地」，开启多实例后每局把这块地整块复制到 `deltanexus:matches` 的一格，**格子边界之间至少隔 1024 格**（`match/global.json` 的 `world.*`，见配置目录）。**没圈范围的战局仍然留在源世界里跑**，不会因为开了多实例就打不开。
- **死亡盒 + 物品价值**（0.6.0Beta / W2）：死亡时在死亡位置生成容器装「带入快照 + 战局内拾取」，九步放置算法（可替换方块 / 向下扫找支撑 / 螺旋扫描 / 回查容器 / 保护地 fallback），**任何路径都不丢物品**，失败写 `logs/deltanexus/match/death-box-<日期>.log`；价值表 `config/deltanexus/value/item_values.json`（优先级 `by_id > by_tag > by_size > default`）用于准入价值与死亡盒。
- **撤离点与结算**（0.6.0Beta / W3）：撤离点配置 `config/deltanexus/extract/points.json`——每点可选 box/cylinder 区域、四类需求（无 / 拉杆 / 物品 / 货币）、warmup（开门等待）/ open（时间窗）/ stay（连续停留）三段时间与 stay/round_end 结算模式。局内右上角 HUD 实时显示撤离进度与需求（最多 3 行），客户端命令 `/dnextract [list|interact <id>|clear]`；连续停留达标自动结算：扣需求成本 → 战利品按价值入库或计价 → 离局 → 执行 `on_extract` 钩子。进局背包全量快照 + 战利品增量按 NBT 计数差计算，**任何路径都不丢物品**。管理用 `/dn extract …`（OP4）。
- ~~**爆破战局**（0.6.0Beta / W4）：攻守两队回合制——准备 / 回合 / 下包 / 拆包 / 回合结束 / 对局结束；C4 与钳子为物品，下包/拆包为长按进度；回合内独立经济与商店、击杀/安放/拆除奖励~~ —— **B13-A 整块删除**（用户 m18615「爆破也删了」）：`match/bomb/` 14 文件、`client/bomb/` 2 文件、3 个网络包、9 件道具、3 个测试类 38 例、配置页 `bomb`、Web 页 `sec-cfgbomb`、67 条语言键全部移除。`match/bomb/*.json` 留在磁盘上但不再被加载，可以自行删。**现在只有搜打撤一种战局。**
- **战利品 v4 + 方块实体 capability 绑定**（0.6.0Beta / W5 → W9 重写 → **0.6.0 重建 B1 改绑定载体 → W19 升 v4**）：战利品表 `config/deltanexus/loot/tables.json` 为 PhatLoots 语义（`version:4`：表级三字段 `display_name`（容器标题）/ `reset_seconds`（搜空后冷却秒数，0 = 不冷却，上限 86400）/ `global`（冷却与已搜格全服共享）+ `loot_list` 嵌套 `collection`/`item`/`currency`/`command`，概率 0–100、`roll_for_each` 或 `lower..upper` 加权抽取，深度上限 8）。**W19 起旧字段 `auto_loot`/`break_and_respawn`/`loot_conditions`/`by_trigger` 与 v1/v2/v3 迁移全部删除**，只认 `loot_list`，版本号不是 4 就直接按 v4 重写。**B1 起方块绑定存该方块自己的方块实体 capability（`deltanexus:loot_binding`，含表 id / `open_mode` / 已装填标记）**，因此克隆方块、结构方块复制粘贴、搬世界后绑定都自动跟随；旧的世界存档 `deltanexus_loot_links.dat` 已废弃不读，**旧存档里的绑定需重新绑**。绑定器 `deltanexus:loot_binder`（`/dn loot binder <表id>` 领取，手持右键方块即绑定，**绑定优先于开容器**——手持绑定器点已绑定/可绑方块不会打开原版界面）或 `/dn loot bind|unbind|info|openmode|reset`；**只能绑带方块实体的方块**（箱子/熔炉/木桶等，石头/泥土/玻璃不可绑）。`open_mode` 三档：`direct`（右键直开）/ `lock`（保险箱密码盘）/ `decrypt`（电脑解密盘）。**W21 起搜刮改为「开箱自动逐格揭开」（照 PhatLoots 手感）**：右键打开绑定的容器，服务端立刻整表掷一次，把所有掉落**随机铺进 54 个格子**（不是从左上角按顺序排，避免一眼看出有几件）、每格先显示「搜刮中」占位物；随后服务端按**每格各自的时长**自动一格一格换成真物品（单格时长按 `grid_classes.json` 的 `search_seconds` 分级，未配类的物品回落到 `search_default_seconds`，默认 0.5 秒，**不会因为没配就秒搜**），伴随拾取音效。**真物品留在容器槽里，玩家自己拿**——没揭开的格显示占位物且拿不走（`LootSlot.mayPickup` 拦截），揭开后立即可拿。关掉界面只是暂停，重开继续揭开；**没有长按、没有进度条、客户端不发任何搜刮包**。**每个玩家的搜刮进度彼此独立**——别人搜过的箱子你打开照常从头搜，不会互相覆盖；**搜完的容器仍然可以打开**，看到的是「自己还没拿走的东西」（拿走的不会长回来、也不会重新掷表），打开后立刻关掉再打开**不会跳过任何一格**（暂停期间时间不推进）。**搜空后按表级 `reset_seconds` 进入冷却**，冷却中右键会提示剩余时间（`/dn loot reset` 可立刻清）；容器标题取表级 `display_name`，没配就显示「战利品容器」，**不会出现裸 id 或裸翻译键**。**W13 起战利品只服务绑定容器**：旧四触发（开容器/破方块/击杀/撤离）已下线，不介入原版方块破坏掉落；电脑/保险箱方块已删除。
- **DFS 联动 / 配置 API**（0.6.0Beta / W6，W13 调整，W19 清理；**B12-A 起弹甲部分整块删除**）：~~护甲分级（NBT `dn.ArmorTier`）× 部位系数；伤害倍率按（弹种, 等级）在 `bullet/BulletMath` 结算，tooltip 显示「弹药分级 / 护甲分级」~~ —— 这一整套在 B12-A 随子弹分级系统一起删掉了，伤害与护甲交回 TACZ / 原版；`compat/DfsCompat` 全反射联动 dealt_force_skills（背包/仓库体力条第 4 行、摸金开局回合重置，未装自动隐藏）；权限扩为 8 类（新增 `match_play` / `match_admin`），新增 `/dn migrate config`；Web 编辑器新增 6 个配置页（战局/撤离点/战利品/物品价值/弹甲/世界规则矩阵）。
- **HUD 重做**（0.6.0Beta / W15）：右上角只保留战局信息（阶段/剩余/队伍），天气/昼夜/维度整块移除；子弹等级移到屏幕左侧中部小方框（只显示数字、持 TACZ 枪械才显示）；撤离点移到右侧独立纯文字面板（点名/状态/倒计时、分页、无图标）；HUD 布局编辑器对应为 9 行（6 固定项 + 3 元素）。
- ~~**战局/爆破入口拆分**（0.6.0Beta / W15）：`M` 只开搜打撤大厅，爆破大厅用新按键 `key.dn.open_bomb_lobby`（默认未绑定）或 `/dn bomb`~~ —— **B13-A 起爆破大厅、按键、指令全部删除**，`M` 是唯一的战局入口。
- **撤离点队伍规则**（0.6.0Beta / W15）：战局 JSON 的 `team_extract_points` 为每个队伍追加专属撤离点（`{"team-1":["extract_a"]}`），`extract_points` 仍是所有队伍可用的全局点；拉杆/按钮、HUD 下发、交互结算全部按队伍过滤。
- **游戏内配置页**（0.6.0Beta / W16–W19，**B12-B 起全部自绘、无任何界面前置库**）：`/dn config world` 打开「世界规则 **14 个开关**」（B6 加 `manufacture`；B12-A 删掉 `ballistic` / `bullet` 两位；**B13-A 删掉 `bomb`**），按**通用/搜打撤两组**逐项开关、点击即时生效（改的是当前维度，服务端权威回写并广播）；**W19 新增 `/dn config loot`**——表 id 下拉 + 容器标题 + 搜空冷却秒数 + 全服共享开关 + 保存/刷新，改的是 `tables.json`；**W19 UI 重做后条目也能在游戏内改**（「掉落条目」页签支持增删改整棵条目树并整棵写回），但**游戏内页仍不能新建表**。**B12-B 起客户端不再需要安装任何界面前置库**（ModularUI 已整块移除，`mods/` 里留着 `modularui-mc1.20.1-3.3.1.jar` 也不影响、可以删掉）。世界规则也可用 `/dn world` 指令改。**B12-E 起 `extract` / `raid` 两页会把配置里的世界空间对象直接画到世界上**（撤离点线框盒 / 出生点十字 / 刷兵点 / 战局范围框），点表单里的一行就点亮对应的框——配撤离点终于不用在脑子里还原六个数字了（`bomb` 页与炸弹安放点 / 购买区在 B13-A 随爆破删除）。**B13-C 起 `raid` 页还能画战局范围**：圈好的那块地画成一个大线框盒，复制到空维度时按它算尺寸。（B12-B 起配色统一到 `DnTokens` 设计令牌：暗底 + 单金强调 + 1px 冷灰描边 + 三级背景层次。）**B7 新增通用配置页 `/dn config edit <页> [文件]`**：一套 schema 驱动的表单渲染器覆盖**全部 15 个配置页**（战局 / 战局全局 / 撤离点 / 战利品 / 世界规则 / 物品价值 / 解谜容器 / 交易行 / 物品分类 / 升级树 / 全局 lore / 安全箱限制 / DFS / 物品尺寸 / 工作台；B12-A 删掉弹甲 / 弹夹两页，18 → 16；**B13-A 删掉爆破页，16 → 15**），布尔给开关、数字给带范围校验的输入框、枚举给点击循环、对象给分组、数组和字典能增删条目；字段名有中文标签（`cfg.field.*` 216 条），没见过的字段直接显示原始键名而不会崩页。**B8 新增「终端总览」**：默认键 **P**（`/dn` 裸指令同效）一屏打开配置入口——15 个配置页分三组 + HUD 编辑器 / 引导教程 / 按键设置，共 **19 个入口**（B10 起只管配置；B12-C 删掉「弹匣」死按钮、B13-A 删掉「爆破」格）。首次进通用配置编辑器会自动播 7 步引导（可跳过、可重来）。撤离点 HUD 每行现在有**方向箭头与距离**（HUD 编辑器里能单独关掉）。**B10b 修掉配置编辑器的三处缺陷**：战局的 `hooks` 指令钩子不再会被「改一次就整组消失」（原来被当成单行文本，一改就把数组替换成字符串）；游戏内编辑器现在能改刷兵六项与队伍专属撤离点（此前只有 Web 能改）；撤离点列表、刷兵点位组、价值表的 `by_id` / `by_tag` 等**所有标量列表的取值与写入都恢复正常**（原来路径多拼一层，读永远空、写会建无效键）。配置项都可用 `/dn config edit <页>` 或 Web 编辑器逐字段改。


> **W7 起**客户端旧指令并入 `/dn` 子指令；**W13 起服务端管理树直接挂 `/dn` 根**：`/dn raid …`（含 `/dn raid world`、`/dn raid extract`、`/dn raid bounds`）、`/dn world`（两组视图）；**B13-A 起 `/dn bomb` 整棵子树删除**；`/dn admin` 已不存在（`/dn spawner` 在 B5 恢复了运行入口，见下）。
- ~~**子弹分级 / 混合弹夹 / 伤害接管**（0.6.0Beta / W7，TACZ 软依赖）~~ **已在 B12-A 整块删除**（用户 m14724「砍掉 子弹分级与弹甲 系统，我们不需要了，别人实现的更好」）：不再有分级子弹物品 / 等级轮盘 / R 键换弹与压弹计时 / 子弹等级 HUD / 弹甲 tooltip，`/dn bullet` 指令、`ballistic/bullets.json` 与 `magazines.json`、`deltanexus:bullet_tiers` 创造页、TACZ 编译期与运行期依赖全部移除；伤害交回 TACZ 自己的结算（未装 TACZ 时护甲退回原版数值）。
- **统一 HUD（HUD 集合整合）**（0.6.0Beta / W7）：单块面板整合战局头 / 撤离点分页 / 维度昼夜天气 / 子弹等级，四角锚点、像素偏移、面板宽度、元素开关、撤离点每页数量与自动翻页间隔都可配（`config/deltanexus/core/hud.json`，展开格式）；战局/撤离点/世界状态行只在该战局正式开局（RUNNING）后显示，退出战局立即消失；**W13 起子弹等级行常驻**（不必进战局）；`/dn hud` 打开布局编辑器（或自设按键）。撤离点仍由每个战局的`extract_points[]` 绑定。关闭 `unified` 回退到 0.6 的三块独立 HUD。
- **指令并入 `/dn` + Web 结构化表单**（0.6.0Beta / W7）：旧 `/dnmatch`、`/dnextract`、`/dnlock`、`/dndecrypt`、`/dnbomb` 迁移为 `/dn` 子指令（`/dn lock`、`/dn decrypt` 为同批迁移，W7 收尾按需求移除），服务端管理树 W7 时移入 `/dn admin`、**W13 起改为直接挂 `/dn raid` / `/dn bomb` / `/dn world`**，`/dn help` 恢复原有全部条目并覆盖新增子指令；Web 战局/撤离点/战利品/弹夹页改逐项表单（去掉大文本编辑器），移除独立物品价值页（价值改从物品 Lore 价格行解析求和），所有配置 JSON 统一展开格式；W7 收尾给页面响应加 `Cache-Control: no-store`、进入配置页自动打开首个文件、窄屏导航换行；W9 起五页（战局/撤离点/战利品/弹夹/世界规则）改为进入自动读取的语义化表单（去掉配置文件列表 / RAW JSON 预览 / 未加载空态），未知字段保存时原样保留，配色达 WCAG AA。

## 按键

| 按键 | 功能 |
|:---|:---|
| **P** | 打开**三角联结终端**（B8 新增；**B10 起只管配置**——一屏铺开 16 个配置页（三组）+ HUD 编辑器 / 引导教程 / 按键设置，共 20 个入口；`/dn` 同效）。**2026-11-29 起需要 OP 等级 2**（服务端判定；权限不足会提示「三角联结终端需要 OP 等级 2 才能打开」） |
| 未绑定 | 打开仓库 |
| 未绑定 | 打开工作台总览 |
| 未绑定 | 打开特勤处 |
| **R** | 旋转光标物品（格式背包容器界面内） |
| 未绑定 | 打开交易行（默认不绑定） |
| 未绑定 | 打开统一 HUD 布局编辑器（W7，默认不绑定） |
| **M** | 打开搜打撤大厅（0.6.0Beta；W15 起只开搜打撤；B13-A 起是唯一的战局入口） |
| 未绑定 | 打开队伍界面（B11a） |

键名已汉化，可在 `选项 -> 控制 -> 三角联结` 修改。

> **已删除的按键**：子弹等级循环（左 Alt）与换弹 / 子弹轮盘（R）随 B12-A 删掉子弹分级系统一并移除；爆破大厅按键随 B13-A 删除。

## 指令

权限要求 2，部分要求 4；全部子指令支持 TAB 动态补全，`/dn help` 一行一指令。

```text
open warehouse|special|manufacture|trade   打开仓库 / 特勤处 / 工作台总览 / 交易行（或 B / V / G 键）
admin <子指令>                        管理指令统一入口（B8：open/raid/bomb/loot/door/dfs/perm/reload/export 等 29 项，权限不绕过）
reload                                热加载配方、升级树、工作台等全部 JSON 配置
export                                导出配置备份到 config/deltanexus/backup/
info                                  查看当前全部配置

setting speed <0.01-100>              制造速度倍率（只影响新任务）
setting queue <1-100>                 每工作台并行队列上限
setting mode offline|online           制造计时模式（离线/在线）
setting currency scoreboard <目标名>   计分板货币（默认 dn_money）
setting currency vault                Vault 经济
setting currency playerpoints         PlayerPoints 点券

warehouse rows <1-64>                 仓库总行数（每行 9 格）
warehouse slots <0-576>               0 级初始解锁槽位
safe size <宽> <高>                    安全箱默认尺寸（1x1 ~ 3x3）
safe get                              查看安全箱配置与升级树
safe add <等级>|remove <等级>           增删安全箱升级等级节点
safe cost <等级> <费用>                 设置安全箱升级费用
safe rows <等级> <行> <列>             设置安全箱解锁行 x 列
safe additem <等级>|delitem <等级> <索引>|setitem <等级> <索引> <数量>
safe restrict <item|any> <exact|contains> <nbt>   添加安全箱 NBT 限制
safe restrictions                      查看限制列表
safe unrestrict <索引>                 删除限制

workbench list|add <id> <显示名>|remove <id>|rename <id> <新名>
recipe list <工作台id>|get <配方id>
recipe add <工作台id> <配方id>|remove <配方id>|rename <配方id> <显示名>
recipe addinput|addoutput|delinput|deloutput|setinput|setoutput <配方id> ...
recipe time <配方id> <秒>|level <配方id> <等级>|parallel <配方id> <上限>|reload

tree get|add <等级>|remove <等级>|cost <等级> <费用>|slots <等级> <槽位数>
tree additem <等级>|delitem <等级> <索引>|setitem <等级> <索引> <数量>

data <玩家> get|level <等级>|slots <槽位数>|safe <等级>|reset
perm get [目标]|set <目标> <warehouse|workbench|special|safe_box|trade|gear|all> <allow|deny>|remove <目标>
perm default <...> <allow|deny>|op <allow|deny>|getop
perm match list|set <类型> <allow|deny>|reset   战局内禁用权限的全局默认（B3，OP2）：九类 = warehouse/workbench/special/safe_box/trade/gear/match_play/match_admin/key_pack_edit；
                                     出厂默认禁 仓库/工作台/交易行/卡包编辑；改完即时生效
feature get [目标]|set <目标> <allow|deny>

trade list|get <商品id>
trade cat list|add <id> <显示名>|rename <id> <名>|remove <id>
trade good add <分类> <id> [显示名]            用主手物品上架（含 NBT 模板）
trade good remove|rename|move|enable|buyable <…>
trade item fromhand <id>|unit <id> <n>|mode <id> <id|full_nbt|partial_nbt>
trade item key add <id> <键> [exact|contains|specified] [值]|list|remove <…>
trade item durability <id> <on|off> [op] [值]   耐久度要求（= / < / > / <= / >=，默认关）
trade price <id> <buy|sell|market> fixed|formula|unset <…>
trade limits <id> <min> <max> [block]         库存上下限（-1 = 不限，上限不能为 0）
trade refill all [n]|category <分类> [n]      全局 / 分类补货（省略 n 用默认补货量）
trade refill empty <on|off> [n] [间隔秒]      空货补货（库存为 0 时自动补）
trade refill timer <on|off> [n] [间隔秒]      定时补货（每间隔给在售商品补）
trade refill status|stock <id> add <n>|set <n>  补货设置 / 单商品库存直改
trade feed list|refresh|setting get|multiplier|feed_interval|timeout|sell_enabled|spread_guard|refill_amount|reload
trade setting sell_enabled false              关闭回收
trade setting spread_guard warn|block|off     价差保护

grid list|size <宽> <高>|remove <物品ID>|hotbar <规则>
grid setclass <类名> [物品ID]|unsetclass [物品ID]   类名前移，物品 ID 可缺省（用主手物品）
class list|set <类名> <R> <G> <B>|remove <类名>|setclass <类名> [物品ID]|unsetclass [物品ID]
grid containers|register|unregister <类名>    容器注册管理
/dn dfs link [raid|home|special|reselect] [true|false]
                                       DFS 联动的四个开关（B14-A 扩到四个，OP4）：不带参数打印全部状态；
                                       special 打开 = 禁用 DFS 特勤处界面（连换角色入口一起）；
                                       reselect 打开 = 换角色不再消耗浮木（客户端能点、服务端也不扣）
/dn botpreset list|info <id>|create <id> [干员id]|remove <id>
                                      人机预设库（B14-B，OP2）：list 打印全部预设与文件路径；
                                      create 建一个空预设（人数默认 4、权重 10、难度 1.0）
/dn botpreset character <id> <干员id|->     设干员（`-` = 让 DFS 自己挑）；id 形如 dealt_force_skills:assault/d_wolf
/dn botpreset count|weight|difficulty <id> <值>
                                      人数 1–64 / 权重 1–1000 / 难度倍率 0.05–5.0
/dn botpreset name <id> <显示名>            只改显示名，不改 id
/dn world list|set|reset                 世界功能开关（按维度启用/禁用；W13 起 list 按 通用/搜打撤两组；功能 id 见 world_rules.json）
/dn raid world list|set|reset            只看搜打撤相关功能（W13；越权设置报「不属于本系统」）
/dn raid bounds <战局id> pos1|pos2|clear|show
                                      圈出战局在源世界里的物理范围（B13-C，OP4）：站在对角各按一次，
                                      两个角齐了就写盘；开启多实例后这块地会被整块复制到空维度
                                      的一格，格子边界之间至少隔 min_spacing（默认 1024）格；
                                      clear 清空（之后该战局退回源世界跑）、show 只读打印尺寸与体积
/dn raid list|info|create|delete|start|stop|reset|kick|forcejoin|edit
                                       搜打撤管理（W13 起直接挂 /dn 根，OP4）：list/info 查看已装载定义，create 写默认 JSON，
                                       start|stop|reset 启停实例，kick|forcejoin 管理玩家，edit 改字段；
                                       战局刷兵 spawner_* 字段在战局 JSON 或 Web 战局页配置；
                                       操作留痕 logs/deltanexus/match/admin-<日期>.log
/dn raid perm <战局id> list|set <类型> <allow|deny|inherit>|reset
                                      战局内禁用权限的战局级覆盖（B3，OP4）：inherit = 删除这一位、跟随全局；
                                      只写覆盖的位，未覆盖的位跟随 match/global.json 的全局默认
/dn raid extract list|info|create|delete|enable|disable|pos|edit
/dn raid extract lever <id> list|add <name> [x y z]|remove <name>|radius <name> <半径>|enable|disable <name>|clear
                                      撤离点自带拉闸坐标（B5，OP4）：不配 points 时回落刷兵点位组；
                                      add 不传坐标取视线所指方块，同名覆盖并沿用旧半径/启停
                                       撤离点管理（W3，OP4）：list/info 查看 / create 写默认 JSON / delete 删文件 /
                                       enable|disable <id> 启停 / pos <id> 用当前坐标写 box 区域 /
                                       edit <id> <字段> <值>（display_name/enabled/dimension/shape/requirement.mode/time.*/settlement）
/dn loot table list|info|reload 战利品表查看 / 热重载（W5-A；W19 起按 v4 结构展示，表 id 有自动补全）
/dn loot table name <表id> <标题>|clear-name <表id>|reset-seconds <表id> <秒>|global <表id> <true|false>
                                       改表级字段（W19 补丁，OP2）：容器标题 / 清标题 / 搜空冷却秒数（0–86400）/ 全服共享；
                                       表 id 有自动补全，改完立即写盘生效
/dn loot bind <表id> [x y z [world]]  把方块绑定到战利品表（缺省取视线 6 格内方块；B1 起存方块实体 capability，表 id 有自动补全）
/dn loot unbind|info [x y z [world]]  解除方块绑定 / 查看绑定信息（W9；B1 起 info 额外打印 open_mode，W19 起还打印容器标题 / 冷却秒数 / 全服共享 / 当前冷却剩余）
/dn loot openmode <direct|lock|decrypt> [x y z [world]]
                                      设置绑定容器打开方式（B1 新增）：direct 直开 / lock 密码盘 / decrypt 解密盘
/dn loot reset                          清掉视线 6 格内方块的搜刮进度与冷却（W19 新增；W20 起支持四种形态）
/dn loot reset [x y z [world]]           清掉指定坐标容器的搜刮进度与冷却
/dn loot reset <角1> <角2> [world]       清掉两角围成盒内全部容器的进度与冷却（W20 新增，角点顺序任意）
/dn loot reset <world>                   清掉该维度内全部容器的进度与冷却（W20 新增）
/dn loot binder <表id>                获得战利品绑定器（木棍贴图，W9；W11 起手持右键弹战利品表选择界面、选定后右键方块绑定、潜行右键方块重选；B1 起只能绑带方块实体的方块，表 id 有自动补全；W19 补丁起潜行右键空中直接打开战利品表配置页并选中当前表）
/dn tool extract|raid|spawner|loot|value|rule|teleport <…>
                                      发放 7 根配置标记棒（W9/W13，OP2）：撤离点 / 战局出生点 /
                                      刷兵点 / 战利品试抽 / 物品价值查询 / 世界规则 / 传送；手持右键弹选择界面（潜行右键重选）
                                      （B13-A 删掉 C4 安放点 / C4 拆包点两根，9 → 7）
/dn hud [toggle|anchor|offset|page|info|reload|save]  （客户端指令，需在客户端执行；W7 统一 HUD 布局）
                                      统一 HUD 布局（W7，客户端命令；元素 raid_info/extract_points；B12-A 删掉 bullet_tier）
/dn container give computer|safe    已移除（W13 起电脑/保险箱方块本身也已删除，用 /dn loot binder 获取绑定器）
/dn migrate config                  重跑配置分目录迁移（W6-D，幂等）

/dn gear set <backpack|rig> <宽> <高>     手搓物品登记为规格装备（最大 9×12）
/dn gear remove|list                   取消手搓物品登记 / 列出全部登记项
/dn gear equip                         手搓装备穿上并打开界面
gear unequip <backpack|rig>|open <backpack|rig>   卸下并放回背包 / 打开已装备容器

web on|off                               启停 Web 网页编辑器
（B5 起 /dn spawner 恢复独立运行入口：help|list [pattern]|info <name>|run <name>|dry-run <name>|log [level]，OP2。
刷兵仍可由战局 JSON 的 spawner_* 字段按开始秒数/间隔调度；刷兵器与点位组留在世界存档 spawners.json/pointgroups.json，
配置编辑用 Web 战局页、标记棒或直接改文件）
help                                    指令帮助
```

客户端命令（不需要 OP、不需要服务端）：

```text
# 电脑/保险箱已改为战利品方块（右键打开、自动逐格揭开，物品留槽里自己拿）；
# 解谜客户端命令 /dn lock 与 /dn decrypt 已在 W7 收尾按需求移除。

/dn raid                                 打开搜打撤大厅（M 键同效）
/dn raid list                            打印缓存的搜打撤战局列表
/dn raid refresh                         向服务端重新查询战局列表
/dn raid join <id>                       加入战局（服务端权威判定；失败会在动作栏给出原因）
/dn raid ready [true|false]              准备 / 取消准备
/dn raid leave                           离开当前战局

（撤离点 W12 起无独立客户端指令：进入区域后 HUD 自动显示 warmup/open/stay 进度，满足需求且连续停留达标即自动结算）

（`/dn bomb` 与它的 info / shop / buy / plant / defuse 五条子指令在 B13-A 随爆破系统一并删除）

/dn config                               列出可用的游戏内配置页（W16，客户端指令）
/dn config world                         打开「世界规则 14 个开关」界面（W16；B12-B 起自绘，无前置库）
/dn config loot                          打开「战利品表配置」界面（W19）：选表 → 改容器标题 / 搜空后冷却 / 全服共享 → 保存
/dn config door                          打开「门禁配置」界面（B2）：受管门列表 + 卡定义（B12-B 起自绘）
/dn config dfs                           打开「DFS 改枪台兑换规则」界面：总开关 / 兑换比 / 最多降低 / 最多提升 → 保存
/dn config edit <页> [文件]               打开「通用配置」界面（B7）：15 个配置页共用一套表单，覆盖 95% 以上字段；页 id 有 Tab 补全，多文件页（战局）点标题循环切文件
```

## 配置目录

`config/deltanexus/`，热加载。

| 文件 | 内容 |
|:---|:---|
| `ModConfig.toml` | 仓库行数 / 0 级槽位 / 制造倍率与队列 / 货币类型 / 计时模式 / 安全箱默认尺寸 / GUI 白名单 |
| `client-ui.toml` | 客户端界面白名单与背包/容器界面替换开关 |
| `common.toml` | 快捷栏规则、网格容器注册、兼容开关 |
| `deltanexus-sizes.json` | 物品占用尺寸 |
| `grid_classes.json` | 物品类颜色、物品归属、**搜刮单格时长 `search_seconds`**（W21）、**`search_enabled`（类时长优先开关，缺省 true）与 `search_default_seconds`（兜底秒数，缺省 0.5）**（W22）；用 `/dn class search` 查看与调整 |
| `upgrade_tree.json` | 仓库 + 安全箱升级树 |
| `global_lore.json` | 全局物品 lore 规则（物品 ID + 匹配模式 + NBT 规格 → 追加说明行） |
| `lock_demo.json` | 密码锁演示盘面（0.6.0Beta）；**需手动创建，默认不自动生成**（缺省用内置默认盘面）：`columns/rows/target_row/hint/rows_per_second/speed_gain_per_column/perfect_tolerance_rows/hit_window_rows/max_misses/miss_cooldown_ms/auto_unlock_seconds/alphabet/title` |
| `decrypt_demo.json` | 电脑解密盘面（0.6.0Beta）：`title/digits/auto_crack_seconds/max_misses`；**需手动创建，默认不自动生成**（密码随机生成，不落盘） |
| `dfs/dfs_workbench.json` | ★ 0.6.0Beta（DFS，2026-11-09）：DFS 改枪台兑换规则——`version:1` + `enabled`（总开关）+ `exchange_gain`（降低 1 点换多少点，默认 2，0~1024）+ `sacrifice_percent`（最多降低百分比，默认 75）+ `improve_percent`（最多提升百分比，默认 -2）；**`-1` = 不限制、`-2` = 沿用原版公式**；`/dn reload` 热重载，也可 `/dn dfs workbench`、`/dn config dfs`、Web「DFS 改枪台」页改 |
| `dfs/dfs_link.json` | ★ **B14-A（用户 m20931）**：DFS 联动开关——`raid_enabled`（搜打撤战局总开关，默认 `true`）/ `home_takeover`（「可进入地区」按钮接管成我们的战局大厅，默认 `true`）/ **`special_ops_disabled`（禁用 DFS 特勤处界面，默认 `false`）** / **`unlimited_reselect`（换角色不消耗浮木，默认 `false`）**；也可 `/dn dfs link [raid|home|special|reselect] <true\|false>` 改，改完即时生效、写盘 |
| `world_rules.json` | ★ 0.6.0Beta（W1-B，W7 收尾扩 16 项，B6 扩到 17 项，**B12-A → 15 项，B13-A → 14 项**）：世界功能开关——`default`（全维度默认）+ `by_dimension.<维度id>.<功能id>` 单项覆盖；功能 id 见 `WorldFeature`；损坏回退默认；**W16 起可游戏内 `/dn config world` 可视化开关（B12-B 起自绘，不需要任何前置库）** |
| `match/global.json` | ★ 0.6.0Beta（W2/W13，B3 扩第 5 组，**B13 换掉第 4 组**）：战局全局规则——`raid`、`death_box`、**`world`（B13-C：`multi_instance` 默认 **true** / `void_dimension` 默认 `deltanexus:matches` / `min_spacing` 默认 **1024** 夹 0–65536 / `blocks_per_tick` 默认 **4096** 夹 64–262144 / `clear_on_release` 默认 false）**、**`match_permissions`（B3：战局内禁用权限的全局默认，九键全量；出厂禁 仓库/工作台/交易行/卡包编辑）**；`bomb` 组与 InfiniVerse 的 `dynamic_dimensions` / `dynamic_dimension_prefix` / `release_on_match_end` 三键已在 B13 删除（残留被忽略）；可 `/dn perm match` 或 Web「战局·全局」页改 |
| `match/raids/<id>.json` | ★ 0.6.0Beta（W2/W13，B3 扩战局覆盖，**B13-C 加 `bounds`**）：搜打撤战局定义——display_name（**W13 起写字面量中文**）/ enabled / dimension / spawns[] / extract_points[] / duration_seconds / invulnerable_seconds / mid_join / death_rejoin / access_value / team / multi_open / inventory / hooks / **`match_permissions`（B3：战局内禁用权限的战局级覆盖，只写要覆盖的位；空覆盖时该键完全不写）** / **`spawn_strategy`（B4：出生点分配策略 `random`（缺省）/ `sequential` / `team`）** / **`bounds`（B13-C：源世界里那块地的长方体范围，`{"min":[x,y,z],"max":[x,y,z]}` 或扁平六键；不配就留在源世界跑，配了才会复制进空维度）** / **spawner_enabled / spawner_world / spawner_start_seconds / spawner_interval_seconds / spawner_groups / spawner_max_alive** / **`bot_fill_enabled`（B14-B：是否用 DFS 干员人机填充空队，默认 `false`；未装 DFS 时开关无效）** / **`bot_pool`（B14-B：本局用哪些人机预设，id 数组，默认空；失效 id 只 warn 不拒开局）**；缺失自动生成 `raids/example.json`（`enabled:false`，display_name=示例战局） |
| `match/bot_presets.json` | ★ **B14-B（用户 m21880）**：人机预设库——`version:1` + `presets` 表（最多 128 个）。每个预设：`display_name`（显示名，可空）/ `character`（DFS 干员 id，形如 `dealt_force_skills:assault/d_wolf`，空 = 让 DFS 自己挑）/ `count`（这一队填几个人机，1–64，默认 4）/ `weight`（池子里的抽取权重，1–1000，默认 10）/ `difficulty_scale`（难度倍率，0.05–5.0，默认 1.0）/ `attributes`（可选，按属性单独覆盖倍率，键是 DFS 的 12 个难度键之一）；改完**下一局生效**（开局那一刻冻结进本局），也可 `/dn botpreset` 或 Web「人机预设」页改 |
| `value/item_values.json` | ★ 0.6.0Beta（W2，W3 扩展）：物品价值表——`default` + `by_id` / `by_tag` / `by_size`（优先级 by_id > by_tag > by_size > default）+ `from_trade_price{enabled,ratio}`（交易行价格折算，优先级最低） |
| `extract/points.json` | ★ 0.6.0Beta（W3，B5 扩 lever）：撤离点配置——id / display_name / enabled / dimension / shape（box 或 cylinder）/ requirement（none/lever/item/currency）/ time（warmup/open/stay 秒）/ settlement（stay/round_end）；**`requirement.levers.points`（B5：自带拉闸坐标列表 name/x/y/z/radius/enabled，优先于 `point_group`；未配回落刷兵点位组）**；缺失自动生成空白表 |
| ~~`match/bomb/<id>.json`~~ | ~~0.6.0Beta（W4）：爆破战局定义~~ —— **B13-A 起不再被加载**，文件留在磁盘上不删，可以自行清理 |
| `loot/tables.json` | ★ 0.6.0Beta（W19 起为 **v4**）：战利品表——`version:4` + 表级三字段 `display_name`（容器标题，字面量）/ `reset_seconds`（搜空后冷却秒数，0 = 不冷却，上限 86400）/ `global`（冷却与已搜格全服共享）+ `loot_list` 嵌套 collection/item/currency/command（概率 0–100、深度 8 上限）；**v1/v2/v3 迁移与旧字段 `auto_loot`/`break_and_respawn`/`loot_conditions`/`by_trigger` 已彻底删除**，版本号不是 4 就按 v4 重写；**方块绑定 B1 起存方块实体 capability（不写 config、不写世界存档 SavedData）**，绑定器 `deltanexus:loot_binder`；**W19 起可游戏内 `/dn config loot` 改表级三字段** |
| `container/puzzle_containers.json` | 历史解谜容器配置；W13 起电脑/保险箱方块已删除，加载时过滤旧 `deltanexus:computer|safe` 条目，默认空模板 |
| `core/hud.json` | ★ 0.6.0Beta（W7，config/deltanexus/core/）：统一 HUD 布局（锚点/偏移/宽度/元素开关/撤离点分页） |
| `workbenches.json` | 工作台注册表 |
| `recipes/<workbench>/` | 配方 JSON |
| `permissions.json` | 全局默认 + 玩家覆盖权限，玩家功能开关 |
| `safe_box_restrictions.json` | 安全箱 NBT 限制 |
| `trade.json` | 交易行全局设置 + 分类 + 商品 |
| `trade-stock.json` | 交易行运行时库存 |
| `web-editor.yml` | Web 编辑器 host / port / public-url / token_auth |
| `backup/` | `/dn export` 与死亡备份输出 |
| `global.json` | 刷兵全局保护（数据层，实际路径 `config/deltanexus/global.json`；W13 起刷兵由战局调度） |
| `logging.json` | 刷兵日志配置（数据层，实际路径 `config/deltanexus/logging.json`） |
| `spawner/<世界文件夹>/spawners.json` | 刷兵器定义（数据层，供战局 `spawner_groups` 引用） |
| `spawner/<世界文件夹>/pointgroups.json` | 点位组（数据层；炸弹安放点/标记棒复用） |

首次启动自动生成默认文件；之后修改 JSON 可热加载。

> **0.6.0Beta 起配置分目录（W1-A）**：`config/deltanexus/` 下按模块分子目录 `core/ grid/ warehouse/ trade/ match/ extract/ value/ loot/ container/ dfs/`（`ballistic/` 已在 B12-A 删除；`permissions.json`、`spawner/`、`web-editor.yml` 仍在根）。首次启动会把上表中 9 个已知配置搬到对应子目录，**旧文件改名 `<名>.legacy.bak` 保留**，无需手工迁移；搬不动（占用/权限）时回退旧路径，配置照常可读写。

## 格式背包与网格内核（0.5.0Beta）

0.5.0Beta 内核重写为 `GridStore`。协议仍为 `dn3`，客户端/服务端必须同版本。

### 核心模型：只存锚点

| 层 | 内容 |
|:---|:---|
| `GridStore` | 只存锚点 `LinkedHashMap<Integer, GridEntry>`，占用由 `footprint/occupancy` 现算 |
| 写入口 | `place / take / move / rotate / compact`，唯一写路径 |
| `GridEntry` | 不可变 record |
| `GridNbt` | `{format_version:1, entries:[…]}`，旧平铺格式自动迁移并保留 `.bak` |
| `GridHandlerBridge` | 把 `GridStore` 暴露成旧 `ItemStackHandler` 形态 |
| `GridMarker` | `{ DeltaNexus: { rot, gear } }`，历史键只读兼容，不再新写 |
| `StoreContainer` | 把「只存锚点」模型暴露成原版容器 |

### 关键保证

- **无占位物**：足迹内非锚点格就是空；`blocked_slot` 只作为历史数据被检测并清理。
- **不可能复制**：`move/rotate/compact` 强制守恒；`place/take` 明确标注物品进出容器；提交前后校验实例共享。
- **不可能重叠**：`validate()` 任意时刻可判定；非法即回滚。锁定格上允许既有物品，不因此丢物品。
- **单一几何引擎**：布局下发、点击解析、交易交付、整理全部以 `GridStore` 条目为准。
- **构造期不回调**：`GridHandlerBridge` 构造期不得回调 `Access`，持有者构造完成后调用 `refreshUsable()`。
- **每 tick 只读校验**：容器由内核自持体检；玩家背包组只在检测到违规时做一次合法位移。

### 格式背包行为

- 作用域：玩家背包、仓库（每行 9 格）、安全箱（最大 3x3）、已注册容器。
- 物品按占用尺寸整理；未配置尺寸一律 1x1；跨格物品缩放渲染 + 墙底。
- 点击跨格物品任意格与点击主格同一路径：左键、右键、Shift、数字键、Q、拖拽全部重定向到主格。
- 放置校验：足迹必须完整落位，越界/重叠拒绝，冲突自动重排，无处可放回指针。
- 同类叠加：点击非左上角格可合并堆叠同类；整件拿起走主格。
- 旋转：R 键旋转 90°，服务端权威校验。
- 锁定格：仓库未解锁槽位 / 安全箱未解锁格不可落位、不可被跨越。
- 快捷栏分级：默认 `0-8:ANY`（快捷栏 1-9 号格无视尺寸，任意大小都能放）；
  **口袋**（主背包前 5 格）固定只收 1x1 的普通物品——大件与胸挂/背包不进任何口袋。
- 物品尺寸：`/dn grid size <宽> <高>`。
- 物品类背景色：`/dn grid setclass`。
- 容器注册：`/dn grid containers` 查看；`/dn grid register|unregister <类名>` 增删；`legacy_any_container = true` 可恢复旧行为。
- 外部写入软闸：管道/漏斗等外部插入在 `insertItem` / `isItemValid` 里拒绝写进足迹内。

### 排障速查

- `[DN] 网格格式迁移完成：条目 N 件（原位保留 x，移位 y，退化 1x1 z）`：首次加载旧档。
- `[DN] 网格引擎异常（已隔离…）` + 堆栈：网格内异常，请上报。
- `[DN] 出售模式：目录商品 N 件（带卖出价 M 件），本界面可回收槽位 K 个`：出售识别诊断。
- `[DN] 网络通道：协议 dn3，已注册 N 个包`：排障用，不做比对。

## 仓库滚动渲染

- 按行动态向下渲染，视口 12 行，滚轮滚动；总容量 = `warehouse_rows` x 9。
- 未解锁行不渲染；滚动范围限制在已解锁行内；修改后在线玩家容量自动扩容。
- 右侧升级面板显示下一级费用，持有不足标红；升级后实时刷新。

## 安全箱

- 独立小仓储，三处入口：仓库内嵌面板、背包界面右侧覆盖层、特勤处升级。
- 按行 x 列形状动态渲染；默认尺寸 `/dn safe size` 修改。
- 升级树存于 `config/deltanexus/upgrade_tree.json` 的 `safe_box_upgrades`。
- NBT 限制存于 `config/deltanexus/safe_box_restrictions.json`。
- 放入校验：光标物品必须能被目标格接受；解锁空间放不下时提示「安全箱当前解锁空间放不下该物品」且**不清空光标**。
- 取出物品的落点「容器优先」：先找仓库/安全箱等已打开容器的空位，其次玩家背包，最后才丢到地上。
- 格子渲染补画原版数量/耐久装饰；未完整可见的格不参与命中判定（避免与快捷栏滚动重叠时拿错物品）。

## 制造与货币

- 计时模式：离线模式（默认，时间戳驱动）/ 在线模式。
- 制造流程：开始制造校验并扣除输入材料；完成自动切「领取」；`max_parallel` 限制同时制造数量。
- 货币：`scoreboard` / `vault` / `playerpoints` 三选一，默认计分板 `dn_money`；未安装对应插件时货币系统不可用。

## 交易行

- 形态：系统商店。商品目录默认为空，管理员逐件上架；玩家打开 `/dn open trade` 或自设按键。
- 商品规格：物品注册 ID + NBT 模板 + 匹配模式 `id` / `full_nbt` / `partial_nbt`。
- 键规则：`exact` / `contains` / `specified`；旧 `ignore` 已弃用（仍兼容：声明过 `ignore` 的键不参与匹配，且此时不会再把 NBT 模板的顶层键自动迁成 `exact` 规则）。
- 耐久度要求：默认关闭，可比较剩余耐久 `= / < / > / <= / >=`。
- 价格策略：`fixed` / `formula` / `code`；统一 Rhino 受限沙箱，结果向下取整且 ≥1；0/负/异常禁止交易并告警。
- `ctx` 变量：`good`、`limits`、`qty`、`direction`、`time`、`feed(name)`、`clamp` 与标准 `Math`。
- 库存：运行时库存独立存 `trade-stock.json`；`min/max` 上下限对公式开放（`-1` = 不限：上限默认 `-1`、下限默认 `0`）；`block_below_min` 默认开。上限 `≥ 1` 时为真实回收上限，库存达到即停止回收，**上限不允许为 `0`**（`/dn trade limits <id> <min> <max> [block]`，两参数均接受 `-1`）。
- 补货：`/dn trade refill all|category|empty|timer|status`（指令）与 Web 交易行页「补货」区同源（Web 端「分类补货」从分类下拉框选择目标，补货完成后页面自动刷新库存）。手动补货（`all`/`category`）可带每件数量，省略时用设置里的默认补货量；空货补货达到间隔后给库存为 `0` 的在售商品补货，定时补货每间隔给全部在售商品补货。所有补货都受各商品上限夹取（`-1` = 不限，已达上限跳过）、只作用于「上架且在售」商品，且批量补货只落盘一次；首次自动触发在「开服后一个完整间隔」之后。
- 买入结算：服务端权威，校验上架/可买/库存/上下限 → 求价×倍率 → 货币 → 格式背包空间预演 → 落库扣库存。
- 补全缺失材料：特勤处升级面板中，仓库 / 安全箱下一级材料不足时可点「补全缺失材料」；服务端按缺失量，从**已上架且在售**的商品中择优（匹配优先级 `full_nbt > partial_nbt > id`，再按市场价 → 卖出价 → 买入价取首个有效价）买入并放入仓库，未补齐的材料单独列出（`msg.dn.special.complete.done|failed|none`）。
- 价格 lore（虚 lore）：不改动物品 NBT。服务端在玩家登录、`/dn reload` 时把「价格开关 + 全局 lore 规则」快照下发给客户端，客户端在任意 tooltip（原版背包/箱子/JEI/其他 mod 界面）绘制前实时追加「`<关键字>: <价格>`」一行（关键字来自 `price_lore_keyword`，默认「价格」；颜色 `§6<关键字>§r: §e<价格>`）。价格取客户端交易目录中按匹配优先级（`full_nbt > partial_nbt > id`）命中的商品，再按市场价 → 卖出价 → 买入价取首个有效价。开关为原生 gamerule **`dnPriceLore`（默认 `true`，`/gamerule dnPriceLore false` 关闭）**，随快照下发。因是客户端渲染，仅安装本 mod 的客户端可见。
- 全局 lore（虚 lore）：`config/deltanexus/global_lore.json` 中命中规则（物品 ID + `id`/`full_nbt`/`partial_nbt` + NBT 规格）的物品，由客户端在 tooltip 绘制时实时追加规则里的 `lore` 行（支持 `§` 颜色），同样不改动物品 NBT。管理入口：指令 `/dn lore`（list/add/remove/enable/disable/item/mode/nbt/lore/clearlore）或 Web 编辑器「全局 lore」页；规则变更与 `/dn reload` 时服务端即时重新下发，在线玩家无需重登。
- 模组内 tooltip 增强（W11；**B12-A 去掉弹甲分级与分级子弹两项**）：物品栏/箱子/JEI/其它 mod 界面的附加信息（价格 lore、全局 lore）统一由模组客户端 `ItemTooltipEvent` handler 渲染，不写物品 NBT；新增 tooltip 内容一律走该路径。
- 卖出：在仓库界面完成。可回收来源为仓库 + 玩家背包/快捷栏 + 安全箱 + **已装备的胸挂/背包内部网格**；左键整堆，右键整堆⇄1 个；确认后提交，成交后按来源同步对应网格。
- 出售模式由服务端持有，冻结一切物品移动；屏幕关闭、菜单销毁、断线解除。
- 性能：可回收判定只针对当前菜单槽位；商品按 ID 分桶 + 优先级排序；缓存按目录修订号 + 同步修订号。
- Feed SPI：`MarketFeed` + `TradeFeedRegistry`；外部源可注册 `feed('moligod')`。
- 默认文件：`trade.json` 与 `trade-stock.json` 首启生成，全部热加载。
- 第三方：内置 Rhino 1.7.15 已编译类。

## 数据安全

- 每位有进度玩家保留数据快照：内存 + `config/deltanexus/backup/<uuid>.dat`。
- 触发点：濒死检测、`LivingDeathEvent`、登出。
- 空标签或“无进度”数据不写入备份，避免空覆盖。
- 恢复点：`PlayerEvent.Clone`、重生事件、登录兜底；恢复后保留备份。
- `/dn data <玩家> reset` 与 Web 重置会显式清除备份。

## 战局刷兵（W13 起为搜打撤子系统）

刷兵不再是独立系统：数据层（世界存档 `spawner/<世界文件夹>/spawners.json` + `pointgroups.json`）保留，调度权归战局——`RaidDefinition.SpawnerSettings` 读 `spawner_*` 字段，`RaidSpawnerDriver` 每 tick 判：

- `spawner_enabled`：本战局是否启用刷兵（默认 false）；
- `spawner_world`：刷在哪个维度（空 = 战局自己的维度）；
- `spawner_start_seconds`：战局开始后第几秒首刷（0 = 开局即刷）；
- `spawner_interval_seconds`：间隔秒数（0 = 只刷一次）；
- `spawner_groups`：点位组名列表（对应 `pointgroups.json`，展开成点位）；
- `spawner_max_alive`：该战局刷兵存活上限（0 = 不限）。

刷兵全局保护在 `global.json`（实例数/TPS/内存上限，`enabled` 仅作限流总开关），刷兵日志在 `logging.json`（日志写 `logs/deltanexus/spawn/<日期>.log`，含执行细节：实体解析/数量/安全寻位/生成/行为）。`SpawnerService` 执行时**没有 `/dn spawner` 指令**（W13 起删除），数据从 Web 战局页或直接改 JSON，`/dn reload` 会重新加载。

## Web 网页编辑器

- `/dn web` 查看状态与访问地址；`/dn web on|off` **只启停本次运行**——W19 起 Web 编辑器**永不自动启动**，重启后一定是关闭状态（旧的 `enabled:` 配置键已废弃、读到只提示不生效）。
- 只监听 `127.0.0.1:21003`；需要时用 `/dn web on` 临时启用。`token_auth` 默认开启，token 只存内存、重启失效。
- 监听地址 / 端口 / 鉴权仅能手动编辑 `config/deltanexus/web-editor.yml`。
- 特性：记住上次页签；`Ctrl+K` 全局搜索（配方 / 工作台 / 商品 / 玩家）；配方/交易列表分页 + 密度列与筛选；配方批量改耗时/等级与一键复制；顶部下载配置全量 JSON 备份。
- **刷兵（并入战局页，W13）**：战局·摸金/爆破编辑页有 `spawner_enabled/world/start_seconds/interval_seconds/groups/max_alive` 卡片；`groups` 多选来自只读接口 `GET /api/match/point_groups`（返回 `point_names` + `groups`）。独立刷兵页、`/api/spawner/registry`、`/api/spawner/action` 已移除。
- **页面拆分与引导（W15 / W19）**：战局/爆破为独立导航页（不再用页内下拉切换）；每页顶部一行提示，右上「使用帮助」抽屉给出字段说明与常见坑；战利品页改为「表属性（容器标题 / 搜空后冷却 / 全服共享）+ 条目摘要行点击展开」，**W19 起「高级 · 条件与旧版字段」折叠区与全部旧字段展示已删除**。
- **从在线玩家取坐标**：点位表格里每个点位都有「取该玩家坐标」，或用「以该玩家为点位」直接以选中玩家的当前位置新建点位（重名自动加序号）；维度与页面顶部「执行维度」不一致时会提示。位置数据来自 `GET /api/players/positions`（也随概览与 SSE 一起下发）。

## 构建与许可

```bat
gradlew build
```

产物：`build/libs/deltanexus-0.6.3.jar`

- 本项目以 **MIT License** 发布，可自由使用、修改、再分发与商用，保留版权声明即可，无担保。
- 第三方组件：
  - **Rhino 1.7.15**（MPL 2.0 / GPL 双许可），交易行价格引擎 JS 沙箱，以已编译类内置进模组 jar，未修改源码。
  - ~~**ModularUI 3.3.1**（LGPL-3.0）~~：**B12-B 起已整块移除，不再是依赖**（用户 m14724 第 3 条）。原来它是 `mandatory=true` 的必需前置、只被 `client/modularui` 下的游戏内配置页使用；现在那 8 个文件 3,509 行全删，换成自绘的 `client/gui/DnTokens` + `DnConfigChrome` + 五个 `Dn*` 配置界面，`mods.toml` 里也没有该依赖块了。**客户端 `mods/` 里留着的 `modularui-mc1.20.1-3.3.1.jar` 可以删掉**，删了照样能开所有配置页。移除理由：上游只发 1.12.2 / 1.20.1 / 1.7.10 三个版本、无 1.21.x 与 NeoForge，会卡住大版本升级。
  - ~~**InfiniVerse**~~：**B13-B 起已移除**（用户 m18615「InfiniVerse移除依赖」）。原来用它做「一局一个动态维度」，现在改用**原版数据包维度**（jar 内 `data/deltanexus/dimension/matches.json` + `dimension_type/match_void.json`），`mods.toml` 里没有该依赖块了。代价：装了模组的每个存档都会多一个空维度 `deltanexus:matches`（原版数据包维度的固有行为，没有按需创建的原生途径）。
  - Minecraft Forge / MCP 数据等 MDK 模板文件沿用原始授权，不在 MIT 覆盖范围内。

## 版本历史（新上旧下）

## 0.6.3（2026-12-12）用 DFS 干员人机填充战局空队

- **对局开关**（用户 m21880「给对局添加管理员开关，是否填充人机，当安装了dfs后才有」）：战局 JSON 加 `bot_fill_enabled`（默认 `false`）与 `bot_pool`（预设 id 数组，默认空）。开启后**只填空队**——某一队里只要有一个真人，整队不填；空着的队被填满到 `team.max_size`。
- **人机之间互相敌对**（用户拍板「有真人的队不填人机，空的队填满人机，不同队之间敌对」）：靠 DFS 的 `hostileTo` 相等性做阵营标记，同队同标记互不打、异队异标记互相开火，异局异标记跨局隔离。**人机不占玩家位**——`/dn raid join` 的人数上限看不见它们，真人随时能进（用户拍板「不让补」）。
- **管理员配人机预设**（同一条需求「管理员可以配置人机预设」）：新指令 `/dn botpreset`（OP 2）九个子命令，新配置文件 `config/deltanexus/match/bot_presets.json`。一个预设 = 干员 id + 数量 + 权重 + 难度倍率（可选单属性覆盖）。
- **每局配预设池**（同一条需求「每个对局还可以配置填充的人机预设池」）：`bot_pool: ["heavy", "scout"]`，开局按权重从池子里抽。**池子只在开局那一刻读一次**（学 TACZ 的「开局冻结」），中途改预设不影响正在打的局。
- **难度用 `AttributeModifier` 倍率，不改 DFS 的全局配置**：DFS 的人机难度是 12 个全局键、每 tick 被 `OperativeSettings.apply` 写回实体；改全局会让两局互相污染。本版给每个人机挂 `MULTIPLY_TOTAL` 修饰符，`setBaseValue` 清不掉它。
- **没装 DFS 就不填**：`bot_fill_enabled` 打开但没装 DFS 时，开局只记一条 info 日志、一个人机都不造，不影响战局。**但预设随时可配**——先配好，装 DFS 之后直接生效。
- **验证**：`mc_gradle compileJava` → `BUILD SUCCESSFUL` / `All 468 required tests passed :)`（455 → 468 = `BotPresetTests` 13 例）/ `UI TOKEN CHECK: PASS`（44 文件）/ 语言键 1409 → **1442** / jar **3,955,279 B / 1514 条目**。
- **未做**：人机**一帧未目视**（会不会动、会不会打人都没真机验证）；难度倍率能否活过 DFS 每 tick 的 `setBaseValue` 是理论推导；`/dn botpreset` 九个子命令与 Web 的「人机预设」页也未真机点过。

## 0.6.2（2026-12-12）两个 DFS 开关：禁用特勤处界面 / 无条件换角色

- **特勤处开关**（用户 m20931「添加功能：特勤处开关，开启后直接禁用dfs特勤处界面，包括换角色」）：`/dn dfs link special true` 之后，DFS 里点特勤处相关入口**没有任何反应**（不闪、不报错、不进界面）。开关名带 `disabled`，`true` 就是**禁用**——不做布尔反演，免得「本想开结果关了」。
- **一处堵八条路**：DFS 打开特勤处的入口全部收敛到 `DFGUI_MAIN.openToOperator()`，全仓 9 处（1 个定义 + 8 个调用方：角色选择回包 / 五个角色输入处理器 / 特种作战输入处理器 / 亡灵输入处理器）。在它的入口拦一次就覆盖全部，不用逐个追调用方；另一条独立入口 `GtiSpecialOperationsScreen.open()` 也一并拦。
- **无条件换角色开关**（同一条需求「添加开关：无条件换角色，开启后dfs换角色不再需要浮木物品」）：`/dn dfs link reselect true` 之后换角色**不消耗浮木**。判定拦在 `CharacterSelectionManager.hasCharacterReselection(Player)`，**客户端能点、服务端也不扣**——不是「界面亮着但东西照扣」的半残状态。
- **不往存档写标记**：如果靠写 `CHARACTER_RESELECTION_TAG = true` 实现，开关关掉后标记还留在存档里 = 永久免费换角色，而且没法清。现在是运行时覆盖判定，开关一关下一帧就恢复。
- **两个开关默认都关**：装模组不等于要砸掉 DFS 的特勤处界面、也不等于要取消浮木约束。不装 DFS 时三个 mixin 全部静默不生效，客户端不会崩。
- **验证**：`FILES=475 EXIT=0` / `All 455 required tests passed :)`（用例数与上一版相同，只扩了 `DfsLinkTests` 的断言）/ `UI TOKEN CHECK: PASS`（44 文件）/ 语言键 1388 → **1392** / jar **3,913,738 B / 1505 条目**。
- **未做**：两个开关**一帧未目视**——关着的时候与上一版完全一致，开着的时候要真机点一次（特勤处入口无反应 / 换角色不扣浮木）才算验收。`/dn dfs link special|reselect` 也未真机执行过。
- **同一条需求里的第三条（按 TCS 的 UI 风格重做仓库/工作台/换角色界面）经用户 m21386「那就不要了」当场作废**，本版未做；其中提到的「爆破模式」也已随 0.6.1 整块删除。

## 0.6.1（2026-12-08）转正式版 + 删爆破 + 空维度多实例

- **不再叫 Beta 了**（用户 m18615「从这个版本其，模组不再使用beta状态，成为正式版」）：版本号 `0.6.0Beta` → **`0.6.1`**。★ 刻意**不是 `1.0.0`**——用户只要求去掉 `Beta` 后缀，重置主次版本会同时改变「第几版」和「正式与否」两个维度。
- **爆破整块删除**（用户 m18615「爆破也删了」）：`match/bomb/` 14 文件 + `client/bomb/` 2 文件 + `BombHudOverlay` + 3 个网络包 + 9 件道具（C4 / 拆弹钳 / 安放点棒等）+ 3 个测试类 38 例 + 配置页 `bomb` + Web `sec-cfgbomb` 整页 + 67 条语言键。**玩家可感知**：`B` 键与 `/dn bomb` 全部消失；世界规则 15 → 14 项、三组变两组；配置页 16 → 15 页；终端少一格；创造栏少九件道具；三类点位标记（下包点 / 拆包点 / 购买区）消失。**现在只有搜打撤一种战局。**
- **移除 InfiniVerse 依赖**（用户 m18615「InfiniVerse移除依赖」）：改用原版数据包维度，少装一个前置 mod。代价是每个存档会多一个空维度 `deltanexus:matches`。
- **空维度多实例**（用户 m18615「管理员还需要配置战局的范围，开启多实例后，尝试把战局放到一个全空维度当中去拜访，战局与战局之间至少将1024个距离」）：管理员用 `/dn raid bounds <战局id> pos1` / `pos2` 站在两个对角各按一次，圈出「那块已经建好的地」；开启多实例后每局把这块地**整块复制**到空维度的一格，**格子边界之间至少隔 1024 格**。一块 128×128×64 的地是 100 万格，按每 tick 4096 格分帧搬，准备阶段在大厅能看到倒计时。**没圈范围的战局仍然留在源世界里跑。**
- **★ 顺带修掉一个会让老战局集体开不了局的 bug**：`world.multi_instance` 默认 `true`，而开局时选世界只看了这个全局开关、没看这一局有没有配范围 → 所有战局都被送进空维度准备、又因为没有范围而失败，**升级上来的每一个老战局都会打不开**，报错还是「准备失败」。改成「按这一局的配置选世界」后恢复正常。
- **验证**：`FILES=472 EXIT=0` / `All 455 required tests passed :)`（492 → 455 = 减爆破 38 例 + 加范围选择 1 例）/ `UI TOKEN CHECK: PASS`（44 文件）/ 语言键 1474 → **1388** / jar **3,909,431 B / 1502 条目** / 注册项 89 → **84** / 协议仍 `dn6`。

## 0.6.0Beta（2026-12-07）配置场景：配的时候能看见世界

- **为什么做**（用户 m17407「去学习别人是怎么做配置系统的，改进配置系统，让配置系统更方便，填表单之比写指令好一点点」）：`extract/points.json` 里一个撤离点是 `min_x..max_z` 六个数，你得在脑子里把它还原成一个盒子，再判断「会不会圈进出生点」「和隔壁重不重叠」——**表单永远回答不了「那块地在哪」**。
- **现在打开 `/dn config edit extract`（或 `raid` 页；`bomb` 页在 B13-A 随爆破删除）会直接把配置画到世界上**：撤离点画成半透明线框盒（含底面 + 四壁 + 顶面），圆柱形画顶面圆（否则分不清高度往上还是往下），球形画经纬线，出生点 / 刷兵点 / 炸弹安放点 / 购买区画成十字标记。没设坐标的用灰线画在原点（`FLAG_UNSET`），配置坏了画红（`FLAG_BROKEN`），选中的不透明。
- **点表单里的一行，世界里对应的那个框会高亮**：行的路径前缀匹配到某个对象就选中它（叶子级 `extract_points[0].radius` 会回退匹配到元素级 `extract_points[0]`），选中的行在表单里也铺暗金底 + 左侧金条。
- **离开编辑器自动清屏**：关界面发空场景 id，服务端 `forget` 掉，世界回到干净状态。权限跟点位标记共用一套（OP 2）。
- **刻意没做成方块**（用户 m17561「不只是方块，有时候物品+HUD显示更适合」）：世界空间对象用线框画（跟着数据走、不用改存档），表单保留（改数值还是表单最快），两者靠路径互相点亮。
- **验证**：`FILES=499 EXIT=0` / `All 492 required tests passed :)` / `UI TOKEN CHECK: PASS` / `LANG CHECK: PASS`（1457 → 1474）/ jar 4,076,933 B / 1548 条目 / 注册项 87 → 89 / 协议仍 `dn6`。

## 0.6.0Beta（2026-12-06）文字重影修复 + 界面颜色全部收进设计令牌

- **修掉文字重影**（用户 m17177「有时候有一些字看起来像2层字叠起来」）：根因不是字体也不是缩放，是 `DnUiTheme.drawStringWithShadow` 把**同一段字画了两遍**——先画一遍不透明近黑、再错开 1px 画一遍正文。拉丁字母笔画细还看得出来是阴影，中文笔画密，同一笔被撑粗一倍就成了「两层字」。改成原版 `Font` 自带的投影（按 25% 亮度重绘、只画字形最右列与最下行），**修一个方法，全仓 70 处调用点全部自动受益**。
- **剩余 15 个界面的颜色字面量全部清零**（共 88 处，全部换 `DnTokens`）：仓库页 25 处、工作台 35 处、撤离点列表 7 处、交易行 6 处、引导教程 6 处、制造台 5 处、工具选择 5 处、选文件界面 4 处，以及动作栏提示、撤离点标记、电脑解密、保险箱、特种作战、点位标记、HUD 编辑器、网格渲染各 1~3 处。
- **四处语义冲突统一**：深绿选中底（撤离点「已标记」+ 队伍选中）→ 暗金底 + 左侧金条；交易行的纯蓝选中分类 → 暗金；动作栏提示的青蓝描边 → `INFO`；引导教程的旧金圆点 → `ACCENT`（与强调色完全同色）。
- **守卫脚本收紧成零容忍**：`build/check-ui-tokens.py` 从「基线 83、只减不增」改成「扫全部 45 个界面文件、只豁免 `DnTokens.java`、零处字面量」，并新增了「6 位 RGB」判据——上一轮只拦 8 位 ARGB，`0xFFAA00` 这种没写 alpha 的橙一路漏过去，**没写 alpha 不等于不是颜色**。
- **验证**：`FILES=493 EXIT=0` / `All 483 required tests passed :)` / `UI TOKEN CHECK: PASS`（0 处字面量）/ jar 4,045,567 B / 1534 条目 / 语言键仍 1457-1457。

## 0.6.0Beta（2026-12-06）四个高频界面按设计令牌重画

- **终端 / 队伍 / 大厅 / 战备四个界面换皮**（用户 m16874「B12-C」）：以前这四个界面各写一套——同一屏里能同时出现 `DnUiTheme.drawPanel` 的面板、`DnPanelTheme.drawButton` 的按钮、自绘 `gg.fill` 的行，标题带高度有 20/22/24/26 四种值。现在全部走 `DnConfigChrome`（B12-B 建的共用绘制层，这一轮又补了标题带 `headerBar` / `titleInBar`、列表行 `listRow`、分组标题 `sectionHeader`）与 `DnTokens` 设计令牌。
- **可感知的变化**：① **按 P 的终端**标题带变成「暗底 + 左侧金条」，分组标题各带一根金色短竖条，按钮统一成「暗底 + 1px 冷灰描边、悬停变金边」；② **终端的「弹匣」入口删了**——它从 B12-A 起就是个点了没反应的死按钮（配置页已删、入口漏删）；③ **按 G 的队伍**选中行从深绿底改成「暗金底 + 左侧金条」（以前全模组只有这一处绿，反而不醒目），解散/离开/拒绝改成危险红按钮；④ **按 M 的大厅**选中行不再描整圈金框，自己那一行名字是亮金，错误行从警示黄改成危险红；⑤ **行前战备**的面板底不再透出樱花树/草地，右侧交易面板的分类按钮与商品行第一次有了悬停反馈。
- **新增守卫脚本 `build/check-ui-tokens.py`**：12 个已迁移界面文件禁止手写颜色字面量（先剥注释再判），全目录字面量总数 83 为基线、只减不增。它第一次跑就抓到三处真违规（`DnUiTheme.drawPanel` 的两个负数色值 + 一个半透明白、`DnLootConfigScreen` 的弹窗压暗）。
- **验证**：`FILES=493 EXIT=0`（纯重画、无类增删）/ `All 483 required tests passed :)` / `UI TOKEN CHECK: PASS` / jar 4,044,947 B / 1534 条目 / 语言键仍 1457-1457（本批未增删文案）。

## 0.6.0Beta（2026-12-06）重构 UI 设计 + 移除 ModularUI

- **配置界面全部换皮**（用户 m14724 第 2 条）：新建 `client/gui/DnTokens` 设计令牌作为唯一真源——暗底（`BG_BASE = 0xF00C0E14`）+ 单金强调（`ACCENT = 0xFFE2A94F`）+ 1px 冷灰描边（`BORDER = 0xFF2E3440`）+ 三级背景层次；`DnUiTheme` / `DnPanelTheme` 的常量全部改成 `DnTokens` 别名，**以前同一个模组里冷蓝金与青蓝两套色系并存**（`DnPanelTheme.ACCENT` 是 `0xFF66CCFF`），现在统一到金色。世界遮罩不透明度从 `0x50` 提到 `0xC8`，修掉「全屏自绘面板透出草地樱花树」。
- **移除 ModularUI**（用户 m14724 第 3 条）：删掉 `client/modularui/` 8 文件 3,509 行、`mods.toml` 的 `mandatory=true` 依赖块、`build.gradle` / `gradle.properties` / 类型检查脚本里的 jar 引用。**客户端不再需要安装任何界面前置库**——`mods/` 里的 `modularui-mc1.20.1-3.3.1.jar` 可以删掉。理由：该库只发过 1.12.2 / 1.20.1 / 1.7.10 三个 MC 版本，没有 1.21.x 也没有 NeoForge 构建，一升大版本 16 个配置页会全部卡住；而 schema 层（`config/schema/` 9 文件 3,660 行）本来就零库依赖。
- **五个原生配置界面**：`DnConfigScreen`（1,074 行 schema 驱动通用渲染器，替 `GenericConfigScreen`）、`DnWorldRuleScreen`（15 开关三组）、`DnLootConfigScreen`（两页签 + 整棵条目树 + 自绘模态浮层）、`DnDoorConfigScreen`（两页签 + 瞄准门登记）、`DnDfsWorkbenchScreen`（四字段 + 恢复原版）；共用绘制层抽成 `DnConfigChrome`。
- **可感知的手感变化**：世界规则页每行右侧多了「开 / 关」状态字、点一下立即生效；通用编辑器的输入框改成原版 `EditBox`（有真正的光标、支持全选与粘贴）；滚动区用 `enableScissor` 裁剪不再溢出面板；空集合会明确区分「真的空」与「正在读」（撤离点为空时直接提示「一个点都不追踪、站哪儿都撤不出去」）。
- **验证**：`FILES=493 EXIT=0` / `All 483 required tests passed :)`（475 → 483 = `DnTokenTests` 8 例）/ jar 4,044,147 B / 1534 条目 / 语言键 1457-1457 / 网络包注册项仍 87。

## 0.6.0Beta（2026-12-06）砍掉子弹分级与弹甲系统

- **整块删除**（用户 m14724）：「砍掉 子弹分级与弹甲 系统，我们不需要了，别人实现的更好」。删掉 9,594 行 / 37 个类 / 5 个包——`bullet/`（分级弹药、弹匣、压弹队列、TACZ 反射桥）、`ballistic/`（护甲分级、部位系数、穿透叠乘）、`compat/tacz/`、`client/bullet/`、`BulletLevelHudOverlay`、`BulletLevelWheelScreen`、`server/BulletCommand`、5 个子弹网络包、`BulletTests`（26 例）与 `BallisticTests`（9 例）。
- **玩家可感知**：弹药与护甲不再有等级；没有等级轮盘、没有 R 键换弹与压弹计时、HUD 不再有子弹等级小框、tooltip 不再显示「弹药分级 / 护甲分级」；`/dn bullet …` 整条指令删除；世界功能开关 **17 → 15 位**；游戏内配置编辑器 **18 → 16 页**（弹甲 / 弹夹两页消失）；Web 编辑器左侧不再有「弹夹 · 护甲」页。
- **伤害交回 TACZ**：分级结算（每级穿透 / 护甲伤害 / 肉伤 + 6×6 矩阵）不再由本模组接管。**未装 TACZ 时弹甲没有任何效果，护甲退回原版数值**（用户拍板时已确认接受）。
- **依赖变化**：`mods.toml` 的 TACZ 可选依赖块、`build.gradle` 的 `compileOnly files(tacz_jar_path)`、`gradle.properties` 的 `tacz_jar_path` 全部删除；现在本模组对 TACZ **零依赖**（编译期与运行期都不需要）。
- **验证**：`FILES=493 EXIT=0` / `All 475 required tests passed :)`（510 → 475，只减不增）/ jar 4,038,840 B / 1539 条目 / 语言键 1455-1455 / 网络包注册项 92 → 87。

## 0.6.0Beta（2026-11-29）P 键终端面板需要 OP 等级 2

- **P 键（以及裸 `/dn`）打开终端面板现在需要 OP 等级 2**：权限不够时面板不打开，聊天框提示「三角联结终端需要 OP 等级 2 才能打开」。
- **为什么不是客户端判断**：客户端的权限等级只在「单人开房间」时由集成服务器灌入，联机服务器下恒为 0；放在客户端判会让单人测试一切正常、上服全员打不开。所以判定在服务端，与所有管理指令同一口径。
- 终端里其余入口的权限没变：配置页仍要 OP 2；大厅 / 仓库 / 交易行 / HUD 编辑器 / 按键设置等玩家入口照旧不需要 OP。


## 0.6.0Beta（B11-5e）接管可进入地区 + 保存后回 DFS 开始游戏页

- **DFS 开始游戏页的「无目标」按钮现在打开我们的战局大厅**（不再是 DFS 的家园界面、也不再是黑屏）。前提：`raid_enabled` 与 `home_takeover` 都是 `true`；战局总开关关着时不接管。开关：`/dn dfs link home <true|false>`，或改 `config/deltanexus/dfs/dfs_link.json` 的 `home_takeover`（默认 `true`）。
- **战备界面点「保存当前起装」后自动回到 DFS 的开始游戏页**（第一个页签），状态行会先显示「保存中…」，服务端确认落盘后才跳转。
- **战备界面不再透明**：原来能透过面板看到世界，现在是一块不透明的深色底板；底部三按钮横跨整块面板、左右各留边距，不再跑到面板外面。
- **装备区整体下移 8px**，「行前战备」标题与「头盔」那排标签不再贴在一起；面板底部不再留大片空白。

已知限制：接管入口与战备界面的视觉改动都只在代码层验证过（`All 508 required tests passed :)`），**没有一帧真实画面被确认**；`home_disabled` → `home_takeover` 是直接改名不迁移，**升级后默认就会接管**。

## 0.6.0Beta（B11-5d）修复：进 DFS 开始游戏页会崩客户端

- **根因**：上一个版本（B11-5b）给「可进入地区」界面（`HomeScreen`）加了一个「拦点击」的 Mixin，把注入点写成了 `m_6050_`。但 `m_6050_` 在原版里是**滚轮**（`mouseScrolled(DDD)Z`），点击是 `m_6375_`（`mouseClicked(DDI)Z`）。参数类型不对 → Mixin 在应用阶段直接抛异常 → 客户端崩溃。
- **修法**：`HomeScreen` 根本没有覆写「点击」方法（点击由父类 `Screen` 分发给界面上的控件），所以「在它上面拦点击」这件事本身做不到。改成在 `init` 结束后**清空界面的控件列表**（`renderables` + `children`），配合已有的纯色底渲染，「禁用可进入地区」就真的点不动任何东西了。
- **现在可以正常进 DFS 开始游戏页了**。如果之前一直崩，换上新 jar 即可。

**已知限制**：这是纯客户端修复，没有自动化测试能覆盖（Mixin 的应用阶段只在真客户端发生），只能靠「能起来、不崩」来验证。


## 0.6.0Beta（B11-5c）战备界面：四个装备槽 + 玩家模型 + 交易行按槽位过滤

行前战备界面照三角洲的装备页重做了：中间站着你的角色模型，四周是头盔 / 护甲 / 胸挂 / 背包四个槽。

- **四个装备槽**：头盔和护甲就是原版那两件（戴上后护甲值、附魔、耐久照常），胸挂和背包是本模组那两个能装东西的容器。四个槽都能直接拖放、Shift 快速移动，空槽上画着原版的空头盔/空胸甲剪影。
- **点槽位筛商品**：点一下头盔槽，右边交易行只列头盔；点胸挂槽只列能当胸挂的物品。再点一次取消。筛选行会写「只看：头盔」。
- **买完直接穿**：筛着头盔时买头盔，买完直接戴上（头盔位空着才穿；不空就留在仓库，不会把你身上那件挤到光标上）。
- **界面错位修好了**：底部三枚按钮回到面板内，购买确认弹窗居中在面板里，标题不再叠字。

已知限制：`config/deltanexus/grid/gear.json` 出厂是空的，没有任何物品被登记成胸挂/背包——所以「点胸挂槽」此刻必然筛出空表，要先在这个文件里登记装备。

## 0.6.0Beta（B11-5b）战备闪退修复 / 撤离点图标 / 配置补全 / 行前战备真能点了 / 禁用可进入地区

- **战备界面不再闪退**：身上没穿胸挂和背包时也能打开（以前会被服务端在同一 tick 关掉）。
- **撤离点标记图标**换成绿色奔跑小人（`常规撤离点.png`）。
- **配置编辑器**：加第二个撤离点表项不再报「未知配置项 extract_points[1]」；`dimension` / `extract_points` / `team_extract_points` / `spawner_world` 等值域已知的字段改成**下拉框**，不用再手打。
- **★ 行前战备按钮真的能开了**：上一轮的注入判据写错了（`shift = AFTER` 处读返回值恒为 `null`），现在自己复算命中区。开关在 DFS 设置界面「三角联结」页签里，关掉后按钮不再由本模组接管。
- **新增管理员开关「禁用可进入地区（图1）」**：`/dn dfs link home <true|false>`，或在 DFS 设置界面「三角联结」页签里切。打开后「可进入地区」进不去；若「搜打撤战局」也关着，那个界面只剩纯色背景。

已知限制：三处 DFS 注入点都挂 `require = 0`，版本对不上时静默不生效；下拉框在候选为空时回落成输入框；界面目视手测未做。

## 0.6.0Beta（B11 第 5 条）DFS 联动：「三角联结」页签 + 行前战备按钮

- **DFS 设置界面里多了一个「三角联结」页签**，里面一个「搜打撤战局」开关，默认开。走的是 DFS 官方配置扩展接口，没改 DFS 代码。
- **关掉它之后**：大厅里搜打撤条目全部不可加入（悬停显示「已关闭」），服务端也会拒绝加入请求；爆破照常可玩。
- **DFS 开始游戏页那个绿色「行前战备」按钮现在能点了**——之前 DFS 只是把它画出来、点击被吞掉。点了会打开行前战备界面（配装 / 交易行快捷购买 / 上次起装）。
- 指令：`/dn dfs link` 查看状态，`/dn dfs link raid true|false` 改开关。配置文件 `config/deltanexus/dfs/dfs_link.json`。
- 已知限制：「三角联结」页签与「行前战备」按钮的实际效果需要装 DFS 的客户端里目视确认（本项目没有无头 GUI 验证手段）；「背景不透明」这条按要求暂不处理。

## 0.6.0Beta（B11c）行前战备：配装 / 快捷购买 / 上次起装

- **入口**：大厅（默认键 `M`）底部第二个按钮「战备」，或任意界面按 `Esc` 回到大厅再点。打开的是一个独立全屏界面。
- **左边配装**：胸挂（4×3）、背包（6×4）两个网格 + 口袋 5 格 + 快捷栏 9 格 + 主背包 27 格，直接拖放即可，和平时开装备界面一模一样。
- **右边买装**：交易行的商品按分类列出，点一件会弹出确认窗（单价 / 数量 / 总价），确认后下单。买到的东西会**直接放进当前选中的格子**，放不下就留在仓库。
- **上次起装**：底部「保存当前起装」记下这一套；「上次起装」会去仓库里把这一套找出来搬回身上，**仓库里没有的会明确告诉你缺什么**，不会凭空变出物品。
- **已知限制**：这一屏的界面布局与槽位对齐**还没有人目视确认过**（开发环境无图形界面）。如果发现物品画在格子外面、或者点不到格子，请截图反馈。

## 0.6.0Beta（B11b）队长开始 / 队员准备 / 队伍人数门槛

- **队长点「开始」、队员点「准备」**：搜打撤大厅底部按钮变成 6 个（刷新 / 战备 / 加入或开始 / 准备 / 离开 / 关闭）。队里有人没准备时，队长的「开始」是灰的。
- **整队一起进局**：队长点开始会把整队一起带进对局，队伍整体占这张图的名额；**任何一个人进不去就全队都不进**。
- **队伍人数和地图门槛对不上就进不去**：大厅每行现在显示「人数 / 上限 · 每队门槛」（例如 `3/8  ·  4~8`），队伍太大或太小时那一列会直接写「队太大」/「队太小」。
- **队员不能自己发起**：队员的「加入」按钮是灰的，必须队长点开始。
- **已知限制**：「战备」按钮现在只提示「还没开放」，真正的配装界面在下一批。这一批同样**没在游戏里看过一眼**（无头环境）。

## 0.6.0Beta（B11a）队伍系统

- **按 G 打开队伍界面**。没队时可以建队、也可以申请加入别人的队（队长批准后才进）。
- **队长能踢人、能转让、能解散**；队长自己离队或断线时，队伍自动交给下一个人（队 id 不变），只剩他一人时才解散。
- **队伍人数上限在 `config/deltanexus/match/global.json` 的 `party.max_size`**（默认 8，可改 1–64）。每张战局图另有自己的「每队人数门槛」（`team.min_size` / `team.max_size`），大厅人数列会显示成 `3/8  ·  4~8`。
- **`auto_assign_on_join`**（默认 true）只决定新建队伍时的默认值——队长可以随时在队伍界面里关掉，关掉后进局不会被强制塞进同一个阵营。
- **已知限制**：队伍是会话级的，服务端重启后需要重新建队。

## 0.6.0Beta（B11）出生点真随机 + 撤离点范围与标记

- **出生点不再老是同一个**：以前打完一局再进同一张图，出生点会落在同一个位置——不是「随机不够随机」，而是**种子根本没换**（战局实例是可复用的，种子却取自实例创建时间）。现在每局重新取种，并做了哈希打散，四个出生点时连续两局落同一点的概率回到理想的 25% 左右（以前 1 毫秒间隔时是 100%）。
- **撤离点范围能看见了**：条件满足的点画**绿框**、条件没满足画**白框**。方形范围画线框，圆柱形范围在地面上画一个圆 + 四条竖线。绿/白看的是「这个点的条件（拉闸 / 要物品 / 要钱）现在满不满足」，跟你站在哪里无关。
- **标记一个撤离点**：按 **V** 打开撤离点列表，点一行就标记（再点一次取消）；右侧 HUD 面板里的行也能直接点。标记后屏幕上有个 **fsq 图标**，穿透方块显示，下面跟着实时距离。
- **HUD 编辑器**里新增「撤离点范围框」「撤离点标记图标」两个开关，默认都开。
- 已知：这两样只有代码与单测，**还没人真的在游戏里看过一眼**（无头环境），下次进游戏请先确认。

## 0.6.0Beta（B10g）配置编辑器读错文件的修复

- **现象**：局内配置编辑器打开战局，标题和文件名都对，但满屏「（未设置）」，只有撤离点有值；用网页端填就正常。
- **根因**：编辑器拼文件路径时少了一层子目录 —— `raid` / `bomb` 这类「一页多文件」的配置，真实目录是 `config/deltanexus/match/raids/` 与 `match/bomb/`，代码却读写 `match/` 根下。
- **后果**：编辑器读的是一个不存在的文件（显示空），一保存就在 `match/` 下造出一份只有几个键的错位文件，把真配置的视野彻底挡住。你机器上那份 47 字节的 `match/factory.json` 就是这么来的。
- **已修**：路径拼对、列目录与拼路径共用同一目录、「没指定文件就用第一个」的规则收进一处、缺文件时给出完整骨架而不是空对象。那份 47 字节残留已改名为 `factory.json.broken-b10g-bak` 留证。

## 0.6.0Beta（B10f）进编辑器之前先选文件

- **点「战局」不再直接进编辑器，先让你选要改哪个文件**——`raid` / `bomb` 是多文件页，以前服务端按字母序替你挑了第一个（永远是 `example.json`，示例文件天生内容最少：1 个出生点、没有撤离点、钩子全空），你看到满屏空值会以为编辑器坏了。现在会先弹一个文件列表。
- **编辑器标题栏的文件按钮也改成弹这个列表**（以前是「点一下循环到下一个文件」，选项一多就找不着）。
- 单文件页面的配置（物品、世界规则、撤离点等）行为不变，直接进编辑器。

## 0.6.0Beta（B10e2）配置编辑器加固

- **保存失败会告诉你原因了**：以前权限不足 / 配置校验失败时界面只会显示一张空表单，现在错误文字会出现在底部状态栏。
- **配置里不会再出现 `<id>` 这种占位符条目**：编辑器和服务端两头拦截；已经存在的坏条目会在下次保存时自动清掉。
- **空列表不再是一片空白**：空数组 / 空字典会有一行灰字说明「这一项还是空的」。战局页的「可撤离点」为空时会明确写「进局后无论站哪儿都撤不出去」。
- **枚举值被手改坏了也不会被悄悄改掉**：点枚举按钮会先提示「当前值 X 不在可选项里，点一下会改成 Y」。

## 0.6.0Beta（B10e）配置保存修复 + 开局倒计时

- **改配置能存住了**：之前所有「字典里的对象」一保存就整批被拒（撤离点、战利品表、世界规则分维度、物品价值、网格分类、物品尺寸）。这就是「把判定形状从 box 改成 cylinder，保存后又变回 box」的原因——文件根本没被写过。
- **撤离点改坏几何不会静默消失**：保存时自动补齐缺失字段与几何（box 与 cylinder 互转取外接圆）；真补不上会直接告诉你「保存后会被丢弃」。
- **开局有倒计时了**：准备阶段每秒在准星下方显示「战局 X 开局倒计时 Ns」，最后 10 秒的 10 / 5 / 3 / 2 / 1 秒额外在聊天框留一条。
- **编辑器标出没配的字段**：文件里没写的字段，标签后面显示灰色「（未设置）」。

## 0.6.0Beta（B10d）大厅人数刷新 + 加入不立刻传送

- **大厅人数会自己动了**：加入、准备、离开之后，所有人看到的大厅人数都会立刻更新（服务端主动推送，界面另有 2 秒兜底刷新）。之前只在你打开界面那一刻拉一次，所以一直停在 0/16。
- **加入不再立刻传送**：点「加入」后你会留在原地等开局，整场真正开始时才统一送进战场。中途加入（战局已经打起来）仍然立刻传送。
- **爆破局同样**：等待开局时不会再提示「已传送至本队出生点」，而是「等待开局后统一传送」。

## 0.6.0Beta（B10c）「加入」修复 + 创造页合并

- **点「加入」终于能进去了**：以前只有「战局已经在跑」时才允许加入，而战局要开跑又必须先有人加入并点「准备」——单人永远卡在门外。现在**未开始的战局直接可加入**，点「加入」时若还没开局，服务端会自动开一局，进局后再点「准备」开始。进行中的战局仍受 `mid_join` 时间窗约束（默认开局后 5 分钟），已结束的不行。
- **大厅里「从没启动过」的战局不再是死条目**：以前点进去必然「战局不存在」，现在点加入会自动开局。
- **`enabled=false` 的战局玩家点不进去**：管理员明确关掉的战局不会被「点加入」绕过去；`/dn raid start` 仍可手动强开。
- **创造页合并**：原来的「三角联结：物品」（只有绑定器）与「三角联结：标记棒」（九根棒）合成一页 **「三角联结：辅助工具」**（英文「DeltaNexus: Utility Tools」），顺序 = 绑定器 → 搜打撤 3 根 → 战利品 2 根 → 爆破 2 根 → 世界 2 根。

## 更早批次（B10b 及以前，W14–B10b）

> 本节只保留批次名与一句话定位。

- **B10b**：配置编辑器三缺陷修复 + 搜打撤完整配置教程
- **B10**：配置编辑器修复 + 终端改版为配置中心
- **B8**：入口改造：终端总览 + 指令树 4 顶层 + 引导教程 + 撤离点 HUD 方向
- **B7**：游戏内通用配置编辑器：16 个配置页，覆盖率 100%（原 18 页，B12-A 删掉弹甲 / 弹夹两页）
- **B6**：世界规则当时新增的第 17 位（B12-A 后为第 15 位）+ 十一处接线 + 工具棒分组 + Web 门禁页
- **B5**：撤离点自带拉闸坐标 + 刷兵独立运行入口
- **B2**：门禁子系统：受管门 / 三种卡 / 钥匙包
- **DFS**：改枪台兑换规则可配置：兑换比 / 最多降低 / 最多提升
- **W22**：搜刮细节：随机铺格 / 搜过可开 / 每人独立进度 / 类时长优先级可调
- **W21**：搜刮改成「开箱自动逐格揭开」（PhatLoots 手感）
- **W20**：战利品容器三问修复（打开为空 / reset 无记录 / reset 多形态）
- **W19**：Web 永不自动启动 / 大胆切割旧版 / 战利品表级三字段 / 第二配置页
- **W16**：UI 前置库与游戏内配置页
- **W18**：ModularUI 转必需前置 / 勾选框配色事故 / 0.6.0 清单
- **W17**：游戏内配置页配色统一
- **W15**：HUD 重做与入口/页面拆分
- **W14**：体验与正确性优化

## 版本号纪律

- **每次改动代码，`gradle.properties` 的 `mod_version` 末位 +1**（用户 m18420，2026-12-07 起）：
  `0.6.0Beta` → `0.6.1Beta` → `0.6.2Beta` …。判据是「有没有动 `src/main/java` 或 `src/main/resources`
  下会被打进 jar 的东西」；只改文档、注释、提交信息、构建脚本的轮次**不加**。
- 任何文档、注释、提交信息、更新日志中的版本号，只能取自 `gradle.properties` 的 `mod_version`。
- 禁止按“功能模块数量”或“感觉规模”自行编号。
- `dn1` / `dn2` / `dn3` / `dn6` 是网络协议版本，与模组版本号无关：
  - `dn1 → dn2` 在 0.2.0Beta；
  - `dn2 → dn3` 在 0.3.0Beta，覆盖出售模式包与网格布局包；
  - `dn3 → dn6` 在 0.6.0Beta（跳过 `dn4` / `dn5`，这两个值在任何提交里都不存在）。
