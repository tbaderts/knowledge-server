# kb-explorer

A React web UI for browsing and searching the knowledge repositories served by
[kb-server](../kb-server).

## Features

- **Repositories**: with several knowledge repositories, the folder view has a section per
  repository (unavailable ones are shown disabled), search can be limited to one repository, and
  every result and document shows its repository.
- **Two tree views**: concepts grouped by OKF type (capabilities by maturity, requirements by id),
  or the folder structure with each folder's `index.md` as its entry. Filter chips by status and
  trust tier.
- **Search**: keyword (BM25), semantic (embeddings) or hybrid (rank-fused), with type, tag and
  repository filters. `/` focuses the search, `Esc` clears it, and "Back to results" returns from
  an opened document.
- **Documents**: markdown with GitHub-flavoured tables, syntax-highlighted code and Mermaid
  diagrams; an OKF header (type, status, trust, staleness, tags, sources); a table of contents;
  outgoing links and "cited by". Links between documents open in the explorer, and `?doc=<path>#anchor`
  deep links work.
- **Relations**: the typed relations a document declares in its front matter, grouped by relation
  name, and the relations other documents declare to it ("Related from"), each opening its
  document; a target that matches no document is struck through. The header shows the document's
  other names ("Also known as"). Both come from `GET /api/kb/documents/relations`; with a server
  that lacks the endpoint they are simply not shown.
- **Design tokens**: colours and font sizes come only from `src/theme/tokens.css` (dark only).
  `src/theme/styleRules.test.ts` and `src/theme/contrast.test.ts` enforce the rules and WCAG
  contrast.

## Tech stack

React 19, TypeScript, Vite, TanStack Query, Tailwind CSS 4, react-markdown with remark-gfm,
react-syntax-highlighter, Mermaid, lucide-react. Tests: `node:test` for the logic in `src/okf/`,
`src/services/` and `src/theme/`, Vitest with Testing Library for the components.

## Development

```bash
npm install
npm run dev        # http://localhost:5173
```

The dev server proxies `/api` to a kb-server on `http://localhost:8091` (set `KB_SERVER_URL` to
change it). Start the server with its HTTP profile:

```bash
cd ../kb-server && ./gradlew bootRun --args='--spring.profiles.active=local'
```

The app calls the relative `/api/kb` by default. To call a server directly instead, build with
`VITE_KB_API_URL=http://host:8091/api/kb` (kb-server allows CORS from `localhost:5173`–`5177`).

| Command | What it does |
|---|---|
| `npm run dev` | Dev server with hot reload |
| `npm test` | Logic tests (`node:test`) and component tests (Vitest) |
| `npm run build` | Tests, type check and production build into `dist/` |
| `npm run lint` | ESLint |

## Docker

`Dockerfile` builds the app and serves `dist/` with nginx, which proxies `/api/` and `/mcp` to
`kb-server:8091`. The root `docker-compose.yml` runs both; the UI is on http://localhost:8097.

## Project structure

```
src/
├── App.tsx              # shell: header with search, tree, document or results, TOC, relations and links
├── components/          # TreeView, SearchBar, SearchResults, DocumentViewer, DocumentHeader, …
├── okf/                 # pure logic: sidebar trees, search params, links, relations, header, status
├── services/api.ts      # the /api/kb client
├── theme/               # design tokens and their tests
└── types/               # API types
```
