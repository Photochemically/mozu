package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.FirstSteps.Good.*;

/** Suggestions only. Historical criteria, current supplies and claim receipts have different lifetimes. */
final class FirstSteps {
    private FirstSteps(){}
    record Rule(int lights,int meals,int blocks,int slots){
        static final Rule OFF=new Rule(0,0,0,0);
        boolean enabled(){return lights>0;}
        static Rule read(JsonElement data){
            var rows=entries(data,"firstSteps");
            require(rows.size()==1,"firstSteps");
            var r=rows.get(0).getAsJsonObject();
            fields(r,"lights","meals","blocks","slots");
            return new Rule(integer(r,"lights",64),integer(r,"meals",64),integer(r,"blocks",64),integer(r,"slots",36));
        }
    }
    enum Good { LOG,PLANK,STICK,COAL,ROCK,PICK,BENCH,FURNACE,CARRIED_BENCH,CARRIED_FURNACE,WHEAT,RAW,
        HOME_LIGHT,HOME_MEAL,LIGHT,MEAL,BLOCK,SPACE,STRIPPED,BRASS,CLOTH,PAPER,
        PIECE,PILE,INGOT,STABLE,BLANK,GOGGLES,SHIELD,FIBER,ALLOY,ANDESITE,NUGGET }
    private static final Set<String> MEALS=Set.of("bread","baked_potato","cooked_chicken","cooked_beef","cooked_cod","cooked_salmon");
    private static final Set<String> WOODS=Set.of("oak","birch","spruce","jungle","acacia","dark_oak","mangrove","cherry");
    static final class Bag {
        private final EnumMap<Good,Integer> counts=new EnumMap<>(Good.class);
        int n(Good g){return counts.getOrDefault(g,0);}
        boolean has(Good g){return n(g)>0;}
        void add(Good g,int count){counts.merge(g,count,Integer::sum);}
        void plain(String id,int count){
            switch(id){
                case "kubejs:expedition_sigil_blank" -> add(BLANK,count);
                case "create:brass_ingot" -> add(BRASS,count);
                case "create:andesite_alloy" -> add(ALLOY,count);
                case "immersiveengineering:hemp_fiber" -> add(FIBER,count);
                case "immersiveengineering:hemp_fabric" -> add(CLOTH,count);
                case "born_in_chaos_v1:pieceofdarkmetal" -> add(PIECE,count);
                case "born_in_chaos_v1:pileof_dark_metal" -> add(PILE,count);
                case "born_in_chaos_v1:dark_metal_ingot" -> add(INGOT,count);
                case "dimdoors:stable_fabric" -> counts.merge(STABLE,count,Math::max);
            }
            if(!id.startsWith("minecraft:"))return;
            var key=id.substring(10);
            if(DepartureLights.DRY.contains(key)||DepartureLights.WET.contains(key))add(LIGHT,count);
            if(key.equals("torch")||key.equals("lantern"))add(HOME_LIGHT,count);
            if(MEALS.contains(key)){
                add(HOME_MEAL,count);
                add(MEAL,count);
            }
            switch(key){
                case "cooked_mutton","cooked_porkchop","cooked_rabbit","pumpkin_pie","golden_carrot" -> add(MEAL,count);
                case "potato","chicken","beef","cod","salmon" -> add(RAW,count);
                case "wheat" -> add(WHEAT,count);
                case "paper" -> add(PAPER,count);
                case "coal","charcoal" -> add(COAL,count);
                case "stick" -> add(STICK,count);
                case "iron_nugget" -> add(NUGGET,count);
                case "crafting_table" -> add(CARRIED_BENCH,count);
                case "furnace" -> add(CARRIED_FURNACE,count);
                case "cobblestone","cobbled_deepslate","blackstone" -> {add(ROCK,count);add(BLOCK,count);}
                case "stone","dirt","deepslate","netherrack","bricks","stone_bricks","tuff","diorite","granite" -> add(BLOCK,count);
                case "andesite" -> {add(ANDESITE,count);add(BLOCK,count);}
                default -> {
                    if(key.endsWith("_planks") && WOODS.contains(key.substring(0,key.length()-7))){
                        add(PLANK,count);
                        add(BLOCK,count);
                    }else if(key.endsWith("_log")){
                        var type=key.substring(0,key.length()-4);
                        if(WOODS.contains(type))add(LOG,count);
                        else if(type.startsWith("stripped_")&&WOODS.contains(type.substring(9)))add(STRIPPED,count);
                    }
                }
            }
        }
    }
    record Hint(String title,String detail){}
    private static Hint wood(Bag b,String purpose){
        if(b.has(LOG)||b.has(STRIPPED))return new Hint("先拆木板","一根原木拆成四块木板，"+purpose+"。");
        return new Hint("先找一棵树","空手取原木，打开背包拆木板，"+purpose+"。天黑前找个落脚处。");
    }
    private static Hint table(Bag b){
        if(b.has(CARRIED_BENCH))return new Hint("摆好工作台","背包或副手已有工作台，放在身边就能用。");
        return b.n(PLANK)>=4?new Hint("放下工作台","在背包里用四块木板摆满四格，做好后放在落脚处。")
            :wood(b,"四块木板做工作台");
    }
    private static Hint fire(Bag b){
        if(!b.has(FURNACE)){
            if(b.has(CARRIED_FURNACE))return new Hint("摆好熔炉","把随身的熔炉放在身边，留好燃料。");
            if(!b.has(BENCH))return table(b);
            if(b.n(ROCK)>=8)return new Hint("搭个熔炉","在工作台沿外圈放八块圆石一类的石料，做好后放下。");
            if(!b.has(PICK)){
                if(b.n(STICK)<2)return b.n(PLANK)<2?wood(b,"先备两块做木棍")
                    :new Hint("先做木棍","两块木板上下叠成四根木棍，留两根做镐。");
                return b.n(PLANK)<3?wood(b,"再备三块做木镐")
                    :new Hint("做一把木镐","工作台顶排放三块木板，中间竖放两根木棍。");
            }
            return new Hint("挖些圆石","再取 "+(8-b.n(ROCK))+" 块石料做熔炉。路上遇到煤也可以先采。");
        }
        if(b.has(COAL)||b.has(PLANK))return null;
        return wood(b,"留一块木板作燃料");
    }
    static Hint lighting(Bag b,boolean torch){
        if(!torch)return new Hint("找现成照明","查配方或找普通火把、灯笼。");
        if(b.has(COAL)){
            if(b.has(STICK))return new Hint("合成火把","煤炭或木炭放上，木棍放下。一组材料做四支。");
            return b.n(PLANK)<2?wood(b,"两块木板做木棍")
                :new Hint("先做木棍","两块木板上下叠成木棍，再配煤炭或木炭做火把。");
        }
        var step=fire(b);
        if(step!=null)return step;
        return b.has(LOG)||b.has(STRIPPED)?new Hint("烧一块木炭","熔炉上格放原木，下格放一块木板。木炭配木棍做火把。")
            :new Hint("留一根原木","再取一根原木烧木炭，木板留作燃料。");
    }
    static Hint food(Bag b){
        if(b.n(WHEAT)>=3 && (b.has(BENCH)||!b.has(RAW)||b.has(CARRIED_BENCH)&&!canCook(b)))
            return b.has(BENCH)?new Hint("做一份面包","在工作台把三份小麦横排。"):table(b);
        if(b.has(RAW)){
            var step=fire(b);
            if(step!=null)return step;
            return new Hint("烤一份口粮","把土豆、生鸡肉、牛肉、鳕鱼或鲑鱼放进熔炉，用木板或煤作燃料。");
        }
        return new Hint("找一份吃的","三份小麦能做面包，也可以烤土豆、鸡肉、牛肉、鳕鱼或鲑鱼。");
    }
    private static boolean canCook(Bag b){
        return b.has(RAW) && b.has(FURNACE) && (b.has(PLANK)||b.has(COAL));
    }
    private static Hint prepare(Bag b,boolean mealNeeded,boolean torch){
        // Prefer a meal we can actually finish over a shopping trip for lights.
        // Keep the last plank for charcoal if a log is already on hand.
        boolean immediate=torch && (b.has(COAL)?b.has(STICK)||b.n(PLANK)>=2
            :b.has(FURNACE) && b.has(PLANK) && (b.has(LOG)||b.has(STRIPPED)));
        if(!immediate && mealNeeded){
            if((b.has(BENCH)||b.has(CARRIED_BENCH)) && b.n(WHEAT)>=3)return food(b);
            if(canCook(b) && (!b.has(COAL)||b.n(COAL)>1||b.has(PLANK)||!torch))return food(b);
        }
        return lighting(b,torch);
    }
    static Hint settle(Bag b,boolean lightRecorded,boolean mealRecorded,boolean torch){
        if(!lightRecorded&&!b.has(HOME_LIGHT))return prepare(b,!mealRecorded&&!b.has(HOME_MEAL),torch);
        if(!mealRecorded&&!b.has(HOME_MEAL))return food(b);
        return new Hint("记住落脚处","照亮入口，记下坐标。留好回家的路。");
    }
    static Hint door(Bag b,Rule r,boolean torch){
        if(b.n(SPACE)<r.slots)return new Hint("腾出背包","再空出 "+(r.slots-b.n(SPACE))+" 格，给沿途发现和首次补给留位置。");
        if(b.n(LIGHT)<r.lights)return prepare(b,b.n(MEAL)<r.meals,torch);
        if(b.n(MEAL)<r.meals)return food(b);
        if(b.n(BLOCK)<r.blocks)return new Hint("补些垫脚方块","再带 "+(r.blocks-b.n(BLOCK))+" 块泥土、圆石或普通木板等，用来搭回程路。");
        return new Hint("轻装齐了","先记门外坐标，进去先找出口。分岔口把火把插在同一侧。不要在口袋里试睡。");
    }
    static Hint workshop(Bag b,boolean fiberRecorded,boolean alloyRecorded,boolean alloyRecipe){
        if(!alloyRecorded&&!b.has(ALLOY)&&alloyRecipe && (fiberRecorded||b.has(FIBER)||b.n(ANDESITE)>=2&&b.n(NUGGET)>=2)){
            int rock=Math.max(0,2-b.n(ANDESITE)),iron=Math.max(0,2-b.n(NUGGET));
            if(rock+iron==0)return new Hint("合成安山合金","背包四格里，对角放两块安山岩，另两格放铁粒。");
            var lack=new StringJoiner("、");
            if(rock>0)lack.add("安山岩 "+rock);
            if(iron>0)lack.add("铁粒 "+iron);
            return new Hint("备齐合金材料","还缺"+lack+"。凑齐后在背包里交错摆满四格。");
        }
        if(!fiberRecorded&&!b.has(FIBER))return new Hint("收集工业大麻纤维","从草丛找工业大麻种子，在耕地种下，留出上方空间，成熟后收割。");
        if(!alloyRecorded&&!b.has(ALLOY))return new Hint("备一份安山合金","查看当前配方或找现成合金。");
        return new Hint("查看手记","拿到过纤维和安山合金就能记下这一页，可分次完成。");
    }
    static Hint inside(Bag b,Rule r){
        if(!b.has(LIGHT))return new Hint("先认出口","没有常用照明，别走远。沿已探明的路回撤，别在这里试睡。");
        if(!b.has(MEAL))return new Hint("先看退路","没见到常用旅粮，先记下出口，留体力返程。");
        if(b.n(SPACE)<r.slots)return new Hint("给收获留位置","先确认出口。可选补给能回去再领，不必现在腾格子。");
        return new Hint("标出退路","先找出口，岔路的火把都插在同一侧。不要在口袋里试睡。");
    }
    static String metal(Bag b,boolean entered,boolean mid,boolean pileRecipe,boolean blastRecipe){
        if(b.n(PIECE)>=9 && pileRecipe)return "暗金属碎片 "+b.n(PIECE)+"/9 · 在工作台摆满九格做一堆，取出可记初次工业加工。";
        if(b.has(PILE)&&blastRecipe)return "暗金属堆在手，送入高炉炼成暗金属锭。";
        if(b.has(INGOT)){
            if(mid)return "暗金属锭在手，中期加工已记。";
            return b.n(STABLE)>=4?"暗金属锭和同格四块稳定织物已备好，可查看中期加工进度。"
                :"保留暗金属锭，同一格凑够 4 块稳定织物。当前最大一叠 "+b.n(STABLE)+"。";
        }
        if(!pileRecipe || entered&&!b.has(PIECE))return "";
        return "暗金属碎片 "+b.n(PIECE)+"/9 · "+(entered?"凑齐九份再合成暗金属堆。":"首次探索登记后有九份固定奖励，可合成暗金属堆。");
    }
    static String use(String item){
        return switch(item){
            case "create:goggles" -> "戴在头上，望向机械查看运转信息。";
            case "create:brass_ingot" -> "可留作黄铜机壳等机械零件。";
            case "minecraft:shield" -> "放在副手，留意耐久，给撤退留些余地。";
            case "immersiveengineering:hemp_fabric" -> "可作工坊原料。与稳定织物用途不同。";
            default -> "";
        };
    }
    static boolean introductory(Stage stage,boolean entered,boolean started,Trail.Route task){
        return !entered && !started && (stage==Stage.START||stage==Stage.EARLY)
            && (task==null||task.id().equals(FieldPath.BASE+"hearth"));
    }
}
