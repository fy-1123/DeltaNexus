package com.deltanexus.system.config.schema;

import com.deltanexus.system.grid.GridClassConfig;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldRuleConfig;

import java.util.ArrayList;
import java.util.List;

/**
 * 各模块的配置 schema 定义（0.6.0Beta B7）。
 *
 * <p>这里是<b>唯一</b>需要为「新增一个配置页」写代码的地方——加一份 schema 就多一个游戏内页面，
 * 不用再写界面、不用再加网络包（包是通用的，只传 schema + 当前值）。</p>
 *
 * <p><b>路径必须与 {@code CfgJsonPath} 的语义一致</b>：{@code "a.b"} 下钻对象、{@code "a[0].b"} 下钻数组。
 * 每条路径都要能在对应文件的真实 JSON 里走到——写错不会报错，只会「改了没效果」，
 * 所以 {@code CfgSchemaTests} 会拿真实文件逐条断言路径可达。</p>
 *
 * <p><b>lang 键约定</b>：标签键 = {@code "cfg." + 页面 id + "." + 路径（把 . 和 [n] 换成 _）}，
 * 例如 {@code cfg.raid.team.max_size}。缺失时客户端显示原始键名（不会出裸键），
 * 由 {@code build/cfg-lang.py} 批量补齐。</p>
 */
public final class CfgSchemas {

    private CfgSchemas() {
    }

    // ================================================================ 页面注册表

    /** 页面 id → schema 工厂。顺序即游戏内 `/dn config` 菜单顺序。 */
    public static List<String> pageIds() {
        return List.of("raid", "matchglobal", "extract", "loot", "worldrules",
                "value", "puzzle", "trade", "gridclass",
                "upgrade", "lore", "safebox", "dfs", "botpresets", "sizes", "workbenches",
                "spawner", "spawngroups");
    }

    /**
     * 按页面 id 取 schema。
     *
     * @param pageId 页面 id（见 {@link #pageIds()}）
     * @return schema；未知 id 返回 {@code null}
     */
    public static CfgSchema byPage(String pageId) {
        if (pageId == null || pageId.isBlank()) {
            return null;
        }
        switch (pageId.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "raid":
                return raid();
            case "matchglobal":
                return matchGlobal();
            case "extract":
                return extract();
            case "loot":
                return loot();
            case "worldrules":
                return worldRules();
            case "value":
                return value();
            case "puzzle":
                return puzzle();
            case "trade":
                return trade();
            case "gridclass":
                return gridClass();
            case "upgrade":
                return upgrade();
            case "lore":
                return lore();
            case "safebox":
                return safeBox();
            case "dfs":
                return dfs();
            case "botpresets":
                return botPresets();
            case "sizes":
                return sizes();
            case "workbenches":
                return workbenches();
            case "spawner":
                return spawner();
            case "spawngroups":
                return spawnGroups();
            default:
                return null;
        }
    }

    // ================================================================ 战局（match/raids/*.json）

    /**
     * 搜打撤战局定义。
     *
     * <p>文件是<b>多份</b>（{@code match/raids/<id>.json}），所以这里用「文件名」而不是固定路径，
     * 由 {@code CfgSchemaProvider} 负责列出目录下所有战局让玩家选。</p>
     */
    public static CfgSchema raid() {
        List<CfgField> fields = new ArrayList<>();
        // 文件里存着自己的 id；MatchRegistry 只在缺 id 时才用文件名兜底。
        // 改这里等于改战局 id（撤离点、爆破、权限覆盖都按 id 引用），所以提示要写清楚。
        fields.add(CfgField.text("id", "id", "cfg.raid.id", "cfg.raid.id.hint"));
        fields.add(CfgField.text("display_name", "display_name", "cfg.raid.display_name"));
        fields.add(CfgField.bool("enabled", "enabled", "cfg.raid.enabled"));
        fields.add(CfgField.text("dimension", "dimension", "cfg.raid.dimension"));
        fields.add(CfgField.integer("duration_seconds", "duration_seconds", "cfg.raid.duration_seconds",
                "cfg.raid.duration_seconds.hint", 30, 86_400));
        fields.add(CfgField.integer("invulnerable_seconds", "invulnerable_seconds",
                "cfg.raid.invulnerable_seconds", "cfg.raid.invulnerable_seconds.hint", 0, 3_600));
        fields.add(CfgField.enums("spawn_strategy", "spawn_strategy", "cfg.raid.spawn_strategy",
                "cfg.raid.spawn_strategy.hint", List.of("random", "sequential", "team")));

        // 出生点数组
        fields.add(CfgField.list("spawns", "spawns", "cfg.raid.spawns", "cfg.raid.spawns.hint",
                CfgField.object(null, "spawns[0]", "", "", List.of(
                        CfgField.decimal("x", "spawns[0].x", "cfg.raid.spawn.x"),
                        CfgField.decimal("y", "spawns[0].y", "cfg.raid.spawn.y"),
                        CfgField.decimal("z", "spawns[0].z", "cfg.raid.spawn.z"),
                        CfgField.decimal("yaw", "spawns[0].yaw", "cfg.raid.spawn.yaw"),
                        CfgField.decimal("pitch", "spawns[0].pitch", "cfg.raid.spawn.pitch"),
                        CfgField.decimal("weight", "spawns[0].weight", "cfg.raid.spawn.weight",
                                "cfg.raid.spawn.weight.hint", 0.0D, null)))));

        // 撤离点 id 列表
        fields.add(CfgField.list("extract_points", "extract_points", "cfg.raid.extract_points",
                "cfg.raid.extract_points.hint", CfgField.text(null, "extract_points[0]", "")));

        // 队伍专属撤离点（D4）：键是 team-1 / team-2…，值是撤离点 id 数组，与上面的全局取并集。
        //
        // B10 修：这个字段一直在 defaultJson 里写出，但从来没进过 schema，
        // 所以游戏内编辑器看不到也改不了（旧 Web 编辑器有）。补齐。
        fields.add(CfgField.map("team_extract_points", "team_extract_points",
                "cfg.raid.team_extract_points", "cfg.raid.team_extract_points.hint",
                CfgField.list(null, "team_extract_points[]", "", "",
                        CfgField.text(null, "team_extract_points[][]", ""))));

        // 26 期：撤离点出现概率（点 id -> 0..1；缺省 1.0 必出，每局开局掷一次）
        fields.add(CfgField.map("extract_probabilities", "extract_probabilities",
                "cfg.raid.extract_probabilities", "cfg.raid.extract_probabilities.hint",
                CfgField.decimal(null, "extract_probabilities[]", "", "", 0.0D, 1.0D)));

        // 刷兵（W12：刷兵是战局子系统；六个字段都是扁平键，不是嵌套对象）
        //
        // B10 修：这六项一直在 defaultJson 里写出，却完全不在 schema 里——
        // 游戏内编辑器改不了刷兵。补齐后可在游戏内编辑。
        fields.add(CfgField.bool("spawner_enabled", "spawner_enabled", "cfg.raid.spawner_enabled",
                "cfg.raid.spawner_enabled.hint"));
        fields.add(CfgField.text("spawner_world", "spawner_world", "cfg.raid.spawner_world",
                "cfg.raid.spawner_world.hint"));
        fields.add(CfgField.integer("spawner_start_seconds", "spawner_start_seconds",
                "cfg.raid.spawner_start_seconds", "cfg.raid.spawner_start_seconds.hint", 0, 604_800));
        fields.add(CfgField.integer("spawner_interval_seconds", "spawner_interval_seconds",
                "cfg.raid.spawner_interval_seconds", "cfg.raid.spawner_interval_seconds.hint",
                0, 604_800));
        fields.add(commandList("spawner_groups", "spawner_groups", "cfg.raid.spawner_groups"));
        fields.add(CfgField.integer("spawner_max_alive", "spawner_max_alive",
                "cfg.raid.spawner_max_alive", "cfg.raid.spawner_max_alive.hint", 0, null));

        // 中途加入
        fields.add(CfgField.object("mid_join", "mid_join", "cfg.raid.mid_join", "", List.of(
                CfgField.bool("enabled", "mid_join.enabled", "cfg.raid.mid_join.enabled"),
                CfgField.integer("deadline_second", "mid_join.deadline_second",
                        "cfg.raid.mid_join.deadline_second", "", 0, 86_400))));

        // 死亡重返
        fields.add(CfgField.object("death_rejoin", "death_rejoin", "cfg.raid.death_rejoin", "", List.of(
                CfgField.bool("enabled", "death_rejoin.enabled", "cfg.raid.death_rejoin.enabled"),
                CfgField.integer("max_times", "death_rejoin.max_times",
                        "cfg.raid.death_rejoin.max_times", "", 0, 64))));

        // 准入价值
        fields.add(CfgField.object("access_value", "access_value", "cfg.raid.access_value",
                "cfg.raid.access_value.hint", List.of(
                CfgField.integer("min", "access_value.min", "cfg.raid.access_value.min", "", 0, null),
                CfgField.integer("max", "access_value.max", "cfg.raid.access_value.max", "", 0, null))));

        // 队伍
        fields.add(CfgField.object("team", "team", "cfg.raid.team", "", List.of(
                CfgField.integer("min_teams", "team.min_teams", "cfg.raid.team.min_teams", "", 1, 64),
                CfgField.integer("max_teams", "team.max_teams", "cfg.raid.team.max_teams", "", 1, 64),
                CfgField.integer("min_size", "team.min_size", "cfg.raid.team.min_size", "", 1, 64),
                CfgField.integer("max_size", "team.max_size", "cfg.raid.team.max_size", "", 1, 64),
                CfgField.integer("queue_min_wait_seconds", "team.queue_min_wait_seconds",
                        "cfg.raid.team.queue_min_wait_seconds", "", 0, 600))));

        // 战局物理范围（B13-C，用户 m18615）：源世界里那块已建好的地的长方体对角坐标。
        // 六个整数而不是两个坐标对象：编辑器对「对象数组」的支持一直是最薄的一层，
        // 而范围只需要 min/max 两组，摊平后每格都能直接改、也能被 CfgSchemaDiff 覆盖到。
        fields.add(CfgField.object("bounds", "bounds", "cfg.raid.bounds", "cfg.raid.bounds.hint", List.of(
                CfgField.integer("min_x", "bounds.min_x", "cfg.raid.bounds.min_x"),
                CfgField.integer("min_y", "bounds.min_y", "cfg.raid.bounds.min_y"),
                CfgField.integer("min_z", "bounds.min_z", "cfg.raid.bounds.min_z"),
                CfgField.integer("max_x", "bounds.max_x", "cfg.raid.bounds.max_x"),
                CfgField.integer("max_y", "bounds.max_y", "cfg.raid.bounds.max_y"),
                CfgField.integer("max_z", "bounds.max_z", "cfg.raid.bounds.max_z"))));

        // B14-B 人机填充（用户 m21880）：开关 + 预设池。开关默认关，且即使开了，
        // 池子为空也不会填——两道都要过。
        // ★ 两个都是**扁平键**（bot_fill_enabled / bot_pool），不是嵌套对象：JSON 形状如此，
        // schema 的 path 必须与 JSON 一致，否则 CfgSchemaDiff 会找不到字段、整批保存被拒。
        // pool 走逗号分隔的文本列表，与 spawner_groups 同一套 commandList 控件
        // （编辑器对「对象数组」的支持一直是最薄的一层）。
        fields.add(CfgField.bool("bot_fill_enabled", "bot_fill_enabled",
                "cfg.raid.bot_fill_enabled", "cfg.raid.bot_fill_enabled.hint"));
        fields.add(commandList("bot_pool", "bot_pool", "cfg.raid.bot_pool"));

        // 背包规则
        fields.add(CfgField.object("inventory", "inventory", "cfg.raid.inventory", "", List.of(
                CfgField.bool("snapshot_on_join", "inventory.snapshot_on_join",
                        "cfg.raid.inventory.snapshot_on_join"),
                CfgField.bool("keep_on_death", "inventory.keep_on_death",
                        "cfg.raid.inventory.keep_on_death"),
                CfgField.bool("loot_to_warehouse", "inventory.loot_to_warehouse",
                        "cfg.raid.inventory.loot_to_warehouse"))));

        // 钩子命令（**是字符串数组，不是单个字符串**）
        //
        // B10 修：这里原本写的是 CfgField.text(...)，把数组当字符串渲染。玩家在编辑器里
        // 一改，CfgJsonPath.valueOf(STRING, ...) 就会把 JsonArray 整个替换成 JsonPrimitive，
        // 而 RaidDefinition.stringList() 只认 isJsonArray()、类型不符静默返回空表，
        // roundTripProblem 也检查不出来 → 保存后钩子命令全部消失且没有任何提示。
        // B13-A 删爆破后只剩 raid() 用得上 commandList。
        fields.add(CfgField.object("hooks", "hooks", "cfg.raid.hooks", "cfg.raid.hooks.hint", List.of(
                commandList("on_join", "hooks.on_join", "cfg.raid.hooks.on_join"),
                commandList("on_start", "hooks.on_start", "cfg.raid.hooks.on_start"),
                commandList("on_extract", "hooks.on_extract", "cfg.raid.hooks.on_extract"),
                commandList("on_death", "hooks.on_death", "cfg.raid.hooks.on_death"),
                commandList("on_end", "hooks.on_end", "cfg.raid.hooks.on_end"))));

        return CfgSchema.of("raid", "msg.dn.config.page.raid", "msg.dn.config.page.raid.desc", "MATCH", "raids/", fields);
    }

    /**
     * 一组「指令列表」字段（回合钩子用）。
     *
     * @param key    JSON 键
     * @param path   JSON 路径
     * @param label  标签键
     * @return 字段
     */
    private static CfgField commandList(String key, String path, String label) {
        return CfgField.list(key, path, label, "", CfgField.text(null, path + "[]", ""));
    }

    // ================================================================ 战局全局（match/global.json）

    public static CfgSchema matchGlobal() {
        List<CfgField> fields = new ArrayList<>();

        fields.add(CfgField.object("raid", "raid", "cfg.matchglobal.raid", "", List.of(
                CfgField.bool("allow_manual_leave", "raid.allow_manual_leave",
                        "cfg.matchglobal.raid.allow_manual_leave"),
                CfgField.bool("reset_skills_on_start", "raid.reset_skills_on_start",
                        "cfg.matchglobal.raid.reset_skills_on_start"))));

        fields.add(CfgField.object("death_box", "death_box", "cfg.matchglobal.death_box", "", List.of(
                CfgField.bool("enabled", "death_box.enabled", "cfg.matchglobal.death_box.enabled"),
                CfgField.text("block", "death_box.block", "cfg.matchglobal.death_box.block"),
                CfgField.text("contents", "death_box.contents", "cfg.matchglobal.death_box.contents"),
                CfgField.bool("owner_only", "death_box.owner_only", "cfg.matchglobal.death_box.owner_only"),
                CfgField.integer("owner_only_seconds", "death_box.owner_only_seconds",
                        "cfg.matchglobal.death_box.owner_only_seconds", "", 0, 86_400),
                CfgField.integer("despawn_seconds", "death_box.despawn_seconds",
                        "cfg.matchglobal.death_box.despawn_seconds", "", 0, 86_400),
                CfgField.bool("marker_glow", "death_box.marker_glow", "cfg.matchglobal.death_box.marker_glow"),
                CfgField.text("fallback", "death_box.fallback", "cfg.matchglobal.death_box.fallback"))));

        // B11a（用户 m08885 第 2 条）：小队规则
        fields.add(CfgField.object("party", "party", "cfg.matchglobal.party",
                "cfg.matchglobal.party.hint", List.of(
                        CfgField.integer("max_size", "party.max_size",
                                "cfg.matchglobal.party.max_size", "", 1, 64),
                        CfgField.bool("auto_assign_on_join", "party.auto_assign_on_join",
                                "cfg.matchglobal.party.auto_assign_on_join"))));

        // 九类战局内禁用权限：三态（跟随全局 / 允许 / 禁止），用 ENUM 表达
        List<CfgField> perms = new ArrayList<>();
        for (String key : com.deltanexus.system.match.core.MatchPermissions.KEYS) {
            perms.add(CfgField.enums(key, "match_permissions." + key,
                    "cfg.matchglobal.perm." + key, "cfg.matchglobal.perm.hint",
                    List.of("inherit", "allow", "deny")));
        }
        fields.add(CfgField.object("match_permissions", "match_permissions", "cfg.matchglobal.match_permissions",
                "cfg.matchglobal.match_permissions.hint", perms));

        return CfgSchema.of("matchglobal", "msg.dn.config.page.matchglobal", "msg.dn.config.page.matchglobal.desc",
                "MATCH", "global.json", fields);
    }

    // ================================================================ 撤离点（extract/points.json）

    public static CfgSchema extract() {
        List<CfgField> fields = new ArrayList<>();
        // B7：按 ExtractPoint / ExtractRequirement / ExtractTime 的真实 JSON 形状重写。
        // 旧版写的是 x1/y1/z1 + requirement.kind + time.countdown_seconds，与源码对不上，
        // 覆盖率与保存往返都会出错（ExtractPoint.Box 用 min_x…max_z，Mode 是 none/lever/item/currency）。
        //
        // 写法说明：这里刻意用局部变量一层层搭，不再写成一棵巨型嵌套 List.of(...)——
        // 十层括号手数必错（这一轮已经错两次），拆开之后每个块都能单独看懂。
        fields.add(CfgField.integer("version", "version", "cfg.extract.version", "", 1, 99));
        fields.add(CfgField.map("points", "points", "cfg.extract.points", "cfg.extract.points.hint",
                CfgField.object(null, "points.<id>", "", "", List.of(
                        CfgField.text("display_name", "points.<id>.display_name", "cfg.extract.point.display_name"),
                        CfgField.text("dimension", "points.<id>.dimension", "cfg.extract.point.dimension"),
                        CfgField.bool("enabled", "points.<id>.enabled", "cfg.extract.point.enabled"),
                        CfgField.enums("shape", "points.<id>.shape", "cfg.extract.point.shape", "",
                                List.of("box", "cylinder")),
                        boxFields("points.<id>.box"),
                        cylinderFields("points.<id>.cylinder"),
                        timeFields("points.<id>.time"),
                        CfgField.integer("max_opens", "points.<id>.max_opens", "cfg.extract.point.max_opens", "", 0, 99),
                        CfgField.enums("settlement", "points.<id>.settlement", "cfg.extract.point.settlement",
                                "cfg.extract.point.settlement.hint", List.of("stay", "round_end")),
                        requirementFields("points.<id>.requirement")))));

        return CfgSchema.of("extract", "msg.dn.config.page.extract", "msg.dn.config.page.extract.desc", "EXTRACT", "points.json", fields);
    }

    /** 撤离点判定盒（{@code ExtractPoint.Box}，六个 {@code min_/max_} 字段）。 */
    private static CfgField boxFields(String base) {
        return CfgField.object("box", base, "cfg.extract.point.box", "cfg.extract.point.box.hint", List.of(
                CfgField.decimal("min_x", base + ".min_x", "cfg.extract.point.box.min_x"),
                CfgField.decimal("min_y", base + ".min_y", "cfg.extract.point.box.min_y"),
                CfgField.decimal("min_z", base + ".min_z", "cfg.extract.point.box.min_z"),
                CfgField.decimal("max_x", base + ".max_x", "cfg.extract.point.box.max_x"),
                CfgField.decimal("max_y", base + ".max_y", "cfg.extract.point.box.max_y"),
                CfgField.decimal("max_z", base + ".max_z", "cfg.extract.point.box.max_z")));
    }

    /** 撤离点圆柱判定区（{@code ExtractPoint.Cylinder}）。 */
    private static CfgField cylinderFields(String base) {
        return CfgField.object("cylinder", base, "cfg.extract.point.cylinder",
                "cfg.extract.point.cylinder.hint", List.of(
                CfgField.decimal("x", base + ".x", "cfg.extract.point.cylinder.x"),
                CfgField.decimal("y", base + ".y", "cfg.extract.point.cylinder.y"),
                CfgField.decimal("z", base + ".z", "cfg.extract.point.cylinder.z"),
                CfgField.decimal("radius", base + ".radius", "cfg.extract.point.cylinder.radius"),
                CfgField.decimal("height", base + ".height", "cfg.extract.point.cylinder.height")));
    }

    /** 撤离点计时（{@code ExtractTime}：warmup / open / stay）。 */
    private static CfgField timeFields(String base) {
        return CfgField.object("time", base, "cfg.extract.point.time", "", List.of(
                CfgField.integer("warmup_seconds", base + ".warmup_seconds",
                        "cfg.extract.point.time.warmup_seconds", "", 0, 86_400),
                CfgField.integer("open_seconds", base + ".open_seconds",
                        "cfg.extract.point.time.open_seconds", "", 0, 86_400),
                CfgField.integer("stay_seconds", base + ".stay_seconds",
                        "cfg.extract.point.time.stay_seconds", "", 0, 86_400),
                CfgField.integer("round_seconds", base + ".round_seconds",
                        "cfg.extract.point.time.round_seconds", "", 0, 86_400)));
    }

    /** 撤离条件（{@code ExtractRequirement}：mode 决定用哪一块）。 */
    private static CfgField requirementFields(String base) {
        return CfgField.object("requirement", base, "cfg.extract.point.requirement", "", List.of(
                CfgField.enums("mode", base + ".mode", "cfg.extract.point.requirement.mode",
                        "cfg.extract.point.requirement.mode.hint", List.of("none", "lever", "item", "currency")),
                leverFields(base + ".levers"),
                requirementItemsFields(base + ".items"),
                requirementCurrencyFields(base + ".currency")));
    }

    /** 拉闸条件（{@code ExtractRequirement.Levers}，含 B5 的自带坐标列表）。 */
    private static CfgField leverFields(String base) {
        return CfgField.object("levers", base, "cfg.extract.point.requirement.levers", "", List.of(
                CfgField.text("point_group", base + ".point_group",
                        "cfg.extract.point.requirement.levers.point_group"),
                CfgField.bool("need_all", base + ".need_all",
                        "cfg.extract.point.requirement.levers.need_all"),
                CfgField.integer("need_count", base + ".need_count",
                        "cfg.extract.point.requirement.levers.need_count", "", 0, 64),
                // B5：撤离点自带拉闸坐标（配了就不再看点位组）
                CfgField.list("points", base + ".points", "cfg.extract.point.requirement.levers.points",
                        "cfg.extract.point.requirement.levers.points.hint",
                        CfgField.object(null, base + ".points[0]", "", "", List.of(
                                CfgField.text("name", base + ".points[0].name", "cfg.extract.lever.name"),
                                CfgField.decimal("x", base + ".points[0].x", "cfg.extract.lever.x"),
                                CfgField.decimal("y", base + ".points[0].y", "cfg.extract.lever.y"),
                                CfgField.decimal("z", base + ".points[0].z", "cfg.extract.lever.z"),
                                CfgField.decimal("radius", base + ".points[0].radius",
                                        "cfg.extract.lever.radius"),
                                CfgField.bool("enabled", base + ".points[0].enabled",
                                        "cfg.extract.lever.enabled"))))));
    }

    /** 物品条件（{@code ExtractRequirement.Items}）。 */
    private static CfgField requirementItemsFields(String base) {
        return CfgField.object("items", base, "cfg.extract.point.requirement.items", "", List.of(
                CfgField.list("entries", base + ".entries",
                        "cfg.extract.point.requirement.items.entries", "",
                        CfgField.object(null, base + ".entries[0]", "", "", List.of(
                                CfgField.text("item", base + ".entries[0].item", "cfg.extract.item.item"),
                                CfgField.integer("count", base + ".entries[0].count",
                                        "cfg.extract.item.count", "", 1, 64)))),
                CfgField.bool("consume", base + ".consume",
                        "cfg.extract.point.requirement.items.consume")));
    }

    /** 货币条件（{@code ExtractRequirement.Currency}）。 */
    private static CfgField requirementCurrencyFields(String base) {
        return CfgField.object("currency", base, "cfg.extract.point.requirement.currency", "", List.of(
                CfgField.integer("amount", base + ".amount",
                        "cfg.extract.point.requirement.currency.amount", "", 0, null),
                CfgField.bool("consume", base + ".consume",
                        "cfg.extract.point.requirement.currency.consume")));
    }

    // ================================================================ 战利品（loot/tables.json）

    public static CfgSchema loot() {
        List<CfgField> fields = new ArrayList<>();
        fields.add(CfgField.integer("version", "version", "cfg.loot.version", "", 1, 99));
        // B7：战利品表是 PhatLoots 式的递归结构（collection 里还能套 collection），
        // 旧版写的 {item,min,max,chance} 与 LootEntry/LootCollection 完全对不上。
        // 这里把「集合」与「三种叶子条目」的字段都铺开，嵌套的 loot_list 交给自由对象编辑器。
        fields.add(CfgField.map("tables", "tables", "cfg.loot.tables", "cfg.loot.tables.hint",
                CfgField.object(null, "tables.<id>", "", "", List.of(
                        CfgField.text("display_name", "tables.<id>.display_name", "cfg.loot.table.display_name"),
                        CfgField.enums("reset_mode", "tables.<id>.reset_mode",
                                "cfg.loot.table.reset_mode", "cfg.loot.table.reset_mode.hint",
                                List.of("time", "match", "never")),
                        CfgField.integer("reset_seconds", "tables.<id>.reset_seconds",
                                "cfg.loot.table.reset_seconds", "", 0, 864_000),
                        CfgField.bool("global", "tables.<id>.global", "cfg.loot.table.global"),
                        // 29 期：方块 id / #标签 自动绑定本表（保存后 LootContainerEvents 自动认领）。
                        CfgField.list("auto_bind", "tables.<id>.auto_bind", "cfg.loot.table.auto_bind",
                                "cfg.loot.table.auto_bind.hint",
                                CfgField.text(null, "tables.<id>.auto_bind[0]", "")),
                        CfgField.list("loot_list", "tables.<id>.loot_list", "cfg.loot.table.loot_list",
                                "cfg.loot.table.loot_list.hint",
                                CfgField.object(null, "tables.<id>.loot_list[0]", "", "",
                                        lootNodeFields("tables.<id>.loot_list[0]")))))));

        return CfgSchema.of("loot", "msg.dn.config.page.loot", "msg.dn.config.page.loot.desc", "LOOT", "tables.json", fields);
    }

    /**
     * 一个战利品节点的字段（集合 / 物品 / 货币 / 指令四类共用一张表）。
     *
     * <p>为什么四类混在一张表里：{@code type} 决定哪些字段有意义，界面上按「填了哪个就用哪个」
     * 更贴近实际配置习惯；分四个互斥子表单需要动态切换控件，收益不抵复杂度。</p>
     *
     * @param base 该节点在 JSON 里的路径前缀
     * @return 字段列表
     */
    private static List<CfgField> lootNodeFields(String base) {
        return List.of(
                CfgField.enums("type", base + ".type", "cfg.loot.node.type", "cfg.loot.node.type.hint",
                        List.of("collection", "item", "currency", "command")),
                CfgField.text("name", base + ".name", "cfg.loot.node.name"),
                CfgField.decimal("probability", base + ".probability", "cfg.loot.node.probability",
                        "cfg.loot.node.probability.hint", 0.0D, 100.0D),
                // ---- 集合
                CfgField.integer("lower_number_of_loots", base + ".lower_number_of_loots",
                        "cfg.loot.node.lower", "", 0, 4_096),
                CfgField.integer("upper_number_of_loots", base + ".upper_number_of_loots",
                        "cfg.loot.node.upper", "", 0, 4_096),
                CfgField.bool("roll_for_each", base + ".roll_for_each", "cfg.loot.node.roll_for_each"),
                CfgField.object("loot_list", base + ".loot_list", "cfg.loot.node.loot_list",
                        "cfg.loot.node.loot_list.hint", List.of()),
                // ---- 物品
                CfgField.object("item", base + ".item", "cfg.loot.node.item", "", List.of(
                        CfgField.text("id", base + ".item.id", "cfg.loot.node.item.id"),
                        CfgField.integer("count_min", base + ".item.count_min",
                                "cfg.loot.node.item.count_min", "", 0, 1_000_000),
                        CfgField.integer("count_max", base + ".item.count_max",
                                "cfg.loot.node.item.count_max", "", 0, 1_000_000),
                        CfgField.text("name", base + ".item.name", "cfg.loot.node.item.name"),
                        CfgField.list("lore", base + ".item.lore", "cfg.loot.node.item.lore", "",
                                CfgField.text(null, base + ".item.lore[]", "")),
                        CfgField.text("nbt", base + ".item.nbt", "cfg.loot.node.item.nbt"))),
                CfgField.bool("tiered", base + ".tiered", "cfg.loot.node.tiered"),
                CfgField.bool("auto_enchant", base + ".auto_enchant", "cfg.loot.node.auto_enchant"),
                CfgField.bool("generate_name", base + ".generate_name", "cfg.loot.node.generate_name"),
                // ---- 货币
                CfgField.integer("amount_min", base + ".amount_min", "cfg.loot.node.amount_min", "", 0, null),
                CfgField.integer("amount_max", base + ".amount_max", "cfg.loot.node.amount_max", "", 0, null),
                // ---- 指令
                CfgField.text("command", base + ".command", "cfg.loot.node.command"));
    }

    // ================================================================ 世界规则（world_rules.json）

    public static CfgSchema worldRules() {
        List<CfgField> fields = new ArrayList<>();
        fields.add(CfgField.integer("version", "version", "cfg.worldrules.version", "", 1, 99));

        // 默认值：全部功能位（B13-A 后 14 位），平铺。
        //
        // 为什么不按 WorldSystem 分组：WorldSystem.BOTH 的 includes() 对任何功能都返回 true
        // （BOTH 组本来就该列出全部），于是各组的开关加起来永远 ≥ N，
        // 「分组漏项就回退平铺」的判据永远不成立，界面上只剩三个分组头、一个开关都没有
        // （B7 首跑就是这么红的）。要分组就得给每个开关挑唯一归属，而 BOTH 的语义恰恰是
        // 「两个系统都要有」——挑哪边都是错的。平铺全部位，配 world_rules.json 的
        // default 本来就是一张扁平布尔表，最贴合文件形状。
        List<CfgField> defaults = new ArrayList<>();
        for (WorldFeature feature : WorldFeature.values()) {
            defaults.add(CfgField.bool(feature.id(), "default." + feature.id(),
                    "gui.dn.world.feature." + feature.id()));
        }
        fields.add(CfgField.object("default", "default", "cfg.worldrules.default",
                "cfg.worldrules.default.hint", defaults));

        // 按维度覆盖表：维度 id → 覆盖对象（只写与默认不同的位，缺位跟随默认）
        fields.add(CfgField.map("by_dimension", "by_dimension", "cfg.worldrules.by_dimension",
                "cfg.worldrules.by_dimension.hint",
                CfgField.object(null, "by_dimension.<id>", "", "", List.of())));

        return CfgSchema.of("worldrules", "msg.dn.config.page.worldrules", "msg.dn.config.page.worldrules.desc",
                "ROOT", "world_rules.json", fields);
    }

    private static int countFields(List<CfgField> list) {
        int n = 0;
        for (CfgField f : list) {
            n += 1 + countFields(f.children());
        }
        return n;
    }

    // ================================================================ 物品价值（value/item_values.json）

    public static CfgSchema value() {
        List<CfgField> fields = new ArrayList<>();
        fields.add(CfgField.integer("version", "version", "cfg.value.version", "", 1, 99));
        fields.add(CfgField.integer("default", "default", "cfg.value.default", "cfg.value.default.hint", 0, null));
        fields.add(CfgField.map("by_id", "by_id", "cfg.value.by_id", "cfg.value.by_id.hint",
                CfgField.integer(null, "by_id.<id>", "")));
        fields.add(CfgField.map("by_tag", "by_tag", "cfg.value.by_tag", "cfg.value.by_tag.hint",
                CfgField.integer(null, "by_tag.<tag>", "")));
        fields.add(CfgField.list("by_size", "by_size", "cfg.value.by_size", "cfg.value.by_size.hint",
                CfgField.object(null, "by_size[0]", "", "", List.of(
                        CfgField.integer("w", "by_size[0].w", "cfg.value.by_size.w", "", 1, 9),
                        CfgField.integer("h", "by_size[0].h", "cfg.value.by_size.h", "", 1, 9),
                        CfgField.integer("value", "by_size[0].value", "cfg.value.by_size.value", "", 0, null)))));
        return CfgSchema.of("value", "msg.dn.config.page.value", "msg.dn.config.page.value.desc", "VALUE", "item_values.json", fields);
    }

    // ================================================================ 解谜容器（container/puzzle_containers.json）

    public static CfgSchema puzzle() {
        List<CfgField> fields = new ArrayList<>();
        fields.add(CfgField.integer("version", "version", "cfg.puzzle.version", "", 1, 99));
        fields.add(CfgField.map("containers", "containers", "cfg.puzzle.containers", "cfg.puzzle.containers.hint",
                CfgField.object(null, "containers.<block>", "", "", List.of(
                        CfgField.enums("kind", "containers.<block>.kind", "cfg.puzzle.container.kind", "",
                                List.of("none", "computer", "safe", "lock")),
                        CfgField.text("loot_table", "containers.<block>.loot_table",
                                "cfg.puzzle.container.loot_table"),
                        CfgField.integer("slots", "containers.<block>.slots", "cfg.puzzle.container.slots",
                                "", 1, 54),
                        CfgField.integer("attempts", "containers.<block>.attempts",
                                "cfg.puzzle.container.attempts", "", 0, 99),
                        CfgField.integer("lockout_seconds", "containers.<block>.lockout_seconds",
                                "cfg.puzzle.container.lockout_seconds", "", 0, 86_400),
                        // B7：puzzle 是自由结构（computer 与 safe 两套解谜参数完全不同），
                        // 不强行拆字段——整块当成一段 JSON 编辑，玩家照文档填即可。
                        CfgField.object("puzzle", "containers.<block>.puzzle", "cfg.puzzle.container.puzzle",
                                "cfg.puzzle.container.puzzle.hint", List.of())))));
        return CfgSchema.of("puzzle", "msg.dn.config.page.puzzle", "msg.dn.config.page.puzzle.desc",
                "CONTAINER", "puzzle_containers.json", fields);
    }

    // ================================================================ 交易行（trade/trade.json）

    public static CfgSchema trade() {
        List<CfgField> fields = new ArrayList<>();
        fields.add(CfgField.integer("version", "version", "cfg.trade.version", "", 1, 99));
        fields.add(CfgField.object("settings", "settings", "cfg.trade.settings", "", List.of(
                CfgField.decimal("multiplier", "settings.multiplier", "cfg.trade.settings.multiplier",
                        "cfg.trade.settings.multiplier.hint", 0.01D, null),
                CfgField.integer("feed_refresh_interval_s", "settings.feed_refresh_interval_s",
                        "cfg.trade.settings.feed_refresh_interval_s", "", 1, 86_400),
                CfgField.integer("eval_timeout_ms", "settings.eval_timeout_ms",
                        "cfg.trade.settings.eval_timeout_ms", "", 1, 1_000),
                CfgField.bool("sell_enabled", "settings.sell_enabled", "cfg.trade.settings.sell_enabled"),
                CfgField.enums("sell_spread_guard", "settings.sell_spread_guard",
                        "cfg.trade.settings.sell_spread_guard", "",
                        List.of("off", "warn", "block")),
                CfgField.integer("refill_amount", "settings.refill_amount",
                        "cfg.trade.settings.refill_amount", "", 1, 999),
                CfgField.bool("empty_refill_enabled", "settings.empty_refill_enabled",
                        "cfg.trade.settings.empty_refill_enabled"),
                CfgField.integer("empty_refill_amount", "settings.empty_refill_amount",
                        "cfg.trade.settings.empty_refill_amount", "", 1, 999),
                CfgField.integer("empty_refill_interval_s", "settings.empty_refill_interval_s",
                        "cfg.trade.settings.empty_refill_interval_s", "", 1, 86_400),
                CfgField.bool("timer_refill_enabled", "settings.timer_refill_enabled",
                        "cfg.trade.settings.timer_refill_enabled"),
                CfgField.integer("timer_refill_amount", "settings.timer_refill_amount",
                        "cfg.trade.settings.timer_refill_amount", "", 1, 999),
                CfgField.integer("timer_refill_interval_s", "settings.timer_refill_interval_s",
                        "cfg.trade.settings.timer_refill_interval_s", "", 1, 86_400))));
        // categories / goods 是列表（TradeConfig 读的是数组，不是字典）。
        // 每个元素按 TradeCategory / TradeGood 的真实 JSON 形状铺开：
        //   category = {id, name}
        //   good     = {id, category, display_name?, order, enabled, buyable, item{...}, prices{...}, stock_limits{...}?}
        fields.add(CfgField.list("categories", "categories", "cfg.trade.categories",
                "cfg.trade.categories.hint",
                CfgField.object(null, "categories[]", "", "", List.of(
                        CfgField.text("id", "categories[].id", "cfg.trade.category.id"),
                        CfgField.text("name", "categories[].name", "cfg.trade.category.name")))));
        fields.add(CfgField.list("goods", "goods", "cfg.trade.goods", "cfg.trade.goods.hint",
                CfgField.object(null, "goods[]", "", "", List.of(
                        CfgField.text("id", "goods[].id", "cfg.trade.good.id"),
                        CfgField.text("category", "goods[].category", "cfg.trade.good.category"),
                        CfgField.text("display_name", "goods[].display_name", "cfg.trade.good.display_name"),
                        CfgField.integer("order", "goods[].order", "cfg.trade.good.order", "", -10_000, 10_000),
                        CfgField.bool("enabled", "goods[].enabled", "cfg.trade.good.enabled"),
                        CfgField.bool("buyable", "goods[].buyable", "cfg.trade.good.buyable"),
                        // item 是 ItemSpec：id + 可选 NBT 模板 + 匹配模式 + 耐久条件
                        CfgField.object("item", "goods[].item", "cfg.trade.good.item",
                                "cfg.trade.good.item.hint", List.of(
                                        CfgField.text("id", "goods[].item.id", "cfg.trade.good.item.id"),
                                        CfgField.integer("unit_count", "goods[].item.unit_count",
                                                "cfg.trade.good.item.unit_count", "", 1, 64),
                                        CfgField.enums("match_mode", "goods[].item.match_mode",
                                                "cfg.trade.good.item.match_mode", "",
                                                List.of("id", "full_nbt", "partial_nbt")),
                                        CfgField.multiline("nbt", "goods[].item.nbt",
                                                "cfg.trade.good.item.nbt", "cfg.trade.good.item.nbt.hint"))),
                        // prices 下三个方向同构：mode(fixed|formula|code) + value / expr / script
                        CfgField.object("prices", "goods[].prices", "cfg.trade.good.prices",
                                "cfg.trade.good.prices.hint", List.of(
                                        pricePolicy("buy", "goods[].prices.buy"),
                                        pricePolicy("sell", "goods[].prices.sell"),
                                        pricePolicy("market", "goods[].prices.market"))),
                        CfgField.object("stock_limits", "goods[].stock_limits",
                                "cfg.trade.good.stock_limits", "cfg.trade.good.stock_limits.hint", List.of(
                                        CfgField.integer("min", "goods[].stock_limits.min",
                                                "cfg.trade.good.stock_limits.min", "", -1, 1_000_000),
                                        CfgField.integer("max", "goods[].stock_limits.max",
                                                "cfg.trade.good.stock_limits.max", "", -1, 1_000_000),
                                        CfgField.bool("block_below_min", "goods[].stock_limits.block_below_min",
                                                "cfg.trade.good.stock_limits.block_below_min")))))));
        // module 是 ROOT 而不是 TRADE：trade.json 在 deltanexus/ 根下（TradeConfig 用的是
        // FMLPaths.CONFIGDIR.resolve("deltanexus/trade.json")），TRADE 这个枚举目录是给别处留的。
        return CfgSchema.of("trade", "msg.dn.config.page.trade", "msg.dn.config.page.trade.desc", "ROOT", "trade.json", fields);
    }

    /** 交易行价格策略（buy / sell / market 三个方向同构）。 */
    private static CfgField pricePolicy(String key, String base) {
        return CfgField.object(key, base, "cfg.trade.good.prices." + key,
                "cfg.trade.good.prices." + key + ".hint", List.of(
                        CfgField.enums("mode", base + ".mode", "cfg.trade.good.price.mode",
                                "cfg.trade.good.price.mode.hint",
                                List.of("fixed", "formula", "code")),
                        CfgField.decimal("value", base + ".value", "cfg.trade.good.price.value",
                                "cfg.trade.good.price.value.hint", 0.0D, null),
                        CfgField.text("expr", base + ".expr", "cfg.trade.good.price.expr",
                                "cfg.trade.good.price.expr.hint"),
                        CfgField.multiline("script", base + ".script", "cfg.trade.good.price.script",
                                "cfg.trade.good.price.script.hint")));
    }

    // ================================================================ 网格分类（grid/grid_classes.json）

    public static CfgSchema gridClass() {
        List<CfgField> fields = new ArrayList<>();
        List<CfgField> classes = new ArrayList<>();
        // 类名可以自己加（grid_classes.json 里多出来的类也要能在配置页里调色）。
        List<String> names = new ArrayList<>(List.of("common", "rare", "epic", "legendary"));
        try {
            for (String name : GridClassConfig.allClasses().keySet()) {
                if (name != null && !name.isBlank() && !names.contains(name)) {
                    names.add(name);
                }
            }
        } catch (Throwable ignored) {
            // 配置还没加载时退回四个默认类名
        }
        for (String name : names) {
            boolean builtin = List.of("common", "rare", "epic", "legendary").contains(name);
            classes.add(CfgField.list(name, "classes." + name,
                    builtin ? "cfg.gridclass.class." + name : "", "",
                    CfgField.integer(null, "classes." + name + "[0]", "")));
        }
        fields.add(CfgField.object("classes", "classes", "cfg.gridclass.classes", "", classes));
        fields.add(CfgField.map("items", "items", "cfg.gridclass.items", "cfg.gridclass.items.hint",
                CfgField.text(null, "items.<id>", "")));
        fields.add(CfgField.map("search_seconds", "search_seconds", "cfg.gridclass.search_seconds",
                "cfg.gridclass.search_seconds.hint",
                CfgField.decimal(null, "search_seconds.<id>", "", "",
                        GridClassConfig.MIN_SEARCH_SECONDS, GridClassConfig.MAX_SEARCH_SECONDS)));
        fields.add(CfgField.bool("search_enabled", "search_enabled", "cfg.gridclass.search_enabled",
                "cfg.gridclass.search_enabled.hint"));
        fields.add(CfgField.decimal("search_default_seconds", "search_default_seconds",
                "cfg.gridclass.search_default_seconds", "cfg.gridclass.search_default_seconds.hint",
                GridClassConfig.MIN_SEARCH_SECONDS, GridClassConfig.MAX_SEARCH_SECONDS));
        return CfgSchema.of("gridclass", "msg.dn.config.page.gridclass", "msg.dn.config.page.gridclass.desc",
                "GRID", "grid_classes.json", fields);
    }

    // ================================================================ 升级树（grid/upgrade_tree.json）

    public static CfgSchema upgrade() {
        CfgField warehouseLevel = CfgField.object(null, "warehouse_upgrades[0]", "", "", List.of(
                CfgField.integer("level", "warehouse_upgrades[0].level", "cfg.upgrade.level", "", 1, 99),
                CfgField.integer("cost_money", "warehouse_upgrades[0].cost_money",
                        "cfg.upgrade.cost_money", "", 0, null),
                CfgField.integer("unlock_slots", "warehouse_upgrades[0].unlock_slots",
                        "cfg.upgrade.unlock_slots", "", 1, 999),
                CfgField.list("required_items", "warehouse_upgrades[0].required_items",
                        "cfg.upgrade.required_items", "",
                        CfgField.object(null, "warehouse_upgrades[0].required_items[0]", "", "", List.of(
                                CfgField.text("item", "warehouse_upgrades[0].required_items[0].item",
                                        "cfg.upgrade.required_items.item"),
                                CfgField.integer("count", "warehouse_upgrades[0].required_items[0].count",
                                        "cfg.upgrade.required_items.count", "", 1, 999))))));

        CfgField safeBoxLevel = CfgField.object(null, "safe_box_upgrades[0]", "", "", List.of(
                CfgField.integer("level", "safe_box_upgrades[0].level", "cfg.upgrade.level", "", 1, 99),
                CfgField.integer("cost_money", "safe_box_upgrades[0].cost_money",
                        "cfg.upgrade.cost_money", "", 0, null),
                CfgField.integer("unlock_slots", "safe_box_upgrades[0].unlock_slots",
                        "cfg.upgrade.unlock_slots", "", 1, 999),
                CfgField.integer("unlock_rows", "safe_box_upgrades[0].unlock_rows",
                        "cfg.upgrade.unlock_rows", "", 1, 3),
                CfgField.integer("unlock_cols", "safe_box_upgrades[0].unlock_cols",
                        "cfg.upgrade.unlock_cols", "", 1, 3),
                CfgField.list("required_items", "safe_box_upgrades[0].required_items",
                        "cfg.upgrade.required_items", "",
                        CfgField.object(null, "safe_box_upgrades[0].required_items[0]", "", "", List.of(
                                CfgField.text("item", "safe_box_upgrades[0].required_items[0].item",
                                        "cfg.upgrade.required_items.item"),
                                CfgField.integer("count", "safe_box_upgrades[0].required_items[0].count",
                                        "cfg.upgrade.required_items.count", "", 1, 999))))));

        List<CfgField> fields = List.of(
                CfgField.list("warehouse_upgrades", "warehouse_upgrades", "cfg.upgrade.warehouse",
                        "cfg.upgrade.hint", warehouseLevel),
                CfgField.list("safe_box_upgrades", "safe_box_upgrades", "cfg.upgrade.safebox",
                        "cfg.upgrade.hint", safeBoxLevel));

        return CfgSchema.of("upgrade", "msg.dn.config.page.upgrade", "msg.dn.config.page.upgrade.desc",
                "GRID", "upgrade_tree.json", fields);
    }

    // ================================================================ 全局 lore（core/global_lore.json）

    public static CfgSchema lore() {
        List<CfgField> fields = new ArrayList<>();
        fields.add(CfgField.integer("version", "version", "cfg.lore.version", "", 1, 99));
        fields.add(CfgField.list("rules", "rules", "cfg.lore.rules", "cfg.lore.rules.hint",
                CfgField.object(null, "rules[0]", "", "", List.of(
                        CfgField.text("id", "rules[0].id", "cfg.lore.rule.id"),
                        CfgField.list("items", "rules[0].items", "cfg.lore.rule.items", "",
                                CfgField.text(null, "rules[0].items[0]", "")),
                        CfgField.list("tags", "rules[0].tags", "cfg.lore.rule.tags", "",
                                CfgField.text(null, "rules[0].tags[0]", "")),
                        CfgField.list("lore", "rules[0].lore", "cfg.lore.rule.lore", "cfg.lore.rule.lore.hint",
                                CfgField.multiline(null, "rules[0].lore[0]", "", ""))))));
        return CfgSchema.of("lore", "msg.dn.config.page.lore", "msg.dn.config.page.lore.desc", "CORE", "global_lore.json", fields);
    }

    // ================================================================ 安全箱限制（core/safe_box_restrictions.json）

    public static CfgSchema safeBox() {
        List<CfgField> fields = List.of(
                CfgField.list("restrictions", "restrictions", "cfg.safebox.restrictions",
                        "cfg.safebox.restrictions.hint",
                        CfgField.object(null, "restrictions[0]", "", "", List.of(
                                CfgField.text("item", "restrictions[0].item", "cfg.safebox.entry.item"),
                                CfgField.text("tag", "restrictions[0].tag", "cfg.safebox.entry.tag"),
                                CfgField.integer("max_count", "restrictions[0].max_count",
                                        "cfg.safebox.entry.max_count", "", 0, 999)))));
        return CfgSchema.of("safebox", "msg.dn.config.page.safebox", "msg.dn.config.page.safebox.desc",
                "CORE", "safe_box_restrictions.json", fields);
    }

    // ================================================================ DFS 改枪台（dfs/dfs_workbench.json）

    public static CfgSchema dfs() {
        List<CfgField> fields = List.of(
                CfgField.integer("version", "version", "cfg.dfs.version", "", 1, 99),
                CfgField.bool("enabled", "enabled", "cfg.dfs.enabled", "cfg.dfs.enabled.hint"),
                CfgField.decimal("exchange_gain", "exchange_gain", "cfg.dfs.exchange_gain",
                        "cfg.dfs.exchange_gain.hint", 0.0D, 1024.0D),
                CfgField.decimal("sacrifice_percent", "sacrifice_percent", "cfg.dfs.sacrifice_percent",
                        "cfg.dfs.sacrifice_percent.hint", -2.0D, 1000.0D),
                CfgField.decimal("improve_percent", "improve_percent", "cfg.dfs.improve_percent",
                        "cfg.dfs.improve_percent.hint", -2.0D, 1000.0D));
        return CfgSchema.of("dfs", "msg.dn.config.page.dfs", "msg.dn.config.page.dfs.desc", "DFS", "dfs_workbench.json", fields);
    }

    // ================================================================ 人机预设（match/bot_presets.json）

    /**
     * 人机预设表（B14-B，用户 m21880）。
     *
     * <p>文件形状 {@code {"version":1,"presets":{"<id>":{...}}}}——预设表是<b>字典</b>，
     * 所以用 {@link CfgField#map} 而不是 list：键是预设 id，值是预设本体。</p>
     *
     * <p>难度只有一个倍率 {@code difficulty_scale}（对全部可调属性统一乘），
     * 想细调就填 {@code attributes}——键名同 DFS 的 {@code operatives.*}
     * （见 {@code DfsOperativeBridge#scalableAttributes()}）。</p>
     */
    public static CfgSchema botPresets() {
        List<CfgField> fields = List.of(
                CfgField.integer("version", "version", "cfg.botpresets.version", "", 1, 99),
                CfgField.map("presets", "presets", "cfg.botpresets.presets", "cfg.botpresets.presets.hint",
                        CfgField.object(null, "presets.<id>", "", "", List.of(
                                CfgField.text("display_name", "presets.<id>.display_name",
                                        "cfg.botpresets.entry.display_name"),
                                CfgField.text("character", "presets.<id>.character",
                                        "cfg.botpresets.entry.character", "cfg.botpresets.entry.character.hint"),
                                CfgField.integer("count", "presets.<id>.count",
                                        "cfg.botpresets.entry.count", "cfg.botpresets.entry.count.hint", 1, 64),
                                CfgField.integer("weight", "presets.<id>.weight",
                                        "cfg.botpresets.entry.weight", "cfg.botpresets.entry.weight.hint",
                                        1, 1000),
                                CfgField.decimal("difficulty_scale", "presets.<id>.difficulty_scale",
                                        "cfg.botpresets.entry.difficulty_scale",
                                        "cfg.botpresets.entry.difficulty_scale.hint", 0.05D, 5.0D),
                                // 逐属性倍率覆盖（键名同 DFS 可调属性，见 BotPresetConfig）
                                CfgField.map("attributes", "presets.<id>.attributes",
                                        "cfg.botpresets.entry.attributes",
                                        "cfg.botpresets.entry.attributes.hint",
                                        CfgField.decimal(null, "presets.<id>.attributes.<attr>", "", "",
                                                0.0D, null))))));
        return CfgSchema.of("botpresets", "msg.dn.config.page.botpresets",
                "msg.dn.config.page.botpresets.desc", "MATCH", "bot_presets.json", fields);
    }

    // ================================================================ 物品尺寸（grid/deltanexus-sizes.json）

    public static CfgSchema sizes() {
        List<CfgField> fields = List.of(
                CfgField.map("__root", "", "msg.dn.config.page.sizes", "msg.dn.config.page.sizes.desc",
                        CfgField.object(null, "<id>", "", "", List.of(
                                CfgField.integer("w", "<id>.w", "cfg.sizes.w", "", 1, 9),
                                CfgField.integer("h", "<id>.h", "cfg.sizes.h", "", 1, 9)))));
        return CfgSchema.of("sizes", "msg.dn.config.page.sizes", "msg.dn.config.page.sizes.desc",
                "GRID", "deltanexus-sizes.json", fields);
    }

    // ================================================================ 工作台注册表（core/workbenches.json）

    public static CfgSchema workbenches() {
        List<CfgField> fields = List.of(
                CfgField.list("workbenches", "workbenches", "cfg.workbenches.list", "cfg.workbenches.list.hint",
                        CfgField.object(null, "workbenches[0]", "", "", List.of(
                                CfgField.text("id", "workbenches[0].id", "cfg.workbenches.entry.id"),
                                CfgField.text("display", "workbenches[0].display", "cfg.workbenches.entry.display"),
                                CfgField.text("recipes_dir", "workbenches[0].recipes_dir",
                                        "cfg.workbenches.entry.recipes_dir")))));
        return CfgSchema.of("workbenches", "msg.dn.config.page.workbenches", "msg.dn.config.page.workbenches.desc",
                "CORE", "workbenches.json", fields);
    }

    // ================================================================ 刷怪器（spawner/spawners.json）

    /**
     * 刷兵器表（0.6.28 重构：{@code config/deltanexus/spawner/spawners.json}）。
     * 键是刷兵器名；{@code points} 是引用列表（点名或 {@code g:组名}），点坐标在
     * {@code spawner/groups.json}（见 {@link #spawnGroups()}）。
     */
    public static CfgSchema spawner() {
        List<CfgField> fields = List.of(
                CfgField.map("__root", "", "msg.dn.config.page.spawner", "msg.dn.config.page.spawner.desc",
                        CfgField.object(null, "<id>", "", "", List.of(
                                CfgField.bool("enabled", "<id>.enabled", "cfg.spawner.enabled",
                                        "cfg.spawner.enabled.hint"),
                                CfgField.text("entity", "<id>.entity", "cfg.spawner.entity",
                                        "cfg.spawner.entity.hint"),
                                // 随机实体池（与 entity 二选一）：[{id, weight}]
                                CfgField.list("entity_pool", "<id>.entity_pool", "cfg.spawner.entity_pool",
                                        "cfg.spawner.entity_pool.hint",
                                        CfgField.object(null, "<id>.entity_pool[0]", "", "", List.of(
                                                CfgField.text("id", "<id>.entity_pool[0].id",
                                                        "cfg.spawner.entity_pool.id"),
                                                CfgField.integer("weight", "<id>.entity_pool[0].weight",
                                                        "cfg.spawner.entity_pool.weight", "", 1, 100_000)))),
                                // 刷出的实体附带的 NBT（自由对象，留空用默认）
                                CfgField.object("nbt", "<id>.nbt", "cfg.spawner.nbt",
                                        "cfg.spawner.nbt.hint", List.of()),
                                CfgField.text("count", "<id>.count", "cfg.spawner.count",
                                        "cfg.spawner.count.hint"),
                                CfgField.list("points", "<id>.points", "cfg.spawner.points",
                                        "cfg.spawner.points.hint",
                                        CfgField.text(null, "<id>.points[0]", "")),
                                CfgField.object("condition", "<id>.condition", "cfg.spawner.condition", "",
                                        List.of(
                                                CfgField.list("difficulty", "<id>.condition.difficulty",
                                                        "cfg.spawner.condition.difficulty",
                                                        "cfg.spawner.condition.difficulty.hint",
                                                        CfgField.text(null, "<id>.condition.difficulty[]", "")),
                                                CfgField.integer("player_online_min",
                                                        "<id>.condition.player_online_min",
                                                        "cfg.spawner.condition.player_online_min",
                                                        "cfg.spawner.condition.player_online_min.hint", 0, 1000))),
                                CfgField.object("safety", "<id>.safety", "cfg.spawner.safety", "",
                                        List.of(
                                                CfgField.bool("require_solid_ground",
                                                        "<id>.safety.require_solid_ground",
                                                        "cfg.spawner.safety.require_solid_ground", ""),
                                                CfgField.bool("avoid_lava", "<id>.safety.avoid_lava",
                                                        "cfg.spawner.safety.avoid_lava", ""),
                                                CfgField.bool("avoid_water", "<id>.safety.avoid_water",
                                                        "cfg.spawner.safety.avoid_water", ""),
                                                CfgField.integer("max_attempts_per_entity",
                                                        "<id>.safety.max_attempts_per_entity",
                                                        "cfg.spawner.safety.max_attempts_per_entity", "", 1, 64))),
                                CfgField.object("behavior", "<id>.behavior", "cfg.spawner.behavior", "",
                                        List.of(
                                                CfgField.text("particle", "<id>.behavior.particle",
                                                        "cfg.spawner.behavior.particle", ""),
                                                CfgField.text("sound", "<id>.behavior.sound",
                                                        "cfg.spawner.behavior.sound", ""),
                                                CfgField.list("on_spawn_commands",
                                                        "<id>.behavior.on_spawn_commands",
                                                        "cfg.spawner.behavior.on_spawn_commands", "",
                                                        CfgField.text(null, "<id>.behavior.on_spawn_commands[]", "")),
                                                CfgField.list("tags", "<id>.behavior.tags",
                                                        "cfg.spawner.behavior.tags",
                                                        "cfg.spawner.behavior.tags.hint",
                                                        CfgField.text(null, "<id>.behavior.tags[]", ""))))))));
        return CfgSchema.of("spawner", "msg.dn.config.page.spawner", "msg.dn.config.page.spawner.desc",
                "SPAWNER", "spawners.json", fields);
    }

    // ================================================================ 刷怪点池与点组（spawner/groups.json）

    public static CfgSchema spawnGroups() {
        List<CfgField> fields = List.of(
                CfgField.map("points", "points", "cfg.spawngroups.points", "cfg.spawngroups.points.hint",
                        CfgField.object(null, "points.<id>", "", "", List.of(
                                CfgField.decimal("x", "points.<id>.x", "cfg.spawngroups.x"),
                                CfgField.decimal("y", "points.<id>.y", "cfg.spawngroups.y"),
                                CfgField.decimal("z", "points.<id>.z", "cfg.spawngroups.z"),
                                CfgField.decimal("radius", "points.<id>.radius", "cfg.spawngroups.radius",
                                        "cfg.spawngroups.radius.hint", 0.0D, 128.0D),
                                CfgField.bool("enabled", "points.<id>.enabled", "cfg.spawngroups.enabled", "")))),
                CfgField.map("groups", "groups", "cfg.spawngroups.groups", "cfg.spawngroups.groups.hint",
                        CfgField.list(null, "groups.<id>", "", "",
                                CfgField.text(null, "groups.<id>[]", ""))));
        return CfgSchema.of("spawngroups", "msg.dn.config.page.spawngroups",
                "msg.dn.config.page.spawngroups.desc", "SPAWNER", "groups.json", fields);
    }
}
