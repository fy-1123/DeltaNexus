package com.deltanexus.system.server;

import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * 服务端反馈助手（0.5.1Beta）：统一「快捷栏提示 / 聊天栏提示」两条输出路径。
 *
 * <p>此前 msg/chat/notifyTarget 三份私有助手与若干处内联 {@code displayClientMessage} 各自为政，
 * 提示风格与目标玩家为 null 时的行为不一致；此处收敛为单一入口，语义与原先完全一致：
 * 快捷栏提示（{@code actionBar=true}）与聊天栏提示（{@code actionBar=false}）。</p>
 *
 * <p>玩家为 {@code null} 时静默忽略（原先各助手在 {@code player == null} 时直接返回或 NPE，
 * 见 {@link #hotbar} 的说明）。</p>
 */
public final class ServerFeedback {

    private ServerFeedback() {
    }

    /** 快捷栏（actionBar）提示：{@code player.displayClientMessage(Component.translatable(key, args), true)}。 */
    public static void hotbar(@Nullable ServerPlayer player, String key, Object... args) {
        if (player != null) {
            player.displayClientMessage(Component.translatable(key, args), true);
        }
    }

    /** 聊天栏提示：{@code player.displayClientMessage(Component.translatable(key, args), false)}。 */
    public static void chat(@Nullable ServerPlayer player, String key, Object... args) {
        if (player != null) {
            player.displayClientMessage(Component.translatable(key, args), false);
        }
    }

    /** 快捷栏（actionBar）提示：直接发送已构造好的文本（用于 {@code Component.literal} 拼接场景）。 */
    public static void hotbarLiteral(@Nullable ServerPlayer player, Component text) {
        if (player != null) {
            player.displayClientMessage(text, true);
        }
    }
}
