import { render, screen } from '~/mocks/setup';
import { ReportedMessageBanner } from './ReportedMessageBanner';

const mocks = vi.hoisted(() => ({
  useHasReported: vi.fn(),
  t: vi.fn((key: string) => key),
  common_t: vi.fn((key: string) => `common:${key}`),
  formatRawDateTime: vi.fn(() => '28/09/2026 14:02'),
}));

vi.mock('@edifice.io/react', async () => {
  const actual =
    await vi.importActual<typeof import('@edifice.io/react')>(
      '@edifice.io/react',
    );
  return {
    ...actual,
    useDate: () => ({ formatRawDateTime: mocks.formatRawDateTime }),
  };
});

vi.mock('@edifice.io/react/moderation', () => ({
  useHasReported: mocks.useHasReported,
}));

vi.mock('~/hooks/useI18n', () => ({
  useI18n: () => ({ t: mocks.t, common_t: mocks.common_t }),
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
    expect(mocks.formatRawDateTime).toHaveBeenCalledWith(
      '2026-09-28T12:02:00.000Z',
    );
    expect(mocks.t).toHaveBeenCalledWith(
      'conversation.message.reported.pending',
      { date: '28/09/2026 14:02' },
    );
    expect(mocks.common_t).toHaveBeenCalledWith(
      'moderation.report.reason.HATRED',
    );
    expect(mocks.t).toHaveBeenCalledWith(
      'conversation.message.reported.reason',
      {
        reason: 'common:moderation.report.reason.HATRED',
      },
    );
    expect(
      screen.getByText('conversation.message.reported.pending'),
    ).toBeInTheDocument();
    expect(
      screen.getByText('conversation.message.reported.reason'),
    ).toBeInTheDocument();
  });

  it('shows only the date when the report has no reason', () => {
    mockReported({
      exists: true,
      reason: null,
      createdAt: '2026-09-28T12:02:00.000Z',
    });
    render(<ReportedMessageBanner messageId={MESSAGE_ID} />);

    expect(
      screen.getByText('conversation.message.reported.pending'),
    ).toBeInTheDocument();
    expect(
      screen.queryByText('conversation.message.reported.reason'),
    ).not.toBeInTheDocument();
    expect(mocks.common_t).not.toHaveBeenCalled();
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
