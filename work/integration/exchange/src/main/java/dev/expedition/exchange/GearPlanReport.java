package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.GearDecision.*;
import static dev.expedition.exchange.GearPlanScan.*;
import static dev.expedition.exchange.GearPlanMenu.Query;
import static dev.expedition.exchange.PartFitPlan.Input;

/** A failed recipe invalidates only the part branch. No score converts effects or materials into levels. */
final class GearPlanReport {
    private GearPlanReport(){}
    private static void say(ServerPlayer p,String text){p.sendSystemMessage(Component.literal(text));}
    private static void caution(ServerPlayer p,String text){
        p.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.GOLD));
    }
    private static void line(GearPlanScan scan,Choice choice,boolean details){
        var player=scan.scan.player;
        var facts=choice.facts();
        var plan=choice.bill().plan();
        var shelf=choice.bill().shelf();
        var item=choice.frame().at(scan.target);
        var wear=choice.wear();
        var header=Component.literal(facts.way().label+" · ").withStyle(ChatFormatting.AQUA)
            .append(item.getItem().getDescription());
        var targetRow=row(plan,RepairWatch.place(scan.target));
        if(wear!=null)header.append(" "+wear.left()+" → "+(choice.after()<0?"待核":choice.after())+"/"+wear.max());
        if(!details && targetRow!=null)header.append(targetRow.splitNote());
        if(item.isEnchanted())header.append(" · 附魔");
        if(item.getTag()!=null && item.getTag().contains("affix_data"))header.append(" · 神化");
        player.sendSystemMessage(header);
        if(facts.way()!=Way.KEEP){
            String changed=upgrades(scan.original.getTag(),item.getTag());
            if(!changed.isEmpty())caution(player,changed+(facts.way()==Way.SWAP?
                "与备品不同，旧件的强化不会转移。":"与换件前不同，取件前请核对。"));
        }
        var status=LoadoutCost.status(plan);
        if(!facts.complete() && plan.unresolved()==0 && plan.missing()==0)status+=" · 有未计项";
        var fees=choice.fees();
        if(fees.visits()>0)status+=" · 备齐后 "+LoadoutCost.price(fees,scan.points,scan.free);
        else if(facts.complete())status+=" · 无需上砧";
        if(!scan.free && player.experienceLevel<fees.peak())status+=" · 未达最高等级门槛";
        if(!facts.reserve().spared())status+=" · 动用"+facts.reserve().text();
        if(plan.limited())status+=" · 部分分法";
        say(player,"整套 · "+status);
        var changes=choice.changes();
        for(var delta:changes.stream().limit(details?Long.MAX_VALUE:2).toList()){
            if(delta.lost())caution(player,delta.text());else say(player,delta.text());
        }
        if(!details && changes.size()>2)say(player,"另有 "+(changes.size()-2)+" 项效果变化，点明细查看。");
        if(targetRow!=null && targetRow.draws().isEmpty()){
            String info=shelf.details.getOrDefault(targetRow.job().place(),"");
            caution(player,"原定部位没有可用维修路线。"+info);
        }
        if(plan.rows().stream().anyMatch(r->r.draws().stream().anyMatch(RepairRoster.Draw::waitForFullStack)))
            caution(player,"原生维修缺料，暂按备齐再上砧计算耐久。");
        for(var note:shelf.notes)caution(player,note);
        if(!details){
            if(plan.missing()>0){
                var gap=Component.literal("缺料");
                plan.needs().forEach((s,n)->{if(n.missing()>0)gap.append(" · ").append(RepairDesk.name(s)).append(" ×"+n.missing());});
                player.sendSystemMessage(gap.withStyle(ChatFormatting.GOLD));
            }
            return;
        }
        var view=SilentParts.inspect(item,true);
        if(view!=null)say(player,GearRepair.quality(item)+" · "+PartGuide.label(view.layout())+" · "+PartGuide.stats(view));
        if(facts.way()!=Way.KEEP)GearFeedback.previewSlot(player,scan.target,scan.original,item);
        say(player,"配装 · "+SuitGuide.summary(choice.equipped().suit()));
        for(var row:plan.rows()){
            var step=Component.literal(row.job().place()+" · "+row.job().left()+" → "+row.advised()+"/"+row.job().max()+row.splitNote());
            if(row.draws().isEmpty())step.append(" · 余量待核");
            for(var draw:row.draws()){
                step.append(" · "+draw.step().method().label+" ").append(RepairDesk.name(draw.step().material()));
                if(!draw.step().material().kit())step.append(" "+draw.allocated()+"/"+draw.step().units());
            }
            player.sendSystemMessage(step.withStyle(ChatFormatting.GRAY));
        }
    }
    private static void delta(ServerPlayer p,Choice keep,Choice other){
        var changes=LoadoutReview.materials(keep.bill().plan(),other.bill().plan());
        if(changes.isEmpty())return;
        say(p,"整套维修用料 · 修原件 → "+other.facts().way().label);
        LoadoutCost.materials(p,changes);
    }
    private static void fitting(ServerPlayer p,Fitting fit,boolean automatic,boolean details){
        say(p,(automatic?"部件示例":"指定部件")+" · "+String.join(" ＋ ",
            fit.plan().inputs().stream().map(PartFit::position).toList())+"（各一件）");
        if(!details)return;
        FitReceipt.diff(p,fit.old(),fit.now(),true);
        var line=Component.literal("工作台余件 · "+(fit.result().returns().isEmpty()?"无":"暂不计入库存"));
        for(var stack:fit.result().returns()){
            var part=SilentParts.loose(stack);
            line.append(" ").append(part==null?Component.empty().append(stack.getItem().getDescription()):
                Component.literal(part.label())).append(" ×"+stack.getCount());
        }
        p.sendSystemMessage(line);
    }
    static int show(GearPlanScan scan,Query request,boolean details,boolean mark){
        var p=scan.scan.player;
        var place=RepairWatch.place(scan.target);
        int spare=scan.spare(request.spare());
        var keep=scan.assess(Way.KEEP,-1,null);
        var choices=new ArrayList<Choice>();
        choices.add(keep);
        say(p,place+" · "+(scan.mix?"含替代料":"普通维修料")+" · 耐久按现有材料，经验按备齐后");
        if(scan.held)say(p,"三案都先试穿主手防具，原防具回主手，仍计入维修。");
        line(scan,keep,details);
        Choice fitted=null;
        Fitting fit=null;
        List<Input> inputs=List.of();
        if(scan.view!=null){
            try{
                inputs=scan.select(request.first(),request.second());
                fit=scan.fit(inputs);
                if(fit!=null)fitted=scan.assess(Way.FIT,-1,fit);
            }catch(RuntimeException invalid){fit=null;}
        }
        if(fitted!=null){
            choices.add(fitted);
            fitting(p,fit,request.first()==0,details);
            line(scan,fitted,details);
            if(details)delta(p,keep,fitted);
        }else if(scan.view==null)say(p,PartFit.enabled()?"换部件 · 原件不支持或暂不可试装。":"换部件 · 部件试装未启用。");
        else if(request.first()==0 && inputs.isEmpty())say(p,scan.parts.isEmpty()?"换部件 · 没有可选部件。":"换部件 · 没有专长提升示例，可手选。");
        else caution(p,"换部件 · 位置、部位或原配方未通过核对，请重选。");
        if(spare<0)say(p,request.spare()==0?"换整件 · 没有同类可用备品。":"换整件 · 指定格已变化或不可用，请重选。");
        else{
            var swap=scan.assess(Way.SWAP,spare,null);
            choices.add(swap);
            var pick=new LoadoutFrame.Pick(spare,scan.target);
            say(p,(request.spare()==0?"按耐久比例选例":"指定备品")+" · "+pick.position()+" #"+pick.number()+
                (spare==scan.start.selected() || spare==LoadoutFrame.OFFHAND?"，旧件回到手中仍计维修。":"，旧件回背包。"));
            line(scan,swap,details);
            if(details)delta(p,keep,swap);
        }
        var facts=choices.stream().map(Choice::facts).toList();
        var color=facts.stream().anyMatch(Facts::complete)?ChatFormatting.GREEN:ChatFormatting.GOLD;
        for(var hint:hints(facts,scan.points,scan.free))p.sendSystemMessage(Component.literal(hint).withStyle(color));
        var ready=choices.stream().filter(c->c.facts().complete()).toList();
        if(ready.size()>1)for(var a:ready){
            var saved=ready.stream().filter(b->lighter(a.bill().plan(),b.bill().plan())).map(Choice::facts).toList();
            if(!saved.isEmpty())say(p,a.facts().way().label+"比"+names(saved)+"少用维修料，不含换入的部件或备品。");
        }
        if(choices.stream().anyMatch(c->c.bill().shelf().silent))
            say(p,"寂静装备每件只估一次维修，未修满的部分需另查。");
        var explicit=new Query(request.target(),spare<0?request.spare():spare+1,
            fitted!=null?inputs.get(0).number():request.first(),
            fitted!=null?(inputs.size()>1?inputs.get(1).number():0):request.second());
        String cmd=explicit.mode(scan.mix);
        var choose=action("换部位",GearPlanMenu.ROOT);
        if(!scan.spares.isEmpty())choose.append(action("选备品",cmd+" spare 1"));
        if(scan.view!=null && !scan.parts.isEmpty()){
            choose.append(action("选部件",cmd+" part 1"));
            if(explicit.first()>0 && explicit.second()==0)choose.append(action("加一件",cmd+" plus 1"));
        }
        choose.append(action(scan.mix?"普通料":"比较替代",explicit.mode(!scan.mix)+(details?" details":"")));
        choose.append(action(details?"简表":"明细",cmd+(details?"":" details")));
        p.sendSystemMessage(choose);
        if(GearReceipt.enabled()){
            var links=action("记下维修",new Query(request.target(),0,0,0).mode(scan.mix)+" repair");
            if(spare>=0)links.append(action("记下整件替换",new Query(request.target(),spare+1,0,0).mode(scan.mix)+" replace"));
            p.sendSystemMessage(links);
            GearReceipt.link(p);
        }
        if(mark && fitted==null){
            caution(p,"本次未记录。原有试装记录不变。");
            return 0;
        }
        if(mark){
            scan.remember(fitted,fit);
            p.sendSystemMessage(Component.literal("记下了本次换件方案。按上方顺序换件，取出后先核对再维修。")
                .append(action("核对成品","gear fit check")));
        }else if(fitted!=null)p.sendSystemMessage(action("记下换件方案",cmd+" mark"));
        p.sendSystemMessage(Component.literal("分开试算，例子不代表最优。仅比较已有物品，不含购置成本。每次点击重读当前格。")
            .withStyle(ChatFormatting.GRAY));
        return 1;
    }
}
