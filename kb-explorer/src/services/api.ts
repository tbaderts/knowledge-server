import type { DocMeta, DocContent, DocLinks, DocRelations, SearchHit, HybridSearchHit, DocSection, RepositoryInfo, ChatMessage, ChatStatus, ChatStreamEvent } from '../types/index.ts';
import { searchParams, type SearchFilters } from '../okf/search.ts';
import { parseSse } from '../okf/chat.ts';
import { HttpError } from './httpError.ts';

// Relative by default: the Vite dev server and the nginx image proxy /api to kb-server. Override with
// VITE_KB_API_URL, e.g. http://localhost:8091/api/kb, to call a server directly.
const API_BASE_URL: string =
  (import.meta as { env?: Record<string, string | undefined> }).env?.VITE_KB_API_URL ?? '/api/kb';

export const kbApi = {
  /**
   * The configured knowledge repositories, available or not
   */
  async listRepositories(): Promise<RepositoryInfo[]> {
    const response = await fetch(`${API_BASE_URL}/repositories`);
    if (!response.ok) throw new HttpError(response.status, 'Failed to fetch repositories');
    return response.json();
  },

  /**
   * List all documents with metadata, optionally of one repository
   */
  async listDocuments(repository?: string): Promise<DocMeta[]> {
    const query = repository ? `?${new URLSearchParams({ repository })}` : '';
    const response = await fetch(`${API_BASE_URL}/documents${query}`);
    if (!response.ok) throw new HttpError(response.status, 'Failed to fetch documents');
    return response.json();
  },

  /**
   * Read document content
   */
  async readDocument(path: string): Promise<DocContent> {
    const params = new URLSearchParams({ path });
    const response = await fetch(`${API_BASE_URL}/documents/read?${params}`);
    if (!response.ok) throw new HttpError(response.status, `Failed to read document: ${path}`);
    return response.json();
  },

  /**
   * Search documents using keyword search
   */
  async searchKeyword(query: string, topK: number = 10, filters: SearchFilters = {}): Promise<SearchHit[]> {
    const response = await fetch(`${API_BASE_URL}/search/keyword?${searchParams(query, topK, filters)}`);
    if (!response.ok) throw new HttpError(response.status, 'Search failed');
    return response.json();
  },

  /**
   * Search documents using semantic search (AI-powered, meaning-based)
   */
  async searchSemantic(query: string, topK: number = 10, filters: SearchFilters = {}): Promise<HybridSearchHit[]> {
    const response = await fetch(`${API_BASE_URL}/search/semantic?${searchParams(query, topK, filters)}`);
    if (!response.ok) throw new HttpError(response.status, 'Semantic search failed');
    return response.json();
  },

  /**
   * Search documents using hybrid search (keyword + semantic, rank-fused on the server)
   */
  async searchHybrid(query: string, topK: number = 10, filters: SearchFilters = {}): Promise<HybridSearchHit[]> {
    const response = await fetch(`${API_BASE_URL}/search/hybrid?${searchParams(query, topK, filters)}`);
    if (!response.ok) throw new HttpError(response.status, 'Hybrid search failed');
    return response.json();
  },

  /**
   * Outgoing links and backlinks ("cited by") of a document
   */
  async getLinks(path: string): Promise<DocLinks> {
    const params = new URLSearchParams({ path });
    const response = await fetch(`${API_BASE_URL}/documents/links?${params}`);
    if (!response.ok) throw new HttpError(response.status, `Failed to load links for: ${path}`);
    return response.json();
  },

  /**
   * Names and typed relations of a document: those it declares and those declared to it
   */
  async getRelations(path: string): Promise<DocRelations> {
    const params = new URLSearchParams({ path });
    const response = await fetch(`${API_BASE_URL}/documents/relations?${params}`);
    if (!response.ok) throw new HttpError(response.status, `Failed to load relations for: ${path}`);
    return response.json();
  },

  /**
   * List sections/headings in a document
   */
  async listSections(path: string): Promise<DocSection[]> {
    const params = new URLSearchParams({ path });
    const response = await fetch(`${API_BASE_URL}/documents/sections?${params}`);
    if (!response.ok) throw new HttpError(response.status, `Failed to list sections for: ${path}`);
    return response.json();
  },

  /**
   * Whether chat over the knowledge base is available, and why not
   */
  async chatStatus(): Promise<ChatStatus> {
    const response = await fetch(`${API_BASE_URL}/chat/status`);
    if (!response.ok) throw new HttpError(response.status, `Chat status failed with HTTP ${response.status}`);
    return response.json();
  },

  /**
   * Asks the last question of the conversation and streams the answer: `onEvent` gets each
   * server-sent event as it arrives. Resolves when the stream ends; rejects on a non-2xx answer with
   * the server's Problem detail, and with an AbortError when `signal` aborts.
   */
  async chat(messages: ChatMessage[], signal: AbortSignal, onEvent: (event: ChatStreamEvent) => void): Promise<void> {
    const response = await fetch(`${API_BASE_URL}/chat`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream, application/problem+json' },
      body: JSON.stringify({ messages }),
      signal,
    });
    if (!response.ok) {
      let detail = '';
      try {
        detail = ((await response.json()) as { detail?: string }).detail ?? '';
      } catch {
        // not Problem+JSON
      }
      throw new Error(detail ? `${detail} (HTTP ${response.status})` : `Chat failed with HTTP ${response.status}`);
    }
    if (!response.body) throw new Error('Chat failed: the answer has no body');
    const reader = response.body.getReader();
    const decoder = new TextDecoder();
    let buffer = '';
    for (;;) {
      const { done, value } = await reader.read();
      buffer += done ? decoder.decode() : decoder.decode(value, { stream: true });
      const { events, rest } = parseSse(done ? `${buffer}\n\n` : buffer);
      events.forEach(onEvent);
      buffer = rest;
      if (done) return;
    }
  },
};
