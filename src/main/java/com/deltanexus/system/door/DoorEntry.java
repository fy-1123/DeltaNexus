package com.deltanexus.system.door;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * 一扇「受管门」的登记项（0.6.0Beta B2，用户 m00441 批次纪律）。
 *
 * <p>存于 {@code saves/<世界>/deltanexus/doors.json}，只记「哪扇门 + 认哪些卡」，
 * <b>绝不记开/关状态</b>——开关是原版方块状态（{@code DoorBlock.OPEN}），
 * 崩服后天然是关着的，不需要额外复位逻辑。</p>
 *
 * <p>坐标一律存<b>下半块</b>（{@code DoubleBlockHalf.LOWER}）：玩家可能点上半块，
 * 拦截时先归一再查表。</p>
 */
public final class DoorEntry {

    /** 维度 id（{@code minecraft:overworld} / {@code deltanexus:match_raid_demo}）。 */
    public final String dimension;

    /** 门的下半块坐标。 */
    public final int x;
    public final int y;
    public final int z;

    /** 认哪些卡（<b>任一</b>即可）；空表示「只有管理员 {@code /dn door unlock} 能开」。 */
    public final List<String> cards;

    /**
     * 是否「只认一次性卡」。
     *
     * <p>对应 {@code docs/0.6.0REBUILD-PLAN.md} §6-5 的「是否需一次性」：为 true 时
     * 卡来源查找<b>只看第 ③④ 级</b>（钥匙包·一次性 / 背包·一次性），耐久卡与永久卡一律不认。
     * 用途是「一次性通行证专用门」——过了就作废，拿永久卡来刷也不行。</p>
     */
    public final boolean onceOnly;

    public DoorEntry(String dimension, int x, int y, int z, List<String> cards, boolean onceOnly) {
        this.dimension = dimension == null || dimension.isBlank() ? "minecraft:overworld" : dimension.trim();
        this.x = x;
        this.y = y;
        this.z = z;
        this.cards = cards == null ? new ArrayList<>() : new ArrayList<>(cards);
        this.onceOnly = onceOnly;
    }

    /** @return 下半块坐标 */
    public BlockPos pos() {
        return new BlockPos(x, y, z);
    }

    /** @return 表键（{@code 维度|x,y,z}），与 {@link DoorWorldStore#doorAt} 用同一格式 */
    public String key() {
        return keyOf(dimension, x, y, z);
    }

    /** @return 该门是否认这张卡 */
    public boolean accepts(String cardId) {
        if (cardId == null || cardId.isBlank()) {
            return false;
        }
        for (String id : cards) {
            if (id != null && id.equalsIgnoreCase(cardId.trim())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 拼表键。
     *
     * @param dimension 维度 id
     * @param pos       下半块坐标
     * @return {@code 维度|x,y,z}
     */
    public static String keyOf(String dimension, BlockPos pos) {
        return keyOf(dimension, pos.getX(), pos.getY(), pos.getZ());
    }

    /**
     * 拼表键。
     *
     * @param dimension 维度 id
     * @param x         X
     * @param y         Y
     * @param z         Z
     * @return {@code 维度|x,y,z}
     */
    public static String keyOf(String dimension, int x, int y, int z) {
        String dim = dimension == null || dimension.isBlank() ? "minecraft:overworld" : dimension.trim();
        return dim + "|" + x + "," + y + "," + z;
    }
}
