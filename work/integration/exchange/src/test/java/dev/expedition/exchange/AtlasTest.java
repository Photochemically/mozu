package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldAtlas.*;
import static dev.expedition.exchange.AtlasTrades.*;
import static dev.expedition.exchange.AtlasCraft.Manual;
import static dev.expedition.exchange.DepotRules.MC;

class AtlasTest {
    static final String WORLD=MC+"overworld";
    static final Sheet GRID=new Sheet(WORLD,17,0,0,0,false);
    static final Point ORIGIN=new Point(0,0);
    static final UUID OWNER=UUID.randomUUID();

    @Test void optionalRuleFailsClosed()throws Exception{
        var schema=CatalogTest.read("field_atlas","atlas");
        assertEquals(8,FieldAtlas.read(schema));
        assertEquals(0,new Catalog.Load(Catalog.EMPTY,List.of()).atlasPoints());
        for(int n:List.of(-1,0,1,3,8,9)){
            var data=schema.deepCopy();
            data.getAsJsonArray("atlas").get(0).getAsJsonObject().addProperty("points",n);
            var load=Catalog.load(k->k.equals("atlas")?data:null,k->k.equals("atlas"),(k,e)->{});
            assertEquals(n>0 && n<=8?n:0,load.atlasPoints());
        }
        schema.getAsJsonArray("atlas").get(0).getAsJsonObject().addProperty("free",1);
        assertThrows(IllegalArgumentException.class,()->FieldAtlas.read(schema));
    }
    @Test void tradeLessonsAreIndependentPersonalIdempotentAndPersist(){
        var ledger=new CompoundTag();
        ledger.putString("mine","keep");
        assertTrue(learned(ledger,OWNER).isEmpty());
        assertTrue(learn(ledger,OWNER,Lesson.RETURN));
        assertFalse(learn(ledger,OWNER,Lesson.RETURN));
        assertEquals(Set.of(Lesson.RETURN),learned(ledger.copy(),OWNER));
        assertTrue(learn(ledger,OWNER,Lesson.TILES));
        assertEquals(EnumSet.allOf(Lesson.class),learned(ledger.copy(),OWNER));
        assertEquals("keep",ledger.getString("mine"));
        var before=ledger.copy();
        assertThrows(IllegalArgumentException.class,()->learn(ledger,UUID.randomUUID(),Lesson.RETURN));
        assertEquals(before,ledger);
        ledger.getCompound(LEDGER).putInt("Skills",7);
        assertThrows(IllegalArgumentException.class,()->learn(ledger,OWNER,Lesson.TILES));
        ledger.putInt(LEDGER,1);
        assertThrows(IllegalArgumentException.class,()->learned(ledger,OWNER));
    }
    @Test void lessonsOnlyMatchRelevantOffersEvenWhenSellingOut(){
        for(String item:List.of(PAPER,MC+"glass_pane",COMPASS))
            assertEquals(Lesson.TILES,new Deal(item,5,"",0,EM,1,0).match(CART));
        for(String item:List.of(PAPER,BOOK,INK,QUILL))
            assertEquals(Lesson.RETURN,new Deal(item,2,"",0,EM,1,4).match(LIB));
        assertEquals(Lesson.TILES,new Deal(EM,7,"",0,MAP,1,2).match(CART));
        assertEquals(Lesson.RETURN,new Deal(EM,8,"",0,MC+"bookshelf",1,2).match(LIB));
        for(var bad:List.of(new Deal(INK,0,"",0,EM,1,1),new Deal(PAPER,2,"",0,EM,2,1),
                new Deal(EM,5,BOOK,2,MC+"enchanted_book",1,1),new Deal(QUILL,1,"",0,EM,1,-1),
                new Deal(EM,2,"",0,MC+"lantern",1,1),new Deal(MC+"filled_map",1,"",0,EM,1,1),
                new Deal(BOOK,2,INK,1,EM,1,1))){
            assertNull(bad.match(LIB));assertNull(bad.match(CART));
        }
        assertNull(new Deal(PAPER,1,"",0,EM,1,5).match(MC+"farmer"));
    }
    @Test void actualTwoSlotPricesAndRemainingUsesAfterReservingOneSet(){
        var bag=Map.of(PAPER,59,EM,23,COMPASS,3,BOOK,2,INK,1);
        var spare=reserve(bag);
        assertEquals(51,spare.get(PAPER));assertEquals(0,spare.get(INK));
        assertEquals(2,new Deal(PAPER,24,"",0,EM,1,16).batches(spare));
        assertEquals(4,new Deal(PAPER,12,"",0,EM,1,16).batches(spare));
        assertEquals(1,new Deal(PAPER,12,"",0,EM,1,1).batches(spare));
        var explorer=new Deal(EM,8,COMPASS,1,MC+"filled_map",1,4);
        var enchant=new Deal(EM,10,BOOK,1,MC+"enchanted_book",1,4);
        assertEquals(Lesson.TILES,explorer.match(CART));assertEquals(2,explorer.batches(spare));
        assertEquals(Lesson.RETURN,enchant.match(LIB));assertEquals(1,enchant.batches(spare));
        assertEquals(0,reserve(Map.of(PAPER,11)).get(PAPER));
        var prepared=reserve(Map.of(MAP,1,QUILL,2,PAPER,24,COMPASS,1));
        assertEquals(24,prepared.get(PAPER));assertEquals(1,prepared.get(QUILL));
        assertEquals(1,prepared.get(COMPASS));assertEquals(59,bag.get(PAPER));
    }
    @Test void mapBoundsTilingAndWorldBorder(){
        assertEquals(0,GRID.quadrant(new Point(-64,-64)));
        assertEquals(1,GRID.quadrant(new Point(0,-1)));
        assertEquals(2,GRID.quadrant(new Point(-1,0)));
        assertEquals(3,GRID.quadrant(ORIGIN));
        assertFalse(GRID.contains(new Point(64,0)));assertFalse(GRID.contains(new Point(0,-65)));
        assertFalse(new Point(Integer.MIN_VALUE,0).valid());
        assertEquals(List.of("北 0, -128","东 128, 0","南 0, 128","西 -128, 0"),GRID.adjacent());
        for(int scale=0;scale<=4;scale++){
            int n=128<<scale;
            var sheet=new Sheet(WORLD,3,-64-n/2,-64+n/2,scale,true);
            assertTrue(sheet.aligned());assertEquals(n,sheet.width());assertEquals(4,sheet.adjacent().size());
            assertEquals(3,new Sheet(WORLD,3,(BORDER/128)*128,0,0,true).adjacent().size());
            assertTrue(new Sheet(WORLD,3,1,1,scale,false).adjacent().isEmpty());
        }
        assertThrows(IllegalArgumentException.class,()->new Sheet(WORLD,1,0,0,5,false));
    }
    @Test void mapWallUsesSheetDistancesNotPlayerOrPixelOffsets(){
        assertTrue(join(GRID,GRID).contains("共用"));
        assertTrue(join(GRID,new Sheet(WORLD,2,0,0,0,true)).contains("范围相同"));
        assertTrue(join(GRID,new Sheet(WORLD,3,0,128,0,true)).contains("直接接边"));
        assertTrue(join(GRID,new Sheet(WORLD,4,-128,-128,0,false)).contains("不共边"));
        assertTrue(join(GRID,new Sheet(WORLD,5,-256,128,0,false)).contains("西2 格南1 格"));
        assertTrue(join(GRID,new Sheet(WORLD,6,1,0,0,false)).contains("偏离"));
        assertTrue(join(GRID,new Sheet(WORLD,7,64,64,1,true)).contains("比例不同"));
        assertThrows(IllegalArgumentException.class,()->join(GRID,new Sheet("elsewhere",1,0,0,0,true)));
    }
    @Test void transcriptionLimitAccountsForOriginalAndCopyGeneration(){
        assertTrue(copies(0,10).contains("抄 8 本"));assertTrue(copies(1,1).contains("抄 1 本"));
        assertTrue(copies(1,3).contains("不能再抄"));assertTrue(copies(2,8).contains("不能再抄"));
        assertTrue(copies(-1,7).contains("无法辨认"));assertTrue(copies(4,2).contains("无法辨认"));
    }
    @Test void shadeBitsAreNotExploredTerrain(){
        byte[] pixels=new byte[16384];Arrays.fill(pixels,(byte)3);
        assertEquals(0,coverage(pixels).total());
        pixels[0]=4;pixels[1]=(byte)128;pixels[64]=5;pixels[8192]=6;
        var cov=coverage(pixels);
        assertEquals(List.of(2,1,1,0),cov.counts());assertEquals(List.of("东南"),cov.quiet());
        Arrays.fill(pixels,(byte)9);assertEquals(100,coverage(pixels).percent());
        assertTrue(coverage(pixels).quiet().isEmpty());
        assertThrows(IllegalArgumentException.class,()->coverage(new byte[16383]));
    }
    static CompoundTag group(String dimension,Point... sites){
        var n=new CompoundTag();n.putString("dimension",dimension);
        n.putInt("x",41);n.putInt("z",38);
        var data=new ListTag();
        for(var p:sites){
            var entry=new CompoundTag();
            entry.putInt("x",p.x());entry.putInt("z",p.z());entry.putString("hint","do-not-copy");
            data.add(entry);
        }
        n.put("data",data);
        return n;
    }
    static CompoundTag tool(CompoundTag... groups){
        var list=new ListTag();Collections.addAll(list,groups);
        var root=new CompoundTag();root.put("veinData",list);return root;
    }
    @Test void surveyUsesOnlyRealRecordedRowsInTheSameDimensionAndSheet(){
        var inside=new Point(-50,36);
        var malformed=group(WORLD,new Point(4,5));
        malformed.getList("data",10).getCompound(0).putLong("x",1);
        var tool=tool(group(WORLD,inside,ORIGIN,new Point(0,64)),group(WORLD,inside),
            group(MC+"the_end",new Point(3,4)),malformed);
        var original=tool.copy();
        assertEquals(List.of(inside,ORIGIN),samples(tool,GRID));assertEquals(original,tool);
        var pixels=new byte[16384];pixels[0]=7;
        var pages=chart(GRID,coverage(pixels),false,samples(tool,GRID),1);
        assertEquals(2,pages.size());
        assertTrue(pages.get(1).contains("1 / 2"));assertTrue(pages.get(1).contains("-50, 36"));
        assertFalse(pages.toString().contains("41, 38"));assertFalse(pages.toString().contains("do-not-copy"));
        assertFalse(pages.toString().contains("接图"));
        assertThrows(IllegalArgumentException.class,()->chart(GRID,coverage(pixels),true,List.of(new Point(64,1)),8));
    }
    @Test void toolsBoundWorkAndDoNotRepairBrokenData(){
        var sites=new Point[512];Arrays.fill(sites,ORIGIN);
        var huge=tool(group(WORLD,sites),group(WORLD,ORIGIN));
        assertThrows(IllegalArgumentException.class,()->samples(huge,GRID));
        var bad=group(WORLD,ORIGIN);bad.remove("data");
        assertThrows(IllegalArgumentException.class,()->samples(tool(bad),GRID));
        assertTrue(samples(null,GRID).isEmpty());
    }
    @Test void noExplorerDecorationsOrBookMetadataCopied(){
        var tag=new CompoundTag();assertTrue(blank(tag));assertFalse(ordinary(tag));
        tag.putInt("map",4);assertTrue(ordinary(tag));assertFalse(blank(tag));
        var display=new CompoundTag();display.putString("Name","ignore");tag.put("display",display);
        assertTrue(ordinary(tag));display.putInt("MapColor",32);assertFalse(ordinary(tag));
        tag.remove("display");
        for(var name:List.of("Decorations","map_scale_direction","map_to_lock","pages")){
            var odd=tag.copy();odd.putInt(name,1);assertFalse(ordinary(odd));assertFalse(blank(odd));
        }
        var pixels=new byte[16384];Arrays.fill(pixels,(byte)16);
        var pages=chart(GRID,coverage(pixels),true,List.of(ORIGIN),8);
        assertEquals(3,pages.size());assertTrue(pages.get(1).contains("接图"));
        var draft=new Draft(Kind.SURVEY,WORLD,"17",pages);
        var book=draft.manuscript();
        assertEquals(Set.of("pages"),book.getAllKeys());
        assertEquals(pages.get(2),book.getList("pages",8).getString(2));
        assertThrows(IllegalArgumentException.class,()->new Draft(Kind.DRAFT,WORLD,"1",List.of("x".repeat(241))));
    }
    @Test void confirmationIsOneUsePersonalAndCannotBeRedirected(){
        var pending=new Pending();
        var a=new Draft(Kind.DRAFT,WORLD,"17",List.of("A"));
        assertNotEquals(a,new Draft(Kind.DRAFT,WORLD,"18",a.pages()));
        assertNotEquals(a,new Draft(Kind.DRAFT,"elsewhere","17",a.pages()));
        var other=UUID.randomUUID();
        var first=pending.preview(OWNER,0,a);
        var next=pending.preview(OWNER,1,a);
        assertNull(pending.claim(OWNER,2,first));assertNull(pending.claim(other,2,next));
        assertEquals(a,pending.claim(OWNER,60000,next));assertNull(pending.claim(OWNER,60000,next));
        var late=pending.preview(OWNER,100,a);
        assertNull(pending.claim(OWNER,60100,late));
        var lost=pending.preview(OWNER,0,a);pending.forget(OWNER);assertNull(pending.claim(OWNER,1,lost));
        var reload=pending.preview(OWNER,0,a);pending.reset();assertNull(pending.claim(OWNER,1,reload));
    }
    static JourneyBook.Snapshot snapshot(int deaths){
        return new JourneyBook.Snapshot(new JourneyBook.Stock(0,0,0),-1,0,0,deaths,0,Map.of());
    }
    @Test void lastTripSummaryOmitsIdentitySecretsAndOnlyCountsTripDeaths(){
        var trip=new JourneyBook(OWNER,UUID.randomUUID(),FieldKits.Mode.MINE,false,snapshot(6),snapshot(7),2,1,3,Map.of());
        var notes=new TravelReport(List.of(),List.of(new TravelReport.Gain(TravelReport.Topic.FIRST,"secret",false)),List.of("private"));
        var summary=report(trip,notes);
        assertTrue(summary.get(0).contains("倒下 1 次"));
        assertEquals("收队时的见闻\n生物 1\n部分待核",summary.get(1));
        assertFalse(summary.toString().contains(OWNER.toString()));
        assertEquals(1,report(trip,null).size());
        var open=new JourneyBook(OWNER,UUID.randomUUID(),FieldKits.Mode.MINE,false,snapshot(6),null,0,0,0,Map.of());
        assertThrows(IllegalArgumentException.class,()->report(open,null));
    }

    static final StationPlan.Craft BENCH=new StationPlan.Craft(){
        public boolean known(RoomPlan.Piece piece){return false;}
        public boolean accepts(RoomPlan.Piece piece,int index,String item){return false;}
        public Set<BookBinding.Route> bindings(){return EnumSet.allOf(BookBinding.Route.class);}
    };
    static BatchPlan.Bill plan(String tasks,Map<String,Integer> stock,Manual... routes){
        return BatchPlan.parse(tasks,4).run(stock,Map.of(),(task,p)->AtlasCraft.plan(p,task.purpose(),Set.of(routes),BENCH));
    }
    @Test void finishedSuppliesComeFirstAndReplacedRecipesDoNotFakeCrafts(){
        var bill=plan("chart scribe",Map.of(MAP,1,QUILL,1,PAPER,12),Manual.values());
        assertEquals(Map.of(MAP,1,QUILL,1),bill.held());
        assertTrue(bill.needs(false).isEmpty());assertEquals(12,bill.remaining().get(PAPER));
        var missing=plan("chart scribe",Map.of(COMPASS,1,PAPER,8));
        assertEquals(Map.of(MAP,1,QUILL,1),missing.needs(true));assertTrue(missing.held().isEmpty());
    }
    @Test void competingForPaperChangesTheBillWithPriority(){
        var bag=Map.of(COMPASS,1,PAPER,8,INK,1,AtlasCraft.FLUFF,1,MC+"leather",1);
        var first=plan("chart scribe",bag,Manual.values());
        assertEquals(Map.of(BOOK,1),first.needs(false));assertEquals(Map.of(PAPER,3),first.needs(true));
        var reverse=plan("scribe chart",bag,Manual.values());
        assertEquals(Map.of(PAPER,3),reverse.needs(false));assertEquals(8,reverse.held().get(PAPER));
        assertEquals(List.of(BOOK,AtlasCraft.FEATHER,QUILL),reverse.lines().get(0).row().work.stream().map(StationPlan.Work::product).toList());
        assertEquals(Map.of(AtlasCraft.FEATHER,1),plan("scribe",bag,Manual.SCRIBE).needs(false));
    }
    @Test void conditionalPulpDoesNotDoubleCountOrInventACraftedMap(){
        var bag=Map.of(PAPER,5,COMPASS,1,"silentgear:flax_fiber",4);
        var bill=plan("chart scribe",bag,Manual.values());
        assertEquals(3,bill.needs(false).get(PAPER));
        assertEquals(4,bill.needs(true).get(PAPER));
        var chart=bill.lines().get(0).row();
        assertTrue(chart.work.isEmpty());assertTrue(chart.notes.get(0).contains("1000 mB"));
        assertEquals(4,bill.held().get("silentgear:flax_fiber"));
    }
}
