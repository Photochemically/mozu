package dev.expedition.bridge.content.wda;

import java.util.*;
import com.google.gson.*;
import net.minecraft.nbt.*;

/** Auxiliary, append-only observations. No actor, personal credit, inventory
 * rewrite or synthetic payout. One event per real machine conversion. */
final class LiquidJournal {
    static final int MAX=2048;
    enum Step { COKE, CAN, EMPTY, FILL, TREAT }
    enum Route {
        COAL("minecraft:coal","immersiveengineering:coal_coke",500),
        BLOCK("minecraft:coal_block","immersiveengineering:coke",5000),
        LOG("#minecraft:logs","minecraft:charcoal",250),
        WATER("minecraft:water_bucket","minecraft:bucket","minecraft:water",1000),
        LAVA("minecraft:lava_bucket","minecraft:bucket","minecraft:lava",1000),
        HONEY("minecraft:honey_bottle","minecraft:glass_bottle","create:honey",250),
        TEA("create:builders_tea","minecraft:glass_bottle","create:tea",250),
        SYRUP("create:honey_bucket","minecraft:bucket","create:honey",1000),
        CHOCOLATE("create:chocolate_bucket","minecraft:bucket","create:chocolate",1000),
        ETHANOL("immersiveengineering:ethanol_bucket","minecraft:bucket","immersiveengineering:ethanol",1000),
        PLANT("immersiveengineering:plantoil_bucket","minecraft:bucket","immersiveengineering:plantoil",1000),
        DIESEL("immersiveengineering:biodiesel_bucket","minecraft:bucket","immersiveengineering:biodiesel",1000),
        OAK("immersiveengineering:treated_wood_horizontal","minecraft:oak_planks","immersiveengineering:creosote",125),
        OIL("immersiveengineering:creosote_bucket","minecraft:bucket","immersiveengineering:creosote",1000);
        final String input,output,liquid;
        final int mb;
        Route(String input,String output,int mb){this(input,output,"immersiveengineering:creosote",mb);}
        Route(String input,String output,String liquid,int mb){
            this.input=input;this.output=output;this.liquid=liquid;this.mb=mb;
        }
        boolean solid(){return this==COAL||this==BLOCK||this==LOG;}
        boolean canSupply(Route debit){
            return this==debit||this==SYRUP&&debit==HONEY||this==OIL&&debit==OAK;
        }
    }
    record Row(Step step,Route route,String host,int before,int after,int previous){
        Row{
            Objects.requireNonNull(step);Objects.requireNonNull(route);
            if(!Cargo.vanilla(host)||previous<0||previous>=MAX||before<0||after<0
                    ||Math.max(before,after)>(step==Step.COKE||step==Step.CAN?12000:step==Step.EMPTY?1500:1000)
                    ||(step==Step.COKE)!=route.solid()||step==Step.CAN&&route!=Route.OIL
                    ||(step==Step.EMPTY||step==Step.COKE?after-before:before-after)!=route.mb
                    ||(step==Step.TREAT)!=(route==Route.OAK)||step==Step.EMPTY&&previous!=0)
                throw new IllegalArgumentException("Invalid conversion");
        }
        boolean oven(){return step==Step.COKE||step==Step.CAN;}
        boolean follows(Row old){
            if(!host.equals(old.host)||!route.liquid.equals(old.route.liquid))return false;
            if(oven())return old.oven()&&before>0&&before==old.after;
            if(before!=old.after||!old.route.canSupply(route))return false;
            if(old.step==Step.EMPTY)return old.before==0;
            return old.step==step&&old.previous>0&&old.route==route;
        }
        CompoundTag save(){
            var n=new CompoundTag();n.putString("Step",step.name());n.putString("Route",route.name());
            n.putString("Host",host);n.putInt("Before",before);n.putInt("After",after);
            if(previous>0)n.putInt("Previous",previous);
            return n;
        }
        static Row read(CompoundTag n){
            var row=new Row(Step.valueOf(n.getString("Step")),Route.valueOf(n.getString("Route")),
                    n.getString("Host"),n.getInt("Before"),n.getInt("After"),n.getInt("Previous"));
            if(!row.save().equals(n))throw new IllegalArgumentException("Invalid conversion fields");
            return row;
        }
        JsonObject report(){
            var out=new JsonObject();
            out.addProperty("step",step.name());out.addProperty("route",route.name());
            out.addProperty("host",host);out.addProperty("before",before);out.addProperty("after",after);
            if(previous!=0)out.addProperty("previous",previous);
            return out;
        }
    }
    private final List<Row> rows=new ArrayList<>();
    private final BitSet consumed=new BitSet();
    private boolean limited;
    // While pumping, the target may have only a fraction of an EMPTY
    // record. Only a full delivery, or an exact residual debit, can continue.
    boolean canContinue(int event,int amount){
        return event>0&&event<=rows.size()&&!consumed.get(event)&&amount>0&&rows.get(event-1).after==amount;
    }
    boolean empty(){return rows.isEmpty();}
    boolean full(){return limited;}
    int add(Row row){
        if(rows.size()==MAX){limited=true;return 0;}
        int from=row.previous;
        if(from!=0){
            if(from>rows.size()||consumed.get(from)||!row.follows(rows.get(from-1)))
                throw new IllegalArgumentException("Duplicate or mismatched liquid source");
            consumed.set(from);
        }
        rows.add(row);return rows.size();
    }
    CompoundTag save(){
        var n=new CompoundTag();var list=new ListTag();
        rows.forEach(r->list.add(r.save()));n.put("Rows",list);if(limited)n.putBoolean("Limited",true);return n;
    }
    void restore(CompoundTag n){
        var list=n.getList("Rows",Tag.TAG_COMPOUND);
        if(!empty()||list.isEmpty()||list.size()>MAX)throw new IllegalArgumentException("Invalid conversion journal");
        for(int i=0;i<list.size();i++)add(Row.read(list.getCompound(i)));
        limited=n.getBoolean("Limited");
        if(limited&&list.size()!=MAX||!save().equals(n))throw new IllegalArgumentException("Conversion mismatch");
    }
    JsonObject report(){
        var n=new JsonObject();var list=new JsonArray();
        rows.forEach(row->list.add(row.report()));n.add("rows",list);n.addProperty("limited",limited);return n;
    }
}
