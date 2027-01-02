package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.MidDesk.*;
import static dev.expedition.exchange.MidSupply.*;
import static dev.expedition.exchange.MidPlan.*;
import static dev.expedition.exchange.Catalog.CURRENCY;

/** Explicit, short-lived price request. Never opens a shop, rerolls an offer, or performs a trade. */
final class MidCounter {
    private MidCounter(){}
    private static final Requests requests=new Requests();
    static void reset(){requests.clear();}
    static void leave(ServerPlayer p){requests.leave(p.getUUID());}
    static int cancel(ServerPlayer p){
        leave(p);
        p.sendSystemMessage(Component.literal("已取消这次工坊问价。"));
        return 1;
    }
    private static int minutes(){return Math.min(60,Exchange.loaded.marketMinutes());}
    private static String page(Way way,FieldRation meal){
        return "path mid "+way.key()+(meal==null?"":" "+meal.mode.key());
    }
    private static int count(ServerPlayer p,Stock stock,String id){
        if(id.isEmpty())return 0;
        var sample=ForgeGuide.sample(id);
        if(sample.isEmpty())return 0;
        int total=0;
        for(var s:p.getInventory().items)if(!s.isEmpty()&&s.getCount()<=Math.min(64,s.getMaxStackSize())
                &&RepairWatch.safe(s)&&ItemStack.isSameItemSameTags(s,sample))total+=s.getCount();
        return Math.max(0,total-stock.care().urgent().getOrDefault(id,0));
    }
    private static List<Option> list(ServerPlayer p,Stock s,Quote local,Set<String> pending,boolean complete){
        if(local.done()||local.way()!=Way.INDUSTRY&&local.way()!=Way.TRIP)return List.of();
        var rows=new ArrayList<Option>();
        int money=count(p,s,CURRENCY);
        for(var good:Good.values()){
            if(good.way!=local.way()||!good.needed(s,pending,local.meal()))continue;
            var offer=offer(good,Exchange.catalog());
            if(offer==null||ForgeGuide.sample(good.item).isEmpty()||!good.nativeOffer()&&ForgeGuide.sample(good.second).isEmpty())continue;
            var option=compare(offer,s,pending,local.meal(),local,complete,money,count(p,s,good.second));
            if(option!=null)rows.add(option);
        }
        return rank(rows);
    }
    static void hint(ServerPlayer p,Stock s,Quote q,Set<String> pending,boolean complete){
        if(q.prepared())return;
        var options=list(p,s,q,pending,complete);
        if(options.isEmpty())return;
        var top=options.get(0);
        var line=Component.literal("也可问").append(Exchange.profession(top.offer().good().job))
                .append(" · ").append(name(top.offer().good().item))
                .append(action("比较采购",page(q.way(),q.meal())+" buy"));
        p.sendSystemMessage(hover(line,terms(top)));
    }
    private static MutableComponent terms(Option option){
        var o=option.offer();
        var g=o.good();
        var row=Component.empty().append(Exchange.profession(g.job)).append(" "+o.level()+"级起 · ")
            .append(g.nativeOffer()?"可能有售，基础价 ":"职业房目录价 ")
            .append(o.min()+(o.max()==o.min()?"":"～"+o.max())+" 绿宝石");
        if(o.second()>0)row.append(" + ").append(name(g.second)).append(" ×"+o.second());
        row.append(" → ").append(name(g.item)).append(" ×"+o.output());
        return row;
    }
    static int show(ServerPlayer p,Stock s,Quote q,Set<String> pending,boolean complete,Good request){
        var options=list(p,s,q,pending,complete);
        var path=page(q.way(),q.meal());
        if(request!=null){
            var selected=options.stream().filter(o->o.offer().good()==request).findFirst();
            if(selected.isEmpty()||minutes()<1)return Exchange.fail(p,"需求、配方或供货已变，回到路线重新核对。");
            requests.put(p.getUUID(),selected.get(),p.server.overworld().getGameTime(),minutes());
            var offer=selected.get().offer();
            p.sendSystemMessage(Component.literal(minutes()+" 分钟内打开"+(request.nativeOffer()?"":"职业房"))
                .append(Exchange.profession(request.job)).append("（"+offer.level()+"级起），核对一次")
                .append(name(request.item)).append("。").append(action("取消","path mid cancel")));
            return 1;
        }
        p.sendSystemMessage(Component.literal(q.way().title+" · "+(q.prepared()?"现有条件可先自制":"单笔采购对照"))
            .withStyle(ChatFormatting.GOLD).append(action("回工坊",path)));
        if(options.isEmpty()){
            p.sendSystemMessage(Component.literal("当前缺口没有更省工的已知供货，先用现成物品或核对本地工位。"));
            return 1;
        }
        var local=Component.literal("本地方案 · "+method(q));
        if(!q.missing().isEmpty())local.append(" · 缺 ").append(bill(q.missing()));
        p.sendSystemMessage(hover(local,Component.literal("备料 ").append(bill(q.total())).append(MidView.locations(s,q))));
        for(var option:options){
            var o=option.offer();
            var next=option.preview();
            var row=terms(option);
            if(minutes()>0)row.append(action("带单问价",path+" buy "+o.good().key()));
            var pay=option.pay();
            var after=Component.literal("按一单估算");
            if(pay.gems()>0)after.append(" · 还差 "+pay.gems()+" 绿宝石");
            if(pay.extra()>0)after.append(" · 还差 ").append(name(o.good().second)).append(" ×"+pay.extra());
            if(pay.ready())after.append(o.good().nativeOffer()?" · 够基础低价":" · 目录用料已齐");
            if(!next.missing().isEmpty())after.append(" · 买后缺 ").append(bill(next.missing()));
            if(!next.equipment().isEmpty()||next.blocked())after.append(" · 工位仍需准备");
            else if(next.setup()==WorkFloor.Level.VERIFY)after.append(" · 另核工位");
            if(next.jobs().isEmpty()&&next.prepared())after.append(" · 拿到主背包核对登记");
            else if(next.prepared())after.append(" · 可接着"+method(next));
            var tip=Component.literal(next.total().isEmpty()?"无需另备工序用料":"买后工序用料 ").append(bill(next.total()))
                    .append(MidView.locations(option.sites(),next));
            p.sendSystemMessage(row);
            p.sendSystemMessage(hover(after,tip));
        }
        p.sendSystemMessage(Component.literal("各单分别比较。支付只查主背包扣除急修后的余量，实价和余单以开窗为准。").withStyle(ChatFormatting.GRAY));
        return 1;
    }

    private static boolean exact(ItemStack stack,String id){
        return !stack.isEmpty()&&stack.getCount()<=Math.min(64,stack.getMaxStackSize())&&RepairWatch.safe(stack)
            &&ItemStack.isSameItemSameTags(stack,ForgeGuide.sample(id));
    }
    private static boolean product(ItemStack result,Good g){
        if(g!=Good.DRAWING)return exact(result,g.item);
        return result.getCount()==1&&MidGoods.PRINT.equals(SilentParts.key(result))&&RepairWatch.safe(result)
            &&result.hasTag()&&result.getTag().size()==1&&MidGoods.BLUEPRINT.equals(result.getTag().getString("blueprint"));
    }
    private static MerchantOffer find(MerchantMenu menu,Offer terms,int level){
        var g=terms.good();
        MerchantOffer found=null;
        for(var row:menu.getOffers()){
            if(row.getClass()!=MerchantOffer.class||!product(row.getResult(),g))continue;
            var base=row.getBaseCostA();
            var extra=row.getCostB();
            if(!exact(base,CURRENCY)||!exact(row.getCostA(),CURRENCY)
                    ||(g.nativeOffer()?!extra.isEmpty():!exact(extra,g.second))
                    ||!terms.accepts(level,base.getCount(),extra.getCount(),row.getResult().getCount(),
                        row.getMaxUses(),row.getXp(),row.getPriceMultiplier()))continue;
            if(found!=null||row.getUses()<0||row.getUses()>row.getMaxUses())return null;
            found=row;
        }
        return found;
    }
    // WorkshopPrices checked the actual trading player, villager, menu identity and price floor.
    static void opened(ServerPlayer p,MerchantMenu menu,String job,int level,boolean resident){
        if(minutes()<1||p.containerMenu!=menu||p.isSpectator()||!menu.getCarried().isEmpty())return;
        var ticket=requests.take(p.getUUID(),p.server.overworld().getGameTime(),job,level,resident);
        if(ticket==null)return;
        try{
            var offer=ticket.offer();
            var good=offer.good();
            var active=MidDesk.enabled(Exchange.catalog(),Exchange.loaded.rations());
            var pending=active.contains(good.way)&&MidDesk.available(p)?MidDesk.pending(p,good.way):null;
            var s=MidProbe.read(p,good.way==Way.TRIP,false);
            if(pending==null||!offer.equals(offer(good,Exchange.catalog()))||
                    !good.needed(s,pending,ticket.meal())){
                p.sendSystemMessage(Component.literal("需求已变化，暂缓采购。").append(action("关窗后重查",page(good.way,ticket.meal()))));
                return;
            }
            var row=find(menu,offer,level);
            var out=Component.literal("工坊问价 · ").append(name(good.item));
            if(row==null)out.append(" · 本店未核到对应报价");
            else if(row.isOutOfStock()||row.getUses()>=row.getMaxUses())out.append(" · 售罄，等补货");
            else{
                int price=row.getCostA().getCount(),left=row.getMaxUses()-row.getUses();
                var pay=payment(offer,price,left,count(p,s,CURRENCY),count(p,s,good.second));
                out.append(" ×"+offer.output()+" · 现价 "+price+" 绿宝石");
                if(offer.second()>0)out.append(" + ").append(name(good.second)).append(" ×"+offer.second());
                out.append(" · 余 "+left+" 单");
                if(pay.ready())out.append(" · 备齐一单");
                if(pay.gems()>0)out.append(" · 差 "+pay.gems()+" 绿宝石");
                if(pay.extra()>0)out.append(" · 差 ").append(name(good.second)).append(" ×"+pay.extra());
            }
            p.sendSystemMessage(out.append(action("关窗后重查",page(good.way,ticket.meal()))));
        }catch(RuntimeException|LinkageError incompatible){
            p.sendSystemMessage(Component.literal("这笔工坊报价无法核实，按交易窗口核对。"));
        }
    }
}
