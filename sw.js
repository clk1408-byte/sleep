/* Keeps the app working without internet. Shows the newest version when online, the saved one when not. */
const C='sleep-sounds', FILES=['./','synth.js','manifest.webmanifest','icon-180.png','icon-192.png','icon-512.png'];
self.addEventListener('install',e=>e.waitUntil(caches.open(C).then(c=>c.addAll(FILES.map(f=>new Request(f,{cache:'no-cache'})))).then(()=>self.skipWaiting())));
self.addEventListener('activate',e=>e.waitUntil(self.clients.claim()));
self.addEventListener('fetch',e=>{ const r=e.request;
  if(r.method!=='GET'||r.url.endsWith('.apk')||!r.url.startsWith(self.registration.scope)) return;
  e.respondWith((async()=>{ const c=await caches.open(C), saved=await c.match(r,{ignoreSearch:true});
    const fresh=fetch(r.url,{cache:'no-cache'}).then(x=>{ if(x.ok) c.put(r,x.clone()); return x; });
    if(!saved) return fresh; fresh.catch(()=>{});
    return Promise.race([fresh.catch(()=>saved),new Promise(ok=>setTimeout(ok,2000,saved))]); })()); });
