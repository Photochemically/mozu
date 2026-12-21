'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const {verify,compare}=require('../exterior/verify.cjs');
const {review}=require('../buildings/review.cjs');
const {check,debited}=require('./check.cjs');
const {engineer}=require('../compat/check.cjs');
const event=(state='PAID',overrides={})=>{
  const waiting=['WAITING','STOPPED','DETACHED'].includes(state);
  return {key:'test:iron',item:'minecraft:iron_ingot',to:'PLAYER',count:3,delay:20,unit36:144,
    state,room36:waiting?0:432,sent:state==='PAID'?3:0,debit36:['WRITING','UNCERTAIN','PAID'].includes(state)?432:0,...overrides};
};
function row(...deliveries){
  return {sample:'b',host:'minecraft:overworld',root:engineer.root,profile:'engineer',cap36:2016,mode:'SETTLE',
    state:'FINAL',kind:'crate',access:'player',raw36:288,planned36:288,protected36:0,held36:288,paid36:288,
    wouldRemove:0,removed:0,unpriced:0,watch:0,forgeScreen:true,
    building:{id:'vanilla/minecraft:village_plains/0/0',family:'village',grade:1,floor:0,sites:1,
      limit36:2016,budget36:2016,share36:2016,bonusShare36:161,dynamic36:161,allowed36:2016,bonusLimit36:161,
      asked36:0,granted36:0,paidBonus36:0,conversions:0,extras:0,gems:0,wouldRestore:0,wouldBlock:0,ambiguous:0},
    menu:{status:'ADDED',added:1,removed:0,unpriced:0,value36:144,debit36:144},deliveries};
}
const snap=r=>({scope:'all_instances',exteriorLoot:[r]});
const bad=r=>assert.throws(()=>verify(snap(r)));
function pilot(){
  return row(event('PAID',{key:'probe:paper',item:'minecraft:paper',count:1,delay:0,unit36:36,room36:36,sent:1,debit36:36}),
    event('PAID',{key:'probe:torch',item:'minecraft:torch',to:'BOX',delay:20,unit36:18,room36:54,debit36:54}),
    event('PAID',{key:'probe:bread',item:'minecraft:bread',count:1,delay:40,unit36:36,room36:36,sent:1,debit36:36}));
}
test('现场核对需要同档两份，整组到账和提前关窗分开',()=>{
  const {inspect}=require('./probe.cjs'),a=pilot(),b=pilot();
  b.sample='c';delete b.building;delete b.forgeScreen;
  for(const g of b.deliveries.slice(1))Object.assign(g,{state:'DETACHED',sent:0,debit36:0,room36:0});
  for(const item of [a,b]){
    item.menuPath='slot';item.menuOwner='PLAYER_SLOTS';
    for(const g of item.deliveries)g.proof=g.state==='PAID'?'READ_BACK':'MENU_CLOSED';
  }
  const s=snap(a);s.exteriorLoot.push(b);
  const out=inspect(s,s);
  assert.deepEqual(out.gaps,[]);assert.equal(out.needsReview,false);
  assert.deepEqual(out.results.map(r=>[r.outcome,r.paid36]),[['delivered',126],['detached',36]]);
  assert.equal(inspect(snap(a),snap(a)).gaps[0],'earlyClose');
  assert(inspect(snap(row(event())),snap(row(event()))).needsReview);
});
test('排队、缺请求、只收到一部分均不能宣称实物已送齐',()=>{
  const {inspect}=require('./probe.cjs'),a=pilot(),b=pilot();
  for(const g of a.deliveries.slice(1))Object.assign(g,{state:'WAITING',sent:0,debit36:0,room36:0});
  assert.equal(inspect(snap(a),snap(a)).results[0].outcome,'waiting');
  assert.equal(inspect(snap(a),snap(b)).results[0].outcome,'compareAgain');
  Object.assign(b.deliveries[1],{state:'PARTIAL',sent:1,debit36:18});
  assert.equal(inspect(snap(b),snap(b)).results[0].outcome,'review');
  b.deliveries.pop();assert.throws(()=>inspect(snap(b),snap(b)));
});
test('原件核实自定义开屏、事件、直发及延迟调用，类引用不等于发奖',()=>{
  const {audit,file}=require('./audit.cjs'),r=audit();assert.deepEqual(r,require(file));
  assert.equal(r.archives,25);assert.equal(r.openEventReferences.length,3);
  assert(r.forgeScreenCandidates.some(n=>n.endsWith('.IEEntityBlock')));
  assert(!r.forgeScreenCandidates.some(n=>n.endsWith('.PacketEnderRingKey')));
});
test('登记与归属要求，旧回执无需伪造新证据',()=>{
  const r=row(event());delete r.deliveries;delete r.forgeScreen;
  assert.equal(verify(snap(r)).delivery,undefined);
  for(const key of ['UNBOUND','UNSUPPORTED','OUTSIDE_MENU','NO_PLAYER','OBSERVING','MIXED']){
    const x=row(event());x.menu={status:key,added:0,removed:key==='MIXED'?1:0,unpriced:0,value36:0,debit36:0};
    if(key==='NO_PLAYER'){x.access='no_player';delete x.forgeScreen}
    bad(x);
  }
  bad({...row(event()),forgeScreen:false});bad(row());bad({...row(event()),state:'HELD'});
});
test('Forge 物理箱首开、直接和延迟三笔只记一次',()=>{
  const r=row(event(),event('PAID',{key:'test:box',to:'BOX'}),event('PAID',{key:'test:now',delay:0}));
  const s=snap(r),totals=verify(s);
  assert.equal(totals.buildings[0].debited36,1728);
  assert.equal(totals.delivery.forgeBound,1);
  const out=review(s,s);
  assert.equal(out.delivery.stable,3);assert.equal(out.delivery.needsReview,0);
  assert(!out.gaps.some(k=>['customScreen','stableDeliveries','PLAYER/immediate','BOX/delayed','PLAYER/delayed'].includes(k)));
  delete r.forgeScreen;assert(review(s).gaps.includes('customScreen'));
});
test('同源重复、空键、额度伪造、超量及越权品种被拒绝',()=>{
  bad(row(event(),event()));bad(row(...Array.from({length:9},(_,i)=>event('WAITING',{key:'x:'+i}))));
  for(const prop of [{key:'abc'},{key:'a:'},{key:'xyz:'+('z'.repeat(80))},{count:65},{unit36:17},
    {item:'minecraft:nether_star'},{state:'PAID',sent:1},{delay:201},{delay:-1},{room36:433},{to:'CART'},
    {debit36:431},{sent:0},{state:'LOST'},{count:3.1},{test:0}]){
    bad(row(event('PAID',prop)));
  }
  const blank=row(event('WAITING',{key:'test:z',item:'immersiveengineering:stick_treated',unit36:18}));
  assert.doesNotThrow(()=>check(blank));blank.root='minecraft:chests/simple_dungeon';
  assert.throws(()=>check(blank));
});
test('完成后不能改写物品、目的地、数量、顺序、来源或删除记录',()=>{
  for(const patch of [{to:'BOX'},{key:'test:y'},{delay:10},{count:4},{item:'minecraft:paper',unit36:36,room36:108,debit36:108}]){
    const a=snap(row(event())),b=snap(row(event('PAID',patch)));verify(b);assert.throws(()=>compare(a,b));
  }
  const a=snap(row(event(),event('WAITING',{key:'test:other'}))),b=structuredClone(a);
  b.exteriorLoot[0].deliveries.reverse();assert.throws(()=>compare(a,b));
  b.exteriorLoot[0].deliveries.shift();assert.throws(()=>compare(a,b));
});
test('延迟到账可由待写转预留再部分完成，不能将发放中算作跨快照稳定',()=>{
  const queued=snap(row(event('WAITING'))),held=snap(row(event('WRITING')));
  const partial=snap(row(event('PARTIAL',{sent:1,debit36:144})));
  assert.equal(review(queued,held).evidence.unchangedFinal,0);
  assert.equal(verify(held).delivery.byPath['SETTLE/PLAYER/delayed'].held36,432);
  const result=review(held,partial);
  assert.equal(result.delivery.byPath['SETTLE/PLAYER/delayed'].short,2);
  assert.equal(result.delivery.stable,0);assert.equal(result.compat.coverage.crate.stable,0);
  assert.equal(review(partial,partial).delivery.stable,1);
  assert.throws(()=>compare(held,queued));assert.throws(()=>compare(partial,held));
});
test('观察期间只允许收尾一次，后续不能追加请求',()=>{
  const initial=row();delete initial.deliveries;
  initial.menu={status:'OBSERVING',added:0,removed:0,unpriced:0,value36:0,debit36:0};
  const settled=row(event('WAITING'));
  assert.doesNotThrow(()=>compare(snap(initial),snap(settled)));
  const noOffers=row();delete noOffers.deliveries;
  assert.throws(()=>compare(snap(noOffers),snap(settled)));
  assert.throws(()=>compare(snap(initial),snap({...settled,paid36:260})));
});
test('满箱、断连、重启与写入中断有不同的保留金额',()=>{
  for(const state of ['FULL','DETACHED','STOPPED','UNCERTAIN']){
    const start=snap(row(event(state==='UNCERTAIN'?'WRITING':'WAITING')));
    const r=row(event(state)),out=review(start,snap(r));
    assert.equal(out.delivery.needsReview,1);assert.equal(out.delivery.inFlight,0);
    assert.equal(debited(r),state==='UNCERTAIN'?432:0);
    assert.throws(()=>compare(snap(r),snap(row(event()))));
  }
  assert.throws(()=>compare(snap(row(event('WRITING'))),snap(row(event('DETACHED')))));
  assert.throws(()=>compare(snap(row(event('WRITING'))),snap(row(event('PAID',{room36:288,sent:2,debit36:288})))));
});
test('整箱与未成组箱都不能重复消费菜单余额',()=>{
  const r=row(...Array.from({length:4},(_,i)=>event('PAID',{key:'case:'+i})));
  bad(r);delete r.building;bad(r);
  r.deliveries.pop();verify(snap(r));
  r.deliveries.push(event('CAPPED',{room36:2}));
  assert.equal(verify(snap(r)).delivery.byPath['SETTLE/PLAYER/delayed'].capped,3);
  bad(row(event('CAPPED',{room36:144})));
});
test('调查组按计划额度做模拟扣款，实付与模拟分开',()=>{
  const r=row(event('PAID',{room36:151,debit36:144}));r.mode='SURVEY';
  const out=verify(snap(r));const line=out.delivery.byPath['SURVEY/PLAYER/delayed'];
  assert.equal(line.paid36,432);assert.equal(line.debit36,144);assert.equal(line.short,0);
  r.mode='SETTLE';bad(r);
});
test('隔离脚本无玩家标签或被拒绝时不追加，获准时故意重复一次',()=>{
  const src=fs.readFileSync(path.join(__dirname,'isolated-probe.js'),'utf8');
  for(const [enabled,allowed,expected] of [[false,false,0],[true,false,1],[true,true,4]]){
    let listener;const seen=new Set(),calls=[],player={getTags:()=>({contains:id=>enabled&&id==='mozu_b4_delivery'})},menu={};
    vm.runInNewContext(src,{PlayerEvents:{inventoryOpened:f=>{listener=f}},Java:{loadClass:name=>{
      assert(name.endsWith('.OpeningRewards'));
      return {offer:(p,m,key,id,to,count,delay)=>{
        assert.equal(p,player);assert.equal(m,menu);calls.push([key,id,to,count,delay]);
        if(!allowed||seen.has(key))return false;seen.add(key);return true;
      }};
    }},console:{info:s=>assert.match(s,/duplicate=false box=true later=true/)}});
    listener({getEntity:()=>player,getInventoryContainer:()=>menu});assert.equal(calls.length,expected);
    if(allowed){
      assert.deepEqual(calls[0],calls[1]);assert.equal(seen.size,3);
      assert.deepEqual(calls.map(c=>c[4]),[0,0,20,40]);
    }
  }
});

test('个人限额脚本只能走本人当前试验，不降级且排斥旧试验标签',()=>{
  const src=fs.readFileSync(path.join(__dirname,'isolated-probe.js'),'utf8');
  for(const [old,enabled,expected] of [[true,true,0],[false,false,1],[false,true,2]]){
    let listen;const calls=[],player={getTags:()=>({contains:n=>n==='mozu_b4_balance'||old})},menu={};
    vm.runInNewContext(src,{PlayerEvents:{inventoryOpened:f=>{listen=f}},Java:{loadClass:()=>({
      offerBalanced:(p,m,...args)=>{assert.equal(player,p);assert.equal(m,menu);calls.push(args);return enabled}
    })},console:{info:()=>{}}});
    listen({getEntity:()=>player,getInventoryContainer:()=>menu});
    assert.deepEqual(calls,[['balance:paper','minecraft:paper',32,0],['balance:bread','minecraft:bread',1,40]].slice(0,expected));
  }
});
