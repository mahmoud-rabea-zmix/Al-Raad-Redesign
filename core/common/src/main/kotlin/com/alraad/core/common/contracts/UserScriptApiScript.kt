package com.alraad.core.common.contracts

/**
 * The page-side half of the user-script API, installed once per page and shared
 * by every script the app injects there.
 *
 * What it fixes: every injected script used to write its own handle onto the
 * single global name `window.AlRaad`, so the last script injected owned that
 * name and every report from any script landed in that script's results. Here
 * the global name is an accessor that answers with the handle of the script
 * whose code is running at that moment (a marker kept per script and restored
 * around timers, animation frames, event listeners and promise callbacks), and
 * each script also gets the same handle as a plain local `AlRaad`. A call the
 * core cannot attribute goes to a separate "unattributed" handle, which the app
 * shows on its own line - it can never be filed under another script.
 *
 * The core also gives scripts a small, stable surface so a script can be
 * written without knowing anything about the app: report/log/error, private
 * per-script storage, the page's video element, an overlay panel, lifecycle
 * hooks, and page info. See docs/USERSCRIPTS.md.
 */
internal object UserScriptApiScript {
    /** Marker the injected wrapper uses to name the script whose code is running. */
    const val CORE: String =
        "if(!window.__alraadCore){(function(){" +
            "var W=window;" +
            "var state={current:null,handles:{},unattributed:null};" +
            "var rawSetTimeout=W.setTimeout,rawSetInterval=W.setInterval;" +
            "var rawRaf=W.requestAnimationFrame,rawMicro=W.queueMicrotask;" +
            "var rawAdd=(W.EventTarget&&W.EventTarget.prototype)?W.EventTarget.prototype.addEventListener:null;" +
            "var rawThen=(W.Promise&&W.Promise.prototype)?W.Promise.prototype.then:null;" +
            "var rawCatch=(W.Promise&&W.Promise.prototype)?W.Promise.prototype.catch:null;" +
            "function wrapCb(cb){var owner=state.current;" +
            "if(!owner||typeof cb!=='function'){return cb;}" +
            "return function(){var prev=state.current;state.current=owner;" +
            "try{return cb.apply(this,arguments);}finally{state.current=prev;}};}" +
            "function wrapTimer(timer){return function(){var a=Array.prototype.slice.call(arguments);" +
            "a[0]=wrapCb(a[0]);return timer.apply(W,a);};}" +
            "try{W.setTimeout=wrapTimer(rawSetTimeout);W.setInterval=wrapTimer(rawSetInterval);" +
            "if(rawRaf){W.requestAnimationFrame=function(fn){return rawRaf.call(W,wrapCb(fn));};}" +
            "if(rawMicro){W.queueMicrotask=function(fn){return rawMicro.call(W,wrapCb(fn));};}" +
            "if(rawAdd){W.EventTarget.prototype.addEventListener=function(t,l,o){return rawAdd.call(this,t,wrapCb(l),o);};}" +
            "if(rawThen){W.Promise.prototype.then=function(a,b){return rawThen.call(this,wrapCb(a),wrapCb(b));};}" +
            "if(rawCatch){W.Promise.prototype.catch=function(a){return rawCatch.call(this,wrapCb(a));};}" +
            "}catch(e){}" +
            "function bridge(){try{return W.AlRaadScript||null;}catch(e){return null;}}" +
            "function handle(token,name,pageUrl){var api={};" +
            "api.version='1.0';" +
            "api.script={name:name};" +
            "Object.defineProperty(api,'page',{get:function(){return {" +
            "url:(W.location&&W.location.href)||pageUrl||''," +
            "title:(W.document&&W.document.title)||''," +
            "host:(W.location&&W.location.host)||''};}});" +
            "api.report=function(label,value){try{var b=bridge();" +
            "if(b){b.report(token,String(label==null?'':label),String(value==null?'':value));}}catch(e){}return api;};" +
            "api.log=function(){var parts=[];for(var i=0;i<arguments.length;i++){parts.push(String(arguments[i]));}" +
            "var line=parts.join(' ');try{W.console.log('[AlRaad] '+line);}catch(e){}" +
            "try{var b=bridge();if(b){b.log(token,line);}}catch(e){}return api;};" +
            "api.error=function(m){try{var b=bridge();if(b){b.error(token,String(m));}}catch(e){}return api;};" +
            "api.storage={get:function(k,d){var v=null;try{var b=bridge();" +
            "if(b){v=b.storageGet(token,String(k));}}catch(e){}" +
            "return (v===null||v===undefined)?(d===undefined?null:d):v;}," +
            "set:function(k,v){try{var b=bridge();if(b){b.storageSet(token,String(k),String(v));}}catch(e){}return api.storage;}," +
            "remove:function(k){try{var b=bridge();if(b){b.storageRemove(token,String(k));}}catch(e){}return api.storage;}," +
            "keys:function(){var raw='[]';try{var b=bridge();if(b){raw=b.storageKeys(token)||'[]';}}catch(e){}" +
            "try{return JSON.parse(raw);}catch(e){return [];}}};" +
            "api.video=function(){try{return W.document.querySelector('video')||null;}catch(e){return null;}};" +
            "api.videos=function(){try{return Array.prototype.slice.call(W.document.querySelectorAll('video'));}" +
            "catch(e){return [];}};" +
            "api.waitForVideo=function(ms){var limit=(ms&&ms>0)?ms:30000;" +
            "return new W.Promise(function(resolve){var found=api.video();" +
            "if(found){resolve(found);return;}" +
            "var done=false,timer=null,obs=null;" +
            "function finish(v){if(done){return;}done=true;" +
            "if(timer){W.clearInterval(timer);}try{if(obs){obs.disconnect();}}catch(e){}resolve(v||null);}" +
            "try{obs=new W.MutationObserver(function(){var v=api.video();if(v){finish(v);}});" +
            "obs.observe(W.document.documentElement||W.document,{childList:true,subtree:true});}catch(e){}" +
            "timer=W.setInterval(function(){var v=api.video();if(v){finish(v);}},400);" +
            "W.setTimeout(function(){finish(api.video());},limit);});};" +
            "var overlaySeq=0;" +
            "api.overlay=function(content){var host=W.document.createElement('div');" +
            "overlaySeq=overlaySeq+1;" +
            "host.id='alraad-overlay-'+overlaySeq;" +
            "host.setAttribute('data-alraad-script',name||'');" +
            "host.style.cssText='position:fixed;z-index:2147483000;left:12px;bottom:12px;max-width:72vw;" +
            "background:rgba(18,18,22,.93);color:#fff;font:13px/1.45 system-ui,sans-serif;padding:8px 10px;" +
            "border-radius:10px;box-shadow:0 4px 18px rgba(0,0,0,.45);direction:rtl;';" +
            "var bar=W.document.createElement('div');" +
            "bar.style.cssText='display:flex;align-items:center;gap:8px;margin-bottom:4px;';" +
            "var title=W.document.createElement('span');" +
            "title.textContent=name||'سكربت';" +
            "title.style.cssText='font-size:11px;opacity:.75;flex:1;';" +
            "var close=W.document.createElement('button');" +
            "close.type='button';close.textContent='x';" +
            "close.style.cssText='background:transparent;border:0;color:#fff;font-size:14px;cursor:pointer;opacity:.8;';" +
            "close.onclick=function(){try{host.remove();}catch(e){}};" +
            "bar.appendChild(title);bar.appendChild(close);" +
            "var body=W.document.createElement('div');" +
            "if(typeof content==='string'){body.innerHTML=content;}" +
            "else if(content&&content.nodeType){body.appendChild(content);}" +
            "host.appendChild(bar);host.appendChild(body);" +
            "(W.document.body||W.document.documentElement).appendChild(host);" +
            "return {id:host.id,el:host,body:body," +
            "set:function(html){body.innerHTML=String(html);return this;}," +
            "text:function(t){body.textContent=String(t);return this;}," +
            "remove:function(){try{host.remove();}catch(e){}}};};" +
            "api.on=function(event,cb){if(typeof cb!=='function'){return function(){};}" +
            "if(event==='ready'){if(W.document.readyState==='loading'){" +
            "W.document.addEventListener('DOMContentLoaded',cb);" +
            "return function(){W.document.removeEventListener('DOMContentLoaded',cb);};}" +
            "try{cb();}catch(e){}return function(){};}" +
            "if(event==='video'){var off=false;" +
            "api.waitForVideo(60000).then(function(v){if(!off&&v){cb(v);}});" +
            "return function(){off=true;};}" +
            "if(event==='destroy'){W.addEventListener('pagehide',cb);" +
            "return function(){W.removeEventListener('pagehide',cb);};}" +
            "return function(){};};" +
            "return api;}" +
            "var core={handle:handle," +
            "register:function(id,api){state.handles[id]=api;}," +
            "run:function(id,body){var prev=state.current;state.current=id;" +
            "try{return body();}finally{state.current=prev;}}};" +
            "state.unattributed=handle('','','');" +
            "try{Object.defineProperty(W,'AlRaad',{configurable:true," +
            "get:function(){var id=state.current;var h=id?state.handles[id]:null;" +
            "return h||state.unattributed;},set:function(){}});}catch(e){}" +
            "Object.defineProperty(W,'__alraadCore',{value:Object.freeze(core)});" +
            "})();}"

    /** Tampermonkey helpers, backed by this script's own storage instead of the page's. */
    const val SHIMS: String =
        "var GM_addStyle=function(css){try{var s=document.createElement('style');" +
            "s.textContent=css;(document.head||document.documentElement).appendChild(s);}catch(e){}};" +
            "var GM_log=function(){try{__api.log.apply(__api,arguments);}catch(e){}};" +
            "var GM_openInTab=function(url){try{window.open(url,'_blank');}catch(e){}};" +
            "var GM_setValue=function(k,v){try{__api.storage.set(k,v);}catch(e){}};" +
            "var GM_getValue=function(k,d){try{return __api.storage.get(k,d);}catch(e){return d===undefined?null:d;}};" +
            "var GM_deleteValue=function(k){try{__api.storage.remove(k);}catch(e){}};" +
            "var GM_listValues=function(){try{return __api.storage.keys();}catch(e){return[];}};" +
            "var GM_xmlhttpRequest=function(d){try{fetch(d.url,{method:d.method||'GET'," +
            "headers:d.headers||{},body:d.data}).then(function(r){return r.text().then(function(t){" +
            "(d.onload||function(){}).call(d,{status:r.status,responseText:t,responseHeaders:''});});})" +
            ".catch(function(e){(d.onerror||function(){}).call(d,{status:0,error:String(e)});});}" +
            "catch(e){(d.onerror||function(){}).call(d,{status:0,error:String(e)});}};" +
            "var unsafeWindow=window;" +
            "var GM={addStyle:GM_addStyle,xmlHttpRequest:GM_xmlhttpRequest,log:GM_log," +
            "openInTab:GM_openInTab,setValue:GM_setValue,getValue:GM_getValue,deleteValue:GM_deleteValue," +
            "listValues:GM_listValues,info:{script:{name:'userscript',version:'1.0'},scriptHandler:'AlRaad'}};" +
            "var GM_info=GM.info;" +
            "window.GM_addStyle=GM_addStyle;window.GM_xmlhttpRequest=GM_xmlhttpRequest;" +
            "window.GM=GM;window.unsafeWindow=unsafeWindow;window.GM_info=GM_info;"
}
