"use client";

/* eslint-disable react-hooks/set-state-in-effect */

import {
  Alert,
  Avatar,
  Button,
  Card,
  Empty,
  Form,
  Input,
  List,
  Modal,
  Popconfirm,
  Select,
  Space,
  Spin,
  Tag,
  Tooltip,
  Upload,
  message
} from 'antd';
import ImgCrop from 'antd-img-crop';
import {
  CameraOutlined,
  CheckCircleOutlined,
  CloseCircleOutlined,
  InfoCircleOutlined,
  LogoutOutlined,
  PlusOutlined,
  SearchOutlined,
  TeamOutlined,
  UsergroupAddOutlined
} from '@ant-design/icons';
import axios from 'axios';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { readStoredUser } from '@/utils/auth';
import { userDisplayName, userSearchLabel, type UserSearchResult } from '@/types/user';

type TeamMember = UserSearchResult;

interface Team {
  teamId: number;
  teamName: string;
  introduce?: string;
  teamAvatarUrl?: string;
  teamImageId?: number | null;
  leaderId: number;
  leaderName?: string;
  myStatus: string;
  members?: TeamMember[];
}

type UserProfile = UserSearchResult;

interface EventTeamsProps {
  userId: number;
  allowCreate?: boolean;
}

// Public team events require accepted invitations before the captain may submit a signup.
const EventTeams = ({ userId, allowCreate = false }: EventTeamsProps) => {
  const [teams, setTeams] = useState<Team[]>([]);
  const [createOpen, setCreateOpen] = useState(false);
  const [editOpen, setEditOpen] = useState(false);
  const [inviteOpen, setInviteOpen] = useState(false);
  const [editingTeam, setEditingTeam] = useState<Team | null>(null);
  const [currentTeamId, setCurrentTeamId] = useState<number | null>(null);
  const [teamAvatarUrl, setTeamAvatarUrl] = useState('');
  const [teamAvatarFileId, setTeamAvatarFileId] = useState<number | null>(null);
  const [fetchingUser, setFetchingUser] = useState(false);
  const [userOptions, setUserOptions] = useState<UserProfile[]>([]);
  const [selectedInviteUser, setSelectedInviteUser] = useState<number | null>(null);
  const [createForm] = Form.useForm();
  const [editForm] = Form.useForm();
  const [loadError, setLoadError] = useState('');
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const searchSequence = useRef(0);
  const pendingAction = useRef(false);

  const currentUser = readStoredUser();
  const isOwnProfile = Number(currentUser?.userId) === Number(userId);

  const fetchTeams = useCallback(async () => {
    if (!isOwnProfile) return;
    setLoading(true);
    setLoadError('');
    try {
      const res = await axios.get<{ code: number; data?: Team[]; msg?: string }>('/api/team/my-teams');
      if (res.data.code !== 200) throw new Error(res.data.msg || '队伍列表加载失败');
      setTeams(res.data.data || []);
    } catch (error) {
      setLoadError(axios.isAxiosError(error) ? error.response?.data?.msg || '公开赛事队伍加载失败，请重试。'
        : error instanceof Error ? error.message : '公开赛事队伍加载失败，请重试。');
    } finally {
      setLoading(false);
    }
  }, [isOwnProfile]);

  useEffect(() => {
    void fetchTeams();
  }, [fetchTeams]);

  const submitTeamAction = async (path: string, data: object, success: string, close?: () => void) => {
    if (pendingAction.current) return;
    pendingAction.current = true;
    setSaving(true);
    try {
      const res = await axios.post<{ code: number; msg?: string }>(`/api/team/${path}`, data);
      if (res.data.code !== 200) return message.error(res.data.msg || '操作失败');
      message.success(success);
      close?.();
      await fetchTeams();
    } catch (error) {
      message.error(axios.isAxiosError(error) && error.response?.data?.msg || '无法确认操作结果，请刷新队伍列表。');
      await fetchTeams();
    } finally {
      pendingAction.current = false;
      setSaving(false);
    }
  };

  const joinedTeams = useMemo(() => teams.filter(team => team.myStatus === '1'), [teams]);
  const pendingTeams = useMemo(() => teams.filter(team => team.myStatus === '0'), [teams]);

  const ensureNormalAccount = () => {
    if (currentUser && currentUser.accountStatus && currentUser.accountStatus !== 'normal') {
      message.error('账号状态异常，无法进行该操作');
      return false;
    }
    return true;
  };

  const handleCreateTeam = async (values: { teamName: string; introduce?: string }) => {
    if (!ensureNormalAccount()) return;
    await submitTeamAction('create', values, '创建成功', () => {
      setCreateOpen(false);
      createForm.resetFields();
    });
  };

  const openEditModal = (team: Team) => {
    setEditingTeam(team);
    editForm.setFieldsValue(team);
    setTeamAvatarUrl(team.teamAvatarUrl || '');
    setTeamAvatarFileId(team.teamImageId || null);
    setEditOpen(true);
  };

  const handleAvatarUpload = async (file: File) => {
    const formData = new FormData();
    formData.append('file', file);
    formData.append('uploaderId', String(userId));
    try {
      const res = await axios.post<{ code: number; data?: number; msg?: string }>('/api/file/upload', formData);
      if (res.data.code !== 200 || !res.data.data) return message.error(res.data.msg || '上传失败');
      setTeamAvatarFileId(res.data.data);
      const reader = new FileReader();
      reader.onload = event => setTeamAvatarUrl(String(event.target?.result || ''));
      reader.readAsDataURL(file);
      message.success('头像上传成功');
    } catch {
      message.error('头像上传失败，请重试。');
    }
  };

  const handleUpdateTeam = async (values: { teamName: string; introduce?: string }) => {
    if (!editingTeam) return;
    await submitTeamAction('update', {
      teamId: editingTeam.teamId,
      teamName: values.teamName,
      introduce: values.introduce,
      teamImageId: teamAvatarFileId
    }, '更新成功', () => setEditOpen(false));
  };

  const handleUserSearch = async (value: string) => {
    const seq = ++searchSequence.current;
    const keyword = value.trim();
    setUserOptions([]);
    if (keyword.length < 2) {
      setFetchingUser(false);
      return;
    }
    setFetchingUser(true);
    try {
      const res = await axios.get<{ code: number; data?: UserProfile[] }>('/api/user/search', { params: { keyword } });
      if (seq !== searchSequence.current) return;
      if (res.data.code !== 200) throw new Error();
      const members = teams.find(team => team.teamId === currentTeamId)?.members || [];
      const joined = new Set([userId, ...members.map(member => member.userId)]);
      setUserOptions((res.data.data || []).filter(user => !joined.has(user.userId)));
    } catch {
      if (seq === searchSequence.current) message.error('昵称搜索失败，请重试。');
    } finally {
      if (seq === searchSequence.current) setFetchingUser(false);
    }
  };

  const openInviteModal = (teamId: number) => {
    searchSequence.current++;
    setFetchingUser(false);
    setCurrentTeamId(teamId);
    setSelectedInviteUser(null);
    setUserOptions([]);
    setInviteOpen(true);
  };

  const handleSendInvite = async () => {
    if (!selectedInviteUser || !currentTeamId) {
      message.warning('请先选择要邀请的用户');
      return;
    }
    if (!ensureNormalAccount()) return;
    await submitTeamAction('invite', {
      teamId: currentTeamId, targetUserId: selectedInviteUser,
    }, '邀请已发送', () => setInviteOpen(false));
  };

  const handleInviteResponse = async (teamId: number, accept: boolean) => {
    if (accept && !ensureNormalAccount()) return;
    await submitTeamAction('handle-invite', { teamId, accept }, accept ? '已加入队伍' : '已拒绝');
  };

  const handleRemoveMember = (teamId: number, memberId: number) =>
    submitTeamAction('remove', { teamId, memberId }, '操作成功');

  const handleDisbandTeam = (teamId: number) => submitTeamAction('disband', { teamId }, '队伍已解散');

  if (!isOwnProfile) return null;
  if (loadError) return <Alert showIcon type="warning" title={loadError} action={<Button onClick={fetchTeams}>重试</Button>} />;
  if (loading && !teams.length) return <Spin />;
  if (!allowCreate && !teams.length) return null;

  return (
    <div className="team-manager">
      {isOwnProfile && pendingTeams.length > 0 && (
        <div className="team-section">
          <div className="panel-title-row">
            <strong>待处理邀请</strong>
            <Tag color="warning">{pendingTeams.length}</Tag>
          </div>
          <div className="team-grid">
            {pendingTeams.map(team => (
              <Card className="soft-panel team-card" variant="borderless" key={team.teamId}>
                <strong>{team.teamName}</strong>
                <p>队长：{team.leaderName || '未知'}</p>
                <Space>
                  <Popconfirm title="确定加入？" onConfirm={() => handleInviteResponse(team.teamId, true)}>
                    <Button className="bits-primary-button" size="small" icon={<CheckCircleOutlined />}>同意</Button>
                  </Popconfirm>
                  <Popconfirm title="确定拒绝？" onConfirm={() => handleInviteResponse(team.teamId, false)}>
                    <Button danger size="small" icon={<CloseCircleOutlined />}>拒绝</Button>
                  </Popconfirm>
                </Space>
              </Card>
            ))}
          </div>
        </div>
      )}

      {(allowCreate || joinedTeams.length > 0) && <div className="panel-title-row">
        <strong>公开赛事队伍</strong>
        {allowCreate && (
          <Button className="bits-primary-button" icon={<PlusOutlined />} onClick={() => ensureNormalAccount() && setCreateOpen(true)}>
            创建参赛队伍
          </Button>
        )}
      </div>}

      {joinedTeams.length ? (
        <List
          grid={{ gutter: 16, xs: 1, sm: 1, md: 2 }}
          dataSource={joinedTeams}
          renderItem={team => {
            const isLeader = team.leaderId === userId;
            return (
              <List.Item>
                <Card
                  className="soft-panel team-card"
                  variant="borderless"
                  title={<Space><Avatar shape="square" src={team.teamAvatarUrl} icon={<TeamOutlined />} /> <span>{team.teamName}</span></Space>}
                  extra={isLeader ? <Tag color="gold">队长</Tag> : <Tag color="processing">队员</Tag>}
                >
                  <p>{team.introduce || '暂无介绍'}</p>
                  <div className="team-members">
                    {(team.members || []).map(member => (
                      <Tooltip title={userSearchLabel(member)} key={member.userId}>
                        <span className="team-member-avatar">
                          <Avatar src={member.avatarUrl}>{userDisplayName(member)[0]}</Avatar>
                          {isLeader && isOwnProfile && member.userId !== userId && (
                            <Popconfirm title={`踢出 ${userDisplayName(member)}？`} onConfirm={() => handleRemoveMember(team.teamId, member.userId)}>
                              <CloseCircleOutlined />
                            </Popconfirm>
                          )}
                        </span>
                      </Tooltip>
                    ))}
                  </div>
                  {isOwnProfile && (
                    <Space className="team-actions" wrap>
                      {isLeader ? (
                        <>
                          <Button onClick={() => openEditModal(team)}>设置</Button>
                          <Button onClick={() => openInviteModal(team.teamId)}>邀请</Button>
                          <Popconfirm title="确定解散队伍？" onConfirm={() => handleDisbandTeam(team.teamId)}>
                            <Button danger>解散</Button>
                          </Popconfirm>
                        </>
                      ) : (
                        <Popconfirm title="确定退出队伍？" onConfirm={() => handleRemoveMember(team.teamId, userId)}>
                          <Button danger icon={<LogoutOutlined />}>退队</Button>
                        </Popconfirm>
                      )}
                    </Space>
                  )}
                </Card>
              </List.Item>
            );
          }}
        />
      ) : allowCreate && !pendingTeams.length ? <Empty description="暂无公开赛事队伍" /> : null}

      {allowCreate && <Modal title="创建参赛队伍" open={createOpen} onCancel={() => setCreateOpen(false)} onOk={() => createForm.submit()} confirmLoading={saving} destroyOnHidden>
        <Form form={createForm} onFinish={handleCreateTeam} layout="vertical">
          <Form.Item name="teamName" label="队伍名称" rules={[{ required: true, whitespace: true, message: '请输入队伍名称' }]}><Input maxLength={15} showCount className="bits-input" /></Form.Item>
          <Form.Item name="introduce" label="队伍宣言"><Input.TextArea className="bits-input" rows={3} maxLength={100} showCount /></Form.Item>
        </Form>
      </Modal>}

      <Modal title="编辑队伍信息" open={editOpen} onCancel={() => setEditOpen(false)} onOk={() => editForm.submit()} confirmLoading={saving} destroyOnHidden>
        <Form form={editForm} onFinish={handleUpdateTeam} layout="vertical">
          <div className="avatar-edit-zone">
            <ImgCrop rotationSlider aspect={1} quality={0.8} modalTitle="裁剪队伍头像">
              <Upload showUploadList={false} beforeUpload={file => { handleAvatarUpload(file); return false; }}>
                <button className="avatar-edit-button" type="button">
                  <Avatar size={96} src={teamAvatarUrl} icon={<TeamOutlined />} />
                  <span><CameraOutlined /></span>
                </button>
              </Upload>
            </ImgCrop>
          </div>
          <Form.Item name="teamName" label="队伍名称" rules={[{ required: true, whitespace: true, message: '请输入队伍名称' }]}><Input maxLength={15} showCount className="bits-input" /></Form.Item>
          <Form.Item name="introduce" label="队伍宣言"><Input.TextArea className="bits-input" rows={3} maxLength={100} showCount /></Form.Item>
        </Form>
      </Modal>

      <Modal title="邀请新成员" open={inviteOpen} onCancel={() => setInviteOpen(false)} onOk={handleSendInvite} okText="发送邀请" confirmLoading={saving} destroyOnHidden>
        <Select
          showSearch
          placeholder="输入至少 2 个字符的昵称搜索"
          filterOption={false}
          onSearch={handleUserSearch}
          onChange={value => setSelectedInviteUser(Number(value))}
          notFoundContent={fetchingUser ? <Spin size="small" /> : <Empty description="暂无用户" />}
          style={{ width: '100%' }}
          suffixIcon={<SearchOutlined />}
          value={selectedInviteUser || undefined}
          options={userOptions.map(user => ({
            value: user.userId,
            label: (
              <Space>
                <Avatar size="small" src={user.avatarUrl} icon={<UsergroupAddOutlined />} />
                <span>{userSearchLabel(user)}</span>
              </Space>
            )
          }))}
        />
        <p className="team-modal-tip"><InfoCircleOutlined /> 按昵称搜索已认证用户。邀请发出后，队员确认加入方可随队报名。</p>
      </Modal>
    </div>
  );
};

export default EventTeams;
