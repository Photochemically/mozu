package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.ExteriorBudget;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;

/** A developer may arm a single real, unopened source. Never enrol by dimension or loot table alone. */
public final class ExteriorFill {
    public interface Scope {
        ExteriorFill expedition$exterior();
        void expedition$exterior(ExteriorFill value);
    }
    private final ExteriorLedger ledger;
    private final Entry entry;
    private final Container container;
    private final BitSet empty=new BitSet();
    private final List<GoodsFill.Portion<ItemStack>> offers=new ArrayList<>();
    private ExteriorFill(ExteriorLedger ledger,Entry entry,Container container) {
        this.ledger=ledger;this.entry=entry;this.container=container;
    }
    private static String key(Container box) {
        return box instanceof MinecartChest cart?"c:"+cart.getUUID():"b:"+((RandomizableContainerBlockEntity)box).getBlockPos().asLong();
    }
    private static CompoundTag data(Container box) {
        return box instanceof MinecartChest cart?cart.getPersistentData():((RandomizableContainerBlockEntity)box).getPersistentData();
    }
    private static String kind(Container box) {
        if(box instanceof MinecartChest)return "cart";
        var s=((RandomizableContainerBlockEntity)box).getBlockState();
        return s.is(Blocks.CHEST)?"chest":s.is(Blocks.TRAPPED_CHEST)?"trapped":s.is(Blocks.BARREL)?"barrel":"unsupported";
    }
    private static UUID ticket(Container box) {
        var n=data(box);
        return n.hasUUID(ExteriorLedger.MARK)?n.getUUID(ExteriorLedger.MARK):null;
    }
    private static void mark(Container box,ServerLevel level,UUID id) {
        if(id==null)data(box).remove(ExteriorLedger.MARK);else data(box).putUUID(ExteriorLedger.MARK,id);
        // setChanged() would notify comparators and could consume the unopened table during enrolment.
        if(box instanceof RandomizableContainerBlockEntity block)level.getChunkAt(block.getBlockPos()).setUnsaved(true);
    }
    private static ExteriorLedger read(ServerLevel level) {
        return level.getDataStorage().get(ExteriorLedger::load,ExteriorLedger.NAME);
    }
    public static com.google.gson.JsonArray snapshot(net.minecraft.server.MinecraftServer server) {
        var samples=new com.google.gson.JsonArray();
        for(var level:server.getAllLevels()) {
            if(level.dimension()!=net.minecraft.world.level.Level.OVERWORLD
                    && level.dimension()!=net.minecraft.world.level.Level.NETHER
                    && level.dimension()!=net.minecraft.world.level.Level.END)continue;
            var ledger=read(level);
            if(ledger!=null)ledger.append(samples);
        }
        return samples;
    }
    static Mode probeOwner(ServerLevel level,RandomizableContainerBlockEntity box) {
        var saved=box.saveWithoutMetadata();
        var site=new Site(level.dimension().location().toString(),key(box),kind(box),saved.getString("LootTable"),saved.getLong("LootTableSeed"));
        var ledger=site.rule()==null?null:read(level);
        var entry=ledger==null?null:ledger.get(site.key());
        if(entry==null || !entry.ready(site,ticket(box)))
            throw new IllegalArgumentException("需要先登记外部试验，双箱两半必须是同组未使用箱位");
        return entry.mode;
    }
    public static String manage(ServerPlayer player,ServerLevel level,String op,BlockPos pos,boolean vehicle) {
        LootProbe.nearby(player,level,pos);
        String host=level.dimension().location().toString();
        if(!Set.of("minecraft:overworld","minecraft:the_nether","minecraft:the_end").contains(host))
            throw new IllegalArgumentException("外部试验仅限三个原版维度");
        Container box;
        String table;long seed;
        if(vehicle) {
            var chunk=level.getEntitiesOfClass(MinecartChest.class,new AABB(pos),c->c.blockPosition().equals(pos) && c.isAlive());
            if(chunk.size()!=1)throw new IllegalArgumentException("指定格应只有一辆运输矿车");
            var cart=chunk.get(0);box=cart;table=Objects.toString(cart.getLootTable(),"");seed=cart.getLootTableSeed();
        } else {
            var block=LootProbe.find(level,pos);
            var saved=block.saveWithoutMetadata();box=block;
            if(saved.getCompound("ForgeData").contains(GemLedger.MARK))throw new IllegalArgumentException("不能覆盖口袋登记");
            table=saved.getString("LootTable");seed=saved.getLong("LootTableSeed");
        }
        var site=new Site(host,key(box),kind(box),table,seed);
        var ledger=read(level);
        var existing=ledger==null?null:ledger.get(site.key());
        if(op.equals("inspect")) {
            String pending=table.isEmpty()?"无待填充箱表":table+" "+(site.rule()==null?"范围外":site.rule().profile());
            return host+" "+pending+" / "+(existing==null?"未登记":existing.summary());
        }
        if(site.rule()==null)throw new IllegalArgumentException("箱表已用、容器类型不符或不属于当前维度试点");
        if(op.equals("cancel")) {
            if(existing==null)throw new IllegalArgumentException("未登记");
            ledger.cancel(site,ticket(box));mark(box,level,null);return "已撤销未使用的试验登记";
        }
        if(existing!=null || data(box).contains(ExteriorLedger.MARK))throw new IllegalStateException("已有记录或残留标记，拒绝重复签发");
        var mode=Mode.valueOf(op.toUpperCase(Locale.ROOT));
        if(ledger==null)ledger=level.getDataStorage().computeIfAbsent(ExteriorLedger::load,ExteriorLedger::new,ExteriorLedger.NAME);
        var entry=ledger.arm(site,mode);mark(box,level,entry.ticket);
        return entry.summary()+"，尚未开箱。双箱按物理箱位分别登记";
    }

    static int cost(String id,ItemStack stack) {
        if(stack.hasTag() && stack.getTag().contains("BlockEntityTag"))return 0;
        if(id.equals("apotheosis:gem"))return Math.max(0,GemFill.price(stack))*36;
        var quote=GoodsFill.quote(5,stack,true);
        // No implicit transfer of pocket-specific locks. Unknown exceptional stacks stay intact.
        if(quote==Offer.BLOCK)return 0;
        return Math.max(ExteriorBudget.price(id),quote.price());
    }
    private boolean prepare(ServerLevel level,List<ItemStack> generated,Site site,UUID token,boolean player) {
        if(generated.size()>512)return false;
        var lines=new ArrayList<ExteriorBudget.Line>();
        var indices=new ArrayList<Integer>();
        for(int i=0;i<generated.size();i++) {
            var stack=generated.get(i);
            if(stack.isEmpty())continue;
            var id=ForgeRegistries.ITEMS.getKey(stack.getItem());
            if(id==null || stack.getCount()>64)return false;
            int rate=cost(id.toString(),stack);
            if(rate>720*36)return false;
            lines.add(new ExteriorBudget.Line(id.toString(),rate,stack.getCount()));
            indices.add(i);
        }
        var plan=ExteriorBudget.plan(site.rule(),lines);
        if(!ledger.hold(site,token,plan,player))return false;
        mark(container,level,null);
        for(int i=0;i<container.getContainerSize();i++)if(container.getItem(i).isEmpty())empty.set(i);
        for(int i=lines.size()-1;i>=0;i--) {
            var row=lines.get(i);
            if(row.cost36()==0)continue;
            int n=entry.mode==Mode.SURVEY?row.count():plan.keep()[i],index=indices.get(i);
            if(n==0)generated.remove(index);
            else {
                var stack=generated.get(index).copyWithCount(n);
                offers.add(new GoodsFill.Portion<>(stack,new Offer(Group.BULK,row.cost36(),0,0,false),n));
                if(n!=row.count())generated.set(index,stack.copy());
            }
        }
        return true;
    }

    public static void before(Container box,LootTable table,long seed,LootContext ctx,List<ItemStack> generated) {
        var level=ctx.getLevel();
        if(!(box instanceof RandomizableContainerBlockEntity || box instanceof MinecartChest)
                || !level.getServer().isSameThread() || table.getLootTableId()==null)return;
        String id=table.getLootTableId().toString(),host=level.dimension().location().toString();
        if(ExteriorBudget.find(host,id,box instanceof MinecartChest)==null)return;
        var ledger=read(level);
        if(ledger==null)return;
        var entry=ledger.get(key(box));
        if(entry==null)return;
        if(box instanceof MinecartChest cart) {
            if(cart.level()!=level || cart.getLootTable()!=null || level.getEntity(cart.getUUID())!=cart)return;
        } else {
            var block=(RandomizableContainerBlockEntity)box;
            if(block.getLevel()!=level || block.isRemoved() || !level.hasChunkAt(block.getBlockPos())
                    || level.getBlockEntity(block.getBlockPos())!=block || block.saveWithoutMetadata().contains("LootTable"))return;
        }
        var site=new Site(host,key(box),kind(box),id,seed);
        UUID token=ticket(box);
        if(!entry.ready(site,token))return;
        try {DevelopmentWorldGate.require(level.getServer().getWorldPath(LevelResource.ROOT));}
        catch(Exception e){ExpeditionBridge.LOGGER.warn("Exterior pilot marker unavailable, preserving native fill");return;}
        var roll=new ExteriorFill(ledger,entry,box);
        if(roll.prepare(level,generated,site,token,ctx.getParamOrNull(LootContextParams.THIS_ENTITY) instanceof Player))
            ((Scope)(Object)ctx).expedition$exterior(roll);
        else ExpeditionBridge.LOGGER.warn("Exterior pilot skipped unsupported roll {}",id);
    }
    public static void after(Container box,LootContext ctx) {
        var scope=(Scope)(Object)ctx;
        var roll=scope.expedition$exterior();
        if(roll==null || roll.container!=box)return;
        scope.expedition$exterior(null);
        var slots=new ArrayList<GoodsFill.Slot<ItemStack>>();
        for(int i=roll.empty.nextSetBit(0);i>=0 && i<box.getContainerSize();i=roll.empty.nextSetBit(i+1)) {
            var stack=box.getItem(i);
            if(!stack.isEmpty())slots.add(new GoodsFill.Slot<>(stack,stack.getCount()));
        }
        int actual=GoodsFill.delivered(roll.offers,slots,ItemStack::isSameItemSameTags).units();
        roll.ledger.finish(roll.entry,actual);
        ExpeditionBridge.LOGGER.info("Exterior pilot {} {}",roll.entry.site.host(),roll.entry.summary());
    }
}
