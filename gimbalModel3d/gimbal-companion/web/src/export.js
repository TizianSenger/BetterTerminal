// Exportiert die Figur mit allen Animationen als GLB. Läuft im Browser: await exportGLB() -> base64
import * as T from 'three';
import {GLTFExporter} from 'three/examples/jsm/exporters/GLTFExporter.js';
import {mergeGeometries} from 'three/examples/jsm/utils/BufferGeometryUtils.js';
import {makeBot,STATES,LOOP} from './bot.js';
const FPS=20;
function merge(group,keep){for(const c of[...group.children])if(!c.isMesh)merge(c,keep);
 const by=new Map();for(const c of group.children)if(c.isMesh&&!keep.has(c)){by.has(c.material)||by.set(c.material,[]);by.get(c.material).push(c)}
 for(const[m,l]of by){const g=mergeGeometries(l.map(c=>{c.updateMatrix();const q=c.geometry.clone().applyMatrix4(c.matrix);for(const k in q.attributes)if(!['position','normal'].includes(k))q.deleteAttribute(k);return q.index?q.toNonIndexed():q}));
  if(!g)throw Error('merge');l.forEach(c=>group.remove(c));const o=new T.Mesh(g,m);o.name=group.name+'_'+by.size+'_'+[...by.keys()].indexOf(m);group.add(o)}}
export async function exportGLB(){
 const b=makeBot(),{root,head,inner,outer,wheel,hands,scr,bulb,leds,cv}=b;
 const parts=[root,head,inner,outer,wheel,...hands],faces=new Map(),rec={};
 for(const s of STATES){const n=LOOP[s]*FPS,r=rec[s]={t:[],p:parts.map(()=>[]),q:parts.map(()=>[]),f:[]};const last=parts.map(()=>null);
  for(let i=0;i<=n;i++){b.update(s,(i%n)/FPS);r.t.push(i/FPS);
   parts.forEach((o,j)=>{r.p[j].push(...o.position.toArray());const q=o.quaternion.clone();if(last[j]&&last[j].dot(q)<0)q.set(-q.x,-q.y,-q.z,-q.w);last[j]=q;r.q[j].push(...q.toArray())});
   if(i%(s==='sleep'?10:1)===0||!r.f.length){const u=cv.toDataURL();if(!faces.has(u)){const c=document.createElement('canvas');c.width=352;c.height=256;c.getContext('2d').drawImage(cv,0,0,352,256);faces.set(u,c)}r.f.push(u)}else r.f.push(r.f.at(-1))}}
 const keys=[...faces.keys()],fm=keys.map((u,i)=>{const tx=new T.CanvasTexture(faces.get(u));tx.colorSpace=T.SRGBColorSpace;
  const m=new T.Mesh(scr.geometry,new T.MeshStandardMaterial({name:'Gesicht'+i,color:0x06080b,roughness:.22,emissive:0xffffff,emissiveMap:tx}));m.name='Gesicht'+i;return m});
 b.update('idle',0);head.remove(scr);fm.forEach((m,i)=>{m.scale.setScalar(i?1e-4:1);head.add(m)});
 merge(root,new Set([...fm,bulb,...leds]));
 const clips=STATES.map(s=>{const r=rec[s],tr=[];parts.forEach((o,j)=>{tr.push(new T.VectorKeyframeTrack(o.name+'.position',r.t,r.p[j]),new T.QuaternionKeyframeTrack(o.name+'.quaternion',r.t,r.q[j]))});
  fm.forEach((m,i)=>{const v=r.f.map(u=>u===keys[i]?1:1e-4),t=[],w=[];v.forEach((x,k)=>{if(!k||x!==v[k-1]||k===v.length-1){t.push(r.t[k]);w.push(x,x,x)}});tr.push(new T.VectorKeyframeTrack(m.name+'.scale',t,w,T.InterpolateDiscrete))});
  return new T.AnimationClip(s,LOOP[s],tr)});
 const buf=await new GLTFExporter().parseAsync(root,{binary:true,animations:clips,onlyVisible:false});
 let o='';const a=new Uint8Array(buf);for(let i=0;i<a.length;i+=32768)o+=String.fromCharCode(...a.subarray(i,i+32768));return btoa(o)}
