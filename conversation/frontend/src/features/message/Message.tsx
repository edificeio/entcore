import clsx from 'clsx';
import { MessageActionDropdown } from '~/components/MessageActionDropdown/MessageActionDropdown';
import { MessageBody } from '~/components/MessageBody';
import { MessageHeader } from '~/features/message/components/MessageHeader';
import { Message as MessageData } from '~/models';
import { MessageNavigation } from './components/MessageNavigation';
import { ReportedMessageBanner } from './components/ReportedMessageBanner';
import { Alert, useEdificeClient } from '@edifice.io/react';
import { useI18n } from '~/hooks/useI18n';

export interface MessageProps {
  message: MessageData;
  isPrint?: boolean;
}

export function Message({ message, isPrint }: MessageProps) {
  const className = clsx('d-flex flex-column gap-16', { 'my-16': isPrint });
  const { user } = useEdificeClient();
  const { t } = useI18n();

  return (
    <article className={className}>
      {!isPrint && <MessageNavigation message={message} />}
      <div className="d-flex flex-column gap-16 p-16 ps-lg-24 pt-0">
        {/* One cannot report one's own message: no need to ask */}
        {!isPrint && message.from?.id !== user?.userId && (
          <ReportedMessageBanner messageId={message.id} />
        )}
        <MessageHeader message={message} />
        <div className="ms-lg-48">
          <MessageBody message={message} editMode={false} isPrint={isPrint} />
        </div>
        {!isPrint && (
          <footer className="d-print-none d-flex justify-content-end gap-12 pt-24 border-top ">
            {message.noReply && (
              <Alert type="warning" className="flex-grow-1">
                {message.from?.id === user?.userId
                  ? t('noReply.enabled.warning.sender')
                  : t('noReply.enabled.warning.recipient')}
              </Alert>
            )}

            <MessageActionDropdown
              message={message}
              actions={['reply', 'replyall', 'transfer']}
              className="gap-12"
            />
          </footer>
        )}
      </div>
    </article>
  );
}
