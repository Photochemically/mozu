'use strict';
// 反例测试：每个检查都要能抓住错误对象、分支或计数；缺原件则跳过，不得算通过。
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { archive, readNbt } = require('../audit-lib.cjs');
const {
  scan, sources, bridgeSources, checkBridge, checkTemplate, checkStructureChain, checkLootTables,
  checkDoorKnight, checkDecaying, checkSpirit, checkProcedures, checkForge, checkPocket,
  BIC_CLASSES, FORGE_CLASSES, REPORT,
} = require('./audit-lookout.cjs');

const NS = 'born_in_chaos_v1';

function changed(lines, pattern, replacement) {
  const copy = lines.map(l => l.replace(pattern, replacement));
  assert.notDeepEqual(copy, lines, 'mutation did not hit a real instruction');
  return copy;
}

test('fixed gate, exact layout, slab route and managed-child cap are present', () => checkBridge(bridgeSources()));

test('reject a bridge dropping the not-despawn door knight check', () => {
  const src = bridgeSources();
  src.layout = src.layout.replace('"born_in_chaos_v1:door_knight_not_despawn"', '"born_in_chaos_v1:door_knight"');
  assert.notEqual(src.layout, bridgeSources().layout);
  assert.throws(() => checkBridge(src), assert.AssertionError);
});

test('reject missing entity position, slab probe or managed-child gate', () => {
  for (const [key, pattern] of [['layout', 'block(9,29,10)'], ['probe', 'Blocks.SPRUCE_SLAB'],
    ['population', 'born_in_chaos_v1:maggot'], ['guard', '!PocketPopulation.managedChild(id,true))return;']]) {
    const src = bridgeSources();
    src[key] = src[key].replaceAll(pattern, 'missing');
    assert.throws(() => checkBridge(src), assert.AssertionError);
  }
});

for (const [key, token] of [
  ['placement', 'if(!target.addFreshEntity(entity))returnfalse;'],
  ['job', '!bic.matchesEntities(bicInhabitants)'], ['job', 'TowerCages.bind(world,portal,bic)'],
  ['layout', 'actual.size()==expected.size()'], ['sites', '3,31,6,"restless_spirit","minecraft:vex"'],
  ['cages', '!site.original(cage.saveWithId(),false)'], ['cages', '!inside(bounds,pos)'],
  ['spiritMixin', 'Level;m_46472_()'], ['predicate', 'call.used||'], ['predicate', 'call.adapted=!call.full'],
  ['population', 'tower&&BABY.equals'], ['guard', 'BossEncounter.tower(portal)'],
  ['guard', '!roster.filtersPocket(tier,door,content)'], ['guard', 'PocketCensus.get(level,portal)'],
]) {
  test('reject changed bridge ' + key + ' ' + token, () => {
    const src = bridgeSources();
    assert.ok(src[key].includes(token));
    src[key] = src[key].replaceAll(token, 'invalid');
    assert.throws(() => checkBridge(src), assert.AssertionError);
  });
}

test('forest/plains share one template with different biome and placement settings', { skip: !process.env.MOZU_BIC_JAR || !fs.existsSync(process.env.MOZU_BIC_JAR) ? 'BiC jar unavailable' : false }, () => {
  const jar = archive(process.env.MOZU_BIC_JAR);
  const chain = checkStructureChain(jar);
  assert.equal(chain.sets.length, 2);
  assert.equal(chain.sharedTemplate, `${NS}:lookout_tower`);
  assert.deepEqual(chain.sets.map(s => s.biomes), ['#is_forest', 'plains']);
  assert.deepEqual(chain.sets.map(s => s.placement.spacing), [65, 200]);
});

const { file, srg } = sources();
const missing = !file || !fs.existsSync(file) || !fs.existsSync(srg);

test('locked originals and mutation controls', { skip: missing ? 'BiC or Forge SRG unavailable' : false }, async t => {
  const manifest = JSON.parse(fs.readFileSync(path.join(__dirname, '..', '..', 'mod-audit', 'manifest.json'), 'utf8').replace(/^\uFEFF/, ''));

  await t.test('rebuild matches complete evidence', () => {
    assert.deepEqual(scan(file, srg, manifest), JSON.parse(fs.readFileSync(REPORT, 'utf8')));
  });

  const jar = archive(file);
  const nbt = () => readNbt(jar.read(`data/${NS}/structures/lookout_tower.nbt`));

  for (const [label, mutate] of [
    ['float position disagrees with block', n => n.entities[0].pos[0]++],
    ['max health override', n => n.entities[0].nbt.Attributes.push({ Name: 'minecraft:generic.max_health', Base: 60 })],
    ['extra loot table', n => n.blocks.find(b => b.nbt?.Items?.length).nbt.LootTable = 'minecraft:chests/basic_chest'],
    ['swap high and highest loot', n => {
      const c = n.blocks.find(b => b.pos.join(',') === '5,25,10').nbt;
      const d = n.blocks.find(b => b.pos.join(',') === '4,34,5').nbt;
      [c.LootTable, d.LootTable] = [d.LootTable, c.LootTable];
    }],
    ['barrel count', n => n.blocks.find(b => b.nbt?.Items?.length).nbt.Items[0].Count++],
    ['barrel slot collision', n => {
      const items = n.blocks.find(b => b.nbt?.Items?.length).nbt.Items;
      items[1].Slot = items[0].Slot;
    }],
    // 坐标换轴。
    ['permute door knight axes', n => { const p = n.entities.find(e => e.nbt.id.endsWith('door_knight_not_despawn')).blockPos; [p[0], p[1]] = [p[1], p[0]]; }],
    ['permute spider axes', n => { const p = n.entities.find(e => e.nbt.id === 'minecraft:spider').blockPos; [p[2], p[0]] = [p[0], p[2]]; }],
    ['permute chest axes', n => { n.blocks.find(b => b.nbt?.LootTable).pos.reverse(); }],
    ['permute spawner axes', n => { const p = n.blocks.find(b => b.nbt?.id === 'minecraft:mob_spawner').pos; [p[0], p[1]] = [p[1], p[0]]; }],
    // 错误变体。
    ['replace door knight with regular variant', n => { n.entities.find(e => e.nbt.id.endsWith('door_knight_not_despawn')).nbt.id = `${NS}:door_knight`; }],
    ['replace decaying zombie with regular variant', n => { n.entities.find(e => e.nbt.id.endsWith('decaying_zombie_not_despawn')).nbt.id = `${NS}:decaying_zombie`; }],
    ['replace spider with cave spider', n => { n.entities.find(e => e.nbt.id === 'minecraft:spider').nbt.id = 'minecraft:cave_spider'; }],
    // 持久化与血量。
    ['unpersist door knight', n => { n.entities.find(e => e.nbt.id.endsWith('door_knight_not_despawn')).nbt.PersistenceRequired = 0; }],
    ['persist spider', n => { n.entities.find(e => e.nbt.id === 'minecraft:spider').nbt.PersistenceRequired = 1; }],
    ['override door knight health', n => { n.entities.find(e => e.nbt.id.endsWith('door_knight_not_despawn')).nbt.Health = 35; }],
    // 刷怪笼分支与候选。
    ['wrong bottom spawner entity', n => { n.blocks.find(b => b.nbt?.id === 'minecraft:mob_spawner' && b.pos.join() === '4,10,4').nbt.SpawnData.entity.id = 'minecraft:spider'; }],
    ['give bottom spawner a potential', n => { n.blocks.find(b => b.nbt?.id === 'minecraft:mob_spawner' && b.pos.join() === '4,10,4').nbt.SpawnPotentials = [{ data: { entity: { id: 'minecraft:vex' } }, weight: 1 }]; }],
    ['wrong top spawner potential', n => { n.blocks.find(b => b.nbt?.id === 'minecraft:mob_spawner' && b.pos.join() === '3,31,6').nbt.SpawnPotentials = [{ data: { entity: { id: 'minecraft:spider' } }, weight: 1 }]; }],
    // 容器与战利品表。
    ['wrong top chest table', n => { n.blocks.find(b => b.nbt?.LootTable === 'minecraft:chests/chest_level_1').nbt.LootTable = 'minecraft:chests/basic_chest'; }],
    ['refill a chest', n => { n.blocks.find(b => b.nbt?.LootTable).nbt.Items = [{ id: 'minecraft:iron_ingot', Count: 1 }]; }],
    ['add an item frame', n => { n.palette.push({ Name: 'minecraft:item_frame' }); n.blocks.push({ pos: [0, 0, 0], state: n.palette.length - 1, nbt: {} }); }],
    ['barrel holds iron ingot', n => { n.blocks.find(b => b.pos.join() === '2,25,8').nbt.Items.push({ id: 'minecraft:iron_ingot', Count: 1 }); }],
    ['add a spawner', n => { n.palette.push({ Name: 'minecraft:spawner', Properties: {} }); n.blocks.push({ pos: [0, 0, 0], state: n.palette.length - 1, nbt: { id: 'minecraft:mob_spawner', SpawnData: { entity: { id: 'minecraft:spider' } }, SpawnPotentials: [] } }); }],
    ['drop a chest', n => { n.blocks = n.blocks.filter(b => !(b.nbt?.LootTable === 'minecraft:chests/basic_chest' && b.pos[0] === 4 && b.pos[1] === 1)); }],
  ]) {
    await t.test('reject template mutation ' + label, () => {
      const data = nbt();
      checkTemplate(data);
      mutate(data);
      assert.throws(() => checkTemplate(data), assert.AssertionError);
    });
  }

  // 战利品权重 / 抽取次数反例。
  for (const [label, resource, mutate] of [
    ['basic_chest dark metal weight', 'minecraft/loot_tables/chests/basic_chest', j => j.pools[0].entries.find(e => e.name.endsWith('pieceofdarkmetal')).weight = 70],
    ['basic_chest total weight change', 'minecraft/loot_tables/chests/basic_chest', j => j.pools[0].entries.find(e => e.name === 'minecraft:iron_ingot').weight = 4],
    ['basic_chest bonus rolls', 'minecraft/loot_tables/chests/basic_chest', j => j.pools[0].bonus_rolls.max = 9],
    ['chest_level_1 diamond weight', 'minecraft/loot_tables/chests/chest_level_1', j => j.pools[0].entries.find(e => e.name === 'minecraft:diamond').weight = 40],
    ['chest_level_1 rolls', 'minecraft/loot_tables/chests/chest_level_1', j => j.pools[0].rolls.max = 2],
    ['iron sword not treasure', 'minecraft/loot_tables/chests/chest_level_1', j => j.pools[0].entries.find(e => e.name === 'minecraft:iron_sword').functions[1].treasure = false],
    ['door knight dark metal weight', `${NS}/loot_tables/entities/door_knight_not_despawn`, j => j.pools[1].entries.find(e => e.name.endsWith('pieceofdarkmetal')).weight = 20],
    ['door knight gains looting', `${NS}/loot_tables/entities/door_knight_not_despawn`, j => j.pools[1].entries.find(e => e.name.endsWith('pieceofdarkmetal')).functions.push({ function: 'looting_enchant', count: { min: 0, max: 1 } })],
    ['normal knight wrong looting limit', NS + '/loot_tables/entities/door_knight',
      j => j.pools[1].entries.find(e => e.name.endsWith('pieceofdarkmetal')).functions[1].limit = 99],
    ['normal knight choice denominator', NS + '/loot_tables/entities/door_knight', j => j.pools[1].entries[0].weight++],
    ['persistent knight extra roll', NS + '/loot_tables/entities/door_knight_not_despawn', j => j.pools[1].rolls++],
    ['pickaxe enchant level', 'minecraft/loot_tables/chests/chest_level_1',
      j => j.pools[0].entries.find(e => e.name === 'minecraft:iron_pickaxe').functions[1].levels.max++],
    ['restless spirit roll count', `${NS}/loot_tables/entities/restless_spirit`, j => j.pools[0].rolls = { min: 1, max: 1 }],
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
    [jar, checkStructureChain, `${NS}/worldgen/structure_set/observation_tower_forest`, j => j.placement.spacing = 200],
    [jar, checkStructureChain, `${NS}/worldgen/structure/observation_tower_plains`, j => j.biomes = '#is_savanna'],
    [jar, checkStructureChain, `${NS}/worldgen/template_pool/observation_tower_forest`, j => j.elements[0].element.location = `${NS}:dark_tower`],
    [dd, checkPocket, 'dimdoors/dimension/dungeon_pockets', j => j.generator.biome_source.biome = 'minecraft:plains'],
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

  // 字节码反例：门骑士 / 腐烂僵尸 / 不安之魂的关键分支、数值与目标。
  const { inspect } = require('../pumpkin-review/audit-pumpkin-review.cjs');
  const DOOR_ND = 'net.mcreator.borninchaosv.entity.DoorKnightNotDespawnEntity';
  const DOOR = 'net.mcreator.borninchaosv.entity.DoorKnightEntity';
  const DECAY_ND = 'net.mcreator.borninchaosv.entity.DecayingZombieNotDespawnEntity';
  const SPIRIT = 'net.mcreator.borninchaosv.entity.RestlessSpiritEntity';
  const PROC = 'net.mcreator.borninchaosv.procedures.';
  const hurt = PROC + 'ZombieswithDoorKoghdaSushchnostRanienaProcedure';
  const tick = PROC + 'DecayingZombiePriObnovlieniiTaktaSushchnostiProcedure';
  const api = inspect(file, BIC_CLASSES);
  const forge = inspect(srg, FORGE_CLASSES);
  checkDoorKnight(api);
  checkDecaying(api);
  checkSpirit(api);
  checkProcedures(api);
  checkForge(forge);

  for (const [label, check, cls, method, rx, to] of [
    // 常驻变体持久化与属性。
    ['door knight despawns', checkDoorKnight, DOOR_ND, 'm_6785_', /iconst_0/, 'iconst_1'],
    ['door knight health', checkDoorKnight, DOOR_ND, 'createAttributes', /double 30\.0d/, 'double 35.0d'],
    ['door knight armor', checkDoorKnight, DOOR_ND, 'createAttributes', /double 7\.0d/, 'double 9.0d'],
    ['door knight damage', checkDoorKnight, DOOR_ND, 'createAttributes', /double 6\.0d/, 'double 3.0d'],
    ['door knight drown branch', checkDoorKnight, DOOR_ND, 'm_6469_', /ifeq\s+36$/, 'ifne 36'],
    ['door knight death tick', checkDoorKnight, DOOR_ND, 'm_6153_', /bipush\s+30/, 'bipush 20'],
    ['door knight sun burn injected', checkDoorKnight, DOOR_ND, 'm_6075_', 'Monster.m_6075_:', 'OtherProcedure.execute:'],
    ['regular door knight persists', checkDoorKnight, DOOR, 'createAttributes', /double 30\.0d/, 'double 31.0d'],
    // 腐烂僵尸。
    ['decaying zombie despawns', checkDecaying, DECAY_ND, 'm_6785_', /iconst_0/, 'iconst_1'],
    ['decaying zombie health', checkDecaying, DECAY_ND, 'createAttributes', /double 30\.0d/, 'double 25.0d'],
    ['decaying zombie death tick', checkDecaying, DECAY_ND, 'm_6153_', /bipush\s+20/, 'bipush 30'],
    ['decaying zombie hurt procedure', checkDecaying, DECAY_ND, 'm_6469_', 'Monster.m_6469_:', 'OtherProcedure.execute:'],
    // 不安之魂。
    ['spirit health', checkSpirit, SPIRIT, 'createAttributes', /double 24\.0d/, 'double 40.0d'],
    ['spirit mob type undead', checkSpirit, SPIRIT, 'm_6336_', 'MobType.f_21640_:', 'MobType.f_21641_:'],
    ['spirit fall immunity removed', checkSpirit, SPIRIT, 'm_6469_', /ifeq\s+34$/, 'ifne 34'],
    ['spirit gravity', checkSpirit, SPIRIT, 'm_8107_', 'm_20242_:', 'other:'],
    // 过程分支与召唤目标。
    ['door knight hurt threshold', checkProcedures, PROC + 'ZombieswithDoorKoghdaSushchnostRanienaProcedure', 'execute', /float 5\.0f/, 'float 99.0f'],
    ['door knight resistance amplifier', checkProcedures, PROC + 'ZombieswithDoorKoghdaSushchnostRanienaProcedure', 'execute', /iconst_3/, 'iconst_0'],
    ['door knight maggot roll', checkProcedures, PROC + 'DoorKnightDeathTimeIsReachedProcedure', 'execute', /ifge\s+531$/, 'ifle 531'],
    ['door knight maggot type', checkProcedures, PROC + 'DoorKnightDeathTimeIsReachedProcedure', 'execute', 'MAGGOT:', 'OTHER_ENTITY:'],
    ['decaying transform threshold', checkProcedures, PROC + 'DecayingZombiePriObnovlieniiTaktaSushchnostiProcedure', 'execute', /float 5\.0f/, 'float 1.0f'],
    ['decaying transform target', checkProcedures, PROC + 'DecayingZombiePriObnovlieniiTaktaSushchnostiProcedure', 'execute', 'DECREPIT_SKELETON:', 'OTHER_ENTITY:'],
    ['decaying burn duration', checkProcedures, PROC + 'DecayingZombiePriObnovlieniiTaktaSushchnostiProcedure', 'execute', /iconst_5/, 'iconst_1'],
    ['spirit disappear vs burn', checkProcedures, PROC + 'SpiritGonProcedure', 'execute', 'm_146870_:', 'm_20254_:'],
    ['spirit disappear gamerule', checkProcedures, PROC + 'SpiritGonProcedure', 'execute', 'DISAPPEARANCEOFSPIRITSUNDERTHESUN:', 'OTHER_RULE:'],
    ['causing entity', checkDoorKnight, DOOR_ND, 'm_6469_', 'm_7639_:', 'm_7640_:'],
    ['knight recipient', checkProcedures, hurt, 'execute', /188: aload\s+7$/, '188: aload 8'],
    ['knight existing effect guard', checkProcedures, hurt, 'execute', /ifne\s+274$/, 'ifeq 274'],
    ['second maggot attempt', checkProcedures, PROC + 'DoorKnightDeathTimeIsReachedProcedure', 'execute', /ifnull\s+273$/, 'ifnull 531'],
    ['zero health excluded', checkProcedures, tick, 'execute', 'm_21223_:', 'm_6084_: m_21223_:'],
    ['early return on transformation', checkProcedures, tick, 'execute', /502: aload_0$/, '502: return'],
    ['no discard on failed conversion', checkProcedures, tick, 'execute', /ifnull\s+218$/, 'ifnull 502'],
    ['infestation cutoff', checkProcedures, tick, 'execute', /if_icmpgt\s+952$/, 'if_icmpge 952'],
    ['rotten flesh loop', checkProcedures, tick, 'execute', /if_icmpge\s+302$/, 'if_icmpgt 302'],
    ['hunger recipient blocking', checkProcedures, PROC + 'DZombieDProcedure', 'execute', 'm_21254_:', 'other:'],
    ['infestation interaction', checkProcedures, PROC + 'SwarmerPreparationProcedure', 'execute', 'm_6144_:', 'other:'],
    ['fly infestation duration', checkProcedures, PROC + 'CorpseflyatacProcedure', 'execute', /sipush\s+400$/, 'sipush 40'],
    ['swarm hurt target', checkProcedures, PROC + 'SwarmerPriRanieniiSushchnostiProcedure', 'execute', 'CORPSE_FLY:', 'OTHER:'],
    ['swarm death target', checkProcedures, PROC + 'SwarmerDeathTimeIsReachedProcedure', 'execute', 'BLOODY_GADFLY:', 'OTHER:'],
    ['spirit light limit', checkProcedures, PROC + 'RestlessSpiritNaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure',
      'execute', 'iconst_4', 'iconst_5'],
    ['spirit slow', checkProcedures, PROC + 'PiritAtacProcedure', 'execute', /bipush\s+60$/, 'bipush 6'],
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
