'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const {compare} = require('./compare-tower.cjs');

function captures() {
  const id = '0c2b92be-596a-42e5-b6ac-840302dd5f8a';
  return [0,1,2].map(i => ({
    scope:id, capturedAtUtc:'2026-12-16T09:00:0'+i+'Z',
    portals:[{id,phase:'READY',structure:'apotheosis:tower_spruce',
      destination:{dimension:'dimdoors:dungeon_pockets',nativePocketId:4}}],
    apoTower:{gate:'apo_spruce_iv',portal:id,pocket:4,rotation:'NONE',coverage:'OBSERVED',
      observedAnchors:4,observedGems:i ? 3 : 4,trapSites:[],
      chest:{x:3,y:16,z:6,...(i ? {status:'NO_TABLE',occupiedSlots:4,itemCount:11} : {status:'TABLE_PENDING'})},
      frames:[1,2,3,4].map(slot => ({slot,x:slot,y:3,z:4,expectedFacing:'east',facing:'east',
        entitiesAtAnchor:1,entity:'00000000-0000-0000-0000-00000000000'+slot,type:'minecraft:item_frame',
        ...(i && slot===2 ? {status:'EMPTY'} : {status:'GEM',item:'apotheosis:gem',
          gem:'apotheosis:core/lunar',rarity:'apotheosis:rare'})}))}
  }));
}

test('取一颗后同框仍空，另外三颗、箱内计数不变，只输出观察', () => {
  const result=compare(captures());
  assert.deepEqual(result.differences,[]);
  assert.deepEqual(result.slots[1].status,['GEM','EMPTY','EMPTY']);
  assert.equal(result.runtimeAcceptancePassed,false);
});

test('拒绝混用其他门、重指派、全量导出和调换顺序', () => {
  for (const change of [
    r => {r.scope='all_instances';},
    r => {r.apoTower.pocket=8;r.portals[0].destination.nativePocketId=8;},
    r => {r.apoTower.frames[1].x=-16;},
    r => {r.portals[0].structure='apotheosis:tower_leaf';},
    r => {r.portals[0].destination.dimension='minecraft:overworld';},
    r => {r.scope=r.portals[0].id=r.apoTower.portal='ebbf2ddb-385a-4ef6-8998-a8818a80a995';}
  ]) {
    const rows=captures();
    change(rows[1]);
    assert.throws(()=>compare(rows));
  }
  assert.throws(()=>compare(captures().reverse()),/顺序/);
  const rows=captures();
  assert.throws(()=>compare([rows[0],rows[1],rows[1]]),/重复/);
});

test('拒绝部分观测、重复实体与不一致的计数', () => {
  for (const change of [
    t => {t.coverage='PARTIAL';},
    t => {t.frames[0].status='UNAVAILABLE';},
    t => {t.frames[1].entity=t.frames[0].entity;},
    t => {t.observedGems=4;},
    t => {delete t.chest.itemCount;},
    t => {delete t.trapSites;}
  ]) {
    const rows=captures();change(rows[1].apoTower);
    assert.throws(()=>compare(rows));
  }
});

test('重新出现、框被换掉、品质变化和原箱计数变化分别提示', () => {
  const rows=captures();
  const t=rows[2].apoTower;
  t.frames[1]=rows[0].apoTower.frames[1];t.observedGems=4;
  t.frames[0].rarity='apotheosis:epic';
  t.chest.itemCount++;
  rows[1].apoTower.frames[2].entity='10000000-0000-0000-0000-000000000004';
  const notes=compare(rows).differences.join(' ');
  for (const key of ['框 1 重载','框 2 重载','框 3 重入','箱子'])assert.ok(notes.includes(key));
});

test('缺框不等于取空，陷阱方块变化另报', () => {
  const rows=captures();
  for (const r of rows) {
    r.portals[0].structure='apotheosis:tower_main';
    r.apoTower.gate='apo_main_iv';
    r.apoTower.trapSites=[1,2,3,4].map(x=>({x,y:17,z:5,block:'minecraft:tnt'}));
  }
  rows[2].apoTower.trapSites[1].block='minecraft:air';
  rows[1].apoTower.frames[1]={x:2,y:3,z:4,slot:2,status:'MISSING',entitiesAtAnchor:0,expectedFacing:'east'};
  const notes=compare(rows).differences.join(' ');
  assert.match(notes,/一空三满/);
  assert.match(notes,/机关/);
});
