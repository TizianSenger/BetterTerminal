import * as T from 'three';
export const LOOP={idle:4,build:2,test:4,ok:2,error:2,wave:2,commit:2,push:2,conflict:2,search:4,debug:2,roll:2,dizzy:2,yawn:4,sleep:4};
export const STATES=Object.keys(LOOP);
export const THEMES={orange:'#ff5a26',graphit:'#4b5362',mint:'#25c79b',violett:'#7c4dff'};
let Q=1;const n_=x=>Math.max(6,Math.round(x*Q));
const TAU=Math.PI*2,S=Math.sin,C=Math.cos;
const A=.96,B=.8,D=.78,N=3.1;
const surfZ=(x,y,k=1)=>{const v=1-Math.abs(x/(A*k))**N-Math.abs(y/(B*k))**N;return v>0?D*k*v**(1/N):0};
function shellGeo(){const g=new T.SphereGeometry(1,n_(128),n_(96)),p=g.attributes.position,n=g.attributes.normal;
 for(let i=0;i<p.count;i++){const x=p.getX(i),y=p.getY(i),z=p.getZ(i);
  const r=(Math.abs(x/A)**N+Math.abs(y/B)**N+Math.abs(z/D)**N)**(-1/N),X=x*r,Y=y*r,Z=z*r;p.setXYZ(i,X,Y,Z);
  const f=(q,a)=>Math.sign(q)*Math.abs(q/a)**(N-1)/a;const v=new T.Vector3(f(X,A),f(Y,B),f(Z,D)).normalize();n.setXYZ(i,v.x,v.y,v.z)}
 return g}
// rounded-rect direction -> radius helper (superellipse outline of the screen)
const SW=.7,SH=.5,SN=4,SY=.03;
const edge=a=>{const c=C(a),s=S(a),r=(Math.abs(c/SW)**SN+Math.abs(s/SH)**SN)**(-1/SN);return[c*r,s*r]};
function screenGeo(){const R=n_(28),K=n_(128),pos=[],uv=[],idx=[];
 for(let i=0;i<=R;i++)for(let j=0;j<=K;j++){const t=i/R,[ex,ey]=edge(j/K*TAU),x=ex*t,y=ey*t;
  pos.push(x,y+SY,surfZ(x,y+SY)-.045+.075*(1-t**6));uv.push(.5+x/(2*SW),.5+y/(2*SH))}
 for(let i=0;i<R;i++)for(let j=0;j<K;j++){const a=i*(K+1)+j,b=a+K+1;idx.push(a,b,b+1,a,b+1,a+1)}
 const g=new T.BufferGeometry();g.setAttribute('position',new T.Float32BufferAttribute(pos,3));g.setAttribute('uv',new T.Float32BufferAttribute(uv,2));g.setIndex(idx);g.computeVertexNormals();return g}
function rimGeo(k,r){const pts=[];for(let j=0;j<140;j++){const[x,y]=edge(j/140*TAU);pts.push(new T.Vector3(x*k,y*k+SY,surfZ(x*k,y*k+SY)+.004))}
 return new T.TubeGeometry(new T.CatmullRomCurve3(pts,true),n_(280),r,n_(14),true)}
function band(ri,ro,w,b){const h=w/2,p=[],arc=(cx,cy,a0)=>{for(let i=0;i<=5;i++){const a=a0+i/5*Math.PI/2;p.push(new T.Vector2(cx+b*C(a),cy+b*S(a)))}};
 arc(ro-b,-h+b,-Math.PI/2);arc(ro-b,h-b,0);arc(ri+b,h-b,Math.PI/2);arc(ri+b,-h+b,Math.PI);p.push(p[0].clone());
 const g=new T.LatheGeometry(p,n_(180));g.rotateX(Math.PI/2);return g}
// Schlauch mit veränderlichem Radius (Zipfelmütze)
function sweep(pts,rad,N,K){const c=new T.CatmullRomCurve3(pts),fr=c.computeFrenetFrames(N),pos=[],idx=[];for(let i=0;i<=N;i++){const u=i/N,P=c.getPointAt(u),R=rad(u);for(let j=0;j<=K;j++){const a=j/K*TAU;const v=fr.normals[i].clone().multiplyScalar(Math.cos(a)).addScaledVector(fr.binormals[i],Math.sin(a)).multiplyScalar(R).add(P);pos.push(v.x,v.y,v.z)}}
 for(let i=0;i<N;i++)for(let j=0;j<K;j++){const a=i*(K+1)+j,b=a+K+1;idx.push(a,a+1,b,b,a+1,b+1)}
 const g=new T.BufferGeometry();g.setAttribute('position',new T.Float32BufferAttribute(pos,3));g.setIndex(idx);g.computeVertexNormals();return g}
export function makeEnv(renderer){const s=new T.Scene();s.background=new T.Color(0x26282c);
 const box=(w,h,x,y,z,i,c=0xffffff)=>{const m=new T.Mesh(new T.PlaneGeometry(w,h),new T.MeshBasicMaterial({color:new T.Color(c).multiplyScalar(i),side:2}));m.position.set(x,y,z);m.lookAt(0,0,0);s.add(m)};
 box(7,5,-1,8,3,7,0xfff4e6);box(2.2,8,-8,2,4,6,0xffffff);box(1.6,7,8,1,1,5,0xbfe9ff);box(8,2,0,-6,4,.9,0xffc9a0);box(5,3,3,4,-8,4,0xffffff);box(1.5,1.5,4,5,7,5,0xffffff);
 const p=new T.PMREMGenerator(renderer),t=p.fromScene(s,.03).texture;p.dispose();return t}
export function makeBot(opt={}){Q=opt.q||1;
 const root=new T.Group(),M=(c,o={})=>new T.MeshPhysicalMaterial({color:c,roughness:.4,...o});
 const shell=M(0xff5a26,{roughness:.36,clearcoat:.8,clearcoatRoughness:.16}),metal=M(0xe9d3b0,{metalness:1,roughness:.24}),dark=M(0x1d2026,{roughness:.5,metalness:.35}),rubber=M(0x24272e,{roughness:.78}),ivory=M(0xfff1dc,{roughness:.45,clearcoat:.4,clearcoatRoughness:.3}),mark=M(0x3a3026,{roughness:.7}),glow=new T.MeshBasicMaterial({color:0x8dffd6}),teal=M(0x1fb8a0,{roughness:.5}),capm=M(0x5b4bd6,{roughness:.85}),card=M(0xc98d50,{roughness:.8}),paper=M(0xfffaf0,{roughness:.75}),steel=M(0xc4cfdb,{metalness:.35,roughness:.3}),bugm=M(0xd8352f,{roughness:.3,clearcoat:1,clearcoatRoughness:.1}),glass=new T.MeshPhysicalMaterial({color:0xdffaff,roughness:.06,transparent:true,opacity:.16,depthWrite:false});
 Object.entries({shell,metal,dark,rubber,ivory,mark,glow,teal,capm,card,paper,steel,bugm,glass}).forEach(([k,m])=>m.name=k);
 const add=(p,g,m,x=0,y=0,z=0)=>{const o=new T.Mesh(g,m);o.position.set(x,y,z);o.castShadow=o.receiveShadow=true;p.add(o);return o};
 // rings
 const inner=new T.Group(),outer=new T.Group(),wheel=new T.Group(),head=new T.Group();root.add(inner,head);head.scale.setScalar(1.1);inner.add(outer);outer.add(wheel);
 add(inner,band(1.33,1.45,.2,.03),metal);
 for(let i=0;i<72;i++){const a=i/72*TAU,l=i%6===0;for(const z of[.1,-.1]){const m=add(inner,new T.BoxGeometry(l?.075:.042,l?.016:.01,.006),mark);m.castShadow=false;const r=1.45-.018-(l?.0375:.021);m.position.set(C(a)*r,S(a)*r,z);m.rotation.z=a}}
 for(const s of[1,-1]){const p=add(inner,new T.CylinderGeometry(.055,.055,.2,n_(32)),dark,0,s*1.52,0);const k=add(inner,new T.CylinderGeometry(.1,.1,.05,n_(40)),shell,0,s*1.475,0)}
 add(wheel,band(1.6,1.7,.36,.04),ivory);add(wheel,band(1.69,1.78,.3,.04),rubber);
 for(let i=0;i<36;i++){const a=i/36*TAU,m=add(wheel,new T.BoxGeometry(.07,.17,.31),rubber);m.position.set(C(a)*1.785,S(a)*1.785,0);m.rotation.z=a}
 const segDef=i=>{const a=((Math.PI/2-(i+.5)/48*TAU-.35)%TAU+TAU)%TAU,k=Math.floor(a/(TAU/4));return a%(TAU/4)<.62?(k%2?'teal':'shell'):'ivory'};
 const segs=[...Array(48)].map((_,i)=>{const m=new T.MeshPhysicalMaterial({roughness:.5,side:2});m.name='seg'+i;const d=TAU/48;for(const s of[1,-1]){const g=new T.RingGeometry(1.622,1.678,4,1,Math.PI/2-(i+1)*d+.009,d-.018);if(s<0){g.index.array.reverse();g.attributes.normal.array.forEach((v,k,a)=>a[k]=-v)}const o=add(wheel,g,m,0,0,s*.1815);o.castShadow=false}return m});
 for(let i=0;i<8;i++){const a=i/8*TAU;for(const s of[1,-1]){const m=add(wheel,new T.CylinderGeometry(.026,.026,.02,6),metal,C(a)*1.65,S(a)*1.65,s*.185);m.rotation.x=Math.PI/2}}
 // head
 add(head,shellGeo(),shell);add(head,rimGeo(1.075,.05),dark);add(head,rimGeo(1.0,.022),metal);
 const cv=document.createElement('canvas');cv.width=704;cv.height=512;const tex=new T.CanvasTexture(cv);tex.colorSpace=T.SRGBColorSpace;tex.anisotropy=8;
 const scr=add(head,screenGeo(),new T.MeshPhysicalMaterial({color:0x06080b,roughness:.22,clearcoat:1,clearcoatRoughness:.04,envMapIntensity:.55,emissive:0xffffff,emissiveMap:tex,emissiveIntensity:1.15}));scr.castShadow=false;
 // seam around the shell, ears
 const seam=[];for(let j=0;j<120;j++){const a=j/120*TAU,c=C(a),s=S(a),r=(Math.abs(c/A)**N+Math.abs(s/B)**N+Math.abs(.16/D)**N)**(-1/N);const q=(1-Math.abs(.16/D)**N)**(1/N);const r0=(Math.abs(c/A)**N+Math.abs(s/B)**N)**(-1/N)*q;seam.push(new T.Vector3(c*r0,s*r0,-.16))}
 add(head,new T.TubeGeometry(new T.CatmullRomCurve3(seam,true),n_(240),.011,6,true),dark);
 for(const s of[1,-1]){const ear=new T.Group();ear.position.x=s*.95;ear.rotation.z=-s*Math.PI/2;head.add(ear);
  add(ear,new T.CylinderGeometry(.25,.28,.1,n_(56)),dark,0,.02,0);add(ear,new T.CylinderGeometry(.2,.215,.07,n_(56)),metal,0,.095,0);add(ear,new T.TorusGeometry(.2,.02,n_(12),n_(56)),metal,0,.13,0).rotation.x=Math.PI/2;add(ear,new T.CylinderGeometry(.145,.145,.05,n_(48)),shell,0,.14,0);add(ear,new T.CylinderGeometry(.055,.055,.3,n_(28)),dark,0,.26,0);
  for(let i=0;i<6;i++){const a=i/6*TAU;add(ear,new T.CylinderGeometry(.017,.017,.02,6),dark,C(a)*.245,.075,S(a)*.245)}}
 // antenna
 const ant=new T.Group();head.add(ant);add(ant,new T.CylinderGeometry(.13,.16,.06,n_(40)),dark,0,.81,0);add(ant,new T.CylinderGeometry(.022,.028,.2,n_(20)),metal,0,.92,0);const bulb=add(ant,new T.SphereGeometry(.062,n_(32),n_(24)),glow,0,1.05,0);bulb.castShadow=false;
 // chin leds
 const leds=[-1,0,1].map(i=>{const x=i*.1,y=-.655,m=add(head,new T.SphereGeometry(.023,n_(16),n_(12)),new T.MeshBasicMaterial(),x,y,surfZ(x,y)+.004);m.castShadow=false;return m});
 // hands
 const hands=[-1,1].map(s=>{const h=new T.Group();root.add(h);const p=add(h,new T.SphereGeometry(.16,n_(40),n_(32)),ivory);p.scale.set(1,1.08,.86);
  for(const i of[-1,0,1]){const f=add(h,new T.CapsuleGeometry(.048,.06,n_(8),n_(20)),ivory,i*.078,.135,.02);f.rotation.z=-i*.22}
  const th=add(h,new T.CapsuleGeometry(.048,.06,n_(8),n_(20)),ivory,-s*.155,.0,.04);th.rotation.z=s*.95;
  add(h,new T.TorusGeometry(.125,.03,n_(14),n_(48)),dark,0,-.12,0).rotation.x=Math.PI/2;return h});
 // Zubehör
 const G=(p,n)=>{const g=new T.Group();g.name=n;p.add(g);return g},cyl=(r1,r2,h,n)=>new T.CylinderGeometry(r1,r2,h,n_(n)),sph=(r,n)=>new T.SphereGeometry(r,n_(n),n_(n*.7)),tor=(r,q,n,arc)=>new T.TorusGeometry(r,q,n_(14),n_(n),arc),V=(x,y,z)=>new T.Vector3(x,y,z);
 const cap=G(head,'Muetze');{const top=(x,z)=>B*Math.max(0,1-Math.abs(x/A)**N-Math.abs(z/D)**N)**(1/N),pts=[];for(let j=0;j<60;j++){const a=j/60*TAU,x=.5*C(a)+.02,z=.44*S(a);pts.push(V(x,top(x,z)+.035,z))}
  add(cap,new T.TubeGeometry(new T.CatmullRomCurve3(pts,true),n_(90),.085,n_(16),true),ivory);
  const L=[V(.02,.74,0),V(.06,.9,0),V(.22,1.0,.02),V(.46,.99,.06),V(.7,.86,.1),V(.83,.66,.14)];add(cap,sweep(L,u=>.46*(1-u)**.8*(1-.1*u)+.035,n_(44),n_(44)),capm);
  add(cap,sph(.115,28),ivory,.85,.6,.145)}
 const phones=G(head,'Kopfhoerer');{const pts=[];for(let i=0;i<=40;i++){const a=Math.PI*i/40,c=C(a),s=S(a),r=(Math.abs(c/1.05)**2.7+Math.abs(s/1.0)**2.7)**(-1/2.7);pts.push(V(c*r,s*r,-.2))}
  const b=add(phones,new T.TubeGeometry(new T.CatmullRomCurve3(pts),n_(80),.05,n_(14)),dark);add(phones,new T.TubeGeometry(new T.CatmullRomCurve3(pts.slice(11,30).map(p=>p.clone().add(V(0,-.035,0)))),n_(50),.062,n_(14)),ivory);
  for(const s of[1,-1]){const o=new T.Group();o.position.x=s*.95;o.rotation.z=-s*Math.PI/2;phones.add(o);add(o,tor(.31,.09,48),dark,0,.05,0).rotation.x=Math.PI/2;add(o,cyl(.34,.385,.12,48),ivory,0,.12,0);add(o,tor(.265,.022,48),teal,0,.183,0).rotation.x=Math.PI/2;add(o,cyl(.15,.17,.03,40),dark,0,.185,0)}}
 const R=hands[1],lens=G(R,'Lupe');add(lens,cyl(.042,.05,.3,20),dark,0,.13,.06);add(lens,cyl(.03,.03,.12,16),metal,0,.3,.06);add(lens,tor(.235,.032,56),metal,0,.58,.06);const gl=add(lens,cyl(.22,.22,.02,48),glass,0,.58,.06);gl.rotation.x=Math.PI/2;gl.castShadow=false;
 const wrench=G(R,'Schraubenschluessel');{const sh=new T.Shape();const ra=.135,k=.052;sh.moveTo(-k,-.2);sh.lineTo(k,-.2);sh.lineTo(k,.3);sh.absarc(0,.42,ra,-1.1,.95,false);sh.lineTo(.055,.4);sh.lineTo(0,.37);sh.lineTo(-.055,.4);sh.absarc(0,.42,ra,Math.PI-.95,Math.PI+1.1,false);sh.closePath();
  const g=new T.ExtrudeGeometry(sh,{depth:.045,bevelSize:.012,bevelThickness:.012,bevelSegments:2,curveSegments:n_(14)});add(wrench,g,steel,0,0,.1)}
 const stamp=G(R,'Stempel');add(stamp,sph(.075,24),shell,0,.12,.1);add(stamp,cyl(.035,.05,.3,20),shell,0,-.04,.1);add(stamp,cyl(.13,.14,.07,32),dark,0,-.22,.1);add(stamp,cyl(.135,.135,.03,32),teal,0,-.27,.1);
 const jar=G(root,'Glas');const jg=add(jar,cyl(.27,.27,.44,48),glass,0,0,0);jg.castShadow=false;add(jar,cyl(.26,.26,.03,40),steel,0,-.22,0);add(jar,cyl(.285,.285,.085,40),teal,0,.255,0);add(jar,tor(.27,.014,48),steel,0,.2,0).rotation.x=Math.PI/2;
 const bug=G(jar,'Kaefer');bug.scale.setScalar(1.45);{const b=add(bug,sph(.1,28),bugm,0,-.09,0);b.scale.set(1,.72,1.2);add(bug,sph(.055,20),dark,0,-.085,.12);for(const s of[1,-1]){for(const[x,y,z]of[[.055,-.03,.05],[.06,-.04,-.05]])add(bug,sph(.021,12),dark,s*x,y,z);for(const z of[.07,0,-.07]){const l=add(bug,new T.CapsuleGeometry(.009,.07,3,6),dark,s*.105,-.125,z);l.rotation.z=s*.9}
  const f=add(bug,new T.CapsuleGeometry(.007,.06,3,6),dark,s*.03,-.035,.16);f.rotation.set(.7,0,-s*.4);add(bug,sph(.015,10),ivory,s*.024,-.07,.168)}}
 const note=G(root,'Karte');add(note,new T.BoxGeometry(.6,.42,.025),paper);for(const[y,w]of[[.12,.4],[.05,.3]])add(note,new T.BoxGeometry(w,.026,.006),mark,-.25+w/2,y,.014).castShadow=false;
 const tick=G(note,'Haken');{const q=add(tick,new T.BoxGeometry(.045,.12,.012),teal,.085,-.115,.018);q.rotation.z=.7;const q2=add(tick,new T.BoxGeometry(.045,.22,.012),teal,.175,-.075,.018);q2.rotation.z=-.6;add(tick,tor(.155,.014,40),teal,.14,-.07,.012)}
 const parcel=G(root,'Paket');add(parcel,new T.BoxGeometry(.42,.34,.36),card);add(parcel,new T.BoxGeometry(.09,.345,.365),paper);add(parcel,new T.BoxGeometry(.13,.1,.006),teal,.13,.02,.182);
 // face
 const g=cv.getContext('2d');let key='';
 function face(f,t){const k=JSON.stringify(f,(a,b)=>typeof b=='number'?Math.round(b*100)/100:b);if(k===key)return;key=k;
  const W=704,H=512,c=f.c;g.shadowBlur=0;g.fillStyle='#071014';g.fillRect(0,0,W,H);
  const r=g.createRadialGradient(W/2,H*.5,20,W/2,H*.5,380);r.addColorStop(0,f.bg);r.addColorStop(1,'#04070a');g.fillStyle=r;g.fillRect(0,0,W,H);
  g.save();g.translate(W/2+f.lx*40,H/2+f.ly*28);g.scale(1.2,1.2);g.translate(0,-6);g.fillStyle=g.strokeStyle=c;g.shadowColor=c;g.shadowBlur=30;g.lineCap=g.lineJoin='round';g.lineWidth=26;
  for(const s of[-1,1]){const x=s*128,y=-34;g.save();g.translate(x,y);const z=s>0?f.er||1:1;g.scale(z,z);g.translate(-x,-y);g.beginPath();
   if(f.e==='block'){const h=Math.max(14,142*f.open),w=78+(1-f.open)*18;g.roundRect(x-w/2,y-h/2,w,h,Math.min(26,h/2));g.fill();
    if(f.open>.5){g.shadowBlur=0;g.fillStyle='#f4fffb';g.beginPath();g.roundRect(x-22,y-h/2+16,22,30*f.open,9);g.fill();g.fillStyle=c;g.shadowBlur=30}}
   if(f.e==='smile'){g.moveTo(x-50,y+26);g.quadraticCurveTo(x,y-62,x+50,y+26);g.stroke()}
   if(f.e==='sleep'){g.moveTo(x-46,y+12);g.quadraticCurveTo(x,y+42,x+46,y+12);g.stroke()}
   if(f.e==='x'){g.moveTo(x-s*-38,y-44);g.lineTo(x+s*-38,y);g.lineTo(x-s*-38,y+44);g.stroke()}
   if(f.e==='prompt'){if(s<0){g.moveTo(x-34,y-52);g.lineTo(x+34,y);g.lineTo(x-34,y+52);g.stroke()}else if(f.open>.5){g.roundRect(x-52,y+32,104,28,10);g.fill()}}
   if(f.e==='worry'){g.roundRect(x-32,y-34,64,92,24);g.fill();g.lineWidth=17;g.beginPath();g.moveTo(x-s*36,y-74);g.lineTo(x+s*36,y-54);g.stroke();g.lineWidth=26}
   if(f.e==='spiral'){g.lineWidth=13;for(let i=0;i<=46;i++){const a=i/46*TAU*2.4+f.o*s,q=6+i*1.18;g[i?'lineTo':'moveTo'](x+C(a)*q,y+S(a)*q)}g.stroke();g.lineWidth=26}
   g.restore()}
  g.lineWidth=15;g.beginPath();
  if(f.m==='smile'){g.moveTo(-30,66);g.quadraticCurveTo(0,96,30,66);g.stroke()}
  if(f.m==='open'){g.moveTo(-52,58);g.lineTo(52,58);g.quadraticCurveTo(46,124,0,124);g.quadraticCurveTo(-46,124,-52,58);g.closePath();g.fill();g.shadowBlur=0;g.fillStyle='#ff7d6b';g.beginPath();g.ellipse(0,110,24,13,0,0,TAU);g.fill()}
  if(f.m==='wave'){g.moveTo(-54,88);for(let i=0;i<=3;i++)g.lineTo(-54+i*36,i%2?72:96);g.stroke()}
  if(f.m==='yawn'){g.ellipse(0,78,16+f.o*26,8+f.o*46,0,0,TAU);g.fill();g.shadowBlur=0;g.fillStyle='#ff7d6b';g.beginPath();g.ellipse(0,78+f.o*28,f.o*20,f.o*13,0,0,TAU);g.fill()}
  if(f.m==='o'){g.ellipse(0,84,11+f.o*5,10+f.o*8,0,0,TAU);g.fill()}
  if(f.m==='bar'){g.lineWidth=5;g.roundRect(-120,70,240,34,12);g.stroke();for(let i=0;i<1;i++){const pw=220*Math.max(0,Math.min(1,f.p));if(pw>3){g.beginPath();g.roundRect(-110,79,pw,16,Math.min(5,pw/2));g.fill()}}}
  if(f.b){g.shadowBlur=18;g.shadowColor=g.fillStyle='#ff8f86';for(const s of[-1,1]){g.beginPath();g.ellipse(s*216,62,30,16,0,0,TAU);g.globalAlpha=f.b;g.fill()}g.globalAlpha=1}
  g.restore();g.shadowBlur=0;g.fillStyle='rgba(0,0,0,.2)';for(let y=0;y<H;y+=6)g.fillRect(0,y,W,2);tex.needsUpdate=true}
 const MINT='#7dffd2';
 // Pose: reine Funktion aus Zustand, Zeit und Optionen, periodisch mit LOOP[state].
 // o: {hat,phones,progress(0-1),spin,wheel,tests:{pass,fail,total}}   h: [x,y,z,rotZ,rotX]
 const ease=x=>{x=Math.max(0,Math.min(1,x));return x*x*(3-2*x)},mix=(a,b,k)=>a+(b-a)*k;
 function pose(st,t,look,o){const L=LOOP[st],u=(t%L)/L,w=TAU*u,f={c:MINT,bg:'#0d2a2a',e:'block',m:'smile',open:1,lx:look.x,ly:look.y,b:0,o:0,p:0,er:1};
  const p={y:.05*S(w),hx:look.y*.16,hy:look.x*.42,hz:0,ix:-.42+.1*S(w),oy:.52+.14*C(w),wz:.12*S(w),h:[[-.6,-.8+.03*S(w+1),.6,.35,0],[.6,-.8+.03*S(w+2),.6,-.35,0]],led:[0,0,0],f,bulb:MINT,
   hat:o.hat?1:0,phones:o.phones?1:0,lens:0,wrench:0,stamp:0,jar:0,bug:[0,0],note:[0,-.72,1,0],tick:0,parcel:[0,-.62,1,0,0]};
  const blink=x=>{const d=Math.abs(t%L-x);return d<.1?d/.1:1};
  if(st==='idle'){f.open=Math.min(blink(1.3),blink(3.1),blink(3.35));p.hz=.035*S(w);p.led=[1,0,0];if(o.phones){p.hx+=.05*S(4*w);p.hz=.05*S(2*w);f.open=Math.min(f.open,.72)}}
  if(st==='build'){const k=o.spin??w;p.ix=k;p.oy=k+.6;p.wz=0;p.hx=.06;p.hy=look.x*.2;p.y=.04*S(2*w);f.e='prompt';f.m='bar';f.lx=look.x*.2;f.ly=0;f.open=(t*2)%1<.55?1:0;f.p=o.progress??Math.floor(u*9)/8;p.led=[0,1,2].map(i=>Math.floor(t*6)%3===i?1:0);p.hat=0;p.wrench=1;
   p.h[0][1]+=.07*Math.abs(S(w*3));p.h[1]=[.66,-.78+.03*S(4*w),.62,-.1+.28*S(4*w),.35]}
  if(st==='test'){const T_=o.tests;p.ix=-.1+.03*S(w);p.oy=.16+.04*C(w);p.wz=0;p.hat=0;p.hy=look.x*.2;f.e='prompt';f.m='bar';f.lx=look.x*.2;f.ly=0;f.open=(t*2)%1<.55?1:0;f.p=T_&&T_.total?(T_.pass+T_.fail)/T_.total:u;if(T_&&T_.fail){f.c=p.bulb='#ffc24d';f.bg='#2c220c'}p.led=[0,1,2].map(i=>Math.floor(t*6)%3===i?1:0)}
  if(st==='ok'){const j=Math.abs(S(w));p.y=.2*j;p.hz=.13*S(w);p.hx=-.1;p.ix=-.5+.16*S(w);p.oy=.62*S(w);f.e='smile';f.m='open';f.b=.95;p.led=[1,1,1];p.h=[[-.9,-.42+.16*j,.82,.45+.25*S(2*w),0],[.9,-.42+.16*j,.82,-.45+.25*S(2*w),0]]}
  if(st==='error'){const j=S(w*12)*.035;p.y=-.04;p.hz=j+.05;p.hx=.1;p.ix=-.3+.16*S(w*6);p.oy=.5+.16*S(w*8);f.c=p.bulb='#ff6f61';f.bg='#34100f';f.e='x';f.m='wave';f.lx=look.x*.3;f.ly=0;p.led=(t*2)%1<.5?[2,2,2]:[0,0,0];p.h=[[-.72,-.36+.02*S(w*9),.82,-.3,0],[.72,-.36+.02*C(w*9),.82,.3,0]]}
  if(st==='roll'){p.ix=.05*S(w*2);p.oy=.34;p.wz=o.wheel??-w*(o.dir||1);p.y=.015*S(4*w);const dir=o.dir||1;p.hy=.42*dir+look.x*.1;p.hz=-.07*dir+.02*S(2*w);f.lx=.55*dir;f.b=.55;p.led=[0,1,2].map(i=>Math.floor(t*4)%3===i?1:0);p.h=[[-.62,-.78+.06*S(2*w),.58-.1*S(2*w),.3,0],[.66,-.76-.06*S(2*w),.58+.1*S(2*w),-.3,0]]}
  if(st==='sleep'){const b=S(w);p.y=-.1+.035*b;p.hx=.24+.03*b;p.hy=0;p.hz=.15;p.ix=-1.02+.04*b;p.oy=.2;f.e='sleep';f.m='o';f.o=b;f.lx=f.ly=0;f.c='#63c9d8';f.bg='#0a1b24';p.bulb='#2c6f78';p.h=[[-.4,-.86+.03*b,.66,-.5,0],[.4,-.86+.03*b,.66,.5,0]]}
  if(st==='wave'){p.hz=-.1+.04*S(2*w);p.hx=-.04;p.y=.06*Math.abs(S(w));f.m='open';f.b=.8;f.open=blink(1);p.led=[1,1,1];p.h[1]=[.98,-.12+.04*S(2*w),.74,-.15+.5*S(3*w),0]}
  if(st==='commit'){const l=u<.3?ease(u/.3):u<.42?1-ease((u-.3)/.12):u<.58?0:ease((u-.58)/.3)*.0+.0+.75*ease((u-.58)/.2)*(1-ease((u-.82)/.18)),hit=u>=.42&&u<.5?1-(u-.42)/.08:0;p.stamp=1;p.note=[.06,-.7-.05*hit,.98,ease(u/.1)*(1-ease((u-.9)/.1))];p.tick=u>.42?1:0;p.h[1]=[.2,-.36+.42*l,1.06,.06-.12*l,.15];p.h[0]=[-.33,-.76-.05*hit,.92,-.2,0];p.hx=.16-.1*l;p.y=-.05*hit;f.lx=.15;f.ly=.8;f.open=hit>0?.2:1;if(u>.55){f.e='smile';f.b=.7;f.ly=.2}p.led=u>.42?[1,1,1]:[1,0,0]}
  if(st==='push'){const k=Math.max(0,Math.min(1,(u-.34)/.36)),a=ease(u/.34)*(1-ease((u-.34)/.06)),th=ease((u-.32)/.08)*(1-ease((u-.72)/.25)),inn=u>.86?ease((u-.86)/.12):u<.7?1:0;
   p.parcel=u<.72?[mix(0,1.5,k)-.1*a,mix(-.62,.95,k)+.45*S(k*Math.PI)-.12*a,mix(1,.5,k),inn*(1-k*k),-k*5]:[0,-.62,1,inn,0];
   p.h=[[mix(-.3,-.15,th),-.68-.12*a+.4*th,mix(.94,1.02,th),-.5+.3*th,0],[mix(.3,.78,th),-.68-.12*a+.62*th,.94,.5-1.1*th,0]];p.hy=.45*th;p.hz=-.1*th+.05*a;p.hx=.1*a-.12*th;p.oy=.52+.3*th;f.lx=.8*th;f.ly=.6*(1-th)-.5*th;if(th>.5){f.e='smile';f.m='open';f.b=.8}p.led=[1,k>.2?1:0,k>.6?1:0]}
  if(st==='conflict'){const q=(u*3)%1,j=Math.exp(-7*q)*S(q*34);p.ix=.5+.16*j;p.oy=-.72-.22*j;p.wz=.2+.1*j;p.hz=.07+.05*j;p.hx=.05;p.y=.02*j;f.c=p.bulb='#ffc24d';f.bg='#2c220c';f.e='worry';f.m='wave';f.lx=look.x*.3;f.ly=.1;p.led=q<.4?[2,0,2]:[0,2,0];p.h=[[-.8,-.5+.04*j,.82,-.2+.3*j,0],[.8,-.5-.04*j,.82,.2+.3*j,0]]}
  if(st==='dizzy'){p.hz=.17*S(w);p.hx=.1*C(w);p.hy=.16*C(w);p.ix=-.4+.28*S(w);p.oy=.4*C(w);p.wz=.4*S(w);p.y=.04*S(2*w);f.e='spiral';f.m='wave';f.o=2*w;f.lx=f.ly=0;f.c='#b7a4ff';f.bg='#1c1633';p.bulb='#b7a4ff';p.led=[0,1,2].map(i=>Math.floor(u*6)%3===i?1:0);p.h=[[-.74,-.66+.06*C(w),.66,.8+.3*S(w),0],[.74,-.66-.06*C(w),.66,-.8+.3*S(w),0]]}
  if(st==='yawn'){const a=ease((u-.12)/.22)*(1-ease((u-.62)/.16));p.hx=.08-.24*a;p.hz=.06*a;p.ix=-.42-.2*a;p.y=.04*S(w)+.05*a;f.open=u<.8?.42:Math.min(.55,blink(3.6));f.lx=0;f.ly=.2;if(a>.25)f.e='sleep';f.m=a>.05?'yawn':'o';f.o=a>.05?a:0;p.h[0]=[mix(-.6,-.34,a),mix(-.8,-.4,a),mix(.6,1.04,a),mix(.35,-.5,a),0];p.led=[1,0,0]}
  if(st==='search'){const q=S(w);p.lens=1;p.h[1]=[.36+.09*q,-.42+.03*C(2*w),1.05,-.05-.05*q,0];p.hy=.1+.12*q;p.hx=.05;p.hz=-.05;f.lx=.35+.35*q;f.ly=.05;f.er=1.3;f.open=blink(2.2);p.led=[0,1,2].map(i=>Math.floor(t*3)%3===i?1:0)}
  if(st==='debug'){p.jar=1;p.bug=[.1*Math.abs(S(2*w)),.6*S(w)];p.h=[[-.36,-.74+.015*S(w),.9,-.35,0],[.36,-.74+.015*S(w),.9,.35,0]];p.hx=.13;p.hy=.08*S(w);f.lx=.35*S(w);f.ly=.95;f.open=Math.min(.85,blink(1.1));f.m='smile';p.led=[1,0,1]}
  return p}
 const cur={};const ang=(a,b,k)=>{let d=(b-a)%TAU;if(d>Math.PI)d-=TAU;if(d<-Math.PI)d+=TAU;return a+d*k};
 const vis=(g,s)=>{g.visible=s>.01;g.scale.setScalar(Math.max(1e-4,s))};
 let shellHex='#ff5a26';const tint=c=>{shellHex=c;shell.color.set(c)};
 function update(st,t,look={x:0,y:0},dt=0,o={}){const p=pose(st,t,look,o),k=dt&&cur.v?1-Math.exp(-dt*9):1;
  const v=[p.y,p.hx,p.hy,p.hz,...p.h.flat(),p.hat,p.phones,p.lens,p.wrench,p.stamp,p.jar];cur.v=cur.v?cur.v.map((a,i)=>a+(v[i]-a)*(i>3&&dt?1-Math.exp(-dt*16):k)):v;
  cur.a=cur.a?cur.a.map((a,i)=>ang(a,[p.ix,p.oy,p.wz][i],k)):[p.ix,p.oy,p.wz];const c=cur.v,a=cur.a;
  root.position.y=c[0];head.rotation.set(c[1],c[2],c[3]);inner.rotation.x=a[0];outer.rotation.y=a[1];wheel.rotation.z=a[2];
  hands.forEach((h,i)=>{const q=c.slice(4+i*5,9+i*5);h.position.set(q[0],q[1],q[2]);h.rotation.set(q[4],0,q[3])});
  [cap,phones,lens,wrench,stamp,jar].forEach((g,i)=>vis(g,c[14+i]));vis(ant,1-c[14]);
  jar.position.set(0,-.62,1);bug.position.y=p.bug[0]+.03;bug.rotation.y=p.bug[1];note.position.set(p.note[0],p.note[1],p.note[2]);note.rotation.x=-.5;vis(note,p.note[3]);vis(tick,p.tick);
  parcel.position.set(p.parcel[0],p.parcel[1],p.parcel[2]);parcel.rotation.set(.12,.35+p.parcel[4]*.5,p.parcel[4]);vis(parcel,p.parcel[3]);
  const T_=st==='test'?o.tests||{pass:Math.floor(t%LOOP.test/LOOP.test*49),fail:0,total:48}:null,np=T_?Math.round(T_.pass/Math.max(1,T_.total)*48):0,nf=T_?Math.min(48-np,Math.max(T_.fail?1:0,Math.round(T_.fail/Math.max(1,T_.total)*48))):0;
  segs.forEach((m,i)=>{if(T_){const c=i<np?'#22d67a':i<np+nf?'#ff3b30':'#34383f';m.color.set(c);m.emissive.set(i<np+nf?c:'#000');m.emissiveIntensity=.55}else{const d=segDef(i);m.color.set(d==='shell'?shellHex:d==='teal'?'#1fb8a0':'#fff1dc');m.emissive.set('#000')}});
  glow.color.set(p.bulb);leds.forEach((l,i)=>l.material.color.set(['#3a2a24','#8dffd6','#ff3b30'][p.led[i]]));face(p.f,t)}
 [[root,'Gimbal'],[head,'Kopf'],[inner,'RingInnen'],[outer,'RingAussen'],[wheel,'Reifen'],[hands[0],'HandLinks'],[hands[1],'HandRechts'],[ant,'Antenne'],[scr,'Bildschirm']].forEach(([o,n])=>o.name=n);leds.forEach((l,i)=>l.material.name='led'+i);scr.material.name='screen';
 const nodes=[root,head,inner,outer,wheel,hands[0],hands[1],ant,cap,phones,lens,wrench,stamp,jar,bug,note,tick,parcel];
 // fasst alle festen Teile eines Knotens nach Material zusammen
 const bake=(node,keep=()=>false)=>{node.updateWorldMatrix(true,true);const inv=node.matrixWorld.clone().invert(),by=new Map(),all=[];
  const walk=o=>{for(const c of o.children){if(nodes.includes(c))continue;if(c.isMesh&&!keep(c)){by.has(c.material)||by.set(c.material,[]);by.get(c.material).push(c);all.push(c)}walk(c)}};walk(node);
  const out=[...by].map(([m,l])=>{const pos=[],nor=[],uv=[],idx=[];for(const c of l){const g=c.geometry,M4=inv.clone().multiply(c.matrixWorld),NM=new T.Matrix3().getNormalMatrix(M4),b=pos.length/3,P=g.attributes.position,Nn=g.attributes.normal,U=g.attributes.uv,v=new T.Vector3();
    for(let i=0;i<P.count;i++){v.fromBufferAttribute(P,i).applyMatrix4(M4);pos.push(v.x,v.y,v.z);v.fromBufferAttribute(Nn,i).applyMatrix3(NM).normalize();nor.push(v.x,v.y,v.z);if(m.name==='screen')uv.push(U.getX(i),U.getY(i))}
    if(g.index)for(const i of g.index.array)idx.push(b+i);else for(let i=0;i<P.count;i++)idx.push(b+i)}
   return{material:m,cast:l[0].castShadow,pos,nor,uv,idx}});return{parts:out,meshes:all}};
 return{root,head,scr,cv,segs,segDef,nodes,bake,tint,update,mats:{shell,teal,ivory}}}
export function makeStage(canvas,{size,dpr=1,preserve=false}){
 const r=new T.WebGLRenderer({canvas,alpha:true,antialias:true,preserveDrawingBuffer:preserve});r.setPixelRatio(dpr);r.setSize(size[0],size[1],false);r.setClearColor(0,0);r.toneMapping=T.NeutralToneMapping;r.toneMappingExposure=1.02;r.shadowMap.enabled=true;r.shadowMap.type=T.PCFShadowMap;
 const s=new T.Scene();s.environment=makeEnv(r);s.environmentIntensity=.72;
 const k=new T.DirectionalLight(0xfff0dd,2.1);k.position.set(-3,5.5,5);k.castShadow=true;k.shadow.mapSize.set(2048,2048);Object.assign(k.shadow.camera,{left:-2.4,right:2.4,top:2.4,bottom:-2.4,near:2,far:13});k.shadow.radius=5;k.shadow.normalBias=.02;k.shadow.bias=-.0004;s.add(k);
 const rim=new T.DirectionalLight(0x8fe9ff,1.2);rim.position.set(4,2,-4);s.add(rim);
 const bot=makeBot();s.add(bot.root);
 const sc=document.createElement('canvas');sc.width=sc.height=128;const x=sc.getContext('2d'),g=x.createRadialGradient(64,64,0,64,64,64);g.addColorStop(0,'rgba(0,0,0,.5)');g.addColorStop(.5,'rgba(0,0,0,.2)');g.addColorStop(1,'rgba(0,0,0,0)');x.fillStyle=g;x.fillRect(0,0,128,128);
 const sh=new T.Mesh(new T.PlaneGeometry(3,1.3),new T.MeshBasicMaterial({map:new T.CanvasTexture(sc),transparent:true,depthWrite:false}));sh.rotation.x=-Math.PI/2;sh.position.y=-1.98;s.add(sh);
 const cam=new T.PerspectiveCamera(26,size[0]/size[1],.1,50);cam.position.set(0,1.05,9.9);cam.lookAt(0,-.03,0);
 return{r,s,cam,bot,render(){const q=1-bot.root.position.y*1.6;sh.scale.setScalar(Math.max(.5,q));r.render(s,cam)}}}
