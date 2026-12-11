import { lazy, Suspense, useEffect, useState, type ComponentType } from 'react';

import { type Content } from '@edifice.io/react/editor';
import Box from '@mui/material/Box';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import visuallyHidden from '@mui/utils/visuallyHidden';

import { useI18n } from '~/hooks/useI18n';
import { RawJson } from '../RawContent';
import { RichContentErrorBoundary } from './RichContentErrorBoundary';

const DefaultBody = lazy(() => import('./RichContentBody'));

/** Placeholder lines shown while the editor chunk loads. */
const LOADING_LINES = 3;

/** Props of a lazy body: the content only, its extensions are its own. */
export interface RichContentBodyComponentProps {
  content: Content;
}

export interface RichContentProps {
  /** Tiptap document of the copy. */
  content: Content;
  /**
   * Lazy body to render instead of the default one, for a module whose content
   * needs editor extensions: a `React.lazy` component rendering `RichContentBody`
   * with them (see `conversation/ConversationBody.tsx`).
   */
  Body?: ComponentType<RichContentBodyComponentProps>;
}

/** Placeholders of the content, reporting while they are on screen. */
const LoadingPlaceholder = ({
  onLoading,
}: {
  onLoading: (loading: boolean) => void;
}) => {
  useEffect(() => {
    onLoading(true);
    return () => onLoading(false);
  }, [onLoading]);

  // The Edifice EditorSkeleton needs the Edifice CSS, not loaded here
  return (
    <Box data-testid="reports-content-body-loading" aria-hidden>
      {Array.from({ length: LOADING_LINES }, (_, i) => (
        <Skeleton key={i} variant="text" />
      ))}
    </Box>
  );
};

/**
 * Copy of a rich content (tiptap document), rendered by the Edifice editor,
 * loaded on demand with an accessible loading state. If the editor fails, the
 * raw copy is shown instead.
 */
export const RichContent = ({
  content,
  Body = DefaultBody,
}: RichContentProps) => {
  const { t } = useI18n();
  const [loading, setLoading] = useState(false);

  return (
    <>
      {/*
       * Mounted with the component and filled while loading: a status region
       * mounted already filled is often not announced (RGAA 7.5)
       */}
      <Box
        role="status"
        data-testid="reports-content-body-status"
        sx={visuallyHidden}
      >
        {loading ? t('reports.detail.content.loading') : ''}
      </Box>
      <RichContentErrorBoundary
        fallback={
          <Stack spacing={1}>
            <Typography
              variant="body1"
              data-testid="reports-content-render-error"
            >
              {t('reports.detail.content.renderError')}
            </Typography>
            <RawJson value={content} />
          </Stack>
        }
      >
        <Suspense fallback={<LoadingPlaceholder onLoading={setLoading} />}>
          <Body content={content} />
        </Suspense>
      </RichContentErrorBoundary>
    </>
  );
};
