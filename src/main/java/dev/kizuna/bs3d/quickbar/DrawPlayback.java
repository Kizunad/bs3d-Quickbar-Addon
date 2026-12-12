package dev.kizuna.bs3d.quickbar;

import dev.kizuna.backpack3d.api.AccessoryDraw;
import dev.kizuna.playeranimation.server.ServerPlayerAnimations;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * 切到挂件格时播清单里的取用剪辑，剪辑的 equip 事件那一刻东西到手。快慢按 draw_muscles 此刻的爆发算，
 * 任何挂件都走这里（剧情的剑鞘也是），附属只要写清单和剪辑。
 */
final class DrawPlayback implements AccessoryDraw.Handler {
    private final Map<String, DrawClip> clips = new HashMap<>();

    @Override
    public int begin(ServerPlayer player, AccessoryDraw.Draw draw) {
        String id = clipId(draw);
        DrawClip clip = clips.computeIfAbsent(id, DrawClip::load);
        DrawTiming timing = DrawTiming.of(draw.type().drawTicks(), clip,
                MuscleBurst.ratio(player, draw.type().drawMuscles()));
        // 刚开服的头几刻世界时间不够往前推，就从头播。
        long start = Math.max(0, player.level().getGameTime() - timing.skippedTicks());
        ServerPlayerAnimations.playFrom(player, id, start, timing.rate());
        return timing.handTicks();
    }

    @Override
    public void cancelled(ServerPlayer player, AccessoryDraw.Draw draw) {
        ServerPlayerAnimations.stop(player, clipId(draw));
    }

    private static String clipId(AccessoryDraw.Draw draw) {
        // 清单写「命名空间:剪辑」，PA 的剪辑 ID 全局唯一、不带命名空间。
        return Identifier.parse(draw.type().drawAnimation()).getPath();
    }
}
