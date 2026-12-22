package dev.expedition.bridge.city;

import java.nio.file.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.SpawnData;

/** Decode the actual step printed by the field helper, using Minecraft's codecs without starting a world. */
public final class CityCageFixture {
    public static void main(String[] args) throws Exception {
        var command=Files.readString(Path.of(args[0]));
        var root=TagParser.parseTag(command.substring(command.indexOf('{'),command.lastIndexOf('}')+1));
        var data=SpawnData.CODEC.parse(NbtOps.INSTANCE,root.getCompound("SpawnData")).getOrThrow(false,
                message->{throw new IllegalArgumentException(message);});
        var light=data.getCustomSpawnRules().orElseThrow();
        for(int i=0;i<=15;i++)if(!light.blockLightLimit().isValueInRange(i)||!light.skyLightLimit().isValueInRange(i))
            throw new IllegalStateException("Light mismatch");
        var entity=data.getEntityToSpawn();
        var p=entity.getList("Pos",Tag.TAG_DOUBLE);
        if(!"minecraft:zombie".equals(entity.getString("id"))||!"L12C".equals(entity.getList("Tags",Tag.TAG_STRING).getString(0))
                ||p.size()!=3||p.getDouble(0)!=-1.5||p.getDouble(1)!=72||p.getDouble(2)!=65.5
                ||root.getShort("SpawnCount")!=1||root.getShort("Delay")!=60
                ||root.getShort("MinSpawnDelay")!=30000||root.getShort("MaxSpawnDelay")!=30001)
            throw new IllegalStateException("Spawner fixture mismatch");
        System.out.println("City control fixture decoded by Minecraft SpawnData");
    }
}
