package dev.expedition.bridge.portal;

import com.mojang.logging.LogUtils;
import dev.expedition.bridge.domain.SpecialMobCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;
import org.slf4j.Logger;

import java.util.function.Predicate;

/**
 * Runtime adoption of the P1 special-mob families inside expedition pockets
 * (SPECIAL_MOB_COMPAT.md).
 *
 * <p>Split/copy children enter the world through {@code EntityType.spawn(..., MOB_SUMMONED)}
 * while the budget-drawn parent is still alive in the same tick; the handler finds that
 * parent by type and position, adopts the child into the family and designates the first
 * child as heir (receipt + paid mechanics). The mutant zombie's resurrected zombies are
 * attributed by proximity and capped per family; surplus joins are cancelled, which the
 * mod tolerates because it ignores the addFreshEntity result.</p>
 *
 * <p>Children and roots persist their tags, so reloaded entities need no re-adoption and a
 * family interrupted by a save keeps its identity. Non-family MOB_SUMMONED mobs, other
 * dimensions, living spaces and disc-loaded joins are never touched.</p>
 */
public final class SpecialMobEvents {
    private static final Logger LOGGER = LogUtils.getLogger();

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public void join(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel level)
                || !level.dimension().equals(ModDimensions.DUNGEON) || !level.getServer().isSameThread()
                || !(event.getEntity() instanceof Mob mob) || mob.getSpawnType() != MobSpawnType.MOB_SUMMONED)
            return;
        var id = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
        if (SpecialMobCompat.isFamilyChild(id)) adoptChild(level, mob, id, event);
        else if (SpecialMobCompat.isResurrectedZombie(id)) attributeResurrection(level, mob, event);
    }

    /** Finds the still-alive family root the child split from and adopts the child. */
    private void adoptChild(ServerLevel level, Mob child, String childId, EntityJoinLevelEvent event) {
        // Pre-filter by root type so an adjacent other family can never claim the child;
        // children spawn at their own parent's cell, so the true root is also the nearest one.
        var root = nearest(level, child.blockPosition(), SpecialMobCompat.FAMILY_ATTRIBUTION_RANGE,
                mob -> SpecialMobFamily.isRoot(mob)
                        && SpecialMobCompat.familyChildren(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString())
                        .contains(childId));
        if (root == null) return; // native child outside a tracked family stays untouched
        var rootState = SpecialMobFamily.state(root);
        if (rootState == null) return;
        var expected = SpecialMobCompat.familyChildren(rootState.getString("Root"));
        if (!expected.contains(childId)) return; // defensive: only the pinned child set adopts
        int adopted = liveChildren(level, rootState, root.blockPosition(),
                SpecialMobCompat.FAMILY_ATTRIBUTION_RANGE * 2.0);
        if (adopted >= expected.size()) {
            // The pinned split/copy always yields exactly the listed children; anything beyond
            // the family capacity must not become an unpaid extra body.
            event.setCanceled(true);
            SpawnGuardCounters.SPECIAL_CHILD_DENIED.incrementAndGet();
            LOGGER.warn("Special-mob family {} refused surplus child {} beyond capacity {}",
                    rootState.getUUID("Family"), childId, expected.size());
            return;
        }
        boolean heir = !SpecialMobFamily.hasHeir(rootState);
        var childState = SpecialMobFamily.childState(rootState, childId, heir);
        if (childState == null) return;
        if (heir) {
            SpecialMobFamily.recordHeir(rootState, child.getUUID());
            ReinforcementEvents.adoptReceipt(root, child);
            MechanicState.transfer(root, child);
        }
        child.getPersistentData().put(SpecialMobFamily.KEY, childState);
        if (!child.addTag(SpecialMobFamily.CHILD_TAG))
            throw new IllegalStateException("Cannot mark adopted family child " + childId);
        child.setPersistenceRequired();
        SpawnGuardCounters.SPECIAL_CHILD_ADOPTED.incrementAndGet();
    }

    /** Attributes a MOB_SUMMONED zombie to the nearest mutant zombie family and caps the family summons. */
    private void attributeResurrection(ServerLevel level, Mob zombie, EntityJoinLevelEvent event) {
        var root = nearest(level, zombie.blockPosition(), SpecialMobCompat.RESURRECTION_ATTRIBUTION_RANGE,
                mob -> SpecialMobFamily.isRoot(mob) && SpecialMobCompat.MUTANT_ZOMBIE.equals(
                        BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString()));
        if (root == null) return; // ordinary modded summon outside a tracked mutant zombie
        var rootState = SpecialMobFamily.state(root);
        if (rootState == null) return;
        int cap = rootState.contains("Cap") ? rootState.getInt("Cap")
                : SpecialMobCompat.familySummonCap(rootState.getString("Root"));
        if (cap <= 0) return;
        int live = liveSummons(level, rootState, root.blockPosition(),
                SpecialMobCompat.RESURRECTION_ATTRIBUTION_RANGE);
        if (live >= cap) {
            event.setCanceled(true);
            SpawnGuardCounters.SPECIAL_SUMMON_DENIED.incrementAndGet();
            return;
        }
        var summonState = SpecialMobFamily.summonState(rootState);
        if (summonState == null) return;
        zombie.getPersistentData().put(SpecialMobFamily.KEY, summonState);
        if (!zombie.addTag(SpecialMobFamily.SUMMON_TAG))
            throw new IllegalStateException("Cannot mark resurrected family zombie");
        SpawnGuardCounters.SPECIAL_SUMMON_ADOPTED.incrementAndGet();
    }

    private static Mob nearest(ServerLevel level, BlockPos pos, double range, Predicate<Mob> filter) {
        Mob best = null;
        double bestDist = range * range;
        var box = new AABB(pos).inflate(range);
        for (var mob : level.getEntitiesOfClass(Mob.class, box, filter)) {
            double dist = mob.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            if (dist <= bestDist) { bestDist = dist; best = mob; }
        }
        return best;
    }

    private static int liveChildren(ServerLevel level, net.minecraft.nbt.CompoundTag rootState, BlockPos pos, double range) {
        var family = rootState.getUUID("Family");
        int count = 0;
        var box = new AABB(pos).inflate(range);
        for (var mob : level.getEntitiesOfClass(Mob.class, box, SpecialMobFamily::isChild))
            if (family.equals(SpecialMobFamily.familyOf(mob))) count++;
        return count;
    }

    private static int liveSummons(ServerLevel level, net.minecraft.nbt.CompoundTag rootState, BlockPos pos, double range) {
        var family = rootState.getUUID("Family");
        int count = 0;
        var box = new AABB(pos).inflate(range);
        for (var mob : level.getEntitiesOfClass(Mob.class, box, SpecialMobFamily::isSummon))
            if (family.equals(SpecialMobFamily.familyOf(mob))) count++;
        return count;
    }
}
