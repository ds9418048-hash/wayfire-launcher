/* Мост Wayfire ⇄ Android: даёт launcher.html тот же window.wayfire, что и на ПК (preload.js), только поверх Pojav. */
(function(){
  if(!window.WfNative)return;
  var pend={},n=0,prog=[];
  window.__wfDone=function(id,ok,payload){var p=pend[id];delete pend[id];if(!p)return;if(ok){try{p.res(JSON.parse(payload))}catch(e){p.rej(e)}}else p.rej(new Error(payload))};
  window.__wfProgress=function(p){prog.forEach(function(f){try{f(p)}catch(e){}})};
  function call(m,a){return new Promise(function(res,rej){var id=++n;pend[id]={res:res,rej:rej};WfNative.call(m,JSON.stringify(a===undefined?null:a),id)})}
  window.WfAndroid={saveFile:function(n,b){WfNative.saveFile(n,b)}}; // файл переноса (.wfpack)
  window.wayfire={
    mode:'offline',
    quit:function(){WfNative.call('quit','null',0)},
    minimize:function(){WfNative.call('minimize','null',0)},
    cfg:function(){return call('cfg')},
    versions:{mc:function(){return call('versions.mc')},loader:function(l,mc){return call('versions.loader',{l:l,mc:mc})}},
    builds:{remove:function(id){return call('builds.remove',id)}},
    game:{start:function(p){return call('game.start',p)},onProgress:function(cb){prog.push(cb)}},
    net:{
      hostStart:function(){return call('net.hostStart')},hostStop:function(){return call('net.hostStop')},
      serverStart:function(o){return call('net.serverStart',o)},worlds:function(id){return call('net.worlds',id)},
      peerOpen:function(o){return call('net.peerOpen',o)},peerClose:function(p){return call('net.peerClose',p)},
      fromPeer:function(peer,buf){var u=buf instanceof Uint8Array?buf:new Uint8Array(buf);WfNative.call('net.fromPeer',JSON.stringify({peer:peer,d:b64(u)}),0)},
      onToPeer:function(cb){toPeer.push(cb)},onLan:function(){}
    }
    // mods добавляет wayfire-android-mods.js; auth на Android не нужен (офлайн-режим)
  };
  window.__wfCall=call;
  function b64(u){var s='';for(var i=0;i<u.length;i+=8192)s+=String.fromCharCode.apply(null,u.subarray(i,i+8192));return btoa(s)}
  var toPeer=[];
  window.__wfToPeer=function(peer,d){var bin=atob(d),u=new Uint8Array(bin.length);for(var i=0;i<bin.length;i++)u[i]=bin.charCodeAt(i);toPeer.forEach(function(f){try{f(peer,u)}catch(e){}})};
})();
