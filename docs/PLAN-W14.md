# W14 · 0.6.0Beta 全面优化计划（A 批正确性 + B 批体验统一）

> 本文件是 W14 的任务台账。任何接手者先读本文件 + `AGENTS.md` + `docs/STATUS.md`，再看 `HANDOVER.md`。
> **版本号锁定 0.6.0Beta**：不得改 `gradle.properties:34`，不得新增版本历史行。

## 0. 规则

1. 迭代期只用 `python build/check-javac.py`（离线 javac）；**交付前**才跑一次
   `./gradlew compileJava --offline`、一次 `./gradlew runGameTestServer --offline`、一次 `./gradlew build --offline`。
2. 语言文件用 Python 脚本读写（`ensure_ascii=False, indent=2`，末尾换行），zh/en 键集必须相等。
3. 重要结论写进 `docs/` 与 `AGENTS.md`，不依赖对话上下文。
4. 每项改动在下面表格里记录状态与验证证据；未验证的一律标 🟡。

## 1. 需求来源

用户（m01425）：「撤离点的拉杆不只是拉杆，按钮也行；其实我感觉现在还是怪怪的，界面有中英混合，
设计有点复杂，使用有点不佳，请你遍历所以 0.6.0 版本的内容，看看 0.6.0 版本所有地方，从管理者、
用户的角度看有没有要优化/修改的地方」。

用户拍板（ask_user_question 六问）：

| # | 问题 | 决定 |
| --- | --- | --- |
| 1 | 本轮范围 | **A+B**（A 正确性；B 体验统一），C 批（大改 IA/Web 合并）暂不做 |
| 2 | 拉杆语义 | 满足后**本局永久开启，关回去不回退**；按钮与拉杆等价 |
| 3 | 标记棒 | 方案 A：保留 9 根物品 id，创造页分两页 + tooltip 区分用途 |
| 4 | 术语 | 统一：战局 / 搜打撤 / 换弹 / 弹匣 / 标记棒 / 仓库 / 特勤处 / 安全箱 / 网格背包 / 指令 |
| 5 | 撤离点名 | `display_name` 即字面量；旧 `match.extract.*` / `*.name` 键回退 id（不再要求翻译键） |
| 6 | 键位 | 全部默认不绑定，除 R 键（换弹/旋转物品） |

## 2. 任务表

| ID | 内容 | 状态 | 证据 |
| --- | --- | --- | --- |
| A1 | 撤离点拉杆/按钮接线：`ExtractLeverService`（右键 LeverBlock/ButtonBlock → 点位组匹配 → `ExtractLeverProgress` 去重计数 → 达标 `ExtractService.openLevers`，战局内永续、终局清理） | 🟡 代码+离线类型检查过，待 GameTest | `extract/ExtractLeverService.java`、`ExtractLeverProgress.java`；`ExtractService.clearLeversForRaid`；`MatchEvents`/`MatchRegistry`/`BombCatalog` 终局清理；`test/ExtractServiceTests` 新增 2 用例 |
| A2 | `/dn help` 重写：分段总览 + 真实指令 + 裸 `/dn` 打印帮助 + `/dn help <模块>` + raid/bomb/loot/bullet/tool 的 help 叶子；修正过期数字（仓库 256、权限 8 类、reload 全模块） | 🟡 admin-dev 进行中 | `CommandDN.java`、`build/w14-admin-lang.py` |
| A3 | 撤离点名字面量：`ExtractPoint` 构造/`defaultJson`/`toJson` 落字面量，旧键解析时回退 id；Web 撤离点页标签改「直接写玩家可见文本」、默认值改 id | 🟡 Java+Web 已改，待 GameTest | `ExtractPoint.java`、`ExtractNames.java`、`ExtractServiceTests` 新用例；`web/index.html` |
| A4 | 统一热重载：新增 `server/DnReloadService.reloadAll`，`/dn reload`、Web 顶栏重载、Web 模块 all 全部复用它（原 Web 少 9 个模块） | 🟡 admin-dev 进行中 | `server/DnReloadService.java`、`CommandDN.reload`、`WebEditorServer.doReload/configReloadModule` |
| B1 | 术语统一 + 去硬编码中文：zh 文案按拍板词表统一；玩家可见英文键补齐 | 🟡 ux-dev 进行中 | `lang/zh_cn.json`、`lang/en_us.json` |
| B2 | HUD 名称：战局标题用 display_name（回退 id）并带标签；撤离点名/维度名 `translatableWithFallback`；合并 `ExtractHudOverlay` 重复逻辑 | 🟡 ux-dev 进行中 | `client/hud/DnHudOverlay.java`、`client/gui/ExtractHudOverlay.java` |
| B3 | 键位：除 R 外全部默认未绑定（M 大厅、左 Alt 切换子弹也取消），同步改提示文案 | 🟡 ux-dev 进行中 | `client/KeyBindings.java` |
| B4 | 大厅空列表提示：明确告诉玩家去 Web 后台启用战局并刷新 | 🟡 ux-dev 进行中 | `client/gui/MatchLobbyScreen.java`、lang |
| B5 | 标记棒：创造页拆「物品/工具」两页 + 9 根各自 tooltip + `/dn tool give` 覆盖 9 种 | 🟡 ux-dev 进行中 | `tool/ModCreativeTabs.java`、`tool/ToolStickItem.java`、`server/ToolCommand.java` |
| D1 | 文档：PLAN-W14 / STATUS / DECISIONS / AGENTS / HANDOVER / README 同步 | 🟡 本文已建，其余待收尾 | `docs/PLAN-W14.md` |

## 3. 关键设计

### A1 拉杆/按钮（永久机关）

- 数据：`requirement.mode=lever` 的 `levers.point_group` 复用刷兵点位组
  （`SavedData deltanexus_spawner` 的 groups → `SpawnerWorldStore.groups()`，可写单个刷兵器名）。
- 事件：`PlayerInteractEvent.RightClickBlock`（仅服务端），方块为 `LeverBlock` 或 `ButtonBlock` 才处理；
  与组内点位坐标匹配（半径 `max(1.5, 点位半径)`，垂直 3 格）。
- 进度：`ExtractLeverProgress.trigger(matchId, pointId, globalPointName)` 去重（同一点位重复点击不加速）；
  `need_all` 或 `need_count` 判定由 `satisfied(...)` 统一。
- 达成：调用既有 `ExtractService.openLevers(matchId, pointId)`，之后 `requirementSatisfied` 恒真；
  「关回去不回退」= 已 open 标记只由终局/重载清理。
- 清理：`ExtractService.clearLeversForRaid` 在战局 ENDED、强制 stop、同名重启前调用；
  `invalidateAll`（配置重载）全清。

### A4 统一重载

`DnReloadService.reloadAll(server)` 为唯一实现：配方/升级树/工作台/权限/安全箱/交易/全局 lore/装备表/
刷兵/世界规则（含下发）/战局全局+定义+爆破/价值表/撤离点（含 `invalidateAll` + 拉杆进度）/战利品/
弹甲兼容层/子弹/弹匣/解谜容器 + 自动扩容仓库行 + 交易行与 lore 下发。

## 4. 验证协议

1. `python build/check-javac.py` → EXIT=0。
2. `python build/w13-lang-check.py` → PASS（zh/en 键集相等），缺失审计无新增玩家可见裸键。
3. 一次 `./gradlew runGameTestServer --offline` → `All N required tests passed`（基线 376 + 新增用例）。
4. 一次 `./gradlew build --offline` → `build/libs/deltanexus-0.6.0Beta.jar`。
5. Web 静态检查：`python build/w13-web-verify.py` / `node --check build/w13-web-inline.js`（若 Web 有改动）。
6. 逐项对照用户反馈汇报（A/B 每项一句结果 + 证据）。

## 5. 风险

- 动态维度 + 拉杆：拉杆方块必须与撤离点同维度（已校验 `point.dimension()`）。
- GameTest 假玩家：用 `setPos` 不要 `moveTo`（会走连接同步 NPE）。
- 新测试类必须双份结构模板（src + run/gameteststructures），否则 GameTestServer 启动即崩。
- 并发：两个 teammate 分别改客户端/服务端文件；语言文件只由 ux-dev 写，admin-dev 只产出脚本由 Lead 运行。

## 9. 最终结果（2026-10-21）

| 交付 | 结果 | 证据 |
| --- | --- | --- |
| A1 撤离点拉杆/按钮 | ✅ | `extract/ExtractLeverService`、`match/core/ExtractLeverProgress`、`test/ExtractLeverTests`（2 例）；永久开启不回退 |
| A2 `/dn help` + 模块 help | ✅ | `server/CommandDN` root executes + `/dn help <module>`；`build/w14-smoke` 169 断言 |
| A3 撤离点名/Web 默认 | ✅ | `extract/ExtractNames`；`WebConfig.DEFAULT_ENABLED=false` + 127.0.0.1；README/测试同步 |
| A4 统一重载 | ✅ | `server/DnReloadService.reloadAll()`；三入口委托；smoke 断言 |
| B1 术语统一 | ✅ | zh/en 885 键；旧词（压弹/摸金/对局/特殊工作台/保险箱/命令/格式背包）清零 |
| B2 HUD 字面量名/维度回退 | ✅ | `DnHudOverlay`/`ExtractHudOverlay` 走 `display_name` 与 `translatableWithFallback` |
| B3 键位默认全不绑（仅 R） | ✅ | `KeyBindings` 7 项 UNKNOWN + 仅 ROTATE_ITEM/BULLET_RELOAD 为 R |
| B4 大厅空列表提示 | ✅ | `MatchLobbyScreen` 空态提示指向 Web enabled + 刷新 |
| B5 标记棒分页 + tooltip | ✅ | `ModCreativeTabs` 两页；`/dn tool give` 9 种；tooltip 全语言键 |
| 验证 | ✅ | check-javac 424 EXIT=0；lang 885/885 PASS；GameTest **378 全绿**（w14-gametest4.log，2026-10-22 收尾复跑）；build 成功（jar 3,616,947 B） |
| 未做（C 批） | ⏸ | 命令树压缩、Web 页合并、移动端布局重构（用户明确本轮不做） |
