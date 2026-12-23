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

  it('cleans the URLs nested in attributes, such as attachment links', () => {
    const attachments = (...hrefs: string[]) => ({
      type: 'attachments',
      attrs: {
        links: hrefs.map((href, i) => ({
          href,
          name: `piece-${i}.pdf`,
          dataDocumentId: `d-${i}`,
        })),
      },
    });

    expect(
      sanitizeContent(
        doc(
          attachments(
            '/moderation/api/v1/attachments/5973b006',
            'javascript:alert(document.domain)',
          ),
        ),
      ),
    ).toEqual(
      doc({
        type: 'attachments',
        attrs: {
          links: [
            {
              href: '/moderation/api/v1/attachments/5973b006',
              name: 'piece-0.pdf',
              dataDocumentId: 'd-0',
            },
            { href: null, name: 'piece-1.pdf', dataDocumentId: 'd-1' },
          ],
        },
      }),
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

  // The Edifice CSS comes with utility classes: `d-none` would hide a text from
  // the moderator, `position-fixed` would cover the admin
  describe('drops the classes chosen by the author', () => {
    it.each([
      ['a link', 'hyperlink', 'position-fixed vw-100 vh-100 opacity-0'],
      ['an internal link', 'linker', 'd-none'],
      ['an alert', 'alert', 'd-none'],
    ])('of %s', (_, type, className) => {
      expect(
        sanitizeContent(doc({ type, attrs: { class: className } })),
      ).toEqual(doc({ type, attrs: { class: null } }));
    });

    it('but the look of an alert', () => {
      const alert = (className: string) =>
        doc({ type: 'alert', attrs: { class: className } });
      expect(sanitizeContent(alert('warning'))).toEqual(alert('warning'));
      expect(sanitizeContent(alert('warning d-none'))).toEqual(
        alert('warning'),
      );
    });

    it.each([
      ['information-pane', 'type', 'warning'],
      ['codeBlock', 'language', 'java'],
      ['linker', 'data-app-prefix', 'blog'],
    ])('added to a %s through its %s', (type, attr, value) => {
      const node = (v: string | null) => doc({ type, attrs: { [attr]: v } });
      expect(sanitizeContent(node(value))).toEqual(node(value));
      expect(sanitizeContent(node(`${value} d-none`))).toEqual(node(null));
    });
  });

  // Not from the messaging app, whose copies come from HTML: from a module that
  // would hand its own JSON over. The editor makes classes of these values too
  it.each([
    ['linker', 'class', { 'd-none': true }],
    ['linker', 'class', ['info', { 'd-none': true }]],
    ['linker', 'data-app-prefix', { icon: 'blog d-none' }],
  ])('drops the %s whose %s is not a text: %j', (type, attr, value) => {
    expect(sanitizeContent(doc({ type, attrs: { [attr]: value } }))).toEqual(
      doc({ type, attrs: { [attr]: null } }),
    );
  });

  it('keeps only the attachments of the platform', () => {
    const attachments = (...hrefs: (string | null)[]) =>
      doc({
        type: 'attachments',
        attrs: { links: hrefs.map((href) => ({ href, name: 'a.pdf' })) },
      });
    const own = '/moderation/api/v1/attachments/5973b006';
    const absolute = `${window.location.origin}${own}`;

    // `download` is ignored on another site: it would open in the admin frame
    expect(
      sanitizeContent(
        attachments(own, absolute, 'https://www.example.org/a', '//evil.org/a'),
      ),
    ).toEqual(attachments(own, absolute, null, null));
  });
});
