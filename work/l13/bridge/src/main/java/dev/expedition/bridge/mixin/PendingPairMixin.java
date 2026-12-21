package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.PendingInventory;
import dev.expedition.bridge.diagnostics.WdaBuildReport.Delay;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import org.spongepowered.asm.mixin.*;

@Mixin(CompoundContainer.class)
abstract class PendingPairMixin implements PendingInventory {
    @Shadow(aliases="f_18910_",remap=false) @Final private Container container1;
    @Shadow(aliases="f_18911_",remap=false) @Final private Container container2;

    @Override public int expedition$physical(Container box,int index) {
        if(index<0 || index>=54 || container1.getContainerSize()!=27 || container2.getContainerSize()!=27)return -1;
        return (index<27?container1:container2)==box?index%27:-1;
    }

    @Override public boolean expedition$pendingHalf(Delay reason) {
        return PendingInventory.single(container1,reason) || PendingInventory.single(container2,reason);
    }
}
