# DeltaNexus 0.6.0Beta 审计：管理员 / 服主视角（指令 · Web 编辑器 · 配置 · 文档）

| 项 | 内容 |
| --- | --- |
| 审计时间 | 2026-10-21 |
| 审计对象 | 工作树（未提交改动）+ `run/config/deltanexus/**` 实际文件；版本 `0.6.0Beta` |
| 审计视角 | **管理员 / 服主**：开战局、配撤离点、发子弹、查绑定、改规则、发权限、改配置 |
| 审计方式 | 纯只读静态分析：`grep` / `read` / `glob` / `python`。**未修改任何源码，未运行 gradle/游戏** |
| 唯一新增文件 | 本文件 `docs/AUDIT-admin-web.md` |
| 与其它报告 | `docs/REVIEW-0.6.0.md`（管理×玩家双视角总评）、`docs/AUDIT-client-ux.md`（玩家客户端）已存在。本文编号 `A01…` 独立，凡与它们重叠处显式标注「同 REVIEW」，并在其上补证据/补细节 |

## 方法（可复现）

1. **指令树**：`python` 扫 15 个命令源文件里的 `Commands.literal("…")` / `Commands.argument("…")`，按行首缩进还原层级（`server/CommandDN` 231 个节点、`TradeAdminHandler` 112、`BulletCommand` 27、`LoreCommand` 25、`MatchCommand` 24、`BombCommand` 21、`LootCommand` 19、`ExtractCommand` 18、`GearCommand` 13、`ToolCommand` 10、`WorldRuleCommand` 9、`MigrateCommand` 3，客户端 `ClientRaidCommand` 8 / `ClientBombCommand` 6 / `ClientHudCommand` 8）→ **`/dn` 下共 534 个指令节点**。
2. **Web 页面 ↔ 服务端 API 对照**：`python` 从 `index.html` 抽 `const TABS`、`data-target="sec-*"` 导航项、全部 `/api/...` 字面量（**81 个**），与 `WebEditorServer.java` 的 `switch case "/api/..."`（**77 个 POST**）+ `server.createContext("/api/…")`（**4 个 GET**）+ SSE `/api/events` 做差集，确认**无前端调用不存在的接口**，且服务端仅 2 个接口前端从不调用（见 A11）。
3. **配置一致性**：`find run/config/deltanexus` 实际文件清单 × `ConfigPaths` / 各 `*Config` 声明的路径 × `README.md` / `HANDOVER.md` / `AGENTS.md` 配置表，三方对照。
4. **文档 vs 实现**：把文档里每条指令/权限/文件名反查到注册点与磁盘，逐条标注「文档位置 / 代码或磁盘事实」。

## 结论摘要（3 条 P0）

1. **A01 `/dn help` 是错的**：列出了 6 个已经不存在的指令（含 `/dn match`、`/dn admin`、`/dn spawner`、`/dn ballistic`），却没有 `raid`/`bomb`/`world` 三个真实主入口 → 新管理员照 help 敲字全报「未知指令」。
2. **A02 两个「重载」不等价**：Web 顶栏「重载配置」/`/api/config/save` 后自动重载，比 `/dn reload` 少 9 个重载点（`match/global.json`、`world_rules` 下发、`extract` 运行时状态、全局 lore、装备表、物品价值缓存…）。服主「改完→点重载→看着成功→游戏里没变」。
3. **A03 Web 后台默认开机自启并监听 `0.0.0.0:21003`**，令牌只存内存且以 `?token=` 走 URL、无失败限速、无审计日志。公网服主升级即把配置后台挂到所有网卡（令牌鉴权是唯一防线）。

---

# 一、问题清单

> 位置列全部来自实际代码/文件。`P0`=不修就会让服主做出错误操作或暴露风险；`P1`=明显拖慢日常管理；`P2`=文档/残留/打磨。

| 编号 | 严重度 | 位置（file:line） | 现象 | 建议 |
| --- | --- | --- | --- | --- |
| A01 | **P0** | `src/main/resources/assets/deltanexus/lang/zh_cn.json`（键 `msg.dn.help`）；对照 `src/main/java/com/deltanexus/system/server/CommandDN.java:160-708` | 根帮助清单已过期：列出 **`match`、`extract`（根）、`hud`、`spawner`（还写「零活动」）、`ballistic`、`admin`（`/dn admin match\|extract\|bomb …`）六个不存在的指令**；**完全没列 `raid`**（W12 起搜打撤主入口）、没列 `bomb` 管理分组、没列 `/dn world` 三分组。实测注册表（`CommandDN.java:160-708`）无这些节点 | 重写为「按系统分组 + 常见任务 → 指令」两段；`raid`/`bomb`/`world` 置顶；删除全部已删指令（历史只留在 `README` 版本历史） |
| A02 | **P0** | `src/main/java/com/deltanexus/system/web/WebEditorServer.java:1059-1085`（`doReload`）、`2648-2682`（`configSave`）、`2699-2720`（`configReloadModule`）vs `src/main/java/com/deltanexus/system/server/CommandDN.java:738-783`（`/dn reload`） | Web「重载配置」与保存后自动重载比 `/dn reload` **少 9 项**：`GlobalLoreConfig.reload()`(CommandDN:747)、`GearConfig.load()`(749)、`WorldRuleService.sendToAll`(754)、`MatchGlobalConfig.reload()`(756)、`ItemValueService.reload()`(758)、`ExtractService.invalidateAll()`(761)、`ItemValueService.invalidateTradeCache()`(762)、`PuzzleContainerConfig.reload()`(768)、`LoreRuleService.sendToAll`(774)。典型后果：Web 上改 `match/global.json`（死亡盒/手动离局/动态维度）→ 点「重载配置」→ 提示成功但**运行期不生效**；改 `global_lore.json` 不重推在线玩家 | 把 `CommandDN.reload` 的重载体抽成公共方法（如 `DnReload.reloadAll(boolean)`），Web 与指令共用；`configReloadModule` 的 `default -> {}` 改为报错，别静默 |
| A03 | **P0** | `src/main/java/com/deltanexus/system/web/WebConfig.java:40-43`；`src/main/java/com/deltanexus/system/DeltaNexus.java:289-292`；`run/config/deltanexus/web-editor.yml` | 默认 `DEFAULT_ENABLED=true`、`DEFAULT_HOST="0.0.0.0"`、`DEFAULT_PORT=21003`，服务器启动即自动开 Web 后台（`DeltaNexus.java:291-292` 判 `enabled() && !isRunning()`）；鉴权只有内存 token，支持 `?token=` 走 URL（`WebEditorServer.java:409-419`，401 文案 270/320），**无失败次数限制、无审计日志**（Web 写操作不落盘，见 A15） | 默认改 `host=127.0.0.1`；首次开启在控制台大字提示「已对外监听，请确认防火墙/反代」；加 token 失败限速（如 10 次/分钟/IP）；`web-editor.yml` 注释写清 `0.0.0.0` 的含义 |
| A04 | P1 | `src/main/java/com/deltanexus/system/server/CommandDN.java:160`（`dn` 节点）、`:707`（唯一 `help` 叶子） | 根节点**没有 `.executes()`**：裸敲 `/dn` 得到 Brigadier 的「不完整指令」提示，既不显示帮助也不列子命令；真要看帮助得知道 `/dn help`。整个 `/dn` 有 **534 个节点**（27 个一级子命令） | 根节点加 `.executes(ctx -> help(ctx.getSource()))`；`/dn help` 支持 `/dn help raid` 直达子帮助；一级子命令按「玩家 / 玩法配置 / 运营」分组显示 |
| A05 | P1 | `CommandDN.java:551-633`（`grid` 内含 `class`）、`:635-673`（根 `class`）；`MatchCommand.java:125` vs `ExtractCommand.java:66`；`WorldRuleCommand.java:66` vs `CommandDN.java:688` | 同一功能多入口：**撤离点 5 个入口**（`/dn raid extract …`、Web「撤离点」页、Web「战局配置」页的 `extract_points[]`、`tool extract` 标记棒、直接改 `extract/points.json`）；**世界规则 5 个入口**（`/dn world`、`/dn raid world`、`/dn bomb world`、Web「世界规则」页、`world_rule_stick`）；**`/dn class …` 与 `/dn grid class …` 完全等价**（两处各 5 个叶子）；**`/dn feature set <玩家> allow\|deny`（`CommandDN.java:543-549`）与 `/dn perm set <玩家> …`** 都在改 `PermissionManager` 的功能总开关 | 保留一个主入口、其余标 `deprecated` 并在 help 写明；`class` 只在 `grid` 下保留（根 `class` 加提示「请用 /dn grid class」）；`feature` 并入 `perm`（如 `/dn perm features <玩家>`） |
| A06 | P1 | `CommandDN.java:174`(reload)、`:179`(export)、`:222`(info)、`:349`(tree)、`:676`(web) = **OP4**；其余 18 个管理子命令 = **OP2**（`MatchCommand.java:61`、`BombCommand.java:53` 均 `PERMISSION_LEVEL=2`） | 权限档位混用且无文档：**日常最常用的 `/dn reload`、`/dn info`、`/dn tree` 要 OP4**，而开局/停局/踢人只要 OP2；给助手的 OP2 账号能开战局却不能 reload。反向：`README.md:26`、`README.md:28`、`README.md:29` 都把 `/dn raid`、`/dn extract`、`/dn bomb` 写成 **OP4**（实际 OP2） | 二选一：① 把 `reload` 降到 OP2（推荐，改配置是日常操作）、`export/info/tree/web` 保持 OP4；② 保持现状但 README 写清「OP2 能做什么 / OP4 才能做什么」对照表 |
| A07 | P1 | `src/main/java/com/deltanexus/system/server/BulletCommand.java:76-108`；`src/main/java/com/deltanexus/system/server/LootCommand.java:71-125` | `/dn bullet give <玩家> <ammoId> <level> [count]` 与 `magazine <id> ammo add <ammoId>` 的 `ammoId` 用裸 `StringArgumentType.word()`，**没有 SuggestionProvider**，管理员必须背 TACZ 弹药 id（`tacz:308` 之类）；`magazine <id>` 也没有弹匣名补全。`loot`/`bullet`/`tool`/`raid`/`bomb` **五组都没有 `help` 子命令**（`CommandDN.java:707` 注释却写「各指令详细帮助用 /dn <指令> help」） | `ammoId` 挂弹药 id 补全（`BulletConfig`/多弹种表可直接列）；`magazine <id>` 补全已有弹匣；给这 5 组各加 `help` 叶子 |
| A08 | P1 | `src/main/resources/assets/deltanexus/web/index.html:5076`；`src/main/java/com/deltanexus/system/web/WebEditorServer.java:2758-2793`；`src/main/java/com/deltanexus/system/extract/ExtractService.java:194-205`、`:288` | 战局页「可用撤离点 id」是**纯文本手填**（`cfgNoKey(S.str(null,'撤离点 id'))`），而校验只做 `RaidDefinition.fromJson` 往返，**不校验 id 是否存在**。拼错/删点后残留 → 提示「已保存并热重载」，开局后 `ExtractService` 静默跳过不存在的点（`:194` 空列表直接 return），玩家**整局无法撤离**且无任何日志 | 表单改「多选下拉」直接从 `extract/points.json` 取 id；`configValidate` 增加跨文件引用检查（`extract_points`、`spawner_groups`、`hooks` 里的目标战局）；保存/开局时对缺失引用告警 |
| A09 | P1 | `WebEditorServer.java:2443-2458`（module 白名单 7 类）、`2461-2470`（页面标签）；`src/main/java/com/deltanexus/system/match/core/MatchGlobalConfig.java:175-224` | **`match/global.json` 没有任何 UI 也没有指令入口**（module 白名单只有 `match_raids/match_bomb/extract/value/world_rules/loot/ballistic`），而它管死亡盒开关、手动离局、动态维度（`world.dynamic_dimensions`）——都是开服前必须核对的项，服主只能手改 JSON 再 `/dn reload` | Web 增「战局全局」小页（或并入战局页顶部「全局规则」折叠区）；`/dn raid global get\|set` 指令兜底 |
| A10 | P1 | `src/main/java/com/deltanexus/system/tool/ToolCommand.java:45-64`（只有 4 个字节点）vs `src/main/java/com/deltanexus/system/tool/ToolItems.java:28-60`（注册 9 根棒）；`ToolSelectKinds.java:17-47`；`ToolSelectionService.java:223-337` | 文档说「9 根标记棒，`/dn tool …` 发放」（`README.md:138`、`HANDOVER.md:355`），实际 `/dn tool` 只有 `extract / raid / bomb / spawner` **4 个入口**；`bomb_defuse / loot_roll / value / world_rule / teleport` **5 根只能 `/give deltanexus:<id>_stick`**。且右键选择界面**不能切换棒的 Mode**（`ToolSelectionService` 的 KIND 6-16 只能靠手持对应棒进入） | 加 `/dn tool give <stick>`（并列全 9 个 id + 中文名补全）；选择界面加 Mode 切换（或给 5 根各补一个 `/dn tool …` 子命令） |
| A11 | P1 | `WebEditorServer.java`（`configReload` 2686-2697 与路由 `/api/config/reload`）；`index.html`（81 个端点里**无** `/api/config/reload`） | 服务端提供了「按模块重载」接口，但**前端从不调用**（死接口）；同时 UI 没有「只重载本页」按钮，管理员只能点全局「重载配置」（而它又是 A02 的不完整版本） | 要么删接口，要么在每页顶栏加「重载本页」并用它（同时按 A02 修好重载体） |
| A12 | P1 | `CommandDN.java:738-783`（`/dn reload` 不含 `BulletConfig`/`MagazineConfig`，注释 766-768 明说不再重载弹甲）；`BulletCommand.java:70`（`/dn bullet reload`）；`WebEditorServer.java:2717-2719`（Web 保存 `ballistic` 时确实重载） | 同一份 `ballistic/bullets.json`：**Web 保存会生效，手改后 `/dn reload` 不生效**，必须再记一条 `/dn bullet reload`。help（`msg.dn.help.reload`）也没说 | 让 `/dn reload` 一并重载 `BulletConfig`+`MagazineConfig`（保留 `/dn bullet reload` 为别名），并在 help 里列出热重载覆盖的全部文件 |
| A13 | P1 | `WebConfig.java:139-156`（token 每次 `start()` 重新生成）；`WebEditorServer.java:130-146`；`/dn web on\|off`（`CommandDN.java:678-679`） | `web-editor.yml` 里的 `host/port/token_auth/public-url` **改完必须 `/dn web off` 再 `/dn web on`** 才生效（每次 start 重新生成 token，旧链接立即失效）；Web 页面与 README 都没有这一句提示，服主改端口后会以为「保存即生效」 | 设置页/README 明确写「Web 监听参数需改文件 + `/dn web off/on`，令牌会刷新」；或给 `/dn web restart` 并在回执里打印新 URL |
| A14 | P1 | `index.html:5775-5816`（`lootFieldText/Num/Prob/Int/Bool/Select/Lines`） | 战利品子编辑器的字段渲染器**全部丢弃 schema 的 `hint`**（只输出 `<span>标签</span>`，对比通用渲染器 `index.html:4707/4739/4748/4770/4829/4844` 会渲染 `cfg-hint`），只有概率带 `min=0 max=100`（5790），`count`/`tier` 等数值**无 min/max** → 可填负数数量、负权重，保存时才由后端报错或干脆不报 | 让 `lootField*` 复用通用 `cfgInput`（带 hint 与 min/max）；给 `count/weight/tier` 加范围 |
| A15 | P1 | `WebEditorServer.java`（全文件无 `admin-` 留痕）；对照 `src/main/java/com/deltanexus/system/server/MatchCommand.java:411-418`、`BombCommand.java:429`、`ExtractCommand.java:438` | 游戏内管理操作都写 `logs/deltanexus/*/admin-<日期>.log`，**Web 后台的全部写操作零留痕**（谁在什么时候改了哪个文件、改了什么，事后无法追）；多人共用一个 token 时分不清人 | Web 写接口统一记一行（token 指纹/IP/模块/文件/字节数变化/时间）到 `logs/deltanexus/web/admin-<日期>.log`；`/api/config/save` 至少记模块+文件名+来源 IP |
| A16 | P1 | `README.md:219`（「首次启动自动生成默认文件；之后修改 JSON 可热加载」）；`ModConfig.toml` / `common.toml` / `client-ui.toml`（ForgeConfigSpec） | 文档把「配置」笼统说成可热加载，但三类 `.toml`（`ModConfig.toml`、`common.toml`、`client-ui.toml`）只能重启；`core/hud.json` 属客户端；设置页却在 Web 里给人「保存即生效」的观感（服务端侧确实即时生效） | README 配置表加「热重载方式」列：`JSON（/dn reload 或 Web 保存）` / `TOML（需重启）` / `客户端（改完重进）`；Web 页脚同样标注 |
| A17 | P2 | `README.md:136`；`HANDOVER.md:315` | 文档仍在写 `/dn ballistic list\|info\|reload`（OP4），并把 `server/BallisticCommand.java` 列进目录树——**该文件不存在，该指令也没有注册**（`server/` 实际 22 个文件里无它） | 删这两行；弹甲相关改成 `/dn bullet tiers\|magazines\|reload` |
| A18 | P2 | `README.md:142` | 服务端指令表里写 `hud [toggle\|anchor\|offset\|page\|info\|reload\|save]`，但它只在客户端注册（`src/main/java/com/deltanexus/system/client/hud/ClientHudCommand.java`）→ 服务端控制台敲 `/dn hud` 是未知指令 | 移到 README「客户端指令」表并标注「仅客户端」 |
| A19 | P2 | `README.md:146-149` | `gear` 的 6 条子指令**漏了 `/dn` 前缀**（`gear set/remove/list/equip/unequip/open`），与上下文其它条目格式不一致，复制粘贴会打错 | 补 `/dn` 前缀 |
| A20 | P2 | `AGENTS.md:69` | 配置表写「`settings.json` / `warehouse.json` / `gear.json` / `class.json` / `perm.json` / `trade.json` / `workbench.json` / `recipe.json` / `tree.json` / `lore.json` / `hud`」。实际磁盘/代码是：`ModConfig.toml`、`grid/gear.json`、`grid/grid_classes.json`、`permissions.json`、`core/workbenches.json`、`grid/recipes/`、`grid/upgrade_tree.json`、`core/global_lore.json`、`core/hud.json`（客户端）——**11 个名字里 9 个不对**，新接手的 agent/服主按表找不到文件 | 按 `ConfigPaths` 重写该表（文件相对 `config/deltanexus/` 的完整路径 + 读取类） |
| A21 | P2 | `README.md:214-215`、`README.md:334`；`HANDOVER.md:321-322`、`HANDOVER.md:459-460` vs `src/main/java/com/deltanexus/system/spawner/GlobalConfig.java:60`、`LogConfig.java:28` | 文档写 `spawner/global.json`、`spawner/logging.json`，代码实际是 `<config>/deltanexus/global.json` 与 `logging.json`（**根目录**，且未走 `ConfigPaths`） | 二选一：把代码迁到 `spawner/`（`ConfigPaths.SPAWNER` 已存在但为 `null`，正好用上），或把文档三处改成根路径 |
| A22 | P2 | `README.md:193-194`（`lock_demo.json` / `decrypt_demo.json`「首次打开自动生成」） | 电脑/保险箱方块、`/dn lock`、`/dn decrypt`、`key.dn.open_safe_lock`、`key.dn.open_decrypt` 在 W13 全删（`src/main/java/com/deltanexus/system/client/KeyBindings.java:19-20` 注释即证据）→ 这两个文件**永远不会生成**，配置表条目指向死功能 | 从配置表删除，移到「已移除功能（历史）」 |
| A23 | P2 | `README.md:16`、`README.md:31` | 功能总览说 Web 管「战局/爆破/撤离点/战利品/**物品价值**/世界规则」，W7 已移除独立「物品价值」页（`HANDOVER.md:46` ⑦ 有记录）→ 现侧边栏 15 页里**没有物品价值页**，反而漏了存在的「全局 lore」页 | 改为实际 15 页清单（或直接写「15 个页面」并给 Web 页说明链接） |
| A24 | P2 | `msg.dn.help.perm`（lang/zh_cn.json）vs `CommandDN.java:78-91` | help 只列 5 类（`warehouse/workbench/special/safe_box/trade/all`），实际补全有 **8 类**（含 `gear`、`match_play`、`match_admin`） | 补 3 类；`all` 说明「仅用于 default/op」 |
| A25 | P2 | `msg.dn.help.warehouse` vs `CommandDN.java:210-213`（`ModConfig.WAREHOUSE_ROWS_MAX`） | help 写 `/dn warehouse rows <1-64>`，代码上限是 **256**（Web 设置页 `index.html:1813` 也是 `max=256`） | 改成 1-256，并写「超过屏幕会分页」 |
| A26 | P2 | `msg.dn.help.reload` vs `CommandDN.java:738-783` | help 只写「配方/升级树/工作台/权限/安全箱限制/交易行」，实际还重载世界规则、战局、爆破、撤离点、战利品、刷兵、解谜容器、全局 lore、装备表、物品价值……管理员会误以为改战局 JSON 必须重启 | 按文件列出热重载覆盖范围（与 A12 合并处理） |
| A27 | P2 | `run/config/deltanexus/*.legacy.bak`（实测 **10 个**：`deltanexus-sizes`、`gear`、`grid_classes`、`global_lore`、`safe_box_restrictions`、`upgrade_tree`、`workbenches` 等） | 迁移产物永久留在主目录，服主无法判断「能不能删/是否还在用」；`/dn migrate config`（`MigrateCommand.java:45-49`）与文档都没说可清理 | 迁移后提示「已备份到 legacy/，确认无误可删除」；或统一搬到 `legacy/` 子目录并在 README 说明 |
| A28 | P2 | `run/config/deltanexus/permissions.json`（实际键：`op_exempt`、`default_warehouse/workbench/special/safe_box/trade`、`players`）vs `src/main/java/com/deltanexus/system/server/PermissionManager.java:161-167`（`toJson` 会写全 8 个 `default_*`） | 旧权限文件**缺 `default_gear`、`default_match_play`、`default_match_admin` 三键且不会自愈**（`reload()` 缺键走工厂默认、不回写）。服主打开文件看不到这三项、也不知道当前生效值（`match_admin` 默认 false 只能靠日志） | `reload()` 发现缺键时回写补齐；README 给一份 `permissions.json` 字段表 |
| A29 | P2 | `CommandDN.java:675-681`（`web` 需 OP4）、`:704-706`（`migrate` OP2）；`msg.dn.help.migrate` | `/dn web on` 要 OP4 而 `/dn migrate config` 只要 OP2（后者会改文件路径），help 未说明 `web` 需要 OP4、也未说 `migrate` 会改名旧文件 | help 里标权限；`migrate` 说明「会把旧文件改名为 `.legacy.bak`」 |
| A30 | P2 | `src/main/java/com/deltanexus/system/server/MatchCommand.java:349-382`（`applyEdit` 只支持 20 个标量键） | `/dn raid edit <id> <field> <value>` **不能改数组/嵌套结构**：出生点 `spawns`、`extract_points`、`spawner_groups`、五个 `hooks` 只能上 Web → 「开一局」最少 3 步（`create` → 开浏览器填 → `start`），纯控制台做不到 | 加 `spawns add/del`、`extract_points add/del`、`spawner_groups set` 等数组子命令；`edit` 失败时回执列出可用字段（现在只说「无效字段」） |
| A31 | P2 | `index.html:1732-1748`（15 个 `nav-item` 平铺）、`:2484`（`const TABS`） | 侧边栏 15 项平铺无分组，「全局设置/格式背包/工作台/配方/升级树/安全箱/玩家数据/权限」与「战局/撤离点/战利品/弹夹/世界规则」混排；≤980px 时转顶部横向换行（断点 `index.html:660/1438/1474/1539`），15 项占满多行、把内容推下去 | 分三组「玩法 · 配置 · 运营」，组可折叠；窄屏收成下拉或图标条 |
| A32 | P2 | `index.html:1766`（`placeholder="全局搜索：配方 / 工作台 / 商品 / 玩家（Ctrl+K）"`） | 全局搜索只覆盖配方/工作台/商品/玩家，**搜不到配置项、战局、撤离点、权限**；而管理员最常找的恰恰是「某个字段在哪页」 | 把 15 页的字段标签/schema 也纳入索引 |
| A33 | P2 | `index.html:1726-1729`、`:1747`（「全局 lore」）、`:1745`（「弹夹 · 护甲」） | 中英/术语混排：「DeltaNexus Console」+「三角联结」并存、页面名「全局 lore」夹英文、`/dn loot`（战利品/摸金/搜打撤）三种叫法在不同页面出现（同 REVIEW P1-1） | 统一术语表（搜打撤 / 爆破 / 撤离点 / 弹匣 / 标记棒 / 仓库 / 特勤处），页名不用英文单词 |
| A34 | P2 | `docs/`（无「配置项 → 页面/指令」对照表；`ls docs/` 仅 6 个文件） | 无「配置项 → 页面/指令」总索引：管理员想知道「死亡盒在哪改」需要同时翻 README 配置表、HANDOVER 配置表和 Web 15 页 | 文档增一张「常见配置项 → 改哪里（Web 页 / 指令 / 手改文件）」对照表（成本低、收益最高） |

**统计：P0 = 3，P1 = 13，P2 = 18，合计 34 条。**

---

# 二、指令树现状与建议

## 2.1 `/dn` 根下实际子命令（以代码为准，共 27 个）

注册入口：`src/main/java/com/deltanexus/system/server/CommandDN.java:160`（`dispatcher.register(Commands.literal("dn")…`），到 `:708` 结束。节点总数（含子节点）**534**。权限列中「—」= 根节点未设 `requires`。

| # | 子命令 | 位置 | 权限 | 结构（层/子节点） | 有 help | 建议 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | `open` | `CommandDN.java:162` | — | 2 层 / 5（help、warehouse、special、manufacture、trade） | ✅ | 保留（玩家用；内部各自校验权限） |
| 2 | `reload` | `:173` | **OP4** | 1 层 / 0 | ✅（内容过期 A26） | 降到 OP2，或文档标注（A06） |
| 3 | `export` | `:178` | **OP4** | 1 层 / 0 | ✅ | 保留；help 写清「只导配方」 |
| 4 | `setting` | `:183` | OP2 | 2 层 / 4（speed、queue、mode{offline,online}、currency{scoreboard,vault,playerpoints}） | ✅ | 保留；与 Web 设置页重复，页内标注「等价指令」 |
| 5 | `warehouse` | `:209` | OP2 | 2 层 / 2（rows、slots） | ✅（上限写错 A25） | 保留 |
| 6 | `info` | `:221` | **OP4** | 1 层 / 0 | ✅ | 保留（只读，不建议要 OP4） |
| 7 | `workbench` | `:226` | OP2 | 2 层 / 4（list、add、remove、rename） | ✅ | 保留；Web 同页 |
| 8 | `recipe` | `:250` | OP2 | 2 层 / 14（list、get、add、remove、rename、addinput…parallel、reload） | ✅ | 建议按「增删改查」分 4 个 `help` 段（14 条一次刷屏） |
| 9 | `tree` | `:348` | **OP4** | 2 层 / 9（get、add、cost、slots、additem、delitem、setitem、remove） | ✅ | 保留；与 `data`（玩家数值）易混，help 互相指路 |
| 10 | `data` | `:398` | OP2 | 2-3 层 / 6（get{level,slots,safe}、reset{safe}） | ✅ | 保留 |
| 11 | `safe` | `:424` | OP2 | 2 层 / 7+（get、size、add、cost、rows、additem、delitem、setitem、remove、restrict{restrictions,unrestrict}） | ✅ | 「升级树 safe」与「安全箱限制」混在一棵树上，建议拆 `safe restrict …` 到 `perm`/独立节点 |
| 12 | `perm` | `:497` | OP2 | 2 层 / 6（get、set、remove、default、op、getop） | ✅（类型少 3 个 A24） | 吸收 `feature`（A05） |
| 13 | `feature` | `:535` | OP2 | 2 层 / 4（get{target}、set{target,allow}） | ✅ | **并入 `perm`**，根节点标 deprecated |
| 14 | `grid` | `:551` | OP2 | 2 层 / 15（list、size、remove、hotbar、containers、register、unregister、setclass、unsetclass + `class` 5 条） | ✅ | 保留；把内嵌 `class` 提到 3 层并加统一 help |
| 15 | `class` | `:635` | OP2 | 2 层 / 5（list、set、remove、setclass、unsetclass） | ✅ | **与 `grid class` 完全重复** → 标 deprecated/仅保留别名 |
| 16 | `web` | `:675` | **OP4** | 2 层 / 4（on、off、help） | ✅ | 保持 OP4；help 写清「改 host/port 需 off+on」（A13） |
| 17 | `trade` | `:682` → `TradeAdminHandler.java:54-288` | OP2 | **最深 4 层 / 48 个子命令**（49 个 literal 含根）（cat、good、item{fromhand,unit,mode,key{list,add,remove},durability}、price{show,fixed,formula,unset}、limits、stock{add,set}、refill{all,category,status}、feed{list,refresh}、setting{get,multiplier,feed_interval,timeout,sell_enabled,spread_guard,refill_amount}） | ✅ | 树最深、节点最多：`key list/add/remove` 已 4 层；建议 `item`/`price` 合并为 `good set <id> <field>`，`setting` 收敛为 `trade setting <key> <value>` |
| 18 | `gear` | `:684` → `GearCommand.java:50-67` | OP2 | 2 层 / 6（set、remove、list、equip、unequip、open） | ✅ | 保留；README 缺 `/dn` 前缀（A19） |
| 19 | `lore` | `:686` → `LoreCommand.java:60-107` | OP2 | 2 层 / 11（list、add、remove、enable、disable、item、mode、nbt、lore、clearlore） | ✅ | 保留 |
| 20 | `world` | `:688` → `WorldRuleCommand.java:66-82` | OP2 | 2 层 / 3（list、set{dimension,feature,enabled}、reset{dimension}） | ✅ | 保留为主入口；`raid world`/`bomb world` 作视图 |
| 21 | `raid` | `:691` → `MatchCommand.java:88` | 根 — | **3 层 / 12**：list、info、create、delete、start、stop、reset、kick{player}、forcejoin{player}、edit{field,value} + `world`(123) + `extract`(125) | ❌ | 补 help；`extract` 建议下沉为根 `/dn extract`（见 2.2） |
| 22 | `bomb` | `:693` → `BombCommand.java:76-108` | 根 — | 3 层 / 12（list 无 requires，其余 OP2；含 enable/disable/edit、`world`） | ❌ | 补 help；`list` 无权限是对的（玩家看列表） |
| 23 | `loot` | `:695` → `LootCommand.java:71-125` | OP2 | 2 层 / 5（table{list,info,reload}、reload、bind、unbind、info、binder） | ❌ | 补 help（含「省略坐标 = 视线方块」语义） |
| 24 | `bullet` | `:698` → `BulletCommand.java:67-108` | OP2 | 3-4 层 / 6 + `magazine` 8（create、remove、capacity、ammo{add,remove}、tag{add,remove}） | ❌ | 补 help；`ammoId` 加补全（A07）；`magazine ammo add/remove` 可合并为 `magazine ammo set` |
| 25 | `tool` | `:701` → `ToolCommand.java:45-64` | OP2 | 2 层 / 4（extract、raid、bomb、spawner） | ❌ | 补 9 根（A10）+ help |
| 26 | `migrate` | `:704` → `MigrateCommand.java:45-49` | OP2 | 2 层 / 2（help、config） | ✅ | 保留 |
| 27 | `help` | `:707` | — | 1 层 / 0 | — | 内容重写（A01），并支持 `help <子命令>` |

**客户端挂在同一 `literal` 上的子命令**（服务端不注册、控制台不可用）：`ClientRaidCommand.java:61-70`（`raid list/refresh/join/ready/leave`，无参 `raid` 开大厅）、`ClientBombCommand.java:67-79`（`bomb info/shop/buy/plant/defuse/stopdefuse`）、`ClientHudCommand.java:48-76`（`hud editor/toggle/anchor/offset/page/info/reload/save`）。`ClientRaidCommand.java:37-41` 注释明确「客户端不能重复声明服务端已有子命令」——因此 `/dn raid` 的完整可发现性只能靠 help 文本，玩家在客户端看不到服务端的 `create/start` 等。

## 2.2 可合并 / 可下沉 / 必须补 help

| 处置 | 对象 | 理由（证据） |
| --- | --- | --- |
| **合并** | `feature` → `perm` | 两者都写 `PermissionManager` 的功能总开关（`CommandDN.java:543-549` vs `:505-514`） |
| **合并/别名** | 根 `class` → `grid class` | 两棵子树完全相同（`:597-633` 与 `:635-673`） |
| **合并** | `bullet magazine <id> ammo add/remove` | 语义就是「设置该弹匣接受的弹药集合」，`add/remove` 两条不如 `set` 一条 |
| **合并** | `trade item` + `trade price` | 都是「某个商品的字段」，44 个叶子对管理员过重（`TradeAdminHandler.java:54-288`） |
| **下沉/改名** | `/dn raid extract …` → `/dn extract …`（或 `/dn raid extract` 保留别名） | 撤离点是跨战局共享的独立配置（`extract/points.json`、Web 有独立页），挂在 raid 下 3 层深且与 Web 页不对应；`ExtractCommand.java:37` 的 Javadoc 还写着旧的 OP4 说明 |
| **不建议下沉** | `/dn raid world`、`/dn bomb world` | 它们是「按系统过滤的视图」，对打仗局的服主有用（与 `/dn world` 三组互补），保留但要在 help 写明三者关系 |
| **补 help（5 个）** | `raid`、`bomb`、`loot`、`bullet`、`tool` | `CommandDN.java:707` 注释承诺「各指令详细帮助用 /dn <指令> help」，实际这 5 组没有 `help` 叶子 |
| **补 help 内容** | `reload`、`perm`、`warehouse`、`grid` | 文案与代码不符：A25/A26/A24，`grid` help 没写 `remove/hotbar/containers` |
| **加提示** | 根 `dn`（无 `executes`） | 裸 `/dn` 现在只报「不完整指令」（A04） |

## 2.3 管理员常见任务的实际步数

| 任务 | 现在怎么做 | 步数 | 卡点 |
| --- | --- | --- | --- |
| 开一局搜打撤 | ① `/dn raid create demo` ② 开浏览器 → 战局页填出生点/时长/撤离点 ③ `/dn raid start demo` | **3 步 + 两次界面切换** | `edit` 改不了数组（A30）；撤离点 id 手填易错（A08） |
| 配一个撤离点 | ① Web「撤离点」页新建 ② 填 box/需求/三段计时 ③ 回战局页把 id 填进 `extract_points` ④ 保存 | **4 步** | 两页来回、id 手抄、无「已被哪些战局引用」预览 |
| 发一批分级子弹 | `/dn bullet give <玩家> <ammoId> <level> <count>` × N 个玩家 | **每人 1 条** | `ammoId` 无补全（A07）；无 `@a` 批量示例 |
| 查方块绑定 | `/dn loot info`（视线方块）或 `/dn loot info <x> <y> <z> [dim]` | **1 步** | 好用；但 `loot` 无 help，新人不知道有视线默认 |
| 改世界规则 | `/dn world set <dim> <feature> <bool>` 或 Web 世界规则页 | **1-2 步** | 功能 id 16 个靠记；`world` 与 `raid world`/`bomb world` 三入口（A05） |
| 发/收权限 | `/dn perm set <玩家> <type> allow\|deny`（8 类） | **每人每类 1 条** | 无批量（`<targets>` 支持多实体，但没有「给一组人加同一类」的一行写法不清楚）；help 少 3 类（A24） |
| 改完配置让它生效 | Web 保存（自动重载本模块）或 `/dn reload` | **1 步** | 两个重载不等价（A02）；Toml 需重启（A16）；`bullets.json` 手改要 `/dn bullet reload`（A12） |

---

# 三、Web 编辑器：页面清单与问题

## 3.1 页面清单（`index.html` 共 6135 行，15 个页面）

导航：`index.html:1732-1748`（15 个 `span.nav-item[data-target]`）；页签数组：`index.html:2484`（`const TABS`，15 项，与导航一一对应，无遗漏）。每页都有 `.sec-desc` 说明（`grep -c class="sec-desc"` = 17，含两个子段），这点比 REVIEW 的描述要好——**说明文字是有的，缺的是「字段级」与「生效方式」**。

| # | 页面（导航名） | 目标文件（代码） | 保存后是否自动重载 | 主要问题 |
| --- | --- | --- | --- | --- |
| 1 | 全局设置 | `ModConfig.toml`（`/api/setting/*` → `ModConfig.setAndSave`） | 即时（Forge 配置内存生效） | 与 `/dn setting` 重复；无「TOML 不能在 Web 改 host/端口」之类提示 |
| 2 | 格式背包（物品尺寸/类/归属/装备） | `grid/deltanexus-sizes.json`、`grid/grid_classes.json`、`grid/gear.json` | 是（各写接口内部 `load()`） | 一页混 4 组概念（尺寸/类/归属/装备），无分组标题栏折叠 |
| 3 | 工作台管理 | `core/workbenches.json` | 是 | — |
| 4 | 配方管理 | `grid/recipes/<工作台>/*.json` | 是（`RecipeCache`） | 14 个写接口，批量操作说明只在 `.sec-desc` 一句 |
| 5 | 升级树 | `grid/upgrade_tree.json` | 是 | 与「安全箱」页的 `cost/rows` 概念重叠 |
| 6 | 安全箱 | `core/safe_box_restrictions.json` + 升级树 | 是 | 两个数据源混一页（限制 vs 升级成本），容易改错文件 |
| 7 | 玩家数据 | 玩家存档（`/api/player/*`） | 即时 | 只能按名字查；无「在线玩家」下拉（有 `/api/players/positions`，但本页没用） |
| 8 | 权限管理 | `permissions.json` | 是 | 8 类 × 每人一格（`index.html:3359-3375`）；无「批量给一组人」 |
| 9 | 交易行 | `trade.json` + `trade-stock.json` | 是 | 倍率/补货/外部源全在一页，字段最多 |
| 10 | 战局配置 | `match/raids/*.json`、`match/bomb/*.json` | 是（`MatchRegistry`） | **`extract_points` 手填 id（A08）**；无 `match/global.json`（A09） |
| 11 | 撤离点 | `extract/points.json` | 是（`ExtractConfig`，但**不 invalidate 运行时**，A02） | 无「被哪些战局引用」预览；改名/删除后战局侧不提示 |
| 12 | 战利品 | `loot/tables.json` | 是（`LootConfig`） | 子编辑器丢 hint、无数值下限（A14） |
| 13 | 弹夹·护甲 | `ballistic/bullets.json`、`magazines.json` | 是（`BulletConfig`+`MagazineConfig`） | 矩阵表格编辑好；但弹药 id 要手输（与 A07 同源） |
| 14 | 世界规则 | `world_rules.json` | 是（`WorldRuleConfig`+`WorldRuleService`） | 三组已分好；但**Web `/api/reload` 不 `sendToAll`**（A02） |
| 15 | 全局 lore | `core/global_lore.json` | 是（`LoreConfig`） | — |

**RAW JSON 编辑已彻底移除**（W9/W13 目标已达成）：只剩两处注释 `index.html:586`、`:4315`（「不再提供底层文件列表 / 原始 JSON 预览 / 整段文本编辑」），页面无 `RAW|原始|未加载` 文案 → **不要报这条**。

**窄屏**：断点 900/980/720/480（`index.html:660/1438/1474/1539`），≤980 侧边栏转顶部横向换行、≤720 单列 → **不能报「移动端不可用」**；真实问题是 A31（15 项换行后占屏）。

## 3.2 API 对照（python 提取，非肉眼）

| 项 | 数量 | 结论 |
| --- | --- | --- |
| `index.html` 里出现的 `/api/*` 字面量 | **81** | 全部有服务端对应路由（4 个 GET + 77 个 POST） |
| `WebEditorServer` POST `switch case` | **77** | 覆盖 workbench/recipe/tree/safe/setting/grid/gear/player/perm/trade/lore/config 12 组 |
| GET 路由 | **4** | `/api/overview`(496)、`/api/items`(499)、`/api/players/positions`(503)、`/api/match/point_groups`(509) |
| SSE | 1 | `/api/events`(151) |
| 前端调用但服务端不存在 | **0** | 无 404 死链（比预期好） |
| 服务端存在但前端从不调用 | **1** | `/api/config/reload`(2686-2697)（A11） |
| 未匹配分支 | — | `default -> err("未知接口: " + path)`(599) |

## 3.3 保存 / 重载链路（问题核心）

```
Web 保存 → POST /api/config/validate → configValidateJson（只做结构/往返，不查交叉引用，A08）
        → POST /api/config/save     → 写盘 → configReloadModule(module)   ← 只重载本模块 7 类之一
        → 提示「已保存并热重载：<模块> / <文件>」
Web 顶栏「重载配置」 → POST /api/reload → doReload()  ← 比 /dn reload 少 9 项（A02）
```

- **提示语是准的，但不是真相**：它只说「本模块已重载」，不说「还有哪些依赖没刷新」（例如保存撤离点后 `ExtractService` 里的进行中撤离进度仍是旧值）。建议保存回执改成「已重载：`ExtractConfig`；未刷新：进行中战局的撤离进度（`/dn reload` 可全刷）」。
- **缺少「需重启」档**：`web-editor.yml`（host/port/token）改完必须 `/dn web off/on`（A13），页面无任何提示。
- **缺少确认/预览**：`/api/config/save` 直接覆盖写盘，无 diff、无「影响 N 个在线玩家」提示。

## 3.4 其它 Web 问题

| 问题 | 证据 | 影响 |
| --- | --- | --- |
| 无审计留痕 | `WebEditorServer` 全文件无 `admin-`；对比 `MatchCommand.java:411-418` | 出事无法追责（A15） |
| 令牌经 URL 传递 | `WebEditorServer.java:409-419`（先 `?token=`，再 `Authorization: Bearer`） | 令牌会进浏览器历史/反代日志/截图（A03） |
| 15 项平铺导航 | `index.html:1732-1748` | 找不到页面、窄屏占屏（A31） |
| 全局搜索不覆盖配置 | `index.html:1766` | 改字段还得逐页翻（A32） |
| 中英混排 | `index.html:1729`（DeltaNexus Console）、`:1747`（全局 lore） | 服主/翻译成本（A33） |

---

# 四、配置 / 文档不一致清单

| 项 | 文档位置 | 代码 / 磁盘事实 | 差异 |
| --- | --- | --- | --- |
| `/dn help` 内容 | `lang/zh_cn.json` `msg.dn.help` | `CommandDN.java:160-708` | 6 个不存在指令 + 缺 `raid`/`bomb`/`world`（A01） |
| `/dn raid` 权限 | `README.md:26`（OP4） | `MatchCommand.java:61` `PERMISSION_LEVEL = 2` | 文档 OP4 / 实际 OP2（A06） |
| `/dn extract` 入口与权限 | `README.md:28`「管理用 `/dn extract …`（OP4）」 | 根 `extract` 不存在；实际 `/dn raid extract …`（`MatchCommand.java:125`），`ExtractCommand.java:66` 的 Javadoc 又写 OP4 | 指令路径与权限双错（A05/A06） |
| `/dn bomb` 权限 | `README.md:29`（OP4） | `BombCommand.java:53` = 2 | OP4 / OP2（A06） |
| `/dn ballistic` | `README.md:136`、`HANDOVER.md:315`（还列 `ServerCommand.java`） | 无此文件、无此注册 | 死指令（A17） |
| `/dn hud` 归属 | `README.md:142`（服务端表） | `client/hud/ClientHudCommand.java` | 客户端指令写进服务端表（A18） |
| 9 根标记棒发放 | `README.md:138`、`HANDOVER.md:355`（「`/dn tool …` 发放」） | `ToolCommand.java:45-64` 只有 4 个；`ToolItems.java:28-60` 有 9 个 | 5 根无指令入口（A10） |
| `lock_demo/decrypt_demo` | `README.md:193-194`（首次打开自动生成） | 方块/按键/指令 W13 全删（`KeyBindings.java:19-20`） | 永不生成（A22） |
| Web 页面清单 | `README.md:16`、`README.md:31` | 实际 15 页无「物品价值」，有「全局 lore」 | 写了不存在的页、漏了存在的页（A23） |
| 配置文件名表 | `AGENTS.md:69` | 磁盘：`ModConfig.toml`、`grid/gear.json`、`grid/grid_classes.json`、`permissions.json`、`core/workbenches.json`、`grid/recipes/`、`grid/upgrade_tree.json`、`core/global_lore.json` | 11 个名字 9 个不对（A20） |
| 刷兵配置路径 | `README.md:214-215`、`README.md:334`、`HANDOVER.md:321-322`、`HANDOVER.md:459-460` | `spawner/GlobalConfig.java:60`、`LogConfig.java:28` → `deltanexus/global.json`、`deltanexus/logging.json`（根） | 文档 `spawner/` vs 实际根目录（A21） |
| `perm` 类型 | `msg.dn.help.perm`（5 类 + all） | `CommandDN.java:78-91`（8 类 + all） | 少 3 类（A24） |
| `warehouse rows` 上限 | `msg.dn.help.warehouse`（1-64） | `CommandDN.java:210-213`（`WAREHOUSE_ROWS_MAX`=256）、`index.html:1813`（max 256） | 64 vs 256（A25） |
| `/dn reload` 覆盖范围 | `msg.dn.help.reload`（6 项） | `CommandDN.java:738-783`（15+ 项，且不含 `bullets.json`） | 严重少写（A26/A12） |
| 热加载承诺 | `README.md:219`「之后修改 JSON 可热加载」 | `.toml` 三类需重启；`bullets.json` 需 `/dn bullet reload`（`/dn reload` 不含） | 未区分文件类型（A16） |
| 权限默认键 | 无文档 | `run/config/deltanexus/permissions.json` 缺 `default_gear/default_match_play/default_match_admin`；`PermissionManager.java:157-163` 本应写 8 键 | 旧档不自愈（A28） |
| `.legacy.bak` 处置 | 无说明 | 主目录 **10 个** `.legacy.bak`（实测） | 服主不知能否删（A27） |
| `core/hud.json` | `AGENTS.md:69` 写 `hud`（未标客户端） | 仅客户端生成（`DnHudConfig.java:129` 首次写默认），服务端 `run/config/deltanexus/` 里没有 | 服主在服务端找不到（A20/A16） |

> 已核对**没有**问题的点（避免误报）：`run/config/deltanexus/world_rules.json` 位置与 `README.md` 一致；`match/raids/example.json`、`match/bomb/example.json`、`extract/points.json`、`loot/tables.json`、`ballistic/bullets.json`+`magazines.json`、`value/item_values.json`、`container/puzzle_containers.json`、`core/{global_lore,safe_box_restrictions,workbenches}.json`、`trade.json`、`trade-stock.json`、`grid/*` 均在文档写的位置存在；Web 「RAW JSON 编辑」确已移除；`/dn setting` 与 Web 设置页写盘路径等价（`ModConfig.setAndSave` 即 `save()`），**不是缺陷**。

---

# 五、管理员 Top 10 优先改进

| # | 改进 | 对应问题 | 为什么排这个位置 | 成本 |
| --- | --- | --- | --- | --- |
| 1 | **重写 `/dn help`**：按「搜打撤 / 爆破 / 世界与规则 / 运营」分组 + 「常见任务 → 指令」十行对照；给 `raid/bomb/loot/bullet/tool` 补 `help`；根 `/dn` 无参即显示 | A01 A04 A07 | 唯一「改一行就能救所有新管理员」的项；现在照 help 敲字 100% 失败 | 0.5 天 |
| 2 | **统一重载实现**：把 `CommandDN.reload` 抽成公共方法，Web `/api/reload`、`/api/config/save`、`/api/config/reload` 全部复用；`/dn reload` 补上 `BulletConfig/MagazineConfig`；保存回执写明「已重载 X，未刷新 Y」 | A02 A11 A12 | 「改完不生效」是服主最难自查的故障，且现在有两个入口各错一半 | 0.5–1 天 |
| 3 | **战局页交叉引用校验**：`extract_points`、`spawner_groups` 改多选下拉；`/api/config/validate` 增加「引用是否存在」检查；开局时对空撤离点告警 | A08 | 手填 id 拼错 → 整局无法撤离且无日志，代价最高 | 1 天 |
| 4 | **`match/global.json` 进 Web**（或战局页顶部「全局规则」折叠区），覆盖死亡盒/手动离局/动态维度 | A09 | 开服前必查的三项现在只能手改 JSON | 0.5 天 |
| 5 | **权限档位收敛 + 文档对照表**：`reload` 降到 OP2；README 修正 `raid/extract/bomb` 的 OP4 误写；加一张「OP2 / OP4 能做什么」表 | A06 | 助手账号「能开局不能 reload」是日常摩擦；文档错写会让人以为权限没生效 | 0.5 天 |
| 6 | **`/dn tool give <stick>`（9 根全列 + 补全）**，并允许在选择界面切 Mode | A10 | 5 根棒现在只能 `/give`，文档却说 `/dn tool` 发放 | 0.5 天 |
| 7 | **Web 安全基线**：默认 `host=127.0.0.1`；首次对外监听时控制台大提示；token 失败限速；Web 写操作落 `logs/deltanexus/web/admin-<date>.log` | A03 A15 | 公网服主升级即暴露后台，事后无法追责 | 1 天 |
| 8 | **`/dn bullet give` 弹药 id 补全** + 批量示例（`/dn bullet give @a tacz:308 3 120`） | A07 | 「发子弹」是最高频运营动作之一，现在要背 id | 0.5 天 |
| 9 | **文档批量修正**（A17–A28 一轮）：删 `/dn ballistic`、`hud` 归客户端、`gear` 补前缀、AGENTS 配置表按 `ConfigPaths` 重写、刷兵路径、`lock_demo/decrypt_demo` 移除、Web 页面清单、`perm` 8 类、`rows` 256、reload 覆盖清单 | A16–A28 | 单条都小，合起来决定「文档能不能当运维手册用」 | 0.5 天 |
| 10 | **减少「游戏内 ↔ Web」往返**：`/dn raid edit` 支持数组（`spawns add/del`、`extract_points add/del`、`spawner_groups set`），`edit` 失败时列出可用字段 | A30 | 纯控制台现在开不出一局 | 1 天 |

**最值得先做的一件事**：**第 1 项（重写 `/dn help`）**。它不需要改任何逻辑，只改一个 lang 键 + 5 个 `help` 叶子，却直接消除「新管理员照文档敲命令全部失败」这个最伤信任的体验；而且这一步做完，A04/A07/A24/A25/A26 的文案部分一并解决，为后面 9 项建立了正确的「入口地图」。

---

## 附：复现方法（只读，可重复执行）

```bash
# 1) /dn 指令树（层级 + 行号）
python - <<'PY'
import io,re
p='src/main/java/com/deltanexus/system/server/CommandDN.java'
src=io.open(p,encoding='utf-8').read().split('\n')
nodes=[(len(l)-len(l.lstrip()),i,re.search(r'Commands\.(?:literal|argument)\("([^"]+)"\)',l).group(1))
       for i,l in enumerate(src,1) if re.search(r'Commands\.(?:literal|argument)\("',l)]
b=min(n[0] for n in nodes)
for ind,i,n in nodes: print('  '*((ind-b)//8)+n, 'L%d'%i)
PY

# 2) Web 页面 vs API 对照
python - <<'PY'
import re,io
h=io.open('src/main/resources/assets/deltanexus/web/index.html',encoding='utf-8').read()
print(re.search(r'const TABS\s*=\s*(\[[^\]]*\])',h).group(1))
cli=set(re.findall(r"['\"](/api/[a-z0-9_/\-]+)['\"]",h))
s=io.open('src/main/java/com/deltanexus/system/web/WebEditorServer.java',encoding='utf-8').read()
srv=set(re.findall(r'case "(/api/[a-z0-9_/\-]+)"',s))|set(re.findall(r'createContext\("(/api[^"]*)"',s))
print('front-only:',sorted(cli-srv)); print('server-only:',sorted(srv-cli))
PY

# 3) 配置目录实况
find run/config/deltanexus -maxdepth 2 -type f | sort
```
