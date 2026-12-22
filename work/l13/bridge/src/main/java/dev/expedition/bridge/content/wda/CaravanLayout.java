package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import java.util.*;
import java.util.function.BooleanSupplier;

/** The origin is the first ground block, not the island centre. No generated replacement pieces. */
record CaravanLayout(BlockPos origin, Rotation rotation) implements BicLayout {

    static CaravanLayout inspect(List<WdaTemplatePiece> pieces, WdaStructurePlanner.Environment environment) {
        var root=BicLayout.root(BicPilot.CARAVAN,pieces,environment);
        root.requireFrame(root.origin(),root.rotation(),31,11,32);
        return new CaravanLayout(root.origin(),root.rotation());
    }

    @Override public CaravanLayout move(int x,int y,int z) {
        return new CaravanLayout(origin.offset(x,y,z),rotation);
    }

    @Override public boolean matchesEntities(List<Spawn> actual) {return matchesEntities(actual,id->true);}
    boolean matchesEntities(List<Spawn> actual,java.util.function.Predicate<String> keep) {
        var expected=Set.of(new Spawn(block(4,3,12),"born_in_chaos_v1:zombie_clown_not_despawn"),
                new Spawn(block(7,1,7),"minecraft:zombie_horse"),new Spawn(block(7,1,5),"minecraft:zombie_horse"),
                new Spawn(block(24,3,15),"minecraft:panda"),new Spawn(block(6,4,11),"minecraft:item_frame"));
        var retained=expected.stream().filter(s->keep.test(s.id())).collect(java.util.stream.Collectors.toSet());
        return actual.size()==retained.size() && retained.equals(new HashSet<>(actual));
    }

    @Override public BooleanSupplier survey(ServerLevel world, IslandPlan island, int exits) {
        return CaravanRoute.survey(this,island,exits,new CaravanProbe(world));
    }
}
