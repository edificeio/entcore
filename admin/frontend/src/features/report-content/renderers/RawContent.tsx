import Box from '@mui/material/Box';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';

import { useI18n } from '~/hooks/useI18n';

import { type ContentRendererProps } from './types';

/** Any value of a copy, as indented JSON. */
export const RawJson = ({ value }: { value: unknown }) => (
  <Box
    component="pre"
    data-testid="reports-content-raw"
    sx={(theme) => ({
      m: 0,
      p: 2,
      overflow: 'auto',
      whiteSpace: 'pre-wrap',
      overflowWrap: 'anywhere',
      fontFamily: 'monospace',
      fontSize: theme.typography.body2.fontSize,
      bgcolor: 'grey.50',
      borderRadius: 1,
    })}
  >
    {JSON.stringify(value, null, 2)}
  </Box>
);

/** Copy of a content as raw JSON, for the modules without a dedicated renderer. */
export const RawContent = ({ reportCase }: ContentRendererProps) => (
  <RawJson value={reportCase.body} />
);

/**
 * Raw copy, explained: for a copy a renderer was expected to format but could
 * not (unexpected shape, editor failure, unreadable document).
 */
export const UnformattedContent = ({ value }: { value: unknown }) => {
  const { t } = useI18n();

  return (
    <Stack spacing={1}>
      <Typography variant="body1" data-testid="reports-content-render-error">
        {t('reports.detail.content.renderError')}
      </Typography>
      <RawJson value={value} />
    </Stack>
  );
};
