// 建筑迁入口袋后的刷怪笼兼容方案：只读复用原审查清单与验证工具，逐笼给出
// 最小作用范围的自定义生成规则补丁建议，不写游戏运行逻辑、不全局放行。
// 运行：MOZU_BIC_JAR=… [MOZU_APO_JAR=…] [MOZU_DD_JAR=…] node work/l13/structure-spawn-compat/audit-structure-spawn-compat.cjs [--write]
// 不带 --write 时与已提交 structure-spawn-compat.json 逐字段比对。
'use strict';
const fs=require('node:fs');
const path=require('node:path');
const assert=require('node:assert/strict');
const {archive,readNbt}=require('../audit-lib.cjs');
const prev=require('../structure-spawn-review/audit-structure-spawn.cjs');
const verify=require('../structure-spawn-review/verify-spawner-paths.cjs');

const REPORT=path.join(__dirname,'structure-spawn-compat.json');

// ---------- 原版笼生轮换模型（锁定的 1.20.1 字节码，经 verifyForge 校验） ----------
// load: Delay→spawnDelay；SpawnData→nextSpawnData（当前项）；再读 SpawnPotentials。
// serverTick: Delay==-1 时先 delay()（会重抽候选）；Delay=0（BiC 模板）直接以当前项尝试。
// 重置仅由 成功一批 / 附近同类达上限 / 实体类型缺失 触发；仅谓词失败不重置。
// delay(): spawnPotentials 加权重抽 → setNextSpawnData。
const ROTATION_MODEL={
  load:['Delay→spawnDelay','SpawnData→nextSpawnData(当前项)','SpawnPotentials→候选池'],
  firstBatch:'BiC 模板 Delay=0 → 首次尝试=当前项；Delay=-1 才先重抽候选',
  resetTriggers:['成功一批(flag)','附近同类≥MaxNearbyEntities','实体类型缺失'],
  noResetOn:'放置谓词反复失败（不调用 delay）',
  poolDraw:'delay() 按 SpawnPotentials 加权重抽，空池保留当前项',
};

// ---------- 候选格光照（三维 BFS 上界：非不透明方块按透光计） ----------
const TRANSPARENT=/air|glass|iron_bars|chain|ladder|fence|stairs|slab|carpet|torch|lantern|button|pressure_plate|trapdoor|leaves|cobweb|vine|flower|sapling|skull|head|wall|candle|tulip|rose|fern|grass$|sign|gate|pane|rod|scaffolding|glow|berry|mushroom|wart|banner|frame|rail|plate|pot|vase|crop|wheat|stem|bush|shroom|debris|chain$/;
function cageLight(data,pos){
  const grid=new Map(data.blocks.map(b=>[b.pos.join(','),data.palette[b.state].Name]));
  const lights=data.blocks.filter(b=>/lantern/.test(data.palette[b.state].Name)).map(b=>b.pos);
  const dist=new Map(),q=[];
  for(const [x,y,z] of lights){dist.set([x,y,z].join(','),15);q.push([x,y,z,15]);}
  while(q.length){
    const [x,y,z,l]=q.shift();if(l<=1)continue;
    for(const [dx,dy,dz] of [[1,0,0],[-1,0,0],[0,1,0],[0,-1,0],[0,0,1],[0,0,-1]]){
      const nx=x+dx,ny=y+dy,nz=z+dz;
      if(nx<0||ny<0||nz<0||nx>=data.size[0]||ny>=data.size[1]||nz>=data.size[2])continue;
      const k=[nx,ny,nz].join(',');
      if(dist.has(k))continue;
      const nm=grid.get(k)??'minecraft:air';
      if(nm!=='minecraft:air'&&!TRANSPARENT.test(nm))continue;
      dist.set(k,l-1);q.push([nx,ny,nz,l-1]);
    }
  }
  let blockOver4=0,blockOver0=0,openToSky=0;
  for(let dx=-3;dx<=3;dx++)for(let dz=-3;dz<=3;dz++){
    const l=dist.get([pos[0]+dx,pos[1],pos[2]+dz].join(','))??0;
    if(l>4)blockOver4++;
    if(l>0)blockOver0++;
    let open=true;
    for(let y=pos[1]+1;y<data.size[1];y++){
      const nm=grid.get([pos[0]+dx,y,pos[2]+dz].join(','));
      if(nm!==undefined&&nm!=='minecraft:air'){open=false;break;}
      if(nm===undefined)break;
    }
    if(open)openToSky++;
  }
  return {blockOver4,blockOver0,openToSky,total:49,lanterns:lights};
}

// ---------- 补丁规格校验（纯逻辑，反例测试复用） ----------
// 政策：block 0..0、sky 0..4（口袋固定白昼下与原始谓词的可通过集合一致且不更宽）。
// 禁止：not_despawn/常驻变体、候选表改写（顶笼除外仅写当前项）、全局放行字段、越界光照。
const POLICY_RANGES={
  block_light_limit:{min_inclusive:0,max_inclusive:0},
  sky_light_limit:{min_inclusive:0,max_inclusive:4},
};
function validatePatch(spec){
  const errors=[];
  const r=spec?.customSpawnRules;
  if(!spec||spec.kind!=='custom_spawn_rules_on_spawn_data')errors.push('kind 必须是 custom_spawn_rules_on_spawn_data');
  if(!r)errors.push('缺少 customSpawnRules');
  else {
    for(const k of ['block_light_limit','sky_light_limit']){
      const x=r[k];
      if(!x||!Number.isInteger(x.min_inclusive)||!Number.isInteger(x.max_inclusive)){errors.push(k+' 区间缺失或非整数');continue;}
      if(x.min_inclusive<0||x.max_inclusive>15)errors.push(k+' 越界 0..15');
      if(x.min_inclusive>x.max_inclusive)errors.push(k+' min>max');
    }
    if(r.sky_light_limit.max_inclusive>POLICY_RANGES.sky_light_limit.max_inclusive)errors.push('sky 上限超过政策 4');
    if(r.block_light_limit.max_inclusive>POLICY_RANGES.block_light_limit.max_inclusive)errors.push('block 上限超过政策 0');
  }
  if(spec.entity&&/_not_despawn|_notdespawn|_minion|controlled_/i.test(spec.entity))
    errors.push('禁止使用常驻/仆从/受控变体（累积风险）');
  if(spec.global||spec.dimension||spec.biome||spec.allowAll)errors.push('禁止全局放行或维度/群系级字段');
  if(spec.patchPotentials)errors.push('禁止改写候选表（顶笼只写当前项）');
  if(!spec.contentMatch)errors.push('缺少补丁前内容核对守卫（contentMatch）');
  return errors;
}

// ---------- 目标笼与政策 ----------
const TARGETS=[
  {
    structure:'mound_of_hounds',file:'data/born_in_chaos_v1/structures/mound_of_hounds.nbt',pos:[2,0,3],
    recommend:'custom_spawn_rules',
    approaches:{
      A:{feasible:false,note:'谓词要求维度==主世界；无法按实例适配维度，除非全局改谓词（违反最小范围）'},
      B1:{feasible:false,note:'唯一可用变体 dread_hound_not_despawn 不随距离消失→累积；违背保留普通猎犬与正常消失'},
      B2:{feasible:true,note:'当前项加 custom_spawn_rules：保留普通猎犬、原版距离消失与亮度语义'},
      C:{feasible:true,fallback:true,note:'保留原笼+有限遭遇需要 dread_hound 先过预算实体审查；失去可再生笼'},
    },
    entity:'born_in_chaos_v1:dread_hound',patchPotentials:false,
    loot:'monster_skin / monster_flesh / gnawed_bones（低阶材料，无进度关键物）',
    inGame:['笼生普通猎犬实际出怪','远离后按原版距离消失（32/128 规则）','重载后规则保留','神化 tile 读取自定义规则','DREADHOUNDSPAWN 不再门控该笼（记录偏差）'],
  },
  {
    structure:'lookout_tower',file:'data/born_in_chaos_v1/structures/lookout_tower.nbt',pos:[4,10,4],
    recommend:'custom_spawn_rules',
    approaches:{
      A:{feasible:false,note:'非主世界分支仅允许灵魂沙峡谷；改岛群系会破坏桥接名册注入目标 dangerous_black_void 并引入下界群系环境'},
      B1:{feasible:false,note:'无同内容非消失变体；换恼鬼/蜘蛛改变建筑内容'},
      B2:{feasible:true,note:'当前项加 custom_spawn_rules；黑暗候选格出怪（塔内灯笼照亮部分候选格，自动折减）'},
      C:{feasible:true,fallback:true,note:'有限遭遇需先过 P2 不安之魂生产审查（当前隔离中）'},
    },
    entity:'born_in_chaos_v1:restless_spirit',patchPotentials:false,
    loot:'chain + ethereal_spirit（中阶材料，标注刷取面）',
    inGame:['笼生不安之魂','永久白昼下白昼退场被 P2 守卫抑制（SpiritVanishGuardMixin，待实机）','距离消失','灯笼照亮区域的折减'],
  },
  {
    structure:'lookout_tower',file:'data/born_in_chaos_v1/structures/lookout_tower.nbt',pos:[3,31,6],
    recommend:'custom_spawn_rules_current_only',
    approaches:{
      A:{feasible:false,note:'同底笼：灵魂沙峡谷分支不可按实例适配'},
      B1:{feasible:false,note:'把当前项换成恼鬼会丢不安之魂；不换则停在被拒的当前项（谓词失败不重置，字节码已核实）'},
      B2:{feasible:true,note:'只给当前项加 custom_spawn_rules：首批（Delay=0）出不安之魂→成功后重置→恼鬼按原版黑暗规则参与；候选表不动'},
      C:{feasible:true,fallback:true,note:'同底笼；有限遭遇需 P2 审查'},
    },
    entity:'born_in_chaos_v1:restless_spirit',patchPotentials:false,
    loot:'chain + ethereal_spirit',
    inGame:['首批确为不安之魂（Delay=0 语义）','成功后重置换恼鬼','恼鬼按黑暗规则在开窗区域折减','重载后当前项规则保留'],
  },
  {
    structure:'dark_tower',file:'data/born_in_chaos_v1/structures/dark_tower.nbt',pos:[14,2,12],
    recommend:'custom_spawn_rules',
    approaches:{
      A:{feasible:false,note:'非主世界回退含 plains；改岛群系破坏名册注入目标与自然补刷假设'},
      B1:{feasible:false,note:'baby_skeleton_minion 是受管仆从 ID（共享额度），不能放笼；ControlledBabySkeleton 非同内容'},
      B2:{feasible:true,note:'当前项加 custom_spawn_rules；塔内全封闭无光源（0/49 亮、0/49 露天）→干净出怪'},
      C:{feasible:true,fallback:true,note:'塔已有预算+首领召唤链，可接受笼不产怪；B2 仅恢复内容对等'},
    },
    entity:'born_in_chaos_v1:baby_skeleton',patchPotentials:false,
    loot:'无掉落表（零刷取风险）',
    inGame:['笼生幼年骷髅（与受管仆从 ID 不同，额度无关）','黑暗室内出怪率','重载后规则保留'],
  },
  {
    structure:'dark_tower',file:'data/born_in_chaos_v1/structures/dark_tower.nbt',pos:[6,9,8],
    recommend:'custom_spawn_rules',
    approaches:{
      A:{feasible:false,note:'同幼年骷髅：plains 回退不可按实例适配'},
      B1:{feasible:false,note:'无同内容变体'},
      B2:{feasible:true,note:'当前项加 custom_spawn_rules；塔内全封闭黑暗→干净出怪'},
      C:{feasible:true,fallback:true,note:'同上'},
    },
    entity:'born_in_chaos_v1:decrepit_skeleton',patchPotentials:false,
    loot:'bone + shattered_skull（低阶，刷取风险低）',
    inGame:['笼生衰朽骷髅','重载后规则保留'],
  },
];

function buildPatch(t){
  return {
    kind:'custom_spawn_rules_on_spawn_data',
    scope:['single_cage','generating_instance','first_generation_only'],
    entity:t.entity,
    contentMatch:{structure:t.structure,pos:t.pos,expectCurrent:t.entity,expectPotentials:t.pos[1]===31?['minecraft:vex']:[]},
    customSpawnRules:POLICY_RANGES,
    patchPotentials:false,
    global:null,dimension:null,biome:null,allowAll:null,
    guards:['content_match_before_patch','skip_if_custom_rules_present','skip_if_ignore_flags_present','no_reapply_on_rejoin','no_template_change','no_potentials_patch'],
  };
}

// ---------- 汇总 ----------
function scan(){
  const {mods,forge}=prev.inputs();
  const bic=pinnedJar(mods.BIC),dd=mods.DD.file&&fs.existsSync(mods.DD.file)?prev.pinned(mods.DD):null;
  const data={};
  for(const t of TARGETS)data[t.structure+'@'+t.pos.join(',')]=readNbt(bic.read(t.file));
  const cages=[];
  for(const t of TARGETS){
    const template=data[t.structure+'@'+t.pos.join(',')];
    const spawnerNbt=template.blocks.find(b=>b.pos.join(',')===t.pos.join(',')&&template.palette[b.state].Name==='minecraft:spawner')?.nbt;
    assert.ok(spawnerNbt,'Missing spawner '+t.structure+'@'+t.pos);
    const sp=prev.spawnerFacts(spawnerNbt,t.pos);
    const light=cageLight(template,t.pos);
    const patch=buildPatch(t);
    const errors=validatePatch(patch);
    assert.deepEqual(errors,[],JSON.stringify(errors));
    cages.push({
      id:t.structure+'@'+t.pos.join(','),
      structure:'born_in_chaos_v1:'+t.structure,
      pos:t.pos,
      templateFacts:{current:sp.current,customSpawnRules:sp.customSpawnRules,potentials:sp.potentials,initialDelay:sp.initialDelay},
      phases:prev.phases(sp),
      light,
      verdictWithoutPatch:prev.review(sp,prevBicEntities()).first.map(e=>({id:e.id,verdict:e.verdict})),
      approaches:t.approaches,
      recommendation:t.recommend,
      patch,
      criteria:{
        apotheosis:'ApothSpawnerTile 读档走原版 load（nextSpawnData=当前项）；SpawnerLogicExt.checkSpawnRules 优先读 SpawnData.m_186574_（自定义规则→块光/天光区间）；原件无 ignore_conditions/ignore_light；silk 等级配置搬运笼保留 tile NBT',
        moveAndDuplicate:'silk-touch 搬运保留补丁 NBT；非 silk 破坏即销毁（无复制）；搬到主世界的笼保持保守区间（不会在原始谓词不允许的位置生成）',
        accumulation:'全部使用普通实体（无持久化覆写→原版距离消失）；MaxNearbyEntities=6 是单次尝试的 AABB 检查而非总限（已核实）→ 累积由距离消失约束；不使用任何常驻变体',
        lootFarming:t.loot,
        reload:'custom_spawn_rules 是 SpawnData 编解码字段→随 tile 存档；补丁只在首次生成写入，重进不重放',
        modDenials:'自定义规则跳过 SpawnPlacements.checkSpawnRules（谓词+放置事件层），但 Forge checkSpawnPositionSpawner 仍在两条路径后触发（PositionCheck 事件+Mob.checkSpawnRules+checkSpawnObstruction，binpatched 字节码已核实）→ 其他模组保留否决权；和平检查在分支之前',
      },
      conservativeFailure:'补丁前核对内容（当前项/候选/无已有自定义规则/无神化改造标志）；任何不匹配或版本漂移→跳过补丁→笼保持原状（即现状的惰性笼），不尝试重建或重写',
      inGame:t.inGame,
    });
  }
  const verification={};
  if(mods.APO.file&&fs.existsSync(mods.APO.file)){try{verification.apotheosis=verify.verifyApotheosis(mods.APO.file);}catch(e){verification.apotheosis={error:String(e.message)}}}
  if(forge&&fs.existsSync(forge)){try{verification.forge=verify.verifyForge(forge);}catch(e){verification.forge={error:String(e.message)}}}
  else verification.forge={skipped:'MOZU_FORGE_NAMED_JAR 或既有 gradle 缓存缺少 Forge 具名包，未执行（不能据此宣称通过）'};
  try{verification.bic=verify.verifyBic(mods.BIC.file);}catch(e){verification.bic={error:String(e.message)}}
  const pocket=dd?prev.pocketFacts(dd):{skipped:'MOZU_DD_JAR 未提供，口袋环境沿用已提交审查清单'};
  return {schema:1,rotationModel:ROTATION_MODEL,pocket,verification,cages,
    policy:{ranges:POLICY_RANGES,guards:buildPatch(TARGETS[0]).guards}};
}
function pinnedJar(entry){
  return prev.pinned(entry);
}
function prevBicEntities(){
  try{return verify.verifyBic(modsPath());}catch(e){
    // verifyBic 需要 javap；不可用时回退到已提交清单的实体事实
    return Object.fromEntries(Object.entries(JSON.parse(fs.readFileSync(path.join(__dirname,'../structure-spawn-review/structure-spawn-review.json'),'utf8')).entities)
      .map(([k,v])=>[k,{...v,classFound:v.classFound!==false,id:k}]));
  }
}
function modsPath(){return prev.inputs().mods.BIC.file;}

if(require.main===module){
  const result=scan();
  if(process.argv.length===3&&process.argv[2]==='--write'){
    fs.writeFileSync(REPORT,JSON.stringify(result,null,2)+'\n');
  }else if(process.argv.length===2){
    assert.deepEqual(result,JSON.parse(fs.readFileSync(REPORT,'utf8')));
  }else throw Error('Expected no options (check) or --write');
  console.log('cages:',result.cages.length,
    '| recommendations:',result.cages.map(c=>c.id.split('@')[0]+'='+c.recommendation).join(', '),
    '| forge verify:',result.verification.forge?.predicates?'ok':JSON.stringify(result.verification.forge??{}).slice(0,80));
}
module.exports={scan,validatePatch,POLICY_RANGES,ROTATION_MODEL,cageLight,TARGETS};
