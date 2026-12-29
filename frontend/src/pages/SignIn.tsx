import Alert from '@cloudscape-design/components/alert';
import Box from '@cloudscape-design/components/box';
import Button from '@cloudscape-design/components/button';
import Container from '@cloudscape-design/components/container';
import Form from '@cloudscape-design/components/form';
import FormField from '@cloudscape-design/components/form-field';
import Header from '@cloudscape-design/components/header';
import Input from '@cloudscape-design/components/input';
import SpaceBetween from '@cloudscape-design/components/space-between';
import { useState, type FormEvent } from 'react';

import { ApiError, apiGet } from '../api/client';
import { useSession } from '../session/session';

/** An operator-only read: it answers 200 only for the operator token. */
export const TOKEN_CHECK_PATH = '/api/v1/overview?days=1';

export function SignIn() {
  const { signIn, endedBecause } = useSession();
  const [token, setToken] = useState('');
  const [checking, setChecking] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submit(event: FormEvent) {
    event.preventDefault();
    const value = token.trim();
    if (value === '') {
      setError('Enter the operator token.');
      return;
    }
    setChecking(true);
    setError(null);
    try {
      await apiGet(TOKEN_CHECK_PATH, value);
      setToken('');
      signIn(value);
    } catch (failure) {
      if (failure instanceof ApiError && failure.unauthorized) {
        setError('The Control Plane refused this token.');
      } else if (failure instanceof ApiError) {
        setError(failure.message);
      } else {
        setError('The token could not be checked.');
      }
    } finally {
      setChecking(false);
    }
  }

  return (
    <Box padding={{ top: 'xxxl', horizontal: 'l' }}>
      <div style={{ maxWidth: 520, margin: '0 auto' }}>
        <form onSubmit={submit}>
          <Form
            header={
              <Header variant="h1" description="Platform dashboard of the Control Plane">
                CloudForge
              </Header>
            }
            actions={
              <Button variant="primary" formAction="submit" loading={checking}>
                Sign in
              </Button>
            }
          >
            <Container>
              <SpaceBetween size="l">
                {endedBecause && (
                  <Alert type="warning" statusIconAriaLabel="Warning">
                    {endedBecause}
                  </Alert>
                )}
                {error && (
                  <Alert type="error" statusIconAriaLabel="Error">
                    {error}
                  </Alert>
                )}
                <FormField
                  label="Operator token"
                  description="The token whose hash the Control Plane holds in CLOUDFORGE_OPERATOR_TOKEN_HASH."
                  constraintText="Kept in the memory of this page only: reloading or closing the page signs you out."
                >
                  <Input
                    type="password"
                    value={token}
                    onChange={({ detail }) => setToken(detail.value)}
                    autoComplete={false}
                    disableBrowserAutocorrect
                    ariaLabel="Operator token"
                  />
                </FormField>
              </SpaceBetween>
            </Container>
          </Form>
        </form>
      </div>
    </Box>
  );
}
