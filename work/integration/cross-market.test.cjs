'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {audit,settle,cross,scan,additional,forms,compareRoutes}=require('./cross-market.cjs');
const {offers}=require('./circular.cjs');
const src=require('./economy.cjs').sources(),built=require('./build.cjs').assemble(),stock=offers(src);
const ie='immersiveengineering:',mc='minecraft:';
test('locked materials conserve metal over all 64 routes including alternative plate and nugget IDs',()=>{
  const proof=audit(src,built,stock);
  assert.deepEqual([proof.routes,proof.even,proof.loss],[64,60,4]);
  assert.deepEqual(proof.steel,{arc:{fe:204800,ticks:400,cokeDust:1},blast:{ticks:1200,fuel:true},slag:1});
  assert.equal(proof.example.length,6);
  assert.equal(proof.ceilings.length,10);
  for(const r of proof.ceilings)assert(cross(r.id,r.metal,r.ingots*9,r.ifFullyRecycled).safe);
  const {rows}=compareRoutes(src,built);
  assert.deepEqual(rows.filter(r=>settle([r]).loss).map(r=>r.path),Array(4).fill('cut'));
  for(const row of rows)assert.throws(()=>settle([{...row,n:row.n*3}]),/creates/);
  const ingot=rows.find(r=>r.path==='pack-block');
  assert.throws(()=>settle([{...ingot,inputs:['unknown:item']}]),/Unaccounted/);
});
test('alternative input, energy, side products and output drift fail the source checks',()=>{
  for(const [name,edit] of [
    ['metalpress/rod_iron',r=>r.energy--],
    ['arcfurnace/steel',r=>r.additives=[]],
    ['cutting/compat/immersiveengineering/wire_aluminum',r=>r.results.push({item:mc+'iron_ingot'})],
    ['crafting/wire_electrum',r=>r.result.count=2],
    ['crafting/materials/copper_ingot',r=>r.key.C.tag='forge:nuggets/iron']
  ]){
    const altered={...src,read:k=>{
      const r=structuredClone(src.read(k));
      if(k.endsWith('/recipes/'+name+'.json'))edit(r);
      return r;
    }};
    assert.throws(()=>compareRoutes(altered,built),{name:'AssertionError'});
  }
});
test('crossing into an unguarded smith, steel buyer or rod buyer used to change the return',()=>{
  const {exits,safe}=cross(ie+'hammer','iron',18,1);
  assert.deepEqual(exits.map(x=>[x.channel,x.oldIfOne,x.now]),[['smith',2,1],['rods',4,1],['steel',2,1]]);
  assert(safe);
  assert(!cross('x','iron',19,1).safe); // a one-grain margin is still a leak when repeated
  assert(!cross('x','aluminum',14,1).safe);
  assert(cross('x','aluminum',13,1).safe);
  assert.throws(()=>cross('x','copper',9,1));
});
test('all partitions across three different buybacks retain their shared cost and rounding',()=>{
  let checked=0;
  for(let ingots=1;ingots<=64;ingots++){
    const cost=Math.ceil(ingots/2);
    for(let rods=0;rods<=ingots;rods++)for(let steel=0;steel<=ingots-rods;steel++){
      const remaining=ingots-steel-rods;
      const payout=Math.floor(remaining/2)+Math.floor(2*rods/4)+Math.floor(steel/2);
      assert(payout<=cost);
      checked++;
    }
  }
  assert.equal(checked,47904);
});
function sample(item,returned,changes={}){
  const recipe=ie+'recycling/'+item.split(':')[1];
  return {item,recipe,required:1,trials:[{matches:true,selected:recipe,damage:0,tagged:false,returned,...changes}]};
}
test('new arc inputs do not turn absence, replacement or metadata into proofs',()=>{
  const ids=require('./arc-probe.cjs').targets(built);
  assert.equal(ids.length,82);
  assert.equal(additional.length,18);
  assert(additional.every(id=>ids.includes(id)));
  const inputs=Object.entries(forms).map(([id,m])=>sample(id,[[m==='iron'?mc+'iron_nugget':ie+'nugget_'+m,4]]));
  const x=scan({hits:[...inputs,
    sample(ie+'wire_aluminum',[[ie+'nugget_aluminum',5]]),
    sample(mc+'bucket',[[mc+'iron_ingot',3]]),
    sample(mc+'iron_helmet',[[mc+'iron_ingot',5]]),
    sample(mc+'iron_axe',[[mc+'iron_ingot',3]],{tagged:true}),
    sample(mc+'iron_boots',[],{selected:'other:recipe'}),
    sample(mc+'iron_pickaxe',[[mc+'gold_ingot',1]]),
    sample(ie+'sawblade',[[ie+'ingot_steel',2]],{damage:50})]});
  assert.deepEqual(x.missing.sort(),[ie+'drillhead_iron',ie+'drillhead_steel',mc+'iron_chestplate',mc+'iron_leggings']);
  assert.equal(x.rows.filter(r=>r.state==='bounded').length,10);
  assert.deepEqual(x.alerts.map(a=>a.state),['excess','unverified','unverified','unverified']);
  assert.deepEqual(x.rows.filter(r=>r.bound).map(r=>r.bound.price),[2,3]);
  assert.equal(x.rows.at(-1).state,'wear-sample');
  assert.equal(scan({hits:[]}).missing.length,18);
  assert.equal(scan({hits:[sample(mc+'iron_helmet',[])]}).rows[0].state,'no-output');
  assert.equal(scan({hits:[sample(mc+'iron_chestplate',[[mc+'iron_ingot',9]])]}).alerts[0].state,'unexpected-return');
});
