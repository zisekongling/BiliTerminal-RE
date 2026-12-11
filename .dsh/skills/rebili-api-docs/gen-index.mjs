// 生成 bilibili-API 快照的端点索引 INDEX.md。
// 用法：在仓库根执行 `node .dsh/skills/rebili-api-docs/gen-index.mjs`
// 只读 bilibili-API/docs/**/*.md，写技能目录下的 INDEX.md（UTF-8 无 BOM、LF）。
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const skillDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(skillDir, '../../..');
const docsRoot = path.join(repoRoot, 'bilibili-API', 'docs');
const outFile = path.join(skillDir, 'INDEX.md');

if (!fs.existsSync(docsRoot)) {
  console.error(`找不到文档目录：${docsRoot}`);
  process.exit(1);
}

function walk(dir) {
  const out = [];
  for (const ent of fs.readdirSync(dir, { withFileTypes: true })) {
    const p = path.join(dir, ent.name);
    if (ent.isDirectory()) out.push(...walk(p));
    else if (ent.name.endsWith('.md')) out.push(p);
  }
  return out;
}

const urlRe = /https?:\/\/[A-Za-z0-9.-]*(?:bilibili|hdslb)\.(?:com|net)\/[^\s`)>|"'，。；、）\]]*/g;
const methodRe = /(?:请求方式|请求方法)[:：]\s*\**\s*(GET|POST|PUT|DELETE)/gi;
const authRe = /(?:认证方式|鉴权方式)[:：]\s*([^\n]+)/;
const titleRe = /^#\s+(.+)$/m;
// 这些主机在文档里出现的是图片 CDN 与网页地址，不是接口，索引里剔掉
const pageHostRe = /(^|\.)(hdslb\.com|www\.bilibili\.com|member\.bilibili\.com|big\.bilibili\.com|b23\.tv|t\.bilibili\.com)$/;

function clean(s) {
  return s
    .replace(/<[^>]+>/g, '')
    .replace(/[*`~]/g, '')
    .replace(/\s+/g, ' ')
    .trim();
}

function analyze(file) {
  const text = fs.readFileSync(file, 'utf8');
  const titleMatch = text.match(titleRe);
  const endpoints = [];
  for (const m of text.match(urlRe) ?? []) {
    const url = m.split('?')[0].replace(/[.,;:)]+$/, '').replace(/~+$/, '');
    let parsed;
    try {
      parsed = new URL(url);
    } catch {
      continue;
    }
    if (pageHostRe.test(parsed.hostname)) continue;
    if (!parsed.pathname || parsed.pathname === '/') continue;
    const short = parsed.hostname + parsed.pathname;
    if (!endpoints.includes(short)) endpoints.push(short);
  }
  const methods = [...new Set([...text.matchAll(methodRe)].map((m) => m[1].toUpperCase()))];
  const authMatch = text.match(authRe);
  let auth = authMatch ? clean(authMatch[1]).split(/[，。；;]/)[0] : '';
  if (auth.length > 22) auth = auth.split(/[（(]/)[0];
  auth = auth.slice(0, 22);
  return {
    title: titleMatch ? clean(titleMatch[1]) : path.basename(file, '.md'),
    endpoints,
    methods,
    auth,
  };
}

const files = walk(docsRoot);
const byDir = new Map();
for (const file of files) {
  const rel = path.relative(docsRoot, file).split(path.sep).join('/');
  const dir = rel.includes('/') ? rel.slice(0, rel.indexOf('/')) : '(根目录)';
  if (!byDir.has(dir)) byDir.set(dir, []);
  byDir.get(dir).push({ rel, ...analyze(file) });
}

const dirNames = [...byDir.keys()].sort((a, b) => a.localeCompare(b));
const totalEndpoints = files.reduce((n, f) => n + analyze(f).endpoints.length, 0);
const today = new Date();
const stamp = `${String(today.getFullYear()).slice(2)}.${String(today.getMonth() + 1).padStart(2, '0')}.${String(today.getDate()).padStart(2, '0')}`;

const lines = [];
lines.push('# bilibili-API 快照端点索引');
lines.push('');
lines.push(`> 由 \`.dsh/skills/rebili-api-docs/gen-index.mjs\` 生成（${stamp}），**不要手改**；文档变了就重跑一次。`);
lines.push(`> 文档源：仓库内 \`bilibili-API/docs/\` —— ${files.length} 份 Markdown / ${totalEndpoints} 个端点，按目录分节，每节一张表。`);
lines.push('> 「端点」列最多列 3 条（去掉 query 与协议头），`+N` 表示该文档里还有 N 条没列出来；路径带 `wbi/` 的都要签名，见 `docs/misc/wbi.md`。');
lines.push('');

for (const dir of dirNames) {
  const rows = byDir.get(dir).sort((a, b) => a.rel.localeCompare(b.rel));
  lines.push(`## ${dir}/（${rows.length} 份）`);
  lines.push('');
  lines.push('| 文件 | 标题 | 请求方式 | 认证 | 端点 |');
  lines.push('| --- | --- | --- | --- | --- |');
  for (const r of rows) {
    const name = r.rel.includes('/') ? r.rel.slice(r.rel.indexOf('/') + 1) : r.rel;
    const eps = r.endpoints.slice(0, 3).map((e) => '`' + e + '`').join('<br>');
    const more = r.endpoints.length > 3 ? ` +${r.endpoints.length - 3}` : '';
    const cell = (s) => (s ? s.replace(/\|/g, '\\|').replace(/\s+$/u, '') : '—');
    lines.push(`| [${name}](../../../bilibili-API/docs/${r.rel}) | ${cell(r.title)} | ${cell(r.methods.join('/'))} | ${cell(r.auth)} | ${eps || '—'}${more} |`);
  }
  lines.push('');
}

fs.writeFileSync(outFile, lines.join('\n'), 'utf8');
console.log(`已生成 ${outFile}`);
console.log(`目录 ${dirNames.length} 个 / 文档 ${files.length} 份 / 端点 ${totalEndpoints} 条`);
