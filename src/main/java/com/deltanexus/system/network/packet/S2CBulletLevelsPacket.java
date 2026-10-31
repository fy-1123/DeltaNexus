package com.deltanexus.system.network.packet;

import com.deltanexus.system.client.ClientBulletState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：子弹选择状态同步（W7 模块四；W13 #7 起带弹种维度）。
 *
 * <p>把「玩家当前选中的子弹」与「背包里实际可用的弹药」下发给客户端，供子弹切换 HUD
 * （{@code BulletLevelHudOverlay}）、切换按键与 R 键轮盘使用。可用集合只包含背包里真实存在弹药的
 * 条目，HUD/按键/轮盘都基于它，不会出现「切到没有的弹」。</p>
 *
 * <p><b>W13 #7</b>：弹药身份是 {@code (弹种 id, 等级)}。TACZ 的所有弹药共用物品 {@code tacz:ammo}，
 * 真正区分弹种的是 TACZ 的 AmmoId（如 {@code tacz:308}）；因此本包同时下发：
 * <ul>
 *   <li>{@link #ammoIds}/{@link #ammoLevels}：并行数组，每条 = 可用的一种「弹种 × 等级」；</li>
 *   <li>{@link #selectedAmmoId}：当前选中弹种（空串 = 旧语义，只按等级）；</li>
 *   <li>{@link #availableLevels}：可用等级（去重，保留给只关心等级的旧代码）。</li>
 * </ul>
 * 旧版服务端（不下发弹种）走 {@link #S2CBulletLevelsPacket(int, int[])} 构造器，客户端自动降级为按等级。</p>
 *
 * <p>下发时机：登录、选择变化、背包弹药构成变化（服务端每 20 tick 比对一次）。</p>
 */
public class S2CBulletLevelsPacket {

    /** 单包最多携带的条数（防恶意包/内存）。 */
    public static final int MAX_ENTRIES = 64;

    /** 玩家当前选中的子弹等级（1..16；0 = 无）。 */
    public final int selectedLevel;
    /** 玩家当前选中的弹种 id（空串 = 未指定，按等级旧语义）。 */
    public final String selectedAmmoId;
    /** 背包内可用的等级（升序、去重；可为空数组）。 */
    public final int[] availableLevels;
    /** 与 {@link #ammoLevels} 并行的弹种 id（可为空数组 = 旧数据）。 */
    public final String[] ammoIds;
    /** 与 {@link #ammoIds} 并行的等级（可为空数组 = 旧数据）。 */
    public final int[] ammoLevels;

    /** 兼容构造器：只同步等级（旧协议语义）。 */
    public S2CBulletLevelsPacket(int selectedLevel, int[] availableLevels) {
        this(selectedLevel, "", new String[0], new int[0], availableLevels);
    }

    /**
     * 完整构造器（W13 #7）。
     *
     * @param selectedLevel   当前选中等级
     * @param selectedAmmoId  当前选中弹种 id（null → 空串）
     * @param ammoIds         可用弹种 id 数组
     * @param ammoLevels      与 {@code ammoIds} 并行的等级数组
     * @param availableLevels 可用等级（去重；null → 空）
     */
    public S2CBulletLevelsPacket(int selectedLevel, String selectedAmmoId, String[] ammoIds,
                                 int[] ammoLevels, int[] availableLevels) {
        this.selectedLevel = selectedLevel;
        this.selectedAmmoId = selectedAmmoId == null ? "" : selectedAmmoId;
        this.availableLevels = availableLevels == null ? new int[0] : availableLevels.clone();
        int count = ammoIds == null || ammoLevels == null ? 0 : Math.min(ammoIds.length, ammoLevels.length);
        count = Math.max(0, Math.min(count, MAX_ENTRIES));
        this.ammoIds = new String[count];
        this.ammoLevels = new int[count];
        for (int i = 0; i < count; i++) {
            this.ammoIds[i] = ammoIds[i] == null ? "" : ammoIds[i];
            this.ammoLevels[i] = ammoLevels[i];
        }
    }

    public static void encode(S2CBulletLevelsPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.selectedLevel);
        buf.writeUtf(msg.selectedAmmoId);
        buf.writeVarInt(msg.availableLevels.length);
        for (int level : msg.availableLevels) {
            buf.writeVarInt(level);
        }
        buf.writeVarInt(msg.ammoIds.length);
        for (int i = 0; i < msg.ammoIds.length; i++) {
            buf.writeUtf(msg.ammoIds[i]);
            buf.writeVarInt(msg.ammoLevels[i]);
        }
    }

    public static S2CBulletLevelsPacket decode(FriendlyByteBuf buf) {
        int selected = buf.readVarInt();
        String selectedAmmoId = buf.readUtf(64);
        int size = buf.readVarInt();
        int levelCount = Math.max(0, Math.min(size, MAX_ENTRIES));
        int[] levels = new int[levelCount];
        for (int i = 0; i < levelCount; i++) {
            levels[i] = buf.readVarInt();
        }
        int ammoSize = buf.readVarInt();
        int ammoCount = Math.max(0, Math.min(ammoSize, MAX_ENTRIES));
        String[] ammoIds = new String[ammoCount];
        int[] ammoLevels = new int[ammoCount];
        for (int i = 0; i < ammoCount; i++) {
            ammoIds[i] = buf.readUtf(64);
            ammoLevels[i] = buf.readVarInt();
        }
        return new S2CBulletLevelsPacket(selected, selectedAmmoId, ammoIds, ammoLevels, levels);
    }

    public static void handle(S2CBulletLevelsPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientBulletState.update(msg.selectedLevel, msg.selectedAmmoId,
                msg.availableLevels, msg.ammoIds, msg.ammoLevels));
    }
}
