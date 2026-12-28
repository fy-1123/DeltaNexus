package com.deltanexus.system.network;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * 31期 P2：C2S 包 → 服务端处理器的分发注册表。
 *
 * <p>网络包只负责编解码与转发；真正的业务逻辑在 {@code server.handler} 下的各处理器里，
 * 由 {@code server.handler.ServerHandlers.register()} 统一登记。</p>
 */
public final class ServerPacketRegistry {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<Class<?>, BiConsumer<Object, ServerPlayer>> HANDLERS = new ConcurrentHashMap<>();

    private ServerPacketRegistry() {
    }

    public static <T> void register(Class<T> type, BiConsumer<T, ServerPlayer> handler) {
        HANDLERS.put(type, (msg, player) -> handler.accept(type.cast(msg), player));
    }

    public static void dispatch(Object msg, ServerPlayer player) {
        BiConsumer<Object, ServerPlayer> handler = HANDLERS.get(msg.getClass());
        if (handler == null) {
            LOGGER.warn("No server handler registered for {}", msg.getClass().getName());
            return;
        }
        handler.accept(msg, player);
    }

    public static void clear() {
        HANDLERS.clear();
    }

    public static int size() {
        return HANDLERS.size();
    }
}
