#!/usr/bin/env node
// 生成记账 App 图标：圆角渐变底 + 三条白色账目线。纯 JS，无依赖。
const fs = require('fs');
const zlib = require('zlib');

const SIZE = 192;      // 输出尺寸
const SS = 4;          // 超采样倍数
const W = SIZE * SS;

function crc32(buf) {
  let c, table = crc32.table;
  if (!table) {
    table = crc32.table = new Int32Array(256);
    for (let n = 0; n < 256; n++) {
      c = n;
      for (let k = 0; k < 8; k++) c = (c & 1) ? (0xEDB88320 ^ (c >>> 1)) : (c >>> 1);
      table[n] = c;
    }
  }
  let crc = -1;
  for (let i = 0; i < buf.length; i++) crc = (crc >>> 8) ^ table[(crc ^ buf[i]) & 0xFF];
  return (crc ^ -1) >>> 0;
}

function chunk(type, data) {
  const len = Buffer.alloc(4); len.writeUInt32BE(data.length, 0);
  const body = Buffer.concat([Buffer.from(type, 'ascii'), data]);
  const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(body), 0);
  return Buffer.concat([len, body, crc]);
}

function encodePNG(w, h, rgba) {
  const raw = Buffer.alloc((w * 4 + 1) * h);
  for (let y = 0; y < h; y++) {
    raw[y * (w * 4 + 1)] = 0; // filter none
    rgba.copy(raw, y * (w * 4 + 1) + 1, y * w * 4, (y + 1) * w * 4);
  }
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8; ihdr[9] = 6; ihdr[10] = 0; ihdr[11] = 0; ihdr[12] = 0;
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A]),
    chunk('IHDR', ihdr),
    chunk('IDAT', zlib.deflateSync(raw, { level: 9 })),
    chunk('IEND', Buffer.alloc(0)),
  ]);
}

function clamp01(v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

// 圆角矩形 SDF（像素坐标）
function sdRoundRect(px, py, cx, cy, hw, hh, r) {
  const qx = Math.abs(px - cx) - (hw - r);
  const qy = Math.abs(py - cy) - (hh - r);
  const ax = Math.max(qx, 0), ay = Math.max(qy, 0);
  return Math.sqrt(ax * ax + ay * ay) + Math.min(Math.max(qx, qy), 0) - r;
}

function lerp(a, b, t) { return a + (b - a) * t; }

const buffer = Buffer.alloc(W * W * 4);
const c0 = [0x2F, 0x6B, 0xFF];
const c1 = [0x1B, 0x45, 0xD6];

const cx = W / 2, cy = W / 2;
const hw = W / 2 - 0.5, hh = W / 2 - 0.5, r = W * 0.235;

// 三条白色圆角横线（账本纹）
const bars = [
  { y: W * 0.385, x0: W * 0.28, x1: W * 0.72 },
  { y: W * 0.505, x0: W * 0.28, x1: W * 0.63 },
  { y: W * 0.625, x0: W * 0.28, x1: W * 0.54 },
];
const barH = W * 0.068;

for (let y = 0; y < W; y++) {
  for (let x = 0; x < W; x++) {
    const px = x + 0.5, py = y + 0.5;
    // 底：圆角矩形 + 竖向渐变
    const d = sdRoundRect(px, py, cx, cy, hw, hh, r);
    let a = clamp01(0.5 - d); // 1px 边缘过渡
    if (a <= 0) { buffer[(y * W + x) * 4 + 3] = 0; continue; }
    const t = py / W;
    let R = lerp(c0[0], c1[0], t), G = lerp(c0[1], c1[1], t), B = lerp(c0[2], c1[2], t);

    // 白色横线
    for (const b of bars) {
      const bd = sdRoundRect(px, py, (b.x0 + b.x1) / 2, b.y, (b.x1 - b.x0) / 2, barH / 2, barH / 2);
      const m = clamp01(0.5 - bd);
      if (m > 0) { R = lerp(R, 255, m); G = lerp(G, 255, m); B = lerp(B, 255, m); }
    }
    // 右上角小白点（钱币）
    const dcx = px - W * 0.735, dcy = py - W * 0.30;
    const dd = Math.sqrt(dcx * dcx + dcy * dcy) - W * 0.052;
    const m2 = clamp01(0.5 - dd);
    if (m2 > 0) { R = lerp(R, 255, m2); G = lerp(G, 255, m2); B = lerp(B, 255, m2); }

    const i = (y * W + x) * 4;
    buffer[i] = Math.round(R); buffer[i + 1] = Math.round(G); buffer[i + 2] = Math.round(B);
    buffer[i + 3] = Math.round(a * 255);
  }
}

// 降采样
const out = Buffer.alloc(SIZE * SIZE * 4);
for (let y = 0; y < SIZE; y++) {
  for (let x = 0; x < SIZE; x++) {
    let r0 = 0, g0 = 0, b0 = 0, a0 = 0;
    for (let dy = 0; dy < SS; dy++) {
      for (let dx = 0; dx < SS; dx++) {
        const i = ((y * SS + dy) * W + (x * SS + dx)) * 4;
        const al = buffer[i + 3] / 255;
        r0 += buffer[i] * al; g0 += buffer[i + 1] * al; b0 += buffer[i + 2] * al; a0 += al;
      }
    }
    const n = SS * SS;
    const i2 = (y * SIZE + x) * 4;
    const a = a0 / n;
    out[i2] = a > 0 ? Math.round(r0 / a0) : 0;
    out[i2 + 1] = a > 0 ? Math.round(g0 / a0) : 0;
    out[i2 + 2] = a > 0 ? Math.round(b0 / a0) : 0;
    out[i2 + 3] = Math.round(a * 255);
  }
}

const target = process.argv[2] || 'ic_launcher.png';
fs.writeFileSync(target, encodePNG(SIZE, SIZE, out));
console.log('icon written:', target, fs.statSync(target).size, 'bytes');
