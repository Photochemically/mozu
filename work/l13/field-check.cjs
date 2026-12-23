'use strict';
// Compare a terminal build measurement and one scoped audit. Does not load a save or grant acceptance.
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const templates = new Map(fs.readFileSync(path.join(__dirname, 'bridge/src/main/resources/field-v1.tsv'), 'utf8')
  .trim().split(/\r?\n/).map(row => {
    const [id, , , , , , , tier, cost] = row.split('\t');
    return [id, { tier:+tier, cost:+cost }];
  }));
const fauna = new Set(['grave_mike_and_rory', 'grave_nino_4416', 'grave_the_gentleman_frog']);
const groups = [
  // Maps, tier, total points, ranks (melee, ranged, mobile, elite, boss), boss cost
  [['merchant_campsite'], 2, 10, [10,0,0,0,0], 0],
  [['merchant_campsite'], 5, 46, [5,3,1,2,1], 10],
  [['monastery','greenwood_pub'], 2, 12, [12,0,0,0,0], 0],
  [['monastery','greenwood_pub'], 3, 34, [10,5,3,0,0], 0],
  [['infested_temple','plague_asylum','ceryneian_hind'], 4, 72, [17,7,5,3,0], 0],
  [['shiraz_palace','thornborn_towers'], 3, 60, [22,9,5,0,0], 0],
  [['shiraz_palace','thornborn_towers'], 5, 144, [30,15,8,6,1], 12]
];
function count(n) {
  assert.ok(Number.isSafeInteger(n) && n >= 0, '缺失或无效计数');
  return n;
}
function parse(raw) {
  return JSON.parse(raw, (key, value, ctx) => {
    if (key !== 'seed') return value;
    if (typeof value === 'number' && ctx?.source) return ctx.source;
    assert.ok(Number.isSafeInteger(value), '大种子需要支持 JSON.parse 源值的 Node');
    return String(value);
  });
}
function check(r, a) {
  assert.ok(r.reportSchema===1 && r.runtimeAcceptancePassed===false && r.state==='READY' && r.portalPhaseAtFinish==='READY');
  assert.ok(a.reportSchema===2 && a.source==='current_server_memory' && a.runtimeAcceptancePassed===false);
  assert.ok(a.scope && a.portalCount===1 && a.portals.length===1);
  const p = a.portals[0], tier = count(p.effectiveTier);
  assert.ok(tier>=1 && tier<=5 && p.id===a.scope && p.id===r.portal && p.phase==='READY');
  assert.equal(r.seed,p.seedExact);
  assert.equal(p.destination.dimension,'dimdoors:dungeon_pockets');
  assert.equal(p.structure,r.structure);
  assert.equal(p.selection.target,r.structure);
  assert.ok(r.structure.startsWith('dungeons_arise:'));
  const name=r.structure.split(':')[1], f=r.field, pending=[];
  const summary = { portal:p.id, name, tier, pending, runtimeAcceptancePassed:false };
  if (name!=='plague_asylum') {
    assert.equal(f?.edition,'grass_v1');
    assert.ok(count(f.ground)>0 && count(f.usable)<=f.ground);
    assert.equal(f.chancePerTenThousand,Math.min(9000,Math.floor(10000*f.usable/f.ground)));
    if (p.doorType==='CHERRY') {
      assert.ok(tier===1 && ['small_prairie_house','merchant_campsite','monastery'].includes(name));
      assert.ok(f.residentAdded===true && templates.get(f.house)?.tier===0 && f.house.split('_')[1]===f.job);
      summary.house=f.house;
    } else assert.ok(f.house===undefined && f.job===undefined && f.residentAdded===undefined);
    assert.ok(Array.isArray(f.planned) && Array.isArray(f.placed));
    assert.ok(f.planned.length<=3 && (f.planned.length===0 || f.chancePerTenThousand>0));
    for (const ids of [f.planned,f.placed]) assert.equal(ids.length,new Set(ids).size);
    let price=0;
    for(const id of f.planned) {
      const site=templates.get(id);
      assert.ok(site && site.tier>0 && site.tier<=tier && (tier===1 || !fauna.has(id)));
      price+=site.cost;
    }
    assert.ok(price<=[0,1,2,4,6,8][tier]);
    assert.deepEqual(f.placed,f.planned.filter(id=>f.placed.includes(id)));
    if(f.placed.length!==f.planned.length) pending.push('计划墓地有未落地项，查占位日志');
    summary.chance=f.chancePerTenThousand/10000;
    summary.graves=f.placed;
  }
  const profile=groups.find(([names,t])=>names.includes(name)&&t===tier);
  if(profile){
    const [, , points, caps, boss]=profile, b=r.encounterBudget;
    assert.equal(b.battlePoints,points);
    assert.equal(b.reinforcementWaves,Math.max(0,tier-3));
    assert.equal(b.reservedPoints,3*b.reinforcementWaves);
    assert.equal(b.budget,points-b.reservedPoints);
    assert.equal(b.retainedCost,1);
    assert.equal(b.deducted,Math.min(b.budget,count(b.retainedHostiles)));
    const roles=['melee','ranged','mobile','elite','boss'];
    for(const prefix of ['planned','placed']){
      const rows=b[prefix+'Roles'];
      assert.ok(Object.keys(rows).every(k=>roles.includes(k)));
      let used=b.deducted+count(b[prefix+'MechanicPoints']), members=0;
      for(const [i,key] of roles.entries()){
        const n=count(rows[key]??0);
        assert.ok(n<=caps[i] && n<=(b.plannedRoles[key]??0));
        used+=n*[1,2,2,4,boss][i];
        members+=n;
      }
      assert.equal(members,b[prefix+'Members']);
      assert.equal(used,prefix==='planned'?b.plannedPoints:b.usedPoints);
      assert.ok(used<=b.budget);
    }
    assert.equal(b.refundedPoints,b.plannedPoints-b.usedPoints);
    assert.equal(b.unplacedMembers,b.plannedMembers-b.placedMembers);
    assert.ok(b.plannedMembers<=count(b.positions));
    summary.target=caps.reduce((a,b)=>a+b,0);
    summary.retained=b.retainedHostiles;
    summary.placed=b.placedMembers;
    assert.ok(summary.placed<=Math.max(0,summary.target-summary.retained));
    if (summary.placed+summary.retained!==summary.target) pending.push('实际人数偏离目标，核对原怪和安全站位');
    if (boss && (b.bossStatus!=='placed'||b.placedRoles.boss!==1)) pending.push('首领未确认落位');
  } else assert.ok(summary.house, '仅适用于本批 18 扇验收门');
  return summary;
}
module.exports={check,parse};
if(require.main===module){
  assert.equal(process.argv.length,4,'node field-check.cjs wda-build-*.json state-*.json');
  console.log(JSON.stringify(check(...process.argv.slice(2).map(f=>parse(fs.readFileSync(f,'utf8')))),null,2));
}
