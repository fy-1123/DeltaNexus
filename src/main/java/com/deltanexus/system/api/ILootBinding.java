package com.deltanexus.system.api;

import com.deltanexus.system.loot.LootOpenMode;

import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.common.capabilities.ICapabilitySerializable;

/**
 * 方块实体的「战利品绑定」能力接口（对外 API，0.6.0 重建计划 §5 第 3 条）。
 *
 * <p>数据归属：<b>存在被绑定方块自己的方块实体里</b>，由 Forge 的
 * {@code BlockEntity#saveAdditional} 写进 {@code ForgeCaps}，随方块 NBT 序列化。
 * 因此克隆方块 / 搬世界 / 结构方块复制粘贴都会自动带上绑定，不需要任何全局索引。</p>
 *
 * <p>约定：{@link #tableId()} 返回空字符串表示「未绑定」；{@link #openMode()} 在未绑定时
 * 仍是 {@link LootOpenMode#DIRECT}（默认值），不额外用 null 表达。</p>
 */
public interface ILootBinding extends ICapabilitySerializable<CompoundTag> {

    /** @return 绑定的战利品表 id；未绑定返回空字符串（不会是 null） */
    String tableId();

    /**
     * 设置绑定的战利品表 id（只改数据，不负责 {@code setChanged()}）。
     *
     * @param tableId 表 id；null / 空白视为解绑
     */
    void setTableId(String tableId);

    /** @return 打开方式（未绑定时为 {@link LootOpenMode#DIRECT}） */
    LootOpenMode openMode();

    /**
     * 设置打开方式（只改数据，不负责 {@code setChanged()}）。
     *
     * @param mode 打开方式；null 视为 {@link LootOpenMode#DIRECT}
     */
    void setOpenMode(LootOpenMode mode);

    /** @return 是否既没有表 id 也没有非默认打开方式（可省略序列化） */
    boolean isEmpty();
}
