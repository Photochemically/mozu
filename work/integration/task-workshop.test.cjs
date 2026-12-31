'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');
const fs=require('node:fs');
const {execFileSync}=require('node:child_process');
const {createHash}=require('node:crypto');
const java=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const live=release(71),prior=release(70);
const create=path.join(process.env.MOZU_MODS_DIR,'create-1.20.1-6.0.8.jar');
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
const forge=path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar');
const vanilla=archive(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'));
assert.equal(vanilla.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
assert.equal(archive(create).sha256,'6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0');
const patch=archive(forge);
assert.equal(patch.sha256,'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');

test('0.71 adds one optional task policy and three instructions, preserving assets and throughput',()=>{
  const entry=live.files.get('kubejs/data/expedition/expedition_exchange/tasks.json');
  assert.deepEqual(entry.modules,['task_lists']);
  assert.deepEqual(JSON.parse(entry.content),{schema:1,tasks:[{minutes:10}]});
  assert.equal(live.files.size,prior.files.size+1);
  assert.equal(live.jeiInfo.size,prior.jeiInfo.size+3);
  for(const key of ['recipes','materials','items','book'])assert.deepEqual(live[key],prior[key]);
  const pages=live.modules.find(m=>m.id==='task_lists').jeiInfo;
  for(const [item,lines] of Object.entries(pages)){
    assert(vanilla.names.includes('assets/minecraft/models/item/'+item.split(':')[1]+'.json'));
    assert.deepEqual(live.jeiInfo.get(item),{module:'task_lists',lines});
  }
  assert.match(JSON.stringify(pages),/depot plan build study/);
});
test('independent module switch, both prerequisites, JEI switch and historical bytes',()=>{
  const off=release(71,{task_lists:false});
  assert.deepEqual(off.modules,prior.modules);
  assert.deepEqual(off.files,prior.files);
  for(const opt of ['base_depot','station_demand','jei_information']){
    const pack=release(71,{[opt]:false});
    for(const entry of pack.jeiInfo.values())assert.notEqual(entry.module,'task_lists');
    if(opt!=='jei_information')assert(!pack.modules.find(m=>m.id==='task_lists').tooltips);
  }
  const old=require('./build.cjs').assemble({version:'0.70.0',guideVersion:'0.29.0',
    modules:Object.fromEntries(prior.modules.map(m=>[m.id,true]))});
  const files=require('../../outputs/联动试用版-v0.70.0/文件清单.json').files;
  assert.equal(old.files.size,files.length);
  for(const f of files)assert.equal(createHash('sha256').update(old.files.get(f.path).content).digest('hex'),f.sha256,f.path);
});
test('native bookcase, chiseled shelf, bench and glass recipes match the requested grids including yield',()=>{
  const pieces=[...java('DepotTask').matchAll(/new RoomPlan\.Piece\("(\w+)",(\d+),(\d+),(.+?)\)/g)];
  assert.equal(pieces.length,4);
  for(const [,id,n,width,items] of pieces){
    const loc='data/minecraft/recipes/'+id+'.json';
    const r=JSON.parse((patch.names.includes(loc)?patch:vanilla).read(loc));
    assert.equal(r.type,'minecraft:crafting_shaped');
    assert.equal(r.result.item,'minecraft:'+id);
    assert.equal(r.result.count??1,+n);
    assert.equal(r.pattern[0].length,+width);
    const match=r.pattern.join('').split('').map(k=>{
      const entry=r.key[k];
      return entry.item??({'minecraft:planks':'minecraft:oak_planks','minecraft:wooden_slabs':'minecraft:oak_slab'})[entry.tag];
    });
    assert.deepEqual(match,JSON.parse('['+items+']').map(x=>'minecraft:'+x));
  }
});
test('pinned Create and Forge use physical nine-slot contents, int slots and distinct order fragments',()=>{
  const code=execFileSync('javap',['-p','-c','-classpath',[create,forge].join(path.delimiter),
    'com.simibubi.create.content.logistics.box.PackageItem','net.minecraftforge.items.ItemStackHandler'],{encoding:'utf8'});
  const [,box,handler]=code.split(/Compiled from /);
  assert.match(box,/getContents\(net.minecraft.world.item.ItemStack\);[^]*?bipush\s+9[^]*?String Items[^]*?deserializeNBT/);
  for(const key of ['OrderId','Index','LinkIndex','Fragment','Address']){
    assert(box.includes('String '+key));
    assert(java('TaskParcels').includes(key));
  }
  for(const key of ['Slot','Size'])assert(new RegExp('String '+key+'[^]*?m_128405_').test(handler));
  assert.match(handler,/String Items/);
  const reader=java('TaskParcels');
  assert.match(reader,/job.address.equals\(address\) && plainManifest[^]*?getContents\(stack.copy\(\)\)/);
  assert.doesNotMatch(reader,/matchAddress|OrderContext|getOrderContext|\.getOrCreateTag\(/);
});
test('target binding and current authorized slots precede task read, no automatic dispatch or world scans',()=>{
  for(const name of ['TaskDesk','TaskStock','TaskParcels','DepotTask','StationSurvey','StationPlan']){
    assert.doesNotMatch(java(name),/\.setItem\(|\.setChanged\(|\.apply\(access\)|\.insertItem\(|\.extractItem\(|\.arm\(|\.getChunk\(|getCapability|TickEvent|\.shrink\(|\.grow\(/);
  }
  const transfer=java('DepotTransfer');
  assert.match(transfer,/target.owns\(menu.getContainer\(\)\)[^]*?SupplyRefill.valid[^]*?instanceof DepotTickets.Inspection[^]*?TaskDesk.show[^]*?return;[^]*?instanceof DepotTickets.Ticket/);
  assert.match(java('SupplyRefill'),/DepotTransfer.forget/);
  assert.match(transfer,/TaskDesk.reset/);
  assert.match(java('TaskParcels'),/cell.mayPickup\(p\)/);
  assert.doesNotMatch(java('TaskDesk'),/ send"|DepotTransfer.arm/);
});
