'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');

function locked(file,sha){
  const j=archive(file);
  assert.equal(j.sha256,sha,file);
  return j;
}
const mod=(name,sha)=>locked(path.join(process.env.MOZU_MODS_DIR,name+'.jar'),sha);
const jars={
  create:mod('create-1.20.1-6.0.8','6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0'),
  immersiveengineering:mod('ImmersiveEngineering-1.20.1-10.2.0-183','061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa'),
  silentgear:mod('silent-gear-1.20.1-3.6.7','0f438b1919544e6ba0b4e44ee4496d7dfab878f90c9ab02cca46507217e0dc5a'),
  born_in_chaos_v1:mod('born_in_chaos_[Forge]1.20.1_1.7.5','9f242f4f3330f3d0d985f5f3ce9a92fe09016ff9c6162252f201d17009b28d7d')
};
const read=(mod,recipe)=>JSON.parse(jars[mod].read('data/'+mod+'/recipes/'+recipe+'.json'));
const {audit,counts}=require('./depot-audit.cjs');
const current=release(69),previous=release(68);
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
jars.minecraft=locked(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'),
  '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const forge=locked(path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');

const {bill}=require('./base-audit.cjs');
const mc='minecraft:',ie='immersiveengineering:',cr='create:';
const vanilla=name=>read('minecraft',name);
const selected=Object.entries(current.recipes).filter(([key])=>key.startsWith('depot_'));
const recipe=id=>current.recipes['depot_'+id];
const tags=new Map();
function tag(id){
  if(tags.has(id))return tags.get(id);
  const members=new Set();
  const file='data/'+id.replace(':','/tags/items/')+'.json';
  for(const source of [...Object.values(jars),forge]){
    if(!source.names.includes(file))continue;
    const r=JSON.parse(source.read(file));
    assert(!r.replace,file);
    for(const value of r.values){
      assert.equal(typeof value,'string',file);
      if(value.startsWith('#'))for(const child of tag(value.slice(1)))members.add(child);
      else members.add(value);
    }
  }
  assert(members.size,id);
  tags.set(id,members);
  return members;
}


const fs=require('node:fs');
const source=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/',name+'.java'),'utf8');
function patched(name){
  const file='data/minecraft/recipes/'+name+'.json';
  return forge.names.includes(file)?JSON.parse(forge.read(file)):vanilla(name);
}

test('seventeen logistics bills replace containers and configured devices at full build cost',()=>{
  const {seen}=audit(current,read);
  assert.equal(seen.size,17);
  assert.equal(current.jeiInfo.size-previous.jeiInfo.size,12);
  assert(JSON.stringify(current.jeiInfo.get(mc+'hopper')).includes('/mozu depot check'));
  for(const filter of ['filter','package_filter'])
    assert(jars.create.names.includes('assets/create/models/item/'+filter+'.json'));
  assert.deepEqual(current.items,previous.items);
  assert(tag('forge:chests/wooden').has(mc+'chest'));
  assert(tag('forge:barrels/wooden').has(mc+'barrel'));
  assert.deepEqual(bill(patched('chest')),Array(8).fill('#minecraft:planks'));
  assert.deepEqual(bill(patched('barrel')).sort(),[...Array(6).fill('#minecraft:planks'),
    '#minecraft:wooden_slabs','#minecraft:wooden_slabs'].sort());
  const machine=recipe('hopper');
  assert.deepEqual(bill({...machine,type:mc+'crafting_shaped'}).sort(),
    bill(patched('hopper')).flatMap(v=>v==='#forge:chests/wooden'?bill(patched('chest')):[v]).sort());
  assert.equal(read('immersiveengineering','crafting/reinforced_crate').copy_nbt,4);
  for(const [,r] of selected){
    const item=(r.result||r.results[0]).item;
    const [ns,id]=item.split(':');
    assert(jars[ns].names.includes('assets/'+ns+'/models/item/'+id+'.json'),item);
  }
});

test('six filter lists use real item resources and the current field supply catalogue',()=>{
  const rules=source('DepotRules'),lights=source('DepartureLights');
  const items=[];
  for(const [,args] of rules.matchAll(/add\(goods,\d+,([^)]+)\)/g))
    for(const [,key,id] of args.matchAll(/(?:(IE|SG|CREATE)\+)?"([a-z0-9_]+)"/g))
      if(id!=='_wool')items.push((key?{IE:ie,SG:'silentgear:',CREATE:cr}[key]:mc)+id);
  assert.equal(items.length,51);
  for(const [,colour] of rules.match(/for\(var colour:List\.of\(([^)]+)\)/)[1].matchAll(/"([a-z_]+)"/g))
    items.push(mc+colour+'_wool');
  for(const [,block] of lights.matchAll(/(?:WET|DRY)=Set.of\(([^)]+)\)/g))
    for(const [,id] of block.matchAll(/"([a-z_]+)"/g))items.push(mc+id);
  assert.equal(items.length,78);
  assert.equal(new Set(items).size,78);
  for(const item of items){
    const [ns,id]=item.split(':');
    assert(jars[ns].names.includes('assets/'+ns+'/models/item/'+id+'.json'),item);
  }
  for(const type of ['ration','powder'])for(const dest of ['mine','dive','ruin','path'])
    assert(current.items.has('expedition_'+type+'_'+dest));
});

test('pinned Create filters parse this list and address schema, physical ports and IE crates have distinct storage',()=>{
  const {execFileSync}=require('node:child_process');
  const cp=['create-1.20.1-6.0.8','ImmersiveEngineering-1.20.1-10.2.0-183']
    .map(f=>path.join(process.env.MOZU_MODS_DIR,f+'.jar')).join(path.delimiter);
  const files=['filter.ListFilterItem','filter.FilterItemStack$ListFilterItemStack',
    'filter.FilterItemStack$PackageFilterItemStack','filter.FilterItem','box.PackageItem','packager.PackagerBlockEntity',
    'packagePort.postbox.PostboxBlockEntity','packagePort.PackagePortBlockEntity']
    .map(name=>'com.simibubi.create.content.logistics.'+name);
  files.push('blusunrize.immersiveengineering.common.blocks.wooden.WoodenCrateBlockEntity',
    'com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe$Serializer');
  const code=execFileSync('javap',['-p','-c','-classpath',cp,...files],{encoding:'utf8',maxBuffer:4*1024*1024});
  const units=code.split(/Compiled from /).slice(1);
  assert.equal(units.length,files.length);
  assert.match(units[0],/bipush\s+18/);
  const expected=[['String Items','deserializeNBT'],['String Blacklist','String RespectNBT'],
    ['String Address','PackageItem.matchAddress'],['ItemHandlerHelper.canItemStacksStack'],
    ['String Address','Glob.toRegexPattern','deserializeNBT'],['signBasedAddress','SignBlockEntity','PackageItem.addAddress'],
    ['GlobalPackagePort'],['addressFilter','String Inventory'],['inventoryCap','lootTable','IEInventoryHandler'],['String acceptMirrored']];
  expected.forEach((words,i)=>words.forEach(word=>assert(units[i].includes(word),files[i]+' '+word)));
});

test('no smaller locked recipe can intercept a logistics batch',()=>
  require('./basin-conflicts.cjs').checkBatches(jars,forge,current,selected));

test('reject cheaper or state-bearing devices, added byproducts and bypassed conditions',()=>{
  for(const [id,change] of [
    ['packager',r=>r.ingredients.pop()],['stock_link',r=>r.result.count++],
    ['item_vault',r=>r.ingredients[0]={item:mc+'barrel'}],['hopper',r=>r.pattern.pop()],
    ['reinforced_crate',r=>r.copy_nbt=4],['brass_funnel',r=>r.results.push({item:mc+'iron_ingot'})],
    ['sorter',r=>r.conditions=[]],['conveyor_vertical',r=>r.type=cr+'mixing']
  ]){
    const pack=release(69),key='depot_'+id;
    change(pack.recipes[key]);
    pack.files.get('kubejs/data/expedition/recipes/'+key+'.json').content=Buffer.from(JSON.stringify(pack.recipes[key]));
    assert.throws(()=>audit(pack,read),assert.AssertionError,key);
  }
});

test('independent modules and JEI switches never overwrite historical resources or leave stray entries',()=>{
  const off=Object.fromEntries(Object.keys(counts).map(id=>[id,false]));
  const legacy=release(69,off);
  assert.deepEqual(legacy.files,previous.files);
  assert.deepEqual(legacy.modules,previous.modules);
  const {createHash}=require('node:crypto');
  const old=require('./build.cjs').assemble({version:'0.68.0',guideVersion:'0.29.0',
    modules:Object.fromEntries(previous.modules.map(m=>[m.id,true]))});
  const saved=require('../../outputs/联动试用版-v0.68.0/文件清单.json').files;
  assert.equal(old.files.size,saved.length);
  for(const file of saved)
    assert.equal(createHash('sha256').update(old.files.get(file.path).content).digest('hex'),file.sha256,file.path);
  for(const [id,n] of Object.entries(counts)){
    const single=release(69,{...off,[id]:true});
    assert.equal(audit(single,read).seen.size,n);
    assert.equal(Object.keys(single.recipes).length,Object.keys(previous.recipes).length+n);
    for(const file of single.files.values())for(const owner of file.modules)assert(!counts[owner]||owner===id);
  }
  const noJei=release(69,{jei_information:false});
  assert.equal(noJei.jeiInfo.size,0);
  assert.deepEqual(noJei.recipes,current.recipes);
});
