package com.deltanexus.system.loot;

import javax.annotation.Nullable;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.api.ILootBinding;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import net.minecraftforge.common.capabilities.CapabilityToken;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 方块实体的「战利品绑定」能力挂载器（0.6.0 重建计划 §5 第 3 条 / §8 B1）。
 *
 * <p><b>为什么挂在方块实体上</b>：绑定关系必须跟着方块走。挂成 Forge capability 后，
 * {@code BlockEntity#saveAdditional} 会把数据写进 NBT 的 {@code ForgeCaps} 段
 * （{@code serializeCaps()}），{@code BlockEntity#load} 会再读回来（{@code deserializeCaps()}），
 * 于是克隆方块、结构方块复制粘贴、搬世界、{@code /setblock ... {ForgeCaps:...}} 全部自动生效，
 * 不需要任何全局索引，也不需要自建网络同步。</p>
 *
 * <p><b>覆盖范围</b>：本能力挂在<b>所有</b>方块实体上（{@code AttachCapabilitiesEvent<BlockEntity>}），
 * 未绑定方块的 provider 序列化为空 {@link CompoundTag}（{@code ForgeCaps} 段只有一个空对象，
 * 体积可忽略）；只有带方块实体的方块能被绑定，石头/泥土/玻璃这类方块<b>没有</b>承载位置。</p>
 *
 * <p><b>写盘约定</b>：capability 的修改<b>不会</b>自动标脏方块实体。任何写入都必须由调用方
 * （{@link LootBinding} 门面）在同一处补 {@code BlockEntity#setChanged()}，否则数据只在内存里，
 * 存档重进就丢。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID)
public final class LootBindingCapability {

    /** capability 的注册 id（写进 NBT 的 {@code ForgeCaps} 键）。 */
    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(DeltaNexus.MODID, "loot_binding");

    /** 能力句柄（与 {@link com.deltanexus.system.capability.CapabilityAttacher#PLAYER_DATA} 同款写法）。 */
    public static final Capability<ILootBinding> LOOT_BINDING =
            CapabilityManager.get(new CapabilityToken<>() { });

    private LootBindingCapability() {
    }

    /** MOD 总线：注册能力类型（必须先注册，GameTest 期才拿得到实例）。 */
    @Mod.EventBusSubscriber(modid = DeltaNexus.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static class Register {
        @SubscribeEvent
        public static void onRegisterCapabilities(RegisterCapabilitiesEvent event) {
            event.register(ILootBinding.class);
        }
    }

    /**
     * FORGE 总线：给每个方块实体挂一个绑定能力容器。
     *
     * <p>泛型写成 {@code BlockEntity} 即可覆盖全部方块实体类型——Forge 按事件实际类型
     * 匹配监听器，不需要逐个方块实体类型挂。</p>
     *
     * @param event 能力挂载事件
     */
    @SubscribeEvent
    public static void onAttachCapability(AttachCapabilitiesEvent<BlockEntity> event) {
        if (event == null) {
            return;
        }
        BlockEntity be = event.getObject();
        if (be == null) {
            return;
        }
        // 同一方块实体可能被多次挂载（区块重载后 reviveCaps），加过的就跳过。
        if (event.getCapabilities().containsKey(ID)) {
            return;
        }
        event.addCapability(ID, new Impl());
    }

    /**
     * 取某个方块实体上的战利品绑定数据。
     *
     * @param be 方块实体（null → null）
     * @return 绑定数据；方块实体不支持该能力时返回 {@code null}
     */
    @Nullable
    public static ILootBinding of(@Nullable BlockEntity be) {
        if (be == null) {
            return null;
        }
        return be.getCapability(LOOT_BINDING).orElse(null);
    }

    // ------------------------------------------------------------------
    // 实现
    // ------------------------------------------------------------------

    /**
     * 绑定数据的实际载体（每方块实体一个）。
     *
     * <p>序列化键：{@code table}（表 id）、{@code open_mode}（direct/lock/decrypt）、
     * {@code generated}（旧「已发放」诊断位，保留兼容 {@code /dn loot info}）。</p>
     */
    public static final class Impl implements ILootBinding, ICapabilityProvider {

        /** NBT 键：绑定的战利品表 id。 */
        public static final String KEY_TABLE = "table";
        /** NBT 键：打开方式。 */
        public static final String KEY_OPEN_MODE = "open_mode";
        /** NBT 键：旧「已发放」诊断标记。 */
        public static final String KEY_GENERATED = "generated";

        private final LazyOptional<ILootBinding> lazy = LazyOptional.of(() -> this);

        private String tableId = "";
        private LootOpenMode openMode = LootOpenMode.DIRECT;
        private boolean generated;

        @Override
        public String tableId() {
            return tableId == null ? "" : tableId;
        }

        @Override
        public void setTableId(String tableId) {
            String value = tableId == null ? "" : tableId.trim();
            this.tableId = value;
            if (value.isEmpty()) {
                // 解绑时一并把打开方式与诊断位复位，避免「没绑定却要求开锁」的悬空状态。
                this.openMode = LootOpenMode.DIRECT;
                this.generated = false;
            }
        }

        @Override
        public LootOpenMode openMode() {
            return openMode == null ? LootOpenMode.DIRECT : openMode;
        }

        @Override
        public void setOpenMode(LootOpenMode mode) {
            this.openMode = mode == null ? LootOpenMode.DIRECT : mode;
        }

        /** @return 旧「已发放」诊断标记（仅 {@code /dn loot info} 使用） */
        public boolean generated() {
            return generated;
        }

        /**
         * @param generated 旧「已发放」诊断标记
         */
        public void setGenerated(boolean generated) {
            this.generated = generated;
        }

        @Override
        public boolean isEmpty() {
            return tableId().isEmpty() && openMode() == LootOpenMode.DIRECT && !generated;
        }

        @Override
        public CompoundTag serializeNBT() {
            // 关键约束：CompoundTag.put(String, Tag) 传 null 会抛 IllegalArgumentException，
            // 因此无数据时必须返回空 CompoundTag，绝不能返回 null。
            CompoundTag tag = new CompoundTag();
            if (tableId().isEmpty()) {
                return tag;
            }
            tag.putString(KEY_TABLE, tableId());
            tag.putString(KEY_OPEN_MODE, openMode().id());
            if (generated) {
                tag.putBoolean(KEY_GENERATED, true);
            }
            return tag;
        }

        @Override
        public void deserializeNBT(CompoundTag tag) {
            if (tag == null) {
                tableId = "";
                openMode = LootOpenMode.DIRECT;
                generated = false;
                return;
            }
            String table = tag.getString(KEY_TABLE);
            tableId = table == null ? "" : table.trim();
            openMode = LootOpenMode.byId(tag.getString(KEY_OPEN_MODE));
            generated = tag.getBoolean(KEY_GENERATED);
            if (tableId.isEmpty()) {
                openMode = LootOpenMode.DIRECT;
                generated = false;
            }
        }

        @Override
        public <T> LazyOptional<T> getCapability(Capability<T> cap, @Nullable Direction side) {
            return LOOT_BINDING.orEmpty(cap, lazy);
        }
    }
}
