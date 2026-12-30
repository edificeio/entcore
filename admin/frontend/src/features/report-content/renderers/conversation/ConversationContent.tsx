import { lazy } from 'react';

import { useDate } from '@edifice.io/react';
import Box from '@mui/material/Box';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';

import { UserAvatar, UserName } from '~/components/UserIdentity';
import { useI18n } from '~/hooks/useI18n';
import { useUserAccount } from '~/hooks/useUserAccount';
import { ContentAttachments } from '../attachments';
import { UnformattedContent } from '../RawContent';
import { RichContent } from '../rich-content';
import { type ContentRendererProps } from '../types';
import { isConversationBody, messageMetadata, recipientNames } from './types';

const ConversationBody = lazy(() => import('./ConversationBody'));

/** Figma "title/M" text style of the subject. */
const SUBJECT_FONT_SIZE = 22;
const SUBJECT_LINE_HEIGHT = '28px';

/** Size of the sender avatar in Figma. */
const AVATAR_SIZE = 80;

/** Recipient lines, shown only when they list someone. */
const RECIPIENT_FIELDS = ['to', 'cc', 'cci'] as const;

/** Copy of a reported message of the conversation module. */
export const ConversationContent = ({ reportCase }: ContentRendererProps) => {
  const { t } = useI18n();
  const { formatLongDateTime } = useDate();
  const body = reportCase.body;
  const isMessage = isConversationBody(body);
  const metadata = isMessage ? messageMetadata(body) : {};
  const { from } = metadata;
  // The copy may lack the sender: the case knows its author.
  // A deleted sender is copied with an empty id.
  const senderId = from?.id || reportCase.authorId;
  const senderName = from?.displayName || reportCase.authorDisplayName;
  const senderAccount = useUserAccount({
    userId: senderId,
    displayName: senderName,
    enabled: isMessage,
  });

  // Unexpected shape: still show what was copied
  if (!isMessage) {
    return (
      <Stack spacing={4}>
        <UnformattedContent value={body} />
        <ContentAttachments reportCase={reportCase} includeEmbedded />
      </Stack>
    );
  }

  // UTC in the copy, shown in the local time of the moderator. Copies made
  // before the field existed have none: the date is then left out.
  const sendingDate =
    typeof metadata.sendingDate === 'string' ? metadata.sendingDate : '';
  const sentAt = sendingDate ? formatLongDateTime(sendingDate) : '';

  return (
    <Stack spacing={4}>
      <Typography
        component="h2"
        variant="h5"
        data-testid="reports-content-subject"
        sx={(theme) => ({
          fontSize: SUBJECT_FONT_SIZE,
          lineHeight: SUBJECT_LINE_HEIGHT,
          fontWeight: theme.typography.fontWeightBold,
        })}
      >
        {reportCase.title || t('reports.detail.content.conversation.noSubject')}
      </Typography>

      <Stack direction="row" spacing={3} sx={{ alignItems: 'flex-start' }}>
        <UserAvatar
          account={senderAccount}
          userId={senderId}
          size={AVATAR_SIZE}
          data-testid="reports-content-sender-avatar"
        />
        <Stack spacing={0.5} sx={{ minWidth: 0, flex: 1 }}>
          <Box
            sx={{
              display: 'flex',
              flexWrap: 'wrap',
              justifyContent: 'space-between',
              columnGap: 2,
            }}
          >
            <Typography variant="body1" data-testid="reports-content-sender">
              <UserName
                account={senderAccount}
                displayName={senderName}
                fallback={t(
                  'reports.detail.content.conversation.unknownSender',
                )}
              />
            </Typography>
            {sentAt ? (
              <Typography
                component="time"
                variant="body1"
                dateTime={sendingDate}
                data-testid="reports-content-sending-date"
                sx={{ whiteSpace: 'nowrap' }}
              >
                {sentAt}
              </Typography>
            ) : null}
          </Box>
          {RECIPIENT_FIELDS.map((field) => {
            const names = recipientNames(metadata[field]);
            return names.length > 0 ? (
              <Typography
                key={field}
                variant="body1"
                data-testid={`reports-content-${field}`}
              >
                {t(`reports.detail.content.conversation.${field}`, {
                  names: names.join(', '),
                })}
              </Typography>
            ) : null;
          })}
        </Stack>
      </Stack>

      <RichContent content={body.body} Body={ConversationBody} />

      <ContentAttachments reportCase={reportCase} />
    </Stack>
  );
};
