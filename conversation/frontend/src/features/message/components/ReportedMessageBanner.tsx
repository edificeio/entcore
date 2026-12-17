import { Alert, useDate } from '@edifice.io/react';
import { useHasReported } from '@edifice.io/react/moderation';
import { useI18n } from '~/hooks/useI18n';
import './ReportedMessageBanner.css';

export interface ReportedMessageBannerProps {
  messageId: string;
}

/**
 * Reminds the current user that they already reported this message and that
 * the report is still pending. Renders nothing otherwise.
 */
export function ReportedMessageBanner({
  messageId,
}: ReportedMessageBannerProps) {
  const { t, common_t } = useI18n();
  const { formatRawDateTime } = useDate();

  // Same path as the one given to the report modal
  const path = `/conversation/messages/${messageId}`;
  const { data: reported } = useHasReported({
    module: 'conversation',
    paths: [path],
  });
  const report = reported?.get(path);

  if (!report?.exists || !report.createdAt) return null;

  return (
    <Alert type="warning" className="reported-message-banner">
      <p className="reported-message-banner__text">
        {t('conversation.message.reported.pending', {
          date: formatRawDateTime(report.createdAt),
        })}
      </p>
      {report.reason && (
        <p className="reported-message-banner__text">
          {t('conversation.message.reported.reason', {
            reason: common_t(`moderation.report.reason.${report.reason}`),
          })}
        </p>
      )}
    </Alert>
  );
}
