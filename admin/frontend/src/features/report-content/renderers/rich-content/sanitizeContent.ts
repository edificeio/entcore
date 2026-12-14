/** Attributes of a node or mark holding a URL. */
const URL_ATTRIBUTES = new Set(['src', 'href']);

/** Schemes a copied content may point to. A URL without scheme is relative. */
const SAFE_SCHEMES = new Set(['http', 'https', 'mailto', 'tel']);

/** Inline images (base64), allowed outside frames. */
const DATA_IMAGE = /^data:image\/(png|jpe?g|gif|webp);/i;

/** Node types rendered as a frame: their style could cover the page. */
const FRAME_TYPES = new Set(['iframe']);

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
  if (Array.isArray(value))
    return value.map((item) => sanitizeAttr(key, item, inFrame));
  if (isObject(value)) return sanitizeAttrs(value, inFrame);
  return URL_ATTRIBUTES.has(key) &&
    typeof value === 'string' &&
    !isSafeUrl(value, inFrame)
    ? null
    : value;
};

const isObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const sanitizeNode = (node: unknown): unknown => {
  if (Array.isArray(node)) return node.map(sanitizeNode);
  if (!isObject(node)) return node;

  const inFrame = FRAME_TYPES.has(String(node.type));
  const clean: Record<string, unknown> = { ...node };
  if (isObject(node.attrs)) clean.attrs = sanitizeAttrs(node.attrs, inFrame);
  if (Array.isArray(node.marks)) clean.marks = node.marks.map(sanitizeNode);
  if (Array.isArray(node.content))
    clean.content = node.content.map(sanitizeNode);
  return clean;
};

/**
 * Copy of a tiptap document without the URLs that could run script or cover
 * the admin: the copy is written by the reported author and read by moderators.
 * The Edifice extensions only filter URLs when parsing HTML, not JSON.
 * Dropped URLs become `null`; the input is not modified.
 */
export const sanitizeContent = <T>(content: T): T => sanitizeNode(content) as T;
