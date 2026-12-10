import { lazy, Suspense } from 'react';

import { useDirectory } from '@edifice.io/react';
import { EditorSkeleton } from '@edifice.io/react/editor';
import Avatar from '@mui/material/Avatar';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';

import { useI18n } from '~/hooks/useI18n';
import { RawContent } from '../RawContent';
import { type ContentRendererProps } from '../types';
import { isConversationBody, recipientNames } from './types';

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
  const { getAvatarURL } = useDirectory();
  const body = reportCase.body;

  // Unexpected shape: still show what was copied
  if (!isConversationBody(body)) {
    return <RawContent reportCase={reportCase} />;
  }

  const { from } = body.metadata;
  const senderId = from?.id ?? reportCase.authorId;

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
        {reportCase.title}
      </Typography>

      <Stack direction="row" spacing={3} sx={{ alignItems: 'flex-start' }}>
        <Avatar
          src={getAvatarURL(senderId, 'user')}
          alt=""
          sx={{ width: AVATAR_SIZE, height: AVATAR_SIZE }}
        />
        <Stack spacing={0.5} sx={{ minWidth: 0 }}>
          <Typography variant="body1" data-testid="reports-content-sender">
            {/* The copy may lack the sender name: the case knows its author */}
            {from?.displayName || reportCase.authorDisplayName}
          </Typography>
          {RECIPIENT_FIELDS.map((field) => {
            const names = recipientNames(body.metadata[field]);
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

      <Suspense fallback={<EditorSkeleton mode="read" variant="ghost" />}>
        <ConversationBody content={body.body} />
      </Suspense>
    </Stack>
  );
};
