package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.ForgeGuide.sample;
import static dev.expedition.exchange.PrecisionPlan.*;
import static dev.expedition.exchange.WheelOrder.*;

/** Read active server recipes only. Do not advance a sequence, invoke a roll or synthesize a trade. */
final class PrecisionRecipes {
    private PrecisionRecipes(){}
    static final String SHAFT="create:shaft", ARM="create:mechanical_arm";
    private static final String INCOMPLETE="create:incomplete_precision_mechanism";
    record Line(Odds odds,Ingredient plate,Ingredient nugget,Ingredient boards){}
    private static Recipe<?> recipe(Level level,String id){
        return level.getRecipeManager().byKey(ResourceLocation.parse("create:"+id)).orElse(null);
    }
    private static boolean output(ItemStack stack,String id,int count){
        return !stack.isEmpty() && stack.getCount()==count && ItemStack.isSameItemSameTags(stack,sample(id));
    }
    private static boolean exact(Ingredient input,String id){
        return input.getItems().length==1 && input.test(sample(id));
    }
    private static boolean tag(Ingredient input,String name){
        var json=input.toJson();
        return json.isJsonObject() && json.getAsJsonObject().has("tag")
            && json.getAsJsonObject().get("tag").getAsString().equals(name) && input.getItems().length>0;
    }
    private static Ingredient planks(Level level,String path,String part,int wood,String product){
        var r=recipe(level,"crafting/kinetics/"+path);
        if(r==null || r.getClass()!=ShapelessRecipe.class || r.getIngredients().size()!=wood+1
                || !output(r.getResultItem(level.registryAccess()),product,1))return null;
        int count=0;
        Ingredient planks=null;
        for(var cell:r.getIngredients()){
            if(tag(cell,"minecraft:planks"))planks=cell;
            else if(exact(cell,part))count++;
            else return null;
        }
        return count==1?planks:null;
    }
    private static Ingredient wheelInputs(Level level){
        var r=recipe(level,"crafting/kinetics/shaft");
        if(!(r instanceof ShapedRecipe s) || s.getClass()!=ShapedRecipe.class || s.getWidth()!=1 || s.getHeight()!=2
                || s.getIngredients().size()!=2 || !s.getIngredients().stream().allMatch(cell->exact(cell,ALLOY))
                || !output(s.getResultItem(level.registryAccess()),SHAFT,8))return null;
        if(planks(level,"large_cogwheel",SHAFT,2,LARGE)==null ||
                planks(level,"large_cogwheel_from_little",SMALL,1,LARGE)==null)return null;
        return planks(level,"cogwheel",SHAFT,1,SMALL);
    }
    static final String CASING="create:brass_casing";
    static Ingredient arm(Level level){
        var r=recipe(level,"crafting/kinetics/mechanical_arm");
        if(!(r instanceof ShapedRecipe s) || s.getClass()!=ShapedRecipe.class || s.getWidth()!=3 || s.getHeight()!=3
            || !output(s.getResultItem(level.registryAccess()),ARM,1))return null;
        var cells=s.getIngredients();
        if(cells.size()!=9 || !exact(cells.get(2),ALLOY) || !exact(cells.get(6),ForgePlan.MECHANISM)
            || !exact(cells.get(7),CASING))return null;
        for(int i:new int[]{4,5,8})if(!cells.get(i).isEmpty())return null;
        for(int i:new int[]{0,1,3})if(!tag(cells.get(i),"forge:plates/brass"))return null;
        for(var stack:cells.get(0).getItems()){
            // Do not quote changed tags that share a resource with the commissioning or assembly bill.
            if(!Set.of("create:brass_sheet","immersiveengineering:plate_brass").contains(CareerOrders.id(stack)))return null;
        }
        return cells.get(0);
    }
    static Line read(Level level){
        if(!ModList.get().isLoaded("create"))return null;
        try{return Create.read(level);}
        catch(LinkageError | RuntimeException unsupported){return null;}
    }
    private static final class Create {
        static final String CASING="create:brass_casing";
    static Ingredient arm(Level level){
        var r=recipe(level,"crafting/kinetics/mechanical_arm");
        if(!(r instanceof ShapedRecipe s) || s.getClass()!=ShapedRecipe.class || s.getWidth()!=3 || s.getHeight()!=3
            || !output(s.getResultItem(level.registryAccess()),ARM,1))return null;
        var cells=s.getIngredients();
        if(cells.size()!=9 || !exact(cells.get(2),ALLOY) || !exact(cells.get(6),ForgePlan.MECHANISM)
            || !exact(cells.get(7),CASING))return null;
        for(int i:new int[]{4,5,8})if(!cells.get(i).isEmpty())return null;
        for(int i:new int[]{0,1,3})if(!tag(cells.get(i),"forge:plates/brass"))return null;
        for(var stack:cells.get(0).getItems()){
            // Do not quote changed tags that share a resource with the commissioning or assembly bill.
            if(!Set.of("create:brass_sheet","immersiveengineering:plate_brass").contains(CareerOrders.id(stack)))return null;
        }
        return cells.get(0);
    }
    static Line read(Level level){
            var raw=recipe(level,"sequenced_assembly/precision_mechanism");
            if(!(raw instanceof com.simibubi.create.content.processing.sequenced.SequencedAssemblyRecipe r)
                || r.getClass()!=com.simibubi.create.content.processing.sequenced.SequencedAssemblyRecipe.class
                || r.getLoops()!=LOOPS || r.getSequence().size()!=TOOLS || r.resultPool.size()>64
                || !output(r.getTransitionalItem(),INCOMPLETE,1) || !tag(r.getIngredient(),"forge:plates/gold"))return null;
            Ingredient nugget=null;
            for(int i=0;i<TOOLS;i++){
                var step=r.getSequence().get(i).getRecipe();
                if(!(step instanceof com.simibubi.create.content.kinetics.deployer.DeployerApplicationRecipe d)
                    || d.getClass()!=com.simibubi.create.content.kinetics.deployer.DeployerApplicationRecipe.class
                    || d.shouldKeepHeldItem() || d.getIngredients().size()!=2 || !d.getFluidIngredients().isEmpty()
                    || !d.getFluidResults().isEmpty() || !exact(d.getProcessedItem(),INCOMPLETE)
                    || d.getRollableResults().size()!=1)return null;
                var item=d.getRollableResults().get(0);
                if(item.getChance()!=1 || !output(item.getStack(),INCOMPLETE,1))return null;
                var tool=d.getRequiredHeldItem();
                if(i<2){
                    if(!exact(tool,i==0?SMALL:LARGE))return null;
                }else{
                    if(!tag(tool,"forge:nuggets/iron"))return null;
                    nugget=tool;
                }
            }
            var rows=new ArrayList<Roll>();
            float sum=0;
            for(var out:r.resultPool){
                var stack=out.getStack();
                if(!WorkshopPrices.plain(stack))return null;
                sum+=out.getChance();
                rows.add(new Roll(CareerOrders.id(stack),stack.getCount(),out.getChance()));
            }
            if(!Float.isFinite(sum))return null;
            return new Line(odds(rows),r.getIngredient(),nugget,wheelInputs(level));
        }
    }

    /** Disjoint assignments only. Reject tag changes that make one stack satisfy two budgets. */
    static Stock count(Line line,List<ItemStack> available){
        int[] counts=new int[8];
        for(var stack:available){
            if(!WorkshopPrices.plain(stack) || stack.getCount()>stack.getMaxStackSize())continue;
            int slot=switch(CareerOrders.id(stack)){
                case SMALL->1;
                case LARGE->2;
                case SHAFT->4;
                case ALLOY->5;
                case Catalog.CURRENCY->7;
                default->-1;
            };
            if(line.plate().test(stack)){
                if(slot!=-1)return null;
                slot=0;
            }
            if(line.nugget().test(stack)){
                if(slot!=-1)return null;
                slot=3;
            }
            if(line.boards()!=null && line.boards().test(stack)){
                if(slot!=-1)return null;
                slot=6;
            }
            if(slot!=-1)counts[slot]+=stack.getCount();
        }
        return new Stock(counts[0],counts[1],counts[2],counts[3],counts[4],counts[5],counts[6],counts[7]);
    }
}
