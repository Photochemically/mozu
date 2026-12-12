package dev.expedition.bridge.diagnostics;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonNull;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static dev.expedition.bridge.diagnostics.PocketSpawnTrace.Outcome;
import static dev.expedition.bridge.diagnostics.PocketSpawnTrace.Roster;

/**
 * One opt-in natural-spawn observation window across explicit dimensions (default the Nether
 * and the End). Reuses the pocket watch's per-attempt pipeline and outcome taxonomy, and adds
 * the pre-selection surface: category attempts, candidate-list snapshots with their actual
 * weights, selection events and empty rolls.
 *
 * <p>The window is always inactive unless started by a level-4 operator in an explicitly
 * marked development world. Inactive hooks return before reading world data.
 * No listener mutates event results or spawn tables.</p>
 */
public final class DimensionSpawnWatch {
    private static DimensionSpawnWatch window;

    static final List<ResourceLocation> DEFAULT_DIMENSIONS = List.of(
            ResourceLocation.parse("minecraft:the_nether"), ResourceLocation.parse("minecraft:the_end"));

    record Scope(Set<ResourceLocation> dimensions, ResourceLocation biome, ResourceLocation entity) {
        boolean includes(ResourceLocation dimension, ResourceLocation biomeId, ResourceLocation entityId) {
            if (!dimensions.contains(dimension)) return false;
            if (biome != null && !biome.equals(biomeId)) return false;
            if (entity != null && !entity.equals(entityId)) return false;
            return true;
        }

        boolean includesDimensionBiome(ResourceLocation dimension, ResourceLocation biomeId) {
            if (!dimensions.contains(dimension)) return false;
            return biome == null || biome.equals(biomeId);
        }
    }

    private final MinecraftServer server;
    private final Scope scope;
    private final DimensionSpawnTrace trace;
    private Draw draw;
    private final long startTick;
    private Long endTick;
    private String stopReason;
    private Attempt current;
    private long attemptNumber;

    private static final class Attempt {
        final BlockPos pos;
        final String dimension;
        final String biome;
        final String category;
        final String entity;
        final JsonObject evidence = new JsonObject();
        MobSpawnEvent.SpawnPlacementCheck placement;
        MobSpawnEvent.PositionCheck position;
        EntityJoinLevelEvent join;
        Mob mob;
        boolean passedType, passedPosition;

        Attempt(BlockPos pos, long number, long tick, String dimension, String biome,
                String category, String entity, int brightness, boolean skyAbove) {
            this.pos = pos.immutable();
            this.dimension = dimension;
            this.biome = biome;
            this.category = category;
            this.entity = entity;
            evidence.addProperty("attempt", number);
            evidence.addProperty("tick", tick);
            evidence.addProperty("dimension", dimension);
            evidence.addProperty("biome", biome);
            evidence.addProperty("category", category);
            evidence.addProperty("entity", entity);
            evidence.addProperty("source", MobSpawnType.NATURAL.name());
            evidence.addProperty("x", pos.getX());
            evidence.addProperty("y", pos.getY());
            evidence.addProperty("z", pos.getZ());
            evidence.addProperty("maxLocalRawBrightness", brightness);
            evidence.addProperty("canSeeSkyAbove", skyAbove);
        }
    }

    private DimensionSpawnWatch(MinecraftServer server, Scope scope) {
        this.server = server;
        this.scope = scope;
        this.trace = new DimensionSpawnTrace(scope.entity() == null ? null : scope.entity().toString());
        this.startTick = server.getTickCount();
    }

    // ---- command surface ------------------------------------------------------

    static String start(MinecraftServer server, Set<ResourceLocation> dimensions,
                        ResourceLocation biome, ResourceLocation entity) {
        if (window != null && window.endTick == null)
            throw new IllegalStateException("已有进行中的自然刷怪观察窗口，请先 stop，导出不会停止观察");
        var dims = dimensions.isEmpty() ? DEFAULT_DIMENSIONS : List.copyOf(dimensions);
        for (var dim : dims) {
            if (server.getLevel(net.minecraft.resources.ResourceKey.create(Registries.DIMENSION, dim)) == null)
                throw new IllegalArgumentException("维度未加载：" + dim);
        }
        if (biome != null && !server.registryAccess().registryOrThrow(Registries.BIOME).containsKey(biome))
            throw new IllegalArgumentException("未注册群系 " + biome);
        if (entity != null && !BuiltInRegistries.ENTITY_TYPE.containsKey(entity))
            throw new IllegalArgumentException("未注册实体 " + entity);
        window = new DimensionSpawnWatch(server, new Scope(Set.copyOf(dims), biome, entity));
        return "自然刷怪观察已开始：维度 " + dims + (biome == null ? "" : "，群系 " + biome)
                + (entity == null ? "" : "，实体 " + entity) + "。停止用 /expedition test natural stop，导出用 export。";
    }

    static String stop(MinecraftServer server) {
        var w = window;
        if (w == null || w.server != server) throw new IllegalStateException("没有进行中的自然刷怪观察窗口");
        w.close("command");
        return "观察已结束，可用 /expedition test natural export 导出。";
    }

    static com.google.gson.JsonElement status(MinecraftServer server) {
        var w = window;
        if (w == null || w.server != server) return JsonNull.INSTANCE;
        var json = new JsonObject();
        json.addProperty("active", w.endTick == null);
        json.addProperty("startServerTick", w.startTick);
        json.addProperty("throughServerTick", w.endTick == null ? server.getTickCount() : w.endTick);
        if (w.stopReason != null) json.addProperty("stopReason", w.stopReason);
        else json.add("stopReason", JsonNull.INSTANCE);
        json.addProperty("pendingAttempt", w.current != null);
        var scope = new JsonObject();
        var dims = new JsonArray();
        w.scope.dimensions().stream().sorted().forEach(d -> dims.add(d.toString()));
        scope.add("dimensions", dims);
        if (w.scope.biome() == null) scope.add("biome", JsonNull.INSTANCE);
        else scope.addProperty("biome", w.scope.biome().toString());
        if (w.scope.entity() == null) scope.add("entity", JsonNull.INSTANCE);
        else scope.addProperty("entity", w.scope.entity().toString());
        json.add("scope", scope);
        json.addProperty("totalTypeChecks", w.trace.typeChecks());
        json.addProperty("totalSpawned", w.trace.spawned());
        json.addProperty("truncated", w.trace.truncated());
        return json;
    }

    /** Writes the full report next to the other expedition_reports artifacts. */
    static Path export(MinecraftServer server) throws Exception {
        var w = window;
        if (w == null || w.server != server) throw new IllegalStateException("没有进行中的自然刷怪观察窗口");
        var report = w.snapshot(server);
        var dir = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("expedition_reports");
        Files.createDirectories(dir);
        var target = dir.resolve("natural-spawn-" + UUID.randomUUID() + ".json");
        var temp = Files.createTempFile(dir, ".natural-spawn-", ".tmp");
        try {
            Files.writeString(temp, new com.google.gson.GsonBuilder().serializeNulls().setPrettyPrinting().create().toJson(report),
                    StandardCharsets.UTF_8);
            try { Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException unavailable) { Files.move(temp, target); }
        } finally { Files.deleteIfExists(temp); }
        return target;
    }

    // ---- mixin / event callbacks ----------------------------------------------

    private boolean accepting(ServerLevel level) {
        return endTick == null && level.getServer() == server && server.isSameThread();
    }

    private static ResourceLocation biomeAt(ServerLevel level, BlockPos pos) {
        return level.getBiome(pos).unwrapKey().map(key -> key.location()).orElse(null);
    }

    private static ResourceLocation entityId(EntityType<?> type) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(type);
    }

    private boolean acceptsDimension(ServerLevel level) {
        return accepting(level) && scope.dimensions().contains(level.dimension().location());
    }

    private boolean matchesAttempt(ServerLevel level, EntityType<?> type, BlockPos pos) {
        return current != null && accepting(level)
                && current.dimension.equals(level.dimension().location().toString())
                && current.pos.equals(pos) && current.entity.equals(entityId(type).toString());
    }

    public static void categoryAttempt(ServerLevel level, MobCategory category, BlockPos pos) {
        var w = window;
        if (w == null || !w.acceptsDimension(level)) return;
        var dim = level.dimension().location();
        var biome = biomeAt(level, pos);
        if (biome != null && w.scope.includesDimensionBiome(dim, biome))
            w.trace.categoryAttempt(dim.toString(), biome.toString(), category.getName());
    }

    public static void categoryEnd(ServerLevel level) {
        var w = window;
        if (w == null || !w.acceptsDimension(level)) return;
        w.trace.categoryEnd();
        w.finishPending();
        w.draw = null;
    }

    private static final class Draw {
        final ServerLevel level;
        final MobCategory category;
        final BlockPos pos;
        final DimensionSpawnTrace.AttemptKey key;
        WeightedRandomList<MobSpawnSettings.SpawnerData> table;

        Draw(ServerLevel level, MobCategory category, BlockPos pos, ResourceLocation biome) {
            this.level = level;
            this.category = category;
            this.pos = pos.immutable();
            key = new DimensionSpawnTrace.AttemptKey(level.dimension().location().toString(),
                    biome.toString(), category.getName());
        }

        boolean matches(ServerLevel level, MobCategory category, BlockPos pos) {
            return this.level == level && this.category == category && this.pos.equals(pos);
        }
    }

    public static void beforeSelection(ServerLevel level, MobCategory category, BlockPos pos) {
        var w = window;
        if (w == null || !w.acceptsDimension(level)) return;
        w.trace.reachedSelection();
        var biome = biomeAt(level, pos);
        w.draw = biome != null && w.scope.includesDimensionBiome(level.dimension().location(), biome)
                ? new Draw(level, category, pos, biome) : null;
    }

    // mobsAt returns the final Forge list. Never call the spawner again or consume RNG.
    public static void drawTable(ServerLevel level, MobCategory category, BlockPos pos,
                                 WeightedRandomList<MobSpawnSettings.SpawnerData> table) {
        var w = window;
        if (w != null && w.draw != null && w.accepting(level) && w.draw.matches(level, category, pos))
            w.draw.table = table;
    }

    private static DimensionSpawnTrace.ListEntry entry(MobSpawnSettings.SpawnerData data) {
        return new DimensionSpawnTrace.ListEntry(entityId(data.type).toString(),
                data.getWeight().asInt(), data.minCount, data.maxCount);
    }

    public static void selection(ServerLevel level, MobCategory category, BlockPos pos,
                                 Optional<MobSpawnSettings.SpawnerData> selected) {
        var w = window;
        if (w == null || w.draw == null || !w.accepting(level)) return;
        var draw = w.draw;
        if (!draw.matches(level, category, pos)) return;
        w.draw = null;
        if (draw.table != null) {
            var entries = draw.table.unwrap().stream().map(DimensionSpawnWatch::entry).toList();
            w.trace.listSnapshot(draw.key, entries);
        }
        w.trace.selection(draw.key, selected.map(DimensionSpawnWatch::entry).orElse(null), draw.table != null);
    }

    public static void candidate(ServerLevel level, MobCategory category, EntityType<?> type, BlockPos pos,
                                 double distanceToPlayerSquared) {
        var w = window;
        if (w == null || !w.acceptsDimension(level)) return;
        w.finishPending();
        var dim = level.dimension().location();
        var id = entityId(type);
        if (!w.trace.includes(id.toString())) return;
        var biome = biomeAt(level, pos);
        if (biome == null || !w.scope.includes(dim, biome, id)) return;
        w.current = new Attempt(pos, ++w.attemptNumber, level.getGameTime(), dim.toString(), biome.toString(),
                category.getName(), id.toString(),
                level.getMaxLocalRawBrightness(pos), level.canSeeSkyFromBelowWater(pos.above()));
        w.current.evidence.addProperty("distanceToPlayerSquared", distanceToPlayerSquared);
        w.trace.typeCheck(dim.toString(), biome.toString(), id.toString(), category.getName());
    }

    /** SpawnPlacementCheck carries the entity's own placement-predicate result as its default. */
    public static void placement(MobSpawnEvent.SpawnPlacementCheck event) {
        var w = window;
        if (w == null || w.current == null || event.getSpawnType() != MobSpawnType.NATURAL) return;
        var level = event.getLevel().getLevel();
        if (!w.matchesAttempt(level, event.getEntityType(), event.getPos())) return;
        var a = w.current;
        if (a.passedType || a.placement != null) return;
        a.placement = event;
        a.evidence.addProperty("placementDefault", event.getDefaultResult());
        a.evidence.addProperty("placementSpawnType", event.getSpawnType().name());
        a.evidence.addProperty("roster", Roster.UNCONFIGURED.name());
    }

    public static void typeResult(ServerLevel level, EntityType<?> type, BlockPos pos, boolean passed) {
        var w = window;
        if (w == null || !w.matchesAttempt(level, type, pos)) return;
        var a = w.current;
        var event = a.placement;
        String vote = event == null ? "UNREACHED" : event.getResult().name();
        a.evidence.addProperty("finalPlacementVote", vote);
        if (passed) a.passedType = true;
        else w.finish(PocketSpawnTrace.failedTypeCheck(event != null,
                event != null && event.getDefaultResult(), vote, Roster.UNCONFIGURED));
    }

    public static void checkingMob(ServerLevel level, Mob mob, double distanceToPlayerSquared) {
        var w = window;
        if (w == null || !w.accepting(level)) return;
        var a = w.current;
        if (a != null && a.passedType && a.mob == null && w.matchesAttempt(level, mob.getType(), mob.blockPosition())) {
            a.mob = mob;
            a.evidence.addProperty("uuid", mob.getUUID().toString());
            a.evidence.addProperty("distanceToPlayerSquared", distanceToPlayerSquared);
        }
    }

    public static void positionResult(ServerLevel level, Mob mob, boolean passed) {
        var w = window;
        if (w == null || !w.accepting(level) || w.current == null || w.current.mob != mob) return;
        var a = w.current;
        String vote = a.position == null ? "UNREACHED" : a.position.getResult().name();
        a.evidence.addProperty("finalPositionVote", vote);
        if (passed) a.passedPosition = true;
        else w.finish("DENY".equals(vote) ? Outcome.OTHER_POSITION_DENIAL : Outcome.POSITION_RULES);
    }

    /** ServerLevel.addEntity returns after the entity manager accepts/rejects this exact object. */
    public static void addition(ServerLevel level, Entity entity, boolean added) {
        var w = window;
        if (w == null || !w.accepting(level) || w.current == null || w.current.mob != entity || !w.current.passedPosition)
            return;
        var a = w.current;
        if (added) w.finish(a.dimension.equals(level.dimension().location().toString())
                && a.pos.equals(entity.blockPosition()) ? Outcome.SPAWNED : Outcome.ADDED_OUTSIDE);
        else if (a.join != null && a.join.isCanceled()) w.finish(Outcome.JOIN_CANCELLED);
        else w.finish(a.mob.isSpawnCancelled() ? Outcome.FINALIZE_CANCELLED : Outcome.ADD_FAILED);
    }

    private void finish(Outcome outcome) {
        trace.finish(current.dimension, current.biome, current.entity, current.category,
                outcome, current.evidence, outcome == Outcome.SPAWNED ? current.mob.getUUID() : null);
        current = null;
    }

    private void finishPending() {
        if (current == null) return;
        if (current.mob != null && current.mob.isSpawnCancelled()) finish(Outcome.FINALIZE_CANCELLED);
        else finish(current.passedType && current.mob == null ? Outcome.BEFORE_POSITION : Outcome.ADD_UNCONFIRMED);
    }

    private void close(String reason) {
        if (endTick != null) return;
        finishPending();
        draw = null;
        trace.categoryEnd();
        stopReason = reason;
        endTick = (long) server.getTickCount();
    }

    private JsonObject snapshot(MinecraftServer server) {
        var json = trace.snapshot();
        json.addProperty("reportSchema", 2);
        json.addProperty("active", endTick == null);
        json.addProperty("startServerTick", startTick);
        json.addProperty("throughServerTick", endTick == null ? server.getTickCount() : endTick);
        if (stopReason != null) json.addProperty("stopReason", stopReason);
        else json.add("stopReason", JsonNull.INSTANCE);
        json.addProperty("pendingAttempt", current != null);
        json.addProperty("capturedAtUtc", java.time.Instant.now().toString());
        var scope = new JsonObject();
        var dims = new JsonArray();
        this.scope.dimensions().stream().sorted().forEach(d -> dims.add(d.toString()));
        scope.add("dimensions", dims);
        scope.add("biome", this.scope.biome() == null ? JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(this.scope.biome().toString()));
        scope.add("entity", this.scope.entity() == null ? JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(this.scope.entity().toString()));
        json.add("scope", scope);
        var limitations = new JsonArray();
        limitations.add("Searches use the origin biome. Selection calls and type checks use their own positions. One search can make multiple draws and one group can cross biomes.");
        limitations.add("A search without a selection call cannot identify the exact cause. Empty selections include early returns without a list.");
        limitations.add("Candidate lists are final draw tables, not probabilities. With an entity filter they retain the full context. Other selections and empty selections are counted separately.");
        limitations.add("Non-natural position events are partial observations, not proof of addition. Event DENY cannot identify the denying listener.");
        limitations.add("If truncated, missing rows cannot prove absence. Totals still include attempts beyond the bucket limits.");
        limitations.add("Light is sampled once at the type-check hook; the entity predicate runs on the same tick and position but "
                + "its exact reads are not observed");
        json.add("limitations", limitations);
        return json;
    }

    public static final class DimensionSpawnEvents {
        @SubscribeEvent public void placement(MobSpawnEvent.SpawnPlacementCheck event) {
            DimensionSpawnWatch.placement(event);
        }

        @SubscribeEvent public void position(MobSpawnEvent.PositionCheck event) {
            var w = window;
            if (w == null) return;
            var level = event.getLevel().getLevel();
            if (!w.accepting(level)) return;
            var dim = level.dimension().location();
            if (!w.scope.dimensions().contains(dim)) return;
            if (event.getSpawnType() == MobSpawnType.NATURAL) {
                if (w.current != null && w.current.mob == event.getEntity()) w.current.position = event;
            } else {
                var id = entityId(event.getEntity().getType());
                if (!w.trace.includes(id.toString())) return;
                var pos = event.getEntity().blockPosition();
                if (!level.hasChunkAt(pos)) return;
                var biome = biomeAt(level, pos);
                if (biome != null && w.scope.includes(dim, biome, id))
                    w.trace.nonNaturalPosition(dim.toString(), biome.toString(), id.toString(), event.getSpawnType().name());
            }
        }

        @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
        public void joining(EntityJoinLevelEvent event) {
            var w = window;
            if (w == null || w.current == null || w.current.mob != event.getEntity()) return;
            if (event.getLevel() instanceof ServerLevel level && level.getServer() == w.server)
                w.current.join = event;
        }

        @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
            var w = window;
            if (w != null && w.endTick == null && event.phase == TickEvent.Phase.END && event.getServer() == w.server) {
                w.finishPending();
                w.trace.categoryEnd();
                w.draw = null;
            }
        }

        @SubscribeEvent public void reload(OnDatapackSyncEvent event) {
            if (window != null && event.getPlayer() == null && event.getPlayerList().getServer() == window.server)
                window.close("datapack_reload");
        }

        @SubscribeEvent public void stopped(ServerStoppedEvent event) {
            if (window != null && window.server == event.getServer()) window = null;
        }
    }
}
