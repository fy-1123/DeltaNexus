# AGENTS.md — DeltaNexus 开发规范

> **本文档只是索引，代码才是事实源。** 涉及「某类 / 某方法 / 某配置 / 某数字」先 grep 或 ls 核验，验完发现文档错了顺手改掉。
> 负向事实（已删清单）优先信本文；正向事实优先信代码。不确定就说「查不到」，不要用「大概 / 通常 Forge 会」补洞。
> 用户可见说明在 [README.md](README.md)，旧版本历史在 [docs/HISTORY.md](docs/HISTORY.md)。

## 1. 项目

- Minecraft **Forge 1.20.1**（47.4.10）、Java 17、Gradle；模组 ID `deltanexus`，指令前缀 `/dn`，网络协议 `dn6`（`network/PacketHandler.java` 的 `PROTOCOL`）。
- 版本号在 `gradle.properties` 的 `mod_version`（当前 **0.6.38**，以文件为准）。
- 包结构（`src/main/java/com/deltanexus/system/`）：`match`（core / raid / world / worldrule / bot）、`extract`、`loot`、`container`、`door`、`grid`、`menu`、`server`、`trade`、`spawner`、`compat`（DFS 软依赖）、`config`（含 `schema/`）、`client`（UI / 键位 / 地图 / 场景）、`network`（`packet/`、`registration/` 按域注册、`ClientPacketRegistry` / `ServerPacketRegistry`）、`server/handler/`（C2S 业务处理）、`tool`（标记棒）、`value`、`api`、`capability`、`common`、`init`、`mixin`、`test`。
- 入口：服务端 `/dn` 根在 `server/CommandDN.java`；客户端同名根在 `client/DnClientCommands.java`（合并 `raid` / `hud` / `config` 子命令）。

## 2. 构建 / 测试

```bash
./gradlew compileJava --offline --console=plain                       # 迭代期增量（十几秒）
./gradlew build --offline --console=plain > build/xx-build.log 2>&1   # 完整打包
./gradlew runGameTestServer --offline --console=plain                 # 全量 GameTest，每轮最多 1 次
```

- **看产物不看退出码**：`ls -la build/libs/` 的 mtime / 大小 / 版本号对得上才算成功。
- GameTest 成功标志：日志里 `All N required tests passed :)`（N 以日志为准，不写死）。失败用 `python build/gt-grep.py <关键字>` 查（`run/logs/latest.log` 是 GBK）。先跑目标测试类，绿了再跑全量。
- `runServer` 与 `runGameTestServer` 不能同时跑（`run/` 有 DirectoryLock）。验证完立刻 kill 后台 job。
- 保持 `org.gradle.daemon=true`（已开 caching / parallel），不要改回 false；daemon 挂起时用 `./gradlew --stop` 或换后台任务重试。
- **新测试类必须两件事都做**：① `DeltaNexus` 构造器测试注册块里调用 `XxxTests.register()`；② `src/main/resources/data/deltanexus/structures/<小写类名>.empty.snbt` 与 `run/gameteststructures/<小写类名>.empty.snbt` 各放一份。
- Windows：`>` 重定向是 UTF-16，脚本读取按 `utf-8-sig / utf-8 / utf-16 / gbk` 依次尝试；`node` 不在 bash PATH，用 `/c/Program Files/nodejs/node.exe`。
- `build/` 下一次性脚本（patch、探针、扫描）用完即弃，已被 `.gitignore` 忽略；常驻检查脚本：`build/check-ui-tokens.py`、`build/lang-check.py`、`build/gt-grep.py`、`build/paren.py`。

## 3. 硬性约束

1. **运行期禁止 `new Item(...)` / `new Block(...)` / 任何 `BuiltInRegistries` 写入**（注册表冻结）；测试里要用物品取 `DeferredRegister` 的 `RegistryObject.get()`。
2. 服务端逻辑判 `level.isClientSide`；网络包用 `DnPacket.runOnServer(ctx, player -> ...)`；配置写盘走 `config/JsonConfigWriter`（吞 IOException）→ 写完必须回读校验。
3. 权限：管理指令 `requires(s -> s.hasPermission(2/4))`；玩家功能先看 `WorldRuleService.enabled(level, WorldFeature.XXX)`（按维度用 `enabledByDimension(String, WorldFeature)`）。
4. 语言文件 `zh_cn.json` / `en_us.json` **键集必须一致**（`build/lang-check.py`），改 lang 用 Python 读写；动态名称（`display_name`）直接写中文字面量，语言键只给静态文本。
5. 新增 / 修改配置字段要同步：解析兜底、默认 JSON、`config/schema/CfgSchemas`、[README.md](README.md) 配置目录，并把文件名登记进 `ConfigPaths.KNOWN_FILES`。`CfgSchemaDiff` 逐路径比对——战局级新开关用**扁平键**。
6. **GUI 零颜色字面量**（`build/check-ui-tokens.py`，只豁免 `DnTokens.java`）；本模组零界面前置库（ModularUI 已删）。GameTest 里不能调客户端类方法，只能引用 `static final` 编译期常量。
7. `ToggleButton` 边框色必须与填充色不同（`TOGGLE_ON_BG != TOGGLE_ON_EDGE`）；守卫：`DnTokenTests` + `check-ui-tokens.py`。
8. GameTest 假玩家没有连接对象：改坐标用 `player.setPos(...)`，**不要 `moveTo`**（`resetPosition` → NPE）。
9. 软依赖 Mixin（DFS / Xaero 等）：`@Pseudo` + `@Mixin(targets = "全限定名", remap = false)` + `require = 0` + 方法体 `try { ... } catch (Throwable ignored) {}`。字符串 `targets` 下不能 `@Shadow` 字段，一律反射（`Field` 缓存 + `RESOLVED`/`FAILED` 双标志）。不要在 `INVOKE ... shift = AFTER` 处用 `cir.getReturnValue()` 判命中。服务端也要看到的注入放 `mixins` 数组，纯客户端界面放 `client`。
10. **API / 引擎行为不许凭记忆判断，必须取证**：① 反编译字节码（Forge jar 在 `build/fg_cache/...`，单解 class 到 `build/javap/` 跑 `javap -p -c`；第三方 mod 解到 `build/javap-<modid>/`）；② 本地文档 `C:\CodeSpace\Java\forgedocs`（入口 `knowledge/forge-1.20.1/_INDEX.md`）与 `docs/ref-libs/`；③ 联网查官方文档 / GitHub。没有证据就立刻停下来取证。
11. 配置目录：`run/config/deltanexus/`，清单见 [README.md](README.md)「配置目录」；刷兵数据在 `saves/<世界>/deltanexus/spawners.json` + `pointgroups.json`；战利品绑定是方块实体 capability `deltanexus:loot_binding`。
12. 已删除 / 不存在（防复活）：Web 编辑器（`web/` 空目录、`assets/deltanexus/web/index.html` 已删）、P 键终端 / Terminal 子系统、ModularUI、队伍专属撤离点 `team_extract_points`（35 期已删，改用出生点白名单 `spawns[*].extract_points`）、子弹分级与弹甲（`bullet/` / `ballistic/` / `compat/tacz/` 已删，不要再写 `dn.BulletTier` 等）、`warehouse/` `gear/` `workbench/` `recipe/` `tree/` `class/` `hud/` 这些包（已并入 `menu/server/grid/config/common`，`client/hud/` 在外）。核验：`ls src/main/java/com/deltanexus/system/<包>`、`grep -rn "<类名>" src/main/java`。

## 4. 工作方式

- **少猜多问**：需求有歧义先问（`ask_user_question`，推荐项放第一），一次问完所有相关项，**同一个问题绝不问第二次**。冲突时用最保守方案直接开工并在回复里说明。
- **改代码前先出「修改文档」**（面向用户的需求说明，不是技术文档），确认后再动代码。
- 大文件按行范围读（`README.md` 约 220 行，也会变）；改代码用「断言式 patch 脚本」（每条替换恰好命中 1 次，失败不写盘），放 `build/` 用完即弃。
- 改完功能同步 [README.md](README.md)（功能 / 按键 / 指令 / 配置目录 / 近期版本历史）；新版本历史条目只写近期几条，旧条目归档 [docs/HISTORY.md](docs/HISTORY.md)。
- **版本号**：改动会被打进 jar 的 `src/main/java` 或 `src/main/resources` → `mod_version` 末位 +1（并同步 README）；只改文档 / 注释 / 脚本的轮次不加。不写 `Beta` 后缀，去后缀 ≠ 升主次版本。
- 未授权的大范围重构不做；汇报时逐条对应反馈。

## 5. 交付前自检

- [ ] `compileJava` 或 `build` 通过；`ls -la build/libs/` 产物新且版本号与 `mod_version` 一致，`jar tf` 抽查新资源。
- [ ] 全量 GameTest `All N required tests passed`。
- [ ] `python build/check-ui-tokens.py` → PASS；`python build/lang-check.py` → 键集一致。
- [ ] `README.md` 已同步；无残留已删功能的指令 / 按键说明。
- [ ] 未提交 / 未授权的大范围重构不做。

## 6. 跨批踩坑

- `RaidDefinition` 在 `match.raid`，不在 `match.core`；`CfgField` 在 `config/schema/`，`integer(...)` 范围参数是 `Integer`，`decimal(...)` 才是 `Double`。
- Minecraft 自带 gson 的 `JsonObject` / `JsonArray` **没有 `isEmpty()`** → 用 `size() == 0`。
- `build/classes/java/main` 会落后源码；读 class 前先 `compileJava`。
- 深层嵌套 `List.of(...)` 拆成私有方法，改完跑 `python build/paren.py '<起始行片段>'`。
- **接线要 grep 调用链**（零调用 = 死代码）；测试红了先判断「代码错还是断言错」；改 record 参数个数后 grep 全仓 `new Xxx.Record(`。
- `WorldRuleService.enabled(String, WorldFeature)` 不存在；`build/patch_src.py` 的 `patch_many` 必须按文件累积应用；判断打包成功看 `build/libs/` mtime。
