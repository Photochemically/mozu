package dev.expedition.bridge.diagnostics;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.expedition.bridge.content.DungeonCatalogLoader;
import dev.expedition.bridge.domain.PortalRecord;
import dev.expedition.bridge.domain.PortalKind;
import dev.expedition.bridge.domain.BlockBounds;
import dev.expedition.bridge.domain.PocketPopulation;
import dev.expedition.bridge.domain.InstanceRespawnRoster;
import dev.expedition.bridge.portal.InstanceSpawnGuard;
import dev.expedition.bridge.portal.GoldPortalService;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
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

import static dev.expedition.bridge.diagnostics.PocketSpawnTrace.Outcome;
import static dev.expedition.bridge.diagnostics.PocketSpawnTrace.Roster;

/** One opt-in observation window, owned by the current logical server. No chunks or entities are retained after a tick. */
public final class PocketSpawnWatch {
    private static PocketSpawnWatch window;
    private final ServerLevel level;
    record Scope(UUID portalId, int nativePocketId, int tier, ResourceLocation dimension,
                 ResourceLocation entityType, BlockBounds bounds) {
        boolean includes(ResourceLocation source, ResourceLocation candidate, BlockPos pos) {
            return dimension.equals(source) && entityType.equals(candidate) && bounds.contains(pos.getX(), pos.getY(), pos.getZ());
        }
        boolean requested(UUID id) { return id == null || portalId.equals(id); }
    }
    private final Scope scope;
    private final PocketSpawnTrace trace = new PocketSpawnTrace();
    private final long startTick;
    private final String initialRoster;
    private final int biomeWeight;
    private final int targetWeight;
    private final String door;
    private final String content;
    private final InstanceRespawnRoster.Effective initialPolicy;
    private final int totalCap, typeCap;
    private Long endTick;
    private String stopReason;
    private Attempt current;

    private static final class Attempt {
        final BlockPos pos;
        final JsonObject evidence = new JsonObject();
        MobSpawnEvent.SpawnPlacementCheck placement;
        MobSpawnEvent.PositionCheck position;
        EntityJoinLevelEvent join;
        Roster roster = Roster.UNCONFIGURED;
        PocketPopulation.Vote decision=PocketPopulation.Vote.UNCONFIGURED;
        Mob mob;
        boolean passedType, passedPosition;

        Attempt(BlockPos pos, long number, long tick) {
            this.pos = pos.immutable();
            evidence.addProperty("attempt", number);
            evidence.addProperty("tick", tick);
            evidence.addProperty("x", pos.getX());
            evidence.addProperty("y", pos.getY());
            evidence.addProperty("z", pos.getZ());
        }
    }

    private PocketSpawnWatch(ServerLevel level, PortalRecord portal, EntityType<?> type, BlockPos sample) {
        this.level = level;
        var destination = portal.destination();
        scope = new Scope(portal.id(), destination.nativePocketId(), portal.effectiveTier(), level.dimension().location(),
                BuiltInRegistries.ENTITY_TYPE.getKey(type), destination.bounds());
        startTick = level.getGameTime();
        var roster = DungeonCatalogLoader.current().respawnRoster();
        int tier = portal.effectiveTier();
        door=InstanceSpawnGuard.doorKey(portal);
        content=InstanceSpawnGuard.contentKey(portal);
        initialPolicy=roster.effective(tier,door,content);
        initialRoster = !roster.filtersPocket(tier,door,content) ? "UNCONFIGURED" :
                roster.allowsPocketRespawn(tier,door,content,scope.entityType()) ? "ALLOW" : "DENY";
        targetWeight=roster.targetWeight(tier,door,content,scope.entityType());
        totalCap=initialPolicy.caps().tierLimit(tier);
        typeCap=initialPolicy.caps().entityLimit(scope.entityType());
        biomeWeight = level.getBiome(sample).value().getMobSettings().getMobs(type.getCategory()).unwrap().stream()
                .filter(entry -> entry.type == type).mapToInt(entry -> entry.getWeight().asInt()).sum();
    }

    static String start(CommandSourceStack source, ResourceLocation typeId) throws Exception {
        var player = source.getPlayerOrException();
        var level = player.serverLevel();
        var type = BuiltInRegistries.ENTITY_TYPE.getOptional(typeId)
                .orElseThrow(() -> new IllegalArgumentException("未注册实体 " + typeId));
        if (window != null && window.endTick == null) throw new IllegalStateException("请先停止并导出当前观察窗口");
        var portal = ExpeditionSavedData.get(level.getServer()).records().stream()
                .filter(p -> p.phase() == PortalRecord.Phase.READY && p.effectiveTier() >= 1
                        && p.kind() != PortalKind.GOLD && GoldPortalService.inside(p, player)
                        && GoldPortalService.nativeIdentityMatches(level.getServer(), p)).findFirst()
                .orElseThrow(() -> new IllegalStateException("请站在已就绪的受管探索实例内"));
        window = new PocketSpawnWatch(level, portal, type, player.blockPosition());
        return "观察已开始，实例 " + portal.id() + "，实体 " + typeId + "，名册 " + window.initialRoster
                + "，所在群系的实体权重 " + window.biomeWeight;
    }

    static String stop(MinecraftServer server) {
        if (window == null || window.level.getServer() != server) throw new IllegalStateException("没有观察窗口");
        window.close("command");
        return "观察已结束，可用 /expedition audit snapshot " + window.scope.portalId() + " 导出。";
    }

    static com.google.gson.JsonElement snapshot(MinecraftServer server, UUID portalId) {
        var w = window;
        if (w == null || w.level.getServer() != server || !w.scope.requested(portalId)) return JsonNull.INSTANCE;
        var json = w.trace.snapshot();
        json.addProperty("instance", w.scope.portalId().toString());
        json.addProperty("dimension", w.scope.dimension().toString());
        json.addProperty("nativePocketId", w.scope.nativePocketId());
        json.addProperty("tier", w.scope.tier());
        json.addProperty("entityType", w.scope.entityType().toString());
        json.addProperty("rosterAtStart", w.initialRoster);
        json.addProperty("biomeWeightAtStart", w.biomeWeight);
        json.addProperty("doorOverride",w.door);
        w.initialPolicy.describe(json,w.content);
        json.addProperty("targetWeight",w.targetWeight);
        json.addProperty("totalCap",w.totalCap);
        json.addProperty("typeCap",w.typeCap);
        json.addProperty("startTick", w.startTick);
        json.addProperty("throughTick", w.endTick == null ? w.level.getGameTime() : w.endTick);
        json.addProperty("active", w.endTick == null);
        json.addProperty("pendingAttempt", w.current != null);
        json.addProperty("stopReason", w.stopReason);
        return json;
    }

    private boolean matches(ServerLevel source, EntityType<?> candidate, BlockPos pos) {
        return endTick == null && level == source && level.getServer().isSameThread()
                && scope.includes(source.dimension().location(), BuiltInRegistries.ENTITY_TYPE.getKey(candidate), pos);
    }

    private static Attempt at(ServerLevel level, EntityType<?> type, BlockPos pos) {
        var w = window;
        return w != null && w.matches(level, type, pos) && w.current != null && w.current.pos.equals(pos) ? w.current : null;
    }

    public static void candidate(ServerLevel level, EntityType<?> type, BlockPos pos) {
        var w = window;
        if (w == null || !w.matches(level, type, pos)) return;
        w.finishPending();
        w.current = new Attempt(pos, w.trace.begin(), level.getGameTime());
    }

    /** Called by the actual roster listener, before its DENY write. Read the final event vote after dispatch. */
    public static void placement(MobSpawnEvent.SpawnPlacementCheck event, boolean filters, boolean allows,
                                 PocketPopulation.Vote decision,double rate,PocketPopulation.Count count,
                                 InstanceRespawnRoster.Caps caps,int tier,ResourceLocation type) {
        if (window == null) return;
        var a = at(event.getLevel().getLevel(), event.getEntityType(), event.getPos());
        if (a == null || a.passedType) return;
        a.placement = event;
        a.decision=decision;
        a.evidence.addProperty("bridgeDecision",decision.name());
        if(Double.isFinite(rate))a.evidence.addProperty("admissionRate",rate);
        if(count!=null) {
            a.evidence.addProperty("liveTotal",count.total());
            a.evidence.addProperty("liveOfType",count.type());
            a.evidence.addProperty("liveSummons",count.summons());
            a.evidence.addProperty("totalCap",caps.tierLimit(tier));
            a.evidence.addProperty("typeCap",caps.entityLimit(type));
        }
        a.roster = !filters ? Roster.UNCONFIGURED : allows ? Roster.ALLOW : Roster.DENY;
        a.evidence.addProperty("voteBeforeRoster", event.getResult().name());
        a.evidence.addProperty("roster", a.roster.name());
        a.evidence.addProperty("nativePredicate", event.getDefaultResult());
    }

    public static void typeResult(ServerLevel level, EntityType<?> type, BlockPos pos, boolean passed) {
        var a = at(level, type, pos);
        if (a == null) return;
        var event = a.placement;
        String vote = event == null ? "UNREACHED" : event.getResult().name();
        a.evidence.addProperty("finalPlacementVote", vote);
        if (passed) a.passedType = true;
        else window.finish(PocketSpawnTrace.failedTypeCheck(event != null, event != null && event.getDefaultResult(), vote, a.roster,a.decision));
    }

    public static void checkingMob(ServerLevel level, Mob mob) {
        if (window == null) return;
        var a = at(level, mob.getType(), mob.blockPosition());
        if (a != null && a.passedType && a.mob == null) {
            a.mob = mob;
            a.evidence.addProperty("uuid", mob.getUUID().toString());
        }
    }

    public static void positionResult(ServerLevel level, Mob mob, boolean passed) {
        if (window == null || window.level != level || window.current == null || window.current.mob != mob) return;
        var a = window.current;
        String vote = a.position == null ? "UNREACHED" : a.position.getResult().name();
        a.evidence.addProperty("finalPositionVote", vote);
        if (passed) a.passedPosition = true;
        else window.finish("DENY".equals(vote) ? Outcome.OTHER_POSITION_DENIAL : Outcome.POSITION_RULES);
    }

    /** ServerLevel.addEntity returns after the entity manager accepts/rejects this exact object. */
    public static void addition(ServerLevel level, Entity entity, boolean added) {
        var w = window;
        if (w == null || w.level != level || w.current == null || w.current.mob != entity || !w.current.passedPosition) return;
        var a = w.current;
        if (added) w.finish(w.matches(level, entity.getType(), entity.blockPosition()) ? Outcome.SPAWNED : Outcome.ADDED_OUTSIDE);
        else if (a.join != null && a.join.isCanceled()) w.finish(Outcome.JOIN_CANCELLED);
        else w.finish(a.mob.isSpawnCancelled() ? Outcome.FINALIZE_CANCELLED : Outcome.ADD_FAILED);
    }

    private void finishPending() {
        if (current == null) return;
        if (current.mob != null && current.mob.isSpawnCancelled()) finish(Outcome.FINALIZE_CANCELLED);
        else finish(current.passedType && current.mob == null ? Outcome.BEFORE_POSITION : Outcome.ADD_UNCONFIRMED);
    }

    private void finish(Outcome outcome) {
        trace.finish(outcome, current.evidence, outcome == Outcome.SPAWNED ? current.mob.getUUID() : null);
        current = null;
    }

    private void close(String reason) {
        if (endTick != null) return;
        finishPending();
        stopReason = reason;
        endTick = level.getGameTime();
    }

    public static final class PocketSpawnEvents {
        @SubscribeEvent public void position(MobSpawnEvent.PositionCheck event) {
            var w = window;
            if (w != null && w.current != null && w.current.mob == event.getEntity() && event.getSpawnType() == MobSpawnType.NATURAL)
                w.current.position = event;
        }

        @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
        public void joining(EntityJoinLevelEvent event) {
            var w = window;
            if (w != null && w.current != null && w.current.mob == event.getEntity() && w.level == event.getLevel())
                w.current.join = event;
        }

        @SubscribeEvent public void tick(TickEvent.LevelTickEvent event) {
            if (window != null && event.level == window.level && event.phase == TickEvent.Phase.END) window.finishPending();
        }

        @SubscribeEvent public void reload(OnDatapackSyncEvent event) {
            if (window != null && event.getPlayer() == null && event.getPlayerList().getServer() == window.level.getServer())
                window.close("datapack_reload");
        }

        @SubscribeEvent public void stopped(ServerStoppedEvent event) {
            if (window != null && window.level.getServer() == event.getServer()) window = null;
        }
    }
}
