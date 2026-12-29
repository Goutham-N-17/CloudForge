import { describe, expect, it } from 'vitest';

import { cores, dateTime, mebibytes, percentOf, words } from './format';

describe('format', () => {
  it('writes millicores as cores', () => {
    expect(cores(1000)).toBe('1 core');
    expect(cores(2500)).toBe('2.5 cores');
    expect(cores(4000)).toBe('4 cores');
    expect(cores(0)).toBe('0 cores');
  });

  it('writes MiB below 1 GiB and GiB from there', () => {
    expect(mebibytes(512)).toBe('512 MiB');
    expect(mebibytes(1024)).toBe('1 GiB');
    expect(mebibytes(3584)).toBe('3.5 GiB');
  });

  it('rounds a part of a whole and answers 0 for an empty whole', () => {
    expect(percentOf(1500, 4000)).toBe(38);
    expect(percentOf(1, 0)).toBe(0);
  });

  it('writes an enum value as words', () => {
    expect(words('UNREACHABLE')).toBe('Unreachable');
    expect(words('WORKLOAD_NOT_RUNNING')).toBe('Workload not running');
  });

  it('writes a missing instant as a dash and keeps an unreadable one', () => {
    expect(dateTime(null)).toBe('-');
    expect(dateTime('not a time')).toBe('not a time');
    expect(dateTime('2026-12-29T10:15:00Z')).not.toBe('-');
  });
});
