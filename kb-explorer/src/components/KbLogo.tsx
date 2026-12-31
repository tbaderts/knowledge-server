/**
 * The project's mark: citation brackets around one highlighted passage, the drawing of the logo files in
 * `.github/readme/`. Brackets and lines use `currentColor`; the passage uses the brand token.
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
      viewBox="0 0 64 64"
      fill="none"
      strokeLinecap="round"
      strokeLinejoin="round"
      xmlns="http://www.w3.org/2000/svg"
      className={className}
      role="img"
      aria-label="KB Explorer logo"
    >
      <path d="M19 8H8V56H19M45 8H56V56H45" stroke="currentColor" strokeWidth="5" />
      <path d="M20 20H44M20 44H36" stroke="currentColor" strokeWidth="4.5" />
      <rect x="16" y="26.5" width="32" height="11" rx="2.5" fill="var(--kb-brand)" />
    </svg>
  );
}
