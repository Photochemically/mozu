'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {sources}=require('./economy.cjs');
const {assemble}=require('./build.cjs');
const {evidence,steelLine,sawLine,fluids,concrete,audit}=require('./line-cost.cjs');
const {compare,cycle}=require('./line-snapshot.cjs');
const src=sources(),built=assemble(),d=evidence(src,built);

test('count archive definitions separately from runtime matches and JEI information',()=>{
  assert.deepEqual([d.arcs,d.random,d.mixed],[86,30,15]);
  const built=require('./asset-history.cjs').release(33);
  assert.equal(built.jeiInfo.size,113);
  for(const id of ['graphite_electrode','sawblade','fiberboard'])
    assert(built.jeiInfo.has('immersiveengineering:'+id));
  const original=require('../../outputs/联动试用版-v0.14.0/文件清单.json').files;
  assert.equal(original.length+27,built.files.size);
  for(const f of original)if(f.path.includes('/data/')||f.path.endsWith('.png'))
    assert.equal(require('node:crypto').createHash('sha256').update(built.files.get(f.path).content).digest('hex'),require('./asset-history.cjs').expected(f),f.path);
});

test('catch missing catalysts, changed graph wear, fixed furnace yields and missing multi-input costs',()=>{
  for(const [id,edit] of [['refinery/biodiesel',r=>delete r.catalyst],['metalpress/electrode',r=>delete r.result.nbt],
      ['arcfurnace/steel',r=>delete r.slag],['fermenter/honey',r=>r.result.count=2]]){
    const changed={...src,read:k=>{
      const r=structuredClone(src.read(k));
      if(k.endsWith('/'+id+'.json'))edit(r);
      return r;
    }};
    assert.throws(()=>evidence(changed,built),assert.AssertionError);
  }
  const missing={...built,recipes:structuredClone(built.recipes)};
  missing.recipes.tyrian_arc.additives.pop();
  assert.throws(()=>evidence(src,missing),assert.AssertionError);
});

test('full and pre-worn electrodes, serial and parallel runs have distinct limits',()=>{
  const {single,press,parallel}=audit(src,built).steel;
  assert.deepEqual([single.ticks,single.sets,single.perRodLeft,single.cokeDust,single.fe],[96000,1,0,336,49382400]);
  assert.deepEqual([press.ticks,press.sets,press.cokeDust,press.fe],[96000,2,432,49641600]);
  assert.deepEqual([parallel.ticks,parallel.sets,parallel.perRodLeft,parallel.fe],[8000,1,88000,single.fe]);
  assert.equal(steelLine(d,121,1,true).sets,2);
  assert.equal(steelLine(d,2880,12).sets,1);
  assert.equal(steelLine(d,2881,12).sets,2);
  assert.equal(steelLine(d,0,12).electrodes,0);
  assert.throws(()=>steelLine(d,240,13));
});

test('no refund for unspent lifetime, every route has to feed slag and pay its own power',()=>{
  for(const p of [1,3,8,12])for(const pressed of [false,true]){
    for(let n=1;n<=3000;n++){
      const line=steelLine(d,n,p,pressed);
      assert.equal(line.iron,line.slag);
      assert.equal(line.ticks+line.perRodLeft,line.sets*(pressed?48000:96000));
      assert.equal(line.electrodes*32+n,line.cokeDust);
      assert.equal(line.fe-line.graphite*19200-(pressed?line.electrodes*4800:0),204800*n);
    }
  }
});

test('the last cut does not require buying another blade until the next log',()=>{
  assert.deepEqual(sawLine(d,2000),{cuts:2000,spares:0,steel:0,plateFE:0,remaining:0});
  assert.deepEqual(sawLine(d,2001),{cuts:2001,spares:1,steel:8,plateFE:9600,remaining:9995});
  assert.equal(sawLine(d,1,1).spares,0);
  assert.equal(sawLine(d,2002,1).spares,2);
  assert.throws(()=>sawLine(d,1,10001));
});

test('mixed fluid feed returns bottles but does not spend ethanol twice',()=>{
  const {fiber,split}=audit(src,built);
  assert.deepEqual([fiber.bottles,fiber.boards,fiber.fe,fiber.left.ethanol,fiber.left.aldehyde],[7,8,97360,246,4]);
  assert.deepEqual(split,{bottles:7,biodiesel:640,boards:0,fe:123160,
    left:{oil:56,wood:8,ethanol:14,plant:0,aldehyde:0,resin:944}});
  const remainder=fluids(d,split.left);
  assert.equal(remainder.boards,0);
  assert(remainder.left.resin<1000);
  const next=fluids(d,{...split.left,honey:1});
  assert.equal(next.boards,8);
  assert.equal(next.bottles,1);
  assert.equal(next.left.oil,0);
  assert.equal(next.left.resin,0);
});

test('fluid residues carry exactly across split batches while incomplete lots stay in storage',()=>{
  for(let honey=0;honey<22;honey++)for(let seeds=0;seeds<16;seeds++)for(const oil of [0,7,8,999,1000,2000]){
    const r=fluids(d,{honey,seeds,oil,wood:23,fuelLots:7});
    assert.equal(r.left.plant+r.biodiesel/2,seeds*80);
    assert.equal(r.left.wood+r.boards,23);
    assert.equal(r.left.oil+r.left.resin+r.boards*125,oil);
    assert.equal(r.left.ethanol+r.left.aldehyde+r.biodiesel/2+(oil-r.left.oil)*1.5,honey*250);
    assert.equal(r.bottles,honey);
  }
  assert.throws(()=>fluids(d,{honey:-1}));
  assert.throws(()=>fluids(d,{plant:1.5}));
  assert.throws(()=>fluids(d,{plantOil:24}));
});

test('incomplete concrete feed, shared tank and per-step integer electricity',()=>{
  assert.deepEqual(concrete(d,35,20,17,9000),{amount:8500,nominal:54400,draw:51000,left:[1,3,0,500],fills:2});
  assert.equal(concrete(d,2,1,1,499).amount,0);
  assert.equal(concrete(d,32,16,16,8000).fills,1);
  assert.equal(concrete(d,2,1,1,500).draw,3000);
});

const stack=(Slot,id,Count)=>({Slot,id,Count});
function mixer(){
  return {id:'immersiveengineering:mixer',inventory:{Size:8,Items:[stack(0,'minecraft:sand',2),
    stack(1,'immersiveengineering:slag_gravel',1),stack(2,'minecraft:clay_ball',1)]},
    processor:[{recipe:'immersiveengineering:mixer/concrete',process_processTick:100,process_inputSlots:[0,1,2],
      process_inputTanks:[0]}],tank:{fluids:[{FluidName:'minecraft:water',Amount:400},{FluidName:'immersiveengineering:concrete',Amount:100}]},
    'expedition_exchange:mixer_energy':{energy:12800}};
}
function arc(){
  return {id:'immersiveengineering:arc_furnace',energy:{energy:32000},
    inventory:{Size:26,Items:[stack(0,'minecraft:iron_ingot',1),stack(1,'minecraft:iron_ingot',1),
      stack(12,'immersiveengineering:dust_coke',2),...[23,24,25].map(n=>({...stack(n,'immersiveengineering:graphite_electrode',1),tag:{graphDmg:77}}))]},
    processor:[0,1].map(slot=>({recipe:'immersiveengineering:arcfurnace/steel',seed:String(17+slot),
      process_processTick:77,process_inputSlots:[slot,12,13,14,15],process_inputAmounts:[1,1,0,0,0]}))};
}

test('paused save comparisons cover fluids, charge and queue, fail closed on a missing field',()=>{
  const a=mixer(),b=mixer();
  assert.deepEqual(compare(a,b).changed,[]);
  b.processor[0].process_processTick++;
  b.tank.fluids[0].Amount--;
  b['expedition_exchange:mixer_energy'].energy=0;
  assert.deepEqual(compare(a,b).changed,['energy','fluids','queue']);
  delete b['expedition_exchange:mixer_energy'];
  assert.throws(()=>compare(a,b));
  const bad=mixer();
  bad.tank.fluids[1].Amount=8000;
  assert.throws(()=>compare(a,bad));
});

test('per-slot reservations aggregate across concurrently queued processes without exposing seeds',()=>{
  const a=arc(),b=arc();
  assert.deepEqual(compare(a,b),{machine:'arc',jobs:2,chargeBefore:32000,chargeAfter:32000,changed:[]});
  b.processor[1].seed='123';
  b.inventory.Items[3].tag.graphDmg++;
  assert.deepEqual(compare(a,b).changed,['inventory','queue']);
  b.inventory.Items[2].Count=1;
  assert.throws(()=>compare(a,b),/reserved inputs/);
  assert.throws(()=>compare(a,mixer()));
  const c=arc();
  c.processor[1].process_inputSlots[0]=0;
  assert.throws(()=>compare(a,c),/duplicate/);
});

test('IE mixer re-save materializes an empty amount array without hiding meaningful differences',()=>{
  const a=mixer(),b=mixer(),job=b.processor[0];
  job.process_inputAmounts=[];
  for(const pair of [[a,b],[b,a]]){
    const r=compare(...pair);
    assert.equal(r.emptyMixerAmounts,true);
    assert.deepEqual(r.changed,[]);
  }
  assert(!Object.hasOwn(a.processor[0],'process_inputAmounts'));
  job.process_inputAmounts=[2,1,1];
  assert.deepEqual(compare(a,b).changed,['queue']);
  job.process_inputAmounts=[];
  job.process_inputSlots.reverse();
  assert.deepEqual(compare(a,b).changed,['queue']);
  const other=arc();
  other.processor[0].process_inputAmounts=[];
  assert.throws(()=>compare(arc(),other),/reservations/);
});

test('paired steel must finish both jobs with exactly two slag and all three electrodes charged for active ticks',()=>{
  const a=arc();
  a.id+='_master';a.energy.energy=177;
  a.processor.forEach(job=>job.process_processTick=40);
  const tools=a.inventory.Items.slice(3);
  tools.forEach(t=>t.tag.graphDmg=40);
  const b=structuredClone(a),c=structuredClone(a);
  c.processor=[];
  c.inventory.Items.splice(0,3,stack(16,'immersiveengineering:ingot_steel',2),stack(22,'immersiveengineering:slag',2));
  c.inventory.Items.slice(2).forEach(t=>t.tag.graphDmg=400);
  assert.equal(cycle(a,b,c).completed,true);
  c.inventory.Items[1].Count=1;
  assert.throws(()=>cycle(a,b,c),/steel balance/);
  c.inventory.Items[1].Count=2;
  c.inventory.Items[2].tag.graphDmg=399;
  assert.throws(()=>cycle(a,b,c),/electrode/);
  b.processor[0].process_processTick++;
  assert.throws(()=>cycle(a,b,c),/halted/);
});

test('concrete cycle checks solid consumption, final tank, nonzero power and actual pending work',()=>{
  const a=mixer();
  a.id+='_master';a['expedition_exchange:mixer_energy'].energy=3;
  const b=structuredClone(a),c=structuredClone(a);
  b.processor[0].process_inputAmounts=[];
  c.processor=[];c.inventory.Items=[];c.tank.fluids.shift();c.tank.fluids[0].Amount=500;
  assert.equal(cycle(a,b,c).completed,true);
  assert.throws(()=>cycle(c,c,c));
  c.inventory.Items.push(a.inventory.Items[0]);
  assert.throws(()=>cycle(a,b,c),/concrete balance/);
  c.inventory.Items=[];c.tank.fluids[0].Amount=499;
  assert.throws(()=>cycle(a,b,c),/concrete balance/);
  c.tank.fluids[0].Amount=500;c['expedition_exchange:mixer_energy'].energy=0;
  assert.throws(()=>cycle(a,b,c),/completion/);
});
