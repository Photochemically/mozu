package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.CrewPlan.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.SupplyTeams.Group;

/** A pull-only conversation. No player selectors, arbitrary message text, automatic proposals or chat broadcast. */
final class CrewDesk {
    private CrewDesk(){}
    private static final String ROOT="trip plan";
    private enum Page { BOARD, SHARE, TOOLS, SUPPLIES, ME }
    static boolean enabled(){return TripCrew.enabled() && loaded.coordination().enabled();}
    static Component link(){return enabled()?action("小队约定",ROOT):Component.empty();}
    private static String word(Enum<?> e){return e.name().toLowerCase(Locale.ROOT);}
    private static String path(Page page){return page==Page.BOARD?ROOT:ROOT+" "+word(page);}
    private static String change(Edit edit){
        return ROOT+" "+word(edit.change())+(edit.job()!=null?" "+word(edit.job()):edit.wish()!=null?" "+word(edit.wish()):"");
    }
    private static Component button(Group g,String label,Edit edit){
        return action(label,change(edit)+" "+g.plan().revision());
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands(SupplyTeams teams){
        var root=literal("plan").executes(c->open(teams,c.getSource().getPlayerOrException(),Page.BOARD,null,null));
        for(var page:Page.values())if(page!=Page.BOARD)
            root.then(literal(word(page)).executes(c->open(teams,c.getSource().getPlayerOrException(),page,null,null)));
        for(var wish:Wish.values())add(root,teams,Edit.share(wish),Page.SHARE);
        for(var job:Job.values())for(boolean take:new boolean[]{true,false})
            add(root,teams,Edit.duty(job,take),job.supply?Page.SUPPLIES:Page.TOOLS);
        add(root,teams,Edit.hide(),Page.SHARE);
        add(root,teams,Edit.clear(),Page.BOARD);
        for(boolean read:new boolean[]{true,false})add(root,teams,Edit.check(read),Page.BOARD);
        return root;
    }
    private static void add(LiteralArgumentBuilder<CommandSourceStack> root,SupplyTeams teams,Edit edit,Page page){
        var verb=literal(word(edit.change()));
        var name=edit.job()!=null?edit.job():edit.wish();
        var token=argument("revision",StringArgumentType.word()).executes(c->
            open(teams,c.getSource().getPlayerOrException(),page,edit,StringArgumentType.getString(c,"revision")));
        if(name==null)verb.then(token);
        else verb.then(literal(word(name)).then(token));
        root.then(verb);
    }
    private static int open(SupplyTeams teams,ServerPlayer p,Page page,Edit edit,String revision){
        if(!enabled() || !TripCrew.eligible(p) || p.containerMenu!=p.inventoryMenu)
            return fail(p,"请本人关闭容器，在启用小队约定后查看。");
        var me=p.getUUID();
        var g=teams.refresh(me,TripCrew.now(),(a,b)->TripCrew.near(p,a,b));
        if(g==null){
            p.sendSystemMessage(gray("先从目的地的「临时组队」建队，或向附近队长索取邀请码。")
                .append(action("选目的地","trip")));
            return 0;
        }
        var rules=loaded.coordination();
        var options=rules.options(g.mode(),DiscoveryDesk.enabled(),BestiaryDesk.enabled(),loaded.finds());
        if(page==Page.SHARE && !rules.directions() || page==Page.TOOLS && !rules.tools()
            || page==Page.SUPPLIES && !rules.supplies())return fail(p,"这项约定未启用。");
        if(edit!=null){
            // Compare the entire server-issued revision. It is unrelated to the private join code.
            if(!g.plan().revision().toString().equals(revision))return stale(p);
            g=teams.change(me,g.plan().revision(),edit,options,TripCrew.now(),(a,b)->TripCrew.near(p,a,b));
            if(g==null)return stale(p);
        }
        var names=new LinkedHashMap<UUID,String>();
        for(var id:g.members())names.put(id,p.server.getPlayerList().getPlayer(id).getGameProfile().getName());
        var top=Component.literal(DepartureDesk.title(g.mode())+(g.extended()?"长途":"短途")+" · "+names.size()+" 人")
            .withStyle(ChatFormatting.GOLD).append(action("重查",path(page)));
        if(page!=Page.BOARD)top.append(link());
        top.append(action("队伍分料","trip crew"));
        p.sendSystemMessage(top);
        switch(page){
            case BOARD -> board(p,g,names,rules,options);
            case SHARE -> share(p,g,names,options);
            case TOOLS -> tools(p,g,names,options);
            case SUPPLIES -> supplies(p,g,names,options,bill(p,g,options));
            case ME -> CrewPersonal.show(p,g,options,rules.supplies()?bill(p,g,options):new CrewBill(Map.of()));
        }
        var nav=Component.empty();
        if(page!=Page.SHARE && rules.directions())nav.append(action("约方向",path(Page.SHARE)));
        if(page!=Page.TOOLS && rules.tools())nav.append(action("带工具",path(Page.TOOLS)));
        if(page!=Page.SUPPLIES && rules.supplies())nav.append(action("备成品",path(Page.SUPPLIES)));
        if(page!=Page.ME)nav.append(action("我的清单",path(Page.ME)));
        if(g.plan().has(me) || g.plan().checked().contains(me))nav.append(button(g,"撤回我的全部",Edit.clear()));
        p.sendSystemMessage(nav);
        return 1;
    }
    private static int stale(ServerPlayer p){
        p.sendSystemMessage(gray("队伍或分工已变化，原按钮未生效。请重查。").append(link()));
        return 0;
    }
    private static MutableComponent gray(String text){return Component.literal(text).withStyle(ChatFormatting.GRAY);}
    private static String names(Map<UUID,String> names,List<UUID> ids){
        return ids.isEmpty()?"待认领":String.join("、",ids.stream().map(names::get).toList());
    }
    private static void board(ServerPlayer p,Group g,Map<UUID,String> names,CrewRules rules,CrewRules.Options options){
        var plan=g.plan();
        if(rules.directions()){
            var choices=new StringJoiner("、");
            for(var wish:plan.leading())choices.add(wish.label);
            p.sendSystemMessage(Component.literal(choices.length()==0?"还没有人提议方向。":"同行意向 · "+choices)
                .append(action("看提议",path(Page.SHARE))));
        }
        for(var id:g.members()){
            var tasks=new StringJoiner("、");
            for(var job:Job.values())if(plan.takes(id,job))tasks.add(label(g,job));
            var wish=plan.wishes().get(id);
            p.sendSystemMessage(Component.literal(names.get(id)+(wish==null?"":" · "+wish.label)
                +(tasks.length()==0?"":" · "+tasks)+(plan.has(id)?"":" · 暂无约定")+(plan.checked().contains(id)?" · 已读":"")));
        }
        var open=plan.openTools(g.mode(),options);
        if(!open.isEmpty())p.sendSystemMessage(Component.literal("按提议可带，尚缺人手 · "+
            String.join("、",open.stream().map(j->j.label).toList())).append(action("去认领",path(Page.TOOLS))));
        boolean read=plan.checked().contains(p.getUUID());
        p.sendSystemMessage(Component.literal("已读分工 "+plan.checked().size()+"/"+g.members().size()+" · 不代表备齐")
            .append(button(g,read?"撤销已读":"我已看过",Edit.check(!read))));
        p.sendSystemMessage(gray("只在查单时更新。新人加入清空约定，离队撤回本人选择。旧消息仍会留在聊天里。"));
        p.sendSystemMessage(gray("不共享图鉴、坐标或个人工具状态。线索、拓印与奖励须各自取得。"));
    }
    private static void share(ServerPlayer p,Group g,Map<UUID,String> names,CrewRules.Options options){
        p.sendSystemMessage(gray("只向本队表明一种兴趣，可随时改选。按钮与个人收藏无关，不保证路上会遇见。"));
        var mine=g.plan().wishes().get(p.getUUID());
        for(var wish:Wish.values())if(options.wishes().contains(wish)){
            var people=g.members().stream().filter(id->g.plan().wishes().get(id)==wish).toList();
            var line=Component.literal(wish.label+(people.isEmpty()?"":" · "+names(names,people)));
            line.append(mine==wish?button(g,"撤下方向",Edit.hide()):button(g,"我想去",Edit.share(wish)));
            p.sendSystemMessage(line);
        }
        if(GoalDesk.enabled())p.sendSystemMessage(gray("仅自己可见").append(GoalDesk.link(g.mode(),g.extended())));
    }
    private static Component signup(Group g,Job job,UUID me){
        boolean take=!g.plan().takes(me,job);
        return button(g,take?"认领":"撤下",Edit.duty(job,take));
    }
    private static void tools(ServerPlayer p,Group g,Map<UUID,String> names,CrewRules.Options options){
        p.sendSystemMessage(gray("首位认领者主带，其余备用。只表示愿意携带，不证明已备齐。"));
        for(var job:Job.values())if(!job.supply && options.jobs().contains(job)){
            var people=g.plan().volunteers(job);
            var line=Component.literal(job.label+" · "+names(names,people)).append(signup(g,job,p.getUUID()));
            p.sendSystemMessage(line);
        }
        if(options.jobs().contains(Job.BOOK))p.sendSystemMessage(gray("要自己记下异闻，需同时手持望远镜和书，可约好轮流借用。"));
        if(options.jobs().contains(Job.BRUSH))p.sendSystemMessage(gray("要留下自己的考古线索，须亲手刷扫。别把同一处发现算给全队。"));
    }
    private static CrewBill bill(ServerPlayer p,Group g,CrewRules.Options options){
        var stock=new LinkedHashMap<UUID,CrewBill.Stock>();
        for(var id:g.members()){
            var member=p.server.getPlayerList().getPlayer(id);
            // Air is a personal check. Do not query anyone's air equipment for a production split.
            stock.put(id,CrewBill.Stock.read(DepartureBag.supplies(member),g.mode()));
        }
        return CrewBill.read(g,p.getUUID(),loaded.departure().target(g.mode(),g.extended()),stock,options.jobs());
    }
    static String label(Group g,Job job){
        if(job==Job.LIGHTS && g.mode()==Mode.DIVE)return "水下灯";
        if(job==Job.MEALS)return FieldRation.valueOf(g.mode().name()).label+"行粮或药水";
        return job.label;
    }
    private static void supplies(ServerPlayer p,Group g,Map<UUID,String> names,CrewRules.Options options,CrewBill bill){
        for(var job:Job.values())if(job.supply && options.jobs().contains(job)){
            var line=bill.lines().get(job);
            var text=Component.literal(label(g,job)+" "+line.packed()+"/"+line.target()
                +(line.move()==0?"":" · 调剂 "+line.move())+" · 待补 "+line.produce());
            text.append(signup(g,job,p.getUUID()));
            var people=g.plan().volunteers(job);
            var shares=new StringJoiner("、");
            for(var id:people)shares.add(names.get(id)+" ×"+line.toMake().get(id));
            if(!people.isEmpty())text.append(" · "+shares);
            if(line.unclaimed()>0)text.append(" · 尚无人认领");
            p.sendSystemMessage(text);
        }
        p.sendSystemMessage(gray("只分摊净缺的成品。队伍分料里的原料是同一笔。交接或加工后重查，旧数不能再相加。"));
        p.sendSystemMessage(gray("小队按通用量备份，不折算个人装备。"+(g.mode()==Mode.DIVE?"火把不计水下灯，供气各自核对。":"")));
    }
}
