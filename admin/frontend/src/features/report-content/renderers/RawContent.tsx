import Box from '@mui/material/Box';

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
