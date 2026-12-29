package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe;
import blusunrize.immersiveengineering.common.config.IEServerConfig;
import blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe;
import java.util.*;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/** No inventory writes. Each hotbar slot is an independent lot, so damage and tags never bleed across lots. */
final class ArcOrders {
    private ArcOrders(){}
    static int quote(ServerPlayer p,int lanes,int budget){
        var lots=new ArrayList<ArcSchedule.Lot>();
        Map<String,ItemStack> examples=new TreeMap<>();
        var details=new ArrayList<String>();
        int skipped=0;
        for(int i=0;i<9;i++){
            var stack=p.getInventory().items.get(i).copy();
            if(stack.isEmpty())continue;
            if(stack.getCount()>Math.min(64,stack.getMaxStackSize()) || EnhancementSafety.protectedInput(stack)){
                skipped++;continue;
            }
            var empty=NonNullList.withSize(4,ItemStack.EMPTY);
            var recipe=ArcFurnaceRecipe.findRecipe(p.level(),stack.copy(),empty);
            if(recipe==null || recipe.getClass()!=ArcRecyclingRecipe.class || recipe.getMultipleProcessTicks()!=0){
                skipped++;continue;
            }
            int unit=recipe.input.getCount();
            if(unit<1 || stack.getCount()<unit ||
                ArcFurnaceRecipe.findRecipe(p.level(),stack.copyWithCount(unit),empty)!=recipe){
                skipped++;continue;
            }
            var products=new ArrayList<ArcSchedule.Product>();
            var preview=recipe.generateActualOutput(stack.copyWithCount(unit),empty,0);
            if(!ArcReceipt.possible(preview)){
                p.sendSystemMessage(Component.literal("第 "+(i+1)+" 格回收无产物或整批装不进六槽，请保留原料。"));
                skipped++;continue;
            }
            for(var output:preview){
                if(output.isEmpty())continue;
                if(output.hasTag()){products.clear();break;}
                var key=Objects.requireNonNull(ForgeRegistries.ITEMS.getKey(output.getItem())).toString();
                examples.put(key,output);
                products.add(new ArcSchedule.Product(key,output.getCount(),output.getMaxStackSize()));
            }
            if(products.isEmpty()){skipped++;continue;}
            int ticks=recipe.getTotalProcessTime();
            if(ticks<=0 || recipe.getTotalProcessEnergy()<ticks){skipped++;continue;}
            int perTick=recipe.getTotalProcessEnergy()/ticks;
            if(perTick>budget)return Exchange.fail(p,"快捷栏第 "+(i+1)+" 格单批需要 "+perTick+" FE/刻，超出供电上限。");
            var lot=new ArcSchedule.Lot(stack.getCount()/unit,ticks,perTick,products);
            lots.add(lot);
            details.add((i+1)+" 格 ×"+lot.runs()+" 批，余 "+stack.getCount()%unit);
        }
        if(lots.isEmpty())return Exchange.fail(p,"快捷栏里没有可整批回收且有确定产物的普通原料。可用 /mozu yield 查主手。");
        var bill=ArcSchedule.plan(lots,lanes,budget);
        int life=IEServerConfig.MACHINES.arcfurnace_electrodeDamage.get();
        if(life<1)throw new IllegalArgumentException("electrode config");
        p.sendSystemMessage(Component.literal("快捷栏动态回收试算 · "+String.join(" · ",details)+"。未计 "+skipped+" 格，不消耗物品。"));
        var result=Component.literal("按各件耐久和配方取整");
        bill.totals().forEach((key,count)->result.append(" ").append(examples.get(key).getItem().getDescription()).append(" ×"+count));
        p.sendSystemMessage(result);
        p.sendSystemMessage(Component.literal("按栏位顺序分投 "+lanes+" 槽 · "+bill.runs()+" 批，"+bill.ticks()+
            " 工作刻，峰值 "+bill.peak()+" FE/刻，共 "+bill.work()+" FE。满耐久电极 "+LineCost.ceil(bill.ticks(),life)+
            " 组。空炉起步，中途清空输出 "+bill.unloads()+" 次，不含排队等待。"));
        return 1;
    }
}
