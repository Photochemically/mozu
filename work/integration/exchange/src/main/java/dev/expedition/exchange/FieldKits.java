package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.*;

/** A survey is a bonus for a specific pair, never a change to the item's native powers. */
record FieldKits(Set<Mode> modes) {
    static final FieldKits EMPTY=new FieldKits(Set.of());
    FieldKits { modes=Set.copyOf(modes); }
    enum Mode {
        MINE("矿脉","裸露矿石","charm","mining_charm",0xfdb843,"create:goggles"),
        DIVE("打捞","水下箱桶与可疑沙石","spellstone","ocean_stone",0x48e2ef,
            "create:copper_diving_helmet","create:netherite_diving_helmet"),
        RUIN("遗迹","刷怪笼、绊线与机关","charm","monster_charm",0xff7462,
            "immersiveengineering:armor_steel_helmet","silentgear:helmet"),
        PATH("归途","维度门、梯子与脚手架","ring","ender_ring",0xcfa0ff,
            "dimdoors:world_thread_helmet","immersiveengineering:armor_faraday_helmet");

        final String title,focus,slot,item;
        final int tint;
        final List<String> heads;
        Mode(String title,String focus,String slot,String item,int tint,String... heads){
            this.title=title;this.focus=focus;this.slot=slot;this.item="enigmaticlegacy:"+item;
            this.tint=tint;this.heads=List.of(heads);
        }
        String key(){return name().toLowerCase(Locale.ROOT);}
        boolean sees(String id,boolean ore,boolean submerged){
            return switch(this){
                case MINE -> ore;
                case DIVE -> submerged && switch(id){
                    case "minecraft:barrel","minecraft:chest","minecraft:trapped_chest",
                         "minecraft:suspicious_sand","minecraft:suspicious_gravel",
                         "immersiveengineering:crate","immersiveengineering:reinforced_crate" -> true;
                    default -> false;
                };
                case RUIN -> switch(id){
                    case "minecraft:spawner","minecraft:tripwire","minecraft:tripwire_hook",
                         "minecraft:dispenser","minecraft:tnt","minecraft:trapped_chest",
                         "minecraft:sculk_shrieker","minecraft:sculk_sensor","minecraft:calibrated_sculk_sensor" -> true;
                    default -> false;
                };
                case PATH -> id.equals("minecraft:ladder") || id.equals("minecraft:scaffolding")
                    || id.equals("expedition_bridge:ember_door") || id.equals("expedition_bridge:echo_door")
                    || id.equals("dimdoors:dungeon_door") || id.equals("dimdoors:chaos_dimensional_door")
                    || id.equals("dimdoors:dimensional_portal") || id.equals("dimdoors:detached_rift")
                    || id.startsWith("dimdoors:block_ag_dim_") && id.endsWith("_door");
            };
        }
    }

    static FieldKits read(JsonElement file){
        var seen=EnumSet.noneOf(Mode.class);
        for(var e:entries(file,"surveys")){
            var r=e.getAsJsonObject();
            fields(r,"id","slot","item","heads");
            Mode mode=Arrays.stream(Mode.values()).filter(m->m.key().equals(r.getAsJsonPrimitive("id").getAsString()))
                .findFirst().orElseThrow(()->new IllegalArgumentException("Unknown survey"));
            require(seen.add(mode) && mode.slot.equals(r.getAsJsonPrimitive("slot").getAsString())
                    && mode.item.equals(r.getAsJsonPrimitive("item").getAsString()),"Duplicate or mismatched survey");
            var heads=r.getAsJsonArray("heads");
            require(heads.size()==mode.heads.size(),"Missing headgear");
            for(int i=0;i<heads.size();i++)require(heads.get(i).isJsonPrimitive()
                && heads.get(i).getAsString().equals(mode.heads.get(i)),"Unexpected headgear");
        }
        return new FieldKits(seen);
    }

    static final class Worn {
        private final Map<String,Set<String>> slots=new HashMap<>();
        void equip(String slot,String id,boolean functional){
            if(functional)slots.computeIfAbsent(slot,k->new HashSet<>()).add(id);
        }
        boolean has(String slot,String id){return slots.getOrDefault(slot,Set.of()).contains(id);}
        boolean head(Mode m){return m.heads.stream().anyMatch(id->has("helmet",id)
            || id.equals("create:goggles") && has("head",id));}
        boolean item(Mode m){return has(m.slot,m.item);}
    }

    EnumSet<Mode> equipped(Worn worn){
        var result=EnumSet.noneOf(Mode.class);
        for(var m:modes)if(worn.head(m)&&worn.item(m))result.add(m);
        return result;
    }
}
