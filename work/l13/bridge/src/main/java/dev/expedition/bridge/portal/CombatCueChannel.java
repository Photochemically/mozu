package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** Optional presentation-only channel. The common side never loads a renderer. */
public final class CombatCueChannel {
    private static final String VERSION="1";
    private static final SimpleChannel CHANNEL=NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(ExpeditionBridge.MOD_ID,"combat_cues"),()->VERSION,
            NetworkRegistry.acceptMissingOr(VERSION),NetworkRegistry.acceptMissingOr(VERSION));

    public record Update(int entityId,UUID uuid,CombatCue cue,int pulse) {
        public void encode(FriendlyByteBuf out) {
            out.writeVarInt(entityId);
            out.writeUUID(uuid);
            int flags=(cue.guard()?1:0)|(cue.projecting()?2:0)|(cue.protectedAlly()?4:0)
                    |(cue.activeGuard()!=null?8:0)|(cue.tough()?16:0)|(cue.wounded()?32:0);
            out.writeByte(flags);
            if(cue.activeGuard()!=null)out.writeUUID(cue.activeGuard());
            out.writeByte(cue.armor());
            out.writeEnum(cue.frenzy());
            out.writeEnum(cue.strike());
            out.writeByte(pulse);
        }

        public static Update decode(FriendlyByteBuf in) {
            int entity=in.readVarInt();
            UUID uuid=in.readUUID();
            int flags=in.readUnsignedByte();
            UUID guardian=(flags&8)==0?null:in.readUUID();
            var cue=new CombatCue((flags&1)!=0,(flags&2)!=0,(flags&4)!=0,guardian,
                    in.readUnsignedByte(),in.readEnum(CombatCue.Stage.class),in.readEnum(CombatCue.Stage.class),
                    (flags&16)!=0,(flags&32)!=0);
            return new Update(entity,uuid,cue,in.readUnsignedByte());
        }
    }

    public static final class Received extends Event {
        public final Update update;
        public Received(Update update) { this.update=update; }
    }

    public static void register() {
        CHANNEL.messageBuilder(Update.class,0,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Update::encode).decoder(Update::decode)
                .consumerMainThread((update,ctx)->MinecraftForge.EVENT_BUS.post(new Received(update))).add();
    }

    static boolean supported(ServerPlayer player) {
        var connection=player.connection.connection;
        return connection.isMemoryConnection() || CHANNEL.isRemotePresent(connection);
    }

    static void send(ServerPlayer player,Update update) {
        CHANNEL.send(PacketDistributor.PLAYER.with(()->player),update);
    }

    private CombatCueChannel() {}
}
