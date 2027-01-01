package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.MarketPlan.*;
import static dev.expedition.exchange.ForgeGuide.sample;
import static dev.expedition.exchange.BrewRoutes.one;

/** Optional workshop substitutions for a single personal list. No machine or tank access. */
final class MarketRoutes {
    private MarketRoutes(){}
    static Routes live(ServerPlayer p,BrewPlan.Bill bill,boolean plant){
        if(bill.need()>0 && (plant?!BrewRoutes.heated(bill) && BrewRoutes.mixerEnergy(p.level(),bill)<0:
                !BrewRoutes.stand(bill)))throw new IllegalArgumentException("Unsupported brewing chain");
        int wheel=0,crusher=0;
        if(bill.demand().containsKey(POWDER)){
            if(ModList.get().isLoaded("create"))try{wheel=Wheel.yieldOf(p);}catch(RuntimeException|LinkageError ignored){}
            if(ModList.get().isLoaded("immersiveengineering"))try{crusher=Crusher.yieldOf(p);}catch(RuntimeException|LinkageError ignored){}
        }
        return new Routes(BrewRoutes.parts(p.level()),gold(p),CareProcessing.sugar(p),wheel,crusher);
    }
    private static boolean gold(ServerPlayer p){
        try{
            var r=p.server.getRecipeManager().byKey(ResourceLocation.parse(NUGGET)).orElse(null);
            return r!=null && r.getClass()==ShapelessRecipe.class && r.getIngredients().size()==1
                && RationRecipes.exact(r.getIngredients().get(0),GOLD) && !sample(GOLD).hasCraftingRemainingItem()
                && one(r.getResultItem(p.level().registryAccess()),sample(NUGGET),9);
        }catch(RuntimeException|LinkageError unavailable){return false;}
    }
    private static final class Crusher {
        static int yieldOf(ServerPlayer p){
            var r=blusunrize.immersiveengineering.api.crafting.CrusherRecipe.findRecipe(p.level(),sample(GLOW));
            return r!=null && r.getClass()==blusunrize.immersiveengineering.api.crafting.CrusherRecipe.class
                && r.getId().toString().equals("immersiveengineering:crusher/glowstone")
                && RationRecipes.exact(r.input,GLOW) && r.secondaryOutputs.isEmpty()
                && one(r.output.get(),sample(POWDER),4) && r.getTotalProcessEnergy()>0?4:0;
        }
    }
    private static final class Wheel {
        static int yieldOf(ServerPlayer p){
            var bag=new net.minecraftforge.items.ItemStackHandler(1);
            bag.setStackInSlot(0,sample(GLOW));
            Object found=com.simibubi.create.AllRecipeTypes.CRUSHING.find(
                new net.minecraftforge.items.wrapper.RecipeWrapper(bag),p.level()).orElse(null);
            if(!(found instanceof com.simibubi.create.content.kinetics.crusher.CrushingRecipe r)
                || r.getClass()!=com.simibubi.create.content.kinetics.crusher.CrushingRecipe.class
                || !r.getId().toString().equals("create:crushing/glowstone") || r.getIngredients().size()!=1
                || !RationRecipes.exact(r.getIngredients().get(0),GLOW) || !r.getFluidIngredients().isEmpty()
                || !r.getFluidResults().isEmpty() || r.getRollableResults().size()!=2)return 0;
            var a=r.getRollableResults().get(0);
            var b=r.getRollableResults().get(1);
            return a.getChance()==1 && one(a.getStack(),sample(POWDER),3) && b.getChance()==0.5f
                && one(b.getStack(),sample(POWDER),1)?3:0;
        }
    }
}
