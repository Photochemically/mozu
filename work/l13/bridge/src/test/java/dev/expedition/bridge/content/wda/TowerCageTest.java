package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.nbt.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TowerCageTest {
    private final Object world=new Object();
    private final String spirit=TowerCageSite.LOWER.entity;
    private CagePredicate slot(boolean full){return new CagePredicate(world,spirit,1,2,3,()->full);}
    private boolean call(){return CagePredicate.adapt(world,spirit,1,2,3);}

    @Test void otherInstancesLocationsAndEntitiesDoNotConsumePermission(){
        var scope=slot(false);
        assertFalse(call());
        assertTrue(CagePredicate.evaluate(scope,()->{
            assertFalse(CagePredicate.adapt(new Object(),spirit,1,2,3));
            assertFalse(CagePredicate.adapt(world,spirit,1,2,4));
            assertFalse(CagePredicate.adapt(world,"minecraft:vex",1,2,3));
            assertTrue(call());
            return !call();
        }));
        assertTrue(scope.adapted());
        assertFalse(call());
    }

    @Test void forgeDenialWinsEvenWhenGeographyWasAdapted(){
        var scope=slot(false);
        assertFalse(CagePredicate.evaluate(scope,()->{
            assertTrue(call());
            return false;
        }));
        assertTrue(scope.adapted());
    }

    @Test void earlierLightOrGameruleFailureDoesNotConsumeOrOverride(){
        var scope=slot(false);
        assertFalse(CagePredicate.evaluate(scope,()->false));
        assertFalse(scope.adapted());
        assertFalse(scope.full());
        assertFalse(call());
    }

    @Test void populationCapLeavesNativePredicateUnmodified(){
        var scope=slot(true);
        assertFalse(CagePredicate.evaluate(scope,this::call));
        assertTrue(scope.full());
        assertFalse(scope.adapted());
    }

    @Test void earlyNativeRejectionDoesNotGrantASecondChanceToNestedEventChecks(){
        var scope=slot(false);
        assertFalse(CagePredicate.evaluate(scope,()->{
            CagePredicate.beforeEvent();
            return call();
        }));
        assertFalse(scope.adapted());
    }

    @Test void nestedCallsAndExceptionsCannotLeak(){
        assertThrows(IllegalStateException.class,()->CagePredicate.evaluate(slot(false),()->{
            assertFalse(CagePredicate.evaluate(null,this::call));
            assertTrue(CagePredicate.evaluate(slot(false),this::call));
            assertTrue(call());
            throw new IllegalStateException("fixture");
        }));
        assertFalse(call());
    }

    @Test void strictMoundLimitAlsoBeatsAnEarlyForgeAllowAndIsEvaluatedOnce(){
        int[] calls={0};
        var limited=new CagePredicate(world,spirit,1,2,3,()->{calls[0]++;return true;},true);
        assertFalse(CagePredicate.evaluate(limited,()->true));
        assertTrue(limited.full());
        assertEquals(1,calls[0]);
        var permitted=new CagePredicate(world,spirit,1,2,3,()->{calls[0]++;return false;},true);
        assertTrue(CagePredicate.evaluate(permitted,this::call));
        assertEquals(2,calls[0]);
        assertFalse(CagePredicate.evaluate(permitted,()->false));
        assertTrue(CagePredicate.evaluate(slot(true),()->true));
    }
    @Test void onlyThreeOriginalPilotSelectionsAreIssuers(){
        assertEquals(5,TowerCageSite.values().length);
        for(var site:TowerCageSite.values()){
            assertFalse(site.matches(null));
            for(var pilot:BicPilot.values())
                assertEquals(site.pilot==pilot,site.matches(new DungeonCatalog.Choice(pilot.tier,pilot.spec())));
            assertNotEquals(BicPilot.CARAVAN,site.pilot);
        }
    }

    @Test void tokenNeedsLedgerAtSamePositionAcrossReloadAndBreakRevokesIt(){
        var ledger=new TowerCageLedger();
        var entry=new TowerCageLedger.Binding(UUID.randomUUID(),UUID.randomUUID(),TowerCageSite.BABY);
        var marker=new CompoundTag();
        ledger.bind(12,entry);
        assertEquals(List.of(12L),ledger.positions(entry.portal(),TowerCageSite.BABY));
        assertEquals(List.of(),ledger.positions(entry.portal(),TowerCageSite.HOUND));
        assertEquals(List.of(),ledger.positions(UUID.randomUUID(),TowerCageSite.BABY));
        assertNull(ledger.match(12,marker));
        marker.putUUID(TowerCageLedger.TOKEN,UUID.randomUUID());
        assertNull(ledger.match(12,marker));
        marker.putUUID(TowerCageLedger.TOKEN,entry.token());
        ledger=TowerCageLedger.load(ledger.save(new CompoundTag()));
        assertEquals(entry,ledger.match(12,marker));
        assertNull(ledger.match(13,marker));
        assertNull(new TowerCageLedger().match(12,marker));
        ledger.revoke(12);
        assertNull(ledger.match(12,marker));
        assertNull(TowerCageLedger.load(ledger.save(new CompoundTag())).match(12,marker));
    }

    @Test void duplicateOrUnknownRecordsFailClosedWithoutOverwriting(){
        var ledger=new TowerCageLedger();
        var value=new TowerCageLedger.Binding(UUID.randomUUID(),UUID.randomUUID(),TowerCageSite.UPPER);
        ledger.bind(1,value);
        var tag=ledger.save(new CompoundTag());
        var list=tag.getList("Sites",Tag.TAG_COMPOUND);
        list.add(list.getCompound(0).copy());
        var bad=TowerCageLedger.load(tag);
        assertFalse(bad.valid());
        assertThrows(IllegalStateException.class,()->bad.save(new CompoundTag()));
        assertFalse(TowerCageLedger.load(new CompoundTag()).valid());
        list.remove(1);
        list.getCompound(0).putString("Site","not_a_pilot");
        assertFalse(TowerCageLedger.load(tag).valid());
    }

    private CompoundTag original(TowerCageSite site)throws Exception{
        try(var jar=BicTestSource.source()){
            var path="data/born_in_chaos_v1/structures/"+site.pilot.template.split(":")[1]+".nbt";
            try(var in=jar.getInputStream(jar.getJarEntry(path))){
                for(var b:NbtIo.readCompressed(in).getList("blocks",Tag.TAG_COMPOUND)){
                    var row=(CompoundTag)b;
                    if(BicTestSource.ints(row,"pos").equals(List.of(site.x,site.y,site.z)))return row.getCompound("nbt");
                }
            }
        }
        throw new AssertionError(site);
    }

    @Test void realFiveCagesRefuseExtraNbtModifiedLightAndFasterDelays()throws Exception{
        for(var site:TowerCageSite.values()){
            var tag=original(site);
            assertTrue(site.original(tag,true),site.name());
            tag.putShort("Delay",(short)400);
            assertFalse(site.original(tag,true));
            assertTrue(site.original(tag,false));
            for(var key:List.of("ignore_players","ignore_light","ignore_conditions","baby","no_ai","silent","redstone_control")){
                var changed=tag.copy();
                changed.putBoolean(key,true);
                assertFalse(site.original(changed,false));
            }
            for(var key:List.of("MinSpawnDelay","MaxSpawnDelay","SpawnCount","MaxNearbyEntities","RequiredPlayerRange","SpawnRange")){
                var changed=tag.copy();
                changed.putShort(key,(short)1);
                assertFalse(site.original(changed,false));
            }
            var changed=tag.copy();
            changed.getCompound("SpawnData").getCompound("entity").putBoolean("PersistenceRequired",true);
            assertFalse(site.original(changed,false));
            tag.getCompound("SpawnData").put("custom_spawn_rules",new CompoundTag());
            assertFalse(site.original(tag,false));
        }
    }

    @Test void onlyOriginalSpiritCanUseTopCageAndItsSingleVexMustBeUntouched()throws Exception{
        var site=TowerCageSite.UPPER;
        var tag=original(site);
        var candidate=tag.getList("SpawnPotentials",Tag.TAG_COMPOUND).getCompound(0);
        tag.put("SpawnData",candidate.getCompound("data").copy());
        assertFalse(site.original(tag,false));
        tag.put("SpawnData",original(site).getCompound("SpawnData"));
        assertTrue(site.original(tag,false));
        candidate.putInt("weight",2);
        assertFalse(site.original(tag,false));
        candidate.putInt("weight",1);
        candidate.getCompound("data").put("custom_spawn_rules",new CompoundTag());
        assertFalse(site.original(tag,false));
        assertFalse(TowerCageSite.LOWER.original(tag,false));
    }
}
