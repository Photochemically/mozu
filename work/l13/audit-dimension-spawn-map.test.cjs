// audit-dimension-spawn-map.test.cjs
// Unit tests for the dimension spawn map audit tool. Fixtures are handcrafted
// synthetic javap-style text modeling the MCreator predicate pattern found in the
// locked Born in Chaos 1.7.5 JAR; no decompiled third-party output is included.
'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const {
  parsePredicate,
  dimensionReachability,
  biomeWeightSummary,
  mmAddition,
  VANILLA_MONSTER_SPAWNS,
} = require('./audit-dimension-spawn-map.cjs');

// --- fixture 1: standard MCreator pattern with overworld gate + fall-through ---
// gamerule -> darkness light check -> exclusions -> if dim==OVERWORLD accept via
// is_overworld/terralith tags -> else accept soul_sand_valley, else accept plains,
// else reject. Mirrors Bonescaller/BabySkeleton family structure.
const FIXTURE_GATED = `
Compiled from "ExampleGatedProcedure.java"
public class net.mcreator.borninchaosv.procedures.ExampleGatedProcedure {
  public static boolean execute(net.minecraft.world.level.LevelAccessor, double, double, double);
    Code:
         0: aload_0
         1: invokeinterface #24,  1           // InterfaceMethod net/minecraft/world/level/LevelAccessor.m_6106_:()Lnet/minecraft/world/level/storage/LevelData;
         6: invokeinterface #30,  1           // InterfaceMethod net/minecraft/world/level/storage/LevelData.m_5470_:()Lnet/minecraft/world/level/GameRules;
        11: getstatic     #36                 // Field net/mcreator/borninchaosv/init/BornInChaosV1ModGameRules.EXAMPLESPAWN:Lnet/minecraft/world/level/GameRules$Key;
        14: invokevirtual #40                 // Method net/minecraft/world/level/GameRules.m_46207_:(Lnet/minecraft/world/level/GameRules$Key;)Z
        17: iconst_1
        18: if_icmpne     310
        21: aload_0
        31: invokeinterface #50,  2           // InterfaceMethod net/minecraft/world/level/LevelAccessor.m_46861_:(Lnet/minecraft/core/BlockPos;)Z
        36: ifeq          56
        47: invokeinterface #54,  2           // InterfaceMethod net/minecraft/world/level/LevelAccessor.m_46803_:(Lnet/minecraft/core/BlockPos;)I
        52: iconst_4
        53: if_icmple     90
        90: aload_0
        98: invokeinterface #58,  2           // InterfaceMethod net/minecraft/world/level/LevelAccessor.m_204166_:(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Holder;
       103: new           #60                 // class net/minecraft/resources/ResourceLocation
       107: ldc           #62                 // String deep_dark
       109: invokespecial #65                 // Method net/minecraft/resources/ResourceLocation."<init>":(Ljava/lang/String;)V
       112: invokeinterface #71,  2           // InterfaceMethod net/minecraft/core/Holder.m_203373_:(Lnet/minecraft/resources/ResourceLocation;)Z
       117: ifne          310
       150: aload_0
       165: invokevirtual #79                 // Method net/minecraft/world/level/Level.m_46472_:()Lnet/minecraft/resources/ResourceKey;
       200: getstatic     #92                 // Field net/minecraft/world/level/Level.f_46428_:Lnet/minecraft/resources/ResourceKey;
       203: if_acmpne     278
       219: getstatic     #99                 // Field net/minecraft/core/registries/Registries.f_256952_:Lnet/minecraft/resources/ResourceKey;
       226: ldc           #101                // String minecraft:is_overworld
       231: invokestatic  #107                // Method net/minecraft/tags/TagKey.m_203882_:(Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/tags/TagKey;
       234: invokeinterface #111,  2          // InterfaceMethod net/minecraft/core/Holder.m_203656_:(Lnet/minecraft/tags/TagKey;)Z
       239: ifne          308
       262: ldc           #113                // String terralith:all_terralith_biomes
       270: invokeinterface #111,  2          // InterfaceMethod net/minecraft/core/Holder.m_203656_:(Lnet/minecraft/tags/TagKey;)Z
       275: ifne          308
       278: aload_0
       286: invokeinterface #58,  2           // InterfaceMethod net/minecraft/world/level/LevelAccessor.m_204166_:(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Holder;
       295: ldc           #115                // String soul_sand_valley
       300: invokeinterface #71,  2           // InterfaceMethod net/minecraft/core/Holder.m_203373_:(Lnet/minecraft/resources/ResourceLocation;)Z
       305: ifne          308
       308: iconst_1
       309: ireturn
       310: iconst_0
       311: ireturn
}
`;

// --- fixture 2: gamerule-only gate-less predicate (bone_imp / firelight family) ---
const FIXTURE_GAMERULE_ONLY = `
Compiled from "ExampleGameruleProcedure.java"
public class net.mcreator.borninchaosv.procedures.ExampleGameruleProcedure {
  public static boolean execute(net.minecraft.world.level.LevelAccessor);
    Code:
         0: aload_0
         1: invokeinterface #24,  1           // InterfaceMethod net/minecraft/world/level/LevelAccessor.m_6106_:()Lnet/minecraft/world/level/storage/LevelData;
         6: invokeinterface #30,  1           // InterfaceMethod net/minecraft/world/level/storage/LevelData.m_5470_:()Lnet/minecraft/world/level/GameRules;
        11: getstatic     #36                 // Field net/mcreator/borninchaosv/init/BornInChaosV1ModGameRules.IMPETUSSPAWN:Lnet/minecraft/world/level/GameRules$Key;
        14: invokevirtual #40                 // Method net/minecraft/world/level/GameRules.m_46207_:(Lnet/minecraft/world/level/GameRules$Key;)Z
        17: iconst_1
        18: if_icmpne     23
        21: iconst_1
        22: ireturn
        23: iconst_0
        24: ireturn
}
`;

// --- fixture 3: gate-less tag/biome acceptance chain (spirit guide family) ---
const FIXTURE_TAG_CHAIN = `
Compiled from "ExampleTagChainProcedure.java"
public class net.mcreator.borninchaosv.procedures.ExampleTagChainProcedure {
  public static boolean execute(net.minecraft.world.level.LevelAccessor, double, double, double);
    Code:
         0: aload_0
         6: invokeinterface #30,  1           // InterfaceMethod net/minecraft/world/level/storage/LevelData.m_5470_:()Lnet/minecraft/world/level/GameRules;
        11: getstatic     #36                 // Field net/mcreator/borninchaosv/init/BornInChaosV1ModGameRules.GUIDESPAWN:Lnet/minecraft/world/level/GameRules$Key;
        14: invokevirtual #40                 // Method net/minecraft/world/level/GameRules.m_46207_:(Lnet/minecraft/world/level/GameRules$Key;)Z
        17: iconst_1
        18: if_icmpne     494
        90: aload_0
       103: new           #60                 // class net/minecraft/resources/ResourceLocation
       107: ldc           #62                 // String deep_dark
       112: invokeinterface #71,  2           // InterfaceMethod net/minecraft/core/Holder.m_203373_:(Lnet/minecraft/resources/ResourceLocation;)Z
       117: ifne          494
       137: ldc           #73                 // String mushroom_fields
       142: invokeinterface #71,  2           // InterfaceMethod net/minecraft/core/Holder.m_203373_:(Lnet/minecraft/resources/ResourceLocation;)Z
       147: ifne          494
       170: ldc           #81                 // String minecraft:has_structure/mineshaft_mesa
       178: invokeinterface #91,  2           // InterfaceMethod net/minecraft/core/Holder.m_203656_:(Lnet/minecraft/tags/TagKey;)Z
       183: ifne          492
       206: ldc           #93                 // String minecraft:sandy
       214: invokeinterface #91,  2           // InterfaceMethod net/minecraft/core/Holder.m_203656_:(Lnet/minecraft/tags/TagKey;)Z
       219: ifne          492
       242: ldc           #95                 // String minecraft:hot
       250: invokeinterface #91,  2           // InterfaceMethod net/minecraft/core/Holder.m_203656_:(Lnet/minecraft/tags/TagKey;)Z
       255: ifeq          294
       278: ldc           #97                 // String minecraft:is_nether
       286: invokeinterface #91,  2           // InterfaceMethod net/minecraft/core/Holder.m_203656_:(Lnet/minecraft/tags/TagKey;)Z
       291: ifeq          492
       419: ldc           #103                // String desert
       424: invokeinterface #71,  2           // InterfaceMethod net/minecraft/core/Holder.m_203373_:(Lnet/minecraft/resources/ResourceLocation;)Z
       429: ifne          492
       449: ldc           #105                // String badlands
       454: invokeinterface #71,  2           // InterfaceMethod net/minecraft/core/Holder.m_203373_:(Lnet/minecraft/resources/ResourceLocation;)Z
       459: ifne          492
       479: ldc           #107                // String savanna
       484: invokeinterface #71,  2           // InterfaceMethod net/minecraft/core/Holder.m_203373_:(Lnet/minecraft/resources/ResourceLocation;)Z
       489: ifeq          494
       492: iconst_1
       493: ireturn
       494: iconst_0
       495: ireturn
}
`;

test('gated predicate: gamerule, darkness, exclusions, tags and fall-through biomes', () => {
  const p = parsePredicate(FIXTURE_GATED);
  assert.equal(p.gamerule, 'EXAMPLESPAWN');
  assert.equal(p.lightRule, 'darkness');
  assert.equal(p.referencesOverworldDimension, true);
  assert.deepEqual(p.exclusionBiomes.sort(), ['deep_dark']);
  assert.deepEqual(p.acceptanceTags.sort(), ['minecraft:is_overworld', 'terralith:all_terralith_biomes']);
  assert.deepEqual(p.acceptanceBiomes, ['soul_sand_valley']);
  const reach = dimensionReachability({ type: 'forge:any' }, p);
  assert.equal(reach.overworld, true);
  assert.deepEqual(reach.nether, ['soul_sand_valley']);
  assert.deepEqual(reach.end, []);
});

test('gamerule-only predicate: no light rule, no biome acceptance', () => {
  const p = parsePredicate(FIXTURE_GAMERULE_ONLY);
  assert.equal(p.gamerule, 'IMPETUSSPAWN');
  assert.equal(p.lightRule, 'none');
  assert.equal(p.referencesOverworldDimension, false);
  assert.deepEqual(p.acceptanceBiomes, []);
  assert.deepEqual(p.acceptanceTags, []);
  const reach = dimensionReachability({ type: 'forge:any' }, p);
  assert.equal(reach.overworld, false);
  assert.equal(reach.nether.length, 0);
  assert.equal(reach.end.length, 0);
  assert.equal(reach.anyBiome, true);
});

test('tag-chain predicate: exclusions, tags and trailing biome acceptances', () => {
  const p = parsePredicate(FIXTURE_TAG_CHAIN);
  assert.equal(p.gamerule, 'GUIDESPAWN');
  assert.deepEqual(p.exclusionBiomes.sort(), ['deep_dark', 'mushroom_fields']);
  assert.deepEqual(p.acceptanceTags.sort(), [
    'minecraft:has_structure/mineshaft_mesa',
    'minecraft:hot',
    'minecraft:is_nether',
    'minecraft:sandy',
  ]);
  assert.deepEqual(p.acceptanceBiomes, ['desert', 'badlands', 'savanna']);
  const reach = dimensionReachability({ type: 'forge:any' }, p);
  // No nether/end bare biome in the chain: nether/end reachability empty.
  assert.deepEqual(reach.nether, []);
  assert.deepEqual(reach.end, []);
});

test('explicit modifier biome lists map to nether/end sets', () => {
  const p = parsePredicate(FIXTURE_GAMERULE_ONLY);
  const reach = dimensionReachability(['basalt_deltas', 'nether_wastes'], p);
  assert.deepEqual(reach.nether.sort(), ['basalt_deltas', 'nether_wastes']);
  assert.deepEqual(reach.end, []);
  assert.equal(reach.overworld, false);
});

test('mmAddition floors mutant weight at 1 and scales by dilution', () => {
  const added = mmAddition({ enderman: { weight: 10 }, skeleton: { weight: 20 }, zombie: { weight: 95 } });
  assert.deepEqual(added, { mutant_enderman: 1, mutant_skeleton: 1, mutant_zombie: 4 });
});

test('biomeWeightSummary computes non-vanilla event share per biome', () => {
  const rows = [
    { entity: 'born_in_chaos_v1:phantom_creeper', weight: 8, minCount: 1, maxCount: 1, netherBiomes: ['warped_forest'], endBiomes: ['end_midlands'], lightRule: 'darkness' },
    { entity: 'born_in_chaos_v1:bone_imp', weight: 25, minCount: 1, maxCount: 2, netherBiomes: ['nether_wastes', 'basalt_deltas'], endBiomes: [], lightRule: 'none' },
  ];
  const s = biomeWeightSummary(rows);
  const end = s.end_midlands;
  assert.equal(end.vanillaWeight, 10);
  assert.equal(end.bicWeight, 8);
  assert.equal(end.mutantMonstersWeight, 1); // mutant_enderman max(1, int(10*0.05))
  assert.equal(end.totalWeight, 19);
  assert.equal(end.nonVanillaEventShare, Number((9 / 19).toFixed(4)));
  const warped = s.warped_forest;
  assert.equal(warped.vanillaWeight, 1);
  assert.equal(warped.bicWeight, 8);
  assert.equal(warped.mutantMonstersWeight, 1);
  assert.equal(warped.nonVanillaEventShare, 9 / 10);
  const wastes = s.nether_wastes;
  assert.equal(wastes.vanillaWeight, 50 + 100 + 2 + 1 + 15);
  assert.equal(wastes.bicWeight, 25);
  assert.equal(wastes.mutantMonstersWeight, 1);
});

test('vanilla table lock: end biomes have only enderman w10 x4-4', () => {
  for (const biome of ['the_end', 'end_barrens', 'end_midlands', 'end_highlands', 'small_end_islands']) {
    assert.deepEqual(VANILLA_MONSTER_SPAWNS[biome], { enderman: { weight: 10, min: 4, max: 4 } });
  }
});
