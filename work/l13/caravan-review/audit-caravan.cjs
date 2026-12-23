// Born in Chaos 1.7.5 马戏商队（clown_caravan）离线兼容审查：只读核对锁定原件。
// 追踪：结构集 → 结构 → 模板池 → 实际 NBT；小丑两个变体的属性/目标/受击/攻击/死亡/白昼燃烧/持久化；
// 两个 minecraft:chests/shater 箱子与 19 个预装容器；桥接只读对照（不重填容器、不新增预算怪）。
//
// 运行（在仓库根目录）：
//   MOZU_BIC_JAR=<清单锁定的 born_in_chaos_[Forge]1.20.1_1.7.5.jar> \
//     node work/l13/caravan-review/audit-caravan.cjs              # 与已提交证据逐字段比对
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

const REPORT = path.join(__dirname, 'caravan-review.json');
const REPO = path.join(__dirname, '..', '..', '..');
const NS = 'born_in_chaos_v1';
const BIC = 'net.mcreator.borninchaosv.';
const sha = buf => crypto.createHash('sha256').update(buf).digest('hex');

// 本审查锁定的类（BiC 原件 + Forge 语义对照）。
const NOT_DESPAWN = BIC + 'entity.ZombieClownNotDespawnEntity';
const REGULAR = BIC + 'entity.ZombieClownEntity';
const MELEE_GOAL = NOT_DESPAWN + '$1';
const SUN_GOAL = NOT_DESPAWN + '$2';
const PROC = BIC + 'procedures.';
const ATAC = PROC + 'ZombieclownatacProcedure';
const HURT = PROC + 'ZombieClownPriRanieniiSushchnostiProcedure';
const DEATH_ADV = PROC + 'ZombieClownPriGibieliSushchnostiProcedure';
const DEATH_TIME = PROC + 'ZombieClownDeathTimeIsReachedProcedure';
const NATURAL = PROC + 'ZombieClownNaturalSpavnProcedure';
const SUN_BURN = PROC + 'DecrepitSkeletonPriObnovlieniiTaktaSushchnostiProcedure';
const RAIN = PROC + 'RainPProcedure';
const FORGE_MOB = 'net.minecraft.world.entity.Mob';
const FORGE_SUN_GOAL = 'net.minecraft.world.entity.ai.goal.RestrictSunGoal';

const STIM = BIC + 'potion.StimulationMobEffect';
const STIM_START = PROC + 'StimulationPriNalozhieniiEffiektaProcedure';
const SURGE = PROC + 'StimulatingsurgePriNalozhieniiEffiektaProcedure';
const INTOX = PROC + 'IntoxicationKoghdaEffiektNachatprimienienProcedure';
const SURGE_EFFECT = BIC + 'potion.StimulatingsurgeMobEffect';
const INTOX_EFFECT = BIC + 'potion.IntoxicationMobEffect';
const CART = BIC + 'item.SpawnStructuresClownCartItem';
const PLACE = PROC + 'SpawnStructuresClownCartPriShchielchkiePravoiKnopkoiMyshiNaBlokieProcedure';
const BIC_CLASSES = [NOT_DESPAWN, REGULAR, MELEE_GOAL, SUN_GOAL, ATAC, HURT, DEATH_ADV,
  DEATH_TIME, NATURAL, SUN_BURN, RAIN, STIM, STIM_START, SURGE, INTOX, SURGE_EFFECT, INTOX_EFFECT, CART, PLACE];
const LEVEL = 'net.minecraft.world.level.Level';
const MONSTER = 'net.minecraft.world.entity.monster.Monster';
const LOOT = 'net.minecraft.world.level.storage.loot.LootPool';
const FORGE_CLASSES = [FORGE_MOB, FORGE_SUN_GOAL, LEVEL, MONSTER, LOOT];

// SRG 名称已经对照项目 1.20.1 official-to-SRG 映射核对（见正文 REPORT.md）。
const SRG = {
  // 方法
  'm_8097_': 'defineSynchedData', 'm_8099_': 'registerGoals', 'm_6336_': 'getMobType',
  'm_6785_': 'removeWhenFarAway', 'm_7472_': 'dropCustomDeathLoot', 'm_6469_': 'hurt',
  'm_6075_': 'baseTick', 'm_6153_': 'tickDeath', 'm_6667_': 'die',
  'm_7380_': 'addAdditionalSaveData', 'm_7378_': 'readAdditionalSaveData',
  'm_19983_': 'spawnAtLocation', 'm_21226_': 'dropExperience', 'm_20254_': 'setSecondsOnFire',
  'm_20095_': 'clearFire', 'm_20071_': 'isInWaterRainOrBubble', 'm_6060_': 'isOnFire',
  'm_7292_': 'addEffect', 'm_21023_': 'hasEffect', 'm_21254_': 'isBlocking',
  'm_21223_': 'getHealth', 'm_21233_': 'getMaxHealth', 'm_21530_': 'setPersistenceRequired',
  'm_21557_': 'setNoAi', 'm_274367_': 'setMaxUpStep', 'm_6210_': 'refreshDimensions',
  'm_142687_': 'Entity.remove(RemovalReason)', 'm_7639_': 'DamageSource.getEntity',
  'm_7640_': 'DamageSource.getDirectEntity', 'm_46207_': 'GameRules.getBoolean',
  'm_262496_': 'EntityType.spawn', 'm_146870_': 'Entity.discard',
  'm_46461_': 'Level.isDay', 'm_46861_': 'LevelReader.canSeeSkyFromBelowWater', 'm_5776_': 'Level.isClientSide',
  'm_6533_': 'LevelData.isRaining', 'm_6534_': 'LevelData.isThundering',
  'm_8193_': 'AdvancementProgress.isDone', 'm_135988_': 'PlayerAdvancements.award',
  'm_276093_': 'DamageSource.is', 'm_21527_': 'Mob.isSunBurnTick', 'm_8036_': 'RestrictSunGoal.canUse',
  // 字段
  'f_21641_': 'MobType.UNDEAD', 'f_20919_': 'LivingEntity.deathTime', 'f_21364_': 'Mob.xpReward',
  'f_42583_': 'Items.ROTTEN_FLESH', 'f_268722_': 'DamageTypes.DROWN',
  'f_22279_': 'Attributes.MOVEMENT_SPEED', 'f_22276_': 'Attributes.MAX_HEALTH',
  'f_22284_': 'Attributes.ARMOR', 'f_22281_': 'Attributes.ATTACK_DAMAGE',
  'f_22277_': 'Attributes.FOLLOW_RANGE', 'f_22278_': 'Attributes.KNOCKBACK_RESISTANCE',
  'f_22282_': 'Attributes.ATTACK_KNOCKBACK',
};

function checkTemplate(nbt) {
  assert.ok(nbt.palette && !nbt.palettes, 'Unreviewed multi-palette template');
  assert.deepEqual(nbt.size, [31, 11, 32]);
  const names = nbt.palette.map(p => p.Name);
  const blockOf = b => names[b.state];
  assert.equal(nbt.blocks.filter(b => ['minecraft:spawner', 'minecraft:jigsaw', 'minecraft:structure_block',
    'minecraft:command_block', 'minecraft:chain_command_block', 'minecraft:repeating_command_block']
    .includes(blockOf(b))).length, 0, 'No spawner/jigsaw/command/connector blocks');

  assert.equal(nbt.entities.length, 5);
  const entities = nbt.entities.map(({ pos, blockPos, nbt: e }) => ({
    id: e.id, blockPos: [...blockPos], pos: [...pos], extra: e,
  }));
  const byId = {};
  for (const e of entities) byId[e.id] = (byId[e.id] ?? 0) + 1;
  assert.deepEqual(byId, {
    'minecraft:item_frame': 1,
    [NS + ':zombie_clown_not_despawn']: 1,
    'minecraft:zombie_horse': 2,
    'minecraft:panda': 1,
  }, 'Expected mixed caravan entities');

  for (const {id, extra} of entities) {
    assert.equal(extra['forge:spawn_type'], id === 'minecraft:item_frame' ? undefined : 'SPAWN_EGG');
    assert.equal(extra.Passengers, undefined);
    assert.equal(extra.Leash, undefined);
  }
  const frame = entities.find(e => e.id === 'minecraft:item_frame');
  assert.deepEqual(frame.blockPos, [6, 4, 11]);
  assert.equal(frame.extra.Item.id, 'minecraft:iron_axe', 'Display frame holds an iron axe');
  assert.equal(frame.extra.Item.Count, 1);
  assert.equal(frame.extra.Fixed, 0);
  assert.equal(frame.extra.Item.tag.Damage, 0);
  assert.equal(frame.extra.ItemDropChance, 1, 'Frame NBT drop chance');
  assert.equal(frame.extra.Facing, 3);
  assert.equal(frame.extra.ItemRotation, 5);

  const clown = entities.find(e => e.id === NS + ':zombie_clown_not_despawn');
  assert.deepEqual(clown.blockPos, [4, 3, 12]);
  assert.equal(clown.extra.PersistenceRequired, 1, 'Clown is persistence-required');
  assert.equal(clown.extra.Health, 35, 'NBT stores clown health below max health');
  assert.equal(clown.extra.Texture, 'zombieclown');
  assert.equal(clown.extra.HandItems.length, 2);
  assert.equal(clown.extra.ArmorItems.length, 4);
  assert.ok(clown.extra.HandItems.every(i => Object.keys(i).length === 0), 'Empty hands');
  assert.ok(clown.extra.ArmorItems.every(i => Object.keys(i).length === 0), 'Empty armor');
  assert.ok(!clown.extra.Attributes?.some(a => a.Name.endsWith('max_health')));

  const horses = entities.filter(e => e.id === 'minecraft:zombie_horse');
  assert.deepEqual(horses.map(h => h.blockPos.join(',')).sort(), ['7,1,5', '7,1,7']);
  for (const h of horses) {
    assert.equal(h.extra.Tame, 0, 'Zombie horse is untamed');
    assert.equal(h.extra.Saddle, undefined, 'No saddle');
    assert.equal(h.extra.SaddleItem, undefined);
    assert.equal(h.extra.PersistenceRequired, 0);
    assert.equal(h.extra.Health, 15);
  }

  const panda = entities.find(e => e.id === 'minecraft:panda');
  assert.deepEqual(panda.blockPos, [24, 3, 15]);
  assert.equal(panda.extra.MainGene, 'normal');
  assert.equal(panda.extra.HiddenGene, 'brown');
  assert.equal(panda.extra.Health, 20);

  // 两个未开箱的 minecraft:chests/shater 箱子，其余 19 个为预装容器。
  const containers = nbt.blocks.filter(b => b.nbt && b.nbt.Items && b.nbt.Items.length);
  assert.equal(containers.length, 19, '19 prefilled containers');
  assert.ok(containers.every(c => ['minecraft:barrel', 'minecraft:brewing_stand'].includes(blockOf(c))));
  assert.equal(containers.filter(c => blockOf(c) === 'minecraft:barrel').length, 17);
  assert.equal(nbt.blocks.filter(c => c.nbt?.LootTable).length, 2);
  const chests = nbt.blocks.filter(b => blockOf(b) === 'minecraft:chest' && b.nbt && b.nbt.LootTable);
  assert.equal(chests.length, 2, 'Two chests');
  assert.deepEqual(chests.map(c => c.pos.join(',')).sort(), ['23,1,8', '4,3,11']);
  for (const c of chests) {
    assert.equal(c.nbt.LootTable, 'minecraft:chests/shater');
    assert.equal(c.nbt.Items, undefined, 'Chest is unopened (loot table only)');
  }

  // 关键预装材料桶：碎裂颅骨、熔骨、拴绳。
  const matBarrel = nbt.blocks.find(b => b.pos[0] === 10 && b.pos[1] === 1 && b.pos[2] === 9 && b.nbt);
  assert.ok(matBarrel, 'Material barrel at [10,1,9]');
  assert.equal(blockOf(matBarrel), 'minecraft:barrel');
  const counts = {};
  for (const it of matBarrel.nbt.Items) counts[it.id] = (counts[it.id] ?? 0) + it.Count;
  assert.equal(counts[NS + ':shattered_skull'], 1, 'shattered_skull x1');
  assert.equal(counts[NS + ':fused_bone'], 4, 'fused_bone x4');
  assert.equal(counts['minecraft:lead'], 1, 'lead x1');

  // 两个酿造台各含一种汤剂。
  const stands = nbt.blocks.filter(b => blockOf(b) === 'minecraft:brewing_stand' && b.nbt && b.nbt.Items);
  assert.equal(stands.length, 2, 'Two brewing stands');
  const brewingStands = stands.map(s => ({
    pos: s.pos.join(','),
    items: s.nbt.Items.map(i => [i.id, i.Count, i.tag?.Potion ?? null]).sort(),
  })).sort((a, b) => a.pos.localeCompare(b.pos));
  const awkward = ['minecraft:potion', 1, 'minecraft:awkward'];
  assert.deepEqual(brewingStands, [
    {pos: '6,4,18', items: [[NS + ':intoxicating_decoction', 1, null], awkward]},
    {pos: '7,4,18', items: [[NS + ':stimulating_decoction', 1, null], awkward, awkward]},
  ]);

  return {
    size: nbt.size, blocks: nbt.blocks.length, paletteSize: nbt.palette.length,
    entities: Object.entries(byId).map(([id, n]) => ({ id, n })),
    frame: { blockPos: frame.blockPos, item: frame.extra.Item.id, itemDropChance: frame.extra.ItemDropChance },
    clown: { blockPos: clown.blockPos, health: clown.extra.Health, persistenceRequired: clown.extra.PersistenceRequired, texture: clown.extra.Texture },
    horses: horses.map(h => ({ blockPos: h.blockPos, tame: h.extra.Tame, health: h.extra.Health })),
    panda: { blockPos: panda.blockPos, mainGene: panda.extra.MainGene, hiddenGene: panda.extra.HiddenGene },
    chests: chests.map(c => ({ pos: c.pos, lootTable: c.nbt.LootTable })),
    materialBarrel: { pos: [10, 1, 9], contents: counts },
    brewingStands, prefilled: containers.length,
  };
}

function checkStructureChain(jar) {
  const json = p => JSON.parse(jar.read(p + '.json'));
  const digest = p => sha(jar.read(p));
  const sets = ['plains', 'savanna', 'taiga'].map(biome => {
    const set = json(`data/${NS}/worldgen/structure_set/clown_caravan_${biome}`);
    const structure = json(`data/${NS}/worldgen/structure/clown_caravan_${biome}`);
    const pool = json(`data/${NS}/worldgen/template_pool/clown_caravan_${biome}`);
    assert.deepEqual(set.structures, [{ structure: `${NS}:clown_caravan_${biome}`, weight: 1 }]);
    const [spacing, separation, salt] = {
      plains: [120, 8, 809257424], savanna: [90, 10, 966731024], taiga: [80, 8, 1703928760],
    }[biome];
    assert.deepEqual(set.placement, {type: 'minecraft:random_spread', spacing, separation, salt});
    assert.equal(pool.name, structure.start_pool);
    assert.equal(pool.elements[0].weight, 1);
    assert.equal(structure.type, 'minecraft:jigsaw');
    assert.equal(structure.start_pool, `${NS}:clown_caravan_${biome}`);
    assert.equal(structure.project_start_to_heightmap, 'WORLD_SURFACE');
    assert.deepEqual(structure.spawn_overrides, {});
    assert.equal(structure.terrain_adaptation, 'beard_thin');
    assert.equal(pool.fallback, 'minecraft:empty');
    assert.equal(pool.elements.length, 1);
    const elem = pool.elements[0].element;
    assert.equal(elem.element_type, 'minecraft:single_pool_element');
    assert.equal(elem.location, `${NS}:clown_caravan`, 'All three biome variants share one template');
    assert.equal(elem.projection, 'rigid');
    assert.deepEqual(elem.processors, { processors: [{ processor_type: 'minecraft:block_ignore', blocks: [{ Name: 'minecraft:structure_block' }] }] });
    return {
      set: `${NS}:clown_caravan_${biome}`,
      placement: set.placement, startPool: structure.start_pool,
      setSha256: digest('data/' + NS + '/worldgen/structure_set/clown_caravan_' + biome + '.json'),
      biomes: structure.biomes,
      heightmap: structure.project_start_to_heightmap,
      template: elem.location,
      structureSha256: digest(`data/${NS}/worldgen/structure/clown_caravan_${biome}.json`),
      poolSha256: digest(`data/${NS}/worldgen/template_pool/clown_caravan_${biome}.json`),
    };
  });
  const templates = new Set(sets.map(s => s.template));
  assert.equal(templates.size, 1, 'Single shared template across plains/savanna/taiga');
  const biomes = sets.map(s => s.biomes);
  assert.deepEqual(biomes, ['plains', '#is_savanna', '#is_taiga']);
  return { sets, sharedTemplate: [...templates][0] };
}

function checkLootTables(jar) {
  const shater = JSON.parse(jar.read('data/minecraft/loot_tables/chests/shater.json'));
  assert.equal(shater.type, 'minecraft:chest');
  assert.equal(shater.pools.length, 1);
  const [{ rolls, bonus_rolls, entries }] = shater.pools;
  const weights = Object.fromEntries(entries.map(e => [e.name, e.weight ?? 1]));
  const names = Object.keys(weights);
  // 候选成长材料与高风险条目必须在场（结论依赖真实权重，而非猜测）。
  for (const n of [NS + ':pieceofdarkmetal', NS + ':dark_upgrade', NS + ':transmuting_elixir',
    NS + ':monster_skin', NS + ':intoxicating_decoction', NS + ':intoxicating_dagger',
    NS + ':killer_rabbit_ears_helmet']) assert.ok(names.includes(n), 'shater must contain ' + n);
  assert.equal(weights[NS + ':pieceofdarkmetal'], 7);
  assert.equal(weights[NS + ':dark_upgrade'], 4);
  assert.equal(weights[NS + ':transmuting_elixir'], 1);
  assert.equal(weights[NS + ':intoxicating_dagger'], 1);
  assert.equal(weights[NS + ':monster_skin'], 17);

  assert.equal(entries.length, 32);
  assert.equal(names.length, entries.length);
  assert.deepEqual(rolls, {min: 3, max: 6});
  assert.deepEqual(bonus_rolls, {min: 0, max: 2});
  const totalWeight = Object.values(weights).reduce((a, b) => a + b, 0);
  assert.equal(totalWeight, 667);
  const enchant = entries.find(e => e.name === NS + ':intoxicating_dagger').functions[1];
  assert.deepEqual(enchant, {function: 'enchant_with_levels', treasure: true, levels: {min: 25, max: 35}});
  const entityRegular = JSON.parse(jar.read(`data/${NS}/loot_tables/entities/zombie_clown.json`));
  const entityNotDespawn = JSON.parse(jar.read(`data/${NS}/loot_tables/entities/zombie_clown_not_despawn.json`));
  assert.deepEqual(entityRegular, { ...entityNotDespawn, random_sequence: `${NS}:entities/zombie_clown` });
  const poolNames = entityNotDespawn.pools.flatMap(p => p.entries.map(e => e.name));
  assert.deepEqual(poolNames, ['minecraft:rotten_flesh', NS + ':intoxicating_decoction', NS + ':intoxicating_dagger',
    'minecraft:poisonous_potato', NS + ':stimulating_decoction']);

  assert.equal(entityNotDespawn.random_sequence, NS + ':entities/zombie_clown_not_despawn');
  const pools = entityNotDespawn.pools;
  assert.deepEqual(pools.map(p => p.rolls), [1, {min: 1, max: 2}]);
  const drops = pools.flatMap(p => p.entries.map(e => [e.weight, e.functions[0].count.min, e.functions[0].count.max]));
  assert.deepEqual(drops, [[100,2,4], [100,1,2], [1,1,1], [9,1,1], [60,1,2]]);
  const adv = JSON.parse(jar.read('data/' + NS + '/advancements/lifeturnedouttobeacomedy.json'));
  assert.deepEqual(Object.values(adv.criteria), [{trigger: 'minecraft:impossible'}]);
  assert.equal(adv.rewards.experience, 5);
  const bio = JSON.parse(jar.read(`data/${NS}/forge/biome_modifier/zombie_clown_biome_modifier.json`));
  assert.equal(bio.type, 'forge:add_spawns');
  assert.equal(bio.spawners.type, `${NS}:zombie_clown`);
  assert.equal(bio.spawners.weight, 8);

  return {
    shater: { rolls, bonus_rolls, entries: entries.length, totalWeight, weights, enchant },
    entityLoot: { poolsIdentical: true, distinctSequences: true, entries: poolNames, drops, advancementXP: adv.rewards.experience },
    biomeModifier: bio,
  };
}

function checkClown(api) {
  // 属性（官方映射：MAX_HEALTH=f_22276_, ARMOR=f_22284_, ATTACK_DAMAGE=f_22281_）。
  for (const [cls, max, attack, xp] of [[NOT_DESPAWN, 60, 5, 20], [REGULAR, 35, 3, 12]]) {
    const name = cls.split('.').pop();
    ordered(api.code(cls, 'createAttributes'), 'Attributes.f_22279_:', 'double 0.21d',
      'Attributes.f_22276_:', 'double ' + max + '.0d', 'Attributes.f_22284_:', 'double 4.0d',
      'Attributes.f_22281_:', 'double ' + attack + '.0d', 'Attributes.f_22277_:', 'double 25.0d',
      'Attributes.f_22278_:', 'double 0.5d', 'Attributes.f_22282_:', 'double 0.4d');
    ordered(api.code(cls, name), new RegExp('bipush\\s+' + xp + '$'), 'Field f_21364_:I',
      'iconst_0', 'm_21557_:(Z)V', 'float 0.6f', 'm_274367_:(F)V');
    api.in(cls, null, 'm_21530_:()V', cls === NOT_DESPAWN ? 1 : 0);
    ordered(api.code(cls, 'm_6336_'), 'MobType.f_21641_:', 'areturn');
    // 先走受击回调，再根据直接伤害源和伤害类型返回 false。
    ordered(api.code(cls, 'm_6469_'), 'ZombieClownPriRanieniiSushchnostiProcedure.execute:',
      'DamageSource.m_7640_:', 'projectile/ThrownPotion', /ifne\s+24$/,
      'DamageSource.m_7640_:', 'entity/AreaEffectCloud', /ifeq\s+26$/, /24: iconst_0/, 'ireturn',
      'DamageTypes.f_268722_:', 'DamageSource.m_276093_:', /ifeq\s+38$/, 'iconst_0', 'ireturn',
      'Monster.m_6469_:');
    ordered(api.code(cls, 'm_6075_'), 'Monster.m_6075_:',
      'DecrepitSkeletonPriObnovlieniiTaktaSushchnostiProcedure.execute:', 'm_6210_:');
    ordered(api.code(cls, 'm_6153_'), 'Field f_20919_:', 'iconst_1', 'iadd', /putfield.*f_20919_:/,
      /bipush\s+20$/, /if_icmpne\s+49$/, 'RemovalReason.KILLED:', 'm_142687_:', 'm_21226_:',
      'ZombieClownDeathTimeIsReachedProcedure.execute:');
  }
  ordered(api.code(NOT_DESPAWN, 'm_6785_'), 'iconst_0', 'ireturn');
  ordered(api.code(NOT_DESPAWN, 'm_8099_'),
    'f_21345_:', 'iconst_1', 'ZombieClownNotDespawnEntity$1', 'double 1.1d',
    'f_21346_:', 'iconst_2', 'NearestAttackableTargetGoal', 'entity/player/Player',
    'f_21346_:', 'iconst_3', 'HurtByTargetGoal', 'f_21345_:', 'iconst_4', 'ZombieClownNotDespawnEntity$2',
    'f_21345_:', 'iconst_5', 'RandomStrollGoal', 'f_21345_:', /bipush\s+6$/, 'RandomLookAroundGoal',
    'f_21346_:', /bipush\s+7$/, 'NearestAttackableTargetGoal', 'entity/npc/Villager');
  ordered(api.code(NOT_DESPAWN, 'm_7472_'), 'Monster.m_7472_:', 'Items.f_42583_:', 'm_19983_:');
  api.definesNone(NOT_DESPAWN, /^m_6667_$/);
  api.definesNone(NOT_DESPAWN, /^m_21527_$/);
  api.definesNone(NOT_DESPAWN, /^lambda\$init\$0$/);
  // 普通变体对照：覆盖 die（成就回调）、有自然生成谓词、无 removeWhenFarAway / 无 dropCustomDeathLoot。
  ordered(api.code(REGULAR, 'm_6667_'), 'Monster.m_6667_:', 'DamageSource.m_7639_:', 'ZombieClownPriGibieliSushchnostiProcedure.execute:');
  api.in(REGULAR, 'lambda$init$0', 'ZombieClownNaturalSpavnProcedure.execute:', 1);
  api.definesNone(REGULAR, /^m_6785_$/);
  api.definesNone(REGULAR, /^m_7472_$/);
  // 两个自定义目标类。
  assert.ok(api.sig(MELEE_GOAL, 'm_6639_'), 'Melee reach goal present');
  ordered(api.code(SUN_GOAL, 'm_8036_'), 'RestrictSunGoal.m_8036_:', /ifeq\s+59$/,
    'RainPProcedure.execute:', /ifeq\s+59$/, 'iconst_1', /59: iconst_0/);
  return {
    common: { armor: 4, movementSpeed: 0.21, followRange: 25, knockbackResistance: 0.5,
      attackKnockback: 0.4, stepHeight: 0.6, mobType: 'UNDEAD', deathTriggerTick: 20 },
    notDespawn: { maxHealth: 60, attackDamage: 5, xpReward: 20, persistenceRequired: true,
      removeWhenFarAway: false, customDropAttempt: 'minecraft:rotten_flesh', dieCallback: false,
      goals: {1: 'melee', 4: 'restrict_sun', 5: 'random_stroll', 6: 'random_look_around'},
      targets: {2: 'player', 3: 'hurt_by_target', 7: 'villager'} },
    regular: { maxHealth: 35, attackDamage: 3, xpReward: 12, naturalSpawnPredicate: true,
      dieCallback: true, noCustomDropOverride: true },
  };
}

function checkProcedures(api) {
  ordered(api.code(ATAC, 'onEntityAttacked'), 'LivingAttackEvent.getEntity:', 'LivingAttackEvent.getSource:',
    'DamageSource.m_7639_:', 'execute:');
  ordered(api.code(ATAC, 'execute'),
    /11: aload\s+9$/, 'ZombieClownEntity', /ifne\s+27$/, /aload\s+9$/, 'ZombieClownNotDespawnEntity', /ifeq\s+362$/,
    /27: aload\s+8$/, 'entity/player/Player', /ifne\s+51$/, /aload\s+8$/, 'entity/monster/Monster',
    /ifne\s+51$/, /aload\s+8$/, 'world/entity/Mob', /ifeq\s+362$/,
    'm_21254_:', /ifne\s+362$/, 'INTOXICATION:', 'm_21023_:', /ifne\s+362$/,
    /114: aload\s+8$/, /astore\s+12$/, 'm_5776_:', /ifne\s+158$/, /132: aload\s+12$/,
    'INTOXICATION:', /sipush\s+220$/, 'iconst_0', 'm_7292_:');
  ordered(api.code(INTOX_EFFECT, 'm_6385_'), 'IntoxicationKoghdaEffiektNachatprimienienProcedure.execute:');
  ordered(api.code(INTOX, 'execute'),
    'MobEffects.f_19610_:', /bipush\s+30$/, 'iconst_0', 'm_7292_:',
    'MobEffects.f_19614_:', /bipush\s+60$/, 'iconst_1', 'm_7292_:',
    'MobEffects.f_19604_:', 'INTOXICATION:', 'm_19557_:', 'iconst_0', 'iconst_4', 'm_7292_:');

  // ifgt 跳过严格大于阈值的情况，等于阈值也会尝试施加。取的是父类扣血前的值。
  ordered(api.code(HURT, 'execute'),
    'm_21223_:', 'm_21233_:', 'float 10.0f', 'fsub', 'fcmpg', /ifgt\s+140$/,
    'STIMULATION:', 'm_21023_:', /ifne\s+140$/, 'm_6060_:', /ifne\s+140$/, 'm_5776_:', /ifne\s+140$/,
    'STIMULATINGSURGE:', /bipush\s+20$/, 'iconst_0', 'm_7292_:');
  ordered(api.code(SURGE_EFFECT, 'm_6385_'), 'StimulatingsurgePriNalozhieniiEffiektaProcedure.execute:');
  ordered(api.code(SURGE, 'execute'),
    'double 3.5d', 'AABB.m_82400_:', 'LevelAccessor.m_6443_:', /instanceof.*\/Monster$/, /ifeq\s+273$/,
    /219: aload\s+11$/, 'entity/LivingEntity', /227: aload\s+11$/, /astore\s+12$/,
    'm_5776_:', /ifne\s+273$/, /245: aload\s+12$/, 'STIMULATION:', /sipush\s+400$/, 'iconst_0', 'm_7292_:');

  ordered(api.code(STIM, 'StimulationMobEffect'),
    'Attributes.f_22279_:', 'double 0.25d', 'Operation.MULTIPLY_BASE:', 'm_19472_:',
    'Attributes.f_22283_:', 'double 0.25d', 'Operation.MULTIPLY_BASE:', 'm_19472_:');
  ordered(api.code(STIM, 'm_6385_'), 'StimulationPriNalozhieniiEffiektaProcedure.execute:');
  ordered(api.code(STIM_START, 'execute'), 'MobEffects.f_19597_:', 'm_21195_:');

  ordered(api.code(DEATH_ADV, 'execute'), 'entity/player/Player', 'ServerPlayer',
    'String born_in_chaos_v1:lifeturnedouttobeacomedy', 'm_8193_:', /ifne\s+164$/, 'm_135988_:');
  ordered(api.code(DEATH_TIME, 'execute'),
    'MAGGOTS_APPEARANCE:', 'm_46207_:', 'iconst_1', /if_icmpne\s+653$/,
    'Math.random:', 'double 0.25d', /ifge\s+653$/,
    ...[151, 273, 395].flatMap(end => ['MAGGOT:', 'MOB_SUMMONED:', 'EntityType.m_262496_:',
      new RegExp('ifnull\\s+' + end + '$')]));
  api.in(DEATH_TIME, 'execute', 'Math.random:', 1);
  for (const key of ['MAGGOT:', 'MOB_SUMMONED:', 'EntityType.m_262496_:']) api.in(DEATH_TIME, 'execute', key, 3);

  ordered(api.code(NATURAL, 'execute'),
    'ZOMBIECLOWNSPAWN:', 'm_46207_:', /if_icmpne\s+280$/, 'dconst_1', 'dadd', 'm_46861_:', /ifeq\s+56$/,
    'm_46803_:', 'iconst_4', /if_icmple\s+90$/, 'm_46861_:', /ifne\s+280$/, 'm_46803_:', /ifgt\s+280$/,
    'String deep_dark', /ifne\s+280$/, 'String mushroom_fields', /ifne\s+280$/,
    'String minecraft:is_overworld', /ifne\s+222$/, 'String terralith:all_terralith_biomes', /ifeq\s+280$/,
    'Level.f_46428_:', 'Level.f_46428_:', /if_acmpne\s+280$/, 'iconst_1', 'iconst_0');
  ordered(api.code(SUN_BURN, 'execute'),
    'dload_3', 'dconst_1', 'dadd', 'm_46861_:', /ifeq\s+117$/, 'm_46461_:', /ifeq\s+104$/,
    'm_6533_:', /ifne\s+104$/, 'm_6534_:', /ifne\s+104$/, 'm_20071_:', /ifne\s+104$/,
    'm_6060_:', /ifne\s+104$/, 'm_5776_:', /ifne\s+104$/, 'iconst_5', 'm_20254_:',
    'm_20071_:', /ifeq\s+117$/, 'm_20095_:');
  ordered(api.code(RAIN, 'execute'), 'm_6534_:', /ifne\s+28$/, 'm_6533_:', /ifeq\s+30$/,
    'iconst_0', 'ireturn', 'iconst_1', 'ireturn');

  ordered(api.code(CART, 'm_6225_'), 'SpawnStructuresClownCartPriShchielchkiePravoiKnopkoiMyshiNaBlokieProcedure.execute:');
  ordered(api.code(PLACE, 'execute'), 'ServerLevel', 'String born_in_chaos_v1', 'String clown_caravan',
    'm_230359_:', 'iconst_0', 'm_74392_:', 'iconst_3', 'm_230328_:', 'pop', 'm_21205_:', 'm_41720_:', /bipush\s+25$/, 'm_41524_:');
  api.in(PLACE, 'execute', 'ItemStack.m_41774_:', 0);
  api.in(CART, 'm_6225_', 'ItemStack.m_41774_:', 0);
  return {
    attack: {event: 'LivingAttackEvent', victims: ['Player', 'Monster', 'Mob'], effect: NS + ':intoxication',
      ticks: 220, skipIfBlockingOrIntoxicated: true, effectAttempts: ['blindness:30:0','poison:60:1','confusion:remaining:4']},
    hurt: {threshold: 'health <= maxHealth - 10', beforeDamage: true, effect: NS + ':stimulatingsurge',
      ticks: 20, skipIfOnFireOrStimulatedOrClient: true,
      area: {expandAABB: 3.5, type: 'Monster', effect: NS + ':stimulation', ticks: 400,
        multiplyBase: {movementSpeed: 0.25, attackSpeed: 0.25}, removeSlownessAttempt: true}},
    death: {advancementCallback: 'regular only', maggots: {gamerule: 'MAGGOTS_APPEARANCE', singleRoll: 0.25,
      attempts: 3, spawnType: 'MOB_SUMMONED'}},
    naturalSpawn: {variant: 'regular', gamerule: 'ZOMBIECLOWNSPAWN', excluded: ['deep_dark','mushroom_fields'],
      skyBrightnessMax: 4, otherBrightnessMax: 0, dimensionCheck: 'overworld'},
    sunBurn: {setSecondsOnFire: 5, requiresClearDayAndSky: true, wetClearUnderSkyCheck: true},
    cartItem: {ignoreEntities: false, cooldownTicks: 25, survivalAccess: 'unverified'},
  };
}

function checkForge(srg) {
  ordered(srg.code(FORGE_MOB, 'm_21527_'), 'm_46461_:');
  for (const cls of [FORGE_MOB, MONSTER]) srg.in(cls, 'm_8107_', 'm_21527_:', 0);
  ordered(srg.code(FORGE_SUN_GOAL, 'm_8036_'), 'm_46461_:', /ifeq\s+43$/, 'EquipmentSlot.HEAD:',
    'm_41619_:', /ifeq\s+43$/, 'GoalUtils.m_26894_:', /ifeq\s+43$/);
  ordered(srg.code(LEVEL, 'm_46461_'), 'DimensionType.m_63967_:', /ifne\s+22$/, 'f_46425_:',
    'iconst_4', /if_icmpge\s+22$/, 'iconst_1', 'iconst_0');
  ordered(srg.code(LOOT, 'm_79053_'), 'NumberProvider.m_142683_:', 'NumberProvider.m_142688_:',
    'LootContext.m_78945_:', 'fmul', 'Mth.m_14143_:', 'iadd');
  return {fixedTimePreventsDay: true, restrictSunGoalChecksDay: true, bonusRolls: 'floor(bonus * luck)'};
}

function checkPocket(jar, typeId = 'dimdoors:pocket') {
  const dimension = JSON.parse(jar.read('data/dimdoors/dimension/dungeon_pockets.json'));
  assert.equal(dimension.type, typeId);
  const [ns, name] = typeId.split(':');
  const type = JSON.parse(jar.read('data/' + ns + '/dimension_type/' + name + '.json'));
  assert.equal(type.fixed_time, 6000);
  assert.equal(type.has_skylight, true);
  return {type: dimension.type, fixedTime: type.fixed_time, skylight: type.has_skylight};
}

function bridgeSources() {
  const root = path.join(__dirname, '..', 'bridge', 'src', 'main');
  const java = name => fs.readFileSync(path.join(root, 'java', 'dev', 'expedition', 'bridge', name + '.java'), 'utf8')
    .replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g, '').replace(/\s+/g, '');
  return {
    pilot: java('domain/BicPilot'),
    layout: java('content/wda/CaravanLayout'),
    build: java('content/wda/WdaBuildJob'), surge: java('portal/CaravanSurge'),
    probe: java('content/wda/CaravanProbe'),
    route: java('content/wda/CaravanRoute'),
    population: java('domain/PocketPopulation'), guard: java('portal/InstanceSpawnGuard'),
    summons: java('portal/TowerSummons'),
  };
}

function checkBridge(src) {
  // 固定门与目标（只读，不验证生成结果）。
  assert.ok(src.pilot.includes('CARAVAN("bic_caravan_i",1,"clown_caravan_plains","clown_caravan")'));
  assert.ok(src.pilot.includes('this.target="born_in_chaos_v1:"+structure'));
  assert.ok(src.pilot.includes('newDungeonSpec(id,DungeonSpec.Provider.BIC,target,Set.of(tier),1,ENVIRONMENT,1)'));
  for (const [pos,id] of [['4,3,12',NS + ':zombie_clown_not_despawn'], ['7,1,5','minecraft:zombie_horse'],
    ['7,1,7','minecraft:zombie_horse'], ['24,3,15','minecraft:panda'], ['6,4,11','minecraft:item_frame']]) {
    assert.ok(src.layout.includes('newSpawn(block(' + pos + '),"' + id + '")'));
  }
  assert.ok(src.layout.includes('returnmatchesEntities(actual,id->true);'));
  assert.ok(src.layout.includes('expected.stream().filter(s->keep.test(s.id())).collect(java.util.stream.Collectors.toSet())'));
  assert.ok(src.layout.includes('actual.size()==retained.size()&&retained.equals(newHashSet<>(actual))'));
  assert.ok(src.build.includes('caravan.matchesEntities(bicInhabitants,keepType)'));
  assert.ok(src.build.includes('CaravanSurge.bind(clown,portal,true,1)'));
  assert.ok(src.build.includes('CaravanSurge.bind(mob,portal,false,'));
  for(const part of ['member(state,owner.id(),leader.getUUID(),true)',
    'member(m.getPersistentData().getCompound(KEY),owner.id(),m.getUUID(),false)',
    'InstanceSpawnGuard.ownerAt(level,m.blockPosition())==owner','allies(tier,cfg.retainedCost())'])
    assert.ok(src.surge.includes(part),part);
  // 探针验证原箱表名，不能据此推断重载或重建行为。
  assert.ok(src.probe.includes('"minecraft:chests/shater".equals(chest.saveWithoutMetadata().getString("LootTable"))'));

  // 核对两处原箱的路线目标。
  assert.ok(src.route.includes('cart.at(23,1,8)') && src.route.includes('cart.at(4,3,11)'));
  assert.ok(src.population.includes('Set.of(IMP,"born_in_chaos_v1:maggot")'));
  assert.ok(src.summons.includes('mob.getSpawnType()==MobSpawnType.MOB_SUMMONED'));
  for (const part of ['!TowerSummons.summoned(mob)', 'PocketPopulation.managedChild(id,true)',
    'ownerAt(level,mob.blockPosition())', 'booleanconfigured=roster.filtersPocket(tier,door,content)',
    'if(!configured&&!DarkSite.selected(portal))return;',
    'varcount=PocketCensus.get(level,portal).count(id);',
    'DarkSite.selected(portal)&&count.summons()>=DarkSite.summons(tier)?Vote.SUMMON_CAP',
    'configured?PocketPopulation.limit(count,roster.capsFor(door,content),tier,id,true):Vote.ALLOW',
    'if(decision!=Vote.ALLOW&&decision!=Vote.PRIOR_DENIAL)event.setCanceled(true)']) assert.ok(src.guard.includes(part), part);
  return {
    gate: 'bic_caravan_i', tier: 1, target: 'born_in_chaos_v1:clown_caravan_plains', template: 'born_in_chaos_v1:clown_caravan',
    checksLayoutAndChestKeys: true, conditionalSummonCapPath: true,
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
    tallTestPack: checkPocket({read: p => fs.readFileSync(path.join(tall, p))}, 'expedition_bridge:tall_exploration'),
  };
  const structure = checkStructureChain(jar);
  const templateFile = `data/${NS}/structures/clown_caravan.nbt`;
  const template = checkTemplate(readNbt(jar.read(templateFile)));
  const loot = checkLootTables(jar);

  const bic = inspect(bicFile, BIC_CLASSES);
  const clown = checkClown(bic);
  const procedures = checkProcedures(bic);

  const srg = inspect(srgFile, FORGE_CLASSES);
  const forge = checkForge(srg);

  const bridge = checkBridge(bridgeSources());

  return {
    schema: 3,
    title: 'BiC 1.7.5 马戏商队（clown_caravan）离线兼容审查',
    date: '2026-12-16',
    scope: 'offline, original resources + NBT + javap + bridge source, no live world',
    sources: [
      { file: ddPin.file, sha256: dd.sha256, role: '地牢口袋默认维度类型' },
      { file: pin.file, sha256: jar.sha256, role: '锁定审查原件（work/mod-audit/manifest.json 指纹）' },
      { file: 'forge-1.20.1-47.4.10-srg.jar', sha256: srgJar.sha256, role: '昼夜、寻路与幸运奖励语义' },
    ],
    fingerprints: {
      template: sha(jar.read(templateFile)),
      shaterLoot: sha(jar.read('data/minecraft/loot_tables/chests/shater.json')),
      entityLootNotDespawn: sha(jar.read(`data/${NS}/loot_tables/entities/zombie_clown_not_despawn.json`)),
      classes: Object.fromEntries(BIC_CLASSES.map(n => [n, sha(jar.read(n.replaceAll('.', '/') + '.class'))])),
    },
    structureChain: structure,
    template: { ...template, sha256: sha(jar.read(templateFile)) },
    loot,
    clown,
    procedures,
    forge, pocket,
    bridge,
    bytecodeReference: { srg: SRG },
    risks: [
      {id: 'R1', area: '一级威胁', text: '常驻变体模板生命 35，基础上限 60，扣血前已满足阈值。检查受击群体强化、攻击附效及低级难度。'},
      {id: 'R2', area: '资源', text: '分开核算原箱、预装容器、展示框和死亡掉落。成长材料先对名单，重入与重建另测。'},
      {id: 'R3', area: '昼夜', text: '按默认固定时间与原版 isDay 判断，口袋内不会走这条白昼点燃路径。'},
      {id: 'R4', area: '死亡', text: '召唤尝试受规则、单次概率、实体生成及桥接条件影响，需独立统计。'},
      {id: 'R5', area: '受击', text: '直接药水、区域云和溺水伤害分支返回 false，不等于效果免疫。'},
      {id: 'R6', area: '重复放置', text: '独立物品路径可请求放置带实体的模板，生存可得性和外部限制待审。'},
    ],
    pending: [
      '固定门实测放置、寻路、返回和耗时', '模板读入血量、群体强化、攻击附效、死亡召唤与上限',
      '原箱与预装物品取用、重入重启和多人一致性', '重建窗口、结构物品来源和跨级名单核对',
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
  console.log('caravan review ok | sets:', result.structureChain.sets.length, '| entities:', result.template.entities.reduce((sum, e) => sum + e.n, 0),
    '| shater entries:', result.loot.shater.entries, '| risks:', result.risks.length);
}

module.exports = { checkPocket, BIC_CLASSES, FORGE_CLASSES, scan, sources, bridgeSources, checkBridge, checkTemplate, checkStructureChain, checkLootTables, checkClown, checkProcedures, checkForge, SRG, REPORT };
