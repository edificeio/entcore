import { render, screen } from '~/mocks/setup';
import { ReportedMessageBanner } from './ReportedMessageBanner';

const mocks = vi.hoisted(() => ({
  useHasReported: vi.fn(),
}));

vi.mock('@edifice.io/react/moderation', () => ({
  useHasReported: mocks.useHasReported,
}));

const MESSAGE_ID = 'fd7e5930';
const PATH = `/conversation/messages/${MESSAGE_ID}`;

const mockReported = (report?: object) =>
  mocks.useHasReported.mockReturnValue({
    data: report ? new Map([[PATH, report]]) : undefined,
  });

describe('ReportedMessageBanner', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('asks whether the current user reported this message', () => {
    mockReported();
    render(<ReportedMessageBanner messageId={MESSAGE_ID} />);

    expect(mocks.useHasReported).toHaveBeenCalledWith({
      module: 'conversation',
      paths: [PATH],
    });
  });

  it('shows the date and the reason of the report', () => {
    mockReported({
      exists: true,
      reason: 'HATRED',
      createdAt: '2026-09-28T12:02:00.000Z',
    });
    render(<ReportedMessageBanner messageId={MESSAGE_ID} />);

    expect(screen.getByRole('alert')).toBeInTheDocument();
    expect(
      screen.getByText('conversation.message.reported.pending'),
    ).toBeInTheDocument();
    expect(
      screen.getByText('conversation.message.reported.reason'),
    ).toBeInTheDocument();
  });

  it('shows nothing when the message is not reported', () => {
    mockReported({ exists: false, reason: null, createdAt: null });
    render(<ReportedMessageBanner messageId={MESSAGE_ID} />);

    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('shows nothing while there is no answer', () => {
    mockReported();
    render(<ReportedMessageBanner messageId={MESSAGE_ID} />);

    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });
});
