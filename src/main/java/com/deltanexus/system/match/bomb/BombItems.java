package com.deltanexus.system.match.bomb;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 爆破模式物品注册（0.6.0Beta / W4-C）。
 *
 * <p>本轮只注册两个<b>物品</b>：</p>
 *
 * <ul>
 *   <li>{@code deltanexus:c4}：C4 炸药（可堆叠 16）。下包成功后由服务端从手上消耗 1 个；
 *       C4 本身<b>不</b>对应方块/方块实体，倒计时与爆炸由 {@link BombService} 以“逻辑实体”
 *       （{@code BombEvent} + 世界侧爆炸）驱动。</li>
 *   <li>{@code deltanexus:pliers}：拆弹钳（不可堆叠）。持有它拆包走 {@code defuse_pliers_seconds}，
 *       否则走 {@code defuse_seconds}。</li>
 * </ul>
 *
 * <p><b>有意的范围收缩</b>：方案 §3.3 提到「{@code C4BlockEntity}（或附着实体，建议方块实体的
 * {@code tick()} 更省同步）」。0.6.0Beta 的 W4 选择<i>不注册方块与方块实体</i>——下包点只存在于
 * 服务端 {@link BombMatchInstance} 的回合状态里，客户端仅绘制 HUD（C4 倒计时/拆包进度）与粒子，
 * 世界不会真的出现一个可被破坏的方块。理由：</p>
 *
 * <ol>
 *   <li>爆破对局是<b>服务端权威</b>的短局，C4 生命周期（下包→40 秒→爆炸）完全能被
 *       {@code BombService.tick} 精确推进，不需要方块实体参与；</li>
 *   <li>避免方块实体在区块卸载/战局回收时的残留与跨维度同步问题；</li>
 *   <li>后续若要做“C4 可被射击/拆除方块实体”，只需新增方块与渲染，不影响 {@link BombService}
 *       与协议（{@code S2CBombStatePacket} 已带下包坐标与倒计时）。</li>
 * </ol>
 *
 * <p>注册入口由 Lead 在 {@code DeltaNexus} 构造器里统一调用 {@link #register(IEventBus)}。</p>
 */
public final class BombItems {

    /** 爆破物品的延迟注册器。 */
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, DeltaNexus.MODID);

    /** C4 炸药（最多堆叠 16；下包消耗 1 个）。 */
    public static final RegistryObject<Item> C4 = ITEMS.register("c4",
            () -> new Item(new Item.Properties().stacksTo(16)));

    /** 拆弹钳（不可堆叠；持有时拆包更快）。 */
    public static final RegistryObject<Item> PLIERS = ITEMS.register("pliers",
            () -> new Item(new Item.Properties().stacksTo(1)));

    private BombItems() {
    }

    /**
     * 把延迟注册器挂到 mod 事件总线（由 Lead 在 {@code DeltaNexus} 构造器里调用）。
     *
     * @param eventBus mod 事件总线
     */
    public static void register(IEventBus eventBus) {
        if (eventBus == null) {
            return;
        }
        ITEMS.register(eventBus);
    }
}
