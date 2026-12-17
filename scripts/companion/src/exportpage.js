import {exportGLB,exportMesh} from './export.js';
const bytes=b=>Uint8Array.from(atob(b),c=>c.charCodeAt(0)),save=(blob,name)=>{const a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download=name;a.click()};
document.getElementById('glb').onclick=async()=>save(new Blob([bytes(await exportGLB())]),'gimbal.glb');
document.getElementById('java').onclick=async()=>save(await new Response(new Blob([bytes(exportMesh())]).stream().pipeThrough(new CompressionStream('gzip'))).blob(),'figur.bin.gz');
