'use strict';
// 反例测试：每个检查都要能抓住错误对象、分支或计数；缺原件则跳过，不得算通过。
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { archive, readNbt } = require('../audit-lib.cjs');
const {
  scan, sources, bridgeSources, checkBridge, checkTemplate, checkStructureChain, checkLootTables,
  checkBonescallers, checkProcedures, checkForge, checkPocket,
  BIC_CLASSES, FORGE_CLASSES, REPORT,
} = require('./audit-dark-tower.cjs');

const NS = 'born_in_chaos_v1';

function changed(lines, pattern, replacement) {
  const copy = lines.map(l => l.replace(pattern, replacement));
  assert.notDeepEqual(copy, lines, 'mutation did not hit a real instruction');
  return copy;
}

test('fixed gate, layout, phase contract, summon ownership and cage sites are present', () => checkBridge(bridgeSources()));

test('reject a bridge dropping the not-despawn boss or phase threshold', () => {
  const src = bridgeSources();
  src.boss = src.boss.replace('TOWER_CALLER="born_in_chaos_v1:supreme_bonescaller_not_despawn"', 'TOWER_CALLER="born_in_chaos_v1:supreme_bonescaller"');
  assert.notEqual(src.boss, bridgeSources().boss);
  assert.throws(() => checkBridge(src), assert.AssertionError);
});

test('reject missing boss site, family check or managed-child gate', () => {
  for (const [key, pattern] of [['layout', 'newSpawn(block(6,28,9),BossEncounter.TOWER_CALLER)'],
    ['phaseGate', 'PHASE_HEALTH=15f'], ['population', 'born_in_chaos_v1:maggot'],
    ['cageSite', 'BABY(BicPilot.DARK_TOWER,14,2,12,"baby_skeleton",null)']]) {
    const src = bridgeSources();
    src[key] = src[key].replaceAll(pattern, 'missing');
    assert.throws(() => checkBridge(src), assert.AssertionError);
  }
});

test('forest/plain/taiga share one template with distinct biomes', { skip: !process.env.MOZU_BIC_JAR || !fs.existsSync(process.env.MOZU_BIC_JAR) ? 'BiC jar unavailable' : false }, () => {
  const jar = archive(process.env.MOZU_BIC_JAR);
  const chain = checkStructureChain(jar);
  assert.equal(chain.sets.length, 3);
  assert.equal(chain.sharedTemplate, `${NS}:dark_tower`);
  assert.deepEqual(chain.sets.map(s => s.biomes), ['#is_forest', ['meadow', 'plains', 'snowy_plains', 'sunflower_plains'], '#is_taiga']);
});

const { file, srg } = sources();
const missing = !file || !fs.existsSync(file) || !fs.existsSync(srg);

test('locked originals and mutation controls', { skip: missing ? 'BiC or Forge SRG unavailable' : false }, async t => {
  const manifest = JSON.parse(fs.readFileSync(path.join(__dirname, '..', '..', 'mod-audit', 'manifest.json'), 'utf8').replace(/^\uFEFF/, ''));

  await t.test('rebuild matches complete evidence', () => {
    assert.deepEqual(scan(file, srg, manifest), JSON.parse(fs.readFileSync(REPORT, 'utf8')));
  });

  const jar = archive(file);
  const nbt = () => readNbt(jar.read(`data/${NS}/structures/dark_tower.nbt`));

  for (const [label, mutate] of [
    // 坐标换轴。
    ['permute boss axes', n => { const p = n.entities.find(e => e.nbt.id.endsWith('supreme_bonescaller_not_despawn')).blockPos; [p[0], p[1]] = [p[1], p[0]]; }],
    ['permute caller axes', n => { const p = n.entities.find(e => e.nbt.id.endsWith('bonescaller_not_despawn')).blockPos; [p[0], p[2]] = [p[2], p[0]]; }],
    ['permute chest axes', n => { n.blocks.find(b => b.nbt?.LootTable).pos.reverse(); }],
    ['permute spawner axes', n => { const p = n.blocks.find(b => b.nbt?.id === 'minecraft:mob_spawner').pos; [p[0], p[1]] = [p[1], p[0]]; }],
    // 错误变体。
    ['replace boss with regular variant', n => { n.entities.find(e => e.nbt.id.endsWith('supreme_bonescaller_not_despawn')).nbt.id = `${NS}:supreme_bonescaller`; }],
    ['replace boss with stage two', n => { n.entities.find(e => e.nbt.id.endsWith('supreme_bonescaller_not_despawn')).nbt.id = `${NS}:supreme_bonescaller_stage_2`; }],
    ['replace caller with regular variant', n => { n.entities.find(e => e.nbt.id.endsWith('bonescaller_not_despawn')).nbt.id = `${NS}:bonescaller`; }],
    ['replace spider with cave spider', n => { n.entities.find(e => e.nbt.id === 'minecraft:spider').nbt.id = 'minecraft:cave_spider'; }],
    // 持久化与血量。
    ['unpersist boss', n => { n.entities.find(e => e.nbt.id.endsWith('supreme_bonescaller_not_despawn')).nbt.PersistenceRequired = 0; }],
    ['persist spider', n => { n.entities.find(e => e.nbt.id === 'minecraft:spider').nbt.PersistenceRequired = 1; }],
    ['override boss health', n => { n.entities.find(e => e.nbt.id.endsWith('supreme_bonescaller_not_despawn')).nbt.Health = 60; }],
    ['override caller health', n => { n.entities.find(e => e.nbt.id.endsWith('bonescaller_not_despawn')).nbt.Health = 30; }],
    // 刷怪笼。
    ['wrong baby cage entity', n => { n.blocks.find(b => b.nbt?.id === 'minecraft:mob_spawner' && b.pos.join() === '14,2,12').nbt.SpawnData.entity.id = 'minecraft:spider'; }],
    ['give baby cage a potential', n => { n.blocks.find(b => b.nbt?.id === 'minecraft:mob_spawner' && b.pos.join() === '14,2,12').nbt.SpawnPotentials = [{ data: { entity: { id: 'minecraft:vex' } }, weight: 1 }]; }],
    ['zero a native cage delay', n => { n.blocks.find(b => b.nbt?.id === 'minecraft:mob_spawner' && b.pos.join() === '13,7,6').nbt.Delay = 0; }],
    // 容器。
    ['wrong top chest table', n => { n.blocks.find(b => b.nbt?.LootTable === 'minecraft:chests/chest_level_3').nbt.LootTable = 'minecraft:chests/chest_level_1'; }],
    ['drop a chest', n => { n.blocks = n.blocks.filter(b => !(b.nbt?.LootTable === 'minecraft:chests/basic_chest' && b.pos[0] === 5)); }],
    ['barrel holds iron ingot', n => { n.blocks.find(b => b.pos.join() === '12,33,14').nbt.Items.push({ id: 'minecraft:iron_ingot', Count: 1 }); }],
    ['drop a barrel', n => { n.blocks = n.blocks.filter(b => !(b.pos.join() === '14,34,14')); }],
    ['drop the brewing stand', n => { n.blocks = n.blocks.filter(b => !(b.pos.join() === '4,23,12')); }],
    ['add an extra spawner', n => { n.palette.push({ Name: 'minecraft:spawner', Properties: {} }); n.blocks.push({ pos: [0, 0, 0], state: n.palette.length - 1, nbt: { id: 'minecraft:mob_spawner', SpawnData: { entity: { id: 'minecraft:spider' } }, SpawnPotentials: [] } }); }],
  ]) {
    await t.test('reject template mutation ' + label, () => {
      const data = nbt();
      checkTemplate(data);
      mutate(data);
      assert.throws(() => checkTemplate(data), assert.AssertionError);
    });
  }

  for (const [label, resource, mutate] of [
    ['basic_chest weight', 'minecraft/loot_tables/chests/basic_chest', j => j.pools[0].entries.find(e => e.name.endsWith('pieceofdarkmetal')).weight = 70],
    ['chest_level_2 pile weight', 'minecraft/loot_tables/chests/chest_level_2', j => j.pools[0].entries.find(e => e.name.endsWith('pileof_dark_metal')).weight = 111],
    ['chest_level_2 rolls', 'minecraft/loot_tables/chests/chest_level_2', j => j.pools[0].rolls.max = 2],
    ['chest_level_3 death totem weight', 'minecraft/loot_tables/chests/chest_level_3', j => j.pools[0].entries.find(e => e.name.endsWith('death_totem')).weight = 44],
    ['chest_level_3 reaper axe enchant', 'minecraft/loot_tables/chests/chest_level_3', j => j.pools[0].entries.find(e => e.name.endsWith('great_reaper_axe')).functions = []],
  ]) {
    await t.test('reject ' + label, () => {
      const target = 'data/' + resource + '.json';
      const data = JSON.parse(jar.read(target));
      mutate(data);
      const fake = { read: name => name === target ? Buffer.from(JSON.stringify(data)) : jar.read(name) };
      assert.throws(() => checkLootTables(fake), assert.AssertionError);
    });
  }

  const ddPin = manifest.find(p => p.file.startsWith('dimdoors-'));
  const dd = archive(process.env.MOZU_DD_JAR || path.join(path.dirname(file), ddPin.file));
  for (const [source, check, resource, mutate] of [
    [jar, checkStructureChain, `${NS}/worldgen/structure_set/dark_tower_taiga`, j => j.placement.spacing = 200],
    [jar, checkStructureChain, `${NS}/worldgen/structure/dark_tower_plain`, j => j.biomes = '#is_savanna'],
    [jar, checkStructureChain, `${NS}/worldgen/template_pool/dark_tower_forest`, j => j.elements[0].element.location = `${NS}:lookout_tower`],
    [dd, checkPocket, 'dimdoors/dimension_type/pocket', j => delete j.fixed_time],
  ]) {
    await t.test('reject ' + resource + ' ' + mutate.toString(), () => {
      const target = 'data/' + resource + '.json';
      const data = JSON.parse(source.read(target));
      mutate(data);
      const fake = { read: name => name === target ? Buffer.from(JSON.stringify(data)) : source.read(name) };
      assert.throws(() => check(fake), assert.AssertionError);
    });
  }

  const { inspect } = require('../pumpkin-review/audit-pumpkin-review.cjs');
  const SUP_ND = 'net.mcreator.borninchaosv.entity.SupremeBonescallerNotDespawnEntity';
  const SUP_STAGE2 = 'net.mcreator.borninchaosv.entity.SupremeBonescallerStage2Entity';
  const BONES_ND = 'net.mcreator.borninchaosv.entity.BonescallerNotDespawnEntity';
  const PROC = 'net.mcreator.borninchaosv.procedures.';
  const api = inspect(file, BIC_CLASSES);
  const forge = inspect(srg, FORGE_CLASSES);
  checkBonescallers(api);
  checkProcedures(api);
  checkForge(forge);

  for (const [label, check, cls, method, rx, to] of [
    // 首领两阶段与普通唤骨者。
    ['boss health', checkBonescallers, SUP_ND, 'createAttributes', /double 65\.0d/, 'double 80.0d'],
    ['stage two health', checkBonescallers, SUP_STAGE2, 'createAttributes', /double 60\.0d/, 'double 65.0d'],
    ['caller health', checkBonescallers, BONES_ND, 'createAttributes', /double 25\.0d/, 'double 30.0d'],
    ['boss despawns', checkBonescallers, SUP_ND, 'm_6785_', /iconst_0/, 'iconst_1'],
    ['boss arrow immunity removed', checkBonescallers, SUP_ND, 'm_6469_', 'AbstractArrow', 'OtherProjectile'],
    ['boss trident immunity removed', checkBonescallers, SUP_ND, 'm_6469_', 'DamageTypes.f_268714_:', 'DamageTypes.f_268671_:'],
    ['stage two trident immunity injected', checkBonescallers, SUP_STAGE2, 'm_6469_', 'DamageTypes.f_268722_:', 'DamageTypes.f_268714_:'],
    ['caller fall immunity removed', checkBonescallers, BONES_ND, 'm_6469_', 'DamageTypes.f_268671_:', 'DamageTypes.f_268631_:'],
    // 转阶段与受伤召唤。
    ['phase threshold', checkProcedures, PROC + 'SupremeBonecallerPriObnovlieniiTaktaSushchnostiProcedure', 'execute', /float 15\.0f/, 'float 30.0f'],
    ['phase successor', checkProcedures, PROC + 'SupremeBonecallerPriObnovlieniiTaktaSushchnostiProcedure', 'execute', 'SUPREME_BONESCALLER_STAGE_2:', 'OTHER_ENTITY:'],
    ['stage one hurt threshold', checkProcedures, PROC + 'BonecallerSupRanProcedure', 'execute', /float 5\.0f/, 'float 99.0f'],
    ['stage one imp target', checkProcedures, PROC + 'BonecallerSupRanProcedure', 'execute', 'BONE_IMP_MINION:', 'OTHER_ENTITY:'],
    ['stage one resistance', checkProcedures, PROC + 'BonecallerSupRanProcedure', 'execute', /sipush\s+140$/, 'sipush 20'],
    ['stage one cooldown', checkProcedures, PROC + 'BonecallerSupRanProcedure', 'execute', /sipush\s+240$/, 'sipush 100'],
    ['stage two hurt threshold', checkProcedures, PROC + 'BonecallProcedure', 'execute', /ifge\s+1205$/, 'ifgt 1205'],
    ['stage two damage boost', checkProcedures, PROC + 'BonecallProcedure', 'execute', 'f_19600_:', 'f_19606_:'],
    ['stage two imp count', checkProcedures, PROC + 'BonecallProcedure', 'execute', /sipush\s+260$/, 'sipush 10'],
    ['caller hurt threshold', checkProcedures, PROC + 'BonescallerKoghdaSushchnostRanienaProcedure', 'execute', /fconst_2/, 'fconst_1'],
    ['caller baby target', checkProcedures, PROC + 'BonescallerKoghdaSushchnostRanienaProcedure', 'execute', 'BABY_SKELETON_MINION:', 'OTHER_ENTITY:'],
    ['caller cooldown', checkProcedures, PROC + 'BonescallerKoghdaSushchnostRanienaProcedure', 'execute', /sipush\s+160$/, 'sipush 50'],
    ['stage two death advancement', checkProcedures, PROC + 'SupremeBonescallerStage2PriGibieliSushchnostiProcedure', 'execute', 'dismantledto_bones', 'other_advancement'],
    // Forge 语义。
    ['fixed time day branch', checkForge, 'net.minecraft.world.level.Level', 'm_46461_', /ifne\s+22$/, 'ifeq 22'],
    ['luck multiplier', checkForge, 'net.minecraft.world.level.storage.loot.LootPool', 'm_79053_', 'fmul', 'fadd'],
  ]) {
    await t.test('reject changed ' + label, () => {
      const original = check === checkForge ? forge : api;
      const mutant = changed(original.code(cls, method), rx, to);
      const fake = { ...original, code: (n, m) => n === cls && m === method ? mutant : original.code(n, m) };
      assert.throws(() => check(fake), assert.AssertionError);
    });
  }
});
