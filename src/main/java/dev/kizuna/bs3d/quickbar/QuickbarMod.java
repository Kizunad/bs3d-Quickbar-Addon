package dev.kizuna.bs3d.quickbar;

import dev.kizuna.backpack3d.api.AccessoryDraw;
import net.fabricmc.api.ModInitializer;

/** 挂件清单、直挂规则和标签由 BS3D 加载；这里接外观分段和取用。 */
public final class QuickbarMod implements ModInitializer {
    @Override
    public void onInitialize() {
        QuickbarAppearance.register();
        PolearmAppearance.register();
        AccessoryDraw.register(new DrawPlayback());
    }
}
