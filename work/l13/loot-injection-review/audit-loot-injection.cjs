// L13 神化战利品注入专项复核（只读）。追踪 Apotheosis 7.4.8 的三条注入路径：
//   额外词缀物品(AffixLootModifier) / 原物品转换(AffixConvertLootModifier) / 宝石(GemLootModifier)。
// 运行：node work/l13/loot-injection-review/audit-loot-injection.cjs [--write]
// 只读锁定 JAR 的资源与字节码结论，不执行嵌入命令、不启动游戏、不改游戏文件（--write 仅写本目录 JSON）。
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { archive, readNbt } = require('../audit-lib.cjs');

const SHA = {
  apotheosis: '5ed8c17cf62837bb649d1054e3e4fe93c4d9bdec98fe9f332e2637a260da30da',
  placebo: '1cdf906cfbcbb5e5be2ef1bb721f79a24b01bd2ac559c8cdbfb7693f62421571',
  wda: 'f8f1254dbe7ed7c1d5403f20361a36f0d0587c82b71313e3f427c7f1ce7c8a90',
};
const POCKET_DIM = 'dimdoors:dungeon_pockets';

// —— 字节码核对的配置默认值（AdventureConfig.load，实例用默认值；仓库内无 adventure.cfg）——
const CONFIG = {
  // "Affix Item Loot Rules" 默认：额外词缀物品
  affixItemRules: [
    { domain: 'minecraft', regex: 'chests.*', chance: 0.35 },
    { domain: null, regex: '.*chests.*', chance: 0.3 },
    { domain: 'twilightforest', regex: 'structures.*', chance: 0.3 },
  ],
  // "Gem Loot Rules" 默认：宝石
  gemRules: [
    { domain: 'minecraft', regex: 'chests.*', chance: 0.25 },
    { domain: null, regex: '.*chests.*', chance: 0.20 },
    { domain: 'twilightforest', regex: 'structures.*', chance: 0.20 },
  ],
  // "Affix Convert Loot Rules" 默认：原物品转换（顺序！.*blocks.* 先于 .*）
  convertRules: [
    { domain: null, regex: '.*blocks.*', chance: 0.0 },
    { domain: null, regex: '.*', chance: 0.35 },
  ],
  // "Affix Convert Rarities" 默认：转换稀有度维度钳制
  convertRarities: {
    'minecraft:overworld': 'common..rare',
    'minecraft:the_nether': 'uncommon..epic',
    'minecraft:the_end': 'rare..mythic',
    'twilightforest:twilight_forest': 'uncommon..epic',
  },
  // "Gem Dimensional Rarities" 默认：宝石稀有度维度钳制
  gemDimRarities: {
    'minecraft:overworld': 'common..mythic',
    'minecraft:the_nether': 'uncommon..mythic',
    'minecraft:the_end': 'rare..mythic',
    'twilightforest:twilight_forest': 'uncommon..mythic',
  },
  randomAffixChance: 0.075, // 自然生成怪带词缀（不属战利品注入，供区分）
  gemDropChance: 0.045, // 怪掉落宝石（不属战利品注入，供区分）
};

// —— 字节码结论（非 JAR 数据，逐条注明类与方法）——
const BYTECODE = {
  // ForgeHooks.modifyLoot：setQueriedLootTableId(顶层表) 后按注册顺序逐个 apply；每张顶层表只应用一次。
  forge: {
    appliedOncePerTopLevelTable: true,
    queriedLootTableIsTopLevel: true,
    subTablesRolledRawWithoutSeparateModifiers: true,
  },
  // data/forge/loot_modifiers/global_loot_modifiers.json 顺序
  modifierOrder: ['affix_conversion', 'affix_loot', 'gems', 'affix_hook', 'warden_tendril'],
  // AffixConvertLootModifier.doApply：按物品；无玩家要求；运气=context.getLuck()；维度钳制=AFFIX_CONVERT_RARITIES
  convert: {
    perItem: true,
    requiresPlayer: false,
    luck: 'context.getLuck()',
    dimClamp: 'AFFIX_CONVERT_RARITIES.get(dimension)',
    skipsNonCategorized: true, // LootCategory.forItem().isNone() 跳过
    skipsAlreadyAffixed: true, // AffixHelper.getAffixes().isEmpty() 才转换
    firstMatchingRuleWins: true,
  },
  // AffixLootModifier.doApply：按表一次；要求玩家；从 AffixLootRegistry 抽条目（维度过滤）
  affixItem: {
    perTable: true,
    requiresPlayer: true,
    luck: 'player.getLuck()',
    picksFromAffixLootRegistry: true,
    marksApothRchest: true,
    firstMatchingRuleWins: true,
  },
  // GemLootModifier.doApply：按表一次；要求玩家；运气=context.getLuck()；维度过滤=IDimensional
  gem: {
    perTable: true,
    requiresPlayer: true,
    luck: 'context.getLuck()',
    dimFilter: 'IDimensional.matches(level)',
    dimRarity: 'GEM_DIM_RARITIES.get(dimension)',
    firstMatchingRuleWins: true,
  },
  // AffixHookLootModifier.doApply：仅当 LootContext 含 TOOL 参数；箱子开箱无 TOOL => 不生效
  affixHook: {
    onlyWithTool: true,
    noopForChests: true,
  },
};

function assert(cond, msg) { if (!cond) throw new Error(msg); }
function sha256(buf) { return crypto.createHash('sha256').update(buf).digest('hex'); }

// —— LootPatternMatcher.matches 的等价实现（AdventureConfig$LootPatternMatcher.matches）——
function parseRule(s) {
  const i = s.lastIndexOf('|');
  const lhs = s.slice(0, i);
  const chance = parseFloat(s.slice(i + 1));
  const colon = lhs.indexOf(':');
  const domain = colon >= 0 ? lhs.slice(0, colon) : null;
  const regex = colon >= 0 ? lhs.slice(colon + 1) : lhs;
  return { domain, regex, chance };
}
function matchesRule(rule, tableId) {
  const ns = tableId.split(':')[0];
  const p = tableId.slice(tableId.indexOf(':') + 1);
  if (rule.domain !== null && rule.domain !== ns) return false;
  return new RegExp(rule.regex).test(p); // Matcher.matches() 全匹配；此处 regex 形如 .*x.* 已含首尾
}
// IDimensional.matches(level)：空维度集合或含当前维度
function dimMatches(dims, dimensionId) {
  return !dims || dims.length === 0 || dims.includes(dimensionId);
}
function firstMatch(rules, tableId) {
  for (const r of rules) if (matchesRule(r, tableId)) return r;
  return null;
}

// —— 可转换物品（LootCategory.forItem 近似：bow/crossbow/pickaxe/shovel/axe(heavy_weapon)/sword/trident/shield/helmet/chestplate/leggings/boots）
// horse_armor / 锭 / 食物 / 书 / 地图 / 宝石均不可转换。
const CATEGORIZABLE = /(sword|bow|crossbow|pickaxe|shovel|axe|trident|shield|helmet|chestplate|leggings|boots)$/;
function isCategorizable(itemName) {
  return CATEGORIZABLE.test(itemName.replace(/^minecraft:/, ''));
}

function globalModifiers(jar) {
  const g = JSON.parse(jar.read('data/forge/loot_modifiers/global_loot_modifiers.json').toString('utf8'));
  assert(g.replace === false, 'global_loot_modifiers 应为 replace:false（追加而非替换）');
  const types = {};
  for (const id of g.entries) {
    const file = 'data/apotheosis/loot_modifiers/' + id.split(':')[1] + '.json';
    types[id] = JSON.parse(jar.read(file).toString('utf8')).type;
  }
  return { replace: g.replace, order: g.entries, types };
}

function gemFacts(jar) {
  const names = jar.names.filter((n) => n.startsWith('data/apotheosis/gems/') && n.endsWith('.json'));
  const gems = names.map((n) => {
    const g = JSON.parse(jar.read(n).toString('utf8'));
    return { file: n.replace('data/apotheosis/gems/', ''), weight: g.weight || 0, dims: g.dimensions || [] };
  });
  const core = gems.filter((g) => g.dims.length === 0);
  const dimSpecific = gems.filter((g) => g.dims.length > 0);
  const pocketCandidates = gems.filter((g) => dimMatches(g.dims, POCKET_DIM));
  return { total: gems.length, core: core.length, dimSpecific: dimSpecific.length, pocketCandidates: pocketCandidates.length };
}

function affixLootEntryFacts(jar) {
  const names = jar.names.filter((n) => n.startsWith('data/apotheosis/affix_loot_entries/') && n.endsWith('.json'));
  const entries = names.map((n) => {
    const g = JSON.parse(jar.read(n).toString('utf8'));
    return { file: n.replace('data/apotheosis/affix_loot_entries/', ''), dims: g.dimensions || [], min: g.min_rarity || null, max: g.max_rarity || null };
  });
  const dimensionless = entries.filter((e) => e.dims.length === 0);
  const pocketCandidates = entries.filter((e) => dimMatches(e.dims, POCKET_DIM));
  return { total: entries.length, dimensionless: dimensionless.length, pocketCandidates: pocketCandidates.length };
}

// —— 战利品表摘要：原表条目 / 引用子表 / 可转换条目 ——
function lootTableSummary(raw, tableId) {
  const pools = raw.pools || [];
  const items = new Set();
  const subTables = new Set();
  let itemEntryCount = 0, subCount = 0;
  for (const p of pools) {
    for (const e of p.entries || []) {
      if (e.type === 'minecraft:loot_table') { subTables.add(e.name); subCount++; }
      else if (e.type === 'minecraft:item') { items.add(e.name); itemEntryCount++; }
    }
  }
  const categorizable = [...items].filter(isCategorizable).sort();
  return { tableId, pools: pools.length, itemEntryCount, subTables: [...subTables].sort(), categorizableItems: categorizable };
}

function wdaTables(jar, dirs) {
  const out = {};
  for (const d of dirs) {
    const prefix = 'data/dungeons_arise/loot_tables/chests/' + d + '/';
    for (const n of jar.names.filter((x) => x.startsWith(prefix) && x.endsWith('.json'))) {
      const id = 'dungeons_arise:' + n.replace('data/', '').replace('.json', '');
      const raw = JSON.parse(jar.read(n).toString('utf8'));
      out[id] = lootTableSummary(raw, id);
    }
  }
  return out;
}

function vanillaTables(mcJar, entries) {
  const out = {};
  for (const e of entries) {
    const n = 'data/minecraft/loot_tables/chests/' + e + '.json';
    const id = 'minecraft:chests/' + e;
    const raw = JSON.parse(mcJar.read(n).toString('utf8'));
    out[id] = lootTableSummary(raw, id);
  }
  return out;
}

function buildEvidence() {
  const apothPath = process.env.MOZU_APO_JAR || 'C:/mods/Apotheosis-1.20.1-7.4.8.jar';
  const placeboPath = process.env.MOZU_PLACEBO_JAR || 'C:/mods/Placebo-1.20.1-8.6.3.jar';
  const wdaPath = process.env.MOZU_WDA_JAR || 'C:/mods/DungeonsArise-1.20.x-2.1.58-release.jar';
  for (const p of [apothPath, placeboPath, wdaPath]) assert(fs.existsSync(p), '缺少锁定 JAR：' + p);
  const apoth = archive(apothPath), placebo = archive(placeboPath), wda = archive(wdaPath);
  assert(apoth.sha256 === SHA.apotheosis, 'Apotheosis SHA 不符');
  assert(placebo.sha256 === SHA.placebo, 'Placebo SHA 不符');
  assert(wda.sha256 === SHA.wda, 'DungeonsArise SHA 不符');

  const mods = globalModifiers(apoth);
  const gems = gemFacts(apoth);
  const affixEntries = affixLootEntryFacts(apoth);

  const wdaDirs = ['merchant_campsite', 'monastery', 'thornborn_towers'];
  const wdaTables = {};
  for (const d of wdaDirs) Object.assign(wdaTables, wdaTables0(wda, d));

  // vanilla control（来自 Minecraft 1.20.1 客户端 JAR，可选）
  const mcPath = process.env.MOZU_MC_JAR ||
    'D:/mozu/work/l13/gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar';
  let vanilla;
  if (fs.existsSync(mcPath)) {
    const mc = archive(mcPath);
    vanilla = vanillaTables(mc, ['simple_dungeon', 'village/village_weaponsmith']);
  } else {
    vanilla = { skipped: true, reason: '缺少原版客户端 JAR，设置 MOZU_MC_JAR 以提供原版箱对照' };
  }

  // —— 三路径在 dungeon_pockets 的判定（用模型函数计算）——
  const sampleWdaTable = 'dungeons_arise:chests/merchant_campsite/merchant_campsite_map';
  const sampleVanillaTable = 'minecraft:chests/simple_dungeon';
  const analysis = {
    sampleWdaTable,
    affixItem: {
      ruleForWda: firstMatch(CONFIG.affixItemRules, sampleWdaTable),
      ruleForVanilla: firstMatch(CONFIG.affixItemRules, sampleVanillaTable),
      pocketEntriesAvailable: affixEntries.pocketCandidates,
      injectsInPocket: affixEntries.pocketCandidates > 0,
    },
    convert: {
      ruleForWda: firstMatch(CONFIG.convertRules, sampleWdaTable),
      ruleForBlockDrop: firstMatch(CONFIG.convertRules, 'minecraft:blocks/stone'),
      pocketClamp: CONFIG.convertRarities[POCKET_DIM] || null,
    },
    gem: {
      ruleForWda: firstMatch(CONFIG.gemRules, sampleWdaTable),
      ruleForVanilla: firstMatch(CONFIG.gemRules, sampleVanillaTable),
      pocketCandidates: gems.pocketCandidates,
      pocketClamp: CONFIG.gemDimRarities[POCKET_DIM] || null,
    },
    // 维度配置能否区分口袋内不同门级：GEM_DIM_RARITIES / AFFIX_CONVERT_RARITIES 只按维度键，无门级键
    tierDistinguishableByDimension: false,
    pocketListedInConvertRarities: Object.keys(CONFIG.convertRarities).includes(POCKET_DIM),
    pocketListedInGemRarities: Object.keys(CONFIG.gemDimRarities).includes(POCKET_DIM),
  };

  return {
    schema: 1,
    generatedAt: new Date().toISOString(),
    jars: {
      apotheosis: { sha256: apoth.sha256, ok: apoth.sha256 === SHA.apotheosis },
      placebo: { sha256: placebo.sha256, ok: placebo.sha256 === SHA.placebo },
      dungeons_arise: { sha256: wda.sha256, ok: wda.sha256 === SHA.wda },
    },
    globalLootModifiers: mods,
    configDefaults: CONFIG,
    bytecode: BYTECODE,
    gems,
    affixLootEntries: affixEntries,
    wdaTables: { merchant_campsite: wdaTables0(wda, 'merchant_campsite'), monastery: wdaTables0(wda, 'monastery'), thornborn_towers: wdaTables0(wda, 'thornborn_towers') },
    vanillaControl: vanilla,
    analysis,
    pocketDimension: POCKET_DIM,
  };
}

// helper used above
function wdaTables0(jar, dir) {
  const out = {};
  const prefix = 'data/dungeons_arise/loot_tables/chests/' + dir + '/';
  for (const n of jar.names.filter((x) => x.startsWith(prefix) && x.endsWith('.json'))) {
    const id = 'dungeons_arise:' + n.slice('data/dungeons_arise/loot_tables/'.length).replace('.json', '');
    const raw = JSON.parse(jar.read(n).toString('utf8'));
    out[id] = lootTableSummary(raw, id);
  }
  return out;
}

if (require.main === module) {
  const evidence = buildEvidence();
  if (process.argv.includes('--write')) {
    const out = path.join(__dirname, 'loot-injection-review.json');
    fs.writeFileSync(out, JSON.stringify(evidence, null, 1) + '\n');
    console.log('wrote ' + out);
  } else {
    console.log(JSON.stringify(evidence, null, 1));
  }
}

module.exports = {
  buildEvidence, parseRule, matchesRule, firstMatch, dimMatches, isCategorizable,
  CONFIG, SHA, POCKET_DIM, lootTableSummary, wdaTables0,
};
