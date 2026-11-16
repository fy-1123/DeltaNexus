# 三角联结（DeltaNexus）交接文档

  版本：0.6.0Beta（Forge 1.20.1 / Minecraft 1.20.1，兼容 Mohist 混合服务端）
  模组 ID：`deltanexus`｜显示名：三角联结｜指令：`/dn`｜日志前缀：`[DN]`｜许可：**MIT**（见根目录 `LICENSE`）

---

## 一、项目概述

三角联结是一个**制造 + 仓库 + 格子格式背包 + 装备物品化**整合型 Mod，核心设计哲学：

- **配置热加载**：配方/升级树/工作台/权限/安全箱限制全部 JSON 化，`/dn reload` 即时生效；
- **时间戳驱动**：制造任务零 Tick 依赖，离线照常计时（时间戳差计算）；
- **增量网络包**：同步包只发轻量字段，仓库物品走容器标准同步；
- **格子格式背包**：背包/仓库/安全箱及全部 ≥9 格容器按物品占用尺寸
  网格化整理、跨格渲染、R 键旋转、物品「类」背景色。
- **装备物品化**：胸挂（4×3）/背包（6×4）本体是物品、内容存在物品自身 NBT，随物品被丢弃/交易/搬运；
- **视觉风格统一化**：UI配色沿用仓库界面的战术主题；
  `/dn gear` 配置与装备，`/dn perm` 第六类 `gear` 独立授权。

### 版本历史

**1.0.0Alpha~2.0.6Alpha版本仅为内部版本，现以0.1.0Beta版本为基准，之后的版本号请以0.1.0Beta为基础**

| 版本                    | 内容 |
|:----------------------| :--- |
| 1.0.0Alpha~1.1.0Alpha | 制造台 + 仓库翻页 + 安全箱 + 权限管理 + Web 编辑器基线 |
| 2.0.0Alpha            | 格式背包模块 |
| 2.0.1Alpha            | 仓库翻页→滚轮滚动（12 行视口）、安全箱升级树行列制、网格性能与放置校验 |
| 2.0.2Alpha            | 特勤处独立升级界面、格式背包配置指令/Web、无处可放回指针、同类叠加 |
| 2.0.3Alpha            | 特勤处 V 键+独立权限、安全箱行列形状渲染、材料识别仓库、物品类背景色、非左上角捡起 |
| 2.0.4Alpha            | 死亡备份恢复、12 行视口、放置自动旋转、旋转可绑键、特勤处打开修复、安全箱跨格渲染修复 |
| 2.0.5Alpha            | 死亡重生兜底、base_slots 迁移与登录补齐、旋转按键改屏幕事件、1×1 类色渲染、撤销点击移动 |
| 2.0.6Alpha            | Web 权限页特勤处支持、登录补齐强制 12 行、类命令顶层别名、死亡备份日志 |
| 0.1.0Beta             | 项目更名 **三角联结（DeltaNexus）**：modid `deltanexus`、指令 `/dn`、日志前缀 `[DN]`、包名 `com.deltanexus.system`、配置目录 `config/deltanexus/`、NBT 键 `deltanexus.*`；旧档与旧配置视为不兼容 |
| 0.2.0Beta             | **交易行 + 仓库卖出/回收 + 货币改造 + 数据安全**（本版本一次性发布，此前误记为 `3.0.0Alpha`/`3.1.0Alpha` 的内容全部归入本行）：<br ①**交易行（系统商店）**：目录默认空、管理员逐件上架并自定价格；价格三模式 fixed/formula/code（Rhino JS 受限沙箱统一执行）+ ctx 库存/时间/方向/feed 变量；Feed SPI（私有 moligod companion 仅服务端注册外部价格源）；匹配模式 id/full_nbt/partial_nbt，`ignore` 弃用 → **`specified`（指定键名与对应值）**；商品**耐久度要求**（默认关，= / < /   / <= /  = 比较剩余耐久，可与匹配模式共存）；库存上下限 + 补货；买入落玩家仓库（格式背包空间判定，不足禁买并提示）；`/dn open trade` + 未绑定按键 + `trade` 权限 + `/dn trade` 管理指令 + Web 交易行页；<br ②**仓库界面卖出（回收）**：来源 = 仓库 + 背包/快捷栏 + 安全箱（`C2STradeSellPacket` 增 source）；出售模式多选（左键整堆 / 右键 1 个）+ 二次确认、可回收/选中高亮、tooltip 回收价、预计总额；服务端权威逐项结算（匹配优先级 / 库存上限 / 价差保护 / 计分板加分 / 失败跳过汇总）；客户端 id 分桶索引 + NBT 预解析 + 视口结果缓存；<br ③**货币改造**：默认计分板并自动创建 `dn_money`，移除 item 物品货币（旧配置自动迁移）；<br ④**数据安全**：tick 濒死检测 + 死亡事件 + 登出快照（覆盖 `setHealth(0)` 等绕过 `LivingDeathEvent` 的路径）、备份绝不空覆盖、Clone/重生/登录恢复且**恢复后保留备份**、仅管理员重置才清备份；<br ⑤协议 `dn1 → dn2`（客户端与服务端必须同版本）；⑥许可改为 **MIT** |
| 0.2.1Beta             | **出售交互修复（三项）**：<br ①**「取消」语义**：仓库界面进入出售模式但未选中任何物品时，按钮文字为「取消」（新增 lang 键 `gui.dn.trade.sell.cancel`），点击即 `clearSellState()` 退回正常存储功能——原实现在出售模式下按钮仍写「出售」，用户无从得知点它会退出；<br ②**按钮不再压格子**：槽位物品区 16×16、而槽位底图（含边框）18×18 且向右下各多 2px，原按钮按物品区定位（`whY+214`）会重叠仓库最后一行格子；现按外框对齐为 `(whX+2, 行信息条顶边+1, 54, 17)`，行信息条顶边 = `whY + 已解锁行数(≤12)*18`（新增 `infoStripY()`：面板按解锁行数绘制，固定偏移会让低等级玩家的按钮悬在面板外），行信息/预计总额文字同步为 `infoStripY()+5`；<br ③**出售模式冻结物品**：`WarehouseScreen.slotClicked` 在出售模式下直接 return（屏蔽左/右键取放、Shift 快捷移动、数字键换位、Q 丢弃，不管物品能否回收），`mouseClicked` 在出售模式下吞掉一切点击（槽位外点击也不会把光标物品丢进世界）；`GridClientRendering` 的全局拦截（跨格「非左上角捡起」`C2SPickupGridStackPacket`、R 旋转光标物品）也加了 `WarehouseScreen#isSellMode()` 判断 |
| 0.3.0Beta             | **格式背包（格子背包）内核重写**——按《0.3.0Beta格子背包系统重写文档.md》落地（以代码实际为准）：<br ①**架构**：`grid` 拆为 `grid.core`（`GridDim`/`UsableMask`/`StackSnapshot`/`GridContext`/`GridSolver` 纯函数求解/`SolvePlan`/`GridMutation` 事务写入/`GridLockManager` 顺序锁/`GridService` 脏标记与生命周期）与 `grid.adapter`（`MenuGridAdapter`/`HandlerGridAdapter`/`InputGate`/`GridInputRedirect`/`GridRenderAdapter`）；`InventoryGridHandler` 从 758 行单体降级为**门面**（保留 0.2.x 全部静态入口 + 3 个事件订阅）；<br ②**菜单层统一点击重定向**：`GridAwareMenu`（`WarehouseMenu` 继承）在 `clicked`/`quickMoveStack` 把占位物格解析到主格，客户端在 `WarehouseScreen`/`BackpackScreen`/`DnContainerScreen` 的 `slotClicked` 同样重定向——PICKUP/QUICK_MOVE/SWAP/THROW/QUICK_CRAFT 全路径覆盖，修掉「点击非主格格子导致主格瞬移」；<br ③**索引口径统一**：占位物 `master_slot` 改为记录**容器索引**（旧版混用菜单索引，仓库滚动一行即全部失配 → 每滚一次重写整片占位物），解析时按容器索引反查菜单槽位；<br ④**占位物只存在于运行态**：`PlayerDataImpl.buildTag()` 落盘前清理（自动保存/备份/Clone 均覆盖）、登录与重生扫描清除、`isEmptyData` 不再把「只有占位物的仓库」当进度（避免阻断死亡备份恢复）；仓库/安全箱 Handler 覆写 `extractItem`/`insertItem`/`isItemValid` 守卫占位物格；<br ⑤**容器显式注册**：`GridRegistry` + `common.toml` 的 `registered_containers` / `legacy_any_container`（默认 false = 未注册的模组容器不再接管，原版 ≥9 格容器与玩家背包/仓库/安全箱为内置注册）+ `/dn grid containers|register|unregister`；<br ⑥**渲染修正**：跳过 `!slot.isActive()`、去重键改「容器身份 + 容器索引」（旧键跨组撞车导致偶发少画两格）；grid 包不再引用任何屏幕类（`InputGate` 接口注册出售模式）；<br ⑦**旋转**：标记改 `deltanexus.grid.rotated`（读取永久兼容旧键 `deltanexus.is_rotated`），`RotationPacket` 补权限/门闸/网格容器校验，`GridTags.stripped()` 供交易与管道比较剥离网格键；<br ⑧**网络包校验补强**：`C2SPickupGridStackPacket` 校验容器/光标为空/出售门闸并按容器索引解析主格；<br ⑨新增 `GridRegressionTests`（7 个内核 GameTest：足迹与占位物、锁定格重排、旋转落位、同类合并、孤立占位物清理、精确数量回退、旋转键迁移与剥离）；<br ⑩**协议 `dn2 → dn3`**：新增 C2S `C2SSellModePacket`（进入/退出出售模式），出售模式改为**服务端权威**——`WarehouseMenu.setSellMode` + `GridAwareMenu` 门闸冻结一切物品移动，`InputGate.serverSellMode` 同样拦住跨格拾取与 R 旋转；屏幕关闭/菜单销毁/断线自动解除；<br ⑪**止血三步（同版本内，针对复制/重叠）**：①**不再每 tick 重排**——每 tick 只做只读一致性校验 `GridIntegrity.check`（越界/跨锁定格/跨口袋分区/足迹重叠/缺占位物/孤立占位物），不一致才收敛一次，空闲零写入；②**事务原子化**——`GridMutation` 与 `GridService.placeInto` 改为「影子数组 + 逐项 CAS（源格内容未变 + 目标足迹空闲或属自己旧占位物）+ 守恒校验（总量不变）+ `ItemStack` 实例共享校验 + 只写变化格」，任何一项不过关即**整体放弃写入并打 ERROR**；占位物改为按影子**实际内容**重新推导（不再照抄计划 owner 表）；③**几何判定唯一化**——手动放置/整理/交付/买入预演共用同一 `GridContext` 足迹判定；新增 5 个安全网 GameTest（过期计划不复活物品、不覆盖已占足迹、事务守恒、几何违规判定、守恒/共享工具自检）；调试开关 `-Ddeltanexus.grid.debug=true`；<br ⑫**第二阶段：布局显式化（随 dn3 一并发布）**——新增 `GridLayout.derive(ctx, cells)` 作为**全模组唯一几何推导**（求解/占位物重建/一致性校验/下发客户端四处共用）；新增 S2C `SyncGridLayoutPacket`（菜单打开与布局变化时下发锚点槽位+宽高+旋转+行宽，指纹相同不发包、玩家侧版本单调）；客户端 `GridLayoutClient` 驱动渲染与点击重定向（无布局时回退占位物 NBT），消除「客户端自行推导几何」造成的假性复制/重叠；新增 2 个布局推导 GameTest；<br>⑬**第三阶段：去掉占位物（协议仍 dn3）**——①`GridMutation` <b>只清不写</b>占位物（足迹非主格=普通空格，旧残留按历史数据清除）；②`GridLayout.derive` 不再把「足迹格为空」判为违规，只把残留占位物判为待清理；③点击重定向改由布局承担：服务端新增 `GridService.anchorSlotOf(menu, slot)`（与下发布局同一份推导）作为 `GridAwareMenu.resolveMaster` 的首选，占位物 NBT 仅兜底；④新增 `GridFootprints.covered(handler, slot, width)` 作为外部写入**软闸**，仓库/安全箱 `insertItem`/`isItemValid` 拒绝落在足迹内的插入（管道/漏斗/其他模组）；⑤决策：**旋转标记继续存物品 NBT**（稳定性优先：随物品走、不引入槽位侧表、不会因移动/滚动/重连失配）；⑥Shift 快捷移动仍可能先落进足迹格，由下一次收敛**合法位移**（只移动 + 守恒校验）纠正，不复制不覆盖 |
| 0.4.0Beta             | **刷兵系统（零活动设计）**——按《0.4.0beta刷兵系统设计方案.md》落地（以代码实际为准）：<br ①**零活动**：不监听事件、不自动刷兵、无冷却/定时/波次，仅在收到执行请求时刷一次并立即结束；<br ②**配置分层**：全局配置 `global.json`（总开关 `enabled`、黑名单世界 `blacklisted_worlds`、上限）与 `logging.json`（日志级别/控制台/文件开关）；世界级配置 `spawners.json`（刷兵器）与 `pointgroups.json`（点位组）按**世界文件夹路径缓存**到 `config/deltanexus/spawner/<world>/`；<br ③**指令**：新增 `/dn spawner` 子指令树——`new/del/list/info/set/nbt/point/group/run/preview/dry-run/log`，权限 `2`；热加载挂在现有 `/dn reload` 上（`SpawnerManager.reloadAll` 重载全部世界配置，不重启即生效）；<br ④**执行**：`SpawnerService.run/preview/dry-run`——校验实体池→全局限制（实体数/TPS/内存/黑名单）→条件（难度/在线玩家数）→点位与数量（`count` 支持 `per_point` 区间）→安全寻位（坚实地面/熔岩水规避/最大尝试）→应用 NBT/行为/粒子/音效/命令；<br ⑤**Zero-Activity 日志**：执行全程按 `logging.json` 输出到控制台与 `logs/deltanexus/spawn/<日期>.log` |
| 0.4.1Beta                | **Web 编辑器可用性大改 + 代码审查与文档更正**：<br ① 记住上次活跃页签（`dn_activeTab`）、`Ctrl+K` 全局搜索（配方/工作台/商品/玩家，定位高亮）、右上角「下载配置」全量 JSON 备份；<br ② 配方与交易商品列表分页 + 密度列与筛选；配方行内勾选**批量改耗时/等级**（新增 `/api/recipe/batch`）与**一键复制**新 id（新增 `/api/recipe/copy`）；<br ③ Bug 修复：`recipeBatch` 单字段 NPE、复制 id 校验统一小写、页签白名单防注入、下载延迟 revokeObjectURL；<br ④ README/HANDOVER 更正（产物名 0.4.1Beta、补刷兵配置目录/指令/目录树、删重复按键行） | 
| 0.4.2Beta             | **工作量台倍率改为速度倍率 + Web 编辑器重写 + 交易行价格优化**：①`/dn setting speed` 语义由「工作量台倍率」改为「制造**速度**倍率」；②Web 编辑器全面重写为侧边栏导航；③交易行价格求值优化；④仓库行数上限提升至 256 |
| 0.5.0Beta             | **格子背包内核重写 + 装备物品化 + Web 统一物品选择器 + 权限第 6 类**（以代码实际为准）：<br ①**内核重写**：`GridStore` 成为格子容器唯一一等公民存储模型（`final class`，只存锚点 `LinkedHashMap<Integer,GridEntry>`、占用由 `footprint/occupancy` 现算、唯一写入口 `place/take/move/rotate/compact` 走「影子推演 → 不变式 → 守恒 → 提交或整体放弃」、`validate()` 任意时刻可判定、返回 `record Result(ok,reason,revision,taken)`）；条目改为不可变 `GridEntry`；存档统一 `GridNbt`（`format_version:1`，旧平铺首次加载自动迁移并保留 `.bak`）；`GridHandlerBridge` 重写并**从 `grid/v2/` 迁到 `grid/` 根**作为仓库/安全箱接线层（`extends ItemStackHandler`，调用点零改动，`serializeNBT()` 走 `GridNbt`，`deserializeNBT` 优先新格式、回退旧平铺迁移；构造期不回调 `Access`，持有者构造完成后 `refreshUsable()`）；新增 `StoreContainer` 把「只存锚点」模型暴露成原版 `Container`；<br ②**统一 NBT 标记 `GridMarker`**：单命名空间复合标签 `{ DeltaNexus: { rot, gear } }`，历史键 `deltanexus.grid.rotated`/`deltanexus.is_rotated`/`deltanexus.is_slave`/`deltanexus.master_slot` 只读兼容且**不再新写**；<br ③**装备物品化**：胸挂 `rig`（默认 4x3）/ 背包 `backpack`（默认 6x4，上限 9x6）为物品，容纳内容随物品 NBT（`GearData`）；新增 `GearKind`/`GearConfig`/`GearPolicy`/`GearData`/`GearService`/`GearMenu`/`GearScreen`/`GearSlot`/`GearClientState`；统一裁决入口 `GearService`（`insertIntoGear` 先胸挂后背包 / `insertInventory` 只在前 `GearPolicy.KEEP_SLOTS` 格找位、溢出进装备 / `moveToAllowed` Shift 快捷移动跳过被屏蔽格）；右键打开（物品自带右键行为则让位，按类反射缓存 `OWN_USE`）；新增 `/dn gear set|remove|list|equip|unequip|open`（+`help`，权限 2）；新增 C2S `C2SOpenGearPacket`、S2C `SyncGearPacket`；<br ④**权限第 6 类 `gear`**（六类型：warehouse/workbench/special/safe_box/trade/gear），`features` 硬开关（禁用后无法使用任何 mod 功能、UI 恢复原版）；<br ⑤**Web 统一物品选择器**：在线玩家/创造标签页物品数据 + 服务端物理解析；<br ⑥**清理废弃物品**：充能核心/附魔核心等，删除 `GridEnchantments`、`OverdriveUtils`、`grid/enchantment/` 子树；<br ⑦**Mixin**：新增 `mixin/`（`InventoryMixin`/`MenuMixin`/`SlotMixin`）+ `deltanexus.mixins.json`，`build.gradle` 补 dev 启动参数 `--mixin.config` 与 MANIFEST `MixinConfigs`；<br ⑧**Web 编辑器刷兵配置页（0.5.0Beta）**：侧边栏新增「刷兵系统」页——全局保护（`GlobalConfig` 总开关 / 黑名单世界 / 四类上限）、日志（`LogConfig` 级别 / 开关 / 文件路径）、世界层刷兵器与点位组（`Spawner` 全字段：实体或加权实体池、`count`（`3-6` / `per_point:2`）、点位名或 `group:组名` 引用、难度与在线人数条件、安全检测、生成后行为、实体 NBT JSON）；每行可**预览 / 干跑 / 执行一次**（零活动）；**从在线玩家取坐标**：概览与 SSE 的玩家条目新增 `dimension/x/y/z/yaw/pitch`，点位可「取该玩家坐标」或「以该玩家为点位」（维度与执行维度不一致会提示）；新增接口 POST `/api/spawner/global|logging|world/save|action|reload`、GET `/api/spawner/registry`（实体/粒子/音效 id 建议）与 GET `/api/players/positions`；世界层保存为**按名合并**（只删除 `removed_spawners` / `removed_groups` 显式列出的条目），避免两个管理员交替编辑互相覆盖；新增 GameTest `WebEditorSpawnerTests`（载荷结构 / 合并与落盘读回 / 玩家位置字段）；<br ⑨**体验与数据修复（同版本内）**：<br>a.**统一提示层** `DnOverlayTooltips` + `DnTooltipPass`（`ScreenEvent.Render.Post` 最低优先级）——提示不再在原版时机绘制（会被跨格大图标 z≈550 盖住而「看起来没有内容」），改为所有网格渲染之后、z 抬 1000 绘制，并顺带重绘光标物品（原 z≈382 同样会被大图标盖住）；<br>b.**人物预览不再压住窗口**：`DnUiTheme.drawPlayerPreview` 画完角色后清一次深度缓冲（模型会写入比 GUI 平面更靠前的深度值），装备浮动窗口整体再抬 z=900；<br>c.**口袋 / 快捷栏口径纠正**（此前正好相反）：口袋（主背包前 5 格）只收 1x1 普通物品，快捷栏默认 `0-8:ANY`——任意大小都能放进快捷栏（旧配置里的历史默认值 `0-3:ANY,4-8:GRID` 按新默认处理）；<br>d.**装备禁入区**：安全箱（`SafeBoxSlot` + `safeBoxClick` + `GridHandlerBridge.Access.accepts` 三层）与任何口袋（`GridSizes.pocketAccepts` + `GearService` 插入/合并入口）都不接受胸挂/背包；<br>e.**套包（嵌套装备）只接受胸挂/背包**：`GearGridService.applyGridClick` 在 `containerDepth > 1` 时拒绝普通物品（否则内层装备再也取不出来）；<br>f.**嵌套窗口级联收起**：`GearWindowState.validateAll` 逐层校验路径，上层容器里那件装备被取走后其窗口（及下级）立即关闭；<br>g.**装备内容数据安全**：`GearData.write` 不再因「物品未登记为装备」而静默丢弃写入、`GearData.read` 对缺少格式标记的内容块容错读取；`GearMenu` 写回改为「每次重新取当前已装备的那一件」（不再写回构造菜单时捕获的旧栈）；`SyncSafeBoxPacket` 增带 `carriedMenuId`，客户端只在菜单匹配时套用服务端光标栈（修掉容器界面里光标物品被抹成空的错位）；新增 `GridRegressionTests.gearContentsSurviveContainerRoundTrip` 覆盖「放进容器 → 拿出来 → 存档往返」；<br>h.**嵌套「空」改为递归判定**：`GearNest.isEmpty` 现在递归到叶子——里面只装着（同样空的）胸挂/背包时也算空，因此「装着空背包的背包」可以放进当前装备的背包（旧实现只数条目数，把它误判成有东西而拒绝嵌套）；新增 GameTest `nestedEmptyGearCountsAsEmpty`；<br>⑩**协议仍为 `dn3`**（`SyncSafeBoxPacket` 增 `carriedMenuId` 字段，属同一未发布版本内的载荷调整） |
| 0.5.1Beta             | **修复与新增（24 项）**：<br>①**界面内反馈**：新增 `DnScreenFeedback` 标记接口 + `DnFeedbackPass` 重绘层（`ScreenEvent.Render.Post` 最低优先级，经 Mixin `GuiAccessor` 读取原版动作栏文本 `overlayMessageString/overlayMessageTime`），把动作栏提示重绘到面板/覆盖层之上，修复「界面内反馈被面板盖住」；`SpecialOpsScreen`/`ManufactureScreen`/`TradeScreen`/`WorkbenchScreen` 等已 `implements DnScreenFeedback`；<br>②**价格 lore（虚 lore）**：改为客户端 tooltip 实时渲染，**不改动物品 NBT**——服务端新增 `server/LoreRuleService`（登录 `CapabilityAttacher`、`/dn reload`、规则变更经 `PacketHandler` 下发 S2C `SyncLoreRulesPacket`）把「价格开关 + 全局 lore 规则」快照送到客户端；客户端 `client/LoreTooltipHandler`（`@Mod.EventBusSubscriber(Dist.CLIENT)` 订阅 `ItemTooltipEvent`）在任意 tooltip（原版背包/箱子/JEI/其他 mod 界面）绘制前实时追加 `§6<关键字>§r: §e<价格>`（关键字 `ModConfig.price_lore_keyword` 默认「价格」）；价格来自客户端 `TradePriceIndex`（按 `TradeClientState.revision()` 缓存，匹配优先级 `full_nbt > partial_nbt > id`，同优先级按 market → sell → buy 取首个有效价），服务端不再写入/清理任何 `display.Lore`；<br>
③**全局 lore（虚 lore）**：新增 `config/GlobalLoreConfig`（`config/deltanexus/global_lore.json`，`version:1`，热加载，首启生成空规则表）——`static final class Rule extends NbtSpec`（`id`/`enabled`/`item`/`match_mode`/`nbt`/`match_keys`/`lore[]`）按「物品 ID + NBT 规格」命中后追加 `lore` 行（`§` 颜色），随 `SyncLoreRulesPacket` 下发、由客户端 `LoreTooltipHandler`（复用 `NbtSpec` 匹配）在 tooltip 绘制时实时追加；<br>④**补全缺失材料**：新增 C2S `C2SCompleteMissingItemsPacket(boolean safeBox)` → `ManufacturingService.completeMissingItems(ServerPlayer, boolean safeBox)`——按下一级升级（`UpgradeConfig.next/safeNext`）的 `RequiredItem` 缺失量，从已上架可买商品中经 `TradeService.bestBuyGood(goods, proto)` 择优，再 `TradeService.buyInternal(player, g, missing)` 买入放入仓库；未补齐项汇总提示（`msg.dn.special.complete.done|failed|none`）；特勤处界面新增两个「补全缺失材料」按钮（仓库 / 安全箱同排，仅在有缺失时可用）；<br>⑤**胸挂/背包内容可出售**：`C2STradeSellPacket` 新增 `SOURCE_RIG=3` / `SOURCE_BACKPACK=4`，`TradeService` 增 `gearKindOf`/`gearStoreOf` 与 `readSellSource`/`writeSellSource` 装备分支（写回用 `StoreContainer(store, changed -> GearService.commit(gear, changed))`）、成交后 `syncGearAfterSell(player, plans)` 按来源 `sendSync`；`WarehouseScreen` 增装备网格命中与选中/可回收高亮；<br>⑥**安全箱大件守卫**：`ManufacturingService.safeBoxClick` 在光标非空时加 `!safe.isItemValid(slot, cursor)` 守卫（提示 `msg.dn.safe.too_big` 且**不清空光标**）；`DnInventoryScreen` 安全箱命中加 `itemViewport.fullyVisible(cellY, CELL)` 裁剪校验；<br>⑦**安全箱取出落点「容器优先」**：先 `GearGridService.externalContainerSlots(player.containerMenu)` 得容器范围，`GearService.moveToAllowed(menu, moved, 0, containerEnd, false)`，放不下再 `GearService.insertInventory(player, moved, -1)`，最后才 `player.drop`；<br>⑧**安全箱渲染**：`SafeBoxOverlay` 补 `gg.renderItemDecorations(mc.font, stack, sx, sy)`（数量/耐久）；<br>⑨**类背景色指令**：`/dn setclass` 调整为**类名前移**、**物品 ID 可选**——`/dn setclass <name> [item_id]`，省略物品 ID 时用**当前主手物品**；`/dn unsetclass [item_id]` 同理（`/dn grid setclass`、`/dn class setclass` 三个入口同形）；<br>⑩**Web 编辑器交易行商品按分类筛选/分组**：新增分类下拉筛选 + 列表分组标题行；<br>⑪**背包配置文件迁移**：`deltanexus-sizes.json` 由 `config/` 移到 `config/deltanexus/`（旧路径只读兼容并自动迁移）；<br>⑫**装备容量上限**：胸挂/背包上限提升为宽 9、高 12（`GearKind.maxSize()` → `9×12`）；<br>⑬**内部重构（重复代码消除）**：`client/gui/DnPanelTheme`（交易行/特勤处面板主题：配色 + 面板/标题/按钮绘制）、`DnUiTheme` 通用助手（`inRect`/`truncateChar`/`truncatePx`/`currencyLabel`/`thumbHeight`/`thumbY`/`drawScrollbar`）、`client/gui/GearGridRender`（网格条目渲染，坐标由 `SlotXY` 回调提供）、`client/gui/GearOverlayClick`（网格点击公共入口）、`network/packet/DnPacket`（包 `handle()` 样板）、`common/JsonReads`（JSON 字段读取）、`server/DnGate`（权限门 + 数据前导）、`server/ServerFeedback`（动作栏/聊天反馈）、`server/HeldItem`（手持物 → id + NBT）；删除 `grid/v2/GridInventory` 等过期克隆与 `UsableMask.usableRegion` 等死代码；<br>⑭**仓库 ↔ 玩家快捷移动落点重整**（`menu/WarehouseMenu.quickMoveStack` 重写）：仓库物品进玩家存储按「口袋(`POCKET_SLOTS=5`) → 快捷栏(`HOTBAR_SLOTS=9`) → 胸挂(`GearService.insertIntoGear`) → 背包 → 安全箱」顺序找位、**绝不进副手/盔甲**；去掉「全有或全无」早退——早退会跳过 `set`/`setChanged`/`onTake`，导致源槽数量与服务端失同步；玩家/安全箱 → 仓库走 `moveItemStackTo(stack, 0, WAREHOUSE_SLOTS, false)`（仓库满则原地保留）；<br>⑮**网格写入口收紧**：`GridHandlerBridge.isItemValid` 删除 `grid.findFreeSpot(dim) >= 0` 兜底并加 `grid.coversOther(slot)` 拒绝——原版 `moveItemStackTo`/拖拽是「先 `mayPlace` → 扣源数量 → 再 `set`」，`mayPlace` 假阳性会**吞物品**；<br>⑯**姿态镜像**：`GridEntry` 紧凑构造器把 `rotated` 同步写进物品 NBT（`GridTags.setRotated`，`withRotated` 改用 `stackForWrite()`），`GridNbt` 读出条目/候选时同样镜像，`StoreContainer.placeAt` 改传 `InventoryGridHandler.isRotated(stack)`——修复「R 键能转一次、转不回来」（菜单槽位/光标从网格读出物品时要看得到姿态）；存档仍以条目 `rotated` 为唯一真相（写出时剥离该 NBT 键）；<br>⑰**类颜色支持透明度**：`GridClassConfig` 接受 `[R,G,B]` / `[R,G,B,A]` / `#RRGGBB` / `#RRGGBBAA`（`DEFAULT_ALPHA=255`，新增 `setClass(name,r,g,b,a)`），`bgOf` 返回的底暗/底亮/边框统一带 alpha；`SyncGridSizesPacket` 类配置同步改为固定 4 分量 RGBA；<br>⑱**功能禁用玩家恢复原版背包**：`GearPolicy.restricted(Player)` 增加 `featuresActive(player)`（客户端读 `ClientUiConfig.featuresEnabled()`，服务端读 `PermissionManager.canUseFeatures`）——mod 功能被禁用时不再屏蔽 `containerSlot 14..35`，否则原版背包界面只剩左上角 5 格口袋可交互；<br>⑲**P16 滞留物品回收**：`InventoryGridHandler` tick 内于 `GridService.serverTick(player)` 后调用 `GearService.sweepBlockedSlots(ServerPlayer)`，把外部插件直塞进被屏蔽格的物品搬回快捷栏/口袋/装备；<br>⑳**安全箱形状与尺寸配置落位**：`PlayerDataImpl.createSafeBox` 固定建 `width=3, rows=3`（原按 `ModConfig.safeBoxWidth()` 默认 1 建 1×9，>1×1 物品无落点，放入即被清空光标而「消失」）；`ItemSizeConfig.save()` 前补 `ensureParent()`；<br>㉑**交易行库存上下限哨兵 `0` → `-1`**：`TradeGood.stockMax` 默认 `-1`（不限）、`stockMin` 默认 `0`；`validate()` 允许 `-1`，仅当 `stockMax >= 0` 时校验「下限 ≤ 上限」；`toJson/fromJson` 以「`min != 0` / `max != -1`」决定是否写 `stock_limits`（默认值不落盘）；`TradeService` 回收上限判定维持 `stockMax > 0 && stock >= stockMax`（`0` 已不是合法上限，见 ㉒，判定无需为 `0` 特判）；`/dn trade limits` 两参数改为 `IntegerArgumentType.integer(-1)`，展示统一经 `TradeAdminHandler.limitLabel(int)`（`-1` 显示「不限」，`limits` 现在直接拒绝 `max=0`）；Web 编辑器上下限输入 `min="-1"`、上限默认 `-1`、保存夹取 `Math.max(-1, ...)` 并把 `0` 归一为 `-1`；新增 GameTest `TradeRegressionTests.stockLimitSentinel`；<br>㉒**上限禁止为 0 + 交易行补货体系**：`TradeGood.validate` 直接判 `stockMax == 0` 非法（「库存上限不能为 0（-1 = 不限；旧版 0 表示不限，现已改用 -1）」），`/dn trade limits`、Web 编辑器与 `trade.json` 三方一致；旧文件里显式的 `stock_limits.max: 0`（旧语义 = 不限）在 `TradeGood.fromJson` 里**自动迁移为 `-1`**（迁移量由 `TradeConfig.reload()` 汇总成一条 WARN，最多列 5 个商品 id）；`TradeService` 新增补货族 `refill(Iterable<TradeGood>, int)` / `refillAll(int)` / `refillCategory(String, int)` / `refillEmpty(int)`，返回 `record RefillReport(int goods, long units, int capped)`（`describe()` 一行描述），批量经 `TradeStockStore.addAll(Map<String,Integer>)` 并入内存后**只落盘一次**；补货统一受各商品 `stockMax` 夹取（`-1` = 不限，已达上限跳过并计入 `capped`）、只作用于 `isListed()`（上架且在售）商品；指令面 `/dn trade refill all [n] | category <分类> [n] | empty <on|off> [n] [间隔秒] | timer <on|off> [n] [间隔秒] | status`（省略 n 用设置里的默认补货量）与 `/dn trade setting refill_amount <n>`；`TradeConfig.Settings` 新增 7 个键 `refill_amount=1` / `empty_refill_enabled=false` / `empty_refill_amount=1` / `empty_refill_interval_s=60` / `timer_refill_enabled=false` / `timer_refill_amount=1` / `timer_refill_interval_s=600`（数量与间隔读入时夹到 `≥1`），Web 侧 `/api/trade/settings` 与新增 `/api/trade/refill`（`mode = all|category|empty`）同步，Web 交易行页新增「默认补货量 / 空货补货 / 定时补货」字段与「全部补货 / 分类补货」按钮（分类补货从 `#tradeRefillCategory` 分类下拉选择目标，不手填 id；补货成功后调用 `loadAll()` 重新拉 `/api/overview` 刷新库存列，并在 `status(...)` 与 `#tradeRefillInfo` 同时给出结果）；自动补货由 `TradeService.onServerTick`（每秒）驱动，静态游标 `nextTimerRefillMs` / `nextEmptyRefillMs` 首次触发点在「开服后一个完整间隔」（避免重启瞬间刷一轮），间隔/数量每次实时读配置，只有在真有库存变化时才 `sendSyncToAll` 并打 `[DN] 交易行定时补货/空货补货：…` INFO 日志；新增 GameTest `TradeRegressionTests.refillRespectsStockMax`（上限 -1 不限 / 上限 3 夹取 / 已达上限跳过 / 统计与批量落盘）；<br>㉓**旧 `ignore` 键与 NBT 模板自动迁移互斥**：`NbtSpec` 新增运行时标记 `declaredLegacyIgnore`（`readNbtJson` 遇到 `KeyOp.isLegacyIgnore` 时置位；`transient`，不参与序列化），`normalizeMatch()` 只在**未**声明过 `ignore` 时才把 `partial_nbt` 的 NBT 模板顶层键迁成 `exact` 规则——修复 `{"nbt":"{Damage:0}","match_keys":{"Damage":"ignore"}}` 被反向迁成「Damage 必须 = 0」、与「旧 `ignore` = 该键不参与匹配」口径相反的老缺陷（`GameTest TradeRegressionTests.specifiedKeyAndDurability` 覆盖；该用例在 HEAD 上即为失败态，是本次实跑 `runGameTestServer` 才暴露的既有缺陷，非 0.5.1Beta 引入）；<br>㉔版本号 `0.5.0Beta → 0.5.1Beta` |

| 0.6.0Beta             | **保险箱密码锁（纯客户端验证版）**（以代码实际为准）：<br>①**玩法**：界面左侧 5 列文字带、每列 6 条候选自上而下循环滚动；玩家在当前列的**正确文字压到金色锁定线**时按下（空格 / 回车 / 点击 50×50「锁定」按钮）固定该列，游标右移等待下一列，5 列全固定即开锁（`LockBoard.Phase.OPENED`）；**按错只计失误 + 红闪，并进入可调的按错冷却**（`miss_cooldown_ms`，冷却期间按键被吞掉、按钮显示剩余秒数），不改变滚动相位，因此同一 seed 的盘面可确定性重放；<b>底部进度条是与手动开锁并行的自动解锁计时</b>（`auto_unlock_seconds`，随时间增长、满格自动开锁并显示另一条文案）；判定窗口（`hit_window_rows`）与 PERFECT 容差（`perfect_tolerance_rows`）都可调；<br>②**纯逻辑内核** `client/lock`（零渲染依赖，可在专用服务端 GameTest 里脱离界面重放）：`LockBoard`（环形文字带 `wrap(i+scroll)`、按 `partialTick` 外推的渲染插值 `renderScroll`、`PERFECT/GOOD/WRONG` 判定、`RUNNING/OPENED/FAILED` 相位、失误上限、已固定列冻结、反解 `candidateIndexAt(effectiveScroll, screenRow, rows) = floorMod(round(screenRow - scroll), rows)`、`replay(seed)`）、`LockPuzzle`（盘面 record + `HintMode`；构造时校验列非空/行数 2..16/候选数 == 行数，`targetRow` 越界夹回而非抛异常）、`LockPuzzleFactory`（明文密码按码点切列，不足随机补齐、超出截断；每列干扰项从字符集洗牌取 `rows-1` 条后随机插入正确文字；`Settings.sanitized()` 夹取全部数值）；<br>③**接缝**：`LockPuzzleSource` 是将来接服务端 S2C 同步包的**唯一接缝**（`create(long seed)` + `Component label()` + `Component title()`（界面标题也可在 JSON 里配））；现役实现 `LocalLockPuzzleSource`（读 `config/deltanexus/lock_demo.json`：首启生成带 `_comment`/`_hint` 的默认文件，任何异常都不外抛——盘面回退默认值、原因写进 label 并 `LOGGER.warn`，避免手改坏的 JSON 直接把界面打不开）与 `StaticLockPuzzleSource`（命令临时覆盖）；<br>④**入口**：新按键 `key.dn.open_safe_lock`（默认不绑定；已同步 `KeyBindings` 字段 / `register()` / `checkConflicts()` 三处）+ **客户端命令** `/dnlock [reload|password &lt;明文&gt;|hint &lt;none\|active\|all&gt;|info]`（注册在 `RegisterClientCommandsEvent`，不经过服务端，单人存档即可用）；<br>⑤**界面** `client/gui/SafeLockScreen`（`extends Screen`，自绘，**不用 vanilla Button**——原版按钮贴图会被 50×50 拉伸）：由 FlowGUI 可视化编辑器导出的 `JYH-export` 落地，主面板 330×211 居中、文字底板 200×150、状态底板 90×150、50×50 方形按钮、底部 324×5 进度条，几何逐项对齐导出稿；配色沿用**仓库界面的战术主题** `DnUiTheme`（导出稿的 `0x99202D34` 是编辑器默认色板；0.6.0Beta 末按反馈由渐变卡片改回本主题）；界面标题可在 `lock_demo.json` 的 `title` 里配（留空用默认翻译键）；列渲染用 `enableScissor` + 回绕副本实现无缝环形滚动，锁定线用上下两条金线，已固定列冻结；<br>⑥**测试**：新增 `test/LockRegressionTests`（20 个 GameTest：文字带窗口双射 / 开局必未解 / 压线命中与离线失误 / 全列开锁 / 失误上限 / 已固定列冻结 / 容差决定 PERFECT / 工厂切列补齐截断 / 可复现 / 配置夹取 / 盘面校验 / 速度与提示模式 / advance 参数守卫 / 回绕与插值 / replay 确定性 / 冷却吞按键 / 自动解锁到点开锁 / 判定窗口可调）；结构模板 `lockregressiontests.empty.snbt` 同时放入 `src/main/resources/data/deltanexus/structures/` 与 **`run/gameteststructures/`**（漏后者会直接崩服，见本文件「测试」章节的⚠️）；<br>⑦**i18n**：新增 `gui.dn.lock.*`（23 键：标题/按钮/提示/开锁/失败/自动开锁/六项状态/三种提示模式/来源四态/不限/关闭）与 `msg.dn.lock.*`（5 键）及 `key.dn.open_safe_lock`，中英镜像；来源描述与命令反馈全部走翻译键（`Component`），不留中文字面量；<br>⑧版本号 `0.5.1Beta → 0.6.0Beta`；<br>⑨**电脑解密**（0.6.0Beta 第二个 GUI，FlowGUI `XIAOB-export` 落地）：终端式界面——上方「加密数据」框显示一串**随机摩斯电码**（每次打开按新 seed 生成），左侧「摩斯对照表」列出 0-9 的标准摩斯码（两列 × 五行，当前目标位高亮），右侧 3×4 数字小键盘（鼠标点击 / 主键盘与小键盘数字键均可），底部是与手动输入**并行**的自动破解进度条；按对照表把摩斯逐位解成数字输入，输满即破解，**输错只把已输入的位数清零**（`max_misses` 可设上限，超限锁定终端）；内核 `client/decrypt`（`DecryptPuzzle` / `DecryptBoard` / `DecryptPuzzleSource` / `LocalDecryptPuzzleSource` / `StaticDecryptPuzzleSource` / `ClientDecryptCommand`，零渲染依赖）、界面 `client/gui/ComputerDecryptScreen`（主面板 330×220、左 200×180、右 100×180、底部 291×10 进度条，几何对齐导出稿；自绘键位，不用会被拉伸的 20×20 vanilla Button；配色同 `DnUiTheme`）、入口 `key.dn.open_decrypt`（默认不绑定）+ 客户端命令 `/dndecrypt [reload\|password &lt;数字&gt;\|info]`、配置 `config/deltanexus/decrypt_demo.json`（`title/digits/auto_crack_seconds/max_misses`，密码随机不落盘）、测试 `test/DecryptRegressionTests`（15 个 GameTest）+ 结构模板 `decryptregressiontests.empty.snbt`（同样需放入 `run/gameteststructures/`）、i18n `gui.dn.decrypt.*`（19 键）+ `msg.dn.decrypt.*`（4 键）+ `key.dn.open_decrypt`；<br>⑩**配置分目录基座（W1-A）**：新增 `config/ConfigPaths`（配置路径唯一来源）——`config/deltanexus/` 由平铺改为按模块分目录 `core/grid/warehouse/trade/match/extract/value/loot/ballistic/container`（`ROOT/SPAWNER/WEB` 不加子目录）；`migrateAll()` 把 9 个已知配置（global_lore.json / safe_box_restrictions.json / workbenches.json / upgrade_tree.json / recipes/ / deltanexus-sizes.json / grid_classes.json / gear.json / permissions.json）从旧扁平位置复制到新目录并把旧文件改名 `.legacy.bak`（新旧并存以新为准、仅告警；搬不动则回退旧路径，配置照常可读写），迁移幂等；新增 `test/ConfigPathTests`（8 个 GameTest，注入临时目录不碰真实 config）+ 结构模板 `configpathtests.empty.snbt`；<br>⑪**世界功能开关（W1-B）**：新增 `match/worldrule`——`WorldFeature`（12 项权威清单：warehouse/trade/workbench/special/safe_box/gear/lore/grid/raid/bomb/loot/extract，枚举序 = 网络位图位序）、`DnWorldRules`（原生 GameRule `dnWorldRules` 总开关）、`WorldRuleConfig`（读 `config/deltanexus/world_rules.json`：`default` 全维度默认 + `by_dimension.<维度id>.<功能id>` 覆盖，损坏回退默认）、`WorldRuleService`（解析缓存 + 热更新 + S2C 下发）、`WorldRuleCommand`（`/dn world list|set|reset`）+ `client/worldrule/ClientWorldRuleState`；新增 `S2CWorldRulesPacket`（位图）；新增 `test/WorldRuleTests`（8 个 GameTest）+ 结构模板 `worldruletests.empty.snbt`；<br>⑫**战局内核基座 + 战局大厅（W1-C/D，协议 `dn3 → dn4`）**：新增 `match/core`（`MatchType` raid=摸金 / bomb=爆破、`MatchPhase` idle→queued→preparing→running→settling→ended、`MatchTeam`、`MatchInstance`、`MatchManager` 注册表 + `tickAll(nowMs)`、`MatchQueue`、`MatchSummary`、`MatchPlayerView`、`MatchDefinition`（W1 的过渡模型；**W2 起战局定义改由 `RaidDefinition` 映射 `config/deltanexus/match/raids/<id>.json`**）、`MatchWorldProvider`/`FixedMatchWorldProvider`）；`client/match`（`ClientMatchState` 快照、`ClientMatchCommand` `/dnmatch [list|refresh]`）+ `client/gui/MatchLobbyScreen`（战局大厅：列表/选中/加入/准备/离开/刷新，配色同 `DnUiTheme`）；入口按键 `key.dn.open_match_lobby`（默认 `M`）；协议 dn4 首批 6 包（C2S MatchJoin/MatchLeave/MatchReady/MatchListQuery + S2C MatchList/MatchState）；服务端 `DeltaNexus.ServerEvents.onServerTick` 驱动 `MatchManager.tickAll`（没有它状态机不会推进）；新增 `test/MatchCoreTests`（14 个 GameTest）+ 结构模板 `matchcoretests.empty.snbt`；**本轮只是基座：还没有真实战局实例（W2 从 matches.json 载入战局），大厅列表为空属正常**；<br>⑬**摸金战局（W2-A/B）**：新增 `match/raid`——`RaidDefinition`（`config/deltanexus/match/raids/<id>.json` 强类型模型：`spawns[]`（x/y/z/yaw/pitch/weight 权重出生点）、`extract_points[]`、`duration_seconds`、`invulnerable_seconds`、`mid_join{enabled,deadline_second}`、`death_rejoin{enabled,max_times}`、`access_value{min,max}` 准入价值、`team{min_teams,max_teams,min_size,max_size,queue_min_wait_seconds}`、`multi_open{max_concurrent}`、`inventory{snapshot_on_join,keep_on_death,loot_to_warehouse}`、`hooks{on_join,on_start,on_extract,on_death,on_end}`，缺失/损坏字段逐项回退默认）；`SpawnAllocator`（同种子权重确定性；注意相邻种子需用黄金比例常量打散，否则首个随机数高度相关）、`TeamAllocator`（最少人优先 / `team-<n>`）、`MatchHookRunner`（8 个占位符 `%player% %match% %team% %dimension% %x% %y% %z% %value%` 渲染，只出命令文本不执行）、`RaidMatchInstance`（准备时长 = `max(3s, queue_min_wait)`、无敌期、中途加入、死亡重入、阶段钩子）；`MatchRegistry`（`config/deltanexus/match/raids/*.json` 唯一装载入口，缺失自动写 `raids/example.json`、热重载、`start/stop/reset` 创建/回收真实实例）、`MatchGlobalConfig`（`config/deltanexus/match/global.json`：`raid{allow_manual_leave,reset_skills_on_start,max_concurrent_instances}` / `bomb{allow_mid_leave,reset_skill_cd_per_round}` / `death_box{...}`）；管理指令 `/dn match raid list|info|create|delete|start|stop|reset|kick|forcejoin|edit`（OP4，操作留痕 `logs/deltanexus/match/admin-<日期>.log`）；新增 `MatchRegistryTests`（11 个 GameTest）/ `RaidMatchTests`（13 个 GameTest）+ 结构模板 `matchregistrytests.empty.snbt` / `raidmatchtests.empty.snbt`；<br>⑭**物品价值与死亡盒（W2-C）**：新增 `value/ItemValueConfig`（`config/deltanexus/value/item_values.json`，优先级 `by_id > by_tag > by_size > default`）+ `value/ItemValueService`（`valueOf` / `carriedValue` / `meetsAccess(v,min,max)`）+ `match/raid/DeathBoxProbe|DeathBoxPlacement|DeathBoxService`（**九步放置算法**：脚坐标→可替换方块判定→向下扫 ≤8 格找支撑→螺旋扫描半径 ≤4→`setBlock` 后回查容器→装填→保护地走 fallback→**任何路径不丢物品**（keep 塞背包/满则丢地，drop 模式直接丢地）→虚空延迟队列 / 空盒不生成 / 同点二次死亡合并；箱内容 = 带入快照 + 战局内拾取；记录含归属保护与到期，日志 `logs/deltanexus/match/death-box-<日期>.log`）；新增 `ValueAndDeathBoxTests`（18 个 GameTest）+ 结构模板 `valueanddeathboxtests.empty.snbt`；<br>⑮**加入回执 / 战局 HUD / 世界侧接线（W2-D/E）**：新增 `S2CMatchJoinResultPacket`（`matchId/success/reasonKey/carriedValue/minValue/maxValue`，dn4 加入结果回执）、`C2SMatchJoinPacket` 改为服务端权威判定链（权限→不存在→阶段→满员→准入价值→加入，失败回执原因键 `msg.dn.match.fail.*`）、`C2SMatchLeavePacket` 按 `raid.allow_manual_leave` 拦截 RUNNING 离开；客户端 `/dnmatch join|ready|leave` + `MatchHudOverlay`（右上角剩余时间/阶段/队伍/准入价值）；新增 `match/core/MatchEvents` 把战局接到世界侧——加入传送与 on_join 钩子、死亡生成死亡盒与 on_death 钩子、重生回出生点、登出离局、ServerTick 阶段钩子（on_start/on_end）与终局回收；测试基线 96 → **138**（+42），语言键 379 → 426，结构模板另加 3 个；<br>⑯**撤离点与结算（W3-A/B）**：新增 `extract` 包——`ExtractPoint`（box/cylinder 区域 + 四类需求 + 时间 + 结算模式）、`ExtractConfig`（`config/deltanexus/extract/points.json`，缺失自动生成空白表）、`ExtractShape`/`ExtractRequirement`/`ExtractTime`/`ExtractRequirementChecker`、`ExtractCommand`（`/dn extract list|info|create|delete|enable|disable|pos|edit`，OP4）；运行时 `ExtractTimer`（warmup→需求→连续停留状态机）、`ExtractService`（每 tick 判定 + S2C 状态推送）、`ExtractSettlement`（扣需求成本→战利品增量→入库/计价→离局→on_extract 钩子→结果包）、`match/raid/RaidInventoryService`（进局全量快照 + NBT 计数差 + 入库绝不丢 + 需求物品校验扣除）；<br>⑰**准入价值明细（W3-C）**：`value/ValueCalculator`（背包/快捷栏/护甲/副手 + 已装备胸挂背包递归 ≤8 层、安全箱排除）、`ItemValueConfig` 新增 `from_trade_price{enabled,ratio}`（交易行价格折算，优先级最低）、`ItemValueService.tradeUnitValue/invalidateTradeCache`、`S2CMatchValuePacket`/`C2SMatchValueQueryPacket`、`client/match/ClientValueState`，大厅新增准入价值行（左标签/右区间/允许态配色）；`carriedValue` 口径扩大到装备容器内容；<br>⑱**撤离 HUD 与客户端命令（W3-D）**：`client/extract/ClientExtractState`、`client/gui/ExtractHudOverlay`（右上角最多 3 行，含需求摘要/倒计时，结果行 8 秒自动消失）、`client/extract/ClientExtractCommand`（`/dnextract list|interact|clear`）；新增 `S2CMatchResultPacket`/`S2CExtractionStatesPacket`/`C2SExtractInteractPacket`；测试基线 138 → **286**（+148：W4 爆破 42 / W5 战利品与容器 39 / W6 弹甲与兼容 38 等），语言键 426 → **616**（+190），结构模板另加 13 个；<br>⑲**爆破战局（W4）**：`match/bomb`——`BombDefinition`/`BombCatalog`/`BombPlantPoints`/`BombMatchInstance`/`BombRoundPhase`/`BombRoundState`/`BombEconomy`/`BombEvent`/`BombTeam`/`BombItems`/`BombService`/`BombShopService`/`BombPurchaseGuard`/`BombPayloadParser`；攻守两队回合制（准备/回合/下包/拆包/回合结束/对局结束）、C4 与钳子物品（逻辑实体，不注册方块）、独立回合经济与商店、下包/拆包长按进度、爆炸与广播；管理 `/dn bomb …`（OP4，留痕），客户端 `/dnbomb` + 顶部比分 HUD；<br>⑳**战利品 + 解谜容器（W5）**：`loot`——四触发（开容器/破方块/击杀/撤离）额外滚一次战利品表（不替换原版）、逐格搜索动画（按住 1.2s、服务端权威、未搜格下发未知占位）；`container`——电脑/保险箱方块（项目首个 Block/BlockEntity 注册）+ 复用现有解谜界面、成功后开自定义容器；<br>㉑**弹甲 + DFS 联动 + Web 六页 + 权限扩展（W6）**：`ballistic`（弹药/护甲分级 + 穿透矩阵 × 部位系数，`LivingHurtEvent` 叠乘 + tooltip 分级行）；`compat/DfsCompat` 全反射 dealt_force_skills（体力条第 4 行 + 摸金开局回合重置，未装优雅降级）；Web 编辑器新增 6 个配置页（战局/撤离点/战利品/物品价值/弹甲/世界规则矩阵）+ `/api/config/*`；`PermissionManager` 权限 6→8 类（`match_play`/`match_admin`）、`/dn migrate config` |
| 0.6.0Beta（W7 增补）  | **W7：指令整合 / TACZ 弹夹分级 / 统一 HUD / Web 结构化表单**（以代码实际为准）：<br>①**指令并入 `/dn`**：旧顶层客户端指令 `/dnmatch`、`/dnextract`、`/dnlock`、`/dndecrypt`、`/dnbomb` 全部迁移为 `/dn match|extract|bomb`（`/dn lock`、`/dn decrypt` 为同批迁移，W7 收尾按需求移除入口；`client/DnClientCommands` 用 Brigadier 同名节点合并注册到 `/dn` 根，不产生第二个根）；服务端管理树改为 `/dn admin match|extract|bomb`（OP4），`/dn help` 覆盖全部新增子指令（含 `/dn bullet`、`/dn hud`）；<br>②**TACZ 软依赖与降级**：`build.gradle` 加 `compileOnly files(tacz_jar_path)`（`gradle.properties` 的 `tacz_jar_path=libs/tacz-1.20.1-1.1.8-hotfix.jar`，57MB jar 不入库、`.gitignore` 忽略 `libs/`；`fg.deobf(files(...))` 不被 ForgeGradle 支持，已改直接 files 生产 jar）；`mods.toml` 新增 `tacz` 可选 AFTER 依赖；`compat/TaczRuntime` 按 `ModList.isLoaded("tacz")` 惰性加载 `compat/tacz/*`，未装 TACZ 时弹夹系统整体关闭、回落 W6-A 通用弹甲结算（`ServerEvents.onLivingHurt` 加门禁，避免同一发子弹双结算）；<br>③**子弹分级 + 混合弹夹 + 逐发等级**（`bullet` 包，全部 TACZ-free 可测）：`BulletTier`（等级 1..16 + 护甲穿透/护甲伤害/肉伤）、`BulletConfig`（`ballistic/bullets.json`：等级表 + 6×6 伤害矩阵，默认 Δ≥2 全伤/同级 0.6×1.67×/低一级 0.35×2.0×/Δ≤-2 0.2×2.67×）、`MagazineConfig`（`ballistic/magazines.json`：弹匣容量 + 接受弹药 id/tag + 默认放行）、`BulletAmmoNbt`（`dn.BulletTier` 单发等级 / `dn.MagLevels` 弹匣逐发等级 / `dn.BulletLevel` 弹丸标记）、`AmmoPlan`（按 TACZ 槽位顺序推演换弹逐发等级 + 选中等级优先的槽位交换指令）、`BulletMath`/`BulletService`（四组合结算 + 扣护甲耐久 + 玩家选中等级状态）；**等级与弹药 id 解耦**（同一 ammo id 可带不同等级，兼容性只看该 id 原本能否装入）；<br>④**TACZ 事件层（不写 Mixin）** `compat/tacz/TaczBridge|TaczBulletEvents|TaczBulletSync`：`GunReloadEvent` 起始背包快照 + 按选中等级重排背包（TACZ `findAndExtractInventoryAmmo` 按槽位顺序消耗，因此重排即等于优先装填选中等级）；ServerTick 轮询 `IGunOperator.getSynReloadState()` 的换弹→非换弹跃迁，按 `AmmoPlan` 推演写 `dn.MagLevels`；`GunFireEvent`（在扣弹之前）预测本发等级、`EntityJoinLevelEvent` 给 `EntityKineticBullet` 打 `dn.BulletLevel`；伤害在 `EntityHurtByGunEvent.Pre.setBaseAmount` 接管（爆头倍率在 Pre 之后才生效），护甲耐久由 `BulletService` 扣除；<br>⑤**弹夹 HUD / 切换 / 拖拽装填**：`client/gui/BulletLevelHudOverlay`（当前等级 + 三项数值，仅 TACZ 已装且背包有弹药时显示）、`key.dn.cycle_bullet`（默认左 Alt）在服务端下发的可用等级里循环（`C2SSelectBulletLevelPacket` → 服务端夹取后回 `S2CBulletLevelsPacket`）；**背包把光标子弹拖到枪上 = 装填一发**（`C2SLoadBulletPacket`，`DnInventoryScreen.tryLoadBullet` 命中胸挂/背包网格或菜单槽；服务端校验弹药兼容性与弹匣容量后扣 1 发、弹匣 +1 发并记录逐发等级）；`/dn bullet tiers|magazines|reload|magazine <id> create|remove|capacity|ammo add|remove|tag add|remove`（OP2，`server/BulletCommand` 直接改 `magazines.json` 并热生效）；<br>⑥**统一 HUD（HUD 集合整合）**：`client/hud/{HudElement,DnHudConfig,DnHudOverlay,HudEditorScreen,ClientHudCommand}`——单块面板整合战局头 / 撤离点分页 / 维度昼夜天气 / 子弹等级四元素；锚点（四角）、像素偏移、面板宽度、元素开关、每页点位数量与自动翻页间隔均可配（`config/deltanexus/core/hud.json`，展开格式）；**仅当玩家在战局中且阶段为 RUNNING（正式开局后）显示**，退出战局立即消失；旧 `MatchHudOverlay`/`ExtractHudOverlay`/`BulletLevelHudOverlay` 在统一 HUD 接管对应元素时经 `DnHudOverlay.claims()` 早退（`unified=false` 回退到 0.6 三块独立 HUD）；`/dn hud [toggle|anchor|offset|page|info|reload|save]` + `key.dn.open_hud_editor`（默认不绑定）打开布局编辑器；撤离点仍由战局定义 `extract_points[]` 绑定、服务端只对该战局 RUNNING 时下发，每个战局拥有自己的撤离点；<br>⑦**Web / JSON（W7 第五组）**：战局（摸金/爆破）/撤离点/战利品/弹夹五页改为逐项结构化表单（出生点 6 字段、box 六坐标、cylinder 五字段、requirement 按 mode 切换、伤害矩阵表格），删除套壳大文本域（只留折叠只读预览）；移除独立「物品价值」页——`ItemValueService` 查表链变为 `by_id > by_tag > by_size → 物品 Lore 价格行 → 交易行价 → default`，全身价值仍由 `ValueCalculator` 相加；`JsonConfigWriter` 统一展开格式 + UTF-8 + 原子写盘（`ExtractCommand` 最后一处折叠写盘已改）；Web 通用 `/api/config/{list,read,validate,save,reload,world_rules_state}` 覆盖弹夹两个新 schema；配色沿用 `DnUiTheme` 战术色系；<br>⑧**协议 `dn4 → dn5`（共 28 包：C2S 14 + S2C 14）**：新增 C2S `SelectBulletLevel`/`LoadBullet`、S2C `BulletLevels`；语言键 616 → **679**（中英镜像）；GameTest 286 → **301** 全绿（新增 `BulletTests` 10 + `ItemValueLoreTests` 6）；版本号保持 `0.6.0Beta`（W7 为 0.6.0Beta 的功能增补，不升版本号） |
| 0.6.0Beta（W7 增补·收尾）  | **W7 收尾：战利品 v2 / NBT 绑定 / 弹级子弹 / 世界开关扩项 / Web 与指令清理**（以代码实际为准）：<br>①**战利品系统 v2 重写（PhatLoots 语义）**：表结构 `rolls{min,max}` → `collections[]{name, probability(0–100 百分比), min_loots, max_loots, entries[] | collections[]}`，取消 weight、支持嵌套集合（深度上限 8）、单次 256 条/4096 件截断并 warn；损坏字段逐项回退、单表损坏隔离、整文件损坏备份 `tables.json.broken-*` 后写回默认、旧 v1 表可读并迁移；四触发入口不变（额外滚一次）。<br>②**NBT 绑定 + 战利品方块**：方块实体绑定键 `dn.loot_table`（`LootBinding`：bind/boundTable/markGenerated/isGenerated/setSeed/seed/clear，生成标记 `dn.loot_generated`、种子 `dn.loot_seed`）；新增物品 `deltanexus:loot_binder`（木棍贴图、单叠），`/dn loot binder <表id>` 发放、手持右键方块即绑定；指令 `/dn loot bind <表id> [x y z [world]]`（缺省取视线 6 格方块）/ `unbind` / `info`；电脑/保险箱改为战利品方块——右键直接打开 54 格容器、逐格搜索揭示（物品直接入背包），不再走解谜；移除 `/dn container give`、`/dn lock`、`/dn decrypt` 指令入口（方块与界面类保留）。<br>③**弹级子弹自动生成**：`bullet/BulletItemCatalog` 按 TACZ 弹药注册表为每个 ammo id 生成 1..N 级子弹（真实 `tacz:ammo` + `AmmoId` 弹种，同一 id 不同 `dn.BulletTier` NBT，每个弹种 × 6 级），创造页 `deltanexus:bullet_tiers` 直接取用、新增物品创造页 `deltanexus:items`（W11 起 = 战利品绑定器 + 四根配置辅助物品）；`/dn bullet generate [levels]` 写 `ballistic/bullets.json`（写后回读校验）、`/dn bullet give <目标> <弹药id（tacz:308 或 308）> <等级> [数量]`；TACZ 未装时整块关闭。<br>④**世界功能开关 12 → 16 项并真正接线**：新增 `BALLISTIC`/`BULLET`/`LOOT_SEARCH`/`CONTAINER`，并在 `BallisticService`、`ServerEvents.onLivingHurt`、`LootService`、`LootSearchService`、`PuzzleSessionService` 判定；`WorldRuleTests` 增 `worldrule_w7_features_toggle`。<br>⑤**Web / 指令清理**：Web 页面响应加 `Cache-Control: no-store`（升级后不再吃旧 index.html）、进配置页自动打开首个文件、≤980px 导航改顶部横排可换行、配置表单卡片跨行（修复输入框/按钮超出卡片背景）；`/dn help` 恢复原有全部条目并补 W7 新指令。<br>⑥**中途加入修复**：`C2SMatchJoinPacket` 接入 `RaidMatchInstance.midJoinOpen/midJoin`，大厅允许 RUNNING 阶段加入，`/dn match join <id>` 参数改 string（可含冒号）。<br>⑦**版本**：保持 `0.6.0Beta`（W7 增补不升版本号）；测试基线 **304** 全绿，语言键 679 → **706**。 |
| 0.6.0Beta（W9/W10：语义化配置 / 战利品 v3 / 配置辅助物品 / 压弹与轮盘） | **W9/W10 收尾**（以代码实际为准）：<br>①**Web 编辑器去 RAW 化**：战局/撤离点/战利品/弹夹·护甲/世界规则 5 页进入即自动读取并渲染语义化表单——战局按类型显示出生点/队伍/经济/指令钩子，撤离点每个点位一张卡片（可增删复制），战利品按 v3 树形编辑（collection 嵌套/概率/lower..upper/roll_for_each/item 字段/by_trigger 表列表），弹夹页 tiers + 6×6 命中矩阵 + tooltip/压弹/原版弹药映射，世界规则 16 开关卡片 + 维度覆盖；不再有「配置文件列表 + RAW JSON 预览 + 未加载」，未知字段保存时原样保留，配色 token 重做达 WCAG AA（正文 ≥4.5:1、UI ≥3:1）。<br>②**战利品 v3（PhatLoots 语义）**：`tables.json` version 3——表级 `auto_loot`/`break_and_respawn`/`global`/`loot_conditions`，`loot_list` 嵌套 `collection`（`probability` 0–100、`roll_for_each`、`lower_number_of_loots..upper_number_of_loots`）与 `item`/`currency`/`command` 叶子；v1/v2 自动迁移；方块绑定改为**世界存档 SavedData** `deltanexus_loot_links`（Map<坐标,表 id> + 已装填标记，不再写方块实体 NBT），绑定器可绑任意非空气/非流体方块；绑定的容器打开→逐格搜索揭示，绑定的非容器方块破坏→按表掉落（`break_and_respawn` 时清链接）。<br>③**配置辅助物品**：新增 `deltanexus:{extract_stick,raid_spawn_stick,bomb_plant_stick,spawner_point_stick}` 四根标记棒与 `/dn tool extract|raid|bomb|spawner`——撤离点棒两次右键定 box、战局出生点棒写 raids 的 `spawns`、炸弹安放点棒往刷兵点位组加点、刷兵点棒加点；写盘经 `JsonConfigWriter` + 回读校验并热重载。<br>④**W10 子弹/弹甲**：单发压弹时长 = 换弹时长 × `reload_time_multiplier` ÷ 弹匣容量（`BulletReloadQueue` 服务端权威计时 + `S2CBulletReloadProgressPacket` 进度 → HUD 倒计时）；R 键短按换弹 / 长按等级轮盘（`BulletLevelWheelScreen`，TACZ 原换弹键按名解绑防重复）；`vanilla_ammo_levels` 配置原版弹药等同等级；护甲等级改为独立 NBT `dn.ArmorTier`，子弹等级只决定穿透/伤害；`bullets.json` 新增 `reload_time_multiplier`/`reload_key_hold_ms`/`vanilla_ammo_levels`；分级子弹 tooltip 可配（`tier_tooltip_enabled`/`tier_tooltip_format`，默认 `%s级弹`）。<br>⑤**创造页**：`deltanexus:items` 收录战利品绑定器与四根配置辅助物品（W11 起）。 |
| 0.6.0Beta（W11：换弹动画 / 子弹倍率 / 辅助物品选择界面） | **W11 收尾**（以代码实际为准）：<br>①**换弹动画**：R 短按/轮盘确认后由**客户端**先发 `C2SBulletReloadRequestPacket`（只同步选中等级）再调 TACZ `IClientPlayerGunOperator.fromLocalPlayer(...).reload()` 触发第一人称换弹动画与音效（服务端 `IGunOperator.reload()` 不触发 viewmodel 动画，这是此前「没有换弹动画」的根因）；手上没有枪时长按/短按 R 均不生效。<br>②**分级子弹改倍率**：`BulletTier` 的定值 `armor_damage`/`flesh_damage` 改为 `armor_damage_multiplier`/`flesh_damage_multiplier`（旧字段按 /3、/20 自动迁移），伤害 = **当前枪械基础伤害 × 倍率 × 6×6 矩阵**；默认护甲倍率 `0.5+0.1×(级-1)`、肉伤倍率 `0.6+0.1×(级-1)`；`BulletMath.resolve` 新增 baseAmount 参数（旧 3 参 = base 1.0），HUD/轮盘/`/dn bullet`/tooltip 统一显示「N级弹」+ `肉伤 ×0.6 / 护甲 ×0.5`（`BulletText`）。<br>③**物品 tooltip 统一**：价格 lore / 全局 lore / 弹甲分级 / 分级子弹等级全部由模组客户端 `ItemTooltipEvent` handler 渲染（不写物品 NBT，覆盖背包/箱子/JEI/其它 mod 界面）；分级子弹等级行金色、倍率行灰色，沿用 `tier_tooltip_enabled`/`tier_tooltip_format`。<br>④**辅助物品右键选择界面**：绑定器与四根标记棒手持右键弹 `ToolSelectScreen`（服务端 `ToolSelectionService`，S2C `ToolSelectOptions`/C2S `ToolSelect` 两包），按物品类型列出战利品表 / 撤离点 / 战局 / 刷兵器 / 炸弹刷兵器+点位组；潜行右键重选；创造页 `deltanexus:items` 收录绑定器 + 四根棒，全部用木棍模型。<br>⑤**测试/语言**：测试基线 314（新增换弹门禁/倍率文案/旧键迁移 3 个），语言键 747。 |
| 0.6.0Beta（W12/W13：反馈闭环 / 刷兵并入战局 / InfiniVerse / 弹种×等级） | **W12/W13 收尾**（以代码实际为准）：<br>①**刷兵并入战局**：删除 `/dn spawner` 与 Web 刷兵页，`RaidDefinition` 新增 `spawner_enabled/spawner_world/spawner_start_seconds/spawner_interval_seconds/spawner_groups/spawner_max_alive`，由 `match/raid/RaidSpawnerDriver` 按战局开始时间/间隔调度（`RaidSpawnerSession` 纯逻辑）；刷兵点位/组数据层保留（炸弹安放点与标记棒复用）。<br>②**入口分化**：`/dn raid …`（含 `/dn raid world`、`/dn raid extract`）、`/dn bomb …`（含 `/dn bomb world`）直接挂 `/dn` 根；`/dn world` 与 Web 世界规则页按 通用/搜打撤/爆破 三组展示。<br>③**InfiniVerse 动态维度**：`compat/infiniverse/InfiniverseBridge` 全反射软依赖 + `match/world/DynamicMatchWorldProvider`，开局 `prepare`、入局传送取 `level`、终局 `release`，失败回退固定维度；`match/global.json` 增 `world.dynamic_dimensions/dynamic_dimension_prefix/release_on_match_end`。<br>④**子弹按（弹种, 等级）**：`BulletConfig.tierFor(itemId,level)` 三级回退，`bullets.json` 同等级可多条按 `items` 区分；逐发 NBT `dn.BulletTier`+`dn.BulletAmmo`、弹匣 `dn.MagLevels`+`dn.MagAmmo`；R 键轮盘/换弹按弹种+等级（旧按等级 API 保留）。<br>⑤**战局名字面量**：`display_name` 默认写「示例战局/示例爆破」，旧 `match.*`/`*.name` 键回退为 id。<br>⑥**清理**：删除电脑/保险箱方块资源与旧配置条目、旧弹甲分级配置加载时一次性清理（`ammo_tiers/armor_tiers/rules.json`）；战利品只服务绑定容器，`LootService` 旧四触发改为 no-op。<br>⑦**配置辅助物品扩到 9 根**（撤离点/战局出生点/炸弹安放点/C4 拆包点/刷兵点/战利品试抽/价值查询/世界规则/传送），补齐全部界面语言键；压弹提示统一走动作栏、子弹等级 HUD 常驻。<br>**验证**：`build/w13-gametest5.log` **376 个 GameTest 全绿**；`build/w13-build.log` 打包成功；zh/en 各 850 键。 |
| 0.6.0Beta（W14：A 正确性 / B 体验统一） | **用户要求「遍历 0.6.0 全内容，从管理者/用户双视角找可优化点」后的 A+B 批闭环**（以代码实际为准；台账 `docs/PLAN-W14.md`，决策 D-20~D-27，审计 `docs/REVIEW-0.6.0.md` + `docs/AUDIT-*.md`）：<br>①**撤离点拉杆/按钮真正可用**：新增 `extract/ExtractLeverService` + `match/core/ExtractLeverProgress`，按 `requirement.levers.point_group` 解析 `SpawnerWorldStore` 点位组坐标，玩家右键拉杆/按钮（原版 `LeverBlock`/按钮方块，含 CE 兼容判定）记录一次；`need_all`/`need_count` 满足后本局永久开启该撤离点（关回去不回退）；战局结束/`invalidateAll`/`clearForTests` 清空进度；`ExtractService.openLevers` 现由它调用（此前无调用方、LEVER 需求永远不满足），并补 2 个 GameTest。<br>②**撤离点名改字面量**：新增 `extract/ExtractNames`，`ExtractPoint.displayName()/displayNameKey()` 缺省 = id，旧 `match.extract.<id>` 键回退 id；`defaultJson` 写 id；HUD `DnHudOverlay`/`ExtractHudOverlay` 两处统一走它（与战局名字面量决策一致）。<br>③**`/dn help` 重写 + 模块 help**：`CommandDN` root 加 executes（裸 `/dn` 显示帮助），`/dn help` 由语言键改为运行时生成（含全部一级命令），新增 `/dn help <module>` 与 raid/bomb/loot/bullet/tool 等分组 help 叶子；删除已废弃指令说明。<br>④**重载统一**：新增 `server/DnReloadService.reloadAll()`；`/dn reload`、`WebEditorServer.doReload()`、Web 保存后 `configReloadModule` 全部委托它（补齐 GlobalLore/Gear/WorldRule 下发/ItemValue/Extract/Trade 缓存/PuzzleContainer/Lore 规则等 9 项差异，并把子弹/弹匣配置纳入）。<br>⑤**Web 安全默认**：`WebConfig.DEFAULT_ENABLED=false`、默认只监听 `127.0.0.1`（已有配置不受影响；监听非回环地址时启动 WARN）；`/dn web on` 启用。<br>⑥**权限自愈**：`permissions.json` 缺新增默认项时加载即按工厂默认补全写回。<br>⑦**面板/交互统一（B 批，ux-dev）**：术语统一（战局/搜打撤/爆破/换弹/弹匣/标记棒/仓库/特勤处/安全箱/网格背包/指令）；`/dn raid` 指令回执参数/正文修复；HUD 战局名显示字面量、维度名回退、不再丢正文；键位默认全不绑定（仅 R 键换弹/旋转保留）；大厅空列表提示指向 Web enabled；创造页拆 `deltanexus:items` + `deltanexus:tools`（9 根棒）、`/dn tool give` 支持 9 种 id、棒 tooltip 中英均走语言键；可见中文字面量清零。<br>⑧**测试/语言**：376 → **378** 个 GameTest 全绿（新增 `ExtractLeverTests` 2 例）；语言键 850 → **885**（中英一致，占位符审计通过）；`build/w14-gametest4.log`、`build/w14-build3.log`（jar 3,616,947 B，2026-10-22 收尾复跑）。<br>⑨**文档审计**：修 README/HANDOVER/AGENTS 中 `/dn ballistic`、spawner 配置路径、lock_demo/decrypt_demo、「gear 缺 /dn」等硬错；新增 `docs/REVIEW-0.6.0.md`、`docs/AUDIT-admin-web.md`、`docs/AUDIT-client-ux.md`。 |
| 0.6.0Beta（W15：HUD 与入口拆分） | **用户 m02081 反馈批闭环**（以代码实际为准；台账 `docs/PLAN-W15.md`）：<br>①**HUD 重做**：删除世界状态（天气/昼夜/维度）整块与统一面板里的子弹行；`client/hud/HudElement` 收敛为 `RAID_INFO/EXTRACT_POINTS/BULLET_TIER` 三元素；战局信息仍由 `DnHudOverlay` 画右上；新增/重写 `client/gui/BulletLevelHudOverlay`（屏幕左侧中部小方框、只显示等级数字、持 TACZ 枪械才显示）与 `client/gui/ExtractHudOverlay`（照 `.lib/mtkv_evachud` 观感的右侧纯文字「撤离点」面板：点名/状态/倒计时，分页、无图标无天气，与战局面板互不覆盖）；HUD 编辑器行数随枚举自动变 9 行。<br>②**撤离点队伍规则**：`RaidDefinition` 新增 `team_extract_points`（`{"team-1":["点id"]}`，可选、旧文件不改也兼容，队内去重保序、上限 64 队×64 点），`ExtractService` 的 tick/statesFor/interact 与 `ExtractLeverService` 共 4 处统一按 `allowedExtractPoints(teamId)`（全局点对所有队开放、队伍点追加）过滤；Web 战局页新增该字段编辑器。<br>③**入口彻底拆分**：`M` 只开搜打撤大厅，新增 `key.dn.open_bomb_lobby`（默认不绑定）只开爆破大厅；`MatchLobbyScreen` 删除页签（标题按类型）；`/dn raid`、`/dn bomb` 客户端各自打开对应大厅。<br>④**Web 拆分与引导**：Web 战局/爆破拆成独立导航页（不再靠页内下拉）、每页顶部提示条 + 「使用帮助」抽屉、战利品页改「表属性 + 条目摘要行点击展开 + 高级字段默认收起」、准入价值 64 位整数按十进制字符串读写（修复 Long.MAX 精度丢失导致的保存失败）。<br>⑤**价值区间 bug**：`MatchLobbyService` 对「已启用但未创建」的条目改用定义里的 `access_value`（此前恒为 0）。<br>⑥**测试/语言**：378 → **381** 全绿（`build/w15-gametest2.log`，新增 `RaidMatchTests.raid_definition_team_extract_points`、`ExtractServiceTests.extract_team_allowed_points`、`MatchRegistryTests.w15LobbyValueRangeFromDefinition`）；语言键 885 → **872**（删世界状态/页签等 15 键、加 2 键，中英一致）；`build/w15-build.log` 打包 3,624,668 B。 |
| 0.6.0Beta（W16：UI 前置库 / 游戏内配置页） | **接入 ModularUI 3.3.1 + 首个游戏内配置页**（以代码实际为准；台账 `docs/PLAN-W16.md`）：<br>①**UI 前置库选型与接法**：对比 Cloth Config / ConfigUI / MidnightLib / ModularUI 后选 **ModularUI 3.3.1**（LGPL-3.0，Forge 1.20.1 原生、无额外前置）；`gradle.properties` 新增 `modularui_dev_jar_path=libs/modularui-mc1.20.1-3.3.1-dev.jar`，`build.gradle` 用 `compileOnly files(...)`（ForgeGradle 的 `fg.deobf(files(...))` 不成立，同 TACZ），`mods.toml` 声明 `modularui` **可选**依赖（`mandatory=false` / `[3.0,)` / `ordering=AFTER` / `side=CLIENT`）——未装库时模组照常运行；**必须用 `-dev.jar`**（项目 `mapping_channel=official`，生产 jar 的 `ModularScreen` 是 SRG 名 `m_88315_`，用它编译会报「未实现 render」）；jar 在 `libs/`（`.gitignore` 忽略，不入库）。<br>②**分层约定**：`client/modularui/ModularUIRuntime`（**不含任何 `brachy.*` 引用**，只做 `ModList.isLoaded("modularui")` 探测 + 兜底）→ `client/modularui/ModularUIBridge`（唯一引用 ModularUI 的类，只做 `ClientGUI.open(...)` 转发，未装库时永不类加载）→ 各配置页 Screen。以后每加一页：Bridge 加 `openXxx()`、Runtime 加入口、`ClientConfigCommand` 挂子节点。<br>③**首个配置页 `/dn config world`**（客户端指令，`client/config/ClientConfigCommand`）：`client/modularui/WorldRuleConfigScreen extends CustomModularScreen`，`ModularPanel.defaultPanel("dn_world_rules",260,240)` 内 `ListWidget` 按 `WorldFeature.system()` 分「通用/搜打撤/爆破」三段列出 16 个世界功能开关（组内顺序 = `WorldFeature` 枚举序 = 网络位图位序，**禁止重排**；分组只影响展示，写位仍按 `ordinal()`），每行 `ToggleButton` 绑 `BoolValue.Dynamic`（读 `ClientWorldRuleState.isEnabled`），标题/当前维度/提示全走语言键，功能名复用既有 `gui.dn.tool.feature.<id>` 16 键。<br>④**回写通道**：新增 C2S `C2SSetWorldRulePacket`（`dimensionId`/`featureId`/`enabled`），服务端校验「玩家功能开关 + OP2 + 合法 feature id + 非空维度」后走四步 `WorldRuleConfig.setDimension → save() → WorldRuleService.invalidate() → sendToAll()`，界面侧先做乐观更新再发包；**协议 `dn5` → `dn6`**（29 包 = C2S 15 + S2C 14）。<br>⑤**降级**：未装 ModularUI 时 `/dn config world` 给出 `msg.dn.config.modularui_missing` 提示（并指引 `/dn world` 指令），不抛异常、不影响其它功能。<br>⑥**测试/语言**：381 → **384** 全绿（`build/w16-gametest.log`；新增 `WorldRuleTests.worldrule_set_packet_roundtrip`、`WorldRuleTests.worldrule_config_ui_degrades_without_modularui`、`I18nTests.i18n_w16_config_ui_keys_present`）；语言键 872 → **879**（+7，中英一致）；`build/w16-build2.log` 打包 3,636,706 B。 |
| 0.6.0Beta（W17：配置页配色统一） | **游戏内配置页配色统一到仓库色系**（以代码实际为准；台账 `docs/PLAN-W17.md`；起因 m01452「有点太丑了吧，可以与当前仓库色系统一吗」）：<br>①**新增 `client/modularui/DnModularTheme`**：以 **Java 侧注册** `dn` 主题（`IThemeApi.get().registerTheme("dn", json)`），**不用资源包 JSON**——颜色直接引用 `DnUiTheme` 常量（`PANEL_BACKGROUND` / `EDGE_LIGHT` / `HOVER_BORDER` / `TEXT_PRIMARY` / `TEXT_MUTED` / `SECTION_TEXT`），改色板时配置页自动跟着变，单一事实源；父主题取 `DEFAULT`（不用 `vanilla`，避免带回原版九宫格贴图）。`WorldRuleConfigScreen` 构造器 `useTheme(DnModularTheme.THEME_ID)` 生效。<br>②**登记时机（关键坑）**：必须在 **`FMLCommonSetupEvent`**（`client/ClientSetup.java:39-42` `event.enqueueWork(ModularUIRuntime::registerTheme)`），**不能**放 `FMLClientSetupEvent`——Forge 的 `ClientModLoader#onResourceReload` 把 mod 加载拆成两半，`FMLClientSetupEvent` 与 `ThemeManager#apply` 在第一次资源重载里并发，晚一步主题就丢一次（要等 `/mui reload_themes` 才回来）。`ThemeManager` 每次重载清空**已解析**主题但不清理 `ThemeAPI.INSTANCE.defaultThemes`（Java 侧登记表），重载时会把「Java 登记过但没有同名 JSON」的主题补进去，所以登记一次即长期有效。<br>③**widget 主题必须成对写 `:hover`**：`ThemeManager.ThemeJson#parse`（`ThemeManager.java:385`）在「有常规态、无悬停态」时把 hover 的 `background` 标成 `"none"`，`Widget#getThemeBackground`（`Widget.java:311-320`）随即回退到常规态背景 → **悬停毫无视觉反馈**（不是消失）。`panel` / `toggleButton` / `scrollbar` 三个都成对定义。<br>④**开关外观必须由界面显式传**：`ToggleButton.background(boolean, IDrawable)` 会 `disableThemeBackground(true)` 并写 state 背景，`AbstractCycleButtonWidget#getCurrentBackground`（`AbstractCycleButtonWidget.java:210-221`）优先返回 state 背景 → 主题里的 `toggleButton` 背景永远不会被画出来。界面改调 `DnModularTheme.toggleBackground(on)` / `toggleHoverBackground(on)`；分组之间加同色分隔线。<br>⑤**验证**：`python build/check-javac.py` FILES=430 EXIT=0；`./gradlew runGameTestServer` **384 全绿**（`build/w17-gametest3.log`，基线未变——W17 是纯客户端渲染，无 GameTest 覆盖面）；`python build/w13-lang-check.py` 879/879 PASS；`./gradlew build` 成功（`build/w17-build4.log`，`build/libs/deltanexus-0.6.0Beta.jar` 3,639,505 B）；`ModularUIRuntime.java` 内 `grep -c "brachy\."` = 0（分层未破）；版本号保持 `0.6.0Beta`。 |
| 0.6.0Beta（W18：必需前置 / 勾选框事故 / 0.6.0 清单） | **ModularUI 转必需前置 + 勾选框配色事故修复 + 0.6.0Beta 内容归档**（以代码实际为准；台账 `docs/PLAN-W18.md`，决策 D-31/D-32，清单 `docs/CHANGELOG-0.6.0.md`；来源 m02470 + m02607）：<br>①**必需前置**：`mods.toml` 的 `modularui` 依赖从 `mandatory=false` + `[3.0,)` 改为 `mandatory=true` + `versionRange="[3.3,)"`，`ordering="AFTER"` 与 `side="CLIENT"` 保持——客户端缺库/版本低于 3.3 直接启动失败并给出缺失提示（不再静默降级）；`side` 写 `CLIENT` 而非 `BOTH` 是因为本模组服务端从不加载 `brachy.*`，专用服务端与 `runGameTestServer` 不需要装库；版本收紧到 3.3 是因为 `DnModularTheme` 用到 `IThemeApi.registerTheme(String, JsonBuilder)`。`ModularUIRuntime` 的探测与 `msg.dn.config.modularui_missing` 兜底**保留**（服务端/GameTest/库被强制跳过时仍须安全空操作）。<br>②**勾选框事故修复**：`client/modularui/DnModularTheme` 开态由「`fill(HOVER_BORDER)` + `frame(HOVER_BORDER)` 整块纯金」改为「暗金底 `TOGGLE_ON_BG=0xFF3A2F14` + 金框 `TOGGLE_ON_EDGE=DnUiTheme.HOVER_BORDER`」，悬停填充 `TOGGLE_ON_HOVER_BG=0xFF4E3F1B`（只提亮一档、边框仍金）。原因：12px 方块竖排 16 行时整块纯金会连成一片黄、数不清开了几个（用户 m02470 反馈）；约束写进 `AGENTS.md` §3 第 15 条 + `docs/DECISIONS.md` D-32。<br>③**0.6.0Beta 内容归档**：新建 `docs/CHANGELOG-0.6.0.md`（§1 按 W1–W18 十一批次列玩家可感知变化、§2 四类分类、§3「用户要求 vs 实际交付」对照、§4 风险清单（协议 dn1→dn6 / 被删功能 / 被改语义配置 / 已知问题）、§5 需用户逐项指认的 8 条、§6 用户原话）。<br>④**参考文档库登记**：`AGENTS.md` 新增 §0.5，登记 `C:\CodeSpace\Java\forgedocs`（Forge 1.20.1 官方文档 70 篇）与 `C:\CodeSpace\Java\modularUIdocs`（ModularUI 3.3.1 API 索引 497 类 / 7975 成员 + 9 份分册），并说明 `.lib/ModularUI-3.3.1-src`（源码，只读）与 `docs/ref-libs/`（自写分析）的区别。<br>**验证**：`python build/check-javac.py` `FILES=430 EXIT=0`；`./gradlew runGameTestServer` **384 全绿**（`build/w18-gametest.log`，基线未变）；`python build/w13-lang-check.py` 879/879 PASS；`./gradlew build` 成功（`build/w18-build.log`，`build/libs/deltanexus-0.6.0Beta.jar` 3,639,915 B）；`ModularUIRuntime.java` 内 `brachy.` 计数 = 0。版本号保持 `0.6.0Beta`。 |
| 0.6.0Beta（W19：Web 不自动启动 / 大胆切割 / 表级三字段 / 第二配置页） | **用户 m01413 七条反馈闭环**（以代码实际为准；台账 `docs/PLAN-W13.md` 之后的 W19 段，决策 D-34）：<br>①**Web 永不自动启动**：`web-editor.yml` 的 `enabled` 字段整体删除，`/dn web on|off` 只管本次进程；<br>②**W1–W18 六类遗留彻底删除**（`LootTrigger` / 四个 `@Deprecated` 空壳 / 旧弹甲清理 / `PuzzleContainerBlockEntity`+`Menu`+`Screen` / v1-v3 战利品迁移 / Web 高级折叠区）；<br>③**战利品表级三字段** `display_name` / `reset_seconds` / `global` + 容器标题三级回落（不再出现裸翻译键）；<br>④**`openmode` 可发现性补齐**（help / info / Tab 补全 / `direct|lock|decrypt`）；<br>⑤**游戏内第二配置页 `/dn config loot`**（表级字段 + UI 重做后新增「掉落条目」页签，条目树增删改，见 D-34 的 ⚠ 说明）。<br>**验证**：`FILES=439 EXIT=0`；**398 全绿**；`942/942` PASS；jar 3,707,595 B；注册项 76。 |
| 0.6.0Beta（W20：战利品容器三问） | **用户 m04977「容器打开没有东西 / reset 没有记录 / reset 要多两种形态」**（决策 D-35）：<br>①「打开容器没有东西」= 覆盖层门控 bug（`hasAny()` 恒 false 导致整块覆盖层不画），改为只判 `containerMode()`；<br>②「reset 没有搜刮记录」= `POSITION_IDS` 缺维度键 + `resetAt` 的 `level` 参数未使用，改为 `Map<PositionKey, UUID>`；<br>③`/dn loot reset` 扩成四种形态：`reset` / `reset <pos> [world]` / `reset <pos> <pos2> [world]`（双角盒）/ `reset <world>`（整维度）；<br>④`BlockPos` 在 1.20.1 没有 `min`/`max`，盒归一必须手写逐轴 `Math.min`/`Math.max`。<br>**验证**：`FILES=439 EXIT=0`；**398 全绿**（`run/logs/latest.log:213`）；`942/942` PASS；jar 3,707,595 B（1439 条目）。 |
| 0.6.0Beta（W21：搜刮改成「开箱自动逐格揭开」） | **用户 m05640「搜刮我不是要这种，要和插件的效果一样」——照 PhatLoots 手感重做**（决策 D-36）：<br>①**服务端流程**：`LootSearchService.beginLoot` 开箱即 `LootService.prepareForContainer` 整表掷一次 → 切成 ≤54 堆铺进容器 → `LootSearchSession` 按每格时长排绝对时间轴 → `tick` 里 `nextDueSlot` 到点 `revealSlot` 并 `container.setItem(slot, real)` → 全部揭开后 `finish`（表 `resets()` 时启动 W20 的冷却）；`ServerPlayer` 每 tick 自动 `broadcastChanges`，无需手动广播；<br>②**真物品留槽里玩家自己拿**：`LootContainerMenu` 的 54 格改由服务端 `SimpleContainer` 真实持有，新增 `LootSlot` 对占位物 `mayPickup`/`allowModification` 返回 false、`quickMoveStack` 直接返回 `EMPTY`；<br>③**占位物 `deltanexus:loot_search_item`**（`stacksTo(1)` + `Rarity.EPIC`，模型 `{"parent":"minecraft:item/compass"}`）；<br>④**单格时长按物品「类」**：`grid_classes.json` 新增独立键 `search_seconds`（默认 `common 0.4 / rare 0.8 / epic 1.2 / legendary 1.8`，兜底 0.5，夹 `[0.05, 30]`），不塞进颜色数组；<br>⑤**关界面只是暂停**：`pause` 挪进 `PAUSED`，重开 `resume` 续上（空格不占时间）；<br>⑥**删掉 4 个搜索网络包 + `ClientLootSearchState` + 8 个单测**，注册项 76 → 72（C2S 42 + S2C 30），协议仍 `dn6`。<br>**验证**：`FILES=433 EXIT=0`；**392 全绿**（`run/logs/latest.log:298`，398 − 删 8 例）；`942/942` PASS；jar 3,697,856 B（1433 条目，`build --offline --no-daemon`）。 |
| 0.6.0Beta（B7 收口：界面迁移取消） | **用户 m04761「完成B7 最后一项」→ 取证后请示 → m04866「那算了不迁了」**（决策 D-48）：<br>① 取证结论：ModularUI 的**真槽位只能活在 `ModularContainerMenu` 里**，而 `ModularContainerMenu.java:67` 的构造器第一句就 `throw new IllegalArgumentException("Do not open the modular container the forge way. Use an UIFactory!")` —— 不能用 Forge 的 `player.openMenu(...)` 打开；`ModularScreen.getContainer()`（`ModularScreen.java:672`）还会对非 `ModularContainerMenu` 直接强转抛 `ClassCastException`。<br>② 两条路的成本差一个量级：纯客户端 7 个界面（工作台 425 / 制造台 379 / 交易行 671 / 特勤处 357 / 大厅 624 / 安全锁 420 / 电脑解密 416 ≈ 3300 行）`isClientOnly()` 经 `!isContainerScreen()` 短路，与现有 `GenericConfigScreen` 同路、风险低；带槽位的仓库 1352 + 装备 + 钥匙包则要整体换 `ModularContainerMenu` 子类 + `ModularSlot`/`ItemSlot` 绑定 + 重做 Shift 分组 + 重做滚动视口与出售模式多选拖选。<br>③ 用户选择**两条都不走**，明确回答「那算了不迁了」（不是「以后再迁」，是取消）。<br>④ **代码一行未改**，`git status` 干净（HEAD = `86c2d4e`）；只改文档。<br>⑤ B7 四项至此全部收口：配置编辑器 ✅（`dce6289`）、撤离点工具 + HUD 增强 ✅（随 B8）、指令树改造 ✅（随 B8）、界面迁移 ❌（用户取消）。<br>⑥ **保留的既有资产**：`client/modularui/` 7 个类不动；`DnUiTheme` / `DnPanelTheme` 两套自绘主题继续服务仓库等界面；ModularUI 仍是必需前置（配置页依赖它）。 |
| 0.6.0Beta（B10g：配置编辑器读错文件——路径少拼一层子目录） | **用户 m07844「你这还是有问题呀,我用网页端填才行」**（决策 D-56）：<br>①**根因**：`CfgSchemaProvider.resolve` 把 `schema.file()` 的 `"raids/"` / `"bomb/"` 当成「这页是不是多文件」的布尔标记，拼路径时把前缀扔了（`base.resolve(id + ".json")` 而非 `base.resolve(file).resolve(id + ".json")`）→ `raid` 页读写 `match/factory.json`，真文件在 `match/raids/factory.json`。<br>②**磁盘物证**：用户机器 `config/deltanexus/match/factory.json` 只有 47 字节、内容恰好 `{"extract_points": ["extract_1"]}`（mtime 19:08），与截图「只有可用撤离点有值」逐字吻合 ——是编辑器自己写错路径造出来的。<br>③**`listFileIds` 同病**：用 `resolveDir(schema)`（`match/`）而非 `match/raids/`，只列出那一个错位文件 → `needsFileChoice` false → 工具栏不画「选文件」按钮；B10f 的选择界面逻辑正确，是目录喂错了。<br>④**修法**：`resolve` 拼子目录；抽 `resolveFileDir(schema)` 让列目录与拼路径共用；新增 `public static effectiveFileId(pageId, fileId)` 统一「空 = 用第一个」，`resolve` / `C2SCfgRequestPacket` / `C2SCfgEditPacket.snapshot` 三处共用（修掉「保存回执带空 fileId」）；`defaultFor` 补 `raid` / `bomb` 骨架分支且 `id` 取 `effectiveFileId`；新增只读探针 `resolveForTest(pageId, fileId)`。<br>⑤**教训**：`build/ProbeEditorView.java` 探针自己实现了正确的路径拼接，**探针一直在证明「文件读得出来」，而问题在「读的是哪个文件」** —— 探针复刻界面逻辑必须逐行对照产品代码，不能只对「读值」不对「拼路径」。<br>验证：`FILES=492 EXIT=0` / `All 462 required tests passed :)`（`run/logs/latest.log:203-204`，2026-11-16 20:42:34；+`B7ConfigSchemaTests.multiFilePagesResolveIntoSubdirectory`）/ jar 4,054,183 B / 1535 条目 / 语言键 1413-1413 PASS；协议仍 `dn6`、注册项仍 84 |
| 0.6.0Beta（B10f：进编辑器之前先选文件——多文件页不许替玩家猜） | **用户 m07554「还是不行，例外能不能在编辑战局之前给个选择要编辑的战局的界面，终端里面战局的各项还是空」**（决策 D-55）：<br>①**根因**：`TerminalScreen.page(...)` 把 `fileId` 硬编码成空串 → `C2SCfgRequestPacket.handle` 取 `CfgSchemaProvider.listFileIds` 的第一个 → 该列表用 `.sorted()` **字母序** → `example` < `factory` → 永远打开 `example.json`（示例文件：1 个出生点 / `extract_points: []` / `hooks` 全空）。**编辑器读值是正确的一**（`ProbeEditorView raid example` 34 字段 1 空 / `raid factory` 52 字段 1 空），问题是「打开哪个文件」。<br>②**新增 `client/gui/CfgFilePickerScreen`**：自绘文件列表（`DnUiTheme.drawPanel` + `BACKDROP` + 悬停高亮 + 点面板外关闭），与 `TerminalScreen` 同风格；**自绘的理由**是它出现在编辑器之前，缺 ModularUI 时也必须能开。<br>③**`CfgSchemaProvider.needsFileChoice(List<String>)` 纯函数**：真实文件数 > 1 才问；单文件页面约定是「只含一个空串」，空串不计入。抽纯函数理由同 `CfgJsonPath.rebasePath`（界面类带 `brachy.*`，专用服务端跑不了 GameTest）。<br>④**`ClientConfigCommand.tickEdit` 分叉**：`autoPick && matches(page, "")` 且需要选择时先弹界面，**排在「首次播放教程」之前**（否则教程把人送进 example.json）；`wantedFile` 在清空 `pendingEditFile` **之前**捕获（否则超时兜底丢玩家选的文件）。<br>⑤**编辑器标题栏切文件按钮**改弹同一界面（原来是「点一下循环到下一个文件」）。<br>验证：`FILES=492 EXIT=0` / `All 461 required tests passed :)`（`run/logs/latest.log:205-206`，2026-11-16 19:26:04；+`B7ConfigSchemaTests.fileChoiceOnlyWhenSeveralRealFiles`）/ jar 4,052,336 B / 1535 条目 / 语言键 1413-1413 PASS；协议仍 `dn6`、注册项仍 84 |
| 0.6.0Beta（B10e2：配置编辑器加固——占位符绝不落盘 + 错误必达 + 空集合可见） | **用户 m07170「你健壮一下它」**（决策 D-54）：<br>①**服务端三道闸门**：`CfgSchemaProvider.applyEdits` 拒绝含字面占位符的 `Edit.path`、`mutateArray` 拒绝含占位符的 `arrayPath`、`mutateMapKey` 拒绝占位符键名；新增 `public static boolean hasLiteralPlaceholder(String)` 三处共用（**必须 public**，GameTest 在 `com.deltanexus.system.test` 包，包级私有报 9 条「不是公开的」——与 B10e 的 `pathMatches` 同一个坑，第二次踩）；<br>②**历史坏键清理**：`normalizeExtractPoints` 开头 `points.keySet().removeIf(CfgSchemaProvider::isPlaceholderSegment)`，删掉 `extract/points.json` 里键名叫 `<id>` 的点（旧界面重挂 bug 造的，加载时本来就被 `ExtractPoint.fromJson` 整点跳过）；`snapshot` 对 extract 页先过 `sanitizeForDisplay`（**只清内存副本、不偷偷写盘**，玩家下次保存时坏键顺带消失）；<br>③**错误必达**：`S2CCfgSchemaPacket.ClientHandler` 原来走 5 参 `ClientCfgState.set`（内部传 `List.of()`）**把服务端的 `errors` 整个丢掉**——权限不足 / 未知页面 / 往返校验失败全都显示不出来，玩家只看到空表单；改成 6 参重载（`ClientCfgState.java:41` 本来就有）；<br>④**空集合可见**：`GenericConfigScreen` 新增 `emptyHint` + `isRaidExtractPoints`，`appendList` / `appendMap` 在 0 项时插一行 `§8` 说明；`raid` 页的 `extract_points` 用专门文案（`gui.dn.cfg.empty.extract_points`）讲清「进局后无论站哪儿都撤不出去」；<br>⑤**枚举越界提示**：`enumButton` 的 `indexOf == -1` 原来 `(-1+1)%size == 0` → 点一下总是跳到 `options[0]`（`shape` 跳回 `box`，看起来就像「改了又变回去」），现在先提示「当前值 X 不在可选项里，点一下会改成 Y」；<br>⑥ `mutateArray` 写完也补跑 `normalizeExtractPoints`（原来只有 `applyEdits` / `mutateMapKey` 有）。<br>**验证**：`python build/check-javac.py` `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` **460 全绿**（`run/logs/latest.log:211-212`，2026-11-16 18:52:30，459 → 460 = `B7ConfigSchemaTests.literalPlaceholdersNeverReachDisk` 1 例）；`python build/lang-check.py` 1410/1410 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,047,433 B / 1534 条目；协议仍 `dn6`，注册项仍 84。 |
| 0.6.0Beta（B10e：配置编辑器占位符保存 + 撤离点规范化 + 开局倒计时） | **用户 m06619「默认的数据在编辑器是不显示还是没有，为什么我把判定形状从box改成cy之后保存又给我变成box，开局倒计时要有提示，可以说聊天框或者弹窗，撤离点撤不出去等等」**（决策 D-53）：<br>①**「保存又变回 box」= 整批保存被拒**：schema 里字典值的子字段路径是模板 `points.<id>.shape`，客户端拼真实键名 `points.example.shape`，`CfgSchemaProvider.findField` 原来要求 `path.equals(field.path())` 完全相等 → `applyEdits` 一条找不到就 `Result.fail("未知配置项: …")` → **一条都不写盘**；改成 `pathMatches` 逐段匹配（`<id>`/`*` 占位符，**段数不同直接 false**，否则子字段会写到父对象上）；`CfgSchemaDiff.rebased` 原来是自己写的第二套「取叶子名」逻辑（B10 只修了 `GenericConfigScreen.rebased`），改成委托 `CfgJsonPath.rebasePath`；**同一个 bug 影响六页**（extract / loot / worldrules / value / gridclass / sizes）；<br>②**撤离点「撤不出去」三件事叠加**：战局 `extract_points` 为空（`ExtractService.tick` 里 `if (pointRefs.isEmpty()) continue;` 直接跳过）+ `open_seconds` 全仓无调用者（死配置）+ 改坏几何的点被 `ExtractPoint.fromJson` **整点丢弃**（只留一行 warn，而 `roundTripProblem` 对 extract 落 `default: return null`）；新增 `normalizeExtractPoints` 在 `applyEdits` 与 `mutateMapKey` 的 `roundTripProblem` **之前**各跑一次（补 `display_name` / `dimension` / `shape` / `settlement` / `requirement` / 几何，box ↔ cylinder **取外接圆** `radius = sqrt(halfX²+halfZ²)`），`roundTripProblem` 补 `case "extract"` 逐点跑真实解析器；<br>③**开局倒计时**：新增纯函数 `MatchInstance.secondsToStart(phase, now, phaseChangedAt, prepareMs)`（`PREPARING` 倒计时 / `IDLE`·`QUEUED`·null → **-1**「没有确定时间」/ `RUNNING` 及之后 → 0），`MatchEvents.onServerTick` **拆两个重载**（原循环有 `if (phase == previous) continue;` 只在切换那一 tick 跑，倒计时必须每秒跑），双参版先跑 `broadcastStartCountdown`：actionbar 每秒刷新 + `isKeyCountdownSecond`（10/5/3/2/1）额外聊天框，节流双判 + `size() > 64` 时 `retainAll(live)`；<br>④**「默认值显示」不填进输入框**：改成标签后缀 `§8（未设置）`（`gui.dn.cfg.unset`），按 `baseline` 判断——填进去就分不清「文件里写了 box」和「没写、程序按 box 兜底」，数字字段填 0 更像「玩家设成 0 秒」（`TextFieldWidget` 在 ModularUI 3.3.1 没有 placeholder 能力）。<br>**验证**：`python build/check-javac.py` `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` **458 全绿**（`run/logs/latest.log:204-205`，2026-11-16 17:35:41，455 → 458 = `B7ConfigSchemaTests` 3 例）；`python build/lang-check.py` 1407/1407 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,044,196 B / 1534 条目；协议仍 `dn6`，注册项仍 84。 |
| 0.6.0Beta（B10d：大厅人数刷新 + 加入不立刻传送） | **用户 m06261「可以加入了，但是人数还是0/16，准备之后也是0/16，加入之后不要传送到出生点，而是等对局开始后统一传送」**（决策 D-52）：<br>①**人数不刷新是「没人广播」不是「算错了」**：`MatchLobbyService.entry()` 的 `players` 一直取自 `instance.playerCount()`；但 `C2SMatchJoinPacket` / `C2SMatchReadyPacket` / `C2SMatchLeavePacket` 三个成功路径只回单人的 `S2CMatchStatePacket`，从不重发列表，`MatchLobbyScreen` 也没有 `tick()` 覆写（只在 `init()` 拉一次）→ 界面停在打开那一刻；<br>②**修法**：新增 `S2CMatchListPacket.broadcast(MinecraftServer, MatchType)`（遍历 `playerList`，**只推给 `PermissionManager.canUseFeatures` 通过的玩家**，守住 `C2SMatchListQueryPacket` 的同一条权限线），三个包成功路径各调一次；`MatchLobbyScreen` 加 `tick()` + `AUTO_REFRESH_MS = 2000L` 兜底；<br>③**传送时机**：新增纯函数 `MatchEvents.shouldTeleportOnJoin(MatchPhase)`（**只有 `RUNNING` 返回 true**），`afterJoin` 未开局不再传送、改发 `msg.dn.match.join.waiting`；`MatchEvents.onServerTick` 的 RUNNING 分支遍历 `playersView()` 统一传送（`teleportToSpawn` 由 `void` 改 `boolean` 以统计人数）；<br>④**爆破同理由**：`BombService.afterJoin` 按阶段决定是否 `teleportToTeamSpawn`，新增 `teleportAllToSpawn` 供 RUNNING 分支调用，`msg.dn.bomb.join.spawned` 只在真传送了才发；<br>⑤**背包快照与 `hooks.on_join` 仍留在 `afterJoin`**——它们描述「这个人进局了」，与「人放在哪」正交。<br>**验证**：`python build/check-javac.py` `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` **455 全绿**（`run/logs/latest.log:288-289`，2026-11-16 16:30:02，454 → 455 = `MatchRegistryTests.b10dTeleportOnlyOnRunning` 1 例）；`python build/lang-check.py` 1404/1404 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,036,239 B / 1534 条目；协议仍 `dn6`，注册项仍 84。 |
| 0.6.0Beta（B10c：「加入」死锁修复 + 创造页合并） | **用户 m06735 截图（大厅 `factory`「未开始 / 0/16 / --」，点加入无反应）+ m06737「无法进入；我不是把创造标签页物品和标记棒合并吗」+ m06802「合成一个页,叫：”三角联结：辅助工具“」**（决策 D-51）：<br>①**死锁根因是语义搞反**：`MatchStatus.joinWindowOpen()` 只认 `RUNNING`，把「还没开局，进来准备」的 IDLE/QUEUED 当成「不许进」→ `joinable` 在未开始时恒 false（按钮置灰 + 服务端也拒）；等进 RUNNING 又要过 `mid_join` 窗口（出厂 `deadline_second=300`），而进 RUNNING 必须先有人加入并 `allReady()` → **单人永远进不去**；<br>②**修法**：`joinWindowOpen()` = `NOT_STARTED \|\| RUNNING`；`joinable` = `!instanceIsFull(instance) && status.joinWindowOpen() && (status != RUNNING || inMidJoinWindow(...))`（新增 `instanceIsFull`，无实例当未满）；<br>③**第二层缺陷**：`MatchLobbyService.entries()` 遍历的是**定义**不是实例，从没 `/dn raid start` 过的定义也在大厅，点加入时 `MatchManager.byId` 为空 → `REASON_NOT_FOUND`；`C2SMatchJoinPacket` 新增 `autoStart()` 先开一局再重查；<br>④**`enabled` 守卫只放自动开局路径**：`MatchRegistry.start` 的三道闸**故意不含 `enabled`**，因为 `/dn raid start` 要保留「手动强开禁用战局」的能力——契约拆成「定义可见性」与「自动开局门槛」两层（这条是测试首跑红之后才想清楚的）；<br>⑤**创造页合并**：`ModCreativeTabs` 删 `TOOLS_REGISTRY_ID` / `TOOLS_TITLE_KEY` / `TOOLS`，九棒按 B6 四组顺序连同绑定器全入 `items` 一页，标题改「三角联结：辅助工具」/「DeltaNexus: Utility Tools」，删 `itemGroup.deltanexus.tools`；**注册名 `items` 不变**（注册表键，改了无玩家可见收益）；顺带修 `tool/ToolItems.java` 过时 javadoc。<br>**验证**：`python build/check-javac.py` `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` **454 全绿**（`run/logs/latest.log:199-200`，2026-11-16 16:02:59，453 → 454 = `MatchRegistryTests` 1 例）；`python build/lang-check.py` 1402/1402 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,033,869 B / 1534 条目；协议仍 `dn6`，注册项仍 84。 |
| 0.6.0Beta（B10b：配置编辑器三缺陷修复 + 搜打撤完整教程） | **用户 m05318「你把搜打撤在一个大类完整的一个配置教程给我……不是那一种大致讲几句就没有的空话」**（决策 D-50）：<br>①**缺陷 1（静默丢数据）**：`hooks.*` 在 schema 里声明成 `text` 而实际是字符串数组 → 编辑器把数组渲染成紧凑 JSON 字符串 → 用户一改就把整个 `JsonArray` 替换成字符串 → `RaidDefinition.stringList` 只认 `isJsonArray()` 返回空表 → **命令全丢且 `roundTripProblem` 查不出来**；改用 `commandList` helper（`bomb()` 页早就这么写）；<br>②**缺陷 2（schema 漏字段）**：`spawner_*` 六个扁平字段 + `team_extract_points` 完全不在 raid schema 里 → 游戏内改不了刷兵；覆盖率测试没红是因为 `CfgSchemaDiff.coverage` 的**分母来自 schema**，漏字段不进分母（结构性盲区），补 `raidSchemaCoversEveryWrittenKey` 用 `defaultJson` 实际键集反向校验；<br>③**缺陷 3（路径拼错）**：`GenericConfigScreen.rebased` 无条件取「最后一个 `.` 之后的叶子名」重挂，对 `extract_points[0]` 这种「容器路径+占位符」多拼一层 → 读永远 null、写会建幽灵键，影响全部标量数组；抽成纯函数 `CfgJsonPath.rebasePath`（**界面类带 `brachy.*`，专用服务端跑不了 GameTest，只有纯函数能断言**），**空父路径必须保留元素自身路径**——返回空串会被 `set` 当成「原地替换根」抹掉整份配置，这条是测试首跑红出来的；<br>④**附带**：`appendMap` 补「字典的值是数组/字典」分支（`team_extract_points` 的值就是数组）；<br>⑤**教程 `docs/GUIDE-RAID-CONFIG.md`**（1404 行 / 56,520 B）：§0 三种入口 + 编辑器能力边界表 + 生效规则、§1 12 系统分档、§2 最小闭环 7 步、§3 逐系统详解、§4 完整实战「废弃工厂」、§5 30 条自检、§6 25 行排错、§7 字段速查；并改掉教程里三处错误（`/dn raid edit ... extract_points` 不存在、`info` 打的是个数不是 id 列表、五行刷兵 `edit` 同样改不了）。<br>**验证**：`python build/check-javac.py` `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` **453 全绿**（`run/logs/latest.log:200`，2026-11-16 15:22:10，450 → 453 = `B7ConfigSchemaTests` 3 例）；`python build/lang-check.py` 1403/1403 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,032,550 B / 1534 条目；协议仍 `dn6`，注册项仍 84。 |
| 0.6.0Beta（B10：配置编辑器「打不开」修复 + 终端改版为配置中心） | **用户 m04939 截图（编辑器一片空白 + 「收到的快照不是当前页」）+ m04941「终端不用留功能的入口，他的重点是配置」**（决策 D-49）：<br>①**真 bug**：`C2SCfgRequestPacket.handle` 对空 `fileId` 回填该页第一个文件（`raid` → `example`），而客户端 `ClientCfgState.matches(page, "")` 拿空串比 `"example"` 永远不等 → `tickEdit` 等包超时 → 开界面后 `onUpdate` 仍不匹配 → 打「收到的快照不是当前页」并 `return`，**永不 `applySnapshot()`**；同一个空 `fileId` 还让多文件页保存报「配置文件路径不合法」；<br>②**修三处**：`ClientCfgState.matches` 对空 file 放宽为只比页（语义 = 服务端替我选的，我认）；`GenericConfigScreen.onUpdate` 匹配后把 `ClientCfgState.fileId()` 写回自身静态字段；`ClientConfigCommand.tickEdit` 同样取 `ClientCfgState.fileId()` 再开界面——**只放宽 `matches` 不够**，保存/切文件/数组增删的包仍会带空 id；<br>③**终端改版**：`TerminalScreen` 整文件重写，删「功能」段 6 项，18 个配置页按场景分三组（战局 4 / 物品与数值 9 / 系统 6）+ 辅助 3 项 = **4 组 22 项**；`COLS=4` / `BTN_W=90` / `BTN_H=16`，面板 384×222（GUI 缩放 2 的 854×480 窗口虚拟 427×240，两方向剩 40 余 px，**再加一行就溢出**）；<br>④**删提示小字**：底栏「点击进入 · P 键随时打开 · Esc 关闭」连 `KEY_HINT` 常量一起删；<br>⑤**创造页**：三页命名早已统一（「三角联结：物品 / 标记棒 / 分级弹药」），用户看到的是旧客户端缓存；删零引用死键 `itemGroup.deltanexus`，`ModCreativeTabs` javadoc 两页→三页。<br>**验证**：`python build/check-javac.py` `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` **450 全绿**（`run/logs/latest.log:284`，2026-11-16 14:25:54，449 → 450 = `emptyFileIdMeansServerPicks` 1 例）；`python build/lang-check.py` 1384/1384 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,029,344 B / 1534 条目；协议仍 `dn6`，注册项仍 84。 |
| 0.6.0Beta（B8：终端总览 GUI + 指令树 4 顶层 + 引导教程 + 撤离点 HUD 方向/距离） | **用户 m03783「都改成游戏内UI了，怎么入口还是要指令」+ m03784「还有添加引导教程，以及HUD辅助/增强系统等」**（决策 D-47）：<br>①**主入口**：新建 `client/gui/TerminalScreen`，默认键 **P**（`client/KeyBindings.OPEN_TERMINAL`），`/dn` 裸指令同效——`client/DnClientCommands` 给 `literal("dn")` 挂 `.executes(...)`，靠 `ClientCommandHandler.mergeServerCommands` + `CommandNode.addChild`「同名节点后到的只覆盖 `command` 字段」压过服务端 `CommandDN` 的 `executes(help)`；一屏三段 14 入口；<br>②**指令树 4 顶层**：`/dn`（终端）/ `/dn admin` / `/dn config` / `/dn help`。`CommandDN.attachAdminMirror` 取 `dn` 节点，对 29 个子指令各挂 `Commands.literal(name).redirect(target)`——**不复制节点树**（改一处两边同步），**权限不绕过**（javap 核实 `parseNodes` 进入子节点前就调 `canUse`，跳转后走目标节点自己的 requirement）；旧顶层**全部保留可敲**（`CommandNode.children` 是 private final `Map` 无 remove API，摘不掉也不该摘）；<br>③**引导教程**：`client/config/TutorialState`（`seen` / `replayRequested` / `step`，**不写盘**——写盘会引入「配置损坏导致教程卡死」）+ `client/gui/TutorialScreen`（7 步，**独立 Screen 而非编辑器浮层**：编辑器收到快照会重建整张表单，浮层容易错位；且没装 ModularUI 时也能讲清「你得装库」；`Esc` 等同跳过，教程不该把玩家困住）；`ClientConfigCommand.tickEdit` 里 `shouldAutoStart()` 时先播教程再开编辑器；<br>④**撤离点 HUD 方向 + 距离**：`S2CExtractionStatesPacket.Entry` 5 → 9 字段（`centerX/Y/Z` + `dimension`），**中心点在服务端算好再发**（`ExtractService.centerOf`：box 取 AABB 中点、cylinder 取 `y + height/2`）——形状是配置细节，不该漏到客户端；`normalize` 加 `safe(double)` 把 NaN/无穷归 0（否则客户端 `sqrt(NaN)` → `Math.round` → `Integer.MIN_VALUE` → 取模越界崩客户端）；`ClientExtractState.Entry` 加 `horizontalDistanceTo` / `bearingFrom`（**只算水平距离**，撤离点判定本身就是水平范围 + y 区间；方位角 `atan2(-dx, dz)` 与 Minecraft yaw 同约定，0 = 朝 +Z、90 = 朝 −X）；`ExtractHudOverlay` 行变成「箭头 → 名称 → 距离 → 状态」，箭头每 45° 一档共 8 向、**跨维度返回空串不指引走不到的方向**；`DnHudConfig` + `HudEditorScreen` 加两个开关（默认开）；<br>⑤**一条老测试因设计演进改断言**：`MatchRegistryTests.w12CommandTreeRaidBombWithoutAdmin` 原断言 `/dn admin` 不存在（W12 删的），改为「必须存在 + `admin.raid` 的 redirect 目标 `==` `/dn raid` 节点对象」。<br>**验证**：`python build/check-javac.py` `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` **449 全绿**（`run/logs/latest.log:205`，2026-11-16 13:36:46，445 → 449 = `ExtractServiceTests` 4 例）；`python build/lang-check.py` 1396/1396 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,029,271 B / 1534 条目；协议仍 `dn6`，注册项仍 84（未新增网络包）。 |
| 0.6.0Beta（B7：游戏内通用配置编辑器） | **用户 m02161「实现游戏内可视化UI配置，要求：覆盖95%以上的配置」**（决策 D-46）：<br>①**schema 驱动**：服务端下发「当前 JSON + 字段结构」（`config/schema/` 8 个类），客户端一套 `GenericConfigScreen` 渲染器画全部表单；加新配置项不用再写界面；<br>②**18 个配置页**：`CfgSchemas` 定义 `raid` / `bomb` / `matchglobal` / `extract` / `loot` / `worldrules` / `value` / `ballistic` / `magazines` / `puzzle` / `trade` / `gridclass` / `upgrade` / `lore` / `safebox` / `dfs` / `sizes` / `workbenches`，**463 个键路径覆盖率 100%**（GameTest 断言每页 ≥ 95%）；<br>③**四个 Cfg 网络包**：`C2SCfgRequestPacket` / `S2CCfgSchemaPacket`（schema + values + fileIds + errors）/ `C2SCfgEditPacket`（`List<Edit>`，`value == null` = 删键）/ `C2SCfgArrayPacket`（`key` 空 = 数组增删，非空 = 字典键增删）；注册项 80 → 84；**权限不足也必须回包（空快照）**；<br>④**两道闸**：客户端只发 diff，服务端按 schema 白名单二次过滤 + 各模块自己的 `fromJson` 往返校验（`roundTripProblem`），过不了拒写盘并回错误；<br>⑤**字段标签两级回退**：完整键 → `cfg.field.<字段名>`（216 条）→ 原始键名，没见过的字段不会崩页；<br>⑥**顺带两个真 bug**：`trade` 页 module 写成 `TRADE`（真实文件在根下 `trade.json`，`TradeConfig.java:134`）改 `ROOT`；`worldrules` 页按 `WorldSystem` 分组时 `BOTH.includes(owner)` 恒 true（`WorldSystem.java:59-65`）→ **一个开关都不显示**，改平铺 17 位 + `by_dimension` 覆盖表。 |
| 0.6.0Beta（B6：世界规则第 17 位 + 十一处接线 + 工具棒分组 + Web 门禁页） | **用户 m11649「开B6」**（决策 D-45）：<br>①**第 17 位 `MANUFACTURE`**：`WorldFeature` 末尾追加（前 16 位是 `S2CWorldRulesPacket` 的位图契约），`1L << 16 = 65536` 不溢出；老 `world_rules.json` 缺键回落 `true`，无需迁移；<br>②**`DnGate` 四层判定**：`Feature` 每项双参 `(matchIndex, worldFeature)` 共 7 项，`check` = 功能总开关 → 世界规则（`msg.dn.world.feature.disabled`）→ 玩家权限 → 战局内禁用；`MANUFACTURE.matchIndex()` 借 `WORKBENCH`（同一界面）但 `worldFeature()` 独立；三个 `worldAllows` 重载（含 `Level` 版）对 null 放行；<br>③**五个从未接线的位落地**：`LORE`（`LoreRuleService.buildFor` 逐玩家按维度下发空规则表）/ `GRID`（`GridRegistry.isGridContainer` 维度级早退，背包也回原版）/ `RAID`（`C2SMatchJoinPacket` + 新 `REASON_WORLD`）/ `BOMB`（三个 C2S 包静默返回）/ `EXTRACT`（`ExtractService.interact` + `ExtractLeverService.handle`，拉闸也拦）；<br>④**工具棒分四组**：新建 `tool/ToolGroup`，`Mode` 九项改双参 `(id, group)`，**id 与枚举顺序一个没动**；创造页按组排序 + tooltip 首行分组；<br>⑤**Web「门禁」页**：`doors.json` 在世界存档，走 `worldDoorDir()` 特殊分支 + `configValidateDoor` 校验 + `isKnownConfigModule` 区分「未知模块 / 服务器未运行」；<br>⑥**顺带两处 UI 优化**：删「压暗的格子」提示行（`gui.dn.loot.hint` 键一并删）、页签配色反转（`DnModularTheme.tabBackground` + `PageButton.background(active, ...)`，**不动主题**以免翻掉 `ToggleButton` 语义）。 |
| 0.6.0Beta（B5：撤离点自带拉闸坐标 + 刷兵独立入口） | **用户 m10729「开B5B6」**（决策 D-44）：<br>①撤离点 `requirement.levers.points` 自带坐标列表（name/x/y/z/radius/enabled），优先于旧 `point_group`，未配回落刷兵点位组（老配置兼容）；`ExtractLeverService` 改 `ownTargets`/`groupTargets`/`matchTarget`，删「point_group 必填」早退；<br>②`/dn raid extract lever <id>` 子树（OP4）：list/add/remove/radius/enable/disable/clear（add 不传坐标取视线，同名覆盖沿用旧半径/启停）；<br>③恢复 `/dn spawner` 独立运行入口：help/list/info/run/dry-run/log（仅运行入口，配置编辑仍走 Web + 标记棒）；<br>④Web 撤离点表单加 `levers.points` 列表；需求摘要新增 `msg.dn.extract.need.levers.points` 键。<br>**验证**：`FILES=471 EXIT=0`；**432 全绿**（`run/logs/latest.log:218`，2026-11-13 15:51:17，428 → 432 = `ExtractLeverTests` 4 例）；`1088/1088` PASS；jar 3,892,365 B（1499 条目）。 |
| 0.6.0Beta（DFS：改枪台兑换规则可配置） | **用户 m09508「DFS 的改枪台她现在是降低1点可以提升2点，并且最多降低75%的，我需要把这些变成可以配置的，并且是热重载」+ m09514「不只是可配置兑换比，还有兑换上下限…可以设置为-1，即无限」——只动 DeltaNexus，用 Mixin 注入 DFS 的硬编码方法**（决策 D-41）：<br>①**注入点**：`WorkbenchData.balance(int[])`（兑换比，原版 `value<0 ? -2L*value : -value`）、`WorkbenchStat.sacrificeLimit(double)`（最多降低 75%）、`WorkbenchStat.improvementLimit(double)`（各属性专用公式 + 1024 兜底）；**上游 `workbench/` 包里 `heat\|过热` 零命中**，所谓「热属性」就是这三个兑换规则；<br>②**Mixin 写法**：`@Pseudo @Mixin(targets = "com.rzy...", remap = false)` + `@Inject(at = @At("HEAD"), cancellable = true, require = 0)`——字符串 `targets` 不加载类、`@Pseudo` 让目标缺失时静默跳过，DFS 未装只打一条 `Error loading class` 的 WARN；**类字面量形式会 `NoClassDefFoundError`**；<br>③**反射读字段**：字符串 `targets` 下无法 `@Shadow`，`relative`/`inverse`/`step` 由 `DfsWorkbenchCompat.resolve()` 用 `Class.forName` + `getField` 读；<br>④**五个物理硬上限不受配置影响**（`PIERCING` / `MULTISHOT` / `KNOCKBACK` / `GUN_ARMOR` / `GUN_RPM`），配置只调比例不调物理上限；<br>⑤**取值约定**：`exchange_gain` 默认 2（范围 0~1024，正步进始终 1 点/步）；`sacrifice_percent` / `improve_percent` 为百分比，**`-1` = 不限制、`-2` = 沿用原版公式**；<br>⑥**四层入口**：JSON `config/deltanexus/dfs/dfs_workbench.json` + `/dn dfs workbench`（OP2）+ `/dn config dfs` 游戏内页 + Web「DFS 改枪台」页；`/dn reload` 热重载；<br>⑦**真 bug**：`balance()` 原本没看 `enabled`，总开关关掉后兑换比仍用自定义值（`disabledFallsBackToVanilla` 用例抓出来的）。<br>**验证**：`FILES=464 EXIT=0`；**417 全绿**（`run/logs/latest.log:220`，2026-11-09 02:26:09，405 → 417 = 新增 `DfsWorkbenchTests` 12 例）；`1036/1036` PASS；jar 3,830,686 B（1484 条目）；注册项 75 → 78，协议仍 `dn6`。 |

  ⚠️ **版本号记录事故警示**：交易行相关开发曾被错误地标成 `3.0` / `3.1Alpha`——本表里写过 `3.0.0Alpha`、
  `3.1.0Alpha` 两条“版本历史”行，README 的交易行/货币/配置章节与源码注释也带着 `（3.0）`、`（3.1）` 标注；
  而项目当时真实存在的版本号只有 `gradle.properties` 的 `mod_version`（`0.1.0Beta` → `0.2.0Beta`）。
  错误的两行**已删除**，内容全部并入 **0.2.0Beta** 一行；README 与源码/Web 页注释中的 `（3.0）`/`（3.1）` 一并改为 `（0.2.0Beta）`。
  **纪律（后续务必遵守）**：
  1. 文档 / 注释 / 提交信息 / 更新日志中的版本号，**只能取自 `gradle.properties` 的 `mod_version`**，禁止按“功能模块数量”等自行编号；
  2. 开发中的功能一律记在**当前版本**行下，**不得预写未来版本行**（哪怕功能已开发完、只是没发版）；
  3. 仅 `1.0.0Alpha~2.0.6Alpha` 这些既有历史 Alpha 版本是事实记录，可继续引用；
  4. `dn1` / `dn2` 是**网络协议版本**，与模组版本号无关（协议升到 `dn2` 发生在 0.2.0Beta）；
  5. 发版前自查残留：`git grep -n "3\.0\|3\.1"`（`3.0f` 等浮点字面量属正常代码，忽略）。

---

## 二、技术栈与环境

| 项 | 值 |
| :--- | :--- |
| Minecraft | 1.20.1（official mappings） |
| Forge | 47.4.10（gradle.properties `forge_version`，兼容 47.4.x） |
| Java | 17（toolchain） |
| Gradle | 8.8（wrapper），ForgeGradle 6.x |
| 兼容目标 | Mohist 混合服务端（Vault/PlayerPoints 经 Bukkit API 反射访问） |
| UI 前置库 | **ModularUI 3.3.1**（**必需前置**，W18 起 `mods.toml` `mandatory=true` + `side="CLIENT"` + `[3.3,)`；LGPL-3.0；只用于游戏内配置页。客户端缺库/版本过低启动失败属预期，专用服务端与 GameTestServer 不需要装库） |

构建：`gradlew.bat build` → 产物 `build/libs/deltanexus-0.6.0Beta.jar`

---

## 三、源码目录结构

```
src/main/java/com/deltanexus/system/
├── DeltaNexus.java          # 主类：配置注册、网格/附魔注册、commonSetup 默认配置生成
├── api/IPlayerData.java           # 玩家数据能力接口（仓库/安全箱/任务）
├── capability/
│   ├── CapabilityAttacher.java    # 能力绑定、死亡备份/重生恢复/登录补齐、登录推送网格配置
│   └── PlayerDataImpl.java        # 玩家数据实现（序列化/反序列化、行列解锁）
├── client/
│   ├── ClientEvents.java          # 按键处理
│   ├── ClientSetup.java           # 按键注册
│   ├── KeyBindings.java           # 按键定义（含 ROTATE_ITEM）
│   ├── GridLayoutClient.java      # 客户端网格布局（服务端下发锚点/尺寸/旋转）
│   ├── GearClientState.java       # 客户端装备容器状态
│   ├── GearWindowState.java       # 装备浮动窗口状态（位置/打开项）
│   ├── TradeClientState.java      # 交易行客户端状态
│   ├── TradeSellIndex.java        # 出售识别索引（按商品 id 分桶）
│   ├── TradePriceIndex.java       # ★ 0.5.1Beta：展示价格索引（虚 lore 价格行；tradesell 同构，按目录修订号缓存）
│   ├── LoreClientState.java       # ★ 0.5.1Beta：虚 lore 规则快照（SyncLoreRulesPacket：价格开关 + 全局 lore 规则）
│   ├── LoreTooltipHandler.java    # ★ 0.5.1Beta：客户端 tooltip 实时渲染虚 lore（ItemTooltipEvent）
│   ├── lock/                      # ★ 0.6.0Beta：保险箱密码锁（纯逻辑内核，零渲染依赖，可在 GameTest 里脱离界面重放）
│   │   ├── LockPuzzle.java        # 盘面定义（columns/rows/targetRow/HintMode/每列候选与正确下标；磁盘配置容错优先）
│   │   ├── LockPuzzleFactory.java # 明文密码 → 盘面（干扰项洗牌 + 正确文字随机落位；Settings 夹取全部数值）
│   │   ├── LockBoard.java         # 玩法状态机（环形文字带 / 按 partialTick 外推的渲染插值 / PERFECT·GOOD·WRONG / RUNNING·OPENED·FAILED / 失误上限 / replay(seed)）
│   │   ├── LockPuzzleSource.java  # ★ 接缝接口：将来由 S2C 同步包填充（返回 Component label，界面/命令共用）
│   │   ├── StaticLockPuzzleSource.java   # 固定盘面来源（命令临时覆盖用）
│   │   ├── LocalLockPuzzleSource.java    # 读 config/deltanexus/lock_demo.json（首启生成默认文件；读取失败回退默认而不崩界面）
│   │   └── ClientLockCommand.java # 客户端命令 /dn lock（W7 起并入 /dn；W7 收尾起不再注册）
│   ├── decrypt/                   # ★ 0.6.0Beta：电脑解密（纯逻辑内核，零渲染依赖，XIAOB-export 落地）
│   │   ├── DecryptPuzzle.java     # 密码 + 0-9 摩斯码表 + 自动破解毫秒 + 失误上限（构造时剥非数字 / 空回退 "0" / 超长截断）
│   │   ├── DecryptBoard.java      # 玩法状态机（按对前进 / 按错清零 / CORRECT·COMPLETE·WRONG / RUNNING·CRACKED·AUTO_CRACKED·FAILED / 自动破解进度）
│   │   ├── DecryptPuzzleSource.java      # ★ 接缝接口（create(seed) + Component label()/title()），将来由 S2C 同步包填充
│   │   ├── StaticDecryptPuzzleSource.java # 固定盘面来源（命令临时覆盖用）
│   │   ├── LocalDecryptPuzzleSource.java  # 读 config/deltanexus/decrypt_demo.json（密码每次随机、不落盘；失败回退默认）
│   │   └── ClientDecryptCommand.java      # 客户端命令 /dn decrypt（W7 起并入 /dn；W7 收尾起不再注册）
│   ├── match/                     # ★ 0.6.0Beta：战局大厅客户端状态
│   │   ├── ClientMatchState.java  # S2CMatchListPacket / S2CMatchStatePacket 快照（列表 / 自己在战局中的状态）
│   │   ├── ClientMatchCommand.java# 客户端命令 /dnmatch（join / ready / leave / list / refresh）
│   │   └── ClientValueState.java  # ★ W3：S2CMatchValuePacket 准入价值快照
│   ├── extract/                 # ★ W3：撤离点客户端状态
│   │   ├── ClientExtractState.java # S2CExtractionStatesPacket / S2CMatchResultPacket 快照
│   │   └── ClientExtractCommand.java # 客户端命令 /dnextract（list / interact / clear）
│   ├── bomb/                      # ★ W4：爆破客户端状态
│   │   ├── ClientBombState.java   # S2CBombStatePacket / S2CBombShopPacket 快照
│   │   └── ClientBombCommand.java # 客户端命令 /dnbomb（info/shop/buy/plant/defuse/stopdefuse）
│   ├── loot/                      # ★ W5：配置页客户端状态（W21 起搜索动画客户端状态已删除）
│   │   └── ClientLootConfigState.java  # S2CLootTablesPacket / S2CLootTableDetailPacket 快照
│   ├── container/                 # ★ W5：解谜容器客户端
│   │   ├── ClientPuzzleState.java / ChallengeJson.java
│   │   ├── NetworkLockPuzzleSource.java / NetworkDecryptPuzzleSource.java
│   │   └── ClientPuzzleScreens.java / PuzzleContainerScreen.java
│   ├── worldrule/                 # ★ 0.6.0Beta：世界功能开关客户端快照
│   │   └── ClientWorldRuleState.java  # S2CWorldRulesPacket 位图 → 本地功能开关（未知维度回退默认）
│   ├── modularui/                 # ★ W16：游戏内配置页（W18 起 ModularUI 为必需前置，side=CLIENT）
│   │   ├── ModularUIRuntime.java  # 探测 `modularui` 是否加载 + 打开入口（**不含任何 brachy.* 引用**，未装库也能加载）
│   │   ├── ModularUIBridge.java   # 唯一引用 ModularUI 的桥接类（`ClientGUI.open(new WorldRuleConfigScreen())`）
│   │   ├── DnModularTheme.java    # ★ W17：`dn` 主题（Java 侧注册，颜色全部取自 DnUiTheme）
│   │   ├── WorldRuleConfigScreen.java # 世界规则 17 开关页（CustomModularScreen + ListWidget + ToggleButton；第 17 位 manufacture 为 B6 新增）
│   │   ├── LootConfigScreen.java     # W19：战利品表配置页（表 id 下拉 + 容器标题 + 搜空冷却 + 全服共享）
│   │   ├── DoorConfigScreen.java     # B2：门禁配置页（门列表 + 卡列表两个页签；`KindDropdown` 必须钉死两个类型参数）
│   │   ├── DfsWorkbenchConfigScreen.java  # DFS：改枪台兑换规则页（总开关立即提交 + 三数值草稿 + 恢复原版）
│   │   └── GenericConfigScreen.java    # ★ B7：通用配置页渲染器（18 页共用；BOOL/INT/DOUBLE/STRING/ENUM/OBJECT/LIST/MAP 八种控件映射）
│   ├── config/                    # ★ W16：游戏内配置入口（客户端指令）
│   │   ├── ClientConfigCommand.java   # /dn config [world|loot|door|dfs|edit <页> [文件]]（全部走「先请求后开界面」+ 2 秒超时兜底）
│   │   └── ClientCfgState.java    # ★ B7：通用配置页快照（`received` + `version` + `matches(page,file)` 防快速切页旧回执盖新页）
│   ├── door/                      # ★ B2：门禁配置页客户端快照（`received` 显式布尔 + `version` 计数，避免「空表 = 没收到」误判）
│   │   └── ClientDoorConfigState.java
│   ├── dfs/                       # ★ DFS：改枪台规则客户端快照
│   │   └── ClientDfsWorkbenchState.java
│   └── gui/
│       ├── DnUiLayout.java         # 布局常量（面板/网格/坐标口径）
│       ├── DnUiTheme.java          # 战术面板主题：绘制基元 + 通用助手（inRect/truncate*/currencyLabel/滚动条/人物预览）
│       ├── DnPanelTheme.java       # ★ 0.5.1Beta：交易行/特勤处渐变卡片主题（配色 + 面板/标题/按钮绘制）
│       ├── GearGridRender.java     # ★ 0.5.1Beta：网格条目渲染（底框/物品/悬停/提示，坐标由 SlotXY 回调提供）
│       ├── GearOverlayClick.java   # ★ 0.5.1Beta：胸挂/背包网格左/右键点击公共入口
│       ├── DnInventoryScreen.java  # 玩家背包/容器主界面（三列布局 + 网格视口 + 安全箱覆盖层）
│       ├── WarehouseScreen.java    # 仓库界面（滚轮滚动视口 + 出售/回收，含装备网格）
│       ├── BackpackScreen.java     # 原版背包替换界面
│       ├── DnContainerScreen.java  # 原版容器替换界面
│       ├── SafeBoxOverlay.java     # 背包界面安全箱覆盖层（网格渲染/点击）
│       ├── SpecialOpsScreen.java   # 特勤处（升级独立界面，V 键；含「补全缺失材料」）
│       ├── ManufactureScreen.java  # 制造界面
│       ├── WorkbenchScreen.java    # 工作台总览（G 键）
│       ├── TradeScreen.java        # 交易行界面（一级列表/二级详情 + 买入）
│       ├── GearScreen.java         # 已装备容器界面
│       ├── GearWindowOverlay.java  # 装备浮动窗口（Windows 风格：拖动/关闭）
│       ├── DnOverlayTooltips.java  # 悬停提示统一出口（标记接口）
│       ├── DnTooltipPass.java      # 提示重绘层（Render.Post 最低优先级 + z 抬升）
│       ├── DnScreenFeedback.java   # ★ 0.5.1Beta：动作栏反馈标记接口（空接口，仅作标记）
│       ├── DnFeedbackPass.java     # ★ 0.5.1Beta：把原版动作栏文本重绘到面板之上
│       ├── ClientGuiWatchdog.java  # 界面异常看门狗
│       ├── KeyPackScreen.java      # ★ B2：钥匙包界面（`AbstractContainerScreen<KeyPackMenu>`，复用 `generic_54.png`）
│       ├── SafeLockScreen.java     # ★ 0.6.0Beta：保险箱密码锁界面（FlowGUI JYH-export 落地；自绘滚动文字带 + 锁定线 + 50x50 按钮 + 进度条）
│       ├── ComputerDecryptScreen.java # ★ 0.6.0Beta：电脑解密终端界面（FlowGUI XIAOB-export 落地；摩斯码显示 + 对照表 + 数字键盘 + 自动破解条）
│       ├── MatchLobbyScreen.java   # ★ 0.6.0Beta：战局大厅（列表/选中/加入/准备/离开/刷新 + 准入价值行）
│       ├── MatchHudOverlay.java    # ★ W2：局内 HUD（剩余时间/阶段/队伍/准入价值）
│       ├── ExtractHudOverlay.java  # ★ W3：撤离点 HUD（最多 3 行需求/倒计时 + 结果行 8 秒）
│       └── PlayerLayout.java       # 玩家栏位布局
├── common/                        # Task/TaskStatus/WorkbenchRegistry/FormatUtil/NbtMatcher/NbtSpec/JsonReads
├── config/
│   ├── ModConfig.java             # 服务端配置（ModConfig.toml，warehouse_rows/base_slots 等 + 迁移）
│   ├── Recipe/RecipeCache         # 配方模型与缓存（JSON 热加载）
│   ├── UpgradeConfig.java         # 仓库/安全箱升级树（行列制）
│   ├── SafeBoxRestrictions.java   # 安全箱 NBT 限制
│   ├── GlobalLoreConfig.java      # ★ 0.5.1Beta：全局物品 lore 规则（global_lore.json，热加载）
│   ├── ConfigPaths.java           # ★ 0.6.0Beta（W1-A）：配置路径唯一来源（按模块分目录 + 旧扁平文件迁移 .legacy.bak；可注入 base 供测试）
│   ├── JsonConfigWriter.java      # JSON 配置读写（防抖落盘 / loadOrDefault）
│   └── schema/                    # ★ B7：通用配置编辑器 schema 层（零 Minecraft 依赖，可在专用服务端 GameTest 直跑）
│       ├── CfgFieldType.java / CfgField.java / CfgJsonPath.java / CfgSchema.java
│       ├── CfgSchemaJson.java     # schema ↔ JSON（短键名 k/p/t/l/h/o/c/min/max/ml 省带宽）
│       ├── CfgSchemas.java        # 18 页字段定义（覆盖率 463/463 = 100%）
│       ├── CfgSchemaDiff.java     # 草稿 diff + 覆盖率（两侧归一到键路径，glob 按段递归匹配）
│       └── CfgSchemaProvider.java # 服务端快照 / 应用编辑 / 数组与字典增删 / 往返校验 / 热重载桥
├── trade/                         # ★ 交易行（0.2.0Beta）
│   ├── ItemSpec.java              # 商品规格：id + NBT 模板 + 匹配模式（id/full/partial 键+运算符）
│   ├── PricePolicy.java           # 价格策略（fixed/formula/code 三模式）
│   ├── PriceEngine.java           # Rhino 受限 JS 引擎（禁 Java、超时、ctx 注入）
│   ├── TradeConfig.java           # trade.json（分类/商品/全局设置，热加载）
│   ├── TradeGood.java/TradeCategory.java/TradeStockStore.java
│   └── MarketFeed/FeedSnapshot/TradeFeedRegistry/RegisterMarketFeedsEvent  # 外部价格源 SPI
├── grid/                          # ★ 格式背包 + 装备模块（0.5.0Beta 内核重写）
│   ├── GridStore.java             # 现役内核：只存锚点 + 唯一写入口 place/take/move/rotate/compact（条目 GridEntry）
│   ├── GridNbt.java               # 现役存档格式（format_version:1，含旧平铺迁移 + .bak）
│   ├── GridHandlerBridge.java     # 现役接线层：GridStore ↔ 旧 ItemStackHandler 形态（仓库/安全箱）
│   ├── StoreContainer.java        # 把「只存锚点」模型暴露成原版 Container
│   ├── GridMarker.java            # 统一 NBT 标记 { DeltaNexus: { rot, gear } }（历史键只读兼容、不再新写）
│   ├── GridSize.java              # 占用尺寸值对象（宽高互换 = 旋转）
│   ├── GearConfig/GearData/GearKind/GearPolicy   # 装备登记表 / 内容 NBT / 种类(rig·backpack) / 原版背包保留格
│   ├── InventoryGridHandler.java  # 门面：0.2.x 全部静态入口 + 事件订阅（实现已下沉 core/adapter）
│   ├── core/                      # 纯函数内核（保留给回归测试与尚未迁移的链路）
│   │   ├── GridDim/UsableMask/StackSnapshot/GridContext   # 尺寸/可用格/快照/上下文
│   │   ├── GridGeometry.java      # ★ 0.5.1Beta：唯一几何推导 col/row/offset/fits/footprint（GridStore/GridContext/v2 视图共用）
│   │   ├── GridSolver.java        # 求解器：大件优先 → 冲突+合并 → 重排/旋转 → 兜底
│   │   ├── SolvePlan.java         # 求解计划（归属表/落位物品/合并变更/处置建议）
│   │   ├── GridMutation.java      # 事务写入（0.5.0Beta：占位物只清不写）
│   │   ├── GridIntegrity/GridLayout # 一致性校验 / 全模组唯一几何推导
│   │   ├── GridLockManager.java   # canonical 顺序锁（禁止裸 synchronized）
│   │   ├── GridTags.java          # NBT 约定（is_slave/master_slot/rotated + 剥离）
│   │   └── GridService.java       # 脏标记/节流/生命周期（唯一“不纯”编排层）
│   ├── adapter/                   # 适配层
│   │   ├── MenuGridAdapter.java   # 菜单槽位 ↔ 网格视图；容器索引 ↔ 菜单索引；主格解析
│   │   ├── HandlerGridAdapter.java# 裸 ItemStackHandler（仓库/安全箱）适配
│   │   ├── InputGate.java         # 出售模式/白名单/功能开关统一门闸（不引用屏幕类）
│   │   └── GridRenderAdapter.java # 客户端渲染（跳过隐藏槽、按容器维度去重）
│   ├── v2/PlayerInventoryView.java # 旧三层模型仅剩这一个视图（0.5.1Beta 已删 GridInventory/GridOp/GridEntry）
│   ├── GridRegistry.java          # 容器显式注册（内置：背包/仓库/安全箱/原版 ≥9 格容器）
│   ├── GridSizes.java             # 尺寸规则（配置尺寸 + 旋转 + 快捷栏分级）
│   ├── SlotZones.java             # ★ 0.5.1Beta：槽位分区判定（快捷栏 / 玩家背包口袋），GridSizes 与 InventoryGridHandler 共用
│   ├── ItemSizeConfig.java        # 物品尺寸配置（deltanexus-sizes.json + 运行时覆盖）
│   ├── GridConfig.java            # 快捷栏规则 + 容器注册 + legacy_any_container（common.toml）
│   ├── GridClassConfig.java       # 物品「类」背景色（grid_classes.json）
│   ├── GridClientRendering.java   # 客户端事件薄壳（渲染/门闸委托 adapter）
│   ├── GridItems.java             # blocked_slot 物品（仅历史数据只读）
│   ├── GridModEvents.java         # 事件订阅
│   └── network/RotationPacket.java
├── init/ModMenus.java             # 仓库/安全箱/装备菜单注册
├── value/                         # ★ W2：物品价值
│   ├── ItemValueConfig.java       # item_values.json（by_id/by_tag/by_size/default 优先级）
│   └── ItemValueService.java      # valueOf / carriedValue / meetsAccess（准入价值判定）
├── extract/                      # ★ W3：撤离点（配置 + 状态机 + 结算）
│   ├── ExtractShape.java         # 区域形状 box / cylinder（id 大小写不敏感）
│   ├── ExtractRequirement.java   # 四类需求 NONE/LEVER/ITEM/CURRENCY（JSON 读写）
│   ├── ExtractTime.java          # warmup_seconds / open_seconds / stay_seconds
│   ├── ExtractPoint.java         # 单个撤离点（dimension + box/cylinder + enabled + requirement + time + settlement）
│   ├── ExtractConfig.java        # config/deltanexus/extract/points.json（热重载，缺失写空白默认）
│   ├── ExtractRequirementChecker.java # 需求判定（拉杆/物品/货币；round_end 仅允许 LEVER）
│   ├── ExtractTimer.java         # 纯状态机 WAITING_WARMUP→WAITING_REQUIREMENT→COUNTING→DONE
│   ├── ExtractService.java       # 区域/需求判定 + 计时推进 + 自动结算 + S2C 推送
│   └── ExtractSettlement.java    # 结算：扣成本→战利品增量→入库/计价→离局→钩子→结果包
├── loot/                          # ★ W5：战利品表与逐格搜索
│   ├── LootEntry.java / LootTable.java   # W19：LootTrigger 枚举已删除（旧四触发彻底下线）
│   ├── LootConfig.java            # config/deltanexus/loot/tables.json（热重载，缺失写默认）
│   ├── LootRoll.java              # 权重/概率逐条独立（mode each）
│   ├── LootService.java           # W21：唯一入口 prepareForContainer（整表掷一次 + 切成 ≤54 堆铺槽里）+ 发奖 + 日志
│   └── LootSearchService.java / LootSearchSession.java  # W21：服务端权威「到点自动换真物品」（时间轴 + 暂停续上 + 冷却）
├── container/                     # ★ W5：容器（W13 起电脑/保险箱方块已移除）
│   ├── ContainerRegistry.java     # 仅注册战利品容器 loot_container（方块/物品/方块实体/菜单）
│   ├── PuzzleContainerConfig.java # puzzle_containers.json（加载时过滤旧 computer/safe 条目，默认空模板）
│   ├── PuzzleVerifier.java / PuzzleSessionService.java   # 解谜内核保留
│   └── （W19 已删除 PuzzleContainerBlockEntity / PuzzleContainerMenu / client/container/PuzzleContainerScreen 三个死类）
├── door/                          # ★ B2：门禁（受管门坐标表 + 卡定义 + 钥匙包容器）
│   ├── DoorEntry.java / DoorCardDef.java   # 门记录（坐标 + 认哪些卡 + 是否一次性）/ 卡定义（PERMANENT|ONCE|DURABLE）
│   ├── DoorWorldStore.java / DoorManager.java  # doors.json 读写（按世界文件夹缓存）
│   ├── DoorCards.java / KeyPackItem.java / KeyPackMenu.java  # 卡 NBT（deltanexus.keycard.*）/ 钥匙包（deltanexus.keypack.items，9 格）
│   ├── DoorKeyPackService.java / DoorStateService.java  # 6 级查找 + CardRef 写回 / 战局级共享门状态
│   ├── DoorEvents.java            # 右键拦截（**不受管的门绝不 cancel**）+ 死亡不掉钥匙包
│   └── DoorCommand.java / DoorItems.java / DoorMenus.java  # /dn door 子树 / key_pack 物品与菜单注册
├── ballistic/                     # ★ W6：弹甲系统（W13 起为兼容层）
│   ├── BallisticConfig.java       # W19 起只是空壳：方法签名保留但不再读写任何文件、也不再清理旧文件
│   ├── AmmoTier.java / ArmorTier.java / BallisticService.java   # 护甲等级与部位系数（伤害倍率在 bullet/BulletMath）
│   └── BallisticTooltipHandler.java  # tooltip 分级行（护甲等级读 NBT dn.ArmorTier）
├── compat/                        # ★ W6：第三方软兼容
│   ├── DfsCompat.java             # dealt_force_skills 全反射（体力/角色/回合重置），未装降级
│   ├── dfs/                       # ★ DFS 改枪台兑换规则（2026-11-09）：DfsWorkbenchConfig（配置 + 三个纯算术方法）/
│   │                              #   DfsWorkbenchCompat（Mixin 桥，反射读 relative/inverse/step）/ DfsWorkbenchCommand（/dn dfs workbench）
│   ├── tacz/                      # TACZ 反射桥（枪械/弹匣/换弹/逐发弹种结算）
│   └── infiniverse/InfiniverseBridge.java  # ★ W13：InfiniVerse 动态维度全反射软依赖（未装回退固定维度）
├── match/                         # ★ 0.6.0Beta：战局系统（摸金/爆破）基座
│   ├── core/                      # 战局内核（零客户端依赖；W2 已在其上实现摸金玩法，爆破留 W4）
│   │   ├── MatchType.java         # 玩法类型 raid=摸金 / bomb=爆破（id 稳定，配置与协议共用）
│   │   ├── MatchPhase.java        # 生命周期 IDLE/QUEUED/PREPARING/RUNNING/SETTLING/ENDED（isActive 覆盖 QUEUED~SETTLING）
│   │   ├── MatchTeam.java         # 队伍（成员容器 + 人数上下限）
│   │   ├── MatchDefinition.java   # 战局静态定义（W2 起由 RaidDefinition 映射；不再读写 matches.json）
│   │   ├── MatchInstance.java     # 单个战局实例（阶段推进 / 加入退出 / 准备 / 结算；玩法子类：RaidMatchInstance）
│   │   ├── MatchManager.java      # 注册表 + tickAll(nowMs)（服务端 ServerTickEvent 驱动）
│   │   ├── MatchQueue.java        # 匹配队列（最短等待 / 人数上限）
│   │   ├── MatchSummary.java      # 下发给客户端的大厅列表条目（S2CMatchListPacket）
│   │   ├── MatchPlayerView.java   # 单个玩家的战局视图（状态/队伍/死亡数）
│   │   ├── MatchWorldProvider.java / FixedMatchWorldProvider.java  # 战局世界与出生点来源
│   │   ├── MatchRegistry.java     # ★ W2：战局定义装载（config/deltanexus/match/raids/*.json）与实例启停/热重载
│   │   ├── MatchGlobalConfig.java # ★ W2：全局规则 config/deltanexus/match/global.json（raid/bomb/death_box）
│   │   └── MatchEvents.java       # ★ W2：世界侧接线（入局传送/死亡盒/重生/登出/阶段钩子/终局回收）
│   ├── raid/                      # ★ W2：摸金战局
│   │   ├── RaidDefinition.java    # raids/<id>.json 强类型模型（出生点/撤离点/准入价值/队伍/多开/背包规则/钩子）
│   │   ├── RaidMatchInstance.java # 摸金实例：分队/权重出生点/无敌期/中途加入/死亡重入/阶段与钩子
│   │   ├── SpawnAllocator.java    # 出生点分配（三策略：顺序 / 加权随机 / 同队共用；同种子确定性）
│   │   ├── SpawnStrategy.java     # 出生点策略枚举（sequential / random / team，缺省 random）
│   │   ├── TeamAllocator.java     # 最少人优先分队 / team-<n> 编号
│   │   ├── MatchHookRunner.java   # 钩子命令占位符渲染（%player% 等 8 个）
│   │   ├── DeathBoxProbe.java     # 死亡盒放置探针接口（真实世界实现 + 测试假探针）
│   │   ├── DeathBoxPlacement.java # 九步放置算法（直接/下扫/螺旋/fallback）
│   │   ├── DeathBoxService.java   # 死亡盒生成/记录/到期与日志（绝不丢物品）
│   │   ├── RaidSpawnerSession.java # ★ W13：战局刷兵纯调度（开始秒数/间隔/轮次/存活上限，无世界依赖）
│   │   └── RaidSpawnerDriver.java  # ★ W13：ServerTickEvent 驱动；读 RaidDefinition.SpawnerSettings 调 SpawnerService.execute
│   ├── bomb/                      # ★ W4：爆破战局
│   │   ├── BombDefinition.java    # bomb/<id>.json 强类型模型（攻守出生点/购买区/回合与经济/商店/下包点位组/钩子）
│   │   ├── BombCatalog.java       # 定义装载（config/deltanexus/match/bomb/*.json）与实例启停/热重载
│   │   ├── BombPlantPoints.java   # 下包点位组解析（复用刷兵 pointgroups）
│   │   ├── BombMatchInstance.java # 回合状态机 + 队伍 + 经济 + 事件/钩子队列
│   │   ├── BombRoundPhase.java / BombRoundState.java / BombTeam.java / BombEvent.java
│   │   ├── BombEconomy.java       # 对局内独立金钱（不碰 CurrencyManager）
│   │   ├── BombItems.java         # deltanexus:c4 / deltanexus:pliers（无方块实体）
│   │   ├── BombService.java       # 世界侧：爆炸/广播/下包拆包/同步/钩子执行
│   │   └── BombShopService.java / BombPurchaseGuard.java / BombPayloadParser.java
│   ├── world/                      # ★ W13：维度提供者
│   │   └── DynamicMatchWorldProvider.java  # InfiniVerse 动态维度（id "dynamic"，前缀 deltanexus:match_）
│   └── worldrule/                 # 世界功能开关（W1-B；W13 起按系统分组）
│       ├── WorldFeature.java      # 17 项功能权威清单（W7 收尾 +BALLISTIC/BULLET/LOOT_SEARCH/CONTAINER；B6 +MANUFACTURE；枚举序 = 网络位图位序）
│       ├── DnWorldRules.java      # 原生 GameRule dnWorldRules（总开关；关闭时一律按默认放行）
│       ├── WorldRuleConfig.java   # world_rules.json（default + by_dimension 两层，损坏回退默认）
│       ├── WorldRuleService.java  # 解析缓存 + 热更新 + S2C 下发
│       └── WorldRuleCommand.java  # /dn world list|set|reset + /dn raid world、/dn bomb world 分组入口

├── menu/                          # GridAwareMenu（菜单层点击重定向）+ WarehouseMenu/SafeBoxSlot + GearMenu/GearSlot/ArmorValidSlot
├── mixin/                         # ★ 0.5.0Beta：InventoryMixin/MenuMixin/SlotMixin；0.5.1Beta：GuiAccessor（读原版动作栏文本）+ deltanexus.mixins.json
│   └── dfs/                       # ★ DFS 改枪台：DfsWorkbenchDataMixin / DfsWorkbenchStatMixin（`@Pseudo` + 字符串 targets + require 0）
├── network/
│   ├── PacketHandler.java         # 通道（协议 dn6，W16 起），全部包注册
│   ├── packet/DnPacket.java       # ★ 0.5.1Beta：包 handle() 样板（runOnServer/runOnClient）
│   └── packet/                    # C2S/S2C 包（仓库滚动/特勤处/旋转/捡起/网格配置/装备/补全缺失材料等）
├── server/
│   ├── CommandDN.java            # /dn 指令树（全部管理指令 + 启动迁移钩子）
│   ├── ManufacturingService.java  # 制造/仓库/安全箱/特勤处核心服务（材料识别背包+仓库 + 补全缺失材料）
│   ├── CurrencyManager.java       # 货币（计分板/Vault/PlayerPoints）
│   ├── PermissionManager.java     # 权限（warehouse/workbench/special/safe_box/trade/gear，JSON 热加载）
│   ├── DnGate.java                # ★ 0.5.1Beta：功能权限门 + 玩家数据前导（Feature 枚举；check 带提示 / checkSwitch 仅全局开关 / allows·allowsSilent 静默）
│   ├── ServerFeedback.java        # ★ 0.5.1Beta：动作栏 / 聊天反馈统一出口
│   ├── HeldItem.java              # ★ 0.5.1Beta：手持物 → 注册 ID + NBT 快照
│   ├── DnGameRules.java           # ★ 0.5.1Beta：原生 gamerule 注册（dnPriceLore 价格 lore 开关）
│   ├── LoreRuleService.java       # ★ 0.5.1Beta：lore 规则下发（SyncLoreRulesPacket：价格开关 + 全局 lore 规则，登录/reload/规则变更时）
│   ├── GearService.java           # 装备服务（0.5.0Beta：穿戴/打开/物品去向统一裁决 + 同步）
│   ├── GearGridService.java       # 装备网格服务（容器/装备间的搬移与同步）
│   ├── GearWindowService.java     # 装备浮动窗口服务（打开/点击/内容同步）
│   ├── GearCommand.java           # /dn gear 指令树（0.5.0Beta）
│   ├── TradeService.java          # 交易行服务（求价/买入流水线/目录/Feed 定时刷新）
│   ├── MatchCommand.java          # ★ W2：/dn match 管理树（OP4，留痕 logs/deltanexus/match/admin-<日期>.log）
│   ├── ExtractCommand.java        # ★ W3：/dn extract 撤离点管理树（OP4）
│   ├── BombCommand.java           # ★ W4：/dn bomb 爆破管理树（OP4）
│   ├── LootCommand.java           # ★ W5：/dn loot 战利品表管理
│   ├── BulletCommand.java         # 弹甲/分级子弹唯一命令 /dn bullet（W7；W13 起旧 /dn ballistic 与 BallisticCommand 已删除）
│   ├── MigrateCommand.java        # ★ W6：/dn migrate config（旧配置迁移）
│   └── TradeAdminHandler.java     # /dn trade 管理指令（0.2.0Beta）
├── web/                           # Web 网页编辑器（HTTP 服务 + JSON API）
└── spawner/                       # ★ 刷兵数据层（0.4.0Beta；W13 起由 raid 的 RaidSpawnerDriver 调度；B5 恢复独立运行入口 /dn spawner）
│   ├── Spawner.java               # 刷兵器数据模型（实体池/点位/条件/安全/行为）
│   ├── GlobalConfig.java          # 刷兵全局保护配置（config/deltanexus/global.json；enabled 仅作限流总开关）
│   ├── LogConfig.java             # 刷兵日志配置（config/deltanexus/logging.json）
│   ├── SpawnerWorldStore.java     # 世界级 spawners.json + pointgroups.json 读写（炸弹安放点/标记棒复用）
│   ├── SpawnerManager.java        # 按世界文件夹路径缓存 + 重载
│   ├── SpawnerService.java        # execute(level,name,points,cap,dryRun) 供战局刷兵调用 + 限制/条件/安全/行为/日志
│   └── SpawnerCommand.java       # B5：/dn spawner 独立运行入口（list/info/run/dry-run/log，仅运行入口）
```

资源：`src/main/resources/assets/deltanexus/`（语言 zh_cn/en_us、GUI 贴图、web/index.html）

---

## 四、功能总览

| 模块 | 说明 |
| :--- | :--- |
| 制造系统 | 工作台注册表 + 配方 JSON（输入/输出/NBT 匹配/耗时/等级/并行上限），时间戳离线计时，三状态按钮 |
| 仓库 | 行式滚轮滚动（总行数配置 1~64×9 格），0 级默认解锁 9 格，升级树解锁（unlock_slots） |
| 安全箱 | 独立小仓储（最大 3×3），升级树按**行×列**解锁，行列形状渲染（弃用锁 UI），NBT 限制；**不存放胸挂/背包**（三种入口都拦）；0.5.1Beta：放不进解锁区域的大件**拒绝落位且不清空光标**（`msg.dn.safe.too_big`），取出物品落点「容器（仓库/安全箱）→ 玩家背包 → 丢地」 |
| 格式背包 | 全部 ≥9 格容器按物品尺寸网格化（0.5.0Beta：足迹格为普通空格、**不再写占位物**）、R 键旋转（可绑键）、放置自动旋转、同类叠加、类背景色；**口袋（主背包前 5 格）只收 1x1 普通物品**，**快捷栏默认 `0-8:ANY` 任意大小可放** |
| 装备物品化 | 0.5.0Beta：胸挂 `rig`（默认 4x3）/ 背包 `backpack`（默认 6x4）为物品，容纳内容随物品 NBT 走；内嵌网格**右键**打开浮动窗口（Windows 风格：标题栏拖动 + 右上角关闭，可取出/放入/Shift 转移；窗口恒在最上层，含人物预览之上）；装备（递归地）内部为空时可嵌套（**装着一个空背包的背包同样算空**），最多 7 层；**套包（嵌套层）只接受胸挂/背包**，普通物品一律拒绝；上层装备被取走后其窗口级联自动关闭；原版背包部分格被装备取代 |
| 特勤处 | 仓库/安全箱升级独立界面（V 键 / /dn open special），独立权限 special；0.5.1Beta：升级材料不足时可点「补全缺失材料」从交易行买入缺口 |
| 权限 | **0.6.0Beta（W6-D）起八类型，B2 起九类型**：仓库/工作台/特勤处/安全箱/交易行/装备 + `match_play`（进战局，默认开）/ `match_admin`（战局管理，默认关）/ **`key_pack_edit`（钥匙包编辑，B2 新增第 9 位，默认关）**；全局默认 + 按玩家覆盖，OP 始终允许；`features` 硬开关可整体禁用 mod 功能（UI 恢复原版） |
| Web 编辑器 | 全功能管理页（配方/树/安全箱/玩家/权限/格式背包/交易行；0.6.0Beta W6-C 新增战局/撤离点/战利品/物品价值/弹甲/世界规则矩阵 6 页 + `/api/config/*` 通用配置 API），token 鉴权；W13 起独立刷兵页移除：刷兵器改为在战局·摸金/爆破页配置 `spawner_*`（点位组多选，`GET /api/match/point_groups` 只读提供点位），世界规则页按通用/搜打撤/爆破三栏分组 |
| 货币 | 计分板（默认，`dn_money` 启动自动创建）/Vault/PlayerPoints；item 物品货币 0.2.0Beta 起移除并自动迁移 |
| 交易行 | 系统商店：管理员上架（物品 id + NBT 模板 + 匹配模式 + **耐久度要求**）、价格三模式（fixed/formula/code，Rhino JS）、库存上下限与补货、买入落玩家仓库（格式背包空间判定）、**仓库界面卖出回收（仓库+背包/快捷栏+安全箱+已装备胸挂/背包内部，出售模式多选 + 二次确认；未选中时按钮显示「取消」；出售期间物品完全冻结）**、Feed SPI 外部价格源、**特勤处「补全缺失材料」（按下一级缺失量从在售商品择优买入）** |
| 物品 Lore（虚 lore） | **0.5.1Beta**：客户端 `ItemTooltipEvent` 实时渲染，**不改动物品 NBT**。服务端登录 / `/dn reload` / 规则变更时下发 `SyncLoreRulesPacket`（价格开关 + 全局 lore 规则）——①**价格 lore**：`dnPriceLore` 开启时按交易行现价追加 `§6<关键字>§r: §e<价格>`（关键字 `ModConfig.price_lore_keyword` 默认「价格」；世界规则 `dnPriceLore` 默认 true 可整体关闭）；②**全局 lore**：`global_lore.json` 规则命中的追加行（`§` 颜色）。覆盖所有 tooltip（背包/箱子/JEI/其他 mod 界面），因是客户端渲染故仅装本 mod 的客户端可见 |
| 世界功能开关 | 0.6.0Beta（W1-B）：`/dn world list|set|reset` 按维度启用/禁用 **17** 项功能（W7 收尾新增 BALLISTIC/BULLET/LOOT_SEARCH/CONTAINER；**B6 新增 MANUFACTURE 并把 LORE/GRID/RAID/BOMB/EXTRACT 五位接线**）；配置 `world_rules.json`（`default` + `by_dimension` 两层）；原生 gamerule `dnWorldRules` 为总开关；登录与规则变更时 S2C 位图下发 |
| 摸金战局（W2/W13） | 战局定义 JSON（权重出生点 / 准入价值 / 队伍 / 中途加入 / 死亡重入 / 钩子 / 刷兵 `spawner_*`）+ 大厅（M 键，列 all enabled）+ 加入回执 + 战局 HUD；死亡盒九步放置、**任何路径不丢物品**；管理 `/dn raid …`（OP4，留痕）；战局世界可用 InfiniVerse 动态维度（`world.*` 配置）；撤离点与结算见下一条（W3） |
| 撤离点与结算（W3） | 撤离点配置（box/cylinder 区域 + 四类需求 + warmup/open/stay 时间 + stay/round_end 结算）；局内 `ExtractHudOverlay` + `/dnextract`；连续停留达标自动结算：扣需求成本 → 战利品按价值入库/计价 → 离局 → on_extract 钩子；进局全量背包快照 + 战利品增量按 NBT 计数差（绝不丢物品）；准入价值改用独立 `ValueCalculator`（含已装备容器递归、安全箱排除）并支持交易行价格折算 |
| 爆破战局（W4） | 攻守两队回合制：准备/回合/下包/拆包/回合结束/对局结束状态机，C4 与钳子物品（逻辑实体，无方块实体）、独立回合经济与商店、下包/拆包长按进度、爆炸与广播；管理 `/dn bomb …`（OP4，留痕），客户端 `/dnbomb` + 顶部比分 HUD |
| 战利品与容器（W5/W13） | **W13 起只服务绑定容器**：绑定方块右键开 54 格容器并按表抽取；旧四触发（开容器/破方块/击杀/撤离）已改为 no-op，不介入原版方块破坏掉落，`chain/连锁绑定` 已删除（单方块单坐标、不扩散）；**W21 起搜刮是「开箱自动逐格揭开」**：整表掷一次 → **随机**全铺占位 → 服务端按每格时长自动换真物品 → 真物品留槽里自己拿；未揭开的格拿不走，关界面只是暂停（`PAUSED`）。**W22 起**：搜完的容器仍可打开（`LEFTOVERS` 快照摆回自己没拿走的东西、不重掷不长回来）、每人进度独立（键 `containerId|playerId`）、打开立刻关闭再打开不跳格（`pause` 不推进时间 + `resume` 重排轴） |
新指令 `/dn loot openmode <direct\|lock\|decrypt> [pos] [world]`；W19 新增 `/dn loot reset [pos] [world]`（清进度与冷却），**W20 起扩展为四种形态**：`reset`（视线所指）/ `reset <pos> [world]` / `reset <pos> <pos2> [world]`（双角盒，角点顺序任意）/ `reset <world>`（整维度）。**W19 起表级三字段**：`display_name`（容器标题，`LootContainerMenu.titleFor` 三级回落：表级字面量 → `container.deltanexus.loot`「战利品容器」→ 绝不显示裸 id/裸键）/ `reset_seconds`（搜空后冷却，`LootSearchService.startCooldown` + `announceCooldown`，`startSlot` 与 `openBoundContainer` 两处拦截（**W21 起改为 `beginLoot` 与 `openBoundContainer`**）/ `global`（冷却键用 `containerId` 而非 `containerId\|playerId`，与已搜格共享范围一致）；冷却状态只存内存（重启重置）。**W20 起 `LootSearchService.POSITION_IDS` 的键改为 `PositionKey(ResourceLocation dimension, BlockPos pos)`**（旧实现只按 BlockPos 做键，跨维度同坐标会共用同一 UUID，在一个维度 reset 会误清另一个维度的记录），`resetContainerAt` / `cooldownRemainingAt` 都改收 `Level` 参数。**W21 起搜刮流程重做**：`LootSearchService.beginLoot` 开箱即整表掷一次并铺占位物，`tick` 按 `LootSearchSession.nextDueSlot` 到点换真物品（真物品留在 `LootContainerMenu` 的 `SimpleContainer` 里），单格时长取 `GridClassConfig.searchSecondsOf(stack)`（`grid_classes.json` 的 `search_seconds` 键），`removed` 由 `cancel` 改为 `pause` 保进度；4 个搜索网络包与客户端状态机已删除。决策见 `docs/DECISIONS.md` D-33 / D-34 / D-35 / D-36 |
| 战利品 v2 + NBT 绑定（W7 收尾） | PhatLoots 式表结构（`rolls{min,max}` → 嵌套 `collections[]`，probability 0–100 百分比、可嵌套、深度 8 上限）；方块 NBT 绑定 `dn.loot_table`，绑定器物品 `deltanexus:loot_binder`（木棍贴图）+ `/dn loot bind|unbind|info|binder`；电脑/保险箱改为战利品方块（右键直接开 54 格容器，逐格搜索揭示）；移除 `/dn container give`、`/dn lock`、`/dn decrypt` 指令入口 |
| 弹级子弹自动生成（W7 收尾） | `BulletItemCatalog` 从 TACZ 弹药索引（`TimelessAPI.getAllCommonAmmoIndex()`）枚举**真实弹种**，为每个弹种 × 等级 1..6 生成 `tacz:ammo` + `AmmoId` + `dn.BulletTier` 物品，创造页 `deltanexus:bullet_tiers`；物品创造页 `deltanexus:items`（W11 起 = 战利品绑定器 + 四根配置辅助物品；此前含 C4/钳子/被封锁格/电脑/保险箱）；`/dn bullet generate [levels]` 生成 `ballistic/bullets.json`（回读校验）、`/dn bullet give <目标> <弹药id（tacz:308 或 308）> <等级> [数量]`；TACZ 未装时整块关闭 |
| 战利品 v3 + 世界存档绑定（W9，**已被 B1 取代**） | PhatLoots 语义表结构（`loot_list` 嵌套 collection/item/currency/command，概率 0–100，`roll_for_each` 独立判定或 `lower..upper` 次加权抽取）；表级 auto_loot/break_and_respawn/global/loot_conditions；~~绑定改世界存档 `deltanexus_loot_links`（SavedData，任意非空气/非流体方块）~~ → **0.6.0 重建 B1 起改为方块实体 capability，只支持带 BE 的方块**；绑定器物品 `deltanexus:loot_binder`；v1/v2 自动迁移；`/dn loot table|bind|unbind|info|binder` |
| 配置辅助物品（W9/W13） | **9 根标记棒**：撤离点 / 战局出生点 / 炸弹（C4）安放点 / C4 拆包点 / 刷兵点 / 战利品试抽 / 物品价值查询 / 世界规则 / 传送；`/dn tool …` 发放；写盘经 `JsonConfigWriter` + 回读校验并热重载；W11 起手持右键弹选择界面（潜行右键重选），木棍模型 |
| 子弹/弹甲 W10/W11 | 单发压弹计时（换弹时长 × 倍率 ÷ 弹匣容量，服务端权威 + HUD 进度）；R 键短按换弹 / 长按等级轮盘；`vanilla_ammo_levels` 原版弹药等级映射；护甲等级独立 NBT `dn.ArmorTier`；分级子弹 tooltip 可配；W11：换弹动画由客户端 TACZ 入口触发、分级伤害改「枪械基础伤害 × 倍率」、HUD/轮盘/tooltip 显示「N级弹」与倍率 |
| 弹甲（W6/W13） | 护甲分级（NBT `dn.ArmorTier`）× 部位系数；伤害倍率按（弹种, 等级）在 `bullet/BulletMath` 结算，配置 `config/deltanexus/ballistic/bullets.json`；tooltip 显示弹药/护甲分级。旧 `ballistic/BallisticConfig` 仅保留兼容与旧文件清理 |
| DFS 联动（W6） | `compat/DfsCompat` 全反射 dealt_force_skills：背包/仓库界面体力条第 4 行、摸金开局回合重置；未装 DFS 自动隐藏该行，mods.toml 软 AFTER 依赖 |
| DFS 改枪台兑换规则（2026-11-09） | **只动 DeltaNexus，用 Mixin 注入 DFS 的硬编码方法**（决策 D-41）：`WorkbenchData.balance`（兑换比，原版「降低 1 点换 2 点」）/ `WorkbenchStat.sacrificeLimit`（最多降低 75%）/ `WorkbenchStat.improvementLimit`（各属性专用公式 + 1024 兜底）。配置 `config/deltanexus/dfs/dfs_workbench.json`（`enabled` + `exchange_gain` + `sacrifice_percent` + `improve_percent`，**`-1` = 不限制、`-2` = 沿用原版公式**），四层入口：JSON / `/dn dfs workbench`（OP2）/ `/dn config dfs` 游戏内页 / Web「DFS 改枪台」页，`/dn reload` 热重载。**五个物理硬上限（穿透目标数 / 多重射击个数 / 击退抗性 / 护甲穿透倍率 / 射速上限）不受配置影响**；DFS 未装时 `@Pseudo` Mixin 静默跳过、只打一条 WARN |
| 门禁（B2） | 坐标表登记的门 + 卡（`permanent` 永久 / `once` 一次性 / `durable` 耐久）+ 钥匙包容器物品（9 格，`key_pack`）。卡为空 = 只有管理员能开；`once` 门只看第 ③④ 级一次性卡。**不受管的门绝不 cancel 事件**，交还原版；门开关一律走 `DoorBlock.setOpen`（自带幂等 + 音效 + `gameEvent`），坐标一律存下半块。配置 `saves/<世界>/deltanexus/doors.json`；指令 `/dn door`（OP2）；游戏内页 `/dn config door`；**红石会覆盖门禁开的门，受管门不要接红石** |
| 子弹分级 / 混合弹夹（W7） | TACZ 软依赖：等级与弹药 id 解耦，同一 ammo id 可带不同等级；弹匣逐发等级、同级/跨级伤害矩阵、护甲耐久、子弹切换 HUD + 左 Alt 循环、背包拖拽单发装填；`config/deltanexus/ballistic/bullets.json` / `magazines.json`；`/dn bullet` |
| 统一 HUD（W7） | 战局 / 撤离点分页 / 维度昼夜天气 / 子弹等级单面板，四角锚点 + 偏移 + 元素开关；**仅开局（RUNNING）后显示**；`/dn hud` 编辑器；旧三块 HUD 自动让位（`config/deltanexus/core/hud.json`） |
| 游戏内配置页（W16/W18/W19/B2/DFS） | UI 前置库（ModularUI 3.3.1）落地的**四页**：`/dn config world` 打开「世界规则 **17** 个开关」（B6 加 `manufacture`），按通用/搜打撤/爆破分组逐项开关、点击即时生效（C2S 回写 → 服务端 setDimension/save/invalidate/sendToAll），改的是**当前维度**；**W19 新增 `/dn config loot`**（表 id 下拉 + 容器标题 + 搜空冷却秒数 + 全服共享开关 + 保存/刷新），数据流是「先请求后开界面」（`C2SLootConfigRequestPacket` → `S2CLootTablesPacket` → `ClientLootConfigState` → `ClientConfigCommand.tick()` 2 秒内等包再开），写回 `C2SSetLootTableFieldsPacket` → `LootConfig.updateTableFields`。**W19 UI 重做后条目编辑也进了游戏内**：`LootConfigScreen` 拆「表级字段 / 掉落条目」两页签，条目树按表懒加载（`C2SLootTableDetailRequestPacket` → `S2CLootTableDetailPacket` 下发 `loot_list` JSON），界面用 `LootTreeEdit` 改树、整棵写回 `C2SSetLootTableLootListPacket` → `LootConfig.updateTableLootList`，单节点编辑用 `Dialog` 二级面板。**游戏内页仍不能新建表**。**W18 起 ModularUI 为必需前置**（`mods.toml` `mandatory=true` + `side="CLIENT"` + `[3.3,)`）：客户端缺库/版本过低启动失败，不再静默降级；服务端与 GameTestServer 不装库仍可跑，此时入口回一条提示并指引 `/dn world`。**B2 新增 `/dn config door`**（门禁：门列表页签 + 卡列表页签，写操作合成一个 `C2SDoorEditPacket` 用 action 区分；加门坐标由服务端自己射线取，客户端不传）。**DFS 新增 `/dn config dfs`**（DFS 改枪台兑换规则：总开关 + 兑换比 + 最多降低 + 最多提升，总开关改动立即提交、三个数值走草稿再保存，另有「恢复原版」）。**W17 起配色统一到仓库色系**（`client/modularui/DnModularTheme` 以 Java 侧注册 `dn` 主题，颜色全部引用 `DnUiTheme`；W18 修勾选框「整块纯金连成一片黄」事故，开态改暗金底 + 金框）。**B7 新增第五页（通用页）`/dn config edit <页> [文件]`**：一套 schema 驱动的表单渲染器覆盖**全部 18 个配置页**（战局 / 爆破 / 战局全局 / 撤离点 / 战利品 / 世界规则 / 物品价值 / 弹甲 / 弹夹 / 解谜容器 / 交易行 / 物品分类 / 升级树 / 全局 lore / 安全箱限制 / DFS / 物品尺寸 / 工作台），**463 个键路径覆盖率 100%**；保存只发 diff，服务端按 schema 白名单二次过滤 + 各模块 `fromJson` 往返校验（两道闸）。四页专用界面保留（它们有专用交互，如战利品页签树、门禁「加准星所指」、DFS「恢复原版」），通用页负责剩下 14 类 + 专用页没覆盖到的字段 |

---

## 五、指令大全（`/dn`，OP 权限 4）

```
open warehouse|special|manufacture|trade    打开仓库/特勤处/工作台总览/交易行
raid list|info|create|delete|start|stop|reset|kick|forcejoin|edit|world|extract
                                      搜打撤管理树（W2/W13，直接挂 `/dn` 根，OP4）：定义/实例/玩家/世界规则/撤离点子命令
bomb list|info|create|delete|enable|disable|start|stop|reset|edit|world
                                      爆破管理树（W4/W13，直接挂 `/dn` 根，OP4）
reload / export                       重载配置 / 导出备份
setting speed|queue|mode|currency     全局参数（倍率/队列/计时模式/货币）
warehouse rows <1-64>|slots <0-576>    仓库总行数 / 0 级初始解锁
safe size <宽> <高>|get|add|remove|cost|rows <等级> <行> <列>|additem|delitem|setitem
safe restrict|restrictions|unrestrict 安全箱 NBT 限制管理
grid list|size|remove|hotbar          格式背包：物品尺寸 / 快捷栏规则
grid class list|set|remove            格式背包：类颜色管理
grid (class) setclass <类名> [物品ID]|unsetclass [物品ID]  物品归属类（类名前移，物品 ID 可缺省 = 主手物品）
perm get|set|remove|default           权限（warehouse/workbench/special/safe_box/trade/gear/match_play/match_admin/key_pack_edit|all）
perm match list|set <类型> <allow|deny>|reset
                                      战局内禁用权限的全局默认（B3，OP2）：九类见上；出厂默认禁 仓库/工作台/交易行/卡包编辑
perm op|getop                            OP 豁免开关
feature get|set                         玩家 mod 功能总开关
trade list|get|reload                  交易行总览/详情/热载
trade cat/good/item/price/limits/stock/refill/feed/setting 交易行管理（主手含 NBT、上下限（`-1` = 不限，上限默认 `-1`、下限默认 `0`、**上限不能为 0**）、补货 `refill all|category|empty|timer|status`、feed、setting 含 `refill_amount`）
trade setting sell_enabled|spread_guard 回收开关 / 价差保护（warn|block|off）
trade item key add <id  <键  [exact|contains|specified] [值] 指定键规则（specified=键名与值）
trade item durability <id> <on|off> [op] [值]                耐久度要求（剩余耐久，默认关）
                                      玩家卖出：仓库界面「出售」→ 多选（仓库/背包/安全箱/已装备胸挂·背包）→「确认」
补全缺失材料                           特勤处升级面板按钮（C2SCompleteMissingItemsPacket，仓库 / 安全箱两条路径）
gamerule dnPriceLore <true|false>      原生 gamerule：价格 lore 总开关（默认 true；另见 ModConfig.price_lore_keyword）
world list|set|reset                   世界功能开关（W1-B）：list 查看默认与各维度开关（W13 起按 通用/搜打撤/爆破 分组）/ set <维度> <功能> <true|false> 覆盖 / reset <维度> 清除
raid world|bomb world <同 world>       分系统视图（W13）：只看本系统相关功能，越权功能报错提示；等效于 /dn world 但范围收窄
                                       功能 id（17 项）：warehouse/trade/workbench/special/safe_box/gear/lore/grid/raid/bomb/loot/extract/ballistic/bullet/loot_search/container/manufacture
raid list|info|create|delete|start|stop|reset|kick|forcejoin|edit
                                      搜打撤管理（W2/W13，OP4）：list 列出已装载定义 / info 查看详情 / create 写默认 JSON / delete 删文件
                                      start|stop|reset <id> 启停与重置运行中实例 / kick|forcejoin <id> <玩家> 管理玩家
                                      edit <id> <字段> <值>（display_name/enabled/dimension/duration_seconds/invulnerable_seconds/
                                      access_value.min|max/team.*/mid_join.*/death_rejoin.*/multi_open.max_concurrent/inventory.*）
                                      spawner_*（启用/世界/开始秒数/间隔/点位组/存活上限）在战局 JSON 或 Web 战局页配置
                                      操作留痕 logs/deltanexus/match/admin-<日期>.log
raid extract list|info|create|delete|enable|disable|pos|edit
raid extract lever <id> list|add <name> [x y z]|remove|radius|enable|disable <name>|clear
                                      撤离点自带拉闸坐标（B5，OP4）：add 不传坐标取视线；不配 points 回落刷兵点位组
                                      撤离点管理（W3-A，OP4）：list/info 查看已配置撤离点 / create 写默认 JSON / delete 删文件
                                      enable|disable <id> 启停 / pos <id> 用当前坐标写 box 区域 /
                                      edit <id> <字段> <值>（display_name/enabled/dimension/shape/requirement.mode/time.*/settlement）
                                      配置 config/deltanexus/extract/points.json（/dn reload 热重载）
bomb list|info|create|delete|enable|disable|start|stop|reset|edit|world
                                      爆破战局管理（W4-A，OP4）：配置 config/deltanexus/match/bomb/*.json，留痕同上
loot table list|info|reload         战利品表查看 / 热重载（W5-A；W19 起为 v4 结构，表 id 参数有自动补全）
loot table name <表id> <标题>|clear-name <表id>|reset-seconds <表id> <秒>|global <表id> <true|false>
                                    改表级字段（W19 补丁，OP2）：容器标题 / 清标题 / 搜空冷却秒数（0–86400）/ 全服共享；
                                    表 id 有自动补全，改完立即写盘生效
loot bind <表id> [x y z [world]]    把方块绑定到战利品表（缺省取视线 6 格内方块；**B1 起只支持带方块实体的方块**，数据存该方块实体 capability）
loot unbind|info [x y z [world]]    解除方块绑定 / 查看绑定信息（坐标+维度+表 id+open_mode；W19 起 info 还会打
                                    display_name / reset_seconds / global 与当前冷却剩余时间）
loot openmode <direct|lock|decrypt> [x y z [world]]
                                    设置绑定容器的打开方式（B1 新增）：direct=右键直开 / lock=保险箱密码盘 / decrypt=电脑解密盘
loot binder <表id>                  获得战利品绑定器物品（木棍贴图，手持右键带方块实体的方块=绑定；B1 起石头等无 BE 方块不可绑；
                                    W19 补丁起潜行右键空中=直接打开战利品表配置页并选中当前表）
loot reset                          清掉视线 6 格内方块的搜刮进度与冷却（W19 新增；W20 起四种形态）
loot reset [x y z [world]]          清掉指定坐标容器的搜刮进度与冷却
loot reset <角1> <角2> [world]      清掉两角围成盒内全部容器的进度与冷却（W20 新增，角点顺序任意；盒归一用手写
                                    Math.min/Math.max —— BlockPos 在 1.20.1 没有 min/max）
loot reset <world>                  清掉该维度内全部容器的进度与冷却（W20 新增）
door list|info [x y z [world]]       门禁（B2，OP2）：列受管门 / 查看某扇门（缺省取视线 6 格内方块）
door add [x y z] [卡id,...]          登记受管门（坐标缺省取视线所指；卡必须已在 cards 里定义；卡为空 = 只有管理员能开）
door remove [x y z [world]]|once <x y z> <true|false>
                                     移除受管门 / 设「一次性门」（只看第 ③④ 级一次性卡）
door card list|set <id> <permanent|once|durable> [次数] [物品id]|remove <id>|give <id> [数量]
                                     卡定义与发卡：permanent=永久 / once=一次性 / durable=耐久（次数上限）；物品 id 缺省 minecraft:iron_ingot
                                     配置 saves/<世界>/deltanexus/doors.json；游戏内页 `/dn config door`
ballistic list|info|reload          弹甲分级查看 / 热重载（W6-A，OP4）
bullet tiers|magazines|reload|generate [levels]|give <目标> <弹药id> <等级> [数量]|magazine <id> <create|remove|capacity|ammo|tag>
                                      子弹分级 / 弹匣规则 / 生成某级配置（W7）；W10 起 R 键短按换弹 / 长按等级轮盘，单发压弹按 reload_time_multiplier 计时
tool extract|raid|bomb|spawner <…>   发放配置辅助物品（W9，OP2）：extract <撤离点id> / raid <战局id> / bomb <刷兵器> <点位组> / spawner <刷兵器>
container give computer|safe        已移除（W7 收尾起电脑/保险箱是战利品方块，用 /dn loot binder 获取绑定器）
migrate config                      手动重跑配置分目录迁移（W6-D，幂等）
info                                  查看当前配置
workbench|recipe|tree|data|web        工作台/配方/升级树/玩家数据/网页编辑器
（B5 起恢复 `/dn spawner` 独立运行入口：help/list/info/run/dry-run/log，OP2；刷兵仍可由战局 JSON 的 spawner_* 字段按开始秒数/间隔调度，刷兵器与点位组仍在世界存档 spawners.json/pointgroups.json，配置编辑走 Web 战局页/标记棒或直接改文件）
hud [toggle <元素>|anchor <锚点>|offset <x> <y>|page <n> <秒>|info|reload|save]
                                      HUD 布局（W7 客户端命令，元素 raid_info/extract_points/world_status/bullet_tier）
raid perm <战局id> list|set <类型> <allow|deny|inherit>|reset
                                      战局内禁用权限的战局级覆盖（B3，OP4）：inherit = 删除这一位跟随全局
config [world|loot|door|dfs]          客户端指令（W16）：无参列出可用配置页（B6 起末尾多一行「四入口都能改同一份配置」的引导）；world 打开「世界规则 17 个开关」界面、loot 打开「战利品表配置」（W19）、door 打开「门禁配置」（B2）、dfs 打开「DFS 改枪台兑换规则」——均需安装 ModularUI
dfs workbench info|enabled <bool>|gain <0~1024>|sacrifice <-2~1000>|improve <-2~1000>|reset
                                      DFS 改枪台兑换规则（OP2）：查看 / 总开关 / 兑换比 / 最多降低 / 最多提升 / 恢复原版；改完立即生效
help                                  指令总览（/dn <指令  help 查看详情）
```

---

## 六、配置文件

| 文件 | 位置 | 说明 |
| :--- | :--- | :--- |
| ModConfig.toml | config/deltanexus/ | warehouse_rows（默认 12）、base_slots（默认 9）、货币、倍率、计时模式、安全箱默认尺寸、GUI 白名单 |
| common.toml | config/deltanexus/ | 快捷栏规则 hotbar_rules（默认 `0-8:ANY`；口袋固定只收 1x1 普通物品，不受本项影响） |
| deltanexus-sizes.json | config/deltanexus/grid/ | 物品占用尺寸（"item_id": {w,h}） |
| client-ui.toml | config/deltanexus/ | 客户端界面白名单与背包/容器替换开关 |
| doors.json | `saves/<世界>/deltanexus/` | **B2 门禁**：受管门坐标表（`doors`）+ 卡定义（`cards`）。形状 `{"doors":{"<维度>|x,y,z":{dimension,x,y,z,cards:[],once_only}},"cards":{id:{display_name,kind,uses,item}}}`。**只记哪扇门认哪些卡，绝不记开/关状态**（门开关是原版方块状态 + 内存里的 `DoorStateService`）。指令入口 `/dn door`（`add` / `remove` / `info` / `once` / `card`） |
| dfs/dfs_workbench.json | config/deltanexus/dfs/ | ★ 0.6.0Beta（DFS，2026-11-09）：DFS 改枪台兑换规则——`version:1` + `enabled`（总开关，关掉整体回原版）+ `exchange_gain`（降低 1 点换多少点，默认 2，范围 0~1024；正步进始终 1 点/步）+ `sacrifice_percent`（最多降低百分比，默认 75）+ `improve_percent`（最多提升百分比，默认 -2）；**`-1` = 不额外限制（仍受 1024 步硬上限）、`-2` = 沿用原版公式**；`/dn reload` 热重载，也可 `/dn dfs workbench`、`/dn config dfs`、Web「DFS 改枪台」页改；**五个物理硬上限（穿透目标数 / 多重射击个数 / 击退抗性 / 护甲穿透倍率 / 射速上限）不受本文件影响** |
| grid_classes.json | config/deltanexus/grid/ | 类颜色 + 物品归属 + 搜刮单格时长 `search_seconds`（W21，类名 → 秒数）+ `search_enabled`（W22，类时长优先开关，缺省 true）+ `search_default_seconds`（W22，兜底秒数，缺省 0.5）；指令入口 `/dn class search` |
| upgrade_tree.json | config/deltanexus/grid/ | 仓库（unlock_slots）+ 安全箱（unlock_rows/unlock_cols）升级树 |
| recipes/<workbench / | config/deltanexus/grid/ | 配方 JSON（热加载） |
| workbenches.json | config/deltanexus/core/ | 工作台注册表 |
| permissions.json | config/deltanexus/ | 权限（default_* + players 覆盖，含 special/safe_box/trade/features） |
| safe_box_restrictions.json | config/deltanexus/core/ | 安全箱 NBT 限制 |
| global_lore.json | config/deltanexus/core/ | ★ 0.5.1Beta：全局物品 lore 规则（`version:1` + `rules[]`：id/enabled/item/match_mode/nbt/match_keys/lore，命中后追加说明行，热加载） |
| lock_demo.json | config/deltanexus/ | ★ 0.6.0Beta：保险箱密码锁盘面（`title` + `password` 明文 + `columns/rows/target_row/hint/rows_per_second/speed_gain_per_column/perfect_tolerance_rows/hit_window_rows/max_misses/miss_cooldown_ms/auto_unlock_seconds/alphabet`）；首次打开自动生成带 `_comment`/`_hint` 的默认文件；**读取失败只回退默认值并写日志，不崩界面** |
| decrypt_demo.json | config/deltanexus/ | ★ 0.6.0Beta：电脑解密盘面（`title/digits/auto_crack_seconds/max_misses`）；**密码本身每次打开随机生成、不落盘**；首次打开自动生成带 `_comment`/`_hint` 的默认文件；读取失败只回退默认值并写日志 |
| world_rules.json | config/deltanexus/ | ★ 0.6.0Beta（W1-B）：世界功能开关——`default`（全维度默认）+ `by_dimension.<维度id>.<功能id>`（单项覆盖）；功能 id 见 `WorldFeature`（**17 项**，B6 加第 17 位 `manufacture`：warehouse/trade/workbench/special/safe_box/gear/lore/grid/raid/bomb/loot/extract/ballistic/bullet/loot_search/container）；损坏回退默认，`/dn world set` 即时生效；**W16 起可在游戏内 `/dn config world` 可视化开关（需装 ModularUI）** |
| match/global.json | config/deltanexus/match/ | ★ 0.6.0Beta（W2-A，B3 扩第 5 组）：战局全局规则——`raid`（allow_manual_leave / reset_skills_on_start / max_concurrent_instances）、`bomb`（allow_mid_leave / reset_skill_cd_per_round）、`death_box`（enabled / block / contents / owner_only / owner_only_seconds / despawn_seconds / marker_glow / fallback）、**`match_permissions`（B3：九类战局内禁用权限的全局默认，九键全量，缺键回落出厂）**；`/dn reload` 热重载，也可 `/dn perm match` 或 Web「战局·全局」页改 |
| match/raids/<id>.json | config/deltanexus/match/ | ★ 0.6.0Beta（W2-A，B3/B4 扩）：摸金战局定义——display_name / enabled / dimension / spawns[]（权重出生点）/ **spawn_strategy（B4：random 缺省 / sequential / team）**/ extract_points[] / duration_seconds / invulnerable_seconds / mid_join / death_rejoin / access_value{min,max} / team{...} / multi_open / inventory / hooks{on_join,on_start,on_extract,on_death,on_end}；缺文件自动生成 `raids/example.json`（`enabled:false`，不会凭空开战局） |
| value/item_values.json | config/deltanexus/value/ | ★ 0.6.0Beta（W2-C，W3-C 扩展）：物品价值——`default` + `by_id` / `by_tag` / `by_size`（优先级 by_id > by_tag > by_size > default）+ `from_trade_price{enabled,ratio}`（交易行价格折算，优先级最低，默认启用、ratio=0.5） |
| extract/points.json | config/deltanexus/extract/ | ★ 0.6.0Beta（W3-A，B5 扩 lever）：撤离点配置——每点 id / display_name / enabled / dimension / shape（box 或 cylinder 区域）/ requirement（none/lever/item/currency）/ time（warmup/open/stay 秒）/ settlement（stay/round_end）；**requirement.levers.points（B5：自带拉闸坐标 name/x/y/z/radius/enabled，优先于 point_group，未配回落刷兵点位组）**；缺失自动生成仅含说明的空白表 |
| match/bomb/<id>.json | config/deltanexus/match/bomb/ | ★ 0.6.0Beta（W4-A）：爆破战局定义——攻守出生点与购买区 / 回合与时间 / 经济 / 商店 / 下包点位组 / 钩子；缺失自动生成 `example.json` |
| loot/tables.json | config/deltanexus/loot/ | ★ 0.6.0Beta（W19 起为 **v4**）：战利品表（PhatLoots 语义）——`version:4` + 表级三字段 `display_name`（容器标题，字面量）/ `reset_seconds`（搜空后冷却秒数，0 = 不冷却，上限 86400）/ `global`（冷却与已搜格全服共享）+ `loot_list`（嵌套 collection/item/currency/command，概率 0–100，深度上限 8，单次 256 条/4096 件）；**v1/v2/v3 迁移已彻底删除**，只认 `loot_list`，`version != 4` 直接按 v4 重写；损坏文件备份 `tables.json.broken-*` 后重建默认；**方块绑定 B1 起存方块实体 capability（`deltanexus:loot_binding`，含 `table`/`open_mode`/`generated`），不再写世界存档 SavedData**，绑定器 `deltanexus:loot_binder`；**W19 起可游戏内 `/dn config loot` 改表级三字段** |
| container/puzzle_containers.json | config/deltanexus/container/ | 历史解谜容器方块配置；W13 起电脑/保险箱方块已删除，加载时过滤旧 `deltanexus:computer|safe` 条目，默认空模板（战利品容器改用方块实体 capability 绑定；**B1 起 `open_mode=lock/decrypt` 复用 `PuzzleSessionService`，但不再读这个文件的条目**；**W19 起解谜方块类、菜单与界面类已整体删除，只剩 `PuzzleVerifier` 内核与 `PuzzleSessionService`**） |
| ~~ballistic/ammo_tiers.json、armor_tiers.json、rules.json~~ | config/deltanexus/ballistic/ | **已废弃（W13）**：加载弹甲配置时一次性删除（只删标准目录下的普通文件，删后回读校验）；弹药/护甲数值改在 `ballistic/bullets.json` 与物品 NBT |
| ballistic/bullets.json、magazines.json | config/deltanexus/ballistic/ | ★ 0.6.0Beta（W7/W11/W13）：子弹分级（等级/穿透/`armor_damage_multiplier`/`flesh_damage_multiplier` 倍率 + 6×6 伤害矩阵；旧 `armor_damage`/`flesh_damage` 按 /3、/20 自动迁移）；**W13 起同一等级可有多条按 `items` 区分弹种**（`tierFor(itemId,level)` 三级回退），并含 `reload_time_multiplier`/`reload_key_hold_ms`/`vanilla_ammo_levels`/`tier_tooltip_enabled`/`tier_tooltip_format`（默认 `%s级弹`）与弹匣包含关系 |
| core/hud.json | config/deltanexus/core/ | ★ 0.6.0Beta（W7）：统一 HUD 布局（unified / anchor / offset / panel_width / 元素开关 / 撤离点分页大小与翻页间隔），客户端 `/dn hud` 保存 |
| trade.json | config/deltanexus/ | 交易行（全局设置 + 分类 + 商品定义；商品含 item/NBT/匹配/价格/上下限（`stock_limits.min/max`，`-1` = 不限，默认 min=0/max=-1，**`max=0` 非法且旧档里的 0 自动迁移为 -1**）；全局设置含 `refill_amount` 与 `empty_refill_enabled/amount/interval_s`、`timer_refill_enabled/amount/interval_s`（补货数量与触发间隔秒）） |
| trade-stock.json | config/deltanexus/ | 交易行运行时库存（买入扣除/管理员补货，与定义分离防写放大） |
| web-editor.yml | config/deltanexus/ | Web 编辑器（host/port/public-url/token_auth） |
| global.json | config/deltanexus/ | 刷兵全局保护（数据层）：enabled/最大实例数/TPS/内存上限；W13 起刷兵由战局 spawner_* 调度 |
| logging.json | config/deltanexus/ | 刷兵日志：级别/控制台开关/文件写入，输出 logs/deltanexus/spawn/<日期>.log |
| spawner/<世界文件夹>/spawners.json | config/deltanexus/spawner/ | 刷兵器定义（实体池/点位/条件/安全/行为） |
| spawner/<世界文件夹>/pointgroups.json | config/deltanexus/spawner/ | 点位组（组名 → 点位列表） |

> **0.6.0Beta 配置分目录（W1-A）**：`config/deltanexus/` 改为按模块分子目录 `core/ grid/ warehouse/ trade/ match/ extract/ value/ loot/ ballistic/ container/`（`permissions.json`、`spawner/`、`web-editor.yml` 仍在根）。启动时 `ConfigPaths.migrateAll()` 把上表中 9 个已知配置搬到新目录，**旧文件改名为 `<名>.legacy.bak` 保留**（新位置已存在则以新为准、只告警；搬不动时回退旧路径，配置照常可读写），迁移幂等。表中「位置」列已是**新路径**。

---

## 七、按键（选项 → 控制 → 三角联结）

| 键     | 功能 |
|:------| :--- |
| （未绑定） | 打开仓库 |
| （未绑定） | 打开工作台总览 |
| （未绑定） | 打开特勤处 |
| R     | 旋转光标物品（格式背包容器界面内） |
|（未绑定） | 打开交易行（默认不绑定，可自行设置） |
| 左 Alt | 循环切换子弹等级（W7，仅安装 TACZ 时生效） |
| R（非背包容器界面） | 换弹（短按）/ 长按打开子弹等级轮盘（W10 起；仅装 TACZ 且手上有枪时生效；W11 起客户端触发第一人称换弹动画） |
|（未绑定） | 打开统一 HUD 布局编辑器（W7，默认不绑定，可自行设置） |
| M     | 打开搜打撤大厅（0.6.0Beta，W15 起只开搜打撤；可自行设置） |
|（未绑定） | 打开爆破大厅（W15 起与搜打撤入口拆分，默认不绑定，可自行设置） |

> W7 收尾按需求移除了保险箱密码锁 / 电脑解密的全部入口：两个调试按键（`key.dn.open_safe_lock` / `key.dn.open_decrypt`）与客户端命令 `/dn lock` / `/dn decrypt` 均已删除；电脑/保险箱方块在 W13 已删除（方块资源、旧配置条目一并清理）。界面类与纯逻辑内核（`client/lock`、`client/decrypt`、`SafeLockScreen`、`ComputerDecryptScreen`）保留，便于后续以战利品容器的解谜玩法重新接入，但当前没有任何入口。
>
> 战局大厅也可以不绑键：客户端命令 `/dnmatch [list|refresh]`（`list` 打印缓存的战局列表，`refresh` 向服务端重新查询）。
> 子命令：`join <id>`（服务端权威判定后回执失败原因）/ `ready [true|false]` / `leave`。
>
> 撤离点在局内用客户端命令 `/dnextract`（`list` 查看当前撤离点状态、`interact <id>` 请求手动撤离、`clear` 清缓存）；局内右上角 HUD 会实时显示撤离进度与需求。配置见 `config/deltanexus/extract/points.json`。
>
> 爆破战局用客户端命令 `/dnbomb`（`info` 查看自身战局状态、`shop` 商店目录、`buy <id>` 购买、`plant` 下包、`defuse`/`stopdefuse` 拆包）；局内顶部 HUD 显示回合/比分/阶段/剩余时间/金钱/存活。
> **W7 起以上客户端指令全部并入 `/dn`**；W13 起服务端管理树直接挂 `/dn raid`、`/dn bomb`、`/dn world`（`/dn admin` 与 `/dn spawner` 均已不存在），客户端 `/dn raid`、`/dn bomb` 打开对应大厅页签。新增 `/dn hud`（HUD 布局，客户端）与 `/dn bullet`（子弹分级/弹匣规则，OP2）；W7 收尾新增 `/dn loot bind|unbind|info|binder`。
> **W2 起战局来自 `config/deltanexus/match/raids/<id>.json`**：首次启动自动生成 `raids/example.json`（`enabled:false`），把它改成 `true` 并调好出生点/准入价值，再用 `/dn raid start example` 开一局；大厅（M 键，搜打撤/爆破两个页签）列出**所有 enabled 定义**（含未开始的），点加入即可；W13 起 `display_name` 直接写中文名，旧翻译键会回退成 id。

---

## 八、网络协议（通道 `deltanexus:main`，协议版本 dn6）

- C2S：OpenWarehouse / OpenSafeBox / OpenSpecialOps / StartTask / ClaimTask / CancelTask /
  RefreshTasks / UpgradeWarehouse / UpgradeSafeBox / WarehouseScroll / RequestWorkbenchData /
  RequestSafeBox / SafeBoxClick / Rotation / PickupGridStack / TradeOpen（0.2.0Beta）/ TradeBuy（0.2.0Beta）/
  TradeSell（0.2.0Beta：仓库界面卖出，多槽位+数量）/
  **SellMode（0.3.0Beta：进入/退出出售模式，服务端权威；`active` 布尔）** /
  **OpenGear（0.5.0Beta：请求打开胸挂/背包，`C2SOpenGearPacket`，带 `GearKind`）** /
  **CompleteMissingItems（0.5.1Beta：请求补全升级缺失材料，`C2SCompleteMissingItemsPacket`，载荷 `boolean safeBox`——false = 仓库升级树，true = 安全箱升级树）** /
  **MatchJoin / MatchLeave / MatchReady / MatchListQuery（0.6.0Beta/dn4：战局大厅 4 个 C2S 包）** /
  **MatchValueQuery / ExtractInteract（0.6.0Beta/dn4：W3 准入价值查询 + 撤离点交互 2 个 C2S 包）** /
  **BombBuy / BombPlant / BombDefuse / SearchStart / SearchCancel / PuzzleSolved（0.6.0Beta/dn4：W4 爆破 3 个 + W5 战利品搜索 2 个 + 解谜提交 1 个 C2S 包）** /
  **SelectBulletLevel / LoadBullet（0.6.0Beta/dn5：切换子弹等级 + 背包拖拽单发装填 2 个 C2S 包）** /
  **SetWorldRule（0.6.0Beta/dn6：`C2SSetWorldRulePacket`，游戏内世界规则页改开关回写，载荷 `dimensionId` + `featureId` + `enabled`；服务端校验玩家功能开关 + OP2 后改配置并下发）** /
  **SetLootTableFields（W19/dn6：`C2SSetLootTableFieldsPacket`，游戏内战利品页改表级字段，载荷 `tableId` + `displayName` + `resetSeconds` + `global`；OP2 校验 + 越界拒绝 + 写盘失败回滚）/ LootConfigRequest（W19/dn6：`C2SLootConfigRequestPacket`，无载荷，请求表清单；**权限不足也回空清单**，否则客户端界面永远打不开）**
  **DoorConfigRequest / DoorEdit / DfsWorkbenchConfigRequest / SetDfsWorkbenchConfig（B2 + DFS/dn6：门禁配置页拉快照、门禁写操作 6 种 action 合一、DFS 改枪台规则拉取与全量写回）**
  （协议字符串仍 `dn6`，**当前注册项 78 = C2S 46 + S2C 32**。S2C 侧另有 `S2CLootTablesPacket`（`Row` = tableId/displayName/resetSeconds/global/entryCount，只下发表级字段与条目数，不下发 `loot_list`）、`S2CLootTableDetailPacket`（W19 条目树懒加载）、`S2COpenLootConfigPacket`（W19 绑定器潜行右键直开配置页）、`S2CDoorConfigPacket`（`DoorRow` + `CardRow`）、`S2CDfsWorkbenchConfigPacket`（`enabled` / `exchangeGain` / `sacrificePercent` / `improvePercent` / `editable` / `dfsLoaded`）。**无权限也回空快照/空清单**，否则客户端界面永远打不开）
- S2C：OpenScreen（含 SCREEN_SPECIAL / SCREEN_TRADE / SCREEN_GEAR）/ SyncWarehouse / SyncManufacture /
  SyncWorkbenchData / GiveItem / SyncSafeBox / SyncGridSizes（物品尺寸 + 快捷栏规则 + 类配置）/
  SyncTradeCatalog（交易行目录，0.2.0Beta：打开前/成交/补货/重载后下发，含 match_mode/match_keys）/
  SyncGridLayout（网格布局，0.3.0Beta/dn3：菜单打开与布局变化时下发「锚点槽位 + 宽高 + 旋转 + 行宽」）/
  SyncGear（装备同步，0.5.0Beta：`SyncGearPacket`，下发胸挂/背包尺寸与内容，登录/变更时推送）/
  **MatchList / MatchState / MatchJoinResult（0.6.0Beta/dn4：战局列表、玩家自身战局状态、加入结果回执 `carriedValue/minValue/maxValue`）** /
  **MatchResult / ExtractionStates / MatchValue（0.6.0Beta/dn4：W3 撤离结果回执、撤离点状态、准入价值回执 3 个 S2C 包）** /
  **BombState / BombShop / SearchProgress / LootReveal / PuzzleChallenge / PuzzleFail（0.6.0Beta/dn4：W4 爆破状态与商店、W5 搜索进度与揭示、解谜挑战与失败回执 6 个 S2C 包）** /
  **WorldRules（0.6.0Beta/dn4：`S2CWorldRulesPacket`，17 项功能开关位图，登录 / 规则变更时下发）** /
  **BulletLevels（0.6.0Beta/dn5：`S2CBulletLevelsPacket`，当前选中等级 + 背包可用等级列表，登录与等级变化时下发）**

> **协议版本 0.6.0Beta 起为 `dn6`**（W16 起，此后 B2 门禁与 DFS 改枪台都在 dn6 上追加，**未升协议号**——用户 m00441 拍板「当前版本没公开，不用升级协议版本」；dn6 首批 29 包：C2S 15 = dn5 的 14 个 + SetWorldRule；S2C 14 不变。dn5 共 28 包：C2S 14 = 下列 dn4 的 12 个 + SelectBulletLevel/LoadBullet；S2C 14 = 下列 dn4 的 13 个 + BulletLevels。dn4 共 25 包：C2S 12 = MatchJoin/MatchLeave/MatchReady/MatchListQuery/MatchValueQuery/ExtractInteract/BombBuy/BombPlant/BombDefuse/SearchStart/SearchCancel/PuzzleSolved；S2C 13 = MatchList/MatchState/MatchJoinResult/MatchResult/ExtractionStates/MatchValue/WorldRules/BombState/BombShop/SearchProgress/LootReveal/PuzzleChallenge/PuzzleFail）：客户端与服务端必须同版本。
> ⚠️ **握手串必须固定为 `dn4`，且不要再引入任何“指纹/包表校验”**：曾把「包表指纹」加入握手串，导致单人游戏 `Version test … REJECTED / mismatched mod list`、无法进入世界（并连带集成服务端在 GLFW 销毁后取时间抛 NPE）。该机制**已整体删除**；混装构建靠“发版时客户端/服务端同版本发布”约束。
> 历史：`dn1 → dn2` 在 0.2.0Beta；`dn2 → dn3` 在 0.3.0Beta——0.3.0Beta 未公开发布，出售模式包与网格布局包
> 统一记为同一次 `dn3` 变更（不额外占用协议版本号）；`dn3 → dn4` 在 0.6.0Beta（战局大厅 + 世界规则包）。后续若做「去除占位物」等改变槽位同步语义的改动，再评估是否需要新协议号。
>
> **网格布局（dn3）**：`GridLayout.derive` 是全模组唯一的几何推导，服务端在菜单打开（`PlayerContainerEvent.Open`）
  与每次布局变化后下发跨格物品的锚点/尺寸/旋转/行宽；客户端 `GridLayoutClient` 用它渲染与点击重定向
  （无布局信息时回退占位物 NBT 判定）。指纹相同不发包，玩家侧版本号单调递增。
 
  **出售模式（dn3）**：客户端在进入/退出出售模式时发包；服务端把它记在 `WarehouseMenu` 上
  （`setSellMode`），`GridAwareMenu.clicked` / `quickMoveStack` 在开启时直接返回，从而**服务端冻结**左/右键取放、
  Shift 快捷移动、数字键换位、Q 丢弃、拖拽；`C2SPickupGridStackPacket`（跨格拾取）与 `RotationPacket`（R 旋转）
  也读同一门闸（`InputGate.serverSellMode`）。成交走 `C2STradeSellPacket`（不是点击，不受门闸影响）。
  屏幕关闭 / 菜单销毁 / 断线时服务端解除状态，`GridService.onMenuClosed` 兜底清理。

  **安全箱光标同步（dn3，0.5.0Beta 载荷调整）**：`SyncSafeBoxPacket` 增带 `carriedMenuId`——
  服务端下发「真实光标栈 + 它所属的菜单容器 id」，客户端只在 id 与当前菜单一致时套用该光标栈。
  不带 id 地无条件套用，会在容器/仓库界面下把客户端光标抹成空（服务端当时打包的是空栈）。

---

## 九、已知问题与注意点

1. **死亡数据**：已做三层防护（死亡备份 → 重生恢复 → 登录兜底）；若仍出现丢失，检查
   服务端日志 `[DN] 玩家 X 死亡，数据已备份` 与 `已从死亡备份恢复` 是否出现；
2. **旧配置迁移**：`base_slots=9` 的旧服务器启动时自动迁移至 108，0 级玩家登录自动补齐
   至 12 行；`warehouse_pages` 旧键自动迁移为 `warehouse_rows`（页数×9）；
3. **按键冲突**：V/R 键可能与 superbwarfare 等模组冲突（日志会警告），可在控制设置中改绑；
4. **占位物（`blocked_slot`）现状（0.5.0Beta 重写后）**：**没有任何写入路径**（`GridStore` 只存锚点，
   模型里根本没有占位物概念）；仅保留**检测与清理**
   （登录加载、收敛、落盘前）用于自愈旧存档；`C2SPickupGridStackPacket` 仅作兼容空实现保留（不动包表）；
5. **网格内核（0.5.0Beta 重写）**：仓库/安全箱/装备内容统一由 `grid.GridStore`（`final class`）持有——
   只存锚点 `LinkedHashMap<格号, GridEntry>`，占用由 `footprint()/occupancy()` **现算**（不入库、不同步），
   唯一写入口 `place/take/move/rotate/compact` 走「影子推演 → 不变式校验 → 守恒校验 → 提交，任一不过整体放弃」，
   `validate()` 可随时判定容器合法性；旧 `ItemStackHandler` 形态由 `grid.GridHandlerBridge`（已从 `grid/v2/`
   迁到 `grid/` 根）暴露，调用点零改动。**0.5.1Beta**：`grid/v2/` 的旧三层实现只保留
   `PlayerInventoryView`（`GridInventory`/`GridOp`/`GridEntry` 三个过期克隆已删除；几何推导统一收到
   `grid/core/GridGeometry`，回归测试与 `GridService` 改钉在 `GridStore` 上）。装备内容存<b>物品自身 NBT</b>
   （`DeltaNexus.gear`，见 `GearData`），随物品被丢弃/交易/搬运，不出现容器与内容分离。
   **存档格式**（`GridNbt`，`format_version:1`，只写锚点 `{cell,item,w,h,rotated}`）：首次加载自动迁移旧平铺数据，
   日志 `[DN] 网格格式迁移完成：条目 N 件（原位保留 x，移位 y，退化 1x1 z）`；迁移规则
   （原位 → 首个空位 → 强制原位 → 退化 1x1）保证**只移动不丢弃**；回滚请用迁移前的 `world/` 备份。
   锁定格上允许存在既有物品（管理员降级/旧档遗留），不会被判违规而丢物品；
6. **Web 编辑器**：token 仅内存保存，重启失效；`/dn web on` 后按提示链接访问；
7. **类背景色**：需先创建类（`/dn grid class set <名> <R> <G> <B>`）再归属物品
   （**0.5.1Beta 起类名前移**：`/dn grid class setclass <类名> [物品ID]`，省略物品 ID 用主手物品；
   旧写法 `/dn grid class setclass <物品> <类>` 已不再支持），修改后自动同步客户端（登录时亦推送）；
8. **Rhino 打包（0.2.0Beta）**：价格引擎的 Rhino 以“解包并并入模组自身类输出”的方式内置
   （build.gradle `embedRhino` → `sourceSets.main.output.dir`），dev userdev 与正式 jar 均可用；
   **不要回退为** `implementation + META-INF/jarjar`（Forge dev 模块与 loader 都读不到普通 implementation 库）。
   许可：Rhino 1.7.15（MPL 2.0 / GPL 双许可），README 已注明；
9. **货币迁移（0.2.0Beta）**：`item` 物品货币已移除——旧 `ModConfig.toml` 中 `currency_type=item` 启动时自动改写为
   `scoreboard` 并打 WARN；`dn_money` 目标由服务器启动时自动创建（不设侧栏显示）。计分板为 int，
   买入/卖出均做上限校验（超过 21 亿会拒绝，需分批）；
10. **仓库卖出注意**：卖出按商品匹配优先级 `full_nbt   partial_nbt   id`；同一物品若被多个商品命中，
   只回收"最具体"的那个（管理员应避免重复上架同物品导致歧义）；`partial_nbt/id` 商品回收后库存只记数量，
   再次买入时按**商品模板**生成物品（NBT 变体被归一化）；`spread_guard=block` 时 `sell ≥ buy` 的商品禁止回收；
   **0.2.1Beta**：出售模式下物品被完全冻结（`slotClicked` 直接返回 + `mouseClicked` 吞掉点击 + 全局网格拦截检查 `isSellMode()`），
   玩家点格子只会「选中/取消选中」，不会取放物品；要移动物品请先点「取消」或按 ESC 退出出售模式；
11. **数据安全（0.2.0Beta）**：备份触发点 = tick 濒死检测（health ≤ 0 / isDeadOrDying，覆盖 `setHealth(0)` 等
   绕过 `LivingDeathEvent` 的路径）+ 死亡事件 + 登出；空数据永不覆盖备份；恢复点 = Clone / Respawn / 登录；
   **恢复后保留备份**；只有 `/dn data <玩家  reset`（含 Web 重置）才会清除备份——排障时先看
   `config/deltanexus/backup/<uuid .dat` 是否存在与日志中的「数据快照」「已从数据备份恢复」；
12. **匹配规则变更（0.2.0Beta）**：`partial_nbt` 的 `ignore` 已弃用（读取旧配置时该键按“不参与匹配”跳过），
   新规则为 `specified`（指定键名与对应值，值按 SNBT/数字/字符串顺序解析）；
13. **版本号纪律（重要）**：交易行开发曾被误记为 `3.0.0Alpha`/`3.1.0Alpha`（已删除，内容并入 0.2.0Beta）。
   写文档/注释/提交信息前先看 `gradle.properties` 的 `mod_version`，**只按真实版本号写记录，不预写未来版本行**；
   协议号 `dn1`/`dn2`/`dn3` 与模组版本号无关（`dn1→dn2` 在 0.2.0Beta，`dn2→dn3` 在 0.3.0Beta）。
   详见第一节版本历史下的「版本号记录事故警示」；
14. **格式背包重写注意（0.5.0Beta 重写后）**：
   - **不再有占位物**：`GridStore` 只存锚点，足迹内其它格「不存在任何数据」即空；`blocked_slot` /
     `deltanexus.master_slot` 这类占位物标记<b>不再写入</b>，仅保留只读检测与清理用于自愈旧存档。
     旧的「占位物索引口径（`master_slot` = 容器索引）」只对旧档清理路径有意义，新代码不要依赖它。
   - **旧档自愈**：加载 / 收敛 / 落盘前会扫描并清除历史 `blocked_slot`；若在存档里看到该键，
     说明数据来自旧版本——登录会自动清除。
   - **容器接管范围**：未注册的模组容器不再启用网格（`/dn grid containers` 查看、`/dn grid register` 添加）。
     老服务器若依赖「所有 ≥9 格容器都被接管」，把 `common.toml` 的 `legacy_any_container` 设为 `true`。
   - **服务端出售门闸（0.3.0Beta，dn3）**：出售模式已服务端权威化——客户端发 `C2SSellModePacket`，
     服务端记在 `WarehouseMenu.setSellMode` 上，`GridAwareMenu.clicked`/`quickMoveStack` 与
     `InputGate.serverSellMode` 据此冻结一切物品移动；屏幕关闭/菜单销毁/断线自动解除。
     仍**必须**保留客户端冻结（`InputGate.clientFrozen()`）：它让界面手感一致、不发无谓点击包。
   - **不要删除** `InventoryGridHandler` 的事件订阅（每 tick 整理与收敛 / 菜单打开下发布局 / 关闭菜单清理 /
     禁止丢出网格内部搬运物）；删掉会让这些操作静默失效。
   - **复制/重叠的排查口径（0.3.0Beta 止血）**：每 tick 只做只读一致性校验，不一致才收敛；
     事务写入是「影子数组 + CAS + 守恒 + 引用共享校验」，任何一项不过关就整体放弃并打 ERROR。
     排障顺序：①日志搜 `网格事务中止` → 说明还有未覆盖的写路径（日志里的 before/after 数量能立刻定位方向）；
     ②带 `-Ddeltanexus.grid.debug=true` 搜 `网格需要收敛` → 看哪种违规在反复出现；
     ③若仍出现「物品复制」，优先查**不经过网格事务的写入点**（其他模组直接 `setStackInSlot`／指令给物／
     死亡掉落与维度切换搬运／`/give`）：它们的正确表现是「制造一次冲突、由下次收敛合法安置」，而不是复制。
15. **装备内容不丢的三条纪律（0.5.0Beta 修复后）**：
    - **写回只认「当前那一件」**：`GearData.write` 需要物品栈本身，任何跨帧/跨菜单持有物品栈的代码
      （历史上 `GearMenu#serverView` 捕获构造时的栈）都必须在使用前重新 `GearService.equipped(...)`；
      否则改动会落到一件已经不在身上的副本上（玩家看到的就是「放进容器再拿出来，里面的东西全没了」）。
    - **`GearData.write` 与登记表解耦**：写回只看物品 NBT，不因「物品当前未登记为装备」而静默 return；
      `GearData.read` 对缺少 `format_version` 的内容块做容错读取（绝不把「有内容但读不出格式」当成空容器，
      否则下一次写回会把内容抹掉）。新增 GameTest `gearContentsSurviveContainerRoundTrip` 覆盖
      「菜单写入 → 外部交付 → 存档往返 → 缺格式标记」四条链路。
    - **光标栈同步要带菜单 id**：`SyncSafeBoxPacket.carried` 只在 `carriedMenuId` 与当前菜单一致时套用。
      不带 id 就套用会让容器/仓库界面下的客户端光标被抹成空，玩家看到「手里的东西凭空消失」。
    - **快捷移动的「合并」必须用 `slot.set` 写回**：`SlotItemHandler`（仓库视口 / 安全箱）的
      `getItem()` 是**拷贝**，就地 `grow` 只会改到拷贝上而源栈照样 `shrink`——物品凭空减少。
      `GearService.moveToAllowed` 已改为 `slot.set(...)` + 按实际落位数量扣减，并新增 GameTest
      `quickMoveMergeKeepsItems` 守住「合并后总数守恒」。
    - **已知残留**：`MenuGridAdapter` 眼里被装备取代的 22 格（containerSlot 14..35）仍是「可用格」
      （只有 `SlotMixin`/界面层把它们隐藏）。因此从旧档升上来的、放在这些格里的物品仍然存在但界面不可见
      （可被制造扣料识别，无法在仓库界面取出/回收）；网格收敛也不会把它们挪走。若日后要彻底处理，
      应在 `MenuGridAdapter#context()` 里把 `GearPolicy` 屏蔽格标为不可用（需同时处理「挪不动」的日志刷屏）。
16. **提示与窗口的绘制层级（0.5.0Beta 修复后）**：格子界面的悬停提示统一由 `DnOverlayTooltips` +
    `DnTooltipPass`（`ScreenEvent.Render.Post` **最低**优先级）在所有网格渲染之后绘制，并把 z 抬 1000
    （网格大图标在 z≈550、提示自身 z≈400）；`DnUiTheme.drawPlayerPreview` 画完人物后清一次深度缓冲，
    装备浮动窗口再整体抬 z=900——三者共同保证「窗口 / 提示 / 人物预览」的上下关系稳定。
    新增格子界面时，要么实现 `DnOverlayTooltips`，要么**不要**在 `super.render` 的时机画提示。
17. **动作栏反馈层（0.5.1Beta）**：格子界面里的动作栏文本（`player.displayClientMessage(..., true)`）会被面板/覆盖层
    盖住，现在由 `DnFeedbackPass`（`ScreenEvent.Render.Post` **最低**优先级）重绘：它只对
    `event.getScreen() instanceof DnScreenFeedback` 的界面生效，经 Mixin `GuiAccessor`
    （`@Accessor("overlayMessageString")` / `@Accessor("overlayMessageTime")`，已在 `deltanexus.mixins.json` 的
    `client` 数组注册）读取原版字段，在 `y=34` 居中画一行带背景框与描边的文本。新增界面若要显示动作栏反馈，
    实现空接口 `DnScreenFeedback` 即可；**不要**再自己复制一份重绘逻辑。
18. **价格 lore 与全局 lore（0.5.1Beta，虚 lore）**：两类 lore 都是**客户端渲染**，**不改动物品 NBT**——
    服务端只负责下发规则快照：`server/LoreRuleService`（`sendTo(ServerPlayer)` / `sendToAll(MinecraftServer)`）
    构建 `SyncLoreRulesPacket`（价格开关 + 全局 lore 规则），经 `PacketHandler` 送到客户端写入
    `client/LoreClientState`；客户端 `client/LoreTooltipHandler`（`@Mod.EventBusSubscriber(Dist.CLIENT)`）
    订阅 `ItemTooltipEvent`，在**任意** tooltip（原版背包/箱子/JEI/其他 mod 界面）绘制前实时追加。
    下发时机：玩家登录（`CapabilityAttacher.onPlayerLoggedIn`）、`/dn reload`、`/dn lore` 规则变更、
    Web 编辑器 lore 规则变更（`WebEditorServer.refreshLoreOnline`）。
    价格行：`TradePriceIndex`（与 `TradeSellIndex` 同构，按 `TradeClientState.revision()` 缓存）按
    `full_nbt > partial_nbt > id` 取匹配优先级最高者，再按 market → sell → buy 取首个有效价（`>= 0`），
    渲染为 `§6<关键字>§r: §e<价格>`（关键字 `ModConfig.price_lore_keyword` 默认「价格」）。
    关闭方式：原生 gamerule `/gamerule dnPriceLore false`（`DnGameRules.PRICE_LORE`，默认 true）——**只有**这一个总开关；
    它随快照下发（客户端不可见 gamerule），gamerule 为 false 时价格行整体不渲染，全局 lore 仍生效。
    把 `ModConfig.price_lore_keyword` 设为空串只会渲染出 `§6§r: §e<价格>` 这样的空关键字行，不会关闭价格 lore。
    全局 lore 文件 `config/deltanexus/global_lore.json` 首启生成空表（`rules: []`）；入口为
    `/dn lore`（`LoreCommand`，权限 2）与 Web 编辑器「全局 lore」页（`/api/lore/add|remove|update`），
    两者写入同一份配置并即时对在线玩家重新下发，`/dn reload` 亦生效。
    规则里 `item` 为空视为「必须匹配空 ID」（与 `SafeBoxRestrictions` 的空 item = 跳过语义相反）。
    客户端匹配复用 `NbtSpec`（id / full_nbt / partial_nbt + 键规则），与服务端口径一致；
    **因是客户端渲染，只有安装了本 mod 的客户端能看到这两类 lore**（外部插件直接读物品 NBT 看不到）。
19. **安全箱放入/取出的两个约定（0.5.1Beta）**：①光标物品放不进目标解锁区域时**拒绝落位并保留光标**
    （提示 `msg.dn.safe.too_big`），不要改回「先清光标再提示」；②从安全箱取出的物品落点是
    「容器优先 → 玩家背包 → 丢地」，顺序硬编码在 `ManufacturingService.safeBoxClick` 里，改动会直接
    影响玩家的物品去向；③覆盖层点击命中额外要求 `itemViewport.fullyVisible(cellY, CELL)`
    （安全箱面板滚到快捷栏下方时不得越界命中，否则会出现「拿错物品」）。
20. **公共助手与去重约定（0.5.1Beta 重构后）**：本版本把跨文件重复的样板收敛到一批公共类，新增代码**优先复用**，
    不要再复制一份；各助手的取舍与「有意保留的重复」如下。
    - `common/JsonReads`（只读 JSON：`rawStr`/`str`/`intOr`/`intClamped`/`longOr`/`doubleOr`/`doubleClamped`/
      `boolOr`/`boolDefaultTrue`/`objectOrNull`/`arrayOrEmpty`/`stringList`/`objectList`，Web 侧另有
      `strPrimitive`/`boolPrimitive`/`intClampedPrimitive`/`doubleClampedPrimitive`）——**写入**仍走
      `config/JsonConfigWriter`。带 `Math.max` 夹取、`trim().toLowerCase()`、`isJsonObject`/`isJsonArray` 守卫
      或需要区分「键缺失 vs 类型错误」的站点**保持原样**（口径不同，不要硬套）。
    - `server/ServerFeedback`（`hotbar`/`chat`/`literalHotbar`）——所有动作栏与聊天提示统一走它，
      不要再直接 `player.displayClientMessage(...)`。
    - `server/DnGate`（`check(player, Feature, denyKey)` 带提示 / `checkSwitch(player)` 仅全局开关 /
      `allows(player)`、`allowsSilent(player, Feature)` 静默 / `data(player)` 玩家数据）——功能开关 + 玩家数据双检查。
      **静默路径**（滚动整理、装备窗口、网格 tick）必须用静默变体，引入提示会造成刷屏。
    - `server/HeldItem`（`of(player)` / `idOf(player)`）——主手物品的「注册名 + NBT 模板」快照。两种 NBT 空值口径
      必须按调用点原样选择：`nbt()` = `tag != null ? tag.toString() : ""`（配方原料 FULL_NBT、`/dn tree additem`、
      `/dn safe additem`、配方产物），`nbtOrEmpty()` = 额外把「显式空 NBT」也算 `""`（交易行 `goodAdd` /
      `itemFromHand`）。主手为空与「无注册名」是两种失败文案时，用 `player.getMainHandItem().isEmpty()` 区分。
    - `client/gui/DnPanelTheme`（渐变卡片面板：交易行 / 特种作战）与 `client/gui/DnUiTheme`（背包 / 仓库 / 容器
      战术面板）是**两套主题**，常量与绘制方法不要互相借用；`GearGridRender` / `GearOverlayClick` 负责装备格渲染与命中。
    - `network/packet/DnPacket`（包体读写样板）、`grid/SlotZones`（槽位分区）、`grid/core/GridGeometry`（视图几何与命中）。
    - **有意保留的重复**（合并收益低于可读性/风险，改动前先读源码）：
      `GearService.firstFreeSlot` / `firstMergeSlot`（唯一消费者是 `mixin/InventoryMixin`）；
      `GearGridService` 的叠加算式与 `GearService.mergeInto/putInto`（目标类型 `GridEntry` vs `ItemStack`）；
      `TradeAdminHandler` 的 `stockAdd`/`stockSet` **不走** `commit`（库存存于 `TradeStockStore`，独立落盘）；
      `CommandDN` 的 `treeRemove` 与 `safeRemove`（前者内联改 JSON + `saveUpgradeTree`，后者 `removeSafeLevel`）；
      `ManufacturingService.removeRecipe` 不并入 `editRecipe`（还要删文件 + reload）；
      `grid/GearConfig`、`grid/ItemSizeConfig`、`grid/GridClassConfig` **各自**读 JSON（日志措辞与「失败后重建默认」
      策略都不同，因此 0.5.1Beta 删除了没有被任何配置采用的 `grid/config/JsonConfigFile`）；
      以及若干 1~2 行的 LOW 级重复（give-or-drop 4 处、`GearKind.byId` 未知种类提示 3 处、
      `InventoryGridHandler.isSlave` 转发、`PermissionManager.overrideOf` 转发）未合并。
    - **不要用 PowerShell 字符串替换改写 `.java`**：那会写入 UTF-8 BOM，`javac` 直接报
      `illegal character: '\ufeff'`（0.5.1Beta 曾踩坑）。请用逐处精确编辑。

21. **W15 HUD / 入口 / 撤离点队伍规则（0.6.0Beta）**：①三个 HUD 面板互相独立，统一面板 `DnHudConfig.unified` 只管右上战局信息，
    撤离点面板与子弹小框各自读自己的 `HudElement` 开关；旧 `hud.json` 里的 `world_status` 加载时忽略、保存时自动丢弃；
    ②子弹小框只在「装了 TACZ + 客户端有选中等级 + 主/副手持枪」时画，且只画数字，不要再塞进统一面板；
    ③撤离点面板是纯文字（无图标/无天气），结算结果行只在有可见点位时作为列表尾行，8 秒后消失；
    ④`team_extract_points` 的键是运行时 `team-<n>`（大小写不敏感），值只做「追加」，空表/未配置队伍 = 只有全局点，
    改结算逻辑时 tick/statesFor/interact/拉杆 4 处必须同步过滤；
    ⑤Web 战局与爆破是独立页（共享 section，靠导航 `data-fixed` 固定模块），准入价值上限写 `9223372036854775807` 或「不限」，
    不要再用 JS `Number()` 直接处理（会丢精度）。

### 客户端界面配色（两套主题的色板）

★ 0.6.0Beta 补记：此前两套主题的颜色只以常量形式散落在 `DnPanelTheme` / `DnUiTheme` 里，
`DnPanelTheme.drawButton` 内部还夹着 6 个裸字面量；写密码锁界面时又出现「底色凭手感挑一个纯黑」
的问题。本节把色板与选用规则固定下来，**新界面不得再写裸 `0x…` 色值**。

| 主题 | 观感 | 用在哪 |
| --- | --- | --- |
| `client/gui/DnPanelTheme` | 半透明深色**渐变卡片** + 内外双描边 + 强调色按钮 | 交易行 `TradeScreen`、特种作战 `SpecialOpsScreen` |
| `client/gui/DnUiTheme` | **战术面板**：世界背景遮罩 + 标题条 + 1px 立体边 + 稀有度着色槽位 | 背包 / 仓库 / 容器 / 制造 / 装备相关界面、**保险箱密码锁 `SafeLockScreen`**（★ 0.6.0Beta 按反馈由渐变卡片改为本主题，与仓库界面统一） |

`DnPanelTheme`（渐变卡片）：

| 常量 | 值 | 用途 |
| --- | --- | --- |
| `PANEL_BG_TOP` / `PANEL_BG_BOTTOM` | `0xF410131A` / `0xF40B0D12` | 面板渐变底色（`drawPanel`） |
| `PANEL_BORDER_OUT` | `0xFF252B38` | 面板外描边 |
| `PANEL_BORDER_IN` | `0xFF46536B` | 面板内描边、按钮常态描边 |
| `TITLE_LINE` | `0xFF3E5F7A` | 标题下划线 |
| `ACCENT` | `0xFF66CCFF` | 强调：悬停描边 / 滚动条 / 进度前景 |
| `GOLD` | `0xFFE0A0` | 金色：价格 / 标题 / 锁定按钮 / 锁定线 |
| `TEXT_MAIN` / `TEXT_DIM` | `0xFFE0E6F0` / `0xFF9AA3B2` | 主文本 / 次级文本（禁用也用它） |
| `TEXT_RED` / `TEXT_GREEN` | `0xFFFF6B6B` / `0xFF6BD47A` | 危险失败 / 成功完成 |
| `CELL_BG` / `CELL_HOVER` | `0x26FFFFFF` / `0x40FFFFFF` | 列表格底 / 悬停底（半透明提亮） |
| `HIGHLIGHT` | `0x30FFFFFF` | 面板顶部高光（`drawPanel` 内部） |
| `SURFACE_TOP` / `SURFACE_BOTTOM` | `0xFF2A3040` / `0xFF20242F` | **控件常态底色**：按钮、凹槽（进度条底槽等） |
| `SURFACE_TOP_HOVER` / `SURFACE_BOTTOM_HOVER` | `0xFF3A4655` / `0xFF2E3748` | 悬停态 |
| `SURFACE_TOP_DISABLED` / `SURFACE_BOTTOM_DISABLED` | `0xFF1A1D26` / `0xFF14161E` | 禁用态 |
| `BORDER_DISABLED` | `0xFF303648` | 禁用态描边 |

`DnUiTheme`（战术面板，public 部分）：

| 常量 | 值 | 用途 |
| --- | --- | --- |
| `WORLD_BACKGROUND` | `0x5006090C` | 世界背景遮罩（未配置背景图时的纯色底） |
| `PANEL_BACKGROUND` | `0x65101920` | 面板底 |
| `HEADER_BACKGROUND` | `0x7030383A` | 标题条 / 标签条底 |
| `SLOT_BACKGROUND` | `0x58101818` | 槽位底 |
| `TEXT_PRIMARY` | `0x00F0F2F8` | 主文本（高 8 位为 0，MC 的 `Font` 会自动补成不透明） |
| `TEXT_MUTED` | `0x00A7ADB8` | 次级文本 |
| `TEXT_WARNING` | `0x00A73B3B` | 警告文本 |
| `SECTION_TEXT` | `0x00ECEEF4` | 分组标签文本 |
| `TACTICAL_TEXT` | `0xFFD0D7D2` | 战术标签文本 |
| `EDGE_LIGHT` / `EDGE_DARK` | `0x554F5D61` / `0x303D494D` | 面板 1px 立体亮边（上/左）/ 暗边（下/右），内嵌凹槽同用 |
| `HOVER_BORDER` | `0xFFE3B653` | 悬停 / 强调描边（金）；也用于「当前目标」类高亮（锁定线、自动解锁进度前景） |

选用规则：

1. **两套主题不得互借**：底色、文本色、描边都不同，混用会出现肉眼可见的色差（`DnPanelTheme` 偏蓝黑渐变，`DnUiTheme` 偏青灰半透明）。
   唯一例外是**控件面**（按钮 / 凹槽）：`WarehouseScreen` 自己的按钮用的就是 `DnPanelTheme.SURFACE_*` 那组颜色，因此 `SafeLockScreen` 的方形大按钮仍调用 `DnPanelTheme.drawButton`。
2. **渐变底色必须成对取自 `SURFACE_*`**（上/下两个常量一起用），不要只改一个造成断层。
3. 只有**语义专属**的颜色才允许在界面类里定义私有常量，且必须带注释。0.6.0Beta 的 `SafeLockScreen` 已不定义任何私有色值，只给主题常量包一层语义别名（`COLUMN_BG = SLOT_BACKGROUND`、`COLUMN_BG_ACTIVE` / `BAND_BG = HEADER_BACKGROUND`）。
4. 半透明白（`0x??FFFFFF`）**只能用于在深色底上提亮**；阴影要压暗用 `0x80000000`。FlowGUI 导出稿默认把「阴影」输出成全白 `0x80FFFFFF`，接入时必须改，否则深色面板下像打了一层白雾。
5. FlowGUI 导出稿自带的 `0x99202D34`（主面板）/ `0xFF555555`（进度槽）/ `0xFF869195`（进度前景）是编辑器默认色板，**不采用**，接入时换成上表常量。
6. 结果提示类横幅（开锁成功 / 失败）不要用纯黑实底：用 `DnUiTheme.drawPanelShell(...)` 画壳 + `HEADER_BACKGROUND` 画条底 + 状态色（成功 `HOVER_BORDER` / 失败 `TEXT_WARNING`）`renderOutline` 描边，**底图与文字必须共用同一个矩形**（先算 `bx/by/bw/bh`，文字用 `drawCenteredString(font, msg, bx + bw / 2, by + (bh - 8) / 2, color)`），否则会出现「底色和文字各按一套对齐方式居中」的错位。

21. **W7 收尾的界面/入口变更**：`/dn container give`、`/dn lock`、`/dn decrypt` 指令入口与 `key.dn.open_safe_lock` / `key.dn.open_decrypt` 两个调试按键均已移除（W13 起电脑/保险箱方块本身也已删除）；绑定器物品暂用木棍贴图（`assets/deltanexus/models/item/loot_binder.json`），已加入创造页 `deltanexus:items`（W13 起 = 战利品绑定器 + 9 根配置标记棒），正式美术资源后续替换；战利品搜索的「容器 UUID → 表 id」映射在容器打开时由 `LootContainerEvents` 登记，服务端重启后按方块 NBT 绑定重新填充；分级子弹已改为真实 `tacz:ammo` + `AmmoId` 弹种（每个弹种 × 等级 1..6），`/dn bullet give` 的弹药参数接受 `tacz:308` 或省略命名空间的 `308`；Web 配置表单卡片改为横跨整行（修复卡片内输入框/按钮溢出卡片背景、右侧大量空位的问题）。
**Web 战利品页尚未暴露 `open_mode`，目前只能用 `/dn loot openmode` 设置**（方块级；B6 做的是独立的「门禁」页，**没有**把 `open_mode` 加进战利品页）；**W19 起 Web 战利品页与游戏内 `/dn config loot` 都已暴露表级 `display_name` / `reset_seconds` / `global`**。
23. **W10 子弹/弹甲注意事项**：压弹计时只改「单发装填」等待，不改 TACZ 整体换弹时长（无公开覆写 API）；TACZ 原换弹键被按名解绑并写入 `options.txt`，卸载本模组后需玩家在控制里手动恢复 R 键；同一玩家同时只排队 1 发（连点提示「正在换弹」）；等级轮盘不暂停游戏；`bullets.json` 三个新字段已加入 Web 弹夹页。
24. **W11 子弹/辅助物品/tooltip 注意事项**：分级子弹伤害 = 枪械基础伤害 × `armor_damage_multiplier`/`flesh_damage_multiplier`（不再有定值字段；旧配置按 /3、/20 自动迁移，Web 弹夹页已改为倍率字段）；第一人称换弹动画只由客户端 `IClientPlayerGunOperator.fromLocalPlayer(...).reload()` 触发，服务端换弹只同步状态；辅助物品（绑定器/9 根标记棒）手持右键弹选择界面（`ToolSelectionService`/`ToolSelectScreen`），潜行右键重选，选定值存物品 NBT；物品栏 tooltip 的附加信息（价格/全局 lore/弹甲分级/分级子弹等级）统一由模组客户端 handler 渲染，不写物品 NBT。

25. **W13 注意事项（用户 14 项反馈闭环）**：
    ①**战局大厅**（M 键）列出**全部 enabled 定义**（含未开始/已结束），未启用则显示「暂无战局」是正常的；旧 jar 只列运行中实例，若仍看到空列表请确认用的是新构建。
    ②**刷兵**：没有 `/dn spawner` 与 Web 刷兵页；刷兵器/点位组在 `spawner/<世界>/spawners.json`+`pointgroups.json`，由战局 JSON 的 `spawner_enabled/spawner_world/spawner_start_seconds/spawner_interval_seconds/spawner_groups/spawner_max_alive` 驱动（`RaidSpawnerDriver` 每 tick 检查，秒数从战局开始计；`spawner_interval_seconds=0` 为只刷一次）。
    ③**世界规则**：`/dn world list` 按 通用（owned by BOTH）/搜打撤/爆破 三组输出；`/dn raid world …`、`/dn bomb world …` 只看本系统；越权 `set` 会报「不属于本系统」。Web 世界规则页同样三栏。
    ④**InfiniVerse**：未安装时全部走固定维度（`dimension` 字段）；安装后 `match/global.json` 的 `world.dynamic_dimensions=true` 才会为每局分配 `deltanexus:match_<id>` 动态维度，`release_on_match_end` 控制终局回收。动态维度申请失败会回退固定维度并记日志，不会卡住开战。
    ⑤**子弹身份 =（弹药物品 id, 等级）**：`BallisticConfig`/`BulletConfig` 的等级倍率只是兜底；同一等级想给不同弹种不同数值，在 `bullets.json` 的 `tiers[]` 写两条同 `level`、不同 `id`+`items` 即可，R 键轮盘按「弹种×等级」逐格选择；旧弹匣存档缺 `dn.MagAmmo` 时按等级回退。
    ⑥**旧配置清理**：加载弹甲配置时自动删除 `ballistic/ammo_tiers.json`/`armor_tiers.json`/`rules.json`；`container/puzzle_containers.json` 里的 `deltanexus:computer|safe` 条目读取时被过滤。
    ⑦**新增测试类**必须注册 + 两处结构模板（见 §十），否则不跑/启动崩；假玩家改坐标用 `setPos` 不用 `moveTo`。


26. **W14 注意事项（A 正确性 / B 体验统一批）**：
    - **撤离点拉杆/按钮**：`requirement.mode=lever` 依赖 `extract/ExtractLeverService` 每 tick 解析 `levers.point_group`（走 `SpawnerWorldStore` 点位组/刷兵器坐标），玩家右键**原版拉杆或任意按钮方块**（`LeverBlock` / `#minecraft:buttons`，兼容 CE/其它替身方块）即记一次；满足 `need_all`/`need_count` 后本局永久开启该撤离点（关回去不回退）；战局结束、`invalidateAll`、`clearForTests` 清空进度；无点位组或解析为空时该需求永不满足（配置需检查 point_group 名字）。
    - **三个重载入口统一**：`/dn reload`、Web 顶栏「重载配置」、Web 保存后单模块重载都走 `server/DnReloadService.reloadAll()`；以后加配置模块只改它（审计 A02）。
    - **`/dn help` 已是运行时生成**：裸 `/dn` 也会打印帮助；新增 `/dn help <模块>`（raid/bomb/loot/bullet/tool 等分组 help 叶子）；不要再把 `msg.dn.help` 大段硬编码当成指令清单。
    - **撤离点名是字面量**：`extract/ExtractNames` 缺省=id，旧 `match.extract.<id>` 键回退 id；Web 战局页 `extract_points` 应填 id（A03 已把 Web 保存默认关、只监听回环）。
    - **键位默认全部不绑定（仅 R 键换弹/旋转保留）**：文档/提示统一写「默认未绑定，可自行设置」；测试若断言默认键位需改。
    - **语言键基线 1036/1036**（DFS 改枪台后）；新增/删 key 必须两边同步并跑 `python build/w13-lang-check.py`。
    - **新增 3 个 GameTest**（W15 撤离点队伍规则 2 例 + 大厅价值区间 1 例）：基线 378 → 381；新测试类仍需两处结构模板（W13 提醒仍然有效）。
`LootBinding.links()` / `linkCount()` 已删除。测试基线 395。
    - **B1 验收修复轮（m00976）三条不可回退的约定**：①**绑定动作写在 `RightClickBlock` 事件**（`LootContainerEvents.onRightClickBlock` → `LootBinderItem.useOnBlock`），成功才 `setCanceled`。原版 `ServerPlayerGameMode#useItemOn` 顺序是 `RightClickBlock(41)` → `onItemUseFirst(128)` → `BlockState#use(259，箱子在此 openMenu)` → `useOn(349)`；任何把绑定挪回 `useOn`/`onItemUseFirst` 的改动都会让「手持绑定器右键箱子变成开箱子」复发。物品侧两个回调只做客户端消费（`level.isClientSide ? SUCCESS : PASS`），服务端必须返回 `PASS`，否则不可绑定方块的提示会重复两次。②**揭示出的物品要服务端留存**：~~`LootSearchService.REVEALED_ITEMS`（「containerId\|playerId」→ 槽位物品快照）+ `replayReveals`，`openLootMenu` 打开时补发；客户端 `DnContainerScreen.drawRevealedSlot` 负责画。`DnContainerScreen.removed()` 会 `ClientLootSearchState.clear()`~~ —— **⚠ W21 已被推翻**：物品现在真实留在 `LootContainerMenu` 的 `SimpleContainer` 里（服务端 `ServerPlayer` 每 tick 自动 `broadcastChanges`），不需要「留存 + 补发」也不需要客户端画；关界面走 `pause` 而不是 `clear`。**不可回退的那条仍然成立**：真物品必须在服务端容器里、不能只在客户端内存里。③**表 id 参数必须挂 `suggests`**：`LootCommand.TABLE_ID_SUGGESTIONS` 已挂到 `loot bind` / `loot binder` / `loot table info`；新增带表 id 的子指令也要挂。
    - **`PacketHandler.sendToPlayer` 有空连接判断**：GameTest 的 mock 玩家没有 `connection`，直接 `CHANNEL.send` 会 NPE；无连接时静默跳过。新增发包点时不要绕过这个门面。

27. **W16 注意事项（UI 前置库 ModularUI / 游戏内配置页）**：
    - **必须用 `-dev.jar` 编译**：`libs/modularui-mc1.20.1-3.3.1-dev.jar`（official 映射）。生产 jar 的 `ModularScreen` 是 SRG 名 `m_88315_`，用它编译 `extends CustomModularScreen` 会报「未实现 `render(GuiGraphics,int,int,float)`」。两个 jar 都在 `libs/`（`.gitignore` 忽略，不入库）。
    - **`build/check-javac.py` 的 extra 列表必须含该 dev jar**，否则类型检查看不到库；新增第三方编译期 jar 时同步这个列表。
    - **分层不许破**：`client/modularui/ModularUIRuntime` 里**不能出现任何 `brachy.*` 引用**（它要在未装库的环境被类加载）；所有 ModularUI 类型只能出现在 `ModularUIBridge` 与被 Bridge 打开的 Screen 里。加新配置页按「Bridge 加 openXxx / Runtime 加入口 / ClientConfigCommand 挂节点」三步走。
    - **开关顺序不能重排**：`WorldRuleConfigScreen` 按 `WorldFeature.valuesCopy()` 枚举序列出，而枚举序 = `S2CWorldRulesPacket` 位图位序，重排会让所有已存配置与位图错位。
    - **改开关四步不能省**：`WorldRuleConfig.setDimension → save() → WorldRuleService.invalidate() → sendToAll()`；界面侧先乐观更新再发包，服务端拒绝（无权限/非法 id）时以服务端下一次下发为准。
    - **协议已升 `dn6`**：装了旧客户端的玩家会被 `Version test … REJECTED` 挡在外面，属预期；发版时客户端/服务端必须同版本。
    - **W18 起是必需前置**：`mods.toml` `mandatory=true` + `side="CLIENT"` + `versionRange="[3.3,)"`。`side` 写 `CLIENT` 不写 `BOTH`——服务端从不加载 `brachy.*`，写 `BOTH` 会让专用服务端也启动失败。`ModularUIRuntime` 的探测与 `msg.dn.config.modularui_missing` 文案**不许删**（服务端/GameTest/库被强制跳过时仍须安全空操作）。
    - **W18 勾选框事故**：开态曾经是 `fill(HOVER_BORDER)` + `frame(HOVER_BORDER)` 整块纯金 → 16 行开关连成一片黄、数不清开了几个。现为暗金底 `TOGGLE_ON_BG=0xFF3A2F14` + 金框 `TOGGLE_ON_EDGE=DnUiTheme.HOVER_BORDER`，悬停填充 `TOGGLE_ON_HOVER_BG=0xFF4E3F1B`。**边框色必须≠填充色**，改色时断言 `TOGGLE_ON_BG != TOGGLE_ON_EDGE`。
    - **W17 主题坑（配色统一）**：①主题登记必须在 **`FMLCommonSetupEvent`**（`ClientSetup.java:39-42`），放 `FMLClientSetupEvent` 会与 `ThemeManager#apply` 在第一次资源重载里并发、晚一步主题就丢；②每个 widget 主题都要**成对**写 `:hover`，否则 `ThemeJson#parse` 把 hover 背景标成 `"none"`、`Widget#getThemeBackground` 回退到常规态背景（悬停无视觉反馈）；③开关外观必须界面**显式传** `background(true/false, ...)`，`AbstractCycleButtonWidget#getCurrentBackground` 优先返回 state 背景，主题里的 `toggleButton` 永远不生效；④颜色一律引用 `DnUiTheme` 常量，**不许在主题里另抄色号**（单一事实源）。

28. **W19 注意事项（七条反馈 / 大胆切割 / 第二配置页）**：
    - **Web 永不自动启动**：`WebConfig` 里的 `enabled` 字段已整体删除（不是改默认值），`DeltaNexus` 构造期不再 `WebEditorServer.start()`；`/dn web on|off` **只管本次进程**、不写盘，重启后一定是关闭的。旧 `web-editor.yml` 里的 `enabled:` 键读到只打一条废弃提示、不生效。
    - **W1–W18 遗留已彻底删除**（0.6.0 未发布，用户明确要求「大胆切割」）：`LootTrigger` 枚举 + Web `by_trigger` 校验、`LootService` 四个 `@Deprecated` 空壳及 4 处调用点、`BallisticConfig.cleanupLegacyFilesOnce`（类退化为空壳但签名保留，`BallisticTests.legacyTierFilesNoLongerWritten` 依赖）、`PuzzleContainerBlockEntity`/`PuzzleContainerMenu`/`PuzzleContainerScreen`/`PUZZLE_CONTAINER_MENU` 别名、v1/v2/v3 战利品迁移、Web「高级 · 条件与旧版字段」折叠区。**不要再把它们加回来**；`SpawnerWorldStore` 数据层仍然不能删（见 §3 第 14 条）。
    - **表级三字段默认值不写盘**：`LootTable.toJson()` 只写非默认值（`display_name` 有才写、`reset_seconds > 0` 才写、`global` 为真才写）——三个都不配时文件与旧 v4 字节等价。Web 表单必须保持一致（`loot_text` / `loot_num` / `loot_bool` 输入清空即 `cfgDeletePath`）。
    - **冷却只存内存**：`LootSearchService.COOLDOWN_UNTIL`（键 = `global ? containerId : "containerId|playerId"`）。搜刮进度本就是战局内临时状态，重启重置是有意为之（比「重启后容器永远打不开」好）；`/dn loot reset` 可手动清。
    - **游戏内配置页必须「先请求后开界面」**：`CustomModularScreen.buildUI` 由父构造器调用一次、拿不到服务端数据。照 `/dn config loot` 的写法（`ClientConfigCommand.openLoot` 发请求 + `tick()` 2 秒超时兜底）。另外**权限不足也必须回包**（回空清单），不回包会让界面永远打不开。
    - **写盘失败必须回滚内存态**：`LootConfig.updateTableFields` 在 `writeRootLocked()` 返回 false 时恢复旧 `tables` 并返回 false（`JsonConfigWriter` 吞 IOException，不回滚就静默丢改动）。新增任何游戏内写配置的入口都要照这个模式。
    - **`/dn config loot` 不能新建表**：`updateTableFields` 对不存在的表 id 直接返回 false，新建表走 Web（两处都做树形条目编辑器会翻倍维护成本）。

29. **B2 注意事项（门禁子系统）**：
    - **不受管的门绝不能 cancel 事件**：`DoorEvents.onRightClickBlock` 只有 `store.doorAt(...)` 命中时才 `setCanceled(true)`，没命中就直接 return 交还原版；否则全世界的门都被吃掉。
    - **门开关一律走 `DoorBlock.setOpen`**：它自带幂等 + 音效 + `gameEvent`（javap 核实），不要手写 `setBlock`；坐标一律存下半块（`HALF == LOWER`），`DoorStateService.lowerHalf` 负责归一。
    - **红石会覆盖门禁开的门**：`neighborChanged` 里 `powered != OPEN` 就改 `OPEN`，当前不拦，**受管门不要接红石**。
    - **钥匙包里的卡改完必须写回 NBT**：`KeyPackItem.listOf` 给的是 `ItemStack` 副本，`CardRef` 要记 `pack` + `index`，改完 `list.set(index, card.save(...))`（空则 `remove`）再 `setList`，否则改了等于没改。
    - **`ClientDoorConfigState.received()` 必须用显式布尔**，不能用 `!doors.isEmpty()`——刚建好的世界没有受管门，用列表空判断会让界面永远打不开。同理 DFS 页的 `ClientDfsWorkbenchState.received()`。
    - **`KindDropdown extends DropdownWidget<String, KindDropdown>` 必须钉死两个类型参数**，否则 `options(...)` / `value(...)` 返回通配符无法链式调用。

30. **DFS 改枪台兑换规则注意事项（2026-11-09，决策 D-41）**：
    - **软依赖 Mixin 的唯一写法是 `@Pseudo` + 字符串 `targets` + `require = 0`**：`@Mixin(targets = "com.rzy.dealt_force_skills.workbench.WorkbenchData", remap = false)`；类字面量形式在 DFS 未装时直接 `NoClassDefFoundError`。未装时日志只出现一条 `Error loading class: com/rzy/dealt_force_skills/workbench/WorkbenchData (java.lang.ClassNotFoundException...)`，属预期。
    - **字符串 `targets` 下无法 `@Shadow` 字段**：`relative` / `inverse` / `step` 只能由 `DfsWorkbenchCompat.resolve()` 用 `Class.forName` + `getField` + `setAccessible` 反射读；失败只 `LOGGER.debug`，`resolved = true` 后不再重试。
    - **五个物理硬上限不受配置影响**：`PIERCING`（`127 - 基础值`）、`MULTISHOT`（16）、`KNOCKBACK`、`GUN_ARMOR`、`GUN_RPM`（6000）在 `DfsWorkbenchConfig.improvementLimit` 里**先无条件算完**再走百分比分支——放开等于把改枪台变成作弊器。
    - **`balance()` 必须看 `enabled`**：总开关关闭时兑换比要回 `DEFAULT_EXCHANGE_GAIN`(2)，否则「关掉开关」只关掉了两个 limit 而没关兑换比（`disabledFallsBackToVanilla` 用例抓出来的真 bug）。
    - **`ConfigPaths.Module` 加枚举必须同步 `ConfigPathTests` 的硬断言**（`ConfigPathTests.java:215`，13 → 14），否则 `configpathtests.moduledirectorymapping` 直接红。
    - **新增测试类后先单独跑一次 `compileJava` 预热**：直接跑 `runGameTestServer` 会在冷启动编译阶段吃满超时（`run/logs/latest.log` 还是上一轮的旧文件，容易误判成「已跑过」）。
    - **三个网络包的分工**：`C2SDfsWorkbenchConfigRequestPacket`（拉快照，无字段）/ `S2CDfsWorkbenchConfigPacket`（6 个标量 + `editable` + `dfsLoaded`）/ `C2SSetDfsWorkbenchConfigPacket`（**全量覆盖四项**，避免四条独立请求出现半新半旧）；写包**无论成败都回一份新快照**，界面靠它刷新。

---

## 十、构建与部署

```bat
cd C:\CodeSpace\Java\DeltaNexus
gradlew.bat build
::::::::::: 产物：build/libs/deltanexus-0.6.0Beta.jar → 放入服务器/客户端 mods/
```

仅编译（快速校验）：`gradlew.bat compileJava`；编译测试源：`gradlew.bat compileTestJava`。

⚠️ **第三方编译期 jar 走 `libs/` + `compileOnly files(...)`**：TACZ（`libs/tacz-1.20.1-1.1.8-hotfix.jar`）与 ModularUI（`libs/modularui-mc1.20.1-3.3.1-dev.jar`）都这样接（ForgeGradle 的 `fg.deobf(files(...))` 不接受 `files(...)` 依赖）。`libs/` 被 `.gitignore` 忽略——换机/新克隆后需手动放回这两个 jar，否则 `compileJava` 与 `python build/check-javac.py` 都会因缺库失败。

开发运行：`gradlew.bat runClient` / `runServer`（工作目录 `run/`）。

回归测试（GameTest）：`gradlew.bat runGameTestServer`（跑完即退出，约 3 分钟）。
⚠️ 结构模板必须同时存在于 **`run/gameteststructures/`**（文件名 = `<测试类名小写>.<template>.snbt`，
`run/` 在 `.gitignore` 内，需要从 `src/main/resources/data/deltanexus/structures/` 拷一份）；
新增测试类时若忘了这一步，GameTestServer 会在启动测试批次时抛
`Could not find structure file gameteststructures\<类名>.empty.snbt` 并崩溃。

当前基线（0.6.0Beta，DFS 改枪台后）：**417 个 GameTest 全绿**（`run/logs/latest.log:220` → `All 417 required tests passed :)`，2026-11-09 02:26:09）；zh/en 语言键各 **1036**。DFS 在 405 之上新增 12 例（`DfsWorkbenchTests`：默认值等同原版 / 关总开关回原版 / 兑换比可配 / 最多降低可配 / `-1` 走硬上限 / 最多提升可配 / 五个物理硬上限不受配置 / 非法入参安全 / `Rules` 越界夹取 / JSON 往返 / 无 DFS 时降级 / `overrideForTests` 往返）。B2 在 398 之上新增 7 例（`DoorTests`：门键与认卡 / 卡种类解析 / JSON 往返 / 战局级共享状态 / 卡 NBT / 钥匙包 NBT / 门方块开关与下半块归一）。W24 / m07644 冷却开箱修复后为 398 例、951 键（`run/logs/latest.log:218`，2026-11-07 19:52）。W23 性能审计在 395 之上新增 3 例（快照缓存 / 撤离点预计算 / 容器登记回收）→ 398。W22 在 392 之上新增 3 例（随机铺格 / 剩货重开 / 类时长兜底）→ 395。W21 删 `ClientLootSearchStateTests`（8 例）→ 398 − 8 = 390，另把 3 个用例改语义、1 个改名（未增删）→ 390 + 2 = 392（`LootServiceTests` 的 pause 语义用例 + `LootBindingCapabilityTests` 例 6 改名）。W20 再加 1 例（`LootServiceTests.loot_reset_single_box_and_dimension` 验证 reset 的单点/双角盒/整维度三种清空范围与「不同坐标容器 UUID 不撞」）→ 397 + 1 = 398。W19 UI 重做再加 2 例（`loot_tree_edit_rebuilds_nested_paths` 验证条目树路径语义与 JSON 往返、`loot_config_screen_updates_loot_list` 验证条目树整棵写回与拒绝路径）→ 395 + 2 = 397。W19 变化：`LootBindingCapabilityTests` 从 7 例扩到 **16 例**（新增 `table_level_fields_roundtrip` / `container_title_uses_display_name` / `exhausted_container_enters_cooldown` / `no_reset_seconds_means_no_cooldown` / `loot_command_exposes_openmode_and_reset` / `loot_config_screen_updates_table_fields` / `loot_config_screen_rejects_bad_input` / `loot_config_request_lists_tables`），并删除 `LootServiceTests.loot_legacy_entrypoints_noop`、`LootTests.loot_migrate_v2_and_v1` 与两个死类用例 → 390 + 8 − 4 = 394；W19 补丁再加 1 例（`loot_command_sets_table_fields`）→ 395。B1 变化：新增 `LootBindingCapabilityTests` 5 例（`binding_survives_block_entity_nbt_roundtrip` / `binding_disappears_with_block` / `only_block_entities_are_bindable` / `open_mode_defaults_and_roundtrips` / `facade_signatures_still_work`）、删除 `LootTests.loot_linkdata_roundtrip` 1 例（`LootLinkData` 类已删）→ 384 − 1 + 5 = 388；B1 验收修复轮（m00976）再加 2 例（`revealed_items_are_remembered_and_replayed` 验证服务端留存已揭示物品并可补发、`loot_command_arguments_have_table_id_suggestions` 验证 `/dn loot` 三处 id 参数补全）→ 388 + 2 = 390。W16 新增 3 例：`WorldRuleTests.worldrule_set_packet_roundtrip`（改开关包往返）、`WorldRuleTests.worldrule_config_ui_degrades_without_modularui`（未装库降级）、`I18nTests.i18n_w16_config_ui_keys_present`（配置页文案键齐备）。历史：W16 基线 384 例全绿（`build/w16-gametest2.log`，2026-10-24），zh/en 各 879；W13 那一轮 376 例全绿（`build/w13-gametest5.log`，收尾复跑 `build/w13-gametest6.log`，均 2026-10-20），zh/en 各 850。W13 新增：子弹弹种×等级 5 + 战局刷兵 18 + InfiniVerse 6 + 标记棒/选择界面/点位 4 类；历史分组（W9/W10 战利品 v3 配置 12 + 战利品服务 11 + 压弹/轮盘 3 + 护甲等级解绑 1；W11 旧键迁移/倍率文案/无枪换弹门禁 3；密码锁 20 / 电脑解密 15 / 配置分目录 8 / 世界功能开关 8 / 战局内核 14 / 战局注册表 11 / 摸金战局 13 / 价值与死亡盒 18 / 撤离点配置 12 / 撤离点运行时 12 / 准入价值计算 15 / 爆破定义 11 / 爆破状态机 17 / 爆破服务 14 / 解谜容器 12 / 弹甲 13 / DFS 兼容 6 / i18n 7，其余为既有回归）。

---

## 十一、许可

- **本项目（三角联结 / DeltaNexus）以 MIT License 发布**，全文见根目录 `LICENSE`；
  模组元数据 `gradle.properties` 中 `mod_license=MIT`（会写入 jar 内 `META-INF/mods.toml` 的 `license` 字段）。
- 第三方组件：
  - **Rhino 1.7.15**（MPL 2.0 / GPL 双许可）——交易行价格引擎 JS 沙箱，以已编译类内置进模组 jar，
    未修改源码（分发需保留其许可声明，`LICENSE` 文件末段已附）；
  - Minecraft Forge / MCP 数据等 MDK 模板文件沿用原授权（见 `LICENSE.txt`），不在 MIT 覆盖范围内。

