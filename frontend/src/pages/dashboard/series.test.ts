import { describe, expect, it } from 'vitest';

import { metrics, NODE_A, NODE_B } from '../../test/fixtures';
import { commandSeries, cpuSeries, cpuSummary, daysBetween } from './series';

describe('daysBetween', () => {
  it('lists every UTC day of the window, both ends included', () => {
    expect(daysBetween('2026-12-30', '2027-01-02')).toEqual([
      '2026-12-30',
      '2026-12-31',
      '2027-01-01',
      '2027-01-02',
    ]);
  });

  it('lists nothing when the window ends before it starts', () => {
    expect(daysBetween('2026-12-29', '2026-12-28')).toEqual([]);
  });
});

describe('commandSeries', () => {
  it('gives every type a value for every day, in the fixed order of the legend', () => {
    const series = commandSeries(
      [
        { day: '2026-12-29', type: 'WORKLOAD_RESTART', count: 2 },
        { day: '2026-12-28', type: 'WORKLOAD_START', count: 4 },
      ],
      ['2026-12-28', '2026-12-29'],
    );

    expect(series.map((item) => item.title)).toEqual(['Start', 'Stop', 'Restart', 'No-op']);
    expect(series[0]?.data).toEqual([
      { x: '2026-12-28', y: 4 },
      { x: '2026-12-29', y: 0 },
    ]);
    expect(series[2]?.data).toEqual([
      { x: '2026-12-28', y: 0 },
      { x: '2026-12-29', y: 2 },
    ]);
    expect(series[1]?.data.every((point) => point.y === 0)).toBe(true);
  });
});

describe('cpuSeries', () => {
  it('draws the nodes in the order given and leaves out those without metrics', () => {
    const series = cpuSeries(
      [
        { nodeId: NODE_B, nodeName: 'node-b' },
        { nodeId: NODE_A, nodeName: 'node-a' },
      ],
      new Map([[NODE_A, metrics(NODE_A, [5, 7])]]),
    );

    expect(series).toHaveLength(1);
    expect(series[0]?.title).toBe('node-a');
    expect(series[0]?.data.map((point) => point.y)).toEqual([5, 7]);
    expect(series[0]?.data[0]?.x).toEqual(new Date('2026-12-29T10:10:00Z'));
  });
});

describe('cpuSummary', () => {
  it('gives the latest, average and highest use', () => {
    const [series] = cpuSeries([{ nodeId: NODE_A, nodeName: 'node-a' }], new Map([[NODE_A, metrics(NODE_A, [10, 40, 25])]]));

    expect(series && cpuSummary(series)).toEqual({ latest: 25, average: 25, peak: 40 });
  });

  it('gives nothing without samples', () => {
    expect(cpuSummary({ nodeId: NODE_A, title: 'node-a', data: [] })).toBeNull();
  });
});
