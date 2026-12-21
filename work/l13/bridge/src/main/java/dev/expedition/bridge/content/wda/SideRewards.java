package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import net.minecraft.nbt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded evidence, never a second charge against an enrolled building. Positions
 * and nonces allow brush completion after a save, but stay out of exports. */
final class SideRewards {
    enum Stage { GENERATED, SELECTED, SPAWNED, REJECTED }
    record Line(String item,int count,int unit36,boolean dynamic) {
        Line {
            require(item.length()<=160 && item.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"));
            require(count>0 && count<=65536 && unit36>=0 && unit36<=1000000 && (!dynamic || unit36>0));
        }
    }
    record Sample(String root,Stage stage,List<Line> items,int parent,long pos,UUID nonce) {}
    static final int EVENTS=256,STACKS=64,TOTAL=2048;
    final String host;
    SideRewards(String host){this.host=host;}
    final RewardReceipts receipts=new RewardReceipts(this);
    private final List<Sample> rows=new ArrayList<>();
    private final BitSet completed=new BitSet();
    private int size,skipped;
    private static final class Tables {
        static final JsonObject DATA=load();
        static JsonObject load(){
            try(var in=Objects.requireNonNull(SideRewards.class.getResourceAsStream("/b4/side-rewards-v1.json"))){
                var data=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
                require(data.get("version").getAsInt()==1);
                return data.getAsJsonObject("tables");
            }catch(IOException e){throw new UncheckedIOException(e);}
        }
    }
    private static void require(boolean ok){if(!ok)throw new IllegalArgumentException("Invalid side reward evidence");}
    static boolean accepts(BuildingDiscovery d,String root,boolean brush){
        var t=Tables.DATA.getAsJsonObject(root);
        if(t==null || brush!=t.get("kind").getAsString().equals("brush"))return false;
        var src=BuildingDiscovery.NativeSource.of(brush?"minecraft:brushable_block":"minecraft:dispenser",root);
        return src!=null?src.accepts(d.host,d.filter):d.filter.equals("all");
    }
    static int base(String root,String item){
        var t=Tables.DATA.getAsJsonObject(root);if(t==null || !t.has("entries"))return 0;
        var e=t.getAsJsonObject("entries").getAsJsonObject(item);
        return e==null || e.get("unit36").isJsonNull()?0:e.get("unit36").getAsInt();
    }
    Sample sample(int index){
        require(index>0 && index<=rows.size());
        return rows.get(index-1);
    }
    static String kind(String root){return Tables.DATA.getAsJsonObject(root).get("kind").getAsString();}
    boolean empty(){return rows.isEmpty() && skipped==0;}
    void skip(){if(skipped<Integer.MAX_VALUE)skipped++;}
    boolean full(){return rows.size()>=EVENTS || size>=TOTAL;}
    int append(BuildingDiscovery d,Sample s){
        require(accepts(d,s.root,s.stage!=Stage.GENERATED) && s.items.size()<=STACKS);
        require(s.stage==Stage.GENERATED || s.items.size()==1);
        require((s.nonce!=null)==(s.stage==Stage.SELECTED) && (s.nonce!=null || s.pos==0));
        if(s.stage==Stage.SPAWNED || s.stage==Stage.REJECTED){
            require(s.parent>0 && s.parent<=rows.size() && !completed.get(s.parent));
            var selected=rows.get(s.parent-1);
            require(selected.stage==Stage.SELECTED && selected.root.equals(s.root));
        }else require(s.parent==0);
        for(var line:s.items){
            int base=base(s.root,line.item);
            require(line.dynamic?line.unit36>base:line.unit36==base);
        }
        if(full() || size+s.items.size()>TOTAL){skip();return 0;}
        rows.add(new Sample(s.root,s.stage,List.copyOf(s.items),s.parent,s.pos,s.nonce));
        size+=s.items.size();
        if(s.parent!=0)completed.set(s.parent);
        return rows.size();
    }
    Sample selected(int index,long position,UUID nonce){
        if(index<=0 || index>rows.size() || completed.get(index))return null;
        var row=rows.get(index-1);
        return row.stage==Stage.SELECTED && row.pos==position && row.nonce.equals(nonce)?row:null;
    }
    CompoundTag save(){
        var out=new CompoundTag();var samples=new ListTag();
        for(var s:rows){
            var n=new CompoundTag();n.putString("Root",s.root);n.putString("Stage",s.stage.name());
            if(s.parent!=0)n.putInt("Parent",s.parent);
            if(s.nonce!=null){n.putLong("Pos",s.pos);n.putUUID("Nonce",s.nonce);}
            var lines=new ListTag();
            for(var l:s.items){
                var tag=new CompoundTag();tag.putString("Item",l.item);tag.putInt("Count",l.count);
                tag.putInt("Price",l.unit36);tag.putBoolean("Dynamic",l.dynamic);lines.add(tag);
            }
            n.put("Items",lines);samples.add(n);
        }
        if(!receipts.empty())out.put("Receipts",receipts.save());
        out.put("Samples",samples);out.putInt("Skipped",skipped);return out;
    }
    void restore(BuildingDiscovery d,CompoundTag n){
        var samples=n.getList("Samples",Tag.TAG_COMPOUND);
        require(empty() && samples.size()<=EVENTS);
        skipped=n.getInt("Skipped");require(skipped>=0);
        var seen=new HashSet<UUID>();
        for(var raw:samples){
            var tag=(CompoundTag)raw;var lines=new ArrayList<Line>();
            var list=tag.getList("Items",Tag.TAG_COMPOUND);require(list.size()<=STACKS);
            for(var l:list){
                var e=(CompoundTag)l;
                lines.add(new Line(e.getString("Item"),e.getInt("Count"),e.getInt("Price"),e.getBoolean("Dynamic")));
            }
            UUID nonce=tag.hasUUID("Nonce")?tag.getUUID("Nonce"):null;
            require(nonce==null || seen.add(nonce));
            require(append(d,new Sample(tag.getString("Root"),Stage.valueOf(tag.getString("Stage")),lines,
                    tag.getInt("Parent"),tag.getLong("Pos"),nonce))!=0);
        }
        if(n.contains("Receipts"))receipts.restore(n.getList("Receipts",Tag.TAG_COMPOUND));
        require(!empty() && save().equals(n));
    }
    JsonObject report(){
        var out=new JsonObject();var samples=new JsonArray();
        for(var s:rows){
            var n=new JsonObject();var lines=new JsonArray();long known=0,unknown=0;
            n.addProperty("root",s.root);n.addProperty("stage",s.stage.name());
            if(s.parent!=0)n.addProperty("parent",s.parent);
            for(var l:s.items){
                var e=new JsonObject();e.addProperty("item",l.item);e.addProperty("count",l.count);
                if(l.unit36==0)unknown+=l.count;
                else{
                    e.addProperty("unit36",l.unit36);known+=(long)l.count*l.unit36;
                    if(l.dynamic)e.addProperty("dynamic",true);
                }
                lines.add(e);
            }
            n.add("items",lines);n.addProperty("known36",known);n.addProperty("unknown",unknown);samples.add(n);
        }
        if(!receipts.empty())out.add("receipts",receipts.report());
        out.add("samples",samples);out.addProperty("skipped",skipped);return out;
    }
}
