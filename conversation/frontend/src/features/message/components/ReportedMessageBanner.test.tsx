import { mockFullMessage } from '~/mocks';
import { render, screen } from '~/mocks/setup';
import { ReportedMessageBanner } from './ReportedMessageBanner';

const mocks = vi.hoisted(() => ({
  useMessageReport: vi.fn(),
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

vi.mock('~/hooks/useMessageReport', () => ({
  useMessageReport: mocks.useMessageReport,
}));

vi.mock('~/hooks/useI18n', () => ({
  useI18n: () => ({ t: mocks.t, common_t: mocks.common_t }),
}));

const mockReport = (report?: object) =>
  mocks.useMessageReport.mockReturnValue({ report });

describe('ReportedMessageBanner', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('shows the date and the reason of the report', () => {
    mockReport({
      reason: 'HATRED',
      createdAt: '2026-09-28T12:02:00.000Z',
    });
    render(<ReportedMessageBanner message={mockFullMessage} />);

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
    mockReport({
      reason: null,
      createdAt: '2026-09-28T12:02:00.000Z',
    });
    render(<ReportedMessageBanner message={mockFullMessage} />);

    expect(
      screen.getByText('conversation.message.reported.pending'),
    ).toBeInTheDocument();
    expect(
      screen.queryByText('conversation.message.reported.reason'),
    ).not.toBeInTheDocument();
    expect(mocks.common_t).not.toHaveBeenCalled();
  });

  it('shows nothing when there is no report', () => {
    mockReport();
    render(<ReportedMessageBanner message={mockFullMessage} />);

    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });
});
