package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.diagnostics.WdaBuildReport.Delay;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;

/** The direct halves of vanilla's combined inventory. No slot access or chunk lookup. */
public interface PendingInventory {
    int expedition$physical(Container box,int index);
    boolean expedition$pendingHalf(Delay reason);
    static boolean single(Container box,Delay reason) {
        return box instanceof RandomizableContainerBlockEntity block
                && WdaBuildQueue.INSTANCE.deferInventory(block.getLevel(),block.getBlockPos(),reason);
    }
    static boolean deferred(Container box,Delay reason) {
        return box instanceof PendingInventory pair?pair.expedition$pendingHalf(reason):single(box,reason);
    }
}
