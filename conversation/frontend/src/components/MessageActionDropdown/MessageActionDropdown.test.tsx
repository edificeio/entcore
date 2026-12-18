import { mockFullMessage } from '~/mocks';
import { render, screen } from '~/mocks/setup';
import { MessageActionDropdown } from './MessageActionDropdown';

const mocks = vi.hoisted(() => ({
  useHasReported: vi.fn(),
  openReport: vi.fn(),
}));

vi.mock('@edifice.io/react/moderation', () => ({
  useHasReported: mocks.useHasReported,
  useReportModal: () => ({ openReport: mocks.openReport, canReport: true }),
}));

const PATH = `/conversation/messages/${mockFullMessage.id}`;

const mockReported = (exists: boolean) =>
  mocks.useHasReported.mockReturnValue({
    data: new Map([
      [
        PATH,
        exists
          ? {
              exists: true,
              reason: 'HATRED',
              createdAt: '2026-09-28T12:02:00.000Z',
            }
          : { exists: false, reason: null, createdAt: null },
      ],
    ]),
  });

const openReportItem = async () => {
  const { user } = render(
    <MessageActionDropdown message={mockFullMessage} actions={['report']} />,
  );
  await user.click(screen.getByTestId('conversation-message-action-button'));
  return {
    user,
    item: screen.getByTestId('conversation-message-action-report'),
  };
};

describe('MessageActionDropdown report action', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('asks whether the current user already reported the message', async () => {
    mockReported(false);
    await openReportItem();

    expect(mocks.useHasReported).toHaveBeenCalledWith({
      module: 'conversation',
      paths: [PATH],
    });
  });

  it('opens the report modal when the message is not reported yet', async () => {
    mockReported(false);
    const { user, item } = await openReportItem();

    expect(item).not.toHaveAttribute('aria-disabled', 'true');
    await user.click(item);
    expect(mocks.openReport).toHaveBeenCalledWith(
      expect.objectContaining({ module: 'conversation', path: PATH }),
    );
  });

  it('disables the report action when the message is already reported', async () => {
    mockReported(true);
    const { user, item } = await openReportItem();

    expect(item).toHaveAttribute('aria-disabled', 'true');
    await user.click(item);
    expect(mocks.openReport).not.toHaveBeenCalled();
  });
});
