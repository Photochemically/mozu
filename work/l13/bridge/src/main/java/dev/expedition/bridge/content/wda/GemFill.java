package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;

/** Gem-only v1, or a shared first-fill receipt for explicitly registered v2 buildings. */
public final class GemFill {
    public interface Scope {
        GemFill expedition$gemFill();
        void expedition$gemFill(GemFill value);
    }

    private ItemStack added;
    private boolean ambiguous;
    private GemLedger.Receipt receipt;
    private GoodsFill goods;
    private int quote;
    private GemFill() {}

    public static void appended(LootContext ctx,ItemStack stack) {
        if(stack.isEmpty() || !TechSupplies.DIMENSION.equals(ctx.getLevel().dimension().location().toString()))return;
        var scope=(Scope)(Object)ctx;
        var roll=scope.expedition$gemFill();
        if(roll!=null) {roll.ambiguous=true;return;}
        roll=new GemFill();
        roll.added=stack;
        roll.quote=price(stack);
        scope.expedition$gemFill(roll);
    }

    private static boolean isGem(ItemStack stack) {
        return "apotheosis:gem".equals(Objects.toString(ForgeRegistries.ITEMS.getKey(stack.getItem()),""));
    }

    static int price(ItemStack stack) {
        var tag=stack.getTag();
        if(tag==null || stack.getCount()!=1 ||
                !"apotheosis:gem".equals(Objects.toString(ForgeRegistries.ITEMS.getKey(stack.getItem()),"")))return -1;
        int cost=GemBudget.price(tag.getString("gem"),tag.getCompound("affix_data").getString("rarity"));
        return cost==0?-1:cost;
    }

    static <T> int uniqueIndex(List<T> list,T entry) {
        int index=-1;
        for(int i=0;i<list.size();i++)if(list.get(i)==entry) {
            if(index>=0)return -1;
            index=i;
        }
        return index;
    }

    static GemLedger ledger(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(GemLedger::load,GemLedger::new,GemLedger.NAME);
    }

    /** Never create an empty account book to authorize recovery. Treat unreadable data as unknown. */
    public static boolean clearForRecovery(ServerLevel level,PortalRecord portal){
        var dest=portal.destination();
        if(level==null||dest==null||!dest.dimension().equals(level.dimension().location().toString()))return false;
        var ledger=level.getDataStorage().get(GemLedger::load,GemLedger.NAME);
        if(ledger!=null)return !ledger.conflictsWithRecovery(portal.id(),dest.nativePocketId());
        var root=level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
        var file=net.minecraft.world.level.dimension.DimensionType.getStorageFolder(level.dimension(),root)
                .resolve("data").resolve(GemLedger.NAME+".dat");
        return java.nio.file.Files.notExists(file,java.nio.file.LinkOption.NOFOLLOW_LINKS);
    }

    public static com.google.gson.JsonObject snapshot(net.minecraft.server.MinecraftServer server,PortalRecord portal) {
        var result=new com.google.gson.JsonObject();
        if(portal.destination()==null || !TechSupplies.DIMENSION.equals(portal.destination().dimension())
                || portal.kind()==PortalKind.GOLD || portal.selection()==null
                || (portal.selection().content().provider()!=DungeonSpec.Provider.WDA
                && !ExternalSiteBatch.candidate(portal.selection().content()))) {
            result.addProperty("status","not_applicable");return result;
        }
        for(var level:server.getAllLevels())if(TechSupplies.DIMENSION.equals(level.dimension().location().toString())) {
            var stored=level.getDataStorage().get(GemLedger::load,GemLedger.NAME);
            if(stored!=null) {
                var loot=stored.snapshot(portal);
                MiningCart.observe(loot,level,portal);
                HarvestInspection.append(loot,portal,level);
                HopperTrace.append(loot,portal,level);
                return loot;
            }
            result.addProperty("status","ledger_unavailable");return result;
        }
        result.addProperty("status","dimension_unavailable");return result;
    }

    static boolean careerCrate(RandomizableContainerBlockEntity box){
        return "crate".equals(EngineerLoot.kind(box.getClass().getName(),
                Objects.toString(ForgeRegistries.BLOCKS.getKey(box.getBlockState().getBlock()),"")));
    }

    // Called after all global modifiers, while the unsplit output still has object identity.
    public static void before(Container container,LootTable table,long seed,LootContext ctx,List<ItemStack> generated) {
        if(!(container instanceof RandomizableContainerBlockEntity box)
                || !(box.getLevel() instanceof ServerLevel level) || ctx.getLevel()!=level
                || !level.getServer().isSameThread()
                || !TechSupplies.DIMENSION.equals(level.dimension().location().toString()))return;
        var id=table.getLootTableId();
        if(id==null)return;
        boolean career=EngineerLoot.ROOT.equals(id.toString());
        if(career){
            if(!careerCrate(box))return;
        }else if(!(GemBudget.eligible("dungeons_arise:shiraz_palace",id.toString())
                    || GemBudget.eligible("dungeons_arise:bandit_towers",id.toString()) || TierCatalog.recognizes(id.toString()))
                || !(box.getBlockState().is(Blocks.CHEST) || box.getBlockState().is(Blocks.TRAPPED_CHEST) || box.getBlockState().is(Blocks.BARREL)))return;
        var pos=box.getBlockPos();
        if(!level.hasChunkAt(pos))return;
        var present=level.getBlockEntity(pos);
        if((box.isRemoved()||present!=box) && !(career&&CrateAccess.dropping(box)&&(present==null||present==box)))return;
        var saved=box.saveWithoutMetadata();
        var data=saved.getCompound("ForgeData");
        var source=data.getCompound(GemLedger.MARK);
        if(saved.contains("LootTable") || !source.hasUUID("Portal"))return;
        var owner=source.getUUID("Portal");
        var portal=ExpeditionSavedData.get(level.getServer()).get(owner);
        var site=new TechSupplies.Site(pos.getX(),pos.getY(),pos.getZ(),id.toString());
        if(!owner.equals(GemLedger.marker(data,site,portal)))return;
        var roll=((Scope)(Object)ctx).expedition$gemFill();
        // Native random_gem entries do not go through the global modifier. For these two
        // signed roots choose one affordable original stack across both paths, never re-roll.
        boolean external=career||ExternalLoot.supports(portal.structureId());
        if(external) {
            roll=new GemFill();
            int available=ledger(level).available(owner);
            for(var stack:generated)if(isGem(stack)) {
                int points=price(stack);
                if(points>roll.quote && GemBudget.decide(portal.effectiveTier(),available,points)==GemBudget.Decision.HOLD) {
                    roll.quote=points;
                    roll.added=stack;
                }
            }
        }
        int index=roll==null?-1:uniqueIndex(generated,roll.added);
        int cost=roll==null || (external && roll.added==null)?0:
                (roll.ambiguous || index<0 || price(roll.added)!=roll.quote?-1:roll.quote);
        var claim=ledger(level).open(portal,site,seed,owner,cost);
        if(claim==null) {
            ExpeditionBridge.LOGGER.warn("Gem pilot {} unverified source at {} table={}",owner,pos,id);
            return;
        }
        claim.accessed(ctx.getParamOrNull(LootContextParams.THIS_ENTITY) instanceof net.minecraft.world.entity.player.Player);
        if(claim.decision!=GemBudget.Decision.REPLAY)TreasureLid.remember(box.getPersistentData(),id.toString());
        box.getPersistentData().remove(GemLedger.MARK);
        level.getChunkAt(pos).setUnsaved(true);
        if(claim.suppressReplay(generated)) {
            ((Scope)(Object)ctx).expedition$gemFill(null);
            ExpeditionBridge.LOGGER.warn("Suppressed stale signed fill {} at {}",owner,pos);
            return;
        }
        if(external) {
            ((Scope)(Object)ctx).expedition$gemFill(roll);
            for(int i=generated.size()-1;i>=0;i--)if(isGem(generated.get(i))
                    && (i!=index||claim.decision!=GemBudget.Decision.HOLD))generated.remove(i);
        } else if(cost>0 && claim.reject())generated.remove(index);
        if(claim.settlesGoods()) {
            if(roll==null) {
                roll=new GemFill();
                ((Scope)(Object)ctx).expedition$gemFill(roll);
            }
            roll.goods=new GoodsFill(container,generated,claim);
            roll.receipt=claim;
        } else if(claim.decision==GemBudget.Decision.HOLD)roll.receipt=claim;
        ExpeditionBridge.LOGGER.info("Gem pilot {} at {} table={} tier={} playerContext={} {} quote={} available={}",
                owner,pos,id,claim.account.tier,ctx.getParamOrNull(LootContextParams.THIS_ENTITY) instanceof net.minecraft.world.entity.player.Player,
                claim.decision,cost,claim.account.remaining());
    }

    // Signed vanilla chests/barrels only. Preserve all pre-existing stacks,
    // including one free slot for a technology bonus delivered by the next hook.
    private static void tryGrowth(RandomizableContainerBlockEntity box,GemLedger.Receipt claim) {
        if(box.isRemoved()||box.getLevel()==null||box.getLevel().getBlockEntity(box.getBlockPos())!=box)return;
        var id=net.minecraft.resources.ResourceLocation.parse(GrowthFloor.ITEM);
        if(!ForgeRegistries.ITEMS.containsKey(id)) {
            ExpeditionBridge.LOGGER.warn("Growth pilot {} skipped missing registered item {}",claim.account.id,id);
            return;
        }
        var item=ForgeRegistries.ITEMS.getValue(id);
        if(item==null||item==net.minecraft.world.item.Items.AIR)return;
        int empty=0,slot=-1;
        for(int i=0;i<box.getContainerSize();i++)if(box.getItem(i).isEmpty()) {empty++;slot=i;}
        int dest=slot;
        claim.growth(empty,box.getContainerSize(),()->{
            if(box.isRemoved()||dest<0||!box.getItem(dest).isEmpty())return false;
            var reward=new ItemStack(item);
            box.setItem(dest,reward);
            box.setChanged();
            var actual=box.getItem(dest);
            return actual.getCount()==1&&actual.is(item)&&!actual.hasTag();
        });
    }

    public static void after(Container box,LootContext ctx) {
        var scope=(Scope)(Object)ctx;
        var roll=scope.expedition$gemFill();
        if(roll==null)return;
        scope.expedition$gemFill(null);
        var claim=roll.receipt;
        if(claim==null)return;
        int slot=-1;
        if(claim.decision==GemBudget.Decision.HOLD)
            for(int i=0;i<box.getContainerSize();i++)if(box.getItem(i)==roll.added) {slot=i;break;}
        var actual=roll.goods==null?BuildingBudget.Usage.ZERO:roll.goods.actual(box);
        int paid=claim.finish(slot>=0,actual);
        if(claim.awaitingGrowth())tryGrowth((RandomizableContainerBlockEntity)box,claim);
        if(roll.goods!=null && claim.account.extended && (roll.goods.restricted()>0 || roll.goods.nuggets()>0))
            ExpeditionBridge.LOGGER.info("Tier pilot {} at {} target={} tier={} blockedLow={} offeredGoldNuggets={} paid36={}",
                    claim.account.id,((RandomizableContainerBlockEntity)box).getBlockPos(),claim.account.target,
                    claim.account.tier,roll.goods.restricted(),roll.goods.nuggets(),actual.units());
        if(roll.goods!=null)ExpeditionBridge.LOGGER.info(
                "Building pilot {} at {} held36={} paid36={} withheldItems={} gemPoints={} remaining36={}",
                claim.account.id,((RandomizableContainerBlockEntity)box).getBlockPos(),roll.goods.heldUnits(),
                actual.units(),roll.goods.removed(),paid,claim.account.remainingUnits());
        ExpeditionBridge.LOGGER.info("Gem pilot {} at {} slot={} paid={} remaining={} cap={}",claim.account.id,
                ((RandomizableContainerBlockEntity)box).getBlockPos(),slot,paid,claim.account.remaining(),claim.account.cap);
    }
}
