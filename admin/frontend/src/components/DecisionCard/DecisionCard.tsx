import { useDate } from '@edifice.io/react';
import Typography from '@mui/material/Typography';

import { CollapsibleCard } from '~/components/CollapsibleCard';
import { DecisionComment } from '~/components/DecisionComment';
import { useI18n } from '~/hooks/useI18n';
import { type Decision } from '~/models';

export interface DecisionCardProps {
  decision: Decision;
}

/** Card of one moderation decision, whose comments, if any, unfold on demand. */
export const DecisionCard = ({ decision }: DecisionCardProps) => {
  const { t } = useI18n();
  const { formatRawDateTime } = useDate();

  return (
    <CollapsibleCard
      header={
        <>
          <Typography sx={{ fontWeight: 'bold' }}>
            {t(`reports.decision.status.${decision.status}`, {
              defaultValue: decision.status,
            })}
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {`${formatRawDateTime(decision.createdAt)} • ${decision.displayName}`}
          </Typography>
        </>
      }
      expandLabel={t('reports.decision.show.comments')}
      collapseLabel={t('reports.decision.hide.comments')}
      data-testid="reports-decision-card"
    >
      {decision.comment?.trim() && (
        <DecisionComment
          title={t('reports.decision.comment.internal')}
          comment={decision.comment}
        />
      )}
    </CollapsibleCard>
  );
};
