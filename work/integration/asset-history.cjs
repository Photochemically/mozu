'use strict';
// Rebuild the exact historical switch set from current sources. Preserve the
// original file, cost and hash assertions without a growing list of later modules.
exports.release=(minor,overrides={})=>{
  const {modules}=require('../../outputs/联动试用版-v0.'+minor+'.0/模块清单.json');
  const flags=Object.fromEntries(modules.map(({id})=>[id,true]));
  for(const [id,value] of Object.entries(overrides)){
    if(!Object.hasOwn(flags,id))throw Error('Not in release '+minor+': '+id);
    flags[id]=value;
  }
  return require('./build.cjs').assemble({...require('./config.json'),modules:flags});
};

// The food and survey modules extend the five historical registrations.
// Keep comparing every earlier definition, including its module and texture, in the live pack.
exports.checkItems=(live,prior)=>{
  const assert=require('node:assert/strict');
  const remaining=new Map(live.items);
  for(const [owner,prefix] of [['field_rations','ration'],['field_finds','powder']]){
    if(!live.modules.some(m=>m.id===owner))continue;
    for(const mode of ['mine','dive','ruin','path']){
      const key='expedition_'+prefix+'_'+mode;
      assert.equal(remaining.get(key)?.module,owner,key);
      remaining.delete(key);
    }
  }
  assert.equal(prior.items.size,5);
  assert.deepEqual(remaining,prior.items);
};

// Only reverse the 13 notification flags from 0.100. Hash every other byte as before.
exports.withLegacyToast=(bundle,path)=>{
  const entry=bundle.files.get(path);
  if(!/^kubejs\/data\/expedition\/advancements\/progression\/(early_crafting|early_expedition|mid_processing|late_tech|assembly|arcana|resonance|mysticism|harvest|fair|handwork|provision|survey)\.json$/.test(path))return entry.content;
  require('node:assert/strict').equal(JSON.parse(entry.content).display.show_toast,false);
  return entry.content.replace('"show_toast": false','"show_toast": true');
};

// Compare against pre-0.85 manifests without masking any other byte, including reward data.
// Old switch sets still build their original bytes and go through unmodified.
exports.withPublicChat=(bundle,path)=>{
  const entry=bundle.files.get(path);
  if(!entry.modules.includes('quiet_progress'))return entry.content;
  const assert=require('node:assert/strict');
  assert.match(path,/^kubejs\/data\/expedition\/advancements\/progression\/(early_crafting|early_expedition|mid_processing|late_tech|assembly|arcana|resonance|mysticism)\.json$/);
  assert.equal(JSON.parse(entry.content).display.announce_to_chat,false);
  return entry.content.replace('"show_toast": false','"show_toast": true').replace('"announce_to_chat": false','"announce_to_chat": true');
};

// Only the four known pre-0.23 icons may transition to the reviewed replacements.
const prior=require('../../outputs/联动试用版-v0.22.0/文件清单.json').files;
const changed={
  pistol_casing_batch:'1f9af5c42a8c86923b950e6ad5244b12bd5fe0201bc85f1b78328dc278688321',
  rifle_casing_batch:'e054a873d3ae8d468c15fb634a21498e0dcf6f92f7c9c833c1904f9ebfe28875',
  astral_fiber:'6d103cbee7c2d8e7be889406670bea28c9b9c209f5e1d0d49c2a7ff6a7b7f719',
  sigil_blank:'1353add2a6dec4be9b26c639250d1be6009d62273d06a8cfa649e8e024a06d75'
};
const icons=new Map(Object.entries(changed).map(([key,hash])=>['kubejs/assets/expedition/textures/item/'+key+'.png',hash]));
exports.expected=row=>icons.has(row.path)&&prior.some(old=>old.path===row.path&&old.sha256===row.sha256)
  ?icons.get(row.path):row.sha256;
