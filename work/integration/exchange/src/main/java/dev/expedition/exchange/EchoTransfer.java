package dev.expedition.exchange;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** One short ticket per consenting traveller. No waits, futures joined on the server thread or platform edits. */
final class EchoTransfer implements AutoCloseable {
    static final int CAP=4, TIMEOUT=300;
    private static final TicketType<UUID> TICKET=TicketType.create("expedition_echo",UUID::compareTo,TIMEOUT+40);
    final ServerPlayer player;
    final ServerLevel from,to;
    final BlockPos feet;
    final EchoThread back;
    final List<ChunkPos> cells;
    private int i,age;
    private ChunkPos held;
    EchoTransfer(ServerPlayer p,ServerLevel dest,EchoThread back){
        player=p;from=p.serverLevel();to=dest;feet=p.blockPosition();this.back=back;
        cells=back==null?EchoSite.destinations(dest.getSeed(),feet):List.of(new ChunkPos(back.island()));
    }
    @Override public void close(){
        if(held!=null){
            to.getChunkSource().removeRegionTicket(TICKET,held,2,player.getUUID());
            held=null;
        }
    }
    enum Result { WAIT, STOP, DELAYED, UNSAFE, BLOCKED, ARRIVED, RETURNED, FINISHED, DIVERTED }
    static boolean steady(ServerPlayer p){
        return LightCourt.survival(p) && p.onGround() && !p.isVehicle() && !p.isFallFlying() && !p.isInWaterOrBubble()
            && !p.isInLava() && !p.isOnFire() && p.hurtTime==0 && !p.isChangingDimension()
            && !p.hasDisconnected() && p.containerMenu==p.inventoryMenu && !LimboTrial.member(p) && !LimboField.occupied(p) && !AfterglowHunt.targets(p);
    }
    static boolean empty(ServerPlayer p){return p.getMainHandItem().isEmpty() && p.getOffhandItem().isEmpty();}
    static boolean held(ServerPlayer p){return p.getOffhandItem().is(EchoRelic.ITEM.get()) && p.getOffhandItem().getCount()==1;}
    boolean ready(){
        var p=player;
        if(p.serverLevel()!=from || !steady(p) || !feet.equals(p.blockPosition()) || !p.isShiftKeyDown()
                || !p.server.isSameThread() || p.server.getLevel(to.dimension())!=to)return false;
        if(back==null)return from.dimension()==Level.END && to.dimension().equals(LimboField.DIM)
            && LimboField.shore() && held(p) && WorldEvents.get(p.server).has(WorldChapter.Mark.END)
            && !p.getPersistentData().contains(EchoThread.TRIP) && EchoSite.pad(feet,pos->EchoSite.ground(from,pos,false));
        return from.dimension().equals(LimboField.DIM) && to.dimension()==Level.END && empty(p)
            && back.equals(EchoThread.read(p.getPersistentData(),p.getUUID()))
            && EchoWalk.near(back.shore(),p.getX(),p.getY(),p.getZ(),4);
    }
    Result step(){
        if(!ready())return Result.STOP;
        if(i>=cells.size())return Result.UNSAFE;
        if(++age>TIMEOUT)return Result.DELAYED;
        if(age%40==0)LightCourt.hint(player,"门后的脚步还在靠近 · 保持潜行，起身取消");
        if(held==null){
            var next=cells.get(i);
            if(!to.getWorldBorder().isWithinBounds(next)){i++;return Result.WAIT;}
            to.getChunkSource().addRegionTicket(TICKET,next,2,player.getUUID());
            held=next;
            return Result.WAIT;
        }
        if(to.getChunkSource().getChunkNow(held.x,held.z)==null || !to.areEntitiesLoaded(held.toLong())
                || !to.isPositionEntityTicking(held.getMiddleBlockPosition(64)))return Result.WAIT;
        BlockPos dst=back==null?EchoSite.landing(to,held):EchoSite.home(back.island(),at->EchoSite.free(to,at,false));
        if(dst==null){close();i++;return i>=cells.size()?Result.UNSAFE:Result.WAIT;}
        if(!ready() || !EchoSite.free(to,dst,back==null))return Result.STOP;
        var root=player.getPersistentData();
        var trip=back==null?new EchoThread(player.getUUID(),feet,dst):back;
        // Write the return point before transfer. Undo just this record if Forge vetoes the move.
        if(back==null && !trip.store(root))return Result.STOP;
        try{
            player.teleportTo(to,dst.getX()+.5,dst.getY(),dst.getZ()+.5,player.getYRot(),player.getXRot());
        }finally{
            if(back==null && player.serverLevel()!=to)trip.release(root);
        }
        if(player.serverLevel()==from)return Result.BLOCKED;
        boolean landed=player.serverLevel()==to && player.blockPosition().equals(dst) && LightCourt.survival(player);
        if(back!=null && !trip.release(root))return Result.DIVERTED;
        if(!landed)return Result.DIVERTED;
        player.setDeltaMovement(Vec3.ZERO);
        player.hurtMarked=true;
        player.fallDistance=0;
        if(back==null)return Result.ARRIVED;
        var book=Exchange.ledger(player);
        if(EchoThread.finish(book,LimboTrial.pastVictory(player))){
            root.put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG,book);
            return Result.FINISHED;
        }
        return Result.RETURNED;
    }
}
