package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import static dev.expedition.exchange.ReturnPlan.*;
import static dev.expedition.exchange.MidGoods.*;

/** Validate only routes with verified primary stock. No rolling output or accepting fluids. */
final class ReturnProbe {
    private ReturnProbe(){}
    static Stock read(ServerPlayer p,HaulPlan haul,boolean receipt,boolean pinned,boolean bad){
        var usable=new HashSet<String>();
        int largest=0;
        for(var s:p.getInventory().items){
            if(s.isEmpty()||!RepairWatch.safe(s)||s.getCount()>64||s.getCount()>s.getMaxStackSize())continue;
            var id=SilentParts.key(s);
            if(id.equals(FABRIC_ID)&&!s.hasTag())largest=Math.max(largest,s.getCount());
            if(receipt)continue;
            if((id.equals(GOGGLES)||id.equals(SHIELD))&&FieldWear.usable(s.copy()))usable.add(id);
            if(id.equals("minecraft:milk_bucket")&&!s.hasTag())usable.add(id);
            var ration=FieldRation.of(id);
            if(ration!=null && Exchange.loaded.rations() && CampMeal.matches(ration,s.copy(),p))usable.add(id);
        }
        return new Stock(haul,receipt,pinned,bad,Exchange.done(p,FieldPath.BASE+"mid_processing"),largest,usable);
    }
    static Result inspect(ServerPlayer p,Stock stock){
        var valid=EnumSet.noneOf(Route.class);
        for(var r:Route.values()){
            if(stock.free(r.item)==0)continue;
            try{
                if(verify(p,r))valid.add(r);
            }catch(RuntimeException|LinkageError unavailable){ /* Fall back to storage advice for this recipe. */ }
        }
        boolean ready=valid.stream().anyMatch(r->stock.batches(r)>0);
        return sort(stock,valid,ready?WorkScan.inspect(p):new WorkFloor(Map.of(),Set.of()));
    }
    private static boolean verify(ServerPlayer p,Route r){
        return switch(r){
            case PILE -> MidProbe.valid(p,MidRecipe.PILE);
            case INGOT -> MidProbe.valid(p,MidRecipe.NUGGETS);
            case BLAST -> MidProbe.valid(p,MidRecipe.SMELT);
            case PRESS -> MidProbe.valid(p,MidRecipe.PRESS);
            case WEAVE -> MidProbe.valid(p,MidRecipe.FABRIC);
            case FABRIC -> {
                if(!MidProbe.valid(p,MidRecipe.CLOTH))yield false;
                var recipe=p.server.getRecipeManager().byKey(ResourceLocation.parse(MidRecipe.CLOTH.id)).orElseThrow();
                yield recipe.getIngredients().get(4).test(ForgeGuide.sample(STICK));
            }
            case COMPACT -> Create.valid(p,r,"dark_metal_pile_compacting",HEAP);
            case BOOK -> Create.valid(p,r,"library_cloth","minecraft:book");
            case IRON,IRON_FAST,COPPER_ORE,COPPER_FAST,GOLD,GOLD_FAST -> cook(p,r);
        };
    }
    private static boolean cook(ServerPlayer p,Route r){
        String metal=r.item.substring("minecraft:raw_".length());
        String ingot="minecraft:"+metal+"_ingot";
        boolean blast=r.tool==WorkFloor.Tool.BLAST;
        var id=ResourceLocation.parse(ingot+"_from_"+(blast?"blasting":"smelting")+"_raw_"+metal);
        var raw=p.server.getRecipeManager().byKey(id).orElse(null);
        if(!(raw instanceof AbstractCookingRecipe recipe)||recipe.getClass()!=(blast?BlastingRecipe.class:SmeltingRecipe.class)
            ||recipe.getCookingTime()<1||recipe.getIngredients().size()!=1
            ||!MidProbe.matches(recipe.getIngredients().get(0),r.item))return false;
        var result=recipe.getResultItem(p.serverLevel().registryAccess());
        return result.getCount()==1&&ItemStack.isSameItemSameTags(result,ForgeGuide.sample(ingot));
    }
    static final class Create {
        static boolean valid(ServerPlayer p,Route r,String key,String product){
            return fixed(p,key,product,r.item,r.cost,r.extra,r.side);
        }
        static boolean fixed(ServerPlayer p,String key,String product,String item,int cost,String other,int side){
            var raw=p.server.getRecipeManager().byKey(ResourceLocation.parse("expedition:"+key)).orElse(null);
            if(!(raw instanceof com.simibubi.create.content.kinetics.mixer.CompactingRecipe recipe)
                || raw.getClass()!=com.simibubi.create.content.kinetics.mixer.CompactingRecipe.class
                || !recipe.getFluidIngredients().isEmpty()||!recipe.getFluidResults().isEmpty()
                || recipe.getRequiredHeat()!=com.simibubi.create.content.processing.recipe.HeatCondition.NONE)return false;
            var inputs=recipe.getIngredients();
            if(inputs.size()!=cost+side)return false;
            int main=0,extra=0;
            for(var in:inputs){
                if(MidProbe.matches(in,item))main++;
                else if(side>0&&MidProbe.matches(in,other))extra++;
                else return false;
            }
            var out=recipe.getRollableResults();
            if(main!=cost||extra!=side||out.size()!=1||Float.compare(out.get(0).getChance(),1f)!=0)return false;
            var stack=out.get(0).getStack();
            return stack.getCount()==1&&ItemStack.isSameItemSameTags(stack,ForgeGuide.sample(product));
        }
    }
}
