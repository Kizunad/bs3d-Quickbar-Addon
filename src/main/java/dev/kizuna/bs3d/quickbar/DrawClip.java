package dev.kizuna.bs3d.quickbar;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 取用剪辑里服务端要用的两个时刻，直接读 PA 随包的剪辑文件，不在清单里再抄一份。
 *
 * @param lengthTicks 剪辑全长，单位刻
 * @param equipTicks 东西到手的时刻（时间线上的 equip 事件），单位刻
 */
record DrawClip(double lengthTicks, double equipTicks) {
    private static final String DIRECTORY = "/assets/kizuna_players_animation/animations/";
    private static final String PREFIX = "animation.kizuna_players_animation.player.";
    private static final String EQUIP = "equip";
    private static final double TICKS_PER_SECOND = 20;

    static DrawClip load(String id) {
        String resource = DIRECTORY + id + ".animation.json";
        try (InputStream input = DrawClip.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IllegalStateException("取用剪辑不在 PA 里：" + id);
            }
            return parse(id, JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject());
        } catch (IOException failure) {
            throw new UncheckedIOException("读不了取用剪辑 " + id, failure);
        }
    }

    static DrawClip parse(String id, JsonObject file) {
        JsonObject animation = file.getAsJsonObject("animations").getAsJsonObject(PREFIX + id);
        double length = animation.get("animation_length").getAsDouble();
        for (Map.Entry<String, JsonElement> entry : animation.getAsJsonObject("timeline").entrySet()) {
            if (entry.getValue().toString().contains(EQUIP)) {
                return new DrawClip(length * TICKS_PER_SECOND, Double.parseDouble(entry.getKey()) * TICKS_PER_SECOND);
            }
        }
        throw new IllegalStateException("取用剪辑 " + id + " 的时间线没有 equip 事件");
    }
}
