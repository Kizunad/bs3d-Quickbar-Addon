package dev.kizuna.bs3d.quickbar.clienttest;

import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.AccessoryLayers;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornAccessory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.HeldRedirect;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.backpack3d.service.TransferService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * 长兵器挂法实拍（场景 polearm，跑法 kz client 树 accessory-draw -- -PclienttestScene=polearm）。
 * A：背枪带里插一杆铁矛，和剑匣、弓同挂，定格六个角度；走、跑、蹲着走、骑马各两个视角逐刻连拍拼 mp4。
 * 背上大背篓：枪带竖到背篓右侧，定格、蹲（看杆尾戳不戳地）、骑马。
 * B：不要枪带，铁矛按测试用直挂规则直接挂背后长兵层，只定格看样子。
 * 最后从枪带取矛（draw_spear_strap）正面、右后各一遍，核对放了动作、矛到手。
 */
public final class PolearmRecording implements FabricClientGameTest {
    private static final Path SHOTS = Path.of("screenshots");
    private static final int FOV = 40;
    private static final float PITCH = 8;
    // 骑马几段镜头离眼睛的距离（格）：比步行的第三人称 4 格远一点，把整匹马框进来。
    private static final double RIDE_DISTANCE = 5.5;
    private static final int SETTLE = 20;
    private static final float FACING = 0;
    private static final float BACK = 0;
    private static final float LEFT_REAR = 45;
    private static final float RIGHT_REAR = -45;
    private static final float RIGHT = -90;
    private static final float LEFT = 90;
    private static final float FRONT = 150;
    private static final int MOVE_FRAMES = 50;
    private static final int LEAD = 6;
    // 剪辑 33 刻，身体最差放慢到 1.5 倍约 50 刻，再留几刻看拿稳。
    private static final int DRAW_FRAMES = 58;
    private static final Identifier BASKET = Identifier.fromNamespaceAndPath("bs3d", "gu_jia_bei_lou");
    private static final Identifier SPEAR = Identifier.fromNamespaceAndPath("minecraft", "iron_spear");
    private static final String STRAP_CLIP = "draw_spear_strap";

    private enum Style { STRAP, STRAP_PACK, DIRECT }

    private final List<String> rows = new ArrayList<>();
    private long previous;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"polearm".equals(System.getProperty("bs3d_quickbar.clienttest", "accessory-draw"))) {
            return;
        }
        try (var world = context.worldBuilder().create()) {
            Files.createDirectories(SHOTS);
            world.getConnection().waitForChunksRender();
            var host = world.getServer();
            host.runCommand("gamerule spawn_monsters false");
            host.runCommand("time set noon");
            host.runCommand("weather clear");
            host.runCommand("gamerule advance_time false");
            host.runCommand("gamemode survival @a");
            context.runOnClient(client -> {
                client.gui.setScreen(null);
                client.options.fov().set(FOV);
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                if (!client.gui.hud.isHidden()) {
                    client.gui.hud.toggle();
                }
            });

            dress(context, host, Style.STRAP);
            stills(context, host, "a");
            move(context, host, "a_walk", false, false);
            move(context, host, "a_run", true, false);
            move(context, host, "a_crouch", false, true);
            ride(context, host, "a_ride", MOVE_FRAMES);

            dress(context, host, Style.STRAP_PACK);
            stills(context, host, "pack");
            crouchStill(context, host, "pack_crouch");
            ride(context, host, "pack_ride", 1);
            move(context, host, "pack_walk", false, false);

            dress(context, host, Style.DIRECT);
            stills(context, host, "b");

            dress(context, host, Style.STRAP);
            draw(context, host, "front", FRONT);
            draw(context, host, "back", RIGHT_REAR);
            context.waitTicks(SETTLE);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private void stills(ClientGameTestContext context, TestServerContext host, String name) {
        home(context, host);
        String[] views = {"back", "left_rear", "right_rear", "right", "left", "front"};
        float[] cameras = {BACK, LEFT_REAR, RIGHT_REAR, RIGHT, LEFT, FRONT};
        for (int index = 0; index < views.length; index++) {
            frame(context, host, name + "-" + views[index], 0, cameras[index]);
        }
        writeRows();
    }

    private void crouchStill(ClientGameTestContext context, TestServerContext host, String name) {
        home(context, host);
        context.runOnClient(client -> client.options.keyShift.setDown(true));
        context.waitTicks(SETTLE);
        frame(context, host, name + "-right", 0, RIGHT);
        frame(context, host, name + "-right_rear", 0, RIGHT_REAR);
        context.runOnClient(client -> client.options.keyShift.setDown(false));
        writeRows();
    }

    /** 走、跑、蹲着走：每种两个视角（左后、右侧），各从原点起走一遍。 */
    private void move(ClientGameTestContext context, TestServerContext host, String name, boolean run, boolean crouch) {
        for (float camera : new float[] {LEFT_REAR, RIGHT}) {
            String view = camera == RIGHT ? "right" : "left_rear";
            home(context, host);
            context.runOnClient(client -> {
                client.options.keyShift.setDown(crouch);
                client.options.keySprint.setDown(run);
                client.options.keyUp.setDown(true);
            });
            for (int index = 0; index < MOVE_FRAMES; index++) {
                frame(context, host, name + "-" + view, index, camera);
            }
            context.runOnClient(client -> {
                client.options.keyUp.setDown(false);
                client.options.keySprint.setDown(false);
                client.options.keyShift.setDown(false);
            });
            writeRows();
        }
    }

    /** 骑上一匹驯好、上了鞍的马往前走；frames 为 1 时只定格两个角度。 */
    private void ride(ClientGameTestContext context, TestServerContext host, String name, int frames) {
        for (float camera : new float[] {LEFT_REAR, RIGHT}) {
            String view = camera == RIGHT ? "right" : "left_rear";
            home(context, host);
            host.runCommand("summon minecraft:horse 0.5 ~ 0.5 {Tags:[\"polearm_ride\"],Rotation:[0f,0f]}");
            host.runOnServer(server -> {
                AbstractHorse horse = null;
                for (var entity : server.overworld().getAllEntities()) {
                    if (entity instanceof AbstractHorse found && found.entityTags().contains("polearm_ride")) {
                        horse = found;
                    }
                }
                if (horse == null) {
                    throw new AssertionError(name + "：马没召出来");
                }
                horse.setTamed(true);
                horse.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
            });
            host.runCommand("attribute @e[tag=polearm_ride,limit=1] minecraft:movement_speed base set 0.2");
            host.runCommand("ride @p mount @e[tag=polearm_ride,limit=1]");
            context.waitTicks(SETTLE);
            boolean riding = host.computeOnServer(server -> player(server).getVehicle() != null);
            if (!riding) {
                throw new AssertionError(name + "：没骑上马");
            }
            if (frames > 1) {
                context.runOnClient(client -> client.options.keyUp.setDown(true));
            }
            for (int index = 0; index < frames; index++) {
                frame(context, host, name + "-" + view, index, camera);
            }
            context.runOnClient(client -> client.options.keyUp.setDown(false));
            host.runCommand("ride @p dismount");
            host.runCommand("kill @e[tag=polearm_ride]");
            writeRows();
        }
    }

    private void draw(ClientGameTestContext context, TestServerContext host, String view, float camera) {
        home(context, host);
        String name = STRAP_CLIP + "-" + view;
        for (int index = 0; index < LEAD; index++) {
            frame(context, host, name, index, camera);
        }
        int before = rows.size();
        host.runOnServer(server -> {
            var player = player(server);
            HeldRedirect.switchBar(player, true, QuickSlotRef.newBuilder()
                    .setAccessory(wornId(player, AccessoryLayers.BACK_LONG)).setSlot(0).build());
        });
        for (int index = LEAD; index < LEAD + DRAW_FRAMES; index++) {
            frame(context, host, name, index, camera);
        }
        writeRows();
        if (rows.subList(before, rows.size()).stream().noneMatch(row -> row.contains(STRAP_CLIP + "@"))) {
            throw new AssertionError(name + "：切格后没播取矛动作");
        }
        Item spear = item(SPEAR);
        boolean held = host.computeOnServer(server -> player(server).getMainHandItem().is(spear));
        if (!held) {
            throw new AssertionError(name + "：动作放完矛没到手");
        }
        host.runOnServer(server -> HeldRedirect.switchBar(player(server), false, null));
        context.waitTicks(SETTLE);
    }

    private void dress(ClientGameTestContext context, TestServerContext host, Style style) {
        host.runOnServer(server -> wear(player(server), style));
        context.waitTicks(SETTLE);
    }

    private static void home(ClientGameTestContext context, TestServerContext host) {
        host.runCommand("execute as @a at @s run tp @s 0.5 ~ 0.5 0 0");
        context.waitTicks(SETTLE);
    }

    /** 过一刻，镜头转到 camera 截一张再转回来（同 AccessoryDrawRecording.frame）。 */
    private void frame(ClientGameTestContext context, TestServerContext host, String name, int index, float camera) {
        context.waitTick();
        String file = String.format(Locale.ROOT, "%s-%03d", name, index);
        String clips = context.computeOnClient(client -> {
            if (client.player.isPassenger()) {
                // 骑着马时马身跟着玩家朝向转，转玩家朝向绕不到侧面；换别的实体当镜头又画不出玩家（26.2 只有玩家自己是
                // 镜头实体时才画本地玩家）。所以镜头实体仍是玩家，由 RideCameraMixin 把镜头摆到眼睛后方 RIDE_DISTANCE
                // 格、朝 camera 方向，和步行几段同一个绕法。
                aim(client, camera);
                AccessoryDrawRecording.capture(client, SHOTS.resolve(file + ".png"));
                RideCamera.pose = null;
            } else {
                look(client, camera, PITCH);
                AccessoryDrawRecording.capture(client, SHOTS.resolve(file + ".png"));
                look(client, FACING, 0);
            }
            return AccessoryDrawRecording.playing(client);
        });
        long now = host.computeOnServer(server -> server.overworld().getGameTime());
        if (index > 0 && now != previous + 1) {
            throw new AssertionError(file + "：相邻两帧不是相隔 1 刻，" + previous + " → " + now);
        }
        previous = now;
        String hand = host.computeOnServer(server -> {
            ItemStack stack = player(server).getMainHandItem();
            return stack.isEmpty() ? "-" : BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        });
        rows.add(file + "\t" + now + "\t" + hand + "\t" + clips);
    }

    private void writeRows() {
        try {
            Files.writeString(Path.of("frames-polearm.tsv"),
                    "frame\tworld_tick\tmain_hand\tclip@seconds\n" + String.join("\n", rows) + "\n");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static void aim(Minecraft client, float yaw) {
        Vec3 eye = client.player.getEyePosition(1);
        Vec3 forward = Vec3.directionFromRotation(PITCH, yaw);
        Vec3 at = eye.subtract(forward.scale(RIDE_DISTANCE));
        RideCamera.pose = new RideCamera.Pose(at.x, at.y, at.z, yaw, PITCH);
    }

    private static void look(Minecraft client, float yaw, float pitch) {
        var player = client.player;
        player.setYRot(yaw);
        player.yRotO = yaw;
        player.setXRot(pitch);
        player.xRotO = pitch;
        player.setYHeadRot(FACING);
        player.yHeadRotO = FACING;
        player.setYBodyRot(FACING);
        player.yBodyRotO = FACING;
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static Item item(Identifier id) {
        return BuiltInRegistries.ITEM.getOptional(id).orElseThrow(() -> new AssertionError("没有这件物品：" + id));
    }

    private static String wornId(ServerPlayer player, String layer) {
        return ((PlayerStorage) player).bs3d$getInventory().getWornAccessoriesList().stream()
                .filter(worn -> worn.getLayer().equals(layer)).findFirst().orElseThrow().getId();
    }

    /** 剑匣、弓总挂着；A 是枪带里插铁矛，A 加背篓是再背一只骨架背篓，B 是铁矛直接挂（测试用直挂规则）。 */
    private static void wear(ServerPlayer player, Style style) {
        var storage = (PlayerStorage) player;
        var data = storage.bs3d$getInventory();
        var builder = data.toBuilder()
                .setFormatVersion(TransferService.SAVE_VERSION)
                .setRevision(data.getRevision() + 1)
                .clearWornAccessories()
                .clearWorn()
                .clearBar()
                .addWornAccessories(filled(player, "sword_case", AccessoryLayers.BACK_RIGHT,
                        new ItemStack(Items.IRON_SWORD), new ItemStack(Items.DIAMOND_SWORD)))
                .addWornAccessories(worn(player, new ItemStack(Items.BOW), UUID.randomUUID().toString(),
                        AccessoryLayers.BACK_LEFT));
        ItemStack spear = new ItemStack(item(SPEAR));
        if (style == Style.DIRECT) {
            builder.addWornAccessories(worn(player, spear, UUID.randomUUID().toString(), AccessoryLayers.BACK_LONG));
        } else {
            builder.addWornAccessories(filled(player, "spear_strap", AccessoryLayers.BACK_LONG, spear));
        }
        if (style == Style.STRAP_PACK) {
            builder.addWorn(WornContainer.newBuilder()
                    .setStackNbt(StackCodec.encode(ContainerItems.create(BASKET), player.registryAccess()))
                    .setMount(Mount.TORSO_BACK)
                    .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.TORSO_BACK)));
        }
        storage.bs3d$setInventory(builder.build());
    }

    private static WornAccessory filled(ServerPlayer player, String item, String layer, ItemStack... contents) {
        ItemStack stack = AccessoryItems.create(Identifier.fromNamespaceAndPath("bs3d_quickbar", item));
        AccessoryItems.setContents(stack, List.of(contents), player.registryAccess());
        return worn(player, stack, AccessoryItems.identity(stack), layer);
    }

    private static WornAccessory worn(ServerPlayer player, ItemStack stack, String id, String layer) {
        return WornAccessory.newBuilder().setId(id).setStackNbt(StackCodec.encode(stack, player.registryAccess()))
                .setLayer(layer).setBaseSize(Volumes.UNIT).build();
    }
}
