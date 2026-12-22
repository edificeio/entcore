import { Alert, useDate } from '@edifice.io/react';
import { useI18n } from '~/hooks/useI18n';
import { useMessageReport } from '~/hooks/useMessageReport';
import { Message } from '~/models';
import './ReportedMessageBanner.css';

export interface ReportedMessageBannerProps {
  message: Message;
}

/**
 * Reminds the current user that they already reported this message and that
 * the report is still pending. Renders nothing otherwise.
 */
export function ReportedMessageBanner({ message }: ReportedMessageBannerProps) {
  const { t, common_t } = useI18n();
  const { formatRawDateTime } = useDate();

  const { report } = useMessageReport(message);

  if (!report) return null;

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
