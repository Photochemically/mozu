package dev.expedition.exchange;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraftforge.fluids.*;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;
import static dev.expedition.exchange.CarePlan.*;
import static dev.expedition.exchange.ForgeGuide.sample;
import static dev.expedition.exchange.DepotRules.MC;
import static dev.expedition.exchange.BrewRoutes.one;

/** Compare alternative uses of actual surplus. No tank searches or simulated outputs put into stock. */
final class CareProcessing {
    private CareProcessing(){}
    private static final String HONEY_FLUID="create:honey";
    enum Job {
        EYES("care_eyes","发酵蛛眼",MC+"fermented_spider_eye",3,0,MC+"spider_eye",MC+"spider_eye",MC+"spider_eye",
            MC+"brown_mushroom",MC+"brown_mushroom",MC+"brown_mushroom"),
        CAKE("care_cake","蛋糕",MC+"cake",1,1000,"create:dough",MC+"egg"),
        ROLLS("stead_rolls","甜甜卷","create:sweet_roll",2,500,"create:wheat_flour","create:wheat_flour",MC+"egg"),
        CHOCOLATE("stead_chocolate","巧克力","create:chocolate",750,750,MC+"cocoa_beans",MC+"cocoa_beans",MC+"cocoa_beans");
        final String recipe,title,output;
        final int amount,milk;
        final List<String> solids;
        Job(String recipe,String title,String output,int amount,int milk,String... ingredients){
            this.recipe="expedition:"+recipe;this.title=title;this.output=output;this.amount=amount;this.milk=milk;
            solids=List.of(ingredients);
        }
        int runs(int honeyMB,int milkMB,Map<String,Integer> bag){
            int runs=honeyMB/250;
            if(milk>0)runs=Math.min(runs,milkMB/milk);
            for(String id:solids)runs=Math.min(runs,bag.getOrDefault(id,0)/Collections.frequency(solids,id));
            return runs;
        }
    }
    static boolean interested(String id){
        if(Set.of(HONEY,MILK,EMPTY,BUCKET,GLASS,IRON,BLOCK).contains(id))return true;
        for(var j:Job.values())if(j.solids.contains(id))return true;
        return false;
    }
    static boolean sugar(ServerPlayer p){
        try{
            var r=recipe(p,MC+"sugar_from_honey_bottle");
            var input=sample(HONEY);
            return r!=null && r.getClass()==ShapelessRecipe.class && r.getIngredients().size()==1
                && r.getIngredients().get(0).test(input) && input.hasCraftingRemainingItem()
                && one(input.getCraftingRemainingItem(),sample(EMPTY),1)
                && one(r.getResultItem(p.level().registryAccess()),sample(MC+"sugar"),3);
        }catch(RuntimeException|LinkageError unavailable){return false;}
    }
    static boolean bottles(ServerPlayer p){
        try{
            var r=recipe(p,MC+"honey_bottle");
            if(r==null || r.getClass()!=ShapelessRecipe.class || r.getIngredients().size()!=5
                || !one(r.getResultItem(p.level().registryAccess()),sample(HONEY),4))return false;
            int blocks=0;
            for(var i:r.getIngredients()){
                if(RationRecipes.exact(i,BLOCK))blocks++;
                else if(!RationRecipes.exact(i,EMPTY))return false;
            }
            return blocks==1;
        }catch(RuntimeException|LinkageError unavailable){return false;}
    }
    private static Recipe<?> recipe(ServerPlayer p,String id){
        return p.server.getRecipeManager().byKey(ResourceLocation.parse(id)).orElse(null);
    }
    private static boolean liquid(FluidStack s,String id,int amount){
        return !s.isEmpty() && !s.hasTag() && s.getAmount()==amount &&
            ResourceLocation.parse(id).equals(ForgeRegistries.FLUIDS.getKey(s.getFluid()));
    }
    // A physical milk pail only funds the industrial comparison when a fresh specimen drains
    // the full amount and leaves an ordinary empty bucket.
    private static FluidStack milk(){
        try{
            var handler=FluidUtil.getFluidHandler(sample(MILK)).resolve().orElse(null);
            if(handler==null)return FluidStack.EMPTY;
            var drained=handler.drain(1000,net.minecraftforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE);
            if(drained.isEmpty() || drained.getAmount()!=1000 || drained.hasTag() ||
                !one(handler.getContainer(),sample(BUCKET),1))return FluidStack.EMPTY;
            return drained;
        }catch(RuntimeException|LinkageError unavailable){return FluidStack.EMPTY;}
    }

    record Supply(int honeyMB,int milkMB){}
    static Supply liquids(Pack pack,int blocks,boolean drain,boolean melt,boolean dairy){
        int honey=drain?pack.honey().spare()*250:0;
        // An unopened block stays reserved in full while even one antidote is missing.
        if(melt && pack.honey().gap()==0)honey+=blocks*1000;
        return new Supply(honey,dairy?pack.milk().spare()*1000:0);
    }
    static void show(ServerPlayer p,Pack pack,Map<String,Integer> bag){
        int spare=pack.honey().spare();
        var milk=milk();
        boolean create=ModList.get().isLoaded("create");
        boolean drain=create && Factory.source(p,false);
        boolean melt=create && Factory.source(p,true);
        var supply=liquids(pack,bag.getOrDefault(BLOCK,0),drain,melt,!milk.isEmpty());
        p.sendSystemMessage(Component.literal("先留 "+pack.honey().target()+" 瓶蜜和 "+pack.milk().target()+
            " 桶奶。可另用 "+spare+" 瓶蜜、"+pack.milk().spare()+" 桶奶。"));
        if(pack.honey().gap()>0 && bag.containsKey(BLOCK))
            p.sendSystemMessage(Component.literal("蜂蜜瓶未备齐，先留整块蜂蜜分装。"));
        p.sendSystemMessage(Component.literal("可转为蜂蜜 "+supply.honeyMB+" mB、牛奶 "+supply.milkMB+" mB。未核实的容器或配方不计。"));
        if(create)for(var job:Job.values()){
            if(!Factory.valid(p,job,milk))continue;
            int runs=job.runs(supply.honeyMB,supply.milkMB,bag);
            var line=Component.literal(job.title+" ×"+job.amount+(job==Job.CHOCOLATE?" mB":"")+" · 蜂蜜 250");
            if(job.milk>0)line.append("、牛奶 "+job.milk);
            line.append(" mB");
            for(String id:new LinkedHashSet<>(job.solids))
                line.append("、").append(sample(id).getHoverName()).append(" ×"+Collections.frequency(job.solids,id));
            p.sendSystemMessage(line.append(" · 可做 "+runs+" 批"));
        }
        if(ModList.get().isLoaded("immersiveengineering"))Engineering.show(p,spare);
        p.sendSystemMessage(Component.literal("各行共用同一份余料，选一条加工后重新盘点。需另备设备与热源。罐存和未收回的空容器未计。"));
    }
    private static final class Factory {
        static boolean source(ServerPlayer p,boolean block){
            try{
                var raw=recipe(p,block?"create:mixing/honey":"create:emptying/honey_bottle");
                if(raw==null || raw.getClass()!=(block?com.simibubi.create.content.kinetics.mixer.MixingRecipe.class:
                        com.simibubi.create.content.fluids.transfer.EmptyingRecipe.class))return false;
                var r=(com.simibubi.create.content.processing.recipe.ProcessingRecipe<?>)raw;
                if(raw.getIngredients().size()!=1 || !raw.getIngredients().get(0).test(sample(block?BLOCK:HONEY))
                    || !r.getFluidIngredients().isEmpty() || r.getFluidResults().size()!=1
                    || !liquid(r.getFluidResults().get(0),HONEY_FLUID,block?1000:250))return false;
                var out=r.getRollableResults();
                return block?out.isEmpty() && r.getRequiredHeat().name().equals("HEATED"):
                    out.size()==1 && out.get(0).getChance()==1 && one(out.get(0).getStack(),sample(EMPTY),1);
            }catch(RuntimeException|LinkageError unavailable){return false;}
        }
        static boolean valid(ServerPlayer p,Job j,FluidStack milk){
            try{
                var raw=recipe(p,j.recipe);
                if(!(raw instanceof com.simibubi.create.content.kinetics.mixer.MixingRecipe r)
                    || r.getClass()!=com.simibubi.create.content.kinetics.mixer.MixingRecipe.class
                    || !r.getRequiredHeat().name().equals("HEATED") || raw.getIngredients().size()!=j.solids.size())return false;
                var samples=j.solids.stream().map(ForgeGuide::sample).toList();
                if(samples.stream().anyMatch(i->i.isEmpty() || i.hasCraftingRemainingItem())
                    || !BenchPlan.price(raw.getIngredients(),samples,ItemStack::getCount,Ingredient::test).ready())return false;
                var honey=ForgeRegistries.FLUIDS.getValue(ResourceLocation.parse(HONEY_FLUID));
                if(honey==null || r.getFluidIngredients().size()!=(j.milk>0?2:1))return false;
                boolean seenHoney=false,seenMilk=false;
                for(var f:r.getFluidIngredients()){
                    var json=f.serialize();
                    if(!seenHoney && f.getRequiredAmount()==250 && FieldRation.Base.matchesFluid(json,250,"#forge:honey")
                            && f.test(new FluidStack(honey,250)))seenHoney=true;
                    else if(!seenMilk && j.milk>0 && !milk.isEmpty() && f.getRequiredAmount()==j.milk
                        && FieldRation.Base.matchesFluid(json,j.milk,"#forge:milk") && f.test(new FluidStack(milk,j.milk)))seenMilk=true;
                    else return false;
                }
                if(!seenHoney || (j.milk>0)!=seenMilk)return false;
                var out=r.getRollableResults();
                if(j==Job.CHOCOLATE)return out.isEmpty() && r.getFluidResults().size()==1 &&
                    liquid(r.getFluidResults().get(0),j.output,j.amount);
                return r.getFluidResults().isEmpty() && out.size()==1 && out.get(0).getChance()==1
                    && one(out.get(0).getStack(),sample(j.output),j.amount);
            }catch(RuntimeException|LinkageError unavailable){return false;}
        }
    }
    private static final class Engineering {
        static void show(ServerPlayer p,int spare){
            try{
                var feed=sample(HONEY);
                var r=blusunrize.immersiveengineering.api.crafting.FermenterRecipe.findRecipe(p.level(),feed);
                if(r==null || r.getClass()!=blusunrize.immersiveengineering.api.crafting.FermenterRecipe.class
                    || r.input.getCount()!=1 || !r.input.test(feed) || !liquid(r.fluidOutput,"immersiveengineering:ethanol",250)
                    || !one(r.itemOutput.get(),sample(EMPTY),1) || r.getTotalProcessEnergy()<=0 || r.getTotalProcessTime()<=0)return;
                long power=LineCost.draw(spare,r.getTotalProcessEnergy(),r.getTotalProcessTime());
                p.sendSystemMessage(Component.literal("工程发酵 · 另用 "+spare+" 瓶可得乙醇 "+spare*250+
                    " mB，完成后收回 "+spare+" 个空瓶。仅发酵约 "+power+" FE。"));
            }catch(RuntimeException|LinkageError unavailable){ /* No quote. */ }
        }
    }
}
