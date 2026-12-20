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
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import java.util.*;
import java.util.function.*;

/** Only active on a new marked-world WDA build. Never discovers sources by scanning the pocket. */
final class MaterialCapture {
    private static final class Palette {
        static final Map<Block,Kind> SOURCES=new IdentityHashMap<>();
        static final Map<Kind,Block> FILL=new EnumMap<>(Kind.class);
        static {
            for(var k:Kind.values()) {
                SOURCES.put(block(k.id),k);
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
    private final Index<Block> candidates=new Index<>();
    private final List<Source> blocks=new ArrayList<>();
    private final List<Evidence> observed=new ArrayList<>();
    private final Map<Long,Deque<Row>> checks=new TreeMap<>();
    private boolean planned;
    MaterialCapture(Rules policy){this.policy=policy;}

    // Placement is clipped to one chunk. Ordinary writes never allocate a chunk key or a BlockPos.
    static final class Index<T> {
        private Map<BlockPos,T> current=new HashMap<>();
        private final Map<Long,Map<BlockPos,T>> byChunk=new HashMap<>();
        private int count;
        void wrote(BlockPos pos,T tracked) {
            if(tracked!=null) {
                if(current.put(pos.immutable(),tracked)==null && ++count>StructureMaterials.MAX_SOURCES)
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
        candidates.wrote(pos,block==Blocks.HOPPER || Palette.SOURCES.containsKey(block)?block:null);
    }
    void placed(LevelChunk chunk){candidates.placed(chunk.getPos().toLong());}
    static Point point(BlockPos pos){return new Point(pos.getX(),pos.getY(),pos.getZ());}
    static BlockPos position(Point p){return new BlockPos(p.x(),p.y(),p.z());}
    void index(LevelChunk chunk) {
        candidates.consume(chunk.getPos().toLong(),p->chunk.getBlockState(p).getBlock(),(pos,original)->{
            if(original==Blocks.HOPPER) {
                if(chunk.getBlockEntity(pos) instanceof HopperBlockEntity hopper && !hopper.isRemoved())
                    hopper(point(pos),hopper.saveWithoutMetadata(),observed);
            } else blocks.add(new Source(point(pos),Palette.SOURCES.get(original)));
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
    void accepted(Entity entity) {
        if(entity instanceof ItemFrame frame)display(entity,Origin.FRAME,frame.getItem());
        if(entity instanceof ArmorStand stand)display(entity,Origin.HEAD,stand.getItemBySlot(EquipmentSlot.HEAD));
    }
    private void display(Entity entity,Origin origin,ItemStack stack) {
        if(stack.isEmpty())return;
        String id=BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if(origin==Origin.HEAD?"minecraft:diamond_helmet".equals(id)
                :Set.of("minecraft:ancient_debris","minecraft:netherite_hoe","minecraft:enchanted_golden_apple").contains(id))
            observed.add(new Evidence(point(entity.blockPosition()),origin,id,stack.getCount(),-1,entity.getUUID()));
    }

    void plan(PortalRecord portal,GemLedger.Account account) {
        if(planned || !candidates.complete())throw new IllegalStateException("Incomplete material index");
        var receipt=account.prepare(portal,policy,blocks,observed);
        if(policy.settle())for(var row:receipt.plan().rows()) {
            long key=ChunkPos.asLong(position(row.source().pos()));
            checks.computeIfAbsent(key,k->new ArrayDeque<>()).add(row);
        }
        planned=true;
    }
    // One affected chunk and at most 32 positions per step. Re-check kept deposits as well as edits.
    boolean step(ServerLevel world) {
        if(!planned)throw new IllegalStateException("Missing material plan");
        if(checks.isEmpty())return true;
        long key=checks.keySet().iterator().next();
        var chunk=world.getChunk(ChunkPos.getX(key),ChunkPos.getZ(key));
        var batch=checks.get(key);
        drain(batch,p->Palette.SOURCES.get(chunk.getBlockState(position(p)).getBlock()),
                (p,k)->world.setBlock(position(p),Palette.FILL.get(k).defaultBlockState(),
                        Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE),
                (p,k)->chunk.getBlockState(position(p)).is(Palette.FILL.get(k)));
        if(batch.isEmpty())checks.remove(key);
        return checks.isEmpty();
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
    boolean done(){return planned && checks.isEmpty();}
}
