package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.EnvironmentProtectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * P1 special-mob terrain guard (SPECIAL_MOB_COMPAT.md): the mutant zombie's seismic wave
 * rewrites blocks through {@code Level.setBlock}/{@code destroyBlock}/{@code removeBlock}
 * directly, outside any explosion or griefing event, so the three standard environment
 * protection layers never see it. Inside bridged expedition pockets the wave keeps its
 * entity damage, knockback, sound and particles but loses all block effects, exactly like
 * every other monster terrain path in a pocket.
 *
 * <p>Applied only when Mutant Monsters 8.0.8 is present (see ExpeditionMixinPlugin); the
 * pinned signature is re-verified by SeismicWaveContractTest against the locked JAR.</p>
 */
@Mixin(targets = "fuzs.mutantmonsters.core.SeismicWave", remap = false)
public abstract class SeismicWaveGuardMixin {
    @Inject(method = "affectBlocks", at = @At("HEAD"), cancellable = true, remap = false, require = 1, allow = 1)
    private void expedition$keepPocketTerrain(Level level, Entity source, CallbackInfo ci) {
        if (level instanceof ServerLevel server
                && EnvironmentProtectionEvents.inExpeditionPocket(server, (BlockPos) (Object) this))
            ci.cancel();
    }
}
