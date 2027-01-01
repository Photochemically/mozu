package dev.expedition.exchange;

import com.simibubi.create.content.logistics.box.PackageItem;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import static dev.expedition.exchange.TaskStock.*;

/** Only inspect a detached, bounded native package. No unpacking, recursion or remote logistics queries. */
final class TaskParcels {
    private TaskParcels(){}
    private static final Set<String> KEYS=Set.of("Slot","id","Count");
    static boolean plainManifest(CompoundTag data){
        if(!data.contains("Size",Tag.TAG_INT) || data.getInt("Size")!=SIZE || !(data.get("Items") instanceof ListTag rows)
                || rows.isEmpty() || rows.size()>SIZE || rows.getElementType()!=Tag.TAG_COMPOUND)return false;
        var slots=new BitSet(SIZE);
        for(int i=0;i<rows.size();i++){
            var stack=rows.getCompound(i);
            if(!KEYS.equals(stack.getAllKeys()) || !stack.contains("Slot",Tag.TAG_INT) || !stack.contains("id",Tag.TAG_STRING)
                    || !stack.contains("Count",Tag.TAG_BYTE) || stack.getString("id").isBlank() ||
                    stack.getByte("Count")<1 || stack.getByte("Count")>64)return false;
            int slot=stack.getInt("Slot");
            if(slot<0 || slot>=SIZE || slots.get(slot))return false;
            slots.set(slot);
        }
        return true;
    }
    static Part key(CompoundTag data){
        if(!data.contains("Fragment"))return null;
        var f=data.getCompound("Fragment");
        for(String k:List.of("OrderId","LinkIndex","Index"))if(!f.contains(k,Tag.TAG_INT))throw new IllegalArgumentException();
        return new Part(f.getInt("OrderId"),f.getInt("LinkIndex"),f.getInt("Index"));
    }
    private static Parcel parcel(int slot,ItemStack stack,Set<StationPlan.Job> jobs,ServerPlayer p,DepotTransfer.Goods goods){
        String address="";
        Part part=null;
        try{
            var data=stack.getTag();
            if(data!=null){
                part=key(data);
                address=PackageItem.getAddress(stack);
                for(var job:jobs)if(stack.getCount()==1 && job.address.equals(address) && plainManifest(data.getCompound("Items"))){
                    var contents=PackageItem.getContents(stack.copy());
                    if(contents.getSlots()!=SIZE)throw new IllegalArgumentException();
                    var items=new LinkedHashMap<String,Integer>();
                    var manifest=data.getCompound("Items").getList("Items",Tag.TAG_COMPOUND);
                    for(int i=0;i<manifest.size();i++){
                        var entry=manifest.getCompound(i);
                        var item=contents.getStackInSlot(entry.getInt("Slot"));
                        if(item.isEmpty() || PackageItem.isPackage(item))throw new IllegalArgumentException();
                        var cell=StationSurvey.material(p,item,goods);
                        if(cell==null || !entry.getString("id").equals(cell.id()) || entry.getByte("Count")!=cell.count())
                            throw new IllegalArgumentException();
                        items.merge(cell.id(),cell.count(),Integer::sum);
                    }
                    return new Parcel(slot,address,part,items);
                }
            }
        }catch(RuntimeException unreadable){
            // Keep any known fragment key so a malformed duplicate cannot validate its twin.
        }
        return new Parcel(slot,address,part,Map.of());
    }
    static TaskStock collect(ServerPlayer p,ChestMenu menu,StationPlan.Job job){
        return count(job,scan(p,menu,Set.of(job)));
    }
    static List<Parcel> scan(ServerPlayer p,ChestMenu menu,Set<StationPlan.Job> jobs){
        var found=new ArrayList<Parcel>();
        var goods=new DepotTransfer.Goods(List.of());
        for(int slot=0;slot<SLOTS*2;slot++){
            var cell=menu.getSlot(slot);
            if(!cell.mayPickup(p))continue;
            var stack=cell.getItem();
            if(!stack.isEmpty() && PackageItem.isPackage(stack))found.add(parcel(slot,stack,jobs,p,goods));
        }
        return found;
    }
}
