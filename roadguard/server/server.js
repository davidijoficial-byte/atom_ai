'use strict';
const http = require('node:http');
const crypto = require('node:crypto');
const path = require('node:path');
const fs = require('node:fs');
const fsp = require('node:fs/promises');
const { Transform } = require('node:stream');
const { pipeline } = require('node:stream/promises');
const { URL } = require('node:url');
const WebSocket = require('ws');
const SftpClient = require('ssh2-sftp-client');
const { Client: FtpClient } = require('basic-ftp');

const PORT = Number(process.env.PORT || 8080);
const API_TOKEN = process.env.ROADGUARD_API_TOKEN || '';
const MAX_UPLOAD_BYTES = Number(process.env.MAX_UPLOAD_MB || 250) * 1024 * 1024;
const ALLOWED_ORIGINS = (process.env.ALLOWED_ORIGINS || '*').split(',').map(x => x.trim()).filter(Boolean);
const QUEUE_DIR = process.env.ROADGUARD_QUEUE_DIR || '/data/roadguard-queue';
const rooms = new Map();
let queueBusy = false;
fs.mkdirSync(QUEUE_DIR, { recursive: true });

function sendJson(res, status, value) {
  const body = Buffer.from(JSON.stringify(value));
  res.writeHead(status, {'content-type':'application/json; charset=utf-8','content-length':body.length,'cache-control':'no-store'});
  res.end(body);
}
function safeEqual(a,b) {
  const x=Buffer.from(String(a||'')), y=Buffer.from(String(b||''));
  return x.length===y.length && x.length>0 && crypto.timingSafeEqual(x,y);
}
function authorized(req) {
  return safeEqual(String(req.headers.authorization||'').replace(/^Bearer\s+/i,''),API_TOKEN);
}
function originAllowed(origin) {
  return !origin || ALLOWED_ORIGINS.includes('*') || ALLOWED_ORIGINS.includes(origin);
}
function safeFilename(input) {
  const base=path.basename(String(input||'clip.mp4')).replace(/[^a-zA-Z0-9._-]/g,'_').slice(0,120);
  return base && base!=='.' && base!=='..' ? base : 'clip.mp4';
}
function uploadPath(filename) {
  const folder=String(process.env.UPLOAD_PATH||'/roadguard').replace(/\\/g,'/').replace(/\/+$/,'');
  return folder+'/'+filename;
}
function requiredEnv(names) {
  const missing=names.filter(name=>!process.env[name]);
  if(missing.length) throw new Error('Faltan variables del servidor: '+missing.join(', '));
}
async function forwardClip(filePath,filename) {
  const protocol=String(process.env.UPLOAD_PROTOCOL||'').toLowerCase();
  const remote=uploadPath(filename);
  if(protocol==='sftp') {
    requiredEnv(['UPLOAD_HOST','UPLOAD_USER','UPLOAD_PASSWORD','SFTP_HOST_KEY_SHA256']);
    const sftp=new SftpClient();
    const expected=process.env.SFTP_HOST_KEY_SHA256.replace(/^SHA256:/,'').replace(/=/g,'');
    try {
      await sftp.connect({host:process.env.UPLOAD_HOST,port:Number(process.env.UPLOAD_PORT||22),username:process.env.UPLOAD_USER,password:process.env.UPLOAD_PASSWORD,hostHash:'sha256',hostVerifier:hash=>String(hash).replace(/=/g,'')===expected});
      await sftp.mkdir(path.posix.dirname(remote),true);
      await sftp.put(fs.createReadStream(filePath),remote);
    } finally { await sftp.end().catch(()=>{}); }
    return;
  }
  if(protocol==='ftps'||protocol==='ftp') {
    requiredEnv(['UPLOAD_HOST','UPLOAD_USER','UPLOAD_PASSWORD']);
    if(protocol==='ftp'&&process.env.ALLOW_INSECURE_FTP!=='true') throw new Error('FTP sin cifrar está bloqueado. Usa FTPS o SFTP.');
    const ftp=new FtpClient(30000);
    try {
      await ftp.access({host:process.env.UPLOAD_HOST,port:Number(process.env.UPLOAD_PORT||21),user:process.env.UPLOAD_USER,password:process.env.UPLOAD_PASSWORD,secure:protocol==='ftps'});
      await ftp.ensureDir(path.posix.dirname(remote));
      await ftp.uploadFrom(filePath,remote);
    } finally { ftp.close(); }
    return;
  }
  throw new Error('Configura UPLOAD_PROTOCOL como sftp o ftps en el servidor.');
}
async function queuedFiles() {
  return (await fsp.readdir(QUEUE_DIR)).filter(n=>n.endsWith('.clip')).sort();
}
async function processQueue() {
  if(queueBusy||!process.env.UPLOAD_PROTOCOL) return;
  queueBusy=true;
  try {
    for(const storedName of await queuedFiles()) {
      const filePath=path.join(QUEUE_DIR,storedName);
      const originalName=storedName.slice(storedName.indexOf('_')+1);
      try {
        await forwardClip(filePath,originalName);
        await fsp.unlink(filePath);
        console.log('Clip reenviado:',originalName);
      } catch(error) {
        console.error('Reenvío pendiente; se reintentará:',originalName,error.message);
        break;
      }
    }
  } finally { queueBusy=false; }
}
const server=http.createServer(async(req,res)=>{
  const origin=req.headers.origin;
  if(!originAllowed(origin)) return sendJson(res,403,{error:'Origen no permitido'});
  if(req.method==='OPTIONS') {
    res.writeHead(204,{'access-control-allow-origin':origin||'*','access-control-allow-methods':'GET,POST,OPTIONS','access-control-allow-headers':'Authorization,Content-Type,X-Clip-Name','access-control-max-age':'600','vary':'Origin'});
    return res.end();
  }
  if(origin) { res.setHeader('access-control-allow-origin',origin); res.setHeader('vary','Origin'); }
  const url=new URL(req.url,'http://localhost');
  if(req.method==='GET'&&url.pathname==='/health') {
    return sendJson(res,200,{service:'ROADGUARD relay',status:'ok',signaling:Boolean(API_TOKEN),clipUpload:Boolean(process.env.UPLOAD_PROTOCOL),queuedClips:(await queuedFiles()).length,version:'0.2.0'});
  }
  if(req.method==='POST'&&url.pathname==='/api/clips') {
    if(!authorized(req)) return sendJson(res,401,{error:'Token no válido'});
    if(Number(req.headers['content-length']||0)>MAX_UPLOAD_BYTES) return sendJson(res,413,{error:'El clip supera el límite configurado'});
    const filename=safeFilename(req.headers['x-clip-name']||url.searchParams.get('name'));
    const storedName=Date.now()+'_'+crypto.randomUUID()+'_'+filename+'.clip';
    const filePath=path.join(QUEUE_DIR,storedName);
    let received=0;
    const limiter=new Transform({transform(chunk,enc,cb){received+=chunk.length;if(received>MAX_UPLOAD_BYTES)return cb(new Error('El clip supera el límite configurado'));cb(null,chunk);}});
    try {
      await pipeline(req,limiter,fs.createWriteStream(filePath,{flags:'wx'}));
      if(!received) { await fsp.unlink(filePath).catch(()=>{}); return sendJson(res,400,{error:'El clip está vacío'}); }
      sendJson(res,202,{ok:true,queued:true,filename,bytes:received,message:'Clip guardado en cola persistente; se reenviará cuando el destino esté disponible.'});
      processQueue().catch(error=>console.error('Queue worker error:',error.message));
    } catch(error) {
      await fsp.unlink(filePath).catch(()=>{});
      console.error('Clip receive failed:',error.message);
      if(!res.headersSent) return sendJson(res,error.message.includes('supera')?413:400,{error:error.message});
      res.destroy();
    }
    return;
  }
  return sendJson(res,404,{error:'Ruta no encontrada'});
});
const wss=new WebSocket.Server({noServer:true,maxPayload:1024*1024});
server.on('upgrade',(req,socket,head)=>{
  const url=new URL(req.url,'http://localhost');
  if(url.pathname!=='/signal'||!originAllowed(req.headers.origin)) { socket.write('HTTP/1.1 403 Forbidden\r\n\r\n'); return socket.destroy(); }
  wss.handleUpgrade(req,socket,head,ws=>wss.emit('connection',ws));
});
wss.on('connection',ws=>{
  ws.isAlive=true; ws.on('pong',()=>{ws.isAlive=true;});
  let roomId=null,peerRole=null;
  ws.on('message',raw=>{
    let message; try { message=JSON.parse(raw.toString()); } catch { return ws.close(1003,'JSON requerido'); }
    if(!roomId) {
      if(message.type!=='auth'||!API_TOKEN||!safeEqual(message.token,API_TOKEN)) return ws.close(1008,'Autenticación requerida');
      roomId=String(message.room||'').replace(/[^a-zA-Z0-9_-]/g,'').slice(0,48);
      peerRole=message.role==='camera'?'camera':message.role==='receiver'?'receiver':null;
      if(!roomId||!peerRole) return ws.close(1008,'Sala o rol no válido');
      const peers=rooms.get(roomId)||new Set();
      if(peers.size>=2) return ws.close(1013,'La sala ya tiene dos dispositivos');
      peers.add(ws); rooms.set(roomId,peers);
      ws.send(JSON.stringify({type:'ready',room:roomId,role:peerRole}));
      for(const peer of peers) if(peer!==ws&&peer.readyState===WebSocket.OPEN) peer.send(JSON.stringify({type:'peer-joined',role:peerRole}));
      return;
    }
    if(!['offer','answer','ice','hangup','ping'].includes(message.type)) return;
    const peers=rooms.get(roomId); if(!peers) return;
    const outgoing=JSON.stringify({type:message.type,data:message.data||null,from:peerRole});
    for(const peer of peers) if(peer!==ws&&peer.readyState===WebSocket.OPEN) peer.send(outgoing);
  });
  ws.on('close',()=>{
    if(!roomId) return;
    const peers=rooms.get(roomId); if(!peers) return;
    peers.delete(ws);
    for(const peer of peers) if(peer.readyState===WebSocket.OPEN) peer.send(JSON.stringify({type:'peer-left',role:peerRole}));
    if(!peers.size) rooms.delete(roomId);
  });
});
const heartbeat=setInterval(()=>{
  for(const ws of wss.clients) { if(!ws.isAlive){ws.terminate();continue;} ws.isAlive=false; ws.ping(); }
},30000);
const queueTimer=setInterval(()=>processQueue().catch(error=>console.error('Queue worker error:',error.message)),15000);
server.listen(PORT,'0.0.0.0',()=>{
  console.log('ROADGUARD relay listening on '+PORT+'; queue: '+QUEUE_DIR);
  processQueue().catch(error=>console.error('Initial queue worker error:',error.message));
});
process.on('SIGTERM',()=>{
  clearInterval(heartbeat); clearInterval(queueTimer);
  server.close(()=>process.exit(0));
});
