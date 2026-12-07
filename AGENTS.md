# AGENTS.md — DeltaNexus 开发辅助文档

> 核心原则：**少猜多问**；先勘察、再小步验证；每轮只做必要的最小改动并验证。
>
> **重要信息不靠上下文**：当前任务台账在 `docs/PLAN-W18.md`（历史轮次见 `docs/PLAN-W13.md`、`docs/PLAN-W14.md`、`docs/PLAN-W15.md`、`docs/PLAN-W16.md`、`docs/PLAN-W17.md`），构建/验证状态在
> `docs/STATUS.md`，决策记录在 `docs/DECISIONS.md`，架构与历史在 `HANDOVER.md` / `README.md`。
> **0.6.0Beta 到底改了什么**看 `docs/CHANGELOG-0.6.0.md`（按批次总表 + 风险清单 + 用户原话）。接手先读这些。

## 0. 文档索引（docs/）

| 文件 | 内容 |
| --- | --- |
| `docs/PLAN-W13.md` | W13（0.6.0Beta）用户 14 项反馈的逐项方案、分工、验证协议；**W19 段也在这里**（已归档，非当前主线） |
| `docs/STATUS.md` | 构建/测试/打包状态表（哪些结论在什么状态下可用） |
| `docs/DECISIONS.md` | 关键设计决策记录（为什么这样做） |
| `docs/REVIEW-0.6.0.md` | 0.6.0Beta 全面评审（管理/玩家双视角的优化项与待拍板问题，2026-10-21） |
| `docs/PLAN-W14.md` | W14（0.6.0Beta A+B 批）方案、范围、验证结果 |
| `docs/AUDIT-admin-web.md` / `docs/AUDIT-client-ux.md` | W14 双视角审计明细（指令/Web/配置、客户端 UX/i18n） |
| `docs/PLAN-W15.md` | W15（HUD 重做、入口拆分、撤离点队伍规则、Web 拆分与引导、价值区间修复）方案与验证 |
| `docs/PLAN-W16.md` | W16（UI 前置库 ModularUI 接入 + 游戏内世界规则开关页）方案与验证 |
| `docs/PLAN-W17.md` | W17（游戏内配置页配色统一到仓库色系：`dn` ModularUI 主题）方案与验证 |
| `docs/PLAN-W18.md` | W18（ModularUI 转必需前置、勾选框配色事故、参考文档库登记、0.6.0 清单归档）方案与验证 |
| `docs/CHANGELOG-0.6.0.md` | **0.6.0Beta 到底改了什么**：按**批次**（W1–W24、B1–B10g 共 31 段）列的玩家可感知变化总表 + 风险清单 + 用户原话。**历史的唯一总账**（README / HANDOVER / STATUS 都只保留最近几批并指向它） |
| `docs/V0.6-FULL-CHANGES.md` | **0.6.0Beta 全量变更（按功能域）**：与 CHANGELOG 互补——CHANGELOG 按批次时间线，这份按**功能域**（配置基座 / 战局内核 / 外围系统 / 管理侧 / 新增清单 / 改动清单 / 删除清单 / 破坏性风险）。含与 0.5.1Beta 发布提交 `0eec160` 的逐项实测对照。**想知道「某功能现在长什么样、相比 0.5.1Beta 变了什么」看这份** |
| `docs/GUIDE-RAID-CONFIG.md` | **搜打撤完整配置教程**（面向使用者，1400+ 行）：12 个系统的必配/建议/可选分档、逐系统字段详解、从零建「废弃工厂」的完整实操、30 条自检清单、25 行排错表、字段速查附录。**改搜打撤相关配置前先看它** |
| `docs/0.6.0REBUILD-PLAN.md` | **0.6.0 重建计划（需求文档）**：逐条可溯源的现状核对（✅/🔧/❌/⚠ + 文件:行号）+ §5 已拍板决策表 + **§8 批次表（B1–B10g 全部已完成；B11 六条 + B11a + B11b + B11c + B11-5b + B11-5c + B11-5d + B11-5e 全部已完成）**。**开工前必读**，见 §0.6 |
| `docs/LEAD-PROMPT.md` | **Lead 工作规范**：角色边界与做/派阈值、派活七要素与模板、三层验收、状态表八列、skills 路由、上下文纪律。**派活与验收一律按它执行** |
| `docs/ACCEPTANCE-B11.md` | **B11 真机验收清单**（2026-11-19）：六条反馈里所有「只有代码、没被眼睛看过」的界面，按「进什么界面 → 点哪里 → 应该看到什么」排成可照走的流程 + 33 行结果记录表 + 失败取证模板。**开真机验收前先看 §0.1（测试客户端的 jar 必须换成最新构建）** |
| `HANDOVER.md` | 项目架构、模块、配置、指令、测试基线总览 |
| `README.md` | 面向使用者的功能/指令/配置说明 |

## 0.6 主线：0.6.0 重建计划（B1–B10g 全部完成；B11 六条 + B11a + B11b + B11c + 第 5 条补丁 + 战备界面改造 + 崩服修复 + 接管可进入地区全部已完成）

`docs/0.6.0REBUILD-PLAN.md` 是 0.6.0 剩余工作的唯一事实源。它把「原插件有哪些坑、我们现状到哪、还要改什么」逐条对到文件与行号上。

**2026-11-29 小补丁（不在批次表内）**：P 键 / 裸 `/dn` 打开的终端面板改为**服务端判 OP 2**（`server/TerminalService` + `C2STerminalOpenPacket` + `OpenScreenPacket.SCREEN_TERMINAL`），详见 `docs/STATUS.md` §3zg / `docs/DECISIONS.md` D-67。★ 教训：`LocalPlayer.getPermissionLevel()` 在联机服务器恒 0（只有 `IntegratedServer.publishServer` 会写），**任何权限判定都不要放客户端**——单人看着正常、联机全员失效。

**批次纪律（用户 m00441 拍板）**：

| 批次 | 内容 | 状态 |
| --- | --- | --- |
| B1 | 战利品绑定从 SavedData 改为挂在方块实体上的 capability + 绑定容器 `open_mode`（direct/lock/decrypt） | ✅ 已完成（2026-10-31 实现 + 2026-11-01 验收缺陷修复，**2026-11-02 二次验收后接 W19**） |
| **W19** | 用户 m01413 七条反馈（不属于 B1–B6 划分）：Web 不自动启动 / 六类 W1–W18 遗留彻底删除 / 容器标题可配置 / 搜空冷却 / openmode 补齐 / 游戏内第二配置页 `/dn config loot` / Web 文案瘦身 | ✅ 已完成（2026-11-02，待用户验收） |
| B2 | 门禁子系统（坐标表登记的门 + 一次性/耐久/永久卡 + 钥匙包容器物品 + Web 门禁页） | ✅ 已完成（2026-11-08，待用户验收；**Web 门禁页未做，留 B6**；游戏内配置页 `/dn config door` 已按 m08439 补齐） |
| B3 | 战局内禁用权限 9 类（全局默认 + 战局覆盖 + 新权限位 `key_pack_edit`） | ✅ 已完成（2026-11-10，待用户验收；**未做游戏内配置页**，留 B6 骨架批次；Web「战局·全局」页已做） |
| B4 | 出生点三策略（顺序 / 随机 / 同队共用一处） | ✅ 已完成（2026-11-10，待用户验收；**未做游戏内配置页**，留 B6 骨架批次） |
| B5 | 撤离点激活组自带坐标 + 刷兵独立入口 | ✅ 已完成（2026-11-13，待用户验收；刷兵只恢复运行入口 list/info/run/dry-run/log，配置编辑仍走 Web + 标记棒） |
| B6 | 世界规则第 17 位（`manufacture`）+ 11 个没接线的位接线 + 配置 GUI 骨架三件套 + 工具棒按场景重组 + Web 门禁页 | ✅ 已完成（2026-11-16，待用户验收；`MANUFACTURE` 索引 16 + `DnGate` 四层判定 + LORE/GRID/RAID/BOMB/EXTRACT 五位接线 + `ToolGroup` 四组 + Web「门禁」页 + `B6WorldWiringTests` 7 例；顺带删「压暗的格子」提示、反转页签配色） |
| B7 | 游戏内通用配置编辑器（schema 驱动，18 页覆盖率 100%）+ 撤离点配置工具与 HUD 增强 + 指令树按使用场景改造 + ~~自有容器界面迁 ModularUI~~（**用户 m04866 取消**） | ✅ **已完成**（2026-11-16，待用户验收；配置编辑器提交 `dce6289`：`config/schema/` 8 类 + 4 个 Cfg 网络包 + `GenericConfigScreen` + `/dn config edit` + `B7ConfigSchemaTests` 6 例，覆盖率 463/463；撤离点工具+HUD 与指令树改造随 B8 完成；**界面迁移经用户 m04866「那算了不迁了」拍板取消**，决策 D-48） |
| **B10** | 配置编辑器三缺陷修复（`hooks` 静默丢数据 / `spawner_*` schema 缺失 / `rebasePath` 拼错）+ 搜打撤完整配置教程 | ✅ 已完成（2026-11-16，待用户验收；`CfgSchemas.raid()` 的 5 个 `hooks.*` 改 `commandList`、补 7 个缺失字段、`CfgJsonPath.rebasePath` 抽成纯函数修掉所有标量数组取值失效；`docs/GUIDE-RAID-CONFIG.md` 新建；`B7ConfigSchemaTests` 新增 3 例） |
| **B11-5** | DFS 联动（用户 m08885 第 5 条）：`compat/dfs/DfsLinkConfig`（`dfs_link.json` 的 `raid_enabled` 默认 true）+ `compat/dfs/DfsLinkBridge`（**运行期 `Proxy` 实现 DFS 的 `IConfigProvider`，零编译期 import**，给 DFS 设置界面挂「三角联结」页签）+ `compat/dfs/DfsLinkCommand`（`/dn dfs link [raid <bool>]`）+ `mixin/dfs/DfsStartGameMixin`（`INVOKE isPreBattleRepClicked` 之后拦，打开 B11c 战备界面）+ 大厅/加入包接 `raidEnabled` + Web 校验 + `test/DfsLinkTests` 5 例 | ✅ **已完成**（2026-11-19，待用户验收；`FILES=521` / `All 502 required tests passed :)` / jar 4,190,896 B / 语言键 1500-1500 / 注册项仍 91）。**B11 六条至此全部完成**；「背景不透明」经 m11526 拍板先不动 |
| **B11c** | 行前战备（用户 m08885 第 4 条）：`menu/LoadoutMenu`（真 `AbstractContainerMenu`，胸挂 4×3 + 背包 6×4 + 口袋 5 + 快捷栏 9 + 主背包 27）+ `server/LoadoutService`（`open` / `saveCurrent` / `applyLast` / `buyAndEquip` + `Result`）+ `client/gui/LoadoutScreen`（左装备区 / 右交易面板 / 购买确认浮层 / 底部三按钮）+ 4 个战备包 + `PlayerDataImpl.last_loadout` 持久化 + `test/LoadoutTests` 6 例 | ✅ **已完成**（2026-11-19，待用户验收；`FILES=516` / `All 497 required tests passed :)` / jar 4,175,079 B / 语言键 1489-1489 / 注册项 87 → 91） |
| **B11b** | 加入逻辑改造（用户 m08885 第 3 条）：`PartyGate` 纯逻辑门槛（队长 / 全员准备 / 队太小 / 队太大 / 装不装得下）+ `C2SMatchJoinPacket.joinParty` 整队加入（全成功或全回滚）+ `MatchPlayerView.preferredTeamId` 与 `assignTeams()` 偏好段（★ 必须能把人从旧队搬出来）+ `MatchLobbyService.blockReason` 只填全图级原因 + 大厅 5 → 6 按钮与六列行 + `C2SLoadoutOpenPacket` 占位 | ✅ **已完成**（2026-11-19，待用户验收；`FILES=507` / `All 491 required tests passed :)` / jar 4,138,852 B / 语言键 1465-1465 / 注册项 86 → 87） |
| **B11a** | 队伍系统骨架（用户 m08885 第 2 条第一批）：`match/party/Party` + `PartyManager`（会话级、不写盘、与 `MatchManager` 同构）+ 4 个队伍网络包（`C2SPartyActionPacket` / `C2SPartyListQueryPacket` / `S2CPartyStatePacket` / `S2CPartyListPacket`）+ `client/gui/PartyScreen`（按 **G** 打开）+ `ClientPartyState` + `match/global.json` 新增 `party` 组（`max_size` 默认 8 夹 1–64 / `auto_assign_on_join`）+ `MatchLobbyEntry` 11 → 14 字段（`blockReason` / `teamSize` / `teamMaxSize`）+ `PartyTests` 15 例 | ✅ **已完成**（2026-11-19，待用户验收；★ 测试抓出真 bug：队长转让时没把离队的原队长摘掉 → 转让后人数 2；注册项 82 → 86） |
| **B11-5b** | B11 第 5 条补丁 + 配置编辑器补全（用户 m12193 五条反馈）：① 战备闪退（`LoadoutMenu.stillValid` 恒真）；② 撤离点图标换「常规撤离点」；③ `extract_points[1]` 报「未知配置项」（`CfgSchemaProvider.pathMatches` 放开下标段）+ 值域已知字段改下拉（`CfgField.suggest` / `CfgSuggests` / `DropdownWidget`）；④ 解释「自动分队 / 不自动」；⑤ **★ 行前战备点不了的真根因**（`shift = AFTER` 处 `cir.getReturnValue()` 恒 `null`，改自己复算命中区）+ 「禁用图一」管理员开关（`DfsLinkConfig.homeDisabled` + `DfsHomeMixin` 纯色底 + `DfsStartGameMixin` 拦入口 + `/dn dfs link home <bool>`） | ✅ **已完成**（2026-11-19，待用户验收；`FILES=523` / `All 506 required tests passed :)` / jar 4,203,913 B / 1583 → 1584 条目 / 语言键 1506-1506 / 注册项仍 91；决策 D-63）。**★ 三条注入点都挂 `require = 0`，失败时静默不生效——判据见 `docs/STATUS.md` §3zc 与 §5 待办首条** |
| **B12-E** | 配置场景：把配置里的世界空间对象画到世界上（用户 m17407 原话「去学习别人是怎么做配置系统的，改进配置系统，让配置系统更方便，填表单之比写指令好一点点」，方向经 m17518「可是这不还是表单吗？」与 m17561「不只是方块，有时候物品+HUD显示更适合」两次修正）：① **根因不是表单不好用，是「配的时候看不见」**——`extract/points.json` 里一个撤离点是 `min_x..max_z` 六个数，玩家要在脑子里还原成盒子，再判断「会不会圈进出生点」「和隔壁重不重叠」；表单永远回答不了「那块地在哪」；② **`config/scene/ConfigSceneService`**（服务端翻译层，纯函数 `build(player, scene)` 可测）把场景 id 翻成 `WorldObject` + `FieldHint` 两串；`enter` / `refresh` / `forget` 管状态，权限与点位显示共用 `PointMarkerService.hasAccess`（OP 2，不另造一套）；③ **`C2SConfigScenePacket` + `S2CConfigScenePacket`**：上行只有一个场景 id（空串 = 离开），下行 `MAX_OBJECTS = 256` 个对象 + `MAX_FIELDS = 256` 条提示；**几何用「`shape` 一个字节 + 六个通用 `double`」**（`SHAPE_POINT` / `BOX` / `CYLINDER` / `SPHERE`），不做多态 record——以后加球形只要加一个常量；④ **`client/scene/ClientConfigScene` + `ConfigSceneRenderer`**：`Stage.AFTER_PARTICLES` 上画线框（`AFTER_TRANSLUCENT_BLOCKS` 在 1.20.1 **根本不会被每帧派发**），末尾 `endBatch(RenderType.lines())`；圆柱画顶面圆（否则分不清高度往上还是往下）；⑤ **编辑器接线**：`DnConfigScreen` 的 `init` / `applySnapshot` / `onClose` 三处调 `syncScene()`，`extract` / `raid:<id>` / `bomb:<id>` 三页发场景、其余页发空串清屏；点行调 `selectSceneObject(row)`，被选中的行铺暗金底 + 金条。★ **`WorldObject` 的紧凑构造器必须夹住形状越界**——首跑 GameTest 就是这条红的（`unknownshapefallsback` 报「实际 99」）：只在 `decode` 里夹等于假设服务端永不出错，而服务端算出越界形状照样会发出去，客户端 `switch` 落到 `default` 把它当点画，**看上去能用、实际画错了还不报错**。★ **`FieldHint.objectIndex` 用 `+1` 编码**（`-1` = 没有对应对象，而 `writeVarInt` 不支持负数）。★ **客户端前缀匹配**：表单行是叶子级（`extract_points[0].radius`）、对象是元素级（`extract_points[0]`），`objectOf` 先精确再按 `path + "."` 回退，**不做回退就点不亮任何东西**。 | ✅ **已完成**（2026-12-07，待用户验收）；`FILES=499` / `All 492 required tests passed :)`（483 → 492 = `ConfigSceneTests` 9 例）/ `UI TOKEN CHECK: PASS` / `LANG CHECK: PASS`（1457 → 1474）/ jar 4,076,933 B / 1548 条目 / 注册项 87 → 89 / 协议仍 `dn6`；**jar 已装进测试客户端**；决策 D-72 |

| **B12-D** | 界面颜色全部收进 `DnTokens` + 修掉文字重影（用户 m17177 原话「很好，没有太大问题，但是有时候有一些字看起来像2层字叠起来，继续改其他的」）：① **重影根因不是字体也不是缩放，是 `DnUiTheme.drawStringWithShadow` 把同一段字画了两遍**——原实现 `gg.drawString(font, text, x + 1, y + 1, TEXT_SHADOW, false)` 再 `gg.drawString(font, text, x, y, color, false)`，阴影用的是**不透明**近黑 `TEXT_SHADOW = 0xFF0A0B0E`；拉丁字母笔画细、错开 1px 还能读成阴影，中文笔画密，同一笔被撑粗一倍就成了「两层字」。全仓 **70 处**调用它（`DnConfigScreen.java` 一个文件 14 处）。**修法：改用原版 `Font` 自带投影** `gg.drawString(font, text, x, y, color, true)`——按 25% 亮度重绘到 `(x+1, y+1)`、**只画字形最右列与最下行**（不是整段重绘），笔画不变粗，阴影色由 `color & 0xFCFCFC >> 2` 派生。**修一个方法，70 处调用点全部自动受益。** `TEXT_SHADOW` 没删——它仍被 `drawMiniIndicator` 当 3×3 影块用（那不是文字投影）。★ 全仓只有这一处手写双绘投影（`grep "x + 1, y + 1"` 只命中 `gg.fill` 与该方法本身），**以后谁再写「先画暗色再画亮色」就是把这条 bug 请回来**。② **「继续改其他的」= 剩余 15 个界面的颜色字面量全部清零，共 88 处**：`WarehouseScreen` 25 / `WorkbenchScreen` 17 处 8 位 + 18 处 6 位 / `ExtractListScreen` 7 / `TradeScreen` 6 / `TutorialScreen` 6 / `ManufactureScreen` 5 / `ToolSelectScreen` 5 / `CfgFilePickerScreen` 4 / `DnFeedbackPass` 3 / `ExtractMarkerOverlay` 2 / `ComputerDecryptScreen` / `SafeBoxOverlay` / `SpecialOpsScreen` 各 1，加上 `points/PointMarkersOverlay` / `hud/HudEditorScreen` / `grid/adapter/GridRenderAdapter`。③ **顺带统一四处语义冲突**（换 token 的真正收益是「同一个意思在哪儿都是同一个颜色」，不是好看）：深绿选中态 `0xFF2E4A2E`（`ExtractListScreen.BTN_BG_MARKED` + `PartyScreen.ROW_BG_SELECTED`）→ `ACCENT_DIM` + 左金条；纯蓝选中分类 `0xFF2563EB`（`TradeScreen`，全模组最后一处蓝）→ `ACCENT_DIM`；青蓝描边 `0xFF66CCFF`（`DnFeedbackPass`，W16 时代 `DnPanelTheme.ACCENT` 的遗留）→ `INFO`；旧金 `0xFFE3B653`（`TutorialScreen.DOT_DONE`，与 `ACCENT` 差 4 个色阶）→ `ACCENT`。④ **`build/check-ui-tokens.py` 判据从「基线 83、只减不增」收紧成「零容忍」**：扫 `client/gui/` 全部 45 个文件、只豁免 `DnTokens.java`，三条正则任一命中即 FAIL（8 位 ARGB / **6 位 RGB** / `fill`/`fillGradient`/`renderOutline`/`drawString`/`drawCenteredString` 参数里的大负数），先剥注释再判。★ **新增 6 位那条是本轮关键教训**：B12-C 建脚本时只拦 8 位 ARGB，`0xFFAA00`（没写 alpha 的橙）一路漏过去——`WarehouseScreen` / `WorkbenchScreen` / `ManufactureScreen` 里那些「橙标题」「蓝信息」全是 6 位形式，**没写 alpha 不等于不是颜色**；正则还要 `(?<![0-9A-Fa-fx])` 前视，否则 8 位值会被当成「6 位 + 尾巴」重复计数。⑤ **故意不动的 5 处**：`network/packet/PointMarkersTypes.colorOf` 六色板（服务端下发的点位语义色，跨端协议）、`grid/GridClassConfig.DEFAULT_BG`（默认方块色，属数据）、`mixin/dfs/DfsHomeMixin.SOLID_BG`（必须与 DFS 原生界面同色，否则切过去像闪了一下）、`test/DnTokenTests`（断言里要写期望值）、`DnTokens` 自己。★ **复跑 GameTest 前必须清残留进程**：首次 `runGameTestServer` 挂到 600s 超时、日志停在上一轮——两个残留 `java.exe`（PID 62108 / 61524）占着 `run/` 的 `DirectoryLock`；`taskkill //PID ... //F` + `rm -f run/logs/latest.log` 后 1m 21s 通过。**判据：日志文件的 mtime 不是你刚跑的时间 = 读的是旧日志。** | ✅ **已完成**（2026-12-06，待用户验收）；`FILES=493`（纯颜色替换 + 一个方法体改写，无类增删）/ `All 483 required tests passed :)`（用例数与 B12-C 相同，本批没碰服务端逻辑）/ `UI TOKEN CHECK: PASS`（45 个文件、0 处字面量）/ jar 4,045,567 B / 1534 条目 / 语言键仍 1457-1457 / 注册项仍 87 / 协议仍 `dn6`；**jar 已装进测试客户端**；决策 D-71 |
| **B12-C** | 四个高频界面按设计令牌重画（用户 m16874 只说「B12-C」，即 B12-B 汇报里点明的下一批：战局大厅 / 队伍 / 终端 / 战备）：① **`client/gui/DnConfigChrome` 从 261 扩到 333 行**，新增 `HEADER_BAR_H = 24` / `SECTION_H = 14` 两个公共常量与 `headerBar` / `titleInBar` / `listRow` / `sectionHeader` 四个方法——四个界面原来分别用 `DnUiTheme.drawPanel`、`drawPanelShell` + 手画分隔线、`DnPanelTheme.drawButton`、自绘 `gg.fill` 四种写法，标题带高度 20/22/24/26 四种值，同一屏里能同时出现三套按钮；② **`listRow` 刻意不描整圈边框**（一列十几行每行描一圈会变成表格栅格，比内容本身更抢眼，tacz_armory 报告 §6 点名的「面板套面板」）——选中 = 暗金底 `ACCENT_DIM` + 左侧 2px 金条、悬停 = `BG_RAISED_HOVER`、底部只留 1px 发丝线；③ **删掉三处各自为政的颜色体系**：`TerminalScreen` 的 `BACKDROP`/`BTN_BG`/`BTN_BG_HOVER`/`BTN_EDGE` 四字面量、`PartyScreen` 的 `ROW_BG`/`ROW_BG_HOVER`/**`ROW_BG_SELECTED = 0xFF2E4A2E`（全模组唯一一处绿，选中态反而不醒目）**/`ROW_EDGE`、`LoadoutScreen` 的 `PANEL_SOLID`/装备区底/弹窗压暗——全部换 `DnTokens`；④ **顺带修掉一个静默死按钮**：`TerminalScreen` 的「弹匣」入口（`page("magazines")`）在 B12-A 已从 `CfgSchemas.pageIds()`（16 页）与 `ClientConfigCommand.PAGE_IDS`（16 项）一起删掉，但入口清单漏删 → 点它被 `openGenericPage` 的页名校验静默拒绝；⑤ **新增守卫 `build/check-ui-tokens.py`**：12 个已迁移文件代码里禁止 8 位 ARGB 字面量与负数色值（先剥注释再判），全目录字面量总数 83 为基线、只减不增，`DnTokens` 自己豁免——**它第一次跑就抓到三处真违规**（`DnUiTheme.drawPanel` 的 `0x18FFFFFF` 与 `-15263459` / `-12631220`、`DnLootConfigScreen` 弹窗压暗 `0xB0060910`）。★ **删配置页时要同时搜三处**：`CfgSchemas.pageIds()` / `ClientConfigCommand.PAGE_IDS` / `TerminalScreen` 入口清单——前两处是断言、第三处是按钮，漏掉第三处不会编译报错也不会测试红。★ **`Component.translatable(key, args...)` 传参前必须确认那个键的文案里真有占位符**：`gui.dn.party.members` 与 `.pending` 都没有 `%s`，参数被原版静默丢弃，界面上人数直接消失、不报错不警告。 | ✅ **已完成**（2026-12-06，待用户验收）；`FILES=493`（纯重画、无类增删）/ `All 483 required tests passed :)`（用例数与 B12-B 相同，本批没碰服务端逻辑）/ `UI TOKEN CHECK: PASS`（83 = 基线）/ jar 4,044,947 B / 1534 条目 / 语言键仍 1457-1457（本批未增删文案）/ 注册项仍 87 / 协议仍 `dn6`；**jar 已装进测试客户端**；决策 D-70 |
| **B12-B** | 重构 UI 设计 + 移除 ModularUI（用户 m14724 原话第 2、3 条；拍板 m14772 选「先立设计系统 + 重做四个高频界面」与「移除，自己写 schema 渲染器」）：① **设计令牌 `client/gui/DnTokens`**（约 300 行，零 MC import）成为唯一真源——三级背景 `BG_BASE`/`BG_SURFACE`/`BG_RAISED` + 描边三档 + 单金 `ACCENT = 0xFFE2A94F` + 文字四级（`TEXT_FAINT = 0xFF8A8A90`，第一版 `0xFF6E747C` 对比度 3.80 不合格）+ 语义色五档 + 品质五档（**最高档刻意橙金 `0xFFE8A15C` 不用红**，避开 tacz_armory 报告 §6 第 8 条点名的「最高品质红撞危险红」）+ 开关/槽位/滚动条 + 几何常量 + `scrim`/`withAlpha`/`mix`；`DnUiTheme` / `DnPanelTheme` 常量**全部改成 `DnTokens` 别名**（`DnPanelTheme.ACCENT` 从青蓝 `0xFF66CCFF` 改成金色，两套主题合流）；`DnUiTheme.worldColor` 改 `DnTokens.scrim`（透明度 `0x50` → `0xC8`，修用户 m13850「面板几乎全透明」）；② **`client/gui/DnConfigChrome`**（约 300 行）抽成五个配置界面共用的 `panel`/`title`/`hint`/`button`/`dangerButton`/`toggle`/`tabs`/`tabHit`/`scrollbar`/`ellipsize`/`text`，终结「四套绘制层并存、同一色值六处各写一遍」；③ **移除 ModularUI 整块**：`client/modularui/` 8 文件 3,509 行（`LootConfigScreen` 1058 / `GenericConfigScreen` 841 / `DoorConfigScreen` 574 / `DnModularTheme` 325 / `DfsWorkbenchConfigScreen` 258 / `ModularUIRuntime` 190 / `WorldRuleConfigScreen` 179 / `ModularUIBridge` 84）+ `mods.toml` 的 `mandatory=true` 依赖块 + `build.gradle` 的 `compileOnly files(...)` + `gradle.properties` 的 `modularui_dev_jar_path` + `build/check-javac.py` extra 列表里的 dev jar + `ClientSetup` 整个 `onCommonSetup`；④ **五个原生界面**：`DnConfigScreen`（**1,074 行** schema 驱动通用渲染器，行模型 `Row` + `enableScissor` 滚动 + 原版 `EditBox` 输入 + 数组/字典增删 + 枚举循环 + 候选值下拉 + 未设置标记）/ `DnWorldRuleScreen`（15 开关三组）/ `DnLootConfigScreen`（两页签 + 条目树 + 自绘模态浮层）/ `DnDoorConfigScreen`（两页签 + 瞄准门登记）/ `DnDfsWorkbenchScreen`（四字段）；⑤ **`test/DnTokenTests`** 8 例不变量（开关填充≠边框 / 语义色两两互异 / 品质最高档不撞危险色 / 对比度 AAA+AA / 12 条别名一致 / 两套主题 ACCENT 合流 / scrim alpha / 派生工具一致性）。★ **判断该删的三条证据**：Modrinth API 实测该库只发 `1.12.2`/`1.20.1`/`1.7.10` 三个 MC 版本、**无 1.21.x 也无 NeoForge**（1.20.1 最后 release 是 2026-06-29 的 3.3.1，下载 582 次）；`config/schema/` 9 文件 3,660 行本来就零 `brachy.*` 依赖；它是 `mandatory=true` 必需前置，玩家改个配置要多装 2.38 MB。★ **GameTest 新坑**：`DnTokenTests.worldScrimUsesTokenAlpha` 首跑红报 `Attempted to load class net/minecraft/client/player/LocalPlayer for invalid dist DEDICATED_SERVER`——**GameTest 里不能调用任何客户端类的方法**（哪怕只做整型算术），只能引用它的 `static final` 编译期常量（常量编译期内联、不触发类加载）；修法是把断言对象换成真源 `DnTokens.scrim`。★ **`DnDoorConfigScreen` 的方法名不能叫 `rebuildWidgets`**（`Screen` 里是 `final`）→ 改名 `rebuildFields`。 | ✅ **已完成**（2026-12-06，待用户验收）；`FILES=493` / `All 483 required tests passed :)` / jar 4,044,147 B / 1534 条目 / 语言键 1457-1457 / 注册项仍 87；**jar 已装进测试客户端，客户端 `mods/modularui-mc1.20.1-3.3.1.jar` 可以删了**；决策 D-69 |
| **B12-A** | 砍掉子弹分级与弹甲系统（用户 m14724 原话「砍掉 子弹分级与弹甲 系统，我们不需要了，别人实现的更好，重构UI设计 @C:\CodeSpace\TEMP\tacz_armory_ui_report.md 并且思考modularui是不是必要的，后续会不会阻碍我们发展」的第 1 条；拍板 m14772 选「**全部删除，伤害交回 TACZ**」）：`bullet/` 14 文件 + `ballistic/` 6 文件 + `compat/tacz/` 3 文件 + `compat/TaczRuntime` + `client/bullet/` 2 文件 + `BulletLevelHudOverlay` / `BulletLevelWheelScreen` / `BulletCommand`（443 行）+ 5 个子弹网络包 + `BulletTests`（26 例）/ `BallisticTests`（9 例）+ 两份结构模板，**共 9,594 行 / 37 个类 / 5 个包**；连带 `build.gradle` 删 `compileOnly files(tacz_jar_path)`、`gradle.properties` 删 `tacz_jar_path`、`mods.toml` 删 tacz 依赖块、`config/deltanexus/ballistic/` 整目录删除。★ **三处连锁必须一起改**：① 世界规则 **17 位 → 15 位**（`MANUFACTURE` 的 `ordinal()` 16→14、位图 `1L << 14` = 16384、`CONTAINER` 落到 `values()[13]`，`B6WorldWiringTests.manufactureIsSeventeenthBit` 改名 `manufactureIsLastBit`）；② 配置页 **18 → 16**（`CfgSchemas.pageIds()` / `ConfigPaths.Module` 14→13 / `ConfigPathTests` 硬断言 / `CfgSchemaProvider` 两个 case / `ClientConfigCommand` 页名单）；③ 语言键 **1511 → 1455**（成对删 56 键，含 `gui.dn.tool.feature.<id>` 这类动态拼键）。★ **`check-javac.py` 的假阴性**：classpath 含 `build/classes/java/main`，删源文件后旧 `.class` 还在 → `EXIT=0` 是假的；**必须先 `rm -rf build/classes/java/main`**。★ **Web 删除顺序**：先按行号从后往前删、再做字符串替换（反过来做会把行合并、删错位置）。★ **补丁脚本必须按文件累积**（`by_file` 字典 + 命中 0 次且 `new in text` 时跳过，幂等）。 | ✅ **已完成**（2026-12-06，待用户验收）；`FILES=493` / `All 475 required tests passed :)` / jar 4,038,840 B / 1539 条目 / 语言键 1455-1455 / 注册项 92 → 87；**jar 已装进测试客户端**；决策 D-68 |
| **B11-5e** | 接管可进入地区 + 保存后回 DFS（用户 m13853 原话「然后我不是让你把这个改成我们的对局吗,点击保存起装之后应该返回dfs开始游戏界面，」）：① **★ 推翻 m12387 拍板**——「可进入地区」从「禁用 + 纯色底」改成「**接管**成我们的战局大厅」：开关 `home_disabled`（默认 false）改名 `home_takeover`（默认 **true**），新增 `homeTakeoverActive() = homeTakeover() && raidEnabled()`（战局总开关关着时大厅全是灰按钮，劫持过去比不接管更糟）；`DfsStartGameMixin` 第二处注入改成**先** `MatchLobbyScreen.open(MatchType.RAID)` **再** `cir.setReturnValue(true)`（`open` 内部走 `mc.execute` 排到下一 tick，吞掉点击后 `new HomeScreen` 不执行，下一帧直接是大厅；顺序反了会闪一帧）；`DfsHomeMixin` 三注入全改义（`dn$blankOut` / `dn$redirectToLobby` 带 `self` 身份校验 / `dn$skipTick`）。② **保存后回 DFS 开始游戏页**：★ **`DFGUI_MAIN` 的两个官方入口都不能用**——`openToOperator()` 写 `lastSelectedTab = 2`、`openToLogistics()` 写 `= 5`，而 `TAB_LANG_KEYS` 是 `[0] start_game` / `[1] warehouse` / `[2] operator` / `[3] department` / `[4] exchange` / `[5] logistics` / `[6] gunsmith`，**两个都不是开始游戏页**；新建 `compat/dfs/DfsScreens` 反射写 `lastSelectedTab = 0` + `new DFGUI_MAIN()` + `setScreen(...)`，顺带调 `StartGameScreen.closeOverlayPanels()`。回 DFS 挂在**服务端保存回执**上（`pendingReturnToDfs` + `ClientLoadoutState.revision()` 在 `containerTick()` 里比版本号），不是点击那一刻。③ **战备界面视觉修复**：`PANEL_SOLID = 0xF00E1017` 双层底（`DnUiTheme.PANEL_BACKGROUND` alpha 只有 `0x65`）/ 底部按钮抽 `bottomButtonX/W/Y` 三方法（绘制与命中同源，原来只铺满 `leftW` 却从 `leftPos+RIG_X` 起画）/ `EQUIP_TOP` 30→38（标题条与槽位标签条带只差 1px）/ `panelHeight()` `+8`→`+20`（状态行压到背包底边）（改动：`compat/dfs/DfsLinkConfig` / `DfsHomeMixin` / `DfsStartGameMixin` / `DfsLinkBridge` / `DfsLinkCommand` / `compat/dfs/DfsScreens`（新建） / `web/WebEditorServer` / `test/DfsLinkTests` / `menu/LoadoutMenu` / `client/gui/LoadoutScreen` / `client/loadout/ClientLoadoutState` / `lang` 两份） | ✅ **已完成**（2026-11-21，待用户验收）；`FILES=527` / `All 508 required tests passed :)` / jar 4,219,980 B / 1591 条目 / 语言键 1510-1510 / 注册项仍 91；**jar 已装进测试客户端**；决策 D-66 |
| **B11-5d** | 崩服修复（用户 m13281 贴 `crash-2026-11-20_17.05.25-client.txt`）：★ 根因 = `DfsHomeMixin` 把 `m_6050_` 当 `mouseClicked` 写了 `(double, double, int, CallbackInfoReturnable<Boolean>)`，而 SRG 实测 `m_6050_` 是 `mouseScrolled(DDD)Z`（`mouseClicked (DDI)Z` 才是 `m_6375_`）→ APPLY 阶段 `InvalidInjectionException: Invalid descriptor ... Expected (DDD...)V but found (DDI...)V` → 客户端崩在 `SpecialOperationsBaseInputHandler.tick` 加载 `HomeScreen` 的那一刻。① **`require = 0` 只兜「注入点找不到」，不兜「描述符不对」**——找到了但签名不匹配照样致命；② **`HomeScreen` 没有覆写 `m_6375_`**，「在它上面拦点击」的注入点根本不存在；③ 修法改成 `@Inject(method = "m_7856_", at = @At("RETURN"), require = 0)` 清空 `renderables` + `children()`（两个独立 List，一个管绘制一个管事件；必须 RETURN 不能 HEAD，因为方法体第一句就是 `widgets()`）；④ 全量复核七个注入点只有这一处错 | ✅ **已完成**（2026-11-20，待用户验收；`FILES=526` / `All 507 required tests passed :)` / jar 4,216,521 B / 1590 条目 / 语言键 1511-1511 / 注册项仍 91；**jar 已装进测试客户端**） |
| **B11-5c** | 战备界面改造（用户 m12796）：① UI 错位修复——底部三按钮与购买弹窗补 `leftPos/topPos`（`super.render` 之后已出 translate）、主标题与分组标题分层、`GROUP_GAP = 18` 修口袋/快捷栏标题压叠；② **四个装备槽 + 玩家模型**（`menu/LoadoutSlot` 枚举 / `menu/GearEquipContainer` 单格 `Container` 适配器 / `menu/LoadoutEquipSlot` 盔甲槽（`39 - index` 容器索引 + `getNoItemIcon` 剪影 + `Player.onEquipItem` 音效）/ `LoadoutMenu` 整文件重写（装备区坐标静态方法 + 玩家区 `hotbarY`/`mainTop` 访问器）/ `LoadoutScreen` 整文件重写（`renderPlayerModel` 带深度清理 + 装备槽高亮 + 筛选行））；③ **交易行按槽位过滤**（`visibleGoods` 两级过滤 + `selectedSlot` 再点取消 + `targetSlot()` 映射到 `SLOT_HEAD`/`SLOT_CHEST`/`SLOT_RIG`/`SLOT_BACKPACK`）；④ `LoadoutService` 新增 `SLOT_HEAD = -4` / `SLOT_CHEST = -5` + `wearArmor` 三条硬规矩 | ✅ **已完成**（2026-11-20，待用户验收；`FILES=526` / `All 507 required tests passed :)` / jar 4,216,515 B / 1590 条目 / 语言键 1511-1511 / 注册项仍 91） |
| **B11** | 用户 m08885 六条反馈：① 出生点每局重生成种子 + SplitMix64 打散；② 队伍系统；③ 加入对局逻辑（队长开始 / 队员准备）；④ 行前战备；⑤ 联动 deltafoceskills；⑥ 撤离点范围渲染 + 标记图标 | ✅ **六条全部完成**（第 1、6 条 2026-11-17；第 2 条 = B11a；第 3 条 = B11b；第 4 条 = B11c；第 5 条 = B11-5，均 2026-11-19；第 5 条另有补丁 = B11-5b，2026-11-19；第 4 条另有改造 = B11-5c，2026-11-20；第 5 条补丁另有崩服修复 = B11-5d，2026-11-20；第 4 条与第 5 条另有 B11-5e（接管可进入地区 + 保存后回 DFS），2026-11-21；全部待用户验收） |
| **B10g** | 配置编辑器「读错文件」根因修复：`resolve` 补子目录前缀 + `resolveFileDir`（列目录与拼路径共用）+ `effectiveFileId` 统一空 fileId 语义 + `defaultFor` 补 raid/bomb 骨架 + `resolveForTest` 只读探针 | ✅ 已完成（2026-11-16，待用户验收；根因是 `CfgSchemaProvider.resolve` 把 `schema.file()` 的 `"raids/"` 当布尔标记、拼路径时丢掉前缀 → raid 页读写 `match/factory.json` 而真文件在 `match/raids/factory.json`，磁盘物证 47 字节错位文件；`B7ConfigSchemaTests` 新增 1 例） |
| **B10f** | 进编辑器之前先选文件（多文件页不许替玩家猜）：`client/gui/CfgFilePickerScreen` 自绘选择界面 + `CfgSchemaProvider.needsFileChoice` 纯函数 + `ClientConfigCommand.tickEdit` 分叉（排在教程之前） + 编辑器标题栏切文件按钮改弹同一界面 | ✅ 已完成（2026-11-16，待用户验收；根因是 `TerminalScreen.page(...)` 硬编码空 `fileId` → 服务端取 `listFileIds` 字母序第一个 → 永远 `example.json`；`B7ConfigSchemaTests` 新增 1 例） |
| **B10e2** | 配置编辑器加固：占位符绝不落盘（`applyEdits` / `mutateArray` / `mutateMapKey` 三处入口拦）+ 错误必达（`S2CCfgSchemaPacket.ClientHandler` 改 6 参，不再丢 `errors`）+ 空集合可见（`gui.dn.cfg.empty.*`）+ 历史 `<id>` 坏键清理 + 枚举越界提示 | ✅ 已完成（2026-11-16，待用户验收；`public static hasLiteralPlaceholder`、`normalizeExtractPoints` 开头 `points.keySet().removeIf(isPlaceholderSegment)`、`snapshot` 对 extract 页过 `sanitizeForDisplay`（只清内存不写盘）、`GenericConfigScreen.emptyHint` + `isRaidExtractPoints`、`enumButton` 的 `indexOf == -1` 提示；`B7ConfigSchemaTests` 新增 1 例） |
| **B10e** | 配置编辑器占位符路径匹配（修「shape 保存又变回 box」）+ 撤离点规范化与往返校验 + 开局倒计时（actionbar + 聊天框）+ 未设置标记 | ✅ 已完成（2026-11-16，待用户验收；`findField` 改 `pathMatches` 逐段匹配（`<id>`/`*` 占位符，**段数必须相等**）、`CfgSchemaDiff.rebased` 委托 `CfgJsonPath.rebasePath`、新增 `normalizeExtractPoints`（box ↔ cylinder 取外接圆）、`roundTripProblem` 补 `case "extract"`、`MatchInstance.secondsToStart` 纯函数、`MatchEvents.broadcastStartCountdown`；`B7ConfigSchemaTests` 新增 3 例） |
| **B10d** | 大厅人数刷新（加入/准备/离开主动广播 + 2 秒兜底轮询）+ 加入不立刻传送（改成 RUNNING 时统一传送） | ✅ 已完成（2026-11-16，待用户验收；`S2CMatchListPacket.broadcast` 只推有权限玩家、`MatchLobbyScreen.tick()` 兜底、`MatchEvents.shouldTeleportOnJoin` 纯函数契约、`teleportToSpawn` 改 `boolean`、`BombService.teleportAllToSpawn`；`MatchRegistryTests` 新增 1 例） |
| **B10c** | 「加入」死锁修复（`joinWindowOpen` 语义纠正 + 无实例时自动开局）+ 创造页合并为单页「三角联结：辅助工具」 | ✅ 已完成（2026-11-16，待用户验收；`MatchStatus.joinWindowOpen` = `NOT_STARTED \|\| RUNNING`、`MatchLobbyService.joinable` 三合取、`C2SMatchJoinPacket.autoStart` 只开 `enabled` 定义（`MatchRegistry.start` 故意不拦 `enabled`，管理指令要保留强开能力）、`ModCreativeTabs` 删 `TOOLS` 页九棒入 `items`；`MatchRegistryTests` 新增 1 例） |
| B8 | 入口改造：主入口终端 GUI（默认键 P）+ 指令树收成 4 顶层（`/dn` / `/dn admin` / `/dn config` / `/dn help`）+ 引导教程（7 步）+ 撤离点 HUD 方向箭头与距离 | ✅ 已完成（2026-11-16，待用户验收；`TerminalScreen` 一屏 14 入口、`attachAdminMirror` 用 redirect 镜像 29 个子指令（不绕过权限，javap 核实）、`TutorialState` + `TutorialScreen`、`S2CExtractionStatesPacket` Entry 5 → 9 字段、`ExtractService.centerOf`、HUD 两个开关、`ExtractServiceTests` 4 例） |

批次内容以 `docs/0.6.0REBUILD-PLAN.md` §8 为准（该表是摘要，冲突时以计划文件为准）。

**每批必须走完的闭环**（不得跳步）：

1. 先写会失败的测试（GameTest），跑一次确认红。
2. 改代码，`python build/check-javac.py` 到 `EXIT=0`。
3. 全量 GameTest 到 `All N required tests passed`（每批最多跑 1 次）。
4. `./gradlew build` 出 jar，抽查资源。
5. 更新 `docs/STATUS.md`（结论可用性）、`docs/DECISIONS.md`（决策理由）、`docs/0.6.0REBUILD-PLAN.md`（该批状态改为已完成）、`HANDOVER.md` / `README.md`（用户可见部分）。
6. **停下来等用户验收**，得到确认后再开下一批（用户 m00441 明确要求）。
7. 验收后 `git commit` 存档点（用户要求提交但不推送）。

**本轮不动的东西**：`mod_version` 保持 `0.6.0Beta`；协议 `PROTOCOL` 保持 `dn6`（用户 m00441 前一轮拍板「当前版本没公开，不用升级协议版本」）。

## 0.5 外部参考文档库（本地离线，不在本仓库内）

用户提供的两份只读知识库，查官方/库 API 时**先查这里，不要凭记忆猜**：

| 库 | 路径 | 内容 |
| --- | --- | --- |
| Forge 1.20.1 官方文档 | `C:\CodeSpace\Java\forgedocs` | 官网 `docs.minecraftforge.net` 1.20.1 全量 70 篇 Markdown（英文原文）；入口 `knowledge/forge-1.20.1/_INDEX.md`，状态 `docs/status.md` |
| ~~ModularUI 3.3.1 API~~（**B12-B 起已不再使用**） | `C:\CodeSpace\Java\modularUIdocs` | 497 类 / 7975 条成员索引（`api/api-index.tsv`）+ 9 份分册（`docs/00-索引.md` … `docs/08-踩坑与约定.md`）；Agent 入口 `AGENT.md`。**库已在 B12-B 整块移除，这套文档只留作沿革参考**——不要照着它写新界面代码，当前实现在 `client/gui/Dn*`（见 `docs/DECISIONS.md` D-69） |

- 典型用法：`rg "WidgetTheme" C:/CodeSpace/Java/modularUIdocs/api/api-index.tsv` 拿精确签名；Forge 侧查 `knowledge/forge-1.20.1/<章节>/*.md`。
- ~~ModularUI **源码**在 `.lib/ModularUI-3.3.1-src/`~~（`.gitignore:17` 忽略，只读、不修改）——**B12-B 起库已移除，这份源码只剩考古价值**，文档与源码冲突时以源码为准的规矩对现存依赖仍然有效。
- 本仓库 `docs/ref-libs/` 放的是**我们自己写的**第三方库分析（模板 `_TEMPLATE.md`），与上面两份外部库不是一回事。现有 6 份（源 jar 都在 `.lib/`，反编译源码在 `.lib/_extract/_src/`）：
  `REF-PHATLOOTS.md`（战利品）、`REF-RAIDCORE.md`（搜打撤战局）、`REF-EXTRACTION.md`（撤离）、`REF-BOMBDEFUSE.md`（爆破拆弹）、`REF-KEYACCESS.md`（门禁/钥匙）、`REF-EVACHUD.md`（撤离点 HUD 渲染与排版，含 Forge 1.20.1 接入）。
  **`REF-EVACHUD.md` 的 Forge 胶水在 per-target payload 里**：`META-INF/evachud/adapters/<sha256>.payload` 各是一个 zip，内含 `.bin`（实为 class）；反编译步骤见该文档 §0。

## 1. 项目概况

- Minecraft **Forge 1.20.1**（47.x）模组，Java 17，Gradle 构建；版本号 **0.6.0Beta**（`gradle.properties:34`）。
- **不要擅自升版本号**（用户明确要求：未授权不得改 `mod_version`，版本历史行也不得加新版本）。
- 主要包：`src/main/java/com/deltanexus/system/`（功能模块）、`.../client/`（客户端 UI/HUD/键位）、`.../network/packet/`（C2S/S2C 包）、`.../test/`（GameTest）、`src/main/resources/assets/deltanexus/web/index.html`（Web 编辑器单页）。
- 模块划分：match（战局：raid/bomb/core/world/worldrule）、extract（撤离点）、loot（战利品，只服务绑定容器）、container（解谜容器，电脑/保险箱已移除）、grid（网格背包）、warehouse/gear/trade/workbench/recipe/tree/class（仓储/装备/交易/工作台/配方/升级树/物品分类）、spawner（刷兵数据层，W13 起由 raid 的 `RaidSpawnerDriver` 调度）、compat（DFS/InfiniVerse 软依赖；**B12-A 起 TACZ 联动与子弹分级/弹甲整块删除**）、hud、web（Web 编辑器）、tool（9 种配置标记棒）。
- **入口划分**：玩家/管理指令直接挂 `/dn` 根：`/dn raid ...`（搜打撤，含 `/dn raid world`、`/dn raid extract`）、`/dn bomb ...`（爆破，含 `/dn bomb world`）、`/dn world`（全部世界规则分组视图）、`/dn spawner ...`（B5 恢复的**运行入口**：list/info/run/dry-run/log，配置编辑仍走 Web + 标记棒）。

## 2. 构建 / 测试（每轮只跑必要次数）

```bash
# 迭代期类型检查（秒级，替代反复 gradle compileJava；改完一批跑一次）
python build/check-javac.py

# 交付前单次 gradle 编译（改完一批再跑，约 1–2.5 分钟）
./gradlew compileJava --offline --console=plain > build/xx-compile.log 2>&1; echo EXIT=$?

# 全量 GameTest（每轮最多 1 次；约 2–3 分钟；基线随用例数变化）
./gradlew runGameTestServer --offline --console=plain > build/xx-gametest.log 2>&1

# 打包（产出 build/libs/deltanexus-0.6.0Beta.jar）
./gradlew build --offline --console=plain > build/xx-build.log 2>&1
```

- Windows 下 `pwsh` 的 `>` 重定向会写成 UTF-16：要么用 `2>&1 | Out-File -Encoding utf8`，要么让 Python 依次尝试 `utf-8-sig/utf-8/utf-16/gbk` 解码。
- **`check-javac.py` 的额外 classpath**：脚本内 extra 列表硬编码**两个** jar（`build/relocated/deltanexus-rhino-0.6.0Beta-relocated.jar`、`libs/tacz-1.20.1-1.1.8-hotfix.jar`）——**B12-A 删 TACZ 编译期依赖、B12-B 删 ModularUI 后只剩这两个**（rhino 是 Web 编辑器的 JS 引擎，仍必需）。新增/更换第三方编译期 jar 时**必须同步这个列表**，否则类型检查看不到库（W16 踩过）。
- **`runServer` 与 `runGameTestServer` 不能同时跑**：`run/` 世界目录有 `DirectoryLock`，前者不退出后者会报 `IOException: 另一个程序正在使用此文件`。验证完 Web 页面后**立刻 kill 后台 job**。
- GameTest 日志成功标志：`All N required tests passed :)`。**当前基线 492 用例**（`run/logs/latest.log:200-201`，2026-12-06 17:16:16，B12-B 移除 ModularUI 后；475 → 483 = `DnTokenTests` 8 例。★ 首跑红 1 例 `dntokentests.worldscrimusestokenalpha`，报 `Attempted to load class net/minecraft/client/player/LocalPlayer for invalid dist DEDICATED_SERVER`——**GameTest 里不能调用客户端类的方法，只能引用它的 `static final` 常量**）。上一步：475（2026-12-06 16:10:56，B12-A 删子弹分级与弹甲后；510 → 475 = **只减不增**，减 `BulletTests` 26 例 + `BallisticTests` 9 例；首跑红 1 例 `b7configschematests.everypagehasschema`——「B7 应有 18 个配置页，实际 16」，改断言后复跑全绿）。上一步：510（2026-11-29 13:51，P 键终端面板 OP 2 后；508 + `TerminalAccessTests` 2 例 `requiresOpTwo` / `fakePlayerDenied`）。上一步：508（`run/logs/latest.log:207-208`，2026-11-21 07:38，B11-5e 后；507 + `DfsLinkTests` 新增 1 例 `homeTakeoverGatesOnRaid`，同批给 `bridgeDegradesWithoutDfs` 加了两条键名断言）。历史：506（2026-11-19 20:28:10，B11 第三条补全后；503 + `B7ConfigSchemaTests` 新增 3 例）；503（2026-11-19 20:18:04，B11 第 5 条补丁后；502 + `DfsLinkTests.switchesAreIndependent`）；502（2026-11-19 18:55:26，B11 第 5 条 DFS 联动后；497 + `DfsLinkTests` 新增 5 例）；497（2026-11-19 14:03:19，B11c 后；491 + `LoadoutTests` 6 例）；491（2026-11-19 12:45:37，B11b 后）；481（2026-11-19 09:16:12，B11a 队伍系统骨架后；466 + `PartyTests` 15 例）；466（2026-11-17 14:23:33，B11 第 1+6 条后）；462（2026-11-16 20:42:34，B10g 后）。**读 GameTest 失败原因必须用 `python build/gt-grep.py <关键字>`**——`run/logs/latest.log` 是 GBK，`grep` 直接跑中文会假阴性，`exit value 2/3` 也常常只是「用例红了」而不是「启动崩了」，失败名单在被截断的中间段（`required tests failed` 之后逐条列）。
- **新增测试类必须**：① 在 `DeltaNexus` 构造器测试注册块显式 `XxxTests.register()`；② 在 `src/main/resources/data/deltanexus/structures/<类名小写>.empty.snbt` 与 `run/gameteststructures/<类名小写>.empty.snbt` 各放一份结构模板，否则 `runGameTestServer` 启动即崩（W13 踩过）。

## 3. 硬性技术约束（踩过的坑）

1. **运行期禁止 `new Item(...)` / `new Block(...)` / 任何 `BuiltInRegistries` 写入**：Forge 1.20.1 的 `Item` 构造器会调用 `BuiltInRegistries.ITEM.createIntrusiveHolder(this)`，GameTest 期注册表已冻结 → `Registry is already frozen`。测试里要用物品，取 `DeferredRegister` 的 `RegistryObject.get()`（如 `LootItems.LOOT_BINDER.get()`）。
2. 服务端逻辑一律判 `level.isClientSide`；网络包服务端处理用 `DnPacket.runOnServer(player, msg)` 包一层（自带主线程调度）。
3. 配置写盘统一走 `com.deltanexus.system.config.JsonConfigWriter`（pretty-print，**吞 IOException**）→ 写完必须**回读校验**（文件存在 + 能解析 + 关键字段在）。
4. 权限：管理指令 `requires(s -> s.hasPermission(2/4))`，个别子命令再校验；玩家功能开关先看 `WorldRuleService.enabled(level, WorldFeature.XXX)`。
5. 语言文件 `zh_cn.json` / `en_us.json` **键集必须一致**（用脚本断言数量相等）；改 lang 用 Python 读写（`ensure_ascii=False, indent=2`，末尾换行），不要手改大文件。
6. 事件订阅：Forge 总线用 `@Mod.EventBusSubscriber(modid = DeltaNexus.MODID)`；mod 总线注册集中在 `DeltaNexus` 构造器（如 `ToolItems.register(modBus)`）。
7. **战局/撤离点等动态名称（`display_name`）直接写用户可读字面量**（如 `示例战局`），不要再写翻译键；旧配置里的 `match.*`/`*.name` 键由 `MatchNames` 回退成 id（用户反馈 m00001 #13）。语言键只用于物品名、界面固定文本等静态内容。
8. 新增/修改配置字段要同步：解析（默认值兜底）、默认 JSON 写出、Web 表单、`HANDOVER.md` 配置表、`README.md` 配置目录。
9. **tooltip 统一**：物品栏/箱子/JEI/其它 mod 界面的附加信息（价格 lore、全局 lore）统一由模组客户端 `ItemTooltipEvent` handler 渲染，**不写物品 NBT**。
11. ~~**子弹身份 = (弹药物品 id, 等级)**（W13 #7）~~ **B12-A 起整块删除**：`bullet/` + `ballistic/` + `compat/tacz/` 全删，伤害结算交回 TACZ 自己。本模组不再读也不再写 `dn.BulletTier` / `dn.BulletAmmo` / `dn.MagLevels` / `dn.MagAmmo` 这些 NBT 键（旧存档里残留的会被忽略）。
12. **新测试类默认不会被执行**：忘记注册或缺少结构模板都静默不跑/直接崩，见 §2 两条硬性要求。
13. GameTest 假玩家没有连接对象：改坐标用 `player.setPos(...)`，**不要用 `moveTo`**（会走 `resetPosition` → NPE）。
14. **刷兵数据层不能删**：`SpawnerWorldStore` 的 points/groups 仍被 `RaidSpawnerDriver`、炸弹安放点、标记棒使用；只删了 `/dn spawner` 指令入口与独立 Web 页。
15. **勾选框（`ToggleButton`）的边框色必须与填充色不同**（W18 事故，用户 m02470 原话「勾选框的边框颜色要和勾选颜色不同，不然 config world 的界面连着一片黄色方块」）：旧 `DnModularTheme` 开态是 `fill(HOVER_BORDER)` + `frame(HOVER_BORDER)` 整块纯金，16 行开关多开几个就连成一片黄、数不清开了几个。现在开态 = 暗金底 `TOGGLE_ON_BG=0xFF3A2F14` + 金框 `TOGGLE_ON_EDGE=DnUiTheme.HOVER_BORDER`，悬停只把填充提亮到 `TOGGLE_ON_HOVER_BG=0xFF4E3F1B`。**改色时必须断言 `TOGGLE_ON_BG != TOGGLE_ON_EDGE`**；任何「填充 = 边框」的开关样式都算回归。**B12-C 起这条由 `DnTokenTests.toggleFillDiffersFromEdge` 与 `build/check-ui-tokens.py` 双重守着**：前者断言常量互异，后者禁止界面文件里再出现手写色值（否则「换个地方写一遍填充 = 边框」照样能绕过常量断言）。**B12-D 起守卫升级成零容忍**（45 个文件全扫、6 位 RGB 也拦、不再有基线）——原因见批次表 B12-D 行第 ④ 条。
16. ~~**ModularUI 是必需前置**~~ **B12-B 起整块移除，本模组零界面前置库**：`client/modularui/` 8 文件、`mods.toml` 的 `mandatory=true` 依赖块、`build.gradle` 的 `compileOnly files(...)`、`gradle.properties` 的 `modularui_dev_jar_path`、`check-javac.py` extra 列表里的 dev jar、`ClientSetup.onCommonSetup` 全部删除。**替代判据**：`grep -rn "client.modularui\|brachy\." --include=*.java src/main/java/` 必须零命中；有人把库引回来须先在 `docs/DECISIONS.md` 推翻 D-69。**但 W18 那条教训升级保留**：见第 15 条，开关「填充 ≠ 边框」现在是 `DnTokens.TOGGLE_ON_BG != TOGGLE_ON_EDGE`，由 `DnTokenTests.toggleFillDiffersFromEdge` 守着。★ 顺带记一条 GameTest 铁律：**GameTest 里不能调用任何客户端类的方法**（`RuntimeDistCleaner` 会在专用服务端拦下），只能引用它的 `static final` 编译期常量——`DnTokenTests` 首跑就是这么红的。
17. **API / 引擎行为一律不许凭记忆判断，必须取三处证据之一（用户要求，m01517）**：
    - ① **反编译字节码**（原版/Forge 交互顺序、方法调用先后、返回值语义）：`build/fg_cache/net/minecraftforge/forge/1.20.1-47.4.10_mapped_official_1.20.1/forge-1.20.1-47.4.10_mapped_official_1.20.1.jar` 单解目标 class 到 `build/javap/`，跑 `javap -p -c` 读 offset 顺序。**原版交互顺序只能这样读，不能从记忆或文档里推**。
    - ② **本地参考文档库**（§0.5）：Forge 官方文档 `C:\CodeSpace\Java\forgedocs`（入口 `knowledge/forge-1.20.1/_INDEX.md`）、ModularUI 3.3.1 的 `C:\CodeSpace\Java\modularUIdocs`（`api/api-index.tsv` 拿精确签名）；`docs/ref-libs/` 里的第三方库分析。
    - ③ **联网查**（前两处都没有时）：Forge/NeoForge 官方文档、GitHub 源码、Modrinth/CurseForge 页面。
    - **禁止的做法**：凭印象说「原版会先 X 再 Y」「这个 API 应该是这样」；更禁止**第一次结论被自己怀疑后，用另一个推理去修补**而不是去验证（W19 事故：箱子抢占绑定器的根因连错两次，各浪费约半小时，第三次 `javap` 两分钟就定案）。一旦发现自己没有证据，**立刻停下来取证，不要在推理上叠加推理**。

## 4. 配置文件位置（运行时 `run/config/deltanexus/`，测试在 `build/` 对应目录）

| 文件 | 读取类 |
| --- | --- |
| `permissions.json` / `global.json`（刷兵保护）/ `logging.json`（刷兵日志）/ `trade.json` / `trade-stock.json` | `server/PermissionManager`、`spawner/GlobalConfig`、`spawner/LogConfig`、`trade/TradeConfig` |
| `world_rules.json`、`match/raids/*.json`、`match/global.json`、`match/bomb/*.json`、`extract/points.json`、`loot/tables.json`、`core/hud.json`、`web-editor.yml` | 见下方各模块 `*Config`（W14 起 `web-editor.yml` 新建默认 `enabled:false` + `127.0.0.1`） |
| `world_rules.json`（**15** 个功能开关，按 `WorldFeature.system()` 分 通用/搜打撤/爆破 三组；最后一位 `manufacture` 为 B6 新增，B12-A 删掉 `ballistic` / `bullet` 两位后成为第 15 位） | `match/worldrule/WorldRuleConfig` |
| `loot/tables.json`（**v4**，PhatLoots 语义；只有绑定容器会用它；表级 `display_name` / `reset_seconds` / `global` 可缺省，缺省时不写盘） | `loot/LootConfig` |
| `extract/points.json` | `extract/ExtractConfig` |
| `match/raids/*.json`（含 `spawner_enabled/spawner_world/spawner_start_seconds/spawner_interval_seconds/spawner_groups/spawner_max_alive`）、`match/bomb/*.json` | `match/core/MatchRegistry`、`match/bomb/BombCatalog` |
| `match/global.json`（`world.dynamic_dimensions/dynamic_dimension_prefix/release_on_match_end` = InfiniVerse 动态维度） | `match/core/MatchGlobalConfig` |
| `saves/<world>/deltanexus/spawners.json` + `pointgroups.json`（刷兵数据层，供 raid 刷兵/炸弹安放点/标记棒使用） | `spawner/SpawnerWorldStore` |
| 战利品方块绑定 | **方块实体 capability**（`deltanexus:loot_binding`，B1 起；随方块 NBT 存盘，不写 config、不写世界存档 SavedData；旧 `deltanexus_loot_links.dat` 已废弃） |

**旧文件自动清理**：**W19 起全部取消**——`BallisticConfig#cleanupLegacyFilesOnce` 已删，`ammo_tiers.json` / `armor_tiers.json` / `rules.json` 不再被删除也不被读取（0.6.0 未发布，旧文件按「大胆切割」原则直接不管）；`container/puzzle_containers.json` 里 `deltanexus:computer|safe` 旧条目仍在加载时过滤。

## 5. 工作方式（用户反馈的提速约定，m07972）

- **少猜多问**：需求有歧义先问（ask_user_question 给选项），不要猜着做一大轮。
- 批量改完只跑 **1 次 `compileJava`**；每轮最多 **1 次全量 GameTest**；两者之间不要反复小跑。
- 起服务端验证 UI 后立刻 kill；能静态验证的先静态验证（Web 内联脚本 extract 后 `node --check`、grep 断言）。
- 独立任务并行：用 `send_message` 让现有 teammate / `subagent` 做相互独立的模块（loot / web / tests），Lead 只做集成与验证。
- 大文件按行范围读（`HANDOVER.md` ~1100 行、`README.md` ~500 行、`index.html` 6000+ 行），不要整读。
- 文档改动用「断言式 patch 脚本」（`build/*-docs-patch.py`：每条替换断言恰好命中 1 次，失败不写盘），避免手滑。
- 改完功能后同步：`HANDOVER.md`（版本历史/功能总览/指令大全/配置表/测试基线/已知问题）、`README.md`（功能/指令/配置目录/版本历史）、`.dnplan/` 方案文档、`docs/STATUS.md`。

## 6. 交付前自检清单

- [ ] `python build/check-javac.py` → EXIT=0（只有既有 deprecation 警告）。
- [ ] 全量 GameTest `All N required tests passed`（当前基线 492）。
- [ ] `build/libs/deltanexus-0.6.0Beta.jar` 重新产出，`jar tf` 抽查新资源（模型/lang/Web 页），版本号仍为 0.6.0Beta。
- [ ] `python build/check-ui-tokens.py` → `UI TOKEN CHECK: PASS`（B12-D 起**零容忍**：`client/gui/` 全部 45 个文件零颜色字面量，只豁免 `DnTokens.java`；8 位 ARGB / 6 位 RGB / 大负数色值三条都拦）。
- [ ] zh/en lang 键数相等（脚本断言；W22 类时长指令后 951/951），无界面裸键。
- [ ] 文档计数（测试数、语言键数、功能 id 数）与实际一致。
- [ ] 没有残留字样、没有残留已删除功能的指令/按键说明（历史行除外；`/dn spawner`、computer/safe 应只剩历史说明）。
- [ ] Web 页面：无「配置文件/（未加载）」RAW 编辑、布局无溢出（≥1024 宽）、对比度达 WCAG AA；`node --check` 通过。
- [ ] 未提交/未授权的大范围重构不做；向用户汇报时逐条对应其反馈。

## 7–12. W13–W18 完成摘要（已归档，详见台账）

- 这六轮的完整摘要（来源用户原话、逐项改动、验证数字、未做项）已归档到对应台账，**本文件只留指针**，避免 AGENTS.md 超出工作区指令预算把最新批次挤出可见区。
- **W13**（刷兵并入战局 / 世界规则按系统分组 / InfiniVerse 动态维度 / 子弹按弹种×等级 / 战局名字面量 / 旧资源清理）：`docs/PLAN-W13.md`。
- **W14**（管理+玩家双视角审计 A 正确性 / B 体验两批）：`docs/PLAN-W14.md`，审计 `docs/REVIEW-0.6.0.md` / `docs/AUDIT-admin-web.md` / `docs/AUDIT-client-ux.md`。
- **W15**（HUD 重做 / 战局与爆破入口拆分 / 撤离点队伍规则 / Web 拆分与引导 / 价值区间修复）：`docs/PLAN-W15.md`。
- **W16**（接入 ModularUI 3.3.1 + 游戏内世界规则开关页；**必须用 `-dev.jar` 编译**；`ModularUIRuntime` 不含 `brachy.*`、`ModularUIBridge` 是唯一引用点；配置页数据流「先请求后开界面」）：`docs/PLAN-W16.md`。
- **W17**（`DnModularTheme` 用 Java 侧 `IThemeApi.registerTheme` 注册、父主题 `DEFAULT`；主题必须在 `FMLCommonSetupEvent` 里 `enqueueWork` 登记；每个 widget 要成对写 `:hover`；开关外观由界面显式 `background(...)`）：`docs/PLAN-W17.md`。
- **W18**（ModularUI 转必需前置 `mandatory=true`/`side=CLIENT`/`[3.3,)`；勾选框「填充≠边框」事故 → §3 第 15 条与 `docs/DECISIONS.md` D-32；`docs/CHANGELOG-0.6.0.md` 建立）：`docs/PLAN-W18.md`。

## 13–17. W19–W23 完成摘要（已归档，详见台账）

- 这五轮的完整摘要（来源用户原话、逐项改动、验证数字、未做项）已归档到 `docs/PLAN-W13.md`（W19 段）、`docs/STATUS.md` §3b–§3g / §3e、`docs/DECISIONS.md` D-34～D-38，**本文件只留指针与最易踩的坑**。
- **W19**（用户 m01413 七条反馈：Web 永不自动启动 / 六类 W1–W18 遗留彻底删除 / 容器标题可配置 / 搜空冷却 / openmode 补齐 / 第二配置页 `/dn config loot` / Web 文案瘦身）：`web-editor.yml` 的 `enabled` 字段整体删除，`/dn web on|off` 只管本次进程。**游戏内配置页必须「先请求后开界面」**（`CustomModularScreen.buildUI` 由父构造器调用一次、拿不到服务端数据），且**权限不足也必须回包（回空清单）**，否则界面永远打不开。
- **W20**（用户 m04977：容器打开没东西 / reset 没记录 / reset 要多两种形态）：根因是 `DnContainerScreen.render` 的 `!ClientLootSearchState.hasAny()` 门控——新开容器服务端只补发已揭示格，无历史即 0 包。**修法只判 `containerMode()`**。`POSITION_IDS` 改 `Map<PositionKey, UUID>`（维度 + 坐标），跨维度同坐标不再共用 UUID。
- **W21**（用户 m05640「搜刮要和插件的效果一样」）：改成 PhatLoots 式「开箱自动逐格揭开」，没有长按 / 进度条 / 客户端发包；单格时长按物品稀有度配在 `grid_classes.json` 的 `search_seconds`（**独立键，不塞进 `classes` 的 `[R,G,B,A]` 数组**）。删掉 4 个搜索包后注册项 76 → 72。
- **W22**（用户 m06308 + m06309）：随机铺格（Fisher-Yates，**测试不能假定内容在第 0 格**）；搜过的容器可开（`LEFTOVERS` 键 `containerId|playerId`）；**不能跳过搜索**（`pause` 不推进时间轴，保存「已走毫秒」正是原插件的 bug）；每人独立进度（三张表的键都带 `playerId`，改键格式要同步三处）；类时长优先级可调。**`containerIdOf` 必须坐标优先**——把 `player.containerMenu` 当键会把背包菜单永久绑到第一个容器，一个箱子进冷却连累别的箱子。
- **W23**（用户 m00521 性能审计，本会话禁用 `ask_user_question`，存疑只进台账）：唯一确证泄漏是 `LootSearchService` 三张容器登记表无界增长（`SEARCHED` **绝不随登记回收**，否则是刷金漏洞）。`MatchManager.instances()` 改双检锁缓存、`RaidDefinition` 构造期预计算 `teamAllowedExtractPoints`。**先写会失败的测试再改代码**，红状态靠 `check-javac` 报「找不到符号且只指向尚不存在的新方法」来造。

## 18–22. B2–B5 完成摘要（已归档，详见台账）

- 这五轮的完整摘要（来源用户原话、逐项改动、验证数字、未做项）已归档到 `docs/DECISIONS.md` D-40～D-44 与 `docs/CHANGELOG-0.6.0.md` 对应批次段，**本文件只留指针与最易踩的坑**，避免超出工作区指令预算把最新批次挤出可见区。
- **B2 门禁子系统**（2026-11-08，D-40）：`door/` 14 类 + `KeyPackMenu` + `/dn door` + 游戏内 `/dn config door`。**两个必须记住的坑**：① 钥匙包里的卡改完必须写回 NBT（`KeyPackItem.listOf` 给的是副本，`CardRef` 记 `pack` + `index`，改完 `list.set` 再 `setList`）；② **不受管的门绝不能 cancel 事件**——`store.doorAt(...)` 没命中就 return 交还原版，否则全世界的门都被吃掉。`DoorBlock.setOpen` 自带幂等 + 音效 + `gameEvent`（javap 核实），门开关一律走它。坐标一律存下半块。**受管门不要接红石**（`neighborChanged` 会覆盖）。
- **DFS 改枪台兑换规则**（2026-11-09，D-41）：`compat/dfs/` 3 类 + 2 个 Mixin + 三包 + `/dn config dfs` + Web 页。**三个坑**：① **`@Pseudo` + 字符串 `targets` + `require = 0` 是软依赖 Mixin 的唯一写法**（类字面量形式在目标类缺失时直接 `NoClassDefFoundError`）；② 字符串 `targets` 下无法 `@Shadow` 字段，只能反射读；③ **`ConfigPaths.Module` 加枚举必须同步 `ConfigPathTests` 的硬断言**，否则直接红。五个物理硬上限（`PIERCING`/`MULTISHOT`/`KNOCKBACK`/`GUN_ARMOR`/`GUN_RPM`）不受配置影响——放开等于让改枪台变作弊器。
- **B3 战局内禁用权限九类**（2026-11-10，D-42）：`MatchPermissions`（零 MC 依赖纯逻辑）+ `MatchGlobalConfig` 第 5 组 + `RaidDefinition.permissions` + `DnGate` 第三层 + `/dn perm match` + Web「战局·全局」页。`DnGate.check` 四层顺序见 §3 与 B6 摘要；**`allowsSilent` 故意不含 `inMatchAllowed`**（`ManufacturingService` 静默路径复用）；`inMatchAllowed` **每次现查不缓存**（管理员中途改动立即生效）。`RaidDefinition.toJson()` **只在非空时写 `match_permissions`**（写空对象会把战局钉死在当前全局值）。顺带修掉 `CommandDN.PERM_LABELS` 只有 8 项而循环 9 次的 `ArrayIndexOutOfBoundsException`。
- **B4 出生点三策略**（2026-11-10，D-43）：`SpawnStrategy`（`sequential`/`random`/`team`，`DEFAULT = RANDOM`）+ `SpawnAllocator.pick` 五参主入口（**旧三参保留并委托 `(RANDOM, null)`**）。**`DEFAULT` 必须是 `RANDOM`**：改成顺序会让所有既有战局在升级那一刻悄悄换掉出生点分布。**踩坑（必记）：GameTest 用例方法跑完必须显式 `helper.succeed()`** —— 只 `check(...)` 而正常返回时框架不上报，用例会挂到 `timeoutTicks` 报 `Didn't succeed or fail within 1200 ticks`（B4 首跑 4 例全红就是这原因，与业务逻辑无关）。
- **B5 撤离点自带坐标 + 刷兵独立入口**（2026-11-13，D-44）：`LeverPoint` + `Levers.hasOwnPoints()` + `ExtractLeverService` 改「自带坐标优先，没配才回落点位组」（**并删掉 `pointGroup.isBlank()` 早退**，否则自带坐标配好也被跳过）+ `ExtractCommand.leverNode()` 六个子命令 + 新建 `SpawnerCommand`（**只恢复运行入口，不含 `new/setup/set/point/group` 编辑子命令**——用户决策）。**三个坑**：① `JsonArray` 在 Gson 2.10 **没有 `clear()`** → 倒序 `remove(i)`；② lambda 里引用被重新赋值的局部变量报「必须 final」→ 提前提成 `final`；③ `Levers` 没有 `toJson()`（只有 `ExtractRequirement.toJson()`）→ 从 `point.requirement().toJson()` 取子对象。

## 23–27. B6–B10c 完成摘要（已归档，详见台账）

- 这五轮的完整摘要（来源用户原话、逐项改动、验证数字、未做项）已归档到 `docs/STATUS.md` §3m–§3r、`docs/DECISIONS.md` D-45–D-51、`docs/CHANGELOG-0.6.0.md` 对应批次段，**本文件只留指针与最易踩的坑**。
- **B6**（世界规则第 17 位 `manufacture` + 十一位接线 + 工具棒四组 + Web 门禁页）：`docs/STATUS.md` §3m / D-45。
- **B7**（游戏内通用配置编辑器：`config/schema/` 8 类 + 4 个 Cfg 包 + `GenericConfigScreen`，18 页覆盖率 100%）：`docs/STATUS.md` §3n / D-46。**自有容器界面迁 ModularUI 经 m04866 取消**（D-48）。
- **B8**（入口改造：终端 GUI 默认 P + 指令树 4 顶层 + 7 步教程 + 撤离点 HUD 箭头距离）：`docs/STATUS.md` §3o / D-47。
- **B10b**（`hooks` 静默丢数据 / `spawner_*` schema 缺失 / `rebasePath` 拼错 + 教程 `docs/GUIDE-RAID-CONFIG.md`）：`docs/STATUS.md` §3q / D-50。
- **B10c**（「加入」死锁修复 + 创造页合并为单页）：`docs/STATUS.md` §3r / D-51。

### 跨批踩坑总表（B6–B10c，不在 §3 里、但会反复踩到）

- **`check-javac` 的 `ERRORS=0` 是统计口径问题，必须看 `EXIT`。** 报「找不到符号」时 `ERRORS` 仍可能是 0。`build/check-javac.log` 是 GBK 且中文已成 `锟斤拷`（`decode('gbk', errors='replace')` 救不回来），只能靠 `'.java:' in line` 抓行号、读 ASCII 末行。
- **`RaidDefinition` 在 `com.deltanexus.system.match.raid`，不在 `match.core`。**
- **`WorldRuleService.enabled(String, WorldFeature)` 不存在**——按维度 id 查要用 `enabledByDimension(String, WorldFeature)`。
- **Minecraft 自带 gson 里 `JsonObject` / `JsonArray` 没有 `isEmpty()`**（`check-javac.py` 的独立 gson 有，`mc_gradle` 真跑报「找不到符号」）→ 一律 `size() == 0`。
- **`CfgField.integer(...)` 的范围参数是 `Integer`**，`decimal(...)` 才是 `Double`。
- **`build/classes/java/main` 会落后于源码**——覆盖率报告这类读 class 的脚本，跑前必须先 `mc_gradle compileJava`。
- **深层嵌套 `List.of(...)` 手数括号必错**（B7 在 `extract()` / `loot()` / `trade()` 连翻三次）→ 拆成私有方法，改完先跑 `python build/paren.py '<起始行片段>'`。
- **接线不能只看「有没有加判定」，要 grep 那个方法在不在调用链上——零调用 = 死代码。**（B6 第 17 位最初挂在 `ManufacturingService#openManufacture` 上，而它全仓无调用者；真实入口是 `startTask`。）
- **测试红了先问「代码错还是断言错」**：B10c 首跑红是断言在测 `start` 本该允许的行为，B10b 首跑红是测试抓出了真 bug。两种情况修法完全相反。
- **写「配置教程」这类文档必须先跑一遍真实配置再动笔**：B10b 凭 `edit` 的字段名列表推出的三处说法全是错的（`applyEdit` 的 switch 根本不认数组）。
- **切 Java 方法体用花括号深度，别用正则匹配缩进闭合括号**（方法内部有同缩进的嵌套块）。
- **复现 bug 用只读探针**（`build/ProbeHooksBug.java` / `ProbeRebase.java`）比改代码试错快得多，且能留下证据。
- **`runGameTestServer` 不能只靠 `--offline`**（缺 `net.minecraftforge:srgutils:0.4.11`）。
- **`build/patch_src.py` 的 `patch_many` 必须按文件累积应用**（第一版每条各读一次原文件，后一条覆盖前一条）。
- **`node` 不在 bash PATH**（用 `/c/Program Files/nodejs/node.exe`）。
