import Button from '@mui/material/Button';
import Dialog from '@mui/material/Dialog';
import DialogActions from '@mui/material/DialogActions';
import DialogContent from '@mui/material/DialogContent';
import DialogContentText from '@mui/material/DialogContentText';
import DialogTitle from '@mui/material/DialogTitle';

import { useI18n } from '~/hooks/useI18n';

const TITLE_ID = 'report-case-process-delete-title';
const TEXT_ID = 'report-case-process-delete-text';

export interface ConfirmDeleteDialogProps {
  open: boolean;
  /** Send the decision: the content gets deleted for good. */
  onConfirm: () => void;
  /** Back to the form, with the decision and comments untouched. */
  onCancel: () => void;
}

/** Asks for a confirmation before a decision that deletes the content. */
export function ConfirmDeleteDialog({
  open,
  onConfirm,
  onCancel,
}: ConfirmDeleteDialogProps) {
  const { t } = useI18n();

  return (
    <Dialog
      open={open}
      // Escape or a click outside sends nothing
      onClose={onCancel}
      aria-labelledby={TITLE_ID}
      aria-describedby={TEXT_ID}
      maxWidth="xs"
      data-testid="report-case-process-delete-dialog"
    >
      <DialogTitle id={TITLE_ID}>
        {t('reports.process.delete.title')}
      </DialogTitle>
      <DialogContent>
        <DialogContentText id={TEXT_ID}>
          {t('reports.process.delete.text')}
        </DialogContentText>
      </DialogContent>
      <DialogActions>
        {/* Cancelling is the safe choice: it gets the focus */}
        <Button
          variant="text"
          onClick={onCancel}
          autoFocus
          data-testid="report-case-process-delete-cancel"
        >
          {t('reports.process.delete.cancel')}
        </Button>
        <Button
          variant="contained"
          color="error"
          onClick={onConfirm}
          data-testid="report-case-process-delete-confirm"
        >
          {t('reports.process.delete.confirm')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
