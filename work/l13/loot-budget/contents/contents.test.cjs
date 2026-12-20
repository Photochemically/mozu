'use strict';
const test=require('node:test'), assert=require('node:assert/strict'), fs=require('node:fs'), path=require('node:path');
const {build,format}=require('./assess.cjs');
const {unique,identity,collect}=require('./sources.cjs');
const {profile,quote,units,compare,summarize}=require('./model.cjs');
const {processingOutputs}=require('./evidence.cjs');
const {result:r,prices,proof,sources}=build();
const find=id=>sources.entries.find(e=>e.stack.id==='minecraft:'+id);
const piece=name=>r.pieces.find(p=>p.template.endsWith('/'+name));
const catalog=id=>r.catalog.filter(c=>c.id==='minecraft:'+id);
const split=(list,f)=>list.reduce((n,x)=>n+f(x),0);
const priced=(row)=>quote(row,prices,proof);
const potions=id=>sources.entries.filter(r=>r.stack.id==='minecraft:'+id);
const custom=potions('splash_potion').find(x=>x.stack.tag.Potion==='minecraft:weakness');
const read=t=>profile(t,proof.effects);

test('replay the locked archives, graph, effect bytecode and recipes against the entire report',()=>{
  const file=fs.readFileSync(path.join(__dirname,'results.json'),'utf8').replaceAll('\r\n','\n');
  assert.equal(format(r),file);
  assert.deepEqual(JSON.parse(file),JSON.parse(JSON.stringify(r)));
  assert.deepEqual(r.coverage,{totalTemplates:819,candidateTemplates:631,linkedTemplates:624,allPreloaded:34,unlinkedPreloaded:19});
  assert.equal(r.excludedPricedSlots,60);
  assert.deepEqual(r.omitted,[]);
  assert.equal(r.liveDebit36,0);
});
test('44 display IDs cover 130 source slots including hidden carriers and the pub',()=>{
  assert.deepEqual(r.totalBySource.display,{slots:130,units:130,ids:44,withPrior:24,raw36:9045,review36:9297});
  const display=sources.entries.filter(e=>e.source==='display');
  assert.deepEqual(['bathhouse','mechanical_nest','greenwood_pub'].map(f=>display.filter(e=>e.folder===f).length),[46,82,2]);
  assert.equal(display.filter(e=>e.invisible).length,54);
  assert.equal(display.filter(e=>e.carrier==='minecraft:armor_stand').length,13);
  assert.equal(r.totalByAction['review-display'].slots,28);
  assert.equal(r.totalByAction['preserve-display'].slots,102);
});
test('inventory slots and stack quantities are not interchangeable',()=>{
  assert.deepEqual(r.totalBySource.inventory,{slots:65,units:86,ids:9,withPrior:6,raw36:3024,review36:4932});
  assert.equal(r.totalByAction['observe-diamond'].review36,720);
  assert.equal(piece('small_blimp_part_0').inventory36,24*36);
  assert.equal(piece('illager_windmill_part_0').inventory36,10*36);
  assert.equal(catalog('flint_and_steel')[0].damage,1);
  assert.equal(r.totalByAction['observe-mechanism'].units,84);
});
test('only the hopper item mounted on a frame is priced as a finished item',()=>{
  assert.equal(catalog('hopper').length,1);
  assert.equal(catalog('hopper')[0].units,1);
  const h=find('hopper');
  assert.equal(h.source,'display');
  assert(!h.carrier.endsWith(':hopper'));
  assert.equal(priced(h).review36,22*36);
  assert.equal(priced(find('spyglass')).review36,7*36);
  assert.deepEqual(proof.recipes.conditionalUses,{spyglass:'apotheosis:sightshelf',glowstone:'enigmaticlegacy:lamps/big_lamp'});
});
test('duplicate source rejected, same local slot on a different template or entity remains distinct',()=>{
  const ref=find('hopper');
  assert.throws(()=>unique([ref,{...ref}]),/duplicate/);
  unique([ref,{...ref,index:ref.index+1},{...ref,template:'alternate'},{...ref,slot:'chest'}]);
  const d=find('diamond');
  assert.equal(identity(d),identity({...d,linked:['additional_pool']}));
  unique([d,{...d,slot:d.slot+1},{...d,pos:[0,0,0]}]);
});
test('a fixed, locked, mounted, non-singleton or lower-drop-chance carrier must be re-reviewed',()=>{
  const good={id:'minecraft:item_frame',Item:{Count:1,id:'minecraft:bread'}};
  for(const patch of [{Fixed:1},{Invulnerable:1},{DisabledSlots:1},{Marker:1},{Passengers:[{}]},
      {ItemDropChance:0.5},{Item:{...good.Item,Count:2}}]) {
    assert.throws(()=>collect({...good,...patch},1,[1,2,3],[]));
  }
});
test('assembly and destructive recovery are alternatives, not additional stacks',()=>{
  assert.deepEqual(r.recipes.create.cluster,{min:7,mean:7.5,max:8});
  assert.equal(priced(find('amethyst_cluster')).review36,270);
  assert.equal(priced(find('glowstone')).review36,8*36);
  assert.equal(r.recipes.ironNugget36,16);
  assert.equal(priced(find('chainmail_chestplate')).review36,5*36);
  assert.throws(()=>processingOutputs({type:'create:crushing',results:[{count:7,item:'minecraft:a'},
    {item:'minecraft:a',chance:1}]},'a'));
});
test('one bottle can have a base and three custom effects and still gets a single quote',()=>{
  const c=priced(custom);
  assert.equal(c.raw36,36);
  assert.equal(c.review36,144);
  assert.deepEqual(c.effects,[
    {effect:'weakness',level:1,ticks:1800},{effect:'mining_fatigue',level:4,ticks:1200},
    {effect:'nausea',level:6,ticks:1200},{effect:'darkness',level:2,ticks:1200}]);
  assert.equal(piece('bathhouse_middle_3').inventory36,36*36);
  const recolored=structuredClone(custom);
  recolored.stack.tag.CustomPotionColor=0;
  delete recolored.stack.tag.display;
  assert.deepEqual(priced(recolored),c);
});
test('a custom-only bottle keeps its data without fabricating a base potion',()=>{
  const r=potions('splash_potion').find(e=>!e.stack.tag.Potion);
  assert.deepEqual(priced(r).effects,[{effect:'slowness',ticks:300,level:6}]);
  assert.equal(priced(r).review36,72);
  assert.equal(catalog('splash_potion').length,4);
  assert.equal(split(catalog('splash_potion'),c=>c.units),26);
  assert.equal(split(catalog('splash_potion'),c=>c.units*c.review36),79*36);
});
test('healing, regeneration, stock splash effects and non-bottle variants stay distinct',()=>{
  const list=catalog('potion');
  assert.equal(list.length,2);
  assert.deepEqual(list.find(x=>x.units===1).effects,[{effect:'regeneration',level:2,ticks:450}]);
  assert.equal(list.find(x=>x.units===2).review36,108);
  assert.equal(catalog('splash_potion').find(x=>x.variant==='strong_harming').review36,108);
  assert.equal(catalog('tipped_arrow').length,5);
  assert(catalog('tipped_arrow').every(x=>x.review36===36));
  assert.equal(catalog('goat_horn')[0].variant,'yearn_goat_horn');
});
test('unknown, altered or hidden effects never silently inherit a one-point bottle price',()=>{
  for(const patch of [{Id:99},{Amplifier:2},{Duration:60},{HiddenEffect:{}},{forge:'test:alias'}]) {
    const e=structuredClone(custom.stack);
    Object.assign(e.tag.CustomPotionEffects[0],patch);
    assert.throws(()=>read(e));
  }
  const altered=structuredClone(custom.stack);
  delete altered.tag.CustomPotionEffects;
  assert.throws(()=>read(altered),/signature/);
  assert.throws(()=>read({id:'minecraft:potion',tag:{Potion:'minecraft:long_night_vision'}}));
  assert.throws(()=>read({id:'minecraft:bread',tag:{Enchantments:[]}}));
  assert.throws(()=>read({id:'minecraft:turtle_helmet',tag:{Damage:1}}));
});
test('new rate conflicts, unknown IDs, zero prices, and invalid counts fail explicitly',()=>{
  for(const value of [0,-1,NaN,0.15,undefined])assert.throws(()=>units(value));
  assert.throws(()=>quote(find('hopper'),{economic:()=>4},proof),/overlapping/);
  assert.throws(()=>priced({...find('bread'),stack:{id:'minecraft:unknown',Count:1}}),/unpriced/);
  assert.throws(()=>priced({...find('bread'),stack:{id:'minecraft:bread',Count:0}}));
  assert.throws(()=>priced({...find('bread'),stack:{id:'minecraft:bread',Count:2}}));
});
test('every price is reproducible from the original source; reference and sensitivity stay separate',()=>{
  assert.equal(r.pieces.length,38);
  const rows=sources.entries.map(row=>({...row,quote:priced(row)}));
  const totals=summarize(rows);
  assert.deepEqual(totals,{slots:195,units:216,raw36:12069,review36:14229});
  assert.equal(totals.review36-totals.raw36,60*36);
  assert.equal(split(r.catalog,x=>x.review36*x.units),totals.review36);
  assert.equal(split(r.pieces,p=>p.review36),totals.review36);
  for(const p of r.pieces){
    assert.equal(p.review36,p.allDisplay36+p.inventory36);
    assert.equal(p.review36,split(p.slots,s=>s.count*r.catalog[s.code].review36));
    assert(p.reviewDisplay36<=p.allDisplay36);
  }
});
test('tier stress compares each piece once under applicable bands, never stacks mutually exclusive pieces',()=>{
  assert.deepEqual(Object.keys(piece('greenwood_pub_0').excess36),['M']);
  assert.deepEqual(Object.keys(piece('plague_asylum_room_4_pit').excess36),['L']);
  const sample=piece('bathhouse_middle_3');
  assert.equal(sample.reviewDisplay36,17*36);
  assert.equal(sample.allDisplay36,30.5*36);
  assert.deepEqual(sample.excess36.S.includeInventory,[57.5,50,39.5,21.5,0].map(x=>x*36));
  assert.deepEqual(r.pressure.S.reviewOnly,[7,6,0,0,0]);
  assert.deepEqual(r.pressure.S.includeInventory,[14,9,2,1,0]);
  for(const p of r.pieces)for(const c of Object.values(p.excess36)){
    for(let i=0;i<5;i++) {
      assert(c.reviewOnly[i]<=c.allDisplays[i] && c.allDisplays[i]<=c.includeInventory[i]);
      if(i)for(const arr of Object.values(c))assert(arr[i-1]>=arr[i]);
    }
  }
});
test('a component at the cap does not exceed it; an extra unit does not alter the cap',()=>{
  const row={source:'display',stack:{Count:1},quote:{track:'review-display',review36:9*36}};
  assert.equal(compare([row],'S').reviewOnly[0],0);
  row.quote.review36++;
  assert.equal(compare([row],'S').reviewOnly[0],1);
  assert.equal(compare([row],'S').reviewOnly[1],0);
});
