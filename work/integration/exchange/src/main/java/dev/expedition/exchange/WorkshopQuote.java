package dev.expedition.exchange;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.network.chat.Component;

/** Remember the query, never the merchant, his stock, prices, player inventory or a payout. */
final class WorkshopQuote {
    private WorkshopQuote(){}
    record Target(String scope,String extra){}
    record Offer(int price,int lots){
        Offer {
            if(price<WheelOrder.FLOOR || price>64 || lots<0 || lots>WheelOrder.LOT.uses())
                throw new IllegalArgumentException("wheel terms");
        }
    }
    static final class Requests<P>{
        private record Ticket(Target target,int start,int lifetime){}
        private final Map<P,Ticket> pending=new IdentityHashMap<>();
        void put(P who,Target target,int tick,int minutes){
            if(minutes<1 || minutes>60)throw new IllegalArgumentException("lifetime");
            pending.put(who,new Ticket(target,tick,minutes*1200));
        }
        void leave(P who){pending.remove(who);}
        void reset(){pending.clear();}
        Target take(P who,int tick,String job,int level){
            if(!WheelOrder.LOT.matches(job,level))return null;
            var ticket=pending.remove(who);
            if(ticket==null)return null;
            int elapsed=tick-ticket.start();
            return elapsed>=0 && elapsed<ticket.lifetime()?ticket.target():null;
        }
    }
    static final Requests<ServerPlayer> requests=new Requests<>();
    static boolean enabled(){
        return Exchange.loaded.marketMinutes()>0 && Exchange.catalog().orders().contains(WheelOrder.LOT);
    }
    static int request(ServerPlayer p,String scope,String extra){
        if(!enabled() || !JourneyDesk.clearHands(p) || p.isSpectator())
            return Exchange.fail(p,"请关闭菜单，再查已启用的机械师供货。");
        int minutes=Math.min(60,Exchange.loaded.marketMinutes());
        requests.put(p,new Target(scope,extra),p.server.getTickCount(),minutes);
        p.sendSystemMessage(Component.literal("请在 "+minutes+" 分钟内打开三级以上职业房机械师。届时按现货和实际折扣重算一次。")
                .append(Exchange.action("取消问价","forge cancel")));
        return 1;
    }
    static int cancel(ServerPlayer p){
        requests.leave(p);
        p.sendSystemMessage(Component.literal("已取消机械师问价。"));
        return 1;
    }
    static Offer terms(int cost,int used,int max,boolean sold){
        if(max!=WheelOrder.LOT.uses() || used<0 || used>max || cost<WheelOrder.FLOOR || cost>64)return null;
        return new Offer(cost,sold?0:max-used);
    }
    private static Offer read(MerchantMenu menu,String job,int level){
        Offer found=null;
        for(var row:menu.getOffers()){
            if(!WheelOrder.SMALL.equals(CareerOrders.id(row.getResult())))continue;
            if(found!=null || row.getClass()!=MerchantOffer.class || !WorkshopPrices.wheelOffer(row,job,level))return null;
            var a=row.getCostA();
            if(!WorkshopPrices.plain(a) || !Catalog.CURRENCY.equals(CareerOrders.id(a)))return null;
            found=terms(a.getCount(),row.getUses(),row.getMaxUses(),row.isOutOfStock());
            if(found==null)return null;
        }
        return found;
    }
    // Called after the merchant, actual menu, offer identity and price floor have been checked.
    static void opened(ServerPlayer p,MerchantMenu menu,String job,int level){
        if(!enabled() || p.containerMenu!=menu || p.isSpectator() || !menu.getCarried().isEmpty())return;
        var target=requests.take(p,p.server.getTickCount(),job,level);
        if(target==null)return;
        try{
            Offer now=read(menu,job,level);
            if(now==null){
                p.sendSystemMessage(Component.literal("本店齿轮订单未能核实，未代入目录价。"));
                return;
            }
            p.sendSystemMessage(Component.literal("本店小齿轮 · 每单 "+now.price()+" 绿宝石与 3 份安山合金，"
                +(now.lots()==0?"已售罄，只算自产。":"可买 "+now.lots()+" 单，每单 10 个。")));
            ForgeDesk.live(p,target,now);
        }catch(RuntimeException|LinkageError unsupported){
            com.mojang.logging.LogUtils.getLogger().debug("Workshop quote skipped",unsupported);
            p.sendSystemMessage(Component.literal("本次用料未能核对，交易照常。"));
        }
    }
}
