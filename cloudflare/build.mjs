import {mkdir,copyFile,writeFile} from 'node:fs/promises';
const root=new URL('../',import.meta.url),out=new URL('./public/',import.meta.url);
await mkdir(new URL('splicing/',out),{recursive:true});
for(const f of ['index.html','manifest.webmanifest','icon.svg','icon-maskable.svg','sw.js'])await copyFile(new URL(f,root),new URL(f,out));
const res=await fetch('https://raw.githubusercontent.com/inevitableworry/Fiber-Splicing/cf4b5b684773454bc2f201f79e2cb0cf6dd23185/index.html');
if(!res.ok)throw Error('Fiber-Splicing source unavailable: '+res.status);
await writeFile(new URL('splicing/index.html',out),await res.text());
