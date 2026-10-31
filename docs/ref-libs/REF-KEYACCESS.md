# WarZKeyAccess 分析（参考库）

> 一句话定位：Bukkit 插件，把「原版木门/铁门」变成需要**房卡（key）**才能打开的据点门禁——钥匙绑定门坐标、开门后计时/等世界无人自动重锁、支持耐久卡与一次性卡、支持实体钥匙包与 MySQL 云端虚拟钥匙包。

## 0. 事实卡

| 项 | 值 |
| --- | --- |
| 原始 jar | `.lib/WarZKeyAccess-1.1.4.jar`（约 7 MB，guava 21.0 / mysql-connector-j 8.0.33 / XSeries 9.7.0 / item-nbt-api 2.15.7 全部 shaded 进 jar） |
| 解包配置 | `.lib/_extract/WarZKeyAccess-1.1.4/`（`config.yml` 229 行、`lang.yml` 80 行、`plugin.yml` 16 行） |
| 反编译源码 | `.lib/_extract/_src/keyaccess/online/warz/warzkeyaccess/`（CFR 0.152） |
| 平台 / 版本 | Spigot/Paper 1.20.1 API + Folia API（provided）；`maven.compiler` 1.8；作者 `Crazy_Jky` |
| 自研类数 / 总行数 | 22 个 `.java` / 约 3534 行（另有 6 个 `utils/` 未反编译） |
| 依赖方式 | 硬依赖：spigot-api、XSeries、item-nbt-api、HikariCP、mysql-connector-j；软依赖：PlaceholderAPI（provided，源码内无引用） |
| 许可 | jar 内无 LICENSE 文件，`pom.xml` 无 `<licenses>` 段（未声明，商用前需向作者确认） |
| 入口 | `plugin.yml` 只注册 1 条命令 `key`；权限 `warz.key.admin`（default: op）、`warz.key.use`（default: true） |

## 1. 它解决什么问题（设计意图）

WarZ 服的玩法是「搜打撤 + 据点争夺」。据点里的仓库门、实验室门必须是**只有拿到房卡的人能进**的，而 Bukkit 原版没有任何「门锁」概念——`org.bukkit.block.Block` 的 `Door` 只有 `isOpen()`，没有 owner/lock 字段。作者因此选了最省事的路线：

1. **不做新方块**。门就是原版 `OAK_DOOR` / `IRON_DOOR`，插件只在 `PlayerInteractEvent` 里拦截右键，靠**一张坐标表**（`doors.yml`）判断「这扇门是不是受管门」。
2. **不做新物品体系**。房卡是原版物品 + NBT 标记（`WarZKeyId`），材质/模型/名字/描述全部由 `config.yml` 的 `keys.<id>` 段声明，服主改配置就能造新卡。
3. **门必须能自己关回去**。这是本插件真正的设计重心：`lock-mode` 三档（`TIMED` / `WORLD_EMPTY` / `BOTH`）+ 临时解锁窗口 + 崩服复位，一共四套机制保证「门不会永远开着」。
4. **钥匙包（keycase）解决携带问题**。一个 9 格容器物品，内部内容序列化成 Base64 塞进物品 NBT；再加一个「虚拟钥匙包」（MySQL 存，跨服同步、按权限解锁槽位）。

设计意图里的取舍很清楚：**能用原版方块就不加方块，能用 NBT 就不加表**。整套系统只有一张 MySQL 表，且只在虚拟钥匙包时才用。

## 2. 架构分层

包 → 职责：

| 包 | 类 | 职责 |
| --- | --- | --- |
| `online.warz.warzkeyaccess` | `WarZKeyAccess` | 插件主类，`onEnable` 按固定顺序 new 四个 Manager + 注册 5 个 Listener |
| `.../key` | `KeyType`、`KeyData`、`KeyManager` | 钥匙定义（枚举/值对象）、钥匙物品生成与解析、config 的 `keys` 段加载 |
| `.../door` | `DoorController`（接口）、`LegacyDoorController`、`ModernDoorController`、`DoorData`、`DoorManager`、`DoorListener`、`RelockTracker` | 门的抽象与两代实现、门的坐标表与重锁调度、右键开门主流程 |
| `.../keycase` | `KeyCaseHolder`、`KeyCaseManager`、`KeyCaseListener`、`KeyCaseDeathListener` | 实体钥匙包（NBT Base64 容器）+ 虚拟钥匙包（MySQL 分页容器）+ 死亡规则 |
| `.../gui` | `MenuHolder`、`MenuGUI`、`KeyListGUI`、`DoorListGUI`、`GUIListener` | `/key` 管理界面（三层 Inventory） |
| `.../command` | `KeyCommand` | `/key` 全部子命令 + Tab 补全 |
| `.../database` | `DatabaseManager` | MySQL（HikariCP）/ YAML 双后端，只存虚拟钥匙包 |
| `.../utils` | `InventoryUtil`、`ItemUtil`、`Lang`、`LogUtil`、`MsgUtil`、`SchedulerUtil` | 未反编译；从 javap 取到的签名：`InventoryUtil.toBase64(ItemStack[])` / `fromBase64(String)`；`ItemUtil.setNBT(ItemStack,String,String)` / `setNBT(ItemStack,String,int)` / `getNBTString` / `getNBTInt` / `hasNBT` / `createItem(String,short,XMaterial)` / `setCustomModelData` / `isMainHand` / `setItemInHand` / `getItemInHand` |

`onEnable` 调用链（`WarZKeyAccess.java:38-68`）：

```
saveDefaultConfig() → Lang.load(this) → new DatabaseManager
  → new KeyManager     // 读 config.yml 的 keys 段
  → new DoorManager    // 读 doors.yml，并启动两个 BukkitRunnable 定时器
  → new KeyCaseManager
  → registerEvents(doorManager / DoorListener / KeyCaseListener / KeyCaseDeathListener / GUIListener)
  → getCommand("key").setExecutor + setTabCompleter
  → runTask(→ doorManager.retryPendingDoors())   // 启动延迟补读门
```

`onDisable`（`WarZKeyAccess.java:86-95`）：`doorManager.closeLoadedDoors()` 关掉所有还开着的受管门 → `databaseManager.close()` 关连接池。

## 3. 数据结构（配置 + 内存模型）

### 3.1 `config.yml` 字段表

| 键 | 类型 | 默认值 | 语义 / 单位 |
| --- | --- | --- | --- |
| `auto-close-delay` | int | `5` | 开门后自动关门延迟，秒；`0` = 禁用自动关门 |
| `lock-mode` | enum | `TIMED` | `TIMED`（到点关）/ `WORLD_EMPTY`（等该世界无玩家）/ `BOTH`（两者同时满足） |
| `temporary-unlock-time` | int | `60` | 临时解锁窗口，秒；期间**任何玩家**（含无钥匙）右键都能开门 |
| `database.enabled` | bool | `false` | 是否用 MySQL 存虚拟钥匙包（false → 降级 `keycases.yml`） |
| `database.host` / `port` / `database` / `username` / `password` | str/int | `localhost` / `3306` / `warz_data` / `root` / `password` | JDBC 连接参数 |
| `database.table-prefix` | str | `warz_` | 表名前缀（防冲突） |
| `database.pool-size` | int | `10` | HikariCP `maximumPoolSize` |
| `settings.temp-unlock-display` | enum | `ACTION_BAR` | 临时解锁倒计时显示位置：`ACTION_BAR` / `CHAT` / `NONE` |
| `settings.drop-key-case` | bool | `false` | 死亡是否掉落实体钥匙包（`false` = 灵魂绑定） |
| `settings.drop-key-case-contents` | bool | `false` | 仅当上面为 `false` 时生效：钥匙包不掉但内容物散落 |
| `settings.show-bound-location` | bool | `true` | 是否把绑定的门坐标写进钥匙 lore |
| `settings.bound-location-format` | str | `"&7已绑定: &f%world% %x%,%y%,%z%"` | 上面那行 lore 的模板 |
| `settings.auto-open-from-case` | bool | `true` | 手持非钥匙时，自动从背包钥匙包里找卡开门 |
| `settings.mod-door-support` | bool | `false` | 兼容模式：不手动开关门，只放行事件给 Mod（会失去自动关门） |
| `settings.force-allow-interact` | bool | `false` | 覆盖 WorldGuard/Residence 的保护 |
| `settings.timeout-action` | enum | `NONE` | 临时解锁到点后：`NONE` / `KICK`（把门附近玩家传回开门者位置） |
| `settings.kick-radius` | int | `3` | KICK 的检测半径，格 |
| `sounds.door-open` / `door-close` / `door-locked` / `key-break` / `case-open` / `case-close` | XSound 名 | `BLOCK_IRON_DOOR_OPEN` / `BLOCK_IRON_DOOR_CLOSE` / `BLOCK_CHEST_LOCKED` / `ENTITY_ITEM_BREAK` / `BLOCK_CHEST_OPEN` / `BLOCK_CHEST_CLOSE` | 留空 = 禁用该音效 |
| `key-cases.default.*` | — | `name "&6钥匙包"`、`material TRAPPED_CHEST`、`custom-model-data 0`、`size 9`、`lore ["&7用于存放钥匙","&e右键打开"]` | 实体钥匙包外观 |
| `key-cases.virtual.*` | — | `name "&d我的虚拟钥匙包"`、`size 54`、`default-slots 0`、`total-pages 3`、`locked-slot {material BARRIER, name "&c未解锁槽位", …}` | 虚拟钥匙包外观与槽位 |
| `keys.<id>.name` / `type` / `material` / `custom-model-data` / `max-uses` / `lore` | — | `type` 默认 `SINGLE`，`material` 默认 `TRIPWIRE_HOOK`，`max-uses` 默认 `1` | 钥匙定义（`lore` 支持 `%uses%` 占位） |
| `world-settings.<world>.durability-multiplier` | double | `1.0` | 该世界钥匙耐久消耗倍率（示例 `world_nether: 1.5`） |

**代码里读但 config.yml 没写的隐藏键**（源码确证，服主不知道它们存在）：
- `settings.temp-unlock-radius`（默认 `10`），`DoorManager.java:136` —— ActionBar 倒计时广播半径。
- `settings.virtual-key-case.enable`（默认 `true`），`DoorListener.java:134` —— 是否启用虚拟钥匙包开门。

### 3.2 内存模型

`KeyData`（`key/KeyData.java:14-28`，不可变值对象）：

```java
String id; KeyType type; String name; List<String> lore;
String material; short data; int customModelData; int maxUses;
```

`KeyType`（`key/KeyType.java:6-11`）全部 5 个取值，逐字：

```java
SINGLE("一次性钥匙"), DURABLE("耐久钥匙"), PERMANENT("永久钥匙"),
TEMP("本局钥匙"), SHARED("多门通用钥匙");
```

> **只有 3 个被消费**：`SINGLE`（`DoorListener.java:271`）、`DURABLE`（`:278`）、`PERMANENT`（只在 `KeyCaseManager.java:284`、`:352` 出现，钥匙包内不消耗）。`TEMP` / `SHARED` 除枚举定义外**全项目零引用**——是规划未实现的死枚举。`/key create` 的 Tab 补全也只给 `SINGLE, DURABLE`（`command/KeyCommand.java:326`），config.yml 的 `type` 注释同样只列这两个。

`DoorData`（`door/DoorData.java:14-17`）：

```java
String id;                 // UUID 字符串，doors.yml 的 section 名
Location location;         // 门的「下半块」坐标（世界+x/y/z）
Set<String> keyIds;        // 一扇门可绑多把钥匙（HashSet）
Location safeLocation;     // 最后一次开门者的位置，KICK 超时时把人传回去
```

`DoorData.getKeyId()`（`:50-53`）已 `@Deprecated`，返回 `keyIds.iterator().next()` —— **任意一把**，多钥匙门的调用方会显示不全（`DoorListGUI` 就踩了这个坑）。

`DoorManager` 的 9 个索引（`door/DoorManager.java:64-74`）：

| 字段 | 类型 | 用途 |
| --- | --- | --- |
| `doors` | `Map<Location, DoorData>` | **主查询表**，`getDoor(loc)` 直接 `doors.get(loc)`（`Location` 精确匹配，含 yaw/pitch 归零的方块坐标） |
| `doorsById` | `Map<String, DoorData>` | UUID → 门，ChunkLoad 复位时按 id 反查 |
| `tempUnlockedDoors` | `Map<Location, Long>` | 门 → 临时解锁到期毫秒 |
| `lastOpenerLocations` | `Map<Location, Location>` | `:67` 声明，**从未读写**（死字段，实际用 `DoorData.safeLocation`） |
| `worldEmptyRelocks` | `RelockTracker<Location>` | `WORLD_EMPTY` / `BOTH` 模式的重锁队列 |
| `doorsAwaitingStartupRecovery` | `Set<String>` | 启动时「可能崩服前开着」的门 id，等区块加载后强制关 |
| `doorsReadyToCloseOnChunkLoad` | `Set<Location>` | 世界无人重锁时区块未加载，挂起等加载 |
| `pendingDoors` | `Map<String, PendingDoorData>` | 世界还没加载的门（暂存原始字段，不建 `Location`） |
| `emptyWorldsChecked` | `Set<String>` | `:72` 声明，**从未使用** |

`KeyCaseHolder`（`keycase/KeyCaseHolder.java:17-22`）实现 `InventoryHolder`：

```java
ItemStack itemStack;   // 实体钥匙包对应的物品；虚拟包时为 null
boolean isVirtual;     // 实体包 or 虚拟包
int page = 1, maxPages = 1, maxUnlockedSlots = 0;
ItemStack[] allContents;   // 虚拟包的全量内容（跨页真身）
```

`getInventory()` **`return null`**（`:36-38`）—— 这个 Holder 纯粹是「身份标记」，不持有 Inventory。`MenuHolder`（`gui/MenuHolder.java:15`）同样 `return null`。

## 4. 主流程 / 状态机

### 4.1 门的 4 个状态

| 状态 | 判定 | 谁能开 |
| --- | --- | --- |
| `LOCKED`（默认） | `doors` 里有记录，不在临时解锁表 | 只有持有匹配 `keyIds` 的钥匙的玩家 |
| `TEMP_UNLOCKED` | `tempUnlockedDoors` 里有未过期记录 | **任何人**（含无钥匙） |
| `OPEN`（物理开） | `DoorController.isDoorOpen(block) == true` | 正交维度，与上面两者独立 |
| `PENDING_RECOVERY` | 在 `doorsAwaitingStartupRecovery` / `doorsReadyToCloseOnChunkLoad` | 无人能开，等区块加载后强制关 |

### 4.2 右键开门主流程（`door/DoorListener.java:72-156`）

`onInteract` 用 `@EventHandler(priority = EventPriority.HIGHEST)` 挂 `PlayerInteractEvent`，前置过滤：

1. `event.getAction() != Action.RIGHT_CLICK_BLOCK` → return（`:74`）
2. `!ItemUtil.isMainHand(event)` → return（`:77`，只认主手）
3. `block == null` → return
4. `block = doorController.getBottomDoorBlock(block)`（`:84`）—— **先归一到下半块**，否则上下半块是两个不同的 `Location`，查不到同一扇门

然后 5 个分支，按顺序命中即返回：

**分支 1：潜行 + 手持钥匙 = 绑定门**（`:90-108`）
- 需 `warz.key.admin`，否则发硬编码英文 `&cYou do not have permission to bind doors.`（`:92`，唯一一处未走 `lang.yml` 的提示）
- 已绑过该钥匙 → `door-already-bound`；否则 `doorManager.addKeyToDoor(loc, keyId)` + `door-bound`
- `show-bound-location: true` 时顺手 `updateKeyLore(hand)` 把门坐标写进卡面
- `event.setCancelled(true)`（阻止门被原版逻辑打开）

**分支 2：非受管门直接放行**（`:109-113`）
- `doorManager.getDoor(loc) == null` → return（不 cancel）。这就是「不加新方块」的代价：**受管门和普通门在视觉上完全一致**，只有坐标表知道区别。

**分支 3：临时解锁窗口内**（`:114-125`）
- `isTempUnlocked(loc)` → `performDoorOpen(...)`，按 `temp-unlock-display` 发剩余秒数
- **不消耗任何钥匙**（这是防困机制的落点）

**分支 4：手上不是钥匙**（`:126-141`）
- `auto-open-from-case: true`（`:127`）→ 遍历 `door.getKeyIds()`（`:128`），逐个 `keyCaseManager.findAndConsumeKeyInPhysicalCases(player, kid)`，命中即开门并 return
- 仍未命中且 `!modSupport && (databaseManager.isEnabled() || virtual-key-case.enable)` → `checkVirtualKeys(...)` 递归试虚拟包（`:134-135`）
- 全失败 → `door-locked-generic`（`:139`）+ `door-locked` 音效（`:140`）

**分支 5：手上有钥匙**（`:143-155`）
- `door.hasKey(handKeyId)` 为真 → `performDoorOpen` + `handleKeyUse`（消耗）+ 可选 `updateKeyLore`
- 为假 → `key-mismatch` + `door-locked` 音效（**门保持关闭，但事件已被 cancel**，所以原版也开不了）

### 4.3 `performDoorOpen`（`:174-206`）

```
1. doorManager.setLastOpenerLocation(loc, player.getLocation())   // 写 safeLocation + 立即 saveDoors()
2. modSupport ? event.setCancelled(false) : toggleDoor(block)
3. 按 lock-mode 发 door-unlocked-waiting-empty（WORLD_EMPTY/BOTH）或 door-unlocked
4. 播 door-open 音效
5. temporary-unlock-time > 0 且当前不在临时解锁 → setTempUnlocked(loc, unlockTime) + 提示
```

注意 `setLastOpenerLocation` 每开一次门都会 `saveDoors()`（`:272`）—— **每次开门一次磁盘写**。

### 4.4 三条独立的自动关门 / 重锁机制

| # | 机制 | 位置 | 触发 | 判据 |
| --- | --- | --- | --- | --- |
| 1 | `TIMED` 延时关 | `DoorListener.java:239-264` `scheduleAutoClose` | 开门瞬间 | `runTaskLater(delay * 20L)` 后，若门 1.5 格内有玩家 → **递归续 2 秒**（`:253`）；没人且门还开着才 `setDoorOpen(false)` |
| 2 | `WORLD_EMPTY` 无人关 | `DoorManager.java:85-108` `startWorldEmptyTask` | `runTaskTimer(plugin, 40L, 40L)`（每 2 秒） | `worldEmptyRelocks.isReady(loc, now, worldEmpty)` = 到期 **且** `world.getPlayers().isEmpty()` |
| 3 | 临时解锁倒计时 | `DoorManager.java:110-147` `startCountdownTask` | `runTaskTimer(plugin, 0L, 10L)`（每 0.5 秒） | `now > 到期` → 移除 + `handleTimeoutKick`；否则向半径 10 格内玩家推 ActionBar 剩余秒数 |

三条机制互相独立、互不 cancel：`TIMED` 只管物理关门，`WORLD_EMPTY` 管无人重锁，倒计时只管临时解锁到期。`BOTH` = 两条都挂（`DoorListener.java:234` 在 `delay > 0` 时 `registerWorldEmptyDoor(loc, delay)`，即「先到时间、再等无人」）。

### 4.5 崩服 / 重启后的门状态一致性

**核心结论：门的「开着」这件事本身不落盘。** `doors.yml` 只存坐标、`keys`、`safe_location`（`writeDoor` `DoorManager.java:505-520`），不存开/关状态。一致性靠「启动时把每扇受管门强制关一遍」兜底：

1. `DoorManager` 构造器调 `loadDoors(true)`（`:80`）→ 每个 id 进 `doorsAwaitingStartupRecovery`（`:174-176`）
2. `recoverLoadedDoorStates(null)`（`:450-467`）对**区块已加载**的门 `closeDoorIfOpen(loc, false)` 强制关，然后从集合移除
3. 区块未加载的留在集合里，等 `onChunkLoad(ChunkLoadEvent)`（`:377-406`）命中该区块时关门（`loc.getBlockX() >> 4 == event.getChunk().getX()`）
4. `onWorldLoad`（`:369-374`）→ `retryPendingDoors(world.getName())` 补读该世界的门
5. `onDisable()` → `closeLoadedDoors()`（`:408-420`）正常关服时主动关所有还开着的门并清 4 张运行时表

所以：**断电重启后门不会永久开着**，代价是「玩家开门后重启 → 门变回关」——对门禁系统是正确取舍。

但 `mod-door-support: true` 时整套复位**被跳过**（`:451-453`、`:381-383`、`:475-477` 三处早退），配置文件也写明「可能会失去自动关门功能」。

### 4.6 钥匙物品的生命周期

`SINGLE`（`DoorListener.java:271-277`）：

```java
if (item.getAmount() > 1) { item.setAmount(item.getAmount() - 1); setItemInHand(player, item); }
else { setItemInHand(player, null); }
```

—— **整组一次性卡一次只消耗 1 个**（`getAmount() > 1` 减一而非清空）。

`DURABLE`（`:278-295`）：

```java
int uses = getKeyUses(item);
int cost = (int) Math.max(1L, Math.round(1.0 * multiplier));   // 世界倍率，四舍五入，最低 1
if (uses <= 0)                  { amount-1; key-break 音效; key-broken 提示; }
else if ((uses -= cost) <= 0)   { amount-1; key-break 音效; key-broken 提示; }
else                            { setKeyUses(item, uses); setItemInHand; key-used(%uses%/%max%); }
```

`PERMANENT` / `TEMP` / `SHARED`：`handleKeyUse` 里**没有分支**，即永不消耗、也永不刷新 lore。

## 5. 关键算法

### 5.1 钥匙 ID 的解析：NBT 优先，lore/材质回退

`KeyManager.getKeyId(ItemStack)`（`key/KeyManager.java:191-210`）：

```java
String nbtId = ItemUtil.getNBTString(item, "WarZKeyId");
if (nbtId != null && !nbtId.isEmpty()) return nbtId;      // 正常路径
if (!item.hasItemMeta() || !item.getItemMeta().hasDisplayName()) return null;
String itemName = item.getItemMeta().getDisplayName();
for (Map.Entry<String, KeyData> entry : this.keys.entrySet()) {
    KeyData data = entry.getValue();
    ItemStack parsed = ItemUtil.createItem(data.getMaterial(), data.getData(), null);
    if (!data.getName().equals(itemName)) continue;
    if (parsed != null && parsed.getType() == item.getType()
            ? data.getData() == 0 || parsed.getDurability() == item.getDurability()
            : data.getMaterial().equalsIgnoreCase(item.getType().name()))
        return entry.getKey();
}
return null;
```

这是「物品被其它插件重写导致 NBT 丢失」的兜底，代价是**同名字同材质的两种卡会混淆**（回退路径只比名字+材质+data，不比 CMD）。

### 5.2 剩余次数的解析：NBT 优先，从 lore 里截数字

`getKeyUses`（`:153-185`）：先读 NBT `WarZKeyUses`；为 0 时用配置里含 `%uses%` 的那行 lore 拆成 `prefix` / `suffix`，在物品 lore 里找 `startsWith(prefix) && endsWith(suffix)` 的行，截中间段 `ChatColor.stripColor` 后 `Integer.parseInt`。→ **lore 被玩家手改就能改耐久**（无签名校验）。

### 5.3 两个 DoorController 的实现差异

| 维度 | `LegacyDoorController`（99 行） | `ModernDoorController`（64 行） |
| --- | --- | --- |
| 版本探测 | — | `XMaterial.supports(13)`（`DoorManager.java:78`、`DoorListener.java:60` 各 new 一份） |
| 找下半块 | `type.contains("DOOR") && !type.contains("TRAP") && getData(block) >= 8` → `getRelative(DOWN)`（`:24-26`，用旧数据值 bit3 表示上半） | `block.getBlockData() instanceof Bisected && getHalf() == Bisected.Half.TOP` → `getRelative(DOWN)`（`:28-33`） |
| 开关门 | 反射 `getData` / `setData(Byte.TYPE)`，对 `data ^ 4` 翻 bit2（`:41`） | `((Openable) data).setOpen(!isOpen())` + `setBlockData`（`:42`） |
| 读状态 | `(data & 4) != 0`（`:73`） | `((Openable) data).isOpen()`（`:59`） |
| 可管类型 | `type.contains("DOOR") \|\| type.contains("FENCE_GATE")`（`:85-87`，静态方法） | 靠 `instanceof Openable` 隐式判定 |

**两者都不碰 TileEntity / NBT**：门的开关状态 100% 落在原版方块状态里。这是本插件最重要的架构选择——**门禁数据（谁绑了哪把卡）与门状态（开/关）完全分离**，前者在 YAML，后者交给原版方块。

### 5.4 `RelockTracker` 的「取最早 deadline」

`door/RelockTracker.java`（54 行，**包私有 `final class`**）：

```java
void register(K key, long closeAfter) {
    Long currentDeadline = this.closeDeadlines.get(key);
    if (currentDeadline == null || closeAfter < currentDeadline) {   // :20 取更早的那个
        this.closeDeadlines.put(key, closeAfter);
    }
}
boolean isReady(K key, long now, boolean worldEmpty) {
    Long closeAfter = this.closeDeadlines.get(key);
    return closeAfter != null && now >= closeAfter && worldEmpty;    // :27
}
```

关键设计：**重复登记不会把重锁时间推后**。两人先后开同一扇门，第二个人不会延长「无人关」的窗口——对门禁来说这是对的（否则可以被无限续命）。但对「临时解锁」不是这样：`setTempUnlocked` 是直接 `put` 覆盖（`DoorManager.java:261`），不过 `performDoorOpen` 有 `!isTempUnlocked(loc)` 前置（`DoorListener.java:196`），所以实际也不会续。

### 5.5 钥匙包的 Base64 序列化

`KeyCaseManager` 用 `InventoryUtil.toBase64(ItemStack[])` / `fromBase64(String)` 把整格物品数组压成字符串塞进物品 NBT 键 `WarZKeyCaseData`（`KeyCaseManager.java:46-47` 的常量是 `WarZKeyCase` / `WarZKeyCaseType` 两个**类型标记**，内容是第三个键 `WarZKeyCaseData`）。

虚拟钥匙包的分页真身是 `KeyCaseHolder.allContents`（`ItemStack[]`，长度 `totalPages * 45`），每次翻页：

```java
persistVirtualPageContents(holder, inv);   // 当前页视图 → allContents（只写 < maxUnlockedSlots 的槽）
sanitizeVirtualContents(holder);           // 把锁定槽里的占位物清成 null（防吞卡）
openVirtualKeyCasePage(player, holder, page);
```

锁定槽（`slot < 45 && globalIndex >= maxUnlockedSlots`）在 `KeyCaseListener.java:119-122` 被 cancel，**且翻页前会把该槽的物品清成 null** —— 这就是 lore 里那句「锁定槽位不会吞卡，恢复权限后会重新显示」的实现（内容其实还在 `allContents` 的更后面，只是当前页视图不显示）。

### 5.6 虚拟钥匙包的槽位解锁

`openVirtualKeyCase`（`:374-412`）：

```java
int totalPages = config.getInt("key-cases.virtual.total-pages", 3);
int pageSize = 45;
int maxUnlockedSlots = 0;
for (int i = totalPages * pageSize; i > 0; i--) {              // :381-385 从大到小找最高的那个权限
    if (!player.hasPermission("warz.key.virtual." + i)) continue;
    maxUnlockedSlots = i; break;
}
if (maxUnlockedSlots == 0) maxUnlockedSlots = config.getInt("key-cases.virtual.default-slots", 0);
```

权限是 `warz.key.virtual.<数量>`（**动态权限名**，`plugin.yml` 里没声明，靠权限插件配）。数量即槽位数，玩家拥有最高的那个生效。

## 6. 界面 / 交互

### 6.1 三个 GUI

| GUI | 类 | 格数 | 展示内容 | 分页 |
| --- | --- | --- | --- | --- |
| 主菜单 | `gui/MenuGUI.java`（114 行） | 27（3 行） | 标题 `gui-title`，**超过 32 字符截断**（`:42-44`）；0–26 全铺灰色玻璃板；11 = `TRIPWIRE_HOOK`「我的钥匙」、13 = `IRON_DOOR`「已绑定的门」、15 = `TRAPPED_CHEST`「钥匙包」 | 无 |
| 钥匙列表 | `gui/KeyListGUI.java`（109 行） | 54 | 0–44 列 `keyManager.getKeyIds()` 生成的钥匙物品，每项追加 lore「&e点击领取此钥匙」；45–53 玻璃板；49 = BARRIER「返回」 | **无**（`slot >= 45 break`，超过 45 项直接丢弃） |
| 门列表 | `gui/DoorListGUI.java`（118 行） | 54 | 0–44 列 `getAllDoors()`，`OAK_DOOR`（回退 `IRON_DOOR`），名「&e已绑定的门 #N」，lore：`位置: world, x, y, z`、`绑定钥匙: <getKeyId()>`（**只显示第一把**）、`点击传送`、`Shift+点击删除`；NBT `WarZDoorLoc` = `world,x,y,z`（`:104`） | 无 |

### 6.2 InventoryHolder 模式的三种写法（都不标准）

- `MenuHolder` / `KeyCaseHolder`：`getInventory()` **`return null`** —— 只当身份标记，靠 `event.getInventory().getHolder() instanceof XxxHolder` 分流。
- `KeyListGUI` / `DoorListGUI`：**类自己 `implements InventoryHolder`**，持有 `private final Inventory inv`，`getInventory()` 返回它。于是「GUI 实例 = holder」，每次重开列表就 `new` 一个新 GUI 对象（`GUIListener.java:112` 删门后重开就是 `new DoorListGUI(plugin).open(player)`）。

### 6.3 `GUIListener` 的点击分流（`gui/GUIListener.java:44+`）

```
onClick(InventoryClickEvent):
  holder instanceof MenuHolder      → cancel; slot 11 → KeyListGUI
                                      slot 13 → 需 warz.key.admin 才开 DoorListGUI（:55）
                                      slot 15 → 需 admin，直接发一个 getKeyCaseItem()（:61）
  holder instanceof KeyListGUI      → cancel; slot 49 → MenuGUI
                                      点钥匙物品 → 需 admin 才 getKeyItem + key-received + closeInventory()（:79）
  holder instanceof DoorListGUI     → cancel; slot 49 → MenuGUI
                                      带 WarZDoorLoc 的物品:
                                        Shift + admin → removeDoor(loc) + door-unbound + 重开列表（:112）
                                        普通 + admin → player.teleport(loc) + "&a已传送至门位置"（:117）
                                        解析失败     → "&c位置数据无效"
```

**翻页**：只有虚拟钥匙包有真正的分页（45 格内容 + 第 46/54 格 ARROW 上一页/下一页，`KeyCaseListener.java:130-143`）。三个管理 GUI 都没有。

### 6.4 其它交互面

- **ActionBar 倒计时**：`temp-unlock-display: ACTION_BAR` 时，`startCountdownTask` 每 0.5 秒向门 10 格内玩家推 `door-temp-unlocked-time`（`%time%` 为剩余秒）。
- **音效**：6 个 XSound 键，`playSound(key, loc)`（`DoorListener.java:208-218` / `DoorManager.java:422-432`），`XSound.matchXSound(name).ifPresent(s -> s.play(loc))`，异常静默吞掉。
- **无 HUD / BossBar / Scoreboard / PlaceholderAPI 占位符**（pom 里有 placeholderapi 依赖，但源码零引用）。

## 7. 扩展与联动

| 扩展点 | 实现 |
| --- | --- |
| 门类型扩展 | 只需实现 `DoorController` 的 4 个方法；`isControllableType` 目前写死 `DOOR` / `FENCE_GATE` 关键字匹配，闸门/活板门/自定义门要改这里 |
| 门数据扩展 | `DoorData` 加字段 + `DoorManager.writeDoor/fromSection` 加键，两处必须同步 |
| 钥匙类型扩展 | `KeyType` 加枚举值 + `handleKeyUse` 加分支 + `KeyCaseManager` 的两处消耗分支 + `KeyCommand` Tab 补全。**TEMP/SHARED 就是漏了后三步的活例子** |
| 管理界面扩展 | `GUIListener` 加 `instanceof` 分支；新 GUI 自己 `implements InventoryHolder` |
| 命令扩展 | `KeyCommand` 的 `switch (args[0])` + `onTabComplete` 两处 |
| 软依赖 | 仅 `XMaterial.supports(n)` 做版本探测（n=13/14）；无 Vault / PlaceholderAPI / WorldGuard API 调用，`force-allow-interact` 只是 `event.setUseInteractedBlock(Result.ALLOW)` |
| 事件暴露 | **无自定义事件**。第三方无法监听「门被开/钥匙被消耗」，只能再挂一个 `PlayerInteractEvent` 抢优先级 |

## 8. 运维与稳定性

### 8.1 持久化（三处落盘，一处 MySQL）

| 数据 | 位置 | 时机 |
| --- | --- | --- |
| 钥匙定义 | `config.yml` 的 `keys` 段 | 只在 `/key create` 时 `saveConfig()` |
| 门坐标表 | `doors.yml`（`DoorManager.java:79`） | `addKeyToDoor` / `removeKeyFromDoor` / `removeDoor` / `setLastOpenerLocation`（**每次开门**）/ `/key reload` |
| 实体钥匙包内容 | 物品 NBT `WarZKeyCaseData`（Base64） | 关 GUI 时（`KeyCaseListener.java:72-107`） |
| 虚拟钥匙包内容 | MySQL 表 或 `keycases.yml` | 关 GUI 时；异步写 |

**唯一的建表 SQL，逐字**（`database/DatabaseManager.java:87`）：

```sql
CREATE TABLE IF NOT EXISTS <prefix>keycases (uuid VARCHAR(36) PRIMARY KEY,owner_uuid VARCHAR(36),contents TEXT,type VARCHAR(32),updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP);
```

写入（`:110`）：

```sql
INSERT INTO <prefix>keycases (uuid, owner_uuid, contents, type) VALUES (?, ?, ?, ?) ON DUPLICATE KEY UPDATE contents=?, type=?, updated_at=NOW()
```

读取（`:140` / `:161`）：`SELECT contents FROM <prefix>keycases WHERE uuid=?` / `SELECT contents, type FROM ... WHERE uuid=?`

表结构点评：单表、无二级索引、无外键；`uuid` 是主键，`owner_uuid` 存**同值冗余**（`stmt.setString(2, owner.toString())`，`:114`）；`contents` 是 `TEXT`（Base64 字符串），整包覆写，**没有行级版本号/乐观锁**——两人同一账号两端同时改会互相覆盖（后写赢）。

### 8.2 降级路径

`DatabaseManager` 构造器（`:35-54`）：`database.enabled: false` → 直接用 `keycases.yml`（`YamlConfiguration`，路径 `<dataFolder>/keycases.yml`）。`connect()` 抛异常时（`:67-80`）也会 **`useMySQL = false` + 自动降级到同一个 YAML 文件**，并打 `&c数据库连接失败: <msg>`。所以「没数据库」是官方支持的运行模式。

但 `isEnabled()`（`:103-105`）**恒 `return true`**：无论走 MySQL 还是 YAML 都返回 true。后果是 `/key keyring` 的 `!isEnabled()` 门禁（`KeyCommand.java:203`）**永远不可达**，虚拟钥匙包在纯 YAML 模式也能用（与 config.yml 注释「false: 禁用（虚拟钥匙包命令将不可用）」矛盾）。

### 8.3 重载

`/key reload`（`KeyCommand.java:213-224`）：

```java
plugin.reloadConfig() → Lang.load(plugin) → keyManager.loadKeys() → doorManager.loadDoors() → reload-success
```

`doorManager.loadDoors()` 是**无参版**（`DoorManager.java:149-151` → `loadDoors(false)`），**不设 `markForStartupRecovery`**，因此重载后不会把当前开着的门强制关。这是有意的：重载不该动玩家眼前的门。

副作用：`loadDoors(false)` 会 `doors.clear()` + 重新解析，`pendingDoors` 清空重建，`retainRuntimeStateForLoadedDoors()` 把运行时表与新的 `doors` 取交集。**重载期间正在倒计时的临时解锁会保留（若该门仍在配置里）**。

### 8.4 并发

- `doors` / `tempUnlockedDoors` / `doorsById` 都是普通 `HashMap`，**无锁**。Bukkit 主线程单线程模型下这是安全的（所有 Listener 都在主线程）。
- **两人同时右键同一扇门**：`onInteract` 在 `HIGHEST` 优先级同步执行，A 的事件先 cancel + `toggleDoor`（门变开），B 的事件随后 cancel + `toggleDoor`（**门又被关上**）。源码没有任何「刚开过就别再 toggle」的判定，也没有「谁先开」的语义。实战后果：两人同时抢一扇门，门会闪一下然后关回去，且**两人的钥匙各被消耗一次**（`handleKeyUse` 各自执行）。这是本插件最明确的并发缺陷（源码确证，非推测）。
- `tempUnlockedDoors` 的写入与读取都在主线程，无竞争；MySQL 写入走 `runTaskAsynchronously`（`:109`），与主线程的 `saveKeyCase` 调用之间没有排序保证 —— 快速开关两次钥匙包可能乱序落盘（推测，取决于 HikariCP 线程池调度）。

### 8.5 诊断

- 每次 `/key` 命令都打 `Received command: <label> args: <args>`（`KeyCommand.java:54`）—— 生产环境会刷屏。
- `MenuGUI` 里有 3 处 `getInstance().getLogger().info(...)` 调试日志（`:40` / `:47` / `:56`）。
- 启动日志：`§a已加载 N 个门`、`§e已复位 N 个异常开启的门`、`§e有 N 个门等待世界加载后自动补读`、`§a启动延迟阶段补读了 N 个门`。
- 关服日志：`Closed N managed door(s) before shutdown.`（英文，`WarZKeyAccess.java:89`）。
- **无任何统计/指标**（无 bStats、无自建计数）。

### 8.6 已知缺陷清单（源码确证）

1. `DatabaseManager.isEnabled()` 恒 true（`:103-105`）。
2. `DoorManager.lastOpenerLocations`（`:67`）与 `emptyWorldsChecked`（`:72`）是死字段。
3. `KeyType.TEMP` / `SHARED` 是死枚举（零引用）。
4. 同时右键同一扇门会「开了又关」并双倍消耗钥匙（§8.4）。
5. `KeyCaseManager.findAndConsumeKeyInPhysicalCases` / `checkVirtualKey` 的 DURABLE 消耗**固定 -1，不乘 `world-settings.<world>.durability-multiplier`**，与 `DoorListener.handleKeyUse` 的 `cost = max(1, round(1.0 * multiplier))` 不一致（`KeyCaseManager.java:319-355` vs `DoorListener.java:280`）。
6. `DoorData.getKeyId()` 只返回任意一把钥匙，`DoorListGUI` lore 显示不全。
7. `KeyCaseDeathListener` 的 `drop-key-case` 代码默认值是 `true`（`:42`），config.yml 写的是 `false` —— 配置缺失时行为与文档相反。
8. `KeyCaseDeathListener.itemsToRestore`（`:31`）是纯内存 `Map<UUID, List<ItemStack>>`，崩服即丢（死亡瞬间崩服 = 钥匙包永久消失）。
9. `lang.yml` 缺 `door-timeout-kick` 与 `key-used` 两个键。`utils/Lang.class` 的单参 `get(String)` 在缺键时**原样返回键名**，所以 `DoorManager.java:295`、`DoorListener.java:293` 会把裸键名 `door-timeout-kick` / `key-used` 直接发给玩家（只有 `DoorManager.java:316` 那处用了双参 `get(key, 默认值)`，显示中文兜底文案）。
10. `KeyCommand` 的 `unbind` / `save` 用 `getTargetBlock(null, 5)` 直接取方块，**没做 `getBottomDoorBlock` 归一化**——对准门的上半块会查不到门（`KeyCommand.java:82` / `:155`）。
11. 三个管理 GUI 无分页，第 46 项之后的钥匙/门直接不显示。

## 9. 可借鉴 / 不建议照搬

### 9.1 值得抄的机制（与平台无关的「设计」，不是代码）

| 机制 | 为什么值得抄 |
| --- | --- |
| **门禁数据与门状态分离** | 门禁（谁绑了哪把卡）落配置，门开关交给原版方块状态。崩服时只需「强制关一遍」即可自洽，不需要持久化「开着」这件事。这条在 Forge 上同样成立 |
| **`RelockTracker` 取最早 deadline** | 重复开门不延长重锁窗口，防止玩家无限续命。4 行代码解决一个真实漏洞 |
| **临时解锁窗口（`temporary-unlock-time`）** | 门禁系统最容易出的运营事故是「玩家被关在里面」。给一个 60 秒的「任何人可开」窗口，成本极低、收益极高 |
| **`lock-mode` 三档 + 无人判据** | `TIMED` 适合有人的服，`WORLD_EMPTY` 适合副本/战局世界。同一个插件两种玩法都能配 |
| **自动关门前的 1.5 格玩家检测 + 递归续 2 秒** | 防夹人。比「关门时推人」简单得多，也不会把人卡进方块 |
| **一次性卡「整组只消耗 1 个」** | `amount > 1` 时减一而非清空。避免玩家把 64 张一次性卡堆在一起被一次清光（这是很多插件的事故源） |
| **世界耐久倍率 `durability-multiplier`** | 按世界调消耗速度，一个字段就支持「地狱更烧卡」这类玩法 |
| **虚拟钥匙包按权限动态解锁槽位** | `warz.key.virtual.<数量>` 权限名即槽位数，服主不用改配置就能发容量 |
| **锁定槽「不吞卡」** | 权限降低后槽位里的物品不销毁、只隐藏，恢复权限后重新出现。这是**必须**抄的：玩家花钱买的卡不能因为掉权限就没了 |

### 9.2 必须换掉的部分（平台差异）

| WarZKeyAccess 做法 | 为什么不能照搬 | Forge 1.20.1 的替代 |
| --- | --- | --- |
| `CustomModelData` + `material` 字符串 + `short data` 三元组 | 1.20.1 Forge 的 `CustomModelData` 仍存在但**本项目约定不用**：`AGENTS.md` §3-9 明确「tooltip 统一由客户端 `ItemTooltipEvent` 渲染，**不写物品 NBT**」；且本项目物品走 `DeferredRegister` + `models/item/*.json`，一个物品一个模型文件（现有 13 个 `*_stick.json`），不用 CMD 区分变体 | 房卡做成**独立注册物品**（如 `dn_keycard`），用 `DeferredRegister<Item>`（参照 `LootItems.ITEMS`）；变体靠 NBT 的 `deltanexus.keycard.type` 区分 + 客户端 tooltip 渲染 |
| `XSeries`（`XMaterial` / `XSound`）跨版本 | Forge 1.20.1 是**固定版本**，`Items.OAK_DOOR` / `SoundEvents.IRON_DOOR_OPEN` 直接写死即可；引 XSeries 反而多一层 shaded 依赖 | `net.minecraft.sounds.SoundEvents` + `level.playSound(null, pos, ..., SoundSource.BLOCKS, vol, pitch)` |
| `InventoryHolder` + `Bukkit.createInventory` 做 GUI | Forge 没有 `InventoryHolder`；`AbstractContainerMenu` 需要**注册 `MenuType`** + 客户端 `Screen`（本项目已有 `ContainerRegistry.MENUS` 与 `LootContainerMenu` 先例） | 钥匙包做成 `AbstractContainerMenu` + 自己的 `MenuType`；或者**干脆不做容器**，改成「钥匙串」NBT 列表 + 单独的列表界面（见 §10） |
| MySQL（HikariCP + `mysql-connector-j`） | 本项目是单机/单服 Forge 模组，**没有数据库**；且引 JDBC 会拉 7MB shaded jar | `SavedData`（`level.getDataStorage().computeIfAbsent`，参照 `LootLinkData`）+ `JsonConfigWriter` 落 `config/deltanexus/` |
| `doors.yml` 按 `world + x/y/z` 存门 | Forge 里 `BlockPos` 是值对象、`ResourceKey<Level>` 是维度身份，比 Bukkit `Location`（含 yaw/pitch 浮点）稳得多 | `SavedData` 里存 `Map<BlockPos, DoorEntry>` + 维度 key；**一维一份**（`LootLinkData` 就是每 `ServerLevel` 一份） |
| `PlayerInteractEvent` + `setCancelled` | Forge 的事件是 `PlayerInteractEvent.RightClickBlock`，取消方式不同（`setCanceled(true)` + `setCancellationResult(InteractionResult.SUCCESS)`，参照 `LootContainerEvents.java:53-76`） | 直接照 `LootContainerEvents.onRightClickBlock` 的写法，`priority = EventPriority.HIGHEST` |
| 反射 `getData` / `setData`（1.12 及以前的方块数据值） | 1.20.1 完全没有 data value，`BlockState` 是唯一真相 | 只保留 `ModernDoorController` 的思路：`blockState.getValue(DoorBlock.OPEN)` / `setValue(DoorBlock.OPEN, true)`；门的下半块用 `DoorBlock.HALF == DoubleBlockHalf.LOWER` |
| 异步 `CompletableFuture` + `runTaskAsynchronously` | Forge 里跨线程碰 `ItemStack` / `Level` 是崩服高危；本项目约定「服务端逻辑一律主线程」 | 全部同步；只有文件写盘可走 `JsonConfigWriter` 的调度线程（且写完必须回读校验） |

### 9.3 明确不该抄的坏味道

- `isEnabled()` 恒 true 这种「占位实现」—— 会让所有调用它的门禁判断失效。
- 死字段（`lastOpenerLocations`、`emptyWorldsChecked`）与死枚举（`TEMP` / `SHARED`）。
- 每次 `/key` 命令都 `logger.info` 全参数。
- 靠 lore 文本反解剩余次数（可被玩家手改）。
- 硬编码英文提示（`DoorListener.java:92`）与硬编码中文（`KeyCommand` 里的 `&c这个门没有绑定任何钥匙`）混用，绕过 `lang.yml`。

## 10. 对我们的具体落点

前提：DeltaNexus 是 **Forge 1.20.1 模组（0.6.0Beta）**，`container/` 模块现在只剩战利品容器（`ContainerRegistry.MENUS` → `LOOT_CONTAINER_MENU` → `LootContainerMenu extends AbstractContainerMenu`），电脑/保险箱已移除；持久化用 `SavedData`（`loot/LootLinkData`，存档名 `deltanexus_loot_links`）与 `JsonConfigWriter`；物品用 `DeferredRegister`（`LootItems` / `GridItems` / `BombItems` / `ToolItems`）；右键用 `@Mod.EventBusSubscriber` + `PlayerInteractEvent.RightClickBlock`。

| 我们的模块 | 可借鉴点 | 优先级 |
| --- | --- | --- |
| **新建 `keyaccess/` 模块**（或并入 `container/`） | 整套「受管门 = 坐标表」思路：`DoorSavedData extends SavedData` 存 `Map<BlockPos, DoorEntry>`，每 `ServerLevel` 一份（照 `LootLinkData.get(level)` 的 `computeIfAbsent` + 失败返回内存对象的写法） | **P0** |
| `keyaccess/` 门状态机 | `DoorEntry` 字段直接照 `DoorData` 缩：`Set<String> keyIds`、`BlockPos safePos`、`ResourceKey<Level> dim`；**不存开/关状态**（与 WarZ 一致，靠启动复位） | **P0** |
| `keyaccess/` 重锁调度 | `RelockTracker` 的「取最早 deadline」原样移植（4 行核心逻辑），用 `ServerTickEvent` 或 `LevelTickEvent` 每 10 tick 扫一次，替代 `runTaskTimer` | **P0** |
| `keyaccess/` 临时解锁 | `temporary-unlock-time`（默认 60s）+ `tempUnlockUntil: Map<BlockPos, Long>`，ActionBar 提示改 `player.displayClientMessage(Component, true)` | **P1** |
| `keyaccess/` 自动关门 | 「关门之前扫 1.5 格内玩家，有人就续 2 秒」直接照抄（`DoorListener.java:239-264`），改成 `level.getEntitiesOfClass(Player.class, new AABB(...))` | **P1** |
| **物品层**（新增 `KeyItems`） | 一次性卡「整组只消耗 1 个」的判定（`amount > 1 → shrink(1)`）；耐久卡的 `max(1, round(1.0 * multiplier))` 世界倍率 | **P0** |
| **物品层 NBT 键名** | 用本项目前缀：`deltanexus.keycard.id`、`deltanexus.keycard.uses`（现有约定见 `GridTags.PREFIX = "deltanexus."`、`BallisticArmorNbt.ARMOR_TIER_TAG = "dn.ArmorTier"`）；**不写 lore**，卡面剩余次数由客户端 `ItemTooltipEvent` 渲染（`AGENTS.md` §3-9） | **P0** |
| **钥匙包** | 两条路：(a) 完整移植 → `AbstractContainerMenu` + 新 `MenuType` + 客户端 `Screen`（照 `LootContainerMenu` 先例，成本高）；(b) **简化**：不做容器，做「钥匙串」NBT 列表 `deltanexus.keyring`（`ListTag`）+ 单独的只读列表界面。建议先做 (b) | **P1** |
| **死亡规则** | `drop-key-case` / `drop-key-case-contents` 的语义照抄（默认**不掉**、可配成内容散落），但实现必须换成 `LivingDeathEvent` + `PlayerEvent.Clone`（本项目已有 `CapabilityAttacher.onPlayerDeath` / `onPlayerClone` 先例）；**不能**照 WarZ 的纯内存 `itemsToRestore`（崩服即丢）——应把「待归还物品」也写进玩家 Capability | **P1** |
| **世界开关** | 新增 `WorldFeature.KEYACCESS`（枚举追加在**末尾**，因为 `WorldFeature` 枚举序 = 网络位图位序，`AGENTS.md` §10 W16 明确禁止重排）；`WorldRuleService.enabled(level, WorldFeature.KEYACCESS)` 作为总开关 | **P0** |
| **配置** | `config/deltanexus/keyaccess.json`（走 `JsonConfigWriter` + 回读校验）：`lock_mode`（`TIMED`/`WORLD_EMPTY`/`BOTH`）、`auto_close_delay`、`temporary_unlock_time`、`durability_multiplier`（按维度）、`drop_key_case` | **P1** |
| **权限** | 没有 Bukkit 权限节点。照本项目惯例：管理操作走 `requires(s -> s.hasPermission(2))`（`/dn key` 子命令），玩家功能走世界规则开关 | **P1** |
| **不做的部分** | MySQL / HikariCP / `CompletableFuture` 异步 / `InventoryHolder` / `XSeries` / `CustomModelData` 变体 / 反射 data value / `RelockTracker` 之外的定时器 —— **全部不移植** | — |

**一句话结论**：WarZKeyAccess 值得抄的是**四套状态机**（临时解锁窗口、取最早 deadline 的重锁、关门前的防夹人续期、启动强制复位），以及**三个产品决策**（一次性卡整组只消耗 1、锁定槽不吞卡、死亡不掉钥匙包）。必须换掉的是**全部 Bukkit 基础设施**（GUI 容器、MySQL、XSeries 跨版本、`InventoryHolder`）——这些在 Forge 1.20.1 上都有本项目现成的替代物（`AbstractContainerMenu`、`SavedData`、`ItemTooltipEvent`、`DeferredRegister`）。

## 11. 关键源码位置

全部路径前缀 `online/warz/warzkeyaccess/`（反编译根 `.lib/_extract/_src/keyaccess/`）。

**主类 / 枚举 / 值对象**
- `WarZKeyAccess.java:38-68` `onEnable` 初始化顺序；`:86-95` `onDisable`（关所有受管门 + 关连接池）
- `key/KeyType.java:6-11` 5 个枚举值（含中文 displayName）；`key/KeyData.java:14-28` 字段与构造器
- `key/KeyManager.java:44-71` `loadKeys`；`:110-151` `getKeyItem`（`:146` 写 `WarZKeyId`、`:148` 写 `WarZKeyUses`）
- `key/KeyManager.java:153-185` `getKeyUses`；`:191-210` `getKeyId`；`:216-239` `setKeyUses`；`:245-269` `updateKeyLore`

**门的抽象与两代实现**
- `door/DoorController.java`（20 行，4 个方法）
- `door/LegacyDoorController.java:24-26` 旧数据值 bit3 找下半块；`:41` `data ^ 4` 翻 bit2；`:85-87` `isControllableType`；`:89-97` 反射 `getData`/`setData`
- `door/ModernDoorController.java:28-33` `Bisected.Half.TOP` 找下半块；`:42` `Openable.setOpen`；`:59` `Openable.isOpen`

**门的数据与调度**
- `door/DoorData.java:14-17` 4 个字段；`:50-53` `@Deprecated getKeyId()`
- `door/DoorManager.java:64-74` 9 个索引（含 2 个死字段）；`:78` 版本探测 `XMaterial.supports(13)`
- `door/DoorManager.java:85-108` `startWorldEmptyTask`（每 2 秒）；`:110-147` `startCountdownTask`（每 0.5 秒，`:136` 半径默认 10）
- `door/DoorManager.java:153-190` `loadDoors(boolean)`；`:208-241` `addKeyToDoor`/`removeKeyFromDoor`/`removeDoor`
- `door/DoorManager.java:260-266` 临时解锁读写；`:268-274` `setLastOpenerLocation`（每次开门 `saveDoors()`）
- `door/DoorManager.java:276-319` 超时踢人（`:295` 单参 `Lang.get("door-timeout-kick")`，lang.yml 无此键 → 显示裸键名；`:316` 双参版有中文兜底）；`:340-343` `registerWorldEmptyDoor`
- `door/DoorManager.java:377-406` `onChunkLoad` 复位；`:369-374` `onWorldLoad`；`:408-420` `closeLoadedDoors`；`:450-487` `recoverLoadedDoorStates`/`closeDoorIfOpen`
- `door/DoorManager.java:505-520` `writeDoor`（`doors.yml` 的全部键）；`door/RelockTracker.java:18-28` 「取最早 deadline」+ `isReady`

**开门主流程**
- `door/DoorListener.java:60` 第二处版本探测；`:72-156` `onInteract`（5 个分支）
- `door/DoorListener.java:90-108` 潜行绑定（`:92` 硬编码英文提示）；`:114-125` 临时解锁期任何人可开
- `door/DoorListener.java:158-172` `checkVirtualKeys` 递归；`:174-206` `performDoorOpen`
- `door/DoorListener.java:220-237` `toggleDoor`（按 `lock-mode` 挂重锁）；`:239-264` `scheduleAutoClose`（`:253` 递归续 2 秒）
- `door/DoorListener.java:266-296` `handleKeyUse`（`:271` SINGLE、`:278` DURABLE、`:280` 世界倍率）

**钥匙包**
- `keycase/KeyCaseManager.java:46-47` 两个 NBT 标记常量；`:101-128` `openKeyCase`（size 归一到 9 的倍数、上限 54）
- `keycase/KeyCaseManager.java:183-201` `persistVirtualPageContents`（`pageSize = 45`）；`:203-219` `sanitizeVirtualContents`
- `keycase/KeyCaseManager.java:237-302` 实体包消耗（`:284-288` PERMANENT 不消耗）；`:304-372` 虚拟包消耗（固定 -1，无倍率）
- `keycase/KeyCaseManager.java:374-412` `openVirtualKeyCase`（`:381-385` 权限扫描）；`:414-468` `openVirtualKeyCasePage`（`:45` 上一页 / `:53` 下一页 / `:49` 信息 BOOK）
- `keycase/KeyCaseHolder.java:17-22` 字段；`:36-38` `getInventory()` 返回 null
- `keycase/KeyCaseListener.java:53-70` 右键开包；`:72-107` 关包时回写（实体包按 `equals` 找槽）；`:109-174` 点击校验（`:119-122` 锁定槽、`:142-146` 禁止套娃）；`:176-194` 拖拽校验
- `keycase/KeyCaseDeathListener.java:31` `itemsToRestore`（纯内存）；`:42` `drop-key-case` **代码默认 true**；`:37-79` `onDeath`/`onRespawn`

**GUI / 命令 / 数据库**
- `gui/MenuGUI.java:39-66` 主菜单（`:42-44` 标题 32 字符截断）；`gui/KeyListGUI.java:42-98` 钥匙列表（无分页）；`gui/DoorListGUI.java:46-107` 门列表（`:104` NBT `WarZDoorLoc`）
- `gui/GUIListener.java:44+` 点击分流（`:55`/`:61`/`:79`/`:112`/`:117` 五处权限判断）
- `command/KeyCommand.java:54` 每次命令打日志；`:72-272` 9 个子命令（`unbind`/`give`/`save`/`menu`/`case`/`keyring`/`reload`/`create`/`help`）；`:298-341` Tab 补全（`:326` 只给 `SINGLE, DURABLE`）
- `database/DatabaseManager.java:35-54` 构造器（MySQL / YAML 分支）；`:59` JDBC URL（`useSSL=false&autoReconnect=true&characterEncoding=UTF-8`）
- `database/DatabaseManager.java:87` **建表 SQL**；`:103-105` `isEnabled()` 恒 true；`:107-135` `saveKeyCase`（`:110` upsert）；`:137-179` `loadKeyCase`/`loadKeyCaseData`
