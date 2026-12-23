/** Marks of a link typed in a text, and node of a link to an ENT resource. */
const LINK_MARK = 'hyperlink';
const LINK_MARKS = new Set([LINK_MARK, 'link']);
const LINK_NODE = 'linker';

/** Classes of the chip Edifice draws for an internal link (`LinkerRenderer`). */
const LINKER_CLASS =
  'badge rounded-pill bg-gray-200 fw-800 align-middle badge-linker mx-4 my-2';

/** Links handled outside the browser: a new tab would stay blank. */
const NOT_A_PAGE = /^\s*(?:mailto|tel):/i;

interface TiptapElement {
  type?: unknown;
  text?: unknown;
  attrs?: Record<string, unknown>;
  marks?: unknown[];
  content?: unknown[];
}

const isElement = (value: unknown): value is TiptapElement =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const inNewTab = <T extends TiptapElement>(link: T): T => {
  // Even without URL: its view then opens a blank page, which must not replace
  // the case
  if (link.type === LINK_NODE) {
    return { ...link, attrs: { ...link.attrs, target: '_blank' } };
  }
  const href = link.attrs?.href;
  if (typeof href !== 'string' || NOT_A_PAGE.test(href)) return link;
  return {
    ...link,
    attrs: {
      ...link.attrs,
      target: '_blank',
      // The author of the copy must not get a hold on the admin (rel="opener")
      rel: 'noopener noreferrer',
    },
  };
};

const textOf = (node: unknown): string => {
  if (!isElement(node)) return '';
  if (typeof node.text === 'string') return node.text;
  return Array.isArray(node.content) ? node.content.map(textOf).join('') : '';
};

/**
 * An internal link, as the link of a text that looks like its chip. Its own view
 * opens the page without `noopener`: that page, or the one it redirects to, could
 * then redirect the admin. Only the icon of the application is lost.
 * As in its view, the words the author linked come before the title of the
 * resource: nothing reported may be hidden.
 */
const convertLinker = (linker: TiptapElement): TiptapElement[] => {
  const { href, title } = linker.attrs ?? {};
  if (typeof href !== 'string' || !href) return [inNewTab(linker)];
  const { type, attrs } = inNewTab({ type: LINK_MARK, attrs: { href } });
  const words = textOf(linker);
  const text = (typeof title === 'string' && title) || words || href;
  return [
    ...(words && words !== text ? [{ type: 'text', text: words }] : []),
    {
      type: 'text',
      text,
      marks: [{ type, attrs: { ...attrs, class: LINKER_CLASS } }],
    },
  ];
};

const convert = (node: unknown): unknown => {
  if (!isElement(node)) return node;
  const converted = { ...node };
  if (Array.isArray(node.marks)) {
    converted.marks = node.marks.map((mark) =>
      isElement(mark) && LINK_MARKS.has(String(mark.type))
        ? inNewTab(mark)
        : mark,
    );
  }
  if (Array.isArray(node.content)) {
    converted.content = node.content.flatMap((child) =>
      isElement(child) && child.type === LINK_NODE
        ? convertLinker(child)
        : [convert(child)],
    );
  }
  return converted;
};

/**
 * Copy of a tiptap document whose links open in a new tab. The admin runs in an
 * iframe: a link without target, or with the one its author chose, would open
 * inside it, in place of the case. The input is not modified.
 */
export const openLinksInNewTab = <T>(content: T): T => convert(content) as T;
