package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayer;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.ReturnPlan.*;
import static net.minecraft.commands.Commands.*;

/** Two distinct questions. What is in my pack now? Which gains from my last trip are still usable? */
final class ReturnDesk {
    private ReturnDesk(){}
    static final String BAG="start sort",LAST="trip sort brief";
    static LiteralArgumentBuilder<CommandSourceStack> commands(boolean receipt){
        var root=literal(receipt?"brief":"sort");
        categories(root,receipt,false);
        if(receipt){
            var key=argument("receipt",StringArgumentType.word());
            categories(key,true,true);
            root.then(literal("from").then(key));
        }
        return root;
    }
    private static void categories(ArgumentBuilder<CommandSourceStack,?> root,boolean receipt,boolean bound){
        root.executes(c->show(c.getSource().getPlayerOrException(),receipt,null,1,null,
            bound?StringArgumentType.getString(c,"receipt"):null));
        for(var g:Group.values())root.then(literal(g.key)
            .executes(c->show(c.getSource().getPlayerOrException(),receipt,g,1,null,bound?StringArgumentType.getString(c,"receipt"):null))
            .then(argument("page",IntegerArgumentType.integer(1,41)).executes(c->
                show(c.getSource().getPlayerOrException(),receipt,g,IntegerArgumentType.getInteger(c,"page"),null,
                    bound?StringArgumentType.getString(c,"receipt"):null))));
    }
    static int bag(ServerPlayer p){return show(p,false,null,1,null,null);}
    static int spend(ServerPlayer p,String view,int page){
        return show(p,false,null,page,view,null);
    }
    private static int show(ServerPlayer p,boolean receipt,Group group,int page,String spend,String expected){
        if(!FirstDesk.enabled(p)||p instanceof FakePlayer||p.isSpectator()||!p.isAlive()||p.isRemoved()
            ||p.server.getPlayerList().getPlayer(p.getUUID())!=p)return fail(p,"当前无法查看起步整理。");
        if(receipt&&!HaulDesk.enabled())return fail(p,"上趟清单未启用，可用 /mozu start sort 查背包。");
        if(!JourneyDesk.clearHands(p))return fail(p,"先关闭菜单，收起合成栏和鼠标上的物品，停止使用手中物品。");
        var data=ledger(p);
        if(data==null)return fail(p,"个人记录异常，请先核对存档。");
        if(data.contains(JourneyBook.LIVE))return fail(p,JourneyLog.enabled()?
            "行程仍在进行，回家后先用 /mozu trip return 清点，再整理。":"有未结束的行程，恢复行程模块后再整理。");
        try{
            var trip=HaulDesk.enabled()?JourneyBook.get(data,p.getUUID(),true):null;
            if(receipt && trip==null)return fail(p,"还没有回程记录。用 /mozu start sort 可直接查背包。");
            if(receipt && !SurvivalFlow.matches(trip,expected))return fail(p,"这趟已过期。用 /mozu trip log 核对最新回程。");
            HaulPlan haul;
            boolean bad;
            if(trip==null){
                var base=HaulBag.atHome(p);
                haul=base.planner().finish();
                bad=base.bad();
            }else{
                var view=HaulBag.inspect(p,trip);
                haul=view.plan();
                bad=view.badNotes();
            }
            boolean incomplete=trip!=null&&(trip.start().deaths()!=trip.end().deaths()
                ||trip.start().skipped()+trip.end().skipped()>0);
            var stock=ReturnProbe.read(p,haul,receipt,data.contains(SupplyJob.KEY),bad||receipt&&incomplete);
            if(spend!=null){
                if(stock.uncertain())return fail(p,"收藏留样记录待核，暂缓分料。");
                return SpendDesk.show(p,new SpendProbe(p,stock),spend,page);
            }
            var result=group==null?ReturnProbe.inspect(p,stock):sort(stock,Set.of(),new WorkFloor(Map.of(),Set.of()));
            String cmd=receipt?LAST+" from "+trip.key():BAG;
            if(group==null){
                var title=Component.literal(receipt?"上趟净增 · "+JourneyDesk.title(trip):"当前主背包 · 含旧物")
                    .withStyle(ChatFormatting.GOLD).append(action("重查",cmd));
                if(receipt)title.append(action("全背包",BAG)).append(action("原清单","trip sort from "+trip.key()));
                else if(trip!=null)title.append(action("上趟净增",LAST+" from "+trip.key()));
                title.append(action(receipt?"全背包取舍":"怎么花",SpendDesk.ROOT));
                if(SpendFollow.active(p))title.append(SpendView.link(p));
                p.sendSystemMessage(title);
                if(receipt)p.sendSystemMessage(note("只按上趟净增与当前余量的交集试算。净增已扣自动补货。"));
                else p.sendSystemMessage(note("含快捷栏，不含穿戴、副手和箱子。"+(trip==null?"不推断来源。":"已沿用上趟清单的留样和备料。")));
            }
            if(bad)p.sendSystemMessage(note("收藏记录需核对，暂停加工建议。"));
            if(receipt&&incomplete)p.sendSystemMessage(note("途中有死亡或漏记物资，暂停本趟加工建议。"));
            if(stock.pinned()){
                var msg=note("先留与工坊目标共用的材料。");
                if(JourneyLog.enabled())msg.append(action("核对目标","trip source"));
                p.sendSystemMessage(msg);
            }
            if(result.rows().isEmpty()){
                p.sendSystemMessage(note(receipt?"本趟没有净增。":"主背包里没有可整理的物品。"));
                return 1;
            }
            if(group!=null)return list(p,result,cmd,group,page,receipt?trip:null);
            overview(p,result,cmd);
            return 1;
        }catch(RuntimeException|LinkageError problem){
            com.mojang.logging.LogUtils.getLogger().debug("Cannot review carried supplies",problem);
            return fail(p,"上次记录或当前物资无法核对，已保留原记录。");
        }
    }
    private static MutableComponent note(String text){return Component.literal(text).withStyle(ChatFormatting.GRAY);}
    private static Component label(String id){
        var stack=Exchange.stack(HaulPlan.unit(id));
        return stack.isEmpty()?Component.literal(id):stack.getItem().getDescription();
    }
    private static void overview(ServerPlayer p,Result result,String cmd){
        var step=result.first();
        if(step!=null){
            var site=step.site();
            boolean nearby=site.level()==WorkFloor.Level.READY||site.level()==WorkFloor.Level.VERIFY;
            String where=site.station()+(site.pos()==null?"":" · "+site.pos().directions());
            var message=Component.literal(nearby?"先看这里 · ":"先备工位 · ").withStyle(ChatFormatting.YELLOW)
                .append(where).append(site.reason().isEmpty()?"":" · "+site.reason());
            p.sendSystemMessage(message);
            p.sendSystemMessage(Component.literal(step.route().description+"。余料够 "+step.batches()+" 次。"+(nearby?"先试一次。":"工位就绪再试。")));
        }else if(result.gap()!=null){
            var gap=result.gap();
            var line=Component.literal("先存着 · "+gap.route().description+"，按余量还缺");
            if(gap.primary()>0)line.append(label(gap.route().item)).append(" ×"+gap.primary());
            if(gap.extra()>0)line.append(label(gap.route().extra)).append(" ×"+gap.extra());
            p.sendSystemMessage(line);
        }
        var links=Component.empty();
        for(var g:Group.values()){
            var rows=result.group(g);
            if(rows.isEmpty())continue;
            var sample=Component.empty();
            for(int i=0;i<Math.min(3,rows.size());i++){
                var row=rows.get(i);
                if(i>0)sample.append("\n");
                sample.append(label(row.id())).append(" · "+row.use());
            }
            links.append(action(g.title+" "+rows.size()+" 种",cmd+" "+g.key)
                .withStyle(s->s.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,sample))));
        }
        p.sendSystemMessage(links.append(action("回首页","")));
    }
    private static int list(ServerPlayer p,Result result,String cmd,Group g,int page,JourneyBook trip){
        var rows=result.group(g);
        int size=loaded.haulPage()>0?loaded.haulPage():5;
        int pages=Math.max(1,(rows.size()+size-1)/size);
        if(page>pages)return fail(p,"物资已变动，请重查首页。");
        String prefix=cmd+" "+g.key+" ";
        var nav=Component.literal(g.title+" "+page+"/"+pages).append(action("总览",cmd));
        if(page>1)nav.append(action("上页",prefix+(page-1)));
        if(page<pages)nav.append(action("下页",prefix+(page+1)));
        p.sendSystemMessage(nav);
        if(rows.isEmpty())p.sendSystemMessage(note("这组暂无物资。"));
        for(var row:rows.subList((page-1)*size,Math.min(page*size,rows.size()))){
            var line=Component.empty();
            if(trip!=null)line.append(action(label(row.id()),"trip sort from "+trip.key()+" item "+row.id())).append(" 净增 "+row.gain());
            else line.append(label(row.id()));
            line.append(" · 现有 "+row.held());
            if(row.group()==Group.WORK || trip!=null || (row.free()>0&&row.free()<row.held()))
                line.append(" · 普通余量 "+row.free());
            p.sendSystemMessage(line.append(note("  "+row.use())));
        }
        return 1;
    }
}
