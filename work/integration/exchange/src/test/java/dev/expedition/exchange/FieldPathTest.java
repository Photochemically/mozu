package dev.expedition.exchange;

import com.google.gson.JsonParser;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldPath.BASE;

class FieldPathTest {
    @Test void compactListShowsOneStartedGoalAndFullModeKeepsAll(){
        var finished=task("hearth",2);
        var unstarted=task("harvest",2,"plot","eat");
        var trade=task("fair",2,"trade");
        var paths=List.of(finished,unstarted,trade);
        assertEquals(List.of(trade),FieldPath.visible(paths,false));
        assertEquals(paths,FieldPath.visible(paths,true));
        assertEquals(List.of(unstarted),FieldPath.visible(List.of(finished,unstarted),false));
        assertTrue(FieldPath.visible(List.of(finished),false).isEmpty());
    }
    @Test void absentOrEmptyPathsDoNotBecomeNextActions(){
        assertTrue(FieldPath.visible(List.of(),false).isEmpty());
        assertTrue(FieldPath.visible(List.of(task("hearth",0)),false).isEmpty());
    }
    private static Trail.Route task(String id,int total,String... todo) {
        return new Trail.Route(BASE+id,total,Arrays.stream(todo).map(List::of).toList());
    }

    @Test void absentPartialAndCompletedTasksNeverCreateChores() {
        var start=task("hearth",2,"light","meal");
        var none=task("hearth",0);
        var done=task("hearth",2);
        var newTask=task("survey",2,"kit","find");
        assertSame(start,FieldPath.preferred(List.of(start,newTask),null));
        assertNull(FieldPath.preferred(List.of(none,newTask,done),null));
        assertNull(FieldPath.preferred(List.of(),null));
        assertEquals("已完成",FieldPath.hint(done));
    }

    @Test void nearestPersonalTaskWinsUnlessALaterMilestoneIsCloser() {
        var trade=task("fair",2,"trade");
        var works=task("provision",3,"ration");
        var partial=task("survey",2,"find");
        var later=task("late_tech",5,"last");
        assertSame(trade,FieldPath.preferred(List.of(trade,partial),null));
        assertSame(works,FieldPath.preferred(List.of(partial,works),trade));
        assertNull(FieldPath.preferred(List.of(partial,works),later));
        assertTrue(FieldPath.hint(trade).contains("交易"));
        assertTrue(FieldPath.hint(works).contains("吃"));
        assertEquals("查看进度说明",FieldPath.hint(task("unknown",1,"unknown")));
    }

    @Test void everyConfiguredRequirementHasAnActionAndStableOrdering() throws Exception {
        var path=Path.of(System.getProperty("modulesDir"),"field_path.json");
        var entries=JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonArray("entries");
        var order=new ArrayList<String>();
        for(var row:entries){
            var data=row.getAsJsonObject();
            var id=data.get("id").getAsString();
            order.add(id);
            for(String key:data.getAsJsonObject("objectives").keySet()){
                assertNotEquals("查看进度说明",FieldPath.hint(task(id,1,key)),key);
                assertEquals(1,FieldPath.tips(task(id,1,key)).size(),key);
            }
        }
        assertEquals(FieldPath.IDS,order);
    }

    @Test void originalAndAlternateRoutesAreOneClaimEvenAfterAnUpgrade() throws Exception {
        var catalog=Catalog.read(null,CatalogTest.choices()).withRoutes(CatalogTest.routes())
                .withFieldPath(links(true),true);
        var craft=catalog.nodes().stream().filter(n->n.id().equals("craft")).findFirst().orElseThrow();
        var works=catalog.nodes().stream().filter(n->n.id().equals("works")).findFirst().orElseThrow();
        assertTrue(craft.unlocked((BASE+"handwork")::equals));
        assertTrue(craft.unlocked((BASE+"early_crafting")::equals));
        assertFalse(craft.unlocked((BASE+"fair")::equals));
        for(String branch:List.of("provision","assembly","arcana")){
            assertFalse(works.unlocked((BASE+branch)::equals));
            assertTrue(works.unlocked(Set.of(BASE+"mid_processing",BASE+branch)::contains));
        }
        assertFalse(works.unlocked((BASE+"mid_processing")::equals));
        var saved=new CompoundTag();
        var rewards=new CompoundTag();
        saved.put(Claims.KEY,rewards);
        assertEquals(Claims.Status.READY,Claims.status(saved,craft,(BASE+"handwork")::equals));
        rewards.putString("craft","gear");
        rewards.putString("works","materials");
        assertEquals(Claims.Status.CLAIMED,Claims.status(saved.copy(),craft,(BASE+"handwork")::equals));
        assertEquals(Claims.Status.CLAIMED,Claims.status(saved.copy(),works,any->true));
        rewards.putString("works","broken");
        assertEquals(Claims.Status.INVALID,Claims.status(saved,works,any->true));
    }

    private static com.google.gson.JsonObject links(boolean withRations){
        var root=new com.google.gson.JsonObject();
        root.addProperty("schema",1);
        root.addProperty("craft",BASE+"handwork");
        if(withRations)root.addProperty("works",BASE+"provision");
        return root;
    }

    @Test void missingDisabledOrDamagedLinkPreservesAllPreviousChoices() throws Exception {
        var original=Catalog.read(null,CatalogTest.choices()).withRoutes(CatalogTest.routes());
        var partial=original.withFieldPath(links(false),false);
        assertEquals(original.nodes().stream().skip(1).toList(),partial.nodes().stream().skip(1).toList());
        assertTrue(partial.nodes().get(0).unlocked((BASE+"handwork")::equals));
        assertThrows(IllegalArgumentException.class,()->original.withFieldPath(links(true),false));
        assertThrows(IllegalArgumentException.class,()->partial.withFieldPath(links(false),false));
        var files=new HashMap<String,com.google.gson.JsonObject>();
        files.put("choices",CatalogTest.choices());
        files.put("routes",CatalogTest.routes());
        assertEquals(original,Catalog.load(files::get,files::containsKey,(n,e)->fail(n)).catalog());
        var bad=links(false);
        bad.addProperty("craft",BASE+"hearth");
        files.put("field_path",bad);
        var result=Catalog.load(files::get,files::containsKey,(n,e)->{});
        assertEquals(original,result.catalog());
        assertEquals(List.of("field_path"),result.invalid());
        files.put("field_path",links(false));
        assertEquals(partial,Catalog.load(files::get,files::containsKey,(n,e)->fail(n)).catalog());
    }

    @Test void completedStepsNeverReappearInRecipeAdvice() {
        assertEquals(3,FieldPath.tips(task("provision",3,"cloth","casing","ration")).size());
        var pending=FieldPath.tips(task("provision",3,"casing"));
        assertEquals(1,pending.size());
        assertTrue(pending.get(0).contains("黄铜锭"));
        assertTrue(FieldPath.tips(task("provision",3)).isEmpty());
        assertTrue(FieldPath.tips(new Trail.Route(BASE+"survey",1,List.of(List.of("kit","find")))).isEmpty());
    }

    @Test void completePackReloadKeepsEveryOldBranchAndNeverDropsTheProductionGate() throws Exception {
        var files=new HashMap<String,com.google.gson.JsonObject>();
        files.put("choices",CatalogTest.choices());
        files.put("routes",CatalogTest.routes());
        files.put("rations",FieldRationTest.data());
        files.put("field_path",links(true));
        var active=Catalog.load(files::get,files::containsKey,(n,e)->fail(n));
        assertTrue(active.invalid().isEmpty());
        assertTrue(active.rations());
        var works=active.catalog().nodes().stream().filter(n->n.id().equals("works")).findFirst().orElseThrow();
        assertEquals(List.of(List.of(BASE+"mid_processing"),List.of(BASE+"assembly",BASE+"arcana",BASE+"provision")),works.requirements());
        var original=CatalogTest.choices();
        for(var raw:original.getAsJsonArray("nodes")){
            var node=raw.getAsJsonObject();
            if(node.get("id").getAsString().equals("works"))node.getAsJsonArray("requirements").remove(0);
        }
        assertThrows(IllegalArgumentException.class,()->Catalog.read(null,original).withFieldPath(links(true),true));
        files.remove("field_path");
        var after=Catalog.load(files::get,files::containsKey,(n,e)->fail(n));
        assertEquals(Catalog.read(null,CatalogTest.choices()).withRoutes(CatalogTest.routes()),after.catalog());
    }

    @Test void householdDoesNotGrantLateCatalog() {
        var path=FieldPath.IDS.stream().map(s->BASE+s).toList();
        assertEquals(Catalog.Stage.START,Catalog.stage(id->path.contains(id) && !id.endsWith("handwork")));
        assertEquals(Catalog.Stage.EARLY,Catalog.stage(path::contains));
        assertEquals(Catalog.Stage.MID,Catalog.stage(id->path.contains(id)||id.equals(BASE+"mid_processing")));
    }
}
