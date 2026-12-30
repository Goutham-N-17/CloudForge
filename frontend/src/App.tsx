import { Route, Routes } from 'react-router-dom';

import { Dashboard } from './pages/Dashboard';
import { DeploymentDetail } from './pages/DeploymentDetail';
import { Deployments } from './pages/Deployments';
import { NodeDetail } from './pages/NodeDetail';
import { Nodes } from './pages/Nodes';
import { NewDeployment } from './pages/NewDeployment';
import { NotFound } from './pages/NotFound';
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
      <Route path="*" element={<NotFound />} />
    </Routes>
  );
}
