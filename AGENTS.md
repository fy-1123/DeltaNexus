# AGENTS.md — DeltaNexus 开发辅助文档

> 核心原则：**少猜多问**；先勘察、再小步验证；每轮只做必要的最小改动并验证。
>
> **2026-12-12（用户 m23206）起不再维护工作区文档台账**：原来那套「每批同步 STATUS / DECISIONS /
> CHANGELOG / PLAN / HANDOVER / V0.6-FULL-CHANGES / CONFIG-TOOLS-INVENTORY / AGENTS 九份」的闭环已取消，
> 对应文件全部删除。本文件是唯一剩下的开发规范，**只写还活着、会被反复用到的规矩**。
> 项目状态看代码与 `git log`；用户可见说明看 `README.md`。

## 1. 项目概况

- Minecraft **Forge 1.20.1**（47.x）模组，Java 17，Gradle 构建；版本号在 `gradle.properties` 的 `mod_version`（现 `0.6.3`）。
- **版本号规则**：每次改动 `src/main/java` 或 `src/main/resources` 下会被打进 jar 的东西，`mod_version` **末位 +1**（`0.6.3` → `0.6.4` → …），不再逐次征求授权；只改注释 / 脚本 / 提交信息的轮次**不加**。升完同步 `README.md` 版本历史。
- **不写 `Beta` 后缀**（用户 m18615「从这个版本起，模组不再使用 beta 状态，成为正式版」）；**去后缀不等于升主次版本**——`0.6.x` 不是 `1.0.0`，玩法还在重建中。
- 主要包：`src/main/java/com/deltanexus/system/`（功能模块）、`.../client/`（客户端 UI/HUD/键位）、`.../network/packet/`（C2S/S2C 包）、`.../test/`（GameTest）、`src/main/resources/assets/deltanexus/web/index.html`（Web 编辑器单页）。
- 模块划分：match（战局：raid / core / world / worldrule / bot 人机填充）、extract（撤离点）、loot（战利品，只服务绑定容器）、container（解谜容器）、grid（网格背包）、warehouse / gear / trade / workbench / recipe / tree / class（仓储 / 装备 / 交易 / 工作台 / 配方 / 升级树 / 物品分类）、spawner（刷兵数据层，由 raid 的 `RaidSpawnerDriver` 调度）、compat（只剩 DFS 软依赖）、hud、web、tool（7 种配置标记棒）。
- **入口划分**：玩家/管理指令直接挂 `/dn` 根：`/dn raid ...`（搜打撤，含 `/dn raid world` / `/dn raid extract` / `/dn raid bounds`）、`/dn botpreset ...`（人机预设）、`/dn world`、`/dn config ...`、`/dn admin ...`、`/dn spawner ...`（运行入口 list/info/run/dry-run/log，配置编辑走 Web + 标记棒）。
- 协议号 `PROTOCOL` 保持 `dn6`（用户 m00441「当前版本没公开，不用升级协议版本」）——**删包与加开关都不改协议号**。

## 2. 构建 / 测试

★ **2026-12-12 提速改动**（用户 m23206「打包测试阶段有点慢」）：`gradle.properties` 里
`org.gradle.daemon=false` → `true`、加 `org.gradle.caching=true` + `org.gradle.parallel=true`、
jvmargs 加 `-XX:+UseParallelGC`。实测热 daemon 连续构建 **26s → 7s**。
要清 daemon 用 `./gradlew --stop`。**不要**把 `org.gradle.daemon` 改回 `false`——本项目
ForgeGradle 配置阶段很重，冷启一次空转就要 20 多秒。

迭代期类型检查（增量，十几秒）：
    ./gradlew compileJava --offline --console=plain

交付前完整打包：
    ./gradlew build --offline --console=plain > build/xx-build.log 2>&1

★ **判断打包成功看 `build/libs/*.jar` 的 mtime 与大小，不要看命令退出码**——`mc_gradle`
有 600s 超时，超时被 kill 时 exit code 是 1 但产物可能已经写完；反过来 exit 0 也不代表
jar 是新的。跑完 `ls -la build/libs/` 确认。

全量 GameTest：每轮最多 1 次，1–2 分钟。建议先跑目标测试类，绿了再跑全量。
成功标志 `All N required tests passed :)`；**当前基线 468 用例**（2026-12-12，`BotPresetTests` 13 例加进去之后）。

    ./gradlew runGameTestServer --offline --console=plain

- `runServer` 与 `runGameTestServer` **不能同时跑**：`run/` 世界目录有 DirectoryLock，前者不退出后者会报 IOException。验证完立刻 kill 后台 job。
- 读 GameTest 失败原因必须用 `python build/gt-grep.py <关键字>`——`run/logs/latest.log` 是 GBK，grep 直接跑中文会假阴性；失败名单在被截断的中间段（`required tests failed` 之后逐条列），exit value 2/3 常常只是「用例红了」而不是「启动崩了」。
- **新增测试类必须两件事都做**，否则静默不跑或启动即崩：
  ① 在 `DeltaNexus` 构造器测试注册块显式 `XxxTests.register()`；
  ② 在 `src/main/resources/data/deltanexus/structures/<类名小写>.empty.snbt` 与 `run/gameteststructures/<类名小写>.empty.snbt` 各放一份结构模板。
- Windows 下 pwsh 的 `>` 重定向会写成 UTF-16：用 `2>&1 | Out-File -Encoding utf8`，或让 Python 依次尝试 utf-8-sig / utf-8 / utf-16 / gbk 解码。
- `runGameTestServer` 不能只靠 `--offline`（缺 `net.minecraftforge:srgutils:0.4.11`）。

**辅助脚本**（`build/` 下，`.gitignore` 已忽略，只留这几个真在用的）：
`check-javac.py`（gradle 不可用时的兜底类型检查，硬编码两个 jar 的 classpath，增删第三方编译期 jar 必须同步；**必须看 EXIT 而非 ERRORS**）/ `lang-check.py`（zh/en 键集一致性）/ `check-ui-tokens.py`（界面零颜色字面量）/ `gt-grep.py`（GBK 日志搜失败原因）/ `doc-lint.py`（表格行完整性）/ `paren.py`（嵌套括号配平）/ `patch_src.py`（按文件累积的源码 patch）。

## 3. 硬性技术约束（踩过的坑）

1. **运行期禁止 `new Item(...)` / `new Block(...)` / 任何 `BuiltInRegistries` 写入**：Forge 1.20.1 的 `Item` 构造器会调 `BuiltInRegistries.ITEM.createIntrusiveHolder(this)`，GameTest 期注册表已冻结 → `Registry is already frozen`。测试里要用物品，取 `DeferredRegister` 的 `RegistryObject.get()`。
2. 服务端逻辑一律判 `level.isClientSide`；网络包服务端处理用 `DnPacket.runOnServer(player, msg)` 包一层（自带主线程调度）。
3. 配置写盘统一走 `com.deltanexus.system.config.JsonConfigWriter`（pretty-print，**吞 IOException**）→ 写完必须**回读校验**（文件存在 + 能解析 + 关键字段在）。
4. 权限：管理指令 `requires(s -> s.hasPermission(2/4))`；玩家功能开关先看 `WorldRuleService.enabled(level, WorldFeature.XXX)`。
5. 语言文件 `zh_cn.json` / `en_us.json` **键集必须一致**（`build/lang-check.py` 断言）；改 lang 用 Python 读写（`ensure_ascii=False, indent=2`，末尾换行），不要手改大文件。
6. 事件订阅：Forge 总线用 `@Mod.EventBusSubscriber(modid = DeltaNexus.MODID)`；mod 总线注册集中在 `DeltaNexus` 构造器。
7. **战局/撤离点等动态名称（`display_name`）直接写用户可读字面量**（如 `示例战局`），不写翻译键；语言键只用于物品名、界面固定文本等静态内容。
8. 新增/修改配置字段要同步：解析（默认值兜底）、默认 JSON 写出、Web 表单、`README.md` 配置目录、`CfgSchemas` 对应页。
   ★ **`CfgSchemaDiff` 逐路径比对，嵌套对象会让整批保存被拒**——战局级的新开关一律用**扁平键**（`bot_fill_enabled` / `bot_pool` 就是这么加的）。
9. **tooltip 统一**：物品栏/箱子/JEI/其它 mod 界面的附加信息统一由客户端 `ItemTooltipEvent` handler 渲染，**不写物品 NBT**。
11. **子弹相关的东西本模组一概不管**（B12-A 删 `bullet/` + `ballistic/` + `compat/tacz/`，伤害交回 TACZ）：不要再读也不要再写 `dn.BulletTier` / `dn.BulletAmmo` / `dn.MagLevels` / `dn.MagAmmo`。
12. **新测试类默认不会被执行**：忘记注册或缺少结构模板都静默不跑 / 直接崩，见 §2。
13. GameTest 假玩家没有连接对象：改坐标用 `player.setPos(...)`，**不要用 `moveTo`**（会走 `resetPosition` → NPE）。
14. **刷兵数据层不能删**：`SpawnerWorldStore` 的 points/groups 仍被 `RaidSpawnerDriver` 与标记棒使用；删掉的只是 `/dn spawner` 的**配置编辑**入口。
15. **开关（`ToggleButton`）的边框色必须与填充色不同**——填充 = 边框时多开几个开关就连成一片纯色（用户 m02470 原话「勾选框的边框颜色要和勾选颜色不同，不然 config world 的界面连着一片黄色方块」）。现开态 = 暗金底 `DnTokens.TOGGLE_ON_BG` + 金框 `TOGGLE_ON_EDGE`，悬停提亮到 `TOGGLE_ON_HOVER_BG`；**改色时必须断言 `TOGGLE_ON_BG != TOGGLE_ON_EDGE`**。双重守卫：`DnTokenTests.toggleFillDiffersFromEdge` + `build/check-ui-tokens.py`。
16. **本模组零界面前置库**（ModularUI 已整块移除）。**判据**：`grep -rn "client.modularui\|brachy\." --include=*.java src/main/java/` 必须零命中。★ **GameTest 里不能调用任何客户端类的方法**（`RuntimeDistCleaner` 会在专用服务端拦下），只能引用它的 `static final` 编译期常量——`DnTokenTests` 首跑就是这么红的。
17. **API / 引擎行为一律不许凭记忆判断，必须取证**（用户要求，m01517）：
    - ① **反编译字节码**（原版/Forge 交互顺序、方法调用先后、返回值语义）：`build/fg_cache/net/minecraftforge/forge/1.20.1-47.4.10_mapped_official_1.20.1/forge-1.20.1-47.4.10_mapped_official_1.20.1.jar` 单解目标 class 到 `build/javap/`，跑 `javap -p -c` 读 offset 顺序。**原版交互顺序只能这样读**。第三方 mod 的 jar 同样处理（解到 `build/javap-<modid>/`）。
    - ② **本地参考文档库**：Forge 官方文档 `C:\CodeSpace\Java\forgedocs`（入口 `knowledge/forge-1.20.1/_INDEX.md`）；第三方库分析在 `docs/ref-libs/`（战利品 / 搜打撤 / 撤离 / 拆弹 / 门禁 / 撤离点 HUD）。
    - ③ **联网查**：Forge/NeoForge 官方文档、GitHub 源码、Modrinth/CurseForge 页面。
    - **禁止的做法**：凭印象说「原版会先 X 再 Y」；更禁止**第一次结论被自己怀疑后，用另一个推理去修补**而不是去验证（W19 事故：根因连错两次各浪费半小时，第三次 `javap` 两分钟定案）。一旦发现自己没有证据，**立刻停下来取证**。
18. **软依赖 Mixin 的写法纪律**（DFS 这类不一定装的模组）：`@Pseudo` + `@Mixin(targets = "字符串全限定名", remap = false)` + `require = 0` + 方法体整段 `try { ... } catch (Throwable ignored) {}`。★ 字符串 `targets` 下**无法 `@Shadow` 字段**，一律反射（`Field` 缓存 + `RESOLVED`/`FAILED` 双标志）。★ **不要在 `INVOKE ... shift = AFTER` 处读 `cir.getReturnValue()` 判命中**——那只表示目标调用执行完，外层还没返回（用户 m12193 的真根因）。服务端也要看到覆盖的注入点放 `"mixins"` 数组，纯客户端界面放 `"client"`。

## 4. 配置文件位置（运行时 `run/config/deltanexus/`）

| 文件 | 读取类 |
| --- | --- |
| `permissions.json` / `global.json`（刷兵保护）/ `logging.json` / `trade.json` / `trade-stock.json` | `server/PermissionManager`、`spawner/GlobalConfig`、`spawner/LogConfig`、`trade/TradeConfig` |
| `world_rules.json` / `match/raids/*.json` / `match/global.json` / `extract/points.json` / `loot/tables.json` / `core/hud.json` / `web-editor.yml` | 各模块 `*Config`（`web-editor.yml` 默认 `enabled:false` + `127.0.0.1`） |
| `world_rules.json`（**14** 个功能开关，分「通用 / 搜打撤」两组；`manufacture` 是最后一位） | `match/worldrule/WorldRuleConfig` |
| `loot/tables.json`（**v4**，PhatLoots 语义；只有绑定容器用） | `loot/LootConfig` |
| `extract/points.json` | `extract/ExtractConfig` |
| `match/raids/*.json`（含 `spawner_*` 六键、`bounds` 对角坐标、**`bot_fill_enabled` / `bot_pool`** 两个扁平键） | `match/core/MatchRegistry` |
| `match/bot_presets.json`（`version` + `presets` 表，上限 128；每项 `display_name` / `character` / `count` 1–64 / `weight` 1–1000 / `difficulty_scale` 0.05–5.0 / `attributes`；**改完下一局生效**） | `match/bot/BotPresetConfig` |
| `match/global.json`（`world.multi_instance` / `void_dimension` / `min_spacing` / `blocks_per_tick` / `clear_on_release`） | `match/core/MatchGlobalConfig` |
| `dfs/dfs_link.json`（`raid_enabled` / `home_takeover` / `special_ops_disabled` / `unlimited_reselect`） | `compat/dfs/DfsLinkConfig` |
| `dfs/dfs_workbench.json` | `compat/dfs/DfsWorkbenchConfig` |
| `saves/<world>/deltanexus/spawners.json` + `pointgroups.json`（刷兵数据层） | `spawner/SpawnerWorldStore` |
| 战利品方块绑定 | **方块实体 capability** `deltanexus:loot_binding`（随方块 NBT 存盘，不写 config） |

**旧文件不清理**：历史配置按「大胆切割」原则**不删除也不读取**；例外是 `container/puzzle_containers.json` 里 `deltanexus:computer|safe` 旧条目在加载时过滤。

## 5. 工作方式

- **少猜多问**：需求有歧义先问（`ask_user_question` 给选项，推荐项放第一），不要猜着做一大轮。★ **同一个问题绝不问第二次**（用户 m21386 明确反感：「你有病吗？这个问题你已经问过3次了」）；勘察发现冲突时要么用最保守的默认方案直接开工并在回复里说明，要么**一次问完所有相关项**，不要把子决策拆成多轮。
- 增量编译可随改随跑；全量 GameTest 每轮最多 1 次，先跑目标测试类再跑全量。
- 起服务端验证 UI 后立刻 kill；能静态验证的先静态验证（Web 内联脚本 extract 后 `node --check`、grep 断言）。`node` 不在 bash PATH（用 `/c/Program Files/nodejs/node.exe`）。
- 大文件按行范围读（`README.md` ~630 行、`index.html` 6000+ 行），不要整读。
- 改代码用「断言式 patch 脚本」（每条替换断言恰好命中 1 次，失败不写盘），避免手滑；一次性脚本放 `build/`（已被 `.gitignore` 忽略），用完即弃。
- 改完功能同步 `README.md`（功能 / 指令 / 配置目录 / 版本历史）——**这是唯一还需要维护的文档**。

## 6. 交付前自检清单

- [ ] `./gradlew compileJava --offline` 或 `build` 通过。
- [ ] 全量 GameTest `All N required tests passed`（当前基线 468）。
- [ ] `build/libs/deltanexus-<版本>.jar` 重新产出（看 mtime + 大小），`jar tf` 抽查新资源（模型 / lang / Web 页），版本号与 `mod_version` 一致。
- [ ] `python build/check-ui-tokens.py` → `UI TOKEN CHECK: PASS`（`client/gui/` 下零颜色字面量，只豁免 `DnTokens.java`；8 位 ARGB / 6 位 RGB / 大负数色值三条都拦）。
- [ ] `python build/lang-check.py` → 键集一致，无界面裸键。
- [ ] 没有残留字样、没有残留已删除功能的指令/按键说明（历史行除外）。
- [ ] Web 页面：无「配置文件/（未加载）」RAW 编辑、布局无溢出（≥1024 宽）、对比度达 WCAG AA；`node --check` 通过。
- [ ] 未提交 / 未授权的大范围重构不做；向用户汇报时逐条对应其反馈。

## 7. 跨批踩坑总表（反复踩到，不属于上面任何一节）

- `RaidDefinition` 在 `com.deltanexus.system.match.raid`，**不在** `match.core`。
- `WorldRuleService.enabled(String, WorldFeature)` **不存在**——按维度 id 查要用 `enabledByDimension(String, WorldFeature)`。
- Minecraft 自带 gson 里 `JsonObject` / `JsonArray` **没有 `isEmpty()`**（`check-javac.py` 的独立 gson 有，gradle 真跑报「找不到符号」）→ 一律 `size() == 0`。
- `CfgField.integer(...)` 的范围参数是 `Integer`，`decimal(...)` 才是 `Double`。
- `build/classes/java/main` 会落后于源码——读 class 的脚本跑前必须先 `compileJava`。
- 深层嵌套 `List.of(...)` 手数括号必错 → 拆成私有方法，改完先跑 `python build/paren.py '<起始行片段>'`。
- **接线不能只看「有没有加判定」，要 grep 那个方法在不在调用链上——零调用 = 死代码。**
- **测试红了先问「代码错还是断言错」**：有时断言在测本该允许的行为，有时测试抓出了真 bug，两种情况修法完全相反。
- 写「配置教程」这类文档必须先跑一遍真实配置再动笔（凭字段名列表推出的说法经常是错的）。
- 切 Java 方法体用**花括号深度**，别用正则匹配缩进闭合括号。
- 复现 bug 用**只读探针**（`build/Probe*.java`）比改代码试错快得多，且能留下证据。
- `build/patch_src.py` 的 `patch_many` 必须**按文件累积应用**（第一版每条各读一次原文件，后一条覆盖前一条）。
- **改 record 参数个数后必须 grep `new Xxx.Record(` 全仓**（B14-A 只在主代码改 `Rules` 的参数量，测试里四处两参构造直接编译失败）。
