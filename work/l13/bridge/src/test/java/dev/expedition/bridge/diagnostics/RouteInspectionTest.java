package dev.expedition.bridge.diagnostics;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.PortalRecord.Site;
import java.util.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.diagnostics.RouteInspection.*;

class RouteInspectionTest {
    final Site exit=new Site("dimdoors:dungeon_pockets",10,4,9);
    final Site local=new Site(exit.dimension(),20,5,7);
    final PortalRecord room=new PortalRecord(new UUID(1,1),PortalKind.EXPLORATION,2,
            new Site("minecraft:overworld",21,65,-18),Long.MAX_VALUE-1);
    RouteInspectionTest(){
        room.reserve("test:room",new PortalRecord.Destination(exit.dimension(),12,
                new BlockBounds(0,0,0,32,32,32),exit));
        room.generationStarted();room.registerExit(exit);
        room.registerInternalLink(local,exit);room.generationComplete();
    }
    @Test void exactExitOwnerAndInternalOffsetAreIndependent(){
        var visited=new ArrayList<Site>();
        var rows=inspect(room,s->{
            visited.add(s);
            return exit.equals(s)?new Evidence(null,room.id(),null):new Evidence(null,null,exit);
        });
        assertEquals(List.of(exit,local),visited);
        assertEquals("EXIT",rows.get(0).getAsJsonObject().get("kind").getAsString());
        assertEquals("INTERNAL",rows.get(1).getAsJsonObject().get("kind").getAsString());
        for(var row:rows)assertEquals("MATCHED",row.getAsJsonObject().get("state").getAsString());
    }
    @Test void wrongOwnerAndCrossPocketReferenceAreNeverAccepted(){
        var rows=inspect(room,s->exit.equals(s)?new Evidence(null,new UUID(9,9),null):
                new Evidence(null,null,new Site(exit.dimension(),250,5,7)));
        for(var row:rows)assertEquals("WRONG_TARGET",row.getAsJsonObject().get("state").getAsString());
        var swapped=inspect(room,s->exit.equals(s)?new Evidence(null,null,local):new Evidence(null,room.id(),null));
        for(var row:swapped)assertEquals("WRONG_TARGET",row.getAsJsonObject().get("state").getAsString());
    }
    @Test void unloadedLazyMissingAndFailedInspectionsStaySeparate(){
        for(var missing:List.of(State.UNLOADED,State.NO_RESIDENT_RIFT,State.MISSING_BLOCK,State.OUT_OF_BOUNDS)){
            var rows=inspect(room,s->{
                if(s.equals(local))throw new ArithmeticException("overflow in relative reference");
                return Evidence.missing(missing);
            });
            assertEquals(missing.name(),rows.get(0).getAsJsonObject().get("state").getAsString());
            assertEquals("UNAVAILABLE",rows.get(1).getAsJsonObject().get("state").getAsString());
        }
    }
    @Test void issueSyntheticReportFromTheActualSerializerForOfflineComparison() throws Exception {
        var player=new UUID(2,2);
        room.entered(player);room.bindReturnAnchor(player,room.entrance());
        var ledger=new TravelLedger();
        var op=ledger.begin(player,room.id(),TravelRoute.EXPLORATION_EXIT,exit,room.entrance(),()->550);
        op.bindLanding(room.entrance());
        var report=StateAuditSnapshot.capture(List.of(room),ledger.operations());
        var row=report.getAsJsonArray("portals").get(0).getAsJsonObject();
        assertEquals(Long.toString(room.seed()),row.get("seedExact").getAsString());
        assertFalse(report.get("runtimeAcceptancePassed").getAsBoolean());
        report.addProperty("scope",room.id().toString());
        report.add("routeChecks",inspect(room,s->exit.equals(s)?new Evidence(null,room.id(),null):new Evidence(null,null,exit)));
        var folder=Files.createDirectories(Path.of("build","reports","l13-fixture"));
        Files.writeString(folder.resolve("synthetic.json"),report.toString());
    }
}
