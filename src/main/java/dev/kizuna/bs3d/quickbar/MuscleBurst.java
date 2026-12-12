package dev.kizuna.bs3d.quickbar;

import dev.kizuna.meridian.core.TissueCapabilities;
import dev.kizuna.meridian.protocol.BodyProtobuf;
import dev.kizuna.meridian.protocol.HealthHostProtobuf;
import dev.kizuna.meridian.protocol.MeridianProtocol;
import dev.kizuna.meridian.protocol.pb.BodyMessages;
import dev.kizuna.meridian.protocol.pb.HealthHostMessages.HealthHostRequest;
import dev.kizuna.meridian.protocol.pb.HealthHostMessages.HealthHostResponse;
import dev.kizuna.meridian.server.BodyHealthHost;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;

/** 一组肌肉此刻的爆发 ÷ 基础爆发，逐块求比再平均；成长、疲劳、伤势都由 Framework 算在里面。 */
final class MuscleBurst {
    private static final String HEALTH_HOST_ENTRYPOINT = "meridian_health_host";

    private MuscleBurst() {}

    static double ratio(ServerPlayer player, List<String> muscles) {
        var message = inspect(player);
        if (message.isEmpty()) {
            return 1;
        }
        var body = BodyProtobuf.fromMessage(message.get());
        double sum = 0;
        int count = 0;
        for (var tissue : body.structure().tissues()) {
            if (muscles.contains(tissue.id().value()) && tissue.capacity().burstWatts() > 0) {
                sum += TissueCapabilities.available(body, tissue.id()).burstWatts() / tissue.capacity().burstWatts();
                count++;
            }
        }
        // 参与的肌肉一块都不在了（断了手臂）：使不上劲，按最慢算。
        return count == 0 ? 0 : sum / count;
    }

    /** 玩家的身体，读法和囚禁附属相同：问健康宿主，推进到此刻再返回。 */
    static Optional<BodyMessages.BodySnapshot> inspect(ServerPlayer player) {
        byte[] request = HealthHostProtobuf.encodeRequest(HealthHostRequest.newBuilder()
                .setProtocolVersion(MeridianProtocol.VERSION)
                .setRequestId(UUID.randomUUID().toString())
                .setSubjectId(player.getStringUUID())
                .setInspect(true)
                .build());
        for (BodyHealthHost host : FabricLoader.getInstance()
                .getEntrypoints(HEALTH_HOST_ENTRYPOINT, BodyHealthHost.class)) {
            HealthHostResponse response = HealthHostProtobuf.decodeResponse(host.exchange(request));
            if (!response.hasUnbound()) {
                return response.hasBody() ? Optional.of(response.getBody()) : Optional.empty();
            }
        }
        return Optional.empty();
    }
}
