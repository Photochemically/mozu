package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.ExteriorBudget;
import dev.expedition.bridge.domain.FoundryBudget;
import dev.expedition.bridge.domain.CityReward;
import dev.expedition.bridge.domain.EngineerLoot;
import dev.expedition.bridge.domain.ExteriorStructure;
import dev.expedition.bridge.domain.ExteriorStructure.*;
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

/** Signed single sources and building members. Never enrol by dimension or loot table alone. */
public final class ExteriorFill {
    public interface Scope {
        ExteriorFill expedition$exterior();
        void expedition$exterior(ExteriorFill value);
    }
    private final ExteriorLedger ledger;
    private final Entry entry;
    private final Container container;
    private final BitSet empty=new BitSet();
    private List<ItemStack> shuffled;
    private int capacity;
    private boolean overfull;
    private final List<Integer> premiums=new ArrayList<>();
    private final BitSet personal=new BitSet(),dust=new BitSet();
    private final Set<String> protect=new HashSet<>();
    private final List<GoodsFill.Portion<ItemStack>> offers=new ArrayList<>();
    private ExteriorFill(ExteriorLedger ledger,Entry entry,Container container) {
        this.ledger=ledger;this.entry=entry;this.container=container;
    }
    static String key(Container box) {
        return box instanceof MinecartChest cart?"c:"+cart.getUUID():"b:"+((RandomizableContainerBlockEntity)box).getBlockPos().asLong();
    }
    static CompoundTag data(Container box) {
        return box instanceof MinecartChest cart?cart.getPersistentData():((RandomizableContainerBlockEntity)box).getPersistentData();
    }
    static String kind(Container box) {
        if(box instanceof MinecartChest)return "cart";
        var s=((RandomizableContainerBlockEntity)box).getBlockState();
        if(s.is(Blocks.CHEST))return "chest";
        if(s.is(Blocks.TRAPPED_CHEST))return "trapped";
        if(s.is(Blocks.BARREL))return "barrel";
        if(s.is(Blocks.HOPPER) && box.getClass()==net.minecraft.world.level.block.entity.HopperBlockEntity.class)return "hopper";
        if(s.is(Blocks.DROPPER) && box.getClass()==net.minecraft.world.level.block.entity.DropperBlockEntity.class)return "dropper";
        if(!EngineerLoot.CLASS.equals(box.getClass().getName()))return "unsupported";
        return EngineerLoot.kind(box.getClass().getName(),Objects.toString(ForgeRegistries.BLOCKS.getKey(s.getBlock()),""));
    }
    static boolean hasMark(Container box) {
        var n=box instanceof MinecartChest cart?cart.saveWithoutId(new CompoundTag()):
            ((RandomizableContainerBlockEntity)box).saveWithoutMetadata();
        return n.getCompound("ForgeData").contains(ExteriorLedger.MARK);
    }
    static UUID ticket(Container box) {
        var n=data(box);
        if(n.contains(ExteriorLedger.MARK))return n.hasUUID(ExteriorLedger.MARK)?n.getUUID(ExteriorLedger.MARK):null;
        return n.hasUUID(DetachedSites.MARK)?n.getUUID(DetachedSites.MARK):null;
    }
    static void mark(Container box,ServerLevel level,UUID id) {
        data(box).remove(DetachedSites.MARK);
        if(id==null)data(box).remove(ExteriorLedger.MARK);else data(box).putUUID(ExteriorLedger.MARK,id);
        // setChanged() would notify comparators and could consume the unopened table during enrolment.
        if(box instanceof RandomizableContainerBlockEntity block)level.getChunkAt(block.getBlockPos()).setUnsaved(true);
    }
    static ExteriorLedger read(ServerLevel level) {
        return level.getDataStorage().get(ExteriorLedger::load,ExteriorLedger.NAME);
    }
    static ExteriorLedger createLedger(ServerLevel level) {
        var root=level.getServer().getWorldPath(LevelResource.ROOT);
        ExteriorLedger.requireNew(net.minecraft.world.level.dimension.DimensionType.getStorageFolder(level.dimension(),root));
        return level.getDataStorage().computeIfAbsent(ExteriorLedger::load,ExteriorLedger::new,ExteriorLedger.NAME);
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
    static String probeOwner(ServerLevel level,RandomizableContainerBlockEntity box) {
        var saved=box.saveWithoutMetadata();
        var site=new Site(level.dimension().location().toString(),key(box),kind(box),saved.getString("LootTable"),saved.getLong("LootTableSeed"));
        var ledger=site.rule()==null?null:read(level);
        var entry=ledger==null?null:ledger.get(site.key());
        if(entry==null || !entry.ready(site,ticket(box)))
            throw new IllegalArgumentException("需要先登记外部试验，双箱两半必须是同组未使用箱位");
        return entry.mode.name()+(entry.pool==null?"":"/"+entry.pool.id);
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
        if(vehicle) {
            var found=Cargo.account(level,site.key());
            if(found!=null) {
                ledger=found.ledger();existing=found.entry();
                if(Cargo.match(ledger,existing.site.host(),site,ticket(box))!=null)site=existing.site;
            }
        }
        if(op.equals("inspect")) {
            String pending=table.isEmpty()?"无待填充箱表":table+" "+(site.rule()==null?"范围外":site.rule().profile());
            if(RoomOrigin.source(site)) {
                try {
                    var proof=RoomOrigin.read((RandomizableContainerBlockEntity)box);
                    pending+=proof.owns(site)?" 怪物房生成记录 "+proof.boxes().size()+" 箱，整组仍需 preview":" 位置或种子已变化";
                } catch(IllegalArgumentException missing){pending+=" 无可用怪物房凭据，仅逐箱";}
            }
            return host+" "+pending+" / "+(existing==null?"未登记":existing.site.host()+" "+existing.summary());
        }
        if(site.rule()==null)throw new IllegalArgumentException("箱表已用、容器类型不符或不属于当前维度试点");
        if(op.equals("cancel")) {
            if(existing==null)throw new IllegalArgumentException("未登记");
            ledger.cancel(site,ticket(box));mark(box,level,null);return "已撤销未使用的试验登记";
        }
        if(existing!=null || hasMark(box))throw new IllegalStateException("已有记录或残留标记，拒绝重复签发");
        var mode=Mode.valueOf(op.toUpperCase(Locale.ROOT));
        if(ledger==null)ledger=createLedger(level);
        var entry=ledger.arm(site,mode);mark(box,level,entry.ticket);
        return entry.summary()+"，尚未开箱。双箱按物理箱位分别登记";
    }

    static int cost(String id,ItemStack stack) {
        if(stack.hasTag() && stack.getTag().contains("BlockEntityTag"))return 0;
        if(id.equals("apotheosis:gem"))return Math.max(0,GemFill.price(stack))*36;
        return equipmentOrItemCost(id,stack.getTag(),GoodsFill::treasure);
    }

    // Single-box and grouped fills share this full price. A proven conversion splits
    // it into original + delta, while an appended item consumes its full value once.
    static int equipmentOrItemCost(String id,CompoundTag tag,java.util.function.Predicate<String> treasure) {
        if(tag!=null && tag.contains("BlockEntityTag"))return 0;
        String rarity=tag==null?"":tag.getCompound("affix_data").getString("rarity");
        int rank=ExteriorStructure.rank(rarity);
        var quote=GoodsFill.quote(5,id,tag,true,treasure,rank<0);
        if(quote==Offer.BLOCK)return 0;
        int plain=Math.max(ExteriorBudget.price(id),quote.price());
        if(rank<0 || plain==0)return plain;
        return Math.addExact(plain,ExteriorStructure.premium36(rank));
    }
    static int dynamicCharge(Source source,int rank,int plain,int total) {
        int premium=ExteriorStructure.premium36(rank);
        return switch(source) {
            case CONVERSION -> Math.max(total-plain,premium);
            case EXTRA -> Math.max(total,plain+premium);
            default -> throw new IllegalArgumentException("Not an equipment change");
        };
    }

    static boolean observes(Container box,LootTable table,long seed,LootContext ctx) {
        if(!(box instanceof RandomizableContainerBlockEntity || box instanceof MinecartChest)
                || !ctx.getLevel().getServer().isSameThread() || table.getLootTableId()==null)return false;
        return Cargo.resolve(ctx.getLevel(),box,table.getLootTableId().toString(),seed)!=null;
    }
    private boolean prepare(ServerLevel level,List<ItemStack> generated,Site site,UUID token,boolean player,ApoTrace trace) {
        if(generated.size()>512)return false;
        var rows=new ArrayList<Row>();
        var indices=new ArrayList<Integer>();
        var originals=new ArrayList<ItemStack>();
        boolean city=entry.pool!=null && !CityReward.child(site.table()).isEmpty();
        var high=new BitSet();
        var delta=trace==null?null:trace.raw.delta(generated);
        boolean known=true;
        int ambiguous=0;
        for(int i=0;i<generated.size();i++) {
            var stack=generated.get(i);
            if(stack.isEmpty())continue;
            var key=ForgeRegistries.ITEMS.getKey(stack.getItem());
            if(key==null || stack.getCount()>64)return false;
            String id=key.toString();
            int floor=entry.foundry==null?EngineerLoot.price(site.table(),id):FoundryBudget.floor(id);
            int price=Math.max(cost(id,stack),floor),bonus=0,rank=-1;
            var source=Source.BASE;
            if(CityReward.personal(site.table(),player,id))protect.add(id);
            var change=trace==null || entry.pool==null?null:trace.claim(generated,stack);
            if(city && trace!=null && trace.raw.match(generated,stack,change)) {
                high.set(rows.size());
                if(id.equals(CityReward.DUST) && price==0)known=false;
            }
            if(change!=null) {
                rank=ExteriorStructure.rank(ApoTrace.rarity(stack));
                if(change.source()==Source.CONVERSION) {
                    int original=Math.max(cost(id,change.base()),floor);
                    bonus=dynamicCharge(change.source(),rank,original,price);
                    price=original;source=Source.CONVERSION;
                } else if(change.source()==Source.EXTRA) {
                    int plain=Math.max(ExteriorBudget.price(id),dev.expedition.bridge.domain.BuildingBudget.quote(5,id,0,false,null,true).price());
                    if(entry.foundry!=null)plain=Math.max(plain,floor);
                    bonus=dynamicCharge(change.source(),rank,plain,price);price=0;source=Source.EXTRA;
                    if(plain==0)ambiguous++;
                } else if(price>0 && id.equals("apotheosis:gem")) {
                    bonus=price;price=0;source=Source.GEM;
                } else ambiguous++;
            } else if(entry.pool!=null && !ApoTrace.rarity(stack).isEmpty())ambiguous++;
            if(price+bonus>720*36)return false;
            rows.add(new Row(id,stack.getCount(),price,source,rank,bonus));
            originals.add(source==Source.CONVERSION?change.base():null);
            indices.add(i);
        }
        ExteriorBudget.Plan plan;
        boolean[] grants;
        var window=CityReward.Window.NONE;
        var guaranteed=EngineerLoot.protectedIds(site.table(),protect);
        if(entry.pool==null) {
            plan=ExteriorBudget.plan(site.rule(),rows.stream().map(row->new ExteriorBudget.Line(row.id(),row.base36(),row.count())).toList(),null,guaranteed);
            if(!ledger.hold(site,token,plan,player))return false;
            grants=new boolean[rows.size()];
        } else {
            var room=entry.pool.available(entry);
            if(city && known && delta!=null && trace.raw.complete())
                window=CityReward.plan(site.table(),entry.risk,room.total(),rows,high);
            var result=entry.foundry==null?ExteriorStructure.decide(entry.risk,room.total(),room.dynamic(),rows,window,guaranteed)
                    :ExteriorStructure.foundry(entry.risk,room.total(),room.dynamic(),rows,entry.foundry,guaranteed);
            int issues=trace==null?1:trace.unresolved();
            if(!ledger.hold(site,token,room,result,Math.min(512,ambiguous+issues),player))return false;
            plan=result.plan();grants=result.bonus();
        }
        entry.priceGaps=PriceGaps.capture(rows,plan.unknown());
        entry.sources=SourceReceipt.capture(level.dimension().location().toString(),city,delta,window,high,rows,protect,plan.keep());
        if(!(container instanceof OverflowProbe.Trial))mark(container,level,null);
        for(int i=0;i<container.getContainerSize();i++)if(container.getItem(i).isEmpty())empty.set(i);
        for(int i=rows.size()-1;i>=0;i--) {
            var row=rows.get(i);
            int n=entry.mode==Mode.SURVEY?row.count():plan.keep()[i],index=indices.get(i);
            if(n==0){generated.remove(index);continue;}
            boolean allow=entry.mode==Mode.SURVEY || grants[i];
            int bonus=allow?row.bonus36():0;
            var original=originals.get(i);
            boolean restore=original!=null && !allow;
            if(restore || n!=row.count())generated.set(index,(restore?original:generated.get(index)).copyWithCount(n));
            if(protect.contains(row.id()))personal.set(offers.size());
            if(window.maxima()!=null && high.get(i) && row.id().equals(CityReward.DUST))dust.set(offers.size());
            offers.add(new GoodsFill.Portion<>(generated.get(index).copy(),new Offer(Group.BULK,row.base36()+bonus,0,0,false),n));
            premiums.add(bonus);
        }
        return true;
    }

    public static void before(Container box,LootTable table,long seed,LootContext ctx,List<ItemStack> generated) {
        var level=ctx.getLevel();
        if(box instanceof OverflowProbe.Trial trial){
            trial.verifyInput(table,seed,ctx,generated);
            var roll=new ExteriorFill(trial.ledger,trial.entry,box);
            if(!roll.prepare(level,generated,trial.entry.site,trial.entry.ticket,true,null))
                throw new IllegalStateException("试验物品无法进入原结算过程");
            ((Scope)(Object)ctx).expedition$exterior(roll);
            return;
        }
        if(!(box instanceof RandomizableContainerBlockEntity || box instanceof MinecartChest)
                || !level.getServer().isSameThread() || table.getLootTableId()==null)return;
        String id=table.getLootTableId().toString();
        var binding=Cargo.resolve(level,box,id,seed);
        if(binding==null)return;
        var ledger=binding.ledger();
        var entry=binding.entry();
        if(box instanceof MinecartChest cart) {
            if(cart.level()!=level || cart.getLootTable()!=null || level.getEntity(cart.getUUID())!=cart)return;
        } else {
            var block=(RandomizableContainerBlockEntity)box;
            if(block.getLevel()!=level || !level.hasChunkAt(block.getBlockPos()) || block.saveWithoutMetadata().contains("LootTable"))return;
            if((block.isRemoved() || level.getBlockEntity(block.getBlockPos())!=block) && !CrateAccess.dropping(block))return;
        }
        var site=binding.site();
        if(box.getContainerSize()!=EngineerLoot.slots(site.kind()))return;
        UUID token=binding.token();
        try {DevelopmentWorldGate.require(level.getServer().getWorldPath(LevelResource.ROOT));}
        catch(Exception e){ExpeditionBridge.LOGGER.warn("Exterior pilot marker unavailable, preserving native fill");return;}
        var roll=new ExteriorFill(ledger,entry,box);
        var trace=ApoTrace.detach(ctx);
        if(roll.prepare(level,generated,site,token,ctx.getParamOrNull(LootContextParams.THIS_ENTITY) instanceof Player,trace))
            ((Scope)(Object)ctx).expedition$exterior(roll);
        else ExpeditionBridge.LOGGER.warn("Exterior pilot skipped unsupported roll {}",id);
    }
    public static void prioritize(Container box,LootContext ctx,List<ItemStack> generated,int slots) {
        var roll=((Scope)(Object)ctx).expedition$exterior();
        if(roll==null || roll.container!=box || roll.protect.isEmpty())return;
        CityReward.overflow(generated,slots,roll.entry.mode==Mode.SETTLE,roll.protect,
                stack->Objects.toString(ForgeRegistries.ITEMS.getKey(stack.getItem()),""));
        if(roll.entry.mode==Mode.SETTLE && slots>=0 && slots==roll.empty.cardinality() && slots<generated.size()){
            roll.shuffled=generated;roll.capacity=slots;
        }
    }
    public static void overflow(Container box,LootContext ctx){
        var roll=((Scope)(Object)ctx).expedition$exterior();
        if(roll!=null && roll.container==box && roll.shuffled!=null)roll.overfull=true;
    }
    private PersonalParcel reserve(LootContext ctx,int[] counts){
        if(!overfull)return null;
        UUID owner;
        if(container instanceof OverflowProbe.Trial trial)owner=trial.owner;
        else if(ctx.getParamOrNull(LootContextParams.THIS_ENTITY) instanceof ServerPlayer player
                && player.serverLevel()==ctx.getLevel() && !(player instanceof net.minecraftforge.common.util.FakePlayer)
                && ctx.getLevel().getServer().getPlayerList().getPlayer(player.getUUID())==player)owner=player.getUUID();
        else return null;
        var missing=new ArrayList<PersonalParcel.Part<ItemStack>>();
        for(int i=personal.nextSetBit(0);i>=0;i=personal.nextSetBit(i+1)){
            var row=offers.get(i);
            if(row.count()==counts[i])continue;
            if(premiums.get(i)!=0)return null;
            missing.add(new PersonalParcel.Part<>(row.stack(),row.count()-counts[i],row.offer().price()));
        }
        if(missing.isEmpty())return null;
        var tail=new ArrayList<PersonalParcel.Part<ItemStack>>();
        for(int i=capacity;i<shuffled.size();i++){
            var s=shuffled.get(i);
            if(!s.isEmpty() && protect.contains(Objects.toString(ForgeRegistries.ITEMS.getKey(s.getItem()),"")))
                tail.add(new PersonalParcel.Part<>(s,s.getCount(),0));
        }
        int debit=PersonalParcel.match(missing,tail,ItemStack::isSameItemSameTags);
        if(debit<0)return null;
        var payload=new net.minecraft.nbt.ListTag();
        for(var part:tail)payload.add(part.key().serializeNBT());
        return PersonalParcel.reserve(owner,entry.site.table(),payload,entry.sources.missingPersonal(),debit);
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
        int[] counts=new int[roll.offers.size()];
        int actual=GoodsFill.delivered(roll.offers,slots,ItemStack::isSameItemSameTags,counts).units();
        int bonus=0,gifts=0,stars=0;
        for(int i=0;i<counts.length;i++) {
            bonus+=counts[i]*roll.premiums.get(i);
            if(roll.personal.get(i))gifts+=counts[i];
            if(roll.dust.get(i))stars+=counts[i];
        }
        roll.entry.sources.delivered(roll.entry.mode,gifts,stars);
        PersonalParcel parcel=null;
        if(roll.entry.sources.missingPersonal()>0 && roll.entry.mode==Mode.SETTLE){
            try{parcel=roll.reserve(ctx,counts);}
            catch(RuntimeException invalid){ExpeditionBridge.LOGGER.warn("Unverified exterior personal overflow");}
        }
        roll.ledger.finish(roll.entry,actual,bonus,parcel);
        if(box instanceof OverflowProbe.Trial trial){
            trial.complete(gifts,roll.overfull);
            return;
        }
        TransportProbe.opened(box,roll.entry);
        if(parcel!=null && ctx.getParamOrNull(LootContextParams.THIS_ENTITY) instanceof ServerPlayer player)
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("箱位不足，首取奖励已保留。请留出 "
                    +parcel.slots()+" 个空位后使用 /expedition test recovery claim "+roll.entry.label()));
        MenuWindow.watch(ctx.getParamOrNull(LootContextParams.THIS_ENTITY),box,roll.ledger,roll.entry);
        ExpeditionBridge.LOGGER.info("Exterior pilot {} {}",roll.entry.site.host(),roll.entry.summary());
    }
}
