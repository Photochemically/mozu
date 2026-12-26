'use strict';
// Project original villagers from tier I onto matching tier II terrain from a closed test save.
// A conservative sample: no guess for missing chunks, modded blocks, graves or mismatched jigsaws.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {layout}=require('./resident-check.cjs');
const {parse,check}=require('./field-check.cjs');
const {visit,blocks}=require('./settlement-replay.cjs');
const air=b=>['air','cave_air','void_air'].includes(b);
const floor=b=>/^(?:grass_block|dirt|coarse_dirt|smooth_stone|cobblestone|[a-z_]+_planks|[a-z_]+_bricks|bricks|stone|[a-z_]+_wool|terracotta|[a-z_]+_terracotta|polished_andesite|[a-z_]+_log|[a-z_]+_wood|double_slab)$/.test(b);
const hazard=/unknown|:|water|lava|cactus|magma|campfire|fire|powder_snow|dripstone|wither_rose|berry_bush|cobweb/;
const dist=(a,b)=>a.reduce((sum,n,i)=>sum+(n-b[i])**2,0);
function flags(at,p,doors,pub=false){
  const open=b=>air(b)||pub&&/^[a-z_]+_wall_sign$/.test(b);
  const [x,y,z]=p,feet=at(x,y,z),head=at(x,y+1,z),empty=open(feet)?2:0;
  if(!empty||doors.some((d,i)=>dist(p,d)<(i===0?144:16))||!open(head))return empty;
  const base=at(x,y-1,z);
  if(!floor(base)&&base!=='dirt_path')return empty;
  if(!air(feet)||!air(head)||!air(at(x,y+2,z)))return empty|4;
  for(let i=-1;i<=1;i++)for(let j=-1;j<=1;j++){
    if(!floor(at(x+i,y-1,z+j)))return empty|4;
    for(let k=0;k<=2;k++)if(hazard.test(at(x+i,y+k,z+j)))return empty|4;
  }
  return empty|1;
}
function terrain(world,a,b,snapshot){
  const result=check(b,snapshot,{annexOnly:true});
  assert.ok(result.tier===2&&a.residents.tier===1&&b.residents.tier===2&&a.state==='READY');
  assert.ok(['merchant_campsite','greenwood_pub','monastery'].includes(result.name));
  assert.equal(a.structure,b.structure);
  assert.equal(a.seed,b.seed);
  assert.notEqual(a.portal,b.portal);
  assert.deepEqual(layout(a),layout(b),'different landmarks');
  assert.equal(b.field.trace.plots.length,0,'annex exclusion not modelled');
  assert.equal(a.residents.people.length,b.residents.filtered);
  const toLocal=(p,box)=>[p.x-box.minX,p.y-box.minY,p.z-box.minZ];
  const seeds=a.residents.people.map(v=>toLocal(v.spawn,a.buildingBounds));
  assert.ok(seeds.length&&seeds.length<=32&&seeds.flat().every(Number.isSafeInteger));
  const portal=snapshot.portals[0],box=b.buildingBounds,limit=b.reservedBounds;
  const doors=[portal.destination.arrival,...portal.exits].map(p=>toLocal(p,box));
  assert.ok(doors.flat().every(Number.isSafeInteger));
  const street=doors[0][1];
  const fixtures=b.residents.sites.map(s=>toLocal(s.at,box));
  const anchors=[...seeds];
  if(result.name==='greenwood_pub'){
    anchors.push(...fixtures,...seeds.map(([x,,z])=>[x,street,z]));
  }
  const wanted=new Set(),chunks=new Map();
  for(const [x,,z] of anchors)
    for(let i=(x+box.minX-17)>>4;i<=(x+box.minX+17)>>4;i++)
      for(let j=(z+box.minZ-17)>>4;j<=(z+box.minZ+17)>>4;j++)wanted.add(i+','+j);
  visit(path.join(world,'dimensions','dimdoors','dungeon_pockets'),c=>chunks.set(c.xPos+','+c.zPos,blocks(c)),wanted);
  const at=(a,h,b)=>{
    const x=a+box.minX,y=h+box.minY,z=b+box.minZ;
    if(x<limit.minX||x>limit.maxX||z<limit.minZ||z>limit.maxZ||y<limit.minY||y>limit.maxY)return 'unknown';
    return chunks.get((x>>4)+','+(z>>4))?.(x&15,y,z&15)??'unknown';
  };
  const cells=[],seen=new Set();
  for(const [x,y,z] of anchors)for(let dx=-16;dx<=16;dx++)for(let dz=-16;dz<=16;dz++)for(let h=0;h<=2;h++){
    const p=[x+dx,y-h,z+dz],k=p.join(',');
    if(seen.has(k))continue;
    seen.add(k);
    let bits=flags(at,p,doors,result.name==='greenwood_pub');
    const [u,v,w]=p;
    if((bits&1)&&v===street&&u>0&&w>0&&u<box.maxX-box.minX&&w<box.maxZ-box.minZ){
      let lawn=true;
      for(let i=u-1;i<=u+1;i++)for(let j=w-1;j<=w+1;j++){
        if(at(i,v-1,j)!=='grass_block'||!air(at(i,v,j))||!air(at(i,v+1,j)))lawn=false;
      }
      if(lawn)bits|=8;
    }
    if(bits)cells.push([...p,bits]);
  }
  assert.ok(cells.length,'no matching terrain');
  return {target:b.structure,retained:b.encounterBudget.retainedHostiles,seeds,cells,street,fixtures};
}
module.exports={flags,terrain};
if(require.main===module){
  const args=process.argv.slice(2),rows=[];
  assert.ok(args.length&&args.length%4===0,'resident-ground.cjs <closed world> <I build> <II build> <II snapshot> [...]');
  const read=f=>parse(fs.readFileSync(f,'utf8'));
  for(let i=0;i<args.length;i+=4)rows.push(terrain(args[i],...args.slice(i+1,i+4).map(read)));
  console.log(JSON.stringify(rows));
}
