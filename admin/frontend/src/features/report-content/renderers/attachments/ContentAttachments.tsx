import { useId } from 'react';

import { IconDownload, IconPaperclip } from '@edifice.io/react/icons';
import Box from '@mui/material/Box';
import Divider from '@mui/material/Divider';
import IconButton from '@mui/material/IconButton';
import Stack from '@mui/material/Stack';
import Tooltip from '@mui/material/Tooltip';

import { useI18n } from '~/hooks/useI18n';
import { type CaseAttachment } from '~/models';
import { moderationService } from '~/services/api';
import { type ContentRendererProps } from '../types';
import { attachmentStyles } from './attachmentStyles';

const UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;

interface ContentAttachmentsProps extends ContentRendererProps {
  /**
   * Also list the files embedded in the body. Only for a body which is not
   * rendered: otherwise `RichContent` already shows them.
   */
  includeEmbedded?: boolean;
}

/** Attachments to list, among those of the copy. */
const listedAttachments = (
  attachments: unknown,
  includeEmbedded: boolean,
): CaseAttachment[] =>
  Array.isArray(attachments)
    ? attachments.filter(
        (attachment) =>
          attachment?.embedded === false ||
          (includeEmbedded && attachment?.embedded === true),
      )
    : [];

/** Name of a file; the copy is not typed at runtime, its id stands in for it. */
const displayName = ({ id, filename }: CaseAttachment): string =>
  typeof filename === 'string' && filename.trim() !== ''
    ? filename
    : String(id ?? '');

/** URL of a copied file, `undefined` when its id is not one of a stored file. */
const downloadUrl = (caseId: string, fileId: string): string | undefined =>
  UUID.test(fileId)
    ? moderationService.attachmentUrl(caseId, fileId)
    : undefined;

/**
 * Files attached to a reported content, by default apart from those embedded in
 * its body.
 * Renders nothing without such file (older cases have no attachment list).
 */
export const ContentAttachments = ({
  reportCase,
  includeEmbedded = false,
}: ContentAttachmentsProps) => {
  const { t } = useI18n();
  const titleId = useId();
  const attachments = listedAttachments(
    reportCase.attachments,
    includeEmbedded,
  );

  if (attachments.length === 0) return null;

  return (
    <Stack spacing={4}>
      {/* Sets the files apart from the content above */}
      <Divider />
      <Box
        component="section"
        aria-labelledby={titleId}
        data-testid="reports-content-attachments"
        sx={attachmentStyles.frame}
      >
        <Box component="h3" id={titleId} sx={attachmentStyles.title}>
          {t('reports.detail.content.attachments.title')}
        </Box>
        {/* role: Safari drops the list semantics with list-style none */}
        <Box component="ul" role="list" sx={attachmentStyles.list}>
          {attachments.map((attachment, index) => {
            const { id } = attachment;
            const name = displayName(attachment);
            const url = downloadUrl(reportCase.id, id);
            const label = t('reports.detail.content.attachments.download', {
              name,
            });
            return (
              // On the whole card: the full name of a cut one also shows when the
              // download button takes the keyboard focus. Not interactive: it may
              // cover the button of the next card
              <Tooltip
                key={`${id}-${index}`}
                title={name}
                describeChild
                disableInteractive
              >
                <Box component="li" sx={attachmentStyles.card}>
                  <Box sx={attachmentStyles.name}>
                    <Box
                      component={IconPaperclip}
                      aria-hidden
                      sx={attachmentStyles.icon}
                    />
                    <Box component="span" sx={attachmentStyles.nameText}>
                      {name}
                    </Box>
                  </Box>
                  {/* Without link, the file is still named: the moderator must know it */}
                  {url && (
                    <Box sx={attachmentStyles.actions}>
                      <IconButton
                        component="a"
                        href={url}
                        download
                        aria-label={label}
                        data-testid="reports-content-attachment-download"
                        sx={attachmentStyles.action}
                      >
                        <Box
                          component={IconDownload}
                          aria-hidden
                          sx={attachmentStyles.icon}
                        />
                      </IconButton>
                    </Box>
                  )}
                </Box>
              </Tooltip>
            );
          })}
        </Box>
      </Box>
    </Stack>
  );
};
