package com.deltanexus.system.network.packet;

import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import com.deltanexus.system.compat.dfs.DfsWorkbenchConfig;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：修改 DFS 联动配置（0.6.0Beta 起是改枪台兑换规则，0.6.23 起并入「三角联结」四个开关）。
 *
 * <p>八个字段一次全传（而不是「改哪项传哪项」）：界面上这些项是一起显示的，
 * 分开传会让「保存」变成多条独立请求，中途失败就出现半新半旧的状态。
 * 全量覆盖语义与 {@link C2SSetLootTableFieldsPacket} 一致。</p>
 *
 * <p>服务端把值交给 {@link DfsWorkbenchConfig#save} 与 {@link DfsLinkConfig#save} ——
 * 它们内部夹取到合法区间、更新内存值（Mixin 立刻读到新值，即「热重载」）并防反跳写盘。</p>
 */
public class C2SSetDfsWorkbenchConfigPacket {

    public final boolean enabled;
    public final double exchangeGain;
    public final double sacrificePercent;
    public final double improvePercent;

    /** dfs_link.json 四个开关（语义同 {@link DfsLinkConfig.Rules}）。 */
    public final boolean raidEnabled;
    public final boolean homeTakeover;
    public final boolean specialOpsDisabled;
    public final boolean unlimitedReselect;

    public C2SSetDfsWorkbenchConfigPacket(boolean enabled, double exchangeGain, double sacrificePercent,
                                           double improvePercent, boolean raidEnabled, boolean homeTakeover,
                                           boolean specialOpsDisabled, boolean unlimitedReselect) {
        this.enabled = enabled;
        this.exchangeGain = exchangeGain;
        this.sacrificePercent = sacrificePercent;
        this.improvePercent = improvePercent;
        this.raidEnabled = raidEnabled;
        this.homeTakeover = homeTakeover;
        this.specialOpsDisabled = specialOpsDisabled;
        this.unlimitedReselect = unlimitedReselect;
    }

    public static void encode(C2SSetDfsWorkbenchConfigPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.enabled);
        buf.writeDouble(msg.exchangeGain);
        buf.writeDouble(msg.sacrificePercent);
        buf.writeDouble(msg.improvePercent);
        buf.writeBoolean(msg.raidEnabled);
        buf.writeBoolean(msg.homeTakeover);
        buf.writeBoolean(msg.specialOpsDisabled);
        buf.writeBoolean(msg.unlimitedReselect);
    }

    public static C2SSetDfsWorkbenchConfigPacket decode(FriendlyByteBuf buf) {
        return new C2SSetDfsWorkbenchConfigPacket(buf.readBoolean(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
                buf.readBoolean());
    }

    public static void handle(C2SSetDfsWorkbenchConfigPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            boolean ok = apply(player, msg);
            // 无论成败都回一份新快照：界面用它刷新，玩家也能立刻看到「到底存成了什么」。
            PacketHandler.sendToPlayer(player, S2CDfsWorkbenchConfigPacket.ofCurrent(
                    PermissionManager.canUseFeatures(player) && player.hasPermissions(2)));
            if (!ok) {
                return;
            }
        });
    }

    /**
     * 落盘并立刻生效（抽成静态方法便于 GameTest 直接调用，不走网络）。
     *
     * @return 是否有权限并成功写入
     */
    public static boolean apply(ServerPlayer player, C2SSetDfsWorkbenchConfigPacket msg) {
        if (player == null || msg == null) {
            return false;
        }
        if (!PermissionManager.canUseFeatures(player) || !player.hasPermissions(2)) {
            player.sendSystemMessage(Component.translatable("msg.dn.dfs.workbench.no_permission"));
            return false;
        }
        DfsWorkbenchConfig.save(new DfsWorkbenchConfig.Rules(msg.enabled, msg.exchangeGain,
                msg.sacrificePercent, msg.improvePercent));
        DfsLinkConfig.save(new DfsLinkConfig.Rules(msg.raidEnabled, msg.homeTakeover,
                msg.specialOpsDisabled, msg.unlimitedReselect));
        player.sendSystemMessage(Component.translatable("msg.dn.dfs.workbench.saved"));
        return true;
    }
}
