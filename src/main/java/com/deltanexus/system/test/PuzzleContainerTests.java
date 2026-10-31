package com.deltanexus.system.test;

import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.container.PuzzleContainerBlockEntity;
import com.deltanexus.system.container.PuzzleContainerConfig;
import com.deltanexus.system.container.PuzzleSessionService;
import com.deltanexus.system.container.PuzzleVerifier;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * 解谜容器（电脑 / 保险箱）的 GameTest（0.6.0Beta W5-C）。
 *
 * <p>用例只覆盖<b>纯逻辑</b>部分：配置解析与合并、挑战答案生成与校验、会话时间数学、
 * 方块实体 NBT 往返、容器格数/装填。不放置真实方块、不打开菜单，也不触碰真实
 * {@code config/deltanexus/}：需要配置快照时写入 {@code build/tmp-w5c-*} 临时目录后
 * 用 {@link PuzzleContainerConfig#reload(java.nio.file.Path)} 注入，结束统一清理。</p>
 */
public final class PuzzleContainerTests {

    /** 会话超时判定固定的时间基准（不读真实时钟，避免 flaky）。 */
    private static final long FIXED_NOW = 1_000_000L;

    /** 由 {@code DeltaNexus} 构造器调用，注册本类全部用例。 */
    public static void register() {
        GameTestRegistry.register(PuzzleContainerTests.class);
    }

    // ------------------------------------------------------------------
    // 配置：默认值 / 往返 / 查表 / challenge 合并
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configDefaultsHaveNoRemovedBlocks(GameTestHelper helper) {
        try {
            // W13 用户反馈 #10：computer / safe 方块已删除，默认配置不能再有这两条
            PuzzleContainerConfig config = PuzzleContainerConfig.defaults();
            if (!config.all().isEmpty()) {
                helper.fail("默认配置不应再含任何解谜方块条目，实际 " + config.all().keySet());
                return;
            }
            if (config.byBlock(PuzzleContainerConfig.BLOCK_COMPUTER) != null
                    || config.byBlock(PuzzleContainerConfig.BLOCK_SAFE) != null) {
                helper.fail("已删除的 computer/safe 不应出现在默认配置里");
                return;
            }
            JsonObject json = PuzzleContainerConfig.defaultJson();
            JsonObject containers = json.getAsJsonObject("containers");
            if (containers == null || containers.size() != 0) {
                helper.fail("默认模板不应再写出 computer/safe 条目，实际 "
                        + (containers == null ? "null" : containers.keySet().toString()));
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("configDefaultsHaveNoRemovedBlocks: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configDefaultTemplateHasNoRemovedBlocks(GameTestHelper helper) {
        Path base = tempBase("default-template");
        Path file = base.resolve(PuzzleContainerConfig.FILE_NAME);
        try {
            PuzzleContainerConfig.writeDefaultIfMissing(file);
            if (!Files.exists(file)) {
                helper.fail("缺失配置时应写出默认 " + PuzzleContainerConfig.FILE_NAME);
                return;
            }
            JsonObject written = JsonConfigWriter.readJson(file);
            JsonObject containers = written == null ? null : written.getAsJsonObject("containers");
            if (containers == null || containers.size() != 0) {
                helper.fail("默认写出的模版不应含任何条目，实际 "
                        + (containers == null ? "null" : containers.keySet().toString()));
                return;
            }
            String text = Files.readString(file);
            if (text.contains("deltanexus:computer") || text.contains("deltanexus:safe")) {
                helper.fail("默认写出的模版不应残留 computer/safe 方块 id");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("configDefaultTemplateHasNoRemovedBlocks: " + e);
        } finally {
            cleanup(base);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configJsonRoundTrip(GameTestHelper helper) {
        try {
            Path source = Path.of("build", "tmp-w5c-roundtrip.json");
            JsonObject json = new JsonObject();
            json.addProperty("version", 1);
            JsonObject containers = new JsonObject();
            JsonObject locker = new JsonObject();
            locker.addProperty("kind", "computer_decrypt");
            locker.addProperty("loot_table", "test_loot");
            locker.addProperty("slots", 9);
            locker.addProperty("attempts", 5);
            locker.addProperty("lockout_seconds", 30);
            JsonObject puzzle = new JsonObject();
            puzzle.addProperty("digits", 6);
            locker.add("puzzle", puzzle);
            containers.add("test:locker", locker);
            json.add("containers", containers);

            PuzzleContainerConfig original = PuzzleContainerConfig.fromJson(json, source);
            PuzzleContainerConfig parsed = PuzzleContainerConfig.fromJson(original.toJson(), source);
            if (parsed.all().size() != 1 || parsed.byBlock("test:locker") == null) {
                helper.fail("往返后应保留自定义条目 test:locker，实际 " + parsed.all().keySet());
                return;
            }
            PuzzleContainerConfig.Entry before = original.byBlock("test:locker");
            PuzzleContainerConfig.Entry after = parsed.byBlock("test:locker");
            if (before.kind() != after.kind() || before.slots() != after.slots()
                    || before.attempts() != after.attempts()
                    || before.lockoutSeconds() != after.lockoutSeconds()
                    || !before.lootTable().equals(after.lootTable())) {
                helper.fail("往返后条目字段不一致");
                return;
            }
            if (!before.challengeJson().equals(after.challengeJson())) {
                helper.fail("往返后条目的 challenge 不一致");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("configJsonRoundTrip: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configByBlockAndFirstOf(GameTestHelper helper) {
        try {
            JsonObject json = new JsonObject();
            json.addProperty("version", 1);
            JsonObject containers = new JsonObject();
            JsonObject custom = new JsonObject();
            custom.addProperty("kind", "computer_decrypt");
            custom.addProperty("loot_table", "test_loot");
            custom.addProperty("slots", 9);
            custom.addProperty("attempts", 5);
            custom.addProperty("lockout_seconds", 30);
            containers.add("test:custom_computer", custom);
            // 旧配置/旧存档里的残留条目：加载时必须被过滤掉
            JsonObject legacyComputer = new JsonObject();
            legacyComputer.addProperty("loot_table", "stale");
            containers.add(PuzzleContainerConfig.BLOCK_COMPUTER, legacyComputer);
            JsonObject legacySafe = new JsonObject();
            legacySafe.addProperty("kind", "safe_lock");
            containers.add(PuzzleContainerConfig.BLOCK_SAFE, legacySafe);
            json.add("containers", containers);

            PuzzleContainerConfig config = PuzzleContainerConfig.fromJson(
                    json, Path.of("build", "tmp-w5c-lookup.json"));
            if (config.all().size() != 1) {
                helper.fail("computer/safe 旧条目应被过滤，只剩 1 条，实际 " + config.all().keySet());
                return;
            }
            PuzzleContainerConfig.Entry entry = config.byBlock("test:custom_computer");
            if (entry == null || !"test_loot".equals(entry.lootTable()) || entry.slots() != 9
                    || entry.attempts() != 5 || entry.lockoutSeconds() != 30) {
                helper.fail("按方块 id 查表应读到自定义条目字段");
                return;
            }
            if (config.byBlock(PuzzleContainerConfig.BLOCK_COMPUTER) != null
                    || config.byBlock(PuzzleContainerConfig.BLOCK_SAFE) != null) {
                helper.fail("已删除的 computer/safe 条目不应还能查到");
                return;
            }
            if (config.byBlock("minecraft:dirt") != null) {
                helper.fail("未知方块应返回 null");
                return;
            }
            PuzzleContainerConfig.Entry first =
                    config.firstOf(PuzzleContainerConfig.PuzzleKind.COMPUTER_DECRYPT);
            if (first == null || !"test:custom_computer".equals(first.id())) {
                helper.fail("firstOf(COMPUTER_DECRYPT) 应返回配置里第一条同类条目，实际 "
                        + (first == null ? "null" : first.id()));
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("configByBlockAndFirstOf: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configChallengeMergedWithDefaults(GameTestHelper helper) {
        try {
            JsonObject json = new JsonObject();
            json.addProperty("version", 1);
            JsonObject containers = new JsonObject();
            JsonObject custom = new JsonObject();
            custom.addProperty("kind", "computer_decrypt");
            JsonObject puzzle = new JsonObject();
            puzzle.addProperty("digits", 6);
            custom.add("puzzle", puzzle);
            containers.add("test:custom_computer", custom);
            json.add("containers", containers);
            PuzzleContainerConfig config = PuzzleContainerConfig.fromJson(
                    json, Path.of("build", "tmp-w5c-merge.json"));
            PuzzleContainerConfig.Entry entry = config.byBlock("test:custom_computer");
            if (entry == null || entry.challenge().get("digits").getAsInt() != 6) {
                helper.fail("磁盘提供的 digits 应覆盖默认值");
                return;
            }
            if (entry.challenge().get("auto_crack_ms").getAsInt() != 60_000) {
                helper.fail("未覆盖的 auto_crack_ms 应保留默认值 60000");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("configChallengeMergedWithDefaults: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configFiltersRemovedBlocksOnly(GameTestHelper helper) {
        try {
            // 只剩 computer/safe 两个旧条目时，过滤后必须为空（不能再回落成默认两条）
            JsonObject json = new JsonObject();
            json.addProperty("version", 1);
            JsonObject containers = new JsonObject();
            containers.add(PuzzleContainerConfig.BLOCK_COMPUTER, new JsonObject());
            containers.add(PuzzleContainerConfig.BLOCK_SAFE, new JsonObject());
            json.add("containers", containers);
            PuzzleContainerConfig config = PuzzleContainerConfig.fromJson(
                    json, Path.of("build", "tmp-w5c-filter.json"));
            if (!config.all().isEmpty()) {
                helper.fail("computer/safe 条目过滤后配置应为空，实际 " + config.all().keySet());
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("configFiltersRemovedBlocksOnly: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 答案生成 / 校验
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void verifierDecryptDeterministic(GameTestHelper helper) {
        try {
            JsonObject challenge = PuzzleContainerConfig.defaultChallenge(
                    PuzzleContainerConfig.PuzzleKind.COMPUTER_DECRYPT);
            String first = PuzzleVerifier.expectedDecryptAnswer(7L, challenge);
            String second = PuzzleVerifier.expectedDecryptAnswer(7L, challenge);
            if (!first.equals(second)) {
                helper.fail("同 seed 的电脑解密答案应确定一致");
                return;
            }
            if (first.length() != 4) {
                helper.fail("默认 digits=4 时答案应为 4 位，实际 " + first.length());
                return;
            }
            boolean differs = false;
            for (long seed = 8L; seed < 30L; seed++) {
                if (!first.equals(PuzzleVerifier.expectedDecryptAnswer(seed, challenge))) {
                    differs = true;
                    break;
                }
            }
            if (!differs) {
                helper.fail("不同 seed 应产生不同答案");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("verifierDecryptDeterministic: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void verifierDecryptExplicitPassword(GameTestHelper helper) {
        try {
            JsonObject challenge = new JsonObject();
            challenge.addProperty("password", "0427");
            challenge.addProperty("digits", 4);
            String answer = PuzzleVerifier.expectedDecryptAnswer(123L, challenge);
            if (!"0427".equals(answer)) {
                helper.fail("challenge 显式给出 password 时应直接作为答案，实际 " + answer);
                return;
            }
            if (!PuzzleVerifier.verify(PuzzleContainerConfig.PuzzleKind.COMPUTER_DECRYPT, 123L, challenge, "0427")) {
                helper.fail("正确密码应校验通过");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("verifierDecryptExplicitPassword: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void verifierDecryptVerifyNormalization(GameTestHelper helper) {
        try {
            JsonObject challenge = new JsonObject();
            challenge.addProperty("password", "1357");
            PuzzleContainerConfig.PuzzleKind kind = PuzzleContainerConfig.PuzzleKind.COMPUTER_DECRYPT;
            if (!PuzzleVerifier.verify(kind, 1L, challenge, "1357")) {
                helper.fail("正确密码应校验通过");
                return;
            }
            if (!PuzzleVerifier.verify(kind, 1L, challenge, " 13 57 ")) {
                helper.fail("空白应被归一化掉");
                return;
            }
            if (PuzzleVerifier.verify(kind, 1L, challenge, "2468")) {
                helper.fail("错误密码不应校验通过");
                return;
            }
            if (PuzzleVerifier.verify(null, 1L, challenge, "1357")) {
                helper.fail("kind 为 null 时应返回 false");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("verifierDecryptVerifyNormalization: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void verifierLockPasswordAnswer(GameTestHelper helper) {
        try {
            JsonObject challenge = PuzzleContainerConfig.defaultChallenge(
                    PuzzleContainerConfig.PuzzleKind.SAFE_LOCK);
            challenge.addProperty("password", "delta");
            String answer = PuzzleVerifier.expectedLockAnswer(5L, challenge);
            if (!"DELTA".equals(answer)) {
                helper.fail("保险锁答案应为各列正确字符按列序拼接（DELTA），实际 " + answer);
                return;
            }
            if (!answer.equals(PuzzleVerifier.expectedLockAnswer(99L, challenge))) {
                helper.fail("保险锁答案只由密码决定，不同 seed 也应一致");
                return;
            }
            PuzzleContainerConfig.PuzzleKind kind = PuzzleContainerConfig.PuzzleKind.SAFE_LOCK;
            if (!PuzzleVerifier.verify(kind, 5L, challenge, "delta")) {
                helper.fail("正确密码（大小写不敏感）应校验通过");
                return;
            }
            if (PuzzleVerifier.verify(kind, 5L, challenge, "DELTX")) {
                helper.fail("错误密码不应校验通过");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("verifierLockPasswordAnswer: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void verifierLockSettingsFromChallenge(GameTestHelper helper) {
        try {
            JsonObject challenge = new JsonObject();
            JsonObject settings = new JsonObject();
            settings.addProperty("columns", 3);
            settings.addProperty("rows", 4);
            settings.addProperty("hint", "ALL");
            challenge.add("settings", settings);
            challenge.addProperty("password", "abc");
            var lockSettings = PuzzleVerifier.lockSettings(challenge);
            if (lockSettings.columns() != 3 || lockSettings.rows() != 4) {
                helper.fail("settings 子对象里的 columns/rows 应生效，实际 columns="
                        + lockSettings.columns() + " rows=" + lockSettings.rows());
                return;
            }
            if (!"ALL".equalsIgnoreCase(lockSettings.hint().name())) {
                helper.fail("settings 子对象里的 hint 应生效，实际 " + lockSettings.hint());
                return;
            }
            if (!"ABC".equals(PuzzleVerifier.lockPassword(challenge))) {
                helper.fail("link 密码应规整为大写，实际 " + PuzzleVerifier.lockPassword(challenge));
                return;
            }
            String answer = PuzzleVerifier.expectedLockAnswer(1L, challenge);
            if (answer.length() != 3) {
                helper.fail("columns=3 时答案应为 3 个字符，实际 " + answer);
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("verifierLockSettingsFromChallenge: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 会话时间数学（不依赖真实时钟）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void sessionTimeMath(GameTestHelper helper) {
        try {
            if (PuzzleSessionService.isExpired(FIXED_NOW, FIXED_NOW + PuzzleSessionService.SESSION_TIMEOUT_MS)) {
                helper.fail("恰好达到超时阈值时不应判定过期");
                return;
            }
            if (!PuzzleSessionService.isExpired(FIXED_NOW, FIXED_NOW + PuzzleSessionService.SESSION_TIMEOUT_MS + 1)) {
                helper.fail("超过超时阈值应判定过期");
                return;
            }
            if (PuzzleSessionService.attemptsAfterFailure(3) != 2) {
                helper.fail("失败一次后剩余次数应为 2");
                return;
            }
            if (PuzzleSessionService.attemptsAfterFailure(0) != 0) {
                helper.fail("剩余次数为 0 时应保持 0");
                return;
            }
            if (!PuzzleSessionService.isLocked(FIXED_NOW + 1, FIXED_NOW)) {
                helper.fail("lockout 未到期时应判定锁定");
                return;
            }
            if (PuzzleSessionService.isLocked(FIXED_NOW, FIXED_NOW)) {
                helper.fail("lockout 已到期时不应判定锁定");
                return;
            }
            if (PuzzleSessionService.lockoutUntil(FIXED_NOW, 60) != FIXED_NOW + 60_000L) {
                helper.fail("锁定时长换算错误");
                return;
            }
            if (PuzzleSessionService.lockoutUntil(FIXED_NOW, 0) != 0L) {
                helper.fail("锁定秒数为 0 时应返回 0（不锁）");
                return;
            }
            if (PuzzleSessionService.activeCount() != 0) {
                helper.fail("测试环境不应存在活跃会话");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("sessionTimeMath: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 方块实体：NBT 往返 / 容器格数
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void blockEntityNbtRoundTrip(GameTestHelper helper) {
        try {
            BlockPos pos = new BlockPos(1, 2, 3);
            PuzzleContainerBlockEntity be = new PuzzleContainerBlockEntity(pos, Blocks.AIR.defaultBlockState());
            be.setKind(PuzzleContainerConfig.PuzzleKind.SAFE_LOCK);
            be.setLootTable("factory_lockers");
            be.setSeed(12345L);
            be.setChallengeJson("{\"columns\":3}");
            be.setSearchedMask(0b101);
            be.addItem(new ItemStack(Items.STONE, 3));
            be.markLootGenerated();
            var tag = be.saveTagForTests();

            PuzzleContainerBlockEntity restored = new PuzzleContainerBlockEntity(pos, Blocks.AIR.defaultBlockState());
            restored.loadTagForTests(tag);
            if (restored.kind() != PuzzleContainerConfig.PuzzleKind.SAFE_LOCK) {
                helper.fail("NBT 往返后解谜类型不一致，实际 " + restored.kind());
                return;
            }
            if (!"factory_lockers".equals(restored.lootTable())) {
                helper.fail("NBT 往返后战利品表不一致");
                return;
            }
            if (restored.seed() != 12345L) {
                helper.fail("NBT 往返后种子不一致");
                return;
            }
            if (!"{\"columns\":3}".equals(restored.challengeJson())) {
                helper.fail("NBT 往返后挑战 JSON 不一致，实际 " + restored.challengeJson());
                return;
            }
            if (restored.searchedMask() != 0b101 || !restored.isLootGenerated()) {
                helper.fail("NBT 往返后搜索掩码/战利品生成标记不一致");
                return;
            }
            var snapshot = restored.contentsSnapshot();
            if (snapshot.get(0).getCount() != 3 || snapshot.get(0).getItem() != Items.STONE) {
                helper.fail("NBT 往返后物品内容不一致");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("blockEntityNbtRoundTrip: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void blockEntityContainerMathWithConfigSlots(GameTestHelper helper) {
        Path base = tempBase("slots");
        try {
            JsonObject json = new JsonObject();
            json.addProperty("version", 1);
            JsonObject containers = new JsonObject();
            JsonObject custom = new JsonObject();
            custom.addProperty("kind", "computer_decrypt");
            custom.addProperty("slots", 5);
            containers.add("test:computer_custom", custom);
            json.add("containers", containers);
            Path file = base.resolve(PuzzleContainerConfig.FILE_NAME);
            writeJson(file, json);
            PuzzleContainerConfig.reload(file);
            PuzzleContainerConfig.Entry entry = PuzzleContainerConfig.get()
                    .byBlock("test:computer_custom");
            if (entry == null || entry.slots() != 5) {
                helper.fail("临时配置注入后应读到 slots=5");
                return;
            }

            PuzzleContainerBlockEntity be = new PuzzleContainerBlockEntity(
                    BlockPos.ZERO, Blocks.AIR.defaultBlockState());
            if (be.getContainerSize() != 5) {
                helper.fail("容器格数应取配置 slots=5，实际 " + be.getContainerSize());
                return;
            }
            if (!be.isEmpty()) {
                helper.fail("新方块实体应为空容器");
                return;
            }
            int remainder = be.addItem(new ItemStack(Items.STONE, 7));
            if (remainder != 0) {
                helper.fail("5 格容器应能放下 1 组石头，剩 " + remainder);
                return;
            }
            if (be.getItem(0).getCount() != 7) {
                helper.fail("装入后第 0 格数量应为 7，实际 " + be.getItem(0).getCount());
                return;
            }
            be.removeItem(0, 2);
            if (be.getItem(0).getCount() != 5) {
                helper.fail("移除 2 个后应剩 5 个");
                return;
            }
            if (be.stillValid(null)) {
                helper.fail("level 为 null 时容器不应判定为可用");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("blockEntityContainerMathWithConfigSlots: " + e);
        } finally {
            cleanup(base);
        }
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    private static Path tempBase(String name) {
        try {
            Path build = Path.of("build");
            Files.createDirectories(build);
            return Files.createTempDirectory(build, "tmp-w5c-" + name + "-");
        } catch (IOException e) {
            throw new IllegalStateException("无法创建临时测试目录", e);
        }
    }

    private static void writeJson(Path file, JsonObject json) {
        try {
            Files.createDirectories(file.getParent());
        } catch (IOException e) {
            throw new IllegalStateException("无法创建目录 " + file.getParent(), e);
        }
        JsonConfigWriter.writeJsonNow(file, json);
    }

    private static void cleanup(Path base) {
        PuzzleContainerConfig.clearForTests();
        PuzzleSessionService.clearForTests();
        deleteTree(base);
    }

    private static void deleteTree(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(root)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 清理失败不影响断言
                }
            });
        } catch (IOException ignored) {
            // 清理失败不影响断言
        }
    }
}
