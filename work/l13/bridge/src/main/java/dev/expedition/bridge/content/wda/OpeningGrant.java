package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import dev.expedition.bridge.domain.EngineerLoot;
import dev.expedition.bridge.domain.ExteriorBudget;
import net.minecraft.nbt.*;
import java.util.*;
import static dev.expedition.bridge.content.wda.ExteriorLedger.Mode;

/** A named, explicit offer. No inference from unrelated changes to a player's inventory. */
record OpeningGrant(Offer offer,State state,int room,int sent,Proof proof) {
    // Legacy receipts remain readable but never acquire a retrospective owner check.
    enum Proof { LEGACY, BOUND, CHECKED, READ_BACK, OWNER_LOST, MENU_CLOSED, FOREIGN_MENU,
        SOURCE_LOST, VIEW_CHANGED, ABORTED, INTERRUPTED, RESTART;
        boolean fits(State state){
            if(this==LEGACY)return true;
            return switch(state){
                case WAITING -> this==BOUND;
                case WRITING,FULL,CAPPED -> this==CHECKED;
                case PAID,PARTIAL -> this==READ_BACK;
                case DETACHED -> this==OWNER_LOST || this==MENU_CLOSED || this==FOREIGN_MENU ||
                        this==SOURCE_LOST || this==VIEW_CHANGED;
                case STOPPED -> this==ABORTED || this==RESTART;
                case UNCERTAIN -> this==INTERRUPTED || this==RESTART;
            };
        }
    }
    private Proof next(Proof evidence){return proof==Proof.LEGACY?proof:evidence;}
    static final int MAX=8, MAX_DELAY=200;
    enum To { PLAYER, BOX }
    enum State { WAITING, WRITING, PAID, FULL, PARTIAL, CAPPED, DETACHED, STOPPED, UNCERTAIN }
    record Offer(String key,String item,To to,int count,int delay,int price) {
        Offer {
            Objects.requireNonNull(to);
            if(key.length()>80 || !key.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || count<1 || count>64 ||
                    delay<0 || delay>MAX_DELAY || price<=0 || price>720*36)
                throw new IllegalArgumentException("Invalid reward request");
        }
        static Offer of(String root,String key,String item,To to,int count,int delay){
            return new Offer(key,item,to,count,delay,unit(root,item));
        }
        boolean fits(String root){return price==unit(root,item);}
        private static int unit(String root,String id) {
            // Plain supplies only. Do not mint an untagged version of an artifact, blueprint or progression item.
            return switch(id){
                case "minecraft:iron_ingot","minecraft:copper_ingot","minecraft:bread","minecraft:torch",
                     "minecraft:coal","minecraft:paper","minecraft:string","minecraft:redstone" -> ExteriorBudget.price(id);
                case "immersiveengineering:stick_treated","immersiveengineering:hemp_fabric",
                     "immersiveengineering:coal_coke" -> EngineerLoot.price(root,id);
                default -> 0;
            };
        }
    }
    OpeningGrant {
        Objects.requireNonNull(offer);Objects.requireNonNull(state);
        if(!proof.fits(state) || room<0 || room>offer.count*offer.price || sent<0 || sent>offer.count)
            throw new IllegalArgumentException("Invalid reward amount");
    }
    static OpeningGrant waitFor(Offer o){return new OpeningGrant(o,State.WAITING,0,0,Proof.LEGACY);}
    static OpeningGrant bound(Offer o){return new OpeningGrant(o,State.WAITING,0,0,Proof.BOUND);}
    boolean waiting(){return state==State.WAITING;}
    int permitted(Mode mode){return mode==Mode.SURVEY?offer.count:room/offer.price;}
    int charged(Mode mode){
        return switch(state) {
            case WRITING,UNCERTAIN -> room/offer.price*offer.price;
            case PAID,PARTIAL -> Math.min(sent,room/offer.price)*offer.price;
            default -> 0;
        };
    }
    OpeningGrant start(Mode mode,int free){
        if(!waiting())throw new IllegalStateException("Duplicate reward");
        int available=Math.min(offer.price*offer.count,Math.max(0,free));
        return new OpeningGrant(offer,mode==Mode.SETTLE && available<offer.price?State.CAPPED:State.WRITING,available,0,next(Proof.CHECKED));
    }
    OpeningGrant end(Mode mode,int actual){
        if(state!=State.WRITING || actual<0 || actual>permitted(mode))throw new IllegalStateException("Invalid delivery");
        return new OpeningGrant(offer,actual==0?State.FULL:actual<permitted(mode)?State.PARTIAL:State.PAID,room,actual,next(actual==0?Proof.CHECKED:Proof.READ_BACK));
    }
    OpeningGrant stop(State why){
        return stop(why,why==State.UNCERTAIN?Proof.INTERRUPTED:Proof.ABORTED);
    }
    OpeningGrant stop(State why,Proof evidence){
        if(!(waiting() && (why==State.STOPPED || why==State.DETACHED) || state==State.WRITING && why==State.UNCERTAIN))
            throw new IllegalStateException("Not an active reward");
        return new OpeningGrant(offer,why,room,0,next(evidence));
    }
    boolean valid(Mode mode,String root){
        if(!offer.fits(root))return false;
        int max=permitted(mode);
        return switch(state) {
            case DETACHED,STOPPED,WAITING -> room==0 && sent==0;
            case CAPPED -> max==0 && sent==0;
            case WRITING,UNCERTAIN,FULL -> max>0 && sent==0;
            case PARTIAL -> sent>0 && sent<max;
            case PAID -> sent>0 && sent==max;
        };
    }
    JsonObject report(Mode mode){
        var o=new JsonObject();o.addProperty("key",offer.key);o.addProperty("item",offer.item);
        o.addProperty("to",offer.to.name());o.addProperty("count",offer.count);o.addProperty("delay",offer.delay);
        o.addProperty("unit36",offer.price);o.addProperty("state",state.name());o.addProperty("room36",room);
        if(proof!=Proof.LEGACY)o.addProperty("proof",proof.name());
        o.addProperty("sent",sent);o.addProperty("debit36",charged(mode));return o;
    }
    CompoundTag save(){
        var n=new CompoundTag();n.putInt("Version",proof==Proof.LEGACY?1:2);
        if(proof!=Proof.LEGACY)n.putString("Proof",proof.name());
        n.putString("Key",offer.key);n.putString("Item",offer.item);
        n.putString("To",offer.to.name());n.putString("State",state.name());
        n.putIntArray("Values",new int[]{offer.count,offer.delay,offer.price,room,sent});return n;
    }
    static OpeningGrant load(CompoundTag n){
        int[] a=n.getIntArray("Values");
        int version=n.getInt("Version");
        if(!n.contains("Version",Tag.TAG_INT) || (version!=1 && version!=2) || a.length!=5
                || (version==1?n.contains("Proof"):!n.contains("Proof",Tag.TAG_STRING)))
            throw new IllegalArgumentException("Invalid delivery receipt");
        var offer=new Offer(n.getString("Key"),n.getString("Item"),To.valueOf(n.getString("To")),a[0],a[1],a[2]);
        var proof=version==1?Proof.LEGACY:Proof.valueOf(n.getString("Proof"));
        if(version==2 && proof==Proof.LEGACY)throw new IllegalArgumentException("Missing delivery proof");
        var g=new OpeningGrant(offer,State.valueOf(n.getString("State")),a[3],a[4],proof);
        if((g.waiting() || g.state==State.WRITING) && g.sent!=0)
            throw new IllegalArgumentException("Unexpected payment on a live reward");
        // Live associations never survive a restart. Keep uncertain debits, never replay a write.
        if(g.waiting())return g.stop(State.STOPPED,Proof.RESTART);
        return g.state==State.WRITING?g.stop(State.UNCERTAIN,Proof.RESTART):g;
    }
}
