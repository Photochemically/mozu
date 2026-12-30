package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static dev.expedition.exchange.Catalog.require;
import static dev.expedition.exchange.FieldKits.Mode;

/** Optional companion to the unmodified journey format. Bad notes cannot block a cargo receipt. */
record TravelRecord(UUID owner,UUID key,Mode mode,boolean extended,Focus focus,TravelFrame start,TravelFrame end) {
    static final String ACTIVE="ExpeditionFieldNotes1",RETURNED="ExpeditionLastNotes1";
    enum Focus {
        ALL("沿途见闻"), SITES("寻访旧址"), POTTERY("补拓陶纹"), RELICS("合拓旧物"), WILD("全册观测"), LIMBO("边狱见闻");
        final String title;
        Focus(String title){this.title=title;}
        String key(){return name().toLowerCase(Locale.ROOT);}
        boolean available(Mode mode,boolean traces,boolean animals,boolean limbo){
            return switch(this){
                case ALL -> traces || animals || limbo;
                case SITES -> traces;
                case POTTERY -> traces && (mode==Mode.RUIN || mode==Mode.DIVE);
                case RELICS -> traces && mode!=Mode.PATH;
                case WILD -> animals;
                case LIMBO -> limbo;
            };
        }
    }
    TravelRecord {
        require(owner!=null && key!=null && mode!=null && focus!=null && start!=null
            && focus.available(mode,true,true,true),"Invalid itinerary");
    }
    boolean matches(JourneyBook trip){
        return owner.equals(trip.owner()) && key.equals(trip.key()) && mode==trip.mode() && extended==trip.extended();
    }
    CompoundTag write(){
        var tag=new CompoundTag();
        tag.putUUID("Owner",owner);
        tag.putUUID("Trip",key);
        tag.putString("Route",mode.key());
        tag.putBoolean("Long",extended);
        tag.putString("Aim",focus.key());
        tag.put("From",start.write());
        if(end!=null)tag.put("Until",end.write());
        return tag;
    }
    static TravelRecord read(CompoundTag tag,UUID owner,boolean closed){
        require(tag.size()==(closed?7:6) && tag.hasUUID("Owner") && owner.equals(tag.getUUID("Owner")) && tag.hasUUID("Trip")
            && tag.contains("Route",Tag.TAG_STRING) && tag.contains("Aim",Tag.TAG_STRING)
            && tag.contains("Long",Tag.TAG_BYTE) && (tag.getByte("Long")==0 || tag.getByte("Long")==1)
            && tag.contains("From",Tag.TAG_COMPOUND) && (!closed || tag.contains("Until",Tag.TAG_COMPOUND)),"Malformed notes");
        var route=Arrays.stream(Mode.values()).filter(m->m.key().equals(tag.getString("Route"))).findFirst().orElseThrow();
        var focus=Arrays.stream(Focus.values()).filter(f->f.key().equals(tag.getString("Aim"))).findFirst().orElseThrow();
        return new TravelRecord(owner,tag.getUUID("Trip"),route,tag.getBoolean("Long"),focus,
            TravelFrame.read(tag.getCompound("From")),closed?TravelFrame.read(tag.getCompound("Until")):null);
    }
    static TravelRecord find(CompoundTag root,JourneyBook trip,boolean closed){
        String slot=closed?RETURNED:ACTIVE;
        if(!root.contains(slot))return null;
        var record=read(root.getCompound(slot),trip.owner(),closed);
        return record.matches(trip)?record:null;
    }
    // Called after the base record has been accepted. Check owner, nonce and state again before publishing.
    static boolean begin(CompoundTag root,JourneyBook trip,Focus focus,TravelFrame from){
        if(trip.end()!=null || !trip.equals(JourneyBook.get(root,trip.owner(),false)))return false;
        if(root.contains(ACTIVE) && find(root,trip,false)!=null)return false;
        var fresh=new TravelRecord(trip.owner(),trip.key(),trip.mode(),trip.extended(),focus,from,null);
        root.put(ACTIVE,fresh.write());
        return true;
    }
    static boolean finish(CompoundTag root,JourneyBook live,TravelFrame end){
        if(live.end()!=null || root.contains(JourneyBook.LIVE))return false;
        var notes=find(root,live,false);
        if(notes==null)return false;
        var receipt=JourneyBook.get(root,live.owner(),true);
        if(receipt==null || !notes.matches(receipt) || find(root,receipt,true)!=null)return false;
        var done=new TravelRecord(notes.owner,notes.key,notes.mode,notes.extended,notes.focus,notes.start,Objects.requireNonNull(end));
        root.put(RETURNED,done.write());
        root.remove(ACTIVE);
        return true;
    }
}
