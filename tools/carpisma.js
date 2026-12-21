// minecraft-data 1.16.1 carpisma sekillerinden kaynak dosyasi uretir (1.17+ surumlerde Bukkit API kullanilir)
// Kullanim: node carpisma.js <minecraft-data/data/pc/1.16.1> <cikti>
const fs=require('fs'),dir=process.argv[2];
const s=JSON.parse(fs.readFileSync(dir+'/blockCollisionShapes.json')),b=JSON.parse(fs.readFileSync(dir+'/blocks.json'));
const ids=new Map(),shapes=[],lines=[];
const sid=n=>{const k=JSON.stringify(s.shapes[n]);if(!ids.has(k)){ids.set(k,shapes.length);shapes.push(s.shapes[n].map(x=>x.join(',')).join(';'))}return ids.get(k)};
sid(0);sid(1);
for(const x of b){const v=s.blocks[x.name];if(v===0||v===1||v===undefined)continue;
 const arr=Array.isArray(v)?v:[v];
 const props=arr.length>1?x.states.map(p=>p.name+'='+(p.type==='bool'?'true|false':(p.values||[...Array(p.num_values).keys()]).join('|'))).join(';'):'';
 // Sekiller 1.16.2+ durumlariyla cikarilmis: eksik ozellikler elle tamamlanir
 const fix={chain:'axis=x|y|z;waterlogged=true|false',lantern:'hanging=true|false;waterlogged=true|false',soul_lantern:'hanging=true|false;waterlogged=true|false'}[x.name];
 let rle=[],i=0;while(i<arr.length){let j=i;while(j<arr.length&&arr[j]===arr[i])j++;rle.push(sid(arr[i])+(j-i>1?'*'+(j-i):''));i=j}
 lines.push('B '+x.name+' '+(fix||props||'-')+' '+rle.join(','))}
fs.writeFileSync(process.argv[3],shapes.map((x,i)=>'S '+(x||'-')).join('\n')+'\n'+lines.join('\n')+'\n');
