package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.FactoryPlan.*;
import static dev.expedition.exchange.WirePlan.*;
import static dev.expedition.exchange.Catalog.CURRENCY;

/** Prices are read only from completed trades. No stock, mutable recipes or future offers retained. */
final class WireMarket {
    private WireMarket(){}
    static boolean nativeOffer(WorkshopPrices.Offer o){
        if(!o.job().equals(IE+"electrician") || !o.single() || !o.plain() || o.level()<1 || o.level()>5
            || o.max()!=16 || o.multiplier()!=0.05f)return false;
        if(o.result().equals(CURRENCY) && o.count()==1)return switch(o.first()){
            case WIRE -> o.xp()==2 && o.base()>=8 && o.base()<=16;
            case IE+"wire_electrum" -> o.level()>=2 && o.xp()==5 && o.base()>=6 && o.base()<=12;
            case IE+"wire_aluminum" -> o.level()>=3 && o.xp()==10 && o.base()>=4 && o.base()<=8;
            case VACUUM -> o.level()>=3 && o.xp()==10 && o.base()>=2 && o.base()<=6;
            default -> false;
        };
        if(!o.first().equals(CURRENCY) || o.base()<1 || o.count()<1)return false;
        return switch(o.result()){
            case LV -> o.base()==1 && o.xp()==1 && o.count()>=2 && o.count()<=4;
            case MV -> o.level()>=2 && o.base()==1 && o.xp()==5 && o.count()<=4;
            case HV -> o.level()>=3 && o.base()==1 && o.xp()==10 && o.count()<=2;
            case BASIC -> o.level()>=4 && o.xp()==15 && o.count()==1 && o.base()<=3;
            default -> false;
        };
    }

    // Identity-only de-duplication accepts swapped slots and retired prices. Cost comparison
    // is stricter: only a current, complete listing can define the economic role of each slot.
    static boolean listed(Catalog catalog,WorkshopPrices.Offer o,Catalog.Bundle second){
        if(!o.plain() || o.multiplier()!=0.05f)return false;
        if(o.single())return second==null && nativeOffer(o);
        if(second==null || !component(o.result().equals(CURRENCY)?second.item():o.result()))return false;
        if(CURRENCY.equals(o.first()))return catalog.orders().stream().anyMatch(x->x.mark()==null
            && x.matches(o.job(),o.level()) && x.emeralds()==o.base() && x.input().equals(second)
            && x.result().equals(new Catalog.Bundle(o.result(),o.count())) && x.uses()==o.max() && x.xp()==o.xp());
        return CURRENCY.equals(o.result()) && catalog.demand().stream().anyMatch(x->x.matches(o.job(),o.level())
            && x.emeralds()==o.count() && x.support().equals(new Catalog.Bundle(o.first(),o.base()))
            && x.goods().equals(second) && x.uses()==o.max() && x.xp()==o.xp());
    }

    record Comparison(String product,int units,int baseUnits,int emeralds,int baseEmeralds,
                      Bill production,Map<String,Integer> extra,Map<String,Integer> saved,int supportDifference) {
        boolean consistent(Comparison prior){
            // A shift-click may span several trades. Never reprice earlier lots if the live recipe changed.
            if(prior==null)return true;
            var now=production.jobs();
            var old=prior.production.jobs();
            if(now.size()!=old.size() || !production.consumed().keySet().equals(prior.production.consumed().keySet()))return false;
            for(int i=0;i<now.size();i++)
                if(!now.get(i).product().equals(old.get(i).product()) || !now.get(i).rule().equals(old.get(i).rule()))return false;
            return true;
        }
    }

    private static Bill produce(Routes recipes,String id,int n,Map<String,Integer> stock){
        var bill=plan(Map.of(id,n),stock,recipes,false);
        return bill.jobs().isEmpty() || bill.raw().keySet().stream().anyMatch(FactoryPlan::component)?null:bill;
    }
    static Comparison compare(TradeReceipt.Line line,int lots,Routes recipes){
        if(lots<1 || lots>64 || line.mark()!=null)return null;
        boolean sell=line.buying();
        var goods=sell?(line.nativeTrade()?line.first():line.second()):line.result();
        var id=goods.item();
        if(!component(id) || !sell && !line.first().item().equals(CURRENCY))return null;
        int n=goods.count()*lots;
        int baseN=sell && line.nativeTrade()?line.base()*lots:n;
        int gems=(sell?line.result():line.first()).count()*lots;
        int baseGems=sell?gems:line.base()*lots;
        if(n<1 || n>4096 || baseN<1 || baseN>4096)return null;
        // Compare the whole order to doing the same work oneself. A side payment never vanishes.
        var extra=new LinkedHashMap<String,Integer>();
        var saved=new LinkedHashMap<String,Integer>();
        if(!line.nativeTrade()){
            var side=sell?line.first():line.second();
            extra.put(side.item(),side.count()*lots);
        }
        // The same nine grains may go to the wire die or to the electrician, never both.
        var bill=produce(recipes,id,n,sell?Map.of():extra);
        if(bill==null)return null;
        if(sell){
            var original=baseN==n?bill:produce(recipes,id,baseN,Map.of());
            if(original==null)return null;
            for(var e:original.raw().entrySet()){
                int diff=e.getValue().need()-bill.raw().getOrDefault(e.getKey(),new Stock(0,0)).need();
                if(diff!=0)saved.put(e.getKey(),diff);
            }
        }else{
            bill.raw().forEach((key,stock)->{if(stock.missing()>0)saved.put(key,stock.missing());});
            bill.consumed().forEach((key,used)->{
                if(extra.merge(key,-used,Integer::sum)==0)extra.remove(key);
            });
        }
        int supportDiff=sell && !line.nativeTrade()?(line.first().count()-line.base())*lots:0;
        return new Comparison(id,n,baseN,gems,baseGems,bill,Map.copyOf(extra),Map.copyOf(saved),supportDiff);
    }
}
