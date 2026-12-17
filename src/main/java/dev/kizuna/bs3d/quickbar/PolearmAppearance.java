package dev.kizuna.bs3d.quickbar;

import dev.kizuna.backpack3d.api.AccessoryAppearance;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * 背枪带身上画哪几段：带子总画；格里是什么长兵就加那一段。原版七种矛共用一根杆、各有各的矛头；
 * 锈蚀断矛、白蜡棍、三叉戟各一整段。表外的长兵（标签里新添的）画成铁头矛，不让杆子凭空消失。
 */
final class PolearmAppearance {
    static final Identifier STRAP = Identifier.fromNamespaceAndPath("bs3d_quickbar", "spear_strap");
    static final String BODY = "strap";
    static final String SHAFT = "shaft_spear";
    static final String FALLBACK_HEAD = "head_iron";
    static final Map<String, List<String>> WEAPONS = Map.ofEntries(
            Map.entry("minecraft:wooden_spear", List.of(SHAFT, "head_wood")),
            Map.entry("minecraft:stone_spear", List.of(SHAFT, "head_stone")),
            Map.entry("minecraft:copper_spear", List.of(SHAFT, "head_copper")),
            Map.entry("minecraft:iron_spear", List.of(SHAFT, "head_iron")),
            Map.entry("minecraft:golden_spear", List.of(SHAFT, "head_gold")),
            Map.entry("minecraft:diamond_spear", List.of(SHAFT, "head_diamond")),
            Map.entry("minecraft:netherite_spear", List.of(SHAFT, "head_netherite")),
            Map.entry("meridian_story:rusted_broken_spear", List.of("rusted_spear")),
            Map.entry("meridian_story:white_wax_staff", List.of("staff")),
            Map.entry("minecraft:trident", List.of("trident")));

    private PolearmAppearance() {}

    static void register() {
        AccessoryAppearance.register(STRAP, PolearmAppearance::visible);
    }

    static List<String> visible(List<ItemStack> contents) {
        if (contents.isEmpty() || contents.getFirst().isEmpty()) {
            return visibleFor(null);
        }
        return visibleFor(BuiltInRegistries.ITEM.getKey(contents.getFirst().getItem()).toString());
    }

    /** 按格里长兵的物品 ID 定段；null 表示格空，只画带子。 */
    static List<String> visibleFor(String item) {
        List<String> shown = new ArrayList<>(List.of(BODY));
        if (item != null) {
            shown.addAll(WEAPONS.getOrDefault(item, List.of(SHAFT, FALLBACK_HEAD)));
        }
        return shown;
    }

    /** 模型里应有的全部顶层组，按模型顺序：带子、矛杆、七种矛头、断矛、白蜡棍、三叉戟。 */
    static List<String> groups() {
        return List.of(BODY, SHAFT, "head_wood", "head_stone", "head_copper", "head_iron", "head_gold", "head_diamond",
                "head_netherite", "rusted_spear", "staff", "trident");
    }
}
