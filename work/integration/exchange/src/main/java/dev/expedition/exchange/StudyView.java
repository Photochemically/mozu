package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.MidDesk.*;
import static dev.expedition.exchange.MasterGoods.*;
import static dev.expedition.exchange.StudyRoute.*;

/** Render only on an explicit query. All links re-evaluate the player's current stock. */
final class StudyView {
    private StudyView(){}
    static void care(ServerPlayer p,Map<String,Integer> urgent,Map<String,Integer> conflict,boolean limited){
        if(urgent.isEmpty()&&conflict.isEmpty()&&!limited)return;
        var line=Component.empty().withStyle(ChatFormatting.YELLOW);
        if(!urgent.isEmpty())line.append("急修留出 ").append(bill(new TreeMap<>(urgent)));
        if(!conflict.isEmpty())line.append(urgent.isEmpty()?"与日常维修共用 ":" · 日常维修也用 ")
            .append(bill(new TreeMap<>(conflict)));
        if(limited)line.append(" 部分维修待核");
        p.sendSystemMessage(hover(line,Component.literal("耐久剩两成及以下，按当前可分配的普通维修料预留。其余磨损只提示竞争。以太组合已核价的部位不重复留料。"))
                .append(action("查维修","service set details")));
    }
    static Map<String,Integer> intermediates(MasterPlan.Plan plan){
        var used=new TreeMap<String,Integer>();
        for(String id:List.of(START,SLATE,BLANK,FIBER,MidGoods.FABRIC_ID)){
            int n=plan.input().getOrDefault(id,0)-plan.missing().getOrDefault(id,0);
            if(n>0)used.put(id,n);
        }
        return used;
    }
    static MutableComponent workshop(SupplyJob job,Map<String,Integer> committed,Feed supply){
        var head=Component.literal(job.title()+" · 原组合留料 "+committed.size()+" 种");
        if(!supply.smelt().isEmpty())head.append(" · 先炼矿");
        if(!supply.missing().isEmpty())head.append(" · 加工还缺 "+supply.missing().size()+" 种");
        var hint=Component.literal("以下清单只列研习追加项，未实际扣料。");
        if(!committed.isEmpty())hint.append("\n已为原组合留出 ").append(bill(new TreeMap<>(committed)));
        if(!supply.smelt().isEmpty())hint.append("\n原组合先用原矿 ").append(bill(supply.smelt())).append("，燃料另备");
        if(!supply.missing().isEmpty())hint.append("\n原组合加工仍缺 ").append(bill(supply.missing()));
        if(!job.extra().isEmpty())hint.append("\n附加目标的余缺另见原组合。");
        return hover(head.append("（悬停）"),hint);
    }
    static Component state(Cost c){
        var q=c.plan();
        if(q.done())return Component.literal("已登记").withStyle(ChatFormatting.GREEN);
        if(!q.held().isEmpty()&&q.steps().isEmpty()&&c.shortage().isEmpty())
            return Component.literal("先拿入背包").withStyle(ChatFormatting.AQUA);
        var out=Component.literal(c.shortage().isEmpty()?"用料有着落":"缺 "+c.shortage().size()+" 种");
        if(!c.smelt().isEmpty())out.append(" · 先炼矿");
        if(c.barriers()>0)out.append(" · 调整 "+c.barriers()+" 处工位");
        else if(c.pendingChecks()>0)out.append(" · 核对工况");
        return out.withStyle(c.gaps()==0?ChatFormatting.AQUA:ChatFormatting.YELLOW);
    }
    static List<List<MasterPlan.Step>> visits(MasterPlan.Plan plan,WorkFloor floor){
        var out=new ArrayList<List<MasterPlan.Step>>();
        WorkFloor.Site prev=null;
        for(var step:plan.steps()){
            var site=station(step,floor);
            if(!site.equals(prev))out.add(new ArrayList<>());
            out.get(out.size()-1).add(step);
            prev=site;
        }
        return out;
    }
    static MutableComponent describe(Cost cost,WorkFloor floor,boolean full){
        var plan=cost.plan();
        var out=Component.empty();
        if(full&&!plan.input().isEmpty())out.append("工序用料 ").append(bill(plan.input())).append("\n");
        if(!cost.smelt().isEmpty())out.append("原矿可抵缺锭 ").append(bill(cost.smelt())).append("，另备燃料\n");
        if(!cost.shortage().isEmpty())out.append("还需外找 ").append(bill(cost.shortage())).append("\n");
        if(full&&!cost.tradeoff().isEmpty())out.append("与日常维修共用 ").append(bill(cost.tradeoff())).append("\n");
        for(var group:visits(plan,floor)){
            var at=station(group.get(0),floor);
            out.append(at.station()+(at.pos()==null?"":"（"+at.pos().directions()+"）"));
            for(var step:group)out.append(" → ").append(name(step.product())).append(" ×"+step.units());
            if(!at.reason().isEmpty())out.append(" · "+at.reason());
            out.append("\n");
        }
        if(plan.lava()>0)out.append("另备熔岩 "+plan.lava()+" mB，未查储罐。\n");
        return out.append("主背包现货只计一次。工位以附近已加载区域为准。");
    }
    static Component link(ServerPlayer p,MidPlan.Stock current){
        if(!MasterDesk.available(p))return action("高阶补给","rewards master");
        var line=Component.literal("接着看").append(action("高阶研习","path master"));
        if(Exchange.rewardState(p,"master")!=Claims.Status.LOCKED)return line;
        var items=new TreeMap<String,Integer>();
        for(var id:List.of(FIBER,SLATE,BLANK,START,MidGoods.FABRIC_ID,MidGoods.THREAD))
            if(current.has(id))items.put(id,current.count(id));
        if(!items.isEmpty())line.append(" · 随身已有 "+items.size()+" 种可衔接材料");
        if(ForgeGuide.available(p))line.append(action("装备补缺","forge fill routes"));
        return items.isEmpty()?line:hover(line,Component.literal("随身含副手，正式清单另扣维修与工坊留料。\n").append(bill(items)));
    }
    static MutableComponent branches(ServerPlayer p,SupplyJob base){
        var row=Component.empty();
        var tracks=MasterDesk.enabled(Exchange.catalog());
        for(var t:tracks)row.append(action(t.title,base.study(t.command()).path()));
        if(tracks.size()>1)row.append(action("两路合算",base.study().path()));
        return row;
    }
}
