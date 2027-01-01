package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.item.alchemy.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.brewing.BrewingRecipeRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.BrewPlan.*;
import static dev.expedition.exchange.ForgeGuide.sample;

/** Probe only detached specimens. Individual routes may be missing or replaced in a running pack. */
final class BrewRoutes {
    private BrewRoutes(){}
    static boolean one(ItemStack actual,ItemStack expected,int count){
        return !expected.isEmpty() && actual.getCount()==count && ItemStack.isSameItemSameTags(actual,expected);
    }
    static Set<Part> parts(Level level){
        var result=EnumSet.noneOf(Part.class);
        for(var part:Part.values())try{
            if(valid(level,part))result.add(part);
        }catch(RuntimeException|LinkageError unsupported){ /* keep the original part in the bill */ }
        return result;
    }
    private static boolean valid(Level level,Part part){
        var recipe=level.getRecipeManager().byKey(ResourceLocation.parse(part.recipe)).orElse(null);
        if(recipe==null || recipe.getClass()!=(part.width==0?ShapelessRecipe.class:ShapedRecipe.class))return false;
        var inputs=part.inputs.stream().map(ForgeGuide::sample).toList();
        if(inputs.stream().anyMatch(s->s.isEmpty() || s.hasCraftingRemainingItem()))return false;
        var cells=recipe.getIngredients();
        if(cells.stream().anyMatch(i->!i.isSimple()))return false;
        if(part.width==0){
            if(cells.size()!=inputs.size() || !BenchPlan.price(cells,inputs,ItemStack::getCount,Ingredient::test).ready())return false;
        }else{
            if(((ShapedRecipe)recipe).getWidth()!=part.width)return false;
            boolean vessel=part==Part.BOTTLES || part==Part.BUCKET;
            int index=0;
            for(int i=0;i<cells.size();i++){
                if(vessel && i!=0 && i!=2 && i!=4){
                    if(!cells.get(i).isEmpty())return false;
                }else if(index>=inputs.size() || !cells.get(i).test(inputs.get(index++)))return false;
            }
            if(index!=inputs.size() || cells.size()!=(vessel?6:9))return false;
        }
        return one(recipe.getResultItem(level.registryAccess()),sample(part.product),part.yield);
    }
    static Potion potion(String id){
        return BuiltInRegistries.POTION.getOptional(ResourceLocation.parse(id)).orElseThrow();
    }
    static ItemStack drink(String id){
        return PotionUtils.setPotion(new ItemStack(Items.POTION),potion(id));
    }
    static boolean matches(ItemStack stack,Medicine med,String id){
        var effects=PotionUtils.getMobEffects(stack);
        if(effects.size()!=1)return false;
        var effect=effects.get(0);
        var key=BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect());
        return key!=null && med.matches(id,key.toString(),effect.getDuration(),effect.getAmplifier());
    }
    static boolean stand(Bill bill){
        try{
            for(var step:bill.steps()){
                var input=drink(step.from());
                var additive=sample(step.ingredient());
                var slots=NonNullList.withSize(5,ItemStack.EMPTY);
                slots.set(0,input.copy());
                slots.set(3,additive.copy());
                if(additive.isEmpty() || additive.hasCraftingRemainingItem() ||
                    !BrewingRecipeRegistry.canBrew(slots,additive.copy(),new int[]{0,1,2}) ||
                    !one(BrewingRecipeRegistry.getOutput(input,additive),drink(step.to()),1))return false;
            }
            return true;
        }catch(RuntimeException|LinkageError changed){return false;}
    }

    static boolean heated(Bill bill){
        if(!ModList.get().isLoaded("create") || bill.steps().isEmpty())return false;
        try{return Create.enabled() && Create.check(bill);}
        catch(ReflectiveOperationException|RuntimeException|LinkageError unsupported){return false;}
    }
    static long mixerEnergy(Level level,Bill bill){
        if(!ModList.get().isLoaded("immersiveengineering") || bill.steps().isEmpty())return -1;
        try{return Engineering.check(level,bill);}
        catch(RuntimeException|LinkageError unsupported){return -1;}
    }
    private static String output(Bill bill){return bill.steps().get(bill.steps().size()-1).to();}

    private static final class Create {
        static boolean enabled()throws ReflectiveOperationException{
            // Catnip config types live in a nested dependency, outside the compile-only classpath.
            Object server=Class.forName("com.simibubi.create.infrastructure.config.AllConfigs").getMethod("server").invoke(null);
            Object recipes=server.getClass().getField("recipes").get(server);
            Object flag=recipes.getClass().getField("allowBrewingInMixer").get(recipes);
            return Boolean.TRUE.equals(flag.getClass().getMethod("get").invoke(flag));
        }
        static FluidStack fluid(String id,int amount){
            return com.simibubi.create.content.fluids.potion.PotionFluidHandler.getFluidFromPotion(potion(id),
                com.simibubi.create.content.fluids.potion.PotionFluid.BottleType.REGULAR,amount);
        }
        static boolean check(Bill bill){
            for(var step:bill.steps()){
                var ingredient=sample(step.ingredient());
                var recipes=com.simibubi.create.content.fluids.potion.PotionMixingRecipes.BY_ITEM.get(ingredient.getItem());
                if(ingredient.isEmpty() || recipes==null || recipes.size()>512)return false;
                var source=fluid(step.from(),1000);
                var target=fluid(step.to(),1000);
                boolean found=false;
                for(var recipe:recipes){
                    Recipe<?> raw=recipe;
                    if(raw.getIngredients().size()!=1 || !raw.getIngredients().get(0).test(ingredient)
                            || recipe.getFluidIngredients().size()!=1)continue;
                    var in=recipe.getFluidIngredients().get(0);
                    if(!in.test(source.copy()))continue;
                    if(in.getRequiredAmount()!=1000 || !recipe.getRequiredHeat().name().equals("HEATED")
                            || !recipe.getRollableResults().isEmpty() || recipe.getFluidResults().size()!=1
                            || !target.isFluidStackIdentical(recipe.getFluidResults().get(0)))return false;
                    found=true;
                }
                if(!found)return false;
            }
            var liquid=fluid(output(bill),250);
            var bottle=new ItemStack(Items.GLASS_BOTTLE);
            return com.simibubi.create.content.fluids.potion.PotionFluidHandler.getRequiredAmountForFilledBottle(bottle,liquid)==250
                && one(com.simibubi.create.content.fluids.potion.PotionFluidHandler.fillBottle(bottle,liquid),drink(output(bill)),1);
        }
    }

    static boolean unpackMelon(Level level){
        if(!ModList.get().isLoaded("immersiveengineering"))return false;
        try{return Engineering.unpack(level);}
        catch(RuntimeException|LinkageError unsupported){return false;}
    }
    private static final class Engineering {
        static boolean unpack(Level level){
            var mold=sample("immersiveengineering:mold_unpacking");
            var melon=sample("minecraft:melon");
            if(mold.isEmpty() || melon.isEmpty())return false;
            var r=blusunrize.immersiveengineering.api.crafting.MetalPressRecipe.findRecipe(mold,melon,level);
            return r!=null && r.getClass()==blusunrize.immersiveengineering.api.crafting.MetalPressRecipe.class
                && r.mold==mold.getItem() && r.input.getCount()==1 && r.input.getBaseIngredient().test(melon)
                && one(r.output.get(),sample("minecraft:melon_slice"),9);
        }
        static FluidStack fluid(String id,int amount){
            return blusunrize.immersiveengineering.common.fluids.PotionFluid.getFluidStackForType(potion(id),amount);
        }
        static long check(Level level,Bill bill){
            long power=0;
            for(var step:bill.steps()){
                var solids=NonNullList.withSize(8,ItemStack.EMPTY);
                solids.set(0,sample(step.ingredient()));
                var input=fluid(step.from(),1000);
                var recipe=blusunrize.immersiveengineering.api.crafting.MixerRecipe.findRecipe(level,input.copy(),solids);
                if(recipe==null || recipe.getClass()!=blusunrize.immersiveengineering.api.crafting.MixerRecipe.class
                        || recipe.fluidAmount!=1000 || recipe.fluidInput.getAmount()!=1000 || recipe.itemInputs.length!=1
                        || recipe.itemInputs[0].getCount()!=1 || !recipe.itemInputs[0].getBaseIngredient().test(solids.get(0))
                        || recipe.getTotalProcessEnergy()<=0 || !fluid(step.to(),1000).isFluidStackIdentical(recipe.fluidOutput))return -1;
                power=Math.addExact(power,LineCost.draw(step.runs(),recipe.getTotalProcessEnergy(),recipe.getTotalProcessTime()));
            }
            var bottle=new ItemStack(Items.GLASS_BOTTLE);
            var fill=blusunrize.immersiveengineering.api.crafting.BottlingMachineRecipe.findRecipe(level,fluid(output(bill),250),bottle);
            if(fill==null || fill.getClass()!=blusunrize.immersiveengineering.api.crafting.BottlingMachineRecipe.class
                    || fill.inputs.length!=1 || fill.inputs[0].getCount()!=1 || fill.fluidInput.getAmount()!=250
                    || fill.output.get().size()!=1 || !one(fill.output.get().get(0),drink(output(bill)),1))return -1;
            return power;
        }
    }
}
