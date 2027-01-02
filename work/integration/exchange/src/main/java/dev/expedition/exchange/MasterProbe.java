package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import static dev.expedition.exchange.MasterCraft.*;
import static dev.expedition.exchange.MidGoods.*;

final class MasterProbe {
    private MasterProbe(){}
    static StudyRoute.Budget read(ServerPlayer p,Map<String,Integer> committed,WorkFloor floor,StudyCare care,
                                  Map<SourceBill.Metal,StudyRoute.Ore> ore){
        var blocked=care.exclude(committed);
        var methods=EnumSet.noneOf(MasterCraft.class);
        for(var method:values())if(verified(p,method))methods.add(method);
        var exact=new HashSet<String>();
        var tags=new HashSet<String>();
        for(var method:values()){
            exact.add(method.product);
            for(String cell:method.cells)if(cell.startsWith("#"))tags.add(cell);else exact.add(cell);
        }
        var alloys=new HashMap<String,String>();
        for(var step:ForgeSupply.STEPS){
            if(!MasterGoods.GOALS.get("alloy").contains(step.product()))continue;
            exact.add(step.product());
            step.feeds().forEach(f->exact.add(f.id()));
            var machines=ForgeMachines.options(p.level(),step);
            if(!machines.isEmpty())alloys.put(step.product(),String.join("或",machines.stream().map(ForgeSupply.Machine::label).toList()));
        }
        var held=new HashMap<String,Integer>();
        var urgent=new HashMap<String,Integer>();
        var routine=new HashMap<String,Integer>();
        var categories=new HashMap<String,String>();
        var devices=floor.equipment();
        for(var s:p.getInventory().items){
            if(!WorkshopPrices.plain(s) || s.getCount()>s.getMaxStackSize())continue;
            String id=CareerOrders.id(s);
            if(!ItemStack.isSameItemSameTags(s,ForgeGuide.sample(id)))continue;
            String found=exact.contains(id)?id:null;
            if(found==null)for(String key:tags)if(s.is(TagKey.create(Registries.ITEM,ResourceLocation.parse(key.substring(1))))){
                if(found!=null){found=null;break;}
                found=key;
            }
            if(found==null)continue;
            categories.put(id,found);
            int count=MasterPlan.remaining(blocked,id,s.getCount());
            if(count>0)held.merge(found,count,Integer::sum);
        }
        // An iron ingot can pay for a repair OR join a recipe tag, never both.
        categories.forEach((id,key)->{
            int n=care.urgent().getOrDefault(id,0);
            if(n>0)urgent.merge(key,n,Integer::sum);
            int optional=care.routine().getOrDefault(id,0);
            if(optional>0)routine.merge(key,optional,Integer::sum);
        });
        boolean protect=false;
        if(MidDesk.available(p)){
            var base=MidDesk.pending(p,MidPlan.Way.BASE);
            if(base==null)throw new IllegalArgumentException("Changed workshop criteria");
            protect=!base.isEmpty();
        }
        var stock=new MasterPlan.Stock(held,methods,devices,alloys,protect,care.urgent().keySet());
        return new StudyRoute.Budget(stock,floor,ore,urgent,routine,care.limited());
    }
    static boolean sheetReady(ServerPlayer p,Map<String,Integer> committed){
        if(!verified(p,STURDY))return false;
        var blocked=new HashMap<>(committed);
        var powder=TagKey.create(Registries.ITEM,ResourceLocation.parse(MasterGoods.POWDER.substring(1)));
        for(var s:p.getInventory().items){
            if(!WorkshopPrices.plain(s) || s.getCount()>s.getMaxStackSize() || !s.is(powder))continue;
            String id=CareerOrders.id(s);
            if(ItemStack.isSameItemSameTags(s,ForgeGuide.sample(id))
                    && MasterPlan.remaining(blocked,id,s.getCount())>0)return true;
        }
        return false;
    }
    private static boolean product(ItemStack s,String id,int n){
        return !s.isEmpty() && s.getCount()==n && ItemStack.isSameItemSameTags(s,ForgeGuide.sample(id));
    }
    static boolean verified(ServerPlayer p,MasterCraft m){
        try{
            if(m==WEAVE_BASE||m==COMPACT_BASE)return MidProbe.valid(p,m==WEAVE_BASE?MidRecipe.FABRIC:MidRecipe.PRESS);
            var r=p.server.getRecipeManager().byKey(ResourceLocation.parse(m.id)).orElse(null);
            if(r==null)return false;
            if(m==STURDY)return Create.sheet(r);
            if(r.getIngredients().size()!=m.cells.size())return false;
            for(int i=0;i<m.cells.size();i++)if(!MidProbe.matches(r.getIngredients().get(i),m.cells.get(i)))return false;
            if(m.station.equals(LOOM)){
                if(!r.getClass().getName().equals("org.dimdev.dimdoors.recipe.ShapedTesselatingRecipe")
                        || !ResourceLocation.parse("dimdoors:shaped_tesselating").equals(
                            BuiltInRegistries.RECIPE_SERIALIZER.getKey(r.getSerializer())))return false;
            }else if(m.station.equals(BENCH)){
                if(!(r instanceof ShapedRecipe s) || r.getClass()!=ShapedRecipe.class || s.getWidth()!=3 || s.getHeight()!=3)return false;
            }else if(!Create.valid(r,m))return false;
            return product(r.getResultItem(p.server.registryAccess()),m.product,m.units);
        }catch(RuntimeException|LinkageError unsupported){return false;}
    }
    private static final class Create {
        static boolean valid(Recipe<?> r,MasterCraft m){
            if(m.station.equals(CRAFTER))
                return r instanceof com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe s
                        && s.getWidth()==3 && s.getHeight()==3
                        && s.getClass()==com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe.class;
            if(r.getClass()!=(m==PRESS?com.simibubi.create.content.kinetics.press.PressingRecipe.class:
                    com.simibubi.create.content.kinetics.mixer.MixingRecipe.class))return false;
            var recipe=(com.simibubi.create.content.processing.recipe.ProcessingRecipe<?>)r;
            var out=recipe.getRollableResults();
            return recipe.getFluidIngredients().isEmpty() && recipe.getFluidResults().isEmpty()
                    && recipe.getRequiredHeat().name().equals(m==PRESS?"NONE":m==INFUSE?"SUPERHEATED":"HEATED")
                    && out.size()==1 && out.get(0).getChance()==1 && product(out.get(0).getStack(),m.product,m.units);
        }
        static boolean sheet(Recipe<?> raw){
            String blank="create:unprocessed_obsidian_sheet";
            if(!(raw instanceof com.simibubi.create.content.processing.sequenced.SequencedAssemblyRecipe r)
                    || r.getClass()!=com.simibubi.create.content.processing.sequenced.SequencedAssemblyRecipe.class
                    || r.getLoops()!=1 || r.getSequence().size()!=3 || r.resultPool.size()!=1
                    || !(r.resultPool.get(0).getChance()>0) || !Float.isFinite(r.resultPool.get(0).getChance())
                    || !product(r.resultPool.get(0).getStack(),MasterGoods.SHEET,1)
                    || !product(r.getTransitionalItem(),blank,1) || !MidProbe.matches(r.getIngredient(),MasterGoods.POWDER))return false;
            for(int i=0;i<3;i++){
                var step=r.getSequence().get(i).getRecipe();
                if(step.getClass()!=(i==0?com.simibubi.create.content.fluids.transfer.FillingRecipe.class:
                        com.simibubi.create.content.kinetics.press.PressingRecipe.class)
                        || step.getIngredients().size()!=1 || !MidProbe.matches(step.getIngredients().get(0),blank)
                        || !step.getFluidResults().isEmpty() || step.getFluidIngredients().size()!=(i==0?1:0)
                        || step.getRollableResults().size()!=1 || step.getRollableResults().get(0).getChance()!=1
                        || !product(step.getRollableResults().get(0).getStack(),blank,1))return false;
                if(i==0){
                    var lava=step.getFluidIngredients().get(0);
                    if(lava.getRequiredAmount()!=500 || lava.getMatchingFluidStacks().isEmpty()
                            || !FieldRation.Base.matchesFluid(lava.serialize(),500,"minecraft:lava"))return false;
                }
            }
            return true;
        }
    }
}
