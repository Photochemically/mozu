'use strict';
// B4 神化词缀装备拆解与回收估值（静态）。
// 只读锁定 Apotheosis 7.4.8 JAR（data/apotheosis/recipes/salvaging|reforging|rarities）与已提交证据
// （loot-gear-review / loot-gem-review / loot-budget/quality）。核对拆解配方、匹配与消耗方法、
// 稀有度材料、耐久折算与随机区间；区分拆解与先取宝石。默认只读，--write 才重建 results.json。
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');

const { archive } = require('../audit-lib.cjs');
const values = require('../loot-valuation/values.json');

const OUT = path.join(__dirname, 'results.json');
const APO_DEFAULT = 'C:/mods/Apotheosis-1.20.1-7.4.8.jar';
const APO_SHA = '5ed8c17cf62837bb649d1054e3e4fe93c4d9bdec98fe9f332e2637a260da30da';

function openApo(file = process.env.MOZU_APO_JAR || APO_DEFAULT) {
  const jar = archive(file);
  assert.equal(jar.sha256, APO_SHA, 'Apotheosis JAR digest mismatch');
  return jar;
}
function readJson(jar, file) { return JSON.parse(jar.read(file).toString('utf8')); }

// —— 拆解配方：data/apotheosis/recipes/salvaging/*.json ——
// 输入两类：gem（→ 尘）与 affix_item（→ 稀有度材料）；另有马铠硬编码条目。
function readSalvageRecipes(jar) {
  const files = jar.names.filter(n => n.startsWith('data/apotheosis/recipes/salvaging/') && n.endsWith('.json')).sort();
  const gemDust = {}, material = {}, horseArmor = [];
  for (const f of files) {
    const j = readJson(jar, f);
    assert(j.input && Array.isArray(j.outputs), 'Unexpected salvage recipe: ' + f);
    const rec = {
      file: f.replace('data/apotheosis/recipes/salvaging/', ''),
      input: j.input,
      outputs: j.outputs.map(o => ({ item: o.stack.item, min: o.min_count, max: o.max_count })),
    };
    if (j.input.type === 'apotheosis:gem') gemDust[j.input.rarity] = rec;
    else if (j.input.type === 'apotheosis:affix_item') material[j.input.rarity] = rec;
    else if (j.input.item && /horse_armor$/.test(j.input.item)) horseArmor.push(rec);
    else throw Error('Unrecognized salvage input: ' + f);
  }
  return { gemDust, material, horseArmor };
}

// —— 拆解匹配与消耗（字节码静态核对，javap 证据）——
const MATCHING = {
  source: 'javap dev.shadowsoffire.apotheosis.util.AffixItemIngredient.test',
  rule: '输入栈须同时满足：1) AffixHelper.getAffixes(stack).size() > 0（带词缀）；2) getRarity(stack).isBound()；3) rarity == 配方稀有度。',
  durabilityIgnored: '匹配不检查耐久、镶孔、宝石或附魔；只认词缀与稀有度。',
};
const DURABILITY_SCALING = {
  source: 'javap SalvagingMenu.getSalvageCounts / getSalvageCount',
  formula: 'scaledMax = max(min, (max * remaining) / maxDamage)，整数除法（截断）；remaining = maxDamage - damageValue。仅对 isDamageableItem() 为真的输入生效。',
  randomRoll: 'getSalvageCount 用 RandomSource.m_216339_(min, scaledMax + 1)，即 [min, scaledMax] 闭区间均匀取整。',
  noExtraReturn: '拆解只产出配方 outputs（材料或尘）；空孔、已镶宝石、附魔均不额外返还，输入被消耗销毁。先取宝石须用 sigil_of_withdrawal。',
};

// —— 耐久情景：材料配方 min=1, max=4 ——
function scaledMax(min, max, remainingFrac) {
  return Math.max(min, Math.floor(max * remainingFrac));
}
function durabilityScenarios(min = 1, max = 4) {
  const rows = [];
  for (const [label, frac] of [['满耐久', 1.0], ['四分之三', 0.75], ['半损', 0.5], ['四分之一', 0.25], ['近损坏', 0.001]]) {
    const hi = scaledMax(min, max, frac);
    const avg = (min + hi) / 2;
    rows.push({ label, remainingFrac: frac, range: [min, hi], avg });
  }
  return rows;
}

// —— 稀有度材料候选价（提案，非原件事实）——
// 锚点：gem_dust = 2（values.json 已定价）。材料按稀有度单调递增，与 values.json 锚点一致。
// 未知项保留 null；ancient_material 无拆解配方（只有 5 份 material 配方），无法经拆解获得。
const MATERIAL_CANDIDATE = {
  'apotheosis:common_material': 2,
  'apotheosis:uncommon_material': 3,
  'apotheosis:rare_material': 5,
  'apotheosis:epic_material': 8,
  'apotheosis:mythic_material': 12,
  'apotheosis:ancient_material': null, // 无拆解配方，候选价暂不给出
};
function existingValue(item) {
  const v = values.items[item];
  return v ? v.value : null;
}

// —— 每件词缀装备的拆解回收价 = 材料候选价 × 期望材料数（按耐久情景）——
function salvageValuePerItem(materialValue, scenarioAvg) {
  return materialValue == null ? null : Math.round(materialValue * scenarioAvg * 100) / 100;
}

// —— 回收去向：材料 → 宝石切割升级 / 重铸 ——
// 切割升级成本来自 javap GemCuttingMenu$RarityUpgrade.matches（2 颗同品种同稀有度宝石 + 粉尘 + 材料 ≥3）。
function recyclingSinks(jar) {
  const reforging = {};
  for (const r of ['common', 'uncommon', 'rare', 'epic', 'mythic']) {
    const j = readJson(jar, 'data/apotheosis/recipes/reforging/' + r + '.json');
    reforging['apotheosis:' + r] = { materialCost: j.material_cost, sigilCost: j.sigil_cost, levelCost: j.level_cost };
  }
  const upgradeDustCost = {};
  for (const r of ['common', 'uncommon', 'rare', 'epic', 'mythic', 'ancient']) {
    const ordinal = ['common', 'uncommon', 'rare', 'epic', 'mythic', 'ancient'].indexOf(r);
    upgradeDustCost['apotheosis:' + r] = 1 + ordinal * 2;
  }
  return {
    gemCuttingUpgrade: { note: '2 颗同品种同稀有度宝石 + 粉尘(1+2×ordinal) + 3 份同稀有度材料 → 高一档宝石', upgradeDustCost },
    reforging,
    note: '回收材料可同时供宝石切割升级与词缀重铸；两者为可选工艺，不把材料价值叠加到装备使用价值或宝石价值。',
  };
}

// —— 代表性装备（复用 loot-gear-review 证据）——
const REPRESENTATIVE = [
  { structure: 'shiraz_palace', item: 'minecraft:diamond_chestplate', note: '宫殿 elite/normal 附魔甲' },
  { structure: 'shiraz_palace', item: 'minecraft:netherite_chestplate', note: '宫殿 elite/normal，未定价' },
  { structure: 'bandit_towers', item: 'minecraft:iron_chestplate', note: '强盗塔 barrels/normal/rooms 白板铁甲' },
  { structure: 'bandit_towers', item: 'minecraft:diamond_chestplate', note: '强盗塔 treasure 附魔甲' },
  { structure: 'plague_asylum', item: 'minecraft:iron_chestplate', note: '收容所 cells/normal 铁甲' },
  { structure: 'plague_asylum', item: 'minecraft:chainmail_chestplate', note: '收容所 cells，未定价' },
];

function main({ write = false } = {}) {
  const jar = openApo();
  const recipes = readSalvageRecipes(jar);
  const scenarios = durabilityScenarios(1, 4);
  const sinks = recyclingSinks(jar);

  // 按稀有度 × 耐久情景的拆解回收价
  const rarityOrder = ['apotheosis:common', 'apotheosis:uncommon', 'apotheosis:rare', 'apotheosis:epic', 'apotheosis:mythic', 'apotheosis:ancient'];
  const salvageMatrix = rarityOrder.map(rarity => {
    const mat = 'apotheosis:' + rarity.split(':')[1] + '_material';
    const materialValue = MATERIAL_CANDIDATE[mat];
    const perItem = scenarios.map(s => ({ scenario: s.label, salvageValue: salvageValuePerItem(materialValue, s.avg) }));
    return { rarity, materialItem: mat, materialCandidateValue: materialValue, hasRecipe: !!recipes.material[rarity], perItem };
  });

  const representative = REPRESENTATIVE.map(r => ({
    ...r,
    existingValue: existingValue(r.item),
    note: r.note + '；词缀经转换后可拆解，拆解回收价见 salvageMatrix（与稀有度、耐久相关，与基础物品无关）。',
  }));

  const out = {
    schema: 1,
    title: 'B4 神化词缀装备拆解与回收估值',
    baseline: process.env.SALVAGE_AUDIT_BASELINE || '924fd5891c7a764ea70b4106bef9663217770d5d',
    date: '2026-12-19',
    note: [
      '只读锁定 Apotheosis JAR 与已提交证据 loot-gear-review / loot-gem-review / loot-budget/quality。',
      '区分原件事实（拆解配方/字节码）、条件推算（耐久折算）与设计建议（材料候选价）。',
      '拆解回收价独立于装备使用价值、词缀强化分与宝石价值，不与它们相加。',
    ].join(''),
    matching: MATCHING,
    durabilityScaling: DURABILITY_SCALING,
    salvageRecipes: {
      gemDust: Object.fromEntries(Object.entries(recipes.gemDust).map(([k, v]) => [k, v.outputs])),
      material: Object.fromEntries(Object.entries(recipes.material).map(([k, v]) => [k, v.outputs])),
      horseArmor: recipes.horseArmor.map(r => ({ input: r.input.item, outputs: r.outputs })),
      materialRecipeMissingAncient: !recipes.material['apotheosis:ancient'],
    },
    durabilityScenarios: scenarios,
    materialCandidateValues: MATERIAL_CANDIDATE,
    salvageMatrix,
    recycling: sinks,
    representative,
    pendingFieldTest: [
      '拆解实际返回数量是否与字节码折算一致（满耐久/半损/近损坏实测）',
      '已镶宝石是否随拆解销毁（sigil_of_withdrawal 先取出才能保留）',
      'ancient 词缀装备无法拆解（无 ancient_material 配方）是否属实',
      '重铸 sigil 与经验等级的实际消耗',
    ],
  };

  if (write) {
    fs.writeFileSync(OUT, JSON.stringify(out, null, 2) + '\n');
    console.log('Wrote ' + OUT);
  }
  return out;
}

module.exports = {
  openApo, readJson, readSalvageRecipes, scaledMax, durabilityScenarios, salvageValuePerItem,
  recyclingSinks, existingValue, main, APO_SHA, MATCHING, DURABILITY_SCALING, MATERIAL_CANDIDATE, REPRESENTATIVE,
};
if (require.main === module) {
  const write = process.argv.includes('--write');
  const result = main({ write });
  if (!write) {
    // 只读模式：与已提交结果比对，漂移则失败
    const existing = JSON.parse(fs.readFileSync(OUT, 'utf8'));
    assert.deepEqual(result, existing, 'Salvage evidence drift — rerun with --write to rebuild');
    console.log('Verified salvage audit against committed results.json (read-only)');
  }
}
