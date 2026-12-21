package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import dev.expedition.bridge.domain.CityReward;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.functions.SetNbtFunction;
import net.minecraft.world.level.storage.loot.parameters.*;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;
import static dev.expedition.bridge.content.wda.ExteriorLedger.*;
import static dev.expedition.bridge.content.wda.ParcelTransfer.Outcome.*;

/** Runs the real loot fill and delivery code with throwaway containers, ledgers and recipients only. */
public final class OverflowProbe {
    private OverflowProbe(){}
    private static final String MARK="expedition_overflow_test";
    private static final long SEED=49731861L;
    private static final Map<MinecraftServer,JsonObject> LAST=Collections.synchronizedMap(new WeakHashMap<>());

    static void require(boolean valid,String message){
        if(!valid)throw new IllegalStateException("满箱对照未通过 / "+message);
    }
    public static JsonObject snapshot(MinecraftServer server){
        var r=LAST.get(server);
        return r==null?null:r.deepCopy();
    }

    // This box cannot be attached to a block, screen, hopper, player or live SavedData.
    static final class Trial extends SimpleContainer {
        final UUID owner;
        final ExteriorLedger ledger=new ExteriorLedger();
        final Entry entry;
        private final int free;
        private final ServerLevel level;
        private final LootTable table;
        private final Item bottle;
        private boolean began,ended;
        private int gifts;
        private Trial(ServerLevel level,UUID owner,Mode mode,int free,Item bottle){
            super(27);
            this.level=level;this.owner=owner;this.free=free;this.bottle=bottle;
            entry=ledger.arm(new Site("minecraft:overworld","b:0","chest",RoomOrigin.ROOT,SEED),mode);
            for(int i=0;i<27-free;i++)setItem(i,new ItemStack(Items.STONE,i+1));
            var builder=LootTable.lootTable().setParamSet(LootContextParamSets.CHEST);
            for(int part=1;part<=3;part++){
                var tag=new CompoundTag();tag.putInt(MARK,part);
                builder.withPool(LootPool.lootPool().name("probe_"+part)
                        .add(LootItem.lootTableItem(part==3?Items.BREAD:bottle).apply(SetNbtFunction.setTag(tag))));
            }
            table=builder.build();
            table.setLootTableId(Objects.requireNonNull(ResourceLocation.tryParse("expedition_bridge:probe/overflow")));
        }
        private int bit(ItemStack stack){
            int part=stack.hasTag()?stack.getTag().getInt(MARK):0;
            require(part>=1 && part<=3 && stack.getCount()==1 && stack.is(part==3?Items.BREAD:bottle),"原物标签或数量改变");
            return 1<<(part-1);
        }
        void verifyInput(LootTable origin,long seed,LootContext context,List<ItemStack> items){
            require(!began && origin==table && seed==SEED && context.getLevel()==level
                    && level.getServer().isSameThread() && context.getParamOrNull(LootContextParams.THIS_ENTITY)==null,
                    "实例或抽取上下文变化");
            int bits=0;
            for(var stack:items)bits|=bit(stack);
            require(items.size()==3 && bits==7,"试验表被其他修饰器改写");
            began=true;
        }
        void complete(int paid,boolean overfull){
            require(began && !ended && overfull==(entry.mode==Mode.SETTLE && free<3),"溢出分支与空位不符");
            gifts=paid;ended=true;
        }
        private JsonObject run(){
            // No THIS_ENTITY and no vanilla table ID: do not trigger personal discovery flags.
            var params=new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN,net.minecraft.world.phys.Vec3.ZERO)
                    .create(LootContextParamSets.CHEST);
            table.fill(this,params,SEED);
            require(ended,"未观察到原版填箱返回");
            for(int i=0;i<27-free;i++)require(getItem(i).is(Items.STONE) && getItem(i).getCount()==i+1,"占位物被覆盖");
            int bits=0;
            for(int i=27-free;i<27;i++)bits|=bit(getItem(i));
            int accepted=Math.min(2,free),saved=entry.mode==Mode.SETTLE?2-accepted:0;
            require(Integer.bitCount(bits)==free && Integer.bitCount(bits&3)==accepted && gifts==accepted,"实际入槽不符");
            var p=entry.parcel;
            require((p==null)==(saved==0),"出现多余暂存或未保留原物");
            if(p!=null){
                var stacks=p.contents(owner);
                require(stacks.size()==saved && p.count==saved && p.status()==PersonalParcel.Status.READY,"暂存数量不符");
                for(int i=0;i<stacks.size();i++){
                    int next=bit(ItemStack.of(stacks.getCompound(i).copy()));
                    require((next&3)!=0 && (bits&next)==0,"原物重复或普通奖励进入暂存");
                    bits|=next;
                }
            }
            if(entry.mode==Mode.SETTLE)require((bits&3)==3,"原物丢失");
            var result=new JsonObject();result.addProperty("mode",entry.mode.name());
            result.addProperty("free",free);result.addProperty("inBox",gifts);result.addProperty("retained",saved);
            result.addProperty("retained36",p==null?0:p.debit);
            result.addProperty("paid36",entry.report().get("paid36").getAsInt());
            return result;
        }
    }
    private static ExteriorLedger reload(ExteriorLedger ledger){
        return ExteriorLedger.load(ledger.save(new CompoundTag()));
    }
    private static void actor(ServerPlayer p,MinecraftServer server){
        require(server.getPlayerList().getPlayer(p.getUUID())==p && p.isAlive() && !p.hasDisconnected() && !p.isRemoved()
                && !(p instanceof net.minecraftforge.common.util.FakePlayer),"需要在线玩家");
    }
    public static String run(ServerPlayer player,ServerPlayer peer)throws Exception{
        var level=player.serverLevel();var server=level.getServer();
        DevelopmentWorldGate.require(server.getWorldPath(LevelResource.ROOT));
        require(server.isSameThread() && player.hasPermissions(4) && level.dimension()==Level.OVERWORLD,"请在主世界由管理员执行");
        actor(player,server);
        LAST.remove(server);
        if(peer!=null){
            actor(peer,server);require(!player.getUUID().equals(peer.getUUID()),"需另一位在线玩家");
        }
        var other=peer==null?UUID.randomUUID():peer.getUUID();
        var bottle=ForgeRegistries.ITEMS.getValue(Objects.requireNonNull(ResourceLocation.tryParse(CityReward.BOTTLE)));
        require(bottle!=null && bottle!=Items.AIR && CityReward.BOTTLE.equals(String.valueOf(ForgeRegistries.ITEMS.getKey(bottle))),
                "缺少试验所需的神秘遗物物品");
        var result=new JsonObject();result.addProperty("schema",1);result.addProperty("scope","isolated_inventory_only");
        result.addProperty("actors",peer==null?"synthetic_peer":"online_pair");
        var cases=new JsonArray();
        var full=new Trial(level,player.getUUID(),Mode.SETTLE,0,bottle);
        cases.add(full.run());
        cases.add(new Trial(level,player.getUUID(),Mode.SETTLE,1,bottle).run());
        cases.add(new Trial(level,player.getUUID(),Mode.SETTLE,3,bottle).run());
        cases.add(new Trial(level,player.getUUID(),Mode.SURVEY,0,bottle).run());
        result.add("cases",cases);
        var second=new Trial(level,other,Mode.SETTLE,0,bottle);
        require(cases.get(0).equals(second.run()),"两人初始对照不一致");
        var matrix=new JsonArray();
        matrix.add(collect(full,other));matrix.add(collect(second,player.getUUID()));
        result.add("claims",matrix);
        result.add("routes",InventoryProbe.run());
        result.addProperty("tick",server.getTickCount());
        LAST.put(server,result);
        return "满箱对照已完成，四组填箱与双向领取均已核对。"+(peer==null?"第二身份为模拟。":"使用两名在线玩家的身份。")
                +"只使用临时库存，请在退出前执行 /expedition audit snapshot";
    }
    private static JsonObject collect(Trial trial,UUID other){
        var ledger=reload(trial.ledger);var entry=ledger.get(trial.entry.site.key());
        var payload=entry.parcel.contents(trial.owner);
        var bag=new ArrayList<ItemStack>();
        for(int i=0;i<36;i++)bag.add(new ItemStack(Items.STONE,i+1));
        var data=new CompoundTag();
        var target=ParcelTransfer.inventory(trial.owner,data,bag,bag::set,()->true);
        var foreign=new ArrayList<>(Collections.nCopies(36,ItemStack.EMPTY));var foreignJournal=new CompoundTag();
        var outsider=ParcelTransfer.inventory(other,foreignJournal,foreign,foreign::set,()->true);
        require(ParcelTransfer.collect(ledger,entry,outsider)==DENIED,"异主领取");
        require(ParcelTransfer.collect(ledger,entry,target)==FULL,"满背包误发");
        bag.set(35,ItemStack.EMPTY);
        require(ParcelTransfer.collect(ledger,entry,target)==FULL && data.isEmpty() && bag.get(35).isEmpty(),"单格误发");
        bag.set(0,ItemStack.EMPTY);
        int balance=entry.headroom();
        require(ParcelTransfer.collect(ledger,entry,target)==PAID && balance==entry.headroom(),"暂存未送达或重复扣款");
        require(payload.getCompound(0).equals(bag.get(0).serializeNBT())
                && payload.getCompound(1).equals(bag.get(35).serializeNBT()),"领取原物有变化");
        for(int i=1;i<35;i++)require(bag.get(i).is(Items.STONE) && bag.get(i).getCount()==i+1,"背包原物被改写");
        var reloaded=reload(ledger);
        require(ParcelTransfer.collect(reloaded,reloaded.get(entry.site.key()),target)==CLOSED,"重载后重复发放");
        require(ParcelTransfer.collect(trial.ledger,trial.entry,target)==STAMPED,"旧账本未被拦截");
        require(ExteriorRecovery.reconcile(data,trial.entry,trial.owner)
                && trial.entry.parcel.status()==PersonalParcel.Status.CLAIMED,"反向对账失败");
        require(ParcelTransfer.collect(trial.ledger,trial.entry,outsider)==DENIED && foreignJournal.isEmpty()
                && foreign.stream().allMatch(ItemStack::isEmpty),"他人库存被修改");
        var result=new JsonObject();result.addProperty("foreignDenied",true);result.addProperty("fullDenied",true);
        result.addProperty("oneDenied",true);result.addProperty("paid",payload.size());
        result.addProperty("replayBlocked",true);result.addProperty("reconciled",true);
        return result;
    }
}
