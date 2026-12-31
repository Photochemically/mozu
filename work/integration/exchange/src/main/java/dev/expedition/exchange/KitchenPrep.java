package dev.expedition.exchange;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import static dev.expedition.exchange.ForgeGuide.sample;

/** One personal shopping list. Quote only complete first baskets, never credit the resulting emerald. */
final class KitchenPrep {
    private KitchenPrep(){}
    private static String id(String name){return name.contains(":")?name:"minecraft:"+name;}

    enum Route {
        BREAD("bread","bread",1,"手作","wheat","wheat","wheat"),
        POTATO("baked_potato_from_smoking","baked_potato",1,"烟熏","potato"),
        PIE("pumpkin_pie","pumpkin_pie",1,"手作","pumpkin","sugar","egg"),
        BLOCK("dried_kelp","dried_kelp",9,"拆块","dried_kelp_block"),
        KELP("dried_kelp_from_smoking","dried_kelp",1,"烟熏","kelp"),
        COOKIE("cookie","cookie",8,"手作","wheat","cocoa_beans","wheat"),
        DOUGH("expedition:farm_cookie","cookie",8,"加热搅拌","create:dough","create:dough","cocoa_beans");

        final String key,product,method;
        final int count;
        final List<String> bill;
        Route(String key,String product,int count,String method,String... input){
            this.key=id(key);
            this.product=id(product);
            this.count=count;
            this.method=method;
            bill=Arrays.stream(input).map(KitchenPrep::id).toList();
        }

        boolean active(Level level){
            try{
                if(this==DOUGH){
                    var step=new ForgeSupply.Step(product,count,"",key.substring("expedition:".length()),"HEATED",
                        bill.stream().map(x->new ForgeSupply.Feed(x,1)).toList());
                    return !ForgeMachines.options(level,step).isEmpty();
                }
                var r=level.getRecipeManager().byKey(ResourceLocation.parse(key)).orElse(null);
                if(r==null || r.getIngredients().size()!=bill.size())return false;
                var out=r.getResultItem(level.registryAccess());
                if(out.getCount()!=count || !ItemStack.isSameItemSameTags(out,sample(product)))return false;
                var items=bill.stream().map(ForgeGuide::sample).toList();
                if(items.stream().anyMatch(s->s.isEmpty()||s.hasCraftingRemainingItem()))return false;
                if(this==KELP || this==POTATO)
                    return r.getClass()==SmokingRecipe.class && ((SmokingRecipe)r).getCookingTime()>0
                        && r.getIngredients().get(0).test(items.get(0));
                if(this==BLOCK || this==PIE)
                    return r.getClass()==ShapelessRecipe.class &&
                        BenchPlan.price(r.getIngredients(),items,ItemStack::getCount,Ingredient::test).ready();
                if(r.getClass()!=ShapedRecipe.class || ((ShapedRecipe)r).getWidth()!=3)return false;
                for(int i=0;i<items.size();i++)if(!r.getIngredients().get(i).test(items.get(i)))return false;
                return true;
            }catch(RuntimeException|LinkageError unsupported){return false;}
        }
    }
    record Batch(Route route,int runs,int extra){}
    private static int keep(String item){
        return switch(item){
            case "minecraft:potato" -> 4;
            case "minecraft:cocoa_beans","minecraft:kelp" -> 1;
            default -> 0;
        };
    }
    private static boolean cook(String item,int missing,Map<String,Integer> bag,List<Batch> batches,
                                Predicate<Route> active){
        if(missing==0)return true;
        for(var route:Route.values()){
            if(!route.product.equals(item) || !active.test(route))continue;
            int runs=(missing+route.count-1)/route.count;
            for(var input:route.bill)runs=Math.min(runs,bag.get(input)/Collections.frequency(route.bill,input));
            if(runs==0)continue;
            for(var input:route.bill)bag.merge(input,-runs,Integer::sum);
            missing-=route.count*runs;
            batches.add(new Batch(route,runs,Math.max(0,-missing)));
            if(missing<=0)return true;
        }
        return false;
    }
    static Map<TradeDesk.Row,List<Batch>> allocate(List<TradeDesk.Plan> plan,ToIntFunction<String> inventory,
                                                  Predicate<Route> active){
        Map<TradeDesk.Row,List<Batch>> result=new HashMap<>();
        var stock=new HashMap<String,Integer>();
        for(var route:Route.values())for(var input:route.bill)
            stock.computeIfAbsent(input,x->Math.max(0,inventory.applyAsInt(x)-keep(x)));
        for(var line:plan){
            var r=line.row();
            if(!r.buying() || line.batches()!=0)continue;
            var bag=new HashMap<>(stock);
            List<Batch> batches=new ArrayList<>();
            if(!cook(r.first().item(),line.left(),bag,batches,active) ||
               !cook(r.second().item(),line.right(),bag,batches,active))continue;
            stock=bag;
            result.put(r,List.copyOf(batches));
        }
        return Map.copyOf(result);
    }
    static Component detail(List<Batch> batches){
        if(batches==null)return Component.empty();
        var tip=Component.literal("备一单 · 只核对配方和食材，设备与燃料另备");
        for(var b:batches){
            var route=b.route();
            tip.append("\n"+route.method+" "+b.runs()+" 次，需 ");
            boolean first=true;
            for(String raw:new LinkedHashSet<>(route.bill)){
                if(!first)tip.append("、");
                tip.append(Exchange.offerLabel(new Catalog.Bundle(raw,b.runs()*Collections.frequency(route.bill,raw))));
                first=false;
            }
            tip.append(" → ").append(Exchange.offerLabel(new Catalog.Bundle(route.product,route.count*b.runs())));
            if(b.extra()>0)tip.append("，余 "+b.extra());
        }
        return Component.literal(" [可备餐]").withStyle(s->s.withColor(ChatFormatting.AQUA)
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,tip)));
    }
}
