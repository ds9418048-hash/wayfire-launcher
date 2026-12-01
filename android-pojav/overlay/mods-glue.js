/* Моды на Android: поиск и подбор версий делают те же modrinth.js / curseforge.js, что на ПК (их apply.py кладёт выше),
   а сеть и файлы берутся из Java-моста. */
(function(){
  if(!window.WfNative||!window.wayfire||!window.__modrinth||!window.__curseforge)return;
  var call=window.__wfCall,cfg={};try{cfg=JSON.parse(WfNative.config())}catch(e){}
  var UA='Wayfire/3.0.0 (Android)';
  function fetchB(u){return call('http.get',{url:String(u)}).then(function(r){return{ok:r.status>=200&&r.status<300,status:r.status,json:function(){return Promise.resolve(JSON.parse(r.body))}}})}
  var m=window.__modrinth.createModrinth({root:'',userAgent:UA,fetch:fetchB});
  var cf=window.__curseforge.createCurseForge({proxy:cfg.curseforgeProxy||'',userAgent:UA,fetch:fetchB});
  var isCf=function(id){return String(id).indexOf('cf:')===0};
  function b64(u){var s='';for(var i=0;i<u.length;i+=8192)s+=String.fromCharCode.apply(null,u.subarray(i,i+8192));return btoa(s)}
  window.wayfire.mods={
    search:function(p){return(p&&p.src)==='c'?cf.search(p):m.search(p||{})},
    project:function(id){return isCf(id)?cf.project(id):m.project(id)},
    gameVersions:function(){return m.gameVersions()},
    plan:function(p){return isCf(p&&p.id)?cf.plan(p):m.plan(p)},
    install:function(p){return call('mods.install',p)},
    toggle:function(id,n,on){return call('mods.toggle',{id:id,n:n,on:on})},
    remove:function(id,k,n){return call('mods.remove',{id:id,k:k,n:n})},
    saveLocal:function(id,k,n,data){return call('mods.saveLocal',{id:id,k:k,n:n,data:b64(new Uint8Array(data))})},
    showFolder:function(id){return call('mods.showFolder',id)}
  };
})();
