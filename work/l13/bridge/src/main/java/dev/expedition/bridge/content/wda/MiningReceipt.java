package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.MiningSite;
import java.util.*;
import net.minecraft.nbt.CompoundTag;

/** Derive every quantity from signed segment counts, never from a reopened container or moving cart. */
record MiningReceipt(int straight,int triple,int turn,int descent,int cages){
    MiningReceipt{
        for(int n:new int[]{straight,triple,turn,descent,cages})if(n<0||n>128)
            throw new IllegalArgumentException("Mine count out of range");
        int mains=straight+triple+turn+descent;
        // Each of n-1 joins consumes a distinct main_1 socket. A turn has none, all other pieces have one.
        if(turn>1||mains<3||mains>64||cages>2*straight+triple+turn+descent)
            throw new IllegalArgumentException("Invalid assembled mine");
    }
    int segments(){return straight+triple+turn+descent;}
    int iron(){return straight*21+triple*16+turn*15;}
    int coal(){return triple*6+descent*25;}
    int powered(){return straight*27+triple*42+turn*20+descent*31;}
    int plain(){return straight*8+triple*18+turn*11;}
    int rails(){return powered()+plain();}
    int barrels(){return straight*5+triple*4+turn*2;}
    Map<String,Integer> tables(){
        var map=new TreeMap<String,Integer>();
        if(barrels()>0)map.put(MiningSite.BARREL,barrels());
        if(descent>0)map.put(MiningSite.TREASURE,descent);
        return Map.copyOf(map);
    }
    MiningSite.Supplies supplies(int tier){return MiningSite.supplies(tier,iron(),coal());}
    int cost36(int tier){return supplies(tier).cost36()+turn*2*36;}
    SiteEndowment endow(int tier){return new SiteEndowment(cost36(tier),List.of(),null,this);}
    CompoundTag save(){
        var n=new CompoundTag();
        n.putIntArray("Parts",new int[]{straight,triple,turn,descent,cages});
        return n;
    }
    static MiningReceipt load(CompoundTag tag){
        var a=tag.getIntArray("Parts");
        if(a.length!=5)throw new IllegalArgumentException("Missing mine inventory");
        return new MiningReceipt(a[0],a[1],a[2],a[3],a[4]);
    }
    JsonObject snapshot(int tier){
        var gson=new Gson();
        var out=new JsonObject();
        out.addProperty("tier",tier);
        out.add("segments",gson.toJsonTree(this));
        out.add("tables",gson.toJsonTree(tables()));
        out.addProperty("ironOre",iron());out.addProperty("coalOre",coal());
        out.addProperty("rails",plain());out.addProperty("poweredRails",powered());
        out.addProperty("carts",1);
        out.add("kept",gson.toJsonTree(supplies(tier)));
        out.addProperty("bubbleBases",turn*2);out.addProperty("mineMagma",turn*171+descent*151);
        out.addProperty("stock36",cost36(tier));
        return out;
    }
}
