package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidDesk.*;
import static dev.expedition.exchange.MidPlan.*;
import static dev.expedition.exchange.MidWorkshop.*;

final class MidView {
    private MidView(){}
    private static String where(WorkFloor.Site site){
        if(site==null)return "";
        return (site.pos()==null?"":"（"+site.pos().directions()+"）")+(site.reason().isEmpty()?"":" · "+site.reason());
    }
    static Component locations(Stock s,Quote q){
        return locations(s.sites(),q);
    }
    static Component locations(Map<String,WorkFloor.Site> sites,Quote q){
        var info=Component.empty();
        for(var group:visits(q.jobs())){
            var id=group.get(0).station();
            String where=where(site(sites,q.jobs(),id));
            if(!where.isEmpty())info.append("\n").append(name(id)).append(where);
        }
        return info;
    }
    static void steps(ServerPlayer p,Stock s,Quote q,Set<String> pending,boolean baseDone){
        var ready=held(s,q,pending);
        var first=first(s,q,baseDone);
        if(!ready.isEmpty()){
            var note=Component.literal("已有 ").withStyle(ChatFormatting.GREEN);
            for(int i=0;i<ready.size();i++){
                if(i>0)note.append("、");
                note.append(name(ready.get(i)));
            }
            if(ready.stream().anyMatch(i->FieldRation.of(i)==null)&&(!pending.contains("materials")||s.biggestFabric()>=4))
                note.append(" · 拿到主背包核对进度");
            p.sendSystemMessage(note);
        }
        if(first!=null){
            var job=first.job();
            var site=first.site();
            String advice=switch(site.level()){
                case PLACE->"先摆放"+site.station();
                case ADJUST->"先调整"+site.station();
                case FIND->"先找"+site.station();
                case VERIFY->"核对工位后可做";
                case READY->"现料先做";
            };
            var line=Component.literal(advice+" · ").withStyle(site.level()==WorkFloor.Level.READY?
                    ChatFormatting.GREEN:ChatFormatting.YELLOW).append(name(job.product()));
            if(first.runs()<job.runs())line.append(" · 先做 "+first.runs()+"/"+job.runs()+" 批");
            p.sendSystemMessage(line);
        }
        if(pending.contains("table")&&!s.has(CUTTER)&&!s.has(SALVAGE)&&(s.sees(CUTTER)||s.sees(SALVAGE))){
            p.sendSystemMessage(Component.literal("附近已有 ").append(name(s.sees(CUTTER)?CUTTER:SALVAGE))
                .append("。可先核对能否使用，摆好的工台不算持有登记。"));
        }
        for(var group:visits(q.jobs())){
            var id=group.get(0).station();
            var site=site(s.sites(),q.jobs(),id);
            var line=Component.literal("· ").append(name(id));
            if(site!=null&&site.pos()!=null)line.append("（"+site.pos().directions()+"）");
            var tip=Component.empty();
            for(var job:group){
                line.append(" → ").append(name(job.product())).append(" ×"+(id.equals(MIX_LINE)?2:job.runs()));
                if(!tip.getSiblings().isEmpty())tip.append("\n");
                tip.append(name(job.product())).append(" 用 ").append(bill(job.bill()));
            }
            if(site!=null&&!site.reason().isEmpty())line.append(" · "+site.reason());
            p.sendSystemMessage(hover(line,tip));
        }
    }
}
