// OKF metadata of a document, from its front matter (GET /api/kb/documents → okf)
export interface OkfMetadata {
  type?: string | null;
  title?: string | null;
  description?: string | null;
  tags: string[];
  status?: string | null;
  legacyStatus?: string | null;
  version?: string | null;
  updated?: string | null;
  staleAfter?: string | null;
  stale: boolean;
  trustTier?: string | null;
  maturity?: string | null;
  id?: string | null;
  priority?: string | null;
  implementation?: string | null;
  capability?: string | null;
  sources: string[];
}

// Document metadata from GET /api/kb/documents
export interface DocMeta {
  path: string;
  name: string;
  size: number;
  lastModifiedIso: string;
  version?: string | null;
  // OKF status (draft, stable, deprecated) or, without front matter, the bold-header status
  status?: string | null;
  lastUpdated?: string | null;
  category?: string | null;
  // false for the OKF reserved files index.md and log.md
  concept?: boolean;
  okf?: OkfMetadata | null;
  // the knowledge repository the document belongs to (the prefix of its path)
  repository?: string;
}

// Links of a document, from GET /api/kb/documents/links
export interface DocLinks {
  outgoing: { target: string; exists: boolean }[];
  backlinks: string[];
}

// One relation a document declares; target and title are null when targetText matched no document
export interface OutgoingRelation {
  relation: string;
  target: string | null;
  title: string | null;
  targetText: string;
}

// One relation another document declares to this one
export interface IncomingRelation {
  relation: string;
  source: string;
  title: string | null;
}

// Names and typed relations of a document, from GET /api/kb/documents/relations
export interface DocRelations {
  names: string[];
  outgoing: OutgoingRelation[];
  incoming: IncomingRelation[];
}

// Document content from MCP readDomainDoc
export interface DocContent {
  path: string;
  content: string;
  totalLength: number;
  from: number;
  to: number;
}

// Search hit from MCP searchDomainDocs
export interface SearchHit {
  path: string;
  score: number;
  snippet: string;
  repository?: string;
}

// Hybrid search hit from MCP hybridSearchDocs
export interface HybridSearchHit {
  path: string;
  keywordScore: number;
  semanticScore: number;
  hybridScore: number;
  snippet: string;
  repository?: string;
  matchType: 'keyword' | 'semantic' | 'hybrid' | 'keyword-only';
}

// Section from MCP listDocSections
export interface DocSection {
  title: string;
  level: number;
  lineNumber: number;
}

// Search mode
export type SearchMode = 'keyword' | 'semantic' | 'hybrid';

// Theme mode
export type ThemeMode = 'light' | 'dark';

// A configured knowledge repository, from GET /api/kb/repositories
export interface RepositoryInfo {
  name: string;
  available: boolean;
  documentCount: number;
}

// Chat over the knowledge base: GET /api/kb/chat/status
export interface ChatStatus {
  available: boolean;
  // 'ollama' (local) or 'anthropic' (hosted); may be absent from servers before KS-0013
  provider?: string;
  model: string | null;
  reason: string | null;
}

// One message of the conversation sent to POST /api/kb/chat
export interface ChatMessage {
  role: 'user' | 'assistant';
  content: string;
}

// The server-sent events of POST /api/kb/chat: text and tool events, then exactly one done or error
export type ChatStreamEvent =
  | { type: 'text'; text: string }
  | { type: 'tool'; name: string }
  | { type: 'done'; sources: string[]; incomplete: boolean }
  | { type: 'error'; message: string };
