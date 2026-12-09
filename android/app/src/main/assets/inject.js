/* Runs first on every Daily Seder page inside the Android app. */
(function(){
  "use strict";
  var A=window.SederApp;
  if(!A||window.__sederApp)return;
  window.__sederApp=1;

  /* 0. Open showing this phone's copy of your seder at once (the website's fast-open), while it
     checks the server behind it. The hidden copy that saves a reminder's Done always waits for the server. */
  try{if(A.headless&&A.headless())sessionStorage.setItem("seder-fast-reload",String(Date.now()))}catch(e){}

  /* 1. A sign-in handed over from Chrome: save it before the page reads it. */
  try{
    var p=A.takePending();
    if(p){
      var it=(JSON.parse(p)||{}).items||{},ks=Object.keys(it),ok=function(k){return /^sb-[a-z0-9]+-auth-token$/.test(k)||/^seder-dek:[0-9a-f-]+$/.test(k)};
      if(ks.length&&ks.every(ok)){
        var old=[];for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(/^sb-.*-auth-token$/.test(k))old.push(k)}
        old.forEach(function(k){localStorage.removeItem(k)});
        dropLocalCopies();unsynced();
        ks.forEach(function(k){localStorage.setItem(k,String(it[k]))});
      }
    }
  }catch(e){}

  /* 1b. Signed in here but without the unlock key: anything saved here was never synced,
     so drop it (the server copy wins) and fetch the key from Chrome, where it's already unlocked. */
  function unsynced(){try{localStorage.removeItem("seder-app-synced")}catch(e){}}
  function dropLocalCopies(){
    var rm=[];for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(k&&k.indexOf("seder-state-v1:")===0)rm.push(k)}
    rm.forEach(function(k){localStorage.removeItem(k)});
  }
  try{
    for(var j=0;j<localStorage.length;j++){
      var sk=localStorage.key(j);if(!/^sb-.*-auth-token$/.test(sk))continue;
      var ss=JSON.parse(localStorage.getItem(sk)||"null"),uid=ss&&ss.user&&ss.user.id;
      if(uid&&!localStorage.getItem("seder-dek:"+uid)){dropLocalCopies();if(A.needKey)A.needKey()}
      break;
    }
  }catch(e){}

  /* 1c. Just updated: use the server copy, not whatever this phone kept from before. */
  try{if(A.freshStart&&A.freshStart()){dropLocalCopies();unsynced()}}catch(e){}

  /* 1d. Until this phone has once loaded the seder from the server, it keeps no copy of its own,
     and it can't save anything to the server. So an empty or old copy here can never
     replace the saved seder. */
  var SYNC="seder-app-synced";
  function synced(){try{return localStorage.getItem(SYNC)==="1"}catch(e){return false}}
  try{if(!synced())dropLocalCopies()}catch(e){}

  /* 1e. Cover the page until the saved seder has loaded, so nothing is tapped on an empty page
     in the moment before. */
  var signedIn=false;
  try{for(var q=0;q<localStorage.length;q++){if(/^sb-.*-auth-token$/.test(localStorage.key(q)||"")){signedIn=true;break}}}catch(e){}
  var cover=null,coverDone=false;
  /* Lift the cover as soon as the page has put your seder on screen (it says "Synced"), not after a fixed pause. */
  function hideWhenShown(){
    var t0=Date.now();
    (function look(){
      var s=document.getElementById("sync"),t=s?s.textContent:"";
      if(/Synced|Offline/.test(t)||Date.now()-t0>600)hideCover();else setTimeout(look,20);
    })();
  }
  /* When this phone's copy is on screen and it has synced before, lift the cover at once.
     Until the server has answered, a tap waits, so an older copy here never overwrites
     ticks made on another phone or computer. */
  var holding=false,toast=null;
  function sayWait(){
    try{
      if(!toast){toast=document.createElement("div");
        toast.setAttribute("style","position:fixed;left:50%;bottom:28px;transform:translateX(-50%);z-index:2147483646;padding:10px 18px;border-radius:20px;background:#323640;color:#fff;font:14px 'Google Sans',Roboto,system-ui,sans-serif;pointer-events:none;transition:opacity .2s");
        toast.textContent="Syncing, one moment\u2026";document.body.appendChild(toast)}
      toast.style.opacity="1";clearTimeout(toast._t);toast._t=setTimeout(function(){if(toast)toast.style.opacity="0"},1200);
    }catch(e){}
  }
  ["click","submit","change","input"].forEach(function(n){
    window.addEventListener(n,function(ev){if(!holding)return;ev.preventDefault();ev.stopImmediatePropagation();if(n==="click")sayWait()},true);
  });
  function release(){holding=false;if(toast){var t=toast;toast=null;t.style.opacity="0";setTimeout(function(){try{t.remove()}catch(e){}},250)}}
  function watchEarly(){
    var t0=Date.now();
    (function look(){
      if(coverDone){return}
      var s=document.getElementById("sync"),t=s?(s.textContent||""):"";
      if(t==="Saved on this device"&&synced()){
        holding=true;hideCover();
        (function wait(){var u=(document.getElementById("sync")||{}).textContent||"";
          if(/Synced|Offline/.test(u)||u==="Loading\u2026")release();else setTimeout(wait,40)})();
        return;
      }
      if(Date.now()-t0<45000)setTimeout(look,20);
    })();
  }
  function hideCover(){coverDone=true;if(cover){var c=cover;cover=null;c.style.opacity="0";setTimeout(function(){try{c.remove()}catch(e){}},200)}}
  function diagText(){
    var d=(window.__sederDiag||[]).slice(),x=[];
    try{
      x.push("v"+(A.version?A.version():"")+" online:"+navigator.onLine+" supabase:"+(window.supabase?"yes":"no")+" requests:"+(typeof calls!=="undefined"?calls:"?"));
      for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(/^sb-.*-auth-token$/.test(k)){var s=JSON.parse(localStorage.getItem(k)||"null");var e=s&&(s.expires_at||(s.currentSession&&s.currentSession.expires_at));x.push("session ends "+(e?new Date(e*1000).toISOString().slice(11,16)+"Z":"?")+" key:"+(s&&s.user&&localStorage.getItem("seder-dek:"+s.user.id)?"yes":"no"))}}
    }catch(e){x.push("diag "+e)}
    return x.concat(d).map(function(t){return String(t).replace(/[&<>]/g,"")}).join("<br>");
  }
  function coverFail(){
    if(synced()){hideCover();return}
    if(!cover)return;
    cover.innerHTML='<div style="max-width:300px;text-align:center"><div style="font-size:17px;font-weight:600;margin-bottom:8px">Couldn\u2019t load your seder</div>'+
      '<div style="font-size:15px;opacity:.75;margin-bottom:20px">Check your internet connection, then try again.</div>'+
      '<button style="height:46px;padding:0 28px;border:0;border-radius:23px;background:#2457E6;color:#fff;font:inherit;font-size:16px;font-weight:600">Try again</button>'+
      '<div style="margin-top:28px;font-size:11px;line-height:1.4;opacity:.55;text-align:left;word-break:break-word;font-family:monospace">'+diagText()+'</div></div>';
    cover.querySelector("button").onclick=function(){location.reload()};
  }
  if(signedIn){
    try{
      cover=document.createElement("div");
      var dark=window.matchMedia&&matchMedia("(prefers-color-scheme: dark)").matches;
      cover.setAttribute("style","position:fixed;inset:0;z-index:2147483647;display:flex;align-items:center;justify-content:center;padding:24px;"+
        "font-family:'Google Sans',Roboto,system-ui,sans-serif;transition:opacity .2s;"+(dark?"background:#111318;color:#E2E2E9":"background:#F9F9FF;color:#191C22"));
      cover.innerHTML='<div style="font-size:15px;opacity:.6">Loading your seder\u2026</div>';
      (document.body||document.documentElement).appendChild(cover);
      setTimeout(function(){if(!coverDone){note("no answer in 45s");coverFail()}},45000);
      watchEarly();
    }catch(e){cover=null}
  }

  try{window.addEventListener("error",function(e){try{note("error: "+(e.message||"")+" "+String(e.filename||"").replace(/.*\//,"")+":"+(e.lineno||""))}catch(x){}});
      window.addEventListener("unhandledrejection",function(e){try{note("rejected: "+String(e.reason&&e.reason.message||e.reason).slice(0,80))}catch(x){}})}catch(e){}

  /* 2. Notifications come from the phone itself, not from the web. */
  function perm(){try{return A.notifyPermission()}catch(e){return "default"}}
  var waiting=[];
  window.__sederPerm=function(r){var w=waiting;waiting=[];w.forEach(function(f){try{f(r)}catch(e){}})};
  function N(title,opts){try{A.notify(String(title||""),String((opts&&opts.body)||""))}catch(e){}}
  N.prototype.close=function(){};
  N.prototype.addEventListener=function(){};
  Object.defineProperty(N,"permission",{get:perm});
  N.requestPermission=function(cb){
    return new Promise(function(res){
      waiting.push(function(r){res(r);if(typeof cb==="function")cb(r)});
      try{A.requestNotify()}catch(e){window.__sederPerm(perm())}
    });
  };
  try{Object.defineProperty(window,"Notification",{value:N,configurable:true,writable:true})}catch(e){window.Notification=N}
  if(!("PushManager" in window))window.PushManager=function(){};
  var sub={endpoint:"https://app.dailyseder.invalid/notify",expirationTime:null,options:{},
    getKey:function(){return null},toJSON:function(){return {endpoint:this.endpoint,keys:{}}},
    unsubscribe:function(){return Promise.resolve(true)}};
  var pm={
    getSubscription:function(){return Promise.resolve(perm()==="granted"?sub:null)},
    subscribe:function(){return perm()==="granted"?Promise.resolve(sub):Promise.reject(new Error("denied"))},
    permissionState:function(){var p=perm();return Promise.resolve(p==="granted"?"granted":p==="denied"?"denied":"prompt")}
  };
  try{if(window.ServiceWorkerRegistration)Object.defineProperty(ServiceWorkerRegistration.prototype,"pushManager",{configurable:true,get:function(){return pm}})}catch(e){}
  /* No service worker in the app: reminders come from the phone, and the page always loads fresh.
     The page still gets a stand-in, so its reminder code works as before. */
  var reg={scope:location.origin+"/",active:null,installing:null,waiting:null,pushManager:pm,
    showNotification:function(t,o){N(t,o);return Promise.resolve()},
    getNotifications:function(){return Promise.resolve([])},
    update:function(){return Promise.resolve()},unregister:function(){return Promise.resolve(true)},
    addEventListener:function(){},removeEventListener:function(){}};
  try{
    if(window.ServiceWorkerContainer){
      var P=ServiceWorkerContainer.prototype,realList=P.getRegistrations,had=!!(navigator.serviceWorker&&navigator.serviceWorker.controller);
      Object.defineProperty(P,"ready",{configurable:true,get:function(){return Promise.resolve(reg)}});
      P.register=function(){return Promise.resolve(reg)};
      P.getRegistration=function(){return Promise.resolve(reg)};
      P.getRegistrations=function(){return Promise.resolve([reg])};
      /* Remove the one the website set up earlier, and its saved copies, then load fresh once. */
      if(realList)realList.call(navigator.serviceWorker).then(function(rs){
        return Promise.all(rs.map(function(r){return r.unregister()}));
      }).then(function(){
        try{if(window.caches)["seder-v2","seder-cdn-v1"].forEach(function(n){caches.delete(n)})}catch(e){}
        var once=false;try{once=!!sessionStorage.getItem("seder-sw-off")}catch(e){}
        if(had&&!once){try{sessionStorage.setItem("seder-sw-off","1")}catch(e){}location.reload()}
      }).catch(function(){});
    }
  }catch(e){}

  /* Talk to the seder's server. Some phone setups block the server's own address inside apps,
     so the page first asks through the website's own address, and if that can't get through,
     the phone itself asks (through the website, then directly). Always the server itself,
     never a saved answer. What happened is kept, to show if the seder can't load. */
  var SBO="https://gbyviogjnlbxbkhtqcry.supabase.co/",PROXY=location.origin+"/sb/";
  var F=window.fetch,diag=[],t0=Date.now(),calls=0;
  function note(t){diag.push(((Date.now()-t0)/1000).toFixed(1)+"s "+t);if(diag.length>14)diag.splice(1,1)}
  window.__sederDiag=diag;
  var NH={},nid=0;
  window.__sederHttpDone=function(id,r){var f=NH[id];delete NH[id];if(f)f(r)};
  function plainHeaders(h){var o={};try{new Headers(h||{}).forEach(function(v,k){o[k]=v})}catch(e){}return o}
  function nativeFetch(url,init){
    return new Promise(function(res,rej){
      if(!A.http){rej(new Error("no phone fetch"));return}
      var id="h"+(++nid),to=setTimeout(function(){delete NH[id];rej(new Error("timed out"))},20000);
      NH[id]=function(r){
        clearTimeout(to);
        try{r=JSON.parse(r)}catch(e){r=null}
        if(!r||r.error||!r.status){rej(new Error((r&&r.error)||"no answer"));return}
        var st=r.status,hd=new Headers();
        try{Object.keys(r.headers||{}).forEach(function(k){try{hd.set(k,r.headers[k])}catch(e){}})}catch(e){}
        try{res(new Response((st===204||st===205||st===304||st<200)?null:r.body,{status:st<200?200:st,headers:hd}))}catch(e){rej(e)}
      };
      var m=String((init&&init.method)||"GET").toUpperCase(),b=init&&init.body;
      try{A.http(id,m,url,JSON.stringify(plainHeaders(init&&init.headers)),b==null?null:String(b))}catch(e){clearTimeout(to);delete NH[id];rej(e)}
    });
  }
  function withTimeout(p,ms){return new Promise(function(res,rej){var t=setTimeout(function(){rej(new Error("timed out"))},ms);p.then(function(v){clearTimeout(t);res(v)},function(e){clearTimeout(t);rej(e)})})}
  var lastRow=null;
  var mode=0; /* 0: page via website, 1: phone via website, 2: phone direct */
  try{mode=+(localStorage.getItem("seder-net-mode")||0)||0}catch(e){}
  function saveMode(m){if(m!==mode){mode=m;try{localStorage.setItem("seder-net-mode",String(m))}catch(e){}}}
  function sbFetch(rest,init,short){
    var ways=[
      function(){return withTimeout(F.call(window,PROXY+rest,Object.assign({},init||{},{cache:"no-store"})),8000)},
      function(){return nativeFetch(PROXY+rest,init)},
      function(){return nativeFetch(SBO+rest,init)}
    ],names=["page","phone","phone-direct"];
    var order=[mode].concat([0,1,2].filter(function(i){return i!==mode}));
    function attempt(k,lastErr){
      if(k>=order.length)return Promise.reject(lastErr||new TypeError("Failed to fetch"));
      var i=order[k],at=Date.now();
      return ways[i]().then(function(r){
        if(!r||r.status===0)throw new Error("status 0");
        /* The website answered but didn't pass it on: try the next way. */
        if(i<2&&(r.status===404||r.status===502||r.status===503||r.status===504)&&!r.headers.get("sb-project-ref")&&!r.headers.get("content-profile")&&!r.headers.get("sb-request-id"))throw new Error("website "+r.status);
        if(k>0||short)note(names[i]+" "+short+" "+r.status);
        saveMode(i);return r;
      },function(e){
        note(names[i]+" "+(short||"")+" x "+String(e&&e.message||e).slice(0,70)+" ("+(Date.now()-at)+"ms)");
        return attempt(k+1,e);
      });
    }
    return attempt(0);
  }
  if(F)window.fetch=function(input,init){
    try{
      var isReq=typeof Request!=="undefined"&&input instanceof Request;
      var u=typeof input==="string"?input:(input&&input.url)||String(input||"");
      if(isReq&&!init)init={method:input.method,headers:input.headers};
      var method=String((init&&init.method)||"GET").toUpperCase();
      /* The app doesn't use web push, so don't save a push address on the server. */
      if(u.indexOf("/rest/v1/seder_push_subs")>-1)return Promise.resolve(new Response("",{status:201}));
      if(u.indexOf(SBO)===0){
        calls++;
        var rest=u.slice(SBO.length),isState=u.indexOf("/rest/v1/seder_state")>-1;
        var short=method+" "+rest.split("?")[0].replace("rest/v1/","").replace("auth/v1/","auth/");
        if(isState&&method!=="GET"&&method!=="HEAD"&&!synced()){
          note("held back "+short+" (not loaded yet)");
          return Promise.resolve(new Response('{"message":"not loaded yet"}',{status:503,headers:{"content-type":"application/json"}}));
        }
        var sel="",who="";
        if(isState){try{var qs=new URL(u).searchParams;sel=qs.get("select")||"";who=qs.get("user_id")||""}catch(e){}}
        if(isState&&method!=="GET"&&method!=="HEAD")lastRow=null;
        /* On open, the privacy lock reads your seder row and the page then reads the same row again
           right after. Answer the second read from the first, so the screen waits for one read, not two. */
        var p=null;
        if(isState&&method==="GET"&&sel==="data"&&lastRow&&lastRow.who===who&&Date.now()-lastRow.at<15000){
          var lr=lastRow;lastRow=null;
          p=lr.body.then(function(b){if(b==null)return sbFetch(rest,init,calls<=3?short:"");
            return new Response(b.text,{status:200,headers:b.headers})});
        }
        if(!p)p=sbFetch(rest,init,calls<=3?short:"");
        if(isState&&method==="GET"&&sel==="data,keys"){
          lastRow={who:who,at:Date.now(),body:p.then(function(r){
            if(!r||!r.ok)return null;var h={};try{r.headers.forEach(function(v,k){if(!/^(content-encoding|content-length|transfer-encoding)$/.test(k))h[k]=v})}catch(e){}
            return r.clone().text().then(function(t){return {text:t,headers:h}});
          },function(){return null})};
        }
        if(isState&&method==="GET"){
          p.then(function(r){
            if(r&&r.ok){try{localStorage.setItem(SYNC,"1")}catch(e){} if(sel==="data")hideWhenShown()}
            else{note(short+" answered "+(r&&r.status));coverFail()}
          },function(){coverFail()});
        }
        return p;
      }
    }catch(e){note("fetch hook: "+e)}
    return F.apply(window,arguments);
  };

  /* When the page plans the reminders, hand the list to the phone. A reminder for one item
     carries that item's id, so the phone can show a Done button on it. */
  function withItems(v){
    var its=[];try{its=(window.__seder&&window.__seder.state&&window.__seder.state.items)||[]}catch(e){}
    return v.map(function(x){
      if(!x||typeof x!=="object")return x;
      var m=its.filter(function(i){return i&&i.name===x.title});
      if(m.length!==1||x.title==="Still open today")return x;
      var y={};for(var k in x)y[k]=x[k];y.item=m[0].id;return y;
    });
  }
  try{
    var put=IDBObjectStore.prototype.put;
    IDBObjectStore.prototype.put=function(v,k){
      try{if(k==="sched"&&this.name==="kv"&&this.transaction&&this.transaction.db&&this.transaction.db.name==="seder-sw")A.schedule(JSON.stringify(withItems(Array.isArray(v)?v:[])))}catch(e){}
      return put.apply(this,arguments);
    };
  }catch(e){}

  /* Done on a reminder: tick the item off the same way the check button does, once your seder
     has loaded. In the open app it's ticked right away; the hidden copy (app closed) only counts
     it once it's saved to the server, and otherwise leaves it for the next time the app opens. */
  var HL=false;try{HL=!!(A.headless&&A.headless())}catch(e){}
  var applying=false;
  function syncText(){var e=document.getElementById("sync");return e?(e.textContent||""):""}
  function loaded(){
    var S=window.__seder,st=S&&S.state;
    if(!st||!Array.isArray(st.items)||!st.items.length)return false;
    var t=syncText();
    return HL?t==="Synced":(t!==""&&t!=="Loading\u2026"&&t!=="Saved on this device");
  }
  function finished(){if(HL){try{A.doneFinished()}catch(e){}}}
  window.__sederApplyDone=function(){
    if(applying)return;
    var q=[];try{q=JSON.parse(A.takeDone()||"[]")}catch(e){}
    if(!q.length){finished();return}
    applying=true;
    var tries=0;
    (function wait(){
      if(!loaded()){if(++tries<90){setTimeout(wait,500)}else{applying=false;finished()}return}
      var S=window.__seder,st=S.state,keys=[],changed=false;
      q.forEach(function(x){
        var it=null;for(var i=0;i<st.items.length;i++)if(st.items[i].id===x.id){it=st.items[i];break}
        keys.push(x.id+"|"+x.day);
        if(!it)return;
        var l={},old=(st.log||{})[x.day]||{};for(var k in old)l[k]=old[k];
        var e=l[it.id],e0=e&&e!==true?e:{};
        var full=it.type==="goal"?(e0.min||0)>=(it.goal||1):!!e;
        if(full)return;
        var at=e0.at||x.at||null;
        delete l[it.id+":ch"];
        if(it.type==="goal"){var g={};for(var k2 in e0)g[k2]=e0[k2];g.min=it.goal;g.at=at;l[it.id]=g}
        else l[it.id]={at:at};
        var log={};for(var d in (st.log||{}))log[d]=st.log[d];log[x.day]=l;st.log=log;
        changed=true;
      });
      function report(){try{A.doneSaved(JSON.stringify(keys))}catch(e){}applying=false;finished()}
      if(!changed){report();return}
      var el=HL&&document.getElementById("sync");if(el)el.textContent="Saving\u2026";
      try{S.persist();S.render()}catch(e){}
      if(!HL){report();return}
      var n=0;
      (function saved(){
        var t=syncText();
        if(t==="Synced"){report();return}
        if(t.indexOf("Couldn")===0||++n>40){applying=false;finished();return}
        setTimeout(saved,500);
      })();
    })();
  };
  function autoApply(){try{if(A.takeDone&&A.takeDone()!=="[]")window.__sederApplyDone();else finished()}catch(e){finished()}}
  if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",autoApply);else setTimeout(autoApply,0);
})();
