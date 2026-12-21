'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {replay}=require('./receipts.cjs');
const host='minecraft:overworld',nether='minecraft:the_nether',end='minecraft:the_end';
const gift='immersiveengineering:gameplay/hero_of_the_village/machinist';
const line=(sample,amount=0)=>({sample,slot:0,amount});
const e=(sample,action,amount=0,extra={})=>({...line(sample,amount),window:2,action,...extra});
const measure=(host,before,left=0)=>({intake:{host,before,left,increase:before-left}});
const drop=i=>e(i,'DROP');
const move=(from,into,count,base,host)=>({motion:{from,into,count,base,host}});
function input(){
  return {samples:[2,3].map(count=>({stage:'GENERATED',root:gift,
    items:[{item:'immersiveengineering:component_steel',count,unit36:720}]})),
    receipts:[drop(1),drop(2),e(1,'MERGE',0,move(2,1,3,2,host)),e(1,'TRAVEL',0,move(1,0,5,0,nether))]};
}
test('合堆跨维度后设备先收，剩余归不同玩家，转移不增加个人实收',()=>{
  const f=input();
  f.receipts.push(e(1,'HOPPER',3,{...measure(nether,5,2),parts:[line(1,2),line(2,1)]}),e(2,'TRAVEL',0,move(1,0,2,0,end)),
      e(2,'PICKUP',1,{actor:1,...measure(end,2,1)}),e(2,'PICKUP',1,{actor:2,...measure(end,1)}));
  const r=replay(f),g=r.result.ground;
  assert.deepEqual([g.merges,g.transfers,g.openStacks,g.hopper,g.device36],[1,2,0,3,2160]);
  assert.equal(g.pickupByDimension[end],2);assert.equal(r.result.picked,2);
  assert.equal(r.earned({through:5,window:2,actor:0}),0);
  assert.equal(r.earned({through:8,window:2,actor:1}),720);
  assert.equal(r.earned({through:8,window:2,actor:2}),720);
});
test('合并后价格不同仍逐行计价，不把未跟踪物品算作奖励',()=>{
  const f=input();f.samples[1].items[0].unit36=900;
  f.receipts.push(e(1,'MERGE',0,move(1,0,5,3,nether)),e(1,'PICKUP',5,{actor:1,...measure(nether,8),parts:[line(1,2),line(2,3)]}));
  const r=replay(f);
  assert.equal(r.result.ground.ordinaryTaken,3);assert.equal(r.result.ground.observedUnits,8);
  assert.equal(r.result.known36,4140);assert.equal(r.result.ground.untracked,3);
  assert.equal(r.earned({through:6,window:2,actor:1}),4140);
  f.receipts.at(-1).amount=8;assert.throws(()=>replay(f));
});
test('不能换维度、串物品、复用旧落地序号或隐藏来源',()=>{
  for(const edit of [
    f=>f.samples[0].items[0].item='minecraft:coal',
    f=>f.receipts[2].motion.count--,f=>f.receipts[2].motion.from=1,
    f=>f.receipts[3].motion.from=2,f=>f.receipts[3].motion.host=host,f=>f.receipts[3].motion.host='dimdoors:limbo',
    f=>f.receipts[3].motion.uuid='hidden',f=>f.receipts[3].actor=1,
    f=>f.receipts.push(e(1,'CART',5)),
    f=>f.receipts.push(e(2,'CART',3)),
    f=>f.receipts.push(e(1,'PICKUP',3,{actor:1,...measure(nether,5,2),parts:[line(1,1),line(2,2)]})),
    f=>f.receipts.push(e(1,'CART',1,{actor:1})),
    f=>f.receipts.push(e(1,'MERGE',0,move(0,1,60,5,nether))),
    f=>f.receipts.push(e(1,'HOPPER',5,{...measure(nether,5),parts:[line(1,2),line(2,3)]}),e(2,'PICKUP',1,{actor:1}))
  ]){
    const f=input();edit(f);assert.throws(()=>replay(f));
  }
});
test('混堆部分吸取不能归到具体人，疑点会关闭所有相关行',()=>{
  const f=input();f.receipts.push(e(1,'MERGE',0,move(0,1,2,5,nether)));
  f.receipts.push(e(1,'PICKUP',1,{actor:1,...measure(nether,7,6)}));assert.throws(()=>replay(f));
  f.receipts.pop();f.receipts.push(e(1,'REVIEW',0,{parts:[line(1),line(2)]}));
  const r=replay(f).result;
  assert.deepEqual([r.review,r.outstanding,r.known36,r.ground.openStacks],[1,0,0,0]);
  f.receipts.push(e(2,'PICKUP',1,{actor:1}));assert.throws(()=>replay(f));
});
test('漏斗矿车处理全部已知与未知行，既不摊给玩家也不虚构估值',()=>{
  const f=input();delete f.samples[1].items[0].unit36;
  f.receipts.push(e(1,'CART',5,{...measure(nether,5),parts:[line(1,2),line(2,3)]}));
  const r=replay(f).result;
  assert.deepEqual([r.ground.cart,r.ground.device36,r.ground.unpricedDevice,r.actors,r.known36],[5,1440,3,0,0]);
});
test('结算必须持有同维度、完整守恒差额，旧直拾仍可复核',()=>{
  const f=input();
  f.receipts.push(e(1,'HOPPER',2,measure(nether,5,3)));
  assert.equal(replay(f).result.ground.deviceByDimension[nether],2);
  for(const bad of [{},measure(host,5,3),measure(nether,3,1),measure(nether,5,4),
          {intake:{...measure(nether,5,3).intake,increase:4}},{intake:{...measure(nether,5,3).intake,owner:1}}]){
    f.receipts[4]=e(1,'HOPPER',2,bad);assert.throws(()=>replay(f));
  }
  f.receipts=[drop(1),e(1,'PICKUP',1,{actor:1}),e(1,'PICKUP',1,{actor:2,...measure(host,1)})];
  const g=replay(f).result.ground;
  assert.equal(g.legacyPickups,1);assert.equal(g.observedUnits,1);
});
test('跨维度合堆只计算经过指定路线的来源，放在同一批的独立事件不能拼接',()=>{
  const {trace}=require('./route.cjs'),f=input();
  f.receipts.push(e(1,'CART',5,{...measure(nether,5),parts:[line(1,2),line(2,3)]}));
  const proof=trace(f,host,2,'MERGE,TRAVEL,CART');
  assert.deepEqual([proof.arrivals,proof.amount,proof.value36],[1,5,3600]);
  assert.equal(trace(f,host,3,'MERGE,TRAVEL,CART').arrivals,0);
  assert.equal(trace(f,host,0,'TRAVEL,MERGE,CART').arrivals,0);
  assert.throws(()=>trace(f,host,0,'CART,PICKUP'));
  f.receipts=[drop(1),drop(2),e(1,'TRAVEL',0,move(1,0,2,0,nether)),e(2,'HOPPER',3,measure(host,3))];
  assert.equal(trace(f,host,0,'TRAVEL,HOPPER').arrivals,0);
  f.receipts=[drop(1),drop(2),e(1,'TRAVEL',0,move(1,0,2,0,nether)),
    e(2,'TRAVEL',0,move(2,0,3,0,nether)),e(1,'MERGE',0,move(2,1,3,2,nether)),
    e(1,'HOPPER',5,{...measure(nether,5),parts:[line(1,2),line(2,3)]})];
  assert.equal(trace(f,host,3,'TRAVEL,MERGE,HOPPER').amount,3);
});
