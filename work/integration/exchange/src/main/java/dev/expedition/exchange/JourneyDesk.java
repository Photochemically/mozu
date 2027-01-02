package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.*;
import dev.expedition.exchange.TravelRecord.Focus;

final class JourneyDesk {
    private JourneyDesk(){}
    private static final int PAGE=6;
    private static final String INVALID="行程记录无法读取，已保留原记录。请核对存档和组件版本。";
    static LiteralArgumentBuilder<CommandSourceStack> start(Mode m,boolean extended){
        var cmd=literal("start").executes(c->begin(c.getSource().getPlayerOrException(),m,extended,Focus.ALL));
        for(var f:Focus.values())if(f!=Focus.ALL && f.available(m,true,true,true))
            cmd.then(literal(f.key()).executes(c->begin(c.getSource().getPlayerOrException(),m,extended,f)));
        return cmd;
    }
    static void register(LiteralArgumentBuilder<CommandSourceStack> root){
        root.then(HaulDesk.commands());
        root.then(SourceDesk.hub()).then(SourceDesk.next());
        root.then(TravelDesk.commands());
        root.then(literal("status").executes(c->view(c.getSource().getPlayerOrException(),false,1)));
        root.then(literal("log").executes(c->view(c.getSource().getPlayerOrException(),true,1))
            .then(argument("page",IntegerArgumentType.integer(1,17))
                .executes(c->view(c.getSource().getPlayerOrException(),true,IntegerArgumentType.getInteger(c,"page")))));
        root.then(literal("return").executes(c->view(c.getSource().getPlayerOrException(),false,1))
            .then(argument("tripId",StringArgumentType.word())
                .executes(c->finish(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"tripId")))));
        root.then(literal("reuse").executes(c->reuse(c.getSource().getPlayerOrException())));
        root.then(literal("unarm").executes(c->SupplyRefill.cancel(c.getSource().getPlayerOrException())));
    }
    static void links(ServerPlayer p,Mode m,boolean extended){
        if(!JourneyLog.enabled())return;
        var actions=Component.empty();
        var data=ledger(p);
        boolean active=data!=null && data.contains(LIVE);
        if(active && PackingDesk.enabled())actions.append(action("查行装","trip check"));
        if(m!=null){
            var key=TripCrew.key(m,extended);
            if(!active && PackingDesk.enabled())actions.append(action("查行装",key+" check"));
            actions.append(action("记下行程",key+" start")).append(TravelDesk.aimLink(m,extended)).append(action("按通用量补齐",key+" refill"));
        }
        if(active)actions.append(action("途中余量","trip status")).append(PackingDesk.current()).append(action("回程清点","trip return"));
        if(data!=null && data.contains(LAST))actions.append(action("上次收获","trip log"));
        if(HaulDesk.enabled() && data!=null && !data.contains(LIVE) && data.contains(LAST))
            actions.append(action("整理收获","trip sort"));
        if(TravelDesk.enabled() && data!=null && (data.contains(LIVE) || data.contains(LAST)))
            actions.append(action("远征见闻","trip notes"));
        actions.append(action("材料目标","trip source"));
        if(SupplyRefill.pending(p))actions.append(action("取消补货","trip unarm"));
        if(!actions.getSiblings().isEmpty())p.sendSystemMessage(actions);
    }
    static boolean clearHands(ServerPlayer p){
        return p.containerMenu==p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty()
            && p.inventoryMenu.getCraftSlots().isEmpty() && !p.isUsingItem();
    }
    private static int begin(ServerPlayer p,Mode m,boolean extended,Focus focus){
        if(focus!=Focus.ALL && !TravelDesk.accepts(m,focus))return fail(p,"这个探索重点当前不可选。");
        if(!JourneyLog.eligible(p))return fail(p,"当前不能记录行程");
        if(!clearHands(p))return fail(p,"请先收好合成栏与手中物品，关闭菜单后再出发");
        var data=ledger(p);
        try{
            if(get(data,p.getUUID(),false)!=null){
                p.sendSystemMessage(Component.literal("已有进行中的行程。").append(action("查看并收队","trip status")));
                return 0;
            }
            get(data,p.getUUID(),true);
        }catch(RuntimeException invalid){return fail(p,INVALID);}
        var bag=new DepartureBag(p,m==Mode.DIVE);
        var entry=JourneyBook.start(p.getUUID(),m,extended,JourneyLog.snapshot(p,m,bag));
        data.put(LIVE,entry.write());
        JourneyLog.attach(p,data);
        TravelDesk.begin(p,data,entry,focus);
        SupplyRefill.disarm(p);
        PackingDesk.leaving(p,entry,bag,focus);
        return 1;
    }
    private static int finish(ServerPlayer p,String key){
        if(!JourneyLog.eligible(p))return fail(p,"当前不能清点行程");
        if(!clearHands(p))return fail(p,"收好合成栏与手中物品后再清点");
        var data=ledger(p);
        try{
            var live=get(data,p.getUUID(),false);
            if(live==null || !live.key().toString().equals(key))return fail(p,"这条行程已过期，请重新查单");
            if(!close(data,p.getUUID(),live.key(),JourneyLog.snapshot(p,live.mode())))return fail(p,"行程已变化");
            TravelDesk.finish(p,data,live);
            SupplyRefill.disarm(p);
        }catch(RuntimeException invalid){return fail(p,INVALID);}
        return view(p,true,1);
    }
    static String title(JourneyBook j){return DepartureDesk.title(j.mode())+(j.extended()?"长途":"短途");}
    static String stock(Stock s){return "照明 "+s.lights()+" · 行粮或药水 "+s.meals()+" · 粉 "+s.powders();}
    private static String air(Snapshot s){
        return s.air()<0?"未核实":s.capacity()==0?"无已装备气罐":s.air()+"/"+s.capacity();
    }
    private static boolean goalStatus(ServerPlayer p,JourneyBook live,DepartureBag bag){
        if(!PackingDesk.enabled() || !TripCrew.enabled())return false;
        try{
            var notes=TravelRecord.find(ledger(p),live,false);
            if(notes==null || !TravelDesk.accepts(live.mode(),notes.focus()))return false;
            var plan=PackingPlan.inspect(p,live.mode(),live.extended(),notes.focus());
            var supply=HaulBag.supplies(p,plan,bag);
            var gap=supply.gaps(false);
            var text=Component.literal(notes.focus().title+" · "+(supply.gaps(true).empty()?"消耗品已齐":
                gap.empty()?"用随身材料即可补齐":"现制后还缺 "+ResupplyPlan.list(gap)));
            p.sendSystemMessage(text.append(action("查行装","trip check")).append(action("生产与补货","trip pack line")));
            return true;
        }catch(RuntimeException | LinkageError unavailable){return false;}
    }
    private static int view(ServerPlayer p,boolean closed,int page){
        if(!JourneyLog.eligible(p))return fail(p,"当前不能查看行程");
        JourneyBook j;
        try{j=get(ledger(p),p.getUUID(),closed);}
        catch(RuntimeException invalid){return fail(p,INVALID);}
        if(j==null)return fail(p,closed?"还没有回程记录":"尚未开始行程。先到 /mozu trip 选择目的地并记下行程。");
        var active=j;
        var bag=closed?null:new DepartureBag(p,j.mode()==Mode.DIVE);
        if(!closed)j=j.finish(JourneyLog.snapshot(p,j.mode(),bag));
        var key=TripCrew.key(j.mode(),j.extended());
        var before=j.start();
        var after=j.end();
        var need=(closed?JourneyLog.target(j.mode(),j.extended()):bag.target(j.mode(),j.extended())).missing(after.carried());
        p.sendSystemMessage(Component.literal(title(j)+(closed?" · 回程记录":" · 途中余量")).withStyle(ChatFormatting.GOLD)
            .append(action("当前清单",key)).append(GoalDesk.link(j.mode(),j.extended())).append(OutlookDesk.link(j.extended())));
        if(page==1){
            p.sendSystemMessage(Component.literal("出发 "+stock(before.carried())+"\n"+(closed?"回程 ":"当前 ")+stock(after.carried())));
            p.sendSystemMessage(Component.literal("本路线用掉行粮 "+j.mealsUsed()+"、药水 "+j.potionsUsed()+"、粉 "+j.powdersUsed()
                +" · 各类灯具使用统计 "+(j.lightDelta()<0?"已重置":j.lightDelta()+" 次")));
            if(loaded.care().enabled()){
                var care=Component.literal("蜂蜜瓶与奶桶");
                if(j.honeyUsed()+j.milkUsed()>0)care.append(" · 已记录饮用 "+j.honeyUsed()+" 瓶蜜、"+j.milkUsed()+" 桶奶");
                p.sendSystemMessage(care.append(CareDesk.link(j.extended())));
            }
            if(!j.refilled().isEmpty())p.sendSystemMessage(Component.literal("途中自动补入 "
                +j.refilled().values().stream().mapToInt(Integer::intValue).sum()+" 件，已从下方净变化中扣除。"));
            if(j.mode()==Mode.DIVE)p.sendSystemMessage(Component.literal("穿戴储气 "+air(before)+" → "+air(after)+" · 换罐也会改变读数"));
            if(before.deaths()!=after.deaths() || before.skipped()+after.skipped()>0)
                p.sendSystemMessage(Component.literal("途中有死亡统计变化或未计入的物品，净变化可能包含遗失。").withStyle(ChatFormatting.YELLOW));
            if(closed || !goalStatus(p,active,bag)){
                var text=Component.literal((closed?"回程时按通用量":"按当前穿戴")+
                    (need.empty()?"消耗品已齐":"仍缺 "+ResupplyPlan.list(need)));
                if(closed && PackingDesk.enabled() && TripCrew.enabled())text.append(action("重新选重点",key+" aim"));
                if(!need.empty())text.append(closed?action("重查现有装备",key):action("按穿戴补齐",key+" refill"));
                if(BrewDesk.trips() && (need.meals()>0 || j.potionsUsed()>0))
                    text.append(action("按现货备药","brew "+j.mode().key()+(j.extended()?" long":"")));
                p.sendSystemMessage(text);
            }
        }
        if(page==1)TravelDesk.summary(p,j,closed);
        if(closed && page==1 && HaulDesk.enabled() && j.changes().stream().anyMatch(row->row.delta()>0))
            p.sendSystemMessage(Component.literal("卸货前可查看留样、加工和收购。").append(action("整理收获","trip sort"))
                .append(FirstDesk.enabled(p)?action("分三类",ReturnDesk.LAST):Component.empty()));
        if(closed && page==1 && loaded.finds() && hasMaterials(j))
            p.sendSystemMessage(Component.literal("带回的材料还可制粉。").append(action("查再加工","trip reuse")));
        if(!closed){
            p.sendSystemMessage(Component.literal("回程后、卸货前确认。").append(action("确认收队","trip return "+j.key())));
        }
        if(page==1)SourceDesk.outlook(p,j.extended());
        cargo(p,j,closed,page);
        return 1;
    }
    private static boolean hasMaterials(JourneyBook j){
        for(var f:FieldFind.values())for(var s:f.sources)
            if(j.available(s.id(),LIMIT,0)>0)return true;
        return false;
    }
    private static int reuse(ServerPlayer p){
        if(!JourneyLog.eligible(p) || !loaded.finds())return fail(p,"行程或显迹粉未启用");
        JourneyBook j;
        if(!clearHands(p))return fail(p,"请先关闭菜单并收起合成栏和鼠标上的物品。");
        try{
            var root=ledger(p);
            if(get(root,p.getUUID(),false)!=null)return fail(p,"还有行程未收队，请先清点。");
            j=get(root,p.getUUID(),true);
        }
        catch(RuntimeException invalid){return fail(p,INVALID);}
        if(j==null)return fail(p,"请先完成一次回程清点");
        if(!hasMaterials(j))return fail(p,"上次没有净增可制粉的材料");
        var bag=new DepartureBag(p,false);
        HaulPlan.Planner preview;
        try{preview=HaulBag.collect(p,j,null,bag).planner();}
        catch(RuntimeException | LinkageError unavailable){return fail(p,"留样无法核实，请先检查随身物资。");}
        var materials=preview.finish();
        p.sendSystemMessage(Component.literal("先留样，再按主背包净增试算。各路线分别估算，与分料单不能叠加。")
            .withStyle(ChatFormatting.GOLD));
        for(var f:FieldFind.values()){
            if(f.sources.stream().noneMatch(s->j.available(s.id(),LIMIT,0)>0))continue;
            var target=bag.goal(f.mode,j.extended());
            int reserve=f.mode==Mode.DIVE && bag.light.packed(true)<target.lights()
                ?preview.estimateLights(f.mode,bag.light.packed(true),target.lights(),DepartureLights.routes(p)).reserved():0;
            var sources=new ArrayList<FieldFind.Supply>();
            for(var s:f.sources){
                int n=j.available(s.id(),bag.raw(s.id()),s.id().equals("minecraft:prismarine_shard")?reserve:0);
                int left=Math.max(0,materials.surplus().getOrDefault(HaulPlan.unit(s.id()),0)-
                    (s.id().equals("minecraft:prismarine_shard")?reserve:0));
                n=Math.min(n,Math.min(left,materials.raw(s.id())));
                if(n>0)sources.add(FindShelf.supply(p,f,s,n));
            }
            var grind=Departure.grind(sources,0);
            int shortage=Math.max(0,target.powders()-bag.powders(f)-grind.possible());
            var text=Component.literal(f.mode.title+(j.extended()?"长途":"短途")+" · 可制 "+grind.possible()+" 份"
                +(shortage>0?" · 制后仍缺 "+shortage:" · 制后够用"));
            if(reserve>0)text.append(" · 照明预留碎片 "+reserve);
            if(grind.missingRoute())text.append(" · 部分配方未核实");
            p.sendSystemMessage(text.append(action("原料与设备","finds "+f.mode.key()))
                .append(action("出发清单",TripCrew.key(f.mode,j.extended()))));
        }
        return 1;
    }
    private static void cargo(ServerPlayer p,JourneyBook j,boolean closed,int page){
        var changes=j.changes();
        if(changes.isEmpty()){
            p.sendSystemMessage(Component.literal("扣除自动补货后，随身物品按种类和数量比较无变化。"));
            return;
        }
        int pages=(changes.size()+PAGE-1)/PAGE;
        page=Math.min(page,pages);
        var heading=Component.literal("物品净变化 · 含交换、存取与制作，忽略品质和耐久").withStyle(ChatFormatting.GRAY);
        if(closed){
            if(page>1)heading.append(action("上页","trip log "+(page-1)));
            if(page<pages)heading.append(action("下页","trip log "+(page+1)));
        }else if(pages>1)heading.append(" · 先列前六种，收队后见全部");
        p.sendSystemMessage(heading);
        var line=Component.empty();
        for(int i=(page-1)*PAGE;i<Math.min(page*PAGE,changes.size());i++){
            var change=changes.get(i);
            var item=BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(change.id()));
            var name=item.isPresent()?Component.translatable(item.get().getDescriptionId()):Component.literal(change.id());
            line.append(name.withStyle(change.delta()>0?ChatFormatting.GREEN:ChatFormatting.GRAY))
                .append((change.delta()>0?" +":" ")+change.delta()+"  ");
            if(change.delta()>0 && loaded.finds())for(var f:FieldFind.values())
                if(f.sources.stream().anyMatch(s->s.id().equals(change.id())))
                    line.append(action(f.mode.title+"制粉","finds "+f.mode.key()));
        }
        p.sendSystemMessage(line);
    }
}
