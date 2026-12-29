"use client";

import { Alert, Button, Card, Empty, Input, Skeleton, Space, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import axios from 'axios';
import Link from 'next/link';
import { useEffect, useState } from 'react';
import { FlagOutlined, RightOutlined } from '@ant-design/icons';
import { contestResultLabel, isHonorableMention, medalNames } from '@/lib/awardCounts';
import styles from './ArchivedResults.module.css';

import { boardCount, hasLocalStandings, resultsUrl as link, type Board } from '@/lib/competitions';

interface Standing {
  key: string; name: string; school: string; members?: string[]; division?: string;
  official?: boolean | null; rank: number | null; allRank?: number; solved?: number;
  penalty?: number; points?: number; awards?: string[]; problemScores?: (number | null)[];
}
interface PersonalResult { board: Board | { slug: string; title: string; date: string; format: 'award' }; result: Standing }
type BoardData = {board: Board; rows: Standing[]};

const validBoard = (board: PersonalResult['board']) => typeof board?.slug === 'string' && !!board.slug && typeof board.title === 'string'
  && (board.date == null || typeof board.date === 'string');
const validList = (boards: Board[]) => Array.isArray(boards) && boards.every(validBoard);
const validStanding = (row: Standing) => row?.key != null
  && (!row.awards || (Array.isArray(row.awards) && row.awards.every(name => typeof name === 'string')))
  && (!row.members || Array.isArray(row.members));
const validPersonal = (rows: PersonalResult[]) => Array.isArray(rows) && rows.every(row => validBoard(row?.board) && validStanding(row.result));
const validBoardData = (data: BoardData) => validBoard(data?.board) && Array.isArray(data.rows) && data.rows.every(validStanding);

function useArchive<T>(path: string, validate: (data: T) => boolean) {
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<{path: string; attempt: number; data?: T; failed?: boolean}>();
  useEffect(() => {
    const controller = new AbortController();
    axios.get<{code: number; data: T}>(`/api/leaderboard/archive${path}`, { signal: controller.signal, timeout: 15000 })
      .then(({data}) => {
        if (data.code !== 200 || !validate(data.data)) throw new Error();
        if (!controller.signal.aborted) setState({path, attempt, data: data.data});
      })
      .catch(() => { if (!controller.signal.aborted) setState({path, attempt, failed:true}); });
    return () => controller.abort();
  }, [path, attempt, validate]);
  const current = state?.path === path && state.attempt === attempt ? state : undefined;
  return { data: current?.data, failed: current?.failed, retry: () => setAttempt(value => value + 1) };
}

function Failure({title, retry}: {title: string; retry: () => void}) {
  return <Alert type="error" title={title} showIcon action={<Button size="small" onClick={retry}>重试</Button>} />;
}

export function ArchivedResultLinks({ eventId, query = '' }: {eventId?: number; query?: string}) {
  const response = useArchive('', validList);
  if (response.failed) return <Failure title="比赛成绩列表加载失败" retry={response.retry} />;
  if (!response.data) return <Skeleton active paragraph={{rows:1}} />;
  const term = query.trim().toLowerCase();
  const boards = response.data.filter(b => hasLocalStandings(b) && (eventId == null || b.eventId === eventId) && b.title.toLowerCase().includes(term))
    .sort((a,b) => (b.date || '').localeCompare(a.date || ''));
  if (!boards.length) return null;
  return <section aria-label="比赛成绩" className={styles.archive}>
    <div className={styles.heading}>
      <h2>比赛成绩<span className={styles.count}>{boards.length}</span></h2>
    </div>
    <div className={styles.grid}>
      {boards.map(board => (
        <a className={styles.entry} key={board.slug} href={link(board.slug, board.format)}>
          <span className={styles.icon} aria-hidden="true"><FlagOutlined /></span>
          <span className={styles.summary}>
            <strong>{board.title}</strong>
            <span className={styles.meta}>
              {board.date && <time dateTime={board.date}>{board.date.replaceAll('-', '.')}</time>}
              <span>{boardCount(board)}</span>
            </span>
          </span>
          <RightOutlined className={styles.arrow} aria-hidden="true" />
        </a>
      ))}
    </div>
  </section>;
}

const rank = (row: Standing) => row.official === false ? <span title="打星不占正式名次">*</span> : row.rank ?? '—';
const awards = (row: Standing) => row.awards?.map(name =>
  isHonorableMention(name) || medalNames.includes(name.replace(/^等效/, ''))
    ? contestResultLabel(name, row.official === false) : name
).join('、') || (row.official === false ? '打星参赛' : '—');
function score({board, result}: PersonalResult) {
  if (board.format !== 'xcpc') return result.points == null ? '—' : `${result.points} 分`;
  return [result.solved != null && `${result.solved} 题`, result.penalty != null && `罚时 ${result.penalty}`].filter(Boolean).join(' · ') || '—';
}

function resultTitle(board: PersonalResult['board']) {
  if (board.format === 'award') return board.title;
  if (hasLocalStandings(board) || board.slug.startsWith('history-')) {
    return <a href={link(board.slug, board.format)}>{board.title}</a>;
  }
  return board.sourceUrl && /^https?:\/\//i.test(board.sourceUrl)
    ? <a href={board.sourceUrl} target="_blank" rel="noopener noreferrer">{board.title} ↗</a>
    : board.title;
}

export function PersonalResults({userId}: {userId:string}) {
  const response = useArchive('/member/' + encodeURIComponent(userId), validPersonal);
  if (response.failed) return <Failure title="比赛成绩加载失败" retry={response.retry} />;
  if (!response.data) return <Skeleton active />;
  if (!response.data.length) return <Empty description="暂无已关联的比赛成绩" />;
  return <PersonalResultTable rows={response.data} />;
}

export function PersonalResultTable({ rows }: {rows: PersonalResult[]}) {
  return <div className={styles.personal}>
    <table aria-label="个人比赛成绩">
      <thead><tr>{['比赛', '日期', '名次', '成绩', '赛事结果'].map(name => <th key={name} scope="col">{name}</th>)}</tr></thead>
      <tbody>{rows.map(item => {
        const { board, result } = item;
        const performance = score(item);
        return <tr key={board.slug + '/' + result.key}>
          <th scope="row">{resultTitle(board)}</th>
          <td>{board.date || '—'}</td>
          <td data-label="名次" className={board.format === 'award' ? styles.omit : undefined}>{rank(result)}</td>
          <td className={performance === '—' ? styles.omit : undefined}>{performance}</td>
          <td>{awards(result)}</td>
        </tr>;
      })}</tbody>
    </table>
  </div>;
}

export function ArchivedBoard({slug}: {slug:string}) {
  const response = useArchive('/' + encodeURIComponent(slug), validBoardData);
  const [query, setQuery] = useState('');
  const format = response?.data?.board.format;
  useEffect(() => {
    if (format === 'xcpc') window.location.replace(link(slug, format));
  }, [format, slug]);
  if (response.failed) return <Failure title="成绩榜不存在或暂时无法加载" retry={response.retry} />;
  if (!response.data || format === 'xcpc') return <Skeleton active />;
  const {board,rows} = response.data;
  const match = query.trim().toLowerCase();
  const filtered = rows.filter(r => [r.name,r.school,r.division,...(r.members || [])].some(text => text?.toLowerCase().includes(match)));
  const columns: ColumnsType<Standing> = [
    {title:'名次',width:72,render:(_,r)=>rank(r)},
    ...(rows.some(r=>r.allRank!=null) ? [{title:'总排名',dataIndex:'allRank',width:85}] : []),
    {title:'参赛者',dataIndex:'name',render:(_,r)=><><strong>{r.name}</strong>{r.members?.length ? <div>{r.members.join('、')}</div> : null}</>},
    {title:'学校',dataIndex:'school'},
    ...(rows.some(r=>r.division) ? [{title:'组别',dataIndex:'division'}] : []),
    {title:'总分',dataIndex:'points'},
    ...(rows.some(r=>r.awards?.length) ? [{title:'赛事结果',render:(_:unknown,r:Standing)=>awards(r)}] : []),
  ];
  return <Card>
    {hasLocalStandings(board) ? <Link href="/competitions">比赛列表</Link> : <Link href="/honor">校队荣誉墙</Link>}
    <h1 style={{fontSize:'clamp(22px,4vw,32px)',marginBlock:12}}>{board.title}</h1>
    <Space wrap><span>{board.date}</span><Tag>{board.format==='ioi'?'IOI':'XCPC'}</Tag>
      <span>{board.format === 'ioi' ? `榜单共 ${board.total} 个账号` : `参赛 ${board.total}${rows.some(r=>r.members?.length)?' 队':' 人'}`}</span>
      {board.officialTotal != null && board.officialTotal !== board.total && <span>正式参评 {board.officialTotal}</span>}
      {board.sourceUrl && /^https?:\/\//i.test(board.sourceUrl) && <a href={board.sourceUrl} target="_blank" rel="noopener noreferrer">赛事原榜</a>}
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
