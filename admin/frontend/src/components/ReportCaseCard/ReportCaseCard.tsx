import { Fragment } from 'react';

import { useDate, useDirectory } from '@edifice.io/react';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Card from '@mui/material/Card';
import CardActions from '@mui/material/CardActions';
import CardContent from '@mui/material/CardContent';
import CardHeader from '@mui/material/CardHeader';
import Divider from '@mui/material/Divider';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import { Link as RouterLink } from 'react-router-dom';

import { EMPTY_VALUE, InfoRow } from '~/components/InfoRow';
import { UserAvatar, UserName } from '~/components/UserIdentity';
import { MAX_REPORTERS_PER_CARD } from '~/config';
import { useI18n } from '~/hooks/useI18n';
import { useNearScreen } from '~/hooks/useNearScreen';
import { useUserAccount } from '~/hooks/useUserAccount';
import { type Case, type Decision, type Status } from '~/models';
import { ReportCaseModuleChip } from './ReportCaseModuleChip';
import { ReportCaseStatusChip } from './ReportCaseStatusChip';

/** Width of the left column (avatar and content info) in the Figma design. */
const LEFT_COLUMN_WIDTH = 384;

/** Statuses set by a moderation action, each told by a decision line on the card. */
const ACTION_STATUSES: Status[] = [
  'QUARANTINE',
  'RESOURCE_KEPT',
  'RESOURCE_DELETED',
];

/** User page of the admin console (Angular app served next to this one). */
const adminUserURL = (structureId: string, userId: string) =>
  `/admin/${structureId}/users/list/${userId}/details`;

interface ReporterNameProps {
  userId: string;
  displayName: string;
  /** Whether the card is close enough to the screen to look the reporter up. */
  enabled: boolean;
}

const ReporterName = ({ userId, displayName, enabled }: ReporterNameProps) => {
  const { getUserbookURL } = useDirectory();
  const account = useUserAccount({ userId, displayName, enabled });

  return (
    <UserName
      account={account}
      displayName={displayName}
      href={getUserbookURL(userId, 'user')}
      linkTestId="reports-case-reporter-link"
    />
  );
};

export interface ReportCaseCardProps {
  reportCase: Case;
  /** Id of the title, used to label the enclosing feed article. */
  titleId: string;
  /** Structure the cases are moderated for, used to open the author page. */
  structureId: string;
  /** Route of the case detail page; without it, the card has no consult button. */
  consultHref?: string;
  /** Heading level of the title: h2 in the list, h1 on the case detail page. */
  titleComponent?: 'h1' | 'h2';
}

/** Card of a reported case in the moderation list. */
export const ReportCaseCard = ({
  reportCase,
  titleId,
  structureId,
  consultHref,
  titleComponent = 'h2',
}: ReportCaseCardProps) => {
  const { t, common_t } = useI18n();
  const { formatRawDate, formatRawDateTime } = useDate();
  const { ref, isNearScreen } = useNearScreen();
  const { authorId, authorDisplayName } = reportCase;
  const authorAccount = useUserAccount({
    userId: authorId,
    displayName: authorDisplayName,
    enabled: isNearScreen,
  });

  const reasons = [
    ...new Set(reportCase.reports.map((report) => report.reason)),
  ]
    .map((reason) => t(`reports.reason.${reason}`, { defaultValue: reason }))
    .join(', ');
  // By reporter id: two homonyms are two reporters, and a person reporting twice is one
  const reporters = [
    ...new Map(
      reportCase.reports.map((report) => [
        report.reporterId,
        report.displayName,
      ]),
    ),
  ].filter(([, displayName]) => displayName);
  const otherReportersCount = reporters.length - MAX_REPORTERS_PER_CARD;
  // The latest decision drives both the status chip and the decision line,
  // e.g. a quarantine followed by a deletion shows the deletion
  const lastDecision = (reportCase.decisions ?? []).reduce<
    Decision | undefined
  >(
    (latest, current) =>
      !latest || Date.parse(current.createdAt) >= Date.parse(latest.createdAt)
        ? current
        : latest,
    undefined,
  );
  const status = lastDecision?.status ?? reportCase.status;
  const decision =
    lastDecision && ACTION_STATUSES.includes(lastDecision.status)
      ? lastDecision
      : undefined;

  return (
    <Card ref={ref} elevation={4} sx={{ p: 1 }} data-testid="reports-case-card">
      <CardHeader
        title={t('reports.case.title', {
          app: common_t(reportCase.module),
          title: reportCase.title,
        })}
        slotProps={{
          title: { id: titleId, variant: 'h3', component: titleComponent },
          // From sm up, a long title wraps beside the chip instead of pushing it below
          content: { sx: { flexBasis: { xs: 'auto', sm: 0 }, minWidth: 0 } },
          // As in Figma: the chip sits 16px from the card top and right edges
          // and overhangs the header bottom padding instead of growing it
          action: { sx: { alignSelf: 'flex-start', m: 0, mr: -1, mb: -1 } },
        }}
        action={<ReportCaseStatusChip status={status} />}
        // The status chip goes under the title on xs screens
        sx={{ flexWrap: 'wrap', rowGap: 1 }}
      />

      <CardContent sx={{ px: 2, pt: 1, pb: 2 }}>
        <Divider sx={{ mb: 2 }} />

        <Stack
          direction={{ xs: 'column', md: 'row' }}
          spacing={3}
          divider={
            <Divider
              orientation="vertical"
              flexItem
              sx={{ display: { xs: 'none', md: 'block' } }}
            />
          }
        >
          {/* Fixed width from md up, so the columns line up from one card to the next */}
          <Stack
            direction="row"
            spacing={3}
            sx={{ flex: { md: `0 0 ${LEFT_COLUMN_WIDTH}px` }, minWidth: 0 }}
          >
            <UserAvatar account={authorAccount} userId={authorId} size={64} />
            {/* 8px + the 4px half-leading of the first row: 12px under the chip, as in Figma */}
            <Stack spacing={1} sx={{ alignItems: 'flex-start', minWidth: 0 }}>
              <ReportCaseModuleChip module={reportCase.module} />
              <Box component="dl" sx={{ m: 0 }}>
                <InfoRow label={t('reports.case.content.type')}>
                  {t(`reports.case.type.${reportCase.type}`, {
                    defaultValue: reportCase.type,
                  })}
                </InfoRow>
                <InfoRow label={t('reports.case.content.title')}>
                  {reportCase.title}
                </InfoRow>
                <InfoRow label={t('reports.case.author')}>
                  <UserName
                    account={authorAccount}
                    displayName={authorDisplayName}
                    href={
                      authorId ? adminUserURL(structureId, authorId) : undefined
                    }
                    linkTestId="reports-case-author-link"
                  />
                </InfoRow>
              </Box>
            </Stack>
          </Stack>

          <Box
            component="dl"
            sx={{
              m: 0,
              flex: 1,
              minWidth: 0,
              display: 'flex',
              flexDirection: 'column',
              justifyContent: 'flex-end',
            }}
          >
            <InfoRow label={t('reports.case.reasons')}>
              {reasons || EMPTY_VALUE}
            </InfoRow>
            <InfoRow label={t('reports.case.date')}>
              {formatRawDate(reportCase.createdAt)}
            </InfoRow>
            <InfoRow label={t('reports.case.reporters')}>
              {reporters.length > 0
                ? reporters
                    .slice(0, MAX_REPORTERS_PER_CARD)
                    .map(([reporterId, displayName], index) => (
                      <Fragment key={reporterId}>
                        {index > 0 && ', '}
                        <ReporterName
                          userId={reporterId}
                          displayName={displayName}
                          enabled={isNearScreen}
                        />
                      </Fragment>
                    ))
                : EMPTY_VALUE}
              {otherReportersCount > 0 && (
                <>
                  {' '}
                  <span data-testid="reports-case-reporters-others">
                    {t('reports.case.reporters.others', {
                      count: otherReportersCount,
                    })}
                  </span>
                </>
              )}
            </InfoRow>
          </Box>
        </Stack>

        {decision && (
          <>
            {/* 12px + the 4px half-leading of the last row: 16px, as in Figma */}
            <Divider sx={{ mt: 1.5, mb: 1.5 }} />
            <Typography variant="body1" data-testid="reports-case-decision">
              {t(`reports.case.decision.${decision.status}`, {
                dateTime: formatRawDateTime(decision.createdAt),
                name: decision.displayName,
              })}
            </Typography>
          </>
        )}
      </CardContent>

      {consultHref && (
        <CardActions sx={{ justifyContent: 'flex-end', p: 1 }}>
          <Button
            component={RouterLink}
            to={consultHref}
            variant="contained"
            // Same label on every card: the case title tells them apart
            aria-describedby={titleId}
            data-testid="reports-case-consult-button"
          >
            {t('reports.case.consult')}
          </Button>
        </CardActions>
      )}
    </Card>
  );
};
