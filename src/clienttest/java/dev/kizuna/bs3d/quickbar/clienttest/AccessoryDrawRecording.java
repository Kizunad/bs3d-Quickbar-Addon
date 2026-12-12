package dev.kizuna.bs3d.quickbar.clienttest;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.AccessoryLayers;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornAccessory;
import dev.kizuna.backpack3d.server.HeldRedirect;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.TransferService;
import dev.kizuna.playeranimation.client.PlayerAnimationClient;
import dev.kizuna.playeranimation.client.PlayerPlayback;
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
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;

/**
 * 真客户端逐刻连拍，一刻一帧，拿去拼 mp4。先拍斜背：剑匣右肩到左腰、弓左肩到右腰，站着绕一圈、走路、蹲着走。
 * 再拍六种挂件的取用：只切挂件栏的格，动作、快慢和到手时刻都由正式代码自己来，正面、右后各一遍。
 * frames.tsv 逐帧记世界刻、主手里的东西和本人在播的剪辑。
 */
public final class AccessoryDrawRecording implements FabricClientGameTest {
    private static final Path SHOTS = Path.of("screenshots");
    private static final int WIDTH = 1280;
    private static final int HEIGHT = 720;
    private static final int FOV = 40;
    private static final float PITCH = 8;
    private static final int SETTLE = 20;
    // 人朝南站（偏航 0）；第三人称背后镜头的偏航就是从哪一侧看：0 正后，正数左后，负数右后，180 正面。
    private static final float FACING = 0;
    private static final float LEFT_REAR = 45;
    private static final float RIGHT_REAR = -45;
    private static final float FRONT = 150;
    private static final int TURN_FRAMES = 90;
    private static final float TURN_STEP = 360f / TURN_FRAMES;
    private static final int WALK_FRAMES = 50;
    private static final int LEAD = 6;
    // 最长的一段 26 刻，身体最差时放慢到 1.5 倍，再留几刻看拿稳。
    private static final int DRAW_FRAMES = 48;

    private record Shot(String clip, String layer, Item expected) {}

    private static final List<Shot> FIRST = List.of(
            new Shot("draw_sword_case", AccessoryLayers.BACK_RIGHT, Items.IRON_SWORD),
            new Shot("draw_bow", AccessoryLayers.BACK_LEFT, Items.BOW),
            new Shot("draw_tool_roll", AccessoryLayers.RIGHT_THIGH, Items.IRON_PICKAXE),
            new Shot("draw_food_pouch", AccessoryLayers.LEFT_HIP, Items.BREAD),
            new Shot("draw_medicine_case", AccessoryLayers.LEFT_ARM, Items.POTION));
    private static final List<Shot> SECOND = List.of(
            new Shot("draw_crossbow", AccessoryLayers.BACK_LEFT, Items.CROSSBOW));

    private final List<String> rows = new ArrayList<>();
    private long previous;

    @Override
    public void runTest(ClientGameTestContext context) {
        // 同一个客户端测试模组里有两段录像，按 -Dbs3d_quickbar.clienttest 选；不写就是这一段（老的 accessory-draw 场景）。
        String scene = System.getProperty("bs3d_quickbar.clienttest", "accessory-draw");
        if (!"accessory-draw".equals(scene)) {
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
            host.runOnServer(server -> wear(player(server), Items.BOW));
            home(context, host);
            slings(context, host);
            draws(context, host, FIRST);
            host.runOnServer(server -> wear(player(server), Items.CROSSBOW));
            draws(context, host, SECOND);
            // 截图是异步落盘的，关世界前等最后几张写完。
            context.waitTicks(SETTLE);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private void slings(ClientGameTestContext context, TestServerContext host) {
        for (int index = 0; index < TURN_FRAMES; index++) {
            frame(context, host, "sling_turn", index, index * TURN_STEP);
        }
        writeRows();
        walk(context, host, "sling_walk_left", LEFT_REAR, false);
        walk(context, host, "sling_walk_right", RIGHT_REAR, false);
        walk(context, host, "sling_crouch", LEFT_REAR, true);
    }

    private void walk(ClientGameTestContext context, TestServerContext host, String name, float camera, boolean crouch) {
        home(context, host);
        context.runOnClient(client -> {
            client.options.keyShift.setDown(crouch);
            client.options.keyUp.setDown(true);
        });
        for (int index = 0; index < WALK_FRAMES; index++) {
            frame(context, host, name, index, camera);
        }
        context.runOnClient(client -> {
            client.options.keyUp.setDown(false);
            client.options.keyShift.setDown(false);
        });
        writeRows();
    }

    private void draws(ClientGameTestContext context, TestServerContext host, List<Shot> shots) {
        for (Shot shot : shots) {
            draw(context, host, shot, "front", FRONT);
            draw(context, host, shot, "back", RIGHT_REAR);
        }
    }

    private void draw(ClientGameTestContext context, TestServerContext host, Shot shot, String view, float camera) {
        home(context, host);
        String name = shot.clip() + "-" + view;
        for (int index = 0; index < LEAD; index++) {
            frame(context, host, name, index, camera);
        }
        int before = rows.size();
        host.runOnServer(server -> {
            var player = player(server);
            HeldRedirect.switchBar(player, true, QuickSlotRef.newBuilder()
                    .setAccessory(wornId(player, shot.layer())).setSlot(0).build());
        });
        for (int index = LEAD; index < LEAD + DRAW_FRAMES; index++) {
            frame(context, host, name, index, camera);
        }
        writeRows();
        if (rows.subList(before, rows.size()).stream().noneMatch(row -> row.contains(shot.clip() + "@"))) {
            throw new AssertionError(name + "：切格后没播取用动作");
        }
        boolean held = host.computeOnServer(server -> player(server).getMainHandItem().is(shot.expected()));
        if (!held) {
            throw new AssertionError(name + "：动作放完东西没到手");
        }
        host.runOnServer(server -> HeldRedirect.switchBar(player(server), false, null));
    }

    private static void home(ClientGameTestContext context, TestServerContext host) {
        host.runCommand("execute as @a at @s run tp @s 0.5 ~ 0.5 0 0");
        context.waitTicks(SETTLE);
    }

    /**
     * 过一刻，镜头转到 camera 截一张再转回来：人一直朝 FACING，走路方向和躯干不跟着镜头走。
     * 不用测试框架的 takeScreenshot：它要空等几刻把图读回来，相邻两帧就不是相邻两刻了。
     */
    private void frame(ClientGameTestContext context, TestServerContext host, String name, int index, float camera) {
        context.waitTick();
        String file = String.format(Locale.ROOT, "%s-%03d", name, index);
        String clips = context.computeOnClient(client -> {
            look(client, camera, PITCH);
            capture(client, SHOTS.resolve(file + ".png"));
            look(client, FACING, 0);
            return playing(client);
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

    /** 在客户端线程按录像尺寸把当前画面重画一遍，存图异步进行，世界不多走一刻。 */
    static void capture(Minecraft client, Path path) {
        var renderer = client.gameRenderer;
        var window = client.getWindow();
        int shownWidth = window.getWidth();
        int shownHeight = window.getHeight();
        var target = renderer.mainRenderTarget();
        try {
            window.setWidth(WIDTH);
            window.setHeight(HEIGHT);
            target.resize(WIDTH, HEIGHT);
            renderer.update(DeltaTracker.ONE);
            renderer.extract(DeltaTracker.ONE, true /* renderLevel */);
            renderer.render(DeltaTracker.ONE, true /* renderLevel */);
            RenderSystem.getDevice().createCommandEncoder().submit();
            Screenshot.takeScreenshot(target, image -> {
                try (image) {
                    image.writeToFile(path);
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            });
        } finally {
            window.setWidth(shownWidth);
            window.setHeight(shownHeight);
            target.resize(shownWidth, shownHeight);
        }
    }

    /** 每拍完一段就写一遍，后面的段失败了前面的也能用。 */
    private void writeRows() {
        try {
            Files.writeString(Path.of("frames.tsv"),
                    "frame\tworld_tick\tmain_hand\tclip@seconds\n" + String.join("\n", rows) + "\n");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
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

    private static String playing(Minecraft client) {
        var playback = PlayerAnimationClient.PLAYBACK.player(client.player.getUUID());
        if (playback == null) {
            return "";
        }
        List<String> clips = new ArrayList<>();
        for (var clip : playback.active(PlayerPlayback.now(1))) {
            clips.add(String.format(Locale.ROOT, "%s@%.3f", clip.entry().id(), clip.time()));
        }
        return String.join(" ", clips);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static String wornId(ServerPlayer player, String layer) {
        return ((PlayerStorage) player).bs3d$getInventory().getWornAccessoriesList().stream()
                .filter(worn -> worn.getLayer().equals(layer)).findFirst().orElseThrow().getId();
    }

    /** 穿戴是前置状态，直接写存档，每次整套换掉；挂件栏还记着上一套的格，一起清掉。 */
    static void wear(ServerPlayer player, Item ranged) {
        ItemStack potion = PotionContents.createItemStack(Items.POTION, Potions.HEALING);
        var storage = (PlayerStorage) player;
        var data = storage.bs3d$getInventory();
        storage.bs3d$setInventory(data.toBuilder()
                .setFormatVersion(TransferService.SAVE_VERSION)
                .setRevision(data.getRevision() + 1)
                .clearWornAccessories()
                .clearBar()
                .addWornAccessories(filled(player, "sword_case", AccessoryLayers.BACK_RIGHT,
                        new ItemStack(Items.IRON_SWORD), new ItemStack(Items.DIAMOND_SWORD)))
                .addWornAccessories(worn(player, new ItemStack(ranged), UUID.randomUUID().toString(),
                        AccessoryLayers.BACK_LEFT))
                .addWornAccessories(filled(player, "tool_roll", AccessoryLayers.RIGHT_THIGH,
                        new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.IRON_AXE), new ItemStack(Items.IRON_SHOVEL),
                        new ItemStack(Items.STONE_HOE), new ItemStack(Items.SHEARS)))
                .addWornAccessories(filled(player, "food_pouch", AccessoryLayers.LEFT_HIP,
                        new ItemStack(Items.BREAD), new ItemStack(Items.COOKED_PORKCHOP), new ItemStack(Items.APPLE)))
                .addWornAccessories(filled(player, "medicine_case", AccessoryLayers.LEFT_ARM,
                        potion, potion.copy(), potion.copy()))
                .build());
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
