"use client";

import {
  Alert,
  Avatar,
  Button,
  Card,
  Empty,
  Modal,
  Select,
  Skeleton,
  Space,
  Statistic,
  Table,
  Tag,
  Tooltip,
  Typography
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  CrownOutlined,
  FieldTimeOutlined,
  FireOutlined,
  RiseOutlined,
  TrophyOutlined,
  UserOutlined
} from '@ant-design/icons';
import dayjs from 'dayjs';
import { useRouter } from 'next/navigation';
import { useEffect, useMemo, useState } from 'react';
import { readStoredUser } from '@/utils/auth';
import request from '@/utils/request';
import SiteHeader from '../components/SiteHeader';
import PageLoader from '../components/PageLoader';
import { competitionFamilies, competitionScore, type CompetitionPoint, type ScoreBand } from '@/lib/competition-points';
import styles from './rank-points.module.css';

const { Title, Paragraph, Text } = Typography;

interface LeaderboardItem {
  rank: number;
  userId: number;
  nickname: string;
  realName?: string;
  avatar?: string | null;
  bio?: string;
  role?: string;
  ratingAll: number;
  ratingContest: number;
  ratingCertificate: number;
  ratingPractice: number;
  competitionDetails?: CompetitionPoint[];
}

interface Term {
  termId: number;
  termName: string;
  startTime: string;
  endTime: string | null;
}

const roleMap: Record<string, string> = {
  supper_admin: '超级管理员',
  super_admin: '超级管理员',
  stu_admin: '学生管理员',
  school_admin: '学校管理员',
  department: '部门'
};

const normalizeAvatar = (url?: string | null) => url?.replace('/file/preview/', '/file/download/');

const RankPageClient = () => {
  const router = useRouter();
  const [data, setData] = useState<LeaderboardItem[]>([]);
  const [terms, setTerms] = useState<Term[]>([]);
  const [activeTermId, setActiveTermId] = useState<number | null>(null);
  const [selectedTerm, setSelectedTerm] = useState<number | 'current'>('current');
  const [loading, setLoading] = useState(true);
  const [termsLoading, setTermsLoading] = useState(true);
  const [termsError, setTermsError] = useState(false);
  const [boardError, setBoardError] = useState(false);
  const [termsRetry, setTermsRetry] = useState(0);
  const [boardRetry, setBoardRetry] = useState(0);

  const [detail, setDetail] = useState<{ row: LeaderboardItem; family?: string } | null>(null);
  const [bands, setBands] = useState<ScoreBand[]>([]);

  useEffect(() => {
    const controller = new AbortController();
    request.get<{ code: number; data: ScoreBand[] }>('/rating/competition-points', { signal: controller.signal })
      .then(({ data }) => {
        if (!controller.signal.aborted && data.code === 200 && Array.isArray(data.data)) setBands(data.data);
      })
      .catch(() => { /* The leaderboard is still useful if its rules are unavailable. */ });
    return () => controller.abort();
  }, []);

  const currentUserId = readStoredUser()?.userId;
  const myRankInfo = useMemo(
    () => data.find(item => Number(item.userId) === Number(currentUserId)),
    [currentUserId, data]
  );

  useEffect(() => {
    const controller = new AbortController();
    const fetchTerms = async () => {
      setTermsLoading(true);
      setTermsError(false);
      try {
        const res = await request.get<{ code: number; data: Term[] }>('/rating/terms', {
          signal: controller.signal,
          timeout: 15000
        });
        if (res.data.code !== 200 || !Array.isArray(res.data.data)) throw new Error('Invalid terms response');
        if (controller.signal.aborted) return;
        const termList = [...res.data.data].sort(
          (a, b) => dayjs(b.startTime).valueOf() - dayjs(a.startTime).valueOf()
        );
        setTerms(termList);

        const now = dayjs();
        const current = termList.find(term => {
          const start = dayjs(term.startTime);
          const end = term.endTime ? dayjs(term.endTime).endOf('day') : null;
          return !start.isAfter(now) && (!end || !end.isBefore(now));
        });
        setActiveTermId(current?.termId ?? null);
      } catch {
        if (!controller.signal.aborted) setTermsError(true);
      } finally {
        if (!controller.signal.aborted) setTermsLoading(false);
      }
    };

    void fetchTerms();
    return () => controller.abort();
  }, [termsRetry]);

  useEffect(() => {
    const controller = new AbortController();
    const fetchLeaderboard = async () => {
      setLoading(true);
      setBoardError(false);
      setData([]);
      try {
        const res = await request.get<{ code: number; data: LeaderboardItem[] }>('/rating/leaderboard', {
          params: selectedTerm === 'current' ? {} : { termId: selectedTerm },
          signal: controller.signal,
          timeout: 15000
        });
        if (res.data.code !== 200 || !Array.isArray(res.data.data)) throw new Error('Invalid leaderboard response');
        if (!controller.signal.aborted) setData(res.data.data);
      } catch {
        if (!controller.signal.aborted) setBoardError(true);
      } finally {
        if (!controller.signal.aborted) setLoading(false);
      }
    };

    void fetchLeaderboard();
    return () => controller.abort();
  }, [selectedTerm, boardRetry]);

  const renderRole = (role?: string) => {
    if (!role || !roleMap[role]) return null;
    return <Tag color={role.includes('admin') ? 'gold' : 'processing'}>{roleMap[role]}</Tag>;
  };

  const renderRank = (rank: number) => {
    if (rank === 1) return <CrownOutlined className="rank-icon rank-first" />;
    if (rank === 2) return <TrophyOutlined className="rank-icon rank-second" />;
    if (rank === 3) return <TrophyOutlined className="rank-icon rank-third" />;
    return <span className="rank-number">{rank}</span>;
  };

  const scoreLink = (row: LeaderboardItem, family?: string) => {
    const value = family ? competitionScore(row.competitionDetails, family) : row.ratingAll;
    const label = family || '总积分';
    return <button type="button" className={styles.points}
      aria-label={row.nickname + '的' + label + '明细，' + value + '分'}
      onClick={() => setDetail({ row, family })}>
      {family ? value : <strong className="score-main">{value}</strong>}
    </button>;
  };
  const visibleLines = detail?.row.competitionDetails?.filter(line => !detail.family || line.family === detail.family) ?? [];
  const detailSum = detail?.family ? competitionScore(visibleLines, detail.family) : detail?.row.ratingAll;
  const columns: ColumnsType<LeaderboardItem> = [
    {
      title: '排名',
      dataIndex: 'rank',
      width: 86,
      align: 'center',
      render: (rank: number) => renderRank(rank)
    },
    {
      title: '用户',
      width: 280,
      render: (_, record) => (
        <button className="rank-user" type="button" onClick={() => router.push(`/profile/${record.userId}`)}>
          <Avatar src={normalizeAvatar(record.avatar)} icon={<UserOutlined />} size={42} />
          <span>
            <strong>
              {record.nickname || '未命名用户'}
              {record.rank <= 3 && <FireOutlined />}
            </strong>
            <em>{record.realName || '未实名'} {renderRole(record.role)}</em>
          </span>
        </button>
      )
    },
    {
      title: <Tooltip title="点击总分查看各场得分和刷题分">总积分</Tooltip>,
      dataIndex: 'ratingAll',
      width: 112,
      align: 'center',
      sorter: (a, b) => a.ratingAll - b.ratingAll,
      defaultSortOrder: 'descend',
      render: (_, row) => scoreLink(row)
    },
    ...competitionFamilies.map(family => ({
      title: family,
      key: family,
      width: 100,
      align: 'center' as const,
      render: (_: unknown, row: LeaderboardItem) => scoreLink(row, family)
    })),
    {
      title: '刷题',
      dataIndex: 'ratingPractice',
      width: 92,
      align: 'center',
      render: (value: number) => value
    },
    {
      title: '简介',
      dataIndex: 'bio',
      ellipsis: true,
      render: (value?: string) => value || <Text type="secondary">-</Text>
    }
  ];

  return (
    <>
      <PageLoader loading={loading} />
      <SiteHeader />
      <main className="content-page-shell">
        <section className="content-hero">
          <Tag className="bits-pill">RATING BOARD</Tag>
          <Title className="content-hero-title">全站积分排行榜</Title>
          <Paragraph>汇聚校内算法竞赛成长记录，见证每一次比赛、获奖与刷题积累。</Paragraph>
        </section>

        <div className="rank-toolbar" style={{ width: 'min(1120px, 100%)', margin: '0 auto 24px', padding: '0 10px' }}>
          <Space>
            <FieldTimeOutlined />
            <Select
              aria-label="积分统计范围"
              value={selectedTerm}
              onChange={value => setSelectedTerm(value)}
              loading={termsLoading}
              options={[{ value: 'current', label: '当前积分' }, ...terms.map(term => ({
                value: term.termId,
                label: `${term.termName}${term.termId === activeTermId ? ' · 进行中' : ''}`
              }))]}
              style={{ width: 250 }}
            />
          </Space>
        </div>

        {termsError ? (
          <Alert
            type="warning"
            showIcon
            title="学期列表加载失败，仍可查看当前积分。"
            action={<Button size="small" onClick={() => setTermsRetry(value => value + 1)}>重试学期列表</Button>}
            style={{ width: 'min(1120px, 100%)', margin: '0 auto 24px' }}
          />
        ) : (
          <details className="rank-formula" style={{ width: 'min(1120px, 100%)', margin: '0 auto 24px', padding: '0 10px', lineHeight: 1.9 }}>
            <summary style={{cursor:'pointer'}}>个人积分怎么算？</summary>
            <div>个人积分为各场比赛、核验奖项与刷题的累计得分。点赛事分看单场明细，点总积分看全部。普通线上训练赛成绩、优胜奖和打星打铁不加分。</div>
            {bands.length > 0 && <div className={styles.schedule}>
              <table aria-label="各赛事奖项分值">
                <thead><tr><th>赛事</th><th>组别或阶段</th><th>金 / 一等</th><th>银 / 二等</th><th>铜 / 三等</th></tr></thead>
                <tbody>{bands.map(band => <tr key={band.family + band.stage}>
                  <td>{band.family}</td><td>{band.stage}</td><td>{band.first}</td><td>{band.second}</td><td>{band.third}</td>
                </tr>)}</tbody>
              </table>
            </div>}
            <div>刷题分 = 50 × √累计有效题数，四舍五入。只算本人绑定账号通过的题，同题、镜像题去重，队友共享题不计。</div>
            <div>排除洛谷入门档和明确标为入门、基础语法的题。缺少难度时用同题资料和标签核对，其余有效题每题计 1 道。</div>
          </details>
        )}

        {myRankInfo && (
          <Card className="bits-card my-rank-card" variant="borderless" style={{ width: 'min(1120px, 100%)', margin: '0 auto 24px' }}>
            <div className={styles.mine}>
              <button className="rank-user rank-user-large" type="button" onClick={() => router.push(`/profile/${myRankInfo.userId}`)}>
                <Avatar src={normalizeAvatar(myRankInfo.avatar)} icon={<UserOutlined />} size={54} />
                <span><strong>我的排名 #{myRankInfo.rank}</strong><em>{myRankInfo.nickname}</em></span>
              </button>
              <div className={styles.stats}>
                <Statistic title="总积分" value={myRankInfo.ratingAll} prefix={<RiseOutlined />} formatter={() => scoreLink(myRankInfo)} />
                {competitionFamilies.map(family => <Statistic key={family} title={family}
                  value={competitionScore(myRankInfo.competitionDetails, family)} formatter={() => scoreLink(myRankInfo, family)} />)}
                <Statistic title="刷题" value={myRankInfo.ratingPractice} />
              </div>
            </div>
          </Card>
        )}

        <Card className="bits-card rank-table-card" variant="borderless" style={{ width: 'min(1120px, 100%)', margin: '0 auto' }}>
          {boardError ? (
            <Alert type="error" showIcon title="积分排行榜加载失败，请重试。" action={<Button onClick={() => setBoardRetry(value => value + 1)}>重新加载排行榜</Button>} />
          ) : <Skeleton loading={loading} active paragraph={{ rows: 8 }}>
            <Table
              columns={columns}
              dataSource={data}
              rowKey="userId"
              pagination={{ pageSize: 50, showSizeChanger: false }}
              scroll={{ x: 990 }}
              locale={{ emptyText: <Empty description={selectedTerm === 'current' ? '暂无积分排名记录' : '该学期暂无积分排名记录'} /> }}
              rowClassName={record => Number(record.userId) === Number(currentUserId) ? 'is-my-rank' : ''}
            />
          </Skeleton>}
        </Card>
        <Modal open={!!detail} footer={null} width={560} onCancel={() => setDetail(null)}
          title={detail && <div className={styles.title}>{detail.row.nickname} 的{detail.family || '总积分'}明细</div>}>
          {detail && <>
            <div className={styles.summary}>
              <span>{selectedTerm === 'current' ? '当前积分' : terms.find(t => t.termId === selectedTerm)?.termName}</span>
              <strong>{detailSum} 分</strong>
            </div>
            <ul className={styles.lines}>
              {!detail.family && <li><div>刷题</div><strong>{detail.row.ratingPractice} 分</strong></li>}
              {visibleLines.map((line, index) => <li key={index}>
                <div>
                  <div className={styles.event}>{line.event || line.family}</div>
                  <div className={styles.result}>{[line.date, line.stage, line.result].filter(Boolean).join('　')}</div>
                </div>
                <strong>{line.points} 分</strong>
              </li>)}
            </ul>
            {detail.family && !visibleLines.length && <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无计分记录" />}
          </>}
        </Modal>
      </main>
    </>
  );
};

export default RankPageClient;
