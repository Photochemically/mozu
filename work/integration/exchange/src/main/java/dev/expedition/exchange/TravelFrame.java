package dev.expedition.exchange;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static dev.expedition.exchange.Discovery.*;
import static dev.expedition.exchange.Catalog.require;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.TravelFrame.Field.*;

/** A fixed-size personal reading. OFF and BAD never count as zero. Bit order is part of the notes format. */
record TravelFrame(Map<Field,Integer> marks,String layout) {
    static final int OFF=-2,BAD=-1;
    enum Field {
        VALID(14),LEADS(14),STAMPS(14),PATTERNS(20),READY(3),CLAIMED(3),INVALID(3),
        PRESENT(20),LOCAL(20),SEEN(20),STUDIED(20),FOLIO(3),TIDE(2),PAIRS(3),ARCHIVE(5);
        final int limit;
        Field(int bits){limit=(1<<bits)-1;}
    }
    static final List<Field> PRINTS=List.of(VALID,LEADS,STAMPS,PATTERNS,READY,CLAIMED,INVALID);
    static final List<Field> ANIMALS=List.of(PRESENT,LOCAL,SEEN,STUDIED);
    static final List<String> SPECIES=Bestiary.IDS.stream().sorted().toList();
    static final List<Site> PLACES=List.of(Site.values());
    static final List<Relic> OLD=List.of(Relic.values());
    static String fingerprint(String text){
        try{
            var digest=java.security.MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        }catch(java.security.NoSuchAlgorithmException missing){throw new IllegalStateException(missing);}
    }
    // The order is part of the persisted format. Do not store a list of undiscovered names in a player's data.
    private static final String SPECIES_ORDER=fingerprint(String.join(";",SPECIES));
    static int bit(int n){require(n>=0 && n<30,"Invalid position");return 1<<n;}
    static <T> int mask(List<T> ids,Predicate<T> include){
        int bits=0;
        for(int i=0;i<ids.size();i++)if(include.test(ids.get(i)))bits|=bit(i);
        return bits;
    }
    static boolean subset(int before,int after){return (before&~after)==0;}
    static void check(Map<Field,Integer> data,List<Field> fields){
        int first=data.get(fields.get(0));
        for(var f:fields)require(first<0?data.get(f)==first:data.get(f)>=0,"Partial source");
    }
    TravelFrame {
        marks=Map.copyOf(marks);
        require(marks.size()==Field.values().length && layout!=null && (layout.isEmpty() || layout.matches("[0-9a-f]{64}")),"Missing readings");
        for(var f:Field.values())require(marks.get(f)>=OFF && marks.get(f)<=f.limit,"Invalid reading");
        check(marks,PRINTS);
        check(marks,ANIMALS);
        require((marks.get(VALID)<0)==layout.isEmpty(),"Missing paper index");
        if(marks.get(VALID)>=0){
            require(subset(marks.get(LEADS),marks.get(VALID)) && subset(marks.get(CLAIMED),marks.get(READY))
                && (marks.get(CLAIMED)&marks.get(INVALID))==0,"Invalid traces");
        }
        if(marks.get(PRESENT)>=0)require(subset(marks.get(LOCAL),marks.get(PRESENT))
            && subset(marks.get(STUDIED),marks.get(SEEN)),"Invalid study");
    }
    int get(Field f){return marks.get(f);}
    CompoundTag write(){
        var n=new CompoundTag();
        marks.forEach((f,bits)->n.putInt(f.name(),bits));
        n.putString("Layout",layout);
        n.putString("SpeciesOrder",SPECIES_ORDER);
        return n;
    }
    static TravelFrame read(CompoundTag n){
        require(n.size()==Field.values().length+2 && n.contains("Layout",Tag.TAG_STRING)
            && n.contains("SpeciesOrder",Tag.TAG_STRING),"Bad field count");
        var fields=new EnumMap<Field,Integer>(Field.class);
        for(var f:Field.values()){
            require(n.contains(f.name(),Tag.TAG_INT),"Bad reading type");
            fields.put(f,n.getInt(f.name()));
        }
        if(!SPECIES_ORDER.equals(n.getString("SpeciesOrder")))ANIMALS.forEach(f->fields.put(f,BAD));
        return new TravelFrame(fields,n.getString("Layout"));
    }
    // Stable across display translations and resource order. Do not reinterpret a pottery bit after a pack change.
    record Paper(List<String> ids,Map<String,Site> origins,String layout){
        static Paper of(Discovery data){
            var places=new TreeMap<String,Site>();
            data.pages().forEach((site,page)->{
                for(var id:page.items())if(sherd(id))require(places.put(id,site)==null,"Duplicate source");
            });
            require(places.size()==20,"Incomplete pottery index");
            var text=new StringJoiner(";");
            PLACES.forEach(site->text.add(site.key()));
            OLD.forEach(r->text.add(r.key()+"@"+r.site.key()+r.pairs));
            places.forEach((id,site)->text.add(id+"@"+site.key()));
            return new Paper(List.copyOf(places.keySet()),Map.copyOf(places),fingerprint(text.toString()));
        }
        int pair(List<String> pair){return mask(ids,pair::contains);}
        boolean matches(TravelFrame f){
            if(!layout.equals(f.layout))return false;
            for(int i=0;i<ids.size();i++)if((f.get(PATTERNS)&bit(i))!=0 &&
                (f.get(STAMPS)&bit(origins.get(ids.get(i)).ordinal()))==0)return false;
            for(var r:OLD){
                boolean ready=(f.get(STAMPS)&bit(r.site.ordinal()))!=0
                    && r.pairs.stream().allMatch(p->(pair(p)&f.get(PATTERNS))!=0);
                if(ready!=((f.get(READY)&bit(r.ordinal()))!=0))return false;
            }
            return true;
        }
    }
    static final class Reader {
        final EnumMap<Field,Integer> marks=new EnumMap<>(Field.class);
        String layout="";
        Reader(){for(var f:Field.values())marks.put(f,OFF);}
        TravelFrame frame(){return new TravelFrame(marks,layout);}
        void traces(Discovery data,CompoundTag root,UUID owner,Set<Site> valid,Set<Site> leads){
            try{
                var paper=Paper.of(data);
                var j=data.load(root,owner);
                int claimed=0,invalid=0;
                for(var r:OLD){
                    var status=Claims.status(root,r.node,j::qualifies);
                    if(status==Claims.Status.CLAIMED && r.ready(j)
                        && "gear".equals(root.getCompound(Claims.KEY).getString(r.node.id())))claimed|=bit(r.ordinal());
                    else if(status==Claims.Status.CLAIMED || status==Claims.Status.INVALID)invalid|=bit(r.ordinal());
                }
                marks.put(VALID,mask(PLACES,valid::contains));
                marks.put(LEADS,mask(PLACES,s->valid.contains(s) && leads.contains(s)));
                marks.put(STAMPS,mask(PLACES,j.sites()::contains));
                marks.put(PATTERNS,mask(paper.ids,j.patterns()::contains));
                marks.put(READY,mask(OLD,r->r.ready(j)));
                marks.put(CLAIMED,claimed);
                marks.put(INVALID,invalid);
                layout=paper.layout;
            }catch(RuntimeException malformed){unavailable(PRINTS);}
        }
        void unavailable(List<Field> fields){
            fields.forEach(f->marks.put(f,BAD));
            if(fields.contains(VALID))layout="";
        }
        void animals(CompoundTag root,UUID owner,Mode mode,GoalRoster roster,Predicate<String> present){
            try{
                var j=Bestiary.Journal.load(root,owner);
                int available=mask(SPECIES,present);
                marks.put(PRESENT,available);
                marks.put(LOCAL,available&mask(SPECIES,id->roster.local(mode,id)));
                marks.put(SEEN,mask(SPECIES,id->j.rank(id)!=Bestiary.Rank.UNKNOWN));
                marks.put(STUDIED,mask(SPECIES,id->j.rank(id)==Bestiary.Rank.STUDIED));
            }catch(RuntimeException malformed){unavailable(ANIMALS);}
        }
        void limbo(CompoundTag tag,boolean hazards,boolean shore,boolean archive){
            int flags=LimboSurvey.read(tag);
            marks.put(FOLIO,flags<0?BAD:flags&LimboSurvey.ALL);
            if(hazards)marks.put(TIDE,LimboTide.read(tag));
            if(shore)marks.put(PAIRS,LimboShore.read(tag));
            if(archive)marks.put(ARCHIVE,LimboArchive.read(tag));
        }
    }
}
