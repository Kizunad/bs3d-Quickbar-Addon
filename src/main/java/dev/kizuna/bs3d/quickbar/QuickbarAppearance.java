package dev.kizuna.bs3d.quickbar;

import dev.kizuna.backpack3d.api.AccessoryAppearance;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** 四件挂件身上画哪几段：第一组是挂件本体，总画；后面每组对应一格，格里有东西才画。拿在手里的那格算空。 */
final class QuickbarAppearance {
    static final Map<String, List<String>> SEGMENTS = Map.of(
            "sword_case", List.of("case", "sword_1", "sword_2"),
            "tool_roll", List.of("roll", "pickaxe", "axe", "shovel", "hoe", "shears"),
            "food_pouch", List.of("pouch", "food_1", "food_2", "food_3"),
            "medicine_case", List.of("case", "medicine_1", "medicine_2", "medicine_3"));

    private QuickbarAppearance() {}

    static void register() {
        SEGMENTS.forEach((item, groups) -> AccessoryAppearance.register(
                Identifier.fromNamespaceAndPath("bs3d_quickbar", item), contents -> visible(groups, contents)));
    }

    static List<String> visible(List<String> groups, List<ItemStack> contents) {
        List<String> shown = new ArrayList<>(List.of(groups.getFirst()));
        for (int slot = 0; slot < contents.size(); slot++) {
            if (!contents.get(slot).isEmpty()) {
                shown.add(groups.get(slot + 1));
            }
        }
        return shown;
    }
}
