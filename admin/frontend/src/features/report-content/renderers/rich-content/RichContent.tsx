import {
  lazy,
  Suspense,
  useEffect,
  useMemo,
  useState,
  type ComponentType,
} from 'react';

import { type Content } from '@edifice.io/react/editor';
import Box from '@mui/material/Box';
import Skeleton from '@mui/material/Skeleton';
import visuallyHidden from '@mui/utils/visuallyHidden';

import { useI18n } from '~/hooks/useI18n';
import { UnformattedContent } from '../RawContent';
import { RichContentErrorBoundary } from './RichContentErrorBoundary';
import { openLinksInNewTab } from './openLinksInNewTab';
import { sanitizeContent } from './sanitizeContent';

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

  // The Edifice EditorSkeleton needs the Edifice CSS, which comes with the editor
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
 * loaded on demand with an accessible loading state. URLs that could run script
 * are dropped first, and links open in a new tab. If the editor fails, the raw copy is shown instead.
 */
export const RichContent = ({
  content,
  Body = DefaultBody,
}: RichContentProps) => {
  const { t } = useI18n();
  const [loading, setLoading] = useState(false);
  const safeContent = useMemo(
    () => openLinksInNewTab(sanitizeContent(content)),
    [content],
  );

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
        resetKey={content}
        fallback={<UnformattedContent value={content} />}
      >
        <Suspense fallback={<LoadingPlaceholder onLoading={setLoading} />}>
          <Body content={safeContent} />
        </Suspense>
      </RichContentErrorBoundary>
    </>
  );
};
