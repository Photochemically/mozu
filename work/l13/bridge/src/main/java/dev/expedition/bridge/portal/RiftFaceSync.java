package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.NaturalEntryPlan.Type;
import dev.expedition.bridge.domain.PortalRecord.Phase;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import java.util.*;
import dev.expedition.bridge.content.PocketIdentity;
import dev.expedition.bridge.domain.PortalRecord;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.entity.player.PlayerEvent;
import org.dimdev.dimdoors.world.ModDimensions;
import org.dimdev.dimdoors.world.level.registry.DimensionalRegistry;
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
 * intact, linked entrances and registered returns, independently of progress bar subscriptions. */
public final class RiftFaceSync {
    public static final int RANGE=48, LIMIT=32, PERIOD=10;
    private static final String VERSION="2";
    private static final SimpleChannel CHANNEL=NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(ExpeditionBridge.MOD_ID,"rift_faces"),()->VERSION,
            NetworkRegistry.acceptMissingOr(VERSION),NetworkRegistry.acceptMissingOr(VERSION));

    // Native return doors (including iron) can use a different block from the source.
    public record Face(BlockPos pos,Type door,boolean failed,int returnBlock){
        public Face(BlockPos pos,Type door,boolean failed){this(pos,door,failed,-1);}
        public Face{
            if(returnBlock < -1 || returnBlock>Integer.MAX_VALUE-2 || returnBlock>=0 && failed)
                throw new IllegalArgumentException("Invalid return face");
        }
        public boolean matches(String name,int id){
            return returnBlock<0 ? door.block.equals(name) : returnBlock==id;
        }
    }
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
                out.writeVarInt(f.failed()?0:f.returnBlock()+2);
            }
        }
        static View decode(FriendlyByteBuf in){
            var dimension=in.readResourceLocation();
            int size=in.readUnsignedByte();
            if(size>LIMIT)throw new IllegalArgumentException("Invalid rift face count");
            var faces=new ArrayList<Face>(size);
            for(int i=0;i<size;i++){
                var pos=in.readBlockPos();var type=in.readEnum(Type.class);int marker=in.readVarInt();
                if(marker<0)throw new IllegalArgumentException("Invalid face marker");
                faces.add(new Face(pos,type,marker==0,marker<2?-1:marker-2));
            }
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
        MinecraftForge.EVENT_BUS.register(INSTANCE);
    }

    private static final RiftFaceSync INSTANCE=new RiftFaceSync();

    /** Run before the next chunk delta and before vanilla respawn packets respectively.
     * Presentation is optional and cannot veto placement or teleportation. */
    static void placed(ServerLevel level,BlockPos pos){
        for(var player:level.players())if(player.distanceToSqr(pos.getX()+.5,pos.getY()+1,pos.getZ()+.5)<=RANGE*RANGE)
            INSTANCE.refresh(player,level,player.blockPosition(),false);
    }
    static void departing(ServerPlayer player){
        INSTANCE.refresh(player,player.serverLevel(),player.blockPosition(),false);
    }
    static void approaching(ServerPlayer player,ServerLevel world,PortalRecord.Site landing){
        INSTANCE.refresh(player,world,new BlockPos(landing.x(),landing.y(),landing.z()),true);
    }
    @SubscribeEvent public void join(PlayerEvent.PlayerLoggedInEvent event){
        if(event.getEntity() instanceof ServerPlayer player)refresh(player,player.serverLevel(),player.blockPosition(),true);
    }
    @SubscribeEvent public void changed(PlayerEvent.PlayerChangedDimensionEvent event){
        if(event.getEntity() instanceof ServerPlayer player)refresh(player,player.serverLevel(),player.blockPosition(),true);
    }

    // A single empty update withdraws the previous set on departure. Server players
    // are weak keys so a disconnect or world change cannot keep a level alive.
    private final Set<ServerPlayer> watching=Collections.newSetFromMap(new WeakHashMap<>());
    private boolean warned;
    @SubscribeEvent public void tick(TickEvent.PlayerTickEvent event){
        if(event.phase!=TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || player.tickCount%PERIOD!=0)return;
        refresh(player,player.serverLevel(),player.blockPosition(),false);
    }

    private static void returns(ServerLevel level,BlockPos origin,ExpeditionSavedData ledger,List<Face> list){
        var pocket=DimensionalRegistry.getPocketDirectory(ModDimensions.DUNGEON).getPocketAt(origin);
        if(pocket==null||!pocket.hasAddon(PocketIdentity.ID))return;
        PocketIdentity identity=pocket.getAddon(PocketIdentity.ID);
        var owner=ledger.get(identity.portalId());
        if(owner==null||owner.phase()!=Phase.READY||owner.destination()==null
                ||owner.destination().nativePocketId()!=pocket.getId()
                ||!owner.destination().bounds().contains(origin.getX(),origin.getY(),origin.getZ())
                ||!GoldPortalService.nativeIdentityMatches(level.getServer(),owner))return;
        for(var site:owner.exits()){
            if(list.size()>=LIMIT)break;
            var pos=new BlockPos(site.x(),site.y(),site.z());
            if(pos.distSqr(origin)>RANGE*RANGE)continue;
            int id=EntranceInspection.returnBlock(level,owner,site,pos);
            if(id>=0)list.add(new Face(pos,owner.door(),false,id));
        }
    }

    private void refresh(ServerPlayer player,ServerLevel level,BlockPos origin,boolean force){
        try{
            var connection=player.connection.connection;
            if(!connection.isMemoryConnection()&&!CHANNEL.isRemotePresent(connection))return;
            var dim=level.dimension().location();
            var list=new ArrayList<Face>();
            var ledger=ExpeditionSavedData.existing(player.server);
            if(ledger==null)return;
            if(level.dimension().equals(ModDimensions.DUNGEON))returns(level,origin,ledger,list);
            else ledger.visitNearby(dim.toString(),origin.getX(),origin.getZ(),RANGE+1,p->{
                var s=p.entrance();
                if(p.phase()!=Phase.CLOSED && p.phase()!=Phase.CLOSING
                        && origin.distSqr(new BlockPos(s.x(),s.y(),s.z()))<=RANGE*RANGE
                        && EntranceInspection.inspect(level,p).state()==EntranceInspection.State.INTACT)
                    list.add(new Face(new BlockPos(s.x(),s.y(),s.z()),p.door(),p.phase()==Phase.FAILED));
                return list.size()>=LIMIT;
            });
            if(list.isEmpty()&&!watching.remove(player)&&!force)return;
            if(!list.isEmpty())watching.add(player);
            CHANNEL.send(PacketDistributor.PLAYER.with(()->player),new View(dim,list));
        }catch(RuntimeException error){
            if(!warned)ExpeditionBridge.LOGGER.warn("Rift display unavailable, retaining native renderer",error);
            warned=true;
        }
    }
}
