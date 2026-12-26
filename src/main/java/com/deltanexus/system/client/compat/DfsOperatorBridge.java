package com.deltanexus.system.client.compat;

import com.deltanexus.system.compat.DfsCompat;
import com.deltanexus.system.compat.dfs.DfsLinkConfig;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DFS 干员数据的反射桥（16期）：本模组「干员」页读 DFS 的干员目录 / 当前选择 / 换角色，
 * 全部走反射，DFS 未安装或版本不匹配时静默返回空数据。
 *
 * <p>DFS 端入口（已用 {@code javap -p -c} 取证，见 {@code build/javap-dfs16/}）：</p>
 * <ul>
 *   <li>{@code com.rzy.dealt_force_skills.client.character.ClientCharacterSelectionState}：
 *       {@code selectionCatalog()} / {@code hasSelectedCharacter()} / {@code selectedCharacterId()} /
 *       {@code hasFreeReselection()} / {@code canSelect(CharacterDefinition)} /
 *       {@code blockedDescription(CharacterDefinition)} / {@code selectCharacter(String)}。</li>
 *   <li>{@code com.rzy.dealt_force_skills.character.ModCharacters.all()} 作目录兜底。</li>
 *   <li>浮木物品：{@code com.rzy.dealt_force_skills.registry.ModItems.DRIFTWOOD}（{@code RegistryObject}）。</li>
 * </ul>
 */
public final class DfsOperatorBridge {

    private static final String SEL = "com.rzy.dealt_force_skills.client.character.ClientCharacterSelectionState";
    private static final String CHARS = "com.rzy.dealt_force_skills.character.ModCharacters";
    private static final String ITEMS = "com.rzy.dealt_force_skills.registry.ModItems";
    private static final String DEF_CLS = "com.rzy.dealt_force_skills.character.CharacterDefinition";
    private static final String SKILL_CLS = "com.rzy.dealt_force_skills.character.SkillDefinition";
    private static final String SLOT_CLS = "com.rzy.dealt_force_skills.character.SkillSlot";

    /** 干员的一个技能（名字 / 描述都已解析成显示文本）。 */
    public record SkillInfo(String slot, String name, String description) {
    }

    /** 干员展示数据。{@code path} 是「战斗突击/corps」这类相对路径（用于拼 DFS 贴图）。 */
    public record OperatorInfo(String id, String path, String name, String roleKey, boolean selectable,
                               String blocked, List<SkillInfo> skills) {
    }

    private static boolean resolved;
    private static boolean resolveFailed;
    private static Method mCatalog;
    private static Method mHasSelected;
    private static Method mSelectedId;
    private static Method mHasFree;
    private static Method mCanSelect;
    private static Method mBlocked;
    private static Method mSelect;
    private static Method mSpectator;
    private static Method mAllChars;
    private static Method mDefId;
    private static Method mDefName;
    private static Method mDefRoleKey;
    private static Method mDefSkills;
    private static Method mSkillSlot;
    private static Method mSkillSlotName;
    private static Method mSkillName;
    private static Method mSkillDesc;

    private static boolean driftwoodResolved;
    private static Item driftwood;

    private DfsOperatorBridge() {
    }

    /** 是否可用（装了 DFS 且没禁用 DFS 特勤处/换角色界面）。 */
    public static boolean available() {
        try {
            return DfsCompat.isLoaded() && !DfsLinkConfig.specialOpsDisabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean resolve() {
        if (resolved) {
            return !resolveFailed;
        }
        resolved = true;
        try {
            Class<?> sel = Class.forName(SEL);
            Class<?> defCls = Class.forName(DEF_CLS);
            Class<?> skill = Class.forName(SKILL_CLS);
            Class<?> slot = Class.forName(SLOT_CLS);
            Class<?> chars = Class.forName(CHARS);
            mCatalog = sel.getMethod("selectionCatalog");
            mHasSelected = sel.getMethod("hasSelectedCharacter");
            mSelectedId = sel.getMethod("selectedCharacterId");
            mHasFree = sel.getMethod("hasFreeReselection");
            mSelect = sel.getMethod("selectCharacter", String.class);
            mSpectator = sel.getMethod("isLocalPlayerSpectator");
            mCanSelect = sel.getMethod("canSelect", defCls);
            mBlocked = sel.getMethod("blockedDescription", defCls);
            mAllChars = chars.getMethod("all");
            mDefId = defCls.getMethod("id");
            mDefName = defCls.getMethod("displayName");
            mDefRoleKey = defCls.getMethod("roleTranslationKey");
            mDefSkills = defCls.getMethod("skills");
            mSkillSlot = skill.getMethod("slot");
            mSkillName = skill.getMethod("displayName");
            mSkillDesc = skill.getMethod("displayDescription");
            mSkillSlotName = slot.getMethod("name");
            return true;
        } catch (Throwable ignored) {
            resolveFailed = true;
            return false;
        }
    }

    /** 当前选中的干员 id；没有选择时返回 {@code null}。 */
    public static String selectedId() {
        if (!resolve()) {
            return null;
        }
        try {
            Object v = mSelectedId.invoke(null);
            return v instanceof String s && !s.isEmpty() ? s : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean hasSelected() {
        if (!resolve()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(mHasSelected.invoke(null));
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean hasFreeReselection() {
        if (!resolve()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(mHasFree.invoke(null));
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isSpectator() {
        if (!resolve()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(mSpectator.invoke(null));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 发送换干员请求（DFS 客户端校验 + 发 C2S_SelectCharacter；浮木由服务端扣）。 */
    public static void select(String id) {
        if (id == null || !resolve()) {
            return;
        }
        try {
            mSelect.invoke(null, id);
        } catch (Throwable ignored) {
            // DFS 版本不匹配时静默
        }
    }

    public static boolean isCreative() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.player != null && mc.player.getAbilities().instabuild;
    }

    /** 换干员是否要消耗浮木（已有选择、没有免费重选、非创造）。 */
    public static boolean needsDriftwood() {
        return hasSelected() && !hasFreeReselection() && !isCreative();
    }

    /** 背包 / 副手是否带着 DFS 的浮木。 */
    public static boolean hasDriftwood() {
        Item item = driftwood();
        Minecraft mc = Minecraft.getInstance();
        if (item == null || mc == null || mc.player == null) {
            return false;
        }
        LocalPlayer player = mc.player;
        for (ItemStack stack : player.getInventory().items) {
            if (!stack.isEmpty() && stack.is(item)) {
                return true;
            }
        }
        ItemStack off = player.getOffhandItem();
        return !off.isEmpty() && off.is(item);
    }

    private static Item driftwood() {
        if (driftwoodResolved) {
            return driftwood;
        }
        driftwoodResolved = true;
        try {
            Class<?> items = Class.forName(ITEMS);
            Field field = items.getField("DRIFTWOOD");
            Object holder = field.get(null);
            if (holder != null) {
                Object got = holder.getClass().getMethod("get").invoke(holder);
                if (got instanceof Item item) {
                    driftwood = item;
                }
            }
        } catch (Throwable ignored) {
            driftwood = null;
        }
        return driftwood;
    }

    /** 读 DFS 干员目录（优先服务端同步的 selectionCatalog；为空时退回 ModCharacters.all）。 */
    public static List<OperatorInfo> catalog() {
        List<OperatorInfo> out = new ArrayList<>();
        if (!resolve()) {
            return out;
        }
        try {
            Map<String, Object> defs = new LinkedHashMap<>();
            try {
                Object branches = mCatalog.invoke(null);
                if (branches instanceof Iterable<?> bit) {
                    for (Object branch : bit) {
                        try {
                            Object chars = branch.getClass().getMethod("characters").invoke(branch);
                            if (chars instanceof Iterable<?> cit) {
                                for (Object def : cit) {
                                    collect(defs, def);
                                }
                            }
                        } catch (Throwable ignored) {
                            // 单分支异常不影响其它分支
                        }
                    }
                }
            } catch (Throwable ignored) {
                // 目录还没同步，走下面的兜底
            }
            if (defs.isEmpty()) {
                Object all = mAllChars.invoke(null);
                if (all instanceof Collection<?> col) {
                    for (Object def : col) {
                        collect(defs, def);
                    }
                }
            }
            for (Map.Entry<String, Object> entry : defs.entrySet()) {
                out.add(describe(entry.getKey(), entry.getValue()));
            }
        } catch (Throwable ignored) {
            // 返回已解析到的部分
        }
        return out;
    }

    private static void collect(Map<String, Object> defs, Object def) {
        if (def == null) {
            return;
        }
        try {
            Object id = mDefId.invoke(def);
            if (id instanceof String s && !s.isEmpty()) {
                defs.putIfAbsent(s, def);
            }
        } catch (Throwable ignored) {
            // 跳过坏条目
        }
    }

    private static OperatorInfo describe(String id, Object def) {
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        String name = component(mDefName, def, id);
        String roleKey = "";
        try {
            Object r = mDefRoleKey.invoke(def);
            if (r instanceof String s) {
                roleKey = s;
            }
        } catch (Throwable ignored) {
            // 没有翻译键
        }
        boolean selectable = true;
        try {
            Object r = mCanSelect.invoke(null, def);
            if (r instanceof Boolean b) {
                selectable = b;
            }
        } catch (Throwable ignored) {
            // 视为可选
        }
        String blocked = "";
        if (!selectable) {
            try {
                Object r = mBlocked.invoke(null, def);
                if (r instanceof Component c) {
                    blocked = c.getString();
                }
            } catch (Throwable ignored) {
                // 没有原因文本
            }
        }
        List<SkillInfo> skills = new ArrayList<>();
        try {
            Object sk = mDefSkills.invoke(def);
            if (sk instanceof Iterable<?> sit) {
                for (Object s : sit) {
                    String slotName = "";
                    try {
                        Object slotObj = mSkillSlot.invoke(s);
                        if (slotObj != null) {
                            slotName = String.valueOf(mSkillSlotName.invoke(slotObj));
                        }
                    } catch (Throwable ignored) {
                        // 无槽位
                    }
                    skills.add(new SkillInfo(slotName, component(mSkillName, s, ""),
                            component(mSkillDesc, s, "")));
                }
            }
        } catch (Throwable ignored) {
            // 没有技能列表
        }
        return new OperatorInfo(id, path, name, roleKey, selectable, blocked, skills);
    }

    private static String component(Method method, Object target, String fallback) {
        try {
            Object r = method.invoke(target);
            if (r instanceof Component c) {
                String s = c.getString();
                if (s != null && !s.isEmpty()) {
                    return s;
                }
            }
        } catch (Throwable ignored) {
            // 用兜底
        }
        return fallback;
    }
}
