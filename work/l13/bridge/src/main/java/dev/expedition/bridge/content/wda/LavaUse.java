package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.nbt.CompoundTag;

/** A returned bucket nets 36/36 points per 1000 mB. Keep milli-units of
 * 1/36 point. Player-supplied processing costs never become loot income. */
record LavaUse(String recipe,int before,int previous) {
    static final int MB=100, COST=36*MB;
    enum Stone {
        ANDESITE("andesite","gravel"),DIORITE("diorite","calcite"),GRANITE("granite","red_sand");
        final String recipe,base,result;
        Stone(String stone,String raw){
            recipe="create:compacting/"+stone+"_from_flint";base="minecraft:"+raw;result="minecraft:"+stone;
        }
    }
    static Stone stone(String recipe){
        for(var s:Stone.values())if(s.recipe.equals(recipe))return s;
        return null;
    }
    LavaUse {
        if(stone(recipe)==null||before<MB||before>1000||before%MB!=0||previous<0
                ||previous>=RewardReceipts.MAX||(before==1000)!=(previous==0))
            throw new IllegalArgumentException("Invalid lava debit");
    }
    int left(){return before-MB;}
    void checkInputs(List<String> ids,List<MixPlan.Debit> debits){
        if(ids.size()!=debits.size())throw new IllegalArgumentException("Missing ingredients");
        int flint=0,base=0;
        for(int i=0;i<ids.size();i++){
            if(ids.get(i).equals("minecraft:flint"))flint+=debits.get(i).units();
            else if(ids.get(i).equals(stone(recipe).base))base+=debits.get(i).units();
            else throw new IllegalArgumentException("Unexpected ingredient");
        }
        if(flint!=2||base!=1)throw new IllegalArgumentException("Invalid stone recipe");
    }
    CompoundTag save(){
        var tag=new CompoundTag();tag.putString("Recipe",recipe);tag.putInt("Before",before);tag.putInt("Previous",previous);return tag;
    }
    static LavaUse read(CompoundTag n){return new LavaUse(n.getString("Recipe"),n.getInt("Before"),n.getInt("Previous"));}
    void report(JsonObject out){
        var row=new JsonObject();row.addProperty("recipe",recipe);row.addProperty("before",before);
        row.addProperty("left",left());row.addProperty("previous",previous);row.addProperty("cost36000",COST);
        if(previous==0)row.addProperty("returned","minecraft:bucket");
        out.add("lava",row);
    }
}
