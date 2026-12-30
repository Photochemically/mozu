package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.wrapper.RecipeWrapper;
import static dev.expedition.exchange.ForgeGuide.sample;

/** Probe the actual machine selectors with detached samples. Never process a real stack. */
final class FieldMachines {
    private FieldMachines(){}
    static final String COAL="minecraft:coal", CHARCOAL="minecraft:charcoal", STICK="minecraft:stick";
    record Check(int bottles,int hands){
        boolean ok(){return bottles==3 && hands==2;}
        String summary(){return " · 灌装 "+bottles+"/3 · 机械手 "+hands+"/2";}
    }
    static Check check(ServerPlayer p){
        int bottles=0,hands=0;
        for(var r:FieldRation.values())if(bottle(p,r))bottles++;
        for(var id:List.of(COAL,CHARCOAL))if(deploy(p,id))hands++;
        return new Check(bottles,hands);
    }
    static boolean bottle(ServerPlayer p,FieldRation r){
        if(r.base().input()==null || !ModList.get().isLoaded("immersiveengineering"))return false;
        try{return Bottler.matches(p,r);}
        catch(RuntimeException|LinkageError changed){return false;}
    }
    static boolean deploy(ServerPlayer p,String fuel){
        if(!ModList.get().isLoaded("create") || !(COAL.equals(fuel)||CHARCOAL.equals(fuel)))return false;
        try{return Arm.matches(p,fuel);}
        catch(RuntimeException|LinkageError changed){return false;}
    }
    private static boolean result(ItemStack stack,String id,int count){
        return !stack.isEmpty() && stack.getCount()==count && !stack.hasTag() && id.equals(SilentParts.key(stack));
    }

    private static final class Bottler {
        static boolean matches(ServerPlayer p,FieldRation r){
            var base=r.base();
            var id=ResourceLocation.parse("expedition:field_bottle_"+r.mode.key());
            var recipe=p.server.getRecipeManager().byKey(id).orElse(null);
            if(!(recipe instanceof blusunrize.immersiveengineering.api.crafting.BottlingMachineRecipe b)
                || b.getClass()!=blusunrize.immersiveengineering.api.crafting.BottlingMachineRecipe.class
                || b.inputs.length!=1 || b.inputs[0].getCount()!=1
                || !RationRecipes.exact(b.inputs[0].getBaseIngredient(),base.input())
                || b.output.get().size()!=1 || !result(b.output.get().get(0),r.food,1)
                || b.fluidInput.getAmount()!=250)return false;
            String tag=r==FieldRation.DIVE?"expedition:ration_chocolate":base.fluid().substring(1);
            var spec=b.fluidInput.serialize().getAsJsonObject();
            if(spec.size()!=2 || !spec.get("tag").getAsString().equals(tag))return false;
            var fluids=b.fluidInput.getMatchingFluidStacks();
            if(fluids.isEmpty() || fluids.size()>64)return false;
            for(var fluid:fluids){
                if(fluid.isEmpty() || fluid.hasTag() || !b.fluidInput.test(fluid))return false;
                if(r==FieldRation.DIVE && !ResourceLocation.parse(base.fluid()).equals(
                    net.minecraftforge.registries.ForgeRegistries.FLUIDS.getKey(fluid.getFluid())))return false;
                var found=blusunrize.immersiveengineering.api.crafting.BottlingMachineRecipe
                    .findRecipe(p.level(),fluid.copy(),sample(base.input()));
                if(found!=b)return false;
            }
            return true;
        }
    }

    private static final class Arm {
        static boolean matches(ServerPlayer p,String fuel){
            var belt=new ItemStackHandler(2);
            belt.setStackInSlot(0,sample(STICK));
            belt.setStackInSlot(1,sample(fuel));
            Object found=com.simibubi.create.AllRecipeTypes.DEPLOYING.find(new RecipeWrapper(belt),p.level()).orElse(null);
            if(!(found instanceof com.simibubi.create.content.kinetics.deployer.DeployerApplicationRecipe a)
                || a.getClass()!=com.simibubi.create.content.kinetics.deployer.DeployerApplicationRecipe.class
                || !a.getId().toString().equals("expedition:field_torch_"+fuel.substring(10))
                || a.shouldKeepHeldItem() || a.getIngredients().size()!=2
                || !RationRecipes.exact(a.getProcessedItem(),STICK)
                || !RationRecipes.exact(a.getRequiredHeldItem(),fuel)
                || !a.getFluidIngredients().isEmpty() || !a.getFluidResults().isEmpty()
                || a.getRollableResults().size()!=1)return false;
            var roll=a.getRollableResults().get(0);
            return roll.getChance()==1f && result(roll.getStack(),"minecraft:torch",4);
        }
    }
}
