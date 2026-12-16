// Born in Chaos 1.7.5 黑暗塔（dark_tower）离线兼容审查：只读核对锁定原件。
// 追踪：三个群系结构集 → 结构 → 模板池 → 实际 NBT；常驻高阶唤骨者的两阶段、
// 受击召唤、子体归属与共享额度；普通唤骨者与骷髅鞭打者；四个箱子战利品表；
// 桥接只读对照（转阶段拦截、召唤重定向、额度限制，不重填容器、不新增预算怪）。
//
// 运行（在仓库根目录）：
//   MOZU_BIC_JAR=<清单锁定的 born_in_chaos_[Forge]1.20.1_1.7.5.jar> \
//     node work/l13/dark-tower-review/audit-dark-tower.cjs              # 与已提交证据逐字段比对
//   ... 同上 ... --write                                                # 重建本目录证据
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

const REPORT = path.join(__dirname, 'dark-tower-review.json');
const REPO = path.join(__dirname, '..', '..', '..');
const NS = 'born_in_chaos_v1';
const BIC = 'net.mcreator.borninchaosv.';
const sha = buf => crypto.createHash('sha256').update(buf).digest('hex');

// 本审查锁定的类（BiC 原件 + Forge 语义对照）。
const SUP_ND = BIC + 'entity.SupremeBonescallerNotDespawnEntity';
const SUP_STAGE2 = BIC + 'entity.SupremeBonescallerStage2Entity';
const SUP_REG = BIC + 'entity.SupremeBonescallerEntity';
const BONES_ND = BIC + 'entity.BonescallerNotDespawnEntity';
const BONES_REG = BIC + 'entity.BonescallerEntity';
const BONE_IMP_MINION = BIC + 'entity.BoneImpMinionEntity';
const BABY_MINION = BIC + 'entity.BabySkeletonMinionEntity';
const THRASHER_ND = BIC + 'entity.SkeletonThrasherNotDespawnEntity';
const PROC = BIC + 'procedures.';
const PHASE = PROC + 'SupremeBonecallerPriObnovlieniiTaktaSushchnostiProcedure';
const SUP_RAN = PROC + 'BonecallerSupRanProcedure';
const BONECALL = PROC + 'BonecallProcedure';
const BONES_RAN = PROC + 'BonescallerKoghdaSushchnostRanienaProcedure';
const STAGE2_DIE = PROC + 'SupremeBonescallerStage2PriGibieliSushchnostiProcedure';
const BABY_TICK = PROC + 'DecrepitSkeletonPriObnovlieniiTaktaSushchnostiProcedure';
const BIC_CLASSES = [SUP_ND, SUP_STAGE2, SUP_REG, BONES_ND, BONES_REG,
  BONE_IMP_MINION, BABY_MINION, THRASHER_ND, PHASE, SUP_RAN, BONECALL, BONES_RAN, STAGE2_DIE, BABY_TICK];
const LEVEL = 'net.minecraft.world.level.Level';
const LOOT = 'net.minecraft.world.level.storage.loot.LootPool';
const FORGE_CLASSES = [LEVEL, LOOT];

// SRG 名称已经对照项目 1.20.1 official-to-SRG 映射核对（见正文 REPORT.md）。
const SRG = {
  'm_6785_': 'removeWhenFarAway', 'm_6336_': 'getMobType', 'm_7472_': 'dropCustomDeathLoot',
  'm_6469_': 'hurt', 'm_6075_': 'baseTick', 'm_6153_': 'tickDeath', 'm_6667_': 'die',
  'm_8099_': 'registerGoals', 'm_21223_': 'getHealth', 'm_21233_': 'getMaxHealth',
  'm_21023_': 'hasEffect', 'm_7292_': 'addEffect', 'm_6060_': 'isOnFire',
  'm_146870_': 'Entity.discard', 'm_262496_': 'EntityType.spawn', 'm_276093_': 'DamageSource.is',
  'm_7640_': 'DamageSource.getDirectEntity', 'm_7639_': 'DamageSource.getEntity',
  'm_146908_': 'getYRot', 'm_146922_': 'setYRot', 'm_5618_': 'setYBodyRot', 'm_5616_': 'setYHeadRot',
  'm_146909_': 'getXRot', 'm_146926_': 'setXRot', 'm_9236_': 'level', 'm_5776_': 'isClientSide',
  'm_60734_': 'BlockState.getBlock', 'm_8055_': 'LevelAccessor.getBlockState', 'm_60815_': 'BlockState.canOcclude',
  'm_21226_': 'dropExperience', 'm_142687_': 'Entity.remove(RemovalReason)',
  'm_46861_': 'canSeeSkyFromBelowWater', 'm_20254_': 'setSecondsOnFire',
  'm_46461_': 'Level.isDay', 'm_63967_': 'DimensionType.hasFixedTime',
  'm_78945_': 'LootContext.getLuck', 'm_142683_': 'NumberProvider.getInt', 'm_142688_': 'NumberProvider.getFloat',
  'm_14143_': 'Mth.floor',
  'f_21641_': 'MobType.UNDEAD', 'f_21640_': 'MobType.UNDEFINED', 'f_20919_': 'LivingEntity.deathTime',
  'f_268631_': 'DamageTypes.IN_FIRE', 'f_268671_': 'DamageTypes.FALL', 'f_268585_': 'DamageTypes.CACTUS',
  'f_268722_': 'DamageTypes.DROWN', 'f_268714_': 'DamageTypes.TRIDENT',
  'f_19606_': 'MobEffects.DAMAGE_RESISTANCE', 'f_19600_': 'MobEffects.DAMAGE_BOOST',
  'f_50125_': 'Blocks.SNOW', 'f_42583_': 'Items.ROTTEN_FLESH',
  'f_22279_': 'Attributes.MOVEMENT_SPEED', 'f_22276_': 'Attributes.MAX_HEALTH', 'f_22284_': 'Attributes.ARMOR',
  'f_22281_': 'Attributes.ATTACK_DAMAGE', 'f_22277_': 'Attributes.FOLLOW_RANGE',
  'f_22278_': 'Attributes.KNOCKBACK_RESISTANCE', 'f_22282_': 'Attributes.ATTACK_KNOCKBACK',
};

function checkStructureChain(jar) {
  const json = p => JSON.parse(jar.read(p + '.json'));
  const digest = p => sha(jar.read(p));
  const sets = ['forest', 'plain', 'taiga'].map(biome => {
    const set = json(`data/${NS}/worldgen/structure_set/dark_tower_${biome}`);
    const structure = json(`data/${NS}/worldgen/structure/dark_tower_${biome}`);
    const pool = json(`data/${NS}/worldgen/template_pool/dark_tower_${biome}`);
    assert.deepEqual(set.structures, [{ structure: `${NS}:dark_tower_${biome}`, weight: 1 }]);
    const [spacing, separation, salt] = { forest: [75, 14, 158416380], plain: [85, 14, 878827685], taiga: [75, 10, 593635684] }[biome];
    assert.deepEqual(set.placement, { type: 'minecraft:random_spread', spacing, separation, salt });
    assert.equal(pool.name, structure.start_pool);
    assert.equal(pool.elements[0].weight, 1);
    assert.equal(structure.type, 'minecraft:jigsaw');
    assert.equal(structure.start_pool, `${NS}:dark_tower_${biome}`);
    assert.equal(structure.project_start_to_heightmap, 'WORLD_SURFACE');
    assert.deepEqual(structure.spawn_overrides, {});
    assert.equal(structure.terrain_adaptation, 'beard_thin');
    assert.equal(pool.fallback, 'minecraft:empty');
    assert.equal(pool.elements.length, 1);
    const elem = pool.elements[0].element;
    assert.equal(elem.element_type, 'minecraft:single_pool_element');
    assert.equal(elem.location, `${NS}:dark_tower`, 'All three biome variants share one template');
    assert.equal(elem.projection, 'rigid');
    assert.deepEqual(elem.processors, { processors: [{ processor_type: 'minecraft:block_ignore', blocks: [{ Name: 'minecraft:structure_block' }] }] });
    return {
      set: `${NS}:dark_tower_${biome}`,
      placement: set.placement,
      startPool: structure.start_pool,
      biomes: structure.biomes,
      heightmap: structure.project_start_to_heightmap,
      template: elem.location,
      setSha256: digest(`data/${NS}/worldgen/structure_set/dark_tower_${biome}.json`),
      structureSha256: digest(`data/${NS}/worldgen/structure/dark_tower_${biome}.json`),
      poolSha256: digest(`data/${NS}/worldgen/template_pool/dark_tower_${biome}.json`),
    };
  });
  assert.deepEqual(sets.map(s => s.template), [`${NS}:dark_tower`, `${NS}:dark_tower`, `${NS}:dark_tower`]);
  assert.deepEqual(sets.map(s => s.biomes), ['#is_forest', ['meadow', 'plains', 'snowy_plains', 'sunflower_plains'], '#is_taiga']);
  return { sets, sharedTemplate: `${NS}:dark_tower` };
}

function checkTemplate(nbt) {
  assert.ok(nbt.palette && !nbt.palettes, 'Unreviewed multi-palette template');
  assert.deepEqual(nbt.size, [21, 48, 21]);
  const names = nbt.palette.map(p => p.Name);
  const blockOf = b => names[b.state];
  assert.equal(nbt.blocks.filter(b => ['minecraft:jigsaw', 'minecraft:structure_block',
    'minecraft:command_block', 'minecraft:chain_command_block', 'minecraft:repeating_command_block']
    .includes(blockOf(b))).length, 0, 'No jigsaw/command/connector blocks');

  assert.equal(nbt.entities.length, 11, 'Eleven preset entities');
  const entities = nbt.entities.map(({ pos, blockPos, nbt: e }) => ({
    id: e.id, blockPos: [...blockPos], pos: [...pos], extra: e,
  }));
  // blockPos 是模板标签，实体实际放置采用浮点 pos。两者都要核对。
  for (const e of entities) assert.deepEqual(e.pos.map(Math.floor), e.blockPos, 'pos and blockPos disagree');
  const vanilla = entities.filter(e => e.id.startsWith('minecraft:'));
  const vanillaSites = Object.fromEntries(vanilla.map(e => [e.blockPos.join(','), [e.id.slice(10), e.extra.Health]]));
  assert.deepEqual(vanillaSites, {
    '13,12,15': ['cave_spider', 12], '10,7,8': ['cave_spider', 12], '11,11,10': ['zombie', 20],
    '9,33,13': ['spider', 16], '12,13,8': ['spider', 16], '7,22,7': ['stray', 20], '9,13,10': ['stray', 20],
  });
  const byId = {};
  for (const e of entities) byId[e.id] = (byId[e.id] ?? 0) + 1;
  assert.deepEqual(byId, {
    'minecraft:cave_spider': 2,
    [NS + ':skeleton_thrasher_not_despawn']: 1,
    [NS + ':bonescaller_not_despawn']: 2,
    'minecraft:spider': 2,
    'minecraft:zombie': 1,
    [NS + ':supreme_bonescaller_not_despawn']: 1,
    'minecraft:stray': 2,
  }, 'Expected dark tower preset entities');

  const boss = entities.find(e => e.id === NS + ':supreme_bonescaller_not_despawn');
  assert.deepEqual(boss.blockPos, [6, 28, 9]);
  assert.equal(boss.extra.PersistenceRequired, 1);
  assert.equal(boss.extra.Health, 65, 'Boss template health matches max health');
  assert.equal(boss.extra['forge:spawn_type'], 'SPAWN_EGG');

  const callers = entities.filter(e => e.id === NS + ':bonescaller_not_despawn');
  assert.deepEqual(callers.map(c => c.blockPos.join(',')).sort(), ['10,22,7', '8,23,16']);
  for (const c of callers) {
    assert.equal(c.extra.PersistenceRequired, 1);
    assert.equal(c.extra.Health, 25);
    assert.equal(c.extra['forge:spawn_type'], 'SPAWN_EGG');
  }

  const thrasher = entities.find(e => e.id === NS + ':skeleton_thrasher_not_despawn');
  assert.deepEqual(thrasher.blockPos, [14, 2, 11]);
  assert.equal(thrasher.extra.PersistenceRequired, 1);
  assert.equal(thrasher.extra.Health, 50);
  assert.equal(thrasher.extra['forge:spawn_type'], 'SPAWN_EGG');

  // 原版敌怪（蜘蛛/僵尸/流浪者/洞穴蜘蛛）模板未设强制保留，不推断卸载后的存活状态。
  for (const id of ['minecraft:spider', 'minecraft:zombie', 'minecraft:stray', 'minecraft:cave_spider']) {
    for (const e of entities.filter(x => x.id === id)) {
      assert.equal(e.extra.PersistenceRequired, 0, id + ' is not persistence-required');
    }
  }
  const strays = entities.filter(e => e.id === 'minecraft:stray');
  for (const s of strays) assert.equal(s.extra.HandItems[0].id, 'minecraft:bow', 'Stray holds a bow');

  // 九个未开箱的战利品箱（仅 LootTable，无 Items）。
  const chests = nbt.blocks.filter(b => blockOf(b) === 'minecraft:chest');
  assert.equal(chests.length, 9, 'Nine chests');
  assert.ok(chests.every(c => c.nbt?.LootTable && c.nbt.Items === undefined));
  const lootByPos = Object.fromEntries(chests.map(c => [c.pos.join(','), c.nbt.LootTable]));
  assert.deepEqual(lootByPos, {
    '5,2,14': 'minecraft:chests/basic_chest',
    '6,7,15': 'minecraft:chests/basic_chest',
    '5,12,6': 'minecraft:chests/chest_level_1',
    '10,17,4': 'minecraft:chests/chest_level_1',
    '14,33,11': 'minecraft:chests/chest_level_1',
    '5,22,6': 'minecraft:chests/chest_level_2',
    '14,22,15': 'minecraft:chests/chest_level_2',
    '3,29,9': 'minecraft:chests/chest_level_3',
    '10,29,17': 'minecraft:chests/chest_level_3',
  });

  // 13 个有货木桶 + 1 个酿造台；木桶含蛛网/骨头/腐肉/碎裂颅骨/暗金属片。
  const filled = nbt.blocks.filter(b => b.nbt && Array.isArray(b.nbt.Items) && b.nbt.Items.length > 0
    && blockOf(b) === 'minecraft:barrel');
  assert.equal(filled.length, 13, 'Thirteen stocked barrels');
  const barrelItems = {};
  for (const b of filled) for (const it of b.nbt.Items) {
    assert.ok(Number.isInteger(it.Count) && it.Count > 0);
    barrelItems[it.id] = (barrelItems[it.id] ?? 0) + it.Count;
  }
  assert.deepEqual(barrelItems, {
    'minecraft:cobweb': 64, 'minecraft:bone': 18, 'minecraft:rotten_flesh': 1,
    [NS + ':shattered_skull']: 1, [NS + ':pieceofdarkmetal']: 3,
  });
  const stands = nbt.blocks.filter(b => blockOf(b) === 'minecraft:brewing_stand' && b.nbt?.Items?.length);
  assert.equal(stands.length, 1, 'One stocked brewing stand');
  assert.deepEqual(stands[0].pos, [4, 23, 12]);
  const potions = stands[0].nbt.Items.map(i => [i.Slot, i.id, i.Count, i.tag?.Potion]);
  assert.deepEqual(potions, [[0, 'minecraft:potion', 1, 'minecraft:strong_harming'],
    [1, 'minecraft:potion', 1, NS + ':potion_of_magical_depletion']]);

  // 八处刷怪笼。
  const spawners = nbt.blocks.filter(b => blockOf(b) === 'minecraft:spawner');
  assert.equal(spawners.length, 8, 'Eight spawners');
  const spawnerOf = p => spawners.find(s => s.pos.join(',') === p);
  for (const p of ['14,2,12', '13,7,6', '6,9,8', '13,12,6', '9,13,14', '12,17,6', '6,20,10', '10,35,11'])
    assert.ok(spawnerOf(p), 'Missing spawner at ' + p);
  for (const s of spawners) {
    assert.equal(s.nbt.MaxNearbyEntities, 6);
    assert.equal(s.nbt.RequiredPlayerRange, 16);
    assert.equal(s.nbt.SpawnCount, 4);
    assert.equal(s.nbt.MaxSpawnDelay, 800);
    assert.equal(s.nbt.MinSpawnDelay, 200);
    assert.equal(s.nbt.SpawnRange, 4);
  }
  // 只有两处 BiC 笼（幼年骷髅、衰朽骷髅）初始 Delay 为 0 并会被桥接适配；其余六笼读入各自固定的初始值。
  const delays = Object.fromEntries(spawners.map(s => [s.pos.join(','), s.nbt.Delay]));
  assert.deepEqual(delays, {
    '14,2,12': 0, '13,7,6': 87, '6,9,8': 0, '13,12,6': 310,
    '9,13,14': 39, '12,17,6': 225, '6,20,10': 28, '10,35,11': 3,
  }, 'Pinned spawner delays (only BiC cages start at 0)');
  const cage = (p, current, potentials) => {
    const s = spawnerOf(p);
    assert.equal(s.nbt.id, 'minecraft:mob_spawner');
    assert.deepEqual(structuredClone(s.nbt.SpawnData), { entity: { id: current } });
    assert.deepEqual(structuredClone(s.nbt.SpawnPotentials), potentials.map(id => ({ weight: 1, data: { entity: { id } } })));
  };
  cage('14,2,12', NS + ':baby_skeleton', []);
  cage('13,7,6', 'minecraft:zombie', ['minecraft:zombie']);
  cage('6,9,8', NS + ':decrepit_skeleton', []);
  cage('13,12,6', 'minecraft:spider', ['minecraft:spider']);
  cage('9,13,14', 'minecraft:cave_spider', ['minecraft:cave_spider']);
  cage('12,17,6', 'minecraft:stray', ['minecraft:stray']);
  cage('6,20,10', 'minecraft:vex', ['minecraft:vex']);
  cage('10,35,11', 'minecraft:spider', ['minecraft:spider']);

  return {
    size: nbt.size, blocks: nbt.blocks.length, paletteSize: nbt.palette.length,
    entities: Object.entries(byId).map(([id, n]) => ({ id, n })),
    boss: { blockPos: boss.blockPos, health: boss.extra.Health, persistenceRequired: boss.extra.PersistenceRequired },
    callers: callers.map(c => ({ blockPos: c.blockPos, health: c.extra.Health })),
    thrasher: { blockPos: thrasher.blockPos, health: thrasher.extra.Health },
    chests: chests.map(c => ({ pos: c.pos, lootTable: c.nbt.LootTable })),
    stockedBarrels: filled.length, barrelItems, vanillaSites,
    brewingStand: { pos: stands[0].pos, potions }, spawners: spawners.map(s => ({ pos: s.pos, current: s.nbt.SpawnData.entity.id, delay: s.nbt.Delay })),
  };
}

function checkLootTables(jar) {
  const readPool = (name, expectedRolls, expectedBonus, expectedEntries, expectedTotal) => {
    const t = JSON.parse(jar.read(`data/minecraft/loot_tables/chests/${name}.json`));
    assert.equal(t.type, 'minecraft:chest');
    assert.equal(t.pools.length, 1);
    const [{ rolls, bonus_rolls, entries }] = t.pools;
    const weights = Object.fromEntries(entries.map(e => [e.name, e.weight ?? 1]));
    assert.equal(Object.keys(weights).length, entries.length, 'Duplicate loot entry');
    const total = Object.values(weights).reduce((a, b) => a + b, 0);
    assert.deepEqual(rolls, expectedRolls);
    assert.deepEqual(bonus_rolls, expectedBonus);
    assert.equal(entries.length, expectedEntries);
    assert.equal(total, expectedTotal);
    return { rolls, bonus_rolls, entries, weights, total };
  };
  const basic = readPool('basic_chest', { min: 3, max: 6 }, { min: 0, max: 3 }, 25, 608);
  const l1 = readPool('chest_level_1', { min: 4, max: 8 }, { min: 1, max: 3 }, 25, 640);
  const l2 = readPool('chest_level_2', { min: 5, max: 9 }, { min: 1, max: 3 }, 23, 405);
  const l3 = readPool('chest_level_3', { min: 5, max: 9 }, { min: 1, max: 4 }, 23, 443);
  // 成长材料与高风险条目必须在场。
  assert.equal(basic.weights[NS + ':pieceofdarkmetal'], 7);
  assert.equal(basic.weights[NS + ':dark_upgrade'], 1);
  assert.equal(l1.weights[NS + ':pieceofdarkmetal'], 20);
  assert.equal(l1.weights['minecraft:diamond'], 4);
  assert.equal(l2.weights[NS + ':pileof_dark_metal'], 11);
  assert.equal(l2.weights[NS + ':seedof_chaos'], 10);
  assert.equal(l2.weights['minecraft:diamond'], 10);
  assert.equal(l2.weights['minecraft:enchanted_golden_apple'], 1);
  assert.equal(l3.weights[NS + ':pileof_dark_metal'], 20);
  assert.equal(l3.weights[NS + ':death_totem'], 4);
  assert.equal(l3.weights[NS + ':dark_rod'], 17);
  assert.equal(l3.weights[NS + ':seedof_chaos'], 35);
  for (const item of ['nightmare_scythe', 'great_reaper_axe', 'dark_ritual_dagger', 'skullbreaker_hammer']) {
    assert.deepEqual(l3.entries.find(e => e.name === NS + ':' + item), {
      type: 'minecraft:item', name: NS + ':' + item, weight: 1,
      functions: [{ function: 'set_count', count: { min: 0, max: 1 } },
        { function: 'enchant_with_levels', treasure: true, levels: { min: 25, max: 35 } }],
    });
  }
  return { basic_chest: basic, chest_level_1: l1, chest_level_2: l2, chest_level_3: l3 };
}

// 只核对 BiC 自带实体表。事件、其他模组注入和最终掉落另验。
const STAGE2_TABLE = 'data/' + NS + '/loot_tables/entities/supreme_bonescaller_stage_2.json';
function checkBossLoot(jar) {
  const loot = JSON.parse(jar.read(STAGE2_TABLE));
  const item = (id, weight, min = 1, max = 1) => ({
    type: 'minecraft:item', name: id.includes(':') ? id : NS + ':' + id, weight,
    functions: [{ function: 'set_count', count: { min, max } }],
  });
  assert.equal(loot.type, 'minecraft:entity');
  assert.equal(loot.functions, undefined);
  assert.deepEqual(loot.pools, [
    [item('minecraft:bone', 100, 1, 3), item('shattered_skull', 25)],
    [item('seedof_chaos', 100, 1, 3), item('staff_of_magic_arrows', 20), item('death_totem', 25)],
    [item('orbofthe_summoner', 100)], [item('spiritual_dust', 100, 2, 5)],
  ].map(entries => ({ rolls: 1, entries })));
  return loot.pools;
}

function checkBonescallers(api) {
  // 首领第一阶段属性：移速 0.2、生命 65、护甲 5、攻击 5、追踪 15。
  ordered(api.code(SUP_ND, 'createAttributes'), 'f_22279_:', 'double 0.2d', 'f_22276_:', 'double 65.0d',
    'f_22284_:', 'double 5.0d', 'f_22281_:', 'double 5.0d', 'f_22277_:', 'double 15.0d',
    'f_22278_:', 'double 0.5d', 'f_22282_:', 'double 0.2d');
  // 第二阶段属性：生命 60，其余一致。
  ordered(api.code(SUP_STAGE2, 'createAttributes'), 'f_22279_:', 'double 0.2d', 'f_22276_:', 'double 60.0d',
    'f_22284_:', 'double 5.0d', 'f_22281_:', 'double 5.0d', 'f_22277_:', 'double 15.0d');
  // 普通唤骨者：生命 25、护甲 0.5、攻击 3、追踪 16。
  ordered(api.code(BONES_ND, 'createAttributes'), 'f_22279_:', 'double 0.2d', 'f_22276_:', 'double 25.0d',
    'f_22284_:', 'double 0.5d', 'f_22281_:', 'double 3.0d', 'f_22277_:', 'double 16.0d');
  // 三个变体的远距清除判定均为 false。
  for (const cls of [SUP_ND, SUP_STAGE2, BONES_ND]) {
    ordered(api.code(cls, 'm_6785_'), 'iconst_0', 'ireturn');
    ordered(api.code(cls, 'm_6336_'), 'MobType.f_21641_:', 'areturn');
  }

  // 首领第一阶段受击：先调 BonecallerSupRanProcedure，再免疫 IN_FIRE/箭/FALL/CACTUS/DROWN/TRIDENT。
  ordered(api.code(SUP_ND, 'm_6469_'), 'BonecallerSupRanProcedure.execute:',
    'DamageTypes.f_268631_:', 'DamageSource.m_276093_:', /ifeq\s+32$/, 'iconst_0', 'ireturn',
    'DamageSource.m_7640_:', /instanceof.*AbstractArrow/, /ifeq\s+44$/, 'iconst_0', 'ireturn',
    'DamageTypes.f_268671_:', 'DamageSource.m_276093_:', /ifeq\s+56$/, 'iconst_0', 'ireturn',
    'DamageTypes.f_268585_:', 'DamageSource.m_276093_:', /ifeq\s+68$/, 'iconst_0', 'ireturn',
    'DamageTypes.f_268722_:', 'DamageSource.m_276093_:', /ifeq\s+80$/, 'iconst_0', 'ireturn',
    'DamageTypes.f_268714_:', 'DamageSource.m_276093_:', /ifeq\s+92$/, 'iconst_0', 'ireturn',
    'Monster.m_6469_:');
  // 第二阶段受击：先调 BonecallProcedure，免疫 IN_FIRE/FALL/CACTUS/DROWN（不再免疫箭和三叉戟）。
  ordered(api.code(SUP_STAGE2, 'm_6469_'), 'BonecallProcedure.execute:',
    'DamageTypes.f_268631_:', 'DamageSource.m_276093_:', 'iconst_0', 'ireturn',
    'DamageTypes.f_268671_:', 'DamageSource.m_276093_:', 'iconst_0', 'ireturn',
    'DamageTypes.f_268585_:', 'DamageSource.m_276093_:', 'iconst_0', 'ireturn',
    'DamageTypes.f_268722_:', 'DamageSource.m_276093_:', 'iconst_0', 'ireturn',
    'Monster.m_6469_:');
  api.in(SUP_STAGE2, 'm_6469_', 'AbstractArrow', 0);
  api.in(SUP_STAGE2, 'm_6469_', 'DamageTypes.f_268714_:', 0);
  // 普通唤骨者受击：先调 BonescallerKoghdaSushchnostRanienaProcedure，免疫 FALL/DROWN。
  ordered(api.code(BONES_ND, 'm_6469_'), 'BonescallerKoghdaSushchnostRanienaProcedure.execute:',
    'DamageTypes.f_268671_:', 'DamageSource.m_276093_:', 'iconst_0', 'ireturn',
    'DamageTypes.f_268722_:', 'DamageSource.m_276093_:', 'iconst_0', 'ireturn', 'Monster.m_6469_:');

  // 首领第一阶段逐刻调转阶段过程；死亡时刻 30 无额外过程。
  ordered(api.code(SUP_ND, 'm_6075_'), 'Monster.m_6075_:', 'SupremeBonecallerPriObnovlieniiTaktaSushchnostiProcedure.execute:', 'm_6210_:');
  ordered(api.code(SUP_ND, 'm_6153_'), 'f_20919_:', 'iconst_1', 'iadd', /bipush\s+30$/,
    'RemovalReason.KILLED:', 'm_142687_:', 'm_21226_:');
  api.in(SUP_ND, 'm_6153_', 'Procedure.execute:', 0);
  api.definesNone(SUP_ND, /^m_6667_$/);

  // 第二阶段有死亡回调（授予拆骨进度）。
  ordered(api.code(SUP_STAGE2, 'm_6667_'), 'Monster.m_6667_:', 'm_7639_:', 'SupremeBonescallerStage2PriGibieliSushchnostiProcedure.execute:');
  // 普通唤骨者无死亡回调（常驻变体）。
  api.definesNone(BONES_ND, /^m_6667_$/);

  // 仆从：骨魔 20 血/护甲 3.5/攻击 3，幼年骷髅 10 血/护甲 1/攻击 2，两类均未重写远距清除方法，不能推断区块卸载时消失。
  ordered(api.code(BONE_IMP_MINION, 'createAttributes'), 'f_22276_:', 'double 20.0d', 'f_22284_:', 'double 3.5d', 'f_22281_:', 'double 3.0d');
  ordered(api.code(BABY_MINION, 'createAttributes'), 'f_22276_:', 'double 10.0d', 'f_22284_:', 'dconst_1', 'f_22281_:', 'double 2.0d');
  api.definesNone(BONE_IMP_MINION, /^m_6785_$/);
  api.definesNone(BABY_MINION, /^m_6785_$/);

  ordered(api.code(BABY_MINION, 'm_6075_'), 'Monster.m_6075_:', 'DecrepitSkeletonPriObnovlieniiTaktaSushchnostiProcedure.execute:');
  ordered(api.code(BABY_TICK, 'execute'), 'm_46861_:', /ifeq\s+117$/, 'Level.m_46461_:', /ifeq\s+104$/,
    'm_6060_:', 'm_5776_:', 'iconst_5', 'Entity.m_20254_:');

  // 骷髅鞭打者：50 血、护甲 8。
  ordered(api.code(THRASHER_ND, 'createAttributes'), 'f_22279_:', 'double 0.21d', 'f_22276_:', 'double 50.0d', 'f_22284_:', 'double 8.0d');

  return {
    bossStage1: { maxHealth: 65, armor: 5, attackDamage: 5, followRange: 15, mobType: 'UNDEAD',
      removeWhenFarAway: false, immune: ['in_fire', 'direct:AbstractArrow', 'fall', 'cactus', 'drown', 'trident'],
      hurtProcedure: 'BonecallerSupRanProcedure', dieCallback: false, deathTriggerTick: 30 },
    bossStage2: { maxHealth: 60, armor: 5, attackDamage: 5, followRange: 15, mobType: 'UNDEAD',
      removeWhenFarAway: false, immune: ['in_fire', 'fall', 'cactus', 'drown'],
      hurtProcedure: 'BonecallProcedure', dieCallback: 'dismantledto_bones', checksAbstractArrow: false },
    caller: { maxHealth: 25, armor: 0.5, attackDamage: 3, followRange: 16, mobType: 'UNDEAD',
      removeWhenFarAway: false, immune: ['fall', 'drown'], hurtProcedure: 'BonescallerKoghdaSushchnostRanienaProcedure', dieCallback: false },
    boneImpMinion: { maxHealth: 20, armor: 3.5, attackDamage: 3, overridesRemoveWhenFarAway: false },
    babySkeletonMinion: { maxHealth: 10, armor: 1, attackDamage: 2, overridesRemoveWhenFarAway: false, daylightIgnitionSeconds: 5 },
    skeletonThrasher: { maxHealth: 50, armor: 8 },
  };
}

function checkProcedures(api) {
  // 转阶段：生命 <= 15 → 生成 STAGE_TWO（MOB_SUMMONED）+ 丢弃旧体 + totem 音效。
  ordered(api.code(PHASE, 'execute'), 'm_21223_:', 'float 15.0f', 'fcmpg', /ifgt\s+282$/,
    'SUPREME_BONESCALLER_STAGE_2:', 'MOB_SUMMONED:', 'EntityType.m_262496_:', /ifnull\s+121$/,
    'm_146908_:', 'm_146922_:', 'm_5618_:', 'm_5616_:', 'm_146909_:', 'm_146926_:',
    /^\s*121:\s+aload\s+7$/, 'm_9236_:', 'm_5776_:', /ifne\s+137$/, 'm_146870_:', 'String item.totem.use');
  api.in(PHASE, 'execute', 'EntityType.m_262496_:', 1);

  // 逐个核对调用点而非只看第一个。只代表原生尝试，落点、限额和入场仍可能拒绝。
  function summonSites(cls, child, count) {
    const lines = api.code(cls, 'execute');
    const hits = token => lines.filter(line => line.includes(token)).length;
    for (const token of [child + ':', 'MOB_SUMMONED:', 'EntityType.m_262496_:', 'BlockState.m_60815_:', 'Blocks.f_50125_:'])
      assert.equal(hits(token), count, cls + ' / ' + token);
    ordered(lines, ...Array(count).fill(['BlockState.m_60815_:', 'Blocks.f_50125_:', child + ':',
      'MOB_SUMMONED:', 'EntityType.m_262496_:']).flat());
  }
  // 第一阶段受伤召唤：无 MAGIC_DEPLETION + 未着火 + health<=max-5 + 抗性 III 140 + 冷却 240 + 2 处骨魔。
  ordered(api.code(SUP_RAN, 'execute'), 'MAGIC_DEPLETION:', 'm_21023_:', /ifne\s+908$/, 'm_6060_:', /ifne\s+908$/,
    'm_21223_:', 'm_21233_:', 'float 5.0f', 'fsub', 'fcmpg', /ifgt\s+908$/,
    'f_19606_:', /sipush\s+140$/, 'iconst_2', 'm_7292_:', 'MAGIC_DEPLETION:', /sipush\s+240$/, 'm_7292_:',
    'BONE_IMP_MINION:', 'MOB_SUMMONED:', 'EntityType.m_262496_:');
  summonSites(SUP_RAN, 'BONE_IMP_MINION', 2);

  // 第二阶段受伤召唤：未着火 + 无 MAGIC_DEPLETION + health<max-5 + 抗性 IV 160 + 力量 II 160 + 冷却 260 + 3 处骨魔。
  ordered(api.code(BONECALL, 'execute'), 'm_6060_:', /ifne\s+1205$/, 'MAGIC_DEPLETION:', 'm_21023_:', /ifne\s+1205$/,
    'm_21223_:', 'm_21233_:', 'float 5.0f', 'fsub', 'fcmpg', /ifge\s+1205$/,
    'f_19606_:', /sipush\s+160$/, 'iconst_3', 'm_7292_:', 'f_19600_:', /sipush\s+160$/, 'iconst_1', 'm_7292_:',
    'MAGIC_DEPLETION:', /sipush\s+260$/, 'm_7292_:', 'BONE_IMP_MINION:', 'MOB_SUMMONED:', 'EntityType.m_262496_:');
  summonSites(BONECALL, 'BONE_IMP_MINION', 3);

  // 普通唤骨者受伤召唤：无 MAGIC_DEPLETION + 未着火 + health<=max-2 + 抗性 II 100 + 冷却 160 + 2 处幼年骷髅。
  ordered(api.code(BONES_RAN, 'execute'), 'MAGIC_DEPLETION:', 'm_21023_:', /ifne\s+906$/, 'm_6060_:', /ifne\s+906$/,
    'm_21223_:', 'm_21233_:', 'fconst_2', 'fsub', 'fcmpg', /ifgt\s+906$/,
    'f_19606_:', /bipush\s+100$/, 'iconst_1', 'm_7292_:', 'MAGIC_DEPLETION:', /sipush\s+160$/, 'm_7292_:',
    'BABY_SKELETON_MINION:', 'MOB_SUMMONED:', 'EntityType.m_262496_:');
  summonSites(BONES_RAN, 'BABY_SKELETON_MINION', 2);

  // 第二阶段死亡：授予击杀玩家 dismantledto_bones 进度。
  ordered(api.code(STAGE2_DIE, 'execute'), 'entity/player/Player', 'ServerPlayer',
    'String born_in_chaos_v1:dismantledto_bones', 'm_8193_:', /ifne\s+164$/, 'm_135988_:');

  return {
    healthSample: 'before native immunity and damage resolution',
    phase: { threshold: 15, successor: 'supreme_bonescaller_stage_2', spawnType: 'MOB_SUMMONED', discardOriginal: true },
    stage1Hurt: { threshold: 'health <= max-5', cooldownTicks: 240, resistanceAmplifier: 2, resistanceLevel: 3, resistanceTicks: 140, boneImpSites: 2 },
    stage2Hurt: { threshold: 'health < max-5', cooldownTicks: 260, resistanceAmplifier: 3, resistanceLevel: 4, damageBoostAmplifier: 1, damageBoostLevel: 2, resistanceTicks: 160, damageBoostTicks: 160, boneImpSites: 3 },
    callerHurt: { threshold: 'health <= max-2', cooldownTicks: 160, resistanceAmplifier: 1, resistanceLevel: 2, resistanceTicks: 100, babySkeletonSites: 2 },
    stage2Death: { advancement: 'dismantledto_bones' },
  };
}

function checkForge(srg) {
  ordered(srg.code(LEVEL, 'm_46461_'), 'DimensionType.m_63967_:', /ifne\s+22$/, 'f_46425_:',
    'iconst_4', /if_icmpge\s+22$/, 'iconst_1', 'iconst_0');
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
  return { type: dimension.type, biome: 'dimdoors:dangerous_black_void', fixedTime: type.fixed_time, skylight: type.has_skylight, natural: type.natural };
}

function bridgeSources() {
  const root = path.join(__dirname, '..', 'bridge', 'src', 'main');
  const java = name => fs.readFileSync(path.join(root, 'java', 'dev', 'expedition', 'bridge', name + '.java'), 'utf8')
    .replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g, '').replace(/\s+/g, '');
  return {
    pilot: java('domain/BicPilot'),
    layout: java('content/wda/DarkTowerLayout'),
    job: java('content/wda/WdaBuildJob'),
    phaseMixin: java('mixin/BonescallerPhaseMixin'),
    summonMixin: java('mixin/TowerSummonsMixin'),
    mixins: JSON.parse(fs.readFileSync(path.join(root, 'resources/expedition_bridge.mixins.json'), 'utf8')).mixins,
    roster: JSON.parse(fs.readFileSync(path.join(root, 'resources/data/expedition_bridge/expedition_dungeons/settings.json'), 'utf8')).respawn_roster,
    census: java('portal/PocketCensus'),
    boss: java('domain/BossEncounter'),
    phaseGate: java('domain/BossPhaseGate'),
    defeat: java('portal/BossDefeatEvents'),
    summons: java('portal/TowerSummons'),
    population: java('domain/PocketPopulation'),
    guard: java('portal/InstanceSpawnGuard'),
    cageSite: java('content/wda/TowerCageSite'),
  };
}

function checkBridge(src) {
  assert.ok(src.pilot.includes('DARK_TOWER("bic_dark_tower_v",5,"dark_tower_plain","dark_tower")'));
  assert.ok(src.layout.includes('root.requireFrame(root.origin(),root.rotation(),21,48,21)'));
  assert.ok(src.layout.includes('newSpawn(block(6,28,9),BossEncounter.TOWER_CALLER)'));
  assert.ok(src.layout.includes('newSpawn(block(8,23,16),"born_in_chaos_v1:bonescaller_not_despawn")'));
  assert.ok(src.layout.includes('newSpawn(block(10,22,7),"born_in_chaos_v1:bonescaller_not_despawn")'));
  assert.ok(src.layout.includes('newSpawn(block(14,2,11),"born_in_chaos_v1:skeleton_thrasher_not_despawn")'));
  assert.ok(src.layout.includes('checkFamily'));
  assert.ok(src.layout.includes('BossEncounter.STAGE_TWO'));
  assert.ok(src.layout.includes('PocketPopulation.IMP'));
  assert.ok(src.layout.includes('PocketPopulation.BABY'));
  // 转阶段契约：阈值 15、重试 20 刻、只在生命 <= 15 且首阶段类型匹配时接管。
  assert.ok(src.phaseGate.includes('PHASE_HEALTH=15f'));
  assert.ok(src.phaseGate.includes('RETRY_TICKS=20L'));
  assert.ok(src.phaseGate.includes('health<=PHASE_HEALTH'));
  assert.ok(src.boss.includes('TOWER_CALLER="born_in_chaos_v1:supreme_bonescaller_not_despawn"'));
  assert.ok(src.boss.includes('STAGE_TWO="born_in_chaos_v1:supreme_bonescaller_stage_2"'));
  assert.ok(src.boss.includes('TOWER_ID="bic_dark_tower_supreme"'));
  // 源码契约。实际注入和实例状态必须在隔离世界复验。
  assert.ok(src.job.includes('tower.boss().equals(spawn)') && src.job.includes('BossDefeatEvents.bindTower(boss,portal)'));
  assert.ok(src.mixins.includes('BonescallerPhaseMixin') && src.mixins.includes('TowerSummonsMixin'));
  assert.ok(src.phaseMixin.includes(PHASE) && src.phaseMixin.includes('at=@At("HEAD"),cancellable=true')
    && src.phaseMixin.includes('if(BossDefeatEvents.transition(entity))ci.cancel()'));
  for (const cls of [SUP_RAN, BONECALL, BONES_RAN]) assert.ok(src.summonMixin.includes(cls));
  assert.equal(src.summonMixin.split('returnTowerSummons.spawn(type,level,pos,reason,parent);').length - 1, 2);
  // 首阶段致命伤需要可解析的归属。替换时须确认世界中的同一对象存活。
  for (const part of [
    'interceptDeath(event,owner(level,mob,mob.getPersistentData().getCompound(KEY))!=null,mob::setHealth)',
    'if(!owned||event.isCanceled())return;event.setCanceled(true);health.accept(1f);',
    'if(p==null)returntrue;if(replace(',
    'child->level.getEntity(child.getUUID()),Entity::isAlive,mob::discard',
    'if(BossPhaseGate.retryBlocked(tag.getLong("RetryAfter"),now))returnfalse;',
    'tag.putLong("RetryAfter",BossPhaseGate.nextRetry(now));Tchild=spawn.get();',
    'if(child==null||lookup.apply(child)!=child||!alive.test(child))returnfalse;retire.run();',
    'mob.getRemovalReason()!=Entity.RemovalReason.KILLED',
    'BossEncounter.towerTerminal(root,type(mob),true,mob.isDeadOrDying())',
    'if(terminal&&p.recordBossDefeat(',
    'p.defeatedBosses().contains(BossEncounter.TOWER_ID))event.setCanceled(true)',
  ]) assert.ok(src.defeat.includes(part), part);
  assert.ok(src.boss.includes('returnTOWER_CALLER.equals(root)&&STAGE_TWO.equals(current)&&killed&&dead;'));
  // 召唤归属：bonescaller_not_despawn→幼年骷髅仆从，首领两阶段→骨魔仆从。
  assert.ok(src.summons.includes('case"born_in_chaos_v1:bonescaller_not_despawn"->PocketPopulation.BABY.equals(child)'));
  assert.ok(src.summons.includes('caseBossEncounter.TOWER_CALLER,BossEncounter.STAGE_TWO->PocketPopulation.IMP.equals(child)'));
  for (const part of [
    'if(from==null||from!=to)returnAction.REJECT;',
    'if(!fits(from.destination().bounds(),box)||!level.hasChunkAt(pos)||!level.noCollision(box))returnnull;',
    'putUUID(PARENT,parent.getUUID())', 'putUUID(INSTANCE,from.id())',
    'level.getEntity(added.getUUID())==added?added:null',
  ]) assert.ok(src.summons.includes(part), part);
  // 受管子体：骨魔+蝇蛆，幼年骷髅仆从仅塔内。
  assert.ok(src.population.includes('CHILDREN=Set.of(IMP,"born_in_chaos_v1:maggot")'));
  assert.ok(src.population.includes('managedChild(id)||tower&&BABY.equals(id.toString())'));
  assert.ok(src.guard.includes('if(event.loadedFromDisk()||!(event.getLevel()instanceofServerLevellevel)'));
  assert.ok(src.guard.includes('if(!roster.filtersPocket(tier,door,content))return;'));
  assert.ok(src.guard.includes('PocketPopulation.limit(PocketCensus.get(level,portal).count(id),roster.capsFor(door,content),tier,id,true)'));
  assert.ok(src.guard.includes('PocketCensus.removed(mob.getUUID())') && src.guard.includes('PocketCensus.reset();summons.endTick();'));
  assert.ok(src.census.includes('entry.population().remove(uuid)') && src.census.includes('TowerSummons.summoned(mob)'));
  assert.ok(src.population.includes('if(child&&count.summons()>=caps.maxSummons())returnVote.SUMMON_CAP;'));
  assert.ok(src.population.includes('if(count.total()>=caps.tierLimit(tier))returnVote.TOTAL_CAP;'));
  assert.ok(src.roster.pocket_by_tier[5].length > 0);
  assert.ok(src.pilot.includes('this.id="expedition_bridge:acceptance/"+gate;'));
  assert.equal(src.roster.by_content?.['expedition_bridge:acceptance/bic_dark_tower_v'], undefined);
  const cap = src.roster.respawn_cap;
  assert.equal(cap.max_summons, 4);
  assert.equal(cap.per_tier[5], 20);
  // 原笼：仅幼年骷髅与衰朽骷髅两处 BiC 笼适配。
  assert.ok(src.cageSite.includes('BABY(BicPilot.DARK_TOWER,14,2,12,"baby_skeleton",null)'));
  assert.ok(src.cageSite.includes('DECREPIT(BicPilot.DARK_TOWER,6,9,8,"decrepit_skeleton",null)'));
  return {
    gate: 'bic_dark_tower_v', tier: 5, target: 'born_in_chaos_v1:dark_tower_plain',
    template: 'born_in_chaos_v1:dark_tower', phaseThreshold: 15, retryTicks: 20,
    managedSummonChildren: ['born_in_chaos_v1:bone_imp_minion', 'born_in_chaos_v1:maggot'],
    towerOnlyChild: 'born_in_chaos_v1:baby_skeleton_minion',
    defaultAdmission: { loadedOnly: true, sharedSummons: cap.max_summons, tier5Total: cap.per_tier[5], recheckDiskJoins: false },
    adaptedCages: ['baby_skeleton', 'decrepit_skeleton'],
  };
}

function sources() {
  return { file: process.env.MOZU_BIC_JAR, srg: process.env.MOZU_FORGE_SRG_JAR || forgeDefault('srg') };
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
  const pocket = { original: checkPocket(dd) };

  const structure = checkStructureChain(jar);
  const templateFile = `data/${NS}/structures/dark_tower.nbt`;
  const template = checkTemplate(readNbt(jar.read(templateFile)));
  const loot = checkLootTables(jar);

  const bic = inspect(bicFile, BIC_CLASSES);
  const bonescallers = checkBonescallers(bic);
  const procedures = checkProcedures(bic);

  const srg = inspect(srgFile, FORGE_CLASSES);
  const forge = checkForge(srg);

  const bridge = checkBridge(bridgeSources());

  return {
    schema: 2,
    title: 'BiC 1.7.5 黑暗塔（dark_tower）离线兼容审查',
    date: '2026-12-16',
    scope: 'offline, original resources + NBT + javap + bridge source, no live world',
    sources: [
      { file: ddPin.file, sha256: dd.sha256, role: '地牢口袋默认维度与群系' },
      { file: pin.file, sha256: jar.sha256, role: '锁定审查原件（work/mod-audit/manifest.json 指纹）' },
      { file: 'forge-1.20.1-47.4.10-srg.jar', sha256: srgJar.sha256, role: '昼夜与幸运奖励语义' },
    ],
    fingerprints: {
      template: sha(jar.read(templateFile)),
      stage2Table: sha(jar.read(STAGE2_TABLE)),
      basicChest: sha(jar.read('data/minecraft/loot_tables/chests/basic_chest.json')),
      chestLevel1: sha(jar.read('data/minecraft/loot_tables/chests/chest_level_1.json')),
      chestLevel2: sha(jar.read('data/minecraft/loot_tables/chests/chest_level_2.json')),
      chestLevel3: sha(jar.read('data/minecraft/loot_tables/chests/chest_level_3.json')),
      classes: Object.fromEntries(BIC_CLASSES.map(n => [n, sha(jar.read(n.replaceAll('.', '/') + '.class'))])),
    },
    structureChain: structure,
    template: { ...template, sha256: sha(jar.read(templateFile)) },
    loot, stage2LootPools: checkBossLoot(jar),
    bonescallers,
    procedures,
    forge, pocket,
    bridge,
    bytecodeReference: { srg: SRG },
    risks: [
      { id: 'R1', area: '转阶段', text: '原生服务端 spawn 返回 null 仍丢弃旧体。桥接核对继承者存活与世界登记对象，普通失败保留旧体，最早 20 刻后可重试。' },
      { id: 'R2', area: '归属', text: '已追踪且达到阈值时，归属校验失败会阻止换形。归属失效期间不兜底致命伤。仍须实测恢复和异常死亡。' },
      { id: 'R3', area: '伤害', text: '第一阶段检查直接来源 AbstractArrow 和 trident，第二阶段无这两项显式检查。其他远程来源需分别验证。' },
      { id: 'R4', area: '受击召唤', text: '读取本次结算前生命，原生效果先于召唤。三个过程分别有 2、3、2 处召唤调用，实到受空间和共享额度限制。' },
      { id: 'R5', area: '子体', text: '离场移出已加载计数，读档跳过新召唤准入，重新加载的活体可再计入。幼年骷髅仆从有日照点燃路径，默认口袋固定时间阻断 isDay。' },
      { id: 'R6', area: '资源', text: '两只三级表箱各有四件权重 1、数量 0~1 的附魔装备候选。另有固定木桶、酿造台与独立的二阶段实体表。验收门等级不锁定正式等级。' },
    ],
    pending: [
      '固定门实测放置、登塔与返回', '换形失败重试、归属恢复与致命伤',
      '两阶段箭类、三叉戟与其他来源对照', '受伤召唤实际入场、冷却与子体额度',
      '两处 BiC 笼与其余六笼实际激活', '九箱取用、重入重启不刷新与多人一致性',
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
  console.log('dark tower review ok | sets:', result.structureChain.sets.length, '| entities:', result.template.entities.reduce((s, e) => s + e.n, 0),
    '| chests:', result.template.chests.length, '| spawners:', result.template.spawners.length, '| risks:', result.risks.length);
}

module.exports = { checkBossLoot, checkPocket, checkStructureChain, checkTemplate, checkLootTables, checkBonescallers, checkProcedures, checkForge, bridgeSources, checkBridge, SRG, BIC_CLASSES, FORGE_CLASSES, scan, sources, REPORT };
