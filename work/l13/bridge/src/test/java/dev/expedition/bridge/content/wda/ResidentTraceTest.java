package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.diagnostics.WdaBuildReport;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.FieldTrace.Point;
import dev.expedition.bridge.storage.PortalNbt;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResidentTraceTest {
    private static final String D="dimdoors:dungeon_pockets";
    private static final Point FEET=new Point(-12,80,5);
    private static final ResidentTrace.Site SITE=new ResidentTrace.Site(FEET.offset(4,0,0),"minecraft:lectern");
    private static PortalRecord build(String id){
        var gate=AcceptanceFixtures.withSiteCases().stream().filter(f->f.id().equals(id)).findFirst().orElseThrow();
        var p=gate.record(new PortalRecord.Site(SourceDimensions.OVERWORLD,400,68,-412),Long.MIN_VALUE);
        p.reserve(p.selection().content().target(),new PortalRecord.Destination(D,55,new BlockBounds(-100,0,-100,100,190,100),
                new PortalRecord.Site(D,10,65,60)));
        p.generationStarted();
        var run=UUID.randomUUID();
        if(p.selection().hasHouse()){
            var house=new FieldTrace.Plot(FieldTemplates.house(p.selection().field(),p.seed()).id(),new Point(60,76,40));
            p.bindFieldTrace(new FieldTrace(p.id(),55,p.seed(),run,List.of(house),UUID.randomUUID(),house.origin()));
        }else p.bindFieldTrace(new FieldTrace(p.id(),55,p.seed(),run,List.of(),null,null));
        return p;
    }
    private static ResidentTrace trace(PortalRecord p){
        var person=new ResidentTrace.Person(UUID.randomUUID(),FEET,p.structureId().equals(ResidentTrace.PUB));
        boolean civilian=p.effectiveTier()==1;
        return new ResidentTrace(p.id(),55,p.seed(),p.fieldTrace().run(),p.structureId(),p.effectiveTier(),
                civilian?0:5,civilian?List.of(person):List.of(),List.of(SITE));
    }
    @Test void sixPairedGatesHaveDistinctIdentitiesAndPersistAcrossRestart(){
        var seen=new HashSet<UUID>();
        for(String name:List.of("camp","pub","abbey"))for(String suffix:List.of("","_ii")){
            var p=build("resident_"+name+suffix);
            assertTrue(seen.add(p.id()));assertTrue(ResidentTrace.applies(p.selection()));
            assertEquals(suffix.isEmpty()?1:2,p.effectiveTier());
            assertEquals(suffix.isEmpty()&&!name.equals("pub"),p.selection().hasHouse());
            assertEquals(suffix.isEmpty()?(name.equals("pub")?NaturalEntryPlan.Type.UNSTABLE:NaturalEntryPlan.Type.CHERRY)
                    :NaturalEntryPlan.Type.OAK,p.door());
            assertNull(PortalNbt.read(PortalNbt.write(p)).residentTrace());
            var receipt=trace(p);
            p.bindResidentTrace(receipt);p.generationComplete();
            var restored=PortalNbt.read(PortalNbt.write(p));
            assertEquals(receipt,restored.residentTrace());
            assertEquals(p.fieldTrace(),restored.fieldTrace());
            assertThrows(IllegalStateException.class,()->restored.bindResidentTrace(receipt));
        }
        assertFalse(FieldEdition.CHERRY.contains(ResidentTrace.PUB));
        assertEquals(6,AcceptanceFixtures.withSiteCases().stream().filter(f->f.id().startsWith("resident_")).count());
    }
    @Test void malformedAndTransplantedReceiptsAreRejected(){
        var p=build("resident_pub");
        var receipt=trace(p);p.bindResidentTrace(receipt);
        for(var key:List.of("Portal","Pocket","Seed","Run","Target","Tier","Filtered","Sites","People")){
            var bad=PortalNbt.write(p);bad.getCompound("ResidentsV1").remove(key);
            assertThrows(IllegalArgumentException.class,()->PortalNbt.read(bad));
        }
        var bad=PortalNbt.write(p);
        bad.getCompound("ResidentsV1").getList("People",Tag.TAG_COMPOUND).getCompound(0).putByte("Cleared",(byte)2);
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(bad));
        var foreign=PortalNbt.write(p);
        foreign.getCompound("ResidentsV1").putUUID("Run",UUID.randomUUID());
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(foreign));
        var outside=PortalNbt.write(p);
        outside.getCompound("ResidentsV1").getList("Sites",Tag.TAG_COMPOUND).getCompound(0).putIntArray("At",new int[]{101,55,17});
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(outside));
        assertThrows(IllegalArgumentException.class,()->build("resident_abbey").bindResidentTrace(receipt));
        assertThrows(IllegalArgumentException.class,()->build("resident_pub").bindResidentTrace(receipt));
    }
    @Test void noReuseOfAnnexJobNoDoubleCountingAndNoCiviliansAtHigherTiers(){
        var p=build("resident_camp");
        var f=p.fieldTrace();
        var v=new ResidentTrace.Person(f.resident(),FEET,false);
        assertThrows(IllegalArgumentException.class,()->p.bindResidentTrace(new ResidentTrace(p.id(),55,p.seed(),f.run(),
                p.structureId(),1,0,List.of(v),List.of())));
        assertThrows(IllegalArgumentException.class,()->p.bindResidentTrace(new ResidentTrace(p.id(),55,p.seed(),f.run(),
                p.structureId(),1,0,List.of(),List.of(new ResidentTrace.Site(f.station(),"minecraft:barrel")))));
        assertThrows(IllegalArgumentException.class,()->new ResidentTrace(p.id(),55,p.seed(),f.run(),
                p.structureId(),1,0,List.of(v,v),List.of()));
        assertThrows(IllegalArgumentException.class,()->new ResidentTrace(p.id(),55,p.seed(),f.run(),
                p.structureId(),1,0,List.of(),List.of(SITE,SITE)));
        var q=build("resident_pub_ii");
        assertThrows(IllegalArgumentException.class,()->q.bindResidentTrace(new ResidentTrace(q.id(),55,q.seed(),
                q.fieldTrace().run(),q.structureId(),2,0,List.of(v),List.of())));
        // A real roll may have no villagers. Never invent one to satisfy a test.
        q.bindResidentTrace(new ResidentTrace(q.id(),55,q.seed(),q.fieldTrace().run(),q.structureId(),2,0,List.of(),List.of()));
    }
    @Test void quarantinedRunSurvivesUntilReassignment(){
        var p=build("resident_abbey");p.bindResidentTrace(trace(p));p.recoverInterruptedGeneration();
        assertEquals(p.residentTrace(),PortalNbt.read(PortalNbt.write(p)).residentTrace());
        p.adminReassign();assertNull(p.residentTrace());assertNull(p.fieldTrace());
    }
    @Test void onlyKnownOverworldMemoriesAreStale(){
        for(var pos:List.of(new BlockPos(-101,-37,-208),new BlockPos(-94,-32,-210),new BlockPos(-110,-38,-206))){
            assertTrue(ResidentPlacement.obsolete(ResidentTrace.PUB,SourceDimensions.OVERWORLD,pos));
            assertFalse(ResidentPlacement.obsolete(ResidentTrace.PUB,"minecraft:the_nether",pos));
            assertFalse(ResidentPlacement.obsolete(ResidentTrace.PUB,SourceDimensions.OVERWORLD,pos.above()));
            assertFalse(ResidentPlacement.obsolete(ResidentTrace.CAMP,SourceDimensions.OVERWORLD,pos));
        }
        assertFalse(ResidentPlacement.obsolete(ResidentTrace.PUB,SourceDimensions.OVERWORLD,null));
    }
    @Test void terminalReportChecksBuildIdentityAndDoesNotMutateTheSave(){
        var p=build("resident_pub");
        var report=new WdaBuildReport(p.id(),p.structureId(),p.seed(),0);
        var receipt=trace(p);
        assertThrows(IllegalArgumentException.class,()->report.residents(receipt));
        var r=new ResidentTrace(receipt.portal(),55,p.seed(),report.runId(),p.structureId(),1,0,receipt.people(),receipt.sites());
        report.residents(r);
        assertEquals(1,report.snapshot(13).getAsJsonObject("residents").getAsJsonArray("people").size());
        assertNull(p.residentTrace());
    }
    @Test void utilitiesAreNotJobsAndFillingACauldronDoesNotDestroyTheStation(){
        assertEquals(ResidentTrace.Kind.UTILITY,ResidentTrace.kind("minecraft:crafting_table"));
        assertEquals(ResidentTrace.Kind.UTILITY,ResidentTrace.kind("minecraft:furnace"));
        assertEquals(ResidentTrace.Kind.JOB,ResidentTrace.kind("minecraft:barrel"));
        assertThrows(IllegalArgumentException.class,()->ResidentTrace.kind("other:barrel"));
        assertTrue(ResidentInspection.equivalent("minecraft:cauldron","minecraft:water_cauldron"));
        assertFalse(ResidentInspection.equivalent("minecraft:cauldron","other:cauldron"));
        assertFalse(ResidentInspection.equivalent("minecraft:lectern","minecraft:cauldron"));
    }
}
