# PhatLoots-modern 1.5.4 分析（参考库）

> 一句话定位：Bukkit/Paper 的「随机战利品宝箱」插件——把一张 YAML 掉落表绑到方块坐标上，按概率/权重 roll 出物品、钱、经验、命令，配冷却重置、条件判定、逐格搜刮动画和内置网页编辑器。

## 0. 事实卡

| 项 | 内容 |
| --- | --- |
| 原始 jar | `.lib/PhatLoots-modern-1.5.4.jar` |
| 解包配置 | `.lib/_extract/PhatLoots-modern-1.5.4/`（`config.yml` 380 行、`LootTables/SampleLoot.yml` 1019 行、`lores.yml` 150 行、`tiers.yml` 167 行、`enchantments.yml` 240 行、`plugin.yml` 73 行） |
| 反编译源码 | `.lib/_extract/_src/phatloots/com/codisimus/plugins/phatloots/`（CFR 0.152，100 个 .java，约 18300 行） |
| 平台 · 版本 | Bukkit/Spigot/Paper，`api-version: '1.13'`，`load: POSTWORLD`（`plugin.yml:7-8`） |
| 自研类数 · 总行数 | 100 个类 / 约 18300 行；最大单文件 `commands/CommandHandler.java` 1241 行、`PhatLoot.java` 1075 行、`commands/LootCommand.java` 919 行 |
| 依赖方式 | 纯软依赖：`softdepend: [Vault, MythicDrops, WorldGuard, Votifier, Multiverse-Core, PlaceholderAPI, WorldEdit, Citizens, BattleArena, ItemsAdder, CraftEngine]`（`plugin.yml:3-5`），**无 harddepend** |
| 许可 | 上游 PhatLoots 为 MIT（`PhatLoots.java:1-7` 版权头保留 Codisimus 2012-2014），modern 重制版沿用 |

## 1. 它解决什么问题（设计意图）

要解决的是「运维不想写代码、但想要一套可长期运营的随机宝箱」：

- **掉落表 = 数据，不是代码**。一张表就是一个 YAML 文件（`LootTables/<表名>.yml`），表名 = 文件名，`PhatLoots.load()` 扫目录即加载（`PhatLoots.java:462-506`）。
- **表与容器解耦**。`PhatLoot` 只描述"roll 什么"，`PhatLootChest` 只描述"哪个坐标"，二者用 `Chests/<表名>.txt` 一行一个坐标做多对多关联（`PhatLoot.java:928-972`）。同一张表可以挂到几百个箱子上，改一次表全服生效。
- **概率要"运营友好"**。既要能写「这条 25% 出」，也要能写「这个池子里抽 3 次，钻石剑权重 1、木剑权重 50」，还要能被「抢夺附魔 / VIP 权限 / 周末活动」实时放大——于是有了 `probability` 双语义 + `LootRollContext` 倍率层。
- **重复领取要可控**。冷却既能是「每人各自等 N 小时」，也能是「全服共用，先到先得」（`Global`）。
- **开箱要有手感**。`LootSearchAnimation` 把箱子内容先全部替换成"搜索中"占位物品，再一格一格揭示，每格带延迟与音效。
- **运营要能改**。内置 `WebEditorManager` 起一个 JDK 自带 HTTP 服务，浏览器里可视化编辑掉落树、批量调概率、导入导出剪贴板、回滚备份。

## 2. 架构分层

| 包 | 职责 |
| --- | --- |
| 根包 | 主类 `PhatLoots`（生命周期/事件注册/表加载）、`PhatLoot`（表 + 冷却 + 全流程）、`PhatLootChest`（容器/方块/重生）、`PhatLootsConfig`（config.yml 静态字段）、`PhatLootsAPI`（对外门面）、`BoostManager`（倍率）、`PreparedLootManager`（预 roll 会话）、`WebEditorManager`（HTTP 编辑器）、`CompatibilityManager`（备份/回滚）、`ChestAnimations`/`LootSearchAnimation`/`LootEffects`/`SearchSettings`/`ForgettableInventory`/`EditorMeta` |
| `loot/` | 掉落树节点：抽象 `Loot` + 9 个实现（`Item`/`Money`/`Experience`/`CommandLoot`/`Message`/`Gem`/`MythicDropsItem`/`MythicMobsItem`/`UnidentifiedItem`）+ `LootCollection`（集合）+ `LootBundle`（结果桶）+ `LootRollContext`（倍率上下文）+ `LootMetadataUtil`（搜刮 PDC） |
| `commands/` | 自研注解命令框架 `CommandHandler` + `@CodCommand`、`CommandInjector`（反射注册 PluginCommand）、`LootCommand`/`ManageLootCommand`/`ManageMoneyLootCommand`/`ManageMythicDropsLootCommand`/`ManageMythicMobsLootCommand`/`VariableLootCommand` |
| `conditions/` | `LootCondition` 抽象 + 9 种（Biome/Time/Weather/Health/Experience/Item/Permission/Region/PlaceholderData） |
| `events/` | 17 个 Bukkit 事件，全部继承 `PhatLootsEvent`（`implements Cancellable`，`events/PhatLootsEvent.java:13-25`） |
| `gui/` | `InventoryListener`（571 行，编辑 GUI 主交互）、`InventoryConditionListener`（条件菜单）、`Button`（抽象按钮）、`Tool`（编辑器工具物品） |
| `hook/` | `PluginHookManager` + battlearena/craftengine/itemsadder/placeholder/worldguard 各 manager |
| `listeners/` | 11 个监听器：PhatLoots/BlockLoot/Citizens/Dispenser/Fishing/LootBag/LootingBonus/MobDeath/Mob/MobSpawn/Vote |
| `util/` | `PhatLootsUtil`（随机/双箱/权限/时间格式化）、`TimeDurationUtil`（重置时间解析）、`LootSearchAnimation`、`SimpleJson`（自研 JSON）、`StructuredConfigCodec`（`==` 标签树 ↔ JSON）、`ConfigValueUtil`、`InteractionInputs` |

一条主调用链（玩家右键箱子）：

```
PlayerInteractEvent → listeners/PhatLootsListener.java:61 onPlayerInteract
  → PhatLootsAPI.loot(block, player, autoSpill)            (PhatLootsAPI.java:78)
    → PhatLoots.getPhatLoots(block, player)                 (自动链接优先，PhatLoots.java:544)
    → PhatLootChest.getChest(block)                         (坐标归一化，PhatLootChest.java:122)
    → PhatLoot.rollForChestLoot(...)                        (PhatLoot.java:281)
      → getTimeRemaining → PrePlayerLootEvent → LootConditionCheckEvent
      → BoostManager.resolveMultiplier → LootRollContext
      → rollForLoot(...) → PlayerLootEvent
      → 结算钱/经验/命令/消息/物品 → setTime
    → ChestOpenEvent
```

## 3. 数据结构（配置 + 内存模型）

### 3.1 `PhatLoot` 字段全表（`PhatLoot.java:123-139`）

| 字段 | 类型 | 默认 | YAML 键 | 语义 |
| --- | --- | --- | --- | --- |
| `name` | `String` | 构造入参 | `Name` | 表名，必须与文件名一致（`load()` 发现不符会改名） |
| `lootList` | `List<Loot>` | 空 | `LootList` | 顶层节点列表（集合 / 叶子混排） |
| `lootConditions` | `List<LootCondition>` | `getDefaultConditions()` | `LootConditions` | 条件列表；加载时与默认条件合并（同名覆盖） |
| `days/hours/minutes/seconds` | `int` | `Defaults.ResetTime`（默认 0/0/25/0） | `Reset{Days,Hours,Minutes,Seconds}` | 重置周期；**任一为负 = 永不重置** |
| `global` | `boolean` | `Defaults.GlobalReset=false` | `Global` | true=全服共用冷却（先到先得）；false=每人独立 |
| `round` | `boolean` | `false` | `RoundDownTime` | 冷却时间戳是否向下取整到整分/整时/整日 |
| `autoLoot` | `boolean` | `false` | `AutoLoot` | true=直接进背包，false=打开箱子界面 |
| `breakAndRespawn` | `boolean` | `false` | `BreakAndRespawn` | 搜刮完（箱内清空）后破坏方块并在重置时间后重生 |
| `searchSettings` | `SearchSettings` | null | `SearchSettings` | 表级默认揭示时长（`DefaultRevealTicks`） |
| `effects` | `LootEffects` | null | `Effects` | 表级默认揭示音效（`RevealSound`） |
| `editorMeta` | `EditorMeta` | null | `EditorMeta` | Web 编辑器元数据（`Notes`/`LastEditedBy`/`LastEditedAt`） |
| `unknownExtendedSettings` | `Map<String,Object>` | 空 | 任意未知键 | **前向兼容**：未知键原样保留、原样写回 |
| `chests` | `Set<PhatLootChest>` | 空 | 不在 yml，在 `Chests/<表名>.txt` | 绑定的容器坐标 |
| `lootTimes` | `Properties` | 空 | 不在 yml，在 `LootTimes/<表名>.properties` | 已掠夺记录（key→毫秒时间戳） |

`serialize()` 写盘键序固定（`PhatLoot.java:991-1019`）：`Name`、`Reset{Days,Hours,Minutes,Seconds}`、`Global`、`RoundDownTime`、`AutoLoot`、`BreakAndRespawn`、`LootList`、`LootConditions`，再按非空写 `SearchSettings`/`Effects`/`EditorMeta`，最后 `putIfAbsent` 全部未知键。

> 兼容：反序列化构造器（`PhatLoot.java:1021-1143`）还认旧格式 `Money{Lower,Upper}` → `new Money(lower,upper)`、`Exp{Lower,Upper}` → `new Experience(lower,upper)`，追加进 `lootList`；`LootList` 缺失时打警告 `Your save files are outdated, please use version 3.1-3.2 to update them`。

### 3.2 `SampleLoot.yml` 逐段拆解（`LootTables/SampleLoot.yml`，1019 行）

顶层结构（键序是 Bukkit `YamlConfiguration` 按字母排的，不必照抄顺序）：

```yaml
SampleLoot:                 # ← 表名，必须与文件名一致
  ==: PhatLoot              # ← ConfigurationSerializable 标签，固定写 PhatLoot
  Name: SampleLoot
  AutoLoot: false
  BreakAndRespawn: false
  Global: false
  RoundDownTime: false
  LootConditions: []
  Reset:
    Days: 0
    Hours: 0
    Minutes: 0
    Seconds: 0              # 全 0 = 无冷却，可反复搜刮
  LootList: ...             # ← 真正的掉落树
```

`LootList` 第一项：**两层权重池**（武器）

```yaml
  LootList:
    - ==: LootCollection     # 外层：先抽材质档
      Name: Weapon
      Probability: 100.0     # 这个集合本身 100% 会进入
      LowerNumberOfLoots: 1
      UpperNumberOfLoots: 1  # 抽 1 次（lower==upper）
      LootList:
        - ==: LootCollection
          Name: DiamondWeapon
          Probability: 1.0   # ← 权重 1
          LowerNumberOfLoots: 1
          UpperNumberOfLoots: 1
          LootList:
            - ==: Item
              Probability: 40.0      # ← 内层权重 40
              Tiered: true
              AutoEnchant: true
              GenerateName: true
              ItemStack:
                ==: org.bukkit.inventory.ItemStack
                v: 3463
                type: DIAMOND_SWORD
                meta:
                  ==: ItemMeta
                  meta-type: UNSPECIFIC
                  lore:
                    - '{"extra":[{"text":"<dam>"}],"text":""}'
                    - '{"extra":[{"text":"<holy>"}],"text":""}'
                    - '{"extra":[{"text":"<fire>"}],"text":""}'
                    - '{"extra":[{"text":"<bug>"}],"text":""}'
            - ==: Item
              Probability: 60.0      # ← 内层权重 60（钻石斧）
              ...
        - ==: LootCollection
          Name: IronWeapon
          Probability: 9.0   # ← 权重 9
        - ==: LootCollection
          Name: GoldWeapon
          Probability: 15.0  # ← 权重 15
        - ==: LootCollection
          Name: StoneWeapon
          Probability: 25.0  # ← 权重 25
        - ==: LootCollection
          Name: WoodWeapon
          Probability: 50.0  # ← 权重 50
```

总权重 = 1+9+15+25+50 = 100，所以这里的 `Probability` 恰好也是百分比。**注意：权重之和不必是 100**，`LootCollection` 按总和归一（见 §5.1）。内层剑/斧 40:60。

`LootList` 第二项：**全给 vs 混搭**（护甲）

```yaml
    - ==: LootCollection
      Name: Armor
      Probability: 100.0
      LowerNumberOfLoots: 1
      UpperNumberOfLoots: 1
      LootList:
        - ==: LootCollection
          Name: FullSet
          Probability: 10.0          # 10% 出整套
          LowerNumberOfLoots: 0      # ← 0..0 = 走 isRollForEach 分支：
          UpperNumberOfLoots: 0      #    子项各自 100% 独立判定 = 全部给出
          LootList: [头/胸/腿/靴 四个 100.0 的 Item]
        - ==: LootCollection
          Name: MixedSet
          Probability: 90.0          # 90% 出混搭
          LowerNumberOfLoots: 0
          UpperNumberOfLoots: 0
          LootList:
            - ==: LootCollection     # Helm（0..0，内含 Diamond1.0/Iron9.0/Gold15.0/Chain25.0/Leather50.0）
            - ==: LootCollection     # Plate
            - ==: LootCollection     # Legs
            - ==: LootCollection     # Boots
```

**这是全文件最重要的语义**：`UpperNumberOfLoots: 0` 让集合退化成"容器"，内部每个子项各自按自己概率判定（`LootCollection.java:209-211` `isRollForEach() { return upperNumberOfLoots <= 0; }`）。

`LootList` 末两项：顶层叶子

```yaml
    - ==: Money
      Lower: 0
      Upper: 0
      Probability: 100.0
    - ==: Experience
      Lower: 0
      Upper: 0
      Probability: 100.0
```

→ **写一条"带概率和数量的物品"最小配方**（可直接照抄进我们自己的配置结构）：

```yaml
            - ==: Item
              Probability: 32.0            # 32% 命中
              ItemStack:                   # 直接内联 Bukkit ItemStack
                ==: org.bukkit.inventory.ItemStack
                v: 3463
                type: IRON_INGOT
              BonusAmount: 16              # 在基础 1 上再加 0..16（含两端）
```

`Item` 的序列化键（`loot/Item.java:908-932`）：`Probability`、`ItemStack`、`BonusAmount`、`BonusDurability`、`AutoEnchant`、`GenerateName`、`RandomLore`、`Tiered`，只写非零/true 的项。

### 3.3 其它内存模型

- `LootBundle`（`loot/LootBundle.java`）：`itemList`/`commandList`/`messageList`/`money`/`exp`，纯结果桶；`copy()` 深拷物品（`item.clone()`）但命令/消息只 `addAll`。
- `LootRollContext`（`loot/LootRollContext.java:24-40`）：`player`、`phatLoot`、`sourceType`（null→`"unknown"`；实际取值 `"chest"`/`"command"`/`"animated-command"`/`"mob-drop"`）、`sourceId`、`probabilityMultiplier`（`<=0 → 1.0`）、`annotateSearchMetadata`。
- `PhatLootChest`（`PhatLootChest.java:96-101`）：**只存坐标与方块状态**——`world:String, x,y,z:int, state:BlockState, otherHalfState:BlockState`，物品不落盘（每次打开时现场 roll）。
- `ForgettableInventory`：`static long delay`（= `ForgetInventoryTime*20` tick），`inventories: Map<String,ForgettableInventory>`，每次 `schedule()` 重置一个 `runTaskLater(remove, delay)`——**箱子内容只在内存活 60 秒，超时丢弃未拿走的东西**（`ForgettableInventory.java:32-38`）。
- `PreparedLootSession`：`sessionId/playerId/tableName/sourceType/sourceId/createdAt/lootBundle/summary/claimed`；`EXPIRY_MILLIS = 900000L`（15 分钟，`PreparedLootManager.java:52`）。

## 4. 主流程 / 状态机

### 4.1 一次开箱的完整状态转移（`PhatLoot.java:281-475`）

```
[右键方块]
  → 冷却判定 getTimeRemaining(player, chest)              :290
     ├ 周期全 0        → 返回 0 → 直接放行
     ├ 无记录          → 返回 0 → 直接放行
     ├ 任一分量为负    → 返回 -1 → 永久（走"还剩 -1"提示后 return）
     └ 有记录          → 计算剩余毫秒 → >0 则发提示并 return
        提示分四种：chestTimeRemaining / emptyChestTimeRemaining /
                    dispenserTimeRemaining / commandTimeRemaining
        （箱内全空时用 emptyChestTimeRemaining，:304-310）
  → PrePlayerLootEvent                                    :318-322
     Cancellable；取消 → return（不消耗冷却）
  → LootConditionCheckEvent                               :323-334
     setCancelled(checkConditions == false) → 取消即跳过条件检查
     否则逐条 condition.isEnabled() && condition.checkCondition(player)
     任一不通过 → 发 lootConditionsNotMet → return false
  → BoostManager.resolveMultiplier(player, name)          :335
  → new LootRollContext(player, this, sourceType, sourceId, multiplier, autoLoot==false)
  → rollForLoot(preEvent.getLootingBonus(), rollContext)  :337
  → PlayerLootEvent（Cancellable，可改钱/经验/物品，可要求 shuffle）:338-340
  → 结算：钱（deposit/withdraw）→ 经验（giveExp）→ 命令（execute）
         → 消息（sendMessage）→ 物品（autoLoot 进背包 / 塞箱子界面）
  → lootMessage / lootBroadcast（占位 <phatloot> <name>）
  → setTime(player, chest)                                :231
  → 返回 flagToBreak（是否该破坏重生）
```

`sourceType` 三态（`:336`）：`chest != null` → `"chest"`；`chest == null && forceInventoryLoot` → `"animated-command"`；否则 `"command"`。`forceInventoryLoot = animateCommandLoot && chest == null`（`:285`）。

### 4.2 搜刮动画时序（`util/LootSearchAnimation.java`）

| 步骤 | 位置 | 行为 |
| --- | --- | --- |
| ① 打标记 | `PhatLoot.markSearchLootItem` | 每个待发物品写 PDC `phatloots_is_loot`(BYTE)=1 |
| ② 建实例 | `LootSearchAnimation.java:56-70` | 只把带标记的槽位收进 `validSlots` |
| ③ 铺占位 | `:98-108` `startAnimation()` | 所有 `validSlots` 先填 `searchingItem`（默认 COMPASS，名 `&f&lLoot Search`，`CustomModelData 99999`） |
| ④ 逐格揭示 | `:127-142` `processNextSlot()` | `runTaskLater(revealSlot, calculateNextDelay())`，**一次只揭一格** |
| ⑤ 揭示 | `:144-155` `revealSlot()` | 换回真物品、剥 `phatloots_is_loot` 标记、`revealedSlots[slot]=true`、播音效 |
| ⑥ 音效 | `:174-197` | 优先级：物品 PDC `phatloots_reveal_sound` → 名字颜色码命中 `quality_speeds`/`qualitySounds` → `DefaultSearchSound` |
| ⑦ 取消 | `:242-252` `cancelAnimation()` | 取消 task，并把**剩余未揭槽位一次性全部揭示**（不丢东西） |
| ⑧ 暂停/续 | `:281-285` `resumeAnimation()` | 关箱子只 `pauseAnimation`（取消 task 保进度），重开箱子续上 |

### 4.3 容器破坏 / 重生链（`PhatLootChest.java:208-271`）

```
closeInventory 发现箱内全空 && useBreakAndRepawn
  → breakChest(player, getResetTime(phatLoots))          :426-478 / :208
    → ChestBreakEvent（Cancellable；setRespawnTime(0) = 永久消失）
    → 保存 state / otherHalfState → 两半 setType(AIR)
    → chestsToRespawn.add(this)
    → respawnTime>0 则 runTaskLater(respawn(INITIAL), respawnTime)
  → respawn(reason)                                       :234
    → ChestRespawnEvent（Cancellable；getRespawnTime()>0 → 再 runTaskLater(DELAYED)）
    → state.update(true) 恢复方块（Skull 特判重建）
```

`getResetTime(Collection<PhatLoot>)`（`:484-494`）：只考虑 `breakAndRespawn==true` 的表；**非 `global` 的表直接 break（不参与）**；取所有剩余时间里的最小正值；最后 **`time / 50L`**（毫秒 → tick）。

`RespawnReason` 枚举（`events/ChestRespawnEvent.java:51-56`）：`INITIAL` / `DELAYED` / `PLUGIN_DISABLED` / `OTHER`。关服时 `onDisable()` 会把 `chestsToRespawn` 全部以 `PLUGIN_DISABLED` 重生（`PhatLoots.java:131-159`），保证不丢方块。

## 5. 关键算法

### 5.1 概率 vs 权重：两套语义，靠 `upperNumberOfLoots` 切换

**顶层是"独立概率"，集合内是"权重池"**。这是全文最容易被误读的地方，源码分三层：

**第一层：顶层遍历各自独立判定**（`PhatLoot.java:729-738`）

```java
public LootBundle rollForLoot(LootBundle lootBundle, double lootingBonus, LootRollContext context) {
    for (Loot loot : this.lootList) {
        if (loot.rollForLoot(lootingBonus, context)) {
            loot.getLoot(lootBundle, lootingBonus, context);
        }
    }
    return lootBundle;
}
```

→ 顶层 N 个节点，各按自己 `probability` 掷一次骰子，**互不影响，可以全部命中**。

**第二层：单条命中判定 = `roll(0,100) < min(100, probability * boost + lootingBonus)`**（`loot/Loot.java:59-65`）

```java
public boolean rollForLoot(double lootingBonus, LootRollContext context) {
    double effectiveProbability = this.probability;
    if (context != null) {
        effectiveProbability *= context.getProbabilityMultiplier();   // Boost 乘算
    }
    return Loot.roll() < Math.min(100.0, effectiveProbability += lootingBonus); // 抢夺加算，封顶 100
}
```

`Loot.roll()` = `PhatLootsUtil.rollForDouble(100.0)` = `nextDouble()*100`（`loot/Loot.java:75-77`）。

**第三层：集合内两种模式**（`loot/LootCollection.java:118-154`）

```java
if (this.isRollForEach()) {                                  // upper <= 0
    for (Loot loot : this.lootList) {
        if (loot == null || !loot.rollForLoot(lootingBonus, context)) continue;
        loot.getLoot(lootBundle, lootingBonus, context);     // 各自独立
    }
} else {
    int numberOfLoots = lower == upper ? lower
        : PhatLootsUtil.rollForInt(lower, upper);            // 抽几次
    if (context != null) numberOfLoots += context.getAdditionalCollectionRolls(numberOfLoots);
    if (!this.lootList.isEmpty()) {
        Collections.sort(this.lootList);                     // 按 probability 升序
        LinkedList<Loot> removed = new LinkedList<>();
        for (int numberLooted = 0; numberLooted < numberOfLoots; ++numberLooted) {
            double total = 0.0;
            for (Loot loot : this.lootList) total += loot.probability;   // 权重和
            double roll = PhatLootsUtil.rollForDouble(total) - lootingBonus;
            for (Loot loot : this.lootList) {
                if (!((roll -= loot.getProbability()) <= 0.0)) continue; // 轮盘赌
                loot.getLoot(lootBundle, lootingBonus, context);
                if (allowDuplicates) continue block1;                     // 允许重复 → 再抽
                removed.add(loot);
                this.lootList.remove(loot);                               // 本次内不重复
                continue block1;
            }
        }
        this.lootList.addAll(removed);                                    // 抽完还原
    }
}
```

三个必记结论：

1. **`Probability` 是双语义**：在 `upper>0` 的集合里当**权重**（求和归一，不必是 100）；在顶层或 `upper==0` 的集合里当**百分比**。
2. **抽几条 = `lower..upper`**，`lower==upper` 就固定；`#0`（即 0..0）是"容器模式"。
3. **重复**：`LootCollection.allowDuplicates`（静态，由 config `AllowDuplicateItemsFromCollections` 设）为 false 时，**同一次集合抽取内不重复**，抽完 `addAll(removed)` 还原；为 true 则同一条可以被抽中多次。

`lootingBonus` 在权重模式里是**从 roll 值里减**（`roll = rollForDouble(total) - lootingBonus`），等价于把整体向低端偏移，提高命中率；在百分比模式里是**加到概率上**。两种做法都让抢夺"更肥"，但作用点不同。

### 5.2 Boost 倍率对集合抽取条数的放大（`loot/LootRollContext.java:59-71`）

```java
public int getAdditionalCollectionRolls(int currentRollCount) {
    if (currentRollCount <= 0 || this.probabilityMultiplier <= 1.0) return 0;
    double targetRolls = currentRollCount * this.probabilityMultiplier;
    int roundedDown = (int) Math.floor(targetRolls);
    int guaranteedExtra = Math.max(0, roundedDown - currentRollCount);
    double fractionalExtra = targetRolls - roundedDown;
    if (fractionalExtra > 0.0 && ThreadLocalRandom.current().nextDouble() < fractionalExtra) {
        ++guaranteedExtra;
    }
    return guaranteedExtra;
}
```

→ `multiplier=1.25`、原抽 3 次 → 目标 3.75 → 保证 +0、再 75% 概率 +1。**倍率同时作用于"命中概率"和"抽取条数"**，1.25 倍不是简单的 1.25 倍产出。

`BoostManager.resolveMultiplier`（`BoostManager.java:75-91`）：表不在 `filters.whitelist`/`blacklist` 规则内 → 1.0；否则把每个匹配的**权限档**（`permission-profiles.<name>.{permission, multiplier}`）与已启用的**事件档**（`events.<name>.{enabled, multiplier}`）**相乘**，最后 `Math.max(1.0, ...)`（只放大不缩小）。

### 5.3 抢夺附魔与权限加成怎么进来

| 来源 | 位置 | 机制 |
| --- | --- | --- |
| 原版抢夺附魔 | `PhatLoot.java:562-563` | `lootingBonus = PhatLoot.lootingBonusPerLvl * weapon.getEnchantmentLevel(LOOT_BONUS_MOBS)`，默认 5/级 |
| 权限加成 | `listeners/LootingBonusListener.java` | config `LootBonusPermissions: [10, 20, 0.5]` 里每个数值注册权限 `phatloots.bonus.<数值>`（`PermissionDefault.FALSE`），监听 `PreMobDropLoot` 与 `PrePlayerLoot`，把持有者拥有的所有数值**累加**进 `event.getLootingBonus()` |
| 插件注入 | `events/PreLootEvent.java:12-16` | `getLootingBonus()` / `setLootingBonus(double)` 对外开放，任何插件都能改 |

`config.yml:104` 注释给出算例：「僵尸 50% 掉落 1 个腐肉…用抢夺 IV 的剑杀死…50% + (5% × 4级) = 70%」。

### 5.4 物品生成：自动附魔 / 分层命名 / 伤害标签（`loot/Item.java:259-532`）

- **自动附魔**：按材质分 9 类（ARMOR/SWORD/AXE/BOW/CROSSBOW/FISHING_ROD/PICKAXE/SPADE/HOE），每类固定附魔数组（如 `SWORD_ENCHANTMENTS = DAMAGE_ALL, DAMAGE_UNDEAD, DAMAGE_ARTHROPODS, KNOCKBACK, FIRE_ASPECT, LOOT_BONUS_MOBS, DURABILITY, MENDING`，`loot/Item.java:73`）；对每个附魔读 `enchantments.yml` 的 `"<TYPE>.<enchantName>.<level>"`，**按等级顺序累加百分比直到超过 `roll`（0–100），累加次数即等级**（`:302-311`）。
- **数量**：`BonusAmount` 语义是"在基础 amount 上再加 `rollForInt(amountBonus)`"（含两端 0..bonus）；`BonusDurability` 同理作用于耐久。
- **分层命名（Tiered）**：`tier = tiers.yml BaseValues.<MATERIAL>` + Σ `EnchantmentValues.<enchant>.<level>`，再从 `TIERS` 段里由高到低找到第一个 `tier <= 阈值` 的段，取其 `Prefix`/`Suffix`（`:696-717`）。`tiers.yml` 段值：`200 §5(Legendary) / 150 §4(Mythic) / 100 §2(Epic) / 80 §1(Ultra Rare) / 65 §9(Super Rare) / 50 §3(Very Rare) / 30 §b(Rare) / 20 §f(Uncommon) / 5 §7(Common) / 0 §8(Poor)`；`BaseValues`：`NETHERITE_* 40 / DIAMOND_* 30 / IRON_* 20 / GOLDEN_* 20 / STONE_SWORD 10 / CHAINMAIL_* 10 / WOODEN_* 0 / LEATHER_* 0 / BOW 20 / OTHER 0`；`EnchantmentValues` 每级 +5（`DAMAGE_ALL 1:5 2:10 3:15 4:20 5:25`）。`tier > MinimumTierNotification`（默认 100）时打日志 `[Tier N] has been generated`。
- **描述生成（lores.yml）**：`lores.yml` 是 `<TYPE>.<附魔名>.<等级> → 中文前缀`（`ARMOR.PROTECTION_ENVIRONMENTAL.1: 公牛之`、`.2: 大猩猩之`…），拼成"公牛之钻石胸甲"。
- **伤害标签**：`UseDamageTags: true` 时把 lore 占位 `<dam>/<holy>/<bug>/<fire>/<thorns>/<def>/<firedef>/<rangedef>/<blastdef>/<falldef>` 替换为实际数值（EPF 公式，如 `<def>`：`epf = floor((6+lvl²)*0.75/3)`，`:385`；fire `*1.25`；ranged/blast `*1.5`；fall `*2.5`），无对应附魔则删掉该行。

### 5.5 随机数原语（`util/PhatLootsUtil.java:59-73`）

```java
rollForInt(upper)        = nextInt(upper + 1)                    // 0..upper 含两端
rollForInt(lower, upper) = nextInt(upper + 1 - lower) + lower
rollForDouble(upper)     = nextDouble() * upper                   // [0, upper)
```

`rollForDouble(lower, upper)` 反编译显示实际返回 **int** 并自动拓宽（`:71-73`），是潜在精度问题（推测原意为 double 区间）。

## 6. 界面 / 交互

| 交互 | 位置 | 行为 |
| --- | --- | --- |
| 右键箱子 | `listeners/PhatLootsListener.java:61-91` | 只处理 `EquipmentSlot.HAND`；右键方块直接开；左键只在 DISPENSER 或 `AutoBreakOnPunch` 时开（后者带 `autoSpill=true`） |
| 箱子 GUI 标题 | `PhatLootsConfig` `ChestName: '&6<name>'` | `<name>` = 表名（下划线替换为空格） |
| 关箱子 | `PhatLootsListener.java:93-109` | `closeInventory` → `LootSearchAnimation.pauseAnimation` → 移除缓存 |
| 搜刮中禁止拿取 | `PhatLootsListener.java:142-197` | 物品或光标带 PDC `loot_search_item` → 取消；动画进行中且 `!isSlotRevealed` → 取消 + `§c该物品尚未搜刮到，无法操作！`（click 与 drag 都判） |
| 开箱音效 | `PhatLootChest.java:376-424` | `BlockOpenSounds.<MATERIAL>` → `DefaultOpenSound`；原版箱子且是 vanilla 音效时不重复播（交给原版）；`global` 时只有 `inv.getViewers().size()<=1` 才全服广播 |
| 箱盖动画 | `ChestAnimations.java` | `state instanceof Chest` 才 `chest.open()/close()` |
| 陷阱箱红石 | `PhatLootChest.java:496-642` | `findRedstone` 收 4 水平向 + 下方；`trigger` 处理 TNT（`setFuseTicks(80)`）/Dispenser/Dropper/Powerable/AnaloguePowerable/Lamp/Torch/Piston |
| 编辑 GUI | `gui/InventoryListener.java:464 viewPhatLoot` | 玩家 `/loot gui <表名>` 打开编辑界面；`viewCollection` 进子集合、`up` 返回、分页 `refreshPage` |
| 条件菜单 | `gui/InventoryConditionListener.java` | 每种条件的 `handleClick` 约定：右键切换启用、左键循环选项、SHIFT+左键输入、SHIFT+右键减值 |
| 聊天输入 | `util/InteractionInputs.java:58-77` | `ChatInput` 监听 `AsyncPlayerChatEvent` 收一行文本回调 |

搜刮动画的"手感参数"全在 `config.yml:322-350`：

```yaml
LootSearchItem:
  material: 'COMPASS'
  name: '&f&lLoot Search'
  CustomModelData: 99999
  lore: ['&7正在搜索战利品...']
SearchBaseTime: 20.0            # 基础时间（tick）
enable_quality_based_speed: true
default_search_speed: 1.0       # 未匹配颜色时的"时间倍数"
quality_speeds:                 # 颜色码 → 时间倍数（越大越慢）
  "&f": 1.0
  "&b": 4.0
  "&5": 6.0
  "&e": 8.0
  "&4": 10.0
```

`calculateNextDelay()`（`LootSearchAnimation.java:199-217`）：`finalDelay = SearchBaseTime * qualityMultiplier / speedMultiplier`，`Math.max(1, Math.round(...))`。玩家加速来自权限 **`phatloots.search.speed.<0-100>`**：从 100 递减找第一个拥有的，返回 `1.0 + i/100.0`（`:234-240`），即最高 +100%。

> 语义坑：`quality_speeds` 名为"速度"实为**时间倍数**——`&4` 高品质要 10 倍时间，`&f` 1 倍。

## 7. 扩展与联动

### 7.1 事件 API（17 个，全部 Cancellable）

层级：`PhatLootsEvent`（抽象，`implements Cancellable`，`events/PhatLootsEvent.java:13-25`）→ `LootEvent`（带 `LootBundle`，可 `setMoney/setExp`）/ `PreLootEvent`（带 `getLootingBonus/setLootingBonus`）/ `PhatLootChestEvent`（带 `PhatLootChest`）。

| 事件 | 位置 | 可改什么 |
| --- | --- | --- |
| `PrePlayerLootEvent` | `events/PrePlayerLootEvent.java:16` | `setCancelled` 中止本次（不消耗冷却）；`setLootingBonus` 改抢夺加成 |
| `LootConditionCheckEvent` | `events/LootConditionCheckEvent.java:17` | **`setCancelled(true)` 表示"跳过全部条件检查"**（不是"禁止掠夺"）；`setLootConditions` 可整表替换条件 |
| `PlayerLootEvent` | `events/PlayerLootEvent.java:17` | `setCancelled` 中止结算；`getLootBundle` 改钱/经验/物品/消息；`setShuffleLoot` 要求洗牌 |
| `PreMobDropLootEvent` / `MobDropLootEvent` | `events/PreMobDropLootEvent.java:16` / `MobDropLootEvent.java:18` | 同上，作用于生物掉落 |
| `ChestBreakEvent` | `events/ChestBreakEvent.java:15` | `setCancelled` 阻止破坏；`setRespawnTime(0)` = 永久消失 |
| `ChestRespawnEvent` | `events/ChestRespawnEvent.java:15` | `setRespawnTime` 延迟重生；`setRespawnLocation(Block)` 换位置；`getReason()` 四态 |
| `ChestOpenEvent` | `events/ChestOpenEvent.java:17` | 取消则 `player.closeInventory()`（`PhatLootsAPI.java:78-112`） |
| `PreMobEquipEvent` / `MobEquipEvent` | 同名文件 | 生物装备生成前后 |

> `LootConditionCheckEvent` 的 Cancellable 语义很反直觉：`PhatLoot.java:323-326` 里是 `conditionEvent.setCancelled(checkConditions == false)`，然后 `if (!conditionEvent.isCancelled()) { 逐条检查 }`。所以**默认 cancel = 跳过检查**，插件"取消"它反而让条件生效。

### 7.2 命令与权限（`commands/` + `plugin.yml`）

命令框架是自研注解：`@CommandHandler.CodCommand(command=..., subcommand=..., weight=..., aliases=..., usage=..., permission=..., minArgs=..., maxArgs=...)`（`commands/CommandHandler.java:1240-1258`），方法按 `weight` 升序排、反射分发、按**参数类型名**决定 Tab 补全（`ParameterType` 枚举含 `PHATLOOT`/`MATERIAL`/`PLAYER`/`WORLD` 等，`:1260-1280`）。`plugin.yml` 里**没有 `commands:` 段**——命令由 `commands/CommandInjector.java:25-37` 反射构造 `PluginCommand` 后 `Bukkit.getCommandMap().register("loot","phatloots",cmd)` 注入。

`/loot` 全部子命令（权重 → 位置）：

| 子命令 | 权限 | 位置 |
| --- | --- | --- |
| `make <新表名>`（别名 `create`） | `phatloots.make` | `LootCommand.java:74` |
| `delete <表名>` | `phatloots.delete` | `:86` |
| `rename <表名> <旧集合> <新名>`（改集合名，不是表名） | `phatloots.make` | `:94` |
| `link hand <Name>` / `link <Name>` | `phatloots.link` | `:110` / `:123` |
| `spill <表> <x> <y> <z> <世界>` | `phatloots.spill` | `:150` |
| `unlink hand <Name>` / `unlink [Name]` / `unlink` | `phatloots.unlink` | `:178` / `:215` / `:224` |
| `time <表> <天> <时> <分> <秒>` / `time <表> <简写>` / `time <表>` | `phatloots.time` | `:232` / `:272` / `:239` |
| `global <表> <true\|false>` | `phatloots.global` | `:341` |
| `autoloot` / `break` / `round <表> <bool>` | `phatloots.autoloot` / `.break` / `.round` | `:363` / `:384` / `:410` |
| `money <表> <金额\|最小 最大\|最小-最大>` | `phatloots.money` | `:431` |
| `cost <表> ...`（开启费用，**内部以负金钱实现**） | `phatloots.cost` | `:492` |
| `exp <表> ...` | `phatloots.exp` | `:553` |
| `list` | `phatloots.list` | `:671` |
| `gui\|edit\|info <表>` | `phatloots.info` | `:686` |
| `aniget <表> [Title]` / `anigive <Player> <表>` | `phatloots.commandloot` / `.give` | `:730` / `:743` |
| `give all <表>` / `give <Player> <表>` / `give <World> <表>` | `phatloots.give` | `:758` / `:777` / `:792` |
| `reset`（准星箱子）/ `reset <表>` / `reset all` | `phatloots.reset` | `:811` / `:827` / `:834` |
| `clean` / `clean <表>` / `clean all` | `phatloots.clean` | `:848` / `:864` / `:871` |
| `reload\|rl` | `phatloots.reload` | `:885` |
| `editor\|web`（打印网页编辑器 URL） | `phatloots.reload` | `:891` |
| `compat report` / `compat backup-list` / `compat rollback <Backup>` | `phatloots.reload` | `:921` / `:944` / `:955` |
| `save <Name>` / `saveall` | `phatloots.save` / `.save.all` | `:984` / `:991` |
| `add hand\|coll\|exp\|cmd\|msg\|money\|md\|?\|gem\|mm` / `remove ...` | `phatloots.manage`（部分误写 `phatloots.exp`） | `ManageLootCommand.java:29-96` |
| `&variable <Name>`（把表变成虚拟宝箱命令） | `phatloots.commandloot` | `VariableLootCommand.java:13-16` |

**参数 DSL**（`ManageLootCommand.java:29` 的 usage 原文）：

```
p<表名>      目标表（省略则作用于准星方块链接的所有表）
%<概率>      默认 100，可写 %0.1
c<集合名>    目标集合
#<数量>      固定数量，或 #1-64 区间；#0 = 集合内每条各自独立判定
d<数据>      物品数据/耐久
t            按 tiers.yml 分层命名
l            按 lores.yml 生成描述
e<附魔>      eauto 或 earrow_fire(2)
```

示例：`/loot add hand #1-16 %32`、`/loot add diamond_sword efire_aspect(2) edamage_all %75 cWeapon`、`/loot add coll Weapon %25`、`/loot add cmd %50 /broadcast &6<player>&r 找到了宝藏！`、`/loot add exp #20-80 %25`。

权限节点共 24 个独立 + 1 个聚合（`plugin.yml:11-73`）：`phatloots.loot.*`、`moneyfrommobs`、`commandloot`、`reload`、`reset`、`clean`、`list`、`info`、`give`、`admin`、`make`、`delete`、`link`、`unlink`、`manage`、`time`、`global`、`autoloot`、`break`、`round`、`cost`、`money`、`exp`，聚合 `phatloots.create` 含 13 个 children（make/delete/link/unlink/manage/time/global/autoloot/break/round/cost/money/exp）。另有两个运行时动态权限：`phatloots.search.speed.<0-100>`、`phatloots.bonus.<数值>`。

### 7.3 兼容层（`CompatibilityManager` + `hook/`）

| 模块 | 提供什么 | 降级方式 |
| --- | --- | --- |
| `hook/WorldGuardManager.java:42-61` | `isRegionLootableIfOwnerOrMembers(Block)`：区域有玩家/组 owner 或 member 时拒绝开箱（4 个 `CancelOpenIfRegionHas*` 开关） | 插件不存在 → 构造时 `getPlugin("WorldGuard")==null` 直接不挂钩，调用返回放行 |
| `hook/ItemsAdderManager.java` | `CustomBlock.byAlreadyPlaced(block).getNamespacedID()` / `CustomFurniture.byAlreadySpawned(...)`，让自定义方块也能绑表 | `itemsAdderSupport=false` 时不实例化 |
| `hook/CraftEngineManager.java`（85 行，**全反射**） | 自定义方块 / 家具 id（`block.getBoundingBox().expand(0.25)` 内找实体） | `Class.forName` 失败 → `PhatLoots.logger.warning("CraftEngine hook could not be initialized, support has been turned off.")` 并置 false（`PluginHookManager.java`） |
| `hook/PlaceholderManager.java` + `PAPIPlaceholderHandler` | `getReplacementString(player, string)` 链式替换 | 插件不存在 → `placeholderHandlers` 空，`isPlaceholderPluginPresent()` false |
| `hook/battlearena/` | `GiveLootBagAction`（给战利品袋）、`ResetLootTablesAction`（重置表）两个竞技场动作 | 插件不存在则不注册 |
| MythicDrops / MythicMobs | 探测靠 `Class.forName`（`PhatLoots.java:161-324`），失败则 `mythicDropsSupport=false`，对应 `add md/mm` 子命令与 `MythicDropsItem`/`MythicMobsItem` 不可用 |
| Vault | `Bukkit.getServicesManager().getRegistration(Economy.class)`（`PhatLoots.java:664-674`）；无 Vault 时钱不发放只提示 | 无 econ → `Money` 的 `registerButton` 不注册，钱结算走"Vault is not enabled"提示 |
| `CompatibilityManager.java` | `createBackup(reason)`、`backupLootTableBeforeWrite(name, reason)`、`listBackups()`、`rollback(backupName)`、`generateReport()`；`isDelayWriteBackEnabled()` 控制"加载后是否立刻回写规范化" | 初始化失败 → `IllegalStateException` → 主类直接 `disablePlugin` |

### 7.4 Web 编辑器（`WebEditorManager.java`，777 行）

- **内置 HTTP 服务**：JDK 自带 `com.sun.net.httpserver.HttpServer`（`:20`），`Executors.newCachedThreadPool()`。
- 配置文件 `<dataFolder>/web-editor.yml`（`:388-408` 首次生成）：`host: 127.0.0.1`、`port: 18080`、`auth-enabled: false`、`token: change-me`、`public-bind: false`。
- 绑定：`bindHost = publicBind ? "0.0.0.0" : host`（`:71-101`），日志 `Web editor listening on http://<host>:<port>/`；端口占用只警告不崩。
- 鉴权（`:373-386`）：`auth-enabled=false` 直接放行；否则读 header `X-PhatLoots-Token`，再退 query `token`，不等则 401。
- **10 个 endpoint**：

| 路径 | 方法 | 作用 |
| --- | --- | --- |
| `/` | GET | 返回 jar 内 `web-editor.html`（`:802-814`，`plugin.getResource` 读入并缓存） |
| `/api/capabilities` | GET | `version`/`modern`/`supportsRawYaml`/`supportsClipboardJson`/`supportsRollback`/`supportsBulkProbabilityAdjust` 等能力位 |
| `/api/tables` | GET/POST | GET 无 name → 全表摘要；有 name → **同时返回结构化 JSON 和原始 YAML 原文**；POST `mode=yaml` 走 `validateYamlPayload`（`type` 必须合法 Material、`RevealSound` 必须合法音效）后备份 + `Files.writeString` + 调度 reload |
| `/api/clipboard` | GET/POST | scope=`table`/`loot`/`collection`，支持 `replace` 与 `index` 定位 |
| `/api/probabilities` | POST | `{scope,name,index,multiplier}` → 递归把每条 `probability = clamp(p * multiplier, 0, 100)`，返回 `{adjusted, multiplier}` |
| `/api/backup` | POST | `createBackup("web-editor")` |
| `/api/compat/report`、`/api/compat/backups`、`/api/compat/rollback` | GET/POST | 兼容报告 / 备份列表 / 回滚后 reload |
| `/api/reload` | POST | 调度 `PhatLoots.rl()` |
| `/api/warz-compat` | GET/POST | 读写第三方插件 `WarZLaptop`/`WarZSafeCrack` 的 `phatloots-compat` 段，再用反射调它们的 reload |

- **线程模型**（`:780-800` `runSync(Callable)`）：主线程直接调，否则 `Bukkit.getScheduler().callSyncMethod` + `future.get(15, SECONDS)`——所有 Bukkit API 都在主线程执行。
- `util/SimpleJson.java`（335 行）：自研极简 JSON（`stringify`/`parse`/`parseObject`，转义 `\\ \" \b \f \n \r \t` 与 `\\u%04x`），无第三方依赖。
- `util/StructuredConfigCodec.java`（98 行）：`==` 标签树 ↔ 纯 JSON 互转——`encodeSerializable` 写 `put("==", ConfigurationSerialization.getAlias(clazz))`，`decodeValue` 遇含 `"=="` 的 Map 就 `ConfigurationSerialization.deserializeObject`。**这就是网页能读写 `==: Item` 这种 YAML 标签的关键**。

## 8. 运维与稳定性

**持久化三件套**（每张表三个文件，`PhatLoot.java:895-989`）：

| 文件 | 内容 | 写时机 |
| --- | --- | --- |
| `LootTables/<表名>.yml` | 表定义（`config.set(name, this)`，UTF-8） | `save()`；写前 `backupLootTableBeforeWrite(name,"save")` |
| `LootTimes/<表名>.properties` | 已掠夺记录，`Properties` 键值（毫秒时间戳）；空则不写 | `saveLootTimes()`；`AutoSavePeriod`（默认 1440 分钟）定时；关服 |
| `Chests/<表名>.txt` | 每行一个 `world'x'y'z`；空则删文件 | `saveChests()` |

**已掠夺记录的 key 结构**（`PhatLoot.java:769-776`）：

```java
getKey(player, chest) = chest == null ? user : chest.toString() + "'" + user;
getUser(player)       = (global || player == null) ? "global" : player.getUniqueId().toString();
```

→ **"全局冷却"不是另一个字段，而是把 UUID 换成字符串 `"global"`**。`Chests/<表名>.txt` 与 `getKey` 的 `'` 分隔必须 4 段，否则日志 `Invalid chest data for PhatLoot: <name>`（`:952-972`）。

**重载**（`PhatLoots.java:727-750` `reloadFromDisk`）：saveLootTimes → `preparedLootManager.clearPreparedLoots()` → `phatLoots.clear()` → `reloadConfig()` → `compatibilityManager.reload()` → `boostManager.reload()` → `load()` → `webEditorManager.start()`。`/loot reload` 与 `/api/reload` 都走这条。

**`/loot reset` vs `/loot clean`**（`PhatLoot.java:837-893`）：

| 命令 | 方法 | 行为 |
| --- | --- | --- |
| `reset [表\|all]` | `reset(Block)` `:837` | block==null 清空全部记录；否则删掉第一个匹配 `chest.toString()` 前缀的 key（**只删一条**） |
| `clean [表\|all]` | `clean(Block)` `:869` | 周期全 0 → 等同 reset；任一 <0 → 直接 return（永久表不清理）；否则删掉 `timeStamp < now - 周期` 的过期 key |

`loadLootTimes()` 读完立刻 `clean(null)`（`:914-926`），所以**加载即自动清理过期记录**；`saveLootTimes()` 前也先 `clean(null)`（`PhatLoots.java:712-717`）。

**性能与风险点（源码确证）**：

- 每次打开箱子都**现场 roll**，不做结果缓存；`ForgettableInventory` 只为"多人同时开同一个箱子"共享同一份 inventory，60 秒过期。
- `rollForChestLoot` 里有 `Collections.shuffle(contents)` + `openInventory`；`PhatLootChest.addItems` 更是**无条件洗牌**（`PhatLootChest.java:325-332` 忽略 `shuffleLoot` 参数，疑似 bug（推测））。
- `clean`/`reset` 直接遍历 `Properties.stringPropertyNames()`，大服（几十万条记录）会是一次性长循环。
- `LootCollection` 的权重池每抽一次都要 `Σ probability`（O(n)），且 `Collections.sort` 每次 `getLoot` 都做一遍。
- 掉落树无深度/条数上限（对比我们 `MAX_DEPTH=8`/`MAX_CHILDREN=4096`），恶意/误配的循环引用集合会无限递归（`LootCollection.findCollection` 递归）。
- `TimeCondition` 的纯数字分支要求 `world.getTime()==timeLong` **精确相等**（`conditions/TimeCondition.java:42-57`），实际几乎不可能命中（疑似设计缺陷）。
- `ItemCondition` 序列化写键 `ItemStack` 但反序列化读键 `Item`（`conditions/ItemCondition.java`），键不一致（推测会导致读回 null）。

## 9. 可借鉴 / 不建议照搬

### 9.1 强烈可借鉴

1. **概率双语义 + 靠 `upper==0` 切换**。我们 `LootRoll.java:9-20` 已经照搬了这套（`roll_for_each` 布尔替代 `upper<=0`），但**我们把它做成了显式布尔，比原版更清晰**，保留。
2. **`LootRollContext` 作为唯一倍率入口**。原版把「Boost 乘算概率 / 抢夺加算概率 / Boost 放大抽取条数 / 搜刮元数据注解」全部收在一个对象里，`Loot.rollForLoot(lootingBonus, context)` 一个签名搞定。我们的 `LootRoll` 目前**没有倍率层**（`LootRoll.roll(table, random)` 无 context），这是最大的能力缺口。
3. **逐格揭示的搜刮动画**。`LootSearchAnimation` 的"先全铺占位物品 → 一格一格换真物品 → 每格算独立延迟 → 关箱子暂停不取消 → 取消时一次性补全"这一整套，正是搜打撤最需要的"摸包手感"。我们已有 `LootSearchService` + `LootSearchSession`（服务端权威、1.2s/格、4tick 同步），但**缺"占位物品 + 逐格音效 + 品质决定时长"**。
4. **品质 → 时长倍数表**（`quality_speeds` 颜色码映射）比"按稀有度枚举写死"更运营友好：新增品质只需加一行 `"&6": 5.0`。
5. **权限驱动的加速上限**（`phatloots.search.speed.<0-100>` 从 100 往下找第一个拥有的），比"注册一堆独立权限节点"省事。
6. **`unknownExtendedSettings` 前向兼容**：未知键读进来保留、写回原样输出，插件升级不丢用户手写字段。我们 `LootConfig` 目前只保留**顶层**未知键（`extraRoot`），集合/条目级的未知字段会被丢弃。
7. **`TimeDurationUtil` 的多写法时间解析**（`1d12h30m` / `never` / `0` / 纯数字=总秒数 / 中文 `1天12小时`），并给了 `formatChinese` / `formatCompact` 双向格式化与 8 行帮助示例（`util/TimeDurationUtil.java:29-191`）。我们的重置时间若要做进 Web 表单，这套解析/格式化规则可直接抄。
8. **写盘前备份 + 回滚**（`CompatibilityManager.backupLootTableBeforeWrite` + `rollback` + `/loot compat rollback`）。我们 `LootConfig` 只有"坏文件改名 `.broken-<时间戳>`"，没有"改前快照 + 一键回滚"。
9. **`/api/probabilities` 批量调概率**（整表/整集合/单条三种 scope × 一个 multiplier）。Web 编辑器里"这个池子整体掉率 ×1.5"是最常见的运营操作，我们现在只能一条条改。
10. **`/api/tables` 同时返回结构化 JSON 与原始 YAML 原文**——给"表单编辑"和"RAW 编辑"两种用户都留了路。

### 9.2 不建议照搬（Bukkit 特有 / 有坑）

| 项 | 为什么不能照搬 |
| --- | --- |
| `Inventory` / `Bukkit.createInventory` / `openInventory` | Forge 是 `AbstractContainerMenu` + `MenuType` + 客户端 `Screen`，且我们是 **54 格容器逐格搜刮**，不是"打开一个 Bukkit 背包" |
| Vault 经济（`depositPlayer`/`withdrawPlayer`） | Forge 无统一经济 API；我们已有自己的价值/货币体系（准入价值 64 位按字符串读写） |
| PlaceholderAPI（`%placeholder%`） | 无对应物；我们 `LootEntry.Kind` 只有 3 种，指令里用 `%player%` 自解析 |
| WorldGuard 区域判定 | 我们是 InfiniVerse 动态维度 + 世界规则开关（`WorldRuleService.enabled(level, WorldFeature.XXX)`），没有"区域 owner/member"概念 |
| `ConfigurationSerializable` + `==: Item` YAML 标签 | 我们是 JSON + `JsonObject`，不需要 `StructuredConfigCodec` 那套"`==` 标签 ↔ JSON"互转 |
| `com.sun.net.httpserver` 单文件 HTML | 我们 `web/WebEditorServer.java` + `assets/deltanexus/web/index.html` 已在跑，不必换实现 |
| 每表三个文件（yml + properties + txt） | 我们 `loot/tables.json` 单文件 + `SavedData` 存绑定，更简单；properties/txt 是为绕开 YAML 大文件写的权宜之计 |
| `Chests/<表名>.txt` 用 `'` 分隔 4 段 | 我们 `LootLinkData`（`deltanexus_loot_links.dat`）存 `BlockPos→tableId`，天然无解析歧义 |
| `Gem` / `UnidentifiedItem` / `MythicDropsItem` / `MythicMobsItem` | 全部依赖第三方插件（SocketGem/MythicDrops/MythicMobs），我们没有这些前置 |
| `LootConditionCheckEvent.setCancelled(true)` = 跳过检查 | 语义反直觉，是历史包袱；我们若做条件系统，直接叫 `skipConditions` |
| `ChestAnimations`（`chest.open()`） | Forge 侧方块盖动画要走 `BlockEntity` + `BlockState` 属性，且我们是自定义容器方块，没有原版箱盖 |
| 无深度上限的掉落树递归 | 必须学我们自己的 `LootCollection.MAX_DEPTH = 8` + `MAX_CHILDREN = 4096` |

## 10. 对我们的具体落点

我们的现状（源码确证）：`src/main/java/com/deltanexus/system/loot/` 17 个类；`LootConfig.java:54` **`VERSION = 4`**（不是 v3——`AGENTS.md` 表格里的"v3"是旧文案，v4 已把 `auto_loot`/`break_and_respawn`/`global`/`loot_conditions`/`triggers_default`/`by_trigger` **全部删除**，只服务绑定方块，见 `LootTable.java:14-31` 与 `LootTrigger.java:10-21`）；`LootEntry.Kind` 只有 `ITEM("item")`/`CURRENCY("currency")`/`COMMAND("command")` 三种（`LootEntry.java:58-67`）；抽取是 `LootRoll.roll(LootTable, RandomSource)`，无 context、无倍率（`LootRoll.java:111`）；搜刮是 `LootSearchService`（`DEFAULT_HOLD_SECONDS = 1.2`、`PROGRESS_INTERVAL_TICKS = 4`、`MAX_DISTANCE_SQ = 36`、`MAX_SESSION_SECONDS = 30`、`SEARCHED` 幂等去重）。

| 我们的模块 | 可借鉴点 | 与 PhatLoots 的差距 | 优先级 |
| --- | --- | --- | --- |
| `loot/LootRoll` | 引入 `RollContext`：`probabilityMultiplier` + `lootingBonus` + `additionalCollectionRolls` | **完全没有倍率层**。现在 `roll(table, random)` 无法表达"VIP ×1.25""抢夺 +20%""周末 ×1.5" | **P0** |
| `loot/LootRoll` | 权重池的 `lootingBonus` 从 roll 值里减（`roll = rollForDouble(total) - lootingBonus`） | 我们现在只有纯轮盘赌，没有抢夺语义 | P1 |
| `loot/LootSearchService` | 占位物品 + 逐格揭示 + 品质决定时长 + 逐格音效 | 现在只有"进度条 + 到点揭示"，**没有占位物品，没有音效，没有品质分级**——手感缺口最大的一块 | **P0（搜打撤核心）** |
| `loot/LootSearchSession` | 关容器只暂停不取消、重开续进度 | 我们 `LootSearchService` 中途松开是 `cancel`（进度作废）；原版是 `pauseAnimation` 保进度 | P1 |
| `loot/LootConfig` | `TimeDurationUtil` 那套重置时间解析（`1d12h`/`never`/`0`/纯数字=秒/中文） | 我们 v4 **连表级重置都删了**（只服务绑定容器、靠容器模块自理），若要恢复冷却必须重建解析器 | P2（看玩法要不要） |
| `loot/LootConfig` | 未知字段前向兼容到**集合/条目级** | 我们只保留顶层未知键（`extraRoot`），改版本会丢用户手写的条目级字段 | P1 |
| `loot/LootEntry` | 叶子类型扩充：`MESSAGE`（只发消息）、`EXP`（经验） | 我们只有 ITEM/CURRENCY/COMMAND；`Experience` 与 `Message` 是低成本高收益的两个 | P1 |
| `loot/LootEntry` | 物品侧 `auto_enchant` / `generate_name` / `tiered` / `bonus_amount` / `bonus_durability` | 我们**字段有**（`LootEntry.java:38-43` 里 `autoEnchant`/`generateName`/`tiered` 都在），但 `tiered` 注释明写"v3 预留：暂无 tiers 配置，运行时忽略"（`LootRoll.java:46`）——**字段占位没实现** | P1 |
| `loot/LootCollection` | `allowDuplicates` 静态开关（同次抽取内是否允许重复） | 我们 `roll_for_each=false` 时**恒允许重复**，没有"本次内不重复"选项 | P1 |
| `web/WebEditorServer` | `/api/probabilities` 批量乘概率（整表/整集合/单条） | 我们只有逐条编辑 | P1 |
| `web/WebEditorServer` | 写盘前自动备份 + 一键回滚 | 我们只有坏文件 `.broken-<时间戳>` | P2 |
| `loot/LootBinding` | —（我们的 SavedData 方案更好） | 原版 `Chests/*.txt` 用 `'` 分隔 4 段易解析失败；我们的 `BlockPos→tableId` 无此问题 | 无需改 |
| `loot/LootContainerEvents` | —（我们 54 格容器逐格搜刮比原版"打开一个 Bukkit 背包"更贴合搜打撤） | 原版是"打开箱子界面一次给全部"，我们是"逐格摸" | 无需改 |

**建议的补齐顺序（推测，需 Lead 拍板）**：

1. `LootRoll` 加 `RollContext`（倍率 + 抢夺 + 条数放大）→ 这是所有"活动/会员/附魔"玩法的公共底座。
2. `LootSearchService` 加"占位物品 + 品质时长表 + 逐格音效"→ 搜刮手感。
3. `LootEntry` 加 `MESSAGE`/`EXP` 两种 Kind + 把 `tiered`/`auto_enchant`/`generate_name` 真正实现（或明确从 JSON 里删掉，别留占位）。
4. Web 编辑器加"批量乘概率"与"改前备份/回滚"。
5. 若玩法需要冷却：按 `TimeDurationUtil` 的规则重建表级重置（但要挂在**绑定容器**上，而不是回到"触发语义"）。

## 11. 关键源码位置

**主流程**
- `com/codisimus/plugins/phatloots/PhatLoots.java:161-324` `onEnable()`（目录/探测/注册顺序）
- `com/codisimus/plugins/phatloots/PhatLoots.java:333-453` `registerEvents()`（11 个 listener 的条件注册）
- `com/codisimus/plugins/phatloots/PhatLoots.java:462-506` `load()`（扫 `LootTables/*.yml`）
- `com/codisimus/plugins/phatloots/PhatLoots.java:727-750` `reloadFromDisk()`
- `com/codisimus/plugins/phatloots/PhatLoot.java:281-475` `rollForChestLoot()` 六参私有重载（全流程）
- `com/codisimus/plugins/phatloots/PhatLoot.java:729-738` `rollForLoot(LootBundle, double, LootRollContext)`（顶层各自独立判定）
- `com/codisimus/plugins/phatloots/PhatLootsAPI.java:78-112` `loot(Block, Player, autoSpill)`

**概率 / 权重**
- `com/codisimus/plugins/phatloots/loot/Loot.java:55-65` `rollForLoot` 两重载（乘算 Boost + 加算抢夺 + 封顶 100）
- `com/codisimus/plugins/phatloots/loot/Loot.java:75-77` `roll()` = `rollForDouble(100.0)`
- `com/codisimus/plugins/phatloots/loot/LootCollection.java:118-154` `getLoot(...)` 两分支（`isRollForEach` vs 轮盘赌）
- `com/codisimus/plugins/phatloots/loot/LootCollection.java:209-211` `isRollForEach() { return upperNumberOfLoots <= 0; }`
- `com/codisimus/plugins/phatloots/loot/LootRollContext.java:59-71` `getAdditionalCollectionRolls()`
- `com/codisimus/plugins/phatloots/BoostManager.java:75-91` `resolveMultiplier()`
- `com/codisimus/plugins/phatloots/listeners/LootingBonusListener.java` 权限加成注入
- `com/codisimus/plugins/phatloots/util/PhatLootsUtil.java:59-73` 随机三件套

**重置 / 冷却 / 已掠夺**
- `com/codisimus/plugins/phatloots/PhatLoot.java:199-218` `getTimeRemaining()`（-1=永久、0=无冷却）
- `com/codisimus/plugins/phatloots/PhatLoot.java:231-243` `setTime()`（`round` 逐级 truncatedTo）
- `com/codisimus/plugins/phatloots/PhatLoot.java:769-776` `getKey`/`getUser`（`"global"` 替代 UUID）
- `com/codisimus/plugins/phatloots/PhatLoot.java:837-893` `reset()` / `clean()`
- `com/codisimus/plugins/phatloots/PhatLoot.java:901-972` `saveLootTimes`/`loadLootTimes`/`saveChests`/`loadChests`
- `com/codisimus/plugins/phatloots/util/TimeDurationUtil.java:29-191` 时间解析/格式化

**容器 / 动画**
- `com/codisimus/plugins/phatloots/PhatLootChest.java:122-144` `getChest()`（双箱归一 + 隐式注册）
- `com/codisimus/plugins/phatloots/PhatLootChest.java:208-271` `breakChest()` / `respawn()`
- `com/codisimus/plugins/phatloots/PhatLootChest.java:325-363` `addItems()`（**无条件洗牌**）+ `addItem`
- `com/codisimus/plugins/phatloots/PhatLootChest.java:376-478` `openInventory()` / `closeInventory()`
- `com/codisimus/plugins/phatloots/PhatLootChest.java:484-494` `getResetTime(Collection)`（`time / 50L` 毫秒→tick）
- `com/codisimus/plugins/phatloots/PhatLootChest.java:652-654` `toString()` = `world'x'y'z`
- `com/codisimus/plugins/phatloots/util/LootSearchAnimation.java:56-142` 构造 / `startAnimation` / `processNextSlot`
- `com/codisimus/plugins/phatloots/util/LootSearchAnimation.java:199-240` `calculateNextDelay` / `getQualityMultiplier` / `getPlayerSpeedMultiplier`
- `com/codisimus/plugins/phatloots/util/LootSearchAnimation.java:242-285` `cancelAnimation` / `resumeAnimation`

**条件 / 事件**
- `com/codisimus/plugins/phatloots/conditions/LootCondition.java:28-77` 抽象基类（`Enabled` 默认 false）
- `com/codisimus/plugins/phatloots/PhatLoot.java:323-334` `LootConditionCheckEvent` 用法（`setCancelled(checkConditions == false)`）
- `com/codisimus/plugins/phatloots/events/PhatLootsEvent.java:13-25` 全部事件基类（`implements Cancellable`）
- `com/codisimus/plugins/phatloots/events/ChestRespawnEvent.java:51-56` `RespawnReason` 四态

**Web 编辑器**
- `com/codisimus/plugins/phatloots/WebEditorManager.java:71-108` `start()` / `stop()`（端口/绑定）
- `com/codisimus/plugins/phatloots/WebEditorManager.java:373-386` 鉴权
- `com/codisimus/plugins/phatloots/WebEditorManager.java:271-299` `/api/probabilities` 批量调概率
- `com/codisimus/plugins/phatloots/WebEditorManager.java:780-800` `runSync(Callable)` 主线程兜底
- `com/codisimus/plugins/phatloots/util/StructuredConfigCodec.java` `==` 标签树 ↔ JSON
- `com/codisimus/plugins/phatloots/util/SimpleJson.java` 自研 JSON

**配置 / 权限**
- `.lib/_extract/PhatLoots-modern-1.5.4/config.yml:1-380`（逐段见 §3/§6；关键键 `Defaults:190`、`LootSearchItem:322`、`quality_speeds:341`、`Messages:135`、`AutoLink:67`）
- `.lib/_extract/PhatLoots-modern-1.5.4/plugin.yml:11-73` 24 个权限 + `phatloots.create` 聚合
- `.lib/_extract/PhatLoots-modern-1.5.4/LootTables/SampleLoot.yml`（1019 行，两层权重池范例）
- `.lib/_extract/PhatLoots-modern-1.5.4/tiers.yml` / `lores.yml` / `enchantments.yml`（分层命名 / 描述前缀 / 附魔概率表）
