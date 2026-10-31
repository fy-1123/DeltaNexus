# W15 计划（用户 m02081）：HUD 重做、战局/爆破彻底拆分、撤离点队伍规则、Web 拆分与引导

> 状态：**已完成**（2026-10-22 收尾；验证证据见 §6）。版本号保持 `0.6.0Beta`，不升版（`gradle.properties:34`）。
> 用户需求原文要点见下文，决策以本文件为准；实现完成后在 `docs/STATUS.md` 登记验证结果。

## 1. 用户需求（m02081，按主题归并）

- **HUD**：移除右上角天气、子弹 HUD；子弹信息改为屏幕左侧小方框、只展示等级数字、持枪时才显示；整个 HUD 区域除文字外不渲染图标；接入 `.lib` 下 `mtkv_evachud` 的撤离点 HUD 样式并适配现有撤离点系统。
- **撤离点规则**：占据者目前无法为不同队伍设置独立撤离点；改为「队伍可配适用撤离点，全局撤离点对所有队伍开放」。
- **价值区间 bug**：大厅/界面里的价值区间一直显示 0；网页端把价值上限填成 0～正无穷时保存失败。
- **战局/爆破**：现在只靠大厅页签分开；要入口彻底分开（大厅、按键、指令）。
- **Web**：战局与爆破在 Web 里也只靠页内下拉/分页区分，要拆成独立页面；战利品表编辑不够简洁（方便、实用为主，重大更新可加少量游戏内 UI）；补使用引导。
- **新 UI**：以后新增 UI 注意文字/贴图不要错位（现有 UI 无此问题）。

## 2. 决策（已与用户确认）

| # | 决策 |
| --- | --- |
| D1 | 撤离点 HUD：照 `mtkv_evachud` 的**文字布局/配色**做，右侧独立面板，标题「撤离点」，每行=点名/状态/倒计时，**无图标、无天气**；战局/阶段/剩余/队伍仍在右上统一面板。资源不直接拷贝（原 mod 无源码、授权未确认），用 `DnUiTheme` 现有色板与字体复刻观感。 |
| D2 | 子弹等级：屏幕左侧中部独立小框，只显示等级数字（如 `3`），持 TACZ 枪械时显示；不再出现在统一 HUD 面板里。 |
| D3 | 世界状态（天气/昼夜/维度）整体移除：`HudElement.WORLD_STATUS` 删除，相关 lang 键删除。 |
| D4 | 撤离点队伍规则：`match/raids/*.json` 新增 `team_extract_points`（对象：`team-1`→撤离点 id 数组）。玩家可见/可用集合 = 全局 `extract_points` ∪ 其队伍配置；未配置的队伍只用全局；HUD 与结算都按此过滤。 |
| D5 | 入口拆分：`M` 只开搜打撤大厅；新增「爆破大厅」键位（默认未绑定）+ 客户端指令可直接打开爆破大厅；大厅内去掉 `搜打撤/爆破` 页签。 |
| D6 | Web：战局配置拆成 **搜打撤配置** 与 **爆破配置** 两个导航页（各自文件列表，不再页内下拉切换）。 |
| D7 | Web 引导：每个页面顶部一行使用提示 + 右上角「使用帮助」抽屉（按页面给出要点）。 |
| D8 | 战利品表编辑：本轮先精简网页编辑页（常用字段前置、高级项折叠/收纳、保留复制/删除等快捷操作）；游戏内编辑器列入后续，不在本轮承诺。 |
| D9 | 价值区间：大厅条目在战局未创建时用定义里的 `min/max` 显示（不再恒 0）；Web `access_value.max` 支持 long（`0`～`9223372036854775807`），修复浮点精度导致的保存失败。 |
| D10 | 新 UI 一律用 `DnUiTheme` 面板/按钮/截断工具，位置做 clamp，中英文分别检查不溢出、贴图不错位。 |

## 3. 分工与写作用域（互不重叠）

| 角色 | 写作用域 | 内容 |
| --- | --- | --- |
| hud-dev | `src/main/java/com/deltanexus/system/client/**`、`src/main/resources/assets/deltanexus/lang/{zh_cn,en_us}.json` | D1/D2/D3/D5 + 大厅页签移除、按键、lang；不改服务端/Web |
| extract-dev | `src/main/java/com/deltanexus/system/match/raid/RaidDefinition.java`、`src/main/java/com/deltanexus/system/extract/**`、`src/main/java/com/deltanexus/system/test/` 中**已注册**的既有测试类 | D4 的 Java 侧：字段/解析/默认/写盘、`allowedExtractPoints(teamId)`、ExtractService 过滤、既有测试类补用例 |
| web-dev | `src/main/resources/assets/deltanexus/web/index.html`、`build/w15-web-*.py` | D6/D7/D8 + Web 侧 D9 的 long 输入；D4 的 `team_extract_points` 表单 |
| Lead | `docs/**`、`HANDOVER.md`、`README.md`、`AGENTS.md`、`src/main/java/com/deltanexus/system/match/core/MatchLobbyService.java` | D9 服务端大厅区间显示、集成、文档、最终 1 次 gradle 验证与打包 |

约束：迭代期只用 `python build/check-javac.py`；**禁止**跑 gradle（`run/` 锁）；不改版本号；不新增 GameTest 测试类（避免结构模板/注册双改），只在既有已注册类里加用例；lang 改动必须脚本化并断言 zh/en 键数一致。

## 4. 验收

1. `python build/check-javac.py` → `EXIT=0`。
2. lang：zh=en 键数一致、无新增裸键；`build/w13-lang-check.py` 通过。
3. Web：内联脚本 `node --check` 通过、`build/w13-web-verify.py`、`build/w15-web-verify.py` 全通过。
4. GameTest：全量 1 次全绿（基线 378，若既有类新增用例数字会变大）。
5. `./gradlew build` 重新产出 `build/libs/deltanexus-0.6.0Beta.jar`，版本字段仍 `0.6.0Beta`。
6. 文档：`docs/STATUS.md`、`HANDOVER.md`、`README.md`、`AGENTS.md` 同步；`docs/PLAN-W15.md` 标完成。

## 6. 验证结果（2026-10-22 收尾）

| 检查 | 结果 |
| --- | --- |
| 离线类型检查 | `python build/check-javac.py` → `FILES=424 EXIT=0` |
| 语言键 | `python build/w13-lang-check.py` → zh 872 = en 872，键集一致；`build/w15-keycheck.py` 无裸键 |
| 全量 GameTest | `build/w15-gametest2.log` → `381 GAME TESTS COMPLETE` / `All 381 required tests passed` |
| 打包 | `build/w15-build.log` → `build/libs/deltanexus-0.6.0Beta.jar`（3,624,668 B），版本号仍 0.6.0Beta |
| Web 静态 | 内联脚本 `node --check` 通过；页面结构 15+2 页（战局/爆破拆分） |
| 新增用例 | `RaidMatchTests.raid_definition_team_extract_points`、`ExtractServiceTests.extract_team_allowed_points`、`MatchRegistryTests.w15LobbyValueRangeFromDefinition` |
| 未做 | 服务端/客户端 UI 目视手测（无头环境），建议装新 jar 自测一次 |
