package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.ExteriorStructure;
import dev.expedition.bridge.domain.ExteriorStructure.Risk;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.*;
import net.minecraft.world.Container;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.AABB;
import java.util.*;
import static dev.expedition.bridge.content.wda.ExteriorFill.*;

/** Explicit all-or-none pilot, never a background world scan. Require a loaded footprint and one proven source. */
public final class BuildingScan {
    private record Found(Container box,Site site,BlockPos pos) {}
    private record Selected(Found found,Member member) {}
    private record Anchor(String key,StructureStart start) {}
    private final ServerLevel level;
    private final String host;
    private final List<Selected> chosen=new ArrayList<>();
    private int checked;
    private String group;
    private BuildingScan(ServerLevel level){this.level=level;host=level.dimension().location().toString();}

    private LevelChunk loaded(int x,int z) {
        var c=level.getChunkSource().getChunkNow(x,z);
        if(c==null)throw new IllegalStateException("覆盖区或起始区块未加载，整组未写入。缺少区块 "+x+","+z);
        return c;
    }
    private Found readBox(Container box) {
        String table;long seed;BlockPos pos;
        if(box instanceof MinecartChest cart) {
            pos=cart.blockPosition();table=Objects.toString(cart.getLootTable(),"");seed=cart.getLootTableSeed();
        } else {
            var block=(RandomizableContainerBlockEntity)box;
            var n=block.saveWithoutMetadata();
            if(n.getCompound("ForgeData").contains(GemLedger.MARK))return null;
            pos=block.getBlockPos();table=n.getString("LootTable");seed=n.getLong("LootTableSeed");
        }
        var site=new Site(host,key(box),kind(box),table,seed);
        return site.rule()==null?null:new Found(box,site,pos);
    }
    private Found anchor(BlockPos pos) {
        var block=loaded(pos.getX()>>4,pos.getZ()>>4).getBlockEntities().get(pos);
        Found found=null;
        if(block instanceof RandomizableContainerBlockEntity box && !box.isRemoved() && !kind(box).equals("unsupported"))
            found=readBox(box);
        for(var cart:level.getEntitiesOfClass(MinecartChest.class,new AABB(pos),c->c.isAlive() && c.blockPosition().equals(pos))) {
            var item=readBox(cart);
            if(item==null)continue;
            if(found!=null)throw new IllegalStateException("同格多个待开来源，拒绝猜测");
            found=item;
        }
        if(found==null)throw new IllegalArgumentException("请对准已加载、尚未使用且处于试验范围的真实箱位或运输矿车");
        return found;
    }
    private Anchor start(BlockPos p,Risk risk) {
        var refs=loaded(p.getX()>>4,p.getZ()>>4).getAllReferences();
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Anchor unique=null;
        for(var link:refs.entrySet()) {
            String id=Objects.toString(registry.getKey(link.getKey()),"");
            if(!ExteriorStructure.matches(risk,id))continue;
            for(long coord:link.getValue()) {
                var home=new net.minecraft.world.level.ChunkPos(coord);
                var s=loaded(home.x,home.z).getStartForStructure(link.getKey());
                if(s==null || !s.isValid() || !home.equals(s.getChunkPos()) || s.getStructure()!=link.getKey()
                        || s.getPieces().stream().noneMatch(part->part.getBoundingBox().isInside(p)))continue;
                if(unique!=null)throw new IllegalStateException("同类结构重叠，无法唯一确定箱位归属");
                unique=new Anchor("vanilla/"+id+"/"+home.x+"/"+home.z,s);
            }
        }
        return unique;
    }
    private List<Found> candidates(int x,int z,boolean carts) {
        var chunk=loaded(x,z);
        List<Found> rows=new ArrayList<>();
        if(carts) {
            if(!level.areEntitiesLoaded(chunk.getPos().toLong()))
                throw new IllegalStateException("矿车实体尚未加载完整，拒绝按部分车厢分配额度");
            var area=new AABB(x*16,level.getMinBuildHeight(),z*16,x*16+16,level.getMaxBuildHeight(),z*16+16);
            for(var cart:level.getEntitiesOfClass(MinecartChest.class,area,c->c.isAlive()
                    && (c.blockPosition().getX()>>4)==x && (c.blockPosition().getZ()>>4)==z)) {
                if(++checked>8192)throw new IllegalStateException("运输矿车过多，拒绝不完整扫描");
                var f=readBox(cart);if(f!=null)rows.add(f);
            }
        } else {
            var blocks=chunk.getBlockEntities();
            if(chunk.getBlockEntitiesPos().size()!=blocks.size())throw new IllegalStateException("存在尚未展开的方块实体，稍后再试");
            if((checked+=blocks.size())>8192)throw new IllegalStateException("方块实体过多，拒绝不完整扫描");
            for(var b:blocks.values())if(b instanceof RandomizableContainerBlockEntity box && !box.isRemoved()
                    && !kind(box).equals("unsupported")) {
                var f=readBox(box);if(f!=null)rows.add(f);
            }
        }
        return rows;
    }
    private void room(Found origin,boolean cancel) {
        if(!RoomOrigin.source(origin.site))throw new IllegalArgumentException("仅允许主世界原版怪物房箱");
        var proof=RoomOrigin.read((RandomizableContainerBlockEntity)origin.box);
        group=proof.group();
        var p=proof.center();
        if(!cancel && !(loaded(p.getX()>>4,p.getZ()>>4).getBlockEntities().get(p)
                instanceof net.minecraft.world.level.block.entity.SpawnerBlockEntity))
            throw new IllegalStateException("中心刷怪笼无法核对，请使用逐箱试验");
        for(var stamp:proof.boxes()){
            var pos=stamp.pos();
            var entity=loaded(pos.getX()>>4,pos.getZ()>>4).getBlockEntities().get(pos);
            if(!(entity instanceof RandomizableContainerBlockEntity box) || box.isRemoved() || !box.getBlockPos().equals(pos)
                    || !RoomOrigin.read(box).equals(proof))throw new IllegalStateException("怪物房成员缺失或被移动");
            var f=readBox(box);
            if(f==null || !proof.owns(f.site))throw new IllegalStateException("怪物房已部分使用或箱表变化");
            chosen.add(new Selected(f,new Member(f.site,0)));
        }
    }
    private void vanilla(Found origin,Risk risk) {
        var anchor=start(origin.pos,risk);
        if(anchor==null)throw new IllegalStateException("未找到真实结构拼片，保留逐箱方式");
        group=anchor.key;
        var bounds=anchor.start.getBoundingBox();
        int x0=bounds.minX()>>4,x1=bounds.maxX()>>4,z0=bounds.minZ()>>4,z1=bounds.maxZ()>>4;
        if((long)(x1-x0+1)*(z1-z0+1)>256)throw new IllegalStateException("结构范围超过本轮 256 区块上限");
        for(int x=x0;x<=x1;x++)for(int z=z0;z<=z1;z++) {
            for(var f:candidates(x,z,origin.box instanceof MinecartChest)) {
                var rr=ExteriorStructure.vanilla(f.site.table());
                if(rr==null || !rr.family().equals(risk.family()) || !bounds.isInside(f.pos))continue;
                var candidate=start(f.pos,rr);
                if(candidate!=null && candidate.key.equals(group))chosen.add(new Selected(f,new Member(f.site,0)));
            }
        }
    }
    private void city(Found origin,boolean rail) throws ReflectiveOperationException {
        var a=CityFootprint.read(level,origin.pos.getX()>>4,origin.pos.getZ()>>4,rail);
        var fp=a.footprint();int layer=a.floor(origin.pos.getY());
        group=(rail?"rail/":"city/")+fp.id().replace("%","%25").replace("/","%2F")+"/"+fp.x()+"/"+fp.z()+(rail?"/"+layer:"");
        for(int x=fp.x();x<fp.x()+fp.width();x++)for(int z=fp.z();z<fp.z()+fp.depth();z++) {
            loaded(x,z);
            var info=CityFootprint.read(level,x,z,rail);
            if(!fp.equals(info.footprint()))throw new IllegalStateException("跨区块楼体资料不一致，未登记");
            for(var f:candidates(x,z,false)) {
                if(!f.site.rule().profile().equals(rail?"rail":"city"))continue;
                int floor=info.floor(f.pos.getY());
                if(rail?floor==layer:info.accepts(f.pos.getY()))chosen.add(new Selected(f,new Member(f.site,floor)));
            }
        }
    }
    private String run(String op,BlockPos pos) throws ReflectiveOperationException {
        if(op.equals("cancel")){
            var result=Cargo.cancelCarts(level,pos);
            if(result!=null)return result;
        }
        var origin=anchor(pos);
        var risk=ExteriorStructure.vanilla(origin.site.table());
        if(RoomOrigin.ROOT.equals(origin.site.table()))room(origin,op.equals("cancel"));
        else if(risk!=null)vanilla(origin,risk);
        else if(ExteriorStructure.city(origin.site.table(),0)!=null)city(origin,origin.site.rule().profile().equals("rail"));
        else throw new IllegalArgumentException("此来源无可靠建筑标识，请使用逐箱试验");
        if(chosen.stream().noneMatch(s->s.found.box==origin.box))throw new IllegalStateException("目标不在已核验的建筑范围内");
        chosen.sort(Comparator.comparing(s->s.member.site().key()));
        var members=chosen.stream().map(Selected::member).toList();
        var grades=members.stream().map(m->m.risk(group)).toList();
        var limits=ExteriorStructure.limits(grades);
        var ledger=read(level);
        var existing=ledger==null?null:ledger.pools.get(group);
        boolean cancel=op.equals("cancel");
        if(cancel && (existing==null || existing.entries.size()!=chosen.size()))throw new IllegalStateException("缺少完整待开登记");
        int conflicts=0;
        for(var row:chosen) {
            var f=row.found;
            var e=ledger==null?null:ledger.get(f.site.key());
            if(cancel) {
                if(e==null || e.pool!=existing || !e.ready(f.site,ticket(f.box)))throw new IllegalStateException("票据已变化，不能整组撤销");
            } else if(e!=null || hasMark(f.box))conflicts++;
        }
        String summary=group+" 待开 "+members.size()+"，档位 "+grades.stream().map(Risk::grade).distinct().sorted().toList()
                +"，预算 "+limits.cap36()+"/36，内含神化 "+limits.dynamic36()+"/36，冲突 "+conflicts;
        if(op.equals("preview"))return summary+(existing==null?"":"，已有整组登记");
        if(cancel) {
            ledger.withdraw(existing);for(var row:chosen)mark(row.found.box,level,null);
            return "已撤销 "+summary;
        }
        if(conflicts!=0 || existing!=null)throw new IllegalStateException("与已有登记冲突，未签发");
        if(ledger==null)ledger=createLedger(level);
        var pool=ledger.enroll(group,members,Mode.valueOf(op.toUpperCase(Locale.ROOT)));
        try {
            for(var row:chosen)mark(row.found.box,level,ledger.get(row.found.site.key()).ticket);
        } catch(RuntimeException error) {
            ledger.withdraw(pool);
            for(var row:chosen)data(row.found.box).remove(ExteriorLedger.MARK);
            throw error;
        }
        return op+" "+summary;
    }
    public static String manage(ServerPlayer player,ServerLevel level,String op,BlockPos pos) throws ReflectiveOperationException {
        LootProbe.nearby(player,level,pos);
        if(level.dimension()!=Level.OVERWORLD && level.dimension()!=Level.NETHER && level.dimension()!=Level.END)
            throw new IllegalArgumentException("只允许原版三维度");
        return new BuildingScan(level).run(op,pos);
    }
}
