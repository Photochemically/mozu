package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.CreeperRewardEgg;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the death-reward constructor marks eggs. The vanilla load constructor restores ForgeData. */
@Pseudo
@Mixin(targets="fuzs.mutantmonsters.world.entity.CreeperMinionEgg",remap=false)
public abstract class CreeperRewardEggMixin {
    @Shadow(remap=false) private int age;
    @Unique private boolean expedition$retryHatch;

    @Inject(method="<init>(Lfuzs/mutantmonsters/world/entity/mutant/MutantCreeper;Lnet/minecraft/world/entity/Entity;)V",
            at=@At("RETURN"),require=1,allow=1,remap=false)
    private void expedition$reward(@Coerce Object root, Entity player, CallbackInfo ci) {
        CreeperRewardEgg.mark((Entity)(Object)this,(Entity)root,player);
    }

    @Group(name="expedition$hatch",min=1,max=1)
    @Redirect(method="hatch",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$hatch(Level level,Entity child) {
        return expedition$add(level,child);
    }

    @Group(name="expedition$hatch",min=1,max=1)
    @Redirect(method="hatch",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$hatchDev(Level level,Entity child) {
        return expedition$add(level,child);
    }

    @Unique private boolean expedition$add(Level level,Entity child) {
        Entity egg=(Entity)(Object)this;
        if(!CreeperRewardEgg.marked(egg))return level.addFreshEntity(child);
        expedition$retryHatch=!CreeperRewardEgg.admit(level,egg,child);
        return !expedition$retryHatch;
    }

    // Native hatch ignores addFreshEntity's result and would play success and discard the egg.
    @Inject(method="hatch",at=@At(value="FIELD",
            target="Lfuzs/mutantmonsters/init/ModRegistry;ENTITY_CREEPER_MINION_EGG_HATCH_SOUND_EVENT:Lfuzs/puzzleslib/api/init/v2/RegistryReference;"),
            cancellable=true,require=1,allow=1,remap=false)
    private void expedition$retry(CallbackInfo ci) {
        if(!expedition$retryHatch)return;
        expedition$retryHatch=false;
        age=100;
        ci.cancel();
    }
}
