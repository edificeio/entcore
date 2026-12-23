import { describe, expect, it } from 'vitest';

import { openLinksInNewTab } from './openLinksInNewTab';

const text = (href: unknown, target: string | null = null) => ({
  type: 'text',
  text: 'lien',
  marks: [{ type: 'hyperlink', attrs: { href, target, rel: 'opener' } }],
});
const linker = (target: string | null) => ({
  type: 'linker',
  attrs: { href: '/actualites/threads/207', target, title: 'actu' },
});
const doc = (...content: unknown[]) => ({
  type: 'doc',
  content: [{ type: 'paragraph', content }],
});

describe('openLinksInNewTab', () => {
  it.each([null, '_self', '_top', '_blank'])(
    'opens a link whose target is %j in a new tab, cut off from the admin',
    (target) => {
      expect(
        openLinksInNewTab(doc(text('https://www.example.org', target))),
      ).toEqual(
        doc({
          type: 'text',
          text: 'lien',
          marks: [
            {
              type: 'hyperlink',
              attrs: {
                href: 'https://www.example.org',
                target: '_blank',
                rel: 'noopener noreferrer',
              },
            },
          ],
        }),
      );
    },
  );

  it.each([null, '_self'])(
    'opens an internal link whose target is %j in a new tab',
    (target) => {
      expect(openLinksInNewTab(doc(linker(target)))).toEqual(
        doc(linker('_blank')),
      );
    },
  );

  it('opens an internal link without URL in a new tab', () => {
    // Its view then opens about:blank: in the frame, it would replace the case
    const node = (target: string | null) => ({
      type: 'linker',
      attrs: { href: null, target },
    });
    expect(openLinksInNewTab(doc(node(null)))).toEqual(doc(node('_blank')));
  });

  it.each(['mailto:prof@example.org', 'tel:0102030405', null])(
    'leaves the link %j alone: it opens no page',
    (href) => {
      expect(openLinksInNewTab(doc(text(href)))).toEqual(doc(text(href)));
    },
  );

  it('leaves the other nodes and the input untouched', () => {
    const input = doc(
      { type: 'custom-image', attrs: { src: '/a.png' } },
      linker(null),
    );
    const copy = structuredClone(input);

    expect(openLinksInNewTab(input).content[0].content[0]).toEqual({
      type: 'custom-image',
      attrs: { src: '/a.png' },
    });
    expect(input).toEqual(copy);
  });
});
