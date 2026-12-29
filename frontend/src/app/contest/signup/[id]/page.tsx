"use client";

/* eslint-disable react-hooks/set-state-in-effect */

import {
  Alert,
  Button,
  Card,
  Descriptions,
  Divider,
  Image,
  Input,
  Form,
  Modal,
  Popconfirm,
  Result,
  Select,
  Skeleton,
  Space,
  Switch,
  Tag,
  Typography,
  message
} from 'antd';
import {
  ArrowLeftOutlined,
  DownloadOutlined,
  PaperClipOutlined,
  SmileOutlined,
  TeamOutlined,
  TrophyOutlined
} from '@ant-design/icons';
import axios from 'axios';
import { eventInstant } from '@/lib/competitions';
import { ojBindingFields } from '@/lib/ojBinding';
import { eventPhase, eventSignupPeriod, eventSignupCount, eventTimeText, signupWindow } from '@/utils/eventSignup';
import { useParams, useRouter } from 'next/navigation';
import { useCallback, useEffect, useRef, useState } from 'react';
import AdvisorInput, { advisorText } from '@/app/components/AdvisorInput';
import { readStoredUser } from '@/utils/auth';
import { contestTypeText } from '@/utils/contestDisplay';
import ActivityLayout from '../../ContestNav';
import MarkdownContent from '../../../components/content/MarkdownContent';
import { ArchivedResultLinks } from '../../results/ArchivedResults';
import SignupIdPhoto from './SignupIdPhoto';
import EventTeams from '../EventTeams';

const { Title } = Typography;

const asText = (value: unknown, fallback = '-') => {
  if (Array.isArray(value)) return value.filter(Boolean).join('、') || fallback;
  if (value === null || value === undefined || value === '') return fallback;
  return String(value);
};

const signupTypeText = (value: unknown) => {
  if (value === 'team') return '团队赛';
  if (value === 'personal') return '个人赛';
  return asText(value);
};

const groupText = (value: unknown, isTeam?: boolean) => {
  const text = asText(value, '');
  if (!text) return '-';
  const map: Record<string, string> = {
    official: isTeam ? '正式队伍' : '正式参赛',
    star: isTeam ? '打星队伍' : '打星参赛',
    girl: '女生队伍',
    '0': '否',
    '1': '是',
  };
  return map[text] || text;
};

const previewMembers = (previewData: Record<string, unknown> | null) => {
  const members = previewData?.members;
  return Array.isArray(members) ? members as Record<string, unknown>[] : [];
};

interface EventDetail {
  signupMode?: string;
  status: number;
  eventId: number;
  name: string;
  type?: string;
  isTeam?: number;
  termName?: string;
  categoryName?: string;
  signupStart: string;
  signupEnd: string | null;
  eventStart: string;
  eventEnd: string;
  signupCount: number;
  maxSignup: number | null;
  minMember?: number;
  maxMember?: number;
  description?: string;
  attachments?: { fileId: string; name: string }[];
  admissionTicketOpen?: boolean;
}

export default function SignupDetailPage() {
  const { id } = useParams<{ id: string }>();
  const [user, setUser] = useState(readStoredUser);

  useEffect(() => {
    const sync = () => setUser(readStoredUser());
    const stored = (e: StorageEvent) => {
      if (e.key === 'user_info' || e.key === null) sync();
    };
    sync();
    window.addEventListener('storage', stored);
    window.addEventListener('auth-state-change', sync);
    window.addEventListener('pageshow', sync);
    return () => {
      window.removeEventListener('storage', stored);
      window.removeEventListener('auth-state-change', sync);
      window.removeEventListener('pageshow', sync);
    };
  }, []);

  // Route or account changes must discard the previous entrant's private details and open forms.
  return <SignupDetail key={`${id}-${user?.userId}-${user?.accountStatus}`} id={id} user={user} />;
}

function SignupDetail({ id, user }: { id: string; user: ReturnType<typeof readStoredUser> }) {
  const router = useRouter();
  const userId = user?.userId;
  const accountStatus = user?.accountStatus;
  const [form] = Form.useForm();
  const [data, setData] = useState<EventDetail | null>(null);
  const squad = data?.signupMode === 'squad';
  const nowcoder = squad && data?.type === 'NOWCODER';
  const [eligible, setEligible] = useState<boolean | null>();
  const [uid, setUid] = useState('');
  const [uidTouched, setUidTouched] = useState(false);
  const uidError = !nowcoder ? '' : !uid.trim() ? '请填写参赛牛客 UID' :
    /^[1-9]\d{0,17}$/.test(uid.trim()) ? '' : '请填写牛客个人主页中的 1 至 18 位数字 UID，首位不能为 0。';
  const showUidError = !!uidError && (uidTouched || !!uid.trim());
  const [signupInfo, setSignupInfo] = useState<Record<string, unknown> | null>(null);
  const [myTeams, setMyTeams] = useState<Record<string, unknown>[]>([]);
  const [signupOpen, setSignupOpen] = useState(false);
  const [manageTeams, setManageTeams] = useState(false);
  const [previewOpen, setPreviewOpen] = useState(false);
  const [previewData, setPreviewData] = useState<Record<string, unknown> | null>(null);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [now, setNow] = useState(() => Date.now());
  const [loadError, setLoadError] = useState('');
  const [signupError, setSignupError] = useState('');
  const request = useRef({ seq: 0 });

  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, []);

  const refresh = useCallback(async () => {
    const seq = ++request.current.seq;
    setLoading(true);
    setLoadError('');
    setSignupError('');
    try {
      const res = await axios.get(`/api/event/detail/${id}`);
      if (seq !== request.current.seq) return;
      const detail: EventDetail | undefined = res.data.data;
      if (res.data.code !== 200 || !detail) {
        setLoadError(res.data.msg || '赛事详情加载失败');
        return;
      }
      setData(detail);
      if (!userId) return;
      const isSquad = detail.signupMode === 'squad';
      const [signup, membership, profile] = await Promise.all([
        axios.get('/api/event/my-signup-detail', { params: { eventId: detail.eventId } }).catch(() => null),
        isSquad && accountStatus === 'normal' ? axios.get('/api/team-space/me').catch(() => null) : null,
        isSquad && detail.type === 'NOWCODER' ? axios.get(`/api/user/profile/${userId}`).catch(() => null) : null,
      ]);
      if (seq !== request.current.seq) return;
      if (isSquad) {
        setEligible(membership?.data?.code === 200 && Number(membership.data.data?.userId) === Number(userId)
          ? membership.data.data.teamMember === true : null);
        setUid(String(profile?.data?.data?.newcoderId || ''));
      }
      const result = signup?.data;
      if (result?.code === 200 && result.data?.status) {
        setSignupInfo(result.data);
      } else {
        setSignupInfo(null);
        const unmatched = detail.signupMode === 'roster' && result?.code === 403;
        if (!unmatched && result?.msg !== '未报名') {
          setSignupError(result?.msg || '未能获取本人报名状态，请重试。');
        }
      }
    } catch {
      if (seq === request.current.seq) setLoadError('赛事详情加载失败，请稍后重试。');
    } finally {
      if (seq === request.current.seq) setLoading(false);
    }
  }, [id, userId, accountStatus]);

  useEffect(() => {
    const requests = request.current;
    void refresh();
    return () => { requests.seq++; };
  }, [refresh]);

  const status = data ? eventPhase(data, now) : null;
  const signupEnded = !!data?.signupEnd && now >= eventInstant(data.signupEnd);
  const blocked = data?.status === 1 ? signupWindow(data, now) : '暂未开放报名';
  const canSignup = data && !loading && !loadError && !signupError && !blocked && data.signupMode !== 'roster';
  const signupButtonText = blocked || '立即报名';

  const openSignup = async () => {
    if (!user) return router.push('/login');
    if (!canSignup) return;
    if (user.accountStatus !== 'normal') return message.error('账号状态异常，未进行认证或受限');
    if (data.isTeam === 1) {
      setSubmitting(true);
      try {
        const res = await axios.get('/api/team/my-teams');
        if (res.data.code !== 200) return message.error(res.data.msg || '队伍列表加载失败');
        const teams = (res.data.data || []).filter((team: Record<string, unknown>) =>
          team.myStatus === '1' && Number(team.leaderId) === Number(user.userId));
        if (!teams.length) return setManageTeams(true);
        setMyTeams(teams);
      } catch {
        return message.error('队伍列表加载失败，请稍后重试。');
      } finally {
        setSubmitting(false);
      }
    }
    setSignupOpen(true);
  };

  const buildPayload = async () => {
    if (squad) return { eventId: data.eventId, ...(nowcoder && { nowcoderUid: uid.trim() }) };
    const values = await form.validateFields();
    let teamType = values.xcpcType || 'official';
    let isRanking = values.isRanking ? 1 : 0;
    if (data?.type === 'GPLT') teamType = values.gpltGroup;
    if (data?.type === 'LANQIAO') teamType = values.lanqiaoGroup;
    if (!['GPLT', 'LANQIAO'].includes(data?.type || '')) isRanking = ['official', 'girl'].includes(teamType) ? 1 : 0;
    return { eventId: data?.eventId, teamId: values.teamId, advisor: advisorText(values.advisor), isRanking, teamType };
  };

  const previewSignup = async () => {
    if (!canSignup || submitting) return;
    if (uidError) { setUidTouched(true); return; }
    setSubmitting(true);
    try {
      const payload = await buildPayload();
      const res = await axios.post('/api/event/signup-preview', payload);
      if (res.data.code === 200) {
        setPreviewData(res.data.data);
        setPreviewOpen(true);
      } else message.error(res.data.msg || '预览失败');
    } catch (error) {
      if (error && typeof error === 'object' && 'errorFields' in error) return;
      message.error(axios.isAxiosError(error) && error.response?.data?.msg || '报名预览失败，请重试');
    } finally {
      setSubmitting(false);
    }
  };

  const confirmSignup = async () => {
    if (!canSignup || submitting) return;
    if (uidError) { setUidTouched(true); setPreviewOpen(false); return; }
    setSubmitting(true);
    try {
      const payload = await buildPayload();
      const res = await axios.post('/api/event/signup', payload);
      if (res.data.code === 200) {
        message.success(squad ? '校队报名已确认' : '报名已提交，等待审核');
        setSignupOpen(false);
        setPreviewOpen(false);
        await refresh();
      } else message.error(res.data.msg || '报名失败');
    } catch (error) {
      message.error(axios.isAxiosError(error) && error.response?.data?.msg || '未能确认报名状态，请刷新后查看');
    } finally {
      setSubmitting(false);
    }
  };

  const cancelSignup = async () => {
    if (!data || !user || submitting) return;
    if (data.signupEnd && Date.now() >= eventInstant(data.signupEnd)) {
      setNow(Date.now());
      return message.warning('报名已结束，无法取消报名');
    }
    setSubmitting(true);
    try {
      const res = await axios.post('/api/event/cancel', { eventId: data.eventId });
      if (res.data.code !== 200) return message.error(res.data.msg || '取消失败');
      message.success('已取消报名');
      await refresh();
    } catch {
      message.error('未能确认取消结果，请刷新后查看报名状态。');
    } finally {
      setSubmitting(false);
    }
  };

  const eventEnded = status?.status === 'ended';
  const signupStatus = String(signupInfo?.status || 'none');
  const signed = signupStatus === 'approved' || signupStatus === 'pending';
  const myMemberInfo = previewMembers(signupInfo).find(member => String(member.userId) === String(userId));
  const canCancel = data?.isTeam !== 1 || myMemberInfo?.captain === true;
  const credentialList = Array.isArray(signupInfo?.memberCredentials) ? signupInfo.memberCredentials : [];
  const hasAdmissionTicketInfo = Boolean(data?.admissionTicketOpen) && !eventEnded && signupStatus === 'approved' && (
    Boolean(signupInfo?.contestAccount && signupInfo?.contestPassword && signupInfo?.seatNumber)
    || credentialList.some((item) => {
      const credential = item as Record<string, unknown>;
      return Boolean(credential.contestAccount && credential.contestPassword && credential.seatNumber);
    })
  );

  const downloadAdmissionTicket = async () => {
    if (!data) return;
    try {
      const response = await axios.get('/api/event/admission-ticket', {
        params: { eventId: data.eventId },
        responseType: 'blob',
      });
      const url = window.URL.createObjectURL(response.data);
      const link = document.createElement('a');
      link.href = url;
      link.download = `${data.name}_参赛证明.pdf`;
      document.body.appendChild(link);
      link.click();
      document.body.removeChild(link);
      window.setTimeout(() => window.URL.revokeObjectURL(url), 30_000);
    } catch (error: unknown) {
      const blob = (error as { response?: { data?: Blob } })?.response?.data;
      const text = blob instanceof Blob ? await blob.text() : '';
      message.error(text || '参赛证明下载失败');
    }
  };

  return (
    <ActivityLayout>
      <section className="activity-content">
        <Button className="bits-ghost-button" icon={<ArrowLeftOutlined />} onClick={() => router.push('/competitions')} style={{ marginBottom: 16 }}>返回赛事列表</Button>
        <Skeleton loading={loading} active paragraph={{ rows: 8 }}>
          {loadError ? <Alert showIcon type="error" title={loadError} action={<Button onClick={refresh}>重试</Button>} /> : data && (
            <Card className="content-main-card intro-content-card" variant="borderless" style={{ width: 'min(980px, 100%)', margin: '0 auto' }}>
              <div className="activity-detail-heading" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 16, flexWrap: 'wrap', gap: 12 }}>
                <Title level={2} style={{ margin: 0, overflowWrap: 'anywhere' }}>{data.name}</Title>
                <Space wrap>{squad ? <Tag color="blue">仅限现役校队成员</Tag> : <Button className="bits-ghost-button" icon={<TeamOutlined />} onClick={() => router.push(`/contest/signup/${id}/list`)}>报名名单公示</Button>}<Tag color={status?.color}>{status?.text}</Tag></Space>
              </div>
              <Space wrap className="activity-meta-row" style={{ marginBottom: 20 }}>
                <Tag color={data.isTeam ? 'purple' : 'blue'}>{data.isTeam ? '团队赛' : '个人赛'}</Tag>
                {data.type && <Tag color="cyan">{contestTypeText(data.type)}</Tag>}
                <span><TrophyOutlined /> 分类：{data.categoryName || '校内赛'}</span>
                <span><TeamOutlined /> 报名：{eventSignupCount(data.signupCount, data.maxSignup, data.isTeam)}</span>
              </Space>
              
              <Divider style={{ margin: '0 0 24px 0' }} />
              
              <Descriptions bordered column={1} style={{ marginBottom: 24 }}>
                <Descriptions.Item label={data.signupMode === 'roster' ? '参赛方式' : squad ? '校内报名时间' : '报名时间'}>
                  {data.signupMode === 'roster' ? '按确定名单导入，不开放自主报名' : eventSignupPeriod(data.signupStart, data.signupEnd) + '（北京时间）'}
                </Descriptions.Item>
                <Descriptions.Item label="比赛时间">{eventTimeText(data.eventStart)} 至 {eventTimeText(data.eventEnd)}（北京时间）</Descriptions.Item>
                {data.isTeam === 1 && <Descriptions.Item label="队伍人数限制">{data.minMember} - {data.maxMember} 人</Descriptions.Item>}
              </Descriptions>
              
              <div className="center-readable">
                <Title level={4} style={{ marginTop: 24, marginBottom: 16 }}>赛事详情</Title>
                <ArchivedResultLinks eventId={Number(data.eventId)} />
                <MarkdownContent content={data.description} />
              </div>
              
              {!!data.attachments?.length && (
                <section className="attachment-panel" style={{ marginTop: 24 }}>
                  <strong><PaperClipOutlined /> 附件</strong>
                  {data.attachments.map(file => <Button key={file.fileId} type="link" icon={<DownloadOutlined />} href={`/api/file/download/${file.fileId}`} target="_blank" rel="noopener noreferrer">{file.name}</Button>)}
                </section>
              )}
              
              <Divider style={{ margin: '24px 0' }} />
              
              <div className="signup-action-zone">
                {user?.accountStatus === 'normal' && data.isTeam === 1 && !squad && canSignup && !signed && (
                  <Button onClick={() => setManageTeams(true)} style={{ marginInlineEnd: 8 }}>管理参赛队伍</Button>
                )}
                {signupError ? <Alert showIcon type="warning" title={signupError} action={<Button onClick={refresh}>重试</Button>} /> :
                  !user ? <Button className="bits-primary-button" onClick={() => router.push('/login')}>{canSignup ? '请登录后报名' : '登录查看本人参赛信息'}</Button> : signed ? (
                  <Result
                    status={signupStatus === 'approved' ? 'success' : 'info'}
                    icon={<SmileOutlined />}
                    title={signupStatus === 'approved' ? (squad ? '校队报名已确认' : data.signupMode === 'roster' ? '您已在确定参赛名单中' : '您已成功报名') : '报名审核中'}
                    subTitle={<Space wrap>{signupInfo?.seatNumber ? <span>座位：{String(signupInfo.seatNumber)}</span> : null}{signupInfo?.teamTypeDisplay ? <Tag>{groupText(signupInfo.teamTypeDisplay)}</Tag> : null}{signupInfo?.teamName ? <Tag>{String(signupInfo.teamName)}</Tag> : null}{signupInfo?.advisor ? <span>指导老师：{String(signupInfo.advisor)}</span> : null}</Space>}
                    extra={
                      <Space wrap>
                        {nowcoder && <span>牛客 UID：{asText(signupInfo?.contestAccount, '未填写')}</span>}
                        {hasAdmissionTicketInfo && <Button type="primary" icon={<DownloadOutlined />} onClick={downloadAdmissionTicket}>下载参赛证明 PDF</Button>}
                        {data.signupMode !== 'roster' && (signupEnded ? <Button disabled>报名已结束</Button> :
                          !canCancel ? <Typography.Text type="secondary">如需取消报名，请联系队长。</Typography.Text> :
                          <Popconfirm title={data.isTeam ? '确定取消整支队伍的报名？' : '确定取消报名？'} onConfirm={cancelSignup}>
                            <Button danger loading={submitting}>取消报名</Button>
                          </Popconfirm>)}
                      </Space>
                    }
                  />
                ) : (
                  <>
                    {data.signupMode === 'roster' ? <Alert showIcon type="info" message={user.accountStatus === 'normal' ? '当前实名身份未匹配到确定参赛名单' : '请先完成实名核验以关联参赛名单'} description="名单由赛事管理员统一导入，名单外不能报名。如信息有误，请联系赛事管理员。" /> : <>{signupStatus === 'rejected' && <Alert type="error" showIcon title={canSignup ? '报名未通过，可重新提交。' : '报名未通过。'} />}
                    {canSignup && user.accountStatus !== 'normal' ?
                      <Alert showIcon type="warning" title="请先完成实名认证，账号状态正常后方可报名。" /> :
                    squad && canSignup ? eligible === false ?
                      <Alert showIcon type="info" message="仅限现役校队成员报名" description="当前账号未匹配到在任的校队队长或队员。如有疑问，请联系校队负责人核对名册。" /> :
                      eligible === null ? <Alert showIcon type="warning" message="未能核验校队身份" action={<Button onClick={refresh}>重新核验</Button>} /> :
                      <Space direction="vertical" size={14} style={{width:'min(420px, 100%)',textAlign:'left'}}>
                        {nowcoder && eligible && <div>
                          <label htmlFor="nowcoder-uid"><strong>参赛牛客 UID</strong> <Typography.Text type="danger">（必填）</Typography.Text></label>
                          <Input required aria-required="true" aria-invalid={showUidError} aria-describedby={showUidError ? 'uid-hint uid-error' : 'uid-hint'}
                            status={showUidError ? 'error' : undefined} id="nowcoder-uid" inputMode="numeric"
                            placeholder="填写牛客个人主页的数字 UID" value={uid}
                            onBlur={() => setUidTouched(true)} onChange={e => setUid(e.target.value)} style={{marginBlock:8}} />
                          {showUidError && <div role="alert" id="uid-error"><Typography.Text type="danger">{uidError}</Typography.Text></div>}
                          <Typography.Text id="uid-hint" type="secondary">{ojBindingFields[0].help} 此处修改仅用于本次报名。</Typography.Text>
                        </div>}
                        <Button block type="primary" disabled={!!uidError} loading={eligible === undefined || submitting} onClick={previewSignup}>核对信息并报名</Button>
                      </Space> : <Button className="bits-primary-button" loading={submitting} disabled={!canSignup} onClick={openSignup}>{signupButtonText}</Button>}</>}
                  </>
                )}
              </div>
              {user?.userId && signed && !squad && (
                <SignupIdPhoto
                  key={user.userId}
                  userId={user.userId}
                  photoUrl={myMemberInfo?.idPhotoUrl ? String(myMemberInfo.idPhotoUrl) : undefined}
                  onUploaded={refresh}
                />
              )}
            </Card>
          )}
        </Skeleton>
      </section>
      {user?.userId && data?.isTeam === 1 && !squad && canSignup && !signed && (
        <Modal title={data.name} open={manageTeams} onCancel={() => setManageTeams(false)}
          width={720} footer={null} destroyOnHidden>
          <p>队长创建队伍，队员确认邀请后，由队长提交报名。</p>
          <EventTeams key={user.userId} userId={Number(user.userId)} allowCreate />
        </Modal>
      )}
      <Modal title="填写报名信息" open={signupOpen && !!canSignup} destroyOnHidden onCancel={() => setSignupOpen(false)} onOk={previewSignup} confirmLoading={submitting} okText="预览报名">
        <Form form={form} layout="vertical" initialValues={{ isRanking: true, xcpcType: 'official' }} clearOnDestroy>
          {data?.isTeam === 1 && <Form.Item name="teamId" label="参赛队伍" rules={[{ required: true }]}><Select options={myTeams.map(team => ({ value: team.teamId as number, label: String(team.teamName) }))} /></Form.Item>}
          {data?.type === 'GPLT' ? <Form.Item name="gpltGroup" label="参赛组别" rules={[{ required: true }]}><Select options={['星芒初绽', '长风破浪', '凌霄问鼎'].map(value => ({ value, label: value }))} /></Form.Item> : data?.type === 'LANQIAO' ? <Form.Item name="lanqiaoGroup" label="参赛组别" rules={[{ required: true }]}><Select options={['C/C++程序设计', 'Python程序设计', 'Java软件开发'].map(value => ({ value, label: value }))} /></Form.Item> : <Form.Item name="xcpcType" label="参赛类型" rules={[{ required: true }]}><Select options={[{ value: 'official', label: '正式参赛' }, { value: 'girl', label: '女生队伍' }, { value: 'star', label: '打星参赛' }]} /></Form.Item>}
          <Form.Item name="advisor" label="指导老师"><AdvisorInput /></Form.Item>
          {['GPLT', 'LANQIAO'].includes(data?.type || '') && <Form.Item name="isRanking" label="参与排名" valuePropName="checked"><Switch /></Form.Item>}
        </Form>
      </Modal>
      <Modal title={squad ? '确认校队报名' : '报名信息预览'} open={previewOpen && !!canSignup} onCancel={() => setPreviewOpen(false)} onOk={confirmSignup} confirmLoading={submitting} okText="确认提交">
        {squad && previewData ? <Space direction="vertical" size={12} style={{width:'100%'}}>
          <strong>{data.name}</strong>
          <Descriptions bordered size="small" column={1}>
            <Descriptions.Item label="姓名">{asText(previewMembers(previewData)[0]?.realName)}</Descriptions.Item>
            {nowcoder && <Descriptions.Item label="牛客 UID">{uid.trim()}</Descriptions.Item>}
          </Descriptions>
          <Alert showIcon type="info" message="请确认已阅读赛事详情并遵守比赛纪律。" description={nowcoder ? '本次提交仅登记校队报名，牛客平台的报名及缴费以官方确认为准。' : undefined} />
        </Space> :
        previewData && (
          <Space direction="vertical" size={16} style={{ width: '100%' }}>
            <Descriptions bordered size="small" column={1}>
              <Descriptions.Item label="报名类型">{signupTypeText(previewData.signupType)}</Descriptions.Item>
              {previewData.teamName ? <Descriptions.Item label="参赛队伍">{asText(previewData.teamName)}</Descriptions.Item> : null}
              <Descriptions.Item label="参赛组别">{groupText(previewData.teamTypeDisplay ?? previewData.teamType, previewData.signupType === 'team')}</Descriptions.Item>
              <Descriptions.Item label="参与排名">{Number(previewData.isRanking) === 0 ? '否' : '是'}</Descriptions.Item>
              <Descriptions.Item label="指导老师">{asText(previewData.advisor)}</Descriptions.Item>
            </Descriptions>

            <div>
              <Typography.Text strong>参赛成员</Typography.Text>
              <Space direction="vertical" size={8} style={{ width: '100%', marginTop: 8 }}>
                {previewMembers(previewData).map((member, index) => (
                  <Card key={`${asText(member.numberId, String(index))}-${index}`} size="small" variant="borderless" className="signup-preview-member-card">
                    <div className="signup-preview-member-row">
                      <div className="signup-preview-member-info">
                        <Space wrap>
                          <Typography.Text strong>{asText(member.realName)}</Typography.Text>
                          {member.captain ? <Tag color="blue">队长</Tag> : null}
                        </Space>
                        <span>学校：{asText(member.universityName)}</span>
                        <span>学院：{asText(member.schoolName)}</span>
                        <span>专业：{asText(member.majorName)}</span>
                        <span>学号：{asText(member.numberId)}</span>
                      </div>
                      <div className="signup-preview-id-photo">
                        {member.idPhotoUrl ? (
                          <Image src={String(member.idPhotoUrl)} alt={`${asText(member.realName)}证件照`} width={78} height={104} style={{ objectFit: 'cover' }} />
                        ) : (
                          <span>未上传</span>
                        )}
                      </div>
                    </div>
                  </Card>
                ))}
                {previewMembers(previewData).length === 0 && <Typography.Text type="secondary">暂无成员信息</Typography.Text>}
              </Space>
            </div>
          </Space>
        )}
      </Modal>
    </ActivityLayout>
  );
}
