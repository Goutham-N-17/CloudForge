import Box from '@cloudscape-design/components/box';
import StatusIndicator from '@cloudscape-design/components/status-indicator';
import { lazy, Suspense } from 'react';
import { Route, Routes } from 'react-router-dom';

import { SignIn } from './pages/SignIn';
import { useSession } from './session/session';

// Each page is a file of its own, loaded the first time it is opened,
// so the sign-in page does not wait for the code of every page.
const pages = {
  Audit: () => import('./pages/Audit'),
  Dashboard: () => import('./pages/Dashboard'),
  Databases: () => import('./pages/Databases'),
  DeploymentDetail: () => import('./pages/DeploymentDetail'),
  Deployments: () => import('./pages/Deployments'),
  NodeDetail: () => import('./pages/NodeDetail'),
  Nodes: () => import('./pages/Nodes'),
  NewDeployment: () => import('./pages/NewDeployment'),
  NotFound: () => import('./pages/NotFound'),
  ProjectAccess: () => import('./pages/ProjectAccess'),
  Projects: () => import('./pages/Projects'),
};

/** Loads the code of every page, for example before tests that open them. */
export function loadPages(): Promise<unknown[]> {
  return Promise.all(Object.values(pages).map((load) => load()));
}

const Audit = lazy(() => pages.Audit().then((page) => ({ default: page.Audit })));
const Dashboard = lazy(() => pages.Dashboard().then((page) => ({ default: page.Dashboard })));
const Databases = lazy(() => pages.Databases().then((page) => ({ default: page.Databases })));
const DeploymentDetail = lazy(() => pages.DeploymentDetail().then((page) => ({ default: page.DeploymentDetail })));
const Deployments = lazy(() => pages.Deployments().then((page) => ({ default: page.Deployments })));
const NodeDetail = lazy(() => pages.NodeDetail().then((page) => ({ default: page.NodeDetail })));
const Nodes = lazy(() => pages.Nodes().then((page) => ({ default: page.Nodes })));
const NewDeployment = lazy(() => pages.NewDeployment().then((page) => ({ default: page.NewDeployment })));
const NotFound = lazy(() => pages.NotFound().then((page) => ({ default: page.NotFound })));
const ProjectAccess = lazy(() => pages.ProjectAccess().then((page) => ({ default: page.ProjectAccess })));
const Projects = lazy(() => pages.Projects().then((page) => ({ default: page.Projects })));

/** Without a token every path shows the sign-in page. */
export function App() {
  const { token } = useSession();

  if (token === null) {
    return <SignIn />;
  }

  return (
    <Suspense
      fallback={
        <Box padding="xxl" textAlign="center">
          <StatusIndicator type="loading">Loading the page</StatusIndicator>
        </Box>
      }
    >
      <Routes>
        <Route path="/" element={<Dashboard />} />
        <Route path="/nodes" element={<Nodes />} />
        <Route path="/nodes/:nodeId" element={<NodeDetail />} />
        <Route path="/deployments" element={<Deployments />} />
        <Route path="/deployments/new" element={<NewDeployment />} />
        <Route path="/deployments/:deploymentId" element={<DeploymentDetail />} />
        <Route path="/projects" element={<Projects />} />
        <Route path="/projects/:project/access" element={<ProjectAccess />} />
        <Route path="/databases" element={<Databases />} />
        <Route path="/audit" element={<Audit />} />
        <Route path="*" element={<NotFound />} />
      </Routes>
    </Suspense>
  );
}
