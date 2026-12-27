package dev.expedition.bridge.storage;

import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Persist generation intent before allocation. Native DD identity is validated independently on reuse. */
public final class PortalCheckpoint {
    private PortalCheckpoint() {}
    public static void write(MinecraftServer server, ExpeditionSavedData data) throws IOException {
        if(!server.isSameThread())throw new IllegalStateException("Checkpoint off server thread");
        store(data,server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(ExpeditionSavedData.NAME+".dat"),
                SharedConstants.getCurrentVersion().getDataVersion().getVersion());
    }
    /** A secondary save failure must not skip queue completion or hide the original generation failure.
     * Normal commits, including the READY barrier, still propagate all errors. */
    public static void afterFailure(MinecraftServer server,ExpeditionSavedData data,Throwable original) {
        afterFailure(data,original,()->write(server,data));
    }
    @FunctionalInterface interface FailureSave { void write() throws IOException; }
    static void afterFailure(ExpeditionSavedData data,Throwable original,FailureSave save) {
        data.setDirty();
        try { save.write(); }
        catch(IOException|RuntimeException secondary) {
            data.setDirty();
            if(secondary!=original)original.addSuppressed(secondary);
        }
    }

    static void store(ExpeditionSavedData data,java.nio.file.Path target,int version) throws IOException {
        // A failed explicit checkpoint must be retried even when the caller just
        // committed a different snapshot. Clear dirty only after replacement.
        data.setDirty();
        var directory=target.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        var temporary=Files.createTempFile(directory,"expedition_bridge-",".tmp");
        try {
            var root=new CompoundTag();root.put("data",data.save(new CompoundTag()));
            root.putInt("DataVersion",version);
            NbtIo.writeCompressed(root,temporary.toFile());
            // Fail before allocation if the filesystem cannot safely replace our own checkpoint.
            Files.move(temporary,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            data.setDirty(false);
        } finally { Files.deleteIfExists(temporary); }
    }
}
