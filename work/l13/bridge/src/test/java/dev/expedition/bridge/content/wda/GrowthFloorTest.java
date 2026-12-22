package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.TechSupplies.Site;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static dev.expedition.bridge.content.wda.GemLedgerTest.*;
import static dev.expedition.bridge.content.wda.BuildingSettlementTest.SHARED;
import static dev.expedition.bridge.content.wda.TierCatalogTest.*;
import static org.junit.jupiter.api.Assertions.*;

class GrowthFloorTest {
    private GemLedger ledger=new GemLedger();
    private int serial;
    private static final Site NEXT=new Site(7,70,3,BRIDGE);
    private PortalRecord building(int tier,boolean bonus) {
        int id=++serial;
        var p=build(new UUID(0,id),tier,id,PortalKind.EXPLORATION,MON);
        var a=new GemLedger.Account(p,SHARED);
        if(tier>2)a.enableFloor();
        else assertThrows(IllegalStateException.class,a::enableFloor);
        assertTrue(a.stamp(p,S,17,new CompoundTag()));
        assertTrue(a.stamp(p,NEXT,18,new CompoundTag()));
        if(bonus)assertTrue(a.fund(BONUS));
        assertTrue(ledger.register(a));
        assertThrows(IllegalStateException.class,a::enableFloor);
        p.generationComplete();
        return p;
    }
    private GemLedger.Receipt fill(PortalRecord p,boolean second) {
        var c=ledger.open(p,second?NEXT:S,second?18:17,p.id(),0);
        c.accessed(second);
        var kept=c.hold(List.of(new Line(Offer.PASS,1)));
        c.finish(false,kept.held());
        return c;
    }
    private JsonObject report(PortalRecord p){return ledger.snapshot(p).getAsJsonObject("growthFloor");}
    private void reload() throws IOException {ledger=GemLedger.load(round(ledger.save(new CompoundTag())));}
    private static boolean unexpected(){throw new AssertionError("duplicate or unearned reward");}

    private String snapshot(PortalRecord p) {
        var root=dev.expedition.bridge.diagnostics.StateAuditSnapshot.capture(List.of(p),List.of());
        root.add("buildingLoot",ledger.snapshot(p));
        return root.toString();
    }
    void exportReceipts(Path dir) throws IOException {
        for(int i=1;i<=2;i++) {
            var p=building(5,false);
            fill(p,false).growth(2,27,()->true);
            Files.writeString(dir.resolve("growth-"+i+".json"),snapshot(p));
            reload();
            var stale=ledger.open(p,S,17,p.id(),0);
            assertTrue(stale.suppressReplay(new ArrayList<>(List.of("map"))));
            Files.writeString(dir.resolve("growth-"+i+"-reload.json"),snapshot(p));
        }
    }
    @Test void pilotIsStrictlyOptionalAndPricesArePinned() throws IOException {
        var doc=JsonParser.parseString(Files.readString(Path.of(
                "../loot-budget/tiers/growth-pack/data/expedition_bridge/expedition_tech/growth.json")));
        assertFalse(GrowthFloor.enabled(null,true));
        assertTrue(GrowthFloor.enabled(doc,true));
        assertThrows(IllegalArgumentException.class,()->GrowthFloor.enabled(doc,false));
        doc.getAsJsonObject().addProperty("extra",true);
        assertThrows(IllegalArgumentException.class,()->GrowthFloor.enabled(doc,true));
        for(int i=1;i<=2;i++) {
            assertSame(Offer.BLOCK,offer(i,GrowthFloor.ITEM));
            var p=building(i,false);
            fill(p,false).growth(4,27,GrowthFloorTest::unexpected);
            assertNull(report(p));
        }
        assertEquals(3,ledger.save(new CompoundTag()).getInt("Version"));
    }
    @Test void sharedFiveThreeTwoAcrossDistinctBuildingsAndRestarts() throws IOException {
        for(int tier=3;tier<=5;tier++) {
            int count=tier==3?5:tier==4?3:2;
            var calls=new AtomicInteger();
            for(int i=1;i<=count;i++) {
                var p=building(tier,false);
                reload();
                var c=fill(p,false);
                int prior=c.account.remainingUnits();
                c.growth(2,27,()->{
                    calls.incrementAndGet();
                    c.growth(2,27,GrowthFloorTest::unexpected);
                    return true;
                });
                assertEquals(i==count?792:0,prior-c.account.remainingUnits());
                reload();
                assertEquals(i==count?"PLACED":"DRY",report(p).get("state").getAsString());
                fill(p,true).growth(3,27,GrowthFloorTest::unexpected);
                assertEquals(i==count?1:0,calls.get());
            }
        }
    }
    @Test void fullEmptyAndLastReservedSlotWaitForAnotherSignedBox() throws IOException {
        for(int free:List.of(0,1,27)) {
            var p=building(5,true);
            fill(p,false).growth(free,27,GrowthFloorTest::unexpected);
            reload();
            assertEquals("ARMED",report(p).get("state").getAsString());
            fill(p,true).growth(1,27,()->true);
            assertEquals(7,report(p).getAsJsonObject("site").get("x").getAsInt());
        }
    }
    @Test void replayCannotKeepUnpricedGoodsOrAdvanceCredit() {
        var p=building(4,false);
        var items=new ArrayList<>(List.of("unpriced","map","gem"));
        assertNull(ledger.open(p,S,19,p.id(),0));
        var first=fill(p,false);
        assertFalse(first.suppressReplay(items));assertEquals(3,items.size());
        first.growth(2,27,GrowthFloorTest::unexpected);
        var replay=ledger.open(p,S,17,p.id(),0);
        assertTrue(replay.suppressReplay(items));assertTrue(items.isEmpty());
        replay.growth(1,27,GrowthFloorTest::unexpected);
        assertEquals(35,report(p).get("after").getAsInt());
        var legacy=stage(3);issue(ledger,legacy,1);
        ledger.open(legacy,site(0),17,legacy.id(),0).finish(false);
        assertFalse(ledger.open(legacy,site(0),17,legacy.id(),0).suppressReplay(List.of("old")));
    }
    @Test void uncertainWritesStayHeldAcrossResavesAndDoNotReplay() throws IOException {
        fill(building(4,false),false).growth(3,27,GrowthFloorTest::unexpected);
        fill(building(3,false),false).growth(3,27,GrowthFloorTest::unexpected);
        var p=building(5,false);
        var c=fill(p,false);
        var saved=new CompoundTag();
        assertThrows(IllegalStateException.class,()->c.growth(2,27,()->{
            ledger.save(saved);
            throw new IllegalStateException("write interrupted");
        }));
        ledger=GemLedger.load(round(saved));
        reload();
        assertEquals("HELD",report(p).get("state").getAsString());
        assertEquals(792,ledger.snapshot(p).get("goods36").getAsInt());
        fill(p,true).growth(2,27,GrowthFloorTest::unexpected);
    }
    @Test void spentAndLaterBoxesAreProtectedAndOnlyOneGateSlotIsReleased() {
        var limits=BuildingBudget.limits(25*36,5,0);
        assertEquals(1,GrowthFloor.allowOne(limits).growth());
        assertTrue(GrowthFloor.affordable(5,limits,Usage.ZERO,0,BRIDGE,0,MON));
        assertFalse(GrowthFloor.affordable(5,limits,Usage.ZERO,4,BRIDGE,0,MON));
        assertFalse(GrowthFloor.affordable(5,limits,Usage.ZERO,0,BRIDGE,50,MON));
        assertThrows(IllegalArgumentException.class,()->GrowthFloor.next(2,1,99,0,false));
        var prior=GrowthFloor.next(3,4,95,0,true);
        assertEquals(0,prior.after());assertFalse(prior.charged());
    }
    @Test void oldSettlementTablesParticipateOnlyOnExplicitNewAccounts() throws IOException {
        var targets=Map.of(TOWERS,ROOT,PALACE,"dungeons_arise:chests/shiraz_palace/shiraz_palace_elite");
        for(var target:List.of(TOWERS,PALACE)) {
            var p=build(new UUID(9,++serial),5,serial,PortalKind.EXPLORATION,target);
            var a=new GemLedger.Account(p,SHARED);
            var site=new Site(6,70,3,targets.get(target));
            assertFalse(a.extended);
            a.enableFloor();
            assertTrue(a.stamp(p,site,7,new CompoundTag()));
            assertTrue(ledger.register(a));p.generationComplete();
            var c=ledger.open(p,site,7,p.id(),0);
            c.hold(List.of(new Line(Offer.PASS,1)));
            c.finish(false);
            c.growth(3,27,()->true);
            reload();
            assertEquals(target.equals(TOWERS)?"DRY":"PLACED",report(p).get("state").getAsString());
            var items=new ArrayList<>(List.of("unknown"));
            assertTrue(ledger.open(p,site,7,p.id(),0).suppressReplay(items));
            assertTrue(items.isEmpty());
        }
    }
    @Test void aConfirmedNativeGrowthItemResetsAnOtherwiseDueAward() throws IOException {
        fill(building(5,false),false).growth(3,27,GrowthFloorTest::unexpected);
        for(int i=0;i<60;i++) {
            var p=build(new UUID(2,i),5,100+i,PortalKind.EXPLORATION,MON,i);
            var a=new GemLedger.Account(p,SHARED);
            a.enableFloor();assertTrue(a.stamp(p,S,17,new CompoundTag()));
            assertTrue(ledger.register(a));p.generationComplete();
            var c=ledger.open(p,S,17,p.id(),0);
            var plan=c.hold(List.of(new Line(offer(5,"silentgear:crimson_steel_ingot"),1)));
            c.finish(false,plan.held());
            if(plan.held().growth()==0)continue;
            c.growth(0,27,GrowthFloorTest::unexpected);
            reload();
            assertEquals("EXISTING",report(p).get("state").getAsString());
            assertEquals(0,report(p).get("after").getAsInt());
            assertEquals(0,report(p).get("debit36").getAsInt());
            return;
        }
        fail("no seed admitted a native growth item");
    }
    @Test void alteredOrderMissingReceiptAndForgedDebitAreRejected() {
        for(int i=0;i<4;i++) {
            ledger=new GemLedger();
            fill(building(5,false),false).growth(3,27,GrowthFloorTest::unexpected);
            fill(building(5,false),false).growth(3,27,()->true);
            var n=ledger.save(new CompoundTag());
            var entries=n.getList("Accounts",Tag.TAG_COMPOUND);
            var latest=entries.getCompound(0);
            if(latest.getCompound("Growth").getInt("Order")!=2)latest=entries.getCompound(1);
            switch(i) {
                case 0 -> latest.remove("Growth");
                case 1 -> latest.getCompound("Growth").putInt("Order",1);
                case 2 -> latest.getList("Sites",Tag.TAG_COMPOUND).getCompound(0).putIntArray("Goods",Usage.ZERO.fields());
                case 3 -> n.putInt("GrowthCredit",42);
            }
            assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        }
    }
}
