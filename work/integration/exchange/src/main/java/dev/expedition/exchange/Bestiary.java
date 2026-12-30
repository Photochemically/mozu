package dev.expedition.exchange;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static dev.expedition.exchange.Catalog.*;

/** Pages come from server data. Only a stable species id and reading level are saved. */
record Bestiary(Map<String,Page> pages){
    static final Bestiary EMPTY=new Bestiary(Map.of());
    static final String LEDGER="ExpeditionBestiary1";
    enum Section {
        NIGHT("暮色", "minecraft", "zombie","skeleton","spider","creeper","enderman"),
        IRON("锈甲", "born_in_chaos_v1", "zombie_bruiser","skeleton_thrasher","door_knight",
            "fallen_chaos_knight","supreme_bonescaller"),
        ASH("余烬", "born_in_chaos_v1", "firelight","restless_spirit","nightmare_stalker",
            "siamese_skeletons","phantom_creeper","skeleton_demoman"),
        GIANTS("异变", "mutantmonsters", "mutant_zombie","mutant_skeleton","mutant_creeper","mutant_enderman");
        final String title;
        final List<String> ids;
        Section(String title,String owner,String... keys){
            this.title=title;
            ids=Arrays.stream(keys).map(k->owner+":"+k).toList();
        }
        String key(){return name().toLowerCase(Locale.ROOT);}
        static Section of(String id){
            for(var section:values())if(section.ids.contains(id))return section;
            throw new IllegalArgumentException("Unknown species");
        }
    }
    record Page(String id,String note,String detail,String warning){}
    static final List<String> IDS=Arrays.stream(Section.values()).flatMap(s->s.ids.stream()).toList();
    Bestiary { pages=Map.copyOf(pages); }
    static Bestiary read(JsonElement data){
        Map<String,Page> pages=new HashMap<>();
        for(var entry:entries(data,"bestiary")){
            var obj=entry.getAsJsonObject();
            fields(obj,"entity","note","detail","warning");
            var id=string(obj,"entity");
            require(IDS.contains(id) && !pages.containsKey(id),"Unknown or duplicate species");
            pages.put(id,new Page(id,string(obj,"note"),string(obj,"detail"),string(obj,"warning")));
        }
        require(pages.size()==IDS.size(),"Incomplete bestiary");
        return new Bestiary(pages);
    }
    private static String string(JsonObject obj,String key){
        var value=obj.getAsJsonPrimitive(key);
        require(value.isString(),"Expected journal text");
        var text=value.getAsString();
        require(text.length()<=84 && !text.isBlank() && text.codePoints().noneMatch(c->
            Character.isISOControl(c) || c==167 || Character.getType(c)==Character.FORMAT),"Invalid journal text");
        return text;
    }

    enum Rank { UNKNOWN, SEEN, STUDIED }
    record Journal(UUID owner,Map<String,Rank> ranks){
        Journal {
            Objects.requireNonNull(owner);
            ranks=Map.copyOf(ranks);
            require(ranks.size()<=IDS.size() && IDS.containsAll(ranks.keySet()) && !ranks.containsValue(Rank.UNKNOWN),
                "Unexpected research");
        }
        Rank rank(String id){return ranks.getOrDefault(id,Rank.UNKNOWN);}
        Journal observe(String id,double distance,boolean pursuing,float health,float maximum){
            require(IDS.contains(id) && Double.isFinite(distance) && distance>0 && distance<=32
                && Float.isFinite(health) && health>0 && Float.isFinite(maximum) && maximum>0,"Invalid observation");
            var prior=rank(id);
            if(prior==Rank.STUDIED || prior==Rank.SEEN && !(pursuing || distance<=8 || health<=maximum/2))return this;
            var next=new HashMap<>(ranks);
            next.put(id,prior==Rank.UNKNOWN?Rank.SEEN:Rank.STUDIED);
            return new Journal(owner,next);
        }
        CompoundTag write(){
            var tag=new CompoundTag();
            tag.putUUID("Owner",owner);
            var levels=new CompoundTag();
            ranks.forEach((id,rank)->levels.putByte(id,(byte)(rank==Rank.STUDIED?2:1)));
            tag.put("Pages",levels);
            return tag;
        }
        static Journal load(CompoundTag ledger,UUID owner){
            require(ledger!=null,"Malformed player data");
            if(!ledger.contains(LEDGER))return new Journal(owner,Map.of());
            var tag=ledger.getCompound(LEDGER);
            require(tag.size()==2 && tag.hasUUID("Owner") && owner.equals(tag.getUUID("Owner"))
                && tag.contains("Pages",Tag.TAG_COMPOUND),"Malformed journal");
            var levels=tag.getCompound("Pages");
            require(levels.size()<=IDS.size(),"Oversized journal");
            Map<String,Rank> ranks=new HashMap<>();
            for(String id:levels.getAllKeys()){
                int n=levels.getByte(id);
                require(levels.contains(id,Tag.TAG_BYTE) && (n==1 || n==2),"Unexpected research level");
                ranks.put(id,n==2?Rank.STUDIED:Rank.SEEN);
            }
            return new Journal(owner,ranks);
        }
    }
}
