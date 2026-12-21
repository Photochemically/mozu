package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.RoomOrigin;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import org.spongepowered.asm.mixin.*;

@Mixin(FeaturePlaceContext.class)
public abstract class RoomScopeMixin implements RoomOrigin.Scope {
    @Unique private List<BlockPos> expedition$roomMembers;
    @Override public List<BlockPos> expedition$roomSites(){return expedition$roomMembers;}
    @Override public void expedition$roomSites(List<BlockPos> sites){expedition$roomMembers=sites;}
}
