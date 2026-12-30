import Button from '@mui/material/Button';
import Container from '@mui/material/Container';
import Stack from '@mui/material/Stack';
import ChevronLeftIcon from '@mui/icons-material/ChevronLeft';
import { Link as RouterLink, useParams } from 'react-router-dom';

import { canProcess, tabOfStatus } from '~/features/report-case-process';
import { ReportCaseDetails } from '~/features/report-details';
import { useI18n } from '~/hooks/useI18n';
import { usePageTitle } from '~/hooks/usePageTitle';
import { useCase } from '~/services';
import { REPORTS_TAB_PARAM, reportsTabParam } from './reportsTab';

export const loader = async () => {
  return null;
};

/** Detail page of a reported case. */
export const Component = () => {
  const { t } = useI18n();
  // Always set: the route is reports/:structureid/cases/:caseId
  const { structureid = '', caseId = '' } = useParams();
  // Shares its cache with ReportCaseDetails: no extra request
  const { data: reportCase } = useCase(caseId);

  // From the status rather than the tab the user came from: also right on a direct link
  const backTab = reportsTabParam(tabOfStatus(reportCase?.status));

  usePageTitle(
    [reportCase?.title, t('reports.page.title'), t('admin.title')]
      .filter(Boolean)
      .join(' - '),
  );

  return (
    <Container component="main" sx={{ pb: 6 }}>
      <Stack spacing={4} sx={{ alignItems: 'stretch' }}>
        {/* As in Figma: back link on the left, process button on the right */}
        <Stack
          direction="row"
          sx={{
            justifyContent: 'space-between',
            alignItems: 'center',
            flexWrap: 'wrap',
            gap: 2,
          }}
        >
          <Button
            component={RouterLink}
            to={`/reports/${structureid}?${REPORTS_TAB_PARAM}=${backTab}`}
            variant="text"
            startIcon={<ChevronLeftIcon />}
            data-testid="report-case-back-link"
          >
            {t('reports.detail.back')}
          </Button>
          {/* Only once the case is known: a deleted content cannot be processed again */}
          {reportCase && canProcess(reportCase.status) && (
            <Button
              component={RouterLink}
              to={`/reports/${structureid}/cases/${caseId}/process`}
              variant="contained"
              data-testid="report-case-process-button"
            >
              {t('reports.detail.process')}
            </Button>
          )}
        </Stack>

        <ReportCaseDetails caseId={caseId} structureId={structureid} />
      </Stack>
    </Container>
  );
};
