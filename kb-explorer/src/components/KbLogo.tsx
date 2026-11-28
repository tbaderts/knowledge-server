/**
 * The explorer's mark: three stacked pages with an accent bookmark. Outlines use `currentColor`; the
 * bookmark uses the accent token. No text, so it needs no font sizes.
 */
interface KbLogoProps {
  size?: number | string;
  className?: string;
}

export default function KbLogo({ size = 28, className = '' }: KbLogoProps) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 32 32"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      className={className}
      role="img"
      aria-label="KB Explorer logo"
    >
      <rect x="9" y="3" width="17" height="22" rx="2" stroke="currentColor" strokeWidth="1.5" opacity="0.4" />
      <rect x="7" y="5" width="17" height="22" rx="2" stroke="currentColor" strokeWidth="1.5" opacity="0.7" />
      <rect x="5" y="7" width="17" height="22" rx="2" stroke="currentColor" strokeWidth="1.5" />
      <path d="M15 7 V16 L17.5 14 L20 16 V7" fill="var(--kb-accent)" />
    </svg>
  );
}
