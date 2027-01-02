package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.MidDesk.*;
import static dev.expedition.exchange.MidPlan.*;
import static dev.expedition.exchange.WorkFloor.Level;

final class WorkshopDesk {
    private WorkshopDesk(){}
    static String path(Way way,FieldRation target){
        return "path mid "+way.key()+(target==null?"":" "+target.mode.key());
    }
    static void show(ServerPlayer p,Stock stock,List<Quote> choices,Set<String> pending,boolean base,boolean extra,FieldRation target){
        var q=best(choices);
        var plan=new WorkshopPrep(stock,new WorkshopRecipes(p,stock)::find);
        var next=WorkshopNext.choose(stock,choices,pending,base,plan);
        if(next==null)return;
        var shown=next.other()==null?q:next.other();
        String page=path(q.way(),target);
        var head=Component.literal(q.way().title+" · "+q.earned()+"/"+q.size()+
                (extra&&q.way()!=Way.BASE?" · 选做":"")).withStyle(ChatFormatting.GOLD);
        if(q.meal()!=null)head.append(" · "+q.meal().mode.title);
        WorkshopFlow.link(p,head,shown,target);
        p.sendSystemMessage(hover(head,summary(shown).append(MidView.locations(stock,shown)))
            .append(action("重查",page)).append(action("全清单",page+" more")).append(action("换路线","path mid")));
        switch(next.kind()){
            case MERGE -> p.sendSystemMessage(Component.literal("先把 4 个稳定织物合到一格，再与暗金属锭一起放进主背包。"));
            case RECORD -> p.sendSystemMessage(pending.contains("materials")?
                Component.literal("材料已齐。把 4 个稳定织物放在一格，与暗金属锭同时放在主背包。"):
                Component.literal("已有 ").append(name(next.item())).append("，拿到主背包核对进度，不必重做。"));
            case EAT -> p.sendSystemMessage(WorkshopFlow.eat(p,FieldRation.of(next.item())));
            case TABLE -> p.sendSystemMessage(Component.literal("附近已有 ").append(name(next.item()))
                .append("。先核对能否取用，摆好的工台不算持有登记。"));
            case BASE -> p.sendSystemMessage(Component.literal("先登记成熟产线，再用其中的稳定织物做珍珠。").append(action("查产线","path mid base")));
            case CHECK -> p.sendSystemMessage(Component.literal("暂未核到可做的步骤，请看全清单中的条件。"));
            case FETCH -> {
                var line=Component.literal("先补 ").append(name(next.item())).append(" ×"+next.count()+"  "+WorkshopNext.source(next.item()));
                if(q.meal()!=null&&next.item().equals(q.meal().food))line.append(action("查行粮","food "+q.meal().mode.key()));
                p.sendSystemMessage(line);
            }
            case PREPARE -> {
                var prep=next.prep();
                var route=prep.route();
                if(prep.shortBatch()){
                    String key=prep.gap().keySet().iterator().next();
                    var line=Component.literal("凑一批还差 ").append(bill(prep.gap()));
                    if(route.mb()>0)line.append("，另备"+route.liquid()+" "+route.mb()+" mB");
                    line.append(" → ").append(name(route.output())).append(" ×"+route.yield());
                    p.sendSystemMessage(line);
                    p.sendSystemMessage(Component.literal(prep.site().station()+MidView.where(prep.site())+"  "+WorkshopNext.source(key))
                        .append("  补").append(name(prep.goal())).append("用"));
                    break;
                }
                var cost=bill(prep.costs());
                if(route.mb()>0){
                    if(!route.inputs().isEmpty())cost.append("、");
                    cost.append(route.liquid()+" "+(route.mb()*prep.runs())+" mB");
                }
                var why=Component.literal(next.other()==null?"为补 ":"换用"+method(shown)+"，先补 ").append(name(prep.goal()));
                if(prep.goal().equals("#forge:stripped_logs"))why.append(" · 同收木屑 ×"+prep.made());
                if(prep.made()<prep.wanted())why.append(" · 先做一部分");
                instruction(p,prep.site(),cost,route.output(),prep.made(),why);
            }
            case MAKE,SUBSTITUTE -> {
                var step=next.job();
                var job=step.job();
                var cost=new LinkedHashMap<String,Integer>();
                job.bill().forEach((id,n)->cost.put(id,n/job.runs()*step.runs()));
                var why=Component.literal(next.kind()==WorkshopNext.Kind.SUBSTITUTE?"换个做法 ":"");
                if(job.product().equals(MidGoods.CASING))why.append("手持黄铜锭对去皮木料使用");
                if(job.product().equals(MidGoods.PRINT))why.append("先查台内有无蓝图");
                if(next.kind()==WorkshopNext.Kind.SUBSTITUTE)why.append(method(shown));
                if(step.runs()<job.runs())why.append(" 分批做 "+step.runs()+"/"+job.runs());
                instruction(p,step.site(),bill(cost),job.product(),step.runs()*(job.station().equals(MidGoods.MIX_LINE)?2:1),why);
            }
        }
        if(next.kind()==WorkshopNext.Kind.FETCH||next.kind()==WorkshopNext.Kind.CHECK||
            next.job()!=null&&next.job().site().level().compareTo(Level.VERIFY)>0||
            next.prep()!=null&&(next.prep().shortBatch()||next.prep().site().level().compareTo(Level.VERIFY)>0))
            MidCounter.hint(p,stock,q,pending,base);
    }
    private static void instruction(ServerPlayer p,WorkFloor.Site site,MutableComponent cost,String output,int count,MutableComponent why){
        String prefix=switch(site.level()){
            case READY -> "现料可做";
            case VERIFY -> "先核对";
            case ADJUST -> "先调整";
            case PLACE -> "先摆放";
            case FIND -> "先找";
        };
        var line=Component.literal(prefix+" · "+site.station()+MidView.where(site))
            .withStyle(site.level()==Level.READY?ChatFormatting.GREEN:ChatFormatting.YELLOW);
        if(!why.getString().isEmpty())line.append(" · ").append(why);
        p.sendSystemMessage(line);
        p.sendSystemMessage(cost.append(" → ").append(name(output)).append(" ×"+count));
    }
}
