// A diagram in the page as an SVG file that works on its own.

const SVG = 'http://www.w3.org/2000/svg';

function svgElement(name: string, attributes: Record<string, string | number>): SVGElement {
  const element = document.createElementNS(SVG, name);
  for (const [key, value] of Object.entries(attributes)) element.setAttribute(key, String(value));
  return element;
}

/** As a `style` attribute, because the rules in the diagram's own <style> win over other attributes. */
const css = (properties: Record<string, string>) =>
  Object.entries({ stroke: 'none', filter: 'none', ...properties }).map((property) => property.join(':')).join(';');

const TRANSPARENT = /^$|^rgba\(.*, 0\)$/;

/** What a label can show that is not a text; borders count too. */
const NOT_TEXT = 'math, svg, img, audio, video, canvas, button, input, select, textarea, meter, progress, details, li, q';

/** The styles that a label's text takes along, besides its colour. */
const TEXT_STYLES = ['font-family', 'font-size', 'font-weight', 'font-style', 'letter-spacing', 'word-spacing', 'text-transform', 'text-shadow'];

interface Box {
  left: number;
  top: number;
  right: number;
  bottom: number;
}

const rectOf = ({ left, top, right, bottom }: Box) => ({ x: round(left), y: round(top), width: round(right - left), height: round(bottom - top) });
const round = (n: number) => Math.round(n * 100) / 100;

/**
 * From the screen to the coordinates around the label, so that the size in the page and scrolling do not matter.
 * Not those of the label itself: browsers do not agree on whether its x and y count.
 */
function toCoordinatesAround(label: Element): (rect: DOMRect) => Box {
  const m = (label.parentElement as unknown as SVGGraphicsElement).getScreenCTM()!.inverse();
  // the browser gives upright boxes, so only a label that is turned by quarters has its own
  if (Math.min(Math.abs(m.a), Math.abs(m.b)) > 1e-6 * Math.max(Math.abs(m.a), Math.abs(m.b))) throw new Error('it has labels at an angle');
  return ({ left, top, right, bottom }) => {
    const x = [m.a * left + m.c * top + m.e, m.a * right + m.c * bottom + m.e];
    const y = [m.b * left + m.d * top + m.f, m.b * right + m.d * bottom + m.f];
    return { left: Math.min(...x), top: Math.min(...y), right: Math.max(...x), bottom: Math.max(...y) };
  };
}

/** The lines of a text as the page shows them. */
function linesOf(node: Text, toLabel: (rect: DOMRect) => Box): (Box & { text: string })[] {
  const lines: (Box & { text: string })[] = [];
  const range = document.createRange();
  // by what a reader sees as one character, which can be several in the string
  for (const { segment, index } of new Intl.Segmenter().segment(node.data)) {
    range.setStart(node, index);
    range.setEnd(node, index + segment.length);
    // at a line break there can be an empty one as well
    const rect = [...range.getClientRects()].find((r) => r.width && r.height);
    if (!rect) continue; // a space that HTML leaves out, or hidden
    const box = toLabel(rect);
    const space = /^[ \t\r\n\f]+$/.test(segment);
    const line = lines.at(-1);
    if (line && Math.abs(line.top - box.top) < (box.bottom - box.top) / 2) {
      line.text += space ? ' ' : segment;
      line.left = Math.min(line.left, box.left); // right-to-left text
      line.right = Math.max(line.right, box.right);
    } else if (!space) lines.push({ text: segment, ...box });
  }
  return lines;
}

/** What an element of a label gets from those around it without inheriting it: underlines and opacity. */
function fromAround(element: Element, label: Element) {
  let opacity = 1;
  const decorations = new Set<string>();
  const lines = new Set<string>();
  for (let e: Element | null = element; e && e !== label; e = e.parentElement) {
    const style = getComputedStyle(e);
    opacity *= Number(style.opacity || 1);
    if (!style.textDecorationLine || style.textDecorationLine === 'none') continue;
    decorations.add(style.textDecoration || style.textDecorationLine);
    lines.add(style.textDecorationLine);
  }
  // one text can have several lines, but only one colour and shape for them
  return { opacity: String(round(opacity)), 'text-decoration': [...(decorations.size === 1 ? decorations : lines)].join(' ') || 'none' };
}

/** An HTML label of the page as SVG: its texts and backgrounds, where the page shows them. */
function labelAsSvg(label: Element, clipId: string): SVGElement {
  if (label.querySelector(NOT_TEXT)) throw new Error('it has labels with more than text');
  const toLabel = toCoordinatesAround(label);
  const group = svgElement('g', {});
  const canvas = document.createElement('canvas').getContext('2d')!;
  const shown = toLabel(label.getBoundingClientRect());
  let cutOff = false;

  const nodes = document.createTreeWalker(label, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT);
  while (nodes.nextNode()) {
    const node = nodes.currentNode;
    const element = node instanceof Text ? node.parentElement! : (node as Element);
    const style = getComputedStyle(element);
    if (style.visibility === 'hidden') continue;
    const { opacity, ...decoration } = fromAround(element, label);

    if (!(node instanceof Text)) {
      if (/[1-9]/.test(style.borderWidth)) throw new Error('it has labels with more than text');
      if (TRANSPARENT.test(style.backgroundColor)) continue;
      // an inline element around a block has the box of the block, but the page paints nothing there
      if (style.display === 'inline' && [...element.children].some((child) => getComputedStyle(child).display === 'block')) continue;
      for (const rect of element.getClientRects()) {
        if (rect.width && rect.height) group.append(svgElement('rect', { ...rectOf(toLabel(rect)), style: css({ fill: style.backgroundColor, opacity }) }));
      }
      continue;
    }

    canvas.font = `${style.fontStyle} ${style.fontWeight} ${style.fontSize} ${style.fontFamily}`;
    const { fontBoundingBoxAscent: ascent, fontBoundingBoxDescent: descent } = canvas.measureText('x');
    for (const line of linesOf(node, toLabel)) {
      const text = svgElement('text', {
        x: round(line.left),
        y: round(line.top + ((line.bottom - line.top) * ascent) / (ascent + descent)),
        style: css({
          fill: style.color,
          opacity,
          ...decoration,
          ...Object.fromEntries(TEXT_STYLES.map((name) => [name, style.getPropertyValue(name)])),
          'text-anchor': 'start',
          'dominant-baseline': 'alphabetic',
          'white-space': 'pre',
        }),
      });
      text.textContent = line.text;
      group.append(text);
      cutOff ||= line.left < shown.left - 2 || line.top < shown.top - 2 || line.right > shown.right + 2 || line.bottom > shown.bottom + 2;
    }
  }

  // only where it matters: with another font a label can be a little wider than its box
  if (cutOff && getComputedStyle(label).overflow === 'hidden') {
    const clip = svgElement('clipPath', { id: clipId });
    clip.append(svgElement('rect', rectOf(shown)));
    group.append(clip);
    group.setAttribute('clip-path', `url(#${clipId})`);
  }
  return group;
}

/**
 * The file for a diagram of the page. It is the same drawing, but its HTML labels, which many programs do not
 * show, are SVG text. Throws when the file would not show the same.
 */
export function toSvgFile(svg: SVGSVGElement, background: string): string {
  const root = svg.cloneNode(true) as SVGSVGElement;
  const labels = root.querySelectorAll('foreignObject');
  svg.querySelectorAll('foreignObject').forEach((label, i) => {
    // some labels are there twice in a <switch>, as HTML and as text for programs that cannot show HTML
    (labels[i].closest('switch') ?? labels[i]).replaceWith(labelAsSvg(label, `${svg.id}-label-${i}`));
  });
  for (const image of root.querySelectorAll('image')) {
    if (!/^data:/i.test(image.getAttribute('href') ?? image.getAttribute('xlink:href') ?? '')) throw new Error('it shows an image from another address');
  }

  // in the page the diagram is as wide as its box; a file needs a size of its own
  const [x, y, width, height] = (root.getAttribute('viewBox') ?? '').split(/[\s,]+/).map(Number);
  if (!(width > 0 && height > 0)) throw new Error('its drawing has no size');
  root.setAttribute('width', String(Math.ceil(width)));
  root.setAttribute('height', String(Math.ceil(height)));
  root.style.removeProperty('max-width');
  // for lines in currentColor, such as the axis of a Gantt chart
  root.style.color = getComputedStyle(svg).color;
  root.prepend(svgElement('rect', { x, y, width, height, fill: background }));

  const text = new XMLSerializer().serializeToString(root);
  // for example a control character in a label
  if (new DOMParser().parseFromString(text, 'image/svg+xml').querySelector('parsererror')) throw new Error('its drawing is not valid XML');
  return text;
}

/** Lets the browser save the text as a file. */
export function saveFile(name: string, text: string, type: string): void {
  const link = document.createElement('a');
  link.href = URL.createObjectURL(new Blob([text], { type }));
  link.download = name;
  link.click();
  // some browsers read it only after a while, and nothing tells when they have
  setTimeout(() => URL.revokeObjectURL(link.href), 40_000);
}
