import { render, screen, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';

import { dateTime } from '../format';
import { activity } from '../test/fixtures';
import { ActivityFeed } from './ActivityFeed';

describe('activity feed', () => {
  it('separates the detail of an entry from its time', () => {
    const entries = activity().entries;
    render(<ActivityFeed entries={entries} />);

    const items = within(screen.getByRole('list', { name: 'Activity' })).getAllByRole('listitem');
    expect(items).toHaveLength(entries.length);
    expect(items[0]).toHaveTextContent(`Container runningAgent status report · ${dateTime(entries[0]?.occurredAt)}`);
    expect(items[1]).toHaveTextContent(`Start succeeded${dateTime(entries[1]?.occurredAt)}`);
  });
});
