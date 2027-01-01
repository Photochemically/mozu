package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.WorkFloor.Tool;

/** A read-only view. A net gain has no item identity and is never added to current inventory. */
final class ReturnPlan {
    private ReturnPlan(){}
    static final String PIECES="born_in_chaos_v1:pieceofdarkmetal", NUGGET="born_in_chaos_v1:dark_metal_nugget",
        BRASS="create:brass_ingot",PAPER="minecraft:paper",FIBER="immersiveengineering:hemp_fiber",
        STICK="minecraft:stick",SHIELD="minecraft:shield",GOGGLES="create:goggles";
    enum Group {
        NOW("now","现在能用"),WORK("work","留给工坊"),KEEP("keep","妥善保存");
        final String key,title;
        Group(String key,String title){this.key=key;this.title=title;}
    }
    enum Route {
        PILE(PIECES,9,Tool.TABLE,"九份暗金属碎片摆满九格，做一堆"),
        COMPACT(PIECES,9,Tool.COMPACT,"压九份暗金属碎片，做一堆"),
        BLAST(HEAP,1,Tool.BLAST,"一堆暗金属炼成一锭"),
        INGOT(NUGGET,9,Tool.TABLE,"九粒暗金属粒摆满九格，做一锭"),
        WEAVE(THREAD,4,Tool.WEAVE,"四份世界纤维织一块稳定织物"),
        PRESS(THREAD,4,Tool.COMPACT,"压四份世界纤维，做一块稳定织物"),
        FABRIC(FIBER,8,Tool.TABLE,"八份工业大麻纤维围一根木棍，做一块坚韧布料",STICK,1),
        BOOK(CLOTH_ID,1,Tool.COMPACT,"一块坚韧布料配三张纸压成一本书",PAPER,3),
        IRON("minecraft:raw_iron",1,Tool.SMELT,"一份粗铁炼成一锭"),
        IRON_FAST("minecraft:raw_iron",1,Tool.BLAST,"一份粗铁炼成一锭"),
        COPPER_ORE("minecraft:raw_copper",1,Tool.SMELT,"一份粗铜炼成一锭"),
        COPPER_FAST("minecraft:raw_copper",1,Tool.BLAST,"一份粗铜炼成一锭"),
        GOLD("minecraft:raw_gold",1,Tool.SMELT,"一份粗金炼成一锭"),
        GOLD_FAST("minecraft:raw_gold",1,Tool.BLAST,"一份粗金炼成一锭");
        final String item,description,extra;
        final int cost,side;
        final Tool tool;
        Route(String item,int cost,Tool tool,String description){this(item,cost,tool,description,"",0);}
        Route(String item,int cost,Tool tool,String description,String extra,int side){
            this.item=item;this.cost=cost;this.tool=tool;this.description=description;this.extra=extra;this.side=side;
        }
    }
    record Row(String id,Group group,int held,int gain,int free,String use){}
    record Step(Route route,WorkFloor.Site site,int batches){}
    record Gap(Route route,int primary,int extra){
        int missing(){return primary+extra;}
    }
    record Result(List<Row> rows,Step first,Gap gap){
        List<Row> group(Group group){return rows.stream().filter(row->row.group==group).toList();}
    }
    // Equipment is never an ingredient. Unknown tags and graded variants cannot unlock a batch.
    record Stock(HaulPlan haul,boolean receipt,boolean pinned,boolean uncertain,boolean mid,
                 int stableStack,Set<String> usable){
        Stock{usable=Set.copyOf(usable);}
        int count(String id){return haul.carried().getOrDefault(id,0);}
        boolean reserved(String id){return pinned && SourceBill.STOCK.contains(id);}
        int free(String id){
            if(uncertain || reserved(id) || HaulPlan.treasure(id))return 0;
            int stock=haul.surplus().getOrDefault(HaulPlan.unit(id),0);
            return receipt?Math.min(stock,haul.raw(id)):stock;
        }
        int batches(Route r){
            int n=free(r.item)/r.cost;
            // Secondary inputs must also be verified and unreserved. A receipt never borrows old supplies.
            return r.side==0?n:Math.min(n,free(r.extra)/r.side);
        }
    }
    private static String rare(String id,Stock s){
        if(Discovery.sherd(id))return "陶片留作收藏，先核对拓印";
        if(id.endsWith("_smithing_template"))return "留第一份原件，复制后再考虑使用";
        if(id.equals("minecraft:enchanted_book"))return "先看附魔与等级，留给合适的装备";
        if(id.equals("minecraft:heart_of_the_sea"))return "留给潮涌核心，鹦鹉螺壳一起存放";
        if(id.equals("minecraft:filled_map"))return "保留地图原件，核对标记与探索区域";
        if(HaulPlan.treasure(id))return "稀有物或收藏品，先单独保存";
        return switch(id){
            case DARK -> s.mid?"留给后续工艺":"先留一锭，搭配同格四块稳定织物";
            case FABRIC_ID -> s.mid?"留下备用，和坚韧布料分开放":
                s.stableStack>=4?"同格四块已备，另留暗金属锭":
                s.haul.stock().getOrDefault(HaulPlan.unit(id),0)>=4?"把普通稳定织物合到同一格，另留暗金属锭":"先攒到同格四块，另留暗金属锭";
            case MasterGoods.BLANK -> "先攒六片，留给后期符石调配";
            case MasterGoods.DUST,MasterGoods.SLATE -> "神秘工坊与强化共用，先留料";
            case MasterGoods.MYTHIC,MasterGoods.EPIC,MasterGoods.SOCKET,MasterGoods.REFINE -> "留给高阶装备强化";
            case MasterGoods.FIBER,MasterGoods.WOVEN,MasterGoods.STAR -> "留给高阶材料与装备";
            case "minecraft:ancient_debris","minecraft:netherite_scrap","minecraft:netherite_ingot" -> "留给装备升级和高阶工艺";
            case "minecraft:diamond","minecraft:emerald" -> "先留给升级、复制或采购";
            case "minecraft:nautilus_shell","minecraft:ender_pearl","minecraft:shulker_shell",PEARL_ID -> "探索和制作共用，先单独存好";
            case "apotheosis:gem" -> "先核对宝石属性与适配部位";
            default -> null;
        };
    }
    private static String ready(String id){
        if(id.equals(SHIELD)||id.equals(GOGGLES))return FirstSteps.use(id);
        if(FieldRation.of(id)!=null)return "下趟可带的行粮";
        if(id.startsWith("minecraft:")){
            var key=id.substring(10);
            if(DepartureLights.DRY.contains(key)||DepartureLights.WET.contains(key))return "先照亮落脚处，再留一些给路上";
        }
        return switch(id){
            case "minecraft:bread","minecraft:cooked_cod","minecraft:cooked_salmon","minecraft:cooked_beef",
                 "minecraft:cooked_rabbit","minecraft:cooked_chicken","minecraft:cooked_mutton","minecraft:cooked_porkchop",
                 "minecraft:baked_potato","minecraft:golden_carrot","minecraft:pumpkin_pie" -> "可补充饥饿值，也能留作旅粮";
            case "minecraft:coal","minecraft:charcoal" -> "可给熔炉补燃料，也可留作火把";
            case "minecraft:honey_bottle" -> "中毒时饮用";
            case "minecraft:apple","minecraft:carrot","minecraft:melon_slice","minecraft:sweet_berries" -> "可即时充饥，留些给厨房";
            case "minecraft:cobblestone","minecraft:cobbled_deepslate","minecraft:dirt","minecraft:stone" -> "补好落脚处，余下可作垫脚方块";
            case "minecraft:milk_bucket" -> "可清除效果，也会清掉有益效果";
            case BENCH,FURNACE,WorkFloor.OVEN,"minecraft:chest","minecraft:barrel" -> "放在落脚点使用";
            default -> null;
        };
    }
    private static String work(String id){
        return switch(id){
            case PIECES -> "留作暗金属堆的原料";
            case NUGGET -> "暗金属粒可另攒，和碎片分开";
            case HEAP -> "送高炉，留意燃料";
            case THREAD -> "稳定织物与织机共用，先留线";
            case CLOTH_ID -> "工坊布料，可与机壳和行粮衔接";
            case FIBER -> "织布或包行粮，先照顾出发用量";
            case BRASS -> "留给黄铜机壳";
            case CASING -> "可衔接远行前夜和机械装配";
            case TUBE_ID,IRON_ID,STEEL_ID,"create:precision_mechanism","create:andesite_alloy" -> "优先留给机械和机电装配";
            case PAPER -> "抄写和测绘用料";
            case "minecraft:wheat","minecraft:potato","minecraft:beef","minecraft:cod","minecraft:salmon" -> "厨房留料，先补旅粮";
            case "minecraft:bone" -> "磨成骨粉，给农田和果园留料";
            case "minecraft:rotten_flesh" -> "先留给牧师，见面再查报价";
            case "minecraft:spider_eye" -> "留给药水和发酵工艺";
            case "minecraft:string","minecraft:leather","minecraft:feather","minecraft:ink_sac" -> "留作抄写、纺织或装订用料";
            case "minecraft:iron_ingot","minecraft:copper_ingot","minecraft:gold_ingot","minecraft:redstone",
                 "minecraft:lapis_lazuli","minecraft:quartz","minecraft:amethyst_shard" -> "基础工艺与后续装配共用";
            default -> HaulBag.industrial(id)||SourceBill.STOCK.contains(id)?"先核对加工与备料需求":null;
        };
    }
    private static String heldReason(HaulPlan haul,String id){
        for(var h:haul.holds())if(h.id().equals(id))return switch(h.reason()){
            case SAMPLE -> "先留作拓印样品";
            case TOOL,CRAFT -> "下趟工具或制作用料已预留";
            case LIGHT -> "下趟照明已预留";
            case MEAL,FLUID -> "下趟口粮或调配用料已预留";
            case POWDER -> "下趟显迹粉用料已预留";
        };
        return "无可核实余量，先留好";
    }
    private static Row row(Stock s,String id){
        int n=s.count(id),gain=s.haul.gains().getOrDefault(id,0),free=s.free(id);
        int sample=s.haul.held(id,HaulPlan.Reason.SAMPLE);
        String why=rare(id,s);
        Group g=Group.KEEP;
        if(why==null){
            if(s.reserved(id))why="与已标记的工坊目标共用，先核对缺料";
            else if(sample>0)why="先留 "+sample+" 件作拓印样品";
            else if(s.usable.contains(id) && ready(id)!=null){g=Group.NOW;why=ready(id);}
            else if(s.haul.unsorted(id)>0 || s.haul.count(s.haul.stock(),id)>s.haul.stock().getOrDefault(HaulPlan.unit(id),0))
                why="含特殊数据或品质，单独核对";
            else if(free==0)why=heldReason(s.haul,id);
            else if(ready(id)!=null){g=Group.NOW;why=ready(id);}
            else if(work(id)!=null){g=Group.WORK;why=work(id);}
            else why="用途未核实，先存放";
        }
        if(s.receipt && n==0){g=Group.KEEP;why="已不在主背包";}
        else if(s.receipt&&free==0&&g!=Group.KEEP){g=Group.KEEP;why="本趟没有可核实余量";}
        return new Row(id,g,n,gain,free,why);
    }
    static Result sort(Stock s,Set<Route> valid,WorkFloor floor){
        var ids=s.receipt?s.haul.gains().keySet():s.haul.carried().keySet();
        var rows=ids.stream().map(id->row(s,id)).sorted(Comparator.comparing(Row::group)
            .thenComparingInt(r->r.held>0?0:1).thenComparing(Row::id)).toList();
        Step best=null;
        Gap gap=null;
        for(var r:Route.values()){
            if(!valid.contains(r))continue;
            int n=s.batches(r);
            if(n==0){
                if(s.free(r.item)>0){
                    var need=new Gap(r,Math.max(0,r.cost-s.free(r.item)),r.side==0?0:Math.max(0,r.side-s.free(r.extra)));
                    if(gap==null||need.missing()<gap.missing())gap=need;
                }
                continue;
            }
            var site=floor.site(r.tool);
            if(best==null || site.level().compareTo(best.site.level())<0)best=new Step(r,site,n);
        }
        return new Result(rows,best,best==null?gap:null);
    }
}
