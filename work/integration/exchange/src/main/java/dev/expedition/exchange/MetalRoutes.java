package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe;
import blusunrize.immersiveengineering.api.crafting.BlastFurnaceRecipe;
import blusunrize.immersiveengineering.api.crafting.MetalPressRecipe;
import net.minecraft.ChatFormatting;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;

import static dev.expedition.exchange.RoutePlan.*;
import static dev.expedition.exchange.WorkshopPrices.IE;

/** Read the current recipe set only on explicit request. Alternatives never draw from each other. */
final class MetalRoutes {
    private final Level level;
    private final ItemStack sample;
    private final RoutePlan plan;
    private final int count;
    private final StringBuilder lines=new StringBuilder();
    private MetalRoutes(Level level,ItemStack sample,RoutePlan plan){
        this.level=level;
        this.sample=sample;
        this.plan=plan;
        count=sample.getCount();
    }
    static Component compare(Level level,ItemStack sample){
        var plan=RoutePlan.of(CareerOrders.id(sample));
        if(plan==null || !WorkshopPrices.plain(sample))return null;
        var routes=new MetalRoutes(level,sample,plan);
        routes.collect();
        if(routes.lines.isEmpty())return null;
        var info=Component.literal("以主手这一叠分别试算"+routes.lines+
            "\n动力按工序计，配方刻不等于实际用时。\n仅列匹配的指定工艺，不含工具、电极和设备成本。");
        return Component.literal("金属加工 · ").append(Component.literal("[比较工艺与用量]")
            .withStyle(s->s.withColor(ChatFormatting.AQUA).withHoverEvent(
                new HoverEvent(HoverEvent.Action.SHOW_TEXT,info))));
    }
    private void line(String name,Run r,String cost){
        lines.append("\n").append(name).append(r.amounts()).append(cost);
    }
    private static ItemStack stack(String id,int count){
        return Exchange.stack(new Catalog.Bundle(id,count));
    }
    private static boolean product(ItemStack out,String id,int n){
        return WorkshopPrices.plain(out) && out.getCount()==n && CareerOrders.id(out).equals(id);
    }
    private void press(String mold,String result,int output,String title){
        var die=stack(IE+"mold_"+mold,1);
        if(die.isEmpty())return;
        int unit=plan.form()==Form.NUGGET?9:1;
        var in=sample.copyWithCount(unit);
        var recipe=MetalPressRecipe.findRecipe(die,in,level);
        if(recipe==null || recipe.getClass()!=MetalPressRecipe.class || recipe.mold!=die.getItem()
                || recipe.input.getCount()!=unit)return;
        var out=recipe.output.get();
        boolean alt=mold.equals("plate") && plan.form()!=Form.SHEET && product(out,plan.sheet(),output)
                || mold.equals("rod") && plan.metal().equals("iron") && product(out,"silentgear:iron_rod",output);
        if(!alt && !product(out,result,output))return;
        if(count<unit){
            lines.append("\n").append(title).append(" · 还差 ").append(unit-count).append(" 粒");
            return;
        }
        var r=run(count,unit,output,recipe.getTotalProcessEnergy(),recipe.getTotalProcessTime());
        line(title,r,r.electric());
    }
    private void manual(String path,String tool,String result,int amount,String name){
        var raw=level.getRecipeManager().byKey(ResourceLocation.parse(IE+"crafting/"+path)).orElse(null);
        if(!(raw instanceof CraftingRecipe recipe) || (tool==null?recipe.getClass()!=ShapedRecipe.class:
                recipe.getClass()!=ShapelessRecipe.class) || !product(recipe.getResultItem(level.registryAccess()),result,amount))return;
        int material=0,tools=0;
        for(var input:recipe.getIngredients()){
            if(input.isEmpty())continue;
            if(input.test(sample))material++;
            else if(tool!=null && input.test(stack(IE+tool,1)))tools++;
            else return;
        }
        if(material!=(tool==null?2:1) || tools!=(tool==null?0:1) || count<material)return;
        line(name,run(count,material,amount,0,0),tool==null?"":" · 需工具");
    }
    private void steel(){
        var blast=BlastFurnaceRecipe.findRecipe(level,sample.copy(),null);
        if(blast!=null && blast.getClass()==BlastFurnaceRecipe.class && blast.input.getCount()==1
                && product(blast.output.get(),IE+"ingot_steel",1) && product(blast.slag.get(),IE+"slag",1))
            line("高炉炼钢",run(count,1,1,0,blast.time)," · 需燃料 / "+(long)count*blast.time+" 配方刻，矿渣 ×"+count
                +IndustrialRoutes.fuels(level,(long)count*blast.time));
        var additives=NonNullList.withSize(4,ItemStack.EMPTY);
        additives.set(0,stack(IE+"dust_coke",1));
        var arc=ArcFurnaceRecipe.findRecipe(level,sample.copy(),additives);
        if(arc==null || arc.getClass()!=ArcFurnaceRecipe.class || arc.input.getCount()!=1
                || arc.additives.length!=1 || arc.additives[0].getCount()!=1 || !arc.secondaryOutputs.isEmpty()
                || arc.getBaseOutputs().size()!=1 || !product(arc.getBaseOutputs().get(0),IE+"ingot_steel",1)
                || !product(arc.slag.get(),IE+"slag",1))return;
        var r=run(count,1,1,arc.getTotalProcessEnergy(),arc.getTotalProcessTime());
        line("电弧炼钢",r,r.electric()+"，需焦煤粉 ×"+count+"，矿渣 ×"+count);
    }
    private void kinetic(){
        String compat="compat/immersiveengineering/";
        String cut="cutting/"+compat+"wire_"+plan.metal();
        if(plan.form()==Form.INGOT){
            String press="pressing/"+(plan.sheet().equals(plan.plate())?compat+"plate_"+plan.metal():plan.metal()+"_ingot");
            if(KineticRoute.duration(level,press,sample,plan.sheet(),1,false)<0)return;
            line("动力压板",run(count,1,1,0,0)," · 需动力辊压机");
            if(plan.wire() && KineticRoute.duration(level,cut,stack(plan.sheet(),1),plan.wires(),2,true)>=0)
                line("动力压板再锯线",run(count,1,2,0,0)," · 辊压与锯切各 "+count+" 次");
        }else if((plan.form()==Form.SHEET || plan.form()==Form.PLATE) && plan.wire()){
            int duration=KineticRoute.duration(level,cut,sample,plan.wires(),2,true);
            if(duration>=0)line("动力锯线",run(count,1,2,0,0)," · 需动力锯，选定线材配方");
        }
    }
    private void collect(){
        boolean raw=plan.form()==Form.INGOT;
        if(raw || plan.form()==Form.NUGGET){
            press("plate",plan.plate(),1,"冲压制板");
            if(plan.wire())press("wire",plan.wires(),2,"冲压拉线");
        }
        if(raw){
            if(plan.rods()){
                press("rod",plan.sticks(),2,"冲压制棒");
                manual("stick_"+plan.metal(),null,plan.sticks(),4,"手工制棒");
            }
            manual("plate_"+plan.metal()+"_hammering","hammer",plan.plate(),1,"工程师锤制板");
            if(plan.metal().equals("iron"))steel();
        }
        if(plan.form()==Form.SHEET)press("plate",plan.plate(),1,"定型为沉浸工程板");
        if((plan.form()==Form.PLATE || plan.form()==Form.SHEET) && plan.wire())
            manual("wire_"+plan.metal(),"wirecutter",plan.wires(),1,"手工剪线");
        if(ModList.get().isLoaded("create")){
            try{ kinetic(); }
            catch(RuntimeException | LinkageError ignored){ /* Keep standalone IE quotes. */ }
        }
    }
}
