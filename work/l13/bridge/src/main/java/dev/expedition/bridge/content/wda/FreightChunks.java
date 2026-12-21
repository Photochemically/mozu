package dev.expedition.bridge.content.wda;

import net.minecraft.nbt.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import java.util.*;
import java.lang.ref.WeakReference;

/** Same-session ticket. Require an unload, the exact private tag actually
 * serialized before or during unload and a different loaded chunk. Never retain a world. */
final class FreightChunks {
    private record Key(String host,long chunk){}
    private record Entry(long block,String bank,CompoundTag proof){}
    private static final class Passage {
        final WeakReference<Object> original;
        WeakReference<Object> next;
        boolean left;
        final Set<Entry> entries=new HashSet<>();
        Passage(Object old){original=new WeakReference<>(old);}
    }
    private final Map<Key,Passage> passages=new LinkedHashMap<>();
    private int count;
    void clear(){passages.clear();count=0;}
    private void remove(Key key){
        var p=passages.remove(key);if(p!=null)count-=p.entries.size();
    }
    private Passage start(Key k,Object old){
        remove(k);
        while(passages.size()>=512)remove(passages.keySet().iterator().next());
        var p=new Passage(old);passages.put(k,p);return p;
    }
    void leave(String host,long key,Object old){
        var k=new Key(host,key);var p=passages.get(k);
        if(p==null||p.original.get()!=old||p.next!=null)p=start(k,old);
        p.left=true;
    }
    void save(String host,long key,Object old,CompoundTag root){
        var k=new Key(host,key);var p=passages.get(k);
        // A clean chunk is not necessarily serialized again on unload.
        // Cache only tags present in the latest save. Never authorize a
        // reload from an autosave without observing the actual unload.
        if(p!=null&&(p.original.get()!=old||p.next!=null)){
            if(p.next==null||p.next.get()!=old)return;
            remove(k);p=null;
        }
        if(p!=null){count-=p.entries.size();p.entries.clear();}
        var data=root.getList("block_entities",Tag.TAG_COMPOUND);
        if(data.size()>4096){remove(k);return;}
        try{
            for(int i=0;i<data.size();i++){
                var block=data.getCompound(i);
                for(String bank:BANKS){
                    if(!block.contains(bank))continue;
                    if(p==null)p=start(k,old);
                    var pos=new BlockPos(block.getInt("x"),block.getInt("y"),block.getInt("z"));
                    var list=block.getList(bank,Tag.TAG_COMPOUND);
                    if(new ChunkPos(pos).toLong()!=key||list.isEmpty()||list.size()>256){remove(k);return;}
                    for(int z=0;z<list.size();z++){
                        var proof=list.getCompound(z);
                        if(count>=2048||proof.sizeInBytes()>2048||!p.entries.add(new Entry(pos.asLong(),bank,proof.copy()))){
                            remove(k);return;
                        }
                        count++;
                    }
                }
            }
        }catch(RuntimeException bad){remove(k);}
    }
    private static final List<String> BANKS=List.of(BeltStamp.KEY,MachineStamp.KEY,HopperStamp.KEY,TankRecovery.KEY,BeltStamp.QUEUED);
    void arrive(String host,long key,Object fresh){
        var k=new Key(host,key);var p=passages.get(k);
        if(p==null)return;
        if(!p.left||fresh==p.original.get()||p.next!=null||p.entries.isEmpty()){remove(k);return;}
        p.next=new WeakReference<>(fresh);
    }
    boolean claim(String host,long block,Object fresh,String bank,CompoundTag proof){
        var k=new Key(host,new ChunkPos(BlockPos.of(block)).toLong());var p=passages.get(k);
        if(p==null||p.next==null||fresh==null||p.next.get()!=fresh
                ||!p.entries.remove(new Entry(block,bank,proof)))return false;
        count--;if(p.entries.isEmpty())remove(k);return true;
    }
}
