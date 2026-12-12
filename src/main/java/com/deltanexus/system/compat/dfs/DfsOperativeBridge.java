package com.deltanexus.system.compat.dfs;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Delta Force Skills 人机（干员）反射桥（B14-B，用户 m21880）。
 *
 * <p><b>为什么单独一个桥而不是塞进 {@link com.deltanexus.system.compat.DfsCompat}</b>：
 * {@code DfsCompat} 管的是「读玩家状态」（体力/干员 id/技能重置），全是只读的小入口；
 * 本类要<b>造实体</b>并<b>改实体属性</b>，语义完全不同（有副作用、会往世界里塞东西），
 * 而且只在「装了 DFS 且战局开了人机填充」时才会被走到。分开之后，
 * {@code DfsCompat} 的失败降级不受影响。</p>
 *
 * <p><b>零编译期依赖</b>：DFS 是软依赖（{@code mods.toml} 里 {@code mandatory=false}），
 * 本类<b>禁止</b> import 任何 {@code com.rzy.dealt_force_skills.*}，全部走
 * {@link Class#forName(String)} + 反射。DFS 未安装时 {@link #isLoaded()} 为 {@code false}，
 * 所有方法返回安全值，<b>任何情况下都不抛异常</b>。</p>
 *
 * <p><b>造人机的权威顺序</b>（照 DFS 自己的 {@code /operative summon} 抄的，字节码实测）：</p>
 * <ol>
 *   <li>{@code ModEntities.OPERATIVE.get().create(ServerLevel)}</li>
 *   <li>{@code entity.moveTo(x, y, z, yaw, 0.0F)}</li>
 *   <li>{@code entity.setCharacter(characterId)}（返回 false 就放弃，DFS 自己也是这么处理的）</li>
 *   <li>{@code entity.setOwnerUUID(owner)} + {@code OperativeLoadout.equip(entity)}</li>
 *   <li>{@code ServerLevel.addFreshEntity(entity)}</li>
 * </ol>
 * <p>本类在这五步之间额外插了一步：{@code setHostileTo(阵营标记)}（见 {@link #spawn}）与
 * 属性倍率（见 {@link #applyDifficulty}）。</p>
 *
 * <p><b>★ 为什么 {@code moveTo} 而不是 {@code setPos}</b>：DFS 的 {@code summon} 用的就是
 * {@code moveTo}，且实体还没进世界（{@code addFreshEntity} 之前），此时没有 {@code resetPosition}
 * 的连接对象问题（那条约束针对的是 GameTest 里的<b>假玩家</b>，不是新建实体）。</p>
 */
public final class DfsOperativeBridge {

    /** DFS 模组 id。 */
    public static final String MOD_ID = "dealt_force_skills";

    private static final String CLASS_MOD_ENTITIES =
            "com.rzy.dealt_force_skills.registry.ModEntities";
    private static final String CLASS_OPERATIVE_ENTITY =
            "com.rzy.dealt_force_skills.entity.OperativeEntity";
    private static final String CLASS_NATIVE_SKILLS =
            "com.rzy.dealt_force_skills.ai.operative.NativeOperativeSkills";
    private static final String CLASS_LOADOUT =
            "com.rzy.dealt_force_skills.ai.operative.OperativeLoadout";

    /** 干员 id 的命名空间前缀（DFS 的 id 形如 {@code dealt_force_skills:engineer/sineva}）。 */
    public static final String CHARACTER_NAMESPACE = "dealt_force_skills:";

    /** 属性键 → 原版属性的映射（键名与 DFS {@code operatives.*} 配置键一致，便于管理员对照）。 */
    private static final Map<String, Attribute> ATTRIBUTE_KEYS = Map.of(
            "max_health", Attributes.MAX_HEALTH,
            "armor", Attributes.ARMOR,
            "armor_toughness", Attributes.ARMOR_TOUGHNESS,
            "attack_damage", Attributes.ATTACK_DAMAGE,
            "movement_speed", Attributes.MOVEMENT_SPEED,
            "follow_range", Attributes.FOLLOW_RANGE,
            "knockback_resistance", Attributes.KNOCKBACK_RESISTANCE);

    private static final AtomicBoolean WARNED = new AtomicBoolean(false);

    private static volatile Boolean loaded;
    private static volatile boolean resolveFailed;

    private static volatile Object operativeRegistryObject;
    private static volatile Method registryObjectGet;
    private static volatile Method entityTypeCreate;
    private static volatile Method setCharacter;
    private static volatile Method setOwnerUuid;
    private static volatile Method setHostileTo;
    private static volatile Method equip;
    private static volatile Method nativeSupports;
    private static volatile Method nativeCharacterIds;
    private static volatile Method nativeCreate;

    /** 可当人机的干员 id 缓存（DFS 注册表在运行期不变，一次解析够用）。 */
    private static volatile Set<String> supportedCharacters;

    private DfsOperativeBridge() {
    }

    // ------------------------------------------------------------------
    // 安装探测
    // ------------------------------------------------------------------

    /**
     * @return DFS 是否已安装且人机相关入口全部解析成功
     */
    public static boolean isLoaded() {
        Boolean cached = loaded;
        if (cached != null) {
            return cached;
        }
        synchronized (DfsOperativeBridge.class) {
            if (loaded != null) {
                return loaded;
            }
            boolean ok = resolve();
            loaded = ok;
            return ok;
        }
    }

    // ------------------------------------------------------------------
    // 干员清单
    // ------------------------------------------------------------------

    /**
     * @return DFS 里<b>能当人机</b>的干员 id 集合（{@code NativeOperativeSkills.characterIds()}）；
     *         未安装 DFS 时为空集
     */
    public static Set<String> supportedCharacters() {
        Set<String> cached = supportedCharacters;
        if (cached != null) {
            return cached;
        }
        if (!isLoaded()) {
            return Set.of();
        }
        synchronized (DfsOperativeBridge.class) {
            if (supportedCharacters != null) {
                return supportedCharacters;
            }
            try {
                Object value = nativeCharacterIds.invoke(null);
                Set<String> parsed = new LinkedHashSet<>();
                if (value instanceof Collection<?> collection) {
                    for (Object item : collection) {
                        if (item instanceof String id && !id.isBlank()) {
                            parsed.add(id.trim());
                        }
                    }
                }
                supportedCharacters = Set.copyOf(parsed);
                return supportedCharacters;
            } catch (Throwable t) {
                warnOnce("读取 DFS 可当人机的干员清单失败，人机填充降级跳过", t);
                supportedCharacters = Set.of();
                return supportedCharacters;
            }
        }
    }

    /**
     * 把预设里写的干员标识解析成 DFS 认的完整 id。
     *
     * <p>接受三种写法：完整 id（{@code dealt_force_skills:engineer/sineva}）、
     * 带角色段的相对路径（{@code engineer/sineva}）、裸名字（{@code sineva}）。</p>
     *
     * @param raw 预设里的 {@code character} 字段（可为 null）
     * @return DFS 认的完整 id；解析不到返回 {@code null}（调用方应回落到「让 DFS 自己挑」）
     */
    @Nullable
    public static String resolveCharacterId(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.trim();
        Set<String> known = supportedCharacters();
        if (known.contains(text)) {
            return text;
        }
        String withNamespace = text.contains(":") ? text : CHARACTER_NAMESPACE + text;
        if (known.contains(withNamespace)) {
            return withNamespace;
        }
        // 裸名字：在已知清单里按「id 最后一段」匹配（engineer/sineva 的最后一段是 sineva）
        String needle = text.toLowerCase(Locale.ROOT);
        String matched = null;
        for (String id : known) {
            int slash = id.lastIndexOf('/');
            String tail = slash >= 0 ? id.substring(slash + 1) : id;
            if (tail.toLowerCase(Locale.ROOT).equals(needle)) {
                if (matched != null) {
                    // 多个角色段下有同名干员（如 assault/corps 与 special/corps）→ 有歧义，不猜。
                    return null;
                }
                matched = id;
            }
        }
        return matched;
    }

    // ------------------------------------------------------------------
    // 造人机
    // ------------------------------------------------------------------

    /**
     * 在指定位置造一个 DFS 干员人机并放进世界。
     *
     * @param level       目标维度（不能为 null）
     * @param characterId 干员 id（已由 {@link #resolveCharacterId} 解析；null = 让 DFS 自己挑）
     * @param x           X 坐标
     * @param y           Y 坐标
     * @param z           Z 坐标
     * @param yaw         朝向
     * @param owner       主人 UUID（决定「谁的人机」；null = 不设）
     * @param hostileTo   <b>阵营标记</b>：同标记的人机互不打，不同标记互相敌对（null = 打所有人）
     * @return 造出来的实体；失败返回 {@code null}（已记日志）
     */
    @Nullable
    public static Entity spawn(ServerLevel level,
                               @Nullable String characterId,
                               double x, double y, double z, float yaw,
                               @Nullable UUID owner,
                               @Nullable UUID hostileTo) {
        if (level == null || level.isClientSide) {
            return null;
        }
        if (!isLoaded()) {
            return null;
        }
        try {
            Object registryObject = operativeRegistryObject;
            Object entityType = registryObjectGet.invoke(registryObject);
            if (entityType == null) {
                warnOnce("DFS 的 OperativeEntity 类型未注册，人机填充跳过", null);
                return null;
            }
            Object created = entityTypeCreate.invoke(entityType, level);
            if (!(created instanceof Entity entity)) {
                warnOnce("DFS 的 OperativeEntity 创建失败（create 返回 null）", null);
                return null;
            }
            entity.moveTo(x, y, z, yaw, 0.0F);
            if (characterId != null && !characterId.isBlank()) {
                Object accepted = setCharacter.invoke(entity, characterId);
                if (!(accepted instanceof Boolean ok) || !ok) {
                    // DFS 自己遇到不支持的干员也是直接放弃，不强行塞一个默认干员。
                    DeltaNexus.LOGGER.warn("[DN][人机] DFS 拒绝干员 {}，该人机跳过", characterId);
                    return null;
                }
            }
            if (owner != null) {
                setOwnerUuid.invoke(entity, owner);
            }
            if (hostileTo != null) {
                setHostileTo.invoke(entity, hostileTo);
            }
            equip.invoke(null, entity);
            if (!level.addFreshEntity(entity)) {
                DeltaNexus.LOGGER.warn("[DN][人机] 维度 {} 拒绝生成人机（addFreshEntity 返回 false）",
                        level.dimension().location());
                return null;
            }
            return entity;
        } catch (Throwable t) {
            warnOnce("生成 DFS 人机失败，本局人机填充中断", t);
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 难度（属性倍率）
    // ------------------------------------------------------------------

    /**
     * 给一个人机应用难度倍率。
     *
     * <p><b>★ 为什么用 {@link AttributeModifier} 而不是 {@code setBaseValue}</b>：DFS 的
     * {@code OperativeSettings.apply(entity)} 挂在 {@code OperativeEntity.tick()} 上<b>每 tick</b>
     * 调一次，里面是 {@code entity.getAttribute(x).setBaseValue(全局配置值)}。也就是说
     * 我们写进去的 base 下一 tick 就被覆盖了。但原版 {@code setBaseValue} 只改 base 字段、
     * <b>不动 modifier 列表</b>，而 {@code calculateValue()} 的顺序是
     * 「base → ADDITION 累加 → MULTIPLY_BASE → MULTIPLY_TOTAL」——所以挂一个
     * {@code MULTIPLY_TOTAL} 修饰符，倍率会在 DFS 的 base 之上恒定生效，不需要我们每 tick 去抢。</p>
     *
     * <p>修饰符用<b>由属性名派生的固定 UUID</b>，重复调用时先移除再加，幂等。</p>
     *
     * @param entity 人机实体（可为 null，null 直接返回）
     * @param scales 属性键 → 倍率（键名同 DFS 的 {@code operatives.*}；值为 1.0 的会被跳过）
     * @return 实际应用了几个属性
     */
    public static int applyDifficulty(@Nullable Entity entity, @Nullable Map<String, Double> scales) {
        if (!(entity instanceof LivingEntity living) || scales == null || scales.isEmpty()) {
            return 0;
        }
        int applied = 0;
        for (Map.Entry<String, Double> entry : scales.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            Attribute attribute = ATTRIBUTE_KEYS.get(entry.getKey());
            if (attribute == null) {
                continue;
            }
            double scale = entry.getValue();
            if (!Double.isFinite(scale) || Math.abs(scale - 1.0D) < 1.0E-6D) {
                continue;
            }
            AttributeInstance instance = living.getAttribute(attribute);
            if (instance == null) {
                continue;
            }
            UUID id = modifierId(entry.getKey());
            instance.removeModifier(id);
            instance.addTransientModifier(new AttributeModifier(id, "deltanexus_bot_scale_" + entry.getKey(),
                    scale - 1.0D, AttributeModifier.Operation.MULTIPLY_TOTAL));
            applied++;
        }
        return applied;
    }

    /** @return 某个属性键的修饰符 UUID（由键名派生，保证同一属性恒定同 UUID）。 */
    public static UUID modifierId(String attributeKey) {
        return UUID.nameUUIDFromBytes(("deltanexus:bot_scale/" + attributeKey).getBytes(StandardCharsets.UTF_8));
    }

    /** @return 支持倍率的属性键集合（供配置校验/文档使用）。 */
    public static Set<String> scalableAttributes() {
        return ATTRIBUTE_KEYS.keySet();
    }

    // ------------------------------------------------------------------
    // 测试
    // ------------------------------------------------------------------

    /** 清空全部缓存（只应被 GameTest 调用）。 */
    public static void clearCacheForTests() {
        synchronized (DfsOperativeBridge.class) {
            loaded = null;
            resolveFailed = false;
            operativeRegistryObject = null;
            registryObjectGet = null;
            entityTypeCreate = null;
            setCharacter = null;
            setOwnerUuid = null;
            setHostileTo = null;
            equip = null;
            nativeSupports = null;
            nativeCharacterIds = null;
            nativeCreate = null;
            supportedCharacters = null;
            WARNED.set(false);
        }
    }

    // ------------------------------------------------------------------
    // 反射解析
    // ------------------------------------------------------------------

    private static boolean resolve() {
        if (resolveFailed) {
            return false;
        }
        if (setCharacter != null && entityTypeCreate != null) {
            return true;
        }
        synchronized (DfsOperativeBridge.class) {
            if (resolveFailed) {
                return false;
            }
            try {
                Class<?> modEntities = Class.forName(CLASS_MOD_ENTITIES, false,
                        DfsOperativeBridge.class.getClassLoader());
                Field operativeField = modEntities.getField("OPERATIVE");
                operativeRegistryObject = operativeField.get(null);

                Class<?> registryObjectType = Class.forName(
                        "net.minecraftforge.registries.RegistryObject", false,
                        DfsOperativeBridge.class.getClassLoader());
                registryObjectGet = registryObjectType.getMethod("get");

                Class<?> entityTypeType = Class.forName("net.minecraft.world.entity.EntityType", false,
                        DfsOperativeBridge.class.getClassLoader());
                entityTypeCreate = entityTypeType.getMethod("create", ServerLevel.class);

                Class<?> operative = Class.forName(CLASS_OPERATIVE_ENTITY, false,
                        DfsOperativeBridge.class.getClassLoader());
                setCharacter = operative.getMethod("setCharacter", String.class);
                setOwnerUuid = operative.getMethod("setOwnerUUID", UUID.class);
                setHostileTo = operative.getMethod("setHostileTo", UUID.class);

                Class<?> loadout = Class.forName(CLASS_LOADOUT, false,
                        DfsOperativeBridge.class.getClassLoader());
                equip = loadout.getMethod("equip", operative);

                Class<?> nativeSkills = Class.forName(CLASS_NATIVE_SKILLS, false,
                        DfsOperativeBridge.class.getClassLoader());
                nativeSupports = nativeSkills.getMethod("supports", String.class);
                nativeCharacterIds = nativeSkills.getMethod("characterIds");
                nativeCreate = nativeSkills.getMethod("create", String.class);
                return true;
            } catch (Throwable t) {
                resolveFailed = true;
                warnOnce("解析 DFS 人机反射入口失败，人机填充整体降级", t);
                return false;
            }
        }
    }

    /**
     * @param characterId 干员 id
     * @return DFS 是否支持该干员当人机（未装 DFS 恒 false）
     */
    public static boolean supports(@Nullable String characterId) {
        if (characterId == null || characterId.isBlank() || !isLoaded()) {
            return false;
        }
        try {
            Object value = nativeSupports.invoke(null, characterId);
            return value instanceof Boolean ok && ok;
        } catch (Throwable t) {
            warnOnce("调用 DFS NativeOperativeSkills.supports 失败", t);
            return false;
        }
    }

    /** 只记录一次反射失败日志。 */
    private static void warnOnce(String message, @Nullable Throwable cause) {
        if (!WARNED.compareAndSet(false, true)) {
            return;
        }
        DeltaNexus.LOGGER.warn("[DN][DFS人机] " + message + (cause == null ? "" : " (" + cause + ")"));
    }
}
