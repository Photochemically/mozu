package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.MetalPressRecipe;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;
import static dev.expedition.exchange.WorkshopPrices.IE;

/** Optional IE adapter, called only for the inspected stack. No rolling, manufacturing or stock writes. */
final class ProductionCost {
    private ProductionCost() {}
    private static ItemStack one(String id){
        return Exchange.stack(new Catalog.Bundle(id,1));
    }
    private static GearBill.Cost press(Level level,String mold,String ingot,String result,int amount){
        var die=one(IE+"mold_"+mold);
        var in=one(ingot);
        if(in.isEmpty() || die.isEmpty())return null;
        var r=MetalPressRecipe.findRecipe(die,in,level);
        if(r==null || r.getClass()!=MetalPressRecipe.class || r.input.getCount()!=1 || r.mold!=die.getItem())return null;
        var stack=r.output.get();
        if(!WorkshopPrices.plain(stack) || stack.getCount()!=amount || !result.equals(CareerOrders.id(stack)))return null;
        return new GearBill.Cost(r.getTotalProcessEnergy(),r.getTotalProcessTime());
    }
    static MutableComponent estimate(ServerPlayer player,ItemStack sample,List<ItemStack> outputs,int energy,int ticks) {
        var bill=GearBill.forItem(CareerOrders.id(sample));
        if(bill==null)return null;
        var level=player.level();
        var source=level.getRecipeManager().byKey(ResourceLocation.parse(bill.recipe())).orElse(null);
        if(!(source instanceof ShapedRecipe recipe) || recipe.getClass()!=ShapedRecipe.class)return null;
        var made=recipe.getResultItem(level.registryAccess());
        if(!made.is(sample.getItem()) || made.getCount()!=1)return null;
        var primary=one(bill.primary());
        if(primary.isEmpty())return null;
        int parts=0,blocks=0,other=0;
        var copperBlock=one("minecraft:copper_block");
        for(var slot:recipe.getIngredients()){
            if(slot.isEmpty())continue;
            if(slot.test(primary))parts++;
            else if(bill.metal().equals("copper") && slot.test(copperBlock))blocks++;
            else other++;
        }
        int used=parts+blocks*9;
        if(parts==0 || used>81 || bill.plates() && other!=0)return null;
        int returned=0;
        for(var stack:outputs)if(!stack.isEmpty()){
            int weight=bill.units(CareerOrders.id(stack));
            if(weight==0 || !WorkshopPrices.plain(stack) || stack.getCount()>64)return null;
            returned+=weight*stack.getCount();
        }
        var info=Component.literal("每件按工作台配方计算\n主材 · ").append(primary.getItem().getDescription()).append(" ×"+parts);
        if(blocks>0)info.append(" + 铜块 ×"+blocks);
        if(other>0)info.append("\n另需 "+other+" 格辅料，未折算价值");
        if(bill.plates()){
            var plates=press(level,"plate",bill.ingot(),bill.primary(),1);
            if(plates==null)return null; // Do not infer a 1:1 plate conversion on modified packs.
            info.append("\n制板 · "+plates.total(parts));
        }
        info.append("\n回炉 · "+new GearBill.Cost(energy,ticks).total(1))
            .append("\n回收 "+returned+" / "+(used*9)+" 粒等值主材");
        var shop=GearBill.tankOrder(Exchange.catalog(),CareerOrders.id(sample));
        if(shop!=null){
            int blocksIn=shop.input().count();
            info.append("\n另选工坊委托 · 原价 "+shop.emeralds()+" 绿宝石 + "+blocksIn+" 铜块")
                .append("\n仅按委托用铜计，返还 "+GearBill.fraction(returned,blocksIn*81)+"，不返绿宝石");
        }
        for(var order:Exchange.catalog().orders()) {
            if(order.mark()==null || !CareerOrders.id(sample).equals(order.result().item())
                    || !order.input().item().equals(bill.ingot()) || ArmorBench.product(order).isEmpty())continue;
            int count=order.input().count();
            info.append("\n大师委托 · ").append(ArmorBench.label(order.mark()))
                .append(" · 原价 "+order.emeralds()+" 绿宝石 + "+count+" 锭")
                .append("\n按委托主材计 "+GearBill.fraction(returned,count*9)+"，不返绿宝石");
        }
        int whole=returned/9;
        if(whole>0 && !bill.metal().equals("steel")){
            var follow=press(level,bill.form(),bill.ingot(),bill.product(),2);
            if(follow!=null){
                info.append("\n若再冲压 · ").append(one(bill.product()).getItem().getDescription())
                    .append(" ×"+(2*whole)+"，余 "+(returned%9)+" 粒")
                    .append("\n再耗 "+follow.total(whole));
                if(bill.metal().equals("iron"))info.append("\n也可手工每两锭制四根铁棒");
            }
        }
        info.append("\n仅计配方用电，不含电极、损耗或并行加速");
        return Component.literal(" [主材回收 "+GearBill.fraction(returned,used*9)+"]")
            .withStyle(s->s.withColor(ChatFormatting.AQUA).withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,info)));
    }
}
