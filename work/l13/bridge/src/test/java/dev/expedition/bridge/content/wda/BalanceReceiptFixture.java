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
        var fixture=new BuildingIntegrityTest();fixture.d.scale=fixture.first.scale=fixture.second.scale=3;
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
        r.add(new RewardReceipts.Event(a,RewardReceipts.Action.BELT,0,8,null,null,null,
                new GroundTrail.Motion(1,0,4,0,"minecraft:the_nether")));
        r.withdraw(r.trail.onBelt(1),new GroundTrail.Intake("minecraft:the_nether",4,3,1),
                RewardReceipts.Action.BELT_FUNNEL,null,8);
        id=java.util.UUID.randomUUID();
        r.add(new RewardReceipts.Event(a,RewardReceipts.Action.EJECT,0,8,null,id,null,
                new GroundTrail.Motion(1,0,3,0,"minecraft:the_nether")));
        GroundTrailTest.take(r,id,2,RewardReceipts.Action.HOPPER,null,8);
        GroundTrailTest.take(r,id,1,RewardReceipts.Action.HOPPER,null,9);
        r.add(new RewardReceipts.Event(b2,RewardReceipts.Action.DISPATCH,0,9,null,null,null,
                new GroundTrail.Motion(r.size(),0,1,0,"minecraft:the_nether"),
                new GroundTrail.Intake("minecraft:the_nether",1,0,1)));
        id=java.util.UUID.randomUUID();
        r.add(new RewardReceipts.Event(b2,RewardReceipts.Action.EJECT,0,9,null,id,null,
                new GroundTrail.Motion(1,0,1,0,"minecraft:the_nether")));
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
        // Continue the original run with a real one-point archaeology
        // source. This exercises attribution, not the recipe's in-game rate.
        String root="minecraft:archaeology/trail_ruins_common",clay="minecraft:clay";
        var data=java.util.List.of(new SideRewards.Line(clay,1,SideRewards.base(root,clay),false));
        var nonce=java.util.UUID.randomUUID();
        int parent=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SELECTED,data,0,1,nonce));
        int sample=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SPAWNED,data,parent,0,null));
        var clayRef=new RewardReceipts.Ref(sample,0);
        r.add(RewardReceiptTest.ground(clayRef,clay,java.util.UUID.randomUUID()));
        int drop=r.size(),copy=drop+2,product=drop+3;
        r.add(GroundTrailTest.travelBelt(clayRef,RewardReceipts.Action.BELT,drop,0,1,0,null));
        r.add(GroundTrailTest.travelBelt(clayRef,RewardReceipts.Action.SWITCH,drop,copy,1,0,null));
        r.add(GroundTrailTest.travelBelt(clayRef,RewardReceipts.Action.PROCESS,copy,product,1,0,
                GroundTrailTest.product("minecraft:terracotta")));
        var output=java.util.UUID.randomUUID();
        GroundTrailTest.eject(r,clayRef,product,1,output);
        GroundTrailTest.take(r,output,1,RewardReceipts.Action.PICKUP,fixture.friend,90);
        assertEquals(36,r.earned(fixture.friend,0,r.size()));assertEquals(720,r.earned(fixture.me,0,r.size()));
        Files.writeString(dir.resolve("converted.json"),export(run,ledger));
        restored=DiscoveryJournal.load(fixture.journal.save(new CompoundTag())).unfinished();
        restored.reconcile(loaded);
        Files.writeString(dir.resolve("converted-reload.json"),export(restored,loaded));
        guarded(dir,3);
        guarded(Files.createDirectories(dir.resolve("opening")),4);
    }
    // An empty 12-site bastion makes the effect of borrowing observable:
    // compare a blocked claim to a one-point advance, then release capacity.
    private static void guarded(Path dir,int scale) throws IOException {
        var run=new BuildingDiscovery(BuildingPoolTest.N,Mode.SETTLE);
        run.witnessed=true;run.balanced=true;run.scale=scale;
        var journal=new DiscoveryJournal();journal.start(run);
        var ledger=new ExteriorLedger();
        var sites=new java.util.ArrayList<BuildingDiscovery.Stamp>();
        for(int i=0;i<12;i++){
            long p=new net.minecraft.core.BlockPos(-16+i,64,64).asLong();
            var site=new Site(run.host,"b:"+p,"chest",BuildingPoolTest.V+"bastion_other",4100+i);
            sites.add(new BuildingDiscovery.Stamp(site,p));
        }
        run.capture(sites.get(0).chunk(),sites,0);
        run.tick(10,stamp->{
            var pool=ledger.enroll(BuildingPoolTest.CASTLE,sites.stream().map(s->new Member(s.site(),0)).toList(),run.mode,run.id);
            for(var e:pool.entries){e.balanced=true;e.scale=scale;}
            run.signed(pool);return sites;
        });
        var who=java.util.UUID.randomUUID();
        var first=ledger.get(sites.get(0).site().key());
        openEmpty(ledger,first);
        first.menuPath="slot";first.menuOwner="PLAYER_SLOTS";
        var paper=ledger.enqueue(first,OpeningGrant.Offer.of(first.site.table(),"balance:paper","minecraft:paper",OpeningGrant.To.PLAYER,32,0));
        var bread=ledger.enqueue(first,OpeningGrant.Offer.of(first.site.table(),"balance:bread","minecraft:bread",OpeningGrant.To.PLAYER,1,40));
        var offered=ledger.start(first,paper,run,who,12);
        if(scale==3)assertEquals(OpeningGrant.State.CAPPED,offered.state());
        else{
            assertEquals(1,offered.permitted(Mode.SETTLE));
            // Crash window: the pending amount must remain reserved. Never
            // use a restore to turn an uncertain claim into another opener.
            var during=ledger.save(new CompoundTag());
            var uncertain=ExteriorLedger.load(during.copy());
            var held=uncertain.get(first.site.key());
            assertEquals(OpeningGrant.State.UNCERTAIN,held.deliveries.get("balance:paper").state());
            assertEquals(36,held.openingDebit());assertFalse(FutureReserve.measure(held).opener());
            var proof=during.getList("Entries",10).getCompound(0).getList("Shared",10).getCompound(0);
            proof.getCompound("Reserve").remove("Opener");
            assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(during));
            ledger.end(first,offered,1);
            assertEquals(36,first.openingDebit());
            assertFalse(FutureReserve.measure(first).opener());
        }
        Files.writeString(dir.resolve("guard.json"),export(run,ledger));
        for(var s:sites.subList(1,sites.size()))openEmpty(ledger,ledger.get(s.site().key()));
        var delayed=ledger.start(first,bread,run,who,52);
        assertEquals(1,delayed.permitted(Mode.SETTLE));ledger.end(first,delayed,1);
        Files.writeString(dir.resolve("released.json"),export(run,ledger));
        if(scale==4){
            var n=ledger.save(new CompoundTag());
            assertEquals(7,n.getInt("Version"));assertEquals(12,n.getInt("StarterCount"));
            assertEquals(5,journal.save(new CompoundTag()).getInt("Version"));
            n.remove("StarterCount");
            assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(n));
        }
        var restored=DiscoveryJournal.load(journal.save(new CompoundTag())).unfinished();
        var loaded=ExteriorLedger.load(ledger.save(new CompoundTag()));
        restored.reconcile(loaded);
        Files.writeString(dir.resolve("guarded-reload.json"),export(restored,loaded));
    }
    private static void openEmpty(ExteriorLedger ledger,Entry entry){
        ExteriorCompatTest.open(ledger,entry,true,java.util.List.of());
        ledger.completeMenu(entry,LateEvidence.empty(LateEvidence.Status.CLEAN));
    }
}
