package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.StructureMaterials.*;
import dev.expedition.bridge.content.wda.MaterialReceipt.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import java.util.*;
import java.util.function.*;

/** Only active on a new marked-world WDA build. Never discovers sources by scanning the pocket. */
final class MaterialCapture {
    static final class Palette {
        static final Map<Block,Kind> SOURCES=new IdentityHashMap<>();
        static final Map<Kind,Block> FILL=new EnumMap<>(Kind.class);
        static {
            for(var k:Kind.values()) {
                if(k!=Kind.REDSTONE_BLOCK)SOURCES.put(block(k.id),k);
                FILL.put(k,block(k.replacement));
            }
        }
        static Block block(String id) {
            var b=BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElseThrow();
            if(b==Blocks.AIR || b.defaultBlockState().hasBlockEntity() || b instanceof FallingBlock)
                throw new IllegalStateException("Invalid structure palette "+id);
            return b;
        }
    }
    private final Rules policy;
    private final Index<Block> candidates;
    private final HarvestPlacement harvest;
    private int totalChecks,legacyPending;
    private final List<Source> blocks=new ArrayList<>();
    private final List<Evidence> observed=new ArrayList<>();
    private final DisplayPlacement displays=new DisplayPlacement();
    private final Map<Long,Deque<Row>> checks=new TreeMap<>();
    private boolean planned;
    private final boolean temple;
    private final Set<Point> power=new HashSet<>(), lamps=new HashSet<>();
    MaterialCapture(Rules policy,String target){
        this.policy=policy;
        harvest=policy.harvestPercent()>0?new HarvestPlacement():null;
        candidates=new Index<>(StructureMaterials.MAX_SOURCES+(harvest==null?0:HarvestBudget.MAX_SOURCES));
        this.temple=InfestedLayout.TARGET.equals(target);
    }

    // Placement is clipped to one chunk. Ordinary writes never allocate a chunk key or a BlockPos.
    static final class Index<T> {
        private Map<BlockPos,T> current=new HashMap<>();
        private final Map<Long,Map<BlockPos,T>> byChunk=new HashMap<>();
        private int count;
        private final int limit;
        Index(){this(StructureMaterials.MAX_SOURCES);}
        Index(int limit){this.limit=limit;}
        void wrote(BlockPos pos,T tracked) {
            if(tracked!=null) {
                if(current.put(pos.immutable(),tracked)==null && ++count>limit)
                    throw new IllegalStateException("Too many tracked structure writes");
            } else if(!current.isEmpty() && current.remove(pos)!=null)count--;
        }
        void placed(long chunk) {
            if(current.isEmpty())return;
            if(current.keySet().stream().anyMatch(p->ChunkPos.asLong(p)!=chunk)
                    || byChunk.putIfAbsent(chunk,current)!=null)throw new IllegalStateException("Invalid placement chunk");
            current=new HashMap<>();
        }
        void consume(long chunk,Function<BlockPos,T> actual,BiConsumer<BlockPos,T> visit) {
            var here=byChunk.remove(chunk);
            if(here!=null)here.forEach((p,expected)->{
                if(actual.apply(p)==expected)visit.accept(p,expected);
            });
        }
        boolean complete(){return current.isEmpty() && byChunk.isEmpty();}
    }
    void wrote(BlockPos pos,Block block) {
        boolean lighting=temple && (block==Blocks.REDSTONE_BLOCK || block==Blocks.REDSTONE_LAMP);
        boolean dense=harvest!=null && block!=null && HarvestPlacement.kind(block)!=null;
        candidates.wrote(pos,lighting || dense || block==Blocks.HOPPER || Palette.SOURCES.containsKey(block)?block:null);
    }
    void placed(LevelChunk chunk){candidates.placed(chunk.getPos().toLong());}
    static Point point(BlockPos pos){return new Point(pos.getX(),pos.getY(),pos.getZ());}
    static BlockPos position(Point p){return new BlockPos(p.x(),p.y(),p.z());}
    void index(LevelChunk chunk) {
        candidates.consume(chunk.getPos().toLong(),p->chunk.getBlockState(p).getBlock(),(pos,original)->{
            if(original==Blocks.HOPPER) {
                if(chunk.getBlockEntity(pos) instanceof HopperBlockEntity hopper && !hopper.isRemoved())
                    hopper(point(pos),hopper.saveWithoutMetadata(),observed);
            } else if(original==Blocks.REDSTONE_BLOCK)power.add(point(pos));
            else if(original==Blocks.REDSTONE_LAMP)lamps.add(point(pos));
            else if(harvest!=null && HarvestPlacement.kind(original)!=null)harvest.accept(pos,HarvestPlacement.kind(original));
            else blocks.add(new Source(point(pos),Palette.SOURCES.get(original)));
        });
    }
    static void hopper(Point pos,CompoundTag saved,List<Evidence> into) {
        if(saved.contains("LootTable"))return;
        var items=saved.getList("Items",Tag.TAG_COMPOUND);
        for(int i=0;i<items.size();i++) {
            var stack=items.getCompound(i);
            if("minecraft:diamond".equals(stack.getString("id")) && stack.contains("Slot",Tag.TAG_BYTE)
                    && stack.getByte("Slot")>=0 && stack.getByte("Slot")<5 && stack.getByte("Count")>0)
                into.add(new Evidence(pos,Origin.HOPPER,"minecraft:diamond",stack.getByte("Count"),stack.getByte("Slot"),null));
        }
    }
    boolean defer(Entity entity,Consumer<Entity> after) {
        return policy.settle() && displays.defer(entity,after,observed);
    }
    void accepted(Entity entity) {
        if(!policy.settle())DisplayPlacement.observe(entity,observed);
    }

    // Link only adjacent, one-to-one pairs from successful template writes that survived indexing.
    // Both sides may cross a chunk seam. The index requires no extra chunk reads.
    static Set<Point> pairedPower(Set<Point> power,Set<Point> lamps) {
        var byLamp=new HashMap<Point,List<Point>>();
        for(var p:power)for(var d:net.minecraft.core.Direction.values()) {
            var n=new Point(p.x()+d.getStepX(),p.y()+d.getStepY(),p.z()+d.getStepZ());
            if(lamps.contains(n))byLamp.computeIfAbsent(n,k->new ArrayList<>()).add(p);
        }
        var occurrences=new HashMap<Point,Integer>();
        for(var adjacent:byLamp.values())for(var p:adjacent)occurrences.merge(p,1,Integer::sum);
        var paired=new HashSet<Point>();
        for(var adjacent:byLamp.values())if(adjacent.size()==1 && occurrences.get(adjacent.get(0))==1)
            paired.add(adjacent.get(0));
        return paired;
    }
    void plan(PortalRecord portal,GemLedger.Account account) {
        if(planned || !candidates.complete())throw new IllegalStateException("Incomplete material index");
        if(temple)for(var p:pairedPower(power,lamps))blocks.add(new Source(p,Kind.REDSTONE_BLOCK));
        var receipt=account.prepare(portal,policy,blocks,observed,harvest==null?Map.of():harvest.positions());
        if(harvest!=null)harvest.plan(receipt.harvest(),policy.settle());
        displays.plan(receipt.displays());
        if(policy.settle())for(var row:receipt.plan().rows()) {
            long key=ChunkPos.asLong(position(row.source().pos()));
            checks.computeIfAbsent(key,k->new ArrayDeque<>()).add(row);
        }
        legacyPending=policy.settle()?receipt.plan().rows().size():0;
        totalChecks=remaining();
        planned=true;
    }
    private int remaining(){return legacyPending+displays.remaining()+(harvest==null?0:harvest.remaining());}
    BuildProgress progress(long indexed,long total) {
        return harvest==null?BuildProgress.index(indexed,total)
                :BuildProgress.inventory(indexed,total,totalChecks-remaining(),totalChecks);
    }
    // One affected chunk per step. Re-check kept deposits as well as edits.
    boolean step(ServerLevel world,int maxBlocks,long started,long budgetNanos) {
        if(!planned)throw new IllegalStateException("Missing material plan");
        if(checks.isEmpty() && harvest!=null && !harvest.done()) {
            harvest.step(world,maxBlocks,started,budgetNanos);
            return done();
        }
        if(checks.isEmpty())return displays.step(world);
        long key=checks.keySet().iterator().next();
        var chunk=world.getChunk(ChunkPos.getX(key),ChunkPos.getZ(key));
        var batch=checks.get(key);
        int before=batch.size();
        drain(batch,p->{
                    var b=chunk.getBlockState(position(p)).getBlock();
                    return temple && b==Blocks.REDSTONE_BLOCK?Kind.REDSTONE_BLOCK:Palette.SOURCES.get(b);
                },
                (p,k)->world.setBlock(position(p),Palette.FILL.get(k).defaultBlockState(),
                        Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE),
                (p,k)->chunk.getBlockState(position(p)).is(Palette.FILL.get(k)));
        legacyPending-=before-batch.size();
        if(batch.isEmpty())checks.remove(key);
        return done();
    }
    static void drain(Deque<Row> batch,Function<Point,Kind> read,BiPredicate<Point,Kind> write,
                      BiPredicate<Point,Kind> confirmed) {
        for(int n=0;n<32 && !batch.isEmpty();n++) {
            var row=batch.getFirst();
            var pos=row.source().pos();
            var kind=row.source().kind();
            if(read.apply(pos)!=kind)throw new IllegalStateException("Structure source changed at "+pos);
            if(row.replace() && (!write.test(pos,kind) || !confirmed.test(pos,kind)))
                throw new IllegalStateException("Structure replacement failed at "+pos);
            batch.removeFirst();
        }
    }
    boolean done(){return planned && checks.isEmpty() && (harvest==null || harvest.done()) && displays.done();}
}
