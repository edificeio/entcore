import { useEffect, useId } from 'react';

import { IconDownload, IconPaperclip } from '@edifice.io/react/icons';
import Box from '@mui/material/Box';
import Divider from '@mui/material/Divider';
import Stack from '@mui/material/Stack';
import Tooltip from '@mui/material/Tooltip';

import { useI18n } from '~/hooks/useI18n';
import { type CaseAttachment } from '~/models';
import { moderationService } from '~/services/api';
import {
  EDIFICE_CONTENT_PROPS,
  EDIFICE_CONTENT_RESET,
} from '../rich-content/edificeContentProps';
import { type ContentRendererProps } from '../types';

/** Size of the paperclip and download icons in the Edifice attachments. */
const PAPERCLIP_SIZE = 22;
const DOWNLOAD_SIZE = 20;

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
 * its body. Its markup is that of the Edifice attachments node, and takes the same
 * CSS: both blocks look the same.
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

  const hasAttachments = attachments.length > 0;

  // Usually there already, loaded with the editor. Not when the raw copy stands
  // in for the body. Without it, the files are still listed, only unstyled
  useEffect(() => {
    if (!hasAttachments) return;
    import('@edifice.io/bootstrap/dist/index.css').catch(() => {});
  }, [hasAttachments]);

  if (!hasAttachments) return null;

  return (
    <Stack spacing={4}>
      {/* Sets the files apart from the content above */}
      <Divider />
      <Box
        component="section"
        aria-labelledby={titleId}
        data-testid="reports-content-attachments"
        {...EDIFICE_CONTENT_PROPS}
        sx={{ '&.edifice-content': EDIFICE_CONTENT_RESET }}
      >
        <div className="node-attachments">
          {/* Inline styles of the Edifice node, in px */}
          <Box sx={{ p: '12px', borderRadius: '8px', bgcolor: '#F2F2F2' }}>
            <Box
              component="h3"
              id={titleId}
              className="m-12 mt-0"
              // Looks like the text it is in the Edifice node
              sx={{ '&&&': { font: 'inherit', color: 'inherit' } }}
            >
              {t('reports.detail.content.attachments.title')}
            </Box>
            {/* role: Safari drops the list semantics with list-style none */}
            <ul role="list" className="grid list-unstyled m-0">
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
                    <li className="g-col-6">
                      <div className="attachment px-12 py-8">
                        <div className="filename text-truncate d-flex align-items-center gap-8">
                          <IconPaperclip
                            aria-hidden
                            width={PAPERCLIP_SIZE}
                            height={PAPERCLIP_SIZE}
                          />
                          <div className="filename text-truncate">{name}</div>
                        </div>
                        {/* Without link, the file is still named: the moderator must know it */}
                        {url && (
                          <div className="options ps-12">
                            <a
                              className="btn btn-icon btn-sm btn-ghost-tertiary"
                              href={url}
                              download
                              aria-label={label}
                              data-testid="reports-content-attachment-download"
                            >
                              <span>
                                <IconDownload
                                  aria-hidden
                                  width={DOWNLOAD_SIZE}
                                  height={DOWNLOAD_SIZE}
                                />
                              </span>
                            </a>
                          </div>
                        )}
                      </div>
                    </li>
                  </Tooltip>
                );
              })}
            </ul>
          </Box>
        </div>
      </Box>
    </Stack>
  );
};
