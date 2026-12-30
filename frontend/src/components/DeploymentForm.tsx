import Alert from '@cloudscape-design/components/alert';
import Button from '@cloudscape-design/components/button';
import ColumnLayout from '@cloudscape-design/components/column-layout';
import Form from '@cloudscape-design/components/form';
import FormField from '@cloudscape-design/components/form-field';
import Input from '@cloudscape-design/components/input';
import SpaceBetween from '@cloudscape-design/components/space-between';
import { useRef, useState, type ReactNode } from 'react';

import type { Deployment, DeploymentCreate } from '../api/types';
import { newIdempotencyKey, useApiAction } from '../api/useApiAction';

export interface DeploymentValues {
  project: string;
  application: string;
  image: string;
  cpuMillicores: string;
  memoryMib: string;
  hostPort: string;
  containerPort: string;
}

export const EMPTY_VALUES: DeploymentValues = {
  project: '',
  application: '',
  image: '',
  cpuMillicores: '250',
  memoryMib: '128',
  hostPort: '',
  containerPort: '',
};

const NAME = /^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$/;

function whole(value: string): number | null {
  return /^\d+$/.test(value.trim()) ? Number(value.trim()) : null;
}

function inRange(value: string, min: number, max: number): boolean {
  const number = whole(value);
  return number !== null && number >= min && number <= max;
}

/**
 * The rules of POST /api/v1/deployments, checked before sending so
 * that the form can point at the field; the Control Plane checks them
 * again and has the last word.
 */
export function validate(values: DeploymentValues): Partial<Record<keyof DeploymentValues, string>> {
  const errors: Partial<Record<keyof DeploymentValues, string>> = {};
  for (const field of ['project', 'application'] as const) {
    if (!NAME.test(values[field])) {
      errors[field] = '1 to 63 lowercase letters, digits or inner hyphens.';
    }
  }
  if (!values.image.trim()) {
    errors.image = 'Enter an image with a tag or a digest, for example nginx:alpine.';
  } else if (values.image.includes('://')) {
    errors.image = 'An image has no URL scheme.';
  }
  if (!inRange(values.cpuMillicores, 10, 1024000)) {
    errors.cpuMillicores = 'From 10 to 1024000 millicores.';
  }
  if (!inRange(values.memoryMib, 6, 16777216)) {
    errors.memoryMib = 'From 6 to 16777216 MiB.';
  }
  const host = values.hostPort.trim();
  const container = values.containerPort.trim();
  if (host || container) {
    if (!inRange(host, 1, 65535)) errors.hostPort = 'From 1 to 65535, with a container port.';
    if (!inRange(container, 1, 65535)) errors.containerPort = 'From 1 to 65535, with a host port.';
  }
  return errors;
}

export function toRequest(values: DeploymentValues): DeploymentCreate {
  const request: DeploymentCreate = {
    project: values.project,
    application: values.application,
    image: values.image.trim(),
    cpuMillicores: Number(values.cpuMillicores),
    memoryMib: Number(values.memoryMib),
  };
  if (values.hostPort.trim()) {
    request.hostPort = Number(values.hostPort);
    request.containerPort = Number(values.containerPort);
  }
  return request;
}

interface Props {
  initial: DeploymentValues;
  /** Project and application are fixed when deploying a new release of one. */
  fixedNames?: boolean;
  submitText: string;
  description?: ReactNode;
  onCreated: (deployment: Deployment) => void;
  onCancel?: () => void;
}

export function DeploymentForm({ initial, fixedNames = false, submitText, description, onCreated, onCancel }: Props) {
  const [values, setValues] = useState(initial);
  const [shown, setShown] = useState(false);
  const action = useApiAction<Deployment>();
  // One key per content: retrying the same content is answered with the
  // first result, and changed content gets a new key.
  const key = useRef<{ content: string; key: string } | null>(null);
  const errors = validate(values);
  const invalid = Object.keys(errors).length > 0;

  function set(field: keyof DeploymentValues) {
    return ({ detail }: { detail: { value: string } }) => setValues((previous) => ({ ...previous, [field]: detail.value }));
  }

  function error(field: keyof DeploymentValues): string | undefined {
    return shown ? errors[field] : undefined;
  }

  async function submit() {
    setShown(true);
    if (invalid) {
      return;
    }
    const request = toRequest(values);
    const content = JSON.stringify(request);
    if (key.current?.content !== content) {
      key.current = { content, key: newIdempotencyKey() };
    }
    const created = await action.run('POST', '/api/v1/deployments', {
      body: request,
      idempotencyKey: key.current.key,
    });
    if (created) {
      key.current = null;
      onCreated(created);
    }
  }

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        void submit();
      }}
    >
      <Form
        actions={
          <SpaceBetween direction="horizontal" size="xs">
            {onCancel && (
              <Button formAction="none" variant="link" onClick={onCancel}>
                Cancel
              </Button>
            )}
            <Button variant="primary" loading={action.busy}>
              {submitText}
            </Button>
          </SpaceBetween>
        }
        errorText={action.error ? `${action.error.message}${action.error.code ? ` (${action.error.code})` : ''}` : undefined}
      >
        <SpaceBetween size="l">
          {description && <Alert type="info">{description}</Alert>}
          <ColumnLayout columns={2}>
            <FormField label="Project" errorText={error('project')}>
              <Input value={values.project} onChange={set('project')} disabled={fixedNames} placeholder="shop" />
            </FormField>
            <FormField label="Application" errorText={error('application')}>
              <Input value={values.application} onChange={set('application')} disabled={fixedNames} placeholder="web" />
            </FormField>
          </ColumnLayout>
          <FormField
            label="Image"
            description="A repository with a tag or a sha256 digest"
            errorText={error('image')}
          >
            <Input value={values.image} onChange={set('image')} placeholder="nginx:alpine" />
          </FormField>
          <ColumnLayout columns={2}>
            <FormField label="CPU (millicores)" description="1000 millicores are one core" errorText={error('cpuMillicores')}>
              <Input value={values.cpuMillicores} onChange={set('cpuMillicores')} inputMode="numeric" />
            </FormField>
            <FormField label="Memory (MiB)" errorText={error('memoryMib')}>
              <Input value={values.memoryMib} onChange={set('memoryMib')} inputMode="numeric" />
            </FormField>
            <FormField
              label={
                <span>
                  Host port <i>- optional</i>
                </span>
              }
              errorText={error('hostPort')}
            >
              <Input value={values.hostPort} onChange={set('hostPort')} inputMode="numeric" />
            </FormField>
            <FormField
              label={
                <span>
                  Container port <i>- optional</i>
                </span>
              }
              errorText={error('containerPort')}
            >
              <Input value={values.containerPort} onChange={set('containerPort')} inputMode="numeric" />
            </FormField>
          </ColumnLayout>
        </SpaceBetween>
      </Form>
    </form>
  );
}
