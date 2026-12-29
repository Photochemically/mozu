package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.energy.AveragingEnergyStorage;
import blusunrize.immersiveengineering.api.multiblocks.blocks.logic.IMultiblockBE;
import blusunrize.immersiveengineering.api.utils.SafeChunkUtils;
import blusunrize.immersiveengineering.common.blocks.multiblocks.process.ProcessContext;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.*;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic;
import com.mojang.brigadier.arguments.IntegerArgumentType;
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
        return s instanceof ProcessContext<?> ctx?ctx.getEnergy().getEnergyStored():0;
    }
    private static int paid(Object s){
        return s instanceof DieselClock clock?Math.max(0,clock.exchange$countdown()-1):0;
    }
    private record Start(int volume,int fe,int paid){}
    private static String name(Object s){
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
        if(s instanceof SqueezerLogic.State a)return a.getTank().getFluidAmount();
        if(s instanceof FermenterLogic.State a)return a.getTank().getFluidAmount();
        if(s instanceof RefineryLogic.State a)return a.getInternalTanks()[2].getFluidAmount();
        if(s instanceof DieselGeneratorLogic.State a)return a.tank.getFluidAmount();
        return -1;
    }
    private record Point(BlockEntity part,Object state,PlantSample sample){
        boolean valid(ServerPlayer p){
            return part.getLevel()==p.level() && !part.isRemoved() && part.getBlockPos().closerToCenterThan(p.position(),96)
                && SafeChunkUtils.getSafeBE(p.level(),part.getBlockPos())==part
                && ((IMultiblockBE<?>)part).getHelper().getState()==state;
        }
    }
    private static final class Window {
        final List<Point> points=new ArrayList<>();
        final Map<Point,Start> initial=new IdentityHashMap<>();
        int limit,elapsed,waiting;
        long startTime;
        void detach(){for(var a:points)index.remove(a.state,a.sample);}
        boolean step(ServerPlayer p){
            for(var a:points)if(!a.valid(p))return false;
            if(limit==0)return ++waiting<=2400;
            // Attach only at END. Never count a partial first or last tick.
            if(initial.isEmpty()){
                for(var a:points){
                    initial.put(a,new Start(output(a.state),stored(a.state),paid(a.state)));
                    index.add(a.state,a.sample);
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
                String label=name(a.state)+" @"+a.part.getBlockPos().toShortString()+" · 有功 "+m.busy+" 刻";
                label+="，最长空闲 "+m.longestGap+" 刻，恢复 "+m.restarts+" 次";
                var start=initial.get(a);
                int before=start.volume;
                String tank=before<0?"":"，罐 "+before+" → "+output(a.state)+" mB";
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
                consumed+=m.used;
                delivered+=m.sent;
            }
            say(p,"所选机组送出 "+delivered+"，工序耗电 "+consumed+"，机内存电变化 "+delta+
                "，扣除两项后差额 "+(delivered-consumed-delta)+" FE。外网、蓄电器和线损另核，罐量含管道进出。");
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
    static void stop(){measuring=null;index.clear();windows.clear();}
    private static void say(ServerPlayer p,String text){p.sendSystemMessage(Component.literal(text));}
    private static int watch(ServerPlayer p){
        var hit=p.pick(5,1,false);
        if(hit.getType()!=HitResult.Type.BLOCK || !(hit instanceof BlockHitResult b))
            return Exchange.fail(p,"请对准五格内已组装的设备。");
        var part=SafeChunkUtils.getSafeBE(p.level(),b.getBlockPos());
        Object state;
        try{state=part instanceof IMultiblockBE<?> member?member.getHelper().getState():null;}
        catch(RuntimeException stale){return Exchange.fail(p,"机组尚未加载，请稍后重试。");}
        if(name(state)==null)return Exchange.fail(p,"可选榨油、发酵、精炼、柴油发电、冲压、电弧炉或粉碎机。");
        var w=windows.computeIfAbsent(p.getUUID(),id->new Window());
        if(w.limit!=0 || w.points.size()>=8)return Exchange.fail(p,"正在计量或已选满八台。可先清除选点。");
        for(var a:w.points)if(a.state==state)return Exchange.fail(p,"这台设备已选。");
        w.points.add(new Point(part,state,new PlantSample()));
        w.waiting=0;
        p.sendSystemMessage(Component.literal("已选 "+name(state)+"，共 "+w.points.size()+" 台。两分钟内可继续选点。")
            .append(action("继续选","plants watch")).append(action("测 30 秒","plants start")).append(action("清除","plants clear")));
        return w.points.size();
    }
    private static int start(ServerPlayer p,int seconds){
        var w=windows.get(p.getUUID());
        if(w==null || w.points.isEmpty())return Exchange.fail(p,"请先对准设备，用 /mozu plants watch 选点。");
        if(w.limit!=0)return Exchange.fail(p,"已有计量进行中，剩 "+(w.limit-w.elapsed)+" 刻。");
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
    static void commands(LiteralArgumentBuilder<CommandSourceStack> root){
        root.then(literal("watch").executes(c->watch(c.getSource().getPlayerOrException())));
        root.then(literal("clear").executes(c->clear(c.getSource().getPlayerOrException())));
        root.then(literal("start").executes(c->start(c.getSource().getPlayerOrException(),30))
            .then(argument("seconds",IntegerArgumentType.integer(5,300)).executes(c->
                start(c.getSource().getPlayerOrException(),IntegerArgumentType.getInteger(c,"seconds")))));
    }
}
