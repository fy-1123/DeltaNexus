# 0.6.0Beta W13 — 用户反馈 14 项闭环计划（已完成）

> 版本号锁定 **0.6.0Beta**（`gradle.properties:34`），W13 全程未升版。
> 状态快照见 `docs/STATUS.md`；架构与历史见 `HANDOVER.md` / `README.md`；决策见 `docs/DECISIONS.md`。
> 本文件是 W13 的任务台账：任何离线会话接手先读本文件 + `docs/STATUS.md`。

## 0. 规则（已执行）

- 少猜多问：已向用户提问并得到明确选择（见 §1 决策表）。
- 迭代期一律 `python build/check-javac.py` 离线 javac 校验；交付前只跑 **1 次** `runGameTestServer` + 最后 `build` 打 jar。
- 语言文件用 Python 脚本改（`ensure_ascii=False, indent=2`），zh/en 键集必须一致（850/850）。

## 1. 用户反馈与决策（m00001 / Q&A 回答）— 全部闭环

| # | 用户反馈 | 决策 / 方案 | 状态 |
| --- | --- | --- | --- |
| 1 | 子弹等级不显示？不会要进战局才显示吧 | HUD 子弹行常驻，仅战局/撤离点/世界状态按 RUNNING 门禁（`client/hud/DnHudOverlay.java` 注释同步） | ✅ 完成 |
| 2 | 搜打撤/爆破入口分开，世界规则也分开 | `/dn raid`、`/dn bomb` 独立；`/dn world` 按 BOTH/RAID/BOMB 分组展示；新增 `/dn raid world`、`/dn bomb world`；Web 世界规则页按系统分栏 | ✅ 完成 |
| 3 | 压弹提示不像交易行/工作台那样在上方统一提示 | `BulletReloadQueue` 全部提示走 `displayClientMessage(..., true)` 动作栏（= 上方统一提示），界面内由 `DnFeedbackPass` 重绘 | ✅ 完成 |
| 4 | 接入并发模组（InfiniVerse） | 反射桥 + `DynamicMatchWorldProvider` 接线完成：测试注册、开局 `prepare`、传送/维度取用走动态世界、结束 `release` | ✅ 完成 |
| 5 | 刷兵改为搜打撤子系统，世界/时机由搜打撤配置 | `RaidSpawnerSession/Driver` + `RaidDefinition.SpawnerSettings`（`spawner_enabled/world/start_seconds/interval_seconds/groups/max_alive`）；删除 `/dn spawner` 与 `SpawnerCommand.java`；Web 刷兵页并入战局页 | ✅ 完成 |
| 6 | 打任意方块给战利品，连锁绑定删掉，只绑定容器用 | `LootService` 旧触发全 no-op；绑定为单方块单坐标（回归测试 `loot_bind_is_single_position_no_chain`）；只绑定容器入口生效 | ✅ 完成 |
| 7 | 弹甲系统：每个弹种×每个等级独立倍率；同等级不同弹种 R 键可区分 | 身份 = (弹药物品 id, 等级)：`tierFor(itemId, level)` 三段回退；NBT 逐发 `dn.BulletAmmo`/`dn.MagAmmo`；R 轮盘/指令/网络包按弹种选择；旧按等级 API 兼容 | ✅ 完成 |
| 8 | 搜打撤/爆破不要放在 admin 下，直接 /dn 根指令 | 根节点 `/dn raid`、`/dn bomb`；残留 `/dn spawner` 已删 | ✅ 完成 |
| 9 | `/dn ballistic ammo` 残留无用文件（ammo_0 等） | 仓库确认无 `ammo_0` 文件；`BallisticConfig` 加载时一次性清理旧 `ammo_tiers.json`/`armor_tiers.json`/`rules.json`（含回读校验） | ✅ 完成 |
| 10 | 还残留保险箱、电脑方块 | 用户选择「直接清掉」：删 6 个 computer/safe 资源、旧 config 条目、lang 键；死代码类保留但无入口 | ✅ 完成 |
| 11 | C4 安放点标记棒标题有问题 | 缺 lang 键导致标题显示原始 key；补 `gui.dn.tool.select.bomb.def.plant` 等键，物品名「C4 安放点标记棒」 | ✅ 完成 |
| 12 | 标记棒/辅助物品功能太少（用户澄清：界面标题/提示全是英文键） | 补 9 种标记棒物品名 + 全部选择界面标题/提示/消息键（zh/en 对齐） | ✅ 完成 |
| 13 | 战局名为什么用翻译键 | `display_name` 默认写中文字面量（示例战局/示例爆破）；`MatchNames` 对旧 `match.*` 键回退 id；`MatchDefinition` 兜底改 id | ✅ 完成 |
| 14 | 启用了战局，玩家界面显示没有战局 | 源码核对：`MatchLobbyService.entries` 列出全部 enabled 定义（`MatchRegistryTests.w12LobbyListsAllEnabledDefinitions` 绿）；空列表是旧 jar 现象 | ✅ 完成 |

## 2. 关键设计（实现位置）

### 2.1 子弹「弹种 × 等级」独立倍率（#7）

- `ballistic/bullets.json` `tiers[]` 允许同等级多条、用 `items` 区分；`BulletConfig` 新增 item→tier 映射与 `tierFor(itemId, level)`（精确 → 物品默认等级 → 等级全局表）。
- 逐发：`BulletAmmoNbt` 的 `dn.BulletTier` + `dn.BulletAmmo`；弹匣 `dn.MagLevels` + `dn.MagAmmo`（读取端按两者最大长度对齐）；枪械实体 `dn.BulletLevel` + `dn.BulletAmmo`。
- R 键：`BulletService.selectAmmo` / `ClientBulletState.availableAmmoEntries` / `C2SBulletReloadRequestPacket` 按弹种选择，轮盘显示「弹种 + 等级」。
- 兼容：保留旧 `AmmoSlot(int,int,int)`、`planReload(slots, need, selectedLevel)`、`tierByLevel(level)`；新逻辑优先，旧存档缺标签兜底。

### 2.2 世界规则分系统（#2）

- 指令：`WorldRuleCommand.worldNode(WorldSystem scope)`；根 `/dn world` 三组分区输出，`/dn raid world ...`、`/dn bomb world ...` 只列本系统；越权 `set` 报 `msg.dn.world.set.wrong_system`。
- Web：世界规则页 `features` 带 `system` 字段，按「通用 / 搜打撤 / 爆破」分栏。

### 2.3 刷兵并入搜打撤（#5）

- 删除 `CommandDN` 的 `/dn spawner` 挂载与 `spawner/SpawnerCommand.java`；点位/组数据层保留（炸弹安放点复用 pointgroups）。
- Web 删除「刷兵系统」独立页；`spawner_*` 字段并入战局（raids）编辑页，新增只读 `GET /api/match/point_groups`。

## 3. 文件分工（已按范围执行，无相互覆盖）

| 范围 | 文件 | 负责人 |
| --- | --- | --- |
| 子弹 #7 | `system/bullet/**`、`compat/tacz/{TaczBridge,TaczBulletEvents,TaczBulletSync}`、`test/BulletTests` | 子代理 bullet |
| Web #2/#5 | `assets/deltanexus/web/index.html`、`system/web/WebEditorServer.java` | 子代理 web |
| 清理 #6/#9/#10 | assets 残留、`ballistic/BallisticConfig` 废弃文件清理、`loot/**`、`container/**` | 子代理 cleanup |
| #14/#13/#2/#5/#8/#4/#1/#3、语言 #11/#12 | 指令/大厅/名称/InfiniVerse/语言 | Lead |
| 文档 | `AGENTS.md`、`docs/**`、`HANDOVER.md`、`README.md` | Lead（收尾） |

## 4. 验证协议（已执行）

1. `python build/check-javac.py` → `FILES=420 EXIT=0`。
2. 语言键：zh=en=850、键集一致；缺失审计仅余死代码引用（见 `docs/STATUS.md`）。
3. `./gradlew runGameTestServer --offline` → **376 用例全部通过**（`build/w13-gametest5.log`；收尾在未再改代码的工作树复跑 `build/w13-gametest6.log`，EXIT=0）。
4. `./gradlew build --offline` → `build/libs/deltanexus-0.6.0Beta.jar`。
5. 文档同步：`AGENTS.md`、`docs/PLAN-W13.md`、`docs/STATUS.md`、`docs/DECISIONS.md`、`HANDOVER.md`、`README.md` 均已写入 W13 变更与验证证据。
6. 14 项在最终汇报逐条对应。

## 5. 踩过的坑（供后续参考）

- 新测试类必须两处结构模板（`src/.../structures/<类名小写>.empty.snbt` + `run/gameteststructures/...`），否则 GameTestServer 崩溃。
- GameTest 假玩家无连接：`player.moveTo` 会走 `resetPosition` → NPE，用 `setPos`。
- 测试断言先于实现时注意「测试自身过期」：本次修了 4 处过期断言（`uniquePointId`、`areaGrid` 行优先、`needsTarget`、`orderedSlots`）。
- `run/` 世界目录与 `runGameTestServer` 互斥。
