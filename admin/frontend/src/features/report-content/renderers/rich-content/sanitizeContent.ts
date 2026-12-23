/** Attributes of a node or mark holding a URL. */
const URL_ATTRIBUTES = new Set(['src', 'href']);

/** Schemes a copied content may point to. A URL without scheme is relative. */
const SAFE_SCHEMES = new Set(['http', 'https', 'mailto', 'tel']);

/** Inline images (base64), allowed outside frames. */
const DATA_IMAGE = /^data:image\/(png|jpe?g|gif|webp);/i;

/** Node types rendered as a frame: their style could cover the page. */
const FRAME_TYPES = new Set(['iframe']);

/** Files of the copy: `download` only works for those of the platform. */
const ATTACHMENTS_TYPE = 'attachments';

/** The only classes a content chooses: the looks of an `alert` node. */
const SAFE_CLASSES = new Set(['info', 'warning']);

/** Attributes the editor appends to a class name: one word, no class of its own. */
const CLASS_PART_ATTRIBUTES = new Set(['type', 'language', 'data-app-prefix']);

const SCHEME = /^([a-z][a-z0-9+.-]*):/i;

/** Whether a copied URL can be rendered in the admin. */
const isSafeUrl = (url: string, inFrame: boolean): boolean => {
  // Browsers ignore control characters and spaces in a scheme: "java\tscript:"
  // eslint-disable-next-line no-control-regex
  const compact = url.replace(/[\u0000- \u007f]/g, '');
  const scheme = SCHEME.exec(compact)?.[1]?.toLowerCase();
  if (!scheme) return true;
  if (scheme === 'data') return !inFrame && DATA_IMAGE.test(compact);
  return SAFE_SCHEMES.has(scheme);
};

/** Whether a URL leads to the platform itself. */
const isSameOrigin = (url: string): boolean => {
  try {
    const { origin } = window.location;
    return new URL(url, origin).origin === origin;
  } catch {
    return false;
  }
};

const sanitizeClass = (value: string): string | null =>
  value
    .split(/\s+/)
    .filter((name) => SAFE_CLASSES.has(name))
    .join(' ') || null;

const sanitizeAttrs = (
  attrs: Record<string, unknown>,
  inFrame: boolean,
): Record<string, unknown> => {
  const clean: Record<string, unknown> = {};
  for (const [key, value] of Object.entries(attrs)) {
    if (inFrame && key === 'style') continue;
    clean[key] = sanitizeAttr(key, value, inFrame);
  }
  return clean;
};

/** An attribute value; URLs may be nested (e.g. `links[].href` of `attachments`). */
const sanitizeAttr = (
  key: string,
  value: unknown,
  inFrame: boolean,
): unknown => {
  // First: the editor also makes classes of the keys of an object
  if (key === 'class')
    return typeof value === 'string' ? sanitizeClass(value) : null;
  if (CLASS_PART_ATTRIBUTES.has(key))
    return typeof value === 'string' && !/\s/.test(value) ? value : null;
  if (Array.isArray(value))
    return value.map((item) => sanitizeAttr(key, item, inFrame));
  if (isObject(value)) return sanitizeAttrs(value, inFrame);
  if (typeof value !== 'string') return value;
  return URL_ATTRIBUTES.has(key) && !isSafeUrl(value, inFrame) ? null : value;
};

const isObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/** Attachments whose links all lead to the platform. */
const withOwnLinks = (attrs: Record<string, unknown>) => ({
  ...attrs,
  ...(Array.isArray(attrs.links) && {
    links: attrs.links.map((link) =>
      isObject(link) &&
      typeof link.href === 'string' &&
      !isSameOrigin(link.href)
        ? { ...link, href: null }
        : link,
    ),
  }),
});

const sanitizeNode = (node: unknown): unknown => {
  if (Array.isArray(node)) return node.map(sanitizeNode);
  if (!isObject(node)) return node;

  const inFrame = FRAME_TYPES.has(String(node.type));
  const clean: Record<string, unknown> = { ...node };
  if (isObject(node.attrs)) {
    const attrs = sanitizeAttrs(node.attrs, inFrame);
    clean.attrs = node.type === ATTACHMENTS_TYPE ? withOwnLinks(attrs) : attrs;
  }
  if (Array.isArray(node.marks)) clean.marks = node.marks.map(sanitizeNode);
  if (Array.isArray(node.content))
    clean.content = node.content.map(sanitizeNode);
  return clean;
};

/**
 * Copy of a tiptap document without the URLs that could run script or cover
 * the admin, nor the classes that could hide a text or cover the admin with the
 * Edifice CSS: the copy is written by the reported author and read by moderators.
 * The Edifice extensions only filter URLs when parsing HTML, not JSON.
 * Dropped values become `null`; the input is not modified.
 */
export const sanitizeContent = <T>(content: T): T => sanitizeNode(content) as T;
