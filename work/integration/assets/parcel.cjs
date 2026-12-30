'use strict';

// A folded parcel with a cord, two folded ends and a raised two-tone seal.
// Reference vanilla block sprites. The client resolves them through its resource pack.
const seals={
  mine:['yellow','brown',['.###.','#...#','#.#.#','#...#','.###.']],
  dive:['light_blue','blue',['..#..','..#..','.#.#.','#...#','.###.']],
  ruin:['orange','red',['..#..','..##.','#.##.','##.##','.###.']],
  path:['white','purple',['...##','..###','.##..','.#...','#....']]
};
function parcel(mode){
  const [bright,dark,stamp]=seals[mode];
  const wool=color=>'minecraft:block/'+color+'_wool';
  const textures={paper:wool('white'),fold:wool('light_gray'),cord:wool('brown'),seal:wool(dark),
    mark:wool(bright),edge:'minecraft:block/stripped_spruce_log',particle:'#paper'};
  const elements=[];
  const box=(from,to,key,sides=['up','down','north','south','east','west'])=>{
    elements.push({from,to,faces:Object.fromEntries(sides.map(d=>[d,{texture:'#'+key}]))});
  };
  box([1,4,3],[15,10,13],'edge');
  box([1.5,9.75,3.5],[14.5,11,12.5],'paper');
  box([2,10.95,5],[14,11.35,11],'fold');
  for(const x of [2,12]){
    box([x,3.9,2.9],[x+2,11.45,13.1],'paper');
    box([x+.5,3.8,2.8],[x+1.5,11.6,13.2],'cord');
  }
  box([4.5,3.85,2.85],[11.5,11.55,13.15],'seal');
  for(let z=0;z<5;z++)for(let x=0;x<5;x++)if(stamp[z][x]==='#'){
    // No coincident faces between neighboring pixels.
    box([5.5+x,11.55,5.5+z],[6.5+x,11.64,6.5+z],'mark',['up']);
    box([5.5+x,8.5-z,2.76],[6.5+x,9.5-z,2.85],'mark',['north']);
  }
  return {parent:'minecraft:block/block',textures,elements,
    display:{gui:{rotation:[37,198,0],scale:[.97,.97,.97]},ground:{translation:[0,2,0],scale:[.55,.55,.55]}}};
}
module.exports={parcel};
