// Diagrams in an answer that is still being written: a mermaid block is drawn once it is complete.

/** The parts of an mdast node (the Markdown tree of react-markdown) that the plugin uses. */
export interface MdastNode {
  type: string;
  lang?: string | null;
  position?: { start: { offset?: number }; end: { offset?: number } };
  children?: MdastNode[];
}

/** A block's language: the word at the start of what follows the fence, as in `mermaid{theme=dark}`. */
export function languageName(info: string | null | undefined): string | undefined {
  return /^\w+/.exec(info ?? '')?.[0];
}

/**
 * Whether a fenced block's source ends with the fence that closes it: a line with only the same
 * character, at least as often. A block in a quote or a list has `>` or spaces before it.
 */
export function isClosedFence(source: string): boolean {
  const opening = /^(`{3,}|~{3,})/.exec(source)?.[0];
  const closing = /\n[ \t>]*(`{3,}|~{3,})[ \t]*$/.exec(source)?.[1];
  return Boolean(opening && closing && closing[0] === opening[0] && closing.length >= opening.length);
}

/** remark plugin: a mermaid block that is not closed becomes a block without a language. */
export function remarkOpenDiagrams(): (tree: MdastNode, file: { value: unknown }) => void {
  return (tree, file) => {
    const text = String(file.value);
    const visit = (node: MdastNode) => {
      if (node.type === 'code' && languageName(node.lang) === 'mermaid' && !isClosedFence(text.slice(node.position?.start.offset, node.position?.end.offset))) {
        node.lang = null;
      }
      node.children?.forEach(visit);
    };
    visit(tree);
  };
}
