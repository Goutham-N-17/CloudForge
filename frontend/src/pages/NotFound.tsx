import Box from '@cloudscape-design/components/box';
import ContentLayout from '@cloudscape-design/components/content-layout';
import Header from '@cloudscape-design/components/header';
import Link from '@cloudscape-design/components/link';
import { useNavigate } from 'react-router-dom';

import { Shell } from '../layout/Shell';

export function NotFound() {
  const navigate = useNavigate();
  return (
    <Shell breadcrumbs={[{ text: 'Not found', href: '#' }]}>
      <ContentLayout header={<Header variant="h1">Page not found</Header>}>
        <Box>
          This page does not exist.{' '}
          <Link
            href="/"
            onFollow={(event) => {
              event.preventDefault();
              navigate('/');
            }}
          >
            Go to the dashboard
          </Link>
          .
        </Box>
      </ContentLayout>
    </Shell>
  );
}
