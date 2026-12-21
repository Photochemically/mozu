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
        var fixture=new BuildingIntegrityTest();
        var entry=fixture.first;
        var ledger=fixture.ledger;var run=fixture.d;
        fixture.open(entry);fixture.gainSteel();
        entry.menuPath="slot";entry.menuOwner="PLAYER_SLOTS";
        var paper=OpeningGrant.Offer.of(entry.site.table(),"balance:paper","minecraft:paper",OpeningGrant.To.PLAYER,32,0);
        var bread=OpeningGrant.Offer.of(entry.site.table(),"balance:bread","minecraft:bread",OpeningGrant.To.PLAYER,1,40);
        var a=ledger.enqueue(entry,paper);var b=ledger.enqueue(entry,bread);
        var writing=ledger.start(entry,a,run,fixture.me,10);
        assertEquals(16,writing.permitted(Mode.SETTLE));ledger.end(entry,writing,16);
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
