import type { CommandType, DailyCommands, NodeMetricSeries } from '../../api/types';

/** Command types in the fixed order of the chart and its legend. */
export const COMMAND_TYPES: { type: CommandType; title: string }[] = [
  { type: 'WORKLOAD_START', title: 'Start' },
  { type: 'WORKLOAD_STOP', title: 'Stop' },
  { type: 'WORKLOAD_RESTART', title: 'Restart' },
  { type: 'NO_OP', title: 'No-op' },
];

export interface CommandSeries {
  type: CommandType;
  title: string;
  data: { x: string; y: number }[];
}

/** Every UTC day from `from` to `to`, both included, as yyyy-mm-dd. */
export function daysBetween(from: string, to: string): string[] {
  const days: string[] = [];
  const day = new Date(`${from}T00:00:00Z`);
  const last = new Date(`${to}T00:00:00Z`);
  while (day <= last && days.length < 366) {
    days.push(day.toISOString().slice(0, 10));
    day.setUTCDate(day.getUTCDate() + 1);
  }
  return days;
}

/**
 * One series per command type over every day of the window: the
 * Control Plane leaves out days without commands, and the stacked bars
 * need a value for each day.
 */
export function commandSeries(rows: DailyCommands[], days: string[]): CommandSeries[] {
  const counts = new Map<string, number>();
  for (const row of rows) {
    counts.set(`${row.type}|${row.day}`, row.count);
  }
  return COMMAND_TYPES.map(({ type, title }) => ({
    type,
    title,
    data: days.map((day) => ({ x: day, y: counts.get(`${type}|${day}`) ?? 0 })),
  }));
}

export interface CpuSeries {
  nodeId: string;
  title: string;
  data: { x: Date; y: number }[];
}

/** The CPU use of each node over time, in the order of the nodes given. */
export function cpuSeries(
  nodes: { nodeId: string; nodeName: string }[],
  metrics: Map<string, NodeMetricSeries>,
): CpuSeries[] {
  return nodes.flatMap(({ nodeId, nodeName }) => {
    const series = metrics.get(nodeId);
    if (!series) {
      return [];
    }
    return [
      {
        nodeId,
        title: nodeName,
        data: series.samples.map((sample) => ({
          x: new Date(sample.sampledAt),
          y: sample.cpuUsagePercent,
        })),
      },
    ];
  });
}

/** Latest, average and highest CPU use of a series, or null without samples. */
export function cpuSummary(series: CpuSeries): { latest: number; average: number; peak: number } | null {
  if (series.data.length === 0) {
    return null;
  }
  const values = series.data.map((point) => point.y);
  const sum = values.reduce((total, value) => total + value, 0);
  return {
    latest: values[values.length - 1] ?? 0,
    average: sum / values.length,
    peak: Math.max(...values),
  };
}
