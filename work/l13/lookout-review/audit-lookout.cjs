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
const BIC_CLASSES = [DOOR_ND, DOOR, DECAY_ND, DECAY, SPIRIT,
  DOOR_DEATH, DOOR_HURT, DOOR_ATTACK, DOOR_NATURAL, DECAY_TICK, DECAY_NATURAL, SPIRIT_TICK, SPIRIT_NATURAL, SPIRIT_GON];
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
  'f_19597_': 'MobEffects.MOVEMENT_SLOWDOWN',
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

  for (const { id, extra } of entities) {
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
  assert.ok(emptyBarrels.length > 0, 'Additional empty barrels exist');
  assert.equal(nbt.blocks.filter(b => ['minecraft:brewing_stand', 'minecraft:item_frame'].includes(blockOf(b))).length, 0,
    'No brewing stands or item frames');

  // 八个有货木桶只装种子/苹果/土豆/胡萝卜，无金属或成长材料。
  const allowedItems = new Set(['minecraft:pumpkin_seeds', 'minecraft:wheat_seeds', 'minecraft:melon_seeds',
    'minecraft:apple', 'minecraft:potato', 'minecraft:carrot']);
  for (const b of filled) for (const it of b.nbt.Items) assert.ok(allowedItems.has(it.id), 'Unexpected barrel item ' + it.id);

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
    prefilledBarrels: filled.length, emptyBarrels: emptyBarrels.length,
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
  assert.deepEqual(ironSword.functions[1], { function: 'enchant_with_levels', treasure: true, levels: { min: 10, max: 20 } });

  const doorNd = JSON.parse(jar.read(`data/${NS}/loot_tables/entities/door_knight_not_despawn.json`));
  const doorReg = JSON.parse(jar.read(`data/${NS}/loot_tables/entities/door_knight.json`));
  const spirit = JSON.parse(jar.read(`data/${NS}/loot_tables/entities/restless_spirit.json`));
  assert.equal(doorNd.random_sequence, NS + ':entities/door_knight_not_despawn');
  assert.equal(doorReg.random_sequence, NS + ':entities/door_knight');
  assert.equal(spirit.random_sequence, NS + ':entities/restless_spirit');
  const doorPool = t => t.pools.flatMap(p => p.entries.map(e => ({ name: e.name, weight: e.weight, functions: e.functions ?? [] })));
  assert.deepEqual(doorPool(doorNd).map(e => e.name).sort(), ['born_in_chaos_v1:mesh_door', 'born_in_chaos_v1:pieceofdarkmetal', 'born_in_chaos_v1:trident_hayfork', 'minecraft:bucket', 'minecraft:carrot', 'minecraft:iron_ingot', 'minecraft:rotten_flesh']);
  const dmNd = doorPool(doorNd).find(e => e.name === NS + ':pieceofdarkmetal');
  assert.equal(dmNd.weight, 25);
  assert.deepEqual(dmNd.functions, [{ function: 'set_count', count: { min: 2, max: 3 } }], 'not_despawn has no looting on dark metal');
  const dmReg = doorPool(doorReg).find(e => e.name === NS + ':pieceofdarkmetal');
  assert.equal(dmReg.weight, 20);
  assert.equal(dmReg.functions[0].count.min, 1);
  assert.equal(dmReg.functions.length, 2, 'regular door knight has looting');
  const spiritEntries = spirit.pools.flatMap(p => p.entries.map(e => ({ name: e.name, weight: e.weight })));
  assert.deepEqual(spirit.pools.map(p => p.rolls), [{ min: 1, max: 2 }]);
  assert.deepEqual(spiritEntries, [
    { name: 'minecraft:chain', weight: 25 },
    { name: NS + ':ethereal_spirit', weight: 100 },
  ]);

  return {
    basic_chest: { rolls: b.rolls, bonus_rolls: b.bonus_rolls, entries: b.entries.length, totalWeight: b.total, weights: b.weights },
    chest_level_1: { rolls: l1.rolls, bonus_rolls: l1.bonus_rolls, entries: l1.entries.length, totalWeight: l1.total, weights: l1.weights, ironSword: ironSword.functions[1] },
    doorKnightNotDespawn: { entries: doorPool(doorNd) },
    doorKnight: { pieceofdarkmetal: dmReg },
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
    ordered(api.code(cls, 'm_6469_'), 'ZombieswithDoorKoghdaSushchnostRanienaProcedure.execute:',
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

function checkProcedures(api) {
  // 门骑士死亡：蝇蛆游戏规则 + 单次 20% 判定 + 两处蝇蛆召唤（MOB_SUMMONED）。
  ordered(api.code(DOOR_DEATH, 'execute'), 'MAGGOTS_APPEARANCE:', 'm_46207_:', /if_icmpne\s+531$/,
    'Math.random:', 'double 0.2d', 'dcmpg', /ifge\s+531$/, 'MAGGOT:', 'MOB_SUMMONED:', 'EntityType.m_262496_:');
  api.in(DOOR_DEATH, 'execute', 'EntityType.m_262496_:', 2);

  // 门骑士受击过程：来源、目标、未着火、生命 >= 5、未卡墙、脚下非岩浆，
  // 然后自施抗性 III（20 刻）+ 迟缓 II（10 刻）。
  ordered(api.code(DOOR_HURT, 'execute'),
    'DoorKnightEntity', 'DoorKnightNotDespawnEntity', 'entity/player/Player', 'entity/Mob', 'entity/monster/Monster',
    'm_6060_:', /ifne\s+616$/, 'm_21223_:', 'float 5.0f', 'fcmpl', /iflt\s+616$/, 'm_5830_:', /ifne\s+616$/,
    'Blocks.f_50450_:', /if_acmpeq\s+616$/, 'BLOCK_BREAK:', 'f_19606_:',
    /bipush\s+20$/, 'iconst_3', 'm_7292_:', 'f_19597_:', /bipush\s+10$/, 'iconst_2', 'm_7292_:');

  // 门骑士受击表现：LivingAttackEvent 处理器，抗性在身且计分板 bloc==1 时复位并播放 block 动画。
  ordered(api.code(DOOR_ATTACK, 'onEntityAttacked'), 'LivingAttackEvent.getEntity:', 'execute:');
  ordered(api.code(DOOR_ATTACK, 'execute'), 'DoorKnightEntity', 'f_19606_:', 'BLOCK_BREAK:',
    'String bloc', 'if_icmpne', 'setAnimation:', 'DoorKnightNotDespawnEntity');

  // 腐烂僵尸逐刻：生命 <= 5 转化为衰朽骷髅 + 丢弃本体 + 两块腐肉；日照自燃；蝇蛆侵染转化为成群的蛆。
  ordered(api.code(DECAY_TICK, 'execute'), 'm_21223_:', 'float 5.0f', 'fcmpg', /ifgt\s+502$/,
    'DECREPIT_SKELETON:', 'MOB_SUMMONED:', 'EntityType.m_262496_:', 'm_146870_:', 'Items.f_42583_:',
    'm_46861_:', 'm_46461_:', 'm_6533_:', 'm_6534_:', 'm_20071_:', 'm_6060_:', 'm_5776_:', 'iconst_5', 'm_20254_:', 'm_20095_:',
    'INFESTATIONOF_FLIES:', 'm_21124_:', 'm_19557_:', /bipush\s+20$/, 'SWARMER:', 'EntityType.m_262496_:', 'm_146870_:');
  api.in(DECAY_TICK, 'execute', 'EntityType.m_262496_:', 2);

  // 不安之魂实际逐刻（SpiritGonProcedure）：白昼、露天、晴天才丢弃本体，不点燃。
  ordered(api.code(SPIRIT_GON, 'execute'), 'DISAPPEARANCEOFSPIRITSUNDERTHESUN:', 'm_46207_:', /if_icmpne\s+165$/,
    'm_46861_:', /ifeq\s+165$/, 'm_46461_:', /ifeq\s+165$/, 'm_6533_:', /ifne\s+165$/, 'm_6534_:', /ifne\s+165$/,
    'm_5776_:', /ifne\s+165$/, 'm_146870_:');
  api.in(SPIRIT_GON, 'execute', 'm_20254_:', 0);

  // 自然生成谓词的维度与群系分支。
  ordered(api.code(SPIRIT_NATURAL, 'execute'), 'RESTLESSSPIRITSPAWN:', 'm_46207_:', 'String deep_dark',
    'String mushroom_fields', 'String minecraft:is_overworld', 'String terralith:all_terralith_biomes',
    'String soul_sand_valley');
  ordered(api.code(DECAY_NATURAL, 'execute'), 'DECAYINGZOMBIESPAWN:', 'm_46207_:', 'String deep_dark',
    'String mushroom_fields', 'String minecraft:is_overworld', 'String terralith:all_terralith_biomes',
    'String alexscaves:toxic_caves', 'String plains');
  ordered(api.code(DOOR_NATURAL, 'execute'), 'DOORKNIGHTSPAWN:', 'm_46207_:', 'String deep_dark',
    'String mushroom_fields', 'String minecraft:is_overworld', 'String terralith:all_terralith_biomes', 'String plains');
  return {
    doorKnightDeath: { gamerule: 'MAGGOTS_APPEARANCE', singleRoll: 0.2, maggotAttempts: 2, spawnType: 'MOB_SUMMONED' },
    doorKnightHurt: { gamerule: null, threshold: 'health >= 5', notOnFire: true, notInWall: true,
      notOnMagma: true, resistanceTicks: 20, resistanceAmplifier: 3, slownessTicks: 10, slownessAmplifier: 2,
      scoreboard: 'bloc' },
    decayingTick: { transformThreshold: 5, transformInto: 'decrepit_skeleton', dropsRottenFlesh: 2,
      sunBurn: true, infestationInto: 'swarmer', spawnType: 'MOB_SUMMONED' },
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
  // 桥接只把蝇蛆与骨魔/幼年骷髅作为受管子体；衰朽骷髅与成群蛆未列，转化召唤走原生加入。
  assert.ok(src.population.includes('Set.of(IMP,"born_in_chaos_v1:maggot")'));
  assert.ok(src.guard.includes('!PocketPopulation.managedChild(id,true))return;'));
  return {
    gate: 'bic_lookout_iv', tier: 4, target: 'born_in_chaos_v1:observation_tower_plains',
    template: 'born_in_chaos_v1:lookout_tower', checksFourEntitiesAndSlabRoute: true,
    managedSummonChildren: ['born_in_chaos_v1:bone_imp_minion', 'born_in_chaos_v1:maggot'],
    unmanagedTransformSpawns: ['decrepit_skeleton', 'swarmer'],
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

  const bic = inspect(bicFile, BIC_CLASSES);
  const doorKnight = checkDoorKnight(bic);
  const decaying = checkDecaying(bic);
  const spirit = checkSpirit(bic);
  const procedures = checkProcedures(bic);

  const srg = inspect(srgFile, FORGE_CLASSES);
  const forge = checkForge(srg);

  const bridge = checkBridge(bridgeSources());

  return {
    schema: 1,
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
      { id: 'R1', area: '常驻怪', text: '蜘蛛未持久化（PersistenceRequired 0），门骑士与两只腐烂僵尸持久化。四级门放行后需核对蜘蛛是否会在远离后消失。' },
      { id: 'R2', area: '白昼', text: '默认口袋固定时间 6000 使 isDay 恒为 false，腐烂僵尸日照自燃与不安之魂白昼消失均不触发，白昼不再是减伤手段。' },
      { id: 'R3', area: '刷怪笼', text: '上下两笼的不安之魂被自身放置谓词（非主世界需灵魂沙峡谷）拒绝，顶笼候选恼鬼需验光，中层蜘蛛需验暗。' },
      { id: 'R4', area: '转化', text: '腐烂僵尸生命 <= 5 才转为衰朽骷髅，致死一击直接死亡不转化；转化与蝇蛆侵染均为 MOB_SUMMONED 且不在桥接受管子体清单。' },
      { id: 'R5', area: '资源', text: 'basic_chest 与 chest_level_1 合计权重 608/640，含暗金属片、暗升级、怪物皮、钻石、金苹果等，需按四级门槛与跨等级清单核对越级。' },
      { id: 'R6', area: '掉落', text: '常驻门骑士暗金属片 2~3 权重 25 且不受抢夺附魔，普通门骑士为 1~3 权重 20 且有抢夺。两者掉落表差异需实机确认。' },
    ],
    pending: [
      '固定门实测放置、登塔、返回与耗时', '蜘蛛远离消失、腐烂僵尸转化与蝇蛆侵染实际入场',
      '三处刷怪笼实际激活、亮度、事件改判与最终加入', '五箱取用、重入重启不刷新与多人一致性',
      '常驻怪实际血量、受击格挡与死亡蝇蛆召唤', '跨级材料清单核对与低级越级风险',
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
