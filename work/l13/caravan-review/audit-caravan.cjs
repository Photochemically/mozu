// Born in Chaos 1.7.5 马戏商队（clown_caravan）离线兼容审查：只读核对锁定原件。
// 追踪：结构集 → 结构 → 模板池 → 实际 NBT；小丑两个变体的属性/目标/受击/攻击/死亡/白昼燃烧/持久化；
// 两个 minecraft:chests/shater 箱子与 19 个预装容器；桥接只读对照（不重填容器、不新增预算怪）。
//
// 运行（在仓库根目录）：
//   MOZU_BIC_JAR=<清单锁定的 born_in_chaos_[Forge]1.20.1_1.7.5.jar> \
//     node work/l13/caravan-review/audit-caravan.cjs              # 与已提交证据逐字段比对
//   ... 同上 ... --write                                           # 重建本目录证据
// Forge 语义原件默认取仓库内 gradle-cache（相对路径），可另指定 MOZU_FORGE_SRG_JAR。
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

// SRG 名称已经对照项目 1.20.1 official-to-SRG 映射核对（见正文 REPORT.md）。
const SRG = {
  // 方法
  'm_8097_': 'defineSynchedData', 'm_8099_': 'registerGoals', 'm_6336_': 'getMobType',
  'm_6785_': 'removeWhenFarAway', 'm_7472_': 'dropCustomDeathLoot', 'm_6469_': 'hurt',
  'm_6075_': 'baseTick', 'm_6153_': 'tickDeath', 'm_6667_': 'die',
  'm_7380_': 'addAdditionalSaveData', 'm_7378_': 'readAdditionalSaveData',
  'm_19983_': 'spawnAtLocation', 'm_21226_': 'dropExperience', 'm_20254_': 'setSecondsOnFire',
  'm_20095_': 'clearFire', 'm_20071_': 'isInWater', 'm_6060_': 'isOnFire',
  'm_7292_': 'addEffect', 'm_21023_': 'hasEffect', 'm_21254_': 'isBlocking',
  'm_21223_': 'getHealth', 'm_21233_': 'getMaxHealth', 'm_21530_': 'setPersistenceRequired',
  'm_21557_': 'setNoAi', 'm_274367_': 'setMaxUpStep', 'm_6210_': 'refreshDimensions',
  'm_142687_': 'Entity.remove(RemovalReason)', 'm_7639_': 'DamageSource.getEntity',
  'm_7640_': 'DamageSource.getDirectEntity', 'm_46207_': 'GameRules.getBoolean',
  'm_262496_': 'EntityType.spawn', 'm_146870_': 'Entity.discard',
  'm_46461_': 'Level.isDay', 'm_46861_': 'LevelAccessor.canSeeSky', 'm_5776_': 'Level.isClientSide',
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

  const frame = entities.find(e => e.id === 'minecraft:item_frame');
  assert.deepEqual(frame.blockPos, [6, 4, 11]);
  assert.equal(frame.extra.Item.id, 'minecraft:iron_axe', 'Display frame holds an iron axe');
  assert.equal(frame.extra.Item.Count, 1);
  assert.equal(frame.extra.ItemDropChance, 1, 'Frame drops its item');
  assert.equal(frame.extra.Facing, 3);
  assert.equal(frame.extra.ItemRotation, 5);

  const clown = entities.find(e => e.id === NS + ':zombie_clown_not_despawn');
  assert.deepEqual(clown.blockPos, [4, 3, 12]);
  assert.equal(clown.extra.PersistenceRequired, 1, 'Clown is persistence-required');
  assert.equal(clown.extra.Health, 35, 'Template spawns clown below max health');
  assert.equal(clown.extra.Texture, 'zombieclown');
  assert.equal(clown.extra.HandItems.length, 2);
  assert.equal(clown.extra.ArmorItems.length, 4);
  assert.ok(clown.extra.HandItems.every(i => Object.keys(i).length === 0), 'Empty hands');
  assert.ok(clown.extra.ArmorItems.every(i => Object.keys(i).length === 0), 'Empty armor');
  assert.equal(clown.extra.Passengers, undefined, 'No clown passengers');
  assert.equal(clown.extra.Leash, undefined, 'No clown leash');

  const horses = entities.filter(e => e.id === 'minecraft:zombie_horse');
  const horsePositions = horses.map(h => h.blockPos.slice().sort((a, b) => a - b));
  assert.deepEqual(horsePositions.map(p => p.join(',')).sort(), ['1,5,7', '1,7,7']);
  for (const h of horses) {
    assert.equal(h.extra.Tame, 0, 'Zombie horse is untamed');
    assert.equal(h.extra.Saddle, undefined, 'No saddle');
    assert.equal(h.extra.Passengers, undefined, 'No horse passenger');
    assert.equal(h.extra.Leash, undefined, 'No lead attached');
    assert.equal(h.extra.Health, 15);
  }

  const panda = entities.find(e => e.id === 'minecraft:panda');
  assert.deepEqual(panda.blockPos, [24, 3, 15]);
  assert.equal(panda.extra.MainGene, 'normal');
  assert.equal(panda.extra.HiddenGene, 'brown');
  assert.equal(panda.extra.Leash, undefined, 'No panda lead');

  // 两个未开箱的 minecraft:chests/shater 箱子，其余 19 个为预装容器。
  const containers = nbt.blocks.filter(b => b.nbt && b.nbt.Items && b.nbt.Items.length);
  assert.equal(containers.length, 19, '19 prefilled containers');
  const chests = nbt.blocks.filter(b => blockOf(b) === 'minecraft:chest' && b.nbt && b.nbt.LootTable);
  assert.equal(chests.length, 2, 'Two chests');
  const chestPositions = chests.map(c => c.pos.slice().sort((a, b) => a - b));
  assert.deepEqual(chestPositions.map(p => p[0] + ':' + p[1] + ':' + p[2]).sort(), ['1:8:23', '3:4:11']);
  for (const c of chests) {
    assert.equal(c.nbt.LootTable, 'minecraft:chests/shater');
    assert.equal(c.nbt.Items, undefined, 'Chest is unopened (loot table only)');
  }

  // 关键预装材料桶：碎裂颅骨、熔骨、拴绳。
  const matBarrel = nbt.blocks.find(b => b.pos[0] === 10 && b.pos[1] === 1 && b.pos[2] === 9 && b.nbt);
  assert.ok(matBarrel, 'Material barrel at [10,1,9]');
  const counts = {};
  for (const it of matBarrel.nbt.Items) counts[it.id] = (counts[it.id] ?? 0) + it.Count;
  assert.equal(counts[NS + ':shattered_skull'], 1, 'shattered_skull x1');
  assert.equal(counts[NS + ':fused_bone'], 4, 'fused_bone x4');
  assert.equal(counts['minecraft:lead'], 1, 'lead x1');

  // 两个酿造台各含一种汤剂（成长材料）。
  const stands = nbt.blocks.filter(b => blockOf(b) === 'minecraft:brewing_stand' && b.nbt && b.nbt.Items);
  assert.equal(stands.length, 2, 'Two brewing stands');
  const decoctions = stands.flatMap(s => s.nbt.Items.map(i => i.id)).filter(id => id.startsWith(NS + ':'));
  assert.deepEqual(decoctions.sort(), [NS + ':intoxicating_decoction', NS + ':stimulating_decoction']);

  return {
    size: nbt.size, blocks: nbt.blocks.length, paletteSize: nbt.palette.length,
    entities: Object.entries(byId).map(([id, n]) => ({ id, n })),
    frame: { blockPos: frame.blockPos, item: frame.extra.Item.id, itemDropChance: frame.extra.ItemDropChance },
    clown: { blockPos: clown.blockPos, health: clown.extra.Health, persistenceRequired: clown.extra.PersistenceRequired, texture: clown.extra.Texture },
    horses: horses.map(h => ({ blockPos: h.blockPos, tame: h.extra.Tame, health: h.extra.Health })),
    panda: { blockPos: panda.blockPos, mainGene: panda.extra.MainGene, hiddenGene: panda.extra.HiddenGene },
    chests: chests.map(c => ({ pos: c.pos, lootTable: c.nbt.LootTable })),
    materialBarrel: { pos: [10, 1, 9], contents: counts },
    brewingStands: stands.map(s => s.nbt.Items.map(i => i.id)),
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
  return { sets, sharedTemplate: [...templates][0], configDiff: 'structure biomes + pool name only', contentDiff: 'none' };
}

function checkLootTables(jar) {
  const shater = JSON.parse(jar.read('data/minecraft/loot_tables/chests/shater.json'));
  assert.equal(shater.type, 'minecraft:chest');
  assert.equal(shater.pools.length, 1);
  const [{ rolls, bonus_rolls, entries }] = shater.pools;
  const weights = Object.fromEntries(entries.map(e => [e.name, e.weight ?? 1]));
  const names = Object.keys(weights);
  // 跨级成长材料与高风险条目必须在场（结论依赖真实权重，而非猜测）。
  for (const n of [NS + ':pieceofdarkmetal', NS + ':dark_upgrade', NS + ':transmuting_elixir',
    NS + ':monster_skin', NS + ':intoxicating_decoction', NS + ':intoxicating_dagger',
    NS + ':killer_rabbit_ears_helmet']) assert.ok(names.includes(n), 'shater must contain ' + n);
  assert.equal(weights[NS + ':pieceofdarkmetal'], 7);
  assert.equal(weights[NS + ':dark_upgrade'], 4);
  assert.equal(weights[NS + ':transmuting_elixir'], 1);
  assert.equal(weights[NS + ':intoxicating_dagger'], 1);
  assert.equal(weights[NS + ':monster_skin'], 17);

  const entityRegular = JSON.parse(jar.read(`data/${NS}/loot_tables/entities/zombie_clown.json`));
  const entityNotDespawn = JSON.parse(jar.read(`data/${NS}/loot_tables/entities/zombie_clown_not_despawn.json`));
  assert.deepEqual(entityRegular, { ...entityNotDespawn, random_sequence: `${NS}:entities/zombie_clown` });
  const poolNames = entityNotDespawn.pools.flatMap(p => p.entries.map(e => e.name));
  assert.deepEqual(poolNames, ['minecraft:rotten_flesh', NS + ':intoxicating_decoction', NS + ':intoxicating_dagger',
    'minecraft:poisonous_potato', NS + ':stimulating_decoction']);

  const bio = JSON.parse(jar.read(`data/${NS}/forge/biome_modifier/zombie_clown_biome_modifier.json`));
  assert.equal(bio.type, 'forge:add_spawns');
  assert.equal(bio.spawners.type, `${NS}:zombie_clown`);
  assert.equal(bio.spawners.weight, 8);

  return {
    shater: { rolls, bonus_rolls, entries: entries.length, totalWeight: Object.values(weights).reduce((a, b) => a + b, 0), weights },
    entityLoot: { bothVariantsIdentical: true, entries: poolNames },
    biomeModifier: bio,
  };
}

function checkClown(api) {
  // 属性（官方映射：MAX_HEALTH=f_22276_, ARMOR=f_22284_, ATTACK_DAMAGE=f_22281_）。
  ordered(api.code(NOT_DESPAWN, 'createAttributes'),
    'Attributes.f_22279_:', 'double 0.21d',   // MOVEMENT_SPEED 0.21
    'Attributes.f_22276_:', 'double 60.0d',   // MAX_HEALTH 60
    'Attributes.f_22284_:', 'double 4.0d',    // ARMOR 4
    'Attributes.f_22281_:', 'double 5.0d',    // ATTACK_DAMAGE 5
    'Attributes.f_22277_:', 'double 25.0d',   // FOLLOW_RANGE 25
    'Attributes.f_22278_:', 'double 0.5d',    // KNOCKBACK_RESISTANCE 0.5
    'Attributes.f_22282_:', 'double 0.4d');   // ATTACK_KNOCKBACK 0.4
  // 构造器：经验 20、开启 AI、步高 0.6、持久化（不消失）。
  api.in(NOT_DESPAWN, null, 'Field f_21364_:I', 1);
  api.in(NOT_DESPAWN, null, 'm_21557_:(Z)V', 1);   // setNoAi(false)
  api.in(NOT_DESPAWN, null, 'm_274367_:(F)V', 1);  // setMaxUpStep(0.6f)
  api.in(NOT_DESPAWN, null, 'm_21530_:()V', 1);    // setPersistenceRequired()
  // 亡灵 + 不因距离消失。
  ordered(api.code(NOT_DESPAWN, 'm_6336_'), 'MobType.f_21641_:', 'areturn');
  ordered(api.code(NOT_DESPAWN, 'm_6785_'), 'iconst_0', 'ireturn');
  // 目标：近战（$1）、遮阳（$2）、玩家/村民、受伤反击、闲逛、环顾。
  ordered(api.code(NOT_DESPAWN, 'm_8099_'),
    'ZombieClownNotDespawnEntity$1', 'NearestAttackableTargetGoal', 'class net/minecraft/world/entity/player/Player',
    'HurtByTargetGoal', 'ZombieClownNotDespawnEntity$2', 'RandomStrollGoal', 'RandomLookAroundGoal',
    'NearestAttackableTargetGoal', 'class net/minecraft/world/entity/npc/Villager');
  // 受击：先低血 buff 回调，再对药水/区域云/溺水免疫，最后父类结算。
  ordered(api.code(NOT_DESPAWN, 'm_6469_'),
    'ZombieClownPriRanieniiSushchnostiProcedure.execute:',
    'class net/minecraft/world/entity/projectile/ThrownPotion',
    'class net/minecraft/world/entity/AreaEffectCloud',
    'DamageTypes.f_268722_:', 'Monster.m_6469_:');
  // 死亡战利品：父类 + 1 个腐肉（spawnAtLocation）。
  ordered(api.code(NOT_DESPAWN, 'm_7472_'), 'Monster.m_7472_:', 'Items.f_42583_:', 'm_19983_:');
  // baseTick：父类 + 白昼燃烧过程（复用 DecrepitSkeleton tick）+ refreshDimensions。
  ordered(api.code(NOT_DESPAWN, 'm_6075_'),
    'Monster.m_6075_:', 'DecrepitSkeletonPriObnovlieniiTaktaSushchnostiProcedure.execute:', 'm_6210_:');
  // tickDeath：deathTime==20 时移除 + 掉经验 + 死亡时刻过程（蛆）。
  ordered(api.code(NOT_DESPAWN, 'm_6153_'),
    'Field f_20919_:', 'iconst_1', 'iadd', /putfield.*f_20919_:/,
    /bipush\s+20$/, /if_icmpne\s+49$/,
    'RemovalReason.KILLED:', 'm_142687_:', 'm_21226_:',
    'ZombieClownDeathTimeIsReachedProcedure.execute:');
  // 反例：商队变体不覆盖 die（不授予成就）、不覆盖 isSunBurnTick（沿用 Mob 白昼判定）。
  api.definesNone(NOT_DESPAWN, /^m_6667_$/);
  api.definesNone(NOT_DESPAWN, /^m_21527_$/);
  api.definesNone(NOT_DESPAWN, /^lambda\$init\$0$/); // 无自然生成谓词
  // 普通变体对照：覆盖 die（授予成就）、有自然生成谓词、无 removeWhenFarAway / 无 dropCustomDeathLoot。
  ordered(api.code(REGULAR, 'm_6667_'), 'Monster.m_6667_:', 'DamageSource.m_7639_:', 'ZombieClownPriGibieliSushchnostiProcedure.execute:');
  api.in(REGULAR, 'lambda$init$0', 'ZombieClownNaturalSpavnProcedure.execute:', 1);
  api.definesNone(REGULAR, /^m_6785_$/);
  api.definesNone(REGULAR, /^m_7472_$/);
  // 两个自定义目标类。
  assert.ok(api.sig(MELEE_GOAL, 'm_6639_'), 'Melee reach goal present');
  ordered(api.code(SUN_GOAL, 'm_8036_'), 'RestrictSunGoal.m_8036_:', 'RainPProcedure.execute:');
  return {
    attributes: { maxHealth: 60, armor: 4, attackDamage: 5, movementSpeed: 0.21, followRange: 25, knockbackResistance: 0.5, attackKnockback: 0.4 },
    xpReward: 20, stepHeight: 0.6, mobType: 'UNDEAD', removeWhenFarAway: false, persistenceRequired: true,
    goals: ['melee($1)', 'nearest_attackable(Player)', 'hurt_by_target', 'restrict_sun($2)', 'random_stroll', 'random_look_around', 'nearest_attackable(Villager)'],
    deathLoot: { customDrop: 'minecraft:rotten_flesh x1', dropExperience: true, maggotsOnDeathTime: true },
    variants: {
      notDespawn: { grantsAdvancementOnDeath: false, naturalSpawnPredicate: false, removeWhenFarAway: false, customDeathDrop: true },
      regular: { grantsAdvancementOnDeath: true, naturalSpawnPredicate: true, removeWhenFarAway: 'default(true)', customDeathDrop: false },
    },
  };
}

function checkProcedures(api) {
  // 攻击：LivingAttackEvent 中，源是小丑、目标是玩家/怪物/Mob，且未格挡、未中毒时施加中毒 220 tick。
  ordered(api.code(ATAC, 'execute'),
    'ZombieClownEntity', 'ZombieClownNotDespawnEntity',
    'class net/minecraft/world/entity/player/Player', 'class net/minecraft/world/entity/monster/Monster', 'class net/minecraft/world/entity/Mob',
    'm_21254_:', 'INTOXICATION:', 'm_21023_:', /sipush\s+220/, 'm_7292_:');
  // 受击：生命 < 上限 - 10，且无 STIMULATION、未着火、服务端时施加 STIMULATINGSURGE 20 tick。
  ordered(api.code(HURT, 'execute'),
    'm_21223_:', 'm_21233_:', 'float 10.0f', 'fsub', 'fcmpg', 'ifgt',
    'STIMULATION:', 'm_21023_:', 'm_6060_:', 'm_5776_:',
    'STIMULATINGSURGE:', /bipush\s+20/, 'm_7292_:');
  // 死亡成就：授予击杀者 born_in_chaos_v1:lifeturnedouttobeacomedy（仅普通变体走 die）。
  ordered(api.code(DEATH_ADV, 'execute'), 'String born_in_chaos_v1:lifeturnedouttobeacomedy', 'm_8193_:', 'm_135988_:');
  // 死亡时刻：MAGGOTS_APPEARANCE 规则 + 25% 概率，至多 3 只蛆（MOB_SUMMONED）。
  ordered(api.code(DEATH_TIME, 'execute'),
    'MAGGOTS_APPEARANCE:', 'm_46207_:', 'Math.random:', 'double 0.25d',
    'MAGGOT:', 'MOB_SUMMONED:', 'm_262496_:');
  api.in(DEATH_TIME, 'execute', 'MAGGOT:', 3);
  // 自然生成谓词（仅普通变体）：规则 + 天空/光照 + 群系排除 + 主世界。
  ordered(api.code(NATURAL, 'execute'),
    'ZOMBIECLOWNSPAWN:', 'm_46207_:', 'm_46861_:', 'm_46803_:',
    'String deep_dark', 'String mushroom_fields', 'String minecraft:is_overworld');
  // 白昼燃烧过程（被商队小丑复用）：晴天可见天空时点燃 5 秒，入水熄火。
  ordered(api.code(SUN_BURN, 'execute'),
    'm_46861_:', 'm_46461_:', 'm_6533_:', 'm_6534_:',
    'm_20071_:', 'm_6060_:', 'm_5776_:',
    'iconst_5', 'm_20254_:', 'm_20095_:');
  // RainP：非雷雨且非降雨返回 true（遮阳目标仅在晴天激活）。
  ordered(api.code(RAIN, 'execute'), 'm_6534_:', 'm_6533_:');
  return {
    attack: { event: 'LivingAttackEvent', sourceIsClown: true, victimIsPlayerOrMonsterOrMob: true, effect: NS + ':intoxication', ticks: 220, skipIfBlockingOrIntoxicated: true },
    hurt: { threshold: 'health < maxHealth - 10', effect: NS + ':stimulatingsurge', ticks: 20, skipIfOnFireOrStimulatedOrClient: true },
    death: { advancement: NS + ':lifeturnedouttobeacomedy', grantedBy: 'regular variant only', maggots: { gamerule: 'MAGGOTS_APPEARANCE', chance: 0.25, count: 3, spawnType: 'MOB_SUMMONED' } },
    naturalSpawn: { gamerule: 'ZOMBIECLOWNSPAWN', biomesExcluded: ['deep_dark', 'mushroom_fields'], overworldOnly: true },
    sunBurn: { setSecondsOnFire: 5, clearsInWater: true, requiresClearDayAndSky: true, reusedProcedure: 'DecrepitSkeletonPriObnovlieniiTaktaSushchnostiProcedure' },
  };
}

function checkForge(srg) {
  // Mob.isSunBurnTick 在白昼有真实分支（返回 true），商队小丑不覆盖，故受父类白昼判定。
  ordered(srg.code(FORGE_MOB, 'm_21527_'), 'm_46461_:');
  // RestrictSunGoal.canUse 以白昼为前提（小丑 $2 再叠加晴天条件）。
  ordered(srg.code(FORGE_SUN_GOAL, 'm_8036_'), 'm_46461_:');
  return { isSunBurnTickChecksDay: true, restrictSunGoalChecksDay: true };
}

function bridgeSources() {
  const root = path.join(__dirname, '..', 'bridge', 'src', 'main');
  const java = name => fs.readFileSync(path.join(root, 'java', 'dev', 'expedition', 'bridge', name + '.java'), 'utf8')
    .replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g, '').replace(/\s+/g, '');
  return {
    pilot: java('domain/BicPilot'),
    layout: java('content/wda/CaravanLayout'),
    probe: java('content/wda/CaravanProbe'),
    route: java('content/wda/CaravanRoute'),
  };
}

function checkBridge(src) {
  // 固定门与目标（只读，不验证生成结果）。
  assert.ok(src.pilot.includes('CARAVAN("bic_caravan_i",1,"clown_caravan_plains","clown_caravan")'));
  assert.ok(src.pilot.includes('this.target="born_in_chaos_v1:"+structure'));
  // 布局核验五种实体位（小丑/两匹僵尸马/熊猫/展示框）。
  assert.ok(src.layout.includes('"born_in_chaos_v1:zombie_clown_not_despawn"') &&
    src.layout.includes('"minecraft:zombie_horse"') && src.layout.includes('"minecraft:panda"') &&
    src.layout.includes('"minecraft:item_frame"'));
  // 探针只认 LootTable 仍为 shater 的未开原箱；不重填容器。
  assert.ok(src.probe.includes('"minecraft:chests/shater".equals(chest.saveWithoutMetadata().getString("LootTable"))'));
  // 路线核对两个原箱位置与楼梯/门。
  assert.ok(src.route.includes('cart.at(23,1,8)') && src.route.includes('cart.at(4,3,11)'));
  return {
    gate: 'bic_caravan_i', tier: 1, target: 'born_in_chaos_v1:clown_caravan_plains', template: 'born_in_chaos_v1:clown_caravan',
    refillsContainers: false, addsBudgetMobs: false, verifiesEntitiesAndChests: true,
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

  const structure = checkStructureChain(jar);
  const templateFile = `data/${NS}/structures/clown_caravan.nbt`;
  const template = checkTemplate(readNbt(jar.read(templateFile)));
  const loot = checkLootTables(jar);

  const classes = [NOT_DESPAWN, REGULAR, MELEE_GOAL, SUN_GOAL, ATAC, HURT, DEATH_ADV, DEATH_TIME, NATURAL, SUN_BURN, RAIN];
  const bic = inspect(bicFile, classes);
  const clown = checkClown(bic);
  const procedures = checkProcedures(bic);

  const srg = inspect(srgFile, [FORGE_MOB, FORGE_SUN_GOAL]);
  const forge = checkForge(srg);

  const bridge = checkBridge(bridgeSources());

  return {
    schema: 2,
    title: 'BiC 1.7.5 马戏商队（clown_caravan）离线兼容审查',
    date: '2026-12-16',
    scope: 'offline, original resources + NBT + javap + bridge source, no live world',
    sources: [
      { file: pin.file, sha256: jar.sha256, role: '锁定审查原件（work/mod-audit/manifest.json 指纹）' },
      { file: 'forge-1.20.1-47.4.10-srg.jar', sha256: srgJar.sha256, role: 'Mob.isSunBurnTick / RestrictSunGoal 语义对照' },
    ],
    fingerprints: {
      template: sha(jar.read(templateFile)),
      shaterLoot: sha(jar.read('data/minecraft/loot_tables/chests/shater.json')),
      entityLootNotDespawn: sha(jar.read(`data/${NS}/loot_tables/entities/zombie_clown_not_despawn.json`)),
      classes: Object.fromEntries(classes.map(n => [n, sha(jar.read(n.replaceAll('.', '/') + '.class'))])),
    },
    structureChain: structure,
    template: { ...template, sha256: sha(jar.read(templateFile)) },
    loot,
    clown,
    procedures,
    forge,
    bridge,
    bytecodeReference: { srg: SRG },
    risks: [
      { id: 'R1', level: 'high', area: '一级门威胁', text: '商队小丑满血 60、护甲 4、攻击 5、步速 0.21、追索 25、亡灵且不消失，远超一级(樱花门)常规威胁；模板以 35 血生成，但受伤低血会触发 STIMULATINGSURGE，攻击还会施加 220 tick 中毒。' },
      { id: 'R2', level: 'high', area: '可重复获取/成长材料', text: '两个 shater 箱子 + 19 个预装容器原样进入一级门，含 pieceofdarkmetal、dark_upgrade、transmuting_elixir、monster_skin、intoxicating/stimulating_decoction、fused_bone、shattered_skull 等跨级成长材料；桥接不重填容器，但不拦原样战利品，重复进入不可重复取（宝箱首次生成不刷新），需评估低级池放行边界。' },
      { id: 'R3', level: 'medium', area: '白昼燃烧', text: '商队小丑是亡灵且复用 DecrepitSkeleton 白昼点燃过程（晴天可见天空点燃 5 秒），遮阳目标叠加晴天条件；露天摆放时可能在玩家抵达前烧死，威胁与保真受影响。' },
      { id: 'R4', level: 'medium', area: '死亡差异', text: '商队用的是 not_despawn 变体：不授予 lifeturnedouttobeacomedy 成就（普通变体才授），但死亡时刻 25% 概率召 3 只蛆（MAGGOTS_APPEARANCE 规则）。' },
      { id: 'R5', level: 'low', area: '受击免疫', text: '小丑对 ThrownPotion/AreaEffectCloud/DROWN 免疫，药水/溺伤打法无效。' },
      { id: 'R6', level: 'low', area: '乘客/拴绳', text: '模板内两匹僵尸马无鞍、无乘客、无拴绳；熊猫无拴绳；拴绳是桶内物品而非连接。' },
    ],
    pending: [
      '实际生成耗时与原生拼图在口袋内放置', '小丑白昼燃烧与遮阳的实际表现', '展示框朝向与铁斧可取',
      '两个箱子战利品实际内容与跨重载不刷新', '返回与重载后实体/容器状态', '多人同袋与崩溃窗口',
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
  console.log('caravan review ok | sets:', result.structureChain.sets.length, '| entities:', result.template.entities.length,
    '| shater entries:', result.loot.shater.entries, '| risks:', result.risks.length);
}

module.exports = { scan, sources, bridgeSources, checkBridge, checkTemplate, checkStructureChain, checkLootTables, checkClown, checkProcedures, checkForge, SRG, REPORT };
