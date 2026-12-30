import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { saveFile, toSvgFile } from './diagramFile';

/** The SVG in the page: Mermaid returns HTML markup, without the namespaces that only XML needs. */
function shown(content: string, attributes = 'viewBox="-8 -4 200.4 99.2"'): SVGSVGElement {
  document.body.innerHTML = `<svg id="m1" width="100%" xmlns="http://www.w3.org/2000/svg" style="max-width: 200.4px;" ${attributes}>${content}</svg>`;
  return document.querySelector('svg')!;
}
const label = (html: string, attributes = '') => `<foreignObject ${attributes}><div>${html}</div></foreignObject>`;
const parse = (file: string) => new DOMParser().parseFromString(file, 'image/svg+xml').documentElement;
const fileOf = (content: string) => parse(toSvgFile(shown(content), '#000'));
const texts = (root: Element) => [...root.querySelectorAll('text')].map((t) => t.textContent);
/** Text, x and baseline of each piece. */
const places = (root: Element) => [...root.querySelectorAll('text')].map((t) => [t.textContent, Number(t.getAttribute('x')), Number(t.getAttribute('y'))]);

/** Where the stubbed page shows a character; nothing for a space that HTML leaves out. */
function place(node: Node, offset: number): DOMRect[] {
  const walk = document.createTreeWalker(node.parentElement!.closest('foreignObject')!, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT);
  let line = 0;
  let column = 0;
  for (let n = walk.nextNode(); n; n = walk.nextNode()) {
    if (n.nodeName === 'BR') [line, column] = [line + 1, 0];
    for (let i = 0; i < (n.nodeValue ?? '').length; i++) {
      const collapsed = /^\s\s$/.test(n.nodeValue!.slice(i - 1, i + 1));
      if (!collapsed && column === 12) [line, column] = [line + 1, 0];
      if (n === node && i === offset) return collapsed ? [] : [new DOMRect(100 + column * 5, 50 + line * 10, 5, 10)];
      if (!collapsed) column++;
    }
  }
  return [];
}

let matrix: object;

beforeEach(() => {
  // jsdom has no layout. In the label a character is 10 wide, a line 20 high and 12 characters long; the page
  // shows the diagram at half size, with the label's corner at 100, 50
  matrix = { a: 2, b: 0, c: 0, d: 2, e: -200, f: -100 };
  Object.assign(SVGElement.prototype, { getScreenCTM: () => ({ inverse: () => matrix }) });
  Object.assign(Range.prototype, {
    getClientRects(this: Range) {
      return place(this.startContainer, this.startOffset);
    },
  });
  vi.spyOn(Element.prototype, 'getClientRects').mockReturnValue([new DOMRect(100, 50, 30, 10)] as unknown as DOMRectList);
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue({ measureText: () => ({ fontBoundingBoxAscent: 15, fontBoundingBoxDescent: 5 }) } as never);
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('toSvgFile', () => {
  it('has its size in pixels and the background behind the diagram, and leaves the page as it is', () => {
    const svg = shown(`<g><text>Lost &amp; found</text></g>${label('Book')}`);
    const before = svg.outerHTML;
    const root = parse(toSvgFile(svg, '#0f172a'));
    expect(root.nodeName).toBe('svg');
    expect([root.getAttribute('width'), root.getAttribute('height')]).toEqual(['201', '100']);
    expect(root.style.maxWidth).toBe('');
    const background = root.firstElementChild!;
    expect(background.nodeName).toBe('rect');
    expect(['x', 'y', 'width', 'height', 'fill'].map((name) => background.getAttribute(name))).toEqual(['-8', '-4', '200.4', '99.2', '#0f172a']);
    expect(texts(root)).toEqual(['Lost & found', 'Book']);
    expect(svg.outerHTML).toBe(before);
  });

  it('takes along the text colour of the page, which lines drawn in currentColor have', () => {
    const svg = shown('<line stroke="currentColor"></line>');
    document.body.style.color = 'rgb(1, 2, 3)';
    expect(parse(toSvgFile(svg, '#000')).style.color).toBe('rgb(1, 2, 3)');
    document.body.style.color = '';
  });

  it('writes each line of an HTML label where the page shows it', () => {
    const root = fileOf(`<g class="node">${label('n &gt; 3<br>due\n  in a few days', 'x="5" y="6"')}</g>`);
    expect(root.querySelector('foreignObject')).toBeNull();
    expect(places(root)).toEqual([['n > 3', 0, 15], ['due in a few', 0, 35], ['days', 10, 55]]);
    expect(root.querySelector('.node > g')).toBeTruthy();
  });

  it('measures in the coordinates around the label: browsers do not agree on those of a label with x and y', () => {
    const measured: string[] = [];
    Object.assign(SVGElement.prototype, {
      getScreenCTM(this: SVGElement) {
        measured.push(this.nodeName);
        return { inverse: () => matrix };
      },
    });
    fileOf(`<g>${label('Book', 'x="5" y="6"')}</g>`);
    expect(new Set(measured)).toEqual(new Set(['g']));
  });

  it('finds a character that has an empty box at the end of the line before', () => {
    Object.assign(Range.prototype, {
      getClientRects(this: Range) {
        return [new DOMRect(160, 40, 0, 10), ...place(this.startContainer, this.startOffset)];
      },
    });
    expect(places(fileOf(label('Book')))).toEqual([['Book', 0, 15]]);
  });

  it('keeps characters of more than one code unit whole', () => {
    expect(texts(fileOf(label('e\u0301 \u{1F4DA}')))).toEqual(['e\u0301 \u{1F4DA}']);
  });

  it('keeps colour, font, weight and decoration of each piece, against the rules of the diagram', () => {
    const root = fileOf(label('Loan <u style="color: rgb(1, 2, 3); text-decoration-line: underline"><b style="font-size: 20px; font-family: &quot;Open Sans&quot;, serif">desk</b></u>'));
    const [plain, bold] = [...root.querySelectorAll('text')].map((t) => t.getAttribute('style')!);
    expect(places(root)).toEqual([['Loan ', 0, 15], ['desk', 50, 15]]);
    for (const part of ['fill:rgb(1, 2, 3)', 'font-weight:bold', 'font-size:20px', 'font-family:"Open Sans", serif', 'text-decoration:underline', 'text-anchor:start', 'stroke:none']) expect(bold).toContain(part);
    expect(plain).not.toContain('underline');
  });

  it('puts the background of a label behind its text, whatever the colour', () => {
    for (const colour of ['rgb(255, 255, 0)', 'rgba(1, 2, 3, 0.5)']) {
      const group = fileOf(label(`<mark style="background-color: ${colour}">due</mark>`)).querySelector('g')!;
      expect([...group.children].map((e) => e.nodeName)).toEqual(['rect', 'text']);
      expect(['x', 'y', 'width', 'height'].map((name) => group.firstElementChild!.getAttribute(name))).toEqual(['0', '0', '60', '20']);
      expect(group.firstElementChild!.getAttribute('style')).toContain(`fill:${colour}`);
    }
    expect(fileOf(label('<b style="background-color: rgba(0, 0, 0, 0)">due</b>')).querySelector('g rect')).toBeNull();
  });

  it('paints no background that the page does not: of an inline element around a block, or without a width', () => {
    const yellow = 'style="display: inline; background-color: rgb(255, 255, 0)"'; // jsdom has other defaults
    expect(fileOf(label(`<span ${yellow}><p style="display: block">has</p></span>`)).querySelector('g rect')).toBeNull();
    expect(fileOf(label(`<span ${yellow}><b style="display: inline">has</b></span>`)).querySelectorAll('g rect')).toHaveLength(1);
    vi.mocked(Element.prototype.getClientRects).mockReturnValue([new DOMRect(100, 50, 0, 10)] as unknown as DOMRectList);
    expect(fileOf(label(`<span ${yellow}>has</span>`)).querySelector('g rect')).toBeNull();
  });

  it('takes no handler or link from a label', () => {
    const file = toSvgFile(shown(label('<b onclick="alert(1)">Loan</b> <a href="javascript:alert(1)">desk</a>')), '#000');
    expect(texts(parse(file)).join('')).toBe('Loandesk');
    expect(file).not.toMatch(/onclick|javascript:|<script/i);
  });

  it('leaves out what the page does not show', () => {
    expect(texts(fileOf(label('<b style="visibility: hidden">x</b>Book')))).toEqual(['Book']);
  });

  it('writes a label once that is there as HTML and as text', () => {
    const root = fileOf(`<switch>${label('Return it')}<text>Return it</text></switch>`);
    expect(texts(root)).toEqual(['Return it']);
    expect(root.querySelector('switch')).toBeNull();
  });

  it('writes the HTML markup as XML: links and non-breaking spaces', () => {
    const root = fileOf(`<a xlink:href="https://example.org/a">${label('10&nbsp;days')}</a>`);
    expect(root.querySelector('parsererror')).toBeNull();
    expect(root.querySelector('a')!.getAttributeNS('http://www.w3.org/1999/xlink', 'href')).toBe('https://example.org/a');
    expect(texts(root)).toEqual(['10\u00a0days']);
  });

  it('keeps other text styles, and how faint a text is', () => {
    const html = '<span style="opacity: 0.5"><b style="opacity: 0.4; letter-spacing: 3px; text-transform: uppercase">Book</b></span>';
    const style = fileOf(label(html)).querySelector('text')!.getAttribute('style')!;
    for (const part of ['opacity:0.2', 'letter-spacing:3px', 'text-transform:uppercase']) expect(style).toContain(part);
  });

  it('cuts off a label where the page does', () => {
    vi.spyOn(Element.prototype, 'getBoundingClientRect').mockReturnValue(new DOMRect(100, 50, 60, 15)); // one and a half lines
    const [long, short] = fileOf(label('Loan<br>desk', 'style="overflow: hidden"') + label('Loan', 'style="overflow: hidden"')).querySelectorAll('svg > g');
    const clip = long.querySelector('clipPath')!;
    expect(long.getAttribute('clip-path')).toBe(`url(#${clip.id})`);
    expect(['x', 'y', 'width', 'height'].map((name) => clip.firstElementChild!.getAttribute(name))).toEqual(['0', '0', '120', '30']);
    expect(texts(long)).toEqual(['Loan', 'desk']);
    expect(short.hasAttribute('clip-path')).toBe(false);
  });

  it('writes a label that is turned by a quarter', () => {
    // upwards: each character is 10 high and stands above the one before
    matrix = { a: 0, b: 1, c: -1, d: 0, e: 200, f: -100 };
    Object.assign(Range.prototype, {
      getClientRects(this: Range) {
        return [new DOMRect(100, 190 - this.startOffset * 10, 20, 10)];
      },
    });
    expect(places(fileOf(`<g transform="rotate(-90)">${label('Loan')}</g>`))).toEqual([['Loan', 0, 15]]);
    matrix = { a: 1, b: 1, c: -1, d: 1, e: 0, f: 0 };
    expect(() => fileOf(label('Loan'))).toThrow('it has labels at an angle');
  });

  it('refuses labels with more than text, images from elsewhere, a drawing without a size and invalid XML', () => {
    for (const html of ['<math><mi>x</mi></math>', '<img src="x">', '<svg></svg>', '<ul><li>Book</li></ul>', '<progress></progress>', '<b style="border: 1px solid">x</b>']) {
      expect(() => fileOf(label(html))).toThrow('it has labels with more than text');
    }
    expect(() => fileOf('<image href="https://example.org/book.png"></image>')).toThrow('it shows an image from another address');
    expect(() => fileOf('<image xlink:href="book.png"></image>')).toThrow('it shows an image from another address');
    expect(fileOf('<image xlink:href="data:image/png;base64,AA"></image>').querySelector('image')).toBeTruthy();
    expect(() => toSvgFile(shown('', ''), '#000')).toThrow(/size/);
    expect(() => fileOf('<text>a\u0001b</text>')).toThrow(/XML/);
  });
});

describe('saveFile', () => {
  it('saves the text under the name, and releases it when the browser has surely read it', () => {
    vi.useFakeTimers();
    const createObjectURL = vi.fn<(blob: Blob) => string>(() => 'blob:1');
    const revokeObjectURL = vi.fn();
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL, revokeObjectURL }));
    const saved: string[] = [];
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      saved.push(this.download, this.href);
    });
    saveFile('diagram.svg', '<svg/>', 'image/svg+xml');
    expect(saved).toEqual(['diagram.svg', 'blob:1']);
    expect(createObjectURL.mock.calls[0][0].type).toBe('image/svg+xml');
    expect(createObjectURL.mock.calls[0][0].size).toBe(6);
    vi.advanceTimersByTime(5_000);
    expect(revokeObjectURL).not.toHaveBeenCalled();
    vi.runAllTimers();
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:1');
    vi.useRealTimers();
  });
});
