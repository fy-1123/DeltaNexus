package com.deltanexus.system.loot;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 战利品方块绑定数据（0.6.0Beta W9，v3：世界存档 SavedData）。
 *
 * <p>每个 {@link ServerLevel} 一份，存档名 {@value #DATA_NAME}，存两份数据：</p>
 * <ul>
 *   <li>{@code links}：方块坐标 → 战利品表 id（右键绑定器写入）；</li>
 *   <li>{@code generated}：已经发放过战利品的方块坐标（旧版容器「只生成一次」语义，
 *       由容器/方块路径写入）。</li>
 * </ul>
 *
 * <p>跨重启持久：数据由 {@code level.getDataStorage().computeIfAbsent(...)} 载入，
 * 每次改动 {@link #setDirty()} 后由原版在区块保存时写回
 * {@code <world>/data/deltanexus_loot_links.dat}。</p>
 */
public final class LootLinkData extends SavedData {

    /** 存档数据名（{@code <world>/data/<name>.dat}）。 */
    public static final String DATA_NAME = "deltanexus_loot_links";

    private static final String KEY_LINKS = "links";
    private static final String KEY_GENERATED = "generated";
    private static final String KEY_X = "x";
    private static final String KEY_Y = "y";
    private static final String KEY_Z = "z";
    private static final String KEY_TABLE = "table";

    /** 坐标 → 表 id（插入序，便于诊断）。 */
    private final Map<BlockPos, String> links = new LinkedHashMap<>();

    /** 已生成过战利品的方块坐标。 */
    private final Set<BlockPos> generated = new LinkedHashSet<>();

    /** 空数据（无 level 时的降级对象，不持久）。 */
    public LootLinkData() {
    }

    /**
     * 取某个服务端世界的绑定数据（首次访问自动创建）。
     *
     * @param level 服务端世界（null → 返回一个不持久的内存对象，避免 NPE）
     * @return 绑定数据
     */
    public static LootLinkData get(ServerLevel level) {
        if (level == null) {
            return new LootLinkData();
        }
        try {
            return level.getDataStorage().computeIfAbsent(LootLinkData::load, LootLinkData::new,
                    DATA_NAME);
        } catch (RuntimeException e) {
            com.deltanexus.system.DeltaNexus.LOGGER.warn("[DN] 战利品方块绑定数据装载失败，使用临时内存数据：{}",
                    e.toString());
            return new LootLinkData();
        }
    }

    /**
     * 从存档 NBT 反序列化。
     *
     * @param tag 存档标签
     * @return 数据对象
     */
    public static LootLinkData load(CompoundTag tag) {
        LootLinkData data = new LootLinkData();
        if (tag == null) {
            return data;
        }
        ListTag linkList = tag.getList(KEY_LINKS, Tag.TAG_COMPOUND);
        for (int i = 0; i < linkList.size(); i++) {
            CompoundTag entry = linkList.getCompound(i);
            String table = entry.getString(KEY_TABLE);
            if (table.isEmpty()) {
                continue;
            }
            data.links.put(readPos(entry), table);
        }
        ListTag generatedList = tag.getList(KEY_GENERATED, Tag.TAG_COMPOUND);
        for (int i = 0; i < generatedList.size(); i++) {
            data.generated.add(readPos(generatedList.getCompound(i)));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag linkList = new ListTag();
        for (Map.Entry<BlockPos, String> entry : links.entrySet()) {
            CompoundTag one = writePos(entry.getKey());
            one.putString(KEY_TABLE, entry.getValue());
            linkList.add(one);
        }
        tag.put(KEY_LINKS, linkList);
        ListTag generatedList = new ListTag();
        for (BlockPos pos : generated) {
            generatedList.add(writePos(pos));
        }
        tag.put(KEY_GENERATED, generatedList);
        return tag;
    }

    private static BlockPos readPos(CompoundTag tag) {
        return new BlockPos(tag.getInt(KEY_X), tag.getInt(KEY_Y), tag.getInt(KEY_Z));
    }

    private static CompoundTag writePos(BlockPos pos) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(KEY_X, pos.getX());
        tag.putInt(KEY_Y, pos.getY());
        tag.putInt(KEY_Z, pos.getZ());
        return tag;
    }

    /**
     * @param pos 方块坐标（null → null）
     * @return 绑定的表 id；未绑定返回 {@code null}
     */
    public String tableAt(BlockPos pos) {
        if (pos == null) {
            return null;
        }
        return links.get(pos.immutable());
    }

    /**
     * 写入 / 覆盖绑定。
     *
     * @param pos     方块坐标
     * @param tableId 表 id（非空）
     * @return 是否发生变化（未变化时不标脏）
     */
    public boolean putLink(BlockPos pos, String tableId) {
        if (pos == null || tableId == null || tableId.isEmpty()) {
            return false;
        }
        BlockPos key = pos.immutable();
        String old = links.put(key, tableId);
        if (tableId.equals(old)) {
            return false;
        }
        setDirty();
        return true;
    }

    /**
     * 移除绑定。
     *
     * @param pos 方块坐标
     * @return 是否原本存在绑定
     */
    public boolean removeLink(BlockPos pos) {
        if (pos == null) {
            return false;
        }
        if (links.remove(pos.immutable()) == null) {
            return false;
        }
        setDirty();
        return true;
    }

    /**
     * @return 只读快照（坐标 → 表 id）
     */
    public Map<BlockPos, String> links() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(links));
    }

    /**
     * @return 绑定数量
     */
    public int linkCount() {
        return links.size();
    }

    /**
     * @param pos 方块坐标
     * @return 是否已生成过战利品
     */
    public boolean isGenerated(BlockPos pos) {
        return pos != null && generated.contains(pos.immutable());
    }

    /**
     * 标记方块已生成过战利品。
     *
     * @param pos 方块坐标
     * @return 是否新标记
     */
    public boolean markGenerated(BlockPos pos) {
        if (pos == null) {
            return false;
        }
        if (!generated.add(pos.immutable())) {
            return false;
        }
        setDirty();
        return true;
    }

    /**
     * 清除「已生成」标记（rebind / 重置时使用）。
     *
     * @param pos 方块坐标
     * @return 是否原本有标记
     */
    public boolean clearGenerated(BlockPos pos) {
        if (pos == null) {
            return false;
        }
        if (!generated.remove(pos.immutable())) {
            return false;
        }
        setDirty();
        return true;
    }

    /**
     * 清空全部「已生成」标记（不影响绑定）。
     */
    public void clearAllGenerated() {
        if (generated.isEmpty()) {
            return;
        }
        generated.clear();
        setDirty();
    }
}
