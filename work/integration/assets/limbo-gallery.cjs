'use strict';
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {paint}=require('./limbo-turntable.cjs');
function catalog(markdown){
  const entries=[];
  let section,detail;
  for(const line of markdown.split(/\r?\n/)){
    if(line.startsWith('## ')){section=line.slice(3);detail=null;continue;}
    if(line.startsWith('<a ') || line==='---'){detail=null;continue;}
    const title=/^### ([A-F]\d+) · (.+)$/.exec(line);
    if(title){
      detail=entries.find(n=>n.id===title[1]);
      assert(detail && detail.name===title[2] && !detail.story.length,'Unmatched heading '+title[1]);
      continue;
    }
    if(detail && line.trim()){detail.story.push(line);continue;}
    const row=/^\|\[([A-F]\d+)\]\(#entry-([a-f]\d+)\)\|([^|]+)\|([^|]+)\|$/.exec(line);
    if(!row)continue;
    const [,id,anchor,name,note]=row;
    assert(section && section.startsWith(id[0]) && anchor===id.toLowerCase());
    assert(markdown.includes('<a id="entry-'+anchor+'"></a>'));
    entries.push({section,id,name,note,story:[]});
  }
  assert.equal(entries.length,new Set(entries.map(x=>x.id)).size);
  for(const e of entries)assert(e.story.length>=2,'Missing description '+e.id);
  return entries;
}
const views={
  A1:{'展翅':'MOTH0'},A2:{'摇铃':'HART0'},A3:{'显形':'GUEST0'},
  A4:{'抬手':'KNOCK0','敲门':'KNOCK1'},
  A5:{'覆面':'MIRROR0','分开':'MIRROR1','摘面':'MIRROR2','露眼':'MIRROR3'},
  A6:{'前兆':'FX_OMEN1','左':'BORROWER0','中':'BORROWER1','右':'BORROWER2','奇遇':'FX_PORTENT1','将隐':'FX_PORTENT3','垂线':'FX_THREAD1'},
  A7:{'初校':'IN_READER0','折页':'IN_READER1','终审':'IN_ECHO2','逆读':'IN_SEAL2','落笔':'STRIKE3','镜影':'REFLECTION0',
    '反击':'FX_PARRY0','截墨':'FX_CUT0','掩护队友':'FX_PARRY1','受援':'FX_COVER0',
    '举盾':'FX_BLOCK0','闪避':'FX_EVADE0','守印':'FX_STAMP0','受击':'FX_HIT0',
    '合卷':'FX_CLOSE0','金印':'FX_CLOSE1','陪读':'FX_CLOSE2','失败':'FX_CLOSE3'},
  B1:{'车灯':'TRAIN0','前兆':'FX_OMEN0','候车':'FX_PORTENT0','末班':'FX_PORTENT2','上方信号':'FX_SIGNAL1'},
  B2:{'站牌':'FX_LANDMARK0','初入':'FX_CANOPY0','已过两处':'FX_CANOPY2'},
  B3:{'悬钟':'FX_LANDMARK1','初入':'FX_CARILLON0','已过两处':'FX_CARILLON2'},
  B4:{'孤本':'FX_LANDMARK2','初入':'FX_LEAVES0','已过两处':'FX_LEAVES2'},
  C6:{'一晶':'FX_CRYSTAL1','两晶':'FX_CRYSTAL2'},
  D1:{'外围':'FX_HUSH0','核心':'FX_HUSH1','涨潮':'FX_HUSH2','预警':'FX_HUSH3','潮界':'FX_RIM0','临界':'FX_RIM2'},
  D2:{'外围':'FX_CINDER0','核心':'FX_CINDER1','涨潮':'FX_CINDER2','预警':'FX_CINDER3','潮界':'FX_RIM1','临界':'FX_RIM3'},
  D3:{'凝聚':'FX_TIDE0','将开':'FX_TIDE1','追猎':'FX_TIDE2','余潮':'FX_TIDE3'},
  E1:{'浅滩':'FX_SHORE0'},E2:{'浅滩':'FX_SHORE1'},E3:{'浅滩':'FX_SHORE2'},
  E7:{'收录':'FX_FOLIO0','装订':'FX_FOLIO1','星印':'FX_FOLIO2'}
};
for(const [id,subject] of Object.entries({A1:'MOTH',A2:'HART',A3:'GUEST',A4:'KNOCK',A5:'MIRROR'})){
  const last=id==='A5'?1:0;
  views[id]={'出场':'IN_'+subject+'0',...views[id],'消散':'FX_'+subject+'_OUT'+last,
    [id<'A4'?'收录':'收容']:'FX_'+subject+'_OUT'+(last+2)};
}
function build(out){
  const names=catalog(fs.readFileSync(path.join(__dirname,'../LIMBO_NAMES.md'),'utf8'));
  const raw=JSON.parse(fs.readFileSync(path.join(__dirname,'../exchange/build/limbo-poses.json'),'utf8'));
  const poses={};
  for(const [id,group] of Object.entries(views)){
    assert(names.some(r=>r.id===id));
    for(const v of Object.values(group)){
      const seq=raw[v];
      assert(seq&&seq.length>=10&&seq.length<=40,v);
      assert(seq.every(f=>f.length&&f.every(p=>p.length===13&&p.every(Number.isFinite))));
      poses[v]=seq;
    }
  }
  const page=fs.readFileSync(path.join(__dirname,'limbo-gallery.html'),'utf8')
    .replace('/* GEOMETRY */',()=>paint.toString())
    .replace('/* DATA */',()=>JSON.stringify({names,poses,views}).replaceAll('<','\\u003c'));
  fs.writeFileSync(out,page,{encoding:'utf8',flag:'wx'});
  console.log('Models',Object.keys(views).length,'views',Object.keys(poses).length,'names',names.length);
}
if(require.main===module){
  assert(process.argv[2]?.endsWith('.html'),'Pass a fresh output HTML path for the local preview');
  build(process.argv[2]);
}
module.exports={views,catalog};
