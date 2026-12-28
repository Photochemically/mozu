package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe;
import blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Probe an exact deeply discounted sale once on open. Ignore unknown recipes and mixed outputs. */
final class ArcResale {
    private ArcResale(){}
    static int minimum(Level level,ItemStack result,String metal,int base){
        // Check the empty bucket or the ordinary tool after removing enchantments, without touching the offer.
        var sample=result.is(net.minecraft.world.item.Items.COD_BUCKET)
                ? new ItemStack(net.minecraft.world.item.Items.BUCKET)
                : result.isEnchanted()?new ItemStack(result.getItem()):result.copy();
        var empty=NonNullList.withSize(4,ItemStack.EMPTY);
        var recipe=ArcFurnaceRecipe.findRecipe(level,sample,empty);
        if(recipe==null || recipe.getClass()!=ArcRecyclingRecipe.class || recipe.input.getCount()!=1)return 0;
        String id=CareerOrders.id(sample);
        if(!recipe.getId().toString().equals(ArcRates.PREFIX+id.substring(id.indexOf(':')+1)))return 0;
        int grains=0;
        for(var stack:recipe.generateActualOutput(sample,empty,0L)){
            if(stack.isEmpty())continue;
            if(!WorkshopPrices.plain(stack) || stack.getCount()>64)return 0;
            int unit=GearBill.units(metal,CareerOrders.id(stack));
            if(unit==0)return 0;
            grains+=stack.getCount()*unit;
        }
        return MarketLimits.resaleFloor(grains,base);
    }
}
