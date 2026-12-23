import { afterEach, describe, expect, it, vi } from 'vitest';

import { fireEvent, render, screen, within } from '~/mocks/setup';
import { type Case, type CaseAttachment } from '~/models';
import { ContentAttachments } from './ContentAttachments';

const CASE_ID = 'a81bc81b-dead-4e5d-abff-90865d1e13b1';
const FILE_ID = '5973b006-1c2d-4e3f-8a9b-0c1d2e3f4a5b';

const buildAttachment = (
  overrides: Partial<CaseAttachment> = {},
): CaseAttachment => ({
  id: FILE_ID,
  filename: 'sortie.pdf',
  contentType: 'application/pdf',
  embedded: false,
  ...overrides,
});

const renderAttachments = (attachments?: unknown, includeEmbedded = false) =>
  render(
    <>
      <ContentAttachments
        reportCase={{ id: CASE_ID, attachments } as unknown as Case}
        includeEmbedded={includeEmbedded}
      />
      <div data-testid="rendered" />
    </>,
  );

describe('ContentAttachments', () => {
  it('links each attachment to its copy in the case', async () => {
    renderAttachments([buildAttachment()]);

    const link = await screen.findByRole('link', {
      name: 'Télécharger sortie.pdf',
    });
    expect(link).toHaveAttribute(
      'href',
      `/moderation/api/v1/attachments/${CASE_ID}/${FILE_ID}`,
    );
    expect(link).toHaveAttribute('download');
    expect(screen.getByRole('separator')).toBeInTheDocument();
    expect(
      screen.getByRole('heading', { name: 'Pièces jointes' }),
    ).toBeVisible();
  });

  it('leaves out the embedded attachments, shown in the body', async () => {
    renderAttachments([
      buildAttachment(),
      buildAttachment({ filename: 'image.png', embedded: true }),
    ]);

    const block = await screen.findByTestId('reports-content-attachments');
    expect(within(block).getAllByRole('listitem')).toHaveLength(1);
    expect(screen.queryByText('image.png')).not.toBeInTheDocument();
  });

  it('lists the embedded attachments too when the body is not shown', async () => {
    renderAttachments(
      [
        buildAttachment(),
        buildAttachment({ filename: 'image.png', embedded: true }),
        null,
        {},
      ],
      true,
    );

    expect(
      await screen.findByRole('link', { name: 'Télécharger image.png' }),
    ).toBeInTheDocument();
    expect(screen.getAllByRole('listitem')).toHaveLength(2);
  });

  it('shows the full name when the download button takes the focus', async () => {
    renderAttachments([buildAttachment()]);
    const link = await screen.findByRole('link');

    // The tooltip only follows a keyboard focus, which jsdom does not support
    vi.spyOn(link, 'matches').mockImplementation((s) => s === ':focus-visible');
    fireEvent.focus(link);

    expect(await screen.findByRole('tooltip')).toHaveTextContent('sortie.pdf');
  });

  it('keeps the special characters of the file name', async () => {
    renderAttachments([buildAttachment({ filename: "l'été & <co>.pdf" })]);

    expect(
      await screen.findByRole('link', { name: "Télécharger l'été & <co>.pdf" }),
    ).toBeInTheDocument();
  });

  it.each(['../../cases', '', undefined])(
    'names a file without link when its id is %j',
    async (id) => {
      renderAttachments([buildAttachment({ id: id as string })]);

      expect(await screen.findByText('sortie.pdf')).toBeVisible();
      expect(screen.queryByRole('link')).not.toBeInTheDocument();
    },
  );

  it.each([
    ['missing', undefined],
    ['null', null],
    ['blank', ' '],
    ['not a string', { name: 'sortie.pdf' }],
  ])('names a file by its id when its name is %s', async (_, filename) => {
    renderAttachments([buildAttachment({ filename: filename as string })]);

    expect(
      await screen.findByRole('link', { name: `Télécharger ${FILE_ID}` }),
    ).toBeInTheDocument();
    expect(screen.getByText(FILE_ID)).toBeVisible();
  });

  it('takes the look of the attachments embedded in the body', async () => {
    renderAttachments([buildAttachment()]);

    const block = await screen.findByTestId('reports-content-attachments');
    const scope = block.closest('.edifice-content');
    expect(scope).toHaveAttribute('data-product', 'neo');
    expect(
      within(block).getByRole('listitem').querySelector('.attachment'),
    ).toContainElement(screen.getByText('sortie.pdf'));
  });

  describe('when the Edifice CSS does not load', () => {
    afterEach(() => vi.doUnmock('@edifice.io/bootstrap/dist/index.css'));

    it('still lists the files with their link', async () => {
      const load = vi.fn(() => {
        throw new Error('chunk not found');
      });
      vi.doMock('@edifice.io/bootstrap/dist/index.css', load);

      renderAttachments([buildAttachment()]);

      expect(
        await screen.findByRole('link', { name: 'Télécharger sortie.pdf' }),
      ).toBeInTheDocument();
      // Vitest fails the run on an unhandled rejection
      await vi.waitFor(() => expect(load).toHaveBeenCalled());
      expect(screen.getByRole('listitem')).toBeInTheDocument();
    });
  });

  it.each([
    ['missing', undefined],
    ['null', null],
    ['not a list', 'oops'],
    ['empty', []],
    ['made of invalid items', [null, 'oops', {}]],
    ['all embedded', [buildAttachment({ embedded: true })]],
  ])('shows nothing when the attachments are %s', async (_, attachments) => {
    renderAttachments(attachments);

    // The providers render nothing at first: wait, or the absence proves nothing
    await screen.findByTestId('rendered');

    expect(
      screen.queryByTestId('reports-content-attachments'),
    ).not.toBeInTheDocument();
    expect(screen.queryByRole('separator')).not.toBeInTheDocument();
  });
});
