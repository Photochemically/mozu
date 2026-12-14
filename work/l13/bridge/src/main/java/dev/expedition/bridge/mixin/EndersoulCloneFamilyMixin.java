package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.SpecialMobEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Coerce;
import java.util.IdentityHashMap;

/**
 * P2 endersoul-clone family admission (SPECIAL_MOB_COMPAT.md): CloneGoal.createClone binds
 * the cloner onto the clone immediately before addFreshEntity. Both calls are redirected so
 * the clone consumes the true parent's family capacity; the pinned pairing never guesses
 * parentage from a radius. Without a tracked cloner the native addFreshEntity is kept.
 */
@Pseudo
@Mixin(targets = "fuzs.mutantmonsters.world.entity.mutant.MutantEnderman$CloneGoal", remap = false)
public abstract class EndersoulCloneFamilyMixin {
    private static final ThreadLocal<IdentityHashMap<Object, Object>> PENDING =
            ThreadLocal.withInitial(IdentityHashMap::new);

    @Group(name = "expedition$cloneBind", min = 1, max = 1)
    @Redirect(method = "createClone", at = @At(value = "INVOKE",
            target = "Lfuzs/mutantmonsters/world/entity/EndersoulClone;setCloner(Lfuzs/mutantmonsters/world/entity/mutant/MutantEnderman;)V"),
            require = 0, allow = 1, remap = false)
    private void expedition$bindCloner(@Coerce Object clone, @Coerce Object cloner) {
        if (clone != null && cloner != null) PENDING.get().put(clone, cloner);
    }

    @Group(name = "expedition$cloneJoin", min = 1, max = 2)
    @Redirect(method = "createClone", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 0, allow = 1, remap = false)
    private boolean expedition$cloneJoin0(Level level, Entity child) {
        var pending = PENDING.get();
        Object cloner = pending.remove(child);
        if (pending.isEmpty()) PENDING.remove();
        return SpecialMobEvents.cloneJoin(level, child, cloner);
    }

    @Group(name = "expedition$cloneJoin", min = 1, max = 2)
    @Redirect(method = "createClone", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 0, allow = 1, remap = false)
    private boolean expedition$cloneJoin1(Level level, Entity child) {
        var pending = PENDING.get();
        Object cloner = pending.remove(child);
        if (pending.isEmpty()) PENDING.remove();
        return SpecialMobEvents.cloneJoin(level, child, cloner);
    }
}
