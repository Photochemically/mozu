'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');
const {archive}=require('../l13/audit-lib.cjs');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const original=require('./modules/field_logistics.json');
const current=release(54), prior=release(53);
const src=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
function mod(prefix){
  const pin=require('../mod-audit/manifest.json').find(m=>m.file.startsWith(prefix));
  const jar=archive(path.join(process.env.MOZU_MODS_DIR,pin.file));
  assert.equal(jar.sha256,pin.sha256.toLowerCase());
  return jar;
}
test('disable restores every 0.53 file, without re-issuing books, items, trades or rewards',()=>{
  assert.deepEqual(release(54,{field_logistics:false}).files,prior.files);
  const {modules,version}=require('../../outputs/联动试用版-v0.53.0/模块清单.json');
  const built=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const files=require('../../outputs/联动试用版-v0.53.0/文件清单.json').files;
  assert.equal(built.files.size,files.length);
  for(const row of files)assert.equal(createHash('sha256').update(built.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  assert.equal(current.files.size,prior.files.size+7);
  assert.deepEqual(current.items,prior.items);
  for(const [id,entry] of prior.files)if(!id.endsWith('.js'))assert.deepEqual(current.files.get(id),entry,id);
  assert.equal(current.book.pages.length,99);
  assert.equal(current.book.pages.filter(p=>p.includes('排产或组队')).length,1);
  assert(current.files.get('kubejs/server_scripts/expedition_guide.js').content.includes('expeditionGuideV0290'));
});
test('switch combinations leave no missing KubeJS item and no broken guide link',()=>{
  const keys=['field_finds','field_rations','field_departure','jei_information','field_guide'];
  for(let mask=0;mask<32;mask++){
    const flags=Object.fromEntries(keys.map((k,i)=>[k,!!(mask&(1<<i))]));
    const built=release(54,flags);
    assert.equal(built.jeiInfo.has('minecraft:sweet_berries'),flags.jei_information);
    assert.equal(!!built.book,flags.field_guide);
    if(built.book)assert.equal(built.book.pages.some(p=>p.includes('排产或组队')),flags.field_departure);
    for(const [id,r] of Object.entries(original.recipes)){
      assert.deepEqual(built.recipes[id],r);
      assert(!JSON.stringify(r).includes('kubejs:'));
    }
  }
});
test('three single-item IE fills preserve the pinned Create spout bills and exact chocolate',()=>{
  const create=mod('create-1.20.1'),ie=mod('ImmersiveEngineering-');
  const sample=JSON.parse(ie.read('data/immersiveengineering/recipes/bottling/mud.json'));
  const expected={mine:'sweet_roll',dive:'chocolate_glazed_berries',ruin:'honeyed_apple'};
  for(const [mode,id] of Object.entries(expected)){
    const b=current.recipes['field_bottle_'+mode];
    const r=JSON.parse(create.read('data/create/recipes/filling/'+id+'.json'));
    assert.deepEqual(Object.keys(b).sort(),Object.keys(sample).sort());
    assert.equal(b.type,sample.type);
    assert.deepEqual(b.input,r.ingredients[0]);
    assert.deepEqual(b.results,r.results);
    assert.equal(r.ingredients[1].amount,250);
    assert.equal(b.fluid.amount,r.ingredients[1].amount);
    if(mode==='dive'){
      const tag=current.files.get('kubejs/data/expedition/tags/fluids/ration_chocolate.json');
      assert.deepEqual(JSON.parse(tag.content),{replace:false,values:[r.ingredients[1].fluid]});
      assert.equal(b.fluid.tag,'expedition:ration_chocolate');
    }else assert.equal(b.fluid.tag,r.ingredients[1].fluidTag);
  }
  assert(!current.recipes.field_bottle_path);
  assert.equal(JSON.parse(create.read('data/create/recipes/compacting/chocolate.json')).ingredients[0].amount,250);
});
test('deployer bills match Forge effective torch recipe and consume the held item',()=>{
  const cache=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
  const version='1.20.1-47.4.10_mapped_official_1.20.1';
  const forge=archive(path.join(cache,'caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge',
    version,'forge-'+version+'.jar'));
  const torch=JSON.parse(forge.read('data/minecraft/recipes/torch.json'));
  const tag=JSON.parse(forge.read('data/forge/tags/items/rods/wooden.json'));
  assert(tag.values.includes('minecraft:stick'));
  const create=mod('create-1.20.1');
  const hand=JSON.parse(create.read('data/create/recipes/deploying/cogwheel.json'));
  for(const fuel of torch.key[torch.pattern[0]]){
    const recipe=current.recipes['field_torch_'+fuel.item.split(':')[1]];
    assert.deepEqual(recipe,{type:hand.type,ingredients:[{item:'minecraft:stick'},fuel],results:[torch.result]});
  }
});
test('real machine lookup with explicit input, output and optional integration guards',()=>{
  const machine=src('FieldMachines');
  for(const marker of ['getBaseIngredient','getCount()!=1','getMatchingFluidStacks','getAmount()!=250',
      'findRecipe(p.level()','DEPLOYING.find','a.shouldKeepHeldItem()','a.getRequiredHeldItem()',
      'a.getProcessedItem()','roll.getChance()==1f','getRollableResults().size()!=1','isLoaded("create")',
      'isLoaded("immersiveengineering")'])assert(machine.includes(marker),marker);
});
test('no polling, remote selectors, shared equipment, persistent data, or inventory writes',()=>{
  for(const file of ['TripCrew','SupplyDesk','SupplyTeams','ProvisionOrder']){
    assert.doesNotMatch(src(file),/getPersistentData|getOrCreateTag|\.shrink\(|\.setItem\(|\.give\(|\.addItem\(|PlayerTickEvent|ServerTickEvent|broadcast|EntityArgument|addFreshEntity|\.drop\(/);
  }
  const group=src('TripCrew');
  for(const marker of ['PlayerLoggedOutEvent','PlayerChangedDimensionEvent','PlayerRespawnEvent','LivingDeathEvent',
      'a.level()==b.level()','distanceToSqr(b)<=range*range','FakePlayer','isSpectator','teams.refresh','literal("confirm")'])
    assert(group.includes(marker),marker);
  assert.equal(src('Exchange').split('TripCrew.reset();').length,3);
  assert(!src('SupplyTeams').includes('ServerPlayer'));
  assert(!src('ProvisionOrder').includes('Breathing'));
  assert(src('SupplyDesk').includes('new DepartureBag(member,dive)'));
});
