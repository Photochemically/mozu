'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {generate,createRoute,batch}=require('./fluids.cjs');
const data=generate(),pick=s=>data.routes.find(r=>r.id==='create:'+s);
test('流体调查由两份指纹锁定原件重建，未写入正式参数',()=>{
  assert.deepEqual(data,require('./fluids.json'));
  assert.equal(data.runtimeBilling,false);
  assert.equal(data.routes.length,26);assert.equal(data.extract.length,13);
  assert.equal(data.refinery.length,3);
  assert(pick('filling/compat/immersiveengineering/treated_wood_in_spout'));
  assert(!data.routes.some(x=>x.id.includes('alexsmobs')));
});
test('水和岩浆按归还空桶估算，未知固体、标签、容器和随机副产物不按零价',()=>{
  assert.deepEqual(data.bucket.net36,{'minecraft:water':0,'minecraft:lava':36});
  assert.equal(pick('filling/blaze_cake').inputs[1].value36,9);
  assert.equal(pick('mixing/dough_by_mixing').inputs[1].value36,0);
  assert.equal(pick('mixing/tea').total36,null);
  assert.equal(pick('emptying/honey_bottle').total36,null);
  assert.equal(pick('mixing/lava_from_cobble').heat,'superheated');
  const row={ingredients:[{fluid:'water',amount:1000}],results:[{item:'a',chance:0.5}]};
  assert.equal(createRoute('example',row,{},{water:0}).total36,null);
});
test('同名药液按 NBT 区分，保留瓶型与药效',()=>{
  const potions=data.routes.flatMap(r=>r.inputs).filter(i=>i.fluid==='create:potion');
  assert.equal(potions.length,3);assert.equal(new Set(potions.map(i=>i.nbt.Potion)).size,3);
  assert(potions.every(i=>i.value36===null&&i.mb===25&&i.nbt.Bottle==='REGULAR'));
});
test('所有生物柴油路径按整批复算，输入耗量和产出体积严格一致',()=>{
  const recipe=data.refinery.find(x=>x.id.endsWith('/biodiesel')).data;
  assert.equal(data.scenarios.length,40);
  for(const row of data.scenarios){
    const a=data.extract.find(x=>x.id===row.oil),b=data.extract.find(x=>x.id===row.ethanol);
    assert.equal(a.mb*row.oilRuns,row.runs*8);
    assert.equal(b.mb*row.ethanolRuns,row.runs*8);
    assert.equal(row.mb,16*row.runs);
    assert.equal(row.energy,6400*(row.ethanolRuns+row.oilRuns)+80*row.runs);
    assert.deepEqual(row,batch(recipe,a,b));
    if(a.input36==null||b.input36==null)assert.equal(row.perBucket36,null);
    else assert.equal(row.perBucket36,(a.perBucket36+b.perBucket36)/2);
  }
  assert.equal(data.biodiesel.priced,12);
  assert.deepEqual([data.biodiesel.min36,data.biodiesel.max36],[146.25,1080]);
});

test('焦炉煤和橡木板跨模组试算，固液联产总成本不增加',()=>{
  assert.equal(data.ovens.length,3);
  const t=data.treatedWood;
  assert.equal(t.planks,4);
  assert.deepEqual(t.scenarios.map(x=>x.perPlank36),[9,18,27]);
  for(const x of t.scenarios){
    assert.equal(x.held36+x.creosote36,t.source36);
    assert.equal(t.planks*x.perPlank36+x.held36,t.source36+t.planks*t.oak36);
  }
  const route=pick('compacting/andesite_from_flint');
  assert.equal(route.total36,null);
  assert.equal(route.knownInputs36,39.6);
  assert.deepEqual(route.missing,['minecraft:gravel']);
});
