import Box from '@cloudscape-design/components/box';
import Container from '@cloudscape-design/components/container';
import Header from '@cloudscape-design/components/header';
import LineChart from '@cloudscape-design/components/line-chart';

import { clockTime } from '../format';
import { CHART_STRINGS } from '../pages/dashboard/chartStrings';

/** One measure of one node over time, on one axis. */
export function MetricChart({
  title,
  series,
  yDomain,
  format,
  empty,
  loading,
}: {
  title: string;
  series: { x: Date; y: number }[];
  yDomain: [number, number];
  format: (value: number) => string;
  empty: string;
  loading: boolean;
}) {
  return (
    <Container header={<Header variant="h2">{title}</Header>} fitHeight>
      <LineChart
        series={series.length ? [{ title, type: 'line', data: series, valueFormatter: format }] : []}
        xScaleType="time"
        xTickFormatter={clockTime}
        yDomain={yDomain}
        yTickFormatter={format}
        height={200}
        hideFilter
        hideLegend
        ariaLabel={`${title} over time`}
        i18nStrings={CHART_STRINGS}
        statusType={loading && series.length === 0 ? 'loading' : 'finished'}
        loadingText="Loading metrics"
        empty={
          <Box textAlign="center" color="inherit">
            {empty}
          </Box>
        }
      />
    </Container>
  );
}
