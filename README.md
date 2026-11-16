# 三角联结（DeltaNexus）

Minecraft 1.20.1 / Forge 47.4.x 的「制造 + 仓库」整合 Mod。缩写 `dn`，兼容 Mohist 混合服务端。  
当前版本 `0.6.0Beta`；模组 ID `deltanexus`；中文名三角联结；指令前缀 `/dn`；日志前缀 `[DN]`；配置目录 `config/deltanexus/`；网络协议 `dn6`（W16 起）。  
核心设计：配置热加载、时间戳驱动、增量网络包。

## 功能总览

- **仓库**：行式滚动渲染，默认 12 行，上限 64 行 = 576 格；0 级初始解锁 9 格，升级树逐级解锁；界面内嵌安全箱。
- **制造台 / 配方**：三状态按钮（制造 / 制造中 / 领取），输入材料 NBT 精确匹配，从背包与仓库扣料，时间戳离线计时。
- **工作台总览**：G 键全屏三竖列：左选工作台、中选配方、右看详情。
- **特勤处**：V 键 / `/dn open special`，仓库与安全箱升级独立界面。
- **安全箱**：独立小仓储，默认 1x1，最大 3x3；等级 > 0 按行 x 列解锁；支持 NBT 限制。
- **格式背包**：≥9 格容器与背包按物品占用尺寸整理，跨格渲染，R 旋转，快捷栏分级，物品尺寸/类背景色可配。
- **装备物品化**：胸挂 `rig` 默认 4x3，背包 `backpack` 默认 6x4；内容随物品 NBT 携带；在内嵌网格中**右键**胸挂 / 背包可打开浮动窗口（Windows 风格，按住标题栏拖动、右上角关闭）查看与操作其内容，或用 `/dn gear` 管理；装备仅在**递归地**内部为空时可被放入另一件装备（装着一个空背包的背包同样算空），最多嵌套 7 层；套包（嵌套层）只接受胸挂/背包，普通物品一律拒绝；原版背包部分格由装备取代。
- **Web 网页编辑器**：`/dn web` 管理配置、工作台、配方、升级树、安全箱、玩家数据、权限、格式背包、交易行、战局/爆破/撤离点/战利品/物品价值/世界规则（含从在线玩家取点位坐标）；W13 起独立刷兵页移除，刷兵字段并入战局页，世界规则按通用/搜打撤/爆破三栏。
- **货币三类型**：`scoreboard`（默认，目标 `dn_money`）/ `vault` / `playerpoints`；物品货币已移除。
- **交易行**：系统商店，不新增物品；商品目录默认为空，管理员逐件上架并自定价格；卖出在仓库界面完成，可回收来源含已装备的胸挂/背包内部。
- **物品 Lore（虚 lore）**：不改动物品 NBT，全部由客户端 `ItemTooltipEvent` 实时渲染——价格行在 `dnPriceLore` 开启时按交易行现价追加（关键字可配）；全局 lore 由 `global_lore.json` 按物品 ID + NBT 规则追加，可用 `/dn lore` 或 Web 编辑器「全局 lore」页管理。服务端登录/规则变更时下发规则快照（`SyncLoreRulesPacket`），客户端渲染，仅装本 mod 的客户端可见。
- **战局刷兵（W13 起为搜打撤子系统）**：刷兵器/点位组仍在世界存档 `spawners.json`/`pointgroups.json`，由战局 JSON 的 `spawner_enabled/spawner_world/spawner_start_seconds/spawner_interval_seconds/spawner_groups/spawner_max_alive` 调度（`RaidSpawnerDriver` 每 tick 判定「战局开始后 N 秒 / 间隔秒」）；没有 `/dn spawner` 指令，Web 独立刷兵页已移除。
- **保险箱密码锁**（0.6.0Beta，纯客户端）：左侧 5 列文字带自上而下循环滚动，每列 6 条候选；玩家在**当前列的正确文字压到金色锁定线**时按下按钮（空格 / 回车 / 点击「锁定」）固定该列，游标右移等待下一列，5 列全固定即开锁。与手动开锁**并行**还有一条**自动解锁进度条**（随时间增长，到点自动开锁，可关闭）。判定与时序完全在 `client/lock` 的纯逻辑内（无 Minecraft 依赖），界面只负责渲染与输入；盘面由 `config/deltanexus/lock_demo.json` 配置（明文密码 + 列数 / 行数 / 锁定行 / 速度 / **判定窗口** / PERFECT 容差 / 失误上限 / **按错冷却** / **自动解锁秒数** / 字符集）。入口：新按键 `key.dn.open_safe_lock`（默认不绑定）；W7 起旧客户端指令 `/dnlock` 已移除。
- **电脑解密**（0.6.0Beta，纯客户端）：终端界面上方显示一串**随机摩斯电码**（每次打开重新生成），左侧是 0-9 的摩斯→数字对照表，右侧是数字小键盘；玩家按对照表把摩斯逐位解成数字输入，输对全部位数即破解；**输错只把已输入的位数清零**（可配失误上限，超限锁定）。底部是与手动输入**并行**的**自动破解进度条**（到点自动破解，秒数可配、可关闭）。内核同样在 `client/decrypt` 的纯逻辑里（无 Minecraft 依赖），界面只负责渲染与输入；盘面由 `config/deltanexus/decrypt_demo.json` 配置（标题 / 位数 / 自动破解秒数 / 失误上限）。入口：新按键 `key.dn.open_decrypt`（默认不绑定）；W7 起旧客户端指令 `/dndecrypt` 已移除。
- **配置分目录基座**（0.6.0Beta / W1-A）：`config/deltanexus/` 由平铺改为按模块分目录（`core/ grid/ warehouse/ trade/ match/ extract/ value/ loot/ ballistic/ container/`）。启动时把 9 个已知配置从旧位置搬到新目录，**旧文件改名 `<名>.legacy.bak` 保留**（新位置已存在则以新为准、只告警；搬不动时回退旧路径，配置照常可用），迁移幂等。
- **世界功能开关**（0.6.0Beta / W1-B）：按维度启用/禁用已有功能——`/dn world list` 查看默认与各维度开关、`/dn world set <维度> <功能> <true|false>` 覆盖单项、`/dn world reset <维度>` 清除覆盖；配置 `config/deltanexus/world_rules.json`（`default` + `by_dimension` 两层），原生 gamerule `dnWorldRules` 为总开关，在线客户端会自动收到开关快照。功能 id（16 项）：`warehouse/trade/workbench/special/safe_box/gear/lore/grid/raid/bomb/loot/extract/ballistic/bullet/loot_search/container`（W7 收尾扩 4 项并接线到实际结算）；W13 起 `/dn world list` 与 Web 世界规则页按 通用/搜打撤/爆破 三组展示，另有 `/dn raid world …`、`/dn bomb world …` 分系统视图（越权设置会报错）。
- **战局大厅（基座）**（0.6.0Beta / W1-C·D，网络协议 `dn4`）：`match/core` 提供战局注册表、生命周期状态机（idle → queued → preparing → running → settling → ended）、匹配队列与战局定义模型；按 `M`（W15 起只开搜打撤大厅）或客户端 `/dn raid` / `/dn bomb` 打开对应大厅（列表 / 选中 / 加入 / 准备 / 离开 / 刷新，配色同 `DnUiTheme`）。**本轮只是基座：还没有真实战局实例（W2 才会从 `matches.json` 载入摸金/爆破两类战局），所以大厅列表为空属正常。**
- **摸金战局**（0.6.0Beta / W2）：战局定义改为 `config/deltanexus/match/raids/<id>.json`（权重出生点 / 撤离点 / 时长 / 无敌期 / 中途加入 / 死亡重入 / 准入价值 / 队伍 / 多开 / 背包规则 / 五个钩子），首次启动自动生成 `raids/example.json`（`enabled:false`）；管理用 `/dn raid list|info|create|delete|start|stop|reset|kick|forcejoin|edit`（含 `edit <id> spawn_strategy <random|sequential|team>`）（W13 起直接挂 `/dn` 根）（OP4，操作留痕 `logs/deltanexus/match/admin-<日期>.log`）；加入战局由服务端权威判定（权限 / 阶段 / 满员 / 准入价值）并回执失败原因；局内右上角 HUD 显示剩余时间 / 阶段 / 队伍 / 准入价值；`/dn reload` 热重载全部战局配置；W13 起新增 6 个 `spawner_*` 字段（战局刷兵，见下），战局世界可选 InfiniVerse 动态维度（`match/global.json` 的 `world.*`）。
- **死亡盒 + 物品价值**（0.6.0Beta / W2）：死亡时在死亡位置生成容器装「带入快照 + 战局内拾取」，九步放置算法（可替换方块 / 向下扫找支撑 / 螺旋扫描 / 回查容器 / 保护地 fallback），**任何路径都不丢物品**，失败写 `logs/deltanexus/match/death-box-<日期>.log`；价值表 `config/deltanexus/value/item_values.json`（优先级 `by_id > by_tag > by_size > default`）用于准入价值与死亡盒。
- **撤离点与结算**（0.6.0Beta / W3）：撤离点配置 `config/deltanexus/extract/points.json`——每点可选 box/cylinder 区域、四类需求（无 / 拉杆 / 物品 / 货币）、warmup（开门等待）/ open（时间窗）/ stay（连续停留）三段时间与 stay/round_end 结算模式。局内右上角 HUD 实时显示撤离进度与需求（最多 3 行），客户端命令 `/dnextract [list|interact <id>|clear]`；连续停留达标自动结算：扣需求成本 → 战利品按价值入库或计价 → 离局 → 执行 `on_extract` 钩子。进局背包全量快照 + 战利品增量按 NBT 计数差计算，**任何路径都不丢物品**。管理用 `/dn extract …`（OP4）。
- **爆破战局**（0.6.0Beta / W4）：攻守两队回合制——准备 / 回合 / 下包 / 拆包 / 回合结束 / 对局结束；C4 与钳子为物品（逻辑实体，不注册方块），下包/拆包为长按进度；回合内独立经济与商店（`/dnbomb shop|buy`）、击杀/安放/拆除奖励；管理 `/dn bomb …`（OP4，留痕 `logs/deltanexus/match/admin-<日期>.log`）。配置 `config/deltanexus/match/bomb/<id>.json`（首启生成 `example.json`）。
- **战利品 v4 + 方块实体 capability 绑定**（0.6.0Beta / W5 → W9 重写 → **0.6.0 重建 B1 改绑定载体 → W19 升 v4**）：战利品表 `config/deltanexus/loot/tables.json` 为 PhatLoots 语义（`version:4`：表级三字段 `display_name`（容器标题）/ `reset_seconds`（搜空后冷却秒数，0 = 不冷却，上限 86400）/ `global`（冷却与已搜格全服共享）+ `loot_list` 嵌套 `collection`/`item`/`currency`/`command`，概率 0–100、`roll_for_each` 或 `lower..upper` 加权抽取，深度上限 8）。**W19 起旧字段 `auto_loot`/`break_and_respawn`/`loot_conditions`/`by_trigger` 与 v1/v2/v3 迁移全部删除**，只认 `loot_list`，版本号不是 4 就直接按 v4 重写。**B1 起方块绑定存该方块自己的方块实体 capability（`deltanexus:loot_binding`，含表 id / `open_mode` / 已装填标记）**，因此克隆方块、结构方块复制粘贴、搬世界后绑定都自动跟随；旧的世界存档 `deltanexus_loot_links.dat` 已废弃不读，**旧存档里的绑定需重新绑**。绑定器 `deltanexus:loot_binder`（`/dn loot binder <表id>` 领取，手持右键方块即绑定，**绑定优先于开容器**——手持绑定器点已绑定/可绑方块不会打开原版界面）或 `/dn loot bind|unbind|info|openmode|reset`；**只能绑带方块实体的方块**（箱子/熔炉/木桶等，石头/泥土/玻璃不可绑）。`open_mode` 三档：`direct`（右键直开）/ `lock`（保险箱密码盘）/ `decrypt`（电脑解密盘）。**W21 起搜刮改为「开箱自动逐格揭开」（照 PhatLoots 手感）**：右键打开绑定的容器，服务端立刻整表掷一次，把所有掉落**随机铺进 54 个格子**（不是从左上角按顺序排，避免一眼看出有几件）、每格先显示「搜刮中」占位物；随后服务端按**每格各自的时长**自动一格一格换成真物品（单格时长按 `grid_classes.json` 的 `search_seconds` 分级，未配类的物品回落到 `search_default_seconds`，默认 0.5 秒，**不会因为没配就秒搜**），伴随拾取音效。**真物品留在容器槽里，玩家自己拿**——没揭开的格显示占位物且拿不走（`LootSlot.mayPickup` 拦截），揭开后立即可拿。关掉界面只是暂停，重开继续揭开；**没有长按、没有进度条、客户端不发任何搜刮包**。**每个玩家的搜刮进度彼此独立**——别人搜过的箱子你打开照常从头搜，不会互相覆盖；**搜完的容器仍然可以打开**，看到的是「自己还没拿走的东西」（拿走的不会长回来、也不会重新掷表），打开后立刻关掉再打开**不会跳过任何一格**（暂停期间时间不推进）。**搜空后按表级 `reset_seconds` 进入冷却**，冷却中右键会提示剩余时间（`/dn loot reset` 可立刻清）；容器标题取表级 `display_name`，没配就显示「战利品容器」，**不会出现裸 id 或裸翻译键**。**W13 起战利品只服务绑定容器**：旧四触发（开容器/破方块/击杀/撤离）已下线，不介入原版方块破坏掉落；电脑/保险箱方块已删除。
- **弹甲 / DFS 联动 / 配置 API**（0.6.0Beta / W6，W13 调整，W19 清理）：护甲分级（NBT `dn.ArmorTier`）× 部位系数；伤害倍率按（弹种, 等级）在 `bullet/BulletMath` 结算（`ballistic/BallisticConfig` W19 起只是空壳，方法签名保留但不再读写任何文件），tooltip 显示「弹药分级 / 护甲分级」；`compat/DfsCompat` 全反射联动 dealt_force_skills（背包/仓库体力条第 4 行、摸金开局回合重置，未装自动隐藏）；权限扩为 8 类（新增 `match_play` / `match_admin`），新增 `/dn migrate config`；Web 编辑器新增 6 个配置页（战局/撤离点/战利品/物品价值/弹甲/世界规则矩阵）。
- **HUD 重做**（0.6.0Beta / W15）：右上角只保留战局信息（阶段/剩余/队伍），天气/昼夜/维度整块移除；子弹等级移到屏幕左侧中部小方框（只显示数字、持 TACZ 枪械才显示）；撤离点移到右侧独立纯文字面板（点名/状态/倒计时、分页、无图标）；HUD 布局编辑器对应为 9 行（6 固定项 + 3 元素）。
- **战局/爆破入口拆分**（0.6.0Beta / W15）：`M` 只开搜打撤大厅，爆破大厅用新按键 `key.dn.open_bomb_lobby`（默认未绑定）或 `/dn bomb`；大厅内不再有页签。
- **撤离点队伍规则**（0.6.0Beta / W15）：战局 JSON 的 `team_extract_points` 为每个队伍追加专属撤离点（`{"team-1":["extract_a"]}`），`extract_points` 仍是所有队伍可用的全局点；拉杆/按钮、HUD 下发、交互结算全部按队伍过滤。
- **游戏内配置页**（0.6.0Beta / W16–W19，ModularUI 为**必需前置**）：`/dn config world` 打开「世界规则 17 个开关」（B6 加 `manufacture`），按通用/搜打撤/爆破逐项开关、点击即时生效（改的是当前维度，服务端权威回写并广播）；**W19 新增 `/dn config loot`**——表 id 下拉 + 容器标题 + 搜空冷却秒数 + 全服共享开关 + 保存/刷新，改的是 `tables.json`；**W19 UI 重做后条目也能在游戏内改**（「掉落条目」页签支持增删改整棵条目树并整棵写回），但**游戏内页仍不能新建表**。**装客户端时必须同时装 ModularUI 3.3.1**（`mods.toml` 里是 `mandatory=true` + `side="CLIENT"`，缺库或版本低于 3.3 会直接启动失败）；专用服务端不需要装。世界规则也可用 `/dn world` 指令改。（W17 起该页配色统一到仓库色系：深色战术面板 + 立体边 + 金色开关，见 `DnModularTheme`。）**B7 新增通用配置页 `/dn config edit <页> [文件]`**：一套 schema 驱动的表单渲染器覆盖**全部 18 个配置页**（战局 / 爆破 / 战局全局 / 撤离点 / 战利品 / 世界规则 / 物品价值 / 弹甲 / 弹夹 / 解谜容器 / 交易行 / 物品分类 / 升级树 / 全局 lore / 安全箱限制 / DFS / 物品尺寸 / 工作台），布尔给开关、数字给带范围校验的输入框、枚举给点击循环、对象给分组、数组和字典能增删条目；字段名有中文标签（`cfg.field.*` 216 条），没见过的字段直接显示原始键名而不会崩页。**B8 新增「终端总览」**：默认键 **P**（`/dn` 裸指令同效）一屏打开全部入口——仓库 / 工作台 / 特勤处 / 交易行 / 搜打撤大厅 / 爆破大厅 / 五个配置页 / HUD 编辑器 / 引导教程 / 按键设置。首次进通用配置编辑器会自动播 7 步引导（可跳过、可重来）。撤离点 HUD 每行现在有**方向箭头与距离**（HUD 编辑器里能单独关掉）。**B10b 修掉配置编辑器的三处缺陷**：战局的 `hooks` 指令钩子不再会被「改一次就整组消失」（原来被当成单行文本，一改就把数组替换成字符串）；游戏内编辑器现在能改刷兵六项与队伍专属撤离点（此前只有 Web 能改）；撤离点列表、刷兵点位组、价值表的 `by_id` / `by_tag` 等**所有标量列表的取值与写入都恢复正常**（原来路径多拼一层，读永远空、写会建无效键）。另交付 **`docs/GUIDE-RAID-CONFIG.md` 搜打撤完整配置教程**（1404 行）：12 个系统分档、逐字段详解、从零建一局的完整实操、30 条自检清单、25 行排错表。


> **W7 起**客户端旧指令并入 `/dn` 子指令；**W13 起服务端管理树直接挂 `/dn` 根**：`/dn raid …`（含 `/dn raid world`、`/dn raid extract`）、`/dn bomb …`（含 `/dn bomb world`）、`/dn world`（三组视图）；`/dn admin` 已不存在（`/dn spawner` 在 B5 恢复了运行入口，见下）。
- **子弹分级 / 混合弹夹 / 伤害接管**（0.6.0Beta / W7，TACZ 软依赖）：TACZ 未安装时整块弹夹系统自动关闭并回落 W6-A 弹甲结算（`mods.toml` 可选 AFTER 依赖 + `compat/TaczRuntime` 惰性加载）。等级与弹药 id 解耦——同一 `tacz:ammo` 物品可带不同等级（`dn.BulletTier`），弹匣内**逐发记录等级**（`dn.MagLevels`）；每级可配护甲穿透 / 护甲伤害 / 肉伤与 6×6 伤害矩阵，`EntityHurtByGunEvent.Pre` 接管伤害并扣护甲耐久。玩家用左 Alt 循环可用等级，右上 HUD 显示当前等级与数值；背包把光标子弹拖到枪上 = 装填一发。管理员 `/dn bullet …`（OP2）维护 `ballistic/bullets.json` / `magazines.json`；W7 收尾新增 `BulletItemCatalog` 按 TACZ 真实弹种索引（每个 `tacz:ammo` + `AmmoId` 弹种 × 6 级）自动生成分级子弹，创造页 `deltanexus:bullet_tiers` 直接取用，`/dn bullet generate [levels]` 生成配置、`/dn bullet give <目标> <弹药id> <等级> [数量]` 发放，新增物品创造页 `deltanexus:items`（仅战利品绑定器）。W10 起：单发压弹时长 = 枪械换弹时长 × `reload_time_multiplier` ÷ 弹匣容量（`BulletReloadQueue` 服务端权威计时 + HUD 进度），R 键短按换弹 / 长按等级轮盘选级（TACZ 原换弹键按名解绑），`vanilla_ammo_levels` 配置原版弹药等同等级，护甲等级改为独立 NBT `dn.ArmorTier`（不再由子弹等级推断，子弹只决定穿透/伤害），分级子弹 tooltip 可配（`tier_tooltip_enabled`/`tier_tooltip_format`，默认「N级弹」）。W11 起：第一人称换弹动画改由客户端 TACZ 入口触发（服务端单独换弹不触发动画），分级伤害改为「当前枪械基础伤害 × 倍率」（旧定值字段按 /3、/20 自动迁移），无枪时 R 不生效，HUD/轮盘/tooltip 统一显示「N级弹」与倍率。
- **统一 HUD（HUD 集合整合）**（0.6.0Beta / W7）：单块面板整合战局头 / 撤离点分页 / 维度昼夜天气 / 子弹等级，四角锚点、像素偏移、面板宽度、元素开关、撤离点每页数量与自动翻页间隔都可配（`config/deltanexus/core/hud.json`，展开格式）；战局/撤离点/世界状态行只在该战局正式开局（RUNNING）后显示，退出战局立即消失；**W13 起子弹等级行常驻**（不必进战局）；`/dn hud` 打开布局编辑器（或自设按键）。撤离点仍由每个战局的`extract_points[]` 绑定。关闭 `unified` 回退到 0.6 的三块独立 HUD。
- **指令并入 `/dn` + Web 结构化表单**（0.6.0Beta / W7）：旧 `/dnmatch`、`/dnextract`、`/dnlock`、`/dndecrypt`、`/dnbomb` 迁移为 `/dn` 子指令（`/dn lock`、`/dn decrypt` 为同批迁移，W7 收尾按需求移除），服务端管理树 W7 时移入 `/dn admin`、**W13 起改为直接挂 `/dn raid` / `/dn bomb` / `/dn world`**，`/dn help` 恢复原有全部条目并覆盖新增子指令；Web 战局/撤离点/战利品/弹夹页改逐项表单（去掉大文本编辑器），移除独立物品价值页（价值改从物品 Lore 价格行解析求和），所有配置 JSON 统一展开格式；W7 收尾给页面响应加 `Cache-Control: no-store`、进入配置页自动打开首个文件、窄屏导航换行；W9 起五页（战局/撤离点/战利品/弹夹/世界规则）改为进入自动读取的语义化表单（去掉配置文件列表 / RAW JSON 预览 / 未加载空态），未知字段保存时原样保留，配色达 WCAG AA。

## 按键

| 按键 | 功能 |
|:---|:---|
| **P** | 打开终端（B8 新增；**B10 起只管配置**——一屏铺开 18 个配置页（三组）+ HUD 编辑器 / 引导教程 / 按键设置，共 22 个入口；`/dn` 同效） |
| 未绑定 | 打开仓库 |
| 未绑定 | 打开工作台总览 |
| 未绑定 | 打开特勤处 |
| **R** | 旋转光标物品（格式背包容器界面内） |
| 未绑定 | 打开交易行（默认不绑定） |
| 左 Alt | 循环切换子弹等级（W7，仅安装 TACZ 时生效；W13 起按弹种×等级循环） |
| R（非背包容器界面） | 换弹（短按）/ 长按打开子弹轮盘（W10 起，仅安装 TACZ 且手上有枪时生效；W11 起客户端触发第一人称换弹动画；W13 起轮盘每格 = 弹种×等级，按弹种选择） |
| 未绑定 | 打开统一 HUD 布局编辑器（W7，默认不绑定） |
| M | 打开搜打撤大厅（0.6.0Beta；W15 起只开搜打撤） |
| 未绑定 | 打开爆破大厅（W15 起与搜打撤入口拆分，默认不绑定） |

键名已汉化，可在 `选项 -> 控制 -> 三角联结` 修改。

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
/dn world list|set|reset                 世界功能开关（按维度启用/禁用；W13 起 list 按 通用/搜打撤/爆破 三组；功能 id 见 world_rules.json）
/dn raid world list|set|reset            只看搜打撤相关功能（W13；越权设置报「不属于本系统」）
/dn bomb world list|set|reset            只看爆破相关功能（W13）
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
/dn bomb list|info|create|delete|enable|disable|start|stop|reset|edit|world
                                      爆破战局管理（W4，OP4）：配置 config/deltanexus/match/bomb/*.json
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
/dn bullet tiers|magazines|reload|generate [levels]|give <目标> <弹药id> <等级> [数量]|magazine <id> <create|remove|capacity|ammo|tag>
                                       弹甲/分级子弹唯一命令；W13 起旧 `/dn ballistic` 与 BallisticCommand.java 已删除
/dn bullet tiers|magazines|reload|generate [levels]|give <目标> <弹药id> <等级> [数量]|magazine <id> <create|remove|capacity|ammo|tag>
/dn tool extract|raid|bomb|spawner|defuse|loot|value|rule|teleport <…>
                                      发放 9 根配置标记棒（W9/W13，OP2）：撤离点 / 战局出生点 / C4 安放点 / C4 拆包点 /
                                      刷兵点 / 战利品试抽 / 物品价值查询 / 世界规则 / 传送；手持右键弹选择界面（潜行右键重选）
                                      子弹分级 / 弹匣规则 / 生成分级配置 / 发放分级子弹（W7，OP2）
/dn hud [toggle|anchor|offset|page|info|reload|save]  （客户端指令，需在客户端执行；W7 统一 HUD 布局）
                                      统一 HUD 布局（W7，客户端命令；元素 raid_info/extract_points/world_status/bullet_tier）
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
/dn bomb                                 打开爆破大厅（页签同 M 键；TAB 切换）

（撤离点 W12 起无独立客户端指令：进入区域后 HUD 自动显示 warmup/open/stay 进度，满足需求且连续停留达标即自动结算）
/dn bomb info                            打印自身爆破战局状态（回合 / 比分 / 阶段 / 剩余 / 金钱 / 存活）
/dn bomb shop                            拉取商店目录
/dn bomb buy <entryId>                   购买商店条目（服务端权威：阶段 / 金钱 / 限购校验）
/dn bomb plant                           下包（需手持 C4 且在下包区域内）
/dn bomb defuse | stopdefuse             开始 / 中断拆包（需在 C4 附近，钳子可加速）

/dn config                               列出可用的游戏内配置页（W16，客户端指令）
/dn config world                         打开「世界规则 17 个开关」界面（W16；ModularUI 为必需前置，W18 起客户端缺库直接启动失败）
/dn config loot                          打开「战利品表配置」界面（W19）：选表 → 改容器标题 / 搜空后冷却 / 全服共享 → 保存
/dn config door                          打开「门禁配置」界面（B2）：受管门列表 + 卡定义（需装 ModularUI）
/dn config dfs                           打开「DFS 改枪台兑换规则」界面：总开关 / 兑换比 / 最多降低 / 最多提升 → 保存
/dn config edit <页> [文件]               打开「通用配置」界面（B7）：18 个配置页共用一套表单，覆盖 95% 以上字段；页 id 有 Tab 补全，多文件页（战局 / 爆破）点标题循环切文件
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
| `world_rules.json` | ★ 0.6.0Beta（W1-B，W7 收尾扩 16 项，B6 扩到 **17** 项）：世界功能开关——`default`（全维度默认）+ `by_dimension.<维度id>.<功能id>` 单项覆盖；功能 id 见 `WorldFeature`；损坏回退默认；**W16 起可游戏内 `/dn config world` 可视化开关（需装 ModularUI）** |
| `match/global.json` | ★ 0.6.0Beta（W2/W13，B3 扩第 5 组）：战局全局规则——`raid`、`bomb`、`death_box`、`world`（dynamic_dimensions / dynamic_dimension_prefix / release_on_match_end = InfiniVerse 动态维度）、**`match_permissions`（B3：战局内禁用权限的全局默认，九键全量；出厂禁 仓库/工作台/交易行/卡包编辑）**；可 `/dn perm match` 或 Web「战局·全局」页改 |
| `match/raids/<id>.json` | ★ 0.6.0Beta（W2/W13，B3 扩战局覆盖）：搜打撤战局定义——display_name（**W13 起写字面量中文**）/ enabled / dimension / spawns[] / extract_points[] / duration_seconds / invulnerable_seconds / mid_join / death_rejoin / access_value / team / multi_open / inventory / hooks / **`match_permissions`（B3：战局内禁用权限的战局级覆盖，只写要覆盖的位；空覆盖时该键完全不写）** / **`spawn_strategy`（B4：出生点分配策略 `random`（缺省）/ `sequential` / `team`）** / **spawner_enabled / spawner_world / spawner_start_seconds / spawner_interval_seconds / spawner_groups / spawner_max_alive**；缺失自动生成 `raids/example.json`（`enabled:false`，display_name=示例战局） |
| `value/item_values.json` | ★ 0.6.0Beta（W2，W3 扩展）：物品价值表——`default` + `by_id` / `by_tag` / `by_size`（优先级 by_id > by_tag > by_size > default）+ `from_trade_price{enabled,ratio}`（交易行价格折算，优先级最低） |
| `extract/points.json` | ★ 0.6.0Beta（W3，B5 扩 lever）：撤离点配置——id / display_name / enabled / dimension / shape（box 或 cylinder）/ requirement（none/lever/item/currency）/ time（warmup/open/stay 秒）/ settlement（stay/round_end）；**`requirement.levers.points`（B5：自带拉闸坐标列表 name/x/y/z/radius/enabled，优先于 `point_group`；未配回落刷兵点位组）**；缺失自动生成空白表 |
| `match/bomb/<id>.json` | ★ 0.6.0Beta（W4）：爆破战局定义——攻守出生点与购买区 / 回合与经济 / 商店 / 下包点位组 / 钩子；缺失自动生成 `example.json` |
| `loot/tables.json` | ★ 0.6.0Beta（W19 起为 **v4**）：战利品表——`version:4` + 表级三字段 `display_name`（容器标题，字面量）/ `reset_seconds`（搜空后冷却秒数，0 = 不冷却，上限 86400）/ `global`（冷却与已搜格全服共享）+ `loot_list` 嵌套 collection/item/currency/command（概率 0–100、深度 8 上限）；**v1/v2/v3 迁移与旧字段 `auto_loot`/`break_and_respawn`/`loot_conditions`/`by_trigger` 已彻底删除**，版本号不是 4 就按 v4 重写；**方块绑定 B1 起存方块实体 capability（不写 config、不写世界存档 SavedData）**，绑定器 `deltanexus:loot_binder`；**W19 起可游戏内 `/dn config loot` 改表级三字段** |
| `container/puzzle_containers.json` | 历史解谜容器配置；W13 起电脑/保险箱方块已删除，加载时过滤旧 `deltanexus:computer|safe` 条目，默认空模板 |
| `ballistic/bullets.json`、`magazines.json` | ★ 0.6.0Beta（W7/W11/W13）：子弹分级（穿透/护甲伤害/肉伤倍率 + 伤害矩阵；旧定值字段自动迁移）；**W13 起同一等级可写多条、按 `items` 区分弹种**（`tierFor(itemId,level)` 三级回退）与弹匣包含关系 |
| `core/hud.json` | config/deltanexus/core/ | ★ 0.6.0Beta（W7）：统一 HUD 布局（锚点/偏移/宽度/元素开关/撤离点分页） |
| ~~`ballistic/ammo_tiers.json`、`armor_tiers.json`、`rules.json`~~ | **已废弃（W13）**：加载弹甲配置时自动删除（只删标准目录普通文件，删后回读校验） |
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

> **0.6.0Beta 起配置分目录（W1-A）**：`config/deltanexus/` 下按模块分子目录 `core/ grid/ warehouse/ trade/ match/ extract/ value/ loot/ ballistic/ container/ dfs/`（`permissions.json`、`spawner/`、`web-editor.yml` 仍在根）。首次启动会把上表中 9 个已知配置搬到对应子目录，**旧文件改名 `<名>.legacy.bak` 保留**，无需手工迁移；搬不动（占用/权限）时回退旧路径，配置照常可读写。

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
- 模组内 tooltip 增强（W11）：物品栏/箱子/JEI/其它 mod 界面的附加信息（价格 lore、全局 lore、弹甲分级、分级子弹「N级弹」与倍率）统一由模组客户端 `ItemTooltipEvent` handler 渲染，不写物品 NBT；新增 tooltip 内容一律走该路径。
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

产物：`build/libs/deltanexus-0.6.0Beta.jar`

- 本项目以 **MIT License** 发布，可自由使用、修改、再分发与商用，保留版权声明即可，无担保。
- 第三方组件：
  - **Rhino 1.7.15**（MPL 2.0 / GPL 双许可），交易行价格引擎 JS 沙箱，以已编译类内置进模组 jar，未修改源码。
  - **ModularUI 3.3.1**（LGPL-3.0）：**必需前置**（W18 起），只被 `client/modularui` 下的游戏内配置页使用，**不打包进本模组 jar**——由玩家/服主自行把 `modularui-mc1.20.1-3.3.1.jar` 放进 `mods/`；客户端缺库或版本低于 3.3 会直接启动失败（`mods.toml` `mandatory=true` + `side="CLIENT"`），专用服务端不需要装。本项目未修改其源码，仅通过 `mods.toml` 声明 `ordering=AFTER` 的依赖。
  - Minecraft Forge / MCP 数据等 MDK 模板文件沿用原始授权，不在 MIT 覆盖范围内。

## 版本历史（新上旧下）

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

## 0.6.0Beta（B10b）配置编辑器三缺陷修复 + 搜打撤完整配置教程

- **`hooks` 不再静默丢命令**：战局五个时机（进局/开局/撤离/阵亡/结束）的指令钩子在编辑器里被当成单行文本渲染，而文件里是字符串数组——改一次就把整组命令换成一行字，保存后命令全没且无报错。现已改成数组控件。
- **游戏内编辑器能改刷兵了**：`spawner_enabled` / `spawner_world` / `spawner_start_seconds` / `spawner_interval_seconds` / `spawner_groups` / `spawner_max_alive` 与 `team_extract_points` 此前不在编辑器里，只有 Web 能改。
- **所有标量列表恢复可读可写**：撤离点列表、刷兵点位组、价值表 `by_id` / `by_tag`、弹夹 `ammo_ids` / `tags`、lore、合成材料——原来路径多拼一层，读永远空、写会建无效键。
- **新增 `docs/GUIDE-RAID-CONFIG.md`**：搜打撤完整配置教程，从零建一局到排错全覆盖。

## 0.6.0Beta（B10）配置编辑器修复 + 终端改版为配置中心

- **修掉「通用配置编辑器一直打不开」**：多文件配置页（`raid` / `bomb`）此前点进去只有标题和「正在读取…」，底部提示「收到的快照不是当前页」，字段一个不显示。根因是服务端替客户端挑了第一个文件、客户端不知道，两边对文件名永远对不上。修好后保存也一并正常（此前多文件页保存报「配置文件路径不合法」）。
- **终端改成配置中心**：删掉功能入口段，把 18 个配置页按场景铺成三组——战局 / 物品与数值 / 系统，加 HUD 编辑器、引导教程、按键设置。功能入口仍可从 `/dn admin open` 与各自按键到达。
- **删掉界面上的操作提示小字**：终端底栏「点击进入 · P 键随时打开 · Esc 关闭」整句移除。
- **创造页命名**：三页早已统一为「三角联结：物品 / 标记棒 / 分级弹药」；本次删掉一个零引用的旧键，避免以后被误用成第四个名字。

## 0.6.0Beta（B8）入口改造：终端总览 + 指令树 4 顶层 + 引导教程 + 撤离点 HUD 方向

- **一个键打开所有入口**：默认键 **P** 打开「终端总览」，三段 14 个按钮——功能（仓库 / 工作台 / 特勤处 / 交易行 / 搜打撤大厅 / 爆破大厅）、配置（世界规则 / 战利品 / 门禁 / DFS / 通用编辑器）、辅助（HUD 编辑器 / 引导教程 / 按键设置）。`/dn` 裸指令效果相同。**以前这些功能一个默认键都没有，只能背指令。**
- **`/dn` 从 30 个顶层指令收成 4 个入口**：`/dn`（终端）、`/dn admin`（29 个管理子指令统一入口）、`/dn config`（配置页）、`/dn help`（帮助）。**旧路径全部保留可敲**，只是不再出现在 help 总览里。
- **`/dn admin` 是镜像不是复制**：用 Brigadier `redirect` 指回真实节点，改一处两边同时生效；**权限也不绕过**——`/dn admin reload` 仍要 OP4，`/dn admin raid` 仍要 OP2。
- **首次进配置编辑器自动播 7 步引导**：讲清终端在哪 / 编辑器是什么 / 18 页怎么选 / 多文件页怎么切 / 四类控件怎么改 / 数组字典怎么增删 / 保存与热重载。可跳过、可重来（终端 → 辅助 → 引导教程），Esc 等同跳过。
- **撤离点 HUD 有方向了**：每行变成「方向箭头 → 点位名 → 距离 → 状态」。箭头按朝向每 45° 一档共 8 向；距离 <1 显示「就在这」、≥1000 显示 `1.2k`；**跨维度不指引方向**，显示「其他维度」。
- **HUD 编辑器多两个开关**：「撤离点方向箭头」「撤离点距离」，默认都开。
- **已知限制**：旧顶层指令摘不掉（Brigadier 的 `CommandNode.children` 是 private final Map，没有 remove API），所以 Tab 补全里仍会出现旧名字——选的就是「保留但隐藏」；引导教程只讲配置编辑器，不覆盖战局 / 撤离点 / 门禁的具体玩法。

## 0.6.0Beta（B7）游戏内通用配置编辑器：18 个配置页，覆盖率 100%

- **一个入口管全部配置**：`/dn config edit <页> [文件]`。以前游戏内只有 4 个手写配置页（世界规则 / 战利品 / 门禁 / DFS），其余 15 类配置只能去 Web 或改 JSON；现在 18 个配置页共用一套表单，**加一个新配置项不用再写界面**。
- **覆盖率是量出来的，不是估的**：18 页共 463 个键路径，`CfgSchemaDiff.coverage` 逐条比对 schema 与真实文件，当前 **463/463 = 100%**（GameTest 里断言每页 ≥ 95%，实际全 100%）。
- **控件按类型给**：布尔 → 开关；数字 → 带范围校验的输入框；字符串 → 输入框；枚举 → 点一下循环下一个值；对象 → 分组标题；数组 → `#n` 行 + `✕` 删 + `+ 新增一项`；字典 → 键名 + 删 + `+ 新增键`。
- **字段有中文名**：216 条 `cfg.field.*` 通用标签（`enabled` / `display_name` / `x` / `y` / `z` 这类高频字段一次命名到处生效），没见过的字段显示原始键名而不是崩页。
- **保存只发差异**：客户端算草稿与原值的 diff，只把改过的字段发到服务端；服务端再按 schema 白名单**二次过滤**（不在 schema 里的路径一律拒），然后交给各模块自己的 `fromJson` 跑一遍往返校验，过不了就拒写盘并把错误回给客户端。**两道闸，不会写出半坏配置。**
- **多文件页**：战局（`match/raids/*.json`）与爆破（`match/bomb/*.json`）是目录，点标题循环切文件；其余 16 页是单文件。
- **顺带修两个真 bug**：① 交易行页原来指向 `config/deltanexus/trade/trade.json`，而真实文件在**根下** `trade.json`（`TradeConfig.java:134`），改了也读不到；② 世界规则页原来按 `WorldSystem` 分三组，而 `BOTH.includes(owner)` 对任何功能都返回 true（`WorldSystem.java:59-65`），结果**一个开关都不显示**，现改平铺 17 位 + 独立的 `by_dimension` 覆盖表。
- **已知限制**：自由对象（如战利品条目的 `nbt`、`loot_list` 嵌套树）只读展示，深层编辑仍走 Web；多文件页靠点标题循环，没有下拉；界面目视手测仍待用户验收（无头环境跑不了 GUI）。
- **界面迁移不做**：原本计划的「自有容器界面迁 ModularUI」经拍板取消（决策 D-48）。原因是 ModularUI 的真槽位只能活在 `ModularContainerMenu` 里，而那个类的构造器**禁止用 Forge 的 `player.openMenu(...)` 打开**、必须走 `UIFactory`/`GuiManager`，仓库 / 装备 / 钥匙包三个带槽位界面迁过去等于重写整个容器子系统（12 行滚动视口、原位替换槽位、出售模式多选拖选、Shift 分组全部作废重写）。**配置页照旧用 ModularUI**（`mods.toml` 里仍是必需前置），仓库等界面继续用自绘的 `DnUiTheme` / `DnPanelTheme`，两套视觉并存但各自统一。

## 0.6.0Beta（B6）世界规则第 17 位 + 十一处接线 + 工具棒分组 + Web 门禁页

- **制造有了自己的开关**：世界规则从 16 项扩到 **17** 项，第 17 位是 `manufacture`（制造）。以前关掉「工作台」会连制造一起关、想单独关制造又关不掉，现在两件事分开。`/dn config world` 自动多一行。
- **十一个「关了没效果」的开关全部接线**（用户 m11649 之前它们只是摆设）：仓库 / 工作台 / 特勤处 / 安全箱 / 胸挂背包 / 制造 / 全局 lore / 网格背包 / 搜打撤 / 爆破 / 撤离点。**在某个维度关掉之后，那个维度里真的用不了了**，提示是「该功能在当前维度已被世界规则关闭」（`msg.dn.world.feature.disabled`）。
- **关网格背包连背包一起回原版**（维度级决定，不按容器挑）；**关撤离点，拉闸也一起拦**（否则还能靠拉闸把需求推到「已满足」，等于半个后门）。
- **标记棒按场景分四组**：搜打撤（撤离点 / 战局出生点 / 刷兵点）、战利品（掉落 / 价值）、爆破（安放 / 拆弹）、世界（世界规则 / 传送）。**物品 id 一个没改**，旧存档里的棒照常能用；创造页按组排序，tooltip 第一行显示分组。
- **Web 编辑器新增「门禁」页**（nav 在「战局·全局」与「撤离点」之间）：门列表（维度 + 坐标 + 认哪些卡 + 是否一次性）+ 卡定义（id / 显示名 / 种类 / 耐久 / 外壳物品），带逐字段校验。**`doors.json` 存在世界存档里**（`saves/<世界>/deltanexus/doors.json`），所以服务端没起来时这一页读不到，会明确提示「服务器未运行」而不是「未知模块」。
- **两处 UI 优化**（同一条反馈）：① 删掉容器界面底部「正在搜刮：被压暗的格子会自动揭开」那行字——压暗本身已经是提示；② **页签配色反转**：以前当前页是灰的、非当前页是金的，现在当前页金底、非当前页深灰。
- **`/dn config` 补一句引导**：游戏内 / Web / 指令 / 文件 四条路都能改同一份配置，改完都是热重载生效。
- **没有新增网络包**：协议仍 `dn6`、注册项仍 80。**GameTest** 基线 432 → **439**（新增 `B6WorldWiringTests` 7 例）。**lang** 1088 → **1095**（净增 7 条、删 1 条）。

## 0.6.0Beta（B5）撤离点自带拉闸坐标 + 刷兵独立运行入口

- **撤离点自带拉闸坐标**（用户 m10729「开B5B6」）：`requirement.levers.points` 列表（name/x/y/z/radius/enabled），与刷兵系统解耦；**自带坐标优先，没配 `points` 才回落旧的 `point_group`（刷兵点位组，老配置兼容）**。新指令 `/dn raid extract lever <id> list|add <name> [x y z]|remove <name>|radius <name> <半径>|enable|disable <name>|clear`（OP4）——`add` 不传坐标取视线所指方块，同名覆盖并沿用旧半径/启停。
- **刷兵独立入口恢复**（决策 m10826：只恢复运行入口）：`/dn spawner help|list [pattern]|info <name>|run <name>|dry-run <name>|log [level]`（OP2）。刷兵仍可由战局 `spawner_*` 字段调度；配置编辑仍走 Web 战局页 / 标记棒 / 直接改文件。
- **Web**：撤离点表单 `requirement.levers` 卡片新增 `points` 列表（Web 校验器已同步）。
- **已知限制**：`/dn raid extract lever` 与 `/dn spawner` 的**专用**可视化页仍未做——B7 第一批给的是通用配置页（`/dn config edit raid` / `edit extract` 能改这两类配置的绝大多数字段），针对撤离点的专用工具（一键取坐标、地图预览）与 HUD 增强排在同一批的第二步。

## 0.6.0Beta（B2）门禁子系统：受管门 / 三种卡 / 钥匙包

- **受管门 = 坐标表里的门**（用户 m07644「开始 B2 门禁子系统」）：管理员用 `/dn door add` 把视线所指的门登记进 `saves/<世界>/deltanexus/doors.json`，登记后这扇门只认卡；**没登记的门完全不受影响**（原版照常开）。坐标存下半块，从上半还是下半点都算同一扇门。
- **三种卡**：`永久`（永远能开，不消耗）、`一次性`（开一次少一张，**手上有一组时只少 1 张**）、`耐久`（有次数，用完消失）。卡是普通物品 + NBT，外壳物品由卡定义决定（默认铁锭），**加新卡只改 JSON 不用重启**。
- **钥匙包**：`deltanexus:key_pack`，右键打开 9 格容器放卡；**死亡不掉**。战局内默认**只读**——要改内容需要第 9 个权限位 `key_pack_edit`（`permissions.json` 里 `default_key_pack_edit`，工厂默认 `false`，管理员可单独放开某人救场）。
- **6 级卡来源查找**（按顺序找，命中即消耗）：① 钥匙包·永久 ② 背包·永久 ③ 钥匙包·一次性 ④ 背包·一次性 ⑤ 钥匙包·耐久 ⑥ 背包·耐久。一次性门只认一次性卡。
- **门状态战局级共享**：同一战局里 A 刷开过的门，B 直接走过去就能开；战局结束自动清空（重启也不残留，因为只存内存）。
- **新指令 `/dn door`**（OP2）：`list` 看所有受管门 / `add [坐标] [卡id...]` 登记视线所指的门 / `remove [坐标]` / `info [坐标]` / `once <坐标> <true|false>` 设为一次性门 / `card list|set|remove|give` 管卡定义与发卡 / `help`。
- **不做的事**（明确非目标）：不做重锁调度、不做临时解锁、不做自动关门——这三件在参考插件里是为 PvP 反复争夺设计的，我们的门只在战局内存在，加了只会制造「玩家被关在门里」。
- **游戏内配置页 `/dn config door`**（用户 m08439 追问后补齐）：与 `/dn config world`、`/dn config loot` 并列。两个页签——「受管门」（输入卡 id → 「加准星所指」按钮把准星那扇门登记进来；每行可切「一次性」开关、可 `×` 删除）与「卡定义」（id / 种类下拉 permanent·once·durable / 耐久 / 外壳物品 → 保存卡、删除卡、发我一张）。**加门时坐标由服务端射线取，客户端不传坐标**，避免伪造。
- **已知限制**：红石信号会覆盖门禁开的门（受管门别接红石）；卡的 tooltip 目前只显示外壳物品名。**Web 门禁页 B6 已补**（见下）。
- **验证**：`python build/check-javac.py` `FILES=448 EXIT=0`；`mc_gradle runGameTestServer` **405 全绿**（`run/logs/latest.log:227`，2026-11-08，基线 398 → 405 = 新增 7 例）；`python build/w13-lang-check.py` **980/980** PASS；`mc_gradle build --offline --no-daemon` 成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,765,800 B，1455 条目）。版本号保持 `0.6.0Beta`，协议仍 `dn6`，注册项仍 72。

## 0.6.0Beta（DFS）改枪台兑换规则可配置：兑换比 / 最多降低 / 最多提升

- **改的是什么**：`dealt_force_skills`（DFS）的改枪台原本把两条规则写死在代码里——**降低 1 点能换 2 点**、**最多降低 75%**；「最多提升」没有百分比概念，各属性各有一套专用公式 + 1024 步兜底。现在这三项都能配。
- **四层入口**（按用户要求「json+指令+游戏内页+web」全给）：
  - **JSON**：`config/deltanexus/dfs/dfs_workbench.json`，五个键 `version` / `enabled` / `exchange_gain` / `sacrifice_percent` / `improve_percent`；首启自动生成。
  - **指令**（OP2）：`/dn dfs workbench info|enabled|gain|sacrifice|improve|reset`。
  - **游戏内页**：`/dn config dfs`（ModularUI），总开关 + 三个数值框 + 「保存」+ 「恢复原版」。
  - **Web**：编辑器新增「DFS 改枪台」页，与其它配置页同一套表单与保存流程。
- **热重载**：`/dn reload` 或 Web 顶栏「重载配置」即生效；改完写盘立刻生效，不用重启。
- **取值约定**：`exchange_gain` 是「降低 1 点能换多少点」（默认 `2`，范围 0 ~ 1024，正步进始终 1 点/步）；`sacrifice_percent` / `improve_percent` 是百分比，**`-1` = 不额外限制（仍受 1024 步硬上限）**、**`-2` = 沿用原版公式**。
- **五项物理硬上限不受配置影响**：穿透目标数（`127 - 基础值`）、多重射击个数（16）、击退抗性、护甲穿透倍率、射速（上限 6000）——这五个放开会直接破坏玩法，配置只调「能改多少比例」，不调「物理上最多能到哪」。
- **没装 DFS 也不会崩**：两个 Mixin 用 `@Pseudo` + 字符串 `targets` + `require = 0`，目标类缺失时只打一条 WARN 就跳过；配置页照常能打开（提示「未检测到 DFS」）。
- **验证**：`python build/check-javac.py` `FILES=464 EXIT=0`；`mc_gradle runGameTestServer` **417 全绿**（`run/logs/latest.log:220`，2026-11-09，基线 405 → 417 = 新增 12 例）；`python build/w13-lang-check.py` **1036/1036** PASS；`mc_gradle build --offline --no-daemon` 成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,830,686 B，1484 条目）。版本号保持 `0.6.0Beta`，协议仍 `dn6`，注册项 75 → 78。

## 0.6.0Beta（W22）搜刮细节：随机铺格 / 搜过可开 / 每人独立进度 / 类时长优先级可调

- **战利品随机铺格**（用户 m06308「物品的位置要随机分布，不要排在一起」）：`LootService.prepare` 用 Fisher-Yates 先把 0..53 洗牌再逐堆落位，不再从左上角按顺序排——旧实现只掉 3 件的箱子永远是前 3 格，一眼就能看出有几件。
- **搜完的容器仍然可以打开，看到自己没拿走的东西**（用户 m06308「容器被搜索过了也要可以打开」）：`LootSearchService.beginLoot` 在 `SEARCHED` 非空时不再直接 `return false`，而是按 `LEFTOVERS` 快照把「关箱时剩下的真实物品」摆回原位——**拿走的不会长回来、也不会重新掷表**。关箱子（`pause`）与全部揭开（`finish`）时都会刷新这份快照。
- **搜刮无法被跳过**（用户 m06308「打开容器后马上关闭再打开不会跳过搜索」）：暂停期间时间轴不推进（`LootSearchSession.pause`），重开时 `resume` 从当前时刻**重新排定剩余格**，所以反复开关箱子拿不到任何额外进度；已揭示格的内容来自快照而不是重掷，也拿不到复制品。
- **每个玩家一份独立进度**（用户 m06308「别人打开过的我再打开不会跳过」）：所有记录（`SEARCHED` / `PAUSED` / `LEFTOVERS`）的键都是 `containerId|playerId`，别人搜完不影响你从头搜。
- **类时长与默认时长的优先级可调**（用户 m06309）：`grid_classes.json` 新增两个可选键——`search_enabled`（缺省 `true`，先取物品所属类的 `search_seconds`，类没配就回落兜底，**不会秒搜**；设 `false` 则全部物品统一走兜底）与 `search_default_seconds`（兜底秒数，缺省 0.5，夹在 `[0.05, 30]`）。两个键只在偏离默认时才写盘，老文件字节等价。
- **新指令 `/dn class search`**（与 `/dn grid class search` 等价）：`search` 查看开关/兜底/各类时长；`search time <类名> <秒>` 设置某类时长；`search clear <类名>` 清除（回落兜底）；`search default <秒>` 设置兜底；`search on|off` 开关「类时长优先」；`search help`。`/dn class list` 现在每类后面直接显示搜刮时长（未配的标「未配置，回落兜底」）。
- **搜过的容器在冷却期也能打开取货**（用户 m07096「搜过的容器打不开，提示搜空等待冷却」）：搜空后表会进冷却，但**冷却只拦「再搜一次」，不拦「回来拿东西」**——只要这个容器里还有你没拿走的剩货，右键照常打开、照常拿走。另外修掉一个身份串号：`containerIdOf` 原来把「当前打开的菜单」当成容器身份，右键瞬间菜单还是玩家背包菜单，于是背包菜单被永久绑到第一个容器的 UUID，**一个箱子搜空进冷却会把别的箱子一起锁死**；现在改成坐标优先（`POSITION_IDS` 是唯一事实源，菜单映射只做桥）。
- **验证**：`python build/check-javac.py` `FILES=433 EXIT=0`；`mc_gradle runGameTestServer` **395 全绿**（`run/logs/latest.log:212`，2026-11-05 19:28，基线 392 → 395 = 新增 3 例；m07096 修复后复跑仍 395）；`python build/w13-lang-check.py` **951/951** PASS；`mc_gradle build --offline --no-daemon` 成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,706,198 B，1433 条目）。版本号保持 `0.6.0Beta`，协议仍 `dn6`，注册项仍 72。

## 0.6.0Beta（W21）搜刮改成「开箱自动逐格揭开」（PhatLoots 手感）

- **搜刮手感整体重做**（用户 m05640「搜刮我不是要这种，要和插件的效果一样」）：右键打开绑定的战利品容器后，**服务端立刻整表掷一次**，把掉落按顺序铺进 54 个格子，每格先放「搜刮中」占位物（`deltanexus:loot_search_item`，罗盘贴图）；随后服务端 tick 按**每格各自的时长**自动一格一格换成真物品，并播放拾取音效。**没有长按、没有进度条、客户端不发搜刮包**——整套流程服务端权威。
- **真物品留在容器槽里，玩家自己拿**：容器不再是空占位，`LootContainerMenu` 的 54 格由服务端 `SimpleContainer` 真实持有内容（`ServerPlayer` 每 tick 自动 `broadcastChanges` 同步）。没揭开的格显示占位物且**拿不走**（`LootSlot.mayPickup` / `allowModification` 拦截，shift-click 也拦），揭开后立即可拿。
- **单格时长按物品「类」分级**：`grid_classes.json` 新增独立键 `search_seconds`（`{"common":0.4,"rare":0.8,"epic":1.2,"legendary":1.8}`），按物品所属类取时长；未配类或空格用默认 `0.5` 秒（夹在 `[0.05, 30]` 之间）。**这个键不塞进 `classes` 的颜色数组**，所以老配置文件字节等价、不写盘。
- **关界面只是暂停**：`LootSearchService.pause` 把会话挪进 `PAUSED`，重开容器时从暂停处续上（`LootSearchSession.resume` 重新排时间轴，只排「有内容且未揭开」的格，空格不占时间）。
- **搜空仍走 W20 的冷却链路**：全部揭开后按表级 `reset_seconds` 进入冷却并提示剩余时间；`/dn loot reset` 四种形态照旧。
- **删除 4 个搜索网络包**：`C2SSearchStartPacket` / `C2SSearchCancelPacket` / `S2CSearchProgressPacket` / `S2CLootRevealPacket`，以及客户端状态机 `ClientLootSearchState` 与它的 8 个单测。注册项 76 → **72**（C2S 42 + S2C 30），协议字符串仍 `dn6`。
- **验证**：`python build/check-javac.py` `FILES=433 EXIT=0`；`./gradlew runGameTestServer` **392 全绿**（`run/logs/latest.log:298`，2026-11-04）；`python build/w13-lang-check.py` **942/942** PASS；`./gradlew build` 成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,697,856 B）。版本号保持 `0.6.0Beta`。

## 0.6.0Beta（W20）战利品容器三问修复（打开为空 / reset 无记录 / reset 多形态）

- **「打开容器没有东西」是覆盖层门控 bug**（用户 m04977）：`DnContainerScreen.render` 原本要求 `ClientLootSearchState.hasAny()` 为真才画搜索覆盖层，而新开容器时服务端只补发「已揭示」格、没有历史就是 0 包 → 整块覆盖层不画，玩家只看到 54 个空槽位、没有任何「可以搜」的提示。改为只判 `containerMode()`。**W21 起该覆盖层已重写为「只对占位格压暗 + 一行提示」**。
- **`/dn loot reset` 提示「没有搜刮记录」**：`POSITION_IDS` 原来只以 `BlockPos` 为键，跨维度同坐标会共用同一个容器 UUID，而且 `resetAt` 收了 `level` 参数却完全没用。改为 `Map<PositionKey, UUID>`（`PositionKey = (维度, 坐标)`），`resetContainerAt` / `cooldownRemainingAt` 都真正接收 `Level`。
- **`/dn loot reset` 扩成四种形态**：`reset`（视线所指）/ `reset <坐标> [维度]` / `reset <角1> <角2> [维度]`（两角围成的盒内全部容器，角点顺序任意）/ `reset <维度>`（整维度）。批量结果用 `ResetReport(containers, removed)` 回报。
- **盒归一自己算**：`BlockPos` 在 1.20.1 没有 `min`/`max`（`javap` 核实），所以逐轴手写 `Math.min`/`Math.max` 再判断含边界。
- **验证**：`python build/check-javac.py` `FILES=439 EXIT=0`；`./gradlew runGameTestServer` **398 全绿**（`run/logs/latest.log:213`）；`python build/w13-lang-check.py` **942/942** PASS；`./gradlew build` 成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,707,595 B）。版本号保持 `0.6.0Beta`，协议仍 `dn6`。

## 0.6.0Beta（W19）Web 永不自动启动 / 大胆切割旧版 / 战利品表级三字段 / 第二配置页

- **Web 编辑器永不自动启动**：`web-editor.yml` 的 `enabled` 字段整体删除（不是改默认值），服务器启动后 Web 一定是关闭的，必须手动 `/dn web on`；`on|off` 只管本次运行、不写盘。旧的 `enabled:` 键读到只打一条废弃提示。
- **W1–W18 遗留彻底删除**（0.6.0 未发布，按用户要求「大胆切割」）：战利品旧触发枚举 `LootTrigger` 与 Web 的 `by_trigger` 校验、`LootService` 四个 `@Deprecated` 空壳、旧弹甲配置的一次性清理（`BallisticConfig` 退化为空壳但保留方法签名）、`PuzzleContainerBlockEntity` / `PuzzleContainerMenu` / `PuzzleContainerScreen` 三个死类与 `PUZZLE_CONTAINER_MENU` 别名、v1/v2/v3 战利品结构迁移、Web 战利品页的「高级 · 条件与旧版字段」折叠区。
- **战利品表级三字段（v4）**：`display_name`（容器标题，字面量）/ `reset_seconds`（搜空后冷却秒数，0 = 不冷却，上限 86400）/ `global`（冷却与已搜格全服共享）。三个都缺省时文件与旧 v4 字节等价（不想要新功能的人升级后零 diff）。搜空后按冷却提示剩余时间，`/dn loot reset` 可立刻清。
- **容器标题可配置**：没配 `display_name` 时显示「战利品容器」，**不再出现裸翻译键 `container.deltanexus.loot`**（这是用户截图的原始问题）。
- **`openmode` 补齐可发现性**：`/dn loot` 的 help 与 `info` 都列出 `open_mode`，`mode` 参数有 `direct|lock|decrypt` 补全，`/dn loot info` 还打印容器标题 / 冷却秒数 / 全服共享 / 当前冷却剩余。
- **游戏内第二配置页 `/dn config loot`**：表 id 下拉 + 容器标题 + 搜空后冷却 + 全服共享 + 保存/刷新；数据流「先请求后开界面」，写回 `C2SSetLootTableFieldsPacket`（OP2 校验、越界拒绝、写盘失败回滚）。**W19 UI 重做**：界面重画（补 `button`/`textField`/`closeButton` 三组主题、400×248 面板、标签与控件左对齐），并新增「掉落条目」页签——条目树逐行缩进展示，点行开二级 `Dialog` 编辑单节点，工具条可「新增集合 / 新增条目 / 删除选中 / 保存条目」，整棵写回 `C2SSetLootTableLootListPacket`。游戏内页仍不能新建表。
- **Web 战利品页瘦身**：318 字说明改两句面向使用的话，帮助抽屉重写为 5 条，表属性卡片新增三字段输入（默认值不写盘）。
- **验证**：`python build/check-javac.py` `FILES=439 EXIT=0`；`./gradlew runGameTestServer` **398 全绿**（`run/logs/latest.log`，2026-11-03）；`python build/w13-lang-check.py` **942/942** PASS；`./gradlew build` 成功（`build/libs/deltanexus-0.6.0Beta.jar` 3,707,595 B）。协议字符串仍 `dn6`，注册项 69 → 76（C2S 44 + S2C 32）。版本号保持 `0.6.0Beta`。（W21 后为 `FILES=433` / 392 全绿 / jar 3,697,856 B / 注册项 72，见下方 W21 段）

## 0.6.0Beta（W16）UI 前置库与游戏内配置页

- **接入 UI 前置库 ModularUI 3.3.1**（LGPL-3.0，**W18 起为必需前置**）：`compileOnly` 接 `libs/modularui-mc1.20.1-3.3.1-dev.jar`，`mods.toml` 声明 `mandatory=true` + `side="CLIENT"` + `versionRange="[3.3,)"` + `ordering=AFTER`；客户端缺库/版本过低直接启动失败，专用服务端与 GameTestServer 不需要装库。
- **首个游戏内配置页 `/dn config world`**：17 个世界功能开关可视化（B6 加第 17 位 `manufacture`）（按通用/搜打撤/爆破三段列出，组内顺序 = 网络位图位序），点击即时生效；改动走新的 C2S `SetWorldRule` 包，服务端校验权限后改 `world_rules.json` 并广播给所有客户端。
- **W19 第二个游戏内配置页 `/dn config loot`**：表 id 下拉 + 容器标题 + 搜空后冷却秒数 + 全服共享开关 + 保存/刷新，改的是 `tables.json` 的表级三字段；数据流是「先请求表清单、收到后再开界面」（`C2SLootConfigRequestPacket` → `S2CLootTablesPacket`），写回走 `C2SSetLootTableFieldsPacket`（OP2 校验、越界拒绝、写盘失败回滚）。**W19 UI 重做（m03567）**：两页签「表级字段 / 掉落条目」；条目页按表拉 `loot_list`（`C2SLootTableDetailRequestPacket` → `S2CLootTableDetailPacket`）、逐行缩进展示、点行开 `Dialog` 改单节点、工具条增删、整棵写回 `C2SSetLootTableLootListPacket`（服务端 `LootConfig.updateTableLootList` 逐层重建 + 写盘失败回滚）。游戏内页仍**不能新建表**。
- **协议 `dn5` → `dn6`**（W16 时 29 包 = C2S 15 + S2C 14；W19 UI 重做后 76 个注册项 = C2S 44 + S2C 32；**W21 删 4 个搜索包后 72 个 = C2S 42 + S2C 30**，协议字符串不变）：装了旧客户端的玩家会被版本校验挡在门外，需同版本。
- 世界规则仍可用 `/dn world list|set|reset` 指令改（未装库时是唯一入口）。

## 0.6.0Beta（W18）ModularUI 转必需前置 / 勾选框配色事故 / 0.6.0 清单

- **ModularUI 变成必需前置**：`mods.toml` 里 `modularui` 依赖改为 `mandatory=true` + `versionRange="[3.3,)"` + `side="CLIENT"`。**客户端装本模组时必须同时装 ModularUI 3.3.1**，缺库或版本低于 3.3 会直接启动失败并提示缺哪个依赖；专用服务端与 GameTestServer 不需要装库。世界规则仍可用 `/dn world list|set|reset` 指令改。
- **勾选框配色事故修复**：开着的勾选框原来是「金色填充 + 金色边框」整块纯金，`/dn config world` 里 16 行开关多开几个就连成一片黄色方块、数不清开了几个。现改为**暗金底 + 金色 1px 边框**（悬停只把填充提亮一档，边框仍金），既保留「金色 = 开」的语义又能数清。这条已写进 `AGENTS.md` §3 硬性约束（改色时必须断言填充色 ≠ 边框色）。
- **0.6.0Beta 到底改了什么**：新增 `docs/CHANGELOG-0.6.0.md`——按 W1–W18 批次列出的玩家可感知变化总表、「用户当时要求 vs 实际交付」对照、风险清单（协议从 dn1 升到 dn6、被删功能、被改语义的配置、已知未做项），以及 8 条需要用户逐项指认的地方。
- **参考文档库登记**：`AGENTS.md` §0.5 登记两份本地离线知识库（Forge 1.20.1 官方文档、ModularUI 3.3.1 API 索引），开发查 API 先查这两处。

## 0.6.0Beta（W17）游戏内配置页配色统一

- **配色统一到仓库色系**：新增 `client/modularui/DnModularTheme`，以 Java 侧注册 `dn` 主题（`IThemeApi.get().registerTheme`），颜色全部引用 `DnUiTheme` 常量（深色战术面板 + 1px 立体边 + 金色开关 + 冷灰滚动条），不再是库默认的原版灰按钮。
- **开关三态外观由界面显式传入**（开 / 关 / 悬停）：`ToggleButton` 的 state 背景优先级高于主题背景，不显式传就会退回库自带勾选框；分组之间加一条同色分隔线。
- 该主题对后续所有 ModularUI 配置页通用：新页面只需 `useTheme(DnModularTheme.THEME_ID)`。

## 0.6.0Beta（W15）HUD 重做与入口/页面拆分

- **HUD**：移除右上角天气/昼夜/维度与统一面板里的子弹行；子弹等级改为屏幕左侧中部小方框（只显示数字，持 TACZ 枪械才显示）；撤离点改为右侧独立纯文字面板（标题「撤离点」，每行点名/状态/倒计时，分页，无图标）；HUD 编辑器对应变 9 行。
- **入口拆分**：`M` 只打开搜打撤大厅；爆破大厅改用新按键 `key.dn.open_bomb_lobby`（默认未绑定），也可用 `/dn bomb` 打开；大厅内不再有页签。
- **撤离点队伍规则**：战局 JSON 新增 `team_extract_points`（如 `{"team-1":["extract_a"]}`），全局点对所有队伍开放、队伍点只追加；旧文件不改也兼容。
- **Web**：战局/爆破拆成两个独立导航页；每页顶部有提示条与「使用帮助」抽屉；战利品页改为表属性 + 条目摘要 + 高级字段收起；准入价值 64 位整数按十进制字符串保存。
- **修复**：大厅「价值区间」在战局未创建时恒为 0（改为读取战局定义的准入价值）。

## 0.6.0Beta（W14）体验与正确性优化

> 来源：用户要求「遍历 0.6.0 全部内容，从管理者/用户角度找可优化点」（m01425）。
> 详细清单见 `docs/PLAN-W14.md`，决策见 `docs/DECISIONS.md`（D-20~D-27），审计见 `docs/REVIEW-0.6.0.md`。

- **A 正确性**
  - **撤离点需求支持拉杆与按钮**：`requirement.mode = lever` 现在真正生效——`extract/ExtractLeverService` 每 tick 按 `point_group` 解析刷兵点位/点位组坐标，玩家右键拉杆或按钮（`Blocks.LEVER` / `#minecraft:buttons`，含原版 `LeverBlock`/`ButtonBlock`）即记录一次；满足 `need_all` 或 `need_count` 后本局永久开启该撤离点（关回去不回退），战局结束/重载清空进度。
  - **撤离点显示名改为字面量**：`display_name` 缺省 = id，旧 `match.extract.<id>` 键由 `ExtractNames.resolve` 回退为 id；`ExtractPoint.defaultJson` 不再写翻译键，HUD 两处统一走该解析（与战局名 W13 决策一致）。
  - **`/dn help` 重写**：`/dn help` 列出当前全部一级命令与用法，支持 `/dn help <模块>`（raid/bomb/loot/bullet/tool 等叶子）；不再出现已删除的 `/dn match`、`/dn spawner`、`/dn ballistic`、`/dn admin`。
  - **三个重载入口统一**：`server/DnReloadService.reloadAll()` 成为唯一实现；`/dn reload`、Web 顶栏「重载配置」、Web 保存后单模块重载全部委托它（模块：仓库/交易行/工作台/配方/升级树/权限/战局/撤离点/战利品/弹甲/子弹/世界规则/全局 lore 等），不再出现「Web 重载少 9 项」。
  - **权限配置自愈**：`permissions.json` 缺少新增权限类（`default_gear`/`default_match_play`/`default_match_admin`）时按工厂默认补全并写回。
  - **Web 编辑器默认关闭**：新建配置 `enabled: false`、只监听 `127.0.0.1:21003`（审计 A03）。
- **B 体验统一**
  - **术语统一**：战局 / 搜打撤 / 爆破 / 换弹 / 弹匣 / 标记棒 / 仓库 / 特勤处 / 安全箱 / 网格背包 / 指令；语言文件里旧词（压弹、摸金、对局、特殊工作台、保险箱、命令、格式背包…）全部替换。
  - **HUD 战局名显示字面量**（不再显示内部 id）、维度名用 `translatableWithFallback` 回退、请求多时不丢正文。
  - **键位默认全不绑定，仅 R 键（换弹/旋转物品）保留**；文档与提示统一说「未绑定，可自行设置」。
  - **大厅空列表提示**：明确「管理员在 Web 战局页把 enabled 打开后才会出现」，并保留刷新。
  - **标记棒分页 + tooltip**：创造模式新增 `deltanexus:tools` 页放 9 根棒；`/dn tool give` 支持全部 9 种 id；每根棒 tooltip 显示用途/当前状态（中英均走语言键）。

- **0.6.0Beta（W12/W13，当前）**：用户 14 项反馈闭环。
  - **刷兵并入战局**：删除 `/dn spawner` 与 Web 独立刷兵页；`RaidDefinition` 增 6 个 `spawner_*` 字段，`match/raid/RaidSpawnerSession`（纯调度）+ `RaidSpawnerDriver`（ServerTickEvent）按「开始后 N 秒 / 间隔」执行；刷兵点位/组数据层保留（炸弹安放点、标记棒复用）。
  - **入口/世界规则分系统**：`/dn raid …`（含 `/dn raid world`、`/dn raid extract`）、`/dn bomb …`（含 `/dn bomb world`）直接挂 `/dn` 根；`/dn world` 三组输出；Web 世界规则页三栏。
  - **InfiniVerse 动态维度**：`compat/infiniverse/InfiniverseBridge` 全反射软依赖 + `DynamicMatchWorldProvider`，开局 prepare / 传送取 level / 终局 release，失败回退固定维度；`match/global.json` 增 `world.*`。
  - **子弹按（弹种, 等级）**：`BulletConfig.tierFor(itemId,level)` 精确→物品默认等级→等级表；`bullets.json` 同等级可多条按 `items` 区分；逐发 `dn.BulletTier`+`dn.BulletAmmo`，弹匣 `dn.MagLevels`+`dn.MagAmmo`；R 轮盘/换弹按弹种+等级（旧按等级 API 保留）。
  - **战局名改字面量**：`display_name` 默认「示例战局/示例爆破」，旧 `match.*`/`*.name` 键回退 id；大厅列全部 enabled 定义（含未开始），修复「启用战局但大厅空」。
  - **清理**：电脑/保险箱方块资源与旧配置条目删除；旧弹甲配置 `ammo_tiers/armor_tiers/rules.json` 加载时自动删；战利品只服务绑定容器（旧四触发 no-op，无连锁/任意方块掉落）。
  - **辅助物品**：扩到 9 根标记棒（撤离点/战局出生点/C4 安放点/C4 拆包点/刷兵点/战利品试抽/价值查询/世界规则/传送），补齐全部界面语言键；压弹提示统一走动作栏；子弹等级 HUD 常驻。
  - **测试基线**：`runGameTestServer` **376** 个 GameTest 全绿（`build/w13-gametest5.log`，收尾复跑 `build/w13-gametest6.log`）；语言键 **850**（中英镜像）。
  - 版本号 `0.6.0Beta → 0.6.0Beta`。

  - **指令并入 `/dn`**：旧 `/dnmatch`、`/dnextract`、`/dnlock`、`/dndecrypt`、`/dnbomb` 全部迁移为 `/dn match|extract|lock|decrypt|bomb`（`DnClientCommands` 用 Brigadier 同名节点合并到 `/dn` 根）；服务端管理树改为 `/dn admin match|extract|bomb`；`/dn help` 覆盖全部新增子指令。
  - **TACZ 软依赖**：`compileOnly files(tacz_jar_path)`（`gradle.properties` 默认 `libs/tacz-1.20.1-1.1.8-hotfix.jar`，jar 不入库）；`mods.toml` 可选 AFTER 依赖；未装 TACZ 时 `compat/TaczRuntime` 关闭弹夹系统并回落 W6-A 弹甲结算（避免双结算）。
  - **子弹分级 / 混合弹夹 / 逐发等级**（`bullet` 包）：`BulletTier` / `BulletConfig` / `MagazineConfig` / `BulletAmmoNbt` / `AmmoPlan` / `BulletMath` / `BulletService`；等级与弹药 id 解耦，同一 ammo id 可带不同等级；弹匣逐发记录（`dn.MagLevels`）；伤害矩阵（同级/高低级/打肉体）+ 护甲耐久；`GunReloadEvent` 重排背包 + ServerTick 轮询换弹状态、`GunFireEvent` 预测本发等级、`EntityJoinLevelEvent` 标记弹丸、`EntityHurtByGunEvent.Pre.setBaseAmount` 接管伤害；**不写 Mixin**。
  - **弹夹 HUD / 切换 / 拖拽装填**：`BulletLevelHudOverlay`；`key.dn.cycle_bullet`（默认左 Alt）循环可用等级；背包光标子弹拖到枪上 = 装填一发（`C2SLoadBulletPacket`，服务端校验兼容性与容量）；`/dn bullet …`（OP2）管理 `magazines.json`。
  - **统一 HUD**：`client/hud` 整合战局头 / 撤离点分页 / 维度昼夜天气 / 子弹等级，四角锚点 + 偏移 + 宽度 + 元素开关 + 分页参数（`config/deltanexus/core/hud.json`）；**仅当战局阶段为 RUNNING（正式开局后）显示**；旧 HUD 自动让位（`unified=false` 回退）；`/dn hud` 打开编辑器。
  - **撤离点**：继续由战局定义 `extract_points[]` 绑定，服务端只在该战局 RUNNING 时下发状态，统一 HUD 仅此时显示（每个战局拥有自己的撤离点）。
  - **Web / JSON**：战局/撤离点/战利品/弹夹页改逐项结构化表单；移除独立物品价值页（价值改从物品 Lore 价格行解析并求和）；`JsonConfigWriter` 统一展开格式 + UTF-8 + 原子写盘；Web 支持两个弹夹 schema 的校验与热重载。
  - **协议 `dn4 → dn5`（28 包：C2S 14 + S2C 14）**：新增 C2S `SelectBulletLevel`/`LoadBullet`、S2C `BulletLevels`。
  - **W7 收尾**：战利品 v2 重写（PhatLoots 式集合/概率/嵌套）+ 方块 NBT 绑定与绑定器物品 + 电脑/保险箱改战利品方块；弹级子弹自动生成（创造页 `deltanexus:bullet_tiers` + `/dn bullet generate|give`）；世界功能开关扩 16 项并接线；Web 缓存头/自动打开首文件/窄屏导航修正 + 配置表单卡片跨行（修复输入框/按钮溢出卡片背景）；弹级子弹改用 TACZ 真实 `AmmoId` 弹种（每弹种 × 6 级）；新增物品创造页 `deltanexus:items`（W9 起只保留战利品绑定器）；中途加入接线修复；移除 `/dn container give`、`/dn lock`、`/dn decrypt` 指令入口与 `key.dn.open_safe_lock`/`key.dn.open_decrypt` 两个调试按键。**W9**：Web 五页语义化 + 战利品 v3（PhatLoots 语义 + 世界存档绑定）+ 四根配置辅助物品（`/dn tool`）+ 配色 WCAG AA；**W10**：单发压弹计时 + R 键短按/长按等级轮盘 + 原版弹药等级映射 + 护甲等级独立 NBT + 分级子弹 tooltip 配置；**W11**：换弹动画改客户端触发 + 分级伤害改倍率 + 无枪 R 不生效 + 辅助物品右键选择界面 + 物品 tooltip 统一模组渲染。
  - **测试基线（W7 时）**：`runGameTestServer` **314** 个 GameTest 全绿（W9 战利品 v3 12+11、W10 压弹/原版弹药/轮盘/护甲解绑 4 个新增）；语言键 **747**（中英镜像）。W13 起为 376 / 850，见顶部当前条目。
  - 版本号 `0.6.0Beta → 0.6.0Beta`。
- **0.6.0Beta**：保险箱密码锁 + 电脑解密（纯客户端验证版）。
  - **保险箱密码锁**：新增 5 列 × 6 条文字的滚动密码锁界面——每列文字带自上而下循环滚动，玩家在当前列正确文字压到金色锁定线时按「空格 / 回车 / 点击锁定按钮」固定该列，游标右移等待下一列，5 列全固定即开锁；按错只计失误 + 红闪，**不改变滚动相位**（保证判定可重放）。
  - **与手动开锁并行的自动解锁**：界面底部进度条是自动解锁计时（随时间增长，到点自行开锁，横幅改显示「保险箱已自动打开」），秒数由 `auto_unlock_seconds` 配置，`0` = 关闭。
  - **判定范围可调**：`hit_window_rows` = 判定窗口半宽（正确文字距锁定线超过它一律判 WRONG，调小则要求压得更准，`0.5` = 最宽松）、`perfect_tolerance_rows` = 判 PERFECT 的中心容差（自动夹到不超过窗口）；`/dnlock info` 会打印两个值。
  - **按错冷却可调**：`miss_cooldown_ms` = 按错后的冷却毫秒（默认 800，`0` = 不冷却）——冷却期间按键被吞（`LockBoard.press` 返回 `null`），按钮变灰并显示剩余秒数，冷却不计入失误、不改变相位。
  - 纯逻辑内核 `client/lock/LockBoard`（零 Minecraft 依赖，可在专用服务端 GameTest 里脱离渲染重放）：环形文字带、渲染插值外推、`PERFECT/GOOD/WRONG` 判定、`RUNNING/OPENED/FAILED` 相位、失误上限、确定性 `replay(seed)`。
  - 盘面来源 `LockPuzzleSource` 是**接服务端 S2C 同步包的接缝**；当前实现 `LocalLockPuzzleSource` 读 `config/deltanexus/lock_demo.json`（首次打开自动生成带注释的默认文件，读取失败回退默认盘面而非崩界面），`StaticLockPuzzleSource` 供命令临时覆盖。
  - 入口：新按键 `key.dn.open_safe_lock`（默认不绑定，已并入 `KeyBindings.checkConflicts` 冲突检查）+ 客户端命令 `/dnlock [reload|password <明文>|hint <none|active|all>|info]`（`RegisterClientCommandsEvent`，单人存档即可用）。
  - 界面 `client/gui/SafeLockScreen` 由 FlowGUI 可视化编辑器导出的 `JYH-export` 落地：主面板 330×211、文字底板 200×150、状态底板 90×150、50×50 方形按钮、底部 324×5 进度条，几何逐项对齐导出稿（对照表与导出物评审见 `.dnplan/G-flowgui-export-review.md`）；配色沿用**仓库界面的战术主题** `DnUiTheme`（完整色板与选用规则见 `HANDOVER.md` 第九节「客户端界面配色」）。状态面板只保留「已固定 / 失误 / 用时 / 自动解锁倒计时」，来源信息与提示模式行已按要求移除（提示模式仍可用 `/dnlock hint` 与 `info` 查看）；界面标题可在 `lock_demo.json` 的 `title` 字段里改，留空即用默认「保险箱 · 密码锁」，不做提示的列也不再画「?」占位。开锁/失败横幅与进度槽也已改用主题色（原先的纯黑实底与裸色值已消除），且底图与文字共用同一矩形。
  - 新增 GameTest `LockRegressionTests`（19 项：文字带窗口双射、开局必未解、压线命中/离线失误、全列开锁、失误上限、已固定列冻结、容差决定 PERFECT、工厂密码切列与补齐截断、可复现、配置夹取、盘面校验、速度与提示模式、advance 参数守卫、回绕与插值、replay 确定性、**按错冷却吞键、自动解锁到点开锁与关闭、判定窗口可调**）+ 结构文件 `lockregressiontests.empty.snbt`。
  - 新增中英语言键 `gui.dn.lock.*` 与 `msg.dn.lock.*` 及 `key.dn.open_safe_lock`（共 30 条，中英镜像；来源与命令反馈全部走翻译键，不留中文字面量）。
  - **电脑解密**（第二个 FlowGUI 导出稿 `XIAOB-export` 落地）：终端式界面——上方「加密数据」框显示一串**随机摩斯电码**（每次打开按新 seed 生成），左侧「摩斯对照表」列出 0-9 的标准摩斯码（两列 × 五行，当前目标位高亮），右侧数字小键盘（3×4，支持鼠标点击与主键盘 / 小键盘数字键），底部是与手动输入**并行**的自动破解进度条。
  - 玩法：按对照表把摩斯逐位解成数字输入，输满即破解；**输错只把已输入的位数清零**（不设冷却，`max_misses` 可设上限，超限锁定终端），因此重来成本很低。
  - 纯逻辑内核 `client/decrypt`（零 Minecraft 依赖）：`DecryptPuzzle`（密码 / 摩斯码表 / 自动破解毫秒 / 失误上限；构造时剥非数字、空回退 `0`、超长截断到 12 位）、`DecryptBoard`（`RUNNING/CRACKED/AUTO_CRACKED/FAILED` 相位、按对前进、按错清零、`CORRECT/COMPLETE/WRONG` 事件、自动破解进度与剩余毫秒）。
  - 盘面来源 `DecryptPuzzleSource` 同样是接服务端同步包的接缝；现役 `LocalDecryptPuzzleSource` 读 `config/deltanexus/decrypt_demo.json`（`title/digits/auto_crack_seconds/max_misses`，密码本身随机不落盘；首启生成默认文件，读取失败回退默认并 `LOGGER.warn`）。
  - 入口：新按键 `key.dn.open_decrypt`（默认不绑定，已并入 `KeyBindings.checkConflicts`）+ 客户端命令 `/dndecrypt [reload|password <数字>|info]`。
  - 界面 `client/gui/ComputerDecryptScreen` 几何对齐 `XIAOB-export`（主面板 330×220、左面板 200×180、右面板 100×180、底部 291×10 进度条），配色与仓库界面统一（`DnUiTheme`），未使用导出稿的 20×20 vanilla Button（会被拉伸），改为自绘键位。
  - 新增 GameTest `DecryptRegressionTests`（15 项：摩斯对照表完整性与标准值、摩斯分组、按对前进、按错清零、失误上限、结束后按键被吞、自动破解到点 / 关闭 / 守卫 / 单调性、目标位推进、随机密码可复现、配置位数生效、配置夹取、盘面校验）+ 结构文件 `decryptregressiontests.empty.snbt`。
  - 新增中英语言键 `gui.dn.decrypt.*` 与 `msg.dn.decrypt.*` 及 `key.dn.open_decrypt`（共 24 条，中英镜像）。
  - **0.6.0Beta 基座三件套（W1，为八大模块铺路）**：
    - **W1-A 配置分目录**：新增 `config/ConfigPaths` 作为配置路径唯一来源；`config/deltanexus/` 按模块分目录（`core/grid/warehouse/trade/match/extract/value/loot/ballistic/container`）；`migrateAll()` 把 9 个已知配置从旧扁平位置搬到新目录并把旧文件改名 `.legacy.bak`（新旧并存以新为准仅告警、搬不动回退旧路径、幂等）；新增 `ConfigPathTests`（8 个 GameTest）。
    - **W1-B 世界功能开关**：新增 `match/worldrule`（`WorldFeature` 16 项（W7 收尾 +BALLISTIC/BULLET/LOOT_SEARCH/CONTAINER）/ `DnWorldRules` 原生 GameRule `dnWorldRules` / `WorldRuleConfig` 读 `world_rules.json` / `WorldRuleService` 缓存与下发 / `WorldRuleCommand`）；指令 `/dn world list|set|reset`；`S2CWorldRulesPacket` 位图同步给客户端；新增 `WorldRuleTests`（8 个 GameTest）。
    - **W1-C/D 战局内核 + 战局大厅**：新增 `match/core`（`MatchType`/`MatchPhase`/`MatchTeam`/`MatchInstance`/`MatchManager` 注册表 + `tickAll`/`MatchQueue`/`MatchSummary`/`MatchDefinition`/`MatchWorldProvider`）、`client/match` + `client/gui/MatchLobbyScreen`、按键 `key.dn.open_match_lobby`（默认 `M`）、客户端命令 `/dnmatch [list|refresh]`；服务端 `ServerTickEvent` 驱动状态机；新增 `MatchCoreTests`（14 个 GameTest）。（W2 已接入真实战局：定义改在 `config/deltanexus/match/raids/<id>.json`，不再使用 `matches.json`）
    - **协议 `dn3 → dn4`**：新增 C2S MatchJoin/MatchLeave/MatchReady/MatchListQuery、S2C MatchList/MatchState/MatchJoinResult、S2C WorldRules；握手串固定 `dn4`。
    - **W2 摸金战局**：新增 `match/raid`（`RaidDefinition` / `RaidMatchInstance` / `SpawnAllocator` / `TeamAllocator` / `MatchHookRunner` / `DeathBoxProbe`+`DeathBoxPlacement`+`DeathBoxService`）、`match/core/MatchRegistry`（`config/deltanexus/match/raids/*.json` 唯一装载入口，缺失自动写 `example.json`，支持热重载）、`match/core/MatchGlobalConfig`（`match/global.json`）、`value/ItemValueConfig` + `value/ItemValueService`、`server/MatchCommand`（`/dn match` 管理树 + 留痕日志）、`match/core/MatchEvents`（入局传送 / 死亡盒 / 重生 / 登出 / 阶段钩子 / 终局回收）；客户端新增 `S2CMatchJoinResultPacket` 回执、`/dnmatch join|ready|leave`、`MatchHudOverlay`；加入/离开改为服务端权威判定（权限 / 阶段 / 满员 / 准入价值）。新增 42 个 GameTest（注册表 11 / 摸金 13 / 价值与死亡盒 18）。
    - **协议**：dn4 追加 S2C `MatchJoinResult`（加入结果回执）。
    - **W3 撤离点与结算**：新增 `extract` 包（`ExtractPoint`/`ExtractConfig`/`ExtractRequirement`/`ExtractTime`/`ExtractShape`/`ExtractRequirementChecker` + 运行时 `ExtractTimer`/`ExtractService`/`ExtractSettlement`）、`match/raid/RaidInventoryService`（进局快照 + NBT 计数差 + 入库绝不丢）、`server/ExtractCommand`（`/dn extract …`，OP4）；客户端 `client/extract/ClientExtractState`、`client/gui/ExtractHudOverlay`、`/dnextract`；准入价值升级为独立 `value/ValueCalculator`（含已装备容器递归、安全箱排除）+ `from_trade_price` 交易行价格折算 + `S2CMatchValuePacket`/`C2SMatchValueQueryPacket`/`ClientValueState`，大厅显示准入价值行。新增 39 个 GameTest（撤离点配置 12 / 撤离点运行时 12 / 准入价值计算 15）。
    - **W4 爆破战局**：新增 `match/bomb`（定义/装载/下包点位/回合机/经济/商店/物品/世界服务）、`server/BombCommand`、客户端 `client/bomb`（状态/命令）+ `BombHudOverlay`、5 个协议包；`/dnbomb`。
    - **W5 战利品与容器**：新增 `loot`（表/滚落/四触发服务/逐格搜索会话）+ 4 个协议包；`container`（配置/方块与方块实体/菜单/校验/会话）+ `client/container` 网络谜题源 + `PuzzleContainerScreen`、3 个协议包；`/dn loot`、`/dn container give`（W7 收尾起 `/dn container give` 已移除，电脑/保险箱改为战利品方块）。
    - **W6 弹甲 / DFS / Web / 权限**：新增 `ballistic`（分级/配置/服务/tooltip/命令）、`compat/DfsCompat`（体力条第 4 行 + 回合重置）；Web 编辑器 +6 页与 `/api/config/*`；权限 6→8 类（`match_play`/`match_admin`）、`/dn migrate config`。
    - **协议**：dn4 追加 C2S `BombBuy`/`BombPlant`/`BombDefuse`/`SearchStart`/`SearchCancel`/`PuzzleSolved` 与 S2C `BombState`/`BombShop`/`SearchProgress`/`LootReveal`/`PuzzleChallenge`/`PuzzleFail`（dn4 共 25 包：C2S 12 + S2C 13（0.6.0Beta 起 dn5 共 28 包：+ SelectBulletLevel/LoadBullet/BulletLevels））。
    - **测试基线**：`runGameTestServer` 303 个 GameTest 全绿（0.6.0Beta / W7 收尾实跑）（W4 新增 42 个、W5 新增 39 个、W6 新增 38 个）。
    - **结构模板**：新增 `matchregistrytests` / `raidmatchtests` / `valueanddeathboxtests` 的 `.empty.snbt`（`src/main/resources/data/deltanexus/structures/` 与 `run/gameteststructures/` 各一份）。
  - 版本号 `0.5.1Beta → 0.6.0Beta`。
- **0.5.1Beta**：修复与新增 23 项。
  - 界面内反馈：新增 `DnScreenFeedback` 标记接口 + `DnFeedbackPass` 重绘层（Mixin `GuiAccessor` 读取原版动作栏文本），修复动作栏提示被面板/覆盖层盖住的问题。
  - 价格 lore：改为**虚 lore**（客户端实时渲染，不改动物品 NBT）——服务端登录、`/dn reload` 时下发「价格开关 + 全局 lore 规则」快照（`SyncLoreRulesPacket`），客户端在任意 tooltip 绘制前按交易行现价实时追加价格行（关键字可配 `price_lore_keyword`，默认「价格」），原生 gamerule `dnPriceLore` 可整体关闭；仅装本 mod 的客户端可见。
  - 全局 lore：同样改为虚 lore——新增 `config/deltanexus/global_lore.json`（物品 ID + 匹配模式 + NBT 规格 → 追加说明行，支持 `§` 颜色，热加载），由客户端 tooltip 实时追加；新增用户可见入口 `/dn lore` 指令树与 Web 编辑器「全局 lore」页，规则变更后服务端即时重新下发，在线玩家无需重登。
  - 补全缺失材料：特勤处升级材料不足时，一键从交易行按下一级缺失量择优买入并放入仓库（仓库 / 安全箱两条路径）。
  - 交易行卖出支持已装备的胸挂 / 背包内部网格（新增 C2S 卖出来源 `3`/`4`，成交后按来源同步对应网格）。
  - 安全箱：放不下的大件拒绝落位且不清空光标（`msg.dn.safe.too_big`）；取出物品改为「容器优先」落点，最后才丢地。
  - 修复 >1×1 物品放安全箱后消失；修复安全箱 UI 滚动重叠快捷栏时拿错物品；安全箱补画数量/耐久装饰。
  - 类背景色指令调整：类名前移、物品 ID 可选（省略时用主手物品）。
  - Web 编辑器交易行商品按分类筛选/分组。
  - 格式化背包配置文件 `deltanexus-sizes.json` 迁入 `config/deltanexus/`。
  - 背包/胸挂容量上限提升为宽 9、高 12。
  - 修复背包/胸挂内容无法快捷出售。
  - 交易行库存上下限的「不限」哨兵由 `0` 改为 **`-1`**：上限默认 `-1`、下限默认 `0`，`stockMax ≥ 1` 才是真实回收上限，**`0` 已是非法值**（`/dn trade limits`、Web 编辑器与 `trade.json` 的 `stock_limits.max` 都拒绝 `0`）。旧文件里显式写下的 `stock_limits.max: 0`（旧语义 = 不限）在读入时**自动迁移为 `-1`**，无需手工改档；默认值不落盘。
  - 新增交易行**补货**体系（`/dn trade refill`，与 Web 交易行页「补货」区同源）：全局补货 `all [n]`（全部在售商品）、分类补货 `category <分类> [n]`、空货补货 `empty <on|off> [n] [间隔秒]`（库存为 `0` 时自动补）、定时补货 `timer <on|off> [n] [间隔秒]`（每间隔给在售商品补）。数量与间隔全部可配（`trade.json` 的 `refill_amount` / `empty_refill_*` / `timer_refill_*` 与 `/dn trade setting refill_amount`、`/dn trade refill status` 查看）；补货受各商品上限夹取（`-1` = 不限，已达上限跳过）、只作用于在售商品，批量补货一次性落盘（GameTest `refillRespectsStockMax` 覆盖）。
  - 仓库 ↔ 玩家快捷移动（Shift 点击）落点重整为「口袋 → 快捷栏 → 胸挂 → 背包 → 安全箱」，不再进副手/盔甲，并去掉「全有或全无」早退（修复源槽数量与服务端失同步）。
  - 网格写入口收紧：`isItemValid` 不再用「有空位」兜底，避免原版「先扣数量、写入被拒」吞物品。
  - 姿态镜像：网格条目姿态与物品 NBT 保持同步，修复 R 键「能转一次、转不回来」。
  - 类背景色支持透明度（`[R,G,B,A]` / `#RRGGBBAA`），网络同步改为固定 4 分量 RGBA。
  - mod 功能被禁用的玩家恢复原版背包可交互区域（不再只剩左上角 5 格口袋）。
  - 被屏蔽格里的滞留物品自动回收回快捷栏/口袋/装备（P16）。
  - 安全箱存储固定为 3×3 网格（解锁形状按行列排布），修复 >1×1 物品放入后消失。
  - 修复旧版 `ignore` 键被 NBT 模板自动迁移抵消：`match_keys` 里显式写过 `ignore` 时，`partial_nbt` 不再把 NBT 模板的顶层键迁成 `exact` 规则（此前 `{"nbt":"{Damage:0}","match_keys":{"Damage":"ignore"}}` 会退化为「Damage 必须等于 0」，与「旧 `ignore` = 该键不参与匹配」的口径相反）。
  - 内部重构：重复的面板/标题/按钮绘制、网格条目渲染、滚动条、颜色与命中判定、JSON 字段读取、网络包样板、权限门与动作栏反馈抽取为公共类（`DnPanelTheme` / `DnUiTheme` / `GearGridRender` / `GearOverlayClick` / `DnPacket` / `JsonReads` / `DnGate` / `ServerFeedback` / `HeldItem` / `SlotZones` 等）；删除 `grid/v2/GridInventory`、`GridOp`、`GridEntry` 三个过期克隆，几何推导统一收到 `grid/core/GridGeometry`；指令层收敛 `appendMaterials` / `materialOp` / `setAndSave` / `help` / `permLabel` / `mutate` / `editRecipe` / `quoteFor` / `executeBuy` / `buyCodeLabel` 等样板，并删除从未被任何配置采用的 `grid/config/JsonConfigFile`。新增代码请优先复用这些公共类；有意保留的重复点、两种 NBT 空值口径与「不要用 PowerShell 改写 .java（会写 BOM）」等约定见 `HANDOVER.md` 第十节第 20 条。
- **0.5.0Beta**：格子背包内核重写 + 装备物品化。
  - `GridStore` 成为格子容器唯一一等公民存储模型：只存锚点、占用现算、唯一写入口 `place/take/move/rotate/compact`，走「影子推演 → 不变式 → 守恒 → 提交或整体放弃」；`validate()` 任意时刻可判定。
  - 条目改为不可变 `GridEntry`；存档统一为 `GridNbt`，首次加载自动迁移旧平铺格式并保留 `.bak`。
  - `GridHandlerBridge` 重写并迁到 `grid/` 根，作为仓库/安全箱接线层。
  - 统一 NBT 标记 `GridMarker`：`{ DeltaNexus: { rot, gear } }`，历史键只读兼容且不再新写。
  - 装备物品化：胸挂 `rig` 默认 4x3，背包 `backpack` 默认 6x4，内容随物品 NBT 走；统一裁决入口 `GearService`。
  - 新增 `/dn gear set|remove|list|equip|unequip|open`。
  - 权限新增第 6 类 `gear`，六类型：仓库/工作台/特殊/安全箱/交易/装备；新增 `features` 硬开关。
  - Web 统一物品选择器；清理废弃物品；新增 Mixin。
  - 协议仍为 `dn3`。
- **0.4.2Beta**：工作量台倍率改为速度倍率；Web 编辑器全面重写与侧边栏导航；交易行价格求值优化；仓库行数上限 256。
- **0.4.1Beta**：Web 编辑器可用性大改：记住上次页签 + `Ctrl+K` 全局搜索；配方/交易列表分页与密度列；配方批量改参与一键复制；修复 `recipeBatch` NPE 等。
- **0.4.0Beta**：刷兵系统（零活动设计，仅供 `/dn spawner run` 按需刷一次）；`/dn spawner` 指令树；配置分层热加载。
- **0.3.0Beta**：格式背包内核重写，`grid` 拆成 `core` 与 `adapter`；菜单层统一点击重定向；占位物统一为容器索引、绝不落盘；仓库/安全箱禁止抽取或覆盖占位物；容器显式注册；渲染跳过隐藏槽；旋转标记改 `deltanexus.grid.rotated`；新增 7 个内核 GameTest。
- **0.2.1Beta**：出售交互修复。未选中物品时按钮显示「取消」；按钮按 18×18 槽位外框对齐；出售模式下物品完全冻结。
- **0.2.0Beta**：交易行（系统商店）；仓库界面卖出/回收（仓库 + 背包 + 安全箱）；货币默认计分板 `dn_money`；移除物品货币；`specified` 键规则与商品耐久度要求；死亡数据丢失修复；协议 `dn1 → dn2`；许可改为 MIT。
- **0.1.0Beta**：全面更名三角联结（DeltaNexus），modid `deltanexus`，指令 `/dn`，配置迁移至 `config/deltanexus/`；旧版存档与配置视为不兼容，首启自动生成默认配置。
- **旧项目名**：三角洲系统（DeltaForceSystem，modid `deltaforcesystem`），指令前缀 `/dfs`。
- **1.0.0Alpha~2.0.6Alpha**：仅为内部版本，现以 0.1.0Beta 版本为基准。

## 版本号纪律

- 任何文档、注释、提交信息、更新日志中的版本号，只能取自 `gradle.properties` 的 `mod_version`。
- 禁止按“功能模块数量”或“感觉规模”自行编号。
- 开发中的功能一律记在当前版本下，不得预写未来版本行。
- `dn1` / `dn2` / `dn3` 是网络协议版本，与模组版本号无关：
  - `dn1 → dn2` 在 0.2.0Beta；
  - `dn2 → dn3` 在 0.3.0Beta，覆盖出售模式包与网格布局包。
