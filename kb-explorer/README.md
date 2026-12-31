# kb-explorer

**A web UI for browsing and searching the knowledge repositories that
[kb-server](../kb-server) serves.**

## At a glance

| | |
|---|---|
| Port | `5173` with `npm run dev` · `8097` on the host with Docker Compose (nginx on `80` in the container) |
| Talks to | kb-server's REST API, `/api/kb` |
| Stack | React 19 · TypeScript · Vite 7 · TanStack Query 5 · Tailwind CSS 4 · react-markdown with remark-gfm · react-syntax-highlighter · Mermaid · lucide-react |
| Tests | `npm test`: `node:test` for the logic, Vitest and Testing Library for the components |

## Purpose

kb-server answers coding agents over MCP. kb-explorer gives people the same knowledge: they browse
the repositories as a tree, search them with the same hybrid search an agent uses, and read
documents with their metadata, links and relations. It reads everything through kb-server's REST
API and keeps no state of its own; the markdown files stay the source of truth.

## Architecture

![kb-explorer architecture: the App shell, components, okf logic, theme tokens and the services that call kb-server's REST API](docs/images/kb-explorer-architecture.svg)

- `App.tsx` is the shell: a header with the search bar and the Document / Chat switch, the tree on
  the left, and in the middle either the document (or the search results) or the chat. The table of
  contents, relations and links are on the right of a document. The open document is in the URL
  (`?doc=<path>#anchor`), so deep links work.
- `components/` render; `okf/` decides. The sidebar trees, search parameters, link resolution,
  relations, the document header and status logic are pure functions in `src/okf/`, each with its
  own `*.test.ts`, so the behaviour is tested without a browser.
- `services/api.ts` is the REST client (including the streamed chat answer), and `services/queries.ts` holds the TanStack Query
  definitions that several components share.
- In development Vite proxies `/api` to kb-server. In Docker, nginx serves the built app and
  proxies `/api/` and `/mcp` to kb-server, with `/api/kb/chat` and `/mcp` unbuffered so streamed
  answers arrive as they are written.

```
src/
├── App.tsx              # the shell
├── components/          # TreeView, SearchBar, SearchResults, DocumentViewer, DocumentHeader,
│                        # TableOfContents, RelationsPanel, LinksPanel, ChatPanel, HomePage,
│                        # CodeBlock, MermaidDiagram, DiagramDialog, Badges
├── hooks/               # useChat: the conversation and its requests
├── okf/                 # pure logic: sidebar, search, searchSession, chat, citations, diagrams,
│                        # zoom, links, relations, header, status, keyboard
├── services/            # api.ts (the /api/kb client), queries.ts (shared queries)
├── theme/               # tokens.css and the style and contrast tests
├── types/               # API types
└── utils/               # front matter parsing, SVG files of diagrams
```

## Core features

- **Repositories.** With several knowledge repositories, the folder view has a section per
  repository (unavailable ones are shown disabled), search can be limited to one repository, and
  every result and document shows its repository.
- **Two tree views.** The folder structure with each folder's `index.md` as its entry (the
  default), or concepts grouped by OKF type (capabilities by maturity, requirements by id). Filter chips by status and
  trust tier.
- **Search.** Hybrid (rank-fused, the default), keyword (BM25) or semantic (embeddings), with type, tag and
  repository filters. Each result is a section, so the header counts both, for example "20 sections in
  12 documents". `/` focuses the search, `Esc` clears it, and "Back to results" returns from an
  opened document.
- **Documents.** Markdown with GitHub-flavoured tables, syntax-highlighted code and Mermaid
  diagrams; an OKF header (type, status, trust, staleness, tags, sources); a table of contents;
  outgoing links and "cited by". Links between documents open in the explorer; links to other files,
  such as images or JSON, are shown as plain text.
- **Diagrams**, in documents and in chat answers. The buttons appear when the pointer is over the diagram.
  - "Expand diagram", or a double click, shows it in almost the whole window. Zoom with the wheel, the
    buttons or `+` and `-`, drag to move, `0` fits it again, and `Esc` closes it.
  - "Download as SVG" saves it as `diagram.svg`, as the page shows it: same colours, bold and
    line breaks. Its labels are SVG text, so drawing tools can show and edit them. A diagram with more
    than text in a label, such as a formula or a list, or with an image from another address is not saved, and
    the page says so.
  - A web link in a diagram opens a new tab. A diagram that cannot be drawn shows the error and its source.
- **Relations.** The typed relations a document declares in its front matter, grouped by relation
  name, and the relations other documents declare to it ("Related from"), each opening its
  document. A target that matches no document is struck through. The header shows the document's
  other names ("Also known as"). Both come from `GET /api/kb/documents/relations`; with a server
  that lacks the endpoint they are not shown.
- **Chat.** The Document / Chat switch in the header shows the chat in place of the document. It
  answers questions from the knowledge base through kb-server's `/api/kb/chat`.
  - The answer streams in as Markdown and ends with its sources, the documents the model searched
    or read. A source, or the path of a known document in the answer's text (with or without
    `#anchor`), switches to Document and opens it.
  - Code is highlighted and Mermaid diagrams are drawn, as in a document. While an answer streams, a
    diagram shows its source until its block is complete.
  - Opening a document in the tree, a search, browser Back/Forward and the home link also switch to
    Document. The conversation, a running answer, the unsent question and the scroll position are
    kept.
  - Stop cancels an answer, Clear empties the conversation, and "Summarise this document" asks about
    the open document.
  - The conversation stays in the browser, and up to 10 earlier exchanges go with each question.
  - The chat names the model answering and its provider, e.g. "qwen3:4b · Ollama".
  - When chat is off on the server, the chat says why and the input is disabled.
- **Design tokens.** Colours and font sizes come only from `src/theme/tokens.css` (dark theme).
  `src/theme/styleRules.test.ts` and `src/theme/contrast.test.ts` enforce the rules and WCAG
  contrast. The logo's amber, `--kb-brand`, is for the logo only.

## Run

**Development**, against a kb-server on `http://localhost:8091`:

```bash
cd ../kb-server && ./gradlew bootRun --args='--spring.profiles.active=local'   # in one terminal
npm install && npm run dev                                                       # in another: http://localhost:5173
```

**Docker.** The `Dockerfile` builds the app (type check and bundle) and serves `dist/` with nginx,
which proxies `/api/` and `/mcp` to `kb-server:8091` (chat answers and MCP unbuffered). The root `docker-compose.yml` runs both
components; the UI is then on http://localhost:8097.

| Command | What it does |
|---|---|
| `npm run dev` | Dev server with hot reload |
| `npm test` | Logic tests (`node:test`) and component tests (Vitest) |
| `npm run build` | Tests, type check and production build into `dist/` |
| `npm run lint` | ESLint |
| `npm run preview` | Serve the production build locally |

## Configuration

| Setting | Where | Default | Purpose |
|---|---|---|---|
| `KB_SERVER_URL` | environment of `npm run dev` | `http://localhost:8091` | Where the Vite dev server proxies `/api` |
| `VITE_KB_API_URL` | environment at build time | `/api/kb` (relative) | Call a kb-server directly instead, e.g. `http://host:8091/api/kb` |
| `UI_PORT` | root `.env`, Docker Compose | `8097` | Host port of the nginx container |

When the app calls a kb-server directly from the Vite dev server, kb-server allows CORS from
`http://localhost:5173` to `5177`.

## Testing

```bash
npm test                                  # everything
npx vitest run src/okf/sidebar.test.ts    # one file
```
