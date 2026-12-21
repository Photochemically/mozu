package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.Freight;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

@Pseudo
@Mixin(targets="com.simibubi.create.content.logistics.funnel.FunnelBlock",remap=false)
public abstract class FunnelEntryPathMixin {
    @Inject(method={"entityInside","m_7892_"},at=@At("HEAD"),require=1,allow=1)
    private void expedition$beforeFunnel(BlockState state,Level level,BlockPos pos,Entity item,CallbackInfo ci){
        Freight.funnel(item);
    }
    @Inject(method={"entityInside","m_7892_"},at=@At("RETURN"),require=1)
    private void expedition$afterFunnel(BlockState state,Level level,BlockPos pos,Entity item,CallbackInfo ci){
        Freight.finish(item);
    }
}
