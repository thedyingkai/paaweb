"use client";

import { usePathname } from 'next/navigation';
import AuthNav from './AuthNav';
import Link from 'next/link';
import { Button, Drawer, Dropdown } from 'antd';
import { DownOutlined, MenuOutlined } from '@ant-design/icons';
import { useEffect, useState } from 'react';
import { readStoredUser } from '@/utils/auth';
import TeamBrand from './TeamBrand';

interface SiteHeaderProps {
  transparent?: boolean;
  onBrandClick?: () => void;
}

type NavItem = { href: string; label: string };
const publicTeamLinks = [
  { href: '/intro', label: '校队简介' }, { href: '/member', label: '校队成员' },
  { href: '/join-team', label: '申请入队' }, { href: '/certificate', label: '证书' },
];
const trainingLinks = [
  { href: '/training', label: '培训' }, { href: '/tracker', label: '训练记录' }, { href: '/rank', label: '积分排名' },
];

const SiteHeader = ({ transparent = false, onBrandClick }: SiteHeaderProps) => {
  const pathname = usePathname();
  const [isAdmin, setIsAdmin] = useState(false);
  const [isAuthenticated, setIsAuthenticated] = useState(false);
  const [profileUserId, setProfileUserId] = useState<number | null>(null);
  const [mobileOpen, setMobileOpen] = useState(false);

  useEffect(() => {
    const checkAdmin = () => {
      const u = readStoredUser();
      const allowedRoles = ['supper_admin', 'super_admin', 'stu_admin', 'department', 'school_admin'];
      setIsAuthenticated(!!u);
      const userId = Number(u?.userId);
      setProfileUserId(Number.isFinite(userId) && userId > 0 ? userId : null);
      setIsAdmin(!!(u && allowedRoles.includes(u.role || '')));
    };
    checkAdmin();
    window.addEventListener('storage', checkAdmin);
    window.addEventListener('auth-state-change', checkAdmin);
    return () => {
      window.removeEventListener('storage', checkAdmin);
      window.removeEventListener('auth-state-change', checkAdmin);
    };
  }, []);

  const handleBrandClick = (e: React.MouseEvent) => {
    if (onBrandClick) {
      e.preventDefault();
      onBrandClick();
    }
  };

  const isActive = (path: string) => pathname === path || (path !== '/' && pathname.startsWith(path + '/'));
  const activeLink = (path: string) => isActive(path) ||
    (path === '/notice' && (isActive('/news') || isActive('/publicity')));
  const navStyle = (active: boolean): React.CSSProperties => ({
    color: transparent ? (active ? '#fff' : 'rgba(255,255,255,.82)') : (active ? '#1677ff' : '#486174'),
    fontWeight: active ? 700 : 500,
  });
  const group = (label: string, links: NavItem[]) => (
    <Dropdown trigger={['hover', 'click']} menu={{
      items: links.map(item => ({ key: item.href, label: <Link href={item.href}>{item.label}</Link> })),
      selectedKeys: links.filter(item => isActive(item.href)).map(item => item.href),
    }}>
      <button type="button" aria-haspopup="menu" className="site-nav-dropdown-trigger" style={navStyle(links.some(item => isActive(item.href)))}>
        {label} <DownOutlined style={{ fontSize: 10 }} />
      </button>
    </Dropdown>
  );
  const closeMobile = () => setMobileOpen(false);
  const teamLinks = isAuthenticated
    ? [...publicTeamLinks, { href: '/team-planner', label: '组队与报名' }]
    : publicTeamLinks;
  const mobileLinks = [
    { href: '/', label: '首页' }, { href: '/notice', label: '公告' }, { href: '/competitions', label: '赛事' },
    { href: '/honor', label: '荣誉墙' }, { href: '/community', label: '交流区' },
    ...teamLinks, ...trainingLinks,
    ...(isAuthenticated && profileUserId ? [{ href: '/profile/' + profileUserId, label: '个人主页' }] : []),
    { href: '/team-space', label: '参赛档案' },
    ...(isAdmin ? [{ href: '/admin', label: '控制面板' }] : []),
  ];

  return (
    <header className={`site-header auth-page-header ${transparent ? 'transparent-header' : ''}`}>
      <Link href="/" className="site-brand" onClick={handleBrandClick}>
        <TeamBrand priority />
      </Link>
      <div className="site-header-right">
        <nav className="site-nav-links" aria-label="主导航">
          <Link href="/" style={navStyle(isActive('/'))}>首页</Link>
          {group('校队', teamLinks)}
          <Link href="/notice" style={navStyle(activeLink('/notice'))}>公告</Link>
          <Link href="/competitions" style={navStyle(isActive('/competitions') || isActive('/contest'))}>赛事</Link>
          {group('训练', trainingLinks)}
          <Link href="/honor" style={navStyle(isActive('/honor'))}>荣誉墙</Link>
          <Link href="/community" style={navStyle(isActive('/community'))}>交流区</Link>
        </nav>
        <AuthNav isAdmin={isAdmin} />
        <Button
          className="site-mobile-menu-button header-icon-button"
          type="text"
          icon={<MenuOutlined />}
          aria-label="打开导航"
          onClick={() => setMobileOpen(true)}
        />
      </div>
      <Drawer
        className="site-mobile-drawer"
        title={<TeamBrand size={44} />}
        placement="right"
        width="min(86vw, 320px)"
        open={mobileOpen}
        onClose={closeMobile}
      >
        <nav className="site-mobile-nav">
          {mobileLinks.map((item) => (
            <Link key={item.href} href={item.href} onClick={closeMobile} className={activeLink(item.href) ? 'is-active' : ''}>
              {item.label}
            </Link>
          ))}
        </nav>
        {!isAuthenticated && (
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
