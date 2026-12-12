# 0.6.0Beta 更新内容总账（截至 W22）

> 用途：回答「0.6.0 到底改了什么」。按批次列**玩家/管理员能感知的变化**，每条给可复核出处（行号）。
> 最近更新：2026-12-12（**B14-A 两个 DFS 开关**：禁用特勤处界面 / 无条件换角色）。**版本号自 B13-D 起去掉 `Beta` 后缀；B14-A 按「每次改代码末位 +1」升到 `0.6.2`**。
>
> 复核方式：`sed -n 'Np' <文件>`，例如 `sed -n '374p' README.md`。

## 0. 一句话总结

0.6.0Beta 不是一个「修 bug 的版本」，而是**一次玩法层的重建**：把 0.5.x 的「工具/配置集合」变成
「搜打撤 + 爆破两套战局玩法」——战局内核、摸金战局、爆破战局、撤离点、战利品、弹甲分级、
子弹分级、统一 HUD、Web 编辑器、游戏内配置页。**但这两套玩法最终只留下了一套**：子弹分级与弹甲在 B12-A 整块删除，爆破在 B13-A 整块删除，0.6.1 只有搜打撤。代价是**大量旧入口/旧配置/旧界面被删除或改语义**，
这也是「感觉变了很多、又不满意」的来源（见 §4 风险清单）。

## 1. 按批次总表

### W1–W6 基座批（无单条用户原话，为后续模块铺路）

子系统：config / worldrule / match / extract / value / bomb / loot / container / ballistic / compat / web / 权限

- 配置从平铺改为按模块分目录，旧文件自动改名 `.legacy.bak` 保留，管理员不用手搬（`HANDOVER.md:479`）
- 世界功能开关上线（先 12 项，W7 收尾扩到 16 项），管理员可按维度整体关掉某玩法（`HANDOVER.md:46`、`README.md:455`）
- 战局大厅出现：`M` 键打开，可加入/准备/离开，列表带准入价值（`README.md:456`）
- 摸金战局：加权出生点、撤离点、死亡盒（`README.md:458`）
- 物品价值与准入价值结算（背包/胸挂递归，安全箱排除）（`HANDOVER.md:46`）
- 撤离点与结算：区域形状 + 四类需求 + 倒计时（`README.md:460`）
- 爆破战局：下包/拆包/回合/经济/商店（`README.md:461`）
- 战利品四触发 + 逐格搜索动画（`README.md:462`；**W13 起四触发下线、W21 起搜索改为开箱自动逐格揭开**，见 §1 W21 段）
- 弹甲分级 + 穿透矩阵 + DFS 体力条 + Web 六页 + 权限 6→8 类（`README.md:463`）
- 协议 `dn3 → dn4`（`README.md:457`）

### W7 增补（无单条用户原话）

子系统：tool / bullet / hud / web / 协议

- 旧客户端指令（`/dnmatch`、`/dnextract`、`/dnlock`、`/dndecrypt`、`/dnbomb`）全部并入 `/dn` 一个根（`README.md:423`）
- TACZ 变可选软依赖，装上才有子弹分级/混合弹夹/逐发等级（`README.md:424`、`README.md:426`）
- HUD 合并成一套四角锚点可调的统一布局（`README.md:427`）
- Web 战局/撤离点/战利品/弹夹改逐项表单；**独立物品价值页被删**，价值改从物品 lore 解析（`README.md:429`）
- 协议 `dn4 → dn5`（`README.md:430`）

### W7 收尾（无单条用户原话）

子系统：loot / container / bullet / worldrule

- 战利品 v2 + 方块 NBT 绑定 + 绑定器物品：管理员能把战利品表绑到具体方块（`README.md:431`）
- 分级子弹从 TACZ 弹药索引自动生成，不用手填（`HANDOVER.md:48`）
- 世界开关 12→16 并真正接线（`README.md:455`）
- **保险箱密码锁与电脑解密的全部入口被移除**：`key.dn.open_safe_lock`、`key.dn.open_decrypt`、`/dn lock`、`/dn decrypt`、`/dn container give` 均不存在（`HANDOVER.md:498`、`HANDOVER.md:775`、`HANDOVER.md:430`）

### W9/W10（无单条用户原话）

子系统：web / loot / tool / bullet / 创造页

- Web 五页去 RAW 化：进页面直接是语义化表单，不再让管理员填 JSON（`HANDOVER.md:49`）
- 战利品 v3（PhatLoots 语义）：表级 `auto_loot`/`break_and_respawn`/`global`/条件、嵌套 `loot_list`（`HANDOVER.md:49`）
- 绑定改存世界存档 `SavedData`（`deltanexus_loot_links`），不写 config（`HANDOVER.md:776`）
- 新增 4 根配置标记棒 + `/dn tool` 指令（`HANDOVER.md:49`）
- 单发压弹计时；`R` 短按换弹、长按出等级轮盘（`HANDOVER.md:49`）
- 护甲等级独立 NBT `dn.ArmorTier`（`HANDOVER.md:49`）

### W11（无单条用户原话）

子系统：bullet / tooltip / tool

- 换弹动画恢复（此前「没有换弹动画」的根因是触发端在服务端）（`HANDOVER.md:50`）
- 子弹伤害从定值改倍率，旧配置字段自动 `/3`、`/20` 迁移（`HANDOVER.md:50`）
- tooltip 统一由客户端渲染，不再写进物品 NBT（`HANDOVER.md:50`）
- 手持辅助物品右键弹选择界面（`HANDOVER.md:50`）

### W12/W13 — 用户 m00001 十四项反馈闭环

子系统：bullet / hud / raid / bomb / worldrule / spawner / loot / tool / match / compat / config

- 子弹等级常驻 HUD，不用先进战局才看得到（#1）（`docs/PLAN-W13.md:17`）
- 搜打撤与爆破入口分开、世界规则也分开（#2/#8）（`docs/PLAN-W13.md:18`）
- 压弹提示统一到动作栏上方（同交易行/工作台观感）（#3）（`docs/PLAN-W13.md:19`）
- 接入 InfiniVerse 动态维度，开局建维度、结束释放，失败回退固定维度（#4）（`docs/PLAN-W13.md:20`）
- 刷兵并入战局，`/dn spawner` 与 Web 独立刷兵页被删，世界/时机改在战局 JSON 里配（#5）（`docs/PLAN-W13.md:21`、`HANDOVER.md:434`）
- 战利品只服务绑定容器，打任意方块不再掉（#6）（`docs/PLAN-W13.md:22`）
- 弹种×等级各自独立倍率，同等级不同弹种 `R` 键能区分（#7）（`docs/PLAN-W13.md:23`）
- 战局/爆破直接挂 `/dn` 根，不再塞在 admin 下（#8）（`docs/PLAN-W13.md:24`）
- 旧弹甲残留文件自动清理（#9）（`docs/PLAN-W13.md:25`）
- 电脑/保险箱方块资源与旧配置条目彻底删除（#10）（`docs/PLAN-W13.md:26`、`HANDOVER.md:467`）
- C4 安放点标记棒标题不再显示原始 key（#11）（`docs/PLAN-W13.md:27`）
- 标记棒扩到 9 根并补齐界面语言（#12）（`docs/PLAN-W13.md:28`、`README.md:419`）
- 战局名改字面量，不再显示翻译键（#13）（`docs/PLAN-W13.md:29`、`README.md:417`）
- 启用了战局但玩家界面看不到的问题修复（大厅列出全部 enabled 定义）（#14）（`docs/PLAN-W13.md:30`、`HANDOVER.md:781`）

### W14 — 用户 m01425「从管理者/用户双视角遍历 0.6.0」

子系统：extract / tool / hud / 指令 / server / web / permissions

- 撤离点拉杆和按钮真正生效（此前 `mode=lever` 的点位永远撤不掉），且本局开了不回退（`README.md:399`、`docs/PLAN-W14.md:25`）
- 撤离点名改字面量，旧翻译键回退成 id（`README.md:400`）
- `/dn help` 重写，裸 `/dn` 也给帮助，支持 `/dn help <模块>`（`README.md:401`）
- 三个重载入口统一成一套（`README.md:402`）
- `permissions.json` 缺项自动补齐，不用手改（`README.md:403`）
- Web 编辑器默认关闭且只监听 `127.0.0.1:21003`（`README.md:404`）
- 术语统一（战局/搜打撤/换弹/弹匣/标记棒/仓库/特勤处/安全箱/网格背包）（`README.md:406`）
- HUD 战局名显示字面量、维度名带回退（`README.md:407`）
- 键位默认全不绑定，只留 `R`（换弹/旋转物品）（`README.md:408`）
- 大厅空列表给出「去 Web 启用战局」的明确提示（`README.md:409`）
- 标记棒分到创造模式独立页，9 根各有 tooltip，`/dn tool give` 支持全部 9 种（`README.md:410`）

### W15 — 用户 m02081

子系统：hud / match / extract / web

- HUD 重做：删掉右上角天气/昼夜/维度与统一面板里的子弹行；子弹等级改成屏幕左侧中部小方框只显数字、持枪才显；撤离点改成右侧纯文字面板（照 `mtkv_evachud` 观感，无图标、分页）（`README.md:387`、`docs/PLAN-W15.md:8`）
- 入口彻底拆分：`M` 只开搜打撤大厅；爆破大厅换新键 `key.dn.open_bomb_lobby`（默认未绑定）；大厅删页签（`README.md:388`）
- 撤离点队伍规则：战局 JSON 新增 `team_extract_points`，队伍点只追加、全局点对所有人开放，旧文件不改也能用（`README.md:389`）
- Web 战局/爆破拆成两个独立导航页，每页顶部提示条 + 使用帮助抽屉，战利品页精简（`README.md:390`）
- 修复大厅价值区间在战局未创建时恒为 0（`README.md:391`）

### W16 — 用户 m00001「引入 UI 框架前置库…为后续配置游戏内可视化做准备」

子系统：modularui / config / worldrule / 协议

- 接入 ModularUI 3.3.1 作为前置库，首个游戏内配置页 `/dn config world`：16 个世界功能开关按通用/搜打撤/爆破三段可视化开关（`README.md:374`、`README.md:375`）
- 协议 `dn5 → dn6`，装旧客户端的玩家被版本校验挡住（`README.md:376`）

### W17 — 用户 m01452「有点太丑了吧，可以与当前仓库色系统一吗」

子系统：modularui / 主题

- 游戏内配置页配色统一到仓库色系（Java 侧注册 `dn` 主题）（`README.md:381`）
- 开关开/关/悬停三态外观明确（`README.md:382`）

### W18 — 用户 m02470

子系统：modularui / 构建 / 文档

- ModularUI 从软依赖转为**必需前置**（`mandatory=true` / `side="CLIENT"` / `[3.3,)`），客户端缺库在启动期即报缺失依赖（`src/main/resources/META-INF/mods.toml:92-104`）
- 勾选框配色事故修复：开态由「整块纯金」改为「暗金底 + 金色 1px 边框」，16 行开着不再连成一片黄（`client/modularui/DnModularTheme.java` 的 `TOGGLE_ON_BG` / `TOGGLE_ON_EDGE`）
- 登记两份外部参考文档库路径（`AGENTS.md` §0.5）
- 本文件：0.6.0Beta 更新内容归档（`docs/CHANGELOG-0.6.0.md`）

### W19 — 用户 m01413 七条反馈（Web 不自动启动 / 大胆切割 / 表级三字段 / 第二配置页）

子系统：loot / web / client-modularui / ballistic

- Web 编辑器**永不自动启动**：`web-editor.yml` 的 `enabled` 字段整体删除，`/dn web on|off` 只管本次进程
- W1–W18 六类遗留彻底删除（`LootTrigger` / 四个 `@Deprecated` 空壳 / 旧弹甲清理 / `PuzzleContainerBlockEntity`+`Menu`+`Screen` / v1-v3 战利品迁移 / Web 高级折叠区）
- 战利品表级三字段 `display_name` / `reset_seconds` / `global` + 容器标题三级回落（不再出现裸翻译键）
- `openmode` 可发现性补齐（help / info / Tab 补全 / `direct|lock|decrypt`）
- 游戏内第二配置页 `/dn config loot`（表级字段 + W19 UI 重做后新增「掉落条目」页签，条目树增删改）

### W20 — 用户 m04977「容器打开没有东西 / reset 没有记录 / reset 要多两种形态」

子系统：loot / client-gui

- 「打开容器没有东西」= 覆盖层门控 bug（`hasAny()` 恒 false 导致整块覆盖层不画），改为只判 `containerMode()`
- 「reset 没有搜刮记录」= `POSITION_IDS` 缺维度键 + `resetAt` 的 `level` 参数未使用；改为 `Map<PositionKey, UUID>`
- `/dn loot reset` 扩成四种形态：`reset` / `reset <pos> [world]` / `reset <pos> <pos2> [world]`（双角盒）/ `reset <world>`（整维度）

### W21 — 用户 m05640「搜刮我不是要这种，要和插件的效果一样」

子系统：loot / container / client-gui / grid

- 搜刮整体换成 PhatLoots 式：开箱整表掷一次 → 全铺「搜刮中」占位物 → 服务端按每格时长自动逐格换真物品 → **真物品留槽里玩家自己拿**（`src/main/java/com/deltanexus/system/loot/LootSearchService.java` 的 `beginLoot` / `tick`）
- 未揭开的格拿不走（`LootContainerMenu$LootSlot.mayPickup` 拦截）；关界面只是暂停，重开续上（`PAUSED`）
- 单格时长按物品「类」分级：`grid_classes.json` 新增 `search_seconds` 键（默认 `common 0.4 / rare 0.8 / epic 1.2 / legendary 1.8`）
- 删掉 4 个搜索网络包 + 客户端状态机 `ClientLootSearchState` 与其 8 个单测；注册项 76 → 72

### W22 — 用户 m06308「随机分布 / 搜过可开 / 不能被跳过 / 每人独立进度」+ m06309「类时长优先级可调」

子系统：loot / container / grid / server-command

- 战利品**随机铺格**：`LootService.prepare` 用 Fisher-Yates 洗牌后落位，不再从第 0 格顺序铺（`src/main/java/com/deltanexus/system/loot/LootService.java` 的 `shuffledSlots`）
- **搜完的容器仍可打开**：`beginLoot` 在 `SEARCHED` 非空时按 `LEFTOVERS` 快照摆回自己没拿走的东西（不重掷、不长回来）；`pause` / `finish` 都刷新快照
- **不能跳过搜索**：`pause` 不推进时间轴、`resume` 从当前时刻重排剩余格；反复开关箱子拿不到额外进度
- **每人独立进度**：`SEARCHED` / `PAUSED` / `LEFTOVERS` 三张表的键都是 `containerId|playerId`
- **类时长与默认时长优先级可调**：`grid_classes.json` 新增 `search_enabled`（缺省 true，类没配就回落兜底、不秒搜）与 `search_default_seconds`（缺省 0.5）
- **新指令 `/dn class search`**（与 `/dn grid class search` 等价）：`search` / `time <类> <秒>` / `clear <类>` / `default <秒>` / `on|off` / `help`；`/dn class list` 每类显示搜刮时长
- **冷却期也能回来取货**（用户 m07096「搜过的容器打不开，提示搜空等待冷却」）：冷却只拦「再搜一次」，容器里还有没拿走的剩货时照常打开；同时修掉 `containerIdOf` 把背包菜单绑到第一个容器 UUID、导致「一个箱子进冷却、别的箱子全打不开」的串号
- 新增 9 个 lang 键（942 → 951）；新增 3 个 GameTest 例（392 → 395）
### B2 — 门禁子系统（用户 m07644「开始 B2 门禁子系统」）

子系统：door（新建）/ client-gui / server-command / server-permission / match-core

- 新建 `door/` 包 14 个类：`DoorEntry` / `DoorCardDef` / `DoorWorldStore` / `DoorManager` / `DoorCards` / `KeyPackItem` / `KeyPackMenu` / `DoorItems` / `DoorMenus` / `DoorKeyPackService` / `DoorStateService` / `DoorEvents` / `DoorCommand`
- **受管门 = 坐标表**：`saves/<世界>/deltanexus/doors.json`，形状 `{"doors":{"<维度>|x,y,z":{dimension,x,y,z,cards,once_only}},"cards":{id:{display_name,kind,uses,item}}}`；未登记的门完全不受影响
- **三种卡**（永久 / 一次性 / 耐久）= 普通物品 + NBT `deltanexus.keycard.id` / `.uses`，**不注册独立物品**；一次性卡整组只消耗 1 个
- **钥匙包** `deltanexus:key_pack`（9 格容器、右键开、死亡不掉、战局内只读受第 9 权限位 `key_pack_edit` 约束，工厂默认 `false`）
- **6 级卡来源查找**：外层 `PERMANENT → ONCE → DURABLE`、内层 `钥匙包 → 背包`
- **门状态战局级共享**：`DoorStateService.OPENED: Map<战局id, Set<门键>>`，只存已开的门、只存内存，战局结束在 `MatchEvents` 清
- **新指令 `/dn door`**（OP2）：`list` / `add` / `remove` / `info` / `once` / `card list|set|remove|give` / `help`
- **不做**：重锁调度 / 临时解锁 / 自动关门（§7 非目标）
- **游戏内配置页 `/dn config door`**（用户 m08439「门禁系统的相关配置：指令+游戏内可视化呢？」）：与 `world` / `loot` 并列，两个页签（受管门 / 卡定义）；新增 `C2SDoorConfigRequestPacket` / `S2CDoorConfigPacket` / `C2SDoorEditPacket` / `ClientDoorConfigState` / `DoorConfigScreen`；注册项 72 → 75，语言键 980 → 1009
- 新增 29 个 lang 键（951 → 980）；新增 7 个 GameTest 例（398 → 405，新建 `DoorTests` + 结构模板 `doortests.empty.snbt` 两处）


### DFS — 改枪台兑换规则可配置（用户 m09508「降低1点可以提升2点，并且最多降低75%的，我需要把这些变成可以配置的，并且是热重载」+ m09514「还有兑换上下限…可以设置为-1，即无限」）

兼容：compat-dfs / client-gui / server-command / client-config / web

- **兑换比可配**：`exchange_gain`（默认 2 = 降低 1 点换 2 点），范围 0 ~ 1024；正步进始终 1 点/步
- **最多降低可配**：`sacrifice_percent`（默认 75），`-1` = 不额外限制、`-2` = 沿用原版公式
- **最多提升可配**：`improve_percent`（默认 `-2` = 沿用原版公式），可设百分比或 `-1` 不限制
- **五项物理硬上限不开放**：穿透目标数 / 多重射击个数 / 击退抗性 / 护甲穿透倍率 / 射速上限——放开会直接破坏玩法
- **四层入口**：JSON `config/deltanexus/dfs/dfs_workbench.json` + `/dn dfs workbench`（OP2）+ `/dn config dfs` 游戏内页 + Web「DFS 改枪台」页
- **热重载**：`/dn reload` 即生效，Mixin 每次注入读实时值
- **软依赖安全**：DFS 未装时两个 Mixin 用 `@Pseudo` + `require = 0` 静默跳过，配置页照常可开
- 新增 27 个 lang 键（1009 → 1036）；新增 12 个 GameTest 例（405 → 417，新建 `DfsWorkbenchTests` + 结构模板 `dfsworkbenchtests.empty.snbt` 两处）

### B3 — 战局内禁用权限九类（用户 m10087「总体验收通过，开始B3」）

子系统：match-core / server-gate / server-command / door / web

- **九类战局内禁用权限**：`warehouse` / `workbench` / `special` / `safe_box` / `trade` / `gear` / `match_play` / `match_admin` / `key_pack_edit`（与 `PermissionManager` 的九位同序同键）
- **出厂默认禁四类**：仓库 / 工作台 / 交易行 / 卡包编辑；其余六类默认允许
- **两层配置**：`match/global.json` 的 `match_permissions` 定全局默认（九键全量）；`match/raids/<id>.json` 的 `match_permissions` 只写要覆盖的位（`inherit` = 删这一位）。优先级 = 战局覆盖 → 全局 → 出厂
- **三层「与」关系**：玩家权限 × 世界功能开关 × 战局内禁用；战局规则只能收紧、不能放宽
- **新指令**：`/dn perm match list|set <类型> <allow|deny>|reset`（OP2，全局默认）、`/dn raid perm <战局id> list|set <类型> <allow|deny|inherit>|reset`（OP4，战局覆盖）；改完即时生效，无需重载
- **提示独立**：战局内被禁用发 `msg.dn.perm.match_denied`（「战局内该功能已被禁用」），不与「权限不足」混用
- **钥匙包救场**：管理员在 `permissions.json` 给某人 `key_pack_edit=true`，即可在战局内改钥匙包，不必改战局规则
- **Web 新页「战局·全局」**：编辑 `match/global.json` 的四组规则 + 九类战局禁用权限，含出厂默认提示
- **顺手修的两处 B2 遗留**：`/dn perm` 打印第 9 类权限时 `ArrayIndexOutOfBoundsException`（`PERM_LABELS` 只有 8 项）；`/dn door` 的卡 id / 卡种类没有 Tab 补全、`msg.dn.help.door` 文案有多余空行与配色不一致
- 新增 25 个 lang 键（1036 → 1060）；新增 7 个 GameTest 例（417 → 424，新建 `MatchPermissionTests` + 结构模板 `matchpermissiontests.empty.snbt` 两处）；**未新增网络包**（注册项仍 80），协议仍 `dn6`

### B4 — 出生点三策略（用户 m11168「开B4吧，我到时候再和B4一起验收」）

- **三条策略可选**：`match/raids/<id>.json` 新增 `spawn_strategy` —— `random`（缺省，旧的按 `weight` 加权随机）/ `sequential`（按 `spawns` 列表顺序，第 n 个进局的玩家拿第 n 个点，越界回绕）/ `team`（同队共用一处，整队从同一个点出，队伍之间按队号错开）。
- **不写这个键 = 行为完全不变**：缺省 `random`，老配置文件不需要改任何东西。
- **三种入口都能改**：手写 JSON / `/dn raid edit <战局id> spawn_strategy <random|sequential|team>` / Web 战局页「出生点分配策略」下拉。
- **`/dn raid info` 多一行**：显示当前策略的 id 与中文说明。
- **非法值三重拦截**：`SpawnStrategy.byId` 未知返回 null → `RaidDefinition.fromJson` 回落 `random`（不让整份定义解析失败）→ Web 校验器在写盘前报错（否则静默回落，管理员以为生效了）。指令侧只接受规范 id，写盘不会留 `ORDER` 这种别名。
- **`SpawnPoint` 结构没动**：出生点仍然是 `x/y/z/yaw/pitch/weight` 六个字段，队伍共用靠「同队算出同一下标」实现。
- **回归**：新增 `SpawnStrategyTests` 4 例（顺序 / 随机确定性 / 队伍共用 / 定义往返），全量 GameTest 424 → **428** 全绿；`RaidMatchTests` 里 4 处按旧三参 `pick` 调用的断言语义不变。
- **未做**：没有游戏内配置页（战局页整体还在 Web）；`/dn raid edit` 的 `field` 段仍无 Tab 补全。

### B5 — 撤离点激活组自带坐标 + 刷兵独立入口（用户 m10729「开B5B6」）

- **撤离点自带拉闸坐标**：`requirement.levers.points` 列表（name / x / y / z / radius / enabled），与刷兵系统解耦——**自带坐标优先，没配才回落旧的 `point_group`（刷兵点位组，老配置兼容）**。删掉了「点位组必须非空」的旧早退，自带坐标配好就能用。
- **新指令 `/dn raid extract lever <id>`**（OP4）：`list` / `add <name> [x y z]`（不传坐标取视线所指方块；同名覆盖并沿用旧半径/启停）/ `remove <name>` / `radius <name> <半径>` / `enable|disable <name>` / `clear`；`id` 与 `name` 都有 Tab 补全。
- **刷兵独立入口恢复**（决策：只恢复运行入口）：`/dn spawner help|list [pattern]|info <name>|run <name>|dry-run <name>|log [level]`（OP2）；刷兵仍可由战局 JSON 的 `spawner_*` 字段调度，配置编辑仍走 Web 战局页 / 标记棒 / 直接改文件。
- **需求摘要**：自带坐标时用新键 `msg.dn.extract.need.levers.points`（点位总数 / needAll / needCount），老 `msg.dn.extract.need.levers` 路径保留。
- **Web**：撤离点表单 `requirement.levers` 卡片新增 `points` 子列表（Web 校验器已同步）。
- **lang**：zh/en 1064 → **1088**（+24 键）；`msg.dn.help.raid` 补 `extract lever` 一行。
- **回归**：新增 `ExtractLeverTests` 4 例（JSON 往返 / 目标过滤 / 半径匹配 / 摘要键），全量 GameTest 428 → **432** 全绿；`ExtractLeverProgress` / `ExtractRequirementChecker.levers` 判定未动。
- **未做**：没有游戏内配置页（撤离点整体还在 Web，归 B6 骨架批次）。

### B6 — 世界规则第 17 位 + 十一处接线 + 工具棒分组 + Web 门禁页（用户 m11649「开B6」）

> 含一处补漏（2026-11-16 11:01）：第 17 位 `manufacture` 最初只挂在 `ManufacturingService#openManufacture` 上，而那个方法全仓没有调用者（真实入口 `startTask` 只判功能总开关）→ 「单独关制造」并未生效。已改在 `startTask` 拦 `DnGate.Feature.MANUFACTURE`：关制造时界面仍可浏览、**点「开始制造」被拒**。

- **制造有了自己的开关**：`WorldFeature` 末尾追加 `manufacture`（第 17 位）。以前关掉「工作台」会连制造一起关，想单独关制造又关不掉——现在两件事分开。`/dn config world` 自动多一行。
- **十一个「关了没效果」的开关全部接线**：仓库 / 工作台 / 特勤处 / 安全箱 / 胸挂背包（这五个原本只走 `DnGate` 的玩家权限，世界规则位是死的）+ 制造 + 全局 lore + 网格背包 + 搜打撤 + 爆破 + 撤离点。**在某个维度关掉之后，那个维度里真的用不了了**，提示是「该功能在当前维度已被世界规则关闭」。
- **关网格背包连背包一起回原版**：这是维度级决定，不是按容器挑。
- **关撤离点，拉闸也一起拦**：否则还能靠拉闸把撤离需求推到「已满足」，等于半个后门。
- **标记棒按场景分组**：九根棒现在分四组——搜打撤（撤离点 / 战局出生点 / 刷兵点）、战利品（掉落 / 价值）、爆破（安放 / 拆弹）、世界（世界规则 / 传送）。**物品 id 一个没改**，旧存档里的棒照常能用；创造页按组排序，tooltip 第一行显示分组。
- **Web 编辑器新增「门禁」页**：门列表（维度 + 坐标 + 认哪些卡 + 是否一次性）+ 卡定义（id / 显示名 / 种类 / 耐久 / 外壳物品），带完整校验。**注意 `doors.json` 存在世界存档里**（`saves/<世界>/deltanexus/`），所以服务端没起来时这一页读不到，会明确提示。
- **顺带做的两件 UI 优化**（同一条反馈）：① 删掉容器界面底部「正在搜刮：被压暗的格子会自动揭开」那行字——压暗本身已经是提示；② **页签配色反转**：以前当前页是灰的、非当前页是金的，现在当前页金底、非当前页深灰。
- **`/dn config` 补一句引导**：游戏内 / Web / 指令 / 文件 四条路都能改同一份配置，改完都是热重载生效。
- **没有新增网络包**：世界规则接线全在既有包与既有服务类里，Web 门禁页走既有 `/api/config/*` 通道，协议仍 `dn6`、注册项仍 80。
- **lang**：净增 7 条、删 1 条（`gui.dn.loot.hint`），总数 1088 → **1095**。**GameTest**：新增 `B6WorldWiringTests` 7 例，基线 432 → **439**。

### B7 — 游戏内通用配置编辑器（schema 驱动，18 页覆盖率 100%）（用户 m02161「实现游戏内可视化UI配置，要求：覆盖95%以上的配置」）

- **游戏内现在能改全部 18 类配置**：`/dn config edit <页> [文件]` 打开通用编辑器。18 页 = 搜打撤战局 / 爆破战局 / 战局·全局 / 撤离点 / 战利品 / 世界规则 / 物品价值 / 弹甲分级 / 弹夹 / 解谜容器 / 交易行 / 网格分类 / 升级树 / 全局 lore / 安全箱限制 / DFS 改枪台 / 物品尺寸 / 工作台。**以前只有 4 页（世界规则 / 战利品 / 门禁 / DFS）**，战局、撤离点、弹甲这些都得开浏览器。
- **界面是「照配置画」的，不是写死的**：服务端把当前文件内容 + 字段结构一起下发，客户端用一套通用渲染器画——布尔是开关、数字和文本是输入框、枚举点一下循环、对象是折叠分组、数组和字典能逐项增删。**以后加配置项不用再写界面**。
- **改坏了存不进去**：保存时服务端拿每个模块自己的解析器跑一遍往返校验，不通过就拒写盘并把错误显示在界面底部，不会留下一个半坏的配置文件。
- **只提交你改过的东西**：保存只发与打开时不同的字段，服务端再按 schema 白名单过滤一次——界面上看不见的字段永远发不出去，被改过的客户端也没法往文件里塞别的键。
- **字段名有中文了**：216 个通用字段名（`display_name` / `duration_seconds` / `warmup_seconds` …）做了统一翻译，同一个字段名在 18 页里只写一次；schema 没给的标签会回退到字段名，再没有就显示原始键名——**不会出现裸键**。
- **顺带修掉两个真 bug**：① `trade` 页原本指向 `config/deltanexus/trade/` 子目录，而真实文件在根下（`trade.json`），离线报告一直读不到；② `worldrules` 页原本按「通用 / 搜打撤 / 爆破」分组，但 `WorldSystem.BOTH` 的语义让每个功能都同时属于三组，结果**一个开关都显示不出来**——现在改成平铺 17 位。
- **覆盖率是可验证的**：新建了离线报告工具（`build/CfgCoverageReport.java` + `build/b7-coverage-report.py`），按真实配置文件算每页覆盖率，当前 **18 页全 100%，总计 463/463**。GameTest 里也有一条用例守着「任何一页掉到 95% 以下就红」。
- **lang**：+255 条（`cfg.field.*` 216 + `msg.dn.config.page.*` 36 + 编辑页文案 3），总数 1095 → **1350**。**GameTest**：新增 `B7ConfigSchemaTests` 6 例，基线 439 → **445**。**网络包**：+4 个（`C2SCfgRequestPacket` / `S2CCfgSchemaPacket` / `C2SCfgEditPacket` / `C2SCfgArrayPacket`），注册项 80 → **84**，协议仍 `dn6`。
- **已知限制**：自由结构（`puzzle.containers.<方块>.puzzle` 的电脑/保险箱参数、`world_rules.json` 的 `by_dimension` 覆盖表）在游戏内只显示为只读提示，要改还得点 Web 页；多文件页（战局 / 爆破）靠点标题循环切文件，还没有下拉列表。
- **界面迁移取消**：B7 原计划的第四项「自有容器界面迁 ModularUI」经用户拍板取消（决策 D-48）。取证结论：ModularUI 的真槽位只能进 `ModularContainerMenu`，而它禁止 Forge `openMenu` 打开、必须走 `UIFactory`；仓库 / 装备 / 钥匙包迁过去等于重写容器子系统（滚动视口 / 出售模式 / Shift 分组全废）。纯客户端 7 个界面（工作台 / 制造台 / 交易行 / 特勤处 / 大厅 / 安全锁 / 电脑解密）虽可低风险迁移，用户选择一并放弃。**代码一行未改。**

### B8 — 入口改造：终端总览 GUI + 指令树 4 顶层 + 引导教程 + 撤离点 HUD 方向/距离（用户 m03783「都改成游戏内UI了，怎么入口还是要指令」+ m03784「还有添加引导教程，以及HUD辅助/增强系统等」）

- **一个键打开所有入口**：默认键 **P**（可在 `选项 -> 控制 -> 三角联结` 改）打开「终端总览」，一屏三段 14 个按钮——**功能**（仓库 / 工作台 / 特勤处 / 交易行 / 搜打撤大厅 / 爆破大厅）、**配置**（世界规则 / 战利品 / 门禁 / DFS / 通用编辑器）、**辅助**（HUD 编辑器 / 引导教程 / 按键设置）。`/dn` 裸指令效果相同。**以前这些功能一个默认键都没有，只能背指令。**
- **`/dn` 下从「30 个顶层指令」收成 4 个入口**：`/dn`（开终端）、`/dn admin`（管理指令统一入口，29 个子指令镜像）、`/dn config`（配置页）、`/dn help`（帮助）。旧路径**全部保留可用**——`/dn raid ...`、`/dn loot ...` 这些照旧能敲，只是不再出现在 help 总览里。
- **`/dn admin` 是镜像不是复制**：它把 `open` / `raid` / `bomb` / `loot` / `door` / `dfs` / `perm` / `reload` / `export` 等 29 个子指令用 Brigadier `redirect` 指回真实节点，**改一处两边同时生效**；**权限也不绕过**——`/dn admin reload` 仍然要 OP4，`/dn admin raid` 仍然要 OP2。
- **首次进配置编辑器会自动播 7 步引导**：讲清「终端在哪 / 编辑器是什么 / 18 页怎么选 / 多文件页怎么切 / 四类控件怎么改 / 数组和字典怎么增删 / 保存与热重载」。可**跳过**、可**重来**（终端 → 辅助 → 引导教程），按 Esc 等同跳过——不会把玩家困住。
- **撤离点 HUD 有方向了**：右侧列表每一行现在是「**方向箭头** → 点位名 → **距离** → 状态」。箭头按你的朝向每 45° 一档共 8 向；距离 <1 显示「就在这」，≥1000 显示 `1.2k` 这种缩写；**跨维度不指引方向**，距离显示「其他维度」。
- **HUD 编辑器多了两个开关**：「撤离点方向箭头」「撤离点距离」，默认都开——不喜欢增强信息的可以关回纯列表。
- **lang**：+46 条（`key.dn.open_terminal` 1 + `gui.dn.terminal.*` 19 + `gui.dn.tutorial.*` 20 + `msg.dn.help.admin` 1 + `gui.dn.extract.here` / `other_dimension` 2 + `gui.dn.hud.extract_arrow` / `extract_distance` 2 + 重写 `msg.dn.help`），总数 1350 → **1396**。**GameTest**：新增 4 例（`extract_center_of_shapes` / `extract_states_packet_round_trips_coordinates` / `extract_client_distance_and_bearing` / `extract_hud_config_exposes_arrow_and_distance`），基线 445 → **449**。**网络包**：**+0**（扩的是既有 `S2CExtractionStatesPacket` 的字段），注册项仍 **84**，协议仍 `dn6`。
- **已知限制**：旧顶层指令摘不掉（Brigadier 的 `CommandNode.children` 是 private final Map，无 remove API），所以 Tab 补全里仍会出现旧名字——用户 m02243 选的就是「保留但隐藏」；`/dn admin` 不能给镜像单独改权限（这是 `redirect` 的代价，也正是要的）；引导教程只讲配置编辑器，没覆盖战局/撤离点/门禁这些具体玩法。

### B10 — 配置编辑器修复 + 终端改版为配置中心（用户 m04939 截图 + m04941）

- **修掉一个「功能整个不可用」级别的 bug**：多文件配置页（`raid` / `bomb`）的通用配置编辑器**此前 100% 打不开**——点进去只有标题、两个按钮、一句「正在读取…」，底部一行「收到的快照不是当前页（raid），请重试」，字段一个都不显示。根因是服务端对空 `fileId` 回填了该页第一个文件名（`example`），客户端仍拿空串去比对，永远不相等 → 永远不 `applySnapshot()`。修好后保存也一并正常（此前多文件页保存会报「配置文件路径不合法」）。
- **终端不再放功能入口，改成配置中心**：删掉「功能」段（仓库 / 工作台 / 特勤处 / 交易行 / 搜打撤 / 爆破 6 项），把 **18 个配置页按场景铺成三组**——战局（搜打撤 / 爆破 / 战局·全局 / 撤离点）、物品与数值（战利品 / 物品价值 / 弹甲分级 / 弹夹 / 解谜容器 / 交易行 / 网格分类 / 升级树 / 物品尺寸）、系统（世界规则 / 全局 lore / 安全箱限制 / DFS 改枪台 / 工作台 / 门禁），加辅助 3 项（HUD 编辑器 / 引导教程 / 按键设置），共 **4 组 22 项**。功能入口仍可从 `/dn admin open` 与各自按键到达。
- **删掉界面上的操作提示小字**：终端底栏「点击进入 · P 键随时打开 · Esc 关闭」整句移除。
- **创造页命名核对**：三页早已统一为「三角联结：物品」/「三角联结：标记棒」/「三角联结：分级弹药」，用户看到的不一致来自旧客户端缓存；实际删掉零引用的死键 `itemGroup.deltanexus`（= 「三角联结」）。
- **lang**：净减 12 条（删 15 个终端旧键 + 死键，新增 3 个分组键），1396 → **1384**。**GameTest**：新增 1 例（`emptyFileIdMeansServerPicks`），基线 449 → **450**。**网络包**：+0，注册项仍 **84**，协议仍 `dn6`。

### B10b — 配置编辑器三缺陷修复 + 搜打撤完整配置教程（用户 m05318）

- **修掉一个「静默丢数据」级别的 bug**：战局的 `hooks.*`（进局/开局/撤离/阵亡/结束五个时机的指令钩子）在配置编辑器里被当成单行文本渲染，而文件里实际是**字符串数组**。玩家在编辑器里一改，整个数组就被替换成一个字符串，保存后 `stringList` 读到非数组直接返回空表——**所有钩子命令消失，且没有任何报错**（往返校验也查不出来）。现已改成数组控件，与「爆破战局」页一致。
- **补齐游戏内编辑器的刷兵配置**：战局 JSON 里 `spawner_enabled` / `spawner_world` / `spawner_start_seconds` / `spawner_interval_seconds` / `spawner_groups` / `spawner_max_alive` 六个扁平字段与 `team_extract_points`（队伍专属撤离点）此前**完全不在编辑器里**——游戏内改不了刷兵，只有 Web 编辑器能改。现已补齐，两边能力对齐。
- **修掉「所有标量数组/字典值改不动」的 bug**：编辑器在重挂子字段路径时把「数组元素」「字典值」这类路径多拼了一层（`extract_points[0]` 变成 `extract_points[0].extract_points[0]`），导致**撤离点列表、刷兵点位组、物品价值表的 `by_id` / `by_tag`、弹夹的 `ammo_ids` / `tags`、lore、合成材料**等所有标量列表的取值都读不出来、写入会新建无效键。已修。
- **新增 `docs/GUIDE-RAID-CONFIG.md`（搜打撤完整配置教程，1404 行）**：12 个系统的必配/建议/可选分档、逐系统字段详解（含「人数是算出来的」「排队等待其实是准备时长」「撤离结算的固定七步」这类容易配错的地方）、从零建「废弃工厂」的完整实操（建战局 → 打出生点 → 建双撤离点 → 挂到战局 → 配战利品 → 配价值 → 接刷兵 → 接钩子 → 开）、30 条自检清单、25 行排错表、字段速查附录。
- **lang**：1403 条（+19）。**GameTest**：新增 3 例（`rebasePathHandlesScalarAndObjectElements` / `raidHooksAreListsNotText` / `raidSchemaCoversEveryWrittenKey`），基线 450 → **453**。**网络包**：+0，注册项仍 **84**，协议仍 `dn6`。

### B10c — 「加入」死锁修复 + 创造页合并为单页（用户 m06735 / m06737 / m06802）

- **点「加入」进不去，修好了**：以前只有「战局已经在跑」时才能加入，而战局要开跑又必须先有人加入并点准备——单人永远卡在门外。现在**未开始的战局直接可加入**（点加入若还没开局，服务端自动开一局），进局后再点「准备」开始；进行中的战局仍受 `mid_join` 时间窗约束（默认开局后 5 分钟），已结束的不行。
- **大厅里那些「从没启动过」的战局不再是死条目**：以前列出全部定义，点进去必然「战局不存在」；现在点加入会自动开局。
- **`enabled=false` 的战局玩家点不进去**：管理员明确关掉的战局不会被「点加入」绕过去；管理指令 `/dn raid start` 仍可手动强开（这条能力保留）。
- **创造页合并**：原来「三角联结：物品」只有绑定器一个东西、九根标记棒在另一个「三角联结：标记棒」页；现在合成一页 **「三角联结：辅助工具」**（en「DeltaNexus: Utility Tools」），顺序 = 绑定器 → 搜打撤 3 根 → 战利品 2 根 → 爆破 2 根 → 世界 2 根。
- **数字**：GameTest 453 → **454**（+`b10cNotStartedDefinitionIsJoinable`）、语言键 1403 → **1402**（删 `itemGroup.deltanexus.tools`）、jar 4,033,869 B / 1534 条目；协议仍 `dn6`，注册项仍 84。

### B10d — 大厅人数刷新 + 加入不立刻传送（用户 m06261）

- **大厅人数不再停在 0/16**：加入 / 准备 / 离开三个动作成功后，服务端主动把列表推给**所有有权限的玩家**（`S2CMatchListPacket.broadcast`）；界面另加每 2 秒的低频兜底补拉。之前只回单人状态包，列表数据一直停在打开那一刻。
- **加入后不再立刻传送**：未开局（IDLE / QUEUED / PREPARING）时留在原地，等整场进入 RUNNING 的那一刻由服务端**统一送进战场**；只有「RUNNING 中途加入」才立刻送（否则中途加入的人站在大厅打不到人）。爆破局同理由。
- **提示文案**：未开局时提示「已加入战局 X，等待开局后统一传送」（新增 `msg.dn.match.join.waiting` / `msg.dn.bomb.join.waiting`），不再无条件说「已传送至本队出生点」。
- **不变的部分**：背包快照与 `hooks.on_join` 仍在加入那一刻执行——它们描述「这个人进局了」，与「人放在哪」无关。
- 数字：lang 1402 → **1404**（+2）/ GameTest 454 → **455**（+`b10dTeleportOnlyOnRunning`）/ 网络包 +0，注册项仍 84 / 协议仍 `dn6`。

### B10g — 配置编辑器读错文件：路径少拼了一层子目录（用户 m07844）

- **用户原话**：「你这还是有问题呀,我用网页端填才行」。截图里标题已经是「搜打撤战局 [factory]」（B10f 的选择生效了），但所有标量带「（未设置）」、`出生点 (0 项)`，只有 `可用撤离点 (1 项) [extract_1]` 有值。
- **根因**：`CfgSchemaProvider.resolve` 把 `schema.file()` 的 `"raids/"` / `"bomb/"` 当成「这页是不是多文件」的布尔标记，拼路径时把前缀扔了 —— `base.resolve(id + ".json")` 而不是 `base.resolve(file).resolve(id + ".json")`。`raid` 页读写 `match/factory.json`，真文件在 `match/raids/factory.json`。
- **磁盘物证**：用户机器 `config/deltanexus/match/factory.json` 47 字节、内容恰好 `{"extract_points": ["extract_1"]}`（mtime 19:08，正是那次保存）；`match/raids/factory.json` 1571 字节完整配置。截图与那 47 字节逐字吻合 —— **是编辑器自己写错了路径**，不是玩家手滑。
- **连带症状**：`listFileIds` 也用 `match/` 而不是 `match/raids/`，只列出那一个错位文件 → `needsFileChoice` 为 false → 工具栏连「选文件」按钮都不画（截图里确实没有）。
- **修法**：`resolve` 拼上子目录；抽 `resolveFileDir(schema)` 让列目录与拼路径共用同一目录；新增 `effectiveFileId(pageId, fileId)` 统一「空 = 用第一个」的语义（`resolve` / `C2SCfgRequestPacket` / `C2SCfgEditPacket.snapshot` 三处共用，修掉「保存回执带空 fileId」）；`defaultFor` 补 `raid` / `bomb` 骨架分支且 `id` 取 `effectiveFileId`；新增只读探针 `resolveForTest(pageId, fileId)` 供回归断言。
- **为什么三轮取证都没抓到**：`build/ProbeEditorView.java` 探针自己实现了正确的路径拼接，产品代码是错的 —— 探针一直在证明「文件读得出来」，而问题在「读的是哪个文件」。**探针复刻界面逻辑时必须逐行对照产品代码，不能只对「读值」不对「拼路径」。**

### B12-E — 配置场景：把配置画到世界上（用户 m17407，2026-12-07）

**用户原话**：「去学习别人是怎么做配置系统的，改进配置系统，让配置系统更方便，填表单之比写指令好一点点。」

**为什么做（以及为什么前两版方案被否）**：第一版提的是「搜索 / 说明 tooltip / 恢复默认 / dirty 标记 / 范围提示」五项，用户 m17518 只回了一句「可是这不还是表单吗？」——那五项只是把表单做好用，没回答「为什么非要填表」。第二版提「把配置对象做成方块」，用户 m17561 又拦了一次：「不只是方块，有时候物品+HUD显示更适合」。最终落点：**载体跟着概念本身的性质走**，这一批先做「本来就在空间里的东西」（撤离点范围、出生点、购买区）。

**玩家可感知的变化**：
1. 打开 `/dn config edit extract` 时，世界里同时出现撤离点范围线框（绿），配的时候能看见框在哪、多大。
2. 打开 `/dn config edit raid` 并选好战局文件后，世界里出现该战局的出生点（金十字）与它引用的撤离点。
3. 打开 `/dn config edit bomb` 并选好爆破文件后，出现攻防双方出生点与购买区（琥珀框）。
4. 点表单里任意一行，世界里对应的那个对象加粗并向上引一条竖线，表单里那一行铺暗金底 + 左侧金条。
5. 几何非法（零厚度 box / 半径 0 圆柱 / 坐标为 NaN）的对象**画成红色**，一眼看出哪块得改。
6. 关闭界面后世界里的线框全部消失（不会留下一堆无从解释的线）。
7. 无 OP 2 的玩家打开配置页时收到「配置场景需要 OP 等级 2 才能查看」，世界里什么都不画。

**内部改动**：
1. 新增 `config/scene/ConfigSceneService`（服务端翻译层，纯函数 `build`）。
2. 新增 `network/packet/C2SConfigScenePacket` / `S2CConfigScenePacket`（含 `WorldObject` / `FieldHint` 两个 record）。
3. 新增 `client/scene/ClientConfigScene`（客户端状态 + 前缀匹配）与 `client/scene/ConfigSceneRenderer`（世界线框）。
4. `DnConfigScreen` 三处接线（`init` / `applySnapshot` / `onClose`）+ `selectSceneObject` + `isSceneSelected` 行高亮。
5. `PacketHandler` 注册两个包（87 → 89）。
6. 语言键 +17（4 条提示 + 5 条对象类型名 + 5 条行说明 + 3 条按钮）。
7. 新增 `test/ConfigSceneTests`（9 例）+ 两份结构模板。

**验证**：`FILES=499 EXIT=0 ERRORS=0 WARNINGS=0` / `All 492 required tests passed :)`（2026-12-07 20:47:20）/ `UI TOKEN CHECK: PASS` / `LANG CHECK: PASS`（1474-1474）/ jar 4,076,933 B / 1548 条目 / 注册项 89。

**未做风险**：
1. 场景渲染一帧都没被眼睛看过（线宽、透明度、密集场景下的可读性全部未知）。
2. `spawner` 场景的 `appendSpawner` / `appendSpawnerGroup` 写好了但编辑器侧没接线。
3. 没有「在世界里拖框反写表单」——现在只有单向的「点表单行 → 世界高亮」。
4. 物品与 HUD 两种载体没做（用户 m17561 点名的另一半）。

### B12-D — 界面颜色全部收进 DnTokens + 修掉文字重影（用户 m17177，2026-12-06）

**用户原话**：「很好，没有太大问题，但是有时候有一些字看起来像2层字叠起来，继续改其他的」

**为什么做**：前半句是一个真 bug，后半句是 B12-C 汇报里点明「还没迁移的 10 个界面」的收尾。

- **★ 重影的根因：同一段字被画了两遍**。`DnUiTheme.drawStringWithShadow` 原实现是
  `gg.drawString(font, text, x + 1, y + 1, TEXT_SHADOW, false)` 再 `gg.drawString(font, text, x, y, color, false)`——
  阴影色是**不透明**近黑 `TEXT_SHADOW = 0xFF0A0B0E`。拉丁字母笔画细，错开 1px 还能读成阴影；中文笔画密
  （「战」「撤」「膛」这类字），同一笔被撑粗一倍，视觉上就是两层字。全仓 **70 处**调用它
  （`DnConfigScreen.java` 一个文件 14 处）。
- **修法**：改用原版 `Font` 自带的投影——`gg.drawString(font, text, x, y, color, true)`。它按 **25% 亮度**重绘到
  `(x+1, y+1)`，**只画字形最右列与最下行**（不是整段重绘），笔画不变粗；阴影色由 `color & 0xFCFCFC >> 2` 派生，
  所以深浅色文字自动得到相称的影。**修一个方法，70 处调用点全部自动受益。**
  `TEXT_SHADOW` 没删——它仍被 `DnUiTheme.drawMiniIndicator` 当 3×3 影块用（那不是文字投影，是画一个暗角小方块）。
- **★ 全仓只有这一处手写双绘投影**：`grep "x + 1, y + 1"` 只命中 `gg.fill` 的矩形偏移与该方法的原实现本身。
  **以后谁再写「先画一遍暗色再画一遍亮色」，就是把这条 bug 请回来。**

**玩家可感知的变化**（7 条）：
1. **文字不再有重影**——中文密集的地方（配置编辑器标题、字段标签、分组标题）字是单层的，笔画不再粗一圈。
2. 深色底上的字会比以前「轻」一点（原版 25% 亮度投影 vs 以前的不透明近黑）——这是修重影的必然代价。
3. 仓库页的出售按钮是**暗红**而非亮红（原来一屏十几个按钮像一片警报），选中格是暗金底而非纯黄框。
4. 工作台的进度条三档是绿 / 琥珀 / 红，三列标题是金色而非橙色。
5. 交易行的选中分类是暗金而非纯蓝（全模组最后一处蓝消失）。
6. 撤离点列表的「已标记」行是暗金底而非深绿底；引导教程的完成圆点是金色（与 `ACCENT` 完全同色，改前差 4 个色阶）。
7. 动作栏提示的描边是浅蓝（`INFO`）而非青蓝。

**内部改动**：
- `client/gui/DnUiTheme.java`：`drawStringWithShadow(String)` 方法体改写 + javadoc 记整段踩坑。
- **15 个界面共 88 处颜色字面量全部换 `DnTokens`**：`WarehouseScreen` 25（出售按钮四态渐变 8 值 → `DANGER` /
  `mix(DANGER, BG_BASE, 64)` / `mix(..., 128)` / `BG_RAISED` / `BG_RAISED_HOVER` / `BG_SURFACE`；选中金底
  `0x55FFD700` → `withAlpha(ACCENT, 0x55)`；金框 `0xFFFFD700` → `ACCENT`；绿框 `0x806BD47A` →
  `withAlpha(SUCCESS, 0x80)`；角标字 `0xFFFFF0A0` → `ACCENT_BRIGHT`）；`WorkbenchScreen` 17 处 8 位 + 18 处 6 位；
  `ExtractListScreen` 7；`TradeScreen` 6；`TutorialScreen` 6；`ManufactureScreen` 5；`ToolSelectScreen` 5；
  `CfgFilePickerScreen` 4；`DnFeedbackPass` 3；`ExtractMarkerOverlay` 2；`ComputerDecryptScreen` /
  `SafeBoxOverlay` / `SpecialOpsScreen` 各 1；`points/PointMarkersOverlay` / `hud/HudEditorScreen` /
  `grid/adapter/GridRenderAdapter` 各 1~2。
- **四处语义冲突统一**：深绿选中态 `0xFF2E4A2E`（`ExtractListScreen.BTN_BG_MARKED` + `PartyScreen.ROW_BG_SELECTED`）
  → `ACCENT_DIM` + 左金条；纯蓝选中分类 `0xFF2563EB`（`TradeScreen`）→ `ACCENT_DIM`；青蓝描边 `0xFF66CCFF`
  （`DnFeedbackPass`，W16 时代 `DnPanelTheme.ACCENT` 的遗留）→ `INFO`；旧金 `0xFFE3B653`（`TutorialScreen.DOT_DONE`）
  → `ACCENT`。
- **`build/check-ui-tokens.py` 判据收紧成零容忍**：扫 `client/gui/` 全部 45 个文件、只豁免 `DnTokens.java`，
  三条正则任一命中即 FAIL（8 位 ARGB / **6 位 RGB** / `fill`/`fillGradient`/`renderOutline`/`drawString`/
  `drawCenteredString` 参数里的大负数），先剥注释再判。**新增 6 位那条是本轮关键教训**：B12-C 建脚本时只拦 8 位 ARGB，
  `0xFFAA00`（没写 alpha 的橙）一路漏过去——`WarehouseScreen` / `WorkbenchScreen` / `ManufactureScreen` 里那些
  「橙标题」「蓝信息」全是 6 位形式，**没写 alpha 不等于不是颜色**；正则还要 `(?<![0-9A-Fa-fx])` 前视，否则
  8 位值会被当成「6 位 + 尾巴」重复计数。
- **故意不动的 5 处**：`network/packet/PointMarkersTypes.colorOf` 六色板（服务端下发的点位语义色，跨端协议）、
  `grid/GridClassConfig.DEFAULT_BG`（默认方块色，属数据）、`mixin/dfs/DfsHomeMixin.SOLID_BG`（必须与 DFS 原生界面
  同色）、`test/DnTokenTests`（断言里要写期望值）、`DnTokens` 自己。
- **全树收尾状态**（`src/main/java` 递归、剥注释）：只剩 6 个文件共 64 处——`DnTokens` 37 / `test/DnTokenTests` 16 /
  `network/packet/PointMarkersTypes` 6 / `grid/GridClassConfig` 3 / `test/DnRegressionTests` 1 /
  `mixin/dfs/DfsHomeMixin` 1。

**验证**：`rm -rf build/classes/java/main && python build/check-javac.py` → `FILES=493 EXIT=0 ERRORS=0 WARNINGS=0`
（纯颜色替换 + 一个方法体改写，无类增删）/ `mc_gradle runGameTestServer` → `run/logs/latest.log:206-207`
**`All 483 required tests passed :)`**（2026-12-06 21:43:56）/ `python build/check-ui-tokens.py` →
**`UI TOKEN CHECK: PASS`**（45 个文件、0 处字面量）/ jar **4,045,567 B / 1534 条目**（比 B12-C 只多 620 B）/
语言键仍 **1457-1457**（本批未增删文案）/ 注册项仍 **87** / 协议仍 `dn6`。

**踩坑**：
- **复跑 GameTest 前必须清残留进程**：首次 `runGameTestServer` 挂到 600s 超时、日志停在上一轮的 17:48——
  两个残留 `java.exe`（PID 62108 / 61524）占着 `run/` 的 `DirectoryLock`。`taskkill //PID ... //F` +
  `rm -f run/logs/latest.log` 后 1m 21s 通过。**判据：日志文件的 mtime 不是你刚跑的时间 = 读的是旧日志。**
- **`WorkbenchScreen` 里「xN」两处完全相同**，补丁脚本必须用 `(old, new, 2)` 三元组指定期望命中数，
  否则「断言恰好命中 1 次」直接失败。

**未做 / 风险**：
- **这一批改的正是「看起来」，但仍然一帧都没被眼睛看过**——验收判据见 `docs/STATUS.md` §5 首条。
- 深色底上的字比以前「轻」，若觉得「字浮起来了」，正确做法是加深底色对比，**不要**把投影改回不透明双绘。
- 仓库页出售按钮渐变改走 `mix(DANGER, BG_BASE, 64/128)` 后视觉上更暗一档（`BG_BASE` 是近黑），这是有意的。

### B12-C — 四个高频界面按设计令牌重画（用户 m16874，2026-12-06）

**用户原话**：「B12-C」（承接 B12-B 汇报里点明的下一批：战局大厅 / 队伍 / 终端 / 战备四个高频界面按 `DnTokens` 新语言重画）。

**为什么做**：B12-B 建了 `DnTokens` 与 `DnConfigChrome`，但只用在五个配置界面上。四个高频界面还是各自为政——同一屏里能同时出现 `DnUiTheme.drawPanel` 的面板、`DnPanelTheme.drawButton` 的按钮、自绘 `gg.fill` 的行，标题带高度有 20/22/24/26 四种值，选中态一处在暗金、一处深绿。tacz_armory 报告 §6 第 1 条点名的「四套绘制层并存、同一色值六处各写一遍」正是这个形状。

**玩家可感知变化（7 条）**
1. **终端（P 键）**：标题带变成「暗底 + 左侧 2px 金条」，四个分组标题各带一根金色短竖条，按钮统一成「暗底 + 1px 冷灰描边、悬停变金边」。面板整体宽了 8px、按钮高了 2px（`BTN_W` 90→92、`BTN_H` 16→18、`GAP` 4→5）。
2. **终端少了一个死按钮**：原来的「弹匣」入口点了毫无反应——它在 B12-A 已随配置页一起删除，但入口清单漏删，`openGenericPage` 的页名校验静默拒绝。现在这一项没了。
3. **队伍（G 键）**：选中行从**深绿底**（`0xFF2E4A2E`，全模组唯一一处绿）改成「暗金底 + 左侧金条」；「解散」「离开」「拒绝」三个破坏性操作改用危险红按钮，hover 时红底白字。
4. **大厅（M 键）**：选中行不再描整圈金框（一列六行里描一圈比内容还抢眼），改成「暗金底 + 左侧 2px 金条」；自己所在那一行的名字是亮金；错误行从警示黄改成危险红（错误和警告本来就是两件事）。
5. **战备界面**：面板底不再透出樱花树/草地（改走 `DnConfigChrome.panel` 的不透明底）；标题带从手画的 18px 变成统一的 24px，弹窗内容整体下移 4px；右侧交易面板的分类按钮与商品行**第一次有了悬停反馈**（B11-5c 时它们拿不到面板坐标，所以点上去没变化）。
6. **四个界面的按钮终于长得一样了**：暗底、1px 冷灰描边、悬停金边、禁用压暗——以前同一个屏里能出现两三种按钮样式。
7. **弹窗压暗层统一**：战备的购买确认弹窗与战利品条目编辑浮层都用 `withAlpha(BG_BASE, 0xA0/B0)`，不再是两处不同的黑色。

**内部改动（10 条）**
1. `client/gui/DnConfigChrome` 261 → 333 行：新增 `HEADER_BAR_H = 24` / `SECTION_H = 14` 常量与 `headerBar` / `titleInBar` / `listRow` / `sectionHeader` 四个方法。
2. `TerminalScreen` 整文件重写（345 行）：删 4 个颜色字面量、删「弹匣」入口、命中全部改 `DnConfigChrome.inRect`。
3. `PartyScreen` 整文件重写（556 行）：删 5 个颜色字面量、新增 `bottomBtnW()` / `bottomBtnX()` / `pendingApproveX()` 三个「绘制与命中共用」方法。
4. `MatchLobbyScreen`（753 → 769 行）：面板/标题/分组/行/按钮/滚动条全部换 chrome；列偏移收进 8 个常量（`COL_TEXT` / `COL_NAME_W` / `COL_TEAM` / `COL_TEAM_W` / `COL_SELF` / `COL_STATUS` / `COL_PLAYERS` / `COL_TIME_INSET`）。
5. `LoadoutScreen`（782 → 788 行）：面板底改走 `DnConfigChrome.panel`、底部三按钮与确认弹窗换 chrome、`renderLabels` 里算出 `hx/hy` 面板坐标供悬停判断、`DnUiTheme.inRect` 9 处换 `DnConfigChrome.inRect`。
6. **新增 `build/check-ui-tokens.py`**：12 个已迁移文件禁止 8 位 ARGB 字面量与负数色值（剥注释后判）、全目录总数 83 为基线只减不增、`DnTokens` 豁免。
7. `DnUiTheme.drawPanel` 三处字面量换 token（`0x18FFFFFF` → `HIGHLIGHT`、`-15263459` → `BORDER_FAINT`、`-12631220` → `BORDER_STRONG`）。
8. `DnLootConfigScreen` 弹窗压暗 `0xB0060910` → `withAlpha(BG_BASE, 0xB0)`。
9. `PartyScreen` 的两个计数文案改用 `.append(...)`（原键没有 `%s`，参数被静默丢弃）。
10. `docs/STATUS.md` §3zj / `docs/DECISIONS.md` D-70 / 本段 / `AGENTS.md` 批次表 / `docs/0.6.0REBUILD-PLAN.md` §8 / `README.md` / `HANDOVER.md` / `docs/V0.6-FULL-CHANGES.md` 同步。

**验证**
- `rm -rf build/classes/java/main && python build/check-javac.py` → `FILES=493 EXIT=0 ERRORS=0 WARNINGS=0`（纯重画、无类增删）。
- `mc_gradle runGameTestServer` → `All 483 required tests passed :)`（2026-12-06 17:48:13；用例数与 B12-B 相同——本批没碰服务端逻辑）。
- `python build/check-ui-tokens.py` → `UI TOKEN CHECK: PASS`（83 = 基线）。
- `mc_gradle build` → jar 4,044,947 B / 1534 条目（比 B12-B 多 800 B，类数与条目数都不变）。
- 语言键仍 1457-1457（**本批未增删任何文案**）；注册项仍 87；协议仍 `dn6`。

**未做 / 风险**
1. **四个界面一帧都没被眼睛看过**——纯绘制层改动，GameTest 覆盖不到任何像素。验收判据写在 `docs/STATUS.md` §5 首条。
2. `TerminalScreen` 面板变宽 8px，**极小窗口（320×240 之类）下可能横向溢出**（`panelY()` 有纵向兜底，横向没有）。
3. `WarehouseScreen`(25) / `WorkbenchScreen`(17) 等 10 个界面还没迁移，颜色字面量仍在——守卫的「只减不增」基线允许它们存在，下一批要迁时先加进 `MIGRATED` 清单再改到零命中。


### B12-B — 重构 UI 设计 + 移除 ModularUI（用户 m14724，2026-12-06）

**用户原话（逐字，与 B12-A 同一条消息的第 2、3 条）**：「砍掉 子弹分级与弹甲 系统，我们不需要了，别人实现的更好，重构UI设计 @C:\CodeSpace\TEMP\tacz_armory_ui_report.md 并且思考modularui是不是必要的，后续会不会阻碍我们发展」

**拍板（m14772 的 `ask_user_question`，三项全选 Recommended）**
- `ui_scope` = 「**先立设计系统 + 重做四个高频界面**」：先做一套统一 token（对齐 tacz_armory 的暗底 + 单金 + 1px 冷灰描边 + 三级背景），再把战备 / 大厅 / 终端 / 队伍四个高频界面按新语言重画，其余界面只换 token 不改布局。
- `modularui` = 「**移除，自己写 schema 渲染器**」：自己写约 900–1,200 行覆盖现有配置页，删掉 modularui 包 3,509 行、`mods.toml` 的强制依赖、`DnModularTheme`。

**为什么删 ModularUI（三条证据，不是拍脑袋）**
1. **Modrinth API 实测**（`https://api.modrinth.com/v2/project/modularui/version?game_versions=["1.20.1"]`）：该库 `project_id` `Ecvd12QC`、作者 brachy、LGPL-3.0-only，**只支持 `1.12.2` / `1.20.1` / `1.7.10` 三个 MC 版本**，1.20.1 的版本序列到 **3.3.1（2026-06-29 release，下载 582 次）** 为止，**没有 1.21.x、也没有 NeoForge 构建**。我们一旦升大版本，16 个配置页会全部卡住。
2. **schema 层本来就在库外面**：`config/schema/` 9 文件 3,660 行（`CfgSchemaProvider` 1066 / `CfgSchemas` 871 / `CfgJsonPath` 561 / `CfgSchemaDiff` 445 / `CfgField` 191 / `CfgSchemaJson` 191 / `CfgSuggests` 179 / `CfgFieldType` 85 / `CfgSchema` 71）**零 `brachy.*` 依赖**，库只承担「把 `CfgField` 画成控件」这一段，这层自己写 1,000 行就够。
3. 它是 `mods.toml` 里 `mandatory=true` 的**必需前置**：玩家为了改个配置要多装 2.38 MB 的 mod，缺库或版本低于 3.3 直接启动失败。

**玩家可感知的变化**
- **配置界面全部换皮**：暗底（`BG_BASE = 0xF00C0E14`）+ 单金强调（`ACCENT = 0xFFE2A94F`）+ 1px 冷灰描边（`BORDER = 0xFF2E3440`）+ 三级背景层次。以前 `DnUiTheme` 走冷蓝金、`DnPanelTheme` 走青蓝（`ACCENT = 0xFF66CCFF`），同一个模组里两套色系并存；现在全部收敛到一套，`DnPanelTheme.ACCENT` 也是金色。
- **世界规则页**（`/dn config world`）：15 个开关按「通用 / 搜打撤 / 爆破」三组分列，每行右侧多一个「开 / 关」状态字（`gui.dn.cfg.on` / `.off`），点一下**立即生效**（乐观更新，服务端回包会纠正）。
- **战利品配置页**（`/dn config loot`）：改成两个页签「表设置 / 条目树」，条目编辑从「二级浮层窗口」改成自绘模态面板（不再依赖库的面板系统）。
- **门禁配置页**（`/dn config door`）：两页签保留，门行的「一次性」开关与「×」删除按钮位置重排，卡列表点整行可把该卡填进编辑草稿。
- **DFS 改枪台页**（`/dn config dfs`）：四个字段布局重排，开关点一下立即提交、数字改完要点「保存」（照旧行为刻意保留）。
- **通用编辑器**（`/dn config edit <页> [文件]`）：16 页全部可用，输入框改成原版 `EditBox`（有真正的光标、支持全选/粘贴），滚动区用 `enableScissor` 裁剪不再溢出面板。
- **不再需要安装 ModularUI**：客户端 `mods/` 里删掉 `modularui-mc1.20.1-3.3.1.jar` 也能正常启动与打开所有配置页。

**内部改动**
- **新增 8 个类**（全在 `src/main/java/com/deltanexus/system/client/gui/`，`DnTokenTests` 在 `test/`）：
  - `DnTokens`（约 300 行）：设计令牌唯一真源，**零 MC import**——三级背景 / 描边三档 / 单金 / 文字四级 / 语义色五档 / 品质五档 / 开关 / 槽位 / 滚动条 / 几何常量 + `scrim` / `withAlpha` / `mix` 三个派生工具。`TEXT_FAINT` 第一版 `0xFF6E747C` 对 `BG_SURFACE` 只有 3.80:1（不过 AA），改成 `0xFF8A8A90` 后 5.22 / 5.50 / 4.80 全过；`QUALITY_LEGENDARY` 刻意用橙金 `0xFFE8A15C` 而不用红——tacz_armory 报告 §6 第 8 条点名它的最高品质红 `#FFD99894` 与危险红 `#FFD43B46` 撞色。
  - `DnConfigChrome`（约 300 行）：五个配置界面共用的 `panel` / `title` / `hint` / `button` / `dangerButton` / `toggle` / `tabs` / `tabHit` / `scrollbar` / `ellipsize` / `text`。终结 tacz_armory 报告 §6 第 1、6 条点名的「四套绘制层并存、同一色值六处各写一遍」。
  - `DnConfigScreen`（**1,074 行**）：schema 驱动的通用渲染器，替掉 `GenericConfigScreen`（841 行）。行模型 `Row`（8 种行类型）+ `enableScissor` 滚动区 + 原版 `EditBox` 输入 + 数组/字典增删 + 枚举循环 + 候选值下拉 + 未设置标记（`baseline` 里没有该路径时标签后加 `*`）+ 空集合分「真的空」与「正在读」（撤离点为空会直接提示「一个点都不追踪、站哪儿都撤不出去」）。
  - `DnWorldRuleScreen`（约 330 行）：15 开关三组，★ **分组判据必须用 `feature.system() == group` 而不是 `inSystem(group)`**——`WorldSystem.BOTH.includes()` 对任何功能都为 true，用 `inSystem` 会让 15 个开关各出现三遍（B7 首跑红的原因）。
  - `DnLootConfigScreen`（约 760 行）：两页签 + 整棵条目树 + 自绘模态浮层。`LootEntryDraft` 的字段集合随节点类型变（集合 → `name/lower/upper`；条目按 `kind()` 分 `CURRENCY` / `COMMAND` / 默认 ITEM），`build()` 沿用原节点的其余字段（`nbt` / `lore` / `tiered` / `autoEnchant` / `generateName`）避免「改个概率把附魔配置丢了」。
  - `DnDoorConfigScreen`（约 480 行）：两页签 + 「瞄准门登记」。★ 方法名不能叫 `rebuildWidgets`——`Screen` 里它是 `final`，编译直接报「无法覆盖」→ 改名 `rebuildFields`。
  - `DnDfsWorkbenchScreen`（约 330 行）：四个字段 + 「恢复原版」。★ 开关改动立即提交、数字改动要按「保存」：开关是布尔，玩家点一下心里就当它生效；数字是连续量，边敲边发会把 `"-"` 这种中间态写进配置。
  - `test/DnTokenTests`（约 250 行，**8 个 `@GameTest`**）：开关填充≠边框 / 语义色两两互异 / 品质最高档不撞危险色 / 对比度 AAA+AA / 12 条别名一致 / 两套主题 ACCENT 合流 / scrim alpha / 派生工具一致性。
- **两套主题合流**：`DnUiTheme` 与 `DnPanelTheme` 的常量全部改成 `DnTokens` 别名（主文本以前 `0xF0F2F8` vs `0xE0E6F0`；金色以前 `0xFFE3B653` vs 青蓝 `0xFF66CCFF`）。`DnUiTheme.worldColor(int)` 改成 `return DnTokens.scrim(argb);`，**世界遮罩不透明度从 `0x50` 提到 `0xC8`**——这是用户 m13850 截图里「樱花树透上全屏自绘面板」的根因。**保留 `DnUiTheme` 类名不直接删**：它还承载 25 个绘制方法（`drawPanelShell` / `drawSectionLabel` / `drawSlotFrame` / `drawRaritySlot` …），把「怎么画」和「用什么色」拆开会让 25 个界面同时改 import 与前缀、收益为零。
- **删除 ModularUI 整块**：`client/modularui/` 8 文件 3,509 行（`LootConfigScreen` 1058 / `GenericConfigScreen` 841 / `DoorConfigScreen` 574 / `DnModularTheme` 325 / `DfsWorkbenchConfigScreen` 258 / `ModularUIRuntime` 190 / `WorldRuleConfigScreen` 179 / `ModularUIBridge` 84）；`mods.toml` 的 `modId="modularui"` / `mandatory=true` / `versionRange="[3.3,)"` / `ordering="AFTER"` / `side="CLIENT"` 依赖块；`build.gradle` 的 `compileOnly files(modularui_dev_jar_path)`；`gradle.properties` 的 `modularui_dev_jar_path`；`build/check-javac.py` 的 `EXTRA_JARS` 3 项 → 2 项；`ClientSetup` 整个 `onCommonSetup(FMLCommonSetupEvent)`（原来只有一行 `enqueueWork(ModularUIRuntime::registerTheme)`）。
- **`ClientConfigCommand`**（557 → 约 500 行）：14 处 `ModularUIRuntime.*` 换成 `DnConfigScreen.open(page, file)` / `DnWorldRuleScreen.open()` / `DnLootConfigScreen.open()` / `DnDoorConfigScreen.open()` / `DnDfsWorkbenchScreen.open()`；删 5 处 `modularUILoaded()` 判块与 10 处 `msg.dn.config.modularui_missing` 提示；`readyForConfig()` 简化成 `return Minecraft.getInstance().player != null;`；`warnModularUIMissing()` 整条删；`PAGE_IDS` javadoc 18 → 16。
- **语言键**：删 `msg.dn.config.modularui_missing`，加 `gui.dn.cfg.on` / `gui.dn.cfg.off` / `msg.dn.config.world.set`（1455 → 1457）。
- **测试**：`WorldRuleTests.worldrule_config_ui_degrades_without_modularui` 删掉，换成 `worldrule_ui_groups_are_disjoint_and_complete`（断言三组并集 = 全集，且把「`BOTH.includes()` 对任何功能为真」这个反面判据写进用例里，防止有人哪天「顺手把 includes 修好」让这条用例失去意义）；`I18nTests.W16_CONFIG_KEYS` 7 → 9 键。
- **注释清理 8 处**：`client/DnClientCommands.java:18,64` / `client/door/ClientDoorConfigState.java:11`（悬空 `{@link}` 改指 `DnDoorConfigScreen`）/ `client/gui/CfgFilePickerScreen.java:24` / `client/gui/TutorialScreen.java:16,18` / `client/loot/ClientLootConfigState.java:23` / `config/schema/CfgField.java:8` / `config/schema/CfgSchemaProvider.java:129`。

**验证**
- `rm -rf build/classes/java/main && python build/check-javac.py` → `FILES=493 EXIT=0 ERRORS=0 WARNINGS=0`（删 8 加 8，与 B12-A 的 493 恰好持平；★ **必须先清陈旧 class**）。
- `python build/lang-check.py` → 1457 / 1457，`LANG CHECK: PASS (key sets identical)`。
- `grep -rn "client.modularui\|brachy\." --include=*.java src/main/java/` → **零命中**。
- `mc_gradle runGameTestServer` → `run/logs/latest.log:200-201` **`All 483 required tests passed :)`**（2026-12-06 17:16:16；475 → 483 = `DnTokenTests` 8 例）。★ **首跑红 1 例** `dntokentests.worldscrimusestokenalpha`，报 **`Attempted to load class net/minecraft/client/player/LocalPlayer for invalid dist DEDICATED_SERVER`**——它调了 `DnUiTheme.worldColor(...)`，而 `DnUiTheme` 是纯客户端类；同文件里那些别名断言之所以没事，是因为 `static final int` 常量在编译期就被内联成字面量、根本不触发类加载。**修法：断言对象换成真源 `DnTokens.scrim`。通用规则：GameTest 里只能引用客户端类的 `static final` 常量，不能调用它的方法。**
- `mc_gradle build --offline --no-daemon` → `BUILD SUCCESSFUL`；jar **4,044,147 B / 1534 条目**（比 B12-A 的 4,038,840 B / 1539 条目多 5,307 B、少 5 条目），jar 内 `modularui` / `brachy` 条目 **0 个**。已装进测试客户端。
- 注册项仍 **87**；协议仍 `dn6`。

**未做 / 风险**
- **五个原生界面一帧都没被眼睛看过**（`check-javac` 与 GameTest 只证明「引用清干净了」）。验收判据六条见 `docs/STATUS.md` §5 首条，其中最关键的一条是：**客户端 `mods/` 里删掉 `modularui-mc1.20.1-3.3.1.jar` 之后仍能正常启动**。
- **四个高频界面（战备 / 大厅 / 终端 / 队伍）尚未按新语言重画**——本轮只完成了令牌层与配置界面迁移，那四个界面的重画是下一批（B12-C）。
- `DnConfigScreen` 的自由对象字段（`puzzle.containers.<block>.puzzle`、`by_dimension.<维度>` 这类 `<id>` 占位路径）仍是「新建条目后才能编辑」的旧行为，与 `GenericConfigScreen` 一致，未改善。

### B14-A — 两个 DFS 开关：禁用特勤处界面 + 无条件换角色（用户 m20931，2026-12-12）

**用户原话**：「添加功能：特勤处开关，开启后直接禁用dfs特勤处界面，包括换角色；联动TACZ-CS-ARMORY（tcs），把我们的爆破模式和仓库，工作台什么什么的都按tcs它的UI风格接入进去，然后把dfs换角色的界面也按tcs的ui风格接进去；添加开关：无条件换角色，开启后dfs换角色不再需要浮木物品」。

★ **这条需求里的第三条（按 TCS 的 UI 风格重做我们的界面）经用户 m21386「那就不要了」当场作废**，本轮只做两个开关。第一条里的「爆破模式」也已随 B13-A 整块删除，不复存在。

**为什么这样做**

- **特勤处开关拦的是「打开动作」，不是「界面本身」**：DFS 打开特勤处的入口全部收敛到 `DFGUI_MAIN.openToOperator()`（全仓 9 处：1 个定义 + 8 个调用方），在它的 `HEAD` 拦一次就覆盖全部角色与输入处理器。另有一条独立入口 `GtiSpecialOperationsScreen.open()` 一并拦。
- **无条件换角色拦的是「判定」，且拦在服务端也会执行的那一侧**：`CharacterSelectionManager.hasCharacterReselection(Player)` 只有一行读 NBT 的返回，在 `HEAD` 覆盖成 `true` 即可。这个 mixin 放 `"mixins"` 数组（双端共有）而不是 `"client"`，否则会出现「界面能点、服务端照扣浮木」的半残状态。
- **不写持久化标记**：开关关掉后标记还在存档里 = 永久免费换角色，且无法回退。运行时覆盖判定才是可逆的。
- **两个开关默认都关**：装模组不等于要砸掉 DFS 的特勤处界面，也不等于要取消浮木约束。

**玩家可感知的变化**

1. `/dn dfs link` 从四行变成**六行**，多了「特勤处界面」与「无条件换角色」两行。
2. `/dn dfs link special true|false` 控制特勤处界面能不能打开；关着的时候点特勤处入口**没有任何反应**（不闪、不报错、不进界面）。
3. `/dn dfs link reselect true|false` 控制换角色要不要浮木；打开后**客户端能点、服务端也不扣**。
4. 两个开关互不干扰，各自独立写进 `config/deltanexus/dfs_link.json` 的 `special_ops_disabled` / `unlimited_reselect`。
5. 不装 DFS 时一切照旧：三个 mixin 全部静默不生效，`/dn dfs link` 仍能打印（降级不报错）。
6. 默认值都是关——升级上来不会有人突然进不了特勤处、也不会突然白拿角色。

**内部改动**

- 新增三个 mixin（全部 `@Pseudo` + 字符串 `targets` + `require = 0` + `remap = false` + 方法体 `try/catch (Throwable ignored)`）：`mixin/dfs/DfsGtiScreenMixin`（拦 `GtiSpecialOperationsScreen.open()`）/ `mixin/dfs/DfsReselectMixin`（拦 `DFGUI_MAIN.openToOperator()`）/ `mixin/dfs/DfsUnlimitedReselectMixin`（拦 `CharacterSelectionManager.hasCharacterReselection(Player)`）。
- `deltanexus.mixins.json`：`mixins` 数组 5 → 6 项，`client` 数组 3 → 5 项。
- `compat/dfs/DfsLinkConfig`：`Rules` 从两参扩成四参（`raidEnabled` / `homeTakeover` / `specialOpsDisabled` / `unlimitedReselect`），加两个 getter / 两个 setter / 两个默认常量，`toJson` 与 `fromJson` 各多两键。
- `compat/dfs/DfsLinkCommand`：`/dn dfs link` 加 `special` / `reselect` 两个子节点，`info(...)` 从四行变六行。
- lang 两份各 +4 键：`msg.dn.dfs.link.special` / `.reselect` / `.special_set` / `.reselect_set`。★ 每条回执文案**只能有一个 `%s`**——`report(...)` 只传一个实参。
- `test/DfsLinkTests`：四处 `new Rules(a,b)` 改四参，`configRoundTripsThroughJson` 补两新键、`configToleratesBrokenJson` 补缺省回落、`switchesAreIndependent` 补两个新开关的六条独立性断言。

**验证**

- `python build/check-javac.py` → `FILES=475 EXIT=0 ERRORS=0 WARNINGS=0`（B13 后 472，加 3 个 mixin = 475）
- `mc_gradle runGameTestServer` → `All 455 required tests passed :)`（2026-12-12 14:01:11，用例数与 B13 相同）
- `python build/lang-check.py` → `PASS`（1392 / 1392）
- `python build/check-ui-tokens.py` → `UI TOKEN CHECK: PASS`（44 文件 0 处）
- jar `deltanexus-0.6.2.jar` **3,913,738 B / 1505 条目**，已装测试客户端

**未做风险**

- 两个开关**一帧未目视**：关着 = 与 B13 完全一致；开着 = 特勤处入口点了没反应、换角色不扣浮木。两种状态都要真机点一次才算验收。
- `/dn dfs link special|reselect` **未真机执行过**，只经 GameTest 的纯逻辑断言（`switchesAreIndependent` 等）。
- 三个 mixin 全部 `require = 0`：DFS 换版本把 `openToOperator()` / `hasCharacterReselection` 改名或改签名时**会静默失效**（不崩，但开关也不起作用）。判据是打开开关后行为没变——那时要重新核对 DFS 的方法名与描述符。

### B13-A — 删掉爆破系统（用户 m18615「爆破也删了」，2026-12-08）

**用户原话**（逐字，m18615 第 1 条）：「爆破也删了」。

**为什么删**：和 B12-A 删子弹分级同一条逻辑——爆破这一套（下包 / 拆包 / 回合状态机 / 经济 / 商店 / 九件套道具 / 三类点位标记）在我们这里没有跑通过一局完整的手测，而它每一处都在增加长期负担：世界规则要留一个位、配置页要留一页、Web 要留一个页签、语言键要留几十条、网络包要留三个。留着不用的代码不是「以后再捡起来的资产」，是「每次改周边都得跟着改的负债」。

**玩家能感知到的变化**：

1. **爆破大厅入口没了**——`B` 键与 `/dn bomb` 全部消失，只剩搜打撤（`M` 键 / `/dn raid`）。
2. **世界规则从 15 项变 14 项**——`/dn world list` 与 `/dn config world` 里都没有 `bomb` 那一行了；分组从「通用 / 搜打撤 / 爆破」三组变两组。
3. **配置页从 16 页变 15 页**——终端里 `bomb` 那一格消失，`/dn config edit bomb` 报「未知配置页」。
4. **Web 编辑器少一个页签**——`战局·爆破` 整页删除。
5. **创造模式物品栏少九件道具**——C4 / 拆弹钳 / 安放点棒 / 拆包棒 / 购买区棒等。
6. **三类点位标记消失**——原「下包点 / 拆包点 / 购买区」的标记类型删除，`PointMarkersTypes` 只剩三种。
7. **配置里残留的 `bomb` 段被忽略**——`match/global.json` 的 `"bomb"` 组不再被读取，`match/bomb/*.json` 不再被加载（文件留在磁盘上不删，管理员可自行清理）。

**内部改动**：`match/bomb/` 14 文件 + `client/bomb/` 2 文件 + `BombHudOverlay` + 3 个 `C2SBomb*Packet` + 3 个测试类（38 例）+ 爆破九件套物品 + `WorldFeature.BOMB` + `MatchType.BOMB` + `MatchGlobalConfig.Bomb` + 配置页 `bomb` + Web `sec-cfgbomb` 整段 + 67 条语言键。

**验证**：`FILES=472 EXIT=0` / `All 455 required tests passed :)` / 语言键 1388-1388 / 注册项 84 / jar 3,909,431 B。

**未做风险**：删完之后**战局界面没有重新走过一遍**——大厅里的按钮数量、列表列宽、空态文案都是按「只剩 RAID」改的，但一帧都没看过。

### B13-B — 移除 InfiniVerse 依赖（用户 m18615「InfiniVerse移除依赖」，2026-12-08）

**用户原话**（逐字，m18615 第 2 条）：「InfiniVerse移除依赖」。

**为什么删**：InfiniVerse 是 W12 引入的「动态维度」库，用来做「一局一个维度」。但它和 ModularUI 是同一类问题——一个只服务我们某个具体需求、只发少数几个 MC 版本、却被声明成依赖的第三方库。B13-C 换成原版数据包维度之后，它就没有存在理由了。

**玩家能感知到的变化**：

1. **少装一个前置 mod**——`mods.toml` 里不再有 `infiniverse` 依赖块，没装它也能正常启动。
2. **存档会多一个空维度**——`deltanexus:matches`（由 jar 内数据包声明），这是原版数据包维度的固有行为，没有「按需创建」的原生途径。

**内部改动**：`compat/infiniverse/InfiniverseBridge` 删除、`mods.toml` 依赖块删除、`InfiniverseCompatTests`（6 例）删除、新增 `data/deltanexus/dimension/matches.json` 与 `data/deltanexus/dimension_type/match_void.json`。

**为什么原版就够了**：`MinecraftServer#createLevels` 启动时会遍历 `Registries.LEVEL_STEM`，把数据包里声明的维度一并创建——之后 `server.getLevel(deltanexus:matches)` 永远拿得到。

**未做风险**：装了旧 jar 的世界存档里 `deltanexus:matches` **从未生成过**（本批第一次引入），首次加载会不会卡、`level.dat` 会不会多记一笔都没实测。

### B13-C — 空维度多实例 + 管理员配战局范围（用户 m18615，2026-12-08）

**用户原话**（逐字，m18615 第 3 条）：「多实例方式改成这样，管理员还需要配置战局的范围，开启多实例后，尝试把战局放到一个全空维度当中去拜访，战局与战局之间至少将1024个距离」。

**做法**：管理员在源世界里用 `/dn raid bounds pos1` / `pos2` 圈出一块长方体，开启多实例后，每一局把这块地**整块复制**到空维度 `deltanexus:matches` 里，每局占一格，**格子边界之间至少隔 1024 格**。

**玩家能感知到的变化**：

1. **同一张地图能同时开好几局**——以前所有战局共用源世界里那一块地，两局撞在一起；现在每局在自己的格子里，互不干扰。
2. **管理员多了一条指令**——`/dn raid bounds pos1|pos2|show|clear|size|copy <源战局id>`，站到两个对角各敲一次就圈好了。
3. **开局前会有「准备中」阶段**——一块 128×128×64 的地是 100 万格，分帧搬（每 tick 4096 格）大约要几十秒；准备阶段由 `MatchInstance` 的 PREPARING 兜着，玩家在大厅能看到倒计时。
4. **没圈地的战局仍然能开**——会留在源世界里跑（这是本轮修的真 bug，见下）。

**内部改动**：新增 `match/world/VoidMatchWorldProvider`（458 行）+ `match/world/` 包 + `MatchDefinition.Bounds`（`record Bounds(minX, minY, minZ, maxX, maxY, maxZ)`，紧凑构造器夹 `min > max`）+ `/dn raid bounds` 六个子命令 + `match/global.json` 的 `world` 组五个键（`multi_instance` 默认 **true** / `void_dimension` / `min_spacing` 默认 **1024** / `blocks_per_tick` 默认 **4096** / `clear_on_release` 默认 false）+ `VoidMatchWorldProviderTests`。

**★ 本轮修掉一个会让老战局集体开不了局的真 bug**：`world.multi_instance` 默认 `true`，而 `MatchRegistry.start` 原本用 `MatchWorldProvider.select()`——**它只看全局开关、不看这一局有没有配范围**。于是所有战局都被送进 `VoidMatchWorldProvider.prepare()`，而它遇到 `definition.bounds() == null` 直接 `return false` → `start` 拒绝开局。**升级上来的每一个老战局都会打不开**，报错还是「准备失败」，没人会想到根因是「你没圈地」。修法：新增 `MatchWorldProvider.forDefinition(definition)`，五个调用点（`MatchRegistry` prepare/release、`MatchEvents` 释放与传送、`RaidMatchInstance.worldReady`）全部换过去。

**★ `RaidMatchInstance.worldReady()` 那一处最隐蔽**：它原本问 `select()` 拿提供者，若拿到的不是空维度提供者就永远返回 `true`（「不需要准备」）。只改 `prepare` 不改它，配了 bounds 的战局会永远卡在「地没铺完」进不了 RUNNING。

**未做风险**：① 复制**一帧都没被眼睛看过**——`CopyJob` 只有「起点终点计数正确」这类算术断言，真正搬方块、分帧推进、清场、跨局复用格子全部只有代码；② `/dn raid bounds` 六个子命令没在真机里点过。

### B13-D — 转正式版（用户 m18615「从这个版本其，模组不再使用beta状态，成为正式版」，2026-12-08）

**用户原话**（逐字，m18615 第 4 条）：「从这个版本其，模组不再使用beta状态，成为正式版」。

**做法**：`gradle.properties` 的 `mod_version` 从 `0.6.0Beta` 改成 **`0.6.1`**。

**★ 为什么不是 `1.0.0`**：版本号规则（用户 m18420 拍板）是「每次改动代码末位 +1」。用户这次说的「不再使用 beta 状态」指的是**去掉 `Beta` 后缀**，不是重置到 1.0.0——重置会同时改变「第几版」和「正式与否」两个维度，而用户只要求改后者。

**玩家能感知到的变化**：模组列表里显示 `0.6.1` 而不是 `0.6.0Beta`；jar 文件名变成 `deltanexus-0.6.1.jar`。

### B12-A — 砍掉子弹分级与弹甲系统（用户 m14724，2026-12-06）

**用户原话（逐字）**：「砍掉 子弹分级与弹甲 系统，我们不需要了，别人实现的更好，重构UI设计 @C:\\CodeSpace\\TEMP\\tacz_armory_ui_report.md 并且思考modularui是不是必要的，后续会不会阻碍我们发展」

**为什么砍**：这套东西是 0.6.0 自己从头写的一整套「弹药等级 × 护甲等级 × 部位系数 × 穿透叠乘」结算，而 TACZ 上游已经把这条链做完了。自研版本要维护 TACZ 的反射桥（`compat/tacz/` 三个类、29 个 public static 方法全是反射）、要跟着 TACZ 的版本漂移改签名、还要自己维护一份弹药目录与弹匣规则。用户拍板：**别人实现得更好，整块交回去**。

**玩家可感知的变化**
- 弹药与护甲**不再有等级**：没有「分级子弹」物品、没有等级轮盘、没有 R 键换弹与压弹计时、HUD 上不再有子弹等级小框、物品 tooltip 不再显示「弹药分级 / 护甲分级」。
- 伤害交回 TACZ 自己的结算；**未装 TACZ 时弹甲不再有任何效果，护甲退回原版数值**（用户已在拍板时确认接受）。
- `/dn bullet ...`（`tiers` / `magazines` / `reload` / `generate` / `give` / `magazine`）**整条指令删除**；`/dn ballistic ...` 早在 W13 就删了。
- 世界功能开关从 **17 位变 15 位**（`ballistic` / `bullet` 两位消失），`/dn world list` 与配置页里都少两项。
- 游戏内配置编辑器从 **18 页变 16 页**（`/dn config edit ballistic` 与 `magazines` 两页消失）。
- Web 编辑器左侧导航少了「弹夹 · 护甲」页。
- 语言键 1511 → 1455（56 条专属文案删除）。

**内部改动**
- 删除 9,594 行 / 37 个类 / 5 个包：`bullet/`（14 文件）、`ballistic/`（6 文件）、`compat/tacz/`（3 文件）、`compat/TaczRuntime`、`client/bullet/`（2 文件）、`BulletLevelHudOverlay` / `BulletLevelWheelScreen` / `server/BulletCommand`（443 行）、5 个子弹网络包、`test/BulletTests`（26 例）/ `test/BallisticTests`（9 例）、两份 `.empty.snbt`。
- 依赖侧：`build.gradle` 删 `compileOnly files(tacz_jar_path)`、`gradle.properties` 删 `tacz_jar_path`、`mods.toml` 删整个 tacz 依赖块；`libs/tacz-1.20.1-1.1.8-hotfix.jar` 保留但不再被引用。
- `config/deltanexus/ballistic/` 整目录 `rm -rf`（`bullets.json` / `magazines.json`）。
- 世界规则：`WorldFeature` 删 `BALLISTIC` / `BULLET`，`MANUFACTURE.ordinal()` 16 → **14**、位图 `1L << 16` → **`1L << 14` = 16384**，`CONTAINER` 落到 `values()[13]`；`B6WorldWiringTests.manufactureIsSeventeenthBit` 改名 `manufactureIsLastBit` 并按新序重写五条断言。**位序契约只在同版本内有效**——0.6.0 未发布所以能删中间位。
- 配置页：`CfgSchemas.pageIds()` 去掉两页、`ballistic()` / `magazines()` 两个 schema 方法整段删（63 行）；`ConfigPaths.Module` 删 `BALLISTIC`（14 → 13，`ConfigPathTests` 硬断言同步）；`CfgSchemaProvider.defaultFor` / `reloadFor` 两个 case 删；`ClientConfigCommand` 页名单同步；`WebEditorServer` 删 255 行弹甲校验器（`configValidateBallistic` / `configValidateBullets` / `configValidateMagazines` / `configValidateTierArray` / `configValidateBallisticRules` 五个 + 只被它们用到的三个通用助手）与 ballistic 模块的 ensure/reload/validate 分支。
- Web：`index.html` 7101 → 6924 行，删 nav 项 / `<section id="sec-cfgballistic">` 面板 / 页签说明 / `DN_TIPS` 五行 / 整段 JS（`cfgSchemaBullets` + `ballisticDefaultDoc` + `ballisticWithDefaults` + `ballisticLoad` + `ballisticRender` + 三个矩阵函数）共 5 段 + 10 处字符串替换。
- 键位：`KeyBindings` 删 `CYCLE_BULLET` 与 `BULLET_RELOAD` 两个常量及注册，`checkConflicts` 的冲突豁免分支同步删；`ClientEvents` 删整段 `CYCLE_BULLET.consumeClick()` 分支。
- HUD：`HudElement` 删 `BULLET_TIER`（3 → 2 项：`RAID_INFO` / `EXTRACT_POINTS`）；`DnInventoryScreen` 删「光标持子弹拖到枪械装填一发」的 `tryLoadBullet` 整个方法与调用。
- `CommandDN` 删 `/dn bullet` 子树与 `ADMIN_MIRROR` 里的 `bullet`（29 → 28 条）、`suggest` 提示、help 键映射；`MatchRegistryTests.w12CommandTreeRaidBombWithoutAdmin` 的 `removed` 数组加 `"bullet"`。
- `ModCreativeTabs` 删 `deltanexus:bullet_tiers` 创造页说明（现在只剩 `deltanexus:items` 一页）。

**验证**
- `rm -rf build/classes/java/main && python build/check-javac.py` → `FILES=493 EXIT=0 ERRORS=0 WARNINGS=0`（★ **必须先清陈旧 class**，否则旧 `.class` 会让被删包的引用方照样解析、`EXIT=0` 是假的）。
- `python build/lang-check.py` → 1455 / 1455，`LANG CHECK: PASS (key sets identical)`。
- `node --check` → `NODE_CHECK_PASS`（215,683 字符内联脚本）。
- `mc_gradle runGameTestServer` → `run/logs/latest.log:207-208` **`All 475 required tests passed :)`**（2026-12-06 16:10:56；510 → 475，只减不增）。首跑红 1 例 `b7configschematests.everypagehasschema`（「B7 应有 18 个配置页，实际 16」），改断言后复跑全绿。
- `mc_gradle build` → jar **4,038,840 B / 1539 条目**（比 P 键 OP 2 的 4,224,131 B / 1595 条目少 185,291 B / 56 条目），已装进测试客户端。
- 注册项 92 → **87**（`grep -c '::encode'`）。

**未做 / 风险**
- 没有任何一帧真实画面被看过（纯减法，GameTest 只证明「引用清干净了」）。验收判据见 `docs/STATUS.md` §5 首条。
- 未装 TACZ 的服务器上护甲退回原版数值、没有分级穿透——**用户已明确接受**。
- 老存档里带 `dn.BulletTier` / `dn.MagLevels` / `dn.ArmorTier` 的 NBT 不会报错，只是没人读了。

### B11-5e — 接管可进入地区 + 保存后回 DFS 开始游戏页（用户 m13853，2026-11-21）

**用户原话（逐字）**：「然后我不是让你把这个改成我们的对局吗,点击保存起装之后应该返回dfs开始游戏界面，」

**这一批推翻了两轮前的拍板。** m12193 / m12387 当时定的是「禁用可进入地区 = 用不了 + 纯色底」，用户现在要的是「点进去看到我们的对局」。

**玩家可感知的变化**

1. **DFS 开始游戏页的「无目标」（可进入地区）按钮，现在打开的是三角联结的战局大厅**，不再是 DFS 的家园界面、也不再是黑屏。大厅里能直接刷新/加入/准备，和按 P 开终端进来的那个大厅是同一个界面。
2. **接管有前提**：`raid_enabled` 与 `home_takeover` 都得是 `true`。战局总开关关着时大厅里每个战局都是灰按钮，这种情况下不接管（把玩家劫持到一个什么都点不了的大厅比不接管更糟）。
3. **如果玩家已经通过别的路径进了 DFS 的家园界面**（比如直接调 `HomeScreen`），它会在打开的那一帧被换成战局大厅。
4. **战备界面点「保存当前起装」后会自动回到 DFS 的开始游戏页**（第一个页签「开始游戏」）。点下去先看到状态行变成「保存中…」，服务端确认落盘后才关界面跳转——不会出现「界面关了但东西还没存上」。
5. **战备界面不再透明**：原来能透过面板看到樱花树和草地，现在是一块不透明的深色底板。
6. **底部三按钮「上次起装 / 保存当前起装 / 关闭」现在横跨整块面板、左右各留边距**，不再跑到面板外面、也不再挤成一片。
7. **「行前战备」标题与「头盔」那一排标签不再贴在一起**，装备区整体下移了 8px。
8. **面板底部不再留一大片空白**（状态行原来会压到主背包最后一行上）。

**风险与限制**

- **接管入口没有自动化测试**：Mixin 的 APPLY 阶段与反射打开界面都只在真客户端发生，GameTest 覆盖不到。唯一的自动断言是 `homeTakeoverGatesOnRaid`（守住「出厂默认接管」+「战局开关关掉时接管失效」+「两个开关各自独立」三条）。
- **`home_disabled` → `home_takeover` 是直接改名、不做迁移**：0.6.0 未发布，按项目「大胆切割」原则处理；旧配置文件里的 `home_disabled` 会被忽略、回落新默认值 `true`。也就是说**升级后默认就会接管**——如果不想接管，`/dn dfs link home false` 或改 `dfs_link.json`。
- **`DfsScreens` 全反射**：DFS 是 `mandatory=false` 软依赖，本类禁止编译期 import 任何 `mccfk.DeltaForce.*` 类型。DFS 版本变化导致 `lastSelectedTab` / `closeOverlayPanels` 签名变了的话，会在 `logs/latest.log` 记一条 `[DN][DFS兼容] 解析 DFS 开始游戏页入口失败`，玩家会停在世界里（保存本身仍然成功）。
- **战备界面的视觉修复仍然没有一帧真实画面被确认过**：这一批只改了数值（透明度 / 按钮几何 / 纵向间距），需要用户再看一眼。

**验证**

`FILES=527 EXIT=0` / `All 508 required tests passed :)`（`run/logs/latest.log:207-208`，2026-11-21 07:38）/ jar 4,219,980 B / 1591 条目 / 语言键 1510-1510 / 注册项仍 91 / **jar 已装进测试客户端** `C:\MC\.minecraft\versions\DeltaNexusTest\mods\deltanexus-0.6.0Beta.jar`。

**未做**

1. 界面目视手测（无头环境）——需要用户看：接管后是不是我们的战备大厅、保存后是不是回到「开始游戏」页签、面板还透不透光、按钮在不在面板内。
2. `docs/ACCEPTANCE-0.6.0.md` 的数据仍停在 439 用例 / 3,907,058 B / 1095 语言键 / 80 注册项（实际 508 / 4,219,980 B / 1510 / 91）。
3. `run/config/deltanexus/grid/gear.json` 仍是空对象 `{}`，点胸挂槽过滤必然筛出空表（等用户决定要不要写示例条目）。

### P 键终端面板改为 OP 2 准入（用户 m00004，2026-11-29）

- **玩家可感知**：P 键（以及裸 `/dn`）打开终端面板现在需要 **OP 等级 2**；权限不够时面板不打开，聊天框提示「三角联结终端需要 OP 等级 2 才能打开」。
- **为什么不是客户端判**：`LocalPlayer` 的 `permissionLevel` 只有 `net/minecraft/client/server/IntegratedServer.publishServer` 会写（单人开房间时灌主机 OP），联机服务器下客户端恒 0 → 客户端判定必然失效。权限改由服务端 `ServerPlayer.hasPermissions(2)` 权威判定。
- **改动**：新增 `server/TerminalService`（`REQUIRED_PERMISSION = 2` / `allowed(int)` / `requestOpen(ServerPlayer)`）、`network/packet/C2STerminalOpenPacket`（空包）、`OpenScreenPacket.SCREEN_TERMINAL = 4`；`ClientEvents` 的 P 键与 `DnClientCommands` 的裸 `/dn` 改发包；`PacketHandler` 注册 +1（91 → 92）；新增 `test/TerminalAccessTests` 2 例与结构模板两份；lang +1 键 `msg.dn.terminal.no_permission`。
- **验证**：`FILES=530 EXIT=0` / `All 510 required tests passed :)` / jar 4,224,131 B / 1595 条目 / 语言键 1511-1511 / 注册项 92 / `PROTOCOL` 仍 `dn6`。
- **未做**：真机手测（无头环境）；终端内其余入口的权限没有改（配置页仍 OP 2，玩家入口仍不要求 OP）。


### B11-5d — 崩服修复：`DfsHomeMixin` 的 `m_6050_` 不是「点击」而是「滚轮」（用户 m13281，2026-11-20）

**玩家可感知的变化**

1. **进 DFS 开始游戏页不再崩溃**。此前只要客户端加载 `HomeScreen`（可进入地区）这个类，Mixin 就在 APPLY 阶段抛 `InvalidInjectionException`，整个客户端崩在 `SpecialOperationsBaseInputHandler.tick`。现在正常。
2. **「禁用可进入地区」的语义仍然成立**：`init` 之后控件被清空 + `render` 只画纯色底（或两行禁用提示），所以即使真进到了这个界面也点不动任何东西。

**风险与限制**

1. 这是纯客户端 Mixin 修复，**没有任何自动化测试覆盖**（APPLY 阶段只在真客户端发生）。唯一的验证是「客户端能起来、进 DFS 开始游戏页不崩」。
2. 「点『无目标』卡片进不去 `HomeScreen`」靠的是 `DfsStartGameMixin` 拦入口；`DfsHomeMixin` 是第二道防线。两道都挂 `require = 0`，失败时静默——判据见 `docs/STATUS.md` §3ze 与 §5 待办首条。

**用户原话（m13281）**：`C:\MC\.minecraft\versions\DeltaNexusTest\crash-reports\crash-2026-11-20_17.05.25-client.txt`

**验证**：`FILES=526 EXIT=0` / `All 507 required tests passed :)`（`run/logs/latest.log:205-206`，2026-11-20 19:14:47）/ jar 4,216,521 B / 1590 条目 / 语言键 1511-1511 / 注册项仍 91；jar 已 `cp` 到 `C:\MC\.minecraft\versions\DeltaNexusTest\mods\deltanexus-0.6.0Beta.jar`。


### B11-5c — 战备界面：错位修复 + 四个装备槽 + 玩家模型 + 交易行按槽位过滤（用户 m12796，2026-11-20）

**玩家可感知的变化**

1. **战备界面不再错位**：底部「上次起装 / 保存当前起装 / 关闭」三枚按钮回到面板内，购买确认弹窗也居中在面板里；「行前战备」标题与「胸挂」分组标题不再叠字；「口袋」「快捷栏」两个标题之间拉开间距。
2. **中间站着你的角色模型**，随鼠标微微转头（照抄原版背包界面的做法）。
3. **四周四个装备槽**：左列头盔 / 护甲，右列胸挂 / 背包。头盔和护甲就是原版那两件，戴上后护甲值、附魔、耐久照常；胸挂和背包是本模组那两件能装东西的容器。四个槽都能直接拖放、Shift 快速移动，空槽上画着原版的空头盔/空胸甲剪影。
4. **点某个装备槽，右边交易行只列这个槽能装的东西**：点头盔只看头盔，点胸挂只看能当胸挂的物品；再点一次取消筛选。筛选行会写「只看：头盔」。
5. **买装直接落到位**：筛着头盔时买头盔，买完直接戴上（前提是头盔位空着——不空就留在仓库，不会把你身上那件挤到光标上）。胸挂/背包同理，会直接进对应容器。

**风险与限制**

- `config/deltanexus/grid/gear.json` 现在是空对象，**没有任何物品被登记成胸挂/背包**——所以「点胸挂槽」此刻必然筛出空表。要先在 `gear.json` 里登记装备，这个功能才有东西可筛。
- 四个装备槽的位置、模型大小、筛选行排版都**没有经过目视验证**（无头环境）。判据：装备区应该是一块居中的深色底板，模型在正中，四个槽两两分列左右，标签在槽位上方。
- 头盔/护甲的「收件判据」用的是 `stack.canEquip(EquipmentSlot.HEAD, player)`——Forge 的默认实现是 `Mob.getEquipmentSlotForItem(stack) == slot`，也就是「原版认为这件该穿在哪」。第三方模组的自定义头盔如果没实现 `Equipable`，可能放不进去。

**用户原话**（m12796，逐字）

> UI错位(图1)，配置头盔，护甲，背包，胸挂的地方呢（类似图2），交易行是在点击头盔，护甲，背包，胸挂检查所有符合指定类型的商品

**验证**：`python build/check-javac.py` → `FILES=526 EXIT=0 ERRORS=0 WARNINGS=0`；`mc_gradle runGameTestServer --console=plain` → `All 507 required tests passed :)`（`run/logs/latest.log:206-207`，2026-11-20 12:49:06；506 → 507 = `LoadoutTests.loadoutSlotEnumOrderIsStable`，同批把两个哨兵断言从三扩到五）；`mc_gradle build --offline --no-daemon` → jar 4,216,515 B / 1590 条目；`python build/lang-check.py` → 1511/1511 PASS；注册项仍 91（未新增网络包）。

**未做**：① 界面目视手测（无头环境）；② 拖拽把物品从背包直接拖进头盔槽——走的是原版 `Slot` 通道，逻辑上应该通，但没有实测；③ `gear.json` 的默认示例条目没写（需要用户自己登记装备）。

### B11-5b — 行前战备真根因修复 + 禁用可进入地区 + 配置编辑器补全（用户 m12193 五条反馈，2026-11-19）

玩家能感知的变化：

- **战备界面不再「闪一下就没了」**。以前身上没穿胸挂 / 背包时点「战备」，界面会在同一 tick 被服务端关掉；现在任何时候都能开（战备本来就是用来换装的）。
- **撤离点标记图标换成绿色奔跑小人**（`常规撤离点.png`）。原来那张是红圈辐射警示符号，和「这是撤离点」的语义不搭。
- **配置编辑器里加第二个撤离点表项不再报「未知配置项 extract_points[1]」**。以前只有第 0 项能存，加第二项整批保存都被拒。
- **值域已知的字段变成下拉框**：战局页的 `dimension` / `extract_points` / `team_extract_points` / `spawner_world`，撤离点页的 `dimension`。以前这些要手打，打错一个字母就静默不生效。
- **★ 行前战备按钮真的能点了**。上一轮（B11-5）说「已接管」，实际一次都没生效——注入点选在 `shift = At.Shift.AFTER` 却去读 `cir.getReturnValue()`，那里返回值还是初始的 `null`，判据恒假。现在改成自己按 `uiScale` / `offsetX` / `offsetY` / `refW` / `refH` 复算命中区。
- **新增管理员开关「禁用可进入地区（图1）」**：`/dn dfs link home <true|false>`，也能在 DFS 设置界面的「三角联结」页签里切。打开后「可进入地区」界面进不去（入口点击被吞），就算进去了也只画纯色底不画内容；如果「搜打撤战局」也关着，那个界面就只剩一整块纯色背景。

风险与限制：

- 「禁用可进入地区」的三处注入点都挂 `require = 0`，DFS 版本对不上时**静默不生效**，没有报错。判断法：开关打开后点「可进入地区」还能进 = 注入没成。
- 下拉框只对 `STRING` 类型且服务端现算出了候选的字段生效；候选为空时仍回落到普通输入框（这是刻意的——不知道值域时不该假装知道）。
- 界面目视手测仍未做（无头环境）。

用户原话（m12193）：

> 战备打不开（闪了一下）;撤离点的图标我要的是"C:\Users\FTY\Downloads\三角洲素材\事件触发区\常规撤离点.png";添加可用撤离点表项保存时：未知配置项extract_points[1]，然后就是像这种可以有确定的内容能不能有补全;队伍界面的分队不自动/自动分队是什么东西;开启开关后还是图1，行前战备点不了（原模组限制，需要取消），图2的这个应该做成服务器端的管理员全局开关，添加服务器端全局功能：禁用图一，如果即禁用了图一搜打撤战局开关又是关的，那么就显示纯色背景

### B11 第 5 条 — DFS 联动：设置界面挂「三角联结」页签 + 接管「行前战备」按钮（用户 m08885 第 5 条，2026-11-19）

- **DFS 的设置界面里多了一个「三角联结」页签**，里面是「搜打撤战局」开关，默认开。这是走 DFS 官方的配置扩展 SPI（`DeltaForce.registerConfigurableMod` + `registerConfigProvider`）挂进去的，**没有改 DFS 的任何一行代码、也没有 Mixin 它的设置界面**。DFS 没装时这段逻辑整体跳过，一个 `mccfk.*` 类型都不会被加载。
- **关掉「搜打撤战局」会发生什么**：大厅里搜打撤的条目一律不可加入（悬停显示「已关闭」），服务端 `C2SMatchJoinPacket` 也会拒绝——**不是只改客户端**，所以不会出现「按钮亮着但进不去」。爆破不属于搜打撤，开关关掉时照常可玩。
- **DFS 开始游戏页那个绿色的「行前战备」按钮现在有反应了**。那个按钮一直是 DFS 自己画的，但点击钩子 `isPreBattleRepClicked(...)` 全 jar 零外部调用者——DFS 拿到 `true` 只 `return true` 把点击吞掉，等于留了个空插槽。现在点它会打开 B11c 的行前战备界面（配装 / 快捷购买 / 上次起装）。
- **`/dn dfs link` 可以查和改这个开关**：`/dn dfs link` 打印当前状态与配置文件路径，`/dn dfs link raid true|false` 直接改。
- **配置文件 `config/deltanexus/dfs/dfs_link.json`**，只有 `version` 与 `raid_enabled` 两个键；Web 编辑器里能校验（`version` 必须为 1、`raid_enabled` 必须是布尔）。
- **风险 / 已知限制**：① 「三角联结」页签是否真的出现在 DFS 设置界面里、开关是否真的渲染成开关（而不是输入框）**没有目视验证**——只有「`register()` 返回 true」这一个自动断言；② `DfsStartGameMixin` 用的是 `require = 0`，**注入失败时静默不生效**，玩家点「行前战备」会毫无反应且日志无报错；③ 「背景不透明」这条经用户 m11526 拍板**先不动，等看过界面再说**。
- 用户原话（m08885 第 5 条）：「联动 deltafoceskills（图1 的开关替换成「搜打撤战局」默认开、背景不透明；行前战备接入图2）」；拍板 m11526：图1 = 可进入地区（`HomeScreen`）、开关走 DFS SPI 挂「三角联结」页签、背景不透明先不动。

### B11c — 行前战备：配装 / 快捷购买 / 上次起装 / 购买弹窗（用户 m08885 第 4 条，2026-11-19）

- **能在一屏里配装和买装了**：大厅点「战备」打开独立全屏界面——左边胸挂（4×3）与背包（6×4）两个网格 + 口袋 + 快捷栏 + 主背包，右边交易行商品列表（可按分类翻）。槽位是真的容器槽位，能拖能放，网格占用语义与平时的装备界面完全一致。
- **点商品先弹确认窗**：商品名 / 单价 / 数量（`-` `+`，受该商品的限购数限制）/ 总价，确认后才真的下单。**这是用户明确要求的**（原话「涉及购买要弹窗」），因为快捷购买是「钱直接从账上扣」，误点一次就是真金白银。
- **买完直接穿在身上**：购买走的是正常交易流程（库存、价格、货币扣除全在服务端算），但买到的东西不会只躺在仓库里——立刻被搬到当前选中的格子；搬不下就留在仓库并提示「放不下」。
- **「上次起装」是「尝试」，不是「还原」**：点「保存当前起装」记下这一套（两件装备 + 口袋 + 快捷栏）；点「上次起装」会**去仓库里找**这些物品并搬回身上，仓库里没有的会明确告诉你缺哪几样。**不会凭空造出物品**——否则「保存一次全装 → 反复点还原」就成了复制漏洞。
- **快照跟着存档走**：保存的起装存在玩家数据里（`last_loadout`），退出游戏再进来还在；从没保存过时按钮是灰的，不会让你点了个寂寞。
- **风险**：`LoadoutScreen` 是第一个「自绘内容 + 真实容器槽位混排」的界面，槽位坐标与面板几何一旦错位，玩家会看到物品画在格子外面或点不到格子，而这两种都不会有任何报错——**这一屏必须目视手测**。
- 用户原话（m08885 第 4 条）：「行前战备：配装备/携带物品、点装备显示交易行对应物品=快捷购买、『上次起装』、涉及购买要弹窗」。

### B11b — 队长开始 / 队员准备 / 队伍人数门槛（用户 m08885 第 3 条，2026-11-19）

- **队长点「开始」，队员点「准备」**：大厅底部按钮从 5 个变 6 个——`刷新 / 战备 / 加入（队长时文案变「开始」）/ 准备 / 离开 / 关闭`。队里有人没点准备时，队长的「开始」是灰的，鼠标悬停能看到原因。
- **整队一起进局**：队长点开始 = 全队一起进，队伍整体占这张图的人数名额。**任何一个人进不去就全队都不进**——不会出现「一半人进了、一半人被拒」让你在局里找不到队友。
- **队伍人数和地图门槛对不上就进不去**：8 人队遇到「每队最多 4 人」的图，大厅那一行会显示「队太大」并说明原因；「每队至少 3 人」的图遇到 2 人队会显示「队太小」。**大厅每一行现在有六列**：名称 / 队伍或阻塞原因 / 你的准备态 / 状态 / 人数与门槛 / 倒计时。
- **队员不能自己发起**：队员点大厅的「加入」是灰的（必须队长点开始）。服务端也会再拦一次——客户端置灰只是提示，不是权限。
- **「战备」按钮先占位**：按钮已经在大厅上了，点它会提示「行前战备还没开放，下个版本就能用了」。真正的配装界面在下一批（B11c）。
- **风险**：这一批**没有任何一帧真实画面被看过**（无头环境）。按钮从 5 个变 6 个之后每个宽 65px，中英文案在这么窄的按钮里会不会被截断、六列行在 424px 里挤不挤，都需要目视确认。另外「偏好分队」这条逻辑本轮踩了一个真 bug（详见 `docs/STATUS.md` §3z 与 `docs/DECISIONS.md` D-60）——测试抓出来了，但它在真实对局里的表现同样没被看过。
- **用户原话（m08885 第 3 条）**：「改动加入对局逻辑：队长：按钮为"行前战备 → 开始"，队内其他人没有准备时无法开始。队员：按钮为"行前战备 → 准备"。」

### B11a — 队伍系统：建队 / 申请 / 审批 / 转让 / 解散（用户 m08885 第 2 条，2026-11-19）

- **能建队了**：按 **G** 打开队伍界面。没队时看到的是「全部队伍」列表 + 「建队 / 申请 / 关闭」；点了建队你就是队长。
- **能申请、能审批**：点别人的队发申请，队长在「待审批」区看到你的名字，点「批准」你才进队，点「拒绝」就没了。**不能自己进，也不能刷进已满的队**。
- **队长走了队不会散**：队长主动离队或断线，队伍自动转让给队里下一个人（**队 id 不变**，客户端不会失效）；队里只剩他一个人时才解散。
- **队伍上限进全局配置**：`config/deltanexus/match/global.json` 新增 `party` 组——`max_size`（默认 8，改 1–64 之间）与 `auto_assign_on_join`（默认 true，建队时的默认值，队长仍可单独改）。游戏内 `/dn config edit matchglobal` 的「队伍」组和 Web「战局·全局」页都能改。
- **大厅能看到每张图的人数门槛**：搜打撤大厅每行的人数列现在显示 `3/8  ·  4~8`（前者是当前人数 / 上限，后者是**这张图每队允许多人**）。8 人队看到「4~8」就知道自己进不去——真正的拦截在下一批（B11b）。
- **风险**：队伍是**会话级**的，服务端重启全部解散，需要重新建队。这是有意为之（持久化要处理「队长 30 天没上线」「上限调小之后超员的队怎么办」，收益不值）。另外**队伍界面没有任何一帧真实画面被看过**（无头环境），按钮位置与长用户名截断需要目视确认。
- **用户原话（m08885 第 2 条）**：「添加队伍系统：玩家可以申请加入别人的队伍，也可以离开队伍，队伍人数默认上限8人，可更改，如果队伍人数不符合战局要求就无法选择地图。」

### B11 — 出生点真随机 + 撤离点范围渲染与标记（用户 m08885，2026-11-17）

- **出生点不再是同一个**：战局实例是可复用的，而种子原来取 `createdAtMs`（`final` 字段）——打完一局回 IDLE、实例还挂在 `MatchManager` 上，下一局种子不变、玩家序号又归零，所以**每局落到同一个点**。现在每局在 `IDLE → QUEUED` 时重新取种子（`RaidMatchInstance.roundSeedMs`）。顺带发现 `java.util.Random` 对相邻毫秒种子高度相关（1ms 差时同点率 **100%**、1 秒 35.7%、60 秒 17.2%），用 SplitMix64 打散后六档全测稳定在 25.0%–25.6%。
- **撤离点范围能看见了**：条件满足的撤离点画**绿框**、条件未满足画**白框**；`box` 渲染线框，`cylinder` 在地面上渲染一个整圆（48 段）+ 四条竖直母线。绿/白的判据是「这个点的条件（拉闸/物品/货币）当前是否满足」，**跟你站在哪里无关**。
- **标记一个撤离点**：按 **V** 打开撤离点列表，点一行就标记它（再点一次取消）；右侧 HUD 面板里的撤离点行也能直接点。标记后屏幕上会出现一个 **fsq 图标**（穿透方块），下面显示实时距离；跨维度时图标落在屏幕中央上方并显示「其他维度」。
- **两个新开关**：HUD 编辑器里加了「撤离点范围框」与「撤离点标记图标」，都默认开。
- **风险**：范围框与图标**只有代码与单测，没有任何一帧真实画面被看过**（无头环境）。本轮还踩到一个「零报错但永远不显示」的坑（`AFTER_TRANSLUCENT_BLOCKS` 在 1.20.1 不被每帧派发），已修但**同样没目视确认过**——下次能开客户端时请先看这三样。
- **用户原话**：「出生点随机存在问题：不是真随机，连续2次进入对局都是同一个出生点」「使用绿（可以撤离）、白（不可以，或需要条件）来显示标注撤离点撤离范围，如果是box就渲染边框，如果是圆柱体就在地面上渲染一个圆。玩家可以点击右侧的撤离点来标记，标记之后呢，渲染该撤离点在屏幕上为一个图标……该图标可以穿透方块，并在下面显示距离」

### B10f — 进编辑器之前先选文件：多文件页不许替玩家猜（用户 m07554）

- **「终端里面战局的各项还是空」的真因**：`raid` / `bomb` 是多文件页，终端点进去时传空 `fileId`，服务端取 `listFileIds` 的**字母序第一个**——`example` 永远排在 `factory` 前面，而示例文件天生内容最少（1 个出生点、没有撤离点、hooks 全空）。玩家满屏空值，只会以为编辑器坏了。**编辑器本身读值是对的**（探针：`example` 34 字段 1 空 / `factory` 52 字段 1 空）。
- **新增「选哪个文件」界面**：`CfgFilePickerScreen`（自绘、与终端同风格），进编辑器之前先列文件让玩家挑；编辑器标题栏那个「点一下循环到下一个文件」的按钮也改成弹它。
- **判定抽成纯函数 `CfgSchemaProvider.needsFileChoice(List<String>)`**：真实文件数 > 1 才问，单文件页面的「只含一个空串」不算文件。
- **顺带修两处顺序/时序**：选文件排在「首次播放教程」之前（否则教程把人送进 example）；`wantedFile` 在清空 `pendingEditFile` 之前捕获（否则超时兜底会丢玩家选的文件）。
- **可感知变化**：点「战局」不再直接进编辑器，先让你选 `example` / `factory`；选过之后编辑器标题栏也显示当前文件名，随时能换。
- 验证：`FILES=492 EXIT=0` / GameTest **460 → 461**（+`fileChoiceOnlyWhenSeveralRealFiles`）/ jar 4,052,336 B / 1535 条目 / lang **1410 → 1413**；网络包 +0，注册项仍 84。

### B10e2 — 配置编辑器加固：占位符绝不落盘 + 错误必达 + 空集合可见（用户 m07170）

- **「保存成功但配置坏了」从此不可能静默发生**：服务端在 `applyEdits` / `mutateArray` / `mutateMapKey` 三处入口拦截「路径或键名里含未展开的占位符」（`points.<id>.shape` 这种），直接报「这是编辑器缺陷，请反馈」而不是写进文件。旧界面重挂 bug 曾在 `extract/points.json` 里造出一个键名就叫 `<id>` 的撤离点——现在这类历史坏键会在保存时被清掉，读快照时也不再显示。
- **错误终于能看见了**：`S2CCfgSchemaPacket` 的客户端处理器原来走 5 参 `ClientCfgState.set`，**把服务端的 `errors` 整个丢掉**。权限不足、未知页面、往返校验失败（「撤离点 X 解析失败，保存后会被丢弃」）全都显示不出来，玩家只看到一张空表单。改成 6 参重载，错误一路传到状态栏。
- **空集合不再是「一片空白」**：空数组 / 空字典现在会多一行 `§8` 说明。战局页的 `extract_points` 用专门文案讲清后果——「这个战局没有挂任何撤离点，进局后无论站哪儿都撤不出去」。原来空数组只画一个标题 + 「+ 新增一项」，和「读取失败」长得一模一样。
- **枚举越界不再被悄悄改写**：文件里的值不在可选项里时（手改过 / 旧版本残留），点枚举按钮会先提示「当前值 X 不在可选项里，点一下会改成 Y」，而不是静默跳到第一个选项（`shape` 会跳回 `box`，看起来就像「改了又变回去」）。
- **数值**：lang 1407 → **1410**（+3）；GameTest 459 → **460**（+`literalPlaceholdersNeverReachDisk`）；jar 4,044,196 → **4,047,433 B** / 1534 条目不变；协议仍 `dn6`、注册项仍 84（未新增网络包）。

### B10e — 配置编辑器占位符保存 + 撤离点规范化 + 开局倒计时（用户 m06619）

- **改配置能存住了**：之前所有「字典里的对象」（撤离点 `points.<id>`、战利品表 `tables.<id>`、世界规则 `by_dimension.<id>`、物品价值 `by_id.<id>` / `by_tag.<id>`、网格分类 `items.<id>`、物品尺寸 `<id>`）**一保存就整批被拒**——schema 用模板路径 `<id>`、界面拼真实键名，服务端要求完全相等，一条对不上就一条都不写。现在按占位符逐段匹配（段数必须相同）。**这是「把判定形状从 box 改成 cylinder，保存又变回 box」的真正原因**：根本没写进文件。
- **撤离点改坏几何不会静默消失**：保存时自动补齐 `display_name` / `dimension` / `shape` / `settlement` / `requirement` 与几何；box 与 cylinder 互转**取外接圆**（宁可范围略大让你能站进去）。真补不上时保存会直接报「撤离点 X 解析失败…保存后会被丢弃」，而不是默默丢掉。
- **开局有倒计时了**：准备阶段每秒在准星下方显示「战局 X 开局倒计时 Ns」，最后 10 秒的 10 / 5 / 3 / 2 / 1 秒额外在聊天框留一条。之前准备阶段完全静默。
- **编辑器会告诉你哪些字段没配**：文件里没写的字段，标签后面显示灰色「（未设置）」，不再只是空输入框（空框分不清「没配」和「配了空值」）。
- 数字：lang 1404 → **1407**（+3）/ GameTest 455 → **458**（+3）/ 网络包 +0，注册项仍 84 / 协议仍 `dn6`。

## 2. 按玩家可感知性分类

**1. 新玩法 / 新系统**
战局大厅与战局列表 / 摸金战局（出生点·撤离点·死亡盒）/ 物品价值与准入价值 / 撤离点与结算 / 爆破战局（下包·经济·商店）/ 战利品绑定容器 + 开箱自动逐格揭开（W21，W22 补随机铺格/剩货重开/类时长优先级）/ 弹甲分级与穿透 / 子弹分级与混合弹夹 / 9 根配置标记棒 / InfiniVerse 动态维度 / 游戏内配置页 `/dn config world`

**2. 既有功能的修改 / 重做**
旧客户端指令并入 `/dn` / 统一 HUD 重做（删世界状态）/ 子弹等级改左侧小方框 / 撤离点改右侧纯文字面板 / `M` 只开搜打撤 / 爆破大厅改独立键 / 撤离点新增队伍专属点 / 键位默认全不绑定 / 战局名与撤离点名改字面量 / 子弹伤害定值改倍率 / tooltip 改客户端渲染 / 战利品只认绑定容器 / 刷兵改在战局 JSON 里配 / 压弹改单发计时 + `R` 长按轮盘 / 电脑保险箱改战利品方块 / 配置目录迁移 / Web 五页去 RAW 化 / 游戏内配置页配色统一

**3. 修复**
撤离点拉杆按钮原本永不生效 / 大厅价值区间恒为 0 / 启用了战局却显示无战局 / C4 标记棒标题显示原始 key / 换弹没有动画 / 权限配置缺项 / 压弹提示位置不对 / 世界开关扩项后未接线 / 弹种同等级无法区分 / 勾选框整块纯金糊成一片黄（W18）/ 打开容器一片空 + reset 查不到记录（W20）/ 搜刮手感不像插件（W21）/ 战利品全挤在左上角 + 搜过的箱子打不开 + 类时长优先级不可调（W22）

**4. 纯内部 / 工程项**
配置分目录与 `.legacy.bak` / 旧弹甲文件自动清理 / 协议 `dn3→dn4→dn5→dn6` / TACZ 软依赖 / ModularUI 前置库与分层 / 重载入口统一 / Web 默认关闭只监听回环 / 术语与语言键统一 / 测试基线 286→395 / 文档同步

## 3. 逐条对照：用户当时要求 vs 我们实际做的

| 批次 | 用户原话要点 | 实际交付 | 是否按原话 |
| --- | --- | --- | --- |
| W12/W13 | 十四项反馈（`docs/PLAN-W13.md:17-30`） | 十四项逐条闭环，证据见 `docs/PLAN-W13.md` §1 | ✅ 逐条对应 |
| W14 | 「遍历 0.6.0 全部内容，从管理者、用户角度看有没有要优化/修改的地方」（`docs/PLAN-W14.md:16-18`） | A 正确性 7 项 + B 体验 8 项；C 批（命令树压缩/Web 页合并/移动端）未做 | ⚠️ 部分（C 批自留） |
| W15 | HUD 重做 / 入口彻底分开 / 撤离点队伍规则 / Web 拆页引导 / 价值区间（`docs/PLAN-W15.md:8-13`） | 五项全部落地 | ✅ |
| W16 | 「引入 UI 框架前置库…为后续配置游戏内可视化做准备」（`docs/PLAN-W16.md:8`） | ModularUI 接入 + 世界规则一页示范 | ✅（只做一页，属约定范围） |
| W17 | 「有点太丑了吧，可以与当前仓库色系统一吗」（`docs/PLAN-W17.md:8`） | `dn` 主题 + 三态外观 | ✅ |
| W18 | 「把 modularui 做成必需前置 / 勾选框边框≠勾选色 / 登记文档库 / 确认 0.6.0 更了什么」（m02470） | 前三项已落地；第四项 = 本文件 | ✅ |
| W19 | 七条反馈（Web 不自动启动 / 大胆切割旧版 / 容器标题可配置 / 搜空冷却 / openmode 补齐 / 游戏内第二配置页 / Web 文案瘦身）（m01413） | 七项全部落地；UI 重做（m03567「丑死了」「编辑表项也加上」）把条目编辑搬进游戏内 | ✅ |
| W20 | 「打开战利品容器没有东西，reset 提示没有搜刮记录，reset 除了【指标】【维度】还要【角1】【角2】【维度】与【维度】这两种方式」（m04977） | 三项全部修复：覆盖层门控 / 维度键 / reset 四形态 | ✅ |
| W21 | 「搜刮我不是要这种，要和插件的效果一样」（m05640） | 换成 PhatLoots 式开箱自动逐格揭开，物品留槽里自己拿，单格时长按物品类分级 | ✅ |
| W22 | 「物品的位置要随机分布，不要排在一起，容器被搜索过了也要可以打开，确保搜索无法被一下跳过…别人打开过的我再打开不会跳过（即每一个独立搜索进度）」（m06308）+「物品类与默认搜索时间的优先级可调」（m06309） | 随机铺格（Fisher-Yates）+ 搜过的容器可打开且摆回剩货 + `pause` 不推进时间/`resume` 重排轴 + 每人独立进度键 + `search_enabled`/`search_default_seconds` 与 `/dn class search` 指令 | ✅ |

**没有单条用户原话的批次**：W1–W6、W7（含收尾）、W9/W10、W11。这些是自驱的基座建设与重构——
如果用户对 0.6.0 不满，最可能是这几批里**用户没点过、但行为被改了**的部分（见 §4）。

## 4. 风险清单（交付前须知）

### 4.1 破坏性：协议版本

- `dn1→dn2` 在 0.2.0Beta；`dn2→dn3` 在 0.3.0Beta；`dn3→dn4` 在 0.6.0Beta（战局大厅 + 世界规则 + 加入回执）（`HANDOVER.md:538`、`HANDOVER.md:539`、`README.md:457`）
- `dn4→dn5` 在 W7（28 包 = C2S 14 + S2C 14）（`README.md:430`）
- `dn5→dn6` 在 W16（29 包 = C2S 15 + S2C 14）（`HANDOVER.md:536`、`README.md:376`、`src/main/java/com/deltanexus/system/network/PacketHandler.java:98`）
- 握手串必须固定，**不得**再引入「指纹/包表校验」——曾导致单人游戏 `Version test REJECTED`、无法进入世界，机制已整体删除（`HANDOVER.md:537`、`PacketHandler.java:108`）
- 装旧客户端被挡在外面属预期（`HANDOVER.md:805`）

### 4.2 破坏性：被删除的功能 / 指令 / 界面

- `/dn spawner` 与 Web 独立刷兵页已删（数据层保留）（`HANDOVER.md:434`、`HANDOVER.md:506`、`README.md:413`、`HANDOVER.md:782`）
- `/dn container give computer|safe` 已移除（`HANDOVER.md:430`、`README.md:151`）
- 保险箱密码锁 / 电脑解密的全部入口：`key.dn.open_safe_lock`、`key.dn.open_decrypt`、`/dn lock`、`/dn decrypt` 均已删除（`HANDOVER.md:498`、`HANDOVER.md:775`）
- 电脑 / 保险箱方块本身 W13 起不存在（`HANDOVER.md:245`、`HANDOVER.md:467`）
- HUD 世界状态（天气/昼夜/维度）整体移除，`world_status` 元素删除；旧 `hud.json` 里的 `world_status` 加载时忽略、保存时丢弃（`docs/PLAN-W15.md:21`、`HANDOVER.md:711`）
- Web 独立物品价值页被移除，价值改从物品 lore 价格行解析（`README.md:429`）

### 4.3 破坏性：被改语义的配置字段 / 文件

- `bullets.json` 的 `armor_damage`/`flesh_damage` 定值 → `armor_damage_multiplier`/`flesh_damage_multiplier` 倍率（旧字段按 `/3`、`/20` 自动迁移）（`HANDOVER.md:50`）
- `ammo_tiers.json` / `armor_tiers.json` / `rules.json` 已废弃，加载弹甲配置时一次性自动删除（删后回读校验）（`HANDOVER.md:468`、`HANDOVER.md:786`）
- 配置分目录：9 个已知配置搬家，旧文件改名 `.legacy.bak`，新位置已存在则以新为准（`HANDOVER.md:479`）
- `puzzle_containers.json` 里 `deltanexus:computer|safe` 旧条目加载时过滤（`HANDOVER.md:467`）
- 战局 `display_name`、撤离点 `display_name` 改写字面量，旧 `match.*`/`*.name`/`match.extract.<id>` 键回退成 id（`HANDOVER.md:794`、`README.md:417`、`README.md:400`）
- 键位默认全部不绑定（仅 `R` 保留），旧玩家的键位习惯会失效（`README.md:408`、`docs/PLAN-W14.md:29`）
- **TACZ 原换弹键被按名解绑并写入 `options.txt`，卸载本模组后玩家需在控制里手动恢复 `R` 键**（`HANDOVER.md:777`）

### 4.4 已知问题 / 未做项

- Web 页面未做人工浏览器回归，建议装新 jar 人工点全部页面（`docs/STATUS.md:35`）
- 服务端/客户端 UI 目视手测未做（HUD 三面板/大厅/撤离点无 GameTest 覆盖）（`docs/STATUS.md:36`、`docs/STATUS.md:73`）
- 游戏内配置页未目视手测，GameTest 只覆盖「缺库降级」（`docs/STATUS.md:37`、`docs/PLAN-W17.md:93`）
- C 批（命令树压缩、Web 页合并、移动端布局）未做（`docs/STATUS.md:75`、`docs/PLAN-W14.md:97`）
- 游戏内配置页目前只有「世界规则」一页，战局/撤离点/战利品/弹甲仍在 Web（`docs/STATUS.md:76`、`docs/PLAN-W16.md:107`）
- 旧界面 20+ 个原版 `Screen` 未迁移到 ModularUI（`docs/STATUS.md:77`）
- `PuzzleContainerBlockEntity`/`PuzzleContainerMenu`/`PuzzleSessionService` 死代码未删（`docs/STATUS.md:74`）
- 战利品绑定存 `SavedData`：`/setblock`/爆炸/其它模组移除方块会留 stale link，无世界 tick 扫描，只能 `/dn loot unbind` 清理；`tiered` 字段已解析但暂不参与掉落（`HANDOVER.md:776`）
- 压弹计时不改 TACZ 整体换弹时长；同一玩家同时只排队 1 发；等级轮盘不暂停游戏（`HANDOVER.md:777`）
- 拉杆需与撤离点同维度，无点位组则需求永不满足（`docs/PLAN-W14.md:78`、`HANDOVER.md:791`）
- W1–W18 全部改动**未提交**（用户未要求提交）（`docs/STATUS.md:11`）
- 文档陈旧：`/dn hud` 元素列表仍写着 `world_status`（`README.md:150`、`HANDOVER.md:435`）；README 指令表仍列 `/dn container give`（`README.md:151`）

## 5. 需要用户逐项指认的部分

用户说「对于 0.6.0 更新的大部分版本内容我很不满意」（m02470）。本文件只负责把「改了什么」摆清楚，
下面几处是**最可能引起不满、且没有用户原话支撑**的改动，建议优先确认：

1. **W7 收尾删掉保险箱密码锁 / 电脑解密**（含两个调试按键与 `/dn lock`、`/dn decrypt`）——是玩法被拿走，不是优化（`HANDOVER.md:498`、`HANDOVER.md:775`）。
2. **W13 删掉 `/dn spawner` 与 Web 独立刷兵页**，刷兵改到战局 JSON（`HANDOVER.md:434`）。
3. **W14 键位默认全部不绑定**，旧玩家键位习惯失效（`README.md:408`）。
4. **W7 删掉 Web 独立物品价值页**，价值改从 lore 解析（`README.md:429`）。
5. **W15 删掉 HUD 世界状态（天气/昼夜/维度）**（`docs/PLAN-W15.md:21`）。
6. **TACZ `R` 键被按名解绑写入 `options.txt`**（`HANDOVER.md:777`）。
7. **C 批没做**：命令树压缩、Web 页合并、移动端布局（`docs/STATUS.md:75`）。
8. **游戏内配置页只有一页**（`docs/STATUS.md:76`）。

## 6. 用户明确表达过的原话

| ref | 原话 | 出处 |
| --- | --- | --- |
| m00001 #1 | 「子弹等级不显示？不会要进战局才显示吧」 | `docs/PLAN-W13.md:17` |
| m00001 #2 | 「搜打撤/爆破入口分开，世界规则也分开」 | `docs/PLAN-W13.md:18` |
| m00001 #3 | 「压弹提示不像交易行/工作台那样在上方统一提示」 | `docs/PLAN-W13.md:19` |
| m00001 #4 | 「接入并发模组（InfiniVerse）」 | `docs/PLAN-W13.md:20` |
| m00001 #5 | 「刷兵改为搜打撤子系统，世界/时机由搜打撤配置」 | `docs/PLAN-W13.md:21` |
| m00001 #6 | 「打任意方块给战利品，连锁绑定删掉，只绑定容器用」 | `docs/PLAN-W13.md:22` |
| m00001 #7 | 「弹甲系统：每个弹种×每个等级独立倍率；同等级不同弹种 R 键可区分」 | `docs/PLAN-W13.md:23` |
| m00001 #8 | 「搜打撤/爆破不要放在 admin 下，直接 /dn 根指令」 | `docs/PLAN-W13.md:24` |
| m00001 #9 | 「`/dn ballistic ammo` 残留无用文件（ammo_0 等）」 | `docs/PLAN-W13.md:25` |
| m00001 #10 | 「还残留保险箱、电脑方块」→ 用户选择「直接清掉」 | `docs/PLAN-W13.md:26`、`docs/DECISIONS.md:67` |
| m00001 #11 | 「C4 安放点标记棒标题有问题」 | `docs/PLAN-W13.md:27` |
| m00001 #12 | 「标记棒/辅助物品功能太少」（澄清：界面标题/提示全是英文键） | `docs/PLAN-W13.md:28` |
| m00001 #13 | 「战局名为什么用翻译键」 | `docs/PLAN-W13.md:29`、`docs/DECISIONS.md:39` |
| m00001 #14 | 「启用了战局，玩家界面显示没有战局」 | `docs/PLAN-W13.md:30` |
| m00001 | 「引入 UI 框架前置库用于更好的开发 UI，并为后续的配置游戏内可视化做准备」 | `docs/PLAN-W16.md:8`、`docs/DECISIONS.md:165` |
| m00001 | 版本号须保持 `0.6.0Beta`，未授权不得改 `mod_version` | `docs/DECISIONS.md:81` |
| m01425 | 「撤离点的拉杆不只是拉杆，按钮也行」 | `docs/PLAN-W14.md:16`、`docs/DECISIONS.md:109` |
| m01425 | 「其实我感觉现在还是怪怪的，界面有中英混合，设计有点复杂，使用有点不佳，请你遍历所以 0.6.0 版本的内容，看看 0.6.0 版本所有地方，从管理者、用户的角度看有没有要优化/修改的地方」 | `docs/PLAN-W14.md:16-18`、`README.md:395` |
| m02081 | HUD 重做；「占据者目前无法为不同队伍设置独立撤离点」；「价值区间一直显示 0；网页端把价值上限填成 0～正无穷时保存失败」；「战局/爆破现在只靠大厅页签分开，要入口彻底分开」；Web 拆页 + 编辑更简洁 + 使用引导；新 UI 文字/贴图不要错位 | `docs/PLAN-W15.md:1`、`docs/PLAN-W15.md:8-13` |
| m01452 | 「有点太丑了吧，可以与当前仓库色系统一吗」 | `docs/PLAN-W17.md:8`、`docs/DECISIONS.md:188` |
| m02470 | 「把modularui做成必需前置吧…勾选框的边框颜色要和勾选颜色不同，不然config world的界面连着一片黄色方块，这点写入工程谨记或事故…对于0.6.0更新的大部分版本内容我很不满意，跟我确定一下0.6.0版本都更了什么」 | 本文件 §1/§2 |
| m02607 | 「注意，0.6.0版本都更了什么的结果需要写入文档」 | 本文件 |
| m07972 | 提速约定（少猜多问、每轮最多一次编译/一次全量 GameTest） | `AGENTS.md:88` |
| m03567 | 「丑死了」（`/dn config loot` 界面）+「编辑表项也加上」 | W19 UI 重做，见 §1 W19 段 |
| m04977 | 「打开战利品容器没有东西，reset提示没有搜刮记录，reset除了【指标】【维度】还要【角1】【角2】【维度】与【维度】这两种方式」 | W20，见 §1 W20 段 |
| m05640 | 「搜刮我不是要这种，要和插件的效果一样」 | W21，见 §1 W21 段 |
| m06308 | 「没有问题，物品的位置要随机分布，不要排在一起，容器被搜索过了也要可以打开，确保搜索无法被一下跳过：打开容器后马上关闭再打开不会跳过搜索（原插件有这个bug），别人打开过的我再打开不会跳过（即每一个独立搜索进度）」 | W22，见 §1 W22 段 |
| m06309 | 「物品类与默认搜索时间的优先级可调」 | W22，见 §1 W22 段 |

> **ref 复用歧义**：`m00001` 在两处被用作不同批次的来源——W12/W13 的十四项反馈（`docs/PLAN-W13.md:13`）
> 与 W16 的 UI 框架需求（`docs/PLAN-W16.md:8`）。若要精确溯源应复核原始会话编号。
