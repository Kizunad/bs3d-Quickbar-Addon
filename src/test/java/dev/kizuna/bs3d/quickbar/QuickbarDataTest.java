package dev.kizuna.bs3d.quickbar;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kizuna.backpack3d.item.AccessoryLayers;
import dev.kizuna.backpack3d.item.AccessoryType;
import dev.kizuna.backpack3d.item.ItemRegistrations;
import dev.kizuna.backpack3d.item.SlingRules;
import dev.kizuna.backpack3d.server.SlingRuleLoader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 发行包里的第一批挂件、直挂规则、配方和语言文件彼此对得上；各件的图标、剪辑、模型和颜色都不借别件的。 */
class QuickbarDataTest {
    private static final List<String> ITEMS = List.of("sword_case", "tool_roll", "food_pouch", "medicine_case", "spear_strap");
    private static final List<String> SLINGS = List.of("bow", "crossbow");
    private static final Map<String, String> LAYERS = Map.of(
            "sword_case", AccessoryLayers.BACK_RIGHT,
            "tool_roll", AccessoryLayers.RIGHT_THIGH,
            "food_pouch", AccessoryLayers.LEFT_HIP,
            "medicine_case", AccessoryLayers.LEFT_ARM,
            "spear_strap", AccessoryLayers.BACK_LONG);
    private static final Map<Identifier, AccessoryType> TYPES = new HashMap<>();
    private static final List<SlingRules.Rule> RULES = new ArrayList<>();

    @BeforeAll
    static void load() throws IOException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // 只解析、只校验，不登记物品：单元测试不经 Fabric 加载器。
        TYPES.putAll(ItemRegistrations.accessoryTypes("bs3d/quickbar/items.txtpb", text("/bs3d/quickbar/items.txtpb")));
        for (String sling : SLINGS) {
            Identifier file = Identifier.fromNamespaceAndPath("bs3d_quickbar", "bs3d/slings/" + sling + ".json");
            RULES.add(SlingRuleLoader.parse(file, json("/data/bs3d_quickbar/bs3d/slings/" + sling + ".json")));
        }
    }

    @Test
    void manifestRegistersFiveAccessoriesOnTheirDesignedLayers() {
        assertEquals(Set.copyOf(ITEMS.stream().map(QuickbarDataTest::id).toList()), TYPES.keySet());
        for (String item : ITEMS) {
            AccessoryType type = type(id(item));
            assertNotNull(type, item);
            assertEquals(LAYERS.get(item), type.layer(), item);
        }
        assertEquals(5, type(id("tool_roll")).slots().size());
        assertEquals(2, type(id("sword_case")).slots().size());
        // 背枪带一格；背着背包竖插（旋转换成竖直），别的挂件不写第二组旋转。
        AccessoryType strap = type(id("spear_strap"));
        assertEquals(1, strap.slots().size());
        assertEquals(20f, strap.binding().getRotation().getZ());
        assertNotNull(strap.rotationWithPack());
        assertEquals(0f, strap.rotationWithPack().getZ());
        for (String item : ITEMS) {
            if (!item.equals("spear_strap")) {
                assertNull(type(id(item)).rotationWithPack(), item);
            }
        }
    }

    @Test
    void slingRulesHangBowAndCrossbowOnTheLeftBack() {
        assertEquals(2, RULES.size());
        for (var rule : RULES) {
            assertEquals(AccessoryLayers.BACK_LEFT, rule.type().layer());
            assertEquals(1, rule.type().slots().size());
        }
    }

    @Test
    void everyAccessoryHasItsOwnIconClipAndModel() {
        // 共同规矩：图标、动作各件各一套。直挂规则没有模型（就是物品自己），只比图标和剪辑。
        List<AccessoryType> types = new ArrayList<>();
        ITEMS.forEach(item -> types.add(type(id(item))));
        RULES.forEach(rule -> types.add(rule.type()));
        Set<String> icons = new HashSet<>();
        Set<String> clips = new HashSet<>();
        Set<String> models = new HashSet<>();
        Set<String> outlines = new HashSet<>();
        for (AccessoryType type : types) {
            assertTrue(icons.add(type.icon()), "图标重复：" + type.icon());
            assertTrue(clips.add(type.drawAnimation()), "取用剪辑重复：" + type.drawAnimation());
            if (type.besideSling() != null) {
                String beside = type.besideSling().getDrawAnimation();
                assertTrue(clips.add(beside), "让位的取用剪辑重复：" + beside);
            }
            if (!type.sling()) {
                assertTrue(models.add(type.model()), "模型重复：" + type.model());
            }
            for (var slot : type.slots()) {
                if (!slot.getOutline().isEmpty()) {
                    assertTrue(outlines.add(slot.getOutline()), "底图重复：" + slot.getOutline());
                }
            }
        }
        assertEquals(6, outlines.size());
        // 清单点了名的精灵仓里得真有，不然轮盘上画成紫黑缺图格（12-13 弓、弩两张就漏过）。
        Set<String> sprites = new HashSet<>(icons);
        sprites.addAll(outlines);
        for (String sprite : sprites) {
            Identifier id = Identifier.parse(sprite);
            String path = "/assets/" + id.getNamespace() + "/textures/gui/sprites/" + id.getPath() + ".png";
            assertNotNull(QuickbarDataTest.class.getResource(path), "缺精灵：" + sprite);
        }
    }

    @Test
    void drawTicksMatchTheClipAndTheItemArrivesPartWay() {
        // draw_ticks 是常人做完整段的刻数：清单和 PA 剪辑的长度对不上，常人就会被无故放慢或跳帧。
        List<AccessoryType> types = new ArrayList<>(TYPES.values());
        RULES.forEach(rule -> types.add(rule.type()));
        // 给同侧挎包让位的两件，让位后换的那一段也照同样的规矩核。
        List<AccessoryType> yielding = types.stream().filter(type -> type.besideSling() != null)
                .map(type -> type.drawnBeside(Set.of(type.besideSling().getSide()))).toList();
        assertEquals(List.of("bs3d_quickbar:draw_food_pouch_beside", "bs3d_quickbar:draw_tool_roll_beside"),
                yielding.stream().map(AccessoryType::drawAnimation).sorted().toList());
        types.addAll(yielding);
        for (AccessoryType type : types) {
            String id = Identifier.parse(type.drawAnimation()).getPath();
            DrawClip clip = DrawClip.load(id);
            assertEquals(type.drawTicks(), Math.round(clip.lengthTicks()), id);
            assertTrue(clip.equipTicks() > 0 && clip.equipTicks() < clip.lengthTicks(), id);
        }
    }

    @Test
    void everyModelHasABodyGroupAndOneGroupPerSlot() throws IOException {
        for (String item : ITEMS) {
            List<String> groups = groups(item);
            if (item.equals("spear_strap")) {
                // 背枪带按格里是哪种长兵选段：模型得有带子和每一种兵器段，解析器点到的组都在模型里。
                assertEquals(PolearmAppearance.groups(), groups);
                PolearmAppearance.WEAPONS.values().forEach(segments -> assertTrue(groups.containsAll(segments)));
                continue;
            }
            assertEquals(QuickbarAppearance.SEGMENTS.get(item), groups, item);
            assertEquals(type(id(item)).slots().size() + 1, groups.size(), item);
        }
    }

    @Test
    void recipesAndLanguageCoverEveryItem() throws IOException {
        JsonObject zh = json("/assets/bs3d_quickbar/lang/zh_cn.json");
        JsonObject en = json("/assets/bs3d_quickbar/lang/en_us.json");
        assertEquals(zh.keySet(), en.keySet());
        for (String item : ITEMS) {
            String key = "item.bs3d_quickbar." + item;
            assertTrue(zh.has(key) && en.has(key), key);
            JsonObject recipe = json("/data/bs3d_quickbar/recipe/" + item + ".json");
            assertEquals(id(item).toString(), recipe.getAsJsonObject("result").get("id").getAsString());
            assertNotNull(QuickbarDataTest.class.getResource("/assets/bs3d_quickbar/textures/item/" + item + ".png"),
                    item + " 缺物品贴图");
        }
        // 除了各件的名字，只有剑匣带一句说明（和剧情剑鞘区分：两格），清单里要登记同一个键。
        String description = "item.bs3d_quickbar.sword_case.description";
        assertTrue(text("/bs3d/quickbar/items.txtpb").contains("description_translation_key: \"" + description + "\""));
        assertTrue(zh.has(description), description);
        // 物品名以外允许出现的键，一张明确的清单：剑匣说明 + 暂停菜单挂件图鉴页的标题、说明和各件说明。
        // 以后谁多塞一个键，这里照样会红。
        Set<String> extras = Set.of(
                description,
                "guide.bs3d_quickbar.accessories.title",
                "guide.bs3d_quickbar.accessories.note",
                "item.bs3d_quickbar.spear_strap.description",
                "item.bs3d_quickbar.tool_roll.description",
                "item.bs3d_quickbar.food_pouch.description",
                "item.bs3d_quickbar.medicine_case.description");
        Set<String> expected = new HashSet<>(extras);
        for (String item : ITEMS) {
            expected.add("item.bs3d_quickbar." + item);
        }
        assertEquals(expected, zh.keySet());
    }

    @Test
    void spearStrapDrawsTheSegmentOfWhateverIsInIt() {
        // 裸单测里物品组件没绑定，造不出 ItemStack：按物品 ID 测，ItemStack 那层只是取 ID。
        assertEquals(List.of("strap"), PolearmAppearance.visibleFor(null));
        assertEquals(List.of("strap", "shaft_spear", "head_iron"), PolearmAppearance.visibleFor("minecraft:iron_spear"));
        assertEquals(List.of("strap", "shaft_spear", "head_netherite"),
                PolearmAppearance.visibleFor("minecraft:netherite_spear"));
        assertEquals(List.of("strap", "trident"), PolearmAppearance.visibleFor("minecraft:trident"));
        // 标签里以后添的长兵没有专门一段：画成铁头矛，不让背上空着。
        assertEquals(List.of("strap", "shaft_spear", "head_iron"), PolearmAppearance.visibleFor("minecraft:stick"));
        // 表里每种长兵的段都在模型组里。
        for (List<String> parts : PolearmAppearance.WEAPONS.values()) {
            assertTrue(PolearmAppearance.groups().containsAll(parts), parts.toString());
        }
    }

    private static List<String> groups(String item) throws IOException {
        List<String> groups = new ArrayList<>();
        json("/bs3d/quickbar/models/" + item + ".bbmodel").getAsJsonArray("outliner")
                .forEach(group -> groups.add(group.getAsJsonObject().get("name").getAsString()));
        return groups;
    }

    private static AccessoryType type(Identifier item) {
        return TYPES.get(item);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("bs3d_quickbar", path);
    }

    private static String text(String resource) throws IOException {
        try (InputStream in = QuickbarDataTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, resource);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static JsonObject json(String resource) throws IOException {
        return JsonParser.parseString(text(resource)).getAsJsonObject();
    }
}
