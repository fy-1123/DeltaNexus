# DeltaNexus 状态表（STATUS）

> 用途：记录**哪些结论在当前工作树下可用**，避免反复跑 gradle。每次交付/大改后更新。
> **本文件是验证状态的唯一事实源**（见 `docs/LEAD-PROMPT.md` §5）；其它文档里的状态表只是它的视图，不许并存两份。
> 最近更新：2026-11-06（**W23 性能审计完成**：四处热路径修复 + 三个新 GameTest 先红后绿，类型检查 `FILES=433 EXIT=0`、**398** 全量 GameTest、jar 3,709,634 B、语言键仍 951/951；证据锚点见 §0 与 §2，审计台账见 `docs/AUDIT-PERF-W23.md`，决策见 `docs/DECISIONS.md` D-38，验收结论见 §6）。版本号 `0.6.0Beta`（`gradle.properties:34`，W13–W23 均未改动）。

## 0. 快照

| 项 | 值 |
| --- | --- |
| 版本 | `0.6.0Beta`（未升版） |
| 分支 / 最后提交 | `main` / 最新提交（W23 性能审计后存档：W23 性能审计 + gitignore 视频目录 + W19–W22 + B1 + 文档，父提交 `7edd44f`）；**未推送**，`origin/main` 落后 **4 个提交**（自身哈希见 `git log -1`，此处不写以免 amend 后失真） |
| 最近全量 GameTest 绿 | `run/logs/latest.log:229` → `All 398 required tests passed :)`（2026-11-06 17:52:27，W23 性能审计后；基线 395 → 398 = 新增 3 例快照/缓存/回收契约） |
| 最近打包 | W23 性能审计后 `./gradlew build --offline --no-daemon` → `build/libs/deltanexus-0.6.0Beta.jar`（3,709,634 B，2026-11-06 18:07，1433 条目；`BUILD SUCCESSFUL in 2m 2s`；较 W19–W22 验收的 3,706,197 B 增 3,437 B） |
| 语言键 | zh_cn = en_us = **951**，键集一致（W22 新增 9 个 `/dn class search` 回执与帮助键：942 → 951） |
| 迭代期类型检查 | `python build/check-javac.py` → `FILES=433 EXIT=0` |
| Web 内联脚本 | `node --check` 通过（208,272 字符内联脚本；W19 删掉高级折叠区 / by_trigger / 旧版兜底渲染后变小） |

## 1. 状态图例

- ✅ 当前工作树可用（有最近一次成功记录）
- 🟡 部分可用 / 需要重跑
- ⛔ 不可用或结果已过期
- ⏸ 本轮未执行（不是失败）

## 2. 验证结果表

| 检查 | 状态 | 证据锚点（没有锚点的「已验证」等于没验） | 失效触发（命中即重跑） |
| --- | --- | --- | --- |
| 离线全量类型检查 | ✅ | `python build/check-javac.py` → `FILES=433 EXIT=0`（2026-11-06 17:19，W23 性能审计后；文件数仍 433，四处修复只改内容不加类） | 任意 `.java` 改动 / 增删第三方编译期 jar（须同步 `check-javac.py` 的 extra 列表） |
| 语言键一致 + 占位符审计 | ✅ | `python build/w13-lang-check.py` → `zh keys = 951, en keys = 951` / `LANG CHECK: PASS (key sets identical)`（2026-11-05 22:41 验收复跑） | 任意 `zh_cn.json` / `en_us.json` 改动 |
| 全量 GameTest（398 用例） | ✅ | `build/w23perf-gametest.log:1149` 与 `run/logs/latest.log:229` → `All 398 required tests passed :)`（2026-11-06 17:52:27，W23 性能审计后，基线 395 → 398）；**W23 新增 3 例**（`MatchCoreTests.match_instances_snapshot_cache`、`ExtractServiceTests.extract_team_allowed_points_cached`、`LootServiceTests.loot_container_registry_pruned`，均插在既有已注册类里、未新建测试类故无需新结构模板）；批次求和 100+100+100+98 = 398（GameTest 成功时不逐条打印用例名，只能靠批次求和核对，不能靠名字搜索）；历史：`run/logs/latest.log:230` → `All 395 required tests passed :)`（2026-11-05 22:00:07，m07096 验收复跑）；W22 新增 3 例（`loot_spreads_drops_across_slots` / `searched_container_reopens_with_leftovers` / `class_search_seconds_fall_back_to_default`），并把例 6 的「第 0 格」硬断言改成扫格找占位格（随机铺格后第 0 格未必有内容）。W21 删 `ClientLootSearchStateTests`（8 例），把 3 个用例改成 `beginLoot` + `tick` 语义（`begin_loot_fills_placeholder_then_reveals_into_slots` / `exhausted_container_enters_cooldown` / `no_reset_seconds_means_no_cooldown`）与 `loot_container_menu_removed_pauses_session`；m07096 修复后例 10 `exhausted_container_enters_cooldown` 补两段断言（冷却中仍有剩货必须能打开、拿空后冷却才拦人） | 任意 `src/main` / `src/test` 改动；用例基线变化；新增测试类未注册或缺结构模板（会静默不跑/启动即崩） |
| 打包 jar | ✅ | `./gradlew build --offline --no-daemon` → `build/libs/deltanexus-0.6.0Beta.jar` **3,709,634 B**（2026-11-06 18:07，jar 共 1433 条目；`build/w23perf-build.log:39` `BUILD SUCCESSFUL in 2m 2s`）；抽查含 `LootSearchService.class` / `LootSearchService$PositionKey.class` / `LootSearchService$ResetReport.class` / `LootSearchSession.class` / `LootContainerMenu$LootSlot.class` / `GridClassConfig.class` / `LootItems.class` / `LootContainerMenu.class` / `LootContainerMenu$LootSlot.class` / `DnContainerScreen.class` / `assets/deltanexus/models/item/loot_search_item.json`，且**无任何 `SearchProgressPacket` / `LootRevealPacket` / `ClientLootSearchState` 残留**；jar 内 `assets/deltanexus/lang/zh_cn.json` = 951 键 | 任意源码或资源改动；交付前必重跑 |
| 网络包注册项 | ✅ | `PacketHandler.java` 里 `        c2s(` **42** 处 + `        s2c(` **30** 处 = **72**；`PROTOCOL` 仍 `"dn6"`（2026-11-04 实测；W21 删 4 个搜索包） | 增删任何 `C2S*` / `S2C*` 包 |
| ModularUI 分层完整性 | ✅ | `ModularUIRuntime.java` 内 `grep -c "brachy\."` = **0**（2026-11-03 复跑） | 任何改动 `ModularUIRuntime` 的操作 |
| 指令/管理端烟测（裸 JVM 可执行断言） | ✅ | `python build/w14-smoke/run-smoke.py` → `SMOKE pass=169 fail=0`（2026-11-05 21:56 验收复跑，W22 的 `/dn class search` 子树合入后计数仍 169） | `/dn` 指令树或 help/reload 改动后 |
| Web 静态检查 | ✅ | `node --check` 通过（208,272 字符内联脚本） | `web/index.html` 或 `WebEditorServer.java` 改动后 |
| Web 人工浏览器回归 | ⏸ | 未执行（无头环境）；建议装新 jar 后人工点一次全部页面 | 交付验收时 |
| 服务端/客户端 UI 手测（HUD 三面板/大厅/撤离点） | ⏸ | 未执行；HUD 面板由客户端代码控制，无 GameTest 覆盖 | 交付验收时 |
| 游戏内配置页（`/dn config world` / `/dn config loot`，ModularUI） | ⏸ | 未做目视手测。GameTest 覆盖「未装库降级」「改开关包往返」「表级字段写回/拒绝/拉清单」「条目树整棵写回/拒绝」，但**界面渲染、三组新主题（button/textField/closeButton）、双页签、条目树缩进列表、二级编辑 Dialog 均无自动覆盖**，必须装 jar 人工点一次 | 交付验收时 |
| 移动端布局（C 批） | ⏸ | 未做（用户明确本轮不做 C） | 后续轮次 |

## 3. 测试注册与基线（398）

- 注册入口：`DeltaNexus` 构造器测试注册块（`XxxTests.register()`）。
- 新增测试类必须**两处**放结构模板：`src/main/resources/data/deltanexus/structures/<类名小写>.empty.snbt` 与 `run/gameteststructures/<类名小写>.empty.snbt`（`run/` 被 gitignore，换机/清档后需重建，否则 `runGameTestServer` 启动即崩）。
- **B1 新增测试类**：`LootBindingCapabilityTests`（现 **16 例**）——B1 5 例（`binding_survives_block_entity_nbt_roundtrip`、`binding_disappears_with_block`、`only_block_entities_are_bindable`、`open_mode_defaults_and_roundtrips`、`facade_signatures_still_work`）+ 修复轮 2 例（`revealed_items_are_remembered_and_replayed` → **W21 改名为 `begin_loot_fills_placeholder_then_reveals_into_slots` 并改语义**、`loot_command_arguments_have_table_id_suggestions`）+ W19 8 例（`table_level_fields_roundtrip`、`container_title_uses_display_name`、`exhausted_container_enters_cooldown`、`no_reset_seconds_means_no_cooldown`、`loot_command_exposes_openmode_and_reset`、`loot_config_screen_updates_table_fields`、`loot_config_screen_rejects_bad_input`、`loot_config_request_lists_tables` + 补丁 1 例 `loot_command_sets_table_fields`），已在 `DeltaNexus` 构造器 `:112` 后注册；结构模板 `lootbindingcapabilitytests.empty.snbt` 两处已放。**B1 删除 1 例**：`LootTests.loot_linkdata_roundtrip`（`LootLinkData` 类已删）；**W19 删除 2 例**：`LootServiceTests.loot_legacy_entrypoints_noop`、`LootTests.loot_migrate_v2_and_v1`（旧触发与 v1/v2 迁移已彻底删除）。
- W16 新增：`WorldRuleTests.worldrule_set_packet_roundtrip`（`C2SSetWorldRulePacket` 编解码往返）、`WorldRuleTests.worldrule_config_ui_degrades_without_modularui`（未装 ModularUI 时探测/入口不抛、返回 false）、`I18nTests.i18n_w16_config_ui_keys_present`（`msg.dn.config.*` 配置页文案键齐备）。全部加在既有已注册类里，未新建测试类、无需新结构模板。
- W15 新增：`RaidMatchTests.raid_definition_team_extract_points`、`ExtractServiceTests.extract_team_allowed_points`、`MatchRegistryTests.w15LobbyValueRangeFromDefinition`（未新建测试类，无需新结构模板）。
- 历史转发注册：`RaidMatchTests.register()` 内转发 `RaidSpawnerTests`（18 例）；`InfiniverseCompatTests`（6 例）已显式注册；W13 起显式注册 `ToolSelectTests`/`ToolStickTests`/`PointMarkerTests`/`ItemValueLoreTests`。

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

## 4. W16 关键结论（当前可用）

- **ModularUI 3.3.1 是必需前置**（W18 起 `mods.toml` `mandatory=true` + `side="CLIENT"` + `[3.3,)`）：客户端缺库/版本过低启动失败属预期；专用服务端与 `runGameTestServer` 不装库仍可跑。`ModularUIRuntime` 不含任何 `brachy.*` 引用（探测与兜底保留），库类型只出现在 `ModularUIBridge` 与被它打开的 Screen 里。
- **编译必须用 `-dev.jar`**（`libs/modularui-mc1.20.1-3.3.1-dev.jar`，official 映射）；`build/check-javac.py` 的 extra 列表已含它。
- **`/dn config world`** 打开世界规则 16 开关页（按通用/搜打撤/爆破三段分组，组内顺序 = 位图位序）；改动经 C2S `C2SSetWorldRulePacket` 回写，服务端四步 `setDimension → save() → invalidate() → sendToAll()`。
- **协议为 `dn6`**（69 个注册项 = C2S 40 + S2C 29）；旧客户端会被 Version test 拒绝，属预期。B1 未加新包，协议不变。
- 语言键 883/883；GameTest 390（B1 时点）。协议 `dn6` 注册项 B1 时 69 个；W19 UI 重做后为 76 个 = C2S 44 + S2C 32；**W21 删除 4 个搜索包后为 72 个 = C2S 42 + S2C 30**，协议字符串仍 `dn6`。

## 4a. W17 关键结论（当前可用）

- **配色统一到仓库色系**：`client/modularui/DnModularTheme` 以 **Java 侧注册** `dn` 主题（`IThemeApi.get().registerTheme`），颜色全部引用 `DnUiTheme` 常量，不另抄色号；父主题 `DEFAULT`（不用 `vanilla`，避免带回原版贴图）。
- **登记必须在 `FMLCommonSetupEvent`**（`ClientSetup.java:39-42`）：放 `FMLClientSetupEvent` 会与 `ThemeManager#apply` 在第一次资源重载里并发，晚一步主题就丢一次。
- **两个坑**：①每个 widget 主题必须成对写 `:hover`（否则悬停背景被标成 `"none"`、回退到常规态背景，悬停毫无视觉反馈）；②开关外观必须界面显式传 `background(...)`（state 背景优先于主题背景，主题里的 `toggleButton` 不会被画）。
- **分层未破**：`ModularUIRuntime` 内 `grep -c "brachy\."` = 0；主题类也只在探测通过后被类加载。

## 4b. W15 关键结论（历史，仍可用）

- HUD 三面板独立：`DnHudOverlay`（右上战局信息）、`ExtractHudOverlay`（右侧撤离点纯文字）、`BulletLevelHudOverlay`（左侧子弹等级数字）。
- `M` 只开搜打撤大厅；`key.dn.open_bomb_lobby`（默认未绑定）只开爆破大厅；`MatchLobbyScreen` 无页签。
- 大厅价值区间取战局定义 `access_value`（不再恒为 0）。
- `team_extract_points` 队伍专属撤离点：tick/statesFor/interact/拉杆 4 处统一 `allowedExtractPoints(teamId)`。
- Web 战局/爆破独立页；战利品页条目摘要 + 高级字段收起；`access_value.max` 64 位按十进制字符串读写。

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

## 5. 待办 / 已知限制

- 服务端/客户端 UI 目视手测未做（无头环境）。
- `PuzzleContainerBlockEntity` / `PuzzleContainerMenu` / `client/container/PuzzleContainerScreen` **W19 已整体删除**；`PuzzleSessionService` 只剩绑定容器一条路径（`openForLoot` / `solveForLoot`）。
- C 批（命令树压缩、Web 页合并、移动端布局）未做。
- 游戏内配置页现有两页：`/dn config world`（世界规则 16 开关）、`/dn config loot`（两页签：「表级字段」容器标题 / 搜空冷却 / 全服共享，「掉落条目」整棵条目树增删改 + 整棵写回）。**W19 UI 重做（m03567）后条目编辑已在游戏内可用**，游戏内页仍不能新建表。战局/撤离点/弹甲等仍在 Web 编辑器，后续按 `ModularUIBridge` 分层逐页加。
- 旧界面（仓库/交易行/背包/特勤处等 20+ 个原版 Screen）未迁移到 ModularUI，本轮不做。
- **已重跑（2026-11-05 21:56）**：`python build/w14-smoke/run-smoke.py` → `SMOKE pass=169 fail=0` / `SMOKE RESULT=OK`，W19–W22 改动后的指令树全绿，基线仍 169。
- **待清理**：`msg.dn.config.loot.edit_selected` 已定义未使用（zh/en 各 1 键）；删除需同步 lang 脚本断言。
- **B1 遗留（用户需知道）**：旧 `deltanexus_loot_links.dat` 不再读取，旧存档里已绑定的非容器方块全部失效，需管理员重绑。
- **W19 遗留**：Web 战利品页仍不暴露 `open_mode`（表级三字段已进 Web，`open_mode` 是方块级、归 B6 的 Web 门禁页）；`/dn loot openmode` 与 `/dn loot reset` 已进 help 与 Tab 补全。
- **W20 遗留**：`LootBinding.markGenerated` 仍零调用点（「只生成一次」机制是死代码，`isGenerated` / `clearGenerated` 只被 `/dn loot info` 与 `unbind` 读用）；`LootCommand.java:276` 有一行排版残留（`throws CommandSyntaxException {        ServerPlayer player = ...` 同一行）。
- **W21 遗留**：`LootService.revealForSearch` 与私有的 `settle` / `grantItem` / `giveOrDrop` 仍保留（旧路径兼容 + 单测用，实际已无生产调用点）；`docs/AUDIT-client-ux.md:79` 的 P2-8（`gui.dn.loot.hint`「0.1 秒不叫长按」）已随 W21 文案改写而失效。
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

## 6. 验收结论（W19–W22，2026-11-05）

用户 m00001 要求「先勘察、再验收 W19–W22，然后 commit（不推送）」。Lead 逐项复核后结论如下（**无阻断缺陷**）：

| 批次 | 用户反馈 | 结论 | 证据锚点 |
| --- | --- | --- | --- |
| W19 | Web 重启不自动启动 | ✅ 通过 | `web/WebConfig.java:26-28`（`enabled` 字段已整体删除）、`DeltaNexus.java:287-289`（只打提示不启动） |
| W19 | 六类 W1–W18 遗留彻底删除 | ✅ 通过 | 全项目 `LootTrigger`/`PuzzleContainer*`/`ClientLootSearchState`/`LootLinkData` 零活引用；jar 内无同名 class |
| W19 | 容器标题可配置 | ✅ 通过 | `container/LootContainerMenu.java:167` `titleFor(String)`，三级回落不显裸键 |
| W19 | 搜空冷却 + 表级三字段 | ✅ 通过 | `loot/LootConfig.java:56` `VERSION = 4`、`:360` `updateTableFields`、`:408` `updateTableLootList` |
| W19 | openmode 补全（Tab/help/info） | ✅ 通过 | `server/LootCommand.java:164-189`；烟测 169 全绿 |
| W19 | 游戏内第二配置页 | ✅ 代码可用（目视待人工） | `client/modularui/LootConfigScreen.java` 已进 jar；渲染无自动覆盖 |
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
