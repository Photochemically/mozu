package dev.expedition.exchange;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** Read-only advice. The server's advancement progress is the sole source of completion. */
final class FieldPath {
    private FieldPath() {}
    static final String BASE="expedition:progression/";
    static final List<String> IDS=List.of("hearth","harvest","fair","handwork","provision","survey");

    static boolean available(ServerPlayer player) {
        return player.server.getAdvancements().getAdvancement(ResourceLocation.parse(BASE+"hearth"))!=null;
    }

    static List<Trail.Route> read(ServerPlayer player) {
        if(!available(player))return List.of();
        return IDS.stream().map(id->Trail.route(player,BASE+id)).filter(r->r.total()>0).toList();
    }

    // Prefer a route in progress. Preserve a more advanced milestone and avoid pushing unstarted chores.
    static Trail.Route preferred(List<Trail.Route> paths,Trail.Route milestone) {
        Trail.Route best=null;
        for(var path:paths){
            if(path.total()==0 || path.finished())continue;
            if(path.achieved()==0 && !path.id().equals(BASE+"hearth"))continue;
            if(path.aheadOf(best))best=path;
        }
        if(milestone!=null && milestone.aheadOf(best))return null;
        return best;
    }

    private static String step(String key) {
        return switch(key){
            case "light" -> "带上火把或灯笼";
            case "meal" -> "备面包或烤土豆等";
            case "plot" -> "拿起堆肥桶或蜂箱";
            case "eat" -> "吃南瓜派、蜜渍苹果或喝蜂蜜";
            case "emerald" -> "拿到一颗绿宝石";
            case "trade" -> "和村民或流浪商人交易一次";
            case "fiber" -> "收集工业大麻纤维";
            case "alloy" -> "用安山岩和铁粒做安山合金";
            case "cloth" -> "织一块坚韧布料";
            case "casing" -> "给去皮原木包上黄铜锭";
            case "ration" -> "吃一份远征行粮";
            case "kit" -> "带上刷子、指南针或望远镜";
            case "find" -> "找海晶碎片、鹦鹉螺壳等";
            default -> "查看进度说明";
        };
    }

    static String hint(Trail.Route route) {
        if(route.finished())return "已完成";
        if(route.pending().isEmpty() || route.pending().get(0).size()!=1)return "查看进度说明";
        return step(route.pending().get(0).get(0));
    }

    static List<String> tips(Trail.Route task) {
        return task.pending().stream().filter(group->group.size()==1).map(group->switch(group.get(0)){
            case "light" -> "煤炭或木炭放在木棍上方，可做四支火把。";
            case "meal" -> "三份小麦横排做面包，土豆也能烤熟。";
            case "plot" -> "七块木台阶摆成 U 形，做一个堆肥桶。";
            case "eat" -> "南瓜、糖和鸡蛋能做南瓜派。做完记得吃。";
            case "emerald" -> "先看附近农民收什么，再决定卖哪种作物。";
            case "trade" -> "取走交易结果才算成交，光看报价不算。";
            case "fiber" -> "种下工业大麻，成熟后只收上半株。";
            case "alloy" -> "两块安山岩和两颗铁粒交错摆成方形。";
            case "cloth" -> "木棍放中间，周围放八份工业大麻纤维。";
            case "casing" -> "先给原木去皮，再手持黄铜锭对它使用。";
            case "ration" -> "四种远征行粮任选一份，普通食物不计。";
            case "kit" -> "找不到铜时，也可以用铁锭和红石粉做指南针。";
            case "find" -> "冷海和暖海都可以试试，带好刷子和供气。";
            default -> "";
        }).filter(s->!s.isEmpty()).toList();
    }

    private static boolean linked(Trail.Route task,String node){
        return Exchange.catalog().nodes().stream().anyMatch(n->n.id().equals(node)
                && n.requirements().stream().anyMatch(group->group.contains(task.id())));
    }

    private static void rewardTip(ServerPlayer player,MutableComponent help,String id){
        var state=Exchange.rewardState(player,id);
        var node=Exchange.reward(id);
        if(state==null || node==null)return;
        String tip=switch(state){
            case READY -> "可以挑选补给";
            case CLAIMED -> "补给已领，其余路线可选";
            case INVALID -> Growth.label(state);
            default -> Growth.remaining(Trail.routes(player,node))+"，各路线共用一份补给";
        };
        help.append("\n"+node.title()+" · "+tip);
    }
    static MutableComponent describe(ServerPlayer player,Trail.Route task) {
        var adv=player.server.getAdvancements().getAdvancement(ResourceLocation.parse(task.id()));
        if(adv==null || adv.getDisplay()==null)return Trail.describe(player,task,false);
        var display=adv.getDisplay();
        var help=Component.empty().append(display.getDescription());
        for(var tip:tips(task))help.append(Component.literal("\n"+tip).withStyle(ChatFormatting.YELLOW));
        if(linked(task,"craft"))rewardTip(player,help,"craft");
        if(linked(task,"works"))rewardTip(player,help,"works");
        return Component.empty().append(display.getTitle()).append(" "+task.achieved()+"/"+task.total()+" · "+hint(task))
            .withStyle(s->s.withColor(task.finished()?ChatFormatting.GREEN:ChatFormatting.WHITE)
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,help)));
    }

    static List<Trail.Route> visible(List<Trail.Route> paths,boolean all){
        if(all)return paths;
        var first=preferred(paths,null);
        if(first!=null)return List.of(first);
        return paths.stream().filter(r->r.total()>0 && !r.finished()).limit(1).toList();
    }
    static int show(ServerPlayer player) {return show(player,false);}
    static int show(ServerPlayer player,boolean all) {
        var paths=read(player);
        if(paths.isEmpty()){
            player.sendSystemMessage(Component.literal("当前未启用生活手记。").append(Exchange.action("全部工具","tools all")));
            return 0;
        }
        long complete=paths.stream().filter(Trail.Route::finished).count();
        var visible=visible(paths,all);
        var head=Component.literal("生活手记 "+complete+"/"+paths.size()).withStyle(ChatFormatting.GOLD);
        if(all)head.append(" · 顺序不限，悬停看做法").append(Exchange.action("只看下一项","path"));
        else head.append(visible.isEmpty()?" · 都已完成":" · 可以先试试").append(Exchange.action("全部手记","path all"));
        player.sendSystemMessage(head);
        for(var task:visible) {
            var line=describe(player,task);
            switch(task.id().substring(BASE.length())){
                case "fair" -> { if(Exchange.loaded.marketMinutes()>0)line.append(Exchange.action("问价","market")); }
                case "harvest" -> { if(DepotDesk.enabled())line.append(Exchange.action("配送","depot")); }
                case "handwork" -> { if(linked(task,"craft"))line.append(Exchange.rewardLink(player,"craft")); }
                case "provision" -> {
                    if(Exchange.loaded.rations())line.append(Exchange.action("行粮","food"));
                    if(linked(task,"works"))line.append(Exchange.rewardLink(player,"works"));
                }
                case "survey" -> { if(Exchange.loaded.departure().enabled())line.append(Exchange.action("出发","trip")); }
            }
            player.sendSystemMessage(line);
            if(!all && !task.pending().isEmpty()){
                var first=new Trail.Route(task.id(),task.total(),List.of(task.pending().get(0)));
                for(String tip:tips(first))player.sendSystemMessage(Component.literal(tip).withStyle(ChatFormatting.GRAY));
            }
        }
        var footer=Component.literal(all?"物品可分次取得，吃饭和交易需亲自完成。":"");
        if(MidDesk.available(player))footer.append(Exchange.action("中期路线","path mid"));
        if(MasterDesk.available(player))footer.append(Exchange.action("高阶研习","path master"));
        player.sendSystemMessage(footer.append(Exchange.action("全部工具","tools all")));
        return 1;
    }
}
