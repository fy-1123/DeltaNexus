package com.deltanexus.system.network.registration;

import com.deltanexus.system.network.packet.S2CExtractionStatesPacket;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SExtractInteractPacket;
import com.deltanexus.system.network.packet.C2SLoadoutApplyPacket;
import com.deltanexus.system.network.packet.C2SLoadoutBuyPacket;
import com.deltanexus.system.network.packet.C2SLoadoutOpenPacket;
import com.deltanexus.system.network.packet.C2SLoadoutSavePacket;
import com.deltanexus.system.network.packet.C2SMatchJoinPacket;
import com.deltanexus.system.network.packet.C2SMatchLeavePacket;
import com.deltanexus.system.network.packet.C2SMatchListQueryPacket;
import com.deltanexus.system.network.packet.C2SMatchReadyPacket;
import com.deltanexus.system.network.packet.C2SMatchValueQueryPacket;
import com.deltanexus.system.network.packet.C2SPartyActionPacket;
import com.deltanexus.system.network.packet.C2SPartyListQueryPacket;
import com.deltanexus.system.network.packet.C2SPuzzleSolvedPacket;
import com.deltanexus.system.network.packet.S2CLoadoutStatePacket;
import com.deltanexus.system.network.packet.S2CMatchJoinResultPacket;
import com.deltanexus.system.network.packet.S2CMatchListPacket;
import com.deltanexus.system.network.packet.S2CMatchResultPacket;
import com.deltanexus.system.network.packet.S2CMatchStatePacket;
import com.deltanexus.system.network.packet.S2CMatchValuePacket;
import com.deltanexus.system.network.packet.S2CPartyListPacket;
import com.deltanexus.system.network.packet.S2CPartyStatePacket;
import com.deltanexus.system.network.packet.S2CPuzzleChallengePacket;
import com.deltanexus.system.network.packet.S2CPuzzleFailPacket;

/** 31期 P2：Match 域的包表注册（由 {@link PacketHandler#register()} 调用）。 */
public final class MatchPackets {

    private MatchPackets() {
    }

    public static void register() {
        // 战局大厅（0.6.0Beta / 模块一·二：列表查询 / 加入 / 准备 / 离开；协议 dn4 首批包）
        PacketHandler.c2s(C2SMatchListQueryPacket.class,
        C2SMatchListQueryPacket::encode, C2SMatchListQueryPacket::decode, C2SMatchListQueryPacket::handle);
        PacketHandler.c2s(C2SMatchJoinPacket.class,
        C2SMatchJoinPacket::encode, C2SMatchJoinPacket::decode, C2SMatchJoinPacket::handle);
        PacketHandler.c2s(C2SMatchReadyPacket.class,
        C2SMatchReadyPacket::encode, C2SMatchReadyPacket::decode, C2SMatchReadyPacket::handle);
        PacketHandler.c2s(C2SMatchLeavePacket.class,
        C2SMatchLeavePacket::encode, C2SMatchLeavePacket::decode, C2SMatchLeavePacket::handle);

        // 0.6.0Beta（B11a，用户 m08885 第 2 条）：小队系统——建队/申请/审批/踢人/转让/解散/开关/准备
        PacketHandler.c2s(C2SPartyActionPacket.class,
        C2SPartyActionPacket::encode, C2SPartyActionPacket::decode, C2SPartyActionPacket::handle);
        PacketHandler.c2s(C2SPartyListQueryPacket.class,
        C2SPartyListQueryPacket::encode, C2SPartyListQueryPacket::decode,
        C2SPartyListQueryPacket::handle);

        // 0.6.0Beta（B11b，用户 m08885 第 4 条）：行前战备入口——先只接按钮，界面本体在 B11c
        PacketHandler.c2s(C2SLoadoutOpenPacket.class,
        C2SLoadoutOpenPacket::encode, C2SLoadoutOpenPacket::decode,
        C2SLoadoutOpenPacket::handle);
        PacketHandler.c2s(C2SLoadoutSavePacket.class,
        C2SLoadoutSavePacket::encode, C2SLoadoutSavePacket::decode,
        C2SLoadoutSavePacket::handle);
        PacketHandler.c2s(C2SLoadoutApplyPacket.class,
        C2SLoadoutApplyPacket::encode, C2SLoadoutApplyPacket::decode,
        C2SLoadoutApplyPacket::handle);
        PacketHandler.c2s(C2SLoadoutBuyPacket.class,
        C2SLoadoutBuyPacket::encode, C2SLoadoutBuyPacket::decode,
        C2SLoadoutBuyPacket::handle);

        // 0.6.0Beta（W21）：容器搜刮改为服务端权威的「开箱逐格揭开」，
        // 旧的 C2SSearchStartPacket / C2SSearchCancelPacket 已删除（客户端不再发包）。
        // 0.6.0Beta（W5-C）：解谜容器（提交答案）
        PacketHandler.c2s(C2SPuzzleSolvedPacket.class,
        C2SPuzzleSolvedPacket::encode, C2SPuzzleSolvedPacket::decode, C2SPuzzleSolvedPacket::handle);

        // 0.6.0Beta（W3-C）：准入价值查询
        PacketHandler.c2s(C2SMatchValueQueryPacket.class,
        C2SMatchValueQueryPacket::encode, C2SMatchValueQueryPacket::decode,
        C2SMatchValueQueryPacket::handle);

        // 0.6.0Beta（W3-B）：撤离点交互（手动确认撤离）
        PacketHandler.c2s(C2SExtractInteractPacket.class,
        C2SExtractInteractPacket::encode, C2SExtractInteractPacket::decode,
        C2SExtractInteractPacket::handle);

        // 战局大厅（0.6.0Beta / 模块一·二）：战局列表快照 / 自身战局状态
        PacketHandler.s2c(S2CMatchListPacket.class,
        S2CMatchListPacket::encode, S2CMatchListPacket::decode, S2CMatchListPacket::handle);
        PacketHandler.s2c(S2CMatchStatePacket.class,
        S2CMatchStatePacket::encode, S2CMatchStatePacket::decode, S2CMatchStatePacket::handle);

        // 0.6.0Beta（W2-D）：加入结果回执（失败原因 + 携带价值/准入区间明细）
        PacketHandler.s2c(S2CMatchJoinResultPacket.class,
        S2CMatchJoinResultPacket::encode, S2CMatchJoinResultPacket::decode, S2CMatchJoinResultPacket::handle);

        // 0.6.0Beta（B11a）：小队状态快照与列表
        PacketHandler.s2c(S2CPartyStatePacket.class,
        S2CPartyStatePacket::encode, S2CPartyStatePacket::decode, S2CPartyStatePacket::handle);

        // 0.6.0Beta（B11c）：行前战备状态回执
        PacketHandler.s2c(S2CLoadoutStatePacket.class,
        S2CLoadoutStatePacket::encode, S2CLoadoutStatePacket::decode, S2CLoadoutStatePacket::handle);
        PacketHandler.s2c(S2CPartyListPacket.class,
        S2CPartyListPacket::encode, S2CPartyListPacket::decode, S2CPartyListPacket::handle);

        // 0.6.0Beta（W3-B）：撤离结果回执 / 撤离点状态列表
        PacketHandler.s2c(S2CMatchResultPacket.class,
        S2CMatchResultPacket::encode, S2CMatchResultPacket::decode, S2CMatchResultPacket::handle);
        PacketHandler.s2c(S2CExtractionStatesPacket.class,
        S2CExtractionStatesPacket::encode, S2CExtractionStatesPacket::decode,
        S2CExtractionStatesPacket::handle);

        // 0.6.0Beta（W21）：容器搜刮改为服务端权威的「开箱逐格揭开」，
        // 旧的 S2CSearchProgressPacket / S2CLootRevealPacket 已删除（槽位同步走原版 broadcastChanges）。
        // 0.6.0Beta（W5-C）：解谜挑战下发 / 失败回执
        PacketHandler.s2c(S2CPuzzleChallengePacket.class,
        S2CPuzzleChallengePacket::encode, S2CPuzzleChallengePacket::decode,
        S2CPuzzleChallengePacket::handle);
        PacketHandler.s2c(S2CPuzzleFailPacket.class,
        S2CPuzzleFailPacket::encode, S2CPuzzleFailPacket::decode, S2CPuzzleFailPacket::handle);

        // 0.6.0Beta（W3-C）：准入价值回执
        PacketHandler.s2c(S2CMatchValuePacket.class,
        S2CMatchValuePacket::encode, S2CMatchValuePacket::decode, S2CMatchValuePacket::handle);

    }
}
