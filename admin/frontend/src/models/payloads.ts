import { type Status } from './shared';

/**
 * Workflow state used to split cases between "to process" and "processed".
 * Mirrors the back-end `WorkflowState` enum.
 */
export type WorkflowState = 'PENDING' | 'SETTLED';

/**
 * Body of `POST /moderation/api/v1/cases/_search`.
 * Other criteria are still to be defined by the back-end.
 */
export interface CaseSearchPayload {
  workflowState: WorkflowState;
  /** Structure the cases are moderated for. */
  structureId: string;
}

/** Body of `POST /moderation/api/v1/cases/:id/decisions`. */
export interface DecisionPayload {
  status: Status;
  comment: string;
}

/** Response of `POST /moderation/api/v1/cases/:id/decisions`. */
export interface DecisionCreatedResponse {
  id: string;
}
