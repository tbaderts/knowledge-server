#!/usr/bin/env node
/**
 * docs-check: structural rules for the repository's human-facing documentation (KS-0005).
 * Dependency-free: Node.js built-ins only.
 *
 * Rules (each finding is printed as `ERROR <file> [<RULE>]: <message>`):
 * - MISSING          a required README does not exist
 * - SECTIONS         a required `##` section is missing (case-insensitive prefix match)
 * - COMPONENT-LINKS  the root README's Components section does not link every module of specs/config.json
 *                    (its name or its `cwd` folder)
 * - SVG-COUNT        a README embeds fewer repository-local SVGs than required
 * - SVG-RULES        an embedded SVG is malformed, scriptable, references outside itself, embeds
 *                    raster data or would be unreadable in a dark theme
 * - LINKS            a relative link or image target does not exist
 * - RETIRED          a retired term appears in a live file
 * - TOOLS            the README's MCP tools table differs from the @Tool(name = "…") values in the code
 * - PORT             a port a README states differs from the one its source file configures
 * - LICENSE          the licence file is missing or its text differs from the MIT text (KS-0006)
 *
 * A `root.sectionLinks` entry ({ "License": "LICENSE" }) also requires that README section to link
 * the file; otherwise it is a SECTIONS finding.
 *
 * Usage: node tools/docs-check/docs-check.mjs [--root <dir>] [--config <file>]
 * Exit codes: 0 clean, 1 findings, 2 usage or configuration error.
 */
import { existsSync, readFileSync, readdirSync, statSync } from 'node:fs';
import { dirname, join, posix, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const SKIP_DIRS = new Set(['node_modules', '.git', 'build', '.gradle', 'bin', 'dist', 'logs', '.kb-index', 'fixtures']);

/** All repository-relative file paths (posix separators), excluding generated, vendored and fixture folders. */
function walk(root) {
  const out = [];
  const visit = (rel) => {
    for (const entry of readdirSync(join(root, rel), { withFileTypes: true })) {
      const p = rel ? `${rel}/${entry.name}` : entry.name;
      if (entry.isDirectory()) {
        if (!SKIP_DIRS.has(entry.name)) visit(p);
      } else if (entry.isFile()) {
        out.push(p);
      }
    }
  };
  visit('');
  return out;
}

/** Glob to RegExp: `**​/` any number of directories, `**` anything, `*` anything but a slash. */
function globRe(glob) {
  let re = '';
  for (let i = 0; i < glob.length; i++) {
    const c = glob[i];
    if (c === '*' && glob[i + 1] === '*') {
      if (glob[i + 2] === '/') { re += '(?:.*/)?'; i += 2; } else { re += '.*'; i += 1; }
    } else if (c === '*') {
      re += '[^/]*';
    } else {
      re += c.replace(/[.+?^${}()|[\]\\]/g, '\\$&');
    }
  }
  return new RegExp(`^${re}$`);
}

const matchAny = (globs, p) => globs.some((g) => globRe(g).test(p));

/** Markdown with fenced code blocks and inline code blanked out (line numbers kept). */
function stripCode(md) {
  return md
    .replace(/^(```|~~~)[^\n]*\n[\s\S]*?^\1[^\n]*$/gm, (m) => m.replace(/[^\n]/g, ' '))
    .replace(/`[^`\n]*`/g, (m) => ' '.repeat(m.length));
}

/** Link and image targets in markdown: [{ target, image }]. */
function linksOf(md) {
  const text = stripCode(md);
  const out = [];
  for (const m of text.matchAll(/(!?)\[(?:[^\[\]]|\[[^\]]*\])*\]\(\s*<?([^)\s>]+)>?(?:\s+["'][^"']*["'])?\s*\)/g)) {
    out.push({ target: m[2], image: m[1] === '!' });
  }
  for (const m of text.matchAll(/<img\b[^>]*?\ssrc=["']([^"']+)["']/gi)) out.push({ target: m[1], image: true });
  for (const m of text.matchAll(/<a\b[^>]*?\shref=["']([^"']+)["']/gi)) out.push({ target: m[1], image: false });
  return out;
}

const isExternal = (t) => /^[a-z][a-z0-9+.-]*:/i.test(t) || t.startsWith('//');

/** Repository-relative posix path a relative link resolves to, or null for external or anchor-only links. */
function resolveLink(fromFile, target) {
  if (isExternal(target) || target.startsWith('#')) return null;
  let t = target.split('#')[0].split('?')[0];
  try { t = decodeURIComponent(t); } catch { /* keep as written */ }
  if (!t) return null;
  const base = t.startsWith('/') ? '' : posix.dirname(fromFile);
  return posix.normalize(posix.join(base, t.replace(/^\/+/, ''))).replace(/\/$/, '');
}

/** `##` headings, outside code. */
const headingsOf = (md) => [...stripCode(md).matchAll(/^##[ \t]+(.+?)[ \t]*#*[ \t]*$/gm)].map((m) => m[1].trim());

/** Text under the first heading (level 2 to 4) whose title starts with `name`, up to the next heading of the same or a higher level. */
function sectionText(md, name, levels = '2,4') {
  const lines = stripCode(md).split('\n');
  const head = new RegExp(`^(#{${levels}})\\s+(.*)$`);
  let start = -1;
  let level = 0;
  for (let i = 0; i < lines.length; i++) {
    const m = lines[i].match(head);
    if (m && m[2].trim().toLowerCase().startsWith(name.toLowerCase())) { start = i; level = m[1].length; break; }
  }
  if (start < 0) return null;
  const original = md.split('\n');
  const out = [];
  for (let i = start + 1; i < lines.length; i++) {
    const m = lines[i].match(/^(#{1,6})\s/);
    if (m && m[1].length <= level) break;
    out.push(original[i]);
  }
  return out.join('\n');
}

/** A config regex: a leading `(?m)`, `(?s)` or `(?i)` becomes a JavaScript flag. */
function configRe(pattern) {
  let flags = '';
  let p = pattern;
  for (let m; (m = p.match(/^\(\?([msi]+)\)/));) { flags += m[1]; p = p.slice(m[0].length); }
  return new RegExp(p, [...new Set(flags)].join(''));
}

// ---------------------------------------------------------------- licence

/** The MIT License as published by choosealicense.com and SPDX (the text GitHub detects); `<copyright>` is the holder line. */
const MIT_TEMPLATE = `MIT License

<copyright>

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.`;

/** Lines without line-ending or trailing-whitespace differences, and without leading or trailing blank lines. */
const normalisedLines = (text) => text.replace(/\r\n?/g, '\n').split('\n').map((l) => l.trimEnd()).join('\n').trim().split('\n');

/** A configuration problem: the CLI exits 2. */
export class ConfigError extends Error {}

/** The first differing line (1-based) between `text` and the MIT text for `copyright`, or 0 when equal. */
export function mitDifference(text, copyright) {
  const want = normalisedLines(MIT_TEMPLATE.replace('<copyright>', copyright));
  const got = normalisedLines(text);
  for (let i = 0; i < Math.max(want.length, got.length); i++) {
    if (want[i] !== got[i]) return i + 1;
  }
  return 0;
}

// ---------------------------------------------------------------- SVG

const SKIP_BEFORE_DRAWING = new Set(['defs', 'style', 'title', 'desc', 'metadata']);

/** Problems with one SVG file's text; empty when it passes every rule. */
export function svgProblems(text) {
  const problems = [];
  const body = text
    .replace(/<\?[\s\S]*?\?>/g, '')
    .replace(/<!--[\s\S]*?-->/g, '')
    .replace(/<!\[CDATA\[[\s\S]*?\]\]>/g, '')
    .replace(/<!DOCTYPE[^>]*>/gi, '');

  // Well-formedness: balanced tags, quoted attributes, a single root, no stray '<'.
  const tags = [];
  const tagRe = /<(\/?)([A-Za-z_][\w:.-]*)((?:\s+[^\s=/>]+\s*=\s*(?:"[^"]*"|'[^']*'))*)\s*(\/?)>/g;
  let last = 0;
  let wellFormed = true;
  const stack = [];
  let roots = 0;
  for (const m of body.matchAll(tagRe)) {
    const between = body.slice(last, m.index);
    if (between.includes('<') || (stack.length === 0 && between.trim())) wellFormed = false;
    last = m.index + m[0].length;
    const [, close, name, attrText, selfClose] = m;
    if (close) {
      if (attrText.trim() || selfClose || stack.pop() !== name) wellFormed = false;
      continue;
    }
    const attrs = {};
    for (const a of attrText.matchAll(/([^\s=/>]+)\s*=\s*(?:"([^"]*)"|'([^']*)')/g)) attrs[a[1]] = a[2] ?? a[3];
    tags.push({ name, attrs, depth: stack.length });
    if (stack.length === 0) roots++;
    if (!selfClose) stack.push(name);
  }
  if (body.slice(last).includes('<') || body.slice(last).trim()) wellFormed = false;
  if (stack.length || roots !== 1) wellFormed = false;
  if (!wellFormed) problems.push('not well-formed XML (unbalanced tags, unquoted attributes or stray "<")');
  if (!tags.length) return problems.length ? problems : ['not well-formed XML (no elements)'];

  const root = tags[0];
  if (root.name !== 'svg') problems.push(`root element is <${root.name}>, not <svg>`);
  if (!root.attrs.viewBox) problems.push('the <svg> root has no viewBox');

  for (const t of tags) {
    if (t.name === 'script') problems.push('contains <script>');
    if (t.name === 'foreignObject') problems.push('contains <foreignObject>');
    if (t.name === 'image') problems.push('contains <image> (raster or external content)');
    for (const key of ['href', 'xlink:href']) {
      if (key in t.attrs && !t.attrs[key].startsWith('#')) problems.push(`${key}="${t.attrs[key]}" points outside the file`);
    }
  }
  if (/\son[a-z]+\s*=/i.test(body)) problems.push('contains an event-handler attribute (on…=)');

  // Theme legibility: an opaque full-size background first, or explicit dark-mode styles.
  const darkStyles = /@media[^{]*prefers-color-scheme\s*:\s*dark/i.test(text);
  if (!darkStyles && root.name === 'svg') {
    const vb = (root.attrs.viewBox ?? '').trim().split(/[\s,]+/).map(Number);
    let skipDepth = -1;
    let first = null;
    for (const t of tags.slice(1)) {
      if (skipDepth >= 0 && t.depth > skipDepth) continue;
      skipDepth = -1;
      if (t.depth === 1 && SKIP_BEFORE_DRAWING.has(t.name)) { skipDepth = 1; continue; }
      first = t;
      break;
    }
    const a = first?.attrs ?? {};
    const fill = (a.fill ?? '').trim().toLowerCase();
    const full = (v, size) => v === '100%' || Number(v) >= size;
    const at0 = (v) => v === undefined || Number(v) === 0 || v === '0%';
    const opaque = fill && fill !== 'none' && fill !== 'transparent' && !/^rgba\(.*,\s*0(\.\d+)?\)$/.test(fill)
      && !/^#([0-9a-f]{4}|[0-9a-f]{8})$/.test(fill) && !(Number(a['fill-opacity'] ?? 1) < 1) && !(Number(a.opacity ?? 1) < 1);
    const ok = first?.name === 'rect' && opaque && at0(a.x) && at0(a.y)
      && vb.length === 4 && full(a.width, vb[2]) && full(a.height, vb[3]);
    if (!ok) {
      problems.push('no background: the first drawn element must be an opaque full-size <rect>, or the file needs @media (prefers-color-scheme: dark) styles');
    }
  }
  return [...new Set(problems)];
}

// ---------------------------------------------------------------- repository check

/** A module's folders for COMPONENT-LINKS (KS-0010): its name, and its `cwd` from specs/config.json
 *  when that is another folder inside the repository (docs-check → tools/docs-check). */
function moduleFolders(name, cwd) {
  const folders = [name];
  if (typeof cwd === 'string') {
    const dir = posix.normalize(cwd.replace(/\\/g, '/')).replace(/^\.\//, '').replace(/\/+$/, '');
    if (dir && dir !== '.' && dir !== '..' && !dir.startsWith('../') && !posix.isAbsolute(dir) && !/^[A-Za-z]:/.test(dir) && dir !== name) folders.push(dir);
  }
  return folders;
}

/** Run every rule over the repository at `root` with the given configuration. */
export function checkRepo(root, config) {
  const errors = [];
  const err = (file, rule, message) => errors.push({ file, rule, message });
  const files = walk(root);
  const fileSet = new Set(files);
  const exists = (rel) => rel === '' || fileSet.has(rel) || existsSync(join(root, rel));
  const read = (rel) => readFileSync(join(root, rel), 'utf8').replace(/\r\n/g, '\n');
  const checkedSvgs = new Set();

  const localSvgs = (file, md) => [...new Set(linksOf(md)
    .filter((l) => l.image)
    .map((l) => resolveLink(file, l.target))
    .filter((p) => p && p.toLowerCase().endsWith('.svg') && exists(p)))];

  const checkSvgs = (svgs) => {
    for (const svg of svgs) {
      if (checkedSvgs.has(svg)) continue;
      checkedSvgs.add(svg);
      for (const p of svgProblems(read(svg))) err(svg, 'SVG-RULES', p);
    }
  };

  const checkSections = (file, md, sections) => {
    const heads = headingsOf(md).map((h) => h.toLowerCase());
    for (const s of sections) {
      if (!heads.some((h) => h.startsWith(s.toLowerCase()))) err(file, 'SECTIONS', `missing section "## ${s}"`);
    }
  };

  const checkSvgCount = (file, md, min) => {
    const svgs = localSvgs(file, md);
    if (svgs.length < min) err(file, 'SVG-COUNT', `embeds ${svgs.length} repository-local SVG(s), needs at least ${min}`);
    checkSvgs(svgs);
  };

  // Root README.
  const rootCfg = config.root;
  if (rootCfg) {
    const file = rootCfg.file;
    if (!exists(file)) {
      err(file, 'MISSING', 'the root README does not exist');
    } else {
      const md = read(file);
      checkSections(file, md, rootCfg.sections ?? []);
      checkSvgCount(file, md, rootCfg.minSvg ?? 0);
      for (const [name, target] of Object.entries(rootCfg.sectionLinks ?? {})) {
        const section = sectionText(md, name, '2');
        if (section === null) {
          if (!(rootCfg.sections ?? []).some((s) => s.toLowerCase() === name.toLowerCase())) {
            err(file, 'SECTIONS', `missing section "## ${name}"`);
          }
          continue; // otherwise the sections check already reports it
        }
        if (!linksOf(section).some((l) => resolveLink(file, l.target) === target)) {
          err(file, 'SECTIONS', `the "## ${name}" section does not link ${target}`);
        }
      }
      const modules = exists('specs/config.json') ? JSON.parse(read('specs/config.json')).modules ?? {} : {};
      const section = sectionText(md, 'Components', '2') ?? '';
      const linked = linksOf(section).map((l) => resolveLink(file, l.target)).filter(Boolean);
      for (const [mod, settings] of Object.entries(modules).sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0))) {
        const folders = moduleFolders(mod, settings?.cwd);
        if (!linked.some((p) => folders.some((f) => p === f || p.startsWith(`${f}/`)))) {
          err(file, 'COMPONENT-LINKS', `the Components section does not link ${folders.map((f) => `${f}/`).join(' or ')}`);
        }
      }
    }
  }

  // Component READMEs.
  for (const mod of config.components?.modules ?? []) {
    const file = `${mod}/README.md`;
    if (!exists(file)) { err(file, 'MISSING', `${mod} has no README.md`); continue; }
    const md = read(file);
    checkSections(file, md, config.components.sections ?? []);
    checkSvgCount(file, md, config.components.minSvg ?? 0);
  }

  // Links.
  for (const file of files.filter((f) => matchAny(config.linkChecked ?? [], f))) {
    for (const { target } of linksOf(read(file))) {
      const p = resolveLink(file, target);
      if (p !== null && !exists(p)) err(file, 'LINKS', `broken link: ${target}`);
    }
  }

  // Retired terms (case-insensitive, not part of a longer identifier).
  const terms = (config.retiredTerms ?? []).map((t) => ({
    term: t,
    re: new RegExp(`(?<![\\w-])${t.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}(?![\\w-])`, 'i'),
  }));
  for (const file of files) {
    if (!matchAny(config.liveDocs ?? [], file) || matchAny(config.liveDocsExclude ?? [], file)) continue;
    read(file).split('\n').forEach((line, i) => {
      for (const { term, re } of terms) {
        if (re.test(line)) err(file, 'RETIRED', `line ${i + 1} mentions retired term "${term}"`);
      }
    });
  }

  // MCP tools: the README's table against the @Tool(name = "…") values in the code.
  const tools = config.tools;
  if (tools) {
    const file = tools.readme;
    const section = exists(file) ? sectionText(read(file), tools.section) : null;
    if (section === null) {
      err(file, 'TOOLS', `no "${tools.section}" heading listing the MCP tools`);
    } else {
      const documented = new Set();
      for (const line of section.split('\n')) {
        const m = line.match(/^\s*\|\s*`([A-Za-z_]\w*)/);
        if (m) documented.add(m[1]);
      }
      const coded = new Set();
      for (const src of files.filter((f) => matchAny([tools.sources], f))) {
        for (const m of read(src).matchAll(/@Tool\s*\(\s*name\s*=\s*"([^"]+)"/g)) coded.add(m[1]);
      }
      for (const t of [...coded].sort()) {
        if (!documented.has(t)) err(file, 'TOOLS', `the "${tools.section}" table does not list the tool ${t}`);
      }
      for (const t of [...documented].sort()) {
        if (!coded.has(t)) err(file, 'TOOLS', `the "${tools.section}" table lists ${t}, which no @Tool defines`);
      }
    }
  }

  // Ports: a README's stated port against the configured one.
  for (const p of config.ports ?? []) {
    if (!exists(p.readme)) { err(p.readme, 'PORT', `${p.readme} does not exist`); continue; }
    const stated = read(p.readme).match(configRe(p.pattern))?.[1];
    if (!stated) { err(p.readme, 'PORT', `no match for /${p.pattern}/ (the stated port)`); continue; }
    if (!exists(p.source)) { err(p.readme, 'PORT', `${p.source} (the configured port) does not exist`); continue; }
    const configured = read(p.source).match(configRe(p.sourcePattern))?.[1];
    if (!configured) err(p.readme, 'PORT', `${p.source} has no match for /${p.sourcePattern}/`);
    else if (configured !== stated) err(p.readme, 'PORT', `states port ${stated}, but ${p.source} configures ${configured}`);
  }

  // Licence file.
  const lic = config.license;
  if (lic) {
    if (lic.spdx !== 'MIT') throw new ConfigError(`license.spdx "${lic.spdx}" is not supported; only MIT is`);
    if (!lic.copyright) throw new ConfigError('license.copyright is missing');
    if (!exists(lic.file)) {
      err(lic.file, 'LICENSE', `${lic.file} does not exist`);
    } else {
      const line = mitDifference(read(lic.file), lic.copyright);
      if (line) err(lic.file, 'LICENSE', `${lic.file} differs from the MIT text at line ${line}`);
    }
  }

  errors.sort((a, b) => a.file.localeCompare(b.file) || a.rule.localeCompare(b.rule) || a.message.localeCompare(b.message));
  return { errors };
}

// ---------------------------------------------------------------- CLI

function main(argv) {
  const opts = { root: process.cwd(), config: join(dirname(fileURLToPath(import.meta.url)), 'docs-check.config.json') };
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] === '--root') opts.root = argv[++i];
    else if (argv[i] === '--config') opts.config = argv[++i];
    else { console.error(`docs-check: unknown argument ${argv[i]}`); return 2; }
  }
  const root = resolve(opts.root ?? '');
  if (!existsSync(root) || !statSync(root).isDirectory()) { console.error(`docs-check: no such directory ${root}`); return 2; }
  let config;
  try { config = JSON.parse(readFileSync(opts.config, 'utf8')); } catch (e) { console.error(`docs-check: cannot read config ${opts.config}: ${e.message}`); return 2; }
  let errors;
  try {
    ({ errors } = checkRepo(root, config));
  } catch (e) {
    if (e instanceof ConfigError) { console.error(`docs-check: ${e.message}`); return 2; }
    throw e;
  }
  for (const e of errors) console.log(`ERROR ${e.file} [${e.rule}]: ${e.message}`);
  console.log(`docs-check: ${errors.length} error(s)`);
  return errors.length ? 1 : 0;
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  process.exitCode = main(process.argv.slice(2));
}
