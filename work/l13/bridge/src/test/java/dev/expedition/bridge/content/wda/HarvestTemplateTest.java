package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.HarvestBudget.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static dev.expedition.bridge.content.wda.HarvestReceiptTest.*;
import static dev.expedition.bridge.content.wda.StructureMaterialTest.*;
import static dev.expedition.bridge.content.wda.WdaTemplateFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class HarvestTemplateTest {
    private static final BlockBounds BOX=new BlockBounds(-400,-50,-400,400,300,400);

    @Test void inspectionSkipsUnloadedAndEscapedSamplesAndNeverRevisesTheReceipt() {
        var r=receipt(Map.of(Kind.BOOKSHELF,shelves(1449),Kind.COAL_BLOCK,new long[]{pos(5),pos(7)}),LIVE);
        var before=r.snapshot();
        var missing=HarvestInspection.inspect(before,BOX,p->null);
        assertEquals(3,num(missing,"unloaded"));assertEquals(0,num(missing,"matches"));
        var changed=HarvestInspection.inspect(before,BOX,p->"minecraft:air");
        assertEquals(3,num(changed,"changed"));
        var outside=HarvestInspection.inspect(before,new BlockBounds(1000,5,1000,1010,10,1010),p->fail("escaped"));
        assertEquals(3,num(outside,"outside"));
        assertEquals(before,r.snapshot());
        assertEquals(0,HarvestInspection.inspect(receipt(Map.of(),LIVE).snapshot(),BOX,p->fail("empty"))
                .getAsJsonArray("samples").size());
    }

    // Read actual palette and positions. Only the chunk/block I/O is simulated. These are never full starts.
    @Test void originalsAcrossRotationsAndBoundariesUseTheRuntimeQueueAndExactReceipts() throws Exception {
        assertEquals(HASH,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(JAR))));
        var kinds=new HashMap<String,Kind>();
        for(var k:Kind.values())kinds.put(k.id,k);
        var report=new JsonArray();
        for(String target:List.of("bathhouse","mechanical_nest")) {
            var templates=templates(target);
            var expected=target.equals("bathhouse")?Map.of("top_5",148)
                    :Map.of("rooms_8",87,"roof_1",111,"towers_8_special",1449,"crossing_5",60);
            for(String name:new TreeSet<>(expected.keySet())) {
                var origin=templates.get(name);
                assertNotNull(origin,name);assertFalse(origin.pools().isEmpty(),name);
                for(var rotation:Rotation.values()) {
                    var part=new Placed(origin,new BlockPos(-17,64,15),rotation);
                    var src=new TreeMap<Long,Map<BlockPos,Kind>>();
                    for(var b:origin.blocks()) {
                        var k=kinds.get(b.id());
                        if(k==null)continue;
                        var point=part.at(b.pos());
                        assertTrue(BOX.contains(point.getX(),point.getY(),point.getZ()));
                        assertNull(src.computeIfAbsent(ChunkPos.asLong(point),ignored->new HashMap<>()).put(point,k));
                    }
                    var index=new MaterialCapture.Index<Kind>(HarvestBudget.MAX_SOURCES);
                    for(var group:src.entrySet()) {
                        group.getValue().forEach(index::wrote);
                        index.placed(group.getKey());
                    }
                    var stage=new HarvestPlacement();
                    for(var group:src.descendingMap().entrySet())index.consume(group.getKey(),group.getValue()::get,stage::accept);
                    assertTrue(index.complete());
                    var input=stage.positions();
                    assertEquals((int)expected.get(name),input.values().stream().mapToInt(a->a.length).sum());
                    for(int tier=1;tier<=5;tier++) {
                        var queue=new HarvestPlacement();
                        var actual=new HashMap<Long,String>();
                        input.forEach((k,ids)->{
                            for(long id:ids){queue.accept(BlockPos.of(id),k);actual.put(id,k.id);}
                        });
                        int cap=TierCatalog.units("dungeons_arise:"+target,tier,17);
                        var r=HarvestReceipt.allocate(LIVE,queue.positions(),cap,cap*30/100,p->actual.containsKey(p));
                        queue.plan(r,true);
                        int steps=0,writes=0;
                        while(!queue.done()) {
                            assertTrue(++steps<=actual.size());
                            int amount=queue.remaining();
                            int size=actual.size();
                            queue.advance((key,tasks)->HarvestPlacement.drain(tasks,128,()->false,
                                id->{
                                    assertEquals(key.longValue(),ChunkPos.asLong(BlockPos.of(id)));
                                    return kinds.get(actual.get(id));
                                },row->row.kind().id.equals(actual.replace(row.pos(),row.kind().replacement)),
                                row->actual.get(row.pos()).equals(row.kind().replacement)));
                            assertEquals(size,actual.size());assertTrue(amount-queue.remaining()<=128);
                        }
                        var out=r.snapshot();
                        int retained=0;
                        for(String id:actual.values()) {
                            var k=kinds.get(id);
                            if(k==null)writes++;
                            else if(!k.watch())retained+=k.cost36;
                        }
                        for(var e:input.entrySet())if(e.getKey().watch())for(long id:e.getValue())
                            assertEquals(e.getKey().id,actual.get(id));
                        assertEquals(retained,num(out,"debit36"));assertEquals(writes,num(out,"replaced"));
                        var inspect=HarvestInspection.inspect(out,BOX,p->actual.get(p.asLong()));
                        assertTrue(num(inspect,"matches")>0);
                        assertEquals(inspect.getAsJsonArray("samples").size(),num(inspect,"matches"));
                        var row=new JsonObject();
                        row.addProperty("piece",origin.resource());row.addProperty("tier",tier);
                        row.addProperty("rotation",rotation.name());row.addProperty("steps",steps);
                        row.addProperty("chunks",src.size());row.addProperty("cap36",cap);
                        row.addProperty("positions",actual.size());row.addProperty("debit36",retained);
                        row.addProperty("replaced",writes);report.add(row);
                    }
                }
            }
        }
        assertEquals(100,report.size());
        Files.createDirectories(Path.of("build/reports"));
        Files.writeString(Path.of("build/reports/b4-harvest-layouts.json"),report.toString());
    }
}
