// Home PC side of remote testing. The code and session live in a folder outside git, given by CROSSTOUR_REMOTE_DIR.
//   node remote.mjs link CODE        check and keep the code shown on the unit
//   node remote.mjs wait [SECONDS]   wait until the unit says hello
//   node remote.mjs run "cmd" ...    send commands as one batch, print the answer, save a picture if there is one
//                                    a command that starts with - may fail without ending the batch
import { pbkdf2Sync, createCipheriv, createDecipheriv, randomBytes } from 'node:crypto';
import { gzipSync, gunzipSync } from 'node:zlib';
import { readFileSync, writeFileSync, mkdirSync, existsSync } from 'node:fs';
import { join } from 'node:path';

const dir = process.env.CROSSTOUR_REMOTE_DIR, relay = 'https://ntfy.sh/', letters = 'ACDEFGHJKMNPQRTUVWXY34679';
if (!dir) { console.error('Set CROSSTOUR_REMOTE_DIR to a private folder outside git.'); process.exit(2); }
mkdirSync(dir, { recursive: true });
const file = join(dir, 'state.json'), state = existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')) : {};
const save = () => writeFileSync(file, JSON.stringify(state));
// Leaving by itself lets open connections close first.
process.on('uncaughtException', e => { console.error(e.message); process.exitCode = 1; });
const die = m => { throw new Error(m); };
const [what, ...rest] = process.argv.slice(2);

if (what === 'link') {
  const code = rest.join('').toUpperCase().replace(/[^A-Z0-9]/g, '');
  const k = [...code].map(x => letters.indexOf(x));
  if (k.length !== 16 || k.includes(-1) || k.slice(0, 15).reduce((s, x, i) => s + x * (i + 1), 0) % letters.length !== k[15]) die('That code has a wrong letter. Letters used: ' + letters);
  writeFileSync(file, JSON.stringify({ code })); console.log('Code kept.');
} else {
if (!state.code) die('No code yet.');
const k = pbkdf2Sync(state.code, 'crosstour-remote-1', 100000, 64, 'sha256'), key = k.subarray(0, 32);
const toUnit = 'ct' + k.subarray(32, 48).toString('hex'), toPc = 'ct' + k.subarray(48, 64).toString('hex');

function open(b) {
  const d = createDecipheriv('aes-256-gcm', key, b.subarray(0, 12)); d.setAAD(Buffer.from('to-pc')); d.setAuthTag(b.subarray(-16));
  return JSON.parse(gunzipSync(Buffer.concat([d.update(b.subarray(12, -16)), d.final()]), { maxOutputLength: 64e6 }).toString('utf8'));
}
async function read(m, signal) {
  if (!m.attachment) return open(Buffer.from(m.message, 'base64'));
  const a = new URL(m.attachment.url); if (a.origin !== 'https://ntfy.sh') throw new Error('elsewhere');
  return open(Buffer.from(await (await fetch(a, { redirect: 'error', signal })).arrayBuffer()));
}
async function send(o) {
  const n = randomBytes(12), c = createCipheriv('aes-256-gcm', key, n); c.setAAD(Buffer.from('to-unit'));
  const body = Buffer.concat([n, c.update(JSON.stringify(o), 'utf8'), c.final(), c.getAuthTag()]).toString('base64');
  if (body.length > 4000) die('Too many commands at once.');
  const r = await fetch(relay + toUnit, { method: 'PUT', body, headers: { Firebase: 'no' } }); if (!r.ok) die('The relay answered ' + r.status);
}
async function* incoming(since, until) {
  while (Date.now() < until) {
    const stop = new AbortController(), t = setTimeout(() => stop.abort(), until - Date.now());
    try {
      const r = await fetch(relay + toPc + '/json?since=' + since, { signal: stop.signal }); if (!r.ok) die('The relay answered ' + r.status);
      let text = ''; const u = new TextDecoder();
      for await (const part of r.body) {
        text += u.decode(part, { stream: true }); let i;
        while ((i = text.indexOf('\n')) >= 0) {
          const line = text.slice(0, i); text = text.slice(i + 1); let m, plain; try { m = JSON.parse(line); } catch { continue; }
          if (m.event !== 'message') continue; since = m.id;
          try {
            plain = await read(m, stop.signal);
          } catch (e) { if (stop.signal.aborted) return; continue; } // Not from our unit.
          yield { plain, id: m.id, time: m.time };
        }
      }
    } catch (e) { if (stop.signal.aborted) return; await new Promise(r => setTimeout(r, 2000)); } finally { clearTimeout(t); stop.abort(); }
  }
}
if (what === 'wait') {
  const until = Date.now() + (Number(rest[0]) || 60) * 1000; let h, last, n;
  do {
    const r = await fetch(relay + toPc + '/json?poll=1&since=70m'); if (!r.ok) die('The relay answered ' + r.status);
    for (const line of (await r.text()).split('\n')) {
      const m = line && JSON.parse(line); if (!m || m.event !== 'message') continue;
      let o; try { o = await read(m); } catch { continue; }
      if (o.hello) { h = { ...o, time: m.time }; n = 0; } else if (h && o.s === h.hello) n = Math.max(n, o.n); else continue;
      last = m.id;
    }
    if (h && Date.now() / 1000 - h.time > h.minutes * 60) h = null;
    if (!h) await new Promise(r => setTimeout(r, 3000));
  } while (!h && Date.now() < until);
  if (!h) die('No unit yet.');
  if (h.hello === state.session) n = Math.max(n, state.n || 0);
  Object.assign(state, { session: h.hello, since: h.time, n, last }); save();
  console.log(`Linked. App version ${h.version}, on since ${new Date(h.time * 1000).toLocaleTimeString()}, ${h.minutes} minutes in all.`);
}
else if (what === 'run') {
  if (!state.session) die('Run wait first.'); if (!rest.length) die('No commands.');
  const n = state.n = (state.n || 0) + 1, from = state.last; save(); await send({ s: state.session, n, c: rest.join('\n') });
  let done = false;
  for await (const { plain: m, id, time } of incoming(from, Date.now() + (Number(process.env.WAIT) || 240) * 1000)) {
    // The relay may repeat old messages, so only a later hello counts.
    if (m.hello && m.hello !== state.session && time > state.since) die('The unit started a new session. Run wait again.');
    if (m.s !== state.session || m.n !== n) continue;
    state.last = id; save(); console.log(m.text.trimEnd());
    if (m.img) { const p = join(dir, `screen-${n}.jpg`); writeFileSync(p, Buffer.from(m.img, 'base64')); console.log('Picture: ' + p); }
    done = true; process.exitCode = m.ok ? 0 : 1; break;
  }
  if (!done) die('No answer in time.');
} else die('Use link, wait or run.');
}
