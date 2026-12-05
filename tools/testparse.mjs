// 把支付宝 CSV 与微信 xlsx 的解析结果在 node 里复算一遍，
// 用来验证 Importer 的分词 / 表头定位 / 列映射是否真的按预期工作。
import fs from 'fs';
import zlib from 'zlib';

const CSV = '/storage/emulated/0/Download/支付宝交易明细(20261105-20261205).csv';
const XLSX = '/storage/emulated/0/Download/微信支付账单流水文件(20261105-20261205)_20261205191605.xlsx';

// ---- RFC4180，逗号与制表符都当分隔符（和 AlipayBillImporter.split 一致）----
function split(line) {
  const out = []; let cur = ''; let q = false;
  for (let i = 0; i < line.length; i++) {
    const c = line[i];
    if (q) {
      if (c === '"') { if (line[i+1] === '"') { cur += '"'; i++; } else q = false; }
      else cur += c;
    } else if (c === '"') q = true;
    else if (c === ',' || c === '\t') { out.push(cur); cur = ''; }
    else cur += c;
  }
  out.push(cur);
  return out;
}

// ---- 支付宝 ----
const raw = fs.readFileSync(CSV);
const text = new TextDecoder('gb18030').decode(raw);
const lines = text.split(/\r\n|\n|\r/);
let hi = -1;
for (let i = 0; i < Math.min(200, lines.length); i++) {
  const l = lines[i];
  if (l.includes('交易时间') && l.includes('金额') && (l.includes('收/支') || l.includes('收支'))) { hi = i; break; }
}
console.log('支付宝 表头行号 =', hi + 1);
console.log('支付宝 表头 =', split(lines[hi]).map(s => s.replace(/\t/g,'<TAB>')).join(' | '));
const header = split(lines[hi]).map(s => s.trim());
const idx = (names) => { for (const n of names) { const k = header.findIndex(h => h.includes(n)); if (k >= 0) return k; } return -1; };
const COL = {
  time: idx(['交易时间']), cat: idx(['交易分类']), peer: idx(['交易对方']),
  goods: idx(['商品说明']), dir: (()=>{const k=header.findIndex(h=>h==='收/支'); return k>=0?k:idx(['收/支','收支']);})(), amt: idx(['金额']),
  status: idx(['交易状态']), note: idx(['备注']),
};
console.log('支付宝 列映射 =', JSON.stringify(COL));
let nRows = 0, neutral = 0, bad = 0, exp = 0, inc = 0, sum = 0;
for (let i = hi + 1; i < lines.length; i++) {
  const l = lines[i]; if (!l || !l.trim()) continue;
  if (l.startsWith('---') || l.startsWith('===')) continue;
  const c = split(l);
  if (c.length < 4) { bad++; continue; }
  const t = (c[COL.time] || '').trim();
  if (!/^\d{4}[-/]\d{1,2}[-/]\d{1,2}/.test(t) && !/^\d{4}年\d{1,2}月/.test(t)) { bad++; continue; }
  const dir = (c[COL.dir] || '').trim();
  const amtS = (c[COL.amt] || '').replace(/[¥￥,元\s]/g, '');
  const cents = Math.round(parseFloat(amtS) * 100);
  if (!isFinite(cents) || cents <= 0) { bad++; continue; }
  if (dir.includes('不计') || dir.includes('中性')) { neutral++; continue; }
  nRows++;
  if (dir.includes('支出')) { exp++; sum += cents; } else { inc++; }
}
console.log(`支付宝 结果：入账 ${nRows} 笔（支出 ${exp} / 收入 ${inc}），不计收支 ${neutral} 行，问题行 ${bad}，支出合计 ¥${(sum/100).toFixed(2)}`);

// ---- 微信 xlsx ----
const buf = fs.readFileSync(XLSX);
// 解 ZIP
function unzip(b) {
  const out = {};
  let p = 0;
  while (p < b.length - 4) {
    if (b.readUInt32LE(p) !== 0x04034b50) { p++; continue; }
    const method = b.readUInt16LE(p + 8);
    const csize = b.readUInt32LE(p + 18);
    const nlen = b.readUInt16LE(p + 26);
    const elen = b.readUInt16LE(p + 28);
    const name = b.slice(p + 30, p + 30 + nlen).toString('utf8');
    const dataAt = p + 30 + nlen + elen;
    const data = b.slice(dataAt, dataAt + csize);
    try {
      out[name] = method === 0 ? data : zlib.inflateRawSync(data);
    } catch (e) { /* ignore */ }
    p = dataAt + csize;
  }
  return out;
}
const z = unzip(buf);
console.log('微信 zip 条目 =', Object.keys(z).join(', '));
const shared = z['xl/sharedStrings.xml'] ? z['xl/sharedStrings.xml'].toString('utf8') : '';
const strings = [...shared.matchAll(/<si>([\s\S]*?)<\/si>/g)].map(m =>
  [...m[1].matchAll(/<t[^>]*>([\s\S]*?)<\/t>/g)].map(x => x[1]).join(''));
console.log('微信 sharedStrings =', strings.length);
const sheetName = Object.keys(z).find(n => n.startsWith('xl/worksheets/sheet'));
const sheet = z[sheetName].toString('utf8');
const colIdx = (ref) => { let n = 0; for (const ch of ref) { if (ch >= 'A' && ch <= 'Z') n = n * 26 + (ch.charCodeAt(0) - 64); } return n - 1; };
const rows = [];
for (const m of sheet.matchAll(/<row[^>]*?r="(\d+)"[^>]*?>([\s\S]*?)<\/row>/g)) {
  const cells = {};
  for (const c of m[2].matchAll(/<c r="([A-Z]+\d+)"([^>]*)>([\s\S]*?)<\/c>/g)) {
    const col = colIdx(c[1]); const attrs = c[2]; const inner = c[3];
    const tm = /t="([^"]+)"/.exec(attrs); const t = tm ? tm[1] : 'n';
    const vm = /<v[^>]*>([\s\S]*?)<\/v>/.exec(inner);
    let v = vm ? vm[1] : '';
    if (t === 's') v = strings[parseInt(v, 10)] || '';
    else if (t === 'str') { const ism = /<t[^>]*>([\s\S]*?)<\/t>/.exec(inner); v = ism ? ism[1] : ''; }
    cells[col] = v;
  }
  rows.push({ r: parseInt(m[1],10), cells });
}
console.log('微信 行数 =', rows.length);
let hrow = null;
for (const row of rows) {
  const vals = Object.values(row.cells).map(v => String(v));
  if (vals.some(v => v.includes('交易时间')) && (vals.some(v => v.includes('金额')) || vals.some(v => v.includes('收')))) { hrow = row; break; }
}
console.log('微信 表头行 =', hrow ? hrow.r : 'NOT FOUND');
console.log('微信 表头 =', Object.keys(hrow.cells).sort((a,b)=>a-b).map(k => `${k}:${hrow.cells[k]}`).join(' | '));

// Excel 序列号 → 日期
function serialToDate(n) {
  const base = Date.UTC(1899, 11, 30);
  const ms = base + Math.round(n * 86400000);
  const d = new Date(ms);
  const pad = x => String(x).padStart(2, '0');
  return `${d.getUTCFullYear()}-${pad(d.getUTCMonth()+1)}-${pad(d.getUTCDate())} ${pad(d.getUTCHours())}:${pad(d.getUTCMinutes())}:${pad(d.getUTCSeconds())}`;
}
let wrows = 0, wneutral = 0, wexp = 0, winc = 0, wsum = 0, wbad = 0;
const H = hrow.cells;
const findCol = (kw) => { for (const k of Object.keys(H)) { if (String(H[k]).includes(kw)) return Number(k); } return -1; };
const CT = { time: findCol('交易时间'), dir: findCol('收/支'), amt: findCol('金额') };
console.log('微信 列映射 =', JSON.stringify(CT));
for (const row of rows) {
  if (row.r <= hrow.r) continue;
  const t = row.cells[CT.time];
  if (!t) continue;
  const dm = /^(\d{4})-(\d{2})-(\d{2})/.test(t) ? t : (/^\d+(\.\d+)?$/.test(t) ? serialToDate(parseFloat(t)) : null);
  if (!dm) { wbad++; continue; }
  const dir = String(row.cells[CT.dir] || '');
  const amt = parseFloat(String(row.cells[CT.amt] || '').replace(/[¥￥,元\s]/g, ''));
  if (!isFinite(amt) || amt <= 0) { wbad++; continue; }
  if (dir.includes('中性') || dir.includes('/')) { wneutral++; continue; }
  wrows++;
  if (dir.includes('支出')) { wexp++; wsum += Math.round(amt*100); } else if (dir.includes('收入')) { winc++; }
}
console.log(`微信 结果：入账 ${wrows} 笔（支出 ${wexp} / 收入 ${winc}），中性/无收支 ${wneutral} 行，问题行 ${wbad}，支出合计 ¥${(wsum/100).toFixed(2)}`);
console.log('微信 前 3 条时间样例 =', rows.filter(r => r.r > hrow.r).slice(0,3).map(r => r.cells[CT.time] + ' → ' + (/^\d+(\.\d+)?$/.test(r.cells[CT.time]) ? serialToDate(parseFloat(r.cells[CT.time])) : r.cells[CT.time])).join(' ; '));
