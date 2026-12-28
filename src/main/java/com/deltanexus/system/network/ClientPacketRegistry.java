package com.deltanexus.system.network;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * 客户端 S2C 包处理注册桥（31 期 P1，依赖分层）。
 *
 * <p>公共 {@code network.packet} 包不再直接 import {@code client.*} 状态/界面类：
 * 每个 S2C 包只负责 {@link #dispatch(Object)} 把解码后的消息转交出去，
 * 具体处理逻辑由客户端侧（{@code client.ClientPacketHandlers}）在启动时通过
 * {@link #register(Class, Consumer)} 登记。专用服务端不登记任何处理器，也不会走到这里
 * （{@code DnPacket.runOnClient} 已用 {@code DistExecutor.unsafeRunWhenOn(CLIENT, ...)} 包住）。</p>
 */
public final class ClientPacketRegistry {

    private static final Logger LOGGER = LoggerFactory.getLogger("deltanexus-network");

    private static final Map<Class<?>, Consumer<Object>> HANDLERS = new ConcurrentHashMap<>();

    private ClientPacketRegistry() {
    }

    /** 登记某个 S2C 包类型的客户端处理逻辑。 */
    @SuppressWarnings("unchecked")
    public static <T> void register(Class<T> type, Consumer<T> handler) {
        if (type == null || handler == null) {
            throw new IllegalArgumentException("type and handler must not be null");
        }
        HANDLERS.put(type, (Consumer<Object>) handler);
    }

    /** 把一条已解码的 S2C 消息交给已登记的客户端处理逻辑；未登记时只记警告。 */
    @SuppressWarnings("unchecked")
    public static <T> void dispatch(T message) {
        if (message == null) {
            return;
        }
        Consumer<Object> handler = HANDLERS.get(message.getClass());
        if (handler == null) {
            LOGGER.warn("[DN] 客户端未注册 S2C 处理器：{}", message.getClass().getName());
            return;
        }
        ((Consumer<T>) (Consumer<?>) handler).accept(message);
    }

    /** 清空登记表（测试 / 客户端重载用）。 */
    public static void clear() {
        HANDLERS.clear();
    }
}
