package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.HandlerPath;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.gui.BlockEntityInventory",remap=false)
public abstract class EngineerGuiPathMixin implements HandlerPath.Backing {
    @Shadow @Final net.minecraft.world.level.block.entity.BlockEntity tile;
    @Override public Object expedition$source(){return tile;}
}
