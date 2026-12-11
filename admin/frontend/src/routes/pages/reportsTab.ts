import { type WorkflowState } from '~/models';

/** Query parameter holding the open tab of the reports list. */
export const REPORTS_TAB_PARAM = 'tab';

/** Query parameter of a direct link to a case: the list redirects to its detail page. */
export const REPORTS_CASE_PARAM = 'case';

const UUID_PATTERN =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Case id of a direct link, when it has the expected UUID format. */
export const caseIdOfLink = (param: string | null) =>
  param && UUID_PATTERN.test(param) ? param : undefined;

/** Value of the tab parameter for each workflow state. */
const TAB_PARAMS: Record<WorkflowState, string> = {
  PENDING: 'pending',
  SETTLED: 'settled',
};

/** Tab parameter of a workflow state, e.g. to open the processed tab. */
export const reportsTabParam = (workflowState: WorkflowState) =>
  TAB_PARAMS[workflowState];

/** Workflow state of a tab parameter; the pending tab when missing or unknown. */
export const workflowStateOfTab = (param: string | null): WorkflowState =>
  (Object.keys(TAB_PARAMS) as WorkflowState[]).find(
    (workflowState) => TAB_PARAMS[workflowState] === param,
  ) ?? 'PENDING';
