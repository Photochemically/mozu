package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.EndermanMovement;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.List;

@Pseudo
@Mixin(targets = "fuzs.mutantmonsters.world.entity.mutant.MutantEnderman$CloneGoal", remap = false)
public abstract class EndersoulCloneFamilyMixin {
    @Shadow @Final private List<Mob> cloneList;
    @Unique private Mob expedition$root;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1, allow = 1, remap = false)
    private void expedition$owner(@Coerce Object root, CallbackInfo ci) {
        expedition$root = (Mob) root;
    }

    // setCloner already ran. Never let a refused clone enter the native AI list or
    // fall through to the unchecked copyPosition fallback.
    @Inject(method = "createClone(DDD)V", at = @At(value = "INVOKE",
            target = "Ljava/util/List;add(Ljava/lang/Object;)Z"), locals = LocalCapture.CAPTURE_FAILHARD,
            cancellable = true, require = 1, allow = 1, remap = false)
    private void expedition$admit(double x, double y, double z, CallbackInfo ci, @Coerce Object clone) {
        if (!EndermanMovement.managed(expedition$root)) return;
        EndermanMovement.createClone(expedition$root, (Mob) clone, cloneList, x, y, z);
        ci.cancel();
    }
}
