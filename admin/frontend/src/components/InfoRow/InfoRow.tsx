import { type ReactNode } from 'react';

import Box from '@mui/material/Box';
import Typography from '@mui/material/Typography';

/** Shown instead of an empty value, so the row never reads as blank. */
export const EMPTY_VALUE = '—';

/**
 * Line height of the info rows: 24px of text plus the 8px Figma puts between
 * rows and between the wrapped lines of a row.
 */
const INFO_LINE_HEIGHT = 32;

export interface InfoRowProps {
  label: string;
  children: ReactNode;
}

/**
 * One "label : value" pair of the enclosing list. Term and description flow as
 * one inline text, so a long value wraps after its label instead of below it.
 */
export const InfoRow = ({ label, children }: InfoRowProps) => (
  <Typography
    component="div"
    variant="body1"
    sx={{
      lineHeight: `${INFO_LINE_HEIGHT}px`,
      overflowWrap: 'anywhere',
    }}
  >
    <Box
      component="dt"
      sx={{ display: 'inline', fontWeight: 'fontWeightBold' }}
    >
      {label}&nbsp;:
    </Box>{' '}
    <Box component="dd" sx={{ display: 'inline', m: 0 }}>
      {children}
    </Box>
  </Typography>
);
