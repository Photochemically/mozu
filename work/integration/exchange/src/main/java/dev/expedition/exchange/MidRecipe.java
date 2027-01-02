package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MidGoods.*;

/** Bills checked against the active recipe manager on request. Each row produces one unless noted. */
enum MidRecipe {
    FABRIC("dimdoors:tesselating/stable_fabric",LOOM,FABRIC_ID,THREAD,THREAD,THREAD,THREAD),
    PRESS("expedition:press_stable_fabric",PRESS_LINE,FABRIC_ID,THREAD,THREAD,THREAD,THREAD),
    LOOM_KIT("dimdoors:tesselating_loom",BENCH,LOOM,SCAFFOLD,BLACK,SCAFFOLD,THREAD,VANILLA_LOOM,THREAD,SCAFFOLD,THREAD,SCAFFOLD),
    DYE("dimdoors:black_fabric",BENCH,BLACK,EMPTY,THREAD,EMPTY,THREAD,"minecraft:black_dye",THREAD,EMPTY,THREAD,EMPTY),
    NUGGETS("born_in_chaos_v1:dark_metal_nugget_craft_2",BENCH,DARK,nine("born_in_chaos_v1:dark_metal_nugget")),
    PILE("born_in_chaos_v1:pileof_dark_metal_d",BENCH,HEAP,nine("born_in_chaos_v1:pieceofdarkmetal")),
    PILE_PRESS("expedition:dark_metal_pile_compacting",PRESS_LINE,HEAP,nine("born_in_chaos_v1:pieceofdarkmetal")),
    SMELT("born_in_chaos_v1:dark_metalngot_k","minecraft:blast_furnace",DARK,HEAP),
    TUBE("create:crafting/materials/electron_tube",HAND,TUBE_ID,POLISHED,IRON),
    IRON_PART("immersiveengineering:crafting/component_iron",BENCH,IRON_ID,component(IRON)),
    STEEL_PART("immersiveengineering:crafting/component_steel",BENCH,STEEL_ID,component(STEEL)),
    AUTO_IRON("expedition:mechanical_iron",CRAFTER,IRON_ID,EMPTY,IRON,EMPTY,IRON,COPPER,IRON),
    AUTO_STEEL("expedition:mechanical_steel",CRAFTER,STEEL_ID,EMPTY,STEEL,EMPTY,STEEL,COPPER,STEEL),
    PRINT_KIT("immersiveengineering:crafting/blueprint_components",BENCH,PRINT,COPPER,ALUMINUM,IRON_BAR,
            BLUE_DYE,BLUE_DYE,BLUE_DYE,"minecraft:paper","minecraft:paper","minecraft:paper"),
    BLUE_IRON("immersiveengineering:blueprint/component_iron",BLUEPRINT,IRON_ID,IRON,IRON,COPPER),
    BLUE_STEEL("immersiveengineering:blueprint/component_steel",BLUEPRINT,STEEL_ID,STEEL,STEEL,COPPER),
    SCRAP_IRON("expedition:bill_component_iron",BLUEPRINT,IRON_ID,scraps("minecraft:iron_nugget")),
    SCRAP_STEEL("expedition:bill_component_steel",BLUEPRINT,STEEL_ID,scraps("immersiveengineering:nugget_steel")),
    PEARL("dimdoors:tesselating/rift_pearl",LOOM,PEARL_ID,FABRIC_ID,"minecraft:ender_pearl"),
    TABLE("apotheosis:gem_cutting_table",BENCH,CUTTER,STONE,"minecraft:shears",STONE,BOARD,"apotheosis:gem_dust",BOARD,BOARD,EMPTY,BOARD),
    SALVAGER("apotheosis:salvaging_table",BENCH,SALVAGE,COPPER,COPPER,COPPER,"minecraft:iron_pickaxe",
            "minecraft:smithing_table","minecraft:iron_axe","apotheosis:gem_dust","minecraft:lava_bucket","apotheosis:gem_dust"),
    CLOTH("immersiveengineering:crafting/hemp_fabric",BENCH,CLOTH_ID,HEMP,HEMP,HEMP,HEMP,"#forge:rods/wooden",HEMP,HEMP,HEMP,HEMP),
    LOG("create:item_application/brass_casing_from_log",HAND,CASING,"#forge:stripped_logs","#forge:ingots/brass"),
    WOOD("create:item_application/brass_casing_from_wood",HAND,CASING,"#forge:stripped_wood","#forge:ingots/brass");

    final String id,station,product;
    final List<String> cells;
    MidRecipe(String id,String station,String product,String... cells){
        this.id=id;
        this.station=station;
        this.product=product;
        this.cells=List.of(cells);
    }
    private static String[] nine(String key){return Collections.nCopies(9,key).toArray(String[]::new);}
    private static String[] component(String metal){
        return new String[]{metal,EMPTY,metal,EMPTY,COPPER,EMPTY,metal,EMPTY,metal};
    }
    private static String[] scraps(String key){
        var cells=new ArrayList<>(Collections.nCopies(18,key));
        cells.add(COPPER);
        return cells.toArray(String[]::new);
    }
}
