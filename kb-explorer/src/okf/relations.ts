// Typed relations of a document (front matter `relations`), prepared for display.
import type { OutgoingRelation } from '../types/index.ts';

export interface RelationGroup {
  relation: string;
  entries: OutgoingRelation[];
}

/** One group per relation name, in order of first appearance; entries keep their declared order. */
export function groupByRelation(outgoing: OutgoingRelation[]): RelationGroup[] {
  const groups = new Map<string, OutgoingRelation[]>();
  for (const entry of outgoing) {
    const entries = groups.get(entry.relation);
    if (entries) entries.push(entry);
    else groups.set(entry.relation, [entry]);
  }
  return [...groups].map(([relation, entries]) => ({ relation, entries }));
}

/** What to call a related document: its title, else its file name, else the text that matched nothing. */
export function relationLabel(doc: { path: string | null; title: string | null; text?: string }): string {
  return doc.title || doc.path?.split('/').pop() || doc.text || '';
}
