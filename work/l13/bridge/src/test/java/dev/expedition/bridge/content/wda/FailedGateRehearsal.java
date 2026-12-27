package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;

/** Explicit offline, read-only drill. The hypothetical checkpoint never reaches the save directory. */
public final class FailedGateRehearsal {
    private static CompoundTag read(Path file) throws IOException {
        var tag=NbtIo.readCompressed(file.toFile());
        if(!tag.contains("data",Tag.TAG_COMPOUND))throw new IOException("Missing journal body");
        return tag.getCompound("data");
    }
    public static void main(String[] args) throws IOException {
        var root=Paths.get(Objects.requireNonNull(System.getenv("MOZU_REVIEW_WORLD"),"Set MOZU_REVIEW_WORLD"));
        if(!root.isAbsolute()||!Files.isRegularFile(root.resolve("level.dat")))throw new IOException("Expected closed isolated world");
        var source=read(root.resolve("data/expedition_bridge.dat"));
        var rewards=read(root.resolve("dimensions/dimdoors/dungeon_pockets/data/expedition_gem_budget.dat"));
        var gems=GemLedger.load(rewards);
        var ledger=ExpeditionSavedData.load(source.copy());
        int held=0,eligible=0,blocked=0;
        for(var original:ledger.records()){
            if(original.phase()!=PortalRecord.Phase.FAILED)continue;
            var data=ExpeditionSavedData.load(source.copy());
            var p=data.get(original.id());
            var check=RecoveryReview.inspect(p,data.travel(),data.records());
            if(check.action()==RecoveryReview.Action.HOLD||p.destination()!=null&&
                    gems.conflictsWithRecovery(p.id(),p.destination().nativePocketId())){
                blocked++;continue;
            }
            var before=data.save(new CompoundTag());
            var failure=new IOException("simulated checkpoint failure");
            try {
                p.reopen(check.action(),()->{throw failure;});
                throw new AssertionError("Unexpected success");
            } catch(IOException ex){
                if(ex!=failure||!before.equals(data.save(new CompoundTag())))throw new AssertionError("Rollback drift");
            }
            p.reopen(check.action(),()->{
                var after=data.save(new CompoundTag());
                if(!before.get("Travel").equals(after.get("Travel")))throw new AssertionError("Changed travel journal");
                var restored=ExpeditionSavedData.load(after).get(original.id());
                if(restored.phase()!=PortalRecord.Phase.NEW||restored.destination()!=null||
                        !restored.returnAnchors().equals(original.returnAnchors())||
                        !restored.visits().snapshot().equals(original.visits().snapshot())||
                        !restored.entrance().equals(original.entrance())||restored.seed()!=original.seed())
                    throw new AssertionError("Reopen drift");
                if(original.selection()!=null&&!restored.selection().content().id().equals(original.selection().content().id()))
                    throw new AssertionError("Changed candidate");
            });
            held+=check.held();eligible++;
        }
        System.out.println("Read-only recovery rehearsal: journal candidates="+eligible+", retained draws="+held+
                ", held gates="+blocked+". No live entrance, occupancy or DD verification.");
    }
}
