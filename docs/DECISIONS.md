# 决策记录（ADR）

> 排序说明：**D-16 → D-7 是倒序**（早期归档时留下的），**D-17 之后全部是正序**（新的在下）。编号 D-1～D-6 与 D-39 在早期归档时删除，不再回填。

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
- **理由**：旧存档与旧配置零迁移成本；新配置可自由组合倍率。
- **注**：本条原先写了两次（D-16 与 D-17，内容逐字重复），2026-11-16 文档收敛时合并为一条，D-17 编号作废。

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
- **决策**：唯一入口 `LootContainerEvents`（右键绑定方块 → `LootService#prepareForContainer`，W21 起；旧名 `revealForSearch` 仅为兼容保留）；
  `LootService` 的 container_open/block_break/kill/extract 四个方法 W12 起为 no-op，
  v4 配置不再读 `by_trigger`（只做容错解析 + warn）。绑定是单方块单坐标，不扩散相邻方块。

## D-10 旧版弹甲残留文件：启动时一次性清理

> ⚠️ **已作废（2026-11-16 文档收敛时核实）**：`cleanupLegacyFilesOnce` 全仓零命中——W19 已度除该函数，旧文件（`ammo_tiers.json` / `armor_tiers.json` / `rules.json`）**不再被删除也不再被读取**，按「大胆切割」原则直接不管。原文保留仅供追溯。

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
- **验证**：`build/w14-smoke/run-smoke.py` 169 条指令树断言通过（含 `/dn reload` 权限与 help）。
- **注**：本条原先写了两次（D-21 与 D-26，同一决策），2026-11-16 文档收敛时合并为一条，D-26 编号作废。

## D-22 撤离点 display_name 用字面量（A3）

- **背景**：`ExtractPoint` 缺省 `match.extract.<id>`、`toJson` 写键名、HUD 用 `Component.translatable`，
  与 W13 战局名字面量决策（D-13）不一致（m01425 中英混合/怪）。
- **决策**：`ExtractNames.resolve(configured, id)` 统一解析：空白或旧键 → id，其它原样；
  构造时即落字面量、`defaultJson`/`toJson` 写字面量；Web 撤离点页标签改「直接写玩家可见文本」、默认值 = id。

## D-23 按键默认全部不绑定（除 R）（B3）

> ⚠️ **已被 D-47 取代（B8）**：`KeyBindings` 新增 `OPEN_TERMINAL` **默认 P**（主入口终端），`OPEN_MATCH_LOBBY` 也有默认键。「默认全部不绑定」的前提已不成立；但「避免与其它模组冲键」的理由仍适用（冲键仍会在启动时 WARN）。

- **决策**（用户拍板）：`KeyBindings` 里除 `ROTATE_ITEM`/`BULLET_RELOAD`（均为 R）外全部
  `InputConstants.UNKNOWN`，包括大厅（原 M）与切换子弹（原左 Alt）；所有「按 X 打开」文案同步为
  「默认未绑定，可在按键设置里配置」。
- **理由**：避免与其它模组冲键，也避免「提示有键但实际没绑」的旧文档错误。

## D-24 标记棒：保留 9 根 id，创造页分「物品/工具」两页 + 独立 tooltip（B5）

> ⚠️ **「两页」部分已被 D-51 取代（B10c）**：`ModCreativeTabs` 删掉了 `TOOLS` 页，9 根棒并入 `items` 页，合并为单页**「三角联结：辅助工具」**。「9 根 id 不变」与「每根棒有 tooltip」两条仍然成立。

- **决策**（用户选方案 A）：9 根标记棒物品 id 不变；创造模式新增 `deltanexus:tools` 页放 9 根棒，
  原 `deltanexus:items` 页移除标记棒只放其它物品；每根棒 tooltip 显示用途 + 当前状态（全部走语言键）。

## D-25 Web 编辑器默认只监听本机

- **背景**：审计 A03：默认 `0.0.0.0:21003` + `enabled=true`，令牌只存内存、无限速/审计日志。
- **决策**：`WebConfig.DEFAULT_HOST` 改 `127.0.0.1`；监听非回环地址时启动日志 WARN 提示风险。
  需要局域网/公网访问时由管理员显式改 `host` 并配置令牌。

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

## D-33 战利品绑定改为方块实体 capability，废弃 SavedData（B1）

- **背景**：W9 起绑定关系存世界存档级 `SavedData`（`loot/LootLinkData`，落盘 `deltanexus_loot_links.dat`）。用户 `dn-map-清单 (3).md` 明确要求「使用 nbt 等方式，使克隆方块或是世界后绑定仍然生效」——世界级表在**克隆方块 / 结构方块复制粘贴 / 搬世界**时完全不跟随，是原稿三大偏差之一。
- **决策 1（挂方块实体 capability，不新建方块）**：`api/ILootBinding`（`extends ICapabilitySerializable<CompoundTag>`）+ `loot/LootBindingCapability` 用 `AttachCapabilitiesEvent<BlockEntity>` 挂 `deltanexus:loot_binding`。数据由 `BlockEntity.saveAdditional` 自动写进 `ForgeCaps`、`load` 自动读回，**零手写存盘钩子**，克隆/搬世界/复制粘贴天然生效，外观仍是原方块、零模型代码。
- **决策 2（`serializeNBT()` 绝不返回 null）**：`CapabilityDispatcher.serializeNBT()` 会对每个 provider 调 `CompoundTag.put(name, provider.serializeNBT())`，而 `CompoundTag.put(String, Tag)` 传 null 抛 `IllegalArgumentException`。因此无绑定数据时必须返回**空 `CompoundTag`**。
- **决策 3（只允许带方块实体的方块）**：`LootBinding.isBindableState(state) = state.hasBlockEntity()`。capability 只能挂在 BlockEntity 上，非 BE 方块（石头/泥土/玻璃）无处存数据。这是能力边界，不是遗漏。
- **决策 4（旧 `.dat` 直接废弃）**：`LootLinkData` 类整体删除，`deltanexus_loot_links.dat` 不读不写。用户拍板「直接废弃」。**代价**：旧存档绑定全部失效，需管理员重绑——已写进 `docs/STATUS.md` §5 与 `docs/0.6.0REBUILD-PLAN.md` 风险 R1。
- **决策 5（删 `links()` / `linkCount()`）**：全维度枚举已加载方块实体需要 `ChunkMap.getChunks()`，它是 `protected`，不可调用。因此门面不再提供全维度聚合查询，诊断改走 `/dn loot info <pos>`。
- **决策 6（`open_mode` 与表 id 同存一个 capability）**：`LootOpenMode.DIRECT/LOCK/DECRYPT` 写进同一 provider（NBT 键 `table` / `open_mode` / `generated`），解绑（`setTableId("")`）时一并复位，避免「解绑了还留着锁」的半状态。
- **决策 7（解谜复用既有链路，客户端零改动）**：`open_mode=lock` → `PuzzleSessionService.openForLoot(..., PuzzleKind.SAFE_LOCK, ...)`；`decrypt` → `COMPUTER_DECRYPT`。客户端 `ClientPuzzleScreens` / `SafeLockScreen` / `ComputerDecryptScreen` 原样可用，等于把 W12 起断链的死代码接回生产链路。
- **决策 8（解对后必须调 `openLootMenu`，不能调 `openBoundContainer`）**：`openBoundContainer` 会按 `open_mode` 重新下发挑战 → 解对后无限重发，玩家永远进不了容器。`solveForLoot` 走 `LootContainerEvents.openLootMenu`（直接开菜单 + `registerSearch`）。这是实现期自查发现的死循环，已固化为代码注释。
- **决策 9（验收修复轮 m00976 的三处补充）**：①**绑定动作必须写在 `RightClickBlock` 事件里**——`javap` 确认原版 `ServerPlayerGameMode#useItemOn` 的顺序是 `RightClickBlock(41)` → `onItemUseFirst(128)` → `BlockState#use(259，箱子在此 openMenu)` → `useOn(349)`；绑定原本在 `useOn`（第 4 步）必然被箱子抢占，现在提前到第 1 步，成功时 `setCanceled(true)` + `setCancellationResult`。物品侧的 `onItemUseFirst`/`useOn` 因此只做客户端消费，不再重复处理（否则「不可绑定的方块」会提示两次）。②**揭示出的物品必须服务端留存 + 客户端重绘**（**⚠ W21 已被 D-36 推翻**：物品现在真实留在服务端容器的 `SimpleContainer` 里，不靠「快照 + 补发」；「必须由服务端持有、不能只在客户端内存里」这条原则仍然成立）——`S2CLootRevealPacket` 原本只把物品塞进客户端 `ClientLootSearchState`，而 `drawSearchOverlay` 对已揭示格 `continue`，等于永远看不到物品；现在客户端画物品、服务端 `LootSearchService.REVEALED_ITEMS` 存快照并在 `openLootMenu` 时 `replayReveals` 补发（关界面会 `clear()` 本地缓存，不补发就会「重开又全空」）。③**表 id 参数必须挂 `suggests`**——`LootConfig.tableIds()` 现成，挂到 `loot bind` / `loot binder` / `loot table info` 三处。
- **验证**：`check-javac` `FILES=433 EXIT=0`；全量 GameTest `All 390 required tests passed :)`（基线 384 → 390）；lang 883/883；jar 3,658,312 B，`LootLinkData.class` 已不在包内。

## D-34 W19 七条反馈：彻底切割旧版、表级三字段、搜空冷却、游戏内第二配置页（2026-11-02）

- **背景**：用户 m01413 给出七条反馈——①「web编辑器重启后不要自动启动」②「游戏内的配置入口呢？我不是说了游戏内配置人口要和web，指令提供的基本相同吗？」③「W1~W18旧版本的东西可不要，因为没有发布，大胆切割」④「我要的可以绑定/配置模式的东西呢？怎么指令也没有了」⑤「还是没有刷新表的内容，像插件一样来个冷却间隔与提示，还有容器标题是图一，要改成可配置的东西」⑥「图二描述的过于长了」。
- **决策 1（Web 的 `enabled` 字段整体删除，而不是默认改 false）**：只把默认值改 false 会留下「配置里写着 true 却因为重启不生效」的半状态，服主改 `enabled: true` 后仍然不会自动启动、只会更困惑。因此 `WebConfig` 删掉整个字段与访问器，配置里残留 `enabled:` 只打一条废弃提示；`/dn web on` 只对本次进程生效、不写盘。**代价**：重启后必须手动开一次，这是用户要的行为。
- **决策 2（W1–W18 遗留一次删干净，不保留兼容层）**：0.6.0 未发布，用户拍板「大胆切割」，因此六类遗留全部删除：`LootTrigger` 枚举与 Web `by_trigger` 校验、`LootService` 四个 `@Deprecated` 空壳及全部调用点、`BallisticConfig.cleanupLegacyFilesOnce`（连带不再删 `ammo_tiers.json` / `armor_tiers.json` / `rules.json`）、`PuzzleContainerBlockEntity` + `PuzzleContainerMenu` + `PuzzleContainerScreen` + `PUZZLE_CONTAINER_MENU` 别名、v1/v2/v3 结构迁移、Web 高级折叠区。**代价**：老存档里 v3 战利品配置里的 `by_trigger` / `loot_conditions` 会被 `version != 4` 的重写路径直接丢弃（不再原样保留）；`BallisticConfig` 退化为空壳但方法签名保留（`BallisticTests.legacyTierFilesNoLongerWritten` 依赖这些签名）。
- **决策 3（表级三字段写进 `LootTable` record，`toJson` 只写非默认值）**：`display_name`（容器标题字面量）/ `reset_seconds`（搜空冷却秒数）/ `global`（冷却与已搜格是否全服共享）。三个字段都不配时**文件与旧 v4 文件字节等价**——这样「不想要新功能的人」升级后配置零 diff，也避免默认值污染 Web 端 diff。`reset_seconds` 上限 `MAX_RESET_SECONDS = 86_400` 是防呆（填 999999 等于永久空容器，应显式写 0 或极大值由管理员自己判断）。
- **决策 4（容器标题写字面量，不写翻译键）**：沿用 AGENTS §3 第 7 条「动态名称直接写用户可读字面量」。`LootContainerMenu.titleFor(tableId)` 三级回落：表级 `display_name` → `container.deltanexus.loot`（战利品容器）→ **绝不显示裸 id 或裸键**（原 bug 就是 `container.deltanexus.loot` 这个键在 zh/en 里都不存在，界面直接显示裸键，见用户截图 m01409）。
- **决策 5（冷却状态放内存 `COOLDOWN_UNTIL`，不落盘）**：与 `SEARCHED` / `PAUSED`（W21 起替换 `REVEALED_ITEMS`）同一层。理由：搜刮进度本来就是「战局内」的临时状态，重启服务器重置冷却对玩家无害（且比「重启后容器永远打不开」好得多）；落盘要按 `saves/<世界>/deltanexus/` 起一套新存储（`SpawnerWorldStore` 范式），收益不抵成本。**`global=true` 时冷却键是 `containerId`，`false` 时是 `containerId|playerId`**，与已搜格的共享范围一致——不能出现「冷却全服共享但已搜格各人独立」这种半共享状态。
- **决策 6（`openmode` 不做新功能，只补可发现性）**：命令本体 B1 就在（`LootCommand.java:140-165`），用户说「指令也没有了」实际是 help 没列 + Tab 补全缺 + Web 没有。因此只补：`msg.dn.help.loot` 加 `openmode`/`reset` 两行、`/dn loot info` 打 `cooldown`/`reset_seconds`/`global`/`display_name` 四行、`mode` 参数补全 `direct|lock|decrypt`。**没有为了「让用户看见」而把命令挪位置或改语义**。
- **决策 7（游戏内配置页用「先请求后开界面」，不在 `buildUI` 里查数据）**：`CustomModularScreen.buildUI` 由父构造器调用一次，此时拿不到服务端数据，只能在空壳和阻塞网络之间选。因此流程是 `C2SLootConfigRequestPacket` → `S2CLootTablesPacket` → `ClientLootConfigState` → `ClientConfigCommand.tick()` 在 2 秒内等包到达再开界面；**权限不足也回空清单**（不回包会让界面永远打不开，比「打开后提示无权限」更糟）。
- **决策 8（游戏内页只能改表级字段，条目编辑留在 Web）**：`loot_list` 的条目/集合编辑器在 Web 已有完整实现，游戏内再做一套等于双倍维护成本且 ModularUI 的树形编辑体验差。因此游戏内页只读展示 `entryCount`，改条目仍走 Web。`LootConfig.updateTableFields` 也因此**不新建表**（新建走 Web）。**⚠ 本决策已被 W19 UI 重做推翻**（用户 m03567「编辑表项也加上」）：游戏内现已支持条目树增删改（见 `docs/STATUS.md` §3c 与 D-35 之后的记录）；仍成立的只有「游戏内页不新建表」。
- **决策 9（写盘失败必须回滚内存态）**：`updateTableFields` 先换内存 map 再 `writeRootLocked()`，失败时把旧 map 放回去并返回 false。否则会出现「界面显示已改、重启后变回去」的静默丢改动——`JsonConfigWriter` 吞 `IOException`，不回滚就完全无声。
- **决策 10（分层铁律在新增第二页时仍然成立）**：`ModularUIRuntime` 新增 `openLootConfig()` 时，把两处 javadoc 里的 `brachy.*` 字样改成「ModularUI 的类」/「ModularUI 类型」，`grep -c "brachy\."` 必须保持 0；库类型只出现在 `ModularUIBridge`（3 处）与被它打开的 Screen 里。这条不是洁癖：未装库的服务端/GameTest 环境里 `ModularUIRuntime` 会被类加载，一旦它引用库类型就会 `NoClassDefFoundError`。
- **验证**：`check-javac` `FILES=439 EXIT=0`；全量 GameTest `All 398 required tests passed :)`（基线 397 → 398）；lang `942/942` PASS；`node --check` 通过（内联脚本 208,272 字符）；jar `3,707,595 B`，抽查含 `LootTreeEdit.class` / `LootConfigScreen$EditDraft.class` / 三个条目编辑网络包；`ModularUIRuntime` 内 `brachy.` 计数 = 0。

## D-35 战利品容器三问：覆盖层门控、维度键、reset 四种形态（W20，2026-11-03）

- **背景**：用户 m04977 三条反馈——①「打开战利品容器没有东西」②「reset 提示没有搜刮记录」③「reset 除了【指标】【维度】还要【角1】【角2】【维度】与【维度】这两种方式」。
- **决策 1（「容器空」是覆盖层门控问题，不是数据问题）**：`DnContainerScreen.render` 原本 `if (!containerMode() || !ClientLootSearchState.hasAny()) return;`。新开容器时服务端只 `replayReveals` 补发**已揭示**格，无历史即 0 包 → `hasAny()` 恒 false → 整块搜索覆盖层不画。玩家看到 54 个空槽位、没有「可以搜」的任何提示，自然判定「容器里没东西」。**修法：去掉 `hasAny()` 门，只判 `containerMode()`**。`drawSearchOverlay` 已能表达全空态（暗底 + `EDGE_DARK` 描边 + 进度条 0 + `gui.dn.loot.hint`）。~~**不改成「槽位里塞占位物品」**：战利品容器槽位本来就是 `SimpleContainer(54)` 空占位（物品只在搜出时直接进玩家背包），塞占位物会污染「空 = 还没搜」的语义。~~ **⚠ 本决策已被 D-36（W21）推翻**：用户 m05640 要求照 PhatLoots 手感，现在槽位**就是**占位物 + 真物品，容器成为真实内容源。此条只保留历史记录。
- **决策 2（`POSITION_IDS` 键必须带维度）**：原为 `Map<BlockPos, UUID>`，跨维度同坐标共用同一 UUID —— 在一个维度 reset 会清掉另一个维度的记录，且 `cooldownRemainingAt` 会读到别的维度的冷却。改为 `Map<PositionKey, UUID>`，`PositionKey = record(ResourceLocation dimension, BlockPos pos)`，维度取 `level.dimension().location()`。**没有改成 `Map<String, UUID>` 拼字符串键**：record 自带 `equals`/`hashCode`，且能在编译期避免「维度与坐标拼错位置」。
- **决策 3（`resetContainerAt` / `cooldownRemainingAt` 改收 `Level`）**：只收 `BlockPos` 无法区分维度。`LootCommand.resetAt` 原来收了 `level` 却完全没用（`world` 参数对清空范围毫无影响，是隐形 bug），现在真正传给服务层。
- **决策 4（reset 四种形态，用 Brigadier 同名不同型共存）**：`reset` / `reset <pos> [world]` / `reset <pos> <pos2> [world]` / `reset <world>`。`pos`（`BlockPosArgument`）与 `world`（`DimensionArgument`）在同一个节点下同名但类型不重叠，Brigadier 靠解析器区分，不会冲突。**没有引入 `区域`/`box` 之类的显式子命令**：用户原话就是「角1 角2 维度」，直接映射到参数形态最贴近他的用法。
- **决策 5（盒归一必须手写 `Math.min`/`Math.max`）**：`javap` 核实 1.20.1 的 `net.minecraft.core.BlockPos` **没有 `min`/`max`**（只有 `betweenClosed` / `betweenClosedStream` / `randomBetweenClosed`）。因此逐轴算 `minX/minY/minZ/maxX/maxY/maxZ` 再 `inside(...)` 判定（含边界）。**角点顺序任意**，用户点两个对角不需要想哪个是 min。
- **决策 6（批量结果用 `ResetReport(int containers, int removed)`）**：单点形态返回「被清的记录条数」（保持 W19 语义与 lang 文案不变）；盒/维度形态返回「命中容器数 + 记录条数」两个数，让回执能说清「清了几个容器、共几条记录」。`isEmpty()` = 两者皆 0，供命令层判「本来就没有记录」。
- **决策 7（只清「登记过」的容器，不扫世界）**：`POSITION_IDS` 只在该容器被**打开过**时登记。因此「从没被打开过的方块」reset 必然 0 条 —— 这不是缺陷：搜刮记录本身只可能存在于被打开过的容器上，扫世界找方块既慢又无意义。用户 m04977 的「reset 提示没有搜刮记录」根因是**维度键缺失导致的查不到**，而不是「没扫世界」。
- **决策 8（测试必须装带 `reset_seconds` 的配置）**：`cooldownRemainingAt` 在 `table == null || !table.resets()` 时恒返回 0L。若用例用普通配置，「reset 前应有冷却」的断言必然失败、「reset 后无冷却」的断言则恒真而假绿。因此新增 `RESET_CONFIG_JSON`（`search` 表带 `reset_seconds: 60` + `global: true`）。
- **验证**：`python build/check-javac.py` `FILES=439 EXIT=0`；全量 GameTest `All 398 required tests passed :)`（`run/logs/latest.log:213`，2026-11-03 23:22，基线 397 → 398，新增 `LootServiceTests.loot_reset_single_box_and_dimension`）；lang `942/942` PASS；jar `3,707,595 B`（1439 条目）。
## D-36 搜刮改成「开箱自动逐格揭开」（W21，2026-11-04）

- **背景**：用户 m05640 原话「搜刮我不是要这种，要和插件的效果一样」——现有实现是「按住左键 0.1 秒 + 进度条 + 搜到即进背包」，用户要的是 `REF-PHATLOOTS.md` 里那套手感。三问澄清：① 开箱即自动逐格揭开（无长按、无进度条）② 物品留在容器槽里玩家自己拿 ③ 单格时长按物品稀有度，在 grid 的物品类 `class` 里加属性。
- **决策 1（容器变成真实内容源，不再是空占位）**：`LootContainerMenu` 的 54 格改由服务端 `SimpleContainer` 真实持有，`beginLoot` 铺占位物、`tick` 换真物品。**推翻了 D-35 决策 1 里「不改成槽位里塞占位物品」那一条**（当时理由「塞占位物会污染空=还没搜的语义」，但用户明确要求照插件，占位物本身就是「还没搜」的正确表达）。不改用「客户端内存里画物品」——物品必须在服务端容器里，否则拿不走也存不住。
- **决策 2（整表只掷一次，不按格现掷）**：原 `reveal` 每揭一格就 `LootService.revealForSearch` 掷一次整表，54 格等于掷 54 次，掉落总量完全失控。现在 `beginLoot` 里 `prepareForContainer` 掷一次，结果切成 ≤54 堆按顺序铺进格子；`COMMAND` / `CURRENCY` 没有物品形态，仍在 `prepare` 里即时结算（`runCommand` / `payCurrency`），不进槽位。
- **决策 3（单格时长用 `GridClassConfig` 的独立键 `search_seconds`）**：用户原话「支持格式背包 grid 的物品类 class 里面加个对应属性」。放在 `grid_classes.json` 顶层新键，**不塞进 `classes` 的值**（那是 `int[]` 颜色数组，混进秒数会破坏 `parseColor` 的 `[R,G,B,A]` 解析）。`toJsonString` 只在非空时写出，老文件字节等价。默认 `common 0.4 / rare 0.8 / epic 1.2 / legendary 1.8`，未配类兜底 `0.5`，夹 `[0.05, 30]`。
- **决策 4（时间轴用绝对毫秒数组，不用线性进度）**：`LootSearchSession` 改为 `revealAtMs[]` + `BitSet revealed`；`scheduleFrom(fromMs)` 从头累加，**只排有内容且未揭开的格**（空格不占时间）。这样「暂停后重开」只需 `resume(now)` 重排轴，不用保存「当前第几格 + 已走多少毫秒」。删除 `record Progress` / `progressValue` / `beginSlot` / `expired` / `exhausted`。
- **决策 5（关界面是 `pause` 不是 `cancel`）**：对应插件 `pauseAnimation`。`removed(Player)` 把会话挪进 `PAUSED`（键 `containerId|playerId`），重开 `beginLoot` 时命中就 `resume`。**`SEARCHED` 仍必须保留**（否则重开容器能重复刷取）。
- **决策 6（未揭开的格拿不走，靠覆盖 `Slot.mayPickup`）**：新增 `LootContainerMenu.LootSlot`，`mayPickup` / `allowModification` 对占位物返回 false，`quickMoveStack` 对占位格直接返回 `EMPTY`。javap 核实 `AbstractContainerMenu` 字节码里 `Slot.mayPickup` 出现在 5 处 `doClick` 分支，覆盖它就够，不必改 `doClick`。
- **决策 7（删掉 4 个搜索网络包与客户端状态机，而不是留空壳）**：`C2SSearchStartPacket` / `C2SSearchCancelPacket` / `S2CSearchProgressPacket` / `S2CLootRevealPacket` + `ClientLootSearchState` 全部删除（0.6.0 未发布，按「大胆切割」）。协议字符串仍 `dn6`，注册项 76 → 72。
- **决策 8（服务端不手动 `broadcastChanges()`）**：javap 核实 `ServerPlayer.tick` offset 41-45 就调 `AbstractContainerMenu.broadcastChanges()`，每 tick 自动同步容器内容；手动再调只会重复发包。
- **验证**：`python build/check-javac.py` `FILES=433 EXIT=0`；全量 GameTest `All 392 required tests passed :)`（`run/logs/latest.log:298`，2026-11-04 16:50，基线 398 → 392）；lang `942/942` PASS；jar `3,697,856 B`（1433 条目）；jar 内无任何 `SearchProgressPacket` / `LootRevealPacket` / `ClientLootSearchState` 残留。

## D-37 搜刮细节：随机铺格 / 搜过可开 / 不可跳过 / 每人独立进度 + 类时长优先级（W22，2026-11-05）

- **背景**：用户 m06308 原话「物品的位置要随机分布，不要排在一起，容器被搜索过了也要可以打开，确保搜索无法被一下跳过：打开容器后马上关闭再打开不会跳过搜索（原插件有这个bug），别人打开过的我再打开不会跳过（即每一个独立搜索进度）」+ m06309「物品类与默认搜索时间的优先级可调」。三问澄清：搜完的容器再打开看到**「剩余没拿走的物品」**；类时长优先级 = **「改成是否启用类时长，（默认）启用的话先用类再默认，类时长可以不配置，不能因为没有配置就秒搜，不启用就全部走默认」**。
- **决策 1（随机铺格用下标洗牌，不打乱内容）**：`LootService.prepare` 里 `int[] order = shuffledSlots(slots, player.getRandom())`（Fisher-Yates，null 随机源用 `RandomSource.create()`），再 `contents.set(order[i], stacks.get(i))`。**没有选「先把 stacks 打乱再顺序铺」**：两者结果分布相同，但下标洗牌让「哪一格有东西」在代码里一眼可读，也不会因为 `stacks` 是不可变列表而要额外拷贝。
- **决策 2（搜过的容器可打开，靠 `LEFTOVERS` 快照而非重掷）**：新增静态表 `LEFTOVERS: Map<String, List<ItemStack>>`（键 `containerId|playerId`）。`beginLoot` 在 `SEARCHED` 非空时 `restoreLeftovers` 摆回快照；`pause` / `finish` 刷新快照。**没有选「重掷一次让玩家继续搜」**：那就是重复刷取。`snapshotOf` 必须跳过 `LootSlot.isPlaceholder` 的占位物，否则占位物会被当成真物品存进快照。
- **决策 3（`pause` 在没有活跃会话时也要写快照）**：玩家搜完之后回来拿东西，此时没有会话，但 `removed(Player)` 仍会调 `pause`。如果不刷新快照，这次拿走的物品会在下次打开时凭空长回来（快照还是旧的）。所以 `pause` 里 `session == null` 分支也检查 `SEARCHED` 并写 `LEFTOVERS`，返回 false 表示「没有暂停任何会话」。
- **决策 4（「不能跳过搜索」靠不保存进度，而不是加锁）**：`pause` 只置 `paused`，不记录「已经走了多少毫秒」；`resume(nowMs)` 直接 `scheduleFrom(nowMs)` 重排剩余格。**没有选「暂停时保存已过时长、重开继续累加」**：那正是原插件的 bug——反复开关箱子能把时间「攒」起来，最后一次性全揭开。用户明确点名要修这个。
- **决策 5（每人独立进度靠键，不靠复制容器）**：三张表（`SEARCHED` / `PAUSED` / `LEFTOVERS`）的键都含 `playerId`，因此天然独立。**没有选「每个玩家一份容器实例」**：那要按玩家克隆 54 格容器并管理生命周期，而现在的 `LootContainerMenu` 本来就是每次打开新建的，内容由 `beginLoot` 按需铺。
- **决策 6（类时长优先级做成「开关 + 兜底」两件套）**：`search_enabled` 控制「看不看类」，`search_default_seconds` 是兜底。**类没配时长不秒搜**——`searchSecondsOf` 里 `seconds == null` 一定回落 `searchDefaultSeconds()`，而不是返回 0。用户 m06309 的原话就是「不能因为没有配置就秒搜」。
- **决策 7（两个新键只在偏离默认时写盘）**：`toJsonString` 里 `search_enabled` 只在 `false` 时写、`search_default_seconds` 只在偏离 `DEFAULT_SEARCH_SECONDS` 时写。理由与 W21 的 `search_seconds` 一致：老配置文件字节等价，避免「只是打开一次就多出一堆键」。
- **决策 8（三个 setter 必须接到指令上，不能只留 JSON）**：用户说「优先级可调」指的是**能调**，只有 JSON 可改等于没做。新增 `/dn class search` 子树（`time` / `clear` / `default` / `on` / `off` / `help`）并挂到 `/dn grid class` 下（两处等价），写成功后统一 `ManufacturingService.broadcastGridConfig()`；`/dn class list` 每类后面显示搜刮时长，未配的标「未配置，回落兜底」。
- **验证**：`python build/check-javac.py` `FILES=433 EXIT=0`；全量 GameTest `All 395 required tests passed :)`（`run/logs/latest.log:212`，2026-11-05 19:28，基线 392 → 395 = 新增 `loot_spreads_drops_across_slots` / `searched_container_reopens_with_leftovers` / `class_search_seconds_fall_back_to_default`）；lang `951/951` PASS；jar `3,706,198 B`（1433 条目）。jar 内无任何 `SearchProgressPacket` / `LootRevealPacket` / `ClientLootSearchState` 残留。
- **决策 9（冷却只拦「再搜」，不拦「取货」；容器身份必须坐标优先）**：用户 m07096 报「搜过的容器打不开，提示搜空等待冷却」。根因有三层：① `openBoundContainer` 与 `beginLoot` 只看 `cooldownRemainingMs > 0` 就拦人；② 冷却期间把「回来取货」也当成「想再搜一次」；③ **`containerIdOf(player, pos)` 用 `MENU_IDS.computeIfAbsent(player.containerMenu, ...)` 取身份，而右键瞬间 `player.containerMenu` 还是 `InventoryMenu`，于是背包菜单被永久绑到第一个容器的 UUID，一个箱子进冷却会连累别的箱子**。修法：新增 `hasLeftovers(containerId, playerId)` 查 `LEFTOVERS` 快照，冷却门控改 `cooling > 0L && !hasLeftovers(...)`；`containerIdOf` 改为 `POSITION_IDS.computeIfAbsent(key, ...)` 为唯一事实源、`MENU_IDS.put(player.containerMenu, id)` 只做桥。**判据是「容器里还有东西」而不是「玩家搜过」**——否则搜完没拿走的箱子会把战利品永久锁死。

## D-38 W23 性能审计：四处热路径修复 + 六项存疑只记录（2026-11-06）

- **背景**：用户 m00521「帮我审计代码并修复，检查潜在性能漏洞」+ m00528「不要向我询问，此次对话，存疑就先记录不管他」。台账 `docs/AUDIT-PERF-W23.md`；扫描基线 433 个 java 文件（`build/perf-scan.py` → `build/perf-scan.txt`，12 类模式）。**先写会失败的 GameTest（红）再改生产代码**，红状态用 `check-javac EXIT=1` 的 10 条「找不到符号」确证（只指向三个尚不存在的方法）。
- **决策 1（`MatchManager.instances()` 用 `volatile` 快照 + 双检锁，不每次加锁）**：`instances()` 被 `tickAll`、`MatchEvents.onServerTick`、`ExtractService.tick` 每 tick 各调一次，原实现每次 `new ArrayList` + `sort` + `List.copyOf` → 每 tick ≥3 次排序分配。**没有选「getter 整体 `synchronized`」**：稳态下每 tick 至少 3 次抢锁，而快照几乎不变；`volatile` 读命中就直接返回。**也没有选「register 时就重建快照」**：重建要排序，而登记变更远少于读取。失效点放 `register` / `unregister` / `clear` 三处（`register(null)` 早退分支不动，因为没改表）。新增 `snapshotRebuilds()` 是**契约探针**——它让「稳态不重建」这件事可以被断言，而不是靠肉眼读代码。
- **决策 2（`RaidDefinition.allowedExtractPoints` 改为构造期预计算，不用运行时惰性缓存）**：该类 javadoc 明写「实例创建后不可变（所有集合在构造时做了不可变副本），可安全跨线程读取」，所以结果天然可以在构造器算完。**中间曾试过 `ConcurrentHashMap` 惰性缓存（首次调用才 `put`），已回退**——那等于给一个声明不可变的对象引入可变状态 + 并发容器，收益只有「省一次构造期计算」。`buildTeamAllowed` 里逐队做「全局去重保序 → 专属去重追加 → `List.copyOf` → `Map.copyOf`」，未配队伍不进表、直接回落 `extractPoints` 字段本身（保持 `extractPoints()` 的实例相等语义，测试里用 `!=` 断言的就是这条）。
- **决策 3（`LootSearchService` 三张登记表用「定期回收 + 松弛阈值」，不做「关箱即注销」）**：`CONTAINER_POSITIONS` / `CONTAINER_TABLES` / `POSITION_IDS` 是**唯一确证的内存泄漏**（`clearPlayer` 完全不动它们，玩家每开一个新容器永久多 3 条）。**没有选「容器关闭时注销」**：`unregisterContainer` 生产路径一个调用点都没有，要挂上去得依赖 `containerMenu` 生命周期，而菜单是每次打开新建的、与 B1 的方块实体 capability 语义并不对齐（同一个方块在不同玩家眼里是同一个 capability，但菜单是临时的）。**也没有选「每 tick 都回收」**：那是每 tick 遍历三张表做无意义工作。取 `PRUNE_INTERVAL_TICKS = 600L`（30 秒）+ `PRUNE_SLACK = 256`：登记表条目数不超过「有记录的容器 + 256」时直接跳过遍历，小服永远不进这段代码。
- **决策 4（`SEARCHED` 绝不随登记回收）**：已搜格是**玩法状态**，不是缓存。若跟着容器登记一起回收，重开容器会重新掷表 → 变成「开满 N 个箱子就能刷新战利品」的刷金漏洞。回收只针对「完全没有进度」的容器（`SEARCHED` / `PAUSED` / `LEFTOVERS` / `COOLDOWN_UNTIL` / `SESSIONS` 里都没有它）。同理 `COOLDOWN_UNTIL` 的 global 键是裸 UUID、非 global 键是 `containerId|playerId`，`collectContainerIds` 两种形态都要能解析（按第一个 `|` 截断，解析失败跳过）。
- **决策 5（`onServerTick` 只提局部变量，不动调用顺序）**：`getCurrentServer()` 取 4 次、`currentTimeMillis()` 取 3 次改为各取一次。**没有顺手合并 tick 方法或调整顺序**——`BombService` 必须排在 `MatchManager.tickAll` 之后（它用 `instance.lastKnownMs()` 当交互时间戳），这类顺序约束不是性能问题，动它只会引入回归。
- **决策 6（存疑六项只记录不改，按用户 m00528）**：Q-1 每格 `playRevealSound`（手感设计，改了就动用户已验收的体验）；Q-2 `SEARCHED` 不回收（见决策 4）；Q-3 `GridLockManager.MONITORS` 锁对象表（无泄漏证据，擅自清理可能引入竞态）；Q-4 `tick` 里 `new ArrayList<>(SESSIONS.keySet())`（会话数个位数，改成 `forEach` 要处理 `pause`/`finish` 的并发移除）；Q-5 `ExtractService` 两个 `HashSet`（`retainAll` 的正确性前提，且已按 `PROBE_INTERVAL = 10` 节流）；Q-6 `unregisterContainer` 无生产调用点（已由决策 3 的定期回收覆盖同一问题）。
- **验证**：红 → 绿三段证据。红：`python build/check-javac.py` `FILES=433 EXIT=1`，10 条错误全部「找不到符号」且只指向 `containerRegistrySize()` / `isRegisteredContainer(UUID)` / `snapshotRebuilds()`。绿：`check-javac` `FILES=433 EXIT=0`（`build/check-javac.log`，17:19）；全量 GameTest `All 398 required tests passed :)`（`build/w23perf-gametest.log:1149` 与 `run/logs/latest.log:229`，17:52:27；批次 100+100+100+98 = 398，基线 395 + 新增 3 例）；`./gradlew build --offline --no-daemon` `BUILD SUCCESSFUL in 2m 2s`（`build/w23perf-build.log:39`），`build/libs/deltanexus-0.6.0Beta.jar` **3,709,634 B / 1433 条目**，jar 内 zh/en 各 **951 键**。版本号仍 `0.6.0Beta`，协议仍 `dn6`，注册项仍 72（C2S 42 + S2C 30）。

## D-40 B2 门禁子系统：门状态机 / 三种卡 / 钥匙包 / 6 级查找 / 坐标表（2026-11-08）

- **背景**：`docs/0.6.0REBUILD-PLAN.md` §5 第 1/2/8/25 条 + §8 的 B2 批次。参照 `docs/ref-libs/REF-KEYACCESS.md`（WarZKeyAccess 1.1.4），但明确**只抄产品决策、不抄基础设施**。
- **决策 1（门就是原版门，不做新方块）**：受管门 = `saves/<世界>/deltanexus/doors.json` 里的坐标记录，方块本身仍是 `OAK_DOOR` / `IRON_DOOR`。**没有选「注册自定义门方块」**：那要把门的六个方块状态、双半块、红石行为、模型全部重写一遍，而玩家能感知的差别只有「这扇门认不认卡」——坐标表就够。
- **决策 2（门状态只在内存、按战局分组）**：`DoorStateService.OPENED: Map<String, Set<String>>`（战局 id → 门键）。**不持久化**，战局结束即清（`MatchEvents` 的 raid ENDED 分支）。`REF-KEYACCESS.md` 那套「启动强制关一遍」在这里不需要——原版方块状态本身就是关的，内存表空了就等于全部重置。**不给世界规则开关**（§5 第 14 条），只有战局内的门受管。
- **决策 3（门开关只用 `DoorBlock.setOpen`）**：javap 核实它自带幂等 + 音效 + `gameEvent`；手写 `setBlock` 会漏音效并产生多余更新。`DoorStateService.setDoorOpen` 只负责 `lowerHalf` 归一与「状态是否真的变了」的返回值。
- **决策 4（不做重锁调度 / 临时解锁 / 自动关门）**：§7 非目标，也是 §5 第 3 条明确排除的。`REF-KEYACCESS.md` 的 `lock-mode` 三档（TIMED / WORLD_EMPTY / BOTH）、`RelockTracker` 取最早 deadline、1.5 格玩家检测续期——**一条都没引入**。理由：这三件都是为「PvP 服里门会被反复争夺」设计的，而我们的门只在战局内存在、战局结束就没了，加了只会制造「玩家被关在门里」的新问题。
- **决策 5（三种卡 = 同一物品 + NBT，不注册独立物品）**：`deltanexus.keycard.id` 记卡定义 id、`deltanexus.keycard.uses` 记剩余次数；外壳物品由卡定义 `item` 字段决定（默认 `minecraft:iron_ingot`）。**没有选「每张卡注册一个 Item」**：卡定义是运行时 JSON 可编辑的（管理员随时加卡），注册表在启动后就冻结了（`AGENTS.md` §3-1），注册式方案等于「加卡必须重启且改代码」。
- **决策 6（一次性卡整组只消耗 1 个）**：`count > 1 ? shrink(1) : setCount(0)`。照 `REF-KEYACCESS.md` §9.1 ⑥ 的产品决策——玩家手上有一组 4 张卡，开一扇门只该少一张，不该整组消失。
- **决策 7（6 级查找是双层循环，不是六段 if）**：外层 `PERMANENT → ONCE → DURABLE`、内层 `钥匙包 → 背包`。这样代码里「顺序」是结构而不是重复分支，加第四种卡只改外层枚举。
- **决策 8（钥匙包战局内只读，靠第 9 个权限位）**：`TYPE_KEY_PACK_EDIT = 8`、`TYPE_COUNT = 9`、工厂默认 **false**（战局内谁都不能改），管理员在 `permissions.json` 单独放开某人。**没有选「战局内一律禁止」**：那管理员遇到玩家卡死（钥匙包塞满了错误卡）就没法救场。
- **决策 9（钥匙包用真菜单，不用 NBT 列表界面）**：`KeyPackMenu extends AbstractContainerMenu` + 9 格 `KeyPackSlot`，客户端 `KeyPackScreen` 复用 `generic_54.png` 贴图。`REF-KEYACCESS.md` §10 建议先做「简化钥匙串 + 只读列表」，但 §5 第 2 条已经拍板「独立容器物品、右键开」，所以直接上真菜单。**代价是不新增同步包**：客户端从玩家手上的物品堆读 NBT，`stacksTo(1)` 保证了「手上那一份就是唯一一份」。
- **决策 10（卡改完必须写回 NBT，用 `CardRef` 记住位置）**：`KeyPackItem.listOf` 返回的是 `ItemStack` 副本，改副本不落盘。`CardRef` 记 `pack` + `index`，`writeBack()` 时 `list.set(index, card.save(...))`（空则 `remove`）再 `setList`。**这是 B2 首版最大的坑，写代码当场踩到**。
- **决策 11（不受管的门绝不 cancel 事件）**：`DoorEvents.onRightClickBlock` 只有 `store.doorAt(...)` 命中时才 `setCanceled(true)` + `setCancellationResult(InteractionResult.SUCCESS)`；否则直接 return 交还原版。否则全世界的门都会被这个 handler 吃掉。
- **决策 12（门禁必须有游戏内配置页，且写操作合并成一个包）**：用户 m08439 追问「指令+游戏内可视化呢？」——**这是疏漏不是设计**：`/dn config` 原本只有 `world` 与 `loot`，违反用户 m01413 定的「游戏内配置入口要和 web、指令提供的基本相同」。补 `DoorConfigScreen` 时，读用 `C2SDoorConfigRequestPacket` / `S2CDoorConfigPacket` 一对，写用**单个** `C2SDoorEditPacket` + `action` 字段（ADD_LOOKED=0 / REMOVE=1 / SET_ONCE=2 / GIVE_CARD=3 / SET_CARD=4 / REMOVE_CARD=5）。**没有为每个操作单独开一个包**：六个包会让注册项膨胀且共享同一套校验（权限两道门 + store 非空），合并后校验只写一遍。**写操作无论成败都回一份新快照**，失败时界面自动回到真实状态，不用客户端自己回滚。
- **决策 13（加门坐标由服务端射线取，客户端不传）**：`C2SDoorEditPacket.ADD_LOOKED` 不带坐标，服务端 `apply` 里自己 `player.pick(LOOK_RANGE, 0.0F, false)` 拿 `BlockHitResult`。**没有让客户端传坐标**：那等于把「登记哪些方块受管」的权力交给客户端，配合批量发包就能把整个地图的门都变成受管门。
- **决策 14（客户端「收到快照」用显式布尔 + version 计数，不用非空判）**：`ClientDoorConfigState.received()` 是独立字段。**没有用 `!doors.isEmpty()`**——刚建好的世界没有任何受管门，非空判会让界面永远停在「加载中」。`version()` 每次 `set` / `clear` 自增，`DoorConfigScreen.onUpdate()` 比对 `renderedVersion` 决定是否重建列表（`buildUI` 只跑一次，编辑后的新快照只能靠这里落到界面）。
- **验证**：`python build/check-javac.py` `FILES=448 EXIT=0`；全量 GameTest `All 405 required tests passed :)`（`run/logs/latest.log:227`，2026-11-08 01:42:43，基线 398 → 405 = 新增 `DoorTests` 7 例）；lang `980/980` PASS；`mc_gradle build --offline --no-daemon` `BUILD SUCCESSFUL in 3m 20s`，jar **3,765,800 B / 1455 条目**；jar 抽查 14 个 `door/` 类 + `KeyPackScreen` + `DoorTests` + `models/item/key_pack.json` + `structures/doortests.empty.snbt` 全在，jar 内 zh/en 各 980 键。版本号仍 `0.6.0Beta`，协议仍 `dn6`，注册项仍 72（B2 未新增网络包）。

## D-41 DFS 改枪台兑换规则可配置：Mixin 注入 + 四层入口（2026-11-09）

- **背景**：用户 m09508「我的意思是，DFS 的改枪台她现在是降低1点可以提升2点，并且最多降低75%的，我需要把这些变成可以配置的，并且是热重载」+ m09514「不只是可配置兑换比，还有兑换上下限，如可以配置最多消耗50%等，最多增加50%等（这个不确定有没有，没有就加，并且可以设置为-1，即无限）」；三问澄清结果为「只动 DeltaNexus」+ 入口「json+指令+游戏内页+web」。
- **决策 1（用 Mixin 注入，不改 DFS 源码）**：用户明确选「只动 DeltaNexus」。DFS 的三个硬编码点在 `WorkbenchData.balance(int[])` / `WorkbenchStat.sacrificeLimit(double)` / `WorkbenchStat.improvementLimit(double)`，**没有任何事件或公开扩展点能改它们**，所以只能用 Mixin `@Inject(at = @At("HEAD"), cancellable = true)` 抢在方法体前 `cir.setReturnValue(...)`。**没有选「给 DFS 提 PR」**：那要求用户等上游合并，且上游是别人的仓库。
- **决策 2（`@Pseudo` + 字符串 `targets` + `require = 0`，不用类字面量）**：DFS 是软依赖（`mods.toml` 里 `mandatory=false`），`@Mixin(WorkbenchData.class)` 类字面量形式在 DFS 未装时会 `NoClassDefFoundError`。字符串 `targets` 不加载类，`@Pseudo` 让目标类缺失时静默跳过，`require = 0` 让注入点缺失也不炸。实测日志里只出现两条 `Error loading class: com/rzy/... ClassNotFoundException` 的 WARN，服务正常启动。
- **决策 3（`relative` / `inverse` / `step` 三个字段用反射读，不 `@Shadow`）**：字符串 `targets` 形式下 Mixin 不知道该类的字段布局，`@Shadow` 无法生成。`DfsWorkbenchCompat.resolve()` 用 `Class.forName(..., false, ...)` + `getField` + `setAccessible` 取三个 `public final` 字段，失败只 `LOGGER.debug` 并置 `resolved = true` 不再重试。
- **决策 4（五个物理硬上限不受配置影响）**：`PIERCING` / `MULTISHOT` / `KNOCKBACK` / `GUN_ARMOR` / `GUN_RPM` 在 `improvementLimit` 里**先无条件算**，配置只影响其后的通用分支。理由：这五个是「会破坏玩法」的硬约束——放开穿透目标数、多重射击实体数、击退抗性上限，改枪台就变成作弊器。**配置项只调「能改多少比例」，不调「物理上最多能到哪」。**
- **决策 5（`-1` = 不限制、`-2` = 沿用原版公式）**：两个哨兵值都落在 `MIN_PERCENT = -2.0D` 起的负数区间，正数才是真百分比。`UNLIMITED` 走 `STEP_HARD_CAP = 1024`（DFS 自己的单值上限），`IMPROVE_VANILLA` 走原版分支。**没有选「用 0 表示不限制」**：0% 是合法的「一点都不能降」，和「不限制」语义相反，共用 0 会让人配错。
- **决策 6（三个网络包，写操作全量覆盖）**：读用 `C2SDfsWorkbenchConfigRequestPacket` / `S2CDfsWorkbenchConfigPacket` 一对，写用单个 `C2SSetDfsWorkbenchConfigPacket` 传**四项全量**。**没有为每个字段开一个包**：四条独立请求会在连点保存时出现「开关是新值、数值是旧值」的半新半旧状态。**写操作无论成败都回一份新快照**，失败时界面自动回到真实状态，不用客户端自己回滚。**无权限也回包**（`editable=false`），否则界面永远停在「加载中」。
- **决策 7（`ClientDfsWorkbenchState.received()` 用显式布尔）**：不用「值偏离默认」判断——全默认值（2 / 75 / -2）恰好就是最常见的配置，用值判断会让界面永远等不到。`version()` 每次 `set` / `clear` 自增，`DfsWorkbenchConfigScreen.onUpdate()` 比对 `renderedVersion` 决定是否刷新三个草稿。
- **决策 8（总开关立即提交，数值走草稿）**：开关是「整体回退原版」的紧急开关，多一次点保存就是多一次忘记；三个数值框走草稿 + 「保存」按钮，避免边打字边落盘。另配「恢复原版」一键填 `2 / 75 / -2`。
- **决策 9（配置目录 `config/deltanexus/dfs/dfs_workbench.json`）**：`ConfigPaths.Module` 新增 `DFS("dfs")` + `KNOWN_FILES` 一条。**代价是必须同步 `ConfigPathTests` 的硬断言 13 → 14**——第一次跑 GameTest 就是这条红的。`DnReloadService.reloadAll` 加一行 `DfsWorkbenchConfig.reload()`，`/dn reload` 与 Web 顶栏「重载配置」都走它，**满足用户要的热重载**；Mixin 每次注入都读 `DfsWorkbenchConfig.get()` 的实时值，所以改完即生效。
- **决策 10（`balance()` 必须看 `enabled`）**：`disabledFallsBackToVanilla` 用例第一次跑就红——原实现只取 `exchangeGain` 不看开关，总开关关掉后兑换比仍是自定义值。现为 `safe.enabled() ? round(exchangeGain) : round(DEFAULT_EXCHANGE_GAIN)`。另外两个方法本来就有 `if (!safe.enabled()) return vanillaXxx(...)`，只有 `balance` 漏了。**这条是「先写会失败的测试」抓出来的真 bug，不是补测试凑绿。**
- **验证**：`python build/check-javac.py` `FILES=464 EXIT=0`；全量 GameTest `All 417 required tests passed :)`（`run/logs/latest.log:220`，2026-11-09 02:26:09，基线 405 → 417 = 新增 `DfsWorkbenchTests` 12 例）；lang `1036/1036` PASS；`mc_gradle build --offline --no-daemon` `BUILD SUCCESSFUL in 1m 1s`，jar **3,830,686 B / 1484 条目**；jar 抽查 13 个新类 + `deltanexus.mixins.json`（含两个 `dfs.*` Mixin）+ `structures/dfsworkbenchtests.empty.snbt` 全在，jar 内 zh/en 各 1036 键且键集一致。版本号仍 `0.6.0Beta`，协议仍 `dn6`，注册项 75 → **78**。

## D-42 B3 战局内禁用权限九类：三层「与」+ 三态覆盖 + 独立提示（2026-11-10）

- **背景**：`docs/0.6.0REBUILD-PLAN.md` §5 决策 6 / 7 / 15 / 22 与 §8 的 B3 行；用户 m10087「door：除了tab补全与help文本描述以外没有问题；dfs：如果关闭dn的dfs自定义改枪总开关，那么使用了改枪台功能之后呢需要通过更换配件才、能显示真实数据，同时呢在改枪台界面的文字没有跟真实的走；总体验收通过，开始B3」。
- **决策 1（九类，与 `PermissionManager` 同序同键）**：`MatchPermissions.KEYS` 直接照抄 `PermissionManager.TYPE_KEYS`，`indexOf` 对空白与大小写不敏感。**没有选「另起一套名字」**：两套名字意味着每条指令都要翻译两次，而 `CommandDN.PERM_LABELS` 已经因为漏一项炸过一次。
- **决策 2（出厂默认 `{false,false,true,true,false,true,true,true,false}`）**：默认禁仓库 / 工作台 / 交易行 / 卡包编辑。**没有把九位全设 true**：那等于 B3 什么也没做；也没有全 false：那会让「进战局」变成惩罚。
- **决策 3（战局覆盖用三态 `Boolean[]` 而不是 `boolean[]`）**：`null` = 跟随全局。`boolean[]` 无法表达「这一位没被覆盖」，写盘时会退化成「把当前全局值抄进战局文件」，之后管理员改全局就传不下去了。
- **决策 4（`overrideToJson` 只写已覆盖位 + 空覆盖不写键）**：同上一条的延伸。`RaidDefinition.toJson()` 里 `if (!permissions.isEmpty())` 才 `json.add(...)`，否则连空对象都不写。**代价**：文件里看不出「这个战局有权限配置」，需要靠指令 `/dn raid perm <id> list` 查。
- **决策 5（`DnGate` 第三层只加在 `check(...)`，`allowsSilent` 不动）**：`allowsSilent` 被 `ManufacturingService` 的静默路径复用（`:158` WAREHOUSE），语义是「能不能用」的静默版，不是「能不能开界面」。加战局层会顺手改掉制造流程的行为。**代价**：静默路径不吃战局禁用，需要时调用方自己补 `inMatchAllowed`。
- **决策 6（战局禁用固定发自己的提示 `msg.dn.perm.match_denied`）**：不跟 `denyKey` 混。玩家看到「权限不足」会去找管理员要权限，而实际是战局规则禁止——两者处理方式完全不同。
- **决策 7（`inMatchAllowed` 每次现查）**：§5 决策 7 要求管理员中途改动立即生效。缓存就要失效通知，漏一条就是「改了不生效」的 bug；而这里每次只是 `MatchManager.byPlayer`（已缓存快照）+ 几次字段读取。
- **决策 8（钥匙包走「permissions.json 单人覆盖优先」）**：§5 决策 22 的「救场」语义——管理员在 `permissions.json` 给某人 `key_pack_edit=true` 就能在战局内改包，不必改全局规则。`getOverride` 返回 `null`（没配）才落到战局层，所以「显式 deny」也能压过战局允许。
- **决策 9（`CommandDN.PERM_LABELS` 补第 9 项，`MatchPermissionCommand` 不维护本地数组）**：B2 加了 `key_pack_edit` 但 `PERM_LABELS` 只有 8 项，`permPairLine` / `permDefaultLine` 按 `TYPE_COUNT` 循环必然越界——这是 B2 遗留的真 bug，不是风格问题。`MatchPermissionCommand` 改用 `msg.dn.permission.type.<key>` 翻译键，缺键时 Minecraft 原样显示键名。
- **决策 10（B3 不做游戏内配置页）**：§8 B3 行只要求 JSON + 指令 + Web；游戏内页要新增一对网络包 + 一个 `CustomModularScreen`，等 B6 的「配置 GUI 骨架三件套」统一做更省。
- **验证**：`python build/check-javac.py` `FILES=467 EXIT=0`；全量 GameTest `All 424 required tests passed :)`（`run/logs/latest.log:221`，2026-11-10 03:35:42，417 → 424 = 新增 `MatchPermissionTests` 7 例）；lang `1060/1060` PASS；`mc_gradle build --offline --no-daemon` `BUILD SUCCESSFUL in 2m 6s`，jar **3,858,720 B / 1490 条目**；注册项仍 **80**（B3 未加网络包），协议仍 `dn6`。版本号仍 `0.6.0Beta`。

### D-43 B4 出生点三策略：缺省 random、队伍 id 现查、非法值三重拦截

- **日期**：2026-11-10（0.6.0Beta B4，用户 m11168「开B4吧，我到时候再和B4一起验收」）。
- **决策 1：缺省策略必须是 `random` 而不是 `sequential`。** 老配置文件里没有 `spawn_strategy` 键，缺省取 `sequential` 会让升级后的每一局都换投放方式，等于静默改玩法。`SpawnStrategy.DEFAULT = RANDOM` 保证「不写这个键 = 升级前行为」。
- **决策 2：`SpawnPoint` 结构一字不改。** `docs/0.6.0REBUILD-PLAN.md` 第 24 条明确「`SpawnPoint` 结构不改；`SpawnAllocator` 加策略分支即可」。队伍共用靠「同队算出同一下标」实现，不需要在点上存队伍。
- **决策 3：旧三参 `pick` 保留并委托给五参重载。** `RaidMatchTests` 有 4 处三参调用，删签名等于逼测试改写；更重要的是「旧行为不能变」这条约束需要一个可执行的锚点。
- **决策 4：队伍 id 每次现查，不缓存。** `assignTeams()` 与 `spawnFor()` 的先后顺序不确定，缓存会读到上一刻的 null。代价是每次进局多一次 `player(UUID)` 查表。
- **决策 5：队伍 id 存在但不含序号时用哈希，不退化随机。** 退化成随机会让同队成员落到不同点，直接违背「同队共用一处」；哈希会撞点，但撞点至少还是「整队一处」。
- **决策 6：`spawn_strategy` 恒写盘（含默认值）。** 与 B3 的 `match_permissions`（空覆盖不写）相反：那个是「不写 = 跟随全局」，这个是「不写 = random」，语义不同。写出来管理员才能直接看到当前策略。
- **决策 7：非法值三重拦截。** ① `SpawnStrategy.byId` 未知返回 null；② `RaidDefinition.fromJson` 用 `byIdOrDflt` 回落 `random`（不能让整份定义解析失败）；③ `WebEditorServer.configValidateJson` 报错拦在写盘前（否则静默回落，管理员以为生效了）。指令侧 `applyEdit` 只接受规范 id，写回统一成 `strategy.id()`。
- **验证**：`python build/check-javac.py` 到 `FILES=469 EXIT=0`；`mc_gradle runGameTestServer --offline --console=plain` 到 `All 428 required tests passed :)`（`run/logs/latest.log:210`，2026-11-10 15:37:22，424 到 428 = `SpawnStrategyTests` 4 例）；`python build/w13-lang-check.py` 到 1064/1064 PASS；`mc_gradle build --offline --no-daemon` 出 jar 3,869,075 B / 1494 条目。
- **踩坑记录**：GameTest 用例跑完必须显式 `helper.succeed()`，漏了会挂到 `timeoutTicks` 报 `Didn't succeed or fail within 1200 ticks` —— B4 首跑 4 例全红就是这个原因，与业务逻辑无关。

### D-44 B5 撤离点自带坐标 + 刷兵独立运行入口

- **日期**：2026-11-13（0.6.0Beta B5，用户 m10729「开B5B6」；问答决策 m10826「只恢复刷兵运行入口」+「撤离点自带坐标 = 指令逐点加 + Web 表单」）。
- **决策 1：`Levers` 扩四参而不是新建 record。** 自带坐标是 `Levers` 的一部分（`need_all` / `need_count` 语义天然属于它），拆出去会让 `fromJson`/`toJson`/`handle` 三处同时打架。
- **决策 2：自带坐标优先、`point_group` 保留回落。** 老配置只有 `point_group`（刷兵点位组），直接删掉等于破坏存量；`hasOwnPoints()` 为假时回落 `groupTargets`，两种来源统一收敛到 `LeverTarget`。
- **决策 3：删掉 `pointGroup().isBlank()` 早退。** 它当初是「没配点位组就不算 lever 配置」，B5 起自带坐标也是有效配置，保留这道闸会把新配置挡在门外。
- **决策 4：`/dn spawner` 只恢复运行入口。** 用户 m10826 明确「只恢复运行入口」（不搬 new/setup/set/nbt/point/group 编辑子命令），配置编辑继续走 Web + 标记棒；避免把 W12 已删的硬编码中文指令树原样搬回来。
- **决策 5：摘要用新键 `msg.dn.extract.need.levers.points`。** 老 `msg.dn.extract.need.levers` 的占位符（点位组名）对自带坐标没有意义；客户端 `ExtractHudOverlay.statusText` 只按 phase 出文案、不解析 `|`，加键零风险。
- **决策 6：Web 表单直接加 `S.list('points', ...)` 子列表。** 与 `S.map('points')` 的其它卡片同构；`point_group` 标签改为「回落用」避免管理员误解优先级。
- **决策 7：同名 `add` 覆盖并沿用旧 radius/enabled。** 指令重跑同一点名（如换个坐标）不该把半径与启停状态重置成默认；`overwritten` 标记决定回执文案（`lever.add.replaced` vs `lever.add.new`）。
- **验证**：`python build/check-javac.py` 到 `FILES=471 EXIT=0`；`mc_gradle runGameTestServer --offline --console=plain` 到 `All 432 required tests passed :)`（`run/logs/latest.log:218`，2026-11-13 15:51:17，428 到 432 = `ExtractLeverTests` 4 例）；`python build/w13-lang-check.py` 到 1088/1088 PASS；`mc_gradle build --offline --no-daemon` 出 jar 3,892,365 B / 1499 条目。
- **踩坑记录**：① `JsonArray` 在 Gson 2.10 没有 `clear()` → 倒序 `array.remove(i)`；② lambda 里引用被重新赋值的局部变量报「必须 final」→ 提成 `final boolean overwritten`；③ `ExtractLeverTests` 想调 `Levers.toJson()` 但该 record 没有（只有 `ExtractRequirement.toJson()`）→ 改从 `point.requirement().toJson()` 取 `levers` 子对象。


### D-45 B6 世界规则第 17 位 + 十一处接线 + 工具棒分组 + Web 门禁页

- **日期**：2026-11-16（0.6.0Beta B6，用户 m11649「提供，开B6，还有优化调不需要的文本：压暗的格子..；游戏内的UI标签页，当前的是金色的，非当前是灰色，反了，；然后给我出一份完整详细的0.6.0验收指南」）。
- **决策 1：`MANUFACTURE` 只能追加在 `CONTAINER` 之后。** `WorldFeature` 的 `ordinal()` 就是 `S2CWorldRulesPacket` 的位图位序（`1L << ordinal()`），插在中间等于让所有客户端把开关读错位。`1L << 16 = 65536`，`long` 还有 47 位空余，不溢出。
- **决策 2：`MANUFACTURE.matchIndex()` 借 `WORKBENCH`，`worldFeature()` 独立。** 战局内禁用权限问的是「这个人能不能碰制造界面」，而制造界面就是工作台界面（`ManufacturingService.openManufacture` 与 `openWorkbenchOverview` 共用），多开一个战局权限位会让管理员要配两处才能关掉同一件事。世界规则位则必须独立——否则「关工作台会连累制造」「想单独关制造关不掉」这两个老毛病都修不掉，而它们正是 B6 要解决的。
- **决策 3：世界规则判定放在「功能总开关之后、玩家权限之前」。** 语义上「这个维度根本没开这个功能」优先于「你没权限用这个功能」——先告诉玩家维度关了，比先告诉他没权限更接近事实，也避免管理员为了「让某人看不见」去动权限表。反过来 `RAID` 入局那处放在权限**之后**：没权限的人看到的仍应是「被禁」，而不是「这个维度关了」。
- **决策 4：`GRID` 维度级早退，背包也回原版。** 「这个维度不要格子格式」是维度级决定，不是按容器挑。`GridRegistry.isGridContainer` 里背包那一支原本无条件返回 `true`（背包永远接管），B6 把它挪到世界规则判定之后——关掉 `GRID` 的维度里连背包都是原版 36 格。用 `worldAllows(WorldFeature, Level)` 重载是因为形参是 `Player` 而不是 `ServerPlayer`。
- **决策 5：`LORE` 只在 `LoreRuleService` 拦，价值侧不动。** `ItemValueService.collectLoreLines(ItemStack)` 拿不到 `ServerPlayer`/`Level`，没法按维度判定；而 `LoreRuleService` 已经把「价格开关 false + 空规则表」下发到客户端，玩家可见的 tooltip 里不再有 lore 行。价值侧继续按配置算只是内部口径差异，不影响玩家行为——为它硬塞一个 `Level` 参数会污染整条 `carriedValue` 调用链。
- **决策 6：`EXTRACT` 的拉闸路径也要拦。** 只拦 `ExtractService.interact` 的话，玩家还能靠拉闸把撤离需求推进到「已满足」，等于半个后门。
- **决策 7：工具棒只加分组、不改 id 也不改枚举顺序。** `Mode` 的 `ordinal()` 与 `ToolItems` 的注册名都进过存档（NBT 里的 `dn.tool.*` 键 + 物品堆 id），改顺序会让旧存档里的棒变成另一根。分组信息只活在 `ToolGroup` 与 `appendHoverText` 里，纯展示层。
- **决策 8：Web 门禁页走 `worldDoorDir()` 特殊分支，不塞进 `ConfigPaths`。** `doors.json` 在世界存档（`saves/<世界>/deltanexus/`）而不是 `config/deltanexus/`——它是存档数据不是全局配置，跟着世界走才对。代价是服务端没起来时读不到，所以 `configList` 的错误文案要区分「未知配置模块」与「服务器未运行：门禁配置存在世界存档里」。
- **决策 9：页签配色改界面不改主题。** 库 `PageButton.getActiveWidgetTheme`（`:35-38`）把「当前页」映射到**常规**态、非当前页映射到 `SELECTED_BACKGROUND`；我们的 `toggleButton` 主题常规态是「关」（深灰 `TOGGLE_OFF_BG`）、selected 才是「开」（暗金 `TOGGLE_ON_BG`），组合出来当前页灰、非当前页金。**不能对调主题**——`ToggleButton` 也吃这份主题，而 `AGENTS.md` §3 第 15 条要求开态填充色 ≠ 边框色（W18 事故的回归断言点）。修法是 `DnModularTheme.tabBackground(boolean active)` + 两处 `tabRow` 显式 `PageButton.background(active, ...)`（库 `:59-71`：`true` 走常规背景、`false` 写 `inactiveTexture`）。
- **B6 补漏（2026-11-16 11:01）：第 17 位要拦在 `startTask`，不是拦打开界面**。写验收指南核对指令路径时发现 `ManufacturingService#openManufacture`（唯一带 `MANUFACTURE` 判定的方法）**全仓没有调用者**——`/dn open manufacture` 调的是 `openWorkbenchOverview`（判 `WORKBENCH`），真实入口 `startTask` 只判 `canUseFeatures`，所以「单独关制造」此前并未生效。**教训：接线不能只看「有没有加上判定」，还要确认那个判定所在的方法在不在调用链上**（grep 调用点，零调用 = 死代码）。改判 `DnGate.check(..., Feature.MANUFACTURE, ...)` 后语义定为「不许生产、允许浏览」——拦在 `startTask` 而不是拦打开界面，管理员想只停生产时不会把配方浏览一起停掉。
- **验证**：`python build/check-javac.py` 到 `FILES=473 EXIT=0`；`mc_gradle runGameTestServer --console=plain` 到 `All 439 required tests passed :)`（`run/logs/latest.log:198`，2026-11-16 10:46:55，438 到 439 = `B6WorldWiringTests.toolSticksKeepIdsAndGetGroups`）；`python build/lang-check.py` 到 1095/1095 PASS；`mc_gradle build --offline --no-daemon` 出 jar 3,907,058 B / 1502 条目（补漏后重打）；协议仍 `dn6`，注册项仍 80。
### D-46 B7 游戏内通用配置编辑器（schema 驱动，18 页覆盖率 100%）

- **来源**：用户 m02161「实现游戏内可视化UI配置，要求：覆盖95%以上的配置，同时，从实际使用的角度出发，去改造现有指令树，排版UI，也可以加一些比如说撤离点配置等相关的工具，甚至是添加撤离点显示HUD系统等等，只要可以让用户用的方便，玩的舒服」；用户 m02169「还有迁移游戏原版UI到modularui」；两问澄清（界面迁移范围 = **只迁我们自己的容器界面**，不接管原版背包/箱子/熔炉；顺序 = 配置UI → 撤离点工具+HUD → 指令树 → 界面迁移）。
- **决策 1：走 schema 驱动，不手写 18 个界面。** Web 端已有 19 页、游戏内只有 4 页，手写剩下 15 个意味着「加一个字段改两处界面」。改成「服务端下发字段结构 + 客户端一套通用渲染器」之后，新增配置项不用再写界面，覆盖率天然接近 100%。代价是界面只能表达 schema 能描述的东西（自由对象只能只读展示），但配置本来就是树形标量，这个代价换来的可维护性远大于它。
- **决策 2：校验留在各模块，schema 不重复定义语义。** 保存时服务端拿模块自己的 `fromJson` 跑往返（`CfgSchemaProvider.roundTripProblem`），失败拒写盘。把校验搬进 schema 等于每个模块重写一遍，而且改一个字段要改两处——这正是要避免的那类维护成本。
- **决策 3：保存只发差异，服务端再按 schema 白名单过滤一次。** `CfgSchemaDiff.diff` 按 schema 遍历产出 `Edit`（界面看不见的字段永远发不出去），`applyEdits` 再用 `findField` 逐条确认路径在 schema 里。两道闸而不是一道：客户端可以被改，服务端不能只信它。
- **决策 4：字段标签两级回退（完整键 → `cfg.field.<字段名>` → 原始键名）。** schema 里引用了 314 个标签键、只有 204 个不重复字段名（`x`/`y`/`z`/`enabled`/`display_name` 重复度极高）。逐条写 628 条 lang 既啰嗦又必漏；改成按字段名兜底之后，**以后新字段只要名字见过一次就自动有中文名**，且界面永远不出裸键。
- **决策 5：覆盖率用「键路径 glob」算，不用叶子数比可编辑块数。** 原算法把数组算作一个可编辑单位、却把数组每个下标都算进分母——`bullets.json` 191 个叶子对 2 个可编辑块 = 1%，永远修不到 95%。新算法两侧都归一到键路径（`[0]` → `[]`、`<id>` → `*`、自由对象 → `path.**`），**glob 按段递归匹配**。第一版拼正则有两个系统性错：`**` 吞不掉带方括号的段、空数组比 schema 短一截，实测（`build/b7-glob-sim3.py` 9 条用例）后改成分段比较。
- **决策 6：`trade` 页 module 用 `ROOT` 而不是 `Module.TRADE`。** `trade.json` 在 `config/deltanexus/` 根下（`TradeConfig.java:134` 用 `FMLPaths.CONFIGDIR.get().resolve("deltanexus/trade.json")`）。`ConfigPaths.Module.TRADE("trade")` 这个枚举目录是给别处留的，**改 schema 不动枚举**——枚举是路径约定的单一事实源，为一个页面的便利去改它会让别处一起漂移。
- **决策 7：`worldrules` 页平铺 17 位，不按 `WorldSystem` 分组。** `WorldSystem.BOTH.includes(owner)` 对任何功能都返回 true（`WorldSystem.java:59-65`），分组会让 BOTH 位同时进三组、判据 `countFields < 17` 的兜底永不成立，结果界面上只有三个分组头、一个开关都没有。`world_rules.json` 的 `default` 本来就是扁平布尔表，平铺才是它的真实形状。
- **决策 8：数组/字典的键只支持增删，不支持改名。** 改名 = 删旧 + 加新，两步之间崩溃会丢数据；`mutateMapKey` 看到键已存在就删、不存在就加，语义单一不会半途而废。
- **决策 9：四个 Cfg 包单独注册，不塞进既有包。** `C2SCfgRequestPacket` / `S2CCfgSchemaPacket` / `C2SCfgEditPacket` / `C2SCfgArrayPacket` 承载的是「任意配置文件」而不是某个模块，混进模块包会让 `PacketHandler` 的分组失去意义。注册项 80 → 84。
- **踩坑记录**：① **Minecraft 自带的 gson 里 `JsonObject` / `JsonArray` 没有 `isEmpty()`** —— `check-javac.py` 用的独立 gson 有，`mc_gradle` 真跑报「找不到符号: 方法 isEmpty()」，一律用 `size() == 0`。② **`CfgField.integer(...)` 的范围参数是 `Integer`**（`CfgField.java:65`），`decimal(...)` 才是 `Double`（`:77`）。③ **深层嵌套 `List.of(...)` 手数括号必错** —— 本项目在 `extract()` / `loot()` / `trade()` 上连翻三次，最终把 `extract` 拆成 7 个私有方法、`trade` 拆出 `pricePolicy`；改完先跑 `python build/paren.py '<起始行片段>'` 比等编译器快。④ **`build/classes/java/main` 会落后于源码** —— 改完 schema 必须先 `mc_gradle compileJava --offline` 再跑离线覆盖率报告，否则拿旧 class 算出来的数字没意义。⑤ **`build/CfgCoverageReport.java` 的路径解析必须与 `CfgSchemaProvider.resolve` 同语义** —— `file` 以 `/` 结尾时是子目录前缀（`raids/`、`bomb/`），第一版漏了这步，`raid`/`bomb` 都读成 `match/global.json`（0/13）。
- **验证**：`python build/check-javac.py` 到 `FILES=488 EXIT=0`；`mc_gradle runGameTestServer --console=plain` 到 `All 445 required tests passed :)`（`run/logs/latest.log:198`，2026-11-16 12:29:29，439 到 445 = `B7ConfigSchemaTests` 6 例）；`python build/b7-coverage-report.py` 到 18 页全 1.00、`TOTAL 463/463 = 1.0000`；`python build/lang-check.py` 到 1350/1350 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,004,176 B / 1529 条目；协议仍 `dn6`，注册项 80 到 84。
### D-47：B8 入口改造——终端总览 GUI + 指令树 4 顶层 + 引导教程 + 撤离点 HUD 方向/距离（2026-11-16）

- **来源**：用户 m03783「我不是让你改指令树吗，dn下有多少个子指令了；都改成游戏内UI了，怎么人口还是要指令」（「人口」= 「入口」）+ m03784「还有添加引导教程，以及HUD辅助/增强系统等」。三个澄清问题的回答：① 指令树力度 = **收成 4 个顶层 + 旧路径保留但隐藏**；② 主入口键 = **P**；③ 教程形态 = **首次打开游戏内的可视化UI编辑器，分步引导，可跳过 + 可重来 + 覆盖广**。
- **决策 1：先补「入口」再谈「树」。** 实测 `/dn` 下 30 个顶层、598 个节点、339 个可执行叶子，而 10 个 `KeyMapping` 里只有 3 个有默认键。**玩家抱怨的不是指令太多，是能点的东西太少**。所以第一批先做 `TerminalScreen`（默认 P，一屏 14 个入口），把「敲指令」从唯一路径降级为高级用户可选。
- **决策 2：`/dn` 裸指令开终端，而不是新增 `/dn menu`。** 裸 `/dn` 本来就是「我忘了有什么」的时刻，这正是该给终端的时候。实现上利用 `CommandNode.addChild` 的同名节点合并语义（只覆盖 `command` 字段）让客户端 `executes` 压过服务端 `executes(help)`——**已 javap 确证，不是猜的**。
- **决策 3：`/dn admin` 用 `redirect` 镜像，不复制节点树。** 复制 29 棵子树意味着以后每改一个子指令要改两处，必然漂移。`redirect` 让镜像永远指向真实节点；权限也不绕过（`parseNodes` 在进入子节点前调 `canUse`，跳转后走目标节点自己的 requirement）。
- **决策 4：旧路径一个都不删。** `CommandNode.children` 是 private final `Map` 且无 remove API，`LiteralCommandBuilder.build()` 硬编码 `new LiteralCommandNode(...)`，`getCompletionSuggestions` 又遍历父节点所有 children——**「让旧顶层不出现在 Tab 补全里」在纯 Brigadier 层做不到**。强行做要么反射改 private 字段，要么把旧节点挂到隐藏根再 redirect，两种都会在 Forge/原版升级时炸。用户已选「保留但隐藏」，落地方式是**只改 `/dn` 行为 + help 文案 + 主入口 GUI**。
- **决策 5：教程做成独立 `Screen`，不做编辑器浮层。** 三条理由：编辑器是 ModularUI 界面、收到快照会重建整张表单，浮层容易错位；教程要能在没装 ModularUI 的环境里讲清「你需要装库」；先看完再进编辑器比进去被浮层挡住更顺。
- **决策 6：教程状态不写盘。** 只有 `seen` / `replayRequested` / `step` 三个静态字段。写盘会引入「配置损坏 → 教程卡死」的故障面；教程是「这一局新玩家」的体验，重启重来一次不算损失。
- **决策 7：`Esc` 等同跳过。** 教程不该把玩家困住。想重来看 `/dn` → 辅助 → 引导教程，或 `ClientConfigCommand.openTutorial()`（会 `requestReplay()` 再开编辑器，编辑器打开前自动播）。
- **决策 8：撤离点坐标在服务端算好再发。** 客户端只拿 `(centerX, centerY, centerZ, dimension)`，不解析 `box` / `cylinder` 结构——形状是配置细节，以后加新形状只改 `ExtractService.centerOf`，HUD 一行不动。
- **决策 9：只算水平距离，方位角与 Minecraft yaw 同约定。** 撤离点判定本身就是「水平范围 + y 区间」，带 y 会让玩家在山上看山下点位时距离虚高。`bearingFrom` = `atan2(-dx, dz)` 使 0 = 朝 +Z、90 = 朝 −X，HUD 直接相减取模即可。
- **决策 10：跨维度不指引方向。** 维度不符时距离返回 `-1`、方位角返回 `0`，HUD 箭头返回空串、距离显示「其他维度」。指引一个走不到的方向比不指引更糟。
- **决策 11：`HUD 编辑器` 的两个新开关默认开。** 箭头和距离是增强信息，老玩家可能只想看纯列表——给开关但默认开，符合「默认好用、不喜欢能关」。
- **踩坑记录**：① **`build/b8-lang-*.py` 里 `KEY_PAIRS` 每项是三元素元组**（key, zh, en），`[(k, v[idx]) for k, v in KEY_PAIRS[1:]]` 会报 `ValueError: too many values to unpack (expected 2)`，正确写法 `[(item[0], item[idx]) for item in KEY_PAIRS[1:]]`。② **`check-javac.py` 的 stderr 中文在 GBK 控制台是乱码**，但末行 `FILES=... EXIT=... ERRORS=...` 是 ASCII，看末行就够。③ **老测试因设计演进变红时，先判断是断言该改还是代码该改** —— `w12CommandTreeRaidBombWithoutAdmin` 断言 `/dn admin` 不存在，B8 把它加回来了，改断言（并升级成「redirect 目标 `==` 真实节点」的强断言）而不是删掉这个功能。④ **`runGameTestServer` 仍不能只加 `--offline`**（缺 `net.minecraftforge:srgutils:0.4.11`），B8 两次都是联网跑的。
- **验证**：`python build/check-javac.py` 到 `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` 到 `All 449 required tests passed :)`（`run/logs/latest.log:205`，2026-11-16 13:36:46，445 到 449 = `ExtractServiceTests` 新增 4 例）；`python build/lang-check.py` 到 1396/1396 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,029,271 B / 1534 条目；协议仍 `dn6`，注册项仍 84（B8 未新增网络包）。

### D-48 B7 第四项「自有容器界面迁 ModularUI」经用户拍板取消（2026-11-16）

> ⚠️ **2026-12-06 追注（B12-B）**：本条决策的前提「`client/modularui/` 下的配置页照旧用 ModularUI」已被 **D-69** 推翻——整个库已在 B12-B 删除，配置页全部改成自绘。本条仍然有价值的部分是它的**成本判断**（「迁界面」与「迁容器」是两件事、路线 1 约 3300 行与路线 2 差一个量级）——那个结论依然成立。

- **来源**：用户 m02169「还有迁移游戏原版UI到modularui」→ m02243 定为 B7 最后一项 → B8 完成后用户 m04761「完成B7 最后一项」→ 取证后请示，用户 **m04866 原话「那算了不迁了」**。
- **决策 1：不做。代码一行未改。** 取证成本已付（约 40 分钟 javap + 源码通读），结论沉淀在本条，避免以后有人再走一遍同样的路。
- **决策 2：技术结论——ModularUI 的「真槽位」只能活在 `ModularContainerMenu` 里。** `brachy/modularui/screen/ModularContainerMenu.java:67` 的构造器
  `public <T extends GuiData> ModularContainerMenu(int containerId, Inventory playerInv, @Nullable FriendlyByteBuf data)` 方法体第一句就
  `throw new IllegalArgumentException("Do not open the modular container the forge way. Use an UIFactory!");` —— 不能用 Forge 的 `player.openMenu(...)` 打开，
  必须走 `SimpleUIFactory` / `GuiManager`。而 `ModularScreen.getContainer()`（`ModularScreen.java:672`）会对非 `ModularContainerMenu` 直接强转抛 `ClassCastException`。
- **决策 3：迁移范围的两条路，成本差一个量级。**
  - **路线 1（纯客户端界面）**：工作台总览 425 行 / 制造台 379 / 交易行 671 / 特勤处 357 / 战局大厅 624 / 安全锁 420 / 电脑解密 416 ≈ 3300 行。这些 `extends Screen` 无真实槽位，
    `isClientOnly()` 经 `!isContainerScreen()` 短路为 true，不碰 `getContainer()`、不需要同步处理器——**与现有 `GenericConfigScreen` 完全同路，风险低**。
  - **路线 2（含槽位容器）**：仓库 `WarehouseScreen` 1352 + `WarehouseMenu`（12 行滚动视口、原位替换槽位）、装备 `GearScreen` + `GearMenu`、钥匙包 `KeyPackScreen` + `KeyPackMenu`，
    需整体换成 `ModularContainerMenu` 子类 + `ModularSlot`/`ItemSlot` 绑定 + 重做 Shift 点击分组 + 重做我们的滚动视口与出售模式多选拖选。**这不是「迁界面」，是重写容器子系统**。
- **决策 4：用户选择「都不迁」。** 已取证并如实呈报两条路的成本差异（含「先迁 1-2 个当样板」的中间选项），用户明确回答「那算了不迁了」——不是「以后再迁」，是**取消**。
- **决策 5：B7 至此四项全部收口。** 配置编辑器（✅ 已完成并提交 `dce6289`）、撤离点工具 + HUD 增强（✅ 已随 B8 完成）、指令树改造（✅ 已随 B8 完成）、界面迁移（**用户取消**）。
- **保留的既有资产**：`client/modularui/` 下 7 个类不动（配置页照旧用 ModularUI）；`DnUiTheme` / `DnPanelTheme` 两套自绘主题继续服务仓库/装备/交易行等界面；`ModularUI` 仍是必需前置（`mods.toml` `mandatory=true`），因为配置页依赖它。
- **踩坑记录**：① **「迁界面」和「迁容器」是两件事** —— 先确认目标类是否 `AbstractContainerScreen`，再谈迁移方案；`Screen` 能迁、`AbstractContainerScreen` 不能。② **`IVanillaSlot` 全库唯一实现是 `ItemSlot`**（`grep -rln "implements.*IVanillaSlot"` 只有一处），它是画槽的控件不是 MC 的 `Slot`；真正能 `addSlot` 进菜单的是 `ModularSlot extends SlotItemHandler`，但那个菜单必须是 `ModularContainerMenu`。③ **`brachy.modularui.widgets` 下没有 `ScrollPanel`**，滚动只有 `ListWidget` / `Grid` —— 仓库那种「12 行视口 + 原位替换槽位」在 ModularUI 里没有现成等价物。
- **验证**：本条不涉及代码，`git status --porcelain` 保持干净（HEAD = `86c2d4e`）；仅文档改动。


- **踩坑记录**：① **`runGameTestServer` 不能只靠 `--offline`** —— `minecraftCopy` 配置要 `net.minecraftforge:srgutils:0.4.11`，只在联网时下载过，离线跑报 `No cached version available for offline mode`；`build` / `compileJava` 才是离线稳的。② **`WorldRuleService.enabled(String, WorldFeature)` 不存在** —— 只有 `enabled(Level, ...)` 与 `enabled(ServerLevel, ...)`，按维度 id 查要用 `enabledByDimension(String, WorldFeature)`（首跑 4 处「找不到符号」就是照记忆写出来的）。③ **`build/patch_src.py` 的 `patch_many` 必须按文件累积应用** —— 第一版每条各读一次原文件，后一条覆盖前一条，`b6-wire-lore.py` 因此只落了最后一条，要用 `b6-wire-lore2.py` 补。④ **`node` 不在 bash 的 PATH 里** —— 必须用 `/c/Program Files/nodejs/node.exe`。⑤ **AGENTS.md 有 65536 B 硬预算** —— 加 B6 摘要前它已 63,380 B，先把 W19–W23 五节（20,253 B）压成指针行（省 18 KB），否则新摘要在系统提示里会被静默截断。
### D-49 B10 配置编辑器「多文件页永远打不开」修复 + 终端改版为配置中心（2026-11-16）

- **来源**：用户 m04939 截图（编辑器打开 `raid` 页只有标题与「正在读取…」，底部「收到的快照不是当前页（raid），请重试」，字段一个不渲染）+ m04941「把"三角联结：物品"和"三角联结标记棒"统一一下，该删删，该改改；把界面的"点击进入·p键..."这种无用小字删了，终端不用留功能的入口，他的重点是配置，通用配置编辑器用不了一直如图，能否精细化终端的配置功能」。
- **决策 1：这是 bug，不是界面问题，先修数据链再谈排版。** 用户说「用不了一直如图」，先看截图那句「收到的快照不是当前页」——那是 `GenericConfigScreen.onUpdate` 的早退分支，说明 `applySnapshot()` 从未执行。顺着这条线往上找，根因在服务端与客户端对 `fileId` 的认知不一致，与 ModularUI 渲染无关。
- **决策 2：`matches` 对空 file 放宽为「只比页」。** 语义是「服务端替我挑的，我认」。非空 file 仍精确比对——那是防快速切页时旧回执盖新页的闸门，不能一起放宽。只放宽 `matches` 不够：`fileId` 空串会继续流向保存/切文件/数组增删，`CfgSchemaProvider.resolve` 对目录型 `file` + 空 id 返回 null → 「配置文件路径不合法」。所以 `onUpdate` 与 `tickEdit` 都要在匹配后**把服务端回传的 `fileId` 认下来**，三处缺一不可。
- **决策 3：失败文案从「不是当前页，请重试」改成「等待 X 的快照…」。** 原文案把「服务端选了别的文件」这种正常情况说成错误，误导排查方向。等待态就是等待态。
- **决策 4：终端砍掉功能段，只留配置。** 用户原话「终端不用留功能的入口，他的重点是配置」。功能入口（仓库/工作台/特勤处/交易行/搜打撤/爆破）本来就有各自按键与 `/dn admin open`，塞进终端只是重复。腾出的位置给 18 个配置页——这才是用户真正打不开、真正需要一屏直达的东西。
- **决策 5：18 页按使用场景分三组，不按字母也不按文件目录。** 战局（raid / bomb / matchglobal / extract）、物品与数值（loot / value / ballistic / magazines / puzzle / trade / gridclass / upgrade / sizes）、系统（worldrules / lore / safebox / dfs / workbenches / door）。分组依据是「管理员在什么情境下会一起改这几页」，不是目录结构。
- **决策 6：终端面板尺寸按最紧窗口算，不按默认窗口算。** 384×222（`COLS=4` × `BTN_W=90` + 间距 + 内边距）。GUI 缩放 2 下的 854×480 窗口虚拟分辨率是 427×240，宽高各剩 40 余 px——**再加一行就会溢出**。这个数字写进常量注释，扩内容前先算。
- **决策 7：删掉终端所有提示文字，不只删用户点名的那句。** 底栏「点击进入 · P 键随时打开 · Esc 关闭」连同 `KEY_HINT` 常量一起删。按钮本身就是「点我」的意思，再写一遍是噪音；P 键在按键设置里，Esc 是原版常识。
- **决策 8：创造页不改名，只删死键。** 实测三页早已是「三角联结：物品」/「三角联结：标记棒」/「三角联结：分级弹药」（`aeb012b` 时就带冒号），用户看到的不一致来自旧客户端缓存——**不能因为缓存造成的错觉去改本来正确的东西**。真正该删的是零引用的 `itemGroup.deltanexus`（= 「三角联结」）：留着会诱导以后有人写成第四个不一致的名字。
- **决策 9：为这条 bug 单独加一条 GameTest，而不是靠手测。** `emptyFileIdMeansServerPicks` 守住三条语义：空 file 只比页、非空 file 仍精确比、`ClientCfgState.fileId()` 保持服务端回传真值。这类「两端认知不一致」的 bug 手测很容易漏（单文件页不触发），必须有断言兜着。
- **踩坑记录**：① **`check-javac.py` 要判 `EXIT` 不是 `ERRORS`** —— 本轮 lambda 捕获非 final 局部变量报的是 `FILES=491 EXIT=1 ERRORS=0`，只看 `ERRORS=0` 会误判成通过；真错误行要 `open("build/check-javac.log","rb").read().decode("gbk",errors="replace")` 再写 UTF-8 文件才读得出来。② **lambda 里捕获的局部变量必须 final** —— 第一版写成 `String file = pendingEditFile; ... file = ClientCfgState.fileId();` 直接编译失败，改成「先算 `pendingFile`，再 `final String file = pendingFile`」。③ **Python 读中文源码 dump 到 GBK 控制台必乱码** —— 一律写 `build/aN.txt`（UTF-8）再 `read`。④ **服务端「替客户端做选择」必须让客户端知道** —— 这类静默回填在多文件、多默认值的场景里是系统性隐患：客户端拿原值比对永远不等，且失败点会跑到很远的地方（渲染层）才暴露。
- **验证**：`python build/check-javac.py` 到 `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` 到 `All 450 required tests passed :)`（`run/logs/latest.log:284`，2026-11-16 14:25:54，449 到 450 = `emptyFileIdMeansServerPicks` 1 例）；`python build/lang-check.py` 到 1384/1384 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,029,344 B / 1534 条目；协议仍 `dn6`，注册项仍 84（B10 未新增网络包）。

### D-50 B10b：配置编辑器三缺陷修复 + 搜打撤完整教程（2026-11-16）

- **来源**：用户 m05318「你把搜打撤在一个大类完整的一个配置教程给我：包含，至少要配置的系统，每个系统至少要配置的选项，可以配置的选项，每个内容都至少有一个，比如，至少教人创建一个战局，一个撤离点。不是那一种大致讲几句就没有的空话，而是真正有用的教程」。写教程时逐条核对源码，发现三处真实缺陷。
- **决策 1：schema 字段类型必须与 `fromJson` 实际接受的一致，这是硬约束不是风格问题。** `hooks.*` 声明成 `text` 而实际是字符串数组 → 编辑器把数组渲染成紧凑 JSON 字符串 → 用户一改就把整个 `JsonArray` 替换成字符串 → `stringList` 只认 `isJsonArray()` 返回空表 → **命令全丢且往返校验查不出来**。改用已存在的 `commandList` helper（`bomb()` 页早就这么写，`raid()` 没跟上）。
- **决策 2：给「schema 漏字段」补一条反向校验测试，而不是只把漏的字段填上。** 覆盖率 100% 是假象——`CfgSchemaDiff.coverage` 的分母来自 schema 自己，漏掉的字段永远不进分母。`raidSchemaCoversEveryWrittenKey` 改用 `RaidDefinition.defaultJson` 的实际键集做反向校验，以后任何「文件里有、schema 没有」的键都会让测试红。
- **决策 3：把 `rebased` 的路径重挂逻辑抽成纯函数 `CfgJsonPath.rebasePath`，而不是就地改界面类。** 理由：`GenericConfigScreen` 带 `brachy.*` 依赖，专用服务端跑不了 GameTest，逻辑藏在里面就永远测不到。抽出来后 6 条断言一次覆盖对象子字段 / 标量数组 / 字典值 / 深层路径 / 空父路径 / 端到端读取。
- **决策 4：`rebasePath` 空父路径时保留元素自身路径，绝不返回空串。** `CfgJsonPath.set(root, "", value)` 把空串当成「原地替换根」，一次误写就抹掉整份配置。这条是 GameTest 首跑红出来的，不是预防性设计——**测试抓到了一个真实的破坏性隐患**。
- **决策 5：`appendMap` 补「字典的值是数组/字典」分支。** `team_extract_points` 的值是 `["north_gate"]`，原来只有 OBJECT 和「其它 → leafControl」两分支，数组值直接画不出来。
- **决策 6：教程里「改不了」的字段一律改成「编辑器 / Web / 改 JSON 三条路」，不再给不存在的指令。** `MatchCommand.applyEdit` 的 switch 只认标量，`extract_points` / `spawns` / `spawner_groups` / `hooks.*` 一律返回 false。原先教程里 5 行 `/dn raid edit ... spawner_*` 全部改掉。
- **决策 7：教程加一节「编辑器能改到什么程度」。** 用户要的是「真正有用的教程」，那就必须讲清边界：标量✅ / 嵌套对象✅ / 数组增删✅ / 字典增删✅ / 数组项改名⚠️不支持 / 自由对象⚠️只读展示。含糊其辞比不写更糟。
- **踩坑记录**：① **写配置教程必须先跑真实配置再动笔** —— 本轮三处错误全是凭 `edit` 的字段名列表推的，实际 switch 根本不认数组。② **切 Java 方法体用花括号深度，别用正则匹配缩进闭合括号** —— 方法内部有同缩进的嵌套块，正则会切错。③ **复现 bug 用只读探针**（`build/ProbeHooksBug.java` / `ProbeRebase.java`）—— 比改代码试错快，且留下可复跑证据。④ **中文 dump 到 GBK 控制台必乱码** —— 一律写 UTF-8 文件再 `read`。
- **验证**：`python build/check-javac.py` 到 `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` 到 `All 453 required tests passed :)`（`run/logs/latest.log:200`，2026-11-16 15:22:10，450 到 453 = `B7ConfigSchemaTests` 新增 3 例）；`python build/lang-check.py` 到 1403/1403 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,032,550 B / 1534 条目；协议仍 `dn6`，注册项仍 84（B10b 未新增网络包）。

### D-51 「加入」死锁修复（`joinWindowOpen` 语义纠正 + 自动开局）与创造页合并为单页（2026-11-16）

- **来源**：用户 m06735 截图（搜打撤大厅 `factory`「未开始 / 0/16 / --」，点「加入」无反应）+ m06737「无法进入；我不是把创造标签页物品和标记棒合并吗」+ m06802「合成一个页,叫：”三角联结：辅助工具“」。`ask_user_question` 两问的回答：加入方式 = 「点加入就自动开一局（推荐）」、单人开局 = 「保持需要点「准备」（推荐）」。
- **决策 1：`MatchStatus.joinWindowOpen()` 改成 `NOT_STARTED || RUNNING`。** 旧实现只认 `RUNNING`，把「还没开局，进来准备」的 IDLE/QUEUED 当成「不许进」——语义搞反了。**只有 RUNNING 需要 mid_join 窗口**（进行中乱进会破坏战局），未开始本来就该允许加入。
- **决策 2：`joinable` 显式写成三个合取项**，而不是复用 `inMidJoinWindow` 的「非 RUNNING 返回 false」：
  `!instanceIsFull(instance) && status.joinWindowOpen() && (status != RUNNING || inMidJoinWindow(instance, nowMs))`。
  把「无实例」当「未满」（`instanceIsFull` 对 null 返回 false），因为无实例时自动开局正是要做的事。
- **决策 3：`enabled` 守卫放在自动开局路径（`C2SMatchJoinPacket.autoStart`），不放进 `MatchRegistry.start`。** `start` 的三道闸故意不含 `enabled`，因为管理指令 `/dn raid start` 要保留「手动强开禁用战局」的能力。**契约拆两层：定义可见性（大厅过滤）与自动开局门槛（玩家点加入）。** 这条是测试首跑红之后才想清楚的——测试原本断言「`enabled=false` 开不起来」，那会误伤管理指令。
- **决策 4：单人开局仍需手动点「准备」。** 不自动 `ready`，避免「点一下加入就被丢进 10 分钟战局」。
- **决策 5：创造页合并保留注册名 `items`，只改标题语言键。** `REGISTRY_ID` 是注册表键（存档/数据包引用），改它没有玩家可见收益；玩家看到的是 `TITLE_KEY`。删 `TOOLS_REGISTRY_ID` / `TOOLS_TITLE_KEY` / `TOOLS` 整个 `RegistryObject`，九根标记棒按 B6 四组顺序连同绑定器全放进一页。
- **决策 6：`accept(Output, RegistryObject<Item>)` 保留「单个物品缺失只跳过」的容错。** 合并后一页 10 个物品，任何一个注册失败都不该让整页构建失败（`CreativeModeTab` 构建期抛异常会连带整个注册失败）。
- **踩坑记录**：① **`RaidDefinition` 在 `com.deltanexus.system.match.raid` 包，不在 `match.core`** —— 写全限定名猜错时 `check-javac` 报「找不到符号」，但 `ERRORS=0` + `EXIT=1`，**必须看 EXIT 不看 ERRORS**；② `build/check-javac.log` 是 GBK 且中文已被替换成 `锟斤拷`，`decode('gbk', errors='replace')` 救不回来，只能读 ASCII 部分；③ **测试红了先问「是代码错还是断言错」** —— 本轮首跑红在 `enabled=false 的定义不应能开局`，实际是断言在测 `MatchRegistry.start` 本该允许的行为，改断言不改代码；④ `MatchLobbyEntry.notStarted(...)` 是「零值构造器」（不知道上限无法判满，joinable 恒 false），断言真实大厅行为必须走 `MatchLobbyService.entry()`。
- **验证**：`python build/check-javac.py` 到 `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` 到 `All 454 required tests passed :)`（`run/logs/latest.log:66` / `:199-200`，2026-11-16 16:02:59，453 到 454 = `MatchRegistryTests` 新增 1 例）；`python build/lang-check.py` 到 1402/1402 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,033,869 B / 1534 条目；协议仍 `dn6`，注册项仍 84（B10c 未新增网络包）。

### D-52 大厅人数改为「服务端主动广播 + 客户端低频兜底」；加入不再立刻传送（2026-11-16）

- **来源**：用户 m06261「C:\MC\.minecraft\versions\DeltaNexusTest 可以加入了，但是人数还是0/16，准备之后也是0/16,加入之后不要传送到出生点，而是等对局开始后统一传送」。
- **决策 1：人数刷新用「广播为主 + 轮询兜底」，不用「客户端每次操作后自己拉一次」。** 客户端主动拉只能覆盖「我自己做的操作」，覆盖不了「别人准备」「服务端重启后实例状态变化」；纯轮询又会把延迟写死在轮询间隔里。两者都要，主路径是广播。
- **决策 2：广播必须走 `PermissionManager.canUseFeatures` 同一条权限线。** `C2SMatchListQueryPacket.handle` 对无权限玩家**直接 return 不回包**；如果广播不判权限，就等于给无权限玩家开了一条侧信道，把本来拒绝给他的数据主动塞过去。
- **决策 3：`joinable` 的语义拆成「定义可见性」与「自动开局门槛」两层，`MatchRegistry.start` 保持不拦 `enabled`。** 管理指令 `/dn raid start` 要保留「手动强开禁用战局」的能力；玩家点加入这条路径则在 `autoStart` 里拦 `enabled`。把 `enabled` 加进 `start` 会让管理员失去救援手段。
- **决策 4：传送时机抽成纯函数 `MatchEvents.shouldTeleportOnJoin(MatchPhase)`。** 理由与 D-50 的 `CfgJsonPath.rebasePath` 一致：界面/事件类带 MC 依赖跑不了 GameTest，纯函数能对全枚举直接断言。当前契约是「只有 `RUNNING`（中途加入）才立刻传送」，将来若要放开 `PREPARING` 只改这一个方法 + 一条断言。
- **决策 5：`MatchEvents.teleportToSpawn` 由 `void` 改 `boolean`。** 「统一传送」需要知道实际送走几人（有人掉线、没有出生点、维度未加载都是合法失败），只靠日志猜不出数量。
- **决策 6：背包快照与 `hooks.on_join` 留在 `afterJoin`，不跟着传送一起搬走。** 它们描述「这个人进局了」，与「人放在哪」正交；搬走会导致「等待开局期间背包没快照 → 撤离结算把带入物品当战利品」。
- **决策 7：爆破侧同理由改，`msg.dn.bomb.join.spawned` 只在真的传送了才发。** 原来无论阶段都发「已传送至本队出生点」，改成等待后必须换文案，否则玩家会以为传送坏了——新增 `msg.dn.bomb.join.waiting` / `msg.dn.match.join.waiting`。
- **踩坑**：① `MatchEvents` 里 `teleportToSpawn` 有三处调用（`afterJoin` / `onPlayerRespawn` / 新增的 `onServerTick`），改签名要一起看；② `MatchLobbyScreen.tick()` 必须调 `super.tick()`；③ 新增 lang 键要「键不得已存在」+「zh/en 键集相等」双断言，只断言一个会在另一边留裸键。
- **验证**：`python build/check-javac.py` 到 `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` 到 `All 455 required tests passed :)`（`run/logs/latest.log:288-289`，2026-11-16 16:30:02，454 到 455 = `MatchRegistryTests.b10dTeleportOnlyOnRunning` 1 例）；`python build/lang-check.py` 到 1404/1404 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,036,239 B / 1534 条目；协议仍 `dn6`，注册项仍 84（B10d 未新增网络包）。

## D-53 B10e：占位符路径匹配 + 撤离点规范化 + 开局倒计时（2026-11-16）

- **来源**：用户 m06619「默认的数据在编辑器是不显示还是没有，为什么我把判定形状从box改成cy之后保存又给我变成box，开局倒计时要有提示，可以说聊天框或者弹窗，撤离点撤不出去等等」——四条反馈。
- **决策 1：`findField` 必须支持占位符，且段数必须相等。** schema 里字典值的子字段路径是**模板**（`points.<id>.shape`），客户端渲染时用**真实键名**（`points.example.shape`）。旧实现 `path.equals(field.path())` 完全相等 → `applyEdits` 一条都找不到 → `Result.fail("未知配置项: …")` → **整批不写盘** → 玩家看到「保存后又变回 box」。改成 `pathMatches` 逐段比对，`<id>` / `*` 视为占位符。**段数不同必须直接 false**：否则 `points.<id>`（段数 2）会匹配 `points.example.shape`（段数 3），子字段会被写到父对象上，比不匹配更糟。
- **决策 2：`pathMatches` 必须 `public`。** GameTest 在 `com.deltanexus.system.test` 包，包级私有时 `check-javac` 报 10 条「不是公开的，无法从外部程序包中进行访问」。这是纯字符串函数，暴露没有副作用。
- **决策 3：`CfgSchemaDiff.rebased` 改成委托 `CfgJsonPath.rebasePath`，不留第二套实现。** B10 只修了 `GenericConfigScreen.rebased`（界面侧），`CfgSchemaDiff.rebased` 是另一套自己写的「取最后一个 `.` 之后的叶子名」逻辑，导致「界面能读到值、保存时 diff 拼出别的路径」。两处逻辑必须共用同一实现，否则下次改一处又会分裂。
- **决策 4：`normalizeExtractPoints` 在 `roundTripProblem` 之前跑，并且 `applyEdits` 与 `mutateMapKey` 都要调。** `ExtractPoint.fromJson` 对坏数据的处理是「整点跳过 + 一行 warn」，而 `roundTripProblem` 原来对 `extract` 落 `default: return null` → **「保存成功但撤离点从内存里消失」完全可以发生**。规范化放在往返校验之前，才能让校验看到「玩家真正会得到的形态」；`mutateMapKey` 也要调，因为「+ 新增键」建出来的是全空骨架（`shape` 空串 → 整点被丢）。
- **决策 5：box ↔ cylinder 互转取外接圆，不取内切圆。** `radius = sqrt(halfX² + halfZ²)` 是矩形对角的一半，覆盖范围略大于原框。理由：撤离点判定「明明站在框里却判定不到」是玩家最难理解的失败；反过来「范围略大」只是稍微好撤一点，不会让人卡住。同理 `boxFromCylinder` 用 `cx ± radius` / `cy … cy+height`。
- **决策 6：`roundTripProblem` 补 `case "extract"`，逐点跑 `ExtractPoint.fromJson`。** 校验的判据必须是**真实的解析器**，不是「JSON 长得对」——只有这样「保存后会被丢弃」才会在保存那一刻报出来，而不是等玩家进战局才发现撤不出去。
- **决策 7：开局倒计时抽成 `MatchInstance.secondsToStart` 纯函数，`IDLE`/`QUEUED` 返回 `-1` 而不是 `0`。** `-1` 的语义是「没有确定的开局时间」（还在等人准备），界面据此显示「等待玩家准备」；返回 `0` 会被读成「马上开始」，是假倒计时。纯函数理由同 D-50 的 `rebasePath` / D-52 的 `shouldTeleportOnJoin`：GameTest 能对全枚举断言。
- **决策 8：倒计时挂在 `onServerTick` 的双参重载里，不进原循环。** 原循环带 `if (phase == previous) { continue; }`，**只在阶段切换那一 tick 执行一次**；倒计时需要每秒都跑。所以拆重载：单参版委托双参版，双参版先 `broadcastStartCountdown` 再进原循环。`DeltaNexus` 传统一时间戳。
- **决策 9：倒计时走 actionbar，只有 10/5/3/2/1 秒额外发聊天框。** 每秒刷聊天框会把记录刷满；actionbar 在准星下方、不占聊天记录。最后几秒额外发聊天是为了「切出去回来还能看到」。
- **决策 10：「默认值」不填进输入框，改成标签后缀 `§8（未设置）`。** 填进去就分不清「文件里写的是 box」和「文件里没写、程序按 box 兜底」；数字字段更糟——`stay_seconds` 填 0 看起来像「玩家设成 0 秒」，实际语义是「没配，用 5 秒」。判据用 `baseline`（服务端下发的原始值）而不是 `draft`（用户正在编辑的值）。
- **踩坑**：① **`textOr` 的 fallback 只是返回值、不写回文件** —— `normalizeExtractPoints` 第一版 `String shape = textOr(point, "shape", "box")` 然后判「不是 box 也不是 cylinder 就写 box」，空串被读成 `"box"` 于是判定成立、空串原样留在文件里；首跑红 `extractnormalizekeepspointsalive failed! 新增键的 shape 应补成 box`。必须先 `isBlankText` 单独判空串。② `pathMatches` 写成包级私有时 `check-javac` 报 `ERRORS=0` + `EXIT=1`（错误行没被脚本过滤规则捕获，**必须看 EXIT**，真错误行要 `open("build/check-javac.log","rb").read().decode("gbk",errors="replace")` 再写 UTF-8 才读得出）。③ `TextFieldWidget` 在 ModularUI 3.3.1 **没有 placeholder 能力**（`C:\CodeSpace\Java\modularUIdocspipi-index.tsv` 与 `.lib/ModularUI-3.3.1-src` 源码 grep `placeholder` 均无命中），想显示灰字只能靠标签后缀或 tooltip。
- **验证**：`python build/check-javac.py` 到 `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` 到 `All 458 required tests passed :)`（`run/logs/latest.log:204-205`，2026-11-16 17:35:41，455 到 458 = `B7ConfigSchemaTests` 3 例）；`python build/lang-check.py` 到 1407/1407 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,044,196 B / 1534 条目；协议仍 `dn6`，注册项仍 84（B10e 未新增网络包）。

## D-54 B10e2：配置编辑器加固——占位符绝不落盘 + 错误必达 + 空集合可见（2026-11-16）

- **来源**：用户 m07170「你健壮一下它」（承接 m07160「我知道了……局内的编辑器空都是空的，是不是代表着，编辑器本身有问题」）。
- **决策 1：服务端必须自己拦占位符，不能只靠客户端不出错。** 客户端重挂 bug 曾把 `points.<id>.box.min_x` 原样写盘，在 `extract/points.json` 里造出一个键名就叫 `<id>` 的撤离点。客户端修好了不代表以后不会再犯（新页面、新分支、别的前端都可能拼错），而**落盘是不可逆的**。所以在 `applyEdits` / `mutateArray` / `mutateMapKey` 三处入口各加一道 `hasLiteralPlaceholder` / `isPlaceholderSegment` 判定，宁可报「这是编辑器缺陷，请反馈」也不写坏文件。
- **决策 2：`hasLiteralPlaceholder` 只认「整段是占位符」，不认嵌在别的字符里的尖括号。** `points.a<b.shape` 里的 `a<b` 是合法键名，误判会让正常配置存不进去。判定与 `pathMatches` 里的 `isPlaceholderSegment` 共用同一函数，两处语义天然一致。
- **决策 3：历史坏键要主动清，不能只拦住新的。** 用户机器上已经中招了。`normalizeExtractPoints` 开头 `points.keySet().removeIf(CfgSchemaProvider::isPlaceholderSegment)` —— 这种键本来就会被 `ExtractPoint.fromJson` 整点跳过，留着只会让玩家在编辑器里看见一个「配了但没用」的条目。
- **决策 4：`snapshot` 只清内存副本，不偷偷写盘。** 读接口改文件违反最小惊讶原则，也和多文件页（切文件只读）的语义冲突。玩家下次点「保存」时 `applyEdits` 会把同一份规范化结果落盘，坏键顺带消失——**修复时机交给用户的显式动作**，这与 `snapshot` 原有的「文件不存在时回落默认、写盘仍要玩家点保存」是同一条原则。
- **决策 5：`S2CCfgSchemaPacket` 的错误必须一路传到界面。** 服务端在权限不足 / 未知页面 / 往返校验失败时靠 `errors` 传达原因，而 `ClientHandler` 原来走 5 参 `ClientCfgState.set`（内部传 `List.of()`）**把 errors 整个丢了**。玩家只看到一张空表单，一个字都不解释——这是「编辑器都是空的」观感的一半来源。改成 6 参重载。**教训：加了「错误也要回包」的服务端逻辑，必须 grep 客户端那端到底读没读。**
- **决策 6：空集合要有一行说明，战局页的 `extract_points` 还要说清后果。** 原来空数组只画「§6 标题 §7(0 项)」+「§a+ 新增一项」，与「读取失败」在视觉上完全一样。通用文案用 `gui.dn.cfg.empty.list` / `.map`；`raid` 页的 `extract_points` 用专门的 `gui.dn.cfg.empty.extract_points`，因为 `ExtractService.tick` 里 `if (pointRefs.isEmpty()) { continue; }` 会让整个战局一个点都不追踪。
- **决策 7：枚举越界不静默改写。** `enumButton` 原来 `int index = options.indexOf(current); String next = options.get((index + 1) % options.size());` —— `indexOf == -1` 时 `(-1+1)%size == 0`，点一下总是跳到 `options[0]`（`shape` 会跳回 `box`），而 `statusText` 只显示「已改：X = box」，玩家不知道自己的值被吞了。现在先提示「当前值 X 不在可选项里，点一下会改成 Y」。
- **决策 8：`mutateArray` 也要补规范化。** 原来只有 `applyEdits` 与 `mutateMapKey` 在 `roundTripProblem` 之前跑 `normalizeExtractPoints`。任何写盘路径都必须过同一道规范化，否则「某条入口漏了」就是下一轮的事故。
- **踩坑**：① **`hasLiteralPlaceholder` 写成包级私有时 `check-javac` 报 9 条「不是公开的」** —— 与 B10e 的 `pathMatches` 是同一个坑，**第二次踩**。以后「要给 GameTest 断言的新纯函数」一律 `public`，别等编译报错再改。② `patch_src.patch_many` 返回 **`int`**（0=成功 / 1=失败），`if not ok` 会永远成立（`0` 是 falsy）→ 必须 `rc = patch_many(...)` 再 `if rc != 0`。③ `docs/STATUS.md` 的「最近更新」行前缀是 **`> `**（引用块）不是 `| `（表格），用 `| 最近更新：` 当锚点会 `hits=0`。④ Python 读中文源码 `print` 到 GBK 控制台必乱码，一律写 `build/aN.txt`（UTF-8）再 `read`。
- **验证**：`python build/check-javac.py` 到 `FILES=491 EXIT=0`；`mc_gradle runGameTestServer --console=plain` 到 `All 460 required tests passed :)`（`run/logs/latest.log:211-212`，2026-11-16 18:52:30，459 到 460 = `B7ConfigSchemaTests.literalPlaceholdersNeverReachDisk` 1 例）；`python build/lang-check.py` 到 1410/1410 PASS；`mc_gradle build --offline --no-daemon` 出 jar 4,047,433 B / 1534 条目；协议仍 `dn6`，注册项仍 84（B10e2 未新增网络包）。

## D-55 B10f：进编辑器之前先选文件——多文件页不许替玩家猜（2026-11-16）

**来源**：用户 m07554「还是不行，例外能不能在编辑战局之前给个选择要编辑的战局的界面，终端里面战局的各项还是空」（承接 m07160「编辑器本身是不是有问题」、m07170「你健壮一下它」）。

### 决策

1. **多文件页（真实文件数 > 1）进编辑器之前必须先问「改哪一个」，不许替玩家猜。**
   服务端「没指定就用第一个」的兜底本身不算错，错在**第一个是字母序第一个**：`example` 永远排在
   `factory` 前面，而示例文件天生内容最少（1 个出生点 / `extract_points: []` / `hooks` 全空）。
   玩家一进去满屏空值，只会得出「编辑器坏了」的结论——这轮用户报的就是这个。
2. **「要不要问」抽成纯函数 `CfgSchemaProvider.needsFileChoice(List<String>)`。**
   理由同 D-53 的 `rebasePath`：`GenericConfigScreen` / `ClientConfigCommand` 带 `brachy.*` 依赖，
   专用服务端与 `runGameTestServer` 跑不了，只有不碰 MC 类型的静态方法才能被 GameTest 直接断言。
3. **单文件页面的约定是「只含一个空串」，空串不是文件。** `listFileIds` 对单文件页返回
   `List.of("")`，所以判定不能写 `size() > 1` 就完事，必须数**非空**项。
4. **选择界面自绘，不用 ModularUI。** 它出现在编辑器**之前**，缺库时也必须能开；
   风格与 `TerminalScreen` 对齐（`DnUiTheme.drawPanel` + `BACKDROP` 压暗 + 悬停高亮 + 点面板外关闭）。
5. **分叉排在「首次播放教程」之前。** 否则教程播完就把人送进服务端挑的 `example.json`，
   玩家选的文件白选——顺序本身就是语义。
6. **编辑器标题栏的「切文件」按钮改成弹同一个选择界面。** 原来「点一下循环到下一个」，
   选项一多就找不着；按钮上只写当前文件名，玩家也不知道点它会换文件。
7. **文件名由客户端从 `S2CCfgSchemaPacket.fileIds` 拿，不在客户端硬编码。**
   客户端不加载服务端 schema 类（`PAGE_IDS` 是镜像），文件清单只能靠先发一次空 `fileId` 请求换回来。

### 踩坑

- **`wantedFile` 必须在 `pendingEditFile = ""` 之前捕获。** 原代码是先清空再读，
  超时兜底分支 `wantedFile.isBlank()` 恒真 → 玩家明确点过的文件被丢掉，退回服务端挑的旧值。
- **`fileIds.size() > 1` 与 `needsFileChoice(...)` 不等价**：`listFileIds` 对单文件页返回
  `List.of("")`（size 1），但混着空串的列表（如 `["", "factory"]`）size 2 却只有一个真实文件。
  第一版写成 `size() > 1`，被 `fileChoiceOnlyWhenSeveralRealFiles` 的断言兜住。
- **`run/config/deltanexus/match/raids/` 只有一个 `example.json`** → GameTest 环境里
  `files.size() > 1` 分支永远不会触发。所以把判定抽成纯函数后单独测判定，
  界面本身只能靠 `runClient` 目视（本轮无头环境未做）。

### 验证

`python build/check-javac.py` → `FILES=492 EXIT=0`；`mc_gradle runGameTestServer --console=plain` →
`All 461 required tests passed :)`（`run/logs/latest.log:205-206`，2026-11-16 19:26:04）；
`mc_gradle build --offline --no-daemon` → jar 4,052,336 B / 1535 条目；`python build/lang-check.py` →
1413/1413 PASS；协议仍 `dn6`、注册项仍 84（B10f 未新增网络包）。

---

## D-56 配置编辑器路径：多文件页的 `file()` 是「子目录 + 斜杠」，必须拼进路径

**日期**：2026-11-16　**来源**：用户 m07844「你这还是有问题呀,我用网页端填才行」

### 决策

1. **`CfgSchema.file()` 里 `"raids/"` 的斜杠前部分是真实子目录**，`resolve` 必须 `base.resolve(file).resolve(id + ".json")`。之前把它当「是否多文件页」的布尔标记是错的 —— 一个字段承担两个语义，必有一个被丢掉。
2. **「列目录」与「拼路径」必须共用一个目录**：抽 `resolveFileDir(schema)`，`listFileIds` 与 `resolve` 都调它。两处各写一遍是这次事故的直接成因。
3. **「空 fileId = 用第一个」的语义只许有一处实现**：`public static effectiveFileId(pageId, fileId)`。原来请求侧 `C2SCfgRequestPacket` 自己替换、保存回执侧 `C2SCfgEditPacket.snapshot` 原样透传 → `ClientCfgState.fileId` 被写成空串 → 标题丢文件名、下次保存又变回「没指定」。
4. **`defaultFor` 必须为每个可编辑页给出真实骨架**，不能落 `default: return new JsonObject()`。`raid` / `bomb` 的默认 JSON 一直存在（`RaidDefinition.defaultJson` / `BombDefinition.defaultJson`），只是没人接。
5. **默认骨架的 `id` 取 `effectiveFileId` 而不是写死 `"example"`** —— 否则新建 `factory.json` 会被写成 `id=example`，加载时被当成另一份定义。
6. **留只读探针 `resolveForTest(pageId, fileId)`**：这条链路平时只在界面里体现，靠人眼看截图分不出「文件空」和「路径错」。

### 踩坑（必记）

- **探针复刻界面逻辑时，必须逐行对照产品代码。** `build/ProbeEditorView.java` 自己实现了 `dir.resolve(schema.file()).resolve(fileId + ".json")` —— 探针是对的、产品代码是错的，两者结论矛盾了整整三轮取证（B10e / B10e2 / B10f 都没抓到）。只复刻「读值」不复刻「拼路径」，等于用一个更正确的实现去证明另一个实现没问题。
- **「编辑器显示空」有三种完全不同的成因**，不能混为一谈：① 文件里真的没有这个键（B10e2 已用「（未设置）」区分）；② 打开的是另一个文件（B10f 已用选择界面区分）；③ 路径算错、读的是不存在的文件（本轮）。前两轮的修法都正确，但都不是本轮这条。
- **`git grep` 找「谁读这个路径」时容易只搜 `resolve` 的名字**，而真正的问题是 `resolve` 内部拼错。这类「单点函数内部语义错」只能靠探针断言映射本身，不能靠搜调用点。
- **测试断言要避开「环境里有没有那个目录」**：`resolveForTest("raid", "")` 在测试环境可能返回 null（目录不存在），所以断言写成「有值就必须在 `match/raids/` 内」，而不是「一定非 null」。

### 验证

`python build/check-javac.py` → `FILES=492 EXIT=0`；`mc_gradle runGameTestServer --console=plain` →
`All 462 required tests passed :)`（`run/logs/latest.log:203-204`，2026-11-16 20:42:34）；
`mc_gradle build --offline --no-daemon` → jar 4,054,183 B / 1535 条目；`python build/lang-check.py` →
1413/1413 PASS；协议仍 `dn6`、注册项仍 84（B10g 未新增网络包）。

## D-57 出生点随机：每局重生成种子 + SplitMix64 打散（B11，2026-11-17）

- **背景**：用户 m08885 第 1 条「出生点随机存在问题：不是真随机，连续 2 次进入对局都是同一个出生点」。
- **决策**：`RaidMatchInstance` 新增 `private volatile long roundSeedMs`，在构造器 / `onPhaseChanged` 的 `IDLE → QUEUED` 分支 / `reset(long nowMs)` 三处刷新；`spawnSeed()` 返回它。`SpawnAllocator` 新增 `mixSeed(long)`（SplitMix64 / Stafford variant 13），`weightedRandom` 改 `new Random(mixSeed(seed) + playerIndex * GOLDEN)`。
- **理由一：种子必须每局换，不能复用 `createdAtMs`。** `createdAtMs` 是 `MatchInstance` 的 `final` 字段，而战局实例**是可复用的**——`MatchInstance.leave(UUID)` 在「最后一人离开且非 ENDED」时只 `transition(MatchPhase.IDLE)`，实例仍挂在 `MatchManager` 上，只有 ENDED 分支才 `unregister`。回 IDLE 时 `spawnPoints.clear()` 又让玩家序号归零。所以「同实例 + 同种子 + 同序号」= 每局同一个点，且**只要不走 ENDED 就永远如此**——这不是概率问题，是确定性错误。
- **理由二：`IDLE → QUEUED` 是「新一局开始」的唯一可靠信号。** 构造器只覆盖第一局；`reset` 覆盖管理端重置；只有 `IDLE → QUEUED` 覆盖「打完一局再来一局」这个最常见路径。
- **理由三：光换种子还不够，必须打散。** `java.util.Random` 的种子只经过一次 `seed ^ 0x5DEECE66D` 就进 48 位 LCG，相邻毫秒高度相关。探针实测（4 等权点、2 万个基准时刻，理想同点率 25%）：`gap=1ms` → **100.0%**、1 秒 35.7%、60 秒 17.2%、300 秒 20.0%、600 秒 17.2%；`roll(seed)` 一个完整周期只要 **11163 ms**，最小 delta 出现在 `gap=27670ms`（0.000035689）。SplitMix64 是双射、把相邻输入推到雪崩距离外，打散后六档全测 25.0%–25.6%。
- **为什么选 SplitMix64 而不是 `System.nanoTime()` / `SecureRandom`**：① 不能引入不可复现性——GameTest 与「同一配置重放」都要求确定性；② `SecureRandom` 每局取种有系统调用开销且不可复现；③ SplitMix64 是纯函数、可被单测直接断言（`mixSeed(x) == mixSeed(x)`、`mixSeed(x) != mixSeed(x+1)`），且已被 JDK 的 `SplittableRandom` 验证过。
- **不改的**：`SpawnStrategy.DEFAULT` 仍是 `RANDOM`（B4 决策，改顺序会让所有既有战局在升级那一刻悄悄换掉出生点分布）；`SpawnAllocator.pick` 三参旧签名仍委托 `(RANDOM, null)`。
- **验证**：`All 466 required tests passed :)`（含新增 `roundSeedChangesEveryMatch`：复用实例三局种子三次不同 + 同局内恒定 + `mixSeed` 纯函数性 + 1000 个相邻毫秒种子覆盖全部 4 个点）；既有 `raid_spawn_allocator_weighted`（权重 3/1/1 仍 `counts[0] > counts[1]`）与 `randomStaysDeterministicAndSpread`（仍 4 个不同点）均未破。

## D-58 撤离点范围与标记：服务端算 usable、客户端只上色；图标画在 HUD 层（B11，2026-11-17）

- **背景**：用户 m08885 第 6 条「使用绿（可以撤离）、白（不可以，或需要条件）来显示标注撤离点撤离范围，如果是 box 就渲染边框，如果是圆柱体就在地面上渲染一个圆。玩家可以点击右侧的撤离点来标记，标记之后呢，渲染该撤离点在屏幕上为一个图标 fsq.png，该图标可以穿透方块，并在下面显示距离」。三问澄清（m09194）：标记交互 = **按 V 开独立列表界面点**；绿/白判据 = **该撤离点的条件是否已满足，与玩家站在哪里无关**；屏幕图标 = **只显示标记的那一个**。
- **决策一：`usable` 由服务端算，客户端只上色。** 客户端算不了拉闸状态（那是服务端 `ExtractService.isLeverOpen` 的内存态），也不该为了上色再走一遍物品/货币统计。所以 `S2CExtractionStatesPacket.Entry` 加 `usable` 字段，服务端 `statesFor` 里填 `requirementSatisfied(player, raid, point)`。
- **决策二：`usable` 故意不乘 `inRegion`。** 用户 m09194 明确「绿=该撤离点的条件当前已满足」，判据是**条件**不是**位置**。乘 `inRegion` 会变成「站进去才变绿」，那就成了「你现在能不能撤」而不是「这个点能不能撤」，与用户要的语义相反。
- **决策三：范围框画在世界、标记图标画在 HUD 层，两者不共用渲染路径。** 范围框要**被方块和实体遮挡**（否则玩家分不清框在前面还是后面），所以必须在世界渲染阶段用 `RenderType.lines()`；标记图标要**穿透一切**（用户原话），画在 GUI 阶段最省事——那时深度缓冲已清、屏幕上没有任何世界几何，天然穿透，不需要 `disableDepthTest()`（关深度测试反而会和手上物品、粒子抢层级）。
- **决策四：几何分量用 6 个 double 平铺，不引入多态。** 协议层加 `shape` 字符串 + `g0..g5` 六个 double，而不是两个子类型或 JSON：`box` 用满六个（minX/minY/minZ/maxX/maxY/maxZ），`cylinder` 用前五个（x/y/z/radius/height）、`g5` 恒 0。这样 `Entry` 仍是 record、`encode`/`decode` 仍是平铺读写，客户端 `hasGeometry()` 一个方法就能判「这组数字是不是有效几何」。
- **决策五：旧九参构造保留。** `Entry` 从 9 字段扩到 17 字段，但保留九参构造委托新构造（`shape=""` / `usable=false` / 六个 0）。既有测试与 `sendTo` 的旧路径不用改，且「没有几何」是合法状态（老配置里的撤离点可能没有 shape）。
- **★ 踩坑（必记）：`RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS` 在 1.20.1 不会被每帧派发。** 最初按语义选了它，结果范围框「时有时无、空旷处完全不显示」且零报错零日志。javap 逐字节核实：`LevelRenderer.renderLevel` 只调 `ForgeHooksClient.dispatchRenderStage(Stage, ...)` 六处（`AFTER_SKY` 456 / `AFTER_ENTITIES` 1228 / `AFTER_BLOCK_ENTITIES` 1842 / `AFTER_PARTICLES` 2619+2758 / `AFTER_WEATHER` 2936+3015）；`AFTER_SOLID_BLOCKS` / `AFTER_CUTOUT_*` / `AFTER_TRANSLUCENT_BLOCKS` / `AFTER_TRIPWIRE_BLOCKS` 只能通过 `dispatchRenderStage(RenderType, ...)` 触发，而它只在 `renderChunkLayer` 末尾（offset 789）调用，**没有可渲染区块时整条路径不执行**。旁证：全仓 grep `AFTER_TRANSLUCENT_BLOCKS` 只命中 `RenderLevelStageEvent$Stage.class` 自己——没有任何地方 post 它。改用 `AFTER_PARTICLES`。**教训：枚举常量存在 ≠ 会被派发，选 stage 必须 javap 到 `LevelRenderer` 数一遍调用点。**
- **坐标系核实（同一轮）**：该阶段 `PoseStack` 只含相机旋转、不含平移、也不含投影——`GameRenderer.renderLevel` 把投影矩阵作为**独立参数**传给 `LevelRenderer.renderLevel(...)` 与 `prepareCullFrustum(PoseStack, Vec3, Matrix4f)`，不进 PoseStack。所以画世界坐标前必须 `translate(-cam.x, -cam.y, -cam.z)`；标记图标的投影是 `projection * view * (world - camera)` 再透视除法，`w <= 1e-4` 必须丢弃（相机背后会炸成镜像假图标）。
- **`PoseStack.clear()` 不是判空方法**：javap 确认 `public boolean clear()` 会把整摞 pose 弹掉重建，拿它做判空等于毁掉原版渲染状态。只取 `last().pose()`。
- **验证**：`All 466 required tests passed :)`（含 `extract_states_packet_round_trips_geometry` / `extract_geometry_matches_shape` / `extract_mark_state_round_trips` 三例）；`FILES=496 EXIT=0`；jar 4,079,495 B / 1541 条目（纹理 `assets/deltanexus/textures/gui/extract_marker.png` 2452 B 已进包）。
- **未做**：界面目视手测（无头环境）——**这一条必须下次优先补**，`AFTER_TRANSLUCENT_BLOCKS` 那个坑就是「零报错但永远不显示」，单测抓不到。

## D-59 队伍系统：会话级小队 + 两道人数闸 + 队长转让靠重建对象（B11a，2026-11-19）

- **背景**：用户 m08885 第 2 条要「申请加入别人的队伍 / 离开队伍 / 默认上限 8 人可改 / 人数不符战局要求就无法选地图」；m09717 四项拍板（队伍性质 = 固定小队 + 进局后自动分队**再加一个开关**；队长开始 = **整队一起进局**；战备界面 = **新开独立全屏**；队伍上限 = **服务端全局配置默认 8**）。
- **决策 1：队伍是会话级的，不写盘。** `PartyManager` 与 `MatchManager` 同构（`BY_PLAYER` / `BY_ID` + `ConcurrentHashMap`），服务端重启全部解散。
  - **理由**：持久化要处理三件麻烦事——「队长 30 天没上线，队还占着位置怎么办」「`party.max_size` 从 8 改成 4，超员的队怎么办」「离线成员的 ready 状态算不算」——而收益只有「重启后还记得你和谁组过队」。**代价是重启后要重建队，这与「战局实例重启也清空」一致，不会出现「队还在但战局没了」的半吊子状态。**
- **决策 2：`Party` 与 `MatchTeam` 是两套东西，不许合并。** `MatchTeam` 是局内阵营（服务端自动分配、玩家看不到也改不了、跟实例走），`Party` 是局前社交小队（玩家自建、跨战局存在）。进局时由 `Party.autoAssign()` 决定要不要整队塞进同一个 `MatchTeam`。
  - **理由**：合并会让「玩家想跟朋友一起排但进局后打乱分队」这个需求无法表达——而用户 m09717 明确要的就是「两者都要 + 一个开关自选」。**`PartyManager` 因此不碰 `MatchInstance`**：整队加入在 `C2SMatchJoinPacket`（B11b），同阵营偏好在 `MatchPlayerView.preferredTeamId`。
- **决策 3：队伍上限进全局配置，与战局人数门槛是两道独立的闸。** `match/global.json` 新增 `party` 组（`max_size` 默认 8，夹 1–64；`auto_assign_on_join` 默认 true）；战局仍用已有的 `RaidDefinition.team()`（`min_size` / `max_size`）。
  - **理由**：前者是「社交小队能有多大」，后者是「这道图每队能进几个人」，语义不同。**夹 1–64 而非 0–∞**：0 或负数会让第一人就满、队伍永远建不起来；超 64 与战局 `team.max_size` 的上限对不上，等于配了一个永远进不去的队。
  - **后果**：8 人队遇到 4 人上限的图 → 进不去，`blockReason = "party_too_large"`（填充在 B11b，本批只把 `teamSize` / `teamMaxSize` 送到大厅）。
- **决策 4：队长转让靠「重建对象」，不靠可变 owner 字段。** `Party.owner` 是 `final`，`PartyManager.transfer` / `transferOrDisband` 走 `rebuildWithOwner(old, next)`——保留队 id、成员、pending、`autoAssign`，用新队长 `new Party(...)` 再逐个 `BY_PLAYER.put`。
  - **理由**：`owner` 参与 `isOwner()` 判定与 `orderedMembers()` 首位语义，做成可变字段会让「谁在什么时候改了队长」变成隐式状态；重建对象把「转让」变成一次原子替换，旧对象自然失效。**队 id 保持不变**，客户端缓存的 id 不会失效。
  - **★ 踩坑（测试抓出来的真 bug）**：`transferOrDisband` 转让时**没把离队的原队长从成员集里摘掉**，`rebuildWithOwner` 又遍历旧队成员把他加回去 → 转让后 `size()` 是 2 而不是 1，队伍里留着一个已经走掉的人（`ownerLeaveTransfersToNextMember` 与 `quitEqualsLeave` 两例同时红）。**修法**：`party.remove(owner)` 一行，并在 `rebuildWithOwner` 的 javadoc 写死契约「**调用前必须已经把不该留在队里的人摘掉**——`transfer`（转让，原队长留在队里）不摘，`transferOrDisband`（离队，原队长要走）摘」。**教训：final 字段 + 重建对象这种写法，最容易漏的就是「旧对象里的状态该不该带过去」。**
- **决策 5：客户端不做本地乐观更新。** `ClientPartyState` 只存服务端推来的状态，所有动作只 `sendToServer` 不等回执；服务端动作后主动 `syncParty` 推全队 + `S2CPartyListPacket.broadcast`。
  - **理由**：权限全在服务端（队长才能批 / 踢 / 解散），本地先改再被驳回会让按钮闪一下再跳回去；队伍状态变化频率极低（人手点一下），等一次往返没有感知成本。
- **决策 6：权限不足也必须回包。** `C2SPartyListQueryPacket` 在 `canUseFeatures` 不过时回空列表 + `S2CPartyStatePacket.none()`。
  - **理由**：不回包 → 界面永远停在「加载中」。这是 W19 踩过的坑（`C2SCfgRequestPacket` 当初就是靠这条修好的）。
- **决策 7：队伍界面键位用 G。** 与 V（撤离点列表）相邻；G 在原版只被「丢弃物品」占用且是长按语义，冲突风险低于空键位；`KeyBindings.checkConflicts()` 已加进扫描数组。
- **验证**：`FILES=505 EXIT=0 ERRORS=0 WARNINGS=0`；`All 481 required tests passed :)`（`run/logs/latest.log:202-203`，2026-11-19 09:16:12，466 → 481 = `PartyTests` 15 例）；jar 4,124,254 B / 1559 条目；语言键 1450-1450 PASS；注册项 82 → **86**（`c2s(` 51 + `s2c(` 35），运行日志逐字写「已注册 86 个包」。
- **未做**：B11b（整队加入 / 队长开始 / 准备门槛 / 大厅 6 按钮 / `blockReason` 真正填充）、B11c（行前战备）、B11 第 5 条（DFS 联动）；队伍界面目视手测（无头环境）。

## D-60 加入逻辑改造：整队加入全成功或全回滚 + 偏好分队必须能搬人（B11b，2026-11-19）

- **决策**：`C2SMatchJoinPacket` 在「价值判定之后、真正 join 之前」插一段队伍分支——有队就走 `joinParty`，无队保留原单人路径。`joinParty` 的判定顺序是 `PartyGate.check`（队长 / 全员准备 / 队太小 / 队太大）→ 全员在线 → `PartyGate.fits`（整队装不装得下）→ 逐成员 `join`/`midJoin`。
- **理由（为什么全成功或全回滚）**：队伍是一个整体，半进半不进会让队长看到「我进了、队友没进」而按钮还是亮的，玩家没有任何手段自救（他不能替队友重进）。回滚的代价只是「再点一次」，不回滚的代价是「这局废了」。回滚用 `instance.leave(...)` 逐人退，最后一人退掉时 `MatchInstance.leave` 会自己把实例转回 `IDLE`，不需要额外清理。
- **决策（为什么 `PartyGate` 单独成类且零 MC 依赖）**：门槛判定有五个分支（队长 / 准备 / 太小 / 太大 / 装不下），塞进网络包会让它变成一个既做 IO 又做规则的类，GameTest 也就必须造战局实例才能测。抽成纯逻辑后 `PartyTests` 直接 `PartyGate.checkSize(5, 2, 4)` 就能钉死每条边界，且 `langKey` / `shortKey` 两张映射表也能被断言。
- **决策（为什么 `blockReason` 只填全图级原因）**：`MatchLobbyEntry` 是**一行广播给所有玩家**的，而「你的队太大」「你队里有人没准备」对不同玩家答案不同——把它塞进广播字段就只能按某一个人的视角填，别人看到的会是错的原因。所以服务端只填 `full` / `phase`（对所有人都一样），队伍侧原因由客户端拿 `teamSize` / `teamMaxSize` 本地算。**两层都要有**：只做客户端能被改包绕过，只做服务端则大厅看不出为什么灰。
- **★ 决策（偏好分队必须能把人从旧队里搬出来）**：`MatchInstance.join` 在 `phase == IDLE` 时会 `transition(QUEUED, ...)`，而 `RaidMatchInstance.onPhaseChanged` 的 `IDLE → QUEUED` 分支里已经调过一次 `assignTeams()` —— 那次调用发生在「整队加入」写 `preferredTeamId` **之前**，成员往往已被自动段分进各自的 `team-<n>`。早先实现只看「还没进队的人」（`fresh`），于是这些人后续全被当成「已就位」跳过，偏好永远不生效。现在的做法：先定目标队（组里已占用的队里 id 最小的那个；一个都没占用就新开一个），再把**全组**从所有旧队里摘出来统一塞进去；目标队里不属于本组的既有成员也计入容量，装不下就整组放弃。**这条是本轮唯一真 bug 的根因**，三例测试同时红才逼出来。
- **理由（为什么「目标队」优先选组里已占用的那个而不是永远新开）**：每 tick 都会调 `assignTeams()`，如果每次都新开队，已经分好的组会被反复搬来搬去（`preferredGroupSurvivesRepeatedAssign` 守的就是这个）。选「已占用的队里 id 最小的」既保证幂等，又保证结果确定（不依赖 `HashMap` 迭代顺序）。
- **理由（为什么放弃偏好时必须清掉 `preferredTeamId`）**：`assignTeams()` 每 tick 都跑，留着无效偏好会每次都重试、每次都失败、每次都 warn 一行——日志会被刷满，而且玩家永远看不到任何提示。清掉 + 一行 warn 是「一次说清楚」。
- **理由（为什么搬空后要 `purgeEmptyTeams()`）**：空队伍会白占 `team.max_teams` 的名额（后面的人分不进去），也会让 `teamCount()` 报虚数。搬人这一步是 B11b 才引入的，之前不会有空队，所以这个清理也是新增的。
- **理由（为什么 `C2SLoadoutOpenPacket` 现在只回一条提示）**：B11b 要先把大厅的 6 按钮布局与协议入口占住，否则 B11c 落地时又要改一次按钮下标（`BTN_JOIN` 从 1 变 2 会连带改所有按下标的判定）。先发一个只回提示的包，比留一个点了没反应的按钮好。
- **验证**：`python build/check-javac.py` → `FILES=507 EXIT=0 ERRORS=0 WARNINGS=0`；`mc_gradle runGameTestServer --console=plain` → `All 491 required tests passed :)`（`run/logs/latest.log:203-204`，2026-11-19 12:45:37；481 → 491 = `PartyTests` 新增 10 例）；`mc_gradle build --offline --no-daemon` → jar 4,138,852 B / 1561 条目；`python build/lang-check.py` → 1465/1465 PASS；注册项 86 → 87。
- **未做**：大厅六按钮与六列行**没有目视手测**（无头环境）；`/dn raid edit` 的 `field` 段仍无 Tab 补全；队伍持久化、队伍聊天、改名/图标/等级都没做（`docs/PLAN-B11-234.md` §7 明确不做）。


## D-61 行前战备：「上次起装」是尝试不是还原 + 战备界面必须是真容器菜单（B11c，2026-11-19）

**来源**：用户 m08885 第 4 条「行前战备：配装备/携带物品、点装备显示交易行对应物品=快捷购买、『上次起装』、涉及购买要弹窗」；拍板 m09717 第 3 项「新开独立全屏界面（推荐）」、m09787「A 案：战备与开始/准备是两个相邻按钮」；方案 `docs/PLAN-B11-234.md` §4.6。

**决策与理由**：

- **「上次起装」的语义是「尝试」，不是「还原」。** `LoadoutService.applyLast` 逐件去**仓库**里找 `ItemStack.isSameItemSameTags` 的匹配，找得到就搬、找不到就记一条缺失名，最后汇总一行提示。**绝不凭空造物品**——如果无条件还原，玩家就能靠「保存一次全装 → 反复点击还原」绕过仓库与货币，那是复制漏洞。用户原话里的「**尝试**使用上次进入对局的装备」正好就是这个语义，不是我加的限制。
- **已穿在身上的不覆盖，也不算缺。** 那是玩家的当前状态，不是仓库缺货。同理 `restoreInto` 遇到背包格已有物品也跳过——覆盖会吞掉玩家手上的东西。
- **`Result` 的 `failed()` 与 `anyMissing()` 是两个独立信号。** `failed()` = `hadSnapshot && restored == 0`：**「从没保存过」不算失败**（否则新玩家点一下就看到红字），但「存过却一件没搬回」必须算失败（仓库里真没东西，静默通过等于骗人）。`anyMissing()` 单独表达「有缺失」，`apply.partial` 走的正是「不算失败但要报缺」。
- **快捷购买先买进仓库再搬到目标格，且不回滚购买。** `LoadoutService.buyAndEquip` 走 `TradeService.buyInternal`（无权限闸、不弹提示、返回实际成交数），库存 / 价格 / 货币扣除全在服务端算，随后 `moveFromWarehouse` 立刻搬。搬不下就留在仓库并提示——**钱已经花在真货上了，回滚购买会让玩家白亏一次**。客户端连价格都不参与决策，改包也只能买真货。
- **槽位用三个负数哨兵。** `SLOT_AUTO = -1` / `SLOT_RIG = -2` / `SLOT_BACKPACK = -3`，0..13 是真实背包槽位（口袋 9..13 + 快捷栏 0..8）。哨兵必须全在背包区间外面，否则 `targetSlot = -1` 会被当成「第 -1 格」而不是「自动」。这条有测试 `loadoutSlotSentinelsDoNotCollide` 钉死。
- **战备界面必须是真的 `AbstractContainerMenu`，不能走 `OpenScreenPacket`。** 那个包只 `setScreen`，槽位同步不了；必须服务端 `player.openMenu(new SimpleMenuProvider(...))` 下发 `ClientboundOpenScreenPacket`。`LoadoutMenu` 里左右两个 `StoreContainer`（胸挂 4×3 / 背包 6×4）走 `GearSlot` 的网格占用语义，口袋 5 + 快捷栏 9 + 主背包 27 走 `GridAwareSlot`。
- **`MenuType` 工厂必须调 `LoadoutMenu.client(...)` 而不是构造器引用。** `MenuType` 的工厂在客户端也会被调用，而客户端只能拿到 `GearClientState` 里的只读影子容器；走服务端分支会在客户端建一个空 `GridStore` 并在 `removed()` 时把装备内容写空。
- **`LoadoutMenu.stillValid` 与 `GearMenu` 相反。** `GearMenu` 要求「该件装备还在」，而战备界面就是用来换装的，所以只要**任意一件**还在就保持打开（两件都卸了才关）。
- **`open()` 里先 `sendAllSync` 再 `openMenu`。** 顺序不能反，否则客户端先按空影子画一屏空格子再跳一下。
- **快照存档键 `last_loadout` 用 `CompoundTag` 而不是强类型字段。** 让「行前战备存什么」完全由 `LoadoutService` 决定，改快照格式不用动存档层。**空 tag 不落盘**——否则「没存过」与「存过但空」在存档里混在一起，界面就无法判断按钮该不该灰。`getLastLoadout` / `setLastLoadout` 都走 `.copy()`，否则界面读一下就改坏了存档（有测试 `lastLoadoutIsEmptyAndDefensive` 钉死）。
- **保存前必须 `GridService.cleanSlaves(...)`。** `buildTag()` 开头对仓库与安全箱做了这步，`saveCurrent` 对装备也做了同样的清理——占位物（slave）不能进快照，否则读回来是脏数据。
- **购买必须弹窗**（用户原话「涉及购买要弹窗」）。`LoadoutScreen.renderConfirm` 是压暗全屏的 220×104 浮层：商品名 / 单价 / 数量（受 `buyLimit` 限）/ 总价 / 确认·取消。数量上限 `MAX_QTY = 64` 在包的构造器里夹死，服务端不信任客户端数量。
- **只测纯逻辑，容器链路只能手测。** `LoadoutTests` 6 例覆盖「快照存档往返 / 空快照与副本语义 / 两个包的字节往返 / `Result` 语义 / 槽位哨兵」，而 `saveCurrent` / `applyLast` / `buyAndEquip` 的完整链路要 `ServerPlayer` 的 capability、真实仓库与真实装备，GameTest 的假玩家没有连接对象。**这类链路只能在真实客户端里手测，不能靠「编译过了」当验收**——已写进 `docs/STATUS.md` §5 待办首条。

**验证**：`python build/check-javac.py` → `FILES=516 EXIT=0 ERRORS=0 WARNINGS=0`；`mc_gradle runGameTestServer --console=plain` → `All 497 required tests passed :)`（`run/logs/latest.log:211-212`，2026-11-19 14:03:19；491 → 497 = `LoadoutTests` 新增 6 例）；`mc_gradle build --offline --no-daemon` → jar 4,175,079 B / 1574 条目；`python build/lang-check.py` → 1489/1489 PASS；注册项 87 → 91。

**未做**：`LoadoutScreen` 的界面布局与槽位对齐**没有目视手测**（无头环境）——它是本项目第一个「自绘内容 + 真实容器槽位混排」的界面，槽位坐标与面板几何错位不会有任何报错；交易面板的「按选中槽位过滤商品」没做（现在只按分类过滤，`canPlaceItem` 过滤留待用户看过界面后再定）；快照不支持多套（只有一套「上次起装」）；B11 第 5 条（DFS 联动）未开工。

## D-62 DFS 联动：走官方配置 SPI 而不是 Mixin，按钮接管用 INVOKE 后置注入（B11 第 5 条，2026-11-19）

**背景**：用户 m08885 第 5 条要求「联动 deltafoceskills（图1 的开关替换成『搜打撤战局』默认开、背景不透明；行前战备接入图2）」。m11526 三项拍板：① 图1 = 可进入地区（`HomeScreen`）；② 开关走 DFS 官方 SPI 挂一个「三角联结」页签；③「背景不透明」先不动、等看过界面再说。

### 1. 用 DFS 的官方配置 SPI，不 Mixin 它的设置界面

`mccfk.DeltaForce.java.DeltaForce` 提供 `registerConfigurableMod(String)` / `registerConfigProvider(String, IConfigProvider)` / `getConfigWhitelist()`，而 `SettingsScreen.init` 会遍历 `getConfigWhitelist()` 给每个「已安装 + 已注册」的 mod 建一个页签。**这是 DFS 自己留的扩展点，不是我们逆向出来的。**

**为什么不用 Mixin 改它现有的开关**：① Mixin 一个 87 KB 的 `SettingsScreen` 需要精确到 offset 的注入点，DFS 每次更新都可能移位，而 `require = 0` 的注入失败是**静默**的——用户会看到「开关没变」但日志里什么都没有；② 官方 SPI 只依赖四个公开方法的签名，DFS 内部怎么改都无所谓；③ 走 SPI 时我们的配置项天然出现在 DFS 自己的配置界面里，与它自己的条目用同一套渲染、同一套保存流程，不需要我们维护界面。

**为什么用 `Proxy.newProxyInstance` 而不是写一个 `implements IConfigProvider` 的类**：`IConfigProvider` 在 `mccfk.*` 包里，编译期 import 它就等于把 DFS 变成硬依赖（DFS 没装时类加载失败）。`Proxy` 在运行期按接口反射生成实现，**我们自己的类里一个 `mccfk.*` 类型都不出现**。

**只实现 5 个方法就够**：`getConfigEntries` / `getValue` / `setValue` / `save` / `cancel` / `isDirty` 是 abstract，`getCategories` / `getSubCategories` / `getEntries` / `validate` / `isBusy` / `status` / `isClientLocal` / `canEdit` 都是 default 且前三个由 `getConfigEntries()` 派生。所以 `Handler.invoke` 里只需按方法名分派，default 方法甚至可以不管（但显式给出返回值更稳，避免 `Proxy` 的 default 调用路径在不同 JDK 上有差异）。

**`ConfigEntry` 必须用 8 参构造器**：5 参构造器把 `kind` 钉死成 `ConfigValueKind.STRING`、`category` / `subCategory` 为空串、`nestLevel = 0`、`parentPath = null`、`wip = false`。用 5 参会得到一个输入框而不是开关，而「开关」正是用户要的形态。8 参才能显式传 `BOOLEAN` + 分类。

**语言键必须按 DFS 的规则写**：页签名 `mod.<modId>`（`Component.translatable("mod." + modId)`）；条目名 `config.<modId>.leaf.<path>`；分类 `config.<modId>.category.<seg>`；子分类三级兜底 `leaf` → `subcategory` → `category`。**`localizeLeaf` 里只有 `modId.equals("dealt_force_skills")` 才走 DFS 自己的 `ConfigLabelHelper`，别的 mod 一律走上面这套**——所以 `mod.deltanexus` / `config.deltanexus.leaf.raid_enabled` 这些键必须真的存在，否则界面上是裸键。

### 2. 「行前战备」按钮接管用 `INVOKE ... shift = AFTER`

DFS 开始游戏页那个绿色按钮是 `StartGameScreen` 自己画的（`BTN_PRE_BATTLE_REP`，496×57 贴图缩到 198×22），点击判定在 `public static boolean isPreBattleRepClicked(int, int, int, int)`。**这个方法全 jar 零外部调用者**——`DFGUI_MAIN.m_6375_` 拿到 `true` 只 `return true` 把点击吞掉。也就是说 DFS 画了按钮、留了钩子、但什么都不做，**这就是给外部模组接的空插槽**。

**为什么注入点选 `INVOKE` 之后而不是 `HEAD`**：`m_6375_` 里先把屏幕像素坐标换算成画布坐标（`localX = (int)((mouseX - offsetX) / uiScale)`），`offsetX` / `offsetY` / `uiScale` / `refW` / `refH` 全是 `DFGUI_MAIN` 的**私有字段**。字符串 `targets` 形式下不能 `@Shadow` 字段（AGENTS.md §18–22 已记过这条），只能反射读——在点击路径上每帧反射五个字段又慢又脆。`INVOKE ... shift = AFTER` 拿到的是 `isPreBattleRepClicked` 已经算好的布尔值，**我们连坐标都不用碰**。

**注入体整体 try-catch**：注入点抛异常会直接把 DFS 开始游戏页打崩。任何 `Throwable` 一律吞掉（不接管，等于按钮没反应），这是软依赖 Mixin 的通用契约（与 `DfsWorkbenchCompat` 的「所有方法都不许抛」同源）。

**`require = 0` 的代价要写进文档**：DFS 更新导致注入点失效时，**玩家点按钮会毫无反应且日志无报错**。这条已写进 `docs/STATUS.md` §5 待办首条与 `docs/CHANGELOG-0.6.0.md` 的风险段——不能让它成为「没人知道为什么不生效」的坑。

### 3. `raid_enabled` 是「总开关」，不是「默认值」

用户原话是「图1 的开关替换成『搜打撤战局』默认开」。落地时这个开关成了我们自己的功能总开关，关掉时三处同时生效：

1. `DfsStartGameMixin` 直接放行（不接管「行前战备」按钮）；
2. `MatchLobbyService.entry` 把搜打撤条目置为不可加入，`blockReason` 填 `REASON_WORLD`（**第一优先**——开关关着怎么点都进不去，它盖过「满了 / 阶段不对」）；
3. `C2SMatchJoinPacket.handle` 在 `DnGate.worldAllows` 之后早退并回 `REASON_WORLD`。

**为什么服务端也要拦**：只改客户端会出现「按钮亮着但进不去」，或者更糟——改包绕过。**客户端置灰只是提示，不是权限**（与 B11b 的 `PartyGate` 同一条原则）。

**爆破不在此列**：`isRaidMatch(matchId)` 用 `MatchRegistry.definition(matchId) != null` 判定，爆破定义在 `BombCatalog` 里查不到 → 开关关掉时爆破照常可玩。定义查不到时按「不是搜打撤」处理，交给后面的 `REASON_NOT_FOUND`，不要在开关这一层制造假原因。

### 4. 配置放在 `compat/dfs` 而不是 `match/`

`DfsLinkConfig` 落在 `com.deltanexus.system.compat.dfs`，文件是 `config/deltanexus/dfs/dfs_link.json`（与 `dfs_workbench.json` 同一个 `ConfigPaths.Module.DFS` 目录）。理由：它是**联动**配置而不是战局自己的配置，改它等于改「与 DFS 的耦合方式」；放在 `match/` 会让人误以为它属于战局定义。读写范式与 `DfsWorkbenchConfig` 完全一致（`JsonConfigWriter` + `JsonReads.boolOr` + `writeDefaultIfMissing` + `reload` + `overrideForTests` / `resetForTests`），这样两个配置的测试写法也能共用。

**验证**：`python build/check-javac.py` → `FILES=521 EXIT=0 ERRORS=0 WARNINGS=0`；`mc_gradle runGameTestServer --console=plain` → `All 502 required tests passed :)`（`run/logs/latest.log:206-207`，2026-11-19 18:55:26；497 → 502 = `DfsLinkTests` 新增 5 例）；`mc_gradle build --offline --no-daemon` → jar 4,190,896 B / 1582 条目；`python build/lang-check.py` → 1500/1500 PASS；注册项仍 91（本批没有新增网络包，复用 `C2SLoadoutOpenPacket`）。

**未做**：① 「三角联结」页签是否真的出现在 DFS 设置界面里、`BOOLEAN` 条目是否真的渲染成开关——**没有目视验证**（无头环境），只有「`register()` 返回 true」这一个自动断言；② 「行前战备」按钮点击后是否真的打开战备界面——同样只能目视，且 `require = 0` 让失败静默；③ 「背景不透明」按要求暂不处理（用户 m11526「先不动，等我看过界面再说」）；④ 可进入地区（`HomeScreen`）本身没有任何改动——用户选了 SPI 方案之后，那个界面的开关替换需求实际由「三角联结」页签承担。

## D-63 注入点选 AFTER 就不能读 `cir.getReturnValue()` + 候选值不进静态 schema（B11-5b，2026-11-19）

**背景**：用户 m12193 提了五条反馈，其中两条是真 bug（战备闪退、`extract_points[1]`），一条是我上一轮（B11-5）写错导致的「行前战备点不了」，一条是新需求（配置补全），一条是新功能（禁用图一）。

### 一、★ 注入点选 `shift = AFTER` 就不能读 `cir.getReturnValue()`

B11-5 的 `DfsStartGameMixin` 这样写：

```java
@Inject(method = "m_6375_",
        at = @At(value = "INVOKE",
                target = "...StartGameScreen;isPreBattleRepClicked(IIII)Z",
                shift = At.Shift.AFTER),
        cancellable = true, require = 0)
private void dn$openLoadout(..., CallbackInfoReturnable<Boolean> cir) {
    if (!Boolean.TRUE.equals(cir.getReturnValue())) { return; }   // 恒 true，恒 return
    ...
}
```

**`shift = AFTER` 的语义是「目标调用执行完毕」，不是「方法即将返回」。** 此刻 `m_6375_` 还在方法体中间，`CallbackInfoReturnable` 里的返回值字段仍是构造时的初始值 `null` → `Boolean.TRUE.equals(null)` 恒 false → 每次点击都提前放行 → 按钮永远点不开。

**这个错误特别难发现，因为所有日志都是绿的**：`debug.log:3356` 有 `Mixing dfs.DfsStartGameMixin ... into DFGUI_MAIN`（注入成功），`latest.log:356` 有 `[DN][DFS兼容] 已在 DFS 设置界面注册「三角联结」页签`（SPI 成功）。「注入成功 + 页签出现 + 按钮点不开」这三个事实同时成立时，唯一解释就是注入的代码走到了但判据恒假。

**修法**：不读返回值，自己复算命中区。反射读 `DFGUI_MAIN` 的 `uiScale` / `offsetX` / `offsetY` / `refW` / `refH`，把屏幕坐标换算成局部坐标，再按 `StartGameScreen.isPreBattleRepClicked` 的原始公式（`y4 = refH - 20; x5 = refW - refW*2/100 - 198; y6 = y4 - 10; y7 = y6 - 22`）判 `localX ∈ [x5, x5+198) && localY ∈ [y7, y7+22)`。

**为什么仍然挂 AFTER 不挂 HEAD**：HEAD 会抢在 `hasOpenOverlay` / `handleTabClick` / `subScreen.m_6375_` / `handleBottomButtonClick` 之前，可能吃掉本该给它们的点击。AFTER 时那些分支都已判完，只剩三个互不重叠的角落按钮（行前战备 / 无目标 / 设置图标），此时抢是安全的。

**教训**：Mixin 的 `@At` 语义必须逐字对照文档，「调用之后」和「方法返回之后」是两件事。判据写在 `CallbackInfoReturnable` 上时，只有 `HEAD` / `RETURN` 处才有真实返回值。

### 二、候选值不进静态 schema，改由服务端每次现算

配置编辑器的「补全」需求（用户 m12193「像这种可以有确定的内容能不能有补全」）有两种做法：

1. 在 `CfgSchemas` 里给字段写死候选（`CfgField.enums(...)`）。
2. schema 只声明「值域受控」的意图，候选由服务端在每次 `C2SCfgRequestPacket` 时现算，挂到字段**副本**上下发。

**选 2**，因为候选全是运行期才确定的：维度 id 随整合包变、撤离点 id 随 `extract/points.json` 增删、战局 id 随 `match/raids/` 变。写死在 600+ 行的字面量单例里，加一个撤离点就要重启才看得见，而且必然过期。

**为什么用下拉而不是输入框自动完成**：ModularUI 的 `TextFieldWidget` **没有自动完成**（`C:\CodeSpace\Java\modularUIdocspipi-index.tsv` 里 `suggest` / `autocomplet` 零命中）。要做就得自己拦键盘、算前缀、浮一层控件——而 `dimension` / `extract_points` 这些字段的值域本来就是有限集合，下拉才是它们的形状。

**三条必须照做的细节**：
- `DropdownWidget.onInit()` 第一句就是 `setValue(this.value.getValue(), false)`，源码**没有空值保护** → `.value(...)` 必须在初始化之前调用，否则 NPE。
- 选项是**构建时快照**，表单不重建就不会更新（所以 `C2SCfgEditPacket` / `C2SCfgArrayPacket` 的保存回执也必须带候选值，否则刚出现的下拉会变回输入框）。
- 同级 `panelName` 必须唯一（用路径把 `. [ ] < > *` 全替换成 `_`），否则两个下拉会抢同一个弹出面板。

**关键约束：候选值挂在字段上，所以任何「重挂路径」都不能用十参构造器重建字段。** 三处（`CfgJsonPath.descend` / `CfgSchemaDiff.rebased` / `GenericConfigScreen.rebased`）统一改成 `child.withPath(path)`，它保留 `suggest`。用旧构造器重建会把候选静默丢掉，表现为「第 0 项有下拉、第 1 项变回输入框」。

**当前值不在候选里时不擅自改成候选第一项**：静默改值比显示一个「不认识的值」危险得多——玩家会以为自己的配置被改了。

### 三、`pathMatches` 放开下标段

`extract_points[1]` 报「未知配置项」的根因是 `CfgSchemaProvider.pathMatches` 要求逐段逐字相等，而 schema 只声明了 `extract_points[0]` 这一条模板。旧 javadoc 写着「`[n]` 下标段按原样比较（数组不走占位符）」——这是当初的有意设计，但和「数组元素共用同一套字段定义」的实际需求冲突。

修法：`[n]` 段按「方括号之前的部分」比较（`extract_points[0]` ↔ `extract_points[1]` 匹配）。**为什么放开是安全的**：段数仍必须相等、下标之外仍逐字相等，`extract_points[0]` 依旧不匹配 `team_extract_points[0]` 或 `extract_points[0].shape`。`isPlaceholderSegment` **没改**（仍只认 `*` 与 `<...>`），因为 `hasLiteralPlaceholder` 靠它拦占位符落盘，放开 `[n]` 会让正常数组路径被误判成占位符。

### 四、`LoadoutMenu.stillValid` 恒真，不照抄 `GearMenu`

原版 `ServerPlayer.tick()` 每 tick 判 `containerMenu.stillValid(player)`，false 立刻 `closeContainer()`。旧实现要求「胸挂或背包至少有一件」→ 没装备的新玩家点开战备，同一 tick 被关掉 → 用户看到的「闪了一下」。

`GearMenu` 的「该件还在」语义**不能照抄到战备**：GearMenu 编辑某一件，那件卸下确实该关；战备是换装台，同时持有两个视图，缺一件是常态。两个视图的 flusher 已各自重新取当前装备并判空，所以装备中途被换掉也只会安静不写，不需要靠 `stillValid` 兜底。

**验证**：`python build/check-javac.py` → `FILES=523 EXIT=0 ERRORS=0 WARNINGS=0`；`mc_gradle runGameTestServer --console=plain` → `All 506 required tests passed :)`（`run/logs/latest.log:293-294`，2026-11-19 20:28:10；503 → 506 = `B7ConfigSchemaTests` 新增 3 例）；`mc_gradle build --offline --no-daemon` → jar 4,203,913 B / 1584 条目；`python build/lang-check.py` → 1506/1506 PASS；注册项仍 91。

**未做**：① 「禁用可进入地区」的三处注入点都挂 `require = 0`，DFS 版本对不上时静默不生效——只能真机验证；② 下拉框是否真的渲染成下拉、候选是否正确——只能目视；③ 界面目视手测整体未做（无头环境）；④ `docs/ACCEPTANCE-0.6.0.md` 的数据仍是 W1–B6 时期的（439 用例 / 1095 语言键 / 80 注册项），已严重过时。

## D-64 战备界面的两套坐标系 + 四个装备槽各走各的归属（B11-5c，2026-11-20）

**来源**：用户 m12796「UI错位(图1)，配置头盔，护甲，背包，胸挂的地方呢（类似图2），交易行是在点击头盔，护甲，背包，胸挂检查所有符合指定类型的商品」。拍板 m12835 三项：① 布局照图2（中间玩家模型 + 四周四个装备槽）；② 头盔/护甲用**原版装备槽**（`EquipmentSlot.HEAD` / `CHEST`），不新开 `GearKind`；③ 交易行过滤由「点哪个装备槽」触发，不加额外按钮。

### 1. ★ UI 错位是两个独立根因，不是一个

修之前我以为都是「忘了加 `leftPos/topPos`」，`javap` 读完才发现只有一半是。

**根因 A（坐标系）：底部三按钮与购买弹窗跑出面板。** `AbstractContainerScreen.render` 的字节码顺序是：`renderBg` @offset 18 → `pushPose` @57 → `translate(leftPos, topPos)` @71 → `renderLabels` @205 → … → `popPose` @519 → `return` @525。所以：

- `renderLabels` **在 translate 之内**，内部写面板相对坐标是**对的**——原来那部分代码没错，不该动。
- `render()` 里 `super.render(...)` 返回之后 pose 已经 pop 了，这时自己调的 `renderBottomButtons` / `renderConfirm` **必须自己加 `leftPos/topPos`**。这就是图1 里三枚按钮画在屏幕 x≈25、而面板从 x≈230 才开始的原因。

**根因 B（y 撞车）：标题叠字。** 主标题画在 `y = 7`，`gui.dn.gear.rig` 分组标题画在 `GEAR_TOP - 11 = 9`——两条基线只差 2px，而 `DnUiTheme.drawSectionLabel` 的条带是 `y-4` 到 `y+14`（高 18）。差 2px 必然重叠，与坐标系无关。

修法：装备区整体下移到 `EQUIP_TOP = 30`（主标题条占到 `y+18`，槽位上方还要一行标签），`GEAR_TOP` 从 20 抬到 130；口袋/快捷栏的间距从 `CELL + 4 = 22` 换成 `GROUP_GAP = 18`（`hotbarY = playerTop + CELL + GROUP_GAP`），两组标题基线因此相差 36px，条带不再互相覆盖。

**教训**：`AbstractContainerScreen` 有两套坐标系，`renderLabels` 与 `render()` 尾部的自绘分属两边。改界面之前必须先确认「这个函数挂在哪个坐标系下」，而不是看到错位就全局加偏移——那样会把本来就对的部分改坏。

### 2. 鼠标三套坐标，少转一层就是「看得见点不着」

`mouseX/mouseY`（屏幕）→ `/uiScale`（逻辑屏幕，**必须原样传给 `super`**，原版槽位命中靠它）→ 再减 `leftPos/topPos`（面板，自绘控件命中用）。

`mouseClicked` 里因此有三条路：`clickEquipSlot` 判 `hoveredSlot instanceof LoadoutEquipSlot`（原版已算好，不用自己算矩形）、`clickTradePanel` / `clickBottomButtons` / `clickConfirm` 收面板坐标、`super.mouseClicked(sx, sy, button)` 收逻辑屏幕坐标。**点装备槽命中后仍要调 `super.mouseClicked`**，否则拖物品进槽就断了。

### 3. 四个装备槽是四件不同性质的东西，不要统一

| 槽 | 归属 | 收件判据 |
| --- | --- | --- |
| 头盔 | 原版 `EquipmentSlot.HEAD` | `stack.canEquip(EquipmentSlot.HEAD, player)` |
| 护甲 | 原版 `EquipmentSlot.CHEST` | `stack.canEquip(EquipmentSlot.CHEST, player)` |
| 胸挂 | 本模组 `GearKind.RIG` | `GearConfig.kindOf(item) == GearKind.RIG` |
| 背包 | 本模组 `GearKind.BACKPACK` | `GearConfig.kindOf(item) == GearKind.BACKPACK` |

**为什么不把头盔/护甲也做成 `GearKind`**：`ArmorItem` 本来就是原版类，走原版装备槽意味着护甲值、附魔、耐久、`GameEvent.EQUIP`、绑定诅咒全部照常生效。新开一个 `GearKind.HELMET` 会造出「模组头盔和原版头盔是两套东西」——玩家戴模组头盔不加护甲值，或者同一件物品在两个槽里表现不同。用户 m12835 明确选「用原版装备槽」。

**`stack.canEquip(slot, player)` 为什么能直接写**：`javap -p ItemStack` 里 grep `canEquip` 是**零命中**——它是 Forge 通过 `IForgeItemStack` 的 interface default 注入的，javap 不显示。`IForgeItem.canEquip` 的实现体是 `return Mob.getEquipmentSlotForItem(stack) == slot;`，也就是「原版认为这件该穿在哪」。反过来 **`item.getEquipmentSlot()` 无参版在 `Item` 上不存在**（`IForgeItem.getEquipmentSlot(ItemStack)` 存在但默认返回 `null`），不能写。

### 4. `LoadoutSlot` 枚举顺序 = 菜单下标 0..3

四个装备槽在 `LoadoutMenu` 构造器里**最先** `addSlot`，所以菜单下标直接等于 `LoadoutSlot.ordinal()`。服务端槽位表、客户端点击归属、`equipSlotAt(int)` 三处都依赖这个对映，**重排枚举会同时改掉三处**。`loadoutSlotEnumOrderIsStable` 就是守这条的。

### 5. 原版盔甲槽的容器索引是 `39 - EquipmentSlot.getIndex()`

`javap -c Inventory.getItem(int)` 显示它遍历 `compartments`（`List<NonNullList<ItemStack>>`）逐个 `size()` 扣减，顺序是 items(36, 0..35) → armor(4, 36..39) → offhand(40)。所以 `getItem(36)` 是 **FEET**，`getItem(39)` 才是 **HEAD**。原版 `InventoryMenu` 用 `containerSlot = 39 - i` 配 `SLOT_IDS[i]`（HEAD/CHEST/LEGS/FEET），正是这个换算。

直觉写 36/37/38/39 会把头盔和靴子对调——这是那种「编译过、界面上就是不对」的错误。

### 6. 空槽剪影不用自己画

覆写 `Slot.getNoItemIcon()` 返回 `Pair.of(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_HELMET)`，`AbstractContainerScreen.renderSlot`（offset 324 取值、378 `blit`）会自动画。**返回类型是 `com.mojang.datafixers.util.Pair`，不是 `net.minecraft.util.Tuple`**——我第一版写错，编译才报出来。

### 7. 换装音效走 `Player.onEquipItem`，不碰 `InventoryMenu.onEquipItem`

`InventoryMenu.onEquipItem(Player, EquipmentSlot, ItemStack, ItemStack)` 是 **package-private**（`static void`，无 public），包外调不到。而 `LivingEntity.onEquipItem(EquipmentSlot, ItemStack oldStack, ItemStack newStack)` 是 public，`Player` 继承即可直接调，**参数顺序是（旧, 新）**（`javap -c InventoryMenu.onEquipItem` 里 `aload_3`（oldStack）先入栈确认过）。

它内部会判：新旧都空 → return；`isSameItemSameTags` → return；`firstTick` → return；`Equipable.get(newStack)` 为 null → return；`isSpectator` → return；`e.getEquipmentSlot() != slot` → return。全部通过才播 `getEquipSound()` 并发 `GameEvent.EQUIP`。

### 8. 玩家模型必须清深度缓冲

`InventoryScreen.renderEntityInInventoryFollowsMouse` 把模型画在 z≈50 并写深度，GUI 的 LEQUAL 深度测试会让**后画的**面板/提示框在被模型覆盖处被判成「在模型后面」而丢弃 → 人物盖住窗口。画完必须 `gg.flush()` + `RenderSystem.clear(256, Minecraft.ON_OSX)`（256 = `GL_DEPTH_BUFFER_BIT`）。

`DnUiTheme.drawPlayerPreview` 的 javadoc 早就写了这条，这次直接照抄那两行，没有再踩。

### 9. 胸挂/背包槽需要一层 `Container` 适配器

那两件东西的内容在物品 NBT 里、物品本体在玩家 capability（`IPlayerData.getEquipped`）里，**既不在 `Inventory` 的任何一段，也不是方块实体**。原版槽位只认 `Container`，所以 `GearEquipContainer` 做一个只有 1 格、**每次读写现场取**当前装备的薄适配器。

**不能缓存引用**：装备物品本体可能在两次点击之间被别的路径换掉（`/dn` 指令、死亡掉落、另一个界面），拿旧引用写回会把内容写到一件已经不在身上的物品里。这与 `LoadoutMenu.serverView` 的落盘回调是同一条纪律。

`setItem` 里判 `player instanceof ServerPlayer` 才写——客户端那侧只更新本地影子，不假装落盘；写完必须 `GearService.sendSync` 重推网格视图（换装会改变「这一件里面有什么」）。

**`Container.clearContent()` 是抽象方法**，适配器不实现直接编译不过（第一版就是这样红的）。语义与 `setItem(0, EMPTY)` 一致，直接复用。

### 10. 「点头盔槽买头盔」要两个新哨兵 + 三条硬规矩

`LoadoutService` 原有 `SLOT_AUTO = -1` / `SLOT_RIG = -2` / `SLOT_BACKPACK = -3`，本批加 `SLOT_HEAD = -4` / `SLOT_CHEST = -5`。**哨兵全是负数，服务端必须先判哨兵再判 0..13 的下标区间**——顺序反了会把 `-4` 当成「第 -4 格」静默忽略。

`wearArmor` 三条硬规矩：

1. **不能穿就返回 0**：`!proto.canEquip(equipment, player)` → 物品留仓库，不丢。
2. **槽里已有东西就不换**：原版换装会把旧件挤到光标上，而这里是「买完自动穿」，玩家没在看光标，掉了找不回来。已有装备时返回 0，让物品留在仓库。
3. **一次只穿一件**：装备位只有一格，`count > 1` 时只取 1 件。

### 11. 交易行过滤是两级，分类优先

`visibleGoods()` 先按分类 `catId` 过滤，再按 `selectedSlot.accepts(itemStackOf(g), player)` 过滤。分类是显式选择，优先级最高。再点同一个槽取消筛选（`selectedSlot = selectedSlot == kind ? null : kind`）。

**当前值不在候选里时不擅自改值**——这条与 B11-5b 的下拉是同一纪律：静默改值比显示一个「不认识的值」危险得多。

### 12. `gear.json` 出厂是空对象，所以「点胸挂槽」此刻必然筛出空表

`run/config/deltanexus/grid/gear.json` 当前内容 = `{}`，没有任何物品被登记成胸挂/背包。这不是 bug，是配置没填。验收前要先往这个文件里登记几件装备，否则「交易行按槽位过滤」这个功能看起来像坏的。

**验证**：`python build/check-javac.py` → `FILES=526 EXIT=0 ERRORS=0 WARNINGS=0`；`mc_gradle runGameTestServer --console=plain` → `All 507 required tests passed :)`（`run/logs/latest.log:206-207`，2026-11-20 12:49:06；506 → 507 = `LoadoutTests.loadoutSlotEnumOrderIsStable`，同批把 `loadoutBuyPacketClampsQty` 的槽位数组与 `loadoutSlotSentinelsDoNotCollide` 的哨兵表从三扩到五）；`mc_gradle build --offline --no-daemon` → jar 4,216,515 B / 1590 条目；`python build/lang-check.py` → 1511/1511 PASS；注册项仍 91（未新增网络包，购买复用 `C2SLoadoutBuyPacket`）。

**未做**：① 界面目视手测（无头环境）——装备区位置、模型大小、筛选行排版全部只有代码没有眼睛；② 拖拽把物品从背包直接拖进头盔槽——走原版 `Slot` 通道，逻辑上应该通，但没有实测；③ `gear.json` 的默认示例条目没写（需要用户自己登记装备，见第 12 条）。

## D-65 `require = 0` 不兜描述符错误 + `HomeScreen` 的点击注入点根本不存在（B11-5d，2026-11-20）

### 1. ★ 崩溃根因：`m_6050_` 是滚轮，不是点击

B11-5b 为了「禁用可进入地区 = 用不了」，在 `DfsHomeMixin` 里加了第三个注入：

```java
@Inject(method = "m_6050_", at = @At("HEAD"), cancellable = true, require = 0)
private void dn$swallowClick(double mouseX, double mouseY, int button,
                             CallbackInfoReturnable<Boolean> cir) { ... }
```

我当时的理由是「`m_6050_` 是 `mouseClicked`」。**这个理由是错的。** SRG 映射实测（`build/createMcpToSrg/output.tsrg`）：

```
	mouseClicked (DDI)Z m_6375_
	mouseScrolled (DDD)Z m_6050_
	render (Lnet/minecraft/client/gui/GuiGraphics;IIF)V m_88315_
	tick ()V m_86600_
	init ()V m_7856_
	clearWidgets ()V m_169413_
```

于是 Mixin 在 APPLY 阶段直接抛：

```
org.spongepowered.asm.mixin.throwables.MixinApplyError:
  Mixin [deltanexus.mixins.json:dfs.DfsHomeMixin] from phase [DEFAULT] in config [deltanexus.mixins.json] FAILED during APPLY
Caused by: org.spongepowered.asm.mixin.injection.throwables.InvalidInjectionException:
  Invalid descriptor on deltanexus.mixins.json:dfs.DfsHomeMixin->@Inject::dn$swallowClick(DDILorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V!
  Expected (DDDLorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V but found (DDILorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V
```

崩溃发生在 `com.rzy.dealt_force_skills.client.SpecialOperationsBaseInputHandler.tick` → 加载 `HomeScreen` 类的那一刻，即**只要玩 DFS 就会崩，与玩家有没有点「无目标」无关**。

**决策：软依赖 Mixin 每次新增或修改注入点，都必须 `javap` 核对目标方法的真实描述符，并把核对结果写进类 javadoc。`require = 0` 只负责「注入点找不到时静默跳过」，它对「注入点找到了但回调签名不匹配」完全无效——后者是 APPLY 阶段的致命异常，直接崩客户端。**

### 2. `HomeScreen` 没有 `mouseClicked`，「拦点击」这个注入点不存在

`javap -p` 实测 `com.rzy.dealt_force_skills.client.screen.HomeScreen` 的全部方法：

```
HomeScreen(Screen)
tr(String, Object...)
left() / right() / visibleRows() / count() / maxOffset()
m_7856_()                     // init：体内先 widgets() 再 send(0, NONE, 0)
m_7043_()                     // isPauseScreen
m_86600_()                    // tick：每 40 tick 发一次 send(0, NONE, 0)
send(int, UUID, int)
addDimension(UUID) / accept(HomeManager$Snapshot)
button(Component, int, int, int, Runnable)
widgets()
m_88315_(GuiGraphics, int, int, float)    // render：offset 0 就是 gg.fill(0,0,w,h,-15853543)
m_6050_(double, double, double)           // mouseScrolled（不是 mouseClicked！）
m_7379_()                                 // onClose：Minecraft.m_91087_().m_91152_(this.parent)
+ 8 个 lambda
```

**它没有覆写 `m_6375_`。** 点击事件由父类 `Screen` 遍历 `children` 里的控件分发，`HomeScreen` 自己只是「建控件」。所以：

- 「在 `HomeScreen` 上拦点击」这件事**根本做不到**（没有可注入的方法）；
- 就算把 `m_6050_` 的签名写对，也只能拦住滚轮，点按钮照样生效。

### 3. 决策：禁用界面用「`init` 之后清空控件」，不用「拦点击」

```java
@Inject(method = "m_7856_", at = @At("RETURN"), require = 0)
private void dn$stripWidgets(CallbackInfo ci) {
    if (!DfsLinkConfig.homeDisabled()) { return; }
    Screen self = (Screen) (Object) this;
    self.renderables.clear();
    @SuppressWarnings({"rawtypes", "unchecked"})
    java.util.List rawChildren = self.children();
    rawChildren.clear();
}
```

四条理由：

1. **挂 `RETURN` 不能挂 `HEAD`**：`m_7856_` 方法体第一句就是 `widgets()`，HEAD 清完立刻又被加回来，等于没清。
2. **两个列表都要清**：`renderables` 管绘制、`children` 管事件分发，是两个独立的 `List`。只清 `renderables` → 画不出来但点得到；只清 `children` → 看不到也点不到但滚轮还在动。
3. **`children()` 返回内部 List 本身**（`javap` 确认 `getfield children; areturn`），可以就地 `clear()`；但泛型是 `? extends GuiEventListener`，写 `(List<Object>) self.children()` 会报「不兼容的类型: List<CAP#1>无法转换为List<Object>」，必须 raw type + `@SuppressWarnings({"rawtypes","unchecked"})`。
4. **`(Screen)(Object) this` 而不是 `@Shadow`**：字符串 `targets` 形式下不能声明 `@Shadow` 字段/方法。

`render`（纯色底 + 禁用提示）与 `tick`（跳过发包）两个注入**一字未动**，它们本来就对。

### 4. 全量复核（不留第二个同类问题）

| 注入点 | 实际签名 | 回调签名 | 状态 |
| --- | --- | --- | --- |
| `DFGUI_MAIN.m_6375_` | `(double, double, int) → boolean` | `(DDI, CallbackInfoReturnable<Boolean>)` | ✅ |
| `HomeScreen.m_88315_` | `(GuiGraphics, int, int, float) → void` | 同 | ✅ |
| `HomeScreen.m_7856_` | `() → void` | `(CallbackInfo)` | ✅ |
| `HomeScreen.m_86600_` | `() → void` | `(CallbackInfo)` | ✅ |
| `WorkbenchData.balance` | `(int[]) → int` | `(int[], CallbackInfoReturnable<Integer>)` | ✅ |
| `WorkbenchStat.sacrificeLimit` | `(double) → int` | `(double, CallbackInfoReturnable<Integer>)` | ✅ |
| `WorkbenchStat.improvementLimit` | `(double) → int` | 同 | ✅ |

**验证**：`python build/check-javac.py` → `FILES=526 EXIT=0 ERRORS=0 WARNINGS=0`；`mc_gradle runGameTestServer --console=plain` → `All 507 required tests passed :)`（`run/logs/latest.log:205-206`，2026-11-20 19:14:47）；jar 4,216,521 B / 1590 条目；`python build/lang-check.py` → 1511/1511 PASS；注册项仍 91。jar 已 `cp` 到 `C:\MC\.minecraft\versions\DeltaNexusTest\mods\deltanexus-0.6.0Beta.jar`。

**未做**：① Mixin 的 APPLY 阶段没有自动化测试覆盖（只能靠「客户端能起来」验证）；② `build` 聚合任务卡住时改用 `compileJava` + `jar` 两步绕过，没有去查根因（怀疑是守护进程 fork 与沙箱的交互）；③ 界面目视手测（纯色底 / 禁用提示两行字）仍只有用户能看到。

## D-66 可进入地区从「禁用」改成「接管」+ 回 DFS 必须自己写页签索引（B11-5e，2026-11-21）

**背景**：用户 m13853 原话「然后我不是让你把这个改成我们的对局吗,点击保存起装之后应该返回dfs开始游戏界面，」。两条要求，一条推翻了 m12387 的拍板。

### ① ★ 推翻 m12387：从「禁用 = 用不了」改成「接管成我们的对局」

m12193 五条反馈里第 5 条，当时（m12387）拍的是「图1 = `HomeScreen`，禁用 = 用不了，纯色底不画内容」。B11-5b 就按这个做了 `DfsLinkConfig.homeDisabled()` + `DfsHomeMixin` 三个注入点（纯色底 / 清控件 / 跳过 tick）+ `DfsStartGameMixin` 吞掉入口。

**用户现在说这不是他要的**：「把这个改成我们的对局」。所以：

| 维度 | 旧（m12387，已作废） | 新（m13853） |
| --- | --- | --- |
| 字段名 | `home_disabled` | **`home_takeover`** |
| 默认值 | `false` | **`true`** |
| 语义 | 禁用 = 用不了 | **接管 = 换成我们的战局大厅** |
| 界面表现 | 纯色底 + 两行提示文字 | 直接打开 `MatchLobbyScreen`（RAID） |
| 入口表现 | 吞掉点击，连 `new HomeScreen` 都不执行 | 先开大厅，再吞点击 |

**字段名直接改、不做迁移**：0.6.0 未发布，按项目「大胆切割」原则（同 W19 处理旧配置文件的先例）。旧文件里的 `home_disabled` 被忽略、回落新默认值 `true`。代价是「升级后默认就会接管」——写进 CHANGELOG 的风险清单里。

### ② 接管必须看 `raidEnabled`：`homeTakeoverActive() = homeTakeover() && raidEnabled()`

这是本轮唯一一个我自己加的、用户没明说的约束。理由：`MatchLobbyScreen` 在 `raid_enabled = false` 时每一个战局行都是灰按钮（`blockReason` 填 `phase` / `full`），把玩家从 DFS 的界面劫持到一个**什么都点不了**的大厅，比不接管更糟。所以接管只在「战局功能开着」时生效。

单独关掉任一个开关都不影响另一个（`setRaidEnabled` 写 `save(new Rules(enabled, rules.homeTakeover()))`，`setHomeTakeover` 写 `save(new Rules(rules.raidEnabled(), takeover))`）——`switchesAreIndependent` 那条用例守的就是这个，`homeTakeoverGatesOnRaid` 守的是合取判据。

### ③ `DfsStartGameMixin` 里「先开大厅、再 `setReturnValue(true)`」的顺序不能反

```java
            if (button != 0) { return; }
            if (!DfsLinkConfig.homeTakeoverActive()) { return; }
            if (!hitNoTarget(this, mouseX, mouseY)) { return; }
            if (Minecraft.getInstance() == null || Minecraft.getInstance().player == null) { return; }
            MatchLobbyScreen.open(MatchType.RAID);   // ← 先
            cir.setReturnValue(true);                // ← 后
```

`MatchLobbyScreen.open` 内部是 `mc.execute(() -> mc.setScreen(new MatchLobbyScreen(type)))`——排到下一 tick。`cir.setReturnValue(true)` 让 DFS 的 `m_6375_` 提前返回，`new HomeScreen(this)` 不会执行。下一帧玩家看到的就是战局大厅。

顺序反过来（先吞再开）会在 `mc.execute` 生效前留下一帧「DFS 家园界面已经构造出来」的空隙——虽然下一 tick 就被替换，但玩家能看见一次闪烁。

### ④ ★★ `DFGUI_MAIN` 的两个 public static 入口都不是「开始游戏页」

这是本轮最大的坑。DFS 给外部留了两个看起来正好能复用的入口：

```
openToOperator()   : iconst_2 → putstatic lastSelectedTab → closeOverlayPanels() → new DFGUI_MAIN → setScreen
openToLogistics()  : iconst_5 → putstatic lastSelectedTab → closeOverlayPanels() → clearPendingGtiAccess()
                     → new DFGUI_MAIN → setScreen → 再向服务端发一个物流页请求包
```

`DFGUI_MAIN.static {}` 里 `TAB_LANG_KEYS` 的顺序（javap 实测逐条）是：

```
[0] tab.deltaforce.start_game    ← 开始游戏页（用户要的就是这一页）
[1] tab.deltaforce.warehouse
[2] tab.deltaforce.operator      ← openToOperator 选中的
[3] tab.deltaforce.department
[4] tab.deltaforce.exchange
[5] tab.deltaforce.logistics     ← openToLogistics 选中的
[6] tab.deltaforce.gunsmith
```

**两个都不是开始游戏页。** 所以新建 `com.deltanexus.system.compat.dfs.DfsScreens`：

```java
            Method close = closeOverlayPanels;
            if (close != null) { try { close.invoke(null); } catch (Throwable ignored) { } }
            Field tab = lastSelectedTab;
            if (tab != null) { tab.setInt(null, TAB_START_GAME); }   // TAB_START_GAME = 0
            Screen screen = (Screen) ctor.newInstance();
            minecraft.setScreen(screen);
```

**教训**：一个库「留了 public static 入口」不等于「那个入口做的是你要的事」。字节码里那两条 `iconst_N; putstatic` 是唯一能确认选中哪一页的证据——只看方法名（`openToOperator` / `openToLogistics`）会以为一个是「干员页」一个是「后勤页」，而「开始游戏页」压根没有对应的入口方法。

顺带也省掉了 `openToLogistics` 那个多余的网络包（玩家只是从战备界面退回来，没必要替他切页、也没必要多发包）。

### ⑤ 为什么顺带调 `closeOverlayPanels()`

两个官方入口都调了它，说明 `StartGameScreen` 里有一组「覆盖层面板」的静态状态需要复位（玩家可能正是在某个面板开着的时候进的战备界面）。不调的话回到开始页可能看到上次的面板还浮着。

它是 `public static void`，反射调用即可；**拿不到也不影响回到开始页**，所以单独 try、失败静默。

### ⑥ 回 DFS 的动作挂在服务端回执上，不挂在点击那一刻

保存要落仓库、要算件数（`LoadoutService.saveCurrent` 返回 `int saved`），服务端还没回话就关界面，玩家会先看到一帧空世界。

所以 `LoadoutScreen` 点保存只做两件事：

```java
            pendingReturnToDfs = true;
            saveRevision = ClientLoadoutState.revision();
            statusLine = Component.translatable("gui.dn.loadout.hint.saving").getString();
```

然后在 `containerTick()` 里每帧比一次 `int`：

```java
        if (!pendingReturnToDfs || ClientLoadoutState.revision() == saveRevision) { return; }
        pendingReturnToDfs = false;
        onClose();
        DfsScreens.openStartGameScreen();
```

**为什么给 `ClientLoadoutState` 加 `revision()`**：`hasSnapshot` 在「存第二次」前后都是 `true`，只看它分不清「回执到了」和「本来就有快照」。`set(...)` 与 `clear()` 都自增，`int` 比较比注册监听器轻得多。

**为什么先 `onClose()` 再开 DFS 页**：`onClose()` 会发 `ServerboundContainerClosePacket` 并把 `minecraft.screen` 置回 null；不先关就 `setScreen` 会让服务端认为容器还开着。

### ⑦ ★ `AbstractContainerScreen.tick()` 是 `public final`，只能覆写 `containerTick()`

javap 实测：

```
:67 public final void tick();
:68 protected void containerTick();
```

覆写 `tick()` 直接编译失败：

```
LoadoutScreen.java:390: 错误: LoadoutScreen 中的 tick() 无法覆盖 AbstractContainerScreen 中的 tick()；被覆盖的方法为 final
```

这个坑不常踩是因为大多数界面只需要 `init` / `render`，一旦要在容器界面里做「每帧检查」就会撞上。

### ⑧ 战备界面的三处视觉修正（用户 m13850「还是有轻微错位」）

| 现象 | 根因 | 修法 |
| --- | --- | --- |
| 面板全透明，能看见樱花树 | `DnUiTheme.PANEL_BACKGROUND` 的 alpha 只有 `0x65`，本来是给「面板下还有更暗遮罩」设计的，而战备界面是全屏自绘 + `uiScale`、遮罩只有 `0x50` | 先铺不透明近黑底 `PANEL_SOLID = 0xF00E1017` 再叠主题色；装备区底同样两层（`SLOT_BACKGROUND` 也半透明） |
| 底部三按钮跑到面板外、挤成一片 | 宽度按 `leftW`（左侧内容区）算，却从 `leftPos + RIG_X` 起画，跨过左右分栏线顶到交易面板底下 | 抽 `bottomButtonX(index)` / `bottomButtonW()` / `bottomButtonY()`，**绘制与命中共用同一份算式**（原来两处各写一遍） |
| 「行前战备」与「头盔」标签贴在一起 | 主标题条占 `y+4..y+18`，槽位标签在 `slot.y - 11` 且 `drawSectionLabel` 条带高 18；`EQUIP_TOP = 30` 时标签条带 `19..37`，与标题条只差 1px | `EQUIP_TOP` 30 → 38（标签条带变成 `23..41`，留 5px 呼吸） |
| 面板底部大片空白 | `panelHeight() = mainTop() + 3*CELL + 8`，状态行算在 `panelH - BTN_H - PAD*2 - 10` 会压到主背包底边 | `+ 8` → `+ 20`（内容底 = `mainTop+54`，状态行在 +10，按钮再往下 `PAD`） |

**「绘制与命中必须同源」是本轮第二次踩**（B11-5c 是坐标系，这次是宽度）：两处各写一遍算式，改一处忘另一处就是「看得见点不着」。

### 验证

`FILES=527 EXIT=0` / `All 508 required tests passed :)`（`run/logs/latest.log:207-208`，2026-11-21 07:38）/ jar 4,219,980 B / 1591 条目 / 语言键 1510-1510 / 注册项仍 91。

### 未做

1. **接管入口与战备界面的视觉改动都没有一帧真实画面被看过**：Mixin 的 APPLY 阶段与反射打开界面都只在真客户端发生，GameTest 覆盖不到。`homeTakeoverGatesOnRaid` 只守住配置层的合取判据。
2. **`home_disabled` → `home_takeover` 不做迁移**：旧配置里的键被忽略、回落 `true`。若某台机器上不想接管，要手动关。
3. `docs/ACCEPTANCE-0.6.0.md` 的数据仍停在 439 用例 / 3,907,058 B / 1095 语言键 / 80 注册项。
4. `run/config/deltanexus/grid/gear.json` 仍是空对象 `{}`，点胸挂槽过滤必然筛出空表。

## D-67 终端面板的 OP 2 准入必须在服务端判（用户 m00004，2026-11-29）

**背景**：用户要求「p键面版应该要op2才能打开」。P 键（`ClientEvents`）与裸 `/dn`（`DnClientCommands`）原先都是客户端直接 `TerminalScreen.open()`，没有任何准入门槛。

**结论**：准入判定放在服务端 `TerminalService.requestOpen(ServerPlayer)`，用 `ServerPlayer.hasPermissions(2)`；客户端只发一个空的 `C2STerminalOpenPacket`，收到服务端回的 `OpenScreenPacket(SCREEN_TERMINAL)` 才真正 `setScreen`。

**为什么不判客户端**（javap 取证）：`Entity.hasPermissions(int)` = `getPermissionLevel() >= 参数`；`Entity.getPermissionLevel()` 默认 0；`LocalPlayer` 有 `permissionLevel` 字段与 `setPermissionLevel(int)`，但全 jar 只有 `net/minecraft/client/server/IntegratedServer.publishServer` 调它。也就是**单人开房间**时客户端恰好拿到主机 OP，联机服务器下客户端恒 0。若按「`mc.player.hasPermissions(2)` 才开」写，单人测试全绿、上真服务器全员打不开。

**备选与放弃理由**：
- 客户端判定：如上，联机失效；且客户端可被改包绕过。
- 只靠「服务端不发数据、让界面自己空」：终端里 22 个入口各有自己的服务端包，但那只是「点进去失败」，玩家能看到的仍是一个面板。准入要在**开门那一刻**。
- `PermissionManager.canUseFeatures(player) && player.hasPermissions(2)`（配置包现用口径）：`canUseFeatures` 是「玩家是否被允许使用功能」，终端里还有大厅 / HUD 编辑器 / 按键设置这类玩家入口，不该被这个开关连坐。所以只用 `hasPermissions(2)`。

**不变量**：
- `TerminalService.REQUIRED_PERMISSION = 2`，提示文案的 `%s` 由它填，**不写死 2**（以后调门槛只改一处）。
- 权限不足**必须给反馈**（`msg.dn.terminal.no_permission`）：静默无反应与「包没注册 / 服务端没装新 jar」表现完全一样，反而更难排查。
- `OpenScreenPacket.SCREEN_TERMINAL = 4` 是新增枚举值，老客户端收到会走 default 不打开；协议仍 `dn6`，服务端与客户端必须同版本（既定约束）。

## D-68 砍掉自研子弹分级与弹甲，伤害交回 TACZ（用户 m14724，2026-12-06）

**背景**：用户原话「砍掉 子弹分级与弹甲 系统，我们不需要了，别人实现的更好」。这套东西是 0.6.0 自己从头写的一整套「弹药等级 × 护甲等级 × 部位系数 × 穿透叠乘」结算，从 W6-A 一路写到 W13，累计 9,594 行 / 37 个类 / 5 个包。

**结论**：**整块删除**，不保留兼容层、不保留开关、不做迁移。伤害交回 TACZ 自己的结算；未装 TACZ 时弹甲没有任何效果，护甲退回原版数值（用户拍板时已确认接受）。

**为什么不是「加个开关默认关」**：
- 这套系统的成本不在运行期，在**维护面**：`compat/tacz/` 三个类 29 个 public static 方法全是反射（TACZ 是软依赖，不能编译期 import），TACZ 每次改内部签名我们都得跟着改；再加上自研的弹药目录（`BulletItemCatalog` 按 `TimelessAPI.getAllCommonAmmoIndex()` 枚举真实弹种）、弹匣规则、压弹计时、伤害矩阵，是一整条要跟着上游漂移的链。
- 0.6.0 **未发布**，按项目既定的「大胆切割」原则（见 D-34），留着开关只是留着债。加开关还得给开关写配置页、写 Web 表单、写文档、写测试——成本比删掉还高。
- 用户判断「别人实现得更好」是成立的：TACZ 上游的弹道与伤害结算本来就是它的核心功能，我们在旁边叠一层「等级 × 部位系数」既重复又容易与它的护甲计算打架。

**★ 三处连锁必须一起改**（漏一处就是静默错位）：
1. **世界规则位序**：`WorldFeature` 删 `BALLISTIC` / `BULLET` 两位后，`MANUFACTURE.ordinal()` 从 16 变 **14**，位图掩码 `1L << 16` 必须同步改成 **`1L << 14` = 16384**，`CONTAINER` 落到 `values()[13]`。**位序契约只在同版本内有效**——0.6.0 未发布所以能删中间位；已发布版本要删中间的位只能置为保留位。
2. **配置页清单**：`CfgSchemas.pageIds()`（18 → 16）、`ConfigPaths.Module`（14 → 13，删 `BALLISTIC`）、`CfgSchemaProvider` 的两个 case、`ClientConfigCommand` 的页名单、`ConfigPathTests` 的硬断言——五处任一处不同步就是「页存在但读不到文件」或测试直接红。
3. **语言键成对删**：1511 → 1455（56 条），含 `gui.dn.tool.feature.<id>` 这类**动态拼键**（按功能 id 拼出来的），只删静态键会留裸键。

**踩过的坑**：
- **`check-javac.py` 的假阴性**：它的 classpath 含 `build/classes/java/main`，删掉源文件后旧 `.class` 还在，引用方照样能解析 → `EXIT=0` 是**假的**。删包后**必须先 `rm -rf build/classes/java/main`** 再跑。
- **Web 删除顺序**：`index.html` 要先按行号**从后往前**删整段、再做字符串替换；反过来做会先把行合并、行号全错、删到隔壁段落。
- **补丁脚本必须按文件累积**（`by_file` 字典 + 「命中 0 次且 `new in text` 时跳过」实现幂等）：第一版每条各读一次原文件，后一条覆盖前一条的改动。
- **Python 常量必须先定义再使用**：把 `CHG_SECTION` 常量写在文件末尾、`patch()` 调用写在前面，直接 `NameError`。按执行顺序求值，不是按声明。
- **不要用 heredoc / 字符串拼装生成含长中文单引号字符串的 Python 脚本**：`|` 后跟换行会变成 `SyntaxError: unterminated string literal`，直接 `write` 文件。

**不变量**：
- 世界规则现在是 **15 位**，最后一位是 `MANUFACTURE`（`ordinal() == 14`，掩码 `16384`）。
- 配置页 **16 页**，游戏内编辑器与 Web 导航都不再出现「弹甲 / 弹夹」。
- 本模组对 TACZ **零依赖**：`mods.toml` 无 tacz 依赖块、`build.gradle` 无 `compileOnly files(tacz_jar_path)`、`gradle.properties` 无 `tacz_jar_path`。
- 老存档里带 `dn.BulletTier` / `dn.MagLevels` / `dn.ArmorTier` 的 NBT **不会报错，只是没人读了**——不需要写迁移。
- `libs/tacz-1.20.1-1.1.8-hotfix.jar` 保留在仓库里但**不再被任何构建脚本引用**（将来若重新需要联动可以捡回来）。

## D-69 移除 ModularUI，配置界面改为自绘 + 设计令牌单一真源（用户 m14724，2026-12-06）

**背景**：用户 m14724 同一句话里有三条要求，第 1 条「砍掉子弹分级与弹甲」是 B12-A（D-68），第 2 条「重构 UI 设计」与第 3 条「思考 modularui 是不是必要的、后续会不会阻碍发展」是 B12-B。用户 m14772 的 `ask_user_question` 三项全选 Recommended：`ui_scope` = 「先立设计系统 + 重做四个高频界面」、`modularui` = 「移除，自己写 schema 渲染器」。

**结论：ModularUI 不必要，而且会阻碍发展——整块删除。** 三条证据（都不是拍脑袋）：

1. **上游只发三个 MC 版本**。Modrinth API 实测（`https://api.modrinth.com/v2/project/modularui/version?game_versions=["1.20.1"]`）：`project_id` `Ecvd12QC`、作者 brachy、LGPL-3.0-only、`client_side: required` / `server_side: optional`，支持版本只有 **`1.12.2` / `1.20.1` / `1.7.10`**；1.20.1 的序列是 `3.1.1`（2026-02-06 alpha）→ `3.1.4` → `3.1.5` → `3.2.0` → `3.3.0`（alpha）→ **`3.3.1`（2026-06-29 release，下载 582 次）**，**没有 1.21.x、也没有 NeoForge 构建**。我们一旦升 MC 大版本，16 个配置页会全部卡在「库不跟进」上。
2. **schema 层本来就在库外面**。`config/schema/` 9 文件 3,660 行（`CfgSchemaProvider` 1066 / `CfgSchemas` 871 / `CfgJsonPath` 561 / `CfgSchemaDiff` 445 / `CfgField` 191 / `CfgSchemaJson` 191 / `CfgSuggests` 179 / `CfgFieldType` 85 / `CfgSchema` 71）**零 `brachy.*` 依赖**。库只承担「把 `CfgField` 画成控件」这一段，这层自己写 1,000 行就够——事实上 `DnConfigScreen` 写了 1,074 行。
3. **它是 `mandatory=true` 的必需前置**。玩家为了改个配置要多装 2.38 MB 的 mod，缺库或版本低于 3.3 直接启动失败（W18 刻意选的「宁可启动失败也不要静默降级」）。这个交换在「库会跟着 MC 大版本走」时成立，在证据 1 面前不成立。

**为什么不是「留着但降为可选」**：可选化只能解决证据 3（少装一个 mod），解决不了证据 1（升大版本时界面全废）。而只要库还在，就得维护「有库分支 / 无库分支」两套界面代码，`ModularUIRuntime` 那层探测 + `ModularUIBridge` 那层转发 + 两套 `mods.toml` 语义——成本比自绘高。**要么全用，要么全不用，不要半留。**

**删了什么**（`client/modularui/` 8 文件 3,509 行）：
- `LootConfigScreen` 1058 / `GenericConfigScreen` 841 / `DoorConfigScreen` 574 / `DnModularTheme` 325 / `DfsWorkbenchConfigScreen` 258 / `ModularUIRuntime` 190 / `WorldRuleConfigScreen` 179 / `ModularUIBridge` 84。
- `mods.toml` 的 `[[dependencies.${mod_id}]]` 块（`modId="modularui"` / `mandatory=true` / `versionRange="[3.3,)"` / `ordering="AFTER"` / `side="CLIENT"`）。
- `build.gradle` 的 `compileOnly files(modularui_dev_jar_path)`、`gradle.properties` 的 `modularui_dev_jar_path`、`build/check-javac.py` 的 `EXTRA_JARS` 第 3 项。
- `ClientSetup` 整个 `onCommonSetup(FMLCommonSetupEvent)`（原来只有一行 `event.enqueueWork(ModularUIRuntime::registerTheme)`）。
- `ClientConfigCommand` 的 14 处 `ModularUIRuntime.*`、5 处 `modularUILoaded()` 判块、10 处 `msg.dn.config.modularui_missing` 提示、`warnModularUIMissing()` 整个方法。

**新增了什么**（8 个类）：
- `client/gui/DnTokens`（约 300 行）：**设计令牌唯一真源，零 MC import**——这是它能在 GameTest 里被断言的前提。三级背景 / 描边三档 / 单金 / 文字四级 / 语义色五档 / 品质五档 / 开关 / 槽位 / 滚动条 / 几何常量 + `scrim` / `withAlpha` / `mix`。
- `client/gui/DnConfigChrome`（约 300 行）：五个配置界面共用的 `panel` / `title` / `hint` / `button` / `dangerButton` / `toggle` / `tabs` / `tabHit` / `scrollbar` / `ellipsize` / `text`。
- `client/gui/DnConfigScreen`（**1,074 行**）/ `DnWorldRuleScreen` / `DnLootConfigScreen` / `DnDoorConfigScreen` / `DnDfsWorkbenchScreen`：五个原生界面。
- `test/DnTokenTests`（8 个 `@GameTest`）。

**为什么保留 `DnUiTheme` 这个类名而不直接删**：它还承载 **25 个绘制方法**（`drawPanelShell` / `drawPanel` / `drawSectionLabel` / `drawSlotFrame` / `drawSlotHover` / `drawRaritySlot` / `drawScrollbar` / `thumbHeight` / `thumbY` / `truncatePx` …），被 **38 个文件**引用。把「怎么画」和「用什么色」拆成两个类会让 25 个界面同时改 import 与前缀，收益为零。**所以 `DnUiTheme` 的常量全部改成 `DnTokens` 别名，方法一字未动。**

**两套主题合流（顺带修掉一个长期存在的分裂）**：`DnUiTheme` 与 `DnPanelTheme` 以前同语义不同值——主文本 `0xF0F2F8` vs `0xE0E6F0`；`DnUiTheme.HOVER_BORDER = 0xFFE3B653`（金）vs `DnPanelTheme.ACCENT = 0xFF66CCFF`（**青蓝**）。同一个模组里两套色系并存，`DnPanelTheme` 被 7 个界面用（`LoadoutScreen` / `MatchLobbyScreen` / `PartyScreen` / `SafeLockScreen` / `SpecialOpsScreen` / `TradeScreen`）。现在 `DnPanelTheme.ACCENT` 也是金色，`DnTokenTests.accentColorsConverged` 把这条钉死。

**★ 三条不变量（都由 `DnTokenTests` 守着，改色改错就红）**：
1. **开关填充 ≠ 边框**（`TOGGLE_ON_BG != TOGGLE_ON_EDGE`、`TOGGLE_OFF_BG != TOGGLE_OFF_EDGE`、`TOGGLE_ON_BG != TOGGLE_OFF_BG`）——W18 事故（用户 m02470「勾选框的边框颜色要和勾选颜色不同，不然 config world 的界面连着一片黄色方块」）的直接遗产。
2. **语义色两两互异**，且**品质最高档不与危险色撞**。tacz_armory 报告 §6 第 8 条点名它的最高品质红 `#FFD99894` 与危险红 `#FFD43B46` 撞色；我们刻意把 `QUALITY_LEGENDARY` 定成橙金 `0xFFE8A15C`。
3. **对比度**：`TEXT_PRIMARY` 对三档底色 ≥ 7:1（AAA），`TEXT_SECONDARY` / `TEXT_MUTED` / `TEXT_FAINT` ≥ 4.5:1（AA）。**第一版 `TEXT_FAINT = 0xFF6E747C` 实测只有 3.80 / 4.09 / 3.49 → 不合格，改成 `0xFF8A8A90` 后 5.22 / 5.50 / 4.80 全过**——「弱」是层次，不是可读性的豁免。

**★ 踩坑（本轮新增，写进 AGENTS.md §3 第 16 条）**：
1. **GameTest 里不能调用任何客户端类的方法**。`DnTokenTests.worldScrimUsesTokenAlpha` 首跑红，报 `Attempted to load class net/minecraft/client/player/LocalPlayer for invalid dist DEDICATED_SERVER`——它调了 `DnUiTheme.worldColor(...)`，而 `DnUiTheme` 是纯客户端类，专用服务端里真正调用会被 `RuntimeDistCleaner` 拦下。**同文件里那些别名断言之所以没事，是因为 `static final int` 常量在编译期就被内联成字面量、根本不触发类加载**——而方法调用会。修法：断言对象换成真源 `DnTokens.scrim`。**通用规则：GameTest 只能引用客户端类的 `static final` 常量，不能调用它的方法；要测逻辑就把逻辑搬到无 MC 依赖的类里。**
2. **`Screen.rebuildWidgets()` 是 `final`**。`DnDoorConfigScreen` 第一版把重建方法叫 `rebuildWidgets`，编译报「无法覆盖 Screen 中的 rebuildWidgets()；被覆盖的方法为 final」→ 改名 `rebuildFields`。
3. **`gradle.properties` 是 UTF-8 不是 GBK**。`read_text(encoding='gbk')` 报 `UnicodeDecodeError: 'gbk' codec can't decode byte 0xa7 in position 1250`。判断编码要先 `read_bytes()` 逐个 try，不要凭「Windows 上的 .properties 都是 GBK」想当然。
4. **Minecraft 自带的 gson 2.10 里 `JsonPrimitive` 没有 `valueOf` 静态工厂**（那是独立 gson 才有的）。`JsonPrimitive.valueOf(true)` 编译期就报「找不到符号」→ 一律 `new JsonPrimitive(...)`。与 `JsonArray` 没有 `clear()`、`JsonObject` 没有 `isEmpty()` 是同一类坑。

**不变量**：
- 本模组**零界面前置库**。`grep -rn "client.modularui\|brachy\." --include=*.java src/main/java/` 必须零命中。
- `DnTokens` 是**唯一色值来源**。任何界面类里再出现硬编码 ARGB 字面量都算回归（`DnUiTheme` 里那三个 `SCROLL_*` 私有常量是 B12-C 的收敛目标）。
- 三条不变量（开关填充≠边框 / 语义色互异 / 对比度 AA+）由 `DnTokenTests` 守着，**改色必须让 8 例继续绿**。
- 分组判据一律用 `feature.system() == group`，**不许用 `inSystem(group)`**——`WorldSystem.BOTH.includes()` 对任何功能都为 true。
- 配置页仍是 **16 页**（B12-A 之后的数量），`PAGE_IDS` 与 `CfgSchemas.pageIds()` 必须一致。
- 语言键 `zh_cn` / `en_us` 各 **1457** 条、键集一致。
- `PROTOCOL` 保持 `dn6`、`mod_version` 保持 `0.6.0Beta`（用户 m00441 拍板「当前版本没公开，不用升级协议版本」）。

## D-70 四个高频界面收进同一套 chrome，而不是各改各的（用户 m16874「B12-C」，2026-12-06）

**背景**：B12-B 建了 `DnTokens`（设计令牌唯一真源）与 `DnConfigChrome`（共用绘制层），但只用在五个配置界面上。战局大厅 / 队伍 / 终端 / 战备这四个**玩家最常开的界面**还是各自为政——`TerminalScreen` 自绘按钮、`PartyScreen` 自绘行 + `DnPanelTheme.drawButton`、`MatchLobbyScreen` 全走 `DnUiTheme`、`LoadoutScreen` 全走 `AbstractContainerScreen` 的默认绘制 + 手画面板底。标题带高度有 20/22/24/26 四种值，同一屏里能同时出现两三种按钮样式。这正是 `C:\CodeSpace\TEMP\tacz_armory_ui_report.md` §6 第 1 条点名的形状：它的 7 套主题类里 14 个色值跨类重复、金色在 6 处各写一遍、338 个硬编码 ARGB 散落 1,967 处。

**结论：四个界面全部改走 `DnConfigChrome` + `DnTokens`，`DnConfigChrome` 补四项能力（`HEADER_BAR_H` / `SECTION_H` / `headerBar` / `titleInBar` / `listRow` / `sectionHeader`），不新建第四套主题类。**

**为什么不是「各改各的颜色」**：只换色值不动绘制层，等于把「四套绘制层」变成「四套长得像的绘制层」——下次要调按钮内边距、要加悬停动效、要让禁用态更明显，还是得改四处。抽 chrome 之后「怎么画」只有一份，四个界面只说「这里有个按钮」「这行被选中了」。

**为什么 `listRow` 刻意不描整圈边框**：一列十几行每行描一圈 1px 边，视觉上会变成表格栅格，比行里的文字更抢眼；而且悬停时整圈变色会让列表在鼠标移动时不停闪。所以只保留：选中 = 暗金底 + 左侧 2px 金条；悬停 = 提亮一档底色；底部 1px 发丝线分隔。**左侧竖条是这个设计系统里表达「选中/强调」的唯一手段**（配置页的页签选中、分组标题、`titleInBar` 的标题前缀用的都是它）。

**为什么抽 `HEADER_BAR_H` 常量而不是让各界面自己算**：四个界面的标题带一旦高度不同，同一个人从终端切到大厅再切到队伍，会看到标题文字在垂直方向上跳三下。这类「同一套 UI 里同一个东西大小不一」的不适感很难被玩家说清楚，但一定被感知到。

**为什么加 `build/check-ui-tokens.py` 而不是只靠约定**：tacz_armory 那份报告已经证明「大家记得用 token」是守不住的——它自己的作者显然是懂设计的（有 `UiBaseline` 这种命名），依然写出了 338 个硬编码色值。守卫三条判据：① 12 个已迁移文件**剥掉注释后**禁止 8 位 ARGB 字面量与负数色值；② 全目录字面量总数 83 为基线、只减不增；③ `DnTokens` 自己豁免（它就是真源）。**它第一次跑就抓到三处真违规**——`DnUiTheme.drawPanel` 的 `0x18FFFFFF`（→ `HIGHLIGHT`）与 `-15263459` / `-12631220`（→ `BORDER_FAINT` / `BORDER_STRONG`）、`DnLootConfigScreen` 弹窗压暗 `0xB0060910`（→ `withAlpha(BG_BASE, 0xB0)`）。负数色值是 `gg.fill(..., -N)` 这种写法，肉眼极难发现，正则必须同时覆盖两种形式。

**★ 踩坑一：删配置页要同时搜三处**。B12-A 删掉 `magazines`（弹匣）页时改了 `CfgSchemas.pageIds()` 与 `ClientConfigCommand.PAGE_IDS` 两处，**漏了 `TerminalScreen` 的入口清单**。后果是终端里那个「弹匣」按钮点了毫无反应——`openGenericPage` 的页名校验静默拒绝，不报错、不提示、不抛异常。**前两处是断言（编译期/测试期能发现），第三处是按钮（只有玩家点下去才知道）**。以后删页必须 `grep -rn '"<pageId>"' src/main/java/` 全扫一遍。

**★ 踩坑二：`Component.translatable(key, args...)` 传参前必须确认那个键的文案里真有占位符**。`gui.dn.party.members`（「成员」）与 `gui.dn.party.pending`（「待审批」）都没有 `%s`，写成 `Component.translatable(KEY_MEMBERS, size, maxSize)` 时参数被原版**静默丢弃**——界面上只剩「成员」两个字、人数消失，不报错、不警告、测试也测不到（语言键存在、数量也对）。改成 `.append("  " + size + "/" + maxSize)`。

**★ 踩坑三：`DnConfigChrome.dangerButton` 只有 8 个参数**（`gg, font, x, y, w, h, Component label, boolean hovered`），没有 `active`；`button` 有 9 个（多一个 `active`）。第一次给 `dangerButton` 多传一个 `true` 报「无法应用」。

**★ 踩坑四：`AbstractContainerScreen.renderLabels` 里拿不到面板坐标**。原版把**屏幕坐标**原样传进去，而 `renderLabels` 是在 `pushPose + translate(leftPos, topPos)` 之内调用的，写进去的坐标是面板相对坐标。要判悬停必须自己算 `hx = mouseX - leftPos` / `hy = mouseY - topPos`——B11-5c 时战备界面的分类按钮与商品行**没有悬停反馈**就是因为这个，B12-C 补上后它们第一次会亮。

**不变量（后续改这四个界面必须守住）**
- 四个界面的面板/标题带/列表行/按钮/开关/滚动条**一律走 `DnConfigChrome`**，不自己 `gg.fill` 面板底。
- 颜色只从 `DnTokens` 取；`check-ui-tokens.py` 必须继续 `PASS`，基线 83 只减不增。
- 「选中/强调」只用左侧 2px 竖条 + 暗金底，**不描整圈边框**。
- `HEADER_BAR_H` / `SECTION_H` 是这四个界面与五个配置页的共同标题带高度，不许各写一份。
- 删配置页要同时搜 `CfgSchemas.pageIds()` / `ClientConfigCommand.PAGE_IDS` / `TerminalScreen` 入口清单三处。
- `Component.translatable(key, args...)` 传参前先确认文案里有占位符。
- `PROTOCOL` 保持 `dn6`、`mod_version` 保持 `0.6.0Beta`。

## D-71 文字投影交给原版，界面颜色一律走 token 且由脚本零容忍守着（用户 m17177，2026-12-06）

**背景**：用户 m17177 附截图反馈「有时候有一些字看起来像2层字叠起来」，同时要求「继续改其他的」（即 B12-C 汇报里点明的剩余 10 个界面迁移）。

**结论一：投影不再手写，交给原版 `Font`。**
- `DnUiTheme.drawStringWithShadow` 原实现是「先画一遍 `x+1, y+1` 的不透明近黑 `TEXT_SHADOW`，再画一遍正文」。拉丁字母笔画细，错开 1px 还能读成阴影；**中文笔画密，同一笔被撑粗一倍就是重影**。这是「看起来像 2 层字」的唯一根因（不是字体、不是 GUI 缩放、不是抗锯齿）。
- 改成 `gg.drawString(font, text, x, y, color, true)`：原版按 **25% 亮度**把字形重绘到 `(x+1, y+1)`，**只画最右列与最下行**，笔画不变粗；阴影色由 `color & 0xFCFCFC >> 2` 派生，深浅色文字自动得到相称的影。
- **为什么改一个方法就够**：全仓 70 处调用点全部走这一个入口，改方法体即全体受益。**这也是当初把它抽成一个方法的价值**——如果 70 处各自手写双绘，这次要改 70 次。
- **`TEXT_SHADOW` 保留**：它仍被 `drawMiniIndicator` 当 3×3 影块用（画暗角小方块，不是文字投影）。
- **反面教材写进代码注释**：以后谁再写「先画一遍暗色再画一遍亮色」，就是把这条 bug 请回来。全仓 `grep "x + 1, y + 1"` 现在只命中 `gg.fill` 的矩形偏移与该方法自身。

**结论二：颜色字面量零容忍，而不是「基线只减不增」。**
- B12-C 建的 `check-ui-tokens.py` 是渐进式判据（12 个已迁移文件零字面量 + 全目录总数 83 为基线）。B12-D 把剩下 15 个界面全部迁完后，**基线失去意义**——留着「允许 83 处」等于给后来者留了 83 次偷懒的机会。
- 现在的判据：扫 `client/gui/` 全部 **45** 个文件、只豁免 `DnTokens.java`，三条正则任一命中即 FAIL（8 位 ARGB / 6 位 RGB / `fill`/`fillGradient`/`renderOutline`/`drawString`/`drawCenteredString` 参数里的大负数），先剥注释再判。
- **★ 新增「6 位 RGB」那条是本轮最重要的教训**：B12-C 的脚本只拦 `0x[0-9A-Fa-f]{8}`，结果 `0xFFAA00`（没写 alpha 的橙）一路漏过去——`WarehouseScreen` / `WorkbenchScreen` / `ManufactureScreen` 里那些「橙标题」「蓝信息」**全是 6 位形式**。**没写 alpha 不等于不是颜色**；写守卫时按「颜色可能怎么写」列举，不要按「我们习惯怎么写」列举。
- 正则还要加 `(?<![0-9A-Fa-fx])` 前视，否则 `0xFFAA0012` 这种 8 位值会被当成「6 位的 `0xFFAA00` + 尾巴 `12`」重复计数（报出来的数字会翻倍）。
- **故意豁免的 5 处**（每一处都有理由）：`network/packet/PointMarkersTypes.colorOf` 六色板（服务端下发的点位语义色，是跨端协议的一部分）、`grid/GridClassConfig.DEFAULT_BG`（默认方块色，属数据不属界面）、`mixin/dfs/DfsHomeMixin.SOLID_BG`（必须与 DFS 原生界面同色，否则切过去像闪了一下）、`test/DnTokenTests`（断言里要写期望值）、`DnTokens` 自己。

**结论三：迁移的真正收益是「同一个意思在哪儿都是同一个颜色」，不是好看。**
迁完顺带发现四处语义冲突，全部统一：深绿选中底 `0xFF2E4A2E`（撤离点「已标记」+ 队伍选中）→ `ACCENT_DIM` + 左金条；纯蓝选中分类 `0xFF2563EB`（交易行，全模组最后一处蓝）→ `ACCENT_DIM`；青蓝描边 `0xFF66CCFF`（动作栏提示，W16 时代 `DnPanelTheme.ACCENT` 的遗留）→ `INFO`；旧金 `0xFFE3B653`（引导教程完成圆点，与 `ACCENT` 差 4 个色阶）→ `ACCENT`。

**不变量**：
1. `client/gui/` 下除 `DnTokens.java` 外**不许出现任何颜色字面量**，`build/check-ui-tokens.py` 必须 PASS。
2. 文字投影只用原版 `gg.drawString(..., true)`，**不许手写双绘**。
3. 新增语义色先进 `DnTokens` 再引用；确实不能进（跨端协议、数据默认值）的要在 `ALLOW` 里写明「为什么它不是界面颜色」。
4. 复跑 GameTest 前先确认没有残留 `java.exe` 占 `run/` 锁——**判据是日志 mtime，不是「命令返回成功」**。

**踩坑**：
- 首次 `runGameTestServer` 挂到 600s 超时、日志停在上一轮：两个残留 `java.exe`（PID 62108 / 61524）占着 `run/` 的 `DirectoryLock`。`taskkill //PID ... //F` + `rm -f run/logs/latest.log` 后 1m 21s 通过。
- `WorkbenchScreen` 里「xN」两处完全相同，补丁脚本必须用 `(old, new, 2)` 三元组指定期望命中数。

## D-72. 配置系统改进走「载体跟着概念走」，不走「更好的表单」

**背景**：用户 m17407 提出「改进配置系统，让配置系统更方便，填表单之比写指令好一点点」。我第一版提了五项表单改进（搜索 / 说明 tooltip / 恢复默认 / dirty 标记 / 范围提示），被 m17518 一句「可是这不还是表单吗？」否掉；第二版提「把配置对象做成方块」，被 m17561「不只是方块，有时候物品+HUD显示更适合」修正。

**结论**：配置系统的真正短板不是表单做得糙，是**载体选错了**。表单把空间问题变成数字问题——「这个撤离点放在这儿合适吗」被翻译成「min_x = 100、max_x = 120」，而玩家真正想问的是「走过去看看那块地」。所以改进方向是：**配置对象本来是什么形态，就用什么形态去配它**。

**这一批（B12-E）只做「本来就在空间里的东西」**：
- 撤离点范围、出生点、购买区、刷兵点 → 世界线框（配的时候就能看见位置与形状）。
- 表单保留，因为精确值与批量编辑仍然只能靠数字；两者用 `FieldHint` 连起来。

**为什么不直接做方块**：
1. 方块会引入「放置 / 破坏 / 存档 / 方块实体 capability / 掉落」一整套负担，而撤离点的真源是 `extract/points.json`，方块只是它的一种视图——做成方块后要处理「文件被手改、方块还在」的不一致。
2. 用户 m17561 已经点明「有时候物品+HUD显示更适合」，说明他要的不是「全部变方块」，而是**按概念选载体**。
3. 线框是纯客户端渲染，不写任何存档，关掉界面就没了——**改动面最小，回退成本最低**。

**为什么保留表单**：`extract_points` 一次要改 6 个数字，用世界拖拽改 6 个数字比敲数字慢；批量复制一个点更只能用表单。**表单给精度，线框给空间感，缺一不可。**

**★ 协议设计：`shape` + 六个通用 `double`**。box 要六轴、cylinder 要「圆心 + 半径 + 高度」、点只要三轴，字段数不同。做多态 record 要么每加形状改协议、要么客户端加一堆子类型分支；用「形状字节 + 六个通用分量」后，**以后加球形只要加一个常量**。代价是每种形状要自己解释哪个 `g` 是什么，所以 `WorldObject.hasGeometry()` 按 shape 分别判，别处不许直接读 `g3`。

**★ 形状越界必须在紧凑构造器里夹，不能只在 `decode` 里夹**。首跑 GameTest 就是这条红的：`configscenetests.unknownshapefallsback` 报「未知形状应回落 SHAPE_POINT，实际 99」——服务端算出一个越界形状照样会发出去，客户端 `switch` 落到 `default` 把它当点画，**看上去能用、实际画错了还不报错**。在真源处夹住，构建期与解码期就有同一套保证。

**★ `objectIndex` 用 `+1` 编码**：`-1` 表示「这条提示没有对应对象」（`spawner_groups` 这种聚合字段），而 `FriendlyByteBuf.writeVarInt` 不支持负数。

**★ 客户端必须做路径前缀回退**：表单行是叶子级（`extract_points[0].radius`），世界对象是元素级（`extract_points[0]`）。`objectOf` 先精确匹配、再按 `path + "."` 回退——不回退的话点「半径」那一行什么都不会高亮，而那正是玩家最常点的地方。

**不变量**：
1. 场景只在 `extract` / `raid:<id>` / `bomb:<id>` 三页生效，其余页发空串清屏。
2. 关界面必须清场景（`onClose` 发空包），否则留下无从解释的线框。
3. 权限只有一道门：`PointMarkerService.hasAccess`（OP 2），场景不另造一套。
4. 渲染只用 `Stage.AFTER_PARTICLES`（`AFTER_TRANSLUCENT_BLOCKS` 在 1.20.1 不被派发）。
5. 几何非法必须画红（`FLAG_BROKEN` 优先级高于一切）。
6. 渲染类不进 GameTest（专用服务端会 `RuntimeDistCleaner` 拦下）。


## D-73 删爆破、移除 InfiniVerse、空维度多实例与转正式版（用户 m18615，2026-12-08）

**背景**：用户 m18615 原话（逐字）「爆破也删了，InfiniVerse移除依赖，多实例方式改成这样，管理员还需要配置战局的范围，开启多实例后，尝试把战局放到一个全空维度当中去拜访，战局与战局之间至少将1024个距离，从这个版本其，模组不再使用beta状态，成为正式版」。四件事一次拍板，本批拆成 B13-A / B13-B / B13-C / B13-D 四段落地。

**结论一：爆破整块删除，不是「关掉」**。和 B12-A 删子弹分级一样，这次也是纯减法而不是隐藏入口——留着代码就要跟着改世界规则位序、配置页、Web 页签、语言键、网络包，每一处都是长期负担。删掉之后 `MatchType` 只剩 `RAID`，`WorldFeature` 从 15 位降到 14 位，配置页 16 → 15，注册项 89 → 84。

**★ 三处连锁必须一次改完**（和 B12-A 的教训同构）：① 世界规则位序（`WorldFeature` 枚举序就是位图位序，删中间项会让所有已存的 `world_rules.json` 位图错位——**0.6.0 未发布才敢删中间位，一旦发布过就只能末尾追加**）；② 配置页清单（`CfgSchemas.pageIds()` / `CfgSchemaProvider.byPage` 的 switch / `ClientConfigCommand.PAGE_IDS` / **`TerminalScreen` 入口清单**，四处）；③ 语言键成对删（删前跑 `build/b13-langdel.py` 逐个判定零引用，判定 `LIVE 0` 才删）。

**★ 删配置页要搜四处，第四处最容易被忘**：B12-C 漏了 `TerminalScreen` 的入口清单，结果终端里留了个点不动的死按钮（点它被 `openGenericPage` 的页名校验静默拒绝，玩家看到「按了没反应」）。本批四处一起改。

**结论二：InfiniVerse 依赖删掉，空维度用原版数据包**。原版 `MinecraftServer#createLevels` 启动时会遍历 `Registries.LEVEL_STEM`，把数据包里声明的维度一并创建——所以只要 jar 里有 `data/deltanexus/dimension/matches.json` + `dimension_type/match_void.json`，`server.getLevel(deltanexus:matches)` 就永远拿得到。**代价是这个维度随存档一起创建**，装了模组的每个存档都会多一个空维度，没有「按需创建」的原生途径。这个代价可以接受：一个空维度的 region 文件几乎不占空间，而依赖一个只发 1.20.1 的第三方维度库会在大版本升级时拖住我们（这正是 B12-B 删 ModularUI 的同一条理由）。

**结论三：多实例用「整块复制 + 一维排布 + 分帧推进」**。

- **为什么是复制而不是「在空维度里重新生成地形」**：管理员在源世界里搭的是手工地图，没有任何生成器能重现它。要一局一世界，只有复制这一条路。
- **为什么一维排布（沿 X 轴）而不是二维装箱**：一维没有装箱失败的可能，且 `originX = Σ(前面所有格子的 sizeX + minSpacing)` 这个公式让管理员一眼能从坐标算出第 N 局在哪。二维打包省空间，但省下来的空间对这个场景毫无价值——空维度是无限的。
- **为什么分帧**：一块 128×128×64 的地是 100 万格，一口气搬完服务器会卡好几秒。`prepare` 只登记任务并返回 true，真正搬运在 `tick` 里按 `world.blocks_per_tick`（默认 4096）推进，`isReady` 告诉 `MatchInstance` 的 PREPARING 阶段铺完了没有。
- **`min_spacing` 的语义是「边界之间」不是「原点之间」**：`originX(n+1) = originX(n) + sizeX(n) + minSpacing`。用户原话「战局与战局之间至少将1024个距离」指的是两块地之间要能走通，不是两个角之间空 1024 格。

**★ 本轮修掉一个会让老战局集体开不了局的真 bug（这是本批最重要的一条）**。`world.multi_instance` 默认 `true`（用户要「开启多实例」），而 `MatchRegistry.start` 原本用 `MatchWorldProvider.select()`——**它只看全局开关、不看这一局有没有配范围**。于是所有战局都被送进 `VoidMatchWorldProvider.prepare()`，而它遇到 `definition.bounds() == null` 直接 `return false` → `start` 拒绝开局。**升级上来的每一个老战局都会打不开**，而且报错信息是「准备失败」，没人会想到根因是「你没圈地」。

修法是**在选择提供者时把「这一局的配置」也考虑进去**：新增 `MatchWorldProvider.forDefinition(@Nullable MatchDefinition)`——`definition == null` 退回 `select()`；`multiInstance() && definition.bounds() != null` 走空维度；否则走固定世界。五个调用点全部换过去：`MatchRegistry` 的 `prepare` / `release`、`MatchEvents` 的 ENDED 释放与 `teleportToSpawn`、`RaidMatchInstance.worldReady`。

**★ `RaidMatchInstance.worldReady()` 那一处最隐蔽**：它原本问 `select()` 拿提供者，若拿到的不是空维度提供者就永远返回 `true`（「不需要准备」）。如果只改 `prepare` 不改它，配了 bounds 的战局会永远卡在「地没铺完」进不了 RUNNING——因为 `prepare` 走了空维度、`worldReady` 却还在问固定世界。

**★ 教训（可复用）**：「全局开关」与「这一局的开关」是两个不同的东西。凡是「按全局配置选一个策略，再用这个策略处理某一个具体对象」的地方，都要检查这个策略对该对象是否成立。默认值改成「更激进的那一档」（multi_instance: true）时，必须同时保证「不满足条件的对象能优雅回落」，否则升级即炸。

**结论四：版本号去掉 Beta 后缀，但不重置到 1.0.0**。用户说「从这个版本起，模组不再使用 beta 状态，成为正式版」，结合 m18420 拍板的版本号规则（每次改动代码末位 +1），落地是 `0.6.0Beta` → `0.6.1`。**不是 `1.0.0`**——那会同时改变「第几版」和「正式与否」两个维度，而用户只要求改后者。

**不变量**：
1. `WorldFeature` 的枚举序就是位图位序，**0.6.0 发布后禁止删中间位**，只能在末尾追加。
2. 删配置页必须同时改四处：`CfgSchemas.pageIds()` / `CfgSchemaProvider.byPage` / `ClientConfigCommand.PAGE_IDS` / `TerminalScreen` 入口清单。
3. `MatchWorldProvider.forDefinition` 是「按某一局选提供者」的唯一入口；`select()` 只用于「没有具体战局」的场景。
4. 没配 `bounds` 的战局必须能正常开局（留在源世界），这是 `VoidMatchWorldProviderTests.providerIsChosenByBoundsPresence` 守的东西。
5. `min_spacing` 永远按「边界之间」计算，不许改成原点间距。
6. `prepare` 不许同步搬方块——只能登记任务，搬运全部在 `tick` 里推进。
7. 空维度 id 必须与 jar 内 `data/deltanexus/dimension/matches.json` 的文件名一致（`world.void_dimension` 配错就是「维度不存在」，报错点离配置点很远）。
8. 版本号去掉 `Beta` 后缀时**不重置主次版本号**。

## D-74 两个 DFS 开关：禁用特勤处界面 + 无条件换角色（用户 m20931，2026-12-12）

**背景**：用户 m20931 原话「添加功能：特勤处开关，开启后直接禁用dfs特勤处界面，包括换角色；联动TACZ-CS-ARMORY（tcs），把我们的爆破模式和仓库，工作台什么什么的都按tcs它的UI风格接入进去，然后把dfs换角色的界面也按tcs的ui风格接进去；添加开关：无条件换角色，开启后dfs换角色不再需要浮木物品」。
同一条需求里的「TCS UI 风格化」经用户 m21386「那就不要了」当场作废，本轮只做两个开关。

### 结论一：开关名直接叫 `disabled`，不做布尔反演

字段是 `special_ops_disabled`，值 `true` = **禁用**特勤处。没有起名 `special_ops_enabled` 再取反——看配置的人在脑子里做布尔反演，写错一次就是「本想开、结果关了」，而且这种错误**不会报错、只会表现为「开关没生效」**，排查成本极高。

### 结论二：拦 `openToOperator()` 一处，而不是追八个调用方

`grep -n "openToOperator"` 全仓实测 **9 处**：定义 `DFGUI_MAIN.java:121`，调用点 8 个（`ClientCharacterSelectionState:358` / `CommanderInputHandler:65` / `GamblerInputHandler:122` / `GhrothInputHandler:49` / `LexNinjiaInputHandler:118` / `SaeedInputHandler:81` / `SpecialOperationsBaseInputHandler:43` / `UndeadInputHandler:71`）。

**选 `HEAD` 拦定义方的理由**：① 八个调用方将来可能变多（每加一个角色/输入处理器就多一处），拦定义方是**永久覆盖**；② `ci.cancel()` 之后 `lastSelectedTab = ...`、`closeOverlayPanels()`、`setScreen(new DFGUI_MAIN())` 三句全不执行，不会闪一帧再关；③ 反过来如果拦调用方，任何一处漏了就是「某个角色还能进特勤处」，而且漏的地方**只有玩家点到才发现**。

**代价**：将来若 DFS 把某个入口改成不走 `openToOperator()`，开关就会漏。已用 `grep` 全量核实当前版本没有第二条链，另有一条独立入口 `GtiSpecialOperationsScreen.open()`（`GtiSpecialOperationsScreen.java:17`）已单独拦。

### 结论三：`unlimited_reselect` 的 mixin 放 `"mixins"` 数组，不放 `"client"`

`CharacterSelectionManager` 与 `C2S_SelectCharacter` / `C2S_OpenSelectionOrShop` 都是**双端共有代码**。只拦客户端会得到最糟的半残状态：**界面上按钮亮着、点下去服务端照样扣浮木**——玩家花了东西，还以为开关没生效，然后去找管理员说「你那个开关是假的」。

同类先例：`DfsStartGameMixin` / `DfsHomeMixin` 只碰客户端界面所以放 `"client"`；本 mixin 碰的是服务端也会执行的判定，必须放 `"mixins"`。

### 结论四：运行时覆盖，不往存档写标记

原判定只有一行：`return player.getPersistentData().getBoolean(CHARACTER_RESELECTION_TAG);`（`CharacterSelectionManager.java:67`，纯读、无副作用，全仓调用点只有 `:178`）。

**没有**选择「开关打开时给所有玩家写 `CHARACTER_RESELECTION_TAG = true`」：那样开关关掉后标记还躺在存档里，**等于永久免费换角色**，而且管理员找不到地方把它清掉（要逐玩家改 NBT）。运行时在 `HEAD` 覆盖返回值是可逆的——开关一关，下一帧就恢复原语义。

### 结论五：两个开关默认都是 `false`

`DEFAULT_SPECIAL_OPS_DISABLED = false` / `DEFAULT_UNLIMITED_RESELECT = false`。装模组不等于要砸掉 DFS 的特勤处界面、也不等于要取消浮木约束——这两件事都是**明确的经济/流程决定**，必须管理员显式打开。

### 结论六：三个 mixin 的共同写法（延续 D-41 / D-63 / D-65）

`@Pseudo` + 字符串 `targets` + `require = 0` + `remap = false` + 方法体整体 `try/catch (Throwable ignored)`。**类字面量形式在目标类缺失时直接 `NoClassDefFoundError`**，字符串形式才会在类缺失时静默跳过。`require = 0` 只兜「注入点找不到」，**不兜「描述符不对」**（D-65 的崩服教训）——所以三个 mixin 的 `@Inject` 方法签名必须与目标方法逐字对齐：`open()` / `openToOperator()` 是无参静态 void（用 `CallbackInfo`），`hasCharacterReselection(Player)` 是带参静态 boolean（用 `CallbackInfoReturnable<Boolean>` 且形参列表前置 `Player`）。

### 不变量（改这两个开关前必须满足）

1. 开关字段名里的 `disabled` / `unlimited` **语义不可反转**；改语义必须同时改字段名。
2. `DfsReselectMixin` 拦的是 `openToOperator()` 的 `HEAD`，**不能改成拦调用方**——八处调用会随 DFS 版本变化，定义方是唯一稳定点。
3. `DfsUnlimitedReselectMixin` 必须在 `"mixins"` 数组里；移到 `"client"` 就是「客户端能点、服务端照扣」的回归。
4. **不许**用写持久化标记的方式实现 `unlimited_reselect`（不可回退）。
5. 两个开关默认值必须是 `false`；改默认值等于替所有服务器做决定。
6. 三个 mixin 的注入方法签名必须与目标方法逐字对齐（`require = 0` 不兜描述符错）。
7. `/dn dfs link` 不带参数时必须打印**六行**（含两个新开关）；`info(...)` 加行要同步 lang 两份。
