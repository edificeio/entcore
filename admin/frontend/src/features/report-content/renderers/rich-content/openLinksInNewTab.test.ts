import { describe, expect, it } from 'vitest';

import { openLinksInNewTab } from './openLinksInNewTab';

const text = (href: unknown, target: string | null = null) => ({
  type: 'text',
  text: 'lien',
  marks: [{ type: 'hyperlink', attrs: { href, target, rel: 'opener' } }],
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

  // The view of an internal link gives the opened page a hold on the admin, which
  // it could redirect. A page of the platform may itself redirect elsewhere
  it.each([
    '/actualites/threads/207',
    `${window.location.origin}/blog#/view/1`,
    'https://www.example.org/a',
    '//www.example.org/a',
  ])(
    'turns an internal link leading to %s into a link cut off from the admin',
    (href) => {
      const link = (text: string) => ({
        type: 'text',
        text,
        marks: [
          {
            type: 'hyperlink',
            attrs: {
              href,
              target: '_blank',
              rel: 'noopener noreferrer',
              class: expect.stringContaining('badge-linker'),
            },
          },
        ],
      });
      const linker = (attrs: object, content?: unknown[]) => ({
        type: 'linker',
        attrs: { href, target: '_self', ...attrs },
        content,
      });

      expect(
        openLinksInNewTab(
          doc(
            linker({ title: 'actu' }),
            linker({ title: null }, [{ type: 'text', text: 'contenu' }]),
            linker({ title: '' }),
          ),
        ),
      ).toEqual(doc(link('actu'), link('contenu'), link(href)));
    },
  );

  it.each([
    ['the words the author linked', 'nul', ['nul', 'actu']],
    ['its title only once', 'actu', ['actu']],
  ])('keeps, for an internal link, %s', (_, linked, texts) => {
    const linker = {
      type: 'linker',
      attrs: { href: '/actualites/threads/207', title: 'actu' },
      content: [{ type: 'text', text: linked }],
    };

    const [paragraph] = openLinksInNewTab(doc(linker)).content;
    expect(paragraph.content).toEqual(
      texts.map((text) => expect.objectContaining({ type: 'text', text })),
    );
  });

  it.each([null, ''])(
    'opens an internal link whose URL is %j in a new tab',
    (href) => {
      // Its view then opens a blank page: in the frame, it would replace the case
      const node = (target: string | null) => ({
        type: 'linker',
        attrs: { href, target },
      });
      expect(openLinksInNewTab(doc(node(null)))).toEqual(doc(node('_blank')));
    },
  );

  it.each(['mailto:prof@example.org', 'tel:0102030405', null])(
    'leaves the link %j alone: it opens no page',
    (href) => {
      expect(openLinksInNewTab(doc(text(href)))).toEqual(doc(text(href)));
    },
  );

  it('leaves the other nodes and the input untouched', () => {
    const input = doc(
      { type: 'custom-image', attrs: { src: '/a.png' } },
      { type: 'linker', attrs: { href: '/actualites/threads/207' } },
    );
    const copy = structuredClone(input);

    expect(openLinksInNewTab(input).content[0].content[0]).toEqual({
      type: 'custom-image',
      attrs: { src: '/a.png' },
    });
    expect(input).toEqual(copy);
  });
});
