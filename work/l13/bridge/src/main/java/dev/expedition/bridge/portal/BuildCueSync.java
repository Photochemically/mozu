package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.BuildProgress;
import dev.expedition.bridge.domain.NaturalEntryPlan;
import dev.expedition.bridge.domain.PortalRecord;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** One disposable broadcaster per first visit. No access to tickets, world writes or travel state. */
public final class BuildCueSync {
    public static final int RANGE = 24;
    private static final String VERSION = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(ExpeditionBridge.MOD_ID,"build_cues"), () -> VERSION,
            NetworkRegistry.acceptMissingOr(VERSION), NetworkRegistry.acceptMissingOr(VERSION));

    public record Update(ResourceLocation dimension, BlockPos pos, NaturalEntryPlan.Type door, BuildProgress progress) {
        void encode(FriendlyByteBuf out) {
            out.writeResourceLocation(dimension);
            out.writeBlockPos(pos);
            out.writeEnum(door);
            out.writeEnum(progress.stage());
            out.writeShort(progress.permille());
        }

        static Update decode(FriendlyByteBuf in) {
            return new Update(in.readResourceLocation(),in.readBlockPos(),in.readEnum(NaturalEntryPlan.Type.class),
                    new BuildProgress(in.readEnum(BuildProgress.Stage.class),in.readUnsignedShort()));
        }
    }

    public static final class Received extends Event {
        public final Update update;
        Received(Update update) { this.update = update; }
    }

    public static void register() {
        CHANNEL.messageBuilder(Update.class,0,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Update::encode).decoder(Update::decode)
                .consumerMainThread((update,ctx) -> MinecraftForge.EVENT_BUS.post(new Received(update))).add();
    }

    private final PortalRecord portal;
    private final Set<ServerPlayer> viewers = new HashSet<>();
    private BuildProgress last;
    private int sampled, broadcast;
    private boolean warned;

    BuildCueSync(PortalRecord portal) { this.portal = portal; }

    void sample(MinecraftServer server, Supplier<BuildProgress> progress) {
        if (last != null && server.getTickCount() - sampled < 4) return;
        try { publish(server,progress.get()); }
        catch (RuntimeException error) { warn(error); }
    }

    void publish(MinecraftServer server, BuildProgress progress) {
        try {
            int now = server.getTickCount();
            sampled = now;
            boolean changed = !progress.equals(last) || now - broadcast >= 40;
            if (changed) broadcast = now;
            last = progress;
            var site = portal.entrance();
            var pos = new BlockPos(site.x(),site.y(),site.z());
            var dim = ResourceLocation.parse(site.dimension());
            var update = new Update(dim,pos,portal.door(),progress);
            var nearby = new HashSet<ServerPlayer>();
            for (var player : server.getPlayerList().getPlayers()) {
                if (!player.level().dimension().location().equals(dim)
                        || player.distanceToSqr(pos.getX()+0.5,pos.getY()+0.5,pos.getZ()+0.5) > RANGE*RANGE) continue;
                try {
                    if (changed || !viewers.contains(player)) {
                        var connection = player.connection.connection;
                        if (connection.isMemoryConnection() || CHANNEL.isRemotePresent(connection))
                            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),update);
                    }
                    nearby.add(player);
                } catch (RuntimeException error) { warn(error); }
            }
            viewers.clear();
            viewers.addAll(nearby);
        } catch (RuntimeException error) { warn(error); }
    }

    private void warn(RuntimeException error) {
        if (!warned) ExpeditionBridge.LOGGER.warn("Door display unavailable for {}, continuing generation",portal.id(),error);
        warned = true;
    }
}
