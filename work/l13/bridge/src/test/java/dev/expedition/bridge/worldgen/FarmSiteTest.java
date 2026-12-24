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
}
