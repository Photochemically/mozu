package dev.expedition.bridge.city;

import dev.expedition.bridge.domain.ExteriorStructure.Footprint;
import dev.expedition.bridge.worldgen.EntranceRetries;
import net.minecraft.nbt.*;
import java.util.*;

/** Server-thread journal. Only unfulfilled, actually generated roof sections
 * live here. The ordinary attempt/portal index owns permanent tombstones. */
public final class RoofBook {
    public enum State { WAITING, NO_SITE, SPACING, WRITE_ERROR, OCCUPIED }
    public record Section(Footprint root,int x,int z,int ground,int floors,int ruin) {
        public Section {
            if(root==null||root.id()==null||root.id().isBlank()||root.width()<1||root.width()>16
                    ||root.depth()<1||root.depth()>16||Math.abs((long)x)>1875000||Math.abs((long)z)>1875000
                    ||x<root.x()||z<root.z()||x-(long)root.x()>=root.width()||z-(long)root.z()>=root.depth()
                    ||!Skyline.rooftop(floors,ruin)||Math.abs((long)ground)>1000000)
                throw new IllegalArgumentException("Invalid city roof");
        }
        public int roof(){return ground+6*floors;}
        public boolean atRoof(int feet){return feet>=roof()&&feet<=roof()+6;}
        public long chunk(){return pack(x,z);}
        public UUID id(long seed){return Skyline.id(seed,root.x(),root.z());}
    }
    public record Entry(Section section,State state) {}
    private final Map<Long,Entry> pending=new LinkedHashMap<>();
    private final LinkedHashSet<Long> ready=new LinkedHashSet<>();
    private final EntranceRetries retries=new EntranceRetries();
    // A transient scan may skip a previously checked prefix only while no
    // new reservation has appeared. The journal itself remains authoritative.
    private long additions;
    long additions(){return additions;}
    private final Runnable dirty;
    public RoofBook(Runnable dirty){this.dirty=dirty;}
    static long pack(int x,int z){return Integer.toUnsignedLong(x)|((long)z<<32);}
    public Entry get(long chunk){return pending.get(chunk);}
    public int size(){return pending.size();}
    public int ready(){return ready.size();}
    public void wake(long chunk){
        if(pending.containsKey(chunk)){retries.cancel(chunk);ready.add(chunk);}
    }
    void retry(Section s,long now){if(pending.containsKey(s.chunk()))retries.later(s.chunk(),now);}
    void resume(long now){retries.resume(now,ready::add);}
    Section poll() {
        if(ready.isEmpty())return null;
        var it=ready.iterator();var key=it.next();it.remove();
        return pending.get(key).section();
    }
    void add(Section s) {
        var prev=pending.putIfAbsent(s.chunk(),new Entry(s,State.WAITING));
        if(prev==null){additions++;dirty.run();}
        else if(!prev.section().equals(s))throw new IllegalStateException("Conflicting city roof geometry");
        wake(s.chunk());
    }
    boolean blocked(Section s,State reason) {
        if(reason!=State.OCCUPIED)retries.cancel(s.chunk());
        var entry=Objects.requireNonNull(get(s.chunk()));
        if(entry.state()==reason)return false;
        pending.put(s.chunk(),new Entry(s,reason));dirty.run();return true;
    }
    void finish(Section s) {
        var f=s.root();
        for(int x=f.x();x<f.x()+f.width();x++)for(int z=f.z();z<f.z()+f.depth();z++) {
            var key=pack(x,z);var entry=get(key);
            if(entry!=null&&entry.section().root().equals(f)){
                pending.remove(key);ready.remove(key);retries.cancel(key);dirty.run();
            }
        }
    }
    public void write(CompoundTag tag) {
        if(pending.isEmpty()){tag.remove("CityRoofs");return;}
        var list=new ListTag();
        for(var entry:pending.values()){
            var s=entry.section();var r=s.root();
            var t=new CompoundTag();t.putString("Building",r.id());t.putString("State",entry.state().name());
            t.putIntArray("V1",new int[]{r.x(),r.z(),r.width(),r.depth(),s.x(),s.z(),s.ground(),s.floors(),s.ruin()});
            list.add(t);
        }
        tag.put("CityRoofs",list);
    }
    public void read(CompoundTag tag) {
        if(!tag.contains("CityRoofs"))return;
        if(!(tag.get("CityRoofs") instanceof ListTag list))throw new IllegalArgumentException("Invalid city roofs");
        for(var row:list) {
            if(!(row instanceof CompoundTag t))throw new IllegalArgumentException("Invalid city roof row");
            var a=t.getIntArray("V1");
            if(a.length!=9)throw new IllegalArgumentException("Invalid city roof coordinates");
            var s=new Section(new Footprint(t.getString("Building"),a[0],a[1],a[2],a[3]),a[4],a[5],a[6],a[7],a[8]);
            if(pending.putIfAbsent(s.chunk(),new Entry(s,State.valueOf(t.getString("State"))))!=null)
                throw new IllegalArgumentException("Duplicate city roof section");
            additions++;
        }
    }
}
