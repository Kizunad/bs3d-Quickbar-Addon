package dev.kizuna.bs3d.quickbar;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** 取用快慢：常人原速，弱的整段放慢，强的跳过起势；两头都有限度，到手时刻和画面对得上。 */
class DrawTimingTest {
    private static final int BASE = 20;
    private static final DrawClip CLIP = new DrawClip(BASE, 12);

    @Test
    void averageBodyPlaysTheClipAsAuthored() {
        assertEquals(new DrawTiming(12, 0, 1), DrawTiming.of(BASE, CLIP, 1));
    }

    @Test
    void weakBodySlowsTheWholeClip() {
        DrawTiming timing = DrawTiming.of(BASE, CLIP, 0.8);
        assertEquals(15, timing.handTicks());
        assertEquals(0, timing.skippedTicks());
        assertEquals(0.8f, timing.rate(), 1e-6f);
    }

    @Test
    void strongBodySkipsTheWindUp() {
        DrawTiming timing = DrawTiming.of(BASE, CLIP, 1.5);
        assertEquals(8, timing.handTicks());
        assertEquals(4, timing.skippedTicks());
        assertEquals(1f, timing.rate());
    }

    @Test
    void factorStaysWithinHalfAndOneAndAHalf() {
        assertEquals(6, DrawTiming.of(BASE, CLIP, 100).handTicks());
        assertEquals(18, DrawTiming.of(BASE, CLIP, 0.01).handTicks());
        // 参与的肌肉都没了：按最慢算，不是永远拿不出来。
        assertEquals(18, DrawTiming.of(BASE, CLIP, 0).handTicks());
    }
}
