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
        new GrowthFloorTest().exportReceipts(dir);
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
        // Separate test pack fixture, not a native Create recipe.
        nonce=java.util.UUID.randomUUID();
        parent=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SELECTED,data,0,1,nonce));
        sample=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SPAWNED,data,parent,0,null));
        var raw=new RewardReceipts.Ref(sample,0);
        r.add(RewardReceiptTest.ground(raw,clay,java.util.UUID.randomUUID()));
        int start=r.size(),batch=start+3;
        r.add(GroundTrailTest.travelBelt(raw,RewardReceipts.Action.BELT,start,0,1,0,null));
        r.add(GroundTrailTest.travelBelt(raw,RewardReceipts.Action.FEED,start,batch-1,1,0,null));
        var plan=new YieldPlan(java.util.List.of(
                new YieldPlan.Output(GroundTrailTest.product("minecraft:brick"),4),
                new YieldPlan.Output(GroundTrailTest.product("minecraft:flint"),3)));
        r.add(GroundTrailTest.travelBelt(raw,RewardReceipts.Action.YIELD,batch-1,batch,1,0,plan.save()));
        var bricks=new RewardReceipts.Ref(raw.sample(),0,batch);
        var flint=new RewardReceipts.Ref(raw.sample(),0,batch+RewardReceipts.MAX);
        int ride=r.size()+1;
        r.add(GroundTrailTest.travelBelt(bricks,RewardReceipts.Action.SWITCH,batch,ride,4,0,null));
        r.add(GroundTrailTest.travelBelt(flint,RewardReceipts.Action.SWITCH,batch+RewardReceipts.MAX,ride+1,3,0,null));
        var second=new BeltStamp(run.id,run.epoch(),run.host,420,1,ride+1,r.size(),flint,3);
        var proof=new BeltStamp(run.id,run.epoch(),run.host,420,0,ride,r.size(),bricks,4);
        run.pause();
        Files.writeString(dir.resolve("split-belt.json"),export(run,ledger));
        var db=DiscoveryJournal.load(fixture.journal.save(new CompoundTag()));
        var next=db.unfinished();next.reconcile(loaded);next.resume();
        var joined=BeltStamp.read(proof.save()).consume(next,next.host,420,101);
        assertNotNull(joined);assertNull(proof.consume(next,next.host,420,102));
        var joinedSecond=BeltStamp.read(second.save()).consume(next,next.host,420,101);
        assertNotNull(joinedSecond);
        var book=next.rewards.receipts;
        int first=book.size()+1;
        book.add(GroundTrailTest.travelBelt(bricks,RewardReceipts.Action.DIVERT,joined.number(),first,1,3,null));
        book.add(GroundTrailTest.travelBelt(bricks,RewardReceipts.Action.DIVERT,joined.number(),first+1,3,0,null));
        var part=new RewardReceipts.Ref(raw.sample(),0,first);
        var one=java.util.UUID.randomUUID();GroundTrailTest.eject(book,part,first,1,one);
        GroundTrailTest.take(book,one,1,RewardReceipts.Action.PICKUP,fixture.friend,120);
        var three=java.util.UUID.randomUUID();GroundTrailTest.eject(book,bricks,first+1,3,three);
        GroundTrailTest.take(book,three,3,RewardReceipts.Action.PICKUP,fixture.me,121);
        var rest=java.util.UUID.randomUUID();GroundTrailTest.eject(book,flint,joinedSecond.number(),3,rest);
        GroundTrailTest.take(book,rest,3,RewardReceipts.Action.PICKUP,fixture.friend,122);
        assertEquals(36+21,book.earned(fixture.friend,0,book.size()));
        assertEquals(720+15,book.earned(fixture.me,0,book.size()));
        Files.writeString(dir.resolve("split-paid.json"),export(next,loaded));
        var again=DiscoveryJournal.load(db.save(new CompoundTag())).unfinished();again.reconcile(loaded);
        assertEquals(book.report(),again.rewards.receipts.report());
        Files.writeString(dir.resolve("split-reloaded.json"),export(again,loaded));
        basin(dir,BuildingDiscovery.restore(again.checkpoint()),loaded,fixture.me);
        freight(dir,BuildingDiscovery.restore(again.checkpoint()),loaded,fixture.me);
        flow(dir,BuildingDiscovery.restore(again.checkpoint()),loaded,fixture.me);
        cycles(dir,BuildingDiscovery.restore(again.checkpoint()),loaded);
        partial(dir,BuildingDiscovery.restore(again.checkpoint()),loaded);
        pumped(dir,BuildingDiscovery.restore(again.checkpoint()),loaded,fixture.me,false);
        pumped(dir,BuildingDiscovery.restore(again.checkpoint()),loaded,fixture.me,true);
        fired(dir,BuildingDiscovery.restore(again.checkpoint()),loaded,fixture.me);
        machines(dir,again,loaded,fixture.me,fixture.friend);
        guarded(dir,3);
        guarded(Files.createDirectories(dir.resolve("opening")),4);
    }
    // Two separate drops per dye. Join each pair before the first roll, then
    // split the same finished stack three ways, with one full hopper proof.
    private static void freight(Path dir,BuildingDiscovery run,ExteriorLedger ledger,java.util.UUID me) throws IOException{
        run.reconcile(ledger);run.resume();
        var r=run.rewards.receipts;
        String root="minecraft:archaeology/trail_ruins_common";
        var inputs=new java.util.ArrayList<MixPlan.Debit>();
        for(String item:java.util.List.of("minecraft:blue_dye","minecraft:white_dye")){
            int slot=0;
            for(int i=0;i<2;i++){
                var data=java.util.List.of(new SideRewards.Line(item,1,SideRewards.base(root,item),false));
                int p=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SELECTED,data,0,1,java.util.UUID.randomUUID()));
                int sample=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SPAWNED,data,p,0,null));
                var ref=new RewardReceipts.Ref(sample,0);
                r.add(RewardReceiptTest.ground(ref,item,java.util.UUID.randomUUID()));
                int id=r.size();
                r.add(GroundTrailTest.travelBelt(ref,i==0?RewardReceipts.Action.BASIN:RewardReceipts.Action.JOIN,id,slot,1,i,null));
                slot=i==0?id:r.size();
            }
            inputs.add(new MixPlan.Debit(slot,1));
        }
        int prior=0;
        for(int round=0;round<2;round++){
            var out=new YieldPlan(java.util.List.of(new YieldPlan.Output(GroundTrailTest.product("minecraft:light_blue_dye"),2)));
            var mix=new MixPlan(inputs,out,java.util.List.of(prior));
            int first=inputs.get(0).bundle();
            prior=r.size()+1;
            r.add(GroundTrailTest.travelBelt(r.trail.onBelt(first).ref(),RewardReceipts.Action.MIX,first,prior,1,1-round,mix.save()));
        }
        var ref=r.trail.onBelt(prior).ref();
        var id=java.util.UUID.randomUUID();
        r.add(new RewardReceipts.Event(ref,RewardReceipts.Action.DRAW_IE,0,230,null,id,null,
                new GroundTrail.Motion(prior,r.size()+1,1,3,run.host)));
        var pulled=r.ground(id);
        r.withdraw(pulled,new GroundTrail.Intake(run.host,1,0,1),RewardReceipts.Action.HOPPER,null,231);
        int load=r.size();
        r.withdraw(r.trail.onBelt(prior),new GroundTrail.Intake(run.host,3,2,1),RewardReceipts.Action.PULL,null,232);
        var manifest=new DrainPlan(java.util.List.of(load,r.size()),2);
        r.add(new RewardReceipts.Event(pulled.ref(),RewardReceipts.Action.DRAIN,0,233,null,null,manifest.save(),null,
                new GroundTrail.Intake(run.host,4,0,4)));
        var other=java.util.UUID.randomUUID();
        r.add(new RewardReceipts.Event(ref,RewardReceipts.Action.DRAW_CREATE,0,234,null,other,null,
                new GroundTrail.Motion(prior,r.size()+1,2,0,run.host)));
        r.withdraw(r.ground(other),new GroundTrail.Intake(run.host,2,0,2),RewardReceipts.Action.PICKUP,me,235);
        Files.writeString(dir.resolve("freight-paid.json"),export(run,ledger));
        run.pause();var reload=BuildingDiscovery.restore(run.checkpoint());reload.reconcile(ledger);
        assertEquals(r.report(),reload.rewards.receipts.report());
        Files.writeString(dir.resolve("freight-reloaded.json"),export(reload,ledger));
    }
    // Mirror the two shapeless rolls in the field protocol. No Create or world is booted here.
    private static void basin(Path dir,BuildingDiscovery run,ExteriorLedger ledger,java.util.UUID me) throws IOException {
        run.reconcile(ledger);run.resume();
        var book=run.rewards.receipts;
        String root="minecraft:archaeology/trail_ruins_common";
        int prior=0;
        for(int round=0;round<2;round++){
            var debits=new java.util.ArrayList<MixPlan.Debit>();
            for(String item:java.util.List.of("minecraft:blue_dye","minecraft:white_dye")){
                var data=java.util.List.of(new SideRewards.Line(item,1,SideRewards.base(root,item),false));
                int p=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SELECTED,data,0,1,java.util.UUID.randomUUID()));
                int sample=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SPAWNED,data,p,0,null));
                var ref=new RewardReceipts.Ref(sample,0);
                book.add(RewardReceiptTest.ground(ref,item,java.util.UUID.randomUUID()));
                int id=book.size();
                book.add(GroundTrailTest.travelBelt(ref,RewardReceipts.Action.BASIN,id,0,1,0,null));
                debits.add(new MixPlan.Debit(id,1));
            }
            var output=new YieldPlan(java.util.List.of(new YieldPlan.Output(GroundTrailTest.product("minecraft:light_blue_dye"),2)));
            var mix=new MixPlan(debits,output,java.util.List.of(prior));
            int first=debits.get(0).bundle();
            prior=book.size()+1;
            book.add(GroundTrailTest.travelBelt(book.trail.onBelt(first).ref(),RewardReceipts.Action.MIX,first,prior,1,0,mix.save()));
        }
        var stack=book.trail.onBelt(prior);
        assertEquals(4,book.trail.count(stack));
        var ticket=new BeltStamp(run.id,run.epoch(),run.host,400,0,prior,book.size(),stack.ref(),4);
        var tags=new net.minecraft.nbt.ListTag();
        tags.add(new MachineStamp(MachineStamp.Bank.BASIN_OUT,ticket).save());
        run.pause();Files.writeString(dir.resolve("basin-paused.json"),export(run,ledger));
        var next=BuildingDiscovery.restore(run.checkpoint());next.reconcile(ledger);next.resume();
        var r=next.rewards.receipts;
        var stamp=MachineStamp.read(tags,java.util.Set.of(MachineStamp.Bank.BASIN_OUT)).get(0);
        var live=stamp.ticket().consume(next,next.host,400,218,stamp.bank().resume());assertNotNull(live);
        assertNull(stamp.ticket().consume(next,next.host,400,219,stamp.bank().resume()));
        r.withdraw(live,new GroundTrail.Intake(run.host,4,3,1),RewardReceipts.Action.PULL,null,220);
        assertEquals(735,r.earned(me,0,r.size()));
        r.withdraw(r.trail.onBelt(live.number()),new GroundTrail.Intake(run.host,3,0,3),RewardReceipts.Action.COLLECT,me,221);
        assertEquals(789,r.earned(me,0,r.size()));
        Files.writeString(dir.resolve("basin-paid.json"),export(next,ledger));
        next.pause();var reload=BuildingDiscovery.restore(next.checkpoint());reload.reconcile(ledger);
        assertEquals(r.report(),reload.rewards.receipts.report());
        Files.writeString(dir.resolve("basin-reloaded.json"),export(reload,ledger));
    }
    // Independent of the dry recipe. Keep the old golden pair replayable.
    private static void flow(Path dir,BuildingDiscovery run,ExteriorLedger ledger,java.util.UUID me) throws IOException {
        run.reconcile(ledger);run.resume();
        var book=run.rewards.receipts;
        String root="minecraft:archaeology/trail_ruins_common";
        for(String item:java.util.List.of("minecraft:wheat","minecraft:clay")){
            var data=java.util.List.of(new SideRewards.Line(item,1,SideRewards.base(root,item),false));
            int p=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SELECTED,data,0,1,java.util.UUID.randomUUID()));
            int sample=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SPAWNED,data,p,0,null));
            var source=new RewardReceipts.Ref(sample,0);
            var uuid=java.util.UUID.randomUUID();
            book.add(RewardReceiptTest.ground(source,item,uuid));
            int id=book.size();
            var one=new GroundTrail.Intake(run.host,1,0,1);
            if(item.equals("minecraft:clay")){
                book.withdraw(book.ground(uuid),one,RewardReceipts.Action.HOPPER,null,306);
                var split=new DrainPlan(java.util.List.of(book.size()),2,java.util.List.of(1,2));
                book.add(new RewardReceipts.Event(source,RewardReceipts.Action.DRAIN,0,307,null,null,split.save(),null,
                        new GroundTrail.Intake(run.host,3,0,3)));
                continue;
            }
            book.add(GroundTrailTest.travelBelt(source,RewardReceipts.Action.MILL,id,0,1,0,null));
            var flour=new YieldPlan(java.util.List.of(new YieldPlan.Output(GroundTrailTest.product("create:wheat_flour"),1)));
            book.add(GroundTrailTest.travelBelt(source,RewardReceipts.Action.GRIND,id,id+2,1,0,flour.save()));
            var ground=book.trail.onBelt(id+2);
            book.withdraw(ground,one,RewardReceipts.Action.PULL,null,290);
            book.add(new RewardReceipts.Event(ground.ref(),RewardReceipts.Action.RELAY,0,291,null,null,null,
                    new GroundTrail.Motion(id+3,id+4,1,0,run.host),one));
            var powder=book.trail.onBelt(id+4).ref();
            book.add(new RewardReceipts.Event(powder,RewardReceipts.Action.EJECT,0,292,null,java.util.UUID.randomUUID(),null,
                    new GroundTrail.Motion(id+4,0,1,0,run.host)));
            book.add(GroundTrailTest.travelBelt(powder,RewardReceipts.Action.BASIN,id+4,0,1,0,null));
            var dough=new YieldPlan(java.util.List.of(new YieldPlan.Output(GroundTrailTest.product("create:dough"),1)));
            var mix=new MixPlan(java.util.List.of(new MixPlan.Debit(id+4,1)),dough,java.util.List.of(0),true);
            int output=book.size()+1;
            book.add(GroundTrailTest.travelBelt(powder,RewardReceipts.Action.MIX,id+4,output,1,0,mix.save()));
            var finished=book.trail.onBelt(output);
            book.withdraw(finished,one,RewardReceipts.Action.PULL,null,301);
            book.add(new RewardReceipts.Event(finished.ref(),RewardReceipts.Action.RELAY,0,302,null,null,null,
                    new GroundTrail.Motion(output+1,output+2,1,0,run.host),one));
            var dropped=java.util.UUID.randomUUID();
            book.add(new RewardReceipts.Event(book.trail.onBelt(output+2).ref(),RewardReceipts.Action.EJECT,0,303,null,dropped,null,
                    new GroundTrail.Motion(output+2,0,1,0,run.host)));
            book.withdraw(book.ground(dropped),one,RewardReceipts.Action.PICKUP,me,304);
        }
        Files.writeString(dir.resolve("flow-paid.json"),export(run,ledger));
        run.pause();var reload=BuildingDiscovery.restore(run.checkpoint());reload.reconcile(ledger);
        assertEquals(book.report(),reload.rewards.receipts.report());
        Files.writeString(dir.resolve("flow-reloaded.json"),export(reload,ledger));
    }
    private static void cycles(Path dir,BuildingDiscovery run,ExteriorLedger ledger) throws IOException {
        run.reconcile(ledger);run.resume();
        LiquidJournalTest.sample(run.liquids);
        Files.writeString(dir.resolve("cycles-paid.json"),export(run,ledger));
        run.pause();var again=BuildingDiscovery.restore(run.checkpoint());again.reconcile(ledger);
        Files.writeString(dir.resolve("cycles-reloaded.json"),export(again,ledger));
    }
    private static void partial(Path dir,BuildingDiscovery run,ExteriorLedger ledger) throws IOException {
        run.reconcile(ledger);run.resume();
        var book=run.rewards.receipts;
        String root="minecraft:archaeology/trail_ruins_common",item="minecraft:clay";
        var data=java.util.List.of(new SideRewards.Line(item,1,SideRewards.base(root,item),false));
        int p=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SELECTED,data,0,1,java.util.UUID.randomUUID()));
        int sample=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SPAWNED,data,p,0,null));
        var source=new RewardReceipts.Ref(sample,0);var uuid=java.util.UUID.randomUUID();
        book.add(RewardReceiptTest.ground(source,item,uuid));
        book.withdraw(book.ground(uuid),new GroundTrail.Intake(run.host,1,0,1),RewardReceipts.Action.HOPPER,null,410);
        var loads=java.util.List.of(book.size());
        var slot=new HopperStamp.Stock(run.host,book.size(),2,new DrainPlan(loads,2),java.util.List.of(1));
        var proof=new HopperStamp(run.id,run.epoch(),0,0,slot,java.util.List.of(new HopperStamp.Receiver(1,java.util.UUID.randomUUID(),1)));
        run.pause();var next=BuildingDiscovery.restore(run.checkpoint());next.reconcile(ledger);
        Files.writeString(dir.resolve("partial-paused.json"),export(next,ledger));
        next.resume();book=next.rewards.receipts;
        assertTrue(proof.valid(next,run.host,0,null));
        book.add(new RewardReceipts.Event(source,RewardReceipts.Action.RESLOT,0,415,null,null,slot.save()));
        var done=new DrainPlan(loads,2,java.util.List.of(1,2));
        book.add(new RewardReceipts.Event(source,RewardReceipts.Action.DRAIN,0,418,null,null,done.save(),null,
                new GroundTrail.Intake(run.host,3,0,3)));
        Files.writeString(dir.resolve("partial-paid.json"),export(next,ledger));
        next.pause();var reloaded=BuildingDiscovery.restore(next.checkpoint());reloaded.reconcile(ledger);
        assertEquals(book.report(),reloaded.rewards.receipts.report());
        Files.writeString(dir.resolve("partial-reloaded.json"),export(reloaded,ledger));
    }
    private static void pumped(Path dir,BuildingDiscovery run,ExteriorLedger ledger,java.util.UUID player,boolean ie) throws IOException {
        String prefix=ie?"engineering":"pump";
        run.reconcile(ledger);run.resume();
        var book=run.rewards.receipts;
        String root="minecraft:archaeology/trail_ruins_common",item="minecraft:clay";
        var data=java.util.List.of(new SideRewards.Line(item,1,SideRewards.base(root,item),false));
        int p=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SELECTED,data,0,1,java.util.UUID.randomUUID()));
        int sample=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SPAWNED,data,p,0,null));
        int flint=LavaUseTest.material(book,new RewardReceipts.Ref(sample,0),item);
        var supply=FluidBillTest.blend(FluidBill.Lot.hand(FluidBill.LAVA),ie?FluidBill.Lot.engineering(FluidBill.WATER,600):FluidBill.Lot.pipe(FluidBill.WATER,600));
        int made=FluidBillTest.charge(book,flint,flint+RewardReceipts.MAX,2,0,supply);
        var lava=supply.doses().get(0).remaining(made);
        var water=supply.doses().get(1).remaining(made);
        var ticket=new TankRecovery.Stamp(run.id,run.epoch(),run.host,0,2,book.size(),lava);
        var other=new TankRecovery.Stamp(run.id,run.epoch(),run.host,0,3,book.size(),water);
        run.pause();
        var next=BuildingDiscovery.restore(run.checkpoint());next.reconcile(ledger);
        Files.writeString(dir.resolve(prefix+"-paused.json"),export(next,ledger));
        next.resume();book=next.rewards.receipts;
        assertTrue(ticket.valid(next,run.host,0,null)&&other.valid(next,run.host,0,null));
        int a=FluidBillTest.attach(book,flint,true),b=FluidBillTest.attach(book,flint+RewardReceipts.MAX,true);
        int c=FluidBillTest.attach(book,made,true);
        int out=FluidBillTest.charge(book,a,b,0,c,FluidBillTest.blend(lava.reload().topUp(100,ie),water.reload()));
        MixPlanTest.collect(book,out,player);
        Files.writeString(dir.resolve(prefix+"-paid.json"),export(next,ledger));
        next.pause();var reloaded=BuildingDiscovery.restore(next.checkpoint());reloaded.reconcile(ledger);
        assertEquals(book.report(),reloaded.rewards.receipts.report());
        Files.writeString(dir.resolve(prefix+"-reloaded.json"),export(reloaded,ledger));
    }
    private static void fired(Path dir,BuildingDiscovery run,ExteriorLedger ledger,java.util.UUID player) throws IOException {
        run.reconcile(ledger);run.resume();
        var book=run.rewards.receipts;
        String root="minecraft:archaeology/trail_ruins_common",item="minecraft:clay";
        var data=java.util.List.of(new SideRewards.Line(item,1,SideRewards.base(root,item),false));
        int p=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SELECTED,data,0,1,java.util.UUID.randomUUID()));
        int sample=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SPAWNED,data,p,0,null));
        int flint=LavaUseTest.material(book,new RewardReceipts.Ref(sample,0),item);
        int first=LavaUseTest.press(book,flint,2,0,new LavaUse(LavaUseTest.ANDESITE,1000,0));
        int second=LavaUseTest.press(book,flint,0,first,new LavaUse(LavaUseTest.ANDESITE,900,first));
        var stack=book.trail.onBelt(second);
        book.withdraw(stack,new GroundTrail.Intake(run.host,2,1,1),RewardReceipts.Action.PULL,null,310);
        int load=book.size();
        MixPlanTest.collect(book,second,player);
        var held=new HopperStamp.Stock(run.host,book.size(),1,new DrainPlan(java.util.List.of(load),0));
        var proof=new HopperStamp(run.id,run.epoch(),0,0,held);
        run.pause();Files.writeString(dir.resolve("fired-paused.json"),export(run,ledger));
        var next=BuildingDiscovery.restore(run.checkpoint());next.reconcile(ledger);next.resume();
        assertTrue(proof.valid(next,run.host,0,null));
        book=next.rewards.receipts;
        book.add(new RewardReceipts.Event(stack.ref(),RewardReceipts.Action.RESLOT,0,315,null,null,held.save()));
        int into=book.size()+1;
        book.add(new RewardReceipts.Event(stack.ref(),RewardReceipts.Action.RELAY,0,316,null,null,null,
                new GroundTrail.Motion(load,into,1,0,run.host),new GroundTrail.Intake(run.host,1,0,1)));
        var ref=book.trail.onBelt(into).ref();
        book.add(GroundTrailTest.travelBelt(ref,RewardReceipts.Action.RELOAD,into,into+1,1,0,null));
        var drop=java.util.UUID.randomUUID();GroundTrailTest.eject(book,ref,into+1,1,drop);
        GroundTrailTest.take(book,drop,1,RewardReceipts.Action.PICKUP,player,317);
        Files.writeString(dir.resolve("fired-paid.json"),export(next,ledger));
        next.pause();var loaded=BuildingDiscovery.restore(next.checkpoint());loaded.reconcile(ledger);
        assertEquals(book.report(),loaded.rewards.receipts.report());
        Files.writeString(dir.resolve("fired-reloaded.json"),export(loaded,ledger));
    }
    private static void machines(Path dir,BuildingDiscovery run,ExteriorLedger ledger,
                                 java.util.UUID me,java.util.UUID friend) throws IOException {
        run.resume();
        var book=run.rewards.receipts;
        String root="minecraft:archaeology/trail_ruins_common";
        for(String item:java.util.List.of("minecraft:clay","minecraft:wheat")){
            var data=java.util.List.of(new SideRewards.Line(item,1,SideRewards.base(root,item),false));
            int p=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SELECTED,data,0,1,java.util.UUID.randomUUID()));
            int sample=run.rewards.append(run,new SideRewards.Sample(root,SideRewards.Stage.SPAWNED,data,p,0,null));
            var source=new RewardReceipts.Ref(sample,0);
            boolean mill=item.equals("minecraft:wheat");
            book.add(RewardReceiptTest.ground(source,item,java.util.UUID.randomUUID()));
            int id=book.size();
            book.add(GroundTrailTest.travelBelt(source,mill?RewardReceipts.Action.MILL:RewardReceipts.Action.CRUSH,id,0,1,0,null));
            if(mill){
                var output=new YieldPlan(java.util.List.of(new YieldPlan.Output(GroundTrailTest.product("create:wheat_flour"),3),
                        new YieldPlan.Output(GroundTrailTest.product("minecraft:wheat_seeds"),1)));
                book.add(GroundTrailTest.travelBelt(source,RewardReceipts.Action.GRIND,id,id+2,1,0,output.save()));
                var tags=new net.minecraft.nbt.ListTag();
                int slot=0;
                for(int branch:new int[]{id+2,id+2+RewardReceipts.MAX}){
                    var g=book.trail.onBelt(branch);
                    var proof=new BeltStamp(run.id,run.epoch(),run.host,300,slot++,branch,book.size(),g.ref(),book.trail.count(g));
                    tags.add(new MachineStamp(MachineStamp.Bank.MILL_OUT,proof).save());
                }
                run.pause();Files.writeString(dir.resolve("machine-paused.json"),export(run,ledger));
                var next=BuildingDiscovery.restore(run.checkpoint());next.reconcile(ledger);next.resume();
                var r=next.rewards.receipts;
                for(var stamp:MachineStamp.read(tags,java.util.Set.of(MachineStamp.Bank.MILL_OUT))){
                    var proof=stamp.ticket();var action=stamp.bank().resume();
                    assertNull(proof.consume(next,next.host,301,210,action));
                    var restored=proof.consume(next,next.host,300,211,action);assertNotNull(restored);
                    assertNull(proof.consume(next,next.host,300,212,action));
                    int n=r.trail.count(restored);
                    r.withdraw(restored,new GroundTrail.Intake(run.host,n,0,n),RewardReceipts.Action.COLLECT,me,214);
                }
                assertEquals(771,r.earned(me,0,r.size()));assertEquals(93,r.earned(friend,0,r.size()));
                Files.writeString(dir.resolve("machine-paid.json"),export(next,ledger));
                next.pause();
                var reload=BuildingDiscovery.restore(next.checkpoint());reload.reconcile(ledger);
                assertEquals(r.report(),reload.rewards.receipts.report());
                Files.writeString(dir.resolve("machine-reloaded.json"),export(reload,ledger));
            }else{
                var output=new YieldPlan(java.util.List.of(new YieldPlan.Output(GroundTrailTest.product("minecraft:clay_ball"),3)));
                book.add(GroundTrailTest.travelBelt(source,RewardReceipts.Action.YIELD,id,id+2,1,0,output.save()));
                var g=book.trail.onBelt(id+2);
                var uuid=java.util.UUID.randomUUID();
                GroundTrailTest.eject(book,g.ref(),g.number(),3,uuid);
                GroundTrailTest.take(book,uuid,3,RewardReceipts.Action.PICKUP,friend,190);
            }
        }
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
