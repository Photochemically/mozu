package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.NativeRewards;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BrushableBlockEntity.class)
public abstract class BrushResultMixin {
    @Inject(method={"unpackLootTable","m_276797_"},at={
            @At(value="FIELD",opcode=Opcodes.PUTFIELD,shift=At.Shift.AFTER,target="Lnet/minecraft/world/level/block/entity/BrushableBlockEntity;item:Lnet/minecraft/world/item/ItemStack;"),
            @At(value="FIELD",opcode=Opcodes.PUTFIELD,shift=At.Shift.AFTER,target="Lnet/minecraft/world/level/block/entity/BrushableBlockEntity;f_276563_:Lnet/minecraft/world/item/ItemStack;")},
            require=1,allow=1,remap=false)
    private void expedition$selected(Player player,CallbackInfo cb){
        NativeRewards.selected((BrushableBlockEntity)(Object)this);
    }

    @Group(name="expedition$brush",min=1,max=1)
    @Redirect(method="dropContent",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$brushNamed(Level level,Entity entity){
        boolean result=level.addFreshEntity(entity);
        NativeRewards.dropped((BrushableBlockEntity)(Object)this,entity,result);
        return result;
    }

    @Group(name="expedition$brush",min=1,max=1)
    @Redirect(method="m_276934_",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$brushSrg(Level level,Entity entity){
        boolean result=level.addFreshEntity(entity);
        NativeRewards.dropped((BrushableBlockEntity)(Object)this,entity,result);
        return result;
    }
}
