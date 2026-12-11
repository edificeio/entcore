import { describe, expect, it } from 'vitest';

import { sanitizeContent } from './sanitizeContent';

const image = (src: string) => ({ type: 'custom-image', attrs: { src } });
const link = (href: string) => ({
  type: 'text',
  text: 'lien',
  marks: [{ type: 'link', attrs: { href } }],
});
const doc = (...content: unknown[]) => ({ type: 'doc', content });

describe('sanitizeContent', () => {
  it.each([
    'https://www.example.org/a.png',
    'http://www.example.org/a.png',
    '/moderation/api/v1/attachments/5973b006',
    'workspace/document/1',
    '#ancre',
    'mailto:prof@example.org',
    'data:image/png;base64,iVBORw0KGgo=',
  ])('keeps the URL %s', (url) => {
    expect(sanitizeContent(doc(image(url), link(url)))).toEqual(
      doc(image(url), link(url)),
    );
  });

  it.each([
    'javascript:alert(1)',
    ' JavaScript:alert(1)',
    'java\tscript:alert(1)',
    'vbscript:msgbox(1)',
    'data:text/html,<script>alert(1)</script>',
  ])('drops the URL %j', (url) => {
    expect(sanitizeContent(doc(image(url), link(url)))).toEqual(
      doc(
        { type: 'custom-image', attrs: { src: null } },
        {
          type: 'text',
          text: 'lien',
          marks: [{ type: 'link', attrs: { href: null } }],
        },
      ),
    );
  });

  it('drops the data URLs of frames and their style', () => {
    expect(
      sanitizeContent(
        doc({
          type: 'iframe',
          attrs: {
            src: 'data:image/png;base64,iVBORw0KGgo=',
            style: 'position:fixed;inset:0',
            width: 400,
          },
        }),
      ),
    ).toEqual(doc({ type: 'iframe', attrs: { src: null, width: 400 } }));
  });

  it('keeps an embedded video frame', () => {
    const frame = {
      type: 'iframe',
      attrs: { src: 'https://www.youtube.com/embed/abc', width: 400 },
    };
    expect(sanitizeContent(doc(frame))).toEqual(doc(frame));
  });

  it('cleans nested nodes and leaves the input untouched', () => {
    const input = doc({
      type: 'converstationHistory',
      content: [{ type: 'paragraph', content: [link('javascript:x')] }],
    });
    const copy = structuredClone(input);

    const output = sanitizeContent(input) as typeof input;

    expect(JSON.stringify(output)).not.toContain('javascript');
    expect(input).toEqual(copy);
  });
});
