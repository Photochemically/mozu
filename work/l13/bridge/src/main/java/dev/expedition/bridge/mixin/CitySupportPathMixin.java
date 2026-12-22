package dev.expedition.bridge.mixin;

import dev.expedition.bridge.city.CityDirect;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.ServerLevelAccessor;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/** Ordinal zero adds the vehicle. Only independent support consumes the summon budget. */
@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.boss.ApothMiniboss",remap=false)
public abstract class CitySupportPathMixin {
    @Group(name="expedition$citySupport",min=1,max=1)
    @Redirect(method="transformMiniboss",at=@At(value="INVOKE",ordinal=1,
            target="Lnet/minecraft/world/level/ServerLevelAccessor;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$citySupport(ServerLevelAccessor access,Entity child,ServerLevelAccessor origin,
                                            Mob parent,RandomSource random,float luck){
        return CityDirect.support(access,child,parent);
    }
    @Group(name="expedition$citySupport",min=1,max=1)
    @Redirect(method="transformMiniboss",at=@At(value="INVOKE",ordinal=1,
            target="Lnet/minecraft/world/level/ServerLevelAccessor;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$citySupportDev(ServerLevelAccessor access,Entity child,ServerLevelAccessor origin,
                                               Mob parent,RandomSource random,float luck){
        return CityDirect.support(access,child,parent);
    }
}
