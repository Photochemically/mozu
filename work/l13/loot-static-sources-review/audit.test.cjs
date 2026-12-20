'use strict';
// B4 静态来源审查回归：只读复算 + 边界样本 + 分类与真实发现断言。
// 运行（仓库根目录）：node --test work/l13/loot-static-sources-review/audit.test.cjs
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {
  compute, loadCandidates, scanTemplate, classifyReward, isReward, countOf, aggregate,
  verifyBridge, verifyVanilla, TRACKED_BLOCKS, UNSETTLED_CONTAINER_BLOCKS,
  ENTITY_CONTAINERS, FRAME_ENTITIES, MATERIAL_BLOCKS, CONTAINER_ITEMS,
} = require('./audit.cjs');

const OUT = path.join(__dirname, 'results.json');

test('results.json 与复算一致（只读回归）', () => {
  const onDisk = JSON.parse(fs.readFileSync(OUT, 'utf8'));
  assert.deepEqual(compute(), onDisk, 'audit drift; re-run with --write');
});

test('候选建筑为 29 座 WDA，另列 14 个非候选目录', () => {
  const result = compute();
  assert.equal(result.candidates.length, 29);
  assert.equal(result.otherFolders.length, 14);
  assert.equal(result.templateTotals.candidateTemplates + result.templateTotals.otherTemplates, 819);
  for (const c of result.candidates) assert.match(c.id, /^dungeons_arise:/);
});

test('原版字节码：无 LootTable 的容器不填充', () => {
  const v = verifyVanilla();
  assert.match(v.unpackLootTable, /ifnull/);
  assert.match(v.unpackLootTable, /clear f_59605_ before LootTable.m_287188_/);
  assert.match(v.conclusion, /without invoking fill/);
});

test('桥接源码：首填只覆盖箱/桶 + LootTable，结构另记', () => {
  const b = verifyBridge();
  assert.match(b.placedTracking, /CHEST/);
  assert.match(b.containerFilter, /chest\/barrel/);
  assert.match(b.gemBefore, /recognized WDA root \+ cleared LootTable/);
  assert.match(b.entities, /armor stands/);
});

test('容器类型划分：箱/桶可结算，其余方块容器不结算', () => {
  assert(TRACKED_BLOCKS.has('minecraft:chest'));
  assert(TRACKED_BLOCKS.has('minecraft:barrel'));
  assert(UNSETTLED_CONTAINER_BLOCKS.has('minecraft:dispenser'));
  assert(UNSETTLED_CONTAINER_BLOCKS.has('minecraft:hopper'));
  assert(ENTITY_CONTAINERS.has('minecraft:chest_minecart'));
  assert(FRAME_ENTITIES.has('minecraft:item_frame'));
  assert(MATERIAL_BLOCKS['minecraft:netherite_block'] === 'apex');
  assert(CONTAINER_ITEMS.has('minecraft:shulker_box'));
});

test('countOf：空气、零数量、负数量不计', () => {
  assert.equal(countOf({ id: 'minecraft:air', Count: 1 }), 0);
  assert.equal(countOf({ id: 'minecraft:diamond', Count: 0 }), 0);
  assert.equal(countOf({ id: 'minecraft:diamond', Count: -1 }), 0);
  assert.equal(countOf({ id: 'minecraft:diamond', Count: 2 }), 2);
  assert.equal(countOf({ id: 'minecraft:diamond' }), 0);
  assert.equal(countOf(null), 0);
});

test('classifyReward：成长组/可加工来源/下界合金/钻石/遗物', () => {
  assert.equal(classifyReward('minecraft:netherite_block'), 'apex');
  assert.equal(classifyReward('minecraft:netherite_hoe'), 'apex');
  assert.equal(classifyReward('minecraft:ancient_debris'), 'apex');
  assert.equal(classifyReward('silentgear:crimson_steel_ingot'), 'growth');
  assert.equal(classifyReward('silentgear:crimson_steel_dust'), 'growth'); // 可加工来源
  assert.equal(classifyReward('minecraft:gilded_blackstone'), 'bulk'); // 可加工来源 → 金锭组
  assert.equal(classifyReward('enigmaticlegacy:unholy_grail'), 'artifact');
  assert.equal(classifyReward('minecraft:enchanted_golden_apple'), 'artifact');
  assert.equal(classifyReward('minecraft:diamond'), 'bulk');
  assert.equal(classifyReward('minecraft:diamond_helmet'), 'gear');
  assert.equal(classifyReward('minecraft:dirt'), 'cosmetic');
  assert.equal(classifyReward('not_a_valid_id'), 'invalid');
});

test('isReward：钻石与可加工来源也算可拿奖励，装饰/无效不算', () => {
  assert(isReward('minecraft:diamond', 'bulk'));
  assert(isReward('minecraft:diamond_block', 'bulk'));
  assert(isReward('silentgear:crimson_steel_dust', 'growth'));
  assert(isReward('minecraft:gilded_blackstone', 'bulk'));
  assert(isReward('minecraft:netherite_block', 'apex'));
  assert(!isReward('minecraft:gold_block', 'bulk'));
  assert(!isReward('minecraft:dirt', 'cosmetic'));
  assert(!isReward('not_a_valid_id', 'invalid'));
});

test('scanTemplate：预装箱/桶与并存判定，忽略空气与零数量', () => {
  const raw = {
    palette: [{ Name: 'minecraft:chest' }, { Name: 'minecraft:barrel' }],
    blocks: [
      { pos: [0, 0, 0], state: 0, nbt: { LootTable: 'dungeons_arise:chests/x', Items: [
        { Slot: 0, id: 'minecraft:air', Count: 1 },
        { Slot: 1, id: 'minecraft:diamond', Count: 0 },
        { Slot: 2, id: 'minecraft:diamond', Count: 2 },
      ] } },
    ],
    entities: [],
  };
  const { rows } = scanTemplate(raw, 'test', 't.nbt');
  const items = rows.filter((r) => r.kind === 'blockContainer');
  assert.equal(items.length, 1);
  assert.equal(items[0].item, 'minecraft:diamond');
  assert.equal(items[0].count, 2);
  assert.equal(items[0].trackedType, true);
  assert.equal(items[0].hasLootTable, true);
  assert(rows.some((r) => r.kind === 'both'));
});

test('scanTemplate：实体容器/展示框/物品实体/盔甲架/材料方块', () => {
  const raw = {
    palette: [
      { Name: 'minecraft:netherite_block' }, { Name: 'minecraft:dispenser' },
    ],
    blocks: [
      { pos: [0, 0, 0], state: 0 },
      { pos: [1, 0, 0], state: 1, nbt: { Items: [{ Slot: 0, id: 'minecraft:splash_potion', Count: 1 }] } },
    ],
    entities: [
      { pos: [0, 0, 0], nbt: { id: 'minecraft:chest_minecart', Items: [{ Slot: 0, id: 'minecraft:diamond', Count: 3 }] } },
      { pos: [0, 0, 0], nbt: { id: 'minecraft:item_frame', Item: { id: 'minecraft:gold_block', Count: 1 } } },
      { pos: [0, 0, 0], nbt: { id: 'minecraft:item', Item: { id: 'minecraft:diamond', Count: 1 } } },
      { pos: [0, 0, 0], nbt: { id: 'minecraft:armor_stand', HandItems: [{ id: 'minecraft:diamond_sword', Count: 1 }, { id: 'minecraft:air', Count: 1 }], ArmorItems: [{ id: 'minecraft:diamond_helmet', Count: 1 }, { id: 'minecraft:air', Count: 1 }, { id: 'minecraft:air', Count: 1 }, { id: 'minecraft:air', Count: 1 }] } },
    ],
  };
  const { rows } = scanTemplate(raw, 'test', 't.nbt');
  const by = (kind) => rows.filter((r) => r.kind === kind);
  assert.equal(by('entityContainer').length, 1);
  assert.equal(by('entityContainer')[0].item, 'minecraft:diamond');
  assert.equal(by('entityContainer')[0].count, 3);
  assert.equal(by('itemFrame').length, 1);
  assert.equal(by('itemEntity').length, 1);
  assert.equal(by('armorStand').length, 2); // 双手 + 头盔（空气不计）
  assert.equal(by('materialBlock').length, 1);
  assert.equal(by('materialBlock')[0].group, 'apex');
  assert.equal(by('blockContainer').length, 1);
  assert.equal(by('blockContainer')[0].trackedType, false); // 投掷器不受桥接追踪
});

test('scanTemplate：嵌套容器与实体乘客单独标注，不重复计价', () => {
  const raw = {
    palette: [{ Name: 'minecraft:chest' }],
    blocks: [{
      pos: [0, 0, 0], state: 0,
      nbt: { Items: [{ Slot: 0, id: 'minecraft:shulker_box', Count: 1, tag: { BlockEntityTag: { Items: [{ Slot: 0, id: 'minecraft:diamond', Count: 5 }] } } }] },
    }],
    entities: [{ pos: [0, 0, 0], nbt: { id: 'minecraft:skeleton', Passengers: [{ id: 'minecraft:skeleton' }] } }],
  };
  const { rows } = scanTemplate(raw, 'test', 't.nbt');
  assert.equal(rows.filter((r) => r.kind === 'nestedContainer').length, 1);
  assert.equal(rows.filter((r) => r.kind === 'passenger').length, 1);
  // 内层钻石不折算为外层可拿奖励（只有 shulker_box 本身记为一次预装）。
  const block = rows.filter((r) => r.kind === 'blockContainer');
  assert.equal(block.length, 1);
  assert.equal(block[0].item, 'minecraft:shulker_box');
});

test('真实发现：候选建筑的越级预装与高价值方块', () => {
  const result = compute();
  const rewards = result.rewards;
  const has = (folder, item) => rewards.some((r) => r.folder === folder && r.item === item);
  assert(has('mechanical_nest', 'minecraft:netherite_hoe'));
  assert(has('mechanical_nest', 'minecraft:ancient_debris'));
  assert(has('bathhouse', 'minecraft:enchanted_golden_apple'));
  assert(has('bathhouse', 'minecraft:diamond_helmet'));
  assert(has('illager_windmill', 'minecraft:diamond'));
  assert(has('small_blimp', 'minecraft:diamond'));

  const blocks = result.recoverableBlocks;
  const countBlocks = (folder, block) => blocks.filter((b) => b.folder === folder && b.block === block).length;
  assert.equal(countBlocks('shiraz_palace', 'minecraft:netherite_block'), 3);
  assert.equal(countBlocks('shiraz_palace', 'minecraft:ancient_debris'), 12);
  assert.equal(countBlocks('shiraz_palace', 'minecraft:diamond_block'), 15);
  assert.equal(countBlocks('mechanical_nest', 'minecraft:ancient_debris'), 2);
  assert.equal(countBlocks('mechanical_nest', 'minecraft:diamond_block'), 2);

  // 全库无战利品表+预装并存、无物品实体、无实体容器、无嵌套/乘客。
  assert.equal(result.templateTotals.withBoth, 0);
  assert.equal(result.findings.candidate.itemEntities.length, 0);
  assert.equal(result.findings.candidate.entityContainers.length, 0);
  assert.equal(result.nested.length, 0);
  assert.equal(result.passengers.length, 0);
});

test('candidate 模板内无箱/桶预装物品（预装只在漏斗/投掷器/发射器）', () => {
  const result = compute();
  const blockContainers = result.findings.candidate.blockContainers;
  const presetSettled = blockContainers.filter((r) => TRACKED_BLOCKS.has(r.type) && r.item);
  assert.equal(presetSettled.length, 0, 'candidate chest/barrel should not carry preloaded Items');
  assert(blockContainers.some((r) => r.type === 'minecraft:hopper' && r.item === 'minecraft:diamond'));
});

test('带表空矿车与陷阱箱不会被误判为原版可结算箱',()=>{
  const input={palette:[{Name:'minecraft:trapped_chest'}],
    blocks:[{state:0,pos:[1,0,0],nbt:{Items:[{Slot:0,id:'minecraft:diamond',Count:2}]}}],
    entities:[{pos:[0,0,0],nbt:{id:'minecraft:chest_minecart',LootTable:'minecraft:chests/abandoned_mineshaft'}},
      {pos:[1,0,0],nbt:{id:'minecraft:chest_boat'}}]};
  const result=scanTemplate(input,'test','a');
  assert.equal(result.entityContainers,2);
  assert.equal(result.rows.length,1);
  assert.equal(result.rows[0].trackedType,false);
  assert(!TRACKED_BLOCKS.has('minecraft:trapped_chest'));
});

test('过滤无效 ID、空槽、无效数量和重复槽位，按容器坐标去重',()=>{
  const it={id:'minecraft:diamond',Count:1};
  const invalid=[{...it,Count:0},{...it,Count:-1},{...it,Count:1.5},{...it,Count:'1'},
    {...it,id:'BAD NAME'},{...it,id:'minecraft:air'},{}];
  for(const id of ['minecraft:item_frame','minecraft:glow_item_frame','minecraft:item']) {
    const entities=invalid.map(Item=>({pos:[0,0,0],nbt:{id,Item}}));
    assert.equal(scanTemplate({entities},'test','a').rows.length,0);
  }
  const nbt={Items:[{Slot:0,...it},{Slot:0,...it,Count:3},{Slot:1,...it},{Slot:5,...it},{Slot:-1,...it},it]};
  const raw={palette:[{Name:'minecraft:hopper'}],blocks:[{pos:[0,0,0],state:0,nbt}]};
  const a=scanTemplate(raw,'test','a').rows,b=scanTemplate(raw,'test','b').rows;
  assert.equal(aggregate(a)[0].count,4);
  assert.equal(aggregate(a)[0].containers,1);
  assert.equal(aggregate([...a,...b])[0].containers,2);
});

test('跨物品展示和乘客的嵌套只作证据且递归有界',()=>{
  let item={id:'minecraft:diamond',Count:2},entity={id:'minecraft:item',Item:item};
  for(let i=0;i<10;i++) {
    item={id:'minecraft:red_shulker_box',Count:1,tag:{BlockEntityTag:{Items:[item]}}};
    entity={id:'minecraft:pig',Passengers:[entity]};
  }
  const {rows}=scanTemplate({entities:[{nbt:{id:'minecraft:item_frame',Item:item}},{nbt:entity}]},'test','a');
  assert.equal(rows.filter(r=>r.kind==='passenger').length,6);
  assert.equal(rows.filter(r=>r.kind==='nestedContainer').length,6);
  assert.equal(rows.filter(r=>r.truncated).length,2);
  assert(!rows.some(r=>r.item==='minecraft:diamond'));
});

test('正权重拼接图先消解别名，所有高价值点按源模板去重且可追溯',()=>{
  const x=compute();
  assert.equal(x.graph.length,29);
  assert(x.graph.every(g=>g.templates>0));
  assert.equal(x.graph.reduce((sum,g)=>sum+g.templates,0),624);
  assert.equal(x.rewards.length,6);
  assert.equal(x.recoverableBlocks.length,100);
  for(const r of [...x.recoverableBlocks,...x.rewards])assert.deepEqual(r.linked,['dungeons_arise:'+r.folder]);
  assert.equal(x.recoverableBlocks.filter(r=>r.block==='minecraft:deepslate_diamond_ore').length,9);
  assert.equal(x.otherBlocks.length,87);
  assert(x.otherBlocks.every(r=>!r.linked.length));
  assert.equal(x.templateTotals.entityContainers,0);
  assert.equal(x.findings.other.itemEntities.length,0);
  const barrel=x.findings.other.blockContainers.find(r=>r.type==='minecraft:barrel');
  assert.deepEqual([barrel.containers,barrel.count],[9,243]);
});

test('展示实体开关来自原始 NBT，不能将隐形误判为固定或强制移除',()=>{
  const {rewards}=compute();
  const hoe=rewards.find(r=>r.item==='minecraft:netherite_hoe');
  assert(hoe.invisible && !hoe.fixed && !hoe.invulnerable);
  assert.equal(hoe.dropChance,1);
  const stand=rewards.find(r=>r.kind==='armorStand');
  assert.equal(stand.disabled,0);
  assert(!stand.marker && !stand.invulnerable);
});
