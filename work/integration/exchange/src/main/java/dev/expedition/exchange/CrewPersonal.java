package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.CrewPlan.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.SupplyTeams.Group;

/** Private checklist. No returned data is ever added to the crew's record. */
final class CrewPersonal {
    private CrewPersonal(){}
    record Kit(boolean glass,boolean book,boolean brush,boolean compass){
        static Kit read(DepartureBag bag){
            return new Kit(bag.lens,bag.ready("minecraft:book")>0 || bag.ready("minecraft:writable_book")>0,
                bag.ready("minecraft:brush")>0,bag.compass);
        }
        boolean has(Job job){
            return switch(job){
                case GLASS -> glass;
                case BOOK -> book;
                case BRUSH -> brush;
                case COMPASS -> compass;
                default -> throw new IllegalArgumentException("Not a tool");
            };
        }
        List<Job> missing(CrewPlan plan,UUID me,Mode mode){
            var needs=EnumSet.noneOf(Job.class);
            if(plan.wishes().containsKey(me))needs.addAll(plan.wishes().get(me).tools(mode));
            for(var j:Job.values())if(!j.supply && plan.takes(me,j))needs.add(j);
            return needs.stream().filter(j->!has(j)).toList();
        }
    }
    // Reconcile the shared direction against the reader's own journal, never against the proposer.
    static String clue(Wish wish,Mode mode,GoalBook book,GoalRoster.Study study){
        return switch(wish){
            case SURVEY -> "先看地形，约好折返点";
            case WATCH -> study==null?"记录待核":study.size()==0?"暂无已核实的路线对象，随缘观察":
                study.open()==0?"本路线已辨明":"未见 "+study.unknown()+"，初见待辨 "+study.revisit().size();
            case PATTERNS -> book==null?"记录待核":"缺 "+book.patterns(mode)+" 种，先核对手中的陶片";
            case SITES -> book==null?"记录待核":"未拓 "+book.missing(mode)+" 处";
            case RELICS -> {
                if(book==null)yield "记录待核";
                int ready=0,work=0,last=0;
                boolean invalid=false;
                for(var item:book.related(mode)){
                    if(item.state()==Claims.Status.INVALID)invalid=true;
                    if(item.state()==Claims.Status.READY)ready++;
                    if(item.local(mode)){
                        work++;
                        if(item.needs().size()==1)last++;
                    }
                }
                yield "沿途可推进 "+work+" 件，差最后一步 "+last+" 件，待领 "+ready+" 件"+(invalid?"，部分记录待核":"");
            }
        };
    }
    static void show(ServerPlayer p,Group g,CrewRules.Options options,CrewBill bill){
        var me=p.getUUID();
        var plan=g.plan();
        var bag=new DepartureBag(p,g.mode()==Mode.DIVE);
        var kit=Kit.read(bag);
        var line=Component.literal("只给你看").withStyle(ChatFormatting.GOLD)
            .append(action("个人备料",TripCrew.key(g.mode(),g.extended()))).append(GoalDesk.link(g.mode(),g.extended()));
        p.sendSystemMessage(line);
        if(GoalDesk.enabled() && !plan.wishes().isEmpty()){
            var notes=GoalSurvey.inspect(p);
            var study=notes.journal()==null?null:notes.study(g.mode());
            for(var wish:Wish.values())if(plan.wishes().containsValue(wish)){
                String who=plan.wishes().get(me)==wish?"你想":"队友提议";
                p.sendSystemMessage(Component.literal(who+wish.label+" · 个人提示　"+clue(wish,g.mode(),notes.book(),study)));
            }
            if(notes.trouble())p.sendSystemMessage(Component.literal("有个人记录未核实，请在探索目标里核对。"));
        }
        var tools=new StringJoiner("、");
        var supplies=new StringJoiner("、");
        var handoff=new StringJoiner("、");
        for(var job:Job.values())if(options.jobs().contains(job)){
            var row=bill.lines().get(job);
            if(row!=null){
                var label=CrewDesk.label(g,job);
                if(plan.takes(me,job))supplies.add(label+" ×"+row.toMake().get(me));
                int delta=row.personalTransfer();
                if(delta!=0)handoff.add((delta>0?"可接":"可给")+label+" ×"+Math.abs(delta));
            }else if(!job.supply && plan.takes(me,job)){
                boolean first=plan.volunteers(job).get(0).equals(me);
                tools.add((first?"主带":"备用")+job.label+(kit.has(job)?"（已带）":"（待备）"));
            }
        }
        if(tools.length()>0)p.sendSystemMessage(Component.literal("你认领的工具 · "+tools));
        var missing=kit.missing(plan,me,g.mode());
        if(!missing.isEmpty())p.sendSystemMessage(Component.literal("按你的意向和认领，还需带上或借用 "+
            String.join("、",missing.stream().map(j->j.label).toList())).withStyle(ChatFormatting.YELLOW));
        var useful=plan.openTools(g.mode(),options).stream().filter(kit::has).map(j->j.label).toList();
        if(!useful.isEmpty())p.sendSystemMessage(Component.literal("你带了"+String.join("、",useful)+"，尚无人认领。")
            .append(action("去认领","trip plan tools")));
        if(supplies.length()>0)p.sendSystemMessage(Component.literal("你负责补齐 · "+supplies));
        if(handoff.length()>0)p.sendSystemMessage(Component.literal("现货调剂 · "+handoff));
        if(g.mode()==Mode.DIVE)p.sendSystemMessage(Component.literal("你的供气 · "+bag.air.advice()
            +(bag.air.worn().uncertain()>0?"，另有未核实项":"")));
        if(!plan.has(me))p.sendSystemMessage(Component.literal("还没有公开选择。可以只随队，也可以从下方认领。"));
        if(bag.skipped>0)p.sendSystemMessage(Component.literal("你有 "+bag.skipped+" 堆异常物品未计入。"));
    }
}
