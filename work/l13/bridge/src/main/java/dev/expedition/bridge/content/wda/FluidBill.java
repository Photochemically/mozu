package dev.expedition.bridge.content.wda;

import java.util.*;
import net.minecraft.nbt.*;
import com.google.gson.*;

/** One debit per distinct liquid. Use proportional allocation within one
 * tank. The indivisible remainder stays in the tank, never paid twice. */
public record FluidBill(String recipe,List<Dose> doses){
    public static final String TRIAL="expedition_test:b4/trace_blend";
    static final String LAVA="minecraft:lava",WATER="minecraft:water";
    record Lot(String fluid,int amount,int hand,int previous,int added,boolean restored,int ie,int ieAdded){
        Lot(String fluid,int amount,int hand,int previous,int added,boolean restored){
            this(fluid,amount,hand,previous,added,restored,0,0);
        }
        Lot{
            if(!LAVA.equals(fluid)&&!WATER.equals(fluid)||amount<=0||amount>1000||hand<0||hand>amount
                    ||ie<0||ie>amount-hand||ieAdded<0||ieAdded>ie||ieAdded>added||ie-ieAdded>amount-hand-added
                    ||previous<0||previous>=RewardReceipts.MAX||added<0||added>amount-hand
                    ||previous==0&&!(hand==1000||added==amount)||previous!=0&&added==amount)
                throw new IllegalArgumentException("Unproven liquid source");
        }
        static Lot hand(String fluid){return new Lot(fluid,1000,1000,0,0,false);}
        static Lot pipe(String fluid,int amount){return new Lot(fluid,amount,0,0,amount,false);}
        static Lot engineering(String fluid,int n){return new Lot(fluid,n,0,0,n,false,n,n);}
        Lot topUp(int n){return topUp(n,false);}
        Lot topUp(int n,boolean engineering){
            if(n<1||n>1000-amount)throw new IllegalArgumentException("Invalid inlet");
            int inlet=engineering?n:0;
            return new Lot(fluid,amount+n,hand,previous,added+n,restored,ie+inlet,ieAdded+inlet);
        }
        Lot reload(){return new Lot(fluid,amount,hand,previous,added,true,ie,ieAdded);}
        CompoundTag save(){
            var n=new CompoundTag();n.putString("Fluid",fluid);n.putInt("Amount",amount);n.putInt("Hand",hand);
            if(ie>0){n.putInt("Engineering",ie);n.putInt("EngineeringIn",ieAdded);}
            n.putInt("Previous",previous);n.putInt("Added",added);if(restored)n.putBoolean("Restored",true);
            return n;
        }
        static Lot read(CompoundTag n){
            return new Lot(n.getString("Fluid"),n.getInt("Amount"),n.getInt("Hand"),n.getInt("Previous"),
                    n.getInt("Added"),n.getBoolean("Restored"),n.getInt("Engineering"),n.getInt("EngineeringIn"));
        }
    }
    record Dose(Lot lot,int used){
        Dose{if(used<1||used>lot.amount)throw new IllegalArgumentException("Invalid drain");}
        int manual(){return used*lot.hand/lot.amount;}
        int engineering(){
            return lot.ie==0?0:(used-manual())*lot.ie/(lot.amount-lot.hand);
        }
        int left(){return lot.amount-used;}
        Lot remaining(int event){
            return left()==0?null:new Lot(lot.fluid,left(),lot.hand-manual(),event,0,false,lot.ie-engineering(),0);
        }
        JsonObject report(){
            var row=new JsonObject();row.addProperty("fluid",lot.fluid);row.addProperty("before",lot.amount);
            row.addProperty("previous",lot.previous);row.addProperty("pipedIn",lot.added);
            row.addProperty("handBefore",lot.hand);row.addProperty("handUsed",manual());row.addProperty("pipeUsed",used-manual());
            row.addProperty("left",left());row.addProperty("cost36000",lot.fluid.equals(LAVA)?36*used:0);
            if(lot.previous==0&&lot.hand==1000)row.addProperty("returned","minecraft:bucket");
            if(lot.ie>0){
                row.addProperty("ieBefore",lot.ie);row.addProperty("ieIn",lot.ieAdded);
                row.addProperty("ieUsed",engineering());
            }
            if(lot.restored)row.addProperty("restored",true);
            return row;
        }
    }
    static String stoneRecipe(String recipe){
        return TRIAL.equals(recipe)?LavaUse.Stone.ANDESITE.recipe:recipe;
    }
    static int need(String recipe,String fluid){
        if(WATER.equals(fluid))return TRIAL.equals(recipe)?250:BasinWater.DOUGH.equals(recipe)?1000:0;
        return LAVA.equals(fluid)&&LavaUse.stone(stoneRecipe(recipe))!=null?100:0;
    }
    public FluidBill{
        doses=List.copyOf(doses);
        if(doses.size()!=(TRIAL.equals(recipe)?2:1))throw new IllegalArgumentException("Missing liquid");
        var ids=new HashSet<String>();
        for(var d:doses)if(!ids.add(d.lot.fluid)||need(recipe,d.lot.fluid)!=d.used)
            throw new IllegalArgumentException("Recipe debit mismatch");
    }
    String output(){
        return BasinWater.DOUGH.equals(recipe)?"create:dough":LavaUse.stone(stoneRecipe(recipe)).result;
    }
    void checkInputs(List<String> items,List<MixPlan.Debit> inputs){
        if(!BasinWater.DOUGH.equals(recipe)){
            new LavaUse(stoneRecipe(recipe),1000,0).checkInputs(items,inputs);return;
        }
        if(!items.equals(List.of("create:wheat_flour"))||inputs.get(0).units()!=1)
            throw new IllegalArgumentException("Invalid flour");
    }
    CompoundTag save(){
        var tag=new CompoundTag();tag.putString("Recipe",recipe);var rows=new ListTag();
        for(var dose:doses){var n=dose.lot.save();n.putInt("Drain",dose.used);rows.add(n);}
        tag.put("Doses",rows);return tag;
    }
    static FluidBill read(CompoundTag n){
        var rows=n.getList("Doses",Tag.TAG_COMPOUND);var list=new ArrayList<Dose>();
        if(rows.size()>2)throw new IllegalArgumentException("Too many fluids");
        for(int i=0;i<rows.size();i++){
            var row=rows.getCompound(i);list.add(new Dose(Lot.read(row),row.getInt("Drain")));
        }
        return new FluidBill(n.getString("Recipe"),list);
    }
    void report(JsonObject out){
        var obj=new JsonObject();obj.addProperty("recipe",recipe);var rows=new JsonArray();
        for(var d:doses)rows.add(d.report());
        obj.add("doses",rows);out.add("supply",obj);
    }
}
