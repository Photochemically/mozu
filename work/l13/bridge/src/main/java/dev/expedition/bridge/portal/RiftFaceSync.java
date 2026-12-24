package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.NaturalEntryPlan.Type;
import dev.expedition.bridge.domain.PortalRecord.Phase;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.network.*;
import net.minecraftforge.network.simple.SimpleChannel;

/** DD's chunk update tag does not establish ownership on the client. Only send
 * intact, linked entrances, independently of progress bar subscriptions. */
public final class RiftFaceSync {
    public static final int RANGE=48, LIMIT=32, PERIOD=10;
    private static final String VERSION="1";
    private static final SimpleChannel CHANNEL=NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(ExpeditionBridge.MOD_ID,"rift_faces"),()->VERSION,
            NetworkRegistry.acceptMissingOr(VERSION),NetworkRegistry.acceptMissingOr(VERSION));

    public record Face(BlockPos pos,Type door,boolean failed){}
    public record View(ResourceLocation dimension,List<Face> faces){
        public View{
            faces=List.copyOf(faces);
            if(faces.size()>LIMIT)throw new IllegalArgumentException("Too many rift faces");
        }
        void encode(FriendlyByteBuf out){
            out.writeResourceLocation(dimension);
            out.writeByte(faces.size());
            for(var f:faces){
                out.writeBlockPos(f.pos());
                out.writeEnum(f.door());
                out.writeBoolean(f.failed());
            }
        }
        static View decode(FriendlyByteBuf in){
            var dimension=in.readResourceLocation();
            int size=in.readUnsignedByte();
            if(size>LIMIT)throw new IllegalArgumentException("Invalid rift face count");
            var faces=new ArrayList<Face>(size);
            for(int i=0;i<size;i++)faces.add(new Face(in.readBlockPos(),in.readEnum(Type.class),in.readBoolean()));
            return new View(dimension,faces);
        }
    }
    public static final class Received extends Event {
        public final View view;
        Received(View view){this.view=view;}
    }
    public static void register(){
        CHANNEL.messageBuilder(View.class,0,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(View::encode).decoder(View::decode)
                .consumerMainThread((v,ctx)->MinecraftForge.EVENT_BUS.post(new Received(v))).add();
        MinecraftForge.EVENT_BUS.register(new RiftFaceSync());
    }

    // A single empty update withdraws the previous set on departure. Server players
    // are weak keys so a disconnect or world change cannot keep a level alive.
    private final Set<ServerPlayer> watching=Collections.newSetFromMap(new WeakHashMap<>());
    private boolean warned;
    @SubscribeEvent public void tick(TickEvent.PlayerTickEvent event){
        if(event.phase!=TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || player.tickCount%PERIOD!=0)return;
        try{
            var connection=player.connection.connection;
            if(!connection.isMemoryConnection()&&!CHANNEL.isRemotePresent(connection))return;
            var level=player.serverLevel();
            var dim=level.dimension().location();
            var list=new ArrayList<Face>();
            var ledger=ExpeditionSavedData.existing(player.server);
            if(ledger==null)return;
            ledger.visitNearby(dim.toString(),player.getBlockX(),player.getBlockZ(),RANGE+1,p->{
                var s=p.entrance();
                if(p.phase()!=Phase.CLOSED && p.phase()!=Phase.CLOSING
                        && player.distanceToSqr(s.x()+0.5,s.y()+1,s.z()+0.5)<=RANGE*RANGE
                        && EntranceInspection.inspect(level,p).state()==EntranceInspection.State.INTACT)
                    list.add(new Face(new BlockPos(s.x(),s.y(),s.z()),p.door(),p.phase()==Phase.FAILED));
                return list.size()>=LIMIT;
            });
            if(list.isEmpty()&&!watching.remove(player))return;
            if(!list.isEmpty())watching.add(player);
            CHANNEL.send(PacketDistributor.PLAYER.with(()->player),new View(dim,list));
        }catch(RuntimeException error){
            if(!warned)ExpeditionBridge.LOGGER.warn("Rift display unavailable, retaining native renderer",error);
            warned=true;
        }
    }
}
