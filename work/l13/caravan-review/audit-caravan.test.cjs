'use strict';
// 反例测试：每个检查都要能抓住错误对象、分支或计数；缺原件则跳过，不得算通过。
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { archive, readNbt } = require('../audit-lib.cjs');
const {
  scan, sources, bridgeSources, checkBridge, checkTemplate, checkStructureChain, checkLootTables,
  checkClown, checkProcedures, checkForge, checkPocket, BIC_CLASSES, FORGE_CLASSES, REPORT,
} = require('./audit-caravan.cjs');

function changed(lines, pattern, replacement) {
  const copy = lines.map(l => l.replace(pattern, replacement));
  assert.notDeepEqual(copy, lines, 'mutation did not hit a real instruction');
  return copy;
}

test('fixed gate, exact layout, chest keys and conditional child cap are present', () => checkBridge(bridgeSources()));
test('reject missing filters, duplicated residents and foreign surge recipients',()=>{
  for(const [key,part] of [['layout','actual.size()==retained.size()'],['layout','keep.test(s.id())'],
      ['build','caravan.matchesEntities(bicInhabitants,keepType)'],['build','CaravanSurge.bind(clown,portal,true,1)'],
      ['surge','ownerAt(level,m.blockPosition())==owner'],['surge','allies(tier,cfg.retainedCost())']]) {
    const src=bridgeSources()
    src[key]=src[key].replaceAll(part,'missing')
    assert.throws(()=>checkBridge(src),assert.AssertionError)
  }
})
test('reject a probe checking the wrong chest table', () => {
  const src = bridgeSources();
  src.probe = src.probe.replace('"minecraft:chests/shater".equals', '"minecraft:chests/other".equals');
  assert.notEqual(src.probe, bridgeSources().probe);
  assert.throws(() => checkBridge(src), assert.AssertionError);
});
test('reject a bridge that drops the not-despawn clown check', () => {
  const src = bridgeSources();
  src.layout = src.layout.replace('"born_in_chaos_v1:zombie_clown_not_despawn"', '"born_in_chaos_v1:zombie_clown"');
  assert.notEqual(src.layout, bridgeSources().layout);
  assert.throws(() => checkBridge(src), assert.AssertionError);
});

test('reject missing horse position or missing maggot cap path', () => {
  for (const [key, pattern] of [['layout', 'block(7,1,5)'], ['population', 'born_in_chaos_v1:maggot'],
    ['guard', 'PocketPopulation.limit('], ['guard','if(!configured&&!DarkSite.selected(portal))return;'],
    ['guard','configured?PocketPopulation.limit(count,'], ['guard','count.summons()>=DarkSite.summons(tier)'],
    ['summons', 'MobSpawnType.MOB_SUMMONED']]) {
    const src = bridgeSources();
    src[key] = src[key].replaceAll(pattern, 'missing');
    assert.throws(() => checkBridge(src), assert.AssertionError);
  }
});

test('plains/savanna/taiga share one template with different biome and placement settings', { skip: !process.env.MOZU_BIC_JAR || !fs.existsSync(process.env.MOZU_BIC_JAR) ? 'BiC jar unavailable' : false }, () => {
  const jar = archive(process.env.MOZU_BIC_JAR);
  const chain = checkStructureChain(jar);
  assert.equal(chain.sets.length, 3);
  assert.equal(chain.sharedTemplate, 'born_in_chaos_v1:clown_caravan');
  assert.deepEqual(chain.sets.map(s => s.biomes), ['plains', '#is_savanna', '#is_taiga']);
  assert.deepEqual(chain.sets.map(s => s.placement.spacing), [120, 90, 80]);
});

const { file, srg } = sources();
const missing = !file || !fs.existsSync(file) || !fs.existsSync(srg);

test('locked originals and mutation controls', { skip: missing ? 'BiC or Forge SRG unavailable' : false }, async t => {
  const manifest = JSON.parse(fs.readFileSync(path.join(__dirname, '..', '..', 'mod-audit', 'manifest.json'), 'utf8').replace(/^\uFEFF/, ''));

  await t.test('rebuild matches complete evidence', () => {
    assert.deepEqual(scan(file, srg, manifest), JSON.parse(fs.readFileSync(REPORT, 'utf8')));
  });

  const jar = archive(file);
  const nbt = () => readNbt(jar.read('data/born_in_chaos_v1/structures/clown_caravan.nbt'));

  for (const [label, mutate] of [
    ['permute horse axes', n => { const p = n.entities.find(e => e.nbt.id.endsWith('horse')).blockPos; [p[0], p[1]] = [p[1], p[0]]; }],
    ['permute chest axes', n => { n.blocks.find(b => b.nbt?.LootTable).pos.reverse(); }],
    ['real horse saddle field', n => { n.entities.find(e => e.nbt.id.endsWith('horse')).nbt.SaddleItem = {id:'minecraft:saddle', Count:1}; }],
    ['override max health', n => { n.entities.find(e => e.nbt.id.endsWith('despawn')).nbt.Attributes = [{Name:'minecraft:generic.max_health', Base:35}]; }],
    ['tag frame as living spawn', n => { n.entities.find(e => e.nbt.id.endsWith('frame')).nbt['forge:spawn_type'] = 'SPAWN_EGG'; }],
    ['remove brewing stand ingredient', n => { n.blocks.find(b => b.pos.join() === '7,4,18').nbt.Items.pop(); }],
    ['replace clown with regular variant', n => { n.entities.find(e => e.nbt.id.endsWith('zombie_clown_not_despawn')).nbt.id = 'born_in_chaos_v1:zombie_clown'; }],
    ['unpersist clown', n => { n.entities.find(e => e.nbt.id.endsWith('zombie_clown_not_despawn')).nbt.PersistenceRequired = 0; }],
    ['saddle a zombie horse', n => { n.entities.find(e => e.nbt.id === 'minecraft:zombie_horse').nbt.Saddle = 1; }],
    ['leash the panda', n => { n.entities.find(e => e.nbt.id === 'minecraft:panda').nbt.Leash = { X: 1, Y: 2, Z: 3 }; }],
    ['swap frame item to netherite axe', n => { n.entities.find(e => e.nbt.id === 'minecraft:item_frame').nbt.Item.id = 'minecraft:netherite_axe'; }],
    ['refill a chest', n => { const c = n.blocks.find(b => b.nbt?.LootTable === 'minecraft:chests/shater'); c.nbt.Items = []; }],
    ['drop a chest', n => { n.blocks = n.blocks.filter(b => !(b.nbt?.LootTable === 'minecraft:chests/shater' && b.pos[0] === 4)); }],
    ['remove fused bone from barrel', n => { const b = n.blocks.find(b => b.pos[0] === 10 && b.pos[1] === 1 && b.pos[2] === 9); b.nbt.Items = b.nbt.Items.filter(i => i.id !== 'born_in_chaos_v1:fused_bone'); }],
    ['add a spawner', n => { n.palette.push({ Name: 'minecraft:spawner', Properties: {} }); n.blocks.push({ pos: [0, 0, 0], state: n.palette.length - 1, nbt: {} }); }],
  ]) {
    await t.test('reject template mutation ' + label, () => {
      const data = nbt();
      checkTemplate(data);
      mutate(data);
      assert.throws(() => checkTemplate(data), assert.AssertionError);
    });
  }

  await t.test('reject a loot mutation removing dark_upgrade', () => {
    const clone = JSON.parse(jar.read('data/minecraft/loot_tables/chests/shater.json'));
    clone.pools[0].entries = clone.pools[0].entries.filter(e => e.name !== 'born_in_chaos_v1:dark_upgrade');
    const fake = { ...jar, read: name => name === 'data/minecraft/loot_tables/chests/shater.json' ? Buffer.from(JSON.stringify(clone)) : jar.read(name) };
    assert.throws(() => checkLootTables(fake), assert.AssertionError);
  });

  const ddPin = manifest.find(p => p.file.startsWith('dimdoors-'));
  const dd = archive(process.env.MOZU_DD_JAR || path.join(path.dirname(file), ddPin.file));
  for (const [source, check, resource, mutate] of [
    [jar, checkStructureChain, 'born_in_chaos_v1/worldgen/structure_set/clown_caravan_savanna', j => j.placement.spacing = 120],
    [jar, checkLootTables, 'minecraft/loot_tables/chests/shater', j => j.pools[0].entries[0].weight = 999],
    [jar, checkLootTables, 'minecraft/loot_tables/chests/shater', j => j.pools[0].bonus_rolls.max = 4],
    [jar, checkLootTables, 'minecraft/loot_tables/chests/shater', j => j.pools[0].entries.find(e => e.name.endsWith('dagger')).functions[1].treasure = false],
    [dd, checkPocket, 'dimdoors/dimension/dungeon_pockets', j => j.type = 'minecraft:overworld'],
    [dd, checkPocket, 'dimdoors/dimension_type/pocket', j => delete j.fixed_time],
  ]) {
    await t.test('reject ' + resource + ' ' + mutate.toString(), () => {
      const target = 'data/' + resource + '.json';
      const data = JSON.parse(source.read(target));
      mutate(data);
      const fake = {read: name => name === target ? Buffer.from(JSON.stringify(data)) : source.read(name)};
      assert.throws(() => check(fake), assert.AssertionError);
    });
  }

  // 字节码反例：商队小丑的关键分支/数值/目标。
  const { inspect } = require('../pumpkin-review/audit-pumpkin-review.cjs');
  const NOT_DESPAWN = 'net.mcreator.borninchaosv.entity.ZombieClownNotDespawnEntity';
  const REGULAR = 'net.mcreator.borninchaosv.entity.ZombieClownEntity';
  const SUN_GOAL = NOT_DESPAWN + '$2';
  const PROC = 'net.mcreator.borninchaosv.procedures.';
  const ATAC = PROC + 'ZombieclownatacProcedure';
  const HURT = PROC + 'ZombieClownPriRanieniiSushchnostiProcedure';
  const DEATH_TIME = PROC + 'ZombieClownDeathTimeIsReachedProcedure';
  const SUN_BURN = PROC + 'DecrepitSkeletonPriObnovlieniiTaktaSushchnostiProcedure';
  const api = inspect(file, BIC_CLASSES);
  const forge = inspect(srg, FORGE_CLASSES);
  checkClown(api);
  checkProcedures(api);
  checkForge(forge);

  await t.test('reject resident die override', () => {
    const fake = { ...api, definesNone(n, pat) {
      assert.ok(n !== NOT_DESPAWN || !pat.test('m_6667_'));
      api.definesNone(n, pat);
    }};
    assert.throws(() => checkClown(fake), assert.AssertionError);
  });

  for (const [label, check, cls, method, rx, to] of [
    ['resident health', checkClown, NOT_DESPAWN, 'createAttributes', /double 60\.0d/, 'double 35.0d'],
    ['regular health', checkClown, REGULAR, 'createAttributes', /double 35\.0d/, 'double 60.0d'],
    ['armor', checkClown, NOT_DESPAWN, 'createAttributes', /double 4\.0d/, 'double 8.0d'],
    ['damage', checkClown, NOT_DESPAWN, 'createAttributes', /double 5\.0d/, 'double 3.0d'],
    ['AI disabled', checkClown, NOT_DESPAWN, 'ZombieClownNotDespawnEntity', /33: iconst_0/, '33: iconst_1'],
    ['distance despawn', checkClown, NOT_DESPAWN, 'm_6785_', /iconst_0/, 'iconst_1'],
    ['potion branch', checkClown, NOT_DESPAWN, 'm_6469_', /ifne\s+24$/, 'ifeq 24'],
    ['restrict sun without rain check', checkClown, SUN_GOAL, 'm_8036_', 'RainPProcedure.execute:', 'Other.execute:'],
    ['wrong attack target', checkProcedures, ATAC, 'execute', /114: aload\s+8$/, '114: aload 9'],
    ['intoxication duration', checkProcedures, ATAC, 'execute', /sipush\s+220/, 'sipush 100'],
    ['poison duration', checkProcedures, PROC + 'IntoxicationKoghdaEffiektNachatprimienienProcedure', 'execute', /bipush\s+60/, 'bipush 22'],
    ['threshold', checkProcedures, HURT, 'execute', /float 10\.0f/, 'float 99.0f'],
    ['exclusion of equality', checkProcedures, HURT, 'execute', /ifgt\s+140$/, 'ifge 140'],
    ['area type', checkProcedures, PROC + 'StimulatingsurgePriNalozhieniiEffiektaProcedure', 'execute', /\/Monster$/, '/Player'],
    ['area duration', checkProcedures, PROC + 'StimulatingsurgePriNalozhieniiEffiektaProcedure', 'execute', /sipush\s+400/, 'sipush 20'],
    ['speed modifier', checkProcedures, 'net.mcreator.borninchaosv.potion.StimulationMobEffect', 'StimulationMobEffect', /double 0\.25d/, 'double 0.5d'],
    ['maggot roll', checkProcedures, DEATH_TIME, 'execute', /ifge\s+653$/, 'ifle 653'],
    ['maggot type', checkProcedures, DEATH_TIME, 'execute', 'MAGGOT:', 'OTHER_ENTITY:'],
    ['maggot spawn missing', checkProcedures, DEATH_TIME, 'execute', /^(.*\s122:.*)m_262496_:/, '$1other:'],
    ['burn duration', checkProcedures, SUN_BURN, 'execute', /iconst_5/, 'iconst_1'],
    ['overworld gate', checkProcedures, PROC + 'ZombieClownNaturalSpavnProcedure', 'execute', /if_acmpne\s+280$/, 'if_acmpeq 280'],
    ['cart placement', checkProcedures, PROC + 'SpawnStructuresClownCartPriShchielchkiePravoiKnopkoiMyshiNaBlokieProcedure', 'execute', 'm_74392_:', 'other:'],
    ['sun check', checkForge, 'net.minecraft.world.entity.Mob', 'm_21527_', 'm_46461_:', 'other:'],
    ['fixed time day branch', checkForge, 'net.minecraft.world.level.Level', 'm_46461_', /ifne\s+22$/, 'ifeq 22'],
    ['luck multiplier', checkForge, 'net.minecraft.world.level.storage.loot.LootPool', 'm_79053_', 'fmul', 'fadd'],
  ]) {
    await t.test('reject changed ' + label, () => {
      const original = check === checkForge ? forge : api;
      const mutant = changed(original.code(cls, method), rx, to);
      const fake = { ...original, code: (n,m) => n === cls && m === method ? mutant : original.code(n,m) };
      assert.throws(() => check(fake), assert.AssertionError);
    });
  }
});
