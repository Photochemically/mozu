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
test('合堆过门进入机械动力后，出带交给不同设备和玩家只结算一次',()=>{
  const f=input(),step=k=>e(1,k,0,move(1,0,5,0,nether));
  f.receipts.push(step('BELT'));
  const held=replay(f).result;
  assert.deepEqual([held.outstanding,held.ground.inTransit,held.ground.openStacks,held.known36],[5,1,0,0]);
  f.receipts.push(step('EJECT'),e(1,'FUNNEL',1,measure(nether,5,4)),
    e(1,'ENGINEERING',2,{...measure(nether,4,2),parts:[line(1,1),line(2,1)]}),
    e(2,'PICKUP',2,{...measure(nether,2),actor:1}));
  const z=replay(f),r=z.result.ground;
  assert.deepEqual([r.belts,r.ejections,r.inTransit,r.funnel,r.engineering,r.device36],[1,1,0,1,2,2160]);
  assert.equal(z.earned({actor:1,through:f.receipts.length,window:2}),1440);
  const {trace}=require('./route.cjs');
  for(const [action,n] of [['FUNNEL',1],['ENGINEERING',2],['PICKUP',2]])
    assert.equal(trace(f,host,2,'MERGE,TRAVEL,BELT,EJECT,'+action).amount,n);
});
test('带上滞留、失去来源、重复抛出及伪造库存增量均不能算实收',()=>{
  const f=input(),step=k=>e(1,k,0,move(1,0,5,0,nether));
  for(const extra of [
    [step('EJECT')],[step('BELT'),step('BELT')],[step('BELT'),step('EJECT'),step('EJECT')],
    [step('BELT'),e(1,'EJECT',0,move(1,0,5,0,end))],[step('BELT'),e(1,'TRAVEL',0,move(1,0,5,0,end))],
    [step('BELT'),e(1,'MERGE',0,move(0,1,1,5,nether))],[step('BELT'),e(1,'HOPPER',1,measure(nether,5,4))],
    [e(1,'ENGINEERING',1,measure(nether,5,3))],[e(1,'FUNNEL',1,{...measure(nether,5,4),actor:1})]
  ])assert.throws(()=>replay({...f,receipts:f.receipts.concat(extra)}));
  f.receipts.push(step('BELT'),e(1,'REVIEW',0,{parts:[line(1),line(2)]}));
  assert.equal(replay(f).result.ground.quarantined,5);
});
test('传送带漏斗部分提取后仅余量可以落地再发，未上带凭据不能伪造',()=>{
  const f=input();
  const taken=e(1,'BELT_FUNNEL',3,{...measure(nether,5,2),parts:[line(1,2),line(2,1)]});
  assert.throws(()=>replay({...f,receipts:f.receipts.concat(taken)}));
  f.receipts.push(e(1,'BELT',0,move(1,0,5,0,nether)),taken);
  assert.equal(replay(f).result.ground.inTransit,1);
  f.receipts.push(e(2,'EJECT',0,move(1,0,2,0,nether)),e(2,'PICKUP',2,{actor:1,...measure(nether,2)}));
  const z=replay(f).result;
  assert.deepEqual([z.ground.belt_funnel,z.ground.inTransit,z.ground.device36,z.known36],[3,0,2160,1440]);
  assert.equal(require('./route.cjs').trace(f,host,0,'TRAVEL,BELT,BELT_FUNNEL').amount,3);
});

test('漏斗全件转出后按物品重新归属，出口复拾不重复记设备收益',()=>{
  const {trace}=require('./route.cjs');
  const f=input();f.samples.length=1;f.samples[0].items[0].count=1;
  const send=e(1,'DISPATCH',0,{...move(2,0,1,0,host),...measure(host,1)});
  f.receipts=[drop(1),e(1,'HOPPER',1,measure(host,1)),send];
  const t=replay(f).result;
  assert.deepEqual([t.ground.hopper,t.ground.inTransit,t.ground.device36,t.outstanding],[0,1,0,1]);
  f.receipts.push(e(1,'EJECT',0,move(1,0,1,0,host)),e(1,'PICKUP',1,{actor:1,...measure(host,1)}));
  const r=replay(f);assert.equal(r.result.picked,1);assert.equal(r.result.outstanding,0);
  assert.equal(r.earned({through:5,window:2,actor:1}),720);
  assert.equal(trace(f,host,0,'DISPATCH,EJECT,PICKUP').value36,720);
  for(const invalid of [{...move(1,0,1,0,host)},measure(nether,1),measure(host,2)]){
    const bad=structuredClone(f);Object.assign(bad.receipts[2],invalid);assert.throws(()=>replay(bad));
  }
  f.receipts.push(send);assert.throws(()=>replay(f));
  f.receipts.splice(2,4,{...send,action:'DELIVER'});
  const g=replay(f).result.ground;assert.deepEqual([g.hopper,g.delivered,g.device36],[0,1,720]);
  assert.equal(trace(f,host,0,'DELIVER').amount,1);
  f.receipts.push(send);assert.throws(()=>replay(f));
});

const transform=(i,from,into,count,base=0)=>e(i,'PROCESS',0,{product:'create:iron_sheet',...move(from,into,count,base,host)});
function processing(){
  const z=input();z.samples.length=1;
  z.receipts=[drop(1),e(1,'BELT',0,move(1,0,2,0,host)),e(1,'SWITCH',0,move(1,3,2,0,host)),transform(1,3,4,1,1)];
  return z;
}
test('部分加工后只把换带历史传给对应分支，原料和成品分开归属',()=>{
  const {trace}=require('./route.cjs'),z=processing();
  assert.equal(replay(z).result.ground.inTransit,2);
  z.receipts.push(e(1,'EJECT',0,move(3,0,1,0,host)),e(1,'PICKUP',1,{...measure(host,1),actor:1}),
    e(1,'SWITCH',0,{branch:4,...move(4,7,1,0,host)}),e(1,'EJECT',0,{branch:4,...move(7,0,1,0,host)}),
    e(1,'PICKUP',1,{branch:4,...measure(host,1),actor:2}));
  const r=replay(z);
  assert.equal(r.earned({actor:2,through:9,window:2}),720);
  assert.equal(r.earned({actor:1,through:9,window:2}),720);
  assert.equal(r.result.known36,1440);assert.equal(r.result.outstanding,0);
  assert.deepEqual(r.result.ground.products,{'create:iron_sheet':1});
  assert.equal(trace(z,host,0,'BELT,SWITCH,PROCESS,SWITCH,EJECT,PICKUP').amount,1);
  const path=trace(z,host,0,'PROCESS,EJECT,PICKUP');
  assert.equal(path.amount,1);
  assert.deepEqual(path.deliveries,[{root:gift,from:'immersiveengineering:component_steel',to:'create:iron_sheet',
    recipient:'player-2',host,amount:1,source36:720,unknown:0}]);
  assert.equal(trace(z,host,0,'SWITCH,EJECT,PICKUP').amount,2);
  assert.equal(trace(z,host,4,'PROCESS,EJECT,PICKUP').amount,0);
});
test('连续分批加工后成品可以合堆，拆分凭据不串行',()=>{
  const z=processing();
  z.receipts.push(transform(1,3,5,1),e(1,'EJECT',0,{branch:4,...move(4,0,1,0,host)}),
    e(1,'EJECT',0,move(5,0,1,0,host)),e(1,'MERGE',0,{branch:4,...move(5,4,1,1,host)}),
    e(1,'HOPPER',2,{branch:4,...measure(host,2),parts:[{...line(1,1),branch:4},line(1,1)]}));
  assert.equal(replay(z).result.ground.device36,1440);
  delete z.receipts.at(-1).parts[0].branch;assert.throws(()=>replay(z));
});
test('加工账拒绝增殖、伪造产品、旧带重放和越过未登记分支',()=>{
  const z=processing();
  for(const replace of [transform(1,3,4,3),transform(1,1,4,2),transform(1,3,6,2),
      {...transform(1,3,4,2),product:'minecraft:air'},{...transform(1,3,4,2),branch:2},
      {...transform(1,3,4,2),motion:move(3,4,2,0,nether).motion}]){
    const a=structuredClone(z);a.receipts[3]=replace;assert.throws(()=>replay(a));
  }
  z.receipts.push(e(1,'EJECT',0,move(4,0,1,0,host)));assert.throws(()=>replay(z));
});

function sawn(){
  const f=input();f.samples[0].items[0].count=1;f.samples.pop();
  const branch=(id,o)=>({branch:id,...o});
  f.receipts=[drop(1),e(1,'SAW',0,move(1,0,1,0,host)),e(1,'YIELD',0,{...move(1,3,1,0,host),
    products:[{item:'minecraft:oak_planks',count:4},{item:'minecraft:stick',count:3}]}),
    e(1,'DIVERT',0,branch(3,move(3,4,1,3,host))),e(1,'EJECT',0,branch(4,move(4,0,1,0,host))),
    e(1,'HOPPER',1,branch(4,measure(host,1))),
    e(1,'DISPATCH',0,branch(4,{...move(6,0,1,0,host),...measure(host,1)})),
    e(1,'REJOIN',0,branch(4,move(4,8,1,0,host))),
    e(1,'EJECT',0,branch(4,move(8,0,1,0,host))),e(1,'PICKUP',1,branch(4,{actor:1,...measure(host,1)})),
    e(1,'EJECT',0,branch(3,move(3,0,3,0,host))),e(1,'PICKUP',3,branch(3,{actor:2,...measure(host,3)})),
    e(1,'EJECT',0,branch(4099,move(4099,0,3,0,host))),e(1,'PICKUP',2,branch(4099,{actor:1,...measure(host,3,1)})),
    e(1,'PICKUP',1,branch(4099,{actor:2,...measure(host,1)}))];return f;
}
test('一件分七件，换带、分流、重载和两个收货人合计只认一次原值',()=>{
  const f=sawn(),x=replay(f),g=x.result.ground;
  assert.equal(x.earned({through:10,actor:1,window:2}),102);
  assert.equal(x.earned({through:15,actor:1,window:2})+x.earned({through:15,actor:2,window:2}),720);
  assert.deepEqual([g.saws,g.batches,g.diverted,g.rejoined,g.device36,g.inTransit,x.result.outstanding],[1,1,1,1,0,0,0]);
  const {trace}=require('./route.cjs');
  const proof=trace(f,host,0,'SAW,YIELD,DIVERT,DISPATCH,REJOIN,EJECT,PICKUP');
  assert.equal(proof.value36,102);assert.equal(proof.deliveries[0].to,'minecraft:oak_planks');
  assert.equal(trace(f,host,0,'SAW,YIELD,EJECT,PICKUP').value36,720);
  assert.equal(trace(f,host,0,'DIVERT,EJECT,PICKUP').amount,1);
});
test('分支不能冒领旧编号，产物列表必须有界、非空且有真实件数',()=>{
  for(const edit of [a=>a[7].motion.from=3,a=>a[7].motion.into=4,a=>a[2].products=[],
    a=>a[2].products[0].count=0,a=>a[2].products[0].item='minecraft:air',
    a=>a[2].products[1].count=65,a=>a[2].products[0].forged=true,a=>a[14].branch=3]){
    const f=sawn();edit(f.receipts);assert.throws(()=>replay(f));
  }
});
test('漏斗接收已分账的一件后直送容器沿用原份额',()=>{
  const f=sawn();f.receipts.length=7;f.receipts[6].action='DELIVER';
  assert.equal(replay(f).result.ground.device36,102);
  const p=require('./route.cjs').trace(f,host,0,'YIELD,DIVERT,DELIVER');
  assert.equal(p.value36,102);assert.equal(p.deliveries[0].to,'minecraft:oak_planks');
});

test('传送带送入机械锯，料站不实收，同一投入不能重复登记',()=>{
  const f=input();f.samples.pop();
  f.receipts=[drop(1),e(1,'BELT',0,move(1,0,2,0,host)),e(1,'FEED',0,move(1,3,2,0,host)),
    e(1,'YIELD',0,{...move(3,4,2,0,host),products:[{item:'minecraft:oak_planks',count:5}]}),
    e(1,'EJECT',0,{branch:4,...move(4,0,5,0,host)}),e(1,'PICKUP',5,{branch:4,actor:1,...measure(host,5)})];
  const x=replay(f);assert.equal(x.result.ground.feeds,1);assert.equal(x.result.ground.device36,0);
  assert.equal(require('./route.cjs').trace(f,host,0,'BELT,FEED,YIELD,EJECT,PICKUP').value36,1440);
  f.receipts[3].motion.from=1;assert.throws(()=>replay(f));
});

test('研磨每次一件，余料可续办，实收按玩家分离，不能把无增量或半领当整份',()=>{
  const f=input();f.samples.pop();
  const products=[{item:'create:wheat_flour',count:2}];
  f.receipts=[drop(1),e(1,'MILL',0,move(1,0,2,0,host)),e(1,'GRIND',0,{...move(1,3,1,1,host),products}),
    e(1,'COLLECT',2,{branch:3,actor:1,...measure(host,2)}),e(1,'REJOIN',0,move(1,5,1,0,host)),
    e(1,'GRIND',0,{...move(5,6,1,0,host),products}),e(1,'COLLECT',2,{branch:6,actor:2,...measure(host,2)})];
  const z=require('./route.cjs').trace(f,host,0,'MILL,REJOIN,GRIND,COLLECT');
  assert.equal(z.value36,720);assert.equal(z.deliveries[0].recipient,'player-2');
  assert.equal(z.deliveries[0].to,'create:wheat_flour');
  const out=replay(f,host).result;
  assert.equal(out.eligible36,1440);assert.equal(out.ground.collected,4);
  assert.equal(out.ground.device36,0);assert.equal(out.outstanding,0);
  for(const change of [{amount:1,...measure(host,2,1)},{actor:null},{action:'PICKUP'}]){
    const x=structuredClone(f);Object.assign(x.receipts[3],change);assert.throws(()=>replay(x,host));
  }
  delete f.receipts[3].intake;assert.throws(()=>replay(f,host));
});
test('同源两笔合堆整批粉碎，按原价总和分摊，异源与缺价均拒绝',()=>{
  const f=input();f.receipts.pop();
  f.receipts.push(e(1,'CRUSH',0,move(1,0,5,0,host)),
    e(1,'YIELD',0,{...move(1,5,5,0,host),products:[{item:'minecraft:gravel',count:7}]}),
    e(1,'EJECT',0,{branch:5,...move(5,0,7,0,host)}),e(1,'PICKUP',7,{branch:5,actor:1,...measure(host,7)}));
  const z=require('./route.cjs').trace(f,host,0,'MERGE,CRUSH,YIELD,EJECT,PICKUP');
  assert.equal(z.value36,3600);assert.equal(replay(f,host).result.ground.joinedInputs,2);
  f.samples[1].items[0].unit36=0;assert.throws(()=>replay(f,host));
  f.samples[1].items[0].unit36=720;f.samples[1].root='minecraft:archaeology/trail_ruins_common';
  assert.throws(()=>replay(f,host));
});

const dye='minecraft:light_blue_dye';
function twoInputs(){
  const samples=[{root:'apotheosis:book',stage:'GENERATED',items:[{item:'patchouli:guide_book',count:1,unit36:100}]},
    {root:gift,stage:'GENERATED',items:[{item:'immersiveengineering:component_steel',count:1,unit36:720}]}];
  const inputs=[{bundle:1,units:1},{bundle:3,units:1}],products=[{item:dye,count:3,prior:0}];
  const receipts=[drop(1),e(1,'BASIN',0,move(1,0,1,0,host)),drop(2),e(2,'BASIN',0,move(3,0,1,0,host)),
    e(1,'MIX',0,{...move(1,5,1,0,host),inputs,products})];
  return {samples,receipts};
}
test('多原料共同加工后分流，豁免只跟原料走，设备不算玩家收入',()=>{
  const f=twoInputs();
  f.receipts.push(e(1,'PULL',1,{branch:5,...measure(host,3,2)}),e(1,'COLLECT',2,{branch:5,actor:1,...measure(host,2)}));
  const {result:z,earned}=replay(f,host);
  assert.equal(z.ground.pull,1);assert.equal(z.ground.device36,273);
  assert.deepEqual([z.known36,z.protected36,z.eligible36,z.outstanding],[547,67,480,0]);
  assert.equal(earned({through:7,actor:1,window:2}),480);
  assert.deepEqual(Object.values(z.attribution).map(x=>[x.personal,x.player36,x.device36]),[[true,67,33],[false,480,240]]);
  const proof=require('./route.cjs').trace(f,host,0,'BASIN,MIX,COLLECT');
  assert.equal(proof.deliveries[0].byOrigin['2/0'].value36,480);
  assert.deepEqual(proof.sources,['apotheosis:book',gift]);
  f.receipts[3].action='MILL';assert.throws(()=>replay(f,host));
  f.receipts[3].action='BELT';f.receipts[4].motion.into=6;
  f.receipts[5].branch=6;f.receipts[6].branch=6;f.receipts[4].inputs[1].bundle=5;
  f.receipts.splice(4,0,e(2,'FEED',0,move(3,5,1,0,host)));
  assert.equal(require('./route.cjs').trace(f,host,0,'BASIN,MIX,COLLECT').amount,0);
});
test('侧出料实收按每次差额结算，暂停后只收余量，无设备增量不能入账',()=>{
  const f=twoInputs();assert.equal(replay(f,host).result.ground.device36,0);
  f.receipts.push(e(1,'SPOUT',2,{branch:5,...measure(host,3,1)}),
    e(1,'RESUME_BASIN',0,{branch:5,...move(5,7,1,0,host)}),
    e(1,'SPOUT',1,{branch:5,...measure(host,1)}));
  const z=replay(f,host).result;
  assert.deepEqual([z.ground.device36,z.ground.spout,z.known36,z.outstanding],[820,3,0,0]);
  assert.equal(require('./route.cjs').trace(f,host,0,'BASIN,MIX,RESUME_BASIN,SPOUT').value36,274);
  f.receipts[5].intake.increase=0;assert.throws(()=>replay(f,host));
  f.receipts[5].intake.increase=2;f.receipts[5].action='PULL';assert.throws(()=>replay(f,host));
});
test('旧成品只把余值带入原槽，再加工和多次抽取不改变总额',()=>{
  const f=twoInputs();f.samples[0].items[0].count=2;
  f.receipts[1].motion.count=2;f.receipts[4].motion.base=1;
  f.receipts.push(e(1,'PULL',1,{branch:5,...measure(host,3,2)}),
    e(1,'MIX',0,{...move(1,7,1,0,host),inputs:[{bundle:1,units:1}],
      products:[{item:dye,count:1,prior:5},{item:'minecraft:stick',count:1,prior:0}]}),
    e(1,'COLLECT',1,{actor:1,branch:4103,...measure(host,1)}),
    e(1,'GRIND',0,{branch:7,...move(7,9,1,2,host),products:[{item:'minecraft:stone',count:2}]}),
    e(1,'COLLECT',2,{actor:2,branch:9,...measure(host,2)}),e(1,'COLLECT',2,{actor:2,branch:7,...measure(host,2)}));
  const {result:z,earned}=replay(f,host);
  assert.equal(earned({through:11,actor:1,window:2}),0);
  assert.equal(z.ground.combined,1);assert.equal(z.ground.device36+z.known36,920);
  assert.deepEqual(Object.values(z.attribution).map(x=>x.player36+x.device36),[200,720]);
  assert.equal(z.eligible36,480);assert.equal(z.outstanding,0);
  f.receipts[6].products[0].item='minecraft:air';assert.throws(()=>replay(f,host));
});
test('掺入重复、跨维度、缺价或失效来源的整锅记录不可采信',()=>{
  for(const mutate of [
    f=>f.receipts[4].inputs[1].bundle=1,f=>f.receipts[4].inputs[1].units=2,
    f=>f.receipts[4].products[0].prior=3,f=>f.receipts[4].products[0].count=65,
    f=>f.receipts[4].inputs[0].unverified=true,f=>f.samples[1].items[0].unit36=0,
    f=>f.receipts[3].motion.host=nether,f=>f.receipts[3].action='TRAVEL',
    f=>f.receipts[4].action='STACK_GRIND']){
    const f=twoInputs();mutate(f);assert.throws(()=>replay(f,host));
  }
});
test('研磨成品续槽不能套用搅拌盆的凭据，传送带不能直接算作漏斗抽取',()=>{
  const f=input();f.samples.pop();
  f.receipts=[drop(1),e(1,'MILL',0,move(1,0,2,0,host)),
    e(1,'GRIND',0,{...move(1,3,1,1,host),products:[{item:dye,count:2}]}),
    e(1,'STACK_GRIND',0,{...move(1,4,1,0,host),inputs:[{bundle:1,units:1}],products:[{item:dye,count:1,prior:3}]}),
    e(1,'COLLECT',3,{actor:1,branch:4,...measure(host,3)})];
  assert.equal(replay(f,host).result.known36,1440);
  f.receipts[3].action='MIX';assert.throws(()=>replay(f,host));
  f.receipts=[drop(1),e(1,'BELT',0,move(1,0,2,0,host)),e(1,'PULL',1,measure(host,2,1))];
  assert.throws(()=>replay(f,host));
});
test('搅拌盆侧出到下盆只转在途，二次加工保留原来的豁免和未消耗余料',()=>{
  const f=twoInputs();f.samples.push(structuredClone(f.samples[1]));f.receipts[4].products[0].count=2;
  f.receipts.push(e(1,'FEED',0,{branch:5,...move(5,6,2,0,host)}),drop(3),e(3,'BASIN',0,move(7,0,1,0,host)),
    e(1,'MIX',0,{branch:5,...move(6,9,1,1,host),inputs:[{bundle:6,units:1},{bundle:7,units:1}],
      products:[{item:'minecraft:cyan_dye',count:2,prior:0}]}));
  const partial=replay(f,host).result;
  assert.deepEqual([partial.outstanding,partial.ground.device36,partial.known36],[3,0,0]);
  f.receipts.push(e(1,'COLLECT',2,{branch:9,actor:1,...measure(host,2)}),
    e(1,'COLLECT',1,{branch:5,actor:2,...measure(host,1)}));
  const {earned,result:z}=replay(f,host);
  assert.equal(earned({actor:1,through:11,window:2}),1080);
  assert.equal(earned({actor:2,through:11,window:2}),360);
  assert.deepEqual([z.protected36,z.eligible36,z.outstanding],[100,1440,0]);
});

function slotChain(){
  const f=input();
  f.samples[1].items[0].unit36=900;
  f.receipts=[drop(1),e(1,'BASIN',0,move(1,0,2,0,host)),drop(2),e(2,'JOIN',0,move(3,1,3,2,host)),
    e(2,'DRAW_IE',0,{branch:4,...move(4,5,1,4,host)}),e(2,'HOPPER',1,{branch:5,...measure(host,1)}),
    e(2,'PULL',1,{branch:4,...measure(host,4,3)}),
    e(2,'DRAW_CREATE',0,{branch:4,...move(4,8,3,0,host)}),
    e(2,'PICKUP',3,{actor:1,branch:4,...measure(host,3)}),
    e(2,'DRAIN',0,{branch:5,ordinary:2,loads:[6,7],...measure(host,4)})];
  return f;
}
test('同料异价入槽合堆，抽取与混装转运只记一次来源价值',()=>{
  const f=slotChain(),r=replay(f).result,g=r.ground;
  assert.deepEqual([g.joined,g.ieDraws,g.createDraws,g.drained,g.ordinaryDrained],[1,1,1,2,2]);
  assert.equal(g.device36,1656);assert.equal(r.known36,2484);assert.equal(r.outstanding,0);
  for(const [k,v] of Object.entries({'1/0':1440,'2/0':2700}))
    assert.equal(r.attribution[k].device36+r.attribution[k].player36,v);
  const {trace}=require('./route.cjs');
  const p=trace(f,host,0,'DRAW_IE,DRAIN');
  assert.equal(p.amount,1);assert.equal(p.value36,828);
  assert.equal(trace(f,host,0,'DRAW_CREATE,DRAIN').amount,0);
  assert.equal(trace(f,host,0,'DRAIN').amount,2);
  assert.equal(trace(f,host,0,'HOPPER,DRAIN').amount,1);
  assert.equal(trace(f,host,0,'PULL,DRAIN').amount,1);
  assert.equal(trace(f,host,0,'DRAW_IE,HOPPER,DRAIN').amount,1);
  assert.equal(trace(f,host,0,'DRAW_IE,PULL,DRAIN').amount,0);
  assert.equal(trace(f,host,6,'HOPPER,DRAIN').amount,0);
  assert.equal(trace(f,host,6,'PULL,DRAIN').amount,1);
  assert.throws(()=>trace(f,host,0,'PULL,PICKUP'));
  assert.equal(trace(f,host,0,'JOIN,DRAW_CREATE,PICKUP').amount,3);
  assert.equal(trace(f,host,5,'DRAW_IE,DRAIN').amount,0);
});
test('拒绝伪造合堆、抽取、普通库存、维度或重复转运',()=>{
  for(const mut of [
    f=>f.samples[0].items[0].item='minecraft:coal',f=>f.samples[0].items[0].unit36=null,
    f=>f.receipts[3].motion.base=1,f=>f.receipts[1].action='BELT',
    f=>f.receipts[4].motion.host=end,f=>f.receipts[7].action='DRAW_IE',
    f=>f.receipts[9].ordinary=1,f=>f.receipts[9].loads=[7,6],f=>f.receipts[9].loads=[6,6],
    f=>f.receipts[9].intake.host=end,f=>f.receipts.push(f.receipts.at(-1)),
    f=>f.receipts[9].branch=4,f=>f.receipts[9].amount=2]){
    const f=slotChain();mut(f);assert.throws(()=>replay(f));
  }
});
test('混装终点保留单次多行实收的分摊，旧漏斗凭据不能被再次转发',()=>{
  const f=input();
  f.receipts.push(e(1,'HOPPER',5,{...measure(nether,5),parts:[line(1,2),line(2,3)]}),
    e(1,'DRAIN',0,{...measure(nether,6),ordinary:1,loads:[5]}));
  const {trace}=require('./route.cjs');assert.equal(trace(f,host,0,'DRAIN').value36,3600);
  const a=slotChain();
  a.receipts.push(e(2,'DELIVER',0,{branch:5,...move(6,0,1,0,host),...measure(host,1)}));
  assert.throws(()=>replay(a));
});

test('研磨机进料合并与搅拌盆互斥',()=>{
  const f=slotChain();f.receipts[1].action='MILL';
  assert.throws(()=>replay(f));
  f.receipts[3].action='MILL_JOIN';
  assert.equal(replay(f).result.ground.joined,1);
  f.receipts[1].action='BASIN';assert.throws(()=>replay(f));
});

test('整槽多终点只给区间，混入普通货时不能按顺序猜来源',()=>{
  for(const targets of [[1,3],[1,1,2],[2,2]]){
    const f=slotChain();f.receipts.at(-1).targets=targets;
    const r=replay(f).result;
    const split=r.ground.splits[0];
    assert.deepEqual(split,{tracked:2,ordinary:2,targets:targets.map(count=>({count,min:Math.max(0,count-2),max:Math.min(2,count)}))});
    assert.equal(r.ground.drained,2);
    assert.equal(r.ground.device36,replay(slotChain()).result.ground.device36);
  }
  for(const bad of [[],[4],[2,1],[1,4],[0,4],[2.5,1.5],['1',3],null]){
    const f=slotChain();f.receipts.at(-1).targets=bad;assert.throws(()=>replay(f));
  }
  const clean=slotChain(),e=clean.receipts.at(-1);
  Object.assign(e,{ordinary:0,targets:[1,1],...measure(host,2)});
  assert(replay(clean).result.ground.splits[0].targets.every(t=>t.min===1&&t.max===1));
});

const relay=(sample,load,into,left=0,branch=0)=>e(sample,'RELAY',0,{
  ...move(load,into,1,left,host),...measure(host,left+1,left),...(branch?{branch}:{})});
test('分两次回带，设备余额逐件释放，不占用原地余量',()=>{
  const f=input();f.receipts=[drop(2),e(2,'HOPPER',2,measure(host,3,1)),relay(2,2,3,1),
    e(2,'EJECT',0,{branch:3,...move(3,0,1,0,host)}),e(2,'PICKUP',1,{...measure(host,1),actor:1})];
  const mid=replay(f).result;
  assert.deepEqual([mid.ground.hopper,mid.ground.device36,mid.ground.openStacks,mid.known36],[1,720,1,720]);
  f.receipts.push(relay(2,2,6),e(2,'EJECT',0,{branch:6,...move(6,0,1,0,host)}),
    e(2,'PICKUP',1,{branch:6,...measure(host,1),actor:2}),e(2,'PICKUP',1,{branch:3,...measure(host,1),actor:1}));
  const r=replay(f).result,g=r.ground;
  assert.deepEqual([g.hopper,g.device36,g.relayed,g.openStacks,r.known36,r.outstanding],[0,0,2,0,2160,2]);
  const {trace}=require('./route.cjs');
  assert.equal(trace(f,host,0,'HOPPER,RELAY,EJECT,PICKUP').amount,2);
  assert.equal(trace(f,host,2,'HOPPER,RELAY,EJECT,PICKUP').amount,0);
  assert.equal(trace(f,host,2,'RELAY,EJECT,PICKUP').amount,2);
  assert.equal(trace(f,host,0,'PULL,RELAY,EJECT,PICKUP').amount,0);
  f.receipts.push(relay(2,2,10));assert.throws(()=>replay(f));
});
test('混料取走后一份回带，已领余量不改变该份豁免与舍入',()=>{
  const f=twoInputs();
  f.receipts.push(e(1,'PULL',1,{branch:5,...measure(host,3,2)}),e(1,'COLLECT',2,{branch:5,actor:1,...measure(host,2)}),
    relay(1,6,8,0,5),e(1,'EJECT',0,{branch:8,...move(8,0,1,0,host)}),e(1,'PICKUP',1,{branch:8,actor:2,...measure(host,1)}));
  const {result:r,earned}=replay(f);
  assert.deepEqual([r.known36,r.protected36,r.eligible36,r.ground.device36,r.ground.pull],[820,100,720,0,0]);
  assert.deepEqual(Object.values(r.attribution).map(x=>[x.player36,x.device36]),[[100,0],[720,0]]);
  assert.equal(earned({through:10,actor:2,window:2}),240);
  const proof=require('./route.cjs').trace(f,host,0,'MIX,PULL,RELAY,EJECT,PICKUP');
  assert.equal(proof.value36,273);assert.equal(proof.deliveries[0].to,dye);
});
test('收据不能同时去箱与上带，跨维度、混来源、伪造计数一律拒绝',()=>{
  const f=input();f.receipts=[drop(1),e(1,'HOPPER',2,measure(host,2)),relay(1,2,3,1)];
  for(const edit of [x=>x.motion.base=0,x=>x.intake.before=9,x=>x.motion.host=nether,
    x=>x.sample=2,x=>x.motion.into=4,x=>x.amount=1,x=>x.actor=1]){
    const bad=structuredClone(f);edit(bad.receipts[2]);assert.throws(()=>replay(bad));
  }
  f.receipts.push(e(1,'DRAIN',0,{ordinary:0,loads:[2],...measure(host,2)}));
  assert.throws(()=>replay(f));
  const z=input();z.receipts.pop();z.receipts.push(e(1,'HOPPER',5,{...measure(host,5),parts:[line(1,2),line(2,3)]}),relay(1,4,5,4));
  assert.throws(()=>replay(z));
});
test('水桶凭证只接受一份小麦粉和面团，未知液体和副产物不能借用',()=>{
  const f=input();f.samples.length=1;Object.assign(f.samples[0].items[0],{item:'create:wheat_flour',count:1});
  f.receipts=[drop(1),e(1,'BASIN',0,move(1,0,1,0,host)),e(1,'MIX',0,{...move(1,3,1,0,host),
    inputs:[{bundle:1,units:1}],products:[{item:'create:dough',count:1,prior:0}],
    water:{recipe:'create:mixing/dough_by_mixing',fluid:'minecraft:water',before:1000,left:0,returned:'minecraft:bucket'}})];
  const g=replay(f).result.ground;
  assert.deepEqual([g.waterMb,g.returnedBuckets],[1000,1]);
  for(const edit of [x=>x.water.before=999,x=>x.water.left=1,x=>x.water.fluid='minecraft:lava',
    x=>delete x.water.returned,x=>x.water.value36=36,x=>x.products[0].count=2,
    x=>x.products.push({item:'minecraft:bucket',count:1,prior:0}),x=>x.products[0].item='minecraft:bread']){
    const bad=structuredClone(f);edit(bad.receipts[2]);assert.throws(()=>replay(bad));
  }
  f.samples[0].items[0].item='minecraft:wheat';assert.throws(()=>replay(f));
});

test('漏斗重新关联的是原收据，混装不能改为单笔、回带或重复领取',()=>{
  const f=slotChain(),last=f.receipts.pop();
  const stock=e(2,'RESLOT',0,{branch:5,loads:[6,7],ordinary:2,host,through:9,left:4});
  f.receipts.push(stock,last);
  const g=replay(f).result.ground;
  assert.equal(g.restoredSlots,1);assert.equal(g.device36,replay(slotChain()).result.ground.device36);
  const {trace}=require('./route.cjs');
  assert.equal(trace(f,host,0,'PULL,RESLOT,DRAIN').amount,1);
  assert.equal(trace(f,host,0,'HOPPER,RESLOT,DRAIN').amount,1);
  assert.equal(trace(f,host,10,'RESLOT,DRAIN').amount,0);
  for(const change of [x=>x.left--,x=>x.through=6,x=>x.through=10,x=>x.host=end,x=>x.loads=[6,6]]){
    const bad=structuredClone(f);change(bad.receipts.at(-2));assert.throws(()=>replay(bad));
  }
  for(const bad of [stock,relay(2,6,11,0,5),e(2,'DRAIN',0,{branch:5,ordinary:0,loads:[6],...measure(host,1)})]){
    f.receipts[10]=bad;assert.throws(()=>replay(f));
  }
});
test('部分上带后恢复漏斗，区块回载不增加收益且保留原机器类型',()=>{
  const f=input();
  f.receipts=[drop(1),e(1,'HOPPER',2,measure(host,2)),relay(1,2,3,1),
    e(1,'RESLOT',0,{host,loads:[2],ordinary:0,through:3,left:1}),relay(1,2,5),
    e(1,'RELOAD',0,{branch:5,...move(5,6,1,0,host)}),
    e(1,'EJECT',0,{branch:5,...move(6,0,1,0,host)}),e(1,'PICKUP',1,{actor:1,branch:5,...measure(host,1)})];
  const z=replay(f).result;
  assert.deepEqual([z.ground.reloaded,z.ground.device36,z.ground.inTransit,z.known36],[1,0,1,720]);
  assert.equal(require('./route.cjs').trace(f,host,0,'HOPPER,RESLOT,RELAY,RELOAD,EJECT,PICKUP').amount,1);
  f.receipts[3].through=2;assert.throws(()=>replay(f));
  f.receipts=[drop(1),e(1,'MILL',0,move(1,0,2,0,host)),e(1,'RELOAD',0,move(1,3,2,0,host)),
    e(1,'PULL',1,measure(host,2,1))];
  assert.equal(replay(f).result.ground.pull,1);
  f.receipts[1].action='BELT';assert.throws(()=>replay(f));
});
test('待入带缺件冻结整份在途物，不得重复隔离或继续支付',()=>{
  const f=input();const lost=e(1,'QUEUE_GAP',0,move(1,0,2,0,host));
  f.receipts=[drop(1),e(1,'BELT',0,move(1,0,2,0,host)),lost];
  const z=replay(f).result;
  assert.deepEqual([z.ground.queueGaps,z.ground.quarantined,z.ground.inTransit,z.known36],[1,2,0,0]);
  for(const after of [lost,e(1,'EJECT',0,move(1,0,2,0,host)),e(1,'COLLECT',2,{actor:1,...measure(host,2)})])
    assert.throws(()=>replay({...f,receipts:[...f.receipts,after]}));
  lost.motion.count=1;assert.throws(()=>replay(f));
});

function fired(){
  const f=input();
  f.samples[0].items[0]={item:'minecraft:clay',count:1,unit36:37};
  const {ingredients,results}=require('./lava-pack/data/expedition_test/recipes/b4/trace_stone.json');
  assert.equal(ingredients[0].item,'minecraft:clay');
  const flow=(action,branch,n)=>e(1,action,0,{branch,...move(branch,0,n,0,host)});
  function press(index,prior){
    return e(1,'MIX',0,{branch:3,...move(3,index,2,prior?0:2,host),
      inputs:[{bundle:3,units:2},{bundle:4099,units:1}],products:[{item:'minecraft:andesite',count:1,prior}],
      lava:{recipe:'create:compacting/andesite_from_flint',before:prior?900:1000,left:prior?800:900,
        previous:prior,cost36000:3600,...(prior?{}:{returned:'minecraft:bucket'})}});
  }
  f.receipts=[drop(1),e(1,'SAW',0,move(1,0,1,0,host)),e(1,'YIELD',0,{...move(1,3,1,0,host),products:structuredClone(results)}),
    flow('EJECT',3,4),flow('BASIN',3,4),flow('EJECT',4099,2),flow('BASIN',4099,2),press(8,0),press(9,8)];
  return f;
}
test('桶返还只记一次，三种石材的实际消耗与原件核价相符',()=>{
  const {routes,bucket}=require('./fluids.json');
  const rows=routes.filter(r=>r.id.endsWith('_from_flint'));
  assert.equal(rows.length,3);
  for(const row of rows){
    const f=fired(),inputs=row.inputs.filter(x=>x.item);
    const dose=row.inputs.find(x=>x.fluid);
    assert.equal(dose.value36,bucket.net36[dose.fluid]*dose.mb/bucket.sizeMb);
    f.receipts[2].products[1].item=inputs[2].item;
    for(const p of f.receipts.slice(-2)){
      p.lava.recipe=row.id;p.products[0].item=row.outputs[0].item;
      assert.equal(p.lava.cost36000,dose.value36*1000);
    }
    f.receipts.push(e(1,'COLLECT',2,{branch:9,actor:1,...measure(host,2)}));
    const r=replay(f).result;
    assert.deepEqual(r.ground.fluid,{lavaMb:200,buckets:1,spent36000:7200,device36000:0,player36000:7200,pending36000:0,review36000:0});
    assert.equal(r.known36,37);
    const rows=r.ground.productShares.slice(-2);
    assert.deepEqual(rows.map(x=>x.count),[1,1]);
    assert.equal(rows.reduce((n,p)=>n+p.net36000,0),29800);
  }
});
test('加工再拆为主副产物，玩家、漏斗和待查分账不舍入增值',()=>{
  const f=fired();
  f.receipts.push(e(1,'EJECT',0,{branch:9,...move(9,0,2,0,host)}),
    e(1,'SAW',0,{branch:9,...move(9,0,2,0,host)}),
    e(1,'YIELD',0,{branch:9,...move(9,12,2,0,host),products:[{item:'minecraft:stone',count:5},{item:'minecraft:gravel',count:2}]}));
  const g=replay(f).result.ground;
  assert.equal(g.fluid.pending36000,7200);
  assert.deepEqual(g.productShares.slice(-2).map(x=>[x.expense36000,x.source36]),[[5142,26],[2058,11]]);
  f.receipts.push(e(1,'EJECT',0,{branch:12,...move(12,0,5,0,host)}),
    e(1,'PICKUP',5,{actor:1,branch:12,...measure(host,5)}),
    e(1,'PULL',1,{branch:4108,...measure(host,2,1)}),e(1,'REVIEW',0,{branch:4108}));
  const result=replay(f).result;
  assert.deepEqual(result.ground.fluid,{lavaMb:200,buckets:1,spent36000:7200,player36000:5142,device36000:1029,pending36000:0,review36000:1029});
});
test('分走一份后入带丢失，成本隔离，剩余成品落袋',()=>{
  const f=fired();
  f.receipts.push(e(1,'PULL',1,{branch:9,...measure(host,2,1)}),relay(1,10,11,0,9),
    e(1,'QUEUE_GAP',0,{branch:11,...move(11,0,1,0,host)}),e(1,'COLLECT',1,{actor:1,branch:9,...measure(host,1)}));
  const r=replay(f).result;
  assert.deepEqual([r.ground.fluid.review36000,r.ground.fluid.player36000,r.ground.fluid.device36000],[3600,3600,0]);
});
test('拒绝冒用岩浆余量、伪造空桶和错误配方',()=>{
  for(const change of [x=>x.lava.previous=1,x=>x.lava.before=800,x=>x.lava.returned='minecraft:bucket',
    x=>x.lava.left=0,x=>x.lava.cost36000++,x=>x.lava.recipe='create:compacting/granite_from_flint',
    x=>x.products[0].count++,x=>x.products[0].item='minecraft:diorite',x=>x.water=null]){
    const f=fired();change(f.receipts.at(-1));assert.throws(()=>replay(f));
  }
});

test('多次恢复部分分送只结算一次，不能减少旧箱收货或改走传送带',()=>{
  const f=input();f.samples[0].items[0].count=5;
  const resumed=(through,left,delivered)=>e(1,'RESLOT',0,{host,loads:[2],ordinary:0,through,left,delivered});
  const done=targets=>e(1,'DRAIN',0,{loads:[2],ordinary:0,...measure(host,5),...(targets?{targets}:{})});
  f.receipts=[drop(1),e(1,'HOPPER',5,measure(host,5)),resumed(2,3,[2])];
  for(const bad of [resumed(3,4,[1]),resumed(3,3,[]),resumed(3,2,[3,0]),resumed(3,1,[2]),relay(1,2,4,4)])
    assert.throws(()=>replay({...f,receipts:[...f.receipts,bad]}));
  f.receipts.push(resumed(3,1,[2,2]));
  for(const bad of [done(),done([1,4]),done([4,1])])assert.throws(()=>replay({...f,receipts:[...f.receipts,bad]}));
  f.receipts.push(done([3,2]));
  const g=replay(f).result.ground;
  assert.deepEqual([g.partialSlots,g.drained,g.device36],[2,5,3600]);
  assert.throws(()=>replay({...f,receipts:[...f.receipts,done([3,2])]}));
});

const dual='expedition_test:b4/trace_blend';
function bill(doses){return {recipe:dual,doses}}
function dose(name,before,previous,pipedIn,handBefore,restored=false){
  const lava=name==='lava',used=lava?100:250;
  const handUsed=Math.floor(handBefore*used/before);
  return {fluid:'minecraft:'+name,before,previous,pipedIn,handBefore,handUsed,pipeUsed:used-handUsed,
    left:before-used,cost36000:lava?3600:0,...(!previous&&handBefore===1000?{returned:'minecraft:bucket'}:{}),
    ...(restored?{restored:true}:{})};
}
function dualRun(){
  const f=fired(),[a,b]=f.receipts.slice(-2);
  delete a.lava;delete b.lava;
  a.supply=bill([dose('lava',1000,0,0,1000),dose('water',600,0,600,0)]);
  b.supply=bill([dose('water',350,8,0,0,true),dose('lava',1000,8,100,900,true)]);
  f.receipts.push(e(1,'COLLECT',2,{branch:9,actor:1,...measure(host,2)}));
  return f;
}
test('双液复用同一上笔编号，独立核销水与岩浆，泵送不返空桶',()=>{
  const fixture=require('./pump-pack/data/expedition_test/recipes/b4/trace_blend.json');
  assert.equal(fixture.type,'create:mixing');
  assert.deepEqual(fixture.ingredients.filter(x=>x.fluid).map(x=>[x.fluid,x.amount]),
    [['minecraft:lava',100],['minecraft:water',250]]);
  const r=replay(dualRun()).result,g=r.ground;
  assert.deepEqual([g.supply.dual,g.supply.pipeIn,g.supply.pipeUsed,g.supply.handUsed,g.supply.restored],[2,700,510,190,2]);
  assert.deepEqual([g.fluid.player36000,g.fluid.buckets,g.waterMb,g.returnedBuckets,r.known36],[7200,1,500,0,37]);
});
test('双液不接受漏项、重复、未证实补液或归属错误',()=>{
  for(const change of [
    q=>q.splice(0,1),q=>q[0]=q[1],q=>q[1].handBefore--,q=>q[1].pipeUsed--,q=>q[0].restored=false,
    q=>q[0].previous=3,q=>q[1].previous=6,q=>q[1].pipedIn--,q=>q[0].fluid='minecraft:milk',q=>q[1].left--,
    q=>q[1].returned='minecraft:bucket',q=>q[0].cost36000=3600
  ]){
    const f=dualRun();change(f.receipts[8].supply.doses);assert.throws(()=>replay(f));
  }
});
test('独立水桶和管道供水可分别识别，不能推断自动供水返桶',()=>{
  const f=dualRun();const a=f.receipts[7],b=f.receipts[8];
  a.supply.doses[1]=dose('water',1000,0,0,1000);
  b.supply.doses[0]=dose('water',750,8,0,750,true);
  const g=replay(f).result.ground;assert.equal(g.returnedBuckets,1);assert.equal(g.supply.handUsed,690);
  a.supply.doses[1].returned='minecraft:air';assert.throws(()=>replay(f));
});
test('管道纯岩浆从半罐开始，旧版手倒凭证不能消费新管道余量',()=>{
  const f=fired(),[a,b]=f.receipts.slice(-2);
  a.supply={recipe:a.lava.recipe,doses:[dose('lava',1000,0,1000,0)]};delete a.lava;
  assert.throws(()=>replay(f));
  a.supply.doses[0]=dose('lava',540,0,540,0);
  b.supply={recipe:b.lava.recipe,doses:[dose('lava',461,8,21,0)]};delete b.lava;
  const g=replay(f).result.ground;
  assert.deepEqual([g.supply.pipeUsed,g.supply.pipeIn,g.fluid.buckets,g.fluid.pending36000],[200,561,0,7200]);
});

function alternating(){
  const f=dualRun(),a=f.receipts[7].supply.doses,b=f.receipts[8].supply.doses;
  Object.assign(a[1],{ieBefore:600,ieIn:600,ieUsed:250});
  Object.assign(b[0],{ieBefore:350,ieIn:0,ieUsed:250});
  Object.assign(b[1],{ieBefore:40,ieIn:40,ieUsed:4});
  return f;
}
test('IE 是管道份额的子集，不重复计料或凭空返桶',()=>{
  const r=replay(alternating()).result,g=r.ground;
  assert.deepEqual([g.supply.ieIn,g.supply.ieUsed,g.supply.pipeUsed,g.supply.handUsed],[640,504,510,190]);
  assert.equal(g.fluid.player36000,7200);assert.equal(g.fluid.buckets,1);
  assert.equal(r.known36,replay(dualRun()).result.known36);
});
test('沉浸工程余量不能改写来源、倒扣或凭空接入',()=>{
  for(const change of [
    a=>a[0].ieBefore--,a=>a[0].ieUsed--,a=>a[1].ieUsed++,a=>a[1].ieIn++,
    a=>a[1].ieIn=-1,a=>a[1].ieBefore=101,a=>delete a[0].ieBefore,a=>a[1].ieIn=0.5
  ]){
    const f=alternating();change(f.receipts[8].supply.doses);assert.throws(()=>replay(f));
  }
});
