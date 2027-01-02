package dev.expedition.exchange;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.TravelRecord.Focus;
import static net.minecraft.commands.Commands.*;

/** Disposable projections. A route preview never creates an itinerary or changes a refill request. */
final class PackingDesk {
    private PackingDesk(){}
    static boolean enabled(){return TravelDesk.enabled() && GoalDesk.enabled();}
    private static String key(Mode m,boolean longer,Focus f){
        return TripCrew.key(m,longer)+" pack "+f.key();
    }
    static Component link(Mode m,boolean longer,Focus f){
        return enabled() && TravelDesk.accepts(m,f)?action("按目标备料",key(m,longer,f)):Component.empty();
    }
    static Component current(){
        return enabled()?action("核对备料","trip pack"):Component.empty();
    }
    private enum Page { PACK, DETAIL, PRODUCTION, CHECK }
    static LiteralArgumentBuilder<CommandSourceStack> currentCheck(){
        return literal("check").executes(c->show(c.getSource().getPlayerOrException(),null,false,null,0,Page.CHECK));
    }
    static LiteralArgumentBuilder<CommandSourceStack> check(Mode mode,boolean longer){
        var root=literal("check").executes(c->show(c.getSource().getPlayerOrException(),mode,longer,Focus.ALL,0,Page.CHECK));
        for(var f:Focus.values())if(f.available(mode,true,true,true))
            root.then(literal(f.key()).executes(c->show(c.getSource().getPlayerOrException(),mode,longer,f,0,Page.CHECK)));
        return root;
    }
    static LiteralArgumentBuilder<CommandSourceStack> currentCommand(){
        return literal("pack").executes(c->show(c.getSource().getPlayerOrException(),null,false,null,0))
            .then(literal("detail").executes(c->show(c.getSource().getPlayerOrException(),null,false,null,0,Page.DETAIL)))
            .then(literal("line").executes(c->production(c.getSource().getPlayerOrException(),null,false,null)));
    }
    static LiteralArgumentBuilder<CommandSourceStack> route(Mode mode,boolean longer){
        var root=literal("pack").executes(c->show(c.getSource().getPlayerOrException(),mode,longer,Focus.ALL,0));
        for(var f:Focus.values())if(f.available(mode,true,true,true)){
            root.then(literal(f.key()).executes(c->show(c.getSource().getPlayerOrException(),mode,longer,f,0))
                .then(literal("detail").executes(c->show(c.getSource().getPlayerOrException(),mode,longer,f,0,Page.DETAIL)))
                .then(literal("split").executes(c->show(c.getSource().getPlayerOrException(),mode,longer,f,1))
                    .then(argument("page",IntegerArgumentType.integer(1,128)).executes(c->
                        show(c.getSource().getPlayerOrException(),mode,longer,f,IntegerArgumentType.getInteger(c,"page"))))));
        }
        return root;
    }
    private static int show(ServerPlayer p,Mode mode,boolean longer,Focus focus,int page){
        return show(p,mode,longer,focus,page,Page.PACK);
    }
    static int production(ServerPlayer p,Mode mode,boolean longer,Focus focus){
        if(!TripCrew.enabled())return fail(p,"未启用补给生产清单。");
        return show(p,mode,longer,focus,0,Page.PRODUCTION);
    }
    private static int show(ServerPlayer p,Mode mode,boolean longer,Focus focus,int page,Page view){
        if(!enabled() || !GoalDesk.eligible(p) || !JourneyDesk.clearHands(p))
            return fail(p,"请启用见闻与探索目标，收好合成栏和鼠标上的物品再核对。");
        try{
            var root=ledger(p);
            var live=JourneyBook.get(root,p.getUUID(),false);
            JourneyBook last=null;
            if(live==null && (mode==null || view!=Page.CHECK && (HaulDesk.enabled() || TripCrew.enabled()))){
                try{last=JourneyBook.get(root,p.getUUID(),true);}
                catch(IllegalArgumentException invalid){
                    if(mode==null)throw invalid;
                    p.sendSystemMessage(Component.literal("上趟清单无法核实，本次只核对随身物资。").withStyle(ChatFormatting.YELLOW));
                }
            }
            if(mode==null || live!=null){
                var trip=live==null?last:live;
                if(trip==null)return fail(p,"尚未记录行程，请先从目的地清单选一项预览。");
                var notes=TravelRecord.find(root,trip,live==null);
                if(notes==null)return fail(p,"这趟没有配对的见闻，请用普通出发清单。");
                if(mode!=null && (mode!=trip.mode() || longer!=trip.extended() || focus!=notes.focus())){
                    p.sendSystemMessage(Component.literal("途中只核对已记下的重点。").append(current()));
                    return 0;
                }
                mode=trip.mode();
                longer=trip.extended();
                focus=notes.focus();
            }
            if(!TravelDesk.accepts(mode,focus))return fail(p,"当前不能选择这个重点。");
            var plan=PackingPlan.inspect(p,mode,longer,focus);
            var inventory=new DepartureBag(p,mode==Mode.DIVE);
            if(view==Page.CHECK){
                report(p,plan,inventory,live!=null,false);
                return 1;
            }
            var bag=HaulBag.inspect(p,HaulDesk.enabled()?last:null,plan,inventory);
            if(page>0 && !HaulDesk.enabled())return fail(p,"回程整理未启用。");
            if(last!=null && (last.start().skipped()+last.end().skipped()>0 || last.start().deaths()!=last.end().deaths()))
                p.sendSystemMessage(Component.literal("上趟有死亡或漏计，净增仅供参考。").withStyle(ChatFormatting.YELLOW));
            if(page>0){
                split(p,plan,bag,page);
                return 1;
            }
            var supply=bag.made().supply();
            var incoming=supply==null || unverified(plan,bag,inventory)?null:
                TransitDesk.preview(p,plan,inventory,supply,live==null?last:live);
            if(view==Page.PRODUCTION){
                p.sendSystemMessage(Component.literal(title(plan)+" · 个人生产").withStyle(ChatFormatting.GOLD)
                    .append(action("工具与装备",key(mode,longer,focus)+" detail")).append(checkLink(plan)));
                if(incoming!=null)SupplyDesk.personal(p,supply);
                options(p,plan,bag,inventory,incoming,live!=null);
            }else if(view==Page.DETAIL || supply==null)overview(p,plan,bag,inventory,live!=null,incoming);
            else brief(p,plan,bag,inventory,live!=null,incoming);
            return 1;
        }catch(RuntimeException | LinkageError invalid){
            com.mojang.logging.LogUtils.getLogger().debug("Cannot project expedition supplies",invalid);
            return fail(p,"暂时无法核对个人记录或配方，已保留原件。");
        }
    }
    private static Component checkLink(PackingPlan plan){
        return action("查行装",TripCrew.key(plan.mode(),plan.extended())+" check "+plan.focus().key());
    }
    // Starting a journey has already succeeded. An optional missing journal or reader must
    // never cancel it or convert an unavailable survey into an all-clear.
    static void leaving(ServerPlayer p,JourneyBook entry,DepartureBag bag,Focus focus){
        if(!enabled())return;
        try{
            var notes=TravelRecord.find(ledger(p),entry,false);
            if(notes==null || notes.focus()!=focus || !TravelDesk.accepts(entry.mode(),focus))return;
            var plan=PackingPlan.inspect(p,entry.mode(),entry.extended(),focus);
            report(p,plan,bag,true,true);
        }catch(RuntimeException | LinkageError unavailable){
            com.mojang.logging.LogUtils.getLogger().debug("Optional departure check unavailable",unavailable);
            p.sendSystemMessage(Component.literal("行程已保留，随身物资待核。").append(action("重查","trip check")));
        }
    }
    private static void report(ServerPlayer p,PackingPlan plan,DepartureBag inv,boolean live,boolean automatic){
        var result=DepartureCheck.inspect(plan,inv);
        if(automatic && result.ready())return;
        var path=TripCrew.key(plan.mode(),plan.extended());
        var f=plan.focus();
        var text=Component.literal(automatic?"提醒 · ":title(plan)+" · ").withStyle(
            result.ready()?ChatFormatting.GREEN:ChatFormatting.YELLOW);
        text.append(NextAdvice.check(result));
        if(!result.ready()){
            text.append(hover("缺项",result.summary(plan.mode())));
            text.append(link(plan.mode(),plan.extended(),f));
        }
        if(!automatic){
            text.append(checkLink(plan)).append(TripGearDesk.link(plan.mode(),plan.extended()));
            if(TransitDesk.pending(p))text.append(TransitDesk.cancelLink(p));
            else if(!live)text.append(action(result.ready()?"记下行程":"照常出发",path+" start"+(f==Focus.ALL?"":" "+f.key())));
        }
        p.sendSystemMessage(text);
    }
    private static String title(PackingPlan plan){
        return DepartureDesk.title(plan.mode())+(plan.extended()?"长途":"短途")+" · "+plan.focus().title;
    }
    private static String line(String name,int ready,int goal,int made){
        return name+" "+ready+"/"+goal+(made>0?"，可制 "+made:"");
    }
    private static Component hover(String label,String hint){
        return Component.literal(" ["+label+"]").withStyle(style->style.withColor(ChatFormatting.AQUA)
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,Component.literal(hint))));
    }
    private static void brief(ServerPlayer p,PackingPlan plan,HaulBag bag,DepartureBag inv,boolean live,
                              NextAdvice.Delivery incoming){
        var f=plan.focus();
        var path=TripCrew.key(plan.mode(),plan.extended());
        var detail=key(plan.mode(),plan.extended(),f)+" detail";
        var check=DepartureCheck.inspect(plan,inv);
        var advice=NextAdvice.pack(check,unverified(plan,bag,inv),TransitDesk.pending(p),bag.made().tools(),
            bag.made().supply().make(),incoming);
        var row=Component.literal(title(plan)+" · "+advice.text()).withStyle(
            advice.step()==NextAdvice.Step.READY?ChatFormatting.GREEN:ChatFormatting.GOLD);
        switch(advice.step()){
            case OPEN -> row.append(TransitDesk.cancelLink(p));
            case GEAR,AIR -> row.append(TripGearDesk.link(plan.mode(),plan.extended()));
            case MAKE -> row.append(action("看做法",path+" line "+f.key()));
            case WAIT,REVIEW -> row.append(action("核对余单","trip log"));
            case SUPPLY -> {
                if(incoming.linked())row.append(action("只看差额",live?"trip status":"trip log"));
                else row.append(action("生产与补货",path+" line "+f.key()));
            }
            case READY -> {
                if(!live)row.append(action("记下行程",path+" start"+(f==Focus.ALL?"":" "+f.key())));
                else row.append(action("途中余量","trip status"));
            }
            default -> { }
        }
        if(incoming!=null && incoming.linked())row.append(hover("补货账",incoming.summary()));
        if(!check.ready())row.append(hover("随身缺项",check.summary(plan.mode())));
        row.append(action(advice.step()==NextAdvice.Step.TOOL?"看用料":"备料明细",detail));
        if(advice.step()!=NextAdvice.Step.READY)row.append(checkLink(plan));
        p.sendSystemMessage(row);
    }
    private static void overview(ServerPlayer p,PackingPlan plan,HaulBag bag,DepartureBag inv,boolean live,NextAdvice.Delivery incoming){
        var m=plan.mode();
        var path=TripCrew.key(m,plan.extended());
        var refresh=key(m,plan.extended(),plan.focus());
        var header=Component.literal(title(plan)+(live?" · 途中按原规格复核":" · 备料预览")).withStyle(ChatFormatting.GOLD);
        if(!live)header.append(action(plan.extended()?"改短途":"改长途",key(m,!plan.extended(),plan.focus())));
        p.sendSystemMessage(header.append(action("重查",live?"trip pack":refresh)).append(checkLink(plan)));
        if(plan.atHome()>0)p.sendSystemMessage(Component.literal("随身样品可先拓印 "+plan.atHome()+" 项，已为原件留位。")
            .append(action("查样品","traces")));
        personal(p,plan,inv,bag.made());
        quantities(p,plan,inv,bag.made());
        if(bag.made().supply()!=null)options(p,plan,bag,inv,incoming,live);
        else{
            var made=bag.made();
            var target=plan.target(inv.target(m,plan.extended()));
            var output=new JourneyBook.Stock(made.lights().added(m==Mode.DIVE),made.meals().total(),made.powders());
            var gap=target.missing(JourneyLog.stock(inv,m)).missing(output);
            if(!gap.empty())p.sendSystemMessage(Component.literal("现制后还缺 "+ResupplyPlan.list(gap)));
            if(unverified(plan,bag,inv))
                p.sendSystemMessage(Component.literal("部分记录或物品未核实，请先检查。").withStyle(ChatFormatting.YELLOW));
        }
        p.sendSystemMessage(Component.literal("现货含副手，配方只算主背包普通材料。预览不扣物资。").withStyle(ChatFormatting.GRAY));
        var nav=Component.empty();
        if(bag.made().supply()!=null)nav.append(action("目标生产",path+" line "+plan.focus().key()));
        if(HaulDesk.enabled())nav.append(action("看分料",refresh+" split"));
        if(live)nav.append(action("途中余量","trip status"));
        else if(!TransitDesk.pending(p))nav.append(action("换重点",path+" aim")).append(action("记下行程",path+" start"+
            (plan.focus()==Focus.ALL?"":" "+plan.focus().key())));
        p.sendSystemMessage(nav.append(GoalDesk.link(m,plan.extended())).append(action("通用清单",path)));
    }
    private static boolean unverified(PackingPlan plan,HaulBag bag,DepartureBag inv){
        return plan.uncertain() || bag.badNotes() || inv.skipped>0;
    }
    private static void options(ServerPlayer p,PackingPlan plan,HaulBag bag,DepartureBag inv,NextAdvice.Delivery incoming,boolean live){
        if(unverified(plan,bag,inv)){
            p.sendSystemMessage(Component.literal("记录或随身物资待核，暂不能按目标补货。").withStyle(ChatFormatting.YELLOW));
            return;
        }
        var s=bag.made().supply();
        if(TransitDesk.pending(p)){
            p.sendSystemMessage(Component.literal("已有开箱申请，按原提示开箱或先取消。").append(TransitDesk.cancelLink(p)));
            return;
        }
        if(incoming.linked()){
            p.sendSystemMessage(Component.literal(incoming.summary()).append(action("核对补货",live?"trip status":"trip log")));
            return;
        }
        if(s.gaps(true).empty())return;
        var request=TripCrew.key(plan.mode(),plan.extended())+" refill "+plan.focus().key();
        if(s.order().conditional.total()>0)p.sendSystemMessage(Component.literal(
            "供液后可再做 "+s.order().conditional.total()+" 包，届时仍缺行粮 "+s.afterFluid().meals()+"。补货按未供液算。"));
        var gap=s.gaps(false);
        var msg=Component.literal(gap.empty()?"随身材料足够，按清单加工即可。":(s.make().empty()?"仍缺 ":"现制后还缺 ")+ResupplyPlan.list(gap));
        if(!p.getAbilities().instabuild){
            if(!gap.empty())msg.append(action("只补缺口",request));
            if(!gap.equals(s.gaps(true)))msg.append(action("跳过加工，补成品",request+" full"));
        }
        p.sendSystemMessage(msg);
    }
    private static void personal(ServerPlayer p,PackingPlan plan,DepartureBag inv,HaulBag.Production made){
        var m=plan.mode();
        TripGearDesk.summary(p,inv,m,plan.extended(),plan.powder());
        var tools=CrewPersonal.Kit.read(inv);
        var list=new StringJoiner(" · ");
        if(plan.field()>0)list.add("野外待查 "+plan.field()+" 项");
        if(plan.brush())list.add(tools.brush()?"已带刷子":"缺刷子");
        if(plan.glass(loaded.finds()))list.add(tools.glass()?"已带望远镜":"缺望远镜");
        if(plan.observe())list.add((tools.book()?"副手持书，主手举镜":"缺普通书或书与笔")+"，待辨 "+plan.observations()+" 种");
        if(plan.handLight())list.add((PackingPlan.HAND_LIGHTS.stream().anyMatch(id->inv.ready(id)>0)?
            "已带手灯":"带火把或提灯，灵魂款也可")+"，留一只空手");
        if(list.length()>0)p.sendSystemMessage(Component.literal(list.toString()));
        if(plan.focus()==Focus.LIMBO || plan.focus()==Focus.WILD)
            p.sendSystemMessage(Component.literal("此重点不限路线。沿途补给按目的地计算，异闻另查。")
                .append(action("查目标",plan.focus()==Focus.LIMBO?"trip goals limbo":"trip goals wild")));
        else if(plan.field()==0 && plan.focus()!=Focus.ALL && !plan.uncertain())
            p.sendSystemMessage(Component.literal("这个重点目前无需再去当地取样。").append(OutlookDesk.link(plan.extended())));
        if(m==Mode.DIVE)p.sendSystemMessage(Component.literal("穿戴供气 · "+inv.air.advice()+
            (inv.air.worn().uncertain()>0?"，另有未核实项":"")+"。水肺另计。"));
        for(var bill:made.tools()){
            var text=Component.literal(bill.tool().title+" · ");
            if(bill.state()==PackingTool.State.UNCHECKED)text.append("配方未核实，请查配方");
            else{
                boolean ok=bill.state()==PackingTool.State.READY;
                text.append(ok?"可以制作，已预留 ":"还缺 ");
                for(var input:ok?bill.tool().ingredients:bill.missing())text.append(item(input)).append(" ");
            }
            p.sendSystemMessage(text);
        }
    }
    private static void quantities(ServerPlayer p,PackingPlan plan,DepartureBag inv,HaulBag.Production made){
        var m=plan.mode();
        var target=plan.target(inv.target(m,plan.extended()));
        var ready=JourneyLog.stock(inv,m);
        var l=made.lights();
        int lights=l.glow()+l.sea()+(m==Mode.DIVE?l.lanterns():4*l.batches());
        p.sendSystemMessage(Component.literal(line(m==Mode.DIVE?"水下照明":"照明",ready.lights(),target.lights(),lights)
            +" · "+line(FieldRation.valueOf(m.name()).label+"行粮或药水",ready.meals(),target.meals(),made.meals().total())));
        if(target.powders()>0)p.sendSystemMessage(Component.literal(line("显迹粉",ready.powders(),target.powders(),made.powders()))
            .append(action("查工艺","finds "+m.key())));
        if(l.batches()+l.lanterns()+l.glow()+l.sea()+made.meals().total()>0){
            var steps=new StringJoiner(" · ");
            if(l.batches()>0)steps.add("火把 "+l.batches()+" 批");
            if(l.lanterns()>0)steps.add("灯笼 "+l.lanterns());
            if(l.glow()>0)steps.add("荧石 "+l.glow());
            if(l.sea()>0)steps.add("海晶灯 "+l.sea());
            if(made.meals().hand()>0)steps.add("手作 "+made.meals().hand()+" 次");
            if(made.meals().mix()>0)steps.add("加热搅拌 "+made.meals().mix()+" 次");
            p.sendSystemMessage(Component.literal("建议加工 · "+steps));
        }
    }
    private static Component item(Catalog.Bundle b){
        var one=stack(b.withCount(1));
        return one.isEmpty()?Component.literal(b.item()+" ×"+b.count()):
            Component.empty().append(one.getHoverName()).append(b.grade().suffix()+" ×"+b.count());
    }
    static PackingSplit bill(ServerPlayer p,HaulBag bag,Mode mode){
        var plan=bag.plan();
        var kitchen=new EnumMap<Mode,Set<FieldRation.Route>>(Mode.class);
        if(loaded.rations() && plan.raw(FieldRation.WRAP)>0){
            for(var r:FieldRation.values()){
                if(plan.raw(r.food)==0 || !RationRecipes.food(p,r))continue;
                var routes=EnumSet.noneOf(FieldRation.Route.class);
                for(var route:FieldRation.Route.values())if(RationRecipes.valid(p,r,route))routes.add(route);
                kitchen.put(r.mode,routes);
            }
        }
        return PackingSplit.allocate(plan,mode,plan.returned().isEmpty()?List.of():HaulDeals.catalogBids(plan),
            kitchen,bag.grinding());
    }
    private static void split(ServerPlayer p,PackingPlan plan,HaulBag bag,int page){
        var path=key(plan.mode(),plan.extended(),plan.focus());
        var haul=bag.plan();
        var bill=bill(p,bag,plan.mode());
        var rows=new ArrayList<Component>();
        for(var id:new TreeSet<>(haul.carried().keySet())){
            if(HaulPlan.treasure(id) && (haul.gains().containsKey(id) || bag.samples().containsKey(id)))
                rows.add(Component.literal("收藏 · ").append(item(new Catalog.Bundle(id,haul.carried().get(id)))));
        }
        for(var h:haul.holds()){
            String why=switch(h.reason()){
                case SAMPLE -> "拓印留样";
                case TOOL -> "随身工具";
                case CRAFT -> "工具用料";
                case LIGHT -> "照明";
                case MEAL -> "行粮";
                case FLUID -> "待供液";
                case POWDER -> "制粉";
            };
            rows.add(Component.literal("预留 · "+why+" · ").append(item(new Catalog.Bundle(h.id(),h.count()))));
        }
        for(var pick:bill.sale().picks()){
            var bid=pick.bid();
            var line=Component.literal("可售 · ").append(profession(bid.job())).append(" "+bid.level()+"级 · ");
            for(var c:bid.costs())line.append(item(c.withCount(c.count()*pick.batches()))).append(" ");
            rows.add(line.append("→ "+pick.paid()+" 绿宝石（"+pick.batches()+" 笔）"));
        }
        for(var b:bill.batches()){
            var line=Component.literal("余料可选 · ");
            for(var input:b.inputs())line.append(item(input)).append(" ");
            rows.add(line.append("→ "+b.yield()+" 份").append(action(DepartureDesk.title(b.mode())+
                (b.powder()?"显迹粉":"行粮"),(b.powder()?"finds ":"food ")+b.mode().key())));
        }
        bill.left().entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparing(Catalog.Bundle::item)
            .thenComparing(Catalog.Bundle::grade))).forEach(e->rows.add(Component.literal("未分配 · ")
                .append(item(e.getKey().withCount(e.getValue())))));
        int size=loaded.haulPage(),pages=Math.max(1,(rows.size()+size-1)/size);
        page=Math.min(page,pages);
        p.sendSystemMessage(Component.literal(title(plan)+" · 分料 "+page+"/"+pages).withStyle(ChatFormatting.GOLD));
        p.sendSystemMessage(Component.literal(haul.gains().isEmpty()?"当前仅列随身备料。收队后再算本趟余料。":
            "先留样和备料，再按上趟净增配单约 "+bill.sale().total()+" 绿宝石，最后列剩料工艺。"));
        if(bag.badNotes() || plan.uncertain())p.sendSystemMessage(Component.literal("有记录待核，请先查收藏。").withStyle(ChatFormatting.YELLOW));
        if(rows.isEmpty())p.sendSystemMessage(Component.literal("主背包暂无可分配物资。"));
        for(int i=(page-1)*size;i<Math.min(rows.size(),page*size);i++)p.sendSystemMessage(rows.get(i));
        p.sendSystemMessage(Component.literal("按目录原价满库估算。与通用整理、店内现价另算，勿叠加。").withStyle(ChatFormatting.GRAY));
        var nav=Component.empty();
        if(page>1)nav.append(action("上页",path+" split "+(page-1)));
        if(page<pages)nav.append(action("下页",path+" split "+(page+1)));
        if(bag.made().supply()!=null)nav.append(action("目标生产",TripCrew.key(plan.mode(),plan.extended())+" line "+plan.focus().key()));
        p.sendSystemMessage(nav.append(action("重算",path+" split")).append(action("看备料",path)));
    }
}
