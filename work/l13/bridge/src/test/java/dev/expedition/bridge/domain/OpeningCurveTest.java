package dev.expedition.bridge.domain;

import java.util.List;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.domain.BuildingBudget.*;
import static org.junit.jupiter.api.Assertions.*;

class OpeningCurveTest {
    private static final Usage LIMIT=limits(720*UNIT,5,15);
    private static final List<Line> DRAW=List.of(new Line(new Offer(Group.BULK,UNIT,0,0,false),64));
    @Test void firstFiveSitesMayUseMoreButCannotMintStockOrIgnoreRareLimits(){
        var paid=new Offer(Group.BULK,364*UNIT,0,0,false).charge(1);
        for(var map:List.of(KayraSite.TARGET,MiningSite.TARGET,FoundryBudget.START,AviarySite.TARGET,
                SkySite.RIDER.target,SkySite.CONQUEROR.target,SkySite.CHALLENGER.target)){
            var first=plan(DRAW,LIMIT,paid,4,1,150,map,1);
            assertEquals(44,first.kept()[0]);
            assertEquals(44,plan(DRAW,LIMIT,paid,4,1,150,map,5).kept()[0]);
            assertEquals(2,plan(DRAW,LIMIT,paid,4,1,150,map,6).kept()[0]);
            assertTrue(paid.plus(first.held()).fits(LIMIT));
            var luxury=List.of(new Line(new Offer(Group.GEAR,30*UNIT,0,0,false),6),new Line(Offer.BLOCK,1));
            assertArrayEquals(new int[]{2,0},plan(luxury,LIMIT,paid,4,1,150,map,2).kept());
        }
        assertEquals(2,plan(DRAW,LIMIT,paid,4,1,150,"dungeons_arise:shiraz_palace",1).kept()[0]);
    }
    @Test void noConsolationForReplaysOtherMapsAnySurvivingStackOrEmptyNativeRoll(){
        assertTrue(plan(DRAW,LIMIT,LIMIT,0,1,150,KayraSite.TARGET,6).consolation());
        assertFalse(plan(DRAW,LIMIT,LIMIT,0,1,150,KayraSite.TARGET).consolation());
        assertFalse(plan(DRAW,LIMIT,LIMIT,0,1,150,"other",8).consolation());
        assertFalse(plan(List.of(),LIMIT,LIMIT,0,1,150,MiningSite.TARGET,3).consolation());
        assertFalse(plan(List.of(new Line(Offer.PASS,1)),LIMIT,LIMIT,0,1,150,MiningSite.TARGET,3).consolation());
        assertFalse(plan(DRAW,LIMIT,Usage.ZERO,0,1,150,MiningSite.TARGET,3).consolation());
    }
}
