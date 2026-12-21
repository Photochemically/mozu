package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.RoomOrigin;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.feature.*;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(MonsterRoomFeature.class)
public abstract class MonsterRoomMixin {
    @Inject(method={"place","m_142674_"},at={
            @At(value="INVOKE",shift=At.Shift.AFTER,target="Lnet/minecraft/world/level/block/entity/RandomizableContainerBlockEntity;setLootTable(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Lnet/minecraft/resources/ResourceLocation;)V"),
            @At(value="INVOKE",shift=At.Shift.AFTER,target="Lnet/minecraft/world/level/block/entity/RandomizableContainerBlockEntity;m_222766_(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Lnet/minecraft/resources/ResourceLocation;)V")},
            locals=LocalCapture.CAPTURE_FAILHARD,require=1,allow=1,remap=false)
    private void expedition$roomPlaced(FeaturePlaceContext<?> ctx,CallbackInfoReturnable<Boolean> ci,
            Predicate<?> replace,BlockPos center,RandomSource random,WorldGenLevel level,
            int a,int b,int c,int d,int e,int f,int g,int h,int i,int j,int k,int l,int m,int n,int o,BlockPos box) {
        RoomOrigin.placed(ctx,box);
    }
    @Inject(method={"place","m_142674_"},at={
            @At(value="INVOKE",shift=At.Shift.AFTER,target="Lnet/minecraft/world/level/block/entity/SpawnerBlockEntity;setEntityId(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/util/RandomSource;)V"),
            @At(value="INVOKE",shift=At.Shift.AFTER,target="Lnet/minecraft/world/level/block/entity/SpawnerBlockEntity;m_252803_(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/util/RandomSource;)V")},
            require=1,allow=1,remap=false)
    private void expedition$roomFinish(FeaturePlaceContext<?> ctx,CallbackInfoReturnable<Boolean> ci) {
        RoomOrigin.finish(ctx);
    }
}
