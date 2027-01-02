/**
 * Injects the Apsis Artifact Bridge (`window.apsis`) and Apsis Motion Kit
 * (`#apsis-motion-kit` CSS + `window.apsis.motion`) into sandboxed Artifact HTML
 * documents WITHOUT granting `allow-same-origin`.
 *
 * All privileged host actions (sendAction, copyText, toast, haptic, openArtifact,
 * downloadFile, setState) cross the opaque-origin boundary strictly via scoped
 * `window.parent.postMessage` verified by an ephemeral per-render `bridgeToken`.
 */

export interface ArtifactBridgeOptions {
  readonly artifactId: string;
  readonly version: number;
  readonly theme: "dark" | "light";
  readonly accentHex?: string;
  readonly bridgeToken: string;
  readonly initialState?: Record<string, unknown>;
}

export type ArtifactBridgeMessage =
  | { __apsisArtifact: true; bridgeToken: string; action: "sendAction"; text: string }
  | { __apsisArtifact: true; bridgeToken: string; action: "copyText"; text: string }
  | { __apsisArtifact: true; bridgeToken: string; action: "toast"; message: string }
  | { __apsisArtifact: true; bridgeToken: string; action: "haptic"; style: string }
  | { __apsisArtifact: true; bridgeToken: string; action: "openArtifact"; artifactId: string }
  | {
      __apsisArtifact: true;
      bridgeToken: string;
      action: "downloadFile";
      name: string;
      content: string;
      mimeType: string;
    }
  | { __apsisArtifact: true; bridgeToken: string; action: "setState"; key: string; value: unknown };

const ARTIFACT_STATE_PREFIX = "apsis.web.artifact.state.v1.";

export function loadArtifactPersistedState(artifactId: string): Record<string, unknown> {
  if (typeof window === "undefined") return {};
  try {
    const raw = window.localStorage.getItem(`${ARTIFACT_STATE_PREFIX}${artifactId}`);
    if (!raw) return {};
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === "object" && !Array.isArray(parsed)
      ? (parsed as Record<string, unknown>)
      : {};
  } catch {
    return {};
  }
}

export function saveArtifactPersistedStateKey(artifactId: string, key: string, value: unknown): void {
  if (typeof window === "undefined") return;
  try {
    const cur = loadArtifactPersistedState(artifactId);
    cur[key] = value;
    window.localStorage.setItem(`${ARTIFACT_STATE_PREFIX}${artifactId}`, JSON.stringify(cur));
  } catch {
    // ignore storage quota errors
  }
}

function safeJsonForScript(val: unknown): string {
  return JSON.stringify(val).replace(/</g, "\\u003c").replace(/>/g, "\\u003e").replace(/&/g, "\\u0026");
}

function buildMotionKitCss(accentHex: string): string {
  const safeAccent = /^#[0-9a-fA-F]{3,8}$/.test(accentHex) ? accentHex : "#e07d4b";
  return [
    `<style id="apsis-motion-kit">`,
    `:root{--apsis-accent:${safeAccent};--apsis-success:#22c55e;--apsis-danger:#ef4444;--apsis-speed:1;--apsis-amp:1;--apsis-sweep-color:rgba(34,197,94,.30);--apsis-shake-color:rgba(239,68,68,.55);--apsis-spring:cubic-bezier(0.22,1,0.36,1);--apsis-pop:cubic-bezier(0.34,1.56,0.64,1);}`,
    `button:not([data-apsis-no-press]),.apsis-press{transition:transform calc(.18s / var(--apsis-speed)) var(--apsis-spring),opacity .15s ease;will-change:transform;}`,
    `button:not([data-apsis-no-press]):active,.apsis-press:active{transform:scale(calc(1 - .038 * var(--apsis-amp)));}`,
    `.apsis-reveal,[data-apsis-reveal]{opacity:0;transform:translate3d(0,calc(10px * var(--apsis-amp)),0) scale(0.985);transition:opacity calc(.32s / var(--apsis-speed)) var(--apsis-spring),transform calc(.38s / var(--apsis-speed)) var(--apsis-spring);}`,
    `.apsis-reveal[data-apsis-from='left']{transform:translate3d(calc(-14px * var(--apsis-amp)),0,0);}`,
    `.apsis-reveal[data-apsis-from='scale']{transform:scale(0.94);}`,
    `.apsis-reveal.apsis-in,[data-apsis-reveal].apsis-in{opacity:1;transform:none;}`,
    `.apsis-eq{display:inline-flex;align-items:center;gap:2.5px;height:13px;vertical-align:middle;}`,
    `.apsis-eq i{display:block;width:3px;height:100%;border-radius:99px;background:var(--apsis-accent);transform-origin:center;animation:apsisEq calc(1.05s / var(--apsis-speed)) ease-in-out infinite;}`,
    `.apsis-eq i:nth-child(2){animation-delay:-.34s;}.apsis-eq i:nth-child(3){animation-delay:-.68s;}`,
    `html[data-apsis-style='retro'] .apsis-eq i{border-radius:1px;animation-timing-function:steps(4,end);}`,
    `@keyframes apsisEq{0%,100%{transform:scaleY(.28);opacity:.65}50%{transform:scaleY(1);opacity:1}}`,
    `.apsis-rail{position:relative;overflow:hidden;height:3px;border-radius:99px;background:color-mix(in srgb,var(--apsis-accent) 16%,transparent);}`,
    `.apsis-rail::after{content:'';position:absolute;inset:0;width:38%;background:linear-gradient(90deg,transparent,var(--apsis-accent),transparent);animation:apsisRail calc(1.35s / var(--apsis-speed)) var(--apsis-spring) infinite;}`,
    `@keyframes apsisRail{0%{transform:translateX(-110%)}100%{transform:translateX(340%)}}`,
    `.apsis-sweep-host{position:relative;overflow:hidden;}`,
    `.apsis-sweep-host::after{content:'';position:absolute;inset:0;pointer-events:none;background:linear-gradient(90deg,transparent,var(--apsis-sweep-color),transparent);transform:translateX(-120%);animation:apsisSweep var(--apsis-sweep-dur,calc(.46s / var(--apsis-speed))) var(--apsis-spring) forwards;}`,
    `.apsis-sweep-pop{animation:apsisPop calc(.34s / var(--apsis-speed)) var(--apsis-spring);}`,
    `@keyframes apsisSweep{0%{transform:translateX(-120%);opacity:1}100%{transform:translateX(140%);opacity:0}}`,
    `@keyframes apsisPop{0%{transform:scale(1)}45%{transform:scale(calc(1 + .018 * var(--apsis-amp)))}100%{transform:scale(1)}}`,
    `.apsis-shake{animation:apsisShake var(--apsis-shake-dur,calc(.36s / var(--apsis-speed))) linear;box-shadow:0 0 0 1.5px var(--apsis-shake-color)!important;}`,
    `@keyframes apsisShake{0%,100%{transform:translateX(0)}20%{transform:translateX(calc(-5px * var(--apsis-amp)))}40%{transform:translateX(calc(4.5px * var(--apsis-amp)))}60%{transform:translateX(calc(-3px * var(--apsis-amp)))}80%{transform:translateX(calc(2px * var(--apsis-amp)))}}`,
    `.apsis-num-hop{animation:apsisNumHop var(--apsis-hop-dur,calc(.32s / var(--apsis-speed))) var(--apsis-pop);}`,
    `.apsis-num-up{animation:apsisNumUp var(--apsis-hop-dur,calc(.28s / var(--apsis-speed))) var(--apsis-spring);}`,
    `.apsis-num-down{animation:apsisNumDown var(--apsis-hop-dur,calc(.28s / var(--apsis-speed))) var(--apsis-spring);}`,
    `@keyframes apsisNumHop{0%{transform:translateY(0) scale(1)}38%{transform:translateY(calc(-5px * var(--apsis-amp))) scale(calc(1 + .05 * var(--apsis-amp)))}100%{transform:translateY(0) scale(1)}}`,
    `@keyframes apsisNumUp{0%{opacity:0;transform:translateY(calc(10px * var(--apsis-amp))) scale(.94)}100%{opacity:1;transform:none}}`,
    `@keyframes apsisNumDown{0%{opacity:0;transform:translateY(calc(-10px * var(--apsis-amp))) scale(.94)}100%{opacity:1;transform:none}}`,
    `.apsis-tx-slide-left{animation:apsisTxSL var(--apsis-tx-dur,calc(.28s / var(--apsis-speed))) var(--apsis-spring) both;}`,
    `.apsis-tx-slide-right{animation:apsisTxSR var(--apsis-tx-dur,calc(.28s / var(--apsis-speed))) var(--apsis-spring) both;}`,
    `.apsis-tx-depth{animation:apsisTxDepth var(--apsis-tx-dur,calc(.30s / var(--apsis-speed))) var(--apsis-spring) both;}`,
    `.apsis-tx-fade-up{animation:apsisTxFU var(--apsis-tx-dur,calc(.28s / var(--apsis-speed))) var(--apsis-spring) both;}`,
    `.apsis-tx-pixel-wipe{animation:apsisTxWipe var(--apsis-tx-dur,calc(.26s / var(--apsis-speed))) steps(6,end) both;}`,
    `@keyframes apsisTxSL{0%{opacity:0;transform:translate3d(var(--apsis-tx-dist,24px),0,0)}100%{opacity:1;transform:none}}`,
    `@keyframes apsisTxSR{0%{opacity:0;transform:translate3d(calc(-1 * var(--apsis-tx-dist,24px)),0,0)}100%{opacity:1;transform:none}}`,
    `@keyframes apsisTxDepth{0%{opacity:0;transform:scale(.955) translate3d(0,8px,0)}100%{opacity:1;transform:none}}`,
    `@keyframes apsisTxFU{0%{opacity:0;transform:translate3d(0,var(--apsis-tx-dist,16px),0)}100%{opacity:1;transform:none}}`,
    `@keyframes apsisTxWipe{0%{opacity:0;clip-path:inset(0 100% 0 0)}100%{opacity:1;clip-path:inset(0 0 0 0)}}`,
    `[data-apsis-handle],.apsis-handle{touch-action:none;cursor:grab;user-select:none;-webkit-user-select:none;}`,
    `.apsis-drag-item{position:relative;user-select:none;-webkit-user-select:none;will-change:transform;}`,
    `.apsis-drag-active{position:relative;z-index:40;box-shadow:0 14px 30px rgba(0,0,0,.30),0 0 0 1.5px var(--apsis-accent)!important;cursor:grabbing;}`,
    `.apsis-board,[data-apsis-kanban]{display:flex;gap:10px;overflow-x:auto;overflow-y:visible;-webkit-overflow-scrolling:touch;padding-bottom:6px;}`,
    `.apsis-lane,[data-apsis-lane]{overflow:visible;transition:border-color calc(.18s / var(--apsis-speed)) ease,background-color calc(.18s / var(--apsis-speed)) ease,box-shadow calc(.18s / var(--apsis-speed)) ease;}`,
    `.apsis-lane-list,[data-apsis-list]{min-height:56px;}`,
    `.apsis-lane-over{border-color:var(--apsis-accent)!important;box-shadow:inset 0 0 0 1.5px color-mix(in srgb,var(--apsis-accent) 45%,transparent)!important;background-color:color-mix(in srgb,var(--apsis-accent) 7%,transparent)!important;}`,
    `.apsis-bar,.apsis-bar-v,[data-apsis-bar]{transform-origin:bottom center;will-change:transform,opacity;}`,
    `.apsis-bar-h,[data-apsis-bar='h']{transform-origin:left center;}`,
    `.apsis-chart-idle .apsis-bar,.apsis-chart-idle .apsis-bar-v,.apsis-chart-idle [data-apsis-bar]:not([data-apsis-bar='h']){transform:scaleY(0);opacity:.2;}`,
    `.apsis-chart-idle .apsis-bar-h,.apsis-chart-idle [data-apsis-bar='h']{transform:scaleX(0);opacity:.2;}`,
    `.apsis-chart-idle .apsis-area,.apsis-chart-idle [data-apsis-area]{opacity:0;clip-path:inset(0 100% 0 0);}`,
    `.apsis-chart-idle .apsis-dot,.apsis-chart-idle [data-apsis-dot]{transform:scale(0);opacity:0;transform-box:fill-box;transform-origin:center;}`,
    `.apsis-badge-run{position:relative;display:inline-flex;align-items:center;justify-content:center;}`,
    `.apsis-badge-run::before{content:'';position:absolute;inset:-3px;border-radius:inherit;border:1.5px solid transparent;border-top-color:var(--apsis-accent);border-right-color:color-mix(in srgb,var(--apsis-accent) 40%,transparent);animation:apsisSpin calc(1.15s / var(--apsis-speed)) linear infinite;}`,
    `@keyframes apsisSpin{to{transform:rotate(360deg)}}`,
    `@media (prefers-reduced-motion:reduce){.apsis-reveal,[data-apsis-reveal]{opacity:1!important;transform:none!important;transition:none!important;}.apsis-eq i,.apsis-rail::after,.apsis-badge-run::before{animation:none!important;}}`,
    `</style>`,
  ].join("");
}

function buildBridgeScript(opts: ArtifactBridgeOptions): string {
  const aid = safeJsonForScript(opts.artifactId);
  const ver = Math.max(1, Math.floor(opts.version || 1));
  const theme = opts.theme === "light" ? "light" : "dark";
  const dark = theme === "dark";
  const token = safeJsonForScript(opts.bridgeToken);
  const initState = safeJsonForScript(opts.initialState ?? {});

  return `<script>(function(){
var aid=${aid},ver=${ver},theme=${safeJsonForScript(theme)},dark=${dark},tok=${token};
var styleName='glass',cfg={speed:1,intensity:'normal',haptics:true};
var stateMap=${initState};
function post(payload){try{window.parent.postMessage(Object.assign({__apsisArtifact:true,bridgeToken:tok},payload),'*');}catch(_){}}
try{document.documentElement.dataset.apsisTheme=theme;document.documentElement.dataset.apsisStyle=styleName;document.documentElement.style.colorScheme=theme;}catch(_){}
try{var origMM=window.matchMedia?window.matchMedia.bind(window):null;if(origMM){window.matchMedia=function(q){var s=String(q||'');if(/prefers-color-scheme\\s*:\\s*(dark|light)/i.test(s)){var wantDark=/prefers-color-scheme\\s*:\\s*dark/i.test(s);var hit=wantDark?dark:!dark;return {matches:hit,media:s,onchange:null,addListener:function(){},removeListener:function(){},addEventListener:function(){},removeEventListener:function(){},dispatchEvent:function(){return false;}};}return origMM(s);};}}catch(_){}
function resolveEl(x){return typeof x==='string'?document.querySelector(x):x;}
function fireHaptic(k){if(!cfg.haptics||k===false)return;post({action:'haptic',style:typeof k==='string'?k:'light'});}
var TX_CLS=['apsis-tx-slide-left','apsis-tx-slide-right','apsis-tx-depth','apsis-tx-fade-up','apsis-tx-pixel-wipe'];
var GROUPS={},kbSeq=0;
function groupState(grp){var st={};(GROUPS[grp]||[]).forEach(function(e){st[e.laneId]=e.getOrder();});return st;}
var motion={
  configure:function(opts){opts=opts||{};var r=document.documentElement;if(typeof opts.speed==='number'&&opts.speed>=0.3&&opts.speed<=3){cfg.speed=opts.speed;r.style.setProperty('--apsis-speed',String(opts.speed));}if(opts.intensity){cfg.intensity=opts.intensity;var amp=opts.intensity==='subtle'?0.55:(opts.intensity==='vivid'?1.45:1);r.style.setProperty('--apsis-amp',String(amp));}if(typeof opts.haptics==='boolean'){cfg.haptics=opts.haptics;}if(opts.style==='retro'||opts.style==='glass'){styleName=opts.style;r.dataset.apsisStyle=opts.style;if(window.apsis)window.apsis.style=opts.style;}return Object.assign({style:styleName},cfg);},
  sweep:function(t,opts){var el=resolveEl(t);if(!el)return;var o=typeof opts==='boolean'?{haptic:opts?'confirm':false}:(opts||{});if(o.color)el.style.setProperty('--apsis-sweep-color',String(o.color));else el.style.removeProperty('--apsis-sweep-color');if(o.duration)el.style.setProperty('--apsis-sweep-dur',o.duration+'ms');else el.style.removeProperty('--apsis-sweep-dur');el.classList.remove('apsis-sweep-host','apsis-sweep-pop');void el.offsetWidth;el.classList.add('apsis-sweep-host');if(o.pop!==false)el.classList.add('apsis-sweep-pop');fireHaptic(o.haptic===undefined?'confirm':o.haptic);setTimeout(function(){el.classList.remove('apsis-sweep-host','apsis-sweep-pop');},(o.duration||480)+80);},
  shake:function(t,opts){var el=resolveEl(t);if(!el)return;var o=typeof opts==='boolean'?{haptic:opts?'heavy':false}:(opts||{});if(o.color)el.style.setProperty('--apsis-shake-color',String(o.color));else el.style.removeProperty('--apsis-shake-color');if(o.duration)el.style.setProperty('--apsis-shake-dur',o.duration+'ms');else el.style.removeProperty('--apsis-shake-dur');el.classList.remove('apsis-shake');void el.offsetWidth;el.classList.add('apsis-shake');fireHaptic(o.haptic===undefined?'heavy':o.haptic);setTimeout(function(){el.classList.remove('apsis-shake');},(o.duration||380)+80);},
  stagger:function(sel,opts){var o=typeof opts==='number'?{step:opts}:(opts||{});var ns=document.querySelectorAll(sel||'.apsis-reveal,[data-apsis-reveal]');var s=typeof o.step==='number'?o.step:34;ns.forEach(function(n,i){if(o.from)n.setAttribute('data-apsis-from',o.from);n.classList.remove('apsis-in');n.style.transitionDelay=(Math.min(i,8)*s)+'ms';requestAnimationFrame(function(){requestAnimationFrame(function(){n.classList.add('apsis-in');});});});},
  flipNumber:function(t,v,opts){var el=resolveEl(t);if(!el)return;opts=opts||{};var dir=opts.direction||'up';var cls=dir==='down'?'apsis-num-down':(dir==='pop'?'apsis-num-hop':'apsis-num-up');el.textContent=String(v);el.classList.remove('apsis-num-up','apsis-num-down','apsis-num-hop');void el.offsetWidth;el.classList.add(cls);fireHaptic(opts.haptic===undefined?'light':opts.haptic);setTimeout(function(){el.classList.remove(cls);},(opts.duration||320)+80);},
  countUp:function(t,to,opts){var el=resolveEl(t);if(!el)return;opts=opts||{};var from=typeof opts.from==='number'?opts.from:0,dur=Math.round((opts.duration||480)/cfg.speed),dec=opts.decimals||0,pre=opts.prefix||'',suf=opts.suffix||'',ease=opts.easing||'outCubic',t0=performance.now();function tick(now){var p=Math.min(1,(now-t0)/Math.max(60,dur));var e=ease==='linear'?p:(ease==='outBack'?(1+1.70158*Math.pow(p-1,3)+1.70158*Math.pow(p-1,2)):(1-Math.pow(1-p,3)));var v=from+(to-from)*e;el.textContent=typeof opts.format==='function'?opts.format(v):(pre+v.toFixed(dec)+suf);if(p<1)requestAnimationFrame(tick);}requestAnimationFrame(tick);},
  transition:function(t,nextOrFn,opts){var el=resolveEl(t);if(!el)return;opts=opts||{};var p=opts.preset||'depth';var cls='apsis-tx-'+(TX_CLS.indexOf('apsis-tx-'+p)>=0?p:'depth');function run(n){TX_CLS.forEach(function(c){n.classList.remove(c);});void n.offsetWidth;n.classList.add(cls);setTimeout(function(){n.classList.remove(cls);},(opts.duration||320)+100);}if(typeof nextOrFn==='function'){nextOrFn(el);run(el);}else{var nx=resolveEl(nextOrFn);if(nx){el.hidden=true;nx.hidden=false;run(nx);}}fireHaptic(opts.haptic===undefined?'light':opts.haptic);},
  sortable:function(t,opts){var box=resolveEl(t);if(!box)return null;opts=opts||{};if(box._apsisSortable)box._apsisSortable.destroy();var grp=opts.group?String(opts.group):'';var laneEl=opts.laneEl||box;var laneId=opts.laneId||(laneEl.dataset&&(laneEl.dataset.lane||laneEl.dataset.id))||laneEl.id||'lane';var getOrder=function(){return Array.prototype.slice.call(box.children).map(function(n,i){return (n.dataset&&n.dataset.id)||n.id||String(i);});};var entry={box:box,laneEl:laneEl,laneId:laneId,getOrder:getOrder};if(grp){if(!GROUPS[grp])GROUPS[grp]=[];GROUPS[grp].push(entry);}var ctrl={laneId:laneId,getOrder:getOrder,destroy:function(){if(grp&&GROUPS[grp])GROUPS[grp]=GROUPS[grp].filter(function(g){return g!==entry;});delete box._apsisSortable;}};box._apsisSortable=ctrl;return ctrl;},
  kanban:function(t,opts){var b=resolveEl(t);if(!b)return null;opts=opts||{};var grp=opts.group||('kb_'+(++kbSeq));var ls=Array.prototype.slice.call(b.querySelectorAll(opts.laneSelector||'[data-apsis-lane],.apsis-lane'));var cs=ls.map(function(ln,i){return motion.sortable(ln.querySelector(opts.listSelector||'[data-apsis-list],.apsis-lane-list')||ln,Object.assign({},opts,{group:grp,laneEl:ln,laneId:(ln.dataset&&(ln.dataset.lane||ln.dataset.id))||ln.id||('lane_'+i)}));}).filter(Boolean);var api={group:grp,lanes:cs,getState:function(){return groupState(grp);},destroy:function(){cs.forEach(function(c){c.destroy();});}};b._apsisKanban=api;return api;},
  animateChart:function(t,opts){var root=t?resolveEl(t):document;if(!root)return;opts=opts||{};var dur=Math.round((opts.duration||620)/cfg.speed),step=Math.round((typeof opts.step==='number'?opts.step:46)/cfg.speed);if(root.classList)root.classList.remove('apsis-chart-idle');root.querySelectorAll('.apsis-bar,.apsis-bar-v,.apsis-bar-h,[data-apsis-bar]').forEach(function(el,i){var isH=el.classList.contains('apsis-bar-h')||el.getAttribute('data-apsis-bar')==='h';el.style.transition='none';el.style.transform=isH?'scaleX(0)':'scaleY(0)';el.style.opacity='0.2';requestAnimationFrame(function(){requestAnimationFrame(function(){var dl=Math.min(i,14)*step;el.style.transition='transform '+dur+'ms cubic-bezier(0.22,1,0.36,1) '+dl+'ms, opacity '+Math.round(dur*0.55)+'ms ease '+dl+'ms';el.style.transform=isH?'scaleX(1)':'scaleY(1)';el.style.opacity='1';});});});root.querySelectorAll('.apsis-ring,[data-apsis-ring]').forEach(function(el,i){var c=251.3;try{if(el.getTotalLength&&el.getTotalLength()>0)c=el.getTotalLength();}catch(_){}var pct=Math.max(0,Math.min(100,parseFloat(el.getAttribute('data-apsis-pct')||el.getAttribute('data-apsis-ring')||'75')||75));el.style.transition='none';el.style.strokeDasharray=c.toFixed(2);el.style.strokeDashoffset=c.toFixed(2);requestAnimationFrame(function(){requestAnimationFrame(function(){el.style.transition='stroke-dashoffset '+dur+'ms cubic-bezier(0.22,1,0.36,1) '+(i*step)+'ms';el.style.strokeDashoffset=(c*(1-pct/100)).toFixed(2);});});});}
};
window.apsis={
  theme:theme,style:styleName,viewport:'web',artifactId:aid,version:ver,motion:motion,
  sendAction:function(t){if(t)post({action:'sendAction',text:String(t)});},
  copyText:function(t){if(t==null)return false;post({action:'copyText',text:String(t)});return true;},
  toast:function(m){if(m)post({action:'toast',message:String(m)});},
  haptic:function(s){post({action:'haptic',style:s?String(s):'light'});},
  openArtifact:function(id){if(id)post({action:'openArtifact',artifactId:String(id)});},
  downloadFile:function(n,c,m){if(!n||c==null)return false;post({action:'downloadFile',name:String(n),content:String(c),mimeType:m?String(m):'text/plain'});return true;},
  setState:function(k,v){var key=String(k);stateMap[key]=v;post({action:'setState',key:key,value:v});return true;},
  getState:function(k,d){var key=String(k);return Object.prototype.hasOwnProperty.call(stateMap,key)?stateMap[key]:d;}
};
function boot(){try{document.querySelectorAll('.apsis-eq').forEach(function(e){if(!e.children.length)e.innerHTML='<i></i><i></i><i></i>';});var rv=document.querySelectorAll('.apsis-reveal,[data-apsis-reveal]');if(rv.length){if('IntersectionObserver' in window){var io=new IntersectionObserver(function(es){var c=0;es.forEach(function(en){if(en.isIntersecting){en.target.style.transitionDelay=(Math.min(c++,7)*32)+'ms';en.target.classList.add('apsis-in');io.unobserve(en.target);}});},{threshold:0.06});rv.forEach(function(n){io.observe(n);});}else{motion.stagger();}}var ch=document.querySelectorAll('.apsis-chart,[data-apsis-chart]');ch.forEach(function(n){motion.animateChart(n,{haptic:false});});}catch(_){}}
if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',boot,{once:true});else boot();
document.addEventListener('click',function(ev){try{var el=ev.target&&ev.target.closest?ev.target.closest('a[download]'):null;if(!el)return;var href=el.getAttribute('href')||'';var name=el.getAttribute('download')||'download';if(/^data:/i.test(href)){ev.preventDefault();window.apsis.downloadFile(name,href,'');}else if(/^blob:/i.test(href)){ev.preventDefault();fetch(href).then(function(r){return r.blob();}).then(function(bl){var fr=new FileReader();fr.onload=function(){window.apsis.downloadFile(name,String(fr.result||''),bl.type||'');};fr.readAsDataURL(bl);}).catch(function(){});}}catch(_){}},true);
})();</script>`;
}

function findTagOpenEnd(html: string, tagName: string): number {
  const re = new RegExp(`<${tagName}(?:\\s[^>]*)?>`, "i");
  const m = re.exec(html);
  if (!m) return -1;
  return m.index + m[0].length;
}

export function injectApsisArtifactBridge(rawHtml: string, opts: ArtifactBridgeOptions): string {
  const trimmed = rawHtml.trim();
  const shim = `<meta name="color-scheme" content="${opts.theme}" />${buildMotionKitCss(opts.accentHex ?? (opts.theme === "light" ? "#b84e1d" : "#e07d4b"))}${buildBridgeScript(opts)}`;

  const hasDoc = /<!doctype|<html[\s>]/i.test(trimmed);
  if (!hasDoc) {
    const bg = opts.theme === "light" ? "#FAF8F4" : "#0E0F12";
    const fg = opts.theme === "light" ? "#171614" : "#EEECE8";
    return `<!doctype html><html><head><meta charset="utf-8" /><meta name="viewport" content="width=device-width, initial-scale=1.0" />${shim}<style>body{margin:0;padding:16px;font-family:Inter,'PingFang SC','Noto Sans SC',-apple-system,sans-serif;background:${bg};color:${fg};}</style></head><body>${trimmed}</body></html>`;
  }

  const headEnd = findTagOpenEnd(trimmed, "head");
  if (headEnd > 0) {
    return `${trimmed.slice(0, headEnd)}${shim}${trimmed.slice(headEnd)}`;
  }
  const htmlEnd = findTagOpenEnd(trimmed, "html");
  if (htmlEnd > 0) {
    return `${trimmed.slice(0, htmlEnd)}<head>${shim}</head>${trimmed.slice(htmlEnd)}`;
  }
  return `${shim}${trimmed}`;
}
