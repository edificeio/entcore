import { mockCurrentUserPreview, mockFullMessage } from '~/mocks';
import { render, screen } from '~/mocks/setup';
import { Message as MessageData } from '~/models';
import { Message } from './Message';

const mocks = vi.hoisted(() => ({
  useEdificeClient: vi.fn(),
}));

vi.mock('@edifice.io/react', async () => {
  const actual =
    await vi.importActual<typeof import('@edifice.io/react')>(
      '@edifice.io/react',
    );
  return { ...actual, useEdificeClient: mocks.useEdificeClient };
});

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

const receivedMessage = mockFullMessage;
const sentMessage: MessageData = {
  ...mockFullMessage,
  from: mockCurrentUserPreview,
};

describe('Message', () => {
  beforeEach(() => {
    mocks.useEdificeClient.mockReturnValue({
      user: { userId: mockCurrentUserPreview.id },
    });
  });

  it('shows the reported banner on a received message', () => {
    render(<Message message={receivedMessage} />);

    expect(screen.getByTestId('reported-message-banner')).toBeInTheDocument();
  });

  it('does not show the reported banner on a message sent by the user', () => {
    render(<Message message={sentMessage} />);

    expect(
      screen.queryByTestId('reported-message-banner'),
    ).not.toBeInTheDocument();
  });

  it('does not show the reported banner when printing', () => {
    render(<Message message={receivedMessage} isPrint />);

    expect(
      screen.queryByTestId('reported-message-banner'),
    ).not.toBeInTheDocument();
  });
});
