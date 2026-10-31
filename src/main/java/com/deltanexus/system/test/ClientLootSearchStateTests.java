package com.deltanexus.system.test;

import java.util.ArrayList;
import java.util.List;

import com.deltanexus.system.client.loot.ClientLootSearchState;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 客户端战利品搜索状态回归测试（0.6.0Beta / W5-D）。
 *
 * <p>覆盖：进度写入与夹取、揭示快照的深拷贝/空值防御、{@link ClientLootSearchState#progressOf(int)}
 * 的三态语义（已揭示=1 / 当前搜索=实时进度 / 其余=0）、{@link ClientLootSearchState#hasAny()}
 * 与 {@link ClientLootSearchState#clear()} 的状态清理。</p>
 *
 * <p><b>为什么能放在服务端 GameTest 里跑</b>：{@code ClientLootSearchState} 虽然位于
 * {@code client.loot} 包，但类本身只引用 {@link ItemStack} 等通用类型、没有 {@code @OnlyIn}
 * 也没有任何客户端类引用，因此专服加载不会触发类初始化错误。真实渲染/发包路径由 W5-D 的
 * 手动联调覆盖，这里只测纯状态。</p>
 *
 * <p>每个用例开头都调 {@link ClientLootSearchState#clear()}，避免静态状态在测试间串味。</p>
 */
public class ClientLootSearchStateTests {

    public static void register() {
        GameTestRegistry.register(ClientLootSearchStateTests.class);
    }

    // ------------------------------------------------------------------
    // 进度
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void loot_search_state_progress_basics(GameTestHelper helper) {
        ClientLootSearchState.clear();
        ClientLootSearchState.setProgress(3, 0.25F);
        if (ClientLootSearchState.slotIndex() != 3) {
            helper.fail("slotIndex 应为 3，实际 " + ClientLootSearchState.slotIndex());
            return;
        }
        if (Math.abs(ClientLootSearchState.progress() - 0.25F) > 1.0E-4F) {
            helper.fail("progress 应为 0.25，实际 " + ClientLootSearchState.progress());
            return;
        }
        if (Math.abs(ClientLootSearchState.progressOf(3) - 0.25F) > 1.0E-4F) {
            helper.fail("progressOf(当前槽) 应等于实时进度");
            return;
        }
        if (ClientLootSearchState.progressOf(4) != 0.0F) {
            helper.fail("progressOf(非当前且未揭示) 应为 0");
            return;
        }
        if (!ClientLootSearchState.hasAny()) {
            helper.fail("有搜索会话时 hasAny 应为 true");
            return;
        }
        ClientLootSearchState.clear();
        // GameTest 必须显式 succeed()，否则会话会一直 tick 到超时（曾表现为 200 ticks 超时红）。
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void loot_search_state_progress_clamped(GameTestHelper helper) {
        ClientLootSearchState.clear();
        ClientLootSearchState.setProgress(1, 2.0F);
        if (ClientLootSearchState.progress() != 1.0F) {
            helper.fail("超过 1 的进度应夹到 1，实际 " + ClientLootSearchState.progress());
            return;
        }
        ClientLootSearchState.setProgress(1, -0.5F);
        if (ClientLootSearchState.progress() != 0.0F) {
            helper.fail("负数进度应夹到 0，实际 " + ClientLootSearchState.progress());
            return;
        }
        ClientLootSearchState.setProgress(1, Float.NaN);
        if (ClientLootSearchState.progress() != 0.0F) {
            helper.fail("NaN 进度应回退 0，实际 " + ClientLootSearchState.progress());
            return;
        }
        // 服务端用 slotIndex=-1 表示「无会话」：hasAny 不应因此为 true
        ClientLootSearchState.clear();
        ClientLootSearchState.setProgress(ClientLootSearchState.NO_SLOT, 0.0F);
        if (ClientLootSearchState.hasAny()) {
            helper.fail("slotIndex=-1 且未揭示任何槽位时 hasAny 应为 false");
            return;
        }
        ClientLootSearchState.clear();
        // GameTest 必须显式 succeed()，否则会话会一直 tick 到超时（曾表现为 200 ticks 超时红）。
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 揭示
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void loot_search_state_reveal_copies_and_filters(GameTestHelper helper) {
        ClientLootSearchState.clear();
        ItemStack diamond = new ItemStack(Items.DIAMOND, 3);
        List<ItemStack> input = new ArrayList<>();
        input.add(diamond);
        input.add(ItemStack.EMPTY);
        input.add(null);
        ClientLootSearchState.setReveal(5, input);

        List<ItemStack> revealed = ClientLootSearchState.revealed(5);
        if (revealed.size() != 1) {
            helper.fail("空堆/null 应被过滤，实际保留 " + revealed.size() + " 项");
            return;
        }
        if (revealed.get(0) == diamond) {
            helper.fail("揭示应保存副本而不是原对象");
            return;
        }
        if (!revealed.get(0).is(Items.DIAMOND) || revealed.get(0).getCount() != 3) {
            helper.fail("揭示物品内容错误: " + revealed.get(0));
            return;
        }
        if (!ClientLootSearchState.isRevealed(5)) {
            helper.fail("setReveal 后 isRevealed(5) 应为 true");
            return;
        }
        if (ClientLootSearchState.isRevealed(6)) {
            helper.fail("未揭示的槽位 isRevealed 应为 false");
            return;
        }
        if (!ClientLootSearchState.revealed(6).isEmpty()) {
            helper.fail("未揭示的槽位 revealed 应返回空列表");
            return;
        }
        if (ClientLootSearchState.revealed(6) == null) {
            helper.fail("revealed 绝不能返回 null");
            return;
        }
        // 揭示一个「已搜过但当前不在搜索」的槽位后，progressOf 应为 1
        if (ClientLootSearchState.progressOf(5) != 1.0F) {
            helper.fail("已揭示槽位的 progressOf 应为 1");
            return;
        }
        ClientLootSearchState.clear();
        // GameTest 必须显式 succeed()，否则会话会一直 tick 到超时（曾表现为 200 ticks 超时红）。
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void loot_search_state_reveal_null_list(GameTestHelper helper) {
        ClientLootSearchState.clear();
        ClientLootSearchState.setReveal(2, null);
        if (!ClientLootSearchState.isRevealed(2)) {
            helper.fail("setReveal(null) 仍应记为已揭示（空收获也是结果）");
            return;
        }
        if (!ClientLootSearchState.revealed(2).isEmpty()) {
            helper.fail("setReveal(null) 的揭示列表应为空");
            return;
        }
        ClientLootSearchState.clear();
        // GameTest 必须显式 succeed()，否则会话会一直 tick 到超时（曾表现为 200 ticks 超时红）。
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void loot_search_state_reveal_completes_current_slot(GameTestHelper helper) {
        ClientLootSearchState.clear();
        ClientLootSearchState.setProgress(7, 0.4F);
        ClientLootSearchState.setReveal(7, List.of(new ItemStack(Items.STONE)));
        if (ClientLootSearchState.progress() != 1.0F) {
            helper.fail("当前搜索槽被揭示后整体进度应为 1，实际 " + ClientLootSearchState.progress());
            return;
        }
        if (ClientLootSearchState.progressOf(7) != 1.0F) {
            helper.fail("当前搜索槽揭示后 progressOf 应为 1");
            return;
        }
        // 揭示别的槽位不应影响当前槽进度
        ClientLootSearchState.setProgress(3, 0.6F);
        ClientLootSearchState.setReveal(9, List.of(new ItemStack(Items.STONE)));
        if (Math.abs(ClientLootSearchState.progress() - 0.6F) > 1.0E-4F) {
            helper.fail("揭示其它槽位不应改写当前搜索进度");
            return;
        }
        if (ClientLootSearchState.progressOf(9) != 1.0F || ClientLootSearchState.progressOf(3) != 0.6F) {
            helper.fail("progressOf 三态语义不符合预期");
            return;
        }
        ClientLootSearchState.clear();
        // GameTest 必须显式 succeed()，否则会话会一直 tick 到超时（曾表现为 200 ticks 超时红）。
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 清理
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void loot_search_state_clear_resets_everything(GameTestHelper helper) {
        ClientLootSearchState.clear();
        ClientLootSearchState.setProgress(4, 0.8F);
        ClientLootSearchState.setReveal(1, List.of(new ItemStack(Items.DIAMOND)));
        ClientLootSearchState.setReveal(2, List.of(new ItemStack(Items.GOLD_INGOT)));
        if (!ClientLootSearchState.hasAny()) {
            helper.fail("准备阶段应有状态");
            return;
        }
        ClientLootSearchState.clear();
        if (ClientLootSearchState.slotIndex() != ClientLootSearchState.NO_SLOT) {
            helper.fail("clear 后 slotIndex 应为 -1");
            return;
        }
        if (ClientLootSearchState.progress() != 0.0F) {
            helper.fail("clear 后 progress 应为 0");
            return;
        }
        if (ClientLootSearchState.hasAny()) {
            helper.fail("clear 后 hasAny 应为 false");
            return;
        }
        if (ClientLootSearchState.isRevealed(1) || ClientLootSearchState.progressOf(1) != 0.0F) {
            helper.fail("clear 后揭示记录应全部清空");
            return;
        }
        ClientLootSearchState.clear();
        // GameTest 必须显式 succeed()，否则会话会一直 tick 到超时（曾表现为 200 ticks 超时红）。
        helper.succeed();
    }
}
