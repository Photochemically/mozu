package dev.expedition.bridge.domain;

import dev.expedition.bridge.storage.PortalNbt;
import dev.expedition.bridge.diagnostics.StateAuditSnapshot;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FieldTraceTest {
    @Test void surveyWindowReplaysThreePlotsBeforeSpacingMutatesTheGrass(){
        var grid=new GrassSurvey(40,40);
        for(int z=0;z<40;z++)for(int x=0;x<40;x++)grid.sample(x,z,true);
        var window=grid.window(-50,68,-80);
        var actual=grid.plan(5,1,FieldTemplates.graves(5,true));
        assertEquals(1600,actual.usable());
        assertEquals(9000,actual.chancePerTenThousand());
        assertEquals(List.of("grave_memesus:-38:66:-50","grave_the_gentleman_frog:-26:67:-60","grave_2_dling:-50:67:-65"),
            actual.plots().stream().map(p->p.site().name()+":"+(p.x()+window.x())+":"
                +(window.y()-FieldTemplates.ALL.get(p.site().name()).buried())+":"+(p.z()+window.z())).toList());
        byte[] all=new byte[200];Arrays.fill(all,(byte)-1);
        assertArrayEquals(all,Base64.getDecoder().decode(window.open()));
        assertNotEquals(window,grid.window(-50,68,-80));
    }
    @Test void sealedReportCarriesTheOriginalRunAndCompactSurveyOnlyInTheReport(){
        var p=build(1,Long.MIN_VALUE);
        var report=new dev.expedition.bridge.diagnostics.WdaBuildReport(p.id(),p.structureId(),p.seed(),0);
        var tr=house(p);
        var actual=new FieldTrace(p.id(),17,p.seed(),report.runId(),tr.plots(),tr.resident(),tr.station());
        p.bindFieldTrace(actual);
        var grid=new GrassSurvey(9,1);
        grid.sample(0,0,true);grid.sample(8,0,true);
        var window=grid.window(-100,62,29);
        var result=grid.plan(1,p.seed(),FieldTemplates.graves(1,true));
        report.field(p.selection().field(),tr.plots().get(0).id(),true,result,List.of(),true,List.of(),List.of());
        assertThrows(IllegalArgumentException.class,()->report.fieldTrace(tr,List.of(),window));
        report.fieldTrace(actual,List.of(),window);
        var f=report.snapshot(100).getAsJsonObject("field");
        assertEquals("AQE=",f.getAsJsonObject("window").get("open").getAsString());
        assertEquals(report.runId().toString(),f.getAsJsonObject("trace").get("run").getAsString());
        assertEquals(Long.MIN_VALUE,f.getAsJsonObject("trace").get("seed").getAsLong());
        assertFalse(PortalNbt.write(p).getCompound("FieldTraceV1").contains("window"));
    }
    private static final String D="dimdoors:dungeon_pockets";
    private final DungeonCatalog pool=FieldEditionTest.catalog(FieldEdition.VERSION);
    private PortalRecord build(int tier,long seed){
        var p=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,tier,
                new PortalRecord.Site(SourceDimensions.OVERWORLD,-444,66,99),seed);
        p.selectContent(pool.select(p));
        var s=p.selection().content().target();
        p.reserve(s,new PortalRecord.Destination(D,17,new BlockBounds(-90,0,-90,90,190,90),
                new PortalRecord.Site(D,42,75,-30)));
        p.generationStarted();
        return p;
    }
    private FieldTrace.Plot plot(String name,int x){
        var t=FieldTemplates.ALL.get(name);
        return new FieldTrace.Plot(name,new FieldTrace.Point(x,60-t.buried(),-13));
    }
    private FieldTrace house(PortalRecord p){
        var home=plot(FieldTemplates.house(p.selection().field(),p.seed()).id(),-10);
        return new FieldTrace(p.id(),17,p.seed(),UUID.randomUUID(),List.of(home),UUID.randomUUID(),home.origin().offset(1,1,1));
    }
    @Test void everyJobAndThemeSurvivesSaveAndReload(){
        var seen=new HashSet<String>();
        for(int seed=0;seed<4096&&seen.size()<25;seed++){
            var p=build(1,seed);
            var trace=house(p);
            if(!seen.add(trace.plots().get(0).id()))continue;
            p.bindFieldTrace(trace); p.generationComplete();
            var restored=PortalNbt.read(PortalNbt.write(p));
            assertEquals(trace,restored.fieldTrace());
            assertEquals(p.selection().field(),StateAuditSnapshot.capture(List.of(restored),List.of())
                    .getAsJsonArray("portals").get(0).getAsJsonObject().getAsJsonObject("selection").get("field").getAsString());
            assertThrows(IllegalStateException.class,()->restored.bindFieldTrace(trace));
        }
        assertEquals(25,seen.size());
    }
    @Test void oldSavesStayUnobservedAndBrokenLocationsFailClosed(){
        var p=build(1,Long.MIN_VALUE);
        assertNull(PortalNbt.read(PortalNbt.write(p)).fieldTrace());
        p.bindFieldTrace(house(p));
        for(var key:List.of("Seed","Station","Resident","Portal","Pocket","Run","Plots")){
            var tag=PortalNbt.write(p);tag.getCompound("FieldTraceV1").remove(key);
            assertThrows(IllegalArgumentException.class,()->PortalNbt.read(tag));
        }
        var wrong=PortalNbt.write(p);
        wrong.getCompound("FieldTraceV1").putIntArray("Station",new int[]{2,3,4});
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(wrong));
    }
    @Test void noSubstitutionAcrossPortalsPocketsSeedsOrHouses(){
        var p=build(1,Long.MAX_VALUE);var tr=house(p);
        assertThrows(IllegalArgumentException.class,()->build(1,p.seed()).bindFieldTrace(tr));
        for(var invalid:List.of(
                new FieldTrace(p.id(),18,p.seed(),tr.run(),tr.plots(),tr.resident(),tr.station()),
                new FieldTrace(p.id(),17,1,tr.run(),tr.plots(),tr.resident(),tr.station()),
                new FieldTrace(p.id(),17,p.seed(),tr.run(),List.of(),tr.resident(),tr.station()),
                new FieldTrace(p.id(),17,p.seed(),tr.run(),tr.plots(),null,null)))
            assertThrows(IllegalArgumentException.class,()->p.bindFieldTrace(invalid));
        p.bindFieldTrace(tr);
        p.recoverInterruptedGeneration();
        assertEquals(tr,PortalNbt.read(PortalNbt.write(p)).fieldTrace());
        p.adminReassign();
        assertNull(p.fieldTrace());
    }
    @Test void mutuallyExclusivePlotsHaveExactBoundsAndGrade(){
        var p=build(1,55);var home=house(p);
        var first=home.plots().get(0);
        String low=FieldTemplates.graves(1,true).get(0).name();
        String high=FieldTemplates.ALL.values().stream().filter(t->t.tier()>1).findFirst().orElseThrow().id();
        for(var plots:List.of(List.of(first,plot(low,-10)),List.of(first,plot(low,90)),List.of(first,plot(high,22)),
                List.of(first,plot(low,21),plot(low,47)),List.of(first,new FieldTrace.Plot(low,new FieldTrace.Point(23,34,0)))))
            assertThrows(IllegalArgumentException.class,()->p.bindFieldTrace(
                    new FieldTrace(p.id(),17,p.seed(),home.run(),plots,home.resident(),home.station())));
        p.bindFieldTrace(new FieldTrace(p.id(),17,p.seed(),home.run(),List.of(first,plot(low,22)),home.resident(),home.station()));
        assertEquals(2,PortalNbt.read(PortalNbt.write(p)).fieldTrace().plots().size());
    }
    @Test void grassWithoutAHouseKeepsEmptyAndMultiGraveEvidence(){
        for(int count:new int[]{0,3}){
            var p=build(5,9);
            var spec=FieldEditionTest.MAPS.stream().filter(m->m.target().endsWith(":merchant_campsite")).findFirst().orElseThrow();
            var portal=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,5,p.entrance(),p.seed());
            portal.selectContent(new DungeonCatalog.Choice(5,spec,null,FieldEdition.VERSION));
            portal.reserve(spec.target(),p.destination());portal.generationStarted();
            var eligible=FieldTemplates.graves(5,true).stream().sorted(Comparator.comparingInt(GrassSurvey.Footprint::cost)).toList();
            var plots=new ArrayList<FieldTrace.Plot>();
            for(int i=0;i<count;i++)plots.add(plot(eligible.get(i).name(),-40+i*25));
            var trace=new FieldTrace(portal.id(),17,portal.seed(),UUID.randomUUID(),plots,null,null);
            portal.bindFieldTrace(trace);portal.generationComplete();
            assertEquals(trace,PortalNbt.read(PortalNbt.write(portal)).fieldTrace());
        }
    }
}
