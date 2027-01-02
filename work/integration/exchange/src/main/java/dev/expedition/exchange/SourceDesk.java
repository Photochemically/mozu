package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.MidDesk.bill;
import static net.minecraft.commands.Commands.literal;

/** No scheduled work. Re-read recipes, personal progress and physical stock on request. */
final class SourceDesk {
    private SourceDesk(){}
    static MutableComponent link(SupplyJob job){return action("缺料与去处",job.command()+" list");}
    static LiteralArgumentBuilder<CommandSourceStack> commands(SupplyJob goal){
        var root=branch("source",goal);
        if(goal.forge() && !goal.research())root.then(branch("parts",goal.components(true)));
        return root;
    }
    private static LiteralArgumentBuilder<CommandSourceStack> branch(String word,SupplyJob goal){
        var root=literal(word).executes(c->run(c.getSource().getPlayerOrException(),goal,"show"));
        for(String op:List.of("check","take","pin","next","list"))
            root.then(literal(op).executes(c->run(c.getSource().getPlayerOrException(),goal,op)));
        return root;
    }
    static LiteralArgumentBuilder<CommandSourceStack> next(){
        return literal("next").executes(c->{
            var p=c.getSource().getPlayerOrException();
            try{
                var job=SupplyJob.read(ledger(p),p.getUUID());
                if(job!=null)return run(p,job,"next",true);
            }catch(IllegalArgumentException changed){return fail(p,"个人材料目标待核，请查看 /mozu trip source。");}
            p.sendSystemMessage(Component.literal("先选目标，点「记为目标」开启取件核对。").append(action("选目标","trip source")));
            return 1;
        }).then(literal("pause").executes(c->WorkFollow.pause(c.getSource().getPlayerOrException())));
    }
    static LiteralArgumentBuilder<CommandSourceStack> hub(){
        return literal("source").executes(c->resume(c.getSource().getPlayerOrException(),false))
                .then(literal("clear").executes(c->resume(c.getSource().getPlayerOrException(),true)));
    }
    private static Component confirm(String label,String command){
        return Component.literal(" ["+label+"]").withStyle(s->s.withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND,"/mozu "+command)));
    }
    static Component followLink(ServerPlayer p,SupplyJob job){
        if(!JourneyLog.enabled())return Component.empty();
        try{
            if(job.equals(SupplyJob.read(ledger(p),p.getUUID())))
                return WorkFollow.tracking(p,job)?action("暂停核对","trip next pause"):action("继续核对","trip next");
            return confirm("记为目标",job.command()+" pin");
        }catch(IllegalArgumentException invalid){return action("查看目标","trip source");}
    }
    static Component current(ServerPlayer p){
        var data=ledger(p);
        return data!=null && data.contains(SupplyJob.KEY)?action("重查缺料","trip source"):Component.empty();
    }
    // A stale bookmark must never interrupt a trip report or consult a nearby inventory.
    static void outlook(ServerPlayer p,boolean longer){
        try{
            var job=SupplyJob.read(ledger(p),p.getUUID());
            if(job==null || MasterDesk.completed(p,job))return;
            var quote=SourceProbe.read(p,job);
            var row=Component.literal(job.title()+" · ");
            if(!quote.smelt().isEmpty())row.append("可先熔炼，另备燃料");
            else if(quote.missing().isEmpty())row.append(quote.manual()>0?"还有材料需手选":"核对工位与登记");
            else row.append("背包还缺 "+quote.missing().size()+" 种");
            p.sendSystemMessage(row.append(action("查工序","trip source")));
        }catch(RuntimeException|LinkageError changed){
            p.sendSystemMessage(Component.literal("个人材料目标暂时无法核验。").append(action("查看","trip source")));
        }
    }
    private static int resume(ServerPlayer p,boolean clear){
        var root=ledger(p);
        if(root==null)return fail(p,"无法核验个人记录。");
        try{
            var job=SupplyJob.read(root,p.getUUID());
            if(clear){
                if(!JourneyLog.eligible(p) || !JourneyDesk.clearHands(p))return fail(p,"请关好菜单再取消目标。");
                if(job!=null)root.remove(SupplyJob.KEY);
                WorkFollow.clear(p);
                DepotTransfer.cancel(p);
                p.sendSystemMessage(Component.literal("已取消材料目标和本次木桶申请。"));
                return 1;
            }
            var links=Component.literal("从缺料选目的地");
            if(MasterDesk.available(p))links.append(action("研习","path master"));
            if(ForgeGuide.available(p))links.append(action("补缺","forge fill source"))
                    .append(action("维修","forge care source"));
            if(job!=null)links.append(confirm("取消目标","trip source clear"));
            if(job==null){
                p.sendSystemMessage(links);
                return 1;
            }
            int shown=run(p,job,"show");
            p.sendSystemMessage(links);
            return shown;
        }catch(IllegalArgumentException changed){return fail(p,"材料目标记录异常，已保留原记录。");}
    }
    private static int run(ServerPlayer p,SupplyJob job,String op){
        return run(p,job,op,false);
    }
    private static int run(ServerPlayer p,SupplyJob job,String op,boolean follow){
        boolean barrel=op.equals("check") || op.equals("take");
        if(barrel)DepotTransfer.cancel(p);
        if(!JourneyDesk.clearHands(p) || p.isSpectator() || !p.isAlive())return fail(p,"请收好物品并关闭菜单。");
        try{
            var order=barrel?null:new WorkOrder(WorkScan.inspect(p));
            var quote=SourceProbe.read(p,job,order);
            if(barrel)return DepotTransfer.materials(p,job,quote.eligible(),op.equals("take"));
            if(op.equals("pin")){
                // A stale chat suggestion must not replace another live goal with a finished study.
                if(WorkDesk.finished(job,order)){
                    p.sendSystemMessage(WorkDesk.brief(p,job,order,quote));
                    return 0;
                }
                var root=ledger(p);
                if(!JourneyLog.eligible(p) || root==null)return fail(p,"未启用个人行程或当前无法记录。");
                SupplyJob.read(root,p.getUUID());
                DepotTransfer.cancel(p);
                root.put(SupplyJob.KEY,job.write(p.getUUID()));
                JourneyLog.attach(p,root);
                p.sendSystemMessage(Component.literal("已记下目标 · "+job.title()+"，不会自动取料。")
                    .append(confirm("取消目标","trip source clear")));
            }
            if(follow || op.equals("pin"))WorkFollow.begin(p,job,order);
            else if(op.equals("next"))WorkFollow.refresh(p,job,order);
            if(op.equals("list") || op.equals("next"))order.explain(p);
            if(op.equals("next"))WorkDesk.show(p,job,order,quote);
            else if(op.equals("pin"))p.sendSystemMessage(WorkDesk.brief(p,job,order,quote));
            else if(op.equals("list"))display(p,job,quote,order);
            else{
                focus(p,job,quote,order);
                order.explain(p);
            }
            return 1;
        }catch(RuntimeException|LinkageError changed){
            if(barrel)DepotTransfer.cancel(p);
            com.mojang.logging.LogUtils.getLogger().debug("Cannot verify supply target",changed);
            return fail(p,"请核对当前配方、个人记录和已启用的路线。未从桶里取料。");
        }
    }
    private static void focus(ServerPlayer p,SupplyJob job,SourceBill quote,WorkOrder order){
        if(WorkDesk.finished(job,order)){
            p.sendSystemMessage(WorkDesk.brief(p,job,order,quote));
            return;
        }
        var data=ledger(p);
        boolean barrel=DepotDesk.eligible(p) && JourneyLog.eligible(p) && !p.isUsingItem() &&
            data!=null && !data.contains(JourneyBook.LIVE) && !data.contains(TravelRecord.ACTIVE) && !TransitDesk.pending(p);
        var row=Component.literal(job.title()+" · ");
        switch(NextAdvice.workshop(order.best(),quote,barrel)){
            case LOCAL -> row.append(WorkDesk.brief(p,job,order,quote));
            case SMELT -> row.append("先熔炼，另备燃料 ").append(bill(quote.smelt()));
            case BARREL -> row.append("先查「工坊备料」桶，缺 "+quote.missing().size()+" 种")
                .append(action("只盘点",job.command()+" check"));
            case SEARCH -> {
                var stops=SourceMap.rank(quote.missing());
                row.append("还缺 "+quote.missing().size()+" 种");
                if(!stops.isEmpty())row.append(" · 可查"+stops.get(0).place().title);
            }
            case DETAIL -> row.append(quote.manual()>0?"手选附加材料":"核对工位与登记")
                .append(action("用料明细",job.detail()));
        }
        if(quote.fabricProtected())row.append(" · 手动留出基础织物");
        p.sendSystemMessage(row.append(link(job)).append(followLink(p,job)));
    }
    private static void display(ServerPlayer p,SupplyJob job,SourceBill quote,WorkOrder order){
        if(WorkDesk.finished(job,order)){
            p.sendSystemMessage(WorkDesk.brief(p,job,order,quote).append(action("其他路线","path master")));
            return;
        }
        var title=Component.literal(job.title()+" · 现货以外").withStyle(ChatFormatting.GOLD)
            .append(action("用料明细",job.detail()));
        if(job.forge() && !job.research())title.append(action(job.parts()?"改查加工料":"改查现成件",job.components(!job.parts()).command()));
        if(JourneyLog.enabled())title.append(followLink(p,job));
        p.sendSystemMessage(title);
        WorkDesk.show(p,job,order,quote,true);
        MasterReturn.show(p,quote.applied(),Map.of());
        if(!quote.smelt().isEmpty())p.sendSystemMessage(Component.literal("先熔炼（已抵等量缺锭，燃料另备） ").append(bill(quote.smelt())));
        if(quote.manual()>0)p.sendSystemMessage(Component.literal("附加目标有 "+quote.manual()+" 格需手动选料，见用料明细。"));
        if(quote.fabricProtected())p.sendSystemMessage(Component.literal("基础进度仍需织物，世界纤维和稳定织物请手动预留。")
                .append(action("核对基础","path mid")));
        if(quote.equipment())p.sendSystemMessage(Component.literal("另查研习工位、熔岩和动力。"));
        if(quote.missing().isEmpty()){
            p.sendSystemMessage(Component.literal("可核算的材料无需外找，按明细确认工序与登记。"));
            return;
        }
        var root=ledger(p);
        boolean live=root!=null && (root.contains(JourneyBook.LIVE) || root.contains(TravelRecord.ACTIVE));
        boolean first=true;
        for(var stop:SourceMap.rank(quote.missing())){
            var place=stop.place();
            boolean recommend=first && stop.kit()!=null;
            if(recommend)first=false;
            var label=Component.literal((recommend?"先看 · ":"")+place.title+"　")
                    .withStyle(s->s.withColor(recommend?ChatFormatting.GREEN:ChatFormatting.AQUA)
                            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,Component.literal(place.hint))));
            var row=Component.empty().append(label).append(bill(stop.items()));
            if(!stop.drops().isEmpty())row.append(" · 掉落看运气");
            if(!stop.chances().isEmpty())row.append(" · 箱内不保证出现");
            if(!live && stop.kit()!=null && loaded.departure().enabled()){
                var key=TripCrew.key(stop.kit(),true);
                row.append(action("长途"+stop.kit().title,key));
                if(PackingDesk.enabled())row.append(action("行装",key+" check"));
                if(StationSurvey.enabled() && TripCrew.enabled() && DepotDesk.enabled())
                    row.append(action("查备餐","depot check "+stop.kit().key()+" long"));
            }
            p.sendSystemMessage(row);
            if(recommend && !live && JourneyLog.enabled())packing(p,stop);
        }
        if(!first)p.sendSystemMessage(Component.literal("优先看能顺路寻找的种类。悬停看线索，数量指缺料，收获以带回为准。"));
        if(live)p.sendSystemMessage(Component.literal("途中暂停工坊取料，回程收队后再查。").append(action("当前行程","trip status")));
        else if(!TransitDesk.pending(p) && DepotDesk.eligible(p) && JourneyLog.eligible(p) && !p.isUsingItem() && !quote.eligible().isEmpty()){
            p.sendSystemMessage(Component.literal("对准专用「工坊备料」桶，按确认的缺口开桶补一次。")
                .append(action("只盘点",job.command()+" check"))
                .append(confirm("按缺口取料",job.command()+" take")));
        }
    }
    private static void packing(ServerPlayer p,SourceMap.Stop stop){
        var bag=DepartureBag.personal(p,stop.kit());
        if(bag.skipped>0){
            p.sendSystemMessage(Component.literal("行装有物品待核，先查出发清单。"));
            return;
        }
        var kit=stop.kit();
        var gap=bag.target(kit,true).missing(JourneyLog.stock(bag,kit));
        var text=Component.literal("长途随身补给 · "+(gap.empty()?"已备齐":"还缺 "+ResupplyPlan.list(gap)));
        if(!PackingDesk.enabled() && !TransitDesk.pending(p) && !gap.empty() && JourneyLog.eligible(p) && !p.getAbilities().instabuild)
            text.append(confirm("另补行装",TripCrew.key(kit,true)+" refill"));
        text.append(PackingDesk.link(kit,true,TravelRecord.Focus.ALL));
        p.sendSystemMessage(text);
    }
    static void report(ServerPlayer p,DepotTickets.Material request,MaterialRun plan,boolean executed){
        var job=request.job();
        var row=Component.literal(executed?"本次取到 ":"仅盘点 · 可取 ");
        if(plan.moved().isEmpty())row.append("无");
        else row.append(bill(plan.moved()));
        if(!plan.blocked().isEmpty())row.append(" · 先腾背包");
        else if(!executed && !plan.moved().isEmpty())row.append(" · 关箱后").append(confirm("按缺口取料",job.command()+" take"));
        else if(executed && !plan.moved().isEmpty())row.append(" · 关箱后").append(WorkDesk.link(job));
        StationDesk.quantities(row,"放不下",plan.blocked(),ChatFormatting.YELLOW);
        StationDesk.quantities(row,"下批再查",plan.deferred(),ChatFormatting.AQUA);
        StationDesk.quantities(row,"桶内不足",plan.absent(),ChatFormatting.YELLOW);
        if(!plan.blocked().isEmpty() || !plan.deferred().isEmpty())row.append(action("重查木桶",job.command()+" check"));
        if(!plan.absent().isEmpty() || plan.moved().isEmpty())row.append(link(job));
        p.sendSystemMessage(row);
    }
}
