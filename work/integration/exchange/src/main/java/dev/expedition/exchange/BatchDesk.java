package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ChestMenu;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.DepotTask.Purpose;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.StationDesk.quantities;

/** Each link describes its entire list. Old chat links cannot append to a newer list or issue a send. */
final class BatchDesk {
    private BatchDesk(){}
    static final TaskStock.History history=new TaskStock.History();
    static boolean enabled(){return StationSurvey.tasksEnabled() && loaded.batchLimit()>=2;}
    static boolean available(BatchPlan list){
        return enabled() && !list.tasks().isEmpty() && list.tasks().size()<=loaded.batchLimit()
            && list.tasks().stream().allMatch(StationSurvey::available);
    }

    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        return literal("batch").executes(c->request(c.getSource().getPlayerOrException(),"",true))
            .then(literal("edit").then(argument("items",StringArgumentType.greedyString())
                .executes(c->request(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"items"),true))))
            .then(argument("items",StringArgumentType.greedyString())
                .executes(c->request(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"items"),false)));
    }
    private static int request(ServerPlayer p,String words,boolean edit){
        if(edit && TransitDesk.pending(p))return fail(p,"请先处理已挂起的申请，再调整备料顺序。");
        if(!edit)DepotTransfer.cancel(p);
        if(!enabled())return fail(p,"请先启用基地配送、四站盘点、任务清单和合并备料。");
        BatchPlan list;
        try{list=words.isEmpty()?new BatchPlan(List.of()):BatchPlan.parse(words,loaded.batchLimit());}
        catch(IllegalArgumentException bad){return fail(p,bad.getMessage());}
        if(!words.isEmpty() && !available(list))return fail(p,"清单内有未启用的任务。");
        try{
            if(!edit)return DepotTransfer.inspect(p,StationTrip.AUTO,null,list);
            menu(p,list);
            return 1;
        }catch(RuntimeException|LinkageError failure){
            if(!edit)DepotTransfer.cancel(p);
            return fail(p,"无法核实任务或木桶，请重新选择。");
        }
    }
    private static String edit(BatchPlan list){return list.tasks().isEmpty()?"depot batch":"depot batch edit "+list.text();}
    private static void offer(MutableComponent line,BatchPlan list,DepotTask task,String label){
        if(!StationSurvey.available(task) || list.tasks().contains(task))return;
        BatchPlan next;
        try{next=list.set(task);}catch(IllegalArgumentException overlap){return;}
        if(next.tasks().size()<=loaded.batchLimit())line.append(action(label,edit(next)));
    }
    private static void menu(ServerPlayer p,BatchPlan list){
        p.sendSystemMessage(Component.literal("合并备料 · 按顺序分料，同类改数量，最多 "+loaded.batchLimit()+" 项。请使用最新一组按钮。")
            .withStyle(ChatFormatting.GOLD));
        int i=0;
        for(var task:list.tasks()){
            var line=Component.literal((i+1)+" · "+task.title()+(task.colour().isEmpty()?"":" · "+task.colour()));
            if(i>0)line.append(action("置顶",edit(list.first(i))));
            p.sendSystemMessage(line.append(action("移除",edit(list.remove(i++)))));
        }
        var builds=Component.literal("牧场与建造");
        var workshop=Component.literal("工坊首件");
        for(var kind:Purpose.values()){
            if(kind==Purpose.TRIP)continue;
            if(kind.workshop())offer(workshop,list,new DepotTask(kind),kind.title);
            else if(!kind.order())offer(builds,list,new DepotTask(kind),kind.title);
            else{
                var line=Component.literal(kind.title);
                offer(line,list,new DepotTask(kind),"一单");
                offer(line,list,new DepotTask(kind,2,"",StationTrip.AUTO),"两单");
                if(!line.getSiblings().isEmpty())p.sendSystemMessage(line);
            }
        }
        if(!builds.getSiblings().isEmpty())p.sendSystemMessage(builds);
        if(!workshop.getSiblings().isEmpty())p.sendSystemMessage(workshop);
        for(boolean longer:List.of(false,true)){
            var line=Component.literal(longer?"长途":"短途");
            for(var mode:FieldKits.Mode.values())offer(line,list,DepotTask.travel(new StationTrip(mode,longer)),mode.title);
            if(!line.getSiblings().isEmpty())p.sendSystemMessage(line);
        }
        if(!list.tasks().isEmpty())p.sendSystemMessage(Component.literal("对准「基地分拣」"+(list.jobs().size()==1?"或本站桶":"")+"，点击后打开原桶。")
            .append(action("按此顺序盘点","depot batch "+list.text())).append(action("重选","depot batch")));
    }

    private static void totals(ServerPlayer p,String title,Map<String,Integer> direct,Map<String,Integer> raw){
        var line=Component.literal(title);
        quantities(line,"直接补",direct,ChatFormatting.YELLOW);
        if(!direct.equals(raw)){
            if(raw.isEmpty())line.append(" 原料路线无额外物品，请核对供水等条件。");
            else{
                quantities(line,"改走原料",raw,ChatFormatting.AQUA);
                if(!direct.isEmpty())line.append(" 两列任选一列，不相加。");
            }
        }
        if(raw.isEmpty() && direct.isEmpty())line.append("未列出新增缺口，待收及加工另核。");
        p.sendSystemMessage(line);
    }
    static void show(ServerPlayer p,ChestMenu menu,DepotTickets.Target target,BatchPlan list,
                     DepotInventory audit,List<RefillPlan.Cell> snapshot,long now){
        var report=StationSurvey.batch(p,menu,target.name(),list);
        var actual=report.current();
        var selected=actual.resolved();
        var boxes=report.shipments();
        boolean forecast=report.forecast()!=null;
        var bill=forecast?report.forecast():actual;
        var direct=actual.needs(false);
        var raw=actual.needs(true);
        var delta=history.compare(p.getUUID(),target,selected,now,loaded.taskMinutes(),direct,raw);
        var combined=new StationPlan(Map.of());
        for(var line:actual.lines())combined.rows.add(line.row());
        boolean manual=!forecast && !direct.isEmpty();
        var goods=manual?DepotInventory.all(loaded):null;
        int cap=loaded.depot().capacity();
        var hand=manual?actual.topUp(goods,snapshot,cap,false):Map.<String,Integer>of();
        var inputs=manual?actual.topUp(goods,snapshot,cap,true):Map.<String,Integer>of();
        var first=hand.isEmpty()?inputs:hand;
        var title=Component.literal("「"+target.name()+"」按序分料 · ").append(StationDesk.next(
            combined.rows,forecast,report.extraSlots(),first.values().stream().mapToInt(Integer::intValue).sum()));
        quantities(title,"散货暂留",actual.held(),ChatFormatting.AQUA);
        if(forecast){
            title.append(" · 桶内 "+boxes.barrel()+" 包，随身 "+boxes.carried()+" 包");
            quantities(title,"未拆时合缺",direct,ChatFormatting.GRAY);
            if(!direct.equals(raw))quantities(title,"或走原料",raw,ChatFormatting.GRAY);
            quantities(title,"拆后仍用散货",bill.held(),ChatFormatting.AQUA);
        }
        p.sendSystemMessage(title);
        StationDesk.warn(p,combined,audit,snapshot);
        if(boxes.ignored()+boxes.conflicts()>0)p.sendSystemMessage(Component.literal("忽略其他地址或异常封包 "+boxes.ignored()+
            " 个，另排除分包编号冲突 "+boxes.conflicts()+" 个。").withStyle(ChatFormatting.YELLOW));
        int i=0;
        for(var line:bill.lines()){
            var task=line.task();
            var split=Component.literal((i+1)+" · "+task.title());
            if(forecast){
                quantities(split,"未拆时缺",actual.lines().get(i).row().missing,ChatFormatting.GRAY);
                quantities(split,"预计用包内",line.boxed(),ChatFormatting.AQUA);
                quantities(split,"预计用散货",line.loose(),ChatFormatting.AQUA);
                split.append(" → 拆后预计");
            }
            if(!forecast){
                var earlier=actual.earlier(i);
                if(!earlier.isEmpty()){
                    var details=new ArrayList<Component>();
                    for(var h:earlier)details.add(Component.literal((h.index()+1)+" · "+h.title()+" 留了 ")
                        .append(StationDesk.label(h.id())).append(" ×"+h.amount()));
                    StationDesk.tip(split,"前项占料",details,ChatFormatting.YELLOW);
                    split.append(action("改为优先",edit(selected.first(i))));
                }
            }
            StationDesk.detail(p,line.row(),split,forecast);
            i++;
        }
        totals(p,forecast?"拆包后合计":"全单缺口",bill.needs(false),bill.needs(true));
        if(report.match()!=null)for(var line:actual.lines())if(line.row().job==StationPlan.Job.TRIP)
            report.match().show(p,report.tripParcels(),line.row().picked);
        TaskDesk.changes(p,delta,"原料路线");
        if(!hand.isEmpty() || !inputs.isEmpty()){
            var handLine=Component.literal("可手补 · 已扣随身留料，共用空位");
            quantities(handLine,"直接补",hand,ChatFormatting.AQUA);
            if(!inputs.equals(hand))quantities(handLine,"或走原料",inputs,ChatFormatting.AQUA);
            p.sendSystemMessage(handLine);
        }
        p.sendSystemMessage(Component.literal("共用一桶，留种一次，余产不抵后单。预留不锁货。")
            .append(action("同序复查","depot batch "+selected.text())).append(action("调整顺序",edit(selected))));
    }
}
