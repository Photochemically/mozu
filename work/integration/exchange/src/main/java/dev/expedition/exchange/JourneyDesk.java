package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.*;
import dev.expedition.exchange.TravelRecord.Focus;

final class JourneyDesk {
    private JourneyDesk(){}
    private static final int PAGE=6;
    private static final String INVALID="行程记录无法读取，已保留原记录。请核对存档和组件版本。";
    static LiteralArgumentBuilder<CommandSourceStack> start(Mode m,boolean extended){
        var cmd=literal("start").executes(c->begin(c.getSource().getPlayerOrException(),m,extended,Focus.ALL,null))
            .then(replace(m,extended,Focus.ALL));
        for(var f:Focus.values())if(f!=Focus.ALL && f.available(m,true,true,true))
            cmd.then(literal(f.key()).executes(c->begin(c.getSource().getPlayerOrException(),m,extended,f,null))
                .then(replace(m,extended,f)));
        return cmd;
    }
    private static LiteralArgumentBuilder<CommandSourceStack> replace(Mode m,boolean extended,Focus focus){
        return literal("replace").then(argument("revision",StringArgumentType.word()).executes(c->
            begin(c.getSource().getPlayerOrException(),m,extended,focus,StringArgumentType.getString(c,"revision"))));
    }
    static void register(LiteralArgumentBuilder<CommandSourceStack> root){
        TransitDesk.register(root);
        root.then(HaulDesk.commands());
        root.then(SourceDesk.hub()).then(SourceDesk.next());
        root.then(TravelDesk.commands());
        root.then(literal("status").executes(c->view(c.getSource().getPlayerOrException(),false,1)));
        root.then(literal("log").executes(c->view(c.getSource().getPlayerOrException(),true,1))
            .then(literal("last").then(argument("receipt",StringArgumentType.word())
                .executes(c->view(c.getSource().getPlayerOrException(),true,1,StringArgumentType.getString(c,"receipt")))
                .then(argument("page",IntegerArgumentType.integer(1,17)).executes(c->view(c.getSource().getPlayerOrException(),
                    true,IntegerArgumentType.getInteger(c,"page"),StringArgumentType.getString(c,"receipt"))))))
            .then(argument("page",IntegerArgumentType.integer(1,17))
                .executes(c->view(c.getSource().getPlayerOrException(),true,IntegerArgumentType.getInteger(c,"page")))));
        root.then(literal("return").executes(c->review(c.getSource().getPlayerOrException(),null))
            .then(literal("check").then(argument("expected",StringArgumentType.word()).executes(c->
                review(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"expected")))))
            .then(argument("tripId",StringArgumentType.word())
                .executes(c->finish(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"tripId")))));
        root.then(literal("reuse").executes(c->reuse(c.getSource().getPlayerOrException(),null))
            .then(literal("from").then(argument("receipt",StringArgumentType.word()).executes(c->
                reuse(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"receipt"))))));
        root.then(literal("catchup").then(argument("quote",StringArgumentType.word())
            .executes(c->SupplyRefill.quoted(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"quote")))));
        root.then(literal("unarm").executes(c->SupplyRefill.cancel(c.getSource().getPlayerOrException())));
    }
    static boolean active(ServerPlayer p){
        var data=ledger(p);
        return JourneyLog.enabled() && data!=null && data.contains(LIVE);
    }
    static MutableComponent onRoad(){
        return Component.literal("行程进行中。").append(action("途中余量","trip status"))
            .append(action("回程清点","trip return")).append(action("查看各路线","trip routes"));
    }
    static void links(ServerPlayer p,Mode m,boolean extended){
        if(!JourneyLog.enabled())return;
        var actions=Component.empty();
        var data=ledger(p);
        boolean active=data!=null && data.contains(LIVE);
        boolean waiting=TransitDesk.pending(p);
        if(waiting)actions.append(TransitDesk.cancelLink(p));
        if(active)actions.append(action("途中余量","trip status")).append(action("回程清点","trip return"));
        if(active && PackingDesk.enabled())actions.append(action("查行装","trip check"));
        if(m!=null){
            var key=TripCrew.key(m,extended);
            if(!active && PackingDesk.enabled())actions.append(action("查行装",key+" check"));
            if(!active&&!waiting)actions.append(action("记下行程",key+" start")).append(TravelDesk.aimLink(m,extended));
            if(!active && PackingDesk.enabled() && TripCrew.enabled())actions.append(action("备料建议",key+" pack"));
            else if(!active && !waiting && (!PackingDesk.enabled() || !TripCrew.enabled()))actions.append(action("按穿戴补齐",key+" refill"));
        }
        if(!active && m==null && data!=null && data.contains(LAST))actions.append(action("上次收获","trip log"));
        if(TravelDesk.enabled() && active)actions.append(action("远征见闻","trip notes"));
        if(!active&&m==null)actions.append(action("材料目标","trip source"));
        if(!actions.getSiblings().isEmpty())p.sendSystemMessage(actions);
    }
    static boolean clearHands(ServerPlayer p){
        return p.containerMenu==p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty()
            && p.inventoryMenu.getCraftSlots().isEmpty() && !p.isUsingItem();
    }
    private static int waitForTransfer(ServerPlayer p){
        p.sendSystemMessage(Component.literal("先完成本次领料，或取消申请后再试。").append(TransitDesk.cancelLink(p)));
        return 0;
    }
    private static int begin(ServerPlayer p,Mode m,boolean extended,Focus focus,String revision){
        if(focus!=Focus.ALL && !TravelDesk.accepts(m,focus))return fail(p,"这个探索重点当前不可选。");
        if(!JourneyLog.eligible(p))return fail(p,"当前不能记录行程");
        if(!clearHands(p))return fail(p,"请先收好合成栏与手中物品，关闭菜单后再出发");
        var data=ledger(p);
        try{
            if(get(data,p.getUUID(),false)!=null){
                p.sendSystemMessage(Component.literal("已有进行中的行程。").append(action("途中余量","trip status")).append(action("回程清点","trip return")));
                return 0;
            }
            get(data,p.getUUID(),true);
        }catch(RuntimeException invalid){return fail(p,INVALID);}
        ReturnOrder order=null;
        try{
            order=ReturnOrder.load(data,p.getUUID());
        }catch(RuntimeException invalid){
            // Same policy as leave(): keep unreadable optional data intact.
            p.sendSystemMessage(Component.literal("旧配送记录无法读取，将保留原记录。"));
        }
        switch(SurvivalFlow.gate(TransitDesk.pending(p),order,revision)){
            case PENDING -> {return waitForTransfer(p);}
            case STALE -> {return fail(p,"余单已有变化，请重新核对后出发。");}
            case REMINDER -> {
                String command="/mozu "+SurvivalFlow.replace(TripCrew.key(m,extended),focus,order);
                var warning=Component.literal("在途 · "+stock(order.left())+"。新行程会清除余单提醒，不影响实际配送。")
                    .withStyle(ChatFormatting.YELLOW);
                if(TransitDesk.enabled())warning.append(action("核对余单","trip log last "+order.trip()));
                p.sendSystemMessage(warning.append(Component.literal(" [仍要出发，回车确认]").withStyle(s->s
                    .withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND,command)))));
                return 0;
            }
            case OPEN -> {}
        }
        var bag=new DepartureBag(p,m==Mode.DIVE);
        var entry=JourneyBook.start(p.getUUID(),m,extended,JourneyLog.snapshot(p,m,bag));
        data.put(LIVE,entry.write());
        JourneyLog.attach(p,data);
        TravelDesk.begin(p,data,entry,focus);
        ReturnOrder.leave(data,p.getUUID());
        SupplyRefill.disarm(p);
        PackingDesk.leaving(p,entry,bag,focus);
        return 1;
    }
    private static int review(ServerPlayer p,String expected){
        if(!JourneyLog.eligible(p))return fail(p,"当前不能清点行程");
        if(!clearHands(p))return fail(p,"请收好物品并关闭菜单，再清点。");
        var data=ledger(p);
        JourneyBook live;
        try{live=get(data,p.getUUID(),false);}
        catch(RuntimeException invalid){return fail(p,INVALID);}
        if(!SurvivalFlow.matches(live,expected)){
            var row=Component.literal(live==null?"当前没有行程。":"旧清点入口已过期。");
            if(live!=null)row.append(action("当前行程","trip status"));
            else row.append(data.contains(LAST)?action("回程记录","trip log"):action("选目的地","trip"));
            p.sendSystemMessage(row);
            return 0;
        }
        if(TransitDesk.pending(p))return waitForTransfer(p);
        try{
            var preview=SurvivalFlow.review(live.finish(JourneyLog.snapshot(p,live.mode())));
            p.sendSystemMessage(Component.literal(title(live)+" · "+preview.summary()+"（已扣自动补货）"));
            if(preview.uncertain())p.sendSystemMessage(Component.literal("有死亡或漏记，净减可能包含遗失。").withStyle(ChatFormatting.YELLOW));
            p.sendSystemMessage(Component.literal("回家后、卸货前确认，按确认时的背包记账。")
                .append(action("确认收队","trip return "+live.key())).append(action("途中明细","trip status")));
            return 1;
        }catch(RuntimeException | LinkageError unavailable){return fail(p,"暂时无法清点，行程记录仍在。");}
    }
    private static int finish(ServerPlayer p,String key){
        if(!JourneyLog.eligible(p))return fail(p,"当前不能清点行程");
        if(!clearHands(p))return fail(p,"收好合成栏与手中物品后再清点");
        if(TransitDesk.pending(p))return waitForTransfer(p);
        var data=ledger(p);
        JourneyBook closed;
        try{
            var live=get(data,p.getUUID(),false);
            if(live==null || !live.key().toString().equals(key))return fail(p,"这条行程已过期，请重新查单");
            var after=JourneyLog.snapshot(p,live.mode());
            closed=live.finish(after);
            if(!close(data,p.getUUID(),live.key(),after))return fail(p,"行程已变化");
            TravelDesk.finish(p,data,live);
            SupplyRefill.disarm(p);
        }catch(RuntimeException invalid){return fail(p,INVALID);}
        var result=SurvivalFlow.review(closed);
        var row=Component.literal(title(closed)+"已收队 · "+result.summary()).withStyle(ChatFormatting.GOLD);
        String log="trip log last "+closed.key();
        switch(result.next(HaulDesk.enabled(),FirstDesk.enabled(p))){
            case REVIEW -> row.append(" · 有死亡或漏记，先核对明细");
            case GAINS -> row.append(action("整理净增",ReturnDesk.LAST+" from "+closed.key()));
            case SORT -> row.append(action("整理收获","trip sort from "+closed.key()));
            case BAG -> row.append(action("看现有物资",ReturnDesk.BAG));
            case LOG -> {}
        }
        p.sendSystemMessage(row.append(action("明细与补货",log)));
        return 1;
    }
    static String title(JourneyBook j){return DepartureDesk.title(j.mode())+(j.extended()?"长途":"短途");}
    static String stock(Stock s){return "照明 "+s.lights()+" · 行粮或药水 "+s.meals()+" · 粉 "+s.powders();}
    private static String air(Snapshot s){
        return s.air()<0?"未核实":s.capacity()==0?"无已装备气罐":s.air()+"/"+s.capacity();
    }
    private static void goalStatus(ServerPlayer p,JourneyBook j,boolean closed,DepartureBag bag,String key){
        var label=closed?"再走同程 · 按现有穿戴":"按当前穿戴";
        try{
            if(bag.skipped!=0)throw new IllegalArgumentException("Incomplete inventory");
            if(!PackingDesk.enabled() || !TripCrew.enabled()){
                var need=bag.target(j.mode(),j.extended()).missing(JourneyLog.stock(bag,j.mode()));
                var text=Component.literal(label+(need.empty()?" · 耗材已齐":" · 缺 "+ResupplyPlan.list(need)));
                if(TransitDesk.pending(p))text.append(TransitDesk.cancelLink(p));
                else if(!need.empty() && !p.getAbilities().instabuild)text.append(action("按穿戴补齐",key+" refill"));
                p.sendSystemMessage(text);
                return;
            }
            var notes=TravelRecord.find(ledger(p),j,closed);
            if(notes==null || !TravelDesk.accepts(j.mode(),notes.focus())){
                p.sendSystemMessage(Component.literal("没有可核对的探索重点。").append(action("查普通行装",key)));
                return;
            }
            var plan=PackingPlan.inspect(p,j.mode(),j.extended(),notes.focus());
            var supply=HaulBag.supplies(p,plan,bag);
            var bill=JourneyBalance.plan(j,bag,supply);
            var status=Component.literal(label+" · "+notes.focus().title);
            boolean pending=TransitDesk.pending(p);
            if(bill.missing().empty())status.append(" · 耗材已齐");
            else if(bill.gap().empty())status.append(" · 随身材料可补齐");
            else if(pending || p.getAbilities().instabuild)status.append(" · 加工后缺 "+ResupplyPlan.list(bill.gap()));
            else if(bill.prepare())status.append(" · 有料可做");
            if(!p.getAbilities().instabuild && !bill.pause().isEmpty())status.append(" · "+bill.pause());
            var quick=closed?TransitDesk.status(p,status,j,notes.focus(),bill.quick()):bill.quick();
            if(!quick.empty() && !p.getAbilities().instabuild && !pending){
                var slip=new JourneySlip(j.key(),closed,quick);
                status.append(action("快补 "+ResupplyPlan.list(quick),"trip catchup "+slip.code()));
            }
            if(!pending && (bill.prepare() || !quick.empty() && p.getAbilities().instabuild))
                status.append(action("生产与补货","trip pack line"));
            if(!pending && BrewDesk.trips() && quick.meals()>0)
                status.append(action("备药","brew "+j.mode().key()+(j.extended()?" long":"")));
            if(pending)status.append(TransitDesk.cancelLink(p));
            p.sendSystemMessage(status.append(action("查行装","trip check")));
            var start=j.start().ability();
            var current=JourneyBalance.Ability.of(j.mode(),bag);
            var detail=new StringJoiner(" · ");
            if(start!=null){
                String diff=start.change(current,supply.target().powders()>0);
                if(!diff.isEmpty())detail.add(diff);
            }
            if(bag.air!=null && !bag.gear.supplied()){
                if(bag.air.state()!=Departure.SupplyState.CONNECTED)detail.add(bag.air.advice());
                else if(bag.air.worn().uncertain()>0)detail.add("部分气源待核");
                else if(!bag.gear.reliableHead())detail.add("核对头盔耐久与穿戴");
                else detail.add("储气不足一半，先补气");
            }
            if(detail.length()>0)p.sendSystemMessage(Component.literal((start==null?"当前装备 · ":"当前与出发对照 · ")+detail)
                .append(TripGearDesk.link(j.mode(),j.extended())));
        }catch(RuntimeException | LinkageError unavailable){
            com.mojang.logging.LogUtils.getLogger().debug("Cannot verify journey supply projection",unavailable);
            p.sendSystemMessage(Component.literal("装备、材料或目标待核，暂不建议补货。").append(action("重查",closed?"trip log":"trip status")));
        }
    }
    private static int view(ServerPlayer p,boolean closed,int page){return view(p,closed,page,null);}
    private static int view(ServerPlayer p,boolean closed,int page,String expected){
        if(!JourneyLog.eligible(p))return fail(p,"当前不能查看行程");
        JourneyBook j;
        try{j=get(ledger(p),p.getUUID(),closed);}
        catch(RuntimeException invalid){return fail(p,INVALID);}
        if(j==null)return fail(p,closed?"还没有回程记录":"尚未开始行程。先到 /mozu trip 选择目的地并记下行程。");
        if(!SurvivalFlow.matches(j,expected))return fail(p,"这份回程记录已过期。用 /mozu trip log 查看最新记录。");
        boolean current=page==1 && (!closed || !ledger(p).contains(LIVE));
        if(!closed && !clearHands(p))return fail(p,"请先收好物品并关闭菜单，再清点途中余量。");
        DepartureBag bag=null;
        if(current && clearHands(p)){
            try{
                bag=DepartureBag.personal(p,j.mode());
                if(!closed)j=j.finish(JourneyLog.snapshot(p,j.mode(),bag));
            }catch(RuntimeException | LinkageError unavailable){
                if(!closed)return fail(p,"暂时无法核对背包，行程记录仍在。");
                bag=null;
            }
        }
        var key=TripCrew.key(j.mode(),j.extended());
        var before=j.start();
        var after=j.end();
        p.sendSystemMessage(Component.literal(title(j)+(closed?" · 回程记录":" · 途中余量")).withStyle(ChatFormatting.GOLD)
            .append(action(closed?"同程清单":"当前清单",key)).append(GoalDesk.link(j.mode(),j.extended())).append(OutlookDesk.link(j.extended())));
        if(page==1){
            p.sendSystemMessage(Component.literal("出发 "+stock(before.carried())+"\n"+(closed?"回程 ":"当前 ")+stock(after.carried())));
            var spent=new StringJoiner(" · ");
            if(j.mealsUsed()>0)spent.add("行粮 "+j.mealsUsed());
            if(j.potionsUsed()>0)spent.add("药水 "+j.potionsUsed());
            if(j.powdersUsed()>0)spent.add("粉 "+j.powdersUsed());
            if(j.honeyUsed()>0)spent.add("蜂蜜 "+j.honeyUsed());
            if(j.milkUsed()>0)spent.add("牛奶 "+j.milkUsed());
            if(j.lightDelta()!=0)spent.add("灯具统计 "+(j.lightDelta()<0?"已重置":j.lightDelta()+" 次"));
            if(spent.length()>0){
                var usage=Component.literal("已记使用 · "+spent);
                if(loaded.care().enabled() && j.honeyUsed()+j.milkUsed()>0)usage.append(CareDesk.link(j.extended()));
                p.sendSystemMessage(usage);
            }
            var flow=JourneyBalance.flows(j).report();
            if(!flow.isEmpty())p.sendSystemMessage(Component.literal(flow));
            if(j.mode()==Mode.DIVE){
                var gauge=Component.literal("穿戴储气 "+air(before)+" → "+air(after)+" · 换罐也会改变读数");
                p.sendSystemMessage(gauge);
            }
            if(closed && before.ability()!=null){
                var change=before.ability().change(after.ability(),true);
                if(!change.isEmpty() && (bag==null || !Objects.equals(after.ability(),JourneyBalance.Ability.of(j.mode(),bag))))
                    p.sendSystemMessage(Component.literal("收队时与出发对照 · "+change));
            }
            if(before.deaths()!=after.deaths() || before.skipped()+after.skipped()>0)
                p.sendSystemMessage(Component.literal("途中有死亡统计变化或未计入的物品，净变化可能包含遗失。").withStyle(ChatFormatting.YELLOW));
            if(bag!=null)goalStatus(p,j,closed,bag,key);
            else if(current)p.sendSystemMessage(Component.literal("同程补货待核。请收好物品并关窗后再试。").append(action("重查","trip log")));
        }
        if(page==1)TravelDesk.summary(p,j,closed);
        var more=Component.empty();
        if(closed && current && HaulDesk.enabled() && j.changes().stream().anyMatch(row->row.delta()>0))
            more.append(action("整理收获","trip sort from "+j.key()))
                .append(FirstDesk.enabled(p)?action("分三类",ReturnDesk.LAST+" from "+j.key()):Component.empty());
        if(closed && current && loaded.finds() && hasMaterials(j))more.append(action("查再加工","trip reuse from "+j.key()));
        if(!more.getSiblings().isEmpty())p.sendSystemMessage(more.append(SourceDesk.current(p)));
        else if(closed && current)SourceDesk.outlook(p,j.extended());
        if(!closed){
            p.sendSystemMessage(Component.literal("回程后、卸货前确认。").append(action("确认收队","trip return "+j.key())));
        }
        cargo(p,j,closed,page);
        return 1;
    }
    private static boolean hasMaterials(JourneyBook j){
        for(var f:FieldFind.values())for(var s:f.sources)
            if(j.available(s.id(),LIMIT,0)>0)return true;
        return false;
    }
    private static int reuse(ServerPlayer p,String expected){
        if(!JourneyLog.eligible(p) || !loaded.finds())return fail(p,"行程或显迹粉未启用");
        JourneyBook j;
        if(!clearHands(p))return fail(p,"请先关闭菜单并收起合成栏和鼠标上的物品。");
        try{
            var root=ledger(p);
            if(get(root,p.getUUID(),false)!=null)return fail(p,"还有行程未收队，请先清点。");
            j=get(root,p.getUUID(),true);
        }
        catch(RuntimeException invalid){return fail(p,INVALID);}
        if(j==null)return fail(p,"请先完成一次回程清点");
        if(!SurvivalFlow.matches(j,expected))return fail(p,"旧加工建议已过期，请查最新回程。");
        if(!hasMaterials(j))return fail(p,"上次没有净增可制粉的材料");
        var bag=new DepartureBag(p,false);
        HaulPlan.Planner preview;
        try{preview=HaulBag.collect(p,j,null,bag).planner();}
        catch(RuntimeException | LinkageError unavailable){return fail(p,"留样无法核实，请先检查随身物资。");}
        var materials=preview.finish();
        p.sendSystemMessage(Component.literal("先留样，再按主背包净增试算。各路线分别估算，与分料单不能叠加。")
            .withStyle(ChatFormatting.GOLD));
        for(var f:FieldFind.values()){
            if(f.sources.stream().noneMatch(s->j.available(s.id(),LIMIT,0)>0))continue;
            var target=bag.goal(f.mode,j.extended());
            int reserve=f.mode==Mode.DIVE && bag.light.packed(true)<target.lights()
                ?preview.estimateLights(f.mode,bag.light.packed(true),target.lights(),DepartureLights.routes(p)).reserved():0;
            var sources=new ArrayList<FieldFind.Supply>();
            for(var s:f.sources){
                int n=j.available(s.id(),bag.raw(s.id()),s.id().equals("minecraft:prismarine_shard")?reserve:0);
                int left=Math.max(0,materials.surplus().getOrDefault(HaulPlan.unit(s.id()),0)-
                    (s.id().equals("minecraft:prismarine_shard")?reserve:0));
                n=Math.min(n,Math.min(left,materials.raw(s.id())));
                if(n>0)sources.add(FindShelf.supply(p,f,s,n));
            }
            var grind=Departure.grind(sources,0);
            int shortage=Math.max(0,target.powders()-bag.powders(f)-grind.possible());
            var text=Component.literal(f.mode.title+(j.extended()?"长途":"短途")+" · 可制 "+grind.possible()+" 份"
                +(shortage>0?" · 制后仍缺 "+shortage:" · 制后够用"));
            if(reserve>0)text.append(" · 照明预留碎片 "+reserve);
            if(grind.missingRoute())text.append(" · 部分配方未核实");
            p.sendSystemMessage(text.append(action("原料与设备","finds "+f.mode.key()))
                .append(action("出发清单",TripCrew.key(f.mode,j.extended()))));
        }
        return 1;
    }
    private static void cargo(ServerPlayer p,JourneyBook j,boolean closed,int page){
        var changes=j.changes();
        if(changes.isEmpty()){
            p.sendSystemMessage(Component.literal("扣除自动补货后，随身物品按种类和数量比较无变化。"));
            return;
        }
        int pages=(changes.size()+PAGE-1)/PAGE;
        page=Math.min(page,pages);
        var heading=Component.literal("物品净变化 · 含交换、存取与制作，忽略品质和耐久").withStyle(ChatFormatting.GRAY);
        if(closed){
            if(page>1)heading.append(action("上页","trip log last "+j.key()+" "+(page-1)));
            if(page<pages)heading.append(action("下页","trip log last "+j.key()+" "+(page+1)));
        }else if(pages>1)heading.append(" · 先列前六种，收队后见全部");
        p.sendSystemMessage(heading);
        var line=Component.empty();
        for(int i=(page-1)*PAGE;i<Math.min(page*PAGE,changes.size());i++){
            var change=changes.get(i);
            var item=BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(change.id()));
            var name=item.isPresent()?Component.translatable(item.get().getDescriptionId()):Component.literal(change.id());
            line.append(name.withStyle(change.delta()>0?ChatFormatting.GREEN:ChatFormatting.GRAY))
                .append((change.delta()>0?" +":" ")+change.delta()+"  ");
            if(change.delta()>0 && loaded.finds())for(var f:FieldFind.values())
                if(f.sources.stream().anyMatch(s->s.id().equals(change.id())))
                    line.append(action(f.mode.title+"制粉","finds "+f.mode.key()));
        }
        p.sendSystemMessage(line);
    }
}
