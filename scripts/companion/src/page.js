import {makeStage,LOOP,THEMES} from './bot.js';
{const $=i=>document.getElementById(i),cv=$('bot'),RM=matchMedia('(prefers-reduced-motion:reduce)').matches;
const dpr=Math.min(2,devicePixelRatio||1),st=makeStage(cv,{size:[640,640],dpr,preserve:true});
let state='idle',yaw=-.16,pitch=0,vy=0,drag=null,look={x:0,y:0},tg={x:0,y:0},last=0,T=0,spin=0,wheel=0,back=0;const O={hat:false,phones:false},val=i=>+$(i).value/100;
const btns=[...document.querySelectorAll('[data-k]')];
const set=s=>{state=s;T=0;back=0;btns.forEach(b=>b.setAttribute('aria-pressed',b.dataset.k===s));$('say').textContent=btns.find(b=>b.dataset.k===s).dataset.t;if(RM)draw(.016)};
const cols=[...document.querySelectorAll('[data-c]')],paint=c=>{st.bot.tint(THEMES[c]);cols.forEach(b=>b.setAttribute('aria-pressed',b.dataset.c===c));if(RM)draw(.016)};cols.forEach(b=>b.addEventListener('click',()=>paint(b.dataset.c)));paint('orange');
for(const k of['hat','phones'])$(k).addEventListener('click',()=>{O[k]=!O[k];O[k==='hat'?'phones':'hat']=false;for(const q of['hat','phones'])$(q).setAttribute('aria-pressed',O[q]);if(RM)draw(.016)});
for(const i of['prog','load','fail'])$(i).addEventListener('input',()=>{if(i==='fail'?state!=='test':i==='load'?state!=='build':state!=='build'&&state!=='test')set(i==='fail'?'test':'build');if(RM)draw(.016)});
btns.forEach(b=>b.addEventListener('click',()=>set(b.dataset.k)));
addEventListener('pointermove',e=>{const r=cv.getBoundingClientRect();if(drag){vy=(e.clientX-drag.x)*.011;yaw+=vy;pitch=Math.max(-.5,Math.min(.6,pitch+(e.clientY-drag.y)*.006));drag={x:e.clientX,y:e.clientY};if(RM)draw(.016);return}
 tg={x:Math.max(-1,Math.min(1,(e.clientX-r.left-r.width/2)/(r.width*.6))),y:Math.max(-1,Math.min(1,(e.clientY-r.top-r.height/2)/(r.height*.6)))}});
cv.addEventListener('pointerdown',e=>{drag={x:e.clientX,y:e.clientY};cv.setPointerCapture(e.pointerId)});
for(const n of['pointerup','pointercancel'])cv.addEventListener(n,()=>drag=null);
cv.addEventListener('keydown',e=>{const d={ArrowLeft:-.2,ArrowRight:.2}[e.key];if(d){yaw+=d;e.preventDefault();if(RM)draw(.016)}});
const minis=[...document.querySelectorAll('canvas[data-mini]')].map(c=>{const n=+c.dataset.mini;c.width=c.height=n*dpr;const x=c.getContext('2d');x.imageSmoothingQuality='high';return[c,x]});
function draw(dt){T+=dt;const k=1-Math.exp(-dt*7);look.x+=(tg.x-look.x)*k;look.y+=(tg.y-look.y)*k;
 if(!drag){yaw+=vy;vy*=.93;pitch*=1-k*.35}
 if(!drag&&Math.abs(vy)>.2&&state!=='dizzy'){const s=state;set('dizzy');back=4;draw.prev=s}if(back&&(back-=dt)<=0){back=0;set(draw.prev||'idle')}
 spin+=dt*Math.PI*(.35+1.5*val('load'));const all=48,done=Math.round(val('prog')*all),bad=Math.round(done*val('fail'));
 st.bot.root.rotation.set(pitch,yaw,0);st.bot.update(state,T%(LOOP[state]*1e3),look,RM?0:dt,{...O,progress:val('prog'),spin,tests:{pass:done-bad,fail:bad,total:all}});st.render();
 for(const[c,x]of minis){x.clearRect(0,0,c.width,c.height);x.drawImage(cv,0,0,c.width,c.height)}}
set('idle');
window.__step=draw;window.__set=set;
if(RM)draw(.016);else if(!window.__test)requestAnimationFrame(function f(t){const dt=Math.min(.05,(t-last)/1e3||.016);last=t;draw(dt);requestAnimationFrame(f)});
}
