import { useEffect, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { AlertTriangle, FileText, MessageSquare, Send, Sparkles, Square, Trash2 } from 'lucide-react';
import { kbApi } from '../services/api';
import { summariseQuestion, type ChatTurn } from '../okf/chat';
import type { Chat } from '../hooks/useChat';

interface ChatPanelProps {
  chat: Chat;
  /** The open document, for "Summarise this document". */
  selectedDoc: string | null;
  onSelectDoc: (path: string) => void;
}

/** What the answer is doing while a tool runs. */
const ACTIVITY: Record<string, string> = {
  searchKnowledgeBase: 'Searching the knowledge base…',
  readKnowledgeBase: 'Reading a document…',
  getRelatedKnowledge: 'Following related documents…',
  getKnowledgeBaseOverview: 'Looking at the overview…',
};

const button =
  'inline-flex h-8 shrink-0 items-center justify-center gap-1.5 rounded-md px-2.5 text-sm font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-50';

function Answer({ turn, onSelectDoc }: { turn: ChatTurn; onSelectDoc: (path: string) => void }) {
  return (
    <div className="mb-4 text-sm" data-testid="chat-answer">
      {turn.text ? (
        <div className="markdown-content chat-markdown">
          <ReactMarkdown remarkPlugins={[remarkGfm]}>{turn.text}</ReactMarkdown>
        </div>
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

export default function ChatPanel({ chat, selectedDoc, onSelectDoc }: ChatPanelProps) {
  const { data: status, error: statusError } = useQuery({ queryKey: ['chatStatus'], queryFn: () => kbApi.chatStatus() });
  const [question, setQuestion] = useState('');
  const scrollRef = useRef<HTMLDivElement>(null);
  const available = Boolean(status?.available);

  useEffect(() => {
    scrollRef.current?.scrollTo?.({ top: scrollRef.current.scrollHeight });
  }, [chat.turns]);

  const submit = () => {
    if (!question.trim() || chat.running || !available) return;
    chat.ask(question);
    setQuestion('');
  };

  return (
    <div className="flex h-full flex-col">
      <div className="flex shrink-0 items-center justify-between gap-2 border-b border-border px-4 py-2.5">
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

      {selectedDoc && (
        <div className="shrink-0 border-b border-border px-4 py-2">
          <button
            type="button"
            disabled={!available || chat.running}
            onClick={() => chat.ask(summariseQuestion(selectedDoc))}
            title={selectedDoc}
            className={`${button} w-full border border-border-strong text-text enabled:hover:bg-hover`}
          >
            <Sparkles className="h-4 w-4 shrink-0 text-accent" />
            <span className="truncate">Summarise this document</span>
          </button>
        </div>
      )}

      <div ref={scrollRef} className="min-h-0 flex-1 overflow-y-auto px-4 py-3" role="log" aria-label="Conversation">
        {chat.turns.length === 0 ? (
          <p className="text-xs text-muted">Ask where something is documented, or for a summary of a topic. Answers cite the documents they used.</p>
        ) : (
          chat.turns.map((turn) =>
            turn.role === 'user' ? (
              <div key={turn.id} data-testid="chat-question" className="mb-3 ml-8 rounded-md bg-raised px-3 py-2 text-sm text-text">
                {turn.text}
              </div>
            ) : (
              <Answer key={turn.id} turn={turn} onSelectDoc={onSelectDoc} />
            ),
          )
        )}
      </div>

      <form
        className="shrink-0 border-t border-border px-4 py-3"
        onSubmit={(e) => {
          e.preventDefault();
          submit();
        }}
      >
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
      </form>
    </div>
  );
}
