# DeltaNexus 0.6.0Beta 客户端 UI / 交互 / 文案 审计报告

> **审计时间**：2026-10-21
> **审计对象**：工作树中的 0.6.0Beta（W1–W13 全部未提交改动），`mod_version` 未改动
> **审计视角**：**玩家（使用者）视角**，只看「玩家会看到什么、能不能用、看得懂吗」
> **审计方式**：只读静态审计。未修改任何源码、未运行 gradle、未起游戏进程
> **与既有评审的关系**：`docs/REVIEW-0.6.0.md`（同日，双视角总评审）已覆盖正确性/管理端主线；本报告**只补客户端 UI/交互/文案层**，重叠条目在「现象」列标注 `[REVIEW 已记]`，不重复计数。

---

## 〇、范围与方法

### 范围

| # | 范围 | 实际核对内容 |
| --- | --- | --- |
| 1 | `src/main/java/com/deltanexus/system/client/**` | 79 个 Java 文件 / 16998 行：全部 Screen、HUD overlay、按键、客户端指令、解锁/解密小游戏、tooltip 渲染 |
| 2 | `src/main/resources/assets/deltanexus/lang/zh_cn.json` `en_us.json` | 各 850 键，逐键比对键集、占位符、ASCII/CJK 混入 |
| 3 | 玩家可见的服务端消息 | `network/packet/**`、`bullet/**`、`ballistic/**`、`tool/**`、`match/**`、`loot/**`、`extract/**`、`container/**`、`grid/**` 里的 `Component.translatable` / `displayClientMessage` / `sendSystemMessage` |

### 方法（全部可复现）

脚本都在 `build/audit_scripts/`（审计产物，非源码），输出在 `build/audit-*.txt`：

| 脚本 | 做什么 | 关键结果 |
| --- | --- | --- |
| `terms.py` | 40 个候选术语在 zh_cn 里的命中数与样例 | 术语分布见 §二 |
| `deadkeys.py` | ①代码引用但 lang 缺失的键前缀 ②lang 里无人引用的死键 | 7 个片段 0 命中→逐一核实全是动态拼接/非界面，**真裸键 0 个**；死键 53 个 |
| `en_literals.py` | ①`.literal("…")` 纯 ASCII 串 ②zh/en 占位符个数比对 ③zh 值含拉丁词 | ASCII 串全部是指令字面量；**占位符 zh≠en = 0**；zh 含拉丁词 81 条 |
| `cjk_literals.py` | `.literal("…")` 含中文的串 | 83 处全在服务端管理回执 |
| `cjk_any.py` | **client 包任意字符串字面量**含中文（含经变量传给 `Component.literal` 的） | 76 行：日志/异常 ~40 行、`translatableWithFallback` 兜底 10 行（键存在→不显示）、写盘配置的注释 14 行、**玩家可见 12 行**（见 P1-11 / P1-19 / P2-12） |
| `client_keys.py` | client 包引用的 266 个 lang 键 → zh/en 值 + 引用位置 | 无一缺失 |
| `argcount.py` | **调用点实参个数 vs lang 占位符个数**（本次审计的主发现） | 7 处不匹配，见 P0-1 |
| `dynamic_keys.py` | 动态拼接键族（`gui.dn.match.phase.*` 等 9 族）覆盖度 | 9 族全部齐全 |

### 先说好的（避免过度否定）

- **绝大部分界面文案走 lang**：client 包引用的 266 个键全部在 zh/en 里存在；76 行含中文的客户端字面量里，只有 12 行真正会被玩家看到（长句提示 0 处，都是单词级：`穿透`／`堆`／`容器`／`/dnpoints` 回显），见 P1-11 / P1-19 / P2-12。
- **zh_cn 与 en_us 键集完全一致**（850/850，多/少各 0），**占位符个数 zh≠en = 0**，en_us 里中文 0 条。
- **动态键族无缺口**：`gui.dn.match.phase.` 7 键（6 阶段 + unknown）、`hud.dn.element.` 4/4、`gui.dn.hud.anchor.` 4/4、`gui.dn.gear.` 6、`gui.dn.currency.` 5、`gui.dn.lock.hint.` 3、`gui.dn.match.type.` 3。
- **静态层面无裸键**：`deadkeys.py` 对「代码引用但 lang 缺失」的扫描真命中 0（7 个片段全是动态拼接）。但**动态键在真实数据下仍会退化成裸键**：撤离点 `display_name`（P1-3）与 InfiniVerse 动态维度（P1-16）——静态扫描扫不到，只能靠运行时。

---

## 一、问题清单

> 严重度：**P0 阻断**（玩家拿不到信息 / 功能不可用）｜**P1 影响体验**（能用但难受、困惑、误导）｜**P2 打磨**
> 所有位置均为本次实际读到的 `file:line`。

| 编号 | 严重度 | 位置(file:line) | 现象 | 建议（可执行） |
| --- | --- | --- | --- | --- |
| **P0-1** | P0 | `client/match/ClientRaidCommand.java:105,112,120,137,153,177,219`；`lang/zh_cn.json:369,372,373,375,420,421,425` | **`/dn raid` 的 7 处回执，实参个数与 lang 占位符个数全部不匹配**：①`:219` `Component.translatable("msg.dn.match.prefix", message)` 但 `msg.dn.match.prefix`=`"战局 ▸ "` **无 `%s`** → 正文被当多余参数丢弃，玩家只看到一行「战局 ▸」；②`:105` header 传 0 参、键里有 1 个 `%s`；③`:112` list.line 传 4 参、键里 6 个 `%s`；④`:120` list.self 传 1 参、键里 3 个 `%s`；⑤`:137/153/177` 传 0 参、键里各 1 个 `%s`。`String.format` 参数不足会抛 `MissingFormatArgumentException`（即使被兜底，该行也退化成空白/原样），参数多余则静默丢弃 | 立即修：①`reply()` 改成 `Component.translatable("msg.dn.match.prefix").append(message)`，并给 `msg.dn.match.prefix` 加 `%s` 二选一；②按「实参个数 = 占位符个数」逐个补齐（header 传 `type` 名、list.self 传 id+阶段+人数、join.already/join.request/leave.ok 传 id）。**并把 `argcount.py` 这类检查纳入交付前脚本**（见 §四） |
| **P1-1** | P1 | `client/hud/DnHudOverlay.java:211-215`；`lang/zh_cn.json:686` | HUD 顶栏第一个字段是 `ClientMatchState.selfMatchId()`（战局内部 id，如 `example_raid`），格式键 `gui.dn.hud.header = "%s · %s · %s · %s"` **一个标签词都没有**，玩家看到的是「英文 id · 进行中 · 05:00 · -」，既中英混合又看不出每格是什么 `[REVIEW 已记 P1-1]` | ①改传大厅缓存的 `displayName()`（缺回退 id）；②格式键补标签：`战局 %s · %s · 剩余 %s · 队伍 %s` |
| **P1-2** | P1 | `client/match/ClientRaidCommand.java:63-65,112-116,191-192` | `/dn raid join <id>` 只能按**内部 id** 加入，但 `/dn raid list` 每行只打印 `entry.displayName()`（displayName + 状态 + 人数 + 倒计时），**列表里从不显示 id** → 玩家看完列表也拿不到能用来 join 的参数，指令路径实际不可用 | 列表行加序号（`/dn raid join 2`）或直接回显 id；`join` 支持按 displayName 前缀匹配。更省事：`/dn raid join` 无参时打开大厅界面 |
| **P1-3** | P1 | `extract/ExtractPoint.java:28,171-172,351`；`client/hud/DnHudOverlay.java:253-258`；`client/gui/ExtractHudOverlay.java:184-193` | 撤离点 `display_name` 仍是**翻译键**：`DISPLAY_KEY_PREFIX = "match.extract."`（`:28`），未填时用 `match.extract.<id>`（`:171-172`），**写回配置时也写这个键**（`:351`）→ 管理端新建的点位永远带一个 lang 里不存在的键；两处渲染（统一 HUD `:253-258`、回退用的旧 overlay `:184-193`）都用裸 `Component.translatable(key)` 无 fallback → 玩家看到 `match.extract.example` 原文 `[REVIEW 判 P0-3]` | 与 W13 #13「名字写字面量」决策对齐：`ExtractPoint` 改字面量（旧键按 `MatchNames` 规则回退 id）；`DnHudOverlay` 与 `ExtractHudOverlay` 两处都用 `translatableWithFallback(key, pointId)` 兜底（各一行，先止血） |
| **P1-4** | P1 | `client/KeyBindings.java:31-32,35-36,39-40,47-48,59-61`；`lang/zh_cn.json:184` | 仓库/工作台/特勤处/交易行/HUD 编辑器**5 个入口默认未绑定**（`InputConstants.UNKNOWN`），而 `msg.dn.help.open` 还在写「打开仓库（B 键）／特勤处（V 键）／工作台总览（G 键）」→ 玩家按 B/V/G 毫无反应，以为功能坏了 `[REVIEW 已记 P0-2/P1-3]` | ①给仓库/工作台补默认键（B/G）；②help 改成「默认未绑定，可在 选项→控制→三角联结 绑定」；③两处必须同时改，否则又是一次说谎 |
| **P1-5** | P1 | `client/KeyBindings.java:43-44,72-73,111-120` | `ROTATE_ITEM`（旋转物品）与 `BULLET_RELOAD`（换弹）**默认同为 R**，`checkConflicts()` 把它俩写进豁免名单（`:111-116`），冲突时只写一行日志（`:118-120`），玩家**在游戏里永远不会被告知** | 保持双绑可以（场景互斥），但要在按键设置描述里写清「仅背包界面 / 仅持枪时生效」；`checkConflicts` 对真正冲突保留聊天提示 |
| **P1-6** | P1 | `client/bullet/BulletReloadKeyHandler.java:161-182`（`:174`） | TACZ 已安装时，DN **直接把玩家的 TACZ 换弹键 `setKeyModifierAndCode(NONE, UNKNOWN)` 解绑**，只写一句客户端日志（`DeltaNexus.LOGGER.info`，玩家看不到）。玩家进「选项→控制」会看到自己 TACZ 的换弹键变成「未绑定」，无任何解释 | 保留接管，但：①首次接管时给玩家一条聊天/动作栏提示（"TACZ 换弹键已由三角联结接管：短按换弹、长按开轮盘"）；②或改绑到 TACZ 未占用键并在控制菜单描述里注明 |
| **P1-7** | P1 | `client/gui/MatchLobbyScreen.java:254-260`；`lang/zh_cn.json:343,344` | 大厅空状态只有「暂无战局／等待服务端下发战局列表」→ 服务端真没战局时玩家只能干等，**没有下一步**（去 Web 编辑器启用、或用 `/dn raid create`） | 空状态第二行改成「没有可用战局：请联系管理员在 Web 编辑器启用，或 `/dn raid create <id>` 新建」；并为「未加载/正在查询」给第三态文案，别让玩家分不清「空」和「还没到」 |
| **P1-8** | P1 | `client/gui/ToolSelectScreen.java:296-308,322-333`；`lang/zh_cn.json:739` | 配置辅助物品是**多步流程**（撤离点→编辑菜单→形状/需求/时间；刷兵→录入模式；爆破→点位组；世界规则→维度→功能），但**没有「返回上一步」**，Esc 直接退出整个流程从头再来；撤离点「形状／需求／时间／启用」四项揉在一个菜单行里 | 加「← 上一步」（Backspace/右键）与面包屑标题（如 `撤离点 › 需求 (2/4)`）；撤离点编辑菜单拆成「形状 ▸ / 需求 ▸ / 时间 ▸ / 启用 ✓」四行 |
| **P1-9** | P1 | `client/gui/ToolSelectScreen.java:208-221,250-264` | 选择列表右侧用灰字画**原始 id**（`factory_lockers`、`bomb_site_a` 之类），且 `labelOf()` 翻译失败时**直接用 raw id 当标题** → 玩家看到内部注册名，暴露实现细节且不可读 | 右侧改画「维度 + 点位组人数」等有用信息；`labelOf()` 失败时回退到「未命名（id）」而不是裸 id |
| **P1-10** | P1 | `client/hud/HudEditorScreen.java:62-63,120-123,140,172,209,212` | HUD 编辑器：①`0x88000000` 遮罩先盖全屏再画面板，而 HUD 在 HUD 层，**编辑时看不到 HUD 本身** → 无实时预览；②偏移行**点一下就归零**，无确认；③步进按钮 x 硬编码 `TEXT_LEFT+130/+150`，标签变长就压住「-」；④翻页间隔硬拼英文单位 `+ "s"`（`:172`） | ①遮罩改为不覆盖 HUD 区域（或编辑时把 HUD 画到面板旁边做预览）；②偏移行改为「点击进入微调，Esc 取消」；③按钮用 `panelX + PANEL_W - PAD - BTN_W` 相对定位；④单位走 lang 键 `gui.dn.hud.seconds = %s 秒` |
| **P1-11** | P1 | `bullet/BulletText.java:64-69`；`lang/zh_cn.json:638`；`client/gui/BulletLevelWheelScreen.java:172-175`；`client/hud/DnHudOverlay.java:353-355` | **同一组子弹数值有三套文案且顺序不同**：lang 键 `gui.dn.bullet.stats = 穿透 %s · 护甲伤害 %s · 肉伤 %s`（穿透/护甲/肉伤）；`BulletText.multiplierSummary()` 硬编码 `"肉伤 … / 护甲 …"`（肉伤在前，且返回 String 无法本地化）；轮盘又是 `"穿透 …   肉伤 …   护甲 …"`（穿透/肉伤/护甲）→ 玩家在 tooltip、HUD、轮盘三处对照会读错 | 收敛成一处：全部走 `gui.dn.bullet.stats`（或新增 `gui.dn.bullet.stats.short`），`multiplierSummary()` 改成返回 `Component`；轮盘顺序与 lang 一致 |
| **P1-12** | P1 | `client/gui/BulletLevelHudOverlay.java:105-107`；`lang/zh_cn.json:727` | 「换弹中… 1.5s」：中文界面里硬拼英文单位 `s`（`Component.literal(" " + remain + "s")`），同一功能的撤离倒计时用的是「秒」（`gui.dn.extract.counting = 撤离中 %s 秒`） | 新增 `gui.dn.bullet.reloading_seconds = 换弹中… %s 秒`（en: `Reloading %s s`），删掉拼接 |
| **P1-13** | P1 | `client/gui/BulletLevelHudOverlay.java:114-127`；`client/gui/BulletLevelWheelScreen.java:232-245` | 弹种名是把物品注册名去掉命名空间、去掉 `ammo_` 前缀后**直接显示**（`tacz:ammo_9mm` → `9mm`，`tacz:308` → `308`）→ 界面出现 `[308]`、`[9mm]` 这类英文缩写，且与 lang 完全脱钩 `[REVIEW 已记 P1-1]` | `bullets.json` 的 tier 条目加可选 `display_name`（中英），缺省时再回退 id 短名 |
| **P1-14** | P1 | `tool/ToolStickItem.java:1047-1066,1070-1080`；`lang/zh_cn.json:831` | 9 根标记棒**共用同一条 tooltip**（`:1064`「手持右键选择目标，再对目标方块右键应用」），其中 **5 种模式还没有状态行**（`stateLine()` 只覆盖 `EXTRACT/SPAWNER_POINT/WORLD_RULE/TELEPORT`）；更严重的是 `stateLine()` 返回**硬编码中文**（「形状：」「启用/停用」「录入：矩形区域（步长 …）」），再塞进 `tooltip.dn.tool.state = "%s"` → **英文客户端看到中文** `[REVIEW 已记 P1-2]` | ①每个 mode 一行专属说明（写哪个 json、右键空气/方块各做什么）；②`stateLine()` 改 lang 键（`tooltip.dn.tool.state.extract` 等）；③补齐 5 种模式状态行 |
| **P1-15** | P1 | `client/gui/MatchLobbyScreen.java:58-59,147-148`；`client/gui/DnUiLayout.java:46`；`client/gui/ComputerDecryptScreen.java:95-96`；`client/gui/SafeLockScreen.java:105-106`；`client/hud/HudEditorScreen.java:62-63` | 多处面板用 `(width - PANEL_W)/2` **硬居中且不夹取视口**：大厅 440×260、仓库/背包 328×300（`MAIN_PANEL_H=300`）、解密 330×220、保险箱 330×211、HUD 编辑器 320×~190。MC 逻辑视口下限是 320×240，因此 1280×720 在 GUI scale 3（逻辑 426×240）、1366×768 在 scale 3（逻辑 455×256）都会**溢出/截断** | 抄本项目现成的正确做法：`client/gui/TradeScreen.java:637-639` `Math.min(520, width-40)` / `Math.max(8, ...)`，`SpecialOpsScreen.java:77-79` 同理。至少把「面板宽高」夹到 `width-8 / height-8`，并把内容改为滚动 |
| **P1-16** | P1 | `client/hud/DnHudOverlay.java:318-321` | `Component.translatable("dimension." + dimension.replace(':','.'))`：原版维度有键，但**InfiniVerse 动态维度（`infiverse:xxx`）没有对应 lang 键** → HUD「世界状态」行显示裸键 `dimension.infiverse.xxx`。项目支持动态维度（`match/global.json` 的 `world.dynamic_dimensions`） | 改为 `translatableWithFallback(key, dimension)`，无键时显示 `infiverse:xxx`（可读的注册名）而不是 `dimension.infiverse.xxx` |
| **P1-17** | P1 | `lang/zh_cn.json:639` | `gui.dn.bullet.hint = 左 Alt 切换子弹等级` —— **把默认键位写死进文案**。玩家改键后文案说谎；`CYCLE_BULLET` 实际是 `GLFW_KEY_LEFT_ALT`（`KeyBindings.java:55-56`） | 改成「切换子弹等级」（不带键名），键位统一在控制菜单看；同理清理其它硬写键名的文案 |
| **P1-18** | P1 | `client/KeyBindings.java:51-52`；`client/` 无任何登录提示（`PlayerLoggedInEvent` 仅在 `capability/CapabilityAttacher.java:364`、`compat/tacz/TaczBulletEvents.java:309` 用于数据同步） | **首次进服零引导**：唯一有默认键的入口是 M（大厅），但没有任何欢迎/提示告诉玩家「按 M 打开战局大厅」「仓库要在控制里绑定」 | 首次登录（`ClientPlayerNetworkEvent.LoggingIn` + 本地标记）发一条可点击的动作栏/聊天提示，文案里带 `/dn help` |
| **P1-19** | P1 | `client/points/PointMarkersClientCommand.java:60,64-68,73,89`（`:92-97` `reply()` → `Component.literal(text)`） | 点位标记的客户端指令 `/dnpoints [local|status|clear]` **全部回显是硬编码中文**（「点位（本地）：隐藏」「点位缓存：%s 条…」），不经 lang，英文玩家看到中文；而且它是**独立于 `/dn` 的第二个指令根**（`@Mod.EventBusSubscriber` 在 `:43` 自注册，`DnClientCommands.java:42-47` 里没有它），类注释自称「避免改别人的文件」，**README/HANDOVER 里 0 处提及**（`grep -rn dnpoints --include=*.md` 无命中）→ 玩家/管理员根本发现不了，也无键位 | ①回显迁到 lang 键（`msg.dn.points.*`）；②并入 `/dn` 树（`/dn points local|status|clear`）并在 `msg.dn.help` 留一行；③若要给玩家用，就在 `KeyBindings` 加一个默认未绑定的开关键并把 `consumeClick()` 接到 `requestServerToggle()`（类注释已列接线点） |
| **P2-1** | P2 | `client/gui/BulletLevelWheelScreen.java:160-166` | 无悬停时把 `gui.dn.bullet.wheel.hint` **同一行画两遍**（`:162` 作为 levelLine，`:165` 再画一次），出现上下两行重复提示 | 无悬停时只画一次；或第一行改成「未选中」灰字 |
| **P2-2** | P2 | `client/gui/BulletLevelWheelScreen.java:282-292` | **松开换弹键就确认换弹**（`:288-291`）。玩家误触长按、只想看看有什么子弹，松手就把弹换了 | 增加「松开=取消」模式（配置项 `reload_wheel_release_action = confirm/cancel`），或要求点击徽章才算确认 |
| **P2-3** | P2 | `client/gui/BulletLevelWheelScreen.java:202,211` | 未拥有条目只用**颜色**区分（`COLOR_BADGE_LOCKED`/`COLOR_LOCKED_TEXT`），没有锁形图标/文字标记，色觉障碍玩家分不出「没有」和「暗色」 | 未拥有条目叠一个小锁图标或 `x` 角标 |
| **P2-4** | P2 | `client/gui/MatchLobbyScreen.java:50-52,427-441` | 大厅的键位（R 刷新 / TAB 切页 / Esc 关闭）只写在类 javadoc 里，**界面上一个提示都没有**（底部 5 个按钮也没写快捷键） | 底部加一行灰字「R 刷新 · TAB 切页 · ESC 关闭」 |
| **P2-5** | P2 | `client/gui/MatchLobbyScreen.java:620-630` | `typeLabel()` / `typeBadge()` **全项目零调用**（唯一引用是自身 `:629`），连带 `gui.dn.match.type.raid = 摸金`（`:359`）永远不会显示 → 「摸金」目前只活在 lang 和 OP 聊天里 | 要么在页签/标题用上（顺带解决 §二 术语问题），要么删掉这对方法与 3 个 `match.type.*` 键 |
| **P2-6** | P2 | `client/gui/ExtractHudOverlay.java:56-61` | 撤离 HUD 为了避开战局 HUD，**镜像复制**了对方的私有常量（`MATCH_HUD_HEADER_H=14/LINE_H=10/BOTTOM_PAD=2/MAX_LINES=4`）并自己推算 y —— 改任一侧布局，另一侧必错位 | 把布局常量提到 `DnUiLayout` 共享；两 overlay 之间改为查询对方 `height()` |
| **P2-7** | P2 | `client/hud/DnHudConfig.java:86`；三套 overlay | `unified` 默认 true，但 `false` 时回退到 Match/Extract/Bullet 三个独立 overlay（`client/gui/MatchHudOverlay.java:42-47,95-96`、`ExtractHudOverlay.java:42-61`、`BulletLevelHudOverlay.java:39-45,85-86`）→ 两套布局逻辑长期双维护 | 保留回退但标注 deprecated，0.7 收敛到一套（见 §四） |
| **P2-8** | P2 | `lang/zh_cn.json:595` | `gui.dn.loot.hint = 长按 0.1 秒搜索槽位` —— 0.1 秒不叫「长按」，玩家会以为要按住；同屏 `gui.dn.lock.tip` 写的「长按」是真的要按住 | 改成「点击搜索槽位（0.1 秒）」或直接「轻点搜索」 |
| **P2-9** | P2 | `lang/zh_cn.json`（死键 53 条） | 无人引用的残留键，含 `gui.dn.bullet.level = 子弹等级：%s`（`:637`，已被 HUD 行取代）、`gui.dn.lock.off`、`gui.dn.decrypt.unlimited`、`gui.dn.armor`、`gui.dn.config.mode_online/offline` | 一次性清理（脚本判死键后人工确认），中英同步删 |
| **P2-10** | P2 | `server/CommandDN.java:79-88,94-95,101-102,148,1260,1712,1717,1775,1780,1817,1879,2114`；`server/GearCommand.java:81-175`；`server/LoreCommand.java:50-276`；`server/TradeAdminHandler.java:326-1014`；`server/GearService.java:98`；`spawner/SpawnerService.java:226` | **83 处服务端回执硬编码中文**（`Component.literal("§c请手持要登记为装备的物品")` 等），英文管理员永远看到中文。`[REVIEW 已记，但只数了 9 处]` | 与玩家无关的管理回执可放低优先级，但既然 en_us 想做成可用语言，建议至少把 `/dn help` 引用到的与 `GearCommand`/`LoreCommand` 的报错迁到 lang |
| **P2-11** | P2 | 见 §二 | 术语一词多叫：仓库/仓储、保险箱/安全箱、特勤处/特殊工作台、网格背包/格式背包、指令/命令、弹甲残留、摸金/搜打撤/对局 | 按 §二 对照表统一 |
| **P2-12** | P2 | `client/gui/WarehouseScreen.java:995,1039`；`client/gui/GearWindowOverlay.java:95` | 还有 2 处玩家可见的硬编码中文：出售模式下整堆槽位角标画 **"堆"**（`:995`、`:1039`，0.5 缩放的小字），装备窗口无装备时标题写 **"容器"**（`:95`）→ 英文客户端出现中文，且「堆」这个字在半倍缩放里几乎认不出 | 角标改 `×N`（数字不翻译）或 `gui.dn.stack_all = 全部`；窗口标题走 `gui.dn.gear.window_container`（zh「容器」/en「Container」） |

**计数：P0 = 1，P1 = 19，P2 = 12，合计 32 条。**

---

## 二、中英混合与术语统一

### 2.1 中英混合（按玩家可见程度排序）

| 现象 | 位置 | 玩家看到什么 | 建议 |
| --- | --- | --- | --- |
| HUD 顶栏无标签、首格是内部 id | `client/hud/DnHudOverlay.java:211-215`，`lang/zh_cn.json:686` | `example_raid · 进行中 · 05:00 · -` | displayName + 加中文标签 |
| 弹种英文缩写 | `BulletLevelHudOverlay.java:114-127`、`BulletLevelWheelScreen.java:232-245` | `[308] 3级弹`、`[9mm]` | `bullets.json` 加 `display_name` |
| 秒数单位混排 | `BulletLevelHudOverlay.java:105-107` vs `lang:727` / `lang:457` | 「换弹中… 1.5s」但撤离写「撤离中 3 秒」 | 统一 `%s 秒` |
| 列表右栏原始 id | `ToolSelectScreen.java:208-221,250-264` | `factory_lockers` | 改中文说明，id 只在 tooltip 里 |
| **英文客户端看到中文** | `tool/ToolStickItem.java:1070-1080` + `lang:831`（`tooltip.dn.tool.state = "%s"`） | `形状：box · 启用 · 需求：lever` | `stateLine()` 改 lang 键 |
| 动态维度裸键 | `client/hud/DnHudOverlay.java:318-321` | `dimension.infiverse.xxx` | 加 fallback |
| 撤离点名回退裸键 | `extract/ExtractPoint.java:171-172,351`；`client/hud/DnHudOverlay.java:253-258`；`client/gui/ExtractHudOverlay.java:184-193` | `match.extract.example` | 改字面量 + 两处 fallback（P1-3） |
| 管理回执硬编码中文 | 83 处（见 P2-10） | 英文管理员看到中文 | 迁 lang（低优先） |
| 客户端指令回显硬编码中文 | `client/points/PointMarkersClientCommand.java:60,64-68,73,89` | `/dnpoints` 的输出全中文 | 迁 lang + 并入 `/dn`（P1-19） |
| 界面上残留的中文词 | `client/gui/WarehouseScreen.java:995,1039`（「堆」角标）、`client/gui/GearWindowOverlay.java:95`（「容器」标题）、`client/gui/BulletLevelHudOverlay.java:94`（「穿透」） | 英文客户端出现单个中文词 | 迁 lang（P1-11 / P2-12） |
| 默认键位写进文案 | `lang:639`、`lang:184` | 「左 Alt 切换子弹等级」「（B 键）」 | 文案不带键名，键位只看控制菜单 |

> **合理保留、不建议翻译的英文**：`gui.dn.currency.vault = Vault`（`:39`，经济系统的专有名词，与同名经济服务端的品牌一致）、`PlayerPoints`、`NBT`、`Shift`、`%ss` 里的 `s`（英文界面下正确）。这类 81 条含拉丁词的 zh 条目多数无需动。

### 2.2 术语对照表（现有 → 建议，含出现位置）

| 概念 | 现有叫法（出现位置） | 建议统一 | 理由 |
| --- | --- | --- | --- |
| 战局总称 | **战局**（`lang` 68 处，如 `gui.dn.match.title`、`msg.dn.match.*` 全族）/ **对局**（`msg.dn.bomb.plant.fail.not_in_match`「你不在爆破对局中」、`gui.dn.bomb.hud.phase.match_end`「对局结束」） | **战局**（统称）；`搜打撤` / `爆破` 作具体玩法 | 68:2，跟多数走；「对局」只出现在爆破两处，属漏改 |
| 搜打撤玩法 | **搜打撤**（5：`gui.dn.raid.title`=`搜打撤大厅` `:832`、`gui.dn.match.tab.raid`=`搜打撤` `:842`、`gui.dn.tool.feature.raid`、`msg.dn.world.system.raid`、`msg.dn.world.help`）/ **摸金**（3：`gui.dn.match.type.raid`=`摸金` `:359`、`msg.dn.match.admin.raid.list.header`=`摸金战局定义 %s 个` `:381`、`msg.dn.match.admin.no_permission`） | **搜打撤** | 「摸金」是同一玩法的黑话叫法；`typeLabel()` 零调用（P2-5），「摸金」实际只在 OP 聊天里出现，改起来零风险 |
| 爆破玩法 | **爆破**（一致） | 保持 | — |
| 子弹 | **子弹**（11）/ **弹药**（12）/ **弹种**（0，代码注释里才用）/ **弹甲**（4，旧词） | 物品叫**子弹**；配置/系统叫**弹药分级**；**停用「弹甲」** | `msg.dn.ballistic.admin.reload.ok`=`弹甲配置已重载` `:610`、`gui.dn.tool.feature.ballistic`=`弹甲系统` `:792` 与新词 `子弹分级`/`弹药分级`（`gui.dn.tool.feature.bullet`、`tooltip.dn.ballistic.ammo`=`弹药分级 %s` `:600`）并存 |
| 换弹动作 | **换弹**（`gui.dn.bullet.reloading`=`换弹中…` `:727`、`gui.dn.bullet.hint`）/ **压弹**（`msg.dn.bullet.reload.done`=`压弹完成` `:850`、`msg.dn.bullet.reload.started`=`开始压弹，预计 %s 秒` `:851`） | **换弹**（动作）、**弹匣**（容器） | 同一动作两套词，且聊天里是「压弹」、HUD 上是「换弹」，玩家会以为是两种操作；弹夹 0 处（好） |
| 仓库 | **仓库**（29）/ **仓储**（0） | **仓库** | 已统一，保持（审计确认无「仓储」） |
| 安全箱 vs 保险箱 | **安全箱**（36，`gui.dn.safe_box` `:34`、`gui.dn.safe.*` 升级族）；**保险箱**（4，`gui.dn.lock.title`=`保险箱 · 密码锁` `:280`、`gui.dn.lock.opened`、`gui.dn.lock.auto_opened`、`gui.dn.lock.source.network.title` `:592`） | 仓库位叫**安全箱**；解谜容器叫**保险箱**（两者是不同东西，但需在文案里区分） | 名字太像，玩家会以为仓库里的安全箱要解密码。建议 `gui.dn.lock.title` 改「保险箱解谜 · 密码锁」，并在 `gui.dn.safe_box` tooltip 注明「安全箱 ≠ 保险箱」 |
| 特勤处 | **特勤处**（6，`gui.dn.special.title` `:30`、`key.dn.open_special`、`msg.dn.perm.denied.special`、`msg.dn.help`、`msg.dn.help.open`、`msg.dn.permission.type.special`）/ **特殊工作台**（1，`gui.dn.tool.feature.special` `:783`） | **特勤处** | 同一功能的权限名与标记棒功能名不一致 |
| 网格背包 | **格式背包**（9：`msg.dn.help.info` `:189`、`msg.dn.grid.size_set` `:195`、`size_removed` `:196`、`size_not_found`、`size_invalid`、`no_held` `:199` 等）/ **网格背包**（1，`gui.dn.tool.feature.grid` `:787`）/ **格子背包**（1，`msg.dn.help`） | **网格背包** | 「格式背包」是明显错词（应为网格/格子），但占了 9 处且都在玩家可见的 success/fail 消息里 |
| 指令 | **指令**（2：`msg.dn.help`、`msg.dn.tool.select.net.missing`）/ **命令**（6：`gui.dn.lock.source.command_password`、`command_hint`、`gui.dn.decrypt.source.command`、`msg.dn.match.admin.no_permission`、`msg.dn.extract.admin.pos.no_player` `:439`、`msg.dn.container.give.no_player`） | **指令** | 数量上「命令」反而多（6:2），但玩家最先看的 `/dn help` 用「指令」，且「指令」是本项目文档（README/HANDOVER）的既有用词 → 改 6 处「命令」，不改 help |
| 标记棒 | **标记棒**（8，7 种物品名 + `msg.dn.help`）/ 2 种叫 **X棒**（`item.deltanexus.loot_roll_stick`=`战利品试抽棒` `:748`、`value_stick`=`物品价值查询棒` `:749`） | 9 种统一「**X 标记棒**」（如「战利品试抽标记棒」「价值查询标记棒」） | 创造页并排时后缀不一致会显得像两类物品 |
| 锁定/解密 | **解谜**（7，`msg.dn.puzzle.fail.*` 一族 + `msg.dn.container.give.ok`）/ **解密**（3，`gui.dn.decrypt.title`=`电脑 · 解密`、`msg.dn.decrypt.open`、`gui.dn.decrypt.source.network.title`）/ **密码锁**（4：`gui.dn.lock.title`、`msg.dn.lock.open`、`msg.dn.lock.password`、`gui.dn.lock.source.network.title`） | 玩家界面用**解密**（电脑）、**密码锁**（保险箱）；`puzzle.*` 是容器解谜的统称，可保留在管理侧 | 玩家面只需「解密 / 密码锁」两个词 |

---

## 三、玩家 Top 10 优先改进（按 收益/成本 排序）

| # | 改进 | 对应条目 | 收益 | 成本 | 备注 |
| --- | --- | --- | --- | --- | --- |
| 1 | 修 `/dn raid` 7 处回执格式化参数 | P0-1 | **极高**（现在指令回执全是空壳/报错） | 极低（1 文件 ~10 行） | 建议先做，且顺手加进交付前脚本 |
| 2 | 补默认键 + 修 help 里的「B/V/G」 | P1-4 | 极高（新玩家第一个卡点） | 极低（1 文件 + 1 lang 键） | 两者必须同改 |
| 3 | HUD 顶栏与大厅用 display_name、补标签 | P1-1 | 高（第一眼观感） | 低 | 大厅已缓存 displayName，无需改协议 |
| 4 | 大厅空状态给「下一步」 | P1-7 | 高（避免玩家干等/以为坏了） | 极低（改 1 条 lang） | — |
| 5 | 9 根标记棒 tooltip 分模式 + stateLine 本地化 | P1-14 | 高（9 件物品的主要识别手段） | 低（9 条 lang + 1 处 switch） | 顺带解决 en 玩家看中文 |
| 6 | 子弹数值文案收敛成一套 | P1-11/12/13 | 高（数值读错=影响玩法判断） | 中（3 个文件 + 1 条 lang） | 先统一顺序，再统一单位 |
| 7 | 面板尺寸 clamp 到视口 | P1-15 | 中高（小窗/高缩放玩家直接不可用） | 低（5 处 `Math.min`） | 直接抄 `TradeScreen.java:637-639` |
| 8 | ToolSelect 加「上一步」+ 右栏去掉 raw id | P1-8/9 | 中（多步配置流最大摩擦点） | 中（1 文件 + 4 条 lang） | — |
| 9 | HUD 编辑器实时预览 | P1-10 | 中（调位置靠盲猜） | 中 | 可与 P2-6 合并做布局重构 |
| 10 | 首次进服一条引导提示 | P1-18 | 中（留存/上手） | 低 | 带 `/dn help` |

> 前 4 项加起来不到一天，且都是「改文案/改默认值」级别，**建议 0.6.0Beta 发版前就做**（第 1 项属于必修）。

---

## 四、明确不建议改的（避免过度设计）

1. **不要给每个按钮补 tooltip**。UI 全是自绘（`DnUiTheme`/`DnPanelTheme`），按钮本身有文字标签，逐个加 tooltip 只会增加维护面；只在「图标按钮 / 含义不明」（如 `-`/`+` 步进、锚点循环）上保留即可。
2. **不要现在删三套独立 overlay（`MatchHudOverlay`/`ExtractHudOverlay`/`BulletLevelHudOverlay`）**。`unified=false` 是回退保障（`DnHudConfig.java:86`），等 0.7 统一 HUD 稳定一版再删；当前只需把共享常量提到 `DnUiLayout`（P2-6）。
3. **不要合并 9 根标记棒为 1 根**。`ToolStickItem` 的 NBT 语义（`dn.tool.*`）已被服主存档与 `/dn tool` 指令依赖，合并的迁移成本 > 收益；分组命名 + 分模式 tooltip（P1-14）已够。
4. **不要重构 `/dn` 的 27 个子命令**。服主脚本在依赖它；只加一份「常见任务 → 指令」路线图（属于 REVIEW P1-1，不在本报告范围）。
5. **不要为了消冲突把 ROTATE_ITEM / BULLET_RELOAD 拆成两个键**。两者场景互斥（背包界面 vs 持枪），改默认键反而伤肌肉记忆；写清描述即可（P1-5）。
6. **不要翻译专有名词**（`Vault`、`PlayerPoints`、`NBT`、`Shift`、TACZ 的 ammo id）。zh 里这 81 条含拉丁词的条目多数是正确写法，逐条「翻译」反而是倒退。
7. **不要给 HUD 加小地图/雷达/击杀提示**。超出本轮范围，且与「信息密度已经偏高」（REVIEW P1-5）的方向相反。
8. **不要把 `gui.dn.lock.hint.*`（无/当前列/全部）之类 3 键微族改成动态拼接**。现在这样正好，动态拼接才是裸键来源。

---

## 附：本次审计的复现命令

```bash
cd /c/CodeSpace/Java/DeltaNexus
PYTHONIOENCODING=utf-8 python build/audit_scripts/argcount.py     > build/audit-argcount.txt
PYTHONIOENCODING=utf-8 python build/audit_scripts/deadkeys.py     > build/audit-deadkeys.txt
PYTHONIOENCODING=utf-8 python build/audit_scripts/en_literals.py  > build/audit-en-lit.txt
PYTHONIOENCODING=utf-8 python build/audit_scripts/cjk_literals.py > build/audit-cjk-lit.txt
PYTHONIOENCODING=utf-8 python build/audit_scripts/cjk_any.py      > build/audit-cjk-any.txt
PYTHONIOENCODING=utf-8 python build/audit_scripts/client_keys.py  > build/audit-client-keys.txt
PYTHONIOENCODING=utf-8 python build/audit_scripts/dynamic_keys.py > build/audit-dynkeys.txt
PYTHONIOENCODING=utf-8 python build/audit_scripts/terms.py        > build/audit-terms.txt
```

> 注：Windows 控制台是 GBK，必须带 `PYTHONIOENCODING=utf-8`，否则中文输出落盘即乱码。

> **建议把 `argcount.py` 加进交付自检**（AGENTS.md §6「无界面裸键」之后补一条「占位符与实参个数一致」）：它发现的正是 `check-javac` 与 GameTest 都覆盖不到、而玩家一眼就会撞上的问题。
