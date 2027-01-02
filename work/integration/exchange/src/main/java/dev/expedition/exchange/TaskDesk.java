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
        var workshop=Component.literal("工坊首件");
        for(var kind:Purpose.values()){
            if(kind==Purpose.TRIP)continue;
            var task=new DepotTask(kind);
            if(!StationSurvey.available(task))continue;
            if(kind.order()){
                p.sendSystemMessage(Component.literal(kind.job.address+" · "+kind.title)
                    .append(action("一单",task.command())).append(action("两单",task.command()+" 2")));
            }else (kind.workshop()?workshop:builds).append(action(kind.title,task.command()));
        }
        p.sendSystemMessage(builds);
        if(!workshop.getSiblings().isEmpty())p.sendSystemMessage(workshop);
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
        var heading=Component.literal("「"+target.name()+"」"+task.title()+" · ");
        int cap=loaded.depot().capacity();
        boolean hand=later==null && !row.missing.isEmpty() && row.job!=StationPlan.Job.TRIP;
        var goods=hand?DepotInventory.all(loaded):null;
        var direct=hand?actual.topUp(goods,snapshot,cap).moved():Map.<String,Integer>of();
        var raw=hand?actual.topUp(goods,snapshot,cap,true).moved():Map.<String,Integer>of();
        var first=direct.isEmpty()?raw:direct;
        heading.append(StationDesk.next(actual.rows,later!=null,report.extraSlots(),
            first.values().stream().mapToInt(Integer::intValue).sum()));
        quantities(heading,"直接补",direct,ChatFormatting.AQUA);
        if(!raw.equals(direct))quantities(heading,"或走原料",raw,ChatFormatting.AQUA);
        if(later!=null)heading.append(" · 桶内 "+boxes.barrel()+" 包，随身 "+boxes.carried()+" 包");
        p.sendSystemMessage(heading);
        StationDesk.warn(p,actual,audit,snapshot);
        if(boxes.ignored()+boxes.conflicts()>0)p.sendSystemMessage(Component.literal("已排除其他地址或无法核实的包裹 "+
            boxes.ignored()+" 个，分包编号冲突 "+boxes.conflicts()+" 个。").withStyle(ChatFormatting.YELLOW));
        if(later==null)StationDesk.detail(p,row,Component.literal("现有散货"),false);
        else{
            var next=later.rows.get(0);
            var line=Component.literal("拆包前");
            quantities(line,"散货暂留",row.held,ChatFormatting.AQUA);
            quantities(line,"未拆时缺",row.missing,ChatFormatting.GRAY);
            quantities(line,"包内可用",TaskStock.difference(next.held,stockHeld(actual,row,next)),ChatFormatting.AQUA);
            StationDesk.detail(p,next,line.append(" → 全拆预计"),true);
        }
        changes(p,delta,"替代料");
        if(report.match()!=null)report.match().show(p,boxes.sealed(),row.picked);
        var again=report.selection().command();
        if(task.purpose().coloured())p.sendSystemMessage(Component.literal("本次选色 · ").append(ForgeGuide.sample("minecraft:"+report.selection().colour()+"_wool").getHoverName())
            .append(action("重新选色",new DepotTask(task.purpose()).command())));
        p.sendSystemMessage(Component.literal("单项试算，只查可见同址封包。未锁货，未搬运。")
            .append(action("重算",again)).append(action("其他任务","depot plan")));
    }
    private static Map<String,Integer> stockHeld(StationPlan actual,StationPlan.Row row,StationPlan.Row next){
        var counts=new HashMap<String,Integer>();
        for(var id:next.held.keySet())counts.put(id,actual.left(id)+row.held.getOrDefault(id,0));
        return counts;
    }
}
