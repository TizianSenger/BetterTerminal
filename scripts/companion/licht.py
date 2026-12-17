# Berechnet das Umgebungslicht fuer FigureRenderer.java: licht.bin.gz (nur noetig, wenn du das Licht aendern willst)
import numpy as np,gzip
s2l=lambda c:np.where(c<=.04045,c/12.92,((c+.055)/1.055)**2.4)
hx=lambda h:s2l(np.array([(h>>16)&255,(h>>8)&255,h&255])/255)
B=[(7,5,-1,8,3,7,0xfff4e6),(2.2,8,-8,2,4,6,0xffffff),(1.6,7,8,1,1,5,0xbfe9ff),(8,2,0,-6,4,.9,0xffc9a0),(5,3,3,4,-8,4,0xffffff),(1.5,1.5,4,5,7,5,0xffffff)]
Q=[]
for w,h,x,y,z,i,c in B:
    P=np.array([x,y,z],float);n=-P/np.linalg.norm(P);r=np.cross([0,1,0],n);r/=np.linalg.norm(r);Q.append((P,n,r,np.cross(n,r),w/2,h/2,hx(c)*i))
def env(d):
    out=np.broadcast_to(hx(0x26282c),d.shape).copy();best=np.full(d.shape[:-1],1e9)
    for P,n,r,u,w,h,c in Q:
        dn=d@n;t=np.where(dn<-1e-6,(P@n)/np.where(dn<-1e-6,dn,-1),1e9);p=d*t[...,None]-P
        m=(np.abs(p@r)<w)&(np.abs(p@u)<h)&(t<best);out[m]=c;best[m]=t[m]
    return out
def octd(N):
    g=(np.arange(N)+.5)/N*2-1;x,y=np.meshgrid(g,g);z=1-abs(x)-abs(y);f=z<0;X=np.where(f,(1-abs(y))*np.where(x>=0,1,-1),x);Y=np.where(f,(1-abs(x))*np.where(y>=0,1,-1),y)
    d=np.stack([X,Y,z],-1).reshape(-1,3);return d/np.linalg.norm(d,axis=1,keepdims=True)
def ham(n):
    i=np.arange(n);v=np.zeros(n);f=.5;k=i.copy()
    while k.any():v+=f*(k&1);k>>=1;f/=2
    return(i+.5)/n,v
def filt(N,rough,n=700):
    d=octd(N);up=np.where(abs(d[:,1:2])<.9,[[0,1,0]],[[1,0,0]]);t=np.cross(up,d);t/=np.linalg.norm(t,axis=1,keepdims=True);b=np.cross(d,t);u,v=ham(n);acc=np.zeros_like(d);W=0
    for a,c in zip(u,v):
        ph=2*np.pi*a
        if rough is None: ct=np.sqrt(1-c);st=np.sqrt(c);L=t*(st*np.cos(ph))+b*(st*np.sin(ph))+d*ct;w=1
        else:
            A=rough*rough;ct=np.sqrt((1-c)/(1+(A*A-1)*c));st=np.sqrt(max(0,1-ct*ct));w=2*ct*ct-1
            if w<=0:continue
            H=t*(st*np.cos(ph))+b*(st*np.sin(ph))+d*ct;L=2*ct*H-d
        acc+=env(L)*w;W+=w
    return acc/W
R=[.04,.1,.16,.24,.3,.36,.45,.5,.8];N=96;out=[np.array([N,len(R)],'>i4').tobytes(),np.array(R,'>f4').tobytes()]
for r in [None]+R: out.append(np.clip(np.sqrt(filt(N,r)/8)*65535,0,65535).astype('>u2').tobytes())
open('licht.bin.gz','wb').write(gzip.compress(b''.join(out),9,mtime=0))
