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

/** Optional, development-world-only B4 pilot. No loot table replacement, chunk scan or second native roll. */
public final class TechSupplyPilot {
    private static volatile TechSupplies.Rules active;
    public static final class Events {
        @SubscribeEvent public void reload(AddReloadListenerEvent event) {
            event.addListener(new SimpleJsonResourceReloadListener(new Gson(),"expedition_tech") {
                @Override protected void apply(Map<ResourceLocation,JsonElement> resources,ResourceManager manager,ProfilerFiller profiler) {
                    var config=resources.get(ResourceLocation.parse("expedition_bridge:pilot"));
                    active=config==null?null:TechSupplies.read(config.getAsJsonObject());
                }
            });
        }
        @SubscribeEvent public void stop(ServerStoppedEvent event){active=null;}
    }

    private final PortalRecord portal;
    private final TechSupplies.Rules rules;
    private final Set<BlockPos> writes=new HashSet<>();
    private final List<TechSupplies.Site> sites=new ArrayList<>();
    private List<TechSupplies.Award> awards=List.of();
    private int stamped;

    private TechSupplyPilot(PortalRecord portal,TechSupplies.Rules rules){this.portal=portal;this.rules=rules;}

    static TechSupplyPilot begin(ServerLevel level,PortalRecord portal,String target) {
        var rules=active;
        if(rules==null || !TechClaim.matches(portal,target,PortalRecord.Phase.GENERATING)
                || !TechSupplies.DIMENSION.equals(level.dimension().location().toString())
                || rules.cap(target,portal.effectiveTier())==0)return null;
        try {DevelopmentWorldGate.require(level.getServer().getWorldPath(LevelResource.ROOT));}
        catch(IOException | RuntimeException invalid) {
            ExpeditionBridge.LOGGER.warn("Tech supply pilot ignored outside a marked development world");
            return null;
        }
        return new TechSupplyPilot(portal,rules);
    }

    void placed(BlockPos pos){writes.add(pos.immutable());}

    // Only positions written by this native placement. The existing chunk passes keep both reads local.
    void observe(LevelChunk chunk) {
        for(var pos:writes) {
            var box=container(chunk,pos);
            if(box==null)continue;
            var table=box.saveWithoutMetadata().getString("LootTable");
            if(TechSupplies.eligible(portal.structureId(),table))
                sites.add(new TechSupplies.Site(pos.getX(),pos.getY(),pos.getZ(),table));
        }
        writes.clear();
    }

    void plan() {
        awards=rules.plan(portal.structureId(),portal.effectiveTier(),portal.seed(),sites);
        ExpeditionBridge.LOGGER.info("Tech supply pilot {} tier {} eligible {} selected {}",
                portal.id(),portal.effectiveTier(),sites.size(),awards.size());
        sites.clear();
    }

    void index(LevelChunk chunk) {
        for(var award:awards) {
            var s=award.site();var pos=new BlockPos(s.x(),s.y(),s.z());
            if(!chunk.getPos().equals(new net.minecraft.world.level.ChunkPos(pos)))continue;
            var box=container(chunk,pos);
            if(box==null || !box.saveWithoutMetadata().getString("LootTable").equals(s.table()))continue;
            if(TechClaim.stamp(box.getPersistentData(),portal,award)) {
                chunk.setUnsaved(true);
                stamped++;
                ExpeditionBridge.LOGGER.info("Tech supply pilot {} reserved {} at {}",portal.id(),s.table(),pos);
            }
        }
    }

    void finish() {
        if(stamped!=awards.size())ExpeditionBridge.LOGGER.warn("Tech supply pilot {} stamped {} of {}. No retries.",
                portal.id(),stamped,awards.size());
    }

    private static RandomizableContainerBlockEntity container(LevelChunk chunk,BlockPos pos) {
        var state=chunk.getBlockState(pos);
        if(!state.is(Blocks.CHEST) && !state.is(Blocks.BARREL))return null;
        return chunk.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity box?box:null;
    }

    // Called after native loot, Forge modifiers and slot distribution. Pinned decisions survive pack removal.
    public static void afterFill(Container container,LootTable table) {
        if(!(container instanceof RandomizableContainerBlockEntity box) || !(box.getLevel() instanceof ServerLevel level)
                || !TechSupplies.DIMENSION.equals(level.dimension().location().toString()) || box.isRemoved())return;
        if(!box.getBlockState().is(Blocks.CHEST) && !box.getBlockState().is(Blocks.BARREL))return;
        var id=table.getLootTableId();
        if(id==null || !"dungeons_arise".equals(id.getNamespace()))return;
        // Inspect the serialized Forge tag before calling getPersistentData(), which would create
        // an empty persistent tag even on ordinary unmarked chests.
        var saved=box.saveWithoutMetadata();
        if(saved.contains("LootTable") || !saved.getCompound("ForgeData").contains(TechClaim.KEY))return;
        var pos=box.getBlockPos();
        if(!level.hasChunkAt(pos) || level.getBlockEntity(pos)!=box)return;
        var data=box.getPersistentData();
        var owner=TechClaim.owner(data.getCompound(TechClaim.KEY));
        var portal=owner==null?null:ExpeditionSavedData.get(level.getServer()).get(owner);
        var award=TechClaim.take(data,portal,new TechSupplies.Site(pos.getX(),pos.getY(),pos.getZ(),id.toString()));
        box.setChanged();
        if(award==null) {
            ExpeditionBridge.LOGGER.warn("Tech supply pilot {} rejected stale or mismatched source at {}",owner,pos);
            return;
        }
        var item=ForgeRegistries.ITEMS.getValue(ResourceLocation.parse(award.item()));
        if(item==null || item==net.minecraft.world.item.Items.AIR) {
            ExpeditionBridge.LOGGER.warn("Tech supply pilot {} missing material {} at {}",owner,award.item(),pos);
            return;
        }
        int slot=TechClaim.spareSlot(box.getContainerSize(),i->box.getItem(i).isEmpty());
        if(slot>=0)box.setItem(slot,new ItemStack(item,award.count()));
        ExpeditionBridge.LOGGER.info("Tech supply pilot {} at {} {} x{} slot {} (-1 = full)",owner,pos,award.item(),award.count(),slot);
    }
}
