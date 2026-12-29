"use client";

import { useEffect, useMemo, useState } from 'react';
import MoreActions from '../components/MoreActions';
import Link from 'next/link';
import { Alert, Button, Empty, Input, Skeleton, Tag } from 'antd';
import { SearchOutlined, TeamOutlined } from '@ant-design/icons';
import axios from 'axios';
import { eventSignupCount } from '@/utils/eventSignup';
import { RecruitmentWindow, windowState, windowLabels, timeText, dayjs } from '../join-team/recruitment';
import ActivityLayout from '../contest/ContestNav';
import { boardCount, competitionRows, eventInstant, filterCompetitions, resultsUrl, type Board, type EventItem } from '@/lib/competitions';
import styles from './page.module.css';

const filters = [
  ['all', '全部赛事'], ['registering', '正在报名'], ['upcoming', '即将开始'],
  ['ongoing', '进行中'], ['ended', '历史赛事'],
];
const eventTime = (value: string) => dayjs(eventInstant(value)).utcOffset(8);
function schedule(event: EventItem) {
  const start = eventTime(event.eventStart), end = eventTime(event.eventEnd);
  return start.format('YYYY-MM-DD HH:mm') + ' – ' + end.format(start.isSame(end, 'day') ? 'HH:mm' : 'YYYY-MM-DD HH:mm');
}

export default function CompetitionListClient() {
  const [events, setEvents] = useState<EventItem[]>([]);
  const [boards, setBoards] = useState<Board[]>([]);
  const [boardError, setBoardError] = useState(false);
  const [windows, setWindows] = useState<RecruitmentWindow[]>([]);
  const [loading, setLoading] = useState(true);
  const [eventError, setEventError] = useState(false);
  const [windowError, setWindowError] = useState(false);
  const [reload, setReload] = useState(0);
  const [query, setQuery] = useState('');
  const [tab, setTab] = useState('all');
  const [now, setNow] = useState(Date.now);

  useEffect(() => { const timer = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(timer); }, []);
  useEffect(() => {
    const controller = new AbortController();
    const fetchData = async (path: string) => {
      const { data } = await axios.get(path, { signal: controller.signal, timeout: 15000 });
      if (data.code !== 200 || !Array.isArray(data.data)) throw new Error('Invalid response');
      return data.data;
    };
    void Promise.allSettled([fetchData('/api/event/list'), fetchData('/api/team-recruitment/windows'), fetchData('/api/leaderboard/archive')]).then(([contests, recruitment, archive]) => {
      if (controller.signal.aborted) return;
      if (contests.status === 'fulfilled') setEvents(contests.value);
      if (recruitment.status === 'fulfilled') setWindows(recruitment.value);
      if (archive.status === 'fulfilled') setBoards(archive.value);
      setEventError(contests.status === 'rejected');
      setWindowError(recruitment.status === 'rejected');
      setBoardError(archive.status === 'rejected');
      setLoading(false);
    });
    return () => controller.abort();
  }, [reload]);

  const rows = useMemo(() => competitionRows(events, boards), [events, boards]);
  const visible = useMemo(() => filterCompetitions(rows, query, tab, now), [rows, query, tab, now]);
  const recruitment = windows.filter(window => ['upcoming', 'open'].includes(windowState(window, now)))
    .sort((a, b) => dayjs(a.opens_at).valueOf() - dayjs(b.opens_at).valueOf());

  return <ActivityLayout><section className={styles.page}>
    <header className={styles.heading}>
      <h1>赛事</h1>
      <MoreActions items={[
        { href: '/honor', label: '校队荣誉墙' },
        { href: '/community', label: '校队交流区' },
      ]} />
    </header>

    <Skeleton loading={loading} active paragraph={{ rows: 5 }}>
      {windowError && <Alert type="warning" showIcon title="校队选拔通知暂时未能加载" action={<Button href="/join-team">查看申请页</Button>} style={{ marginBottom: 16 }} />}
      {recruitment.map(window => <aside key={window.id} className={styles.recruitment}>
        <div className={styles.noticeMain}>
          <div className={styles.noticeTitle}><TeamOutlined /><h2>{window.title}</h2><Tag color={windowState(window, now) === 'open' ? 'green' : 'blue'}>{windowLabels[windowState(window, now)]}</Tag></div>
          <p><strong>{timeText(window.opens_at)}</strong> 开放 · <strong>{timeText(window.closes_at)}</strong> 截止（北京时间）</p>
        </div>
        <Button type="primary" href="/join-team">{windowState(window, now) === 'open' ? '查看条件并申请' : '查看申请条件'}</Button>
      </aside>)}
      <div className={styles.toolbar}>
        <div className={styles.filters} role="group" aria-label="比赛状态">
          {filters.map(([key, label]) => <button key={key} type="button"
            aria-pressed={tab === key} onClick={() => setTab(key)}>{label}</button>)}
        </div>
        <Input aria-label="搜索比赛" prefix={<SearchOutlined />} allowClear placeholder="搜索赛事名称或类别" value={query} onChange={event => setQuery(event.target.value)} />
      </div>
      {(eventError || boardError) && <Alert type="warning" showIcon
        title={eventError && boardError ? '比赛列表加载失败' : eventError ? '报名信息暂时无法加载' : '部分历史场次和成绩暂时无法加载'}
        action={<Button onClick={() => { setLoading(true); setReload(value => value + 1); }}>重新加载</Button>} />}
      <section className={styles.events} aria-label="比赛列表">
        {visible.map(({event, board, status}) => {
          const squad = event?.signupMode === 'squad', fixed = event?.signupMode === 'roster';
          const registering = status.key === 'registering';
          const signup = event ? '/contest/signup/' + event.eventId : '';
          const result = board ? resultsUrl(board.slug, board.format) : '';
          const localRoster = fixed && board && board.total > (event?.signupCount || 0);
          return <article className={styles.event} data-status={status.key} key={board?.slug || 'event-' + event?.eventId}>
            <div className={styles.info}>
              <div className={styles.title}>
                <span className={styles.status}>{status.text}</span>
                <h2>{event && board && status.key === 'ended'
                  ? <Link href={signup}>{event.name}</Link>
                  : event?.name || board?.title}</h2>
              </div>
              <div className={styles.meta}>
                <time dateTime={event ? eventTime(event.eventStart).format() : board?.date}>{event ? schedule(event) : board?.date}</time>
                {squad && <span>仅限现役校队成员</span>}
                {event && <span>{event.isTeam ? '团队赛' : '个人赛'}</span>}
                {board && !event && <span>{board.format.toUpperCase()} 赛制</span>}
                <span>{board ? boardCount(board, !!event?.isTeam) : event && (fixed
                  ? '名单 ' + (event.signupCount || 0) + ' 人'
                  : eventSignupCount(event.signupCount, event.maxSignup, event.isTeam))}</span>
              </div>
              {event && !fixed && ['upcoming', 'registering'].includes(status.key) &&
                <p className={styles.deadline}>报名时间（北京时间） {eventTime(event.signupStart).format('YYYY-MM-DD HH:mm')}
                  {event.signupEnd ? ' – ' + eventTime(event.signupEnd).format('YYYY-MM-DD HH:mm') : ' 起，不设截止时间'}</p>}
            </div>
            <div className={styles.actions}>
              {event && !squad && <Link href={signup + '/list'}>{localRoster ? '本校名单' : '参赛名单'}</Link>}
              {board && <Button href={result}>查看成绩</Button>}
              {event && (!board || status.key !== 'ended') && <Button type={registering ? 'primary' : 'default'} href={signup}>
                {registering ? '查看详情并报名' : '查看比赛详情'}
              </Button>}
            </div>
          </article>;
        })}
        {!visible.length && !(eventError && boardError) && <Empty description={query.trim() || tab !== 'all' ? '没有符合条件的比赛' : '暂无已发布的比赛'} />}
      </section>
      <p className={styles.footnote}>其他比赛可在 <Link href="/team-space">个人参赛档案</Link> 中自愿登记。
        {!windowError && !recruitment.length && <Link href="/join-team">查看校队申请</Link>}
      </p>
    </Skeleton>
  </section></ActivityLayout>;
}
