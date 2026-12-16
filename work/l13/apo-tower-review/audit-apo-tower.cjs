// Apotheosis 7.4.8 神化四塔离线复核（宝石生成、展示框与奖励重复风险）
// 运行：MOZU_APO_JAR=<锁定 JAR> node work/l13/apo-tower-review/audit-apo-tower.cjs [--write]
// 只读锁定 JAR 的资源与 NBT，不执行嵌入命令、不启动游戏、不改任何文件（--write 仅写出本目录的 JSON 证据）。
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
// —— 展示框背衬方块：经字节码核对 isSolid()=true（满碰撞或楼梯满包围盒）——
const SOLID_BACKINGS = new Set([
  'minecraft:spruce_log', 'minecraft:mossy_cobblestone', 'minecraft:diorite',
  'minecraft:white_concrete', 'minecraft:stone_bricks', 'minecraft:smooth_sandstone',
  'minecraft:smooth_sandstone_stairs',
]);

// —— 字节码核对结论（写死在证据里，非 JAR 数据）——
const BYTECODE = {
  // ItemFrameGemsProcessor.processEntity(LevelReader, BlockPos, info, info, settings, template)
  //   仅当 world instanceof ServerLevelAccessor 且 id=="minecraft:item_frame" 时调用 writeEntityNBT，否则原样返回 info。
  // writeEntityNBT(ServerLevel level, BlockPos pos, RandomSource random, CompoundTag nbt, settings):
  //   GemRegistry.createRandomGemStack(random, level, 0f, IDimensional.matches(level)) -> Item; 写入 TileX/TileY/TileZ。
  processor: {
    class: PROCESSOR_CLASS,
    onlyWritesItemFrames: true,
    requiresServerLevelAccessor: true,
    luckArgument: 0.0,
    writesTileCoords: true,
  },
  // GemRegistry.createRandomGemStack(random, level, luck, predicates...):
  //   1) getRandomItem(random, luck, predicates) -> Gem | null（null => ItemStack.EMPTY）
  //   2) rarity = gem.clamp(LootRarity.random(random, luck, AdventureConfig.GEM_DIM_RARITIES.get(level.dimension())))
  //   3) createGemStack(gem, rarity) -> ItemStack(apotheosis:gem) 并写入 gem 与 rarity。
  gemRegistry: {
    luckArgument: 0.0,
    dimensionClampLookup: 'AdventureConfig.GEM_DIM_RARITIES',
    // GEM_DIM_RARITIES 默认（AdventureConfig.load）：
    gemDimRarities: {
      overworld: 'common..mythic',
      the_nether: 'uncommon..mythic',
      the_end: 'rare..mythic',
      'twilightforest:twilight_forest': 'uncommon..mythic',
    },
    // dungeon_pockets 未出现在 GEM_DIM_RARITIES => get() 返回 null => 无维度稀有度钳制（默认全稀有度）。
    dungeonPocketsUnlistedNoClamp: true,
  },
  // WeightedDynamicRegistry.getRandomItem(random, luck=0, predicates...):
  //   使用 zeroLuckList（基础权重，quality 不生效）。空结果 -> orElse(null)。
  weightedDrawLuck0UsesBaseWeightOnly: true,
  // ItemFrame.survives()（Forge 47.4.10 / 1.20.1 官方映射）：
  //   fixed=true => true；!level.noCollision(this) => false；
  //   背衬（pos + facing.getOpposite()）isSolid() 或（水平朝向且 DiodeBlock.isDiode）才继续，否则 false；
  //   最后要求包围盒内无其它悬挂实体。
  // BlockState.isSolid() => legacySolid，经 calculateSolid()：collisionShape 包围盒 getSize()>=0.729166... 视为满方块；
  //   楼梯块碰撞包围盒为 1×1×1 => isSolid()=true。
  itemFrameSurvives: {
    fixedShortCircuits: true,
    needsNoCollision: true,
    backingMustBeSolidOrDiode: true,
    stairsBackingIsSolid: true,
    rejectsOverlappingHangingEntities: true,
  },
};

function sha256(buf) {
  return crypto.createHash('sha256').update(buf).digest('hex');
}

function assert(cond, msg) {
  if (!cond) throw new Error(msg);
}

function towerFacts(jar, variant) {
  const name = 'tower_' + variant;
  const nbtFile = 'data/apotheosis/structures/' + name + '.nbt';
  const d = readNbt(jar.read(nbtFile));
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
    hasItem: !!e.nbt.Item,
    passengers: !!(e.nbt.Passengers && e.nbt.Passengers.length),
    anchor: e.blockPos,
  }));
  assert(frames.length === 4, `${name}: 展示框数量=${frames.length}，应为 4`);
  const anchors = new Set();
  const backing = frames.map((f) => {
    const OPP = { 2: [0, 0, 1], 3: [0, 0, -1], 4: [1, 0, 0], 5: [-1, 0, 0] };
    const off = OPP[f.facing] || [0, 0, 0];
    const back = [f.anchor[0] + off[0], f.anchor[1] + off[1], f.anchor[2] + off[2]];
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
    assert(SOLID_BACKINGS.has(b.backing), `${name}: 展示框背衬非满方块 ${b.backing} @${b.anchor}`);
  }

  // —— 箱子与机关 ——
  const chests = blocks.filter((b) => b.nbt && b.nbt.LootTable).map((b) => {
    const above = blocks.find((x) => x.pos[0] === b.pos[0] && x.pos[1] === b.pos[1] + 1 && x.pos[2] === b.pos[2]);
    const below = blocks.find((x) => x.pos[0] === b.pos[0] && x.pos[1] === b.pos[1] - 1 && x.pos[2] === b.pos[2]);
    return {
      pos: b.pos,
      block: palName(b.state),
      loot: b.nbt.LootTable,
      above: above ? palName(above.state) : 'minecraft:air',
      below: below ? palName(below.state) : 'minecraft:air',
    };
  });
  assert(chests.length === 1, `${name}: 箱子数量=${chests.length}，应为 1`);
  const chest = chests[0];
  assert(chest.loot === LOOT_TABLE, `${name}: 箱表 ${chest.loot}`);
  const trapped = variant === 'main' || variant === 'sand';
  assert(chest.block === (trapped ? 'minecraft:trapped_chest' : 'minecraft:chest'), `${name}: 箱类型 ${chest.block}`);
  assert(chest.above === (variant === 'spruce' ? 'minecraft:bookshelf' : 'minecraft:air'), `${name}: 箱顶 ${chest.above}`);
  if (trapped) {
    assert(chest.below === 'minecraft:bookshelf', `${name}: 陷阱箱下书架 ${chest.below}`);
  }

  // —— TNT / 刷怪笼 / 拼图 / 结构方块 ——
  const tnt = blocks.filter((b) => palName(b.state) === 'minecraft:tnt').map((b) => b.pos);
  const expectedTnt = trapped ? 4 : 0;
  assert(tnt.length === expectedTnt, `${name}: TNT 数量=${tnt.length}，应为 ${expectedTnt}`);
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
    tnt: tnt.length,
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
    return { file: n.replace('data/apotheosis/gems/', ''), weight: g.weight || 0, quality: g.quality || 0, dims: g.dimensions || [] };
  });
  const core = gems.filter((g) => g.dims.length === 0);
  const dimensionSpecific = gems.filter((g) => g.dims.length > 0);
  // 口袋维度 dimdoors:dungeon_pockets：只匹配空维度集合的核心宝石（IDimensional.matches）
  const pocketCandidates = gems.filter((g) => g.dims.length === 0 || g.dims.includes('dimdoors:dungeon_pockets'));
  assert(core.length === 13, `核心宝石=${core.length}，应为 13`);
  assert(dimensionSpecific.length === 8, `维度限定宝石=${dimensionSpecific.length}，应为 8`);
  assert(pocketCandidates.length === 13, `口袋维度候选=${pocketCandidates.length}，应为 13`);
  assert(core.every((g) => g.weight === 10), '核心宝石权重应均为 10');
  return { total: gems.length, core: core.length, dimensionSpecific: dimensionSpecific.length, pocketCandidates: pocketCandidates.length, coreFiles: core.map((g) => g.file).sort(), dimensionSpecificFiles: dimensionSpecific.map((g) => g.file).sort() };
}

function rarityFacts(jar) {
  const names = jar.names.filter((n) => n.startsWith('data/apotheosis/rarities/') && n.endsWith('.json')).sort();
  const rows = names.map((n) => {
    const r = JSON.parse(jar.read(n).toString('utf8'));
    return { id: n.replace('data/apotheosis/rarities/', '').replace('.json', ''), ordinal: r.ordinal, weight: r.weight || 0, quality: r.quality || 0 };
  }).sort((a, b) => a.ordinal - b.ordinal);
  const total = rows.reduce((s, r) => s + r.weight, 0);
  const distribution = Object.fromEntries(rows.map((r) => [r.id, r.weight === 0 ? 0 : +(r.weight / total).toFixed(4)]));
  assert(rows.find((r) => r.id === 'ancient').weight === 0, 'ancient 权重应为 0（不被加权抽取）');
  return { rows, totalWeight: total, distributionLuck0: distribution };
}

function resourceFacts(jar) {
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
  return {
    processorSha: sha256(jar.read('data/apotheosis/worldgen/processor_list/item_frame_gems.json')),
    lootSha: sha256(jar.read('data/apotheosis/loot_tables/chests/tome_tower.json')),
    processorClassPresent: jar.names.includes(PROCESSOR_CLASS.replace(/\./g, '/') + '.class'),
    processorList: list,
    lootRolls: rolls,
    lootBonusRolls: bonusRolls,
    lootEntryCount: entries.length,
    randomGem: gem,
    randomAffixItem: affix,
  };
}

function main() {
  const jarPath = process.env.MOZU_APO_JAR || 'C:/mods/Apotheosis-1.20.1-7.4.8.jar';
  if (!fs.existsSync(jarPath)) throw new Error('缺少锁定 JAR：' + jarPath + '（设置 MOZU_APO_JAR）');
  const jar = archive(jarPath);
  assert(jar.sha256 === APO_SHA256, `JAR SHA-256 不匹配：${jar.sha256}`);

  const towers = {};
  for (const v of ['spruce', 'leaf', 'main', 'sand']) towers[v] = towerFacts(jar, v);

  const pinChecks = {};
  for (const v of ['spruce', 'leaf', 'main', 'sand']) {
    pinChecks['template_' + v] = { pin: PINS.template[v], actual: towers[v].templateSha, ok: PINS.template[v] === towers[v].templateSha };
  }
  pinChecks.processor = { pin: PINS.processor, actual: resourceFacts(jar).processorSha, ok: PINS.processor === resourceFacts(jar).processorSha };
  pinChecks.loot = { pin: PINS.loot, actual: resourceFacts(jar).lootSha, ok: PINS.loot === resourceFacts(jar).lootSha };

  const evidence = {
    schema: 1,
    generatedAt: new Date().toISOString(),
    jar: { path: jarPath, sha256: jar.sha256, verified: jar.sha256 === APO_SHA256 },
    towers,
    gems: gemFacts(jar),
    rarity: rarityFacts(jar),
    resources: resourceFacts(jar),
    bytecode: BYTECODE,
    pinChecks,
  };
  return evidence;
}

if (require.main === module) {
  const evidence = main();
  if (process.argv.includes('--write')) {
    const out = path.join(__dirname, 'apo-tower-review.json');
    fs.writeFileSync(out, JSON.stringify(evidence, null, 1) + '\n');
    console.log('wrote ' + out);
  } else {
    console.log(JSON.stringify(evidence, null, 1));
  }
}

module.exports = { main, towerFacts, gemFacts, rarityFacts, resourceFacts, SOLID_BACKINGS, BYTECODE, PINS, APO_SHA256, PROCESSOR, LOOT_TABLE };
