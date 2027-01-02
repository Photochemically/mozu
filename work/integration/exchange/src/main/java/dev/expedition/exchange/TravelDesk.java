package dev.expedition.exchange;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.TravelRecord.Focus;
import static dev.expedition.exchange.TravelReport.Topic.*;
import static dev.expedition.exchange.TravelReport.*;

/** Reads only the caller's discovery records on demand. Does not consult the world or other players. */
final class TravelDesk {
    private TravelDesk(){}
    static boolean enabled(){
        return loaded.notePage()>0 && JourneyLog.enabled() &&
            (DiscoveryDesk.enabled() || BestiaryDesk.enabled() || LimboField.active());
    }
    static boolean accepts(Mode mode,Focus f){
        return enabled() && f.available(mode,DiscoveryDesk.enabled(),BestiaryDesk.enabled(),LimboField.active());
    }
    private static TravelFrame capture(ServerPlayer p,CompoundTag tag,Mode mode){
        var r=new TravelFrame.Reader();
        if(DiscoveryDesk.enabled()){
            try{
                var valid=EnumSet.noneOf(Discovery.Site.class);
                var leads=GoalSurvey.leads(p,valid);
                r.traces(loaded.discovery(),tag,p.getUUID(),valid,leads);
            }catch(RuntimeException bad){r.unavailable(TravelFrame.PRINTS);}
        }
        if(BestiaryDesk.enabled())r.animals(tag,p.getUUID(),mode,GoalSurvey.candidates(),BestiaryDesk::present);
        if(LimboField.active())r.limbo(tag,LimboField.hazards(),LimboField.shore(),LimboField.archive());
        return r.frame();
    }
    static TravelFrame.Paper paper(){
        return DiscoveryDesk.enabled()?TravelFrame.Paper.of(loaded.discovery()):null;
    }
    static void begin(ServerPlayer p,CompoundTag tag,JourneyBook trip,Focus f){
        var receipt=Component.literal("已记下 "+JourneyDesk.title(trip)).withStyle(ChatFormatting.GOLD);
        if(enabled()){
            boolean captured=false;
            try{captured=TravelRecord.begin(tag,trip,f,capture(p,tag,trip.mode()));}
            catch(RuntimeException | LinkageError unavailable){ /* Keep the supply receipt. */ }
            if(captured)receipt.append(" · "+f.title).append(action("对照","trip notes now 1 "+trip.key()));
            else receipt.append(" · 行前图鉴未能记下");
        }
        p.sendSystemMessage(receipt.append(action("途中余量","trip status")).append(" 返回后先清点再卸货")
            .append(action("回程清点","trip return check "+trip.key())));
    }
    static void finish(ServerPlayer p,CompoundTag tag,JourneyBook live){
        if(!enabled())return;
        try{
            if(!TravelRecord.finish(tag,live,capture(p,tag,live.mode())))
                warn(p,"这趟没有可配对的行前图鉴，物资已清点。");
        }catch(RuntimeException bad){warn(p,"这趟见闻未能封存，已保留原记录。物资已清点。");}
    }
    static Component aimLink(Mode mode,boolean extended){
        return enabled()?action("选重点",TripCrew.key(mode,extended)+" aim"):Component.empty();
    }
    static LiteralArgumentBuilder<CommandSourceStack> aim(Mode mode,boolean extended){
        return literal("aim").executes(c->preview(c.getSource().getPlayerOrException(),mode,extended));
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("notes").executes(c->show(c.getSource().getPlayerOrException(),null,1,null));
        for(var v:TravelView.values())root.then(literal(v.path)
            .executes(c->show(c.getSource().getPlayerOrException(),v,1,null))
            .then(argument("page",IntegerArgumentType.integer(1,128))
                .executes(c->show(c.getSource().getPlayerOrException(),v,IntegerArgumentType.getInteger(c,"page"),null))
                .then(argument("key",StringArgumentType.word()).executes(c->show(c.getSource().getPlayerOrException(),
                    v,IntegerArgumentType.getInteger(c,"page"),StringArgumentType.getString(c,"key"))))));
        return root;
    }
    private static void warn(ServerPlayer p,String line){
        p.sendSystemMessage(Component.literal(line).withStyle(ChatFormatting.YELLOW));
    }
    private static String title(Mode mode,boolean extended){
        return DepartureDesk.title(mode)+(extended?"长途":"短途");
    }
    private static int preview(ServerPlayer p,Mode mode,boolean extended){
        if(!enabled() || !JourneyLog.eligible(p))return fail(p,"当前无法查看远征见闻。");
        var tag=ledger(p);
        if(tag==null)return fail(p,"个人记录无法读取。");
        if(tag.contains(JourneyBook.LIVE)){
            p.sendSystemMessage(Component.literal("这趟行程的重点已经记好。").append(action("查看途中见闻","trip notes")));
            return 0;
        }
        if(TransitDesk.pending(p)){
            p.sendSystemMessage(Component.literal("领料后再选行程重点。").append(TransitDesk.cancelLink(p)));
            return 0;
        }
        var from=capture(p,tag,mode);
        var index=paper();
        var base=compare(mode,Focus.ALL,index,from,from);
        var key=TripCrew.key(mode,extended);
        p.sendSystemMessage(Component.literal(title(mode,extended)+" · 点重点名称记行程，点备料先预览").withStyle(ChatFormatting.GOLD)
            .append(GoalDesk.link(mode,extended)).append(action("返回清单",key)));
        p.sendSystemMessage(Component.empty().append(action("记下行程",key+" start")).append(PackingDesk.link(mode,extended,Focus.ALL)).append(" 对照本路线全部缺页。"));
        for(var f:Focus.values())if(f!=Focus.ALL && accepts(mode,f)){
            var report=f==Focus.WILD || f==Focus.LIMBO?compare(mode,f,index,from,from):base;
            var labels=new StringJoiner(" · ");
            for(var g:report.goals())if(g.metric().focus==f)labels.add(g.metric().label+"缺 "+g.needed());
            if(labels.length()>0)p.sendSystemMessage(Component.empty().append(action(f.title,key+" start "+f.key()))
                .append(PackingDesk.link(mode,extended,f)).append(" "+labels));
        }
        if(!base.warnings().isEmpty())warn(p,String.join("，",base.warnings()));
        p.sendSystemMessage(Component.literal("重点优先列出。全册和边狱不限路线，其他新发现也会记录。").withStyle(ChatFormatting.GRAY));
        return 1;
    }
    static void summary(ServerPlayer p,JourneyBook trip,boolean closed){
        if(!enabled())return;
        try{
            var tag=ledger(p);
            var notes=TravelRecord.find(tag,trip,closed);
            if(notes==null)return;
            var view=closed?TravelView.LAST:TravelView.NOW;
            var r=view.report(notes,paper(),closed?null:capture(p,tag,trip.mode()));
            p.sendSystemMessage(Component.literal(r.headline()).append(action("对照见闻",view.link(trip,1))));
        }catch(RuntimeException bad){warn(p,"这趟见闻待核对，物资清单不受影响。");}
    }
    private static int show(ServerPlayer p,TravelView view,int page,String key){
        if(!enabled() || !JourneyLog.eligible(p))return fail(p,"当前无法查看远征见闻。");
        var tag=ledger(p);
        if(tag==null)return fail(p,"个人记录无法读取。");
        boolean active=tag.contains(JourneyBook.LIVE);
        if(view==null)view=active?TravelView.NOW:TravelView.LAST;
        if(active && view==TravelView.LATER)return fail(p,"新行程已经开始，请看途中见闻。");
        try{
            var trip=JourneyBook.get(tag,p.getUUID(),view.closed());
            if(trip==null)return fail(p,"暂无对应行程，请先从远征清单记下行程。");
            if(!view.matches(trip,key))return fail(p,"这张见闻页已过期，请重新查看。");
            var notes=TravelRecord.find(tag,trip,view.closed());
            if(notes==null)return fail(p,"这趟缺少配对的行前图鉴，无法推算新增。物资清单仍可查看。");
            var report=view.report(notes,paper(),view==TravelView.LAST?null:capture(p,tag,trip.mode()));
            display(p,trip,view,notes.focus(),report,page,active);
            return 1;
        }catch(RuntimeException invalid){return fail(p,"见闻无法核实。已保留原记录。");}
    }
    private static void display(ServerPlayer p,JourneyBook trip,TravelView view,Focus focus,TravelReport r,int page,boolean active){
        var lines=new ArrayList<Component>();
        if(view!=TravelView.LATER)for(var goal:r.goals()){
            boolean main=goal.metric().focus==focus;
            String label=goal.metric().label;
            if(focus==Focus.WILD && main)label="全册辨明";
            lines.add(Component.literal((main?"◆ ":"")+label+" · 行前缺 "+goal.needed()+"，补上 "+goal.done())
                .withStyle(main?ChatFormatting.AQUA:ChatFormatting.GRAY));
        }
        for(var g:r.gains())lines.add(Component.literal((!g.related() && view!=TravelView.LATER?"另记 · ":"")+g.topic().label+" ")
            .append(detail(g)));
        int size=loaded.notePage(),total=Math.max(1,(lines.size()+size-1)/size);
        page=Math.min(page,total);
        p.sendSystemMessage(Component.literal(title(trip.mode(),trip.extended())+" · "+view.label+" "+page+"/"+total)
            .withStyle(ChatFormatting.GOLD));
        p.sendSystemMessage(Component.literal((view==TravelView.LATER?"未计入上趟":focus.title)+" · "+r.headline()));
        if(page==1 && !r.milestones().isEmpty())
            p.sendSystemMessage(Component.literal(r.milestones()).withStyle(ChatFormatting.GREEN));
        if(!r.warnings().isEmpty())warn(p,String.join("，",r.warnings()));
        if(lines.isEmpty())p.sendSystemMessage(Component.literal("尚无可列出的变化。"));
        for(int i=(page-1)*size;i<Math.min(page*size,lines.size());i++)p.sendSystemMessage(lines.get(i));
        var nav=Component.empty();
        if(page>1)nav.append(action("上页",view.link(trip,page-1)));
        if(page<total)nav.append(action("下页",view.link(trip,page+1)));
        int details=1+r.goals().size()/size;
        if(page==1 && details>1 && !r.gains().isEmpty())nav.append(action("跳到新发现",view.link(trip,details)));
        if(view!=TravelView.LAST)nav.append(action("重查",view.link(trip,page)));
        if(view==TravelView.LAST && !active)nav.append(action("收队后补记",TravelView.LATER.link(trip,1)));
        if(view==TravelView.LATER)nav.append(action("回到收队时",TravelView.LAST.link(trip,1)));
        if(view==TravelView.NOW)nav.append(action("途中余量","trip status")).append(PackingDesk.current());
        else nav.append(action("回程清点","trip log"));
        if(!active)nav.append(PackingDesk.link(trip.mode(),trip.extended(),focus));
        nav.append(GoalDesk.link(trip.mode(),trip.extended())).append(OutlookDesk.link(trip.extended()));
        p.sendSystemMessage(nav);
    }
    private static Component detail(Gain g){
        String key=g.key();
        switch(g.topic()){
            case LEAD,PRINT,FOUND -> {
                var site=Discovery.Site.site(key);
                var row=loaded.discovery().pages().get(site);
                if(row!=null)return action(row.place(),DiscoveryDesk.link(site));
            }
            case PATTERN -> {
                var item=stack(new Catalog.Bundle(key,1));
                if(!item.isEmpty())return item.getHoverName();
            }
            case PROGRESS -> {return Component.literal(key);}
            case BOTH,CLAIM,UNLOCK -> {
                for(var r:Discovery.Relic.values())if(r.key().equals(key))return Component.literal(r.name);
            }
            case FIRST,IDENTIFIED,ENCOUNTER -> {
                if(BestiaryDesk.present(key))return action(BestiaryDesk.name(key),BestiaryDesk.link(Bestiary.Section.of(key),key));
            }
            case THREE -> {for(var k:LimboSurvey.Kind.values())if(Integer.toString(k.bit).equals(key))return Component.literal(k.name+"／"+k.relic);}
            case HUNT -> {for(var k:LimboTide.Kind.values())if(Integer.toString(k.bit).equals(key))return Component.literal(k.creature+"／"+k.relic);}
            case PHOTO -> {for(var k:LimboShore.Pair.values())if(Integer.toString(k.bit).equals(key))return Component.literal(k.title);}
            case STORY,RARE -> {for(var k:LimboArchive.Site.values())if(Integer.toString(k.bit).equals(key))return Component.literal(k.title);}
        }
        return Component.literal("旧条目");
    }
}
