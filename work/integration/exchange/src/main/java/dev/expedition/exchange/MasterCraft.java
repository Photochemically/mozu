package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MasterGoods.*;
import static dev.expedition.exchange.MasterGoods.PEARL;

/** One batch per invocation. Empty positions are significant on both grids. */
enum MasterCraft {
    WEAVE_BASE(MidRecipe.FABRIC.id,LOOM,FABRIC_ID,1,THREAD,THREAD,THREAD,THREAD),
    COMPACT_BASE(MidRecipe.PRESS.id,PRESS_LINE,FABRIC_ID,1,THREAD,THREAD,THREAD,THREAD),
    STAR_LOOM("expedition:astral_fiber_weaving",LOOM,FIBER,2,FABRIC_ID,STAR,FABRIC_ID),
    STAR_MIX("expedition:astral_fiber_mixing","加热搅拌",FIBER,2,FABRIC_ID,FABRIC_ID,STAR),
    DIRECT("expedition:direct_astral_fiber","加热搅拌",FIBER,2,THREAD,THREAD,THREAD,THREAD,THREAD,THREAD,THREAD,THREAD,STAR),
    WIRE_LOOM("expedition:steelwoven_wire_weaving",LOOM,WOVEN,1,FIBER,WIRE),
    WIRE_MIX("expedition:steelwoven_wire_mixing","加热搅拌",WOVEN,1,FIBER,WIRE),
    PLATE_LOOM("expedition:steelwoven_fiber_weaving",LOOM,WOVEN,2,FIBER,STEEL,FIBER),
    PLATE_MIX("expedition:steelwoven_fiber_mixing","加热搅拌",WOVEN,2,FIBER,FIBER,STEEL),
    SLATES(SLATE,BENCH,SLATE,8,BASE,BASE,BASE,BASE,DUST,BASE,BASE,BASE,BASE),
    PRESS("expedition:sigil_blank_pressing",RAM,BLANK,1,SLATE),
    HOLE(SOCKET,BENCH,SOCKET,3,sigil(SLATE,true)),
    HOLE_AUTO("expedition:mechanical_sigil_socketing",CRAFTER,SOCKET,3,sigil(BLANK,true)),
    UPGRADE(REFINE,BENCH,REFINE,4,sigil(SLATE,false)),
    UPGRADE_AUTO("expedition:mechanical_sigil_enhancement",CRAFTER,REFINE,4,sigil(BLANK,false)),
    SIMPLE(START,BENCH,START,1,EMPTY,FE,EMPTY,DUST,"minecraft:enchanting_table",DUST,STONE,STONE,STONE),
    REFORGE(TABLE,BENCH,TABLE,1,EMPTY,NETHER,EMPTY,EPIC,START,EPIC,
            "minecraft:nether_bricks","minecraft:nether_bricks","minecraft:nether_bricks"),
    MAGIC(PEARL,BENCH,PEARL,1,EMPTY,EM,EMPTY,EVIL,ENDER,EVIL,BLAZE,CRY,BLAZE),
    INFUSE("expedition:infused_enchanter_pearl","超级加热搅拌",PEARL,1,EM,ENDER,CRY,EVIL,EVIL,DUST),
    STURDY("create:sequenced_assembly/sturdy_sheet","注液后辊压两次",SHEET,1,POWDER);
    final String id,station,product;
    final int units;
    final List<String> cells;
    MasterCraft(String id,String station,String product,int units,String... cells){
        this.id=id;this.station=station;this.product=product;this.units=units;this.cells=List.of(cells);
    }
    static String[] sigil(String center,boolean hole){
        return new String[]{DUST,hole?"minecraft:dragon_breath":center,DUST,center,hole?center:MYTHIC,center,
                DUST,hole?"minecraft:amethyst_shard":center,DUST};
    }
    String label(){
        if(station.equals(LOOM))return "维度门织机";
        if(station.equals(BENCH))return "工作台";
        if(station.equals(CRAFTER))return "动力合成";
        if(station.equals(PRESS_LINE))return "工作盆辊压";
        if(station.equals(RAM))return "辊压机";
        return station;
    }
}
