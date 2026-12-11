import { type SyntheticEvent } from 'react';

import Alert from '@mui/material/Alert';
import Box from '@mui/material/Box';
import Container from '@mui/material/Container';
import Grid from '@mui/material/Grid';
import Tab from '@mui/material/Tab';
import Tabs from '@mui/material/Tabs';
import {
  type LoaderFunctionArgs,
  replace,
  useParams,
  useSearchParams,
} from 'react-router-dom';

import { ReportCaseList } from '~/features/report-case-list';
import { useI18n } from '~/hooks/useI18n';
import { usePageTitle } from '~/hooks/usePageTitle';
import { type WorkflowState } from '~/models';
import { useSearchCases } from '~/services';
import {
  caseIdOfLink,
  REPORTS_CASE_PARAM,
  REPORTS_TAB_PARAM,
  reportsTabParam,
  workflowStateOfTab,
} from './reportsTab';

/**
 * Direct link to a case (e.g. from the admin console): opens its detail page instead of the list.
 * The link entry is replaced, so that going back does not redirect to the case again.
 */
export const loader = ({ params, request }: LoaderFunctionArgs) => {
  const caseId = caseIdOfLink(
    new URL(request.url).searchParams.get(REPORTS_CASE_PARAM),
  );
  if (caseId && params.structureid) {
    return replace(
      `/reports/${encodeURIComponent(params.structureid)}/cases/${encodeURIComponent(caseId)}`,
    );
  }
  return null;
};

const TABS: { workflowState: WorkflowState; labelKey: string }[] = [
  { workflowState: 'PENDING', labelKey: 'reports.tab.pending' },
  { workflowState: 'SETTLED', labelKey: 'reports.tab.settled' },
];

const tabId = (workflowState: WorkflowState) => `reports-tab-${workflowState}`;
const panelId = (workflowState: WorkflowState) =>
  `reports-tabpanel-${workflowState}`;

/** Total number of cases for a workflow state, read from the first page of its list. */
const useCasesCount = (structureId: string, workflowState: WorkflowState) =>
  useSearchCases(structureId, workflowState).data?.pages[0]?.totalCount;

export const Component = () => {
  const { t } = useI18n();
  // Always set: the route is reports/:structureid
  const { structureid = '' } = useParams();
  // The open tab lives in the URL, so that another page can open the processed one
  const [searchParams, setSearchParams] = useSearchParams();
  const currentTab = TABS.findIndex(
    ({ workflowState }) =>
      workflowState === workflowStateOfTab(searchParams.get(REPORTS_TAB_PARAM)),
  );
  const counts: Record<WorkflowState, number | undefined> = {
    PENDING: useCasesCount(structureid, 'PENDING'),
    SETTLED: useCasesCount(structureid, 'SETTLED'),
  };

  usePageTitle(`${t('reports.page.title')} - ${t('admin.title')}`);

  const handleChange = (_event: SyntheticEvent, newValue: number) => {
    setSearchParams(
      { [REPORTS_TAB_PARAM]: reportsTabParam(TABS[newValue].workflowState) },
      { replace: true },
    );
  };

  return (
    <Container component="main">
      <Grid>
        <Box>
          <Tabs
            value={currentTab}
            onChange={handleChange}
            indicatorColor="primary"
            textColor="primary"
            variant="fullWidth"
            aria-label={t('reports.tabs.label')}
          >
            {TABS.map(({ workflowState, labelKey }) => {
              const count = counts[workflowState];
              return (
                <Tab
                  key={workflowState}
                  id={tabId(workflowState)}
                  aria-controls={panelId(workflowState)}
                  label={
                    count === undefined
                      ? t(labelKey)
                      : `${t(labelKey)} (${count})`
                  }
                  data-testid={`reports-tab-${workflowState.toLowerCase()}`}
                />
              );
            })}
          </Tabs>

          <Box sx={{ px: 3, pt: 3, bgcolor: 'background.paper' }}>
            <Alert
              severity="info"
              variant="outlined"
              // Static information, not a live alert
              role="note"
              data-testid="reports-retention-alert"
            >
              {t('reports.retention.info')}
            </Alert>
          </Box>

          {TABS.map(({ workflowState }, index) => (
            <div
              key={workflowState}
              role="tabpanel"
              hidden={currentTab !== index}
              id={panelId(workflowState)}
              aria-labelledby={tabId(workflowState)}
            >
              {currentTab === index && (
                <Box sx={{ p: 3, bgcolor: 'background.paper' }}>
                  <ReportCaseList
                    workflowState={workflowState}
                    structureId={structureid}
                  />
                </Box>
              )}
            </div>
          ))}
        </Box>
      </Grid>
    </Container>
  );
};
