package dev.expedition.bridge.mixin;

import dev.expedition.bridge.city.CityDirect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(value=Slime.class,remap=false)
public abstract class CitySlimeMixin {
    @Group(name="expedition$citySlime",min=1,max=1)
    @Redirect(method="remove(Lnet/minecraft/world/entity/Entity$RemovalReason;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$citySlimeDev(Level level,Entity child){return CityDirect.split(level,child);}

    @Group(name="expedition$citySlime",min=1,max=1)
    @Redirect(method="m_142687_(Lnet/minecraft/world/entity/Entity$RemovalReason;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$citySlime(Level level,Entity child){return CityDirect.split(level,child);}
}
