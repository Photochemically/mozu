package dev.expedition.exchange;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.OrchardPlan.*;
import static dev.expedition.exchange.Exchange.*;

/** Only visit recipe tables on an explicit query. Opening a trade never prices a sawmill. */
final class OrchardDesk {
    private OrchardDesk(){}
    static void report(ServerPlayer p,MarketVisits.Goal goal,Map<String,Integer> bag,MarketPlan.Basket reserved){
        boolean glass=goal.glass(),service=FarmOrders.enabled(catalog());
        var msg=Component.literal(glass?
            "各备一座园艺玻璃罩，每座放一株和一块缠根泥土。另备设备、水和电，每轮每座一个苹果。":
            "露天补种 · 橡树一株，深色橡树四株按二乘二种。自然落果看运气。");
        msg.append(action(glass?"改种露天":"改用玻璃罩",MarketVisits.Goal.trees(!glass,goal.kitchen()).key()));
        int spare=reserved.free().getOrDefault(APPLE,0);
        msg.append("\n先留四个苹果。");
        int honey=RationRecipes.amount(p,FieldRation.RUIN);
        if(service && !goal.kitchen()){
            msg.append("另留一颗绿宝石，找二级机械师委托加工两颗蜜渍苹果。").append(action("查委托","orders farm"));
            if(honey>0)msg.append(action("改为自己注蜜",MarketVisits.Goal.trees(glass,true).key()));
        }else if(honey>0){
            msg.append("厨房注液另备 "+4*honey+" mB 蜂蜜，得四颗蜜渍苹果。不留委托费。");
            if(service)msg.append(action("改留委托费",MarketVisits.Goal.trees(glass).key()));
        }
        long cost=OrchardRoutes.ferment(p);
        if(cost>0)msg.append("\n余果 "+spare+" 个。"+(spare>0?"全部发酵约需 "+spare*cost+" FE，可得乙醇 "+spare*80+" mB。":"每多一个可发酵得 80 mB 乙醇。"));
        if(StationSurvey.tasksEnabled())msg.append(action("备苗和肥料","depot plan build nursery")).append(action("书房","depot plan build study"));
        p.sendSystemMessage(msg);
        wood(p,bag);
    }
    private static void wood(ServerPlayer p,Map<String,Integer> bag){
        var routes=new LinkedHashMap<Log,Cut>();
        for(var log:LOGS)if(bag.containsKey(log.input()))routes.put(log,OrchardRoutes.cut(p,log));
        int dust=bag.getOrDefault(DUST,0);
        if(routes.isEmpty() && dust==0)return;
        var hand=yieldFor(bag,routes,false);
        var saw=yieldFor(bag,routes,true);
        var msg=Component.literal("随身木料 · 同一批原木，选一条路线。只算核实过的配方。");
        if(hand.logs()>0)msg.append("\n直接手作 "+hand.logs()+" 根得 "+hand.boards()+" 块木板。");
        if(saw.logs()>0)msg.append("\n装锯片锯 "+saw.logs()+" 根得 "+saw.boards()+" 块木板和 "+saw.chips()+" 份木屑，约 "+saw.energy()+" FE，另耗锯片。");
        if(hand.excluded()+saw.excluded()>0)msg.append("\n部分木料的加工方式未核实，请查 JEI。");
        int press=routes.entrySet().stream().filter(e->e.getValue().press()).mapToInt(e->bag.get(e.getKey().input())).sum();
        if(press>0)msg.append("\n也可先用水 "+press*250+" mB 冲压 "+press+" 根，得同量去皮原木和木屑。再锯只算锯切木屑。");
        msg.append("\n现有木屑 "+dust+" 份。");
        if(BookBinding.Route.WOOD.active(p.level())){
            int sheets=dust/4*2;
            msg.append("每四份加一桶水压两张纸。现货可压 "+sheets+" 张。");
        }
        if(OrchardRoutes.mulch(p)){
            int n=Math.min(dust/2,Math.min(bag.getOrDefault(MEAL,0)/2,bag.getOrDefault(FLESH,0)));
            msg.append("改做林肥，按随身干料最多 "+n+" 份。每份另供 250 mB 水。");
        }
        p.sendSystemMessage(msg);
    }

    static boolean check(ServerPlayer p){
        int hand=0,saw=0,press=0;
        for(var log:LOGS){
            var cut=OrchardRoutes.cut(p,log);
            if(cut.hand())hand++;
            if(cut.sawFE()>0)saw++;
            if(cut.press())press++;
        }
        boolean glass=OrchardRoutes.glass(p),mix=OrchardRoutes.mulch(p);
        int honey=RationRecipes.amount(p,FieldRation.RUIN);
        long ferment=OrchardRoutes.ferment(p);
        String report="原木手作 "+hand+"/16 · 带锯片 "+saw+"/16 · 工作盆剥皮 "+press+"/8 · 双树栽培"+(glass?"正常":"异常")
            +" · 林肥"+(mix?"正常":"异常")+" · 注蜜 "+honey+" mB · 单果发酵 "+ferment+" FE";
        p.sendSystemMessage(Component.literal(report));
        com.mojang.logging.LogUtils.getLogger().info("Expedition Exchange orchard {}",report);
        return hand==16 && saw==16 && press==8 && glass && mix && honey==250 && ferment>0;
    }
}
