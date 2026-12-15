import { useQuery } from '@tanstack/react-query';
import { BookOpen, Database, FolderTree, GitBranch, Link2, ListTree, Search, ShieldCheck } from 'lucide-react';
import { kbApi } from '../services/api';
import { repositoryOf } from '../okf/sidebar';

interface HomePageProps {
  onSelectDoc: (path: string) => void;
}

const kbd = 'rounded-sm border border-border-strong bg-raised px-1 font-mono text-xs text-text';

const FEATURES: { icon: typeof Search; title: string; body: React.ReactNode }[] = [
  {
    icon: Search,
    title: 'Search three ways',
    body: (
      <>
        <strong className="text-text">Hybrid</strong> (the default) fuses exact words and meaning; <strong className="text-text">Keyword</strong> finds the
        exact terms, <strong className="text-text">Semantic</strong> finds similar ideas. Narrow by repository, type or tag. Press{' '}
        <kbd className={kbd}>/</kbd> to search, <kbd className={kbd}>Esc</kbd> to clear.
      </>
    ),
  },
  {
    icon: FolderTree,
    title: 'Browse by folder or type',
    body: 'The left pane shows each repository as a folder tree, or groups the concepts by OKF type: capabilities by maturity, requirements as functional and non-functional.',
  },
  {
    icon: ShieldCheck,
    title: 'Status and trust at a glance',
    body: 'Every entry carries its status (stable, draft, deprecated) and, once reviewed, its trust tier. The chips above the tree filter by both.',
  },
  {
    icon: ListTree,
    title: 'Read with an outline',
    body: 'Documents render as Markdown with code highlighting and Mermaid diagrams; the right pane lists the headings for quick jumps.',
  },
  {
    icon: GitBranch,
    title: 'Follow typed relations',
    body: 'Relations a document declares, and the ones other documents declare to it, link concepts across the knowledge base.',
  },
  {
    icon: Link2,
    title: 'Links, backlinks and deep links',
    body: 'See what a document links to and what links back. The address bar always names the open document and heading, so any view can be shared.',
  },
];

/** The start page: what the knowledge base holds and what the explorer can do. */
export default function HomePage({ onSelectDoc }: HomePageProps) {
  const { data: documents } = useQuery({ queryKey: ['documents'], queryFn: () => kbApi.listDocuments() });
  const { data: repositories } = useQuery({ queryKey: ['repositories'], queryFn: () => kbApi.listRepositories() });
  const docs = documents ?? [];
  const concepts = docs.filter((d) => d.concept !== false).length;
  const types = new Set(docs.map((d) => d.okf?.type).filter(Boolean)).size;
  const repos = (repositories ?? []).length > 0
    ? repositories!
    : [...new Set(docs.map((d) => d.repository || repositoryOf(d.path)))].map((name) => ({ name, available: true }));

  return (
    <div className="mx-auto max-w-4xl p-8">
      <div className="mb-6 flex items-center gap-3">
        <BookOpen className="h-8 w-8 text-accent" />
        <div>
          <h2 className="text-xl font-semibold text-strong">Welcome to KB Explorer</h2>
          <p className="text-sm text-muted">Browse, search and follow the connections of the knowledge base.</p>
        </div>
      </div>

      {docs.length > 0 && (
        <dl className="mb-6 grid grid-cols-3 gap-3" aria-label="Knowledge base at a glance">
          {[
            ['Documents', docs.length],
            ['Concepts', concepts],
            ['Types', types],
          ].map(([label, value]) => (
            <div key={label} className="rounded-md border border-border bg-surface px-4 py-3">
              <dt className="text-xs text-muted">{label}</dt>
              <dd className="text-xl font-semibold text-strong">{value}</dd>
            </div>
          ))}
        </dl>
      )}

      {repos.length > 0 && (
        <section className="mb-8" aria-label="Repositories">
          <h3 className="mb-2 text-sm font-medium text-strong">Repositories</h3>
          <div className="flex flex-wrap gap-2">
            {repos.map((repo) => {
              const index = docs.find((d) => d.path === `${repo.name}/index.md`);
              const count = docs.filter((d) => (d.repository || repositoryOf(d.path)) === repo.name).length;
              return (
                <button
                  key={repo.name}
                  type="button"
                  disabled={!repo.available || !index}
                  onClick={() => index && onSelectDoc(index.path)}
                  title={index ? 'Open the repository index' : repo.available ? 'No index.md' : 'The repository directory was not found'}
                  className="inline-flex items-center gap-1.5 rounded-md border border-border bg-surface px-3 py-1.5 text-sm text-text enabled:hover:border-border-hover enabled:hover:text-accent disabled:text-muted"
                >
                  <Database className="h-4 w-4 text-muted" />
                  {repo.name}
                  <span className="text-xs text-muted">{repo.available ? count : 'unavailable'}</span>
                </button>
              );
            })}
          </div>
        </section>
      )}

      <section aria-label="Features">
        <h3 className="mb-3 text-sm font-medium text-strong">What you can do</h3>
        <div className="grid gap-3 sm:grid-cols-2">
          {FEATURES.map(({ icon: Icon, title, body }) => (
            <div key={title} className="rounded-md border border-border bg-surface p-4">
              <div className="mb-1.5 flex items-center gap-2">
                <Icon className="h-4 w-4 text-accent" />
                <h4 className="text-sm font-medium text-strong">{title}</h4>
              </div>
              <p className="text-sm leading-relaxed text-muted">{body}</p>
            </div>
          ))}
        </div>
      </section>
    </div>
  );
}
