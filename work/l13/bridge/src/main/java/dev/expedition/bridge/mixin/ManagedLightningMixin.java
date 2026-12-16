package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.SpecialMobEvents;
import dev.expedition.bridge.portal.PumpkinHazardEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Shared by tagged creeper and altar bolts. Subsequent flashes still cannot change terrain. */
@Mixin(value=LightningBolt.class,remap=false)
public abstract class ManagedLightningMixin {
    @Unique private boolean expedition$managed() {
        var bolt=(LightningBolt)(Object)this;
        return bolt.getTags().contains(SpecialMobEvents.MANAGED_BOLT) || PumpkinHazardEvents.bolt(bolt);
    }

    @Inject(method={"spawnFire","m_20870_"},at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private void expedition$blockFire(int attempts,CallbackInfo ci) {
        if(expedition$managed())ci.cancel();
    }

    @Inject(method={"powerLightningRod","m_147161_"},at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private void expedition$blockRod(CallbackInfo ci) {
        if(expedition$managed())ci.cancel();
    }

    // Mixin resolves a static alias at merge time but leaves the INVOKESTATIC name intact.
    // Each redirect must call the exact name present on its own runtime's LightningBolt.
    @Shadow(aliases={"clearCopperOnLightningStrike"},remap=false)
    private static void m_147150_(Level level,BlockPos pos) { throw new AssertionError(); }

    @Shadow(aliases={"m_147150_"},remap=false)
    private static void clearCopperOnLightningStrike(Level level,BlockPos pos) { throw new AssertionError(); }

    @Group(name="expedition$copper",min=1,max=1)
    @Redirect(method="m_8119_",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/LightningBolt;m_147150_(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V"),
            require=0,allow=1,remap=false)
    private void expedition$blockCopper(Level level,BlockPos pos) {
        if(!expedition$managed())m_147150_(level,pos);
    }

    @Group(name="expedition$copper",min=1,max=1)
    @Redirect(method="tick",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/LightningBolt;clearCopperOnLightningStrike(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V"),
            require=0,allow=1,remap=false)
    private void expedition$blockCopperDev(Level level,BlockPos pos) {
        if(!expedition$managed())clearCopperOnLightningStrike(level,pos);
    }
}
