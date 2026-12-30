package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.energy.AveragingEnergyStorage;
import blusunrize.immersiveengineering.api.multiblocks.blocks.logic.IMultiblockBE;
import blusunrize.immersiveengineering.api.utils.SafeChunkUtils;
import blusunrize.immersiveengineering.api.wires.GlobalWireNetwork;
import blusunrize.immersiveengineering.api.wires.LocalWireNetwork;
import blusunrize.immersiveengineering.api.wires.localhandlers.EnergyTransferHandler;
import blusunrize.immersiveengineering.common.blocks.metal.EnergyConnectorBlockEntity;
import blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity;
import blusunrize.immersiveengineering.common.blocks.multiblocks.process.ProcessContext;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.*;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidTank;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;
import static dev.expedition.exchange.Exchange.action;
import static net.minecraft.commands.Commands.*;

/** Opt-in, short, server-thread only. No polling of capabilities, menus, recipes or unloaded chunks. */
public final class PlantMeter {
    private PlantMeter(){}
    private static final Map<UUID,Window> windows=new HashMap<>();
    private static final PlantSample.Index index=new PlantSample.Index();
    private static volatile Thread measuring;

    static List<PlantSample> observers(Object state){
        return measuring==Thread.currentThread()?index.lookup(state):List.of();
    }
    static void starved(Object state){
        if(measuring==Thread.currentThread())for(var m:index.lookup(state))m.dry++;
    }
    static void sent(Object state,int capacity,int left){
        if(measuring==Thread.currentThread() && left>=0 && left<=capacity)
            for(var m:index.lookup(state))m.deliver(capacity,left);
    }
    static void debit(Object state,int amount){
        if(measuring==Thread.currentThread())for(var m:index.lookup(state))m.charge(amount);
    }
    public static int draw(AveragingEnergyStorage storage,int amount,boolean simulate,Object state){
        int paid=storage.extractEnergy(amount,simulate);
        if(!simulate && measuring==Thread.currentThread())for(var m:index.lookup(state))m.draw(paid);
        return paid;
    }
    public static void finish(Object state){
        if(measuring==Thread.currentThread())for(var m:index.lookup(state))m.finish();
    }
    public static int fill(IFluidTank tank,FluidStack out,FluidAction action,Object state){
        int filled=tank.fill(out,action);
        if(action.execute() && measuring==Thread.currentThread())for(var m:index.lookup(state))m.fill(filled);
        return filled;
    }

    public static FluidStack drain(IFluidTank tank,int amount,FluidAction action,Object state){
        FluidStack taken=tank.drain(amount,action);
        if(action.execute() && measuring==Thread.currentThread() && state instanceof RefineryLogic.State refinery){
            for(var m:index.lookup(state)){
                var tanks=refinery.getInternalTanks();
                if(tank==tanks[0])m.inputA+=taken.getAmount();
                if(tank==tanks[1])m.inputB+=taken.getAmount();
            }
        }
        return taken;
    }
    private static int stored(Object s){
        if(s instanceof PumpGauge pump)return pump.exchange$pumpFE();
        return s instanceof ProcessContext<?> ctx?ctx.getEnergy().getEnergyStored():0;
    }
    private static int paid(Object s){
        return s instanceof DieselClock clock?Math.max(0,clock.exchange$countdown()-1):0;
    }
    private record Start(int volume,int fe,int paid){}
    private static String name(Object s){
        if(s instanceof PumpGauge)return "流体泵";
        if(s instanceof EnergyTransferHandler)return "本地电网";
        if(s instanceof SqueezerLogic.State)return "榨油机";
        if(s instanceof FermenterLogic.State)return "发酵机";
        if(s instanceof RefineryLogic.State)return "精炼厂";
        if(s instanceof DieselGeneratorLogic.State)return "柴油发电机";
        if(s instanceof MetalPressLogic.State)return "金属冲压机";
        if(s instanceof ArcFurnaceLogic.State)return "电弧炉";
        if(s instanceof CrusherLogic.State)return "粉碎机";
        return null;
    }
    private static int output(Object s){
        if(s instanceof PumpGauge pump)return pump.exchange$pumpTank().getFluidAmount();
        if(s instanceof SqueezerLogic.State a)return a.getTank().getFluidAmount();
        if(s instanceof FermenterLogic.State a)return a.getTank().getFluidAmount();
        if(s instanceof RefineryLogic.State a)return a.getInternalTanks()[2].getFluidAmount();
        if(s instanceof DieselGeneratorLogic.State a)return a.tank.getFluidAmount();
        return -1;
    }
    private static IFluidTank outlet(Object s){
        if(s instanceof SqueezerLogic.State a)return a.getTank();
        if(s instanceof FermenterLogic.State a)return a.getTank();
        if(s instanceof RefineryLogic.State a)return a.getInternalTanks()[2];
        return null;
    }
    private record Point(BlockEntity part,Object state,PlantSample sample,IFluidTank outlet,LocalWireNetwork network,int version){
        Point copy(){return new Point(part,state,new PlantSample(),outlet,network,version);}
        boolean valid(ServerPlayer p){
            return part.getLevel()==p.level() && !part.isRemoved() && part.getBlockPos().closerToCenterThan(p.position(),96)
                && SafeChunkUtils.getSafeBE(p.level(),part.getBlockPos())==part
                && (state instanceof PumpGauge?part==state && !((FluidPumpBlockEntity)part).isDummy():network==null?
                    ((IMultiblockBE<?>)part).getHelper().getState()==state && outlet==PlantMeter.outlet(state):
                    network.isValid() && network.getVersion()==version && network.getConnector(part.getBlockPos())==part
                    && network.getHandler(EnergyTransferHandler.ID,EnergyTransferHandler.class)==state);
        }
    }
    private static final class Window {
        final List<Point> points=new ArrayList<>();
        final Map<Point,Start> initial=new IdentityHashMap<>();
        final WorkshopPair pair=new WorkshopPair();
        int limit,elapsed,waiting;
        Window(){}
        Window(List<Point> shared){
            for(var a:shared)points.add(a.copy());
            limit=600;
        }
        long startTime;
        void detach(){
            for(var a:points){
                index.remove(a.state,a.sample);
                if(a.outlet!=null)index.remove(a.outlet,a.sample);
                if(a.sample.grid!=null)
                    for(var port:a.sample.grid.ports.keySet())index.remove(port,a.sample);
            }
        }
        boolean step(ServerPlayer p){
            for(var a:points)if(!a.valid(p))return false;
            if(limit==0){pair.step();return ++waiting<=2400;}
            // Attach only at END. Never count a partial first or last tick.
            if(initial.isEmpty()){
                for(var a:points){
                    initial.put(a,new Start(output(a.state),stored(a.state),paid(a.state)));
                    if(a.state instanceof PumpGauge)a.sample.pump=new PumpLedger();
                    index.add(a.state,a.sample);
                    if(a.outlet!=null)index.add(a.outlet,a.sample);
                    if(a.network!=null)GridLinks.bind(a.sample,a.network,index,p);
                }
                startTime=System.nanoTime();
                measuring=Thread.currentThread();
            }else{
                for(var a:points)a.sample.closeTick();
                elapsed++;
            }
            return true;
        }
        void report(ServerPlayer p){
            long consumed=0,delivered=0,delta=0;
            long nanos=Math.max(1,System.nanoTime()-startTime);
            say(p,String.format(Locale.ROOT,"实测 %d 刻，用时 %.2f 秒，平均 %.1f 刻/秒。实际用时含单人暂停。",elapsed,
                nanos/1e9,PlantSample.rate(elapsed,nanos)));
            for(var a:points){
                var m=a.sample;
                var f=m.flow;
                String id=name(a.state)+" @"+a.part.getBlockPos().toShortString();
                if(a.network!=null){
                    say(p,id+(f.reliable()?" · 源端扣 "+f.wireTaken+"，全网接头实收 "+f.wireReceived+
                        "，传输及取整损失 "+f.loss()+"，接头拒收 "+f.rejected()+" FE。":
                        " · 非标准接头、源端短扣或流量不一致，无法可靠拆分线损。"));
                    if(f.reliable())GridLinks.report(p,a.network,a.part,m,elapsed,line->say(p,line));
                    continue;
                }
                String label=id+" · 有功 "+m.busy+" 刻";
                label+="，最长空闲 "+m.longestGap+" 刻，恢复 "+m.restarts+" 次";
                var start=initial.get(a);
                int before=start.volume;
                String tank=before<0?"":"，罐 "+before+" → "+output(a.state)+" mB";
                if(a.state instanceof PumpGauge){
                    var pump=m.pump;
                    int now=output(a.state),change=stored(a.state)-start.fe;
                    delta+=change;
                    consumed+=m.used;
                    boolean ok=pump.balanced(before,now) && pump.spent()==m.used;
                    say(p,id+tank+"。抽取环境 "+pump.world+"，罐内送出 "+pump.fromTank+
                        "，接口进 / 出 "+pump.entered+" / "+pump.extracted+" mB。");
                    say(p,"相邻容器实抽 "+pump.taken+"，直送回执 "+pump.forwarded+" mB。主动出液 "+
                        pump.flowTicks+" 刻，停送 "+pump.fullStops+" 次，最长 "+pump.peakPause+
                        " 刻。拒收 / 部分接收 "+pump.refused+" / "+pump.partial+" 次。");
                    say(p,"取液 / 出口加压 / 外部加压实扣 "+pump.worldCost+" / "+pump.pressureCost+
                        " / "+pump.serviceCost+" FE，机内存电变化 "+change+" FE。扣电但未主动送出 "+pump.paidIdle+
                        " 刻，短扣 "+pump.shortPower+" 次。");
                    if(!ok)say(p,"库存净差 "+pump.residual(before,now)+" mB，直送差 "+(pump.taken-pump.forwarded)+
                        " mB，异常回执 "+pump.mismatch+" 次，省略单位成本。");
                    else if(pump.sent()>0)say(p,String.format(Locale.ROOT,
                        "本段总扣 %d FE，主动送出 %d mB，折合 %.2f FE/桶。含库存变化及外部加压。",pump.spent(),pump.sent(),
                        1000.0*pump.spent()/pump.sent()));
                    else say(p,"本段实扣 "+pump.spent()+" FE，未主动送出，无法折算。");
                    continue;
                }
                if(a.state instanceof DieselGeneratorLogic.State){
                    int gap=m.clockDifference(start.paid,paid(a.state));
                    say(p,label+"，耗油 "+m.burned+" mB，送出 "+m.sent+" FE，弃电 "+m.spill
                        +" FE，缺油或无效 "+m.dry+" 刻，拒收 "+m.blocked+" 刻，预付 "+start.paid+" → "+paid(a.state)+" 刻"+tank+
                        (gap==0?"，预付相符":"，预付差 "+gap+" 刻，请复核。"));
                }else{
                    int change=stored(a.state)-start.fe;
                    delta+=change;
                    String inputs=a.state instanceof RefineryLogic.State?"，两槽实扣 "+m.inputA+" / "+m.inputB+" mB":"";
                    say(p,label+"，完工 "+m.batches+" 批（"+
                        String.format(Locale.ROOT,"%.2f",PlantSample.rate(m.batches,nanos))+" 批/秒），耗 "+m.used+" FE，机内存电变化 "+change+" FE"+inputs
                        +(before<0?"":"，入罐 "+m.filledMb+" mB（"+String.format(Locale.ROOT,"%.2f",PlantSample.rate(m.filledMb,nanos))+" mB/秒）")+tank);
                }
                if(a.state instanceof ProcessContext<?>){
                    say(p,"工序推进 "+f.jobs+" 次，共 "+f.advanced+" 步，单刻最多 "+f.peak+" 道工序，重叠 "+f.parallelTicks+
                        " 刻，加速 "+f.accelerated+" 次。缺电 / 物品满 / 液体满 "+f.starvedTicks+" / "+f.itemTicks+" / "+f.tankTicks+" 刻。");
                    if(a.outlet!=null){
                        long other=f.otherFluid(before,m.filledMb,output(a.state));
                        say(p,"装入容器 "+f.bottled+" mB，管口累计尝试 "+f.offered+"，回执 "+f.accepted+"，源罐实扣 "+f.removed+
                            " mB。无接口 "+f.noOutlet+"，全拒 "+f.refused+"，部分接收 "+f.partial+
                            " 次，最长连续受阻 "+f.peakBlock+" 次，恢复 "+f.pipeRecoveries+" 次。");
                        if(f.pulls!=0 || f.emptyPulls!=0 || f.injected!=0)
                            say(p,"下游主动抽走 "+f.pulled+" mB，成功 "+f.pulls+" 次（部分 "+f.partialPulls+"），空取 "+
                                f.emptyPulls+" 次。接口外注 "+f.injected+" mB。");
                        if(f.invalid!=0 || f.outletMismatch!=0 || f.invalidPorts!=0 || other!=0)
                            say(p,"异常回执 "+f.invalid+" 次，管口扣量不符 "+f.outletMismatch+" 次，接口异常 "+f.invalidPorts+
                                " 次。未归属净取 "+other+" mB，负值为净注入，不直接算损耗。");
                    }
                    if(f.noYieldTicks>0)say(p,"有 "+f.noYieldTicks+" 刻因回收无产物或空炉六槽也放不下而未排入，原料保留。");
                    if(f.mainSent+f.slagSent+f.itemRejected>0)
                        say(p,"全炉主动送出成品 "+f.mainSent+"，矿渣 "+f.slagSent+" 件，未送出 "+f.itemRejected+" 次。含原库存，外部抽取另计。");
                    if(f.recycled>0 || f.changedInput>0){
                        say(p,"动态回收 "+f.recycled+" 批，实扣 "+f.input+" 件，收支不符 "+f.discrepancies+
                            " 批。全炉原料或产出失效取消 "+f.changedInput+" 批。");
                        var text=Component.literal("实入炉内输出槽");
                        f.recovered.forEach((key,count)->{
                            var keyId=net.minecraft.resources.ResourceLocation.tryParse(key);
                            var item=keyId==null?null:net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(keyId);
                            text.append(" ").append(item==null?Component.literal(key):item.getDescription()).append(" ×"+count);
                        });
                        if(!f.recovered.isEmpty())p.sendSystemMessage(text);
                    }
                }
                consumed+=m.used;
                delivered+=m.sent;
            }
            if(points.stream().anyMatch(a->a.network==null))say(p,"所选机组送出 "+delivered+"，机组与泵耗电 "+consumed+"，机内存电变化 "+delta+
                "，扣除两项后差额 "+(delivered-consumed-delta)+" FE。电网含其他支路，不自动冲抵。另核外网和蓄电器。");
        }
    }
    static void tick(MinecraftServer server){
        if(windows.isEmpty())return;
        var it=windows.entrySet().iterator();
        while(it.hasNext()){
            var entry=it.next();
            var p=server.getPlayerList().getPlayer(entry.getKey());
            var w=entry.getValue();
            if(p!=null){
                try{
                    if(w.step(p)){
                        if(w.limit==0 || w.elapsed<w.limit)continue;
                        w.report(p);
                    }else say(p,"选点超时、离场或设备已变更，本次不出具读数。");
                }catch(RuntimeException stale){say(p,"设备已失效，本次读数作废。");}
            }
            w.detach();
            it.remove();
        }
        if(windows.isEmpty())measuring=null;
    }
    static void logout(ServerPlayer p){
        var w=windows.remove(p.getUUID());
        if(w!=null)w.detach();
        for(var other:windows.values())if(other.pair.accepts(p))other.pair.reset();
        if(windows.isEmpty())measuring=null;
    }
    static void stop(){measuring=null;index.clear();windows.clear();}
    private static void say(ServerPlayer p,String text){p.sendSystemMessage(Component.literal(text));}
    private static int watch(ServerPlayer p){
        var hit=p.pick(5,1,false);
        if(hit.getType()!=HitResult.Type.BLOCK || !(hit instanceof BlockHitResult b))
            return Exchange.fail(p,"请对准五格内已组装的设备。");
        var part=SafeChunkUtils.getSafeBE(p.level(),b.getBlockPos());
        Object state;
        LocalWireNetwork network=null;
        try{
            if(part instanceof FluidPumpBlockEntity pump){
                if(pump.isDummy())return Exchange.fail(p,"请对准流体泵的下半部选点。");
                if(!(part instanceof PumpGauge))return Exchange.fail(p,"此泵缺少计量接口。");
                state=part;
            }else if(part instanceof EnergyConnectorBlockEntity){
                network=GlobalWireNetwork.getNetwork(p.level()).getNullableLocalNet(part.getBlockPos());
                if(network==null || !network.isValid() || network.getConnector(part.getBlockPos())!=part)
                    return Exchange.fail(p,"请选已接入导线的电网接头。");
                state=network.getHandler(EnergyTransferHandler.ID,EnergyTransferHandler.class);
            }else state=part instanceof IMultiblockBE<?> member?member.getHelper().getState():null;
        }
        catch(RuntimeException stale){return Exchange.fail(p,"机组尚未加载，请稍后重试。");}
        if(name(state)==null)return Exchange.fail(p,"可选榨油、发酵、精炼、柴油发电、冲压、电弧炉、粉碎机、流体泵下半部或已接线的接头。");
        var w=windows.computeIfAbsent(p.getUUID(),id->new Window());
        if(w.limit!=0 || w.points.size()>=WorkshopPair.MAX)return Exchange.fail(p,"正在计量或已选满八台。可先清除选点。");
        for(var a:w.points)if(a.state==state)return Exchange.fail(p,"这台设备或该电网已选。");
        w.points.add(new Point(part,state,new PlantSample(),outlet(state),network,network==null?0:network.getVersion()));
        w.waiting=0;
        w.pair.reset();
        p.sendSystemMessage(Component.literal("已选 "+name(state)+"，共 "+w.points.size()+" 台。两分钟内可继续选点。")
            .append(action("继续选","plants watch")).append(action("测 30 秒","plants start")).append(action("清除","plants clear")));
        return w.points.size();
    }
    private static int start(ServerPlayer p,int seconds){
        var w=windows.get(p.getUUID());
        if(w==null || w.points.isEmpty())return Exchange.fail(p,"请先对准设备，用 /mozu plants watch 选点。");
        if(w.limit!=0)return Exchange.fail(p,"已有计量进行中，剩 "+(w.limit-w.elapsed)+" 刻。");
        w.pair.reset();
        w.limit=20*seconds;
        say(p,"下一完整刻起测，"+w.limit+" 刻后自动报告。请留在机组 96 格内。");
        return 1;
    }
    private static int clear(ServerPlayer p){
        var w=windows.remove(p.getUUID());
        if(w!=null)w.detach();
        if(windows.isEmpty())measuring=null;
        say(p,"已取消本人的计量与选点。");
        return 1;
    }
    private static int status(ServerPlayer p){
        var w=windows.get(p.getUUID());
        if(w==null)return Exchange.fail(p,"尚未选点。用 /mozu plants watch 选设备。");
        say(p,"已选 "+w.points.size()+" 处，"+(w.limit>0?
            "已测 "+w.elapsed+" / "+w.limit+" 刻。":w.pair.left()>0?
            "等队友确认，剩 "+((w.pair.left()+19)/20)+" 秒。":"待测。用 /mozu plants pair 队友名 双方确认合测。"));
        return w.points.size();
    }
    private static int pair(ServerPlayer p,String name){
        var other=p.server.getPlayerList().getPlayerByName(name);
        if(other==null || other==p || other.level()!=p.level() || p.distanceToSqr(other)>32*32
                || other instanceof net.minecraftforge.common.util.FakePlayer || p instanceof net.minecraftforge.common.util.FakePlayer)
            return Exchange.fail(p,"请指定同一维度 32 格内的一位队友。");
        var mine=windows.get(p.getUUID());
        var theirs=windows.get(other.getUUID());
        if(mine!=null && mine.limit!=0)return Exchange.fail(p,"本人正在计量，无法加入。");
        if(theirs==null || theirs.limit!=0 || !theirs.pair.accepts(p)){
            if(mine==null)return Exchange.fail(p,"先选设备，或请队友先指定你合测。");
            mine.pair.invite(other);
            mine.waiting=0;
            say(p,"已保留 60 秒。请让队友输入 /mozu plants pair "+p.getGameProfile().getName()+
                "。确认后合并选点，同测 30 秒。加选、单独开测或清除将取消邀请。");
            return 1;
        }
        List<Point> own=mine==null?List.of():mine.points;
        var merged=WorkshopPair.combine(theirs.points,own,Point::state);
        if(merged.isEmpty())return Exchange.fail(p,"合并后超过八处，请先减少选点。");
        try{
            for(var list:List.of(theirs.points,own))for(var point:list)
                if(!point.valid(p) || !point.valid(other))
                    return Exchange.fail(p,"请确认全部选点仍有效，且两人都在各选点 96 格内。");
        }catch(RuntimeException stale){return Exchange.fail(p,"合测设备已变更，请重新选点。");}
        // Only unstarted windows are replaced. Each peer receives entirely separate counters.
        windows.put(other.getUUID(),new Window(merged));
        windows.put(p.getUUID(),new Window(merged));
        for(var player:List.of(other,p))
            say(player,"合测 "+merged.size()+" 处，下一完整刻起同步测 30 秒。取消或离场只影响本人。");
        return 1;
    }
    private static int stock(ServerPlayer p,String mode,int page){
        var data=p.getPersistentData();
        if(mode.equals("clear")){
            data.remove(StockBook.KEY);
            say(p,"已删除本人的停机盘点，选点与机组不变。");
            return 1;
        }
        var w=windows.get(p.getUUID());
        if(w==null || w.points.isEmpty())return Exchange.fail(p,"请先用 /mozu plants watch 选点，复核时对准原方块。");
        if(w.limit!=0)return Exchange.fail(p,"请等当前计量结束后重新选点，避免把运行中的变化当成停机差额。");
        try{
            var now=new StockBook();
            for(var a:w.points){
                if(!a.valid(p))return Exchange.fail(p,"设备已变更或离场，保留原盘点。");
                String site=p.level().dimension().location()+" "+name(a.state)+" @"+a.part.getBlockPos().toShortString();
                now.capture(site,PlantStock.capture(a.part,a.state,stored(a.state),paid(a.state)));
            }
            if(mode.equals("save")){
                data.put(StockBook.KEY,now.write());
                say(p,"已保存本人 "+now.size()+" 处盘点，替换旧记录。复工前选回原方块，用 /mozu plants stock compare 核对。");
                return 1;
            }
            if(!data.contains(StockBook.KEY))return Exchange.fail(p,"尚未保存盘点。用 /mozu plants stock save 保存个人基准。");
            var before=StockBook.read(data.getCompound(StockBook.KEY));
            if(!before.matches(now))return Exchange.fail(p,"维度、设备类型、点位或数量不同。选回原方块再比较，原记录保留。");
            var diff=before.compare(now);
            int pages=Math.max(1,(diff.size()+5)/6);
            if(page>pages)return Exchange.fail(p,"共 "+pages+" 页，请重新指定页码。");
            say(p,"个人盘点 "+now.size()+" 处，"+diff.size()+" 项变化，第 "+page+" / "+pages+" 页。仅比较数量、磨损、液位、储电和工序。");
            for(int i=(page-1)*6;i<Math.min(page*6,diff.size());i++)say(p,diff.get(i).describe());
            if(page<pages)p.sendSystemMessage(action("下一页","plants stock compare "+(page+1)));
            say(p,"仅为两次读数之差，含装卸和外部存取。接头只查选中端，未核对自定义数据或设备是否被原位替换。");
            return 1;
        }catch(LinkageError|RuntimeException changed){
            return Exchange.fail(p,"设备或盘点数据无法核对，已保留原记录。");
        }
    }
    static void commands(LiteralArgumentBuilder<CommandSourceStack> root){
        root.then(literal("stock")
            .then(literal("save").executes(c->stock(c.getSource().getPlayerOrException(),"save",1)))
            .then(literal("clear").executes(c->stock(c.getSource().getPlayerOrException(),"clear",1)))
            .then(literal("compare").executes(c->stock(c.getSource().getPlayerOrException(),"compare",1))
                .then(argument("page",IntegerArgumentType.integer(1,512)).executes(c->
                    stock(c.getSource().getPlayerOrException(),"compare",IntegerArgumentType.getInteger(c,"page"))))));
        root.then(literal("status").executes(c->status(c.getSource().getPlayerOrException())));
        root.then(literal("pair").then(argument("peer",StringArgumentType.word()).executes(c->
            pair(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"peer")))));
        root.then(literal("watch").executes(c->watch(c.getSource().getPlayerOrException())));
        root.then(literal("clear").executes(c->clear(c.getSource().getPlayerOrException())));
        root.then(literal("start").executes(c->start(c.getSource().getPlayerOrException(),30))
            .then(argument("seconds",IntegerArgumentType.integer(5,300)).executes(c->
                start(c.getSource().getPlayerOrException(),IntegerArgumentType.getInteger(c,"seconds")))));
    }
}
