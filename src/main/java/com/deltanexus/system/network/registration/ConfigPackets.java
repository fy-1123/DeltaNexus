package com.deltanexus.system.network.registration;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SAdminItemActionPacket;
import com.deltanexus.system.network.packet.C2SAdminItemQueryPacket;
import com.deltanexus.system.network.packet.C2SBasicSettingsRequestPacket;
import com.deltanexus.system.network.packet.C2SBasicSettingsSavePacket;
import com.deltanexus.system.network.packet.C2SCfgArrayPacket;
import com.deltanexus.system.network.packet.C2SCfgEditPacket;
import com.deltanexus.system.network.packet.C2SCfgRequestPacket;
import com.deltanexus.system.network.packet.C2SConfigScenePacket;
import com.deltanexus.system.network.packet.C2SDfsWorkbenchConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SDoorConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SDoorEditPacket;
import com.deltanexus.system.network.packet.C2SHubPermissionQueryPacket;
import com.deltanexus.system.network.packet.C2SMapConfigActionPacket;
import com.deltanexus.system.network.packet.C2SSetDfsWorkbenchConfigPacket;
import com.deltanexus.system.network.packet.C2SSetWorldRulePacket;
import com.deltanexus.system.network.packet.S2CAdminItemStatePacket;
import com.deltanexus.system.network.packet.S2CBasicSettingsPacket;
import com.deltanexus.system.network.packet.S2CCfgSchemaPacket;
import com.deltanexus.system.network.packet.S2CConfigScenePacket;
import com.deltanexus.system.network.packet.S2CDfsWorkbenchConfigPacket;
import com.deltanexus.system.network.packet.S2CDoorConfigPacket;
import com.deltanexus.system.network.packet.S2CHubPermissionPacket;
import com.deltanexus.system.network.packet.S2CMapConfigPacket;
import com.deltanexus.system.network.packet.S2CWorldRulesPacket;

/** 31期 P2：Config 域的包表注册（由 {@link PacketHandler#register()} 调用）。 */
public final class ConfigPackets {

    private ConfigPackets() {
    }

    public static void register() {
        // 世界规则开关（0.6.0Beta / 模块七：12 位布尔位图；登录与 /dn world 变更后下发）
        PacketHandler.s2c(S2CWorldRulesPacket.class,
        S2CWorldRulesPacket::encode, S2CWorldRulesPacket::decode, S2CWorldRulesPacket::handle);

        // B12-F：地图配置面板（列表 / 新建 / 删除 / 脚下记录 A、B / 启停）
        PacketHandler.c2s(C2SMapConfigActionPacket.class,
        C2SMapConfigActionPacket::encode, C2SMapConfigActionPacket::decode,
        C2SMapConfigActionPacket::handle);
        PacketHandler.s2c(S2CMapConfigPacket.class,
        S2CMapConfigPacket::encode, S2CMapConfigPacket::decode,
        S2CMapConfigPacket::handle);

        // W16：游戏内世界规则开关页（ModularUI 示范界面）改开关回写
        PacketHandler.c2s(C2SSetWorldRulePacket.class,
        C2SSetWorldRulePacket::encode, C2SSetWorldRulePacket::decode,
        C2SSetWorldRulePacket::handle);

        // B2：游戏内门禁配置页（拉快照 / 编辑门与卡）
        PacketHandler.c2s(C2SDoorConfigRequestPacket.class,
        C2SDoorConfigRequestPacket::encode, C2SDoorConfigRequestPacket::decode,
        C2SDoorConfigRequestPacket::handle);
        PacketHandler.s2c(S2CDoorConfigPacket.class,
        S2CDoorConfigPacket::encode, S2CDoorConfigPacket::decode,
        S2CDoorConfigPacket::handle);
        PacketHandler.c2s(C2SDoorEditPacket.class,
        C2SDoorEditPacket::encode, C2SDoorEditPacket::decode,
        C2SDoorEditPacket::handle);

        // DFS 改枪台兑换规则（0.6.0Beta）：请求快照 / 全量保存 / 回包
        PacketHandler.c2s(C2SDfsWorkbenchConfigRequestPacket.class,
        C2SDfsWorkbenchConfigRequestPacket::encode, C2SDfsWorkbenchConfigRequestPacket::decode,
        C2SDfsWorkbenchConfigRequestPacket::handle);
        PacketHandler.s2c(S2CDfsWorkbenchConfigPacket.class,
        S2CDfsWorkbenchConfigPacket::encode, S2CDfsWorkbenchConfigPacket::decode,
        S2CDfsWorkbenchConfigPacket::handle);
        PacketHandler.c2s(C2SSetDfsWorkbenchConfigPacket.class,
        C2SSetDfsWorkbenchConfigPacket::encode, C2SSetDfsWorkbenchConfigPacket::decode,
        C2SSetDfsWorkbenchConfigPacket::handle);

        // B7：通用配置编辑器（一份 schema 驱动 16 个配置页；请求 / 批量改值 / 数组与字典增删）
        PacketHandler.c2s(C2SCfgRequestPacket.class,
        C2SCfgRequestPacket::encode, C2SCfgRequestPacket::decode,
        C2SCfgRequestPacket::handle);
        PacketHandler.s2c(S2CCfgSchemaPacket.class,
        S2CCfgSchemaPacket::encode, S2CCfgSchemaPacket::decode,
        S2CCfgSchemaPacket::handle);
        PacketHandler.c2s(C2SCfgEditPacket.class,
        C2SCfgEditPacket::encode, C2SCfgEditPacket::decode,
        C2SCfgEditPacket::handle);
        PacketHandler.c2s(C2SCfgArrayPacket.class,
        C2SCfgArrayPacket::encode, C2SCfgArrayPacket::decode,
        C2SCfgArrayPacket::handle);

        // B12-E：配置场景（把「配置里的世界空间对象」画到世界上，配的时候就能看见）
        PacketHandler.c2s(C2SConfigScenePacket.class,
        C2SConfigScenePacket::encode, C2SConfigScenePacket::decode,
        C2SConfigScenePacket::handle);
        PacketHandler.s2c(S2CConfigScenePacket.class,
        S2CConfigScenePacket::encode, S2CConfigScenePacket::decode,
        S2CConfigScenePacket::handle);

        // 0.6.13：统一功能大厅的 OP 权限询问（专用服务器客户端拿不到 OP 等级，只能问服务端）
        PacketHandler.c2s(C2SHubPermissionQueryPacket.class,
        C2SHubPermissionQueryPacket::encode, C2SHubPermissionQueryPacket::decode,
        C2SHubPermissionQueryPacket::handle);
        PacketHandler.s2c(S2CHubPermissionPacket.class,
        S2CHubPermissionPacket::encode, S2CHubPermissionPacket::decode,
        S2CHubPermissionPacket::handle);

        // 0.6.14：管理员物品属性后台（查询 / 修改动作 / 状态快照）
        PacketHandler.c2s(C2SAdminItemQueryPacket.class,
        C2SAdminItemQueryPacket::encode, C2SAdminItemQueryPacket::decode,
        C2SAdminItemQueryPacket::handle);
        PacketHandler.c2s(C2SAdminItemActionPacket.class,
        C2SAdminItemActionPacket::encode, C2SAdminItemActionPacket::decode,
        C2SAdminItemActionPacket::handle);
        PacketHandler.s2c(S2CAdminItemStatePacket.class,
        S2CAdminItemStatePacket::encode, S2CAdminItemStatePacket::decode,
        S2CAdminItemStatePacket::handle);

        // 0.6.25：设置 → 基本设置（请求快照 / 全量保存 / 回包）
        PacketHandler.c2s(C2SBasicSettingsRequestPacket.class,
        C2SBasicSettingsRequestPacket::encode, C2SBasicSettingsRequestPacket::decode,
        C2SBasicSettingsRequestPacket::handle);
        PacketHandler.s2c(S2CBasicSettingsPacket.class,
        S2CBasicSettingsPacket::encode, S2CBasicSettingsPacket::decode,
        S2CBasicSettingsPacket::handle);
        PacketHandler.c2s(C2SBasicSettingsSavePacket.class,
        C2SBasicSettingsSavePacket::encode, C2SBasicSettingsSavePacket::decode,
        C2SBasicSettingsSavePacket::handle);

    }
}
