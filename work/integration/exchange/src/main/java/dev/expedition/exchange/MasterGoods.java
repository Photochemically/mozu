package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.ForgePlan.CRIMSON;
import static dev.expedition.exchange.ForgeSupply.AZURE;

final class MasterGoods {
    private MasterGoods(){}
    static final String SHEET="create:sturdy_sheet", FIBER="kubejs:expedition_astral_fiber",
        WOVEN="kubejs:expedition_steelwoven_fiber", STAR="enigmaticlegacy:astral_dust",
        WIRE="#forge:wires/steel", POWDER="#forge:dusts/obsidian",
        SOCKET="apotheosis:sigil_of_socketing", REFINE="apotheosis:sigil_of_enhancement",
        TABLE="apotheosis:reforging_table", START="apotheosis:simple_reforging_table",
        SLATE="apotheosis:gem_fused_slate", DUST="apotheosis:gem_dust",
        BASE="#apotheosis:deepslate", BLANK="kubejs:expedition_sigil_blank",
        MYTHIC="apotheosis:mythic_material", EPIC="apotheosis:epic_material",
        PEARL="enigmaticlegacy:enchanter_pearl", EVIL="enigmaticlegacy:evil_essence",
        NETHER="#forge:ingots/netherite", FE="#forge:ingots/iron", CRY="minecraft:crying_obsidian",
        ENDER="minecraft:ender_pearl", BLAZE="minecraft:blaze_powder", EM="minecraft:emerald";
    static final Map<String,String> TAGS=Map.of(WIRE,"钢线",POWDER,"黑曜石粉",BASE,"神化认可的深板岩",NETHER,"下界合金锭",FE,"铁锭");
    static final Map<String,List<String>> GOALS=Map.of(
        "sheet",List.of(SHEET),"woven",List.of(WOVEN),"alloy",List.of(CRIMSON,AZURE),
        "socket",List.of(SOCKET),"refine",List.of(REFINE,TABLE),"focus",List.of(FIBER,PEARL));
    enum Track {
        INDUSTRY("resonance","星线与合金","woven","sheet","alloy"),
        ARCANA("mysticism","符石与秘宝","socket","refine","focus");
        final String id,title;
        final List<String> keys;
        Track(String suffix,String title,String... keys){
            id=FieldPath.BASE+suffix;this.title=title;this.keys=List.of(keys);
        }
        String command(){return name().toLowerCase(Locale.ROOT);}
        boolean matches(List<List<String>> rows){
            return rows.size()==keys.size() && keys.stream().allMatch(key->rows.contains(List.of(key)));
        }
    }
}
