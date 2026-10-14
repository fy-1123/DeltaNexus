package com.deltanexus.system.server;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;

/**
 * DeltaNexus 世界规则（原生 gamerule，0.5.1Beta / P7）。
 *
 * <p>与「配置项」不同，这里是 Minecraft 原生 gamerule：可用原版
 * {@code /gamerule dnPriceLore false} 按存档关闭，键名固定、默认开启。</p>
 *
 * <ul>
 *   <li>{@link #PRICE_LORE} —— 是否为已上架交易行的物品显示「价格」lore
 *       （虚 lore：客户端 tooltip 实时渲染，不写入物品 NBT；该开关随 SyncLoreRulesPacket 下发）。</li>
 * </ul>
 */
public final class DnGameRules {

    /** 交易行价格 lore 开关（默认开启；按存档生效）。 */
    public static final GameRules.Key<GameRules.BooleanValue> PRICE_LORE = GameRules.register(
            "dnPriceLore", GameRules.Category.MISC, GameRules.BooleanValue.create(true));

    private DnGameRules() {
    }

    /** 触发类加载并注册 gamerule（在 mod 初始化早期调用；重复调用安全）。 */
    public static void init() {
        // 引用常量即完成注册；此处仅显式触发类初始化，避免被编译器优化掉。
        if (PRICE_LORE == null) {
            throw new IllegalStateException("dnPriceLore gamerule 注册失败");
        }
    }

    /** 玩家所在世界的价格 lore 开关（无法判定时按默认开启）。 */
    public static boolean priceLoreEnabled(ServerPlayer player) {
        try {
            return player.serverLevel().getGameRules().getBoolean(PRICE_LORE);
        } catch (Throwable t) {
            return true;
        }
    }
}
