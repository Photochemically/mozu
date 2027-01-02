package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ChestMenu;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.StationPlan.*;

final class StationDesk {
    private StationDesk(){}
    static Component label(String id){
        if(id.startsWith("#")||id.equals(MidGoods.PRINT))return MidDesk.name(id);
        var item=ForgeGuide.sample(id);
        return item.isEmpty()?Component.literal(id):item.getHoverName();
    }
    static void tip(MutableComponent line,String caption,List<Component> details,ChatFormatting colour){
        // Limit each hover page, including large mixed barrels with many different raw materials.
        for(int i=0;i<details.size();i+=6){
            var content=Component.literal(caption);
            for(var part:details.subList(i,Math.min(details.size(),i+6)))content.append("\n").append(part);
            line.append(Component.literal(" ["+caption+(details.size()>6?" "+(i/6+1):"")+"]")
                .withStyle(s->s.withColor(colour).withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,content))));
        }
    }
    static void quantities(MutableComponent line,String caption,Map<String,Integer> counts,ChatFormatting colour){
        var parts=new ArrayList<Component>();
        counts.forEach((id,n)->parts.add(Component.empty().append(label(id)).append(" ×"+n)));
        tip(line,caption,parts,colour);
    }
    static MutableComponent choices(boolean extended){
        var list=Component.literal(extended?"长途盘点":"短途盘点");
        for(var mode:FieldKits.Mode.values())
            list.append(action(mode.title,"depot check "+new StationTrip(mode,extended).key()));
        return list;
    }
    static void warn(ServerPlayer p,StationPlan plan,DepotInventory audit,List<RefillPlan.Cell> snapshot){
        for(var lane:audit.rows())if(!lane.misplaced().isEmpty()){
            var shared=new ArrayList<Component>();
            int total=0;
            for(var item:plan.shared(lane,snapshot))if(item.local()>0){
                total+=item.local();
                shared.add(Component.literal("第 "+item.slot()+" 格 · 本站留 "+item.local()+" · 本单未占 "+item.outside()));
            }
            if(total>0){
                var warning=Component.literal("默认去「"+lane.lane().address+"」的货，本站先留 "+total+" 件");
                tip(warning,"看格位",shared,ChatFormatting.YELLOW);
                p.sendSystemMessage(warning);
            }
        }
    }
    static MutableComponent next(List<Row> rows,boolean parcels,int slots,int hand){
        var choice=NextAdvice.station(rows,parcels,slots,hand);
        var row=choice.row();
        var text=switch(choice.step()){
            case SPACE -> Component.literal("先腾 "+choice.amount()+" 格或分批拆包，再复查");
            case UNPACK -> Component.literal("先按收件站拆包，复查后再补料");
            case TAKE -> Component.literal("先取 ").append(label(row.firstPiece)).append(" 放入主背包，不必重做");
            case PACK -> Component.literal("随身先做 · "+ResupplyPlan.list(row.packing.make())+"，取件后复查");
            case PROCESS -> {
                var work=row.work.get(0);
                yield Component.literal(row.title+"有料 · "+work.method()+" → ").append(label(work.product()))
                    .append(" ×"+work.amount()+"，设备另核");
            }
            case TOP_UP -> Component.literal("主背包可手补 "+choice.amount()+" 件");
            case COLLECT -> Component.literal(row.title+"先备 · ").append(label(row.missing.keySet().iterator().next()));
            case WAIT -> Component.literal("有待收物资，先查余单");
            case REVIEW -> Component.literal("核对预留和另备条件");
        };
        return text.withStyle(ChatFormatting.GOLD);
    }
    static void detail(ServerPlayer p,Row row,MutableComponent line,boolean forecast){
        if(!row.waiting.empty())line.append(" · 有待收");

        quantities(line,"目标",row.targets,ChatFormatting.GOLD);
        quantities(line,"随身已齐",row.personal,ChatFormatting.GREEN);
        if(row.firstPiece!=null && !forecast){
            String path=row.firstPiece.equals(MidGoods.CLOTH_ID)||row.firstPiece.equals(MidGoods.CASING)?"trip":"industry";
            if(path.equals("trip") && row.destination!=null)path+=" "+row.destination.key();
            line.append(action(row.personal.isEmpty()?"查工序":"查登记","path mid "+path));
        }
        quantities(line,"背包留料",row.inBag,ChatFormatting.AQUA);
        if(!row.packing.make().empty()){
            line.append(" · "+(forecast?"预计随身做 ":"随身可做 ")+ResupplyPlan.list(row.packing.make()));
            quantities(line,"留在背包",row.packing.ingredients(),ChatFormatting.AQUA);
        }
        quantities(line,forecast?"预计用料":row.firstPiece!=null?"桶内取用":"暂缓外送",row.held,ChatFormatting.AQUA);
        var works=new ArrayList<Component>();
        for(var job:row.work)works.add(Component.literal(job.method()+" → ").append(label(job.product()))
            .append(" ×"+job.amount()+(job.extra()>0?"，余 "+job.extra():"")));
        tip(line,forecast?"拆包后可做":"可加工",works,ChatFormatting.GREEN);
        quantities(line,"还缺",row.missing,ChatFormatting.YELLOW);
        var notes=new ArrayList<>(row.notes);
        if(!row.replaces.isEmpty()){
            quantities(line,"或补原料",row.alternative,ChatFormatting.AQUA);
            quantities(line,"可替代的缺货",row.replaces,ChatFormatting.AQUA);
            notes.add("原料方案与对应缺货二选一，别重复补。");
        }
        tip(line,"依据",notes.stream().map(t->(Component)Component.literal(t)).toList(),ChatFormatting.GRAY);
        p.sendSystemMessage(line);
    }
    static void show(ServerPlayer p,ChestMenu menu,String name,StationTrip selected,DepotInventory audit,List<RefillPlan.Cell> snapshot){
        if(!StationSurvey.enabled())return;
        try{
            var plan=StationSurvey.inspect(p,menu,name,selected);
            var goods=DepotInventory.all(loaded);
            var top=plan.topUp(goods,snapshot,loaded.depot().capacity());
            var header=next(plan.rows,false,0,top.delivered());
            quantities(header,"可手补",top.moved(),ChatFormatting.AQUA);
            if(Job.TRIP.covers(name) && TripCrew.enabled())header.append(action("换行程","depot routes"));
            p.sendSystemMessage(header);
            warn(p,plan,audit,snapshot);
            for(var row:plan.rows)detail(p,row,Component.literal(row.title),false);
            p.sendSystemMessage(Component.literal("只算桶内散货，悬停看明细。预留不锁货，机器照常抽取。")
                .append(action("复查",selected.mode()==null?"depot check":"depot check "+selected.key())));
        }catch(RuntimeException|LinkageError failed){
            com.mojang.logging.LogUtils.getLogger().debug("Station requirements unavailable",failed);
            fail(p,"本次无法核对生产需求。盘点未移动物品，请查配方或行程。");
        }
    }
}
