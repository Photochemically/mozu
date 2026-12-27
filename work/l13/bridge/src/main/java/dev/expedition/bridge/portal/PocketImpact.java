package dev.expedition.bridge.portal;

import com.google.gson.*;
import dev.expedition.bridge.domain.PortalRecord;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.dimdev.dimdoors.world.ModDimensions;

/** Only called at the two forced movement sites of BiC's stun, never on ordinary teleports. */
public final class PocketImpact {
    private PocketImpact() {}
    private record Sample(long tick,int victimId,String attacker,String attackerType,boolean samePocket,
                          double x,double y,double z,double minY,double maxY,
                          String support,String feet,String head,boolean onGround) {}
    private static final class Counts {
        final UUID windowId=UUID.randomUUID();
        long entityMoves,playerMoves,playerSyncs;
        Sample lastPlayer;
    }
    private static final Map<ServerLevel,Map<UUID,Counts>> history=new WeakHashMap<>();

    public static boolean prevent(Entity victim,Entity source,boolean sync) {
        if(!(victim.level() instanceof ServerLevel world)||world.dimension()!=ModDimensions.DUNGEON)return false;
        var portal=InstanceSpawnGuard.ownerAt(world,victim.blockPosition());
        if(portal==null||portal.phase()!=PortalRecord.Phase.READY)return false;
        var map=history.computeIfAbsent(world,k->new LinkedHashMap<>(16,.75f,true));
        var counts=map.computeIfAbsent(portal.id(),k->new Counts());
        if(map.size()>128)map.remove(map.keySet().iterator().next());
        if(sync)counts.playerSyncs++;
        else {
            counts.entityMoves++;
            if(victim instanceof ServerPlayer player){
                counts.playerMoves++;
                var feet=player.blockPosition();
                var box=player.getBoundingBox();
                counts.lastPlayer=new Sample(world.getGameTime(),player.getId(),source.getStringUUID(),
                        BuiltInRegistries.ENTITY_TYPE.getKey(source.getType()).toString(),
                        source.level()==world&&InstanceSpawnGuard.ownerAt(world,source.blockPosition())==portal,
                        player.getX(),player.getY(),player.getZ(),box.minY,box.maxY,
                        block(world,feet.below()),block(world,feet),block(world,BlockPos.containing(player.getEyePosition())),
                        player.onGround());
            }
        }
        return true;
    }
    private static String block(ServerLevel world,BlockPos pos) {
        var chunk=world.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk==null?"unloaded":BuiltInRegistries.BLOCK.getKey(chunk.getBlockState(pos).getBlock()).toString();
    }
    // Diagnostic only. Inspect the actual body, not just the block under its centre.
    // Do not treat stairs, plants or unloaded columns as evidence of free air.
    private record Footing(int entityId,double x,double y,double z,boolean onGround,String support,String feet,
                           String head,String body) {}
    enum Body { AIR, MIXED, UNAVAILABLE, FULL }
    static Body scan(net.minecraft.world.phys.AABB box,java.util.function.Function<BlockPos,Body> read) {
        if(box.getXsize()>4 || box.getZsize()>4 || box.getYsize()>6)return Body.UNAVAILABLE;
        var result=Body.AIR;
        for(var p:BlockPos.betweenClosed(BlockPos.containing(box.minX+1e-6,box.minY+1e-6,box.minZ+1e-6),
                BlockPos.containing(box.maxX-1e-6,box.maxY-1e-6,box.maxZ-1e-6))){
            var part=read.apply(p);
            if(part==Body.FULL)return part;
            if(part.ordinal()>result.ordinal())result=part;
        }
        return result;
    }
    private static Body body(ServerLevel world,BlockPos pos) {
        var chunk=world.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null)return Body.UNAVAILABLE;
        var state=chunk.getBlockState(pos);
        if(state.isAir())return Body.AIR;
        if(state.getBlock().hasDynamicShape())return Body.MIXED;
        return state.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,pos)?Body.FULL:Body.MIXED;
    }
    static void describe(ServerLevel world,PortalRecord portal,JsonObject out) {
        var gson=new Gson();
        var map=history.get(world);
        var counts=map==null?null:map.get(portal.id());
        if(counts!=null)out.add("chillingImpact",gson.toJsonTree(counts));
        var rows=new JsonArray();
        var bounds=portal.destination().bounds();
        for(var player:world.players()){
            var p=player.blockPosition();
            if(!ManagedTransit.live(player)||player.isSpectator()||!bounds.contains(p.getX(),p.getY(),p.getZ()))continue;
            var state=scan(player.getBoundingBox(),pos->body(world,pos));
            rows.add(gson.toJsonTree(new Footing(player.getId(),player.getX(),player.getY(),player.getZ(),player.onGround(),
                    block(world,p.below()),block(world,p),block(world,BlockPos.containing(player.getEyePosition())),state.name())));
        }
        out.add("playerFooting",rows);
    }
}
