'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {room,engineer}=require('./check.cjs');
const {verify,compare}=require('../exterior/verify.cjs');
const {review}=require('../buildings/review.cjs');
const snapshot=(...rows)=>({scope:'all_instances',exteriorLoot:rows});
const receipt=status=>({status,added:0,removed:0,unpriced:0,value36:0,debit36:0});
function chest(){
  return {sample:'a',host:'minecraft:overworld',root:room,profile:'field',cap36:3024,mode:'SETTLE',state:'FINAL',
    kind:'chest',access:'player',raw36:288,planned36:288,protected36:0,held36:288,paid36:288,
    wouldRemove:0,removed:0,unpriced:0,watch:0,
    building:{id:'room/minecraft:monster_room/-16/15/-36',family:'room',grade:2,floor:0,sites:1,
      limit36:3024,budget36:3024,share36:3024,bonusShare36:423,dynamic36:423,allowed36:3024,bonusLimit36:423,
      asked36:0,granted36:0,paidBonus36:0,conversions:0,extras:0,gems:0,wouldRestore:0,wouldBlock:0,ambiguous:0},
    menu:{...receipt('ADDED'),added:2,value36:288,debit36:288}};
}
function crate(){
  const c=chest();
  Object.assign(c,{kind:'crate',root:engineer.root,profile:'engineer',cap36:2016});
  Object.assign(c.building,{id:'vanilla/minecraft:village_plains/0/0',family:'village',grade:1,
    limit36:2016,budget36:2016,share36:2016,allowed36:2016,bonusShare36:161,dynamic36:161,bonusLimit36:161});
  return c;
}
const reject=row=>assert.throws(()=>verify(snapshot(row)));
test('新怪物房单独签发，原单箱回执仍能读取',()=>{
  const row=chest();
  const s=snapshot(row),r=verify(s);
  assert.equal(r.buildings[0].debited36,576);
  assert.equal(r.compat.byMode.SETTLE.debit36,288);
  assert.equal(review(s,s).compat.rooms,1);
  delete row.building;delete row.menu;
  assert.equal(verify(s).compat,undefined);
  assert.equal(compare(s,s).advanced,0);
});
test('不以怪物房名称代替结构身份或箱位约束',()=>{
  for(const id of ['room/minecraft:monster_room/0/0','room/minecraft:monster_room/0/0/2049',
    'room/minecraft:monster_room/-0/0/10','room/minecraft:monster_room/0/0/0/1',
    'room/minecraft:monster_room/30000001/0/-6','room/other/0/0/0']){
    const c=chest();c.building.id=id;reject(c);
  }
  for(const change of [{sites:3},{floor:1},{grade:3}]){const c=chest();Object.assign(c.building,change);reject(c)}
  reject({...chest(),kind:'barrel'});
});
test('双箱计作同一间房，拒绝用后加奖励挪用另一箱的份额',()=>{
  const a=chest(),b=chest();b.sample='b';
  for(const c of [a,b]){
    Object.assign(c.building,{sites:2,budget36:5594,share36:2797,bonusShare36:391,dynamic36:782,
      allowed36:2797,bonusLimit36:391});
    Object.assign(c.menu,{value36:2592,added:18,debit36:2509});
  }
  const s=snapshot(a,b),r=verify(s);
  assert.equal(r.compat.rooms,1);assert.equal(r.buildings[0].debited36,5594);
  assert.equal(r.compat.needsReview,2);
  b.building.allowed36++;b.menu.debit36++;
  assert.throws(()=>verify(s),/透支/);
});
test('工程师木箱可独立登记或归入村庄，不允许借用原版表、普通箱体或错误宿主',()=>{
  const c=crate();assert.equal(verify(snapshot(c)).compat.crates,1);
  c.kind='reinforced';assert.equal(verify(snapshot(c)).buildings.length,1);
  c.building.id='vanilla/minecraft:igloo/0/0';reject(c);
  delete c.building;assert.equal(verify(snapshot(c)).compat.crates,1);
  for(const diff of [{kind:'chest'},{host:'minecraft:the_end'},{profile:'field'},{cap36:3024}])reject({...c,...diff});
  const v=chest();delete v.building;reject({...v,kind:'crate'});
});
test('单箱按本箱余额准确入账，调查组按计划扣款并保留实付',()=>{
  const c=crate();delete c.building;
  Object.assign(c,{mode:'SURVEY',paid36:0});
  Object.assign(c.menu,{value36:2880,added:20,debit36:1728});
  const r=verify(snapshot(c)).compat;
  assert.equal(r.byMode.SURVEY.outside36,1152);assert.equal(r.needsReview,1);
  c.menu.debit36--;reject(c);c.menu.debit36+=2;reject(c);
});
test('移出或替换不给退款，未知价格不能凭空入账',()=>{
  const c=chest();Object.assign(c.menu,{status:'MIXED',removed:1,debit36:0});
  const r=verify(snapshot(c));assert.equal(r.compat.needsReview,1);assert.equal(r.buildings[0].debited36,288);
  c.menu.debit36=1;reject(c);
  c.menu={...receipt('ADDED'),unpriced:1,added:1};assert.equal(verify(snapshot(c)).compat.needsReview,1);
  c.menu.value36=1;reject(c);
});
test('自动化与无法绑定玩家菜单区分记录',()=>{
  const c=chest();c.access='no_player';reject(c);
  c.menu=receipt('NO_PLAYER');assert.equal(verify(snapshot(c)).compat.needsReview,0);
  c.access='player';reject(c);
  for(const key of ['UNBOUND','UNSUPPORTED','OUTSIDE_MENU']){
    c.menu=receipt(key);assert.equal(verify(snapshot(c)).compat.needsReview,1);
  }
});
test('观察窗口可收尾一次，不可重写首开或在重载后重算',()=>{
  const a=chest();a.menu=receipt('OBSERVING');
  const b=chest();b.menu=receipt('CLEAN');
  assert.equal(compare(snapshot(a),snapshot(b)).after.compat.needsReview,0);
  assert.throws(()=>compare(snapshot(b),snapshot(chest())));
  b.paid36--;assert.throws(()=>compare(snapshot(a),snapshot(b)));
  b.paid36++;b.menu=receipt('OUTSIDE_MENU');assert.throws(()=>compare(snapshot(a),snapshot(b)));
});
test('拒绝负数、非整数、超出槽位总数及错误状态',()=>{
  for(const patch of [{added:1729},{added:-2},{added:1.5},{unpriced:3},{value36:1},{debit36:289},
    {removed:1},{debit36:-1},{status:'MIXED'},{status:'CLEAN'},{status:'REOPENED'},{extra:0}]){
    const c=chest();Object.assign(c.menu,patch);reject(c);
  }
  reject({...chest(),state:'HELD'});reject({...chest(),state:'PENDING'});
});
test('仅登记不作为首开证据，单次导出也不算重载对照',()=>{
  function pending(c){
    c.state='PENDING';
    for(const key of ['access','raw36','planned36','protected36','held36','paid36','wouldRemove','removed','unpriced','watch','menu'])delete c[key];
    for(const key of ['allowed36','bonusLimit36','asked36','granted36','paidBonus36','conversions','extras','gems','wouldRestore','wouldBlock','ambiguous'])delete c.building[key];
    return c;
  }
  const a=chest(),b=crate();b.sample='b';b.access='no_player';b.menu=receipt('NO_PLAYER');
  const final=snapshot(a,b),start=snapshot(...[a,b].map(x=>pending(structuredClone(x))));
  const first=review(start);
  assert(first.gaps.includes('monsterRoom')&&first.gaps.includes('engineerCrate'));
  assert.equal(first.compat.coverage.room.registered,1);
  assert.equal(first.compat.coverage.crate.final,0);
  const once=review(start,final);
  assert(!once.gaps.includes('monsterRoom')&&!once.gaps.includes('engineerCrate'));
  assert(once.gaps.includes('stableRoom')&&once.gaps.includes('stableCrate')&&once.gaps.includes('stableAddition'));
  assert.equal(once.compat.coverage.crate.noPlayer,1);
  assert.equal(once.compat.coverage.room.menuRead,1);
  const twice=review(final,structuredClone(final));
  assert(!twice.gaps.includes('stableRoom')&&!twice.gaps.includes('stableCrate')&&!twice.gaps.includes('stableAddition'));
  assert.equal(twice.compat.coverage.menuAddition.stable,1);
});
test('观察中的记录收尾需要新的对照快照',()=>{
  const pending=chest();pending.menu=receipt('OBSERVING');
  const result=review(snapshot(pending),snapshot(chest()));
  assert.equal(result.compat.coverage.menuAddition.final,1);
  assert.equal(result.compat.coverage.menuAddition.stable,0);
  assert.equal(result.evidence.unchangedFinal,0);
  assert(result.gaps.includes('stableAddition'));
});
test('锁定原件中的模板、权重和直接引用可复查',()=>{
  const {audit,file}=require('./audit.cjs'),data=audit();assert.deepEqual(data,require(file));
  assert.equal(data.archives,25);
  const e=data.engineering;
  assert.deepEqual([e.templates,e.sites,e.rolls,e.total,e.items.length,e.mean],[25,50,4,144,17,26.574074]);
  assert.equal(new Set(e.items.map(i=>i.id)).size,15);
  assert(e.items.every(i=>i.unit36>0));
  assert(data.references.random.some(n=>n.endsWith('.WoodenCrateBlockEntity')));
});
test('相同抽取倒序开箱不重分份额，两种开法及追加压力均逐项核对',()=>{
  const rows=require('./projection.json').rows;
  const prices=new Map(require('./audit.json').engineering.items.map(i=>[i.id,i.unit36]));
  for(const row of rows){
    const n=row.roots.filter(id=>id===engineer.root).length;
    const back=row.reverse;
    assert.equal(back.empty,0);assert(back.peak36<=row.limit36);
    assert(Math.abs(row.base-back.base)<0.1);
    assert(Math.abs(back.stress.charged+back.stress.outside-12*row.roots.length)<0.0002);
    assert.equal(row.engineering.length,n?prices.size:0);
    for(const i of row.engineering){
      assert(prices.has(i.id));
      for(const count of [i.kept,i.reverseKept,i.stressed,i.reverseStressed]){
        assert(Number.isInteger(count)&&count>=0&&count<=i.offered);
        if(i.id.endsWith(':blueprint'))assert.equal(count,i.offered);
      }
    }
    if(n&&n===row.roots.length){
      const total=k=>row.engineering.reduce((sum,i)=>sum+i[k]*prices.get(i.id),0)/36/2048;
      for(const [k,expected] of [['offered',row.raw],['kept',row.base],['stressed',row.stress.base],
        ['reverseKept',back.base],['reverseStressed',back.stress.base]])assert(Math.abs(total(k)-expected)<0.0001,k);
    }
  }
});
test('五种布局重算，蓝图、总额及追加压力分账均守恒',()=>{
  const {project,file}=require('./project.cjs'),data=project();
  assert.deepEqual(data,require(file));assert.equal(data.draws,26624);
  assert.deepEqual(data.rows.map(r=>r.roots.length),[1,2,1,2,7]);
  for(const row of data.rows){
    assert(row.peak36<=row.limit36&&row.raw>=row.base&&row.base>0);
    assert.equal(row.empty,0);assert.equal(row.blueprints,row.retained);
    if(row.roots.includes(engineer.root))assert(row.blueprints>0);
    assert(row.stress.outside>0);
    assert(Math.abs(row.stress.charged+row.stress.outside-12*row.roots.length)<0.0002);
  }
});
