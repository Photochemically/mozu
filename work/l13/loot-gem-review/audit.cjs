'use strict';
// B4 神化宝石来源、品质与收益审计（静态）。
// 只读锁定 Apotheosis JAR 与已提交证据（loot-injection-review / apo-tower-review），
// 核对宝石候选、品质权重、运气与阶段限制、三个来源的叠加关系，以及升级/拆解/镶嵌成本。
// 不启动游戏、不改实例。输出脱敏 results.json 与命令行摘要。
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');

const { archive } = require('../audit-lib.cjs');
const apoEvidence = require('../loot-injection-review/loot-injection-review.json');
const towerEvidence = require('../apo-tower-review/apo-tower-review.json');

const OUT = path.join(__dirname, 'results.json');
const APO_DEFAULT = 'C:/mods/Apotheosis-1.20.1-7.4.8.jar';
const APO_SHA = '5ed8c17cf62837bb649d1054e3e4fe93c4d9bdec98fe9f332e2637a260da30da';
const POCKET_DIM = 'dimdoors:dungeon_pockets';

// —— 打开锁定 Apotheosis JAR ——
function openApo(file = process.env.MOZU_APO_JAR || APO_DEFAULT) {
  const jar = archive(file);
  assert.equal(jar.sha256, APO_SHA, 'Apotheosis JAR digest mismatch');
  return jar;
}
function readJson(jar, file) { return JSON.parse(jar.read(file).toString('utf8')); }

const { dimMatches, firstMatch, parseRule, passesRoll, clamp, TOWER, VANILLA } =
  require('../loot-injection-review/audit-loot-injection.cjs');
const { runtime } = require('./runtime.cjs');
const { encode } = require('../loot-budget/analyze.cjs');
const prices = require('../loot-valuation/values.json').items;
const order = ['common', 'uncommon', 'rare', 'epic', 'mythic', 'ancient'];
const adventure = [{type: 'apotheosis:module', module: 'adventure'}];
const round = n => Number(n.toFixed(8));
const total = ns => ns.reduce((s,n) => s+n, 0);

function summarizeBonus(b) {
  const keys = Object.keys(b.values);
  assert(keys.length && keys.every(k => order.includes(k)));
  const at = b.gem_class.key;
  if (b.type === 'apotheosis:mob_effect') {
    for (const v of Object.values(b.values)) {
      assert([v.duration, v.amplifier, v.cooldown].every(Number.isInteger));
    }
    return {at, effect:b.mob_effect, target:b.target, values:b.values};
  }
  const stats = Object.values(b.values);
  assert(stats.every(Number.isFinite));
  return {at, stat:b.attribute || b.damage_type || b.type, operation:b.operation || b.type,
    range:[Math.min(...stats), Math.max(...stats)]};
}

function readGems(jar) {
  const files = jar.names.filter(n => n.startsWith('data/apotheosis/gems/') && n.endsWith('.json')).sort();
  return files.map(file => {
    const g = readJson(jar, file);
    assert(Number.isInteger(g.weight) && g.weight >= 0 && Number.isFinite(g.quality), file);
    assert(Array.isArray(g.dimensions) && g.bonuses.length);
    const gem = {
      variant: g.variant || path.basename(file, '.json'), file,
      weight:g.weight, quality:g.quality, dimensions:g.dimensions, unique:!!g.unique,
      minRarity:g.min_rarity || null, maxRarity:g.max_rarity || null,
      conditional:(g.conditions || []).map(c => {
        if (c.type === 'apotheosis:module' && c.module) return 'module:'+c.module;
        if (c.type === 'forge:mod_loaded' && c.modid) return 'mod_loaded:'+c.modid;
        throw Error('Unknown condition in '+file);
      }),
      stages:g.stages ?? null,
      bonusTypes:[...new Set(g.bonuses.map(b => b.type))]
    };
    // Only the pocket pool is priced. The first attribute bonus supplies missing bounds.
    if (dimMatches(g.dimensions, POCKET_DIM)) {
      assert.equal(g.bonuses[0].type, 'apotheosis:attribute');
      const supported = order.filter(k => Object.hasOwn(g.bonuses[0].values, k));
      assert.deepEqual(supported, order);
      gem.effectiveRange = [gem.minRarity || supported[0], gem.maxRarity || supported.at(-1)];
      gem.bonuses = g.bonuses.map(summarizeBonus);
    }
    return gem;
  });
}

function pocketPool(gems) {
  const pool = gems.filter(g => dimMatches(g.dimensions, POCKET_DIM));
  assert.equal(pool.length, towerEvidence.gems.pocketCandidates);
  assert.equal(pool.length, apoEvidence.gems.pocket);
  assert.equal(new Set(pool.map(g => g.variant)).size, pool.length);
  for (const g of pool) {
    assert(!g.conditional.length && g.stages === null, 'Check load and stage eligibility: '+g.file);
    assert.deepEqual(g.effectiveRange, [order[0], order.at(-1)]);
    assert.deepEqual([g.weight, g.quality], [10, 0]);
  }
  return pool;
}

function readRarities(jar) {
  return order.map(id => {
    const r = readJson(jar, 'data/apotheosis/rarities/'+id+'.json');
    return {id, ordinal:r.ordinal, weight:r.weight, quality:r.quality, material:r.material};
  });
}

function distribution(rows, luck) {
  assert(Number.isFinite(luck));
  const weights = rows.map(r => Math.max(0, r.weight + Math.trunc(Math.fround(Math.fround(luck)*Math.fround(r.quality)))));
  const sum = total(weights);
  assert(sum>0);
  return Object.fromEntries(rows.map((r,i) => [r.id, weights[i]/sum]));
}

function rarityDistribution(rows) {
  assert.deepEqual(rows.map(({material,...r}) => r), towerEvidence.rarity.rows);
  const distributionLuck0 = distribution(rows, 0);
  assert.deepEqual(distributionLuck0, towerEvidence.rarity.distributionLuck0);
  return {totalWeight:total(rows.map(r => r.weight)), distributionLuck0};
}

function dustYields(jar) {
  return order.map(id => {
    const r = readJson(jar, 'data/apotheosis/recipes/salvaging/'+id+'_gem_dust.json');
    assert.equal(r.type, 'apotheosis:salvaging');
    assert.deepEqual(r.conditions, adventure);
    assert.deepEqual(r.input, {type:'apotheosis:gem', rarity:'apotheosis:'+id});
    assert.equal(r.outputs.length, 1);
    const o = r.outputs[0], min=o.min_count, max=o.max_count;
    assert.equal(o.stack.item, 'apotheosis:gem_dust');
    assert.equal(o.stack.count ?? 1, 1);
    assert(Number.isInteger(min) && min>=1 && Number.isInteger(max) && max>=min);
    return {rarity:id, min, max, avg:(min+max)/2};
  });
}

function crafting(r) {
  assert.equal(r.type, 'minecraft:crafting_shaped');
  assert.deepEqual(r.conditions, adventure);
  const cost = {};
  for (const key of r.pattern.join('')) {
    if (key === ' ') continue;
    const ing = r.key[key];
    assert(ing.item || ing.tag);
    const id = ing.item || '#'+ing.tag;
    cost[id] = (cost[id] || 0) + 1;
  }
  return {cost, result:r.result};
}

function recipes(jar) {
  const read = f => readJson(jar, 'data/apotheosis/recipes/'+f+'.json');
  const add = read('add_sockets');
  assert.equal(add.type, 'apotheosis:add_sockets');
  assert.deepEqual(add.conditions, adventure);
  const sigilOfSocketing = crafting(read('sigil_of_socketing'));
  assert.equal(add.input.item, sigilOfSocketing.result.item);
  return {gemFusedSlate:crafting(read('gem_fused_slate')), sigilOfSocketing,
    addSockets:{input:add.input, maxSockets:add.max_sockets},
    gemCuttingTable:crafting(read('gem_cutting_table')), salvagingTable:crafting(read('salvaging_table'))};
}

// Valid unsocketed pocket gems only. Material identifiers do not establish obtainability.
function upgrade(i) {
  assert(Number.isInteger(i) && i>=0 && i<order.length);
  if (i===order.length-1) return null;
  const materials = {[order[i]]:3, [order[i+1]]:1};
  if (i>0) materials[order[i-1]]=9;
  return {from:order[i], to:order[i+1], matchingGems:2, dust:1+2*i, oneOf:materials};
}

function canUpgrade(a, b, dust, material, count) {
  if (!a.unsocketed || !b.unsocketed || !a.variant || a.variant!==b.variant ||
      a.rarity!==b.rarity || !order.includes(a.rarity)) return false;
  const u = upgrade(order.indexOf(a.rarity));
  return !!u && Object.hasOwn(u.oneOf, material) && Number.isInteger(count) && count>=u.oneOf[material]
    && Number.isInteger(dust) && dust>=u.dust;
}

function valuation(dust, dist) {
  const dustValue = prices['apotheosis:gem_dust'].value;
  const proposed = {common:4, uncommon:6, rare:10, epic:16, mythic:24, ancient:40};
  const rows = dust.map((d,i) => {
    const cut = upgrade(i);
    return {rarity:d.rarity, dustYield:[d.min,d.max], averageSalvage:d.avg*dustValue,
      proposedValue:proposed[d.rarity], upgrade:cut && {...cut,
        inputPointsExcludingMaterial:cut.matchingGems*proposed[d.rarity]+cut.dust*dustValue}};
  });
  const mean = field => round(total(rows.map(r => r[field]*dist[r.rarity])));
  return {dustValue, proposalOnly:true, rows, expectedGem:mean('proposedValue'),
    expectedSalvageInstead:mean('averageSalvage')};
}

// For a native entry the pool has already selected it. A list modifier gets one request per root.
const config = apoEvidence.bytecode.defaultLists;
const rules = config['Gem Loot Rules'].map(parseRule);
function threshold(root) {
  const chance = firstMatch(rules, root)?.chance ?? null;
  if (apoEvidence.tables[root]) assert.equal(chance, apoEvidence.tables[root].whenTopLevel.gemThreshold);
  return chance;
}

function trace(source, {root, draw, player, candidates, full}={}) {
  assert(['modifier','native','frame'].includes(source));
  if (source==='modifier') {
    assert(typeof root==='string' && draw>=0 && draw<1);
    if (!passesRoll(firstMatch(rules,root), draw)) return 'no-request';
  }
  if (source!=='frame' && !player) return 'no-player';
  assert(Number.isInteger(candidates) && candidates>=0);
  if (!candidates) return {native:'unguarded-selection', modifier:'empty-stack', frame:'frame-rejected'}[source];
  if (source==='frame') return 'frame-stack';
  return full ? 'full-container' : 'generated-fill-unconfirmed';
}

function towerPool(jar, value) {
  const table = readJson(jar, 'data/apotheosis/loot_tables/chests/tome_tower.json');
  assert.deepEqual(table.conditions, adventure);
  assert.equal(table.pools.length, 1);
  const pool = table.pools[0];
  assert(!pool.conditions?.length && pool.entries.every(e => !e.conditions?.length && e.weight>0));
  assert.deepEqual(pool.rolls,{min:5,max:9,type:'minecraft:uniform'});
  assert.deepEqual(pool.bonus_rolls,{min:0,max:3});
  const gems = pool.entries.filter(e => e.type==='apotheosis:random_gem');
  assert.deepEqual(gems, [{type:'apotheosis:random_gem',weight:80,quality:5}]);
  const sum = total(pool.entries.map(e => e.weight)), p = gems[0].weight/sum;
  const rolls = Array.from({length:pool.rolls.max-pool.rolls.min+1}, (_,i) => i+pool.rolls.min);
  const n = total(rolls)/rolls.length*p;
  const hit = 1-total(rolls.map(r => (1-p)**r))/rolls.length;
  const frames = Object.values(towerEvidence.towers).map(t => t.frames.length);
  assert.deepEqual(frames,[4,4,4,4]);
  const extra = threshold(TOWER);
  return {table:TOWER, rolls:pool.rolls, entry:gems[0], totalWeight:sum, perRoll:round(p),
    atLeastOneNativeSelection:round(hit), meanNativeSelections:round(n), extraThreshold:extra,
    eligibleChestPointsBeforeFill:round((n+extra)*value), framesPerTower:frames[0],
    eligibleFramePoints:round(frames[0]*value)};
}

function buildingPressure(layouts, value) {
  const byMap = new Map();
  for (const {structure, tables} of layouts) {
    const counts = Object.entries(tables);
    // No nested loot references are counted. These are potential top-level calls only.
    const requests = total(counts.map(([root,n]) => {
      assert(root.startsWith('dungeons_arise:chests/') && Number.isInteger(n) && n>0);
      const chance = threshold(root);
      assert.equal(chance, 0.20);
      return n*chance;
    }));
    assert(requests>0);
    if (!byMap.has(structure)) byMap.set(structure, []);
    byMap.get(structure).push({roots:total(Object.values(tables)), requests});
  }
  return [...byMap].map(([structure,rows]) => {
    const range = f => [round(Math.min(...rows.map(f))), round(Math.max(...rows.map(f)))];
    return {structure, layouts:rows.length, roots:range(x=>x.roots),
      meanRequests:range(x=>x.requests), eligiblePointsBeforeFill:range(x=>x.requests*value)};
  });
}

function sourcesSummary(jar, value) {
  assert.equal(apoEvidence.dimension, POCKET_DIM);
  const gemClampPocket = clamp(config['Gem Dimensional Rarities'], POCKET_DIM);
  assert.equal(gemClampPocket, apoEvidence.gemClamp);
  assert.equal(gemClampPocket, null, 'Recalculate clamped distribution');
  const layouts = [...require('../loot-valuation/building/observed.json').layouts,
    ...require('../loot-valuation/building/layouts.json'), require('../loot-budget/palace.json')];
  const roots = ['dungeons_arise:chests/merchant_campsite/merchant_campsite_map', VANILLA, TOWER];
  return {dimension:POCKET_DIM, gemClampPocket, thresholds:Object.fromEntries(roots.map(id => [id,threshold(id)])),
    scenario:'零运气、每个箱位均以顶层表请求一次、可找到玩家且候选有效。填箱前单列压力，未计入分配与拆解。',
    wda:buildingPressure(layouts,value), tower:towerPool(jar,value)};
}

function generate({checkInstance=false}={}) {
  const {jar, evidence} = runtime({checkInstance});
  assert.equal(jar.sha256, APO_SHA);
  const gems = readGems(jar), pool = pocketPool(gems);
  const rarities = readRarities(jar), {distributionLuck0} = rarityDistribution(rarities);
  const estimate = valuation(dustYields(jar), distributionLuck0);
  return {schema:2, dimension:POCKET_DIM, evidence, rarities, distributionLuck0,
    pocketPool:{count:pool.length, gems:pool},
    dimensionSpecificGems:gems.filter(g => !dimMatches(g.dimensions, POCKET_DIM)),
    socketing:recipes(jar), valuation:estimate, sources:sourcesSummary(jar,estimate.expectedGem),
    pendingFieldTest:['实物稀有度与实际候选','玩家与自动开箱、满箱及后续修改器','原表、全局追加与展示框分别计数','升级材料可得性和实际返还']};
}

if (require.main===module) {
  const flags = process.argv.slice(2);
  assert(flags.every(s => ['--check-instance','--write'].includes(s)), 'Unknown option');
  const data = generate({checkInstance:flags.includes('--check-instance')});
  const body = encode(data);
  if (flags.includes('--write')) fs.writeFileSync(OUT,body);
  else assert.deepEqual(data, JSON.parse(fs.readFileSync(OUT,'utf8')), 'Gem audit drift');
  console.log('Verified', data.evidence.verified.length, 'additional methods,', data.pocketPool.count,
    'candidates,', data.sources.wda.length, 'WDA structures');
}
module.exports = {openApo, readGems, readRarities, dustYields, recipes, rarityDistribution, distribution,
  pocketPool, upgrade, canUpgrade, valuation, trace, threshold, buildingPressure, generate, POCKET_DIM};
