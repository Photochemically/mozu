package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.minecraft.nbt.*;
import static dev.expedition.exchange.ArmorSets.*;
import static dev.expedition.exchange.ArmorSets.Slot.*;
import static dev.expedition.exchange.ArmorSets.Family.*;
import static dev.expedition.exchange.CounterBeat.Paths;

class CounterKitTest {
    private static ArmorSets rules() throws Exception{
        return ArmorSets.read(CatalogTest.read("armor_sets","suits"));
    }
    private static CompoundTag enchant(String id,int n){
        return ArmorTags.apply(null,new Tempering.Mark(id,n),null);
    }
    @Test void allSevenFamiliesUseTheSlotsOfTheActualModule() throws Exception{
        var sets=rules();
        for(var f:Family.values()){
            var cap=sets.piece(f.prefix+"_helmet",HEAD,1,2,20,null);
            var shoe=sets.piece(f.prefix+"_boots",FEET,1,3,20,null);
            var two=new Outfit(Map.of(HEAD,cap,FEET,shoe));
            assertEquals(new Paths(f.tech,false),CounterKit.resolve(two.resolve(),0,false),f.title);
            var ready=two.replace(FEET,sets.piece(f.prefix+"_boots",FEET,1,3,20,enchant("minecraft:unbreaking",1)));
            assertEquals(new Paths(f.tech,!f.tech),CounterKit.resolve(ready.resolve(),0,false));
            assertEquals(Paths.BASIC,CounterKit.resolve(ready.replace(HEAD,null).resolve(),0,false));
        }
    }
    @Test void twoFamiliesCanCoexistWithoutEnablingRandomPairs() throws Exception{
        var s=rules();
        var h=s.piece(COPPER.prefix+"_helmet",HEAD,1,0,100,null);
        var f=s.piece(COPPER.prefix+"_boots",FEET,1,0,100,null);
        var c=s.piece(THREAD.prefix+"_chestplate",CHEST,1,0,100,enchant("minecraft:unbreaking",1));
        var l=s.piece(THREAD.prefix+"_leggings",LEGS,1,0,100,null);
        var r=new Outfit(Map.of(HEAD,h,CHEST,c,LEGS,l,FEET,f));
        assertEquals(new Paths(true,true),CounterKit.resolve(r.resolve(),0,false));
        var mix=r.replace(HEAD,s.piece(STEEL.prefix+"_helmet",HEAD,1,0,100,null))
            .replace(LEGS,s.piece(REALITY.prefix+"_leggings",LEGS,1,0,100,null));
        assertEquals(Paths.BASIC,CounterKit.resolve(mix.resolve(),0,false));
        assertNull(s.piece(COPPER.prefix+"_helmet",FEET,1,0,100,null));
        assertNull(s.piece(STEEL.prefix+"_helmet",HEAD,1,100,100,null));
    }
    @Test void realProtectionOrAnActiveSocketWorksWithoutASet(){
        var none=new Outfit(Map.of()).resolve();
        assertEquals(Paths.BASIC,CounterKit.resolve(none,1,false));
        assertTrue(CounterKit.resolve(none,2,false).spell());
        assertTrue(CounterKit.resolve(none,0,true).spell());
        var tag=enchant("minecraft:protection",2);
        assertNotNull(tag);
        assertTrue(CounterKit.protection(ArmorTags.read(tag)));
        assertFalse(CounterKit.protection(ArmorTags.read(enchant("minecraft:protection",1))));
        assertFalse(CounterKit.protection(ArmorTags.read(enchant("minecraft:blast_protection",4))));
        tag.put("StoredEnchantments",new ListTag());
        assertFalse(CounterKit.protection(ArmorTags.read(tag)));
        assertFalse(CounterKit.serviceable(1,0,0));
        assertFalse(CounterKit.serviceable(2,1,100));
        assertFalse(CounterKit.serviceable(1,100,100));
        assertTrue(CounterKit.serviceable(1,99,100));
    }
    @Test void tooltipsOnlyMentionInstalledBranchesAndCurrentGear(){
        var base=CounterTell.notes(true,Paths.BASIC,false);
        assertFalse(base.contains("同系"));assertTrue(base.contains("保护Ⅱ"));
        assertEquals("高音后重击或举盾",CounterTell.ready(Paths.BASIC));
        assertTrue(CounterTell.start(false,new Paths(true,true)).contains("空副手"));
        assertTrue(CounterTell.won(false,CounterBeat.Answer.STEEL).contains("两枚"));
        assertTrue(CounterTell.won(true,CounterBeat.Answer.STEEL).contains("回气"));
    }
}
