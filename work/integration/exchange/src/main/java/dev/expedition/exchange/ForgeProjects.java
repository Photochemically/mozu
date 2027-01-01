package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;
import static dev.expedition.exchange.ForgePlan.*;
import static dev.expedition.exchange.ForgeGuide.*;

/** Only work with live, verified recipe pairs. Empty project and invalid combination are distinct. */
final class ForgeProjects {
    private ForgeProjects(){}
    static final String EYE="enigmaticlegacy:extradimensional_eye";
    private static final String[] EYE_GRID={
        "", "minecraft:phantom_membrane", "",
        CRIMSON, "minecraft:ender_eye", CRIMSON,
        "minecraft:gold_nugget", MECHANISM, "minecraft:gold_nugget"
    };
    record Side(String name,Route route,BenchPlan.Bill<Ingredient> bill,String first,List<Ingredient> grid){}
    static void next(WorkOrder order,Plan plan,Side side){
        if(side.first.isEmpty() || !side.bill.ready())return;
        for(var entry:side.route.shared().entrySet()){
            var use=plan.use().get(entry.getKey());
            if(use==null || use.stock()-use.care()-use.buffer()<entry.getValue())return;
        }
        var inputs=new TreeMap<String,Integer>();
        for(var cell:side.grid)if(!cell.isEmpty()){
            var examples=cell.getItems();
            // A shelf may contain potions or alternative tag stacks. Never substitute the first icon.
            if(examples.length!=1 || examples[0].hasTag()){inputs.clear();break;}
            inputs.merge(CareerOrders.id(examples[0]),1,Integer::sum);
        }
        order.side(side.first,inputs);
    }
    private static boolean exact(Ingredient cell,String key){
        if(key.isEmpty())return cell.isEmpty();
        var item=sample(key);
        return !item.isEmpty() && cell.getItems().length==1 && cell.test(item);
    }
    private static List<Ingredient> eye(ServerPlayer player){
        var current=player.server.getRecipeManager().byKey(ResourceLocation.parse(EYE)).orElse(null);
        if(!(current instanceof ShapedRecipe r) || r.getClass()!=ShapedRecipe.class ||
                r.getWidth()!=3 || r.getHeight()!=3 || r.getIngredients().size()!=9)return null;
        var output=r.getResultItem(player.server.registryAccess());
        if(output.getCount()!=1 || !ItemStack.isSameItemSameTags(output,sample(EYE)))return null;
        for(int i=0;i<9;i++)if(!exact(r.getIngredients().get(i),EYE_GRID[i]))return null;
        return r.getIngredients().stream().filter(c->!c.isEmpty()).toList();
    }
    private static boolean validSight(ShelfGuide.Pair base,ShelfGuide.Pair top){
        if(base==null || top==null || !exact(top.original().get(4),"apotheosis:sightshelf"))return false;
        for(int pos:new int[]{6,8}){
            if(!exact(base.original().get(pos),"minecraft:gold_block")
                    || !exact(top.original().get(pos),"minecraft:emerald_block"))return false;
        }
        return true;
    }
    // Reserve the shared pool before solving the rest. Reject changed tags that span both pools.
    private static Side quote(String name,List<Ingredient> grid,List<ItemStack> other,Map<String,ItemStack> shared,
                              String first,List<Ingredient> firstGrid){
        var counts=new TreeMap<String,Integer>();
        var ordinary=new ArrayList<Ingredient>();
        for(var cell:grid){
            boolean split=false;
            for(var entry:shared.entrySet()){
                if(entry.getValue().isEmpty() || !cell.test(entry.getValue()))continue;
                if(split || cell.getItems().length!=1 || !Set.of(MECHANISM,CRIMSON,TYRIAN).contains(entry.getKey()))return null;
                counts.merge(entry.getKey(),1,Integer::sum);
                split=true;
            }
            if(!split)ordinary.add(cell);
        }
        var bill=BenchPlan.project(ordinary,other,ItemStack::getCount,Ingredient::test);
        return new Side(name,new Route(counts,bill.missing().size()),bill,first,List.copyOf(firstGrid));
    }
    record Options(List<Side> routes,boolean eye,boolean sight){}
    static Options options(ServerPlayer player,boolean withEye,boolean withSight,List<ItemStack> other,
                           Map<String,ItemStack> shared){
        var eye=eye(player);
        var base=ShelfGuide.lookup(player,"sightshelf");
        var top=ShelfGuide.lookup(player,"sightshelf_t2");
        boolean sight=validSight(base,top);
        if((withEye && eye==null) || (withSight && !sight))return null;
        var routes=new ArrayList<Side>();
        var start=withEye?eye:List.<Ingredient>of();
        String prefix=withEye?"超维之眼":"";
        if(!withSight)routes.add(quote(prefix,start,other,shared,withEye?EYE:"",start));
        // If a base shelf is in stock, use exactly one instead of charging its nine ingredients again.
        else{
            if(withEye)prefix+=" ＋ ";
            var existing=base.output();
            boolean haveBase=other.stream().anyMatch(stack->ItemStack.isSameItemSameTags(stack,existing));
            for(boolean upgrade:new boolean[]{false,true}){
                var finalGrid=upgrade?top.industrial():top.original();
                for(boolean first:new boolean[]{false,true}){
                    if(haveBase && first)continue;
                    var all=new ArrayList<>(start);
                    if(haveBase)all.addAll(finalGrid);
                    else all.addAll(BenchPlan.expand(finalGrid,4,first?base.industrial():base.original()));
                    var title=prefix+"精湛视界 · "+(haveBase?"已有前置":first?"工业":"原方")+" → "+(upgrade?"工业":"原方");
                    routes.add(quote(title,all,other,shared,
                            withEye?EYE:haveBase?"apotheosis:sightshelf_t2":"apotheosis:sightshelf",
                            withEye?eye:haveBase?finalGrid:first?base.industrial():base.original()));
                }
            }
        }
        if(routes.contains(null))return null;
        return new Options(List.copyOf(routes),eye!=null,sight);
    }
}
