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

/** Bind terrain protection to a specific native self-charge bolt. */
@Pseudo
@Mixin(targets = "fuzs.mutantmonsters.world.entity.mutant.MutantCreeper$ChargeAttackGoal", remap = false)
public abstract class MutantCreeperLightningGuardMixin {
    @Unique private Mob expedition$root;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1, allow = 1, remap = false)
    private void expedition$owner(@Coerce Object root, CallbackInfo ci) {
        expedition$root = (Mob) root;
    }

    @Group(name="expedition$lightning",min=1,max=1)
    @Redirect(method="stop",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$keepLightningDev(Level level,Entity bolt) {
        return SpecialMobEvents.addLightning(level,expedition$root,bolt);
    }

    @Group(name="expedition$lightning",min=1,max=1)
    @Redirect(method = "m_8041_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 0, allow = 1, remap = false)
    private boolean expedition$keepLightning(Level level, Entity bolt) {
        return SpecialMobEvents.addLightning(level,expedition$root,bolt);
    }
}
