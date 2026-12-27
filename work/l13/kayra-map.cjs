'use strict';
// Survey only. No template data is bundled in the bridge.
const {archive,readNbt}=require('./audit-lib.cjs');
const fs=require('node:fs'),assert=require('node:assert/strict'),path=require('node:path'),{createHash}=require('node:crypto');
const output=path.join(__dirname,'bridge/src/main/resources/kayra-v10.json');
function survey(){
  const w=archive(path.join(__dirname,'bridge/libs/DungeonsArise-1.20.x-2.1.58-release.jar'));
  assert.equal(w.sha256,require('./audit/content-catalog-audit.json').inputs.wda.sha256);
  const files=w.names.filter(n=>/^data\/dungeons_arise\/(worldgen\/(structure|template_pool)|structures|loot_tables)\/.*keep_kayra.*\.(json|nbt)$/.test(n)).sort();
  assert.equal(files.length,19);
  const pins={},variants={},tables=new Set(),items=new Set(),ids=new Set();
  let m;
  for(const f of files){
    const bytes=w.read(f),key='dungeons_arise:'+f.slice('data/dungeons_arise/'.length);
    pins[key]=createHash('sha256').update(bytes).digest('hex');
    if(f.endsWith('.nbt')){
      const a=readNbt(bytes);
      if(f.endsWith('main_0.nbt')){m=a;continue;}
      const [c,j]=a.blocks;
      assert.deepEqual(a.size,[1,2,1]);assert.deepEqual(c.pos,[0,0,0]);assert.deepEqual(j.pos,[0,1,0]);
      assert(a.palette[j.state].Properties.orientation.startsWith('down_'));
      assert.equal(j.nbt.final_state,'minecraft:structure_void');
      const {entity:e,custom_spawn_rules:rules}=c.nbt.SpawnData;
      assert(rules&&c.nbt.SpawnPotentials.length<=1);
      for(const next of c.nbt.SpawnPotentials){
        assert.equal(next.data.entity.id,e.id);
        assert.equal(next.data.entity.Passengers?.[0]?.id,e.Passengers?.[0]?.id);
      }
      assert(!e.Passengers||e.Passengers.length===1&&!e.Passengers[0].Passengers);
      variants[key.replace('structures/','').slice(0,-4)]={joint:j.nbt.name,mob:e.id,rider:e.Passengers?.[0].id||''};
    }else{
      const t=JSON.parse(bytes);
      if(f.includes('loot_tables/')){
        tables.add(key.replace('loot_tables/','').slice(0,-5));
        for(const p of t.pools)for(const e of p.entries)if(e.type==='minecraft:item')items.add(e.name);
      }else if(f.includes('template_pool/')){
        for(const {element:e,weight} of t.elements){
          assert.equal(e.element_type,'minecraft:single_pool_element');assert.equal(e.processors,'minecraft:empty');
          assert.equal(e.projection,'rigid');assert.equal(weight,1);ids.add(e.location);
        }
      }else{
        assert.equal(t.type,'dungeons_arise:generic_structures');assert.equal(t.start_height.absolute,54);
        assert.equal(t.start_pool,'dungeons_arise:keep_kayra/keep_kayra_start');assert.equal(t.max_distance_from_center,114);
        assert.equal(t.size,7);assert(!t.use_expansion_hack&&!t.project_start_to_heightmap);
      }
    }
  }
  assert.deepEqual(ids,new Set(['dungeons_arise:keep_kayra/keep_kayra_main_0',...Object.keys(variants)]));
  assert.deepEqual(m.size,[163,250,163]);assert.equal(m.blocks.length,1236233);
  const id=b=>m.palette[b.state].Name.slice(10);
  const boxes=[],fixtures=[],sockets=[],stock={},paintings=[],inert=[],cells=[],charged=new Set([
    'bookshelf','diamond_block','netherite_block','gold_block','raw_gold_block','raw_iron_block','emerald_block','lapis_block',
    'deepslate_diamond_ore','nether_gold_ore','coal_block','deepslate_coal_ore','bone_block','waxed_copper_block','magma_block'
  ]);
  // Reproduce the 512-world V sample (rotation NONE, low corner 14,14 modulo 16).
  // Count capacity hints, not heap bytes or gameplay duration.
  const buckets=new Uint32Array(144);
  const leading=new Uint32Array(144);
  const special=new Set(['water','lava','bubble_column','structure_void','structure_block','jigsaw']);
  let oldSensors=0;
  const fluids={water:0,lava:0,bubble_column:0,waterlogged:0};
  for(const b of m.blocks){
    const v=b.nbt,s=id(b);
    const x=(14+b.pos[0])>>4,z=(14+b.pos[2])>>4;
    assert.ok(x>=0&&x<12&&z>=0&&z<12);
    // Raw NBT order model only. Runtime DFU, palette sorting and block
    // interfaces belong to the game; the actual split counts are in v4.
    const idx=z*12+x;
    if(leading[idx]===buckets[idx]&&!v&&m.palette[b.state].Properties?.waterlogged==null&&!special.has(s))
      leading[idx]++;
    buckets[idx]++;
    if(s==='sculk_sensor'&&v?.listener){
      assert.deepEqual(b.pos,[94,40,93]);assert.equal(v.id,'minecraft:sculk_sensor');
      const l=v.listener;
      assert.equal(l.selector,undefined);assert.equal(l.event_delay,0);assert.equal(l.range,8);
      assert.equal(l.source.type,'minecraft:block');assert.deepEqual(l.source.pos,[-242,-20,603]);
      assert.equal(Math.fround(l.event_distance),Math.fround(4.976655));
      oldSensors++;
    }
    if(s==='water'||s==='lava'||s==='bubble_column')fluids[s]++;
    if(m.palette[b.state].Properties?.waterlogged==='true')fluids.waterlogged++;
    if(charged.has(s))(stock[s]??=[]).push(b.pos);
    if(!v)continue;
    if(v.LootTable){
      assert.equal(s,'chest');assert(tables.has(v.LootTable));
      boxes.push([...b.pos,v.LootTable,m.palette[b.state].Properties.type]);
    }
    if(v.Items?.length){
      assert.equal(v.Items.length,s==='barrel'?27:9);assert(['dispenser','barrel'].includes(s));
      const potions=[];
      for(const i of v.Items){
        assert.equal(i.Count,1);assert.equal(i.id,'minecraft:splash_potion');
        assert.deepEqual(Object.keys(i.tag),['Potion']);potions[i.Slot]=i.tag.Potion;
      }
      assert.equal(potions.filter(Boolean).length,v.Items.length);
      fixtures.push([...b.pos,s,potions]);
    }
    if(v.pool){
      assert.equal(v.pool,'dungeons_arise:keep_kayra/keep_kayra_spawners');assert.equal(v.final_state,'minecraft:air');
      const o=m.palette[b.state].Properties.orientation;
      if(o.startsWith('up_')){
        assert(Object.values(variants).some(a=>a.joint===v.target));
        sockets.push([...b.pos,v.target]);
      }else{assert.equal(o,'south_up');inert.push(b.pos);}
    }
  }
  assert.deepEqual(inert,[[90,59,141]]);assert.equal(sockets.length,168);
  assert.equal(boxes.length,84);assert.equal(fixtures.length,17);
  for(const e of m.entities){
    if(e.nbt.id==='minecraft:painting')paintings.push([...e.blockPos,...e.pos]);
    else assert.equal(e.nbt.id,'minecraft:frog');
  }
  assert.equal(paintings.length,20);assert.equal(m.entities.length,44);
  const side=163, layer=side*side, index=(x,y,z)=>x+side*z+layer*y,point=i=>[i%side,Math.floor(i/layer),Math.floor(i/side)%side],grid=new Uint16Array(250*layer),tags=['air','stone','ladder','glass_wall','closed'],types=m.palette.map(p=>p.Name.slice(10)),blocks=[...tags,...types],pass=s=>/^(air|ladder|wall_torch|torch|short_grass|grass|fern|vine|tall_grass|.+_carpet|.+_sign|.+_banner|.+_button|.+_door|light|chain0)$/.test(s),good=s=>/^(?:.*(?:planks|_wood|_log|_bricks|_concrete|_tiles|_terracotta|_wool|_pillar|_hyphae|_slab|_stairs)|stone|cobblestone|shroomlight|packed_mud|sandstone|cut_sandstone|smooth_sandstone|bricks|polished_basalt|terracotta|dirt|moss_block|grass_block|deepslate|polished_deepslate|smooth_quartz|smooth_stone|blackstone|bookshelf|quartz_bricks)$/.test(s);
  grid.fill(1,0,12*layer);for(const b of m.blocks)grid[index(...b.pos)]=b.state+tags.length;
  const at=i=>blocks[grid[i]],free=blocks.map(pass),support=blocks.map(good),floor=i=>support[grid[i-layer]]&&free[grid[i]]&&free[grid[i+layer]],safe=i=>floor(i)||at(i)==='ladder'&&free[grid[i+layer]],dirs=[1,-1,side,-side];
  const area=new Int32Array(grid.length), comps=[];
  function walk(start,k){
   let q=[start],lo=250,hi=0;area[start]=k;
   for(let i of q){let [,y]=point(i);lo=Math.min(lo,y);hi=Math.max(hi,y);for(let d of dirs)for(let h of [-layer,0,layer]){const j=i+d+h;if(area[j]||!safe(j)||Math.abs(j%side-i%side)>1||Math.abs(Math.floor(j/side)%side-Math.floor(i/side)%side)>1||h>0&&!free[grid[i+layer*2]]||h<0&&!free[grid[j+layer*2]])continue;area[j]=k;q.push(j)}
   if(at(i)==='ladder')for(let j of [i+layer,i-layer])if(!area[j]&&safe(j)){area[j]=k;q.push(j)}
   }
   return {k,q,lo,hi};
  }
  function discover(){area.fill(0);comps.length=0;for(let i=12*layer;i<grid.length;i++)if(!area[i]&&safe(i))comps.push(walk(i,comps.length+1));comps.sort((a,b)=>b.q.length-a.q.length)}
  function near([x,y,z]){let a=new Set();for(let i=-2;i<=2;i++)for(let j=-2;j<=2;j++)for(let k=-1;k<=1;k++){let v=area[index(x+i,y+k,z+j)];if(v&&Math.abs(i)+Math.abs(j)<=2)a.add(v)}return a}
  const flat=i=>/planks|polished_deepslate|^stone$|_bricks|_concrete|_wood|_log|_terracotta|^packed_mud$|^deepslate$|^smooth_sandstone$|^cut_sandstone$/.test(at(i-layer))&&at(i)==='air'&&at(i+layer)==='air'&&at(i+2*layer)==='air';
  function pads(k){return comps.find(c=>c.k===k).q.filter(i=>[-1,0,1].every(a=>[-side,0,side].every(b=>flat(i+a+b)))).map(point)}
  const doors=[[81,12,69],[81,51,62],[81,109,58],[66,179,48]];
  const shafts=[[89,13,65,-1],[89,13,97,1],[55,51,36,1],[55,51,126,-1]];
  const used=new Set();
  function put(i,role){
    const p=point(i);assert(!used.has(i),'duplicate '+p);used.add(i);
    const s=at(i);
    if(role==='support')assert(good(s)&&!/_stairs|_slab|bookshelf/.test(s),s+' at '+p);
    else assert.equal(s,'air',role+' at '+p);
    cells.push([...p,role]);
    if(role.startsWith('ladder'))grid[i]=2;
    else if(role!=='support'&&role!=='air')grid[i]=role==='floor'?1:3;
  }
  for(const [x,y,z,d] of shafts){
    const base=index(x,y,z),front=d*side;
    put(base-layer,at(base-layer)==='air'?'floor':'support');
    for(let h=0;h<=40;h++){
      const i=base+h*layer;
      for(const a of dirs){
        if(a===front&&(h<2||h>=39)){put(i+a,'air');continue;}
        put(i+a,at(i+a)!=='air'?'support':a===-front?h%6?'back':'light':'wall');
      }
    }
    for(let h=0;h<=40;h++)put(base+h*layer,d===1?'ladder_south':'ladder_north');
  }
  for(const p of doors){
    const i=index(...p);
    for(let x=-1;x<=1;x++)for(let z=-1;z<=1;z++)for(let y=-1;y<=2;y++)
      put(i+x+z*side+y*layer,y===-1?'support':'air');
    grid[i]=4;grid[i+layer]=4;
  }
  discover();
  const main=area[index(...doors[0])+1];
  const routes=doors.map(p=>dirs.filter(d=>area[index(...p)+d]===main).length);
  assert(main&&routes.every(Boolean),'disconnected gates '+routes);
  const centers=pads(main),spaced=(p,q,r)=>p.some((v,i)=>Math.abs(v-q[i])>=r);
  const groups=[];
  for(const y of [179,51,90,109,147,12,170,67,128,158,51,90]){
    const sites=centers.filter(p=>p[1]===y&&doors.every(q=>spaced(p,q,10))
      &&shafts.every(q=>Math.abs(p[0]-q[0])>5||Math.abs(p[2]-q[2])>5)
      &&groups.every(g=>g.every(q=>spaced(p,q,14))));
    const picked=[];
    for(const p of sites)if(picked.every(q=>spaced(p,q,4))){picked.push(p);if(picked.length===6)break;}
    if(picked.length)groups.push(picked);
  }
  const data={pins,variants,sockets,inert,boxes,fixtures,paintings,doors,shafts,cells,groups,items:[...items].sort(),
    stock:Object.fromEntries(Object.entries(stock).map(([k,v])=>[k,{count:v.length,first:v.slice(0,16)}]))};
  const unconfirmed=boxes.filter(b=>!near(b).has(main)).map(b=>b.slice(0,3));
  const scratch={visits:buckets.length,before:m.blocks.length*buckets.length,
    after:buckets.reduce((a,b)=>a+b,0),max:Math.max(...buckets),oldSensors};
  const tail=buckets.slice();
  let calls=0,dry=0;
  for(let i=0;i<tail.length;i++){
    let available=leading[i];
    while(available>=1024&&tail[i]>4096){
      const n=Math.min(3072,available);
      calls++;dry+=n;available-=n;tail[i]-=n;
    }
  }
  const rawOrder={calls,dry,tail:tail.reduce((a,b)=>a+b,0),maxTail:Math.max(...tail),
    splitChunks:tail.filter((n,i)=>n<buckets[i]).length};
  return {data,routes,fluids,unconfirmed,scratch,rawOrder,component:comps.find(c=>c.k===main).q.length,nearby:boxes.filter(b=>near(b).has(main)).length};
}
if(require.main===module){
  const {data,...report}=survey();console.log(report,data.groups.map(g=>[g[0][1],g.length]),data.cells.length);
  fs.writeFileSync(output,JSON.stringify(data,null,2).replace(/\[\s+(\d+,\s+){2}[^\[\]]+?\]/g,s=>s.replace(/\s+/g,''))+'\n');
}
module.exports={survey,output};
