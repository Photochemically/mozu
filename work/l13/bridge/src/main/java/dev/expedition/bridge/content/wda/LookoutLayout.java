package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BicPilot;
import dev.expedition.bridge.domain.IslandPlan;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import java.util.*;
import java.util.function.BooleanSupplier;

record LookoutLayout(BlockPos origin, Rotation rotation) implements BicLayout {
    static LookoutLayout inspect(List<WdaTemplatePiece> pieces,WdaStructurePlanner.Environment environment) {
        var root=BicLayout.root(BicPilot.LOOKOUT,pieces,environment);
        root.requireFrame(root.origin(),root.rotation(),13,48,13);
        return new LookoutLayout(root.origin(),root.rotation());
    }

    @Override public LookoutLayout move(int x,int y,int z) {
        return new LookoutLayout(origin.offset(x,y,z),rotation);
    }

    List<Spawn> crew(int tier){
        return List.of(new Spawn(block(9,29,10),"minecraft:spider"),
                new Spawn(block(6,1,8),"born_in_chaos_v1:door_knight_not_despawn"),
                new Spawn(block(6,25,2),"born_in_chaos_v1:decaying_zombie_not_despawn"),
                new Spawn(block(4,25,9),"born_in_chaos_v1:decaying_zombie_not_despawn"))
                .subList(0,dev.expedition.bridge.domain.FleetSite.LOOKOUT.natives(tier));
    }
    @Override public boolean matchesEntities(List<Spawn> actual) {
        var expected=Set.copyOf(crew(5));
        return actual.size()==expected.size() && expected.equals(new HashSet<>(actual));
    }

    @Override public BooleanSupplier survey(ServerLevel world,IslandPlan island,int exits) {
        var bell=block(6,41,6);
        if(!world.hasChunkAt(bell)||!world.getBlockState(bell).is(net.minecraft.world.level.block.Blocks.BELL))
            throw new IllegalStateException("Missing lookout bell at "+bell);
        return new LookoutRoute(this,island,exits,new LookoutProbe(world));
    }
}
