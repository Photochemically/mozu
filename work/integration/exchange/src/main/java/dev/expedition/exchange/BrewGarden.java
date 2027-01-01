package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SuspiciousEffectHolder;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.DepotRules.MC;
import static dev.expedition.exchange.ForgeGuide.sample;

/** Consult the registered growing and food recipes, never read nearby crops or give a stew. */
final class BrewGarden {
    private BrewGarden(){}
    enum Crop {
        WART("nether_wart","soul_sand"), CARROT("carrot"), MELON("melon_seeds","dirt","melon"),
        CANE("sugar_cane","sand"), BROWN("brown_mushroom","mycelium"), RED("red_mushroom","mycelium"),
        POPPY("poppy","dirt","poppy",MC+"night_vision"), ALLIUM("allium","dirt","allium",MC+"fire_resistance"),
        DAISY("oxeye_daisy","dirt","oxeye_daisy",MC+"regeneration"), DANDELION("dandelion","dirt","dandelion",MC+"saturation");
        final String seed,soil,output,effect;
        Crop(String name){this(name,"dirt");}
        Crop(String name,String soil){this(name,soil,name);}
        Crop(String seed,String soil,String output){this(seed,soil,output,null);}
        Crop(String seed,String soil,String output,String effect){
            this.seed=MC+seed;this.soil=MC+soil;this.output=MC+output;this.effect=effect;
        }
    }
    static int possible(Map<String,Integer> stock,Crop herb){
        if(herb.effect==null)return 0;
        return Math.min(Math.min(stock.getOrDefault(herb.seed,0),stock.getOrDefault(MC+"bowl",0)),
            Math.min(stock.getOrDefault(Crop.RED.seed,0),stock.getOrDefault(Crop.BROWN.seed,0)));
    }
    static int harvest(Level level,Crop crop){
        if(!ModList.get().isLoaded("immersiveengineering"))return 0;
        try{return Cloche.read(level,crop);}
        catch(RuntimeException|LinkageError invalid){return 0;}
    }
    private static final class Cloche {
        static int read(Level level,Crop crop){
            var seed=sample(crop.seed);var soil=sample(crop.soil);
            var r=blusunrize.immersiveengineering.api.crafting.ClocheRecipe.findRecipe(level,seed,soil,null);
            if(r==null || r.getClass()!=blusunrize.immersiveengineering.api.crafting.ClocheRecipe.class
                    || !r.matches(seed,soil) || r.getTime(seed,soil)<=0)return 0;
            var outputs=r.getOutputs(seed,soil);
            if(outputs.size()!=1)return 0;
            ItemStack out=outputs.get(0).get();
            return !out.isEmpty() && out.getCount()<=64 && BrewRoutes.one(out,sample(crop.output),out.getCount())?out.getCount():0;
        }
    }

    static Component soup(Level level,Crop herb){
        if(herb.effect==null)return null;
        try{
            var flower=sample(herb.seed);
            var effect=SuspiciousEffectHolder.tryGet(flower.getItem());
            if(effect==null || !herb.effect.equals(String.valueOf(BuiltInRegistries.MOB_EFFECT.getKey(effect.getSuspiciousEffect())))
                    || effect.getEffectDuration()<=0)return null;
            var items=List.of(sample(Crop.BROWN.seed),sample(Crop.RED.seed),sample(MC+"bowl"),flower);
            var recipe=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,PartRecipe.grid(items),level).orElse(null);
            if(recipe==null || recipe.getClass()!=SuspiciousStewRecipe.class)return null;
            var expected=new ItemStack(Items.SUSPICIOUS_STEW);
            SuspiciousStewItem.saveMobEffect(expected,effect.getSuspiciousEffect(),effect.getEffectDuration());
            if(!BrewRoutes.one(recipe.assemble(PartRecipe.grid(items),level.registryAccess()),expected,1))return null;
            return effect.getSuspiciousEffect().getDisplayName().copy().append(effect.getSuspiciousEffect().isInstantenous()
                ?" · 即时":" · "+effect.getEffectDuration()/20.0+" 秒");
        }catch(RuntimeException|LinkageError invalid){return null;}
    }
}
