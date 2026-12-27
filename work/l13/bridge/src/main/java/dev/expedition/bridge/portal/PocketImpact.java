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
    private record Sample(long tick,String attacker,String attackerType,boolean samePocket,
                          double x,double y,double z,double minY,double maxY,
                          String support,String feet,String head,boolean onGround) {}
    private static final class Counts {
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
                counts.lastPlayer=new Sample(world.getGameTime(),source.getStringUUID(),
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
    static void describe(ServerLevel world,UUID id,JsonObject out) {
        var map=history.get(world);
        var counts=map==null?null:map.get(id);
        if(counts!=null)out.add("chillingImpact",new Gson().toJsonTree(counts));
    }
}
