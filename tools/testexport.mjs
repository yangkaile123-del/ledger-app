// 往返自测：按 BillExporter 的写法生成 CSV，再按 LegacyBillImporter 的规则解析回来，
// 比对「去重指纹」是否一致。纯 node，不碰 APK，不碰数据库。
// 重点验证三件容易错的事：秒被抹成 0、金额不带千分位、含逗号/引号的备注。

const TZ_OFFSET = 8 * 3600 * 1000; // Asia/Shanghai，无夏令时

function pad(n, w = 2) { return String(n).padStart(w, '0'); }
function parts(ms) {
  const d = new Date(ms + TZ_OFFSET);
  return { y: d.getUTCFullYear(), M: d.getUTCMonth() + 1, D: d.getUTCDate(), h: d.getUTCHours(), m: d.getUTCMinutes() };
}
function ymd(ms) { const p = parts(ms); return `${p.y}-${pad(p.M)}-${pad(p.D)}`; }
function hm(ms) { const p = parts(ms); return `${pad(p.h)}:${pad(p.m)}`; }
function amount(cents) { const c = Math.abs(cents); return `${Math.trunc(c / 100)}.${pad(c % 100)}`; }

function cell(s) {
  if (s == null) return '';
  if (!/[,",\n\r\t]/.test(s)) return s;
  return '"' + s.replace(/"/g, '""').replace(/[\n\r\t]/g, ' ') + '"';
}

function buildCsv(rows) {
  const out = ['日期,时间,收支,金额,分类,渠道,备注'];
  for (const r of rows) {
    out.push([ymd(r.occurredAt), hm(r.occurredAt), r.type === 'expense' ? '支出' : '收入',
      amount(r.amountCents), r.catLabel, r.channelLabel, cell(r.note || '')].join(','));
  }
  return out.join('\r\n') + '\r\n';
}

// ---- 解析侧：与 AlipayBillImporter.split 同一套 RFC4180 分词 ----
function split(line) {
  const out = []; let cur = ''; let q = false;
  for (let i = 0; i < line.length; i++) {
    const ch = line[i];
    if (q) {
      if (ch === '"') { if (line[i + 1] === '"') { cur += '"'; i++; } else q = false; }
      else cur += ch;
    } else if (ch === '"') q = true;
    else if (ch === ',' || ch === '\t') { out.push(cur); cur = ''; }
    else cur += ch;
  }
  out.push(cur);
  return out;
}
function cleanAmount(s) {
  return String(s || '').replace(/¥|￥|元|,| |\u00A0|\t|\uFF0D/g, '-').replace(/--/g, '-');
}
function parseCents(s) {
  const x = cleanAmount(s).trim();
  if (!/^\d+(\.\d*)?$/.test(x)) return -1;
  const [i, f = ''] = x.split('.');
  return parseInt(i || '0', 10) * 100 + parseInt((f + '00').slice(0, 2), 10);
}
function parseDirection(s) {
  const x = String(s || '').trim();
  if (x.includes('不计')) return null;
  if (x.includes('收')) return 'income';
  if (x.includes('支')) return 'expense';
  return 'expense';
}
function at(y, M, D, h, m) { return Date.UTC(y, M - 1, D, h, m, 0) - TZ_OFFSET; }
function parseLine(line) {
  const c = split(line).map((x) => x.trim());
  if (c.length < 4) throw new Error('列不足');
  const [dateS, timeS, typeS, amountS] = c;
  const neg = amountS.startsWith('-');
  const cents = parseCents(amountS.replace('+', ''));
  const type = neg ? 'expense' : parseDirection(typeS);
  const [y, M, D] = dateS.split('-').map(Number);
  const [h, m] = timeS.split(':').map(Number);
  return { occurredAt: at(y, M, D, h, m), amountCents: cents, type, catLabel: c[4], channelLabel: c[5], note: c.slice(6).join(',') };
}

// 与 Dedup.key 一致：分钟桶 + 金额 + 类型 + 分类 key + 备注
function key(t, catKey) {
  return [Math.trunc(t.occurredAt / 60000), t.amountCents, t.type, catKey, (t.note || '').trim()].join('|');
}

const base = at(2026, 12, 5, 11, 5); // 11:05:00
const rows = [
  { occurredAt: base + 49000, amountCents: 449, type: 'expense', catKey: 'daily', catLabel: '日用百货', channelLabel: '支付宝', note: '味畅力椰子水450ML' },
  { occurredAt: base + 5 * 60000 + 73000, amountCents: 7900, type: 'expense', catKey: 'shopping', catLabel: '购物', channelLabel: '微信支付', note: '' },
  { occurredAt: at(2026, 12, 4, 21, 30) + 12000, amountCents: 28118, type: 'income', catKey: 'redpacket', catLabel: '红包', channelLabel: '微信支付', note: '元旦红包' },
  { occurredAt: at(2026, 12, 3, 8, 7), amountCents: 3350, type: 'expense', catKey: 'food', catLabel: '餐饮', channelLabel: '微信支付', note: 'luckin coffee, 大杯' },
  { occurredAt: at(2026, 12, 2, 19, 0), amountCents: 5, type: 'expense', catKey: 'daily', catLabel: '日用', channelLabel: '支付宝', note: '他说"贵"' },
  { occurredAt: at(2026, 12, 1, 12, 0), amountCents: 123456, type: 'expense', catKey: 'other', catLabel: '其他', channelLabel: '支付宝', note: '四位数金额' },
];

const csv = buildCsv(rows);
const lines = csv.split('\r\n').filter((x) => x.length > 0);
const parsed = [];
for (let i = 0; i < lines.length; i++) {
  if (i === 0) continue; // 表头
  parsed.push(parseLine(lines[i]));
}

let ok = true;
const detail = [];
for (let i = 0; i < rows.length; i++) {
  const a = key(rows[i], rows[i].catKey);
  const b = key(parsed[i], rows[i].catKey);
  const same = a === b;
  if (!same) ok = false;
  detail.push({ row: i + 1, srcKey: a, fileKey: b, same, amount: amount(rows[i].amountCents), note: rows[i].note });
}

console.log(csv);
console.log('---');
for (const d of detail) console.log(`${d.same ? 'OK  ' : 'DIFF'} #${d.row} ¥${d.amount} note=${JSON.stringify(d.note)}`);
console.log('---');
console.log(ok ? '往返指纹全部一致' : '存在不一致');
// 时间落位核对：秒必须被表头格式吃掉，分钟与小时必须原样
const t0 = parsed[0];
console.log('抽样时间：源', new Date(rows[0].occurredAt + TZ_OFFSET).toISOString().slice(11, 19),
  '→ 文件', hm(rows[0].occurredAt), '→ 解析', new Date(t0.occurredAt + TZ_OFFSET).toISOString().slice(11, 19));
process.exit(ok ? 0 : 1);
