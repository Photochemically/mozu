'use strict';
// Inventory-only evidence. A carrier's block, frame or stand has no value in this model.
const assert = require('node:assert/strict');
const {readNbt} = require('../../audit-lib.cjs');
const {pinnedJar, linkedTemplates, loadCandidates} = require('../../loot-static-sources-review/audit.cjs');
const {itemStack} = require('../../loot-hopper-review/audit.cjs');
const displays = require('../displays/sites.json');
const inventory = require('../../loot-hopper-review/results.json');
const core = require('../../bridge/src/main/resources/b4/settlement-v1.json');
const tiers = require('../../bridge/src/main/resources/b4/tiers-v1.json');
const slots = ['feet','legs','chest','head'];
const mc = s => 'minecraft:' + s;
const order = (a,b) => a < b ? -1 : a > b ? 1 : 0;
const fileID = (folder,template) => 'dungeons_arise:' + folder + '/' + template;
function collect(n, index, pos, rows) {
  const frame = [mc('item_frame'),mc('glow_item_frame')].includes(n.id);
  if(!frame && n.id !== mc('armor_stand')) return;
  assert(!n.Passengers?.length && !n.HandItems?.some(v=>v.Count>0),'review mounted or held displays');
  const entries = frame ? [['frame',n.Item]] : (n.ArmorItems||[]).map((s,i)=>[slots[i],s]);
  for (const [slot,s] of entries) {
    if(!s?.id && !s?.Count) continue;
    assert(slot && s.id && s.Count===1,'review non-singleton display');
    assert(!n.Fixed && !n.Invulnerable && !n.DisabledSlots && !n.Marker,'review protected display');
    if(frame)assert.equal(n.ItemDropChance??1,1);
    assert.deepEqual(Object.keys(s).filter(k=>!['id','Count','tag'].includes(k)),[]);
    rows.push({index,slot,pos,carrier:n.id,invisible:!!n.Invisible,stack:s});
  }
}

function identity(row) {
  const site = row.source==='display' ? ['display',row.index] : ['inventory',...row.pos];
  return JSON.stringify([row.folder,row.template,...site,row.slot]);
}
function unique(rows) {
  const keys = new Set();
  for (const row of rows) {
    const id = identity(row);
    assert(!keys.has(id),'duplicate source slot '+id);
    keys.add(id);
  }
}
function scan() {
  const jar = pinnedJar('wda'), candidates = loadCandidates();
  assert.equal(jar.sha256,displays.wda);
  assert.equal(jar.sha256,inventory.sha256.wda);
  const folders = new Set(candidates.map(c=>c.folder));
  const shapes = new Map(), shown = [], preloaded = [];
  let candidateTemplates = 0;
  for(const name of jar.names.filter(k=>k.startsWith('data/dungeons_arise/structures/') && k.endsWith('.nbt')).sort()) {
    const [,folder,template] = /^data\/dungeons_arise\/structures\/([^/]+)\/(.+)\.nbt$/.exec(name);
    const raw = readNbt(jar.read(name)), jigsawPools = [];
    if(folders.has(folder))candidateTemplates++;
    const rows = [];
    for(const [i,e] of (raw.entities??[]).entries())collect(e.nbt,i,e.pos,rows);
    for(const row of rows)shown.push({folder,template,source:'display',...row});
    for(const b of raw.blocks) {
      const st = raw.palette[b.state];
      if(st.Name===mc('jigsaw'))jigsawPools.push(b.nbt.pool);
      if(!b.nbt?.Items?.length)continue;
      preloaded.push({folder,template,type:st.Name,pos:b.pos,items:b.nbt.Items,lootTable:b.nbt.LootTable});
    }
    shapes.set(fileID(folder,template),{jigsawPools});
  }
  const totalTemplates = shapes.size; // alias expansion mutates the map
  const {byFile} = linkedTemplates(jar,candidates,shapes);
  const owners = r=>byFile.get(fileID(r.folder,r.template))||[];
  const coverage = {totalTemplates,candidateTemplates,linkedTemplates:byFile.size,
    allPreloaded:preloaded.length,unlinkedPreloaded:preloaded.filter(c=>!owners(c).length).length};
  assert.deepEqual(coverage,inventory.coverage);
  const covered = [], unpriced = {}, entries = [], omitted = [];
  for(const r of shown) {
    const id = r.stack.id;
    if(!folders.has(r.folder)) {
      assert(!owners(r).length,'review cross-folder display');
      continue;
    }
    const price = core.items[id]??tiers.items[id];
    if(price && price.group!=='other') {
      covered.push([r.folder,r.template,r.index,r.slot,r.pos,id,price.cost]);
      continue;
    }
    assert(!tiers.restricted.includes(id),'restricted display');
    unpriced[id]=(unpriced[id]||0)+1;
    if(!owners(r).length)omitted.push(identity(r));
    else entries.push({...r,linked:owners(r)});
  }
  const sorted = xs=>xs.map(x=>JSON.stringify(x)).sort();
  assert.deepEqual(sorted(covered),sorted(displays.slots.map(r=>[r.folder,r.template,r.index,r.origin,r.pos,r.item,r.cost36])));
  assert.deepEqual(unpriced,displays.otherOrUnpriced);
  const observed=new Map(inventory.preloadedContainers.map(c=>[JSON.stringify([c.folder,c.template,c.pos]),c]));
  for(const c of preloaded.filter(c=>owners(c).length)) {
    const site=JSON.stringify([c.folder,c.template+'.nbt',c.pos]);
    const prior=observed.get(site);
    assert(prior && c.type===prior.type && !c.lootTable,site);
    assert.deepEqual(owners(c),prior.linked);
    assert.deepEqual(JSON.parse(JSON.stringify(c.items.map(itemStack))),prior.items);
    observed.delete(site);
    for(const s of c.items) {
      assert.deepEqual(Object.keys(s).filter(k=>!['Slot','Count','id','tag'].includes(k)),[]);
      const max=c.type===mc('hopper')?5:9;
      assert(s.Slot>=0 && s.Slot<max && s.Count>0 && s.Count<=64,'bad inventory slot');
      assert(!tiers.restricted.includes(s.id),'restricted inventory');
      entries.push({folder:c.folder,template:c.template,source:'inventory',carrier:c.type,pos:c.pos,
        slot:s.Slot,stack:s,linked:owners(c)});
    }
  }
  assert(!observed.size,'missing previously reviewed inventory');
  unique(entries);
  return {wda:jar.sha256,coverage,excludedPricedSlots:covered.length,omitted,
    entries:entries.sort((a,b)=>order(identity(a),identity(b)))};
}
module.exports = {scan,unique,identity,collect,order};
