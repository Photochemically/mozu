// Read the pinned local jar only. Track actual worldgen chains, not guesses from template names.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const assert = require('node:assert/strict');
const {archive,readNbt} = require('./audit-lib.cjs');
const ns = 'born_in_chaos_v1';
const manifest = JSON.parse(fs.readFileSync(path.join(__dirname,'../mod-audit/manifest.json'),'utf8').replace(/^\uFEFF/,''));
const pin = manifest.find(p => p.file.startsWith('born_in_chaos_'));
const report = path.join(__dirname,'audit/bic-structures.json');

function scan(jar) {
  assert.equal(jar.sha256,pin.sha256.toLowerCase(),'Expected the audited BiC jar');
  const json = f => JSON.parse(jar.read(f));
  const digest = f => crypto.createHash('sha256').update(jar.read(f)).digest('hex');
  function resource(group,id,suffix='.json') {
    assert.match(id,/^[a-z0-9_.-]+:[a-z0-9_./-]+$/);
    const [owner,key] = id.split(':');
    return 'data/'+owner+'/'+group+'/'+key+suffix;
  }
  const templates = new Map();
  const structures = [];
  function inspect(id) {
    const file = resource('structures',id,'.nbt');
    const data = readNbt(jar.read(file));
    assert.ok(data.palette && !data.palettes,'Unreviewed multi-palette template '+id);
    const entities = {}, spawners = [], loot = {};
    let filledContainers = 0, structureBlocks = 0;
    function count(map,key) {
      assert.ok(typeof key==='string' && key.includes(':'),'Unidentified entity or loot in '+id);
      map[key]=(map[key]??0)+1;
    }
    function entity(tag) {
      count(entities,tag.id);
      for(const rider of tag.Passengers??[])entity(rider);
    }
    for(const e of data.entities)entity(e.nbt);
    for(const b of data.blocks) {
      const name=data.palette[b.state].Name, nbt=b.nbt;
      assert.ok(!['minecraft:jigsaw','minecraft:command_block','minecraft:chain_command_block','minecraft:repeating_command_block'].includes(name),
        'Unexpected connector or command requires manual review in '+id);
      if(name==='minecraft:structure_block')structureBlocks++;
      if(name==='minecraft:spawner') {
        const current=nbt?.SpawnData?.entity?.id??null;
        const potentials=(nbt?.SpawnPotentials??[]).map(p=>p.data?.entity?.id??null);
        spawners.push({current,potentials});
      }
      if(nbt?.LootTable) {
        count(loot,nbt.LootTable);
        assert.ok(jar.names.includes(resource('loot_tables',nbt.LootTable)),'External loot table needs separate review');
      }
      if(nbt?.Items?.length)filledContainers++;
    }
    return {id,sha256:digest(file),size:data.size,entities,spawners,loot,filledContainers,structureBlocks};
  }
  const setPrefix='data/'+ns+'/worldgen/structure_set/';
  for(const file of jar.names.filter(f=>f.startsWith(setPrefix)&&f.endsWith('.json')).sort()) {
    const set=json(file);
    assert.equal(set.structures.length,1,file);
    const id=set.structures[0].structure;
    assert.ok(id.startsWith(ns+':') && set.structures[0].weight>0);
    const sf=resource('worldgen/structure',id), s=json(sf);
    assert.equal(s.type,'minecraft:jigsaw');
    assert.equal(s.size,1,id);
    assert.deepEqual(s.spawn_overrides,{},id);
    const pf=resource('worldgen/template_pool',s.start_pool), pool=json(pf);
    assert.equal(pool.fallback,'minecraft:empty');
    assert.equal(pool.elements.length,1);
    const entry=pool.elements[0];
    assert.ok(entry.weight>0);
    const e=entry.element;
    assert.equal(e.element_type,'minecraft:single_pool_element');
    assert.equal(e.projection,'rigid');
    assert.deepEqual(e.processors,{processors:[{processor_type:'minecraft:block_ignore',blocks:[{Name:'minecraft:structure_block'}]}]},id);
    if(!templates.has(e.location))templates.set(e.location,inspect(e.location));
    structures.push({set:ns+':'+file.slice(setPrefix.length,-5),id,pool:s.start_pool,template:e.location,
      biomes:s.biomes,heightmap:s.project_start_to_heightmap,structureSha256:digest(sf),poolSha256:digest(pf)});
  }
  const referenced=new Set([...templates.keys()].map(id=>resource('structures',id,'.nbt')));
  const unreferenced=jar.names.filter(k=>k.startsWith('data/'+ns+'/structures/')&&k.endsWith('.nbt')&&!referenced.has(k)).sort();
  const evidence=Object.fromEntries([...new Set([...templates.values()].flatMap(v=>Object.keys(v.loot)))].sort()
    .map(id=>[id,digest(resource('loot_tables',id))]));
  return {schema:1,source:pin.file,sha256:jar.sha256,structures,templates:[...templates.values()],unreferenced,lootSha256:evidence};
}

if(require.main===module) {
  const file=process.env.MOZU_BIC_JAR;
  if(!file)throw Error('Set MOZU_BIC_JAR to the pinned local jar');
  const result=scan(archive(file));
  if(process.argv.length===3 && process.argv[2]==='--write')
    fs.writeFileSync(report,JSON.stringify(result,null,2)+'\n');
  else if(process.argv.length===2)assert.deepEqual(result,JSON.parse(fs.readFileSync(report,'utf8')));
  else throw Error('Expected no options (check) or --write');
  console.log('BiC:',result.structures.length,'sets,',result.templates.length,'distinct templates,',result.unreferenced.length,'unreferenced');
}
module.exports={scan};
