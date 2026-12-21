"use client";

import { Alert, Card, Empty, Input, Skeleton, Space, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import axios from 'axios';
import Link from 'next/link';
import { useEffect, useId, useState } from 'react';
import { DownOutlined, FlagOutlined, RightOutlined, TrophyOutlined, UpOutlined } from '@ant-design/icons';
import styles from './ArchivedResults.module.css';

interface Board {
  slug: string; title: string; date: string; format: 'ioi' | 'xcpc';
  eventId?: number; total: number; officialTotal?: number; note?: string; sourceUrl?: string;
}
interface Standing {
  key: string; name: string; school: string; members?: string[]; division?: string;
  official: boolean; rank: number | null; allRank?: number; solved?: number;
  penalty?: number; points?: number; awards?: string[]; problemScores?: (number | null)[];
}
interface PersonalResult { board: Board; result: Standing }

const link = (slug: string) => `/contest/results/${encodeURIComponent(slug)}`;

function useArchive<T>(path: string) {
  const [state, setState] = useState<{path: string; data?: T; failed?: boolean}>();
  useEffect(() => {
    const controller = new AbortController();
    axios.get<{code: number; data: T}>(`/api/leaderboard/archive${path}`, {signal: controller.signal})
      .then(({data}) => {
        if (data.code !== 200) throw new Error();
        if (!controller.signal.aborted) setState({path, data: data.data});
      })
      .catch(() => { if (!controller.signal.aborted) setState({path, failed:true}); });
    return () => controller.abort();
  }, [path]);
  return state?.path === path ? state : undefined;
}

export function ArchivedResultLinks({ eventId, query = '', compact = false }: {eventId?: number; query?: string; compact?: boolean}) {
  const response = useArchive<Board[]>('');
  const gridId = useId();
  const [expanded, setExpanded] = useState(false);
  if (response?.failed) return <Alert type="error" message="比赛成绩列表加载失败" />;
  if (!response?.data) return <Skeleton active paragraph={{rows:1}} />;
  const term = query.trim().toLowerCase();
  const boards = response.data.filter(b => (!eventId || b.eventId === eventId) && b.title.toLowerCase().includes(term))
    .sort((a,b) => b.date.localeCompare(a.date));
  if (!boards.length) return null;
  const collapsible = compact && !term && boards.length > 1;
  return <section aria-label="比赛成绩" className={styles.archive}>
    <div className={styles.heading}>
      <h2>比赛成绩<span className={styles.count}>{boards.length}</span></h2>
      {collapsible && <button type="button" className={styles.toggle} data-count={Math.min(boards.length, 4)}
        aria-controls={gridId} aria-expanded={expanded} onClick={() => setExpanded(value => !value)}>
        {expanded ? <>收起<UpOutlined /></> : <>展开全部<DownOutlined /></>}
      </button>}
    </div>
    <div id={gridId} className={styles.grid} data-collapsed={collapsible && !expanded}>
      {boards.map(board => {
        const regional = /^(ICPC|CCPC)\s/i.test(board.title);
        return <Link className={styles.entry} key={board.slug} href={link(board.slug)}>
          <span className={styles.icon} data-regional={regional} aria-hidden="true">
            {regional ? <TrophyOutlined /> : <FlagOutlined />}
          </span>
          <span className={styles.summary}>
            <strong>{board.title}</strong>
            <span className={styles.meta}>
              <time dateTime={board.date}>{board.date.replaceAll('-', '.')}</time>
              <span>{board.total} {regional ? '支队伍' : board.format === 'ioi' ? '个账号' : '人'}</span>
            </span>
          </span>
          <RightOutlined className={styles.arrow} aria-hidden="true" />
        </Link>;
      })}
    </div>
  </section>;
}

const rank = (row: Standing) => row.official ? row.rank ?? '—' : '打星';
const awards = (row: Standing) => row.awards?.join('、') || '—';

export function PersonalResults({userId}: {userId:string}) {
  const response = useArchive<PersonalResult[]>('/member/' + encodeURIComponent(userId));
  if (response?.failed) return <Alert type="error" message="比赛成绩加载失败" />;
  if (!response?.data) return <Skeleton active />;
  if (!response.data.length) return <Empty description="暂无已关联的比赛成绩" />;
  return <Table size="small" rowKey={item => item.board.slug + '/' + item.result.key} dataSource={response.data}
    pagination={false} scroll={{x:590}} columns={[
      {title:'比赛', render:(_, item) => <Link href={link(item.board.slug)}>{item.board.title}</Link>},
      {title:'日期',render:(_, item) => item.board.date},
      {title:'名次',render:(_, item) => rank(item.result)},
      {title:'成绩',render:(_, item) => item.board.format === 'ioi' ? `${item.result.points} 分` : `${item.result.solved} 题 · 罚时 ${item.result.penalty}`},
      {title:'奖项',render:(_, item) => awards(item.result)}
    ]} />;
}

export function ArchivedBoard({slug}: {slug:string}) {
  const response = useArchive<{board:Board;rows:Standing[]}>('/'+encodeURIComponent(slug));
  const [query, setQuery] = useState('');
  if (response?.failed) return <Alert type="error" message="成绩榜不存在或暂时无法加载" />;
  if (!response?.data) return <Skeleton active />;
  const {board,rows} = response.data;
  const match = query.trim().toLowerCase();
  const filtered = rows.filter(r => [r.name,r.school,r.division,...(r.members || [])].some(text => text?.toLowerCase().includes(match)));
  const columns: ColumnsType<Standing> = [
    {title:'名次',width:72,render:(_,r)=>rank(r)},
    ...(rows.some(r=>r.allRank!=null) ? [{title:'总排名',dataIndex:'allRank',width:85}] : []),
    {title:'参赛者',dataIndex:'name',render:(_,r)=><><strong>{r.name}</strong>{r.members?.length ? <div>{r.members.join('、')}</div> : null}</>},
    {title:'学校',dataIndex:'school'},
    ...(rows.some(r=>r.division) ? [{title:'组别',dataIndex:'division'}] : []),
    ...(board.format==='ioi' ? [{title:'总分',dataIndex:'points'}] : [{title:'过题',dataIndex:'solved'},{title:'罚时（分钟）',dataIndex:'penalty'}]),
    ...(rows.some(r=>r.awards?.length) ? [{title:'奖项',render:(_:unknown,r:Standing)=>awards(r)}] : []),
  ];
  return <Card>
    <Link href="/contest/board">全部榜单</Link>
    <h1 style={{fontSize:'clamp(22px,4vw,32px)',marginBlock:12}}>{board.title}</h1>
    <Space wrap><span>{board.date}</span><Tag>{board.format==='ioi'?'IOI':'XCPC'}</Tag>
      <span>{board.format === 'ioi' ? `榜单共 ${board.total} 个账号` : `参赛 ${board.total}${rows.some(r=>r.members?.length)?' 队':' 人'}`}</span>
      {board.officialTotal != null && board.officialTotal !== board.total && <span>正式参评 {board.officialTotal}</span>}
      {board.sourceUrl && <a href={board.sourceUrl} target="_blank" rel="noreferrer">赛事原榜</a>}
    </Space>
    {board.note && <p>{board.note}</p>}
    <Input.Search aria-label="查找参赛者" placeholder="搜索姓名、队名或学校" value={query}
      onChange={e=>setQuery(e.target.value)} allowClear style={{maxWidth:330,marginBlock:'12px 18px'}} />
    <Table size="small" columns={columns} dataSource={filtered} rowKey="key" scroll={{x:620}}
      pagination={{defaultPageSize:25,showSizeChanger:true,showTotal:n=>`共 ${n} 条`}}
      expandable={rows.some(r=>r.problemScores?.length) ? {rowExpandable:r=>!!r.problemScores?.length,
        expandedRowRender:r=><Space wrap>{r.problemScores?.map((score,i)=><Tag key={i}>{String.fromCharCode(65+i)} · {score == null ? '—' : `${score} 分`}</Tag>)}</Space>} : undefined} />
  </Card>;
}
