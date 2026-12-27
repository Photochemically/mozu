'use strict';
// Opt-in, read-only corroboration against a CLOSED disposable world. Never export NBT,
// seeds, positions, player data, inventory contents, portal IDs or world paths.
const fs=require('node:fs'), path=require('node:path'), z=require('node:zlib');
const assert=require('node:assert/strict');
const {readNbt}=require('../../audit-lib.cjs');
const {openJar}=require('../sources.cjs');
const targets=['dungeons_arise:merchant_campsite','dungeons_arise:monastery'];
const dimension='dimdoors:dungeon_pockets';
function uuid(words) {
  assert(Array.isArray(words) && words.length===4 && words.every(Number.isInteger));
  return words.map(n=>(n>>>0).toString(16).padStart(8,'0')).join('');
}
function readAt(fd,n,pos) {
  const b=Buffer.alloc(n);
  assert.equal(fs.readSync(fd,b,0,n,pos),n,'Truncated region');
  return b;
}
function chunk(dir,x,zPos,entities=false) {
  const fd=fs.openSync(path.join(dir,'r.'+Math.floor(x/32)+'.'+Math.floor(zPos/32)+'.mca'),'r');
  try {
    const index=(x&31)+32*(zPos&31), loc=readAt(fd,4,index*4);
    const pos=loc.readUIntBE(0,3)*4096,capacity=loc[3]*4096;
    if(entities&&pos===0&&capacity===0)return [];
    assert(pos>=8192 && capacity>0,'Missing chunk');
    const head=readAt(fd,5,pos), length=head.readUInt32BE(0)-1;
    assert(length>0 && length+5<=capacity && head[4]===2,'Unsupported region encoding or length');
    const data=readNbt(z.inflateSync(readAt(fd,length,pos+5),{maxOutputLength:16*1024*1024}));
    if(entities){
      assert.deepEqual(data.Position,[x,zPos],'Wrong entity chunk');
      assert(Array.isArray(data.Entities),'Missing entity list');
      return data.Entities;
    }
    assert(data.xPos===x && data.zPos===zPos && data.Status==='minecraft:full','Wrong or incomplete chunk');
    return data.block_entities;
  } finally { fs.closeSync(fd); }
}
function site(piece,[x,y,zPos],firstFreeY) {
  const rotations={NONE:[x,zPos],CLOCKWISE_90:[-zPos,x],CLOCKWISE_180:[-x,-zPos],COUNTERCLOCKWISE_90:[zPos,-x]};
  const [dx,dz]=rotations[piece.rotation],proj=piece.pool_element.projection;
  assert(['rigid','terrain_matching'].includes(proj));
  return [piece.PosX+dx,(proj==='rigid'?piece.PosY:firstFreeY-1)+y,piece.PosZ+dz];
}
function containerReader(wda) {
  const cache=new Map();
  return function containers(location) {
    if(cache.has(location))return cache.get(location);
    const name='data/dungeons_arise/structures/'+location.split(':')[1]+'.nbt';
    const t=readNbt(wda.read(name)), found=[];
    for(const b of t.blocks) {
      const id=t.palette[b.state].Name;
      if(['minecraft:chest','minecraft:trapped_chest','minecraft:barrel'].includes(id))
        found.push({id,table:b.nbt?.LootTable,pos:b.pos});
    }
    cache.set(location,found);
    return found;
  };
}
function validate(m,p,r) {
  const id=m.StructureStart.id, rec=m.PortalRecord;
  assert(m.Schema===1 && r.reportSchema===1 && r.state==='READY' && r.portalPhaseAtFinish==='READY');
  assert(p.Phase==='READY' && rec.Phase==='RESERVED' && p.Seed===m.Seed && rec.Seed===m.Seed);
  assert.equal(uuid(m.Portal),r.portal.replaceAll('-',''));
  for(const record of [rec,p]) {
    assert.equal(uuid(record.Id),uuid(m.Portal));
    assert.equal(record.Structure,id);
    assert.equal(record.Destination.Dimension,dimension);
    assert.equal(record.Destination.Pocket,p.Destination.Pocket);
    assert.deepEqual(record.Destination.Bounds,p.Destination.Bounds);
    assert.equal(record.Selection.Tier,p.Selection.Tier);
  }
  assert(Number.isInteger(p.Selection.Tier) && p.Selection.Tier>=1 && p.Selection.Tier<=5);
  assert.equal(r.structure,id);
  assert.equal(r.seed,m.Seed,'Build report seed differs from the reservation');
  assert.equal(r.plannedPieceCount,m.StructureStart.Children.length);
  assert(r.progress.structureChunksTotal>0 && r.progress.structureChunksTotal===r.progress.structureChunksIndexed
    && r.progress.structureChunksPlaced===r.progress.structureChunksIndexed);
  const axes=['minX','minY','minZ','maxX','maxY','maxZ'];
  assert.deepEqual(axes.map(x=>r.buildingBounds[x]),m.BuildingBounds);
  assert.deepEqual(axes.map(x=>r.reservedBounds[x]),p.Destination.Bounds);
  assert(m.BuildingBounds.every((v,i)=>i<3?v>=p.Destination.Bounds[i]:v<=p.Destination.Bounds[i]));
}
function scan(m,containers,read) {
  const [x1,y1,z1,x2,y2,z2]=m.BuildingBounds, id=m.StructureStart.id;
  const inside=([x,y,z])=>x1<=x && x<=x2 && y1<=y && y<=y2 && z1<=z && z<=z2;
  const expected=new Map(), shape=[], pieces=m.StructureStart.Children;
  for(const part of pieces) {
    const e=part.pool_element;
    assert(e.location.startsWith(id+'/') && e.processors==='minecraft:empty');
    assert(['minecraft:single_pool_element','minecraft:legacy_single_pool_element'].includes(e.element_type));
    shape.push([e.location,part.PosX-x1,part.PosY-y1,part.PosZ-z1,part.rotation,e.projection]);
    for(const box of containers(e.location)) {
      const pos=site(part,box.pos,m.FirstFreeY);
      assert(inside(pos) && !expected.has(String(pos)),'Ambiguous container site');
      expected.set(String(pos),box);
    }
  }
  const tables={}, verified={}, seeds=new Set();
  let extra=0,changed=0,noTable=0,repeatedSeeds=0;
  assert(x2>=x1 && z2>=z1 && y2>=y1 && x2-x1<=512 && z2-z1<=512);
  for(let cx=x1>>4;cx<=x2>>4;cx++)for(let cz=z1>>4;cz<=z2>>4;cz++){
    for(const b of read(cx,cz)) {
      const pos=[b.x,b.y,b.z];
      if(!inside(pos)||!['minecraft:barrel','minecraft:chest','minecraft:trapped_chest'].includes(b.id))continue;
      const key=String(pos), box=expected.get(key);
      if(!box){extra++;continue;}
      expected.delete(key);
      if(b.id!==box.id || b.id==='minecraft:trapped_chest' || !box.table){changed++;continue;}
      tables[box.table]=(tables[box.table]||0)+1;
      if(!b.LootTable){noTable++;continue;}
      if(box.table!==b.LootTable || b.Items!==undefined){changed++;continue;}
      verified[box.table]=(verified[box.table]||0)+1;
      if(b.LootTableSeed && b.LootTableSeed!=='0') {
        if(seeds.has(b.LootTableSeed))repeatedSeeds++;
        seeds.add(b.LootTableSeed);
      }
    }
  }
  return {shape:JSON.stringify(shape),tables,verified,extra,changed,noTable,missing:expected.size,repeatedSeeds};
}
function capture(world) {
  const marker=JSON.parse(fs.readFileSync(path.join(world,'expedition-development-world.json')));
  assert(marker.schema===1 && marker.purpose==='l13_disposable_acceptance' && marker.allow_test_entrances===true);
  const data=path.join(world,'data'),dir=path.join(data,'expedition_bridge_generation');
  const records=readNbt(fs.readFileSync(path.join(data,'expedition_bridge.dat'))).data.Portals;
  const runs=path.join(world,'expedition_reports'),reports=new Map();
  for(const name of fs.readdirSync(runs).filter(n=>/^wda-build-.*\.json$/.test(n))) {
    // Java writes signed 64-bit seeds as decimal numbers. Avoid JS Number rounding.
    const r=JSON.parse(fs.readFileSync(path.join(runs,name),'utf8'),(key,value,ctx)=>{
      if(key!=='seed')return value;
      if(typeof value==='string')return value;
      if(ctx?.source)return ctx.source;
      assert(Number.isSafeInteger(value),'A Node version with JSON source text is required for long seeds');
      return String(value);
    });
    if(r.state!=='READY'||!targets.includes(r.structure))continue;
    const k=r.portal.replaceAll('-','');
    assert(!reports.has(k),'Ambiguous READY reports');
    reports.set(k,r);
  }
  const containers=containerReader(openJar('DungeonsArise-'));
  const region=path.join(world,'dimensions','dimdoors','dungeon_pockets','region');
  const excludedSites={extra:0,changed:0,noTable:0,missing:0,repeatedSeeds:0};
  const groups=new Map(), seen=new Set(), pockets=new Set(), counts={notReady:0,unmatched:0,partial:0,verified:0};
  for(const file of fs.readdirSync(dir).filter(s=>s.endsWith('.nbt'))) {
    const m=readNbt(fs.readFileSync(path.join(dir,file))), structure=m.StructureStart.id;
    if(!targets.includes(structure))continue;
    const k=uuid(m.Portal), matches=records.filter(p=>uuid(p.Id)===k);
    if(matches.length!==1||matches[0].Destination?.Pocket!==m.PortalRecord.Destination.Pocket){counts.unmatched++;continue;}
    const p=matches[0];
    if(p.Phase!=='READY'){counts.notReady++;continue;}
    assert(!seen.has(k),'Duplicate generation record');
    seen.add(k);
    assert(!pockets.has(p.Destination.Pocket),'Two active records share one pocket');
    pockets.add(p.Destination.Pocket);
    if(!reports.has(k)){counts.unmatched++;continue;}
    validate(m,p,reports.get(k));
    const row=scan(m,containers,(x,z)=>chunk(region,x,z));
    // An opened container cannot prove what table was there. Do not impute it.
    if(row.extra+row.changed+row.noTable+row.missing+row.repeatedSeeds>0){
      counts.partial++;
      for(const key of Object.keys(excludedSites))excludedSites[key]+=row[key];
      continue;
    }
    assert.deepEqual(row.tables,row.verified);
    assert(Object.keys(row.verified).length>0,'No surviving loot tables');
    const tables=Object.fromEntries(Object.entries(row.verified).sort());
    const group=groups.get(row.shape)??{structure,pieces:m.StructureStart.Children.length,tables,tiers:[0,0,0,0,0]};
    assert.deepEqual(group.tables,tables);
    group.tiers[p.Selection.Tier-1]++;
    groups.set(row.shape,group);
    counts.verified++;
  }
  const layouts=[...groups.values()].sort((a,b)=>JSON.stringify(a).localeCompare(JSON.stringify(b),'en'));
  return {counts,excludedSites,layouts};
}
if(require.main===module) {
  assert(process.env.MOZU_L13_WORLD,'Point MOZU_L13_WORLD at a closed disposable acceptance world');
  console.log(JSON.stringify(capture(process.env.MOZU_L13_WORLD),null,2));
}
module.exports={capture,chunk,site,scan,validate};
