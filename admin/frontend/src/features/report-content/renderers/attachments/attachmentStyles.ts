import { type SxProps, type Theme } from '@mui/material/styles';

/** A plain style object of `sx`, which can be spread and nested. */
type StyleObject = Exclude<
  SxProps<Theme>,
  ((theme: Theme) => unknown) | readonly unknown[]
>;

/** Radius of an attachment card, larger than the shape of the theme. */
const CARD_RADIUS = '16px';
const FRAME_RADIUS = '8px';
/** Size of the paperclip and download icons. */
const ICON_SIZE = 20;
const ACTION_SIZE = 40;

/**
 * Look of the attachments of a copy, shared by the attachments next to the body
 * (`ContentAttachments`) and those embedded in it, drawn by the Edifice editor
 * (`embeddedAttachmentStyles`): both blocks must look the same.
 */
export const attachmentStyles = {
  frame: {
    p: 1.5,
    borderRadius: FRAME_RADIUS,
    bgcolor: 'grey.200',
  },
  title: { m: 0, mb: 1.5, px: 1.5, typography: 'body1' },
  list: {
    display: 'grid',
    // minmax(0, …): a long name is cut instead of widening its column
    gridTemplateColumns: {
      xs: 'minmax(0, 1fr)',
      sm: 'repeat(2, minmax(0, 1fr))',
    },
    gap: 1.5,
    m: 0,
    p: 0,
    listStyle: 'none',
  },
  card: {
    display: 'flex',
    alignItems: 'center',
    gap: 1.5,
    px: 1.5,
    py: 1,
    border: 1,
    borderColor: 'grey.300',
    borderRadius: CARD_RADIUS,
    bgcolor: 'common.white',
  },
  name: {
    display: 'flex',
    alignItems: 'center',
    gap: 1,
    flex: 1,
    minWidth: 0,
    minHeight: ACTION_SIZE,
  },
  icon: { width: ICON_SIZE, height: ICON_SIZE, flexShrink: 0 },
  nameText: {
    minWidth: 0,
    overflow: 'hidden',
    textOverflow: 'ellipsis',
    whiteSpace: 'nowrap',
  },
  actions: {
    display: 'flex',
    flexShrink: 0,
    pl: 1.5,
    borderLeft: 1,
    borderColor: 'grey.300',
  },
  action: {
    'display': 'inline-flex',
    'alignItems': 'center',
    'justifyContent': 'center',
    'width': ACTION_SIZE,
    'height': ACTION_SIZE,
    'p': 0,
    'border': 0,
    'borderRadius': 1,
    'color': 'text.primary',
    'bgcolor': 'transparent',
    'cursor': 'pointer',
    // Visible keyboard focus (RGAA 10.7), as on the tabs of the theme
    '&:focus-visible': {
      outline: 2,
      outlineColor: 'primary.main',
      outlineOffset: -2,
    },
  },
} satisfies Record<string, StyleObject>;

/**
 * The same look on the markup of the Edifice attachments node, whose CSS is not
 * loaded in the admin. Its frame has inline styles, hence the `!important`.
 */
export const embeddedAttachmentStyles: StyleObject = {
  '& .node-attachments': {
    'my': 1,
    '& [data-drag-handle]': {
      ...attachmentStyles.frame,
      p: (theme: Theme) => `${theme.spacing(1.5)} !important`,
      borderRadius: `${FRAME_RADIUS} !important`,
      bgcolor: (theme: Theme) => `${theme.palette.grey[200]} !important`,
    },
    '& p': attachmentStyles.title,
    '& .grid': attachmentStyles.list,
    '& .attachment': { ...attachmentStyles.card, position: 'relative' },
    '& .attachment > .filename': attachmentStyles.name,
    '& .attachment > .filename > svg': attachmentStyles.icon,
    '& .filename > .filename': attachmentStyles.nameText,
    '& .options': attachmentStyles.actions,
    '& .options .btn': {
      ...attachmentStyles.action,
      '&:hover': { bgcolor: 'action.hover' },
    },
    '& .options .btn > span': { display: 'inline-flex' },
    '& .options .btn svg': attachmentStyles.icon,
    // Full name shown by Edifice on hover. It may cover the download button:
    // it must not catch the click
    '& .tooltip': {
      pointerEvents: 'none',
      zIndex: 'tooltip',
      px: 1,
      py: 0.5,
      borderRadius: 1,
      typography: 'caption',
      color: 'common.white',
      bgcolor: 'grey.800',
    },
  },
};
