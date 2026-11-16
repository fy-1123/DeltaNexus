package com.deltanexus.system.client.config;

import com.google.gson.JsonObject;

import java.util.List;

/**
 * 客户端配置编辑器状态（0.6.0Beta B7，通用配置编辑器）。
 *
 * <p><b>为什么状态是静态的</b>：{@code CustomModularScreen.buildUI} 由父类构造器调用，
 * 那时界面实例的字段还没初始化，所以现有四个配置页（世界规则 / 战利品 / 门禁 / DFS）
 * 全部把状态放静态。这里沿用同一套约定，避免出现「有的页静态、有的页实例」的混乱。</p>
 *
 * <p><b>version 的用途</b>：{@code buildUI} 只跑一次，保存成功后要让界面显示服务端回读的真值，
 * 只能靠 {@code onUpdate()} 每 tick 比对 version 再刷新草稿。每次 {@link #set} 都 +1。</p>
 */
public final class ClientCfgState {

    /** 未收到任何快照时的版本号。 */
    private static final int NO_DATA = -1;

    private static String pageId = "";
    private static String fileId = "";
    private static JsonObject schema = new JsonObject();
    private static JsonObject values = new JsonObject();
    private static List<String> fileIds = List.of();
    private static List<String> errors = List.of();
    private static boolean received = false;
    private static int version = NO_DATA;

    private ClientCfgState() {
    }

    /** 收到一份快照（请求回执或保存回执都走这里）。 */
    public static void set(String page, String file, JsonObject schemaJson, JsonObject valueJson,
                           List<String> files) {
        set(page, file, schemaJson, valueJson, files, List.of());
    }

    /** 收到一份带错误的快照。 */
    public static void set(String page, String file, JsonObject schemaJson, JsonObject valueJson,
                           List<String> files, List<String> errorList) {
        pageId = page == null ? "" : page;
        fileId = file == null ? "" : file;
        schema = schemaJson == null ? new JsonObject() : schemaJson.deepCopy();
        values = valueJson == null ? new JsonObject() : valueJson.deepCopy();
        fileIds = files == null ? List.of() : List.copyOf(files);
        errors = errorList == null ? List.of() : List.copyOf(errorList);
        received = true;
        version++;
    }

    /** 清空（切页 / 断线时调用，避免上一页的数据串到下一页）。 */
    public static void clear() {
        pageId = "";
        fileId = "";
        schema = new JsonObject();
        values = new JsonObject();
        fileIds = List.of();
        errors = List.of();
        received = false;
        version = NO_DATA;
    }

    public static boolean received() {
        return received;
    }

    public static int version() {
        return version;
    }

    public static String pageId() {
        return pageId;
    }

    public static String fileId() {
        return fileId;
    }

    public static JsonObject schema() {
        return schema;
    }

    public static JsonObject values() {
        return values;
    }

    public static List<String> fileIds() {
        return fileIds;
    }

    public static List<String> errors() {
        return errors;
    }

    /**
     * 这份快照是不是指定页的（防止快速切页时旧回执盖掉新页）。
     *
     * <p><b>B10：请求时 file 为空 = 「服务端替我挑第一个文件」</b>。服务端在
     * {@code C2SCfgRequestPacket#handle} 里把空 fileId 换成该页的第一个文件名后回包，
     * 客户端手里却还是空串——严格比对会让多文件页（{@code raid} / {@code bomb}）
     * 永远对不上、界面卡在「正在读取…」并报「收到的快照不是当前页」。
     * 所以 file 为空时只比页 id：语义是「服务端挑的，我认」。</p>
     */
    public static boolean matches(String page, String file) {
        if (!received || !pageId.equals(page == null ? "" : page)) {
            return false;
        }
        String wanted = file == null ? "" : file;
        return wanted.isEmpty() || fileId.equals(wanted);
    }
}
