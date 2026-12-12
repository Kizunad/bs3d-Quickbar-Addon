package dev.kizuna.bs3d.quickbar.client;

import dev.kizuna.backpack3d.client.WornPreview;
import dev.kizuna.bs3dgear.client.GearClient;
import dev.kizuna.bs3dgear.client.WearRig;
import net.fabricmc.api.ClientModInitializer;

/** 身上的挂件和 Gear 的穿搭用同一套跟骨变换：取用时身体拧过去、抬臂，剑匣、药匣跟着走。 */
public final class QuickbarClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // 绑定到画的时候才取：Gear 的客户端入口可能比这里晚跑。
        WornPreview.registerBoneTransform("bs3d_quickbar", (state, model, bone) ->
                GearClient.bindings().transform(state, model, WearRig.bone(bone)));
    }
}
