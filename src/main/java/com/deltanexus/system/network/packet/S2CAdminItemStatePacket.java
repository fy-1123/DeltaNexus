package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ClientPacketRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * S2C：管理员物品属性后台的当前物品状态快照（0.6.14）。
 *
 * <p>每次「查询某个物品」或「提交一次修改」之后服务端回一份全量快照：尺寸、装备容器、
 * 交易分类、该物品已上架的商品，以及本次操作的结果提示。客户端只存最近一份，
 * 界面打开时先发查询包，收到后自动重画。</p>
 */
public final class S2CAdminItemStatePacket {

    /** 交易分类（id + 显示名）。 */
    public record Cat(String id, String name) {
    }

    /** 已上架商品摘要。 */
    public record Good(String id, String displayName, boolean enabled) {
    }

    public static final int MAX_ID = 128;
    public static final int MAX_NAME = 128;
    public static final int MAX_MESSAGE = 128;
    public static final int MAX_ARG = 256;
    public static final int MAX_KIND = 16;
    public static final int MAX_CATEGORIES = 64;
    public static final int MAX_GOODS = 64;
    public static final int MAX_NBT = 8192;

    public final boolean ok;
    public final String messageKey;
    public final String messageArg;
    /** 规范化后的物品/物品 id（空串 = 无法解析）。 */
    public final String itemId;
    /** 本次查询/操作的目标变体模板（SNBT，空串 = 物品级）。 */
    public final String nbt;
    /** 物品是否真实存在（不是 air）。 */
    public final boolean itemValid;
    public final int sizeW;
    public final int sizeH;
    /** 尺寸是否为管理员自定义（false = 走内置规则/默认 1x1）。 */
    public final boolean sizeCustom;
    /** 装备类型 id（rig / backpack）；空串 = 未登记。 */
    public final String gearKind;
    public final int gearW;
    public final int gearH;
    public final List<Cat> categories;
    public final List<Good> goods;
    public final long suggestedPrice;

    public S2CAdminItemStatePacket(boolean ok, String messageKey, String messageArg,
                                   String itemId, String nbt, boolean itemValid,
                                   int sizeW, int sizeH, boolean sizeCustom,
                                   String gearKind, int gearW, int gearH,
                                   List<Cat> categories, List<Good> goods, long suggestedPrice) {
        this.ok = ok;
        this.messageKey = clamp(messageKey, MAX_MESSAGE);
        this.messageArg = clamp(messageArg, MAX_ARG);
        this.itemId = clamp(itemId, MAX_ID);
        this.nbt = clamp(nbt, MAX_NBT);
        this.itemValid = itemValid;
        this.sizeW = sizeW;
        this.sizeH = sizeH;
        this.sizeCustom = sizeCustom;
        this.gearKind = clamp(gearKind, MAX_KIND);
        this.gearW = gearW;
        this.gearH = gearH;
        List<Cat> cats = new ArrayList<>();
        if (categories != null) {
            for (Cat cat : categories) {
                if (cat == null) {
                    continue;
                }
                cats.add(new Cat(clamp(cat.id(), MAX_ID), clamp(cat.name(), MAX_NAME)));
                if (cats.size() >= MAX_CATEGORIES) {
                    break;
                }
            }
        }
        this.categories = List.copyOf(cats);
        List<Good> gs = new ArrayList<>();
        if (goods != null) {
            for (Good g : goods) {
                if (g == null) {
                    continue;
                }
                gs.add(new Good(clamp(g.id(), MAX_ID), clamp(g.displayName(), MAX_NAME), g.enabled()));
                if (gs.size() >= MAX_GOODS) {
                    break;
                }
            }
        }
        this.goods = List.copyOf(gs);
        this.suggestedPrice = Math.max(1L, suggestedPrice);
    }

    private static String clamp(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    public boolean ok() {
        return this.ok;
    }

    public String messageKey() {
        return this.messageKey;
    }

    public String messageArg() {
        return this.messageArg;
    }

    public String itemId() {
        return this.itemId;
    }

    /** 目标变体模板（SNBT，空串 = 物品级）。 */
    public String nbt() {
        return this.nbt;
    }

    public boolean itemValid() {
        return this.itemValid;
    }

    public int sizeW() {
        return this.sizeW;
    }

    public int sizeH() {
        return this.sizeH;
    }

    public boolean sizeCustom() {
        return this.sizeCustom;
    }

    public String gearKind() {
        return this.gearKind;
    }

    public int gearW() {
        return this.gearW;
    }

    public int gearH() {
        return this.gearH;
    }

    public List<Cat> categories() {
        return this.categories;
    }

    public List<Good> goods() {
        return this.goods;
    }

    public long suggestedPrice() {
        return this.suggestedPrice;
    }

    public static void encode(S2CAdminItemStatePacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.ok);
        buf.writeUtf(msg.messageKey, MAX_MESSAGE);
        buf.writeUtf(msg.messageArg, MAX_ARG);
        buf.writeUtf(msg.itemId, MAX_ID);
        buf.writeUtf(msg.nbt, MAX_NBT);
        buf.writeBoolean(msg.itemValid);
        buf.writeVarInt(msg.sizeW);
        buf.writeVarInt(msg.sizeH);
        buf.writeBoolean(msg.sizeCustom);
        buf.writeUtf(msg.gearKind, MAX_KIND);
        buf.writeVarInt(msg.gearW);
        buf.writeVarInt(msg.gearH);
        buf.writeVarInt(msg.categories.size());
        for (Cat cat : msg.categories) {
            buf.writeUtf(cat.id(), MAX_ID);
            buf.writeUtf(cat.name(), MAX_NAME);
        }
        buf.writeVarInt(msg.goods.size());
        for (Good g : msg.goods) {
            buf.writeUtf(g.id(), MAX_ID);
            buf.writeUtf(g.displayName(), MAX_NAME);
            buf.writeBoolean(g.enabled());
        }
        buf.writeLong(msg.suggestedPrice);
    }

    public static S2CAdminItemStatePacket decode(FriendlyByteBuf buf) {
        boolean ok = buf.readBoolean();
        String messageKey = buf.readUtf(MAX_MESSAGE);
        String messageArg = buf.readUtf(MAX_ARG);
        String itemId = buf.readUtf(MAX_ID);
        String nbt = buf.readUtf(MAX_NBT);
        boolean itemValid = buf.readBoolean();
        int sizeW = buf.readVarInt();
        int sizeH = buf.readVarInt();
        boolean sizeCustom = buf.readBoolean();
        String gearKind = buf.readUtf(MAX_KIND);
        int gearW = buf.readVarInt();
        int gearH = buf.readVarInt();
        int catCount = Math.min(buf.readVarInt(), MAX_CATEGORIES);
        List<Cat> cats = new ArrayList<>(catCount);
        for (int i = 0; i < catCount; i++) {
            cats.add(new Cat(buf.readUtf(MAX_ID), buf.readUtf(MAX_NAME)));
        }
        int goodCount = Math.min(buf.readVarInt(), MAX_GOODS);
        List<Good> gs = new ArrayList<>(goodCount);
        for (int i = 0; i < goodCount; i++) {
            gs.add(new Good(buf.readUtf(MAX_ID), buf.readUtf(MAX_NAME), buf.readBoolean()));
        }
        long suggestedPrice = buf.readLong();
        return new S2CAdminItemStatePacket(ok, messageKey, messageArg, itemId, nbt, itemValid,
                sizeW, sizeH, sizeCustom, gearKind, gearW, gearH, cats, gs, suggestedPrice);
    }

    public static void handle(S2CAdminItemStatePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientPacketRegistry.dispatch(msg));
    }
}
