import { useDate } from '@edifice.io/react';
import Alert from '@mui/material/Alert';
import AlertTitle from '@mui/material/AlertTitle';
import Box from '@mui/material/Box';
import Paper from '@mui/material/Paper';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';

import { MODULE_ICONS } from '~/components/ReportCaseCard';
import { useI18n } from '~/hooks/useI18n';
import { type Case } from '~/models';
import { CONTENT_RENDERERS, RawContent } from './renderers';

/** Figma material/colors orange/500, background of the application badge. */
const MODULE_BADGE_COLOR = '#FF9800';
/** Size of the application badge in Figma. */
const MODULE_BADGE_SIZE = 40;
/** Figma shadow of the copy card ("Default" effect). */
const COPY_CARD_SHADOW = '0px 2px 3px rgba(0, 0, 0, 0.2)';

/** Whether the case holds no copy (copy failed, not done yet, old case). */
const isMissingCopy = (body: unknown): boolean =>
  body === null ||
  body === undefined ||
  body === '' ||
  (typeof body === 'object' && Object.keys(body).length === 0);

export interface ReportContentProps {
  reportCase: Case;
}

/** Copy of the reported content, as it was when it was first reported. */
export function ReportContent({ reportCase }: ReportContentProps) {
  const { t, common_t } = useI18n();
  const { formatDate } = useDate();
  const Icon = MODULE_ICONS[reportCase.module];
  const Renderer = CONTENT_RENDERERS[reportCase.module] ?? RawContent;
  // Same parser as the display: empty when the date cannot be read
  const savedDate = formatDate(reportCase.createdAt, 'DD/MM/YYYY');

  return (
    <Stack spacing={3}>
      <Alert
        severity="info"
        variant="outlined"
        // Static information, not an alert: must not be announced on each opening
        role="note"
        data-testid="reports-content-notice"
      >
        <AlertTitle>{t('reports.detail.content.notice.title')}</AlertTitle>
        {t('reports.detail.content.notice.text')}
      </Alert>

      <Paper
        variant="outlined"
        data-testid="reports-content-card"
        sx={{ p: 2, boxShadow: COPY_CARD_SHADOW }}
      >
        <Stack spacing={2}>
          <Stack
            direction="row"
            spacing={2}
            sx={{ alignItems: 'center', p: 2 }}
          >
            {Icon && (
              <Box
                aria-hidden
                sx={{
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  width: MODULE_BADGE_SIZE,
                  height: MODULE_BADGE_SIZE,
                  borderRadius: '50%',
                  bgcolor: MODULE_BADGE_COLOR,
                  color: 'common.white',
                  flexShrink: 0,
                }}
              >
                <Icon width={20} height={20} />
              </Box>
            )}
            {/* Application names live in the platform common i18n bundle */}
            <Typography variant="body1" data-testid="reports-content-module">
              {common_t(reportCase.module)}
            </Typography>
          </Stack>

          {isMissingCopy(reportCase.body) ? (
            <Typography
              variant="body1"
              data-testid="reports-content-unavailable"
              sx={{ px: 2, pb: 2 }}
            >
              {t('reports.detail.content.unavailable')}
            </Typography>
          ) : (
            <Renderer reportCase={reportCase} />
          )}
        </Stack>
      </Paper>

      {/* An invalid date would read "Copie enregistrée le  à " */}
      {savedDate && (
        <Typography variant="body1" data-testid="reports-content-saved-at">
          {t('reports.detail.content.savedAt', {
            date: savedDate,
            time: formatDate(reportCase.createdAt, 'HH:mm'),
          })}
        </Typography>
      )}
    </Stack>
  );
}
