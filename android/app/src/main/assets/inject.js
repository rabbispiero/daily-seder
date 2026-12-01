/* Runs first on every Daily Seder page inside the Android app. */
(function(){
  "use strict";
  var A=window.SederApp;
  if(!A||window.__sederApp)return;
  window.__sederApp=1;

  /* 0. The app always opens the live page: skip the website's "open from this device's copy"
     shortcut, which is meant for Chrome. */
  try{sessionStorage.setItem("seder-fast-reload",String(Date.now()))}catch(e){}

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
  function hideCover(){coverDone=true;if(cover){var c=cover;cover=null;c.style.opacity="0";setTimeout(function(){try{c.remove()}catch(e){}},200)}}
  function coverFail(){
    if(synced()){hideCover();return}
    if(!cover)return;
    cover.innerHTML='<div style="max-width:300px;text-align:center"><div style="font-size:17px;font-weight:600;margin-bottom:8px">Couldn\u2019t load your seder</div>'+
      '<div style="font-size:15px;opacity:.75;margin-bottom:20px">Check your internet connection, then try again.</div>'+
      '<button style="height:46px;padding:0 28px;border:0;border-radius:23px;background:#2457E6;color:#fff;font:inherit;font-size:16px;font-weight:600">Try again</button></div>';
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
      setTimeout(function(){if(!coverDone)coverFail()},20000);
    }catch(e){cover=null}
  }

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

  /* Talk to the server through the website's own address: some phone setups block the
     server's own address inside apps. Always ask the server itself, never a saved answer. */
  var SBO="https://gbyviogjnlbxbkhtqcry.supabase.co/",PROXY=location.origin+"/sb/";
  var F=window.fetch;
  if(F)window.fetch=function(input,init){
    try{
      var isReq=typeof Request!=="undefined"&&input instanceof Request;
      var u=typeof input==="string"?input:(input&&input.url)||"";
      var method=String((init&&init.method)||(isReq&&input.method)||"GET").toUpperCase();
      /* The app doesn't use web push, so don't save a push address on the server. */
      if(u.indexOf("/rest/v1/seder_push_subs")>-1)return Promise.resolve(new Response("",{status:201}));
      if(u.indexOf(SBO)===0){
        var nu=PROXY+u.slice(SBO.length);
        var isState=u.indexOf("/rest/v1/seder_state")>-1;
        if(isState&&method!=="GET"&&method!=="HEAD"&&!synced())
          return Promise.resolve(new Response('{"message":"not loaded yet"}',{status:503,headers:{"content-type":"application/json"}}));
        var p=isReq?F.call(window,new Request(nu,input),Object.assign({cache:"no-store"},init||{}))
                   :F.call(window,nu,Object.assign({},init||{},{cache:"no-store"}));
        if(isState&&method==="GET"){
          var sel="";try{sel=new URL(u).searchParams.get("select")||""}catch(e){}
          p.then(function(r){
            if(r&&r.ok){try{localStorage.setItem(SYNC,"1")}catch(e){} if(sel==="data")setTimeout(hideCover,600)}
            else coverFail();
          },function(){coverFail()});
        }
        return p;
      }
    }catch(e){}
    return F.apply(window,arguments);
  };

  /* When the page plans the reminders, hand the list to the phone. */
  try{
    var put=IDBObjectStore.prototype.put;
    IDBObjectStore.prototype.put=function(v,k){
      try{if(k==="sched"&&this.name==="kv"&&this.transaction&&this.transaction.db&&this.transaction.db.name==="seder-sw")A.schedule(JSON.stringify(Array.isArray(v)?v:[]))}catch(e){}
      return put.apply(this,arguments);
    };
  }catch(e){}
})();
