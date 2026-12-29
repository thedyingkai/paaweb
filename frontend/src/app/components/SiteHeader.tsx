"use client";

import { usePathname } from 'next/navigation';
import AuthNav from './AuthNav';
import Link from 'next/link';
import { Button, Drawer, Dropdown } from 'antd';
import { DownOutlined, MenuOutlined } from '@ant-design/icons';
import { useEffect, useState } from 'react';
import { readStoredUser, type StoredUserInfo } from '@/utils/auth';
import TeamBrand from './TeamBrand';

interface SiteHeaderProps {
  transparent?: boolean;
  onBrandClick?: () => void;
}

type NavItem = { href: string; label: string };
const adminRoles = ['supper_admin', 'super_admin', 'stu_admin', 'department', 'school_admin'];
const publicTeamLinks = [
  { href: '/intro', label: '校队简介' }, { href: '/member', label: '校队成员' },
  { href: '/join-team', label: '申请入队' }, { href: '/certificate', label: '证书' },
];
const trainingLinks = [
  { href: '/training', label: '培训' }, { href: '/tracker', label: '训练记录' }, { href: '/rank', label: '积分排名' },
];
const sections = {
  home: { href: '/', label: '首页' },
  notice: { href: '/notice', label: '公告' },
  competitions: { href: '/competitions', label: '赛事' },
  honor: { href: '/honor', label: '荣誉墙' },
  community: { href: '/community', label: '交流区' },
};

const SiteHeader = ({ transparent = false, onBrandClick }: SiteHeaderProps) => {
  const pathname = usePathname();
  const [user, setUser] = useState<StoredUserInfo | null>(null);
  const isAdmin = !!user && adminRoles.includes(user.role || '') && user.accountStatus === 'normal';
  const userId = Number(user?.userId);
  const profileHref = Number.isSafeInteger(userId) && userId > 0 ? `/profile/${userId}` : null;
  const [mobileOpen, setMobileOpen] = useState(false);

  useEffect(() => {
    const readUser = () => setUser(readStoredUser());
    readUser();
    window.addEventListener('storage', readUser);
    window.addEventListener('auth-state-change', readUser);
    return () => {
      window.removeEventListener('storage', readUser);
      window.removeEventListener('auth-state-change', readUser);
    };
  }, []);

  const isActive = (path: string) => pathname === path || (path !== '/' && pathname.startsWith(path + '/'));
  const activeLink = (path: string) => isActive(path) ||
    (path === '/notice' && (isActive('/news') || isActive('/publicity'))) ||
    (path === '/competitions' && (isActive('/contest') || isActive('/standings'))) ||
    (path === '/honor' && isActive('/history-awards'));
  const currentPage = (path: string) => pathname === path ? 'page' : activeLink(path) ? 'location' : undefined;
  const navStyle = (active: boolean): React.CSSProperties => ({
    color: transparent ? (active ? '#fff' : 'rgba(255,255,255,.82)') : (active ? '#1677ff' : '#486174'),
    fontWeight: active ? 700 : 500,
  });
  const section = ({href, label}: NavItem) => (
    <Link href={href} aria-current={currentPage(href)} style={navStyle(activeLink(href))}>{label}</Link>
  );
  const group = (label: string, links: NavItem[]) => (
    <Dropdown trigger={['hover', 'click']} menu={{
      items: links.map(item => ({ key: item.href, label: <Link href={item.href} aria-current={currentPage(item.href)}>{item.label}</Link> })),
      selectedKeys: links.filter(item => isActive(item.href)).map(item => item.href),
    }}>
      <button type="button" aria-haspopup="menu" className="site-nav-dropdown-trigger" style={navStyle(links.some(item => isActive(item.href)))}>
        {label} <DownOutlined style={{ fontSize: 10 }} />
      </button>
    </Dropdown>
  );
  const closeMobile = () => setMobileOpen(false);
  const teamLinks = user
    ? [...publicTeamLinks, { href: '/team-planner', label: '组队与报名' }]
    : publicTeamLinks;
  const mobileLinks = [
    ...Object.values(sections), ...teamLinks, ...trainingLinks,
    ...(profileHref ? [{ href: profileHref, label: '个人主页' }] : []),
    { href: '/team-space', label: '参赛档案' },
    ...(isAdmin ? [{ href: '/admin', label: '控制面板' }] : []),
  ];

  return (
    <header className={`site-header auth-page-header ${transparent ? 'transparent-header' : ''}`}>
      <Link href="/" className="site-brand" aria-label="北京电子科技学院 ACM 校队首页"
        onNavigate={onBrandClick ? e => { e.preventDefault(); onBrandClick(); } : undefined}>
        <TeamBrand priority />
      </Link>
      <div className="site-header-right">
        <nav className="site-nav-links" aria-label="主导航">
          {section(sections.home)}
          {group('校队', teamLinks)}
          {section(sections.notice)}
          {section(sections.competitions)}
          {group('训练', trainingLinks)}
          {section(sections.honor)}
          {section(sections.community)}
        </nav>
        <AuthNav user={user} isAdmin={isAdmin} profileHref={profileHref} />
        <Button
          className="site-mobile-menu-button header-icon-button"
          type="text"
          icon={<MenuOutlined />}
          aria-label="打开导航"
          aria-expanded={mobileOpen}
          aria-haspopup="dialog"
          onClick={() => setMobileOpen(true)}
        />
      </div>
      <Drawer
        className="site-mobile-drawer"
        title={<TeamBrand size={44} />}
        placement="right"
        size="min(90vw, 320px)"
        open={mobileOpen}
        onClose={closeMobile}
      >
        <nav className="site-mobile-nav" aria-label="主导航">
          {mobileLinks.map((item) => (
            <Link key={item.href} href={item.href} onClick={closeMobile} aria-current={currentPage(item.href)} className={activeLink(item.href) ? 'is-active' : ''}>
              {item.label}
            </Link>
          ))}
        </nav>
        {!user && (
          <div className="site-mobile-account-actions">
            <Link href="/login" onClick={closeMobile}>登录</Link>
            <Link href="/register" onClick={closeMobile}>注册账号</Link>
          </div>
        )}
      </Drawer>
    </header>
  );
};

export default SiteHeader;
