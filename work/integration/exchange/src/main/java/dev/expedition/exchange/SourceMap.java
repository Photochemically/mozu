package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.MasterGoods.*;

/** Destination hints describe where to look. They never become items, completed tasks or known locations. */
final class SourceMap {
    private SourceMap(){}
    enum Place {
        NETHER("下界",Mode.MINE,"深红铁看矿层，残骸要熔炼。烈焰棒找要塞，另备抗火。"),
        END("末地外岛",Mode.PATH,"矿层找蔚蓝银，末地城找潜影贝。星尘掉落需诅咒身份与特殊掉落开启，以太矿石看末地城箱表和掉落开关。"),
        DRAGON("末地龙息",Mode.PATH,"另带玻璃瓶，龙息出现时再收集。"),
        DOORS("维度门原生地牢",Mode.PATH,"留意世界纤维。若需稳定织物，先查织机或辊压。"),
        CAVES("主世界洞穴",Mode.MINE,"寻找金矿、紫水晶洞或黑曜石，按成品缺口折回加工。"),
        NIGHT("主世界夜间",Mode.RUIN,"幻翼膜与末影珍珠看生物与掉落条件。"),
        WITHER("凋灵挑战",null,"邪恶精华需满足诅咒身份与特殊掉落条件，另行准备挑战。"),
        WORKSHOP("基地与工坊",null,"先看工序。宝石尘可查多余宝石拆解，神化材料查对应稀有度拆解，精密构件另查装配。"),
        OTHER("另查来源",null,"按当前配方、标签和启用的模组确认，未计入外出收益。");
        final String title,hint;
        final Mode mode;
        Place(String title,Mode mode,String hint){this.title=title;this.mode=mode;this.hint=hint;}
    }
    enum Kind { GATHER, DROP, CHANCE, LOCAL, UNKNOWN }
    record Origin(Place place,Kind kind){}
    private static Origin origin(String id){
        return switch(id){
            case ForgeSupply.ORE -> new Origin(Place.END,Kind.CHANCE);
            case EVIL -> new Origin(Place.WITHER,Kind.DROP);
            case "minecraft:shulker_shell",STAR -> new Origin(Place.END,Kind.DROP);
            case "silentgear:azure_silver_ingot" -> new Origin(Place.END,Kind.GATHER);
            case "minecraft:dragon_breath" -> new Origin(Place.DRAGON,Kind.GATHER);
            case "silentgear:crimson_iron_ingot","minecraft:netherite_scrap",NETHER,"minecraft:nether_bricks" ->
                    new Origin(Place.NETHER,Kind.GATHER);
            case "minecraft:blaze_rod",BLAZE,"minecraft:magma_cream" -> new Origin(Place.NETHER,Kind.DROP);
            case MidGoods.FABRIC_ID,MidGoods.THREAD -> new Origin(Place.DOORS,Kind.CHANCE);
            case "minecraft:obsidian","minecraft:gold_ingot","minecraft:gold_nugget","minecraft:amethyst_shard",
                    BASE,POWDER,FE,MidGoods.STONE -> new Origin(Place.CAVES,Kind.GATHER);
            case ENDER,"minecraft:phantom_membrane" -> new Origin(Place.NIGHT,Kind.DROP);
            case SLATE,BLANK,DUST,WIRE,SOCKET,REFINE,MYTHIC,EPIC,PEARL,FIBER,WOVEN,TABLE,START,"minecraft:enchanting_table",MidGoods.STEEL,ForgePlan.MECHANISM,ForgeSupply.SHELL,ForgeGuide.INGOT,
                    ForgePlan.TYRIAN,ForgePlan.CRIMSON,ForgeSupply.AZURE,SHEET,"minecraft:ender_eye" ->
                    new Origin(Place.WORKSHOP,Kind.LOCAL);
            default -> new Origin(Place.OTHER,Kind.UNKNOWN);
        };
    }
    record Stop(Place place,Map<String,Integer> items,Set<String> drops,Set<String> chances){
        int reliable(){return items.size()-drops.size()-chances.size();}
        Mode kit(){
            if(place==Place.END && items.keySet().equals(Set.of("silentgear:azure_silver_ingot")))return Mode.MINE;
            if(place==Place.NETHER && reliable()==0)return Mode.RUIN;
            return place.mode;
        }
    }
    static List<Stop> rank(Map<String,Integer> gaps){
        var byPlace=new EnumMap<Place,Map<String,Integer>>(Place.class);
        for(var e:SourceBill.positive(gaps).entrySet())
            byPlace.computeIfAbsent(origin(e.getKey()).place,k->new TreeMap<>()).put(e.getKey(),e.getValue());
        var stops=new ArrayList<Stop>();
        byPlace.forEach((place,items)->{
            var drops=new TreeSet<String>();
            var chances=new TreeSet<String>();
            for(var id:items.keySet())switch(origin(id).kind){
                case DROP -> drops.add(id);
                case CHANCE -> chances.add(id);
                default -> {}
            }
            stops.add(new Stop(place,Collections.unmodifiableMap(items),Set.copyOf(drops),Set.copyOf(chances)));
        });
        // Prefer a trip with several non-chest objectives. A stack of ore is still a single objective.
        return stops.stream().sorted(Comparator.comparingInt((Stop s)->s.place==Place.WORKSHOP?0:s.place==Place.OTHER?3:s.kit()==null?2:1)
            .thenComparingInt(s->s.chances.size()-s.items.size()).thenComparingInt(s->-s.reliable())
            .thenComparingInt(s->-s.items.size())).toList();
    }
}
