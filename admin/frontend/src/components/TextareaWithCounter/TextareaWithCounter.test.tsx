import { useState } from 'react';
import { describe, expect, it } from 'vitest';

import { fireEvent, render, screen } from '~/mocks/setup';
import { TextareaWithCounter } from './TextareaWithCounter';

const Harness = ({ maxLength }: { maxLength: number }) => {
  const [value, setValue] = useState('');
  return (
    <TextareaWithCounter
      label="Note"
      helperText="Aide"
      value={value}
      onChange={setValue}
      maxLength={maxLength}
    />
  );
};

describe('TextareaWithCounter', () => {
  it('shows the help text and counts typed characters against the limit', async () => {
    render(<Harness maxLength={10} />);

    const field = await screen.findByRole('textbox', { name: 'Note' });
    expect(screen.getByText('Aide')).toBeVisible();
    expect(screen.getByTestId('textarea-with-counter-count')).toHaveTextContent(
      '0 / 10',
    );

    fireEvent.change(field, { target: { value: 'Bonjour' } });

    expect(field).toHaveValue('Bonjour');
    expect(screen.getByTestId('textarea-with-counter-count')).toHaveTextContent(
      '7 / 10',
    );
  });

  it('stops typing at the given limit', async () => {
    render(<Harness maxLength={250} />);

    expect(
      await screen.findByRole('textbox', { name: 'Note' }),
    ).toHaveAttribute('maxlength', '250');
  });

  it('keeps the input slot props of the caller, even given as a function', async () => {
    render(
      <TextareaWithCounter
        label="Note"
        value=""
        onChange={() => {}}
        maxLength={250}
        slotProps={{ htmlInput: () => ({ 'data-testid': 'note-input' }) }}
      />,
    );

    const field = await screen.findByTestId('note-input');
    expect(field).toHaveAttribute('maxlength', '250');
  });
});
