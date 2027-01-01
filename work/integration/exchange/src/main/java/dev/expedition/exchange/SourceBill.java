package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MasterGoods.*;
import static dev.expedition.exchange.ForgePlan.*;

/** Only deficits enter this bill. The forge, extra grid and study have already shared one inventory. */
record SourceBill(Map<String,Integer> missing,Map<String,Integer> smelt,int manual,
                  boolean equipment,boolean fabricProtected,Map<String,Integer> applied) {
    record Metal(String key){
        String raw(){return "silentgear:raw_"+key;}
        String ingot(){return "silentgear:"+key+"_ingot";}
        String recipe(boolean blast){return "silentgear:"+key+"_raw_ore_"+(blast?"blasting":"smelting");}
    }
    static final List<Metal> METALS=List.of(new Metal("crimson_iron"),new Metal("azure_silver"));
    // Never accept a tag, arbitrary NBT, a tool, a relic, currency or a container via recipe data.
    static final Set<String> STOCK=Set.of(
            ForgeSupply.ORE,ForgeGuide.INGOT,MECHANISM,TYRIAN,CRIMSON,ForgeSupply.AZURE,ForgeSupply.SHELL,
            "silentgear:crimson_iron_ingot","silentgear:azure_silver_ingot","minecraft:netherite_scrap",
            "minecraft:shulker_shell","minecraft:obsidian","minecraft:blaze_rod","minecraft:magma_cream",
            "minecraft:gold_ingot","minecraft:dragon_breath","minecraft:amethyst_shard",
            "minecraft:phantom_membrane","minecraft:ender_eye","minecraft:gold_nugget","minecraft:nether_bricks",
            MidGoods.STONE,MidGoods.THREAD,MidGoods.FABRIC_ID,ENDER,BLAZE,CRY,DUST,MYTHIC,EPIC,EVIL,
            SHEET,FIBER,WOVEN,STAR,SLATE,BLANK,SOCKET,REFINE);
    SourceBill {
        missing=positive(missing);
        smelt=positive(smelt);
        applied=positive(applied);
        if(manual<0)throw new IllegalArgumentException();
    }
    static Map<String,Integer> positive(Map<String,Integer> values){
        var sorted=new TreeMap<String,Integer>();
        values.forEach((id,n)->{
            if(id.isBlank() || n<1 || n>36*64)throw new IllegalArgumentException("Invalid quantity");
            sorted.put(id,n);
        });
        return Collections.unmodifiableMap(sorted);
    }
    static SourceBill price(Map<String,Integer> forge,Map<String,Integer> side,int manual,
                            MasterPlan.Plan research,Map<String,Integer> smeltable){
        var gap=new TreeMap<String,Integer>();
        var melt=new TreeMap<String,Integer>();
        for(var section:List.of(forge,side,research==null?Map.<String,Integer>of():research.missing()))
            section.forEach((id,n)->gap.merge(id,n,Math::addExact));
        for(var metal:METALS){
            int n=gap.getOrDefault(metal.ingot(),0);
            int count=Math.min(n,smeltable.getOrDefault(metal.raw(),0));
            if(count<=0)continue;
            melt.put(metal.raw(),count);
            if(count==n)gap.remove(metal.ingot());else gap.put(metal.ingot(),n-count);
        }
        var applied=new TreeMap<>(melt);
        if(research!=null)research.input().forEach((id,n)->{
            int held=n-research.missing().getOrDefault(id,0);
            if(held>0 && !id.startsWith("#"))applied.merge(id,held,Math::addExact);
        });
        return new SourceBill(gap,melt,manual,research!=null && (research.lava()>0 || !research.equipment().isEmpty()),false,applied);
    }
    // Provenance for the return report only. These units already reduced the quote upstream.
    SourceBill withWorkshop(Map<String,Integer> spent){
        var use=new TreeMap<>(applied);
        spent.forEach((id,n)->{if(n>0 && STOCK.contains(id))use.merge(id,n,Math::addExact);});
        return new SourceBill(missing,smelt,manual,equipment,fabricProtected,use);
    }
    SourceBill protect(boolean pending){
        if(!pending || !(missing.containsKey(MidGoods.THREAD) || missing.containsKey(MidGoods.FABRIC_ID)))return this;
        return new SourceBill(missing,smelt,manual,equipment,true,applied);
    }
    Map<String,Integer> eligible(){
        var accepted=new TreeMap<String,Integer>();
        missing.forEach((id,n)->{if(STOCK.contains(id))accepted.put(id,n);});
        if(fabricProtected){
            accepted.remove(MidGoods.THREAD);
            accepted.remove(MidGoods.FABRIC_ID);
        }
        return Collections.unmodifiableMap(accepted);
    }
    static Map<String,Integer> limit(Map<String,Integer> approved,Map<String,Integer> current){
        var items=new TreeMap<String,Integer>();
        approved.forEach((id,n)->{
            int take=Math.min(n,current.getOrDefault(id,0));
            if(take>0 && STOCK.contains(id))items.put(id,take);
        });
        return Collections.unmodifiableMap(items);
    }
}
