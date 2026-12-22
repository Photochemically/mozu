package dev.expedition.bridge.mixin;

import dev.expedition.bridge.city.CityDirect;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The private predicate belongs only to BossEvents.naturalBosses in 7.4.8.
 * Leave failed rolls alone. A city veto must precede the void add call,
 * cooldown and broadcast, and must not cancel the original ordinary mob. */
@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.boss.BossEvents",remap=false)
public abstract class CityBossPathMixin {
    @Inject(method="canSpawn(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/world/entity/Mob;D)Z",
            at=@At("RETURN"),cancellable=true,require=2,allow=2,remap=false)
    private static void expedition$cityBoss(LevelAccessor access,Mob candidate,double distance,
                                            CallbackInfoReturnable<Boolean> result){
        if(result.getReturnValueZ()&&!CityDirect.natural(access,candidate))result.setReturnValue(false);
    }
}
