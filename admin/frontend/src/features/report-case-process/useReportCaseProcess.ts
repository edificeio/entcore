import { useRef, useState } from 'react';
import { flushSync } from 'react-dom';

import { useNavigate } from 'react-router-dom';

import { useI18n } from '~/hooks/useI18n';
import { reportsTabParam } from '~/routes/pages/reportsTab';
import { useAddDecision, useCase } from '~/services';
import { showToast } from '~/store/toast';
import {
  PROCESS_OPTIONS,
  canProcess,
  type ProcessOption,
} from './processOptions';
import { useLeaveGuard } from './useLeaveGuard';

export interface UseReportCaseProcessParams {
  caseId: string;
  /** Structure the case is moderated for. */
  structureId: string;
}

/**
 * State and actions of the processing form of a case: the chosen decision and
 * its internal note, their submission, the guard against leaving with an
 * unsaved decision, and the redirection when the case cannot be processed.
 */
export function useReportCaseProcess({
  caseId,
  structureId,
}: UseReportCaseProcessParams) {
  const { t } = useI18n();
  const navigate = useNavigate();
  const caseQuery = useCase(caseId);
  const reportCase = caseQuery.data;
  const addDecision = useAddDecision();
  const [decision, setDecision] = useState<ProcessOption['status'] | null>(
    null,
  );
  const [note, setNote] = useState('');
  // Deleting the content cannot be undone: it is confirmed in a dialog first
  const [confirmingDelete, setConfirmingDelete] = useState(false);
  // Set synchronously: the mutation state only updates after a re-render, too
  // late to ignore a second click on submit
  const submittingRef = useRef(false);
  // Set once the decision is saved: the ref is read synchronously by the
  // navigation that follows, the state by the next renders
  const savedRef = useRef(false);
  const [saved, setSaved] = useState(false);
  const detailHref = `/reports/${structureId}/cases/${caseId}`;
  const processable = !reportCase || canProcess(reportCase.status);
  // A chosen decision is lost when leaving the page (unless the case can no
  // longer be processed: the page then redirects to the case detail)
  const hasUnsavedDecision = decision !== null && processable && !saved;

  const blocker = useLeaveGuard(hasUnsavedDecision, savedRef);

  // Reached by URL on a case that can no longer be processed (deleted content).
  // Not for our own decision: the mutation awaits the refetch it triggers
  // before its success callback, so the case may already show as deleted while
  // it is still pending; redirecting then would land on the detail page
  // instead of the reports list
  const shouldRedirect = !processable && !saved && !addDecision.isPending;

  const submit = () => {
    const option = PROCESS_OPTIONS.find(({ status }) => status === decision);
    if (!option || submittingRef.current) return;
    submittingRef.current = true;

    addDecision.mutate(
      { id: caseId, payload: { status: option.status, comment: note.trim() } },
      {
        onSuccess: () => {
          savedRef.current = true;
          // Committed right away: the refetch of the now processed case comes
          // through a synchronous store update, which would otherwise render
          // before this state and redirect to the case detail
          flushSync(() => setSaved(true));
          showToast({
            severity: 'success',
            message: t(`reports.process.success.${option.status}`),
          });
          // The app restores no scroll position: without this, the list would
          // open as far down as the submit button was
          window.scrollTo(0, 0);
          navigate(
            `/reports/${structureId}?tab=${reportsTabParam(option.tab)}`,
          );
        },
        // The form stays filled, so that the administrator can try again
        onError: () => {
          submittingRef.current = false;
          showToast({ severity: 'error', message: t('reports.process.error') });
        },
      },
    );
  };

  /** Submit, after a confirmation when the decision deletes the content. */
  const requestSubmit = () => {
    if (decision === 'RESOURCE_DELETED') {
      setConfirmingDelete(true);
      return;
    }
    submit();
  };

  const confirmDelete = () => {
    setConfirmingDelete(false);
    submit();
  };

  const cancelDelete = () => setConfirmingDelete(false);

  return {
    /** Returned whole, so that its status narrows its data where it is read. */
    caseQuery,
    decision,
    setDecision,
    note,
    setNote,
    submit: requestSubmit,
    confirmingDelete,
    confirmDelete,
    cancelDelete,
    isSubmitting: addDecision.isPending,
    shouldRedirect,
    detailHref,
    blocker,
  };
}
