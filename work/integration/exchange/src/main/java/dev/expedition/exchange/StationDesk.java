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
    private static Component label(String id){
        var item=ForgeGuide.sample(id);
        return item.isEmpty()?Component.literal(id):item.getHoverName();
    }
    private static void tip(MutableComponent line,String caption,List<Component> details,ChatFormatting colour){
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
    static void detail(ServerPlayer p,Row row,String title,boolean forecast){
        var line=Component.literal(title);
        quantities(line,"目标",row.targets,ChatFormatting.GOLD);
        quantities(line,forecast?"预计用料":"暂缓外送",row.held,ChatFormatting.AQUA);
        var works=new ArrayList<Component>();
        for(var job:row.work)works.add(Component.literal(job.method()+" → ").append(label(job.product()))
            .append(" ×"+job.amount()+(job.extra()>0?"，余 "+job.extra():"")));
        tip(line,forecast?"拆包后可做":"可加工",works,ChatFormatting.GREEN);
        quantities(line,"还缺",row.missing,ChatFormatting.YELLOW);
        var notes=new ArrayList<>(row.notes);
        if(!row.alternative.isEmpty()){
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
            p.sendSystemMessage(Component.literal("本站备料 · 只算桶内现货，含清单外普通原料。悬停看明细。")
                .withStyle(ChatFormatting.GOLD));
            warn(p,plan,audit,snapshot);
            for(var row:plan.rows)detail(p,row,row.title,false);
            if(top.delivered()>0){
                var line=Component.literal("若手动补入，主背包余量与空位够放 "+top.delivered()+" 件");
                quantities(line,"手动补这些",top.moved(),ChatFormatting.AQUA);
                p.sendSystemMessage(line);
            }
            if(Job.TRIP.covers(name) && TripCrew.enabled()){
                p.sendSystemMessage(choices(false).append("  ").append(choices(true)));
            }
            p.sendSystemMessage(Component.literal("预留仅供参考。机器照常抽取，燃料和设备另备。"));
        }catch(RuntimeException|LinkageError failed){
            com.mojang.logging.LogUtils.getLogger().debug("Station requirements unavailable",failed);
            fail(p,"本次无法核对生产需求。盘点未移动物品，请查配方或行程。");
        }
    }
}
