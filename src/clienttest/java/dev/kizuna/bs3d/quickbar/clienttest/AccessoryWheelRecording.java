package dev.kizuna.bs3d.quickbar.clienttest;

import dev.kizuna.backpack3d.client.AccessoryWheel;
import dev.kizuna.backpack3d.client.VolumeModule;
import dev.kizuna.backpack3d.client.VolumeScreen;
import dev.kizuna.backpack3d.item.AccessoryLayers;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.server.HeldRedirect;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.inventoryui.client.ClientModule;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CameraType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 第 7 刀挂件轮盘的真客户端验收，一刻一帧拼 mp4，HUD 照常显示：
 * 身上没挂件时按轮盘键不弹轮盘、只给一句提示；穿上四件挂件和背上的弓后截原版快捷栏；
 * 按住轮盘键弹出轮盘，鼠标移到剑上（高亮），松开取剑，剑到手；再按住轮盘键选同一格收回；再选面包，到手就吃，吃完回原版栏。
 * 光标用测试输入的真鼠标移动；若测试窗口没抓住鼠标、原版不转视角，就退回直接喂给轮盘，frames.tsv 第一行记用的是哪种。
 */
public final class AccessoryWheelRecording implements FabricClientGameTest {
    private static final Path SHOTS = Path.of("screenshots");
    private static final int SETTLE = 20;
    private static final int HOLD_FRAMES = 8;
    private static final int MOVE_FRAMES = 12;
    private static final int AIM_FRAMES = 10;
    private static final int DRAW_FRAMES = 50;
    private static final int EAT_FRAMES = 60;
    private static final int HUNGRY = 10;
    // 每帧鼠标移动的窗口像素，十二帧把光标从中心推到外圈。
    private static final double STEP_PIXELS = 45;

    private final List<String> rows = new ArrayList<>();
    private String cursorPath = "";
    private int index;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"wheel".equals(System.getProperty("bs3d_quickbar.clienttest"))) {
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
            host.runCommand("execute as @a at @s run tp @s 0.5 ~ 0.5 0 20");
            context.runOnClient(client -> {
                client.gui.setScreen(null);
                client.options.setCameraType(CameraType.FIRST_PERSON);
            });
            context.waitFor(client -> module().ready());
            host.runOnServer(server -> player(server).getInventory().setItem(0, new ItemStack(Items.TORCH, 16)));
            context.waitTicks(SETTLE);

            // 没挂件：按轮盘键不弹轮盘，屏幕上方给一句提示。
            context.getInput().holdKey(wheel().key());
            for (int frame = 0; frame < HOLD_FRAMES; frame++) {
                frame(context, host, "none");
            }
            boolean opened = context.computeOnClient(client -> wheel().isOpen());
            context.getInput().releaseKey(wheel().key());
            if (opened) {
                throw new AssertionError("身上没挂件按轮盘键也弹出了轮盘");
            }
            context.takeScreenshot("wheel-none");

            host.runOnServer(server -> AccessoryDrawRecording.wear(player(server), Items.BOW));
            context.waitFor(client -> module().state().getAccessoriesCount() == 5);
            context.waitTicks(SETTLE);
            context.takeScreenshot("hud-vanilla");

            // 背包三维页：人物脚下挂件条的每个标签前画组图标，展开工具套看空格底图。
            context.runOnClient(client -> module().openVolume());
            context.waitFor(client -> client.gui.screen() instanceof VolumeScreen);
            context.waitTicks(SETTLE);
            context.runOnClient(client -> {
                var screen = (VolumeScreen) client.gui.screen();
                module().state().getAccessoriesList().stream()
                        .filter(accessory -> accessory.getIcon().endsWith("/tool_roll"))
                        .findFirst()
                        .ifPresent(accessory -> screen.openAccessory(accessory.getId()));
            });
            context.waitTicks(SETTLE);
            context.takeScreenshot("strip-icons");
            context.runOnClient(client -> client.gui.setScreen(null));
            context.waitTicks(SETTLE);

            QuickSlotRef sword = slot(host, AccessoryLayers.BACK_RIGHT, 0);
            QuickSlotRef bread = slot(host, AccessoryLayers.LEFT_HIP, 0);

            // 取剑。
            choose(context, host, sword, "take", true);
            context.takeScreenshot("wheel-open");
            release(context, host, "take", DRAW_FRAMES);
            boolean held = host.computeOnServer(server -> player(server).getMainHandItem().is(Items.IRON_SWORD));
            if (!held) {
                throw new AssertionError("轮盘选剑后剑没到手");
            }
            // 再选同一格：收回，回到原版栏，手里是火把。
            choose(context, host, sword, "retract", true);
            release(context, host, "retract", SETTLE);
            boolean back = host.computeOnServer(server -> !HeldRedirect.active(player(server))
                    && player(server).getMainHandItem().is(Items.TORCH));
            if (!back) {
                throw new AssertionError("再选手里的剑没收回");
            }
            // 选面包：到手就吃，吃完面包少一个、回原版栏。
            host.runOnServer(server -> player(server).getFoodData().setFoodLevel(HUNGRY));
            choose(context, host, bread, "eat", true);
            release(context, host, "eat", DRAW_FRAMES + EAT_FRAMES);
            boolean ate = host.computeOnServer(server -> !HeldRedirect.active(player(server))
                    && player(server).getFoodData().getFoodLevel() > HUNGRY);
            if (!ate) {
                throw new AssertionError("选面包后没吃或没回原版栏");
            }
            context.waitTicks(SETTLE);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        System.out.println("BS3D_QUICKBAR_WHEEL_OK " + cursorPath);
    }

    /** 按住轮盘键，光标从中心推向目标格，停在那里几帧；check 为真时核对高亮的就是它。 */
    private void choose(ClientGameTestContext context, TestServerContext host, QuickSlotRef target, String name,
                        boolean check) {
        context.getInput().holdKey(wheel().key());
        context.waitFor(client -> wheel().isOpen());
        // 轮盘画过一帧才有排布，之后才算得出目标格的方向。
        context.waitTicks(2);
        double[] aim = context.computeOnClient(client -> {
            AccessoryWheel wheel = wheel();
            double[] before = wheel.cursor();
            wheel.point(target);
            double[] goal = wheel.cursor();
            wheel.center();
            return new double[] {goal[0] - before[0], goal[1] - before[1]};
        });
        double length = Math.hypot(aim[0], aim[1]);
        for (int frame = 0; frame < MOVE_FRAMES; frame++) {
            double dx = aim[0] / length * STEP_PIXELS;
            double dy = aim[1] / length * STEP_PIXELS;
            double[] before = context.computeOnClient(client -> wheel().cursor());
            context.getInput().moveCursor(dx, dy);
            frame(context, host, name);
            double[] after = context.computeOnClient(client -> wheel().cursor());
            if (after[0] == before[0] && after[1] == before[1]) {
                // 测试窗口没抓鼠标，原版不走转视角那一步：直接喂给轮盘，换算和真鼠标一样。
                cursorPath = "direct";
                context.runOnClient(client -> wheel().move(dx, dy));
            } else if (cursorPath.isEmpty()) {
                cursorPath = "mouse";
            }
        }
        for (int frame = 0; frame < AIM_FRAMES; frame++) {
            frame(context, host, name);
        }
        QuickSlotRef hovered = context.computeOnClient(client -> wheel().hovered());
        if (check && !target.equals(hovered)) {
            throw new AssertionError(name + "：光标停在目标格方向，高亮的却是 " + hovered);
        }
    }

    private void release(ClientGameTestContext context, TestServerContext host, String name, int frames) {
        context.getInput().releaseKey(wheel().key());
        for (int frame = 0; frame < frames; frame++) {
            frame(context, host, name);
        }
        writeRows();
    }

    private void frame(ClientGameTestContext context, TestServerContext host, String name) {
        context.waitTick();
        String file = String.format(Locale.ROOT, "wheel-%04d", index++);
        String hovered = context.computeOnClient(client -> {
            AccessoryDrawRecording.capture(client, SHOTS.resolve(file + ".png"));
            QuickSlotRef ref = wheel().hovered();
            return ref == null ? "-" : ref.getAccessory().substring(0, 8) + "#" + ref.getSlot();
        });
        String hand = host.computeOnServer(server -> {
            ItemStack stack = player(server).getMainHandItem();
            return stack.isEmpty() ? "-" : BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        });
        rows.add(file + "\t" + name + "\t" + hovered + "\t" + hand);
    }

    private void writeRows() {
        try {
            Files.writeString(Path.of("wheel-frames.tsv"), "# cursor=" + cursorPath + "\nframe\tstep\thovered\tmain_hand\n"
                    + String.join("\n", rows) + "\n");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static QuickSlotRef slot(TestServerContext host, String layer, int index) {
        String id = host.computeOnServer(server -> ((PlayerStorage) player(server)).bs3d$getInventory()
                .getWornAccessoriesList().stream().filter(worn -> worn.getLayer().equals(layer))
                .findFirst().orElseThrow().getId());
        return QuickSlotRef.newBuilder().setAccessory(id).setSlot(index).build();
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static AccessoryWheel wheel() {
        return AccessoryWheel.instance();
    }

    private static VolumeModule module() {
        return FabricLoader.getInstance().getEntrypoints("kizuna_inventory_ui", ClientModule.class).stream()
                .filter(value -> value instanceof VolumeModule)
                .map(VolumeModule.class::cast)
                .findFirst()
                .orElseThrow();
    }
}
