package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.DepotRules.MC;

/** Narrow catalogue for reading actual offers. Only the two travelling swaps are new stock. */
final class MarketGoods {
    private MarketGoods(){}
    static final String EM=MC+"emerald",COMB=MC+"honeycomb",EYE=MC+"fermented_spider_eye",FISH=MC+"pufferfish";
    enum Shop {
        FARM("农民","wheat potato carrot beetroot pumpkin melon","bread apple cookie pumpkin_pie golden_carrot glistering_melon_slice"),
        TEMPLE("牧师","rotten_flesh gold_ingot rabbit_foot scute glass_bottle nether_wart","redstone glowstone lapis_lazuli ender_pearl experience_bottle"),
        PIER("渔夫","cod salmon tropical_fish pufferfish","cod_bucket"),
        ROAD("流浪商人","","sugar_cane brown_mushroom red_mushroom glowstone slime_ball gunpowder poppy allium oxeye_daisy dandelion melon_seeds pumpkin_seeds wheat_seeds beetroot_seeds pumpkin sea_pickle kelp oak_sapling dark_oak_sapling tropical_fish_bucket pufferfish_bucket");
        final String title;
        final Set<String> sell,buy;
        Shop(String title,String sell,String buy){this.title=title;this.sell=ids(sell);this.buy=ids(buy);}
        private static Set<String> ids(String names){
            var out=new HashSet<String>();
            if(!names.isBlank())for(var name:names.split(" "))out.add(MC+name);
            return Set.copyOf(out);
        }
    }
    enum Swap {
        COAST(2,COMB,2,FISH,1), FOREST(1,CarePlan.HONEY,1,EYE,2);
        static final int LIMIT=2;
        final int cost,units,yield;
        final String input,output;
        Swap(int cost,String input,int units,String output,int yield){
            this.cost=cost;this.input=input;this.units=units;this.output=output;this.yield=yield;
        }
        static Swap choose(UUID id){return (id.hashCode()&1)==0?COAST:FOREST;}
        static boolean issue(boolean stamped,boolean collision,int size){
            return !stamped && !collision && size>0 && size<64;
        }
        static boolean collision(String a,String b,String product){
            for(var s:values())if(EM.equals(a) && (s.input.equals(b) || s.output.equals(product) && !b.isEmpty()))return true;
            return false;
        }
    }
    static boolean read(JsonElement data){
        var rows=entries(data,"wandering");
        require(rows.size()==Swap.values().length,"Expect both travelling offers");
        var seen=EnumSet.noneOf(Swap.class);
        for(var e:rows){
            var r=e.getAsJsonObject();
            fields(r,"emeralds","input","units","output","count","uses");
            for(var key:List.of("input","output"))require(r.get(key).isJsonPrimitive() && r.getAsJsonPrimitive(key).isString(),"Expected exact item");
            var swap=Arrays.stream(Swap.values()).filter(s->s.input.equals(r.get("input").getAsString())
                && s.output.equals(r.get("output").getAsString())).findFirst().orElseThrow();
            require(seen.add(swap) && integer(r,"emeralds",8)==swap.cost && integer(r,"units",8)==swap.units
                && integer(r,"count",8)==swap.yield && integer(r,"uses",8)==Swap.LIMIT,"Unexpected barter terms");
        }
        return true;
    }

    // Limit only the negative price adjustment. The demand component stays independent. A librarian sells four glass per emerald.
    static int adjust(Shop shop,int level,String in,int base,boolean single,String out,int count,
                      int max,int xp,float multiplier,int special){
        // A released cod can leave BOTH a bucket (up to 27 nuggets) and a fish.
        if(shop==Shop.PIER && level>=1 && level<=5 && single && count==1 && max==16 && multiplier==0.05f){
            if(level>=2 && xp==10 && CoastPlan.COD.equals(in) && base==15 && EM.equals(out))
                return Math.max(special,CoastPlan.COD_MIN-base);
            if(xp==1 && EM.equals(in) && base==3 && (CoastPlan.COD+"_bucket").equals(out))
                return Math.max(special,CoastPlan.BUCKET_MIN-base);
        }
        if(shop!=Shop.TEMPLE || level<4 || level>5 || !single || !BrewPlan.BOTTLE.equals(in) || base!=9 ||
            !EM.equals(out) || count!=1 || max!=12 || xp!=30 || multiplier!=0.05f)return special;
        return Math.max(special,MarketPlan.FLOOR-base);
    }

    record Offer(int slot,String first,int base,int price,String second,int units,String result,int count,int left,int max){
        boolean earns(){return EM.equals(result);}
        boolean cooks(){
            return EM.equals(first) && base==1 && units==6 && count==6 && max==16 &&
                (CoastPlan.COD.equals(second) && CoastPlan.COOKED_COD.equals(result) ||
                 CoastPlan.SALMON.equals(second) && CoastPlan.COOKED_SALMON.equals(result));
        }
        // Price alternatives only. Don't spend the same fish twice or buy live specimens as food.
        boolean displayOnly(){return cooks() || CoastPlan.LIVE.contains(result) || CoastPlan.KELP.equals(result);}
        boolean known(Shop shop){
            if(slot<1 || slot>100 || base<1 || base>64 || price<1 || price>64 || count<1 || count>64 ||
                max<1 || max>64 || left<0 || left>max)return false;
            if(shop==Shop.PIER){
                if(!second.isEmpty())return cooks();
                if(units!=0 || count!=1)return false;
                if(!earns())return EM.equals(first) && base==3 && max==16 && shop.buy.contains(result);
                return switch(first){
                    case "minecraft:cod" -> base==15 && max==16;
                    case "minecraft:salmon" -> base==13 && max==16;
                    case "minecraft:tropical_fish" -> base==6 && max==12;
                    case "minecraft:pufferfish" -> base==4 && max==12;
                    default -> false;
                };
            }
            if(second.isEmpty() && units==0)
                return earns()?shop.sell.contains(first):EM.equals(first) && shop.buy.contains(result);
            if(shop!=Shop.ROAD || !EM.equals(first))return false;
            for(var s:Swap.values())if(s.input.equals(second) && s.units==units && s.output.equals(result)
                && s.yield==count && s.cost==base && max==Swap.LIMIT)return true;
            return false;
        }
        int possible(Map<String,Integer> spare){
            int n=Math.min(left,spare.getOrDefault(first,0)/price);
            return units==0?n:Math.min(n,spare.getOrDefault(second,0)/units);
        }
        Map<String,Integer> missing(Map<String,Integer> spare){
            var gap=new LinkedHashMap<String,Integer>();
            int a=price-spare.getOrDefault(first,0),b=units-spare.getOrDefault(second,0);
            if(a>0)gap.put(first,a);
            if(b>0)gap.put(second,b);
            return gap;
        }
        void charge(Map<String,Integer> spare,int times){
            require(times>=0 && times<=possible(spare),"Overspent");
            if(times==0)return;
            spare.merge(first,-price*times,Integer::sum);
            if(units>0)spare.merge(second,-units*times,Integer::sum);
        }
    }
}
