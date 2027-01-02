package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ChestMenu;
import static net.minecraft.commands.Commands.literal;
import static dev.expedition.exchange.DepotTask.Purpose;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.StationDesk.quantities;

/** A focused inspection uses the same physical interaction as a depot check, never a send ticket. */
final class TaskDesk {
    private TaskDesk(){}
    private static final TaskStock.History history=new TaskStock.History();
    static void reset(){TransitDesk.offers.reset();history.reset();BatchDesk.history.reset();}
    static void forget(ServerPlayer p){TransitDesk.offers.forget(p.getUUID());history.clear(p.getUUID());BatchDesk.history.clear(p.getUUID());}

    private static int request(ServerPlayer p,DepotTask task){
        try{return DepotTransfer.inspect(p,task.trip(),task);}
        catch(RuntimeException|LinkageError failure){
            DepotTransfer.cancel(p);
            return fail(p,"无法确认目标木桶，未生成清单。");
        }
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("plan").executes(c->menu(c.getSource().getPlayerOrException()));
        var orders=literal("order");
        var builds=literal("build");
        var trips=literal("trip");
        for(var kind:Purpose.values()){
            if(kind==Purpose.TRIP)continue;
            var parts=kind.command.split(" ");
            var entry=literal(parts[parts.length-1]).executes(c->request(c.getSource().getPlayerOrException(),new DepotTask(kind)));
            if(kind.order()){
                entry.then(literal("2").executes(c->request(c.getSource().getPlayerOrException(),
                    new DepotTask(kind,2,"",StationTrip.AUTO))));
                orders.then(entry);
            }else if(kind==Purpose.HERD)root.then(entry);
            else{
                if(kind.coloured())for(String dye:DepotTask.COLOURS)
                    entry.then(literal(dye).executes(c->request(c.getSource().getPlayerOrException(),
                        new DepotTask(kind,1,dye,StationTrip.AUTO))));
                builds.then(entry);
            }
        }
        for(var mode:FieldKits.Mode.values()){
            var entry=literal(mode.key()).executes(c->request(c.getSource().getPlayerOrException(),
                DepotTask.travel(new StationTrip(mode,false))));
            trips.then(entry.then(literal("long").executes(c->request(c.getSource().getPlayerOrException(),
                DepotTask.travel(new StationTrip(mode,true))))));
        }
        return root.then(orders).then(builds).then(trips);
    }
    private static int menu(ServerPlayer p){
        if(!StationSurvey.tasksEnabled())return fail(p,"请先启用基地配送、四站盘点和任务清单。");
        p.sendSystemMessage(Component.literal("对准站点桶或「基地分拣」，选一项后打开原桶。").withStyle(ChatFormatting.GOLD));
        var builds=Component.literal("牧场与建造");
        for(var kind:Purpose.values()){
            if(kind==Purpose.TRIP)continue;
            var task=new DepotTask(kind);
            if(!StationSurvey.available(task))continue;
            if(kind.order()){
                p.sendSystemMessage(Component.literal(kind.job.address+" · "+kind.title)
                    .append(action("一单",task.command())).append(action("两单",task.command()+" 2")));
            }else builds.append(action(kind.title,task.command()));
        }
        p.sendSystemMessage(builds);
        if(TripCrew.enabled())for(boolean longer:List.of(false,true)){
            var line=Component.literal(longer?"远征长途":"远征短途");
            for(var mode:FieldKits.Mode.values())line.append(action(mode.title,DepotTask.travel(new StationTrip(mode,longer)).command()));
            p.sendSystemMessage(line);
        }
        p.sendSystemMessage(Component.literal("自动选色。指定颜色可输入 /mozu depot plan build room red"));
        return 1;
    }
    static void changes(ServerPlayer p,TaskStock.Delta d,String raw){
        if(d==null)return;
        var line=Component.literal("与上次相比 · 散货缺口");
        quantities(line,"少缺",d.fewer(),ChatFormatting.GREEN);
        quantities(line,"多缺",d.more(),ChatFormatting.YELLOW);
        quantities(line,raw+"少缺",d.rawFewer(),ChatFormatting.GREEN);
        quantities(line,raw+"多缺",d.rawMore(),ChatFormatting.YELLOW);
        if(line.getSiblings().isEmpty())line.append("未变");
        p.sendSystemMessage(line);
    }
    static void show(ServerPlayer p,ChestMenu menu,DepotTickets.Target target,DepotTask task,
                     DepotInventory audit,List<RefillPlan.Cell> snapshot,long now){
        var report=StationSurvey.task(p,menu,target.name(),task);
        var actual=report.current();
        var row=actual.rows.get(0);
        var boxes=report.shipments();
        var later=report.forecast();
        var delta=history.compare(p.getUUID(),target,report.selection(),now,loaded.taskMinutes(),row);
        p.sendSystemMessage(Component.literal("「"+target.name()+"」"+task.title()+" · 单项试算，其他任务另查")
            .withStyle(ChatFormatting.GOLD));
        StationDesk.warn(p,actual,audit,snapshot);
        if(boxes.ignored()+boxes.conflicts()>0)p.sendSystemMessage(Component.literal("已排除其他地址或无法核实的包裹 "+
            boxes.ignored()+" 个，分包编号冲突 "+boxes.conflicts()+" 个。").withStyle(ChatFormatting.YELLOW));
        var quote=actual;
        if(later==null)StationDesk.detail(p,row,"现有散货",false);
        else{
            var next=later.rows.get(0);
            var line=Component.literal("桶内封包 "+boxes.barrel()+"，主背包封包 "+boxes.carried()+"。先拆包再备料。");
            quantities(line,"散货暂留",row.held,ChatFormatting.AQUA);
            quantities(line,"未拆时缺",row.missing,ChatFormatting.GRAY);
            quantities(line,"包内可用",TaskStock.difference(next.held,stockHeld(actual,row,next)),ChatFormatting.AQUA);
            p.sendSystemMessage(line);
            if(report.extraSlots()>0)p.sendSystemMessage(Component.literal("全部拆入仍差 "+report.extraSlots()+
                " 个空格，已扣去能合堆的数量和桶内封包腾出的格位。请先腾位或分批拆包。").withStyle(ChatFormatting.YELLOW));
            StationDesk.detail(p,next,"全部拆入后预计",true);
            quote=later;
        }
        changes(p,delta,"替代料");
        var finalRow=quote.rows.get(0);
        if(finalRow.missing.isEmpty())p.sendSystemMessage(Component.literal(
            (later==null?"现有散货":"预计拆包后")+" · 无列出的补货缺口。请核对加工和另备条件。"));
        else if(later!=null)p.sendSystemMessage(Component.literal("先核对收货，拆包后再重算手动补料，避免占用同一空位。"));
        else if(finalRow.job!=StationPlan.Job.TRIP){
            var goods=DepotInventory.all(loaded);
            var top=quote.topUp(goods,snapshot,loaded.depot().capacity());
            var raw=quote.topUp(goods,snapshot,loaded.depot().capacity(),true);
            if(top.delivered()+raw.delivered()>0){
                var line=Component.literal("主背包余量 · 按当前空位试算");
                quantities(line,"直接补",top.moved(),ChatFormatting.AQUA);
                if(!raw.moved().equals(top.moved())){
                    if(raw.delivered()>0)quantities(line,"或走原料",raw.moved(),ChatFormatting.AQUA);
                    if(top.delivered()>0 && raw.delivered()>0)line.append(" 两种方案勿相加");
                }
                p.sendSystemMessage(line);
            }
        }
        if(report.match()!=null)report.match().show(p,boxes.sealed(),row.picked);
        var again=report.selection().command();
        if(task.purpose().coloured())p.sendSystemMessage(Component.literal("本次选色 · ").append(ForgeGuide.sample("minecraft:"+report.selection().colour()+"_wool").getHoverName())
            .append(action("重新选色",new DepotTask(task.purpose()).command())));
        p.sendSystemMessage(Component.literal("仅查当前可见的同址封包。未锁货，未搬运，设备另备。")
            .append(action("重算",again)).append(action("其他任务","depot plan")));
    }
    private static Map<String,Integer> stockHeld(StationPlan actual,StationPlan.Row row,StationPlan.Row next){
        var counts=new HashMap<String,Integer>();
        for(var id:next.held.keySet())counts.put(id,actual.left(id)+row.held.getOrDefault(id,0));
        return counts;
    }
}
