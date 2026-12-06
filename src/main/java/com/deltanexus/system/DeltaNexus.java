package com.deltanexus.system;

import com.deltanexus.system.config.ModConfig;
import com.deltanexus.system.config.RecipeCache;
import com.deltanexus.system.config.UpgradeConfig;
import com.deltanexus.system.init.ModMenus;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.CurrencyManager;
import com.deltanexus.system.server.PermissionManager;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * 三角联结（DeltaNexus）主类。
 * Minecraft 1.20.1 / Forge 47.4.x 环境（兼容 Mohist 混合服务端）。
 *
 * <p>设计哲学：配置热加载（不停机修改）、时间戳驱动（零Tick依赖）、增量网络包（极致省流量）。</p>
 *
 * <p>所有全局参数（制造倍率/队列上限/货币类型等）均由配置与 /dn 指令管理，不再使用 gamerule。</p>
 */
@Mod(DeltaNexus.MODID)
public class DeltaNexus {
    public static final String MODID = "deltanexus";
    public static final Logger LOGGER = LogManager.getLogger(MODID);

    /** mod 事件总线（构造期缓存，供 commonSetup 发布交易行源注册事件等）。 */
    private static net.minecraftforge.eventbus.api.IEventBus MOD_BUS;

    @SuppressWarnings("removal")
    public DeltaNexus() {
        // 0.6.0Beta：配置按模块分目录（世界规则模块的基座）—— 先把旧的扁平配置幂等地迁移到
        // config/deltanexus/<模块>/，再做一遍改名备份；迁移失败只告警并回退旧路径，绝不丢配置。
        com.deltanexus.system.config.ConfigPaths.standard().migrateAll();
        ModConfig.register();
        // 客户端 UI 配置（2.0.10Alpha 修复：此前 register() 从未调用，client-ui.toml 一直未生成，
        // 白名单仅靠代码默认回退值生效）。CLIENT 类型仅客户端物理端加载，服务端注册无害。
        com.deltanexus.system.config.ClientUiConfig.register();
        // 格式背包（2.0.0Alpha，集成自 expansionpack）：快捷栏规则 COMMON 配置 + 物品尺寸 JSON
        com.deltanexus.system.grid.GridConfig.register();
        com.deltanexus.system.grid.ItemSizeConfig.load();
        // 格式背包（2.0.3Alpha）：物品「类」背景色配置
        com.deltanexus.system.grid.GridClassConfig.load();
        // 格子背包（0.5.0Beta）：装备登记表（哪些物品是背包/胸挂、各自多大）
        com.deltanexus.system.grid.GearConfig.load();

        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        MOD_BUS = modBus;
        ModMenus.MENUS.register(modBus);
        com.deltanexus.system.grid.GridItems.ITEMS.register(modBus);
        // 0.6.0Beta（W4-C）：爆破道具（C4 / 拆弹钳；无方块实体，倒计时在服务端逻辑里）
        com.deltanexus.system.match.bomb.BombItems.register(modBus);
        // 0.6.0Beta（W5-C）：解谜容器（电脑 / 保险箱方块 + 方块实体 + 菜单）
        com.deltanexus.system.container.ContainerRegistry.register(modBus);
        // 0.6.0Beta（W7）：战利品绑定器物品（木棍贴图；右键把方块绑定到指定战利品表）
        com.deltanexus.system.loot.LootItems.register(modBus);
        // 0.6.0Beta（W7）：分级弹药创造栏（子弹按等级 = 同 id + dn.BulletTier NBT）
        com.deltanexus.system.bullet.BulletCreativeTab.register(modBus);
        // 0.6.0Beta（W7 收尾）：DeltaNexus 通用物品页（用户要求：只放战利品绑定器）
        com.deltanexus.system.ModCreativeTabs.register(modBus);
        // 0.6.0Beta（W7 收尾）：配置辅助物品（撤离点 / 战局出生点 / 炸弹安放点 / 刷兵点标记棒）
        com.deltanexus.system.tool.ToolItems.register(modBus);
        // 0.6.0Beta（B2）：门禁钥匙包（9 格容器物品 + 菜单）
        com.deltanexus.system.door.DoorItems.register(modBus);
        com.deltanexus.system.door.DoorMenus.register(modBus);
        modBus.addListener(DeltaNexus::commonSetup);

        // 网络通道（协议版本见 PacketHandler.PROTOCOL；握手只比这个固定串，没有任何指纹机制）
        PacketHandler.register();

        // 2.0.7Alpha：注册回归测试（GameTestRegistry.register；普通服务器无害，仅 GameTestServer 执行）
        com.deltanexus.system.test.DnRegressionTests.register();
        // 0.2.0Beta：交易行回归测试
        com.deltanexus.system.test.TradeRegressionTests.register();
        // 0.3.0Beta：格式背包（格子背包）内核回归测试
        com.deltanexus.system.test.GridRegressionTests.register();
        // 0.5.0Beta：Web 编辑器刷兵接口回归测试（合并语义 / 玩家位置字段 / 载荷结构）
        com.deltanexus.system.web.WebEditorSpawnerTests.register();
        // 0.6.0Beta：保险箱密码锁内核回归测试（环形窗口 / 判定 / 失误上限 / 盘面生成）
        com.deltanexus.system.test.LockRegressionTests.register();
        // 0.6.0Beta：电脑解密内核回归测试（摩斯对照表 / 按错清零 / 自动破解 / 随机密码）
        com.deltanexus.system.test.DecryptRegressionTests.register();
        // 0.6.0Beta：配置分目录迁移回归测试（缺失 / 迁移+备份 / 以新为准 / 幂等 / 写失败回退）
        com.deltanexus.system.test.ConfigPathTests.register();
        // 0.6.0Beta：世界规则回归测试（默认表 / 按维度覆盖 / 未知维度回退 / 位图往返）
        com.deltanexus.system.test.WorldRuleTests.register();
        // 0.6.0Beta：战局内核回归测试（状态机 / 匹配队列 / 注册表 / JSON 定义）
        com.deltanexus.system.test.MatchCoreTests.register();
        // 0.6.0Beta：摸金战局定义装载 / 全局规则 / 管理命令回归测试（W2-A）
        com.deltanexus.system.test.MatchRegistryTests.register();
        // 0.6.0Beta：摸金战局实例状态机（分队 / 出生点 / 无敌 / 中途加入 / 死亡重入 / 钩子）回归测试（W2-B）
        com.deltanexus.system.test.RaidMatchTests.register();
        // 0.6.0Beta：准入价值 + 死亡盒放置算法回归测试（W2-C）
        com.deltanexus.system.test.ValueAndDeathBoxTests.register();
        // 0.6.0Beta（W3）：撤离点配置 / 运行时 / 准入价值计算
        com.deltanexus.system.test.ExtractConfigTests.register();
        com.deltanexus.system.test.ExtractServiceTests.register();
        com.deltanexus.system.test.ValueCalculatorTests.register();
        // 0.6.0Beta（W4）：爆破战局定义 / 回合状态机 / 世界侧服务
        com.deltanexus.system.test.BombDefinitionTests.register();
        com.deltanexus.system.test.BombMatchTests.register();
        com.deltanexus.system.test.BombServiceTests.register();
        // 0.6.0Beta（W6-B）：DFS 软依赖反射桥降级语义
        com.deltanexus.system.test.DfsCompatTests.register();
        // 0.6.0Beta（W12）：InfiniVerse 并发维度软依赖反射桥降级语义
        com.deltanexus.system.test.InfiniverseCompatTests.register();
        // 0.6.0Beta（W5-A/W5-B）：战利品数据层 / 战利品服务
        com.deltanexus.system.test.LootTests.register();
        com.deltanexus.system.test.LootServiceTests.register();
        // 0.6.0Beta（W21）：客户端搜索态已删除（搜刮改为服务端权威，不再有进度条/长按），
        // 对应的 ClientLootSearchStateTests 一并删除。
        // 0.6.0 重建计划 B1：战利品绑定 capability 化（绑定数据随方块实体 NBT 走）
        com.deltanexus.system.test.LootBindingCapabilityTests.register();
        // 0.6.0 重建计划 B2：门禁（门键 / 卡种类 / JSON 往返 / 战局级共享状态 / NBT / 门方块）
        com.deltanexus.system.test.DoorTests.register();
        // 0.6.0Beta：DFS 改枪台兑换规则（兑换比 + 兑换上下限；纯算术 + 软依赖降级）
        com.deltanexus.system.test.DfsWorkbenchTests.register();
        // 0.6.0 重建计划 B3：战局内禁用权限九类（纯逻辑 / JSON 往返 / 战局定义 / 全局第五组）
        com.deltanexus.system.test.MatchPermissionTests.register();
        // 0.6.0 重建计划 B4：出生点三策略（顺序 / 随机 / 同队共用一处）
        com.deltanexus.system.test.SpawnStrategyTests.register();
        // 0.6.0 重建计划 B5：撤离点自带拉闸坐标（JSON 往返 / 匹配语义 / 需求摘要）
        com.deltanexus.system.test.ExtractLeverTests.register();
        com.deltanexus.system.test.PartyTests.register();
        // 0.6.0Beta（B11c）：行前战备（快照存档往返 / 两个新包字节往返 / Result 语义 / 槽位哨兵）
        com.deltanexus.system.test.LoadoutTests.register();
        // 0.6.0Beta（B11 第 5 条）：DFS 联动（开关默认值 / 内存读写 / JSON 往返 / 缺库降级）
        com.deltanexus.system.test.DfsLinkTests.register();
        // 0.6.0 重建计划 B6：世界规则第 17 位 + 七项接线（位序契约 / 按位独立 / null 放行 / 老配置回落）
        com.deltanexus.system.test.B6WorldWiringTests.register();
        // 0.6.0Beta（B7）：游戏内通用配置编辑器（18 页 schema / 覆盖率 / JSON 往返 / diff / 路径）
        com.deltanexus.system.test.B7ConfigSchemaTests.register();
        // 0.6.0Beta（W6-A）：弹甲分级与穿透叠乘
        com.deltanexus.system.test.BallisticTests.register();
        com.deltanexus.system.test.BulletTests.register();
        // 0.6.0Beta（W12/W13）：标记棒选择界面 / 辅助物品 / 点位投影 / 价值 lore
        com.deltanexus.system.test.ToolSelectTests.register();
        com.deltanexus.system.test.ToolStickTests.register();
        com.deltanexus.system.test.PointMarkerTests.register();
        com.deltanexus.system.test.ItemValueLoreTests.register();
        // 0.6.0Beta（W5-C）：解谜容器配置 / 校验 / 会话
        com.deltanexus.system.test.PuzzleContainerTests.register();
        // 0.6.0Beta（W6-D）：语言文件镜像 / 占位符一致性审计
        com.deltanexus.system.test.I18nTests.register();
        // P 键终端面板准入（用户 m00004：面板要 OP 2 才能打开）
        com.deltanexus.system.test.TerminalAccessTests.register();
    }

    private static void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            // 首次启动写出默认配置（工作台 -> 配方 -> 升级树 -> 权限 -> 安全箱限制 -> 交易行），存在则跳过
            com.deltanexus.system.common.WorkbenchRegistry.get().writeDefaultIfMissing();
            RecipeCache.get().writeDefaultsIfMissing();
            UpgradeConfig.get().writeDefaultIfMissing();
            com.deltanexus.system.server.PermissionManager.writeDefaultIfMissing();
            com.deltanexus.system.config.SafeBoxRestrictions.writeDefaultIfMissing();
            // 0.4.0Beta：刷兵系统（全球层 global.json + logging.json；世界层懒加载）
            com.deltanexus.system.spawner.SpawnerManager.writeDefaultsIfMissing();
            // 交易行（0.2.0Beta）：定义文件 + 运行时库存文件；发布外部价格源注册事件（moligod companion 等监听）
            com.deltanexus.system.trade.TradeConfig.writeDefaultIfMissing();
            // 0.5.1Beta：全局 lore 配置（P8）+ 原生 gamerule 注册（P7 dnPriceLore）
            com.deltanexus.system.config.GlobalLoreConfig.get().writeDefaultIfMissing();
            com.deltanexus.system.server.DnGameRules.init();
            // 0.6.0Beta：世界规则（按维度启用/禁用功能）默认文件 + 原生 gamerule dnWorldRules
            com.deltanexus.system.match.worldrule.WorldRuleConfig.get().writeDefaultIfMissing();
            com.deltanexus.system.match.worldrule.DnWorldRules.init();
            // 0.6.0Beta：摸金战局（模块一）—— 全局规则默认文件 + 战局定义装载（W2-A）
            // 少了这一步 /dn match raid list 会是空表、global.json 不生成；大厅里也不会出现任何战局定义。
            com.deltanexus.system.match.core.MatchGlobalConfig.writeDefaultIfMissing();
            com.deltanexus.system.match.core.MatchRegistry.loadAll();
            // 0.6.0Beta（W4-A）：爆破战局定义装载（config/deltanexus/match/bomb/*.json）
            com.deltanexus.system.match.bomb.BombCatalog.loadAll();
            // 0.6.0Beta：准入价值（模块五最小版）物品价值表默认文件 + 装载（W2-C）
            com.deltanexus.system.value.ItemValueConfig.get().writeDefaultIfMissing();
            com.deltanexus.system.value.ItemValueService.reload();
            // 0.6.0Beta（W3-A）：撤离点定义默认文件 + 装载（config/deltanexus/extract/points.json）
            com.deltanexus.system.extract.ExtractConfig.get();
            com.deltanexus.system.extract.ExtractConfig.writeDefaultIfMissing();
            com.deltanexus.system.extract.ExtractConfig.reload();
            // 0.6.0Beta（W3-C）：交易行价格折算启用时立即建立价值缓存
            com.deltanexus.system.value.ItemValueService.invalidateTradeCache();
            // 0.6.0Beta（W5-A）：战利品表默认文件（config/deltanexus/loot/tables.json）
            com.deltanexus.system.loot.LootConfig.get().writeDefaultIfMissing();
            com.deltanexus.system.loot.LootConfig.reload();
            // 0.6.0Beta（W7）：子弹分级 / 弹夹包含关系默认文件（bullets.json / magazines.json）
            com.deltanexus.system.bullet.BulletConfig.writeDefaultIfMissing(
                    com.deltanexus.system.bullet.BulletConfig.standardDir());
            com.deltanexus.system.bullet.BulletConfig.reload();
            com.deltanexus.system.bullet.MagazineConfig.writeDefaultIfMissing(
                    com.deltanexus.system.bullet.MagazineConfig.standardDir());
            com.deltanexus.system.bullet.MagazineConfig.reload();
            // 0.6.0Beta（W7）：TACZ 软依赖接线（未安装时不注册任何 TACZ 事件，整体降级）
            com.deltanexus.system.compat.TaczRuntime.register();
            // 0.6.0Beta（W5-C）：解谜容器默认配置（config/deltanexus/container/puzzle_containers.json）
            com.deltanexus.system.container.PuzzleContainerConfig.writeDefaultIfMissing();
            // 0.6.0Beta：DFS 改枪台兑换规则默认配置（config/deltanexus/dfs/dfs_workbench.json）
            com.deltanexus.system.compat.dfs.DfsWorkbenchConfig.writeDefaultIfMissing();
            com.deltanexus.system.compat.dfs.DfsWorkbenchConfig.reload();
            if (MOD_BUS != null) {
                MOD_BUS.post(new com.deltanexus.system.trade.RegisterMarketFeedsEvent());
            }
            LOGGER.info("[DN] 配置初始化完成：倍率 {}x / 队列 {} / 货币类型 {} / 安全箱默认 {}x{}",
                    ModConfig.timeMultiplier(), ModConfig.maxQueueSize(), ModConfig.currencyType(),
                    ModConfig.safeBoxWidth(), ModConfig.safeBoxHeight());
        });
    }

    /**
     * 服务器生命周期事件（FORGE 总线）。
     * 注意：{@link #commonSetup} 在 mod 加载阶段执行，此时 Bukkit 插件尚未启用，
     * 货币类型与 Vault 提供者都不可靠（TOML 配置 2.0.10Alpha 起为 COMMON 类型，加载阶段已就绪）；
     * 因此就绪状态在 {@link ServerStartedEvent}（世界加载完毕、插件全部启用后）统一输出。
     */
    @Mod.EventBusSubscriber(modid = DeltaNexus.MODID)
    public static final class ServerEvents {

        private ServerEvents() {
        }

        /**
         * 服务端 tick 驱动（0.6.0Beta）：推进所有已注册战局的状态机。
         *
         * <p>没有这条驱动，{@code MatchManager} 里的战局会永久停在 IDLE/QUEUED，
         * 倒计时与阶段迁移都不会发生（W1 的 GameTest 是手动调 {@code tickAll} 的，
         * 所以测试通过并不代表运行期能跑）。</p>
         */
        @SubscribeEvent
        public static void onServerTick(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
            if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) {
                return;
            }
            // 每个 tick 只取一次服务器与时间戳（原实现重复取 4 次服务器、3 次时钟）
            net.minecraft.server.MinecraftServer server =
                    net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
            long now = System.currentTimeMillis();
            com.deltanexus.system.match.core.MatchManager.tickAll(now);
            // 0.6.0Beta（W2-E）：阶段钩子（on_start/on_end）+ 终局把在线玩家送回大厅
            // B10e：顺带把统一时间戳传进去（准备阶段倒计时需要它）
            com.deltanexus.system.match.core.MatchEvents.onServerTick(server, now);
            // 0.6.0Beta（W3-B）：撤离点运行时（区域判定 / 连续停留计时 / 需求 / 自动结算 + HUD 推送）
            com.deltanexus.system.extract.ExtractService.tick(server, now);
            // 0.6.0Beta（W4-C）：爆破世界侧（消费回合事件 / 下包拆包进度 / 状态推送）
            // 必须放在 MatchManager.tickAll 之后：BombService 以 instance.lastKnownMs() 作为交互时间戳
            com.deltanexus.system.match.bomb.BombService.tick(server, now);
            // 0.6.0Beta（W5-B）：战利品搜索动画（进度节流同步 / 进度满自动揭示 / 超时清理）
            com.deltanexus.system.loot.LootSearchService.tick(now);
            // 0.6.0Beta（W7）：TACZ 换弹完成检测（未安装 TACZ 时为空操作）
            com.deltanexus.system.compat.TaczRuntime.tick(server);
        }

        /**
         * 0.6.0Beta（W6-A）：弹甲穿透叠乘 —— 命中时按「弹药分级 × 护甲分级 × 部位」缩放伤害。
         *
         * <p>只做乘算、不替换原版伤害公式（方案 D11）：未命中分级表时穿透系数为 1.0，行为与不装一致。</p>
         */
        @SubscribeEvent
        public static void onLivingHurt(
                net.minecraftforge.event.entity.living.LivingHurtEvent event) {
            // W7（0.6.0Beta 功能增补）：安装 TACZ 且本维度开启 bullet 时，伤害由
            // EntityHurtByGunEvent.Pre 精确接管（逐发等级），这里跳过通用叠乘避免双结算；
            // 关闭 bullet 则回落到通用弹甲结算（BallisticService 内部再判 ballistic 开关）。
            if (com.deltanexus.system.compat.TaczRuntime.bulletTakesOverDamage()
                    && com.deltanexus.system.match.worldrule.WorldRuleService.enabled(event.getEntity().level(),
                            com.deltanexus.system.match.worldrule.WorldFeature.BULLET)) {
                return;
            }
            com.deltanexus.system.ballistic.BallisticService.onLivingHurt(event);
        }

        @SubscribeEvent
        public static void onServerStarted(ServerStartedEvent event) {
            // 0.2.0Beta：item 货币已移除 → 旧配置自动迁移为 scoreboard，并确保计分板目标存在
            ModConfig.migrateCurrencyIfNeeded();
            CurrencyManager.ensureReady(event.getServer());
            // 服务器就绪后输出货币系统状态（配置与插件均已加载）
            String type = ModConfig.currencyType();
            String status;
            switch (type) {
                case "vault" -> status = CurrencyManager.isVaultAvailable()
                        ? "vault，Vault 经济提供者已连接"
                        : "vault，未检测到经济提供者";
                case "playerpoints" -> status = CurrencyManager.isPlayerPointsAvailable()
                        ? "playerpoints，点券插件已连接"
                        : "playerpoints，插件不可用";
                default -> status = "scoreboard，计分板 " + ModConfig.currencyScoreboard();
            }
            LOGGER.info("[DN] 货币系统就绪：{}", status);
            if ("vault".equals(type) && !CurrencyManager.isVaultAvailable()) {
                LOGGER.warn("[DN] 当前货币类型为 vault 但未找到 Vault 经济提供者，"
                        + "请安装 Vault 及 EssentialsX/CMI 等经济插件");
            }
            // 2.0.7Alpha：启动摘要（控制台分节排版，与 /dn info 口径一致）
            LOGGER.info("[DN] 制造：倍率 {}x / 队列 {} / 模式 {}", ModConfig.timeMultiplier(),
                    ModConfig.maxQueueSize(), ModConfig.onlineMode() ? "在线" : "离线");
            LOGGER.info("[DN] 仓库：Lv{} / {} 行 / 0级解锁 {} 格 / 总容量 {} 格", UpgradeConfig.get().maxLevel(),
                    ModConfig.warehouseRows(), ModConfig.baseSlots(), ModConfig.warehouseRows() * 9);
            LOGGER.info("[DN] 安全箱：默认 {}x{} / 升级树 Lv{} / NBT限制 {} 条", ModConfig.safeBoxWidth(),
                    ModConfig.safeBoxHeight(), UpgradeConfig.get().safeMaxLevel(),
                    com.deltanexus.system.config.SafeBoxRestrictions.size());
            LOGGER.info("[DN] 权限默认：仓库={} 工作台={} 特勤处={}",
                    PermissionManager.defaultWarehouse() ? "允许" : "拒绝",
                    PermissionManager.defaultWorkbench() ? "允许" : "拒绝",
                    PermissionManager.defaultSpecial() ? "允许" : "拒绝");
            LOGGER.info("[DN] 格式背包：自定义尺寸 {} 个 / 类 {} 个 / 已归属物品 {} 个",
                    com.deltanexus.system.grid.ItemSizeConfig.allCustom().size(),
                    com.deltanexus.system.grid.GridClassConfig.allClasses().size(),
                    com.deltanexus.system.grid.GridClassConfig.allItemClasses().size());
            // Web 网页编辑器：**永不自动启动**（用户 m01413）。只能 /dn web on 在本次运行内开启，
            // 服务器重启即失效；host/port/token 仍来自 web-editor.yml。
            LOGGER.info("[DN] Web 编辑器不自动启动（需 /dn web on 手动开启，重启后失效）");
        }
    }
}
