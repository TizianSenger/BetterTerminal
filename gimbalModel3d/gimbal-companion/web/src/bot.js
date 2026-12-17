import * as T from 'three';
export const STATES=['idle','build','ok','error','roll','sleep'];
export const LOOP={idle:4,build:2,ok:2,error:2,roll:2,sleep:4};
const TAU=Math.PI*2,S=Math.sin,C=Math.cos;
const A=.96,B=.8,D=.78,N=3.1;
const surfZ=(x,y,k=1)=>{const v=1-Math.abs(x/(A*k))**N-Math.abs(y/(B*k))**N;return v>0?D*k*v**(1/N):0};
function shellGeo(){const g=new T.SphereGeometry(1,128,96),p=g.attributes.position,n=g.attributes.normal;
 for(let i=0;i<p.count;i++){const x=p.getX(i),y=p.getY(i),z=p.getZ(i);
  const r=(Math.abs(x/A)**N+Math.abs(y/B)**N+Math.abs(z/D)**N)**(-1/N),X=x*r,Y=y*r,Z=z*r;p.setXYZ(i,X,Y,Z);
  const f=(q,a)=>Math.sign(q)*Math.abs(q/a)**(N-1)/a;const v=new T.Vector3(f(X,A),f(Y,B),f(Z,D)).normalize();n.setXYZ(i,v.x,v.y,v.z)}
 return g}
// rounded-rect direction -> radius helper (superellipse outline of the screen)
const SW=.7,SH=.5,SN=4,SY=.03;
const edge=a=>{const c=C(a),s=S(a),r=(Math.abs(c/SW)**SN+Math.abs(s/SH)**SN)**(-1/SN);return[c*r,s*r]};
function screenGeo(){const R=28,Q=128,pos=[],uv=[],idx=[];
 for(let i=0;i<=R;i++)for(let j=0;j<=Q;j++){const t=i/R,[ex,ey]=edge(j/Q*TAU),x=ex*t,y=ey*t;
  pos.push(x,y+SY,surfZ(x,y+SY)-.045+.075*(1-t**6));uv.push(.5+x/(2*SW),.5+y/(2*SH))}
 for(let i=0;i<R;i++)for(let j=0;j<Q;j++){const a=i*(Q+1)+j,b=a+Q+1;idx.push(a,b,b+1,a,b+1,a+1)}
 const g=new T.BufferGeometry();g.setAttribute('position',new T.Float32BufferAttribute(pos,3));g.setAttribute('uv',new T.Float32BufferAttribute(uv,2));g.setIndex(idx);g.computeVertexNormals();return g}
function rimGeo(k,r){const pts=[];for(let j=0;j<140;j++){const[x,y]=edge(j/140*TAU);pts.push(new T.Vector3(x*k,y*k+SY,surfZ(x*k,y*k+SY)+.004))}
 return new T.TubeGeometry(new T.CatmullRomCurve3(pts,true),280,r,14,true)}
function band(ri,ro,w,b){const h=w/2,p=[],arc=(cx,cy,a0)=>{for(let i=0;i<=5;i++){const a=a0+i/5*Math.PI/2;p.push(new T.Vector2(cx+b*C(a),cy+b*S(a)))}};
 arc(ro-b,-h+b,-Math.PI/2);arc(ro-b,h-b,0);arc(ri+b,h-b,Math.PI/2);arc(ri+b,-h+b,Math.PI);p.push(p[0].clone());
 const g=new T.LatheGeometry(p,180);g.rotateX(Math.PI/2);return g}
function capsule(r,w,d,s=24){const g=new T.CylinderGeometry(r,r,w,s*2);return g}
export function makeEnv(renderer){const s=new T.Scene();s.background=new T.Color(0x26282c);
 const box=(w,h,x,y,z,i,c=0xffffff)=>{const m=new T.Mesh(new T.PlaneGeometry(w,h),new T.MeshBasicMaterial({color:new T.Color(c).multiplyScalar(i),side:2}));m.position.set(x,y,z);m.lookAt(0,0,0);s.add(m)};
 box(7,5,-1,8,3,7,0xfff4e6);box(2.2,8,-8,2,4,6,0xffffff);box(1.6,7,8,1,1,5,0xbfe9ff);box(8,2,0,-6,4,.9,0xffc9a0);box(5,3,3,4,-8,4,0xffffff);box(1.5,1.5,4,5,7,5,0xffffff);
 const p=new T.PMREMGenerator(renderer),t=p.fromScene(s,.03).texture;p.dispose();return t}
export function makeBot(){
 const root=new T.Group(),M=(c,o={})=>new T.MeshPhysicalMaterial({color:c,roughness:.4,...o});
 const shell=M(0xff5a26,{roughness:.36,clearcoat:.8,clearcoatRoughness:.16}),metal=M(0xe9d3b0,{metalness:1,roughness:.24}),dark=M(0x1d2026,{roughness:.5,metalness:.35}),rubber=M(0x24272e,{roughness:.78}),ivory=M(0xfff1dc,{roughness:.45,clearcoat:.4,clearcoatRoughness:.3}),mark=M(0x3a3026,{roughness:.7}),glow=new T.MeshBasicMaterial({color:0x8dffd6});
 const add=(p,g,m,x=0,y=0,z=0)=>{const o=new T.Mesh(g,m);o.position.set(x,y,z);o.castShadow=o.receiveShadow=true;p.add(o);return o};
 // rings
 const inner=new T.Group(),outer=new T.Group(),wheel=new T.Group(),head=new T.Group();root.add(inner,head);head.scale.setScalar(1.1);inner.add(outer);outer.add(wheel);
 add(inner,band(1.33,1.45,.2,.03),metal);
 for(let i=0;i<72;i++){const a=i/72*TAU,l=i%6===0;for(const z of[.1,-.1]){const m=add(inner,new T.BoxGeometry(l?.075:.042,l?.016:.01,.006),mark);m.castShadow=false;const r=1.45-.018-(l?.0375:.021);m.position.set(C(a)*r,S(a)*r,z);m.rotation.z=a}}
 for(const s of[1,-1]){const p=add(inner,new T.CylinderGeometry(.055,.055,.2,32),dark,0,s*1.52,0);const k=add(inner,new T.CylinderGeometry(.1,.1,.05,40),shell,0,s*1.475,0)}
 add(wheel,band(1.6,1.7,.36,.04),ivory);add(wheel,band(1.69,1.78,.3,.04),rubber);
 for(let i=0;i<36;i++){const a=i/36*TAU,m=add(wheel,new T.BoxGeometry(.07,.17,.31),rubber);m.position.set(C(a)*1.785,S(a)*1.785,0);m.rotation.z=a}
 for(let i=0;i<4;i++){const a0=i/4*TAU+.35;for(const s of[1,-1]){const g=new T.RingGeometry(1.625,1.675,40,1,a0,.62),m=add(wheel,g,new T.MeshPhysicalMaterial({color:i%2?0x1fb8a0:0xff5a26,roughness:.5,side:2}),0,0,s*.1815);m.castShadow=false}}
 for(let i=0;i<8;i++){const a=i/8*TAU;for(const s of[1,-1]){const m=add(wheel,new T.CylinderGeometry(.026,.026,.02,6),metal,C(a)*1.65,S(a)*1.65,s*.185);m.rotation.x=Math.PI/2}}
 // head
 add(head,shellGeo(),shell);add(head,rimGeo(1.075,.05),dark);add(head,rimGeo(1.0,.022),metal);
 const cv=document.createElement('canvas');cv.width=704;cv.height=512;const tex=new T.CanvasTexture(cv);tex.colorSpace=T.SRGBColorSpace;tex.anisotropy=8;
 const scr=add(head,screenGeo(),new T.MeshPhysicalMaterial({color:0x06080b,roughness:.22,clearcoat:1,clearcoatRoughness:.04,envMapIntensity:.55,emissive:0xffffff,emissiveMap:tex,emissiveIntensity:1.15}));scr.castShadow=false;
 // seam around the shell, ears
 const seam=[];for(let j=0;j<120;j++){const a=j/120*TAU,c=C(a),s=S(a),r=(Math.abs(c/A)**N+Math.abs(s/B)**N+Math.abs(.16/D)**N)**(-1/N);const q=(1-Math.abs(.16/D)**N)**(1/N);const r0=(Math.abs(c/A)**N+Math.abs(s/B)**N)**(-1/N)*q;seam.push(new T.Vector3(c*r0,s*r0,-.16))}
 add(head,new T.TubeGeometry(new T.CatmullRomCurve3(seam,true),240,.011,8,true),dark);
 for(const s of[1,-1]){const ear=new T.Group();ear.position.x=s*.95;ear.rotation.z=-s*Math.PI/2;head.add(ear);
  add(ear,new T.CylinderGeometry(.25,.28,.1,56),dark,0,.02,0);add(ear,new T.CylinderGeometry(.2,.215,.07,56),metal,0,.095,0);add(ear,new T.TorusGeometry(.2,.02,12,56),metal,0,.13,0).rotation.x=Math.PI/2;add(ear,new T.CylinderGeometry(.145,.145,.05,48),shell,0,.14,0);add(ear,new T.CylinderGeometry(.055,.055,.3,28),dark,0,.26,0);
  for(let i=0;i<6;i++){const a=i/6*TAU;add(ear,new T.CylinderGeometry(.017,.017,.02,6),dark,C(a)*.245,.075,S(a)*.245)}}
 // antenna
 add(head,new T.CylinderGeometry(.13,.16,.06,40),dark,0,.81,0);add(head,new T.CylinderGeometry(.022,.028,.2,20),metal,0,.92,0);const bulb=add(head,new T.SphereGeometry(.062,32,24),glow,0,1.05,0);bulb.castShadow=false;
 // chin leds
 const leds=[-1,0,1].map(i=>{const x=i*.1,y=-.655,m=add(head,new T.SphereGeometry(.023,16,12),new T.MeshBasicMaterial(),x,y,surfZ(x,y)+.004);m.castShadow=false;return m});
 // hands
 const hands=[-1,1].map(s=>{const h=new T.Group();root.add(h);const p=add(h,new T.SphereGeometry(.16,40,32),ivory);p.scale.set(1,1.08,.86);
  for(const i of[-1,0,1]){const f=add(h,new T.CapsuleGeometry(.048,.06,8,20),ivory,i*.078,.135,.02);f.rotation.z=-i*.22}
  const th=add(h,new T.CapsuleGeometry(.048,.06,8,20),ivory,-s*.155,.0,.04);th.rotation.z=s*.95;
  add(h,new T.TorusGeometry(.125,.03,14,48),dark,0,-.12,0).rotation.x=Math.PI/2;return h});
 // face
 const g=cv.getContext('2d');let key='';
 function face(f,t){const k=JSON.stringify(f,(a,b)=>typeof b=='number'?Math.round(b*100)/100:b);if(k===key)return;key=k;
  const W=704,H=512,c=f.c;g.shadowBlur=0;g.fillStyle='#071014';g.fillRect(0,0,W,H);
  const r=g.createRadialGradient(W/2,H*.5,20,W/2,H*.5,380);r.addColorStop(0,f.bg);r.addColorStop(1,'#04070a');g.fillStyle=r;g.fillRect(0,0,W,H);
  g.save();g.translate(W/2+f.lx*40,H/2+f.ly*28);g.scale(1.2,1.2);g.translate(0,-6);g.fillStyle=g.strokeStyle=c;g.shadowColor=c;g.shadowBlur=30;g.lineCap=g.lineJoin='round';g.lineWidth=26;
  for(const s of[-1,1]){const x=s*128,y=-34;g.beginPath();
   if(f.e==='block'){const h=Math.max(14,142*f.open),w=78+(1-f.open)*18;g.roundRect(x-w/2,y-h/2,w,h,Math.min(26,h/2));g.fill();
    if(f.open>.5){g.shadowBlur=0;g.fillStyle='#f4fffb';g.beginPath();g.roundRect(x-22,y-h/2+16,22,30*f.open,9);g.fill();g.fillStyle=c;g.shadowBlur=30}}
   if(f.e==='smile'){g.moveTo(x-50,y+26);g.quadraticCurveTo(x,y-62,x+50,y+26);g.stroke()}
   if(f.e==='sleep'){g.moveTo(x-46,y+12);g.quadraticCurveTo(x,y+42,x+46,y+12);g.stroke()}
   if(f.e==='x'){g.moveTo(x-s*-38,y-44);g.lineTo(x+s*-38,y);g.lineTo(x-s*-38,y+44);g.stroke()}
   if(f.e==='prompt'){if(s<0){g.moveTo(x-34,y-52);g.lineTo(x+34,y);g.lineTo(x-34,y+52);g.stroke()}else if(f.open>.5){g.roundRect(x-52,y+32,104,28,10);g.fill()}}}
  g.lineWidth=15;g.beginPath();
  if(f.m==='smile'){g.moveTo(-30,66);g.quadraticCurveTo(0,96,30,66);g.stroke()}
  if(f.m==='open'){g.moveTo(-52,58);g.lineTo(52,58);g.quadraticCurveTo(46,124,0,124);g.quadraticCurveTo(-46,124,-52,58);g.closePath();g.fill();g.shadowBlur=0;g.fillStyle='#ff7d6b';g.beginPath();g.ellipse(0,110,24,13,0,0,TAU);g.fill()}
  if(f.m==='wave'){g.moveTo(-54,88);for(let i=0;i<=3;i++)g.lineTo(-54+i*36,i%2?72:96);g.stroke()}
  if(f.m==='o'){g.ellipse(0,84,11+f.o*5,10+f.o*8,0,0,TAU);g.fill()}
  if(f.m==='bar'){g.lineWidth=5;g.roundRect(-120,70,240,34,12);g.stroke();for(let i=0;i<Math.floor(f.p*8+.001);i++){g.beginPath();g.roundRect(-110+i*28,79,21,16,4);g.fill()}}
  if(f.b){g.shadowBlur=18;g.shadowColor=g.fillStyle='#ff8f86';for(const s of[-1,1]){g.beginPath();g.ellipse(s*216,62,30,16,0,0,TAU);g.globalAlpha=f.b;g.fill()}g.globalAlpha=1}
  g.restore();g.shadowBlur=0;g.fillStyle='rgba(0,0,0,.2)';for(let y=0;y<H;y+=6)g.fillRect(0,y,W,2);tex.needsUpdate=true}
 const MINT='#7dffd2';
 // pose: pure function of state and time, periodic with LOOP[state]
 function pose(st,t,look){const L=LOOP[st],w=TAU/L*t,f={c:MINT,bg:'#0d2a2a',e:'block',m:'smile',open:1,lx:look.x,ly:look.y,b:0,o:0,p:0};
  const p={y:.05*S(w),hx:-look.y*-.16,hy:look.x*.42,hz:0,ix:-.42+.1*S(w),oy:.52+.14*C(w),wz:.12*S(w),h:[[-.6,-.8+.03*S(w+1),.6,.35,0],[.6,-.8+.03*S(w+2),.6,-.35,0]],led:[0,0,0],f,bulb:MINT};
  if(st==='idle'){const bl=x=>{const d=Math.abs(t%L-x);return d<.1?d/.1:1};f.open=Math.min(bl(1.3),bl(3.1),bl(3.35));p.hz=.035*S(w);p.led=[1,0,0]}
  if(st==='build'){p.ix=w;p.oy=w+.6;p.wz=0;p.hx=.06;p.hy=look.x*.2;p.y=.04*S(2*w);f.e='prompt';f.m='bar';f.lx=look.x*.2;f.ly=0;f.open=(t*2)%1<.55?1:0;f.p=Math.floor((t%L)/L*9)/8;p.led=[0,1,2].map(i=>Math.floor(t*6)%3===i?1:0);
   p.h[0][1]+=.07*Math.abs(S(w*3));p.h[1][1]+=.07*Math.abs(C(w*3))}
  if(st==='ok'){const j=Math.abs(S(w));p.y=.2*j;p.hz=.13*S(w);p.hx=-.1;p.ix=-.5+.16*S(w);p.oy=.62*S(w);f.e='smile';f.m='open';f.b=.95;p.led=[1,1,1];p.h=[[-.9,-.42+.16*j,.82,.45+.25*S(2*w),0],[.9,-.42+.16*j,.82,-.45+.25*S(2*w),0]]}
  if(st==='error'){const j=S(w*12)*.035;p.y=-.04;p.hz=j+.05;p.hx=.1;p.ix=-.3+.16*S(w*6);p.oy=.5+.16*S(w*8);f.c=p.bulb='#ff6f61';f.bg='#34100f';f.e='x';f.m='wave';f.lx=look.x*.3;f.ly=0;p.led=[2,2,2].map(v=>(t*2)%1<.5?2:0);p.h=[[-.72,-.36+.02*S(w*9),.82,-.3,0],[.72,-.36+.02*C(w*9),.82,.3,0]]}
  if(st==='roll'){p.ix=.05*S(w*2);p.oy=.34;p.wz=-w;p.y=.015*S(4*w);p.hy=.42+look.x*.1;p.hz=-.07+.02*S(2*w);f.lx=.55;f.b=.55;p.led=[0,1,2].map(i=>Math.floor(t*4)%3===i?1:0);p.h=[[-.62,-.78+.06*S(2*w),.58-.1*S(2*w),.3,0],[.66,-.76-.06*S(2*w),.58+.1*S(2*w),-.3,0]]}
  if(st==='sleep'){const b=S(w);p.y=-.1+.035*b;p.hx=.24+.03*b;p.hy=0;p.hz=.15;p.ix=-1.02+.04*b;p.oy=.2;f.e='sleep';f.m='o';f.o=b;f.lx=f.ly=0;f.c='#63c9d8';f.bg='#0a1b24';p.bulb='#2c6f78';p.h=[[-.4,-.86+.03*b,.66,-.5,0],[.4,-.86+.03*b,.66,.5,0]]}
  return p}
 const cur={};const ang=(a,b,k)=>{let d=(b-a)%TAU;if(d>Math.PI)d-=TAU;if(d<-Math.PI)d+=TAU;return a+d*k};
 function update(st,t,look={x:0,y:0},dt=0){const p=pose(st,t,look),k=dt&&cur.v?1-Math.exp(-dt*9):1;
  const v=[p.y,p.hx,p.hy,p.hz,...p.h.flat()];cur.v=cur.v?cur.v.map((a,i)=>a+(v[i]-a)*k):v;
  cur.a=cur.a?cur.a.map((a,i)=>ang(a,[p.ix,p.oy,p.wz][i],k)):[p.ix,p.oy,p.wz];const c=cur.v,a=cur.a;
  root.position.y=c[0];head.rotation.set(c[1],c[2],c[3]);inner.rotation.x=a[0];outer.rotation.y=a[1];wheel.rotation.z=a[2];
  hands.forEach((h,i)=>{const q=c.slice(4+i*5,9+i*5);h.position.set(q[0],q[1],q[2]);h.rotation.z=q[3]});
  glow.color.set(p.bulb);leds.forEach((l,i)=>l.material.color.set(['#5b2413','#8dffd6','#ff3b30'][p.led[i]]));face(p.f,t)}
 [[root,'Gimbal'],[head,'Kopf'],[inner,'RingInnen'],[outer,'RingAussen'],[wheel,'Reifen'],[hands[0],'HandLinks'],[hands[1],'HandRechts'],[scr,'Bildschirm'],[bulb,'Antennenlicht']].forEach(([o,n])=>o.name=n);leds.forEach((l,i)=>l.name='LED'+i);
 return{root,update,head,inner,outer,wheel,hands,scr,bulb,leds,cv,pose}}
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
