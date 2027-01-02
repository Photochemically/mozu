package dev.expedition.exchange;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.MidDesk.*;
import dev.expedition.exchange.WorkFloor.Level;

/** One compact suggestion. Even the refresh button only requests a new read. */
final class WorkDesk {
    private WorkDesk(){}
    static MutableComponent link(SupplyJob job){return action("下一步",job.command()+" next");}
    private static String instruction(WorkOrder.Action step){
        if(!step.gap().isEmpty())return "先备料";
        return switch(step.site().level()){
            case READY -> "下一步";
            case VERIFY -> "先确认";
            case ADJUST -> "先调整";
            case PLACE -> "先摆放";
            case FIND -> "找工位";
        };
    }

    // A follow-up stays on one suggestion. Recipe quantities and warnings are still accessible.
    static boolean finished(SupplyJob job,WorkOrder order){
        return !job.forge() && order.registered() && order.best()==null;
    }
    static MutableComponent brief(ServerPlayer p,SupplyJob job,WorkOrder order,SourceBill quote){
        var a=order.best();
        if(a==null){
            if(finished(job,order))
                return Component.literal("本次研习已完成").append(Exchange.rewardLink(p,"master")).append(StudyUseDesk.link());
            String why=!quote.missing().isEmpty()?"仍缺 "+quote.missing().size()+" 种材料":
                    quote.manual()>0?"还需手动选料":"暂无待加工批次";
            return Component.literal(why).append(SourceDesk.link(job));
        }
        if(a.held())return Component.literal("待登记 · ").append(name(a.product()))
                .append("，请重新拿入背包").append(link(job));
        var site=a.site();
        var row=Component.literal(instruction(a)+" · ");
        if(!a.gap().isEmpty())row.append(bill(a.gap()));
        else row.append(site.station()+(site.pos()==null?"":"（"+site.pos().directions()+"）"));
        row.append(" → ").append(name(a.product())).append(a.quantity());
        var tip=Component.literal(a.inputs().isEmpty()?"核对书架原料格":"每批放 ");
        if(!a.inputs().isEmpty())tip.append(bill(a.inputs()));
        if(!site.reason().isEmpty())tip.append("\n"+site.reason());
        if(!a.note().isEmpty())tip.append("\n"+a.note());
        tip.append("\n未查机内物品、占用或后续供能。");
        return row.withStyle(s->s.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,tip)))
                .append(action("明细",job.command()+" next"));
    }

    static void show(ServerPlayer p,SupplyJob job,WorkOrder order,SourceBill quote){
        show(p,job,order,quote,false);
    }
    static void show(ServerPlayer p,SupplyJob job,WorkOrder order,SourceBill quote,boolean inList){
        var step=order.best();
        var nav=action("重查",job.command()+" next");
        if(!inList){
            nav.append(SourceDesk.link(job));
            if(step!=null)nav.append(SourceDesk.followLink(p,job));
        }
        if(quote.missing().containsKey(ForgePlan.MECHANISM) && job.forge())
            nav.append(action("查装配",SupplyJob.forge(job.scope(),job.extra()).path()+" assembly"));
        if(step==null){
            if(finished(job,order)){
                p.sendSystemMessage(brief(p,job,order,quote));
                return;
            }
            if(inList)return;
            String hint=!quote.missing().isEmpty()?"先补现货缺口":quote.manual()>0?"按附加目标选料":
                    job.forge()?"暂无待加工批次，核对维修与附加目标":"本次研习无需再制作";
            var row=Component.literal(hint);
            if(!quote.missing().isEmpty())row.append(" ").append(bill(quote.missing()));
            p.sendSystemMessage(row.append(action("明细",job.detail())).append(nav));
            return;
        }
        if(step.held()){
            p.sendSystemMessage(Component.literal("先登记 · ").append(name(step.product())).append("　"+step.note()).append(nav));
            return;
        }
        var site=step.site();
        boolean missing=!step.gap().isEmpty();
        boolean ready=!missing && site.level()==Level.READY;
        String instruction=instruction(step);
        var tip=Component.literal("按本次背包和周围各方向 4 格内的已加载工位估算。\n未查机内物品、占用或后续供能。");
        if(!step.inputs().isEmpty())tip.append("\n每批 ").append(bill(step.inputs()));
        var row=Component.literal(instruction+" · "+site.station()+(site.pos()==null?"":"（"+site.pos().directions()+"）"))
                .withStyle(s->s.withColor(ready?ChatFormatting.GREEN:ChatFormatting.GOLD)
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,tip)));
        row.append(" → ").append(name(step.product())).append(step.quantity());
        p.sendSystemMessage(row);
        var detail=Component.empty();
        if(missing){
            detail.append("这批还缺 ").append(bill(step.gap()));
            if(!inList)for(var stop:SourceMap.rank(step.gap()))if(stop.kit()!=null){
                var clue=Component.literal(" · "+stop.place().title).withStyle(s->s.withHoverEvent(
                        new HoverEvent(HoverEvent.Action.SHOW_TEXT,Component.literal(stop.place().hint))));
                if(!stop.chances().isEmpty() || !stop.drops().isEmpty())clue.append("（看掉落）");
                detail.append(clue);
                break;
            }
        }
        else if(!step.inputs().isEmpty())detail.append("每批放 ").append(bill(step.inputs()));
        else detail.append("按书架原料格核对药水与标签").append(action("书架","shelves sightshelf_t2"));
        if(!site.reason().isEmpty())detail.append(" · "+site.reason());
        if(!step.note().isEmpty())detail.append(" · "+step.note());
        p.sendSystemMessage(detail.append(nav));
    }
}
