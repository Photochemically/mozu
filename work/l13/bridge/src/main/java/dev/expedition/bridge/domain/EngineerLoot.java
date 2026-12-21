package dev.expedition.bridge.domain;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Separate opt-in for IE village crates. Do not whitelist arbitrary mod inventories by class ancestry. */
public final class EngineerLoot {
    private EngineerLoot(){}
    public static final String CLASS="blusunrize.immersiveengineering.common.blocks.wooden.WoodenCrateBlockEntity";
    private static final JsonObject RULES=read();
    public static final String ROOT=RULES.get("root").getAsString();
    private static JsonObject read(){
        try(var in=Objects.requireNonNull(EngineerLoot.class.getResourceAsStream("/b4/engineer-v1.json"))){
            var json=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
            if(json.get("version").getAsInt()!=1 || json.get("limit").getAsInt()<1 || json.get("limit").getAsInt()>720)
                throw new IllegalStateException("Invalid engineer policy");
            return json;
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
    public static String kind(String type,String block){
        if(!CLASS.equals(type))return "unsupported";
        return switch(block){
            case "immersiveengineering:crate" -> "crate";
            case "immersiveengineering:reinforced_crate" -> "reinforced";
            default -> "unsupported";
        };
    }
    public static boolean crate(String kind){return "crate".equals(kind) || "reinforced".equals(kind);}
    public static boolean small(String kind){return "hopper".equals(kind) || "dropper".equals(kind);}
    public static int slots(String kind){
        return switch(kind){
            case "hopper" -> 5;
            case "dropper" -> 9;
            case "chest","trapped","barrel","crate","reinforced","cart" -> 27;
            default -> -1;
        };
    }
    public static ExteriorBudget.Rule rule(String host,String table,String kind){
        if(crate(kind))return ROOT.equals(table) && "minecraft:overworld".equals(host)
                ?new ExteriorBudget.Rule("engineer",RULES.get("limit").getAsInt()*36):null;
        // Only ordinary eligible tables on a real block. No extension to mechanisms,
        // archaeological loot, minecart-only tables or chest-only monster rooms.
        if(small(kind))return "minecraft:chests/simple_dungeon".equals(table)?null:ExteriorBudget.find(host,table,false);
        if(!"chest".equals(kind) && !"trapped".equals(kind) && !"barrel".equals(kind) && !"cart".equals(kind))return null;
        return ExteriorBudget.find(host,table,kind.equals("cart"));
    }
    public static java.util.Set<String> protectedIds(String root,java.util.Set<String> personal){
        return ROOT.equals(root)?java.util.Set.of("immersiveengineering:blueprint"):personal;
    }
    public static int price(String root,String id){
        if(!ROOT.equals(root))return 0;
        var row=RULES.getAsJsonObject("unit36").get(id);
        return row==null?0:row.getAsInt();
    }
    public static ExteriorStructure.Risk risk(){return new ExteriorStructure.Risk("village",1,RULES.get("limit").getAsInt()*36);}
}
