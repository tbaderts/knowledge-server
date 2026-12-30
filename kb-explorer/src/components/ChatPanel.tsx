import { createContext, memo, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import ReactMarkdown, { type Options } from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { AlertTriangle, FileText, MessageSquare, Send, Sparkles, Square, Trash2 } from 'lucide-react';
import { kbApi } from '../services/api';
import { citationForHref, citationPattern, rehypeCitations } from '../okf/citations';
import { remarkOpenDiagrams } from '../okf/diagrams';
import { locationForDoc } from '../okf/links';
import { summariseQuestion, type ChatTurn } from '../okf/chat';
import type { Chat } from '../hooks/useChat';
import CodeBlock, { CodeFrame } from './CodeBlock';

type OpenDocument = (path: string, anchor?: string) => void;

interface ChatPanelProps {
  chat: Chat;
  /** Whether the chat is the view shown; it stays mounted while it is not. */
  active: boolean;
  /** The open document, for "Summarise this document". */
  selectedDoc: string | null;
  onSelectDoc: OpenDocument;
}

/** What the answer is doing while a tool runs. */
const ACTIVITY: Record<string, string> = {
  searchKnowledgeBase: 'Searching the knowledge base…',
  readKnowledgeBase: 'Reading a document…',
  getRelatedKnowledge: 'Following related documents…',
  getKnowledgeBaseOverview: 'Looking at the overview…',
};

/** The reading width of a document. */
const column = 'mx-auto w-full max-w-4xl px-8';

const button =
  'inline-flex h-8 shrink-0 items-center justify-center gap-1.5 rounded-md px-2.5 text-sm font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-50';

/** What a link in an answer needs: the documents it may name, and how to open one. */
const AnswerLinks = createContext<{ known: ReadonlySet<string>; onSelectDoc: OpenDocument }>({ known: new Set(), onSelectDoc: () => {} });

/** A link in an answer: a known document opens in the viewer, a web link in a new tab; anything else is text. */
function AnswerLink({ href = '', children }: { href?: string; children?: ReactNode }) {
  const { known, onSelectDoc } = useContext(AnswerLinks);
  const citation = citationForHref(href, known);
  if (citation) {
    return (
      <a
        href={locationForDoc(citation.path, citation.anchor)}
        onClick={(e) => {
          // modified clicks (new tab) keep the browser's behaviour
          if (e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
          e.preventDefault();
          onSelectDoc(citation.path, citation.anchor);
        }}
      >
        {children}
      </a>
    );
  }
  if (/^(https?|mailto):/i.test(href)) {
    return <a href={href} target="_blank" rel="noopener noreferrer">{children}</a>;
  }
  return <span title={href} className="underline decoration-dotted">{children}</span>;
}

// One object for all renders, so an answer's links and diagrams are not mounted again with each streamed piece
const ANSWER_COMPONENTS: Options['components'] = {
  a: ({ href, children }) => <AnswerLink href={href}>{children}</AnswerLink>,
  pre: CodeFrame,
  code: CodeBlock,
};
const ANSWER_REMARK_PLUGINS: Options['remarkPlugins'] = [remarkGfm, remarkOpenDiagrams];

/** An answer's Markdown; memoised, so finished answers are not parsed and highlighted again while another streams. */
const AnswerText = memo(function AnswerText({ text, rehypePlugins }: { text: string; rehypePlugins: Options['rehypePlugins'] }) {
  return (
    <div className="markdown-content">
      <ReactMarkdown remarkPlugins={ANSWER_REMARK_PLUGINS} rehypePlugins={rehypePlugins} components={ANSWER_COMPONENTS}>{text}</ReactMarkdown>
    </div>
  );
});

function Answer({ turn, rehypePlugins, onSelectDoc }: { turn: ChatTurn; rehypePlugins: Options['rehypePlugins']; onSelectDoc: OpenDocument }) {
  return (
    <div className="mb-4 text-sm" data-testid="chat-answer">
      {turn.text ? (
        <AnswerText text={turn.text} rehypePlugins={rehypePlugins} />
      ) : (
        turn.status === 'streaming' && <p className="text-muted">Thinking…</p>
      )}
      {turn.activity && (
        <p className="mt-1 text-xs text-muted" role="status">
          {ACTIVITY[turn.activity] ?? 'Using the knowledge base…'}
        </p>
      )}
      {turn.status === 'stopped' && <p className="mt-1 text-xs text-muted">Stopped.</p>}
      {turn.incomplete && (
        <p className="mt-1 text-xs text-warning">The answer stopped at the step limit and may be incomplete.</p>
      )}
      {turn.status === 'failed' && (
        <div role="alert" className="mt-2 flex items-start gap-2 rounded-md border border-danger bg-danger-bg px-3 py-2 text-xs text-text">
          <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0 text-danger" />
          <span>{turn.error}</span>
        </div>
      )}
      {turn.sources.length > 0 && (
        <div className="mt-2">
          <p className="mb-1 text-xs font-medium text-muted">Sources</p>
          <ul className="space-y-0.5">
            {turn.sources.map((path) => (
              <li key={path}>
                <button
                  type="button"
                  onClick={() => onSelectDoc(path)}
                  aria-label={`Open source ${path}`}
                  title={path}
                  className="flex max-w-full items-center gap-1 rounded-sm text-left text-xs text-accent hover:text-accent-hover hover:underline"
                >
                  <FileText className="h-3 w-3 shrink-0" />
                  <span className="truncate">{path}</span>
                </button>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}

/**
 * Chat with the knowledge base: questions go to kb-server's chat endpoint, whose model answers
 * through the knowledge base tools. Answers stream in as Markdown and list the documents the tools
 * used; a source opens in the viewer.
 */
const PROVIDER_LABELS: Record<string, string> = { ollama: 'Ollama', anthropic: 'Anthropic' };

/** "Ollama" / "Anthropic" for the status' provider, the raw name for anything else. */
function providerLabel(provider: string | undefined): string | undefined {
  return provider ? (PROVIDER_LABELS[provider] ?? provider) : undefined;
}

export default function ChatPanel({ chat, active, selectedDoc, onSelectDoc }: ChatPanelProps) {
  // Read each time the chat is shown, and not for a reader who never opens it
  const { data: status, error: statusError } = useQuery({ queryKey: ['chatStatus'], queryFn: () => kbApi.chatStatus(), enabled: active });
  const { data: documents } = useQuery({ queryKey: ['documents'], queryFn: () => kbApi.listDocuments() });
  const citations = useMemo(() => {
    const paths = (documents ?? []).map((d) => d.path);
    return { known: new Set(paths), rehypePlugins: [rehypeCitations(citationPattern(paths))] };
  }, [documents]);
  const [question, setQuestion] = useState('');
  const scrollRef = useRef<HTMLDivElement>(null);
  const contentRef = useRef<HTMLDivElement>(null);
  const atEnd = useRef(true);
  const lastTop = useRef(0);
  const scrollToEnd = () => scrollRef.current?.scrollTo?.({ top: scrollRef.current.scrollHeight });
  const available = Boolean(status?.available);

  // New text scrolls to the end: at once, or, as a hidden pane cannot scroll, when the chat is shown again
  const scrolledFor = useRef(chat.turns);
  useEffect(() => {
    if (!active || scrolledFor.current === chat.turns) return;
    scrolledFor.current = chat.turns;
    atEnd.current = true;
    scrollToEnd();
  }, [chat.turns, active]);

  // A diagram appears after its text and makes the conversation longer: a reader at the end stays there
  useEffect(() => {
    if (!contentRef.current || typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(() => {
      if (atEnd.current) scrollToEnd();
    });
    observer.observe(contentRef.current);
    return () => observer.disconnect();
  }, []);

  const submit = () => {
    if (!question.trim() || chat.running || !available) return;
    chat.ask(question);
    setQuestion('');
  };

  return (
    <div className="flex h-full flex-col">
      <div className="shrink-0 border-b border-border bg-surface">
        <div className={`${column} flex items-center justify-between gap-2 py-2.5`}>
          <div className="min-w-0">
            <h2 className="flex items-center gap-1.5 text-sm font-semibold text-strong">
              <MessageSquare className="h-4 w-4 text-muted" />
              Ask the knowledge base
            </h2>
            {available && status?.model && (
              <p className="truncate text-xs text-muted" title="The model answering">
                {[status.model, providerLabel(status.provider)].filter(Boolean).join(' · ')}
              </p>
            )}
          </div>
          {chat.turns.length > 0 && (
            <button type="button" onClick={chat.clear} aria-label="Clear the conversation" title="Clear the conversation" className={`${button} text-muted hover:bg-hover hover:text-text`}>
              <Trash2 className="h-4 w-4" />
            </button>
          )}
        </div>
      </div>

      <div
        ref={scrollRef}
        onScroll={({ currentTarget: e }) => {
          // Only scrolling up leaves the end: the event of scrollToEnd can arrive after a diagram grew the content
          if (e.scrollHeight - e.clientHeight - e.scrollTop < 8) atEnd.current = true;
          else if (e.scrollTop < lastTop.current) atEnd.current = false;
          lastTop.current = e.scrollTop;
        }}
        className="min-h-0 flex-1 overflow-y-auto"
        role="log"
        aria-label="Conversation"
      >
        <div ref={contentRef} className={`${column} py-4`}>
          <AnswerLinks value={{ known: citations.known, onSelectDoc }}>
            {chat.turns.length === 0 ? (
              <p className="text-xs text-muted">Ask where something is documented, or for a summary of a topic. Answers cite the documents they used.</p>
            ) : (
              chat.turns.map((turn) =>
                turn.role === 'user' ? (
                  <div key={turn.id} data-testid="chat-question" className="mb-3 ml-8 rounded-md bg-raised px-3 py-2 text-sm text-text">
                    {turn.text}
                  </div>
                ) : (
                  <Answer key={turn.id} turn={turn} rehypePlugins={citations.rehypePlugins} onSelectDoc={onSelectDoc} />
                ),
              )
            )}
          </AnswerLinks>
        </div>
      </div>

      <form
        className="shrink-0 border-t border-border bg-surface"
        onSubmit={(e) => {
          e.preventDefault();
          submit();
        }}
      >
        <div className={`${column} py-3`}>
          {selectedDoc && (
            <div className="mb-2 flex items-center gap-2">
              <button
                type="button"
                disabled={!available || chat.running}
                onClick={() => chat.ask(summariseQuestion(selectedDoc))}
                className={`${button} border border-border-strong text-text enabled:hover:bg-hover`}
              >
                <Sparkles className="h-4 w-4 shrink-0 text-accent" />
                Summarise this document
              </button>
              <span className="truncate text-xs text-muted" title={selectedDoc}>{selectedDoc}</span>
            </div>
          )}
          <div className="flex gap-2">
            <input
              type="text"
              value={question}
              onChange={(e) => setQuestion(e.target.value)}
              placeholder={available ? 'Ask a question…' : 'Chat unavailable'}
              disabled={!available || chat.running}
              aria-label="Question for the knowledge base"
              className="h-8 min-w-0 flex-1 rounded-md border border-input-border bg-input px-2 text-sm text-text placeholder:text-muted hover:border-border-hover focus:border-accent focus:outline-none disabled:opacity-50"
            />
            {chat.running ? (
              <button type="button" onClick={chat.stop} aria-label="Stop" title="Stop" className={`${button} border border-border-strong text-text hover:bg-hover`}>
                <Square className="h-4 w-4" />
              </button>
            ) : (
              <button type="submit" disabled={!available || !question.trim()} aria-label="Send question" title="Send" className={`${button} bg-accent text-on-accent enabled:hover:bg-accent-hover`}>
                <Send className="h-4 w-4" />
              </button>
            )}
          </div>
          {status && !available && <p className="mt-1.5 text-xs text-muted">{status.reason ?? 'Chat is unavailable.'}</p>}
          {statusError && (
            <p className="mt-1.5 text-xs text-muted">
              Chat is unavailable: {statusError instanceof Error ? statusError.message : String(statusError)}
            </p>
          )}
        </div>
      </form>
    </div>
  );
}
