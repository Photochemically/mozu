'use strict';
// Three user-supplied captures. This tool never scans or changes a save.
const fs = require('node:fs');
const {isDeepStrictEqual: same} = require('node:util');

function check(ok, message) {
  if (!ok) throw new Error(message);
}
const coords = row => [row.x, row.y, row.z];
const validPos = row => row && coords(row).every(Number.isSafeInteger);
const uuid = s => typeof s === 'string' && /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(s);

function read(report, index) {
  const tower = report?.apoTower;
  const prefix = '第 ' + (index + 1) + ' 份快照';
  check(tower && report.portals?.length === 1 && uuid(report.scope) && tower.portal === report.scope,
    prefix + '缺少指定实例的神化塔观测');
  const portal = report.portals[0];
  const variant = /^apo_(spruce|leaf|main|sand)_iv$/.exec(tower.gate)?.[1];
  check(variant && portal.id === report.scope && portal.phase === 'READY' &&
    portal.structure === 'apotheosis:tower_' + variant && portal.destination?.dimension === 'dimdoors:dungeon_pockets' &&
    Number.isInteger(tower.pocket) && tower.pocket === portal.destination.nativePocketId,
    prefix + '实例、维度或口袋不匹配');
  check(tower.coverage === 'OBSERVED' && tower.observedAnchors === 4 && tower.frames?.length === 4 &&
    validPos(tower.chest) && !['UNAVAILABLE', undefined].includes(tower.chest.status),
    prefix + '观测不完整 ' + (tower.reason || tower.coverage));
  check(['NONE','CLOCKWISE_90','CLOCKWISE_180','COUNTERCLOCKWISE_90'].includes(tower.rotation)
    && tower.trapSites?.length === (['main','sand'].includes(variant) ? 4 : 0)
    && tower.trapSites.every(site => validPos(site) && site.block && site.block !== 'UNAVAILABLE'),
    prefix + '缺少旋转或机关观测');
  if (tower.chest.status === 'NO_TABLE') {
    check(Number.isInteger(tower.chest.occupiedSlots) && Number.isInteger(tower.chest.itemCount),
      prefix + '缺少箱内数量');
  }
  const time = Date.parse(report.capturedAtUtc);
  check(Number.isFinite(time), prefix + '缺少导出时间');
  const anchors = new Set();
  const ids = new Set();
  for (const [i,f] of tower.frames.entries()) {
    check(validPos(f) && f.slot === i + 1 && typeof f.status === 'string' && f.status !== 'UNAVAILABLE',
      prefix + '挂点资料不足');
    anchors.add(coords(f).join(','));
    if (['GEM','EMPTY'].includes(f.status)) {
      check(uuid(f.entity) && !ids.has(f.entity) && f.entitiesAtAnchor === 1 && f.type === 'minecraft:item_frame' &&
        ['north','east','south','west'].includes(f.expectedFacing) && f.expectedFacing === f.facing,
        prefix + '框身份有误或重复');
      ids.add(f.entity);
      check(f.status === 'GEM' ? f.item === 'apotheosis:gem' && f.gem && f.rarity : !f.item && !f.gem && !f.rarity,
        prefix + '框内容与状态矛盾');
    }
  }
  check(anchors.size === 4 && tower.observedGems === tower.frames.filter(f => f.status === 'GEM').length,
    prefix + '挂点或宝石数不一致');
  return {tower,time};
}

function compare(reports) {
  check(reports.length === 3, '请按首次进入、取走后重入、重载后顺序提供三份快照');
  const [base, after, reload] = reports.map(read);
  check(base.time < after.time && after.time < reload.time, '快照重复或时间顺序有误');
  const a = base.tower, b = after.tower, c = reload.tower;
  const identity = t => [t.portal,t.gate,t.pocket,t.rotation,coords(t.chest),
    t.frames.map(f => [f.slot,coords(f),f.expectedFacing])];
  for (const t of [b,c]) check(same(identity(a),identity(t)), '跨实例、重新指派或挂点变化，不能直接对比');
  const differences = [];
  const empty = b.frames.filter(f => f.status === 'EMPTY');
  if (a.observedGems !== 4) differences.push('首次观测未见四颗完整宝石');
  if (empty.length !== 1 || b.observedGems !== 3) differences.push('重入时未见一空三满');
  const slots = a.frames.map((f,i) => {
    const g = b.frames[i], h = c.frames[i];
    if (f.entity !== g.entity) differences.push('框 ' + f.slot + ' 重入时实体变化或缺失');
    else if (g.status !== 'EMPTY' && !same(f,g)) differences.push('框 ' + f.slot + ' 重入时内容变化');
    if (!same(g,h)) differences.push('框 ' + f.slot + ' 重载后实体或内容变化');
    return {slot:f.slot, status:[f.status,g.status,h.status], initialGem:f.gem, initialRarity:f.rarity};
  });
  const chests = [a,b,c].map(t => t.chest);
  if (a.chest.status !== 'TABLE_PENDING') differences.push('首次观测未见待展开的原箱表');
  if (b.chest.status !== 'NO_TABLE' || c.chest.status !== 'NO_TABLE') differences.push('取物后原箱或箱表状态需复核');
  if (!same(b.chest,c.chest)) differences.push('重载后箱子、数量或周围方块有变');
  if (!same(a.trapSites,b.trapSites) || !same(b.trapSites,c.trapSites)) differences.push('机关位置的方块发生变化');
  return {gate:a.gate, portal:a.portal, slots, chests, differences, runtimeAcceptancePassed:false,
    note:'仅对比三个时点。快照无法证明实际重启、物品去向、同数量替换或变化原因。'};
}

if (require.main === module) {
  try {
    const paths = process.argv.slice(2);
    check(paths.length === 3, '用法 node compare-tower.cjs 首次.json 重入.json 重载.json');
    const result = compare(paths.map(file => JSON.parse(fs.readFileSync(file,'utf8'))));
    console.log(JSON.stringify(result,null,2));
    if (result.differences.length) process.exitCode = 1;
  } catch (e) {
    console.error('无法对比', e.message);
    process.exitCode = 2;
  }
}
module.exports = {compare};
