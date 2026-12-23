package dev.expedition.bridge.worldgen;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.content.wda.TowerPreflight;
import dev.expedition.bridge.content.DungeonCatalogLoader;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.domain.TowerRoutes;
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
    private record Session(ResourceManager resources,TowerTrial trial){}
    private static final Map<MinecraftServer,Session> sessions=new ConcurrentHashMap<>();

    static void starting(MinecraftServer server) {
        stopped(server);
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
        if(mode==null)return;
        var ready=EnumSet.noneOf(TowerRoutes.class);
        var pocket=server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).get(ModDimensions.DUNGEON.location());
        for(var route:TowerRoutes.values()) {
            if(!mode.includes(route))continue;
            try {
                var gate=fixture(route);
                if(pocket==null || pocket.type().value().height()<gate.minimumPocketHeight())
                    throw new IllegalStateException("Dungeon dimension missing or too low");
                TowerPreflight.verify(server,route);
                ready.add(route);
            } catch(IOException|RuntimeException incompatible) {
                if(mode.production())
                    throw new IllegalStateException("Cannot enable unverified external site "+route,incompatible);
                ExpeditionBridge.LOGGER.warn("Retaining natural starts for {}: {}",route,incompatible.toString());
            }
        }
        sessions.put(server,new Session(server.getResourceManager(),new TowerTrial(mode,ready)));
        ExpeditionBridge.LOGGER.info("Overworld tower trial {}, verified pocket routes {}",mode,ready);
    }

    static void stopped(MinecraftServer server){sessions.remove(server);}

    private static TowerTrial trial(MinecraftServer server) {
        var session=sessions.get(server);
        if(session==null)return null;
        if(session.resources()!=server.getResourceManager()
                || session.trial().catalog() && (!DungeonCatalogLoader.current().routesExternalSites()
                || session.trial().trappedCatalog()!=DungeonCatalogLoader.current().routesTrappedTowers()
                || session.trial().houndCatalog()!=DungeonCatalogLoader.current().routesHounds()
                || session.trial().fleetCatalog()!=DungeonCatalogLoader.current().routesFleet()
                || session.trial().darkCatalog()!=DungeonCatalogLoader.current().routesDark()
                || session.trial().pumpkinCatalog()!=DungeonCatalogLoader.current().routesPumpkin()))session.trial().expire();
        return session.trial();
    }

    public static boolean active(){return !sessions.isEmpty();}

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
        var probe=new JsonObject();
        probe.addProperty("chunkX",here.x);
        probe.addProperty("chunkZ",here.z);
        out.add("probe",probe);
        var chunks=viewer.getChunkSource();
        var local=chunks.getChunkNow(here.x,here.z);
        probe.addProperty("loaded",local!=null);
        if(local==null)return out;
        var registry=viewer.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for(var category:List.of("sources","wda"))if(out.has(category))for(var entry:out.getAsJsonObject(category).entrySet()) {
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
