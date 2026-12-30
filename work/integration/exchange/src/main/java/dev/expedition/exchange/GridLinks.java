package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.wires.Connection;
import blusunrize.immersiveengineering.api.wires.ConnectionPoint;
import blusunrize.immersiveengineering.api.wires.LocalWireNetwork;
import blusunrize.immersiveengineering.api.wires.localhandlers.EnergyTransferHandler.EnergyConnector;
import blusunrize.immersiveengineering.common.blocks.metal.EnergyConnectorBlockEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Snapshot loaded, nearby terminals once. The network still has aggregate metering on larger grids. */
final class GridLinks {
    private GridLinks(){}
    static void bind(PlantSample sample,LocalWireNetwork network,PlantSample.Index index,ServerPlayer player){
        GridLoad g=sample.grid=new GridLoad();
        var positions=network.getConnectors();
        if(positions.size()>GridLoad.MAX_PORTS){g.incomplete=true;return;}
        for(var pos:positions){
            var part=network.getConnector(pos);
            if(part instanceof EnergyConnector && part.getClass()!=EnergyConnectorBlockEntity.class){
                g.incomplete=true;
                return;
            }
            if(!(part instanceof EnergyConnectorBlockEntity port))continue;
            if(!port.isSink(new ConnectionPoint(pos,0)))continue;
            if(!near(port,player)){g.incomplete=true;return;}
            if(!g.attach(port,port.getRequestedEnergy(),port.getAvailableEnergy()))return;
        }
        if(g.ports.isEmpty()){g.incomplete=true;return;}
        for(var port:g.ports.keySet())index.add(port,sample);
    }
    private static boolean near(BlockEntity port,ServerPlayer player){
        return !port.isRemoved() && port.getLevel()==player.level()
            && port.getBlockPos().closerToCenterThan(player.position(),96);
    }
    static void report(ServerPlayer player,LocalWireNetwork net,Object selected,PlantSample sample,
                       int ticks,Consumer<String> say){
        var g=sample.grid;
        var f=sample.flow;
        boolean valid=g.consistent(f);
        var active=new ArrayList<BlockEntity>();
        if(valid)for(var entry:g.ports.entrySet()){
            var port=(EnergyConnectorBlockEntity)entry.getKey();
            var reading=entry.getValue();
            BlockEntity entity=port;
            if(!near(port,player) || net.getConnector(entity.getBlockPos())!=port
                    || !reading.pendingMatches(port.getAvailableEnergy()) || !reading.balanced(port.getRequestedEnergy())){
                valid=false;
                break;
            }
            if(reading.deposited>0 || reading.ready>0 || reading.received()>0 || reading.sent>0 || reading.output()>0)active.add(port);
        }
        if(!valid){
            say.accept("端点过多、离场、非标准接头或缓冲未对平，省略分支明细。");
            return;
        }
        long out=g.pushed+g.pulled;
        say.accept("电源向接头实注 "+g.deposited+" FE，待发变化 "+(g.deposited-f.wireTaken)+
            " FE。拒收 / 部分接纳 "+g.blockedInputs+" / "+g.partialInputs+" 次。");
        say.accept("供电接头自收 "+g.local+"，跨接头实收 "+g.remote+" FE。接头主动送出 "+g.pushed+
            "，下游抽走 "+g.pulled+"，接收缓冲变化 "+(f.wireReceived-out)+" FE。");
        say.accept(String.format(Locale.ROOT,"下游取电 %d / %d 刻，最长连续 %d 刻，中断 %d 次。平均 %.2f，峰值 %d FE/刻。",
            g.loaded,ticks,g.longest,g.interruptions,(double)out/ticks,g.peak));
        var traffic=g.traffic;
        if(traffic.multiple>0)say.accept("多源同时有电 "+traffic.multiple+" 刻，其中多个电源实际供网 "+traffic.parallel+
            " 刻。待发含下游已满，不累计当作缺电。");
        if(traffic.truncated)say.accept("线段过多或数据异常，省略干线明细。");
        else traffic.segments.entrySet().stream().sorted(java.util.Comparator
            .<java.util.Map.Entry<Object,GridTraffic.Segment>>comparingInt(e->e.getValue().shared>0?0:1)
            .thenComparingDouble(e->-e.getValue().utilization())
            .thenComparing(e->((Connection)e.getKey()).getEndA()).thenComparing(e->((Connection)e.getKey()).getEndB()))
            .limit(3).forEach(e->{
                var wire=(Connection)e.getKey();
                var line=e.getValue();
                say.accept(String.format(Locale.ROOT,"线段 %s ↔ %s · 峰值 %.1f / %d FE/刻，路径共用 %d 刻，多源共用 %d 刻，超额 %d 刻。",
                    wire.getEndA().position().toShortString(),wire.getEndB().position().toShortString(),
                    line.peak,line.limit,line.shared,line.mixed,line.over));
            });
        active.sort(Comparator.<BlockEntity>comparingInt(port->port==selected?0:1)
            .thenComparingLong(port->-g.ports.get(port).output())
            .thenComparing(port->port.getBlockPos()));
        for(var port:active.subList(0,Math.min(4,active.size()))){
            var r=g.ports.get(port);
            if(traffic.multiple>0 && (r.ready>0 || r.multiReceipt>0))
                say.accept("端点 @"+port.getBlockPos().toShortString()+" 有电 "+r.ready+" 刻，首个有电 "+r.first+
                    " 刻，待发未扣 "+(r.ready-r.feeding)+" 刻，多源同收 "+r.multiReceipt+" 刻。");
            say.accept("接头 @"+port.getBlockPos().toShortString()+" · 实注 "+r.deposited+"，供网 "+r.sent+"，自收 "+r.local+
                "，他端送入 "+r.remote+"，供下游 "+r.output()+"，缓冲变化 "+r.change()+" FE。"+
                (r.loaded==0?"未向下游供电。":"取电 "+r.loaded+" 刻，最长连续 "+r.longest+" 刻，中断 "+
                    r.interruptions(ticks)+" 次，峰值 "+r.peak+" FE/刻。"));
        }
        if(active.size()>4)say.accept("另有 "+(active.size()-4)+" 个活动接头已计入总量。");
    }
}
