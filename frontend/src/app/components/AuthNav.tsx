"use client";

import { Avatar, Button, Dropdown, Space, Tooltip } from 'antd';
import type { MenuProps } from 'antd';
import { LoginOutlined, LogoutOutlined, SearchOutlined, UserAddOutlined, UserOutlined } from '@ant-design/icons';
import { useRouter } from 'next/navigation';
import { logout, type StoredUserInfo } from '@/utils/auth';

import NotificationCenter from './NotificationCenter';

interface AuthNavProps {
  user: StoredUserInfo | null;
  isAdmin: boolean;
  profileHref: string | null;
}

const AuthNav = ({ user, isAdmin, profileHref }: AuthNavProps) => {
  const router = useRouter();

  if (!user) {
    return (
      <Space className="auth-nav" size={10}>
        <Tooltip title="全站搜索">
          <Button
            className="header-icon-button"
            shape="circle"
            icon={<SearchOutlined />}
            aria-label="全站搜索"
            onClick={() => router.push('/search')}
          />
        </Tooltip>
        <Button className="bits-ghost-button" icon={<LoginOutlined />} onClick={() => router.push('/login')}>
          登录
        </Button>
        <Button className="bits-primary-button" icon={<UserAddOutlined />} onClick={() => router.push('/register')}>
          注册
        </Button>
      </Space>
    );
  }

  const name = user.userName || user.realName || user.userAccount || '用户';
  const items: MenuProps['items'] = [
    ...(isAdmin ? [{ key: 'admin', label: '控制面板', onClick: () => router.push('/admin') }] : []),
    { key: 'team-space', label: '参赛档案', onClick: () => router.push('/team-space') },
    ...(profileHref ? [{
      key: 'profile',
      icon: <UserOutlined />,
      label: '个人主页',
      onClick: () => router.push(profileHref),
    }] : []),
    {
      key: 'logout',
      icon: <LogoutOutlined />,
      danger: true,
      label: '退出登录',
      onClick: () => {
        // 退出登录必须同时让服务端会话失效，否则会话仍然有效可被复用。
        void logout().finally(() => router.push('/'));
      }
    }
  ];

  return (
    <Space className="auth-nav" size={18} align="center">
      <Tooltip title="全站搜索">
        <Button
          className="header-icon-button"
          shape="circle"
          icon={<SearchOutlined />}
          aria-label="全站搜索"
          onClick={() => router.push('/search')}
        />
      </Tooltip>
      {user.userId && <NotificationCenter key={user.userId} userId={user.userId} />}
      <Dropdown menu={{ items }} trigger={['click']} placement="bottomRight">
        <button className="auth-user-trigger" type="button" aria-label="账户菜单" aria-haspopup="menu">
          <Avatar src={user.avatarUrl} icon={<UserOutlined />} size={34} />
          <span className="auth-user-name" title={name}>{name}</span>
        </button>
      </Dropdown>
    </Space>
  );
};

export default AuthNav;
