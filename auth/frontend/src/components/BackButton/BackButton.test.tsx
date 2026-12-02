import { fireEvent } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '~/mocks/setup';
import { BackButton } from '.';

describe('BackButton', () => {
  it('renders a button', () => {
    render(<BackButton onClick={vi.fn()} />);
    expect(screen.getByTestId('wayf-button-back')).toBeInTheDocument();
  });

  it('calls onClick when clicked', () => {
    const handleClick = vi.fn();
    render(<BackButton onClick={handleClick} />);
    fireEvent.click(screen.getByTestId('wayf-button-back'));
    expect(handleClick).toHaveBeenCalledTimes(1);
  });
});
