/** Marks of a link typed in a text, and node of a link to an ENT resource. */
const LINK_MARKS = new Set(['hyperlink', 'link']);
const LINK_NODE = 'linker';

/** Links handled outside the browser: a new tab would stay blank. */
const NOT_A_PAGE = /^\s*(?:mailto|tel):/i;

interface TiptapElement {
  type?: unknown;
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

const convert = (node: unknown): unknown => {
  if (!isElement(node)) return node;
  const converted = node.type === LINK_NODE ? inNewTab(node) : { ...node };
  if (Array.isArray(node.marks)) {
    converted.marks = node.marks.map((mark) =>
      isElement(mark) && LINK_MARKS.has(String(mark.type))
        ? inNewTab(mark)
        : mark,
    );
  }
  if (Array.isArray(node.content)) {
    converted.content = node.content.map(convert);
  }
  return converted;
};

/**
 * Copy of a tiptap document whose links open in a new tab. The admin runs in an
 * iframe: a link without target, or with the one its author chose, would open
 * inside it, in place of the case. The input is not modified.
 */
export const openLinksInNewTab = <T>(content: T): T => convert(content) as T;
