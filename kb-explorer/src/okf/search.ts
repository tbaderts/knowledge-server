// Search helpers: OKF facets for result rows and the query parameters sent to /api/kb/search.
import type { DocMeta } from '../types/index.ts';
import { displayTitle, repositoryOf, trustOf } from './sidebar.ts';

export interface SearchFilters {
  type?: string;
  tag?: string;
  repository?: string;
}

export interface Facets {
  title?: string;
  type?: string;
  status?: string;
  trustTier?: string;
  repository: string;
}

/**
 * Adds the document's title, type, status, trust tier and repository to each hit; for paths not in
 * the document list only a title (the file name without `.md`) and the repository.
 */
export function decorateHits<T extends { path: string; repository?: string }>(hits: T[], docs: DocMeta[]): (T & Facets)[] {
  const byPath = new Map(docs.map((d) => [d.path, d]));
  return hits.map((hit) => {
    const doc = byPath.get(hit.path);
    const repository = hit.repository || repositoryOf(hit.path);
    if (!doc) {
      const title = (hit.path.split('/').pop() ?? hit.path).replace(/\.md$/, '');
      return { ...hit, title, type: undefined, status: undefined, trustTier: undefined, repository };
    }
    return {
      ...hit,
      title: displayTitle(doc),
      type: doc.okf?.type ?? undefined,
      status: doc.status ?? undefined,
      trustTier: trustOf(doc),
      repository,
    };
  });
}

/** What a result list holds: each hit is a section, and a document can have several. */
export function resultCount(hits: { path: string }[]): string {
  const documents = new Set(hits.map((hit) => hit.path)).size;
  return `${hits.length} ${hits.length === 1 ? 'section' : 'sections'} in ${documents} ${documents === 1 ? 'document' : 'documents'}`;
}

export function searchParams(query: string, topK: number, filters: SearchFilters = {}): URLSearchParams {
  const params = new URLSearchParams({ query, topK: topK.toString() });
  if (filters.type?.trim()) params.set('filterType', filters.type.trim());
  if (filters.tag?.trim()) params.set('filterTag', filters.tag.trim());
  if (filters.repository?.trim()) params.set('repository', filters.repository.trim());
  return params;
}
