package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.EngineerLoot;
import dev.expedition.bridge.domain.TechSupplies;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.storage.LevelResource;

/** IE exposes its backing list to handlers and packs that list on break, bypassing vanilla accessors. */
public final class CrateAccess {
    private CrateAccess(){}
    private static final ThreadLocal<RandomizableContainerBlockEntity> DROP=new ThreadLocal<>();
    static boolean dropping(RandomizableContainerBlockEntity box){return DROP.get()==box;}
    public static void unpack(Object self,boolean drop){
        if(!(self instanceof RandomizableContainerBlockEntity box) || !(box.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()
                || !EngineerLoot.crate(ExteriorFill.kind(box)) || DROP.get()==box)return;
        boolean field=TechSupplies.DIMENSION.equals(level.dimension().location().toString());
        if(field?!box.getPersistentData().contains(GemLedger.MARK):ExteriorFill.ticket(box)==null)return;
        var pos=box.getBlockPos();
        if(!level.hasChunkAt(pos))return;
        var present=level.getBlockEntity(pos);
        if((present!=box || box.isRemoved()) && (!drop || present!=null && present!=box))return;
        var saved=box.saveWithoutMetadata();
        if(!EngineerLoot.ROOT.equals(saved.getString("LootTable")))return;
        long seed=saved.getLong("LootTableSeed");
        if(field){
            var data=saved.getCompound("ForgeData");
            var source=data.getCompound(GemLedger.MARK);
            if(!GemFill.careerCrate(box)||!source.hasUUID("Portal"))return;
            var portal=ExpeditionSavedData.get(level.getServer()).get(source.getUUID("Portal"));
            var site=new TechSupplies.Site(pos.getX(),pos.getY(),pos.getZ(),EngineerLoot.ROOT);
            var owner=GemLedger.marker(data,site,portal);
            var ledger=level.getDataStorage().get(GemLedger::load,GemLedger.NAME);
            if(owner==null||ledger==null||!ledger.pending(portal,site,seed,owner))return;
        }else if(Cargo.resolve(level,box,EngineerLoot.ROOT,seed)==null)return;
        try {DevelopmentWorldGate.require(level.getServer().getWorldPath(LevelResource.ROOT));}
        catch(Exception noMarker){return;}
        // Forge can compute drops after detaching the block. Only this precise, signed call may use it.
        var prior=DROP.get();
        if(drop)DROP.set(box);
        try {box.unpackLootTable(null);}
        finally {if(drop){if(prior==null)DROP.remove();else DROP.set(prior);}}
    }
}
