# PLAN-W18 — ModularUI 转必需前置 + 勾选框边框事故 + 参考文档库登记 + 0.6.0 清单归档

> 来源：用户 m02470 与 m02607。
>
> 用户说（m02470）：「总体没有问题，把modularui做成必需前置吧，需要注意：勾选框的边框颜色要和勾选颜色不同，不然config world的界面连着一片黄色方块，这点写入工程谨记或事故；同时，我编写了两个文档库：forge："C:\CodeSpace\Java\forgedocs"，modularui："C:\CodeSpace\Java\modularUIdocs"；对于0.6.0更新的大部分版本内容我很不满意，跟我确定一下0.6.0版本都更了什么」
>
> 用户说（m02607）：「注意，0.6.0版本都更了什么的结果需要写入文档」
>
> 版本号保持 `0.6.0Beta`（`gradle.properties:34`，未授权不改）。

## 1. 四项任务与落点

| # | 任务 | 落点 |
| --- | --- | --- |
| 1 | ModularUI 从软依赖改为**必需前置** | `src/main/resources/META-INF/mods.toml`（`mandatory=true` / `[3.3,)` / `AFTER` / `side="CLIENT"`）、`build.gradle` 注释、`gradle.properties` 注释、`ModularUIRuntime` 类 javadoc |
| 2 | 勾选框**边框色必须与填充色不同** | `client/modularui/DnModularTheme`（开态由「整块纯金」改为「暗金底 + 金色 1px 框」）+ `AGENTS.md` §3 硬性约束 + `docs/DECISIONS.md` D-31 |
| 3 | 登记两份外部参考文档库 | `AGENTS.md` §0.5 + `docs/ref-libs/_TEMPLATE.md` 上方说明 |
| 4 | 0.6.0Beta 更新内容归档并交用户确认 | 本文件 + `docs/CHANGELOG-0.6.0.md` |

## 2. 决策

| 编号 | 决策 | 理由 |
| --- | --- | --- |
| D1 | `mandatory=true` + `side="CLIENT"`（**不是** `BOTH`） | 本模组服务端从不加载任何 `brachy.*` 类型（`ModularUIRuntime` 零库引用），专用服务端与 `runGameTestServer` 不需要装库；写 `BOTH` 会让专用服务端也启动失败，把纯客户端 UI 的代价强加给服主 |
| D2 | `versionRange` 从 `[3.0,)` 收紧到 `[3.3,)` | 编译口径是 3.3.1，`DnModularTheme` 用到 `IThemeApi.registerTheme(String, JsonBuilder)`；放宽到 `[3.0,)` 会让装低版本库的玩家在客户端启动期炸在类加载上（缺失方法），而不是拿到一条「版本太低」的清晰提示 |
| D3 | 保留 `ModularUIRuntime` 探测 + `msg.dn.config.modularui_missing` 文案 | mandatory 只在**启动期**兜底；服务端 / GameTestServer / 库被强制跳过的环境里，入口仍须安全空操作而不是崩。分层（Runtime 零 `brachy.*`、Bridge 唯一引用库）继续保留 |
| D4 | 开态改为「暗金底 `0xFF3A2F14` + 金框 `HOVER_BORDER`」 | 旧实现开态 `fill(HOVER_BORDER)` + `frame(HOVER_BORDER)` 整块纯金，12px 方块 16 行开着连成一列 → 视觉上一片黄，数不清几个开。边框与填充必须不同色，既保「金色 = 开」语义又可数 |
| D5 | 悬停态同样保持「填充 ≠ 边框」 | 悬停只把填充提亮一档（`0xFF4E3F1B`），边框保持金色；否则悬停时又退回整块金 |

## 3. 验证

| 检查 | 结果 |
| --- | --- |
| `python build/check-javac.py` | `FILES=430 EXIT=0` |
| `./gradlew runGameTestServer --offline` | 384 全绿（基线未变；W18 未加用例，见 §4） |
| `python build/w13-lang-check.py` | zh = en = 879，键集一致 |
| `./gradlew build --offline` | 成功，`build/libs/deltanexus-0.6.0Beta.jar`，版本号仍 `0.6.0Beta` |
| 分层未破 | `ModularUIRuntime.java` 内 `brachy.` 计数 = 0 |

## 4. 为什么不给勾选框配色加 GameTest

配色是纯客户端渲染（`ThemeManager` + `GuiGraphics`），GameTest 跑在无渲染的 `runGameTestServer` 里，断言不到颜色。可自动化的只有「常量关系」这一层，本文件把它固化成 `DnModularTheme` 里的显式常量 + `AGENTS.md` §3 硬性约束（改色时必须同时检查 `TOGGLE_ON_BG` 与 `TOGGLE_ON_EDGE` 不相等）。

## 5. 未做

- 游戏内配置页目视手测（无头环境）。
- 其它配置页（战局 / 撤离点 / 战利品 / 弹甲）仍只在 Web 编辑器。
- 旧界面（仓库 / 交易行 / 背包等 20+ 个原版 `Screen`）未迁移到 ModularUI。
- 0.6.0Beta 清单中用户不满意的具体条目**待用户逐项指认**（本文件只负责把「改了什么」摆清楚）。
