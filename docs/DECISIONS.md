# 决策记录（ADR，按时间倒序）

> 只记「会影响后续维护」的决策，以及**为什么**这么做。计划与进度见 `PLAN-W13.md`，
> 当前可用性见 `STATUS.md`，架构与使用方法见仓库根 `HANDOVER.md` / `README.md`。

---

## D-16 弹种身份 =（弹药物品 id × 等级），逐发记录

- **背景**（m00001 #7，用户原话）：「确保，每个弹种的每个等级都是独立配置倍率的；当期设计有缺陷，
  如果我想有两个同等级但不同数值的弹药，R 键换弹怎么办」。
- **决策**：战利品/弹道结算的身份键从「等级」升级为「(ammoId, level)」：
  - `bullet/BulletConfig` 的 tier 按 `items` 匹配弹药物品，同一 `level` 允许多条 tier；
    `tierFor(itemId, level)` 精确命中 → 该弹种默认 tier → `byLevel` 兜底。
  - `BulletAmmoNbt` 在弹药 NBT 写 `dn.BulletAmmo`（物品 id）与 `dn.BulletTier`（等级），
    弹夹 `dn.MagAmmo` 与 `dn.MagLevels` 两个平行列表，子弹实体持久化 `dn.BulletAmmo`；
  - R 键轮盘/换弹请求按「弹种 + 等级」选择，不再只按等级。
- **兼容**：旧存档只有 `dn.BulletTier`/`dn.MagLevels`，读取时按 `tierByLevel` 语义兜底，
  不因为缺 `dn.BulletAmmo` 而崩；`tierByLevel` 旧 API 保留。

## D-15 刷兵是搜打撤的子系统，`/dn spawner` 指令与 Web 刷兵页下线

- **背景**（m00001 #5/#8）：刷兵不应是独立系统；战局定义应能配置刷新的世界/时机。
- **决策**：`RaidDefinition.SpawnerSettings`（`spawner_enabled/world/start_seconds/interval_seconds/
  groups/max_alive`）+ `RaidSpawnerSession`/`RaidSpawnerDriver` 驱动；`/dn spawner` 不再挂到根
  （`SpawnerCommand.AVAILABLE=false` 保留类作防御，类文件可后续删除）。
- **保留**：刷兵点/组的数据层（`SpawnerWorldStore`）与标记棒工具——`BombPlantPoints` 等仍依赖它。
- **Web**：刷兵页整页移除，字段合并进「战局·摸金」编辑页。

## D-14 搜打撤 / 爆破的入口、世界规则、大厅全部按系统分开

- **背景**（m00001 #2/#8）：两套玩法共用入口与规则会互相影响。
- **决策**：指令 `/dn raid ...`、`/dn bomb ...` 为根级；`/dn raid world`、`/dn bomb world` 只显示
  本系统相关规则（`WorldFeature.system()` = BOTH/RAID/BOMB，BOTH 两边都显示但只有一份存储）。
- **兼容**：世界规则位图协议不变（按枚举 ordinal，禁止重排枚举）；Web 世界规则页只做展示分组。

## D-13 战局展示名写字面量，不再用翻译键

- **背景**（m00001 #13）：UI 直接显示了配置里的翻译键。W12 起 UI 已按字面量语义渲染，
  W13 把**默认 JSON**也改成字面量（`RaidDefinition/BombDefinition.defaultJson`）。
- **兼容**：旧配置里 `match.*` / `*.name` 形态由 `MatchNames` 回退为 id（不显示原始键）。
- **规则修正**：`AGENTS.md` 原「动态名称必须用翻译键」一条作废——语言键只服务静态内容。

## D-12 InfiniVerse 以纯反射软依赖接入（不编译期依赖）

- **决策**：`compat/infiniverse/InfiniverseBridge` 反射调用（候选类名两套），`match/world/`
  预留 `MatchWorldProvider` 策略：动态维度可用则开局 `prepare` 分配、传送/释放走 provider；
  不可用或用 `world.dynamic_dimensions=false` 时退回固定维度，**不阻断开局**。
- **失败语义**：`prepare` 返回 false/抛异常 → 该局取消启动并日志说明；`release` 异常只 warn。

## D-11 战利品只服务「绑定容器」；旧触发点全部 no-op

- **背景**（m00001 #6）：打任意方块都掉战利品是旧链路残留。
- **决策**：唯一入口 `LootContainerEvents`（右键绑定方块 → `LootService#revealForSearch`）；
  `LootService` 的 container_open/block_break/kill/extract 四个方法 W12 起为 no-op，
  v4 配置不再读 `by_trigger`（只做容错解析 + warn）。绑定是单方块单坐标，不扩散相邻方块。

## D-10 旧版弹甲残留文件：启动时一次性清理

- **背景**（m00001 #9）：老实例里可能残留 `ammo_tiers.json`/`armor_tiers.json`/`rules.json`。
- **决策**：`BallisticConfig` 兼容入口挂 `cleanupLegacyFilesOnce`（`AtomicBoolean`，整进程一次），
  只删标准目录下这三个确切文件名，`deleteIfExists` 后回读校验；**不做 `ammo_*` 通配**
  （代码从未生成过 `ammo_*.json`，`ammo_0` 只是旧 tier id 字符串）。

## D-9 电脑/保险箱方块彻底移除，旧配置与资源一起清理

- **背景**（m00001 #10，用户选择「直接清掉」）：
- **决策**：方块/方块物品/BlockEntity 注册早已删除（W12），W13 删除残留 blockstates/models、
  默认配置模板条目；`PuzzleContainerConfig` 加载时过滤 `deltanexus:computer|safe` 旧条目；
  lang 删除 `block.deltanexus.computer/safe`。**安全箱（safe_box）是另一套正规功能，保留**。

## D-8 迭代期用离线 javac，交付前才跑 gradle

- **背景**：gradle compile/gametest 各 1–2.5 分钟，反复跑浪费；多个代理并行改文件。
- **决策**：`python build/check-javac.py`（javac + Forge/TACZ/Rhino 类路径，EXIT=0 即类型检查通过）
  作为迭代唯一验证；全量 `runGameTestServer` 每轮最多 1 次，Lead 统一跑；代理**禁止**跑 gradle。
- **注意**：javac 通过 ≠ GameTest 通过（注册表/事件/模板问题仍只能靠 GameTest 暴露）。

## D-7 版本号锁定 0.6.0Beta，不加新版本历史行

- **决策**（用户 m00001 明确）：`gradle.properties:34 mod_version` 保持 `0.6.0Beta`；
  文档版本历史不新增版本号，只把 W13 变更并入 0.6.0Beta 段落。

## D-17 子弹身份 = (弹药物品 id, 等级)，逐发记录

- **背景**（m00001 #7，用户澄清）：同等级可以有两种不同数值的弹药，只按等级无法区分 R 键装填。
- **决策**：`BulletConfig.tierFor(itemId, level)` 精确 (物品,等级) → 物品默认等级 → 等级全局表；
  逐发在 NBT 同时记录 `dn.BulletTier`（等级）与 `dn.BulletAmmo`（物品 id）；
  弹匣 `dn.MagLevels`/`dn.MagAmmo` 并行列表（读取端按两者最大长度对齐，旧存档缺 id 补空串回落按等级）；
  保留全部旧按等级 API（`tierByLevel`、`AmmoSlot(int,int,int)`、`planReload(slots,need,level)`）兼容。
- **理由**：旧存档与旧配置零迁移成本；新配置可自由组合倍率。

## D-18 新测试类必须两处结构模板 + 在 DeltaNexus 注册

- **背景**：W12 写了 `RaidSpawnerTests` 等 4 个测试类但只在 `RaidMatchTests` 里转发注册；个别类只写未注册。
- **决策**：新测试类在 `DeltaNexus` 构造器测试注册块显式 `XxxTests.register()`；
  并在 `src/main/resources/data/deltanexus/structures/<类名小写>.empty.snbt`
  与 `run/gameteststructures/<类名小写>.empty.snbt` 各放一份结构模板，否则 GameTestServer 启动即崩。
- **证据**：376 用例全绿日志 `build/w13-gametest5.log`。

## D-19 GameTest 假玩家用 setPos，不用 moveTo

- **背景**：`loot_container_menu_removed_cancels_session` 在假玩家上 `moveTo` → 走
  `ServerGamePacketListenerImpl.resetPosition`，连接为 null → NPE。
- **决策**：GameTest 里改坐标统一 `player.setPos(x,y,z)`（只改实体坐标，不触发连接同步）。

## D-20 撤离点拉杆/按钮 = 永久机关（A1）

- **背景**（m01425 用户原话）：「撤离点的拉杆不只是拉杆，按钮也行」；审计发现
  `ExtractService.openLevers(...)` 全仓无调用方 → `mode=lever` 的撤离点永远无法撤离（P0 功能缺口）。
- **决策**：新增 `extract/ExtractLeverService`（服务端 `PlayerInteractEvent.RightClickBlock`，
  仅 `LeverBlock`/`ButtonBlock`）+ `extract/ExtractLeverProgress`（纯逻辑去重计数）。
  点位来源复用刷兵点位组（`spawners.json`/`pointgroups.json`），与撤离点同维度、半径容差内匹配。
  **语义**：同一撤离点同一点位只计一次；`need_all` 或 `need_count` 达标即永久 `openLevers`
  （用户拍板「关回去不回退」）；战局 ENDED / 强制 stop / 同名重启时 `clearLeversForRaid` 清理。
- **理由**：复用既有点位数据层零新配置；纯逻辑部分可在 GameTest 直接验证。

## D-21 热重载唯一实现 = DnReloadService.reloadAll（A4）

- **背景**：审计 A02：`/dn reload`、Web 顶栏「重载配置」、Web 保存后单模块重载三套实现，
  Web 顶栏比指令少 9 个模块（GlobalLore/Gear/WorldRule 下发/MatchGlobal/ItemValue/Extract/invalidateTradeCache/
  PuzzleContainer/LoreRule），管理员「重载成功但不生效」。
- **决策**：新增 `server/DnReloadService.reloadAll(MinecraftServer)`，三处入口全部复用；
  Web 模块重载 `all`/空/未知也走它。返回 `Result(recipes,maxLevel,workbenches,rowsExpanded)` 供回执。

## D-22 撤离点 display_name 用字面量（A3）

- **背景**：`ExtractPoint` 缺省 `match.extract.<id>`、`toJson` 写键名、HUD 用 `Component.translatable`，
  与 W13 战局名字面量决策（D-13）不一致（m01425 中英混合/怪）。
- **决策**：`ExtractNames.resolve(configured, id)` 统一解析：空白或旧键 → id，其它原样；
  构造时即落字面量、`defaultJson`/`toJson` 写字面量；Web 撤离点页标签改「直接写玩家可见文本」、默认值 = id。

## D-23 按键默认全部不绑定（除 R）（B3）

- **决策**（用户拍板）：`KeyBindings` 里除 `ROTATE_ITEM`/`BULLET_RELOAD`（均为 R）外全部
  `InputConstants.UNKNOWN`，包括大厅（原 M）与切换子弹（原左 Alt）；所有「按 X 打开」文案同步为
  「默认未绑定，可在按键设置里配置」。
- **理由**：避免与其它模组冲键，也避免「提示有键但实际没绑」的旧文档错误。

## D-24 标记棒：保留 9 根 id，创造页分「物品/工具」两页 + 独立 tooltip（B5）

- **决策**（用户选方案 A）：9 根标记棒物品 id 不变；创造模式新增 `deltanexus:tools` 页放 9 根棒，
  原 `deltanexus:items` 页移除标记棒只放其它物品；每根棒 tooltip 显示用途 + 当前状态（全部走语言键）。

## D-25 Web 编辑器默认只监听本机

- **背景**：审计 A03：默认 `0.0.0.0:21003` + `enabled=true`，令牌只存内存、无限速/审计日志。
- **决策**：`WebConfig.DEFAULT_HOST` 改 `127.0.0.1`；监听非回环地址时启动日志 WARN 提示风险。
  需要局域网/公网访问时由管理员显式改 `host` 并配置令牌。

## D-26 三个重载入口统一到 DnReloadService.reloadAll（A4）

- **背景**：审计 A02：`/dn reload`、Web 顶栏重载、Web 保存模块重载三套实现，Web 少 9 项（GlobalLore/Gear/WorldRule 下发/ItemValue/Extract 缓存/Trade 缓存/PuzzleContainer/Lore 规则），且都不含 BulletConfig/MagazineConfig。
- **决策**：新增 `server/DnReloadService.reloadAll()` 作为唯一实现，三处入口全部委托；以后新增配置模块只改这一处。
- **验证**：`build/w14-smoke/run-smoke.py` 169 条指令树断言通过（含 `/dn reload` 权限与 help）。

## D-27 Web 默认关闭 + 权限配置自愈（A3/权限 P1）

- **背景**：审计 A03（默认 enabled=true/0.0.0.0、无失败限速/审计日志）；审计 P1：`permissions.json` 缺 `default_gear/default_match_play/default_match_admin` 且不自愈。
- **决策**：`WebConfig.DEFAULT_ENABLED=false`、默认只监听 `127.0.0.1`（已有配置不动，监听非回环地址启动 WARN）；`PermissionManager.reload()` 发现缺默认项即按工厂默认补全 `saveNow()` 写回。
- **验证**：GameTest 全绿（378）；`permissions.json` 首次加载会补全 8 类默认项。

## D-28 UI 前置库 = ModularUI 3.3.1，软依赖，compileOnly 用 -dev.jar（W16）

- **背景**：用户 m00001 要求「引入 UI 框架前置库用于更好的开发 UI，并为后续的配置游戏内可视化做准备」。逐个实测候选：
  Cloth Config（LGPL-3.0，但本质是「配置屏生成器」不是通用 UI 框架）、ConfigUI、MidnightLib（均需额外前置或功能面窄）；
  **ModularUI 3.3.1**（LGPL-3.0，Forge 1.20.1 原生、硬依赖只有 forge/minecraft，可选依赖 jei/emi/rei/curios 全 `mandatory=false`）→ 选定。
- **决策**：`compileOnly files(libs/modularui-mc1.20.1-3.3.1-dev.jar)` + `mods.toml` 可选依赖（`mandatory=false` / `[3.0,)` / `ordering=AFTER` / `side=CLIENT`）。
  **必须用 `-dev.jar`**：项目 `mapping_channel=official`，生产 jar 里 `ModularScreen` 的渲染方法是 SRG 名 `m_88315_(GuiGraphics,int,int,float)`，用它编译任何 `extends CustomModularScreen` 的子类都会因「未实现 `render(GuiGraphics,int,int,float)`」失败。
- **为什么软依赖**：库是 LGPL-3.0 且体积大，打包进本模组 jar 会带来许可与体积负担；玩家/服主自己放进 `mods/` 即可。
  因此采用**分层隔离**：`ModularUIRuntime`（零 `brachy.*` 引用，负责 `ModList.isLoaded` 探测与兜底）+ `ModularUIBridge`（唯一引用库类型，只做转发）。
  未装库时 Bridge 永不类加载 → 不会 `NoClassDefFoundError`。
- **代价**：`libs/` 被 `.gitignore` 忽略，换机后需手动放回 jar；`build/check-javac.py` 的 extra classpath 也要同步这一条。

## D-29 游戏内配置页入口 `/dn config world`，改开关走 C2S 回写 + 乐观更新（W16）

- **背景**：用户要求「为后续的配置游戏内可视化做准备」，本轮只做一个示范页证明链路可用。
- **决策 1（入口）**：新开 `/dn config` 根（客户端指令，`client/config/ClientConfigCommand`），首个子页 `world`；以后战局/撤离点/战利品等配置页并列挂在同一根下。**不新增键位**（W14 约定：除 R 外默认全部不绑定）。
- **决策 2（范围）**：本轮页面**只放 16 个世界功能开关**，不做「恢复本维度默认」按钮（重置继续用 `/dn world reset <维度>`）。
- **决策 3（回写）**：新增 C2S `C2SSetWorldRulePacket(dimensionId, featureId, enabled)`，服务端校验「玩家功能开关 + OP2 + 合法 feature id + 非空维度」后走既有四步 `WorldRuleConfig.setDimension → save() → WorldRuleService.invalidate() → sendToAll()`；协议升 `dn6`。
  界面侧先做**乐观更新**（改 `ClientWorldRuleState` 位图）再发包，避免等一个 RTT 才变色；服务端拒绝时以服务端下一次下发为准。
- **决策 4（顺序）**：16 个开关按 `WorldFeature.valuesCopy()` 枚举序列出——枚举序 = `S2CWorldRulesPacket` 位图位序，**禁止重排**。
- **决策 5（文案）**：界面文案全走语言键；16 个功能名**复用既有** `gui.dn.tool.feature.<id>`（标记棒 tooltip 已用），不新增重复键。
- **未做**：旧界面迁移、其它配置页、重置按钮、键位。

## D-30 游戏内配置页配色统一到仓库色系，主题用 Java 侧注册（W17）

- **背景**：用户 m01452「有点太丑了吧，可以与当前仓库色系统一吗」——W16 页面能用，但用的是 ModularUI 默认主题（原版灰按钮），与项目仓库 / 背包 / 交易行那套「半透明深色战术面板 + 立体边 + 金色强调」完全不搭。
- **决策 1（注册方式）**：用 **Java 侧** `IThemeApi.get().registerTheme("dn", json)`，不用资源包 JSON。理由：颜色可以直接引用 `DnUiTheme` 常量（单一事实源），改色板时配置页自动跟着变；JSON 只能写字面色号，要两处同步。
- **决策 2（父主题）**：`DEFAULT`（库绝对兜底），**不用 `vanilla`**——`vanilla` 会带回原版九宫格贴图，与项目「纯色矩形 + 1px 边」的画法冲突。
- **决策 3（登记时机）**：`FMLCommonSetupEvent`（`ClientSetup.java:39-42`）。理由：Forge 的 `ClientModLoader#onResourceReload` 把 mod 加载拆成两半，`loadMods`（含 CommonSetup）在 `stage.wait` 之前、`finishMods`（含 ClientSetup）在之后，而 `ThemeManager#apply` 也在屏障之后——放 ClientSetup 就可能晚于 apply，主题第一次重载丢一次（要等 `/mui reload_themes` 才回来）。`ThemeManager` 每次重载只清**已解析**主题、不清 Java 侧 `defaultThemes`，所以早登记一次永久有效。
- **决策 4（hover 成对）**：`panel` / `toggleButton` / `scrollbar` 三个 widget 主题都写常规态 + `:hover`。理由：`ThemeManager.ThemeJson#parse` 在「有常规态无悬停态」时把 hover 的 `background` 标成 `"none"`（`ThemeManager.java:385`），而 `Widget#getThemeBackground`（`Widget.java:311-320`）在悬停时遇到 `NONE` 会回退到常规态背景——结果是悬停没有视觉反馈（不是消失）。对只靠背景显形的开关来说，这等于「点不到」。
- **决策 5（开关背景显式传）**：界面调 `DnModularTheme.toggleBackground(on)` / `toggleHoverBackground(on)`。理由：`ToggleButton.background(boolean, IDrawable)` 会 `disableThemeBackground(true)` 并写 state 背景，`AbstractCycleButtonWidget#getCurrentBackground` 优先返回 state 背景 → 主题里的 `toggleButton` 永远不生效。
- **决策 6（面板不透明度）**：面板底用 `DnUiTheme.PANEL_BACKGROUND` 的 RGB，alpha 由 `0x65` 抬到 `0xF0`。理由：世界浮窗用半透明底会透出世界太花；只抬透明度，RGB 不变，仍属同一色板。
- **代价**：主题是纯客户端渲染，GameTest 无法覆盖（基线仍 384）；配色是否「好看」只能人眼判定。

## D-31 ModularUI 由可选软依赖改为必需前置（mandatory=true, side=CLIENT）（W18）

- **背景**：W16 把 ModularUI 接成可选软依赖（`mandatory=false`、`[3.0,)`、`side=CLIENT`），未装库时静默降级。用户 m02470「把 modularui 做成必需前置吧」——理由是不希望玩家在缺库时看到「配置页不可用」这种半残状态，前置库就该是前置库。
- **决策 1（`mandatory=true`）**：`src/main/resources/META-INF/mods.toml:99-104` 改 `mandatory=true`，`versionRange="[3.3,)"`，`ordering="AFTER"` 保持。
- **决策 2（`side="CLIENT"` 而非 `BOTH`）**：本模组**服务端从不加载任何 `brachy.*` 类型**（`ModularUIRuntime` 零库引用、`ModularUIBridge` 只在客户端探测通过后被调用），专用服务端与 `runGameTestServer` 完全不需要装库。写 `BOTH` 会让服主被迫为纯客户端 UI 装一个客户端库，属于把代价错配。
- **决策 3（版本收紧到 `[3.3,)`）**：编译口径是 3.3.1，`DnModularTheme` 用到 `IThemeApi.registerTheme(String, JsonBuilder)`（3.3 才保证）。放宽到 `[3.0,)` 会让装低版本的玩家在客户端启动期炸在类加载（缺方法），而不是拿到一条清晰的「版本太低」提示。
- **决策 4（探测与兜底保留）**：`ModularUIRuntime` 的 `ModList.isLoaded` 探测、`msg.dn.config.modularui_missing` 文案、分层（Runtime 零 `brachy.*` / Bridge 唯一引用库）全部**不许删**。原因：mandatory 只在**启动期**兜底，服务端 / GameTestServer / 库被强制跳过这类环境仍必须安全空操作而不是崩；且 `WorldRuleTests.worldrule_config_ui_degrades_without_modularui` 依赖这条路径。
- **代价**：客户端缺库从「照常玩、配置页提示」变成「直接启动失败」。这是用户明确要求的方向，写进 `README.md` 的依赖说明与第三方组件段。

## D-32 勾选框「填充色 = 边框色」事故：开态改暗金底 + 金框（W18）

- **背景**：W17 主题里 `toggleBackground(true)` 返回 `IDrawable.of(fill(HOVER_BORDER), frame(HOVER_BORDER))`——填充与边框同为金色 `0xFFE3B653`。12px 方块在 `/dn config world` 里竖排 16 行，多开几个就连成一整片黄色方块，用户 m02470 反馈「连着一片黄色方块」，既数不清开了几个，也丢掉了「金色 = 开」的可辨识度。
- **决策 1（开态分离填充与边框）**：`TOGGLE_ON_BG = 0xFF3A2F14`（暗金褐填充）+ `TOGGLE_ON_EDGE = DnUiTheme.HOVER_BORDER`（金色 1px 框）。关态维持既有 `TOGGLE_OFF_BG` / `TOGGLE_OFF_EDGE`。
- **决策 2（悬停同样保持分离）**：`toggleHoverBackground(true)` 返回 `IDrawable.of(fill(TOGGLE_ON_HOVER_BG), frame(DnUiTheme.HOVER_BORDER))`，`TOGGLE_ON_HOVER_BG = 0xFF4E3F1B`——只把填充提亮一档，边框保持金色；否则悬停又退回整块金。
- **决策 3（固化成约束而非只改代码）**：写进 `AGENTS.md` §3 第 15 条「勾选框边框色必须与填充色不同」，并明确「改色时必须断言 `TOGGLE_ON_BG != TOGGLE_ON_EDGE`，任何填充 = 边框的开关样式都算回归」。
- **为什么不能加 GameTest**：配色是纯客户端渲染（`ThemeManager` + `GuiGraphics`），`runGameTestServer` 无渲染上下文，断言不到像素。可自动化的只有常量关系，故用文档约束兜住（基线仍 384）。
- **代价**：暗金底比纯金底的「开」信号弱一些，靠金色边框承担识别；这是可数性（能数清开了几个）优先于单块醒目度的取舍。
