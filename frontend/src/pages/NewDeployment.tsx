import Container from '@cloudscape-design/components/container';
import ContentLayout from '@cloudscape-design/components/content-layout';
import Header from '@cloudscape-design/components/header';
import { useNavigate } from 'react-router-dom';

import { DeploymentForm, EMPTY_VALUES } from '../components/DeploymentForm';
import { Shell } from '../layout/Shell';

/** Deploys an image as release 1 of a new application, or the next release of one. */
export function NewDeployment() {
  const navigate = useNavigate();
  return (
    <Shell
      breadcrumbs={[
        { text: 'Deployments', href: '/deployments' },
        { text: 'Create deployment', href: '/deployments/new' },
      ]}
    >
      <ContentLayout
        header={
          <Header variant="h1" description="The Control Plane places it on a node with room for it and starts it">
            Create deployment
          </Header>
        }
      >
        <Container>
          <DeploymentForm
            initial={EMPTY_VALUES}
            submitText="Deploy"
            onCreated={(deployment) => navigate(`/deployments/${deployment.deploymentId}`)}
            onCancel={() => navigate('/deployments')}
          />
        </Container>
      </ContentLayout>
    </Shell>
  );
}
