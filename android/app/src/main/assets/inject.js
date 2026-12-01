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
        dropLocalCopies();
        ks.forEach(function(k){localStorage.setItem(k,String(it[k]))});
      }
    }
  }catch(e){}

  /* 1b. Signed in here but without the unlock key: anything saved here was never synced,
     so drop it (the server copy wins) and fetch the key from Chrome, where it's already unlocked. */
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
  try{if(A.freshStart&&A.freshStart())dropLocalCopies()}catch(e){}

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

  /* The app doesn't use web push, so don't save a push address on the server. */
  var F=window.fetch;
  if(F)window.fetch=function(input){
    try{var u=typeof input==="string"?input:(input&&input.url)||"";
      if(u.indexOf("/rest/v1/seder_push_subs")>-1)return Promise.resolve(new Response("",{status:201}));
      /* Always ask the server itself, never a saved answer. */
      if(u.indexOf(".supabase.co/")>-1&&typeof input==="string")return F.call(window,input,Object.assign({},arguments[1]||{},{cache:"no-store"}));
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
