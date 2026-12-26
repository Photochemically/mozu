package dev.expedition.bridge.worldgen;

import java.util.*;
import java.util.jar.JarFile;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.worldgen.FarmWork.Phase.*;

class FarmSiteTest {
    static final FarmSite farm=new FarmSite(new BlockPos(-456,65,890),Rotation.CLOCKWISE_90);
    @Test void randomSpreadCoordinatesUseVanillaSaltAndSignedRegionMath(){
        var vanilla=new net.minecraft.world.level.levelgen.WorldgenRandom(
                new net.minecraft.world.level.levelgen.LegacyRandomSource(0L));
        for(int[] config:new int[][]{{65,6,373118085},{34,8,10387312}}){
            int spacing=config[0],range=spacing-config[1];
            for(int x=-8;x<=8;x++)for(int z=-8;z<=8;z++){
                vanilla.setLargeFeatureWithSalt(-9303127L,x,z,config[2]);
                var expected=new Random(-9303127L+341873128712L*x+132897987541L*z+config[2]);
                assertEquals(expected.nextInt(range),vanilla.nextInt(range));
                assertEquals(expected.nextInt(range),vanilla.nextInt(range));
            }
        }
    }
    @Test void oneCopyPerShuffleOnlyInFiveVanillaHousingPools(){
        var extra="immersiveengineering:village/houses/other";
        for(String theme:dev.expedition.bridge.domain.FieldTemplates.THEMES){
            var key="minecraft:village/"+theme+"/houses";
            var house=key+"/"+theme+"_small_house_1";
            var deck=new ArrayList<>(List.of(house,"","other:village/houses/plains_engineer",house,extra));
            for(String job:dev.expedition.bridge.domain.FieldEdition.JOBS){
                var entry="immersiveengineering:village/houses/"+theme+"_"+job;
                deck.add(0,entry);deck.add(entry);
            }
            var original=List.copyOf(deck);
            var filtered=VillageHousing.select(key,original,x->x,true);
            assertEquals(List.of(house,"","other:village/houses/plains_engineer",house,extra),filtered.pieces());
            assertEquals(10,filtered.count());assertEquals(2,filtered.vanilla());assertEquals(5,filtered.offered().size());
            var baseline=VillageHousing.select(key,original,x->x,false);
            assertSame(original,baseline.pieces());assertEquals(filtered.offered(),baseline.offered());
            assertEquals(deck,original);
            for(var unknown:List.of("mod:village/"+theme+"/houses",key+"_extra","minecraft:village/"+theme+"/streets","minecraft:empty"))
                assertSame(original,VillageHousing.select(unknown,original,x->x,true).pieces());
        }
    }
    private static CompoundTag source()throws Exception{
        String bic=System.getenv("MOZU_BIC_JAR");
        Assumptions.assumeTrue(bic!=null);
        try(var jar=new JarFile(bic);var in=jar.getInputStream(jar.getJarEntry("data/born_in_chaos_v1/structures/mini_ferma.nbt"))){
            return NbtIo.readCompressed(in);
        }
    }
    @Test void actualC1WalkwayMatchesEveryRotation()throws Exception{
        var template=source();
        var palette=template.getList("palette",Tag.TAG_COMPOUND);
        var blocks=new HashMap<BlockPos,CompoundTag>();
        for(var element:template.getList("blocks",Tag.TAG_COMPOUND)){
            var b=(CompoundTag)element;
            var p=b.getList("pos",Tag.TAG_INT);
            blocks.put(new BlockPos(p.getInt(0),p.getInt(1),p.getInt(2)),palette.getCompound(b.getInt("state")));
        }
        for(int z=3;z<=10;z++){
            assertEquals("minecraft:wheat",blocks.get(new BlockPos(6,1,z)).getString("Name"));
            assertTrue(Set.of("minecraft:grass_block","minecraft:coarse_dirt","minecraft:grass_path")
                    .contains(blocks.get(new BlockPos(7,0,z)).getString("Name")));
            assertTrue(Set.of("minecraft:air","minecraft:grass").contains(blocks.get(new BlockPos(7,1,z)).getString("Name")));
            assertEquals("minecraft:air",blocks.get(new BlockPos(7,2,z)).getString("Name"));
        }
        for(int z=8;z<=9;z++){
            var state=blocks.get(new BlockPos(13,2,z));
            assertEquals("minecraft:brown_bed",state.getString("Name"));
            assertEquals(z==9?"head":"foot",state.getCompound("Properties").getString("part"));
            assertEquals("south",state.getCompound("Properties").getString("facing"));
            assertEquals("minecraft:spruce_planks",blocks.get(new BlockPos(13,1,z)).getString("Name"));
        }
        for(var rotation:Rotation.values()){
            var site=new FarmSite(new BlockPos(-16,79,32),rotation);
            var seen=new HashSet<BlockPos>();
            var route=FarmAccess.trace((x,y,z,step)->{
                var p=new BlockPos(x,y,z);
                assertTrue(seen.add(site.at(x,y,z)));
                var floor=blocks.get(p.below());
                String expected=switch(step){
                    case ROOM -> "spruce_planks";
                    case DOOR -> "bricks";
                    case LANDING,HALF -> "spruce_slab";
                    case EARTH -> "coarse_dirt";
                    case PATH -> "grass_path";
                };
                assertEquals("minecraft:"+expected,floor.getString("Name"));
                if(expected.equals("spruce_slab"))assertEquals(z==8?"top":"bottom",floor.getCompound("Properties").getString("type"));
                for(int dy=0;dy<2;dy++){
                    var state=blocks.get(p.above(dy));
                    if(step==FarmAccess.Step.DOOR){
                        assertEquals("minecraft:spruce_door",state.getString("Name"));
                        assertEquals(dy==0?"lower":"upper",state.getCompound("Properties").getString("half"));
                        assertEquals("west",state.getCompound("Properties").getString("facing"));
                    }else assertEquals("minecraft:air",state.getString("Name"));
                }
                return FarmAccess.State.CLEAR;
            });
            assertEquals(17,seen.size());
            assertTrue(seen.contains(site.station().relative(rotation.rotate(net.minecraft.core.Direction.SOUTH))));
            assertEquals(FarmAccess.State.CLEAR,route.toJob());assertEquals(route.toJob(),route.toField());
        }
    }
    @Test void realGrassAtFootOfStairsIsNotAWebOrAWall(){
        for(var step:FarmAccess.Step.values()){
            assertEquals(step==FarmAccess.Step.EARTH||step==FarmAccess.Step.PATH,FarmAccess.open(step,false,true));
            assertTrue(FarmAccess.open(step,true,false));
            assertFalse(FarmAccess.open(step,false,false));
        }
        var route=FarmAccess.trace((x,y,z,step)->FarmAccess.open(step,x!=9||z!=6,x==9&&z==6)
                ?FarmAccess.State.CLEAR:FarmAccess.State.BLOCKED);
        assertEquals(FarmAccess.State.CLEAR,route.toJob());
        assertEquals(FarmAccess.State.CLEAR,route.toField());
        var caught=FarmAccess.trace((x,y,z,step)->x==9&&z==6?FarmAccess.State.WEB:FarmAccess.State.CLEAR);
        assertEquals(FarmAccess.State.WEB,caught.toJob());assertEquals(caught.toJob(),caught.toField());
    }
    @Test void routeAlternativesAndHazardsAreSeparateFromWorking(){
        var clear=FarmAccess.State.CLEAR;
        var web=FarmAccess.State.WEB;
        assertEquals(clear,FarmAccess.trace((x,y,z,k)->x==12&&z==6?web:clear).toJob());
        assertEquals(web,FarmAccess.trace((x,y,z,k)->x==12&&z==4?web:clear).toJob());
        assertEquals(web,FarmAccess.trace((x,y,z,k)->x>=11&&z==5?web:clear).toField());
        var closed=FarmAccess.trace((x,y,z,k)->k==FarmAccess.Step.DOOR?FarmAccess.State.BLOCKED:clear);
        assertEquals(FarmAccess.State.BLOCKED,closed.toJob());assertEquals(closed.toJob(),closed.toField());
        var missing=FarmAccess.trace((x,y,z,k)->x==7?FarmAccess.State.UNLOADED:clear);
        assertEquals(clear,missing.toJob());assertEquals(FarmAccess.State.UNLOADED,missing.toField());
        assertEquals(web,FarmAccess.trace((x,y,z,k)->x==9&&z==5?web:clear).toJob());
        assertEquals(clear,FarmAccess.trace((x,y,z,k)->x==9&&z==5?web:clear).toField());
        assertFalse(FarmWork.recent(-1,0));assertFalse(FarmWork.recent(4,3));assertFalse(FarmWork.recent(2,4));
        assertTrue(FarmWork.recent(3,4));assertTrue(FarmWork.recent(4,4));
    }
    @Test void templateIsUnchangedAndOnlyTwoRecognizedMemoriesCleared()throws Exception{
        var original=source().getList("entities",Tag.TAG_COMPOUND);
        assertEquals(2,original.size());
        var input=original.getCompound(1).getCompound("nbt");
        var pristine=input.copy();
        var a=farm.stamp(input,FarmSite.FARMER_POS,false);
        var b=farm.stamp(input,FarmSite.FARMER_POS,true);
        assertEquals(pristine,input);assertEquals(input.get("Brain"),a.get("Brain"));
        assertEquals(input.get("Offers"),b.get("Offers"));
        assertEquals(2,b.getCompound("Offers").getList("Recipes",Tag.TAG_COMPOUND).size());
        assertTrue(b.getCompound("Brain").getCompound("memories").isEmpty());
        var tag=b.getCompound("ForgeData").getCompound(FarmSite.FARM);
        assertTrue(tag.getBoolean("jobCleared")&&tag.getBoolean("homeCleared"));
        assertEquals("PENDING",tag.getString("lodging"));
        assertFalse(a.getCompound("ForgeData").getCompound(FarmSite.FARM).contains("lodging"));
        assertEquals(farm,FarmSite.read(b.getCompound("ForgeData")));
        assertSame(b,farm.stamp(b,FarmSite.FARMER_POS,true));
        assertSame(input,farm.stamp(input,BlockPos.ZERO,true));
        var spirit=original.getCompound(0).getCompound("nbt");
        var stamped=farm.stamp(spirit,FarmSite.SPIRIT_POS,true);
        assertEquals(farm,FarmSite.read(stamped.getCompound("ForgeData")));
        assertTrue(stamped.getList("Tags",Tag.TAG_STRING).contains(StringTag.valueOf(FarmSite.SPIRIT_TAG)));
        assertFalse(stamped.getList("Tags",Tag.TAG_STRING).contains(StringTag.valueOf(FarmSite.FARMER)));
    }
    @Test void zeroXpNoviceCanClaimOnceOnlyInNewRoutedCopy()throws Exception{
        var input=source().getList("entities",Tag.TAG_COMPOUND).getCompound(1).getCompound("nbt");
        assertEquals(0,input.getInt("Xp"));
        assertEquals(1,input.getCompound("VillagerData").getInt("level"));
        var control=farm.stamp(input,FarmSite.FARMER_POS,false).getCompound("ForgeData").getCompound(FarmSite.FARM);
        assertFalse(FarmWork.begin(control));
        var routed=farm.stamp(input,FarmSite.FARMER_POS,true);
        var mark=routed.getCompound("ForgeData").getCompound(FarmSite.FARM);
        assertTrue(FarmWork.begin(mark));
        assertFalse(FarmWork.begin(mark.copy()));
        for(String state:List.of("CLAIMED","UNAVAILABLE","MISSING","UNLOADED","ASSIGNED")){
            mark.putString("arrival",state);
            assertFalse(FarmWork.begin(mark.copy()));
        }
        assertEquals(input.get("Offers"),routed.get("Offers"));
        assertEquals(input.get("Xp"),routed.get("Xp"));
        input.getCompound("Brain").getCompound("memories").remove("minecraft:job_site");
        assertFalse(FarmWork.begin(farm.stamp(input,FarmSite.FARMER_POS,true).getCompound("ForgeData").getCompound(FarmSite.FARM)));
    }
    @Test void customAndForeignMemoriesAreNeverCleared()throws Exception{
        var input=source().getList("entities",Tag.TAG_COMPOUND).getCompound(1).getCompound("nbt");
        var memory=input.getCompound("Brain").getCompound("memories");
        memory.getCompound("minecraft:home").getCompound("value").putString("dimension","minecraft:the_end");
        memory.getCompound("minecraft:job_site").getCompound("value").putIntArray("pos",new int[]{-5,4,306});
        memory.putString("mod:custom","preserve");
        var tag=new CompoundTag();tag.putString("custom","keep");input.put("ForgeData",tag);
        var b=farm.stamp(input,FarmSite.FARMER_POS,true);
        assertEquals(input.get("Brain"),b.get("Brain"));assertEquals("keep",b.getCompound("ForgeData").getString("custom"));
        input.getCompound("VillagerData").putString("profession","minecraft:librarian");
        assertSame(input,farm.stamp(input,FarmSite.FARMER_POS,true));
    }
    @Test void everyRotatedFarmMatchesTheOriginalCropsAndWorkstation()throws Exception{
        var t=source();var palette=t.getList("palette",Tag.TAG_COMPOUND);
        for(var rot:Rotation.values()){
            var f=new FarmSite(farm.origin(),rot);
            int count=0;
            for(Tag raw:t.getList("blocks",Tag.TAG_COMPOUND)){
                var block=(CompoundTag)raw;
                var name=palette.getCompound(block.getInt("state")).getString("Name");
                var pos=block.getList("pos",Tag.TAG_INT);
                var actual=f.at(pos.getInt(0),pos.getInt(1),pos.getInt(2));
                assertEquals("minecraft:wheat".equals(name),f.crop(actual));
                if(name.equals("minecraft:wheat"))count++;
                if(name.equals("minecraft:composter"))assertEquals(f.station(),actual);
                if(name.equals("minecraft:chest"))assertEquals(f.crate(),actual);
            }
            assertEquals(37,count);
            assertFalse(f.crop(f.water().above()));assertFalse(f.crop(f.at(2,1,2)));
            assertFalse(f.crop(f.at(2,2,4)));assertFalse(f.crop(null));
        }
    }
    @Test void workIsARealTransitionAndCanHarvestAndReplantInTheSameTick(){
        var tag=new CompoundTag();
        FarmWork.transition(tag,MATURE,MATURE,1);FarmWork.transition(tag,OTHER,NEW,1);
        FarmWork.transition(tag,NEW,MATURE,2);FarmWork.transition(tag,MATURE,OTHER,2);
        assertTrue(tag.isEmpty());
        FarmWork.transition(tag,MATURE,NEW,3);
        assertEquals(1,tag.getInt("plantings"));assertEquals(1,tag.getInt("harvests"));
        FarmWork.transition(tag,MATURE,EMPTY,4);FarmWork.transition(tag,EMPTY,NEW,6);
        assertEquals(2,tag.getInt("plantings"));assertEquals(2,tag.getInt("harvests"));
        assertEquals(4,tag.getLong("harvestsAt"));assertEquals(6,tag.getLong("plantingsAt"));
    }

    @Test void exactWorkingZoneAndOriginalSoilOnlyForAllRotations(){
        for(var rotation:Rotation.values()){
            var site=new FarmSite(farm.origin(),rotation);
            int total=0;
            for(int x=-1;x<=18;x++)for(int z=-1;z<=13;z++){
                var soil=site.at(x,0,z);
                boolean plot=FarmProtection.protects(site,soil,true,true,true);
                if(plot)total++;
                assertEquals(FarmSite.tilled(x,z),plot);
                assertFalse(FarmProtection.protects(site,soil.above(),true,true,true));
                for(int y=0;y<=5;y++){
                    var pos=site.at(x,y,z);
                    assertEquals(x>=0&&x<18&&z>=0&&z<13&&y>0&&y<=4,
                            FarmProtection.protects(site,pos,false,true,true));
                    assertFalse(FarmProtection.protects(site,pos,false,false,true));
                    assertFalse(FarmProtection.protects(site,pos,true,true,false));
                }
            }
            assertEquals(37,total);
        }
    }
    @Test void noSpawnerOrScriptedOrPassiveFilterAndNoGlobalCounters(){
        for(var source:net.minecraft.world.entity.MobSpawnType.values())
            for(var category:net.minecraft.world.entity.MobCategory.values())
                assertEquals(source.name().equals("NATURAL")&&category.name().equals("MONSTER"),
                        FarmProtection.eligible(source,category));
        var audit=new SettlementAudit();
        audit.prevented(farm,true);audit.prevented(farm,false);audit.prevented(farm,false);
        assertEquals(new SettlementAudit.Protection(1,2),audit.prevented(farm));
        assertEquals(new SettlementAudit.Protection(0,0),audit.prevented(new FarmSite(farm.origin().east(),farm.rotation())));
        assertEquals(new SettlementAudit.Protection(0,0),new SettlementAudit().prevented(farm));
    }

    @Test void shelterNeedsTheOriginalRoutedWorkerOnItsOwnPlot(){
        var mark=new CompoundTag();
        mark.putBoolean("jobCleared",true);
        for(var rotation:Rotation.values()){
            var site=new FarmSite(new BlockPos(-39,64,17),rotation);
            var here=site.at(12,2,4);
            mark.putBoolean("routed",false);
            assertFalse(FarmProtection.belongs(site,here,mark,null));
            mark.putBoolean("routed",true);
            assertTrue(FarmProtection.belongs(site,here,mark,null));
            assertTrue(FarmProtection.belongs(site,here,mark,site.station()));
            assertFalse(FarmProtection.belongs(site,here,mark,site.station().north()));
            assertFalse(FarmProtection.belongs(site,site.at(18,2,4),mark,null));
            assertFalse(FarmProtection.belongs(site,here.above(3),mark,null));
            assertFalse(FarmProtection.belongs(null,here,mark,null));
            mark.putBoolean("jobCleared",false);
            assertFalse(FarmProtection.belongs(site,here,mark,null));
            mark.putBoolean("jobCleared",true);
        }
    }
    @Test void pressureAndDepartureEvidenceAreLocalAndBounded(){
        var site=new FarmSite(BlockPos.ZERO,Rotation.NONE);
        var audit=new SettlementAudit();
        audit.target(site,false);audit.target(site,true);audit.prevented(site,true);audit.target(site,false);
        assertEquals(new SettlementAudit.Protection(1,0,2,1),audit.prevented(site));
        assertEquals(0,new SettlementAudit().prevented(site).blockedTargets());
        var id=UUID.randomUUID();
        for(int i=0;i<9;i++)audit.farmer(site,id,i,"TICK",site.station());
        audit.farmer(site,id,9,"KILLED",site.station(),"minecraft:mob_attack","minecraft:zombie");
        var events=audit.events(site);
        assertEquals(8,events.size());
        assertEquals(2,events.get(0).time());
        assertNull(events.get(6).lastDamage());
        assertEquals("minecraft:zombie",events.get(7).actor());
    }

    @Test void stationCountsDistinctVerifiedWorkAndMigratesFirstVisitOnly(){
        var mark=new CompoundTag();
        for(long time:new long[]{-1,0,0,55,54,55})FarmWork.creditStation(mark,time);
        assertEquals(0,mark.getLong("stationWorkAt"));
        assertEquals(55,mark.getLong("lastStationWorkAt"));
        assertEquals(2,mark.getInt("stationVisits"));
        var older=new CompoundTag();
        older.putLong("stationWorkAt",100);
        FarmWork.creditStation(older,100);
        assertFalse(older.contains("stationVisits"));
        FarmWork.creditStation(older,150);
        assertEquals(2,older.getInt("stationVisits"));
        assertEquals(100,older.getLong("stationWorkAt"));
        var saved=older.copy();
        FarmWork.creditStation(saved,150);
        assertEquals(older,saved);
    }
    @Test void laterPlantingIsNotSameActionReplant(){
        var mark=new CompoundTag();
        FarmWork.transition(mark,MATURE,NEW,4);
        assertFalse(mark.contains("immediateReplants"));
        mark.putBoolean("routed",true);
        FarmWork.transition(mark,MATURE,EMPTY,10);
        FarmWork.transition(mark,EMPTY,NEW,11);
        FarmWork.transition(mark,MATURE,NEW,12);
        assertEquals(1,mark.getInt("bareHarvests"));
        assertEquals(10,mark.getLong("bareHarvestsAt"));
        assertEquals(1,mark.getInt("immediateReplants"));
        assertEquals(12,mark.getLong("immediateReplantsAt"));
        assertEquals(3,mark.getInt("plantings"));
    }
    @Test void blastProtectionFollowsOriginalRotatedProductionCellsOnly(){
        for(var rotation:Rotation.values()){
            var site=new FarmSite(farm.origin(),rotation);
            int stations=0,crops=0,soils=0;
            for(int i=-1;i<=18;i++)for(int j=-1;j<=13;j++)for(int y=-1;y<=4;y++){
                var pos=site.at(i,y,j);
                if(FarmProtection.productive(site,pos,FarmProtection.Asset.STATION))stations++;
                if(FarmProtection.productive(site,pos,FarmProtection.Asset.CROP))crops++;
                if(FarmProtection.productive(site,pos,FarmProtection.Asset.SOIL))soils++;
            }
            assertEquals(1,stations);assertEquals(37,crops);assertEquals(37,soils);
        }
    }
    @Test void preventionEventsRemainIndependentAndSessionLocal(){
        var a=new SettlementAudit();
        a.defended(farm,true);a.target(farm,false);a.defended(farm,false);
        a.prevented(farm,true);a.target(farm,true);a.defended(farm,false);
        assertEquals(new SettlementAudit.Protection(1,0,1,1,1,2),a.prevented(farm));
        assertEquals(new SettlementAudit.Protection(0,0),new SettlementAudit().prevented(farm));
    }

    @Test void bedClaimWaitsForInitialJobAndIsNeverRepeated(){
        var m=new CompoundTag();
        m.putString("lodging","PENDING");m.putString("arrival","PENDING");
        for(var flag:List.of("routed","jobCleared","homeCleared","trackStation"))m.putBoolean(flag,true);
        assertFalse(FarmNight.begin(m));assertEquals("PENDING",m.getString("lodging"));
        m.putString("arrival","CLAIMED");
        for(var key:List.of("routed","jobCleared","homeCleared","trackStation","lodging","arrival")){
            var wrong=m.copy();wrong.remove(key);
            assertFalse(FarmNight.begin(wrong));
        }
        assertTrue(FarmNight.begin(m));
        assertFalse(FarmNight.begin(m.copy()));
    }
    @Test void restCountsOnlyObservedConsecutiveNightsAndMornings(){
        var m=new CompoundTag();
        FarmNight.observe(m,7000,110,true,false);
        FarmNight.observe(m,13000,120,false,false);
        assertFalse(m.contains("nightAt"));
        FarmNight.observe(m,13000,130,true,false);
        FarmNight.observe(m,18000,300,true,false);
        FarmNight.observe(m,19000,320,false,true);
        assertEquals(130,m.getLong("nightAt"));assertFalse(m.contains("morningAt"));
        var loaded=m.copy();
        FarmNight.observe(loaded,24010,600,false,true);
        FarmNight.observe(loaded,25000,800,false,true);
        assertEquals(600,loaded.getLong("morningAt"));
        FarmNight.observe(loaded,39000,540,true,false);
        FarmNight.observe(loaded,14000,880,true,false);
        assertEquals(1,loaded.getInt("nights"));
        FarmNight.observe(loaded,39000,900,true,false);
        FarmNight.observe(loaded,48000,30000,false,true);
        FarmNight.observe(loaded,73000,31000,false,true);
        assertEquals(1,loaded.getInt("mornings"));
        FarmNight.observe(loaded,88000,33000,true,false);
        FarmNight.observe(loaded,96000,42000,false,true);
        assertEquals(3,loaded.getInt("nights"));assertEquals(2,loaded.getInt("mornings"));
    }
    @Test void protectionStopsAtTheOriginalBedroom(){
        for(var rotation:Rotation.values()){
            var f=new FarmSite(farm.origin(),rotation);
            int beds=0,doors=0;
            for(int x=0;x<18;x++)for(int y=1;y<=4;y++)for(int z=0;z<13;z++){
                var p=f.at(x,y,z);
                if(FarmProtection.productive(f,p,FarmProtection.Asset.DOOR))doors++;
                if(FarmProtection.productive(f,p,FarmProtection.Asset.BED))beds++;
            }
            assertEquals(2,beds);assertEquals(2,doors);
            assertTrue(FarmProtection.productive(f,f.home(),FarmProtection.Asset.BED));
            assertTrue(FarmProtection.productive(f,f.at(10,2,8),FarmProtection.Asset.DOOR));
        }
    }

    @Test void idleHintsRequireRealRestAndAreBoundedAcrossReload(){
        var m=new CompoundTag();
        FarmNight.observe(m,15000,1000,true,false);
        assertNull(FarmShift.due(m,26700,2400));
        FarmNight.observe(m,24050,2000,false,true);
        assertNull(FarmShift.due(m,24100,2400));
        assertNull(FarmShift.due(m,26700,2001));
        assertNull(FarmShift.due(m,50700,2400));
        assertNull(FarmShift.due(m,33000,2400));
        assertEquals(FarmShift.Task.STATION,FarmShift.due(m,26700,2400));
        FarmShift.sent(m,FarmShift.Task.STATION,2400);
        assertNull(FarmShift.due(m,26750,2450));
        FarmShift.sent(m,FarmShift.Task.STATION,2600);
        assertNull(FarmShift.due(m.copy(),27600,3000));
        FarmWork.creditStation(m,2820);
        assertEquals(FarmShift.Task.FIELD,FarmShift.due(m,27600,3000));
        FarmShift.sent(m,FarmShift.Task.FIELD,3000);
        FarmWork.transition(m,MATURE,EMPTY,3100);
        assertEquals(FarmShift.Task.FIELD,FarmShift.due(m,28100,3260));
        FarmWork.transition(m,EMPTY,NEW,3300);
        assertNull(FarmShift.due(m,28500,3400));
        FarmNight.observe(m,39000,14500,true,false);
        FarmNight.observe(m,49000,24500,false,true);
        assertEquals(FarmShift.Task.STATION,FarmShift.due(m,52000,27000));
        FarmShift.sent(m,FarmShift.Task.STATION,27000);
        assertEquals(1,m.getInt("STATION"));assertEquals(0,m.getInt("FIELD"));
    }
    @Test void dryPathMustRemainContinuousAndOnlyASeedHolderPrefersBareSoil(){
        var blocked=new HashSet<Integer>();
        FarmShift.Margin path=new FarmShift.Margin(){
            public boolean clear(int z){return !blocked.contains(z);}
            public FarmWork.Phase crop(int z){return z==10?EMPTY:z==4?MATURE:OTHER;}
        };
        assertEquals(10,FarmShift.margin(path,true));
        assertEquals(4,FarmShift.margin(path,false));
        blocked.add(7);
        assertEquals(4,FarmShift.margin(path,true));
        blocked.add(5);
        assertEquals(-1,FarmShift.margin(path,true));
        blocked.clear();blocked.add(6);
        assertEquals(-1,FarmShift.margin(path,true));
    }
}
