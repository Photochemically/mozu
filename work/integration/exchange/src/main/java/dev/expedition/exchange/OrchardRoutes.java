package dev.expedition.exchange;

import java.util.*;
import java.util.function.BooleanSupplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraftforge.registries.ForgeRegistries;
import static dev.expedition.exchange.OrchardPlan.*;
import static dev.expedition.exchange.ForgeGuide.sample;
import static dev.expedition.exchange.DepotRules.MC;

/** Inspect the selected recipes, never chunk-load a machine or infer its power/contents. */
final class OrchardRoutes {
    private OrchardRoutes(){}
    private static boolean check(BooleanSupplier test){
        try{return test.getAsBoolean();}
        catch(RuntimeException|LinkageError unavailable){return false;}
    }
    private static boolean same(ItemStack s,String id,int n){
        return !s.isEmpty() && s.getCount()==n && !s.hasTag() && ItemStack.isSameItemSameTags(s,sample(id));
    }
    static boolean hand(ServerPlayer p,Log log){
        return check(()->{
            var r=p.server.getRecipeManager().byKey(ResourceLocation.parse(log.board())).orElse(null);
            var in=sample(log.input());
            return r!=null && r.getClass()==ShapelessRecipe.class && r.getIngredients().size()==1
                && !in.isEmpty() && !in.hasCraftingRemainingItem() && r.getIngredients().get(0).isSimple()
                && r.getIngredients().get(0).test(in) && same(r.getResultItem(p.level().registryAccess()),log.board(),4);
        });
    }
    static boolean strip(ServerPlayer p,Log log){
        return !log.stripped() && check(()->Create.basin(p,"strip_"+log.species(),
            Map.of(log.input(),1),List.of(log.bare(),DUST),true));
    }
    static Cut cut(ServerPlayer p,Log log){
        boolean hand=hand(p,log);
        boolean press=strip(p,log);
        long energy;
        try{energy=Engineering.saw(p,log);}
        catch(RuntimeException|LinkageError unavailable){energy=0;}
        return new Cut(hand,energy,press);
    }
    static boolean mulch(ServerPlayer p){
        return check(()->Create.basin(p,"mulch",OrchardPlan.mulch(1),List.of(FERT),false));
    }
    static boolean glass(ServerPlayer p){
        return check(()->Engineering.fruit(p,OAK) && Engineering.fruit(p,DARK));
    }
    static long ferment(ServerPlayer p){
        try{return Engineering.ferment(p);}
        catch(RuntimeException|LinkageError unavailable){return 0;}
    }
    private static final class Create {
        static boolean basin(ServerPlayer p,String key,Map<String,Integer> need,List<String> out,boolean press){
            var raw=p.server.getRecipeManager().byKey(ResourceLocation.parse("expedition:grove_"+key)).orElse(null);
            if(!(raw instanceof com.simibubi.create.content.processing.recipe.ProcessingRecipe<?> r)
                || r.getClass()!=(press?com.simibubi.create.content.kinetics.mixer.CompactingRecipe.class:
                    com.simibubi.create.content.kinetics.mixer.MixingRecipe.class)
                || !r.getRequiredHeat().name().equals("NONE") || !r.getFluidResults().isEmpty()
                || r.getFluidIngredients().size()!=1 || r.getRollableResults().size()!=out.size())return false;
            var water=r.getFluidIngredients().get(0);
            if(water.getRequiredAmount()!=250 || water.getMatchingFluidStacks().isEmpty()
                || !FieldRation.Base.matchesFluid(water.serialize(),250,MC+"water"))return false;
            for(int i=0;i<out.size();i++){
                var result=r.getRollableResults().get(i);
                if(result.getChance()!=1 || !same(result.getStack(),out.get(i),1))return false;
            }
            var inputs=new ArrayList<ItemStack>();
            for(var e:need.entrySet()){
                var stack=sample(e.getKey());
                if(stack.isEmpty() || stack.hasCraftingRemainingItem())return false;
                inputs.add(stack.copyWithCount(e.getValue()));
            }
            return r.getIngredients().size()==need.values().stream().mapToInt(Integer::intValue).sum()
                && BenchPlan.price(r.getIngredients(),inputs,ItemStack::getCount,Ingredient::test).ready();
        }
    }
    private static final class Engineering {
        static boolean fruit(ServerPlayer p,String seed){
            var sapling=sample(seed);
            var dirt=sample(SOIL);
            var r=blusunrize.immersiveengineering.api.crafting.ClocheRecipe.findRecipe(p.level(),sapling,dirt,null);
            return r!=null && r.getClass()==blusunrize.immersiveengineering.api.crafting.ClocheRecipe.class
                && r.getTime(sapling,dirt)==1600 && r.outputs.size()==1 && same(r.outputs.get(0).get(),APPLE,1)
                && RationRecipes.exact(r.seed,seed) && RationRecipes.exact(r.soil,SOIL);
        }
        static long saw(ServerPlayer p,Log log){
            var stack=sample(log.input());
            var r=blusunrize.immersiveengineering.api.crafting.SawmillRecipe.findRecipe(p.level(),stack);
            if(r==null || r.getClass()!=blusunrize.immersiveengineering.api.crafting.SawmillRecipe.class
                || !r.input.test(stack) || !same(r.output.get(),log.board(),6)
                || r.secondaryOutputs.size()!=1 || !same(r.secondaryOutputs.get(0).get(),DUST,1)
                || r.secondaryStripping.size()!=(log.stripped()?0:1)
                || !log.stripped() && (!same(r.stripped.get(),log.bare(),1) || !same(r.secondaryStripping.get(0).get(),DUST,1))
                || r.getTotalProcessEnergy()<=0 || r.getTotalProcessTime()<=0)return 0;
            return SupplyPlan.sawEnergy(1,r.getTotalProcessEnergy(),r.getTotalProcessTime());
        }
        static long ferment(ServerPlayer p){
            var feed=sample(APPLE);
            var r=blusunrize.immersiveengineering.api.crafting.FermenterRecipe.findRecipe(p.level(),feed);
            if(r==null || r.getClass()!=blusunrize.immersiveengineering.api.crafting.FermenterRecipe.class
                || !r.input.test(feed) || r.input.getCount()!=1 || !r.itemOutput.get().isEmpty()
                || r.fluidOutput.isEmpty() || r.fluidOutput.hasTag() || r.fluidOutput.getAmount()!=80
                || !ResourceLocation.parse("immersiveengineering:ethanol").equals(ForgeRegistries.FLUIDS.getKey(r.fluidOutput.getFluid()))
                || r.getTotalProcessEnergy()<=0 || r.getTotalProcessTime()<=0)return 0;
            return LineCost.draw(1,r.getTotalProcessEnergy(),r.getTotalProcessTime());
        }
    }
}
