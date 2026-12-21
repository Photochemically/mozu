package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;
import java.util.*;
import static dev.expedition.bridge.content.wda.BuildingDiscoveryTest.*;
import static org.junit.jupiter.api.Assertions.*;

class DetachedSitesTest {
    private final BuildingDiscovery.Stamp far=house(200),near=house(1);
    private final DetachedSites.Seal seal=new DetachedSites.Seal(far,VILLAGE,UUID.randomUUID());
    private final DetachedSites proofs=new DetachedSites();
    private final CompoundTag box=new CompoundTag();
    private CompoundTag save(DetachedSites p){
        var root=new CompoundTag();var pos=BlockPos.of(far.position());
        root.putInt("xPos",pos.getX()>>4);root.putInt("zPos",pos.getZ()>>4);
        box.putInt("x",pos.getX());box.putInt("y",pos.getY());box.putInt("z",pos.getZ());
        box.putString("id","minecraft:chest");box.putString("LootTable",far.site().table());
        box.putLong("LootTableSeed",far.site().seed());
        var list=new ListTag();list.add(box);root.put("block_entities",list);
        p.begin(far.chunk(),List.of(seal),Map.of());return root;
    }
    @Test void requireUnloadAndMatchingSerializedSiteAndOwner(){
        var n=save(proofs);assertNull(proofs.find(far,VILLAGE));
        proofs.serialized(far.chunk(),n);
        assertEquals(seal.token(),proofs.find(far,VILLAGE));
        assertNull(proofs.find(far,VILLAGE+"1"));
        assertEquals(seal.token(),box.getCompound("ForgeData").getUUID(DetachedSites.MARK));
        assertFalse(Cargo.locked(box));
        proofs.invalidate(far.chunk());assertFalse(proofs.contains(far));
        proofs.serialized(far.chunk(),n);assertFalse(proofs.contains(far));
    }
    @Test void tamperingOrConsumedChestNeverSeals(){
        for(int i=0;i<8;i++){
            var n=save(proofs);
            switch(i){
                case 0->box.putLong("LootTableSeed",123L);
                case 1->box.putInt("x",201);
                case 2->box.remove("LootTable");
                case 3->box.putString("id","minecraft:hopper");
                case 4->box.put("Items",new ListTag());
                case 5->n.putInt("xPos",-1);
                case 6->box.putBoolean("keepPacked",true);
                case 7->{var data=new CompoundTag();data.putUUID(ExteriorLedger.MARK,UUID.randomUUID());box.put("ForgeData",data);}
            }
            proofs.serialized(far.chunk(),n);
            assertFalse(proofs.contains(far));assertFalse(box.getCompound("ForgeData").contains(DetachedSites.MARK));
            box.remove("Items");box.remove("keepPacked");box.remove("ForgeData");
        }
    }
    @Test void homeCanUnloadButMustBeFromSameObservation(){
        var root=save(proofs);var piece=new BoundingBox(0,0,-2,200,80,0);
        String id="minecraft:village_plains";long key=far.chunk();
        proofs.begin(key,List.of(),Map.of(DetachedSites.group(id,key),List.of(piece)));
        proofs.serialized(key,root);assertEquals(List.of(piece),proofs.home(key,id));
        assertNull(proofs.home(key,id+"2"));proofs.clear();assertNull(proofs.home(key,id));
    }
    @Test void detachedMemberSpendsNoRetriesAndCanBeEnrolledByLiveMember(){
        var d=run();d.capture(far.chunk(),List.of(far),0);d.capture(near.chunk(),List.of(near),50);
        d.detached.serialized(far.chunk(),save(d.detached));
        d.tick(10,s->fail("remote lookup"));assertEquals(0,count(d,"attempts"));
        d.tick(60,s->{assertEquals(near,s);d.requireGroup(s,List.of(far,near));return List.of(far,near);});
        assertEquals(2,count(d,"registered"));accounting(d);
        d.pause();assertFalse(d.detached.contains(far));
    }
    @Test void parkedSeedsWakeOnLoadOrRestoreWithoutPolling(){
        var d=run();d.capture(far.chunk(),List.of(far),0);
        d.detached.serialized(far.chunk(),save(d.detached));
        d.tick(10,s->fail());assertEquals(1,d.parkedCount());
        var checkpoint=d.checkpoint();
        d.tick(30000,s->fail());assertEquals(checkpoint,d.checkpoint());
        d.reloaded(near.chunk());assertEquals(1,d.parkedCount());
        d.reloaded(far.chunk());assertEquals(0,d.parkedCount());
        d.tick(30001,List::of);assertEquals(1,count(d,"registered"));
        var restored=BuildingDiscovery.restore(checkpoint);
        assertEquals(0,restored.parkedCount());assertFalse(restored.detached.contains(far));
        restored.resume();restored.tick(30001,List::of);assertEquals(1,count(restored,"registered"));
    }
    @Test void extraSameFamilyMemberInSerializedChunkInvalidatesTheWitness(){
        var n=save(proofs);var extra=box.copy();extra.putInt("x",201);
        n.getList("block_entities",10).add(extra);
        proofs.serialized(far.chunk(),n);
        assertFalse(proofs.contains(far));assertFalse(box.contains("ForgeData"));
        assertTrue(dev.expedition.bridge.domain.ExteriorStructure.observedStart("village","minecraft:village_plains"));
        assertFalse(dev.expedition.bridge.domain.ExteriorStructure.observedStart("city","minecraft:village_plains"));
    }
    @Test void persistedTicketCannotAuthorizeAnyOtherMember(){
        var d=run();var l=new ExteriorLedger();
        var members=List.of(new Member(near.site(),0),new Member(far.site(),0));
        var token=seal.token();String key=far.site().key();
        for(var bad:List.of(Map.of(key,token,near.site().key(),UUID.randomUUID()),Map.of("bad",token),
                Map.of(key,token,near.site().key(),token)))
            assertThrows(IllegalArgumentException.class,()->l.enroll(VILLAGE,members,d.mode,d.id,bad));
        assertThrows(IllegalArgumentException.class,()->l.enroll(VILLAGE,members,d.mode,null,Map.of(key,token)));
        l.enroll(VILLAGE,members,d.mode,d.id,Map.of(key,token));
        var restored=ExteriorLedger.load(l.save(new CompoundTag()));
        var saved=l.save(new CompoundTag());var rows=saved.getList("Entries",10);
        rows.getCompound(0).putUUID("Ticket",rows.getCompound(1).getUUID("Ticket"));
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(saved));
        assertTrue(restored.get(key).detached);assertTrue(restored.get(key).ready(far.site(),token));
        assertFalse(restored.get(key).ready(near.site(),token));
        assertFalse(restored.get(near.site().key()).ready(near.site(),token));
        assertFalse(restored.get(key).ready(far.site(),UUID.randomUUID()));
    }
}
