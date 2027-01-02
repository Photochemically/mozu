package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidPlan.*;
import static dev.expedition.exchange.WorkFloor.Level;

/** One instruction. Alternative jobs must be executable now and advance the same objective. */
record WorkshopNext(Kind kind,String item,int count,MidWorkshop.Step job,WorkshopPrep.Step prep,Quote other) {
    private WorkshopNext(Kind kind,String item,int count,MidWorkshop.Step job,WorkshopPrep.Step prep){
        this(kind,item,count,job,prep,null);
    }
    enum Kind { MERGE, RECORD, EAT, TABLE, MAKE, SUBSTITUTE, PREPARE, BASE, FETCH, CHECK }
    private static WorkshopNext item(Kind kind,String id,int n){return new WorkshopNext(kind,id,n,null,null);}
    private static boolean local(MidWorkshop.Step step){
        return step!=null&&step.site().level().compareTo(Level.VERIFY)<=0;
    }
    private static boolean equivalent(String a,String b){
        return a.equals(b)||(a.equals(IRON_ID)||a.equals(STEEL_ID))&&(b.equals(IRON_ID)||b.equals(STEEL_ID));
    }
    static WorkshopNext choose(Stock stock,List<Quote> choices,Set<String> pending,boolean baseDone,WorkshopPrep prep){
        var q=best(choices);
        if(q.done())return null;
        if(pending.contains("materials")&&stock.count(FABRIC_ID)>=4&&stock.biggestFabric()<4)
            return item(Kind.MERGE,FABRIC_ID,4);
        for(var id:MidWorkshop.held(stock,q,pending)){
            if(FieldRation.of(id)!=null)return item(Kind.EAT,id,1);
            return item(Kind.RECORD,id,id.equals(FABRIC_ID)?4:1);
        }
        var step=MidWorkshop.first(stock,q,baseDone);
        boolean seenTable=pending.contains("table")&&(stock.sees(CUTTER)||stock.sees(SALVAGE));
        if(local(step)&&(!seenTable||!Set.of(CUTTER,SALVAGE).contains(step.job().product())))
            return new WorkshopNext(Kind.MAKE,"",0,step,null);
        if(seenTable)
            return item(Kind.TABLE,stock.sees(CUTTER)?CUTTER:SALVAGE,1);
        MidWorkshop.Step alternative=null;
        Quote selected=null;
        for(var other:choices){
            if(other==q||other.way()!=q.way()||other.meal()!=q.meal())continue;
            var candidate=MidWorkshop.first(stock,other,baseDone);
            if(!local(candidate)||q.jobs().stream().noneMatch(j->equivalent(j.product(),candidate.job().product())))continue;
            if(alternative==null||candidate.site().level().compareTo(alternative.site().level())<0){
                alternative=candidate;
                selected=other;
            }
        }
        if(alternative!=null)return new WorkshopNext(Kind.SUBSTITUTE,"",0,alternative,null,selected);
        var upstream=prep.plan(q);
        // Only divert a blocked plan if one local conversion closes the other bill's sole gap.
        if((step==null||step.site().level()==Level.FIND)
                &&(upstream==null||upstream.shortBatch()||upstream.site().level()==Level.FIND)){
            for(var other:choices.stream().sorted(ORDER).toList()){
                if(other==q||other.way()!=q.way()||other.meal()!=q.meal()||other.blocked()
                        ||!other.equipment().isEmpty()||other.missing().size()!=1)continue;
                var alt=prep.plan(other);
                if(alt==null||alt.shortBatch()||alt.site().level().compareTo(Level.VERIFY)>0
                        ||alt.made()<alt.wanted()||!other.missing().containsKey(alt.goal()))continue;
                if(!alt.direct())continue;
                return new WorkshopNext(Kind.PREPARE,"",0,null,alt,other);
            }
        }
        if(upstream!=null&&(step==null||(!upstream.shortBatch()||step.site().level()==Level.FIND)
                &&upstream.site().level().compareTo(step.site().level())<0))
            return new WorkshopNext(Kind.PREPARE,"",0,null,upstream);
        if(step!=null)return new WorkshopNext(Kind.MAKE,"",0,step,null);
        if(!baseDone&&q.jobs().stream().anyMatch(j->j.product().equals(PEARL_ID))&&stock.count(FABRIC_ID)<=4)
            return item(Kind.BASE,FABRIC_ID,4);
        for(var id:q.missing().keySet())return item(Kind.FETCH,id,q.missing().get(id));
        return item(Kind.CHECK,"",0);
    }
    static String source(String id){
        return switch(id){
            case HEMP,FieldRation.WRAP -> "收割成熟的工业大麻，手制行粮用的纤维另留。";
            case "#forge:rods/wooden",BOARD -> "去林场取原木，去皮木留给机壳。";
            case "#forge:stripped_logs","#forge:stripped_wood" -> "用斧给木料去皮，留一块做机壳。";
            case VANILLA_LOOM -> "找普通织布机，或在配方页核对做法。";
            case "minecraft:paper" -> "去河边找甘蔗，或查造纸配方。";
            case "minecraft:black_dye" -> "沿水边找墨囊。";
            case BLUE_DYE -> "留意矢车菊或青金石。";
            case THREAD -> "留意维度门原生地牢箱，未必每箱都有。";
            case IRON -> "留意现成铁板，或带铁锭到辊压机旁重查。";
            case "minecraft:iron_ingot",IRON_BAR -> "带粗铁到熔炉旁重查。";
            case "minecraft:carrot" -> "去农田留一根胡萝卜。";
            case "minecraft:wheat" -> "去农田收割成熟小麦。";
            case "minecraft:sugar_cane" -> "去河岸收割，留根再长。";
            case "immersiveengineering:dust_wood" -> "查锯木留下的木屑。";
            case "silentgear:flax_fiber" -> "查看农田的亚麻收成。";
            case "minecraft:cobblestone" -> "采些圆石，熔炉要另备燃料。";
            case "create:sweet_roll" -> "厨房备面包，牧场备牛奶。";
            case "create:honeyed_apple" -> "果园留苹果，蜂场留蜂蜜。";
            case "create:chocolate_glazed_berries" -> "留甜浆果和液态巧克力。";
            case "create:bar_of_chocolate" -> "检查厨房的液态巧克力。";
            case "minecraft:ender_pearl" -> "可留意末影人掉落。";
            default -> "";
        };
    }
}
