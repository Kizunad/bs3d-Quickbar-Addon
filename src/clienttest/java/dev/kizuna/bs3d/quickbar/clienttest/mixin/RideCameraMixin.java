package dev.kizuna.bs3d.quickbar.clienttest.mixin;

import dev.kizuna.bs3d.quickbar.clienttest.RideCamera;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 拍骑马几段用：镜头实体仍是玩家（玩家照常画出来），只把镜头的位置和朝向换成指定值。 */
@Mixin(Camera.class)
public abstract class RideCameraMixin {
    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void quickbarTest$ride(float partialTick, CallbackInfo ci) {
        RideCamera.Pose pose = RideCamera.pose;
        if (pose != null) {
            setRotation(pose.yaw(), pose.pitch());
            setPosition(pose.x(), pose.y(), pose.z());
        }
    }
}
