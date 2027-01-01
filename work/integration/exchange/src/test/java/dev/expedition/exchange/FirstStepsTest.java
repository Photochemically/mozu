package dev.expedition.exchange;

import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.FirstSteps.*;
import static dev.expedition.exchange.FirstSteps.Good.*;
import static org.junit.jupiter.api.Assertions.*;

class FirstStepsTest {
    static final Rule RULE=new Rule(8,3,16,2);
    static final String JSON="""
        {"schema":1,"firstSteps":[{"lights":8,"meals":3,"blocks":16,"slots":2}]}
        """;
    static Catalog.Load load(String body){
        return Catalog.load(k->body!=null&&k.equals("first_steps")?JsonParser.parseString(body):null,
            k->false,(name,error)->assertEquals("first_steps",name));
    }
    @Test void optionalPolicyIsReadOnlyAndCanBeReloaded(){
        var good=load(JSON);
        assertTrue(good.invalid().isEmpty());
        assertEquals(RULE,good.firstSteps());
        assertEquals(Rule.OFF,load(null).firstSteps());
        assertEquals(Catalog.EMPTY,good.catalog());
        assertEquals(Rule.OFF,new Catalog.Load(Catalog.EMPTY,List.of()).firstSteps());
    }
    @Test void invalidOrOversizeThresholdsDisableOnlyThisPage(){
        for(String bad:List.of(JSON.replace(":8",":0"),JSON.replace(":8",":65"),JSON.replace(":2",":37"),
                JSON.replace(":3",":3.5"),JSON.replace("blocks","other"),JSON.replace("[{","[{}, {"),
                JSON.replace("schema","extra"),JSON.replace(":8",":true"))){
            var result=load(bad);
            assertEquals(List.of("first_steps"),result.invalid(),bad);
            assertFalse(result.firstSteps().enabled());
            assertEquals(Catalog.EMPTY,result.catalog());
        }
    }
    private static String step(Bag b){return settle(b,false,false,true).title();}
    @Test void aBareStartProgressesOneOperationAtATime(){
        var b=new Bag();
        assertEquals("先找一棵树",step(b));
        b.plain("minecraft:birch_log",1);
        assertEquals("先拆木板",step(b));
        b=new Bag();
        b.plain("minecraft:oak_planks",4);
        assertEquals("放下工作台",step(b));
        b=new Bag();
        b.add(BENCH,1);
        assertEquals("先找一棵树",step(b));
        b.add(PLANK,2);
        assertEquals("先做木棍",step(b));
        b.add(STICK,4);
        assertEquals("先找一棵树",step(b));
        b.add(PLANK,1);
        assertEquals("做一把木镐",step(b));
        b.add(PICK,1);
        b.plain("minecraft:cobbled_deepslate",7);
        assertTrue(lighting(b,true).detail().contains(" 1 "));
        b.plain("minecraft:cobblestone",1);
        assertEquals("搭个熔炉",step(b));
        b.add(FURNACE,1);
        assertEquals("留一根原木",step(b));
        b.plain("minecraft:stripped_cherry_log",1);
        assertEquals("烧一块木炭",step(b));
        b.plain("minecraft:charcoal",1);
        assertEquals("合成火把",step(b));
        b.plain("minecraft:torch",4);
        assertEquals("找一份吃的",step(b));
        b.plain("minecraft:potato",1);
        assertEquals("烤一份口粮",step(b));
        b.plain("minecraft:baked_potato",1);
        assertEquals("记住落脚处",step(b));
    }
    @Test void oneLogCannotSupplyBothCharcoalAndPlankFuel(){
        var b=new Bag();
        b.add(FURNACE,1);
        b.add(LOG,1);
        assertEquals("先拆木板",step(b));
        b=new Bag();
        b.add(FURNACE,1);
        b.add(PLANK,4);
        assertEquals("留一根原木",step(b));
    }
    @Test void salvagedSuppliesBypassUnneededWorkAndChangedRecipes(){
        var b=new Bag();
        b.add(COAL,1);
        b.add(STICK,1);
        assertEquals("合成火把",step(b));
        assertEquals("找现成照明",lighting(b,false).title());
        b.add(WHEAT,3);
        b.add(BENCH,1);
        assertEquals("做一份面包",food(b).title());
        b.add(RAW,1);
        assertEquals("做一份面包",food(b).title());
    }
    @Test void eatingOrPlacingSuppliesDoesNotEraseJournalOrSatisfyPacking(){
        var b=new Bag();
        b.add(SPACE,2);
        assertEquals("记住落脚处",settle(b,true,true,true).title());
        assertEquals("先找一棵树",door(b,RULE,true).title());
        b.plain("minecraft:soul_torch",8);
        b.plain("minecraft:cooked_porkchop",3);
        assertFalse(b.has(HOME_MEAL));
        assertFalse(b.has(HOME_LIGHT));
        assertEquals("补些垫脚方块",door(b,RULE,true).title());
        b.plain("minecraft:lantern",1);
        b.plain("minecraft:cooked_salmon",1);
        assertEquals("记住落脚处",step(b));
    }
    @Test void doorCountsActualStacksNotFutureCraftingOrGravityBlocks(){
        var b=new Bag();
        b.add(COAL,20);b.add(STICK,20);
        b.plain("minecraft:sand",64);
        b.plain("minecraft:gravel",64);
        b.plain("custom:oak_planks",64);
        b.plain("custom:bread",64);
        b.add(SPACE,1);
        assertEquals("腾出背包",door(b,RULE,true).title());
        b.add(SPACE,1);
        b.plain("minecraft:torch",7);
        assertEquals("合成火把",door(b,RULE,true).title());
        b.plain("minecraft:glowstone",1);
        b.plain("minecraft:bread",2);
        assertEquals("找一份吃的",door(b,RULE,true).title());
        b.add(MEAL,1);
        b.plain("minecraft:dirt",15);
        assertTrue(door(b,RULE,true).detail().contains(" 1 "));
        b.plain("minecraft:spruce_planks",1);
        assertEquals("轻装齐了",door(b,RULE,true).title());
        assertEquals("补些垫脚方块",door(b,new Rule(8,3,17,2),true).title());
    }
    @Test void fabricIsOneStackWhilePiecesCanBeConsolidated(){
        var b=new Bag();
        b.plain("dimdoors:stable_fabric",2);
        b.plain("dimdoors:stable_fabric",3);
        b.plain("immersiveengineering:hemp_fabric",2);
        b.plain("born_in_chaos_v1:pieceofdarkmetal",4);
        b.plain("born_in_chaos_v1:pieceofdarkmetal",5);
        assertEquals(3,b.n(STABLE));
        assertEquals(2,b.n(CLOTH));
        assertEquals(9,b.n(PIECE));
        assertFalse(b.has(PILE));
        assertFalse(b.has(INGOT));
    }
    @Test void workshopAcceptsEitherOrderAndNeverMixesNuggets(){
        var b=new Bag();
        assertEquals("收集工业大麻纤维",workshop(b,false,false,true).title());
        b.plain("minecraft:andesite",2);
        b.plain("minecraft:iron_nugget",1);
        b.plain("create:zinc_nugget",1);
        assertTrue(workshop(b,true,false,true).detail().contains("铁粒 1"));
        b.plain("minecraft:iron_nugget",1);
        assertTrue(workshop(b,false,false,true).detail().contains("对角"));
        assertEquals("备一份安山合金",workshop(b,true,false,false).title());
        assertEquals("收集工业大麻纤维",workshop(b,false,true,true).title());
        assertEquals("查看手记",workshop(b,true,true,false).title());
    }
    @Test void openingYieldsToExistingPlansAndFirstLanding(){
        var other=new Trail.Route(FieldPath.BASE+"survey",2,List.of(List.of("kit")));
        assertFalse(introductory(Catalog.Stage.START,false,false,other));
        assertTrue(introductory(Catalog.Stage.START,false,false,null));
        assertTrue(introductory(Catalog.Stage.EARLY,false,false,null));
        for(var stage:Catalog.Stage.values()){
            assertFalse(introductory(stage,true,false,null));
            assertFalse(introductory(stage,false,true,null));
        }
        assertFalse(introductory(Catalog.Stage.MID,false,false,null));
        assertFalse(introductory(Catalog.Stage.LATE,false,false,null));
    }
    @Test void whenAlreadyInsideGiveRetreatAdviceBeforeAskingForMoreSupplies(){
        var b=new Bag();
        assertEquals("先认出口",inside(b,RULE).title());
        b.add(LIGHT,1);
        assertEquals("先看退路",inside(b,RULE).title());
        b.add(MEAL,1);
        assertEquals("给收获留位置",inside(b,RULE).title());
        b.add(SPACE,2);
        assertEquals("标出退路",inside(b,RULE).title());
    }
    @Test void fixedRewardAdviceFollowsTheActualStockThroughProcessing(){
        var b=new Bag();
        assertTrue(metal(b,false,false,true,true).contains("固定奖励"));
        assertEquals("",metal(b,true,false,true,true));
        b.add(PIECE,8);
        assertFalse(metal(b,true,false,true,true).contains("固定奖励"));
        b.add(PIECE,1);
        assertTrue(metal(b,true,false,true,true).contains("摆满九格"));
        assertEquals("",metal(b,true,false,false,true));
        b=new Bag();
        b.add(PILE,1);
        assertTrue(metal(b,true,false,true,true).contains("高炉"));
        assertEquals("",metal(b,true,false,true,false));
        b=new Bag();
        b.add(INGOT,1);
        b.plain("dimdoors:stable_fabric",3);
        b.plain("dimdoors:stable_fabric",2);
        assertTrue(metal(b,true,false,true,true).contains("最大一叠 3"));
        b.plain("dimdoors:stable_fabric",4);
        assertTrue(metal(b,true,false,true,true).contains("已备好"));
        assertTrue(metal(b,true,true,true,true).contains("已记"));
    }
    @Test void useHintsFollowExactPayoutItems(){
        for(String id:List.of("create:brass_ingot","create:goggles","minecraft:shield","immersiveengineering:hemp_fabric"))
            assertFalse(use(id).isBlank());
        assertEquals("",use("other:goggles"));
        assertEquals("",use("dimdoors:stable_fabric"));
    }
}
