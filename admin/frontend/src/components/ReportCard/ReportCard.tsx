import { useDate, useDirectory } from '@edifice.io/react';
import Box from '@mui/material/Box';
import Card from '@mui/material/Card';
import CardContent from '@mui/material/CardContent';
import Divider from '@mui/material/Divider';
import Stack from '@mui/material/Stack';
import { type Theme } from '@mui/material/styles';
import Typography from '@mui/material/Typography';
import useMediaQuery from '@mui/material/useMediaQuery';

import { EMPTY_VALUE, InfoRow } from '~/components/InfoRow';
import { UserAvatar, UserName } from '~/components/UserIdentity';
import { useI18n } from '~/hooks/useI18n';
import { useNearScreen } from '~/hooks/useNearScreen';
import { useUserAccount } from '~/hooks/useUserAccount';
import { type Report } from '~/models';

/** Width of the left column (reporter and report info) in the Figma design. */
const LEFT_COLUMN_WIDTH = 315;

export interface ReportCardProps {
  report: Report;
}

/** Card of one report received on a case: who reported it, when, why and their comment. */
export const ReportCard = ({ report }: ReportCardProps) => {
  const { t } = useI18n();
  const { formatRawDateTime } = useDate();
  const { getUserbookURL } = useDirectory();
  const { ref, isNearScreen } = useNearScreen();
  const account = useUserAccount({
    userId: report.reporterId,
    displayName: report.displayName,
    enabled: isNearScreen,
  });
  const profile = account.status === 'active' ? account.profile : undefined;
  // The columns sit side by side from md up, one under the other below
  const isWide = useMediaQuery((theme: Theme) => theme.breakpoints.up('md'));

  return (
    <Card ref={ref} variant="outlined" data-testid="reports-report-card">
      <CardContent sx={{ 'p': 2, '&:last-child': { pb: 2 } }}>
        <Stack
          direction={{ xs: 'column', md: 'row' }}
          spacing={2}
          divider={
            <Divider
              orientation={isWide ? 'vertical' : 'horizontal'}
              flexItem
            />
          }
        >
          {/* Fixed width from md up, so the columns line up from one card to the next */}
          <Stack
            spacing={1.5}
            sx={{ flex: { md: `0 0 ${LEFT_COLUMN_WIDTH}px` }, minWidth: 0 }}
          >
            <Stack
              direction="row"
              spacing={2}
              sx={{ alignItems: 'flex-start' }}
            >
              <UserAvatar
                account={account}
                userId={report.reporterId}
                size={64}
              />
              <Box sx={{ minWidth: 0, overflowWrap: 'anywhere' }}>
                <Typography
                  variant="body1"
                  data-testid="reports-report-reporter"
                >
                  <UserName
                    account={account}
                    displayName={report.displayName}
                    href={getUserbookURL(report.reporterId, 'user')}
                    linkTestId="reports-report-reporter-link"
                  />
                </Typography>
                {profile && (
                  <Typography
                    variant="subtitle1"
                    component="p"
                    data-testid="reports-report-reporter-profile"
                  >
                    {t(profile)}
                  </Typography>
                )}
              </Box>
            </Stack>
            <Box component="dl" sx={{ m: 0 }}>
              <InfoRow label={t('reports.report.date')}>
                {formatRawDateTime(report.createdAt)}
              </InfoRow>
              <InfoRow label={t('reports.report.reason')}>
                {t(`reports.reason.${report.reason}`, {
                  defaultValue: report.reason,
                })}
              </InfoRow>
            </Box>
          </Stack>

          {/* Unlike the info rows, the comment starts on the line after its label */}
          <Box component="dl" sx={{ m: 0, flex: 1, minWidth: 0 }}>
            <Typography
              component="dt"
              variant="body1"
              sx={{ fontWeight: 'fontWeightBold' }}
            >
              {t('reports.report.comment')}&nbsp;:
            </Typography>
            <Typography
              component="dd"
              variant="body1"
              // Keep the line breaks the reporter typed, and wrap long words such as URLs
              sx={{ m: 0, whiteSpace: 'pre-line', overflowWrap: 'anywhere' }}
              data-testid="reports-report-comment"
            >
              {report.comment || EMPTY_VALUE}
            </Typography>
          </Box>
        </Stack>
      </CardContent>
    </Card>
  );
};
