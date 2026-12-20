'use strict';
// B4 · WDA 可拆建筑材料审查回归：只读复算 + 指纹 + 重复计数 + 拼片复用 +
// 产出数量 + 不可逆配方反例 + 择一取得。
// 运行（仓库根目录）：node --test work/l13/loot-building-block-review/audit.test.cjs
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {
  compute, pinnedJar, pins, vanillaReverseRecipes, vanillaDrop, validateDrop, verifyProcessing, scanTargetBlocks,
} = require('./audit.cjs');

const OUT = path.join(__dirname, 'results.json');

test('results.json 与复算一致（只读回归）', () => {
  const onDisk = JSON.parse(fs.readFileSync(OUT, 'utf8'));
  assert.deepEqual(compute(), onDisk, 'audit drift; re-run with --write');
});

test('指纹：六份锁定原件与预期 SHA-256 一致', () => {
  for (const key of ['wda', 'vanilla', 'client', 'forge', 'create', 'ie']) {
    const jar = pinnedJar(key);
    assert.equal(jar.sha256, pins[key], key + ' fingerprint drift');
  }
});

test('29 图按引用核对，有目标的候选目录位置均可引用，非候选单列', () => {
  const r = compute();
  assert.equal(r.candidates.length, 29);
  assert.equal(new Set(r.pieces.flatMap(p=>p.linked)).size,23);
  assert.equal(r.totals.candidateTemplates, 624);
  assert.equal(r.totals.targetTemplates,246);
  assert.equal(r.totals.candidateUnlinkedRows, 0, 'candidate templates with target blocks must all be reachable');
  assert.equal(r.totals.candidateRows + r.totals.otherRows, r.totals.scannedRows);
  // 每个候选位置都能追溯到至少一个候选建筑。
  assert.equal(r.totals.candidateRows, r.totals.candidateLinkedRows);
});

test('重复计数：候选位置逐块去重，按块汇总等于总位置数', () => {
  const r = compute();
  const byBlock = Object.values(r.positionsByBlock).reduce((a, b) => a + b, 0);
  assert.equal(byBlock, r.totals.candidateRows);
  // 逐块计数与按建筑、按分组汇总一致。
  const byBuilding = Object.values(r.positionsByBuilding).reduce((a, b) => a + b, 0);
  const byGroup = Object.values(r.positionsByGroup).reduce((a, b) => a + b, 0);
  assert.equal(byBlock, byBuilding);
  assert.equal(byBlock, byGroup);
});

test('拼片复用只统计物理来源，按图与分组逐片还原', () => {
  const r=compute(), ids=new Set(), counts={};
  assert.equal(r.graph.length,29);
  assert.equal(r.totals.outsideLinkedRows,0);
  assert.equal(r.totals.buildingReferences,r.graph.reduce((v,g)=>v+g.templates,0));
  assert.equal(r.totals.targetTemplates,r.pieces.length);
  for(const p of r.pieces){
    assert(!ids.has(p.template)); ids.add(p.template);
    assert(p.linked.length && p.linked.every(id=>r.candidates.some(c=>c.id===id)));
    for(const [id,n] of Object.entries(p.blocks))counts[id]=(counts[id]||0)+n;
  }
  assert.deepEqual(counts,r.positionsByBlock);
  const substitutions=require('../audit/wda-alias-audit.json').substitutions;
  assert.equal(substitutions.length,2);
  for(const s of substitutions)assert(!ids.has('dungeons_arise:'+s.missing.slice(11,-4)));
});

test('方块重叠或目标家族漏项时中止，不能仅靠汇总相等通过', () => {
  const {readNbt}=require('../audit-lib.cjs');
  const jar=pinnedJar('wda');
  const file='data/dungeons_arise/structures/mechanical_nest/mechanical_nest_crossing_5.nbt';
  const structure=readNbt(jar.read(file));
  const ores=structure.blocks.filter(b=>structure.palette[b.state].Name==='minecraft:deepslate_copper_ore');
  assert.equal(ores.length,8);
  const scan=raw=>scanTargetBlocks({names:[file],read:()=>raw},new Set(['mechanical_nest']),new Map(),x=>x);
  const rows=scan(structure);
  assert.throws(()=>scan({...structure,blocks:[ores[0],ores[0]]}),/duplicate source/);
  assert.throws(()=>scan({palette:[{Name:'minecraft:unknown_copper'}],blocks:[{pos:[0,0,0],state:0}]}),/Unclassified/);
  assert.equal(rows.filter(b=>b.block==='minecraft:deepslate_copper_ore').length,ores.length);
  assert.equal(new Set(rows.map(b=>b.pos.join(','))).size,rows.length);
});

test('产出数量：六种可逆方块的逆向配方数量正确（1 方块 → N 物品）', () => {
  const client = pinnedJar('client');
  const rev = vanillaReverseRecipes(client);
  assert.deepEqual(rev.get('minecraft:coal_block'), { item: 'minecraft:coal', count: 9 });
  assert.deepEqual(rev.get('minecraft:copper_block'), { item: 'minecraft:copper_ingot', count: 9 });
  assert.deepEqual(rev.get('minecraft:waxed_copper_block'), { item: 'minecraft:copper_ingot', count: 9 });
  assert.deepEqual(rev.get('minecraft:lapis_block'), { item: 'minecraft:lapis_lazuli', count: 9 });
  assert.deepEqual(rev.get('minecraft:hay_block'), { item: 'minecraft:wheat', count: 9 });
  assert.deepEqual(rev.get('minecraft:raw_copper_block'), { item: 'minecraft:raw_copper', count: 9 });
});

test('不可逆配方反例：石英/切制铜/紫水晶块/萤石/海晶灯/书架没有逆向配方', () => {
  const client = pinnedJar('client');
  const rev = vanillaReverseRecipes(client);
  for (const id of ['minecraft:quartz_block', 'minecraft:smooth_quartz', 'minecraft:quartz_pillar',
    'minecraft:chiseled_quartz_block', 'minecraft:quartz_bricks', 'minecraft:cut_copper',
    'minecraft:waxed_cut_copper', 'minecraft:waxed_oxidized_cut_copper', 'minecraft:amethyst_block',
    'minecraft:glowstone', 'minecraft:sea_lantern', 'minecraft:bookshelf']) {
    assert(!rev.has(id), id + ' must have no shapeless decomposition recipe');
  }
  // 目录与实测一致：这些块 reverse 为 null。
  const r = compute();
  for (const id of ['minecraft:quartz_block', 'minecraft:smooth_quartz', 'minecraft:cut_copper',
    'minecraft:waxed_cut_copper', 'minecraft:amethyst_block', 'minecraft:glowstone',
    'minecraft:sea_lantern', 'minecraft:bookshelf']) {
    assert.equal(r.catalog[id].reverse, null);
  }
});

test('掉落与择一取得：萤石/海晶灯/书架破坏掉资源，精准保留方块本体', () => {
  const client = pinnedJar('client');
  const glow = vanillaDrop(client, 'minecraft:glowstone');
  assert(glow.silk);
  const dust = glow.entries.find((e) => e.item === 'minecraft:glowstone_dust');
  assert.deepEqual([dust.min, dust.max], [2, 4]);
  assert(dust.fortune);

  const sea = vanillaDrop(client, 'minecraft:sea_lantern');
  assert(sea.silk);
  const crys = sea.entries.find((e) => e.item === 'minecraft:prismarine_crystals');
  assert.deepEqual([crys.min, crys.max], [2, 3]);

  const shelf = vanillaDrop(client, 'minecraft:bookshelf');
  const book = shelf.entries.find((e) => e.item === 'minecraft:book');
  assert.equal(book.min, 3);
  assert.equal(book.max, 3);
  assert(!book.fortune);
  assert(shelf.silk);

  const cluster = vanillaDrop(client, 'minecraft:amethyst_cluster');
  assert(cluster.silk);
  const shards = cluster.entries.filter((e) => e.item === 'minecraft:amethyst_shard');
  assert.equal(shards.length, 2);
  // 分支一：命中 cluster_max_harvestables 标签→ 4 碎片（受时运）；分支二：其他工具 → 2 碎片。
  assert(shards.some((e) => e.min === 4 && e.max === 4 && e.fortune));
  assert(shards.some((e) => e.min === 2 && e.max === 2 && !e.fortune));

  const budding = vanillaDrop(client, 'minecraft:budding_amethyst');
  assert(budding.noDrops && !budding.self && !budding.silk);
});

test('择一计算：萤石无逆向配方，拆解收益只按掉落 2–4 萤石粉，不按合成成本', () => {
  const r = compute();
  const glow = r.catalog['minecraft:glowstone'];
  assert.equal(glow.verifiedReverse, null);
  assert.equal(glow.drop.item, 'minecraft:glowstone_dust');
  // 可回收清单里萤石按掉落计（无 total，因为不是逆向合成）。
  const entry = r.recoverableTotals.find((t) => t.block === 'minecraft:glowstone');
  assert.equal(entry.method, 'drop');
  assert.deepEqual([entry.perBlockMin, entry.perBlockMax], [2, 4]);
});

test('真实发现：书架集中在机械巢穴/宫殿/灾厄堡垒', () => {
  const r = compute();
  const shelf = r.recoverableTotals.find((t) => t.block === 'minecraft:bookshelf');
  assert.equal(shelf.positions, 4081);
  assert.equal(shelf.method, 'drop');
  assert.equal(shelf.perBlockMin, 3);
  assert.deepEqual(r.density['minecraft:bookshelf'].top[0], { template: 'mechanical_nest/mechanical_nest_towers_8_special.nbt', count: 1449 });
  const shelves=r.pieces.filter(p=>p.blocks['minecraft:bookshelf']);
  assert.equal(new Set(shelves.flatMap(p=>p.linked)).size,17);
  for(const [dir,n] of Object.entries({mechanical_nest:1796,shiraz_palace:880,illager_fort:457}))
    assert.equal(shelves.filter(p=>p.linked.includes('dungeons_arise:'+dir)).reduce((sum,p)=>sum+p.blocks['minecraft:bookshelf'],0),n);
});

test('真实发现：仅 8 处下界石英矿，另有普通石英块可粉碎', () => {
  const r = compute();
  assert(r.catalog['minecraft:quartz_block'].reverse === null);
  assert(r.catalog['minecraft:smooth_quartz'].reverse === null);
  assert(r.positionsByBlock['minecraft:nether_quartz_ore'] === 8);
  assert.equal(r.positionsByGroup.quartz,22131);
  assert.equal(r.positionsByBlock['minecraft:quartz_block'],1);
  assert.equal(r.density['minecraft:nether_quartz_ore'].top[0].template,'mechanical_nest/mechanical_nest_crossing_5.nbt');
});

test('照明风险：萤石/海晶灯为发光方块，破坏会熄灯并影响刷怪', () => {
  const r = compute();
  assert.equal(r.catalog['minecraft:glowstone'].light, 15);
  assert.equal(r.catalog['minecraft:sea_lantern'].light, 15);
  assert.equal(r.catalog['minecraft:glowstone'].role, 'lighting');
  assert.equal(r.catalog['minecraft:sea_lantern'].role, 'lighting');
});

test('生长/机关邻接：区分紫水晶母岩、矿簇和装饰块', () => {
  const r = compute();
  assert.equal(r.catalog['minecraft:budding_amethyst'].role, 'growth');
  assert.equal(r.catalog['minecraft:amethyst_cluster'].role, 'growth');
  assert.equal(r.catalog['minecraft:amethyst_block'].reverse, null);
  // 紫水晶簇与母岩在邻接清单（生长件），紫水晶块为装饰件按结构邻接汇总。
  assert(r.adjacency.some((a) => a.block === 'minecraft:amethyst_cluster'));
  assert(r.adjacency.some((a) => a.block === 'minecraft:budding_amethyst'));
  assert(r.structuralAdjacency['minecraft:amethyst_block'] === 17);
  // 紫水晶簇破坏掉碎片（2 或 4），不是从母岩拆。
  assert(r.catalog['minecraft:amethyst_cluster'].drop.item === 'minecraft:amethyst_shard');
});

test('除蜡与刮除氧化只还原完整铜块，切制形状不能套用',()=>{
  const r=compute(), copper=r.recoverableTotals.filter(e=>e.group==='copper');
  const sum=list=>list.reduce((n,e)=>n+e.positions,0);
  assert.equal(sum(copper.filter(e=>e.method==='axe_then_craft')),115);
  assert.equal(sum(copper.filter(e=>e.method==='reverse_craft'&&e.item==='minecraft:copper_ingot')),258);
  assert.equal(sum(copper.filter(e=>e.method==='reverse_craft'&&e.item==='minecraft:raw_copper')),2);
  assert.deepEqual(copper.find(e=>e.block==='minecraft:waxed_oxidized_copper').steps,['wax_off','scrape','scrape','scrape']);
  assert(!copper.some(e=>e.block.includes('cut_copper')));
  const p=r.pieces.find(p=>p.template.endsWith('/bathhouse_top_5'));
  assert.equal(p.blocks['minecraft:waxed_copper_block'],92);
  assert.equal(p.blocks['minecraft:copper_block'],2);
  assert.equal(p.blocks['minecraft:exposed_copper'],1);
  assert.equal(r.positionsByGroup.copper,35176);
  assert.equal(r.positionsByBlock['minecraft:deepslate_copper_ore'],8);
  assert.equal(r.totals.linkedRows,62371);
});

test('工具等级、普通掉落和精准分支分别核验，时运 III 受各自上限约束',()=>{
  const r=compute(), get=name=>r.catalog['minecraft:'+name];
  assert.deepEqual(get('deepslate_copper_ore').tools,{effective:'pickaxe',requiresTool:true,needs:'stone'});
  assert.equal(get('bookshelf').tools.requiresTool,false);
  assert.equal(get('hay_block').tools.effective,'hoe');
  assert(!get('small_amethyst_bud').verifiedDrop.self);
  assert(get('small_amethyst_bud').verifiedDrop.silk);
  const max=name=>r.recoverableTotals.find(e=>e.block==='minecraft:'+name).fortune3Max;
  assert.deepEqual(['glowstone','sea_lantern','deepslate_copper_ore','deepslate_lapis_ore','amethyst_cluster'].map(max),[4,5,20,36,16]);
  const shards=get('amethyst_cluster').verifiedDrop.entries.filter(e=>!e.silk);
  assert.deepEqual(shards.map(e=>[e.toolTag,e.fortune3Max]),[['minecraft:cluster_max_harvestables',16],[null,2]]);
  for(const name of ['minecraft:wooden_pickaxe','minecraft:stone_pickaxe','immersiveengineering:pickaxe_steel'])
    assert(r.processing.clusterTools.includes(name));
  assert.throws(()=>vanillaDrop({names:[]},'minecraft:budding_amethyst'),/Missing block table/);
  assert.throws(()=>validateDrop('minecraft:bookshelf',get('bookshelf'),get('glowstone').verifiedDrop));
});

test('双层台阶只计一个结构位置，不能按照单件或两个可拆铜块定价',()=>{
  const r=compute(), counts={};
  for(const p of r.pieces)for(const [k,v] of Object.entries(p.doubleSlabs)){
    assert(v<=p.blocks[k] && r.catalog[k].verifiedDrop.entries[0].doubleSlab);
    counts[k]=(counts[k]||0)+v;
  }
  assert.deepEqual(counts,{'minecraft:waxed_cut_copper_slab':2024,'minecraft:waxed_oxidized_cut_copper_slab':383,
    'minecraft:oxidized_cut_copper_slab':1});
});

test('加工的输入标签、输出标签、主产物和副产物各自保留',()=>{
  const routes=compute().processing.routes;
  const ie=id=>routes['immersiveengineering:'+id];
  const m=(name,n)=>({items:[name],count:n,chance:1});
  assert.deepEqual(ie('crusher/quartz').inputs,['minecraft:quartz_block']);
  assert.deepEqual(ie('crusher/quartz').results,[m('minecraft:quartz',4)]);
  assert.deepEqual(ie('crusher/amethyst').results,[m('minecraft:amethyst_shard',4)]);
  assert.deepEqual(ie('crusher/glowstone').results,[m('minecraft:glowstone_dust',4)]);
  assert.deepEqual(ie('crusher/ore_coal').inputs,['minecraft:coal_ore','minecraft:deepslate_coal_ore']);
  assert.deepEqual(ie('crusher/ore_coal').results,[m('minecraft:coal',4)]);
  assert.equal(ie('crusher/ore_coal').secondary[0].conditions[0].type,'forge:not');
  assert.deepEqual(ie('cokeoven/coke').results,[m('immersiveengineering:coal_coke',1)]);
  assert.deepEqual(ie('cokeoven/coke_block').results,[m('immersiveengineering:coke',1)]);
  assert.deepEqual(ie('crafting/coke_to_coal_coke').results,[m('immersiveengineering:coal_coke',9)]);
  assert.equal(ie('cokeoven/coke_block').creosote,5000);
  assert.deepEqual(ie('arcfurnace/raw_block_copper').results,[m('minecraft:copper_ingot',13)]);
  assert.equal(ie('arcfurnace/raw_block_copper').secondary[0].chance,0.5);
  assert.equal(ie('sawmill/bookshelf').secondary.find(e=>e.items.includes('minecraft:book')).count,3);
  assert.deepEqual(routes['create:crushing/amethyst_block'].results.map(o=>[o.count,o.chance]),[[3,1],[1,0.5]]);
  assert.deepEqual(routes['create:crushing/amethyst_cluster'].results.map(o=>[o.count,o.chance]),[[7,1],[1,0.5]]);
  assert(!Object.values(routes).some(v=>v.inputs.includes('minecraft:smooth_quartz')));
});

test('加工输出不能反过来当输入，带额外原料的配方不按直接回收计算',()=>{
  const jar=recipes=>({names:Object.keys(recipes),read:n=>JSON.stringify(recipes[n])});
  const create=jar({
    'data/create/recipes/other.json':{type:'create:crushing',ingredients:[{item:'minecraft:stone'}],
      results:[{item:'minecraft:quartz_block'},{item:'minecraft:quartz'}]},
    'data/create/recipes/two.json':{type:'create:mixing',ingredients:[{item:'minecraft:quartz_block'},{item:'minecraft:sand'}],
      results:[{item:'minecraft:quartz'}]},
  });
  assert.deepEqual(verifyProcessing(jar({}),jar({}),create,jar({})).routes,{});
});

test('分片压力样本只算一种获取路径，不将重复拼片或不同路线相加',()=>{
  const r=compute();
  const block=(suffix,id)=>r.pieces.find(p=>p.template.endsWith('/'+suffix)).blocks['minecraft:'+id];
  const copper=id=>r.recoverableTotals.find(t=>t.block==='minecraft:'+id).perBlock;
  const converted=(piece,ids)=>ids.reduce((sum,id)=>sum+block(piece,id)*copper(id),0);
  assert.equal(converted('bathhouse_top_5',['waxed_copper_block','copper_block']),846);
  assert.equal(converted('mechanical_nest_rooms_8',['waxed_copper_block','waxed_weathered_copper','waxed_oxidized_copper']),783);
  const roof=id=>block('mechanical_nest_roof_1',id);
  const coal=roof('coal_block')*r.catalog['minecraft:coal_block'].reverse.count;
  assert.equal(coal+roof('deepslate_coal_ore'),288);
  assert.equal(coal+roof('deepslate_coal_ore')*r.processing.routes['immersiveengineering:crusher/ore_coal'].results[0].count,504);
  assert.equal(block('mechanical_nest_towers_8_special','bookshelf')*r.catalog['minecraft:bookshelf'].drop.min,4347);
});
