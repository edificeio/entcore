import Box from '@mui/material/Box';
import TextField, { type TextFieldProps } from '@mui/material/TextField';

export type TextareaWithCounterProps = Omit<
  TextFieldProps,
  'multiline' | 'value' | 'onChange'
> & {
  value: string;
  onChange: (value: string) => void;
  /** Most characters the field accepts; typing stops there. */
  maxLength: number;
};

/** Multiline text field showing "length / max" under it, after any help text. */
export const TextareaWithCounter = ({
  value,
  onChange,
  maxLength,
  helperText,
  slotProps,
  ...props
}: TextareaWithCounterProps) => (
  <TextField
    {...props}
    multiline
    value={value}
    onChange={(event) => onChange(event.target.value)}
    helperText={
      <Box
        component="span"
        sx={{ display: 'flex', justifyContent: 'space-between', gap: 2 }}
      >
        <span>{helperText}</span>
        <Box
          component="span"
          sx={{ flexShrink: 0 }}
          data-testid="textarea-with-counter-count"
        >
          {`${value.length} / ${maxLength}`}
        </Box>
      </Box>
    }
    slotProps={{
      ...slotProps,
      // MUI also accepts slot props as a function of the owner state
      htmlInput: (ownerState) => ({
        ...(typeof slotProps?.htmlInput === 'function'
          ? slotProps.htmlInput(ownerState)
          : slotProps?.htmlInput),
        maxLength,
      }),
    }}
  />
);
