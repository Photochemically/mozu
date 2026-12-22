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

/** Generation supplies immutable coordinates. Only the server tick may read
 * finished roofs or call the normal managed entrance writer. */
public final class CityRoofs {
    private CityRoofs(){}
    private static final int[] DX={0,1,0,-1},DZ={-1,0,1,0};
    private static final Map<MinecraftServer,LinkedHashMap<UUID,RoofBook.Section>> RECENT=new IdentityHashMap<>();
    public static void stopped(MinecraftServer server){RECENT.remove(server);}
    static Collection<RoofBook.Section> recent(MinecraftServer server) {
        var rows=RECENT.get(server);return rows==null?List.of():List.copyOf(rows.values());
    }
    static void offer(ServerLevel level,RoofBook.Section s) {
        var server=level.getServer();
        server.execute(()->{
            if(server.overworld()!=level||!SkylineHooks.active(level))return;
            var id=s.id(level.getSeed());
            var recent=RECENT.computeIfAbsent(server,k->new LinkedHashMap<>());
            recent.putIfAbsent(id,s);
            if(recent.size()>32)recent.remove(recent.keySet().iterator().next());
            if(!NaturalEntryConfig.enabled())return; // diagnostic geometry only, never replay on enable
            var data=ExpeditionSavedData.get(server);
            if(!data.naturalAttempted(id)&&data.get(id)==null)data.roofs().add(s);
        });
    }
    private static boolean safe(ServerLevel level,RoofSite.Spot spot) {
        var pos=new BlockPos(spot.x(),spot.y(),spot.z());
        int f=spot.facing();
        // Neither a functional block nor an inventory may become protected footing.
        for(int i=-1;i<=2;i++)for(int j=-1;j<=1;j++) {
            var floor=pos.offset(i*DX[f]+j*DZ[f],-1,i*DZ[f]+j*DX[f]);
            var state=level.getBlockState(floor);
            if(state.hasBlockEntity()||state.hasAnalogOutputSignal()||state.isSignalSource())return false;
        }
        return NaturalEntranceSite.safe(level,pos)&&NaturalEntranceSite.safe(level,pos.offset(DX[f],0,DZ[f]))
                &&level.getEntities(null,new net.minecraft.world.phys.AABB(pos).expandTowards(0,1,0)).isEmpty();
    }
    static Optional<RoofSite.Spot> find(ServerLevel level,LevelChunk chunk,RoofBook.Section s) {
        return find(level,chunk,s,spot->true);
    }
    private static Optional<RoofSite.Spot> find(ServerLevel level,LevelChunk chunk,RoofBook.Section s,
                                                java.util.function.Predicate<RoofSite.Spot> clearance) {
        var initial=Skyline.candidate(level.getSeed(),s.root().x(),s.root().z(),0,0);
        return RoofSite.find(s,initial.facing(),(x,z)->chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x&15,z&15)+1,
                spot->clearance.test(spot)&&safe(level,spot));
    }
    /** Only this session's actual generator callbacks qualify. The command
     * performs its permission and development-world checks before calling. */
    public record Trial(NaturalEntryPlan.Candidate proposal,BlockPos pos) {}
    public static Trial trial(ServerLevel level,BlockPos feet) {
        if(NaturalEntryConfig.enabled()||!SkylineHooks.active(level))
            throw new IllegalStateException("需要独立的 mozu_survival 主世界，并保持自然入口关闭");
        var data=ExpeditionSavedData.get(level.getServer());
        for(var s:recent(level.getServer())) {
            if(s.x()!=(feet.getX()>>4)||s.z()!=(feet.getZ()>>4))continue;
            var id=s.id(level.getSeed());
            if(data.get(id)!=null||data.naturalAttempted(id))throw new IllegalStateException("本楼已经登记过入口，不重建");
            var chunk=level.getChunkSource().getChunkNow(s.x(),s.z());
            if(chunk==null)break;
            int distance=data.naturalPolicy()==null?NaturalEntryConfig.policy().minDistance():data.naturalPolicy().minDistance();
            var spot=find(level,chunk,s,p->!data.nearby(SourceDimensions.OVERWORLD,p.x(),p.z(),distance))
                    .orElseThrow(()->new IllegalStateException("屋面缺少安全落位或与已有入口过近"));
            var pos=new BlockPos(spot.x(),spot.y(),spot.z());
            if(Math.abs(feet.getY()-pos.getY())>6)throw new IllegalStateException("请到楼顶后再试");
            return new Trial(Skyline.candidate(level.getSeed(),s.root().x(),s.root().z(),spot.x(),spot.z(),spot.facing()),pos);
        }
        throw new IllegalStateException("请到本次运行中新生成并由 skyline 记录的完整八层楼顶");
    }
    private static void defer(RoofBook book,RoofBook.Section s,RoofBook.State reason) {
        if(book.blocked(s,reason))ExpeditionBridge.LOGGER.warn("Tower entrance deferred for {} at chunk {},{} ({})",
                s.root().id(),s.x(),s.z(),reason);
    }
    public static void tick(ServerLevel level,ExpeditionSavedData data,int distance) {
        var book=data.roofs();
        if(book.ready()==0||!DungeonCatalogLoader.current().enabled()||!SkylineHooks.active(level))return;
        var s=book.poll();
        var id=s.id(level.getSeed());
        if(data.get(id)!=null||data.naturalAttempted(id)){book.finish(s);return;}
        var chunk=level.getChunkSource().getChunkNow(s.x(),s.z());
        if(chunk==null)return; // pending; woken by the next full chunk load
        try {
            boolean[] nearby={false};
            var chosen=find(level,chunk,s,point->{
                boolean blocked=data.nearby(SourceDimensions.OVERWORLD,point.x(),point.z(),distance);
                if(blocked)nearby[0]=true;
                return !blocked;
            });
            if(chosen.isEmpty()){defer(book,s,nearby[0]?RoofBook.State.SPACING:RoofBook.State.NO_SITE);return;}
            var spot=chosen.get();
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
