package com.deltanexus.system.client.lock;

import com.deltanexus.system.DeltaNexus;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 从本地 JSON 读取盘面配置（0.6.0Beta）。
 *
 * <p>这是「管理员配置固定密码」在<b>客户端侧</b>的落点：{@code config/deltanexus/lock_demo.json}。
 * 文件不存在时自动写出带注释的默认文件，玩家改完用 {@code /dnlock reload} 热重载。</p>
 *
 * <p>刻意保持零 Minecraft 依赖（只用 Gson + NIO），这样 0.6.0Beta 的纯逻辑回归测试
 * 可以在专用服务端上直接跑，不会因为加载客户端类而崩。</p>
 */
public final class LocalLockPuzzleSource implements LockPuzzleSource {

    /** 配置文件相对 {@code config/deltanexus/} 的文件名。 */
    public static final String FILE_NAME = "lock_demo.json";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path file;

    private String password = LockPuzzleFactory.DEFAULT_PASSWORD;
    private LockPuzzleFactory.Settings settings = LockPuzzleFactory.Settings.defaults();
    private Component note = Component.translatable("gui.dn.lock.source.default");
    /** 配置里的界面标题；空 = 用默认翻译键。 */
    private String titleText = "";

    public LocalLockPuzzleSource(Path file) {
        this.file = file;
    }

    public Path file() {
        return file;
    }

    @Override
    public LockPuzzle create(long seed) {
        return LockPuzzleFactory.build(password, settings, seed);
    }

    @Override
    public Component label() {
        return Component.translatable("gui.dn.lock.source.local", file.getFileName().toString(), note);
    }

    @Override
    public Component title() {
        return titleText.isBlank() ? LockPuzzleSource.super.title() : Component.literal(titleText);
    }

    /** 当前生效的界面标题原文（调试/命令输出用；空表示走默认翻译键）。 */
    public String titleText() {
        return titleText;
    }

    /** 当前生效的明文密码（调试/提示用）。 */
    public String password() {
        return password;
    }

    public LockPuzzleFactory.Settings settings() {
        return settings;
    }

    /**
     * 重新读取配置文件；文件缺失时写出默认文件后再读。
     *
     * <p>任何异常都不会向外抛：盘面回退为默认值，并把原因写进 {@link #label()}，
     * 避免一个手改坏的 JSON 直接把界面打不开。</p>
     */
    public void reload() {
        try {
            if (!Files.exists(file)) {
                writeDefaultFile();
            }
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            LockPuzzleFactory.Settings base = LockPuzzleFactory.Settings.defaults();

            String pw = optString(root, "password", LockPuzzleFactory.DEFAULT_PASSWORD);
            this.password = pw.isBlank() ? LockPuzzleFactory.DEFAULT_PASSWORD : pw;
            this.titleText = optString(root, "title", "").trim();
            this.settings = new LockPuzzleFactory.Settings(
                    optInt(root, "columns", base.columns()),
                    optInt(root, "rows", base.rows()),
                    optInt(root, "target_row", base.targetRow()),
                    LockPuzzle.HintMode.parse(optString(root, "hint", "active")),
                    optDouble(root, "rows_per_second", base.rowsPerSecond()),
                    optDouble(root, "speed_gain_per_column", base.speedGainPerColumn()),
                    optDouble(root, "perfect_tolerance_rows", base.perfectToleranceRows()),
                    optDouble(root, "hit_window_rows", base.hitWindowRows()),
                    optInt(root, "max_misses", base.maxMisses()),
                    optInt(root, "miss_cooldown_ms", base.missCooldownMs()),
                    secondsToMillis(optDouble(root, "auto_unlock_seconds", base.autoUnlockMs() / 1000.0)),
                    optString(root, "alphabet", base.alphabet())).sanitized();
            this.note = Component.translatable("gui.dn.lock.source.loaded",
                    mask(this.password), this.settings.columns(), this.settings.rows());
        } catch (Exception e) {
            this.password = LockPuzzleFactory.DEFAULT_PASSWORD;
            this.settings = LockPuzzleFactory.Settings.defaults();
            this.titleText = "";
            this.note = Component.translatable("gui.dn.lock.source.failed", e.getClass().getSimpleName());
            DeltaNexus.LOGGER.warn("[DN-Lock] 读取锁盘配置失败：{}", file, e);
        }
    }

    /** 写出默认配置（含字段说明），仅在文件不存在时调用。 */
    private void writeDefaultFile() throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        LockPuzzleFactory.Settings d = LockPuzzleFactory.Settings.defaults();
        JsonObject root = new JsonObject();
        root.addProperty("_comment", "三角联结 0.6.0Beta 保险箱密码锁（纯客户端验证版）。"
                + "这是「管理员配置固定密码」的客户端落点；接服务端后改由 S2C 同步包填充，本文件仅作离线/单机回退。");
        root.addProperty("version", 1);
        root.addProperty("title", "");
        root.addProperty("password", LockPuzzleFactory.DEFAULT_PASSWORD);
        root.addProperty("columns", d.columns());
        root.addProperty("rows", d.rows());
        root.addProperty("target_row", d.targetRow());
        root.addProperty("hint", "active");
        root.addProperty("rows_per_second", d.rowsPerSecond());
        root.addProperty("speed_gain_per_column", d.speedGainPerColumn());
        root.addProperty("perfect_tolerance_rows", d.perfectToleranceRows());
        root.addProperty("hit_window_rows", d.hitWindowRows());
        root.addProperty("max_misses", d.maxMisses());
        root.addProperty("miss_cooldown_ms", d.missCooldownMs());
        root.addProperty("auto_unlock_seconds", d.autoUnlockMs() / 1000.0);
        root.addProperty("alphabet", d.alphabet());
        root.addProperty("_hint", "title: 界面标题，留空=用默认「保险箱 · 密码锁」；"
                + "hint: none=不提示 / active=只提示当前列 / all=全部提示；"
                + "max_misses: 0=不限失误；target_row 从 0 开始；"
                + "perfect_tolerance_rows=判 PERFECT 的中心容差，hit_window_rows=判定窗口半宽（调小=要求压得更准，0.5=最宽松）；"
                + "miss_cooldown_ms=按错后的冷却毫秒（0=不冷却）；"
                + "auto_unlock_seconds=自动解锁秒数，与手动开锁并行计时，0=关闭。");
        Files.writeString(file, GSON.toJson(root) + System.lineSeparator(), StandardCharsets.UTF_8);
        DeltaNexus.LOGGER.info("[DN-Lock] 已生成默认锁盘配置：{}", file);
    }

    /** 只露首尾，便于在界面上确认自己配的密码又不会直接剧透。 */
    private static String mask(String raw) {
        if (raw.length() <= 2) {
            return "*".repeat(raw.length());
        }
        return raw.charAt(0) + "*".repeat(raw.length() - 2) + raw.charAt(raw.length() - 1);
    }

    // ------------------------------------------------------------------ JSON 取值

    /** 秒 → 毫秒；非有限或非正数视为「关闭」，上限夹到 1 小时。 */
    private static int secondsToMillis(double seconds) {
        if (!Double.isFinite(seconds) || seconds <= 0.0) {
            return 0;
        }
        return (int) Math.min(3_600_000.0, Math.round(seconds * 1000.0));
    }

    private static String optString(JsonObject root, String key, String fallback) {
        JsonElement e = root.get(key);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return e.getAsString();
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    private static int optInt(JsonObject root, String key, int fallback) {
        JsonElement e = root.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        try {
            return e.getAsInt();
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    private static double optDouble(JsonObject root, String key, double fallback) {
        JsonElement e = root.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        try {
            double v = e.getAsDouble();
            return Double.isFinite(v) ? v : fallback;
        } catch (RuntimeException ex) {
            return fallback;
        }
    }
}
