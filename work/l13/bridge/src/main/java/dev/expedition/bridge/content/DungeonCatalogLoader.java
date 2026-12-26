package dev.expedition.bridge.content;

import com.google.gson.*;
import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.*;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import java.util.*;

public final class DungeonCatalogLoader extends SimpleJsonResourceReloadListener {
    private static volatile DungeonCatalog current=DungeonCatalog.disabled();
    public DungeonCatalogLoader(){super(new Gson(),"expedition_dungeons");}
    public static DungeonCatalog current(){return current;}
    private static void requireKeepHeight(DungeonCatalog catalog,net.minecraft.server.MinecraftServer server){
        if(server==null||!catalog.includesWda(KayraSite.TARGET))return;
        var dimension=server.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.LEVEL_STEM)
                .get(org.dimdev.dimdoors.world.ModDimensions.DUNGEON.location());
        KayraSite.height(dimension==null?0:dimension.type().value().height());
    }
    public static final class Events {
        @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
        public void starting(net.minecraftforge.event.server.ServerAboutToStartEvent event){
            requireKeepHeight(current,event.getServer());
        }
        @SubscribeEvent public void reload(AddReloadListenerEvent event){event.addListener(new DungeonCatalogLoader());}
        @SubscribeEvent public void stopped(ServerStoppedEvent event){current=DungeonCatalog.disabled();}
    }
    @Override protected void apply(Map<ResourceLocation,JsonElement> resources,ResourceManager manager,ProfilerFiller profiler) {
        var settings=resources.get(ResourceLocation.parse("expedition_bridge:settings"));
        if(settings==null)throw new IllegalArgumentException("Missing expedition catalog settings");
        var root=settings.getAsJsonObject();
        if(DungeonSpecJson.integer(root,"schema")!=1)throw new IllegalArgumentException("Unsupported catalog schema");
        boolean enabled=root.get("enabled").getAsBoolean();
        var weights=new ArrayList<Integer>();
        if(root.has("unstable_tier_weights"))for(var v:root.getAsJsonArray("unstable_tier_weights"))weights.add(v.getAsBigDecimal().intValueExact());
        var entries=new ArrayList<DungeonSpec>();
        var rawEntries=new LinkedHashMap<String,JsonObject>();
        var mechanicsResource=resources.get(ResourceLocation.parse("expedition_bridge:mechanics"));
        MechanicRegistry mechanics=mechanicsResource==null ? MechanicRegistry.EMPTY
                : MechanicRegistry.read(mechanicsResource.getAsJsonObject());
        resources.forEach((id,value)->{
            if(!id.toString().equals("expedition_bridge:settings") && !id.toString().equals("expedition_bridge:mechanics")) {
                rawEntries.put(id.toString(),value.getAsJsonObject());
                entries.add(DungeonSpecJson.read(id.toString(),value.getAsJsonObject()));
            }
        });
        var roster=InstanceRespawnRoster.read(root);
        roster.pocketByTier().values().forEach(DungeonCatalogLoader::validateEntityIds);
        roster.pocketWeightsByTier().values().forEach(tierWeights->validateEntityIds(tierWeights.keySet()));
        roster.byDoor().values().forEach(door->{
            if(door.caps()!=null)validateEntityIds(door.caps().perEntity().keySet());
            door.filter().values().forEach(DungeonCatalogLoader::validateEntityIds);
            door.weights().values().forEach(doorWeights->validateEntityIds(doorWeights.keySet()));
        });
        validateEntityIds(roster.caps().perEntity().keySet());
        if(roster.filtersLimbo())validateEntityIds(roster.limbo());
        for(var entry:entries)for(var ids:entry.encounterReplacements().values())for(var id:ids) {
            if(!EncounterPolicy.reviewedReplacement(id))
                throw new IllegalArgumentException("Unreviewed hostile replacement entity "+id+" in "+entry.id()+"; only the audited replacement roster (melee zombie / ranged skeleton) is allowed");
            DungeonCatalogLoader.validateEntityIds(List.of(net.minecraft.resources.ResourceLocation.parse(id)));
        }
        for(var candidate:entries)candidate.encounterBudget().values().forEach(cfg->{
            DungeonCatalogLoader.validateBudgetEntities(cfg);
            validateBudgetMechanics(cfg,mechanics);
        });
        validateEntityIds(mechanics.nativeIds().stream().map(ResourceLocation::parse).toList());
        // Per-content respawn rosters (2026-12-14 ecosystem extension): optional entry-level
        // filter/weights/caps sections parsed from the raw JSON, layered above door and global.
        var contentRosters=new LinkedHashMap<String,InstanceRespawnRoster.DoorRoster>();
        for(var raw:rawEntries.entrySet()) {
            var contentRoster=InstanceRespawnRoster.readContentRoster(raw.getValue(),roster.caps());
            if(contentRoster!=null) {
                if(contentRoster.caps()!=null)validateEntityIds(contentRoster.caps().perEntity().keySet());
                contentRoster.filter().values().forEach(DungeonCatalogLoader::validateEntityIds);
                contentRoster.weights().values().forEach(contentWeights->validateEntityIds(contentWeights.keySet()));
                contentRosters.put(raw.getKey(),contentRoster);
            }
        }
        roster=roster.withContent(contentRosters);
        boolean expand=root.has("external_site_batch");
        if(expand && (!root.get("external_site_batch").isJsonPrimitive()
                || !root.getAsJsonPrimitive("external_site_batch").isString()))
            throw new IllegalArgumentException("Unknown external site batch");
        var candidate=new DungeonCatalog(enabled,entries,weights,roster,ExclusivePools.read(root),mechanics,
                expand?root.get("external_site_batch").getAsString():null,
                root.has("field_edition")?root.get("field_edition").getAsString():"");
        validateSites(candidate,manager,net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer(),expand);
        if(dev.expedition.bridge.worldgen.NaturalEntryConfig.enabled() && (!enabled || !candidate.hasExclusivePools()))
            throw new IllegalArgumentException("Natural entrances require an enabled catalog and both exclusive pools");
        current=candidate;
        ExpeditionBridge.LOGGER.info("Exploration catalog: enabled={}, entries={}, roster tiers={}; existing instance selections retained",enabled,candidate.entries().size(),candidate.respawnRoster().pocketByTier().size());
    }
    public static DungeonCatalog comparison(net.minecraft.server.MinecraftServer server){
        var candidate=current.comparisonCopy();
        validateSites(candidate,server.getResourceManager(),server,true);
        return candidate;
    }
    private static void validateSites(DungeonCatalog candidate,ResourceManager manager,net.minecraft.server.MinecraftServer server,boolean expand){
        var mechanics=candidate.mechanics();
        if(candidate.fields())dev.expedition.bridge.content.wda.FieldResources.validate(manager);
        if(candidate.includesWda(KayraSite.TARGET)){
            if(!candidate.fields()||manager.getResource(ResourceLocation.parse("expedition_bridge:expedition_tech/tiers.json")).isEmpty())
                throw new IllegalArgumentException("Keep catalog requires grass_v1 and the tier settlement pack");
            requireKeepHeight(candidate,server);
            dev.expedition.bridge.content.wda.KayraLayout.validate(manager);
        }
        for(var ship:SkySite.values())if(candidate.includesWda(ship.target))
            dev.expedition.bridge.content.wda.SkyLayout.validate(manager,ship);
        if(candidate.includesWda(AviarySite.TARGET))dev.expedition.bridge.content.wda.AviaryLayout.validate(manager);
        if(candidate.includesWda(MiningSite.TARGET))dev.expedition.bridge.content.wda.MiningLayout.validate(manager);
        if(candidate.includesWda(FoundryBudget.START)){
            if(!candidate.fields()||manager.getResource(ResourceLocation.parse("expedition_bridge:expedition_tech/tiers.json")).isEmpty())
                throw new IllegalArgumentException("Foundry catalog requires grass_v1 and the tier settlement pack");
            dev.expedition.bridge.content.wda.FoundryLayout.validate(manager);
        }
        if(candidate.routesFleet())dev.expedition.bridge.content.wda.ShipLayout.validate(manager,null);
        if(candidate.fields())for(var e:candidate.entries())for(int tier:e.tiers()){
            var field=FieldGarrison.forMap(e.target(),tier);
            if(field==null)continue;
            var config=field.current(e.target()).config(e.target());
            EncounterScale.validatePool(tier,config);
            validateBudgetEntities(config);
            validateBudgetMechanics(config,mechanics);
        }
        if(expand)for(var e:candidate.entries())if(ExternalSiteBatch.candidate(e))
            for(var config:e.encounterBudget().values()) {
                validateBudgetEntities(config);
                validateBudgetMechanics(config,mechanics);
            }
    }
    public static void validateBudgetEntities(EncounterBudget.Config budget) {
        EncounterPolicy.validateBudget(budget);
        for(var role:budget.roles().values())for(var id:role.entities()) {
            validateEntityIds(List.of(ResourceLocation.parse(id)));
            if(BossEncounter.CALLER.equals(id))validateEntityIds(List.of(ResourceLocation.parse(BossEncounter.STAGE_TWO)));
        }
    }

    /** Mechanic draw pools must reference mechanics that exist in the shared registry. */
    public static void validateBudgetMechanics(EncounterBudget.Config budget,MechanicRegistry registry) {
        for(var id:budget.mechanics())
            if(registry==null || registry.def(id)==null)
                throw new IllegalArgumentException("Budget mechanic pool references unknown mechanic "+id);
    }

    private static void validateEntityIds(Iterable<net.minecraft.resources.ResourceLocation> ids) {
        for(var id:ids)if(!net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.containsKey(id))
            throw new IllegalArgumentException("Unknown respawn roster entity: "+id);
    }
}
