package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.*;

/** Bounded, independent data tables. Neither one grants progress or inspects player stages. */
record Tempering(Map<String,List<Rule>> targets) {
    static final Tempering EMPTY=new Tempering(Map.of());
    static final String STEEL="immersiveengineering:armor_steel_";
    static final String FIBER="kubejs:expedition_steelwoven_fiber";
    static final String PEARL="dimdoors:rift_pearl";
    record Mark(String enchantment,int rank) {}
    record Quote(Mark mark,int units,int cost,int newPrior) {}
    record Rule(String material,String enchantment,int cap,int units,int levels) {
        Quote quote(int current,int prior,int initial) {
            if(current<0 || current>=cap || prior<0 || initial<0)return null;
            int next=current+1;
            long cost=(long)Math.max(prior,initial)+levels*next;
            if(cost>=40)return null;
            return new Quote(new Mark(enchantment,next),units*next,(int)cost,(prior*2)+1);
        }
        boolean valid(String target) {
            boolean steel=target.startsWith(STEEL);
            if(!Maintenance.accepts(target) || (!steel && !target.startsWith("create:")))return false;
            return switch(enchantment) {
                case "minecraft:unbreaking" -> material.equals(FIBER) && cap<=3;
                case "minecraft:feather_falling" -> target.endsWith("_boots") && material.equals(PEARL);
                case "minecraft:respiration" -> target.equals(STEEL+"helmet") && material.equals(PEARL) && cap<=3;
                case "minecraft:aqua_affinity" -> target.equals(STEEL+"helmet") &&
                        material.equals("kubejs:expedition_astral_fiber") && cap==1;
                case "minecraft:protection" -> steel && (target.endsWith("_chestplate") || target.endsWith("_leggings"))
                        && material.equals("born_in_chaos_v1:dark_metal_ingot") && cap<=3;
                default -> false;
            };
        }
    }
    static Tempering read(JsonElement data) {
        Map<String,List<Rule>> targets=new HashMap<>();
        for(var elem:entries(data,"rules")) {
            var row=elem.getAsJsonObject();
            fields(row,"material","enchantment","cap","units","levels","targets");
            var rule=new Rule(row.get("material").getAsString(),row.get("enchantment").getAsString(),
                integer(row,"cap",4),integer(row,"units",4),integer(row,"levels",8));
            var ids=row.getAsJsonArray("targets");
            require(ids.size()>0 && ids.size()<=8,"Invalid armor group");
            for(var id:ids) {
                String target=id.getAsString();
                require(rule.valid(target),"Unsupported infusion");
                var rules=targets.computeIfAbsent(target,k->new ArrayList<>());
                require(rules.stream().noneMatch(r->r.material.equals(rule.material) ||
                    r.enchantment.equals(rule.enchantment)),"Ambiguous infusion");
                rules.add(rule);
            }
        }
        targets.replaceAll((k,v)->List.copyOf(v));
        return new Tempering(Map.copyOf(targets));
    }

    // Slot B covers the entire metal in the original recipe, even at the largest discount.
    private record Bill(String output,String metal,int count,String enchantment) {}
    private static Bill steel(String slot,int count,String enchantment) {
        return new Bill(STEEL+slot,"immersiveengineering:ingot_steel",count,"minecraft:"+enchantment);
    }
    private static final Map<String,Bill> BILLS=Map.of(
        "engineer",steel("boots",4,"feather_falling"),
        "machinist",steel("chestplate",8,"protection"),
        "electrician",new Bill("create:copper_diving_helmet","minecraft:copper_ingot",5,"minecraft:unbreaking"),
        "outfitter",steel("helmet",5,"respiration"),
        "gunsmith",steel("leggings",7,"projectile_protection"));

    static Catalog outfits(Catalog base,JsonElement data) {
        var orders=new ArrayList<>(base.orders());
        var seen=new HashSet<String>();
        for(var elem:entries(data,"orders")) {
            var row=elem.getAsJsonObject();
            fields(row,"job","level","emeralds","input","result","uses","xp","enchantment","rank");
            String job=row.get("job").getAsString();
            Bill bill=BILLS.get(job);
            require(bill!=null && seen.add(job) && integer(row,"level",5)==5,"Invalid master profession");
            var input=Bundle.read(row.getAsJsonObject("input"));
            var output=Bundle.read(row.getAsJsonObject("result"));
            var mark=new Mark(row.get("enchantment").getAsString(),integer(row,"rank",3));
            int price=integer(row,"emeralds",32);
            require(input.equals(new Bundle(bill.metal,bill.count)) && output.equals(new Bundle(bill.output,1))
                    && bill.enchantment.equals(mark.enchantment) && price>=10,"Invalid master bill");
            require(base.orders().stream().anyMatch(o->o.job().equals(job) && o.level()==5),"Missing master catalog");
            require(orders.stream().noneMatch(o->o.job().equals(job) && (o.input().item().equals(input.item())
                    || o.result().item().equals(output.item()))),"Ambiguous master trade");
            require(base.demand().stream().noneMatch(d->d.goods().item().equals(output.item())
                    || d.support().item().equals(output.item())),"Direct armor buyback");
            orders.add(new Order(job,5,price,input,output,integer(row,"uses",1),integer(row,"xp",10),mark));
        }
        require(seen.equals(JOBS),"Incomplete master catalog");
        return new Catalog(List.copyOf(orders),base.nodes(),base.demand());
    }

    static <T> boolean compatible(T target,Collection<T> existing,java.util.function.BiPredicate<T,T> check) {
        for(T other:existing)
            if(other==null || !target.equals(other) && !check.test(target,other))return false;
        return true;
    }

    static int discount(int base,int special) {
        return Math.max(special,-(base/2));
    }
}
