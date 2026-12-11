// Test fixtures shaped like GET /api/kb/documents for one repository, "sample".
import type { DocMeta, OkfMetadata } from '../types/index.ts';

const B = 'sample';

function okf(partial: Partial<OkfMetadata>): OkfMetadata {
  return { tags: [], stale: false, sources: [], trustTier: 'unverified', status: 'draft', ...partial };
}

export function doc(path: string, meta?: Partial<OkfMetadata> | null, extra: Partial<DocMeta> = {}): DocMeta {
  const name = path.split('/').pop()!;
  const reserved = name === 'index.md' || name === 'log.md';
  return {
    path: `${B}/${path}`, name, size: 1000, lastModifiedIso: '2026-10-27T00:00:00Z',
    concept: !reserved, status: meta?.status ?? 'draft', okf: meta === null ? null : okf(meta ?? {}), repository: B, ...extra,
  };
}

export const DOCS: DocMeta[] = [
  doc('index.md', {}),
  doc('log.md', {}),
  doc('okf-conventions.md', { type: 'Reference', title: 'Knowledge Base Conventions (OKF)', status: 'stable' }),
  doc('capabilities/index.md', {}),
  doc('capabilities/loan-checkout.md', { type: 'Capability', title: 'Loan Checkout', maturity: 'implemented' }),
  doc('capabilities/self-service-kiosks.md', { type: 'Capability', title: 'Self-service Kiosks', maturity: 'planned' }),
  doc('capabilities/book-returns.md', { type: 'Capability', title: 'Book Returns', maturity: 'partial' }),
  doc('functional-requirements/index.md', {}),
  doc('functional-requirements/FR-010-deduplicate.md', { type: 'Requirement', title: 'Dedupe', id: 'FR-010' }),
  doc('functional-requirements/FR-002-validate.md', { type: 'Requirement', title: 'Validate', id: 'FR-002', trustTier: 'human-reviewed' }),
  doc('non-functional-requirements/NFR-001-idempotency.md', { type: 'Requirement', title: 'Idempotency', id: 'NFR-001' }),
  doc('concepts/index.md', {}),
  doc('concepts/loan-lifecycle.md', { type: 'Specification', title: 'Loan Lifecycle', status: 'stable' }),
  doc('concepts/legacy-notes.md', null, { status: 'Active' }),
  doc('concepts/sub/deep.md', { type: 'Diagram', title: 'Deep Diagram' }),
];
