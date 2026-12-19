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

test('重铸三槽倍率与切割三种材料方案，远古封顶', () => {
  const jar = S.openApo();
  const sinks = S.recyclingSinks(jar);
  assert.deepEqual(sinks.reforging['apotheosis:common'].map(x=>x.materialCost),[1,2,3]);
  assert.deepEqual(sinks.reforging['apotheosis:mythic'].map(x=>[x.materialCost,x.sigilCost,x.levelRequirement]),
    [[2,5,50],[4,10,100],[6,15,150]]);
  assert.deepEqual(Object.values(sinks.cutting).map(x=>x.dust),[1,3,5,7,9]);
  assert.deepEqual(sinks.cutting.rare.oneOf,{rare:3,epic:1,uncommon:9});
  assert.equal(sinks.cutting.ancient,undefined);
});

test('匹配须同时存在有效词缀、绑定稀有度和对应配方，附魔和镶嵌本身不够',()=>{
  const recipes=S.readSalvageRecipes(S.openApo());
  const rows=Object.values(recipes.material);
  const stack={id:'minecraft:iron_chestplate',bound:true,affixes:1,rarity:'apotheosis:rare'};
  assert.equal(S.findRecipe(rows,stack).outputs[0].item,'apotheosis:rare_material');
  for(const change of [{bound:false},{affixes:0,gems:2,enchantments:3},{rarity:'apotheosis:ancient'}])
    assert.equal(S.findRecipe(rows,{...stack,...change}),null);
});

test('多条匹配配方只选第一条，不相加马铠和词缀材料',()=>{
  const r=S.readSalvageRecipes(S.openApo());
  const a=r.horseArmor[0], b=r.material['apotheosis:rare'];
  const item={id:a.input.item,bound:true,affixes:1,rarity:'apotheosis:rare'};
  assert.equal(S.findRecipe([a,b],item),a);
  assert.equal(S.findRecipe([b,a],item),b);
});

test('按原整数运算检查奇数耐久、不可损坏和越界',()=>{
  assert.equal(S.byDamage(1,4,101,51),1);
  assert.equal(S.byDamage(1,4,101,50),2);
  assert.equal(S.byDamage(1,4,0,0),4);
  assert.throws(()=>S.byDamage(1,4,100,101));
});

test('取出符配方保留材料和批量',()=>{
  const token=S.recyclingSinks(S.openApo()).withdrawal;
  assert.deepEqual(token.cost,{'apotheosis:gem_fused_slate':4,'minecraft:blaze_rod':1,
    '#forge:ender_pearls':2,'minecraft:lava_bucket':1,'apotheosis:gem_dust':1});
  assert.equal(token.result.count,4);
});

test('直接来源逐项取证，面值、使用价值与拆解估价各列',()=>{
  const out=require('./results.json');
  assert.equal(out.representative.length,6);
  const chest=out.representative.find(x=>x.item==='minecraft:netherite_chestplate');
  assert.equal(chest.face,120);
  assert.equal(out.representative.find(x=>x.item==='minecraft:chainmail_chestplate').face,5);
  const diamond=out.representative.find(x=>x.structure==='shiraz_palace' && x.item==='minecraft:diamond_chestplate');
  assert.deepEqual([...new Set(diamond.direct.map(x=>x.table.split('_').at(-1)))].sort(),['rooms','towers','treasure']);
  assert.deepEqual(diamond.direct.filter(x=>x.table.endsWith('_towers')).map(x=>x.pool).sort(),[2,4]);
  assert.deepEqual(out.salvageMatrix.slice(0,5).map(r=>r.perItem[0].salvageValue),[5,7.5,12.5,20,30]);
  assert.equal(out.salvageMatrix[5].perItem,null);
});

test('结果复算：只读模式与已提交 results.json 一致', () => {
  const result = S.main({ write: false });
  const committed = JSON.parse(fs.readFileSync(path.join(__dirname, 'results.json'), 'utf8'));
  assert.deepEqual(result, committed, '审计结果漂移，--write 重建');
});
