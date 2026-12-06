# DeltaNexus 状态表（STATUS）

> 用途：记录**哪些结论在当前工作树下可用**，避免反复跑 gradle。每次交付/大改后更新。
> **本文件是验证状态的唯一事实源**（见 `docs/LEAD-PROMPT.md` §5）；其它文档里的状态表只是它的视图，不许并存两份。
> 最近更新：2026-12-06（**B12-D 界面颜色全部收进 DnTokens + 修掉文字重影**——用户 m17177 原话「很好，没有太大问题，但是有时候有一些字看起来像2层字叠起来，继续改其他的」。★ **重影的根因不是字体也不是缩放，是`DnUiTheme.drawStringWithShadow` 把同一段字画了两遍**：原实现是 `gg.drawString(font, text, x + 1, y + 1, TEXT_SHADOW, false)` 再 `gg.drawString(font, text, x, y, color, false)`，阴影用的是不透明近黑 `TEXT_SHADOW = 0xFF0A0B0E`；拉丁字母笔画细、错开 1px 还能看出是阴影，中文笔画密，同一笔被撑粗一倍就成了「两层字」。全仓有 **70 处**调用它（`DnConfigScreen.java` 一个文件 14 处）。**修法是改用原版 `Font` 自带的投影**：`gg.drawString(font, text, x, y, color, true)`——它按 25% 亮度重绘到 `(x+1, y+1)`、只画字形最右列与最下行，笔画不变粗，阴影色由 `color & 0xFCFCFC >> 2` 派生，不再需要 `TEXT_SHADOW`。★ **顺手把「继续改其他的」做完**：`client/gui/` 下 15 个还没迁移的界面（`WarehouseScreen` 25 处 / `WorkbenchScreen` 17 处 / `ExtractListScreen` 7 / `TradeScreen` 6 / `TutorialScreen` 6 / `ManufactureScreen` 5 / `ToolSelectScreen` 5 / `CfgFilePickerScreen` 4 / `DnFeedbackPass` 3 / `ExtractMarkerOverlay` 2 / `ComputerDecryptScreen` / `SafeBoxOverlay` / `SpecialOpsScreen` 各 1，加上 `points/PointMarkersOverlay` / `hud/HudEditorScreen` / `grid/adapter/GridRenderAdapter`）全部换成 `DnTokens`，**共清零 88 处颜色字面量**。★ **顺带统一了三处语义冲突**：`ExtractListScreen` 与 `PartyScreen` 的深绿选中态 `0xFF2E4A2E` → `ACCENT_DIM` + 左侧金条；`TradeScreen` 的纯蓝选中分类 `0xFF2563EB` → `ACCENT_DIM`（全模组最后一处蓝）；`DnFeedbackPass` 的青蓝描边 `0xFF66CCFF` → `INFO`；`TutorialScreen` 的旧金 `0xFFE3B653` → `ACCENT`（与 `DnTokens.ACCENT` 有细微色差）。★ **`build/check-ui-tokens.py` 判据从「基线 83、只减不增」收紧成「零容忍」**：扫 `client/gui/` 全部 45 个文件、只豁免 `DnTokens.java`，三条正则（8 位 ARGB / **6 位 RGB** / 大负数色值）任一命中即 FAIL。**新增 6 位那条是这轮的关键教训**——B12-C 建脚本时只拦 8 位 ARGB，结果 `0xFFAA00`（没写 alpha 的橙）一路漏过去，`WarehouseScreen` / `WorkbenchScreen` / `ManufactureScreen` 里那些「橙标题」「蓝信息」全是 6 位形式；**没写 alpha 不等于不是颜色**。★ **故意不动的 5 处**：`network/packet/PointMarkersTypes.colorOf` 的六色板（服务端下发的点位语义色）、`grid/GridClassConfig.DEFAULT_BG`（默认方块色，属数据）、`mixin/dfs/DfsHomeMixin.SOLID_BG`（必须与 DFS 原生界面同色）、`test/DnTokenTests`（断言里要写期望值）、`DnTokens` 自己。验证：`rm -rf build/classes/java/main && python build/check-javac.py` → `FILES=493 EXIT=0 ERRORS=0 WARNINGS=0`（纯颜色替换，无类增删）/ `mc_gradle runGameTestServer` → `run/logs/latest.log:206-207` **`All 483 required tests passed :)`**（2026-12-06 21:43:56；用例数与 B12-C 相同，本批没碰服务端逻辑）/ `python build/check-ui-tokens.py` → **`UI TOKEN CHECK: PASS`**（45 个文件、0 处字面量）/ jar **4,045,567 B / 1534 条目** / 语言键仍 **1457-1457**（本批未增删文案）/ 注册项仍 **87**；jar 已装进测试客户端。详见 §3zk。
>
> **上一轮（B12-C）**：**B12-C 四个高频界面按设计令牌重画**——用户 m16874 只说「B12-C」，即上一轮点明的下一批：把**战局大厅 / 队伍 / 终端 / 战备**四个高频界面从各自为政的绘制代码收进同一套 chrome。★ **这一批的核心不是「换个颜色」，是让四个界面共用一套绘制层**：`DnConfigChrome` 从 261 行扩到 333 行，新增 `HEADER_BAR_H = 24` / `SECTION_H = 14` 两个公共常量与 `headerBar` / `titleInBar` / `listRow` / `sectionHeader` 四个方法——四个界面原来分别用 `DnUiTheme.drawPanel`、`drawPanelShell` + 手画分隔线、`DnPanelTheme.drawButton`、自绘 `gg.fill` 四种写法，标题带高度 20/22/24/26 四种值，同一屏里能同时出现三套按钮。★ **`listRow` 刻意不描整圈边框**：一列十几行每行描一圈会变成表格栅格，比内容本身更抢眼（tacz_armory 报告 §6 点名的「面板套面板」）；选中态改成「暗金底 `ACCENT_DIM` + 左侧 2px 金条」，悬停态 `BG_RAISED_HOVER`，底部只留 1px 发丝线。★ **删掉三处各自为政的颜色体系**：`TerminalScreen` 的 `BACKDROP = 0x99101014` / `BTN_BG = 0xFF1B222B` / `BTN_BG_HOVER = 0xFF2A3644` / `BTN_EDGE = 0xFF3C4A57` 四个字面量，`PartyScreen` 的 `ROW_BG = 0xFF1B222B` / `ROW_BG_HOVER = 0xFF2A3644` / **`ROW_BG_SELECTED = 0xFF2E4A2E`（全模组唯一一处绿，选中态反而不如金色醒目）** / `ROW_EDGE = 0xFF3C4A57`，`LoadoutScreen` 的 `PANEL_SOLID = 0xF00E1017` / 装备区底 `0xFF12151E` / 弹窗压暗 `0xA0000000`——**全部换成 `DnTokens` 常量**。★ **顺带修掉一个静默死按钮**：`TerminalScreen` 的「弹匣」入口（`page("magazines")`）在 B12-A 已经从 `CfgSchemas.pageIds()`（16 页）与 `ClientConfigCommand.PAGE_IDS`（16 项）一起删掉，但入口清单漏删 → 点它会被 `openGenericPage` 的页名校验静默拒绝，玩家看到「按了没反应」。★ **新增守卫脚本 `build/check-ui-tokens.py`**：① 12 个已迁移文件（四个高频界面 + 五个配置界面 + `DnConfigChrome` + `DnUiTheme` + `DnPanelTheme`）代码里禁止 8 位 ARGB 字面量与负数色值（先剥注释再判，注释里提旧值不算）；② 全目录字面量总数 **83** 为基线、**只减不增**——还没重画的 `WarehouseScreen`(25) / `WorkbenchScreen`(17) 等允许暂时留着，但谁再塞一个魔法色就红。tacz_armory 报告 §6 第 1 条记的正是「7 套主题类、14 个色值跨类重复、金色在 6 处各写一遍、338 个硬编码 ARGB」——只靠「大家记得用 token」是守不住的。验证：`rm -rf build/classes/java/main && python build/check-javac.py` → `FILES=493 EXIT=0 ERRORS=0 WARNINGS=0`（纯重画，无类增删）/ `mc_gradle runGameTestServer` → `run/logs/latest.log:200-202` **`All 483 required tests passed :)`**（2026-12-06 17:48:13；用例数与 B12-B 相同，本批只改绘制层，没碰服务端逻辑）/ `python build/check-ui-tokens.py` → **`UI TOKEN CHECK: PASS`**（83 = 基线）/ jar **4,044,947 B / 1534 条目** / 语言键仍 **1457-1457**（本批未增删文案）/ 注册项仍 **87**；jar 已装进测试客户端。详见 §3zj 与 `docs/DECISIONS.md` D-70。
>
> **上一轮（B12-B）**：2026-12-06（**B12-B 移除 ModularUI + 设计令牌 + 五个原生配置界面**——用户 m14724 原话「砍掉 子弹分级与弹甲 系统，我们不需要了，别人实现的更好，重构UI设计 @C:\\CodeSpace\\TEMP\\tacz_armory_ui_report.md 并且思考modularui是不是必要的，后续会不会阻碍我们发展」的第 2、3 条，拍板 m14772 选「先立设计系统 + 重做四个高频界面」与「移除，自己写 schema 渲染器」）。★ **ModularUI 整块删除，一个前置库都不留**：`client/modularui/` 8 文件 3,509 行（`GenericConfigScreen` 841 / `LootConfigScreen` 1058 / `DoorConfigScreen` 574 / `DnModularTheme` 325 / `DfsWorkbenchConfigScreen` 258 / `ModularUIRuntime` 190 / `WorldRuleConfigScreen` 179 / `ModularUIBridge` 84）连同 `mods.toml` 的 `mandatory=true` 依赖块、`build.gradle` 的 `compileOnly files(...)`、`gradle.properties` 的 `modularui_dev_jar_path`、`build/check-javac.py` extra 列表里的 dev jar 一起删。★ **三条证据说明它不是「可留可删」而是「该删」**：① Modrinth API 实测该库只发过 `1.12.2` / `1.20.1` / `1.7.10` 三个 MC 版本（1.20.1 的最后一个 release 是 2026-06-29 的 3.3.1，下载 582 次），**没有 1.21.x 也没有 NeoForge 构建**——我们一升大版本，16 个配置页全部卡住；② `config/schema/` 那 9 文件 3,660 行（`CfgSchemaProvider` / `CfgSchemas` / `CfgJsonPath` / `CfgSchemaDiff` / `CfgField` / `CfgSchemaJson` / `CfgSuggests` / `CfgFieldType` / `CfgSchema`）本来就零 `brachy.*` 依赖，库只负责「把 schema 画成控件」，这层自己写 1,000 行就够；③ 它是 `mandatory=true` 的**必需前置**，玩家为了改个配置要多装 2.38 MB 的 mod，缺库直接启动失败。★ **新增 8 个自绘类**：`DnTokens`（设计令牌唯一真源，对齐 `C:\CodeSpace\TEMP\tacz_armory_ui_report.md` 的暗底 + 单金 + 1px 冷灰描边 + 三级背景）、`DnConfigChrome`（五个配置界面共用的面板/按钮/开关/页签/滚动条绘制与命中层）、`DnConfigScreen`（1,074 行 schema 驱动通用渲染器，替 `GenericConfigScreen`）、`DnWorldRuleScreen` / `DnLootConfigScreen` / `DnDoorConfigScreen` / `DnDfsWorkbenchScreen`（四个专用页）、`DnTokenTests`（8 例不变量断言）。★ **`DnUiTheme` / `DnPanelTheme` 的常量全部改成 `DnTokens` 别名**——以前两套主题同语义不同值（主文本 `0xF0F2F8` vs `0xE0E6F0`，金色 `0xFFE3B653` vs `0xFF66CCFF` 的青蓝 `ACCENT`），现在 `DnPanelTheme.ACCENT` 也是金色，`DnTokenTests.accentColorsConverged` 钉死这条。★ **GameTest 踩了一个新坑（值得记）**：`DnTokenTests.worldScrimUsesTokenAlpha` 首跑红，报 `Attempted to load class net/minecraft/client/player/LocalPlayer for invalid dist DEDICATED_SERVER`——它调了 `DnUiTheme.worldColor(...)`，而 `DnUiTheme` 是纯客户端类，**在专用服务端里真正调用任何客户端类的方法都会被 `RuntimeDistCleaner` 拦下**；同文件里那些别名断言之所以没事，是因为 `static final int` 常量在编译期就被内联成字面量、根本不触发类加载。修法是把断言对象换成真源 `DnTokens.scrim(...)`。验证：`rm -rf build/classes/java/main && python build/check-javac.py` → `FILES=493 EXIT=0 ERRORS=0 WARNINGS=0`（删 8 加 8，与 B12-A 的 493 恰好持平）/ `mc_gradle runGameTestServer` → `run/logs/latest.log:200-201` **`All 483 required tests passed :)`**（2026-12-06 17:16:16；475 → 483 = `DnTokenTests` 8 例）/ jar **4,044,147 B / 1534 条目**（比 B12-A 的 4,038,840 B / 1539 条目多 5,307 B、少 5 条目：删掉 11 个 modularui `.class` 与 1 个资源、新增 11 个 `Dn*` `.class`）/ 语言键 **1457-1457**（删 `msg.dn.config.modularui_missing` 1 条、加 `gui.dn.cfg.on` / `.off` / `msg.dn.config.world.set` 3 条）/ 注册项仍 **87**；jar 已装进测试客户端，**客户端 `mods/` 里的 `modularui-mc1.20.1-3.3.1.jar` 可以删了**。详见 §3zi 与 `docs/DECISIONS.md` D-69。
>
> **上一轮（B12-A）**：2026-12-06（**B12-A 砍掉子弹分级与弹甲系统**——用户 m14724 原话「砍掉 子弹分级与弹甲 系统，我们不需要了，别人实现的更好，重构UI设计 @C:\\CodeSpace\\TEMP\\tacz_armory_ui_report.md 并且思考modularui是不是必要的，后续会不会阻碍我们发展」的第 1 条，拍板 m14772 选「全部删除，伤害交回 TACZ」）。★ **这一批是纯减法，删了 9,594 行、37 个类、5 个包**：`bullet/`（14 文件：分级配置 / 弹匣规则 / 弹药目录 / 装填队列 / NBT / TACZ 反射桥）与 `ballistic/`（6 文件：护甲等级 / 部位系数 / 伤害结算 / tooltip）整包删除，`compat/tacz/`（3 文件）+ `compat/TaczRuntime` 一并删除——**它们全部只服务分级弹药，没有一个方法被别处用到**；连带删 `client/bullet/`（R 键换弹 + TACZ 客户端反射）、`BulletLevelHudOverlay` / `BulletLevelWheelScreen`、`server/BulletCommand`（443 行）、5 个子弹网络包、`BulletTests`（26 例）/ `BallisticTests`（9 例）与两份结构模板。★ **三处连锁必须一起改，少一处就编译不过或测试红**：① **世界规则 17 位 → 15 位**（`BALLISTIC` / `BULLET` 两位删除，`MANUFACTURE` 的 `ordinal()` 16 → 14、位图 `1L << 14` = 16384，`CONTAINER` 落到 `values()[13]`）——`B6WorldWiringTests` 的 `manufactureIsSeventeenthBit` 改名 `manufactureIsLastBit` 并按新序重写断言；② **配置页 18 → 16**（`CfgSchemas.pageIds()` 去掉 `ballistic` / `magazines`，`ConfigPaths.Module` 去掉 `BALLISTIC` 14 → 13 项，`ConfigPathTests` 的硬断言 14 → 13）——`B7ConfigSchemaTests.everypagehasschema` 首跑就是被这条抓红的（「B7 应有 18 个配置页，实际 16」）；③ **语言键 1511 → 1455**（成对删 56 键，含 `gui.dn.tool.feature.<id>` 这类动态拼键——枚举项删掉后不再被查）。★ **`check-javac` 有一个会骗人的假阴性**：它的 classpath 含 `build/classes/java/main`（上次产物），删掉源文件后旧 `.class` 还在 → 引用方照样解析 → **`EXIT=0` 是假的**。删完源文件必须 `rm -rf build/classes/java/main` 再跑；第一次删完 9,594 行后报 `FILES=498 EXIT=0`，清掉陈旧 class 立刻变 `EXIT=1` + 60 行错误。★ **Web 编辑器的删除顺序也有坑**：先按行号从后往前删，再做字符串替换——反过来做时带尾随 `\n` 的 `replace` 会把两行合并、行数变少，之后按原行号删就删错位置（第一版删到了 `cfgSchemaBullets` 中间）。验证：`rm -rf build/classes/java/main && python build/check-javac.py` → `FILES=493 EXIT=0 ERRORS=0 WARNINGS=0` / `mc_gradle runGameTestServer` → `run/logs/latest.log:207-208` **`All 475 required tests passed :)`**（2026-12-06 16:10:56；510 → 475 = 减 `BulletTests` 26 例 + `BallisticTests` 9 例）/ jar **4,038,840 B / 1539 条目**（比 P 键 OP 2 的 4,224,131 B / 1595 条目少 185,291 B / 56 条目）/ 语言键 **1455-1455** / 注册项 92 → **87**（`grep -c '::encode'`，减 5 个子弹包）；jar 已装进测试客户端。详见 §3zh 与 `docs/DECISIONS.md` D-68。
>
> **再上一轮（P 键终端面板 OP 2）**：2026-11-29（**P 键终端面板改为「OP 2 才能打开」**——用户 m00004 原话「帮我修改模组，p键面版应该要op2才能打开」）。★ **这个判定不能放客户端**：javap 全 jar 检索，`LocalPlayer` 的 `permissionLevel` 只有 `net/minecraft/client/server/IntegratedServer.publishServer` 会写（单人开房间时把主机 OP 灌进来），联机服务器下客户端恒 0 —— 客户端判 `hasPermissions(2)` 在单人测试看着完美、到真服务器全员打不开，是最坏的那种错。所以改成**服务端权威**：P 键与裸 `/dn` 只发一个空的 `C2STerminalOpenPacket`，服务端 `TerminalService.requestOpen(player)` 判 `player.hasPermissions(2)`（`ServerPlayer` 覆写走 `server.getProfilePermissions(gameProfile)`，与所有管理指令同口径），通过才回 `OpenScreenPacket(SCREEN_TERMINAL, ...)`、客户端 `ClientHandler` 收到才 `TerminalScreen.open()`；不通过回一条 `msg.dn.terminal.no_permission`（「三角联结终端需要 OP 等级 %s 才能打开」，%s 由 `TerminalService.REQUIRED_PERMISSION` 填，不写死 2）。验证：`FILES=530 EXIT=0` / `All 510 required tests passed :)` / jar 4,224,131 B / 1595 条目 / 语言键 1511-1511 / 注册项 91 → 92。详见 §3zg 与 `docs/DECISIONS.md` D-67。
>
> **上三轮（B11-5e）**：2026-11-21（**B11-5e 两条：接管可进入地区 + 保存后回 DFS 开始游戏页**——用户 m13853 原话「然后我不是让你把这个改成我们的对局吗,点击保存起装之后应该返回dfs开始游戏界面，」的落地）。★ **第一条推翻了两轮前的拍板**：m12193/m12387 当时定的是「禁用可进入地区 = 用不了 + 纯色底」，用户现在要的是「点进去看到我们的对局」。所以开关从 `home_disabled`（禁用，默认 `false`）改名成 `home_takeover`（**接管**，默认 **`true`**），语义从「砸成黑屏」变成「直接打开我们的 `MatchLobbyScreen`」：① `DfsStartGameMixin` 的第二处注入（`INVOKE isNoTargetClicked(IIII)Z ... shift = AFTER`）改成先 `MatchLobbyScreen.open(MatchType.RAID)` 再 `cir.setReturnValue(true)`——**顺序不能反**，`open` 内部走 `mc.execute` 排到下一 tick，吞掉点击后 DFS 的 `new HomeScreen(this)` 不执行，下一帧直接是战局大厅；② `DfsHomeMixin` 的三个注入点全改义（`dn$blankOut` 纯色底盖住 / `dn$redirectToLobby` 在 `init` RETURN 后把已打开的 `HomeScreen` 换成大厅 / `dn$skipTick` 跳过它每 40 tick 的快照请求），重定向里带 `self` 身份校验（玩家已切走就别拽回来）；③ **新增 `homeTakeoverActive()` = `homeTakeover() && raidEnabled()`**——战局总开关关着时大厅里全是灰按钮，把玩家从 DFS 界面劫持到一个什么都点不了的大厅比不接管更糟。★ **第二条踩到一个「官方入口不能用」的坑**：`DFGUI_MAIN` 留了两个 public static 入口 `openToOperator()` / `openToLogistics()`，字节码实测它们分别写 `lastSelectedTab = 2` / `5`，而 `TAB_LANG_KEYS` 的顺序是 `[0] start_game` / `[1] warehouse` / `[2] operator` / `[3] department` / `[4] exchange` / `[5] logistics` / `[6] gunsmith`——**两个都不是「开始游戏页」**。所以新建 `compat/dfs/DfsScreens` 自己来：反射写 `lastSelectedTab = 0` + `new DFGUI_MAIN()` + `Minecraft.setScreen(...)`，顺带调一次 `StartGameScreen.closeOverlayPanels()`（两个官方入口都调，说明有静态覆盖层状态要复位）。回 DFS 的动作挂在**服务端保存回执**上而不是点击那一刻：`LoadoutScreen` 点保存只记 `pendingReturnToDfs = true` + `saveRevision = ClientLoadoutState.revision()`，在 `containerTick()` 里比版本号，回执到了才 `onClose()` + 回开始页——直接关界面会让玩家先看到一帧空世界。（★ 顺带踩到：`AbstractContainerScreen.tick()` 是 `public final`，可覆写的是 `protected void containerTick()`。）验证：`FILES=527 EXIT=0` / `All 508 required tests passed :)` / jar 4,219,980 B / 1591 条目 / 语言键 1510-1510 / 注册项仍 91。
>
> **上一轮（B11-5d）**：崩服修复——用户 m13281 贴的 `crash-2026-11-20_17.05.25-client.txt`：★ 根因是 `DfsHomeMixin` 把 `m_6050_` 当成 `mouseClicked`，回调写成 `(double, double, int, CallbackInfoReturnable<Boolean>)`，而 SRG 实测 `m_6050_` 是 `mouseScrolled(DDD)Z`（`mouseClicked (DDI)Z` 才是 `m_6375_`）→ APPLY 阶段 `InvalidInjectionException: Invalid descriptor` → 客户端崩在 `SpecialOperationsBaseInputHandler.tick` 加载 `HomeScreen` 的那一刻。① **`require = 0` 只兜「注入点找不到」，不兜「描述符不对」**；② **`HomeScreen` 没有覆写 `m_6375_`**，「在它上面拦点击」的注入点根本不存在；③ 改成 `@Inject(method = "m_7856_", at = @At("RETURN"), require = 0)` 清空 `renderables` + `children()`（必须 RETURN 不能 HEAD，因为方法体第一句就是 `widgets()`）。详见 §3ze 与 `docs/DECISIONS.md` D-65。
>
> **上两轮（B11-5c）**：战备界面改造——用户 m12796「UI错位(图1)，配置头盔，护甲，背包，胸挂的地方呢（类似图2），交易行是在点击头盔，护甲，背包，胸挂检查所有符合指定类型的商品」的落地，拍板 m12835 三项：① 布局照图2 = 中间玩家模型 + 四周四个装备槽；② 头盔/护甲走原版装备槽（`EquipmentSlot.HEAD` / `CHEST`），不新开 `GearKind`；③ 交易行过滤由「点哪个装备槽」触发，不加额外按钮。★ **UI 错位有两个独立根因**：底部三按钮跑出面板是坐标系问题（`AbstractContainerScreen.render` 在 `offset 519` 才 `popPose()`，`renderLabels` 在 `offset 205` 即 translate 之内，但 `super.render` 之后自己调的 `renderBottomButtons` / `renderConfirm` 已出 translate，必须自己加 `leftPos/topPos`）；「行前战备」与「胸挂」叠字是 y 撞车（主标题基线 7、分组标题基线 9，而 `drawSectionLabel` 条带是 `y-4` 到 `y+14` 高 18）。详见 §3zd 与 `docs/DECISIONS.md` D-64。
>
> **上三轮（B11-5b）**：B11 第 5 条补丁 + 配置编辑器补全——用户 m12193 五条反馈的落地（战备闪退 `LoadoutMenu.stillValid` 恒真 / 撤离点图标换「常规撤离点」/ `extract_points[1]` 与下拉补全 / ★ 行前战备点不了的真根因 `shift = AFTER` 处 `cir.getReturnValue()` 恒 `null` / 管理员开关「禁用图一」），详见 §3zc 与 `docs/DECISIONS.md` D-63。
>
> **上四轮（B11 第 5 条）**：DFS 联动——用户 m08885 第 5 条「联动 deltafoceskills（图1 的开关替换成『搜打撤战局』默认开、背景不透明；行前战备接入图2）」的落地，拍板 m11526 三项：① 图1 = 可进入地区（`HomeScreen`）；② 开关走 DFS 官方 SPI 挂一个「三角联结」页签（不是 Mixin 改它现有开关）；③「背景不透明」先不动、等看过界面再说。接入点是 DFS 官方预留的扩展 SPI（`registerConfigurableMod` / `registerConfigProvider` + `getConfigWhitelist`），`DfsLinkBridge` 用 `Proxy.newProxyInstance` 在运行期实现 `IConfigProvider`、零编译期 import；「行前战备」按钮的 `isPreBattleRepClicked(IIII)Z` 全 jar 零外部调用者，`DfsStartGameMixin` 在 `INVOKE ... shift = AFTER` 处拦。详见 §3zb 与 `docs/DECISIONS.md` D-62。
>
> **更早（B11c）**：行前战备——用户 m08885 第 4 条「行前战备：配装备/携带物品、点装备显示交易行对应物品=快捷购买、『上次起装』、涉及购买要弹窗」的落地（拍板 m09717「新开独立全屏界面」、m09787「A 案：战备与开始/准备是两个相邻按钮」）。①「上次起装」是**尝试**不是还原（逐件去仓库找 `isSameItemSameTags`，找不到记缺失名，绝不凭空造物品）；② 快捷购买走 `TradeService.buyInternal`（服务端算钱，客户端连价格都不参与）；③ 购买必须弹窗；④ 战备界面是真的 `AbstractContainerMenu`（不能用 `OpenScreenPacket`，那个包只 `setScreen` 槽位同步不了）；⑤ `stillValid` 与 `GearMenu` 相反。详见 §3za 与 `docs/DECISIONS.md` D-61。
>
> **上两轮（B11b）**：加入逻辑改造——队长「开始」/ 队员「准备」、整队加入全成功或全回滚、队伍人数门槛、大厅 5 → 6 按钮与六列行（用户 m08885 第 3 条，详见 §3z）。——用户 m08885 第 3 条「队长按钮是「行前战备 → 开始」、队员是「行前战备 → 准备」、队内其他人没准备时无法开始」的落地，方案 `docs/PLAN-B11-234.md` §4.4/§4.5，决策 `docs/DECISIONS.md` D-60）。① **整队加入是「全成功或全回滚」**：`C2SMatchJoinPacket.joinParty` 逐成员 `join`/`midJoin`，任一失败就把已进的人逐个 `instance.leave(...)` 退回再拒绝——不允许出现「一半人在局里、一半人被拒」的中间态（这正是 `party_join_rolls_back_on_full` 那条用例守的东西）。② **队长是唯一能发起整队加入的人**：`PartyGate.check` 依次判「不是队长 / 队里有人没准备 / 队太小 / 队太大」，四条各自有独立的失败文案；队员点大厅的「加入」按钮时客户端就置灰了，服务端仍然再拦一次（客户端置灰只是提示，不是权限）。③ **`blockReason` 只放「对所有人都一样」的原因**：`MatchLobbyService.blockReason` 只填 `full` / `phase` 两种——大厅一行是广播给所有人的，而「你的队太大」「你队里有人没准备」对不同玩家答案不同，所以队伍侧的原因由客户端拿 `teamSize`/`teamMaxSize` 本地算，服务端在 `C2SMatchJoinPacket` 最终拦截。④ **★ 偏好分队必须能把人从旧队里搬出来**（本轮唯一真 bug，3 例测试抓出来的）：`join()` 在 `IDLE → QUEUED` 时会先触发一次 `assignTeams()`，那次调用发生在「整队加入」写 `preferredTeamId` **之前**，所以成员往往已经被自动段分进了各自的 `team-<n>`；早先的 `assignPreferredGroups` 只看「还没进队的人」（`fresh`），于是这些人后续全被当成「已就位」跳过，偏好永远生效不了。修法：先定目标队（组里已占用的队里 id 最小的那个，一个都没占用就新开），再把全组从所有旧队里摘出来统一塞进去；目标队里不属于本组的既有成员也计入容量，装不下就整组放弃。⑤ **大厅按钮 5 → 6**：`刷新 / 战备 / 加入（队长时文案变「开始」）/ 准备 / 离开 / 关闭`，`btnW` 65；「战备」现在只回一条「还没开放」的提示，真正的界面在 B11c。验证：`FILES=507 EXIT=0` / `All 491 required tests passed :)`（`run/logs/latest.log:203-204`，2026-11-19 12:45:37）/ jar 4,138,852 B / 1561 条目 / 语言键 1465-1465 / 注册项 86 → **87**。

>
> **更早（B11a）**：队伍系统骨架——建队 / 申请 / 审批 / 踢人 / 转让 / 解散，会话级不写盘，`match/global.json` 新增 `party` 组，大厅人数列显示每队门槛（用户 m08885 第 2 条第一批，详见 §3y）。
>
> **更早（B11 第 1+6 条 / B10g）**：B11 第 1 条出生点真随机 + 第 6 条撤离点范围渲染与标记（用户 m08885，详见 §3x）；B10g 配置编辑器「读错文件」根因修复（用户 m07844，详见 §3w）。
>
> **更早（B10g 及以前）**：B10g 配置编辑器「读错文件」根因修复——用户 m07844「你这还是有问题呀,我用网页端填才行」：① **根因不是显示、不是 schema、不是网络包，是路径少拼了一层子目录**——`CfgSchemaProvider.resolve` 把 `schema.file()` 的 `"raids/"` / `"bomb/"` 当成「这页是不是多文件」的布尔标记，拼路径时却把前缀扔了：`base.resolve(id + ".json")` 而不是 `base.resolve(file).resolve(id + ".json")`。于是 `raid` 页读写的是 `config/deltanexus/match/factory.json`，而真文件在 `config/deltanexus/match/raids/factory.json`。② **磁盘物证**：用户机器上 `match/factory.json` 只有 47 字节、内容恰好是 `{"extract_points": ["extract_1"]}` ——与截图里「只有可用撤离点 1 项、其余满屏（未设置）」逐字吻合；这份错位文件是编辑器自己写出来的，不是玩家手滑。③ **`listFileIds` 同病**——它用 `resolveDir(schema)` （`match/`）而不是 `match/raids/`，所以只列出那一个错位文件 → `needsFileChoice` 返回 false → 工具栏连「选文件」按钮都不画（截图里确实没有），B10f 的选择界面逻辑本身没错、是喂给它的目录错了。④ **修法一：`resolve` 拼上子目录**，并抽 `resolveFileDir(schema)` 让「列目录」与「拼路径」共用同一个目录。⑤ **修法二：空 fileId 语义收进一处**——新增 `public static effectiveFileId(pageId, fileId)`，`resolve` / `C2SCfgRequestPacket` / `C2SCfgEditPacket.snapshot` 三处共用（原来请求侧替换了、保存回执侧没替换，`ClientCfgState.fileId` 被写成空串，标题丢文件名、下次保存又变回「没指定」）。⑥ **修法三：`defaultFor` 补 raid / bomb 分支**——原来落 `default:`返回空对象，文件不存在时编辑器连字段骨架都没有；这两个默认 JSON （`RaidDefinition.defaultJson` / `BombDefinition.defaultJson`）一直存在、只是没人接，且 `id` 取 `effectiveFileId` 而不是写死 `example`，否则「写进 factory.json 但 id 是 example」。⑦ **留了只读探针 `CfgSchemaProvider.resolveForTest(pageId, fileId)`** ——这条链路平时只在界面里体现，看截图分不出「文件空」和「路径错」，有探针才能断言回归。类型检查 `FILES=492 EXIT=0`、**462** 全量 GameTest（+1 例 `multiFilePagesResolveIntoSubdirectory`）、jar 4,054,183 B / 1535 条目、语言键 **1413/1413**（未增删）；协议仍 `dn6`、注册项仍 **82**。决策见 `docs/DECISIONS.md` D-56）。

>
> **历史轮次（W13–W24 / B1–B10g 共 16 轮）的逐项改动、用户原话与验证数字，唯一总账在 `docs/CHANGELOG-0.6.0.md`**（按批次总表 + 按玩家可感知性分类 + 风险清单 + 用户原话）。本节只保留**最新一轮**，避免同一段历史在本文件里越滚越长。各轮「当前仍适用的工程结论」见 §3a–§3w 与 §4–§4c。

## 0. 快照

| 项 | 值 |
| --- | --- |
| 版本 | `0.6.0Beta`（未升版） |
| 分支 / 最后提交 | `main` / 最新提交（**B12-D 尚未提交**；已提交的最新是 `81939a0`「B12-C 四个高频界面按设计令牌重画」；存档序列：B12-D + B12-C + B12-B + B12-A + P 键 OP 2 + V0.6-FULL-CHANGES 文档 + B11-5d + B11-5c + B11-5b + B11 第 5 条 + B11c + B11b + B11a + B11 第 1+6 条 + B10g + B10f + B10e2 + B10e + B10d + B10c + B10b + B10 + B8 + B7 + B6 + B5 + B4 + B3 + B2 + B1 + W13–W23）；**未推送**，`origin/main` 落后 **32 个提交**（自身哈希见 `git log -1`，此处不写以免 amend 后失真） |
| 最近全量 GameTest 绿 | `run/logs/latest.log:206-207` → `All 483 required tests passed :)`（2026-12-06 21:43:56，B12-D 后；**用例数与 B12-C 相同**——本批只改绘制层与颜色常量，没碰服务端逻辑）。上一步：`All 483 required tests passed :)`（2026-12-06 17:48:13，B12-C 后）。上一步：`All 483 required tests passed :)`（2026-12-06 17:16:16，B12-B 移除 ModularUI 后；475 → 483 = `DnTokenTests` 8 例。★ 首跑 1 例红：`dntokentests.worldscrimusestokenalpha` 报 `Attempted to load class net/minecraft/client/player/LocalPlayer for invalid dist DEDICATED_SERVER`——**GameTest 里不能调用任何客户端类的方法**，只能引用它的 `static final` 编译期常量；改成断言真源 `DnTokens.scrim` 后全绿）。上一步：475（2026-12-06 16:10:56，B12-A 删子弹分级与弹甲后；510 → 475 = 减 `BulletTests` 26 例 + `BallisticTests` 9 例，**只减不增**）。上一步：510（2026-11-29 13:51，P 键 OP 2 后；508 → 510 = `TerminalAccessTests` 新增 2 例 `requiresOpTwo` / `fakePlayerDenied`）。上一步：508（2026-11-21 07:38，B11-5e 后；507 → 508 = `DfsLinkTests` 新增 1 例 `homeTakeoverGatesOnRaid`，并把 `bridgeDegradesWithoutDfs` 加了两条键名断言）。上一步：507（2026-11-20 19:14:47，B11-5d 崩服修复后；用例数不变，只改了 `DfsHomeMixin` 的注入方式）。再上一步：507（2026-11-20 12:49:06，B11-5c 战备界面改造后；506 → 507 = `LoadoutTests` 新增 1 例 `loadoutSlotEnumOrderIsStable`）。历史：506（2026-11-19 20:28:10，B11 第三条补全后）；503（2026-11-19 20:18:04，B11 第 5 条补丁后）；497（2026-11-19 14:03:19，B11c 后）；491（2026-11-19 12:45:37，B11b 后）；481（2026-11-19 09:16:12，B11a 后）；466（2026-11-17 14:23:33）；462（2026-11-16 20:42:34） |
| 最近打包 | B12-D `mc_gradle build --offline --no-daemon` → `build/libs/deltanexus-0.6.0Beta.jar`（**4,045,567 B**，2026-12-06 21:45，**1534** 条目；比 B12-C 的 4,044,947 B 只多 620 B——纯颜色常量替换 + 一个 `drawStringWithShadow` 方法体，类数与条目数都不变）。B12-C 时 **4,044,947 B / 1534 条目**（2026-12-06 17:49）。B12-B `mc_gradle build --offline --no-daemon` → `build/libs/deltanexus-0.6.0Beta.jar`（**4,044,147 B**，2026-12-06 17:16，**1534** 条目；比 B12-A 的 4,038,840 B / 1539 条目多 5,307 B、少 5 条目 = 删 11 个 modularui `.class`（`GenericConfigScreen` 5 + `LootConfigScreen` 5 + 其余 6 文件各 1）与 1 个资源、新增 11 个 `Dn*` `.class`（`DnConfigScreen` 3 + `DnLootConfigScreen` 3 + `DnWorldRuleScreen` 2 + `DnTokens` / `DnConfigChrome` / `DnDoorConfigScreen` / `DnDfsWorkbenchScreen` / `DnTokenTests` 各 1）；jar 内 `grep -c` 命中 `modularui` / `brachy` 的条目 **0 个**，`mods.toml` 已无该依赖块）。B12-A 时 4,038,840 B / 1539 条目；比 P 键 OP 2 的 4,224,131 B / 1595 少 185,291 B / 56 条目 = 删 `bullet/` + `ballistic/` + `compat/tacz/` 共 37 个类 + 两份结构模板 + 56 条语言键）。P 键 OP 2 时 4,224,131 B / 1595 条目；比 B11-5e 多 4,151 B / 4 条目 = 新增 `server/TerminalService.class` 1435 B、`network/packet/C2STerminalOpenPacket.class` 2238 B、`test/TerminalAccessTests.class` 2331 B、`data/deltanexus/structures/terminalaccesstests.empty.snbt` 3266 B）。B11-5e 时 4,219,980 B / 1591；比 B11-5d 的 4,216,521 B / 1590 多 3,459 B / 1 条目 = 新增 `compat/dfs/DfsScreens.class` 4,678 B，`DfsHomeMixin` 3433 → 3749 B，`DfsLinkConfig` 含 `$Rules` 5788 B，`LoadoutScreen` 21715 → 22446 B。B11-5d 时 4,216,521 B / 1590；B11-5c 时 4,216,515 B / 1590；B11 第三条补全时 4,203,913 B / 1584；B11 第 5 条补丁时 4,197,745 B / 1583；B11 第 5 条时 4,190,896 B / 1582；B11c 时 4,175,079 B / 1574 |
| 语言键 | zh_cn = en_us = **1457**，键集一致（B12-B **净增 2 键**：删 `msg.dn.config.modularui_missing`（ModularUI 专属，删库后零引用）、加 `gui.dn.cfg.on` = 开 / On、`gui.dn.cfg.off` = 关 / Off、`msg.dn.config.world.set` = `%s 已设为 %s` / `%s set to %s`（后两条出现在世界规则页每一行右侧的状态字上，缺了就是满屏裸键）；B12-A **净减 56 键**：`gui.dn.bullet.*` 5 条 + 单键 6 条（`gui.dn.tool.feature.ballistic` / `.bullet` / `hud.dn.element.bullet_tier` / `itemGroup.deltanexus.bullet_tiers` / `key.dn.bullet_reload` / `key.dn.cycle_bullet`）+ `msg.dn.ballistic.*` 9 条 + `msg.dn.bullet.*` 31 条 + 配置页 4 条 + `msg.dn.help.bullet` + `tooltip.dn.ballistic.ammo` / `.armor`；删前用 `build/b12a-langscan.py` 判定活跃度 **LIVE 0 / DEAD 56**，删后 `build/b12a-langdel.py` 回读校验键数）。P 键 OP 2 **净增 1 键**：`msg.dn.terminal.no_permission` = 三角联结终端需要 OP 等级 %s 才能打开 / The DeltaNexus terminal requires OP level %s；B11-5e **净减 1 键**：改名 `cfg.dfs.home_disabled` → `cfg.dfs.home_takeover`、`.hint` 同名改，删掉 `gui.dn.dfs.home_disabled.title` / `.line` 两条（接管后不再画提示文字，界面直接被换掉），新增 `gui.dn.loadout.hint.saving` = 保存中… / Saving...；B11-5c 净增 5 键：`gui.dn.loadout.equip.head` = 头盔 / Helmet、`.chest` = 护甲 / Armor、`gui.dn.loadout.filter.all` = 全部商品 / All items、`filter.only` = `只看：%s` / `Only: %s`、`gui.dn.loadout.trade.no_goods_slot` = 这个槽位没有可买的商品 / Nothing buyable fits this slot；B11 第 5 条补丁净增 7 键又删 1 死键；B11 第 5 条净增 11 键；B11c 净增 24 键；B11b 净增 15 键；B11a 净增 29 键） |
| 迭代期类型检查 | `rm -rf build/classes/java/main && python build/check-javac.py` → `FILES=493 EXIT=0`（B12-B 删 8 个 modularui 类、新增 8 个 `Dn*` 类，**与 B12-A 的 493 恰好持平**；B12-A 删 37 个类、新增 0 个；★ **必须先清陈旧 class**，否则旧 `.class` 会让被删包的引用方照样解析、`EXIT=0` 是假的）。P 键 OP 2 时 530，新增 3 个类：`server/TerminalService` / `network/packet/C2STerminalOpenPacket` / `test/TerminalAccessTests`；B11-5e 新增 1 个类：`compat/dfs/DfsScreens`；B11-5c 新增 3 个类：`menu/LoadoutSlot` / `menu/GearEquipContainer` / `menu/LoadoutEquipSlot`；B11 第三条补全新增 `config/schema/CfgSuggests`；B11 第 5 条补丁新增 `mixin/dfs/DfsHomeMixin`；B11 第 5 条新增 5 个类；B11c 新增 9 个类；B11b 新增 2 个类；B11a 新增 9 个类） |
| Web 内联脚本 | `node --check` 通过（**215,683** 字符内联脚本；B12-B 未改 Web 页——游戏内界面重构不影响 Web 编辑器；B12-A 删掉 `sec-cfgballistic` 整段后从 224,742 变小）。B6 新增门禁页后变大。**`node` 不在 bash 的 PATH 里，要用 `/c/Program Files/nodejs/node.exe`**） |

## 1. 状态图例

- ✅ 当前工作树可用（有最近一次成功记录）
- 🟡 部分可用 / 需要重跑
- ⛔ 不可用或结果已过期
- ⏸ 本轮未执行（不是失败）

## 2. 验证结果表

| 检查 | 状态 | 证据锚点（没有锚点的「已验证」等于没验） | 失效触发（命中即重跑） |
| --- | --- | --- | --- |
| 离线全量类型检查 | ✅ | `rm -rf build/classes/java/main && python build/check-javac.py` → `FILES=493 EXIT=0 ERRORS=0 WARNINGS=0`（2026-12-06 21:43，B12-D 后；**纯颜色常量替换 + 一个方法体改写，无类增删**，与 B12-C 的 493 持平）。上一步：`FILES=493 EXIT=0`（2026-12-06 17:46，B12-C 后；纯重画、无类增删）。B12-A 时 `FILES=493 EXIT=0 ERRORS=0 WARNINGS=0`（2026-12-06 16:08，B12-A 后；530 → 493 = 删 37 个类（`bullet/` 14 + `ballistic/` 6 + `compat/tacz/` 3 + `compat/TaczRuntime` + `client/bullet/` 2 + `BulletLevelHudOverlay` + `BulletLevelWheelScreen` + `BulletCommand` + 5 个子弹包 + `BulletTests` + `BallisticTests`）、新增 0 个；★ **清陈旧 class 是前提**，见 §3zh）。P 键 OP 2 时 530；527 → 530 = 新增 `server/TerminalService` / `network/packet/C2STerminalOpenPacket` / `test/TerminalAccessTests`；B11-5c 时 526；523 → 526 = 新增 `menu/LoadoutSlot` / `menu/GearEquipContainer` / `menu/LoadoutEquipSlot`；B11 第三条补全时 522 → 523 = 新增 `config/schema/CfgSuggests`；521 → 522 = 新增 `mixin/dfs/DfsHomeMixin`；516 → 521 = 新增 `compat/dfs/DfsLinkConfig` / `DfsLinkBridge`（含 `$Handler`）/ `DfsLinkCommand` / `mixin/dfs/DfsStartGameMixin` / `test/DfsLinkTests`；B11c 时 507 → 516 = 新增 `menu/LoadoutMenu` / `server/LoadoutService` / `client/gui/LoadoutScreen` / `client/loadout/ClientLoadoutState` / 4 个战备包 / `test/LoadoutTests`；既有 5 条 deprecation 告警不变：`KeyPackScreen.java:48` / `ClientUiConfig.java:84` / `ItemValueLoreTests.java:129,147` + `Side.CLIENT`） | 任意 `.java` 改动 / 增删第三方编译期 jar（须同步 `check-javac.py` 的 extra 列表） |
| 语言键一致 + 占位符审计 | ✅ | `python build/lang-check.py` → `zh_cn.json keys = 1455` / `en_us.json keys = 1455` / `LANG CHECK: PASS (key sets identical)`（2026-12-06 16:08，B12-A 后；1511 → 1455 = **−56 键**，全部是子弹分级与弹甲的专属文案，删前逐个确认零引用）。上一步：2026-11-29 13:49，P 键 OP 2 后共 1511 键（1510 → 1511 = +1 键 `msg.dn.terminal.no_permission`）；上一步：2026-11-20 12:47，B11-5c 后共 1511 键（1506 → 1511 = +5 键，全是装备区标签与筛选行）；上一步：2026-11-19 20:29，B11 第三条补全后复跑；1500 → 1507 → 1506 = +7 键 −1 死键 `gui.dn.dfs.home_disabled.off`）；上一步 1500 = +11 键（`mod.deltanexus` 页签名 + 3 条 DFS 条目语言键 + 2 条 `cfg.dfs.*` + 5 条 `msg.dn.dfs.link.*`）；B11c 时 1465 → 1489 = −1 死键 + 25 行前战备键；唯一空值仍是既有的 `item.deltanexus.blocked_slot`） | 任意 `zh_cn.json` / `en_us.json` 改动 |
| 全量 GameTest（483 用例） | ✅ | `run/logs/latest.log:206-207` → `All 483 required tests passed :)`（2026-12-06 21:43:56，B12-D 后；**用例数与 B12-C 相同**——本批只改颜色常量与一个绘制方法，没碰服务端逻辑）。★ 复跑前先 `taskkill` 掉两个残留 `java.exe`（PID 62108 / 61524 占着 `run/` 的 `DirectoryLock`，导致首次 `runGameTestServer` 挂到 600s 超时且日志停在上一轮的 17:48），再 `rm -f run/logs/latest.log` 清旧日志。上一步：`All 483 required tests passed :)`（2026-12-06 17:48:13，B12-C 后；用例数与 B12-B 相同）。上一步：`All 483 required tests passed :)`（2026-12-06 17:16:16，B12-B 后；475 → 483 = `DnTokenTests` 8 例）（2026-12-06 16:10:56，B12-A 后；510 → 475 = **只减不增**，减 `BulletTests` 26 例 + `BallisticTests` 9 例；首跑红 1 例 `b7configschematests.everypagehasschema`——「B7 应有 18 个配置页，实际 16」，改断言后复跑全绿）。上一步：510（2026-11-29 13:51，P 键 OP 2 后；508 → 510 = `TerminalAccessTests` 新增 2 例 `requiresOpTwo` / `fakePlayerDenied`）；上一步：`All 507 required tests passed :)`（2026-11-20 12:49:06，B11-5c 后；506 → 507 = `LoadoutTests` 新增 1 例 `loadoutSlotEnumOrderIsStable`——四个装备槽的枚举顺序钉死（菜单下标 0..3 与 `LoadoutSlot.ordinal()` 对映）+ 每槽必须且只能有一个归属（原版装备位 或 `GearKind`）+ 空栈永远收不进任何槽；同批把 `loadoutBuyPacketClampsQty` 的槽位数组与 `loadoutSlotSentinelsDoNotCollide` 的哨兵表从三个扩到五个）。上一步：506（2026-11-19 20:28:10，B11 第三条补全后；503 → 506 = `B7ConfigSchemaTests` 新增 3 例：`suggestSurvivesJsonRoundTrip` / `rebaseKeepsSuggest` / `suggestsDoNotMutateStaticSchema`）。再上一步：503（2026-11-19 20:18:04，B11 第 5 条补丁后；502 + `DfsLinkTests.switchesAreIndependent`——两个开关各自独立，改一个不能把另一个重置回默认）。历史：502 = `DfsLinkTests` 5 例：开关默认开 / 内存读写与归一 / JSON 往返 / 坏 JSON 容忍 / 缺 DFS 降级）。上两步：497 = `LoadoutTests` 6 例：快照存档往返 / 空快照不落盘且读写为副本 / 战备状态包往返与缺失清单截断 / 快捷购买包数量夹取与三个槽位哨兵过网 / `Result` 三种结局语义 / 槽位哨兵互不冲突）。上一步：491 = `PartyTests` 新增 10 例：队伍门槛 vs `team.min_size`/`max_size` / 队长资格与准备门槛 / 整队装得下 / 9 个原因键双向映射 / 偏好同队 / 组超限回落并清偏好 / 无偏好走原自动分配 / 重复 `assignTeams` 不改已分配的队 / 大厅 14 字段协议往返）；**`runGameTestServer` 不能只加 `--offline`**——`minecraftCopy` 配置要 `net.minecraftforge:srgutils:0.4.11`，没缓存时报 `No cached version available for offline mode`，要联网跑；完整批次演进见 `docs/CHANGELOG-0.6.0.md` 与 `AGENTS.md` 基线历史链 | 任意测试改动 |
| 打包 jar | ✅ | `mc_gradle build --offline --no-daemon` → `build/libs/deltanexus-0.6.0Beta.jar` **4,045,567 B / 1534 条目**（2026-12-06 21:45，B12-D 后；比 B12-C 只多 620 B，类数与条目数都不变；jar 已 `cp` 到测试客户端）。上一步：**4,044,947 B / 1534 条目**（2026-12-06 17:49，B12-C 后；比 B12-B 的 4,044,147 B 只多 800 B——纯重画，类数不变、条目数不变，多出来的是 `DnConfigChrome` 新增四个方法 + 四个界面改写的字节码）。B12-B 时 **4,044,147 B / 1534 条目**（2026-12-06 17:16，jar 内 `modularui` / `brachy` 条目 **0 个**）。B12-A 时 **4,038,840 B**（2026-12-06 16:11，jar 共 **1539** 条目；`BUILD SUCCESSFUL in 23s`；B12-A 后；`unzip -l | grep -ci "bullet\|ballistic"` → **0**；jar 已 `cp` 到测试客户端）。P 键 OP 2 时 4,224,131 B / 1595 条目；新增 `server/TerminalService.class` 1435 B、`network/packet/C2STerminalOpenPacket.class` 2238 B、`test/TerminalAccessTests.class` 2331 B、`data/deltanexus/structures/terminalaccesstests.empty.snbt` 3266 B；B11-5c 时 4,216,515 B / 1590 条目；jar 内 `menu/LoadoutSlot.class` 3144 B、`menu/GearEquipContainer.class` 3225 B、`menu/LoadoutEquipSlot.class` 5323 B、`menu/LoadoutMenu.class` 11823 B、`client/gui/LoadoutScreen.class` 21715 B、`server/LoadoutService.class` 15178 B；B11 第三条补全时 4,203,913 B / 1584；B11 第 5 条补丁时 4,197,745 B / 1583；B11c 时 4,175,079 B / 1574；jar 内 `config/schema/CfgSuggests.class` 7375 B、`mixin/dfs/DfsHomeMixin.class` 3795 B、`assets/deltanexus/textures/gui/extract_marker.png` 3873 B（新的绿色奔跑小人）；jar 内 lang zh=1489 en=1489 键集一致；`data/deltanexus/structures/loadouttests.empty.snbt` 3266 B 已进包） | 任意资源 / 代码改动 |
| 网络包注册项 | ✅ | **87 个**（`grep -c '::encode'` 计数；B12-A 减 5 = `C2SBulletReloadRequestPacket` / `C2SLoadBulletPacket` / `C2SSelectBulletLevelPacket` / `S2CBulletLevelsPacket` / `S2CBulletReloadProgressPacket`；P 键 OP 2 时 92，+1 = `C2STerminalOpenPacket`）；**B11 第 5 条补丁与第三条补全都没有新增网络包**——补全复用现有三个 Cfg 包（`C2SCfgRequestPacket` / `C2SCfgEditPacket` / `C2SCfgArrayPacket`），候选值搭 schema 的顺风车下发；行前战备按钮复用 B11c 的 `C2SLoadoutOpenPacket`；`PROTOCOL` 仍 `"dn6"`（2026-11-19 B11c 实测；B11c 新增 `C2SLoadoutSavePacket` / `C2SLoadoutApplyPacket` / `C2SLoadoutBuyPacket` / `S2CLoadoutStatePacket` 4 个，87 → 91；B11b 新增 `C2SLoadoutOpenPacket` 1 个，86 → 87；B11a 新增 4 个队伍包，82 → 86） | 增删任何 `C2S*` / `S2C*` 包 |
| ~~ModularUI 分层完整性~~ | ❌ 已失效 | **B12-B 整块删除了 ModularUI**，`ModularUIRuntime` / `ModularUIBridge` 不再存在；替代检查是 `grep -rn "client.modularui\|brachy\." --include=*.java src/main/java/` → **零命中**（2026-12-06 实测） | 有人把 ModularUI 引回来（须先在 `docs/DECISIONS.md` 推翻 D-69） |
| UI 令牌守卫（颜色字面量） | ✅ | `python build/check-ui-tokens.py` → `ui-token check: 扫描 45 个界面文件（1 个豁免），颜色字面量 0 处` / **`UI TOKEN CHECK: PASS（所有颜色都来自 DnTokens）`**（2026-12-06 21:44，B12-D 后）。**判据已从「基线 83、只减不增」收紧成「零容忍」**：① 扫 `client/gui/` 全部 45 个文件，只豁免 `DnTokens.java`；② 三条正则任一命中即 FAIL——8 位 ARGB `0x[0-9A-Fa-f]{8}`、**6 位 RGB `0x[0-9A-Fa-f]{6}`**（B12-D 新增）、`fill`/`fillGradient`/`renderOutline`/`drawString`/`drawCenteredString` 参数里的大负数色值；③ 先剥 `//` 与 `/* */` 注释再判（注释里提旧色值不算违规）。**为什么新增 6 位那条**：B12-C 建脚本时只拦 8 位 ARGB，结果 `0xFFAA00`（没写 alpha 的橙）一路漏过去——`WarehouseScreen` / `WorkbenchScreen` / `ManufactureScreen` 里那些「橙标题」「蓝信息」全是 6 位形式，**没写 alpha 不等于不是颜色**。**为什么需要这个守卫**：tacz_armory 报告 §6 第 1 条——它的 7 套主题类里 14 个色值跨类重复、金色在 6 处各写一遍、338 个硬编码 ARGB 散落 1,967 处；只靠「大家记得用 token」守不住。**B12-C 首跑它抓到三处真违规**（`DnUiTheme.drawPanel` 的 `0x18FFFFFF` / `-15263459` / `-12631220`、`DnLootConfigScreen` 弹窗压暗 `0xB0060910`）；**B12-D 全树扫描的收尾状态**：`src/main/java` 递归只剩 6 个文件共 64 处——`DnTokens` 37 / `test/DnTokenTests` 16 / `network/packet/PointMarkersTypes` 6 / `grid/GridClassConfig` 3 / `test/DnRegressionTests` 1 / `mixin/dfs/DfsHomeMixin` 1，全部是合理保留 | 任意 `client/gui/*.java` 改动 |
| 指令/管理端烟测（裸 JVM 可执行断言） | ✅ | `python build/w14-smoke/run-smoke.py` → `SMOKE pass=169 fail=0`（2026-11-05 21:56 验收复跑，W22 的 `/dn class search` 子树合入后计数仍 169） | `/dn` 指令树或 help/reload 改动后 |
| Web 静态检查 | ✅ | `node --check` 通过（**215,683** 字符内联脚本；B12-A 删掉 `sec-cfgballistic` 页签 + 面板 + 整段 JS 后从 224,742 变小：5 段按行号从后往前删、10 处字符串替换、再手工清一行残留注释）。B6 新增「门禁」页：nav / section / `DN_TIPS` / `DN_HELP` / `TABS` / `CFG_META` / `cfgOnTab` / `cfgReopen` / `cfgRefresh` / `cfgSchemaFor` 十处 + `doorDefaultDoc` / `cfgSchemaDoor` / `doorLoad` / `doorWithDefaults`） | `web/index.html` 或 `WebEditorServer.java` 改动后 |
| Web 人工浏览器回归 | ⏸ | 未执行（无头环境）；建议装新 jar 后人工点一次全部页面 | 交付验收时 |
| 服务端/客户端 UI 手测（HUD 三面板/大厅/撤离点） | ⏸ | 未执行；HUD 面板由客户端代码控制，无 GameTest 覆盖 | 交付验收时 |
| 游戏内配置页（`/dn config world` / `/dn config loot` / `/dn config door` / `/dn config dfs` + **B7 通用页 `/dn config edit <页> [文件]`（16 页）**，**B12-B 起全部自绘、无前置库**） | ⏸ | 未做目视手测。**B7 通用页**：schema 驱动，GameTest 覆盖「16 页都有 schema / 覆盖率 ≥95% / schema JSON 往返 / diff 只挑真改动 / CfgJsonPath 基本操作 / worldRules 全部功能位（B12-A 后 15 位）齐全」，但**渲染、控件映射（开关/输入框/枚举循环/折叠组/列表增删）、多文件切页、保存后的界面刷新均无自动覆盖**，必须装 jar 人工点一次。**DFS 页（2026-11-09）新增**：总开关 + 三个数值框 + 保存/恢复原版，无自动覆盖；GameTest 只覆盖纯算术与 JSON 往返。**门禁页（B2，用户 m08439）新增**：三页签/两个页（门列表 + 卡列表）、一次性开关、发卡、卡草稿表单，全部无自动覆盖。GameTest 覆盖「未装库降级」「改开关包往返」「表级字段写回/拒绝/拉清单」「条目树整棵写回/拒绝」，但**界面渲染、三组新主题（button/textField/closeButton）、双页签、条目树缩进列表、二级编辑 Dialog 均无自动覆盖**，必须装 jar 人工点一次 | 交付验收时 |
| 移动端布局（C 批） | ⏸ | 未做（用户明确本轮不做 C） | 后续轮次 |

## 3. 测试注册与基线（483）

- 注册入口：`DeltaNexus` 构造器测试注册块（`XxxTests.register()`）。
- 新增测试类必须**两处**放结构模板：`src/main/resources/data/deltanexus/structures/<类名小写>.empty.snbt` 与 `run/gameteststructures/<类名小写>.empty.snbt`（`run/` 被 gitignore，换机/清档后需重建，否则 `runGameTestServer` 启动即崩）。
- **B1 新增测试类**：`LootBindingCapabilityTests`（现 **16 例**）——B1 5 例（`binding_survives_block_entity_nbt_roundtrip`、`binding_disappears_with_block`、`only_block_entities_are_bindable`、`open_mode_defaults_and_roundtrips`、`facade_signatures_still_work`）+ 修复轮 2 例（`revealed_items_are_remembered_and_replayed` → **W21 改名为 `begin_loot_fills_placeholder_then_reveals_into_slots` 并改语义**、`loot_command_arguments_have_table_id_suggestions`）+ W19 8 例（`table_level_fields_roundtrip`、`container_title_uses_display_name`、`exhausted_container_enters_cooldown`、`no_reset_seconds_means_no_cooldown`、`loot_command_exposes_openmode_and_reset`、`loot_config_screen_updates_table_fields`、`loot_config_screen_rejects_bad_input`、`loot_config_request_lists_tables` + 补丁 1 例 `loot_command_sets_table_fields`），已在 `DeltaNexus` 构造器 `:112` 后注册；结构模板 `lootbindingcapabilitytests.empty.snbt` 两处已放。**B1 删除 1 例**：`LootTests.loot_linkdata_roundtrip`（`LootLinkData` 类已删）；**W19 删除 2 例**：`LootServiceTests.loot_legacy_entrypoints_noop`、`LootTests.loot_migrate_v2_and_v1`（旧触发与 v1/v2 迁移已彻底删除）。
- W16 新增：`WorldRuleTests.worldrule_set_packet_roundtrip`（`C2SSetWorldRulePacket` 编解码往返）、`WorldRuleTests.worldrule_config_ui_degrades_without_modularui`（未装 ModularUI 时探测/入口不抛、返回 false）、`I18nTests.i18n_w16_config_ui_keys_present`（`msg.dn.config.*` 配置页文案键齐备）。全部加在既有已注册类里，未新建测试类、无需新结构模板。
- W15 新增：`RaidMatchTests.raid_definition_team_extract_points`、`ExtractServiceTests.extract_team_allowed_points`、`MatchRegistryTests.w15LobbyValueRangeFromDefinition`（未新建测试类，无需新结构模板）。
- 历史转发注册：`RaidMatchTests.register()` 内转发 `RaidSpawnerTests`（18 例）；`InfiniverseCompatTests`（6 例）已显式注册；W13 起显式注册 `ToolSelectTests`/`ToolStickTests`/`PointMarkerTests`/`ItemValueLoreTests`。

> 排序说明：§4 / §4a / §4b（W15–W17）是最早三批，§3a–§3w（B1–B10g）按批次时间顺序；两组编号形式不同是历史归档遗留，内容同样有效，不重新编号以免打断全仓交叉引用；§4c 参考库文档清单在末附。

## 4. W16 关键结论（**历史：ModularUI 部分已被 B12-B 推翻，仅作沿革参考**）

> ⚠️ **B12-B（2026-12-06）起本节的 ModularUI 相关内容全部失效**：库已整块移除，`ModularUIRuntime` / `ModularUIBridge` / `DnModularTheme` 不再存在，`mods.toml` 也没有该依赖块。当前实现在 §3zi。本节保留是因为「为什么当初选它、后来又为什么删」对后来人有用——不要照着它写新代码。

- ~~**ModularUI 3.3.1 是必需前置**~~ **B12-B 已删除**：`mods.toml` 的 `mandatory=true` / `side="CLIENT"` / `[3.3,)` 依赖块、`ModularUIRuntime` / `ModularUIBridge` / `DnModularTheme` 全部移除，现在本模组**零界面前置库**（详见 §3zi）。当年「客户端缺库直接启动失败」是刻意的：宁可启动失败也不要静默降级成「配置页打不开但没人知道为什么」。
- **编译必须用 `-dev.jar`**（`libs/modularui-mc1.20.1-3.3.1-dev.jar`，official 映射）；`build/check-javac.py` 的 extra 列表已含它。
- **`/dn config world`** 打开世界规则 16 开关页（按通用/搜打撤/爆破三段分组，组内顺序 = 位图位序）；改动经 C2S `C2SSetWorldRulePacket` 回写，服务端四步 `setDimension → save() → invalidate() → sendToAll()`。
- **协议为 `dn6`**（69 个注册项 = C2S 40 + S2C 29）；旧客户端会被 Version test 拒绝，属预期。B1 未加新包，协议不变。
- 语言键 883/883；GameTest 390（B1 时点）。协议 `dn6` 注册项 B1 时 69 个；W19 UI 重做后为 76 个 = C2S 44 + S2C 32；**W21 删除 4 个搜索包后为 72 个 = C2S 42 + S2C 30**，协议字符串仍 `dn6`。

## 4a. W17 关键结论（**历史：ModularUI 主题系统已被 B12-B 删除**）

> ⚠️ **B12-B 起本节的 `DnModularTheme` / `IThemeApi` 内容全部失效**（库已删）。**但其中两条结论仍然成立并已迁移**：① 「开关填充 ≠ 边框」（W18 事故）现在是 `DnTokens.TOGGLE_ON_BG != TOGGLE_ON_EDGE`，由 `DnTokenTests.toggleFillDiffersFromEdge` 守着；② 「每个 widget 的常态与悬停要成对给」现在是 `DnConfigChrome.button` / `.toggle` 内部一条分支，不再需要逐 widget 写主题。

- ~~**配色统一到仓库色系**：`client/modularui/DnModularTheme` 以 Java 侧注册 `dn` 主题~~ **B12-B 已删除**；配色现在是 `DnTokens` 单一真源，`DnUiTheme` / `DnPanelTheme` 都只是它的别名（`DnTokenTests.themeAliasesMatchTokens` 守着）。当年那条「颜色全部引用 `DnUiTheme` 常量，不另抄色号」的纪律**保留且升级**：现在连 `DnUiTheme` 自己都不抄色号了。
- **登记必须在 `FMLCommonSetupEvent`**（`ClientSetup.java:39-42`）：放 `FMLClientSetupEvent` 会与 `ThemeManager#apply` 在第一次资源重载里并发，晚一步主题就丢一次。
- **两个坑**：①每个 widget 主题必须成对写 `:hover`（否则悬停背景被标成 `"none"`、回退到常规态背景，悬停毫无视觉反馈）；②开关外观必须界面显式传 `background(...)`（state 背景优先于主题背景，主题里的 `toggleButton` 不会被画）。
- ~~**分层未破**：`ModularUIRuntime` 内 `grep -c "brachy\."` = 0~~ **B12-B 已无此分层**（库删除）；替代判据是 `grep -rn "client.modularui\|brachy\." --include=*.java src/main/java/` 零命中。

## 4b. W15 关键结论（历史，仍可用）

- HUD 三面板独立：`DnHudOverlay`（右上战局信息）、`ExtractHudOverlay`（右侧撤离点纯文字）、`BulletLevelHudOverlay`（左侧子弹等级数字）。
- `M` 只开搜打撤大厅；`key.dn.open_bomb_lobby`（默认未绑定）只开爆破大厅；`MatchLobbyScreen` 无页签。
- 大厅价值区间取战局定义 `access_value`（不再恒为 0）。
- `team_extract_points` 队伍专属撤离点：tick/statesFor/interact/拉杆 4 处统一 `allowedExtractPoints(teamId)`。
- Web 战局/爆破独立页；战利品页条目摘要 + 高级字段收起；`access_value.max` 64 位按十进制字符串读写。

## 3a. B1 关键结论（当前可用）

- **战利品绑定改为方块实体 capability**：`api/ILootBinding`（`extends ICapabilitySerializable<CompoundTag>`）+ `loot/LootBindingCapability`（`AttachCapabilitiesEvent<BlockEntity>` 挂 `ID = deltanexus:loot_binding`，内部 `Impl implements ILootBinding, ICapabilityProvider`）。数据随 `BlockEntity.saveAdditional` 写进 `ForgeCaps`，**克隆方块 / 搬世界 / 结构方块复制粘贴自动生效**。
- **旧 `LootLinkData`（SavedData，`deltanexus_loot_links.dat`）已整体删除**：不读不写，旧存档绑定失效，需管理员用 `/dn loot bind` 重绑（用户 m00441 前一轮拍板「直接废弃」）。
- **只支持带方块实体的方块**：`LootBinding.isBindableState(state)` = `state.hasBlockEntity()`；石头/泥土/玻璃不再可绑（`LootBinderItem.isBindable` 与 `LootContainerEvents.isServableBlock` 均已收紧）。
- **`LootBinding.links(ServerLevel)` / `linkCount(ServerLevel)` 已删除**：`ChunkMap.getChunks()` 是 protected，无法枚举全维度已加载方块实体，全维度扫描无法实现。需要诊断请用 `/dn loot info <pos>`。
- **`open_mode` 三档**：`LootOpenMode.DIRECT`（右键直开）/ `LOCK`（保险箱密码盘）/ `DECRYPT`（电脑解密盘），存进同一个 capability（NBT 键 `table` / `open_mode` / `generated`）。`/dn loot openmode <direct|lock|decrypt>` 可改。
- **解谜复用既有链路**：`LootContainerEvents.openBoundContainer` 按 open_mode 分流 → LOCK 走 `PuzzleSessionService.openForLoot(..., PuzzleKind.SAFE_LOCK, ...)`、DECRYPT 走 `COMPUTER_DECRYPT`；客户端 `ClientPuzzleScreens` 零改动。**关键**：解对后必须调 `openLootMenu`（直接开容器），**不能**调 `openBoundContainer`（会按 open_mode 再发挑战 → 死循环）。
- **验收修复轮（m00976）三项**：①**绑定器右键**——原版 `ServerPlayerGameMode#useItemOn` 顺序是 `RightClickBlock(41)` → `onItemUseFirst(128)` → `BlockState#use(259，箱子在此 openMenu)` → `useOn(349)`，绑定原本在第 4 步必然开箱子；已提到 `RightClickBlock` 事件（`LootContainerEvents.onRightClickBlock` → `LootBinderItem.useOnBlock`），成功才 `setCanceled`。②**揭示后不显示物品**——`DnContainerScreen.drawSearchOverlay` 原先对已揭示格 `continue` 什么都不画，现改为 `drawRevealedSlot`（画物品 + 数量角标）；服务端新增 `LootSearchService.REVEALED_ITEMS` 快照 + `replayReveals`，`openLootMenu` 打开时补发已揭示格（解决重开容器又全空）。**⚠ W21 起这套「快照 + 补发」已被 D-36 整体替换：物品真实留在容器 `SimpleContainer` 里，`REVEALED_ITEMS` / `replayReveals` / `drawRevealedSlot` 均已删除**（原则「物品必须由服务端持有」仍成立）。③**指令补全**——`LootCommand.TABLE_ID_SUGGESTIONS` 挂到 `loot bind` / `loot binder` / `loot table info` 三处 id 参数。
- **`PacketHandler.sendToPlayer` 加空连接判断**：GameTest mock 玩家无 `connection`，发包会 NPE；现在无连接静默跳过。
- 语言键 883/883；GameTest 390（B1 时点）。

## 3b. W19 关键结论（当前可用，2026-11-02）

- **Web 编辑器永不自动启动**：`WebConfig` 的 `enabled` 字段**整体删除**（配置里若残留 `enabled:` 会打一条废弃提示后忽略）；`DeltaNexus` 构造期只打一行「需 `/dn web on` 手动开启，重启后失效」；`/dn web on|off` 只管本次进程，不写盘。`WebEditorServer` 的 `web_enabled` 改读 `isRunning()`。
- **W1–W18 遗留六项已彻底删除**（0.6.0 未发布，大胆切割）：`LootTrigger` 枚举与 Web `by_trigger` 校验；`LootService` 四个 `@Deprecated` 空壳（`onContainerOpen` / `onBlockBreak` / `onEntityKill` / `onMatchExtract`）与全部调用点；`BallisticConfig.cleanupLegacyFilesOnce`（不再删 `ammo_tiers.json` / `armor_tiers.json` / `rules.json`）；`PuzzleContainerBlockEntity` + `PuzzleContainerMenu` + `PuzzleContainerScreen` + `PUZZLE_CONTAINER_MENU` 别名；v1/v2/v3 战利品结构迁移（只认 `loot_list`，`version != 4` 直接按 v4 重写）；Web「高级 · 条件与旧版字段」折叠区与全部旧字段展示。
- **战利品表三个表级字段**（`LootTable` record 扩到 `(id, lootList, displayName, resetSeconds, global)`）：`display_name` = 容器标题字面量（留空回落 `container.deltanexus.loot`，**绝不显示裸 id**）；`reset_seconds` = 搜空后冷却秒数（0 = 不冷却，上限 `MAX_RESET_SECONDS = 86_400`）；`global` = 冷却与已搜格是否全服共享。`toJson()` **只写非默认值**，三个字段都不写时文件与 v4 旧文件字节等价。
- **搜空冷却链路**（`LootSearchService`）：`reveal` 里 `session.exhausted()` → 表有 `reset_seconds` 就 `startCooldown` + `announceCooldown`（`msg.dn.loot.search.cooling`，剩余时间走 `durationComponent` 拼「X 小时 Y 分 Z 秒」，不硬编码中文）；`startSlot` 与 `LootContainerEvents.openBoundContainer` 两处拦截，冷却中右键直接提示、不建会话。`/dn loot reset` 清某方块的全部进度与冷却。**⚠ W21 起 `reveal` / `startSlot` 已删除，入口改为 `beginLoot`，冷却由 `finish`（全部揭开后）触发，`beginLoot` 与 `openBoundContainer` 两处拦截**。
- **openmode 补齐**（命令本体 B1 就在，缺的是可发现性）：`msg.dn.help.loot` 加 `openmode` 与 `reset` 两行；`/dn loot info` 追加 `cooldown` / `reset_seconds` / `global` / `display_name` 四行；Tab 补全 `mode` 有 `direct|lock|decrypt`、`id` 有 `LootConfig.tableIds()`。
- **游戏内配置页第二页 `/dn config loot`**（ModularUI）：表 id 下拉 + 容器标题文本框 + 冷却秒数字框 + 全服共享开关 + 保存/刷新按钮。**数据流是「先请求后开界面」**——`C2SLootConfigRequestPacket` → `S2CLootTablesPacket` → `ClientLootConfigState` → `ClientConfigCommand.tick()` 在 2 秒内等包到达再 `ModularUIRuntime.openLootConfig()`（因为 `CustomModularScreen.buildUI` 只在构造器里跑一次，拿不到数据只能建空壳）。写回走 `C2SSetLootTableFieldsPacket` → `LootConfig.updateTableFields`（OP2 校验、越界拒绝、写盘失败回滚内存）。**游戏内页不能新建表**，新建仍走 Web。
- **分层铁律仍成立**：`ModularUIRuntime` 内 `grep -c "brachy\."` = **0**（W19 新增 `openLootConfig` 时把两处 javadoc 里的 `brachy.*` 字样改成「ModularUI 的类」）；`ModularUIBridge` = 3（唯一库类型引用点）。

## 3c. W19 UI 重做关键结论（当前可用，2026-11-03）

- **主题补三组**（`client/modularui/DnModularTheme`）：`button`(+`:hover`)、`closeButton`(+`:hover`)、`textField`(+`:hover`，另写 `MARKED_COLOR` / `HINT_COLOR`）。原因：库默认 `BUTTON` = `GuiTextures.MC_BUTTON` 原版灰贴图（用户截图里「保存/刷新」是灰方块），默认 `TEXT_FIELD` 纯黑无边框 + hint 色 `0xFF5F5F5F` 几乎不可见。新增色常量 `BUTTON_BG=0xFF262E34` / `BUTTON_EDGE=0xFF4F5D61` / `BUTTON_HOVER_BG=0xFF33404A` / `TEXT_FIELD_BG=0xFF0E1216`；新增公开 drawable `headerFill()` / `rowHover()`。**成对写 `:hover` 仍是硬要求**（否则悬停背景被标 `"none"`）。
- **界面重画**（`client/modularui/LootConfigScreen`，348 → 1047 行）：面板 400×248 `padding(8)`；所有 `Flow.row()` 统一 `crossAxisAlignment(Alignment.CrossAxis.START)` 修「标签与控件错位」；下拉/输入框显式 `width(FIELD_WIDTH=170)`；勾选框 12 → 14px；关闭按钮改 `ButtonWidget.panelCloseButton()` 绝对定位；状态行 `maxWidth(PANEL_WIDTH-24)`。
- **双页签**：`PagedWidget` + `PageButton`（「表级字段」/「掉落条目」）。**页签文字必须用 `Text.lang(key)` 而非 `Text.str(key)`** —— 后者是字面量，会把裸键显示在界面上。
- **条目树编辑链路**：按表懒加载（`C2SLootTableDetailRequestPacket` → `S2CLootTableDetailPacket` 传 `loot_list` JSON 字符串 → `ClientLootConfigState.setDetail`）→ 界面用 `LootTreeEdit`（`flatten`/`replace`/`remove`/`addChild`/`parse`/`toJson`，路径是 `List<Integer>` 下标序列）→ 整棵写回 `C2SSetLootTableLootListPacket` → `LootConfig.updateTableLootList`（照 `updateTableFields` 骨架：`synchronized(LOCK)` + 逐层 `LootCollection.parseChild` + 写盘失败回滚内存）。
- **`buildUI` 只跑一次**：条目树落地必须放 `LootConfigScreen.onUpdate()`（每 tick 判 `detailLoadedFor != selectedTable && hasDetail(...)` 再解析），不能在 `buildUI` 里同步等回包。
- **二级编辑面板**：`IPanelHandler.simple(panel, provider, true)` + `Dialog`。**provider 懒建且只建一次**，换节点必须先 `deleteCachedPanel()`，否则永远编辑第一个点开的节点。面板内不得有 synced 值（否则抛 `IllegalArgumentException`）。
- **`LootTreeEdit` 无效路径必须返回同一引用**：`replace`/`remove`/`addChild` 在「没改成任何东西」时直接 `return roots`（撞非集合 `return roots`；递归结果 `if (children == collection.lootList()) return roots;`），否则会凭空复制父集合，被测试 `loot_tree_edit_rebuilds_nested_paths` 钉住。
- **`BoolValue.Dynamic` 第二参是 `BooleanConsumer`**：传 `Consumer<Boolean>` 会编译报「不兼容的类型」，用方法引用 `setter::accept`。
- **条目编辑保留未暴露字段**：`applyDraft` 重建 `LootEntry` 时沿用原 `nbt` / `name` / `lore` / `tiered` / `autoEnchant` / `generateName`，避免「面板没显示 = 被清空」。
- **游戏内页仍不能新建表**：`updateTableFields` / `updateTableLootList` 对不存在的表 id 直接返回 false，新建仍走 Web。
- **遗留**：`msg.dn.config.loot.edit_selected` 键已定义但未接进界面（可删或后续接成「编辑选中」按钮）。

## 3d. W20 战利品容器三问修复关键结论（当前可用，2026-11-03）

- **「打开容器没有东西」的根因是覆盖层门控，不是数据**：`client/gui/DnContainerScreen.render` 原先 `if (!containerMode() || !ClientLootSearchState.hasAny()) return;` —— 新开容器时服务端只 `replayReveals` 补发**已揭示**格，无历史即 0 包 → `hasAny()` 恒 false → 整块搜索覆盖层不画，玩家只看到 54 个空槽位、没有任何「可以搜」的提示。**修法：去掉 `hasAny()` 门，只判 `containerMode()`**；`drawSearchOverlay` 本身已能表达「一格未揭示」的全空态（暗底 + 描边 + 进度条 0 + `gui.dn.loot.hint`）。~~战利品容器槽位本来就是 `SimpleContainer(54)` 空占位，物品只在搜出时直接进玩家背包 —— 槽位空是设计，不是 bug。~~ **⚠ W21 起已被推翻**：容器现在真实持有内容（占位物 → 真物品），见 §3e。
- **`POSITION_IDS` 键必须带维度**：原为 `Map<BlockPos, UUID>`，跨维度同坐标会共用同一 UUID，导致在一个维度 reset 会清掉另一个维度的记录。改为 `Map<PositionKey, UUID>`，`PositionKey` = `record(ResourceLocation dimension, BlockPos pos)`，维度取 `level.dimension().location()`（`level == null` 兜底 `minecraft:overworld`）。
- **`/dn loot reset` 现为四种形态**：`reset`（视线所指）/ `reset <pos> [world]` / `reset <pos> <pos2> [world]`（双角盒，角点顺序任意）/ `reset <world>`（整维度）。`resetAt` 现在真正使用 `level` 参数（旧实现收了但完全没用，导致 `world` 参数对清空范围毫无影响）。
- **`BlockPos` 在 1.20.1 没有 `min`/`max`**（javap 核实：只有 `betweenClosed` / `betweenClosedStream` / `randomBetweenClosed`）→ 盒归一必须手写 `Math.min` / `Math.max` 逐轴算 `minX/minY/minZ/maxX/maxY/maxZ`。
- **`ResetReport(int containers, int removed)`** 承载批量结果：`isEmpty()` = 两者皆 0；盒/维度形态按 `containers` 计数返回，单点形态仍返回被清的记录条数。
- **`cooldownRemainingAt` / `resetContainerAt` 签名已改为收 `Level`**（原来是 `BlockPos` 单参，无法区分维度）；`infoAt` 与 `resetAt` 两处调用点已同步。
- **新 lang 键 4 个**：`msg.dn.loot.admin.reset.ok.box` / `reset.none.box` / `reset.ok.dimension` / `reset.none.dimension`；`msg.dn.help.loot` 的 reset 说明由 1 行拆成 3 行（单点 / 双角盒 / 整维度）。
- **测试 `LootServiceTests.loot_reset_single_box_and_dimension`**（新增 1 例）：单点只清自己、盒只清盒内、整维度清全部、空盒不清任何东西、不同坐标容器 UUID 不撞。**注意 `cooldownRemainingAt` 只在表 `resets()`（`reset_seconds > 0`）时才有冷却可查**，用例必须装带 `reset_seconds` 的配置（`RESET_CONFIG_JSON`），否则断言恒 0 而假绿。
- **`containerIdOf(player, pos)` 以 `player.containerMenu` 为键**：同一玩家在同一菜单下对两个坐标调用会复用同一 UUID（真实游戏里每次开界面都是新菜单，不会撞）；测试里造两个坐标要用两个玩家。

## 3e. W21 搜刮重做关键结论（当前可用，2026-11-04）

- **搜刮流程整体换成 PhatLoots 式**：`LootSearchService.beginLoot` 开箱即整表掷一次并铺占位物 → `tick` 按 `LootSearchSession.nextDueSlot` 到点换真物品 → 真物品留在容器 `SimpleContainer` 里。**没有长按、没有进度条、客户端不发搜刮包。**
- **服务端改容器内容无需手动广播**：javap 核实 `ServerPlayer.tick` offset 41-45 处就 `invokevirtual AbstractContainerMenu.broadcastChanges`，每 tick 自动同步。**不要额外调 `broadcastChanges()` 造成重复发包。**
- **未揭开的格拿不走**：`LootContainerMenu.LootSlot` 覆盖 `mayPickup` / `allowModification` 对占位物返回 false；`quickMoveStack` 对占位格直接返回 `EMPTY`。javap 核实 `AbstractContainerMenu` 字节码里 `Slot.mayPickup` 出现在 **5 处** `doClick` 分支 —— 覆盖它就够，不用改 `doClick`。
- **单格时长放在 `GridClassConfig` 的独立键 `search_seconds`**：`grid_classes.json` = `{"classes":{...},"items":{...},"search_seconds":{"common":0.4,...}}`。**不要塞进 `classes` 的值**（那是 `int[]` 颜色数组，会破坏 `parseColor`）。`toJsonString` 只在非空时写，老文件字节等价。默认 0.5 秒，夹 `[0.05, 30]`。
- **`LootSearchSession` 是绝对时间轴**：`contents`（槽位 → 物品）+ `slotSeconds[]` + `revealAtMs[]` + `BitSet revealed`；`scheduleFrom` **只排有内容且未揭开的格**（空格不占时间），`resume(now)` 重新排轴实现「关界面暂停、重开续上」。
- **`removed(Player)` 是 `pause` 不是 `cancel`**：会话进 `PAUSED`（键 `containerId|playerId`），重开 `beginLoot` 时 `PAUSED.remove` 命中就 `resume`。`SEARCHED` 仍然保留（防重开刷取）。
- **`LootItems.register(IEventBus)` 不许漏**：W21 重写 `LootItems` 时曾整段漏掉，`DeltaNexus.java:61` 报「找不到符号: 方法 register(IEventBus)」。新增物品时务必保留该方法。
- **测试改造三个用例**：`LootBindingCapabilityTests` 例 6 改名为 `begin_loot_fills_placeholder_then_reveals_into_slots`（断言占位物 → `mayPickup` 为 false → `tick` 后变真物品且 `mayPickup` 为 true、**背包为空**）、例 10/11 改 `beginLoot` + `tick` 语义、`LootServiceTests` 例 9 改名 `loot_container_menu_removed_pauses_session`（断言 `pausedCount() >= 1`）。**测试里必须 `player.containerMenu = menu;`**（`beginLoot` 以 `containerMenu` 为键，`Player.containerMenu` 是 public 字段，javap 核实）。
- **`build --offline` 用 `--no-daemon`**：本轮前两次（600s / 900s）分别报 `Gradle build daemon disappeared unexpectedly` 与无输出超时，第三次加 `--no-daemon` 2m37s 成功。

## 3f. W22 搜刮细节关键结论（当前可用，2026-11-05）

- **随机铺格用 Fisher-Yates，不用「先顺序铺再打乱内容」**：`LootService.prepare` 先洗出 `int[] order = shuffledSlots(slots, player.getRandom())`，再 `contents.set(order[i], stacks.get(i))`。这样「第 i 堆落在哪一格」与「格子里有没有东西」两件事解耦，空格自然分散。**测试不能假定内容在第 0 格**（W22 已把 `LootBindingCapabilityTests` 例 6 的硬断言改成扫格找占位格）。
- **搜过的容器要能打开，靠 `LEFTOVERS` 快照而不是重掷**：`beginLoot` 在 `SEARCHED.get(key)` 非空时走 `restoreLeftovers(menu, leftovers)`。快照由 `snapshotOf(container, size)` 生成，**跳过 `LootContainerMenu.LootSlot.isPlaceholder` 的占位物**（占位物不是真物品，不能进快照）。`pause`（关箱）与 `finish`（揭完）都会刷新快照；**`pause` 在没有活跃会话但 `SEARCHED` 非空时也要刷新**，否则玩家拿走的东西下次会凭空长回来。
- **「打开立刻关闭再打开不能跳过」是时间轴语义的自然结果**：`pause(nowMs)` 只置 `paused`，`resume(nowMs)` 调 `scheduleFrom(nowMs)` 从头累加剩余格时长。所以反复开关箱子时「已经走了多久」不会被保存成进度——这是**故意的**（用户 m06308 点名原插件有这个 bug）。
- **每人独立进度本来就成立，只要三张表的键都带 `playerId`**：`searchKey(containerId, playerId)` = `containerId + "|" + playerId`。`cancel` / `expireCooldown` / `clearContainerRecords` 清 `LEFTOVERS` 时用 `endsWith('|' + playerId)` / `startsWith(containerId + '|')` 做后缀/前缀匹配，改键格式时必须同步这三处。
- **`GridClassConfig` 的优先级是「开关 + 兜底」两件套**：`searchClassSecondsEnabled=false` → 全部走 `searchDefaultSeconds()`；`true` → 先查物品所属类的 `SEARCH_SECONDS`，**类没配时长也回落兜底**（`searchSecondsOf` 里 `seconds == null ? searchDefaultSeconds() : clampSeconds(seconds)`）。用户 m06309 原话「类时长可以不配置，不能因为没有配置就秒搜」就落在这条兜底上。
- **两个新键只在偏离默认时写盘**：`toJsonString` 里 `search_enabled` 只在 `false` 时写、`search_default_seconds` 只在偏离 `DEFAULT_SEARCH_SECONDS` 时写 —— 保持老配置文件字节等价。
- **冷却只拦「再搜」，不拦「取货」（用户 m07096）**：`beginLoot` 与 `openBoundContainer` 的冷却门控都改成 `cooling > 0L && !hasLeftovers(containerId, playerId)`。`hasLeftovers` 查 `LEFTOVERS` 快照，只要还有一格非空就放行。**判据必须是「容器里还有东西」而不是「玩家搜过」**：搜完但没拿走的箱子如果也被锁住，玩家就会永久失去那些战利品。
- **`containerIdOf(player, pos)` 必须坐标优先（W22b 修 m07096 的串号）**：原实现 `MENU_IDS.computeIfAbsent(player.containerMenu, menu -> POSITION_IDS.computeIfAbsent(key, ...))` 有致命缺陷——右键那一瞬间 `player.containerMenu` 还是玩家背包菜单（`InventoryMenu`），这个 `computeIfAbsent` 把**背包菜单永久绑定到第一个容器的 UUID**；之后打开任何容器，只要菜单实例还是那个背包菜单，就都拿到同一个 UUID → **A 容器搜空进冷却，B 容器也跟着打不开**。现在改成 `POSITION_IDS.computeIfAbsent(key, ...)` 为唯一事实源，`MENU_IDS.put(player.containerMenu, id)` 每次用当前坐标覆盖。
- **`GridClassConfig` 没有 `clearForTests()`**：GameTest 里调 `setSearchSeconds` / `setSearchDefaultSeconds` / `setSearchClassSecondsEnabled` 会**写真实 `run/config/deltanexus/grid/grid_classes.json`**。所以 W22 的类时长用例只做只读断言（`class_search_seconds_fall_back_to_default`），不调 setter。

## 3g. W24 冷却期开箱关键结论（当前可用，2026-11-07）

- **冷却不再决定「能不能打开界面」，只决定「里面有没有东西」**（用户 m07644「搜空了也要可以打开」）：`LootContainerEvents.openBoundContainer` 里整段冷却门控已删（W19 是「冷却直接拦人」→ W22/m07096 是「有剩货才放行」→ 现在是「一律放行」）。菜单照常打开，玩家看到的是空箱子。
- **`beginLoot` 冷却中无剩货 → `return false` 但界面已开**：`return false` 的语义是「没开始搜」（不掷表、不铺占位物），不是「不能开」。提示由 `beginLoot` 里的 `announceCooldown` 发，`openBoundContainer` 不再重复提示。
- **空容器里绝不能出现占位物**：例 10 `exhausted_container_enters_cooldown` 新增扫格断言——冷却且已拿空时任何一格都不能是 `LootSlot.isPlaceholder`。占位物意味着「这里还在搜」，往空容器里铺会让玩家白等一格时间轴。
- **判据仍是「容器里还有东西」而不是「玩家搜过」**（D-37 决策 9 的延续）：`hasLeftovers(containerId, playerId)` 查 `LEFTOVERS` 快照，任一格非空即继续搜。

## 3h. B2 门禁子系统关键结论（当前可用，2026-11-08）

- **门状态只在内存里、按战局 id 分组**：`DoorStateService.OPENED` 是 `Map<String, Set<String>>`（战局 id → 门键集合），`markOpened` / `isOpened` / `clearForRaid` 三个入口。**只存「已开的门」，不存「关着的门」**——原版方块状态才是开关的事实源，重启/崩服时门自然是关的，不需要额外复位逻辑（`REF-KEYACCESS.md` 那套「启动强制关一遍」在这里是多余的）。战局结束在 `MatchEvents` 的 raid ENDED 分支调 `clearForRaid(raid.id())`，紧挨 `ExtractService.clearLeversForRaid`。
- **门开关一律走 `DoorBlock.setOpen`**：javap 核实 `setOpen(Entity, Level, BlockState, BlockPos, boolean)` 内部自带「已等于目标值就直接 return」的幂等判断 + `playSound` + `gameEvent`。自己写 `setBlock` 会漏音效、也会让「开着的门再开一次」产生多余的方块更新。`DoorStateService.setDoorOpen` 只是加了一层 `lowerHalf` 归一 + 返回值语义（true = 状态真的变了）。
- **坐标一律存下半块**：`DoorBlock.HALF` 是 `DoubleBlockHalf`，右键点上半块时 `lowerHalf` 归一到 `pos.below()`；`DoorEntry.key()` = `维度|x,y,z`，同一扇门从上半还是下半点都命中同一条记录。**不受管的门（`store.doorAt` 返回 null）必须直接 return，不能 cancel 事件**，否则会把原版所有门都吃掉。
- **6 级卡来源查找是「三层类型 × 两个位置」的双层循环**：`DoorKeyPackService.consumeCardFor` 外层 `PERMANENT → ONCE → DURABLE`、内层 `钥匙包 → 背包`，正好是 §5 第 8 条的 ①..⑥ 顺序。`door.onceOnly` 的门跳过非 `ONCE` 卡（一次性门只认一次性卡）。
- **钥匙包里的卡改完必须写回 NBT**：`KeyPackItem` 用 `deltanexus.keypack.items` 存 `ListTag`，读出来是 `ItemStack` 副本——直接改副本不会落盘。`DoorKeyPackService` 用 `CardRef` 记住 `pack` + `index`，`consume` 后 `writeBack()`：`index >= 0` 时 `list.set(index, card.save(...))`（`card.isEmpty()` 则 `remove(index)`）再 `KeyPackItem.setList`；背包里的卡 `index = -1`，改引用即可。
- **钥匙包战局内只读受第 9 个权限位 `key_pack_edit` 约束**：`PermissionManager.TYPE_KEY_PACK_EDIT = 8`、`TYPE_COUNT = 9`、`TYPE_KEYS` 追加 `"key_pack_edit"`、`FACTORY_DEFAULTS[TYPE_KEY_PACK_EDIT] = false`（**默认关**，管理员要单独放开某人救场）。`DoorKeyPackService.editable` 的判断顺序是「客户端 → true（按可编辑渲染）/ 不在战局 → true / 在战局 → 看权限位」。
- **`KeyPackMenu` 不新增同步包**：客户端构造器直接读玩家手上那一个物品堆的 NBT（`player.getItemInHand(hand)`），因为钥匙包 `stacksTo(1)`、客户端与服务端持有的是同一份数据。`removed` 里只在 `editable` 时 `saveToNbt()`，只读时丢弃改动。
- **`doors.json` 存 `saves/<世界>/deltanexus/doors.json`**，形状 `{"doors":{"<维度>|x,y,z":{...}},"cards":{id:{display_name,kind,uses,item}}}`；`DoorWorldStore.writeDefaultIfMissing()` 会写三种示例卡（`red_key` 永久/铁锭、`blue_key` 一次性/纸、`yellow_key` 耐久 5/金锭）。**卡是普通物品 + NBT（`deltanexus.keycard.id` / `.uses`），不注册独立物品**——加新卡不必重启、不必动注册表。
- **红石信号会覆盖门禁开的门**：`DoorBlock.neighborChanged` 里 `powered != state.OPEN` 就改 `OPEN`。当前不拦（§7 非目标不含红石防护），**受管门不要接红石**。
- **本轮未做**：Web 门禁页（§5 第 26 条）留到 B6 配置 GUI 批次；门禁卡 tooltip 尚未接 `ItemTooltipEvent`（卡目前只显示外壳物品名）；`/dn door` 未做 Tab 补全卡 id。
- **游戏内配置页（用户 m08439 追问后补齐）**：`/dn config door` → `C2SDoorConfigRequestPacket`（拉快照）→ `S2CDoorConfigPacket`（回门列表 + 卡列表）→ `ClientDoorConfigState` → `DoorConfigScreen`。**所有写操作合成一个 `C2SDoorEditPacket`（action 区分 ADD_LOOKED / REMOVE / SET_ONCE / GIVE_CARD / SET_CARD / REMOVE_CARD）**，服务端 `apply` 无论成败都回一份新快照——失败时界面自动回到真实状态。
- **客户端「收到快照」必须用显式布尔标志，不能用 `!doors.isEmpty()`**：刚建好的世界没有任何受管门，用非空判会让界面永远停在「加载中」。`ClientDoorConfigState.received()` + `version()` 计数配合 `DoorConfigScreen.onUpdate()`（`buildUI` 只跑一次）把编辑后的新快照落到列表上。
- **加门按钮不在客户端传坐标**：服务端自己 `player.pick(6.0D, 0.0F, false)` 取准星方块，避免客户端伪造坐标批量登记受管门。
- **`DropdownWidget` 内部类必须把两个类型参数钉成具体类型**（`KindDropdown extends DropdownWidget<String, KindDropdown>` + `super("dn_door_kind_menu", String.class)`），否则 `options(...)` / `value(...)` 返回通配符无法链式调用。
- **lang 脚本不能用 `json.dumps(..., sort_keys=True)`**：原文件不是字典序，排序会重排整个文件制造巨大 diff 噪声。保持插入序、新键追加末尾。

## 3i. DFS 改枪台兑换规则关键结论（当前可用，2026-11-09）

- **注入点是 DFS 的三个硬编码方法，不是它的配置**：`WorkbenchData.balance(int[])`（兑换比，原版 `value<0 ? -2L*value : -value`）、`WorkbenchStat.sacrificeLimit(double)`（最多降低 75%，原式 `relative ? .75 : baseline*.75`）、`WorkbenchStat.improvementLimit(double)`（各属性专用公式 + 1024 兜底）。**上游 `workbench/` 包里 `heat|过热` 零命中**，所以「热属性」= 这三个兑换规则，不是 TACZ 的枪管过热。
- **`@Pseudo` + `@Mixin(targets = "...")` 字符串形式 + `require = 0`** 是软依赖 Mixin 的唯一可行写法：DFS 未装时目标类不存在，`@Pseudo` 让 Mixin 静默跳过（只打一条 `Error loading class: ... ClassNotFoundException` 的 WARN），`require = 0` 让注入点缺失也不炸。**不能用 `@Mixin(SomeClass.class)` 类字面量形式**——那会在类加载期就 `NoClassDefFoundError`。
- **Mixin 用字符串 `targets` 时无法 `@Shadow` 字段**，`relative` / `inverse` / `step` 三个枚举字段只能反射读：`DfsWorkbenchCompat.resolve()` 里 `Class.forName(CLASS_WORKBENCH_STAT, false, ...)` → `getField` → `setAccessible`，失败只 `LOGGER.debug` 且不再重试。
- **五个物理硬上限不受配置影响**：`PIERCING`（`127-baseline`）、`MULTISHOT`（16）、`KNOCKBACK`（`(1-baseline)/step`）、`GUN_ARMOR`（`(1/baseline-1)/step`）、`GUN_RPM`（`(6000/baseline-1)/step` 夹 1024）在 `improvementLimit` 里**先无条件算**，配置只影响其后的通用分支。理由：这五个是「会破坏玩法」的硬约束（穿透目标数、多重射击实体数量、击退抗性上限），放开等于让改枪台变成作弊器。
- **`-1` = 不限制、`-2` = 沿用原版公式**：`UNLIMITED = -1.0D` 走 `STEP_HARD_CAP = 1024`，`IMPROVE_VANILLA = -2.0D` 走原版分支；`MIN_PERCENT = -2.0D` / `MAX_PERCENT = 1000.0D` 是构造器夹取区间，`Rules` 紧凑构造器统一夹，`NaN` 回落默认值。
- **`balance()` 必须看 `enabled`**：`disabledFallsBackToVanilla` 用例第一次跑就红——原实现只取 `exchangeGain` 不看开关，总开关关掉后兑换比仍是自定义值。现为 `safe.enabled() ? round(exchangeGain) : round(DEFAULT_EXCHANGE_GAIN)`。**另外两个方法本来就有 `if (!safe.enabled()) return vanillaXxx(...)`，只有 `balance` 漏了。**
- **三个网络包的分工**：`C2SDfsWorkbenchConfigRequestPacket`（无字段，拉快照）/ `S2CDfsWorkbenchConfigPacket`（6 个标量：`enabled` / `exchangeGain` / `sacrificePercent` / `improvePercent` / `editable` / `dfsLoaded`）/ `C2SSetDfsWorkbenchConfigPacket`（**全量覆盖**四项，避免四条独立请求出现半新半旧）。**写操作无论成败都回一份新快照**，失败时界面自动回到真实状态。**无权限也回包**（`editable=false`），否则界面永远打不开。
- **`ClientDfsWorkbenchState.received()` 用显式布尔**，不用「值偏离默认」——全默认值时后者看起来像没收到。`version()` 每次 `set` / `clear` 自增，`DfsWorkbenchConfigScreen.onUpdate()` 比对 `renderedVersion` 决定是否刷新三个草稿（`buildUI` 只跑一次）。
- **总开关改动立即提交，不做草稿**；三个数值框走草稿 + 「保存」按钮，另有「恢复原版」一键填 `2 / 75 / -2`。
- **Web 页四处后端分支 + 八处前端**：后端 `configModuleDir` / `configModuleLabel` / `configEnsureModule` / `configValidateJson`（+ `configValidateDfsWorkbench` 校验区间）；前端 nav 项 / section / `DN_TIPS` / `DN_HELP` / `TABS` / `CFG_META` / `cfgOnTab` 映射 / `cfgRefresh` 分派 + `cfgSchemaDfsWorkbench` / `dfsDefaultDoc` / `dfsLoad` / `dfsWithDefaults`。
- **`ConfigPaths.Module` 加 `DFS("dfs")` 必须同步 `ConfigPathTests` 的硬断言**（13 → 14），否则 `configpathtests.moduledirectorymapping` 直接红。
- **新加测试类后先单独跑一次 `compileJava` 预热再跑 GameTest**：第一次直接跑 `runGameTestServer` 会因冷启动编译没完成而超时，`run/logs/latest.log` 还停在上一轮的旧文件，白等 25 分钟。

## 3j. B3 战局内禁用权限九类关键结论（当前可用，2026-11-10）

- **三层「与」关系**：`PermissionManager`（这个人能不能用仓库）× `WorldRuleService`（这个维度开不开这个功能）× `MatchPermissions`（**进了战局之后**还能不能用）。三层是「与」，战局规则只能收紧、不能放宽。
- **九类与出厂默认**（`MatchPermissions.KEYS` / `FACTORY_ALLOWED`，与 `PermissionManager.TYPE_KEYS` 同序同键）：`warehouse` / `workbench` / `special` / `safe_box` / `trade` / `gear` / `match_play` / `match_admin` / `key_pack_edit`；出厂 = `{false,false,true,true,false,true,true,true,false}`（**默认禁仓库 / 工作台 / 交易行 / 卡包编辑**，与 §5 决策 6 一致）。
- **三态覆盖**：`Global`（九位全量，缺键逐位回落出厂）+ `Override`（`Boolean[]`，`null` = 跟随全局）。`MatchPermissions.allows(global, override, index)` 优先级 = 战局覆盖 → 全局 → 出厂。**`overrideToJson` 只写已覆盖的键**，`RaidDefinition.toJson()` 在覆盖为空时**完全不写 `match_permissions`** —— 写空对象会把战局钉死在当前全局值，以后全局改动传不下去。
- **`DnGate` 加第三层**：`Feature` 每项带 `matchIndex()`；`check(...)` 在「功能总开关」与「玩家权限」之后追加 `inMatchAllowed(...)`，失败固定发 `msg.dn.perm.match_denied`（独立语义，不与「权限不足」混用——玩家看到「权限不足」会去找管理员要权限，而实际是战局规则禁止）。**`allowsSilent` 故意不加战局层**（它被 `ManufacturingService` 的静默路径用，加了会顺手改掉制造流程行为）。
- **`inMatchAllowed` 每次现查不缓存**：§5 决策 7 要求「管理员中途改动立即生效」；`MatchGlobalConfig.get()` 是不可变快照、`raid()` 也是不可变对象，一次查表就是几次字段读取。
- **钥匙包救场口**：`DoorKeyPackService.editable` 先查 `PermissionManager.getOverride(name, TYPE_KEY_PACK_EDIT)`，非 null 直接按它走（管理员在 `permissions.json` 单人放开即可救场），null 才落到 `DnGate.inMatchAllowed(KEY_PACK_EDIT)`。
- **两条指令树**：`/dn perm match list|set <type> <allow|deny>|reset`（全局默认）与 `/dn raid perm <id> list|set <type> <allow|deny|inherit>|reset`（战局覆盖，`inherit` = 删这一位）。写盘走 `JsonConfigWriter.writeJsonNow` + `MatchGlobalConfig.reload()` / `MatchRegistry.reload()`，写完即时生效。
- **修掉 B2 遗留真 bug**：`CommandDN.PERM_LABELS` 只有 8 项，而 `permPairLine` / `permDefaultLine` 按 `PermissionManager.TYPE_COUNT`（=9）循环 → 第 9 位直接 `ArrayIndexOutOfBoundsException`。现补「卡包编辑」；`MatchPermissionCommand` 干脆不再维护本地数组，改 `Component.translatable("msg.dn.permission.type." + key)`（lang 缺键时原样显示键名，一眼可见）。
- **Web「战局·全局」页**：后端 `match_global` 四处分支（`configModuleDir` / `configModuleLabel` / `configEnsureModule` / `configReloadModule`）+ `configValidateMatchGlobal`；前端 nav / section / `DN_TIPS` / `DN_HELP` / `TABS` / `CFG_META` / `cfgOnTab` / `cfgRefresh` / `cfgReopen` / `cfgSchemaFor` 十处 + `MATCH_PERM_TYPES` / `MATCH_PERM_FACTORY` / `matchGlobalDefaultDoc` / `cfgSchemaMatchGlobal` / `matchGlobalLoad` / `matchGlobalWithDefaults`。**`CFG_META` 的 `prefix` 必须是 `MatchGlobal`**，`cfgEl` 靠它拼 `cfgMatchGlobalForm` / `cfgMatchGlobalMsg`。
- **`msg.dn.help.perm` 的「共 8 类」已改「共 9 类」**（B2 加了第 9 位但 help 没跟上）。
- **B3 没有游戏内配置页**（按 §8 计划只需 JSON + 指令 + Web）；要加得照「先请求后开界面」模式新建一对网络包 + 一个 `CustomModularScreen`。

## 3k. B4 出生点三策略关键结论（当前可用，2026-11-10）

- **三条策略**（`match/raid/SpawnStrategy`，零 Minecraft 依赖）：`sequential` = 按 `spawns` 列表顺序，第 n 个进局的玩家拿第 `n % size` 个点（`Math.floorMod`，负数也回绕）；`random` = 旧的加权随机（**缺省值**，老配置没有 `spawn_strategy` 键时语义与升级前完全一致）；`team` = 同队共用一处，整队从同一个点出。
- **旧三参签名必须保留**：`SpawnAllocator.pick(spawns, playerIndex, seed)` 委托给五参重载的 `(..., SpawnStrategy.RANDOM, null)`。`RaidMatchTests` 有 4 处按三参调用，任何语义变化都会红。
- **队伍 id 到出生点下标**：`team-<n>` 形态取 `floorMod(n - 1, size)`（一队一处、多队错开）；非该形态（自定义队名）用 `floorMod(hashCode, size)`，**队伍存在但不含序号时不退化随机** —— 退化成随机会让同队成员分散，违背「整队从一处出」，宁可撞点。
- **`spawnFor` 每次现查 `teamIdOf(player)`**：`assignTeams()` 与 `spawnFor()` 谁先谁后不确定，所以不能缓存队伍 id；还没分到队时退化为随机，**绝不能返回 null**（`MatchEvents.teleportToSpawn` 见 null 就 warn 并让玩家留在原地）。
- **`spawn_strategy` 恒写盘**：`toJson()` 每次都写，管理员打开 `raids/<id>.json` 就能看见当前策略；`defaultJson()` 写 `random`。
- **Web 校验器必须拦非法值**：`WebEditorServer.configValidateJson` 的 `match_raids` 分支在 `SpawnStrategy.byId(raw) == null` 时报错。服务端解析会静默回落 `random`，不拦的话管理员会以为配置生效了。
- **`MatchCommand.edit` 只接受规范 id**：`applyEdit` 用 `SpawnStrategy.byId(value)` 解析后写回 `strategy.id()`，配置文件里不会留 `ORDER` 这种能读但难认的写法。
- **GameTest 收尾铁律**：每个 `@GameTest` 方法跑完必须调 `helper.succeed()`。只 `check(...)` / `helper.fail(...)` 而正常返回时框架不会上报，用例会一直挂到 `timeoutTicks`（B4 首跑 4 例全报 `Didn't succeed or fail within 1200 ticks`，根因就是漏了这一句）。

## 3l. B5 撤离点激活组自带坐标 + 刷兵独立入口关键结论（当前可用，2026-11-13）

- **自带坐标 = `requirement.levers.points`**（`ExtractRequirement.LeverPoint`：name / x / y / z / radius / enabled）：`Levers` 扩成四参（旧三参 + `List<LeverPoint>`），`hasOwnPoints()` / `enabledPointCount()`；紧凑构造器丢 null / 空名项并 `List.copyOf`（永不 null）。`LeverPoint.fromJson` 空名返回 null，`radius` 负数夹 0。
- **优先顺序**：`ExtractLeverService.handle` 先看 `levers.hasOwnPoints()`，有则 `ownTargets`（跳过停用/空名），没有才 `groupTargets(level, point_group)`（刷兵点位组，老配置兼容）。**删掉了「`pointGroup().isBlank()` 早退」**——否则自带坐标配好也会被跳过。
- **匹配语义**：`matchTarget` 水平平方距 ≤ `max(MATCH_RADIUS=1.5D, target.radius())` + 垂直差 ≤ `MATCH_Y=3.0D` 双判，取最近；空表 / null 坐标返回 null。统一走 `LeverTarget` record（key/x/y/z/radius），不再依赖 `ServerLevel`。
- **`/dn raid extract lever <id>` 子树**（OP4）：`list` / `add <name> [x y z]`（不传坐标取 6 格视线；同名覆盖并沿用旧 radius/enabled）/ `remove <name>` / `radius <name> <半径>` / `enable|disable <name>` / `clear`。Tab 补全：`id` 用 `EXTRACT_IDS`、`name` 用 `LEVER_NAMES`。
- **`/dn spawner` 只恢复运行入口**（决策 m10826）：`help` / `list [pattern]` / `info <name>` / `run <name>` / `dry-run <name>` / `log [level]`（OP2）；配置编辑仍走 Web + 标记棒。挂载在 `/dn dfs` 之后，`helpModule` 补 `case "spawner"`。
- **需求摘要**：自带坐标时用新键 `msg.dn.extract.need.levers.points`（参数：enabledPointCount / needAll / needCount），老 `msg.dn.extract.need.levers` 路径保留——客户端只透传字符串，无 `split("|")` 消费者，加键安全。
- **验证**：`FILES=471 EXIT=0`；全量 GameTest **432 全绿**（`run/logs/latest.log:218`，2026-11-13 15:51:17，428 → 432 = `ExtractLeverTests` 4 例，结构模板 `extractlevertests.empty.snbt` 两处已放）；lang **1088/1088** PASS；jar **3,892,365 B / 1499 条目**。版本号仍 `0.6.0Beta`，协议仍 `dn6`，注册项仍 80（B5 未新增网络包）。

## 3m. B6 世界规则第 17 位 + 十一处接线 + 工具棒分组 + Web 门禁页关键结论（当前可用，2026-11-16）

- **第 17 位 = `MANUFACTURE`**（`match/worldrule/WorldFeature.java` 末尾，`ordinal() == 16`，`1L << 16 == 65536`）：**必须加在 `CONTAINER` 之后**，前 16 位序号是网络位图契约（`S2CWorldRulesPacket` 用 `1L << ordinal()` 拼 `long`）。`toJson` 自动写 17 项 `default.<id>`，老 `world_rules.json` 缺该键时 `defaultOf` 回落 `true`（**无需迁移**）。
- **`DnGate` 变四层判定**：`check(...)` 顺序 = `canUseFeatures`（`msg.dn.feature.disabled`）→ **`worldAllows`（`msg.dn.world.feature.disabled`）** → `canOpen`（`denyKey`）→ `inMatchAllowed`（`msg.dn.perm.match_denied`）。`Feature` 每项双参 `(matchIndex, worldFeature)`，7 项含 `MANUFACTURE`；**`MANUFACTURE.matchIndex()` 借 `WORKBENCH`**（底层同一界面），但 `worldFeature()` 独立——这正是 B6 的核心诉求「关工作台不再连累制造，想单独关制造也关得掉」。
- **`allowsSilent` 也加了世界规则层**（`canUseFeatures && worldAllows && canOpen`），但**仍故意不含 `inMatchAllowed`**（`ManufacturingService` 静默路径复用，战局内禁用要单独提示）。
- **五个从未接线的位落地**（决策 21 折中方案：位序不动，各加一处判定）：`LORE` → `LoreRuleService.buildFor(player, priceEnabled)` 按玩家所在维度下发「价格开关 false + 空规则表」（`sendToAll` 改逐玩家构建，不再共用一份快照）；`GRID` → `GridRegistry.isGridContainer` 开头维度级早退（**背包也一起回原版**——「这个维度不要格子格式」是维度级决定）；`RAID` → `C2SMatchJoinPacket` 在权限之后插世界规则判定，新增 `S2CMatchJoinResultPacket.REASON_WORLD = "msg.dn.match.fail.world"`；`BOMB` → 三个 C2S 包（plant / defuse / buy）在 `canUseFeatures` 之后静默返回；`EXTRACT` → `ExtractService.interact` 与 `ExtractLeverService.handle` 各早退（**拉闸也要拦**，否则「撤离被关」还能靠拉闸推进需求，等于半个后门）。
- **工具棒按场景分四组**（决策 6-6）：新建 `tool/ToolGroup`（`raid` / `loot` / `bomb` / `world`，`langKey()` = `gui.dn.tool.group.<id>`）；`ToolStickItem.Mode` 九项改双参 `(id, group)`，**枚举顺序与 item id 一个没动**（旧存档里的棒不能失效）；`appendHoverText` 第一行加分组行（`DARK_AQUA`）；`ModCreativeTabs` 创造页按组排序（搜打撤 3 → 战利品 2 → 爆破 2 → 世界 2）。
- **Web「门禁」页**（决策 26）：`doors.json` 存在 `saves/<世界>/deltanexus/` 而**不在 `config/deltanexus/`**，所以后端加了 `worldDoorDir()` 特殊分支（`currentServer.getWorldPath(LevelResource.ROOT).resolve("deltanexus")`）+ `isKnownConfigModule` 区分「未知模块」与「服务器未运行」两种错误文案。前端 nav 插在「战局·全局」与「撤离点」之间，`CFG_META` 的 `prefix` 必须是 `Door`（`cfgEl` 靠它拼 `cfgDoorForm` / `cfgDoorMsg`）。
- **顺带做的三件 UI 事**（用户 m11649）：① 删掉容器界面底部「正在搜刮：被压暗的格子会自动揭开」提示行与 lang 键 `gui.dn.loot.hint`；② **页签配色反转**——库 `PageButton.java:35-38` 把「当前页」映射到常规态、非当前页映射到 `SELECTED_BACKGROUND`，而 `toggleButton` 主题常规态是深灰、selected 才是暗金，画出来正好相反；修法是 `DnModularTheme.tabBackground(boolean active)` + 两处 `tabRow` 显式 `PageButton.background(active, ...)`，**不动主题**（`ToggleButton` 语义是回归断言点）；③ `/dn config` 补 `msg.dn.config.hint`（四入口都能改同一份配置）。
- **验证**：`FILES=473 EXIT=0`；全量 GameTest **439 全绿**（`run/logs/latest.log:198`，2026-11-16 10:46:55，438 → 439）；lang **1095/1095** PASS；jar **3,907,058 B / 1502 条目**。版本号仍 `0.6.0Beta`，协议仍 `dn6`，注册项仍 80（B6 未新增网络包）。
- **补漏（2026-11-16 11:01）**：写验收指南核对指令路径时发现第 17 位此前**并未真正生效**——`/dn open manufacture` 实际调 `openWorkbenchOverview`（判 `WORKBENCH`），带 `MANUFACTURE` 判定的 `ManufacturingService#openManufacture` 全仓**没有调用者**，真实入口 `startTask` 只判 `PermissionManager.canUseFeatures`。已在 `startTask` 改判 `DnGate.check(player, DnGate.Feature.MANUFACTURE, "msg.dn.perm.denied.workbench")`：关 `manufacture` 时工作台界面仍可浏览、点「开始制造」被拒（语义 = 不许生产，不是不许看）。改后 `FILES=473 EXIT=0`、**439 全绿**（`run/logs/latest.log:198`，2026-11-16 11:00:53）。

## 3n. B7 游戏内通用配置编辑器关键结论（当前可用，2026-11-16）

- **为什么走 schema 驱动而不是手写 18 个界面**：Web 端已有 19 个配置页、游戏内只有 4 个（世界规则 / 战利品 / 门禁 / DFS）。手写剩下 15 个界面意味着「每加一个配置字段要改两处界面」，维护成本随字段数线性上涨。改成「服务端下发 schema + 客户端通用渲染」之后，**新增配置项永远不用再写界面**，覆盖率天然接近 100%（用户 m02161 的硬指标是 95%）。
- **数据流**：`C2SCfgRequestPacket(pageId, fileId)` → 服务端 `CfgSchemaProvider.snapshot` 读文件（不存在时回落各模块的 `defaultJson()`，**不偷偷写盘**）→ `S2CCfgSchemaPacket(schema, values, fileIds, errors)` → `ClientCfgState` → `GenericConfigScreen` 渲染。保存发 `C2SCfgEditPacket(pageId, fileId, List<Edit>)`，**只发与 baseline 不同的字段**（`CfgSchemaDiff.diff` 按 schema 遍历，天然满足服务端白名单）。
- **校验不在 schema 里**：保存时服务端拿各模块自己的 `fromJson` 跑一遍往返（`CfgSchemaProvider.roundTripProblem`），失败就拒绝写盘并把错误回给客户端。理由：配置语义分散在十几个模块，搬进 schema 等于每个模块重写一遍、且改一个字段要改两处。
- **数组/字典的增删**：`C2SCfgArrayPacket(pageId, fileId, arrayPath, index, key)` —— `key` 为空时 `index < 0` 追加 / `>= 0` 删除；`key` 非空时按键增删（`mutateMapKey`）。**不提供「改名」**：删旧 + 加新两步之间崩溃会丢数据。
- **字段标签两级回退**：`GenericConfigScreen.label` 先试 schema 给的完整键，缺键再试 `cfg.field.<字段名>`（216 条通用标签），再缺才显示原始键名。好处是「同一个字段名在 18 页里只写一次翻译」，也保证界面永远不出裸键。
- **`trade` 页曾指向错目录**：`trade.json` 在 `config/deltanexus/` **根下**（`TradeConfig.java:134` 用 `FMLPaths.CONFIGDIR.get().resolve("deltanexus/trade.json")`），而 schema 写的是 `ConfigPaths.Module.TRADE("trade")` 子目录 → 离线报告读不到文件。已改 `ROOT`，**枚举本身不动**（`Module.TRADE` 是给别处留的）。
- **`worldrules` 页曾一个开关都不显示**：`WorldSystem.BOTH.includes(owner)` 对任何功能都返回 true（`WorldSystem.java:59-65`），按系统分组会让 BOTH 位同时进三组、判据 `countFields < 17` 的兜底永不成立 → 界面上只剩三个分组头。已改成**平铺 17 位**（`world_rules.json` 的 `default` 本来就是扁平布尔表）。
- **覆盖率算法**：两侧都归一到「键路径」再比（schema 侧 `[0]` → `[]`、`<id>` → `*`、自由对象产出 `path.**`；实际侧数组下标写 `[]`、`_` 开头的注释键不计入分母），**glob 按段匹配**而不是拼正则——第一版正则吞不掉 `loot_list[]` 这种带方括号的段，嵌套战利品路径全判未覆盖。
- **离线覆盖率报告**：`build/CfgCoverageReport.java` + `build/b7-coverage-report.py`（**必须用 Minecraft 自带的 gson 2.10**，用 2.10.1 会重演「check-javac 能编过、真跑炸」）。**跑之前必须先 `mc_gradle compileJava`**，否则 `build/classes/java/main` 是旧的。当前 18 页全 1.00。
- **验证**：`FILES=488 EXIT=0`；全量 GameTest **445 全绿**（`run/logs/latest.log:198`，2026-11-16 12:29:29，439 → 445 = `B7ConfigSchemaTests` 6 例）；覆盖率 `TOTAL 463/463 = 1.0000`；lang 1350/1350 PASS；jar 4,004,176 B / 1529 条目；协议仍 `dn6`，注册项 80 → **84**（+4 个 Cfg 包）。
- **未做**：界面目视手测（无头环境）；`GenericConfigScreen` 的自由对象（`puzzle.containers.<block>.puzzle`、`by_dimension.<维度>`）只显示为只读提示，要编辑得点进 Web 页；多文件页（raid / bomb）当时靠点标题循环切文件，没有下拉列表 —— **此项已由 B10f 解决**（弹独立的 `CfgFilePickerScreen` 选文件界面），B10g 又修了目录拼错；本条保留为 B7 时点记录。

## 3o. B8 入口与引导关键结论（当前可用，2026-11-16）

- **根因不是「UI 不够」，是「入口不在玩家手边」**：B7 做完通用配置编辑器之后，`/dn` 下已经堆了 **30 个顶层子指令、598 个命令节点、339 个可执行叶子**，而 10 个 `KeyMapping` 里**只有 3 个有默认键**（`ROTATE_ITEM` R / `BULLET_RELOAD` R / `OPEN_MATCH_LOBBY` M），仓库 / 工作台 / 特勤处 / 交易行 / 爆破大厅 / 配置页 / HUD 编辑器**全部 `InputConstants.UNKNOWN`**。功能做齐了但玩家只能敲指令，这就是用户 m03783 抱怨的实质。
- **一个键一屏解决**：`TerminalScreen`（默认 **P**）三段 14 项，按钮点击走**扁平下标**（分组序 + 组内序连续编号，`buttonAt` 与 `actionAt` 共用同一套编号，避免两套索引错位）；命中后**先 `onClose()` 再 `action.run()`**——多数入口自己会 `setScreen`，留着终端会互相覆盖。
- **`/dn` 裸指令开终端靠的是客户端覆盖服务端**：服务端 `CommandDN` 给 `/dn` 挂了 `executes(help)`，客户端 `DnClientCommands` 也挂 `.executes(... TerminalScreen.open())`。`ClientCommandHandler.mergeServerCommands` 先 post `RegisterClientCommandsEvent` 拿到客户端根，再由 `CommandHelper.mergeCommandNode` 逐子节点 `addChild`；`CommandNode.addChild` 遇到同名节点时**只覆盖 `command` 字段并递归并子节点、不替换节点对象**，所以后到的客户端 `executes` 生效。帮助没丢，`/dn help` 照旧。
- **`/dn admin` 用 `redirect` 不复制节点树**：`attachAdminMirror` 取 `dispatcher.getRoot().getChild("dn")`，对 29 个存在的子节点各挂 `Commands.literal(name).redirect(target)`。好处是**两边永远同步**（改一个子指令不用改两处），坏处是不能给镜像单独改权限——**这正是要的**。
- **`redirect` 不绕过权限（javap 已确证）**：`CommandDispatcher.parseNodes` 在进入每个子节点前先调 `CommandNode.canUse(source)`，不通过就跳过；遇到 `getRedirect() != null` 时新建 `CommandContextBuilder` 再递归 `parseNodes(redirect, ...)`，**走的是目标节点自己的 requirement**。所以 `/dn admin reload` 仍要 OP4、`/dn admin raid` 仍要 OP2。
- **旧路径摘不掉，也不该摘**：`CommandNode.children` 是 private final `Map`，Brigadier 没有 remove API；`LiteralCommandBuilder.build()` 硬编码 `new LiteralCommandNode(...)`，无法换成自定义 `listSuggestions` 的子类。`getCompletionSuggestions` 又是**遍历父节点所有 children** 收集建议——所以「让旧顶层不出现在 Tab 补全里」在纯 Brigadier 层做不到。用户选的方案就是「旧路径保留但隐藏」，落地方式是**只改 `/dn` 裸指令行为 + help 文案 + 主入口 GUI**，敲指令退化成高级用户可选。
- **教程做成独立 Screen 而不是编辑器浮层**：三条理由——① `GenericConfigScreen` 收到服务端快照后会重建整张表单，浮层跟着重建容易错位/丢失；② 教程要能在**没装 ModularUI** 的环境里讲清「你需要装 ModularUI 3.3.1」，独立界面不依赖库；③ 先看完再进编辑器比进去被浮层挡住更顺。**Esc 等同跳过**——教程不该把玩家困住。
- **教程状态不写盘**：`TutorialState` 只有 `seen` / `replayRequested` / `step` 三个静态字段。写盘会引入「配置损坏 → 教程卡死」的故障面，而教程本来就是「这一局新玩家」的体验。
- **撤离点中心点在服务端算好再发**：客户端拿到的是 `(centerX, centerY, centerZ, dimension)` 而不是 `box` / `cylinder` 原始结构。形状是配置细节，不该漏到客户端；以后加新形状只改 `ExtractService.centerOf`，HUD 一行不用动。
- **NaN 必须在服务端拦住**：`S2CExtractionStatesPacket.normalize` 里 `safe(double)` 把非有限值归 0。NaN 一旦下发，客户端 `sqrt(NaN)` → NaN → `Math.round` 得到 `Integer.MIN_VALUE` → 取模画箭头直接数组越界崩客户端。
- **方位角与 Minecraft yaw 同约定**：`bearingFrom` = `Math.toDegrees(Math.atan2(-dx, dz))`，0 = 朝 +Z、90 = 朝 −X。这样 HUD 直接 `bearing - playerYaw` 再 `Math.round(rel / 45)` 取模 8 就是箭头索引，不用额外换算。**只算水平距离**——撤离点判定本身就是「水平范围 + y 区间」，带 y 会让玩家在山上看山下点位时距离虚高。
- **跨维度不指引方向**：维度不符时 `horizontalDistanceTo` 返回 `-1`、`bearingFrom` 返回 `0`，HUD 箭头返回空串、距离显示「其他维度」。**不指引一个走不到的方向**。
- **一条老测试因为设计演进变红了，是断言该改不是代码该改**：`MatchRegistryTests.w12CommandTreeRaidBombWithoutAdmin` 原本断言 `/dn admin` 必须**不存在**（W12 拆系统时删的），B8 把 `admin` 作为管理入口加回来了。已把断言改成「`admin` 必须存在，且 `admin.raid` 的 `redirect` 目标**就是** `/dn raid` 那个节点对象（`==` 比较，证明是 redirect 不是复制）」。
- **验证**：`FILES=491 EXIT=0`；全量 GameTest **449 全绿**（`run/logs/latest.log:205`，2026-11-16 13:36:46，445 → 449 = `ExtractServiceTests` 新增 4 例：`extract_center_of_shapes` / `extract_states_packet_round_trips_coordinates` / `extract_client_distance_and_bearing` / `extract_hud_config_exposes_arrow_and_distance`）；lang 1396/1396 PASS；jar 4,029,271 B / 1534 条目；协议仍 `dn6`、注册项仍 **84**（B8 未新增网络包）。

## 3p. B10 配置编辑器修复与终端改版关键结论（当前可用，2026-11-16）

- **多文件页的配置编辑器此前 100% 打不开**，根因不是界面渲染，是**两端对 `fileId` 的认知不一致**：服务端把空串回填成该页第一个文件，客户端还拿空串去比。截图里的「收到的快照不是当前页（raid），请重试」是这条链的最后一环——`onUpdate` 判不匹配就直接 `return`，`applySnapshot()` 根本没执行。
- **修法落在三处，缺一不可**：`ClientCfgState.matches` 对空 file 放宽（只比页）；`GenericConfigScreen.onUpdate` 匹配后把 `ClientCfgState.fileId()` 写回自身静态 `fileId`；`ClientConfigCommand.tickEdit` 同样取 `ClientCfgState.fileId()` 再开界面。**只放宽 `matches` 不够**——保存/切文件/数组增删的包仍会带空 id，多文件页保存照样失败。
- **`check-javac.py` 要判 `EXIT`，不是 `ERRORS`**：本轮 lambda-final 错误报的是 `FILES=491 EXIT=1 ERRORS=0`，只看 `ERRORS` 会误判成通过。
- **终端从「什么入口都放」改成「只管配置」**：删功能段 6 项，18 个配置页按场景分三组铺开（战局 4 / 物品与数值 9 / 系统 6）+ 辅助 3 项。功能入口仍可从 `/dn admin open` 与各自按键到达。
- **终端不再有任何提示文字**：底栏「点击进入 · P 键随时打开 · Esc 关闭」连同 `KEY_HINT` 常量一起删除。用户原话「把界面的『点击进入·p键...』这种无用小字删了」。
- **终端面板尺寸受最紧窗口约束**：384×222（4 列 × 90px + 间距 + 内边距）。GUI 缩放 2 下的 854×480 窗口虚拟分辨率是 427×240，宽高都只剩 40 余 px 余量，**再加一行就会溢出**，扩内容前先算这个数。
- **创造页命名其实早就统一了**：三页分别是「三角联结：物品」/「三角联结：标记棒」/「三角联结：分级弹药」，用户看到的不一致来自旧客户端缓存。真正该删的是零引用的死键 `itemGroup.deltanexus`（= 「三角联结」），留着会诱导以后有人写成第四个不一致的名字。
- **`emptyFileIdMeansServerPicks` 守住这条语义**：空 file 只比页、非空 file 仍精确比（防快速切页时旧回执盖新页）、`ClientCfgState.fileId()` 保持服务端回传的真值。
- **验证**：`FILES=491 EXIT=0`；全量 GameTest **450 全绿**（`run/logs/latest.log:284`，2026-11-16 14:25:54）；lang 1384/1384 PASS；jar 4,029,344 B / 1534 条目；协议仍 `dn6`、注册项仍 **84**。

## 3q. B10b 三缺陷修复关键结论（当前可用，2026-11-16）

- **schema 的类型必须与 `fromJson` 实际接受的一致**。「能写进去」不等于「读得出来」：`hooks.*` 声明成 `text` 时，编辑器把数组渲染成紧凑 JSON 字符串，用户一改就把整个 `JsonArray` 换成字符串，`stringList` 只认 `isJsonArray()` 返回空表——**命令全丢，且往返校验查不出来**（`fromJson` 对错误类型静默容忍）。凡是「配置文件里是数组/对象」的字段，schema 必须声明成 `list` / `map` / `object`，不能图省事写成 `text`。
- **覆盖率 100% 不代表 schema 完整。** `CfgSchemaDiff.coverage` 的分母来自 schema 自己声明的路径，**schema 漏掉的字段永远不会拉低比例**。本轮 `spawner_*` 六字段 + `team_extract_points` 就是这样漏掉的。补法：`raidSchemaCoversEveryWrittenKey` 用 `RaidDefinition.defaultJson` 的实际键集做反向校验，任何「文件里有、schema 没有」的键都让测试红。
- **`rebasePath` 必须区分「对象子字段」和「容器元素」两种路径。** `spawns[0].x` 带 `.`，要取叶子名重挂到 `spawns[3]`；`extract_points[0]` 不带 `.`，父路径本身就是最终路径。旧实现无条件取叶子名，导致所有标量数组拼成 `extract_points[0].extract_points[0]`——**读永远 null、写会新建幽灵键**。
- **`rebasePath` 空父路径时必须保留元素自身路径，绝不能返回空串。** `CfgJsonPath.set(root, "", value)` 把空串当成「原地替换根」，一次误写就把整份配置抹掉。这条是 GameTest 首跑抓出来的（`空父路径时应保留元素自身路径` 红），不是事后想到的。
- **把路径重挂抽成纯函数而不是留在界面类里**：`GenericConfigScreen` 带 `brachy.*` 依赖，专用服务端跑不了 GameTest；纯函数才能被直接断言。同样的理由也适用于任何「界面里藏着的纯逻辑」。
- **写配置教程必须先跑真实配置再动笔。** 本轮教程里三处错误全是凭 `edit` 的字段名列表推出来的，实际 `applyEdit` 的 switch 根本不认数组——**文档里的每一条指令都要能对着源码或运行结果核出来**。
- **复现 bug 用只读探针**（`build/ProbeHooksBug.java` / `build/ProbeRebase.java`）：比「改代码试错」快得多，而且能留下可复跑的证据。探针只读不写盘，跑完贴输出即可定案。
- **验证**：`FILES=491 EXIT=0`；全量 GameTest **453 全绿**（`run/logs/latest.log:200`，2026-11-16 15:22:10）；lang 1403/1403 PASS；jar 4,032,550 B / 1534 条目；协议仍 `dn6`、注册项仍 **84**。

## 3r. B10c 「加入」死锁修复 + 创造页合并关键结论（当前可用，2026-11-16）

- **「加入」死锁的完整链条（每步都有出处）**：`MatchLobbyService.entry()`（`src/main/java/com/deltanexus/system/match/core/MatchLobbyService.java:143-152`）的 `joinable` 要过 `status.joinWindowOpen()`；`MatchStatus.joinWindowOpen()`（`MatchStatus.java:103-111`）旧实现 `return this == RUNNING;`；`inMidJoinWindow()`（`MatchLobbyService.java:120-128`）在非 RUNNING 时返回 false。→ **IDLE/QUEUED/PREPARING 一律不可加入**；而进 RUNNING 的前提是 `MatchInstance.java:245-275` 的 `players.size() >= max(1,minPlayers()) && allReady()`。**单人永远凑不齐 → 永远进不去。**
- **修法（语义纠正）**：`joinWindowOpen()` = `NOT_STARTED || RUNNING`；`joinable` = `!instanceIsFull(instance) && status.joinWindowOpen() && (status != RUNNING || inMidJoinWindow(instance, nowMs))`。新增 `private static boolean instanceIsFull(MatchInstance)` 把「无实例」当「未满」（无实例时自动开局正是要做的事）。
- **第二层缺陷：大厅列出的是「定义」不是「实例」。** `MatchLobbyService.entries()` 遍历 `MatchRegistry.all()`，所以从没 `/dn raid start` 过的定义也会出现，点加入时 `MatchManager.byId` 返回 empty → `REASON_NOT_FOUND`「战局不存在」。修法：`C2SMatchJoinPacket.handle` 的 `target.isEmpty()` 分支先 `autoStart(...)` 再重查。
- **`autoStart` 只开 `enabled` 的定义**：`enabled=false` 是管理员明确关掉的，玩家不该靠点加入绕过去。**这条守卫必须放在自动开局路径，不能放进 `MatchRegistry.start`** —— `start` 的 `MatchRegistry.java:347-384` 三道闸（定义存在 / 无重复实例 / 多开未超限 / 世界可准备）**故意不含 `enabled`**，因为管理指令 `/dn raid start` 要保留「手动强开禁用战局」的能力。契约拆两层：**定义可见性**（大厅过滤）与 **自动开局门槛**（`autoStart`）。
- **单人开局仍需手动点「准备」**（用户 m06802 同轮拍板）：不自动 `ready`，避免「点一下就被丢进 10 分钟战局」。
- **创造页合并**：`src/main/java/com/deltanexus/system/ModCreativeTabs.java` 整文件重写——删 `TOOLS_REGISTRY_ID` / `TOOLS_TITLE_KEY` / `TOOLS`；`ITEMS` 页顺序 = 绑定器 `LootItems.LOOT_BINDER` → 搜打撤（`EXTRACT_STICK` / `RAID_SPAWN_STICK` / `SPAWNER_POINT_STICK`）→ 战利品（`LOOT_ROLL_STICK` / `VALUE_STICK`）→ 爆破（`BOMB_PLANT_STICK` / `BOMB_DEFUSE_STICK`）→ 世界（`WORLD_RULE_STICK` / `TELEPORT_STICK`）。保留 `accept(Output, RegistryObject<Item>)`（单个物品缺失只跳过，不让整页构建失败）。
- **注册名为什么还是 `items`**：`REGISTRY_ID` 是注册表键（存档/数据包引用），改它没有玩家可见收益；玩家看到的是 `TITLE_KEY` 对应的语言键。所以只改 lang：`itemGroup.deltanexus.items` → 「三角联结：辅助工具」/「DeltaNexus: Utility Tools」，删 `itemGroup.deltanexus.tools`。
- **同步修掉过时 javadoc**：`src/main/java/com/deltanexus/system/tool/ToolItems.java` 原文写「四种标记棒…都进创造页 `deltanexus:items`」，实际九根 + 两页早已合并成一页。
- **四处既有测试随语义同步改**：`MatchCoreTests.java:912-919`（`expected = status != MatchStatus.ENDED`）、`MatchCoreTests.w12_lobby_entry_rules`（`notStarted()` 是零值构造器 joinable 恒 false，只断言 `status != NOT_STARTED` 部分）、`MatchRegistryTests.w12LobbyListsAllEnabledDefinitions`（`entry.joinable()` 取反）、新增 `MatchRegistryTests.b10cNotStartedDefinitionIsJoinable`。
- **踩坑**：① **`RaidDefinition` 在 `com.deltanexus.system.match.raid` 包，不在 `match.core`** —— 猜错包名时 `check-javac` 报「找不到符号」，但 `ERRORS=0` + `EXIT=1`，**必须看 EXIT**；② `build/check-javac.log` 是 GBK 且中文已被替换成 `锟斤拷`，`decode('gbk', errors='replace')` 救不回来，只能读 ASCII 部分（文件名 + 行号 + `^`）；③ 测试首跑红在 `enabled=false 的定义不应能开局`——**是测试断言写错了**（在测 `MatchRegistry.start` 本该允许的行为），改断言不改代码。

## 3s. B10d 大厅人数刷新 + 加入不立刻传送关键结论（当前可用，2026-11-16）

- **「人数 0/16」不是算错，是没人推。** `MatchLobbyService.entry()`（`src/main/java/com/deltanexus/system/match/core/MatchLobbyService.java:143-168`）的 `int players = instance == null ? 0 : instance.playerCount();` 一直是对的；`MatchInstance.playerCount()`（`MatchInstance.java:121-123`）= `players.size()`，`join(UUID,long)`（`:160-177`）成功必进 `players`。**问题在「改完没人告诉别人」**：`C2SMatchJoinPacket`（`:126-133`）/ `C2SMatchReadyPacket` / `C2SMatchLeavePacket` 三个成功路径只发单人的 `S2CMatchStatePacket`，从不重发列表；`MatchLobbyScreen` 也**没有 `tick()` 覆写**，只在 `init()` 里按「缓存为空 / 未到达」拉一次。
- **广播只推给有权限的玩家**：新增 `S2CMatchListPacket.broadcast(MinecraftServer, MatchType)`（`src/main/java/com/deltanexus/system/network/packet/S2CMatchListPacket.java:163`），内部 `for (ServerPlayer player : server.getPlayerList().getPlayers()) { if (!PermissionManager.canUseFeatures(player)) { continue; } PacketHandler.sendToPlayer(player, packet); }`。**这条权限线必须与 `C2SMatchListQueryPacket.handle` 一致**——否则等于给了无权限玩家一条绕过主动查询的侧信道。
- **`PacketHandler` 没有 broadcast API**：只有 `sendToServer(Object)`（`:410`）与 `sendToPlayer(ServerPlayer, Object)`（`:424`，connection 为 null 时静默跳过）。全仓多播一律自己遍历 `server.getPlayerList().getPlayers()`（参考 `ExtractService.java:279`）。
- **客户端兜底轮询**：`MatchLobbyScreen` 新增 `tick()` + `AUTO_REFRESH_MS = 2000L`。理由写在字段 javadoc 里——广播是主路径，但「别人在别的界面里准备」「服务端重启后实例状态变化」这类事件没有时序保证，低频补拉比「人数长期停在旧值」划算。
- **传送时机抽成纯函数**：`MatchEvents.shouldTeleportOnJoin(MatchPhase)`（`src/main/java/com/deltanexus/system/match/core/MatchEvents.java`）**只有 `RUNNING` 返回 true**，null 视为未开局。抽成纯函数的理由与 B10b 的 `rebasePath` 相同：`MatchEvents` 带 MC 依赖但这个方法零依赖，GameTest 能直接断言全枚举。**`MatchEvents.teleportToSpawn` 从 `void` 改成 `boolean`**，让「统一传送」能统计实际送走多少人。
- **开局统一传送**：`MatchEvents.onServerTick` 的 `phase == MatchPhase.RUNNING` 分支（原来只做 `hooks.on_start` + DFS 技能重置）新增遍历 `raid.playersView().keySet()` 调 `teleportToSpawn`，日志带人数。**这是绝大多数玩家的唯一传送点**——`afterJoin` 未开局时不传送，漏掉这里等于开局还站在大厅。
- **爆破侧同理由**：`BombService.afterJoin`（`src/main/java/com/deltanexus/system/match/bomb/BombService.java`）改成按阶段决定是否 `teleportToTeamSpawn`；新增 `teleportAllToSpawn(MinecraftServer, BombMatchInstance)` 供 `onServerTick` 的爆破 RUNNING 分支调用。**`msg.dn.bomb.join.spawned` 只在真的传送了才发**，未开局改发新增的 `msg.dn.bomb.join.waiting`。
- **背包快照与 `hooks.on_join` 留在 `afterJoin`**：它们描述「这个人进局了」，与「人放在哪」无关；`RaidInventoryService.snapshotOnJoin` 已存在快照时不覆盖，所以中途重连仍保持带入基线。
- **踩坑**：① 写 `MatchEvents.shouldTeleportOnJoin` 时把 `teleportToSpawn` 一起改成 `boolean` 是必须的——否则「统一传送了几人」只能靠日志猜；② `MatchLobbyScreen` 的 `tick()` 必须调 `super.tick()`，`Screen.tick()` 目前是空实现但子类链上不能保证永远空；③ 新增 lang 键时 zh/en 必须成对，脚本用「键不得已存在」+ 键集相等双断言。

## 3t. B10e 占位符保存 + 撤离点规范化 + 开局倒计时关键结论（当前可用，2026-11-16）

- **「保存又变回 box」= 整批保存被拒，不是没保存。** `CfgSchemaProvider.findField`（`src/main/java/com/deltanexus/system/config/schema/CfgSchemaProvider.java`）原来要求 `path.equals(field.path())` **完全相等**；而 `CfgSchemas.extract()` 的子字段路径是模板 `points.<id>.shape`，客户端 `GenericConfigScreen.appendMap` 拼的是真实键名 `points.example.shape` → `applyEdits` 里 `if (field == null) { return Result.fail("未知配置项: " + edit.path(), json); }` **一条失败整批不写盘**。修法：`findField` 改调新增的 `public static boolean pathMatches(String declared, String actual)`——先等值快速路径，再 `split("\.", -1)`，**段数不同直接 false**（不这么判，`points.<id>` 会匹配 `points.example.shape` 从而把子字段写到父对象上），逐段 `isPlaceholderSegment`（`*` 或 `<...>`）要求对应段非空。
- **必须 public**：GameTest 在 `com.deltanexus.system.test`，`pathMatches` 写成包级私有时 `check-javac` 报 10 条「不是公开的，无法从外部程序包中进行访问」，且 `ERRORS=0` + `EXIT=1`（**必须看 EXIT**）。
- **`CfgSchemaDiff.rebased` 是第二套独立实现**：它自己 `lastIndexOf('.')` 取叶子名拼路径，B10 只修了 `GenericConfigScreen.rebased`。B10e 改成委托 `CfgJsonPath.rebasePath(child.path(), parent)`，两半才一致。
- **同一个 bug 影响六页**：extract（`points.<id>`）/ loot（`tables.<id>`）/ worldrules（`by_dimension.<id>`）/ value（`by_id.<id>` `by_tag.<id>`）/ gridclass（`items.<id>`）/ sizes（`<id>.w` `<id>.h`）。
- **撤离点「撤不出去」是三件事叠加**：① 战局 `extract_points` 为空 → `ExtractService.tick` 里 `if (pointRefs.isEmpty()) { continue; }` 直接跳过，一个点都不追踪；② `open_seconds` 全仓无调用者（`ExtractTimer.advance` 只收 `warmupMs` / `stayMs`），是**死配置**；③ 改坏几何的点会被 `ExtractPoint.fromJson` **整点丢弃**（只留一行 warn），而 `roundTripProblem` 原来对 `extract` 落 `default: return null` —— **「保存成功但撤离点没了」完全可以发生**。
- **`normalizeExtractPoints` 补什么**：逐点补 `display_name`（空白→键名）/ `dimension`（→`minecraft:overworld`）/ `shape`（非 box|cylinder → `box`）/ `settlement`（→`stay`）/ `requirement`（缺失→空对象）/ 几何（`shape=cylinder` 且 `cylinder` 缺失 → `cylinderFromBox` 取**外接圆** `radius = sqrt(halfX²+halfZ²)`；否则 `box` 缺失 → `boxFromCylinder`）。挂在 `applyEdits` 与 `mutateMapKey` 的 `roundTripProblem` **之前**，所以「+ 新增键」建出来的空骨架立刻就是可用形态。
- **★ 测试抓到的真 bug**：`normalizeExtractPoints` 第一版写 `String shape = textOr(point, "shape", "box"); if (!"cylinder".equalsIgnoreCase(shape) && !"box".equalsIgnoreCase(shape)) { … }` —— **空串被 `textOr` 读成 fallback `"box"`**，于是「已经是 box」成立、空串原样留在文件里，`fromJson` 照样整点跳过。首跑红：`extractnormalizekeepspointsalive failed! 新增键的 shape 应补成 box`。改成先 `isBlankText(point, "shape")` 单独判空串再写回。**教训：`textOr` 的 fallback 只是返回值、不写回文件，靠它「补默认值」会漏掉空串。**
- **开局倒计时抽成纯函数**：`MatchInstance.secondsToStart(MatchPhase phase, long nowMs, long phaseChangedAtMs, long prepareMs)`——`PREPARING` 返回剩余秒（向上取整）；`IDLE` / `QUEUED` / `null` 返回 **`-1`**（语义「没有确定的开局时间」，界面显示「等待玩家准备」而不是假倒计时）；`RUNNING` / `SETTLING` / `ENDED` 返回 `0`。抽成纯函数的理由与 B10b 的 `rebasePath`、B10d 的 `shouldTeleportOnJoin` 相同：不碰 MC 类型，GameTest 能对全枚举断言。
- **倒计时不能挂进 `onServerTick` 原来的循环**：那里 `MatchPhase previous = LAST_PHASE.put(instance.id(), phase); if (phase == previous) { continue; }` —— **只在阶段切换的那一 tick 执行一次**。所以 `onServerTick` 拆两个重载，双参版先跑 `broadcastStartCountdown(server, nowMs)` 再进原循环；`DeltaNexus` 第 237 行改成传统一时间戳 `now`。
- **actionbar 而不是聊天框**：倒计时每秒刷新，发聊天框会把聊天记录刷满。`broadcastStartCountdown` 走 `player.displayClientMessage(Component, true)`；只有 `isKeyCountdownSecond(seconds)`（**10 / 5 / 3 / 2 / 1**）额外 `sendSystemMessage`，让最后几秒留在聊天记录里。
- **节流双判 + 防无界增长**：`LAST_COUNTDOWN_AT` 判间隔 < 1000ms 跳过，`LAST_COUNTDOWN` 判秒数没变跳过（一 tick 一帧，不判会每 tick 发一次）；末尾 `if (LAST_COUNTDOWN.size() > 64) { retainAll(live); }`。
- **「默认值显示」不填进输入框**：`CfgJsonPath.get` 取不到返回 null，`CfgSchemaDiff.textOf(null)` 给空串。B10e 选择在**标签后缀**加 `§8（未设置）`（`gui.dn.cfg.unset`），按 `baseline` 是否有该键判断——**填进去就分不清「文件里写的是 box」和「文件里没写、程序按 box 兜底」**，数字字段更糟（`stay_seconds` 填 0 看起来像「玩家设成 0 秒」，实际语义是「没配，用 5」）。`TextFieldWidget` 在 ModularUI 3.3.1 没有 placeholder 能力（`api-index.tsv` 与源码 grep `placeholder` 均无命中）。
- **踩坑**：① 新增 lang 键要「键不得已存在」+「zh/en 键集相等」双断言；② `B7ConfigSchemaTests` 加用例要 `import com.deltanexus.system.DeltaNexus` 等四个；③ GameTest 用例方法跑完必须显式 `helper.succeed()`。

## 3u. B10e2 配置编辑器加固关键结论（当前可用，2026-11-16）

- **`S2CCfgSchemaPacket.ClientHandler` 把 `errors` 整个丢了。** `src/main/java/com/deltanexus/system/network/packet/S2CCfgSchemaPacket.java` 原来调 `ClientCfgState.set(pageId, fileId, schema, values, fileIds)`（5 参重载，内部传 `List.of()`），而服务端在权限不足 / 未知页面 / 往返校验失败时**正是靠 errors 传达原因**。结果：玩家只看到一张空表单，界面上一个字都不解释——这是「局内编辑器空都是空的」观感的一半来源。`ClientCfgState` 本来就有 6 参重载（`src/main/java/com/deltanexus/system/client/config/ClientCfgState.java:41`），只是没人调。**教训：加了「错误也要回包」的服务端逻辑，必须 grep 客户端那端到底读没读。**
- **占位符三道闸门（服务端）**：① `CfgSchemaProvider.applyEdits` 在 `findField` 命中之后、写值之前 `if (hasLiteralPlaceholder(edit.path())) { return Result.fail("配置项路径里含未展开的占位符（这是编辑器缺陷，请反馈）: " + edit.path(), json); }`；② `mutateArray` 对 `arrayPath` 同样拦（否则 `+ 新增一项` 会把元素加到文件里一个键名叫 `<id>` 的幽灵数组下）；③ `mutateMapKey` 对 `cleanKey` 拦（`if (isPlaceholderSegment(cleanKey)) { return Result.fail("键名不能是占位符: " + cleanKey, null); }`）。
- **`hasLiteralPlaceholder(String)` 必须 public**：GameTest 在 `com.deltanexus.system.test`，包级私有直接 9 条「不是公开的，无法从外部程序包中进行访问」。这与 B10e 的 `pathMatches` 是同一个坑，**第二次踩**——以后凡是「要给 GameTest 断言的新纯函数」一律 public。
- **历史坏键清理**：`normalizeExtractPoints` 开头 `points.keySet().removeIf(CfgSchemaProvider::isPlaceholderSegment)`。用户机器上 `extract/points.json` 真有一个键名就叫 `<id>` 的点（旧界面重挂 bug 造的），它加载时本来就被 `ExtractPoint.fromJson` 整点跳过——留着只会让玩家在编辑器里看见一个「配了但没用」的条目。
- **读接口不写盘**：`snapshot` 对 `extract` 页先过 `sanitizeForDisplay(pageId, json)`（只 `normalizeExtractPoints` 清内存副本），**不偷偷写盘**。玩家下次点「保存」时 `applyEdits` 会把同一份规范化结果落盘，坏键顺带消失。这与 `snapshot` 原有的「文件不存在时回落 defaultFor、写盘仍要玩家点保存」是同一条原则。
- **`mutateArray` 也补规范化**：原来只有 `applyEdits` 与 `mutateMapKey` 在 `roundTripProblem` 之前跑 `normalizeExtractPoints`，`mutateArray` 漏了——撤离点页的数组操作（目前只有 `points` 是 MAP，但其它页将来会用到）写盘后可能留下空骨架。
- **空集合必须看得见**：`GenericConfigScreen.appendList` / `appendMap` 在 0 项时插一行 `§8` 说明。原来空数组只画「§6 标题 §7(0 项)」+「§a+ 新增一项」，与「读取失败」在视觉上完全一样——玩家分不清「我没配」和「编辑器没读到」。战局页的 `extract_points` 用专门的 `gui.dn.cfg.empty.extract_points` 把后果写出来（「进局后无论站哪儿都撤不出去」），因为 `ExtractService.tick` 里 `if (pointRefs.isEmpty()) { continue; }` 会让整个战局一个点都不追踪。
- **枚举越界不再静默改写**：`enumButton` 原来 `int index = options.indexOf(current); String next = options.get((index + 1) % options.size());` —— `indexOf == -1` 时 `(-1+1)%size == 0`，**点一下总是跳到 `options[0]`**（比如 `shape` 会跳回 `box`），而且 `statusText` 只显示「已改：X = box」，玩家不知道自己的值被吞了。现在 `index < 0 && !current.isEmpty()` 时先提示「当前值 X 不在可选项里，点一下会改成 Y」。
- **验证**：`python build/check-javac.py` → `FILES=491 EXIT=0 ERRORS=0 WARNINGS=0`；`mc_gradle runGameTestServer --console=plain` → `run/logs/latest.log:211-212` `All 460 required tests passed :)`（2026-11-16 18:52:30，459 → 460 = 新增 `B7ConfigSchemaTests.literalPlaceholdersNeverReachDisk` 1 例）；`mc_gradle build --offline --no-daemon` → jar **4,047,433 B / 1534 条目**；`python build/lang-check.py` → **1410/1410** PASS（+3 键）。

## 3v. B10f「先选文件再进编辑器」关键结论（当前可用，2026-11-16）

- **根因不在编辑器，在「打开哪个文件」**：`raid` / `bomb` 是多文件页（`CfgSchemas.java:210` 的 `"raids/"`、`:281` 的 `"bomb/"`），`TerminalScreen.page(...)` 把 `fileId` 硬编码成空串 → `C2SCfgRequestPacket.handle` 取 `listFileIds` 第一个 → `listFileIds` 用 `.sorted()` 字母序 → 永远 `example.json`。**用户报的「战局各项还是空」= 打开的是示例文件**，不是读不到值。
- **取证靠只读探针，不靠猜**：`ProbeEditorView raid example` 34 个叶子字段仅 `spawner_world` 空、`raid factory` 52 个仅 1 个空 → 编辑器路径推导与读值都正确；`ProbeSize` 顺带排除「schema 超包」（最大 `bomb` 7649 B，`MAX_JSON_LEN = 32_767`）。
- **`needsFileChoice(List<String>)` 是纯函数**：真实文件数 > 1 才问；单文件页面的约定是「只含一个空串」，空串不是文件、不计入分母。抽纯函数的理由同 `CfgJsonPath.rebasePath`——界面类带 `brachy.*` 依赖，专用服务端跑不了 GameTest。
- **分叉必须排在「首次播放教程」之前**：否则教程先播完就把人送进服务端挑的 `example.json`，玩家选的文件白选。
- **`wantedFile` 要在 `pendingEditFile = ""` 之前捕获**：原代码清空后再读，超时兜底会退回服务端挑的旧值，玩家明确点过的文件丢掉。
- **编辑器标题栏的切文件按钮改成弹同一个选择界面**：原来「点一下循环到下一个」，选项一多就找不着，而且按钮上只写文件名，玩家不知道点它会换文件。
- **为什么自绘而不是用 ModularUI**：这个界面在编辑器**之前**，缺 ModularUI 时也必须能开；风格与 `TerminalScreen` 对齐（`DnUiTheme.drawPanel` + `BACKDROP` 压暗 + 悬停高亮 + 点面板外关闭）。
- **验证**：`FILES=492 EXIT=0` / `All 461 required tests passed :)`（`run/logs/latest.log:205-206`，2026-11-16 19:26:04）/ jar 4,052,336 B / 1535 条目 / 语言键 1413-1413 PASS。

## 3w. B10g 配置编辑器「读错文件」根因（当前可用，2026-11-16）

- **症状**：局内编辑器打开「搜打撤战局 [factory]」，标题对、文件名对，但所有标量都带「（未设置）」、`出生点 (0 项)`，只有 `可用撤离点 (1 项) [extract_1]` 有值。用网页端填就正常。
- **根因**：`CfgSchemaProvider.resolve` 拼路径时丢了 `schema.file()` 的子目录前缀。`raid` 页 `file()` 是 `"raids/"`，代码只把它当「是否多文件页」的标记，实际拼的是 `match/<id>.json`，而真文件在 `match/raids/<id>.json`。
- **物证**：用户机器 `config/deltanexus/match/factory.json` = 47 字节、内容 `{"extract_points": ["extract_1"]}`，mtime 19:08（正是那次保存）；`match/raids/factory.json` = 1571 字节完整配置（19:46 网页端保存）。截图内容与这 47 字节文件逐字吻合。
- **连带症状**：`listFileIds` 也用 `resolveDir(schema)`（`match/`），只列出那一个错位文件 → `needsFileChoice` 为 false → 工具栏不画「选文件」按钮。B10f 的选择界面逻辑正确，是目录喂错了。
- **修法**：`resolve` 改 `base.resolve(file).resolve(id + ".json")`；新增 `resolveFileDir(schema)` 让列目录与拼路径共用同一目录；新增 `effectiveFileId(pageId, fileId)` 统一「空 = 用第一个」的语义，`resolve` / `C2SCfgRequestPacket` / `C2SCfgEditPacket.snapshot` 三处共用；`defaultFor` 补 `raid` / `bomb` 分支并让 `id` 取 `effectiveFileId`。
- **为什么之前一直没抓到**：`ProbeEditorView` 探针自己实现了 `dir.resolve(schema.file()).resolve(fileId + ".json")` —— 探针是对的，产品代码是错的，两者结论互相矛盾了整整三轮取证。**探针复刻界面逻辑时必须逐行对照产品代码，不能只对「读值」不对「拼路径」。**
- **回归防线**：`CfgSchemaProvider.resolveForTest(pageId, fileId)` 只读探针 + GameTest `multiFilePagesResolveIntoSubdirectory`（断言 raid 落 `match/raids/`、bomb 落 `match/bomb/`、extract 落 `extract/points.json`、路径穿越不逃出目录、空 fileId 回落后仍在子目录内、`defaultFor` 骨架非空且 id 与文件名一致）。
- **用户机器上的残留**：`match/factory.json` 已改名为 `match/factory.json.broken-b10g-bak` 留证（新代码不再读它）。
- 验证：`FILES=492 EXIT=0` / `All 462 required tests passed :)`（`run/logs/latest.log:203-204`，2026-11-16 20:42:34）/ jar 4,054,183 B / 1535 条目 / 语言键 1413-1413 PASS。

## 3x. B11 第 1 条出生点真随机 + 第 6 条撤离点范围渲染（当前可用，2026-11-17）

- **症状（用户 m08885 第 1 条）**：连续 2 次进入对局都是同一个出生点。
- **根因两层，第一层 100% 确定不是概率**：
  1. **种子根本不换**。`RaidMatchInstance.spawnSeed()` 原返回 `createdAtMs()`，而 `createdAtMs` 是 `MatchInstance` 的 `final` 字段（`MatchInstance.java:39`）。战局实例**可复用**：`MatchInstance.leave(UUID)`（`:187-200`）最后一人离开且非 ENDED 时只 `transition(MatchPhase.IDLE, lastKnownMs)`，实例仍挂在 `MatchManager` 上，只有 `MatchEvents.java:351` / `:369` 的 ENDED 分支才 `unregister`。回 IDLE 时 `RaidMatchInstance.onPhaseChanged` 会 `spawnPoints.clear()`（`:142`），玩家再进来 `spawnFor` 里 `spawnPoints.size()` 又从 0 开始 → 同一实例 + 同一种子 + 同一序号 = 每局同一个点。
  2. **`java.util.Random` 对相邻毫秒种子高度相关**。探针（`build/probe-spawn/`）实测 4 等权点、2 万个基准时刻、理想同点率 25%：`gap=1ms` → **100.0%**、1 秒 35.7%、60 秒 17.2%、300 秒 20.0%、600 秒 17.2%。固定 600s 连开 1000 局桶分布 249/246/251/254（分布不偏）但连续同桶 18.2%，660s 时 31.7%；对照真随机 25.3%。`roll(seed)` 对 seed 的线性度 `+1ms` 时 delta = `-0.000089581772205`，一个完整 [0,1) 周期只要 **11163 ms ≈ 11.2 秒**。
- **修法**：① `SpawnAllocator.mixSeed(long)`（SplitMix64 / Stafford variant 13：`z = seed + GOLDEN; z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L; z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL; return z ^ (z >>> 31);`，`GOLDEN = 0x9E3779B97F4A7C15L`），`weightedRandom` 改 `new Random(mixSeed(seed) + playerIndex * GOLDEN)`；② `RaidMatchInstance` 新增 `private volatile long roundSeedMs`，构造器 / `onPhaseChanged` 的 `IDLE → QUEUED` 分支最前面 / `reset(long nowMs)` 三处刷新，`spawnSeed()` 返回它。**「新一局开始」的唯一可靠信号是 `IDLE → QUEUED`**，不是 `createdAtMs`。
- **修法验证**：打散后同点率 1ms→25.0% / 1s→25.1% / 60s→25.6% / 300s→25.2% / 600s→25.1% / 11163ms→25.1%，且不破坏既有断言（`raid_spawn_allocator_weighted` 权重 3/1/1 仍 `counts[0] > counts[1]`；`randomStaysDeterministicAndSpread` 仍 4 个不同点）。
- **第 6 条协议扩展**：`S2CExtractionStatesPacket.Entry` 9 → **17 字段**（新增 `shape` / `usable` / `g0..g5`），保留旧九参构造委托新构造。几何约定：`box` → `g0..g5` = minX/minY/minZ/maxX/maxY/maxZ；`cylinder` → `g0..g4` = x/y/z/radius/height、`g5=0`。`hasGeometry()` 判 box 时 `g3>g0 && g4>g1 && g5>g2`、cylinder 时 `g3>0.0D`。
- **绿/白判据（用户 m09194 拍板）**：看**该撤离点的条件**（拉闸/物品/货币）当前是否满足，**与玩家站在哪里无关**。服务端 `ExtractService.statesFor` 里 `usable = requirementSatisfied(player, raid, point)`，**故意不乘 `inRegion`**。
- **四个新客户端类**：`client/gui/ExtractRangeRenderer`（世界空间线框，`Bus.FORGE` + `RenderLevelStageEvent`）、`client/gui/ExtractMarkerOverlay`（HUD 层 `registerAboveAll`，图标 + 距离，天然穿透方块——GUI 阶段深度缓冲已清，不需要 `disableDepthTest()`）、`client/gui/ExtractListScreen`（按 **V** 开列表点选标记，再点同一行取消）、`client/gui/ExtractHudClickHandler`（挂 `ScreenEvent.MouseButtonPressed.Pre`，右侧 HUD 面板也能点，命中才 `setCanceled(true)`、没命中不碰事件）。
- **★ 阶段选择的坑（本轮最重要）**：`RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS` 在 1.20.1 **不会被每帧派发**。javap 逐字节核实：`LevelRenderer.renderLevel` 只调 `ForgeHooksClient.dispatchRenderStage(Stage, ...)` **六处**——`AFTER_SKY`（offset 456）/ `AFTER_ENTITIES`（1228）/ `AFTER_BLOCK_ENTITIES`（1842）/ `AFTER_PARTICLES`（2619 与 2758）/ `AFTER_WEATHER`（2936 与 3015）；`AFTER_SOLID_BLOCKS` / `AFTER_CUTOUT_*` / `AFTER_TRANSLUCENT_BLOCKS` / `AFTER_TRIPWIRE_BLOCKS` 只能通过 `dispatchRenderStage(RenderType, ...)` 触发，而那条路径只在 `LevelRenderer.renderChunkLayer` 末尾（offset 789）调用，**没有可渲染区块时整条路径不执行**。旁证：`grep -rl "AFTER_TRANSLUCENT_BLOCKS" build/javapall/net build/javapall/com` 只命中 `RenderLevelStageEvent$Stage.class` 自己——没有任何地方 post 它。后果是范围框「时有时无、空旷处完全不显示」且**零报错零日志**。已改用 `Stage.AFTER_PARTICLES`。**教训：枚举常量存在 ≠ 会被派发。**
- **坐标系已核实**：该阶段的 `PoseStack` 只含相机旋转、不含平移、也不含投影（`GameRenderer.renderLevel` 把投影矩阵作为**独立参数**传给 `LevelRenderer.renderLevel` 与 `prepareCullFrustum`，不进 PoseStack），所以画世界坐标前必须 `translate(-cam.x, -cam.y, -cam.z)`；标记图标的投影是 `projection * view * (world - camera)` 再做透视除法，`w <= 1e-4` 必须丢弃（相机背后会炸成镜像假图标）。
- **两个 HUD 开关**：`DnHudConfig.extractShowRange`（`extract_show_range`，默认 true）/ `extractShowMarker`（`extract_show_marker`，默认 true），`HudEditorScreen` 面板高度 `ROW_H * 11` → `ROW_H * 13`。
- **资源**：`assets/deltanexus/textures/gui/extract_marker.png` 从用户素材 `C:\Users\FTY\Downloads\三角洲素材\事件触发区\fsq.png` 拷入，40×40 RGBA / 2452 B，已确认进 jar。
- 验证：`FILES=496 EXIT=0` / `All 466 required tests passed :)`（`run/logs/latest.log`，2026-11-17 14:23:33）/ jar 4,079,495 B / 1541 条目 / 语言键 1421-1421 PASS。

## 3y. B11a 队伍系统骨架关键结论（当前可用，2026-11-19）

- **来源**：用户 m08885 第 2 条「添加队伍系统：玩家可以申请加入别人的队伍，也可以离开队伍，队伍人数默认上限 8 人，可更改，如果队伍人数不符合战局要求就无法选择地图」；四项拍板见 m09717（队伍性质 = 固定小队 + 进局后自动分队**再加一个开关** / 队长开始 = **整队一起进局** / 战备界面 = **新开独立全屏** / 队伍上限 = **服务端全局配置默认 8**）；方案 `docs/PLAN-B11-234.md`，决策 `docs/DECISIONS.md` D-59。
- **两套「队伍」必须分清**：`match/core/MatchTeam` 是**局内阵营**（服务端自动分配、玩家看不到也改不了、生命周期跟战局实例走、`assignTeams()` 只在 `RaidMatchInstance` / `BombMatchInstance` 内部调）；`match/party/Party` 是**局前社交小队**（玩家自建、跨战局存在、有队长 / 上限 / 申请队列 / ready）。进局时由 `Party.autoAssign()` 决定要不要整队塞进同一个 `MatchTeam`——**不是自动就同队**。
- **会话级、不写盘**：`PartyManager` 与 `MatchManager` 同构（`BY_PLAYER` / `BY_ID` 双向 + `ConcurrentHashMap`），服务端重启即全部解散。理由：持久化要处理「队长 30 天没上线」「`party.max_size` 从 8 改成 4 之后超员的队怎么办」，而收益只是「重启后还记得你和谁组过队」。
- **队长转让的真实做法是「重建对象」**：`Party.owner` 是 `final`，`PartyManager.transfer` / `transferOrDisband` 走 `rebuildWithOwner(old, next)`——保留队 id、成员、pending、`autoAssign`，用新队长 `new Party(...)` 再逐个 `BY_PLAYER.put`。**队 id 不变**（客户端缓存的 id 不会失效）。
- **★ 本轮唯一真 bug（15 例测试抓出来的）**：`transferOrDisband` 转让时**没把离队的原队长从成员集里摘掉**，`rebuildWithOwner` 又遍历旧队成员把他加回去 → 转让后 `size()` 是 2 而不是 1，队伍里留着一个已经走掉的人（`ownerLeaveTransfersToNextMember` 与 `quitEqualsLeave` 两例同时红）。修法：`party.remove(owner)` 一行 + `rebuildWithOwner` 的 javadoc 写死「**调用前必须已经把不该留在队里的人摘掉**——`transfer`（转让，原队长留在队里）不摘，`transferOrDisband`（离队，原队长要走）摘」。**教训：final 字段 + 重建对象这种写法，最容易漏的就是「旧对象里的状态该不该带过去」。**
- **`party.max_size` 与 `team.max_size` 是两道独立的闸**：前者是社交小队能有多大（`match/global.json` → `party.max_size`，夹 1–64，0/负会让第一人就满、超 64 与战局上限对不上）；后者是这道图每队能进几个人（`RaidDefinition.team()` 的 `min_size` / `max_size`）。**8 人队遇到 4 人上限的图 → 进不去**，原因 `blockReason = "party_too_large"`（填充在 B11b）。
- **`MatchLobbyEntry` 11 → 14 字段**：尾部追加 `blockReason` / `teamSize` / `teamMaxSize`，**保留旧 11 参构造**（委托新构造，`"", 0, 0`）——`S2CMatchListPacket` 按字段顺序编码，旧构造让既有调用点不用全改。`blockedByParty()` = `blockReason.startsWith("party_")`、`hasTeamLimits()` = `teamSize > 0 || teamMaxSize > 0`。大厅行人数列现在显示 `3/8  ·  4~8`。
- **队伍界面键位 = G**（`KeyBindings.OPEN_PARTY`）：与 V（撤离点列表）相邻、G 在原版只被「丢弃物品」占用且是长按语义，冲突风险低于空键位。`PartyScreen` 两种形态——未入队（队伍列表 + 建队 / 申请 / 关闭）、已入队（成员列表队长第一 + 待审批区（仅队长）+ 动作行；队长 = 自动分队开关 / 解散 / 关闭，队员 = 准备（按当前状态切）/ 离开 / 关闭）。
- **客户端不做本地乐观更新**：`ClientPartyState` 只存服务端推来的状态，所有动作只 `sendToServer` 不等回执，服务端动作后主动 `syncParty` 推全队 + `S2CPartyListPacket.broadcast`。理由：权限全在服务端，本地猜再被驳回会让按钮闪。
- **权限不足也必须回包**（`C2SPartyListQueryPacket`）：回空列表 + `S2CPartyStatePacket.none()`，否则界面永远停在「加载中」——这是 W19 踩过的坑，`C2SCfgRequestPacket` 当初就是靠这条修好的。
- **玩家断线等同主动离队**：`CapabilityAttacher.onPlayerLoggedOut` 末尾调 `PartyManager.onPlayerQuit(uuid)` → `leave`（队长断线也会转让 / 解散）。
- 验证：`FILES=505 EXIT=0 ERRORS=0 WARNINGS=0` / `All 481 required tests passed :)`（`run/logs/latest.log:202-203`，2026-11-19 09:16:12）/ jar 4,124,254 B / 1559 条目 / 语言键 1450-1450 PASS / 注册项 86。

## 3z. B11b 加入逻辑改造关键结论（当前可用，2026-11-19）

- **来源**：用户 m08885 第 3 条「改动加入对局逻辑：队长：按钮为"行前战备 → 开始"，队内其他人没有准备时无法开始。队员：按钮为"行前战备 → 准备"」；拍板 m09717 第 2 项「整队一起进局」；方案 `docs/PLAN-B11-234.md` §4.4/§4.5，决策 `docs/DECISIONS.md` D-60。
- **整队加入是全成功或全回滚**：`C2SMatchJoinPacket.joinParty` 先过 `PartyGate.check`，再确认全员在线，再用 `PartyGate.fits(instance.playerCount(), instance.maxPlayers(), online.size())` 判整队装不装得下，然后逐成员 `join`/`midJoin`；**任何一个人失败就把已进的逐个 `instance.leave(...)` 退回**再拒绝。不允许出现「一半人在局里、一半人被拒」——否则玩家会看到队友进了自己没进，而队长按钮还是亮的。
- **队长是唯一能发起整队加入的人**：`PartyGate.check` 依次判 `NOT_LEADER`（不是队长）/ `NOT_READY`（队里有人没准备）/ `TOO_SMALL`（队人数 < `team.min_size`）/ `TOO_LARGE`（> `team.max_size`），四条各有独立的失败文案。队员点大厅的「加入」按钮时客户端就置灰了，**但服务端仍然再拦一次**——客户端置灰只是提示，不是权限。
- **`PartyGate` 是纯逻辑类，零 Minecraft 依赖**：`check` / `checkSize` / `fits` / `langKey` / `shortKey` 五个静态方法，所以 GameTest 能直接断言而不需要造战局实例。`langKey` 走 `msg.dn.match.fail.*`（聊天栏），`shortKey` 走 `gui.dn.match.block.*`（大厅行的短标签）。
- **`blockReason` 只放「对所有人都一样」的原因**：`MatchLobbyService.blockReason` 只填 `full` / `phase` 两种。大厅一行是**广播给所有人**的，而「你的队太大」「你队里有人没准备」对不同玩家答案不同——所以队伍侧的原因由客户端拿 `teamSize` / `teamMaxSize` 本地算（`MatchLobbyScreen.blockReasonKey`），服务端在 `C2SMatchJoinPacket` 最终拦截。**这两层都不能省**：只做客户端会被改包绕过，只做服务端则大厅看不出为什么灰。
- **★ 偏好分队必须能把人从旧队里搬出来**（本轮唯一真 bug，3 例测试同时红）：`MatchInstance.join` 在 `phase == IDLE` 时会 `transition(QUEUED, ...)`，而 `RaidMatchInstance.onPhaseChanged` 的 `IDLE → QUEUED` 分支里**已经调了一次 `assignTeams()`** —— 那次调用发生在「整队加入」写 `preferredTeamId` **之前**，所以成员往往已经被自动段分进了各自的 `team-<n>`。早先的 `assignPreferredGroups` 只看「还没进队的人」（`fresh`），于是这些人在后续调用里全被当成「已就位」跳过，偏好永远生效不了（`preferredGroupStaysTogether` 实际分到 `team-1` / `team-2`）。修法：先定目标队（组里已占用的队里 id 最小的那个；一个都没占用就新开一个），再把**全组**从所有旧队里摘出来统一塞进目标队；目标队里不属于本组的既有成员也计入容量，装不下就整组放弃（`giveUpPreference` 清掉全组的偏好并 warn，否则每 tick 重试刷屏）。搬空后要 `purgeEmptyTeams()`，否则空队伍白占 `team.max_teams` 名额、`teamCount()` 报虚数。
- **`preferredTeamId` 只是偏好不是结果**：`MatchPlayerView.preferredTeamId` 与 `teamId()` 不保证一致——塞不下时 `assignTeams()` 会放弃偏好回落自动分配。所以任何地方都不能用「有偏好」推断「已同队」。
- **大厅按钮 5 → 6**：`刷新 / 战备 / 加入（队长时文案变「开始」）/ 准备 / 离开 / 关闭`，`btnW = (424 - 6×5) / 6 = 65`。「战备」按钮现在只回一条 `msg.dn.match.loadout.soon`（「还没开放，下个版本就能用了」）——真正的界面在 B11c，但按钮位置与协议入口（`C2SLoadoutOpenPacket`）先占住了。
- **大厅行现在是六列**：名称 `rowX+6`（截断到 118px）/ 队伍或阻塞原因 `rowX+128`（56px）/ 自己的准备态 `rowX+186` / 状态 `rowX+248` / 人数与门槛 `rowX+320`（`3/8  ·  4~8`）/ 倒计时右对齐。`blockReasonKey` 非空时那一列用 `TEXT_WARNING` 上色，悬停时 tooltip 换成完整原因文案。
- 验证：`FILES=507 EXIT=0 ERRORS=0 WARNINGS=0` / `All 491 required tests passed :)`（`run/logs/latest.log:203-204`，2026-11-19 12:45:37）/ jar 4,138,852 B / 1561 条目 / 语言键 1465-1465 PASS / 注册项 87。

## 3za. B11c 行前战备关键结论（当前可用，2026-11-19）

- **来源**：用户 m08885 第 4 条「行前战备：配装备/携带物品、点装备显示交易行对应物品=快捷购买、『上次起装』、涉及购买要弹窗」；拍板 m09717 第 3 项「新开独立全屏界面」、m09787「A 案：战备与开始/准备是两个相邻按钮」；方案 `docs/PLAN-B11-234.md` §4.6，决策 `docs/DECISIONS.md` D-61。
- **「上次起装」是「尝试」不是「还原」**：`LoadoutService.applyLast` 逐件去**仓库**里找 `ItemStack.isSameItemSameTags` 的匹配，找得到就搬、找不到就 `missing.add(displayName)`，最后汇总一行提示。**绝不凭空造物品**——无条件还原等于「保存一次全装 → 反复点还原」绕过仓库与货币，那是复制漏洞。已穿在身上的不覆盖也不算缺（那是玩家当前状态，不是缺货）。
- **`Result` 三种结局必须能被界面分清**：`failed()` = `hadSnapshot && restored == 0`——**「从没保存过」不算失败**（否则新玩家点一下就吃红字），但「存过却一件没搬回」必须算失败（仓库里真没东西，静默通过等于骗人）。`anyMissing()` 与 `failed()` 是两个独立信号，`apply.partial` 走的正是「不算失败但要报缺」。
- **快捷购买先买进仓库再搬到目标格**：`LoadoutService.buyAndEquip` 走 `TradeService.buyInternal`（无权限闸、不弹提示、返回实际成交数），库存 / 价格 / 货币扣除全在服务端算，随后 `moveFromWarehouse` 立刻搬。搬不下就留在仓库并提示，**不回滚购买**（钱已经花在真货上）。客户端连价格都不参与决策。
- **槽位用三个负数哨兵**：`SLOT_AUTO = -1` / `SLOT_RIG = -2` / `SLOT_BACKPACK = -3`，0..13 是真实背包槽位（口袋 9..13 + 快捷栏 0..8）。哨兵必须全在背包区间外面，否则 `targetSlot = -1` 会被当成「第 -1 格」而不是「自动」。
- **战备界面是真容器菜单**：`LoadoutMenu extends AbstractContainerMenu`，左右两个 `StoreContainer`（胸挂 4×3 / 背包 6×4）走 `GearSlot` 的网格占用语义，口袋 5 + 快捷栏 9 + 主背包 27 走 `GridAwareSlot`。**不能用 `OpenScreenPacket` 打开**——那个包只 `setScreen`，槽位同步不了；必须服务端 `player.openMenu(new SimpleMenuProvider(...))` 下发 `ClientboundOpenScreenPacket`。
- **客户端必须走 `LoadoutMenu.client(...)` 而不是构造器引用**：`MenuType` 的工厂在客户端也会被调用，而客户端只能拿到 `GearClientState` 里的只读影子容器；用服务端分支会在客户端建一个空 `GridStore` 并在 `removed()` 时把装备内容写空。
- **`stillValid` 与 `GearMenu` 相反**：`GearMenu` 要求「该件装备还在」，而战备界面就是用来换装的，所以只要**任意一件**还在就保持打开（两件都卸了才关）。
- **`open()` 里先 `sendAllSync` 再 `openMenu`**：顺序不能反，否则客户端先按空影子画一屏空格子再跳一下。
- **快照存档键 `last_loadout`**：`PlayerDataImpl` 用 `CompoundTag` 存（`rig` / `backpack` 是完整 ItemStack NBT，`pockets` / `hotbar` 是 ListTag），**空 tag 不落盘**——否则「没存过」与「存过但空」在存档里混在一起。`getLastLoadout` / `setLastLoadout` 都走 `.copy()`，否则界面读一下就改坏了存档。
- **保存前必须 `GridService.cleanSlaves(...)`**：`buildTag()` 开头对仓库与安全箱做了这步，`saveCurrent` 对装备也做了同样的清理——占位物（slave）不能进快照。
- **购买必须弹窗**（用户原话「涉及购买要弹窗」）：`LoadoutScreen.renderConfirm` 是压暗全屏的 220×104 浮层，商品名 / 单价 / 数量（受 `buyLimit` 限）/ 总价 / 确认·取消，确认才发 `C2SLoadoutBuyPacket`。数量上限 `MAX_QTY = 64` 在包的构造器里夹死，服务端不信任客户端数量。
- 验证：`FILES=516 EXIT=0 ERRORS=0 WARNINGS=0` / `All 497 required tests passed :)`（`run/logs/latest.log:211-212`，2026-11-19 14:03:19）/ jar 4,175,079 B / 1574 条目 / 语言键 1489-1489 PASS / 注册项 91。

## 3zb. B11 第 5 条 DFS 联动关键结论（当前可用，2026-11-19）

- **来源**：用户 m08885 第 5 条「联动 deltafoceskills（图1 的开关替换成『搜打撤战局』默认开、背景不透明；行前战备接入图2）」；拍板 m11526 三项（图1 = `HomeScreen` / 开关走 DFS SPI 挂「三角联结」页签 / 背景不透明先不动）；决策 `docs/DECISIONS.md` D-62。
- **接入点是 DFS 官方预留的扩展 SPI，不是逆向**：`DeltaForce.registerConfigurableMod` + `registerConfigProvider` + `getConfigWhitelist()`，`SettingsScreen.init` 遍历白名单给每个「已安装 + 已注册」的 mod 建页签。**改它现有开关需要 Mixin 一个 87 KB 的界面且失败静默，走 SPI 只依赖四个公开方法签名。**
- **`Proxy.newProxyInstance` 而不是 `implements IConfigProvider`**：后者要在编译期 import `mccfk.*`，DFS 没装就类加载失败。`DfsLinkBridge` 自己一个 `mccfk.*` 类型都不出现，`DfsCompat.isLoaded()` 为假时直接返回 false。
- **只需实现 5 个 abstract 方法**：`getConfigEntries` / `getValue` / `setValue` / `save` / `cancel` / `isDirty`；`getCategories` / `getSubCategories` / `getEntries` 三个 default 由 `getConfigEntries()` 派生，免费。
- **`ConfigEntry` 必须 8 参构造器**：5 参把 `kind` 钉死成 `STRING`（界面变输入框）、`category` / `subCategory` 空串、`nestLevel = 0`。要开关必须显式传 `BOOLEAN`。
- **DFS 语言键规则**：页签 `mod.<modId>`；条目 `config.<modId>.leaf.<path>`；分类 `config.<modId>.category.<seg>`；子分类三级兜底 `leaf` → `subcategory` → `category`。**`localizeLeaf` 只有 `dealt_force_skills` 才走 `ConfigLabelHelper`**，别的 mod 全靠这套键，缺键就是裸键。
- **「行前战备」按钮是 DFS 留的空插槽**：`StartGameScreen.isPreBattleRepClicked(int,int,int,int)` **全 jar 零外部调用者**，`DFGUI_MAIN.m_6375_` 拿到 `true` 只 `return true` 吞掉点击。`DfsStartGameMixin` 在 `INVOKE ... shift = AFTER` 拦它。
- **为什么注入点不能选 `HEAD`**：`m_6375_` 里先把像素坐标换算成画布坐标，`offsetX` / `offsetY` / `uiScale` / `refW` / `refH` 全是私有字段，字符串 `targets` 下不能 `@Shadow`，只能反射——点击路径上每帧反射五个字段又慢又脆。`AFTER` 直接拿算好的布尔值。
- **注入体整体 try-catch + `require = 0`**：抛异常会把 DFS 开始游戏页打崩；`require = 0` 的代价是**注入失败时静默不生效**（玩家点按钮毫无反应、日志无报错），这条已写进 §5 待办首条。
- **`raid_enabled` 是三处同时生效的总开关**：`DfsStartGameMixin` 放行 / 大厅条目 `blockReason = REASON_WORLD`（**第一优先**，盖过「满了 / 阶段不对」）/ `C2SMatchJoinPacket` 早退回 `REASON_WORLD`。**只改客户端会出现「按钮亮着但进不去」**，客户端置灰只是提示不是权限。**爆破不在此列**（`isRaidMatch` 用 `MatchRegistry.definition(...) != null` 判定）。
- **配置放 `compat/dfs` 而不是 `match/`**：它是「联动」配置，与 `dfs_workbench.json` 同一个 `ConfigPaths.Module.DFS` 目录，读写范式与 `DfsWorkbenchConfig` 完全一致。
- 验证：`FILES=521 EXIT=0 ERRORS=0 WARNINGS=0` / `All 502 required tests passed :)`（`run/logs/latest.log:206-207`，2026-11-19 18:55:26）/ jar 4,190,896 B / 1582 条目 / 语言键 1500-1500 PASS / 注册项仍 91。
- **★ 上面这条「行前战备按钮接管」在用户真机上没生效，是本节最大的错误**——注入点选在 `shift = AFTER` 却读 `cir.getReturnValue()`，那里返回值还是 `null`。修法与后续补丁见 §3zc。

## 3zc. B11 第 5 条补丁 + 第三条补全关键结论（当前可用，2026-11-19）

- **来源**：用户 m12193 五条反馈——① 战备打不开（闪了一下）；② 撤离点图标要换成「常规撤离点」；③ 添加第二个撤离点表项保存时报「未知配置项 extract_points[1]」，并问「像这种可以有确定的内容能不能有补全」；④ 队伍界面的「自动分队 / 不自动」是什么；⑤ 开启开关后还是图1、行前战备点不了，并要求「图2 的这个应该做成服务器端的管理员全局开关……禁用图一，如果既禁用了图一、搜打撤战局开关又是关的，那就显示纯色背景」。用户 m12387 四项拍板：图1 = 可进入地区（`HomeScreen`）、图2 = 开始游戏页（`DFGUI_MAIN`）；「禁用图一」= **用不了**；纯色背景 = **被禁用的那个界面改成纯色底不画内容**；「需要取消」= **取消原模组的那个限制（让它能点）**。决策 `docs/DECISIONS.md` D-63。

- **★「行前战备点不了」是我上一轮写错的，与 DFS 的限制无关**：旧 `DfsStartGameMixin` 在 `INVOKE isPreBattleRepClicked ... shift = At.Shift.AFTER` 处读 `cir.getReturnValue()`，但**那个位置 `m_6375_` 还没返回，返回值字段仍是初始值 `null`** → `Boolean.TRUE.equals(null)` 恒 false → 每次点击都提前放行。日志反证很干净：`debug.log:3356` 有 `Mixing dfs.DfsStartGameMixin ... into DFGUI_MAIN`（注入成功）、`latest.log:356` 有「三角联结」页签注册成功——注入成功 + 页签在 + 按钮点不开，唯一解释就是判据恒假。现在改成**自己复算命中区**（把 DFS 那段算术抄进来，反射读五个私有字段），不再依赖它的返回值。

- **为什么仍挂 `INVOKE ... shift = AFTER` 而不挂 `HEAD`**：`m_6375_` 在走到这个 INVOKE 之前已依次处理覆盖层、页签点击、子界面点击、底部按钮行；挂 HEAD 会抢在这些之前，可能把本该给它们的点击吃掉。挂 AFTER 时那些分支都已判完，只剩「行前战备」「无目标」「设置图标」三个互不重叠的角落按钮，语义边界最干净。

- **「禁用图一」= 入口拦住 + 界面纯色**（两处同时做）：`DfsStartGameMixin` 在 `INVOKE isNoTargetClicked ... shift = AFTER` 处 `cir.setReturnValue(true)`，**连 `new HomeScreen` 都不执行**；`DfsHomeMixin` 三个注入兜第二道——`m_88315_`（render）HEAD 只铺纯色底并 `ci.cancel()`、`m_6050_`（mouseClicked）HEAD 返回 `true`（**不是 false**，false 会冒泡给父屏幕）、`m_86600_`（tick）HEAD 取消（不再每 40 tick 打服务端）。只画纯色的话玩家还能进去看到黑屏会以为是 bug——「用不了」应该是**进不去**。

- **两个开关的组合有明确语义**：只禁用图1、战局仍开 → 纯色底 + 一行「可进入地区已被禁用」+ 一行原因；禁用图1 **且** 战局也关 → **只剩纯色底，一个字都不画**（用户 m12193 原话「那么就显示纯色背景」）。

- **两个开关必须各自独立**：`setRaidEnabled` 曾经写成 `save(new Rules(enabled))`，`Rules` 从 1 参变 2 参之后那样写会把 `homeDisabled` 悄悄清成 `false`——玩家点了「禁用可进入地区」，随后在 DFS 页签里动一下「搜打撤战局」，禁用就自己解除了且没有任何提示。现在两条 setter 都显式保留另一半，`DfsLinkTests.switchesAreIndependent` 守这条。

- **★ `extract_points[1]` 的根因在 `CfgSchemaProvider.pathMatches`**：schema 只声明一条模板 `extract_points[0]`，而客户端渲染真实下标 `extract_points[1]`；旧实现要求逐段逐字相等（javadoc 原话「`[n]` 下标段按原样比较（数组不走占位符）」）→ `findField` 返回 null → `applyEdits` 返回 `Result.fail("未知配置项: ...")` → **整批保存被拒**。现在下标段只比方括号之前的部分（`extract_points[0]` ↔ `extract_points[1]` 算同一数组）。**为什么放开下标是安全的**：段数仍必须相等、下标之外仍逐字相等，`extract_points[0]` 依旧不匹配 `team_extract_points[0]` 或 `extract_points[0].shape`。`isPlaceholderSegment` **没改**（仍只认 `*` 与 `<...>`）——`hasLiteralPlaceholder` 靠它拦占位符落盘，放开 `[n]` 会让正常数组路径被误判成占位符。

- **「补全」= 下拉，不是输入框自动完成**：ModularUI 的 `TextFieldWidget` **没有自动完成**（`api-index.tsv` 里 `suggest` / `autocomplet` 零命中），要做就得自己拦键盘、算前缀、浮一层控件；而这几个字段的值域本来就是有限集合（维度 id、撤离点 id、战局 id），下拉才是它们的形状。

- **候选值不进静态 schema**：`CfgSchemas` 是 600+ 行字面量单例，而候选全是运行期才确定的（撤离点 id 随 `/dn raid extract create` 增删、维度 id 取决于装了哪些 mod）。所以 schema 只声明「值域受控」的意图（`CfgField.hasSuggest()`），内容由 `CfgSuggests.apply(schema, pageId, server)` 在**每次** `C2SCfgRequestPacket` 时现算，挂到字段**副本**上再下发。`apply` 一律返回新对象——原对象是静态单例，就地改会让「玩家 A 的请求改到玩家 B 看到的候选」。

- **`CfgField` 从 10 分量扩到 11 分量，但保留旧十参构造器**：`CfgSchemas` 里 600+ 行字段定义每行都加尾巴会把 diff 炸开，而「没有候选」本来就是绝大多数字段的正常状态。新增 `withPath(String)` / `withSuggest(List)` / `hasSuggest()`；**重挂路径的三处（`CfgJsonPath.descend` / `CfgSchemaDiff.rebased` / `GenericConfigScreen.rebased`）必须走 `withPath`**，用十参构造器重建会把候选静默丢掉，表现为「第 0 项有下拉、第 1 项变回输入框」。

- **保存回执也必须带候选值**：客户端拿到回执会把整张表单重建一次，没有候选的 schema 会让刚出现的下拉又变回输入框。所以 `C2SCfgEditPacket.snapshot` 新增带 `MinecraftServer` 的重载，`C2SCfgEditPacket` 与 `C2SCfgArrayPacket` 两个调用点都传 `player.getServer()`。

- **`DropdownWidget` 三个必须照做的细节**：① `onInit` 第一句就是 `this.value.getValue()`，**源码无空值保护**——必须先 `value(...)` 再让它初始化；② 选项是**构建时快照**，菜单建好后再加选项不会反映（`deleteMenu()` 才刷新）；③ `panelName` 在同级里必须唯一，否则两个下拉会抢同一个弹出面板（用字段路径做名字）。

- **`MatchRegistry.all()` 返回 `Map<String, RaidDefinition>` 不是集合**：`CfgSuggests.raidIds()` 首版写成 `for (RaidDefinition d : MatchRegistry.all())` → `check-javac` 报「for-each 不适用于表达式类型」。这类错误在 GBK 乱码的日志里只能靠 `.java:` 行号定位，且 **`ERRORS=0` 是统计口径问题，必须看 `EXIT`**。

- **撤离点标记图标已换**：`assets/deltanexus/textures/gui/extract_marker.png` = 用户指定的「常规撤离点」（绿色奔跑小人，3873 B / 48×48 / RGBA），取代原来的红圈辐射警示。`ExtractMarkerOverlay.ICON_SIZE = 24` 的 `blit` 传的 `textureWidth`/`textureHeight` 就是 `ICON_SIZE`（UV 0..1 映射整张图），**所以换源图尺寸不需要改代码，换图只改资源文件**。

- **战备闪退的根因是 `LoadoutMenu.stillValid` 判据与「换装」目的冲突**：原实现要求「胸挂或背包至少有一件」，而原版 `ServerPlayer.tick()` 每 tick 判 `containerMenu.stillValid(player)`，false 就立刻 `closeContainer()` → 身上没装备的新玩家点开战备，同一 tick 被服务端关掉 → 「闪了一下」。现在恒真。**`GearMenu` 的「该件还在」语义不能照抄**：`GearMenu` 编辑某一件，那件卸下确实该关；战备是换装台，缺一件是常态，而这恰恰是最需要这个界面的时刻。

- 验证：`FILES=523 EXIT=0 ERRORS=0 WARNINGS=0` / `All 506 required tests passed :)`（`run/logs/latest.log:293-294`，2026-11-19 20:28:10）/ jar 4,203,913 B / 1584 条目 / 语言键 1506-1506 PASS / 注册项仍 91。

## 3zd. B11-5c 战备界面改造关键结论（当前可用，2026-11-20）

- **★ `AbstractContainerScreen` 有两套坐标系，混用就是图1 那个样子**：`renderBg` 在 `offset 18`、`pushPose` 在 `57`、`translate(leftPos, topPos)` 在 `71`、`renderLabels` 在 `205`、`popPose` 在 `519`。所以 **`renderLabels` 里写面板相对坐标是对的**（它已经在 translate 之内），而 **`render()` 里 `super.render` 之后自己调的绘制必须自己加 `leftPos/topPos`**。底部三按钮跑到屏幕 x≈25 就是这个。
- **★ 「行前战备」与「胸挂」叠字不是坐标系问题，是 y 撞车**：主标题基线 `y=7`、分组标题基线 `y=9`，而 `DnUiTheme.drawSectionLabel` 的条带是 `y-4` 到 `y+14`（高 18）——差 2px 必然重叠。同理 `playerTop` 与 `hotbarY` 只差 `CELL + 4 = 22` 也不够，现在用 `GROUP_GAP = 18` 把两组标题基线拉开 36px。
- **鼠标三套坐标**：`mouseX/mouseY`（屏幕）→ `/uiScale`（逻辑屏幕，**必须原样传给 `super`**，原版槽位命中靠它）→ 再减 `leftPos/topPos`（面板，自绘控件命中用）。少转一层就是「按钮看得见点不着」。
- **四个装备槽是四件不同性质的东西**：头盔/护甲 = 原版 `ArmorItem`，收件判据 `stack.canEquip(EquipmentSlot.HEAD, player)`（Forge 的 `IForgeItem.canEquip` 体是 `Mob.getEquipmentSlotForItem(stack) == slot`）；胸挂/背包 = 本模组 `GearKind`，收件判据 `GearConfig.kindOf(item) == gear`。**不要试图统一成一种**——用户 m12835 明确选「头盔护甲用原版装备槽」，统一会造出「模组头盔和原版头盔是两套东西」。
- **`LoadoutSlot` 枚举顺序 = 菜单下标 0..3**：四个装备槽在 `LoadoutMenu` 构造器里**最先** `addSlot`，所以下标直接等于 `ordinal()`。重排枚举会同时改掉服务端槽位表与客户端点击归属——`loadoutSlotEnumOrderIsStable` 就是守这条的。
- **原版盔甲槽的容器索引是 `39 - EquipmentSlot.getIndex()`**（HEAD=39 / CHEST=38 / LEGS=37 / FEET=36）。`Inventory` 的 compartments 顺序是 items(36) → armor(4) → offhand(1)，`getItem(36)` 是 FEET 不是 HEAD。直觉写 36/37/38/39 会把头盔和靴子对调。
- **空槽剪影不用自己画**：覆写 `Slot.getNoItemIcon()` 返回 `Pair.of(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_HELMET)`，`AbstractContainerScreen.renderSlot`（offset 324 取值、378 `blit`）会自动画。**注意返回类型是 `com.mojang.datafixers.util.Pair`，不是 `net.minecraft.util.Tuple`。**
- **换装音效走 `Player.onEquipItem`**：`InventoryMenu.onEquipItem` 是 **package-private**（`static void`，无 public）调不到；`LivingEntity.onEquipItem(EquipmentSlot, ItemStack oldStack, ItemStack newStack)` 是 public，`Player` 继承即可，**参数顺序是（旧, 新）**。它内部会判 `Equipable.get(newStack)`、`isSpectator`、`isSilent`，满足才播 `getEquipSound()` 并发 `GameEvent.EQUIP`。
- **玩家模型必须清深度缓冲**：`InventoryScreen.renderEntityInInventoryFollowsMouse` 把模型画在 z≈50 并写深度，GUI 的 LEQUAL 深度测试会让**后画的**面板/提示框在被模型覆盖处被判成「在模型后面」而丢弃 → 人物盖住窗口。画完必须 `gg.flush()` + `RenderSystem.clear(256, Minecraft.ON_OSX)`（`DnUiTheme.drawPlayerPreview` 的 javadoc 早就写了这条）。
- **胸挂/背包槽要一层 `Container` 适配器**（`GearEquipContainer`）：那两件东西的内容在物品 NBT、物品本体在玩家 capability，既不在 `Inventory` 的任何一段，也不是方块实体。适配器只有 1 格、**每次读写现场取**当前装备——拿旧引用写回会把内容写到一件已经不在身上的物品里。
- **`Container.clearContent()` 是抽象方法**：适配器不实现它直接编译不过（`GearEquipContainer` 第一版就是这样红的）。语义与 `setItem(0, EMPTY)` 一致，直接复用。
- **「点头盔槽买头盔」新增两个购买哨兵**：`SLOT_HEAD = -4` / `SLOT_CHEST = -5`。`wearArmor` 三条硬规矩——① 不能穿就返回 0（物品留仓库，不丢）；② 槽里已有东西就**不换**（原版换装会把旧件挤到光标，而这里是「买完自动穿」，玩家没在看光标，掉了找不回来）；③ 一次只穿一件。**哨兵全是负数，服务端必须先判哨兵再判下标区间**——顺序反了会把 `-4` 当成「第 -4 格」静默忽略。
- **交易行过滤是两级**：先按分类（显式选择，优先级最高），再按 `selectedSlot.accepts(...)`。再点一次同一个槽取消筛选。**当前值不在候选里时不擅自改值**——这条与 B11-5b 的下拉是同一纪律。
- **`gear.json` 现在是空对象 `{}`**：没有任何物品被登记成胸挂/背包，所以「点胸挂槽过滤」此刻必然筛出空表——这不是 bug，是配置没填。验收时要先往 `config/deltanexus/grid/gear.json` 里登记几件装备。

## 3ze. B11-5d 崩服修复关键结论（当前可用，2026-11-20）

- **★ `require = 0` 只兜「注入点找不到」，不兜「描述符不对」**：注入点找到了但回调参数与方法签名不匹配，Mixin 在 APPLY 阶段抛 `InvalidInjectionException`，**整个客户端崩**（不是静默跳过）。软依赖 Mixin 每次改注入点都必须 `javap` 核对真实签名。
- **★ SRG 名字对不上就去看 `build/createMcpToSrg/output.tsrg`**：`mouseClicked (DDI)Z m_6375_` / `mouseScrolled (DDD)Z m_6050_` / `render (Lnet/minecraft/client/gui/GuiGraphics;IIF)V m_88315_` / `tick ()V m_86600_` / `init ()V m_7856_` / `clearWidgets ()V m_169413_`。我按「`m_6050_` = 点击」写了 `(double, double, int, ...)`，实际是 `(double, double, double, ...)`。
- **`HomeScreen` 没有覆写 `m_6375_`（`mouseClicked`）**：它的全部方法里只有 `m_7856_` / `m_7043_` / `m_86600_` / `m_88315_` / `m_6050_(DDD)` / `m_7379_` + `widgets()` 等私有方法。点击由父类 `Screen` 分发给 `children` 里的控件，**「在 HomeScreen 上拦点击」这个注入点不存在**，所以「禁用可进入地区 = 用不了」只能靠清控件实现。
- **修法是 `init` RETURN 之后清空两个列表**：`@Inject(method = "m_7856_", at = @At("RETURN"), require = 0)` → `self.renderables.clear()` + `self.children().clear()`。`renderables` 管绘制、`children` 管事件分发，是两个独立的 `List`，只清一个会出现「画不出来但点得到」或「看不到也点不到但滚轮还在动」。
- **必须挂 `RETURN` 不能挂 `HEAD`**：`m_7856_` 方法体第一句就是 `widgets()`，HEAD 清完立刻又被加回来，等于没清。
- **`children()` 返回的是内部那个 List 本身**（`javap` 确认：`getfield children; areturn`），所以能就地 `clear()`；但它的泛型是 `? extends GuiEventListener`，直接 `List<Object> x = (List<Object>) self.children()` 编译报「不兼容的类型: List<CAP#1>无法转换为List<Object>」，必须用 raw type + `@SuppressWarnings({"rawtypes","unchecked"})`。
- **`(Screen)(Object) this` 而不是 `@Shadow`**：字符串 `targets` 下没法声明 `@Shadow` 字段/方法。
- **全量复核了七个注入点**：`DFGUI_MAIN.m_6375_`（`DDI` + `CallbackInfoReturnable<Boolean>`）/ `HomeScreen.m_88315_`（`GuiGraphics,IIF`）/ `m_7856_`（`()`）/ `m_86600_`（`()`）/ `WorkbenchData.balance(int[])` / `WorkbenchStat.sacrificeLimit(double)` / `improvementLimit(double)` —— 只有 `m_6050_` 这一处错。
- **`build` 聚合任务卡住时的绕法**：拆成 `./gradlew compileJava --offline --no-daemon` + `./gradlew jar --offline --no-daemon` 两步直接跑（各 20–30 秒），`jar` 会连带跑 `reobfJar`，产物与 `build` 一致。日志只停在「a single-use Daemon process will be forked」说明是守护进程 fork 卡住，不是代码问题。
- **沙箱下 `Get-CimInstance Win32_Process` 读 `CommandLine` 返回 null**（`You cannot call a method on a null-valued expression`），拿不到进程命令行；只能用 `Get-Process -Name java` 看 PID / StartTime / CPU。


## 3zf. B11-5e 接管可进入地区 + 保存后回 DFS 关键结论（当前可用，2026-11-21）

- **★ 用户 m13853 推翻了 m12387 的拍板**：原来「禁用可进入地区」= 砸成纯色底 + 吞掉入口（`home_disabled`，默认 `false`）；现在要「点进去看到我们的对局」= **接管**（`home_takeover`，默认 **`true`**）。字段名直接改、不做迁移（0.6.0 未发布，按「大胆切割」原则；旧文件里的 `home_disabled` 被忽略、回落新默认值）。
- **★ 接管还要看 `raidEnabled`**：`homeTakeoverActive() = homeTakeover() && raidEnabled()`。战局总开关关着时 `MatchLobbyScreen` 里每一个战局都是灰按钮，把玩家从 DFS 的界面劫持到一个什么都点不了的大厅，比不接管更糟。
- **`DfsStartGameMixin` 里「先开大厅、再 `setReturnValue(true)`」的顺序不能反**：`MatchLobbyScreen.open` 内部走 `mc.execute(...)` 排到下一 tick，吞掉点击后 DFS 的 `new HomeScreen(this)` 不会执行，下一帧直接是战局大厅；反过来会先闪一帧 DFS 的家园界面。
- **`DfsHomeMixin` 的重定向要带 `self` 身份校验**：`minecraft.execute(() -> { if (Minecraft.getInstance().screen != self) return; MatchLobbyScreen.open(...); })`。玩家可能在 `init` 返回与下一 tick 之间已经切走（比如按了 Esc），不加这一句会把人从别的界面拽回来。
- **★ `DFGUI_MAIN` 的两个 public static 入口都不是「开始游戏页」**（本轮最大的坑）：`openToOperator()` 写 `lastSelectedTab = 2`、`openToLogistics()` 写 `= 5`，而 `TAB_LANG_KEYS` 顺序是 `[0] start_game` / `[1] warehouse` / `[2] operator` / `[3] department` / `[4] exchange` / `[5] logistics` / `[6] gunsmith`。**要回开始页只能自己反射写 `lastSelectedTab = 0` + `new DFGUI_MAIN()` + `setScreen(...)`。**
- **`DfsScreens` 顺带调 `StartGameScreen.closeOverlayPanels()`**：两个官方入口都调了它，说明 `StartGameScreen` 里有一组「覆盖层面板」的静态状态需要复位（玩家可能正是在某个面板开着的时候进的战备界面）。它是 `public static void`，反射即可；拿不到也不影响回到开始页，所以单独 try。
- **回 DFS 的动作必须挂在服务端保存回执上，不能挂在点击那一刻**：保存要落仓库、要算件数，服务端还没回话就关界面，玩家会先看到一帧空世界。`LoadoutScreen` 只记 `pendingReturnToDfs = true` + `saveRevision = ClientLoadoutState.revision()`，在 `containerTick()` 里比版本号，回执到了才 `onClose()` + `DfsScreens.openStartGameScreen()`。
- **`ClientLoadoutState` 需要 `revision()`**：`hasSnapshot` 在「存第二次」前后都是 `true`，只看它分不清「回执到了」和「本来就有快照」。`set(...)` 与 `clear()` 都自增。
- **★ `AbstractContainerScreen.tick()` 是 `public final`，可覆写的是 `protected void containerTick()`**（javap 实测 `:67 public final void tick();` / `:68 protected void containerTick();`）。覆写 `tick()` 直接编译失败：`错误: LoadoutScreen 中的 tick() 无法覆盖 AbstractContainerScreen 中的 tick()；被覆盖的方法为 final`。
- **面板透明度的根因是 `DnUiTheme.PANEL_BACKGROUND` 的 alpha 只有 `0x65`**：它本来是给「面板下还有更暗遮罩」设计的，而战备界面是全屏自绘 + `uiScale` 缩放、遮罩只有 `0x50`，樱花树/草地全透上来。修法是先铺不透明近黑底 `PANEL_SOLID = 0xF00E1017` 再叠主题色；装备区底同样要两层（`SLOT_BACKGROUND` 也半透明，单用会在不透明面板上留一块更亮的洞）。
- **底部三按钮原来只铺满左侧内容区却从 `leftPos + RIG_X` 起画**：跨过左右分栏线顶到交易面板底下，三条加起来还没面板宽、右边空一大块。修法是抽 `bottomButtonX(index)` / `bottomButtonW()` / `bottomButtonY()` 三个方法，**绘制与命中必须共用同一份算式**（原来 `renderBottomButtons` 与 `clickBottomButtons` 各写一遍，一处改了另一处没改就是「看得见点不着」）。
- **`EQUIP_TOP` 从 30 抬到 38 的理由**：主标题条占 `y+4..y+18`，槽位标签画在 `slot.y - 11`、`drawSectionLabel` 条带从基线往上 4px 往下 14px（高 18）；`EQUIP_TOP = 30` 时标签条带是 `19..37`，与标题条只差 1px 几乎贴着；抬到 38 后是 `23..41`，留 5px 呼吸。
- **`panelHeight()` 从 `+ 8` 改成 `+ 20` 的理由**：主背包最后一行下边缘在 `mainTop()+54`，状态行算在 `panelH - BTN_H - PAD*2 - 10` 会压到背包底边；留 20 后内容底 = `mainTop+54`、状态行在 +10、按钮再往下 `PAD`。

## 3zg. P 键终端面板 OP 2 准入关键结论（当前可用，2026-11-29）

- **用户 m00004 原话**：「帮我修改模组，p键面版应该要op2才能打开」。
- **★ 客户端不能自己判权限**：`LocalPlayer` 确实有 `permissionLevel` 字段与 `getPermissionLevel()`，但 javap 全 jar 检索只有 `net/minecraft/client/server/IntegratedServer.publishServer` 写它——**单人开房间**时会把主机的 OP 等级灌进客户端，联机服务器下客户端恒 0。于是「本地 `mc.player.hasPermissions(2)` 才打开」在单人测试看着完全正确，到真服务器会全员打不开（反之，单人房主的 OP 也会把开发者测得好好的）。判定必须在服务端。
- **准入点是服务端 `ServerPlayer.hasPermissions(2)`**：`Entity.hasPermissions(int)` 是 `getPermissionLevel() >= 参数`，`ServerPlayer` 覆写的 `getPermissionLevel()` = `server.getProfilePermissions(gameProfile)`，跟命令体系同一口径（OP 2 = 常规管理员，与所有 `requires(s -> s.hasPermissions(2))` 的管理指令一致）。
- **打开流程（服务端权威 + 必须走 `OpenScreenPacket`）**：P 键与裸 `/dn` 都只发一个空的 `C2STerminalOpenPacket` → 服务端 `TerminalService.requestOpen(player)` 判权限 → 通过回 `OpenScreenPacket(OpenScreenPacket.SCREEN_TERMINAL, "", "", true)` → 客户端 `ClientHandler` 收到才 `TerminalScreen.open()`；不通过回 `msg.dn.terminal.no_permission`（`%s` 填 `TerminalService.REQUIRED_PERMISSION`，不写死 2）。**不要在客户端加第二道判定**，否则「服务端放行、客户端自己拦」又会把人关在门外。
- **权限不足必须有反馈**：静默无反应和「服务端没装新 jar / 包没注册」的表现一模一样（包被丢弃 → 客户端什么都没发生），排查时最难分。所以不通过一定是聊天框一条消息。
- **终端 GUI 里其余入口仍然各自判各自的权限，不要顺带收紧**：配置页服务端包本来就 `PermissionManager.canUseFeatures(player) && player.hasPermissions(2)`；大厅 / 仓库 / 交易行 / HUD 编辑器 / 按键设置是玩家入口，不需要 OP。
- **测试走纯逻辑 + 假玩家**：`TerminalAccessTests.requiresOpTwo` 断言 `REQUIRED_PERMISSION == 2` 且 `allowed(0/1) == false`、`allowed(2/4) == true`；`fakePlayerDenied` 用 `FakePlayerFactory.getMinecraft(...)`（无连接，`getPermissionLevel() == 0`）断言 `requestOpen` 返回 false 且不抛。两例都只碰纯逻辑，不需要真连接；结构模板 `terminalaccesstests.empty.snbt` 两处都要放（否则 `runGameTestServer` 启动即崩）。
- **回归风险**：`OpenScreenPacket.SCREEN_TERMINAL = 4`（原来只有 0–3），客户端老版本收到 4 会走 default 分支不打开——`PROTOCOL` 仍 `dn6`，服务端与客户端必须同版本（既定约束）。


## 3zh. B12-A 删除子弹分级与弹甲系统关键结论（当前可用，2026-12-06）

- **用户 m14724 原话**：「砍掉 子弹分级与弹甲 系统，我们不需要了，别人实现的更好，重构UI设计 @C:\CodeSpace\TEMP\tacz_armory_ui_report.md 并且思考modularui是不是必要的，后续会不会阻碍我们发展」。拍板 m14772 第 1 问选「**全部删除，伤害交回 TACZ**」，并明确接受代价：**未装 TACZ 时弹甲不再有任何效果，护甲退回原版数值**。
- **删干净了 9,594 行 / 37 个类 / 5 个包**：`bullet/` 14 文件（`BulletConfig` / `MagazineConfig` / `BulletItemCatalog` / `BulletTier` / `BulletMath` / `BulletAmmoNbt` / `BulletAmmoEntry` / `AmmoPlan` / `BulletReloadQueue` / `BulletService` / `BulletTaczAccess` / `BulletTaczInternal` / `BulletText` / `BulletCreativeTab`）、`ballistic/` 6 文件（`AmmoTier` / `ArmorTier` / `BallisticArmorNbt` / `BallisticConfig` / `BallisticService` / `BallisticTooltipHandler`）、`compat/tacz/` 3 文件（`TaczBridge` / `TaczBulletEvents` / `TaczBulletSync`）+ `compat/TaczRuntime`、`client/bullet/` 2 文件、`BulletLevelHudOverlay` / `BulletLevelWheelScreen` / `BulletCommand`（443 行）、5 个子弹网络包、`BulletTests`（26 例）/ `BallisticTests`（9 例）与两份 `.empty.snbt`。
- **★ 为什么能整包删而不用留兼容层**：`compat/tacz/` 三个类的 29 个 public static 方法（`gunOrNull` / `isAmmo` / `tierAmmoId` / `tierOf` / `magazineCapacity` / `applyReloadResult` …）**没有一个被分级弹药之外的代码调用**——删前逐个 grep 过。`TaczRuntime.bulletTakesOverDamage()` 唯一调用点是 `BallisticService`，一起删。
- **★ 三处连锁，少改一处就红**：
  ① **世界规则 17 位 → 15 位**。`BALLISTIC` / `BULLET` 两位删除后 `MANUFACTURE` 的 `ordinal()` 从 16 变成 **14**、位图从 `1L << 16` 变成 **`1L << 14` = 16384**，`CONTAINER` 落到 `values()[13]`。`B6WorldWiringTests.manufactureIsSeventeenthBit` 改名 `manufactureIsLastBit` 并按新序重写五条断言。**位序契约只在同版本内有效**——0.6.0 未发布所以可以删中间位，一旦发布过就只能在末尾追加。
  ② **配置页 18 → 16**。`CfgSchemas.pageIds()` 去掉 `ballistic` / `magazines`；`ConfigPaths.Module` 去掉 `BALLISTIC`（14 → 13 项，`ConfigPathTests` 的硬断言同步）；`CfgSchemaProvider.defaultFor` / `reloadFor` 两个 case 删除；`ClientConfigCommand` 页名单同步。**首跑就是这条抓红的**：`b7configschematests.everypagehasschema failed! B7 应有 18 个配置页，实际 16`。
  ③ **语言键 1511 → 1455**。成对删 56 键。其中 `gui.dn.tool.feature.ballistic` / `.bullet` 是 `gui.dn.tool.feature.<WorldFeature.id()>` 动态拼出来的键——枚举项删掉后不再被查，所以能安全删；判定用 `build/b12a-langscan.py` 逐键 grep，结论 **LIVE 0 / DEAD 56**。
- **★ `check-javac.py` 有一个会骗人的假阴性（第二次踩，第一次在 B12-A 之前的删包轮）**：脚本的 classpath 含 `build/classes/java/main`（上一次编译产物，注释写「避免全量重编译」）。删掉源文件后旧 `.class` 还在 → 引用方照样解析 → **`EXIT=0` 是假的**。删完源文件必须 `rm -rf build/classes/java/main` 再跑：第一次报 `FILES=498 EXIT=0 ERRORS=0`，清掉陈旧 class 后立刻 `EXIT=1` + 60 行错误。
- **★ Web 编辑器的删除顺序**：**先按 1-based 闭区间从后往前删行，再做字符串替换**。反过来做时带尾随 `\n` 的 `text.replace` 会把两行合并、总行数变少，之后按原行号删就删错位置（第一版删到了 `cfgSchemaBullets` 中间，产生语法错误）。删的 5 段：nav 项 1 行 / `<section id="sec-cfgballistic">` 面板 17 行 / 页签说明 1 行 / `DN_TIPS` 里 5 行 / 整段 JS 142 行；再做 10 处字符串替换（`TABS` / `cfgOnTab` / `cfgSchemaFor` / 模块表 / `cfgRefresh` / `cfgReopen` / `cfgSave` / `cfgRenderForm` / 世界功能列表两行 / 三处注释），最后手工清一行残留 HTML 注释。
- **★ 补丁脚本必须按文件累积**：第一版每个补丁各自读一次原文件，同文件多条补丁时后一条覆盖前一条（`DeltaNexus.java` 与 `PacketHandler.java` 只剩最后一条生效）。修法：`by_file: dict[str, str]` 累积 + 命中 0 次且 `new in text` 时视为已应用跳过（幂等）。回退用 `git checkout -- <file>` 再重跑。
- **依赖侧同步清理**：`build.gradle` 删 `compileOnly files(tacz_jar_path)`、`gradle.properties` 删 `tacz_jar_path`、`mods.toml` 删整个 `[[dependencies.${mod_id}]] modId="tacz"` 块（`mandatory=false`）；`libs/tacz-1.20.1-1.1.8-hotfix.jar` 文件本身保留但不再被引用。**注意测试客户端装的是 TACZ 1.2.0、而编译用的是 1.1.8-hotfix**——删掉编译期依赖后这个版本差不再有影响。
- **回归风险**：① 未装 TACZ 的服务器上，护甲退回原版数值、没有分级穿透，这是**用户明确接受的**（拍板 m14772）；② 老存档里带 `dn.BulletTier` / `dn.MagLevels` / `dn.ArmorTier` 的 NBT 不会报错，只是没人读了；③ `config/deltanexus/ballistic/` 目录已 `rm -rf`，老配置留着也无害（不再被读）。

## 3zi. B12-B 移除 ModularUI + 设计令牌 + 五个原生配置界面关键结论（当前可用，2026-12-06）

- **用户 m14724 原话**：「砍掉 子弹分级与弹甲 系统，我们不需要了，别人实现的更好，重构UI设计 @C:\CodeSpace\TEMP\tacz_armory_ui_report.md 并且思考modularui是不是必要的，后续会不会阻碍我们发展」。拍板 m14772 第 2 问选「**先立设计系统 + 重做四个高频界面**」，第 3 问选「**移除，自己写 schema 渲染器**」。
- **★ 判断 ModularUI 该不该留的三条证据**（不是拍脑袋）：
  ① **Modrinth API 实测**（`https://api.modrinth.com/v2/project/modularui/version?game_versions=["1.20.1"]`）：该库 `project_id` `Ecvd12QC`、作者 brachy、LGPL-3.0-only，**只支持 `1.12.2` / `1.20.1` / `1.7.10` 三个 MC 版本**，1.20.1 的版本序列到 **3.3.1（2026-06-29 release，下载 582）** 为止，**没有 1.21.x、也没有 NeoForge 构建**。我们一旦升大版本，16 个配置页全部卡住。
  ② **schema 层本来就在库外面**：`config/schema/` 9 文件 3,660 行零 `brachy.*` 依赖，库只承担「把 `CfgField` 画成控件」这一段，这层自己写 1,000 行就够。
  ③ 它是 `mods.toml` 里 `mandatory=true` 的**必需前置**，玩家为了改配置要多装 2.38 MB 的 mod，缺库或版本低于 3.3 直接启动失败。
- **删了什么**：`client/modularui/` 8 文件 3,509 行（`LootConfigScreen` 1058 / `GenericConfigScreen` 841 / `DoorConfigScreen` 574 / `DnModularTheme` 325 / `DfsWorkbenchConfigScreen` 258 / `ModularUIRuntime` 190 / `WorldRuleConfigScreen` 179 / `ModularUIBridge` 84）+ `mods.toml` 的依赖块 + `build.gradle` 的 `compileOnly files(modularui_dev_jar_path)` + `gradle.properties` 的 `modularui_dev_jar_path` + `build/check-javac.py` extra 列表里的 dev jar（3 项 → 2 项）+ `ClientSetup` 里整个 `onCommonSetup`（原来只有一行 `enqueueWork(ModularUIRuntime::registerTheme)`）。
- **新增了什么**（8 个类，全部在 `client/gui`）：
  `DnTokens`（设计令牌唯一真源：三级背景 `BG_BASE`/`BG_SURFACE`/`BG_RAISED` + 描边三档 + 单金 `ACCENT = 0xFFE2A94F` + 文字四级 + 语义色五档 + 品质五档 + 开关/槽位/滚动条 + 几何常量 + `scrim`/`withAlpha`/`mix` 三个派生工具）；
  `DnConfigChrome`（五个配置界面共用的 `panel` / `title` / `hint` / `button` / `dangerButton` / `toggle` / `tabs` / `tabHit` / `scrollbar` / `ellipsize` / `text`）；
  `DnConfigScreen`（**1,074 行**，schema 驱动通用渲染器，替 `GenericConfigScreen`：行模型 `Row` + `enableScissor` 滚动区 + 原版 `EditBox` 输入 + 数组/字典增删 + 枚举循环 + 候选值下拉 + 未设置标记 + 空集合分「真的空」与「正在读」）；
  `DnWorldRuleScreen` / `DnLootConfigScreen` / `DnDoorConfigScreen` / `DnDfsWorkbenchScreen`（四个专用页）；
  `DnTokenTests`（8 例不变量断言）。
- **★ 两套主题合流**：`DnUiTheme` 与 `DnPanelTheme` 的常量全部改成 `DnTokens` 别名。以前两套同语义不同值（主文本 `0xF0F2F8` vs `0xE0E6F0`；`DnUiTheme.HOVER_BORDER = 0xFFE3B653` 是金，而 `DnPanelTheme.ACCENT = 0xFF66CCFF` 是**青蓝**）——`DnPanelTheme.ACCENT` 现在是金色，`DnTokenTests.accentColorsConverged` 把这条钉死。**保留 `DnUiTheme` 这个类名而不直接删**：它还承载 25 个绘制方法（`drawPanelShell` / `drawSectionLabel` / `drawSlotFrame` / `drawRaritySlot` …），把「怎么画」和「用什么色」拆开会让 25 个界面同时改 import 与前缀、收益为零。
- **★ `DnTokens` 的三条不变量都由 GameTest 守**（`DnTokenTests`，8 例）：
  ① **开关填充 ≠ 边框**（AGENTS §3 第 15 条 W18 事故：填充 = 边框会让 16 行开关连成一片黄、数不清开了几个）；
  ② **语义色两两互异** + **品质最高档不与危险色撞**（参考报告 §6 第 8 条点名 tacz_armory 的最高品质红 `#FFD99894` 与危险红 `#FFD43B46` 撞色，我们刻意把 `QUALITY_LEGENDARY` 定成橙金 `0xFFE8A15C`）；
  ③ **对比度**：`TEXT_PRIMARY` 对三档底色 ≥ 7:1（AAA）、`TEXT_SECONDARY` / `TEXT_MUTED` / `TEXT_FAINT` ≥ 4.5:1（AA）。**第一版 `TEXT_FAINT = 0x6E747C` 实测只有 3.80/4.09/3.49 → 不合格，改成 `0x8A8A90` 后 5.22/5.50/4.80 全过**——「弱」是层次，不是可读性的豁免。
- **★ GameTest 新踩的坑（值得单独记）**：`DnTokenTests.worldScrimUsesTokenAlpha` 首跑红，报 **`Attempted to load class net/minecraft/client/player/LocalPlayer for invalid dist DEDICATED_SERVER`**。原因是它调了 `DnUiTheme.worldColor(...)`——`DnUiTheme` 是纯客户端类（`import LocalPlayer` / `GuiGraphics` / `Minecraft`），**在 `runGameTestServer` 里真正调用任何客户端类的方法都会被 `RuntimeDistCleaner` 拦下**。同文件里那些「别名一致性」断言之所以没事，是因为 **`static final int` 常量在编译期就被内联成字面量、根本不触发类加载**——而方法调用会。修法：断言对象换成真源 `DnTokens.scrim(...)`。**通用规则：GameTest 里只能引用客户端类的 `static final` 常量，不能调用它的方法；要测逻辑就把逻辑搬到无 MC 依赖的类里（这正是 `DnTokens` 存在的意义之一）。**
- **页面归属没有变**：`worldrules` / `loot` / `dfs` 在 `CfgSchemas.pageIds()` 里也有同名 schema 页——**专用页与通用页是两套入口**，专用页负责它们独有的交互（世界规则页的乐观更新、战利品页的整棵条目树、门禁页的「瞄准门登记」、DFS 页的「恢复原版」），通用页负责剩下 12 页 + 专用页没覆盖的字段。`door` 页**不在 schema 里**（`CfgSchemas` 零 `door` 命中），它一直走 `C2SDoorEditPacket`。
- **回归风险**：① `msg.dn.config.modularui_missing` 已删，`I18nTests.W16_CONFIG_KEYS` 同步换成 `gui.dn.cfg.on` / `.off` / `msg.dn.config.world.set`；② `WorldRuleTests.worldrule_config_ui_degrades_without_modularui` 删掉，换成 `worldrule_ui_groups_are_disjoint_and_complete`（断言三组并集 = 全集，且把「`BOTH.includes()` 对任何功能为真」写进用例里防止有人「顺手修好」让它失去意义）；③ **测试客户端的 `mods/modularui-mc1.20.1-3.3.1.jar` 可以删了**，留着也不会被加载。


## 3zj. B12-C 四个高频界面按设计令牌重画关键结论（当前可用，2026-12-06）

> 用户 m16874 只说「B12-C」，即 B12-B 汇报里点明的下一批：战局大厅 / 队伍 / 终端 / 战备四个高频界面按 `DnTokens` 新语言重画。**这一批没有新增任何功能**，全部是绘制层收敛。

- **★ 核心成果是「四个界面共用一套 chrome」，不是「换了四个颜色」**。`DnConfigChrome` 从 261 行扩到 333 行，新增两个公共常量 + 四个方法：
  - `HEADER_BAR_H = 24`——面板顶部标题带高度。改前四个界面分别是 `TerminalScreen` 自绘 `HEADER_H = 26`、`PartyScreen` `HEADER_H = 26`、`MatchLobbyScreen` 用 `drawPanelShell` 内建的 24（但分隔线手画在 `panelY + 21`）、`LoadoutScreen` 手画在 `y + 18`——同一屏里能出现四种标题带高度。
  - `SECTION_H = 14`——面板内分组标题行高。
  - `headerBar(gg, x, y, w, h)`——`BG_HEADER` 底 + 底部 1px `BORDER_FAINT`。
  - `titleInBar(gg, font, x, y, w, h, text)`——左侧 2px `ACCENT` 竖条 + 金色标题，返回文字右边界（右端还要放状态字时用它算起点）。
  - `listRow(gg, x, y, w, h, hovered, selected)`——**★ 刻意不描整圈边框**：一列十几行每行描一圈会变成表格栅格，比内容本身更抢眼（tacz_armory 报告 §6 点名的「面板套面板」）。选中 = `ACCENT_DIM` 底 + 左侧 2px `ACCENT` 竖条；悬停 = `BG_RAISED_HOVER`；常态 = `BG_RAISED`；底部只留 1px `BORDER_FAINT` 发丝线。
  - `sectionHeader(gg, font, x, y, w, text)`——左侧 2px 金色短竖条 + `TEXT_SECONDARY` 文字 + 右侧发丝线填满剩余宽度，返回 `y + SECTION_H`。
- **★ 删掉三处各自为政的颜色体系**（全部换 `DnTokens`）：
  - `TerminalScreen`：`BACKDROP = 0x99101014` → `SCRIM`、`BTN_BG = 0xFF1B222B` → `BG_RAISED`、`BTN_BG_HOVER = 0xFF2A3644` → `BG_RAISED_HOVER`、`BTN_EDGE = 0xFF3C4A57` → `BORDER`。
  - `PartyScreen`：`ROW_BG = 0xFF1B222B` / `ROW_BG_HOVER = 0xFF2A3644` / `ROW_EDGE = 0xFF3C4A57` 同上，**外加 `ROW_BG_SELECTED = 0xFF2E4A2E`（深绿）**——这是全模组唯一一处绿，绿在色相上离危险红比离强调金更远，选中态反而不醒目。现在选中走 `listRow` 的「暗金底 + 左金条」。
  - `LoadoutScreen`：`PANEL_SOLID = 0xF00E1017`（已删，面板底改走 `DnConfigChrome.panel`）、装备区底 `0xFF12151E` → `BG_SURFACE`、弹窗压暗 `0xA0000000` → `withAlpha(BG_BASE, 0xA0)`。
- **★ 顺带修掉一个静默死按钮**：`TerminalScreen` 的「弹匣」入口 `items.add(page("magazines"))`——`magazines` 在 B12-A 已经从 `CfgSchemas.pageIds()`（现 16 页）与 `ClientConfigCommand.PAGE_IDS`（16 项）一起删掉，但入口清单漏删 → 点它会被 `openGenericPage` 的页名校验静默拒绝，玩家看到「按了没反应」。**教训：删配置页时要同时搜 `pageIds()` / `PAGE_IDS` / `TerminalScreen` 入口清单三处，前两处是断言、第三处是按钮，漏掉第三处不会编译报错也不会测试红。**
- **★ 新增守卫脚本 `build/check-ui-tokens.py`**（三条判据）：① 12 个已迁移文件代码里禁止 8 位 ARGB 字面量与负数色值（**先剥注释再判**，注释里提旧色值不算违规）；② 全目录字面量总数 **83** 为基线、只减不增；③ `DnTokens.java` 豁免（35 处，它就是真源）。**它第一次跑就抓到三处真违规**：`DnUiTheme.drawPanel` 里的 `0x18FFFFFF`（→ `HIGHLIGHT`）与两个负数色值 `-15263459` / `-12631220`（→ `BORDER_FAINT` / `BORDER_STRONG`）、`DnLootConfigScreen` 弹窗压暗 `0xB0060910`（→ `withAlpha(BG_BASE, 0xB0)`）。**为什么必须有这个守卫**：tacz_armory 报告 §6 第 1 条——它的 7 套主题类里 14 个色值跨类重复、金色在 6 处各写一遍、338 个硬编码 ARGB 散落 1,967 处；只靠「大家记得用 token」是守不住的，改配色时一定会有人顺手写个字面量。
- **★ 还没重画的界面允许暂时留着字面量**（这是「只减不增」基线的意义）：`WarehouseScreen` 25 处、`WorkbenchScreen` 17、`ExtractListScreen` 7、`TutorialScreen` 6、`TradeScreen` 6、`ToolSelectScreen` 5、`ManufactureScreen` 5、`CfgFilePickerScreen` 4、`DnFeedbackPass` 3、`ExtractMarkerOverlay` 2、`SpecialOpsScreen` / `SafeLockScreen` / `SafeBoxOverlay` / `ComputerDecryptScreen` 各 1。**下一批（若要做）就照 B12-C 的路径：先给文件加进 `MIGRATED` 清单，再改到零命中。**
- **★ `MatchLobbyScreen` 的两处可见改动**：① 选中行从「标题条底色 + 整圈金框」改成「暗金底 + 左侧 2px 金条」——原来一列六行里只要选中一行，那圈金框比内容还抢眼；② 列表列偏移收进常量（`COL_TEXT = 8` / `COL_NAME_W = 116` / `COL_TEAM = 130` / `COL_TEAM_W = 54` / `COL_SELF = 188` / `COL_STATUS = 250` / `COL_PLAYERS = 322` / `COL_TIME_INSET = 8`），原来 `rowX + 128` / `rowX + 186` / `rowX + 248` / `rowX + 320` 散在 `renderRow` 里，挪一列要改四处。
- **★ `PartyScreen` 踩到一个语言键坑**：`gui.dn.party.members` 与 `gui.dn.party.pending` **没有 `%s` 占位符**（zh_cn 实测：`members` = 「成员」、`pending` = 「待审批」）。写成 `Component.translatable(KEY_MEMBERS, size, maxSize)` 时参数会被原版**静默丢弃**，界面上只剩「成员」两个字、人数消失——不报错、不警告。改成 `.append("  " + size + "/" + maxSize)`。**通用规则：给 `Component.translatable(key, args...)` 传参数前，先确认那个键的文案里真的有占位符。**
- **★ `LoadoutScreen` 的坐标系契约没动**（B11-5c 定的三条，改绘制时逐条对照）：`renderLabels` 由 `AbstractContainerScreen.render` 在 `pushPose + translate(leftPos, topPos)` **之内**调用，写面板相对坐标；`super.render(...)` **之后**自己调的 `renderBottomButtons` / `renderConfirm` 已出 translate，**必须**自己加 `leftPos/topPos`；鼠标坐标先除 `uiScale` 得逻辑坐标（必须原样传给 `super`），再减 `leftPos/topPos` 才是面板坐标。**本轮 `renderLabels` 里新增的 `hx = mouseX - leftPos` / `hy = mouseY - topPos` 就是第三条的落地**——原来分类行与商品列表没有悬停反馈，因为拿不到面板坐标。
- **验证**：`rm -rf build/classes/java/main && python build/check-javac.py` → `FILES=493 EXIT=0 ERRORS=0 WARNINGS=0`（**纯重画、无类增删**）/ `mc_gradle runGameTestServer` → `All 483 required tests passed :)`（用例数与 B12-B 相同——本批没碰服务端逻辑）/ `python build/check-ui-tokens.py` → `UI TOKEN CHECK: PASS`（83 = 基线）/ jar **4,044,947 B / 1534 条目**（比 B12-B 多 800 B，类数条目数都不变）/ 语言键仍 1457-1457（**本批未增删文案**）/ 注册项仍 87 / 协议仍 `dn6`。
- **回归风险**：① 四个界面的按钮命中区与绘制仍同源（`DnConfigChrome.inRect`），但 `TerminalScreen` 的 `BTN_W` 90 → 92、`BTN_H` 16 → 18、`GAP` 4 → 5 让面板变宽了 8px、变高了若干——**如果玩家在 320×240 这种极小窗口下打开终端，面板可能超出屏幕**（`panelY()` 有 `Math.max(2, ...)` 兜底，但横向没有）；② `PartyScreen` 的 `bottomBtnW()` / `bottomBtnX()` / `pendingApproveX()` 三个方法是新抽的「绘制与命中共用」，改按钮宽度只需改一处；③ `LoadoutScreen` 的弹窗内容 y 全部下移了 4px（`+26 → +30` / `+40 → +44` / `+52 → +56` / `+66 → +70`），因为标题带从手画的 18px 变成 `HEADER_BAR_H = 24`。

## 3zk. B12-D 界面颜色全部收进 DnTokens + 修掉文字重影关键结论（当前可用，2026-12-06）

> 用户 m17177 原话「很好，没有太大问题，但是有时候有一些字看起来像2层字叠起来，继续改其他的」——前一句是一个真 bug，后一句是 B12-C 汇报里点明「还没迁移的 10 个界面」的收尾。**这一批没有新增任何功能**，全部是绘制层与颜色常量的收敛。

- **★ 重影的根因：同一段字被画了两遍**。`DnUiTheme.drawStringWithShadow(gg, font, String text, int x, int y, int color)` 原实现是 `gg.drawString(font, text, x + 1, y + 1, TEXT_SHADOW, false)` 再 `gg.drawString(font, text, x, y, color, false)`——阴影色是**不透明**近黑 `TEXT_SHADOW = 0xFF0A0B0E`。拉丁字母笔画细，错开 1px 还能读成阴影；中文笔画密（「战」「撤」「膛」这类字），同一笔被撑粗一倍，视觉上就是两层字。全仓有 **70 处**调用它（`DnConfigScreen.java` 一个文件 14 处：`:511` / `:543` / `:545` / `:547` / `:550` / `:555` / `:583` / `:607` / `:630` / `:640` / `:651` / `:681` / `:696`）。
- **★ 修法：改用原版 `Font` 自带的投影**——`gg.drawString(font, text, x, y, color, true)`。它按 **25% 亮度**重绘到 `(x+1, y+1)`，**只画字形最右列与最下行**（不是整段重绘），笔画不变粗；阴影色由 `color & 0xFCFCFC >> 2` 派生，所以深浅色文字自动得到相称的影，不再需要一个固定的 `TEXT_SHADOW`。`Component` 重载委托 String 重载，未改。**这就是为什么修一个方法就够**——70 处调用点全部自动受益，不用逐个改。
- **★ `TEXT_SHADOW` 没有删**：它仍被 `DnUiTheme.drawMiniIndicator` 当 3×3 影块用（那不是文字投影，是画一个暗角小方块）。`DnTokens.TEXT_SHADOW = 0xFF0A0B0E` 保留，只是不再参与文字渲染。
- **★ 全仓只有这一处手写双绘投影**：`grep "x + 1, y + 1"` 只命中 `gg.fill` 的矩形偏移与 `DnUiTheme` 的新实现本身。**如果以后有人再写「先画一遍暗色再画一遍亮色」，那就是把这条 bug 又请回来。**
- **★ 「继续改其他的」= 把剩余 15 个界面的颜色字面量全部清零，共 88 处**（全部换 `DnTokens`）：
  - `WarehouseScreen` **25 处**（出售按钮四态渐变 8 值 → `DANGER` / `mix(DANGER, BG_BASE, 64)` / `mix(DANGER, BG_BASE, 128)` / `BG_RAISED` / `BG_RAISED_HOVER` / `BG_SURFACE`；三处选中金底 `0x55FFD700` → `withAlpha(ACCENT, 0x55)`；五处金框 `0xFFFFD700` → `ACCENT`；三处绿框 `0x806BD47A` → `withAlpha(SUCCESS, 0x80)`；两处角标字 `0xFFFFF0A0` → `ACCENT_BRIGHT`）。
  - `WorkbenchScreen` **17 处 8 位 + 18 处 6 位**（进度条槽底/边/三档 → `SLOT_BG` / `BORDER_STRONG` / `SUCCESS` / `WARN` / `DANGER`；三列标题橙 `0xFFAA00` → `ACCENT`；选中行 `0x66FF8800` / `0x33222222` → `ACCENT_DIM` / `HIGHLIGHT`；选中字 `0xFFAA33` / `0xFFFFFF` → `ACCENT_BRIGHT` / `TEXT_PRIMARY`；信息蓝 `0x88AAFF` → `INFO`；提示灰 `0x666666` → `TEXT_FAINT`；面板底 `0xCC14151C` + 四边 `0xFF3A3A4A` → `withAlpha(BG_BASE, 0xCC)` + `BORDER`）。★ **「xN」两处完全相同**，脚本改成 `(old, new, 2)` 三元组指定期望命中数，否则「断言恰好命中 1 次」会直接失败。
  - `ExtractListScreen` 7 / `TradeScreen` 6 / `TutorialScreen` 6 / `ManufactureScreen` 5 / `ToolSelectScreen` 5 / `CfgFilePickerScreen` 4 / `DnFeedbackPass` 3 / `ExtractMarkerOverlay` 2 / `ComputerDecryptScreen` / `SafeBoxOverlay` / `SpecialOpsScreen` 各 1，加上 `points/PointMarkersOverlay` / `hud/HudEditorScreen` / `grid/adapter/GridRenderAdapter`。
- **★ 顺带统一了三处语义冲突**（这才是「换 token」的真正收益——不是颜色变好看，是同一个意思在哪儿都是同一个颜色）：
  - `ExtractListScreen.BTN_BG_MARKED` 与 `PartyScreen.ROW_BG_SELECTED` 都是**深绿 `0xFF2E4A2E`**，而全模组唯一的强调色是金 → 改 `ACCENT_DIM` 底 + 左侧 2px 金条。
  - `TradeScreen` 的选中分类是**纯蓝 `0xFF2563EB`**（全模组最后一处蓝）→ 改 `ACCENT_DIM`。
  - `DnFeedbackPass` 的描边是**青蓝 `0xFF66CCFF`**（W16 时代 `DnPanelTheme.ACCENT` 的遗留）→ 改 `DnTokens.INFO`（它确实是「提示」语义，不是强调）。
  - `TutorialScreen.DOT_DONE` 是**旧金 `0xFFE3B653`**（与 `DnTokens.ACCENT = 0xFFE2A94F` 差 4 个色阶，肉眼几乎看不出但确实是两个色）→ 改 `ACCENT`。
- **★ `build/check-ui-tokens.py` 判据从「基线 83、只减不增」收紧成「零容忍」**：扫 `client/gui/` 全部 **45** 个文件、只豁免 `DnTokens.java`，三条正则任一命中即 FAIL——8 位 ARGB `0x[0-9A-Fa-f]{8}`、**6 位 RGB `0x[0-9A-Fa-f]{6}`（B12-D 新增）**、`fill`/`fillGradient`/`renderOutline`/`drawString`/`drawCenteredString` 参数里的大负数色值；先剥 `//` 与 `/* */` 注释再判。
- **★ 新增 6 位那条是这轮的关键教训**：B12-C 建脚本时只拦 8 位 ARGB，结果 `0xFFAA00`（没写 alpha 的橙）一路漏过去——`WarehouseScreen` / `WorkbenchScreen` / `ManufactureScreen` 里那些「橙标题」「蓝信息」全是 6 位形式。**没写 alpha 不等于不是颜色。** 正则还要加 `(?<![0-9A-Fa-fx])` 前视，否则 `0xFFAA0012` 这种 8 位值会被当成「6 位的 `0xFFAA00` + 尾巴 `12`」重复计数。
- **★ 故意不动的 5 处**（每一处都有理由，不是漏了）：`network/packet/PointMarkersTypes.colorOf(int)` 的六色板（服务端下发的点位语义色：绿/红/蓝/琥珀/灰/金，跨端协议的一部分）、`grid/GridClassConfig.DEFAULT_BG`（默认方块色，属数据不属界面）、`mixin/dfs/DfsHomeMixin.SOLID_BG = 0xFF0E0F19`（必须与 DFS 原生界面同色，否则切过去像闪了一下）、`test/DnTokenTests`（断言里要写期望值）、`DnTokens` 自己（它就是真源）。
- **★ 全树收尾状态**（`src/main/java` 递归、剥注释）：只剩 6 个文件共 **64** 处——`DnTokens` 37 / `test/DnTokenTests` 16 / `network/packet/PointMarkersTypes` 6 / `grid/GridClassConfig` 3 / `test/DnRegressionTests` 1 / `mixin/dfs/DfsHomeMixin` 1。
- **★ 复跑 GameTest 前必须清残留进程**：第一次 `runGameTestServer` 挂到 600s 超时、日志停在上一轮的 17:48——两个残留 `java.exe`（PID 62108 / 61524）占着 `run/` 的 `DirectoryLock`。`taskkill //PID ... //F` + `rm -f run/logs/latest.log` 后复跑 1m 21s 通过。**判据：日志文件的 mtime 不是你刚跑的时间 = 读的是旧日志。**
- **验证**：`rm -rf build/classes/java/main && python build/check-javac.py` → `FILES=493 EXIT=0 ERRORS=0 WARNINGS=0`（**纯颜色替换 + 一个方法体改写，无类增删**）/ `mc_gradle runGameTestServer` → `run/logs/latest.log:206-207` **`All 483 required tests passed :)`**（2026-12-06 21:43:56；用例数与 B12-C 相同——本批没碰服务端逻辑）/ `python build/check-ui-tokens.py` → **`UI TOKEN CHECK: PASS`**（45 个文件、0 处字面量）/ jar **4,045,567 B / 1534 条目**（比 B12-C 只多 620 B，类数与条目数都不变）/ 语言键仍 1457-1457（**本批未增删文案**）/ 注册项仍 87 / 协议仍 `dn6`。
- **回归风险**：① 文字投影从「不透明近黑」变成「按 25% 亮度派生」，**在深色底上看起来会比以前轻**——这是修重影的必然代价，如果用户觉得「字浮起来了」，正确做法是加深底色对比而不是把阴影改回去；② `WarehouseScreen` 的出售按钮渐变从硬编码四态改成 `mix(DANGER, BG_BASE, 64/128)`，视觉上更暗一档（因为 `BG_BASE` 是近黑），这是有意的——它原来比危险色本身还亮，一屏十几个出售按钮像一片警报；③ 所有界面**仍然一帧都没有被眼睛看过**，见 §5。


## 5. 待办 / 已知限制


- **B12-D 的全部改动同样一帧都没被眼睛看过，而且这一批专门改的是「看起来」**：装 jar 后应当看到——① **文字不再有重影**：`/dn config edit bomb` 的标题、字段标签、「队伍出生点 / 进攻方 / 出生点（1 项）」这些中文密集的地方，字应当是**单层**的（对比方法：改前截图里笔画明显比改后粗一圈）；② 深色底上的字会比以前「轻」一点（原版 25% 亮度投影），这是预期；③ 仓库页的出售按钮是暗红而非亮红、选中格是暗金底而非纯黄框；④ 工作台的进度条三档是绿/琥珀/红、三列标题是金色而非橙色；⑤ 交易行的选中分类是暗金而非纯蓝；⑥ 撤离点列表的「已标记」行是暗金底而非深绿底；⑦ 引导教程的完成圆点是金色（与 `ACCENT` 完全同色，改前差 4 个色阶）；⑧ 动作栏提示（`DnFeedbackPass`）的描边是浅蓝（`INFO`）而非青蓝。**若仍看到重影，说明测试客户端没换成新 jar**（旧 jar 里 `drawStringWithShadow` 还是双绘）。

- **B12-C 的四个高频界面同样一帧都没被眼睛看过**（纯绘制层改动，GameTest 覆盖不到任何像素）：装 jar 后应当看到——① **按 P 打开终端**：标题带是暗底 + 左侧 2px 金条，四个分组标题各带一根金色短竖条，按钮是「暗底 + 1px 冷灰描边、悬停变金边」，**列表里没有「弹匣」那一项**；② **按 G 打开队伍**：没有队伍时是队伍列表 + 底部三按钮，有队伍时是成员列表 + 待审批区，**选中行是「暗金底 + 左侧金条」而不是以前的深绿底**；③ **按 M 打开大厅**：六列战局行，自己所在的那一行名字是亮金、选中行左侧有金条，底部六个按钮等宽且都在面板内；④ **行前战备**：面板底不再透出樱花树/草地，标题带与分组标题不叠字，四个装备槽标签在槽位上方，右侧交易面板的分类按钮与商品行有悬停反馈（B11-5c 时它们**没有**悬停反馈，因为拿不到面板坐标）。若终端面板在极小窗口下溢出屏幕，那是 `BTN_W` 90 → 92 的副作用，记下来即可。

- **B12-B 的五个原生配置界面一帧都没被眼睛看过**（用户 m14724 第 3 条）：`DnConfigScreen`（1,074 行通用渲染器）/ `DnWorldRuleScreen` / `DnLootConfigScreen` / `DnDoorConfigScreen` / `DnDfsWorkbenchScreen` 全部只有 `check-javac` 与 GameTest 背书，**没有任何一次真客户端打开过**。验收判据六条：① `/dn config world` 能开、15 个开关三组不重复、点一下立即生效且状态字变；② `/dn config loot` 能选表、能改表级三字段并保存、能进条目页签改条目树并提交；③ `/dn config door` 两页签都能开、瞄准门能登记、卡能存/删/给；④ `/dn config dfs` 四个字段都在、开关点了立即提交、数字改了要点保存；⑤ `/dn config edit raid` 多文件页先弹选文件界面、字段分组与输入框对齐、滚动不穿透、中文标签不出裸键；⑥ **客户端 `mods/` 里删掉 `modularui-mc1.20.1-3.3.1.jar` 之后仍能正常启动**（这是「真的不再需要前置库」的唯一硬证据）。

- **B12-A 删掉子弹分级与弹甲后没有任何一帧真实画面被看过**（纯减法，GameTest 只证明「引用清干净了」）：装 jar 后应当看到——① 按 R 键**不再**有「换弹 / 等级轮盘」的行为（`CYCLE_BULLET` 与 `BULLET_RELOAD` 两个键位已删，键位表里只剩旋转物品）；② HUD 里**没有**子弹等级小框（`HudElement.BULLET_TIER` 已删，`/dn hud toggle` 只剩 `raid_info` / `extract_points` 两项）；③ 世界规则页是 **15 个开关**而不是 17 个；④ 配置编辑器页签是 **16 页**（`ballistic` / `magazines` 两页消失）；⑤ Web 编辑器左侧导航**没有**「弹夹 · 护甲」页；⑥ `/dn bullet` 敲出来是「未知指令」。若 R 键还有换弹动作，说明测试客户端没换成新 jar。

- **P 键终端面板的 OP 2 准入没有真客户端手测**（GameTest 只测纯逻辑与假玩家）：装 jar 后应当看到——① 非 OP 玩家按 P（或裸 `/dn`）**面板不打开**，聊天框出现「三角联结终端需要 OP 等级 2 才能打开」；② OP 2 玩家按 P 正常打开终端；③ 权限不足时**没有**任何「假打开再被踢」的闪烁。若非 OP 玩家能打开，先查服务端有没有换成新 jar（`C2STerminalOpenPacket` 未注册时包会被静默丢弃——表现正是「按了没反应也没提示」）。

- **B11-5e 的两条改动同样没有一帧真实画面被看过**（Mixin 与反射入口都只在真客户端发生，GameTest 覆盖不到）：① 「可进入地区」点进去应当是**我们的战局大厅**（标题「搜打撤大厅」、六列战局行、六个按钮），不是 DFS 的家园界面、不是纯色底、也不是闪一帧再跳；② 战备界面点「保存当前起装」应当先看到状态行变成「保存中…」，然后**自动**回到 DFS 的开始游戏页（`DFGUI_MAIN` 的**第一个页签「开始游戏」**，不是干员页、不是后勤页）。若回到的是干员页，说明 `DfsScreens` 的 `lastSelectedTab = 0` 没生效（可能反射没拿到字段，去看 `logs/latest.log` 有没有 `[DN][DFS兼容] 解析 DFS 开始游戏页入口失败`）。**配置前提**：`config/deltanexus/dfs/dfs_link.json` 里 `raid_enabled` 与 `home_takeover` **都必须是 `true`**（接管默认开，但如果之前手动关过战局开关，`homeTakeoverActive()` 会返回 false、整个接管不生效——这是设计如此，不是 bug）。
- **B11-5d 的崩服修复本身没有自动化测试覆盖**（Mixin 的 APPLY 阶段只在真客户端发生）：唯一的验证是「客户端能起来、进 DFS 开始游戏页不崩」。验收判据：① 进 DFS 开始游戏页（`DFGUI_MAIN`）不再崩溃；② 「禁用可进入地区」开着时点「无目标」卡片，**进不去** `HomeScreen`（`DfsStartGameMixin` 拦入口）；③ 万一真进到了 `HomeScreen`，`DfsHomeMixin` 会把控件全清空 + 只画纯色底（或禁用提示两行字）；④ 「禁用可进入地区」关掉后 `HomeScreen` 一切照常（控件在、能点）。
- **B11-5c 的战备界面改造同样没有一帧真实画面被看过，而且这次改了布局**：① 装备区应当是**一块居中的深色底板**，中间站着玩家模型（随鼠标转头），四个槽两两分列左右（左列头盔/护甲、右列胸挂/背包），标签在槽位上方——如果模型把面板盖住了，说明 `renderPlayerModel` 后面那两行深度清理被删了；② 底部「上次起装 / 保存当前起装 / 关闭」三枚按钮必须**在面板内**（改前是画在屏幕 x≈25、面板从 x≈230 才开始）；购买确认弹窗也必须居中在面板里；③ 「行前战备」标题与「胸挂」分组标题**不能叠字**，「口袋」与「快捷栏」两个标题之间要有明显间距；④ 点某个装备槽应当出现黄色高亮框 + 筛选行变成「只看：头盔」，再点一次取消；⑤ **`config/deltanexus/grid/gear.json` 出厂是空对象 `{}`**，所以「点胸挂槽过滤」此刻必然筛出空表——这不是 bug，验收前要先往这个文件里登记几件装备，否则这个功能看起来像坏的；⑥ 拖物品进头盔/护甲槽走的是原版 `Slot` 通道，逻辑上应该通但没有实测。
- 服务端/客户端 UI 目视手测未做（无头环境）。**B11 第 5 条补丁的三处同样没有一帧真实画面被看过**：① 「禁用可进入地区」打开后点「无目标」卡片应当**进不去**（`DfsStartGameMixin` 拦入口），已经停在该界面时应当只剩一块纯色底（`DfsHomeMixin` 的 render 注入）——**两处注入都挂 `require = 0`，失败时静默不生效**，判断法：开关开着、卡片点着、界面还开了 = 拦入口没成；② 两个开关都关时应当是「纯色背景一个字都没有」，只关图1 时应当有「可进入地区已被禁用」两行字；③ DFS 设置界面「三角联结」页签里现在应当有**两条**开关（搜打撤战局 + 禁用可进入地区），不是一条。
- **配置编辑器的新下拉（B11 第三条补全）同样只有 GameTest 覆盖，没有一帧真实画面被看过**：`dimension` / `extract_points` / `team_extract_points` / `spawner_world` / `raid_id` 这几类字段应当渲染成**下拉按钮**而不是输入框；点开应当列出候选（维度 id 形如 `minecraft:overworld`、撤离点 id 是 `points.json` 里现存的 key）；选中后保存应当真的写进文件。**判据：如果还是输入框，说明服务端没把 `suggest` 挂上（`C2SCfgRequestPacket` 的 `CfgSuggests.apply`）或客户端没走 `suggestField` 分支**。另需目视：当前值不在候选里时按钮显示原值、**不会被悄悄改成候选第一项**。
- **B11 第 5 条的两处联动同样没有一帧真实画面被看过**：① DFS 设置界面里那个「三角联结」页签（`DfsLinkBridge.register()` 是否真的被 `SettingsScreen.init` 枚举到、页签名 `mod.deltanexus` 是否真的显示成「三角联结」、`BOOLEAN` 类型的条目是否真的渲染成开关而不是输入框）——这条链路只有「`register()` 返回 true」这一个自动断言，**页签真的出现与否只能目视**；② DFS 开始游戏页的「行前战备」绿按钮点击后是否真的打开战备界面（`DfsStartGameMixin` 的 `require = 0` 意味着注入失败时**静默不生效**，玩家点按钮会毫无反应且日志无报错）。
- **B11c 的 `LoadoutScreen`（左装备区 / 右交易面板 / 购买确认浮层 / 底部三按钮）尤其需要——它是本项目第一个「自绘内容 + 真实容器槽位混排」的界面，槽位坐标与面板几何一旦错位，玩家会看到「物品画在格子外面」或「点不到格子」，而这两种都不会有任何报错**。`LoadoutMenu` 的槽位坐标由 `RIG_X` / `BACKPACK_X` / `GEAR_TOP` / `playerTop` 逐层算出，`panelWidth` / `panelHeight` 必须与 `LoadoutScreen.init()` 里的 `leftW` / `panelH` 严格一致；`uiScale` 缩放路径下 `mouseClicked` 要 `/ uiScale` 才能命中——这三处都没有任何自动验证能覆盖。
- **B11a 的 `PartyScreen`（按 G 打开）与 B11b 改过的大厅六按钮 / 六列行布局 / 阻塞原因 tooltip 同样只有代码与纯逻辑单测，没有任何一帧真实画面被看过**——建队 / 申请 / 审批 / 转让队长 / 解散 / 整队加入 / 队长开始这七条链路的服务端逻辑有测试兜底，但按钮位置、长用户名截断、待审批区在 8 人满员时的滚动、以及「队太大」这种短标签在 56px 里会不会被截成半个字，都只能目视确认。
- **B11 第 6 条的撤离点范围框 / 标记图标 / V 键列表都只有代码与单测，没有任何一帧真实画面被看过**——`AFTER_TRANSLUCENT_BLOCKS` 那个「零报错但永远不显示」的坑就是这么漏过去的，下次有人能开客户端时**第一件事就是进对局目视确认这三样**。
- `PuzzleContainerBlockEntity` / `PuzzleContainerMenu` / `client/container/PuzzleContainerScreen` **W19 已整体删除**；`PuzzleSessionService` 只剩绑定容器一条路径（`openForLoot` / `solveForLoot`）。
- **C 批剩两项未做**：Web 页合并、移动端布局。（命令树压缩已在 **B8** 完成：`/dn` 收成 4 个顶层，`attachAdminMirror` 用 `redirect` 镜像 29 个子指令；旧路径保留可敲但不进 help。）
- **B4 出生点策略现在有游戏内入口了**（B7）：`/dn config edit raid <id>` 能改 `spawn_strategy` 与出生点列表；`/dn raid edit` 的 `field` 段**仍是 `word()` 无 Tab 补全**（B7 未动指令树，那批归后面）。
- **B5 撤离点自带坐标现在有游戏内入口了**（B7）：`/dn config edit extract` 能改 `requirement.levers.points`（每个点位的 name / x / y / z / radius / enabled）。`/dn spawner` 仍只有运行入口（list/info/run/dry-run/log），配置编辑仍走 Web + 标记棒。
- **B3 战局内禁用权限现在有游戏内入口了**（B7）：`/dn config edit matchglobal` 的 `match_permissions` 九位是三态下拉（`inherit` / `allow` / `deny`），`/dn config edit raid <id>` 的 `match_permissions` 是战局级覆盖。指令树（`/dn perm match` / `/dn raid perm <id>`）保留。
- 游戏内配置页现有**四页专用 + 一页通用**：`/dn config world`（世界规则 **17** 开关，B6 加 `manufacture`）、`/dn config loot`（两页签：「表级字段」容器标题 / 搜空冷却 / 全服共享，「掉落条目」整棵条目树增删改 + 整棵写回）、`/dn config door`（B2 门禁：受管门 + 卡定义两页签）、`/dn config dfs`（DFS 改枪台：总开关 + 兑换比 / 最多降低 / 最多提升），以及 **B7 的通用页 `/dn config edit <页> [文件]`**——schema 驱动，覆盖 18 类配置（战局 / 爆破 / 战局全局 / 撤离点 / 战利品 / 世界规则 / 物品价值 / 弹甲 / 弹夹 / 解谜容器 / 交易行 / 网格分类 / 升级树 / 全局 lore / 安全箱限制 / DFS / 物品尺寸 / 工作台），实测覆盖率 **463/463 = 100%**。**四页专用页保留**：它们有通用页做不到的东西（战利品页的整棵条目树编辑、门禁页的发卡按钮、世界规则页的开关初值乐观更新）。**通用页做不到的**：自由结构（`puzzle.containers.<方块>.puzzle`、`world_rules.json` 的 `by_dimension`）只读展示；多文件页（战局 / 爆破）**B10f 起弹独立的选文件界面**（`CfgFilePickerScreen`），不再靠点标题循环；B10g 又修了目录拼错的问题。
- 旧界面（仓库/交易行/背包/特勤处等 20+ 个原版 Screen）**不再迁移到 ModularUI**——用户 m04866「那算了不迁了」拍板取消（决策 `docs/DECISIONS.md` D-48）。原因：ModularUI 的真槽位只能活在 `ModularContainerMenu` 里，而它禁止 Forge `openMenu` 打开、必须走 `UIFactory`，仓库/装备/钥匙包三个带槽位界面迁过去等于重写容器子系统（滚动视口 / 出售模式 / Shift 分组全废）；纯客户端 7 个界面虽可迁，用户选择一并放弃。**配置页仍用 ModularUI，`DnUiTheme`/`DnPanelTheme` 两套自绘主题继续服务仓库等界面。**
- **烟测基线 169 条，但最后一次跑是 2026-11-05 21:56**（`SMOKE pass=169 fail=0`）。**B8 改了指令树（新增 `/dn admin` 镜像、`/dn` 裸指令开终端）之后尚未重跑** ——这条需要重新跑一次才能声称“全绿”。
- **待清理**：`msg.dn.config.loot.edit_selected` 已定义未使用（zh/en 各 1 键）；删除需同步 lang 脚本断言。
- **B1 遗留（用户需知道）**：旧 `deltanexus_loot_links.dat` 不再读取，旧存档里已绑定的非容器方块全部失效，需管理员重绑。
- **W19 遗留**：Web 战利品页仍不暴露 `open_mode`（表级三字段已进 Web，`open_mode` 是方块级、归 B6 的 Web 门禁页）；`/dn loot openmode` 与 `/dn loot reset` 已进 help 与 Tab 补全。
- **W20 遗留**：`LootBinding.markGenerated` 仍零调用点（「只生成一次」机制是死代码，`isGenerated` / `clearGenerated` 只被 `/dn loot info` 与 `unbind` 读用）；`LootCommand.java:276` 有一行排版残留（`throws CommandSyntaxException {        ServerPlayer player = ...` 同一行）。
- **W21 遗留**：`LootService.revealForSearch` 与私有的 `settle` / `grantItem` / `giveOrDrop` 仍保留（旧路径兼容 + 单测用，实际已无生产调用点）；`docs/AUDIT-client-ux.md:79` 的 P2-8（`gui.dn.loot.hint`「0.1 秒不叫长按」）已随 W21 文案改写而失效。
## 6. 验收结论（W19–W22，2026-11-05）

用户 m00001 要求「先勘察、再验收 W19–W22，然后 commit（不推送）」。Lead 逐项复核后结论如下（**无阻断缺陷**）：

| 批次 | 用户反馈 | 结论 | 证据锚点 |
| --- | --- | --- | --- |
| W19 | Web 重启不自动启动 | ✅ 通过 | `web/WebConfig.java:26-28`（`enabled` 字段已整体删除）、`DeltaNexus.java:287-289`（只打提示不启动） |
| W19 | 六类 W1–W18 遗留彻底删除 | ✅ 通过 | 全项目 `LootTrigger`/`PuzzleContainer*`/`ClientLootSearchState`/`LootLinkData` 零活引用；jar 内无同名 class |
| W19 | 容器标题可配置 | ✅ 通过 | `container/LootContainerMenu.java:167` `titleFor(String)`，三级回落不显裸键 |
| W19 | 搜空冷却 + 表级三字段 | ✅ 通过 | `loot/LootConfig.java:56` `VERSION = 4`、`:360` `updateTableFields`、`:408` `updateTableLootList` |
| W19 | openmode 补全（Tab/help/info） | ✅ 通过 | `server/LootCommand.java:164-189`；烟测 169 全绿 |
| W19 | 游戏内第二配置页 | ✅ 代码可用（目视待人工） | `client/gui/DnLootConfigScreen.java`（B12-B 重写）已进 jar；渲染无自动覆盖 |
| W20 | 打开容器为空 | ✅ 通过 | `client/gui/DnContainerScreen.java:123` `if (!containerMode())`（`hasAny()` 门已去掉） |
| W20 | reset 无记录 / 四形态 | ✅ 通过 | `loot/LootSearchService.java:106` `Map<PositionKey, UUID>`、`:900`/`:917`/`:948` 三入口 |
| W21 | 开箱自动逐格揭开 | ✅ 通过 | `LootSearchService.java:158` `beginLoot` → `:414` `tick` → `:450` `revealDue` → `:484` `finish` |
| W21 | 物品留容器 / 单格时长 | ✅ 通过 | `loot/LootItems.java:75` `searchPlaceholder()`；`grid/GridClassConfig.java:63/65/67` |
| W22 | 随机铺格 | ✅ 通过 | `loot/LootService.java:146` `shuffledSlots`（Fisher-Yates） |
| W22 | 搜过可开 / 每人独立 / 不可跳过 | ✅ 通过 | `LootSearchService.java:70/84/90` 三表键含 `playerId`；`LootSearchSession.java:296/305` |
| W22 | 类时长优先级可调 + `/dn class search` | ✅ 通过 | `server/CommandDN.java:658`；`GridClassConfig.searchSecondsOf` 兜底不秒搜 |
| m07096 | 冷却期也能取货 + 串号修复 | ✅ 通过 | `LootSearchService.java:178-182` 门控 `!hasLeftovers`；`:640` `containerIdOf(player, pos)` 坐标优先 |

**W19–W22 验收复跑证据（2026-11-05，历史快照；W23 性能审计后的新值见 §0 与 §7）**：`build/check-javac.log`（`FILES=433 EXIT=0`，22:41）、`build/w13-lang-check.py`（951/951，22:41）、`build/w23-gametest.log:1124` 与 `run/logs/latest.log:230`（`All 395 required tests passed :)`，22:00:07）、`build/w23-build.log`（`BUILD SUCCESSFUL in 2m 9s`，jar 3,706,197 B / 1433 条目，22:06:57）、`build/w14-smoke/smoke.log`（`SMOKE pass=169 fail=0`，21:56:31）。

**验收范围内未做（不阻断 commit）**：界面目视手测（`/dn config world`、`/dn config loot` 双页签与条目树、容器搜索覆盖层、HUD）仍需装新 jar 人工点一次；Web 编辑器人工浏览器回归未做。

## 7. W23 性能审计结论（2026-11-06）

用户 m00521「帮我审计代码并修复，检查潜在性能漏洞」+ m00528「不要向我询问，此次对话，存疑就先记录不管他」。审计台账 `docs/AUDIT-PERF-W23.md`（已修复 / 存疑未改 / 判定误报三类分开记），决策理由 `docs/DECISIONS.md` D-38。

| # | 位置（改后行号） | 问题 | 结论 |
| --- | --- | --- | --- |
| P-1 | `src/main/java/com/deltanexus/system/match/core/MatchManager.java:29/32/38/108-125/128` | `instances()` 每 tick 被 `tickAll`、`MatchEvents`、`ExtractService` 各调一次，每次都重排 + 复制 | ✅ `volatile SNAPSHOT` + 双检锁；`register`/`unregister`/`clear`（`:55`/`:68`/`:173`）失效；诊断探针 `snapshotRebuilds()` |
| P-2 | `src/main/java/com/deltanexus/system/match/raid/RaidDefinition.java:160/201/610` | `allowedExtractPoints(teamId)` 在 `ExtractService.tick` 玩家循环内每次重建去重列表 | ✅ 构造期预计算 `teamAllowedExtractPoints`（`buildTeamAllowed`），未配/null/空白仍返回 `extractPoints` 字段本身 |
| P-3 | `src/main/java/com/deltanexus/system/loot/LootSearchService.java:64/67/423-424/595/1108/1132/1169/1177` | **唯一确证的内存泄漏**：三张容器登记表无界增长（`clearPlayer` 完全不动它们） | ✅ 每 `PRUNE_INTERVAL_TICKS = 600L` 回收闲置登记；`registered <= live + PRUNE_SLACK(256)` 跳过遍历；`unregisterContainer` 补 `POSITION_IDS` 反向清理 |
| P-4 | `src/main/java/com/deltanexus/system/DeltaNexus.java:210-225` | `onServerTick` 重复取 server 4 次、时钟 3 次 | ✅ 提为局部变量，调用顺序与 null 语义逐字不变 |

**存疑未改（只记录，不改）**：Q-1 每格 `playRevealSound`（手感设计）；Q-2 `SEARCHED` 不随登记回收（否则是「开满 N 个箱子就能刷新战利品」的刷金漏洞）；Q-3 `GridLockManager.MONITORS` 锁对象表（无泄漏证据）；Q-4 `tick` 里 `new ArrayList<>(SESSIONS.keySet())`（会话数个位数）；Q-5 `ExtractService` 两个 `HashSet`（`retainAll` 正确性前提，已按 `PROBE_INTERVAL = 10` 节流）；Q-6 `unregisterContainer` 无生产调用点（已由 P-3 覆盖）。

**判定为误报**：`NEW_IN_RENDER`（`MatchHookRunner.java:111` 是指令钩子非渲染）、`BLOCKENTITY_LOOKUP_LOOP` 7 处（全单次事件路径）、`LEVEL_GETBLOCKSTATE` 20 处（无每 tick 调用）、`SYNCHRONIZED` 81 处（Config 懒加载一次性）。

**先红后绿**：红 = 写测试后 `check-javac FILES=433 EXIT=1`，10 条错误全部「找不到符号」且只指向 `containerRegistrySize()` / `isRegisteredContainer(UUID)` / `snapshotRebuilds()`；绿 = `EXIT=0` + 398 全绿 + 打包成功。

**未做（不阻断）**：界面目视手测（无头环境）；集显/客户端渲染性能未测（本轮修复全在服务端逻辑，与显卡无关）。

## 4c. 参考库分析文档（当前可用，只读参考，不影响构建）

`docs/ref-libs/` 6 份第三方插件/模组分析已完成，全部**只读参考**：不改源码、不参与 `check-javac`/GameTest/打包，因此**无状态依赖**，随时可用。

| 文档 | 行数 / 字节 | 覆盖 | 反编译源码 |
| --- | --- | --- | --- |
| `docs/ref-libs/REF-PHATLOOTS.md` | 563 / 57,323 | 战利品表（PhatLoots 语义：表/物品/品质/绑定容器） | `.lib/_extract/_src/phatloots/` |
| `docs/ref-libs/REF-RAIDCORE.md` | 584 / 82,010 | 搜打撤战局核心（arena 配置、队伍、准入、刷兵、结算） | `.lib/_extract/_src/raidcore/` |
| `docs/ref-libs/REF-EXTRACTION.md` | 380 / 53,948 | 撤离点（点位/拉杆/倒计时/条件/队伍专属） | `.lib/_extract/_src/extraction/` |
| `docs/ref-libs/REF-BOMBDEFUSE.md` | 359 / 55,733 | 爆破拆弹（安放点/计时/拆线/结算） | `.lib/_extract/_src/bombdefuse/` |
| `docs/ref-libs/REF-KEYACCESS.md` | 431 / 48,952 | 门禁/钥匙（门锁配对、权限、消耗） | `.lib/_extract/_src/keyaccess/` |
| `docs/ref-libs/REF-EVACHUD.md` | 404 / 33,406 | **撤离点 HUD 渲染与排版 + Forge 1.20.1 接入**（布局常量、状态机、动画、编辑器） | `.lib/_extract/_src/evachud/`（core 50 类）+ `.lib/_extract/_src/evachud-forge-1.20.1/`（7 类） |

**`REF-EVACHUD.md` 的特殊性**：它的 Forge 胶水（`MinecraftHudCanvas` / `EvacHudForgeClient` / `HudEditorScreenBase`）**不在共享 core 里**，而在 `universal.jar` 的 `META-INF/evachud/adapters/<sha256>.payload`（36 个，每个 payload 是个 zip，内含 `.bin` = class）。重看源码需先解 payload 再打包成 jar 交给 CFR——步骤见该文档 §0。

**唯一对 0.6.0 重构有直接结论的**：`REF-EVACHUD.md` §9「可借鉴 / 不建议照搬」+ §10「0.6.0 重构清单（P0 拆层 → P1 动画/文字 → P2 失败反馈/编辑器 → P3 标题条）」。其余 5 份是配置语义与功能边界的参照，**尚未立项**。

