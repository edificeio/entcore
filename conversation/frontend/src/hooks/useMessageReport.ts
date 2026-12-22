import { useEdificeClient } from '@edifice.io/react';
import { useHasReported, useReportModal } from '@edifice.io/react/moderation';
import { Message } from '~/models';
import { getMessageReportPath } from '~/services';

/**
 * Everything about reporting a message to the moderation: whether the current
 * user can report it, whether they already did, and how to do it.
 */
export function useMessageReport(message: Message) {
  const { user } = useEdificeClient();
  const { openReport, canReport } = useReportModal();

  // Only a received message can be reported (absence replies included),
  // wherever it is stored, trash included.
  const canReportMessage =
    canReport && message.state !== 'DRAFT' && message.from?.id !== user?.userId;

  const path = getMessageReportPath(message.id);
  const { data: reported } = useHasReported({
    module: 'conversation',
    paths: canReportMessage ? [path] : [],
  });
  const content = reported?.get(path);

  // The pending report of the current user, if any
  const report =
    content?.exists && content.createdAt
      ? { createdAt: content.createdAt, reason: content.reason }
      : undefined;

  const openMessageReport = () =>
    openReport({
      module: 'conversation',
      path,
      author: message.from?.displayName,
    });

  return {
    canReportMessage,
    // A message can be reported only once by the same user
    isAlreadyReported: content?.exists === true,
    report,
    openMessageReport,
  };
}
