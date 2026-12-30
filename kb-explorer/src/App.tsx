import { useEffect, useReducer, useRef, useState } from 'react';
import { QueryClientProvider, type QueryClient } from '@tanstack/react-query';
import { ArrowLeft, FileText, MessageSquare } from 'lucide-react';
import KbLogo from './components/KbLogo';
import SearchBar from './components/SearchBar';
import TreeView from './components/TreeView';
import DocumentViewer from './components/DocumentViewer';
import TableOfContents from './components/TableOfContents';
import SearchResults from './components/SearchResults';
import LinksPanel from './components/LinksPanel';
import RelationsPanel from './components/RelationsPanel';
import ChatPanel from './components/ChatPanel';
import { useChat } from './hooks/useChat';
import { kbApi } from './services/api';
import { createQueryClient } from './services/queryClient';
import type { SearchFilters } from './okf/search';
import { docFromLocation, locationForDoc } from './okf/links';
import { INITIAL_SESSION, searchSession } from './okf/searchSession';
import { isSearchShortcut } from './okf/keyboard';
import type { HybridSearchHit, SearchMode } from './types';

const APP_NAME = 'KB Explorer';

/** What the centre pane shows: the document (or the search results), or the chat. */
type View = 'document' | 'chat';

const VIEWS: { id: View; label: string; title: string; icon: typeof FileText }[] = [
  { id: 'document', label: 'Document', title: 'Read and search the documents', icon: FileText },
  { id: 'chat', label: 'Chat', title: 'Ask the knowledge base', icon: MessageSquare },
];

/** Runs one search in the given mode; keyword hits are normalised to the hybrid shape. */
async function runSearch(query: string, filters: SearchFilters, mode: SearchMode): Promise<HybridSearchHit[]> {
  if (mode === 'hybrid') return kbApi.searchHybrid(query, 20, filters);
  if (mode === 'semantic') return kbApi.searchSemantic(query, 20, filters);
  const hits = await kbApi.searchKeyword(query, 20, filters);
  return hits.map((hit) => ({
    path: hit.path,
    keywordScore: hit.score / 100,
    semanticScore: 0,
    hybridScore: hit.score / 100,
    snippet: hit.snippet,
    matchType: 'keyword' as const,
  }));
}

/**
 * The KB explorer: the shell (header and footer, dark only, the design tokens), a compact search
 * in the header, the tree (one per knowledge repository), the document or the search results with
 * the TOC and the links panel, or the chat in their place.
 */
function App({ queryClient }: { queryClient?: QueryClient }) {
  const [client] = useState(() => queryClient ?? createQueryClient());
  // A deep link ?doc=<path>#anchor opens that document on load
  const [initial] = useState(() => docFromLocation(window.location.search, window.location.hash));
  const [selectedDoc, setSelectedDoc] = useState<string | null>(initial.path);
  const [selectedAnchor, setSelectedAnchor] = useState<string | undefined>(initial.anchor);
  const [visit, setVisit] = useState(0);
  const [session, dispatch] = useReducer(searchSession, INITIAL_SESSION);
  const chat = useChat();
  const [view, setView] = useState<View>('document');
  const searchRef = useRef<HTMLInputElement>(null);
  // Bumped by the home link: remounts the search bar so its query and filters reset too
  const [home, setHome] = useState(0);

  // Dark only
  useEffect(() => {
    document.documentElement.classList.add('dark');
  }, []);

  // Run the search the session asks for; an answer to an older request is ignored by the reducer
  const { request, query, filters, mode, status } = session;
  useEffect(() => {
    if (status !== 'loading') return;
    let active = true;
    runSearch(query, filters, mode).then(
      (results) => active && dispatch({ type: 'succeeded', request, results }),
      (err: unknown) => active && dispatch({ type: 'failed', request, message: err instanceof Error ? err.message : String(err) }),
    );
    return () => {
      active = false;
    };
    // `request` identifies the search; the other values belong to it
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [request]);

  // "/" focuses the search unless the user is typing in a field
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (isSearchShortcut(e)) {
        e.preventDefault();
        searchRef.current?.focus();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, []);

  // Browser Back/Forward: show the document the URL now names
  useEffect(() => {
    const onPopState = () => {
      const { path, anchor } = docFromLocation(window.location.search, window.location.hash);
      setSelectedDoc(path);
      setSelectedAnchor(anchor);
      setView('document');
      dispatch({ type: 'openResult' });
    };
    window.addEventListener('popstate', onPopState);
    return () => window.removeEventListener('popstate', onPopState);
  }, []);

  /** Opening a document (tree, link, result, chat reference) keeps the search results for "Back to results". */
  const handleSelectDoc = (path: string, anchor?: string) => {
    setSelectedDoc(path);
    setSelectedAnchor(anchor);
    setVisit((n) => n + 1);
    setView('document');
    window.history.pushState(null, '', locationForDoc(path, anchor));
    dispatch({ type: 'openResult' });
  };

  /** The logo: back to the start page, with the search and its filters reset. */
  const goHome = () => {
    setSelectedDoc(null);
    setSelectedAnchor(undefined);
    setView('document');
    if (window.location.search || window.location.hash) window.history.pushState(null, '', window.location.pathname);
    dispatch({ type: 'clear' });
    setHome((n) => n + 1);
  };

  const showingResults = session.query !== '' && session.showing === 'results';
  const canGoBack = session.query !== '' && session.showing === 'document' && session.status !== 'idle';

  return (
    <QueryClientProvider client={client}>
      <div className="flex h-screen flex-col bg-bg font-sans text-text">
        <header className="flex h-14 shrink-0 items-center justify-between gap-6 border-b border-border bg-surface px-5">
          <a
            href={window.location.pathname}
            onClick={(e) => {
              // a plain click stays in the app; modified clicks (new tab) keep the browser's behaviour
              if (e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
              e.preventDefault();
              goHome();
            }}
            title="KB Explorer home"
            aria-label="KB Explorer home"
            className="group flex shrink-0 items-center gap-4 rounded-md text-strong focus-visible:outline-2 focus-visible:outline-accent"
          >
            <KbLogo size={28} className="block" />
            <span className="h-6 w-px bg-border-strong" aria-hidden="true" />
            <h1 className="m-0 text-lg font-medium text-muted group-hover:text-text">{APP_NAME}</h1>
          </a>
          <SearchBar
            key={home}
            ref={searchRef}
            mode={session.mode}
            onModeChange={(m) => {
              // with an active query this searches again, so its results are shown
              if (session.query) setView('document');
              dispatch({ type: 'modeChanged', mode: m });
            }}
            onSearch={(q, f) => {
              if (q.trim()) setView('document');
              dispatch({ type: 'submit', query: q, filters: f });
            }}
            onClear={() => dispatch({ type: 'clear' })}
          />
          <div role="group" aria-label="View" className="flex shrink-0 gap-0.5 rounded-md border border-border bg-bg p-0.5">
            {VIEWS.map(({ id, label, title, icon: Icon }) => (
              <button
                key={id}
                type="button"
                title={title}
                aria-label={label}
                aria-pressed={view === id}
                onClick={() => setView(id)}
                className={`inline-flex items-center gap-1.5 rounded-sm px-2 py-1 text-sm font-medium transition-colors xl:px-3 ${
                  view === id ? 'bg-accent text-on-accent' : 'text-muted hover:bg-hover hover:text-text'
                }`}
              >
                {/* icons only in a narrow window, where the search needs the room */}
                <Icon className="my-0.5 h-4 w-4" />
                <span className="hidden xl:inline">{label}</span>
              </button>
            ))}
          </div>
        </header>

        <div className="flex min-h-0 flex-1">
          <aside className="w-72 shrink-0 overflow-y-auto border-r border-border bg-surface" aria-label="Documents">
            <TreeView onSelectDoc={handleSelectDoc} selectedDoc={selectedDoc} />
          </aside>

          <main className="flex min-w-0 flex-1 flex-col bg-bg">
            {/* Both panes stay mounted, so switching keeps their scroll positions and the unsent question */}
            <div hidden={view !== 'document'} className="flex min-h-0 flex-1 flex-col">
              {showingResults ? (
                <section className="min-h-0 flex-1 overflow-y-auto" aria-label="Search results">
                  <SearchResults
                    status={session.status}
                    error={session.error}
                    results={session.results}
                    searchQuery={session.query}
                    searchMode={session.mode}
                    onSelectDoc={handleSelectDoc}
                    onRetry={() => dispatch({ type: 'retry' })}
                  />
                </section>
              ) : (
                <>
                  {canGoBack && (
                    <div className="flex shrink-0 items-center border-b border-border bg-surface px-6 py-1.5">
                      <button
                        type="button"
                        onClick={() => dispatch({ type: 'backToResults' })}
                        className="inline-flex items-center gap-1.5 rounded-sm px-1.5 py-0.5 text-sm text-accent hover:bg-hover hover:text-accent-hover"
                      >
                        <ArrowLeft className="h-3.5 w-3.5" />
                        Back to results ({session.results.length}) for “{session.query}”
                      </button>
                    </div>
                  )}
                  <div className="min-h-0 flex-1 overflow-y-auto">
                    <DocumentViewer selectedDoc={selectedDoc} anchor={selectedAnchor} visit={visit} active={view === 'document'} onSelectDoc={handleSelectDoc} />
                  </div>
                </>
              )}
            </div>
            <section hidden={view !== 'chat'} className="min-h-0 flex-1" aria-label="Chat">
              <ChatPanel chat={chat} active={view === 'chat'} selectedDoc={selectedDoc} onSelectDoc={handleSelectDoc} />
            </section>
          </main>

          {view === 'document' && selectedDoc && !showingResults && (
            <aside className="w-64 shrink-0 overflow-y-auto border-l border-border bg-surface" aria-label="On this page">
              <TableOfContents documentPath={selectedDoc} />
              <RelationsPanel documentPath={selectedDoc} onSelectDoc={handleSelectDoc} />
              <LinksPanel documentPath={selectedDoc} onSelectDoc={handleSelectDoc} />
            </aside>
          )}
        </div>

        <footer className="flex h-8 shrink-0 items-center justify-between border-t border-border bg-surface px-5 text-xs text-muted">
          <span>
            {APP_NAME} · knowledge-server
          </span>
          <span className="truncate pl-4">
            {showingResults
              ? session.status === 'done'
                ? `${session.results.length} results for “${session.query}”`
                : ''
              : selectedDoc
                ? selectedDoc
                : 'No document selected'}
          </span>
        </footer>
      </div>
    </QueryClientProvider>
  );
}

export default App;
