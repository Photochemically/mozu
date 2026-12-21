package dev.expedition.bridge.content.wda;

import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.LiquidJournal.*;
import static dev.expedition.bridge.content.wda.LiquidJournal.Route.*;
import static dev.expedition.bridge.content.wda.LiquidJournal.Step.*;

class LiquidJournalTest {
    static final String WORLD="minecraft:overworld";
    static void sample(LiquidJournal book){
        book.add(new Row(COKE,COAL,WORLD,0,500,0));
        book.add(new Row(COKE,COAL,WORLD,500,1000,1));
        book.add(new Row(CAN,OIL,WORLD,1000,0,2));
        book.add(new Row(EMPTY,OIL,WORLD,0,1000,0));
        book.add(new Row(FILL,OIL,WORLD,1000,0,4));
        book.add(new Row(EMPTY,HONEY,WORLD,0,250,0));
        book.add(new Row(FILL,HONEY,WORLD,250,0,6));
        int oil=book.add(new Row(EMPTY,OIL,WORLD,0,1000,0));
        for(int i=1000;i>0;i-=125)oil=book.add(new Row(TREAT,OAK,WORLD,i,i-125,oil));
    }
    @Test void independentCheckpointsRetainOnlyCompletedPairs(){
        var run=new RewardReceiptTest().d;run.witnessed=true;
        sample(run.liquids);run.pause();
        var expected=run.liquids.report();
        for(int i=0;i<3;i++){
            run=BuildingDiscovery.restore(run.checkpoint());
            assertEquals(expected,run.liquids.report());
        }
        var restored=run.liquids;
        assertThrows(IllegalArgumentException.class,()->restored.add(new Row(FILL,HONEY,WORLD,250,0,6)));
    }
    @Test void canningMayImmediatelyDrainAndNeverReusesAnOilLot(){
        var book=new LiquidJournal();
        book.add(new Row(COKE,BLOCK,WORLD,0,5000,0));
        for(int i=1;i<=5;i++)book.add(new Row(CAN,OIL,WORLD,6000-i*1000,5000-i*1000,i));
        assertThrows(IllegalArgumentException.class,()->book.add(new Row(CAN,OIL,WORLD,5000,4000,1)));
        assertThrows(IllegalArgumentException.class,()->book.add(new Row(COKE,LOG,WORLD,0,250,6)));
        book.add(new Row(COKE,LOG,WORLD,0,250,0));
    }
    @Test void equalVolumesDoNotProveIdentity(){
        var book=new LiquidJournal();book.add(new Row(EMPTY,WATER,WORLD,0,1000,0));
        assertThrows(IllegalArgumentException.class,()->book.add(new Row(FILL,LAVA,WORLD,1000,0,1)));
        assertThrows(IllegalArgumentException.class,()->book.add(new Row(FILL,WATER,"minecraft:the_end",1000,0,1)));
        book.add(new Row(FILL,WATER,WORLD,1000,0,1));
        book.add(new Row(EMPTY,TEA,WORLD,250,500,0));
        assertThrows(IllegalArgumentException.class,()->book.add(new Row(FILL,TEA,WORLD,250,0,3)));
        book.add(new Row(FILL,TEA,WORLD,250,0,0));
    }
    @Test void rejectBadNativeTransitionsAndMalformedCheckpoints(){
        assertThrows(IllegalArgumentException.class,()->new Row(CAN,WATER,WORLD,1000,0,0));
        assertThrows(IllegalArgumentException.class,()->new Row(EMPTY,COAL,WORLD,0,500,0));
        assertThrows(IllegalArgumentException.class,()->new Row(COKE,COAL,WORLD,12000,12500,0));
        assertThrows(IllegalArgumentException.class,()->new Row(FILL,HONEY,WORLD,250,1,0));
        var book=new LiquidJournal();sample(book);var bad=book.save();
        bad.getList("Rows",Tag.TAG_COMPOUND).getCompound(1).putInt("Previous",2);
        assertThrows(IllegalArgumentException.class,()->new LiquidJournal().restore(bad));
        var tampered=book.save();tampered.putBoolean("Limited",true);
        assertThrows(IllegalArgumentException.class,()->new LiquidJournal().restore(tampered));
    }
    @Test void incompleteDeliveryCannotMasqueradeAsOneFullBucket(){
        var book=new LiquidJournal();
        int syrup=book.add(new Row(EMPTY,SYRUP,WORLD,0,1000,0));
        for(int n=0;n<1000;n++)assertFalse(book.canContinue(syrup,n));
        assertThrows(IllegalArgumentException.class,()->book.add(new Row(FILL,HONEY,WORLD,250,0,1)));
        int link=syrup;
        for(int n=1000;n>0;n-=250){
            assertTrue(book.canContinue(link,n));
            link=book.add(new Row(FILL,HONEY,WORLD,n,n-250,link));
            assertFalse(book.canContinue(syrup,1000));
        }
        assertFalse(book.canContinue(link,0));
        assertThrows(IllegalArgumentException.class,()->book.add(new Row(EMPTY,OAK,WORLD,0,125,0)));
        assertThrows(IllegalArgumentException.class,()->book.add(new Row(FILL,OAK,WORLD,125,0,0)));
    }
    @Test void partialDebitCannotDeriveNewSourceFromAmbientTank(){
        var book=new LiquidJournal();
        book.add(new Row(TREAT,OAK,WORLD,1000,875,0));
        assertThrows(IllegalArgumentException.class,()->book.add(new Row(TREAT,OAK,WORLD,875,750,1)));
        for(var r:new Route[]{PLANT,DIESEL,ETHANOL,CHOCOLATE}){
            int source=book.add(new Row(EMPTY,r,WORLD,0,1000,0));
            book.add(new Row(FILL,r,WORLD,1000,0,source));
        }
    }
    @Test void boundedJournalMarksActualOverflow(){
        var book=new LiquidJournal();var row=new Row(EMPTY,LAVA,WORLD,0,1000,0);
        for(int i=1;i<=MAX;i++)assertEquals(i,book.add(row));
        assertFalse(book.full());assertEquals(0,book.add(row));assertTrue(book.full());
        var again=new LiquidJournal();again.restore(book.save());assertTrue(again.full());
    }
}
