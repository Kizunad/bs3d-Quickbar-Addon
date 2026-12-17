package dev.kizuna.bs3d.quickbar.clienttest;

/** 骑马几段的镜头位姿：非空时 RideCameraMixin 把第三人称镜头摆到这里。只在客户端线程读写。 */
public final class RideCamera {
    public record Pose(double x, double y, double z, float yaw, float pitch) {}

    public static volatile Pose pose;

    private RideCamera() {}
}
