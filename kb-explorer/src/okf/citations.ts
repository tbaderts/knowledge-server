// Citations in chat answers: the model names documents by path (`<repository>/<path>.md#anchor`).
// Only paths of documents the server lists become links; a model can also invent a path.

import { decode } from './links.ts';

export interface Citation {
  path: string;
  anchor?: string;
}

/** The parts of a hast node (the HTML tree of react-markdown) that the plugin uses. */
export interface HastNode {
  type: string;
  tagName?: string;
  value?: string;
  properties?: Record<string, unknown>;
  children?: HastNode[];
}

const escape = (path: string) => path.replace(/[\\^$.*+?()[\]{}|/]/g, '\\$&');

/** Matches the known paths, longest first, with an optional #anchor; null without documents. */
export function citationPattern(paths: string[]): RegExp | null {
  if (paths.length === 0) return null;
  const known = [...paths].sort((a, b) => b.length - a.length).map(escape).join('|');
  // Only a whole path: not the end or the start of a longer one
  return new RegExp(`(?<![\\p{L}\\p{N}_./-])(${known})(#[\\p{L}\\p{N}_-]+)?(?!\\.?[\\p{L}\\p{N}_/-])`, 'gu');
}

/** The document an answer's link names, or null when it is not a known document. */
export function citationForHref(href: string, known: ReadonlySet<string>): Citation | null {
  const [target, anchor] = href.split('#', 2);
  const path = decode(target);
  if (!known.has(path)) return null;
  return anchor ? { path, anchor: decode(anchor) } : { path };
}

/** Splits a text at its citations; each becomes a link with the href a Markdown link would have. */
function linkCitations(text: string, pattern: RegExp): HastNode[] {
  const nodes: HastNode[] = [];
  let end = 0;
  for (const match of text.matchAll(pattern)) {
    if (match.index > end) nodes.push({ type: 'text', value: text.slice(end, match.index) });
    const [, path, anchor = ''] = match;
    const href = encodeURI(path).replaceAll('#', '%23') + encodeURI(anchor);
    nodes.push({ type: 'element', tagName: 'a', properties: { href }, children: [{ type: 'text', value: match[0] }] });
    end = match.index + match[0].length;
  }
  if (end < text.length) nodes.push({ type: 'text', value: text.slice(end) });
  return nodes;
}

/** rehype plugin: wraps known paths in text and inline code in links; skips links and fenced code. */
export function rehypeCitations(pattern: RegExp | null): () => (tree: HastNode) => void {
  const visit = (node: HastNode) => {
    if (!pattern || !node.children || node.tagName === 'a' || node.tagName === 'pre') return;
    node.children = node.children.flatMap((child) => {
      if (child.type === 'text' && /\.(md|markdown)/i.test(child.value ?? '')) return linkCitations(child.value!, pattern);
      visit(child);
      return [child];
    });
  };
  return () => visit;
}
