import { describe, expect, it } from 'vitest';

import type { Operation } from '../api/types';
import { activity, deployment } from '../test/fixtures';
import { describe as describeEntry } from './ActivityFeed';
import { EMPTY_VALUES, toRequest, validate } from './DeploymentForm';
import { deploymentStatus } from './DeploymentStatus';

function operation(overrides: Partial<Operation>): Operation {
  return {
    commandId: 'e5f6a7b8-2c3d-4e4f-a051-627384950617',
    type: 'WORKLOAD_START',
    status: 'SUCCEEDED',
    attempts: 1,
    errorCode: null,
    createdAt: '2026-12-29T09:00:00Z',
    completedAt: '2026-12-29T09:00:10Z',
    ...overrides,
  };
}

describe('deploymentStatus', () => {
  it('is running when the Agent reported it running', () => {
    expect(deploymentStatus(deployment())).toEqual({ type: 'success', text: 'Running' });
  });

  it('is starting or restarting while its command is active', () => {
    expect(deploymentStatus(deployment({ lastOperation: operation({ status: 'CLAIMED' }) })).text).toBe('Starting');
    expect(
      deploymentStatus(deployment({ lastOperation: operation({ type: 'WORKLOAD_RESTART', status: 'PENDING' }) })).text,
    ).toBe('Restarting');
  });

  it('is starting after a successful start until the next report', () => {
    expect(
      deploymentStatus(deployment({ observedState: null, observedAt: null, lastOperation: operation({}) })),
    ).toEqual({ type: 'pending', text: 'Starting' });
    expect(
      deploymentStatus(
        deployment({ observedState: 'EXITED', observedAt: '2026-12-29T09:00:05Z', lastOperation: operation({}) }),
      ).text,
    ).toBe('Starting');
  });

  it('has failed when its last command failed or expired', () => {
    expect(deploymentStatus(deployment({ lastOperation: operation({ status: 'FAILED' }) }))).toEqual({
      type: 'error',
      text: 'Failed',
    });
    expect(deploymentStatus(deployment({ lastOperation: operation({ status: 'EXPIRED' }) })).text).toBe('Failed');
  });

  it('has exited when the Agent reported an exit after the start', () => {
    expect(
      deploymentStatus(deployment({ observedState: 'EXITED', observedAt: '2026-12-29T09:05:00Z' })),
    ).toEqual({ type: 'warning', text: 'Exited' });
  });

  it('is stopping until the Agent reports the stop, then stopped', () => {
    expect(
      deploymentStatus(deployment({ desiredState: 'STOPPED', lastOperation: operation({ type: 'WORKLOAD_STOP', status: 'PENDING' }) })).text,
    ).toBe('Stopping');
    expect(deploymentStatus(deployment({ desiredState: 'STOPPED', observedState: 'RUNNING', lastOperation: null })).text).toBe(
      'Stopping',
    );
    expect(
      deploymentStatus(deployment({ desiredState: 'STOPPED', observedState: 'EXITED', lastOperation: operation({ type: 'WORKLOAD_STOP' }) })),
    ).toEqual({ type: 'stopped', text: 'Stopped' });
    expect(
      deploymentStatus(deployment({ desiredState: 'STOPPED', lastOperation: operation({ type: 'WORKLOAD_STOP', status: 'FAILED' }) })).text,
    ).toBe('Stop failed');
  });
});

describe('activity entries', () => {
  it('say what happened in words', () => {
    const entries = activity().entries.map(describeEntry);

    expect(entries.map((entry) => entry.title)).toEqual([
      'Container running',
      'Start succeeded',
      'Released v2',
      'Start failed after 3 attempts',
      'Released v1',
    ]);
    expect(entries[0]?.detail).toBe('Agent status report');
    expect(entries[2]?.detail).toBe('nginx:alpine');
    expect(entries[3]?.detail).toBe('IMAGE_PULL_FAILED');
    expect(entries[3]?.variant).toBe('error');
  });
});

describe('deployment form rules', () => {
  const valid = { ...EMPTY_VALUES, project: 'shop', application: 'web', image: 'nginx:alpine' };

  it('accepts a complete deployment without a port', () => {
    expect(validate(valid)).toEqual({});
    expect(toRequest(valid)).toEqual({
      project: 'shop',
      application: 'web',
      image: 'nginx:alpine',
      cpuMillicores: 250,
      memoryMib: 128,
    });
  });

  it('sends both ports or neither', () => {
    expect(validate({ ...valid, hostPort: '18080' })).toEqual({
      containerPort: 'From 1 to 65535, with a host port.',
    });
    expect(toRequest({ ...valid, hostPort: '18080', containerPort: '80' })).toMatchObject({
      hostPort: 18080,
      containerPort: 80,
    });
  });

  it('points at each field that breaks its rule', () => {
    const errors = validate({
      project: 'Shop',
      application: '-web',
      image: 'https://registry/nginx:1',
      cpuMillicores: '5',
      memoryMib: '1.5',
      hostPort: '0',
      containerPort: '70000',
    });

    expect(Object.keys(errors).sort()).toEqual(
      ['application', 'containerPort', 'cpuMillicores', 'hostPort', 'image', 'memoryMib', 'project'].sort(),
    );
    expect(errors.image).toBe('An image has no URL scheme.');
  });

  it('accepts the limits of the Control Plane and refuses beyond them', () => {
    expect(validate({ ...valid, cpuMillicores: '10', memoryMib: '6' })).toEqual({});
    expect(validate({ ...valid, cpuMillicores: '1024000', memoryMib: '16777216' })).toEqual({});
    expect(Object.keys(validate({ ...valid, cpuMillicores: '1024001', memoryMib: '16777217' }))).toEqual([
      'cpuMillicores',
      'memoryMib',
    ]);
    expect(validate({ ...valid, application: 'a'.repeat(63) })).toEqual({});
    expect(Object.keys(validate({ ...valid, application: 'a'.repeat(64) }))).toEqual(['application']);
  });
});
