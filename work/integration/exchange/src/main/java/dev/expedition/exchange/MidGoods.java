package dev.expedition.exchange;

import java.util.*;

final class MidGoods {
    private MidGoods(){}
    static final String EMPTY="",HAND="hand",BENCH="minecraft:crafting_table",
        LOOM="dimdoors:tesselating_loom",VANILLA_LOOM="minecraft:loom",BLACK="dimdoors:black_fabric",
        SCAFFOLD="minecraft:scaffolding",FABRIC_ID="dimdoors:stable_fabric",THREAD="dimdoors:world_thread",
        DARK="born_in_chaos_v1:dark_metal_ingot",HEAP="born_in_chaos_v1:pileof_dark_metal",
        TUBE_ID="create:electron_tube",POLISHED="create:polished_rose_quartz",
        IRON_ID="immersiveengineering:component_iron",STEEL_ID="immersiveengineering:component_steel",
        COPPER="#forge:ingots/copper",STEEL="#forge:plates/steel",IRON="#forge:plates/iron",
        PEARL_ID="dimdoors:rift_pearl",CUTTER="apotheosis:gem_cutting_table",SALVAGE="apotheosis:salvaging_table",
        STONE="minecraft:smooth_stone",BOARD="#minecraft:planks",CLOTH_ID="immersiveengineering:hemp_fabric",
        HEMP="#forge:fiber_hemp",CASING="create:brass_casing",
        BLUEPRINT="components",WORKBENCH="immersiveengineering:workbench",PRINT="immersiveengineering:blueprint",
        PRESS_LINE="press_line",MIX_LINE="mix_line",BASIN="create:basin",RAM="create:mechanical_press",
        MIXER="create:mechanical_mixer",CRAFTER="create:mechanical_crafter",FURNACE="minecraft:blast_furnace";
    static final Set<String> EQUIPMENT=Set.of(LOOM,WORKBENCH,RAM,BASIN,MIXER,FURNACE,BENCH,CRAFTER,"create:spout");
    static final Map<String,String> TAGS=Map.of(
        COPPER,"铜锭",STEEL,"钢板",IRON,"铁板",BOARD,"木板",HEMP,"工业大麻纤维",
        "#forge:rods/wooden","木棍","#forge:stripped_logs","去皮原木",
        "#forge:stripped_wood","去皮木","#forge:ingots/brass","黄铜锭");
}
