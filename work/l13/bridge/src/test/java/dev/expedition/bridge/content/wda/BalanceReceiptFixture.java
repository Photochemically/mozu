package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import net.minecraft.nbt.CompoundTag;
import java.io.IOException;
import java.nio.file.*;
import static dev.expedition.bridge.content.wda.ExteriorLedger.*;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic sides of a save/reload pair. No game, user save, player identity or item tag is exported. */
public final class BalanceReceiptFixture {
    private BalanceReceiptFixture(){}
    private static String export(BuildingDiscovery run, ExteriorLedger ledger){
        var out=new JsonObject();out.addProperty("scope","all_instances");
        out.add("buildingDiscovery",run.report());
        var rows=new JsonArray();ledger.append(rows);out.add("exteriorLoot",rows);
        var physical=new JsonArray();
        for(var entry:ledger.entries()){
            var row=new JsonObject();row.addProperty("sample",entry.label());
            var site=entry.site;
            var observed=entry.pending()?site:new Site(site.host(),site.key(),site.kind(),"",0);
            var finding=ExteriorIntegrity.compare(entry,observed,entry.pending()?entry.ticket:null);
            row.addProperty("finding",finding.name());physical.add(row);
        }
        out.add("exteriorIntegrity",physical);
        return out.toString();
    }
    public static void main(String[] args) throws IOException {
        var dir=Files.createDirectories(Path.of(args[0]));
        var fixture=new BuildingIntegrityTest();fixture.enableScale();
        var entry=fixture.first;
        var ledger=fixture.ledger;var run=fixture.d;
        fixture.open(entry);
        // Use the fixture's own session, so the whole chain survives journal restoration.
        var r=run.rewards.receipts;
        var a=RewardReceiptTest.line(run,RewardReceiptTest.GIFT,RewardReceiptTest.ITEM,2,720);
        var b2=RewardReceiptTest.line(run,RewardReceiptTest.GIFT,RewardReceiptTest.ITEM,2,720);
        var id=java.util.UUID.randomUUID();
        r.add(RewardReceiptTest.ground(a,RewardReceiptTest.ITEM,id));
        r.add(RewardReceiptTest.ground(b2,RewardReceiptTest.ITEM,java.util.UUID.randomUUID()));
        r.add(new RewardReceipts.Event(a,RewardReceipts.Action.MERGE,0,7,null,id,null,
                new GroundTrail.Motion(2,1,2,2,run.host)));
        r.add(new RewardReceipts.Event(a,RewardReceipts.Action.TRAVEL,0,8,null,id,null,
                new GroundTrail.Motion(1,0,4,0,"minecraft:the_nether")));
        GroundTrailTest.take(r,id,3,RewardReceipts.Action.HOPPER,null,8);
        GroundTrailTest.take(r,id,1,RewardReceipts.Action.PICKUP,fixture.me,9);
        assertEquals(720,r.earned(fixture.me,0,r.size()));
        entry.menuPath="slot";entry.menuOwner="PLAYER_SLOTS";
        var paper=OpeningGrant.Offer.of(entry.site.table(),"balance:paper","minecraft:paper",OpeningGrant.To.PLAYER,32,0);
        var bread=OpeningGrant.Offer.of(entry.site.table(),"balance:bread","minecraft:bread",OpeningGrant.To.PLAYER,1,40);
        var requestedPaper=ledger.enqueue(entry,paper);var b=ledger.enqueue(entry,bread);
        var writing=ledger.start(entry,requestedPaper,run,fixture.me,10);
        assertEquals(1,writing.permitted(Mode.SETTLE));ledger.end(entry,writing,1);
        assertEquals(OpeningGrant.State.CAPPED,ledger.start(entry,b,run,fixture.me,50).state());
        var before=export(run,ledger);
        assertFalse(before.contains(fixture.me.toString()));
        var restored=DiscoveryJournal.load(fixture.journal.save(new CompoundTag())).unfinished();
        var loaded=ExteriorLedger.load(ledger.save(new CompoundTag()));
        restored.reconcile(loaded);assertTrue(restored.paused());
        Files.writeString(dir.resolve("paid.json"),before);
        Files.writeString(dir.resolve("restored.json"),export(restored,loaded));
    }
}
