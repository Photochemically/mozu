// Born in Chaos 1.7.5 瞭望塔（observation_tower / lookout_tower）离线兼容审查：只读核对锁定原件。
// 追踪：结构集 → 结构 → 模板池 → 实际 NBT；常驻变体（门骑士、腐烂僵尸、蜘蛛）的
// 属性 / 持久化 / 受击 / 逐刻 / 死亡 / 掉落；不安之魂与恼鬼的刷怪笼来源；
// 两个 minecraft 命名空间箱子战利品表（basic_chest、chest_level_1）与预装木桶；
// 桥接只读对照（不重填容器、不新增预算怪）。
//
// 运行（在仓库根目录）：
//   MOZU_BIC_JAR=<清单锁定的 born_in_chaos_[Forge]1.20.1_1.7.5.jar> \
//     node work/l13/lookout-review/audit-lookout.cjs              # 与已提交证据逐字段比对
//   ... 同上 ... --write                                           # 重建本目录证据
// Forge 语义原件默认取仓库内 gradle-cache（相对路径），可另指定 MOZU_FORGE_SRG_JAR。
// Dimensional Doors 默认从 BiC 同目录按清单文件名读取，可用 MOZU_DD_JAR 指定。
// javap 取自 JAVA_HOME（缺省回落 PATH）。缺少任何原件或指令对不上时报错退出，不得视为通过。
// 脚本不写游戏文件、不执行模组代码，只读 JAR、NBT 与字节码。审查结论不改变游戏配置。
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const assert = require('node:assert/strict');
const { archive, readNbt } = require('../audit-lib.cjs');
const { inspect, forgeDefault, checkPin } = require('../pumpkin-review/audit-pumpkin-review.cjs');
const { ordered } = require('../pumpkin-review/verify-pumpkin-paths.cjs');

const REPORT = path.join(__dirname, 'lookout-review.json');
const REPO = path.join(__dirname, '..', '..', '..');
const NS = 'born_in_chaos_v1';
const BIC = 'net.mcreator.borninchaosv.';
const sha = buf => crypto.createHash('sha256').update(buf).digest('hex');

// 本审查锁定的类（BiC 原件 + Forge 语义对照）。
const DOOR_ND = BIC + 'entity.DoorKnightNotDespawnEntity';
const DOOR = BIC + 'entity.DoorKnightEntity';
const DECAY_ND = BIC + 'entity.DecayingZombieNotDespawnEntity';
const DECAY = BIC + 'entity.DecayingZombieEntity';
const SPIRIT = BIC + 'entity.RestlessSpiritEntity';
const PROC = BIC + 'procedures.';
const DOOR_DEATH = PROC + 'DoorKnightDeathTimeIsReachedProcedure';
const DOOR_HURT = PROC + 'ZombieswithDoorKoghdaSushchnostRanienaProcedure';
const DOOR_ATTACK = PROC + 'ZombieswithDoorPriObnovlieniiTaktaSushchnostiProcedure';
const DOOR_NATURAL = PROC + 'ZombieswithDoorNaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure';
const DECAY_TICK = PROC + 'DecayingZombiePriObnovlieniiTaktaSushchnostiProcedure';
const DECAY_NATURAL = PROC + 'DecayingZombieNaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure';
const SPIRIT_TICK = PROC + 'RestlessSpiritPriObnovlieniiTaktaSushchnostiProcedure';
const SPIRIT_NATURAL = PROC + 'RestlessSpiritNaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure';
const SPIRIT_GON = PROC + 'SpiritGonProcedure';
const DECAY_ATTACK = PROC + 'DZombieDProcedure';
const INFEST = PROC + 'SwarmerPreparationProcedure';
const FLY = PROC + 'CorpseflyatacProcedure';
const SPIRIT_ATTACK = PROC + 'PiritAtacProcedure';
const SWARMER = BIC + 'entity.SwarmerEntity';
const SWARM_HURT = PROC + 'SwarmerPriRanieniiSushchnostiProcedure';
const SWARM_DEATH = PROC + 'SwarmerDeathTimeIsReachedProcedure';
const BIC_CLASSES = [DOOR_ND, DOOR, DECAY_ND, DECAY, SPIRIT,
  DOOR_DEATH, DOOR_HURT, DOOR_ATTACK, DOOR_NATURAL, DECAY_TICK, DECAY_NATURAL, SPIRIT_TICK, SPIRIT_NATURAL, SPIRIT_GON,
  DECAY_ATTACK, INFEST, FLY, SPIRIT_ATTACK, SWARMER, SWARM_HURT, SWARM_DEATH];
const LEVEL = 'net.minecraft.world.level.Level';
const LOOT = 'net.minecraft.world.level.storage.loot.LootPool';
const FORGE_CLASSES = [LEVEL, LOOT];

// SRG 名称已经对照项目 1.20.1 official-to-SRG 映射核对（见正文 REPORT.md）。
const SRG = {
  // 方法
  'm_6785_': 'removeWhenFarAway', 'm_6336_': 'getMobType', 'm_7472_': 'dropCustomDeathLoot',
  'm_6469_': 'hurt', 'm_6075_': 'baseTick', 'm_6153_': 'tickDeath', 'm_8099_': 'registerGoals',
  'm_6037_': 'createNavigation', 'm_20242_': 'setNoGravity', 'm_8107_': 'aiStep',
  'm_142687_': 'Entity.remove(RemovalReason)', 'm_146870_': 'Entity.discard',
  'm_21226_': 'dropExperience', 'm_21223_': 'getHealth', 'm_21023_': 'hasEffect',
  'm_21124_': 'getEffect', 'm_19557_': 'MobEffectInstance.getDuration', 'm_7292_': 'addEffect',
  'm_20254_': 'setSecondsOnFire', 'm_20095_': 'clearFire', 'm_20071_': 'isInWaterRainOrBubble',
  'm_6060_': 'isOnFire', 'm_5830_': 'isInWall', 'm_6210_': 'refreshDimensions',
  'm_19983_': 'spawnAtLocation', 'm_262496_': 'EntityType.spawn', 'm_276093_': 'DamageSource.is',
  'm_7639_': 'DamageSource.getEntity', 'm_7640_': 'DamageSource.getDirectEntity',
  'm_46461_': 'Level.isDay', 'm_46861_': 'LevelReader.canSeeSkyFromBelowWater',
  'm_46803_': 'LevelReader.getMaxLocalRawBrightness', 'm_5776_': 'Level.isClientSide',
  'm_6106_': 'LevelAccessor.getLevelData', 'm_5470_': 'LevelData.getGameRules',
  'm_46207_': 'GameRules.getBoolean', 'm_6533_': 'LevelData.isRaining', 'm_6534_': 'LevelData.isThundering',
  'm_60734_': 'BlockState.getBlock', 'm_8055_': 'LevelAccessor.getBlockState',
  'm_78945_': 'LootContext.getLuck', 'm_142683_': 'IntProvider.getInt', 'm_142688_': 'FloatProvider.getFloat',
  'm_14143_': 'Mth.floor', 'm_63967_': 'DimensionType.hasFixedTime',
  // 字段
  'f_21641_': 'MobType.UNDEAD', 'f_21640_': 'MobType.UNDEFINED', 'f_20919_': 'LivingEntity.deathTime',
  'f_268722_': 'DamageTypes.DROWN', 'f_268671_': 'DamageTypes.FALL', 'f_268493_': 'DamageTypes.WITHER',
  'f_268641_': 'DamageTypes.WITHER_SKULL', 'f_42583_': 'Items.ROTTEN_FLESH', 'f_50450_': 'Blocks.MAGMA_BLOCK',
  'f_22279_': 'Attributes.MOVEMENT_SPEED', 'f_22276_': 'Attributes.MAX_HEALTH', 'f_22284_': 'Attributes.ARMOR',
  'f_22281_': 'Attributes.ATTACK_DAMAGE', 'f_22277_': 'Attributes.FOLLOW_RANGE',
  'f_22278_': 'Attributes.KNOCKBACK_RESISTANCE', 'f_22282_': 'Attributes.ATTACK_KNOCKBACK',
  'f_22280_': 'Attributes.FLYING_SPEED', 'f_19606_': 'MobEffects.DAMAGE_RESISTANCE',
  'f_19597_': 'MobEffects.MOVEMENT_SLOWDOWN', 'f_19612_': 'MobEffects.HUNGER',
  'm_21254_': 'isBlocking', 'm_21205_': 'getMainHandItem', 'm_6144_': 'isShiftKeyDown',
  'm_41774_': 'ItemStack.shrink', 'm_7967_': 'ServerLevel.addFreshEntity',
};

function checkStructureChain(jar) {
  const json = p => JSON.parse(jar.read(p + '.json'));
  const digest = p => sha(jar.read(p));
  const sets = ['forest', 'plains'].map(biome => {
    const set = json(`data/${NS}/worldgen/structure_set/observation_tower_${biome}`);
    const structure = json(`data/${NS}/worldgen/structure/observation_tower_${biome}`);
    const pool = json(`data/${NS}/worldgen/template_pool/observation_tower_${biome}`);
    assert.deepEqual(set.structures, [{ structure: `${NS}:observation_tower_${biome}`, weight: 1 }]);
    const [spacing, separation, salt] = { forest: [65, 12, 1528432837], plains: [200, 12, 1237288945] }[biome];
    assert.deepEqual(set.placement, { type: 'minecraft:random_spread', spacing, separation, salt });
    assert.equal(pool.name, structure.start_pool);
    assert.equal(pool.elements[0].weight, 1);
    assert.equal(structure.type, 'minecraft:jigsaw');
    assert.equal(structure.start_pool, `${NS}:observation_tower_${biome}`);
    assert.equal(structure.project_start_to_heightmap, 'WORLD_SURFACE');
    assert.deepEqual(structure.spawn_overrides, {});
    assert.equal(structure.terrain_adaptation, 'beard_thin');
    assert.equal(pool.fallback, 'minecraft:empty');
    assert.equal(pool.elements.length, 1);
    const elem = pool.elements[0].element;
    assert.equal(elem.element_type, 'minecraft:single_pool_element');
    assert.equal(elem.location, `${NS}:lookout_tower`, 'Both biome variants share one template');
    assert.equal(elem.projection, 'rigid');
    assert.deepEqual(elem.processors, { processors: [{ processor_type: 'minecraft:block_ignore', blocks: [{ Name: 'minecraft:structure_block' }] }] });
    return {
      set: `${NS}:observation_tower_${biome}`,
      placement: set.placement, startPool: structure.start_pool,
      setSha256: digest(`data/${NS}/worldgen/structure_set/observation_tower_${biome}.json`),
      biomes: structure.biomes,
      heightmap: structure.project_start_to_heightmap,
      template: elem.location,
      structureSha256: digest(`data/${NS}/worldgen/structure/observation_tower_${biome}.json`),
      poolSha256: digest(`data/${NS}/worldgen/template_pool/observation_tower_${biome}.json`),
    };
  });
  assert.deepEqual(sets.map(s => s.template), [`${NS}:lookout_tower`, `${NS}:lookout_tower`]);
  assert.deepEqual(sets.map(s => s.biomes), ['#is_forest', 'plains']);
  return { sets, sharedTemplate: `${NS}:lookout_tower` };
}

function checkTemplate(nbt) {
  assert.ok(nbt.palette && !nbt.palettes, 'Unreviewed multi-palette template');
  assert.deepEqual(nbt.size, [13, 48, 13]);
  assert.equal(nbt.blocks.length, 4426);
  assert.equal(nbt.palette.length, 157);
  const names = nbt.palette.map(p => p.Name);
  const blockOf = b => names[b.state];
  assert.equal(nbt.blocks.filter(b => ['minecraft:jigsaw', 'minecraft:structure_block',
    'minecraft:command_block', 'minecraft:chain_command_block', 'minecraft:repeating_command_block']
    .includes(blockOf(b))).length, 0, 'No jigsaw/command/connector blocks');

  assert.equal(nbt.entities.length, 4, 'Four preset entities');
  const entities = nbt.entities.map(({ pos, blockPos, nbt: e }) => ({
    id: e.id, blockPos: [...blockPos], pos: [...pos], extra: e,
  }));
  const byId = {};
  for (const e of entities) byId[e.id] = (byId[e.id] ?? 0) + 1;
  assert.deepEqual(byId, {
    [NS + ':door_knight_not_despawn']: 1,
    [NS + ':decaying_zombie_not_despawn']: 2,
    'minecraft:spider': 1,
  }, 'Expected lookout preset entities');

  for (const { pos, blockPos, extra } of entities) {
    assert.deepEqual(pos.map(Math.floor), blockPos, 'Block coordinates match entity position');
    assert.ok(!extra.Attributes?.some(a => a.Name === 'minecraft:generic.max_health'));
    assert.equal(extra['forge:spawn_type'], undefined, 'Template entities carry no spawn_type');
    assert.equal(extra.Passengers, undefined);
    assert.equal(extra.Leash, undefined);
    assert.equal(extra.HandItems.length, 2);
    assert.equal(extra.ArmorItems.length, 4);
  }

  const door = entities.find(e => e.id === NS + ':door_knight_not_despawn');
  assert.deepEqual(door.blockPos, [6, 1, 8]);
  assert.equal(door.extra.PersistenceRequired, 1);
  assert.equal(door.extra.Health, 30, 'Door knight template health matches max health');
  assert.ok(door.extra.HandItems.every(i => Object.keys(i).length === 0), 'Empty hands');
  assert.ok(door.extra.ArmorItems.every(i => Object.keys(i).length === 0), 'Empty armor');

  const decaying = entities.filter(e => e.id === NS + ':decaying_zombie_not_despawn');
  assert.deepEqual(decaying.map(d => d.blockPos.join(',')).sort(), ['4,25,9', '6,25,2']);
  for (const d of decaying) {
    assert.equal(d.extra.PersistenceRequired, 1);
    assert.equal(d.extra.Health, 30, 'Decaying zombie template health matches max health');
    assert.ok(d.extra.HandItems.every(i => Object.keys(i).length === 0));
    assert.ok(d.extra.ArmorItems.every(i => Object.keys(i).length === 0));
  }

  const spider = entities.find(e => e.id === 'minecraft:spider');
  assert.deepEqual(spider.blockPos, [9, 29, 10]);
  assert.equal(spider.extra.PersistenceRequired, 0, 'Spider is NOT persistence-required');
  assert.equal(spider.extra.Health, 16, 'Spider template health matches vanilla max health');

  // 五个未开箱的战利品箱（仅 LootTable，无 Items），四个 basic_chest、一个 chest_level_1。
  const chests = nbt.blocks.filter(b => blockOf(b) === 'minecraft:chest' && b.nbt && b.nbt.LootTable);
  assert.equal(nbt.blocks.filter(b => blockOf(b) === 'minecraft:chest').length, 5);
  assert.equal(nbt.blocks.filter(b => b.nbt?.LootTable !== undefined).length, 5);
  assert.equal(chests.length, 5, 'Five chests');
  assert.ok(chests.every(c => c.nbt.Items === undefined), 'Chests are unopened (loot table only)');
  const lootByPos = Object.fromEntries(chests.map(c => [c.pos.join(','), c.nbt.LootTable]));
  assert.deepEqual(lootByPos, {
    '4,1,3': 'minecraft:chests/basic_chest',
    '4,14,8': 'minecraft:chests/basic_chest',
    '9,25,2': 'minecraft:chests/basic_chest',
    '4,34,5': 'minecraft:chests/basic_chest',
    '5,25,10': 'minecraft:chests/chest_level_1',
  });

  // 预装容器：8 个有货木桶，其余空桶；无酿造台、无展示框。
  const filled = nbt.blocks.filter(b => b.nbt && Array.isArray(b.nbt.Items) && b.nbt.Items.length > 0);
  assert.ok(filled.every(c => blockOf(c) === 'minecraft:barrel'), 'Prefilled containers are barrels');
  assert.equal(filled.length, 8, 'Eight prefilled barrels');
  const emptyBarrels = nbt.blocks.filter(b => blockOf(b) === 'minecraft:barrel' && (!b.nbt || !b.nbt.Items || !b.nbt.Items.length));
  assert.equal(emptyBarrels.length, 44);
  assert.equal(nbt.blocks.filter(b => ['minecraft:brewing_stand', 'minecraft:item_frame'].includes(blockOf(b))).length, 0,
    'No brewing stands or item frames');

  // 八个有货木桶只装种子/苹果/土豆/胡萝卜，无金属或成长材料。
  const allowedItems = new Set(['minecraft:pumpkin_seeds', 'minecraft:wheat_seeds', 'minecraft:melon_seeds',
    'minecraft:apple', 'minecraft:potato', 'minecraft:carrot']);
  const contents = Object.fromEntries(filled.map(b => {
    const counts = {};
    const slots = new Set();
    for (const it of b.nbt.Items) {
      assert.ok(allowedItems.has(it.id), 'Unexpected barrel item ' + it.id);
      assert.ok(Number.isInteger(it.Slot) && it.Slot >= 0 && it.Slot < 27 && !slots.has(it.Slot));
      slots.add(it.Slot);
      assert.ok(Number.isInteger(it.Count) && it.Count > 0 && it.Count <= 64);
      const id = it.id.slice('minecraft:'.length);
      counts[id] = (counts[id] ?? 0) + it.Count;
    }
    return [b.pos.join(','), counts];
  }));
  assert.deepEqual(contents, {
    '3,1,9': { pumpkin_seeds: 11, wheat_seeds: 3 },
    '4,1,9': { pumpkin_seeds: 7, wheat_seeds: 7 },
    '8,1,9': { wheat_seeds: 6, potato: 3, pumpkin_seeds: 9, carrot: 3 },
    '9,1,9': { melon_seeds: 8, wheat_seeds: 7 },
    '9,2,9': { wheat_seeds: 9, pumpkin_seeds: 4 },
    '2,25,8': { wheat_seeds: 11, apple: 4 },
    '2,25,9': { pumpkin_seeds: 4, wheat_seeds: 10 },
    '2,26,9': { pumpkin_seeds: 8, potato: 2 },
  });

  // 三处刷怪笼。
  const spawners = nbt.blocks.filter(b => blockOf(b) === 'minecraft:spawner');
  assert.equal(spawners.length, 3, 'Three spawners');
  const spawnerOf = p => spawners.find(s => s.pos.join(',') === p);
  for (const p of ['4,10,4', '10,25,3', '3,31,6']) assert.ok(spawnerOf(p), 'Missing spawner at ' + p);
  for (const s of spawners) {
    assert.equal(s.nbt.MaxNearbyEntities, 6);
    assert.equal(s.nbt.RequiredPlayerRange, 16);
    assert.equal(s.nbt.SpawnCount, 4);
    assert.equal(s.nbt.MaxSpawnDelay, 800);
    assert.equal(s.nbt.MinSpawnDelay, 200);
    assert.equal(s.nbt.SpawnRange, 4);
    assert.equal(s.nbt.Delay, 0);
    assert.equal(s.nbt.id, 'minecraft:mob_spawner');
  }
  assert.equal(spawnerOf('4,10,4').nbt.SpawnData.entity.id, NS + ':restless_spirit');
  assert.equal(spawnerOf('4,10,4').nbt.SpawnPotentials.length, 0);
  assert.equal(spawnerOf('10,25,3').nbt.SpawnData.entity.id, 'minecraft:spider');
  assert.equal(spawnerOf('10,25,3').nbt.SpawnPotentials.length, 1);
  assert.equal(spawnerOf('10,25,3').nbt.SpawnPotentials[0].weight, 1);
  assert.equal(spawnerOf('10,25,3').nbt.SpawnPotentials[0].data.entity.id, 'minecraft:spider');
  assert.equal(spawnerOf('3,31,6').nbt.SpawnData.entity.id, NS + ':restless_spirit');
  assert.equal(spawnerOf('3,31,6').nbt.SpawnPotentials.length, 1);
  assert.equal(spawnerOf('3,31,6').nbt.SpawnPotentials[0].weight, 1);
  assert.equal(spawnerOf('3,31,6').nbt.SpawnPotentials[0].data.entity.id, 'minecraft:vex');

  return {
    size: nbt.size, blocks: nbt.blocks.length, paletteSize: nbt.palette.length,
    entities: Object.entries(byId).map(([id, n]) => ({ id, n })),
    doorKnight: { blockPos: door.blockPos, health: door.extra.Health, persistenceRequired: door.extra.PersistenceRequired },
    decaying: decaying.map(d => ({ blockPos: d.blockPos, health: d.extra.Health })),
    spider: { blockPos: spider.blockPos, health: spider.extra.Health, persistenceRequired: spider.extra.PersistenceRequired },
    chests: chests.map(c => ({ pos: c.pos, lootTable: c.nbt.LootTable })),
    contents, prefilledBarrels: filled.length, emptyBarrels: emptyBarrels.length,
    spawners: spawners.map(s => ({ pos: s.pos, current: s.nbt.SpawnData.entity.id, potentials: s.nbt.SpawnPotentials.map(p => p.data.entity.id) })),
  };
}

function checkLootTables(jar) {
  const basic = JSON.parse(jar.read('data/minecraft/loot_tables/chests/basic_chest.json'));
  const level1 = JSON.parse(jar.read('data/minecraft/loot_tables/chests/chest_level_1.json'));
  const readPool = t => {
    assert.equal(t.type, 'minecraft:chest');
    assert.equal(t.pools.length, 1);
    const [{ rolls, bonus_rolls, entries }] = t.pools;
    assert.equal(new Set(entries.map(e => e.name)).size, entries.length);
    assert.ok(entries.every(e => e.type === 'minecraft:item' && !e.conditions && !e.quality));
    const weights = Object.fromEntries(entries.map(e => [e.name, e.weight ?? 1]));
    return { rolls, bonus_rolls, entries, weights, total: Object.values(weights).reduce((a, b) => a + b, 0) };
  };
  const b = readPool(basic);
  const l1 = readPool(level1);
  assert.equal(b.entries.length, 25);
  assert.equal(l1.entries.length, 25);
  assert.deepEqual(b.rolls, { min: 3, max: 6 });
  assert.deepEqual(b.bonus_rolls, { min: 0, max: 3 });
  assert.deepEqual(l1.rolls, { min: 4, max: 8 });
  assert.deepEqual(l1.bonus_rolls, { min: 1, max: 3 });
  assert.equal(b.total, 608, 'basic_chest total weight');
  assert.equal(l1.total, 640, 'chest_level_1 total weight');
  // 高风险 / 成长材料条目必须在场（结论依赖真实权重）。
  assert.equal(b.weights[NS + ':pieceofdarkmetal'], 7);
  assert.equal(b.weights[NS + ':dark_upgrade'], 1);
  assert.equal(b.weights['minecraft:iron_ingot'], 40);
  assert.equal(b.weights['minecraft:gold_ingot'], 25);
  assert.equal(b.weights['minecraft:name_tag'], 1);
  assert.equal(l1.weights[NS + ':pieceofdarkmetal'], 20);
  assert.equal(l1.weights[NS + ':monster_skin'], 7);
  assert.equal(l1.weights[NS + ':dark_upgrade'], 5);
  assert.equal(l1.weights[NS + ':shattered_skull'], 10);
  assert.equal(l1.weights[NS + ':seedof_chaos'], 5);
  assert.equal(l1.weights['minecraft:diamond'], 4);
  assert.equal(l1.weights['minecraft:golden_apple'], 3);
  const ironSword = l1.entries.find(e => e.name === 'minecraft:iron_sword');
  for (const id of ['iron_sword', 'iron_pickaxe', 'iron_axe']) {
    const gear = l1.entries.find(e => e.name === 'minecraft:' + id);
    assert.equal(gear.weight, 10);
    assert.deepEqual(gear.functions[1], { function: 'enchant_with_levels', treasure: true, levels: { min: 10, max: 20 } });
  }

  const doorNd = JSON.parse(jar.read(`data/${NS}/loot_tables/entities/door_knight_not_despawn.json`));
  const doorReg = JSON.parse(jar.read(`data/${NS}/loot_tables/entities/door_knight.json`));
  const spirit = JSON.parse(jar.read(`data/${NS}/loot_tables/entities/restless_spirit.json`));
  assert.equal(doorNd.random_sequence, NS + ':entities/door_knight_not_despawn');
  assert.equal(doorReg.random_sequence, NS + ':entities/door_knight');
  assert.equal(spirit.random_sequence, NS + ':entities/restless_spirit');
  for (const [table, dark] of [[doorNd, 25], [doorReg, 20]]) {
    assert.deepEqual(table.pools.map(p => p.rolls), [1, 1]);
    const [flesh, choice] = table.pools;
    assert.equal(flesh.entries.length, 1);
    assert.equal(flesh.entries[0].name, 'minecraft:rotten_flesh');
    assert.deepEqual(flesh.entries[0].functions, [{ function: 'set_count', count: { min: 1, max: 2 } }]);
    assert.equal(choice.entries.length, 6);
    assert.deepEqual(Object.fromEntries(choice.entries.map(e => [e.name, e.weight])), {
      'minecraft:iron_ingot': 100, 'minecraft:bucket': 40, 'minecraft:carrot': 60,
      [NS + ':mesh_door']: 11, [NS + ':trident_hayfork']: 15, [NS + ':pieceofdarkmetal']: dark,
    });
  }
  const doorPool = t => t.pools.flatMap(p => p.entries.map(e => ({ name: e.name, weight: e.weight, functions: e.functions ?? [] })));
  assert.deepEqual(doorPool(doorNd).map(e => e.name).sort(), ['born_in_chaos_v1:mesh_door', 'born_in_chaos_v1:pieceofdarkmetal', 'born_in_chaos_v1:trident_hayfork', 'minecraft:bucket', 'minecraft:carrot', 'minecraft:iron_ingot', 'minecraft:rotten_flesh']);
  const dmNd = doorPool(doorNd).find(e => e.name === NS + ':pieceofdarkmetal');
  assert.equal(dmNd.weight, 25);
  assert.deepEqual(dmNd.functions, [{ function: 'set_count', count: { min: 2, max: 3 } }], 'not_despawn has no looting on dark metal');
  const dmReg = doorPool(doorReg).find(e => e.name === NS + ':pieceofdarkmetal');
  assert.equal(dmReg.weight, 20);
  assert.deepEqual(dmReg.functions, [
    { function: 'set_count', count: { min: 1, max: 3 } },
    { function: 'minecraft:looting_enchant', count: { min: 0, max: 1 }, limit: 7 },
  ]);
  const spiritEntries = spirit.pools.flatMap(p => p.entries.map(e => ({ name: e.name, weight: e.weight })));
  assert.deepEqual(spirit.pools.map(p => p.rolls), [{ min: 1, max: 2 }]);
  assert.deepEqual(spiritEntries, [
    { name: 'minecraft:chain', weight: 25 },
    { name: NS + ':ethereal_spirit', weight: 100 },
  ]);

  return {
    basic_chest: { rolls: b.rolls, bonus_rolls: b.bonus_rolls, entries: b.entries.length, totalWeight: b.total, weights: b.weights },
    chest_level_1: { rolls: l1.rolls, bonus_rolls: l1.bonus_rolls, entries: l1.entries.length, totalWeight: l1.total, weights: l1.weights, ironSword: ironSword.functions[1] },
    doorKnightNotDespawn: { choiceWeight: 251, pools: doorNd.pools },
    doorKnight: { choiceWeight: 246, pools: doorReg.pools },
    restlessSpirit: { rolls: spirit.pools[0].rolls, entries: spiritEntries },
  };
}

function checkDoorKnight(api) {
  // 属性：移动 0.21、生命 30、护甲 7、攻击 6、追踪 27、击退抗性 0.3、攻击击退 0.5。
  for (const cls of [DOOR_ND, DOOR]) {
    ordered(api.code(cls, 'createAttributes'), 'f_22279_:', 'double 0.21d', 'f_22276_:', 'double 30.0d',
      'f_22284_:', 'double 7.0d', 'f_22281_:', 'double 6.0d', 'f_22277_:', 'double 27.0d',
      'f_22278_:', 'double 0.3d', 'f_22282_:', 'double 0.5d');
    ordered(api.code(cls, 'm_6336_'), 'MobType.f_21641_:', 'areturn');
    // 受击先走门骑士受击过程，再对溺水来源返回 false。
    ordered(api.code(cls, 'm_6469_'), /16: aload_0$/, 'aload_1', 'DamageSource.m_7639_:',
      'ZombieswithDoorKoghdaSushchnostRanienaProcedure.execute:',
      'DamageTypes.f_268722_:', 'DamageSource.m_276093_:', /ifeq\s+36$/, 'iconst_0', 'ireturn', 'Monster.m_6469_:');
    // 死亡掉落先走父类，再额外掉一块腐肉。
    ordered(api.code(cls, 'm_7472_'), 'Monster.m_7472_:', 'Items.f_42583_:', 'm_19983_:');
    // 逐刻没有日照自燃（只刷新碰撞箱）。
    ordered(api.code(cls, 'm_6075_'), 'Monster.m_6075_:', 'm_6210_:');
    api.in(cls, 'm_6075_', 'Procedure.execute:', 0);
    // 行为：拆门目标（new + 构造调用各出现一次）。
    api.in(cls, 'm_8099_', 'BreakDoorGoal."<init>"', 1);
    // 死亡时刻：门骑士用 30 刻，腐烂僵尸用 20 刻，区分两者。
    ordered(api.code(cls, 'm_6153_'), 'f_20919_:', 'iconst_1', 'iadd', /bipush\s+30$/,
      'RemovalReason.KILLED:', 'm_142687_:', 'm_21226_:', 'DoorKnightDeathTimeIsReachedProcedure.execute:');
  }
  // 常驻变体：拒绝远离消失；普通变体：无该覆盖但有自然生成谓词。
  ordered(api.code(DOOR_ND, 'm_6785_'), 'iconst_0', 'ireturn');
  api.definesNone(DOOR, /^m_6785_$/);
  api.definesNone(DOOR_ND, /^lambda\$init\$0$/);
  api.in(DOOR, 'lambda$init$1', 'ZombieswithDoorNaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure.execute:', 1);
  return {
    notDespawn: { maxHealth: 30, armor: 7, attackDamage: 6, mobType: 'UNDEAD', removeWhenFarAway: false,
      customDeathLoot: 'rotten_flesh', sunBurn: false, deathTriggerTick: 30, breakDoor: true },
    regular: { sameAttributes: true, naturalSpawnPredicate: true, noRemoveOverride: true, looting: true },
  };
}

function checkDecaying(api) {
  // 常驻变体生命 30，普通变体生命 25；其余属性一致（移动 0.2、护甲 0.5、攻击 4、追踪 35、攻击击退 0.1）。
  for (const [cls, maxHealth] of [[DECAY_ND, '30.0d'], [DECAY, '25.0d']]) {
    ordered(api.code(cls, 'createAttributes'), 'f_22279_:', 'double 0.2d', 'f_22276_:', 'double ' + maxHealth,
      'f_22284_:', 'double 0.5d', 'f_22281_:', 'double 4.0d', 'f_22277_:', 'double 35.0d', 'f_22282_:', 'double 0.1d');
    ordered(api.code(cls, 'm_6336_'), 'MobType.f_21641_:', 'areturn');
    // 受击无过程，只对溺水来源返回 false。
    ordered(api.code(cls, 'm_6469_'), 'DamageTypes.f_268722_:', 'DamageSource.m_276093_:', /ifeq\s+12$/,
      'iconst_0', 'ireturn', 'Monster.m_6469_:');
    api.in(cls, 'm_6469_', 'Procedure.execute:', 0);
    // 逐刻：先父类，再腐烂僵尸逐刻过程（含转化、日照自燃、蝇蛆侵染）。
    assert.ok(!api.code(cls, 'm_6075_').some(line => /:\s+(if\w+|goto)\b/.test(line)), 'No living-only tick gate');
    ordered(api.code(cls, 'm_6075_'), 'Monster.m_6075_:', 'DecayingZombiePriObnovlieniiTaktaSushchnostiProcedure.execute:', 'm_6210_:');
    // 死亡时刻 20 刻，无额外死亡过程。
    ordered(api.code(cls, 'm_6153_'), 'f_20919_:', 'iconst_1', 'iadd', /bipush\s+20$/,
      'RemovalReason.KILLED:', 'm_142687_:', 'm_21226_:');
    api.in(cls, 'm_6153_', 'Procedure.execute:', 0);
    // 无自定义死亡掉落覆盖。
    api.definesNone(cls, /^m_7472_$/);
  }
  ordered(api.code(DECAY_ND, 'm_6785_'), 'iconst_0', 'ireturn');
  api.definesNone(DECAY, /^m_6785_$/);
  api.definesNone(DECAY_ND, /^lambda\$init\$0$/);
  api.in(DECAY, 'lambda$init$1', 'DecayingZombieNaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure.execute:', 1);
  return {
    notDespawn: { maxHealth: 30, armor: 0.5, attackDamage: 4, mobType: 'UNDEAD', removeWhenFarAway: false,
      noCustomDeathLoot: true, sunBurn: true, transformAtHealth: 5, deathTriggerTick: 20 },
    regular: { maxHealth: 25, naturalSpawnPredicate: true, noRemoveOverride: true },
  };
}

function checkSpirit(api) {
  ordered(api.code(SPIRIT, 'createAttributes'), 'f_22279_:', 'double 0.3d', 'f_22276_:', 'double 24.0d',
    'f_22284_:', 'dconst_0', 'f_22281_:', 'double 2.0d', 'f_22277_:', 'double 34.0d',
    'f_22278_:', 'dconst_1', 'f_22282_:', 'double 0.1d', 'f_22280_:', 'double 0.3d');
  ordered(api.code(SPIRIT, 'm_6336_'), 'MobType.f_21640_:', 'areturn');
  // 飞行导航 + 每刻强制无重力。
  api.in(SPIRIT, 'm_6037_', 'FlyingPathNavigation."<init>"', 1);
  ordered(api.code(SPIRIT, 'm_8107_'), 'Monster.m_8107_:', 'm_20242_:');
  api.in(SPIRIT, 'm_20242_', 'Monster.m_20242_:', 1);
  // 受击免疫：药水、区域云、坠落、溺水、凋零、凋零头颅。
  ordered(api.code(SPIRIT, 'm_6469_'),
    'DamageSource.m_7640_:', 'ThrownPotion', /ifne\s+20$/, 'AreaEffectCloud', /ifeq\s+22$/, 'iconst_0', 'ireturn',
    'DamageTypes.f_268671_:', 'DamageSource.m_276093_:', /ifeq\s+34$/, 'iconst_0', 'ireturn',
    'DamageTypes.f_268722_:', 'DamageSource.m_276093_:', /ifeq\s+46$/, 'iconst_0', 'ireturn',
    'DamageTypes.f_268493_:', 'DamageSource.m_276093_:', /ifeq\s+58$/, 'iconst_0', 'ireturn',
    'DamageTypes.f_268641_:', 'DamageSource.m_276093_:', /ifeq\s+70$/, 'iconst_0', 'ireturn',
    'Monster.m_6469_:');
  // 逐刻：SpiritGonProcedure（白昼消失），而非日照自燃。
  ordered(api.code(SPIRIT, 'm_6075_'), 'Monster.m_6075_:', 'SpiritGonProcedure.execute:', 'm_6210_:');
  api.in(SPIRIT, 'm_6075_', 'RestlessSpiritPriObnovlieniiTaktaSushchnostiProcedure.execute:', 0);
  // 无持久化覆盖、无自定义死亡掉落；死亡时刻为标准 20 刻且无额外过程。
  api.definesNone(SPIRIT, /^(m_6785_|m_7472_)$/);
  ordered(api.code(SPIRIT, 'm_6153_'), 'f_20919_:', 'iconst_1', 'iadd', /bipush\s+20$/,
    'RemovalReason.KILLED:', 'm_142687_:', 'm_21226_:');
  api.in(SPIRIT, 'm_6153_', 'Procedure.execute:', 0);
  api.in(SPIRIT, 'lambda$init$0', 'RestlessSpiritNaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure.execute:', 1);
  return {
    maxHealth: 24, armor: 0, attackDamage: 2, mobType: 'UNDEFINED', flying: true, noGravity: true,
    immune: ['thrown_potion', 'area_effect_cloud', 'fall', 'drown', 'wither', 'wither_skull'],
    disappearUnderSun: true, sunBurn: false, noPersistenceOverride: true, noCustomDeathLoot: true,
    naturalSpawnPredicate: true,
  };
}

// 计数表示原件中的调用点。每次攻击或死亡实际走过哪些分支、成功加入几只都要另测。
function checkSwarm(api) {
  const sites = (hook, proc, targets) => {
    ordered(api.code(SWARMER, hook), proc.slice(PROC.length) + '.execute:');
    const lines = api.code(proc, 'execute');
    const types = lines.flatMap(line => line.match(/ModEntities\.(\w+):/)?.slice(1) ?? []);
    assert.deepEqual(types, targets);
    assert.equal(lines.filter(l => l.includes('EntityType.m_262496_:')).length, targets.length);
    return types;
  };
  return {
    hurt: sites('m_6469_', SWARM_HURT, Array(4).fill('CORPSE_FLY')),
    death: sites('m_6153_', SWARM_DEATH, ['CORPSE_FLY', 'CORPSE_FLY', 'CORPSE_FLY',
      'MAGGOT', 'MAGGOT', 'MAGGOT', 'CORPSE_FLY', 'CORPSE_FLY', 'BLOODY_GADFLY']),
  };
}

function checkProcedures(api) {
  ordered(api.code(DOOR_DEATH, 'execute'), 'MAGGOTS_APPEARANCE:', 'm_46207_:', /if_icmpne\s+531$/,
    'Math.random:', 'double 0.2d', 'dcmpg', /ifge\s+531$/, 'MAGGOT:', 'MOB_SUMMONED:', 'EntityType.m_262496_:',
    /ifnull\s+151$/, 'MAGGOT:', 'MOB_SUMMONED:', 'EntityType.m_262496_:', /ifnull\s+273$/);
  api.in(DOOR_DEATH, 'execute', 'EntityType.m_262496_:', 2);

  // 参数 7 为骑士自身，8 为 DamageSource.getEntity()。效果等级从 1 起算。
  ordered(api.code(DOOR_HURT, 'execute'),
    /11: aload\s+7$/, 'DoorKnightEntity', /ifne\s+27$/, /aload\s+7$/, 'DoorKnightNotDespawnEntity', /ifeq\s+616$/,
    /27: aload\s+8$/, 'entity/player/Player', /ifne\s+51$/, /aload\s+8$/, 'entity/Mob', /ifne\s+51$/,
    /aload\s+8$/, 'entity/monster/Monster', /ifeq\s+616$/, /aload\s+7$/, 'm_6060_:', /ifne\s+616$/,
    'm_21223_:', 'float 5.0f', 'fcmpl', /iflt\s+616$/, 'm_5830_:', /ifne\s+616$/, 'dconst_1', 'dsub',
    'Blocks.f_50450_:', /if_acmpeq\s+616$/, 'BLOCK_BREAK:', 'm_21023_:', /ifne\s+274$/,
    'f_19606_:', 'm_21023_:', /ifne\s+274$/, /188: aload\s+7$/, 'm_5776_:', /ifne\s+227$/,
    'f_19606_:', /bipush\s+20$/, 'iconst_3', 'm_7292_:', /227: aload\s+7$/, 'm_5776_:', /ifne\s+274$/,
    'f_19597_:', /bipush\s+10$/, 'iconst_2', 'm_7292_:', 'String bloc', 'Scoreboard.m_83471_:', 'iconst_1', 'Score.m_83402_:');
  ordered(api.code(DOOR_ATTACK, 'onEntityAttacked'), 'LivingAttackEvent.getEntity:', 'execute:');
  ordered(api.code(DOOR_ATTACK, 'execute'), 'DoorKnightEntity', 'DoorKnightNotDespawnEntity', 'f_19606_:',
    'm_21023_:', /ifeq\s+325$/, 'BLOCK_BREAK:', 'm_21023_:', /ifne\s+325$/, 'm_6060_:', /ifne\s+325$/,
    'String bloc', 'iconst_1', /if_icmpne\s+325$/, 'Scoreboard.m_83471_:', 'iconst_0', 'Score.m_83402_:',
    'String block', 'DoorKnightNotDespawnEntity.setAnimation:');

  // 两个独立的转化分支。低血判定没有 HP > 0 前提。spawn 返回 null 仍能走到 discard。
  const tick = api.code(DECAY_TICK, 'execute');
  assert.deepEqual(tick.filter(x => /:\s+return$/.test(x)).map(x => parseInt(x, 10)), [5, 952]);
  assert.ok(!tick.some(x => /m_(6084|21224|213877)_:/.test(x)), 'Unexpected alive/dead/removed gate');
  ordered(tick, 'm_21223_:', 'float 5.0f', 'fcmpg', /ifgt\s+502$/, 'DECREPIT_SKELETON:', 'MOB_SUMMONED:',
    'EntityType.m_262496_:', /ifnull\s+218$/, /218: aload\s+7$/, 'm_5776_:', /ifne\s+234$/,
    /229: aload\s+7$/, 'Entity.m_146870_:', 'iconst_0', /237: iload\s+9$/, 'iconst_2', /if_icmpge\s+302$/,
    'Items.f_42583_:', 'ServerLevel.m_7967_:', 'pop', /iinc\s+9, 1$/, /goto\s+237$/,
    /502: aload_0$/, 'dconst_1', 'dadd', 'm_46861_:', /ifeq\s+613$/, 'm_46461_:', /ifeq\s+600$/,
    'm_6533_:', /ifne\s+600$/, 'm_6534_:', /ifne\s+600$/, 'm_20071_:', /ifne\s+600$/, 'm_6060_:',
    /ifne\s+600$/, 'm_5776_:', /ifne\s+600$/, 'iconst_5', 'm_20254_:', 'm_20071_:', /ifeq\s+613$/, 'm_20095_:',
    'INFESTATIONOF_FLIES:', 'm_21023_:', /ifeq\s+952$/, 'm_21124_:', 'm_19557_:', /bipush\s+20$/, /if_icmpgt\s+952$/,
    'SWARMER:', 'MOB_SUMMONED:', 'EntityType.m_262496_:', /ifnull\s+787$/, /787: aload\s+7$/,
    'm_5776_:', /ifne\s+803$/, /798: aload\s+7$/, 'Entity.m_146870_:');
  api.in(DECAY_TICK, 'execute', 'EntityType.m_262496_:', 2);

  // 全局事件补足实体类自身看不到的攻击和侵染入口。
  for (const proc of [DECAY_ATTACK, FLY, SPIRIT_ATTACK]) {
    ordered(api.code(proc, 'onEntityAttacked'), 'LivingAttackEvent.getEntity:', 'getSource:', 'm_7639_:', 'execute:');
  }
  ordered(api.code(DECAY_ATTACK, 'execute'), 'aload_2', 'DecayingZombieEntity', /ifne\s+30$/, 'aload_2',
    'DecayingZombieNotDespawnEntity', /ifne\s+30$/, 'aload_2', 'SwarmerEntity', /ifeq\s+165$/, 'aload_1',
    'player/Player', 'monster/Monster', 'entity/Mob', 'm_21254_:', /ifne\s+165$/, 'f_19612_:', /bipush\s+100$/,
    'iconst_0', 'm_7292_:', 'ROTTEN_SMELL:', /sipush\s+600$/, 'iconst_0', 'm_7292_:');
  ordered(api.code(INFEST, 'onRightClickEntity'), 'getTarget:', 'getEntity:', 'execute:');
  ordered(api.code(INFEST, 'execute'), /aload\s+9$/, 'm_21205_:', 'CORPSE_MAGGOT:', /if_acmpne\s+312$/,
    'INFESTATIONOF_FLIES:', 'm_21023_:', /ifne\s+312$/, 'DecayingZombieEntity', 'DecayingZombieNotDespawnEntity',
    /ifeq\s+312$/, /aload\s+9$/, 'm_6144_:', /ifeq\s+312$/, 'm_21205_:', 'iconst_1', 'ItemStack.m_41774_:',
    'INFESTATIONOF_FLIES:', /sipush\s+400$/, 'm_7292_:');
  ordered(api.code(FLY, 'execute'), /11: aload\s+9$/, 'CorpseFlyEntity', /ifeq\s+248$/, /aload\s+8$/,
    'DecayingZombieEntity', 'DecayingZombieNotDespawnEntity', /ifeq\s+248$/, 'INFESTATIONOF_FLIES:',
    /sipush\s+400$/, 'm_7292_:', /201: aload\s+9$/, 'Entity.m_146870_:');
  ordered(api.code(SPIRIT_ATTACK, 'execute'), 'aload_2', 'RestlessSpiritEntity', /ifeq\s+79$/,
    'aload_1', 'f_19597_:', /bipush\s+60$/, 'iconst_1', 'm_7292_:');

  // 不安之魂实际逐刻（SpiritGonProcedure）：白昼、露天、晴天才丢弃本体，不点燃。
  ordered(api.code(SPIRIT_GON, 'execute'), 'DISAPPEARANCEOFSPIRITSUNDERTHESUN:', 'm_46207_:', /if_icmpne\s+165$/,
    'm_46861_:', /ifeq\s+165$/, 'm_46461_:', /ifeq\s+165$/, 'm_6533_:', /ifne\s+165$/, 'm_6534_:', /ifne\s+165$/,
    'm_5776_:', /ifne\s+165$/, 'm_146870_:');
  api.in(SPIRIT_GON, 'execute', 'm_20254_:', 0);

  // 自然生成谓词的维度与群系分支。
  ordered(api.code(SPIRIT_NATURAL, 'execute'), 'RESTLESSSPIRITSPAWN:', 'm_46207_:',
    'm_46861_:', /ifeq\s+56$/, 'm_46803_:', 'iconst_4', /if_icmple\s+90$/, 'm_46861_:', /ifne\s+310$/,
    'm_46803_:', /ifgt\s+310$/, 'String deep_dark', /ifne\s+310$/, 'String mushroom_fields', /ifne\s+310$/,
    'Level.m_46472_:', 'Level.f_46428_:', /if_acmpne\s+278$/, 'String minecraft:is_overworld', /ifne\s+308$/,
    'String terralith:all_terralith_biomes', /ifne\s+308$/, 'String soul_sand_valley', /ifeq\s+310$/);
  ordered(api.code(DECAY_NATURAL, 'execute'), 'DECAYINGZOMBIESPAWN:', 'm_46207_:', 'String deep_dark',
    'String mushroom_fields', 'String minecraft:is_overworld', 'String terralith:all_terralith_biomes',
    'String alexscaves:toxic_caves', 'String plains');
  ordered(api.code(DOOR_NATURAL, 'execute'), 'DOORKNIGHTSPAWN:', 'm_46207_:', 'String deep_dark',
    'String mushroom_fields', 'String minecraft:is_overworld', 'String terralith:all_terralith_biomes', 'String plains');
  return {
    doorKnightDeath: { gamerule: 'MAGGOTS_APPEARANCE', singleRoll: 0.2, maggotAttempts: 2, spawnType: 'MOB_SUMMONED' },
    doorKnightHurt: { recipient: 'hurt knight', requiresNoEffects: ['BLOCK_BREAK', 'DAMAGE_RESISTANCE'], threshold: 'health >= 5', notOnFire: true, notInWall: true,
      notOnMagma: true, resistanceTicks: 20, resistanceAmplifier: 3, slownessTicks: 10, slownessAmplifier: 2,
      scoreboard: 'bloc' },
    decayingTick: { transformThreshold: 5, transformInto: 'decrepit_skeleton', rottenFleshAttempts: 2,
      noPositiveHealthGate: true, independentBranches: true, infestationMaxRemainingTicks: 20,
      sunBurn: true, infestationInto: 'swarmer', spawnType: 'MOB_SUMMONED' },
    attackEffects: { decayingAndSwarmer: { hungerTicks: 100, rottenSmellTicks: 600 }, spiritSlownessII: 60 },
    infestation: { sources: ['corpse_maggot', 'corpse_fly'], ticks: 400 },
    swarmSpawnSites: checkSwarm(api),
    spiritTick: { gamerule: 'DISAPPEARANCEOFSPIRITSUNDERTHESUN', disappear: true, burn: false },
    naturalSpawn: {
      restlessSpirit: { gamerule: 'RESTLESSSPIRITSPAWN', fallback: 'soul_sand_valley' },
      decayingZombie: { gamerule: 'DECAYINGZOMBIESPAWN', fallback: 'plains' },
      doorKnight: { gamerule: 'DOORKNIGHTSPAWN', fallback: 'plains' },
    },
  };
}

function checkForge(srg) {
  // isDay 在固定时间维度返回 false。
  ordered(srg.code(LEVEL, 'm_46461_'), 'DimensionType.m_63967_:', /ifne\s+22$/, 'f_46425_:',
    'iconst_4', /if_icmpge\s+22$/, 'iconst_1', 'iconst_0');
  // 战利品池额外抽取 = 基础 + floor(bonus * luck)。
  ordered(srg.code(LOOT, 'm_79053_'), 'NumberProvider.m_142683_:', 'NumberProvider.m_142688_:',
    'LootContext.m_78945_:', 'fmul', 'Mth.m_14143_:', 'iadd');
  return { fixedTimePreventsDay: true, bonusRolls: 'floor(bonus * luck)' };
}

function checkPocket(jar, typeId = 'dimdoors:pocket') {
  const dimension = JSON.parse(jar.read('data/dimdoors/dimension/dungeon_pockets.json'));
  assert.equal(dimension.type, typeId);
  assert.deepEqual(dimension.generator.biome_source, { seed: 0, type: 'minecraft:fixed', biome: 'dimdoors:dangerous_black_void' });
  const [ns, name] = typeId.split(':');
  const type = JSON.parse(jar.read('data/' + ns + '/dimension_type/' + name + '.json'));
  assert.equal(type.fixed_time, 6000);
  assert.equal(type.has_skylight, true);
  assert.equal(type.natural, false);
  assert.equal(type.monster_spawn_block_light_limit, 0);
  return { type: dimension.type, biome: 'dimdoors:dangerous_black_void', fixedTime: type.fixed_time, skylight: type.has_skylight, natural: type.natural };
}

function bridgeSources() {
  const root = path.join(__dirname, '..', 'bridge', 'src', 'main');
  const java = name => fs.readFileSync(path.join(root, 'java', 'dev', 'expedition', 'bridge', name + '.java'), 'utf8')
    .replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g, '').replace(/\s+/g, '');
  return {
    pilot: java('domain/BicPilot'),
    layout: java('content/wda/LookoutLayout'),
    probe: java('content/wda/LookoutProbe'),
    route: java('content/wda/LookoutRoute'),
    placement: java('content/wda/IslandPlacementRegion'),
    job: java('content/wda/WdaBuildJob'),
    sites: java('content/wda/TowerCageSite'),
    cages: java('content/wda/TowerCages'),
    predicate: java('content/wda/CagePredicate'),
    spiritMixin: java('mixin/TowerSpiritCageMixin'),
    encounter: java('domain/BossEncounter'),
    population: java('domain/PocketPopulation'),
    guard: java('portal/InstanceSpawnGuard'),
  };
}

function checkBridge(src) {
  assert.ok(src.pilot.includes('LOOKOUT("bic_lookout_iv",4,"observation_tower_plains","lookout_tower")'));
  for (const [pos, id] of [['6,1,8', NS + ':door_knight_not_despawn'], ['6,25,2', NS + ':decaying_zombie_not_despawn'],
    ['4,25,9', NS + ':decaying_zombie_not_despawn'], ['9,29,10', 'minecraft:spider']]) {
    assert.ok(src.layout.includes('newSpawn(block(' + pos + '),"' + id + '")'));
  }
  assert.ok(src.layout.includes('root.requireFrame(root.origin(),root.rotation(),13,48,13)'));
  assert.ok(src.probe.includes('state.is(Blocks.SPRUCE_SLAB)'));
  assert.ok(src.probe.includes('state.is(Blocks.CHEST)||state.is(Blocks.BARREL)'));
  assert.ok(src.probe.includes('state.is(Blocks.SPAWNER)'));
  assert.ok(src.route.includes('slab(next)'));
  assert.ok(src.layout.includes('actual.size()==expected.size()&&expected.equals(newHashSet<>(actual))'));
  assert.ok(src.placement.includes('if(!target.addFreshEntity(entity))returnfalse;if(afterAdded!=null)afterAdded.accept(entity);'));
  assert.ok(src.job.includes('!bic.matchesEntities(bicInhabitants)'));
  assert.ok(src.job.includes('TowerCages.bind(world,portal,bic)'));
  // 仅绑定原笼，保留原谓词的亮度条件。上笼的恼鬼候选不继承幽灵适配。
  assert.ok(src.sites.includes('LOWER(BicPilot.LOOKOUT,4,10,4,"restless_spirit",null)'));
  assert.ok(src.sites.includes('UPPER(BicPilot.LOOKOUT,3,31,6,"restless_spirit","minecraft:vex")'));
  for (const gate of ['!marker.hasUUID(TowerCageLedger.TOKEN)', '!site.entity.equals(key.toString())',
    'portal.phase()!=PortalRecord.Phase.READY', '!site.matches(portal.selection())',
    '!GoldPortalService.nativeIdentityMatches(level.getServer(),portal)',
    '!inside(bounds,source)||!inside(bounds,pos)||!site.original(cage.saveWithId(),false)']) {
    assert.ok(src.cages.includes(gate), gate);
  }
  assert.ok(src.spiritMixin.includes('Level;m_46472_()'));
  assert.ok(src.spiritMixin.includes('if(CagePredicate.adapt(world,"born_in_chaos_v1:restless_spirit",x,y,z))cir.setReturnValue(true);'));
  assert.ok(src.predicate.includes('if(call==null||call.used||call.level!=level||!call.entity.equals(entity)||x!=call.x||y!=call.y||z!=call.z)returnfalse;'));
  assert.ok(src.predicate.includes('call.full=call.limit.getAsBoolean();call.adapted=!call.full;'));
  // 只说明这条配额路径的范围，其他 Forge 事件仍能改判。
  assert.ok(src.encounter.includes('BicPilot.DARK_TOWER.id.equals(portal.selection().content().id())'));
  assert.ok(src.population.includes('returnmanagedChild(id)||tower&&BABY.equals(id.toString());'));
  assert.ok(src.population.includes('returnCHILDREN.contains(id.toString());'));
  assert.ok(src.population.includes('Set.of(IMP,"born_in_chaos_v1:maggot")'));
  assert.ok(src.guard.includes('!PocketPopulation.managedChild(id,true))return;'));
  assert.ok(src.guard.includes('!PocketPopulation.managedChild(id,BossEncounter.tower(portal)))return;'));
  assert.ok(src.guard.includes('!roster.filtersPocket(tier,door,content))return;'));
  assert.ok(src.guard.includes('PocketPopulation.limit(PocketCensus.get(level,portal).count(id),roster.capsFor(door,content),tier,id,true)'));
  return {
    gate: 'bic_lookout_iv', tier: 4, target: 'born_in_chaos_v1:observation_tower_plains',
    template: 'born_in_chaos_v1:lookout_tower', checksFourEntitiesAndSlabRoute: true,
    managedSummonChildren: ['born_in_chaos_v1:bone_imp_minion', 'born_in_chaos_v1:maggot'],
    outsideManagedChildQuota: ['decrepit_skeleton', 'swarmer', 'corpse_fly', 'bloody_gadfly'],
    spiritCages: { adaptedSites: ['LOWER', 'UPPER'], requiresBoundOriginal: true, retainsLightGate: true,
      upperResetCandidate: 'minecraft:vex', liveAdmission: 'pending' },
  };
}

function sources() {
  return {
    file: process.env.MOZU_BIC_JAR,
    srg: process.env.MOZU_FORGE_SRG_JAR || forgeDefault('srg'),
  };
}

function scan(bicFile, srgFile, manifest) {
  const pin = manifest.find(p => p.file.startsWith('born_in_chaos_'));
  assert.ok(pin, 'manifest missing born_in_chaos pin');
  const jar = archive(bicFile);
  assert.equal(jar.sha256, pin.sha256.toLowerCase(), 'BiC JAR fingerprint mismatch');
  const srgJar = archive(srgFile);
  const FORGE_SRG = '957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f';
  checkPin('Forge SRG', srgJar.sha256, FORGE_SRG);

  const ddPin = manifest.find(p => p.file.startsWith('dimdoors-'));
  assert.ok(ddPin, 'manifest missing dimdoors pin');
  const dd = archive(process.env.MOZU_DD_JAR || path.join(path.dirname(bicFile), ddPin.file));
  checkPin('Dimensional Doors', dd.sha256, ddPin.sha256.toLowerCase());
  const tall = path.join(__dirname, '..', 'test-packs', 'tall-exploration');
  const pocket = {
    original: checkPocket(dd),
    tallTestPack: checkPocket({ read: p => fs.readFileSync(path.join(tall, p)) }, 'expedition_bridge:tall_exploration'),
  };
  const structure = checkStructureChain(jar);
  const templateFile = `data/${NS}/structures/lookout_tower.nbt`;
  const template = checkTemplate(readNbt(jar.read(templateFile)));
  const loot = checkLootTables(jar);
  assert.deepEqual(jar.names.filter(name => /^data\/born_in_chaos_v1\/loot_tables\/entities\/decaying_zombie(_not_despawn)?\.json$/.test(name)), []);
  loot.decayingZombieEntityTablesInBic = [];

  const bic = inspect(bicFile, BIC_CLASSES);
  const doorKnight = checkDoorKnight(bic);
  const decaying = checkDecaying(bic);
  const spirit = checkSpirit(bic);
  const procedures = checkProcedures(bic);

  const srg = inspect(srgFile, FORGE_CLASSES);
  const forge = checkForge(srg);

  const bridge = checkBridge(bridgeSources());

  return {
    schema: 2,
    title: 'BiC 1.7.5 瞭望塔（observation_tower/lookout_tower）离线兼容审查',
    date: '2026-12-16',
    scope: 'offline, original resources + NBT + javap + bridge source, no live world',
    sources: [
      { file: ddPin.file, sha256: dd.sha256, role: '地牢口袋默认维度与群系' },
      { file: pin.file, sha256: jar.sha256, role: '锁定审查原件（work/mod-audit/manifest.json 指纹）' },
      { file: 'forge-1.20.1-47.4.10-srg.jar', sha256: srgJar.sha256, role: '昼夜与幸运奖励语义' },
    ],
    fingerprints: {
      template: sha(jar.read(templateFile)),
      basicChest: sha(jar.read('data/minecraft/loot_tables/chests/basic_chest.json')),
      chestLevel1: sha(jar.read('data/minecraft/loot_tables/chests/chest_level_1.json')),
      doorKnightNotDespawnLoot: sha(jar.read(`data/${NS}/loot_tables/entities/door_knight_not_despawn.json`)),
      doorKnightRegularLoot: sha(jar.read(`data/${NS}/loot_tables/entities/door_knight.json`)),
      restlessSpiritLoot: sha(jar.read(`data/${NS}/loot_tables/entities/restless_spirit.json`)),
      classes: Object.fromEntries(BIC_CLASSES.map(n => [n, sha(jar.read(n.replaceAll('.', '/') + '.class'))])),
    },
    structureChain: structure,
    template: { ...template, sha256: sha(jar.read(templateFile)) },
    loot,
    doorKnight,
    decaying,
    spirit,
    procedures,
    forge, pocket,
    bridge,
    bytecodeReference: { srg: SRG },
    risks: [
      { id: 'R1', area: '持久化', text: '蜘蛛未设强制持久化。远离后可能消失，不能据此断定重载必丢。' },
      { id: 'R2', area: '昼夜', text: '两种已查口袋固定时间，isDay 为假。日照自燃和白昼消失分支不触发，其他移除条件仍在。' },
      { id: 'R3', area: '刷怪笼', text: '两个绑定原笼可适配不安之魂的地理检查。亮度、上限、最终入场和上笼重选恼鬼需分别观察。' },
      { id: 'R4', area: '转化', text: '低血分支包含零血，侵染另判。召唤失败仍可能移除原怪，衰朽骷髅与蜂拥者均未纳入该子体配额。' },
      { id: 'R5', area: '资源', text: '较高档箱在相对高度 25，最高的 34 层箱为基础表。两表均含暗升级，核对低级门越级风险。' },
      { id: 'R6', area: '掉落', text: '常驻门骑士暗金属片权重 25/251、数量 2～3，原表未附抢夺函数。普通型 20/246、基础数量 1～3，附抢夺函数。' },
    ],
    pending: [
      '固定门放置、登塔、返回与耗时', '蜘蛛远离、低血与致命伤、侵染重叠及后代入场和上限',
      '原笼与移位对照、亮度、上笼重选、事件改判和最终加入', '五箱及木桶重入重启不刷新与多人一致性',
      '守门骑士受击、破防、动画与死亡蝇蛆召唤', '跨级材料和其他战利品注入核对',
    ],
  };
}

if (require.main === module) {
  const { file, srg } = sources();
  assert.ok(file, 'Set MOZU_BIC_JAR to the pinned local born_in_chaos jar');
  assert.ok(fs.statSync(file).isFile(), 'Missing BiC jar: ' + file);
  assert.ok(fs.statSync(srg).isFile(), 'Missing Forge SRG jar: ' + srg);
  const manifest = JSON.parse(fs.readFileSync(path.join(REPO, 'work', 'mod-audit', 'manifest.json'), 'utf8').replace(/^\uFEFF/, ''));
  const result = scan(file, srg, manifest);
  if (process.argv.length === 3 && process.argv[2] === '--write') {
    fs.writeFileSync(REPORT, JSON.stringify(result, null, 2) + '\n');
    console.log('written:', REPORT);
  } else if (process.argv.length === 2) {
    assert.deepEqual(result, JSON.parse(fs.readFileSync(REPORT, 'utf8')), 'evidence mismatch');
    console.log('evidence matches committed file');
  } else {
    throw Error('Expected no options (check) or --write');
  }
  console.log('lookout review ok | sets:', result.structureChain.sets.length, '| entities:', result.template.entities.reduce((s, e) => s + e.n, 0),
    '| basic_chest entries:', result.loot.basic_chest.entries, '| chest_level_1 entries:', result.loot.chest_level_1.entries,
    '| risks:', result.risks.length);
}

module.exports = { checkPocket, checkStructureChain, checkTemplate, checkLootTables, checkDoorKnight, checkDecaying, checkSpirit, checkProcedures, checkForge, bridgeSources, checkBridge, SRG, BIC_CLASSES, FORGE_CLASSES, scan, sources, REPORT };
