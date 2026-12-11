import { lazy, Suspense, type ComponentType } from 'react';

import Box from '@mui/material/Box';
import Skeleton from '@mui/material/Skeleton';
import visuallyHidden from '@mui/utils/visuallyHidden';

import { useI18n } from '~/hooks/useI18n';
import { type RichContentBodyProps } from './RichContentBody';

const DefaultBody = lazy(() => import('./RichContentBody'));

/** Placeholder lines shown while the editor chunk loads. */
const LOADING_LINES = 3;

export interface RichContentProps extends RichContentBodyProps {
  /**
   * Lazy body to render instead of the default one, for a module whose content
   * needs editor extensions: a `React.lazy` component rendering `RichContentBody`
   * with them (see `conversation/ConversationBody.tsx`).
   */
  Body?: ComponentType<RichContentBodyProps>;
}

/**
 * Copy of a rich content (tiptap document), rendered by the Edifice editor,
 * loaded on demand with an accessible loading state.
 */
export const RichContent = ({
  Body = DefaultBody,
  ...props
}: RichContentProps) => {
  const { t } = useI18n();

  return (
    <Suspense
      fallback={
        // The Edifice EditorSkeleton needs the Edifice CSS, not loaded here:
        // MUI placeholders, announced as a loading status (RGAA 7.5)
        <Box role="status" data-testid="reports-content-body-loading">
          <Box component="span" sx={visuallyHidden}>
            {t('reports.detail.content.loading')}
          </Box>
          {Array.from({ length: LOADING_LINES }, (_, i) => (
            <Skeleton key={i} variant="text" aria-hidden />
          ))}
        </Box>
      }
    >
      <Body {...props} />
    </Suspense>
  );
};
