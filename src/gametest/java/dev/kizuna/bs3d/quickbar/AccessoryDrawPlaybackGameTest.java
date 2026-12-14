package dev.kizuna.bs3d.quickbar;

import com.google.protobuf.InvalidProtocolBufferException;
import com.mojang.authlib.GameProfile;
import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.AccessoryLayers;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornAccessory;
import dev.kizuna.backpack3d.server.HeldRedirect;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.TransferService;
import dev.kizuna.meridian.protocol.HealthHostProtobuf;
import dev.kizuna.meridian.protocol.MeridianProtocol;
import dev.kizuna.meridian.protocol.pb.BodyMessages.HealthTarget;
import dev.kizuna.meridian.protocol.pb.HealthHostMessages.HealthHostRequest;
import dev.kizuna.meridian.protocol.pb.HealthMessages.DamageBody;
import dev.kizuna.meridian.protocol.pb.HealthMessages.DamageKind;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.BodyCommand;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.RequestEnvelope;
import dev.kizuna.meridian.server.BodyHealthHost;
import dev.kizuna.meridian.technique.fabric.testing.RecordingConnection;
import dev.kizuna.meridian.technique.fabric.testing.TestPlayers;
import dev.kizuna.playeranimation.network.AnimationPackets;
import dev.kizuna.playeranimation.protocol.pb.PlayerAnimationProtocol.PlayRequest;
import dev.kizuna.playeranimation.protocol.pb.PlayerAnimationProtocol.StopRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** 切到挂件格真的播清单里那段剪辑、按身体定快慢、equip 那一刻到手。玩家走正式进服入口，身上有 Human 的身体。 */
public final class AccessoryDrawPlaybackGameTest {
    private static final BlockPos SPOT = new BlockPos(1, 2, 1);
    private static final String SWORD_CLIP = "draw_sword_case";
    private static final Identifier SWORD_CASE = Identifier.fromNamespaceAndPath("bs3d_quickbar", "sword_case");
    private static final Identifier MISSING_CLIP_CASE =
            Identifier.fromNamespaceAndPath("bs3d_quickbar_gametest", "missing_clip_case");
    private static final int CASE_DRAW_TICKS = 25;
    // 上臂上限 15、前臂 12，各留 2 点，打不断也碰不到死线。
    private static final double UPPER_ARM_WOUND = 13;
    private static final List<String> SWORD_MUSCLES =
            List.of("right_pectoralis_major", "right_triceps_brachii", "right_biceps_brachii");

    @GameTest(maxTicks = 80)
    public void switchingToTheSwordCasePlaysTheDrawAndHandsOverTheSword(GameTestHelper test) {
        var session = new Session(test);
        String swords = session.wearSwordCase();
        session.connection.packets().clear();
        HeldRedirect.switchBar(session.player, true, ref(swords));
        List<PlayRequest> plays = session.plays();
        test.assertTrue(plays.size() == 1 && plays.getFirst().getAnimationId().equals(SWORD_CLIP),
                "切到剑匣没播取剑：" + plays);
        test.assertTrue(session.player.getMainHandItem().isEmpty(), "刚切格剑就在手里");
        int hand = DrawTiming.of(CASE_DRAW_TICKS, DrawClip.load(SWORD_CLIP),
                MuscleBurst.ratio(session.player, SWORD_MUSCLES)).handTicks();
        test.runAfterDelay(hand - 2, () ->
                test.assertTrue(session.player.getMainHandItem().isEmpty(), "没到 equip 剑就到手了"));
        test.runAfterDelay(hand + 2, () -> {
            test.assertTrue(session.player.getMainHandItem().is(Items.IRON_SWORD), "equip 过了剑还没到手");
            System.out.println("QUICKBAR_TEST_OK sword_case_draw hand_ticks=" + hand);
            session.close();
            test.succeed();
        });
    }

    @GameTest
    public void woundedArmDrawsSlower(GameTestHelper test) {
        var session = new Session(test);
        double healthy = MuscleBurst.ratio(session.player, SWORD_MUSCLES);
        session.wound("right_upper_arm", UPPER_ARM_WOUND);
        double hurt = MuscleBurst.ratio(session.player, SWORD_MUSCLES);
        test.assertTrue(hurt < healthy, "右臂受伤，爆发比没掉：" + healthy + " → " + hurt);
        String swords = session.wearSwordCase();
        session.connection.packets().clear();
        HeldRedirect.switchBar(session.player, true, ref(swords));
        PlayRequest play = session.plays().getFirst();
        test.assertTrue(play.hasPlaybackRate() && play.getPlaybackRate() < 1, "右臂受伤还按原速拔剑：" + play);
        System.out.println("QUICKBAR_TEST_OK wounded_arm healthy=" + healthy + " hurt=" + hurt
                + " rate=" + play.getPlaybackRate());
        session.close();
        test.succeed();
    }

    @GameTest
    public void switchingBackStopsTheDraw(GameTestHelper test) throws InvalidProtocolBufferException {
        var session = new Session(test);
        String swords = session.wearSwordCase();
        HeldRedirect.switchBar(session.player, true, ref(swords));
        session.connection.packets().clear();
        HeldRedirect.switchBar(session.player, false, null);
        boolean stopped = false;
        for (var payload : session.payloads(AnimationPackets.STOP)) {
            stopped |= AnimationPackets.read(payload, StopRequest.parser()).getAnimationId().equals(SWORD_CLIP);
        }
        test.assertTrue(stopped, "切回原版栏，取剑动作没停");
        session.close();
        test.succeed();
    }

    @GameTest
    public void missingDrawClipHandsOverAtOnce(GameTestHelper test) {
        // 清单里的取用剪辑 PA 没有：不抛、不播，切格照常做完，东西立刻到手；再切一次也一样（只记一次日志）。
        var session = new Session(test);
        String kit = session.wear(MISSING_CLIP_CASE, AccessoryLayers.BACK_RIGHT);
        for (int round = 0; round < 2; round++) {
            session.connection.packets().clear();
            HeldRedirect.switchBar(session.player, true, ref(kit));
            test.assertTrue(HeldRedirect.active(session.player), "缺剪辑时切格没做完");
            test.assertTrue(session.plays().isEmpty(), "缺剪辑还发了播放包：" + session.plays());
            test.assertTrue(session.player.getMainHandItem().is(Items.IRON_SWORD), "缺剪辑时剑没立刻到手");
            HeldRedirect.switchBar(session.player, false, null);
        }
        session.close();
        test.succeed();
    }

    private static QuickSlotRef ref(String accessory) {
        return QuickSlotRef.newBuilder().setAccessory(accessory).setSlot(0).build();
    }

    private static final class Session {
        private final ServerPlayer player;
        private final RecordingConnection connection;

        private Session(GameTestHelper test) {
            for (int x = 0; x < 3; x++) {
                for (int z = 0; z < 3; z++) {
                    test.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                }
            }
            var level = test.getLevel();
            UUID id = UUID.randomUUID();
            player = new ServerPlayer(level.getServer(), level,
                    new GameProfile(id, "draw_" + id.toString().substring(0, 8)), ClientInformation.createDefault());
            connection = new RecordingConnection(List.of(AnimationPackets.PLAY.id(), AnimationPackets.STOP.id()));
            TestPlayers.logIn(player, connection);
            player.setGameMode(GameType.SURVIVAL);
            Vec3 spot = Vec3.atBottomCenterOf(test.absolutePos(SPOT));
            player.teleportTo(level, spot.x, spot.y, spot.z, Set.of(), 0, 0, false);
        }

        private String wearSwordCase() {
            return wear(SWORD_CASE, AccessoryLayers.BACK_RIGHT);
        }

        private String wear(Identifier accessory, String layer) {
            // 穿戴是前置状态，直接写存档；切格走正式入口。
            var registries = player.registryAccess();
            ItemStack swords = AccessoryItems.create(accessory);
            AccessoryItems.setContents(swords, List.of(new ItemStack(Items.IRON_SWORD), ItemStack.EMPTY), registries);
            String id = AccessoryItems.identity(swords);
            var storage = (PlayerStorage) player;
            var data = storage.bs3d$getInventory();
            storage.bs3d$setInventory(data.toBuilder()
                    .setFormatVersion(TransferService.SAVE_VERSION)
                    .setRevision(data.getRevision() + 1)
                    .addWornAccessories(WornAccessory.newBuilder().setId(id)
                            .setStackNbt(StackCodec.encode(swords, registries))
                            .setLayer(layer).setBaseSize(Volumes.UNIT))
                    .build());
            return id;
        }

        private List<AnimationPackets.Payload> payloads(Object type) {
            List<AnimationPackets.Payload> result = new ArrayList<>();
            for (var packet : connection.packets()) {
                if (packet instanceof ClientboundCustomPayloadPacket custom
                        && custom.payload() instanceof AnimationPackets.Payload payload && payload.type().equals(type)) {
                    result.add(payload);
                }
            }
            return result;
        }

        private List<PlayRequest> plays() {
            List<PlayRequest> result = new ArrayList<>();
            for (var payload : payloads(AnimationPackets.PLAY)) {
                try {
                    PlayRequest play = AnimationPackets.read(payload, PlayRequest.parser());
                    if (play.getAnimationId().startsWith("draw_")) {
                        result.add(play);
                    }
                } catch (InvalidProtocolBufferException invalid) {
                    throw new AssertionError("播放包解不开", invalid);
                }
            }
            return result;
        }

        private void wound(String part, double hp) {
            // 经健康宿主往指定部位记一笔伤，和囚禁附属的用例同一条路。
            var body = MuscleBurst.inspect(player).orElseThrow(() -> new AssertionError("玩家没有身体"));
            String requestId = UUID.randomUUID().toString();
            var damage = DamageBody.newBuilder().setSourceId("bs3d_quickbar_test:wound")
                    .setDamageType("bs3d_quickbar_test:wound").setKind(DamageKind.CUSTOM)
                    .setHit(HealthTarget.newBuilder().setPartId(part)).setDamageHp(hp);
            var envelope = RequestEnvelope.newBuilder().setProtocolVersion(MeridianProtocol.VERSION)
                    .setRequestId(requestId)
                    .setBodyCommand(BodyCommand.newBuilder().setBodyId(player.getStringUUID())
                            .setExpectedRevision(body.getRevision()).setDamageBody(damage));
            byte[] payload = HealthHostProtobuf.encodeRequest(HealthHostRequest.newBuilder()
                    .setProtocolVersion(MeridianProtocol.VERSION).setRequestId(requestId)
                    .setSubjectId(player.getStringUUID()).setEffect(envelope).build());
            for (BodyHealthHost host : FabricLoader.getInstance()
                    .getEntrypoints("meridian_health_host", BodyHealthHost.class)) {
                var response = HealthHostProtobuf.decodeResponse(host.exchange(payload));
                if (response.hasUnbound()) {
                    continue;
                }
                if (response.hasFailure()) {
                    throw new AssertionError(part + " 记伤被拒：" + response.getFailure());
                }
                return;
            }
            throw new AssertionError("没有宿主认领玩家身体");
        }

        private void close() {
            connection.disconnectFromClient();
        }
    }
}
