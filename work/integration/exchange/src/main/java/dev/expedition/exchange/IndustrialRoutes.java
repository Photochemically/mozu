package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.BlastFurnaceFuel;
import blusunrize.immersiveengineering.api.crafting.BlastFurnaceRecipe;
import blusunrize.immersiveengineering.api.crafting.CokeOvenRecipe;
import blusunrize.immersiveengineering.api.crafting.CrusherRecipe;
import blusunrize.immersiveengineering.api.crafting.SawmillRecipe;
import blusunrize.immersiveengineering.common.config.IEServerConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import static dev.expedition.exchange.WorkshopPrices.IE;

/** Optional IE lookups, only on explicit inspection. No sampling, inventory changes or tick hooks. */
final class IndustrialRoutes {
    private final Level level;
    private final MutableComponent lines=Component.literal("各路线分别用主手这一叠，按配方用量计算。");
    private int count;
    private IndustrialRoutes(Level level){this.level=level;}

    static Component tool(ItemStack held) {
        String id = CareerOrders.id(held);
        boolean electrode = id.equals(IE+"graphite_electrode");
        if (!electrode && !id.equals(IE+"sawblade")) return null;
        int max = held.getMaxDamage(), used = held.getDamageValue();
        if (max <= 0 || used < 0 || used >= max) return Component.literal("工具耐久异常，请先更换。");
        if (held.isEnchanted() || (held.getTag()!=null && held.getTag().getBoolean("Unbreakable")))
            return Component.literal("特殊工具 · 耐久受强化影响，请按实际磨损判断。");
        int remaining = max - used;
        var text = Component.literal("剩余耐久 "+remaining+" / "+max+" · ");
        if (electrode)
            return text.append("本根可工作 "+remaining+" 刻。三根同时磨损，以最短的一根为准。");
        int wear = IEServerConfig.MACHINES.sawmill_bladeDamage.get();
        return text.append("按每次 "+wear+" 点，可再完成 "+LineCost.cuts(remaining,wear)+" 次锯切。");
    }

    private void oil(LineCost.Oven batch) {
        lines.append("，杂酚油 "+batch.oil()+" mB");
        if (batch.minimumDrain()>0)
            lines.append("，空罐连续 "+batch.beforeDrain()+" 批后需排油，全程至少排出 "+batch.minimumDrain()+" mB");
    }

    static Component compare(Level level,ItemStack sample,ItemStack offhand){
        if(!WorkshopPrices.plain(sample))return null;
        var routes=new IndustrialRoutes(level);
        routes.coke(sample.copy());
        routes.fuel(sample.copy(),sample.getCount(),"高炉燃料");
        routes.crush(sample.copy());
        routes.saw(sample.copy(),offhand);
        if(routes.count==0)return null;
        return Component.literal("工业供料 · ").append(Component.literal("[查看副产与用量]")
                .withStyle(s->s.withColor(ChatFormatting.AQUA)
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,routes.lines))));
    }

    private static ItemStack one(String id){
        return Exchange.stack(new Catalog.Bundle(id,1));
    }
    private static boolean exact(ItemStack stack,String id){
        return WorkshopPrices.plain(stack) && stack.getCount()==1 && CareerOrders.id(stack).equals(id);
    }
    private void line(String title){
        lines.append("\n"+title+" · ");
        count++;
    }
    private void item(ItemStack out,long n){
        lines.append(out.getItem().getDescription()).append(" ×"+n);
    }

    // Compare whole fuel units, never distribute a fraction of a coke block to another machine.
    static String fuels(Level level,long heat){
        var result=new StringBuilder();
        for(String id:java.util.List.of(IE+"coal_coke",IE+"coke","minecraft:charcoal")){
            var sample=one(id);
            if(sample.isEmpty())continue;
            int burn=BlastFurnaceFuel.getBlastFuelTime(level,sample);
            if(burn<=0)continue;
            var need=SupplyPlan.need(heat,burn);
            if(!result.isEmpty())result.append(" 或 ");
            String name=id.equals(IE+"coke")?"焦煤块":id.equals(IE+"coal_coke")?"焦煤":"木炭";
            result.append(name).append(" ×").append(need.pieces());
            if(need.spareHeat()>0)result.append("（余热 ").append(need.spareHeat()).append(" 刻）");
        }
        return result.isEmpty()?"":"\n  冷炉连续供料需 "+result+"，空烧会消耗余热。";
    }

    private void fuel(ItemStack sample,long n,String label){
        int burn=BlastFurnaceFuel.getBlastFuelTime(level,sample);
        if(burn<=0)return;
        var r=BlastFurnaceRecipe.findRecipe(level,one("minecraft:iron_ingot"),null);
        if(r==null || r.getClass()!=BlastFurnaceRecipe.class || r.input.getCount()!=1 || r.time<=0
                || !exact(r.output.get(),IE+"ingot_steel") || !exact(r.slag.get(),IE+"slag"))return;
        var cap=SupplyPlan.smelt(n,burn,r.time);
        line(label);
        lines.append("连续供铁最多炼 "+cap.runs()+" 锭钢，需等量铁锭，产等量矿渣。");
        if(cap.heatLeft()>0)lines.append("余热 "+cap.heatLeft()+" 刻。");
        lines.append("断料或堵塞会空烧。");
    }

    private void coke(ItemStack sample){
        var r=CokeOvenRecipe.findRecipe(level,sample);
        if(r==null || r.getClass()!=CokeOvenRecipe.class || r.input.getCount()!=1
                || r.time<=0 || r.creosoteOutput<0 || !WorkshopPrices.plain(r.output.get()))return;
        int runs=sample.getCount();
        var out=r.output.get();
        long produced=(long)out.getCount()*runs;
        line("焦炉");
        item(out,produced);
        oil(LineCost.oven(LineCost.TANK,0,0,runs,r.creosoteOutput));
        lines.append("，"+(long)runs*r.time+" 配方刻。");
        fuel(out.copy(),produced,"若全部烧掉");
        coalBlocks(sample,r);
    }

    private void coalBlocks(ItemStack sample,CokeOvenRecipe loose){
        if(sample.getCount()<9 || !CareerOrders.id(sample).equals("minecraft:coal")
                || !exact(loose.output.get(),IE+"coal_coke"))return;
        var craft=level.getRecipeManager().byKey(ResourceLocation.parse("minecraft:coal_block")).orElse(null);
        if(craft==null || craft.getClass()!=ShapedRecipe.class || craft.getIngredients().size()!=9
                || !craft.getIngredients().stream().allMatch(i->i.test(sample))
                || !exact(craft.getResultItem(level.registryAccess()),"minecraft:coal_block"))return;
        var block=CokeOvenRecipe.findRecipe(level,one("minecraft:coal_block"));
        if(block==null || block.getClass()!=CokeOvenRecipe.class || block.input.getCount()!=1
                || block.time<=0 || block.creosoteOutput<0 || !exact(block.output.get(),IE+"coke"))return;
        int blocks=sample.getCount()/9,rest=sample.getCount()%9;
        var batch=LineCost.oven(LineCost.TANK,blocks,block.creosoteOutput,rest,loose.creosoteOutput);
        line("改为先压块，余煤散炼");
        lines.append("焦煤块 ×"+blocks+(rest==0?"":"、焦煤 ×"+rest));
        oil(batch);
        lines.append("，"+((long)blocks*block.time+(long)rest*loose.time)+" 配方刻");
    }

    private void crusherBatch(CrusherRecipe r,int runs,String title){
        line(title);
        var product=r.output.get();
        item(product,(long)product.getCount()*runs);
        lines.append("，"+LineCost.draw(runs,r.getTotalProcessEnergy(),r.getTotalProcessTime())+" FE");
        for(var secondary:r.secondaryOutputs){
            var out=secondary.stack().get();
            if(out.isEmpty() || secondary.chance()<=0)continue;
            lines.append("\n  副产 ").append(out.getItem().getDescription())
                .append(SupplyPlan.secondary(out.getCount(),runs,secondary.chance()));
        }
    }
    private static boolean ordinary(CrusherRecipe r){
        return r!=null && r.getClass()==CrusherRecipe.class && WorkshopPrices.plain(r.output.get())
                && r.secondaryOutputs.size()<=8 && r.getTotalProcessEnergy()>=0;
    }
    private void crush(ItemStack sample){
        var first=CrusherRecipe.findRecipe(level,sample);
        if(!ordinary(first))return;
        crusherBatch(first,sample.getCount(),"粉碎机");
        if(!CareerOrders.id(sample).equals(IE+"slag") || !exact(first.output.get(),IE+"slag_gravel"))return;
        var next=CrusherRecipe.findRecipe(level,first.output.get().copy());
        if(ordinary(next))crusherBatch(next,sample.getCount(),"将以上沙砾全部再磨，另计");
    }
    private void saw(ItemStack sample,ItemStack offhand){
        var r=SawmillRecipe.findRecipe(level,sample);
        if(r==null || r.getClass()!=SawmillRecipe.class || !WorkshopPrices.plain(r.output.get())
                || r.secondaryOutputs.size()+r.secondaryStripping.size()>8)return;
        int runs=sample.getCount();
        line("锯木机全程装锯片");
        item(r.output.get(),(long)runs*r.output.get().getCount());
        long energy=SupplyPlan.sawEnergy(runs,r.getTotalProcessEnergy(),r.getTotalProcessTime());
        int wear=IEServerConfig.MACHINES.sawmill_bladeDamage.get();
        lines.append("，"+energy+" FE，锯片基础损耗 "+(long)runs*wear);
        if(!offhand.isEmpty() && CareerOrders.id(offhand).equals(IE+"sawblade")
                && !offhand.isEnchanted() && (offhand.getTag()==null || !offhand.getTag().getBoolean("Unbreakable"))){
            int full=offhand.getMaxDamage(), left=full-offhand.getDamageValue();
            if(full>0 && left>=0 && left<=full){
                long needed=LineCost.replacements(runs,left,full,wear);
                lines.append("，副手锯片可切 "+LineCost.cuts(left,wear)+" 次");
                if(needed>0)lines.append("，另备满耐久锯片 ×"+needed);
            }
        }
        for(var stage:java.util.List.of(r.secondaryStripping,r.secondaryOutputs)){
            for(var entry:stage){
                var out=entry.get();
                if(out.isEmpty())continue;
                lines.append(stage==r.secondaryStripping?"，去皮副产 ":"，锯切副产 ");
                item(out,(long)runs*out.getCount());
            }
        }
        if(r.secondaryStripping.isEmpty() && r.secondaryOutputs.isEmpty())lines.append("，无副产物");
    }
}
