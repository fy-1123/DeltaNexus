package com.deltanexus.system.door;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 门禁的交互与生命周期事件（0.6.0Beta B2）。
 *
 * <p>三件事：</p>
 * <ol>
 *   <li>{@link #onRightClickBlock}——右键受管门：查卡、消耗、开门、记状态；</li>
 *   <li>{@link #onLivingDrops} / {@link #onPlayerClone} / {@link #onLogin}——钥匙包<b>死亡不掉</b>
 *       （§5 第 2 条）；</li>
 *   <li>战局结束时清门状态 —— 挂在 {@code MatchEvents} 的 raid ENDED 分支，不在本类。</li>
 * </ol>
 *
 * <p><b>为什么拦 {@code RightClickBlock} 而不是给门换方块</b>：{@code REF-KEYACCESS.md} §9.2 明确
 * 「不做新方块」，门就是原版门；{@code docs/0.6.0REBUILD-PLAN.md} §5 第 25 条也定了「坐标表 +
 * 只在战局维度内生效」。所以判定入口只有一个：这个事件。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID)
public final class DoorEvents {

    /** 死亡时暂存的钥匙包（UUID → 物品堆列表），重生/登录时归还。 */
    private static final Map<UUID, List<ItemStack>> KEPT_PACKS = new ConcurrentHashMap<>();

    private DoorEvents() {
    }

    // ------------------------------------------------------------------
    // 右键门
    // ------------------------------------------------------------------

    /**
     * 右键受管门。
     *
     * <p>优先级 {@code HIGHEST}：必须抢在 {@code DoorBlock#use}（原版在
     * {@code BlockState#use} 里被调用，javap 顺序 {@code RightClickBlock(41)} → {@code use(259)}）
     * 之前拦下来，否则木头门会被原版直接打开。</p>
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) {
            return;
        }
        Level level = event.getLevel();
        if (level.isClientSide || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        if (!DoorStateService.isDoor(state)) {
            return;
        }
        BlockPos lower = DoorStateService.lowerHalf(level, pos);
        if (lower == null) {
            return;
        }
        String dimension = serverLevel.dimension().location().toString();
        DoorWorldStore store = DoorManager.world(serverLevel);
        DoorEntry entry = store.doorAt(dimension, lower.getX(), lower.getY(), lower.getZ());
        if (entry == null) {
            // 不受管的门：交还原版（普通门照常开关）
            return;
        }
        // 受管门：一律由我们处理，绝不让原版顺手打开
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        handleDoor(player, serverLevel, lower, entry, store);
    }

    /**
     * 受管门的刷卡流程。
     *
     * @param player 玩家
     * @param level  服务端世界
     * @param lower  下半块坐标
     * @param entry  门登记项
     * @param store  门配置
     */
    private static void handleDoor(ServerPlayer player, ServerLevel level, BlockPos lower,
                                   DoorEntry entry, DoorWorldStore store) {
        Optional<MatchInstance> match = MatchManager.byPlayer(player.getUUID());
        if (match.isEmpty() || !(match.get() instanceof RaidMatchInstance raid)) {
            // §5 第 1 条：门禁是战局子系统，不在战局里刷卡无效
            player.displayClientMessage(
                    Component.translatable("msg.dn.door.not_in_raid").withStyle(ChatFormatting.RED), true);
            return;
        }
        String key = entry.key();
        if (DoorStateService.isOpened(raid.id(), key)) {
            // 本战局已经开过：谁都能过（§5 第 1 条「门状态战局级共享」）
            DoorStateService.setDoorOpen(level, lower, true);
            return;
        }
        String used = DoorKeyPackService.consumeCardFor(player, entry, store::card);
        if (used == null) {
            player.displayClientMessage(
                    Component.translatable("msg.dn.door.locked").withStyle(ChatFormatting.RED), true);
            level.playSound(null, lower, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 0.8F, 0.7F);
            return;
        }
        DoorStateService.markOpened(raid.id(), key);
        DoorStateService.setDoorOpen(level, lower, true);
        player.displayClientMessage(
                Component.translatable("msg.dn.door.opened", used).withStyle(ChatFormatting.GREEN), true);
    }

    // ------------------------------------------------------------------
    // 死亡不掉钥匙包
    // ------------------------------------------------------------------

    /**
     * 死亡时把钥匙包从掉落列表里摘出来（§5 第 2 条「死亡不掉」）。
     *
     * <p>优先级 {@code HIGHEST}：要在其它按掉落物做文章的处理器之前拿到原始列表。</p>
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        List<ItemStack> kept = new ArrayList<>();
        event.getDrops().removeIf(entity -> {
            ItemStack stack = entity.getItem();
            if (!KeyPackItem.isKeyPack(stack)) {
                return false;
            }
            kept.add(stack.copy());
            return true;
        });
        if (!kept.isEmpty()) {
            KEPT_PACKS.put(player.getUUID(), kept);
        }
    }

    /**
     * 重生时把钥匙包还回去。
     *
     * <p>只在 {@code isWasDeath()} 时还：维度切换也会触发 Clone，那种情况物品本来就在身上，
     * 再塞一份就是复制。</p>
     */
    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        if (!event.isWasDeath()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        List<ItemStack> kept = KEPT_PACKS.remove(player.getUUID());
        if (kept == null || kept.isEmpty()) {
            return;
        }
        for (ItemStack stack : kept) {
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
        }
    }

    /**
     * 登录兜底：服务器在死亡到重生之间崩了，钥匙包也不会丢。
     */
    @SubscribeEvent
    public static void onLogin(PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        List<ItemStack> kept = KEPT_PACKS.remove(player.getUUID());
        if (kept == null || kept.isEmpty()) {
            return;
        }
        for (ItemStack stack : kept) {
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
        }
    }

    /** @return 当前暂存了几份（诊断用） */
    public static int keptCount() {
        return KEPT_PACKS.size();
    }

    /** 测试用：清空暂存。 */
    public static void clearKept() {
        KEPT_PACKS.clear();
    }
}
