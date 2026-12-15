package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import java.util.*;
import java.util.function.BooleanSupplier;

/** The origin is the first ground block, not the island centre. No generated replacement pieces. */
record CaravanLayout(BlockPos origin, Rotation rotation) implements PerimeterLayout {
    record Spawn(BlockPos feet, String id) {}

    static CaravanLayout inspect(List<WdaTemplatePiece> pieces, WdaStructurePlanner.Environment environment) {
        var env=CaravanPilot.ENVIRONMENT;
        if(pieces.size()!=1 || !environment.equals(new WdaStructurePlanner.Environment(env.firstFreeY(),
                env.padding(),env.rim(),env.foundationDepth(),env.surface())))
            throw new IllegalArgumentException("Expected one original caravan on its grass island");
        var root=pieces.get(0);
        if(!CaravanPilot.TEMPLATE.equals(root.id()) || root.terrainMatching() || root.origin().getY()+1!=env.firstFreeY())
            throw new IllegalArgumentException("Missing rigid caravan floor at surface height");
        root.requireFrame(root.origin(),root.rotation(),31,11,32);
        return new CaravanLayout(root.origin(),root.rotation());
    }

    @Override public CaravanLayout move(int x,int y,int z) {
        return new CaravanLayout(origin.offset(x,y,z),rotation);
    }

    BlockPos block(int x,int y,int z) { return new BlockPos(x,y,z).rotate(rotation).offset(origin); }
    Cell at(int x,int y,int z) {
        var p=block(x,y,z);
        return new Cell(p.getX(),p.getY(),p.getZ());
    }

    boolean matchesEntities(List<Spawn> actual) {
        var expected=Set.of(new Spawn(block(4,3,12),"born_in_chaos_v1:zombie_clown_not_despawn"),
                new Spawn(block(7,1,7),"minecraft:zombie_horse"),new Spawn(block(7,1,5),"minecraft:zombie_horse"),
                new Spawn(block(24,3,15),"minecraft:panda"),new Spawn(block(6,4,11),"minecraft:item_frame"));
        return actual.size()==expected.size() && expected.equals(new HashSet<>(actual));
    }

    @Override public BooleanSupplier survey(ServerLevel world, IslandPlan island, int exits) {
        return CaravanRoute.survey(this,island,exits,new CaravanProbe(world));
    }
}
