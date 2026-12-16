package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.dimdev.dimdoors.world.ModDimensions;

import static dev.expedition.bridge.domain.PocketMovement.Signal.*;

/** Restricted to the six passenger tails and nine terrain writes in the pinned BiC release.
 * Positions are for protection only. A harmful effect also needs a verified active source. */
public final class PumpkinPropertyEvents {
    private PumpkinPropertyEvents() {}

    private static PortalRecord site(ServerLevel level,BlockPos pos) {
        return level.dimension()==ModDimensions.DUNGEON ? InstanceSpawnGuard.ownerAt(level,pos) : null;
    }

    private record Scope(PortalRecord from,PortalRecord at,boolean tracked) {
        boolean protect(){return PumpkinIsolation.protectProperty(tracked,from,at);}
        void record(PocketMovement.Signal signal) {
            var p=PumpkinTrigger.pilot(from)?from:at;
            if(PumpkinTrigger.pilot(p))p.movement().record(signal);
        }
    }

    private static Scope scope(ServerLevel level,Entity source,BlockPos target) {
        var from=site(level,source.blockPosition());
        var at=site(level,target);
        // Only fall back to the saved UUID on a destructive instruction outside the arena.
        // The native bomb has already discarded itself. Do not require isAlive or a fresh lookup.
        boolean tracked=PumpkinFollowers.marked(source) || PumpkinPhases.marked(source)
                || (!PumpkinTrigger.pilot(from) && !PumpkinTrigger.pilot(at) && PumpkinPhases.managedSplit(source));
        return new Scope(from,at,tracked);
    }

    public static void discardBoat(Entity boat,Entity source) {
        // ChestBoat extends Boat. Leave stopRiding on the attacker and passengers on the boat alone.
        if(!(boat instanceof Boat) || !(boat.level() instanceof ServerLevel level)
                || source.level()!=level || !level.getServer().isSameThread())return;
        var scope=scope(level,source,boat.blockPosition());
        if(scope.protect())scope.record(PUMPKIN_BOAT_KEPT);
        else boat.discard();
    }

    public static boolean curse(LivingEntity target,MobEffectInstance effect,Entity source) {
        if(!(target.level() instanceof ServerLevel level) || source.level()!=level
                || !level.getServer().isSameThread())return false;
        var scope=scope(level,source,target.blockPosition());
        if(!scope.protect())return target.addEffect(effect);
        if(!(target instanceof ServerPlayer player) || player.isSpectator() || !player.isAlive()
                || level.getPlayerByUUID(player.getUUID())!=player
                || !(source instanceof Mob boss) || !boss.isAlive() || level.getEntity(boss.getUUID())!=boss
                || PumpkinFollowers.marked(boss)
                || !PumpkinIsolation.canCurse(PumpkinPhases.owner(level,boss),boss.getUUID(),
                        PumpkinPhases.id(boss.getType()),scope.at(),player.getUUID())
                || !TowerSummons.fits(scope.at().destination().bounds(),player.getBoundingBox())) {
            scope.record(PUMPKIN_CURSE_DENIED);
            return false;
        }
        boolean applied=target.addEffect(effect);
        scope.record(applied?PUMPKIN_CURSE_APPLIED:PUMPKIN_CURSE_REJECTED);
        return applied;
    }

    public static boolean soil(LevelAccessor world,BlockPos pos,BlockState state,int flags,Entity source) {
        if(world instanceof ServerLevel level) {
            if(source.level()!=level || !level.getServer().isSameThread())return false;
            var scope=scope(level,source,pos);
            if(scope.protect()) {
                scope.record(PUMPKIN_SOIL_BLOCKED);
                return false;
            }
        } else if(world instanceof Level level && level.dimension()==ModDimensions.DUNGEON) {
            // A client does not have the instance ledger. Wait for the server's block update.
            return false;
        }
        return world.setBlock(pos,state,flags);
    }

    /** Stop both the old countdown and its unconditional next-tick reschedule. No restoration guesses. */
    public static boolean stopDecay(ServerLevel level,BlockPos pos) {
        if(level.dimension()!=ModDimensions.DUNGEON)return false;
        if(!level.getServer().isSameThread())return true;
        var site=site(level,pos);
        if(!PumpkinTrigger.pilot(site))return false;
        site.movement().record(PUMPKIN_DECAY_STOPPED);
        return true;
    }
}
