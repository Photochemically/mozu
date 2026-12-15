package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.CaravanPilot;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.*;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.pools.*;
import java.io.*;
import java.security.*;
import java.util.HexFormat;

/** Only this exact upstream jigsaw may use inline processors. Normal WDA validation stays strict. */
final class CaravanResources {
    private CaravanResources() {}
    static final String TEMPLATE_SHA = "615e6e3bf70263beb440ac405727b5dc7aa58a2af9307885421f548677e7eb71";
    static final String STRUCTURE_SHA = "aae671e25d88311630b261dbc151946b9cd09c26a1ab8f7ff47b3e8a181eec27";
    static final String POOL_SHA = "f1e09d79c491550973a36a03053e4574da2e850d75755ac9417b8109d3411896";
    static final String LOOT_SHA = "37c752d921273b29d0946c4f8cec795c7c4a90ecf72129af50b66b50705a42e0";

    static void validate(MinecraftServer server) {
        try {
            read(server,"born_in_chaos_v1:worldgen/structure/clown_caravan_plains.json",STRUCTURE_SHA);
            read(server,"born_in_chaos_v1:worldgen/template_pool/clown_caravan_plains.json",POOL_SHA);
            read(server,"minecraft:loot_tables/chests/shater.json",LOOT_SHA);
            byte[] bytes=read(server,"born_in_chaos_v1:structures/clown_caravan.nbt",TEMPLATE_SHA);
            // A saved structure can shadow a pack resource. Compare both after the same vanilla load.
            var manager=server.getStructureManager();
            var expected=manager.readStructure(NbtIo.readCompressed(new ByteArrayInputStream(bytes)));
            var actual=manager.get(ResourceLocation.parse(CaravanPilot.TEMPLATE)).orElseThrow();
            if(!expected.save(new CompoundTag()).equals(actual.save(new CompoundTag())))
                throw new IllegalArgumentException("Active caravan template differs from the audited BiC resource");
        } catch(IOException e) {
            throw new IllegalArgumentException("Cannot read pinned BiC caravan resources",e);
        }
    }

    private static byte[] read(MinecraftServer server,String path,String sha) throws IOException {
        var resource=server.getResourceManager().getResourceOrThrow(ResourceLocation.parse(path));
        try(var in=resource.open()) {
            byte[] bytes=in.readNBytes(1024*1024);
            if(in.read()!=-1 || !matches(bytes,sha))throw new IllegalArgumentException("Changed caravan resource "+path);
            return bytes;
        }
    }

    static boolean matches(byte[] bytes,String expected) {
        try {
            return expected.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        } catch(NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static void validateElement(RegistryAccess registries, StructurePoolElement element) {
        if(element.getClass()!=SinglePoolElement.class || element.getProjection()!=StructureTemplatePool.Projection.RIGID)
            throw new IllegalArgumentException("Expected the original rigid caravan element");
        var encoded=StructurePoolElement.CODEC.encodeStart(RegistryOps.create(NbtOps.INSTANCE,registries),element)
                .getOrThrow(false,message->{throw new IllegalArgumentException(message);});
        if(!(encoded instanceof CompoundTag tag) || !originalElement(tag))
            throw new IllegalArgumentException("Unexpected caravan template or inline processors");
    }

    static boolean originalElement(CompoundTag element) {
        if(!CaravanPilot.TEMPLATE.equals(element.getString("location")))return false;
        // Processor list codecs can represent a direct holder as a list or as {processors: [...]}.
        Tag raw=element.get("processors");
        if(raw instanceof CompoundTag container)raw=container.get("processors");
        if(!(raw instanceof ListTag list) || list.size()!=1)return false;
        var ignore=list.getCompound(0);
        var blocks=ignore.getList("blocks",Tag.TAG_COMPOUND);
        return "minecraft:block_ignore".equals(ignore.getString("processor_type")) && blocks.size()==1
                && "minecraft:structure_block".equals(blocks.getCompound(0).getString("Name"));
    }
}
