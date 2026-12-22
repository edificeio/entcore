import { renderHook } from '@testing-library/react';
import { mockCurrentUserPreview, mockFullMessage } from '~/mocks';
import { Message } from '~/models';
import { useMessageReport } from './useMessageReport';

const mocks = vi.hoisted(() => ({
  useEdificeClient: vi.fn(),
  useHasReported: vi.fn(),
  useReportModal: vi.fn(),
  openReport: vi.fn(),
}));

vi.mock('@edifice.io/react', async () => {
  const actual =
    await vi.importActual<typeof import('@edifice.io/react')>(
      '@edifice.io/react',
    );
  return { ...actual, useEdificeClient: mocks.useEdificeClient };
});

vi.mock('@edifice.io/react/moderation', () => ({
  useHasReported: mocks.useHasReported,
  useReportModal: mocks.useReportModal,
}));

const PATH = `/conversation/messages/${mockFullMessage.id}`;
const CREATED_AT = '2026-09-28T12:02:00.000Z';

const mockReported = (content?: object) =>
  mocks.useHasReported.mockReturnValue({
    data: content ? new Map([[PATH, content]]) : undefined,
  });

const renderMessageReport = (message: Message = mockFullMessage) =>
  renderHook(() => useMessageReport(message)).result.current;

describe('useMessageReport', () => {
  beforeEach(() => {
    mocks.useEdificeClient.mockReturnValue({
      user: { userId: mockCurrentUserPreview.id },
    });
    mocks.useReportModal.mockReturnValue({
      openReport: mocks.openReport,
      canReport: true,
    });
    mockReported();
  });

  afterEach(() => {
    vi.clearAllMocks();
  });

  it('checks a received message', () => {
    expect(renderMessageReport().canReportMessage).toBe(true);
    expect(mocks.useHasReported).toHaveBeenCalledWith({
      module: 'conversation',
      paths: [PATH],
    });
  });

  it.each<[string, Message, boolean]>([
    [
      'sent by the user',
      { ...mockFullMessage, from: mockCurrentUserPreview },
      true,
    ],
    ['still a draft', { ...mockFullMessage, state: 'DRAFT' }, true],
    ['received without the right to report', mockFullMessage, false],
  ])('does not check a message %s', (_, message, canReport) => {
    mocks.useReportModal.mockReturnValue({
      openReport: mocks.openReport,
      canReport,
    });

    expect(renderMessageReport(message).canReportMessage).toBe(false);
    expect(mocks.useHasReported).toHaveBeenCalledWith({
      module: 'conversation',
      paths: [],
    });
  });

  it('gives the report of an already reported message', () => {
    mockReported({ exists: true, reason: 'HATRED', createdAt: CREATED_AT });

    const { isAlreadyReported, report } = renderMessageReport();
    expect(isAlreadyReported).toBe(true);
    expect(report).toEqual({ reason: 'HATRED', createdAt: CREATED_AT });
  });

  it.each([
    [
      'the message is not reported',
      { exists: false, reason: null, createdAt: null },
    ],
    ['there is no answer', undefined],
  ])('gives no report when %s', (_, content) => {
    mockReported(content);

    const { isAlreadyReported, report } = renderMessageReport();
    expect(isAlreadyReported).toBe(false);
    expect(report).toBeUndefined();
  });

  it('opens the report modal on the same path as the check', () => {
    renderMessageReport().openMessageReport();

    expect(mocks.openReport).toHaveBeenCalledWith({
      module: 'conversation',
      path: PATH,
      author: mockFullMessage.from?.displayName,
    });
  });
});
