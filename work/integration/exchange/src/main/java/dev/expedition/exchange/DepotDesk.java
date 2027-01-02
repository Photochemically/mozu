package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.fml.ModList;
import static net.minecraft.commands.Commands.literal;
import static dev.expedition.exchange.DepotRules.*;
import static dev.expedition.exchange.Exchange.*;

final class DepotDesk {
    private DepotDesk(){}
    static boolean enabled(){return loaded.depot().enabled() && ModList.get().isLoaded("create");}
    static boolean eligible(ServerPlayer p){
        return enabled() && p.isAlive() && !p.isRemoved() && !p.isSpectator() && !p.getAbilities().instabuild &&
            !(p instanceof FakePlayer) && p.server.getPlayerList().getPlayer(p.getUUID())==p;
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("depot").executes(c->show(c.getSource().getPlayerOrException(),null,"view"));
        var check=literal("check").executes(c->show(c.getSource().getPlayerOrException(),null,"check"));
        for(var mode:FieldKits.Mode.values())
            check.then(literal(mode.key()).executes(c->inspect(c.getSource().getPlayerOrException(),mode,false))
                .then(literal("long").executes(c->inspect(c.getSource().getPlayerOrException(),mode,true))));
        root.then(check);
        root.then(literal("routes").executes(c->show(c.getSource().getPlayerOrException(),null,"routes")));
        root.then(literal("help").executes(c->show(c.getSource().getPlayerOrException(),null,"help")));
        root.then(TaskDesk.commands());
        root.then(BatchDesk.commands());
        root.then(SourceDesk.hub());
        root.then(literal("cancel").executes(c->{
            var p=c.getSource().getPlayerOrException();
            DepotTransfer.cancel(p);
            TransitDesk.offers.forget(p.getUUID());
            p.sendSystemMessage(Component.literal("已取消本次盘点、跟踪建议、发货或取料。已确认的余单可从 /mozu trip log 取消。"));
            return 1;
        }));
        for(var lane:Lane.values()){
            var page=literal(lane.key).executes(c->show(c.getSource().getPlayerOrException(),lane,"view"));
            for(var op:List.of("filter","send"))
                page.then(literal(op).executes(c->show(c.getSource().getPlayerOrException(),lane,op)));
            root.then(page);
        }
        return root;
    }
    private static int inspect(ServerPlayer p,FieldKits.Mode mode,boolean extended){
        if(!StationSurvey.enabled() || !TripCrew.enabled())return fail(p,"本站需求或远征生产未启用。");
        try{return DepotTransfer.inspect(p,new StationTrip(mode,extended));}
        catch(RuntimeException|LinkageError invalid){
            DepotTransfer.cancel(p);
            return fail(p,"无法确认目标木桶，盘点已取消。");
        }
    }
    private static Component suggest(String name,String cmd){
        return Component.literal(" ["+name+"]").withStyle(s->s.withColor(ChatFormatting.AQUA)
            .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND,"/mozu depot "+cmd)));
    }
    private static List<DepotPlan.Lot> quote(ServerPlayer p,List<Good> goods){
        var access=new DepotTransfer.Goods(goods);
        var bag=new ArrayList<RefillPlan.Cell>();
        for(int i=9;i<36;i++)bag.add(access.classify(p.getInventory().items.get(i)));
        return DepotPlan.quote(goods,bag,loaded.depot().capacity());
    }
    static void report(ServerPlayer p,String name,DepotInventory audit){
        var head=Component.literal("「"+name+"」空 "+audit.empty()+" 格，未归类 "+audit.other()+" 格。未移物。");
        var rows=new ArrayList<Component>();
        for(var row:audit.rows()){
            var lane=row.lane();
            if(row.units()==0 && row.offered()==0 && row.misplaced().isEmpty())continue;
            var line=Component.literal(lane.label+" · 在桶 "+row.units()+" 件");
            if(!row.misplaced().isEmpty()){
                line.append(" · 默认去「"+lane.address+"」，从左上起第 "+row.misplaced()+" 格");
                head.append(action(lane.label+"核对去向","depot "+lane.key));
            }else if(row.offered()>0){
                line.append(" · 本批能放 "+row.fits()+" / "+row.offered());
                if(row.fits()<row.offered())head.append(action(lane.label+"空位不足","depot "+lane.key));
            }
            rows.add(line);
        }
        if(!rows.isEmpty())rows.add(Component.literal("各线共用空位，不能相加。未核实包裹与历史到货。"));
        StationDesk.tip(head,"散货",rows,ChatFormatting.AQUA);
        p.sendSystemMessage(head.append(action("各线","depot")));
    }
    private static int show(ServerPlayer p,Lane lane,String op){
        if(!enabled())return fail(p,"当前未开启基地配送。");
        try{
            if(lane==null){
                if(op.equals("check"))return DepotTransfer.inspect(p,StationTrip.AUTO);
                if(op.equals("routes")){
                    if(!StationSurvey.enabled() || !TripCrew.enabled())return fail(p,"本站需求或远征生产未启用。");
                    p.sendSystemMessage(StationDesk.choices(false).append("  ").append(StationDesk.choices(true)));
                    return 1;
                }
                if(op.equals("help")){
                    p.sendSystemMessage(Component.literal("用新列表过滤器分原料，用新包裹过滤器分地址。装到黄铜漏斗，打包机旁另写地址。"));
                    p.sendSystemMessage(Component.literal("只从出货桶抽取。仓库留存请另放，过滤器本身不限量。"));
                    DepotFilters.parcel(p);
                    return 1;
                }
                var list=Component.literal("基地分拣");
                if(TransitDesk.pending(p))list.append(" · 已有开箱申请").append(TransitDesk.cancelLink(p));
                else list.append(action("盘点面前木桶","depot check"));
                if(BatchDesk.enabled())list.append(action("合并备料","depot batch"));
                if(StationSurvey.tasksEnabled())list.append(action("按任务备料","depot plan"));
                if(StationSurvey.enabled() && TripCrew.enabled())list.append(action("按行程","depot routes"));
                list.append(action("查工坊缺料","depot source"));
                p.sendSystemMessage(list);
                var lanes=Component.literal("余量与地址");
                for(var l:Lane.values())lanes.append(action(l.label,"depot "+l.key));
                p.sendSystemMessage(lanes.append(action("分拣说明","depot help")));
                return 1;
            }
            var goods=lane.stock(loaded);
            if(op.equals("filter"))return DepotFilters.prepare(p,lane,goods);
            var lots=quote(p,goods);
            int total=lots.stream().mapToInt(DepotPlan.Lot::send).sum();
            p.sendSystemMessage(Component.literal(lane.label+" → "+lane.address+" · 预计可发 "+total+" 件")
                .withStyle(ChatFormatting.GOLD).append(action("各线","depot")));
            var tips=Component.empty();
            for(int from=0;from<lots.size();from+=6){
                var page=lots.subList(from,Math.min(from+6,lots.size()));
                var info=Component.literal("主背包 · 现有 / 留量 / 本批");
                for(var line:page)info.append("\n").append(ForgeGuide.sample(line.id()).getHoverName())
                    .append("  "+line.held()+" / "+line.keep()+" / "+line.send());
                tips.append(Component.literal(" [清单 "+(from/6+1)+"]").withStyle(s->s.withColor(ChatFormatting.AQUA)
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,info))));
            }
            p.sendSystemMessage(tips.append(suggest("配置主手空过滤器",lane.key+" filter")));
            p.sendSystemMessage(Component.literal("留量按品种固定，未计全部牲畜或个人计划。快捷栏、副手与带数据物品不发。"));
            if(op.equals("send"))return DepotTransfer.arm(p,lane,lots);
            if(total>0 && JourneyLog.enabled())p.sendSystemMessage(Component.literal("看向「基地分拣」或「"+lane.address+"」木桶")
                .append(suggest("申请发货",lane.key+" send")));
            return 1;
        }catch(RuntimeException|LinkageError unavailable){
            DepotTransfer.cancel(p);
            return fail(p,"无法核实当前配方或过滤器，请检查联动包和主手设置。");
        }
    }
}
