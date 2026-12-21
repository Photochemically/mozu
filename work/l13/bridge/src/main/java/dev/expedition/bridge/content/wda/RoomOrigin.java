package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import dev.expedition.bridge.content.wda.ExteriorLedger.Site;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.storage.LevelResource;
import java.util.*;

/** Only the feature knows which of the nearby chests actually belong to it. No chunk search or nearest-cage heuristic. */
public final class RoomOrigin {
    private RoomOrigin(){}
    static final String ROOT="minecraft:chests/simple_dungeon",PREFIX="room/minecraft:monster_room/";
    static final String MARK="expedition_bridge:monster_room_v1";
    public interface Scope {
        List<BlockPos> expedition$roomSites();
        void expedition$roomSites(List<BlockPos> sites);
    }
    record Stamp(BlockPos pos,long seed){}
    record Proof(BlockPos center,List<Stamp> boxes){
        Proof {
            boxes=List.copyOf(boxes);
            if(boxes.isEmpty() || boxes.size()>2 || boxes.stream().map(Stamp::pos).distinct().count()!=boxes.size()
                    || boxes.stream().anyMatch(b->!inside(center,b.pos)))throw new IllegalArgumentException("Invalid room membership");
        }
        String group(){return PREFIX+center.getX()+"/"+center.getZ()+"/"+center.getY();}
        CompoundTag save(){
            var tag=new CompoundTag();tag.putLong("Origin",center.asLong());
            tag.putLongArray("Positions",boxes.stream().mapToLong(b->b.pos.asLong()).toArray());
            tag.putLongArray("Seeds",boxes.stream().mapToLong(Stamp::seed).toArray());return tag;
        }
        boolean owns(Site site){
            return source(site) && boxes.stream().anyMatch(s->site.key().equals("b:"+s.pos.asLong()) && site.seed()==s.seed);
        }
    }
    static boolean inside(BlockPos origin,BlockPos p) {
        return !origin.equals(p) && origin.getY()==p.getY() && Math.abs((long)p.getX()-origin.getX())<=3
                && Math.abs((long)p.getZ()-origin.getZ())<=3;
    }
    static boolean source(Site s) {
        return ROOT.equals(s.table()) && "chest".equals(s.kind()) && "minecraft:overworld".equals(s.host());
    }
    static boolean member(String group,Site site) {
        if(!group.startsWith(PREFIX) || !source(site) || !site.key().startsWith("b:"))return false;
        var parts=group.split("/",-1);if(parts.length!=5)return false;
        var center=new BlockPos(Integer.parseInt(parts[2]),Integer.parseInt(parts[4]),Integer.parseInt(parts[3]));
        var pos=BlockPos.of(Long.parseLong(site.key().substring(2)));
        return center.equals(BlockPos.of(center.asLong())) && inside(center,pos) && site.key().equals("b:"+pos.asLong())
                && group.equals(PREFIX+center.getX()+"/"+center.getZ()+"/"+center.getY());
    }
    static Proof decode(CompoundTag mark){
        long[] p=mark.getLongArray("Positions"),s=mark.getLongArray("Seeds");
        if(!mark.contains("Origin",Tag.TAG_LONG) || p.length!=s.length || p.length>2)
            throw new IllegalArgumentException("怪物房来源记录不完整");
        var rows=new ArrayList<Stamp>();
        for(int i=0;i<p.length;i++)rows.add(new Stamp(BlockPos.of(p[i]),s[i]));
        return new Proof(BlockPos.of(mark.getLong("Origin")),rows);
    }
    static Proof read(RandomizableContainerBlockEntity box) {
        var data=box.saveWithoutMetadata().getCompound("ForgeData");
        if(!data.contains(MARK,Tag.TAG_COMPOUND))
            throw new IllegalArgumentException("没有原版怪物房生成凭据，旧箱请沿用逐箱登记");
        return decode(data.getCompound(MARK));
    }

    // Context is local to a single feature invocation, including when chunks are generated concurrently.
    public static void placed(FeaturePlaceContext<?> ctx,BlockPos pos){
        if(!(ctx.level() instanceof WorldGenRegion region) || region.getLevel().dimension()!=Level.OVERWORLD)return;
        var scope=(Scope)(Object)ctx;
        if(scope.expedition$roomSites()==null)scope.expedition$roomSites(new ArrayList<>(2));
        scope.expedition$roomSites().add(pos.immutable());
    }
    public static void finish(FeaturePlaceContext<?> ctx) {
        var scope=(Scope)(Object)ctx;
        var positions=scope.expedition$roomSites();
        if(positions==null)return;
        scope.expedition$roomSites(null);
        if(positions.size()>2 || !(ctx.level() instanceof WorldGenRegion region))return;
        try {DevelopmentWorldGate.require(region.getLevel().getServer().getWorldPath(LevelResource.ROOT));}
        catch(Exception noMarker){return;}
        if(!(region.getBlockEntity(ctx.origin()) instanceof SpawnerBlockEntity))return;
        var stamps=new ArrayList<Stamp>();var boxes=new ArrayList<ChestBlockEntity>();
        for(var p:positions){
            if(!inside(ctx.origin(),p) || !(region.getBlockEntity(p) instanceof ChestBlockEntity chest)
                    || !chest.getBlockPos().equals(p) || boxes.contains(chest) || !"chest".equals(ExteriorFill.kind(chest)))return;
            var saved=chest.saveWithoutMetadata();
            if(!ROOT.equals(saved.getString("LootTable")) || saved.getCompound("ForgeData").contains(MARK))return;
            stamps.add(new Stamp(p,saved.getLong("LootTableSeed")));boxes.add(chest);
        }
        var proof=new Proof(ctx.origin(),stamps);
        for(var box:boxes)box.getPersistentData().put(MARK,proof.save());
    }
}
