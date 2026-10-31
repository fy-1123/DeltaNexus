# DeltaNexus 0.6.0Beta 全面评审：管理者 × 玩家双视角

> 评审时间：2026-10-21 · 评审对象：工作树中的 0.6.0Beta（W1–W13 全部未提交改动）
> 方法：只读代码/配置/语言/文档核对 + 静态统计；结论均带 `file:line` 证据。
> 说明：本文全部结论直接来自工作树代码/配置/语言/文档核对（证据行号见各条），不依赖子任务转述。

---

## 0. 结论（TL;DR）

0.6.0Beta 的**功能量已经很大**（战局/爆破/撤离点/战利品/弹甲/子弹分级/仓库/交易行/工作台/Web 编辑器），
但当前最影响观感与可用性的不是「缺功能」，而是三类**一致性债**：

1. **功能没接完**：撤离点 `lever` 需求没有任何运行时触发入口（拉杆/按钮都不生效）；
   `/dn help` 与部分帮助文案仍停留在 W7/W12 之前，写的是已删除的指令。
2. **文案与入口不统一**：中英混排（HUD 显示战局 id、弹种英文简称）、术语多种叫法、
   同一功能两个入口（`/dn class` 与 `/dn grid class`）、默认键位大多没绑但 help 里写了「B/V/G 键」。
3. **复杂度高但缺少引导**：`/dn` 根 27 个子命令、Web 编辑器 15 页 100+ 接口、9 根标记棒、
   战局 JSON 30+ 字段；新管理员/新玩家需要记很多入口，而错误提示很少告诉「下一步该做什么」。

建议按 **A（正确性修复）→ B（体验统一）→ C（结构收敛）** 三批做，A 批是「不修就是坏的」，B 批收益最大。

---

## 1. 评审范围

- 客户端：`system/client/**`（30 个 Screen/Overlay + 5 个 HUD 类）、按键、语言文件（zh/en 各 850 键）。
- 服务端：`server/**` 指令树、`match/**`（raid/bomb/core/worldrule）、`extract/**`、`loot/**`、
  `bullet/**`、`ballistic/**`、`tool/**`、`spawner/**`、`compat/**`、`web/**`。
- 配置：`run/config/deltanexus/**` 实际文件 + 各 `*Config` 默认写出。
- 文档：`README.md`、`HANDOVER.md`、`AGENTS.md`、`docs/**`、`.dnplan/**`。
- 测试：376 个 GameTest、Web 静态检查脚本。

---

## 2. P0：功能缺口（不修就是坏的）

### P0-1 撤离点「拉闸」需求永远不会满足（拉杆/按钮都没接）

- 需求模型：`extract/ExtractRequirement.java:32` `Mode.LEVER`，配置 `requirement.levers.point_group / need_all / need_count`。
- 判定：`extract/ExtractRequirementChecker.java:33` `levers(pulled, total, needAll, needCount)`。
- 运行时开关：`extract/ExtractService.java:325` `openLevers(matchId, pointId)`。
- **问题**：`openLevers` 在全仓**没有任何非测试调用者**（只有 `test/ExtractServiceTests.java:357-366` 调用）。
  代码自己也留了 TODO：`extract/ExtractService.java:38`「本波次不实现拉杆方块实体；W5 的拉杆接线在条件满足时调用」——
  W5 的接线从未落地。
- **影响**：任何把撤离点 `requirement.mode` 配成 `lever` 的服主，玩家永远无法完成需求 → 撤离点不可用；
  用户反馈「撤离点的拉杆不只是拉杆，按钮也行」正是这一功能没接线造成的误解。
- **建议修复**：
  1. 新增 `extract/ExtractLeverEvents`（Forge `PlayerInteractEvent.RightClickBlock`），
     识别 **拉杆（`LeverBlock`）与按钮（`ButtonBlock`）**（含 `minecraft:*_button` 与模组按钮，按接口判定而非 id 白名单）。
  2. 用右击方块坐标匹配 `levers.point_group` → `SpawnerWorldStore.groups()` → 点组内 spawner 的点位
     （`spawner/Spawner.java` 的 `SpawnerPoint{x,y,z,radius,enabled}`，按 ±1 格容差匹配）。
  3. 累计已触发点数：`need_all` 要求全部触发；否则达到 `need_count`；满足后调用 `ExtractService.openLevers(matchId, pointId)`。
  4. 缺失的交互反馈：动作栏显示「闸门进度 2/3」「按钮已触发」等（新增 lang 键，中英镜像）。
  5. GameTest：点组 3 点、按 2 次按钮 → `need_count=2` 满足；`need_all` 未满不满足；非点组方块不计。
- **需要拍板**（见 §7 Q1）：拉杆被关回去是否回退进度；满足后是否本局永久有效。

### P0-2 `/dn help` 与帮助文案严重过期（管理员/玩家都会被误导）

`lang/zh_cn.json` 的 `msg.dn.help`（990 字符）仍写着：

- 「§amatch§r 战局大厅」「§aextract§r 撤离点调试」「§abomb§r 爆破调试」客户端命令 —— W12 起已并入 `/dn raid` / `/dn bomb`；
- 「§aadmin§r 管理入口：/dn admin match|extract|bomb」—— `/dn admin` 已不存在；
- 「§aspawner§r 刷兵系统（零活动）」—— `/dn spawner` 已删除（W13）；
- 「§aballistic§r 弹甲配置」—— `/dn ballistic` 已不存在（只有 `/dn bullet`）；
- `msg.dn.help.reload` 只列「配方/升级树/工作台/权限/安全箱限制/交易行」，漏了世界规则、战局、撤离点、战利品、子弹、价值表；
- `msg.dn.help.open` 写「B 键 / V 键 / G 键」，但 `client/KeyBindings.java:31-47` 里
  `OPEN_WAREHOUSE / OPEN_SPECIAL / OPEN_WORKBENCH` 默认都是 `InputConstants.UNKNOWN`（未绑定）——help 与默认键位互相矛盾。

**建议**：重写 `msg.dn.help` / `msg.dn.help.*`（zh/en），以实际指令树为准；`/dn help` 输出按「玩家」与「管理」两块分组，
并补 `/dn help` 覆盖 raid/bomb 的说明。en_us 同步（当前 en 无中文，但同样过期）。

### P0-3 撤离点 `display_name` 仍用翻译键（与 W13 #13 决策不一致）

- `extract/ExtractPoint.java:171-172` 默认 `DISPLAY_KEY_PREFIX + id`（`match.extract.<id>`），
  `toJson` 也写翻译键（`ExtractPoint.java:351`）；HUD 用 `Component.translatable(...)` 渲染（`client/hud/DnHudOverlay.java:250`）。
- 实例：`run/config/deltanexus/extract/points.json` 的 `display_name` = `"match.extract.example"`，
  界面上会显示原始键（或翻译缺失时显示键名），与「战局名字面量」的修复不一致。
- **建议**：`ExtractPoint` 改为字面量语义（默认 `id` 或「示例撤离点」），旧 `match.extract.*` 键按
  `MatchNames` 同款规则回退 id；同步 Web 撤离点页字段说明与文档。**注意**：这是配置语义变更，需迁移旧 JSON。

---

## 3. P1：玩家视角体验问题

### P1-1 中英混合 / 术语不统一

证据与分类：

- **HUD 顶栏直接显示战局 id**：`client/hud/DnHudOverlay.java:213`（`headerLine` 用 `ClientMatchState.selfMatchId()`）；
  格式键 `gui.dn.hud.header = %s · %s · %s · %s`（中文标签 + 英文 id，观感即「中英混合」）。
  建议：优先显示大厅缓存的 `display_name`（缺失回退 id），协议不需要大改（大厅列表已带 displayName）。
- **弹种简称来自物品 id**：`client/gui/BulletLevelWheelScreen.java:228` 注释「去掉命名空间与 TACZ 的 ammo_ 前缀」，
  即轮盘/HUD 上显示 `556`、`762` 这类英文缩写；可接受但建议取 TACZ 弹药显示名或 `bullets.json` 加 `display_name`。
- **zh_cn 中 81 条含 ASCII 词**：多数是合理技术词（NBT、Vault、Shift、PlayerPoints、tacz id），
  需逐条决定「保留 / 翻译 / 加注释」；en_us 无中文（0 条），这点是好的。
- **9 处服务端硬编码中文**（英文玩家永远看到中文）：
  `server/CommandDN.java:1712,1717,1775,1780,1817,1879`；`server/TradeAdminHandler.java:639,643,974`。
  建议改为 lang 键。
- **术语对照（建议统一）**：
  | 现状多种叫法 | 建议统一 |
  | --- | --- |
  | 战局 / 对局 / 摸金 / 搜打撤 / 撤离模式 | **搜打撤**（raid）；**爆破**（bomb）；「战局」仅作两者统称 |
  | 弹匣 / 弹夹 / 压弹 / 换弹 | **换弹**（动作）、**弹匣**（容器）；避免「压弹」 |
  | 标记棒 / 辅助物品 / 配置物品 | **标记棒**（对外物品名）、**配置工具**（统称） |
  | 仓库 / 仓储 | **仓库** |
  | 特勤处 / 特殊工作台 | **特勤处** |

### P1-2 9 根标记棒：功能重叠、难找、创造页挤

`tool/ToolItems.java`：撤离点、战局出生点、刷兵点、C4 安放点、C4 拆包点、战利品试抽、价值查询、世界规则、传送，共 9 根，
全部 `stacksTo(1)`，模型复用 `minecraft:item/stick`，物品栏里几乎长得一样。

建议（二选一，见 §7 Q4）：
- **方案 A（推荐，改动小）**：保留 9 个物品 id（兼容），创造页分两组命名
  「配置工具：…」「玩家辅助：…」，tooltip 第一行写「右键空气/方块 打开选择」；
- **方案 B（体验最好，改动中）**：合并为 2 件——「配置棒」（右键开模式轮盘：撤离点/出生点/安放点/拆包点/刷兵点/世界规则/传送）
  + 「玩家辅助棒」（价值查询/战利品试抽）；旧 9 个 id 保留为隐藏别名。

### P1-3 默认键位与 help 矛盾、主要入口难发现

- `client/KeyBindings.java`：仓库/工作台/特勤处/交易行/HUD 编辑器默认**全部未绑定**；
  只有 M（大厅）、R（旋转/换弹）、左 Alt（切换子弹）有默认值；而 `msg.dn.help.open` 写「B/V/G 键」。
- `ROTATE_ITEM` 与 `BULLET_RELOAD` 默认都是 R（不同界面上下文，但新手会以为冲突；`checkConflicts` 只提示）。
- 建议：至少给「仓库/工作台」默认键（如 B/G），或在首次进服提示「按 M 打开战局大厅，按键可自定义」；
  help 中的默认键位改为「默认未绑定，可在按键设置中绑定」。

### P1-4 大厅入口与列表体验

- 按 M 默认打开 **RAID** 页；只玩爆破的玩家需要 TAB 或 `/dn bomb`（可发现性差）。
- `ClientMatchState` 缓存为空时会自动查询（`client/gui/MatchLobbyScreen.java:161-163`），
  「启用战局但大厅空」在 W13 源码已修（列出全部 enabled 定义）+ GameTest 覆盖，**旧 jar 才会空**。
- 建议：大厅标题栏显示「当前页：搜打撤/爆破」与切换提示；空列表时文案加「去 Web 编辑器启用战局」的指引。

### P1-5 HUD 信息密度

- `HudElement` 仅 4 个（战局/撤离点/世界状态/子弹等级），但撤离点分页 + 需求行 + 世界状态 + 子弹行叠在右上，
  小屏/高 GUI 缩放时容易挤（`MAX_LINES` 截断，需求行可能被挤掉）。
- 建议：HUD 编辑器加「预览小地图/紧凑模式」；撤离点需求行优先于世界状态下移；默认关掉世界状态。

---

## 4. P1：管理端体验问题

### P1-1 指令树过宽 + 重复入口

- `/dn` 根实际 27 个子命令：`open/reload/export/setting/warehouse/info/workbench/recipe/tree/data/safe/perm/feature/grid/class/web/trade/gear/lore/world/raid/bomb/loot/bullet/tool/migrate/help`
  （`server/CommandDN.java:160` 起）。
- **重复**：`/dn class ...` 与 `/dn grid class ...` 完全等价（`CommandDN.java` 根 class 节点注释写着「与 /dn grid class 等价」）——
  建议保留 `/dn class` 为别名并在 help 标注，或直接合并。
- `/dn raid extract ...` 三层（raid → extract → create/pos/edit），而 `/dn bomb` 下又挂 `/dn bomb world`；
  根还有 `/dn world` 三种视图。入口多但 help 里没有一张「我该用哪个」的路线图。
- 建议：help 增加「常见任务 → 指令」对照（开战局、配撤离点、发子弹、改规则、查绑定）；
  对重复入口标记 deprecated（不删，避免破坏服主脚本）。

### P1-2 Web 编辑器：页面多、字段多、说明少、保存/重载链路不清

- 15 个页面（`sec-safe/cfgworldrules/cfgloot/player/trade/recipe/perm/workbench/settings/cfgextract/grid/cfgballistic/lore/tree/cfgmatch`），
  `web/index.html` 6135 行；`WebEditorServer` 100+ 个 `/api/*` 路由（含 `/api/reload`、`/api/export`）。
- 已有保存反馈（「已保存」×3 处）与 reload 调用，但字段级说明/校验提示少（placeholder 61 个，多为默认值提示）；
  配置非法时是否指出具体字段需逐页核对（子报告详列）。
- 建议：每页顶部 1 行「本页改哪个 json → 保存后是否自动 reload」；表格字段加 tooltip；
  高级 RAW JSON 入口收进「高级」折叠区；保存成功后统一 toast「已保存并重载（或：需 /dn reload）」。

### P1-3 配置与版本历史可读性

- `run/config/deltanexus/` 有 10 个 `*.legacy.bak`（旧扁平配置迁移产物）仍在主目录，服主容易困惑；
  建议移到 `legacy/` 子目录或首次迁移后提示可删。
- `README.md` 版本历史里出现 **37 处「0.6.0Beta」**（W1–W13 每轮都加一行），找「当前行为」很难；
  建议按 W 合并成 1 条 0.6.0Beta 概要（详细过程留在 `.dnplan/` 与 `docs/PLAN-*`），README 只保留功能面。
- README 466 行 / HANDOVER 795 行，两者功能描述大量重叠；建议 README 面向使用者、HANDOVER 面向维护者，
  删除重复段落（docs/ 已开始承接计划与状态）。

---

## 5. P2：打磨项

1. **死代码/残留**：`container/PuzzleContainerBlockEntity`、`PuzzleContainerMenu` 已无方块入口（仅测试/兼容引用），
   lang 里仍残留 `block.deltanexus.computer|safe`（仅该类引用）。建议加 `@Deprecated` 注释或删除并改测试。
2. **grid v2 残留**：`.dnplan/GRID_DUPLICATION_AUDIT.md` 的 F1 大文件已删，目录只剩 `grid/v2/PlayerInventoryView.java`，
   建议确认无引用后删除或移入 core。
3. **标记棒获取方式**：9 棒只在创造页，生存服主如何发放没说明；建议 `/dn tool give <stick>` 或绑定在 Web 后台。
4. **测试/回归易漏**：新增测试类必须两处结构模板 + 手动注册（AGENTS.md §2），无 CI；建议一个 `build/check-all.py`
   串联 javac/lang/测试注册检查。
5. **Web 与游戏内双入口**：同一配置两处可改（Web vs 指令），冲突时以最后一次 reload 为准但无提示；
   建议 Web 保存后回显「已 reload 覆盖内存配置」。
6. **错误提示**：大量指令失败只回「未知 xxx」；建议统一附「可用值列表/正确用法」。
7. **英文玩家支持**：9 处硬编码中文 + help 过期；修复后 en_us 才算真正可用（现有 en 键齐全，基础好）。

---

## 6. 建议实施批次

| 批次 | 内容 | 为什么先做 | 预估 |
| --- | --- | --- | --- |
| **A 正确性** | P0-1 拉杆/按钮接线 + P0-2 help 重写 + P0-3 撤离点名称字面量 | 不修就是坏（需求无法完成、帮助误导） | 0.5–1 天 |
| **B 体验统一** | 术语/中英统一、HUD 显示 display_name、键位与 help 一致、大厅提示、9 棒分组（方案 A）、Web 页顶说明 | 用户直接观感，收益最大 | 0.5–1 天 |
| **C 结构收敛** | 合并重复指令入口、README 版本历史瘦身、legacy 目录、死代码清理、Web 高级区折叠、check-all 脚本 | 降低长期维护成本，不改行为 | 1–2 天 |

每批完成后：`python build/check-javac.py` → 1 次全量 GameTest（基线 376 + 新增用例）→ 1 次 build；
文档同步 `docs/STATUS.md` / AGENTS.md / README / HANDOVER。

---

## 7. 需要你拍板（拍完我再动手）

1. **拉杆/按钮语义**：满足后本局永久开启？拉杆被关回去是否回退进度？
   `need_all` 与 `need_count` 是否都支持按钮？
2. **本轮范围**：只做 A 批（正确性）、A+B（推荐）、还是 A+B+C？（我建议 A+B）
3. **9 根标记棒**：方案 A（保留 9 个、分组+tooltip）还是方案 B（合并成 2 根 + 旧 id 别名）？
4. **术语统一口径**：是否按 §3 P1-1 的对照表统一（搜打撤/爆破/换弹/弹匣/标记棒/仓库/特勤处）？
5. **撤离点名称**：改成字面量（会迁移旧 JSON，旧 `match.extract.*` 键自动回退 id）可以吗？
6. **默认键位**：是否给仓库/工作台加默认键（比如 B/G），还是保持全部未绑定、只改 help 文案？
