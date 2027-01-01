package dev.expedition.exchange;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.OutlookPlan.*;
import static dev.expedition.exchange.OutlookResearch.Source;
import static net.minecraft.commands.Commands.*;

/** Each button re-reads only the requesting player's personal record. No cached plan or automatic action. */
final class OutlookDesk {
    private OutlookDesk(){}
    enum Page {
        OVERVIEW("","下一趟"), HOME("home","归来研究"), ROUTES("routes","各地去处"),
        REVISIT("revisit","再访"), NEW("new","探新");
        final String key,title;
        Page(String key,String title){this.key=key;this.title=title;}
        String path(boolean longer){
            return "trip next"+(longer?" long":"")+(key.isEmpty()?"":" "+key);
        }
        MutableComponent link(boolean longer){return action(title,path(longer));}
    }
    static boolean enabled(){return loaded.outlookPage()>0 && GoalDesk.enabled();}
    static Component link(boolean longer){
        return enabled()?Page.OVERVIEW.link(longer):Component.empty();
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        return branch("next",false).then(branch("long",true));
    }
    private static LiteralArgumentBuilder<CommandSourceStack> branch(String key,boolean longer){
        var base=literal(key).executes(c->show(c.getSource().getPlayerOrException(),Page.OVERVIEW,longer,1));
        for(var section:Page.values())if(section!=Page.OVERVIEW)
            base.then(literal(section.key).executes(c->show(c.getSource().getPlayerOrException(),section,longer,1))
                .then(argument("page",IntegerArgumentType.integer(1,256)).executes(c->
                    show(c.getSource().getPlayerOrException(),section,longer,IntegerArgumentType.getInteger(c,"page")))));
        return base;
    }
    private static Component muted(String s){return Component.literal(s).withStyle(ChatFormatting.GRAY);}
    private static int show(ServerPlayer p,Page page,boolean longer,int number){
        if(!enabled())return fail(p,"下一趟建议或个人探索目标未启用。");
        if(!GoalDesk.eligible(p))return fail(p,"请本人关闭容器后再查远征建议。");
        var tag=ledger(p);
        if(tag==null)return fail(p,"个人记录异常，暂时无法核对。");
        var history=OutlookHistory.read(tag,p.getUUID(),JourneyLog.enabled(),TravelDesk.enabled(),loaded.discovery());
        var survey=GoalSurvey.inspect(p,false);
        var home=OutlookResearch.EMPTY;
        boolean partial=BestiaryDesk.enabled() && survey.journal()==null;
        if(DiscoveryDesk.enabled())try{
            var valid=EnumSet.noneOf(Discovery.Site.class);
            var leads=GoalSurvey.leads(p,valid);
            home=OutlookResearch.read(loaded.discovery(),tag,p.getUUID(),valid,leads,survey.bag(),history);
        }catch(RuntimeException invalid){partial=true;}
        var limbo=LimboField.active()?GoalLimbo.read(tag,LimboField.hazards(),LimboField.shore(),LimboField.archive()):null;
        var plan=OutlookPlan.build(home,history,survey,limbo,loaded.finds());
        var lines=new ArrayList<Component>();
        if(page==Page.OVERVIEW)overview(lines,home,plan,history,longer);
        else if(page==Page.HOME)research(lines,home,plan);
        else destinations(lines,home,plan,page,longer);
        int size=page==Page.OVERVIEW?Math.max(1,lines.size()):loaded.outlookPage();
        int pages=Math.max(1,(lines.size()+size-1)/size);
        number=Math.min(pages,number);
        var top=Component.literal(page.title+(longer?" · 长途":" · 短途")+(pages>1?" "+number+"/"+pages:""))
            .withStyle(ChatFormatting.GOLD).append(action(longer?"看短途":"看长途",page.path(!longer)))
            .append(action("重查",page.path(longer)+(page==Page.OVERVIEW?"":" "+number)));
        if(page!=Page.OVERVIEW)top.append(link(longer));
        p.sendSystemMessage(top);
        if(page==Page.OVERVIEW)SourceDesk.outlook(p,longer);
        if(partial || plan.uncertain())p.sendSystemMessage(Component.literal("有记录待核，只列可确认的部分。").withStyle(ChatFormatting.YELLOW));
        if(history.active())p.sendSystemMessage(muted("行程中，按目前随身样品预览。收队后再核对带回的东西。"));
        if(page!=Page.HOME && home.portable()>0)
            p.sendSystemMessage(Component.empty().append(Page.HOME.link(longer))
                .append(" 随身 "+home.portable()+" 种可拓。路线按先拓印后仍缺的内容推荐。"));
        for(int i=(number-1)*size;i<Math.min(number*size,lines.size());i++)p.sendSystemMessage(lines.get(i));
        var nav=Component.empty();
        if(number>1)nav.append(action("上页",page.path(longer)+" "+(number-1)));
        if(number<pages)nav.append(action("下页",page.path(longer)+" "+(number+1)));
        for(var other:Page.values())if(other!=page && other!=Page.OVERVIEW)nav.append(other.link(longer));
        p.sendSystemMessage(nav.append(action("出发清单","trip")));
        return 1;
    }
    private static void overview(List<Component> lines,OutlookResearch home,OutlookPlan plan,OutlookHistory history,boolean longer){
        var here=new StringJoiner(" · ");
        if(home.sites()>0)here.add("能补 "+home.sites()+" 处");
        if(home.patterns()>0)here.add("能拓 "+home.patterns()+" 纹");
        if(home.unlocks()>0)here.add("可合拓 "+home.unlocks()+" 件");
        int ready=home.ready()+(plan.book()?1:0);
        if(ready>0)here.add("待领 "+ready+" 项");
        if(home.samples(Source.CHECK)>0)here.add("先查存货 "+home.samples(Source.CHECK)+" 种");
        if(here.length()>0)lines.add(Component.literal("先在家看 · "+here).withStyle(ChatFormatting.GREEN));
        if(!plan.routes().isEmpty()){
            var first=plan.routes().get(0);
            lines.add(row(first,longer,Page.ROUTES));
            if(first.why()==Why.CHECK)lines.add(muted("先翻翻仓库，找不到再出门。"));
            else if(first.why()==Why.FINISH)lines.add(muted("合拓按一处地点和两组陶纹核对。同组只要一种。"));
            if(!first.steps().isEmpty() && first.why()!=Why.CHECK)lines.add(muted(first.steps().get(0)+"。"));
            plan.newPlaces().stream().filter(r->r.mode()!=first.mode()).findFirst()
                .ifPresent(r->lines.add(row(r,longer,Page.NEW)));
        }else if(!plan.limbo() && plan.unplaced()==0)lines.add(muted("暂无可确认的外出目标。"));
        extras(lines,plan);
        if(history.previous()!=null){
            var line=Component.literal("上趟 · "+DepartureDesk.title(history.previous()));
            if(TravelDesk.enabled())line.append(action("回看见闻","trip notes last"));
            if(HaulDesk.enabled())line.append(action("整理收获","trip sort"));
            lines.add(line);
        }
    }
    private static void research(List<Component> lines,OutlookResearch home,OutlookPlan plan){
        if(home.portable()>0){
            var suggestion=Component.literal(" [填入拓印指令]").withStyle(s->s.withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND,"/mozu traces copy")));
            lines.add(Component.literal("能补 "+home.sites()+" 处、"+home.patterns()+" 纹。回车确认，保留原件。").append(suggestion));
        }
        for(var reward:home.rewards())if(!reward.projected()){
            if(reward.relic()!=null){
                var r=reward.relic();
                lines.add(Component.literal("待领 · "+r.name+" · "+r.effect).append(DiscoveryDesk.offer(r)));
            }else{
                var v=reward.volume();
                var node=reward.node();
                lines.add(Component.literal(node.title()+" · 二选一").append(DiscoveryDesk.button(v,node,"gear",true))
                    .append(DiscoveryDesk.button(v,node,"materials",true)));
            }
        }
        if(plan.book())lines.add(Component.literal("同行簿已达条件。生存模式下车后用 /mozu limbo book 领取。"));
        if(home.unlocks()>0)lines.add(muted("拓印后可合拓 "+home.unlocks()+" 件旧物。拓好再重查。"));
        for(var reward:home.rewards())if(reward.projected())lines.add(muted("拓印后可选补给 · "+reward.node().title()));
        if(loaded.finds())for(var mode:Mode.values())if(home.training().contains(mode))
            lines.add(muted("拓印后"+mode.title+"显迹粉可多辨一处。"));
        for(var volume:Discovery.Volume.values())if(home.endings().contains(volume))
            lines.add(muted("拓印后可读完「"+volume.title+"」卷。"));
        for(var s:home.samples()){
            var item=stack(new Catalog.Bundle(s.id(),1));
            var line=Component.literal(switch(s.source()){
                case NET -> "随身 · 上趟同类净增 ";
                case BAG -> "随身可拓 ";
                case CHECK -> "收队时带过，查存货 ";
            }).append(item.isEmpty()?Component.literal("样品待核"):item.getItem().getDescription());
            for(var site:s.sites())line.append(action(loaded.discovery().pages().get(site).place(),DiscoveryDesk.link(site)));
            lines.add(line);
        }
        if(lines.isEmpty())lines.add(muted("没有可确认的随身研究或待领记录。"));
        else lines.add(muted("按当前背包和副手核对。收队清单不能证明存货仍在，领奖时还要核对空位。"));
    }
    private static void destinations(List<Component> lines,OutlookResearch home,OutlookPlan plan,Page page,boolean longer){
        var routes=switch(page){
            case REVISIT -> plan.revisits();
            case NEW -> plan.newPlaces();
            default -> plan.routes();
        };
        for(var r:routes){
            lines.add(row(r,longer,page));
            if(page==Page.ROUTES)for(var step:r.steps())lines.add(muted(step+"。"));
            if(page!=Page.NEW && home.remaining()!=null){
                var known=Component.empty();
                for(var stop:home.remaining().at(r.mode()))
                    if(stop.known()!=null && stop.needsWork() && stop.stage()!=GoalBook.Stage.PAUSED){
                        var site=stop.known();
                        known.append(action(loaded.discovery().pages().get(site).place(),DiscoveryDesk.link(site)));
                    }
                if(!known.getSiblings().isEmpty())lines.add(known);
            }
            if(page!=Page.REVISIT && !r.rumor().isEmpty())lines.add(muted("传闻 · "+r.rumor()));
        }
        if(lines.isEmpty())lines.add(muted("这个方向暂无可推荐的路线。"));
        if(page==Page.ROUTES)extras(lines,plan);
        lines.add(muted("多条路线可能推进同一项。异闻不保证遇见，点探索目标可核对工具。"));
    }
    private static Component row(Route r,boolean longer,Page page){
        var label=page==Page.NEW?"探新":page==Page.REVISIT?"再访":r.why().label;
        var line=Component.literal(label+" · ").append(action(DepartureDesk.title(r.mode()),TripCrew.key(r.mode(),longer)))
            .append(GoalDesk.link(r.mode(),longer)).append(PackingDesk.link(r.mode(),longer,r.packingFocus()));
        var detail=new StringJoiner(" · ");
        if(page!=Page.REVISIT){
            if(r.missing()>0)detail.add("未访 "+r.missing()+" 处");
            if(r.unseen()>0)detail.add("未见 "+r.unseen()+" 种");
        }
        if(page!=Page.NEW){
            if(r.revisit()>0)detail.add("待查 "+r.revisit()+" 处");
            if(r.seen()>0)detail.add("待辨 "+r.seen()+" 种");
        }
        if(page==Page.ROUTES){
            if(r.patterns()>0)detail.add("缺纹 "+r.patterns());
            if(r.relicSteps()>0)detail.add("合拓条件 "+r.relicSteps()+" 项");
            if(r.recent()>0)detail.add("上趟留下 "+r.recent()+" 条");
        }
        return line.append(" "+detail);
    }
    private static void extras(List<Component> lines,OutlookPlan plan){
        if(plan.unplaced()>0)lines.add(Component.empty().append(action("异闻补录","trip goals wild"))
            .append(" 另有 "+plan.unplaced()+" 种缺少可靠的路线线索。"));
        if(plan.limbo()){
            var text=new StringJoiner(" · ");
            if(plan.anomalies()>0)text.add("异常与遗物缺 "+plan.anomalies()+" 对");
            if(plan.stories()>0)text.add("合影与遗址奇遇缺 "+plan.stories()+" 项");
            lines.add(Component.empty().append(action("边狱另查","trip goals limbo")).append(" "+text));
        }
    }
}
