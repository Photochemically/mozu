'use strict';
const {infill,prefix}=require('./settlement-grid.cjs');
// Read completed overworld Anvil chunks only. Never edit terrain or launch the game.
const fs=require('node:fs'),path=require('node:path'),zlib=require('node:zlib'),assert=require('node:assert/strict');
const {readNbt}=require('./audit-lib.cjs');
const {execFileSync}=require('node:child_process');
function unpack(words,bits,count){
  assert.ok(bits>=1&&bits<=32);
  const stride=Math.floor(64/bits),mask=(1n<<BigInt(bits))-1n;
  assert.equal(words?.length,Math.ceil(count/stride),'bad packed array');
  const values=new Uint32Array(count);
  for(let i=0,k=0;i<words.length;i++){
    let word=BigInt.asUintN(64,BigInt(words[i]));
    for(let j=0;j<stride&&k<count;j++,k++,word>>=BigInt(bits))values[k]=Number(word&mask);
  }
  return values;
}
function surface(chunk){
  assert.equal(chunk.yPos,-4,'only 1.20.1 standard overworld heights');
  const height=unpack(chunk.Heightmaps.MOTION_BLOCKING_NO_LEAVES,9,256);
  return {y:(x,z)=>height[x+z*16]-64,block:blocks(chunk)};
}
function blocks(chunk){
  const sections=new Map();
  for(const {Y,block_states:b} of chunk.sections)if(b?.palette){
    const ids=b.palette.map(p=>p.Properties?.waterlogged==='true'?'water':p.Name==='minecraft:smooth_stone_slab'&&p.Properties?.type==='double'?'double_slab':p.Name.replace(/^minecraft:/,''));
    let blocks;
    sections.set(Y,i=>{
      if(ids.length===1)return ids[0];
      blocks??=unpack(b.data,Math.max(4,Math.ceil(Math.log2(ids.length))),4096);
      assert.ok(blocks[i]<ids.length);
      return ids[blocks[i]];
    });
  }
  return (x,y,z)=>sections.get(y>>4)?.(x+(z<<4)+((y&15)<<8))??'unknown';
}
function visit(dir,consumer,selected){
  const regions=path.join(dir,'region');
  let full=0;
  for(const name of fs.readdirSync(regions).sort()){
    const hit=/^r\.(-?\d+)\.(-?\d+)\.mca$/.exec(name);if(!hit)continue;
    const file=path.join(regions,name),stat=fs.statSync(file);
    if(!stat.size)continue; // empty region placeholder
    assert.ok(stat.size<=256*1024*1024&&stat.size>=8192,'unsupported region size');
    const bytes=fs.readFileSync(file);
    for(let i=0;i<1024;i++){
      if(selected&&!selected.has((Number(hit[1])*32+(i&31))+','+(Number(hit[2])*32+(i>>5))))continue;
      const start=bytes.readUIntBE(i*4,3)*4096,capacity=bytes[i*4+3]*4096;
      if(!start&&!capacity)continue;
      assert.ok(start>=8192&&start+capacity<=bytes.length&&capacity>0);
      const n=bytes.readUInt32BE(start);
      assert.ok(n>1&&n+4<=capacity&&bytes[start+4]===2,'unsupported chunk compression');
      const data=readNbt(zlib.inflateSync(bytes.subarray(start+5,start+4+n),{maxOutputLength:16*1024*1024}));
      if(data.Status!=='minecraft:full')continue;
      assert.equal(data.xPos,32*Number(hit[1])+(i&31));
      assert.equal(data.zPos,32*Number(hit[2])+(i>>5));
      full++;consumer(data);
    }
  }
  return full;
}

// These material signatures approximate open city ground only. The save does not
// contain LC's live building plans. Never label a roof or a mixed site as confirmed city.
const natural=new Set(['grass_block','dirt','coarse_dirt','sand','snow_block','podzol']);
const support=new Set([...natural,'stone','cobblestone','stone_bricks','cracked_stone_bricks','mossy_stone_bricks',
  'smooth_quartz','smooth_stone','double_slab','polished_andesite','gray_concrete','andesite']);
const forbidden=/water|lava|campfire|cactus|magma|powder_snow|_bed$|rail|_door|wheat|carrots|potatoes|beetroots|sapling|farmland|dirt_path|composter|grindstone|_table|stonecutter|loom|cauldron|cobweb|pressure_plate|button|redstone|berry_bush|pointed_dripstone|^fire$|soul_fire|wither_rose|campfire|_fence|_wall|iron_bars|chest|barrel|bell/;
const isAir=s=>s==='air'||s==='cave_air';
// Model the Java probe's column reuse. This does not time a server or cache mutable world state.
function meter(totals,previous=false){
  const seen=new Map();
  let height;
  return (x,y,z)=>{
    if(previous&&height!==y){height=y;seen.clear();}
    const k=x*16+z;
    if(seen.get(k)===y)totals.reused++;
    else {totals.reads++;seen.set(k,y);}
  };
}
const scan=[];
for(let dx=-2;dx<=2;dx++)for(let dz=-2;dz<=2;dz++)scan.push([dx,dz]);
const rings=[...scan].sort(([x,z],[a,b])=>Math.max(Math.abs(x),Math.abs(z))-Math.max(Math.abs(a),Math.abs(b)));
function sample(t,x,z,land,boxes,facing,strict,visitColumn,previous=false,rowMajor=previous){
  const y=t.y(x,z);
  if(land==='VILLAGE'){
    let near=false,sides=0;
    for(const [a,b,c,d,e,f] of boxes){
      const gap=Math.max(a-x,x-d,c-z,z-f);
      if(gap<=3)return 'piece';
      if(gap<=12&&y>=b-6&&y<=e+6){
        near=true;
        if(!previous&&gap<=6){
          if(Math.max(c-z,z-f)<=1)sides|=x<a?1:2;
          if(Math.max(a-x,x-d)<=1)sides|=z<c?4:8;
          if((sides&3)===3||(sides&12)===12)return 'corridor';
        }
      }
    }
    if(!near)return 'far';
  }
  if(land==='PAVING'&&Math.min(x,z,15-x,15-z)>3)return 'street';
  for(const [i,j] of rowMajor?scan:rings){
    visitColumn?.(x+i,y,z+j);
    const s=t.block(x+i,y-1,z+j),inner=Math.abs(i)<2&&Math.abs(j)<2;
    if(inner&&(!support.has(s)||land==='VILLAGE'&&!natural.has(s)))return 'support';
    if((inner||strict)&&s==='sand')return 'falling';
    if(strict&&!inner&&!support.has(s))return 'rim';
    for(let k=-1;k<=2;k++){
      const b=t.block(x+i,y+k,z+j);
      if(forbidden.test(b))return 'protected';
      const foliage=strict&&(!previous||land!=='OPEN_LIKE')&&(i||j)&&['grass','tall_grass','fern'].includes(b);
      const crossing=!previous&&land==='VILLAGE'&&(Math.abs(i)<=1||Math.abs(j)<=1);
      if(k>=0&&!isAir(b)&&!foliage&&(inner||strict&&(crossing||(facing%2?j===0:i===0))))return 'clearance';
    }
  }
  return 'pass';
}
function district(t,c){
  const refs=Object.entries(c.structures.References).filter(([,a])=>a.length);
  if(refs.some(([k])=>!k.startsWith('minecraft:village_')))return 'PROTECTED';
  if(refs.length)return 'VILLAGE';
  let paved=0,green=0;
  for(let x=0;x<16;x++)for(let z=0;z<16;z++){
    const s=t.block(x,t.y(x,z)-1,z);
    if(s==='double_slab'||s==='smooth_stone_slab')paved++;
    if(natural.has(s))green++;
  }
  if(paved>=48)return green>=64?'PARK_LIKE':'PAVING';
  return green>=128?'OPEN_LIKE':'OTHER';
}
function rolls(seed,keys,panel=0,identity=false){
  assert.ok(panel===0||panel===8||panel===32);
  if(!keys.length)return [];
  const bin=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','java'):'java';
  const args=['-Xmx384m','-cp','bridge/build/classes/java/main','tools/SettlementReplay.java',String(panel)];
  if(identity)args.push('--identity');
  const text=execFileSync(bin,args,{cwd:__dirname,windowsHide:true,encoding:'utf8',timeout:90000,
    input:seed+'\n'+keys.join('\n')+'\n',maxBuffer:32*1024*1024});
  const decode=s=>s?s.split(',').map(Number):[];
  return text.split(/\r?\n/).filter(Boolean).map(line=>{
    const [index,at,face,ticket,legacy,pads,wild,id,block,kind,tier,contentSeed,spaced]=line.split(' ');
    const row={index:+index,at,face:+face,ticket:ticket==='true',legacy:decode(legacy),pads:decode(pads)};
    if(identity)Object.assign(row,{id,block,kind,tier:+tier,contentSeed,spaced:spaced==='true'});
    assert.deepEqual(decode(wild),row.ticket?nearby(row):[],'野外扩选与 Java 不符');
    return row;
  });
}
function nearby(r){
  const center=r.legacy[0];
  return prefix(r.pads,center>>4,center&15);
}
// Counterfactual only. Probe the original and axial spots for open ground to estimate
// how much terrain could survive independently of the ticket. Never award a new draw.
function openOpportunity(t,r){
  return r.legacy.some(p=>sample(t,p>>4,p&15,'OPEN_LIKE',[],r.face,true)==='pass');
}
function villageMask(boxes){
  const rows=new Uint16Array(16);
  for(const r of [12,3])for(const [a,,c,d,,f] of boxes){
    const left=Math.max(2,a-r),right=Math.min(13,d+r);
    if(left>right)continue;
    const bits=(2<<right)-(1<<left);
    for(let z=Math.max(2,c-r);z<=Math.min(13,f+r);z++)
      rows[z]=r===12?rows[z]|bits:rows[z]&~bits;
  }
  return {empty:!rows.some(Boolean),possible:p=>!!(rows[p&15]&(1<<(p>>4)))};
}
// Compare identical draws and terrain. The first 48 ranks reproduce the
// previous settlement policy. A clipped rank never consumes a detail check.
function infillTrial(pads,mask,pass,details=28){
  let tried=0,visited=0;
  for(const pad of pads){
    if(tried>=details)return {tried,visited,capped:true,success:false};
    visited++;
    if(!mask||mask.possible(pad))tried++;
    if(pass(pad))return {tried,visited,capped:false,success:true};
  }
  return {tried,visited,capped:false,success:false};
}
function run(world,panel=0,hints=false){
  const leads=[];
  const seed=readNbt(fs.readFileSync(path.join(world,'level.dat'))).Data.WorldGenSettings.seed;
  const sites=new Map(),village=new Map(),total={};
  const full=visit(world,c=>{
    const key=c.xPos+','+c.zPos;
    const t=surface(c),kind=district(t,c);
    total[kind]=(total[kind]||0)+1;
    for(const [id,s] of Object.entries(c.structures.starts))if(id.startsWith('minecraft:village_')&&s.Children?.length){
      village.set(id+'/'+key,s.Children.map(p=>p.BB));
    }
    // Discard parsed chunk and block sections. Retain keys, not world contents.
    sites.set(key,kind);
  });
  const hits=rolls(seed,[...sites.keys()],panel),byKind={},stress={},selected=new Map();
  const openLayouts=Array.from({length:panel+1},()=>({spaced:0,tickets:0,prior:0,admitted:0}));
  for(const r of hits){
    const kind=sites.get(r.at);
    const k=(r.index?stress:byKind)[kind]??={draws:0,spaced:0,tickets:0,unknown:0,basic:0,safe:0,extended:0};
    k.draws++;if(!r.legacy.length)continue;
    k.spaced++;if(r.ticket)k.tickets++;
    if(kind==='OPEN_LIKE'){
      openLayouts[r.index].spaced++;
      if(r.ticket)openLayouts[r.index].tickets++;
    }
    if(kind==='PROTECTED'||kind==='OTHER')continue;
    if(!selected.has(r.at))selected.set(r.at,[]);
    selected.get(r.at).push(r);
  }
  visit(world,c=>{
    const key=c.xPos+','+c.zPos;
    if(!selected.has(key))return;
    const t=surface(c),kind=sites.get(key),boxes=[];
    const entry=r=>(r.index?stress:byKind)[kind];
    for(const [id,refs] of Object.entries(c.structures.References))for(const raw of refs){
      const value=BigInt(raw),dx=Number(BigInt.asIntN(32,value)),dz=Number(BigInt.asIntN(32,value>>32n));
      const pieces=village.get(id+'/'+dx+','+dz);
      if(!pieces){for(const r of selected.get(key))entry(r).unknown++;return;}
      for(const [a,b,g,d,e,f] of pieces)boxes.push([a-c.xPos*16,b,g-c.zPos*16,d-c.xPos*16,e,f-c.zPos*16]);
    }
    const mask=kind==='VILLAGE'?villageMask(boxes):null;
    for(const r of selected.get(key)){
      const k=entry(r);
      if(kind==='OPEN_LIKE'){
        const primary=openOpportunity(t,r);
        const short=primary||nearby(r).some(p=>sample(t,p>>4,p&15,kind,[],r.face,true)==='pass');
        k.safeIgnoringTicket=(k.safeIgnoringTicket??0)+Number(primary);
        k.nearIgnoringTicket=(k.nearIgnoringTicket??0)+Number(short);
        if(!r.ticket)continue;
        if(short)openLayouts[r.index].admitted++;
      }
      const isExtra=p=>infill(p,r.legacy[0]>>4,r.legacy[0]&15);
      const before=meter(k.oldColumns??={reads:0,reused:0},true);
      const oldPass=p=>sample(t,p>>4,p&15,kind,boxes,r.face,true,before,true)==='pass';
      const prior=r.legacy.some(oldPass)||kind!=='OPEN_LIKE'&&r.pads.some(p=>!isExtra(p)&&oldPass(p));
      k.previous=(k.previous??0)+Number(prior);
      if(kind==='OPEN_LIKE'&&prior)openLayouts[r.index].prior++;
      // Same permissions, candidate order and terrain, varying only the scan/cache.
      const rowMajor=meter(k.referenceColumns??={reads:0,reused:0},true);
      const visitColumn=meter(k.columns??={reads:0,reused:0});
      const pass=(p,strict)=>{
        if(strict&&mask&&p!==r.legacy[0]){
          const work=k.prefilter??={alternatives:0,sealed:0,clipped:0,kept:0};
          work.alternatives++;
          if(!mask.possible(p)){
            // In production neither of these reference checks runs for a rejected pad.
            const baseline=sample(t,p>>4,p&15,kind,boxes,r.face,true,rowMajor,false,true);
            assert.ok(['piece','far','corridor'].includes(baseline),'村庄平面筛查误删可用候选');
            if(mask.empty)work.sealed++;
            else work.clipped++;
            return false;
          }
          work.kept++;
        }
        const why=sample(t,p>>4,p&15,kind,boxes,r.face,strict,strict?visitColumn:null);
        if(strict){
          const reference=sample(t,p>>4,p&15,kind,boxes,r.face,true,rowMajor,false,true);
          assert.equal(why==='pass',reference==='pass','扫描次序改变了落点资格');
          const attempts=k.probes??={};
          attempts[why]=(attempts[why]||0)+1;
          if(why==='pass'&&hints&&r.index===0&&leads.length<96){
            leads.push({kind,x:c.xPos*16+(p>>4),z:c.zPos*16+(p&15),extra:r.pads.includes(p)});
          }
        }
        return why==='pass';
      };
      if(r.legacy.some(p=>pass(p,false)))k.basic++;
      const safe=r.legacy.some(p=>pass(p,true));
      if(safe)k.safe++;
      const open=kind==='OPEN_LIKE';
      const original=safe||(open?nearby(r):r.pads).some(p=>(open||!isExtra(p))&&pass(p,true));
      k.beforeInfill=(k.beforeInfill??0)+Number(original);
      if(original)k.extended++;
      if(!open){
        const pads=r.pads.filter(isExtra);
        const eligible=p=>!mask||mask.possible(p);
        const legacy=original||pads.slice(0,48).some(p=>{
          if(!eligible(p))return false;
          k.legacy48Details=(k.legacy48Details??0)+1;
          return sample(t,p>>4,p&15,kind,boxes,r.face,true)==='pass';
        });
        k.legacy48=(k.legacy48??0)+Number(legacy);
        if(original)continue;
        const next=infillTrial(pads,mask,p=>pass(p,true));
        const limits=k.limits??={};
        for(const limit of [20,24,28,32]){
          const trial=limit===28?next:infillTrial(pads,mask,p=>eligible(p)&&sample(t,p>>4,p&15,kind,boxes,r.face,true)==='pass',limit);
          const stats=limits[limit]??={details:0,success:0,capped:0};
          stats.details+=trial.tried;stats.success+=Number(trial.success);stats.capped+=Number(trial.capped);
          // Prefix order is shared, so any opening gained at 32 is a real loss at 28.
          if(limit>28)assert.ok(!next.success||trial.success);
          if(limit<28)assert.ok(!trial.success||next.success);
        }
        k.extraTests=(k.extraTests??0)+next.visited;
        k.extraDetails=(k.extraDetails??0)+next.tried;
        k.capped=(k.capped??0)+Number(next.capped);
        k.lost=(k.lost??0)+Number(legacy&&!next.success);
        k.gained=(k.gained??0)+Number(!legacy&&next.success);
        if(next.success)k.extended++;
      }
    }
  },selected);
  for(const [i,kind] of [byKind,stress].entries()){
    const rows=i?openLayouts.slice(1):openLayouts.slice(0,1),open=kind.OPEN_LIKE;
    for(const [name,col] of [['prior','previous'],['admitted','extended'],['tickets','tickets'],['spaced','spaced']])
      assert.equal(rows.reduce((n,r)=>n+r[name],0),open?.[col]??0,'野外布局汇总不一致');
  }
  return {full,openLayouts,draws:hits.filter(r=>!r.index).length,total,byKind,...(panel?{counterfactualLayouts:panel,stress}:{}),
    ...(hints?{leads}:{}),terrainEstimateOnly:true,runtimeAcceptancePassed:false};
}
module.exports={infillTrial,villageMask,blocks,visit,unpack,surface,meter,sample,openOpportunity,district,rolls,nearby,run};
if(require.main===module){
  const flags=process.argv.slice(3);
  assert.ok(process.argv[2]&&flags.every(x=>['--hints','--panel','--panel32'].includes(x)),
    'settlement-replay.cjs <closed disposable world folder> [--panel|--panel32] [--hints]');
  console.log(JSON.stringify(run(process.argv[2],flags.includes('--panel32')?32:flags.includes('--panel')?8:0,flags.includes('--hints')),null,2));
}
