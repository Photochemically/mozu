package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import static dev.expedition.bridge.content.wda.AviaryGallery.Part;
import static org.junit.jupiter.api.Assertions.*;

class AviaryPocketTest {
    @Test void rotatedPaletteVisitsPreserveEveryBlockAndItsNbtInNativeOrder()throws Exception{
        var data=manifest().getAsJsonObject("origins");
        var caches=new EnumMap<Rotation,AviarySlices>(Rotation.class);
        for(var r:Rotation.values())caches.put(r,new AviarySlices());
        try(var jar=new ZipFile("libs/DungeonsArise-1.20.x-2.1.58-release.jar")){
            for(var entry:data.entrySet()){
                var id=entry.getKey().split(":")[1];
                var blocks=new ArrayList<net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo>();
                try(var in=jar.getInputStream(jar.getEntry("data/dungeons_arise/structures/"+id+".nbt"))){
                    for(var tag:NbtIo.readCompressed(in).getList("blocks",10)){
                        var row=(CompoundTag)tag;
                        var pos=row.getList("pos",3);
                        blocks.add(new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo(
                                new BlockPos(pos.getInt(0),pos.getInt(1),pos.getInt(2)),null,
                                row.contains("nbt")?row.getCompound("nbt"):null));
                    }
                }
                for(var turn:Rotation.values()){
                    var origin=point(entry.getValue()).rotate(turn).offset(-107,32,53);
                    var expected=new HashMap<Long,List<Object>>();
                    for(var block:blocks){
                        var p=block.pos().rotate(turn).offset(origin);
                        long key=net.minecraft.world.level.ChunkPos.asLong(Math.floorDiv(p.getX(),16),Math.floorDiv(p.getZ(),16));
                        expected.computeIfAbsent(key,k->new ArrayList<>()).add(block);
                    }
                    for(var pair:expected.entrySet()){
                        var got=caches.get(turn).select(origin,turn,blocks,pair.getKey());
                        assertEquals(pair.getValue().size(),got.size());
                        for(int n=0;n<got.size();n++)assertSame(pair.getValue().get(n),got.get(n));
                    }
                }
            }
        }
        for(var cache:caches.values()){
            cache.finish();
            var view=new JsonObject();cache.describe(view);
            var work=view.getAsJsonObject("paletteWork");
            assertEquals(27,work.get("templates").getAsInt());
            assertEquals(0,work.get("fullPasses").getAsInt());
            assertEquals(687636,work.get("after").getAsInt());
            assertTrue(work.get("before").getAsInt()>687636*6);
            System.out.println("Aviary nonempty clip visits "+work);
        }
    }
    @Test void changedPaletteOrRotationAtAnExistingOriginUsesOriginalInput(){
        var cache=new AviarySlices();
        var info=new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo(BlockPos.ZERO,null,null);
        var first=List.of(info);
        var other=new ArrayList<>(first);
        assertTrue(cache.select(BlockPos.ZERO,Rotation.NONE,first,1L).isEmpty());
        assertSame(first,cache.select(BlockPos.ZERO,Rotation.CLOCKWISE_90,first,1L));
        assertSame(other,cache.select(BlockPos.ZERO,Rotation.NONE,other,1L));
        assertSame(info,cache.select(BlockPos.ZERO,Rotation.NONE,first,0L).get(0));
    }
    private static final WdaStructurePlanner.Environment ENV=new WdaStructurePlanner.Environment(50,6,4,8,
            IslandPlan.Surface.VOID,0,false,DungeonSpec.EntryMode.START_DECK);
    private static JsonObject manifest() throws Exception{
        return JsonParser.parseString(Files.readString(Path.of("src/main/resources/aviary-v8.json"))).getAsJsonObject();
    }
    private static BlockPos point(JsonElement e){
        var a=e.getAsJsonArray();
        return new BlockPos(a.get(0).getAsInt(),a.get(1).getAsInt(),a.get(2).getAsInt());
    }
    private static final BlockPos ORIGIN=new BlockPos(-301,19,171);
    private static List<WdaTemplatePiece> graph(Rotation r,int variant)throws Exception{
        var data=manifest();
        var graph=new ArrayList<WdaTemplatePiece>();
        var origins=data.getAsJsonObject("origins");
        for(var e:origins.entrySet()){
            var origin=point(e.getValue()).rotate(r).offset(ORIGIN);
            var end=new BlockPos(47,31,47).rotate(r).offset(origin);
            graph.add(new WdaTemplatePiece(e.getKey(),origin,r,new BlockBounds(Math.min(origin.getX(),end.getX()),
                    origin.getY(),Math.min(origin.getZ(),end.getZ()),Math.max(origin.getX(),end.getX()),end.getY(),
                    Math.max(origin.getZ(),end.getZ())),false));
        }
        for(var e:data.getAsJsonArray("sockets")){
            var p=point(e).rotate(r).offset(ORIGIN);
            var candidates=data.getAsJsonObject("cages").entrySet().stream()
                    .filter(c->c.getValue().equals(e.getAsJsonArray().get(3))).toList();
            String id=candidates.get(variant%candidates.size()).getKey();
            graph.add(new WdaTemplatePiece(id,p,Rotation.values()[variant],new BlockBounds(p.getX(),p.getY(),p.getZ(),
                    p.getX(),p.getY()+1,p.getZ()),false));
        }
        return graph;
    }
    @Test void originalPaintingAnchorsSurviveRotationTranslationAndChunkSeams()throws Exception{
        for(var rotation:Rotation.values()){
            var lay=AviaryLayout.inspect(graph(rotation,0),ENV).move(32,-6,-91);
            var origin=ORIGIN.offset(32,-6,-91);
            int shifted=0;
            for(var row:manifest().getAsJsonArray("paintings")){
                var p=row.getAsJsonArray();
                double x=p.get(3).getAsDouble(),y=p.get(4).getAsDouble(),z=p.get(5).getAsDouble();
                for(int turn=0;turn<rotation.ordinal();turn++){
                    double last=x;x=1-z;z=last;
                }
                var center=BlockPos.containing(x,y,z).offset(origin);
                var expected=point(row).rotate(rotation).offset(origin);
                assertEquals(expected,lay.paintingAnchors.get(center));
                if(!center.equals(expected))shifted++;
            }
            assertEquals(new int[]{13,12,12,13}[rotation.ordinal()],shifted);
        }
    }
    @Test void assembliesRotateAsOneFrameWithAllCageAlternatives()throws Exception{
        for(var r:Rotation.values())for(int i=0;i<3;i++){
            var graph=graph(r,i);
            var lay=AviaryLayout.inspect(graph,ENV);
            assertEquals(36,lay.cages.size());assertEquals(13,lay.crystals.size());
            var moved=lay.move(320,-17,-180);
            for(var p:AviaryGallery.PLAN.cells.keySet())
                assertEquals(p.rotate(r).offset(ORIGIN).offset(320,-17,-180),moved.at(p));
            for(var p:lay.cages.keySet())assertEquals(lay.cages.get(p),moved.cages.get(p.offset(320,-17,-180)));
            for(var p:lay.fixtures)assertTrue(graph.stream().anyMatch(b->b.bounds().contains(p.pos().getX(),p.pos().getY(),p.pos().getZ())));
        }
    }
    @Test void refusesTruncatedSwappedMisalignedAndForeignPieces()throws Exception{
        var g=graph(Rotation.NONE,0);
        assertThrows(IllegalArgumentException.class,()->AviaryLayout.inspect(g.subList(0,62),ENV));
        Collections.swap(g,0,2);
        assertThrows(IllegalArgumentException.class,()->AviaryLayout.inspect(g,ENV));
        Collections.swap(g,0,2);
        var saved=g.get(7);
        g.set(7,g.get(6));
        assertThrows(IllegalArgumentException.class,()->AviaryLayout.inspect(g,ENV));
        g.set(7,new WdaTemplatePiece(saved.id(),saved.origin().east(),saved.rotation(),saved.bounds().move(1,0,0),false));
        assertThrows(IllegalArgumentException.class,()->AviaryLayout.inspect(g,ENV));
        g.set(7,saved);
        var cage=g.get(31);
        g.set(31,new WdaTemplatePiece("dungeons_arise:other",cage.origin(),cage.rotation(),cage.bounds(),false));
        assertThrows(IllegalArgumentException.class,()->AviaryLayout.inspect(g,ENV));
    }
    @Test void nativeVolumesLeaveEveryGalleryCellAndEveryExitClear()throws Exception{
        var plan=AviaryGallery.PLAN;
        var checked=new HashSet<BlockPos>(plan.cells.keySet());
        for(var d:AviaryGallery.DOORS)for(var p:BlockPos.betweenClosed(d.offset(-1,-1,-1),d.offset(1,2,1)))checked.add(p.immutable());
        var sample=new HashMap<BlockPos,String>();
        for(var p:checked)assertTrue(p.getY()>=0&&p.getY()<96);
        try(var jar=new ZipFile(WdaTemplateFixture.JAR.toFile())){
            for(var e:manifest().getAsJsonObject("origins").entrySet()){
                String path="data/dungeons_arise/structures/"+e.getKey().split(":")[1]+".nbt";
                try(var in=jar.getInputStream(jar.getEntry(path))){
                    var t=NbtIo.readCompressed(in);var base=point(e.getValue());
                    var palette=t.getList("palette",10);
                    for(var raw:t.getList("blocks",10)){
                        var b=(CompoundTag)raw;var xyz=b.getList("pos",3);
                        var pos=base.offset(xyz.getInt(0),xyz.getInt(1),xyz.getInt(2));
                        if(!checked.contains(pos))continue;
                        var key=palette.getCompound(b.getInt("state")).getString("Name");
                        if(key.equals("minecraft:jigsaw"))key=b.getCompound("nbt").getString("final_state");
                        sample.put(pos,key);
                    }
                }
            }
        }
        for(var p:checked){
            String k=sample.getOrDefault(p,"minecraft:air");
            if(plan.cells.get(p)==Part.SUPPORT||AviaryGallery.DOORS.stream().anyMatch(d->d.getY()==9&&p.getY()==8)){
                assertEquals(InteriorBlockRules.Type.SUPPORT,InteriorBlockRules.classify(k,"",false,false),p+" "+k);
            }else assertEquals("minecraft:air",k,p.toString());
        }
        for(var p:AviaryGallery.DOORS){
            for(var v:BlockPos.betweenClosed(p.offset(-1,-1,-1),p.offset(1,2,1))){
                var role=plan.cells.get(v);
                if(v.getY()<p.getY())assertTrue(p.getY()==9||role==Part.FLOOR,v.toString());
                else assertTrue(role==null||role==Part.CLEAR,v.toString());
            }
        }
    }
    @Test void shaftHasContinuousBackingAndEachExitHasADryAlternativePath(){
        var a=AviaryGallery.PLAN;
        assertEquals(84,a.rise);assertEquals(20,a.landings.size());
        for(int y=9;y<=94;y++){
            var rung=new BlockPos(72,y,71);
            assertEquals(Part.LADDER,a.cells.get(rung));
            assertTrue(Set.of(Part.WALL,Part.LIGHT).contains(a.cells.get(rung.north())));
            assertEquals(Part.WALL,a.cells.get(rung.east()));assertEquals(Part.WALL,a.cells.get(rung.west()));
        }
        var queue=new ArrayDeque<BlockPos>();queue.add(new BlockPos(72,9,71));
        var reached=new HashSet<BlockPos>();
        while(!queue.isEmpty()){
            var p=queue.removeFirst();if(!reached.add(p))continue;
            for(var face:Direction.values()){
                var q=p.relative(face);
                if(face.getAxis().isVertical()&&(a.cells.get(p)!=Part.LADDER||a.cells.get(q)!=Part.LADDER))continue;
                if(a.walk.contains(q)&&!AviaryGallery.DOORS.contains(q))queue.add(q);
            }
        }
        assertEquals(a.walk.size()-4,reached.size());
        assertTrue(reached.containsAll(a.landings));
        for(var level:AviaryGallery.LEVELS)assertTrue(reached.contains(new BlockPos(72,level,72)));
    }
    private static PortalRecord portal(int tier){
        var f=AcceptanceFixtures.withSiteCases().stream().filter(g->g.id().equals("aviary_"+tier)).findFirst().orElseThrow();
        var p=f.record(new PortalRecord.Site(SourceDimensions.OVERWORLD,0,64,0),f.defaultSeed());
        var dim=TechSupplies.DIMENSION;
        p.reserve(AviarySite.TARGET,new PortalRecord.Destination(dim,18,new BlockBounds(-10,0,-10,180,120,180),
                new PortalRecord.Site(dim,1,64,1)));
        p.generationStarted();p.resolveWdaStartRoomArrival(new PortalRecord.Site(dim,71,9,75));
        return p;
    }
    @Test void everySignedSiteKeepsItsQuotaThroughReverseOpenAndReload()throws Exception{
        for(int tier=1;tier<=5;tier++){
            var p=portal(tier);var ledger=new GemLedger();
            var account=new GemLedger.Account(p,new GemBudget.Rules(15,true));
            var sites=new ArrayList<TechSupplies.Site>();
            for(var e:manifest().getAsJsonArray("boxes")){
                var c=point(e);var s=new TechSupplies.Site(c.getX(),c.getY(),c.getZ(),e.getAsJsonArray().get(3).getAsString());
                assertTrue(account.stamp(p,s,27,new CompoundTag()));sites.add(s);
            }
            account.endow(new SiteEndowment(AviarySite.stock36(tier),List.of()));
            assertTrue(ledger.register(account));p.generationComplete();
            int remaining=TierCatalog.units(AviarySite.TARGET,tier,37)-AviarySite.stock36(tier);
            assertEquals(remaining,account.remainingUnits());
            Collections.reverse(sites);
            int diamonds=0,metal=0;
            for(var s:sites){
                var claim=ledger.open(p,s,27,p.id(),0);
                var quota=claim.quota();
                diamonds+=quota.diamonds();metal+=quota.fragments();
                if(metal>0&&quota.fragments()>0)assertEquals(AviarySite.TREASURE,s.table());
                var offer=new Offer(Group.BULK,36,0,0,false);
                var held=claim.hold(List.of(new Line(offer,64))).held();
                claim.finish(false,held);
                var restored=GemLedger.load(GemLedgerTest.round(ledger.save(new CompoundTag())));
                assertEquals(ledger.snapshot(p),restored.snapshot(p));
                assertTrue(restored.snapshot(p).get("remaining36").getAsInt()>=0);
                ledger=restored;
                assertEquals(GemBudget.Decision.REPLAY,ledger.open(p,s,27,p.id(),0).decision);
            }
            assertEquals(new int[]{0,0,3,6,9}[tier-1],diamonds);
            assertEquals(new int[]{0,0,1,2,5}[tier-1],metal);
            var corrupt=ledger.save(new CompoundTag());
            corrupt.getList("Accounts",10).getCompound(0).getCompound("InitialV1").putInt("Stock36",1);
            assertThrows(IllegalArgumentException.class,()->GemLedger.load(corrupt));
        }
    }
    @Test void tableIdentityAndSeedBreakTiesWithoutDependingOnOpeningOrder(){
        var c=new ArrayList<FoundryBudget.Chest>();
        AviarySite.TABLES.forEach((key,n)->{
            for(int i=0;i<n;i++)c.add(new FoundryBudget.Chest(new UUID(0,c.size()),key,5));
        });
        var shares=AviarySite.shares(5,c);
        Collections.reverse(c);
        assertEquals(shares,AviarySite.shares(5,c));
        c.set(0,c.get(1));
        assertThrows(IllegalArgumentException.class,()->AviarySite.shares(5,c));
        c.remove(0);
        assertThrows(IllegalArgumentException.class,()->AviarySite.shares(5,c));
    }
    @Test void coversThreeRootsAndFortressSubtable(){
        for(String path:("netherite_scrap netherite_ingot diamond splash_potion potion totem_of_undying wither_skeleton_skull "+
                "paper sugar magma_cream brewing_stand glistering_melon_slice pumpkin_pie golden_carrot enchanted_golden_apple "+
                "golden_apple experience_bottle gold_ingot diamond_sword crossbow diamond_boots diamond_helmet diamond_leggings "+
                "diamond_chestplate book enchanted_book iron_ingot flint_and_steel nether_wart saddle golden_horse_armor "+
                "diamond_horse_armor iron_horse_armor obsidian golden_sword golden_chestplate").split(" ")){
            String id="minecraft:"+path;
            for(int t=1;t<=5;t++){
                var q=AviarySite.price(t,id,null,BuildingBudget.quote(t,id,0,false,null,true));
                assertTrue(q==Offer.BLOCK||q.price()>0,id+" at tier "+t);
            }
        }
        for(String path:List.of("diamond","diamond_boots","netherite_scrap","netherite_ingot","totem_of_undying"))
            assertSame(Offer.BLOCK,AviarySite.price(2,"minecraft:"+path,null,Offer.PASS));
        assertFalse(TierCatalog.eligible(AviarySite.TARGET,MiningSite.TREASURE));
    }
    @Test void originalCagesReserveRoomForRiders(){
        for(String id:List.of("skeleton","guardian","creeper","phantom"))assertEquals(0,AviarySite.cap(1,"minecraft:"+id));
        assertEquals(0,AviarySite.cap(2,"minecraft:guardian"));
        assertEquals(1,AviarySite.cap(3,"minecraft:guardian"));
        assertEquals(2,AviarySite.cap(5,"minecraft:phantom"));
        assertEquals(0,AviarySite.cap(5,"minecraft:other"));
    }
}
