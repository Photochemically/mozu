package dev.expedition.bridge.domain;

import java.util.*;
import static dev.expedition.bridge.domain.BuildingBudget.*;

/** V9 airships. Each hull is one ticket, regardless of how many native starts it has. */
public enum SkySite {
    RIDER("rider",8,10,18,Map.of("barrels",5,"normal",2,"treasure",2)),
    CONQUEROR("conqueror",4,12,14,Map.of("barrels",10,"normal",4,"treasure",2)),
    CHALLENGER("challenger",6,33,22,Map.of("supply",2,"normal",3,"treasure",5,"theater",2));

    public static final DungeonSpec.Environment ENV=new DungeonSpec.Environment(200,6,4,8,
            IslandPlan.Surface.VOID,0,false,DungeonSpec.EntryMode.START_DECK);
    public final String name,target,id,root;
    public final int parts,sockets,resources;
    public final Map<String,Integer> tables;
    SkySite(String name,int parts,int sockets,int resources,Map<String,Integer> kinds){
        this.name=name;this.parts=parts;this.sockets=sockets;this.resources=resources;
        target="dungeons_arise:heavenly_"+name;
        id="expedition_bridge:external_v9/heavenly_"+name;
        root="dungeons_arise:chests/heavenly_"+name+"/heavenly_"+name+"_";
        var rows=new HashMap<String,Integer>();kinds.forEach((key,count)->rows.put(root+key,count));
        tables=Map.copyOf(rows);
    }
    public static SkySite find(String target){
        for(var ship:values())if(ship.target.equals(target))return ship;
        return null;
    }
    public static boolean table(String table){
        if(table!=null)for(var ship:values())if(ship.tables.containsKey(table))return true;
        return false;
    }
    public int exits(){return this==CHALLENGER?4:3;}
    public int boxes(){return tables.values().stream().mapToInt(Integer::intValue).sum();}
    public boolean selected(DungeonSpec spec){return spec!=null&&target.equals(spec.target())&&id.equals(spec.id());}
    public static void validateSelection(DungeonSpec spec){
        var ship=find(spec.target());
        if(ship!=null&&!ship.selected(spec))throw new IllegalArgumentException("Legacy hull is read-only");
    }
    public DungeonSpec spec(){
        return new DungeonSpec(id,DungeonSpec.Provider.WDA,target,Set.of(1,2,3,4,5),1,ENV,exits(),
                this==CHALLENGER?List.of(570,950,1520,2090,2850):List.of(2736,3648,5016,5928,6840),Map.of());
    }
    public int actors(int tier){return this==CHALLENGER?new int[]{0,1,3,5,7}[tier-1]:0;}
    public int cap(int tier,String mob){
        if(tier<1||tier>5)return 0;
        return switch(mob){
            case "minecraft:wither_skeleton" -> actors(tier)+new int[]{0,1,3,5,7}[tier-1];
            case "minecraft:husk" -> this==RIDER?new int[]{0,2,3,4,5}[tier-1]:0;
            case "minecraft:phantom" -> new int[]{0,0,1,2,3}[tier-1];
            case "minecraft:hoglin" -> new int[]{0,0,1,1,2}[tier-1];
            case "minecraft:slime" -> this==CHALLENGER?new int[]{0,0,1,2,2}[tier-1]:0;
            default -> 0;
        };
    }
    public int keep(String block,int tier){
        return switch(block){
            case "gold_block" -> this==RIDER?Math.max(0,tier-3):0;
            case "coal_block" -> this==RIDER?Math.max(0,tier-2):0;
            case "bone_block" -> this==CONQUEROR?new int[]{0,2,4,8,12}[tier-1]:0;
            default -> throw new IllegalArgumentException("Unknown hull stock");
        };
    }
    public int stock36(int tier){
        if(tier<1||tier>5)throw new IllegalArgumentException("Invalid sky tier");
        return UNIT*switch(this){
            // 12 sticky pistons, 8 repeaters, 89 dust equivalents plus lamp and switch, rounded up.
            case RIDER -> 182+27*keep("gold_block",tier)+18*keep("coal_block",tier);
            case CONQUEROR -> 3*keep("bone_block",tier);
            case CHALLENGER -> 23+6*3+52/2;
        };
    }
    // Keep the moving redstone assembly functional. Its fixed debit exceeds L on tiers I and II.
    // The declining supplement is always smaller than the debit, and cannot be spent on chests.
    public int allowance36(int tier){return this==RIDER?UNIT*new int[]{150,120,80,36,0}[tier-1]:0;}

    public Map<UUID,FoundryBudget.Quota> shares(int tier,List<FoundryBudget.Chest> boxes){
        var counts=new HashMap<String,Integer>();
        boxes.forEach(c->counts.merge(c.table(),1,Integer::sum));
        if(tier<1||tier>5||!counts.equals(tables))throw new IllegalArgumentException("Incomplete airship loot mix");
        var grants=new HashMap<UUID,FoundryBudget.Quota>();
        // One full ingot equivalent, in either the theater or the treasury. Reserve
        // it at seal time so opening order cannot pick a second equipment slot.
        boolean theaterWins=this==CHALLENGER&&tier==5&&
                (boxes.stream().mapToLong(FoundryBudget.Chest::seed).sum()&1L)!=0;
        for(var table:tables.keySet()){
            var sorted=boxes.stream().filter(c->c.table().equals(table))
                    .sorted(Comparator.comparingLong(FoundryBudget.Chest::seed).thenComparing(FoundryBudget.Chest::ticket)).toList();
            boolean treasure=table.equals(root+"treasure"),stage=table.equals(root+"theater");
            int stones=tier<3?0:treasure?(this==CHALLENGER?2*tier-4:tier-2):
                    stage?tier-3:table.equals(root+"normal")&&this!=RIDER?tier-2:0;
            for(int i=0;i<sorted.size();i++){
                int metal=0;
                if(tier>=3&&this!=RIDER&&treasure&&i<tier-2)metal=this==CHALLENGER&&tier==5&&i==0&&!theaterWins?4:1;
                if(stage&&tier>=4&&i==0)metal=theaterWins?4:1;
                if(grants.put(sorted.get(i).ticket(),new FoundryBudget.Quota(metal,i<stones?1:0))!=null)
                    throw new IllegalArgumentException("Duplicate airship site");
            }
        }
        return Map.copyOf(grants);
    }
    public static int take(FoundryBudget.Balance balance,String id,int count){
        return balance.take(switch(id){
            case "minecraft:netherite_hoe","minecraft:netherite_boots","minecraft:netherite_pickaxe","minecraft:netherite_helmet" -> "minecraft:netherite_ingot";
            default -> id;
        },count);
    }
    public static Offer price(int tier,String id,String rarity,Offer base){
        var offer=AviarySite.price(tier,id,rarity,base);
        if(offer==Offer.BLOCK)return offer;
        int floor=switch(id){
            case "minecraft:wither_rose" -> 4*UNIT;
            case "minecraft:chorus_fruit" -> 2*UNIT;
            case "minecraft:stone","minecraft:red_wool","minecraft:rose_bush","minecraft:carrot","minecraft:pumpkin" -> UNIT/2;
            case "minecraft:netherite_hoe","minecraft:netherite_boots","minecraft:netherite_pickaxe","minecraft:netherite_helmet" -> 60*UNIT;
            default -> 0;
        };
        if(offer.price()>=floor)return offer;
        return new Offer(offer==Offer.PASS?Group.BULK:offer.group(),floor,offer.loose(),offer.salvage(),offer.book());
    }
}
