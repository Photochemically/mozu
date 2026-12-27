package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.*;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;
import java.io.IOException;
import java.util.*;

/** Only the reviewed 15% pocket profile can run in a full v11 session. Other pilots require a development world. */
public final class TechSupplyPilot {
    record Profiles(TechSupplies.Rules legacy,MonasterySupplies monastery,GemBudget.Rules gems,boolean extended,
                    StructureMaterials.Rules materials,boolean growth) {
        Profiles(TechSupplies.Rules legacy,MonasterySupplies monastery,GemBudget.Rules gems,boolean extended,
                 StructureMaterials.Rules materials) {this(legacy,monastery,gems,extended,materials,false);}
        Profiles(TechSupplies.Rules legacy,MonasterySupplies monastery,GemBudget.Rules gems,boolean extended) {
            this(legacy,monastery,gems,extended,null);
        }
        Profiles(TechSupplies.Rules legacy,MonasterySupplies monastery,GemBudget.Rules gems){this(legacy,monastery,gems,false);}
        Profiles {
            if(extended && (gems==null || !gems.settlement()))throw new IllegalArgumentException("Missing settlement");
            if(growth && !extended)throw new IllegalArgumentException("Missing tier pilot");
            if(materials!=null && !extended)throw new IllegalArgumentException("Structure materials require tiers");
        }
        Profiles(TechSupplies.Rules legacy,MonasterySupplies monastery){this(legacy,monastery,null);}
        boolean tracksGems(String target){return gems!=null && (GemBudget.supports(target) || extended && TierCatalog.supports(target));}
        boolean replaces(String target,int tier){return monastery!=null && MonasterySupplies.applies(target,tier);}
        boolean enabled(String target,int tier){return tracksGems(target) || supplies(target,tier);}
        boolean supplies(String target,int tier){
            return replaces(target,tier) || (legacy!=null && legacy.cap(target,tier)>0);
        }
    }
    static GemBudget.Rules budget(JsonElement gems,JsonElement settlement) {
        return budget(gems,settlement,null);
    }
    static GemBudget.Rules budget(JsonElement gems,JsonElement settlement,JsonElement tiers) {
        if(tiers!=null) {
            var catalog=GemBudget.read(tiers.getAsJsonObject());
            var prior=budget(gems,settlement);
            if(prior!=null && prior.percent()!=catalog.percent())throw new IllegalArgumentException("Conflicting tier shares");
            return new GemBudget.Rules(catalog.percent(),true);
        }
        var legacy=gems==null?null:GemBudget.read(gems.getAsJsonObject());
        if(settlement==null)return legacy;
        var shared=GemBudget.read(settlement.getAsJsonObject());
        if(legacy!=null && !legacy.equals(shared))throw new IllegalArgumentException("Conflicting gem shares");
        return new GemBudget.Rules(shared.percent(),true);
    }
    private static volatile Profiles active;
    private static volatile Profiles release;
    static boolean tierOnly(Profiles rules,int resourceCount) {
        return resourceCount==1 && rules!=null && rules.extended() && rules.gems().percent()==15
                && rules.legacy()==null && rules.monastery()==null && rules.materials()==null && !rules.growth();
    }
    public static boolean releaseStock(String target) {
        var rules=release;
        return rules!=null && rules==active && rules.tracksGems(target);
    }
    static boolean releaseSession(net.minecraft.server.MinecraftServer server) {
        return release!=null && release==active && dev.expedition.bridge.worldgen.TowerRouting.releaseSession(server);
    }
    // Only the signed field crate path shares this capability. Exterior automation stays development-only.
    static void requireAccess(net.minecraft.server.MinecraftServer server,boolean pocket) throws IOException {
        if(pocket && releaseSession(server))return;
        DevelopmentWorldGate.require(server.getWorldPath(LevelResource.ROOT));
    }
    public static final class Events {
        @SubscribeEvent public void reload(AddReloadListenerEvent event) {
            event.addListener(new SimpleJsonResourceReloadListener(new Gson(),"expedition_tech") {
                @Override protected void apply(Map<ResourceLocation,JsonElement> resources,ResourceManager manager,ProfilerFiller profiler) {
                    var config=resources.get(ResourceLocation.parse("expedition_bridge:pilot"));
                    var monastery=resources.get(ResourceLocation.parse("expedition_bridge:monastery"));
                    var gems=resources.get(ResourceLocation.parse("expedition_bridge:gems"));
                    var settlement=resources.get(ResourceLocation.parse("expedition_bridge:settlement"));
                    var tiers=resources.get(ResourceLocation.parse("expedition_bridge:tiers"));
                    boolean growth=GrowthFloor.enabled(resources.get(ResourceLocation.parse("expedition_bridge:growth")),tiers!=null);
                    var survey=resources.get(ResourceLocation.parse("expedition_bridge:material_survey"));
                    var settle=resources.get(ResourceLocation.parse("expedition_bridge:material_settle"));
                    var harvest=resources.get(ResourceLocation.parse("expedition_bridge:material_harvest"));
                    var materials=materialPolicy(survey,settle,harvest);
                    active=config==null && monastery==null && gems==null && settlement==null && tiers==null && materials==null?null:new Profiles(
                            config==null?null:TechSupplies.read(config.getAsJsonObject()),
                            monastery==null?null:MonasterySupplies.read(monastery.getAsJsonObject()),
                            budget(gems,settlement,tiers),tiers!=null,materials,growth);
                    release=tierOnly(active,resources.size())?active:null;
                }
            });
        }
        @SubscribeEvent public void stop(ServerStoppedEvent event){release=null;active=null;}
    }

    static StructureMaterials.Rules materialPolicy(JsonElement survey,JsonElement settle,JsonElement harvest) {
        var base=materialPolicy(survey,settle);
        if(harvest==null)return base;
        int share=HarvestBudget.percent(harvest.getAsJsonObject());
        // An overlay may remain enabled while switching between the two mutually exclusive trial packs.
        if(base==null)return null;
        return new StructureMaterials.Rules(base.settle(),base.percent(),share);
    }
    static StructureMaterials.Rules materialPolicy(JsonElement survey,JsonElement settle) {
        if(survey==null && settle==null)return null;
        if(survey!=null && settle!=null)throw new IllegalArgumentException("Conflicting material packs");
        var policy=StructureMaterials.Rules.read((survey!=null?survey:settle).getAsJsonObject());
        if(policy.settle()!=(settle!=null))throw new IllegalArgumentException("Wrong material pack mode");
        return policy;
    }
    private final PortalRecord portal;
    private final Profiles rules;
    private final boolean monastery,supplement;
    private final GemLedger.Account gems;
    GemLedger.Account fieldAccount(){return rules.extended()?gems:null;}
    final MaterialCapture materials;
    final SiteStock stock;
    private final Map<Long,Set<BlockPos>> gemSites=new HashMap<>();
    private final Set<BlockPos> writes=new HashSet<>();
    private final List<TechSupplies.Site> sites=new ArrayList<>();
    private List<TechSupplies.Award> awards=List.of();
    private final Map<TechSupplies.Site,MonasterySupplies.Reservation> quotes=new HashMap<>();
    private int stamped;

    private TechSupplyPilot(PortalRecord portal,Profiles rules){
        this.portal=portal;
        this.rules=rules;
        this.supplement=rules.supplies(portal.structureId(),portal.effectiveTier());
        this.monastery=rules.replaces(portal.structureId(),portal.effectiveTier());
        this.gems=rules.tracksGems(portal.structureId())?new GemLedger.Account(portal,rules.gems()):null;
        if(rules.growth()&&gems!=null&&gems.tier>=3)gems.enableFloor();
        this.stock=gems!=null && ExternalLoot.supports(gems.target)?new SiteStock(gems):null;
        this.materials=stock==null && gems!=null && rules.materials()!=null?new MaterialCapture(rules.materials(),portal.structureId()):null;
    }

    static void requireTierStock(net.minecraft.server.MinecraftServer server,String target) {
        var profile=active;
        if(profile==null||!profile.extended()||!profile.tracksGems(target))
            throw new IllegalStateException("This structure requires the tier settlement pilot before reservation");
        try{requireAccess(server,true);}
        catch(IOException ex){throw new java.io.UncheckedIOException(ex);}
    }

    static TechSupplyPilot begin(ServerLevel level,PortalRecord portal,String target) {
        var rules=active;
        if(rules==null || !TechClaim.matches(portal,target,PortalRecord.Phase.GENERATING)
                || !rules.enabled(target,portal.effectiveTier())
                || !TechSupplies.DIMENSION.equals(level.dimension().location().toString()))return null;
        try {requireAccess(level.getServer(),true);}
        catch(IOException | RuntimeException invalid) {
            ExpeditionBridge.LOGGER.warn("Tech supply pilot ignored outside a marked development world");
            return null;
        }
        return new TechSupplyPilot(portal,rules);
    }

    void placed(BlockPos pos){
        if(supplement)writes.add(pos.immutable());
        if(gems!=null)gemSites.computeIfAbsent(net.minecraft.world.level.ChunkPos.asLong(pos),k->new LinkedHashSet<>()).add(pos.immutable());
    }

    // Only positions written by this native placement. The existing chunk passes keep both reads local.
    void observe(LevelChunk chunk) {
        if(materials!=null)materials.placed(chunk);
        for(var pos:writes) {
            var box=container(chunk,pos);
            if(box==null)continue;
            var table=box.saveWithoutMetadata().getString("LootTable");
            if(monastery?MonasterySupplies.observes(table):TechSupplies.eligible(portal.structureId(),table))
                sites.add(new TechSupplies.Site(pos.getX(),pos.getY(),pos.getZ(),table));
        }
        writes.clear();
    }

    void plan() {
        if(!supplement)return;
        if(monastery) {
            var plan=rules.monastery().plan(portal.effectiveTier(),portal.seed(),sites);
            for(var quote:plan)quotes.put(quote.award().site(),quote);
            awards=plan.stream().map(MonasterySupplies.Reservation::award).toList();
            var counts=sites.stream().distinct().collect(java.util.stream.Collectors.groupingBy(
                    TechSupplies.Site::table,TreeMap::new,java.util.stream.Collectors.counting()));
            ExpeditionBridge.LOGGER.info("Monastery supply {} tier {} sources {} funded {} bonus36={}",
                    portal.id(),portal.effectiveTier(),counts,plan.size(),plan.stream()
                            .mapToInt(MonasterySupplies.Reservation::cost).sum());
        } else {
            awards=rules.legacy().plan(portal.structureId(),portal.effectiveTier(),portal.seed(),sites);
            ExpeditionBridge.LOGGER.info("Tech supply pilot {} tier {} eligible {} selected {}",
                    portal.id(),portal.effectiveTier(),sites.size(),awards.size());
        }
        sites.clear();
    }

    void index(LevelChunk chunk) {
        if(materials!=null)materials.index(chunk);
        if(gems!=null) {
            // Read the actual table after the same-building missing-table repair. No inventory access.
            var positions=gemSites.remove(chunk.getPos().toLong());
            if(positions==null)return;
            for(var pos:positions) {
                if(stock!=null)stock.observe(chunk,pos);
                var box=container(chunk,pos);
                if(box==null || box.isRemoved() || !pos.equals(box.getBlockPos()))continue;
                var saved=box.saveWithoutMetadata();
                var site=new TechSupplies.Site(pos.getX(),pos.getY(),pos.getZ(),saved.getString("LootTable"));
                boolean signed=gems.stamp(portal,site,saved.getLong("LootTableSeed"),box.getPersistentData());
                if(signed)chunk.setUnsaved(true);
                // Report each original half separately. Derive its expected neighbour without loading it.
                var state=box.getBlockState();
                if(signed && state.is(Blocks.CHEST) && state.getValue(ChestBlock.TYPE)==ChestType.SINGLE
                        && TreasureLid.eligible(site.table())){
                    var cover=chunk.getBlockState(pos.above()).getBlock();
                    TreasureLid.record(box.getPersistentData(),site.table(),
                            net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(cover).toString());
                }
                if(state.is(Blocks.CHEST) && state.getValue(ChestBlock.TYPE)!=ChestType.SINGLE) {
                    var peer=pos.relative(ChestBlock.getConnectedDirection(state));
                    if(signed)gems.expectPeer(site,new GemLedger.Position(peer.getX(),peer.getY(),peer.getZ()));
                    ExpeditionBridge.LOGGER.info("Gem pilot half {} at {} side={} expectedPeer={} table={} signed={}",
                            portal.id(),pos,state.getValue(ChestBlock.TYPE),pos.relative(ChestBlock.getConnectedDirection(state)),
                            site.table(),signed);
                }
            }
        }
        for(var award:awards) {
            var s=award.site();var pos=new BlockPos(s.x(),s.y(),s.z());
            if(!chunk.getPos().equals(new net.minecraft.world.level.ChunkPos(pos)))continue;
            var box=container(chunk,pos);
            if(box==null || !box.saveWithoutMetadata().getString("LootTable").equals(s.table()))continue;
            var quote=quotes.get(s);
            if(monastery?TechClaim.reserve(box.getPersistentData(),portal,quote)
                    :TechClaim.stamp(box.getPersistentData(),portal,award)) {
                if(gems!=null) {
                    var data=box.getPersistentData();
                    if(!gems.fund(award)) {
                        data.remove(monastery?TechClaim.MONASTERY:TechClaim.KEY);
                        continue;
                    }
                    TechClaim.source(data).putBoolean("SharedBudget",true);
                }
                chunk.setUnsaved(true);
                stamped++;
                if(monastery)ExpeditionBridge.LOGGER.info("Monastery supply {} reserved {} at {} share36={} bonus36={}",
                        portal.id(),s.table(),pos,quote.allowance(),quote.cost());
                else ExpeditionBridge.LOGGER.info("Tech supply pilot {} reserved {} at {}",portal.id(),s.table(),pos);
            }
        }
    }

    void finish(ServerLevel level) {
        if(materials!=null && !materials.done())throw new IllegalStateException("Incomplete structure settlement");
        if(gems!=null) {
            if(stock!=null)stock.finish();
            boolean registered=GemFill.ledger(level).register(gems);
            if((materials!=null || stock!=null || gems.fieldReady()) && !registered)throw new IllegalStateException("Duplicate structure account");
            ExpeditionBridge.LOGGER.info("Gem pilot {} tier={} sources={} cap={} registered={} settlement={} total36={} target={} reservedSupply={} available36={}",
                    portal.id(),gems.tier,gems.count(),gems.cap,registered,gems.rules.settlement(),gems.totalUnits(),
                    gems.target,gems.bonusPoints(),gems.remainingUnits());
        }
        if(stamped!=awards.size())ExpeditionBridge.LOGGER.warn("Tech supply pilot {} stamped {} of {}. No retries.",
                portal.id(),stamped,awards.size());
    }

    void prepareMaterials() {
        if(materials!=null)materials.plan(portal,gems);
    }

    private static RandomizableContainerBlockEntity container(LevelChunk chunk,BlockPos pos) {
        var state=chunk.getBlockState(pos);
        if(!state.is(Blocks.CHEST) && !state.is(Blocks.TRAPPED_CHEST) && !state.is(Blocks.BARREL))return null;
        return chunk.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity box?box:null;
    }

    // Called after native loot, Forge modifiers and slot distribution. Pinned decisions survive pack removal.
    public static void afterFill(Container container,LootTable table) {
        if(!(container instanceof RandomizableContainerBlockEntity box) || !(box.getLevel() instanceof ServerLevel level)
                || !TechSupplies.DIMENSION.equals(level.dimension().location().toString()) || box.isRemoved())return;
        if(!box.getBlockState().is(Blocks.CHEST) && !box.getBlockState().is(Blocks.BARREL))return;
        if(!level.getServer().isSameThread())return;
        var id=table.getLootTableId();
        // A replaced or missing table ID on a marked box must consume the stale reservation too.
        // Inspect the serialized Forge tag before calling getPersistentData(), which would create
        // an empty persistent tag even on ordinary unmarked chests.
        var saved=box.saveWithoutMetadata();
        if(saved.contains("LootTable") || !TechClaim.marked(saved.getCompound("ForgeData")))return;
        var pos=box.getBlockPos();
        if(!level.hasChunkAt(pos) || level.getBlockEntity(pos)!=box)return;
        var data=box.getPersistentData();
        var owner=TechClaim.owner(TechClaim.source(data));
        boolean combined=TechClaim.source(data).getBoolean("SharedBudget");
        var portal=owner==null?null:ExpeditionSavedData.get(level.getServer()).get(owner);
        var actual=new TechSupplies.Site(pos.getX(),pos.getY(),pos.getZ(),Objects.toString(id,""));
        boolean monastery=data.contains(TechClaim.MONASTERY);
        var quote=monastery?TechClaim.redeem(data,portal,actual):null;
        var award=quote!=null?quote.award():(monastery?null:TechClaim.take(data,portal,actual));
        box.setChanged();
        if(award==null) {
            ExpeditionBridge.LOGGER.warn("Tech supply pilot {} rejected stale or mismatched source at {}",owner,pos);
            return;
        }
        if(combined) {
            boolean paid=GemFill.ledger(level).deliver(portal,award,()->place(box,award,quote,owner));
            ExpeditionBridge.LOGGER.info("Shared supply {} at {} paid={} item={} x{}",owner,pos,paid,award.item(),award.count());
        } else place(box,award,quote,owner);
    }

    private static boolean place(RandomizableContainerBlockEntity box,TechSupplies.Award award,
                                MonasterySupplies.Reservation quote,UUID owner) {
        var pos=box.getBlockPos();
        var item=ForgeRegistries.ITEMS.getValue(ResourceLocation.parse(award.item()));
        if(item==null || item==net.minecraft.world.item.Items.AIR) {
            ExpeditionBridge.LOGGER.warn("Tech supply pilot {} missing material {} at {}",owner,award.item(),pos);
            return false;
        }
        if(quote!=null) {
            var result=MonasterySupplies.settle(quote,box.getContainerSize(),
                    i->Objects.toString(ForgeRegistries.ITEMS.getKey(box.getItem(i).getItem()),""),
                    i->box.getItem(i).getCount());
            if(result.slot()>=0)box.setItem(result.slot(),new ItemStack(item,award.count()));
            ExpeditionBridge.LOGGER.info("Monastery supply {} at {} {} native36={} paid36={} slot={} item={}",
                    owner,pos,result.slot()>=0?"placed":result.outcome(),result.nativeCost(),
                    result.slot()>=0?quote.cost():0,result.slot(),award.item());
            return result.slot()>=0;
        }
        int slot=TechClaim.spareSlot(box.getContainerSize(),i->box.getItem(i).isEmpty());
        if(slot>=0)box.setItem(slot,new ItemStack(item,award.count()));
        ExpeditionBridge.LOGGER.info("Tech supply pilot {} at {} {} x{} slot {} (-1 = full)",owner,pos,award.item(),award.count(),slot);
        return slot>=0;
    }
}
