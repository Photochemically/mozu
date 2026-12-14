package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.EndermanMovement;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.core.BlockPos;

@Pseudo
@Mixin(targets = "fuzs.mutantmonsters.world.entity.mutant.MutantEnderman$TeleportGoal", remap = false)
public abstract class EndermanGoalMixin {
    @Unique private Mob expedition$root;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1, allow = 1, remap = false)
    private void expedition$owner(@Coerce Object root, CallbackInfo ci) {
        expedition$root = (Mob) root;
    }

    @Inject(method = "lambda$start$0", at = @At("HEAD"), cancellable = true, require = 1, allow = 1, remap = false)
    private void expedition$preview(BlockPos pos, CallbackInfo ci) {
        if (!EndermanMovement.animation(expedition$root, pos, true)) ci.cancel();
    }

    @Inject(method = "lambda$stop$1", at = @At("HEAD"), cancellable = true, require = 1, allow = 1, remap = false)
    private void expedition$finish(BlockPos pos, CallbackInfo ci) {
        if (!EndermanMovement.animation(expedition$root, pos, false)) ci.cancel();
    }

    @Inject(method = "lambda$stop$1", at = @At("RETURN"), require = 1, allow = 1, remap = false)
    private void expedition$arrived(BlockPos pos, CallbackInfo ci) {
        EndermanMovement.finished(expedition$root, pos);
    }

    @Group(name = "expedition$restore", min = 1, max = 1)
    @Redirect(method = "m_8056_", at = @At(value = "INVOKE",
            target = "Lfuzs/mutantmonsters/world/entity/mutant/MutantEnderman;m_6034_(DDD)V"),
            require = 0, allow = 1, remap = false)
    private void expedition$restore(@Coerce Object actor, double x, double y, double z) {
        if (EndermanMovement.restore((Mob) actor, x, y, z)) ((Mob) actor).setPos(x, y, z);
    }

    @Group(name = "expedition$restore", min = 1, max = 1)
    @Redirect(method = "start", at = @At(value = "INVOKE",
            target = "Lfuzs/mutantmonsters/world/entity/mutant/MutantEnderman;setPos(DDD)V"),
            require = 0, allow = 1, remap = false)
    private void expedition$restoreDev(@Coerce Object actor, double x, double y, double z) {
        if (EndermanMovement.restore((Mob) actor, x, y, z)) ((Mob) actor).setPos(x, y, z);
    }
}
