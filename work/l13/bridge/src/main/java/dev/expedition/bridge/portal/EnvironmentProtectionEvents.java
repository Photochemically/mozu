package dev.expedition.bridge.portal;

import dev.expedition.bridge.content.PocketIdentity;
import dev.expedition.bridge.domain.EnvironmentDestructionPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.EntityMobGriefingEvent;
import net.minecraftforge.event.entity.living.LivingDestroyBlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import java.util.List;
import org.dimdev.dimdoors.world.ModDimensions;
import org.dimdev.dimdoors.world.level.registry.DimensionalRegistry;

/**
 * Instance-wide monster environment protection: inside bridged expedition pockets
 * (WDA instances and native rooms), monsters must not destroy terrain. Players keep
 * normal build/destroy freedom, and exact device positions stay guarded by
 * {@link ManagedDoorProtection}. Living spaces carry no PocketIdentity and are untouched.
 *
 * <p>Event-driven only; no mixins. The three layers cover the griefing paths that
 * bypass ordinary block events:</p>
 * <ul>
 *   <li>{@link EntityMobGriefingEvent} — enderman pickup, creeper block damage and
 *       other {@code getMobGriefingEvent} consumers (creeper damage is downgraded to
 *       entity-only, pickup is skipped).</li>
 *   <li>{@link ExplosionEvent.Detonate} — strip affected blocks from explosions whose
 *       direct source is not player-attributed (wither skulls, modded monster
 *       explosions). A center-inside detonation strips everything; a center-outside
 *       detonation (edge or under-island) still strips the blocks that fall inside a
 *       pocket. Entity damage and knockback are preserved.</li>
 *   <li>{@link LivingDestroyBlockEvent} — wither/ender dragon block breaking, zombie
 *       door breaking and modded equivalents.</li>
 * </ul>
 */
public final class EnvironmentProtectionEvents {
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void mobGriefing(EntityMobGriefingEvent event) {
        var entity=event.getEntity();
        if(entity.level() instanceof ServerLevel level
                && !EnvironmentDestructionPolicy.mobGriefingAllowed(inExpeditionPocket(level,entity.blockPosition()),entity instanceof Player))
            event.setResult(Event.Result.DENY);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void explosionDetonate(ExplosionEvent.Detonate event) {
        if(!(event.getLevel() instanceof ServerLevel level))return;
        var explosion=event.getExplosion();
        var source=explosion.getExploder();
        boolean sourcePermitted=mayPreserveExplosionTerrainDamage(source);
        boolean centerInPocket=inExpeditionPocket(level,BlockPos.containing(explosion.getPosition()));
        if(EnvironmentDestructionPolicy.explosionMayBreakBlocks(centerInPocket,sourcePermitted))return;
        var carried=event.getAffectedBlocks();
        // Mutant Monsters' MutatedExplosion reuses the Forge detonate hook for its
        // entity-damage list, not the block list: the event then carries entities. Strip the
        // explosion's real block list and leave the entity list untouched so entity damage and
        // knockback stay native. Only reachable when the center sits inside a pocket.
        if(carriesEntities(carried)) {
            explosion.getToBlow().clear();
            return;
        }
        // Monster explosion. Center inside a pocket strips everything; center outside must still
        // strip the blocks that fall inside a pocket (edge/under-island detonations).
        var affected=event.getAffectedBlocks();
        if(centerInPocket){affected.clear();return;}
        var kept=new java.util.ArrayList<BlockPos>();
        for(var pos:affected)
            if(EnvironmentDestructionPolicy.explosionBlockAllowed(centerInPocket,inExpeditionPocket(level,pos),sourcePermitted))
                kept.add(pos);
        affected.clear();affected.addAll(kept);
    }

    /**
     * Whether a detonate event carries the Mutant Monsters entity-damage list instead of the
     * affected block positions. Entity lists never contain {@link BlockPos} entries, so the
     * first element decides without touching any entry.
     */
    static boolean carriesEntities(List<?> affected) {
        return firstElementIs(affected,Entity.class);
    }

    /** Pure classifier kept separate so tests never need a bootstrapped entity instance. */
    static boolean firstElementIs(List<?> affected,Class<?> kind) {
        if(affected.isEmpty())return false;
        var first=affected.get(0);
        return first!=null && kind.isInstance(first);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void livingDestroy(LivingDestroyBlockEvent event) {
        var entity=event.getEntity();
        if(entity.level() instanceof ServerLevel level
                && !EnvironmentDestructionPolicy.livingDestructionAllowed(inExpeditionPocket(level,event.getPos()),entity instanceof Player))
            event.setCanceled(true);
    }

    /** Keep player explosions and ordinary ownerless redstone TNT eligible for terrain damage. */
    private static boolean mayPreserveExplosionTerrainDamage(Entity source) {
        if(source instanceof Player)return true;
        return source instanceof PrimedTnt tnt && (tnt.getOwner()==null || tnt.getOwner() instanceof Player);
    }

    /** A seismic wave writes both the terrain cell and its upper neighbor. */
    public static boolean guardWave(net.minecraft.world.level.Level level,BlockPos ground,Entity source) {
        if(!(level instanceof ServerLevel server) || !server.dimension().equals(ModDimensions.DUNGEON))return false;
        return EnvironmentDestructionPolicy.blockMonsterWave(source instanceof net.minecraft.world.entity.Mob,
                inExpeditionPocket(server,ground),inExpeditionPocket(server,ground.above()));
    }

    public static boolean inExpeditionPocket(ServerLevel level,BlockPos pos) {
        if(!level.dimension().equals(ModDimensions.DUNGEON))return false;
        var pocket=DimensionalRegistry.getPocketDirectory(ModDimensions.DUNGEON).getPocketAt(pos);
        return pocket!=null && pocket.hasAddon(PocketIdentity.ID);
    }
}
