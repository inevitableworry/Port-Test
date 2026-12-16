
import {createRemoteJWKSet,jwtVerify} from 'jose';
const ORIGIN='https://fiber.orosapp.us', LABEL=/^RPL2\.GSMDF[12]\.0[12]\.(0[1-9]|1[0-9]|2[0-8])$/;
const headers={'Cache-Control':'no-store','X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer','X-Frame-Options':'DENY'};
const json=(body,status=200,extra={})=>Response.json(body,{status,headers:{...headers,...extra}});
const err=(message,status)=>json({error:message},status);
const str=(x,n=160)=>typeof x==='string'&&x.length<=n;
const num=(x,a,b)=>Number.isInteger(x)&&x>=a&&x<=b;
const now=()=>Date.now()/1000;
const id=()=>crypto.randomUUID().replaceAll('-','');
const sha=async s=>Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(s))),v=>v.toString(16).padStart(2,'0')).join('');
const cookie=(r,n)=>r.headers.get('Cookie')?.split(';').map(x=>x.trim()).find(x=>x.startsWith(n+'='))?.slice(n.length+1)||'';
const setCookie=(name,value,age)=>name+'='+value+'; Path=/; Max-Age='+age+'; Secure; HttpOnly; SameSite=Strict';
const all=async q=>(await q.all()).results;
let jwks,issuer;
async function authenticate(r,e){
  if(!/^https:\/\/[a-z0-9-]+\.cloudflareaccess\.com$/.test(e.ACCESS_TEAM_DOMAIN||'')||!e.ACCESS_AUD) return null;
  const token=r.headers.get('Cf-Access-Jwt-Assertion');
  if(!token)return null;
  try{
    if(issuer!==e.ACCESS_TEAM_DOMAIN){issuer=e.ACCESS_TEAM_DOMAIN;jwks=createRemoteJWKSet(new URL(issuer+'/cdn-cgi/access/certs'))}
    const {payload:p}=await jwtVerify(token,jwks,{issuer,audience:e.ACCESS_AUD,algorithms:['RS256'],requiredClaims:['exp','sub','iat']});
    if(!str(p.sub,300)||!p.sub||!str(p.email,320)||!p.email)return null;
    const email=p.email.toLowerCase();
    return {subject:await sha(issuer+'|'+p.sub),email,allowed:(e.ADMIN_EMAILS||'').split(',').map(s=>s.trim().toLowerCase()).includes(email)};
  }catch{return null}
}
async function admin(r,e,user){
  if(!user.allowed)return false;
  const t=cookie(r,'pt_admin');if(!/^[a-f0-9]{64}$/.test(t))return false;
  return !!await e.DB.prepare('SELECT 1 FROM admin_sessions WHERE token=? AND owner=? AND expires>?').bind(await sha(t),user.subject,now()).first();
}
function validate(p){
  if(!p||!str(p.name,80)||!['solo','host','viewer'].includes(p.role)||!str(p.partner||'',80)||typeof p.paired!=='boolean'||!Array.isArray(p.racks)||!num(p.racks.length,1,50))return false;
  const ids=new Set();
  for(const r of p.racks){
    if(!r||!str(r.id,66)||!/^r-[a-z0-9-]{1,64}$/.test(r.id)||ids.has(r.id))return false;ids.add(r.id);
    if(!['title','rearTitle','building','room'].every(k=>str(r[k]??'')))return false;
    if((r.building||r.room)&&(!/^RPL\d{1,12}$/.test(r.building)||!/^MDF\d{1,12}$/.test(r.room)))return false;
    for(const [k,n] of [['results',4992],['legacyResults',2496]])if(!Array.isArray(r[k])||r[k].length!==n||r[k].some(v=>!num(v,0,2)))return false;
    for(const [k,n,m] of [['units',52,160],['rearUnits',52,160],['cassettes',208,160],['fibers',2496,160],['directionFibers',4992,160],['portNotes',2496,500],['fiberNotes',4992,500]]){
      const a=r[k]??{};if(!a||typeof a!=='object'||Array.isArray(a)||Object.keys(a).length>n||Object.entries(a).some(([i,v])=>!/^(0|[1-9]\d{0,4})$/.test(i)||Number(i)>=n||!str(v,m)))return false;
    }
  }
  return ids.has(p.active)&&(p.highlight===null||num(p.highlight,0,4991))&&p.guide&&typeof p.guide.on==='boolean'&&(p.guide.index===null||num(p.guide.index,0,4991));
}
async function pack(obj){const stream=new Blob([JSON.stringify(obj)]).stream().pipeThrough(new CompressionStream('gzip'));return new Response(stream).arrayBuffer()}
async function unpack(blob){return new Response(new Blob([new Uint8Array(blob)]).stream().pipeThrough(new DecompressionStream('gzip'))).json()}
async function body(r){if(r.headers.get('Origin')!==ORIGIN||!/^application\/json(?:;|$)/i.test(r.headers.get('Content-Type')||''))return null;let raw=await r.text();if(new TextEncoder().encode(raw).length>16*1024*1024)return null;try{return JSON.parse(raw)}catch{return null}}
async function work(r,e,u,p){
  if(!validate(p))return err('Invalid work snapshot',400);
  const t=cookie(r,'pt_worker');
  let worker=/^[a-f0-9]{32}$/.test(t)?t:id();
  let owner=await e.DB.prepare('SELECT owner FROM workers WHERE id=?').bind(worker).first();
  if(owner&&owner.owner!==u.subject)worker=id();
  const ts=now(),meta=JSON.stringify({name:p.name,role:p.role,partner:p.partner,paired:p.paired,active:p.active,highlight:p.highlight,guide:p.guide});
  const queries=[e.DB.prepare('INSERT INTO workers(id,owner,updated,meta) VALUES(?,?,?,?) ON CONFLICT(id) DO UPDATE SET updated=excluded.updated,meta=excluded.meta WHERE owner=excluded.owner').bind(worker,u.subject,ts,meta)];
  for(const a of p.racks){
    const packed=await pack(a);if(packed.byteLength>1800000)return err('Rack data too large for database; export before continuing',413);
    const tests=a.results.join(''),pass=a.results.filter(x=>x===1).length,fail=a.results.filter(x=>x===2).length;
    const summary=JSON.stringify({id:a.id,title:a.title,building:a.building||'',room:a.room||'',pass,fail,untested:4992-pass-fail});
    const hash=await sha(JSON.stringify(a));
    queries.push(e.DB.prepare('INSERT INTO racks(worker,rack_id,label,tests,summary,payload,hash) VALUES(?,?,?,?,?,?,?) ON CONFLICT(worker,rack_id) DO UPDATE SET label=excluded.label,tests=excluded.tests,summary=excluded.summary,payload=excluded.payload,hash=excluded.hash WHERE racks.hash<>excluded.hash').bind(worker,a.id,a.title.trim().toUpperCase(),tests,summary,packed,hash));
  }
  queries.push(e.DB.prepare('DELETE FROM racks WHERE worker=? AND rack_id NOT IN (SELECT value FROM json_each(?))').bind(worker,JSON.stringify(p.racks.map(a=>a.id))));
  await e.DB.batch(queries);return json({ok:true,id:worker},200,{'Set-Cookie':setCookie('pt_worker',worker,31536000)});
}
function checkEvent(p){
  const keys=['id','rack','unit','fiber','status','technician','room','path','cabinet','tray','note','line','half'];
  return p&&Object.keys(p).length===keys.length&&keys.every(k=>Object.hasOwn(p,k))&&str(p.id,80)&&/^[a-zA-Z0-9-]{16,80}$/.test(p.id)&&str(p.rack)&&LABEL.test(p.rack)&&num(p.unit,1,52)&&num(p.fiber,1,96)&&num(p.line,0,196)&&num(p.half,1,2)&&['complete','working','issue','pending'].includes(p.status)&&['technician','room','path','cabinet','tray'].every(k=>str(p[k],100)&&p[k].trim())&&str(p.note,500);
}
async function location(r,e,u,isAdmin){
  const q=new URL(r.url).searchParams,label=(q.get('rack')||'').trim().toUpperCase(),unit=Number(q.get('unit'));
  if(!LABEL.test(label)||!num(unit,1,52))return err('Invalid rack or unit',400);
  const testRows=await all(e.DB.prepare("SELECT substr(r.tests,?,96) AS t FROM racks r JOIN workers w ON r.worker=w.id WHERE r.label=? AND json_extract(w.meta,'$.role')<>'viewer'").bind((unit-1)*96+1,label));
  const tests=Array(96).fill(0);for(const row of testRows)for(let i=0;i<96;i++){const v=Number(row.t[i]);if(v===1||v===2)tests[i]=tests[i]===0||tests[i]===v?v:3}
  const rows=await all(e.DB.prepare('SELECT e.owner,e.created,e.payload FROM splice_events e JOIN (SELECT MAX(seq) seq FROM splice_events WHERE rack=? AND unit=? GROUP BY fiber) latest ON e.seq=latest.seq').bind(label,unit));
  const records={};for(const row of rows){const p=JSON.parse(row.payload);p.created=row.created;if(!isAdmin&&row.owner!==u.subject)p.technician='Restricted to supervisor';records[p.fiber]=p}
  return json({matches:testRows.length,tests,records,admin:isAdmin});
}
async function event(e,u,p){
  if(!checkEvent(p))return err('Invalid splice event',400);
  const raw=JSON.stringify(p);
  await e.DB.prepare('INSERT OR IGNORE INTO splice_events(id,rack,unit,fiber,owner,created,payload) VALUES(?,?,?,?,?,?,?)').bind(p.id,p.rack,p.unit,p.fiber,u.subject,now(),raw).run();
  const old=await e.DB.prepare('SELECT owner,payload FROM splice_events WHERE id=?').bind(p.id).first();
  return old?.owner===u.subject&&old.payload===raw?json({ok:true}):err('Event ID conflict',409);
}
async function training(e){
  // Latest complete event per physical fiber; aggregate contradictory snapshots separately.
  const rows=await all(e.DB.prepare(`WITH latest AS (
      SELECT e.* FROM splice_events e JOIN (SELECT MAX(seq) seq FROM splice_events GROUP BY rack,unit,fiber) l ON l.seq=e.seq
    ), outcomes AS (
      SELECT e.seq,json_extract(e.payload,'$.technician') tech,
      MAX(CASE WHEN w.id IS NOT NULL AND substr(r.tests,(e.unit-1)*96+e.fiber,1)='1' THEN 1 ELSE 0 END) p,
      MAX(CASE WHEN w.id IS NOT NULL AND substr(r.tests,(e.unit-1)*96+e.fiber,1)='2' THEN 1 ELSE 0 END) f
      FROM latest e LEFT JOIN racks r ON r.label=e.rack LEFT JOIN workers w ON r.worker=w.id AND json_extract(w.meta,'$.role')<>'viewer'
      WHERE json_extract(e.payload,'$.status')='complete' GROUP BY e.seq
    ) SELECT tech,COUNT(*) completed,SUM(p=1 AND f=0) pass,SUM(f=1 AND p=0) fail,SUM(p=1 AND f=1) conflict,SUM(p=0 AND f=0) untested FROM outcomes GROUP BY tech`));
  const technicians=Object.create(null);for(const row of rows){const {tech,...stats}=row;technicians[tech]=stats}return json({technicians});
}
async function route(r,e,u){
  const url=new URL(r.url),path=url.pathname,m=r.method;
  if(!path.startsWith('/api/')){
    if(!['GET','HEAD'].includes(m))return err('Method not allowed',405);
    const res=await e.ASSETS.fetch(r),h=new Headers(res.headers);h.set('Cache-Control','private, no-store');h.set('X-Frame-Options','DENY');return new Response(res.body,{status:res.status,headers:h});
  }
  if(!['GET','POST'].includes(m))return err('Method not allowed',405);
  const isAdmin=await admin(r,e,u);
  let p;if(m==='POST'){p=await body(r);if(!p)return err('Invalid origin, JSON or payload size',400)}
  if(path==='/api/config'&&m==='GET')return json({central:true,version:1,admin:isAdmin});
  if(path==='/api/work'&&m==='POST')return work(r,e,u,p);
  if(path==='/api/splicing/location'&&m==='GET')return location(r,e,u,isAdmin);
  if(path==='/api/splicing/event'&&m==='POST')return event(e,u,p);
  if(path==='/api/admin/login'&&m==='POST'){
    if(!u.allowed||!str(p.password,1024)||!str(e.ADMIN_PASSWORD,1024)||e.ADMIN_PASSWORD.length<16)return err('Admin authorization required',401);
    const minute=Math.floor(now()/60);
    const a=await e.DB.prepare('INSERT INTO login_attempts(owner,minute,n) VALUES(?,?,1) ON CONFLICT(owner) DO UPDATE SET minute=excluded.minute,n=CASE WHEN login_attempts.minute=excluded.minute THEN login_attempts.n+1 ELSE 1 END RETURNING n').bind(u.subject,minute).first();
    if(a.n>8)return err('Try again later',429);
    const x=new Uint8Array(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(p.password))),y=new Uint8Array(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(e.ADMIN_PASSWORD)));
    let diff=0;for(let i=0;i<x.length;i++)diff|=x[i]^y[i];if(diff)return err('Invalid admin password',401);
    const token=id()+id();await e.DB.batch([e.DB.prepare('DELETE FROM admin_sessions WHERE expires<=?').bind(now()),e.DB.prepare('INSERT INTO admin_sessions(token,owner,expires) VALUES(?,?,?)').bind(await sha(token),u.subject,now()+43200)]);return json({ok:true},200,{'Set-Cookie':setCookie('pt_admin',token,43200)});
  }
  if(path==='/api/admin/logout'&&m==='POST'){const t=cookie(r,'pt_admin');if(t)await e.DB.prepare('DELETE FROM admin_sessions WHERE token=? AND owner=?').bind(await sha(t),u.subject).run();return json({ok:true},200,{'Set-Cookie':setCookie('pt_admin','',0)})}
  if(path.startsWith('/api/admin/')||path==='/api/splicing/training'){
    if(!isAdmin)return err('Admin authorization required',401);
    if(m!=='GET')return err('Method not allowed',405);
    if(path==='/api/splicing/training')return training(e);
    if(path==='/api/admin/users'){
      const ws=await all(e.DB.prepare('SELECT id,updated,meta FROM workers ORDER BY updated DESC')),rs=await all(e.DB.prepare('SELECT worker,summary FROM racks'));
      const by=new Map();for(const a of rs){if(!by.has(a.worker))by.set(a.worker,[]);by.get(a.worker).push(JSON.parse(a.summary))}
      return json({users:ws.map(w=>{const {name,role,paired,partner,active}=JSON.parse(w.meta);return {id:w.id,updated:w.updated,online:now()-w.updated<30,name,role,paired,partner,active,racks:by.get(w.id)||[]}})});
    }
    const match=path.match(/^\/api\/admin\/users\/([a-f0-9]{32})\/racks\/(r-[a-z0-9-]{1,64})$/);
    if(match){const row=await e.DB.prepare('SELECT r.payload,w.meta,w.updated FROM racks r JOIN workers w ON r.worker=w.id WHERE r.worker=? AND r.rack_id=?').bind(match[1],match[2]).first();if(!row)return err('Unknown rack',404);const meta=JSON.parse(row.meta);return json({rack:await unpack(row.payload),updated:row.updated,guide:meta.active===match[2]?meta.guide:{on:false,index:null},highlight:meta.active===match[2]?meta.highlight:null})}
  }
  return err('Not found',404);
}
export default {async fetch(r,e){if(new URL(r.url).origin!==ORIGIN)return err('Unknown host',403);const u=await authenticate(r,e);if(!u)return err('Cloudflare Access authorization required',403);try{return await route(r,e,u)}catch{return err('Service temporarily unavailable',503)}}};
