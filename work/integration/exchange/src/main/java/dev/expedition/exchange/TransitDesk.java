package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.JourneyBook.Stock;
import static dev.expedition.exchange.ReturnOrder.NONE;
import static dev.expedition.exchange.TravelRecord.Focus;

/** Depot observations are optional advice. Only the owner can mark an incoming batch or collect it. */
final class TransitDesk {
    private TransitDesk(){}
    static final ReturnOrder.Offers offers=new ReturnOrder.Offers();
    private static long now(){return System.nanoTime()/1_000_000L;}
    static boolean enabled(){return StationSurvey.tasksEnabled() && PackingDesk.enabled() && TripCrew.enabled() && JourneyLog.enabled();}
    static boolean pending(ServerPlayer p){return SupplyRefill.pending(p) || DepotTransfer.pending(p);}
    static MutableComponent cancelLink(ServerPlayer p){
        return SupplyRefill.pending(p)?action("取消补货","trip unarm"):action("取消基地申请","depot cancel");
    }
    // Use the existing bag and recipe projection. No barrel lookup, offer or ticket.
    static NextAdvice.Delivery preview(ServerPlayer p,PackingPlan plan,DepartureBag bag,ResupplyPlan supply,JourneyBook trip){
        var plain=new NextAdvice.Delivery(new JourneyBalance.Bill(supply.gaps(true),supply.gaps(false),supply.gaps(false)),null);
        if(!JourneyLog.enabled() || p.getAbilities().instabuild || trip==null || trip.mode()!=plan.mode()
            || trip.extended()!=plan.extended())return plain;
        var data=ledger(p);
        boolean closed=trip.end()!=null;
        var notes=TravelRecord.find(data,trip,closed);
        if(notes==null || notes.focus()!=plan.focus())return plain;
        var order=enabled() && closed?ReturnOrder.current(data,trip,notes.focus()):null;
        if(order!=null)ReturnOrder.requireCurrent(data,p.getUUID(),order.revision());
        return new NextAdvice.Delivery(JourneyBalance.plan(trip,bag,supply),order);
    }
    static void register(LiteralArgumentBuilder<CommandSourceStack> root){
        for(var verb:List.of("track","release","receive","split"))
            root.then(literal(verb).then(argument("ticket",StringArgumentType.word())
                .executes(c->handle(c.getSource().getPlayerOrException(),verb,StringArgumentType.getString(c,"ticket")))));
    }
    private static int handle(ServerPlayer p,String verb,String raw){
        if(!JourneyLog.eligible(p) || p.getAbilities().instabuild || !JourneyDesk.clearHands(p))
            return fail(p,"请先回到生存或冒险模式，关闭菜单并收好物品。");
        try{
            var data=ledger(p);
            var owner=p.getUUID();
            if(verb.equals("receive")){
                int split=raw.indexOf('_');
                if(split!=36)throw new IllegalArgumentException();
                return SupplyRefill.receive(p,UUID.fromString(raw.substring(0,split)),JourneySlip.parse(raw.substring(split+1)));
            }
            ReturnOrder.Line line=null;
            if(verb.equals("release") && raw.length()>36 && raw.charAt(36)=='_'){
                line=ReturnOrder.Line.valueOf(raw.substring(37));
                raw=raw.substring(0,36);
            }
            var token=UUID.fromString(raw);
            if(!token.toString().equals(raw))throw new IllegalArgumentException();
            if(verb.equals("split")){
                var order=ReturnOrder.requireCurrent(data,owner,token);
                var options=Component.literal("只取消选中类别的待收量，已收记录保留。");
                for(var part:ReturnOrder.Line.values())if(!part.amount(order.left()).empty())
                    options.append(action("撤"+part.label,"trip release "+token+"_"+part.name()));
                p.sendSystemMessage(options);
                return 1;
            }
            if(verb.equals("release")){
                if(!ReturnOrder.cancel(data,owner,token,line))throw new IllegalArgumentException();
                SupplyRefill.disarm(p);
                var what=line==null?"全部余单":line.label;
                p.sendSystemMessage(Component.literal("已取消"+what+"跟踪和本次开箱许可。实物仍在原处，机械配送请另行撤回。")
                    .append(action("重算快补","trip log")));
                return 1;
            }
            if(!enabled())throw new IllegalArgumentException();
            var offer=offers.take(owner,token,now());
            var route=offer.slip().resolve(data,owner);
            var j=route.trip();
            var need=SupplyRefill.demand(p,j.mode(),j.extended(),route.focus(),false,DepartureBag.personal(p,j.mode()),offer.slip());
            var order=offer.confirm(data,owner,need);
            SupplyRefill.disarm(p);
            p.sendSystemMessage(Component.literal("已跟踪 "+ResupplyPlan.list(order.left())+"。请把到货拆入「远征补给」桶。未锁货，未向机器下单。")
                .append(action("查余单","trip log")).append(release(order)));
            return 1;
        }catch(RuntimeException | LinkageError stale){
            return fail(p,"这批货已变化、已跟踪或已过期。请重新盘点或用 /mozu trip log 核对。");
        }
    }
    private static MutableComponent release(ReturnOrder order){return action("取消余单","trip release "+order.revision());}
    static Stock status(ServerPlayer p,MutableComponent text,JourneyBook book,Focus focus,Stock quick){
        if(!enabled() || p.getAbilities().instabuild)return quick;
        var order=ReturnOrder.current(ledger(p),book,focus);
        if(order==null){
            if(!quick.empty() && !pending(p))text.append(action("查在途","depot plan trip "+new StationTrip(book.mode(),book.extended()).key()));
            return quick;
        }
        var claim=order.claim(quick);
        if(!order.received().empty())text.append(" · 已领 "+ResupplyPlan.list(order.received()));
        if(!order.left().equals(claim) || pending(p))text.append(" · 待收 "+ResupplyPlan.list(order.left()));
        if(claim.empty())text.append("（暂不用领，已手取可撤单）");
        else if(!pending(p)){
            var slip=new JourneySlip(book.key(),true,claim);
            text.append(action("开桶收货 "+ResupplyPlan.list(claim),"trip receive "+order.revision()+"_"+slip.code()));
        }
        if(Arrays.stream(ReturnOrder.Line.values()).filter(part->!part.amount(order.left()).empty()).count()>1)
            text.append(action("分项撤单","trip split "+order.revision()));
        text.append(release(order));
        return order.extra(quick);
    }

    record Match(JourneyBook book,Focus focus,Stock quick,ReturnOrder order,StationSupply.Prepared prepared,Map<String,Integer> surplus){
        Match(JourneyBook book,Focus focus,Stock quick,ReturnOrder order){
            this(book,focus,quick,order,StationSupply.Prepared.NONE,Map.of());
        }
        Match(JourneyBook book,Focus focus,Stock quick,ReturnOrder order,StationSupply.Prepared prepared){
            this(book,focus,quick,order,prepared,Map.of());
        }
        Stock waiting(){return order==null?NONE:order.left();}
        void show(ServerPlayer p,Map<String,Integer> sealed,Stock loose){
            offers.forget(p.getUUID());
            var packed=ReturnOrder.finished(book.mode(),sealed,quick);
            if(order!=null){
                var amounts=order.view(quick,loose,packed);
                var text=Component.literal("余单核对");
                if(!amounts.loose().empty())text.append(" · 桶内成品 "+ResupplyPlan.list(amounts.loose()));
                if(!amounts.sealed().empty())text.append(" · 待拆 "+ResupplyPlan.list(amounts.sealed()));
                if(!amounts.unseen().empty())text.append(" · 未见 "+ResupplyPlan.list(amounts.unseen()));
                if(!amounts.deferred().empty())text.append(" · 暂不用领 "+ResupplyPlan.list(amounts.deferred()));
                p.sendSystemMessage(text.append("。仅作对照，移入「远征补给」桶后再收货。")
                    .append(action("关箱查余单","trip log")).append(release(order)));
            }
            var count=ReturnOrder.increase(packed,loose,waiting(),quick);
            if(count.empty())return;
            var slip=new JourneySlip(book.key(),true,count);
            var offer=offers.preview(p.getUUID(),slip,focus,now(),loaded.taskMinutes(),order==null?null:order.revision());
            p.sendSystemMessage(Component.literal((order==null?"同程封包 · ":"新增待收 · ")+ResupplyPlan.list(count)+"。仅跟踪分给自己的成品，关箱后 "+loaded.taskMinutes()+" 分钟内确认。")
                .append(action(order==null?"跟踪这批":"只加差额","trip track "+offer.id())));
        }
    }
    static Match match(ServerPlayer p,StationTrip job,DepartureBag bag){
        if(job==null || job.mode()==null || !enabled() || !JourneyLog.eligible(p) || p.getAbilities().instabuild)return null;
        var data=ledger(p);
        if(data==null || data.contains(JourneyBook.LIVE) || !data.contains(JourneyBook.LAST))return null;
        var j=JourneyBook.get(data,p.getUUID(),true);
        if(j.mode()!=job.mode() || j.extended()!=job.extended())return null;
        var notes=TravelRecord.find(data,j,true);
        if(notes==null || !TravelDesk.accepts(j.mode(),notes.focus()))return null;
        var plan=PackingPlan.inspect(p,j.mode(),j.extended(),notes.focus());
        var base=HaulBag.collect(p,null,plan,bag);
        var supply=HaulBag.supplies(p,plan,bag,base);
        var bill=JourneyBalance.plan(j,bag,supply);
        return new Match(j,notes.focus(),bill.quick(),ReturnOrder.current(data,j,notes.focus()),new StationSupply.Prepared(
            ResupplyIntent.min(supply.make(),supply.target().missing(supply.ready())),
            StationSupply.protectedStock(base.planner()),supply.order().assigned.get(0)),Map.copyOf(base.planner().ordinary()));
    }
}
