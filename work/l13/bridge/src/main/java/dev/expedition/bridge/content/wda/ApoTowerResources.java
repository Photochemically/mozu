package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.ApoTowerPilot;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.pools.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import java.io.*;
import java.util.*;

/** Apotheosis 7.4.8. Both the active holder and the pack resources must match before reservation. */
record ApoTowerResources(String template,String structure,String pool) {
    static final String PROCESSOR="apotheosis:item_frame_gems";
    static final String PROCESSOR_CLASS="dev.shadowsoffire.apotheosis.adventure.gen.ItemFrameGemsProcessor";
    static final String PROCESSOR_SHA="469a3826ac60db394240d4652fc519bd27c9ec6da79daf5a18158f703ec66e66";
    static final String LOOT_SHA="2e7c13e6484232d420d8c38ece586f379de1df0846adaaee35bd5313e66473c8";

    static ApoTowerResources pins(ApoTowerPilot pilot) {
        return switch(pilot) {
            case SPRUCE -> new ApoTowerResources(
                    "deca62d14d28294db3ac4c5ebd12b0a6cc8978b6500b768cf773f7f1f102fb68",
                    "1a9385155ff27c0e53ab9ed9ee8b65ceb7ded1ae4c14edfaf4b5c6ff6a20b571",
                    "9bbdc85e03a99efc7a9023fcc06749b86a16762fefb598a886ef50cdafb4854e");
            case LEAF -> new ApoTowerResources(
                    "38f64271eabbdd0534b9caadb9282adb40fa6f672927450e045c5bd2a0a1b803",
                    "67e9e71e9e9520c85960c9da97c7f766df4e64e239021109bd09cfab57c9c3eb",
                    "bf4b6d76c9c6bf6e6b7cd4095262f39857179b7884c0697ff43766cab4adab9e");
            case MAIN -> new ApoTowerResources(
                    "e389698d7bdcc17d378bb018d8d930db871982f344ea14ca8993882fda891d6b",
                    "48820ee840d751a71d923df939e2a5c5b4ddeb22de66053f564c24d6d46a7208",
                    "b23c25ed7500c022aceb7cb69a8526860fb1eb0293ab823c2ea8ad4a0945a688");
            case SAND -> new ApoTowerResources(
                    "90c20e21ef2f3d25f12700aa4fdfc8a895af7bf67f9f7dcad7272b777f50fd71",
                    "4f006af59dcab6cbd083e0a77bdeb7524d21afa4d98e86d236403f0e1fe473b4",
                    "8104e1ed48fc1ef367084fcbe6d44d8abd216c0b0c57196cb2de48f0e92301bd");
        };
    }

    static void validateElement(ApoTowerPilot pilot, RegistryAccess registries, StructurePoolElement element) {
        if(element.getClass()!=SinglePoolElement.class || element.getProjection()!=StructureTemplatePool.Projection.RIGID)
            throw new IllegalArgumentException("Expected a rigid Apotheosis tower");
        var encoded=StructurePoolElement.CODEC.encodeStart(RegistryOps.create(NbtOps.INSTANCE,registries),element)
                .getOrThrow(false,message->{throw new IllegalArgumentException(message);});
        if(!(encoded instanceof CompoundTag tag) || !matchesElement(pilot,tag))
            throw new IllegalArgumentException("Tower template or gem processor changed");
    }

    static boolean matchesElement(ApoTowerPilot pilot,CompoundTag tag) {
        return pilot.target.equals(tag.getString("location")) && PROCESSOR.equals(tag.getString("processors"));
    }

    private record Verified(StructureTemplate original,CompoundTag saved,StructureProcessor processor) {}

    void validate(ApoTowerPilot pilot,MinecraftServer server) {
        verify(pilot,server);
    }

    private Verified verify(ApoTowerPilot pilot,MinecraftServer server) {
        var key=ResourceLocation.parse(pilot.target);
        var list=server.registryAccess().registryOrThrow(Registries.PROCESSOR_LIST).get(ResourceLocation.parse(PROCESSOR));
        if(list==null || list.list().size()!=1 || !PROCESSOR_CLASS.equals(list.list().get(0).getClass().getName()))
            throw new IllegalArgumentException("Missing or changed Apotheosis adventure processor");
        var processor=list.list().get(0);
        try {
            BicResources.read(server,"apotheosis:worldgen/structure/"+key.getPath()+".json",structure);
            BicResources.read(server,"apotheosis:worldgen/template_pool/"+key.getPath()+".json",pool);
            BicResources.read(server,"apotheosis:worldgen/processor_list/item_frame_gems.json",PROCESSOR_SHA);
            BicResources.read(server,"apotheosis:loot_tables/chests/tome_tower.json",LOOT_SHA);
            var bytes=BicResources.read(server,"apotheosis:structures/"+key.getPath()+".nbt",template);
            var raw=NbtIo.readCompressed(new ByteArrayInputStream(bytes));
            BicResources.checkRegistrations(raw,id->BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(id)),
                    id->BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(id)));
            var manager=server.getStructureManager();
            var original=manager.readStructure(raw);
            var saved=original.save(new CompoundTag()).copy();
            var active=manager.get(key).orElseThrow().save(new CompoundTag());
            if(!sameTemplate(saved,active))throw new IllegalArgumentException("Shadowed Apotheosis tower");

            return new Verified(original,saved,processor);
        } catch(IOException e) {
            throw new IllegalArgumentException("Cannot read Apotheosis tower",e);
        }
    }

    ApoTowerLayout prepare(ApoTowerPilot pilot, WdaTemplatePiece root, ServerLevel target, long seed) {
        var verified=verify(pilot,target.getServer());
        var saved=verified.saved();
        // Only the actual build rolls gems. The migration preflight never calls a processor.
        var frames=ApoTowerFrames.roll(saved,seed,(info,randomSeed)->verified.processor().processEntity(
                target,net.minecraft.core.BlockPos.ZERO,info,info,
                new StructurePlaceSettings().setRandom(RandomSource.create(randomSeed)),verified.original()));
        saved.put("entities",new ListTag());
        return new ApoTowerLayout(pilot,root.origin(),root.rotation(),target.getServer().getStructureManager().readStructure(saved),frames);
    }

    static boolean sameTemplate(CompoundTag expected, CompoundTag active) {
        // A prior overworld generation can leave these four fields on cached frames. Never
        // normalize the manager's tags in place or use its previous gems for the next tower.
        var copy=active.copy();
        var frames=copy.getList("entities",Tag.TAG_COMPOUND);
        var originals=expected.getList("entities",Tag.TAG_COMPOUND);
        if(frames.size()!=4 || originals.size()!=4)return false;
        for(int i=0;i<4;i++) {
            var tag=frames.getCompound(i).getCompound("nbt");
            var source=originals.getCompound(i).getCompound("nbt");
            if(!tag.contains("Item"))continue;
            var item=tag.getCompound("Item");
            if(!tag.contains("Item",Tag.TAG_COMPOUND) || !ApoTowerFrames.gem(item))return false;
            tag.remove("Item");
            for(String axis:List.of("TileX","TileY","TileZ")) {
                if(!tag.contains(axis,Tag.TAG_INT))return false;
                tag.putInt(axis,source.getInt(axis));
            }
        }
        return expected.equals(copy);
    }
}
