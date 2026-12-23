package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.ExteriorStructure;
import dev.expedition.bridge.domain.FoundryBudget;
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
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import java.util.*;
import dev.expedition.bridge.content.wda.BuildingDiscovery.*;
import static dev.expedition.bridge.content.wda.BuildingDiscovery.Reason.*;
import static dev.expedition.bridge.content.wda.ExteriorFill.*;

/** Shared by the manual command and bounded new-chunk pilot. Neither path requests missing chunks. */
public final class BuildingScan {
    private record Found(Container box,Site site,BlockPos pos) {
        Stamp stamp(){return new Stamp(site,pos.asLong());}
    }
    private BuildingDiscovery discovery;
    private String family;
    private record Selected(Found found,Member member) {}
    private record Anchor(String key,List<BoundingBox> pieces) {}
    private final Map<String,UUID> remote=new HashMap<>();
    private final ServerLevel level;
    private final String host;
    private final List<Selected> chosen=new ArrayList<>();
    private int checked;
    private String group;
    private FoundryBudget.Stock stock;
    private BuildingScan(ServerLevel level){this.level=level;host=level.dimension().location().toString();}

    private LevelChunk loaded(int x,int z) {
        var c=level.getChunkSource().getChunkNow(x,z);
        if(c==null)throw new Reject(Delay.UNLOADED,"覆盖区或起始区块未加载，整组未写入。缺少区块 "+x+","+z);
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
                var c=level.getChunkSource().getChunkNow(home.x,home.z);
                boolean needStock=group==null&&FoundryBudget.START.equals(id);
                net.minecraft.world.level.levelgen.structure.StructureStart loadedStart=null;
                List<BoundingBox> boxes;
                if(c==null){
                    boxes=discovery==null?null:discovery.detached.home(coord,id);
                    if(boxes==null)throw new Reject(Delay.UNLOADED,"起点未加载且缺少本轮卸载记录");
                }else{
                    var s=c.getStartForStructure(link.getKey());
                    if(s==null || !s.isValid() || !home.equals(s.getChunkPos()) || s.getStructure()!=link.getKey())continue;
                    boxes=s.getPieces().stream().map(part->part.getBoundingBox()).toList();
                    loadedStart=s;
                }
                if(boxes.stream().noneMatch(part->part.isInside(p)))continue;
                if(unique!=null)throw new IllegalStateException("同类结构重叠，无法唯一确定箱位归属");
                unique=new Anchor(DetachedSites.group(id,coord),boxes);
                if(needStock){
                    stock=loadedStart==null?discovery.detached.foundry(coord):FoundryStock.inspect(level,loadedStart);
                    if(stock==null)throw new Reject(CONFLICT,"铸造厂拼片或处理器未核实，未登记");
                }
            }
        }
        return unique;
    }
    private List<Found> candidates(int x,int z,boolean carts) {
        var chunk=loaded(x,z);
        List<Found> rows=new ArrayList<>();
        if(carts) {
            if(!level.areEntitiesLoaded(chunk.getPos().toLong()))
                throw new Reject(WAITING,"矿车实体尚未加载完整，拒绝按部分车厢分配额度");
            var area=new AABB(x*16,level.getMinBuildHeight(),z*16,x*16+16,level.getMaxBuildHeight(),z*16+16);
            for(var cart:level.getEntitiesOfClass(MinecartChest.class,area,c->c.isAlive()
                    && (c.blockPosition().getX()>>4)==x && (c.blockPosition().getZ()>>4)==z)) {
                if(++checked>8192)throw new Reject(LIMIT,"运输矿车过多，拒绝不完整扫描");
                var f=readBox(cart);if(f!=null)rows.add(f);
            }
        } else {
            var blocks=chunk.getBlockEntities();
            if(chunk.getBlockEntitiesPos().size()!=blocks.size())throw new Reject(WAITING,"存在尚未展开的方块实体，稍后再试");
            if((checked+=blocks.size())>8192)throw new Reject(LIMIT,"方块实体过多，拒绝不完整扫描");
            for(var b:blocks.values())if(b instanceof RandomizableContainerBlockEntity box && !box.isRemoved()
                    && !kind(box).equals("unsupported")) {
                var f=readBox(box);if(f!=null)rows.add(f);
            }
        }
        if(discovery!=null)discovery.checkChunk(x,z,family,rows.stream().map(Found::stamp).toList());
        return rows;
    }
    // Promotion evidence supplies the complete list of eligible original targets. Large buildings
    // verify inventory-bearing chunks in bounded slices. Unloaded empty corners need no tickets.
    private void segmented(Collection<Long> coords,boolean carts,CityFootprint.Area city,boolean rail)
            throws ReflectiveOperationException {
        var area=List.copyOf(coords);
        discovery.requireCoverage(area);
        discovery.pass().scan(group,area,k->{
            int x=ChunkPos.getX(k),z=ChunkPos.getZ(k);
            if(level.getChunkSource().getChunkNow(x,z)==null){
                var expected=discovery.expected(k,family);
                if(expected.isEmpty() || !carts && expected.stream().allMatch(discovery.detached::contains))return expected.size();
            }
            int initial=checked;
            candidates(x,z,carts);
            if(city!=null && !city.footprint().equals(CityFootprint.read(level,x,z,rail).footprint()))
                throw new Reject(CONFLICT,"楼体覆盖变化");
            return checked-initial;
        });
    }
    // A loaded stamp always needs a live recheck. An absent block must have both
    // unload witnesses, a unique owner, and an unused nonce in this observation.
    private boolean detached(Stamp s,int floor){
        if(level.getChunkSource().getChunkNow(ChunkPos.getX(s.chunk()),ChunkPos.getZ(s.chunk()))!=null)return false;
        var token=discovery.detached.find(s,group.startsWith("city/")?"city":group);
        if(token==null)throw new Reject(Delay.UNLOADED,"离线箱位缺少同组凭证");
        remote.put(s.site().key(),token);
        choose(new Found(null,s.site(),BlockPos.of(s.position())),floor);
        return true;
    }
    private Found original(Stamp stamp){
        var pos=BlockPos.of(stamp.position());
        var c=loaded(pos.getX()>>4,pos.getZ()>>4);
        if(stamp.site().kind().equals("cart") && !level.areEntitiesLoaded(stamp.chunk())
                || c.getBlockEntityNbt(pos)!=null)throw new Reject(WAITING,"箱位尚未就绪");
        Found f;
        try{f=anchor(pos);}
        catch(IllegalArgumentException missing){throw new Reject(CHANGED,"原始箱位已消耗或移走");}
        if(!stamp.equals(f.stamp()))throw new Reject(CHANGED,"分段后原始箱位已变化");
        return f;
    }
    private void choose(Found f,int floor){
        if(chosen.size()>=256)throw new Reject(LIMIT,"建筑成员超出试验上限");
        chosen.add(new Selected(f,new Member(f.site,floor)));
    }
    private void room(Found origin,boolean cancel) {
        if(!RoomOrigin.source(origin.site))throw new IllegalArgumentException("仅允许主世界原版怪物房箱");
        var proof=RoomOrigin.read((RandomizableContainerBlockEntity)origin.box);
        group=proof.group();
        var p=proof.center();
        if(discovery!=null)for(var s:proof.boxes())discovery.requireChunk(s.pos().getX()>>4,s.pos().getZ()>>4);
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
    // The same inclusion rule as start(): a box must be inside a piece. Empty corners
    // of the enclosing rectangle cannot own any member. Never truncate an oversized set.
    static Map<Long,List<BoundingBox>> footprint(List<BoundingBox> pieces){
        return footprint(pieces,false);
    }
    static Map<Long,List<BoundingBox>> footprint(List<BoundingBox> pieces,boolean segmented){
        int cap=segmented?BuildingPass.MAX_CHUNKS:256;
        var out=new LinkedHashMap<Long,List<BoundingBox>>();
        int visits=0;
        if(pieces.isEmpty())throw new Reject(UNSUPPORTED,"缺少结构拼片");
        for(var piece:pieces){
            int x0=piece.minX()>>4,x1=piece.maxX()>>4,z0=piece.minZ()>>4,z1=piece.maxZ()>>4;
            if((long)(x1-x0+1)*(z1-z0+1)>cap)throw new Reject(LIMIT,"单个拼片超出扫描范围");
            for(int x=x0;x<=x1;x++)for(int z=z0;z<=z1;z++){
                var bucket=out.computeIfAbsent(ChunkPos.asLong(x,z),k->new ArrayList<>());
                if(out.size()>cap || ++visits>8192)throw new Reject(LIMIT,"拼片覆盖超出本轮试验上限");
                bucket.add(piece);
            }
        }
        return out;
    }
    private void vanilla(Found origin,Risk risk) throws ReflectiveOperationException {
        var anchor=start(origin.pos,risk);
        if(anchor==null)throw new IllegalStateException("未找到真实结构拼片，保留逐箱方式");
        group=anchor.key;
        var parts=footprint(anchor.pieces,discovery!=null);
        if(discovery!=null){
            segmented(parts.keySet(),origin.box instanceof MinecartChest,null,false);
            for(var part:parts.entrySet())for(var s:discovery.expected(part.getKey(),family)){
                var pos=BlockPos.of(s.position());
                if(part.getValue().stream().noneMatch(piece->piece.isInside(pos)))continue;
                if(detached(s,0))continue;
                var f=original(s);
                var owner=start(pos,ExteriorStructure.vanilla(f.site.table()));
                if(owner==null || !group.equals(owner.key))throw new Reject(CONFLICT,"拼片起点发生变化");
                choose(f,0);
            }
            return;
        }
        for(long coord:parts.keySet())loaded(ChunkPos.getX(coord),ChunkPos.getZ(coord));
        for(var part:parts.entrySet()){
            int x=ChunkPos.getX(part.getKey()),z=ChunkPos.getZ(part.getKey());
            for(var f:candidates(x,z,origin.box instanceof MinecartChest)) {
                var rr=ExteriorStructure.vanilla(f.site.table());
                if(rr==null || !rr.family().equals(risk.family())
                        || part.getValue().stream().noneMatch(piece->piece.isInside(f.pos)))continue;
                var candidate=start(f.pos,rr);
                if(candidate==null || !candidate.key.equals(group))
                    throw new Reject(CONFLICT,"拼片内的目标缺少一致的起点引用，整组未登记");
                chosen.add(new Selected(f,new Member(f.site,0)));
            }
        }
    }
    private void city(Found origin,boolean rail) throws ReflectiveOperationException {
        var a=CityFootprint.read(level,origin.pos.getX()>>4,origin.pos.getZ()>>4,rail);
        var fp=a.footprint();int layer=a.floor(origin.pos.getY());
        group=(rail?"rail/":"city/")+fp.id().replace("%","%25").replace("/","%2F")+"/"+fp.x()+"/"+fp.z()+(rail?"/"+layer:"");
        if(discovery!=null){
            var area=new ArrayList<Long>();
            for(int x=fp.x();x<fp.x()+fp.width();x++)for(int z=fp.z();z<fp.z()+fp.depth();z++)
                area.add(ChunkPos.asLong(x,z));
            segmented(area,false,a,rail);
            for(long k:area){
                var list=discovery.expected(k,family);
                if(list.isEmpty())continue;
                var info=CityFootprint.read(level,ChunkPos.getX(k),ChunkPos.getZ(k),rail);
                if(!fp.equals(info.footprint()))throw new Reject(CONFLICT,"楼体资料发生变化");
                for(var s:list){
                    int y=BlockPos.getY(s.position()),floor=info.floor(y);
                    if((rail?floor==layer:info.accepts(y)) && !detached(s,floor))choose(original(s),floor);
                }
            }
            return;
        }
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
        var source=anchor(pos);
        if((op.equals("cancel") || op.equals("preview")) && !(source.box instanceof MinecartChest)){
            var ledger=read(level);
            var e=ledger==null?null:ledger.get(source.site.key());
            if(e!=null && e.discovery!=null){
                // Large automatic groups may exceed the manual footprint limit. Only the
                // exact original still-pending members can be inspected or withdrawn here.
                if(!e.ready(source.site,ticket(source.box)))throw new Reject(CONFLICT,"待开箱凭证不匹配");
                group=e.pool.id;
                stock=e.foundryStock;
                for(var member:e.pool.entries){
                    if(!member.site.key().startsWith("b:"))throw new Reject(CONFLICT,"登记类型不一致");
                    var original=original(new Stamp(member.site,Long.parseLong(member.site.key().substring(2))));
                    if(!member.ready(original.site,ticket(original.box)))throw new Reject(CONFLICT,"整组未保持待开状态");
                    choose(original,member.floor);
                }
                return apply(op);
            }
        }
        collect(source,op.equals("cancel"));
        return apply(op);
    }
    private void collect(Found origin,boolean cancel) throws ReflectiveOperationException {
        var risk=ExteriorStructure.vanilla(origin.site.table());
        if(RoomOrigin.ROOT.equals(origin.site.table()))room(origin,cancel);
        else if(risk!=null)vanilla(origin,risk);
        else if(ExteriorStructure.city(origin.site.table(),0)!=null)city(origin,origin.site.rule().profile().equals("rail"));
        else throw new IllegalArgumentException("此来源无可靠建筑标识，请使用逐箱试验");
        if(chosen.stream().noneMatch(s->s.found.box==origin.box))throw new IllegalStateException("目标不在已核验的建筑范围内");
        chosen.sort(Comparator.comparing(s->s.member.site().key()));
    }
    private String apply(String op) {
        if(chosen.size()>256)throw new Reject(LIMIT,"建筑成员超出试验上限");
        var members=chosen.stream().map(Selected::member).toList();
        var grades=members.stream().map(m->m.risk(group)).toList();
        var limits=ExteriorStructure.limits(grades,stock);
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
            } else if(e!=null || f.box!=null && hasMark(f.box) || (discovery!=null && f.box instanceof MinecartChest
                    && Cargo.account(level,f.site.key())!=null))conflicts++;
        }
        String summary=group+" 待开 "+members.size()+"，档位 "+grades.stream().map(Risk::grade).distinct().sorted().toList()
                +"，预算 "+limits.cap36()+"/36，内含神化 "+limits.dynamic36()+"/36，冲突 "+conflicts;
        if(op.equals("preview"))return summary+(existing==null?"":"，已有整组登记");
        if(cancel) {
            ledger.withdraw(existing);for(var row:chosen)mark(row.found.box,level,null);
            return "已撤销 "+summary;
        }
        if(conflicts!=0 || existing!=null)throw new Reject(CONFLICT,"与已有登记冲突，未签发");
        if(ledger!=null && ledger.entries().size()+members.size()>256)throw new Reject(LIMIT,"本维度试验账本容量不足");
        if(ledger==null)ledger=createLedger(level);
        var pool=ledger.enroll(group,members,Mode.valueOf(op.toUpperCase(Locale.ROOT)),discovery==null?null:discovery.id,remote,stock);
        if(discovery!=null && discovery.balanced)pool.entries.forEach(e->{e.balanced=true;e.scale=discovery.scale;});
        try {
            for(var row:chosen){
                var found=row.found;
                var token=ledger.get(found.site.key()).ticket;
                if(found.box==null){
                    if(level.getChunkSource().getChunkNow(found.pos.getX()>>4,found.pos.getZ()>>4)!=null
                            || !token.equals(discovery.detached.find(found.stamp(),group.startsWith("city/")?"city":group)))
                        throw new Reject(CHANGED,"远端签发前凭证失效");
                    continue;
                }
                if(discovery==null)mark(found.box,level,token);
                else {
                    var c=loaded(found.pos.getX()>>4,found.pos.getZ()>>4);
                    if(found.box instanceof MinecartChest cart){
                        if(level.getEntity(cart.getUUID())!=cart || !cart.isAlive() || !cart.blockPosition().equals(found.pos))
                            throw new Reject(CHANGED,"运输矿车已移动");
                    }else if(c.getBlockEntities().get(found.pos)!=found.box)
                        throw new Reject(CHANGED,"原箱已替换");
                    if(!found.equals(readBox(found.box)) || hasMark(found.box))throw new Reject(CHANGED,"箱位状态已变化");
                    data(found.box).putUUID(ExteriorLedger.MARK,token);
                    c.setUnsaved(true);
                }
            }
            if(discovery!=null)discovery.signed(pool);
        } catch(RuntimeException | LinkageError error) {
            for(var row:chosen)if(row.found.box!=null && ledger.get(row.found.site.key()).ticket.equals(ticket(row.found.box)))
                data(row.found.box).remove(ExteriorLedger.MARK);
            ledger.withdraw(pool);
            throw error;
        }
        return op+" "+summary;
    }
    static List<Stamp> discover(ServerLevel level,BuildingDiscovery evidence,Stamp seed) throws ReflectiveOperationException {
        var scan=new BuildingScan(level);
        if(!scan.host.equals(evidence.host) || !evidence.running())throw new Reject(CHANGED,"观测已结束或维度不符");
        scan.discovery=evidence;scan.family=seed.family();
        var origin=scan.original(seed);
        scan.collect(origin,false);
        var confirmed=scan.chosen.stream().map(s->s.found.stamp()).toList();
        evidence.requireGroup(seed,confirmed);
        scan.apply(evidence.mode.name().toLowerCase(Locale.ROOT));
        return confirmed;
    }
    /** Only loaded, still signed, pending sites. Never open a container or load a target chunk. */
    public static String nearby(ServerPlayer player){
        var level=player.serverLevel();var ledger=read(level);
        if(ledger==null)return "本维度暂无自动登记";
        var scan=new BuildingScan(level);
        record Hit(Entry entry,BlockPos pos,double distance){}
        var hits=new ArrayList<Hit>();
        for(var e:ledger.entries()){
            if(e.discovery==null || !e.ready(e.site,e.ticket))continue;
            Container box;
            try{
                if(e.site.kind().equals("cart")){
                    var entity=level.getEntity(UUID.fromString(e.site.key().substring(2)));
                    if(!(entity instanceof MinecartChest cart) || !cart.isAlive())continue;
                    box=cart;
                }else{
                    var p=BlockPos.of(Long.parseLong(e.site.key().substring(2)));
                    var c=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
                    if(c==null || !(c.getBlockEntities().get(p) instanceof RandomizableContainerBlockEntity block)
                            || block.isRemoved())continue;
                    box=block;
                }
            }catch(IllegalArgumentException bad){continue;}
            var f=scan.readBox(box);
            if(f!=null && e.ready(f.site,ticket(box)))hits.add(new Hit(e,f.pos,f.pos.distSqr(player.blockPosition())));
        }
        if(hits.isEmpty())return "本维度已加载区域没有仍可核对的自动待开箱";
        hits.sort(Comparator.comparingDouble(Hit::distance));
        var rows=new ArrayList<String>();
        for(var hit:hits.subList(0,Math.min(4,hits.size()))){
            var e=hit.entry;
            rows.add(e.mode+" "+e.risk.family()+" "+e.risk.grade()+" 级，"+e.site.kind()+" "+hit.pos.toShortString()
                    +"，组内 "+e.pool.entries.size()+" 箱，样本 "+e.label());
        }
        return String.join("\n",rows);
    }
    public static String manage(ServerPlayer player,ServerLevel level,String op,BlockPos pos) throws ReflectiveOperationException {
        LootProbe.nearby(player,level,pos);
        if(level.dimension()!=Level.OVERWORLD && level.dimension()!=Level.NETHER && level.dimension()!=Level.END)
            throw new IllegalArgumentException("只允许原版三维度");
        return new BuildingScan(level).run(op,pos);
    }
}
