'use strict';
// 反例测试：每个检查都要能抓住错误对象、分支或计数；缺原件则跳过，不得算通过。
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { archive, readNbt } = require('../audit-lib.cjs');
const {
  scan, sources, bridgeSources, checkBridge, checkTemplate, checkStructureChain, checkLootTables,
  checkClown, checkProcedures, checkForge, REPORT,
} = require('./audit-caravan.cjs');

function changed(lines, pattern, replacement) {
  const copy = lines.map(l => l.replace(pattern, replacement));
  assert.notDeepEqual(copy, lines, 'mutation did not hit a real instruction');
  return copy;
}

test('bridge source must not refill containers or add budget mobs', () => checkBridge(bridgeSources()));
test('reject a bridge that refills the shater chest', () => {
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

test('plains/savanna/taiga share one template with only biome config differing', { skip: !process.env.MOZU_BIC_JAR || !fs.existsSync(process.env.MOZU_BIC_JAR) ? 'BiC jar unavailable' : false }, () => {
  const jar = archive(process.env.MOZU_BIC_JAR);
  const chain = checkStructureChain(jar);
  assert.equal(chain.sets.length, 3);
  assert.equal(chain.sharedTemplate, 'born_in_chaos_v1:clown_caravan');
  assert.deepEqual(chain.sets.map(s => s.biomes), ['plains', '#is_savanna', '#is_taiga']);
  assert.equal(chain.contentDiff, 'none');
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
    const original = JSON.parse(jar.read('data/minecraft/loot_tables/chests/shater.json'));
    const clone = JSON.parse(JSON.stringify(original));
    clone.pools[0].entries = clone.pools[0].entries.filter(e => e.name !== 'born_in_chaos_v1:dark_upgrade');
    const fake = { ...jar, read: name => name === 'data/minecraft/loot_tables/chests/shater.json' ? Buffer.from(JSON.stringify(clone)) : jar.read(name) };
    assert.throws(() => checkLootTables(fake), assert.AssertionError);
  });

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
  const classes = [NOT_DESPAWN, REGULAR, NOT_DESPAWN + '$1', SUN_GOAL, ATAC, HURT, PROC + 'ZombieClownPriGibieliSushchnostiProcedure', DEATH_TIME, PROC + 'ZombieClownNaturalSpavnProcedure', SUN_BURN, PROC + 'RainPProcedure'];
  const api = inspect(file, classes);

  for (const [label, rx, to] of [
    ['clown max health 60', /double 60\.0d/, 'double 40.0d'],
    ['clown armor 4', /double 4\.0d/, 'double 8.0d'],
    ['clown attack 5', /double 5\.0d/, 'double 3.0d'],
  ]) {
    await t.test('reject ' + label, () => {
      const mutant = changed(api.code(NOT_DESPAWN, 'createAttributes'), rx, to);
      const fake = { ...api, code: (n, m) => n === NOT_DESPAWN && m === 'createAttributes' ? mutant : api.code(n, m) };
      assert.throws(() => checkClown(fake), assert.AssertionError);
    });
  }

  await t.test('reject a clown that despawns (removeWhenFarAway true)', () => {
    const fake = { ...api, code: (n, m) => n === NOT_DESPAWN && m === 'm_6785_' ? ['0: iconst_1', '1: ireturn'] : api.code(n, m) };
    assert.throws(() => checkClown(fake), assert.AssertionError);
  });

  await t.test('reject a clown that grants the advancement on death (die override)', () => {
    const fake = { ...api, definesNone: (n, pat) => { if (n === NOT_DESPAWN && pat.test('m_6667_')) throw new assert.AssertionError({ message: 'definesNone' }); }, in: api.in, code: api.code, sig: api.sig };
    assert.throws(() => checkClown(fake), assert.AssertionError);
  });

  await t.test('reject attack with wrong intoxication duration', () => {
    const mutant = changed(api.code(ATAC, 'execute'), /sipush\s+220/, 'sipush 100');
    const fake = { ...api, code: (n, m) => n === ATAC && m === 'execute' ? mutant : api.code(n, m) };
    assert.throws(() => checkProcedures(fake), assert.AssertionError);
  });

  await t.test('reject hurt without the low-health threshold', () => {
    const mutant = changed(api.code(HURT, 'execute'), /float 10\.0f/, 'float 99.0f');
    const fake = { ...api, code: (n, m) => n === HURT && m === 'execute' ? mutant : api.code(n, m) };
    assert.throws(() => checkProcedures(fake), assert.AssertionError);
  });

  await t.test('reject death-time maggot count change', () => {
    const mutant = changed(api.code(DEATH_TIME, 'execute'), /MAGGOT:/, 'OTHER_ENTITY:');
    const fake = { ...api, code: (n, m) => n === DEATH_TIME && m === 'execute' ? mutant : api.code(n, m) };
    assert.throws(() => checkProcedures(fake), assert.AssertionError);
  });

  await t.test('reject sun-burn losing the fire call', () => {
    const mutant = changed(api.code(SUN_BURN, 'execute'), /iconst_5/, 'iconst_1');
    const fake = { ...api, code: (n, m) => n === SUN_BURN && m === 'execute' ? mutant : api.code(n, m) };
    assert.throws(() => checkProcedures(fake), assert.AssertionError);
  });

  await t.test('reject shade goal without the rain gate', () => {
    const mutant = changed(api.code(SUN_GOAL, 'm_8036_'), 'RainPProcedure.execute:', 'OtherProcedure.execute:');
    const fake = { ...api, code: (n, m) => n === SUN_GOAL && m === 'm_8036_' ? mutant : api.code(n, m), sig: api.sig };
    assert.throws(() => checkClown(fake), assert.AssertionError);
  });

  await t.test('reject Forge mob isSunBurnTick losing the day check', () => {
    const srgApi = inspect(srg, ['net.minecraft.world.entity.Mob']);
    const mutant = changed(srgApi.code('net.minecraft.world.entity.Mob', 'm_21527_'), /m_46461_:/, 'm_other_:');
    const fake = { code: (n, m) => mutant };
    assert.throws(() => checkForge(fake), assert.AssertionError);
  });
});
