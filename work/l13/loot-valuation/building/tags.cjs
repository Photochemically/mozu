'use strict';
// Preprocess only the audited WDA tag cases. Other unsupported constructs still fail closed.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {archive}=require('../../audit-lib.cjs');
const {openMc,modsDir}=require('../sources.cjs');
const pins=require('../../../mod-audit/manifest.json');
const names=['arrows','fishes','creeper_drop_music_discs','music_discs'];
function tagInputs() {
  const all=new Map(names.map(n=>['minecraft:'+n,[]]));
  function collect(jar) {
    for(const name of names) {
      const file='data/minecraft/tags/items/'+name+'.json';
      if(!jar.names.includes(file))continue;
      const raw=JSON.parse(jar.read(file));
      assert(!raw.replace && !raw.remove && !raw.conditions && Array.isArray(raw.values),file);
      all.get('minecraft:'+name).push(...raw.values);
    }
  }
  collect(openMc());
  for(const pin of pins) {
    const file=path.join(modsDir(),pin.file);
    assert(fs.existsSync(file),'Missing pinned tag source '+pin.file);
    const jar=archive(file);
    assert.equal(jar.sha256,pin.sha256.toLowerCase());
    collect(jar);
  }
  return all;
}
function resolve(all,includeOptional) {
  function expand(name,active=[]) {
    assert(all.has(name) && !active.includes(name),'Unresolved or cyclic tag '+name);
    const result=new Set();
    for(const value of all.get(name)) {
      const id=typeof value==='string'?value:value.id;
      assert(typeof id==='string' && /^#?[a-z0-9_]+:[a-z0-9_/]+$/.test(id),name);
      if(value.required===false && !includeOptional)continue;
      if(id.startsWith('#'))for(const child of expand(id.slice(1),[...active,name]))result.add(child);
      else result.add(id);
    }
    assert(result.size>0,'Empty tag '+name);
    return [...result].sort();
  }
  return new Map([...all.keys()].map(name=>[name,expand(name)]));
}
function prepare(tables,tags,{allWda=false}={}) {
  const copy=new Map(tables);
  for(const [id,t] of tables) {
    if(!id.startsWith('dungeons_arise:chests/'))continue;
    if(!allWda && !/^dungeons_arise:chests\/(monastery|plague_asylum)\//.test(id))continue;
    const pools=t.pools.map(p=>({...p,entries:p.entries.flatMap(e=>{
      if(e.type==='minecraft:tag'){
        assert(e.expand===true && !e.conditions?.length && tags.has(e.name),'Unaudited tag '+e.name);
        assert((e.functions??[]).every(f=>f.function==='minecraft:set_count'&&!f.conditions?.length));
        // In 1.20.1 TagEntry$1.createItemStack directly emits new ItemStack(holder).
        // Each member gets the original weight. The parent's set_count isn't applied.
        return tags.get(e.name).map(name=>({type:'minecraft:item',name,weight:e.weight,
          flags:['expanded:'+e.name]}));
      }
      if(!e.functions?.some(f=>f.conditions?.length))return [e];
      const functions=e.functions.map(f=>{
        if(!f.conditions?.length)return f;
        // Only the equipment's base value is scored. Mark the conditional metadata.
        assert(f.function==='minecraft:enchant_with_levels' && f.conditions.every(c=>
          c.condition==='minecraft:random_chance' && Number.isFinite(c.chance) && c.chance>=0 && c.chance<=1));
        return {...f,conditions:[]};
      });
      return [{...e,functions,flags:[...(e.flags??[]),'conditional_enchantment']}];
    })}));
    copy.set(id,{...t,pools});
  }
  return copy;
}
module.exports={tagInputs,resolve,prepare};
