import type { ReactNode } from 'react';
import { AlertTriangle, Bot, CircleHelp, ShieldCheck } from 'lucide-react';
import { statusBadge, trustBadge, type TrustBadge } from '../okf/status';

/** The tone tokens a badge can use: colour carries meaning. */
export type Tone = 'success' | 'warning' | 'danger' | 'info' | 'neutral' | 'violet' | 'accent';

const TONE: Record<Tone, string> = {
  success: 'bg-success-bg text-success',
  warning: 'bg-warning-bg text-warning',
  danger: 'bg-danger-bg text-danger',
  info: 'bg-info-bg text-info',
  neutral: 'bg-neutral-bg text-neutral',
  violet: 'bg-violet-bg text-violet',
  accent: 'bg-accent-bg text-accent',
};

/** A badge: a small tinted label, sentence case, no letter spacing. */
export function ToneBadge({ tone, title, className = '', children }: { tone: Tone; title?: string; className?: string; children: ReactNode }) {
  return (
    <span title={title} className={`inline-flex items-center gap-0.5 whitespace-nowrap rounded-sm px-1.5 py-px text-2xs font-medium ${TONE[tone]} ${className}`}>
      {children}
    </span>
  );
}

const STATUS_TONE: Record<string, Tone> = { stable: 'success', draft: 'warning', deprecated: 'neutral' };
const TRUST_TONE: Record<TrustBadge['tone'], Tone> = { good: 'success', neutral: 'info', warning: 'warning' };

export function StatusPill({ status }: { status?: string | null }) {
  const badge = statusBadge(status);
  if (badge === 'unknown') return null;
  return (
    <ToneBadge tone={STATUS_TONE[badge]} title={`Status: ${status}`} className={badge === 'deprecated' ? 'line-through' : ''}>
      {badge}
    </ToneBadge>
  );
}

export function TrustPill({ tier }: { tier?: string | null }) {
  return <TrustBadgePill badge={trustBadge(tier)} />;
}

export function TrustBadgePill({ badge }: { badge: TrustBadge | null }) {
  if (!badge) return null;
  return (
    <ToneBadge tone={TRUST_TONE[badge.tone]} title="Trust tier (OKF verified)">
      {badge.label}
    </ToneBadge>
  );
}

/**
 * Compact markers for dense lists (the navigation tree): a status dot and a trust icon instead of
 * text pills. Each is labelled (role="img" + aria-label) and has a tooltip, so nothing is lost.
 * `decorative` hides it from assistive tech where a text label sits next to it (the filter chips).
 */
const DOT: Record<Exclude<ReturnType<typeof statusBadge>, 'unknown'>, string> = {
  stable: 'h-2 w-2 rounded-full bg-success',
  draft: 'h-2 w-2 rounded-full border-2 border-warning',
  deprecated: 'h-0.5 w-2.5 rounded-full bg-neutral',
};

export function StatusDot({ status, decorative = false }: { status?: string | null; decorative?: boolean }) {
  const badge = statusBadge(status);
  if (badge === 'unknown') return null;
  const label = `Status: ${badge}`;
  return (
    <span
      {...(decorative ? { 'aria-hidden': true } : { role: 'img', 'aria-label': label, title: label })}
      className="inline-flex h-3.5 w-3.5 shrink-0 items-center justify-center"
    >
      <span className={`block ${DOT[badge]}`} />
    </span>
  );
}

const TRUST_ICON: Record<string, { Icon: typeof ShieldCheck; className: string }> = {
  'human-reviewed': { Icon: ShieldCheck, className: 'text-success' },
  'machine-confirmed': { Icon: Bot, className: 'text-info' },
  unverified: { Icon: CircleHelp, className: 'text-warning' },
};

export function TrustMark({ tier, decorative = false }: { tier?: string | null; decorative?: boolean }) {
  const mark = tier ? TRUST_ICON[tier] : undefined;
  if (!mark) return null;
  const label = `Trust: ${tier}`;
  return (
    <span
      {...(decorative ? { 'aria-hidden': true } : { role: 'img', 'aria-label': label, title: label })}
      className="inline-flex h-3.5 w-3.5 shrink-0 items-center justify-center"
    >
      <mark.Icon className={`h-3.5 w-3.5 ${mark.className}`} strokeWidth={2.25} />
    </span>
  );
}

export function TypePill({ type }: { type?: string | null }) {
  if (!type) return null;
  return <ToneBadge tone="violet">{type}</ToneBadge>;
}

export function StalePill({ staleAfter }: { staleAfter?: string }) {
  return (
    <ToneBadge tone="danger" title={staleAfter ? `Stale since ${staleAfter}` : 'Stale'}>
      <AlertTriangle className="h-3 w-3" /> Stale
    </ToneBadge>
  );
}
