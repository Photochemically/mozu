'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const {archive}=require('../../audit-lib.cjs');
const {MATERIAL_BLOCKS}=require('../../loot-static-sources-review/audit.cjs');
const main=path.resolve(__dirname,'../../bridge/src/main');
const read=f=>fs.readFileSync(path.resolve(main,'java/dev/expedition/bridge',f+'.java'),'utf8')
    .replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g,'').replace(/\s+/g,'');
const wda=name=>read('content/wda/'+name);
const order=(src,...pieces)=>{
  let start=0;
  for(const piece of pieces) {
    const at=src.indexOf(piece,start);
    assert(at!==-1,piece);
    start=at+piece.length;
  }
};
test('material registry covers exactly the reviewed IDs and uses vanilla full-cube models with non-source drops',()=>{
  const mc=archive(process.env.MOZU_MC_JAR||path.resolve(__dirname,
    '../../gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
  assert.equal(mc.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  const defs=[...read('domain/StructureMaterials').matchAll(/([A-Z_]+)\("([a-z_]+)","([a-z_]+)",\d+\)/g)];
  assert.deepEqual(defs.map(d=>'minecraft:'+d[1].toLowerCase()).sort(),Object.keys(MATERIAL_BLOCKS).sort());
  for(const [,id,fill] of defs) {
    for(const block of [id.toLowerCase(),fill])mc.read('assets/minecraft/blockstates/'+block+'.json');
    assert(!Object.hasOwn(MATERIAL_BLOCKS,'minecraft:'+fill));
    const model=JSON.parse(mc.read('assets/minecraft/models/block/'+fill+'.json'));
    assert.match(model.parent,/^minecraft:block\/(cube_all|cube_column|cube_bottom_top|cube_column_horizontal|cube_mirrored_all)$/);
    const loot=JSON.parse(mc.read('data/minecraft/loot_tables/blocks/'+fill+'.json'));
    for(const source of Object.keys(MATERIAL_BLOCKS))assert(!JSON.stringify(loot).includes('"'+source+'"'));
  }
});
test('material profiles live outside bridge resources and must include exactly the reviewed tiers profile',()=>{
  const root='data/expedition_bridge/expedition_tech/';
  const original=require('../tiers/pilot-pack/'+root+'tiers.json');
  for(const mode of ['survey','settle']) {
    const folder=mode+'-pack/'+root;
    assert.deepEqual(require('./'+folder+'tiers.json'),original);
    assert.deepEqual(require('./'+folder+'material_'+mode+'.json'),{schema:1,mode,max_percent:30});
    assert(!fs.existsSync(path.resolve(main,'resources',root,'material_'+mode+'.json')));
  }
  order(wda('TechSupplyPilot'),'DevelopmentWorldGate.require(','returnnewTechSupplyPilot(portal,rules)');
});
test('placement is acknowledged first, post-route sources are validated before a single publish',()=>{
  const region=wda('IslandPlacementRegion');
  order(region,'if(!ensureCanWrite(pos))returnfalse;',
    'if(!TemplateDecor.place(target,pos,decor,()->target.setBlock(pos,decor,flags,recursion)))returnfalse;',
    'elseif(!target.setBlock(pos,state,flags,recursion))returnfalse;',
    'supplies.materials.wrote(pos,state.getBlock())','!target.addFreshEntity(entity))returnfalse;',
    'supplies.materials.accepted(entity)','!target.addFreshEntity(part))throw','supplies.materials.accepted(part)');
  const job=wda('WdaBuildJob');
  order(wda('NativeChunk'),'if(current!=loaded)throw','cursor.run(','keep.prefix(','piece.postProcess(','getStructure().afterPlace(');
  order(job,'region.observeContainers(supplies,lootRepair)','nativeChunk=newNativeChunk(','plan.start().placeInChunk(',
    'if(!nativeChunk.advance(','pauses++;return;','nativeChunk=null;',
    'supplies.observe(placementChunk)','indexedChunks<structureChunks()','lootRepair.index(chunk,portal.id())',
    'supplies.index(chunk)','if(!advance())','supplies.prepareMaterials()','!supplies.materials.step(world,maxBlocks,started,budgetNanos))return;',
    'supplies.finish(world)','fluidTicks.beginRelease()');
  assert.equal(job.split('supplies.finish(world)').length,2);
  const tech=wda('TechSupplyPilot');
  order(tech,'materials.placed(chunk)','materials.index(chunk)','gemSites.remove(',
    '!materials.done())throw','GemFill.ledger(level).register(gems)');
  const capture=wda('MaterialCapture');
  assert(!/\.(getItem\(|setItem\(|clearContent\(|discard\(|destroyBlock\(|addRegionTicket\()/.test(
      capture.replaceAll('frame.getItem()','').replaceAll('stack.getItem()','')));
  order(capture,'if(policy.settle())','if(checks.isEmpty())returndisplays.step(world);','world.getChunk(','world.setBlock(');
  assert(!/ServerLevel|\.setBlock\(|\.getChunk\(/.test(wda('MaterialReceipt')));
});
test('paired fixtures pin tier and WDA catalog without changing the formal pools',()=>{
  const gates=read('diagnostics/AcceptanceFixtures');
  for(const [gate,door,tier,target] of [['material_palace_ii','OAK',2,'shiraz_palace'],
    ['palace_iv','WARPED',4,'shiraz_palace'],['material_nest_ii','OAK',2,'mechanical_nest'],
    ['material_nest_iv','WARPED',4,'mechanical_nest'],['display_bath_ii','OAK',2,'bathhouse'],
    ['display_bath_v','CRIMSON',5,'bathhouse']]) {
    assert(gates.includes('wdaCatalogEntry("'+gate+'",NaturalEntryPlan.Type.'+door+','+tier+',"'+target+'"'));
    const mixed=require(path.resolve(main,'resources/data/expedition_bridge/expedition_dungeons/'+target+'.json'));
    assert.equal(mixed.target,'dungeons_arise:'+target);
    assert.deepEqual(mixed.tiers,[1,2,3,4,5]);
  }
});
