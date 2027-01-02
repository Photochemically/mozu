'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const path=require('node:path'),fs=require('node:fs');
const {archive}=require('../l13/audit-lib.cjs');
const java=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const source=java('MidRecipe');
const goods=java('MidGoods');
function recipes(mod,file,hash){
  const jar=archive(path.join(process.env.MOZU_MODS_DIR,file));
  assert.equal(jar.sha256,hash);
  return id=>JSON.parse(jar.read('data/'+mod+'/recipes/'+id+'.json'));
}
const ie=recipes('immersiveengineering','ImmersiveEngineering-1.20.1-10.2.0-183.jar','061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa');
const create=recipes('create','create-1.20.1-6.0.8.jar','6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0');
function field(name){
  if(name.startsWith('"'))return JSON.parse(name);
  const hit=goods.match(new RegExp('\\b'+name+'="([^"]*)"'));
  assert.ok(hit,name);
  return hit[1];
}
function check(name,load){
  const [,key,values]=source.match(new RegExp('\\b'+name+'\\("([^"]+)",([^)]*)\\)'));
  const [,output,...cells]=values.split(',').map(v=>v.trim());
  const raw=load(key.split(':')[1]);
  const seq=raw.pattern?[...raw.pattern.join('')].map(k=>raw.key[k]):raw.ingredients;
  assert.equal(raw.type,raw.pattern?'minecraft:crafting_shaped':'create:item_application');
  assert.deepEqual(seq,cells.map(field).map(k=>k.startsWith('#')?{tag:k.slice(1)}:{item:k}));
  const expected={item:field(output)};
  if(name==='PRINT_KIT')expected.nbt={blueprint:'components'};
  assert.deepEqual(raw.pattern?[raw.result]:raw.results,[expected]);
}
test('first pieces match the five original recipes cell by cell, including blueprint type',()=>{
  for(const key of ['CLOTH','PRINT_KIT'])check(key,ie);
  for(const key of ['LOG','WOOD','TUBE'])check(key,create);
  const batch=java('WorkshopBatch');
  assert.match(batch,/tag\.size\(\)==1[\s\S]*"components".equals\(tag.getString\("blueprint"\)\)/);
  assert.match(batch,/MidProbe.valid[\s\S]*cell.test\(s\)/);
});
test('the menu edits an explicit draft without submitting it or cancelling an existing delivery',()=>{
  assert.match(java('WorkshopFlow'),/BatchDesk\.available\(list\)[^\n]*depot batch edit /);
  assert.match(java('BatchDesk'),/edit && TransitDesk\.pending\(p\)[\s\S]*if\(!edit\)DepotTransfer\.cancel\(p\)/);
  assert.match(java('StationSurvey'),/workshop\(\)[\s\S]*MidPlan.Way.TRIP:MidPlan.Way.INDUSTRY/);
  for(const name of ['WorkshopBatch','WorkshopFlow','StationSupply','StationTrip','BatchPlan']){
    assert.doesNotMatch(java(name),/\.(setItem|insertItem|extractItem|openMenu|grow|shrink|award|setBlock|arm|addItem|removeItem|sendPacket)\(|TickEvent|RUN_COMMAND/);
  }
});
test('same-order recheck starts again from live goods and never credits projected crafts as receipts',()=>{
  const survey=java('StationSurvey'),trip=java('StationTrip');
  assert.match(survey,/WorkshopBatch.read\(p,tasks\)[\s\S]*StationSupply.read\(p,journey,bag,match\)[\s\S]*first\.apply\(plan,task.purpose\(\),personal\)/);
  assert.match(survey,/list\.run\(shelf\.loose\(\),dedicated,compute\)[\s\S]*\.run\(shelf\.loose\(\),Map.of\(\),compute\)/);
  assert.equal(trip.match(/row\.picked=/g).length,1);
  assert.match(trip,/row\.picked=[\s\S]*match\.prepared\(\)[\s\S]*else if\(supply!=null\)[\s\S]*forGap\(/);
});
