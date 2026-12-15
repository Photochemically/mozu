package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import net.minecraft.core.Direction;
import java.util.List;
import java.util.function.BooleanSupplier;

final class CaravanRoute {
    interface Probe extends InteriorSiteSearch.Probe {
        boolean originalChest(Cell p);
        boolean spruceStep(Cell p, Direction facing);
        boolean mangroveDoor(Cell p, Direction facing);
    }

    static BooleanSupplier survey(CaravanLayout cart, IslandPlan island, int exits, Probe world) {
        // Approach the outside chest from the west. Walk up two stairs to the other chest inside the wagon.
        if(!world.originalChest(cart.at(23,1,8)) || !world.originalChest(cart.at(4,3,11)))
            throw new IllegalStateException("Original unopened caravan loot chests required");
        var west=cart.rotation().rotate(Direction.WEST);
        if(!world.spruceStep(cart.at(10,1,14),west) || !world.spruceStep(cart.at(9,2,14),west)
                || !world.mangroveDoor(cart.at(8,3,14),west) || world.at(cart.at(8,2,14))!=Type.SUPPORT)
            throw new IllegalStateException("Caravan threshold changed");
        for(int step=0;step<2;step++)for(int y=2+step;y<=3+step;y++)
            if(world.at(cart.at(10-step,y,14))!=Type.AIR)throw new IllegalStateException("Blocked caravan stairs");
        for(int x=7;x>=5;x--) passage(world,cart.at(x,3,14));
        passage(world,cart.at(5,3,13));
        passage(world,cart.at(5,3,12));
        passage(world,cart.at(4,3,12));
        return new DryPerimeterRoute(island,exits,world,List.of(cart.at(22,1,8)),List.of(cart.at(11,1,14)))::step;
    }

    private static void passage(Probe world,Cell feet) {
        var floor=world.at(feet);
        if(world.at(feet.move(0,-1,0))!=Type.SUPPORT || (floor!=Type.AIR && floor!=Type.FLOOR_DECOR)
                || world.at(feet.move(0,1,0))!=Type.AIR)
            throw new IllegalStateException("Blocked wagon aisle at "+feet);
    }
}
