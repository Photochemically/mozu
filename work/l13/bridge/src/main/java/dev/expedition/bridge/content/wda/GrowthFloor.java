package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.BuildingBudget;
import dev.expedition.bridge.domain.BuildingBudget.*;
import net.minecraft.nbt.CompoundTag;
import java.util.List;

/** One observation per new signed building. The meter lives in the dungeon
 * ledger, never on a player or an individual inventory. */
record GrowthFloor(int order,int before,int after,int site,State state) {
    enum State { ARMED, DRY, EXISTING, HELD, PLACED }
    static final GrowthFloor ARMED=new GrowthFloor(0,0,0,-1,State.ARMED);
    static final String ITEM="kubejs:expedition_steelwoven_fiber";
    static final int COST=22*BuildingBudget.UNIT;

    static boolean enabled(JsonElement json,boolean tiers) {
        if(json==null)return false;
        var expected=new JsonObject();
        expected.addProperty("schema",1);
        expected.addProperty("candidate",ITEM);
        if(!tiers||!expected.equals(json)||!"1".equals(json.getAsJsonObject().get("schema").toString()))
            throw new IllegalArgumentException("Growth pilot requires tier pack and pinned candidate");
        for(int i=3;i<=5;i++)offer(i);
        return true;
    }
    private static Offer offer(int tier) {
        var item=BuildingBudget.quote(tier,ITEM,0,false,null,true);
        if(tier<3||tier>5||item.group()!=Group.GROWTH
                ||!item.charge(1).equals(new Usage(COST,1,0,0,0,0,0,0,0)))
            throw new IllegalArgumentException("Changed growth candidate or tier");
        return item;
    }
    static int step(int tier) {
        return switch(tier) {
            case 3 -> 20;
            case 4 -> 35;
            case 5 -> 55;
            default -> throw new IllegalArgumentException("Invalid growth tier");
        };
    }
    // A missed gate may allow exactly the paid unit. Do not reopen
    // grade IV/V's other growth slots or raise the building's value cap.
    static Usage allowOne(Usage limits) {
        if(limits.growth()>0)return limits;
        var f=limits.fields();
        f[1]=1;
        return Usage.from(f);
    }
    static boolean affordable(int tier,Usage limits,Usage paid,int committed,String table,int future,String target) {
        var plan=BuildingBudget.plan(List.of(new Line(offer(tier),1)),allowOne(limits),paid,committed,
                BuildingBudget.weight(table),future,target);
        return plan.kept()[0]==1;
    }
    static GrowthFloor next(int tier,int serial,int credit,int slot,boolean existing) {
        int total=credit+step(tier);
        if(serial<=0||credit<0||credit>=100||slot<0)throw new IllegalArgumentException("Invalid growth order");
        if(existing)return new GrowthFloor(serial,credit,0,slot,State.EXISTING);
        return total<100?new GrowthFloor(serial,credit,total,slot,State.DRY)
                :new GrowthFloor(serial,credit,0,slot,State.HELD);
    }
    GrowthFloor placed(){return new GrowthFloor(order,before,after,site,State.PLACED);}
    boolean charged(){return state==State.HELD||state==State.PLACED;}
    CompoundTag save() {
        var n=new CompoundTag();
        n.putInt("Order",order);n.putInt("Before",before);n.putInt("After",after);
        n.putInt("Site",site);n.putString("State",state.name());
        return n;
    }
    static GrowthFloor load(CompoundTag n,int tier) {
        step(tier);
        var state=State.valueOf(n.getString("State"));
        var ticket=state==State.ARMED?ARMED:next(tier,n.getInt("Order"),n.getInt("Before"),
                n.getInt("Site"),state==State.EXISTING);
        if(state==State.PLACED&&ticket.state==State.HELD)ticket=ticket.placed();
        if(!ticket.save().equals(n))throw new IllegalArgumentException("Invalid growth receipt");
        return ticket;
    }
    JsonObject report() {
        var out=new JsonObject();
        out.addProperty("order",order);out.addProperty("before",before);out.addProperty("after",after);
        out.addProperty("state",state.name());out.addProperty("item",ITEM);
        out.addProperty("debit36",charged()?COST:0);
        return out;
    }
}
