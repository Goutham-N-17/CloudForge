import Alert from '@cloudscape-design/components/alert';
import Box from '@cloudscape-design/components/box';
import Button from '@cloudscape-design/components/button';
import CopyToClipboard from '@cloudscape-design/components/copy-to-clipboard';
import FormField from '@cloudscape-design/components/form-field';
import Header from '@cloudscape-design/components/header';
import Input from '@cloudscape-design/components/input';
import Modal from '@cloudscape-design/components/modal';
import SpaceBetween from '@cloudscape-design/components/space-between';
import Table from '@cloudscape-design/components/table';
import { useState } from 'react';

import type { IssuedProjectToken, ProjectTokenList } from '../api/types';
import { useApiAction } from '../api/useApiAction';
import { useApiGet } from '../api/useApiGet';
import { dateTime } from '../format';

type Token = ProjectTokenList['tokens'][number];

export function lifetimeError(days: string): string | undefined {
  const value = /^\d+$/.test(days.trim()) ? Number(days) : NaN;
  return value >= 1 && value <= 365 ? undefined : 'Whole days from 1 to 365.';
}

/**
 * The access tokens of one project: issue, list and revoke. A new
 * token is shown once, in the dialog that issued it, and kept nowhere.
 */
export function ProjectTokens({ project }: { project: string }) {
  const [generation, setGeneration] = useState(0);
  const tokens = useApiGet<ProjectTokenList>(`/api/v1/projects/${encodeURIComponent(project)}/tokens`, generation);
  const issue = useApiAction<IssuedProjectToken>();
  const revoke = useApiAction<null>();
  const [asking, setAsking] = useState(false);
  const [days, setDays] = useState('30');
  const [issued, setIssued] = useState<IssuedProjectToken | null>(null);
  const [revoking, setRevoking] = useState<Token | null>(null);

  async function doIssue() {
    if (lifetimeError(days)) return;
    const result = await issue.run('POST', `/api/v1/projects/${encodeURIComponent(project)}/tokens`, {
      body: { lifetimeDays: Number(days) },
    });
    if (result) {
      setAsking(false);
      setIssued(result);
      setGeneration((value) => value + 1);
    }
  }

  async function doRevoke(token: Token) {
    const result = await revoke.run('DELETE', `/api/v1/projects/${encodeURIComponent(project)}/tokens/${token.tokenId}`);
    if (result !== undefined) {
      setRevoking(null);
      setGeneration((value) => value + 1);
    }
  }

  return (
    <SpaceBetween size="l">
      {tokens.error && (
        <Alert type="error" header="The tokens could not be read">
          {tokens.error.message}
        </Alert>
      )}
      <Table<Token>
        header={
          <Header
            variant="h2"
            counter={tokens.data ? `(${tokens.data.tokens.length})` : undefined}
            description={`Tokens that act for ${project} only: its databases and storage`}
            actions={<Button onClick={() => setAsking(true)}>Issue token</Button>}
          >
            Access tokens
          </Header>
        }
        items={tokens.data?.tokens ?? []}
        loading={tokens.loading && !tokens.data}
        loadingText="Loading tokens"
        trackBy="tokenId"
        columnDefinitions={[
          { id: 'id', header: 'Token ID', cell: (token) => token.tokenId, isRowHeader: true },
          { id: 'created', header: 'Issued', cell: (token) => dateTime(token.createdAt) },
          { id: 'expires', header: 'Expires', cell: (token) => dateTime(token.expiresAt) },
          {
            id: 'actions',
            header: 'Actions',
            cell: (token) => (
              <Button variant="inline-link" ariaLabel={`Revoke ${token.tokenId}`} onClick={() => setRevoking(token)}>
                Revoke
              </Button>
            ),
          },
        ]}
        empty={<Box textAlign="center">No valid tokens</Box>}
      />

      <Modal
        visible={asking}
        onDismiss={() => setAsking(false)}
        header={`Issue a token for ${project}`}
        footer={
          <Box float="right">
            <SpaceBetween direction="horizontal" size="xs">
              <Button variant="link" onClick={() => setAsking(false)}>
                Cancel
              </Button>
              <Button variant="primary" loading={issue.busy} disabled={Boolean(lifetimeError(days))} onClick={() => void doIssue()}>
                Issue
              </Button>
            </SpaceBetween>
          </Box>
        }
      >
        <SpaceBetween size="m">
          {issue.error && (
            <Alert type="error">
              {issue.error.message} ({issue.error.code})
            </Alert>
          )}
          <FormField label="Lifetime (days)" errorText={lifetimeError(days)}>
            <Input value={days} onChange={({ detail }) => setDays(detail.value)} inputMode="numeric" />
          </FormField>
        </SpaceBetween>
      </Modal>

      <Modal
        visible={issued !== null}
        onDismiss={() => setIssued(null)}
        header="Token issued"
        footer={
          <Box float="right">
            <Button variant="primary" onClick={() => setIssued(null)}>
              Done
            </Button>
          </Box>
        }
      >
        {issued && (
          <SpaceBetween size="m">
            <Alert type="warning">Copy the token now. It is not shown again, and the dashboard keeps no copy.</Alert>
            <CopyToClipboard
              variant="inline"
              textToCopy={issued.token}
              copyButtonAriaLabel="Copy the token"
              copySuccessText="Token copied"
              copyErrorText="The token could not be copied"
            />
            <Box variant="small">Expires {dateTime(issued.expiresAt)}</Box>
          </SpaceBetween>
        )}
      </Modal>

      <Modal
        visible={revoking !== null}
        onDismiss={() => setRevoking(null)}
        header="Revoke this token?"
        footer={
          <Box float="right">
            <SpaceBetween direction="horizontal" size="xs">
              <Button variant="link" onClick={() => setRevoking(null)}>
                Cancel
              </Button>
              <Button variant="primary" loading={revoke.busy} onClick={() => revoking && void doRevoke(revoking)}>
                Revoke
              </Button>
            </SpaceBetween>
          </Box>
        }
      >
        <SpaceBetween size="m">
          {revoke.error && (
            <Alert type="error">
              {revoke.error.message} ({revoke.error.code})
            </Alert>
          )}
          <Box>Requests with token {revoking?.tokenId} are refused from now on.</Box>
        </SpaceBetween>
      </Modal>
    </SpaceBetween>
  );
}
