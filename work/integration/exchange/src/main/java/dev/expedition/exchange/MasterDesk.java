package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.MasterGoods.*;
import static dev.expedition.exchange.MasterPlan.*;
import static dev.expedition.exchange.MidDesk.bill;
import static net.minecraft.commands.Commands.literal;

/** Read the existing optional high-tier objectives. Other ways to reach the same reward stay valid. */
final class MasterDesk {
    private MasterDesk(){}
    private static final String ROOT="path master";
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("master").executes(c->entry(c.getSource().getPlayerOrException()));
        root.then(literal("list").executes(c->show(c.getSource().getPlayerOrException(),"")));
        root.then(literal("use").executes(c->StudyUseDesk.show(c.getSource().getPlayerOrException(),false))
                .then(literal("all").executes(c->StudyUseDesk.show(c.getSource().getPlayerOrException(),true))));
        for(String which:List.of("industry","arcana","both"))
            root.then(literal(which).executes(c->show(c.getSource().getPlayerOrException(),which))
                    .then(SourceDesk.commands(SupplyJob.master(which))));
        return root;
    }
    static List<Track> enabled(Catalog catalog){
        var master=catalog.nodes().stream().filter(n->n.id().equals("master")).findFirst().orElse(null);
        if(master==null || master.requirements().size()!=1)return List.of();
        var group=master.requirements().get(0);
        return Arrays.stream(Track.values()).filter(t->group.contains(t.id)).toList();
    }
    static boolean available(ServerPlayer p){return FieldPath.available(p) && !enabled(Exchange.catalog()).isEmpty();}
    static Set<String> pending(ServerPlayer p,Track t){
        var adv=p.server.getAdvancements().getAdvancement(ResourceLocation.parse(t.id));
        if(adv==null || !t.matches(Arrays.stream(adv.getRequirements()).map(a->List.copyOf(Arrays.asList(a))).toList()))return null;
        for(String key:t.keys){
            var criterion=adv.getCriteria().get(key);
            try{
                if(criterion==null || !MidGoal.agrees(key,criterion.serializeToJson().getAsJsonObject()))return null;
            }catch(RuntimeException custom){return null;}
        }
        var missing=new TreeSet<String>();
        for(var row:Trail.route(p,t.id).pending())missing.add(row.get(0));
        return missing;
    }
    static boolean pearlPending(ServerPlayer p){
        if(!available(p) || !enabled(Exchange.catalog()).contains(Track.ARCANA))return false;
        var goals=pending(p,Track.ARCANA);
        return goals!=null && goals.contains("focus");
    }

    private static Set<String> targets(ServerPlayer p,String track){
        if(!available(p))throw new IllegalArgumentException("Research unavailable");
        var tracks=enabled(Exchange.catalog());
        boolean both=track.equals("both");
        if(both?tracks.size()!=2:tracks.stream().noneMatch(t->t.command().equals(track)))
            throw new IllegalArgumentException("Missing route");
        var goals=new TreeSet<String>();
        for(var t:tracks)if(both || t.command().equals(track)){
            var keys=pending(p,t);
            if(keys==null)throw new IllegalArgumentException("Changed criteria");
            goals.addAll(keys);
        }
        return goals;
    }
    static boolean completed(ServerPlayer p,SupplyJob job){
        return !job.forge() && targets(p,job.track()).isEmpty();
    }
    static Plan additional(ServerPlayer p,String track,Map<String,Integer> committed,Set<String> projected,WorkOrder order,StudyRoute.Budget budget){
        var goals=targets(p,track);
        if(order!=null)order.track(goals);
        var overlap=shared(goals,projected);
        if(order!=null)for(String id:overlap.values())if(committed.getOrDefault(id,0)>0)order.register(id);
        goals.removeAll(overlap.keySet());
        var cost=budget.rank(goals).get(0);
        if(order!=null)order.study(budget,cost);
        return cost.plan();
    }
    static int study(ServerPlayer p,SupplyJob job,ForgeSupply.Estimate prep,Map<String,Integer> committed,StudyCare care){
        Set<String> goals;
        try{goals=targets(p,job.track());}
        catch(IllegalArgumentException unavailable){return Exchange.fail(p,"研习条件不可用，请查 /mozu rewards master。");}
        var base=SupplyJob.forge(job.scope(),job.extra());
        var overlap=shared(goals,SupplyChoice.planned(prep));
        goals.removeAll(overlap.keySet());
        var supply=StudyRoute.allocate(SourceProbe.ore(p,care.exclude(committed)),SupplyChoice.shortages(prep));
        p.sendSystemMessage(StudyView.workshop(job,committed,supply)
                .append(action("原组合",base.path()+" routes")));
        if(!overlap.isEmpty()){
            var line=Component.literal("可随原组合登记，消耗前先拿入背包");
            for(String id:overlap.values())line.append(" ").append(MidDesk.name(id))
                    .append(committed.getOrDefault(id,0)>0?"（现有）":"（待取得）");
            p.sendSystemMessage(line);
        }
        if(goals.isEmpty()){
            StudyView.care(p,care.urgent(),Map.of(),care.limited());
            p.sendSystemMessage(Component.literal("所查研习无需额外备料。"));
        }else{
            var budget=MasterProbe.read(p,committed,WorkScan.inspect(p),care,supply.remaining());
            detail(p,budget.rank(goals),budget,false);
        }
        p.sendSystemMessage(WorkDesk.link(job).append(SourceDesk.link(job)).append(StudyView.branches(p,base)));
        return 1;
    }
    static void overlap(ServerPlayer p,Set<String> projected){
        if(!enabled(Exchange.catalog()).contains(Track.INDUSTRY))return;
        var goals=pending(p,Track.INDUSTRY);
        if(goals==null)return;
        var line=Component.empty();
        for(var key:goals)for(var item:GOALS.get(key))if(projected.contains(item))
            line.append(" ").append(MidDesk.name(item));
        if(!line.getSiblings().isEmpty())
            p.sendSystemMessage(Component.literal("兼顾星线与合金 · 进机器或合成前先拿入背包").append(line).append(action("研习",ROOT)));
    }
    private static Component tip(MutableComponent label,Component hint){
        return label.withStyle(s->s.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,hint)));
    }
    private static int entry(ServerPlayer p){
        if(AdventureDesk.assists(p) || !available(p))return show(p,"");
        var row=Component.literal("研习");
        for(var t:enabled(Exchange.catalog()))row.append(action(t.title,ROOT+" "+t.command()));
        p.sendSystemMessage(row.append(StudyUseDesk.link()).append(action("比较","path master list")));
        return 1;
    }
    private static int show(ServerPlayer p,String which){
        if(!JourneyDesk.clearHands(p)||p.isSpectator()||!p.isAlive())return Exchange.fail(p,"收好物品并关闭菜单后再核对研习。");
        var tracks=available(p)?enabled(Exchange.catalog()):List.<Track>of();
        var todo=new EnumMap<Track,Set<String>>(Track.class);
        for(var t:tracks){
            var goals=pending(p,t);
            if(goals==null)return Exchange.fail(p,"研习条件已变更，请用 /mozu rewards master 查当前条件。");
            todo.put(t,goals);
        }
        boolean both=which.equals("both");
        if(tracks.isEmpty() || both && tracks.size()<2 || !both && !which.isEmpty() && tracks.stream().noneMatch(t->t.command().equals(which)))
            return Exchange.fail(p,"该路线未启用，请查当前奖励条件。");
        var master=Exchange.catalog().nodes().stream().filter(n->n.id().equals("master")).findFirst().orElseThrow();
        var state=Exchange.rewardState(p,master.id());
        boolean ready=state==Claims.Status.READY || state==Claims.Status.CLAIMED;
        var floor=WorkScan.inspect(p);
        var care=StudyCare.read(p,Set.of());
        var budget=MasterProbe.read(p,Map.of(),floor,care,SourceProbe.ore(p,care.urgent()));
        var title=Component.literal(ready?"高阶研习 · 其余可选":"高阶研习 · 任选一条").withStyle(ChatFormatting.GOLD)
                .append(Exchange.rewardLink(p,master.id())).append(StudyUseDesk.link()).append(action("中期","path mid"));
        p.sendSystemMessage(title);
        if(which.isEmpty()){
            Track best=null;
            StudyRoute.Cost current=null;
            WorkOrder selected=null;
            SourceBill bill=null;
            for(var t:tracks){
                var estimate=budget.rank(todo.get(t)).get(0);
                var plan=estimate.plan();
                if(state==Claims.Status.LOCKED && !plan.done()){
                    var order=new WorkOrder(floor);
                    var cost=SourceProbe.price(p,Map.of(),List.of(),plan,Map.of(),order,budget.ore());
                    int diff=selected==null?-1:WorkOrder.progress(order.best())-WorkOrder.progress(selected.best());
                    if(diff<0 || diff==0 && StudyRoute.BEST.compare(estimate,current)<0){
                        best=t;current=estimate;selected=order;bill=cost;
                    }
                }
                var row=Component.empty().append(action(t.title,ROOT+" "+t.command()))
                        .append(" "+(3-plan.pending().size())+"/3 · ").append(StudyView.state(estimate));
                if(!plan.done())row.append(WorkDesk.link(SupplyJob.master(t.command())));
                if(plan.lava()>0)row.append(" · 另需熔岩");
                p.sendSystemMessage(tip(row,StudyView.describe(estimate,floor,true)));
            }
            if(selected!=null){
                p.sendSystemMessage(Component.literal("建议先看").append(action(best.title,ROOT+" "+best.command()))
                        .append(" · 优先登记和能开工的批次，再比缺口。"));
                StudyView.care(p,budget.urgent(),current.tradeoff(),budget.partial());
                WorkDesk.show(p,SupplyJob.master(best.command()),selected,bill);
            }
            if(tracks.size()>1)p.sendSystemMessage(Component.literal("两路可共用星纤维。")
                    .append(action("合并清单",ROOT+" both")));
        }else{
            var goals=new TreeSet<String>();
            for(var t:tracks)if(both || which.equals(t.command()))goals.addAll(todo.get(t));
            var plans=budget.rank(goals);
            var q=plans.get(0).plan();
            if(!q.done()){
                var order=new WorkOrder(floor);
                var quote=SourceProbe.price(p,Map.of(),List.of(),q,Map.of(),order,budget.ore());
                WorkDesk.show(p,SupplyJob.master(which),order,quote);
            }
            detail(p,plans,budget,true);
        }
        var more=Component.empty();
        if(!which.isEmpty())more.append(action("路线比较",ROOT));
        if(ForgeGuide.available(p))more.append(action("以太与维修","forge fill routes")).append(action("组合备料","forge fill"));
        if(!which.isEmpty()&&ForgeGuide.available(p)){
            more.append(action("带上维修",SupplyJob.forge("care","").study(which).path()))
                .append(action("带上补缺",SupplyJob.forge("fill","").study(which).path()));
        }
        if(ShelfGuide.available(p))more.append(action("附魔","shelves"));
        if(net.minecraftforge.fml.ModList.get().isLoaded("create"))more.append(action("另做构件","precision"));
        if(!more.getSiblings().isEmpty())p.sendSystemMessage(more);
        return 1;
    }
    private static void detail(ServerPlayer p,List<StudyRoute.Cost> plans,StudyRoute.Budget budget,boolean trip){
        var selected=plans.get(0);
        var stock=budget.stock();
        var q=selected.plan();
        if(q.done()){p.sendSystemMessage(Component.literal("所查目标已经登记，无需重做。"));return;}
        StudyView.care(p,budget.urgent(),selected.tradeoff(),budget.partial());
        var used=StudyView.intermediates(q);
        if(!used.isEmpty())p.sendSystemMessage(Component.literal("直接用现货，已含在用料里 ").append(bill(used)));
        if(!trip && !q.held().isEmpty()){
            var line=Component.literal("已有未登记物品，重新拿到背包");
            for(String item:new TreeSet<>(q.held()))line.append(" ").append(MidDesk.name(item));
            p.sendSystemMessage(line);
        }
        if(!q.input().isEmpty())p.sendSystemMessage(Component.literal(trip?"本次用料 ":"追加用料 ").append(bill(q.input())));
        p.sendSystemMessage(StudyView.describe(selected,budget.floor(),false));
        if(q.shareFiber())p.sendSystemMessage(Component.literal("先拿起星纤维登记，再用它做钢织星线。"));
        if(!q.leftover().isEmpty())p.sendSystemMessage(Component.literal("整批多出 ").append(bill(new TreeMap<>(q.leftover()))));
        if(!q.direct().isEmpty())p.sendSystemMessage(Component.literal("部分配方未核到，按直接取得成品计算。"));
        if(stock.protect() && (q.needs(MidGoods.FABRIC_ID)||q.needs(MidGoods.THREAD)))
            p.sendSystemMessage(Component.literal("已为成熟产线留下 "+stock.reserve().fabric()+" 个稳定织物和 "+stock.reserve().threads()+" 根世界纤维。")
                    .append(action("先登记","path mid base")));
        var alternatives=Component.literal("其他用料（悬停）");
        var seen=new HashSet<Map<String,Integer>>();seen.add(q.input());
        for(var cost:plans){
            var other=cost.plan();
            if(seen.size()>=4)break;
            if(!seen.add(other.input()))continue;
            var label=Component.literal(" ["+(seen.size()-1)+"]").withStyle(ChatFormatting.AQUA);
            alternatives.append(tip(label,StudyView.describe(cost,budget.floor(),true)));
        }
        if(seen.size()>1)p.sendSystemMessage(alternatives);
        if(trip)MasterReturn.show(p,q.input(),q.missing());
        MasterSupply.destinations(p,selected.shortage().keySet());
    }
}
