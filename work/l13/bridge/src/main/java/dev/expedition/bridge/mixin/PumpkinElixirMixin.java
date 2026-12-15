package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinSummons;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="net.mcreator.borninchaosv.procedures.TransmutingElixirPriShchielchkiePKMPoBlokuProcedure",remap=false)
public abstract class PumpkinElixirMixin {
    @Inject(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/item/ItemStack;)V",
            at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private static void expedition$pumpkinElixir(LevelAccessor world,double x,double y,double z,ItemStack stack,CallbackInfo ci) {
        if(world instanceof ServerLevel level) {
            var pos=BlockPos.containing(x,y,z);
            if(PumpkinSummons.managed(level,pos,true)) {
                ci.cancel();
                PumpkinSummons.elixir(level,pos,stack);
            }
        }
    }
}
