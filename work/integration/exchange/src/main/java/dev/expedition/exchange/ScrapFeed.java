package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.MetalPressRecipe;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.WorkshopPrices.IE;

/** Follow only guaranteed loose grains from one machine. Mixed IDs never fill a single press slot. */
final class ScrapFeed {
    private final Map<String,Long> grains=new LinkedHashMap<>();

    void add(ItemStack out,int runs){
        if(runs<=0 || !WorkshopPrices.plain(out))return;
        String id=CareerOrders.id(out);
        var plan=RoutePlan.of(id);
        if(plan!=null && plan.form()==RoutePlan.Form.NUGGET)
            grains.merge(id,(long)out.getCount()*runs,Math::addExact);
    }

    private static void option(MutableComponent lines,String title,long grains,int count,int energy){
        var r=SupplyPlan.press(grains,count,energy);
        lines.append(title+(r.batches()>0?" ×"+r.output():""));
        if(r.batches()>0 && energy>0)lines.append("，另需 "+r.energy()+" FE");
    }

    private static boolean brass(Level level,ItemStack stack){
        var id=ResourceLocation.parse("create:crafting/materials/brass_ingot_from_compacting");
        var recipe=level.getRecipeManager().byKey(id).orElse(null);
        if(recipe==null || recipe.getClass()!=ShapedRecipe.class || recipe.getIngredients().size()!=9
                || !recipe.getIngredients().stream().allMatch(i->i.test(stack)))return false;
        var result=recipe.getResultItem(level.registryAccess());
        return WorkshopPrices.plain(result) && result.getCount()==1 && CareerOrders.id(result).equals("create:brass_ingot");
    }

    // Loaded only with IE. Check the winning recipe for the exact nine-grain input.
    static final class Stamp {
        static boolean add(Level level,ItemStack stack,MutableComponent choices,long qty,boolean wire){
            var plan=RoutePlan.of(CareerOrders.id(stack));
            if(plan==null || wire && !plan.wire())return false;
            var mold=Exchange.stack(new Catalog.Bundle(IE+(wire?"mold_wire":"mold_plate"),1));
            if(mold.isEmpty())return false;
            var recipe=MetalPressRecipe.findRecipe(mold,stack.copyWithCount(9),level);
            if(recipe==null || recipe.getClass()!=MetalPressRecipe.class || recipe.input.getCount()!=9
                    || recipe.mold!=mold.getItem())return false;
            var product=recipe.output.get();
            if(!WorkshopPrices.plain(product) || product.getCount()!=(wire?2:1)
                    || !(wire?CareerOrders.id(product).equals(plan.wires()):
                        CareerOrders.id(product).equals(plan.plate()) || CareerOrders.id(product).equals(plan.sheet())))return false;
            option(choices,wire?"拉线":"压板",qty,product.getCount(),recipe.getTotalProcessEnergy());
            return true;
        }
    }

    void attach(Level level,MutableComponent text){
        if(grains.isEmpty())return;
        try{
            var info=Component.literal("仅用本路线的确定回收量，按物品分叠。");
            int shown=0;
            for(var entry:grains.entrySet()){
                String id=entry.getKey();
                long qty=entry.getValue();
                var stack=Exchange.stack(new Catalog.Bundle(id,1));
                if(stack.isEmpty())continue;
                var choices=Component.empty();
                boolean ingot=id.equals("create:brass_nugget") && brass(level,stack);
                if(ingot)option(choices,"合锭",qty,1,0);
                if(ModList.get().isLoaded("immersiveengineering")){
                    var plate=Component.empty();
                    if(Stamp.add(level,stack,plate,qty,false)){
                        if(ingot)choices.append(" 或 ");
                        choices.append(plate);
                    }
                    var wire=Component.empty();
                    if(Stamp.add(level,stack,wire,qty,true)){
                        if(!choices.getSiblings().isEmpty())choices.append(" 或 ");
                        choices.append(wire);
                    }
                }
                if(choices.getSiblings().isEmpty())continue;
                var r=SupplyPlan.press(qty,1,0);
                info.append("\n").append(stack.getItem().getDescription()).append(" ×"+qty+" · ");
                info.append(choices);
                if(r.loose()>0)info.append((r.batches()>0?"，余 ":"，现有 ")+r.loose()+" 粒，再补 "+r.missing()+" 粒够一批");
                shown++;
            }
            if(shown>0)text.append(Component.literal(" [余料再用]").withStyle(s->s.withColor(ChatFormatting.AQUA)
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,info))));
        }catch(RuntimeException | LinkageError ignored){ /* Never discard the first-stage quote. */ }
    }
}
