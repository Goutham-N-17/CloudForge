import BarChart from '@cloudscape-design/components/bar-chart';
import Box from '@cloudscape-design/components/box';
import Container from '@cloudscape-design/components/container';
import ExpandableSection from '@cloudscape-design/components/expandable-section';
import Header from '@cloudscape-design/components/header';
import SegmentedControl from '@cloudscape-design/components/segmented-control';
import SpaceBetween from '@cloudscape-design/components/space-between';
import Table from '@cloudscape-design/components/table';

import type { OverviewResponse } from '../../api/types';
import type { ApiError } from '../../api/client';
import { CHART_STRINGS } from './chartStrings';
import { commandSeries, daysBetween } from './series';

export const DAY_OPTIONS = [7, 14, 30] as const;

const DAY_LABEL = new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric', timeZone: 'UTC' });

function dayLabel(day: string): string {
  return DAY_LABEL.format(new Date(`${day}T00:00:00Z`));
}

interface Props {
  overview: OverviewResponse | null;
  error: ApiError | null;
  loading: boolean;
  days: number;
  onDaysChange: (days: number) => void;
  onRetry: () => void;
}

/** Commands created per UTC day, stacked by type. */
export function CommandsChart({ overview, error, loading, days, onDaysChange, onRetry }: Props) {
  const shownDays = overview ? daysBetween(overview.from, overview.generatedAt.slice(0, 10)) : [];
  const series = overview ? commandSeries(overview.commandsPerDay, shownDays) : [];
  const total = series.reduce((sum, item) => sum + item.data.reduce((s, point) => s + point.y, 0), 0);
  // Without any command the chart shows its empty state, not flat bars.
  const drawn = total === 0 ? [] : series;

  return (
    <Container
      header={
        <Header
          variant="h2"
          description="Workload commands created per day (UTC), by type"
          actions={
            <SegmentedControl
              label="Days shown"
              selectedId={String(days)}
              options={DAY_OPTIONS.map((value) => ({ id: String(value), text: `${value}d` }))}
              onChange={({ detail }) => onDaysChange(Number(detail.selectedId))}
            />
          }
        >
          Commands per day
        </Header>
      }
      fitHeight
    >
      <SpaceBetween size="s">
        <BarChart
          series={drawn.map((item) => ({ title: item.title, type: 'bar' as const, data: item.data }))}
          xDomain={shownDays}
          xScaleType="categorical"
          xTickFormatter={dayLabel}
          stackedBars
          height={220}
          xTitle="Day"
          yTitle="Commands"
          ariaLabel="Commands per day, stacked by type"
          i18nStrings={CHART_STRINGS}
          statusType={error ? 'error' : loading && !overview ? 'loading' : 'finished'}
          loadingText="Loading commands"
          errorText={error?.message ?? 'The commands could not be read.'}
          recoveryText="Retry"
          onRecoveryClick={onRetry}
          empty={
            <Box textAlign="center" color="inherit">
              <b>No commands</b>
              <Box variant="p" color="inherit">
                No command was created in this window.
              </Box>
            </Box>
          }
          hideFilter
        />
        <ExpandableSection headerText="Show commands as a table">
          <Table
            variant="embedded"
            ariaLabels={{ tableLabel: 'Commands per day' }}
            items={shownDays.map((day) => ({ day }))}
            trackBy="day"
            columnDefinitions={[
              { id: 'day', header: 'Day (UTC)', cell: (row) => row.day },
              ...series.map((item) => ({
                id: item.type,
                header: item.title,
                cell: (row: { day: string }) => item.data.find((point) => point.x === row.day)?.y ?? 0,
              })),
            ]}
            empty="No days in this window"
          />
        </ExpandableSection>
      </SpaceBetween>
    </Container>
  );
}
