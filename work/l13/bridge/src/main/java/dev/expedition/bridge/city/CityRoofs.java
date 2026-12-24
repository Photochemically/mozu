package dev.expedition.bridge.city;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.content.DungeonCatalogLoader;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.portal.NaturalEntranceFactory;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import dev.expedition.bridge.worldgen.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Generation supplies immutable coordinates. Only the server tick may read
 * finished roofs or call the normal managed entrance writer. */
public final class CityRoofs {
    private CityRoofs(){}
    private static final Map<MinecraftServer,Inbox> INBOXES=new ConcurrentHashMap<>();
    private static final Map<MinecraftServer,Recent> RECENT=new IdentityHashMap<>();
    /** Publish geometry before returning from the generation callback. Whichever
     * runs first, the scheduled task or the chunk-load consumer, takes it once. */
    static final class Inbox {
        final UUID session=UUID.randomUUID();
        private final Map<Long,RoofBook.Section> incoming=new ConcurrentHashMap<>();
        boolean offer(RoofBook.Section section){return incoming.putIfAbsent(section.chunk(),section)==null;}
        RoofBook.Section take(long chunk){return incoming.remove(chunk);}
    }
    static final class Recent {
        private final LinkedHashMap<UUID,Map<Long,RoofBook.Section>> rows=new LinkedHashMap<>(32,0.75f,true);
        void add(long seed,RoofBook.Section s) {
            rows.computeIfAbsent(s.id(seed),k->new LinkedHashMap<>()).putIfAbsent(s.chunk(),s);
            if(rows.size()>32)rows.remove(rows.keySet().iterator().next());
        }
        Collection<RoofBook.Section> representatives(){
            return rows.values().stream().map(parts->parts.values().iterator().next()).toList();
        }
        RoofBook.Section at(long key){
            for(var parts:rows.values())if(parts.containsKey(key))return parts.get(key);
            return null;
        }
    }
    public static void starting(MinecraftServer server){INBOXES.put(server,new Inbox());}
    static UUID session(MinecraftServer server){
        var inbox=INBOXES.get(server);return inbox==null?null:inbox.session;
    }
    public static void stopped(MinecraftServer server){INBOXES.remove(server);RECENT.remove(server);}
    static Collection<RoofBook.Section> recent(MinecraftServer server) {
        var rows=RECENT.get(server);return rows==null?List.of():rows.representatives();
    }
    static void offer(ServerLevel level,RoofBook.Section s) {
        var server=level.getServer();
        var inbox=INBOXES.get(server);
        if(inbox!=null&&inbox.offer(s))server.execute(()->accept(level,s.chunk()));
    }
    public static void accept(ServerLevel level,long chunk) {
        var server=level.getServer();
        if(!server.isSameThread())throw new IllegalStateException("Off-thread city roof handoff");
        var inbox=INBOXES.get(server);
        if(inbox==null||server.overworld()!=level)return;
        var s=inbox.take(chunk);
        if(s==null||!SkylineHooks.active(level))return;
        RECENT.computeIfAbsent(server,k->new Recent()).add(level.getSeed(),s);
        if(!dev.expedition.bridge.worldgen.TowerRouting.entries(level))return; // diagnostic geometry only, never replay on enable
        var data=ExpeditionSavedData.get(server);
        var id=s.id(level.getSeed());
        if(!data.naturalAttempted(id)&&data.get(id)==null)data.roofs().add(s);
    }
    static boolean observed(ServerLevel level,RoofBook.Section s){
        var rows=RECENT.get(level.getServer());return rows!=null&&s.equals(rows.at(s.chunk()));
    }
    private static boolean safe(ServerLevel level,LevelChunk chunk,int x,int y,int z) {
        var pos=new BlockPos(x,y,z);
        // Neither a functional block nor an inventory may become protected footing.
        for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++) {
            var state=chunk.getBlockState(pos.offset(i,-1,j));
            if(state.hasBlockEntity()||state.hasAnalogOutputSignal()||state.isSignalSource())return false;
        }
        return NaturalEntranceSite.safe(level,pos);
    }
    static int spacing(ExpeditionSavedData data) {
        return data.naturalPolicy()==null?NaturalEntryConfig.policy().minDistance():data.naturalPolicy().minDistance();
    }
    static RoofSite.Survey survey(ServerLevel level,LevelChunk chunk,RoofBook.Section s,ExpeditionSavedData data) {
        if(chunk.getPos().toLong()!=s.chunk())throw new IllegalArgumentException("Wrong roof section");
        var initial=Skyline.candidate(level.getSeed(),s.root().x(),s.root().z(),0,0);
        int distance=spacing(data);
        return RoofSite.survey(s,initial.facing(),(x,z)->chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x&15,z&15)+1,
                (x,y,z)->!data.nearby(SourceDimensions.OVERWORLD,x,z,distance),
                (x,y,z)->safe(level,chunk,x,y,z),
                (x,y,z)->level.getEntities(null,new net.minecraft.world.phys.AABB(new BlockPos(x,y,z)).expandTowards(0,1,0)).isEmpty());
    }
    /** Only this session's actual generator callbacks qualify. The command
     * performs its permission and development-world checks before calling. */
    public record Trial(NaturalEntryPlan.Candidate proposal,BlockPos pos) {}
    public static Trial trial(ServerLevel level,BlockPos feet) {
        if(dev.expedition.bridge.worldgen.TowerRouting.placing(level.getServer())||!SkylineHooks.active(level))
            throw new IllegalStateException("需要独立的 mozu_survival 主世界，并保持自然入口关闭");
        var data=ExpeditionSavedData.get(level.getServer());
        var rows=RECENT.get(level.getServer());
        var s=rows==null?null:rows.at(RoofBook.pack(feet.getX()>>4,feet.getZ()>>4));
        if(s!=null) {
            var id=s.id(level.getSeed());
            if(data.get(id)!=null||data.naturalAttempted(id))throw new IllegalStateException("本楼已经登记过入口，不重建");
            var chunk=level.getChunkSource().getChunkNow(s.x(),s.z());
            if(chunk==null)throw new IllegalStateException("楼顶所在区块尚未加载完毕");
            var survey=survey(level,chunk,s,data);
            var spot=survey.site();
            if(spot==null)throw new IllegalStateException(survey.result().message);
            var pos=new BlockPos(spot.x(),spot.y(),spot.z());
            if(!s.atRoof(feet.getY()))throw new IllegalStateException("请到楼顶后再试");
            return new Trial(Skyline.candidate(level.getSeed(),s.root().x(),s.root().z(),spot.x(),spot.z(),spot.facing()),pos);
        }
        throw new IllegalStateException("请到本次运行中新生成并由 skyline 记录的完整八层楼顶");
    }
    private static void defer(RoofBook book,RoofBook.Section s,RoofBook.State reason) {
        if(book.blocked(s,reason))ExpeditionBridge.LOGGER.warn("Tower entrance deferred for {} at chunk {},{} ({})",
                s.root().id(),s.x(),s.z(),reason);
    }
    public static void tick(ServerLevel level,ExpeditionSavedData data) {
        var book=data.roofs();
        book.resume(level.getGameTime());
        if(book.ready()==0||!dev.expedition.bridge.worldgen.TowerRouting.catalog(level.getServer()).enabled()||!SkylineHooks.active(level))return;
        var s=book.poll();
        var id=s.id(level.getSeed());
        if(data.get(id)!=null||data.naturalAttempted(id)){book.finish(s);return;}
        var chunk=level.getChunkSource().getChunkNow(s.x(),s.z());
        if(chunk==null){book.retry(s,level.getGameTime());return;}
        try {
            var result=survey(level,chunk,s,data);
            if(result.site()==null){
                if(result.result()==RoofSite.Result.OCCUPIED)book.retry(s,level.getGameTime());
                defer(book,s,switch(result.result()){
                    case OCCUPIED->RoofBook.State.OCCUPIED;
                    case SPACING->RoofBook.State.SPACING;
                    default->RoofBook.State.NO_SITE;
                });
                return;
            }
            var spot=result.site();
            var proposal=Skyline.candidate(level.getSeed(),s.root().x(),s.root().z(),spot.x(),spot.z(),spot.facing());
            // ManagedEntrancePlacement checkpoints the attempt, identity and NEW record
            // together before touching either half. No separate pre-placement flush.
            NaturalEntranceFactory.placeRoof(level,new BlockPos(spot.x(),spot.y(),spot.z()),proposal);
            book.finish(s);
        } catch(Exception failure) {
            if(data.get(id)!=null)book.finish(s); // existing portal recovery owns any partial write
            else defer(book,s,RoofBook.State.WRITE_ERROR);
            ExpeditionBridge.LOGGER.error("Tower entrance {} failed, no alternative door was drawn",id,failure);
        }
    }
}
