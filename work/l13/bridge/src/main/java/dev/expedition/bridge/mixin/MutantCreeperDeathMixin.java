package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.ReinforcementEvents;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The pinned MM death sequence ends with discard(), following the explosion and super.die(). */
@Pseudo
@Mixin(targets="fuzs.mutantmonsters.world.entity.mutant.MutantCreeper", remap=false)
public abstract class MutantCreeperDeathMixin {
    @Inject(method={"m_6667_","die"}, at=@At("HEAD"), require=1, allow=1, remap=false)
    private void expedition$remember(CallbackInfo ci) {
        ReinforcementEvents.rememberCreeperAttacker((Mob)(Object)this);
    }

    @Group(name="expedition$terminal", min=1, max=1)
    @Inject(method="m_6153_", at=@At(value="INVOKE",
            target="Lfuzs/mutantmonsters/world/entity/mutant/MutantCreeper;m_146870_()V"),
            require=0, allow=1, remap=false)
    private void expedition$terminal(CallbackInfo ci) {
        ReinforcementEvents.completeCreeperDeath((Mob)(Object)this);
    }

    @Group(name="expedition$terminal", min=1, max=1)
    @Inject(method="tickDeath", at=@At(value="INVOKE",
            target="Lfuzs/mutantmonsters/world/entity/mutant/MutantCreeper;discard()V"),
            require=0, allow=1, remap=false)
    private void expedition$terminalDev(CallbackInfo ci) {
        ReinforcementEvents.completeCreeperDeath((Mob)(Object)this);
    }
}
