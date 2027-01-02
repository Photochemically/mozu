package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidPlan.*;
import static dev.expedition.exchange.MidPlan.Way.*;
import static dev.expedition.exchange.WorkFloor.Level;

/** A single possible purchase compared with the best local route. No offer or stock is retained. */
final class MidSupply {
    private MidSupply(){}
    enum Good {
        PART(INDUSTRY,"component","machinist",STEEL_ID,"",2,1,3,12),
        DRAWING(INDUSTRY,"component","machinist",PRINT,"",1,6,16,3),
        QUARTZ(INDUSTRY,"tube","electrician",POLISHED,"minecraft:quartz"),
        GRID(INDUSTRY,"component","engineer",CRAFTER,CASING),
        APPLE(TRIP,"ration","machinist",FieldRation.RUIN.food,"minecraft:apple"),
        BERRIES(TRIP,"ration","outfitter",FieldRation.DIVE.food,"minecraft:sweet_berries"),
        MIXER_KIT(TRIP,"ration","machinist",MIXER,"minecraft:iron_ingot");
        final Way way;
        final String criterion,job,item,second;
        final int level,low,high,uses;
        Good(Way way,String criterion,String job,String item,String second){
            this(way,criterion,job,item,second,0,0,0,0);
        }
        Good(Way way,String criterion,String job,String item,String second,int level,int low,int high,int uses){
            this.way=way;this.criterion=criterion;this.job=job;this.item=item;this.second=second;
            this.level=level;this.low=low;this.high=high;this.uses=uses;
        }
        boolean nativeOffer(){return second.isEmpty();}
        String key(){return name().toLowerCase(Locale.ROOT);}
        boolean matches(String id){return id.equals("immersiveengineering:"+job);}
        boolean needed(Stock stock,Set<String> pending,FieldRation meal){
            if(!pending.contains(criterion)||stock.sees(item)||this!=DRAWING&&stock.has(item))return false;
            if(criterion.equals("component")&&(stock.owns(IRON_ID)||stock.owns(STEEL_ID)))return false;
            if(criterion.equals("tube")&&stock.owns(TUBE_ID))return false;
            if(way==TRIP&&(meal==null||stock.has(meal.item)||!stock.edible().contains(meal)
                    ||this!=MIXER_KIT&&!meal.food.equals(item)))return false;
            return true;
        }
    }
    record Offer(Good good,int level,int min,int max,int second,int output,int uses,int xp){
        boolean accepts(int rank,int base,int extra,int yield,int limit,int experience,float multiplier){
            return rank>=level&&rank<=5&&base>=min&&base<=max&&extra==second&&yield==output&&limit==uses
                &&xp==experience&&multiplier==(good==Good.DRAWING?0.2f:0.05f);
        }
        boolean matches(String job,int rank,boolean resident){
            return good.matches(job)&&rank>=level&&rank<=5&&(good.nativeOffer()||resident);
        }
    }
    static Offer offer(Good g,Catalog catalog){
        if(catalog.orders().stream().noneMatch(row->row.job().equals(g.job)))return null;
        if(g.nativeOffer())return new Offer(g,g.level,g.low,g.high,0,1,g.uses,5);
        Offer found=null;
        for(var row:catalog.orders()){
            if(!row.job().equals(g.job)||!row.result().item().equals(g.item)||!row.input().item().equals(g.second))continue;
            if(found!=null||row.mark()!=null||row.input().grade()!=Weaves.Quality.NONE||
                    row.result().grade()!=Weaves.Quality.NONE||row.emeralds()<1||row.input().count()<1||
                    row.result().count()<1||row.uses()<1)return null;
            found=new Offer(g,row.level(),row.emeralds(),row.emeralds(),row.input().count(),row.result().count(),row.uses(),row.xp());
        }
        return found;
    }
    record Payment(int gems,int extra,int lots){
        boolean ready(){return gems==0&&extra==0&&lots>0;}
    }
    static Payment payment(Offer offer,int price,int left,int gems,int material){
        if(price<1||price>64||left<0||left>offer.uses||gems<0||material<0)
            throw new IllegalArgumentException("Invalid trade amounts");
        int lots=Math.min(left,gems/price);
        if(offer.second>0)lots=Math.min(lots,material/offer.second);
        return new Payment(Math.max(0,price-gems),Math.max(0,offer.second-material),lots);
    }
    record Option(Offer offer,Quote preview,FieldRation meal,Payment pay,Map<String,WorkFloor.Site> sites){}
    // Reprice the whole branch after one lot. Never borrow another displayed option.
    static Option compare(Offer offer,Stock s,Set<String> pending,FieldRation food,Quote local,boolean baseDone,
                          int money,int material){
        var g=offer.good;
        if(g.way!=local.way()||!g.needed(s,pending,food))return null;
        var counts=new HashMap<>(s.items());
        var seen=new HashSet<>(s.devices());
        var sites=new HashMap<>(s.sites());
        if(!g.nativeOffer()){
            counts.computeIfPresent(g.second,(id,n)->Math.max(0,n-offer.second));
            if(g==Good.MIXER_KIT)counts.computeIfPresent(IRON_BAR,(id,n)->Math.max(0,n-offer.second));
        }
        counts.merge(g.item,offer.output,Integer::sum);
        if(g==Good.DRAWING){
            if(!seen.contains(WORKBENCH))return null;
            seen.add(PRINT);
            var at=sites.get(BLUEPRINT);
            if(at!=null&&at.level()==Level.ADJUST)
                sites.put(BLUEPRINT,new WorkFloor.Site(at.station(),Level.VERIFY,at.pos(),"带蓝图到装配台核对"));
        }
        if(g==Good.GRID||g==Good.MIXER_KIT){
            if(g==Good.GRID&&offer.output<6||g==Good.MIXER_KIT&&!seen.contains(BASIN))return null;
            seen.add(g.item);
            String station=g==Good.GRID?CRAFTER:MIX_LINE;
            sites.put(station,new WorkFloor.Site(station,Level.PLACE,null,"还需摆放、动力与连线"));
        }
        var after=new Stock(counts,s.biggestFabric(),seen,s.methods(),s.meals(),s.edible(),sites,s.care());
        var preview=best(options(g.way,pending,after,baseDone,food));
        if(ORDER.compare(preview,local)>=0)return null;
        if(g==Good.GRID&&preview.jobs().stream().noneMatch(j->j.station().equals(CRAFTER)))return null;
        if(g==Good.MIXER_KIT&&preview.jobs().stream().noneMatch(j->j.station().equals(MIX_LINE)))return null;
        // A different viable food is a real alternative only if the chosen meal uses this purchase.
        if((g==Good.APPLE||g==Good.BERRIES||g==Good.QUARTZ)&&!preview.total().containsKey(g.item))return null;
        if(g==Good.DRAWING&&preview.jobs().stream().noneMatch(j->j.station().equals(BLUEPRINT)))return null;
        return new Option(offer,preview,food,payment(offer,offer.min,offer.uses,money,material),after.sites());
    }
    record Ticket(Offer offer,FieldRation meal,long since,int duration){}
    static final class Requests {
        private final Map<UUID,Ticket> tickets=new HashMap<>();
        void put(UUID player,Option choice,long now,int minutes){
            if(minutes<1||minutes>60)throw new IllegalArgumentException("Invalid quote lifetime");
            tickets.put(player,new Ticket(choice.offer,choice.meal,now,minutes*1200));
        }
        void leave(UUID player){tickets.remove(player);}
        void clear(){tickets.clear();}
        Ticket take(UUID player,long now,String job,int level,boolean pocket){
            var ticket=tickets.get(player);
            if(ticket==null)return null;
            if(now<ticket.since||now-ticket.since>=ticket.duration){leave(player);return null;}
            if(!ticket.offer.matches(job,level,pocket))return null;
            return tickets.remove(player);
        }
    }
    static List<Option> rank(List<Option> choices){
        return choices.stream().sorted(Comparator.<Option,Boolean>comparing(o->!o.pay.ready())
                .thenComparing(Option::preview,ORDER).thenComparingInt(o->o.pay.extra+o.pay.gems)
                .thenComparingInt(o->o.offer.min).thenComparingInt(o->o.offer.good.ordinal())).toList();
    }
}
