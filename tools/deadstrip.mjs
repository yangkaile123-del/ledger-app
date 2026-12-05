import fs from 'node:fs';
const f = 'app/src/main/java/com/dsh/ledger/ui/Ui.java';
let lines = fs.readFileSync(f, 'utf8').split('\n');
const sigs = [
  'public static void ripple(View v, float radiusDp, int bgColor) {',
  'public static void hairlineShadow(View v) {',
  'public static LinearLayout.LayoutParams lpAt(',
  'public static void crossFade(final TextView t, Runnable apply) {',
  'public static View vline(Context c, float hDp) {',
  'public static LinearLayout channelTag(Context c, String key) {',
  'public static Drawable softBottomEdge(Context c) {',
  'public static Paint blurredPaint(int color, float radiusPx) {',
  'public static void fillRoundRect('
];
const removed = [];
for (const sig of sigs) {
  const start = lines.findIndex(l => l.includes(sig));
  if (start < 0) { removed.push([sig, 'NOT FOUND']); continue; }
  let end = -1;
  for (let i = start; i < lines.length; i++) { if (lines[i] === '    }') { end = i; break; } }
  if (end < 0) { removed.push([sig, 'NO END']); continue; }
  let top = start;
  while (top > 0 && lines[top - 1].trim().startsWith('*')) top--;
  if (top > 0 && lines[top - 1].trim().startsWith('/**')) top--;
  let bottom = end + 1;
  while (bottom < lines.length && lines[bottom].trim() === '') bottom++;
  removed.push([sig.slice(0, 44), `行 ${top + 1}-${end + 1}（${end - top + 1} 行）`]);
  lines.splice(top, bottom - top);
}
lines = lines.filter(l => !l.includes('public static final int QUATERNARY'));
fs.writeFileSync(f, lines.join('\n'));
console.log(removed.map(r => r.join(' → ')).join('\n'));
console.log('剩余行数', lines.length);
