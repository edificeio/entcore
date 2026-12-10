import Box from '@mui/material/Box';

import { type ContentRendererProps } from './types';

/** Copy of a content as raw JSON, for the modules without a dedicated renderer. */
export const RawContent = ({ reportCase }: ContentRendererProps) => (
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
    {JSON.stringify(reportCase.body, null, 2)}
  </Box>
);
