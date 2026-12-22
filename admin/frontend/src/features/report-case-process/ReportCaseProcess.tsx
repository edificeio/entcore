import Alert from '@mui/material/Alert';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import Grid from '@mui/material/Grid';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import visuallyHidden from '@mui/utils/visuallyHidden';
import { Navigate, Link as RouterLink } from 'react-router-dom';

import { ReportCaseCard } from '~/components/ReportCaseCard';
import { TextareaWithCounter } from '~/components/TextareaWithCounter';
import { useI18n } from '~/hooks/useI18n';
import { ConfirmDeleteDialog } from './ConfirmDeleteDialog';
import { DecisionOptions } from './DecisionOptions';
import { LeaveProcessDialog } from './LeaveProcessDialog';
import { processOptions } from './processOptions';
import { useReportCaseProcess } from './useReportCaseProcess';

/** Id of the "Décision" heading, which labels the radio group. */
const DECISION_TITLE_ID = 'report-case-process-decision-title';
/** Longest internal note the ticket allows; the decisions API does not check it. */
const NOTE_MAX_LENGTH = 250;

export interface ReportCaseProcessProps {
  caseId: string;
  /** Structure the case is moderated for. */
  structureId: string;
}

/**
 * Card of a reported case followed by the form that processes it: a decision,
 * an optional internal note, then cancel or submit.
 */
export function ReportCaseProcess({
  caseId,
  structureId,
}: ReportCaseProcessProps) {
  const { t } = useI18n();
  const {
    caseQuery,
    decision,
    setDecision,
    note,
    setNote,
    submit,
    confirmingDelete,
    confirmDelete,
    cancelDelete,
    isSubmitting,
    shouldRedirect,
    detailHref,
    blocker,
  } = useReportCaseProcess({ caseId, structureId });
  const { data: reportCase, isPending, isError } = caseQuery;

  if (shouldRedirect) {
    return <Navigate to={detailHref} replace />;
  }

  const renderContent = () => {
    if (isPending) {
      return (
        <Box sx={{ display: 'flex', justifyContent: 'center', py: 4 }}>
          {/* Decorative: loading is announced by the status region */}
          <CircularProgress aria-hidden />
        </Box>
      );
    }

    if (isError) {
      return <Alert severity="error">{t('reports.detail.error')}</Alert>;
    }

    return (
      <Stack spacing={4}>
        <ReportCaseCard
          reportCase={reportCase}
          titleId={`report-case-title-${reportCase.id}`}
          structureId={structureId}
          titleComponent="h2"
        />

        {/* As in Figma: decision on the left (wider), comments on the right */}
        <Grid container spacing={3}>
          <Grid size={{ xs: 12, md: 7 }}>
            <Box
              sx={{ p: 3, bgcolor: 'background.paper', height: '100%' }}
              data-testid="report-case-process-decision"
            >
              <Typography
                id={DECISION_TITLE_ID}
                component="h2"
                variant="subtitle2"
                sx={{ fontWeight: 'fontWeightBold' }}
              >
                {t('reports.process.decision.title')}
              </Typography>
              <Typography variant="body2" sx={{ mt: 1, mb: 2 }}>
                {t('reports.process.decision.help')}
              </Typography>
              <DecisionOptions
                options={processOptions(reportCase.status)}
                value={decision}
                onChange={setDecision}
                labelledBy={DECISION_TITLE_ID}
              />
            </Box>
          </Grid>
          <Grid size={{ xs: 12, md: 5 }}>
            <Box
              sx={{ p: 3, bgcolor: 'background.paper', height: '100%' }}
              data-testid="report-case-process-comments"
            >
              <Typography component="h2" variant="h4">
                {t('reports.process.comments.title')}
              </Typography>
              <Typography variant="body2" sx={{ mt: 1 }}>
                {decision
                  ? t('reports.process.comments.intro')
                  : t('reports.process.comments.help')}
              </Typography>
              {/* Only the internal note for now; messages to users come later */}
              {decision && (
                <TextareaWithCounter
                  label={t('reports.process.note.label')}
                  placeholder={t('reports.process.note.placeholder')}
                  helperText={t('reports.process.note.help')}
                  value={note}
                  onChange={setNote}
                  maxLength={NOTE_MAX_LENGTH}
                  minRows={2}
                  fullWidth
                  sx={{ mt: 3 }}
                  slotProps={{
                    inputLabel: { shrink: true },
                    htmlInput: { 'data-testid': 'report-case-process-note' },
                  }}
                />
              )}
            </Box>
          </Grid>
        </Grid>
      </Stack>
    );
  };

  return (
    <Stack spacing={4}>
      {/* Status message (RGAA 7.5): always rendered so that updates are announced */}
      <Box role="status" sx={visuallyHidden}>
        {isPending ? t('reports.detail.loading') : ''}
      </Box>
      {renderContent()}

      <LeaveProcessDialog
        open={blocker.state === 'blocked'}
        onLeave={() => blocker.proceed?.()}
        onStay={() => blocker.reset?.()}
      />

      <ConfirmDeleteDialog
        open={confirmingDelete}
        onConfirm={confirmDelete}
        onCancel={cancelDelete}
      />

      {/* Always rendered: cancel is the only way back, even when loading fails */}
      <Stack direction="row" spacing={2} sx={{ justifyContent: 'flex-end' }}>
        <Button
          component={RouterLink}
          to={detailHref}
          variant="text"
          // Once sent, the decision is applied: leaving cannot cancel it anymore
          disabled={isSubmitting}
          data-testid="report-case-process-cancel"
        >
          {t('reports.process.cancel')}
        </Button>
        {reportCase && (
          <Button
            variant="contained"
            disabled={!decision || isSubmitting}
            onClick={submit}
            data-testid="report-case-process-submit"
          >
            {t('reports.process.submit')}
          </Button>
        )}
      </Stack>
    </Stack>
  );
}
