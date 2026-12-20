'use strict';
// B4 替代方案与兼容性审查回归：只读复算 + 边界样本 + 分级矩阵与安全断言。
// 运行（仓库根目录）：node --test work/l13/loot-material-substitution-review/audit.test.cjs
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {
  compute, CATALOG, MATERIAL_BLOCKS, TIER_SKIP, BASIC_METALS, constraints, palette, classify, recipeIO, lootDrops, verifySubstitute,
  scanBlocks, classifyPreloaded, pinnedJar, loadRecipes, reverseIndex,
} = require('./audit.cjs');

const OUT = path.join(__dirname, 'results.json');

test('results.json 与复算一致（只读回归）', () => {
  const onDisk = JSON.parse(fs.readFileSync(OUT, 'utf8'));
  assert.deepEqual(compute(), onDisk, 'substitution audit drift; re-run with --write');
});

test('候选 100 个材料方块，逐类与 8 座建筑分布一致', () => {
  const r = compute();
  const sum = Object.values(r.positionsByBlock).reduce((a, b) => a + b, 0);
  assert.equal(sum, 100);
  assert.deepEqual(r.positionsByBlock['minecraft:netherite_block'], 3);
  assert.deepEqual(r.positionsByBlock['minecraft:ancient_debris'], 14);
  assert.deepEqual(r.positionsByBlock['minecraft:diamond_block'], 17);
  assert.deepEqual(r.positionsByBlock['minecraft:deepslate_diamond_ore'], 9);
  assert.deepEqual(r.positionsByBlock['minecraft:gold_block'], 38);
  assert.deepEqual(r.positionsByBuilding['shiraz_palace'], 53);
  assert.deepEqual(r.positionsByBuilding['mechanical_nest'], 19);
});

test('与合并审计的 100 个位置逐块一致', () => {
  const merged = JSON.parse(fs.readFileSync(path.join(__dirname, '../loot-static-sources-review/results.json'), 'utf8'));
  assert.equal(merged.recoverableBlocks.length, 100);
  const theirs = new Set(merged.recoverableBlocks.map((p) => JSON.stringify([p.folder, p.template, p.block, p.pos])));
  const wda = pinnedJar('wda');
  const candidates = new Set(compute().candidates);
  const scan = scanBlocks(wda, candidates);
  const mineKeys = new Set(scan.map((p) => JSON.stringify([p.folder, p.template, p.block, p.pos])));
  assert.deepEqual([...mineKeys].sort(), [...theirs].sort());
  assert.equal(mineKeys.size, 100);
});

test('按桥接上限和压缩价值核对，不从模板位置推算保留比例', () => {
  const r=compute(), matrix=palette();
  assert.deepEqual(r.constraints,constraints());
  assert.deepEqual(r.constraints.physicalApexChance,[0,0,0.01,0.05,0.12]);
  assert.deepEqual(r.constraints.apexUnits,[0,0,1,1,1]);
  assert.deepEqual(r.constraints.diamondUnits,[0,1,3,6,9]);
  assert.equal(r.constraints.sharePercent,30);
  assert.equal(matrix['minecraft:netherite_block'].apex,9);
  assert.equal(matrix['minecraft:diamond_block'].diamonds,9);
  assert.equal(matrix['minecraft:deepslate_diamond_ore'].diamonds,4);
  assert.equal(matrix['minecraft:gold_block'].value36,54*36);
  assert.equal(matrix['minecraft:raw_iron_block'].value36,36*36);
  assert.equal(r.notes.bulkUnlimited,false);
  assert(!Object.hasOwn(r,'keepRatios'));
});
test('11 种来源的实际替代均通过注册、静态掉落和直接配方筛查', () => {
  const r=compute();
  assert.deepEqual(Object.keys(r.catalog).sort(),Object.keys(MATERIAL_BLOCKS).sort());
  for (const [id,meta] of Object.entries(r.catalog)) {
    assert(meta.substitutes.length>=2);
    const active=meta.substitutes.find(s=>s.substitute===meta.selected.substitute);
    assert(active.registered && active.dropSafe && active.passesScreen,id);
    assert.deepEqual(active.recipeHits,{});
    assert(!Object.hasOwn(MATERIAL_BLOCKS,active.substitute));
  }
});
test('有掉落表不能证明方块注册，掉落物也需检查配方',()=>{
  const missing='minecraft:fake_material';
  const fake={names:['data/minecraft/loot_tables/blocks/fake_material.json'],
    read:()=>JSON.stringify({pools:[{entries:[{type:'minecraft:item',name:'minecraft:stone'}]}]})};
  const byInput=reverseIndex([{source:'fixture',id:'test:metal',json:{input:{item:'minecraft:stone'},result:'minecraft:diamond'}}]);
  const row=verifySubstitute(fake,byInput,missing);
  assert.equal(row.registered,false);assert(row.dropSafe);
  assert.deepEqual(row.processableToTierSkip,['minecraft:diamond']);assert(!row.passesScreen);
});
test('标签循环、条件配方、副产物和工具台输入不会漏掉直接候选',()=>{
  const tags=new Map([['test:a',['#test:b']],['test:b',['#test:a','minecraft:stone']]]);
  const input=recipeIO({recipes:[{recipe:{template:{tag:'test:a'},secondaries:[{output:{item:'minecraft:diamond'}}]}}]},tags);
  assert(input.inputs.has('minecraft:stone'));assert(input.outputs.has('minecraft:diamond'));
});
test('未知动态掉落拒绝推定为物品 ID',()=>{
  assert.throws(()=>lootDrops({pools:[{entries:[{type:'minecraft:dynamic',name:'minecraft:foo'}]}]}),/Unresolved/);
});

test('当前扫描命中凝灰岩的金属粒副产物，未作为试验包替代', () => {
  const r = compute();
  const tuff = r.catalog['minecraft:ancient_debris'].substitutes.find((s) => s.drops && s.drops[0] === 'minecraft:tuff');
  assert(tuff);
  assert(!tuff.passesScreen);
  assert(tuff.recipeHits['minecraft:gold_nugget'].includes('create/create:crushing/tuff'));
  assert(Object.values(r.catalog).every(c=>c.selected.substitute!=='minecraft:tuff'));
  assert(tuff.processableToTierSkip.length === 0);
  assert(tuff.processableToBasic.includes('minecraft:gold_nugget'));
  // 仅比较本次直接命中的范围。
  for (const meta of Object.values(r.catalog)) {
    for (const s of meta.substitutes) {
      if (s.drops && s.drops[0] !== 'minecraft:tuff')
        assert.equal(s.processableToBasic.length, 0, s.drops[0] + ' unexpectedly produces basic metals');
    }
  }
});

test('邻接风险核实观察者朝向、支撑与漏斗，模板邻接不等于实际通电',()=>{
  const records=compute().adjacentCandidates;
  assert.equal(records.length,7);
  const near=(file)=>records.find(row=>row.template===file+'.nbt').adjacent;
  const observer=near('mechanical_nest_crossing_9')[0];
  assert.equal(observer.id,'minecraft:observer');
  assert.equal(observer.properties.facing,'up');
  assert.deepEqual(observer.pos,[15,4,15]);
  const equipment=near('mechanical_nest_mecha_16');
  assert.equal(equipment.filter(a=>a.id==='minecraft:lever').length,4);
  assert(equipment.some(a=>a.id==='minecraft:comparator' && a.properties.mode==='subtract'));
  assert.equal(near('illager_windmill_part_0').filter(a=>a.id==='minecraft:hopper').length,4);
});

test('六处预装分类：4 展示 + 2 可能用于机关，均未实取', () => {
  const pre = classifyPreloaded();
  assert.equal(pre.length, 6);
  assert(pre.every(e=>e.obtainable==='unknown' && e.pos.length===3));
  const hoppers = pre.filter((p) => p.kind === 'hopper');
  assert.equal(hoppers.length, 2);
  for (const h of hoppers) {
    assert.equal(h.role, 'possibleMechanism');
    assert.match(h.note, /不清空漏斗、不改机关/);
  }
  const display = pre.filter((p) => p.role === 'display');
  assert.equal(display.length, 4);
  assert(display.some((d) => d.item === 'minecraft:netherite_hoe' && d.class === 'apex'));
  assert(display.some((d) => d.item === 'minecraft:enchanted_golden_apple' && d.class === 'artifact'));
  assert(display.some((d) => d.item === 'minecraft:diamond_helmet' && d.class === 'gear'));
});

test('规则约束：保留五级地图、玩家建造挖掘、不整栋禁止破坏', () => {
  const r = compute();
  assert.match(r.notes.rule, /五级均可出现/);
  assert.match(r.notes.rule, /建造与挖掘/);
  assert.match(r.notes.rule, /不整栋禁止破坏/);
  for (const c of r.candidates) assert.equal(typeof c, 'string');
  assert.equal(r.candidates.length, 29);
});

test('classify 与 recipeIO 边界', () => {
  assert.equal(classify('minecraft:netherite_block'), 'apex');
  assert.equal(classify('minecraft:diamond_block'), 'bulk');
  assert.equal(classify('minecraft:cyan_concrete'), 'unknown');
  assert.equal(classify('not_a_valid_id'), 'invalid');
  const io = recipeIO({
    type: 'minecraft:crafting_shapeless',
    ingredients: [{ item: 'minecraft:stone' }, { tag: 'forge:gems' }],
    result: { item: 'minecraft:smooth_stone' },
  });
  assert(io.inputs.has('minecraft:stone'));
  assert(!io.inputs.has('forge:gems'));
  assert(io.outputs.has('minecraft:smooth_stone'));
});

test('lootDrops 处理 alternatives：深层钻石矿掉落含钻石（越级），替代深板岩仅掉低价值', () => {
  const client = pinnedJar('client');
  const ore = JSON.parse(client.read('data/minecraft/loot_tables/blocks/deepslate_diamond_ore.json'));
  const oreDrops = [...lootDrops(ore)];
  assert(oreDrops.includes('minecraft:diamond'));
  assert(TIER_SKIP.has('minecraft:diamond'));
  const deepslate = JSON.parse(client.read('data/minecraft/loot_tables/blocks/deepslate.json'));
  const deepslateDrops = [...lootDrops(deepslate)];
  assert(deepslateDrops.length > 0);
  assert(deepslateDrops.every((d) => !TIER_SKIP.has(d) && !BASIC_METALS.has(d)));
});
