import AppLayout from '@cloudscape-design/components/app-layout';
import BreadcrumbGroup from '@cloudscape-design/components/breadcrumb-group';
import SideNavigation, { type SideNavigationProps } from '@cloudscape-design/components/side-navigation';
import TopNavigation from '@cloudscape-design/components/top-navigation';
import { useState, type ReactNode } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';

import { useSession } from '../session/session';

export interface Crumb {
  text: string;
  href: string;
}

/** The pages of the side navigation, in order. */
export const NAVIGATION: SideNavigationProps.Item[] = [
  { type: 'link', text: 'Dashboard', href: '/' },
  { type: 'link', text: 'Projects', href: '/projects' },
  { type: 'link', text: 'Deployments', href: '/deployments' },
  { type: 'link', text: 'Nodes', href: '/nodes' },
  { type: 'link', text: 'Databases', href: '/databases' },
  { type: 'divider' },
  { type: 'link', text: 'Audit', href: '/audit' },
];

/** The page of the side navigation a path belongs to, for example /nodes for /nodes/{id}. */
export function sectionOf(pathname: string): string {
  const segment = pathname.split('/')[1];
  return segment ? `/${segment}` : '/';
}

interface ShellProps {
  breadcrumbs: Crumb[];
  children: ReactNode;
}

/**
 * The frame of every page: the top bar with the product name and
 * sign out, the side navigation and the breadcrumbs.
 */
export function Shell({ breadcrumbs, children }: ShellProps) {
  const { signOut } = useSession();
  const navigate = useNavigate();
  const location = useLocation();
  const [navigationOpen, setNavigationOpen] = useState(true);

  function follow(event: CustomEvent<{ href: string; external?: boolean }>) {
    if (!event.detail.external) {
      event.preventDefault();
      navigate(event.detail.href);
    }
  }

  return (
    <>
      <div id="top-navigation" style={{ position: 'sticky', top: 0, zIndex: 1002 }}>
        <TopNavigation
          identity={{
            href: '/',
            title: 'CloudForge',
            onFollow: (event) => {
              event.preventDefault();
              navigate('/');
            },
          }}
          utilities={[
            {
              type: 'button',
              text: 'Sign out',
              iconName: 'unlocked',
              ariaLabel: 'Sign out',
              // Kept on the bar at every width rather than in the menu
              // of a narrow screen, so signing out is always one click.
              disableUtilityCollapse: true,
              onClick: () => signOut(),
            },
          ]}
        />
      </div>
      <AppLayout
        headerSelector="#top-navigation"
        navigationOpen={navigationOpen}
        onNavigationChange={({ detail }) => setNavigationOpen(detail.open)}
        navigation={
          <SideNavigation
            header={{ text: 'Platform', href: '/' }}
            activeHref={sectionOf(location.pathname)}
            items={NAVIGATION}
            onFollow={follow}
          />
        }
        breadcrumbs={
          <BreadcrumbGroup
            items={[{ text: 'CloudForge', href: '/' }, ...breadcrumbs]}
            ariaLabel="Breadcrumbs"
            onFollow={follow}
          />
        }
        toolsHide
        content={children}
        ariaLabels={{
          navigation: 'Side navigation',
          navigationClose: 'Close the side navigation',
          navigationToggle: 'Open the side navigation',
        }}
      />
    </>
  );
}
