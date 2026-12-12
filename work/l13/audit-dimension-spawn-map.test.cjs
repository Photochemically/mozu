'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const {
  loadVanilla, parsePredicate, dimensionReachability, registrationCategories, modifierMatches,
  biomeWeightSummary, mmAddition, run,
} = require('./audit-dimension-spawn-map.cjs');
const report = require('./audit/dimension-spawn-map.json');
const vanilla = loadVanilla();
const any = { type: 'forge:any' };

// Handwritten branch fixtures, not copied mod bytecode.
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
        56: ifgt          310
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
       305: ifeq          310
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
       255: ifeq          419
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

const gated = parsePredicate(FIXTURE_GATED);
const unrestricted = parsePredicate(FIXTURE_GAMERULE_ONLY);
const reach = (selector, pred) => dimensionReachability(selector, pred, vanilla);

test('gated predicate: exclusions, both dimension branches, tags and light', () => {
  assert.deepEqual(gated.gamerules, ['EXAMPLESPAWN']);
  assert.equal(gated.checksLight, true);
  assert.deepEqual(gated.dimensionChecks, ['overworld']);
  assert.deepEqual(gated.referencedTags, ['is_overworld', 'terralith:all_terralith_biomes']);
  assert.equal(gated.permits('overworld', 'deep_dark', vanilla.tags), false);
  assert.equal(gated.permits('overworld', 'plains', vanilla.tags), true);
  assert.equal(gated.permits('the_nether', 'plains', vanilla.tags), false);
  assert.deepEqual(reach(any, gated).netherBiomes, ['soul_sand_valley']);
  assert.deepEqual(reach(any, gated).endBiomes, []);
});

test('gamerule-only predicates have no spatial restriction of their own', () => {
  assert.deepEqual(unrestricted.gamerules, ['IMPETUSSPAWN']);
  assert.equal(unrestricted.checksLight, false);
  assert.equal(reach(any, unrestricted).overworld, true);
  assert.equal(reach(any, unrestricted).netherBiomes.length, 5);
  assert.equal(reach(any, unrestricted).endBiomes.length, 5);
});

test('tag predicates follow AND and negation rather than accepting every referenced tag', () => {
  const p = parsePredicate(FIXTURE_TAG_CHAIN);
  assert.deepEqual(p.gamerules, ['GUIDESPAWN']);
  assert.deepEqual(p.referencedTags, ['has_structure/mineshaft_mesa', 'sandy', 'hot', 'is_nether']);
  assert.deepEqual(reach(any, p).netherBiomes, []);
  assert.equal(p.permits('overworld', 'desert', vanilla.tags), true);
  assert.equal(p.permits('overworld', 'plains', vanilla.tags), false);
  const hot = new Map(vanilla.tags).set('hot', new Set(['plains', 'nether_wastes']));
  assert.equal(p.permits('overworld', 'plains', hot), true);
  assert.equal(p.permits('the_nether', 'nether_wastes', hot), false);
});

test('explicit modifier lists intersect predicate results and normalize only minecraft ids', () => {
  assert.deepEqual(reach(['basalt_deltas', 'minecraft:nether_wastes'], unrestricted).netherBiomes,
    ['basalt_deltas', 'nether_wastes']);
  assert.equal(reach(['minecraft:end_midlands'], unrestricted).overworld, false);
  assert.deepEqual(reach(['minecraft:end_midlands'], unrestricted).endBiomes, ['end_midlands']);
  assert.deepEqual(reach(['other:end_midlands'], unrestricted).endBiomes, []);
  assert.deepEqual(reach([], unrestricted).netherBiomes, []);
  assert.deepEqual(reach(['warped_forest', 'basalt_deltas'], gated).netherBiomes, []);
  assert.deepEqual(reach('minecraft:soul_sand_valley', gated).netherBiomes, ['soul_sand_valley']);
  assert.equal(reach(['beach', 'basalt_deltas'], gated).overworld, true);
  assert.equal(reach('#minecraft:is_end', unrestricted).endBiomes.length, 5);
  assert.throws(() => modifierMatches({type:'custom:unknown'}, 'beach', vanilla.tags), /Unsupported/);
});

test('correct SRG dimension fields control the branch even when biome ids are identical', () => {
  for (const [srg, dim] of [['f_46429_', 'the_nether'], ['f_46430_', 'the_end']]) {
    const p = parsePredicate(FIXTURE_GATED.replace('f_46428_', srg)
      .replace('minecraft:is_overworld', dim === 'the_end' ? 'minecraft:is_end' : 'minecraft:is_nether'));
    assert.deepEqual(p.dimensionChecks, [dim]);
    const biome = vanilla.dimensions[dim].biomes[0];
    assert.equal(p.permits(dim, biome, vanilla.tags), true);
    assert.equal(p.permits('overworld', biome, vanilla.tags), false);
  }
  assert.throws(() => parsePredicate(FIXTURE_GATED.replace('f_46428_', 'f_46427_')), /dimension/);
  assert.throws(() => parsePredicate(FIXTURE_GATED.replace('ifne          310', 'ifne          999')), /jump/);
});

test('restricted overworld tags are recognized without the is_overworld tag', () => {
  for (const [tag, biome] of [['is_forest','forest'], ['is_taiga','taiga'], ['is_river','river'], ['is_beach','beach']]) {
    const p = parsePredicate(FIXTURE_GATED.replace('minecraft:is_overworld', 'minecraft:' + tag));
    assert.equal(reach([biome], p).overworld, true);
    assert.equal(reach(['plains'], p).overworld, false);
  }
});

test('mutant weights scale with floor 1 for positive inputs and no injection at zero', () => {
  const rows = [{type:'minecraft:enderman', weight:10}, {type:'minecraft:skeleton', weight:20},
    {type:'minecraft:zombie', weight:95}];
  assert.deepEqual(mmAddition(rows).map(r => [r.type,r.weight]), [
    ['mutantmonsters:mutant_zombie',4], ['mutantmonsters:mutant_skeleton',1], ['mutantmonsters:mutant_enderman',1],
  ]);
  assert.deepEqual(mmAddition(rows, 0), []);
});

test('registered categories distinguish monsters from water creatures', () => {
  const snippet = id => '0: ldc #1 // String ' + id + '\n2: invokedynamic #2\n4: getstatic #3 // Field MobCategory.';
  const cats = registrationCategories(snippet('a') + 'MONSTER:Lx;\n' + snippet('b') + 'WATER_CREATURE:Lx;');
  assert.deepEqual([...cats], [['a','MONSTER'], ['b','WATER_CREATURE']]);
});

test('rejected candidates consume raw weight; non-monsters and other biomes do not', () => {
  const row = {entity:'demo:phantom', category:'MONSTER', modifierBiomes:any, weight:8,
    netherBiomes:['warped_forest'], endBiomes:['end_midlands']};
  const s = biomeWeightSummary([row,
    {...row, entity:'demo:rejected', weight:10000, netherBiomes:[], endBiomes:[]},
    {...row, category:'WATER_CREATURE'}, {...row, category:'CREATURE'},
    {...row, modifierBiomes:['minecraft:nether_wastes']},
  ], vanilla);
  assert.equal(s.end_midlands.rawMonsterWeight, 10 + 1 + 8 + 10000);
  assert.equal(s.end_midlands.bicSpatialWeight, 8);
  assert.equal(s.the_end.bicSpatialWeight, 0);
  assert.equal(s.warped_forest.rawMonsterWeight, 1 + 1 + 8 + 10000);
  assert.equal(s.nether_wastes.rawMonsterWeight, 168 + 1 + 8 + 10000 + 8);
  assert.equal('nonVanillaEventShare' in s.end_midlands, false);
  assert.throws(() => biomeWeightSummary([{...row, category:undefined}], vanilla), /Missing category/);
  assert.throws(() => biomeWeightSummary([{...row, weight:NaN}], vanilla), /invalid weight/);
});

test('vanilla tables preserve light flags, group sizes and local spawn costs', () => {
  assert.equal(vanilla.dimensions.the_end.hasSkylight, false);
  assert.equal(vanilla.dimensions.the_nether.hasSkylight, false);
  for (const biome of vanilla.dimensions.the_end.biomes) {
    assert.deepEqual(vanilla.tables[biome].vanilla, [{type:'minecraft:enderman',weight:10,minCount:4,maxCount:4}]);
  }
  assert.equal(vanilla.tables.warped_forest.spawnCosts['minecraft:enderman'].energy_budget, 0.12);
  assert.equal(vanilla.tables.soul_sand_valley.spawnCosts['minecraft:skeleton'].charge, 0.7);
});

test('checked-in evidence keeps the raw weights, compatible subsets and registry categories separate', () => {
  assert.equal(report.schema, 2);
  assert.equal(report.entities.length, 44);
  assert.equal(new Set(report.entities.map(r => r.procedure)).size, 34);
  assert.deepEqual(report.vanillaDimensions, vanilla.dimensions);
  const injected = report.entities.filter(r => r.modifierBiomes.type === 'forge:any');
  assert.equal(injected.length, 41);
  assert.equal(injected.filter(r => r.category === 'MONSTER').length, 38);
  assert.deepEqual(biomeWeightSummary(report.entities, vanilla), report.biomeWeightSummary);
  const expected = {end_midlands:[493,8], warped_forest:[484,8], soul_sand_valley:[555,113],
    crimson_forest:[512,15], nether_wastes:[691,40], basalt_deltas:[647,25], the_end:[493,0]};
  for (const [biome, pair] of Object.entries(expected)) {
    const s = report.biomeWeightSummary[biome];
    assert.deepEqual([s.rawMonsterWeight, s.bicSpatialWeight], pair, biome);
  }
  for (const id of ['barrel_zombie', 'bloody_gadfly', 'zombie_lumberjack']) {
    const row = report.entities.find(r => r.entity === 'born_in_chaos_v1:' + id);
    assert.equal(row.overworld, true);
    assert.ok(row.overworldExample);
  }
  const phantom = report.entities.find(r => r.entity.endsWith(':phantom_creeper'));
  assert.deepEqual(phantom.endBiomes, ['end_midlands']);
  assert.deepEqual(phantom.netherBiomes, ['warped_forest']);
  assert.deepEqual(report.entities.find(r => r.entity.endsWith(':seared_spirit')).gamerules, []);
});

test('refuse an unrelated input jar before producing evidence', () => {
  assert.throws(() => run(__filename), /locked Born in Chaos/);
});

// Optional round-trip for developers with the licensed mod JAR.
if (process.env.BIC_AUDIT_JAR) test('locked BiC JAR reproduces all committed evidence', () => {
  assert.deepEqual(run(process.env.BIC_AUDIT_JAR), report);
});
