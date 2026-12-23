package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.ExteriorStructure;
import dev.expedition.bridge.domain.FoundryBudget;
import dev.expedition.bridge.content.wda.BuildingDiscovery.Stamp;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import java.util.*;

/**
 * A second witness to promotion. A serialized nonce alone never enrolls a site.
 * Unsigned proofs are valid only within one continuous observation and disappear
 * on load. Signed nonces are matched against the ordinary per-dimension ledger.
 */
final class DetachedSites {
    static final String MARK="expedition_bridge:exterior_unloaded_v1";
    record Seal(Stamp stamp,String owner,UUID token){}
    private record Pending(List<Seal> sites,Map<String,List<BoundingBox>> homes,FoundryBudget.Stock stock){}
    FoundryBudget.Stock foundry(long key){
        var proof=sealed.get(key);
        return proof==null?null:proof.stock;
    }
    private final Map<Long,Pending> saving=new HashMap<>(),sealed=new HashMap<>();
    private int pieces;

    static String group(String id,long key){
        return "vanilla/"+id+"/"+ChunkPos.getX(key)+"/"+ChunkPos.getZ(key);
    }
    boolean awaiting(long key){return saving.containsKey(key);}
    void clear(){saving.clear();sealed.clear();pieces=0;}
    void invalidate(long key){
        remove(saving.remove(key));remove(sealed.remove(key));
    }
    private void remove(Pending proof){
        if(proof!=null)for(var boxes:proof.homes.values())pieces-=boxes.size();
    }
    List<BoundingBox> home(long key,String id){
        var proof=sealed.get(key);
        return proof==null?null:proof.homes.get(group(id,key));
    }
    boolean contains(Stamp s){return find(s,null)!=null;}
    UUID find(Stamp s,String owner){
        var proof=sealed.get(s.chunk());
        if(proof!=null)for(var seal:proof.sites)
            if(seal.stamp.equals(s) && (owner==null || owner.equals(seal.owner)))return seal.token;
        return null;
    }
    static boolean matches(Stamp s,String kind,CompoundTag n){
        var data=n.getCompound("ForgeData");
        return !n.contains("Items") && !data.contains(ExteriorLedger.MARK) && !data.contains(GemLedger.MARK)
                && !TechClaim.marked(data) && (!n.contains("LootTableSeed") || n.contains("LootTableSeed",Tag.TAG_LONG))
                && s.site().kind().equals(kind) && s.site().table().equals(n.getString("LootTable"))
                && s.site().seed()==n.getLong("LootTableSeed");
    }
    private static String owner(LevelChunk chunk,ServerLevel level,Stamp s){
        if(s.family().equals("city"))return "city";
        var risk=ExteriorStructure.vanilla(s.site().table());
        if(risk==null)return null;
        String owner=null;
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for(var e:chunk.getAllReferences().entrySet()){
            String id=Objects.toString(registry.getKey(e.getKey()),"");
            if(!ExteriorStructure.matches(risk,id))continue;
            for(long home:e.getValue()){
                if(owner!=null)return null; // even an ambiguous adjacent piece needs a live recheck
                owner=group(id,home);
            }
        }
        return owner;
    }
    void unload(LevelChunk chunk,ServerLevel level,BuildingDiscovery d,List<Stamp> targets){
        long key=chunk.getPos().toLong();
        invalidate(key);
        var homes=new HashMap<String,List<BoundingBox>>();
        FoundryBudget.Stock stock=null;
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        int used=0;
        for(var e:chunk.getAllStarts().entrySet()){
            var start=e.getValue();String id=Objects.toString(registry.getKey(e.getKey()),"");
            if(!ExteriorStructure.observedStart(d.filter,id) || !start.isValid() || !start.getChunkPos().equals(chunk.getPos())
                    || start.getStructure()!=e.getKey() || start.getPieces().size()>16384-pieces-used)continue;
            var boxes=start.getPieces().stream().map(p->p.getBoundingBox())
                    .map(p->new BoundingBox(p.minX(),p.minY(),p.minZ(),p.maxX(),p.maxY(),p.maxZ())).toList();
            if(FoundryBudget.START.equals(id)){
                stock=FoundryStock.inspect(level,start);
                if(stock==null)continue;
            }
            homes.put(group(id,key),boxes);used+=boxes.size();
        }
        var sites=new ArrayList<Seal>();
        var blocks=chunk.getBlockEntities();
        if(!targets.isEmpty() && blocks.size()<=2048 && chunk.getBlockEntitiesPos().size()==blocks.size()){
            var live=new ArrayList<Stamp>();
            for(var b:blocks.values())if(b instanceof RandomizableContainerBlockEntity box && !box.isRemoved())
                NaturalBuildings.block(live,d.host,b.getBlockPos(),ExteriorFill.kind(box),box.saveWithoutMetadata());
            var families=new HashSet<String>();
            for(var s:targets){
                if(families.add(s.family()))d.checkChunk(chunk.getPos().x,chunk.getPos().z,s.family(),live);
                var pos=BlockPos.of(s.position());
                if(!(blocks.get(pos) instanceof RandomizableContainerBlockEntity box) || box.isRemoved()
                        || !box.getBlockPos().equals(pos) || !matches(s,ExteriorFill.kind(box),box.saveWithoutMetadata()))continue;
                var owner=owner(chunk,level,s);
                if(owner!=null)sites.add(new Seal(s,owner,UUID.randomUUID()));
            }
        }
        if(sites.isEmpty() && homes.isEmpty())return;
        begin(key,sites,homes,stock);
        chunk.setUnsaved(true);
    }
    void begin(long key,List<Seal> sites,Map<String,List<BoundingBox>> homes){
        begin(key,sites,homes,null);
    }
    private void begin(long key,List<Seal> sites,Map<String,List<BoundingBox>> homes,FoundryBudget.Stock stock){
        invalidate(key);
        saving.put(key,new Pending(List.copyOf(sites),Map.copyOf(homes),stock));
        for(var boxes:homes.values())pieces+=boxes.size();
    }
    // LOWEST save event. Only amend the chunk being serialized; never request a chunk.
    void serialized(long key,CompoundTag root){
        var pending=saving.remove(key);
        if(pending==null){invalidate(key);return;}
        remove(pending);
        if(!root.contains("xPos",Tag.TAG_INT) || !root.contains("zPos",Tag.TAG_INT)
                || ChunkPos.asLong(root.getInt("xPos"),root.getInt("zPos"))!=key)return;
        var rows=root.getList("block_entities",Tag.TAG_COMPOUND);
        if(rows.size()>2048)return;
        var boxes=new HashMap<Long,CompoundTag>();
        for(var tag:rows){
            var n=(CompoundTag)tag;
            if(!n.contains("x",3) || !n.contains("y",3) || !n.contains("z",3))return;
            var p=new BlockPos(n.getInt("x"),n.getInt("y"),n.getInt("z"));
            if(new ChunkPos(p).toLong()!=key || boxes.put(p.asLong(),n)!=null)return;
        }
        if(!pending.sites.isEmpty()){
            var families=new HashSet<String>();
            var expected=new HashSet<Stamp>();
            for(var seal:pending.sites){
                if(!expected.add(seal.stamp))return;
                families.add(seal.stamp.family());
            }
            var actual=new ArrayList<Stamp>();
            for(var e:boxes.entrySet()){
                var n=e.getValue();
                NaturalBuildings.block(actual,pending.sites.get(0).stamp.site().host(),BlockPos.of(e.getKey()),
                        NaturalBuildings.packedKind(n.getString("id")),n);
            }
            for(var s:actual)if(families.contains(s.family()) && !expected.remove(s))return;
            if(!expected.isEmpty())return;
        }
        for(var seal:pending.sites){
            var s=seal.stamp;var n=boxes.get(s.position());
            if(n==null || n.getBoolean("keepPacked") || s.chunk()!=key
                    || !matches(s,NaturalBuildings.packedKind(n.getString("id")),n)
                    || n.contains("ForgeData") && !n.contains("ForgeData",Tag.TAG_COMPOUND))return;
        }
        for(var seal:pending.sites){
            var n=boxes.get(seal.stamp.position());var data=n.getCompound("ForgeData");
            data.putUUID(MARK,seal.token);n.put("ForgeData",data);
        }
        sealed.put(key,pending);
        for(var boxesAtHome:pending.homes.values())pieces+=boxesAtHome.size();
    }
}
