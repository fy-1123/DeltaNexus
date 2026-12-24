package com.deltanexus.system.client.map;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 地图全息预览的跨会话记忆（{@code config/deltanexus/core/map_preview.json}）。
 *
 * <p>2026-12-20 反馈 2 期第 2 条（用户原话「全息显示呢？」）：
 * 以前 {@code ClientMapConfigState} 的 {@code previewId} 只存在内存里，并且打开 J 面板回到首页
 * （{@code detailId=""}）就会被写成空串——一退出游戏 / 一开面板，地图全息就没了，
 * 玩家还以为这个功能消失了。</p>
 *
 * <p>这里只记「上一张看过哪张图」这一个字段，放在客户端配置目录；
 * 服务器里地图 id 本身是全局（{@code match/raids/*.json}），所以不需要按存档分文件。
 * 进入世界时 {@code ClientMapConfigState.onJoinedWorld()} 会读回它并请求一次列表。</p>
 */
public final class ClientMapPreviewConfig {

    private static final String FILE_NAME = "map_preview.json";

    private static boolean loaded;
    private static String previewMapId = "";

    private ClientMapPreviewConfig() {
    }

    /** 配置文件路径（{@code config/deltanexus/core/map_preview.json}）。 */
    public static Path path() {
        return ConfigPaths.standard().dir(ConfigPaths.Module.CORE).resolve(FILE_NAME);
    }

    /** @return 上一次记住的地图 id（空串 = 没有） */
    public static String previewMapId() {
        if (!loaded) {
            load();
        }
        return previewMapId;
    }

    /**
     * 记住当前预览的地图并落盘。
     *
     * @param id 地图 id；null / 空串表示清空
     */
    public static void savePreviewMapId(String id) {
        loaded = true;
        previewMapId = id == null ? "" : id;
        JsonObject root = new JsonObject();
        root.addProperty("preview_map_id", previewMapId);
        try {
            JsonConfigWriter.writeJsonNow(path(), root);
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 写入地图预览记忆 {} 失败：{}", path(), e.getMessage());
        }
    }

    private static void load() {
        loaded = true;
        Path file = path();
        if (!Files.exists(file)) {
            previewMapId = "";
            return;
        }
        try {
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            previewMapId = json.has("preview_map_id") ? json.get("preview_map_id").getAsString() : "";
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 读取地图预览记忆 {} 失败：{}", file, e.getMessage());
            previewMapId = "";
        }
    }
}
