package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.TemplateDecor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CarvedPumpkinBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=CarvedPumpkinBlock.class,remap=false)
abstract class TemplatePumpkinMixin {
    @Inject(method={"onPlace","m_6807_"},at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private void expedition$decor(BlockState state,Level level,BlockPos pos,BlockState oldState,boolean moving,CallbackInfo ci){
        if(TemplateDecor.decorative(level,pos,state))ci.cancel();
    }
}
