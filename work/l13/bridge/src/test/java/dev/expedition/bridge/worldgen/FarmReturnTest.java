package dev.expedition.bridge.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.worldgen.FarmReturn.*;
import static dev.expedition.bridge.worldgen.FarmReturn.Action.*;

class FarmReturnTest {
    @Test void matchedOriginalClaimsRequired(){
        var m=new CompoundTag();
        for(var s:new String[]{"routed","trackStation","jobCleared","homeCleared"})m.putBoolean(s,true);
        m.putString("arrival","CLAIMED");m.putString("lodging","CLAIMED");
        assertTrue(eligible(m));
        for(var s:m.getAllKeys()){
            var other=m.copy();other.remove(s);assertFalse(eligible(other));
        }
        m.putString("lodging","ASSIGNED");assertFalse(eligible(m));
    }
    @Test void b3RoofAndHillAreInReturnRangeButNeverWorkplaces(){
        var s=new FarmSite(new BlockPos(-288,91,-496),Rotation.CLOCKWISE_90);
        assertEquals(new BlockPos(-292,92,-487),s.station());
        for(var pos:new BlockPos[]{new BlockPos(-292,97,-488),new BlockPos(-315,116,-476)}){
            assertTrue(nearby(s,pos));assertFalse(onPlot(s,pos,true));
        }
        assertFalse(nearby(s,s.at(8,30,6)));
        assertFalse(nearby(s,s.at(49,1,6)));
        assertEquals(RETURN,plan(false,false,false,true,false,false,true));
        assertEquals(NONE,plan(false,false,true,true,false,false,true));
        assertEquals(RETURN,plan(false,true,true,false,false,true,true));
    }
    @Test void vacantOriginalTicketIsBoundedAcrossReloadAndClockRewind(){
        var m=new CompoundTag();
        assertFalse(vacancy(m,3,0));
        assertTrue(vacancy(m,3,1));requested(m,3);
        assertTrue(vacancy(m,3,1));requested(m,3);
        assertFalse(vacancy(m.copy(),3,1));
        assertFalse(vacancy(m.copy(),2,1));
        assertTrue(vacancy(m.copy(),4,1));
        assertEquals(CLAIM,plan(true,true,true,true,true,false,true));
    }
    @Test void tilledSoilIsNotAnExcursionOrAnExtraStorey(){
        for(var rot:Rotation.values()){
            var s=new FarmSite(BlockPos.ZERO,rot);
            var soil=s.at(6,0,5);
            assertTrue(onPlot(s,soil,true));
            assertFalse(onPlot(s,soil,false));
            assertFalse(onPlot(s,soil.below(),true));
            assertFalse(onPlot(s,s.at(18,0,5),true));
            assertTrue(onPlot(s,s.station(),false));
        }
    }
    @Test void unsafeStrollsStopEvenDuringCooldownButOnlyLocalDaytimeAllowsClaim(){
        assertEquals(REDIRECT,plan(true,true,true,false,false,false,false));
        assertEquals(NONE,plan(true,false,true,false,false,false,true));
        assertEquals(NONE,plan(true,false,false,true,true,true,true));
        assertEquals(RETURN,plan(true,false,false,true,false,false,true));
        assertEquals(CLAIM,plan(true,false,false,true,true,false,true));
        assertEquals(NONE,plan(true,false,false,true,true,false,false));
        var m=new CompoundTag();
        assertTrue(due(m,72208));
        note(m,CLAIM,72208);
        assertFalse(due(m.copy(),72307));assertTrue(due(m.copy(),72308));
        assertFalse(m.contains("reservedAt"));assertFalse(m.contains("stationWorkAt"));
    }
}
