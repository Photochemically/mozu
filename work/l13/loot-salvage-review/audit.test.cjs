'use strict';
// B4 神化词缀装备拆解回收 · 回归测试。
// 覆盖：匹配失败、耐久边界、取整、无重复计价、结果复算。缺原件或指纹不符须明确失败，不得跳过。
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const S = require('./audit.cjs');

// —— 单元测试（合成，不依赖原件）——

test('耐久折算：满耐久/半损/近损坏的产出上限', () => {
  assert.equal(S.scaledMax(1, 4, 1.0), 4);   // 满耐久 → 4
  assert.equal(S.scaledMax(1, 4, 0.5), 2);   // 半损 → 2
  assert.equal(S.scaledMax(1, 4, 0.001), 1); // 近损坏 → 下限 1
});

test('取整：整数除法截断（floor），下限钳制', () => {
  assert.equal(S.scaledMax(1, 4, 0.75), 3);  // 4×0.75=3
  assert.equal(S.scaledMax(1, 4, 0.26), 1);  // 4×0.26=1.04 → 截断 1
  assert.equal(S.scaledMax(1, 4, 0.24), 1);  // 4×0.24=0.96 → 截断 0 → 钳制 1
  assert.equal(S.scaledMax(2, 6, 0.5), 3);   // 6×0.5=3
});

test('耐久情景表：半损与近损坏不合并，近损坏塌到下限', () => {
  const rows = S.durabilityScenarios(1, 4);
  const half = rows.find(r => r.label === '半损');
  const broken = rows.find(r => r.label === '近损坏');
  assert.deepEqual(half.range, [1, 2]);
  assert.deepEqual(broken.range, [1, 1]);
  assert.equal(broken.avg, 1);
});

test('无重复计价：ancient 材料无配方，拆解回收价为 null（不与使用价值相加）', () => {
  assert.equal(S.salvageValuePerItem(null, 2.5), null);
  // 材料候选价是独立提案，不叠加到装备使用价值；ancient 无拆解配方故候选价为 null
  assert.equal(S.MATERIAL_CANDIDATE['apotheosis:ancient_material'], null);
  assert.equal(S.MATERIAL_CANDIDATE['apotheosis:common_material'], 2);
});

test('既有估价：只有 gem_dust 与 gem_fused_slate 已定价，稀有度材料均未定价', () => {
  assert.equal(S.existingValue('apotheosis:gem_dust'), 2);
  assert.equal(S.existingValue('apotheosis:gem_fused_slate'), 5);
  for (const m of ['common_material', 'uncommon_material', 'rare_material', 'epic_material', 'mythic_material', 'ancient_material']) {
    assert.equal(S.existingValue('apotheosis:' + m), null, m + ' 应未定价');
  }
});

// —— 真实数据（缺原件/指纹不符会直接抛错失败，不跳过）——

test('真实：锁定 Apotheosis JAR 指纹与原件一致', () => {
  const jar = S.openApo();
  assert.equal(jar.sha256, S.APO_SHA);
});

test('真实：拆解配方 15 份 = 6 宝石尘 + 5 材料 + 4 马铠，且无 ancient 材料配方', () => {
  const jar = S.openApo();
  const r = S.readSalvageRecipes(jar);
  assert.equal(Object.keys(r.gemDust).length, 6);
  assert.equal(Object.keys(r.material).length, 5);
  assert.equal(r.horseArmor.length, 4);
  assert.equal(r.material['apotheosis:ancient'], undefined, 'ancient 词缀装备无拆解配方');
  // 材料配方输出为稀有度材料，1~4 件
  for (const rarity of Object.keys(r.material)) {
    const out = r.material[rarity].outputs[0];
    assert.deepEqual([out.min, out.max], [1, 4]);
    assert.equal(out.item, 'apotheosis:' + rarity.split(':')[1] + '_material');
  }
});

test('真实：宝石尘拆解产量与宝石审计一致', () => {
  const jar = S.openApo();
  const r = S.readSalvageRecipes(jar);
  const expect = {
    'apotheosis:common': [1, 2], 'apotheosis:uncommon': [1, 3], 'apotheosis:rare': [2, 4],
    'apotheosis:epic': [2, 5], 'apotheosis:mythic': [3, 6], 'apotheosis:ancient': [4, 10],
  };
  for (const [rarity, [min, max]] of Object.entries(expect)) {
    const out = r.gemDust[rarity].outputs[0];
    assert.deepEqual([out.min, out.max], [min, max], rarity);
    assert.equal(out.item, 'apotheosis:gem_dust');
  }
});

test('真实：重铸配方材料成本 1~2、宝石切割升级粉尘成本 1+2×ordinal', () => {
  const jar = S.openApo();
  const sinks = S.recyclingSinks(jar);
  assert.equal(sinks.reforging['apotheosis:common'].materialCost, 1);
  assert.equal(sinks.reforging['apotheosis:mythic'].materialCost, 2);
  assert.deepEqual(sinks.gemCuttingUpgrade.upgradeDustCost, {
    'apotheosis:common': 1, 'apotheosis:uncommon': 3, 'apotheosis:rare': 5,
    'apotheosis:epic': 7, 'apotheosis:mythic': 9, 'apotheosis:ancient': 11,
  });
});

test('结果复算：只读模式与已提交 results.json 一致', () => {
  const result = S.main({ write: false });
  const committed = JSON.parse(fs.readFileSync(path.join(__dirname, 'results.json'), 'utf8'));
  assert.deepEqual(result, committed, '审计结果漂移，--write 重建');
});
