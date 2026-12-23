package dev.expedition.bridge.content.wda;

import net.minecraft.nbt.*;
import dev.expedition.bridge.domain.DarkSite;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** Fixed stock only. Reject substitution even when the number of occupied slots is unchanged. */
final class TowerBarrels {
    private TowerBarrels(){}
    private record Location(String tower,int x,int y,int z){}
    private record Entry(int slots,int items,int estimate36,String fingerprint){}
    private static final Map<Location,Entry> STOCK=load();

    private static boolean special(String id){
        return switch(id){
            case "born_in_chaos_v1:shattered_skull","born_in_chaos_v1:pieceofdarkmetal" -> true;
            case "minecraft:cobweb","minecraft:rotten_flesh","minecraft:bone" -> false;
            default -> throw new IllegalArgumentException("Unexpected dark tower item "+id);
        };
    }
    static Set<Integer> retained(CompoundTag nbt,int tier){
        var items=nbt.getList("Items",Tag.TAG_COMPOUND);
        var order=new ArrayList<Integer>();
        for(boolean rare:new boolean[]{true,false}){
            if(rare&&tier<3)continue;
            var pass=new TreeSet<Integer>();
            for(var raw:items){
                var item=(CompoundTag)raw;
                if(special(item.getString("id"))==rare)pass.add(item.getInt("Slot"));
            }
            order.addAll(pass);
        }
        return Set.copyOf(order.subList(0,Math.min(order.size(),DarkSite.slots(tier))));
    }
    private static void trim(ServerLevel level,net.minecraft.core.BlockPos pos,CompoundTag tag,Set<Integer> kept){
        var be=level.getBlockEntity(pos);
        if(!(be instanceof Container box)||be.isRemoved())throw new IllegalStateException("Missing tower stock");
        for(var raw:tag.getList("Items",Tag.TAG_COMPOUND)){
            var line=(CompoundTag)raw;
            int slot=line.getInt("Slot");
            if(kept.contains(slot))continue;
            if(slot<0||slot>=box.getContainerSize()||!ItemStack.matches(ItemStack.of(line),box.getItem(slot)))
                throw new IllegalStateException("Changed tower slot");
            box.setItem(slot,ItemStack.EMPTY);
            be.setChanged();
            if(!box.getItem(slot).isEmpty())throw new IllegalStateException("Tower stock retained");
        }
    }
    static void verifyBrewer(CompoundTag tag){
        var list=tag.getList("Items",Tag.TAG_COMPOUND);
        var expected=Map.of(0,"minecraft:strong_harming",1,"born_in_chaos_v1:potion_of_magical_depletion");
        var seen=new HashSet<Integer>();
        for(var raw:list){
            var item=(CompoundTag)raw;
            int slot=item.getInt("Slot");
            if(!item.contains("Slot",Tag.TAG_BYTE)||!seen.add(slot)||item.getInt("Count")!=1
                    ||!"minecraft:potion".equals(item.getString("id"))
                    ||!item.getCompound("tag").getString("Potion").equals(expected.get(slot)))
                throw new IllegalStateException("Unexpected tower potion");
        }
        if(!seen.equals(expected.keySet())||!"minecraft:brewing_stand".equals(tag.getString("id")))
            throw new IllegalStateException("Missing tower potion");
    }
    // Only called once after the original route (and all barrel digests) pass. No first-open hooks.
    static void settleDark(ServerLevel level,DarkTowerLayout tower,int tier){
        int retained=0,special=0;
        for(var loc:STOCK.keySet())if(loc.tower.equals("dark_tower")){
            var pos=tower.block(loc.x,loc.y,loc.z);
            if(!level.hasChunkAt(pos)||level.getBlockEntity(pos)==null)throw new IllegalStateException("Missing dark tower barrel");
            var tag=level.getBlockEntity(pos).saveWithId();
            verify(tower,loc.x,loc.y,loc.z,tag);
            var keep=retained(tag,tier);
            for(var raw:tag.getList("Items",Tag.TAG_COMPOUND)){
                var line=(CompoundTag)raw;
                if(keep.contains(line.getInt("Slot"))&&special(line.getString("id")))special++;
            }
            trim(level,pos,tag,keep);
            retained+=keep.size();
        }
        if(retained!=DarkSite.retained(tier)||special!=(tier<3?0:4))throw new IllegalStateException("Dark tower stock mismatch");
        var pos=tower.block(4,23,12);
        if(!level.hasChunkAt(pos)||level.getBlockEntity(pos)==null)throw new IllegalStateException("Missing brewer");
        var tag=level.getBlockEntity(pos).saveWithId();
        verifyBrewer(tag);
        if(tier<3)trim(level,pos,tag,Set.of());
    }

    private static Map<Location,Entry> load(){
        var rows=new HashMap<Location,Entry>();
        try(var in=new BufferedReader(new InputStreamReader(Objects.requireNonNull(
                TowerBarrels.class.getResourceAsStream("/b4/tower-barrels-v1.tsv")),StandardCharsets.UTF_8))){
            for(String line;(line=in.readLine())!=null;){
                var parts=line.split("\t",-1);
                if(parts.length!=8)throw new IOException("Invalid tower stock");
                var location=new Location(parts[0],Integer.parseInt(parts[1]),Integer.parseInt(parts[2]),Integer.parseInt(parts[3]));
                var row=new Entry(Integer.parseInt(parts[4]),Integer.parseInt(parts[5]),Integer.parseInt(parts[6]),parts[7]);
                if(row.slots<1 || row.slots>27 || row.items<row.slots || row.estimate36<1
                        || !row.fingerprint.matches("[0-9a-f]{64}") || rows.putIfAbsent(location,row)!=null)
                    throw new IOException("Invalid tower barrel at "+location);
            }
            if(rows.size()!=21)throw new IOException("Incomplete tower stock");
        }catch(IOException ex){throw new UncheckedIOException(ex);}
        return Map.copyOf(rows);
    }

    static int verify(BicLayout layout,int x,int y,int z,CompoundTag nbt){
        var location=new Location(layout instanceof LookoutLayout?"lookout_tower":"dark_tower",x,y,z);
        var row=STOCK.get(location);
        var list=nbt.getList("Items",Tag.TAG_COMPOUND);
        var slots=new TreeMap<Integer,String>();
        int total=0;
        for(Tag raw:list){
            var item=(CompoundTag)raw;
            int slot=item.getInt("Slot"),qty=item.getInt("Count");
            if(!item.contains("Slot",Tag.TAG_BYTE) || !item.contains("Count",Tag.TAG_BYTE)
                    || slot<0 || slot>=27 || qty<1 || qty>64
                    || slots.putIfAbsent(slot,slot+":"+item.getString("id")+"*"+qty)!=null)
                throw new IllegalStateException("Malformed tower barrel slot at "+location);
            total+=qty;
        }
        try{
            byte[] text=String.join(",",slots.values()).getBytes(StandardCharsets.UTF_8);
            var digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text));
            if(row==null || row.slots!=slots.size() || row.items!=total || !row.fingerprint.equals(digest))
                throw new IllegalStateException("Changed tower barrel at "+location);
            return row.estimate36;
        }catch(NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
    }
}
