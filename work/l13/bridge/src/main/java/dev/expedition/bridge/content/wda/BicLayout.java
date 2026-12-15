package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BicPilot;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import java.util.List;

/** A single rigid piece, with every original entity accounted for at placement. */
interface BicLayout extends PerimeterLayout {
    record Spawn(BlockPos feet,String id) {}
    BlockPos origin();
    Rotation rotation();
    boolean matchesEntities(List<Spawn> actual);

    default BlockPos block(int x,int y,int z) { return new BlockPos(x,y,z).rotate(rotation()).offset(origin()); }
    default Cell at(int x,int y,int z) {
        var p=block(x,y,z);
        return new Cell(p.getX(),p.getY(),p.getZ());
    }

    static WdaTemplatePiece root(BicPilot pilot,List<WdaTemplatePiece> pieces,WdaStructurePlanner.Environment environment) {
        var env=BicPilot.ENVIRONMENT;
        if(pieces.size()!=1 || !environment.equals(new WdaStructurePlanner.Environment(env.firstFreeY(),
                env.padding(),env.rim(),env.foundationDepth(),env.surface())))
            throw new IllegalArgumentException("Expected one original "+pilot+" on its grass island");
        var root=pieces.get(0);
        if(!pilot.template.equals(root.id()) || root.terrainMatching() || root.origin().getY()+1!=env.firstFreeY())
            throw new IllegalArgumentException("Missing rigid "+pilot+" floor at surface height");
        return root;
    }
}
