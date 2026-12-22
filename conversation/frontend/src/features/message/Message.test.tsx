import { mockFullMessage } from '~/mocks';
import { render, screen } from '~/mocks/setup';
import { Message } from './Message';

// Only the banner display rule is under test here
vi.mock('./components/MessageNavigation', () => ({
  MessageNavigation: () => null,
}));
vi.mock('~/features/message/components/MessageHeader', () => ({
  MessageHeader: () => null,
}));
vi.mock('~/components/MessageBody', () => ({ MessageBody: () => null }));
vi.mock('~/components/MessageActionDropdown/MessageActionDropdown', () => ({
  MessageActionDropdown: () => null,
}));
vi.mock('./components/ReportedMessageBanner', () => ({
  ReportedMessageBanner: () => <div data-testid="reported-message-banner" />,
}));

describe('Message', () => {
  it('shows the reported banner', () => {
    render(<Message message={mockFullMessage} />);

    expect(screen.getByTestId('reported-message-banner')).toBeInTheDocument();
  });

  it('does not show the reported banner when printing', () => {
    render(<Message message={mockFullMessage} isPrint />);

    expect(
      screen.queryByTestId('reported-message-banner'),
    ).not.toBeInTheDocument();
  });
});
