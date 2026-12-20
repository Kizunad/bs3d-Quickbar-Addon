package dev.kizuna.bs3d.quickbar.clienttest;

import com.mojang.blaze3d.systems.RenderSystem;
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
import dev.kizuna.playeranimation.client.PlayerAnimationClient;
import dev.kizuna.playeranimation.client.PlayerPlayback;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
 * 吃的、喝的是一次性取用：到手就吃或喝，用完回原版栏；另拍一段饱着选面包，吃不下直接收回。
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
    // 到手后吃面包、喝药水照原版 32 刻，再留几刻看回原版栏。
    private static final int USE_FRAMES = 40;
    private static final int HUNGRY = 10;
    private static final float HURT = 10;

    /** 取用之后该看到什么。 */
    private enum After { HELD, EATEN, DRUNK, REFUSED }

    private record Shot(String clip, String layer, Item expected, After after) {
        Shot(String clip, String layer, Item expected) {
            this(clip, layer, expected, After.HELD);
        }
    }

    private static final List<Shot> FIRST = List.of(
            new Shot("draw_sword_case", AccessoryLayers.BACK_RIGHT, Items.IRON_SWORD),
            new Shot("draw_bow", AccessoryLayers.BACK_LEFT, Items.BOW),
            new Shot("draw_tool_roll", AccessoryLayers.RIGHT_THIGH, Items.IRON_PICKAXE),
            new Shot("draw_food_pouch", AccessoryLayers.LEFT_HIP, Items.BREAD, After.EATEN),
            new Shot("draw_medicine_case", AccessoryLayers.LEFT_ARM, Items.POTION, After.DRUNK));
    // 饱着选面包：动作照放，到手吃不下，面包收回、回原版栏。只拍正面。
    private static final Shot FULL =
            new Shot("draw_food_pouch", AccessoryLayers.LEFT_HIP, Items.BREAD, After.REFUSED);
    private static final List<Shot> SECOND = List.of(
            new Shot("draw_crossbow", AccessoryLayers.BACK_LEFT, Items.CROSSBOW));

    /** 斜挎包和同侧挂件同穿的一组；camera 是看得见那一侧的镜头偏航。 */
    private record Beside(String name, Map<String, Mount> bags, float camera, Shot draw) {}

    private static final List<Beside> BESIDE = List.of(
            new Beside("pi_kua_bao", Map.of("pi_kua_bao", Mount.TORSO_FRONT), -FRONT,
                    new Shot("draw_tool_roll_beside", AccessoryLayers.RIGHT_THIGH, Items.IRON_PICKAXE)),
            new Beside("bu_kua_bao", Map.of("bu_kua_bao", Mount.TORSO_FRONT), LEFT_REAR,
                    new Shot("draw_food_pouch_beside", AccessoryLayers.LEFT_HIP, Items.BREAD, After.EATEN)),
            new Beside("bu_kua_bao_pack", Map.of("bu_kua_bao", Mount.TORSO_FRONT, "mu_bei_xiang", Mount.TORSO_BACK),
                    LEFT_REAR, null),
            new Beside("pi_kua_bao_gourd", Map.of("pi_kua_bao", Mount.TORSO_FRONT, "yao_hu_lu", Mount.WAIST_RIGHT_FRONT),
                    -FRONT, null),
            new Beside("bu_kua_bao_gourd", Map.of("bu_kua_bao", Mount.TORSO_FRONT, "yao_hu_lu", Mount.WAIST_LEFT_BACK),
                    LEFT_REAR, null));

    private final List<String> rows = new ArrayList<>();
    private long previous;
    private Item ranged = Items.BOW;

    @Override
    public void runTest(ClientGameTestContext context) {
        // 同一个客户端测试模组里有两段录像，按 -Dbs3d_quickbar.clienttest 选；不写就是这一段（老的 accessory-draw 场景）。
        String scene = System.getProperty("bs3d_quickbar.clienttest", "accessory-draw");
        boolean besideDraws = "sling-side-draw".equals(scene);
        boolean beside = besideDraws || "sling-side".equals(scene);
        if (!"accessory-draw".equals(scene) && !beside) {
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
            if (beside) {
                for (Beside pair : BESIDE) {
                    if (!besideDraws) {
                        beside(context, host, pair);
                    }
                    if (pair.draw() != null) {
                        besideDraw(context, host, pair, "front", FRONT, false);
                        besideDraw(context, host, pair, "side", pair.camera(), false);
                        besideDraw(context, host, pair, "walk", FRONT, true);
                    }
                }
                context.waitTicks(SETTLE);
                return;
            }
            host.runOnServer(server -> wear(player(server), ranged));
            home(context, host);
            slings(context, host);
            draws(context, host, FIRST);
            ranged = Items.CROSSBOW;
            host.runOnServer(server -> wear(player(server), ranged));
            draws(context, host, SECOND);
            draw(context, host, FULL, "full", FRONT);
            // 截图是异步落盘的，关世界前等最后几张写完。
            context.waitTicks(SETTLE);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** 同侧背着斜挎包，挂件让开：转一圈、走、蹲着走。 */
    private void beside(ClientGameTestContext context, TestServerContext host, Beside pair) {
        host.runOnServer(server -> wearBeside(player(server), pair));
        home(context, host);
        for (int index = 0; index < TURN_FRAMES; index++) {
            frame(context, host, "beside_" + pair.name() + "_turn", index, index * TURN_STEP);
        }
        writeRows();
        walk(context, host, "beside_" + pair.name() + "_walk", pair.camera(), false);
        walk(context, host, "beside_" + pair.name() + "_crouch", pair.camera(), true);
        // 挂件让到了身前，蹲下会碰腿，从正面也看一遍。
        walk(context, host, "beside_" + pair.name() + "_crouch_front", FRONT, true);
    }

    /** 让位时的取用：播的得是 beside_sling 里点名的那一段，手要够到新位置。walking 是边走边取，下身照走。 */
    private void besideDraw(ClientGameTestContext context, TestServerContext host, Beside pair, String view, float camera,
            boolean walking) {
        Shot shot = pair.draw();
        home(context, host);
        host.runOnServer(server -> wearBeside(player(server), pair));
        prepare(host, shot.after());
        int stocked = shot.after() == After.HELD ? 0 : host.computeOnServer(server -> stock(player(server), shot));
        String name = "beside_" + pair.name() + "_" + shot.clip() + "-" + view;
        context.runOnClient(client -> client.options.keyUp.setDown(walking));
        int before = rows.size();
        int frames = LEAD + DRAW_FRAMES + (shot.after() == After.EATEN ? USE_FRAMES : 0);
        for (int index = 0; index < frames; index++) {
            if (index == LEAD) {
                host.runOnServer(server -> HeldRedirect.switchBar(player(server), true, QuickSlotRef.newBuilder()
                        .setAccessory(wornId(player(server), shot.layer())).setSlot(0).build()));
            }
            frame(context, host, name, index, camera);
        }
        context.runOnClient(client -> client.options.keyUp.setDown(false));
        writeRows();
        List<String> segment = rows.subList(before, rows.size());
        if (segment.stream().noneMatch(row -> row.contains(shot.clip() + "@"))) {
            throw new AssertionError(name + "：切格后没播让位的取用动作");
        }
        if (shot.after() == After.HELD) {
            if (!host.computeOnServer(server -> player(server).getMainHandItem().is(shot.expected()))) {
                throw new AssertionError(name + "：动作放完东西没到手");
            }
            host.runOnServer(server -> HeldRedirect.switchBar(player(server), false, null));
        } else {
            check(host, name, shot, stocked, segment);
        }
        context.waitTicks(SETTLE);
    }

    private static void wearBeside(ServerPlayer player, Beside pair) {
        wear(player, Items.BOW);
        var storage = (PlayerStorage) player;
        var data = storage.bs3d$getInventory();
        var next = data.toBuilder().setRevision(data.getRevision() + 1).clearWorn();
        for (var bag : pair.bags().entrySet()) {
            next.addWorn(WornContainer.newBuilder()
                    .setStackNbt(StackCodec.encode(ContainerItems.create(
                            Identifier.fromNamespaceAndPath("bs3d", bag.getKey())), player.registryAccess()))
                    .setMount(bag.getValue())
                    .setWaistAngleDegrees(ContainerTree.defaultAngle(bag.getValue())));
        }
        storage.bs3d$setInventory(next.build());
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
        if (shot.after() != After.HELD) {
            // 上一遍吃掉、喝掉了一份，格里换了东西；每遍都从装满的一套起。
            host.runOnServer(server -> wear(player(server), ranged));
        }
        prepare(host, shot.after());
        // 弓、弩是直接挂着的单件，不是登记挂件，没有格内份数可数。
        int stocked = shot.after() == After.HELD ? 0 : host.computeOnServer(server -> stock(player(server), shot));
        int before = rows.size();
        host.runOnServer(server -> {
            var player = player(server);
            HeldRedirect.switchBar(player, true, QuickSlotRef.newBuilder()
                    .setAccessory(wornId(player, shot.layer())).setSlot(0).build());
        });
        int frames = DRAW_FRAMES + (shot.after() == After.EATEN || shot.after() == After.DRUNK ? USE_FRAMES : 0);
        for (int index = LEAD; index < LEAD + frames; index++) {
            frame(context, host, name, index, camera);
        }
        writeRows();
        List<String> segment = rows.subList(before, rows.size());
        if (segment.stream().noneMatch(row -> row.contains(shot.clip() + "@"))) {
            throw new AssertionError(name + "：切格后没播取用动作");
        }
        if (shot.after() == After.HELD) {
            boolean held = host.computeOnServer(server -> player(server).getMainHandItem().is(shot.expected()));
            if (!held) {
                throw new AssertionError(name + "：动作放完东西没到手");
            }
            host.runOnServer(server -> HeldRedirect.switchBar(player(server), false, null));
            return;
        }
        check(host, name, shot, stocked, segment);
    }

    /** 一次性取用前把人弄成用得上的样子：饿一半、掉一半血；拍「吃不下」时喂饱。 */
    private static void prepare(TestServerContext host, After after) {
        host.runOnServer(server -> {
            var player = player(server);
            var food = player.getFoodData();
            switch (after) {
                case EATEN -> {
                    food.setFoodLevel(HUNGRY);
                    food.setSaturation(0);
                }
                case REFUSED -> food.setFoodLevel(20);
                case DRUNK -> player.setHealth(HURT);
                case HELD -> {}
            }
        });
    }

    /** 一次性取用放完：吃了喝了就少一份、饱食或血涨了；吃不下就一份不少、饱食不变；都已回原版栏、手里空着（喝完的空瓶除外，它进原版背包）。 */
    private static void check(TestServerContext host, String name, Shot shot, int stocked, List<String> segment) {
        String hand = BuiltInRegistries.ITEM.getKey(shot.expected()).getPath();
        String failure = host.computeOnServer(server -> {
            var player = player(server);
            if (HeldRedirect.active(player)) {
                return "没自动回原版栏";
            }
            // 喝完剩的空瓶放不回药匣那一格，按 HeldRedirect.set 进原版背包；原版背包先填选中的空格，所以多半就在主手。
            int bottles = player.getInventory().countItem(Items.GLASS_BOTTLE);
            ItemStack main = player.getMainHandItem();
            if (!main.isEmpty() && !(shot.after() == After.DRUNK && main.is(Items.GLASS_BOTTLE))) {
                return "回原版栏后主手不是原来的空手，而是 " + main;
            }
            if (shot.after() == After.DRUNK) {
                if (bottles != 1) {
                    return "喝完应多出一个空瓶进原版背包，现在有 " + bottles;
                }
                // 收掉空瓶，下一遍还从空手起。
                var inventory = player.getInventory();
                for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                    if (inventory.getItem(slot).is(Items.GLASS_BOTTLE)) {
                        inventory.setItem(slot, ItemStack.EMPTY);
                    }
                }
            }
            int left = stock(player, shot);
            return switch (shot.after()) {
                case EATEN -> left != stocked - 1 ? "面包应少一个，前 " + stocked + " 后 " + left
                        : player.getFoodData().getFoodLevel() <= HUNGRY ? "吃完饱食没涨" : null;
                case DRUNK -> left != stocked - 1 ? "药水应少一瓶，前 " + stocked + " 后 " + left
                        : player.getHealth() <= HURT ? "喝完血没涨" : null;
                case REFUSED -> left != stocked ? "吃不下却少了面包，前 " + stocked + " 后 " + left
                        : player.getFoodData().getFoodLevel() != 20 ? "吃不下饱食却变了" : null;
                case HELD -> null;
            };
        });
        if (failure != null) {
            throw new AssertionError(name + "：" + failure);
        }
        // 吃、喝要拿在手里用一阵；吃不下是到手那一刻就收回，录像里看不到也对。
        if (shot.after() != After.REFUSED && segment.stream().noneMatch(row -> row.split("\t")[2].equals(hand))) {
            throw new AssertionError(name + "：吃喝时东西一直没在手上");
        }
    }

    /** 这件挂件里还有几份要取的东西。 */
    private static int stock(ServerPlayer player, Shot shot) {
        var worn = ((PlayerStorage) player).bs3d$getInventory().getWornAccessoriesList().stream()
                .filter(entry -> entry.getLayer().equals(shot.layer())).findFirst().orElseThrow();
        ItemStack accessory = StackCodec.decode(worn.getStackNbt(), player.registryAccess());
        return AccessoryItems.contents(accessory, player.registryAccess()).stream()
                .filter(stack -> stack.is(shot.expected())).mapToInt(ItemStack::getCount).sum();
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

    static String playing(Minecraft client) {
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
