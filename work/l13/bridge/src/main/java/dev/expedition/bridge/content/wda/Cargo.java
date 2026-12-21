package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import java.util.*;
import static dev.expedition.bridge.content.wda.ExteriorFill.*;

/** Block tickets are positional. Chest minecarts keep the original dimension's account while on the move. */
public final class Cargo {
    // Synchronous writes only. No tickets or chunks are held while a delayed offer waits.
    private static final ThreadLocal<Set<Object>> WRITES=new ThreadLocal<>();
    static boolean beginWrite(Object box){
        var active=WRITES.get();
        if(active==null){active=Collections.newSetFromMap(new IdentityHashMap<>());WRITES.set(active);}
        return active.add(box);
    }
    static void endWrite(Object box){
        var active=WRITES.get();
        if(active==null || !active.remove(box))throw new IllegalStateException("Unbalanced inventory guard");
        if(active.isEmpty())WRITES.remove();
    }
    static boolean writing(Object box){var active=WRITES.get();return active!=null && active.contains(box);}
    static boolean vanilla(String host){
        return switch(host){case "minecraft:overworld","minecraft:the_nether","minecraft:the_end"->true;default->false;};
    }
    static boolean locked(CompoundTag saved){
        if(!saved.contains("LootTable") || saved.getString("LootTable").isEmpty())return false;
        var tags=saved.getCompound("ForgeData");
        return tags.contains(ExteriorLedger.MARK) || tags.contains(GemLedger.MARK) || TechClaim.marked(tags);
    }
    private static boolean locked(ServerLevel level,BlockPos pos,String kind,CompoundTag n){
        if(locked(n))return true;
        var data=n.getCompound("ForgeData");
        if(!data.hasUUID(DetachedSites.MARK) || !n.contains("LootTable"))return false;
        var ledger=read(level);
        var site=new Site(level.dimension().location().toString(),"b:"+pos.asLong(),kind,n.getString("LootTable"),n.getLong("LootTableSeed"));
        var entry=ledger==null?null:ledger.get(site.key());
        return entry!=null && entry.detached && entry.ticket.equals(data.getUUID(DetachedSites.MARK));
    }
    public static boolean pendingAt(ServerLevel level,BlockPos pos) {
        if(!level.getServer().isSameThread())return false;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null)return false;
        var entity=chunk.getBlockEntities().get(pos);
        if(entity!=null && writing(entity))return true;
        if(entity instanceof RandomizableContainerBlockEntity block && !block.isRemoved() && !kind(block).equals("unsupported"))
            return locked(level,pos,kind(block),block.saveWithoutMetadata());
        if(entity!=null)return false;
        var packed=chunk.getBlockEntityNbt(pos);
        return packed!=null && locked(level,pos,NaturalBuildings.packedKind(packed.getString("id")),packed);
    }
    record Binding(ExteriorLedger ledger,Entry entry,Site site,UUID token) {}
    static Binding match(ExteriorLedger ledger,String host,Site requested,UUID token){
        if(ledger==null || token==null || !vanilla(host) || !vanilla(requested.host()))return null;
        if(!host.equals(requested.host()) && !requested.kind().equals("cart"))return null;
        var e=ledger.get(requested.key());
        var signed=new Site(host,requested.key(),requested.kind(),requested.table(),requested.seed());
        return e!=null && e.ready(signed,token)?new Binding(ledger,e,signed,token):null;
    }
    static Binding resolve(ServerLevel level,Container box,String table,long seed){
        String host=level.dimension().location().toString();
        if(!vanilla(host))return null;
        boolean vehicle=box instanceof MinecartChest;
        var site=new Site(host,key(box),kind(box),table,seed);
        if(!vehicle) {
            if(site.rule()==null)return null;
            var ledger=read(level);
            return ledger==null || ledger.get(site.key())==null?null:match(ledger,host,site,ticket(box));
        }
        if(!table.equals("minecraft:chests/abandoned_mineshaft"))return null;
        var token=ticket(box);
        if(token==null)return null;
        Binding result=null;
        for(var other:level.getServer().getAllLevels()) {
            var dim=other.dimension().location().toString();
            if(!vanilla(dim))continue;
            var found=match(read(other),dim,site,token);
            if(found==null)continue;
            if(result!=null)return null;
            result=found;
        }
        return result;
    }

    record Account(ExteriorLedger ledger,Entry entry) {}
    // Administrator lookup only. A spent cart has no ticket left but must remain inspectable by UUID.
    static Account account(ServerLevel level,String key) {
        Account found=null;
        for(var src:level.getServer().getAllLevels()){
            if(!vanilla(src.dimension().location().toString()))continue;
            var ledger=read(src);
            var e=ledger==null?null:ledger.get(key);
            if(e==null)continue;
            if(found!=null)throw new IllegalStateException("运输矿车存在重复账本记录，不能重新签发");
            found=new Account(ledger,e);
        }
        return found;
    }
    static boolean coherent(Pool pool,Collection<Binding> loaded) {
        if(pool==null || loaded.size()!=pool.entries.size())return false;
        var remaining=new HashSet<>(pool.entries);
        for(var b:loaded)if(b==null || b.entry.pool!=pool || b.ledger.get(b.site.key())!=b.entry
                || !b.site.kind().equals("cart") || !b.entry.ready(b.site,b.token) || !remaining.remove(b.entry))return false;
        return remaining.isEmpty();
    }
    static String cancelCarts(ServerLevel level,BlockPos pos) {
        var anchors=level.getEntitiesOfClass(MinecartChest.class,new net.minecraft.world.phys.AABB(pos),
                c->c.isAlive() && c.blockPosition().equals(pos));
        if(anchors.isEmpty())return null;
        if(anchors.size()!=1 || level.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity)
            throw new IllegalStateException("同格有多个容器，无法确认撤销对象");
        var head=anchors.get(0);
        var anchor=resolve(level,head,Objects.toString(head.getLootTable(),""),head.getLootTableSeed());
        if(anchor==null || anchor.entry.pool==null)throw new IllegalStateException("不是可用的整组矿车登记");
        var pool=anchor.entry.pool;
        var carts=new ArrayList<MinecartChest>();var loaded=new ArrayList<Binding>();
        for(var e:pool.entries) {
            if(!e.site.kind().equals("cart"))throw new IllegalStateException("登记含有非矿车成员");
            UUID key=UUID.fromString(e.site.key().substring(2));
            for(var dim:level.getServer().getAllLevels()){
                if(!vanilla(dim.dimension().location().toString()))continue;
                var entity=dim.getEntity(key);
                if(entity==null)continue;
                if(!(entity instanceof MinecartChest c) || !c.isAlive())throw new IllegalStateException("车辆身份不符");
                carts.add(c);loaded.add(resolve(dim,c,Objects.toString(c.getLootTable(),""),c.getLootTableSeed()));
            }
        }
        if(!coherent(pool,loaded))throw new IllegalStateException("需所有原车已加载、未开且凭证完整，未撤销任何登记");
        anchor.ledger.withdraw(pool);
        for(var cart:carts)mark(cart,(ServerLevel)cart.level(),null);
        return "已撤销 "+pool.id+"，运输矿车 "+carts.size();
    }

    @SubscribeEvent public void travel(EntityTravelToDimensionEvent event) {
        if(event.getEntity() instanceof MinecartChest cart && cart.level() instanceof ServerLevel level
                && cart.getLootTable()!=null && !vanilla(event.getDimension().location().toString())
                && resolve(level,cart,cart.getLootTable().toString(),cart.getLootTableSeed())!=null)
            event.setCanceled(true);
    }
}
