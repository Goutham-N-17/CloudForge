import Box from '@cloudscape-design/components/box';
import Container from '@cloudscape-design/components/container';
import ExpandableSection from '@cloudscape-design/components/expandable-section';
import Header from '@cloudscape-design/components/header';
import LineChart from '@cloudscape-design/components/line-chart';
import SegmentedControl from '@cloudscape-design/components/segmented-control';
import SpaceBetween from '@cloudscape-design/components/space-between';
import Table from '@cloudscape-design/components/table';

import type { ApiError } from '../../api/client';
import { clockTime } from '../../format';
import { CHART_STRINGS } from './chartStrings';
import { cpuSummary, type CpuSeries } from './series';

/** Windows of the chart in minutes; samples are one a minute. */
export const MINUTE_OPTIONS = [
  { minutes: 60, text: '1h' },
  { minutes: 360, text: '6h' },
  { minutes: 1440, text: '24h' },
] as const;

/** At most this many nodes are drawn, so the lines stay readable. */
export const MAX_CHART_NODES = 5;

interface Props {
  series: CpuSeries[];
  nodesTotal: number;
  error: ApiError | null;
  loading: boolean;
  minutes: number;
  onMinutesChange: (minutes: number) => void;
}

function percent(value: number): string {
  return `${value.toFixed(1)}%`;
}

/** CPU use of each node as the Agents report it, one line per node. */
export function CpuChart({ series, nodesTotal, error, loading, minutes, onMinutesChange }: Props) {
  const drawn = series.filter((item) => item.data.length > 0);
  const description =
    nodesTotal > MAX_CHART_NODES
      ? `Reported by the Agents; the first ${MAX_CHART_NODES} of ${nodesTotal} nodes`
      : 'Reported by the Agents, one sample a minute';

  return (
    <Container
      header={
        <Header
          variant="h2"
          description={description}
          actions={
            <SegmentedControl
              label="Window shown"
              selectedId={String(minutes)}
              options={MINUTE_OPTIONS.map((option) => ({ id: String(option.minutes), text: option.text }))}
              onChange={({ detail }) => onMinutesChange(Number(detail.selectedId))}
            />
          }
        >
          CPU use by node
        </Header>
      }
      fitHeight
    >
      <SpaceBetween size="s">
        <LineChart
          series={drawn.map((item) => ({
            title: item.title,
            type: 'line' as const,
            data: item.data,
            valueFormatter: percent,
          }))}
          xScaleType="time"
          xTickFormatter={clockTime}
          yDomain={[0, 100]}
          yTickFormatter={(value) => `${value}%`}
          height={220}
          xTitle="Time"
          yTitle="CPU use"
          ariaLabel="CPU use by node over time"
          i18nStrings={CHART_STRINGS}
          statusType={error && drawn.length === 0 ? 'error' : loading && drawn.length === 0 ? 'loading' : 'finished'}
          loadingText="Loading metrics"
          errorText={error?.message ?? 'The metrics could not be read.'}
          empty={
            <Box textAlign="center" color="inherit">
              <b>No samples</b>
              <Box variant="p" color="inherit">
                No node reported metrics in this window.
              </Box>
            </Box>
          }
          hideFilter
        />
        <ExpandableSection headerText="Show CPU use as a table">
          <Table
            variant="embedded"
            ariaLabels={{ tableLabel: 'CPU use by node' }}
            items={series}
            trackBy="nodeId"
            columnDefinitions={[
              { id: 'node', header: 'Node', cell: (item) => item.title },
              { id: 'latest', header: 'Latest', cell: (item) => { const s = cpuSummary(item); return s ? percent(s.latest) : '-'; } },
              { id: 'average', header: 'Average', cell: (item) => { const s = cpuSummary(item); return s ? percent(s.average) : '-'; } },
              { id: 'peak', header: 'Highest', cell: (item) => { const s = cpuSummary(item); return s ? percent(s.peak) : '-'; } },
              { id: 'samples', header: 'Samples', cell: (item) => item.data.length },
            ]}
            empty="No nodes"
          />
        </ExpandableSection>
      </SpaceBetween>
    </Container>
  );
}
