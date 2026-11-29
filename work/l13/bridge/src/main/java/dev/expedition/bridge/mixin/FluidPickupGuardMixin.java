package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.ManagedBlockWrites;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.fluids.FluidActionResult;
import net.minecraftforge.fluids.FluidUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Consume-source fluid pickups (FluidUtil.tryPickUpFluid) at protected positions would
 * still grant the fluid even though the chunk write refuses the block change, duplicating
 * sources at doors/devices. Refuse the whole pickup up front. Player bucket interactions
 * are already cancelled earlier by the FillBucketEvent guard in ManagedDoorProtection;
 * this hook covers every other FluidUtil consumer without touching the block state.
 */
@Mixin(value=FluidUtil.class,remap=false)
public abstract class FluidPickupGuardMixin {
    @Inject(method="tryPickUpFluid",at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private static void expedition$refuseProtectedPickup(ItemStack stack,Player player,Level level,BlockPos pos,Direction side,
            CallbackInfoReturnable<FluidActionResult> result) {
        if(level instanceof ServerLevel server && ManagedBlockWrites.protectedPosition(server,pos))
            result.setReturnValue(FluidActionResult.FAILURE);
    }
}
