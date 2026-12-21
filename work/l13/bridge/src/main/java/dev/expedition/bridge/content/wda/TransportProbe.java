package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.items.IItemHandler;
import java.lang.ref.WeakReference;
import java.util.*;
import static dev.expedition.bridge.content.wda.ExteriorFill.*;
import static dev.expedition.bridge.content.wda.TransportEvidence.*;
import static dev.expedition.bridge.content.wda.TransportEvidence.Phase.*;

/** Read-only, explicitly armed Create transfer observer. No item or account is ever reconstructed here. */
public final class TransportProbe {
    private TransportProbe(){}
    private static final class Index {
        final Map<UUID,WeakReference<Container>> opened=new HashMap<>();
        Run run;
    }
    private static final Map<MinecraftServer,Index> INDEX=Collections.synchronizedMap(new WeakHashMap<>());
    private static final class Run {
        final String dimension,sourceKind;
        final BlockPos start;
        final UUID ticket;
        final int paid,extra;
        final WeakReference<Container> source;
        final TransportEvidence evidence;
        WeakReference<Object> manager,handler,landed;
        BlockPos local,end;
        int tick;
        Run(ExteriorLedger.Entry e,RandomizableContainerBlockEntity box,Manifest original){
            dimension=e.site.host();sourceKind=e.site.kind();start=box.getBlockPos().immutable();ticket=e.ticket;
            paid=e.paidUnits();extra=e.extraDebit();source=new WeakReference<>(box);
            evidence=new TransportEvidence(e.label(),e.site.kind(),original);
        }
    }
    static void opened(Container box,ExteriorLedger.Entry entry){
        if(box instanceof RandomizableContainerBlockEntity b && b.getLevel() instanceof ServerLevel level
                && !b.isRemoved() && !CrateAccess.dropping(b) && entry.site.kind().matches("chest|trapped|barrel")){
            var index=INDEX.computeIfAbsent(level.getServer(),s->new Index());
            index.opened.put(entry.ticket,new WeakReference<>(box));
        }
    }
    static void clear(MinecraftServer server){INDEX.remove(server);}
    private static CompoundTag tag(ItemStack stack){return stack.isEmpty()?new CompoundTag():stack.serializeNBT();}
    private static Manifest readBox(RandomizableContainerBlockEntity b){
        if(b.isRemoved() || Cargo.writing(b))throw new IllegalArgumentException("请等待原箱稳定");
        var n=b.saveWithoutMetadata();
        if(n.contains("LootTable") || n.getCompound("ForgeData").contains(ExteriorLedger.MARK))
            throw new IllegalArgumentException("未结算或重新签发的库存不能取样");
        return Manifest.read(b.getContainerSize(),i->tag(b.getItem(i)));
    }
    private static Manifest carried(Object value){
        if(!(value instanceof IItemHandler h))throw new IllegalArgumentException("Missing mounted storage");
        return Manifest.read(h.getSlots(),i->tag(h.getStackInSlot(i)));
    }
    private static boolean pending(ExteriorLedger.Entry e){
        return e.deliveries.values().stream().anyMatch(g->g.waiting() || g.state()==OpeningGrant.State.WRITING);
    }
    public static String command(ServerPlayer player,String op,BlockPos pos)throws Exception{
        var level=player.serverLevel();var server=level.getServer();
        if(!server.isSameThread() || !player.hasPermissions(4) || !player.isAlive() || player.hasDisconnected()
                || server.getPlayerList().getPlayer(player.getUUID())!=player || player instanceof net.minecraftforge.common.util.FakePlayer)
            throw new IllegalStateException("请由在线管理员本人操作");
        DevelopmentWorldGate.require(server.getWorldPath(LevelResource.ROOT));
        var index=INDEX.computeIfAbsent(server,s->new Index());
        var run=index.run;
        if(op.equals("clear")){index.run=null;return "已结束临时搬运观察，未改动库存或账本";}
        if(op.equals("track")){
            if(run!=null)throw new IllegalStateException("已有搬运对照，请先导出并 clear");
            if(!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity box))
                throw new IllegalArgumentException("请选择已加载的实体箱或木桶");
            var ledger=ExteriorFill.read(level);
            var e=ledger==null?null:ledger.get(key(box));
            if(e==null || !e.settled() || e.interrupted || e.menu==null
                    || e.menu.status()==LateEvidence.Status.OBSERVING || !kind(box).equals(e.site.kind())
                    || !e.site.host().equals(level.dimension().location().toString())
                    || index.opened.get(e.ticket)==null || index.opened.get(e.ticket).get()!=box)
                throw new IllegalStateException("必须是本次开服已签发并实际完成首开的原箱，不能用同位置的新箱");
            run=new Run(e,box,readBox(box));index.run=run;
            return "已记录原库存 "+e.label()+"，请用机械动力搬运并落地，随后执行 /expedition test transport check";
        }
        if(run==null)throw new IllegalStateException("还没有搬运对照");
        if(op.equals("check") && run.evidence.phase()==LANDED){
            if(!run.dimension.equals(level.dimension().location().toString())
                    || !level.hasChunkAt(run.start) || !level.hasChunkAt(run.end))
                throw new IllegalStateException("须在原维度，起点和落点区块均已加载");
            if(server.getTickCount()==run.tick)throw new IllegalStateException("请等落地完成");
            var account=ExteriorFill.read(level);
            var e=account==null?null:account.get("b:"+run.start.asLong());
            if(e!=null && pending(e))throw new IllegalStateException("请等待延迟发奖结束");
            if(!(level.getBlockEntity(run.end) instanceof RandomizableContainerBlockEntity box) || run.landed.get()!=box)
                run.evidence.fail(Issue.REPLACED);
            else {
                boolean same=e!=null && run.ticket.equals(e.ticket) && e.paidUnits()==run.paid && e.extraDebit()==run.extra;
                run.evidence.finish(readBox(box),!run.start.equals(run.end),
                        !(level.getBlockEntity(run.start) instanceof Container),same);
            }
        }
        return "搬运对照 "+run.evidence.report();
    }
    public static JsonObject snapshot(MinecraftServer server){
        var index=INDEX.get(server);
        return index==null || index.run==null?null:index.run.evidence.report();
    }
    private static Run active(Level level){
        if(!(level instanceof ServerLevel sl) || !sl.getServer().isSameThread())return null;
        var index=INDEX.get(sl.getServer());
        return index==null?null:index.run;
    }
    public static void mount(Level level,Object manager,BlockEntity source,BlockPos pos,BlockPos local,Map<?,?> items){
        var run=active(level);
        if(run==null || run.evidence.phase()!=TRACKED || source==null || run.source.get()!=source
                || !run.start.equals(pos) || !run.dimension.equals(level.dimension().location().toString()))return;
        try{
            var handler=items.get(local);
            run.manager=new WeakReference<>(manager);run.handler=new WeakReference<>(handler);run.local=local.immutable();
            run.evidence.record(TRACKED,carried(handler));
        }catch(RuntimeException bad){run.evidence.fail(Issue.UNSUPPORTED);}
    }
    public static void land(Level level,Object manager,BlockPos local,BlockPos pos,BlockEntity target,Map<?,?> items,boolean after){
        var run=active(level);
        if(run==null || run.evidence.phase()!=(after?UNLOADING:MOUNTED) || run.manager.get()!=manager
                || !run.local.equals(local))return;
        try{
            var handler=items.get(local);
            if(handler==null || run.handler.get()!=handler){run.evidence.fail(Issue.WRONG_CARRIER);return;}
            if(!(target instanceof RandomizableContainerBlockEntity box) || !pos.equals(box.getBlockPos())
                    || !run.dimension.equals(level.dimension().location().toString()) || box.getLevel()!=level
                    || !run.sourceKind.equals(kind(box)) || run.source.get()==box){run.evidence.fail(Issue.WRONG_DESTINATION);return;}
            if(!after){
                run.end=pos.immutable();run.landed=new WeakReference<>(target);
                run.evidence.record(MOUNTED,carried(handler));
            }else{
                if(!pos.equals(run.end) || run.landed.get()!=target){run.evidence.fail(Issue.REPLACED);return;}
                run.evidence.record(UNLOADING,readBox(box));
                run.tick=((ServerLevel)level).getServer().getTickCount();
            }
        }catch(RuntimeException bad){run.evidence.fail(Issue.UNSUPPORTED);}
    }
}
