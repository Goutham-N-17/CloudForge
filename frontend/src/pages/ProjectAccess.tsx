import ContentLayout from '@cloudscape-design/components/content-layout';
import Header from '@cloudscape-design/components/header';
import { useParams } from 'react-router-dom';

import { ProjectTokens } from '../components/ProjectTokens';
import { Shell } from '../layout/Shell';

/** The access tokens of one project. */
export function ProjectAccess() {
  const { project = '' } = useParams();
  return (
    <Shell
      breadcrumbs={[
        { text: 'Projects', href: '/projects' },
        { text: project, href: `/projects/${encodeURIComponent(project)}/access` },
      ]}
    >
      <ContentLayout header={<Header variant="h1">{`Access to ${project}`}</Header>}>
        <ProjectTokens project={project} />
      </ContentLayout>
    </Shell>
  );
}
