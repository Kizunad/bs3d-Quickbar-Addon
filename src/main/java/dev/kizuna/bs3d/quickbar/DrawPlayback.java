package dev.kizuna.bs3d.quickbar;

import dev.kizuna.backpack3d.api.AccessoryDraw;
import dev.kizuna.playeranimation.server.ServerPlayerAnimations;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;

/**
 * 切到挂件格时播清单里的取用剪辑，剪辑的 equip 事件那一刻东西到手。快慢按 draw_muscles 此刻的爆发算，
 * 任何挂件都走这里（剧情的剑鞘也是），附属只要写清单和剪辑。
 */
final class DrawPlayback implements AccessoryDraw.Handler {
    private final Map<String, DrawClip> clips = new HashMap<>();

    @Override
    public int begin(ServerPlayer player, AccessoryDraw.Draw draw) {
        if (draw.hand() == InteractionHand.OFF_HAND) {
            // 主手拿不住、用副手取：该播左右镜像的同一段，但 PA 只按玩家自己的惯用手镜像，服务端没有「这一段镜像播」的口。
            // 镜像口补上之前副手不播动作、立刻到手，不拿别的剪辑凑。
            return 0;
        }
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
