package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.trading.MerchantOffer;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.HaulMarket.*;

/** A catalog is an estimate. Actual prices are inspected only during a verified merchant opening. */
final class HaulDeals {
    private HaulDeals(){}
    static List<Bid> catalogBids(HaulPlan haul){
        var bids=new ArrayList<Bid>();
        for(var row:TradeDesk.rows(catalog(),null)){
            if(!row.buying())continue;
            var bid=new Bid(row.job(),row.level(),row.first(),row.second(),row.result().count(),row.limit(),row.first().count());
            if(bid.relevant(haul) && bid.costs().stream().allMatch(b->!stack(b).isEmpty() && GradedMarket.recognized(b)))
                bids.add(bid);
        }
        bids.sort(Comparator.<Bid>comparingInt(b->b.pay()*b.batches(haul.returned())).reversed()
            .thenComparing(Comparator.<Bid>comparingInt(b->b.pay()*b.withStores(haul)).reversed())
            .thenComparing(Bid::job));
        return bids;
    }
    static MutableComponent cost(Bid bid){
        var line=offerLabel(bid.first());
        if(bid.second()!=null)line.append(" + ").append(offerLabel(bid.second()));
        return line;
    }
    static Component quote(Bid bid,HaulPlan haul,Basket plan){
        var text=profession(bid.job()).append(" "+bid.level()+"级 · ").append(cost(bid)).append(" → "+bid.pay()+" 绿宝石");
        int n=plan.picks().stream().filter(p->p.bid()==bid).mapToInt(Pick::batches).sum();
        int alone=bid.batches(haul.returned());
        if(n>0)text.append(Component.literal(" · 配单 "+n+" 笔").withStyle(ChatFormatting.GREEN));
        if(alone>n)text.append(" · 单独可交 "+alone+" 笔");
        int mixed=bid.withStores(haul);
        if(mixed>alone)text.append(" · 加旧料单独可交 "+mixed+" 笔");
        if(alone==0){
            for(var part:bid.costs()){
                int gap=bid.missing(haul.returned(),part);
                if(gap>0)text.append(" · 本趟缺 ").append(offerLabel(part.withCount(gap)));
            }
        }
        return text.append(action("查订单","orders "+(bid.job().equals("all")?"bag":bid.job())));
    }
    private static Bid actual(MerchantOffer offer,String job,int level,boolean pocket){
        var out=offer.getResult();
        if(!CURRENCY.equals(CareerOrders.id(out)) || !WorkshopPrices.plain(out) || out.hasTag())return null;
        var a=offer.getCostA();
        var b=offer.getCostB();
        if(b.isEmpty()){
            if(!WorkshopPrices.describe(offer,job,level).tracked())return null;
        }else if(!pocket || !TradeDesk.managed(catalog(),offer,job,level))return null;
        var ka=HaulBag.key(a);
        var kb=b.isEmpty()?null:HaulBag.key(b);
        if(ka==null || !b.isEmpty() && (kb==null || ka.item().equals(kb.item())))return null;
        int left=offer.isOutOfStock()?0:Math.min(64,offer.getMaxUses()-offer.getUses());
        if(left<0 || offer.getUses()<0)return null;
        return new Bid(job,level,ka.withCount(a.getCount()),kb==null?null:kb.withCount(b.getCount()),
            out.getCount(),left,offer.getBaseCostA().getCount());
    }
    static void opened(ServerPlayer p,MerchantMenu menu,String job,int level,boolean pocket){
        if(!HaulDesk.enabled() || !JourneyLog.eligible(p) || p.containerMenu!=menu
            || !menu.getCarried().isEmpty())return;
        try{
            var root=ledger(p);
            if(root==null || root.contains(JourneyBook.LIVE) || !root.contains(JourneyBook.LAST))return;
            var trip=JourneyBook.get(root,p.getUUID(),true);
            var bids=new ArrayList<Bid>();
            for(var offer:menu.getOffers()){
                var bid=actual(offer,job,level,pocket);
                if(bid!=null && bid.costs().stream().anyMatch(b->trip.available(b.item(),JourneyBook.LIMIT,0)>0))
                    bids.add(bid);
            }
            if(bids.isEmpty())return;
            var haul=HaulBag.inspect(p,trip).plan();
            bids.removeIf(b->!b.relevant(haul));
            if(bids.isEmpty())return;
            var basket=plan(bids,haul.returned());
            var line=Component.literal("回程余料 · 本店现价").withStyle(ChatFormatting.GOLD);
            if(basket.picks().isEmpty()){
                var extra=alternative(bids,haul);
                if(extra.isPresent()){
                    var pick=extra.get();
                    line.append(" · 需搭旧料 · ").append(cost(pick.bid())).append(" → "+pick.bid().pay()
                        +"，可交 "+pick.batches()+" 笔，共 "+pick.paid()+" 绿宝石");
                }else if(bids.stream().noneMatch(b->b.stock()>0)){
                    line.append(" · 相关收购已售罄，等补货");
                }else return;
            }else{
                var pick=basket.picks().get(0);
                var row=pick.bid();
                line.append(" · 可换 "+basket.total()+" 绿宝石 · ").append(cost(row)).append(" → "+row.pay()
                    +"，可交 "+pick.batches()+" 笔，余 "+row.stock()+" 笔");
                if(row.first().count()!=row.base())line.append(" · 首项原价 "+row.base());
                if(basket.picks().size()>1)line.append(" · 另含 "+(basket.picks().size()-1)+" 种收购");
            }
            p.sendSystemMessage(line);
        }catch(RuntimeException | LinkageError unavailable){
            // A failed estimate must never cancel, reprice or retry an actual trade.
            com.mojang.logging.LogUtils.getLogger().debug("Return estimate unavailable",unavailable);
        }
    }
}
