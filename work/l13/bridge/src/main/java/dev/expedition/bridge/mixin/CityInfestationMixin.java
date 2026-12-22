package dev.expedition.bridge.mixin;

import dev.expedition.bridge.city.CityDirect;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.InfestedBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(value=InfestedBlock.class,remap=false)
public abstract class CityInfestationMixin {
    @Group(name="expedition$infestation",min=1,max=1)
    @Redirect(method="spawnInfestation(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$infestationDev(ServerLevel level,Entity child){return CityDirect.infestation(level,child);}

    @Group(name="expedition$infestation",min=1,max=1)
    @Redirect(method="m_54180_(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$infestation(ServerLevel level,Entity child){return CityDirect.infestation(level,child);}
}
