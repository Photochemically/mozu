package dev.expedition.exchange;

import java.util.*;
import java.util.function.Function;
import static dev.expedition.exchange.ForgeGuide.INGOT;
import static dev.expedition.exchange.ForgePlan.*;

/** Walk only the five verified processes, in reverse dependency order. */
final class ForgeSupply {
    private ForgeSupply(){}
    static final String ORE="enigmaticlegacy:etherium_ore";
    static final String AZURE="silentgear:azure_electrum_ingot";
    static final String SHELL="silentgear:crushed_shulker_shell";
    record Feed(String id,int count){}
    record Step(String product,int yield,String arc,String basin,String heat,List<Feed> feeds){}
    static final List<Step> STEPS=List.of(
        new Step(INGOT,1,"etherium_arc","","",List.of(new Feed(ORE,1))),
        new Step(TYRIAN,4,"tyrian_arc","tyrian_superheated","SUPERHEATED",List.of(
            new Feed(SHELL,1),new Feed(CRIMSON,1),new Feed(AZURE,1),new Feed("minecraft:netherite_scrap",1))),
        new Step(CRIMSON,1,"crimson_steel_arc","crimson_steel_mixing","HEATED",List.of(
            new Feed("silentgear:crimson_iron_ingot",4),new Feed("minecraft:blaze_rod",2),new Feed("minecraft:magma_cream",1))),
        new Step(AZURE,1,"azure_electrum_arc","azure_electrum_mixing","HEATED",List.of(
            new Feed("silentgear:azure_silver_ingot",4),new Feed("minecraft:gold_ingot",2),new Feed("minecraft:ender_pearl",1))),
        new Step(SHELL,1,"","shell_compacting","NONE",List.of(
            new Feed("minecraft:obsidian",1),new Feed("minecraft:shulker_shell",1)))
    );
    record Machine(String label,int ticks,int energy){
        String describe(int runs){
            return label+(ticks>0?" "+((long)ticks*runs)+" 刻":"")
                +(energy>0?" / "+LineCost.draw(runs,energy,ticks)+" FE":"");
        }
    }
    record Batch(Step step,int runs,int surplus,List<Machine> machines){}
    record Request(int required,int stock){
        int missing(){return Math.max(required-stock,0);}
    }
    record Estimate(List<Batch> batches,Map<String,Request> raw){}
    record Allocation(Estimate estimate,Map<String,Integer> used){}
    static Estimate expand(Plan plan,Map<String,Integer> stock,Function<Step,List<Machine>> available){
        return allocate(plan,stock,available).estimate();
    }
    static Allocation allocate(Plan plan,Map<String,Integer> stock,Function<Step,List<Machine>> available){
        var used=new TreeMap<String,Integer>();
        var demand=new TreeMap<String,Integer>();
        for(var entry:plan.use().entrySet())demand.put(entry.getKey(),entry.getValue().required());
        var batches=new ArrayList<Batch>();
        for(var step:STEPS){
            String id=step.product();
            int need=demand.getOrDefault(id,0)-stock.getOrDefault(id,0);
            if(need<=0)continue;
            var machines=available.apply(step);
            if(machines.isEmpty())continue;
            int runs=1+(need-1)/step.yield();
            // A partial stock of this intermediate has already been applied before expanding its deficit.
            if(stock.getOrDefault(id,0)>0)used.put(id,stock.get(id));
            demand.remove(id);
            batches.add(new Batch(step,runs,(int)((long)runs*step.yield()-need),List.copyOf(machines)));
            for(var feed:step.feeds())demand.merge(feed.id(),Math.multiplyExact(feed.count(),runs),Math::addExact);
        }
        Collections.reverse(batches);
        var raw=new TreeMap<String,Request>();
        for(var e:demand.entrySet())raw.put(e.getKey(),new Request(e.getValue(),stock.getOrDefault(e.getKey(),0)));
        raw.forEach((id,r)->{
            int n=Math.min(r.required(),r.stock());
            if(n>0)used.put(id,n);
        });
        return new Allocation(new Estimate(List.copyOf(batches),Collections.unmodifiableMap(raw)),Map.copyOf(used));
    }
}
