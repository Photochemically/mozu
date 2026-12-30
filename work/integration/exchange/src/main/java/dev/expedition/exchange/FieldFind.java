package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.FieldKits.Mode;

/** Exact raw items only. No intermediate, other powder, generic tag, or relic can substitute. */
enum FieldFind {
    MINE(Mode.MINE,"露出的矿石与紫水晶簇",mc("pointed_dripstone"),mc("glow_lichen"),born("spiny_shell",2)),
    DIVE(Mode.DIVE,"潜水辨认箱桶、工程木箱与可疑沙石",mc("prismarine_shard"),born("rotten_fish",2),born("sea_terror_stomach",3)),
    RUIN(Mode.RUIN,"考古沙石、刷怪笼与机关",mc("brick"),mc("cracked_stone_bricks"),mc("cracked_deepslate_tiles")),
    PATH(Mode.PATH,"维度门、梯子、脚手架与轨道",born("monster_flesh",1),born("shattered_skull",2),born("bloody_gadfly_eye",3));

    record Source(String id,int count){}
    private static Source mc(String key){return new Source("minecraft:"+key,1);}
    private static Source born(String key,int count){return new Source("born_in_chaos_v1:"+key,count);}
    final Mode mode;
    final String item,focus;
    final List<Source> sources;
    FieldFind(Mode mode,String focus,Source... sources){
        this.mode=mode;
        this.focus=focus;
        this.item="kubejs:expedition_powder_"+mode.key();
        this.sources=List.of(sources);
    }
    String recipe(Source source,boolean mill){
        return "expedition:powder_"+mode.key()+"_"+source.id.split(":")[1]+(mill?"_mill":"_crush");
    }
    static FieldFind of(String item){
        for(var find:values())if(find.item.equals(item))return find;
        return null;
    }
    static boolean read(JsonElement data){
        var seen=new HashSet<String>();
        for(var row:entries(data,"finds")){
            var obj=row.getAsJsonObject();
            fields(obj,"mode","item","input","count");
            var find=of(obj.getAsJsonPrimitive("item").getAsString());
            var source=new Source(obj.getAsJsonPrimitive("input").getAsString(),integer(obj,"count",3));
            require(find!=null && find.mode.key().equals(obj.getAsJsonPrimitive("mode").getAsString())
                && find.sources.contains(source) && seen.add(source.id),"Invalid survey source");
        }
        require(seen.size()==12,"Incomplete survey powders");
        return true;
    }
    boolean sees(String id,boolean ore,boolean wet){
        if(mode.sees(id,ore,wet))return true;
        return switch(this){
            case MINE -> id.equals("minecraft:amethyst_cluster");
            case DIVE -> false;
            case RUIN -> id.equals("minecraft:suspicious_gravel") || id.equals("minecraft:suspicious_sand");
            case PATH -> switch(id){
                case "minecraft:rail","minecraft:powered_rail","minecraft:detector_rail","minecraft:activator_rail" -> true;
                default -> false;
            };
        };
    }

    // Alternative machines use the same stack. Treat changed/missing routes as unavailable.
    record Supply(Source source,int available,boolean mill,int energy){
        Supply {
            if(available<0 || available>64*37 || energy<0)throw new IllegalArgumentException();
        }
        int possible(){return mill || energy>0 ? available*source.count : 0;}
    }
}
