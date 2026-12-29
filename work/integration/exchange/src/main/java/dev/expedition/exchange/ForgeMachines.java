package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.ForgeGuide.sample;
import static dev.expedition.exchange.ForgeSupply.*;

/** Validate current recipe structure before expanding a shortfall. Optional types stay in nested adapters. */
final class ForgeMachines {
    private ForgeMachines(){}
    private static Recipe<?> recipe(Level level,String id){
        return level.getRecipeManager().byKey(ResourceLocation.parse(id)).orElse(null);
    }
    private static boolean result(Step step,ItemStack stack){
        return stack.getCount()==step.yield() && ItemStack.isSameItemSameTags(stack,sample(step.product()));
    }
    static List<Machine> options(Level level,Step step){
        var list=new ArrayList<Machine>();
        if(step.product().equals(ForgeGuide.INGOT)){
            for(boolean blast:new boolean[]{false,true}){
                var r=recipe(level,step.product()+(blast?"_from_blasting":""));
                if(r instanceof AbstractCookingRecipe c && c.getClass()==(blast?BlastingRecipe.class:SmeltingRecipe.class)
                        && c.getIngredients().size()==1 && c.getIngredients().get(0).test(sample(ORE))
                        && result(step,c.getResultItem(level.registryAccess())) && c.getCookingTime()>0)
                    list.add(new Machine(blast?"高炉":"熔炉",c.getCookingTime(),0));
            }
        }
        if(!step.basin().isEmpty() && ModList.get().isLoaded("create")){
            try{if(Basin.matches(level,step))list.add(new Machine(switch(step.heat()){
                case "HEATED" -> "加热搅拌";
                case "SUPERHEATED" -> "超级加热搅拌";
                default -> "工作盆辊压";
            },0,0));}
            catch(LinkageError|RuntimeException ignored){ /* Unknown provider: no quoted route. */ }
        }
        if(!step.arc().isEmpty() && ModList.get().isLoaded("immersiveengineering")){
            try{
                var arc=Arc.quote(level,step);
                if(arc!=null)list.add(arc);
            }catch(LinkageError|RuntimeException ignored){ /* Keep the other verified routes. */ }
        }
        return List.copyOf(list);
    }

    private static final class Basin {
        static boolean matches(Level level,Step step){
            var r=recipe(level,"expedition:"+step.basin());
            if(!(r instanceof com.simibubi.create.content.processing.recipe.ProcessingRecipe<?> process)
                || r.getClass()!=(step.heat().equals("NONE")?
                    com.simibubi.create.content.kinetics.mixer.CompactingRecipe.class:
                    com.simibubi.create.content.kinetics.mixer.MixingRecipe.class)
                || !process.getRequiredHeat().name().equals(step.heat())
                || !process.getFluidIngredients().isEmpty() || !process.getFluidResults().isEmpty()
                || process.getRollableResults().size()!=1)return false;
            var out=process.getRollableResults().get(0);
            if(out.getChance()!=1 || !result(step,out.getStack()))return false;
            var inputs=process.getIngredients();
            var items=new ArrayList<ItemStack>();
            for(var feed:step.feeds()){
                var stack=sample(feed.id());
                if(stack.isEmpty())return false;
                items.add(stack.copyWithCount(feed.count()));
            }
            return inputs.size()==step.feeds().stream().mapToInt(Feed::count).sum()
                && BenchPlan.price(inputs,items,ItemStack::getCount,Ingredient::test).ready();
        }
    }

    private static final class Arc {
        static Machine quote(Level level,Step step){
            var raw=recipe(level,"expedition:"+step.arc());
            if(!(raw instanceof blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe r)
                    || r.getClass()!=blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe.class
                    || r.getMultipleProcessTicks()!=0 || r.getTotalProcessEnergy()<=0 || r.getTotalProcessTime()<=0
                    || r.additives.length!=step.feeds().size()-1 || !r.secondaryOutputs.isEmpty() || !r.slag.get().isEmpty()
                    || r.getBaseOutputs().size()!=1 || !result(step,r.getBaseOutputs().get(0)))return null;
            var first=step.feeds().get(0);
            var in=sample(first.id()).copyWithCount(first.count());
            if(in.isEmpty() || r.input.getCount()!=first.count() || !r.input.test(in))return null;
            var aux=NonNullList.withSize(4,ItemStack.EMPTY);
            int[] need=new int[4];
            for(int i=0;i<r.additives.length;i++){
                var feed=step.feeds().get(i+1);
                var input=sample(feed.id()).copyWithCount(feed.count());
                if(input.isEmpty() || r.additives[i].getCount()!=feed.count() || !r.additives[i].test(input))return null;
                aux.set(i,input);
                need[i]=feed.count();
            }
            if(blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe.findRecipe(level,in,aux)!=r
                    || !Arrays.equals(need,r.getConsumedAdditives(aux,true)))return null;
            return new Machine("电弧炉",r.getTotalProcessTime(),r.getTotalProcessEnergy());
        }
    }
}
