'use strict';
const assert = require('node:assert/strict');
const {readNbt} = require('../audit-lib.cjs');

function entries(raw, visit) {
  function walk(e) {
    assert(e && typeof e.type==='string','Invalid table entry');
    if(['minecraft:group','minecraft:alternatives','minecraft:sequence'].includes(e.type)) {
      assert(Array.isArray(e.children),'Missing children');
      e.children.forEach(walk);
    } else {
      assert(['minecraft:empty','minecraft:item','minecraft:tag','minecraft:loot_table'].includes(e.type),
        'Unreviewed entry type '+e.type);
      if(e.type!=='minecraft:empty')assert.equal(typeof e.name,'string','Missing entry identity');
      visit(e);
    }
  }
  for(const pool of raw.pools||[])pool.entries.forEach(walk);
}

function references(raw) {
  const result=new Set();
  entries(raw,e=>{
    if(e.type==='minecraft:loot_table')result.add(e.name.includes(':')?e.name:'minecraft:'+e.name);
  });
  return [...result].sort();
}

// Only follow executable entry shapes. A match is a structural possibility, not a roll.
function reachable(root,resolve,targets,ancestors=[]) {
  assert(!ancestors.includes(root),'Cycle at '+root);
  const raw=resolve(root);
  assert(raw,'Unresolved table '+root);
  const found=new Set(targets.includes(root)?[root]:[]);
  for(const child of references(raw)) {
    for(const hit of reachable(child,resolve,targets,[...ancestors,root]))found.add(hit);
  }
  return found;
}

function tables(wda,minecraft,targets) {
  const prefix='data/dungeons_arise/loot_tables/';
  const files=wda.names.filter(n=>n.startsWith(prefix) && n.endsWith('.json')).sort();
  const cache=new Map(), matches=new Map();
  function resolve(id) {
    if(!cache.has(id)) {
      const [namespace,p]=id.split(':');
      const jar=namespace==='minecraft'?minecraft:namespace==='dungeons_arise'?wda:null;
      assert(jar,'Unverified table namespace '+id);
      cache.set(id,JSON.parse(jar.read('data/'+namespace+'/loot_tables/'+p+'.json')));
    }
    return cache.get(id);
  }
  function trace(id) {
    if(!matches.has(id))matches.set(id,[...reachable(id,resolve,targets)].sort());
    return matches.get(id);
  }
  const subtableRefs={};
  for(const f of files) {
    const name=f.slice(prefix.length);
    for(const id of trace('dungeons_arise:'+name.slice(0,-5)))(subtableRefs[id]??=[]).push(name);
  }
  function available(id) {
    const [ns,p]=id.split(':');
    const jar=ns==='dungeons_arise'?wda:ns==='minecraft'?minecraft:null;
    return !!jar && jar.names.includes('data/'+ns+'/loot_tables/'+p+'.json');
  }
  return {count:files.length,subtableRefs,trace,resolve,available};
}

function containers(wda,graph,targets,catalog,decode=readNbt) {
  const prefix='data/dungeons_arise/structures/';
  const files=wda.names.filter(n=>n.startsWith(prefix) && n.endsWith('.nbt')).sort();
  const directHits={},viaTable={},vanilla={},matchedTemplates={},unresolved={};
  const pools=new Map();
  for(const name of wda.names.filter(n=>n.startsWith('data/dungeons_arise/worldgen/template_pool/') && n.endsWith('.json')).sort()) {
    JSON.parse(wda.read(name),(key,value)=>{
      if(key==='location' && typeof value==='string') {
        if(!pools.has(value))pools.set(value,new Set());
        pools.get(value).add(name.slice('data/dungeons_arise/worldgen/template_pool/'.length,-5));
      }
      return value;
    });
  }
  let chests=0,withTable=0;
  for(const f of files) {
    const file=f.slice(prefix.length);
    const nbt=decode(wda.read(f));
    assert(Array.isArray(nbt.blocks) && Array.isArray(nbt.palette) && !nbt.palettes,'Unknown palette '+file);
    for(const b of nbt.blocks) {
      if(!b.nbt)continue;
      const block=nbt.palette[b.state]?.Name;
      assert(block,'Unknown container block '+file);
      const table=b.nbt.LootTable;
      if(!['minecraft:chest','minecraft:barrel','minecraft:trapped_chest'].includes(block)) {
        assert(!table,'Unexpected loot-bearing block '+file);
        continue;
      }
      chests++;
      if(!table)continue;
      withTable++;
      if(table.startsWith('minecraft:'))vanilla[table]=(vanilla[table]||0)+1;
      if(targets.includes(table))(directHits[table]??=[]).push(file);
      if(!graph.available(table)) {
        const locations=unresolved[table]??={};
        assert(Array.isArray(b.pos) && b.pos.length===3 && b.pos.every(Number.isInteger),'Missing local coordinates '+file);
        const row=locations[file]??={slots:0,localPositions:[],referencedByPools:[...(pools.get('dungeons_arise:'+file.slice(0,-4))||[])]};
        row.slots++;
        row.localPositions.push(b.pos);
        continue;
      }
      const refs=graph.trace(table);
      if(!refs.length)continue;
      const target='dungeons_arise:'+file.split('/')[0];
      const group=viaTable[target]??={};
      group[table]=(group[table]||0)+1;
      if(catalog.entries.some(entry=>entry.target===target)) {
        const row=matchedTemplates[file]??={};
        row[table]=(row[table]||0)+1;
      }
    }
  }
  const catalogGaps={};
  for(const locations of Object.values(unresolved))for(const [file,row] of Object.entries(locations)) {
    if(!row.referencedByPools.length)continue;
    const target='dungeons_arise:'+file.split('/')[0];
    if(catalog.entries.some(e=>e.target===target))catalogGaps[target]=(catalogGaps[target]||0)+row.slots;
  }
  return {templates:files.length,chests,withTable,unresolved,catalogGaps,directHits,vanilla,viaTable,matchedTemplates};
}

function metalPool(pool) {
  assert.deepEqual(pool.rolls,{type:'minecraft:uniform',min:1,max:2});
  assert(!pool.conditions && !pool.functions && !pool.bonus_rolls);
  let total=0,empty=0,steel=0;
  for(const e of pool.entries) {
    assert(!e.quality && !e.conditions && ['minecraft:item','minecraft:empty'].includes(e.type));
    const weight=e.weight??1;
    assert(Number.isSafeInteger(weight) && weight>0);
    total+=weight;
    if(e.type==='minecraft:empty')empty+=weight;
    if(e.name==='silentgear:crimson_steel_ingot') {
      assert(!e.functions);
      steel+=weight;
    }
  }
  assert(steel && empty);
  const miss=1-steel/total;
  return {total,empty,steel,rolls:[1,2],atLeastOneIfInjected:1-(miss+miss*miss)/2};
}

function plague(wda,graph,chests,sg) {
  const table='dungeons_arise:chests/plague_asylum/plague_asylum_potions';
  const nether='minecraft:chests/nether_bridge';
  const raw=graph.resolve(table);
  const pools=raw.pools.filter(p=>references({pools:[p]}).includes(nether));
  assert.deepEqual(pools,[{rolls:1,entries:[{type:'minecraft:loot_table',name:nether}]}]);
  const rooms=JSON.parse(wda.read('data/dungeons_arise/worldgen/template_pool/haunted/plague_asylum/plague_asylum_rooms.json')).elements;
  const potions=[];
  for(const [file,slots] of Object.entries(chests.matchedTemplates)) {
    if(!slots[table])continue;
    const row=rooms.find(r=>r.element.location==='dungeons_arise:'+file.slice(0,-4));
    assert(row && row.weight>0,'Potion room not in pool '+file);
    potions.push({file,slots:slots[table],roomWeight:row.weight});
  }
  assert(potions.length>0);
  const normal=graph.resolve('dungeons_arise:chests/plague_asylum/plague_asylum_normal');
  const direct=new Set();
  entries(normal,e=>{if(e.type==='minecraft:item')direct.add(e.name);});
  const injected=JSON.parse(sg.read('data/silentgear/loot_tables/inject/minecraft/chests/nether_bridge.json'));
  return {table,potions,roomPoolWeight:rooms.reduce((sum,e)=>sum+e.weight,0),
    normalDirectItems:[...direct].sort(),metalPool:metalPool(injected.pools[0])};
}

module.exports={entries,references,reachable,tables,containers,metalPool,plague};
