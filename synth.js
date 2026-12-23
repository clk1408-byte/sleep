/* Generates each sound as a stereo WAV on the phone itself. Runs in a worker, so the screen never freezes. */
const RATE = 44100, PI2 = Math.PI * 2;
/* Loudness matching between sounds (measured). */
const LEVEL = {white:.57,pink:.31,brown:.61,grey:1.26,green:.85,fan:.44,aircon:.52,plane:.71,rain:.35,ocean:.64,stream:1.05,wind:.74};

let seed = (Math.random() * 4294967295) | 1;
const rnd = () => { seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5; return seed * 4.6566129e-10; }; // -1..1
const range = (a, b) => a + (b - a) * (rnd() * .5 + .5);

class PinkF { constructor(){ this.a=this.b=this.c=this.d=this.e=this.f=this.g=0; }
  run(){ const w = rnd();
    this.a=.99886*this.a+w*.0555179; this.b=.99332*this.b+w*.0750759; this.c=.969*this.c+w*.153852;
    this.d=.8665*this.d+w*.3104856; this.e=.55*this.e+w*.5329522; this.f=-.7616*this.f-w*.016898;
    const o=this.a+this.b+this.c+this.d+this.e+this.f+this.g+w*.5362; this.g=w*.115926; return o*.2; } }
class BrownF { constructor(){ this.y=0; } run(){ return this.y=.9965*this.y+.05*rnd(); } }

class Biquad { constructor(b0,b1,b2,a0,a1,a2){ this.b0=b0/a0; this.b1=b1/a0; this.b2=b2/a0; this.a1=a1/a0; this.a2=a2/a0; this.x1=this.x2=this.y1=this.y2=0; }
  run(x){ const y=this.b0*x+this.b1*this.x1+this.b2*this.x2-this.a1*this.y1-this.a2*this.y2+1e-20;
    this.x2=this.x1; this.x1=x; this.y2=this.y1; this.y1=y; return y; } }
const wc = f => { const w=PI2*f/RATE; return [Math.cos(w), Math.sin(w)]; };
const low = (f,q) => { const [c,s]=wc(f), a=s/(2*q); return new Biquad((1-c)/2,1-c,(1-c)/2,1+a,-2*c,1-a); };
const high = (f,q) => { const [c,s]=wc(f), a=s/(2*q); return new Biquad((1+c)/2,-1-c,(1+c)/2,1+a,-2*c,1-a); };
const band = (f,q) => { const [c,s]=wc(f), a=s/(2*q); return new Biquad(a,0,-a,1+a,-2*c,1-a); };
const peak = (f,q,db) => { const [c,s]=wc(f), a=s/(2*q), A=10**(db/40); return new Biquad(1+a*A,-2*c,1-a*A,1+a/A,-2*c,1-a/A); };
const lowShelf = (f,db) => { const [c,s0]=wc(f), A=10**(db/40), s=Math.sqrt(2*A)*s0;
  return new Biquad(A*(A+1-(A-1)*c+s),2*A*(A-1-(A+1)*c),A*(A+1-(A-1)*c-s),A+1+(A-1)*c+s,-2*(A-1+(A+1)*c),A+1+(A-1)*c-s); };
const highShelf = (f,db) => { const [c,s0]=wc(f), A=10**(db/40), s=Math.sqrt(2*A)*s0;
  return new Biquad(A*(A+1+(A-1)*c+s),-2*A*(A-1+(A+1)*c),A*(A+1+(A-1)*c-s),A+1-(A-1)*c+s,2*(A-1-(A+1)*c),A+1-(A-1)*c-s); };

/* Filter whose frequency can move while it runs. */
class Svf { constructor(){ this.i1=this.i2=this.low=this.band=0; }
  run(x,g,k){ const a=1/(1+g*(g+k)), v3=x-this.i2, v1=a*this.i1+g*a*v3, v2=this.i2+g*v1;
    this.i1=2*v1-this.i1; this.i2=2*v2-this.i2; this.low=v2; this.band=v1; } }
const tanG = hz => { const x=Math.PI*hz/RATE; return x+x*x*x/3; };

/* Glides to a new random value every few seconds. */
class Drift { constructor(a,b,s0,s1){ Object.assign(this,{a,b,s0,s1,n:0,len:0}); this.from=this.to=range(a,b); }
  step(k){ this.n+=k; if(this.n>=this.len){ this.from=this.to; this.to=range(this.a,this.b); this.n=0; this.len=range(this.s0,this.s1)*RATE; }
    const p=this.n/this.len; return this.from+(this.to-this.from)*p*p*(3-2*p); } }

/* Short ringing tones: raindrops and bubbles. */
class Drops { constructor(n){ this.n=n; this.k=0; for(const f of ['re','im','c','s','d','pl','pr','on']) this[f]=new Float64Array(n); this.l=this.r=0; }
  add(hz,decay,amp,pan,rise){ const i=this.k; this.k=(i+1)%this.n; const w=PI2*hz/RATE, m=Math.exp(-1/(decay*RATE));
    this.c[i]=Math.cos(w)*m; this.s[i]=Math.sin(w)*m; this.re[i]=amp; this.im[i]=0; this.d[i]=w*rise/RATE;
    this.pl[i]=Math.sqrt(.5-pan*.5); this.pr[i]=Math.sqrt(.5+pan*.5); this.on[i]=1; }
  tick(){ let l=0,r=0; for(let i=0;i<this.n;i++){ if(!this.on[i]) continue;
      const c=this.c[i], s=this.s[i], x=this.re[i]*c-this.im[i]*s, y=this.re[i]*s+this.im[i]*c, d=this.d[i];
      this.re[i]=x; this.im[i]=y;
      if(d){ const m=1-.5*d*d; this.c[i]=(c-s*d)*m; this.s[i]=(s+c*d)*m; }
      l+=y*this.pl[i]; r+=y*this.pr[i]; if(x*x+y*y<1e-9) this.on[i]=0; }
    this.l=l; this.r=r; } }

const two = f => [f(), f()];
/* Each maker returns tick(o): writes one stereo sample to o[0], o[1]. */
const MAKE = {
  white: () => o => { o[0]=rnd()*.3; o[1]=rnd()*.3; },
  pink: () => { const [a,b]=two(()=>new PinkF()), [h,j]=two(()=>high(20,.7)); return o => { o[0]=h.run(a.run()); o[1]=j.run(b.run()); }; },
  brown: () => { const [a,b]=two(()=>new BrownF()), [h,j]=two(()=>high(22,.7)); return o => { o[0]=h.run(a.run()); o[1]=j.run(b.run()); }; },
  grey: () => { const f=two(()=>[high(30,.7),lowShelf(110,17),lowShelf(400,5),peak(3300,.8,-6),highShelf(9500,6)]);
    return o => { for(let c=0;c<2;c++){ let x=rnd()*.1; for(let i=0;i<5;i++) x=f[c][i].run(x); o[c]=x; } }; },
  green: () => { const [a,b]=two(()=>band(500,.55)), [c,d]=two(()=>low(1800,.6)); return o => { o[0]=c.run(a.run(rnd())); o[1]=d.run(b.run(rnd())); }; },
  fan: () => { const [a,b]=two(()=>new PinkF()), [la,lb]=two(()=>low(1100,.6)), [pa,pb]=two(()=>peak(260,1.1,6)), [aa,ab]=two(()=>band(2600,.6));
    const sp=new Drift(21.6,22.4,4,9); let ph=0,hz=22,n=0;
    return o => { if(!(n++&255)) hz=sp.step(256); ph+=hz/RATE; if(ph>=1) ph-=1; const w=PI2*ph;
      const chop=1+.13*Math.sin(w), hum=.022*Math.sin(3*w)+.03*Math.sin(5*w+1), x=a.run(), y=b.run();
      o[0]=(pa.run(la.run(x))+.22*aa.run(x))*chop+hum; o[1]=(pb.run(lb.run(y))+.22*ab.run(y))*chop+hum; }; },
  aircon: () => { const [a,b]=two(()=>new BrownF()), [c,d]=two(()=>new PinkF()), [ha,hb]=two(()=>high(45,.7)), [va,vb]=two(()=>band(900,.45));
    const air=new Drift(.85,1.1,3,8); let ph=0,g=1,n=0;
    return o => { if(!(n++&255)) g=air.step(256); ph+=60/RATE; if(ph>=1) ph-=1; const w=PI2*ph;
      const hum=.018*Math.sin(w)+.035*Math.sin(2*w)+.01*Math.sin(4*w+.6);
      o[0]=.55*ha.run(a.run())+.9*g*va.run(c.run())+hum; o[1]=.55*hb.run(b.run())+.9*g*vb.run(d.run())+hum; }; },
  plane: () => { const [a,b]=two(()=>new BrownF()), [c,d]=two(()=>new PinkF()), [ha,hb]=two(()=>high(40,.7)), [pa,pb]=two(()=>peak(110,1.2,7)), [ca,cb]=two(()=>low(2400,.5));
    let p1=0,p2=0; // two engines slightly apart: a slow throb
    return o => { p1=(p1+87/RATE)%1; p2=(p2+87.23/RATE)%1; const e=.02*(Math.sin(PI2*p1)+Math.sin(PI2*p2));
      o[0]=.6*pa.run(ha.run(a.run()))+.35*ca.run(c.run())+e; o[1]=.6*pb.run(hb.run(b.run()))+.35*cb.run(d.run())+e; }; },
  rain: () => { const [a,b]=two(()=>new PinkF()), [c,d]=two(()=>new BrownF()), [ha,hb]=two(()=>high(350,.6)), [sa,sb]=two(()=>highShelf(3000,5));
    const heavy=new Drift(.8,1.15,5,14), dr=new Drops(40); let g=1,n=0;
    return o => { if(!(n++&255)) g=heavy.step(256);
      if(rnd()*.5+.5<170*g/RATE){ const q=range(0,1); dr.add(range(900,5200),range(.0015,.006),.03+.16*q**4,range(-.9,.9),0); }
      dr.tick();
      o[0]=.75*g*sa.run(ha.run(a.run()))+.1*c.run()+dr.l; o[1]=.75*g*sb.run(hb.run(b.run()))+.1*d.run()+dr.r; }; },
  ocean: () => { const [a,b]=two(()=>new PinkF()), [c,d]=two(()=>new BrownF()), [fa,fb]=two(()=>new Svf());
    const waves=[]; const start=t=>waves.push({t,len:range(11,16),size:range(.7,1),pan:range(-.3,.3)});
    start(.12); let wait=7,gl=0,gr=0,tl=0,tr=0,cut=400,n=0;
    return o => { if(!(n++&63)){ const dt=64/RATE; wait-=dt; if(wait<=0){ start(0); wait=range(7.5,11.5); }
        tl=tr=0; let bright=0;
        for(const w of waves){ w.t+=dt/w.len; const x=Math.min(1,w.t); let e;
          if(x<.36){ const u=x/.36; e=(u*u*(3-2*u))**2; } else { const u=(x-.36)/.64; e=(1-u)**2*Math.exp(-1.2*u); } // builds, then washes back
          e*=w.size; tl+=e*(1-w.pan); tr+=e*(1+w.pan); bright=Math.max(bright,e); }
        if(waves[0]&&waves[0].t>=1) waves.shift();
        cut+=(350+4200*bright-cut)*.05; }
      gl+=(tl-gl)*.0008; gr+=(tr-gr)*.0008; const g=tanG(cut); fa.run(a.run(),g,1.4); fb.run(b.run(),g,1.4);
      o[0]=fa.low*(.12+gl)+c.run()*(.1+.16*gl); o[1]=fb.low*(.12+gr)+d.run()*(.1+.16*gr); }; },
  stream: () => { const [a,b]=two(()=>new PinkF()), [ba,bb]=two(()=>band(1100,.5)), [la,lb]=two(()=>low(3800,.6));
    const flow=new Drift(.5,1.4,.4,1.8), bub=new Drops(48); let g=1,n=0;
    return o => { if(!(n++&255)) g=flow.step(256);
      if(rnd()*.5+.5<75*g/RATE) bub.add(380+1500*range(0,1)**2,range(.008,.03),range(.015,.075),range(-.8,.8),range(1,9));
      bub.tick(); const k=.55*(.85+.15*g);
      o[0]=k*la.run(ba.run(a.run()))+bub.l; o[1]=k*lb.run(bb.run(b.run()))+bub.r; }; },
  wind: () => { const [a,b]=two(()=>new PinkF()), [c,d]=two(()=>new BrownF()), [fa,fb]=two(()=>new Svf());
    const gust=new Drift(.15,1,2.5,7), side=new Drift(-.25,.25,3,8); let v=.5,vT=.5,p=0,n=0;
    return o => { if(!(n++&63)){ vT=gust.step(64); p=side.step(64); } v+=(vT-v)*.0005;
      const g=tanG(220+480*v), m=.18+.95*v*v; fa.run(a.run(),g,.7); fb.run(b.run(),g*1.06,.7);
      o[0]=fa.band*m*(1-p)+.16*c.run()*(.5+v); o[1]=fb.band*m*(1+p)+.16*d.run()*(.5+v); }; }
};

const limit = x => { const a=Math.abs(x); return a<=.7 ? x : Math.sign(x)*(.7+.3*Math.tanh((a-.7)/.3)); };

/* sec: length. fade: seconds of fade-in at the start and fade-out at the end. They are shaped so that one copy's
   ending laid over the next copy's beginning keeps a constant loudness. */
function makeWav(id, sec, fade) {
  const tick=MAKE[id](), g=LEVEL[id]*32000, N=Math.round(sec*RATE), F=fade*RATE, o=[0,0], parts=[];
  for(let i=0;i<RATE;i++) tick(o);                      // let the filters settle
  const h=new DataView(new ArrayBuffer(44)), s=(p,t)=>[...t].forEach((c,i)=>h.setUint8(p+i,c.charCodeAt(0)));
  s(0,'RIFF'); h.setUint32(4,36+N*4,true); s(8,'WAVEfmt '); h.setUint32(16,16,true); h.setUint16(20,1,true); h.setUint16(22,2,true);
  h.setUint32(24,RATE,true); h.setUint32(28,RATE*4,true); h.setUint16(32,4,true); h.setUint16(34,16,true); s(36,'data'); h.setUint32(40,N*4,true);
  parts.push(h.buffer);
  for(let p=0;p<N;p+=RATE*10){ const n=Math.min(RATE*10,N-p), b=new Int16Array(n*2);
    for(let i=0;i<n;i++){ tick(o); const t=p+i; let e=1;
      if(t<F) e=Math.sin(Math.PI/2*t/F); else if(t>N-F) e=Math.sin(Math.PI/2*(N-t)/F);
      b[2*i]=limit(o[0]*g/32000)*32000*e+(rnd()+rnd())*.5; b[2*i+1]=limit(o[1]*g/32000)*32000*e+(rnd()+rnd())*.5; }
    parts.push(b.buffer); }
  return new Blob(parts,{type:'audio/wav'});
}
self.onmessage = e => { const {id,sec,fade}=e.data; self.postMessage({id,blob:makeWav(id,sec,fade)}); };
