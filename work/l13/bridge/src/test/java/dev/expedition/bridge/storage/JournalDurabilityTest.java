package dev.expedition.bridge.storage;

import dev.expedition.bridge.domain.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class JournalDurabilityTest {
    @TempDir Path root;
    final UUID player=UUID.randomUUID();
    final PortalRecord.Site door=new PortalRecord.Site("minecraft:the_nether",-19,60,73);
    final PortalRecord p=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,3,door,41);
    final ExpeditionSavedData data=new ExpeditionSavedData();
    final TravelOperation op;
    JournalDurabilityTest() throws IOException {
        data.add(p);
        op=data.travel().begin(player,p.id(),TravelRoute.EXPLORATION_ENTER,door,door,()->15);
        op.checkpointEntry(p,()->{});
        op.bindLanding(new PortalRecord.Site("dimdoors:limbo",2,54,-5));
    }
    private Path target(){return root.resolve("data").resolve(ExpeditionSavedData.NAME+".dat");}
    private CompoundTag encode(){return data.save(new CompoundTag());}
    private static CompoundTag portal(CompoundTag tag){return tag.getList("Portals",10).getCompound(0);}
    private static CompoundTag trip(CompoundTag tag){return tag.getList("Travel",10).getCompound(0);}

    @Test void onlyProvablyMissingFileAllowsEmptyLedger() throws IOException {
        assertNotNull(ExpeditionSavedData.createIfAbsent(root));
        Files.createDirectories(target().getParent());
        Files.writeString(target(),"truncated");
        assertThrows(IllegalStateException.class,()->ExpeditionSavedData.createIfAbsent(root));
        assertEquals("truncated",Files.readString(target()));
    }
    @Test void replacingCompressedSaveRetainsOutcomeAnchorAndFreshRetryAcknowledgement() throws IOException {
        PortalCheckpoint.store(data,target(),3465);
        assertFalse(data.isDirty());
        p.recordBossDefeat("test:one");
        PortalCheckpoint.store(data,target(),3465);
        var file=NbtIo.readCompressed(target().toFile());
        assertEquals(3465,file.getInt("DataVersion"));
        var loaded=ExpeditionSavedData.load(file.getCompound("data"));
        assertNotEquals(data.loadId(),loaded.loadId());
        assertFalse(file.getCompound("data").contains("ledgerLoadId"));
        var restored=loaded.get(p.id());
        assertTrue(restored.defeatedBosses().contains("test:one"));
        assertEquals(door,restored.returnAnchor(player));
        var retry=loaded.travel().begin(player,p.id(),op.route(),door,door,()->fail("redrawn"));
        assertEquals(op.id(),retry.id());
        assertEquals(op.outcome(),retry.outcome());
        assertEquals(op.landing(),retry.landing());
        var attempts=new AtomicInteger();
        retry.checkpointEntry(restored,attempts::incrementAndGet);
        retry.checkpointEntry(restored,attempts::incrementAndGet);
        assertEquals(1,attempts.get());
        try(var files=Files.list(target().getParent())){assertEquals(List.of(target()),files.toList());}
    }
    @Test void failedReplacePreservesExistingTargetCleansTempAndRemainsDirty() throws IOException {
        data.setDirty(false);
        Files.createDirectories(target());
        Files.writeString(target().resolve("keep"),"previous");
        assertThrows(IOException.class,()->PortalCheckpoint.store(data,target(),3465));
        assertTrue(data.isDirty());
        assertEquals("previous",Files.readString(target().resolve("keep")));
        try(var files=Files.list(target().getParent())){assertEquals(List.of(target()),files.toList());}
    }
    @Test void missingOrWronglyTypedLedgerIsNotAnEmptyList(){
        for(String key:List.of("Travel","Portals","NaturalPolicies","NaturalAttempts","PendingChunks")){
            var tag=encode();tag.remove(key);
            assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag),key);
            ListTag strings=new ListTag();strings.add(StringTag.valueOf("invalid"));
            tag.put(key,strings);
            assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag),key);
        }
    }
    @Test void missingPerPortalHistoryAndIdentityRejectWithoutReset(){
        for(String key:List.of("Exits","InternalLinks","ReturnAnchors","Participants","Seed","HasArrived","DefeatedBosses","Tier","Attempts")){
            var tag=encode();portal(tag).remove(key);
            assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag),key);
        }
        for(String key:List.of("Destination","Selection","MachineOrigin","Participants","DefeatedBosses")){
            var tag=encode();portal(tag).putString(key,"damaged");
            assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag),key);
        }
        var tag=encode();portal(tag).getList("ReturnAnchors",10).getCompound(0).remove("InLivingSpace");
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag));
    }
    @Test void corruptedSchemaOrPocketIdAreNotCoercedToLegacyOrZero(){
        var malformed=encode();malformed.putDouble("Schema",1.0);
        assertThrows(IllegalStateException.class,()->ExpeditionSavedData.load(malformed));
        p.reserve("test:room",new PortalRecord.Destination("dimdoors:dungeon_pockets",9,
                new BlockBounds(0,0,0,32,32,32),new PortalRecord.Site("dimdoors:dungeon_pockets",7,8,9)));
        var tag=encode();portal(tag).getCompound("Destination").remove("Pocket");
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag));
    }
    @Test void missingCoordinatesCannotDefaultToZero(){
        for(String key:List.of("Landing","Source","Anchor"))for(String axis:List.of("X","Y","Z")){
            var tag=encode();trip(tag).getCompound(key).remove(axis);
            assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag),key+axis);
        }
        var tag=encode();portal(tag).getCompound("Entrance").remove("Z");
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag));
    }
    @Test void releaseClockAndLandingTypesAreNotCoerced(){
        var tag=encode();trip(tag).putLong("ReleaseAfter",-1);
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag));
        trip(tag).putInt("ReleaseAfter",0);
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag));
        trip(tag).putLong("ReleaseAfter",0);trip(tag).putString("Landing","lost");
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag));
    }
    @Test void competingOperationsForTheSameDirectionCannotBeRestored(){
        var tag=encode();var other=trip(tag).copy();other.putUUID("Id",UUID.randomUUID());
        other.getCompound("Source").putInt("X",99);
        tag.getList("Travel",10).add(other);
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(tag));
    }

    @Test void failedGenerationRetainsOriginalAndDirtyStateEvenOnSecondaryRuntimeFailure() throws Exception {
        p.quarantine("original");
        var original=new IllegalStateException("original");
        for(Exception secondary:List.of(new IOException("locked"),new IllegalStateException("serialization"),original)){
            data.setDirty(false);
            PortalCheckpoint.afterFailure(data,original,()->{
                assertTrue(data.isDirty());
                if(secondary instanceof IOException io)throw io;
                throw (RuntimeException)secondary;
            });
            assertTrue(data.isDirty());
            assertEquals(PortalRecord.Phase.FAILED,p.phase());
            assertEquals("original",p.failure());
        }
        assertEquals(2,original.getSuppressed().length);
        PortalCheckpoint.afterFailure(data,original,()->PortalCheckpoint.store(data,target(),3465));
        assertFalse(data.isDirty());
        var restored=ExpeditionSavedData.load(NbtIo.readCompressed(target().toFile()).getCompound("data"));
        assertEquals(PortalRecord.Phase.FAILED,restored.get(p.id()).phase());
        assertEquals(op.id(),restored.travel().pending(player,p.id(),op.route()).id());
    }
}
