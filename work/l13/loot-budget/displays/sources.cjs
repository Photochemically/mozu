'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {readNbt}=require('../../audit-lib.cjs');
const {pinnedJar}=require('../../loot-static-sources-review/audit.cjs');
const audit=require('../../loot-static-sources-review/results.json');
const core=require('../../bridge/src/main/resources/b4/settlement-v1.json');
const tiers=require('../../bridge/src/main/resources/b4/tiers-v1.json');
const file=path.join(__dirname,'sites.json');
function scan(){
  const jar=pinnedJar('wda'),folders=new Set(audit.candidates.map(c=>c.folder));
  const slots=[],unpriced=new Map();
  let templates=0;
  for(const key of jar.names.slice().sort()){
    const m=/^data\/dungeons_arise\/structures\/([^/]+)\/(.+)\.nbt$/.exec(key);
    if(!m||!folders.has(m[1]))continue;
    templates++;
    const template=readNbt(jar.read(key));
    for(const [index,entry] of (template.entities??[]).entries()){
      const n=entry.nbt,frame=['minecraft:item_frame','minecraft:glow_item_frame'].includes(n.id);
      if(!frame&&n.id!=='minecraft:armor_stand')continue;
      const pairs=frame?[['frame',n.Item]]:(n.ArmorItems??[]).map((s,i)=>[['feet','legs','chest','head'][i],s]);
      if(!frame)assert(!(n.HandItems||[]).some(v=>v.Count>0),'Review new stand hands');
      for(const [origin,stack] of pairs){
        if(!stack?.id||!(stack.Count>0))continue;
        const price=core.items[stack.id]??tiers.items[stack.id];
        if(!price||price.group==='other') {
          assert(!tiers.restricted.includes(stack.id),'Unpriced restricted display '+stack.id);
          unpriced.set(stack.id,(unpriced.get(stack.id)||0)+1);
          continue;
        }
        assert.equal(stack.Count,1);
        assert(Object.keys(stack.tag||{}).every(k=>k==='Damage' && stack.tag[k]===0));
        assert(!n.Fixed && !n.Invulnerable && !n.DisabledSlots && !n.Marker && !n.Passengers?.length);
        if(frame)assert.equal(n.ItemDropChance??1,1);
        slots.push({folder:m[1],template:m[2],index,origin,entity:n.id,pos:entry.pos,
          invisible:!!n.Invisible,rotation:n.ItemRotation??null,item:stack.id,cost36:price.cost});
      }
    }
  }
  assert.equal(templates,631);
  return {schema:1,wda:jar.sha256,templates,slots,otherOrUnpriced:Object.fromEntries([...unpriced].sort())};
}
if(require.main===module){
  const args=process.argv.slice(2);
  assert(!args.length || args.length===1 && args[0]==='--write');
  const data=scan();
  if(args.length)fs.writeFileSync(file,JSON.stringify(data,null,2)+'\n');
  else assert.deepEqual(data,JSON.parse(fs.readFileSync(file,'utf8')));
  console.log({templates:data.templates,slots:data.slots.length,distinct:new Set(data.slots.map(x=>x.item)).size});
}
module.exports={scan};
