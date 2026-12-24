"""A small kb-server client: the health check and the MCP read tool, as an agent would call it."""

from __future__ import annotations

import asyncio
import re

import requests
from mcp import ClientSession
from mcp.client.streamable_http import streamable_http_client

# A citation in an answer: <repository>/<path>.md with an optional #anchor. A repository name starts
# with a letter or digit, so relative markdown links (../concepts/x.md) quoted from a section are not
# taken for citations.
CITATION = re.compile(r"(?<![\w/.-])([A-Za-z0-9][A-Za-z0-9_-]*/[^\s`'\"()<>\[\]]+?\.md)(?:#([A-Za-z0-9_-]+))?")


class KbUnavailable(RuntimeError):
    """kb-server did not answer its health check."""


def citations(text: str) -> list[tuple[str, str | None]]:
    """The distinct ``(path, anchor)`` citations in a text, in order of appearance."""
    found: list[tuple[str, str | None]] = []
    for match in CITATION.finditer(text or ""):
        citation = (match.group(1), match.group(2))
        if citation not in found:
            found.append(citation)
    return found


def format_citation(path: str, anchor: str | None) -> str:
    return f"{path}#{anchor}" if anchor else path


class KbClient:
    """kb-server at ``base_url`` (e.g. ``http://localhost:8091``); MCP is served at ``/mcp``."""

    def __init__(self, base_url: str, timeout_s: float = 10) -> None:
        self.base_url = base_url.rstrip("/")
        self.mcp_url = f"{self.base_url}/mcp"
        self.timeout_s = timeout_s

    def health(self) -> dict:
        url = f"{self.base_url}/api/kb/health"
        try:
            response = requests.get(url, timeout=self.timeout_s)
        except requests.RequestException as e:
            raise KbUnavailable(f"kb-server is not reachable at {self.base_url} ({type(e).__name__})") from e
        if not response.ok:
            raise KbUnavailable(f"kb-server is not reachable at {self.base_url} (health answered {response.status_code})")
        return response.json()

    def read(self, path: str, anchor: str | None = None) -> str:
        """The text ``readKnowledgeBase`` returns for a path and optional anchor."""
        # Only the path is required. All four are sent so that this also works against a kb-server
        # whose schema still lists them as required; an empty anchor reads the whole document.
        arguments = {"path": path, "anchor": anchor or "", "offset": 0, "limit": 200_000}
        return asyncio.run(self._call_tool("readKnowledgeBase", arguments))

    def resolves(self, path: str, anchor: str | None = None) -> bool:
        """True when the citation reads without an error: the document and the section exist."""
        return not self.read(path, anchor).lstrip().startswith("Error:")

    def document_exists(self, path: str) -> bool:
        return self.resolves(path)

    async def _call_tool(self, name: str, arguments: dict) -> str:
        async with streamable_http_client(self.mcp_url) as streams:
            read_stream, write_stream = streams[0], streams[1]
            async with ClientSession(read_stream, write_stream) as session:
                await session.initialize()
                result = await session.call_tool(name, arguments)
        text = "\n".join(getattr(block, "text", "") for block in result.content)
        if getattr(result, "is_error", None) or getattr(result, "isError", None):
            return text if text.lstrip().startswith("Error:") else f"Error: {text}"
        return text
