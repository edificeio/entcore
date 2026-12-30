import { describe, expect, it } from 'vitest';

import {
  render,
  screen,
  waitForElementToBeRemoved,
} from '~/mocks/setup';
import { CollapsibleCard } from './CollapsibleCard';

const renderCard = (
  props: { defaultExpanded?: boolean; testId?: string } = {},
) => (
  <CollapsibleCard
    header={<span>Titre</span>}
    expandLabel="Afficher"
    collapseLabel="Masquer"
    defaultExpanded={props.defaultExpanded}
    data-testid={props.testId}
  >
    <p>Contenu {props.testId}</p>
  </CollapsibleCard>
);

describe('CollapsibleCard', () => {
  it('is collapsed by default', async () => {
    render(renderCard());

    const toggle = await screen.findByRole('button', { name: 'Afficher' });
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    expect(screen.getByText('Titre')).toBeVisible();
    expect(screen.queryByText(/Contenu/)).not.toBeInTheDocument();
  });

  it('expands and collapses on click', async () => {
    render(renderCard());

    (await screen.findByRole('button', { name: 'Afficher' })).click();

    const toggle = await screen.findByRole('button', { name: 'Masquer' });
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    const panel = document.getElementById(
      toggle.getAttribute('aria-controls') ?? '',
    );
    expect(panel).toContainElement(screen.getByText(/Contenu/));

    toggle.click();
    await waitForElementToBeRemoved(() => screen.queryByText(/Contenu/));
    expect(screen.getByRole('button', { name: 'Afficher' })).toHaveAttribute(
      'aria-expanded',
      'false',
    );
  });

  it('uses a native button so Enter and Space work', async () => {
    render(renderCard());

    const toggle = await screen.findByRole('button', { name: 'Afficher' });
    expect(toggle.tagName).toBe('BUTTON');
    expect(toggle).toHaveAttribute('type', 'button');
  });

  it('describes its toggle with the header, so identical labels stay distinct', async () => {
    render(renderCard());

    expect(
      await screen.findByRole('button', { name: 'Afficher' }),
    ).toHaveAccessibleDescription('Titre');
  });

  it('uses the design outlined border colour', async () => {
    render(renderCard({ testId: 'card' }));

    // Figma common/black/_states/outlinedborder, darker than MUI's divider
    expect(await screen.findByTestId('card')).toHaveStyle({
      borderColor: 'rgba(0, 0, 0, 0.5)',
    });
  });

  it('opens with defaultExpanded', async () => {
    render(renderCard({ defaultExpanded: true }));

    expect(await screen.findByText(/Contenu/)).toBeVisible();
    expect(screen.getByRole('button', { name: 'Masquer' })).toHaveAttribute(
      'aria-expanded',
      'true',
    );
  });

  it('shows only the header without content', async () => {
    render(
      <CollapsibleCard
        header={<span>Titre</span>}
        expandLabel="Afficher"
        collapseLabel="Masquer"
        defaultExpanded
        data-testid="card"
      />,
    );

    expect(await screen.findByText('Titre')).toBeVisible();
    expect(screen.queryByRole('button')).not.toBeInTheDocument();
    expect(screen.queryByTestId('card-panel')).not.toBeInTheDocument();
  });

  it('keeps each card independent', async () => {
    render(
      <>
        {renderCard({ testId: 'a' })}
        {renderCard({ testId: 'b' })}
      </>,
    );

    (await screen.findByTestId('a-toggle')).click();

    expect(await screen.findByText('Contenu a')).toBeVisible();
    expect(screen.getByTestId('b-toggle')).toHaveAttribute(
      'aria-expanded',
      'false',
    );
    expect(screen.queryByText('Contenu b')).not.toBeInTheDocument();
  });
});
