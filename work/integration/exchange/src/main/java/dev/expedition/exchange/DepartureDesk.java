package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import static net.minecraft.commands.Commands.literal;
import static dev.expedition.exchange.Departure.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.Exchange.action;

/** Read on demand only. The overview never walks recipes. Detailed plans spend no actual inventory. */
final class DepartureDesk {
    private DepartureDesk(){}
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("trip").executes(c->show(c.getSource().getPlayerOrException(),null,false));
        root.then(literal("routes").executes(c->show(c.getSource().getPlayerOrException(),null,false,true)));
        for(var m:Mode.values()){
            root.then(literal(m.key()).executes(c->show(c.getSource().getPlayerOrException(),m,false))
                .then(literal("more").executes(c->show(c.getSource().getPlayerOrException(),m,false,true)))
                .then(TripGearDesk.route(m,false)).then(PackingDesk.check(m,false)).then(PackingDesk.route(m,false)).then(TravelDesk.aim(m,false)).then(GoalDesk.route(m,false)).then(JourneyDesk.start(m,false)).then(SupplyRefill.route(m,false))
                .then(SupplyDesk.route(m,false)).then(TripCrew.route(m,false))
                .then(literal("long").executes(c->show(c.getSource().getPlayerOrException(),m,true))
                    .then(literal("more").executes(c->show(c.getSource().getPlayerOrException(),m,true,true)))
                    .then(TripGearDesk.route(m,true)).then(PackingDesk.check(m,true)).then(PackingDesk.route(m,true)).then(TravelDesk.aim(m,true)).then(GoalDesk.route(m,true)).then(JourneyDesk.start(m,true)).then(SupplyRefill.route(m,true))
                    .then(SupplyDesk.route(m,true)).then(TripCrew.route(m,true))));
        }
        root.then(GoalDesk.commands());
        root.then(PackingDesk.currentCommand());
        root.then(PackingDesk.currentCheck());
        root.then(OutlookDesk.commands());
        TripCrew.register(root);
        JourneyDesk.register(root);
        return root;
    }
    static String title(Mode m){
        return switch(m){
            case MINE -> "矿洞采集";
            case DIVE -> "水下打捞";
            case RUIN -> "遗迹探索";
            case PATH -> "高处与归途";
        };
    }
    private static int show(ServerPlayer p,Mode selected,boolean extended){
        return show(p,selected,extended,false);
    }
    private static int show(ServerPlayer p,Mode selected,boolean extended,boolean more){
        var config=Exchange.loaded.departure();
        if(!config.enabled())return Exchange.fail(p,"出发清单未启用");
        if(selected==null&&!more&&JourneyDesk.active(p)){
            p.sendSystemMessage(JourneyDesk.onRoad());
            return 1;
        }
        var bag=new DepartureBag(p,selected==null || selected==Mode.DIVE);
        if(selected==null){
            var routes=Component.literal("短途 · 悬停查随身缺项，点选看备料").withStyle(ChatFormatting.GOLD);
            for(var m:Mode.values()){
                var r=FieldRation.valueOf(m.name());
                var f=FieldFind.valueOf(m.name());
                var need=bag.goal(m,false);
                var gaps=new ArrayList<String>();
                if(m==Mode.DIVE && (bag.air.state()!=SupplyState.CONNECTED || bag.air.worn().uncertain()>0))gaps.add("查供气");
                gap(gaps,"照明",need.lights()-bag.light.packed(m==Mode.DIVE));
                gap(gaps,r.label,need.meals()-bag.food(r)-bag.bottles(r));
                if(Exchange.loaded.finds())gap(gaps,"粉",need.powders()-bag.powders(f));
                if(!bag.lens && (Exchange.loaded.finds() || FieldWear.available()))gaps.add("望远镜");
                if(!Exchange.loaded.finds() && FieldWear.available() && !bag.kits.contains(m))gaps.add("观测装备");
                if(m==Mode.PATH && FieldWear.available() && !bag.compass)gaps.add("普通指南针");
                var shortName=title(m)+(gaps.isEmpty()?(bag.skipped>0?" 待核":" 齐"):" 缺"+gaps.size()+"项");
                var tip=Component.literal(gaps.isEmpty()?(bag.skipped>0?"有未计物品":"通用成品已带齐"):String.join(" · ",gaps));
                routes.append(action(shortName,"trip "+m.key()).withStyle(style->style.withHoverEvent(
                    new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,tip))));
            }
            p.sendSystemMessage(routes);
        }else{
            var target=bag.goal(selected,extended);
            var key="trip "+selected.key();
            var path=TripCrew.key(selected,extended);
            var header=Component.literal(title(selected)+(extended?" · 长途":" · 短途")).withStyle(ChatFormatting.GOLD)
                .append(action(extended?"短途":"长途",key+(extended?"":" long"))).append(action("换目的地","trip routes"));
            if(more){
                p.sendSystemMessage(header.append(TripGearDesk.link(selected,extended))
                    .append(BrewDesk.trips()?BrewDesk.link(selected,extended):Component.empty())
                    .append(Exchange.loaded.care().enabled()?CareDesk.link(extended):Component.empty()));
                if(TripCrew.enabled())p.sendSystemMessage(Component.empty().append(action("通用生产",path+" line"))
                    .append(action("临时组队",path+" crew")).append(action("队伍分料","trip crew")).append(CrewDesk.link()));
                TripGearDesk.summary(p,bag,selected,extended,true);
            }
            var notes=new ArrayList<Note>();
            if(selected==Mode.DIVE)breathing(bag.air,notes);
            var light=lighting(p,bag,selected,target,notes);
            food(p,bag,selected,target,extended,notes);
            int reserve=selected==Mode.DIVE?light.reserved():0;
            if(Exchange.loaded.finds())powder(p,bag,selected,target,reserve,notes);
            tools(p,bag,selected,extended,notes);
            notes.sort(Comparator.comparing(Note::rank));
            if(more){
                for(var n:notes)p.sendSystemMessage(n.line);
                p.sendSystemMessage(Component.literal("按背包与副手估算。对应的行粮与饮用药水可以互替。设备和热源另备。")
                    .withStyle(ChatFormatting.GRAY));
            }else{
                var first=notes.stream().filter(n->n.rank()<2).findFirst();
                if(bag.skipped>0)header.append(" · 随身物品待核");
                else if(first.isPresent())header.append(" · ").append(first.get().line());
                else header.append(" · 通用物资已齐");
                p.sendSystemMessage(header.append(action(TripCrew.enabled()?"全清单与组队":"全清单",path+" more")));
            }
        }
        if(selected==null || more)GoalDesk.shortcut(p,selected,extended);
        JourneyDesk.links(p,selected,extended);
        if(bag.skipped>0&&(more||selected==null))p.sendSystemMessage(Component.literal("未计异常或数据过大的物品堆 ×"+bag.skipped)
            .withStyle(ChatFormatting.YELLOW));
        return 1;
    }
    static MutableComponent link(Mode m){
        var link=Component.empty();
        if(Exchange.loaded.departure().enabled())link.append(action("出发清单",m==null?"trip":"trip "+m.key()));
        return link;
    }
    private static void gap(List<String> gaps,String item,int amount){
        if(amount>0)gaps.add(item+" 缺"+amount);
    }
    private record Note(int rank,MutableComponent line){}
    private static MutableComponent note(List<Note> rows,int rank,String text){
        var line=Component.literal(text).withStyle(switch(rank){
            case 0 -> ChatFormatting.GOLD;
            case 1 -> ChatFormatting.YELLOW;
            case 2 -> ChatFormatting.GREEN;
            default -> ChatFormatting.GRAY;
        });
        rows.add(new Note(rank,line));
        return line;
    }
    private static void breathing(Breathing air,List<Note> notes){
        var warning=air.state()!=SupplyState.CONNECTED || air.worn().uncertain()>0;
        String pressure=air.worn().tanks()>0 || air.worn().uncertain()>0?" · "+air.worn().text():"";
        note(notes,warning?0:2,"供气 · "+air.advice()+pressure);
        var reserve=air.spare();
        var extra=new StringJoiner(" · ");
        if(reserve.tanks()>0)extra.add("包内备用 "+reserve.tanks()+" 罐 "+reserve.stored()+"/"+reserve.capacity()+"，未接入");
        if(reserve.uncertain()>0)extra.add("另有备用气源未核实");
        if(air.oceanStone())extra.add("已戴海洋意志，效果另算");
        extra.add("储气量不代表可潜水时间");
        note(notes,3,extra.toString());
    }
    private static LightPlan lighting(ServerPlayer p,DepartureBag bag,Mode m,Target target,List<Note> notes){
        boolean dive=m==Mode.DIVE;
        var stock=bag.light;
        int ready=stock.packed(dive);
        var routes=ready<target.lights()?DepartureLights.routes(p):Set.<Lamp>of();
        var plan=stock.plan(dive,target.lights(),routes);
        String line=(dive?"水下照明 ":"照明 ")+ready+"/"+target.lights();
        int add=plan.added(dive);
        if(add>0)line+=" · 可补 "+add;
        if(plan.shortfall()>0)line+=" · 仍缺 "+plan.shortfall();
        if(dive && stock.dry()>0)line+=" · 火把不计";
        note(notes,plan.shortfall()>0?0:add>0?1:2,line);
        if(add>0)note(notes,1,lightingBill(plan));
        if(plan.shortfall()>0)note(notes,1,plan.next(dive,stock,routes));
        if(ready<target.lights() && routes.size()<Lamp.values().length)
            note(notes,3,"未核实的照明配方已排除，具体用料请查 JEI。");
        return plan;
    }
    static String lightingBill(LightPlan plan){
        var bill=new StringJoiner(" · ");
        if(plan.batches()>0)bill.add("煤或木炭、木棍各 "+plan.batches()+" → 火把 "+4*plan.batches());
        if(plan.lanterns()>0)bill.add("用火把 "+plan.lanterns()+"、铁粒 "+8*plan.lanterns()+" → 灯笼 "+plan.lanterns());
        if(plan.glow()>0)bill.add("荧石粉 "+4*plan.glow()+" → 荧石 "+plan.glow());
        if(plan.sea()>0)bill.add("海晶碎片 "+plan.reserved()+"、晶粒 "+5*plan.sea()+" → 海晶灯 "+plan.sea());
        return bill.toString();
    }

    private static void food(ServerPlayer p,DepartureBag bag,Mode m,Target target,boolean extended,List<Note> notes){
        var r=FieldRation.valueOf(m.name());
        int ready=bag.food(r),potions=bag.bottles(r);
        int need=Math.max(0,target.meals()-ready-potions);
        var batch=Exchange.loaded.rations() && need>0
            ?cook(bag.ingredients(p,r),bag.raw(FieldRation.WRAP),need):new FieldRation.Batch(0,0);
        int local=0;
        if(m==Mode.DIVE && Exchange.loaded.coast() && batch.total()<need && RationRecipes.food(p,r)){
            var free=new HashMap<>(bag.pack(m).raw());
            free.merge(r.hand,-batch.hand(),Integer::sum);
            free.merge(FieldRation.WRAP,-batch.hand()-batch.mix(),Integer::sum);
            local=CoastPlan.ready(CoastRoutes.live(p),free,need-batch.total()).local();
        }
        String status=r.label+(m==Mode.DIVE?"备用 ":" ")+(ready+potions)+"/"+target.meals()+" · ";
        var row=note(notes,batch.total()+local<need?0:need>0?1:2,status);
        if(Exchange.loaded.rations())row.append(label(r.item)).append(" ×"+ready+"，");
        row.append("饮用药水 ×"+potions);
        if(batch.hand()>0)row.append(" · 手作 "+batch.hand());
        if(batch.mix()>0)row.append(" · 热搅拌 "+batch.mix()+" 批（每批 2 包）");
        if(local>0)row.append(" · 沿海可做 "+local+" 包");
        if(batch.total()+local<need)row.append(" · 仍缺 "+(need-batch.total()-local));
        if(need>0 && Exchange.loaded.rations())row.append(action("备料","food "+m.key()));
        if(need>0 && m==Mode.DIVE && Exchange.loaded.coast())row.append(action("沿海备餐","market coast"+(extended?" long":"")));
        var effect=BuiltInRegistries.MOB_EFFECT.get(ResourceLocation.parse(r.effect));
        var current=effect==null?null:p.getEffect(effect);
        var active=new StringJoiner(" · ");
        if(current!=null)active.add("当前"+r.label+(current.isInfiniteDuration()?"持续中":"余 "+current.getDuration()/20+" 秒")+"，不抵随身补给");
        if(ready>0 || batch.total()>0){
            boolean kit=bag.kits.contains(m);
            boolean fire=!kit && CampMeal.warm(p);
            active.add("现在吃一包 "+r.duration(kit,fire)/20+" 秒"+(kit?"（装备）":fire?"（营火旁）":""));
        }
        if(m==Mode.MINE)active.add("夜视不照亮方块");
        if(active.length()>0)note(notes,3,active.toString());
    }
    private static void powder(ServerPlayer p,DepartureBag bag,Mode m,Target target,int reserve,List<Note> notes){
        var f=FieldFind.valueOf(m.name());
        int ready=bag.powders(f),need=Math.max(0,target.powders()-ready);
        var plan=need>0?bag.powder(p,f,reserve):new Grinding(0,0,false);
        int left=Math.max(0,need-plan.possible());
        String status=" "+ready+"/"+target.powders();
        if(plan.diverted()>0)status+=" · 先留 "+reserve+" 碎片做灯";
        if(need>0)status+=" · 余料可制 "+plan.possible();
        if(left>0)status+=" · 仍缺 "+left;
        if(need>0 && plan.missingRoute())status+=" · 部分原料未核实";
        var row=note(notes,left>0?0:need>0?1:2,"").append(label(f.item)).append(status);
        if(need>0)row.append(action("单独估算","finds "+m.key()));
    }
    private static Component label(String id){
        var stack=ForgeGuide.sample(id);
        return stack.isEmpty()?Component.literal(id).withStyle(ChatFormatting.RED):stack.getHoverName();
    }
    private static void tools(ServerPlayer p,DepartureBag bag,Mode m,boolean longer,List<Note> notes){
        boolean survey=FieldWear.available();
        if(!Exchange.loaded.finds() && !survey)return;
        boolean kit=bag.kits.contains(m);
        String status=bag.lens?"已带望远镜":"缺望远镜 · 备紫水晶碎片 1、铜锭 2";
        if(Exchange.loaded.finds())status+=" · 持粉 "+FieldLens.range(kit)+" 格内至多 "+FieldLens.limit(kit,DiscoveryDesk.trained(p,m))+" 处";
        if(kit && bag.lens && !bag.gear.single(m))status+=" · 单点观测装备需复查";
        else if(kit && bag.lens && !bag.advice(m,longer).savesPowder())status+=" · 可免费单点观测";
        else if(!kit && !Exchange.loaded.finds())status+=" · 尚未配齐观测装备";
        var row=note(notes,!bag.lens?0:!Exchange.loaded.finds() && !kit?1:3,status);
        if(survey)row.append(action("观测搭配","gear field"));
        if(m==Mode.PATH && survey){
            String needle=bag.compass?"已带普通指南针":"缺普通指南针";
            if(bag.compass && bag.lens && !bag.kits.isEmpty())needle+=" · 副手持针，蹲下用主手举镜记回程";
            else needle+=" · 标记需要望远镜与任一观测组合";
            note(notes,bag.compass?3:1,needle);
        }
    }
}
