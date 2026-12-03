import type { DocMeta, DocContent, DocLinks, DocRelations, SearchHit, HybridSearchHit, DocSection, RepositoryInfo } from '../types/index.ts';
import { searchParams, type SearchFilters } from '../okf/search.ts';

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
    if (!response.ok) throw new Error('Failed to fetch repositories');
    return response.json();
  },

  /**
   * List all documents with metadata, optionally of one repository
   */
  async listDocuments(repository?: string): Promise<DocMeta[]> {
    const query = repository ? `?${new URLSearchParams({ repository })}` : '';
    const response = await fetch(`${API_BASE_URL}/documents${query}`);
    if (!response.ok) throw new Error('Failed to fetch documents');
    return response.json();
  },

  /**
   * Read document content
   */
  async readDocument(path: string): Promise<DocContent> {
    const params = new URLSearchParams({ path });
    const response = await fetch(`${API_BASE_URL}/documents/read?${params}`);
    if (!response.ok) throw new Error(`Failed to read document: ${path}`);
    return response.json();
  },

  /**
   * Search documents using keyword search
   */
  async searchKeyword(query: string, topK: number = 10, filters: SearchFilters = {}): Promise<SearchHit[]> {
    const response = await fetch(`${API_BASE_URL}/search/keyword?${searchParams(query, topK, filters)}`);
    if (!response.ok) throw new Error('Search failed');
    return response.json();
  },

  /**
   * Search documents using semantic search (AI-powered, meaning-based)
   */
  async searchSemantic(query: string, topK: number = 10, filters: SearchFilters = {}): Promise<HybridSearchHit[]> {
    const response = await fetch(`${API_BASE_URL}/search/semantic?${searchParams(query, topK, filters)}`);
    if (!response.ok) throw new Error('Semantic search failed');
    return response.json();
  },

  /**
   * Search documents using hybrid search (keyword + semantic, rank-fused on the server)
   */
  async searchHybrid(query: string, topK: number = 10, filters: SearchFilters = {}): Promise<HybridSearchHit[]> {
    const response = await fetch(`${API_BASE_URL}/search/hybrid?${searchParams(query, topK, filters)}`);
    if (!response.ok) throw new Error('Hybrid search failed');
    return response.json();
  },

  /**
   * Outgoing links and backlinks ("cited by") of a document
   */
  async getLinks(path: string): Promise<DocLinks> {
    const params = new URLSearchParams({ path });
    const response = await fetch(`${API_BASE_URL}/documents/links?${params}`);
    if (!response.ok) throw new Error(`Failed to load links for: ${path}`);
    return response.json();
  },

  /**
   * Names and typed relations of a document: those it declares and those declared to it
   */
  async getRelations(path: string): Promise<DocRelations> {
    const params = new URLSearchParams({ path });
    const response = await fetch(`${API_BASE_URL}/documents/relations?${params}`);
    if (!response.ok) throw new Error(`Failed to load relations for: ${path}`);
    return response.json();
  },

  /**
   * List sections/headings in a document
   */
  async listSections(path: string): Promise<DocSection[]> {
    const params = new URLSearchParams({ path });
    const response = await fetch(`${API_BASE_URL}/documents/sections?${params}`);
    if (!response.ok) throw new Error(`Failed to list sections for: ${path}`);
    return response.json();
  },
};
