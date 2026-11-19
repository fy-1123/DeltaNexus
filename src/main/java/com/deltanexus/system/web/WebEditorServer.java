package com.deltanexus.system.web;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.api.IPlayerData;
import com.deltanexus.system.common.JsonReads;
import com.deltanexus.system.common.WorkbenchRegistry;
import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.config.ModConfig;
import com.deltanexus.system.config.Recipe;
import com.deltanexus.system.config.RecipeCache;
import com.deltanexus.system.config.UpgradeConfig;
import com.deltanexus.system.server.CurrencyManager;
import com.deltanexus.system.server.DnReloadService;
import com.deltanexus.system.server.GearService;
import com.deltanexus.system.server.ManufacturingService;
import com.deltanexus.system.server.PermissionManager;
import com.deltanexus.system.config.SafeBoxRestrictions;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.grid.GridEntry;
import com.deltanexus.system.grid.GridStore;
import com.deltanexus.system.spawner.Spawner;
import com.deltanexus.system.spawner.SpawnerManager;
import com.deltanexus.system.spawner.SpawnerWorldStore;
import com.deltanexus.system.ballistic.AmmoTier;
import com.deltanexus.system.ballistic.ArmorTier;
import com.deltanexus.system.ballistic.BallisticConfig;
import com.deltanexus.system.bullet.BulletConfig;
import com.deltanexus.system.bullet.BulletTier;
import com.deltanexus.system.bullet.MagazineConfig;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.extract.ExtractConfig;
import com.deltanexus.system.extract.ExtractPoint;
import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.loot.LootTable;
import com.deltanexus.system.match.bomb.BombCatalog;
import com.deltanexus.system.match.bomb.BombDefinition;
import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.core.MatchPermissions;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.SpawnStrategy;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldRuleConfig;
import com.deltanexus.system.match.worldrule.WorldRuleService;
import com.deltanexus.system.value.ItemValueConfig;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.registries.ForgeRegistries;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Web 网页编辑器（嵌入式 HTTP 服务，JDK 自带 com.sun.net.httpserver，无新增依赖）。
 *
 * <p>网页可完成 /dn 指令的全部管理操作（配置/工作台/配方/升级树/玩家数据/重载导出），
 * 且带 token 鉴权；网页服务自身配置（监听地址/端口/鉴权/对外地址）只能改
 * {@code config/deltanexus/web-editor.yml}，指令不可修改（安全约束）。</p>
 *
 * <p>访问令牌（token）仅存内存、不落盘：每次启动 Web 服务重新生成，
 * 服务停止或服务器重启后旧 token 立即失效。<b>Web 编辑器不会自动启动</b>
 * （用户 m01413 要求「重启后不要自动启动」）：每次服务器启动都必须由管理员敲
 * {@code /dn web on} 才在本次运行内开启，重启即失效。</p>
 *
 * <p>所有状态变更统一投递到服务器主线程执行（网络发包/配置读写线程安全）。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID)
public final class WebEditorServer {

    private static final String PAGE_PATH = "/assets/deltanexus/web/index.html";

    private static HttpServer server;
    private static ExecutorService executor;
    /**
     * 当前 MinecraftServer 实例。注意：{@code ServerLifecycleHooks.getCurrentServer()} 是
     * ThreadLocal，在 Web HTTP 工作线程上返回 null（这就是此前所有 web 操作报
     * 「服务器未运行」的根因）；必须在指令线程（start 调用处）捕获。
     */
    private static net.minecraft.server.MinecraftServer currentServer;
    /** 访问令牌（仅内存，不落盘；每次启动 Web 服务重新生成，停止/重启后失效）。 */
    private static volatile String currentToken = "";

    // ---- SSE（0.6.0Beta）：在线玩家实时数据推送（服务端推送，免整页刷新） ----
    /** 刷新间隔（毫秒）。 */
    private static final long SSE_TICK_MS = 3000L;
    /** 已连接订阅者。 */
    private static final java.util.Set<SseClient> SSE_CLIENTS =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** 最近一次玩家实时负载（无订阅者时为 ""）。 */
    private static volatile String ssePlayersPayload = "";
    private static volatile boolean sseRunning;
    private static Thread sseRefresher;

    private WebEditorServer() {
    }

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    /**
     * 启动 Web 服务。已运行则先停止再重启；<b>每次启动都会重新生成访问令牌
     * （仅内存，旧令牌立即失效；不写入任何配置文件）</b>。
     * 返回 false 表示启动失败（端口占用等）。
     */
    public static synchronized boolean start() {
        if (server != null) {
            stop();
        }
        // 在指令/服务器线程捕获服务器实例（getCurrentServer 是 ThreadLocal，HTTP 线程拿不到）
        currentServer = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        WebConfig cfg = WebConfig.get();
        // 安全：每次开启刷新令牌（仅内存，不落盘；token_auth 关闭时也统一处理）
        currentToken = randomToken();
        try {
            executor = Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r, "dn-WebEditor");
                t.setDaemon(true);
                return t;
            });
            server = HttpServer.create(new InetSocketAddress(cfg.host(), cfg.port()), 0);
            server.setExecutor(executor);
            server.createContext("/", new PageHandler());
            server.createContext("/api", new ApiHandler());
            server.createContext("/api/events", new SseHandler());
            server.start();
            sseRunning = true;
            startSseRefresher();
            DeltaNexus.LOGGER.info("[DN] Web 网页编辑器已启动: {}，token 鉴权 {}",
                    urlWithToken(), cfg.tokenAuth() ? "开启，令牌仅存内存" : "关闭");
            return true;
        } catch (Exception e) {
            DeltaNexus.LOGGER.error("[DN] Web 网页编辑器启动失败: {}", e.toString());
            if (server != null) {
                server.stop(0);
                server = null;
            }
            if (executor != null) {
                executor.shutdownNow();
                executor = null;
            }
            // W11：currentServer 是「游戏服引用」而非「HTTP 是否可用」——端口被占用导致
            // HTTP 起不来时仍保留它，否则概览数据会因 dims=[] 而失真
            // （曾因外部进程占用 21003 端口导致概览缺维度而误报）。
            currentToken = "";
            return false;
        }
    }

    public static synchronized void stop() {
        sseRunning = false;
        if (sseRefresher != null) {
            sseRefresher.interrupt();
            sseRefresher = null;
        }
        SSE_CLIENTS.clear();
        ssePlayersPayload = "";
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        currentServer = null;
        currentToken = "";
        DeltaNexus.LOGGER.info("[DN] Web 网页编辑器已停止");
    }

    public static boolean isRunning() {
        return server != null;
    }

    /** 访问地址（不含 token）。public-url 配置了对外地址时优先使用，否则按 host:port 拼接。 */
    public static String url() {
        WebConfig cfg = WebConfig.get();
        String pub = cfg.publicUrl();
        if (!pub.isEmpty()) {
            return pub.endsWith("/") ? pub : pub + "/";
        }
        return "http://" + cfg.host() + ":" + cfg.port() + "/";
    }

    /** 访问地址（含 token，用于指令提示）。 */
    public static String urlWithToken() {
        WebConfig cfg = WebConfig.get();
        return cfg.tokenAuth() ? url() + "?token=" + currentToken : url();
    }

    /** 生成 32 位十六进制访问令牌（仅内存，不落盘）。 */
    private static String randomToken() {
        byte[] bytes = new byte[16];
        new java.security.SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    /** 服务器停止时关闭 Web 服务。 */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        stop();
    }

    // ------------------------------------------------------------------
    // HTTP 基础设施
    // ------------------------------------------------------------------

    /** 页面处理器：返回内嵌的 index.html。 */
    private static final class PageHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            try (InputStream in = WebEditorServer.class.getClassLoader().getResourceAsStream(PAGE_PATH)) {
                if (in == null) {
                    byte[] notFound = "index.html not found".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(404, notFound.length);
                    exchange.getResponseBody().write(notFound);
                    return;
                }
                byte[] html = in.readAllBytes();
                exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
                // 页面随 jar 版本变化，禁止浏览器/代理缓存：否则升级后仍会显示旧版
                // index.html（旧页面 + 新服务端 API 的组合正是「界面错位」的常见来源）。
                exchange.getResponseHeaders().set("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0");
                exchange.getResponseHeaders().set("Pragma", "no-cache");
                exchange.getResponseHeaders().set("Expires", "0");
                exchange.sendResponseHeaders(200, html.length);
                exchange.getResponseBody().write(html);
            } finally {
                exchange.close();
            }
        }
    }

    /** API 处理器：token 鉴权 + 路由分发。 */
    private static final class ApiHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            try {
                if (!authorized(exchange)) {
                    send(exchange, 401, err("未授权：token 无效或缺失，可在地址栏追加 ?token=xxx，或使用请求头 Authorization: Bearer xxx"));
                    return;
                }
                JsonObject result = route(exchange.getRequestMethod(), exchange.getRequestURI().getPath(), readBody(exchange));
                send(exchange, 200, result);
            } catch (Throwable t) {
                send(exchange, 500, err("服务器内部错误: " + t));
            } finally {
                exchange.close();
            }
        }
    }

    // ------------------------------------------------------------------
    // SSE：在线玩家实时数据推送
    // ------------------------------------------------------------------

    /** 单个 SSE 订阅者：底层为一个长连接输出流。 */
    private static final class SseClient {
        private final HttpExchange exchange;
        private final java.io.OutputStream out;

        SseClient(HttpExchange exchange) throws IOException {
            this.exchange = exchange;
            this.out = exchange.getResponseBody();
        }

        void send(String event, String data) throws IOException {
            out.write(("event: " + event + "\ndata: " + data + "\n\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        }

        void comment(String text) throws IOException {
            out.write((": " + text + "\n\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        }

        void close() {
            exchange.close();
        }
    }

    /**
     * SSE 处理器：{@code GET /api/events}。连接建立后由各自的处理线程按刷新间隔
     * 推送最新玩家数据（内容未变时改发心跳注释），断开即回收。
     */
    private static final class SseHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!authorized(exchange)) {
                send(exchange, 401, err("未授权：token 无效或缺失"));
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-cache");
            exchange.getResponseHeaders().set("Connection", "keep-alive");
            exchange.getResponseHeaders().set("X-Accel-Buffering", "no");
            exchange.sendResponseHeaders(200, 0);
            SseClient client = new SseClient(exchange);
            SSE_CLIENTS.add(client);
            try {
                client.send("hello", "{\"ok\":true}");
                String last = null;
                int idle = 0;
                while (sseRunning && server != null) {
                    try {
                        Thread.sleep(1000L);
                    } catch (InterruptedException e) {
                        return;
                    }
                    String payload = ssePlayersPayload;
                    if (payload != null && !payload.isEmpty() && !payload.equals(last)) {
                        client.send("players", payload);
                        last = payload;
                        idle = 0;
                    } else if (++idle >= 15) {
                        client.comment("ping");
                        idle = 0;
                    }
                }
            } catch (IOException ignored) {
                // 客户端断开
            } finally {
                SSE_CLIENTS.remove(client);
                client.close();
            }
        }
    }

    /** 启动玩家数据刷新线程（无订阅者时不产生任何开销）。 */
    private static synchronized void startSseRefresher() {
        if (sseRefresher != null && sseRefresher.isAlive()) {
            return;
        }
        sseRefresher = new Thread(() -> {
            while (sseRunning) {
                try {
                    Thread.sleep(SSE_TICK_MS);
                } catch (InterruptedException e) {
                    return;
                }
                if (SSE_CLIENTS.isEmpty()) {
                    continue;
                }
                try {
                    JsonObject o = onServer(WebEditorServer::livePlayers);
                    if (o != null && o.has("ok") && o.get("ok").getAsBoolean()) {
                        ssePlayersPayload = o.toString();
                    }
                } catch (Exception ignored) {
                    // 单次失败不中断推送
                }
            }
        }, "dn-WebSSE");
        sseRefresher.setDaemon(true);
        sseRefresher.start();
    }

    /** SSE 实时负载：在线玩家「等级/安全箱 + 持有物品」合并快照（前端据此局部刷新，免整页刷新）。 */
    private static JsonObject livePlayers() {
        JsonObject root = new JsonObject();
        root.addProperty("ok", true);
        JsonArray players = new JsonArray();
        net.minecraft.server.MinecraftServer mc = currentServer;
        if (mc != null) {
            for (ServerPlayer p : mc.getPlayerList().getPlayers()) {
                JsonObject o = new JsonObject();
                o.addProperty("name", p.getGameProfile().getName());
                playerStatsInto(o, p);
                o.add("items", heldItems(p));
                players.add(o);
            }
        }
        root.add("players", players);
        return root;
    }

    private static boolean authorized(HttpExchange exchange) {
        WebConfig cfg = WebConfig.get();
        if (!cfg.tokenAuth()) {
            return true;
        }
        String token = exchange.getRequestURI().getQuery() != null ? queryParam(exchange.getRequestURI().getQuery(), "token") : null;
        if (token == null) {
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            if (auth != null && auth.startsWith("Bearer ")) {
                token = auth.substring(7).trim();
            }
        }
        return token != null && token.equals(currentToken);
    }

    private static String queryParam(String query, String name) {
        for (String pair : query.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0 && pair.substring(0, idx).equals(name)) {
                return pair.substring(idx + 1);
            }
        }
        return null;
    }

    private static JsonObject readBody(HttpExchange exchange) throws IOException {
        byte[] bytes = exchange.getRequestBody().readAllBytes();
        if (bytes.length == 0) {
            return new JsonObject();
        }
        try {
            JsonElement el = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            return el.isJsonObject() ? el.getAsJsonObject() : new JsonObject();
        } catch (Exception e) {
            return new JsonObject();
        }
    }

    private static void send(HttpExchange exchange, int code, JsonObject obj) throws IOException {
        byte[] bytes = obj.toString().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(code, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static JsonObject ok(String msg) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("msg", msg == null ? "" : msg);
        return o;
    }

    private static JsonObject err(String msg) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("msg", msg == null ? "" : msg);
        return o;
    }

    private static String msg(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    /** 状态变更投递到服务器主线程执行（网络发包/配置读写安全）。 */
    private static JsonObject onServer(Supplier<JsonObject> action) {
        net.minecraft.server.MinecraftServer mc = currentServer;
        if (mc == null || !mc.isRunning()) {
            return err("服务器未运行");
        }
        CompletableFuture<JsonObject> future = new CompletableFuture<>();
        mc.execute(() -> {
            try {
                future.complete(action.get());
            } catch (Throwable t) {
                future.complete(err("异常: " + t));
            }
        });
        try {
            return future.get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            return err("执行超时或中断: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 路由
    // ------------------------------------------------------------------

    private static JsonObject route(String method, String path, JsonObject body) {
        if ("GET".equals(method) && path.equals("/api/overview")) {
            return onServer(WebEditorServer::overview);
        }
        if ("GET".equals(method) && path.equals("/api/items")) {
            return onServer(WebEditorServer::itemsCatalog);
        }
        // 在线玩家实时坐标（配置页「取玩家坐标」用；不复用概览快照，保证是当前坐标）
        if ("GET".equals(method) && path.equals("/api/players/positions")) {
            return onServer(WebEditorServer::playersPositions);
        }
        // 点位组 / 点位名只读查询（0.6.0Beta W13）：独立刷兵页已删，但战局编辑页的
        // spawner_groups 多选与爆破页包点多选仍需要组名；只读，不写盘、不触发刷兵。
        // 路径挂在 match 下 —— 刷兵写接口已全部移除，见 POST 路由处的注释。
        if ("GET".equals(method) && path.equals("/api/match/point_groups")) {
            return onServer(WebEditorServer::pointGroups);
        }
        if (!"POST".equals(method)) {
            return err("仅支持 GET /api/overview 与 POST 操作");
        }
        return switch (path) {
            case "/api/reload" -> onServer(() -> doReload());
            case "/api/export" -> onServer(() -> doExport());
            case "/api/workbench/add" -> onServer(() -> workbenchAdd(body));
            case "/api/workbench/remove" -> onServer(() -> workbenchRemove(body));
            case "/api/workbench/rename" -> onServer(() -> workbenchRename(body));
            case "/api/recipe/add" -> onServer(() -> recipeAdd(body));
            case "/api/recipe/remove" -> onServer(() -> recipeRemove(body));
            case "/api/recipe/rename" -> onServer(() -> recipeRename(body));
            case "/api/recipe/input/add" -> onServer(() -> recipeInputAdd(body));
            case "/api/recipe/input/remove" -> onServer(() -> recipeInputRemove(body));
            case "/api/recipe/input/update" -> onServer(() -> recipeInputUpdate(body));
            case "/api/recipe/output/add" -> onServer(() -> recipeOutputAdd(body));
            case "/api/recipe/output/remove" -> onServer(() -> recipeOutputRemove(body));
            case "/api/recipe/output/update" -> onServer(() -> recipeOutputUpdate(body));
            case "/api/recipe/time" -> onServer(() -> recipeTime(body));
            case "/api/recipe/level" -> onServer(() -> recipeLevel(body));
            case "/api/recipe/parallel" -> onServer(() -> recipeParallel(body));
            case "/api/recipe/copy" -> onServer(() -> recipeCopy(body));
            case "/api/recipe/batch" -> onServer(() -> recipeBatch(body));
            case "/api/tree/add" -> onServer(() -> treeAdd(body));
            case "/api/tree/remove" -> onServer(() -> treeRemove(body));
            case "/api/tree/cost" -> onServer(() -> treeCost(body));
            case "/api/tree/slots" -> onServer(() -> treeSlots(body));
            case "/api/tree/item/add" -> onServer(() -> treeItemAdd(body));
            case "/api/tree/item/remove" -> onServer(() -> treeItemRemove(body));
            case "/api/tree/item/update" -> onServer(() -> treeItemUpdate(body));
            case "/api/safe/tree/add" -> onServer(() -> safeTreeAdd(body));
            case "/api/safe/tree/remove" -> onServer(() -> safeTreeRemove(body));
            case "/api/safe/tree/cost" -> onServer(() -> safeTreeCost(body));
            case "/api/safe/tree/dims" -> onServer(() -> safeTreeDims(body));
            case "/api/safe/tree/item/add" -> onServer(() -> safeTreeItemAdd(body));
            case "/api/safe/tree/item/remove" -> onServer(() -> safeTreeItemRemove(body));
            case "/api/safe/tree/item/update" -> onServer(() -> safeTreeItemUpdate(body));
            case "/api/safe/restrict/add" -> onServer(() -> safeRestrictAdd(body));
            case "/api/safe/restrict/remove" -> onServer(() -> safeRestrictRemove(body));
            case "/api/setting/speed" -> onServer(() -> settingSpeed(body));
            case "/api/setting/queue" -> onServer(() -> settingQueue(body));
            case "/api/setting/mode" -> onServer(() -> settingMode(body));
            case "/api/setting/currency" -> onServer(() -> settingCurrency(body));
            case "/api/setting/warehouse/rows" -> onServer(() -> settingRows(body));
            case "/api/setting/warehouse/slots" -> onServer(() -> settingSlots(body));
            case "/api/setting/safe/size" -> onServer(() -> settingSafeSize(body));
            case "/api/grid/size/set" -> onServer(() -> gridSizeSet(body));
            case "/api/grid/size/remove" -> onServer(() -> gridSizeRemove(body));
            case "/api/grid/hotbar" -> onServer(() -> gridHotbar(body));
            case "/api/grid/class/set" -> onServer(() -> gridClassSet(body));
            case "/api/grid/class/remove" -> onServer(() -> gridClassRemove(body));
            case "/api/grid/class/setclass" -> onServer(() -> gridClassSetItem(body));
            case "/api/grid/class/unsetclass" -> onServer(() -> gridClassUnsetItem(body));
            // 装备登记表（0.5.0Beta）
            case "/api/gear/set" -> onServer(() -> gearSet(body));
            case "/api/gear/remove" -> onServer(() -> gearRemove(body));
            case "/api/player/level" -> onServer(() -> playerLevel(body));
            case "/api/player/safe/level" -> onServer(() -> playerSafeLevel(body));
            case "/api/player/reset" -> onServer(() -> playerReset(body));
            case "/api/perm/set" -> onServer(() -> permSet(body));
            case "/api/perm/remove" -> onServer(() -> permRemove(body));
            case "/api/perm/default" -> onServer(() -> permDefault(body));
            case "/api/perm/op" -> onServer(() -> permOp(body));
            case "/api/perm/feature" -> onServer(() -> permFeature(body));
            // 交易行（0.2.0Beta）
            case "/api/trade/settings" -> onServer(() -> tradeSettings(body));
            case "/api/trade/category/add" -> onServer(() -> tradeCategoryAdd(body));
            case "/api/trade/category/rename" -> onServer(() -> tradeCategoryRename(body));
            case "/api/trade/category/remove" -> onServer(() -> tradeCategoryRemove(body));
            case "/api/trade/good/save" -> onServer(() -> tradeGoodSave(body));
            case "/api/trade/good/remove" -> onServer(() -> tradeGoodRemove(body));
            case "/api/trade/stock" -> onServer(() -> tradeStock(body));
            case "/api/trade/refill" -> onServer(() -> tradeRefill(body));
            case "/api/trade/feed/refresh" -> onServer(() -> tradeFeedRefresh());
            // 刷兵系统写接口已随独立刷兵页一并移除（0.6.0Beta W13，反馈 #5）：
            // 刷兵参数改在「战局·摸金」页以 spawner_* 扁平 JSON 字段编辑，点位组/点位
            // 数据层保留，只读查询见 GET /api/match/point_groups。
            case "/api/lore/add" -> onServer(() -> loreAdd(body));
            case "/api/lore/remove" -> onServer(() -> loreRemove(body));
            case "/api/lore/update" -> onServer(() -> loreUpdate(body));
            // 通用 JSON 配置编辑（0.6.0Beta / W6-C）：战局 / 撤离点 / 战利品 / 物品价值 / 弹甲 / 世界规则
            case "/api/config/list" -> onServer(() -> configList(body));
            case "/api/config/read" -> onServer(() -> configRead(body));
            case "/api/config/validate" -> onServer(() -> configValidate(body));
            case "/api/config/save" -> onServer(() -> configSave(body));
            case "/api/config/reload" -> onServer(() -> configReload(body));
            case "/api/config/world_rules_state" -> onServer(() -> configWorldRuleState());
            default -> err("未知接口: " + path);
        };
    }

    // ------------------------------------------------------------------
    // 概览
    // ------------------------------------------------------------------

    private static JsonObject overview() {
        JsonObject root = new JsonObject();
        root.addProperty("ok", true);
        root.addProperty("version", "2.2");
        root.addProperty("web_running", isRunning());
        root.addProperty("web_url", urlWithToken());

        JsonObject settings = new JsonObject();
        settings.addProperty("speed", ModConfig.timeMultiplier());
        settings.addProperty("queue", ModConfig.maxQueueSize());
        settings.addProperty("mode", ModConfig.onlineMode() ? "online" : "offline");
        settings.addProperty("currency", ModConfig.currencyType());
        settings.addProperty("currency_item", ModConfig.currencyItem());
        settings.addProperty("currency_scoreboard", ModConfig.currencyScoreboard());
        settings.addProperty("vault_api", CurrencyManager.isVaultApiPresent());
        settings.addProperty("vault_provider", CurrencyManager.isVaultAvailable());
        settings.addProperty("playerpoints", CurrencyManager.isPlayerPointsAvailable());
        settings.addProperty("web_enabled", isRunning());
        settings.addProperty("public_url", WebConfig.get().publicUrl());
        settings.addProperty("warehouse_rows", ModConfig.warehouseRows());
        settings.addProperty("warehouse_slots", ModConfig.baseSlots());
        settings.addProperty("safe_box_width", ModConfig.safeBoxWidth());
        settings.addProperty("safe_box_height", ModConfig.safeBoxHeight());
        // 格式背包（2.0.2Alpha/2.0.3Alpha）：物品尺寸 + 快捷栏规则 + 类配置
        JsonArray gridSizes = new JsonArray();
        for (java.util.Map.Entry<String, int[]> e : com.deltanexus.system.grid.ItemSizeConfig.allCustom().entrySet()) {
            JsonObject o = new JsonObject();
            o.addProperty("item", e.getKey());
            o.addProperty("w", e.getValue()[0]);
            o.addProperty("h", e.getValue()[1]);
            gridSizes.add(o);
        }
        settings.add("grid_sizes", gridSizes);
        settings.addProperty("hotbar_rules", String.join(",", com.deltanexus.system.grid.GridConfig.rules()));
        JsonObject gridClasses = new JsonObject();
        for (java.util.Map.Entry<String, int[]> e : com.deltanexus.system.grid.GridClassConfig.allClasses().entrySet()) {
            int[] v = e.getValue();
            JsonArray c = new JsonArray();
            c.add(v[0]);
            c.add(v[1]);
            c.add(v[2]);
            if (v.length >= 4) {
                c.add(v[3]);
            }
            gridClasses.add(e.getKey(), c);
        }
        settings.add("grid_classes", gridClasses);
        JsonObject gridItemClass = new JsonObject();
        for (java.util.Map.Entry<String, String> e : com.deltanexus.system.grid.GridClassConfig.allItemClasses().entrySet()) {
            gridItemClass.addProperty(e.getKey(), e.getValue());
        }
        settings.add("grid_item_class", gridItemClass);
        // 装备登记表（0.5.0Beta）：物品 id -> 种类 + 尺寸
        JsonArray gearList = new JsonArray();
        for (Map.Entry<String, com.deltanexus.system.grid.GearConfig.GearSpec> e
                : com.deltanexus.system.grid.GearConfig.all().entrySet()) {
            JsonObject o = new JsonObject();
            o.addProperty("item", e.getKey());
            o.addProperty("kind", e.getValue().kind().id());
            o.addProperty("w", e.getValue().size().w());
            o.addProperty("h", e.getValue().size().h());
            gearList.add(o);
        }
        settings.add("gear", gearList);
        root.add("settings", settings);

        JsonArray wbs = new JsonArray();
        for (WorkbenchRegistry.Workbench wb : WorkbenchRegistry.get().all()) {
            JsonObject o = new JsonObject();
            o.addProperty("id", wb.id);
            o.addProperty("display", wb.display);
            o.addProperty("recipes_dir", wb.recipesDir);
            wbs.add(o);
        }
        root.add("workbenches", wbs);

        JsonArray recipes = new JsonArray();
        for (Recipe r : RecipeCache.get().all()) {
            recipes.add(recipeJson(r));
        }
        root.add("recipes", recipes);

        JsonArray tree = new JsonArray();
        for (UpgradeConfig.UpgradeLevel u : UpgradeConfig.get().all()) {
            JsonObject o = new JsonObject();
            o.addProperty("level", u.level);
            o.addProperty("cost_money", u.costMoney);
            o.addProperty("unlock_slots", u.unlockSlots);
            JsonArray items = new JsonArray();
            for (UpgradeConfig.RequiredItem ri : u.requiredItems) {
                JsonObject it = new JsonObject();
                it.addProperty("item", ri.item);
                it.addProperty("count", ri.count);
                ri.writeNbtJson(it);
                items.add(it);
            }
            o.add("required_items", items);
            tree.add(o);
        }
        root.add("tree", tree);
        root.addProperty("tree_max_level", UpgradeConfig.get().maxLevel());

        // 安全箱升级树（1.1.0Alpha；2.0.1Alpha 起解锁行 x 列）
        JsonArray safeTree = new JsonArray();
        for (UpgradeConfig.UpgradeLevel u : UpgradeConfig.get().safeAll()) {
            JsonObject o = new JsonObject();
            o.addProperty("level", u.level);
            o.addProperty("cost_money", u.costMoney);
            o.addProperty("unlock_rows", Math.max(1, u.unlockRows));
            o.addProperty("unlock_cols", Math.max(1, u.unlockCols));
            o.addProperty("unlock_slots", u.unlockSlots);
            JsonArray items = new JsonArray();
            for (UpgradeConfig.RequiredItem ri : u.requiredItems) {
                JsonObject it = new JsonObject();
                it.addProperty("item", ri.item);
                it.addProperty("count", ri.count);
                ri.writeNbtJson(it);
                items.add(it);
            }
            o.add("required_items", items);
            safeTree.add(o);
        }
        root.add("safe_tree", safeTree);
        root.addProperty("safe_tree_max_level", UpgradeConfig.get().safeMaxLevel());

        // 安全箱 NBT 限制（1.1.0Alpha）
        JsonArray safeRestrictions = new JsonArray();
        for (SafeBoxRestrictions.Rule r : SafeBoxRestrictions.all()) {
            JsonObject o = new JsonObject();
            o.addProperty("item", r.item);
            r.writeNbtJson(o);
            safeRestrictions.add(o);
        }
        root.add("safe_restrictions", safeRestrictions);

        JsonArray players = new JsonArray();
        net.minecraft.server.MinecraftServer mc = currentServer;
        if (mc != null) {
            for (ServerPlayer p : mc.getPlayerList().getPlayers()) {
                JsonObject o = new JsonObject();
                o.addProperty("name", p.getGameProfile().getName());
                playerStatsInto(o, p);
                players.add(o);
            }
        }
        root.add("players", players);

        // 权限管理（1.1.0Alpha / 2.1Alpha）
        JsonObject perms = new JsonObject();
        perms.addProperty("op_exempt", PermissionManager.opExempt());
        perms.addProperty("default_warehouse", PermissionManager.defaultWarehouse());
        perms.addProperty("default_workbench", PermissionManager.defaultWorkbench());
        perms.addProperty("default_special", PermissionManager.defaultSpecial());
        perms.addProperty("default_safe_box", PermissionManager.defaultSafeBox());
        perms.addProperty("default_trade", PermissionManager.defaultTrade());
        perms.addProperty("default_gear", PermissionManager.defaultGear());
        JsonObject permPlayers = new JsonObject();
        for (Map.Entry<String, Boolean[]> e : PermissionManager.overrides().entrySet()) {
            Boolean[] v = e.getValue();
            JsonObject o = new JsonObject();
            if (v.length > PermissionManager.TYPE_WAREHOUSE && v[PermissionManager.TYPE_WAREHOUSE] != null) {
                o.addProperty("warehouse", v[PermissionManager.TYPE_WAREHOUSE]);
            }
            if (v.length > PermissionManager.TYPE_WORKBENCH && v[PermissionManager.TYPE_WORKBENCH] != null) {
                o.addProperty("workbench", v[PermissionManager.TYPE_WORKBENCH]);
            }
            if (v.length > PermissionManager.TYPE_SPECIAL && v[PermissionManager.TYPE_SPECIAL] != null) {
                o.addProperty("special", v[PermissionManager.TYPE_SPECIAL]);
            }
            if (v.length > PermissionManager.TYPE_SAFE_BOX && v[PermissionManager.TYPE_SAFE_BOX] != null) {
                o.addProperty("safe_box", v[PermissionManager.TYPE_SAFE_BOX]);
            }
            if (v.length > PermissionManager.TYPE_TRADE && v[PermissionManager.TYPE_TRADE] != null) {
                o.addProperty("trade", v[PermissionManager.TYPE_TRADE]);
            }
            if (v.length > PermissionManager.TYPE_GEAR && v[PermissionManager.TYPE_GEAR] != null) {
                o.addProperty("gear", v[PermissionManager.TYPE_GEAR]);
            }
            // 2.1Alpha：功能开关（仅禁用玩家写出 features=false）
            if (PermissionManager.featuresDisabled(e.getKey())) {
                o.addProperty("features", false);
            }
            permPlayers.add(e.getKey(), o);
        }
        // 2.1Alpha：仅禁用功能（无权限覆盖）的玩家也列出
        for (String name : PermissionManager.disabledFeatures()) {
            if (!permPlayers.has(name)) {
                JsonObject o = new JsonObject();
                o.addProperty("features", false);
                permPlayers.add(name, o);
            }
        }
        perms.add("players", permPlayers);
        root.add("permissions", perms);
        // 交易行（0.2.0Beta）
        root.add("trade", tradeJson());
        // 全局 lore 规则（0.5.1Beta，P8）
        root.add("lore", loreJson());
        return root;
    }

    /**
     * 物品选择器目录（0.5.0Beta）：创造全集 + 在线玩家持有的物品。
     *
     * <p>前端「统一物品选择器」一次请求拿齐两个来源，避免逐物品查询：
     * 创造全集用于凭空构造任意物品；在线玩家物品用于「照抄」一件已存在的物品
     * （附带真实 NBT 与数量，省去手写 SNBT）。</p>
     */
    private static JsonObject itemsCatalog() {
        JsonObject root = new JsonObject();
        root.addProperty("ok", true);

        // 创造全集（按注册顺序；前端按命名空间分组、按 id/显示名搜索）
        JsonArray items = new JsonArray();
        for (Item item : ForgeRegistries.ITEMS) {
            ResourceLocation id = ForgeRegistries.ITEMS.getKey(item);
            if (id == null) {
                continue;
            }
            JsonObject o = new JsonObject();
            o.addProperty("id", id.toString());
            o.addProperty("name", new ItemStack(item).getHoverName().getString());
            o.addProperty("ns", id.getNamespace());
            // NBT 驱动物品（如 TACZ 枪械）自带默认 NBT：一并带出，否则凭空构造会丢失关键数据
            CompoundTag defTag = item.getDefaultInstance().getTag();
            if (defTag != null && !defTag.isEmpty()) {
                o.addProperty("nbt", defTag.toString());
                o.addProperty("match_mode", com.deltanexus.system.common.NbtSpec.MatchMode.FULL_NBT.key);
            } else {
                o.addProperty("match_mode", com.deltanexus.system.common.NbtSpec.MatchMode.ID.key);
            }
            items.add(o);
        }
        root.add("items", items);
        root.add("players", playersSection());
        return root;
    }

    /** 玩家仓库/安全箱进度字段（概览与 SSE 实时负载共用）。 */
    private static void playerStatsInto(JsonObject o, ServerPlayer p) {
        IPlayerData data = ManufacturingService.data(p);
        o.addProperty("level", data == null ? 0 : data.getWarehouseLevel());
        o.addProperty("unlocked", data == null ? 0 : data.getUnlockedSlots().cardinality());
        o.addProperty("capacity", data == null ? 0 : data.getCapacity());
        o.addProperty("rows", data == null ? 1 : Math.max(1, data.getCapacity() / 9));
        o.addProperty("safe_level", data == null ? 0 : data.getSafeBoxLevel());
        o.addProperty("safe_unlocked", data == null ? 0 : data.getSafeBoxUnlockedSlots());
        o.addProperty("safe_width", data == null ? 1 : data.getSafeBoxWidth());
        o.addProperty("safe_height", data == null ? 1 : data.getSafeBoxHeight());
        // 位置信息（刷兵点位「从在线玩家取坐标」；概览与 SSE 都带，页面随时可用最新的那一份）
        positionInto(o, p);
    }

    /** 玩家当前位置字段（维度 id + 坐标 + 朝向）。包内可见：供回归测试直接断言字段。 */
    static void positionInto(JsonObject o, ServerPlayer p) {
        o.addProperty("dimension", p.level().dimension().location().toString());
        o.addProperty("x", round2(p.getX()));
        o.addProperty("y", round2(p.getY()));
        o.addProperty("z", round2(p.getZ()));
        o.addProperty("yaw", round2(p.getYRot()));
        o.addProperty("pitch", round2(p.getXRot()));
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    /**
     * 在线玩家位置（GET {@code /api/players/positions}）——刷兵点位编辑器「取在线玩家坐标」用。
     *
     * <p>与概览里的 players 同构，但不携带物品等重字段，可随时点按钮刷新。</p>
     */
    private static JsonObject playersPositions() {
        JsonObject root = new JsonObject();
        root.addProperty("ok", true);
        JsonArray players = new JsonArray();
        net.minecraft.server.MinecraftServer mc = currentServer;
        if (mc != null) {
            for (ServerPlayer p : mc.getPlayerList().getPlayers()) {
                JsonObject o = new JsonObject();
                o.addProperty("name", p.getGameProfile().getName());
                positionInto(o, p);
                players.add(o);
            }
        }
        root.add("players", players);
        return root;
    }

    /** 在线玩家持有物品段（物品选择器「在线玩家」页签用）。 */
    private static JsonArray playersSection() {
        JsonArray players = new JsonArray();
        net.minecraft.server.MinecraftServer mc = currentServer;
        if (mc == null) {
            return players;
        }
        for (ServerPlayer p : mc.getPlayerList().getPlayers()) {
            JsonObject po = new JsonObject();
            po.addProperty("name", p.getGameProfile().getName());
            po.add("items", heldItems(p));
            players.add(po);
        }
        return players;
    }

    /** 单个玩家持有物品：原版背包/盔甲/副手 + 胸挂/背包网格 + 安全箱。 */
    private static JsonArray heldItems(ServerPlayer p) {
        JsonArray stacks = new JsonArray();
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            addCatalogStack(stacks, inv.getItem(i), "inventory");
        }
        for (GearKind kind : GearKind.values()) {
            GridStore store = GearService.store(GearService.equipped(p, kind));
            if (store == null) {
                continue;
            }
            for (GridEntry entry : store.entries().values()) {
                addCatalogStack(stacks, entry.stack(), kind.id());
            }
        }
        IPlayerData data = ManufacturingService.data(p);
        if (data != null && data.getSafeBoxHandler() != null) {
            ItemStackHandler safe = data.getSafeBoxHandler();
            for (int i = 0; i < safe.getSlots(); i++) {
                addCatalogStack(stacks, safe.getStackInSlot(i), "safe_box");
            }
        }
        return stacks;
    }

    /** 物品选择器条目：id + 显示名 + 数量 + SNBT（空串 = 无 NBT）+ 建议匹配模式 + 来源。 */
    private static void addCatalogStack(JsonArray out, ItemStack stack, String source) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (id == null) {
            return;
        }
        JsonObject o = new JsonObject();
        o.addProperty("id", id.toString());
        o.addProperty("name", stack.getHoverName().getString());
        o.addProperty("count", stack.getCount());
        String snbt = stack.getTag() == null ? "" : stack.getTag().toString();
        o.addProperty("nbt", snbt);
        o.addProperty("match_mode", snbt.isEmpty()
                ? com.deltanexus.system.common.NbtSpec.MatchMode.ID.key
                : com.deltanexus.system.common.NbtSpec.MatchMode.FULL_NBT.key);
        o.addProperty("source", source);
        out.add(o);
    }

    /** 交易行概览段：定义 + 运行时库存 + 已解析价格（目录同源）+ 外部源。 */
    private static JsonObject tradeJson() {
        com.deltanexus.system.trade.TradeConfig cfg = com.deltanexus.system.trade.TradeConfig.get();
        JsonObject trade = new JsonObject();
        JsonObject settings = new JsonObject();
        com.deltanexus.system.trade.TradeConfig.Settings s = cfg.settings();
        settings.addProperty("multiplier", s.multiplier);
        settings.addProperty("feed_interval", s.feedRefreshIntervalS);
        settings.addProperty("timeout", s.evalTimeoutMs);
        settings.addProperty("sell_enabled", s.sellEnabled);
        settings.addProperty("spread_guard", s.sellSpreadGuard);
        settings.addProperty("refill_amount", s.refillAmount);
        settings.addProperty("empty_refill_enabled", s.emptyRefillEnabled);
        settings.addProperty("empty_refill_amount", s.emptyRefillAmount);
        settings.addProperty("empty_refill_interval_s", s.emptyRefillIntervalS);
        settings.addProperty("timer_refill_enabled", s.timerRefillEnabled);
        settings.addProperty("timer_refill_amount", s.timerRefillAmount);
        settings.addProperty("timer_refill_interval_s", s.timerRefillIntervalS);
        trade.add("settings", settings);

        JsonArray cats = new JsonArray();
        for (com.deltanexus.system.trade.TradeCategory c : cfg.categoriesSnapshot()) {
            cats.add(c.toJson());
        }
        trade.add("categories", cats);

        JsonArray defs = new JsonArray();
        for (com.deltanexus.system.trade.TradeGood g : cfg.goodsSnapshot()) {
            JsonObject o = g.toJson();
            o.addProperty("stock", com.deltanexus.system.trade.TradeStockStore.get(g.id));
            defs.add(o);
        }
        trade.add("goods", defs);

        // 当前可购买状态（与服务端目录同源，页面直接展示价格/限购原因）
        JsonArray views = new JsonArray();
        try {
            com.deltanexus.system.network.packet.SyncTradeCatalogPacket catalog =
                    com.deltanexus.system.server.TradeService.buildCatalog();
            for (com.deltanexus.system.network.packet.SyncTradeCatalogPacket.Good v : catalog.goods) {
                JsonObject o = new JsonObject();
                o.addProperty("id", v.id);
                o.addProperty("buy_price", v.buyCode == 0 ? v.buyPrice : -1);
                o.addProperty("buy_code", v.buyCode);
                o.addProperty("buy_limit", v.buyLimit);
                o.addProperty("sell_price", v.sellCode == 0 ? v.sellPrice : -1);
                o.addProperty("market_price", v.marketCode == 0 ? v.marketPrice : -1);
                o.addProperty("stock", v.stock);
                views.add(o);
            }
        } catch (Exception e) {
            // 求价异常不应拖垮 overview
            DeltaNexus.LOGGER.warn("[DN] 交易行目录求值失败: {}", e.getMessage());
        }
        trade.add("views", views);

        JsonArray feeds = new JsonArray();
        for (com.deltanexus.system.trade.MarketFeed f : com.deltanexus.system.trade.TradeFeedRegistry.all()) {
            JsonObject o = new JsonObject();
            o.addProperty("id", f.id());
            o.addProperty("desc", f.description());
            try {
                com.deltanexus.system.trade.FeedSnapshot snap = f.snapshot();
                o.addProperty("rows", snap.size());
                o.addProperty("loaded_at", snap.loadedAtEpochMs());
            } catch (Exception e) {
                o.addProperty("rows", 0);
            }
            feeds.add(o);
        }
        trade.add("feeds", feeds);
        return trade;
    }

    private static JsonObject recipeJson(Recipe r) {
        JsonObject o = new JsonObject();
        o.addProperty("recipe_id", r.recipeId);
        o.addProperty("display_name", r.displayName());
        o.addProperty("workbench", r.workbenchId());
        o.addProperty("required_level", r.requiredLevel);
        o.addProperty("base_duration", r.baseDuration);
        o.addProperty("max_parallel", r.maxParallel);
        JsonArray in = new JsonArray();
        for (Recipe.Ingredient ing : r.input) {
            in.add(ing.toJson(false));
        }
        o.add("input", in);
        JsonArray out = new JsonArray();
        for (Recipe.Output ou : r.output) {
            out.add(ou.toJson(true));
        }
        o.add("output", out);
        return o;
    }

    // ------------------------------------------------------------------
    // 操作：配置 / 工作台 / 配方 / 升级树 / 玩家（与 /dn 指令等价）
    // ------------------------------------------------------------------

    /**
     * 顶栏「重载配置」：W14（A4）起与 {@code /dn reload} 共用 {@link DnReloadService#reloadAll}，
     * 回执带 Result 计数（recipes/maxLevel/workbenches，保留原有 {@code ok} 字段兼容）。
     */
    private static JsonObject doReload() {
        return reloadResultObject(DnReloadService.reloadAll(currentServer));
    }

    /** 全量热重载结果的 JSON 回执（ok/msg + Result 计数；自动扩容时附加提示）。 */
    private static JsonObject reloadResultObject(DnReloadService.Result result) {
        JsonObject root = ok(msg("msg.dn.reload.done", result.recipes(), result.maxLevel(), result.workbenches())
                + (result.rowsExpanded() ? "；" + rowsExpandedSuffix() : ""));
        root.addProperty("recipes", result.recipes());
        root.addProperty("maxLevel", result.maxLevel());
        root.addProperty("workbenches", result.workbenches());
        return root;
    }

    /** {@code msg.dn.tree.rows_expanded} 的消息文本（3 处共用；只共享文本，分支逻辑各自保留）。 */
    private static String rowsExpandedSuffix() {
        return msg("msg.dn.tree.rows_expanded", UpgradeConfig.get().maxUnlockSlots(),
                ModConfig.warehouseRows(), ModConfig.warehouseRows() * 9);
    }

    private static JsonObject doExport() {
        RecipeCache.get().exportBackup();
        return ok(msg("msg.dn.export.done"));
    }

    private static JsonObject workbenchAdd(JsonObject body) {
        String id = str(body, "id");
        String display = str(body, "display");
        if (id.isEmpty()) {
            return err("缺少工作台 id");
        }
        String lower = id.toLowerCase(java.util.Locale.ROOT);
        if (WorkbenchRegistry.get().exists(lower)) {
            return err(msg("msg.dn.workbench.exists", lower));
        }
        WorkbenchRegistry.get().add(new WorkbenchRegistry.Workbench(lower, display.isEmpty() ? lower : display, lower));
        WorkbenchRegistry.get().save();
        try {
            java.nio.file.Files.createDirectories(RecipeCache.get().recipesDir().resolve(lower));
        } catch (Exception ignored) {
        }
        RecipeCache.get().reload();
        return ok(msg("msg.dn.workbench.added", lower, display, lower));
    }

    private static JsonObject workbenchRemove(JsonObject body) {
        String id = str(body, "id").toLowerCase(java.util.Locale.ROOT);
        if (WorkbenchRegistry.get().remove(id) == null) {
            return err(msg("msg.dn.workbench.not_found", id));
        }
        WorkbenchRegistry.get().save();
        return ok(msg("msg.dn.workbench.removed", id));
    }

    private static JsonObject workbenchRename(JsonObject body) {
        String id = str(body, "id").toLowerCase(java.util.Locale.ROOT);
        WorkbenchRegistry.Workbench wb = WorkbenchRegistry.get().getById(id);
        if (wb == null) {
            return err(msg("msg.dn.workbench.not_found", id));
        }
        wb.display = str(body, "display");
        WorkbenchRegistry.get().save();
        return ok(msg("msg.dn.workbench.renamed", id, wb.display));
    }

    private static JsonObject recipeAdd(JsonObject body) {
        String wb = str(body, "workbench");
        String recipeId = str(body, "recipe_id");
        if (recipeId.isEmpty()) {
            return err("缺少配方 id");
        }
        try {
            ManufacturingService.createRecipe(wb, recipeId);
            return ok(msg("msg.dn.recipe.saved", recipeId));
        } catch (IllegalArgumentException e) {
            return err(msg("msg.dn.workbench.not_found", wb));
        }
    }

    private static JsonObject recipeRemove(JsonObject body) {
        String id = str(body, "recipe_id");
        if (!ManufacturingService.removeRecipe(id)) {
            return err(msg("msg.dn.recipe.not_found"));
        }
        return ok(msg("msg.dn.recipe.removed", id));
    }

    private static JsonObject recipeRename(JsonObject body) {
        Recipe r = RecipeCache.get().get(str(body, "recipe_id"));
        if (r == null) {
            return err(msg("msg.dn.recipe.not_found"));
        }
        r.displayName = str(body, "display_name");
        RecipeCache.get().saveSingleRecipe(r);
        return ok(msg("msg.dn.recipe.renamed", r.recipeId, r.displayName));
    }

    private static JsonObject recipeInputAdd(JsonObject body) {
        Recipe r = RecipeCache.get().get(str(body, "recipe_id"));
        if (r == null) {
            return err(msg("msg.dn.recipe.not_found"));
        }
        String item = str(body, "item");
        if (ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(item)) == null) {
            return err("物品不存在: " + item);
        }
        Recipe.Ingredient ing = new Recipe.Ingredient();
        ing.item = item;
        ing.count = Math.max(1, body.has("count") ? body.get("count").getAsInt() : 1);
        ing.readNbtJson(body);
        r.input.add(ing);
        RecipeCache.get().saveSingleRecipe(r);
        return ok(msg("msg.dn.recipe.add_input_ok", r.recipeId));
    }

    private static JsonObject recipeInputRemove(JsonObject body) {
        String id = str(body, "recipe_id");
        int index = JsonReads.intOr(body, "index", -1);
        Recipe r = RecipeCache.get().get(id);
        if (r == null || index < 0 || index >= r.input.size()) {
            return err(msg("msg.dn.recipe.del_failed", id, index));
        }
        r.input.remove(index);
        RecipeCache.get().saveSingleRecipe(r);
        return ok(msg("msg.dn.recipe.del_input_ok", id, index));
    }

    private static JsonObject recipeOutputAdd(JsonObject body) {
        Recipe r = RecipeCache.get().get(str(body, "recipe_id"));
        if (r == null) {
            return err(msg("msg.dn.recipe.not_found"));
        }
        String item = str(body, "item");
        if (ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(item)) == null) {
            return err("物品不存在: " + item);
        }
        Recipe.Output out = new Recipe.Output();
        out.item = item;
        out.count = Math.max(1, body.has("count") ? body.get("count").getAsInt() : 1);
        out.nbt = JsonReads.rawStr(body, "nbt", "");
        r.output.add(out);
        RecipeCache.get().saveSingleRecipe(r);
        return ok(msg("msg.dn.recipe.add_output_ok", r.recipeId));
    }

    private static JsonObject recipeOutputRemove(JsonObject body) {
        String id = str(body, "recipe_id");
        int index = JsonReads.intOr(body, "index", -1);
        Recipe r = RecipeCache.get().get(id);
        if (r == null || index < 0 || index >= r.output.size()) {
            return err(msg("msg.dn.recipe.del_failed", id, index));
        }
        r.output.remove(index);
        RecipeCache.get().saveSingleRecipe(r);
        return ok(msg("msg.dn.recipe.del_output_ok", id, index));
    }

    /** 修改配方原料数量（按索引，1.0.4）。 */
    private static JsonObject recipeInputUpdate(JsonObject body) {
        String id = str(body, "recipe_id");
        int index = JsonReads.intOr(body, "index", -1);
        int count = JsonReads.intOr(body, "count", -1);
        if (!ManufacturingService.setRecipeInputCount(id, index, count)) {
            return err(msg("msg.dn.recipe.set_failed", id, index));
        }
        return ok(msg("msg.dn.recipe.set_input_ok", id, index, count));
    }

    /** 修改配方产物数量（按索引，1.0.4）。 */
    private static JsonObject recipeOutputUpdate(JsonObject body) {
        String id = str(body, "recipe_id");
        int index = JsonReads.intOr(body, "index", -1);
        int count = JsonReads.intOr(body, "count", -1);
        if (!ManufacturingService.setRecipeOutputCount(id, index, count)) {
            return err(msg("msg.dn.recipe.set_failed", id, index));
        }
        return ok(msg("msg.dn.recipe.set_output_ok", id, index, count));
    }

    private static JsonObject recipeTime(JsonObject body) {
        String id = str(body, "recipe_id");
        long seconds = JsonReads.longOr(body, "seconds", -1);
        if (!ManufacturingService.setRecipeTime(id, seconds)) {
            return err(msg("msg.dn.recipe.not_found"));
        }
        return ok(msg("msg.dn.recipe.time_set", id, seconds));
    }

    private static JsonObject recipeLevel(JsonObject body) {
        String id = str(body, "recipe_id");
        int level = JsonReads.intOr(body, "level", -1);
        if (!ManufacturingService.setRecipeLevel(id, level)) {
            return err(msg("msg.dn.recipe.not_found"));
        }
        return ok(msg("msg.dn.recipe.level_set", id, level));
    }

    private static JsonObject recipeParallel(JsonObject body) {
        String id = str(body, "recipe_id");
        int limit = JsonReads.intOr(body, "limit", -1);
        if (!ManufacturingService.setRecipeParallel(id, limit)) {
            return err(msg("msg.dn.recipe.not_found"));
        }
        return ok(msg("msg.dn.recipe.parallel_set", id, limit));
    }

    /** 复制配方为新 id（保留同工作台与全部字段，1.0.4 网页批编辑）。 */
    private static JsonObject recipeCopy(JsonObject body) {
        String id = str(body, "recipe_id");
        String newId = str(body, "new_recipe_id");
        if (newId.isBlank()) {
            return err("新配方 id 不能为空");
        }
        RecipeCache cache = RecipeCache.get();
        Recipe src = cache.get(id);
        if (src == null) {
            return err(msg("msg.dn.recipe.not_found", id));
        }
        newId = newId.trim().toLowerCase();
        if (!newId.matches("[a-z0-9_\\-.]+")) {
            return err("配方 id 只能含小写字母/数字/下划线/连字符/点: " + newId);
        }
        if (cache.get(newId) != null) {
            return err("配方 id 已存在: " + newId);
        }
        Recipe copy = new Recipe();
        copy.type = src.type;
        copy.recipeId = newId;
        copy.displayName = src.displayName;
        copy.requiredLevel = src.requiredLevel;
        copy.baseDuration = src.baseDuration;
        copy.maxParallel = src.maxParallel;
        for (Recipe.Ingredient ing : src.input) {
            Recipe.Ingredient c = new Recipe.Ingredient();
            c.item = ing.item;
            c.count = ing.count;
            c.nbt = ing.nbt;
            c.matchMode = ing.matchMode;
            c.matchKeys.putAll(ing.matchKeys);
            copy.input.add(c);
        }
        for (Recipe.Output o : src.output) {
            Recipe.Output c = new Recipe.Output();
            c.item = o.item;
            c.count = o.count;
            c.nbt = o.nbt;
            copy.output.add(c);
        }
        cache.saveSingleRecipe(copy);
        return ok("已复制配方 " + id + " → " + newId);
    }

    /** 批量改参数（耗时/等级），一次落盘并重载。 */
    private static JsonObject recipeBatch(JsonObject body) {
        JsonArray ids = body.has("ids") ? body.getAsJsonArray("ids") : null;
        if (ids == null || ids.size() == 0) {
            return err("未选择任何配方");
        }
        boolean hasTime = body.has("seconds") && !body.get("seconds").isJsonNull() && body.get("seconds").getAsLong() >= 1;
        boolean hasLevel = body.has("level") && !body.get("level").isJsonNull() && body.get("level").getAsInt() >= 0;
        if (!hasTime && !hasLevel) {
            return err("请至少填写耗时或等级一项");
        }
        long seconds = hasTime ? body.get("seconds").getAsLong() : -1;
        int level = hasLevel ? body.get("level").getAsInt() : -1;
        RecipeCache cache = RecipeCache.get();
        int n = 0;
        for (JsonElement e : ids) {
            Recipe r = cache.get(e.getAsString());
            if (r == null) {
                continue;
            }
            if (hasTime) {
                r.baseDuration = Math.max(1, seconds);
            }
            if (hasLevel) {
                r.requiredLevel = Math.max(0, level);
            }
            cache.saveSingleRecipe(r);
            n++;
        }
        if (n == 0) {
            return err("没有有效的配方可更新");
        }
        return ok("已批量更新 " + n + " 个配方");
    }

    private static JsonObject treeAdd(JsonObject body) {
        return treeAdd(body, false, "msg.dn.tree.added");
    }

    private static JsonObject treeRemove(JsonObject body) {
        return treeRemove(body, false, "msg.dn.tree.level_not_found", "msg.dn.tree.saved");
    }

    private static JsonObject treeCost(JsonObject body) {
        return treeCost(body, false, "msg.dn.tree.cost_set");
    }

    private static JsonObject treeSlots(JsonObject body) {
        int level = JsonReads.intOr(body, "level", -1);
        int slots = JsonReads.intOr(body, "slots", -1);
        if (level < 1 || slots < 1) {
            return err("参数不合法");
        }
        ManufacturingService.setTreeSlots(level, slots);
        boolean expanded = ManufacturingService.autoExpandRows();
        if (expanded) {
            ManufacturingService.applyRowsToOnline(currentServer);
            return ok(msg("msg.dn.tree.slots_set", level, slots) + "；" + rowsExpandedSuffix());
        }
        return ok(msg("msg.dn.tree.slots_set", level, slots));
    }

    private static JsonObject treeItemAdd(JsonObject body) {
        return treeItemAdd(body, false, "msg.dn.tree.add_item_ok");
    }

    private static JsonObject treeItemRemove(JsonObject body) {
        return treeItemRemove(body, false, "msg.dn.tree.del_item_failed", "msg.dn.tree.del_item_ok");
    }

    /** 修改升级所需材料数量（按索引，1.0.4）。 */
    private static JsonObject treeItemUpdate(JsonObject body) {
        return treeItemUpdate(body, false, "msg.dn.tree.item_set_failed", "msg.dn.tree.item_set_ok");
    }

    // ------------------------------------------------------------------
    // 升级树共享实现（仓库 / 安全箱两套 handler 逐字同构，此处参数化）
    //
    // 约定：所有消息键都由调用方显式传入，<b>不能</b>由 safe 推导——安全箱有两处刻意复用
    // 仓库的消息键（材料删除失败、材料数量设置失败/成功），推导会改变对外文案。
    // ------------------------------------------------------------------

    private static JsonObject treeAdd(JsonObject body, boolean safe, String addedKey) {
        int level = JsonReads.intOr(body, "level", -1);
        if (level < 1) {
            return err("等级必须 >= 1");
        }
        if (safe) {
            UpgradeConfig.get().safeGetOrCreate(level);
        } else {
            UpgradeConfig.get().getOrCreate(level);
        }
        UpgradeConfig.get().saveNow();
        return ok(msg(addedKey, level));
    }

    private static JsonObject treeRemove(JsonObject body, boolean safe, String notFoundKey, String savedKey) {
        int level = JsonReads.intOr(body, "level", -1);
        if (safe) {
            // 安全箱：交由 ManufacturingService.removeSafeLevel 处理（它会重写安全箱文件）
            if (!ManufacturingService.removeSafeLevel(level)) {
                return err(msg(notFoundKey, level));
            }
            return ok(msg(savedKey));
        }
        // 仓库：内联 JsonArray 迭代器删除后把整份树交回 ManufacturingService.saveUpgradeTree
        JsonObject tree = UpgradeConfig.get().toJson();
        JsonArray arr = tree.has("warehouse_upgrades") ? tree.getAsJsonArray("warehouse_upgrades") : new JsonArray();
        boolean removed = false;
        for (java.util.Iterator<JsonElement> it = arr.iterator(); it.hasNext(); ) {
            JsonElement el = it.next();
            if (el.isJsonObject() && el.getAsJsonObject().has("level")
                    && el.getAsJsonObject().get("level").getAsInt() == level) {
                it.remove();
                removed = true;
            }
        }
        if (!removed) {
            return err(msg(notFoundKey, level));
        }
        ManufacturingService.saveUpgradeTree(tree.toString());
        return ok(msg(savedKey));
    }

    private static JsonObject treeCost(JsonObject body, boolean safe, String costSetKey) {
        int level = JsonReads.intOr(body, "level", -1);
        int cost = JsonReads.intOr(body, "cost", -1);
        if (level < 1 || cost < 0) {
            return err("参数不合法");
        }
        if (safe) {
            ManufacturingService.setSafeTreeCost(level, cost);
        } else {
            ManufacturingService.setTreeCost(level, cost);
        }
        return ok(msg(costSetKey, level, cost));
    }

    private static JsonObject treeItemAdd(JsonObject body, boolean safe, String okKey) {
        int level = JsonReads.intOr(body, "level", -1);
        String item = str(body, "item");
        if (level < 1 || ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(item)) == null) {
            return err("参数不合法或物品不存在: " + item);
        }
        int count = Math.max(1, body.has("count") ? body.get("count").getAsInt() : 1);
        UpgradeConfig.RequiredItem req = new UpgradeConfig.RequiredItem();
        req.item = item;
        req.count = count;
        req.readNbtJson(body);
        if (safe) {
            UpgradeConfig.get().safeAddRequiredItem(level, req);
        } else {
            UpgradeConfig.get().addRequiredItem(level, req);
        }
        return ok(msg(okKey, level));
    }

    private static JsonObject treeItemRemove(JsonObject body, boolean safe, String failKey, String okKey) {
        int level = JsonReads.intOr(body, "level", -1);
        int index = JsonReads.intOr(body, "index", -1);
        boolean removed = safe
                ? UpgradeConfig.get().safeRemoveRequiredItem(level, index)
                : UpgradeConfig.get().removeRequiredItem(level, index);
        if (!removed) {
            return err(msg(failKey, level, index));
        }
        return ok(msg(okKey, level, index));
    }

    private static JsonObject treeItemUpdate(JsonObject body, boolean safe, String failKey, String okKey) {
        int level = JsonReads.intOr(body, "level", -1);
        int index = JsonReads.intOr(body, "index", -1);
        int count = JsonReads.intOr(body, "count", -1);
        boolean applied = safe
                ? ManufacturingService.setSafeTreeItemCount(level, index, count)
                : ManufacturingService.setTreeItemCount(level, index, count);
        if (!applied) {
            return err(msg(failKey, level, index));
        }
        return ok(msg(okKey, level, index, count));
    }

    private static JsonObject settingSpeed(JsonObject body) {
        double v = JsonReads.doubleOr(body, "multiplier", -1);
        if (v < 0.01 || v > 100.0) {
            return err("倍率范围 0.01 ~ 100");
        }
        ModConfig.setAndSave(ModConfig.TIME_MULTIPLIER, v);
        return ok(msg("msg.dn.config.set", msg("gui.dn.config.speed"), v));
    }

    private static JsonObject settingQueue(JsonObject body) {
        int v = JsonReads.intOr(body, "size", -1);
        if (v < 1 || v > 100) {
            return err("队列范围 1 ~ 100");
        }
        ModConfig.setAndSave(ModConfig.MAX_QUEUE_SIZE, v);
        return ok(msg("msg.dn.config.set", msg("gui.dn.config.queue"), v));
    }

    private static JsonObject settingMode(JsonObject body) {
        String mode = str(body, "mode");
        if (!mode.equals("offline") && !mode.equals("online")) {
            return err("mode 仅支持 offline/online");
        }
        ModConfig.setAndSave(ModConfig.MANUFACTURE_MODE, mode);
        return ok(msg("msg.dn.config.set", msg("gui.dn.config.mode"), msg("gui.dn.config.mode_" + mode)));
    }

    private static JsonObject settingCurrency(JsonObject body) {
        String type = str(body, "type");
        switch (type) {
            case "scoreboard" -> {
                String obj = str(body, "objective");
                if (obj.isEmpty()) {
                    return err("缺少计分板目标名");
                }
                ModConfig.CURRENCY_TYPE.set("scoreboard");
                ModConfig.setAndSave(ModConfig.CURRENCY_SCOREBOARD, obj);
                return ok(msg("msg.dn.config.set", msg("gui.dn.config.currency"), "scoreboard:" + obj));
            }
            case "vault" -> {
                if (!CurrencyManager.isVaultAvailable()) {
                    return err(CurrencyManager.isVaultApiPresent()
                            ? msg("msg.dn.config.vault_no_provider") : msg("msg.dn.config.vault_missing"));
                }
                ModConfig.setAndSave(ModConfig.CURRENCY_TYPE, "vault");
                return ok(msg("msg.dn.config.set", msg("gui.dn.config.currency"), "vault"));
            }
            case "playerpoints" -> {
                if (!CurrencyManager.isPlayerPointsAvailable()) {
                    return err(msg("msg.dn.config.playerpoints_missing"));
                }
                ModConfig.setAndSave(ModConfig.CURRENCY_TYPE, "playerpoints");
                return ok(msg("msg.dn.config.set", msg("gui.dn.config.currency"), "playerpoints"));
            }
            default -> {
                return err("type 仅支持 scoreboard/vault/playerpoints（item 已移除）");
            }
        }
    }

    private static JsonObject settingRows(JsonObject body) {
        int v = JsonReads.intOr(body, "rows", -1);
        if (v < 1 || v > ModConfig.WAREHOUSE_ROWS_MAX) {
            return err("行数范围 1 ~ " + ModConfig.WAREHOUSE_ROWS_MAX);
        }
        ModConfig.setAndSave(ModConfig.WAREHOUSE_ROWS, v);
        boolean expanded = ManufacturingService.autoExpandRows();
        ManufacturingService.applyRowsToOnline(currentServer);
        if (expanded) {
            return ok(rowsExpandedSuffix());
        }
        return ok(msg("msg.dn.config.set", msg("gui.dn.config.wh_rows"), v));
    }

    private static JsonObject settingSlots(JsonObject body) {
        int v = JsonReads.intOr(body, "slots", -1);
        if (v < 0 || v > 576) {
            return err("槽位范围 0 ~ 576");
        }
        ModConfig.setAndSave(ModConfig.BASE_SLOTS, v);
        return ok(msg("msg.dn.config.set", msg("gui.dn.config.wh_slots"), v));
    }

    /** 设置安全箱默认尺寸（1 ~ 3 x 1 ~ 3，1.1.0Alpha）。 */
    private static JsonObject settingSafeSize(JsonObject body) {
        int w = JsonReads.intOr(body, "width", -1);
        int h = JsonReads.intOr(body, "height", -1);
        if (w < 1 || w > 3 || h < 1 || h > 3) {
            return err("尺寸范围：宽 x 高各为 1 ~ 3");
        }
        ModConfig.SAFE_BOX_WIDTH.set(w);
        ModConfig.SAFE_BOX_HEIGHT.set(h);
        ModConfig.saveSpec();
        return ok(msg("msg.dn.config.set", msg("gui.dn.config.safe_size"), w + "x" + h));
    }

    // ------------------------------------------------------------------
    // 格式背包配置（2.0.2Alpha：物品尺寸 + 快捷栏规则）
    // ------------------------------------------------------------------

    private static JsonObject gridSizeSet(JsonObject body) {
        String item = str(body, "item");
        int w = JsonReads.intOr(body, "w", -1);
        int h = JsonReads.intOr(body, "h", -1);
        if (item.isEmpty() || ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(item)) == null
                || w < 1 || w > 9 || h < 1 || h > 9) {
            return err("参数不合法或物品不存在: " + item);
        }
        if (!com.deltanexus.system.grid.ItemSizeConfig.setSize(item, w, h)) {
            return err(msg("msg.dn.grid.size_invalid"));
        }
        ManufacturingService.broadcastGridConfig();
        return ok(msg("msg.dn.grid.size_set", item, w, h));
    }

    private static JsonObject gridSizeRemove(JsonObject body) {
        String item = str(body, "item");
        if (!com.deltanexus.system.grid.ItemSizeConfig.removeSize(item)) {
            return err(msg("msg.dn.grid.size_not_found", item));
        }
        ManufacturingService.broadcastGridConfig();
        return ok(msg("msg.dn.grid.size_removed", item));
    }

    private static JsonObject gridHotbar(JsonObject body) {
        String rules = str(body, "rules");
        if (!com.deltanexus.system.grid.GridConfig.setRules(rules)) {
            return err(msg("msg.dn.grid.hotbar_invalid"));
        }
        ManufacturingService.broadcastGridConfig();
        return ok(msg("msg.dn.grid.hotbar_set", rules));
    }

    // ------------------------------------------------------------------
    // 装备登记表（0.5.0Beta）
    // ------------------------------------------------------------------

    private static JsonObject gearSet(JsonObject body) {
        String item = str(body, "item");
        String kind = str(body, "kind");
        int w = JsonReads.intOr(body, "w", -1);
        int h = JsonReads.intOr(body, "h", -1);
        if (item.isEmpty() || kind.isEmpty() || w < 1 || w > 9 || h < 1 || h > 9) {
            return err("参数不合法: " + item);
        }
        if (!com.deltanexus.system.grid.GearConfig.set(item, kind, w, h)) {
            return err("登记失败，物品或种类不存在: " + item + " / " + kind);
        }
        com.deltanexus.system.grid.GearConfig.GearSpec spec =
                com.deltanexus.system.grid.GearConfig.all().get(item);
        int cw = spec == null ? w : spec.size().w();
        int ch = spec == null ? h : spec.size().h();
        return ok("已登记 " + item + " 为 " + kind + " " + cw + "×" + ch
                + (cw != w || ch != h ? "（超出上限已夹取）" : ""));
    }

    private static JsonObject gearRemove(JsonObject body) {
        String item = str(body, "item");
        if (!com.deltanexus.system.grid.GearConfig.remove(item)) {
            return err("该物品未被登记为装备: " + item);
        }
        return ok("已取消登记 " + item);
    }

    // ------------------------------------------------------------------
    // 全局 lore（0.5.1Beta，P8）
    // ------------------------------------------------------------------

    /** 全局 lore 规则快照：Web 编辑器「全局 lore」页数据源。 */
    private static JsonArray loreJson() {
        JsonArray arr = new JsonArray();
        for (com.deltanexus.system.config.GlobalLoreConfig.Rule r
                : com.deltanexus.system.config.GlobalLoreConfig.get().rules()) {
            JsonObject o = new JsonObject();
            o.addProperty("id", r.id);
            o.addProperty("enabled", r.enabled);
            o.addProperty("item", r.item);
            o.addProperty("match_mode", (r.matchMode == null
                    ? com.deltanexus.system.common.NbtSpec.MatchMode.ID : r.matchMode).key);
            if (r.nbt != null && !r.nbt.isBlank()) {
                o.addProperty("nbt", r.nbt);
            }
            JsonArray lore = new JsonArray();
            for (String line : r.lore) {
                lore.add(line == null ? "" : line);
            }
            o.add("lore", lore);
            arr.add(o);
        }
        return arr;
    }

    private static JsonObject loreAdd(JsonObject body) {
        String id = str(body, "id").toLowerCase(java.util.Locale.ROOT);
        String item = str(body, "item").toLowerCase(java.util.Locale.ROOT);
        if (!validLoreId(id)) {
            return err("规则 id 只能包含小写字母、数字、下划线、点、连字符");
        }
        if (ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(item)) == null) {
            return err("未知物品 ID: " + item);
        }
        com.deltanexus.system.config.GlobalLoreConfig cfg =
                com.deltanexus.system.config.GlobalLoreConfig.get();
        if (cfg.idTaken(id)) {
            return err("规则 id 已存在: " + id);
        }
        com.deltanexus.system.config.GlobalLoreConfig.Rule r =
                new com.deltanexus.system.config.GlobalLoreConfig.Rule();
        r.id = id;
        r.enabled = true;
        r.item = item;
        r.matchMode = com.deltanexus.system.common.NbtSpec.MatchMode.parse(str(body, "match_mode"));
        r.nbt = body.has("nbt") ? body.get("nbt").getAsString() : "";
        r.normalizeMatch();
        cfg.add(r);
        cfg.save();
        refreshLoreOnline();
        return ok("已新增全局 lore 规则 " + id);
    }

    private static JsonObject loreRemove(JsonObject body) {
        String id = str(body, "id");
        com.deltanexus.system.config.GlobalLoreConfig cfg =
                com.deltanexus.system.config.GlobalLoreConfig.get();
        if (!cfg.remove(id)) {
            return err("规则不存在: " + id);
        }
        cfg.save();
        refreshLoreOnline();
        return ok("已删除全局 lore 规则 " + id);
    }

    private static JsonObject loreUpdate(JsonObject body) {
        String id = str(body, "id");
        com.deltanexus.system.config.GlobalLoreConfig.Rule r =
                com.deltanexus.system.config.GlobalLoreConfig.get().byId(id);
        if (r == null) {
            return err("规则不存在: " + id);
        }
        String item = str(body, "item").toLowerCase(java.util.Locale.ROOT);
        if (ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(item)) == null) {
            return err("未知物品 ID: " + item);
        }
        r.item = item;
        r.enabled = !body.has("enabled") || body.get("enabled").getAsBoolean();
        r.matchMode = com.deltanexus.system.common.NbtSpec.MatchMode.parse(str(body, "match_mode"));
        r.nbt = body.has("nbt") ? body.get("nbt").getAsString() : "";
        r.matchKeys.clear();
        r.normalizeMatch();
        r.lore.clear();
        if (body.has("lore") && body.get("lore").isJsonArray()) {
            for (com.google.gson.JsonElement e : body.getAsJsonArray("lore")) {
                r.lore.add(e.isJsonNull() ? "" : e.getAsString());
            }
        }
        com.deltanexus.system.config.GlobalLoreConfig.get().save();
        refreshLoreOnline();
        return ok("已保存规则 " + id);
    }

    private static boolean validLoreId(String id) {
        return id != null && id.matches("[a-z0-9_.-]+");
    }

    /** lore 规则变更后对在线玩家重下发（与 {@code /dn lore} 指令同一时机）。 */
    private static void refreshLoreOnline() {
        if (currentServer == null) {
            return;
        }
        com.deltanexus.system.server.LoreRuleService.sendToAll(currentServer);
    }

    private static JsonObject gridClassSet(JsonObject body) {
        String name = str(body, "name");
        int r = JsonReads.intOr(body, "r", -1);
        int g = JsonReads.intOr(body, "g", -1);
        int b = JsonReads.intOr(body, "b", -1);
        int a = JsonReads.intOr(body, "a", 255);
        if (name.isEmpty() || r < 0 || r > 255 || g < 0 || g > 255 || b < 0 || b > 255
                || a < 0 || a > 255) {
            return err(msg("msg.dn.class.invalid"));
        }
        if (!com.deltanexus.system.grid.GridClassConfig.setClass(name, r, g, b, a)) {
            return err(msg("msg.dn.class.invalid"));
        }
        ManufacturingService.broadcastGridConfig();
        return ok(msg("msg.dn.class.set", name, r, g, b));
    }

    private static JsonObject gridClassRemove(JsonObject body) {
        String name = str(body, "name");
        if (!com.deltanexus.system.grid.GridClassConfig.removeClass(name)) {
            return err(msg("msg.dn.class.not_found", name));
        }
        ManufacturingService.broadcastGridConfig();
        return ok(msg("msg.dn.class.removed", name));
    }

    private static JsonObject gridClassSetItem(JsonObject body) {
        String item = str(body, "item");
        String name = str(body, "name");
        if (!com.deltanexus.system.grid.GridClassConfig.setItemClass(item, name)) {
            return err(msg("msg.dn.class.setclass_invalid", item, name));
        }
        ManufacturingService.broadcastGridConfig();
        return ok(msg("msg.dn.class.setclass_done", item, name));
    }

    private static JsonObject gridClassUnsetItem(JsonObject body) {
        String item = str(body, "item");
        if (!com.deltanexus.system.grid.GridClassConfig.unsetItemClass(item)) {
            return err(msg("msg.dn.grid.size_not_found", item));
        }
        ManufacturingService.broadcastGridConfig();
        return ok(msg("msg.dn.class.unsetclass_done", item));
    }

    // ------------------------------------------------------------------
    // 安全箱升级树（1.1.0Alpha，与仓库升级树同构）
    // ------------------------------------------------------------------

    private static JsonObject safeTreeAdd(JsonObject body) {
        int level = JsonReads.intOr(body, "level", -1);
        if (level < 1) {
            return err("等级必须 >= 1");
        }
        UpgradeConfig.get().safeGetOrCreate(level);
        UpgradeConfig.get().saveNow();
        return ok(msg("msg.dn.safe.tree.added", level));
    }

    private static JsonObject safeTreeRemove(JsonObject body) {
        int level = JsonReads.intOr(body, "level", -1);
        if (!ManufacturingService.removeSafeLevel(level)) {
            return err(msg("msg.dn.safe.tree.level_not_found", level));
        }
        return ok(msg("msg.dn.safe.tree.saved"));
    }

    private static JsonObject safeTreeCost(JsonObject body) {
        int level = JsonReads.intOr(body, "level", -1);
        int cost = JsonReads.intOr(body, "cost", -1);
        if (level < 1 || cost < 0) {
            return err("参数不合法");
        }
        ManufacturingService.setSafeTreeCost(level, cost);
        return ok(msg("msg.dn.safe.tree.cost_set", level, cost));
    }

    private static JsonObject safeTreeDims(JsonObject body) {
        int level = JsonReads.intOr(body, "level", -1);
        int rows = JsonReads.intOr(body, "rows", -1);
        int cols = JsonReads.intOr(body, "cols", -1);
        if (level < 1 || rows < 1 || rows > 3 || cols < 1 || cols > 3) {
            return err("参数不合法：行/列各为 1 ~ 3");
        }
        ManufacturingService.setSafeTreeDims(level, rows, cols);
        return ok(msg("msg.dn.safe.tree.dims_set", level, rows, cols, rows * cols));
    }

    private static JsonObject safeTreeItemAdd(JsonObject body) {
        int level = JsonReads.intOr(body, "level", -1);
        String item = str(body, "item");
        if (level < 1 || ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(item)) == null) {
            return err("参数不合法或物品不存在: " + item);
        }
        int count = Math.max(1, body.has("count") ? body.get("count").getAsInt() : 1);
        UpgradeConfig.RequiredItem req = new UpgradeConfig.RequiredItem();
        req.item = item;
        req.count = count;
        req.readNbtJson(body);
        UpgradeConfig.get().safeAddRequiredItem(level, req);
        return ok(msg("msg.dn.safe.tree.add_item_ok", level));
    }

    private static JsonObject safeTreeItemRemove(JsonObject body) {
        int level = JsonReads.intOr(body, "level", -1);
        int index = JsonReads.intOr(body, "index", -1);
        if (!UpgradeConfig.get().safeRemoveRequiredItem(level, index)) {
            return err(msg("msg.dn.tree.del_item_failed", level, index));
        }
        return ok(msg("msg.dn.safe.tree.del_item_ok", level, index));
    }

    private static JsonObject safeTreeItemUpdate(JsonObject body) {
        int level = JsonReads.intOr(body, "level", -1);
        int index = JsonReads.intOr(body, "index", -1);
        int count = JsonReads.intOr(body, "count", -1);
        if (!ManufacturingService.setSafeTreeItemCount(level, index, count)) {
            return err(msg("msg.dn.tree.item_set_failed", level, index));
        }
        return ok(msg("msg.dn.tree.item_set_ok", level, index, count));
    }

    // ------------------------------------------------------------------
    // 安全箱 NBT 限制（1.1.0Alpha）
    // ------------------------------------------------------------------

    /** 添加安全箱 NBT 限制规则：{item?(空=任意), nbt?, match_mode?, match_keys?}。 */
    private static JsonObject safeRestrictAdd(JsonObject body) {
        String item = str(body, "item");
        if (!item.isEmpty() && !"any".equalsIgnoreCase(item)
                && ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(item)) == null) {
            return err("物品不存在: " + item);
        }
        SafeBoxRestrictions.Rule rule = new SafeBoxRestrictions.Rule();
        rule.item = item.isEmpty() || "any".equalsIgnoreCase(item) ? "" : item;
        rule.readNbtJson(body);
        if ((rule.nbt == null || rule.nbt.isBlank()) && rule.matchKeys.isEmpty()) {
            return err("缺少 NBT 字符串");
        }
        if (rule.matchMode == com.deltanexus.system.common.NbtSpec.MatchMode.ID) {
            rule.matchMode = com.deltanexus.system.common.NbtSpec.MatchMode.PARTIAL_NBT;
        }
        int index = SafeBoxRestrictions.add(rule);
        return ok(msg("msg.dn.safe.restrict.added", index, rule.item.isEmpty() ? "any" : rule.item, rule.matchMode.key));
    }

    private static JsonObject safeRestrictRemove(JsonObject body) {
        int index = JsonReads.intOr(body, "index", -1);
        if (!SafeBoxRestrictions.remove(index)) {
            return err(msg("msg.dn.safe.restrict.not_found", index));
        }
        return ok(msg("msg.dn.safe.restrict.removed", index));
    }

    // ------------------------------------------------------------------
    // 权限管理（1.1.0Alpha）
    // ------------------------------------------------------------------

    /** 设置玩家权限覆盖（type: warehouse / workbench / special / all）。 */
    private static JsonObject permSet(JsonObject body) {
        String name = str(body, "name");
        String type = str(body, "type");
        if (name.isEmpty() || !body.has("allow")) {
            return err("缺少玩家名或 allow");
        }
        boolean allow = body.get("allow").getAsBoolean();
        int t = permTypeOf(type);
        if (t < -1) {
            return err("type 仅支持 warehouse/workbench/special/safe_box/trade/gear/all");
        }
        PermissionManager.setOverride(name, t, allow);
        return ok(msg("msg.dn.perm.set", name, type, allow ? "允许" : "拒绝"));
    }

    private static JsonObject permRemove(JsonObject body) {
        String name = str(body, "name");
        if (!PermissionManager.removeOverride(name)) {
            return err(msg("msg.dn.perm.not_found", name));
        }
        return ok(msg("msg.dn.perm.removed", name));
    }

    /** 设置全局默认权限（type: warehouse / workbench / special / safe_box / all）。 */
    private static JsonObject permDefault(JsonObject body) {
        String type = str(body, "type");
        if (!body.has("allow")) {
            return err("缺少 allow");
        }
        boolean allow = body.get("allow").getAsBoolean();
        int t = permTypeOf(type);
        if (t < -1) {
            return err("type 仅支持 warehouse/workbench/special/safe_box/trade/gear/all");
        }
        PermissionManager.setDefault(t, allow);
        return ok(msg("msg.dn.perm.default_set", type, allow ? "允许" : "拒绝"));
    }

    private static int permTypeOf(String type) {
        return switch (type) {
            case "warehouse" -> PermissionManager.TYPE_WAREHOUSE;
            case "workbench" -> PermissionManager.TYPE_WORKBENCH;
            case "special" -> PermissionManager.TYPE_SPECIAL;
            case "safe_box", "safebox" -> PermissionManager.TYPE_SAFE_BOX;
            case "trade" -> PermissionManager.TYPE_TRADE;
            case "gear" -> PermissionManager.TYPE_GEAR;
            case "all" -> -1;
            default -> -2;
        };
    }

    /** 设置 OP 是否豁免权限（body: {"allow": bool}）。 */
    private static JsonObject permOp(JsonObject body) {
        if (!body.has("allow")) {
            return err("缺少 allow");
        }
        PermissionManager.setOpExempt(body.get("allow").getAsBoolean());
        return ok(msg("msg.dn.perm.op_set",
                PermissionManager.opExempt() ? "豁免：OP 不受权限限制" : "不豁免：OP 同样受权限限制"));
    }

    /** 设置玩家 mod 功能开关（body: {"name": "...", "allow": bool}；禁用后 UI 恢复原版）。 */
    private static JsonObject permFeature(JsonObject body) {
        String name = str(body, "name");
        if (name.isEmpty() || !body.has("allow")) {
            return err("缺少玩家名或 allow");
        }
        PermissionManager.setFeatures(name, body.get("allow").getAsBoolean());
        // 立即同步 UI 白名单/功能开关到在线玩家（界面即时恢复原版）
        net.minecraft.server.MinecraftServer server = currentServer;
        if (server != null) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (p.getGameProfile().getName().equalsIgnoreCase(name)) {
                    ManufacturingService.sendUiWhitelist(p);
                    break;
                }
            }
        }
        return ok(msg("msg.dn.feature.set", name,
                body.get("allow").getAsBoolean() ? "已启用" : "已禁用：所有 UI 恢复原版"));
    }

    private static ServerPlayer findPlayer(String name) {
        net.minecraft.server.MinecraftServer mc = currentServer;
        if (mc == null) {
            return null;
        }
        return mc.getPlayerList().getPlayerByName(name);
    }

    private static JsonObject playerLevel(JsonObject body) {
        String name = str(body, "name");
        int level = JsonReads.intOr(body, "level", -1);
        ServerPlayer p = findPlayer(name);
        if (p == null) {
            return err(msg("msg.dn.data.not_found", name));
        }
        int max = UpgradeConfig.get().maxLevel();
        if (level < 0 || level > max) {
            return err(msg("msg.dn.data.level_too_high", max));
        }
        IPlayerData data = ManufacturingService.data(p);
        if (data == null) {
            return err(msg("msg.dn.data.not_found", name));
        }
        ManufacturingService.ensureWarehouseCapacity(p);
        data.setWarehouseLevel(level);
        data.unlockUpTo(UpgradeConfig.get().unlockSlotsForLevel(level));
        ManufacturingService.sendSyncWarehouse(p);
        return ok(msg("msg.dn.data.level_set", name, level, data.getUnlockedSlots().cardinality(), data.getCapacity()));
    }

    /** 设置玩家安全箱等级（0 ~ 安全箱升级树最大等级；尺寸随等级联动，1.1.0Alpha）。 */
    private static JsonObject playerSafeLevel(JsonObject body) {
        String name = str(body, "name");
        int level = JsonReads.intOr(body, "level", -1);
        ServerPlayer p = findPlayer(name);
        if (p == null) {
            return err(msg("msg.dn.data.not_found", name));
        }
        int max = UpgradeConfig.get().safeMaxLevel();
        if (level < 0 || level > max) {
            return err(msg("msg.dn.safe.data.level_too_high", max));
        }
        if (!ManufacturingService.setPlayerSafeLevel(p, level)) {
            return err(msg("msg.dn.data.not_found", name));
        }
        IPlayerData data = ManufacturingService.data(p);
        return ok(msg("msg.dn.safe.data.level_set", name, level,
                data != null ? data.getSafeBoxWidth() + "x" + data.getSafeBoxHeight() : "?",
                data != null ? data.getSafeBoxUnlockedSlots() : 0));
    }

    private static JsonObject playerReset(JsonObject body) {
        String name = str(body, "name");
        ServerPlayer p = findPlayer(name);
        if (p == null) {
            return err(msg("msg.dn.data.not_found", name));
        }
        IPlayerData data = ManufacturingService.data(p);
        if (data == null) {
            return err(msg("msg.dn.data.not_found", name));
        }
        int base = Math.min(ModConfig.baseSlots(), data.getCapacity());
        data.setWarehouseLevel(0);
        data.setUnlockedSlots(base);
        data.setSafeBoxLevel(0);
        // 0.2.0Beta：重置即清除数据备份（与 /dn data reset 一致）
        com.deltanexus.system.capability.CapabilityAttacher.clearBackupFor(p.getUUID());
        ManufacturingService.sendSyncWarehouse(p);
        ManufacturingService.syncSafeBox(p);
        return ok(msg("msg.dn.data.reset", name, base));
    }

    // ------------------------------------------------------------------
    // 交易行（0.2.0Beta）Web 管理
    // ------------------------------------------------------------------

    private static void tradeBroadcast() {
        com.deltanexus.system.server.TradeService.sendSyncToAll(currentServer);
    }

    private static JsonObject tradeSettings(JsonObject body) {
        com.deltanexus.system.trade.TradeConfig cfg = com.deltanexus.system.trade.TradeConfig.get();
        com.deltanexus.system.trade.TradeConfig.Settings s = cfg.settings();
        if (body.has("multiplier")) {
            s.multiplier = Math.max(0.01, body.get("multiplier").getAsDouble());
        }
        if (body.has("feed_interval")) {
            s.feedRefreshIntervalS = Math.max(1, body.get("feed_interval").getAsInt());
        }
        if (body.has("timeout")) {
            s.evalTimeoutMs = Math.max(1, Math.min(1000, body.get("timeout").getAsInt()));
        }
        if (body.has("sell_enabled")) {
            s.sellEnabled = body.get("sell_enabled").getAsBoolean();
        }
        if (body.has("spread_guard")) {
            String m = body.get("spread_guard").getAsString().trim().toLowerCase(java.util.Locale.ROOT);
            if (m.equals("warn") || m.equals("block") || m.equals("off")) {
                s.sellSpreadGuard = m;
            }
        }
        // 补货设置（0.5.1Beta）：数量 < 1 一律夹到 1；间隔秒数同理
        if (body.has("refill_amount")) {
            s.refillAmount = Math.max(1, body.get("refill_amount").getAsInt());
        }
        if (body.has("empty_refill_enabled")) {
            s.emptyRefillEnabled = body.get("empty_refill_enabled").getAsBoolean();
        }
        if (body.has("empty_refill_amount")) {
            s.emptyRefillAmount = Math.max(1, body.get("empty_refill_amount").getAsInt());
        }
        if (body.has("empty_refill_interval_s")) {
            s.emptyRefillIntervalS = Math.max(1, body.get("empty_refill_interval_s").getAsInt());
        }
        if (body.has("timer_refill_enabled")) {
            s.timerRefillEnabled = body.get("timer_refill_enabled").getAsBoolean();
        }
        if (body.has("timer_refill_amount")) {
            s.timerRefillAmount = Math.max(1, body.get("timer_refill_amount").getAsInt());
        }
        if (body.has("timer_refill_interval_s")) {
            s.timerRefillIntervalS = Math.max(1, body.get("timer_refill_interval_s").getAsInt());
        }
        cfg.saveDebounced();
        tradeBroadcast();
        return ok("交易行全局设置已保存（倍率 " + s.multiplier + " / feed " + s.feedRefreshIntervalS
                + "s / 超时 " + s.evalTimeoutMs + "ms / 回收 " + (s.sellEnabled ? "开" : "关")
                + " / 价差保护 " + s.sellSpreadGuard
                + " / 默认补货 " + s.refillAmount
                + " / 空货补货 " + (s.emptyRefillEnabled ? "开" : "关") + "（" + s.emptyRefillAmount
                + " 每 " + s.emptyRefillIntervalS + "s）"
                + " / 定时补货 " + (s.timerRefillEnabled ? "开" : "关") + "（" + s.timerRefillAmount
                + " 每 " + s.timerRefillIntervalS + "s））");
    }

    private static JsonObject tradeCategoryAdd(JsonObject body) {
        String id = str(body, "id");
        String name = str(body, "name");
        if (id.isEmpty()) {
            return err("缺少分类 id");
        }
        if (com.deltanexus.system.trade.TradeConfig.get().hasCategory(id)) {
            return err("分类 " + id + " 已存在");
        }
        com.deltanexus.system.trade.TradeConfig.get().categoriesMutable()
                .put(id, new com.deltanexus.system.trade.TradeCategory(id, name.isEmpty() ? id : name));
        com.deltanexus.system.trade.TradeConfig.get().saveDebounced();
        tradeBroadcast();
        return ok("已新增分类 " + id);
    }

    private static JsonObject tradeCategoryRename(JsonObject body) {
        String id = str(body, "id");
        String name = str(body, "name");
        com.deltanexus.system.trade.TradeCategory c = com.deltanexus.system.trade.TradeConfig.get().category(id);
        if (c == null) {
            return err("分类 " + id + " 不存在");
        }
        c.name = name.isEmpty() ? id : name;
        com.deltanexus.system.trade.TradeConfig.get().saveDebounced();
        tradeBroadcast();
        return ok("分类 " + id + " 已重命名");
    }

    private static JsonObject tradeCategoryRemove(JsonObject body) {
        String id = str(body, "id");
        if (!com.deltanexus.system.trade.TradeConfig.get().hasCategory(id)) {
            return err("分类 " + id + " 不存在");
        }
        com.deltanexus.system.trade.TradeConfig.get().categoriesMutable().remove(id);
        com.deltanexus.system.trade.TradeConfig.get().saveDebounced();
        tradeBroadcast();
        return ok("已删除分类 " + id + "（其下商品已停显，请到商品内移除/改分类）");
    }

    private static JsonObject tradeGoodSave(JsonObject body) {
        if (!body.has("good") || !body.get("good").isJsonObject()) {
            return err("缺少 good 对象");
        }
        com.deltanexus.system.trade.TradeConfig cfg = com.deltanexus.system.trade.TradeConfig.get();
        com.deltanexus.system.trade.TradeGood g =
                com.deltanexus.system.trade.TradeGood.fromJson(body.getAsJsonObject("good"));
        if (g.id.isEmpty()) {
            return err("商品缺少 id");
        }
        if (g.categoryId.isEmpty()) {
            if (cfg.categoriesSnapshot().isEmpty()) {
                return err("请先创建至少一个分类");
            }
            g.categoryId = cfg.categoriesSnapshot().get(0).id;
        }
        if (!cfg.hasCategory(g.categoryId)) {
            return err("分类 " + g.categoryId + " 不存在");
        }
        String issue = g.validate(cfg);
        if (issue != null) {
            return err("商品配置不合法: " + issue);
        }
        cfg.goodsMutable().put(g.id, g);
        cfg.saveDebounced();
        tradeBroadcast();
        return ok("商品 " + g.id + " 已保存");
    }

    private static JsonObject tradeGoodRemove(JsonObject body) {
        String id = str(body, "id");
        if (!com.deltanexus.system.trade.TradeConfig.get().hasGood(id)) {
            return err("商品 " + id + " 不存在");
        }
        com.deltanexus.system.trade.TradeConfig.get().goodsMutable().remove(id);
        com.deltanexus.system.trade.TradeConfig.get().saveDebounced();
        tradeBroadcast();
        return ok("已删除商品 " + id);
    }

    private static JsonObject tradeStock(JsonObject body) {
        String id = str(body, "id");
        String op = str(body, "op");
        int count = body.has("count") ? Math.max(0, body.get("count").getAsInt()) : 0;
        if (!com.deltanexus.system.trade.TradeConfig.get().hasGood(id)) {
            return err("商品 " + id + " 不存在");
        }
        int after;
        if ("set".equalsIgnoreCase(op)) {
            after = com.deltanexus.system.trade.TradeStockStore.set(id, count);
        } else {
            after = com.deltanexus.system.trade.TradeStockStore.add(id, count);
        }
        tradeBroadcast();
        return ok("商品 " + id + " 库存现为 " + after);
    }

    /**
     * 手动补货（0.5.1Beta）：{@code mode = all | category | empty}，{@code amount} 省略时用设置里的默认补货量。
     * 与服务端指令同源（都走 {@code TradeService.refill*}，受各商品上限夹取）。
     */
    private static JsonObject tradeRefill(JsonObject body) {
        com.deltanexus.system.trade.TradeConfig.Settings s =
                com.deltanexus.system.trade.TradeConfig.get().settings();
        String mode = str(body, "mode").trim().toLowerCase(java.util.Locale.ROOT);
        int amount = body.has("amount") ? Math.max(1, body.get("amount").getAsInt()) : s.refillAmount;
        com.deltanexus.system.server.TradeService.RefillReport r;
        switch (mode) {
            case "", "all" -> r = com.deltanexus.system.server.TradeService.refillAll(amount);
            case "category" -> {
                String cat = str(body, "category");
                if (cat.isEmpty()) {
                    return err("缺少分类 id");
                }
                if (!com.deltanexus.system.trade.TradeConfig.get().hasCategory(cat)) {
                    return err("分类 " + cat + " 不存在");
                }
                r = com.deltanexus.system.server.TradeService.refillCategory(cat, amount);
            }
            case "empty" -> r = com.deltanexus.system.server.TradeService.refillEmpty(amount);
            default -> {
                return err("未知补货模式: " + mode);
            }
        }
        if (r.units() > 0) {
            tradeBroadcast();
        }
        return ok("补货完成（每件 " + amount + "）：" + r.describe());
    }

    private static JsonObject tradeFeedRefresh() {
        int n = 0;
        for (com.deltanexus.system.trade.MarketFeed f : com.deltanexus.system.trade.TradeFeedRegistry.all()) {
            try {
                f.refreshIfStale(0);
                n++;
            } catch (Exception e) {
                DeltaNexus.LOGGER.warn("[DN] Web 请求刷新交易行源 '{}' 异常: {}", f.id(), e.getMessage());
            }
        }
        return ok("已请求刷新 " + n + " 个外部价格源");
    }

    private static String str(JsonObject body, String key) {
        return JsonReads.strPrimitive(body, key, "");
    }

    private static boolean boolOf(JsonObject body, String key, boolean dflt) {
        return JsonReads.boolPrimitive(body, key, dflt);
    }

    private static int intOf(JsonObject body, String key, int dflt, int min, int max) {
        return JsonReads.intClampedPrimitive(body, key, dflt, min, max);
    }

    private static double doubleOf(JsonObject body, String key, double dflt, double min, double max) {
        return JsonReads.doubleClampedPrimitive(body, key, dflt, min, max);
    }

    // ------------------------------------------------------------------
    // 刷兵世界层合并辅助（0.6.0Beta W13：独立刷兵页与全部刷兵写接口已删，以下方法
    // 仅作包内回归测试辅助保留，无 HTTP 引用）
    // ------------------------------------------------------------------

    /**
     * 世界层合并（<b>与运行中的服务器无关</b>，便于回归测试）：按名字合并/更新刷兵器与点位组，
     * 只删除 {@code removed_spawners} / {@code removed_groups} 里显式列出的条目。
     *
     * <p>合并语义是为了安全：两个管理员（或指令 + 网页）交替编辑时，不会因为一方持有旧快照
     * 就把另一方新建的刷兵器抹掉。本方法只改内存模型，需要落盘时由调用方自行调用
     * {@link SpawnerWorldStore#saveNow()}。</p>
     */
    static JsonObject applyWorldConfig(SpawnerWorldStore store, JsonObject body) {
        int added = 0;
        int updated = 0;
        int removed = 0;

        if (body.has("removed_spawners") && body.get("removed_spawners").isJsonArray()) {
            for (JsonElement el : body.getAsJsonArray("removed_spawners")) {
                if (el.isJsonPrimitive() && store.spawnersMutable().remove(el.getAsString().trim()) != null) {
                    removed++;
                }
            }
        }
        if (body.has("removed_groups") && body.get("removed_groups").isJsonArray()) {
            for (JsonElement el : body.getAsJsonArray("removed_groups")) {
                if (el.isJsonPrimitive() && store.groups().remove(el.getAsString().trim()) != null) {
                    removed++;
                }
            }
        }

        if (body.has("spawners") && body.get("spawners").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : body.getAsJsonObject("spawners").entrySet()) {
                String name = e.getKey() == null ? "" : e.getKey().trim();
                if (!validSpawnerName(name)) {
                    return err("非法刷兵器名：" + name + "（允许字母/数字/下划线/连字符/点/冒号，1~64 字）");
                }
                if (!e.getValue().isJsonObject()) {
                    continue;
                }
                Spawner parsed = Spawner.fromJson(stripInternal(e.getValue().getAsJsonObject()));
                if (store.has(name)) {
                    updated++;
                } else {
                    added++;
                }
                store.spawnersMutable().put(name, parsed);
            }
        }

        if (body.has("groups") && body.get("groups").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : body.getAsJsonObject("groups").entrySet()) {
                String gname = e.getKey() == null ? "" : e.getKey().trim();
                if (gname.isEmpty() || !e.getValue().isJsonArray()) {
                    continue;
                }
                List<String> list = new ArrayList<>();
                for (JsonElement el : e.getValue().getAsJsonArray()) {
                    if (el.isJsonPrimitive()) {
                        String p = el.getAsString().trim();
                        if (!p.isEmpty() && !list.contains(p)) {
                            list.add(p);
                        }
                    }
                }
                store.groups().put(gname, list);
            }
        }

        return ok("刷兵配置已保存：新增 " + added + " / 更新 " + updated + " / 删除 " + removed);
    }

    /** 刷兵器名合法性（与指令口径一致：非空、无空格、长度受限）。 */
    private static boolean validSpawnerName(String name) {
        return name != null && !name.isEmpty() && name.length() <= 64
                && name.matches("[A-Za-z0-9_\\-.:]+");
    }

    /** 去掉编辑器附带的展示字段（以 {@code _} 开头），避免写进配置文件。 */
    private static JsonObject stripInternal(JsonObject src) {
        JsonObject out = new JsonObject();
        for (Map.Entry<String, JsonElement> e : src.entrySet()) {
            if (e.getKey() != null && !e.getKey().startsWith("_")) {
                out.add(e.getKey(), e.getValue());
            }
        }
        return out;
    }

    /**
     * 点位组 / 点位名只读查询（0.6.0Beta W13，{@code GET /api/match/point_groups}）。
     *
     * <p>独立刷兵页已删除，但战局编辑页的 {@code spawner_groups} 多选与爆破页的
     * {@code plant_points / defuse_points} 多选仍需要「有哪些点位组 / 点位名」作为候选，
     * 故保留此只读入口（挂在 match 下；刷兵写接口已全部移除）。</p>
     *
     * <p>只读语义：不写盘、不触发任何刷兵；服务器未运行时返回空数组（前端显示空提示）。</p>
     */
    private static JsonObject pointGroups() {
        JsonObject root = new JsonObject();
        root.addProperty("ok", true);
        JsonArray groups = new JsonArray();
        JsonArray pointNames = new JsonArray();
        net.minecraft.server.MinecraftServer mc = currentServer;
        if (mc != null) {
            SpawnerWorldStore store = SpawnerManager.world(mc);
            List<String> names = new ArrayList<>(store.groups().keySet());
            java.util.Collections.sort(names);
            for (String name : names) {
                groups.add(name);
            }
            for (String point : store.collectPointNames("*")) {
                pointNames.add(point);
            }
        }
        root.add("groups", groups);
        root.add("point_names", pointNames);
        return root;
    }

    // ------------------------------------------------------------------
    // 0.6.0Beta（W6-C）：通用 JSON 配置编辑
    // 路由 /api/config/list|read|validate|save|reload|world_rules_state
    // 仅编辑 config/deltanexus 下白名单模块；写盘统一走 JsonConfigWriter.writeJsonNow（原子替换）。
    // ------------------------------------------------------------------

    /** 配置模块 → 目录（白名单常量表；未知模块返回 null，禁止任意路径拼接）。 */
    private static Path configModuleDir(String module) {
        if (module == null) {
            return null;
        }
        ConfigPaths paths = ConfigPaths.standard();
        return switch (module) {
            case "match_raids" -> paths.dir(ConfigPaths.Module.MATCH).resolve("raids");
            case "match_bomb" -> paths.dir(ConfigPaths.Module.MATCH).resolve("bomb");
            // B3：战局全局规则（match/global.json）—— 与 raids/bomb 同目录，但列表只挑 .json 文件，
            // 子目录不会混进来，所以沿用 MATCH 目录即可。
            case "match_global" -> paths.dir(ConfigPaths.Module.MATCH);
            case "extract" -> paths.dir(ConfigPaths.Module.EXTRACT);
            case "value" -> paths.dir(ConfigPaths.Module.VALUE);
            case "world_rules" -> paths.dir(ConfigPaths.Module.ROOT);
            case "loot" -> paths.dir(ConfigPaths.Module.LOOT);
            case "ballistic" -> paths.dir(ConfigPaths.Module.BALLISTIC);
            case "dfs" -> paths.dir(ConfigPaths.Module.DFS);
            // B6（§5 第 26 条）：门禁配置在**世界存档目录**而不是 config/deltanexus——
            // DoorWorldStore 以「世界文件夹路径」为键（克隆世界文件夹时配置自动携带），
            // 所以这里必须从 currentServer 取 saves/<world>，且服务端不在线时无法定位。
            case "door" -> worldDoorDir();
            default -> null;
        };
    }

    /**
     * 门禁配置目录（{@code saves/<world>/deltanexus}）。
     *
     * <p>B6：门禁是唯一一个「配置跟着存档走」的模块。{@code DoorWorldStore} 把
     * {@code doors.json} 放在世界文件夹下，服务器未运行时拿不到存档路径，
     * 返回 {@code null} 由调用方给出「需要服务端在线」的提示。</p>
     *
     * @return 目录；服务端未运行时 {@code null}
     */
    private static Path worldDoorDir() {
        net.minecraft.server.MinecraftServer mc = currentServer;
        if (mc == null) {
            return null;
        }
        return mc.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("deltanexus");
    }

    /** 该模块是否已知（用于把「服务端未运行」和「未知模块」区分开）。 */
    private static boolean isKnownConfigModule(String module) {
        if (module == null) {
            return false;
        }
        return switch (module) {
            case "match_raids", "match_bomb", "match_global", "extract", "value",
                 "world_rules", "loot", "ballistic", "dfs", "door" -> true;
            default -> false;
        };
    }

    /** 模块中文名（页面提示用）。 */
    private static String configModuleLabel(String module) {
        return switch (module) {
            case "match_raids" -> "战局·摸金";
            case "match_bomb" -> "战局·爆破";
            case "match_global" -> "战局·全局";
            case "extract" -> "撤离点";
            case "value" -> "物品价值";
            case "world_rules" -> "世界规则";
            case "loot" -> "战利品";
            case "ballistic" -> "弹甲";
            case "dfs" -> "DFS 改枪台";
            case "door" -> "门禁";
            default -> String.valueOf(module);
        };
    }

    /** 目录缺失时写入该模块默认配置（复用各 Config 自带默认写入）。 */
    private static void configEnsureModule(String module) {
        try {
            switch (module) {
                case "match_raids" -> MatchRegistry.writeDefaultExample();
                case "match_global" -> MatchGlobalConfig.writeDefaultIfMissing();
                case "match_bomb" -> BombCatalog.writeDefaultExample();
                case "extract" -> ExtractConfig.writeDefaultIfMissing();
                case "value" -> ItemValueConfig.writeDefaultIfMissing();
                case "world_rules" -> WorldRuleConfig.get().writeDefaultIfMissing();
                case "loot" -> LootConfig.writeDefaultIfMissing();
                case "ballistic" -> {
                    BallisticConfig.writeDefaultIfMissing();
                    // W7：子弹/弹匣分级配置也在 ballistic 目录（Lead 新增 bullet 包）
                    BulletConfig.writeDefaultIfMissing();
                    MagazineConfig.writeDefaultIfMissing();
                }
                case "dfs" -> {
                    com.deltanexus.system.compat.dfs.DfsWorkbenchConfig.writeDefaultIfMissing();
                    // B11 第 5 条：同目录下还有联动开关 dfs_link.json
                    com.deltanexus.system.compat.dfs.DfsLinkConfig.writeDefaultIfMissing();
                }
                case "door" -> {
                    // B6：首次访问时写三种示例卡（红钥匙 / 蓝卡一次性 / 黄钥匙耐久 5）
                    com.deltanexus.system.door.DoorWorldStore store =
                            com.deltanexus.system.door.DoorManager.world(currentServer);
                    if (store != null) {
                        store.writeDefaultIfMissing();
                    }
                }
                default -> {
                }
            }
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] Web 配置默认写入失败（{}）: {}", module, e.toString());
        }
    }

    /**
     * 模块 + 文件名 → 实际路径。
     *
     * <p>安全：module 只走 {@link #configModuleDir(String)} 白名单；file 只允许
     * {@code [a-z0-9_-]+.json}，归一化后必须仍在模块目录内（防 ../ 穿越）。</p>
     */
    private static Path configFilePath(String module, String file) {
        Path dir = configModuleDir(module);
        if (dir == null) {
            return null;
        }
        String name = file == null ? "" : file.trim().toLowerCase(Locale.ROOT);
        if (name.isEmpty() || name.length() > 96 || !name.matches("[a-z0-9_\\-]+\\.json")) {
            return null;
        }
        Path base = dir.toAbsolutePath().normalize();
        Path resolved = base.resolve(name).normalize();
        return resolved.startsWith(base) ? resolved : null;
    }

    /** 文件名去 .json → 定义 id（战局配置校验用）。 */
    private static String configFileId(String file) {
        String name = file == null ? "" : file.trim().toLowerCase(Locale.ROOT);
        return name.endsWith(".json") ? name.substring(0, name.length() - 5) : name;
    }

    /** 列表：某模块目录下的全部 json 文件（含解析状态）。 */
    private static JsonObject configList(JsonObject body) {
        String module = str(body, "module");
        Path dir = configModuleDir(module);
        if (dir == null) {
            // B6：门禁模块的目录在世界存档里，服务端未运行时拿不到——不能报「未知模块」，
            // 否则管理员会以为页面坏了。
            return err(isKnownConfigModule(module)
                    ? "服务器未运行：门禁配置存在世界存档里，需要服务端在线才能读取"
                    : "未知配置模块: " + module);
        }
        configEnsureModule(module);
        JsonArray files = new JsonArray();
        try {
            Files.createDirectories(dir);
            try (java.util.stream.Stream<Path> stream = Files.list(dir)) {
                stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                        .sorted(java.util.Comparator.comparing(p -> p.getFileName().toString()))
                        .forEach(p -> {
                            String fileName = p.getFileName().toString();
                            JsonObject entry = new JsonObject();
                            entry.addProperty("file", fileName);
                            try {
                                String text = Files.readString(p, StandardCharsets.UTF_8);
                                JsonElement element = JsonParser.parseString(text);
                                entry.addProperty("ok", element.isJsonObject());
                                entry.addProperty("size", text.length());
                                entry.addProperty("error", element.isJsonObject() ? "" : "根节点必须是 JSON 对象");
                            } catch (Exception ex) {
                                entry.addProperty("ok", false);
                                entry.addProperty("size", 0);
                                entry.addProperty("error", String.valueOf(ex.getMessage()));
                            }
                            files.add(entry);
                        });
            }
        } catch (Exception e) {
            return err("读取配置目录失败: " + e);
        }
        JsonObject root = ok("共 " + files.size() + " 个配置文件");
        root.addProperty("module", module);
        root.addProperty("label", configModuleLabel(module));
        root.addProperty("dir", dir.toString());
        root.add("files", files);
        return root;
    }

    /** 读取：返回原始 JSON 文本（保留字段顺序与 _comment，便于页面直接文本编辑）。 */
    private static JsonObject configRead(JsonObject body) {
        String module = str(body, "module");
        String file = str(body, "file");
        Path path = configFilePath(module, file);
        if (path == null) {
            return err("非法的配置模块或文件名");
        }
        configEnsureModule(module);
        if (!Files.isRegularFile(path)) {
            return err("配置文件不存在: " + file);
        }
        try {
            String text = Files.readString(path, StandardCharsets.UTF_8);
            JsonObject root = ok("已读取 " + file);
            root.addProperty("module", module);
            root.addProperty("file", file);
            root.addProperty("text", text);
            boolean parsed;
            try {
                parsed = JsonParser.parseString(text).isJsonObject();
            } catch (Exception e) {
                parsed = false;
            }
            root.addProperty("parsed", parsed);
            return root;
        } catch (Exception e) {
            return err("读取配置失败: " + e);
        }
    }

    /** 解析请求体里的 JSON 文本（text 优先，兼容 json 对象）；失败返回 null 并写入 errorOut。 */
    private static JsonObject configParseBody(JsonObject body, JsonArray errorOut) {
        String text = str(body, "text");
        if (!text.trim().isEmpty()) {
            try {
                JsonElement element = JsonParser.parseString(text);
                if (!element.isJsonObject()) {
                    errorOut.add("JSON 根节点必须是对象");
                    return null;
                }
                return element.getAsJsonObject();
            } catch (Exception e) {
                errorOut.add("JSON 语法错误: " + e.getMessage());
                return null;
            }
        }
        JsonElement element = body.get("json");
        if (element == null || !element.isJsonObject()) {
            errorOut.add("缺少配置内容（text 为空且没有 json 对象）");
            return null;
        }
        return element.getAsJsonObject();
    }

    /** 校验：复用各 Config 的 fromJson / 枚举解析，返回逐项错误（空 = 通过），不写盘。 */
    private static JsonObject configValidate(JsonObject body) {
        String module = str(body, "module");
        String file = str(body, "file");
        if (configFilePath(module, file) == null) {
            return err("非法的配置模块或文件名");
        }
        JsonArray parseErrors = new JsonArray();
        JsonObject json = configParseBody(body, parseErrors);
        if (json == null) {
            JsonObject root = err("校验失败：JSON 无法解析");
            root.add("errors", parseErrors);
            return root;
        }
        List<String> errors = configValidateJson(module, file, json);
        if (errors.isEmpty()) {
            JsonObject root = ok("校验通过");
            root.add("errors", new JsonArray());
            return root;
        }
        JsonObject root = err("校验失败，共 " + errors.size() + " 项（未写入磁盘）");
        root.add("errors", stringArray(errors));
        return root;
    }

    /** 保存：先 typed 校验，通过后原子写盘并热重载对应模块。 */
    private static JsonObject configSave(JsonObject body) {
        String module = str(body, "module");
        String file = str(body, "file");
        Path path = configFilePath(module, file);
        if (path == null) {
            return err("非法的配置模块或文件名");
        }
        JsonArray parseErrors = new JsonArray();
        JsonObject json = configParseBody(body, parseErrors);
        if (json == null) {
            JsonObject root = err("保存失败：JSON 无法解析");
            root.add("errors", parseErrors);
            return root;
        }
        List<String> errors = configValidateJson(module, file, json);
        if (!errors.isEmpty()) {
            JsonObject root = err("校验未通过，未写入磁盘（共 " + errors.size() + " 项）");
            root.add("errors", stringArray(errors));
            return root;
        }
        try {
            Files.createDirectories(path.getParent());
            JsonConfigWriter.writeJsonNow(path, json);
        } catch (Exception e) {
            return err("写入配置失败: " + e);
        }
        try {
            configReloadModule(module);
        } catch (Exception e) {
            return err("已写入但热重载失败: " + e);
        }
        JsonObject root = ok("已保存并热重载：" + configModuleLabel(module) + " / " + file);
        root.addProperty("module", module);
        root.addProperty("file", file);
        return root;
    }

    /** 重载单个模块；{@code all}/空/未知模块回退为全量重载（W14 A4，返回 Result 以便回执带计数）。 */
    private static JsonObject configReload(JsonObject body) {
        String module = str(body, "module").trim();
        DnReloadService.Result result;
        try {
            result = configReloadModule(module);
        } catch (Exception e) {
            return err("重载失败: " + e);
        }
        if (result != null) {
            JsonObject root = reloadResultObject(result);
            root.addProperty("module", "all");
            return root;
        }
        JsonObject root = ok("已重载 " + configModuleLabel(module) + " 配置");
        root.addProperty("module", module);
        return root;
    }

    /**
     * 各模块热重载（窄重载，与 {@code /dn <模块> reload} 等价）。
     *
     * <p>W14（A4）：{@code all}/空/未知模块回退为 {@link DnReloadService#reloadAll} 全量重载并返回
     * 其 {@link DnReloadService.Result}；单模块返回 {@code null}。此前未知模块落入空分支，
     * 表现为「重载成功但不生效」，是 Web 改完配置点重载仍用旧值的根因之一。</p>
     */
    private static DnReloadService.Result configReloadModule(String module) {
        String m = module == null ? "" : module.trim().toLowerCase(java.util.Locale.ROOT);
        switch (m) {
            case "match_raids" -> MatchRegistry.reload();
            case "match_global" -> MatchGlobalConfig.reload();
            case "match_bomb" -> BombCatalog.reload();
            case "extract" -> ExtractConfig.reload();
            case "value" -> ItemValueConfig.reload();
            case "world_rules" -> {
                WorldRuleConfig.get().reload();
                WorldRuleService.reload();
            }
            case "loot" -> LootConfig.reload();
            case "ballistic" -> {
                BallisticConfig.reload();
                // W7：bullets.json / magazines.json 属于 bullet 包，BallisticConfig.reload() 不覆盖
                BulletConfig.reload();
                MagazineConfig.reload();
            }
            // B6：门禁走 DoorManager 的世界层缓存，reloadAll 会重读所有已加载世界的 doors.json
            case "door" -> com.deltanexus.system.door.DoorManager.reloadAll(currentServer);
            default -> {
                // all / 空 / 未知：全量重载，保持与 /dn reload 一致
                return DnReloadService.reloadAll(currentServer);
            }
        }
        return null;
    }

    /**
     * 世界规则矩阵状态：功能列（含所属系统）+ 维度（现有 by_dimension + 已加载维度）+ 当前 JSON。
     *
     * <p>0.6.0Beta W13（反馈 #2）：{@code features} 从「纯 id 数组」升级为
     * {@code [{id, system}]}，前端据此把世界规则页按「通用 / 搜打撤 / 爆破」分栏；
     * {@code system} 取 {@code WorldFeature#system().name()}（{@code BOTH}/{@code RAID}/{@code BOMB}，
     * 前端统一转小写后分桶）。</p>
     */
    private static JsonObject configWorldRuleState() {
        WorldRuleConfig cfg = WorldRuleConfig.get();
        JsonObject root = ok("世界规则已读取");
        JsonArray features = new JsonArray();
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            JsonObject item = new JsonObject();
            item.addProperty("id", feature.id());
            item.addProperty("system", feature.system().name());
            features.add(item);
        }
        root.add("features", features);
        java.util.LinkedHashSet<String> dimensions = new java.util.LinkedHashSet<>(cfg.dimensionIds());
        net.minecraft.server.MinecraftServer mc = currentServer;
        if (mc != null) {
            for (ServerLevel level : mc.getAllLevels()) {
                dimensions.add(level.dimension().location().toString());
            }
        }
        JsonArray dims = new JsonArray();
        for (String dimensionId : dimensions) {
            dims.add(dimensionId);
        }
        root.add("dimensions", dims);
        root.add("json", cfg.toJson());
        return root;
    }

    /** 按模块分派 typed 校验。 */
    private static List<String> configValidateJson(String module, String file, JsonObject json) {
        List<String> errors = new ArrayList<>();
        String id = configFileId(file);
        switch (module) {
            case "match_raids" -> {
                RaidDefinition definition = RaidDefinition.fromJson(json, id);
                if (definition == null) {
                    errors.add("RaidDefinition 解析失败（必填字段缺失或类型错误）");
                } else {
                    if (!id.isEmpty() && !id.equals(definition.id())) {
                        errors.add("定义 id 与文件名不一致: " + definition.id() + " ≠ " + id);
                    }
                    // B4（§5 第 13/24 条）：出生点策略写错时服务端会静默回落 random，
                    // 这里显式报错，免得管理员以为配置生效了。
                    if (json.has("spawn_strategy")) {
                        var strategyElement = json.get("spawn_strategy");
                        String raw = strategyElement.isJsonPrimitive() ? strategyElement.getAsString() : null;
                        if (SpawnStrategy.byId(raw) == null) {
                            errors.add("spawn_strategy 取值无效: " + strategyElement
                                    + "（仅支持 random / sequential / team）");
                        }
                    }
                    try {
                        definition.toJson();
                    } catch (Exception e) {
                        errors.add("toJson 往返失败: " + e);
                    }
                }
            }
            case "match_bomb" -> {
                BombDefinition definition = BombDefinition.fromJson(json, id);
                if (definition == null) {
                    errors.add("BombDefinition 解析失败（必填字段缺失或类型错误）");
                } else {
                    if (!id.isEmpty() && !id.equals(definition.id())) {
                        errors.add("定义 id 与文件名不一致: " + definition.id() + " ≠ " + id);
                    }
                    try {
                        definition.toJson();
                    } catch (Exception e) {
                        errors.add("toJson 往返失败: " + e);
                    }
                }
            }
            case "match_global" -> configValidateMatchGlobal(file, json, errors);
            case "extract" -> configValidateExtract(json, errors);
            case "value" -> configValidateValue(json, errors);
            case "world_rules" -> configValidateWorldRules(json, errors);
            case "loot" -> configValidateLoot(json, errors);
            case "ballistic" -> configValidateBallistic(file, json, errors);
            case "dfs" -> configValidateDfsWorkbench(file, json, errors);
            case "door" -> configValidateDoor(file, json, errors);
            default -> errors.add("未知配置模块: " + module);
        }
        return errors;
    }

    /**
     * 门禁 {@code doors.json} 校验（B6，§5 第 6-5 条）。
     *
     * <p>形状：{@code {"doors":{"<维度|x,y,z>":{dimension,x,y,z,cards:[],once_only?}},
     * "cards":{"<id>":{display_name?,kind,uses?,item}}}}。</p>
     *
     * <p>只校验「能不能被 {@code DoorWorldStore} 正确读回」，不校验门的方块是否真的存在——
     * 那是游戏内的事，Web 只保证文件结构对。</p>
     */
    private static void configValidateDoor(String file, JsonObject json, List<String> errors) {
        if (!"doors".equals(configFileId(file))) {
            errors.add("未知门禁配置文件: " + file + "（本页只编辑 doors.json）");
            return;
        }
        JsonElement doorsElement = json.get("doors");
        if (doorsElement != null && !doorsElement.isJsonObject()) {
            errors.add("doors 必须是对象（键 = 维度|x,y,z）");
        } else if (doorsElement != null) {
            for (var entry : doorsElement.getAsJsonObject().entrySet()) {
                String key = entry.getKey();
                if (!entry.getValue().isJsonObject()) {
                    errors.add("doors[" + key + "] 必须是对象");
                    continue;
                }
                JsonObject door = entry.getValue().getAsJsonObject();
                String dimension = str(door, "dimension");
                if (dimension == null || dimension.isBlank()) {
                    errors.add("doors[" + key + "] 缺少 dimension");
                }
                for (String axis : new String[]{"x", "y", "z"}) {
                    JsonElement v = door.get(axis);
                    if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber()) {
                        errors.add("doors[" + key + "] 的 " + axis + " 必须是数字");
                    }
                }
                JsonElement cardsElement = door.get("cards");
                if (cardsElement != null && !cardsElement.isJsonArray()) {
                    errors.add("doors[" + key + "] 的 cards 必须是数组");
                } else if (cardsElement != null) {
                    for (JsonElement card : cardsElement.getAsJsonArray()) {
                        if (!card.isJsonPrimitive() || !card.getAsJsonPrimitive().isString()) {
                            errors.add("doors[" + key + "] 的 cards 只能放卡 id 字符串");
                            break;
                        }
                    }
                }
                JsonElement onceElement = door.get("once_only");
                if (onceElement != null && (!onceElement.isJsonPrimitive()
                        || !onceElement.getAsJsonPrimitive().isBoolean())) {
                    errors.add("doors[" + key + "] 的 once_only 必须是布尔");
                }
            }
        }
        JsonElement cardsElement = json.get("cards");
        if (cardsElement != null && !cardsElement.isJsonObject()) {
            errors.add("cards 必须是对象（键 = 卡 id）");
        } else if (cardsElement != null) {
            for (var entry : cardsElement.getAsJsonObject().entrySet()) {
                String cardId = entry.getKey();
                if (cardId.isBlank()) {
                    errors.add("cards 里存在空卡 id");
                    continue;
                }
                if (!entry.getValue().isJsonObject()) {
                    errors.add("cards[" + cardId + "] 必须是对象");
                    continue;
                }
                JsonObject card = entry.getValue().getAsJsonObject();
                String kind = str(card, "kind");
                if (kind != null && com.deltanexus.system.door.DoorCardDef.Kind.parse(kind) == null) {
                    errors.add("cards[" + cardId + "] 的 kind 取值无效: " + kind
                            + "（仅支持 permanent / once / durable）");
                }
                JsonElement usesElement = card.get("uses");
                if (usesElement != null && (!usesElement.isJsonPrimitive()
                        || !usesElement.getAsJsonPrimitive().isNumber())) {
                    errors.add("cards[" + cardId + "] 的 uses 必须是数字");
                } else if (usesElement != null && usesElement.getAsInt() < 0) {
                    errors.add("cards[" + cardId + "] 的 uses 不能为负");
                }
                String item = str(card, "item");
                if (item != null && item.isBlank()) {
                    errors.add("cards[" + cardId + "] 的 item 不能为空字符串");
                }
            }
        }
    }

    /** 撤离点 points.json：points.<id> 逐个走 ExtractPoint.fromJson。 */
    private static void configValidateExtract(JsonObject json, List<String> errors) {
        JsonElement pointsElement = json.get("points");
        if (pointsElement == null || !pointsElement.isJsonObject()) {
            errors.add("缺少 points 对象");
            return;
        }
        JsonObject points = pointsElement.getAsJsonObject();
        if (points.size() == 0) {
            errors.add("points 为空（至少需要一个撤离点）");
        }
        for (Map.Entry<String, JsonElement> entry : points.entrySet()) {
            String pointId = entry.getKey();
            if (!entry.getValue().isJsonObject()) {
                errors.add("points." + pointId + " 必须是对象");
                continue;
            }
            if (ExtractPoint.fromJson(pointId, entry.getValue().getAsJsonObject()) == null) {
                errors.add("points." + pointId + " 解析失败（shape/box/cylinder/settlement 等字段不合法）");
            }
        }
    }

    /** 物品价值 item_values.json：default/by_id/by_tag/by_size 数值 + ItemValueConfig.fromJson。 */
    private static void configValidateValue(JsonObject json, List<String> errors) {
        if (json.has("default") && !json.get("default").isJsonPrimitive()) {
            errors.add("default 必须是数字");
        }
        configCheckNumberMap(json, "by_id", errors);
        configCheckNumberMap(json, "by_tag", errors);
        try {
            if (ItemValueConfig.fromJson(json) == null) {
                errors.add("ItemValueConfig.fromJson 返回 null（不可作为有效配置）");
            }
        } catch (Exception e) {
            errors.add("ItemValueConfig 解析异常: " + e);
        }
    }

    private static void configCheckNumberMap(JsonObject json, String key, List<String> errors) {
        JsonElement element = json.get(key);
        if (element == null) {
            return;
        }
        if (!element.isJsonObject()) {
            errors.add(key + " 必须是对象");
            return;
        }
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            if (!entry.getValue().isJsonPrimitive() || !entry.getValue().getAsJsonPrimitive().isNumber()) {
                errors.add(key + "." + entry.getKey() + " 必须是数字");
            }
        }
    }

    /** 世界规则 world_rules.json：default / by_dimension.<dim> 逐项按 WorldFeature.byId 校验。 */
    private static void configValidateWorldRules(JsonObject json, List<String> errors) {
        JsonElement defaultElement = json.get("default");
        if (defaultElement != null) {
            if (!defaultElement.isJsonObject()) {
                errors.add("default 必须是对象");
            } else {
                configCheckRuleMap(defaultElement.getAsJsonObject(), "default", errors);
            }
        }
        JsonElement dimsElement = json.get("by_dimension");
        if (dimsElement != null) {
            if (!dimsElement.isJsonObject()) {
                errors.add("by_dimension 必须是对象");
            } else {
                for (Map.Entry<String, JsonElement> entry : dimsElement.getAsJsonObject().entrySet()) {
                    String dimensionId = entry.getKey();
                    if (!entry.getValue().isJsonObject()) {
                        errors.add("by_dimension." + dimensionId + " 必须是对象");
                        continue;
                    }
                    configCheckRuleMap(entry.getValue().getAsJsonObject(), "by_dimension." + dimensionId, errors);
                }
            }
        } else if (defaultElement == null) {
            errors.add("缺少 default 对象（至少需要默认开关）");
        }
    }

    private static void configCheckRuleMap(JsonObject rules, String path, List<String> errors) {
        for (Map.Entry<String, JsonElement> entry : rules.entrySet()) {
            String featureId = entry.getKey();
            if (WorldFeature.byId(featureId) == null) {
                errors.add(path + "." + featureId + " 不是合法功能 id（可用: " + String.join(", ", WorldFeature.ids()) + "）");
                continue;
            }
            if (!entry.getValue().isJsonPrimitive() || !entry.getValue().getAsJsonPrimitive().isBoolean()) {
                errors.add(path + "." + featureId + " 必须是 true/false");
            }
        }
    }

    /** 战利品 tables.json：tables.<id> 走 LootTable.fromJson。（旧 by_trigger 触发映射已删除，不再校验） */
    private static void configValidateLoot(JsonObject json, List<String> errors) {
        JsonElement tablesElement = json.get("tables");
        JsonObject tables = null;
        if (tablesElement == null || !tablesElement.isJsonObject()) {
            errors.add("缺少 tables 对象");
        } else {
            tables = tablesElement.getAsJsonObject();
            if (tables.size() == 0) {
                errors.add("tables 为空（至少需要一张战利品表）");
            }
            for (Map.Entry<String, JsonElement> entry : tables.entrySet()) {
                String tableId = entry.getKey();
                if (!entry.getValue().isJsonObject()) {
                    errors.add("tables." + tableId + " 必须是对象");
                    continue;
                }
                JsonObject table = entry.getValue().getAsJsonObject();
                // W19 表级三字段（容器标题 / 搜空后冷却 / 全服共享）逐项校验
                JsonElement displayName = table.get("display_name");
                if (displayName != null && (!displayName.isJsonPrimitive()
                        || !displayName.getAsJsonPrimitive().isString())) {
                    errors.add("tables." + tableId + ".display_name 必须是字符串");
                }
                JsonElement resetSeconds = table.get("reset_seconds");
                if (resetSeconds != null) {
                    if (!resetSeconds.isJsonPrimitive()
                            || !resetSeconds.getAsJsonPrimitive().isNumber()) {
                        errors.add("tables." + tableId + ".reset_seconds 必须是数字");
                    } else if (resetSeconds.getAsLong() > LootTable.MAX_RESET_SECONDS) {
                        errors.add("tables." + tableId + ".reset_seconds 不能超过 "
                                + LootTable.MAX_RESET_SECONDS + "（24 小时）");
                    }
                }
                JsonElement global = table.get("global");
                if (global != null && (!global.isJsonPrimitive()
                        || !global.getAsJsonPrimitive().isBoolean())) {
                    errors.add("tables." + tableId + ".global 必须是 true / false");
                }
                if (LootTable.fromJson(table, tableId) == null) {
                    errors.add("tables." + tableId + " 解析失败（mode/entries 等字段不合法）");
                }
            }
        }
    }

    /**
     * {@code dfs/dfs_workbench.json}（DFS 改枪台兑换规则）校验。
     *
     * <p>结构与 {@link com.deltanexus.system.compat.dfs.DfsWorkbenchConfig.Rules} 一一对应：
     * {@code version} 必须为 1；{@code exchange_gain} ∈ [0, 1024]；
     * {@code sacrifice_percent} / {@code improve_percent} ∈ [-2, 1000]。
     * 校验只拦「明显写错」，语义解释（-1 = 不限制、-2 = 原版）由运行期负责。</p>
     */
    private static void configValidateDfsWorkbench(String file, JsonObject json, List<String> errors) {
        String name = configFileId(file);
        if ("dfs_link".equals(name)) {
            // B11 第 5 条：dfs_link.json 与改枪台规则同目录、不同文件，走各自的校验。
            configValidateDfsLink(json, errors);
            return;
        }
        if (!"dfs_workbench".equals(name)) {
            errors.add("未知 DFS 配置文件: " + file);
            return;
        }
        if (json.has("version") && JsonReads.intOr(json, "version", 1) != 1) {
            errors.add("version 必须为 1");
        }
        double gain = JsonReads.doubleOr(json, "exchange_gain", 2.0D);
        if (gain < 0.0D || gain > 1024.0D) {
            errors.add("exchange_gain 必须在 0 ~ 1024 之间，当前 " + gain);
        }
        for (String key : new String[]{"sacrifice_percent", "improve_percent"}) {
            double value = JsonReads.doubleOr(json, key, key.startsWith("sacrifice") ? 75.0D : -2.0D);
            if (value < -2.0D || value > 1000.0D) {
                errors.add(key + " 必须在 -2 ~ 1000 之间（-1 = 不限制，-2 = 原版），当前 " + value);
            }
        }
    }

    /**
     * {@code dfs/dfs_link.json}（三角联结 ↔ DFS 联动开关，B11 第 5 条）校验。
     *
     * <p>两个布尔字段，所以判三件事：{@code version} 必须是 1、
     * {@code raid_enabled} 必须是布尔、{@code home_disabled} 必须是布尔。
     * 缺字段是合法的（运行期回落默认 {@code true} / {@code false}）。</p>
     */
    private static void configValidateDfsLink(JsonObject json, List<String> errors) {
        if (json.has("version") && JsonReads.intOr(json, "version", 1) != 1) {
            errors.add("version 必须为 1");
        }
        validateBooleanField(json, "raid_enabled", errors);
        validateBooleanField(json, "home_disabled", errors);
    }

    /** 可选布尔字段：缺省合法，存在则必须是 JSON 布尔。 */
    private static void validateBooleanField(JsonObject json, String key, List<String> errors) {
        if (!json.has(key)) {
            return;
        }
        if (!json.get(key).isJsonPrimitive()) {
            errors.add(key + " 必须是布尔值");
            return;
        }
        if (!json.get(key).getAsJsonPrimitive().isBoolean()) {
            errors.add(key + " 必须是 true / false，当前不是布尔值");
        }
    }

    /**
     * {@code match/global.json}（B3 起含 {@code match_permissions} 九类战局内禁用权限）。
     *
     * <p>只判「结构 + 取值范围 + 键名合法」，不判业务取舍（允许与出厂默认相反是合法的）。
     * 走 {@link MatchGlobalConfig#fromJson} 做一次真实解析，保证保存前就能发现类型错误。</p>
     */
    private static void configValidateMatchGlobal(String file, JsonObject json, List<String> errors) {
        String name = configFileId(file);
        if (!"global".equals(name)) {
            errors.add("未知战局全局配置文件: " + file + "（本页只编辑 global.json）");
            return;
        }
        try {
            MatchGlobalConfig parsed = MatchGlobalConfig.fromJson(json, null);
            if (parsed == null) {
                errors.add("MatchGlobalConfig 解析失败");
                return;
            }
            parsed.toJson();
        } catch (Exception e) {
            errors.add("MatchGlobalConfig 解析失败: " + e);
            return;
        }
        JsonElement permsElement = json.get(MatchPermissions.JSON_KEY);
        if (permsElement == null) {
            // 允许缺省：服务端按出厂默认逐位补齐（禁仓库/工作台/交易行/卡包编辑）
            configValidateMatchGlobalParty(json, errors);
            return;
        }
        if (!permsElement.isJsonObject()) {
            errors.add(MatchPermissions.JSON_KEY + " 必须是对象（键 = 九类权限名，值 = true/false）");
            return;
        }
        JsonObject perms = permsElement.getAsJsonObject();
        for (String key : perms.keySet()) {
            if (MatchPermissions.indexOf(key) < 0) {
                errors.add(MatchPermissions.JSON_KEY + " 含未知权限类型 " + key
                        + "（可用：" + String.join(" / ", MatchPermissions.KEYS) + "）");
            }
        }
        for (String key : MatchPermissions.KEYS) {
            JsonElement value = perms.get(key);
            if (value == null) {
                continue;
            }
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
                errors.add(MatchPermissions.JSON_KEY + "." + key + " 必须是 true / false");
            }
        }
        configValidateMatchGlobalParty(json, errors);
    }

    /**
     * {@code global.json} 的 {@code party} 组校验（B11a，用户 m08885 第 2 条）。
     *
     * <p>允许整组缺省（老配置没有这一段，服务端按 {@code DEFAULT_PARTY = (8, true)} 补齐）。
     * 存在时逐字段校验类型与范围——{@code max_size} 越界会被 {@code parseParty} 静默夹取，
     * 但静默夹取对使用者是隐形的，所以这里显式报出来。</p>
     */
    private static void configValidateMatchGlobalParty(JsonObject json, List<String> errors) {
        JsonElement partyElement = json.get("party");
        if (partyElement == null) {
            return;
        }
        if (!partyElement.isJsonObject()) {
            errors.add("party 必须是对象（键 = max_size / auto_assign_on_join）");
            return;
        }
        JsonObject party = partyElement.getAsJsonObject();
        for (String key : party.keySet()) {
            if (!"max_size".equals(key) && !"auto_assign_on_join".equals(key)) {
                errors.add("party 含未知字段 " + key + "（可用：max_size / auto_assign_on_join）");
            }
        }
        JsonElement maxSize = party.get("max_size");
        if (maxSize != null) {
            if (!maxSize.isJsonPrimitive() || !maxSize.getAsJsonPrimitive().isNumber()) {
                errors.add("party.max_size 必须是数字");
            } else {
                int value = maxSize.getAsInt();
                if (value < 1 || value > 64) {
                    errors.add("party.max_size 必须在 1~64 之间（当前 " + value
                            + "；0 或负数会让队伍永远建不起来，超过 64 与战局 team.max_size 上限对不上）");
                }
            }
        }
        JsonElement autoAssign = party.get("auto_assign_on_join");
        if (autoAssign != null
                && (!autoAssign.isJsonPrimitive() || !autoAssign.getAsJsonPrimitive().isBoolean())) {
            errors.add("party.auto_assign_on_join 必须是 true / false");
        }
    }

    /** 弹甲五件：ammo_tiers / armor_tiers / rules / bullets / magazines。 */
    private static void configValidateBallistic(String file, JsonObject json, List<String> errors) {
        String name = configFileId(file);
        switch (name) {
            case "ammo_tiers" -> configValidateTierArray(json, errors, true);
            case "armor_tiers" -> configValidateTierArray(json, errors, false);
            case "rules" -> configValidateBallisticRules(json, errors);
            case "bullets" -> configValidateBullets(json, errors);
            case "magazines" -> configValidateMagazines(json, errors);
            default -> errors.add("未知弹甲配置文件: " + file);
        }
    }

    /**
     * {@code ballistic/bullets.json}（W7 子弹分级）校验。
     *
     * <p>结构：{@code version}、{@code default_level}、{@code default_armor_level}、
     * {@code headshot_multiplier}、{@code limb_multiplier}、{@code tiers[]}、{@code matrix[]}。
     * 数值范围由 {@link BulletTier#fromJson} 负责夹取，这里只判「类型/必需项/引用一致性」，
     * 保证前端保存前就能拿到可读的中文错误。</p>
     */
    private static void configValidateBullets(JsonObject json, List<String> errors) {
        if (json.has("version") && !json.get("version").isJsonPrimitive()) {
            errors.add("version 必须是数字");
        }
        configCheckIntRange(json, "default_level", 1, BulletTier.MAX_LEVEL, errors);
        configCheckIntRange(json, "default_armor_level", 0, BulletTier.MAX_LEVEL, errors);
        configCheckNumberField(json, "headshot_multiplier", errors);
        configCheckNumberField(json, "limb_multiplier", errors);

        JsonElement tiersElement = json.get("tiers");
        if (tiersElement == null || !tiersElement.isJsonArray()) {
            errors.add("缺少 tiers 数组（子弹分级表）");
        } else {
            JsonArray tiers = tiersElement.getAsJsonArray();
            if (tiers.size() == 0) {
                errors.add("tiers 为空（至少需要一档）");
            }
            java.util.Set<Integer> levels = new java.util.HashSet<>();
            for (int i = 0; i < tiers.size(); i++) {
                if (!tiers.get(i).isJsonObject()) {
                    errors.add("tiers[" + i + "] 必须是对象");
                    continue;
                }
                JsonObject tierJson = tiers.get(i).getAsJsonObject();
                BulletTier tier = BulletTier.fromJson(tierJson);
                if (tier == null) {
                    errors.add("tiers[" + i + "] 解析失败（id/level/属性不合法）");
                    continue;
                }
                if (!levels.add(tier.level())) {
                    errors.add("tiers[" + i + "] 分级 level 重复: " + tier.level());
                }
                // W11：tier 伤害改为「× 枪械基础伤害」的倍率；旧键 armor_damage/flesh_damage 兼容校验
                configCheckNumberField(tierJson, "armor_penetration", errors);
                if (!tierJson.has("armor_damage_multiplier") && !tierJson.has("armor_damage")) {
                    errors.add("tiers[" + i + "] 缺少 armor_damage_multiplier");
                } else {
                    configCheckNumberField(tierJson, tierJson.has("armor_damage_multiplier")
                            ? "armor_damage_multiplier" : "armor_damage", errors);
                }
                if (!tierJson.has("flesh_damage_multiplier") && !tierJson.has("flesh_damage")) {
                    errors.add("tiers[" + i + "] 缺少 flesh_damage_multiplier");
                } else {
                    configCheckNumberField(tierJson, tierJson.has("flesh_damage_multiplier")
                            ? "flesh_damage_multiplier" : "flesh_damage", errors);
                }
                configCheckStringArrayField(tierJson, "items", i, errors);
                configCheckStringArrayField(tierJson, "tags", i, errors);
            }
        }

        JsonElement matrixElement = json.get("matrix");
        if (matrixElement == null || !matrixElement.isJsonArray()) {
            errors.add("缺少 matrix 数组（弹药等级 × 护甲等级 换算表）");
        } else {
            JsonArray matrix = matrixElement.getAsJsonArray();
            for (int i = 0; i < matrix.size(); i++) {
                if (!matrix.get(i).isJsonObject()) {
                    errors.add("matrix[" + i + "] 必须是对象");
                    continue;
                }
                JsonObject entry = matrix.get(i).getAsJsonObject();
                configCheckIntRange(entry, "ammo_level", 1, BulletTier.MAX_LEVEL, errors);
                configCheckIntRange(entry, "armor_level", 0, BulletTier.MAX_LEVEL, errors);
                configCheckNumberField(entry, "flesh_multiplier", errors);
                // 兼容旧键 armor_damage；写回统一用 armor_damage_multiplier
                if (!entry.has("armor_damage_multiplier") && !entry.has("armor_damage")) {
                    errors.add("matrix[" + i + "] 缺少 armor_damage_multiplier");
                } else {
                    configCheckNumberField(entry, entry.has("armor_damage_multiplier")
                            ? "armor_damage_multiplier" : "armor_damage", errors);
                }
            }
        }
    }

    /**
     * {@code ballistic/magazines.json}（W7 弹匣）校验。
     *
     * <p>结构：{@code version}、{@code default_allow}(bool)、{@code magazines[]}，
     * 每条 {@code {id, capacity, ammo_ids[], ammo_tags[]}}；{@code id} 必填，
     * {@code ammo_ids}/{@code ammo_tags} 同时为空表示「接受一切弹药」。</p>
     */
    private static void configValidateMagazines(JsonObject json, List<String> errors) {
        if (json.has("version") && !json.get("version").isJsonPrimitive()) {
            errors.add("version 必须是数字");
        }
        if (json.has("default_allow")) {
            JsonElement allow = json.get("default_allow");
            if (!allow.isJsonPrimitive() || !allow.getAsJsonPrimitive().isBoolean()) {
                errors.add("default_allow 必须是布尔值");
            }
        }
        JsonElement listElement = json.get("magazines");
        if (listElement == null || !listElement.isJsonArray()) {
            errors.add("缺少 magazines 数组（弹匣规则表）");
            return;
        }
        JsonArray list = listElement.getAsJsonArray();
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < list.size(); i++) {
            if (!list.get(i).isJsonObject()) {
                errors.add("magazines[" + i + "] 必须是对象");
                continue;
            }
            JsonObject rule = list.get(i).getAsJsonObject();
            String id = rule.has("id") && rule.get("id").isJsonPrimitive()
                    ? rule.get("id").getAsString().trim() : "";
            if (id.isEmpty()) {
                errors.add("magazines[" + i + "] 缺少 id（弹匣/枪物品 id）");
                continue;
            }
            if (!ids.add(id)) {
                errors.add("magazines[" + i + "] id 重复: " + id);
            }
            if (rule.has("capacity")) {
                if (!rule.get("capacity").isJsonPrimitive() || !rule.getAsJsonPrimitive("capacity").isNumber()) {
                    errors.add("magazines[" + i + "].capacity 必须是数字");
                }
            }
            configCheckStringArrayField(rule, "ammo_ids", i, errors);
            configCheckStringArrayField(rule, "ammo_tags", i, errors);
        }
    }

    /** 可选整数字段范围校验（缺省跳过）。 */
    private static void configCheckIntRange(JsonObject json, String key, int min, int max, List<String> errors) {
        JsonElement element = json.get(key);
        if (element == null) {
            return;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            errors.add(key + " 必须是整数（" + min + "~" + max + "）");
            return;
        }
        int value = element.getAsInt();
        if (value < min || value > max) {
            errors.add(key + " 超出范围（" + min + "~" + max + "）：" + value);
        }
    }

    /** 可选字符串数组字段校验（缺省跳过）。 */
    private static void configCheckStringArrayField(JsonObject json, String key, int index, List<String> errors) {
        JsonElement element = json.get(key);
        if (element == null) {
            return;
        }
        if (!element.isJsonArray()) {
            errors.add("[" + index + "]." + key + " 必须是字符串数组");
            return;
        }
        JsonArray array = element.getAsJsonArray();
        for (int i = 0; i < array.size(); i++) {
            JsonElement item = array.get(i);
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                errors.add("[" + index + "]." + key + "[" + i + "] 必须是字符串");
            }
        }
    }

    private static void configValidateTierArray(JsonObject json, List<String> errors, boolean ammo) {
        JsonElement tiersElement = json.get("tiers");
        if (tiersElement == null || !tiersElement.isJsonArray()) {
            errors.add("缺少 tiers 数组");
        } else {
            JsonArray tiers = tiersElement.getAsJsonArray();
            if (tiers.size() == 0) {
                errors.add("tiers 为空（至少需要一档）");
            }
            for (int i = 0; i < tiers.size(); i++) {
                if (!tiers.get(i).isJsonObject()) {
                    errors.add("tiers[" + i + "] 必须是对象");
                    continue;
                }
                JsonObject tierJson = tiers.get(i).getAsJsonObject();
                if (ammo) {
                    if (AmmoTier.fromJson(tierJson) == null) {
                        errors.add("tiers[" + i + "] 解析失败（id/level/items/tags 不合法）");
                    }
                } else {
                    if (ArmorTier.fromJson(tierJson) == null) {
                        errors.add("tiers[" + i + "] 解析失败（id/level/items/tags/部位倍率不合法）");
                    }
                }
            }
        }
        if (json.has("by_item") && !json.get("by_item").isJsonObject()) {
            errors.add("by_item 必须是对象（itemId → 分级）");
        }
        if (json.has("default_tier") && !json.get("default_tier").isJsonPrimitive()) {
            errors.add("default_tier 必须是数字");
        }
    }

    private static void configValidateBallisticRules(JsonObject json, List<String> errors) {
        JsonElement penetrationElement = json.get("penetration");
        if (penetrationElement == null || !penetrationElement.isJsonArray()) {
            errors.add("缺少 penetration 二维数组（行=弹药分级，列=护甲分级）");
        } else {
            JsonArray rows = penetrationElement.getAsJsonArray();
            if (rows.size() == 0) {
                errors.add("penetration 不能为空");
            }
            for (int r = 0; r < rows.size(); r++) {
                if (!rows.get(r).isJsonArray()) {
                    errors.add("penetration[" + r + "] 必须是数组");
                    continue;
                }
                JsonArray cells = rows.get(r).getAsJsonArray();
                for (int c = 0; c < cells.size(); c++) {
                    JsonElement cell = cells.get(c);
                    if (!cell.isJsonPrimitive() || !cell.getAsJsonPrimitive().isNumber()) {
                        errors.add("penetration[" + r + "][" + c + "] 必须是数字");
                    }
                }
            }
        }
        configCheckNumberField(json, "headshot_multiplier", errors);
        configCheckNumberField(json, "limb_multiplier", errors);
        if (json.has("formula") && !json.get("formula").isJsonPrimitive()) {
            errors.add("formula 必须是字符串");
        }
    }

    private static void configCheckNumberField(JsonObject json, String key, List<String> errors) {
        JsonElement element = json.get(key);
        if (element == null) {
            return;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            errors.add(key + " 必须是数字");
        }
    }

    private static JsonArray stringArray(List<String> values) {
        JsonArray array = new JsonArray();
        for (String value : values) {
            array.add(value == null ? "" : value);
        }
        return array;
    }
}
