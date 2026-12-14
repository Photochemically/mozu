package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.SpecialMobEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * P3 mutant-creeper minion ledger (SPECIAL_MOB_COMPAT.md): the native {@code SpawnMinionsGoal}
 * adds 1-4 untamed minions per activation with no ledger at all. Managed pocket roots route
 * every minion through the family ledger under the per-root concurrent cap; a vetoed minion
 * never enters the world and the goal simply continues its remaining attempts. Unmanaged
 * creepers keep the native unchecked path.
 */
@Pseudo
@Mixin(targets = "fuzs.mutantmonsters.world.entity.mutant.MutantCreeper$SpawnMinionsGoal", remap = false)
public abstract class CreeperMinionFamilyMixin {
    @Unique private Mob expedition$root;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1, allow = 1, remap = false)
    private void expedition$owner(@Coerce Object root, CallbackInfo ci) {
        expedition$root = (Mob) root;
    }

    @Group(name="expedition$minion",min=1,max=1)
    @Redirect(method="start",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$admitDev(Level level,Entity child) {
        return SpecialMobEvents.admitMinion(level,expedition$root,child);
    }

    @Group(name="expedition$minion",min=1,max=1)
    @Redirect(method = "m_8056_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 0, allow = 1, remap = false)
    private boolean expedition$admit(Level level, Entity child) {
        return SpecialMobEvents.admitMinion(level,expedition$root,child);
    }
}
