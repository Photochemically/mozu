package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import dev.expedition.bridge.domain.*;
import java.util.*;
import net.minecraft.nbt.CompoundTag;

/** Pinned v1 debit for already placed contents. Chest claims can neither spend nor refund it. */
record SiteEndowment(int stock36,List<Integer> frames,FoundryReceipt foundry,MiningReceipt mining) {
    SiteEndowment(int stock36,List<Integer> frames,FoundryReceipt foundry){this(stock36,frames,foundry,null);}
    SiteEndowment(int stock36,List<Integer> frames){this(stock36,frames,null);}
    SiteEndowment {frames=List.copyOf(frames);}
    int gems(){return frames.stream().mapToInt(Integer::intValue).sum();}
    // 144 renewable supplies at 2/36, four awkward potions at 1/2 and one displayed iron tool at 4.
    static int stock(int tier){return 144*2+4*18+4*36+(tier>=3?7*4*36:0);}
    static SiteEndowment tower(int tier,int cap,List<Integer> prices) {
        if(prices.size()!=4)throw new IllegalArgumentException("Expected four frame rolls");
        var kept=new ArrayList<Integer>();
        for(int cost:prices) {
            int debit=GemBudget.decide(tier,cap,cost)==GemBudget.Decision.HOLD?cost:0;
            cap-=debit;
            kept.add(debit);
        }
        return new SiteEndowment(0,kept);
    }
    void validate(String target,int tier,int count,int cap) {
        if(mining!=null||MiningSite.target(target)){
            if(mining==null||!MiningSite.target(target)||!equals(mining.endow(tier))
                    ||count!=mining.barrels()+mining.descent())
                throw new IllegalArgumentException("Invalid mine endowment");
            return;
        }
        if(foundry!=null||FoundrySite.target(target)){
            if(foundry==null||!FoundrySite.target(target)||!equals(foundry.endow(tier))
                    ||count!=foundry.tables().values().stream().mapToInt(Integer::intValue).sum())
                throw new IllegalArgumentException("Inconsistent foundry stock");
            return;
        }
        if(KayraSite.target(target)){
            if(count!=84||stock36!=KayraSite.stock36(tier)||!frames.isEmpty())
                throw new IllegalArgumentException("Inconsistent keep stock");
            return;
        }
        var ship=SkySite.find(target);
        if(ship!=null){
            if(count!=ship.boxes()||stock36!=ship.stock36(tier)||!frames.isEmpty())
                throw new IllegalArgumentException("Invalid airship endowment");
            return;
        }
        if(AviarySite.target(target)){
            if(count!=37||stock36!=AviarySite.stock36(tier)||!frames.isEmpty())
                throw new IllegalArgumentException("Invalid aviary stock");
            return;
        }
        if(DarkSite.target(target)){
            if(count!=9||stock36!=DarkSite.stock36(tier)||!frames.isEmpty())
                throw new IllegalArgumentException("Invalid tower stock");
            return;
        }
        var fleet=FleetSite.find(target);
        if(fleet!=null){
            if(count!=fleet.count()||stock36!=fleet.stock36()||!frames.isEmpty())
                throw new IllegalArgumentException("Wrong ship or lookout endowment");
            return;
        }
        if(ExternalLoot.well(target)){
            if(count!=1||stock36!=0||!frames.isEmpty())throw new IllegalArgumentException("Wrong well receipt");
            return;
        }
        boolean camp=ExternalLoot.caravan(target);
        if(!ExternalLoot.supports(target)||count!=(camp?2:1)
                ||(camp?stock36!=stock(tier)||!frames.isEmpty():!equals(tower(tier,cap,frames))))
            throw new IllegalArgumentException("Mismatched site endowment");
    }
    CompoundTag save(){
        var n=new CompoundTag();
        n.putInt("Stock36",stock36);
        if(mining!=null)n.put("MiningV1",mining.save());
        if(foundry!=null)n.put("FoundryV1",foundry.save());
        n.putIntArray("Frames",frames.stream().mapToInt(Integer::intValue).toArray());
        return n;
    }
    static SiteEndowment load(CompoundTag n){
        if(!n.contains("Stock36",3)||!n.contains("Frames",11))throw new IllegalArgumentException("Missing site debit");
        return new SiteEndowment(n.getInt("Stock36"),Arrays.stream(n.getIntArray("Frames")).boxed().toList(),
                n.contains("FoundryV1")?FoundryReceipt.load(n.getCompound("FoundryV1")):null,
                n.contains("MiningV1")?MiningReceipt.load(n.getCompound("MiningV1")):null);
    }
    JsonObject snapshot(){
        var out=new JsonObject();
        out.addProperty("initialStock36",stock36);
        out.addProperty("framePoints",gems());
        var costs=new com.google.gson.JsonArray();
        frames.forEach(costs::add);
        out.add("frameCosts",costs);
        out.addProperty("framesKept",frames.stream().filter(i->i>0).count());
        out.addProperty("framesEmpty",frames.stream().filter(i->i==0).count());
        out.addProperty("stockRemoved",mining==null&&foundry==null&&frames.isEmpty()&&stock36==stock(1)?7:0);
        return out;
    }
}
