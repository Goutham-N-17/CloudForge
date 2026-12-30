import { Route, Routes } from 'react-router-dom';

import { Audit } from './pages/Audit';
import { Dashboard } from './pages/Dashboard';
import { Databases } from './pages/Databases';
import { DeploymentDetail } from './pages/DeploymentDetail';
import { Deployments } from './pages/Deployments';
import { NodeDetail } from './pages/NodeDetail';
import { Nodes } from './pages/Nodes';
import { NewDeployment } from './pages/NewDeployment';
import { NotFound } from './pages/NotFound';
import { ProjectAccess } from './pages/ProjectAccess';
import { Projects } from './pages/Projects';
import { SignIn } from './pages/SignIn';
import { useSession } from './session/session';

/** Without a token every path shows the sign-in page. */
export function App() {
  const { token } = useSession();

  if (token === null) {
    return <SignIn />;
  }

  return (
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
  );
}
