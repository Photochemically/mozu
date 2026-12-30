package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;

/** Use the loaded recipe, never a hand-written substitute or an unregistered factory.
 * Three independent grids: matching, crafting and remaining-item hooks may all touch the input. */
final class PartRecipe {
    static final String ID="silentgear:swap_gear_part";
    static final String TYPE="net.silentchaos512.gear.crafting.recipe.GearPartSwapRecipe";
    private PartRecipe(){}
    record Result(ItemStack product,SilentParts.View view,List<ItemStack> returns,Map<Integer,ItemStack> leftover){}
    static boolean nativeType(String id,String type){return ID.equals(id) && TYPE.equals(type);}
    private static boolean supported(Recipe<?> recipe){
        return nativeType(recipe.getId().toString(),recipe.getClass().getName()) && recipe instanceof CraftingRecipe;
    }
    static boolean ready(ServerPlayer player){
        return player.serverLevel().getRecipeManager().byKey(ResourceLocation.parse(ID)).filter(PartRecipe::supported).isPresent();
    }
    private static CraftingContainer grid(List<ItemStack> inputs){
        var slots=NonNullList.withSize(9,ItemStack.EMPTY);
        for(int i=0;i<inputs.size();i++)slots.set(i,inputs.get(i).copyWithCount(1));
        var owner=new AbstractContainerMenu(null,-1){
            @Override public boolean stillValid(Player p){return false;}
            @Override public ItemStack quickMoveStack(Player p,int i){return ItemStack.EMPTY;}
        };
        return new TransientCraftingContainer(owner,3,3,slots);
    }

    static Result run(LoadoutScan scan,PartFitPlan plan){
        return run(scan,scan.before.at(net.minecraft.world.entity.EquipmentSlot.MAINHAND),plan);
    }
    static Result run(LoadoutScan scan,ItemStack base,PartFitPlan plan){
        var level=scan.player.serverLevel();
        var frame=scan.before;
        if(base.getCount()!=1 || !RepairWatch.safe(base))return null;
        var inputs=new ArrayList<ItemStack>();
        inputs.add(base);
        var leftover=new HashMap<Integer,ItemStack>();
        for(var pick:plan.inputs()){
            var raw=frame.source(pick.index());
            if(!pick.part().equals(SilentParts.loose(raw)) || raw.getCount()>raw.copy().getMaxStackSize())return null;
            if(inputs.stream().anyMatch(s->s==raw))return null;
            inputs.add(raw);
            leftover.put(pick.index(),raw.getCount()==1?ItemStack.EMPTY:raw.copyWithCount(raw.getCount()-1));
        }
        if(!ready(scan.player))return null;
        var recipe=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,grid(inputs),level).orElse(null);
        if(recipe==null || !supported(recipe))return null;
        var out=recipe.assemble(grid(inputs),level.registryAccess());
        if(out.isEmpty() || out.getCount()!=1 || out.getItem()!=base.getItem() || !RepairWatch.safe(out))return null;
        var product=PartContinuity.check(base.copy(),out);
        var view=SilentParts.inspect(product,true);
        if(view==null || !plan.expected().equals(view.layout()) || !product.getItem().isEnabled(level.enabledFeatures()))return null;
        var remains=recipe.getRemainingItems(grid(inputs));
        if(remains.size()!=9)return null;
        var returns=new ArrayList<ItemStack>();
        for(var item:remains)if(!item.isEmpty()){
            if(!RepairWatch.safe(item) || item.getCount()>item.getMaxStackSize())return null;
            returns.add(item.copy());
        }
        return new Result(product,view,List.copyOf(returns),Map.copyOf(leftover));
    }
}
