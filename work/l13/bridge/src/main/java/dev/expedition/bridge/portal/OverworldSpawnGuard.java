package dev.expedition.bridge.portal;

import com.mojang.logging.LogUtils;
import dev.expedition.bridge.domain.OverworldSpawnPolicy;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;

/**
 * Overworld environmental spawn guard (approved 2026-12-11): nightly natural spawns in the
 * overworld may only produce vanilla hostiles. Born in Chaos-style any-biome injections and
 * other mod-added hostile mobs are denied from overworld environmental spawns and stay
 * available to the tiered pocket encounter pools.
 *
 * <p>Only {@link MobSpawnType#NATURAL} positions in {@code minecraft:overworld} are
 * consulted, so structure placement, spawners, raids, patrols, conversions, commands and
 * every other path stay untouched. Friendly NPCs, animals and all non-hostile mobs are never
 * denied, and already-existing entities are unaffected because this fires before spawn only.</p>
 *
 * <p>Expedition pockets, limbo and the Lost Cities dimension keep their own spawn rules
 * (pocket respawn roster via {@link InstanceSpawnGuard}, L12 city rules later); this guard
 * is overworld-only and does not read pocket state.</p>
 */
public final class OverworldSpawnGuard {
    private static final Logger LOGGER = LogUtils.getLogger();

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void positionCheck(MobSpawnEvent.PositionCheck event) {
        var entity=event.getEntity();
        var level=event.getLevel().getLevel();
        String namespace=BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getNamespace();
        // Hostile classification: MONSTER category covers the natural spawn table; the
        // Monster subclass check also catches mod mobs whose category lies but still extend
        // the vanilla monster hierarchy (Born in Chaos, Mutant Monsters all extend Monster).
        boolean hostile=entity.getType().getCategory()==MobCategory.MONSTER || entity instanceof Monster;
        if(OverworldSpawnPolicy.denyOverworldEnvironmentalSpawn(
                level.dimension().equals(Level.OVERWORLD),
                event.getSpawnType()==MobSpawnType.NATURAL,
                hostile,namespace)) {
            event.setResult(Event.Result.DENY);
            SpawnGuardCounters.OVERWORLD_NATURAL_DENIED.incrementAndGet();
            LOGGER.debug("Overworld environmental spawn denied: {}/{} at {}",
                    namespace,entity.getType(),event.getEntity().blockPosition());
        }
    }
}
