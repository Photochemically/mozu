package dev.expedition.bridge.content.wda;

import net.minecraft.nbt.*;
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
