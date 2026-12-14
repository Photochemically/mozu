package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.SpecialMobEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/** Capture the actual MutantZombie argument without linking the optional class at startup. */
@Pseudo
@Mixin(targets="fuzs.mutantmonsters.core.ZombieResurrection",remap=false)
public abstract class ResurrectionFamilyMixin {
    @Group(name="expedition$resurrect",min=1,max=1)
    @Redirect(method="update",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),require=0,allow=1,remap=false)
    private boolean expedition$resurrect0(Level level,Entity child,@Coerce Object parent) {
        return SpecialMobEvents.resurrect(level,child,parent);
    }

    @Group(name="expedition$resurrect",min=1,max=1)
    @Redirect(method="update",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),require=0,allow=1,remap=false)
    private boolean expedition$resurrect1(Level level,Entity child,@Coerce Object parent) {
        return SpecialMobEvents.resurrect(level,child,parent);
    }
}
