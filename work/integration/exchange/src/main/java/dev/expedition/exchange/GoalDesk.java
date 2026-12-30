package dev.expedition.exchange;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayer;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.GoalBook.*;
import static net.minecraft.commands.Commands.*;

final class GoalDesk {
    private static final String ROOT="trip goals";
    private GoalDesk(){}
    static boolean enabled(){
        return loaded.goalPage()>0 && loaded.departure().enabled()
            && (DiscoveryDesk.enabled() || BestiaryDesk.enabled() || LimboField.active());
    }
    static boolean eligible(ServerPlayer p){
        return !(p instanceof FakePlayer) && !p.isSpectator() && p.isAlive() && !p.isRemoved()
            && p.containerMenu==p.inventoryMenu && p.server.getPlayerList().getPlayer(p.getUUID())==p;
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("goals").executes(c->show(c.getSource().getPlayerOrException(),null,false,false,1));
        for(var m:Mode.values())root.then(pages(m.key(),m,false));
        root.then(pages("wild",null,false));
        root.then(literal("limbo").executes(c->limbo(c.getSource().getPlayerOrException())));
        return root;
    }
    static LiteralArgumentBuilder<CommandSourceStack> route(Mode m,boolean extended){
        return pages("goals",m,extended);
    }
    private static LiteralArgumentBuilder<CommandSourceStack> pages(String branch,Mode mode,boolean extended){
        return literal(branch).executes(c->show(c.getSource().getPlayerOrException(),mode,extended,true,1))
            .then(argument("page",IntegerArgumentType.integer(1,64)).executes(c->
                show(c.getSource().getPlayerOrException(),mode,extended,true,IntegerArgumentType.getInteger(c,"page"))));
    }
    private static String path(Mode m,boolean extended){
        return m==null?ROOT+" wild":TripCrew.key(m,extended)+" goals";
    }
    static Component link(Mode m,boolean extended){
        if(!enabled())return Component.empty();
        return action("探索目标",m==null || !DiscoveryDesk.enabled() && !BestiaryDesk.enabled()?ROOT:path(m,extended));
    }
    static void shortcut(ServerPlayer p,Mode m,boolean extended){
        if(!enabled() || !eligible(p))return;
        var line=Component.empty().append(link(m,extended)).append(OutlookDesk.link(extended));
        if(m!=null && (DiscoveryDesk.enabled() || BestiaryDesk.enabled())){
            var snapshot=GoalSurvey.inspect(p);
            line.append(" "+snapshot.summary(m));
            if(snapshot.trouble())line.append(" · 有图鉴未核实");
        }else line.append(" 只看个人缺页，不标坐标。");
        p.sendSystemMessage(line);
    }
    private static MutableComponent heading(String s){
        return Component.literal(s).withStyle(ChatFormatting.GOLD);
    }
    private static MutableComponent faint(String s){
        return Component.literal(s).withStyle(ChatFormatting.GRAY);
    }
    private static int show(ServerPlayer p,Mode mode,boolean extended,boolean details,int page){
        if(!enabled())return fail(p,"行前目标或对应图鉴未启用。");
        if(!eligible(p))return fail(p,"请本人关闭菜单后查看。");
        var s=GoalSurvey.inspect(p);
        if(s.trouble())p.sendSystemMessage(Component.literal("有个人记录未能核实，已略过该册。原记录未改动。").withStyle(ChatFormatting.YELLOW));
        if(!details)return index(p,s);
        if(mode==null && s.journal()==null)return fail(p,"当前无法读取异闻录。");
        var lines=new ArrayList<Component>();
        if(mode!=null && s.book()!=null)places(s,mode,lines);
        var study=s.study(mode);
        if(study.size()>0)creatures(s,mode,study,lines);
        String title=mode==null?"异闻补录":DepartureDesk.title(mode);
        int size=loaded.goalPage();
        int total=Math.max(1,(lines.size()+size-1)/size);
        page=Math.min(total,page);
        var top=heading(title+" · "+page+"/"+total).append(action("换目的地",ROOT));
        if(mode!=null)top.append(action("查备料",TripCrew.key(mode,extended))).append(CrewDesk.link()).append(TravelDesk.aimLink(mode,extended)).append(OutlookDesk.link(extended));
        p.sendSystemMessage(top);
        if(mode!=null)p.sendSystemMessage(faint(s.summary(mode)));
        if(lines.isEmpty())p.sendSystemMessage(faint("这条路线暂无可补的记录。"));
        for(int i=(page-1)*size;i<Math.min(lines.size(),page*size);i++)p.sendSystemMessage(lines.get(i));
        var nav=Component.empty();
        if(page>1)nav.append(action("上页",path(mode,extended)+" "+(page-1)));
        if(page<total)nav.append(action("下页",path(mode,extended)+" "+(page+1)));
        if(mode!=null && s.journal()!=null)nav.append(action("异闻补录",ROOT+" wild"));
        if(LimboField.active())nav.append(action("边狱",ROOT+" limbo"));
        nav.append(action("重查",path(mode,extended)+" "+page));
        p.sendSystemMessage(nav);
        return 1;
    }
    private static int index(ServerPlayer p,GoalSurvey s){
        p.sendSystemMessage(heading("行前拾遗 · 个人缺页").append(action("备料","trip")).append(CrewDesk.link()));
        if(OutlookDesk.enabled())p.sendSystemMessage(Component.empty().append(OutlookDesk.link(false)).append(" 先看随身研究和再访建议。"));
        else if(s.book()!=null)s.book().suggest().ifPresent(a->{
            String tip=switch(a.priority()){
                case 0 -> "包里已有样品，先核对";
                case 1 -> "有一件旧物等你领取";
                case 2 -> "一件旧物只差最后一笔";
                case 3 -> "有旧线索待比对";
                default -> "可以从这里开始";
            };
            p.sendSystemMessage(Component.literal(tip).append(action(DepartureDesk.title(a.mode()),path(a.mode(),false))));
        });
        if(DiscoveryDesk.enabled() || BestiaryDesk.enabled())for(var m:Mode.values())
            p.sendSystemMessage(Component.empty().append(action(DepartureDesk.title(m),path(m,false))).append(" "+s.summary(m)));
        if(s.journal()!=null){
            var study=s.study(null);
            p.sendSystemMessage(Component.empty().append(action("异闻补录",ROOT+" wild"))
                .append(" 未见 "+study.unknown()+" · 初见待辨 "+study.revisit().size()));
        }
        if(LimboField.active())p.sendSystemMessage(Component.empty().append(action("边狱",ROOT+" limbo"))
            .append(" 同行簿、遗物与潮间旧迹"));
        p.sendSystemMessage(faint("未访只留传闻。各行可能指向同一件旧物或同一种生物，不保证遇见。"));
        return 1;
    }
    private static MutableComponent known(Discovery.Site site){
        return action(loaded.discovery().pages().get(site).place(),DiscoveryDesk.link(site));
    }
    private static MutableComponent preview(String label,List<String> ids){
        var text=Component.literal(label);
        if(ids.isEmpty())return text;
        var tip=Component.empty();
        for(var id:ids){
            var item=stack(new Catalog.Bundle(id,1));
            if(!tip.getSiblings().isEmpty())tip.append("\n");
            tip.append(item.isEmpty()?Component.literal("样品未加载"):item.getItem().getDescription());
        }
        return text.append(" ◇").withStyle(s->s.withColor(ChatFormatting.AQUA)
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,tip)));
    }
    private static void places(GoalSurvey s,Mode m,List<Component> lines){
        var view=s.book();
        int hidden=0,paused=0;
        var rumors=new StringJoiner("\n");
        for(var stop:view.at(m)){
            if(!stop.needsWork())continue;
            if(stop.stage()==Stage.PAUSED){paused++;continue;}
            if(stop.known()==null){hidden++;rumors.add(stop.rumor());continue;}
            var line=Component.empty().append(known(stop.known()));
            if(stop.canCopy())line.append(" · 随身可拓，点地点核对");
            else if(stop.stage()==Stage.UNVISITED)line.append(" · 需重获线索");
            else line.append(stop.stamped()?" · 待补纹":" · 需同类实物");
            if(stop.missing()>0)line.append(preview(" · 缺纹 "+stop.missing()+" 种",stop.reveal()));
            if(!stop.carriedPieces().isEmpty())line.append(" · 已带新纹 "+stop.carriedPieces().size()+" 种");
            if(stop.canCopy())lines.add(0,line);
            else lines.add(line);
        }
        if(hidden>0){
            var tip=Component.literal(rumors.toString());
            String first=rumors.toString().lines().findFirst().orElseThrow();
            lines.add(faint("未访 "+hidden+" 处 · "+first+(hidden>1?" [悬停看其余传闻]":""))
                .withStyle(s1->s1.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,tip))));
        }
        if(paused>0)lines.add(faint("有 "+paused+" 处发现条件未核实，暂缓拓印。"));
        for(var relic:view.related(m)){
            if(relic.state()==Claims.Status.CLAIMED)continue;
            var line=legacy(relic,m);
            if(relic.state()==Claims.Status.READY || relic.canCopy(m))lines.add(0,line);
            else lines.add(line);
        }
        if(view.patterns(m)>0)lines.add(faint((s.bag().contains("minecraft:brush")?"已带刷子":"建议带刷子")
            +"。主世界亲自刷扫，留好陶片。悬停 ◇ 看缺纹，点地点核对。"));
    }
    private static Component legacy(Legacy r,Mode here){
        if(r.state()==Claims.Status.INVALID)return faint("有一件旧物的领取记录异常，暂不推荐。");
        if(r.state()==Claims.Status.READY){
            var relic=r.revealed();
            return heading("合拓完成 · "+relic.name+" · "+relic.effect).append(DiscoveryDesk.offer(relic));
        }
        var text=Component.literal(DepartureDesk.title(r.home())+"的旧物 · "+(3-r.needs().size())+"/3");
        for(var need:r.needs()){
            text.append(preview(need.pattern()?" · 陶纹任选一件":" · 缺地点拓印",need.choices()));
            if(need.paused())text.append("（规则待核）");
            else if(need.known()!=null)text.append(known(need.known()));
            else if(here==need.mode())text.append("（沿途）");
            else text.append(action(DepartureDesk.title(need.mode()),path(need.mode(),false)));
            if(need.ready())text.append("（已带）");
        }
        return text;
    }
    private static void creatures(GoalSurvey s,Mode mode,GoalRoster.Study study,List<Component> lines){
        String scope=mode==null?"全册 · 含未核实栖地的条目":mode==Mode.MINE?"地下暗处可留意":
            mode==Mode.RUIN?"如经过遗迹类口袋，留意驻军候选":"如经过沿途口袋，留意驻军候选";
        lines.add(faint(scope+" · 未见 "+study.unknown()+" · 已辨明 "+study.done()+"/"+study.size()));
        if(study.open()==0)return;
        if(mode==null){
            var chapters=new StringJoiner(" · ");
            for(var section:Bestiary.Section.values()){
                var chapter=s.roster().chapter(section,s.journal(),s.present());
                if(chapter.open()>0)chapters.add(section.title+"卷缺 "+chapter.open());
            }
            lines.add(faint(chapters.toString()));
        }
        var gear=new StringJoiner(" · ");
        if(!s.bag().contains("minecraft:spyglass"))gear.add("缺望远镜");
        if(!s.bag().contains("minecraft:book") && !s.bag().contains("minecraft:writable_book"))gear.add("缺普通书或书与笔");
        if(gear.length()==0)gear.add("观测用具已齐");
        lines.add(faint(gear+"。副手持书，主手举镜。只列可能遇见的对象。"));
        for(var animal:study.revisit()){
            var id=animal.id();
            var row=Component.literal("再观察 ").append(action(BestiaryDesk.name(id),BestiaryDesk.link(Bestiary.Section.of(id),id)));
            if(!animal.tiers().isEmpty()){
                var tiers=new StringJoiner("、");
                animal.tiers().stream().sorted().forEach(n->tiers.add(""+n));
                row.append(" · "+tiers+" 级口袋候选");
            }
            lines.add(row);
        }
    }
    private static String remaining(int n,int total){
        return n<0?"记录待核":n==total?"已全":"缺 "+(total-n);
    }
    private static int limbo(ServerPlayer p){
        if(!enabled() || !LimboField.active())return fail(p,"边狱观测未启用。");
        if(!eligible(p))return fail(p,"请本人关闭菜单后查看。");
        var info=GoalLimbo.read(ledger(p),LimboField.hazards(),LimboField.shore(),LimboField.archive());
        p.sendSystemMessage(heading("边狱 · 行前余页").append(action("换目的地",ROOT)));
        if(!info.valid())
            p.sendSystemMessage(faint("同行簿或领取记录异常，暂不推荐三异。"));
        else{
            var row=Component.literal("三异与随附遗物 · 尚缺 "+info.missing()+" 对");
            for(var k:info.found())row.append(" · "+k.name+"／"+k.relic);
            p.sendSystemMessage(row);
            if(info.missing()>0){
                var bag=DiscoveryDesk.carried(p);
                boolean light=List.of("minecraft:torch","minecraft:soul_torch","minecraft:lantern","minecraft:soul_lantern")
                    .stream().anyMatch(bag::contains);
                p.sendSystemMessage(faint((light?"已带手灯":"备一支火把或一盏灯")+"，留一格空手。灯熄了，再听一会儿。"));
            }
            if(info.book()==Claims.Status.INVALID)p.sendSystemMessage(faint("同行簿领取记录待核。"));
            if(info.missing()==0)p.sendSystemMessage(Component.literal(info.book()==Claims.Status.READY?
                "同行簿可领，生存模式用 /mozu limbo book。":"三异已收录。").append(action("翻阅","limbo read")));
        }
        if(info.tide()!=GoalLimbo.OFF){
            var line=Component.literal(info.tide()<0?"潮汐记录待核":"潮汐异象与遗物 · 尚缺 "+info.missingTides()+" 对");
            for(var k:info.earned())line.append(" · "+k.creature+"／"+k.relic);
            p.sendSystemMessage(line);
            if(info.missingTides()>0)p.sendSystemMessage(faint("涨潮时留意天气的变化。别在潮眼里翻书。"));
        }
        if(info.echoes()!=GoalLimbo.OFF)
            p.sendSystemMessage(faint("退潮合影 · "+remaining(info.echoes(),3)+"。留意刚退水的地方。"));
        if(info.ruins()!=GoalLimbo.OFF){
            var row=Component.literal("常驻遗址 · "+remaining(info.ruins(),3)+"　潮间奇遇 · "+remaining(info.rare(),2));
            if(info.ruins()>0 || info.rare()>0)row.append(action("已读残章","limbo journal"));
            p.sendSystemMessage(row);
        }
        p.sendSystemMessage(faint("这里只核对收录。不会预报潮时、转移地点或发放物品。"));
        return 1;
    }
}
