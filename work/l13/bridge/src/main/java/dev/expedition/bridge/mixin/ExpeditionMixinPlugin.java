package dev.expedition.bridge.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import java.util.List;
import java.util.Set;

/**
 * Applies the optional Create disassembly guard only when the Create runtime is actually
 * present; instances without Create must not fail mixin application.
 */
public final class ExpeditionMixinPlugin implements IMixinConfigPlugin {
    private static final String CREATE_ENTITY = "com.simibubi.create.content.contraptions.AbstractContraptionEntity";
    private static final String CREATE_GUARD = "dev.expedition.bridge.mixin.CreateDisassemblyGuardMixin";
    private static final String SEISMIC_WAVE = "fuzs.mutantmonsters.core.SeismicWave";
    private static final String SEISMIC_GUARD = "dev.expedition.bridge.mixin.SeismicWaveGuardMixin";
    private static final String MUTANT_ENDERMAN = "fuzs.mutantmonsters.world.entity.mutant.MutantEnderman";
    private static final Set<String> MM_P2_GUARDS = Set.of(
            "dev.expedition.bridge.mixin.EndersoulCloneFamilyMixin",
            "dev.expedition.bridge.mixin.EndermanTeleportGuardMixin",
            "dev.expedition.bridge.mixin.EndermanRequestMixin",
            "dev.expedition.bridge.mixin.EndermanGoalMixin",
            "dev.expedition.bridge.mixin.EndermanSmashMixin");
    private static final String MUTANT_CREEPER = "fuzs.mutantmonsters.world.entity.mutant.MutantCreeper";
    private static final Set<String> MM_P3_GUARDS = Set.of(
            "dev.expedition.bridge.mixin.CreeperMinionFamilyMixin",
            "dev.expedition.bridge.mixin.MutantCreeperDeathMixin",
            "dev.expedition.bridge.mixin.CreeperRewardEggMixin",
            "dev.expedition.bridge.mixin.MutantCreeperLightningGuardMixin");

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if(mixinClassName.equals("dev.expedition.bridge.mixin.JeiSearchPathMixin")){
            var loader=ExpeditionMixinPlugin.class.getClassLoader();
            return loader.getResource(targetClassName.replace('.','/')+".class")!=null
                && loader.getResource("mezz/jei/core/search/BakedSubstringIndexBuilder.class")!=null
                && loader.getResource("net/mezzdev/bakedsubstring/BakedSubstringIndex.class")==null;
        }
        if(mixinClassName.equals("dev.expedition.bridge.mixin.JeiSocketPathMixin")){
            var loader=ExpeditionMixinPlugin.class.getClassLoader();
            return loader.getResource(targetClassName.replace('.','/')+".class")!=null
                && loader.getResource("dev/shadowsoffire/apotheosis/adventure/socket/SocketingRecipe.class")!=null;
        }
        if(mixinClassName.startsWith("dev.expedition.bridge.mixin.") && (mixinClassName.endsWith("PathMixin")
                ||mixinClassName.endsWith(".CityReserveMixin")||mixinClassName.endsWith(".CityFeatureMixin")))
            return ExpeditionMixinPlugin.class.getClassLoader().getResource(targetClassName.replace('.','/')+".class")!=null;
        if(mixinClassName.equals("dev.expedition.bridge.mixin.EngineerCrateMixin"))
            return ExpeditionMixinPlugin.class.getClassLoader().getResource(
                    "blusunrize/immersiveengineering/common/blocks/wooden/WoodenCrateBlockEntity.class")!=null;
        if ("dev.expedition.bridge.mixin.AffixAppendMixin".equals(mixinClassName)
                || "dev.expedition.bridge.mixin.AffixConversionMixin".equals(mixinClassName))
            return ExpeditionMixinPlugin.class.getClassLoader().getResource(targetClassName.replace('.','/')+".class")!=null;
        if ("dev.expedition.bridge.mixin.GemAppendMixin".equals(mixinClassName)) {
            return ExpeditionMixinPlugin.class.getClassLoader().getResource(
                    "dev/shadowsoffire/apotheosis/adventure/loot/GemLootModifier.class") != null;
        }
        if ("dev.expedition.bridge.mixin.ApothCageObservationMixin".equals(mixinClassName)) {
            return ExpeditionMixinPlugin.class.getClassLoader().getResource(
                    "dev/shadowsoffire/apotheosis/spawn/spawner/ApothSpawnerTile$SpawnerLogicExt.class") != null;
        }
        if (CREATE_GUARD.equals(mixinClassName)) {
            // Lookup only the class resource. Defining the class here loads Entity before Create can mix into it.
            return ExpeditionMixinPlugin.class.getClassLoader()
                    .getResource(CREATE_ENTITY.replace('.', '/') + ".class") != null;
        }
        if (SEISMIC_GUARD.equals(mixinClassName)) {
            // The P1 mutant-zombie terrain guard only exists with Mutant Monsters present.
            return ExpeditionMixinPlugin.class.getClassLoader()
                    .getResource(SEISMIC_WAVE.replace('.', '/') + ".class") != null;
        }
        if (MM_P2_GUARDS.contains(mixinClassName)) {
            // P2 clone admission and teleport containment only exist with Mutant Monsters present.
            return ExpeditionMixinPlugin.class.getClassLoader()
                    .getResource(MUTANT_ENDERMAN.replace('.', '/') + ".class") != null;
        }
        if ("dev.expedition.bridge.mixin.ManagedLightningMixin".equals(mixinClassName)) {
            var loader=ExpeditionMixinPlugin.class.getClassLoader();
            return loader.getResource(MUTANT_CREEPER.replace('.', '/') + ".class")!=null
                    || loader.getResource("net/mcreator/borninchaosv/procedures/SerPumpkinheadGProcedure.class")!=null;
        }
        if (MM_P3_GUARDS.contains(mixinClassName)) {
            // P3 minion ledger and charged-creeper lightning containment only exist with Mutant Monsters present.
            return ExpeditionMixinPlugin.class.getClassLoader()
                    .getResource(MUTANT_CREEPER.replace('.', '/') + ".class") != null;
        }
        return true;
    }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
