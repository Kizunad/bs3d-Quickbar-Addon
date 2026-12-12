package dev.kizuna.bs3d.quickbar;

/**
 * 一次取用的快慢。基础刻数是常人做完整段动作的用时，除以爆发比，系数夹在 0.5 到 1.5。
 * PA 的自由播放只许放慢：慢的整段放慢播；快的跳过开头的起势，从中途接进去，正好在该到手的那一刻走到 equip。
 *
 * @param handTicks 几刻后到手，至少 1
 * @param skippedTicks 剪辑从第几刻播起
 * @param rate 播放速度，不超过 1
 */
record DrawTiming(int handTicks, int skippedTicks, float rate) {
    static final double FASTEST = 0.5;
    static final double SLOWEST = 1.5;

    static DrawTiming of(int baseTicks, DrawClip clip, double burstRatio) {
        double factor = burstRatio > 0 ? Math.clamp(1 / burstRatio, FASTEST, SLOWEST) : SLOWEST;
        double totalTicks = baseTicks * factor;
        double rate = clip.lengthTicks() / totalTicks;
        int handTicks = Math.max(1, (int) Math.round(clip.equipTicks() / rate));
        if (rate <= 1) {
            return new DrawTiming(handTicks, 0, (float) rate);
        }
        int skipped = Math.max(0, (int) Math.round(clip.equipTicks()) - handTicks);
        return new DrawTiming(handTicks, skipped, 1);
    }
}
