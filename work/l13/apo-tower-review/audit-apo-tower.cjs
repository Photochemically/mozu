// Apotheosis 7.4.8 神化四塔离线复核（宝石生成、展示框与奖励重复风险）
// 运行：MOZU_APO_JAR=<锁定 JAR> node work/l13/apo-tower-review/audit-apo-tower.cjs [--write]
// JDK 17 javap + 只读资源与 NBT。默认复算并比对证据，--write 仅重建本目录 JSON。
'use strict';
const {deepStrictEqual} = require('node:assert/strict');
const {inspect} = require('../pumpkin-review/audit-pumpkin-review.cjs');
const {ordered} = require('../pumpkin-review/verify-pumpkin-paths.cjs');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { archive, readNbt } = require('../audit-lib.cjs');

// —— 锁定指纹（Apotheosis 1.20.1-7.4.8，work/mod-audit/manifest.json）——
const APO_SHA256 = '5ed8c17cf62837bb649d1054e3e4fe93c4d9bdec98fe9f332e2637a260da30da';
// —— 桥接 ApoTowerResources 内锁定的资源 SHA-256（用于交叉核对）——
const PINS = {
  processor: '469a3826ac60db394240d4652fc519bd27c9ec6da79daf5a18158f703ec66e66',
  loot: '2e7c13e6484232d420d8c38ece586f379de1df0846adaaee35bd5313e66473c8',
  template: {
    spruce: 'deca62d14d28294db3ac4c5ebd12b0a6cc8978b6500b768cf773f7f1f102fb68',
    leaf: '38f64271eabbdd0534b9caadb9282adb40fa6f672927450e045c5bd2a0a1b803',
    main: 'e389698d7bdcc17d378bb018d8d930db871982f344ea14ca8993882fda891d6b',
    sand: '90c20e21ef2f3d25f12700aa4fdfc8a895af7bf67f9f7dcad7272b777f50fd71',
  },
};
const PROCESSOR = 'apotheosis:item_frame_gems';
const PROCESSOR_CLASS = 'dev/shadowsoffire/apotheosis/adventure/gen/ItemFrameGemsProcessor';
const LOOT_TABLE = 'apotheosis:chests/tome_tower';
// Only these backing IDs occur in the locked templates. Runtime survival is a separate check.
const BACKINGS = new Set([
  'minecraft:spruce_log', 'minecraft:mossy_cobblestone', 'minecraft:diorite',
  'minecraft:white_concrete', 'minecraft:stone_bricks', 'minecraft:smooth_sandstone',
  'minecraft:smooth_sandstone_stairs',
]);

const PLACEBO_SHA256 = '1cdf906cfbcbb5e5be2ef1bb721f79a24b01bd2ac559c8cdbfb7693f62421571';
const POCKET = 'dimdoors:dungeon_pockets';
const BASE = 'dev.shadowsoffire.apotheosis.adventure.';
const CLASSES = ['AdventureConfig', 'gen.ItemFrameGemsProcessor', 'loot.GemLootPoolEntry',
  'loot.LootRarity', 'socket.gem.GemRegistry'].map(name => BASE + name);
const REG = 'dev.shadowsoffire.placebo.reload.WeightedDynamicRegistry';
const PLACEBO_CLASSES = [REG, REG + '$ILuckyWeighted', REG + '$IDimensional'];

// inspect() groups Java overloads by name. Never join the end of one body to another.
function overload(lines, marker) {
  const bodies = [];
  for (const line of lines) {
    if (/^\s*0:/.test(line)) bodies.push([]);
    bodies.at(-1).push(line);
  }
  const hits = bodies.filter(body => body.some(line => line.includes(marker)));
  assert(hits.length === 1, 'Missing or ambiguous overload: ' + marker);
  return hits[0];
}

function checkBytecode(apo, placebo) {
  const [config, processor, chest, rarity, gems] = CLASSES;
  const [registry, lucky, dimensional] = PLACEBO_CLASSES;
  const checked = [];
  function check(api, cls, method, ...needles) {
    const lines = api.code(cls, method);
    ordered(lines, ...needles);
    checked.push(cls + '.' + method);
    return lines;
  }
  check(apo, processor, 'processEntity', /instanceof .*ServerLevelAccessor/, 'ifeq',
    'String minecraft:item_frame', 'String.equals', 'ifeq', 'StructurePlaceSettings.m_230326_', 'writeEntityNBT');
  const writer = check(apo, processor, 'writeEntityNBT', 'fconst_0', 'iconst_1', 'IDimensional.matches',
    'GemRegistry.createRandomGemStack', 'String Item', 'ItemStack.serializeNBT', 'CompoundTag.m_128365_',
    'String TileX', 'CompoundTag.m_128405_', 'String TileY', 'CompoundTag.m_128405_',
    'String TileZ', 'CompoundTag.m_128405_');
  assert(!writer.some(line => line.includes('IStaged.matches')), 'Unexpected stage predicate for frames');
  check(apo, gems, 'createRandomGemStack', /getRandomItem:.*F\[Ljava\/util\/function\/Predicate;/,
    'ifnonnull', 'ItemStack.f_41583_', 'areturn', 'AdventureConfig.GEM_DIM_RARITIES',
    'ServerLevel.m_46472_', 'ResourceKey.m_135782_', 'Map.get', 'LootRarity.random', 'Gem.clamp', 'createGemStack');
  check(apo, gems, 'createGemStack', 'Adventure$Items.GEM', 'GemItem.setGem', 'AffixHelper.setRarity');
  check(placebo, dimensional, 'matches', 'Level.m_46472_', 'ResourceKey.m_135782_', 'matches:');
  check(placebo, dimensional, 'lambda$matches$0', 'getDimensions', 'ifnull', 'Set.isEmpty', 'ifne', 'Set.contains');
  const draws = placebo.code(registry, 'getRandomItem');
  ordered(overload(draws, 'BiMap.values'), 'BiMap.values', 'Stream.filter', 'Stream.map',
    'WeightedRandom.m_216822_', 'aconst_null', 'Optional.orElse');
  ordered(overload(draws, 'zeroLuckTotalWeight'), 'fconst_0', 'fcmpl', 'ifne', 'zeroLuckList',
    'zeroLuckTotalWeight', 'WeightedRandom.m_216825_');
  checked.push(registry + '.getRandomItem (predicates and zero-luck overloads)');
  check(placebo, registry, 'lambda$getRandomItem$1', 'ILuckyWeighted.wrap');
  check(placebo, lucky, 'wrap', 'getWeight', 'getQuality', 'fmul', 'f2i', 'iadd', 'Math.max');
  const random = apo.code(rarity, 'random');
  ordered(overload(random, 'RarityRegistry.getRandomItem'), 'RarityRegistry.getRandomItem', 'areturn');
  ordered(overload(random, 'RarityClamp.clamp'), 'random:', 'ifnonnull', 'goto', 'RarityClamp.clamp', 'areturn');
  checked.push(rarity + '.random (base and clamp overloads)');
  // The tower loot entry has no explicit gem list. Its empty-list branch can return early.
  check(apo, chest, 'm_6948_', 'List.isEmpty', 'ifne', 'findPlayer', 'ifnonnull', 'return',
    'LootContext.m_78945_', 'IDimensional.matches', 'IStaged.matches', 'GemRegistry.getRandomItem',
    'rarityLimit', 'ifnonnull', 'AdventureConfig.GEM_DIM_RARITIES', 'Map.get',
    'LootContext.m_78945_', 'LootRarity.random', 'Gem.clamp', 'GemRegistry.createGemStack', 'Consumer.accept');
  check(apo, chest, 'findPlayer', 'LootContextParams.f_81455_', /instanceof .*Player/, 'areturn',
    'LootContextParams.f_81459_', /instanceof .*Player/, 'areturn',
    'LootContextParams.f_81458_', /instanceof .*Player/, 'areturn',
    'LootContextParams.f_81456_', 'ifnull', 'areturn', 'aconst_null', 'areturn');
  const load = check(apo, config, 'load', 'String Gem Dimensional Rarities', 'Configuration.getStringList', 'GEM_DIM_RARITIES');
  const start = load.findIndex(line => line.includes('String Gem Dimensional Rarities'));
  const end = load.findIndex((line, i) => i > start && line.includes('Configuration.getStringList'));
  const defaults = load.slice(start, end).flatMap(line => {
    const hit = line.match(/\/\/ String ([\w:]+)\|(\w+)\|(\w+)$/);
    return hit ? [hit[1] + '|' + hit[2] + '|' + hit[3]] : [];
  });
  assert(defaults.length === 4 && defaults.every(row => !row.startsWith(POCKET + '|')), 'Gem dimension defaults changed');
  return {checked, defaultGemDimensionRanges: defaults};
}

function sha256(buf) {
  return crypto.createHash('sha256').update(buf).digest('hex');
}

function assert(cond, msg) {
  if (!cond) throw new Error(msg);
}

function towerFacts(jar, variant, template) {
  const name = 'tower_' + variant;
  const nbtFile = 'data/apotheosis/structures/' + name + '.nbt';
  const d = template ?? readNbt(jar.read(nbtFile));
  const palette = d.palette || [];
  const blocks = d.blocks || [];
  const size = d.size;
  const palName = (state) => palette[state] && palette[state].Name;

  // —— 展示框 ——
  const frames = (d.entities || []).map((e) => ({
    id: e.nbt.id,
    facing: e.nbt.Facing,
    fixed: !!e.nbt.Fixed,
    invisible: !!e.nbt.Invisible,
    hasItem: Object.hasOwn(e.nbt, 'Item'),
    passengers: Object.hasOwn(e.nbt, 'Passengers'),
    anchor: e.blockPos,
  }));
  assert(frames.length === 4, `${name}: 展示框数量=${frames.length}，应为 4`);
  const anchors = new Set();
  const backing = frames.map((f) => {
    const OPP = { 2: [0, 0, 1], 3: [0, 0, -1], 4: [1, 0, 0], 5: [-1, 0, 0] };
    const inside = p => p.length === 3 && p.every((n,i) => Number.isInteger(n) && n >= 0 && n < size[i]);
    assert(inside(f.anchor), name + ': 越界锚点');
    const at = blocks.find(b => b.pos.join() === f.anchor.join());
    assert(at && palName(at.state) === 'minecraft:air', name + ': 展示框锚点阻塞');
    const off = OPP[f.facing] || [0, 0, 0];
    const back = [f.anchor[0] + off[0], f.anchor[1] + off[1], f.anchor[2] + off[2]];
    assert(inside(back), name + ': 背衬越界');
    const blk = blocks.find((b) => b.pos[0] === back[0] && b.pos[1] === back[1] && b.pos[2] === back[2]);
    const backingName = blk ? palName(blk.state) : 'minecraft:air';
    assert(!anchors.has(f.anchor.join(',')), `${name}: 展示框锚点重复 ${f.anchor}`);
    anchors.add(f.anchor.join(','));
    assert(f.id === 'minecraft:item_frame', `${name}: 非 item_frame 实体 ${f.id}`);
    assert(f.facing >= 2 && f.facing <= 5, `${name}: 展示框朝向非法 ${f.facing}`);
    assert(!f.hasItem, `${name}: 模板展示框预置 Item`);
    assert(!f.fixed && !f.invisible, `${name}: 模板展示框 Fixed/Invisible`);
    assert(!f.passengers, `${name}: 模板展示框带乘客`);
    return { anchor: f.anchor, facing: f.facing, backing: backingName };
  });
  for (const b of backing) {
    assert(b.backing !== 'minecraft:air', `${name}: 展示框背衬为空气 @${b.anchor}`);
    assert(BACKINGS.has(b.backing), `${name}: 非原件背衬 ${b.backing} @${b.anchor}`);
  }

  // —— 箱子与机关 ——
  const chests = blocks.filter(b => b.nbt?.LootTable ||
    ['minecraft:chest','minecraft:trapped_chest'].includes(palName(b.state))).map((b) => {
    const above = blocks.find((x) => x.pos[0] === b.pos[0] && x.pos[1] === b.pos[1] + 1 && x.pos[2] === b.pos[2]);
    const below = blocks.find((x) => x.pos[0] === b.pos[0] && x.pos[1] === b.pos[1] - 1 && x.pos[2] === b.pos[2]);
    return {
      pos: b.pos,
      block: palName(b.state),
      loot: b.nbt?.LootTable,
      above: above ? palName(above.state) : 'minecraft:air',
      below: below ? palName(below.state) : 'minecraft:air',
    };
  });
  assert(chests.length === 1, `${name}: 箱子数量=${chests.length}，应为 1`);
  const chest = chests[0];
  assert(chest.loot === LOOT_TABLE, `${name}: 箱表 ${chest.loot}`);
  const trapped = variant === 'main' || variant === 'sand';
  deepStrictEqual(chest.pos, trapped ? [6,19,5] : variant === 'spruce' ? [3,16,6] : [4,23,4], name + ': 箱坐标');
  assert(chest.block === (trapped ? 'minecraft:trapped_chest' : 'minecraft:chest'), `${name}: 箱类型 ${chest.block}`);
  assert(chest.above === (variant === 'spruce' ? 'minecraft:bookshelf' : 'minecraft:air'), `${name}: 箱顶 ${chest.above}`);
  if (trapped) {
    assert(chest.below === 'minecraft:bookshelf', `${name}: 陷阱箱下书架 ${chest.below}`);
  }

  // —— TNT / 刷怪笼 / 拼图 / 结构方块 ——
  const tnt = blocks.filter((b) => palName(b.state) === 'minecraft:tnt').map((b) => b.pos);
  const expectedTnt = trapped ? 4 : 0;
  assert(tnt.length === expectedTnt, `${name}: TNT 数量=${tnt.length}，应为 ${expectedTnt}`);
  deepStrictEqual(tnt.map(p => p.join()).sort(), trapped ? ['3,17,6','5,17,6','6,17,4','6,17,5'] : [], name + ': TNT 坐标');
  const spawners = blocks.filter((b) => palName(b.state) === 'minecraft:spawner').length;
  const jigsaws = blocks.filter((b) => palName(b.state) === 'minecraft:jigsaw').length;
  const structBlocks = blocks.filter((b) => palName(b.state) === 'minecraft:structure_block').length;
  assert(spawners === 0 && jigsaws === 0 && structBlocks === 0, `${name}: 含刷怪笼/拼图/结构方块`);

  // —— 入口：云杉门（leaf 无门，走藤蔓）——
  const doors = blocks.filter((b) => palName(b.state) === 'minecraft:spruce_door')
    .map((b) => ({ pos: b.pos, facing: palette[b.state].Properties && palette[b.state].Properties.facing }));
  if (variant === 'leaf') {
    assert(doors.length === 0, `${name}: 繁茂塔不应有云杉门`);
  } else {
    assert(doors.length === 2, `${name}: 门数量=${doors.length}，应为 2`);
    const expectFacing = variant === 'sand' ? 'west' : 'east';
    assert(doors.every((x) => x.facing === expectFacing), `${name}: 门朝向 ${doors.map((x) => x.facing)}`);
  }

  return {
    nbtFile,
    templateSha: sha256(jar.read(nbtFile)),
    size,
    frames: backing,
    chest,
    tntPositions: tnt,
    trappedChest: trapped,
    spawners,
    doorFacing: variant === 'leaf' ? null : (variant === 'sand' ? 'west' : 'east'),
  };
}

function gemFacts(jar) {
  const names = jar.names.filter((n) => n.startsWith('data/apotheosis/gems/') && n.endsWith('.json'));
  assert(names.length === 21, `宝石数量=${names.length}，应为 21`);
  const gems = names.map((n) => {
    const g = JSON.parse(jar.read(n).toString('utf8'));
    assert(Number.isInteger(g.weight) && g.weight >= 0 && Array.isArray(g.dimensions), 'Invalid gem ' + n);
    return { file: n.replace('data/apotheosis/gems/', ''), weight: g.weight, conditional: !!g.conditions?.length, dims: g.dimensions };
  });
  const core = gems.filter((g) => g.dims.length === 0);
  const dimensionSpecific = gems.filter((g) => g.dims.length > 0);
  // 口袋维度 dimdoors:dungeon_pockets：只匹配空维度集合的核心宝石（IDimensional.matches）
  const pocketCandidates = gems.filter((g) => g.dims.length === 0 || g.dims.includes(POCKET));
  assert(core.length === 13, `核心宝石=${core.length}，应为 13`);
  assert(dimensionSpecific.length === 8, `维度限定宝石=${dimensionSpecific.length}，应为 8`);
  assert(pocketCandidates.length === 13, `口袋维度候选=${pocketCandidates.length}，应为 13`);
  assert(core.every((g) => g.weight === 10), '核心宝石权重应均为 10');
  assert(core.every(g => !g.conditional), '口袋候选新增加载条件');
  return { conditionalResources: gems.filter(g => g.conditional).map(g => g.file).sort(), total: gems.length, core: core.length, dimensionSpecific: dimensionSpecific.length, pocketCandidates: pocketCandidates.length, coreFiles: core.map((g) => g.file).sort(), dimensionSpecificFiles: dimensionSpecific.map((g) => g.file).sort() };
}

function rarityFacts(jar) {
  const names = jar.names.filter((n) => n.startsWith('data/apotheosis/rarities/') && n.endsWith('.json')).sort();
  const rows = names.map((n) => {
    const r = JSON.parse(jar.read(n).toString('utf8'));
    assert([r.ordinal,r.weight,r.quality].every(Number.isInteger) && r.weight >= 0, 'Invalid rarity ' + n);
    return { id: n.replace('data/apotheosis/rarities/', '').replace('.json', ''), ordinal: r.ordinal, weight: r.weight, quality: r.quality };
  }).sort((a, b) => a.ordinal - b.ordinal);
  deepStrictEqual(rows.map(r => [r.id,r.weight]), [['common',400],['uncommon',320],['rare',150],
    ['epic',90],['mythic',40],['ancient',0]], '基础稀有度权重变化');
  const total = rows.reduce((s, r) => s + r.weight, 0);
  const distribution = Object.fromEntries(rows.map((r) => [r.id, r.weight === 0 ? 0 : +(r.weight / total).toFixed(4)]));
  return { rows, totalWeight: total, distributionLuck0: distribution };
}

function resourceFacts(jar) {
  assert(jar.names.includes(PROCESSOR_CLASS + '.class'), '缺少展示框处理器类');
  const processorJson = JSON.parse(jar.read('data/apotheosis/worldgen/processor_list/item_frame_gems.json').toString('utf8'));
  const list = processorJson.processors || [];
  assert(list.length === 1, `处理器列表长度=${list.length}，应为 1`);
  assert(list[0].processor_type === PROCESSOR, `处理器类型 ${list[0].processor_type}`);
  const lootJson = JSON.parse(jar.read('data/apotheosis/loot_tables/chests/tome_tower.json').toString('utf8'));
  const pools = lootJson.pools || [];
  assert(pools.length === 1, `战利品池数量=${pools.length}`);
  const entries = pools[0].entries || [];
  const entryTypes = new Set(entries.map((e) => e.type));
  const rolls = pools[0].rolls;
  const bonusRolls = pools[0].bonus_rolls;
  assert(entryTypes.has('apotheosis:random_gem') && entryTypes.has('apotheosis:random_affix_item'), '箱表缺少 random_gem 或 random_affix_item');
  const affix = entries.find((e) => e.type === 'apotheosis:random_affix_item');
  const gem = entries.find((e) => e.type === 'apotheosis:random_gem');
  deepStrictEqual(gem, {type:'apotheosis:random_gem', weight:80, quality:5}, '宝石条目已变化');
  deepStrictEqual(affix, {type:'apotheosis:random_affix_item', weight:80, quality:5,
    min_rarity:'uncommon', max_rarity:'rare'}, '词缀条目已变化');
  return {
    processorSha: sha256(jar.read('data/apotheosis/worldgen/processor_list/item_frame_gems.json')),
    lootSha: sha256(jar.read('data/apotheosis/loot_tables/chests/tome_tower.json')),
    processorClass: PROCESSOR_CLASS,
    processorList: list,
    lootRolls: rolls,
    lootBonusRolls: bonusRolls,
    lootEntryCount: entries.length,
    randomGem: gem,
    randomAffixItem: affix,
  };
}

function inputs() {
  const file = process.env.MOZU_APO_JAR || 'C:/mods/Apotheosis-1.20.1-7.4.8.jar';
  const dependency = process.env.MOZU_PLACEBO_JAR || path.join(path.dirname(file), 'Placebo-1.20.1-8.6.3.jar');
  const jar = archive(file);
  assert(jar.sha256 === APO_SHA256, 'Apotheosis SHA-256 不匹配');
  const placeboSha = archive(dependency).sha256;
  assert(placeboSha === PLACEBO_SHA256, 'Placebo SHA-256 不匹配');
  return {jar, placeboSha, apo:inspect(file, CLASSES), placebo:inspect(dependency, PLACEBO_CLASSES)};
}

function main({jar, placeboSha, apo, placebo} = inputs()) {
  const towers = {};
  for (const v of Object.keys(PINS.template)) {
    towers[v] = towerFacts(jar, v);
    assert(towers[v].templateSha === PINS.template[v], '模板指纹不匹配 ' + v);
  }
  const resources = resourceFacts(jar);
  assert(resources.processorSha === PINS.processor && resources.lootSha === PINS.loot, '处理器或箱表指纹不匹配');
  return {
    schema: 2,
    sha256: {apotheosis:jar.sha256, placebo:placeboSha},
    towers, gems:gemFacts(jar), rarity:rarityFacts(jar), resources,
    bytecode:checkBytecode(apo, placebo),
  };
}

if (require.main === module) {
  const evidence = main();
  const out = path.join(__dirname, 'apo-tower-review.json');
  if (process.argv.includes('--write')) fs.writeFileSync(out, JSON.stringify(evidence, null, 1) + '\n');
  else deepStrictEqual(evidence, JSON.parse(fs.readFileSync(out, 'utf8')), '神化塔证据漂移');
  console.log('Verified 4 towers and ' + evidence.bytecode.checked.length + ' method groups');
}

module.exports = {main, inputs, checkBytecode, towerFacts, gemFacts, rarityFacts, resourceFacts, PINS};
