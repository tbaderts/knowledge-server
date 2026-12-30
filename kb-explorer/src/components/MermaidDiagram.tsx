import { useEffect, useState } from 'react';
import mermaid from 'mermaid';
import { AlertTriangle, Copy, Check } from 'lucide-react';

interface MermaidDiagramProps {
  chart: string;
}

/** A token's current value: mermaid derives shades from concrete colours, so it cannot take var(). */
function tokenValue(name: string): string {
  return getComputedStyle(document.documentElement).getPropertyValue(`--kb-${name}`).trim();
}

/** Mermaid's base theme on the design tokens: slate nodes, light text, the accent for lines. */
function omsMermaidTheme() {
  return {
    darkMode: true,
    background: tokenValue('surface'),
    fontFamily: tokenValue('font-family'),
    primaryColor: tokenValue('surface-overlay'),
    primaryTextColor: tokenValue('text-strong'),
    primaryBorderColor: tokenValue('border-hover'),
    secondaryColor: tokenValue('surface-raised'),
    tertiaryColor: tokenValue('surface'),
    lineColor: tokenValue('text-muted'),
    textColor: tokenValue('text'),
    mainBkg: tokenValue('surface-overlay'),
    nodeBorder: tokenValue('border-hover'),
    clusterBkg: tokenValue('surface-raised'),
    clusterBorder: tokenValue('border-strong'),
    edgeLabelBackground: tokenValue('surface-raised'),
    actorBkg: tokenValue('surface-overlay'),
    actorBorder: tokenValue('accent'),
    actorTextColor: tokenValue('text-strong'),
    signalColor: tokenValue('text'),
    signalTextColor: tokenValue('text'),
    labelBoxBkgColor: tokenValue('surface-raised'),
    noteBkgColor: tokenValue('surface-raised'),
    noteTextColor: tokenValue('text'),
    noteBorderColor: tokenValue('warning'),
  };
}

/** Draws the chart; rejects with Mermaid's message when it cannot. */
async function draw(chart: string): Promise<string> {
  mermaid.initialize({
    startOnLoad: false,
    // no scripts, handlers or javascript: links from the chart, which a model may have written
    securityLevel: 'strict',
    // the error is shown here; Mermaid's own error element would stay at the end of the page
    suppressErrorRendering: true,
    theme: 'base',
    themeVariables: omsMermaidTheme(),
  });
  const { svg } = await mermaid.render(`mermaid-${Math.random().toString(36).slice(2, 11)}`, chart);
  return svg;
}

/** Links in a diagram never leave the page, which would lose the conversation: web links open a new tab. */
function openLink(e: React.MouseEvent) {
  const link = (e.target as Element).closest('a');
  if (!link) return;
  e.preventDefault();
  const href = link.getAttribute('href') ?? link.getAttribute('xlink:href') ?? '';
  if (/^https?:/i.test(href)) window.open(href, '_blank', 'noopener,noreferrer');
}

export default function MermaidDiagram({ chart }: MermaidDiagramProps) {
  const [copied, setCopied] = useState(false);
  // `html` is kept as one object: with a new one React would write the SVG into the page at each render
  const [result, setResult] = useState<{ chart: string; html?: { __html: string }; error?: string } | null>(null);

  useEffect(() => {
    let current = true;
    draw(chart).then(
      (svg) => current && setResult({ chart, html: { __html: svg } }),
      (err: unknown) => {
        console.error('Mermaid rendering error:', err);
        if (current) setResult({ chart, error: err instanceof Error ? err.message : 'Failed to render diagram' });
      },
    );
    return () => {
      current = false;
    };
  }, [chart]);

  // a result of an earlier chart is not this one's
  const { html, error } = result?.chart === chart ? result : {};

  const handleCopy = () => {
    navigator.clipboard.writeText(chart);
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  };

  const copyButton = (extra: string) => (
    <button
      onClick={handleCopy}
      className={`rounded-sm border border-border-strong bg-raised p-1.5 hover:bg-overlay ${extra}`}
      title="Copy diagram source"
      aria-label="Copy diagram source"
    >
      {copied ? <Check className="h-3.5 w-3.5 text-success" /> : <Copy className="h-3.5 w-3.5 text-muted" />}
    </button>
  );

  if (error) {
    return (
      <div className="my-4 rounded-md border border-danger bg-danger-bg p-4">
        <div className="mb-2 flex items-start justify-between gap-2">
          <span className="flex items-center gap-1.5 text-sm font-medium text-strong">
            <AlertTriangle className="h-4 w-4 text-danger" /> Mermaid diagram error
          </span>
          {copyButton('')}
        </div>
        <pre className="p-3 font-mono text-sm whitespace-pre-wrap text-text">{error}</pre>
        <pre aria-label="Diagram source" className="p-3 font-mono text-sm whitespace-pre-wrap text-muted">{chart}</pre>
      </div>
    );
  }

  return (
    <div className="group relative my-6">
      {copyButton('absolute top-2 right-2 z-10 opacity-0 transition-opacity group-hover:opacity-100 focus-visible:opacity-100')}
      <div
        className="flex items-center justify-center overflow-x-auto rounded-md border border-border bg-surface p-6"
        onClick={openLink}
        dangerouslySetInnerHTML={html}
      />
    </div>
  );
}
