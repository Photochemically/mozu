package dev.expedition.bridge.worldgen;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.content.wda.TowerPreflight;
import dev.expedition.bridge.content.wda.TechSupplyPilot;
import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import dev.expedition.bridge.domain.ReleaseSites;
import dev.expedition.bridge.content.DungeonCatalogLoader;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.domain.TowerRoutes;
import dev.expedition.bridge.domain.DungeonCatalog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import org.dimdev.dimdoors.world.ModDimensions;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Server-specific opt-in. Unarmed, invalid or changed resources leave natural generation untouched. */
public final class TowerRouting {
    private TowerRouting(){}
    private record Session(ResourceManager resources,TowerTrial trial,DungeonCatalog baseline,RoutingAudit audit,VillagePreviews previews){}
    private static final Map<MinecraftServer,Session> sessions=new ConcurrentHashMap<>();

    static void starting(MinecraftServer server) {
        stopped(server);
        RoutingPair pair;
        try {
            var options=server.getWorldData().worldGenOptions();
            pair=RoutingPair.read(server.getWorldPath(LevelResource.ROOT),options.seed(),
                    options.generateStructures(),NaturalEntryConfig.enabled());
        }catch(IOException|RuntimeException bad){
            throw new IllegalStateException("Invalid isolated routing comparison. Refusing to mix world modes",bad);
        }
        TowerTrial.Mode mode;
        try {
            mode=TowerTrial.read(server.getWorldPath(LevelResource.ROOT));
        } catch(IOException|RuntimeException badOptIn) {
            ExpeditionBridge.LOGGER.warn("Tower trial disabled: {}",badOptIn.toString());
            mode=null;
        }
        if(NaturalEntryConfig.enabled() && DungeonCatalogLoader.current().routesExternalSites()) {
            if(mode!=null)throw new IllegalStateException("Do not mix the production site batch with isolated structure trials");
            mode=DungeonCatalogLoader.current().routesPumpkin()?TowerTrial.Mode.CATALOG_V11:
                    DungeonCatalogLoader.current().routesDark()?TowerTrial.Mode.CATALOG_V5:
                    DungeonCatalogLoader.current().routesFleet()?TowerTrial.Mode.CATALOG_V4:
                    DungeonCatalogLoader.current().routesHounds()?TowerTrial.Mode.CATALOG_V3:
                    DungeonCatalogLoader.current().routesTrappedTowers()?TowerTrial.Mode.CATALOG_V2:TowerTrial.Mode.CATALOG;
        }
        RoutingAudit audit=null;
        if(pair!=null){
            mode=pair.routed()?TowerTrial.Mode.REDIRECT_SITES:TowerTrial.Mode.OBSERVE_SITES;
            audit=new RoutingAudit(pair,DungeonCatalogLoader.comparison(server),NaturalEntryConfig.policy());
        }
        if(mode==null)return;
        var ready=EnumSet.noneOf(TowerRoutes.class);
        var pocket=server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).get(ModDimensions.DUNGEON.location());
        if(mode==TowerTrial.Mode.CATALOG_V11){
            requireReleaseRoot(server.getWorldPath(LevelResource.ROOT));
            if(pocket==null || pocket.type().unwrapKey().filter(key->key.location().toString()
                    .equals("expedition_bridge:tall_exploration")).isEmpty())
                throw new IllegalStateException("Full v11 needs the reviewed tall dungeon type");
            var type=pocket.type().value();
            var registered=server.registryAccess().registryOrThrow(Registries.STRUCTURE);
            ReleaseSites.validate(DungeonCatalogLoader.current(),server.getWorldData().worldGenOptions().generateStructures(),
                    type.minY(),type.height(),type.logicalHeight(),
                    id->registered.containsKey(ResourceLocation.parse(id)),TechSupplyPilot::releaseStock);
        }
        for(var route:TowerRoutes.values()) {
            if(!mode.includes(route))continue;
            try {
                var gate=fixture(route);
                if(pocket==null || pocket.type().value().height()<gate.minimumPocketHeight())
                    throw new IllegalStateException("Dungeon dimension missing or too low");
                TowerPreflight.verify(server,route);
                ready.add(route);
            } catch(IOException|RuntimeException incompatible) {
                if(mode.production() || pair!=null)
                    throw new IllegalStateException("Cannot enable unverified external site "+route,incompatible);
                ExpeditionBridge.LOGGER.warn("Retaining natural starts for {}: {}",route,incompatible.toString());
            }
        }
        sessions.put(server,new Session(server.getResourceManager(),new TowerTrial(mode,ready,pair!=null),
                DungeonCatalogLoader.current(),audit,new VillagePreviews()));
        ExpeditionBridge.LOGGER.info("Overworld tower trial {}, verified pocket routes {}",mode,ready);
    }

    static void requireReleaseRoot(java.nio.file.Path root){
        for(var name:List.of(DevelopmentWorldGate.FILE,RoutingPair.FILE,TowerTrial.FILE))
            if(!java.nio.file.Files.notExists(root.resolve(name),java.nio.file.LinkOption.NOFOLLOW_LINKS))
                throw new IllegalStateException("Full v11 cannot start with a development or comparison marker");
    }
    public static boolean releaseSession(MinecraftServer server){
        var session=sessions.get(server);
        if(session==null || session.audit()!=null || !session.trial().pumpkinCatalog())return false;
        var active=trial(server);
        return active==session.trial() && !active.expired();
    }
    private static boolean needsRelease(MinecraftServer server) {
        var session=sessions.get(server);
        return session!=null && session.trial().pumpkinCatalog() ||
                NaturalEntryConfig.enabled() && DungeonCatalogLoader.current().routesPumpkin();
    }

    static void stopped(MinecraftServer server){sessions.remove(server);}

    private static TowerTrial trial(MinecraftServer server) {
        var session=sessions.get(server);
        if(session==null)return null;
        if(session.resources()!=server.getResourceManager()
                || session.trial().pumpkinCatalog() && (!NaturalEntryConfig.enabled()
                    || session.baseline()!=DungeonCatalogLoader.current() || !TechSupplyPilot.releaseStock(dev.expedition.bridge.domain.KayraSite.TARGET))
                || session.audit()!=null && (session.baseline()!=DungeonCatalogLoader.current() || NaturalEntryConfig.enabled())
                || session.trial().catalog() && (!DungeonCatalogLoader.current().routesExternalSites()
                || session.trial().trappedCatalog()!=DungeonCatalogLoader.current().routesTrappedTowers()
                || session.trial().houndCatalog()!=DungeonCatalogLoader.current().routesHounds()
                || session.trial().fleetCatalog()!=DungeonCatalogLoader.current().routesFleet()
                || session.trial().darkCatalog()!=DungeonCatalogLoader.current().routesDark()
                || session.trial().pumpkinCatalog()!=DungeonCatalogLoader.current().routesPumpkin()))session.trial().expire();
        return session.trial();
    }

    public static boolean active(){return !sessions.isEmpty();}

    static VillagePreviews previews(MinecraftServer server){
        var s=sessions.get(server);
        if(s==null||s.trial().expired()||s.resources()!=server.getResourceManager())return null;
        return s.previews();
    }
    static RoutingAudit audit(MinecraftServer server){
        var session=sessions.get(server);
        if(session==null || session.audit()==null)return null;
        var active=trial(server);
        if(active!=session.trial() || active.expired())return null;
        return session.audit();
    }
    public static void structurePass(ServerLevel level,ChunkPos pos){
        if(level==null||level.dimension()!=Level.OVERWORLD)return;
        var trial=audit(level.getServer());
        if(trial!=null)trial.generating(pos.toLong());
    }
    public static boolean paired(MinecraftServer server){
        var s=sessions.get(server);
        return s!=null && s.audit()!=null;
    }
    public static boolean placing(MinecraftServer server){
        if(needsRelease(server))return releaseSession(server);
        if(!paired(server))return NaturalEntryConfig.enabled();
        var a=audit(server);
        return a!=null && a.routed();
    }
    /** Old comparison markers retain their exact baseline. Never arm a control, a foreign
     * dimension, an expired comparison or a profile owned by a different mod. */
    public static boolean settlements(ServerLevel level){
        if(level.dimension()!=Level.OVERWORLD || !active())return false;
        var server=level.getServer();
        if(paired(server)){
            var a=audit(server);
            if(a==null||!a.routed()||!a.settlements())return false;
        }else{
            var current=trial(server);
            if(!NaturalEntryConfig.enabled()||current==null||current.expired()||!catalog(server).routesPumpkin())return false;
        }
        return dev.expedition.bridge.city.SkylineHooks.active(level);
    }
    public static boolean entries(ServerLevel level){
        var server=level.getServer();
        return (!paired(server)||level.dimension()==Level.OVERWORLD) && placing(server);
    }
    // A saved NEW portal may already have a selection. Do not let that bypass session expiry.
    public static boolean blockedForBuild(MinecraftServer server){
        if(paired(server))return audit(server)==null;
        return needsRelease(server) && !releaseSession(server);
    }
    public static DungeonCatalog catalog(MinecraftServer server){
        if(blockedForBuild(server))return DungeonCatalog.disabled();
        if(!paired(server))return DungeonCatalogLoader.current();
        var a=audit(server);
        return a!=null && a.routed()?a.catalog():DungeonCatalog.disabled();
    }
    public static void careers(MinecraftServer server,String pool,VillageHousing.Draw<?> draw){
        var a=audit(server);
        if(a!=null)a.housing(pool,draw);
    }

    /** Works from inside a pocket even when the source chunk is unloaded. Never reads source blocks. */
    public static JsonObject fieldSource(MinecraftServer server,dev.expedition.bridge.domain.PortalRecord portal){
        var data=dev.expedition.bridge.storage.ExpeditionSavedData.get(server);
        var level=server.overworld();
        var audit=audit(server);
        var out=audit==null?new JsonObject():audit.context(level);
        out.addProperty("attempted",data.naturalAttempted(portal.id()));
        var at=portal.entrance();
        if(audit!=null&&audit.routed()&&data.naturalPolicy()!=null
                &&dev.expedition.bridge.domain.SourceDimensions.OVERWORLD.equals(at.dimension())){
            var plan=new dev.expedition.bridge.domain.NaturalEntryPlan(level.getSeed(),data.naturalPolicy());
            for(var c:plan.chunk(at.x()>>4,at.z()>>4))if(c.id().equals(portal.id()))
                out.add("slot",RoutingAudit.proposal(audit.catalog(),plan,c,portal));
        }
        return out;
    }

    public static void observeWda(ServerLevel level,ResourceLocation id,ChunkPos chunk,boolean consumed,boolean fields) {
        if(level.dimension()!=Level.OVERWORLD || !"dungeons_arise".equals(id.getNamespace()))return;
        var trial=trial(level.getServer());
        if(trial!=null)trial.observeWda(id.getPath(),chunk.x,chunk.z,consumed,fields);
    }

    public static boolean beforeWrite(ServerLevel level,ResourceLocation id,ChunkPos chunk) {
        if(level.dimension()!=Level.OVERWORLD)return false;
        var trial=trial(level.getServer());
        return trial!=null && trial.beforeWrite(level.dimension().location().toString(),id.toString(),chunk.x,chunk.z);
    }

    static AcceptanceFixtures.Fixture fixture(TowerRoutes route) {
        var gate=AcceptanceFixtures.all().stream().filter(f->f.id().equals(route.gate)).findFirst().orElseThrow();
        if(gate.choice()==null || !gate.choice().content().equals(route.destination))
            throw new IllegalStateException("Unverified tower gate "+route.gate);
        return gate;
    }

    public static AcceptanceFixtures.Fixture redirected(ServerLevel level,ResourceLocation source) {
        var trial=trial(level.getServer());
        var route=trial==null?null:trial.deniedRoute(level.dimension().location().toString(),source.toString());
        if(route==null)throw new IllegalStateException("本次主世界测试尚未拦截该建筑，或资源已重载。请检查建筑分流快照。");
        return fixture(route);
    }

    public static JsonObject snapshot(ServerLevel viewer,BlockPos position) {
        var trial=trial(viewer.getServer());
        if(trial==null) {
            var off=new JsonObject();
            off.addProperty("mode","OFF");
            return off;
        }
        var out=trial.snapshot();
        if(viewer.dimension()!=Level.OVERWORLD)return out;
        var here=new ChunkPos(position);
        var audit=audit(viewer.getServer());
        if(audit!=null)out.add("comparison",audit.snapshot(viewer,here));
        var probe=new JsonObject();
        probe.addProperty("chunkX",here.x);
        probe.addProperty("chunkZ",here.z);
        out.add("probe",probe);
        var chunks=viewer.getChunkSource();
        var local=chunks.getChunkNow(here.x,here.z);
        probe.addProperty("loaded",local!=null);
        if(local==null)return out;
        var registry=viewer.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for(var category:List.of("sources","wda","fieldSites"))if(out.has(category))for(var entry:out.getAsJsonObject(category).entrySet()) {
            var structure=registry.get(ResourceLocation.parse(entry.getKey()));
            if(structure==null)continue; // missing registry evidence is not an empty index
            var row=entry.getValue().getAsJsonObject();
            var refs=local.getAllReferences().get(structure);
            row.addProperty("probeReferences",refs==null?0:refs.size());
            var start=local.getStartForStructure(structure);
            row.addProperty("probeStart",start!=null && start.isValid());
            // Same order as lastStartChunks. Never load a chunk to prove absence.
            var states=new JsonArray();
            for(var item:row.getAsJsonArray("lastStartChunks")) {
                var pair=item.getAsJsonArray();
                var home=chunks.getChunkNow(pair.get(0).getAsInt(),pair.get(1).getAsInt());
                if(home==null){states.add("UNLOADED");continue;}
                var actual=home.getStartForStructure(structure);
                states.add(actual!=null && actual.isValid()?"PRESENT":"ABSENT");
            }
            row.add("startStates",states);
        }
        return out;
    }
}
