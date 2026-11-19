package com.deltanexus.system.server;

import net.minecraft.server.MinecraftServer;

/**
 * 统一配置热重载入口（W14 用户反馈：Web 后台「重载配置」与 {@code /dn reload} 结果不一致）。
 *
 * <p>W13 之前有三套重载实现：{@code /dn reload}、Web 顶栏「重载配置」、Web 保存后的单模块重载，
 * 三者的模块清单不同（Web 顶栏少 9 项），管理员在 Web 改完配置点重载会「成功但不生效」。
 * W14 起所有入口统一调用 {@link #reloadAll(MinecraftServer)}，单模块保存仍走各模块自身重载。</p>
 *
 * <p>只应在服务端主线程调用；{@code server} 允许为 null（离线测试/客户端兜底），此时跳过需要在线玩家下发的步骤。</p>
 */
public final class DnReloadService {

    /**
     * 重载结果（供指令/Web 回执显示）。
     *
     * @param recipes       配方数
     * @param maxLevel      升级树最高等级
     * @param workbenches   工作台数量
     * @param rowsExpanded  是否因升级树变动自动扩容了仓库行数
     */
    public record Result(int recipes, int maxLevel, int workbenches, boolean rowsExpanded) {
    }

    private DnReloadService() {
    }

    /**
     * 全量热重载（与 {@code /dn reload} 完全一致）。
     *
     * @param server 服务端实例（可为 null）
     * @return 回执计数
     */
    public static Result reloadAll(MinecraftServer server) {
        com.deltanexus.system.config.RecipeCache.get().reload();
        com.deltanexus.system.config.UpgradeConfig.get().reload();
        com.deltanexus.system.common.WorkbenchRegistry.get().reload();
        PermissionManager.reload();
        com.deltanexus.system.config.SafeBoxRestrictions.reload();
        com.deltanexus.system.trade.TradeConfig.get().reload();
        com.deltanexus.system.trade.TradeStockStore.load();
        // 全局 lore 规则（P8）热加载
        com.deltanexus.system.config.GlobalLoreConfig.get().reload();
        // 格子背包装备登记表（哪些物品是背包/胸挂、各自多大）
        com.deltanexus.system.grid.GearConfig.load();
        // 刷兵系统配置热加载（全球层 + 已加载世界层；W13 起刷兵由战局调度，数据层仍在此）
        com.deltanexus.system.spawner.SpawnerManager.reloadAll(server);
        // 世界规则（按维度开关）热加载，并重推给在线客户端
        com.deltanexus.system.match.worldrule.WorldRuleService.reload();
        com.deltanexus.system.match.worldrule.WorldRuleService.sendToAll(server);
        // 战局全局规则 + 战局定义 + 爆破定义 + 准入价值表热加载
        com.deltanexus.system.match.core.MatchGlobalConfig.reload();
        com.deltanexus.system.match.core.MatchRegistry.reload();
        com.deltanexus.system.match.bomb.BombCatalog.reload();
        com.deltanexus.system.value.ItemValueService.reload();
        // 撤离点定义热加载 + 运行期追踪状态重置 + 交易行价格缓存失效
        com.deltanexus.system.extract.ExtractConfig.reload();
        com.deltanexus.system.extract.ExtractService.invalidateAll();
        com.deltanexus.system.extract.ExtractLeverProgress.clearAll();
        com.deltanexus.system.value.ItemValueService.invalidateTradeCache();
        // 战利品表热加载
        com.deltanexus.system.loot.LootConfig.reload();
        // 分级子弹/弹匣配置
        com.deltanexus.system.bullet.BulletConfig.reload();
        com.deltanexus.system.bullet.MagazineConfig.reload();
        // 解谜容器配置热加载
        com.deltanexus.system.container.PuzzleContainerConfig.reload();
        // DFS 改枪台兑换规则（兑换比 + 兑换上下限；Mixin 每次注入都读实时值，改完即生效）
        com.deltanexus.system.compat.dfs.DfsWorkbenchConfig.reload();
        // B11 第 5 条：三角联结 ↔ DFS 联动开关（大厅与加入包每次现查，改完即生效）
        com.deltanexus.system.compat.dfs.DfsLinkConfig.reload();

        boolean expanded = ManufacturingService.autoExpandRows();
        if (expanded && server != null) {
            ManufacturingService.applyRowsToOnline(server);
        }
        // 交易行/价格 lore 变更后立即重下发（客户端 tooltip 实时生效）
        TradeService.sendSyncToAll(server);
        LoreRuleService.sendToAll(server);
        return new Result(
                com.deltanexus.system.config.RecipeCache.get().size(),
                com.deltanexus.system.config.UpgradeConfig.get().maxLevel(),
                com.deltanexus.system.common.WorkbenchRegistry.get().size(),
                expanded);
    }
}
