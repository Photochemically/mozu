package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;

/** Compare one listing with the same output count at a crafting table, never with a single run. */
final class OrderBench {
    private OrderBench(){}
    static final String KINETICS="create:crafting/kinetics/";
    static String recipe(String id){
        return switch(id){
            case "create:gearbox","create:item_vault","create:mechanical_crafter","create:wrench",
                 "create:mechanical_mixer","create:mechanical_arm","create:goggles","create:belt_connector",
                 "create:super_glue","create:cogwheel" -> KINETICS+id.substring(7);
            case "create:brass_funnel" -> "create:crafting/logistics/brass_funnel";
            case "create:copper_backtank" -> "create:crafting/appliances/copper_backtank";
            case "immersiveengineering:earmuffs" -> "immersiveengineering:crafting/earmuffs";
            default -> null;
        };
    }
    static int batches(int offer,int yield,int cells){
        if(yield<=0 || offer<=0 || offer>64 || cells<1 || cells>9 || offer%yield!=0)return 0;
        int repeat=offer/yield;
        return repeat*cells<=24?repeat:0;
    }
    record Material(Component name,int units){}
    record Snapshot(int runs,List<Material> ingredients){
        Component inputs(int orders){
            var text=Component.literal("同量自制 "+runs*orders+" 批");
            for(var entry:ingredients)text.append("  ").append(entry.name()).append(" ×"+entry.units()*orders);
            return text;
        }
    }
    record Cost(Snapshot snapshot,List<Ingredient> grid){}
    private static Cost read(ServerPlayer player,Catalog.Bundle product){
        String path=recipe(product.item());
        if(path==null)return null;
        var recipe=player.server.getRecipeManager().byKey(ResourceLocation.parse(path)).orElse(null);
        if(recipe==null || recipe.getClass()!=(product.item().equals(WheelOrder.SMALL)?ShapelessRecipe.class:ShapedRecipe.class))return null;
        var result=recipe.getResultItem(player.server.registryAccess());
        if(result.isEmpty() || !ItemStack.isSameItemSameTags(result,Exchange.stack(product)))return null;
        var cells=recipe.getIngredients().stream().filter(cell->!cell.isEmpty()).toList();
        int count=batches(product.count(),result.getCount(),cells.size());
        if(count==0)return null;
        for(var cell:cells){
            var choices=cell.getItems();
            if(choices.length==0)return null;
            for(var item:choices)if(item.isEmpty() || item.hasCraftingRemainingItem())return null;
        }
        var grid=new ArrayList<Ingredient>();
        for(int i=0;i<count;i++)grid.addAll(cells);
        var groups=new LinkedHashMap<com.google.gson.JsonElement,List<Ingredient>>();
        for(var entry:grid)groups.computeIfAbsent(entry.toJson(),k->new ArrayList<>()).add(entry);
        var items=groups.values().stream().map(g->new Material(ShelfGuide.label(g.get(0)),g.size())).toList();
        return new Cost(new Snapshot(count,items),List.copyOf(grid));
    }
    static Cost lookup(ServerPlayer player,Catalog.Bundle product){
        try{return read(player,product);}
        catch(RuntimeException | LinkageError unsupported){return null;}
    }
    static Component preview(ServerPlayer player,Catalog.Bundle product){
        var cost=lookup(player,product);
        if(cost==null)return Component.empty();
        var bill=BenchPlan.project(cost.grid(),player.getInventory().items,ItemStack::getCount,Ingredient::test);
        var detail=Component.literal("按一单 "+product.count()+" 件，与委托分别估算。\n").append(cost.snapshot().inputs(1))
            .append("\n").append(ShelfGuide.details("主背包",bill))
            .append("\n只算工作台直接用料，不含上游加工和其他目标的预留。");
        return Component.literal(bill.ready()?" [也能自制]":" [自制缺 "+bill.missing().size()+"]")
            .withStyle(s->s.withColor(bill.ready()?ChatFormatting.GREEN:ChatFormatting.AQUA)
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,detail)));
    }
}
