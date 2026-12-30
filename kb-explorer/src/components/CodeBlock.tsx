import { useState } from 'react';
import type { ExtraProps } from 'react-markdown';
import { Prism as SyntaxHighlighter } from 'react-syntax-highlighter';
import { Check, Copy } from 'lucide-react';
import { languageName } from '../okf/diagrams';
import { omsCodeTheme } from '../theme/codeTheme';
import MermaidDiagram from './MermaidDiagram';

/**
 * The `code` renderer of react-markdown, for documents and chat answers: a mermaid block is drawn,
 * another block with a language is highlighted and can be copied, and other code stays plain.
 */
// react-markdown v10 no longer passes `inline`; fenced blocks are the ones with a language class.
// `node`, `style` and `ref` are pulled out so they are not spread onto SyntaxHighlighter.
// eslint-disable-next-line @typescript-eslint/no-unused-vars
export default function CodeBlock({ node, className, children, style, ref, ...props }: React.ComponentProps<'code'> & ExtraProps) {
  const [copied, setCopied] = useState(false);
  const language = languageName(/language-(\S+)/.exec(className || '')?.[1]);
  const code = String(children ?? '').replace(/\n$/, '');

  if (language === 'mermaid' && code.trim()) return <MermaidDiagram chart={code} />;
  if (!language) return <code className={className} style={style} {...props}>{children}</code>;

  const copy = () => {
    navigator.clipboard.writeText(code);
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  };
  return (
    <div className="group relative">
      <button
        onClick={copy}
        className="absolute top-2 right-2 rounded-sm border border-border-strong bg-raised p-1.5 opacity-0 transition-opacity group-hover:opacity-100 focus-visible:opacity-100 hover:bg-overlay"
        title="Copy code"
        aria-label="Copy code"
      >
        {copied ? <Check className="h-3.5 w-3.5 text-success" /> : <Copy className="h-3.5 w-3.5 text-muted" />}
      </button>
      <SyntaxHighlighter style={omsCodeTheme} language={language} PreTag="div" {...props}>
        {code}
      </SyntaxHighlighter>
    </div>
  );
}
