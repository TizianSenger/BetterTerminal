// Exporte der Figur. Läuft im Browser (siehe export.html).
//   await exportGLB()   -> GLB mit allen Animationen, Base64
//   exportMesh()        -> Netz für FigureRenderer.java, Base64 (danach mit gzip packen: figur.bin.gz)
import * as T from 'three';
import {GLTFExporter} from 'three/examples/jsm/exporters/GLTFExporter.js';
import {makeBot,LOOP} from './bot.js';
const b64=buf=>{let o='';const a=new Uint8Array(buf);for(let i=0;i<a.length;i+=32768)o+=String.fromCharCode(...a.subarray(i,i+32768));return btoa(o)};
export function exportMesh(q=.42){const b=makeBot({q});b.update('idle',0,{x:0,y:0},0,{});b.nodes.forEach(n=>{n.position.set(0,0,0);n.rotation.set(0,0,0);n.scale.setScalar(1);n.visible=true});
 const mats=[],parts=[];b.nodes.forEach((n,ni)=>{for(const p of b.bake(n).parts){if(!mats.includes(p.material))mats.push(p.material);parts.push({...p,ni,mi:mats.indexOf(p.material)})}});
 const size=8+mats.length*64+parts.reduce((s,p)=>s+32+p.pos.length*4+p.nor.length*2+p.uv.length*4+p.idx.length*4,0),d=new DataView(new ArrayBuffer(size));let o=0;
 const I=v=>{d.setInt32(o,v);o+=4},F=v=>{d.setFloat32(o,v);o+=4},H=v=>{d.setInt16(o,v);o+=2};
 I(mats.length);for(const m of mats){for(let i=0;i<12;i++)d.setUint8(o++,m.name.charCodeAt(i)||0);const c=m.color;F(c.r);F(c.g);F(c.b);F(m.metalness??0);F(m.roughness??1);F(m.clearcoat??0);F(m.clearcoatRoughness??0);F(m.transparent?m.opacity:1);I(m.isMeshBasicMaterial?1:0)}
 I(parts.length);let tris=0;for(const p of parts){I(p.ni);I(p.mi);I(p.cast?1:0);I(p.pos.length/3);I(p.uv.length?1:0);I(p.idx.length);tris+=p.idx.length/3;p.pos.forEach(F);p.nor.forEach(v=>H(Math.round(v*32767)));p.uv.forEach(F);p.idx.forEach(I)}
 console.log('Dreiecke',tris);return b64(d.buffer.slice(0,o))}
const FPS=20,CLIPS={...Object.fromEntries(Object.keys(LOOP).map(s=>[s,[s,{}]])),sleep:['sleep',{hat:1}],yawn:['yawn',{hat:1}],focus:['idle',{phones:1}]};
const STEP={sleep:20,dizzy:4,yawn:4,build:5,test:8,search:4,debug:5,idle:2,focus:2};
export async function exportGLB(){
 const b=makeBot({q:.6}),{nodes,head,scr,cv}=b,faces=new Map(),rec={};
 for(const[name,[s,o]]of Object.entries(CLIPS)){const n=LOOP[s]*FPS,r=rec[name]={t:[],p:nodes.map(()=>[]),q:nodes.map(()=>[]),k:nodes.map(()=>[]),f:[]},last=[];
  for(let i=0;i<=n;i++){b.update(s,(i%n)/FPS,{x:0,y:0},0,o);r.t.push(i/FPS);
   nodes.forEach((x,j)=>{r.p[j].push(...x.position.toArray());r.k[j].push(...x.scale.toArray());const q=x.quaternion.clone();if(last[j]&&last[j].dot(q)<0)q.set(-q.x,-q.y,-q.z,-q.w);last[j]=q;r.q[j].push(...q.toArray())});
   if(i%(STEP[name]||2)===0){const c=document.createElement('canvas');c.width=256;c.height=186;c.getContext('2d').drawImage(cv,0,0,256,186);const u=c.toDataURL();if(!faces.has(u))faces.set(u,c);r.f.push(u)}else r.f.push(r.f.at(-1))}}
 b.update('idle',0,{x:0,y:0},0,{});b.segs.forEach((m,i)=>b.mats[b.segDef(i)]&&b.root.traverse(o=>{if(o.material===m)o.material=b.mats[b.segDef(i)]}));
 const keys=[...faces.keys()],fm=keys.map((u,i)=>{const tx=new T.CanvasTexture(faces.get(u));tx.colorSpace=T.SRGBColorSpace;const m=new T.Mesh(scr.geometry,new T.MeshStandardMaterial({name:'Gesicht'+i,color:0x06080b,roughness:.22,emissive:0xffffff,emissiveMap:tx}));m.name='Gesicht'+i;m.scale.setScalar(i?1e-4:1);return m});
 const baked=nodes.map(n=>b.bake(n,c=>c===scr));nodes.forEach((n,i)=>{for(const c of[...n.children])if(!nodes.includes(c))n.remove(c);baked[i].parts.forEach((p,j)=>{const g=new T.BufferGeometry();g.setAttribute('position',new T.Float32BufferAttribute(p.pos,3));g.setAttribute('normal',new T.Float32BufferAttribute(p.nor,3));g.setIndex(p.idx);const m=new T.Mesh(g,p.material);m.name=n.name+'_'+(p.material.name||j);n.add(m)});n.visible=true});
 fm.forEach(m=>head.add(m));
 const constant=(a,n)=>a.every((v,i)=>Math.abs(v-a[i%n])<1e-6);
 const clips=Object.keys(CLIPS).map(s=>{const r=rec[s],tr=[],add=(C,n,a,k)=>tr.push(constant(a,k)?new C(n,[0],a.slice(0,k)):new C(n,r.t,a));
  nodes.forEach((x,j)=>{add(T.VectorKeyframeTrack,x.name+'.position',r.p[j],3);add(T.QuaternionKeyframeTrack,x.name+'.quaternion',r.q[j],4);add(T.VectorKeyframeTrack,x.name+'.scale',r.k[j],3)});
  fm.forEach((m,i)=>{const t=[],w=[];r.f.forEach((u,k)=>{const x=u===keys[i]?1:1e-4;if(!k||x!==w.at(-1)){t.push(r.t[k]);w.push(x,x,x)}});tr.push(new T.VectorKeyframeTrack(m.name+'.scale',t,w,T.InterpolateDiscrete))});
  return new T.AnimationClip(s,r.t.at(-1),tr)});
 return b64(await new GLTFExporter().parseAsync(b.root,{binary:true,animations:clips,onlyVisible:false}))}
