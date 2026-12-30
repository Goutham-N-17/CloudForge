import Box from '@cloudscape-design/components/box';
import Icon, { type IconProps } from '@cloudscape-design/components/icon';
import SpaceBetween from '@cloudscape-design/components/space-between';

import type { ActivityEntry, CommandType } from '../api/types';
import { dateTime, words } from '../format';

const COMMAND_WORDS: Record<CommandType, string> = {
  WORKLOAD_START: 'Start',
  WORKLOAD_STOP: 'Stop',
  WORKLOAD_RESTART: 'Restart',
  NO_OP: 'No-op',
};

export interface Described {
  icon: IconProps.Name;
  variant: IconProps.Variant;
  title: string;
  detail: string | null;
}

/** What an entry of the activity of a deployment says, in words. */
export function describe(entry: ActivityEntry): Described {
  switch (entry.kind) {
    case 'RELEASE':
      return {
        icon: 'upload',
        variant: 'normal',
        title: `Released v${entry.releaseNumber ?? '?'}`,
        detail: entry.image,
      };
    case 'COMMAND': {
      const type = entry.commandType ? COMMAND_WORDS[entry.commandType] : 'Command';
      const status = entry.commandStatus ?? 'PENDING';
      const attempts = entry.attempts && entry.attempts > 1 ? ` after ${entry.attempts} attempts` : '';
      if (status === 'SUCCEEDED') {
        return { icon: 'status-positive', variant: 'success', title: `${type} succeeded${attempts}`, detail: null };
      }
      if (status === 'FAILED' || status === 'EXPIRED') {
        return {
          icon: 'status-negative',
          variant: 'error',
          title: `${type} ${status === 'FAILED' ? 'failed' : 'expired'}${attempts}`,
          detail: entry.errorCode,
        };
      }
      if (status === 'CANCELLED') {
        return { icon: 'status-stopped', variant: 'subtle', title: `${type} cancelled`, detail: null };
      }
      return {
        icon: 'status-in-progress',
        variant: 'normal',
        title: `${type} ${status === 'PENDING' ? 'waiting for the Agent' : words(status).toLowerCase()}`,
        detail: null,
      };
    }
    case 'STATE': {
      const source = entry.source === 'INVENTORY' ? 'Agent inventory' : 'Agent status report';
      if (entry.observedState === 'RUNNING') {
        return { icon: 'status-positive', variant: 'success', title: 'Container running', detail: source };
      }
      if (entry.observedState === 'EXITED') {
        return {
          icon: 'status-warning',
          variant: 'warning',
          title: entry.exitCode === null ? 'Container exited' : `Container exited with code ${entry.exitCode}`,
          detail: source,
        };
      }
      return {
        icon: 'status-info',
        variant: 'subtle',
        title: `Container ${entry.observedState ? words(entry.observedState).toLowerCase() : 'unknown'}`,
        detail: source,
      };
    }
    default:
      return { icon: 'status-info', variant: 'subtle', title: 'Unknown entry', detail: null };
  }
}

/** The activity of a deployment as a feed, newest first. */
export function ActivityFeed({ entries, empty = 'No activity yet' }: { entries: ActivityEntry[]; empty?: string }) {
  if (entries.length === 0) {
    return <Box color="text-body-secondary">{empty}</Box>;
  }
  return (
    <ul aria-label="Activity" style={{ listStyle: 'none', margin: 0, padding: 0 }}>
      <SpaceBetween size="m">
        {entries.map((entry, index) => {
          const text = describe(entry);
          return (
            <li key={`${entry.kind}-${entry.occurredAt}-${entry.commandId ?? index}`}>
              <SpaceBetween direction="horizontal" size="s" alignItems="start">
                <Icon name={text.icon} variant={text.variant} />
                <div>
                  <Box fontWeight="bold">{text.title}</Box>
                  {text.detail && <Box variant="small">{text.detail}</Box>}
                  <Box variant="small" color="text-body-secondary">
                    {dateTime(entry.occurredAt)}
                  </Box>
                </div>
              </SpaceBetween>
            </li>
          );
        })}
      </SpaceBetween>
    </ul>
  );
}
