package com.deltanexus.system.client.decrypt;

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
import java.util.Random;

/**
 * 从本地 JSON 读取电脑解密的参数（0.6.0Beta）。
 *
 * <p>配置在 {@code config/deltanexus/decrypt_demo.json}。密码本身<b>不进配置</b>：
 * 按用户要求每次打开随机生成，配置只控制位数、自动破解秒数、失误上限与标题。
 * 文件不存在时自动写出带说明的默认文件，改完用 {@code /dndecrypt reload} 热重载。</p>
 *
 * <p>刻意保持零 Minecraft 依赖（只用 Gson + NIO），保证纯逻辑回归测试能跑在专用服务端上。</p>
 */
public final class LocalDecryptPuzzleSource implements DecryptPuzzleSource {

    /** 配置文件相对 {@code config/deltanexus/} 的文件名。 */
    public static final String FILE_NAME = "decrypt_demo.json";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String PUZZLE_ID = "computer_decrypt";

    private final Path file;

    private Settings settings = Settings.defaults();
    private Component note = Component.translatable("gui.dn.decrypt.source.default");
    /** 配置里的界面标题；空 = 用默认翻译键。 */
    private String titleText = "";

    public LocalDecryptPuzzleSource(Path file) {
        this.file = file;
    }

    public Path file() {
        return file;
    }

    @Override
    public DecryptPuzzle create(long seed) {
        Settings s = settings;
        Random random = new Random(seed);
        StringBuilder password = new StringBuilder(s.digits());
        for (int i = 0; i < s.digits(); i++) {
            password.append((char) ('0' + random.nextInt(10)));
        }
        return new DecryptPuzzle(PUZZLE_ID, password.toString(), s.autoCrackMs(), s.maxMisses());
    }

    @Override
    public Component label() {
        return Component.translatable("gui.dn.decrypt.source.local", file.getFileName().toString(), note);
    }

    /** 自动破解剩余形态的显示名：开启时是秒数，关闭时是「关闭」。 */
    private Component autoCrackName() {
        return settings.autoCrackMs() <= 0
                ? Component.translatable("gui.dn.decrypt.off")
                : Component.literal(String.format(java.util.Locale.ROOT, "%.0fs", settings.autoCrackMs() / 1000.0));
    }

    @Override
    public Component title() {
        return titleText.isBlank() ? DecryptPuzzleSource.super.title() : Component.literal(titleText);
    }

    /** 当前生效的界面标题原文（空表示走默认翻译键）。 */
    public String titleText() {
        return titleText;
    }

    public Settings settings() {
        return settings;
    }

    /**
     * 重新读取配置文件；文件缺失时写出默认文件后再读。
     *
     * <p>任何异常都不外抛：参数回退默认值，并把原因写进 {@link #label()}，
     * 避免一个手改坏的 JSON 直接把界面打不开。</p>
     */
    public void reload() {
        try {
            if (!Files.exists(file)) {
                writeDefaultFile();
            }
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            Settings base = Settings.defaults();
            this.titleText = optString(root, "title", "").trim();
            this.settings = new Settings(
                    optInt(root, "digits", base.digits()),
                    secondsToMillis(optDouble(root, "auto_crack_seconds", base.autoCrackMs() / 1000.0)),
                    optInt(root, "max_misses", base.maxMisses())).sanitized();
            this.note = Component.translatable("gui.dn.decrypt.source.loaded", this.settings.digits(), autoCrackName());
        } catch (Exception e) {
            this.settings = Settings.defaults();
            this.titleText = "";
            this.note = Component.translatable("gui.dn.decrypt.source.failed", e.getClass().getSimpleName());
            DeltaNexus.LOGGER.warn("[DN-Decrypt] 读取解密配置失败：{}", file, e);
        }
    }

    /** 写出默认配置（含字段说明），仅在文件不存在时调用。 */
    private void writeDefaultFile() throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Settings d = Settings.defaults();
        JsonObject root = new JsonObject();
        root.addProperty("_comment", "三角联结 0.6.0Beta 电脑解密（纯客户端验证版）。"
                + "密码每次打开随机生成，不在本文件里；这里只放位数、自动破解秒数、失误上限与标题。");
        root.addProperty("version", 1);
        root.addProperty("title", "");
        root.addProperty("digits", d.digits());
        root.addProperty("auto_crack_seconds", d.autoCrackMs() / 1000.0);
        root.addProperty("max_misses", d.maxMisses());
        root.addProperty("_hint", "title: 界面标题，留空=用默认「电脑 · 解密」；"
                + "digits: 密码位数（1-12）；"
                + "auto_crack_seconds: 自动破解秒数，与手动输入并行计时，0=关闭；"
                + "max_misses: 失误上限，0=不限（按错总是把已输入的位清零）。");
        Files.writeString(file, GSON.toJson(root) + System.lineSeparator(), StandardCharsets.UTF_8);
        DeltaNexus.LOGGER.info("[DN-Decrypt] 已生成默认解密配置：{}", file);
    }

    /** 解密参数：位数 / 自动破解毫秒 / 失误上限。 */
    public record Settings(int digits, int autoCrackMs, int maxMisses) {

        public static Settings defaults() {
            return new Settings(4, 60_000, 0);
        }

        /** 把越界/非法值夹回安全范围（磁盘配置容错优先，不抛异常）。 */
        public Settings sanitized() {
            int safeDigits = Math.max(1, Math.min(DecryptPuzzle.MAX_DIGITS, digits));
            int safeAuto = Math.max(0, Math.min(3_600_000, autoCrackMs));
            int safeMisses = Math.max(0, maxMisses);
            return new Settings(safeDigits, safeAuto, safeMisses);
        }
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
