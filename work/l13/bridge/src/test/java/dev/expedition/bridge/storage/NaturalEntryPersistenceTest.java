package dev.expedition.bridge.storage;

import dev.expedition.bridge.domain.DimensionDoorProfile;
import dev.expedition.bridge.domain.NaturalEntryPlan;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class NaturalEntryPersistenceTest {
    @Test void attemptsAndLayoutSurviveReloadWithoutMakingAnyPocket() {
        var data=new ExpeditionSavedData();var policy=NaturalEntryPlan.Policy.defaults();data.initializeNaturalPolicy(policy);
        var attempt=new NaturalEntryPlan(8,policy).region(-1,0).get(0);data.recordNaturalAttempt(attempt.id());data.naturalPending(-19,true);
        var loaded=ExpeditionSavedData.load(data.save(new CompoundTag()));
        assertEquals(policy,loaded.naturalPolicy());assertTrue(loaded.naturalAttempted(attempt.id()));assertTrue(loaded.records().isEmpty());
        assertTrue(loaded.naturalPending(-19));loaded.naturalPending(-19,false);
        assertFalse(ExpeditionSavedData.load(loaded.save(new CompoundTag())).naturalPending(-19));
    }
    @Test void changedConfigurationDoesNotMoveOldSaveLayoutOrRefillConsumedSlots() {
        var data=new ExpeditionSavedData();data.initializeNaturalPolicy(NaturalEntryPlan.Policy.defaults());var id=UUID.randomUUID();data.recordNaturalAttempt(id);
        var loaded=ExpeditionSavedData.load(data.save(new CompoundTag()));
        assertEquals(NaturalEntryPlan.Policy.defaults(),loaded.initializeNaturalPolicy(new NaturalEntryPlan.Policy(8,1,1,64,List.of(1,1,1,1,1,1,1))));
        loaded.recordNaturalAttempt(id);var again=ExpeditionSavedData.load(loaded.save(new CompoundTag()));assertTrue(again.naturalAttempted(id));
    }
    @Test void previousSchemasDoNotInventNaturalEntries() {
        for(int version=1;version<=3;version++) {
            var tag=new CompoundTag();tag.putInt("Schema",version);var data=ExpeditionSavedData.load(tag);
            assertNull(data.naturalPolicy());assertTrue(data.records().isEmpty());assertEquals(7,data.save(new CompoundTag()).getInt("Schema"));
        }
    }
    @Test void perDimensionPoliciesAndPendingChunksSurviveReload() {
        var data=new ExpeditionSavedData();
        var overworld=NaturalEntryPlan.Policy.defaults();
        var nether=new NaturalEntryPlan.Policy(12,1,2,48,DimensionDoorProfile.NETHER.weights());
        data.initializeNaturalPolicy("minecraft:overworld",overworld);
        data.initializeNaturalPolicy("minecraft:the_nether",nether);
        data.naturalPending("minecraft:overworld",5,true);data.naturalPending("minecraft:the_nether",5,true);
        var loaded=ExpeditionSavedData.load(data.save(new CompoundTag()));
        assertEquals(overworld,loaded.naturalPolicy("minecraft:overworld"));
        assertEquals(nether,loaded.naturalPolicy("minecraft:the_nether"));
        assertNull(loaded.naturalPolicy("minecraft:the_end"));
        assertTrue(loaded.naturalPending("minecraft:overworld",5));
        assertTrue(loaded.naturalPending("minecraft:the_nether",5));
        assertFalse(loaded.naturalPending("minecraft:the_end",5));
        loaded.naturalPending("minecraft:the_nether",5,false);
        var again=ExpeditionSavedData.load(loaded.save(new CompoundTag()));
        assertTrue(again.naturalPending("minecraft:overworld",5));
        assertFalse(again.naturalPending("minecraft:the_nether",5));
    }
    @Test void sameChunkPositionInDifferentDimensionsStaysIndependent() {
        var data=new ExpeditionSavedData();
        data.initializeNaturalPolicy("minecraft:overworld",NaturalEntryPlan.Policy.defaults());
        data.initializeNaturalPolicy("minecraft:the_nether",new NaturalEntryPlan.Policy(12,1,2,48,DimensionDoorProfile.NETHER.weights()));
        data.naturalPending("minecraft:overworld",7,true);data.naturalPending("minecraft:the_nether",7,true);
        data.naturalPending("minecraft:overworld",7,false);
        assertFalse(data.naturalPending("minecraft:overworld",7));
        assertTrue(data.naturalPending("minecraft:the_nether",7));
        var loaded=ExpeditionSavedData.load(data.save(new CompoundTag()));
        assertFalse(loaded.naturalPending("minecraft:overworld",7));
        assertTrue(loaded.naturalPending("minecraft:the_nether",7));
    }
    @Test void schemaSixPendingChunksLoadAsOverworldAndResaveDimensioned() {
        var tag=new CompoundTag();tag.putInt("Schema",6);
        tag.put("NaturalPolicy",NaturalEntryNbt.write(NaturalEntryPlan.Policy.defaults()));
        tag.putLongArray("PendingNaturalChunks",new long[]{8L,9L});
        var loaded=ExpeditionSavedData.load(tag);
        assertTrue(loaded.naturalPending("minecraft:overworld",8));
        assertTrue(loaded.naturalPending("minecraft:overworld",9));
        assertFalse(loaded.naturalPending("minecraft:the_nether",8));
        var resaved=loaded.save(new CompoundTag());
        assertEquals(7,resaved.getInt("Schema"));
        var again=ExpeditionSavedData.load(resaved);
        assertTrue(again.naturalPending("minecraft:overworld",8));
        assertTrue(again.naturalPending("minecraft:overworld",9));
    }
    @Test void pinnedOverworldPolicyKeepsWinningAcrossNewConfigWhileNetherPinsSeparately() {
        var data=new ExpeditionSavedData();
        data.initializeNaturalPolicy("minecraft:overworld",NaturalEntryPlan.Policy.defaults());
        var alternative=new NaturalEntryPlan.Policy(8,1,1,64,List.of(1,1,1,1,1,1,1));
        assertEquals(NaturalEntryPlan.Policy.defaults(),data.initializeNaturalPolicy("minecraft:overworld",alternative));
        var netherAlternative=new NaturalEntryPlan.Policy(8,1,1,64,DimensionDoorProfile.NETHER.weights());
        assertEquals(netherAlternative,data.initializeNaturalPolicy("minecraft:the_nether",netherAlternative));
        assertEquals(NaturalEntryPlan.Policy.defaults(),data.naturalPolicy("minecraft:overworld"));
        assertEquals(netherAlternative,data.naturalPolicy("minecraft:the_nether"));
    }
    @Test void invalidDimensionListsAndMissingChunkIdsDoNotBecomeEmptyOrChunkZero() {
        var data=new ExpeditionSavedData();
        data.initializeNaturalPolicy(NaturalEntryPlan.Policy.defaults());data.naturalPending(1234,true);
        var valid=data.save(new CompoundTag());
        for(String key:List.of("NaturalPolicies","PendingChunks","NaturalAttempts")) {
            var corrupt=valid.copy();corrupt.putString(key,"damaged");
            assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(corrupt));
        }
        valid.getList("PendingChunks",10).getCompound(0).remove("Chunk");
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(valid));
    }
    @Test void savedEndProfileIsUsedForRealDrawsAfterReconfiguration() {
        var data=new ExpeditionSavedData();var dim="minecraft:the_end";
        data.initializeNaturalPolicy(dim,new NaturalEntryPlan.Policy(12,1,2,48,List.of(0,0,0,0,0,0,1)));
        var loaded=ExpeditionSavedData.load(data.save(new CompoundTag()));
        var pinned=loaded.initializeNaturalPolicy(dim,NaturalEntryPlan.Policy.defaults());
        for(var candidate:new NaturalEntryPlan(3,pinned,dim).region(10,10))
            assertEquals(NaturalEntryPlan.Type.UNSTABLE,candidate.type());
    }
}
