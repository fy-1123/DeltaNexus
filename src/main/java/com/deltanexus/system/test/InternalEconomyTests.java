package com.deltanexus.system.test;

import com.deltanexus.system.config.ModConfig;
import com.deltanexus.system.server.CurrencyManager;
import com.deltanexus.system.server.InternalEconomy;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * 模组内置 N币（{@code nexus} / {@link InternalEconomy}）的回归测试。
 *
 * <p>钉住四件事：</p>
 * <ol>
 *   <li>余额全程按 {@code long} 走，超过 int 上限也<b>不截断</b>；溢出与负数被拒绝且余额不变。</li>
 *   <li>写盘 + 回读后重新绑定同一文件，long 余额仍一致（持久化往返）。</li>
 *   <li>转账是同一事务：余额不足 / 溢出 / 转给自己都整体拒绝，任何一方余额不变。</li>
 *   <li>{@link CurrencyManager} 在 {@code currency_type = nexus} 时读写的就是这套余额。</li>
 * </ol>
 */
public final class InternalEconomyTests {

    /** GameTest 需要可实例化的公开构造器。 */
    public InternalEconomyTests() {
    }

    /** 注册到 GameTest 注册表（由 {@code DeltaNexus} 构造器接线）。 */
    public static void register() {
        GameTestRegistry.register(InternalEconomyTests.class);
    }

    private static Path tempFile(String name) {
        try {
            Path dir = Path.of("build").resolve("tmp-econ-" + name + "-" + System.nanoTime());
            Files.createDirectories(dir);
            return dir.resolve("economy.json");
        } catch (IOException e) {
            throw new RuntimeException("创建临时目录失败：" + e.getMessage(), e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void econ_longBalanceOverIntRangeAndPersists(GameTestHelper helper) {
        UUID a = UUID.randomUUID();
        Path file = tempFile("long");
        try {
            InternalEconomy.resetForTests();
            InternalEconomy.bindForTests(file);

            if (!InternalEconomy.add(a, 5_000_000_000L)) {
                helper.fail("加 5,000,000,000 应成功");
                return;
            }
            if (InternalEconomy.get(a) != 5_000_000_000L) {
                helper.fail("long 余额被截断，实际 " + InternalEconomy.get(a));
                return;
            }
            if (InternalEconomy.add(a, Long.MAX_VALUE)) {
                helper.fail("溢出加的余额必须被拒绝");
                return;
            }
            if (InternalEconomy.get(a) != 5_000_000_000L) {
                helper.fail("溢出拒绝后余额应不变，实际 " + InternalEconomy.get(a));
                return;
            }
            if (InternalEconomy.add(a, -1L)) {
                helper.fail("负数加余额必须被拒绝");
                return;
            }
            if (!InternalEconomy.add(a, 2_000_000_000L) || InternalEconomy.get(a) != 7_000_000_000L) {
                helper.fail("应累加到 7,000,000,000，实际 " + InternalEconomy.get(a));
                return;
            }
            if (!InternalEconomy.subtract(a, 500_000_001L) || InternalEconomy.get(a) != 6_499_999_999L) {
                helper.fail("扣除后应为 6,499,999,999，实际 " + InternalEconomy.get(a));
                return;
            }
            if (InternalEconomy.subtract(a, 6_499_999_999L + 1L)) {
                helper.fail("余额不足的扣除必须被拒绝");
                return;
            }

            // 回读磁盘：清空内存后重新绑定同一个文件
            InternalEconomy.resetForTests();
            InternalEconomy.bindForTests(file);
            if (!InternalEconomy.isReady()) {
                helper.fail("重新绑定后应就绪");
                return;
            }
            if (InternalEconomy.get(a) != 6_499_999_999L) {
                helper.fail("重载后 long 余额不一致，实际 " + InternalEconomy.get(a));
                return;
            }
            if (!InternalEconomy.subtract(a, 6_499_999_999L) || InternalEconomy.get(a) != 0L) {
                helper.fail("扣到 0 后余额应为 0，实际 " + InternalEconomy.get(a));
                return;
            }
            helper.succeed();
        } finally {
            InternalEconomy.resetForTests();
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void econ_transferAtomicAndOverflowSafe(GameTestHelper helper) {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        Path file = tempFile("transfer");
        try {
            InternalEconomy.resetForTests();
            InternalEconomy.bindForTests(file);
            if (!InternalEconomy.set(a, 3_000_000_000L)) {
                helper.fail("set 3,000,000,000 应成功");
                return;
            }
            if (!InternalEconomy.transfer(a, b, 1_500_000_000L)) {
                helper.fail("转账 1,500,000,000 应成功");
                return;
            }
            if (InternalEconomy.get(a) != 1_500_000_000L || InternalEconomy.get(b) != 1_500_000_000L) {
                helper.fail("转账后余额不对：a=" + InternalEconomy.get(a) + " b=" + InternalEconomy.get(b));
                return;
            }
            if (InternalEconomy.transfer(a, b, 2_000_000_000L)) {
                helper.fail("余额不足的转账必须被拒绝");
                return;
            }
            if (InternalEconomy.get(a) != 1_500_000_000L || InternalEconomy.get(b) != 1_500_000_000L) {
                helper.fail("拒绝的转账不应改变任何一方余额");
                return;
            }
            if (InternalEconomy.transfer(a, a, 1L) || InternalEconomy.transfer(a, b, -1L)) {
                helper.fail("转给自己 / 负数转账必须被拒绝");
                return;
            }
            if (!InternalEconomy.set(b, Long.MAX_VALUE)) {
                helper.fail("set Long.MAX_VALUE 应成功");
                return;
            }
            if (InternalEconomy.transfer(a, b, 1L)) {
                helper.fail("收款方溢出时转账必须被拒绝");
                return;
            }
            if (InternalEconomy.get(a) != 1_500_000_000L || InternalEconomy.get(b) != Long.MAX_VALUE) {
                helper.fail("溢出拒绝后双方余额应不变");
                return;
            }
            helper.succeed();
        } finally {
            InternalEconomy.resetForTests();
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void econ_toleratesInvalidEntriesInFile(GameTestHelper helper) {
        UUID valid = UUID.randomUUID();
        UUID negative = UUID.randomUUID();
        UUID garbage = UUID.randomUUID();
        Path file = tempFile("invalid");
        try {
            String json = "{\"version\":1,\"balances\":{"
                    + "\"" + valid + "\":\"3000000000\","
                    + "\"" + negative + "\":-5,"
                    + "\"" + garbage + "\":\"abc\","
                    + "\"not-a-uuid\":10}}";
            Files.writeString(file, json, StandardCharsets.UTF_8);

            InternalEconomy.resetForTests();
            InternalEconomy.bindForTests(file);
            if (!InternalEconomy.isReady()) {
                helper.fail("文件含无效条目时仍应就绪（忽略无效条目）");
                return;
            }
            if (InternalEconomy.get(valid) != 3_000_000_000L) {
                helper.fail("有效 long 条目应被读入，实际 " + InternalEconomy.get(valid));
                return;
            }
            if (InternalEconomy.get(negative) != 0L || InternalEconomy.get(garbage) != 0L) {
                helper.fail("负值 / 非数字条目应被忽略（按 0 处理）");
                return;
            }
            helper.succeed();
        } catch (IOException e) {
            helper.fail("写临时文件失败：" + e.getMessage());
        } finally {
            InternalEconomy.resetForTests();
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void econ_currencyManagerUsesNexus(GameTestHelper helper) {
        String oldType = ModConfig.currencyType();
        Path file = tempFile("manager");
        try {
            InternalEconomy.resetForTests();
            InternalEconomy.bindForTests(file);
            ModConfig.CURRENCY_TYPE.set(InternalEconomy.CURRENCY_ID);

            if (!InternalEconomy.CURRENCY_ID.equals(CurrencyManager.type())) {
                helper.fail("currency_type 应为 nexus，实际 " + CurrencyManager.type());
                return;
            }
            if (!CurrencyManager.isUsable()) {
                helper.fail("N币存储已绑定时 isUsable 应为 true");
                return;
            }
            ServerLevel level = helper.getLevel();
            ServerPlayer player = new ServerPlayer(level.getServer(), level,
                    new GameProfile(UUID.randomUUID(), "test-econ-player"));
            if (CurrencyManager.getBalance(player) != 0L) {
                helper.fail("新玩家 N币 余额应为 0");
                return;
            }
            if (!CurrencyManager.pay(player, 4_000_000_000L)) {
                helper.fail("N币收款 4,000,000,000 应成功");
                return;
            }
            if (CurrencyManager.getBalance(player) != 4_000_000_000L) {
                helper.fail("N币余额被截断，实际 " + CurrencyManager.getBalance(player));
                return;
            }
            if (CurrencyManager.canAfford(player, 4_000_000_001L)) {
                helper.fail("余额不足时 canAfford 应为 false");
                return;
            }
            if (!CurrencyManager.spend(player, 1_000_000_001L)
                    || CurrencyManager.getBalance(player) != 2_999_999_999L) {
                helper.fail("扣款后应为 2,999,999,999，实际 " + CurrencyManager.getBalance(player));
                return;
            }
            if (CurrencyManager.spend(player, 5_000_000_000L)
                    || CurrencyManager.getBalance(player) != 2_999_999_999L) {
                helper.fail("余额不足的扣款必须失败且余额不变");
                return;
            }
            InternalEconomy.resetForTests();
            if (CurrencyManager.isUsable()) {
                helper.fail("余额存储解绑后 nexus 应视为不可用");
                return;
            }
            helper.succeed();
        } finally {
            ModConfig.CURRENCY_TYPE.set(oldType);
            InternalEconomy.resetForTests();
        }
    }
}
