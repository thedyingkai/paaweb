"use client";

import { Suspense, useEffect, useState, type ReactNode } from 'react';
import Link from 'next/link';
import { useRouter, useSearchParams } from 'next/navigation';
import { Alert, Avatar, Button, Empty, Input, Skeleton, Tag } from 'antd';
import { ArrowRightOutlined, SearchOutlined, UserOutlined } from '@ant-design/icons';
import axios from 'axios';
import { eventInstant, type EventItem } from '@/lib/competitions';
import { eventPhase } from '@/utils/eventSignup';
import { noticeCategory } from '@/lib/notice-category';
import { userDisplayName, type UserSearchResult } from '@/types/user';
import SiteHeader from '../components/SiteHeader';
import styles from './page.module.css';

interface BoardResult {
  boardId: number;
  name: string;
  eventStart: string;
  eventEnd: string;
  actualStartTime?: string;
  actualEndTime?: string;
}

interface SearchResults {
  notices: { infoId: number; type: string; title: string; createTime: string }[];
  contestIntros: { categoryId: number; name: string }[];
  contestSignups: EventItem[];
  contestBoards: BoardResult[];
  trainings: { trainId: number; name: string }[];
  users: UserSearchResult[];
}

function Highlight({ text, keyword }: { text: string; keyword: string }) {
  const literal = keyword.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return (text || '').split(new RegExp(`(${literal})`, 'gi')).map((part, i) =>
    i % 2 ? <mark key={i}>{part}</mark> : part);
}

function Results({ keyword }: { keyword: string }) {
  const [result, setResult] = useState<{ data: SearchResults; now: number } | null>(null);
  const [failed, setFailed] = useState(false);
  const [retry, setRetry] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    axios.get<{ code: number; data?: SearchResults }>('/api/common/search', {
      params: { keyword }, signal: controller.signal, timeout: 15000,
    }).then(({ data }) => {
      if (controller.signal.aborted) return;
      if (data.code !== 200 || !data.data) throw new Error('Invalid search response');
      setResult({ data: data.data, now: Date.now() });
    }).catch(() => {
      if (!controller.signal.aborted) setFailed(true);
    });
    return () => controller.abort();
  }, [keyword, retry]);

  if (failed) return <Alert type="warning" showIcon title="搜索失败"
    action={<Button onClick={() => { setFailed(false); setRetry(n => n + 1); }}>重新搜索</Button>} />;
  if (!result) return <Skeleton active paragraph={{ rows: 5 }} />;

  const { data, now } = result;
  const row = (href: string, title: string, meta?: ReactNode, avatar?: ReactNode) => (
    <li key={href}>
      <Link href={href} className={styles.row}>
        {avatar}
        <strong><Highlight text={title} keyword={keyword} /></strong>
        {meta && <span className={styles.meta}>{meta}</span>}
        <ArrowRightOutlined className={styles.arrow} />
      </Link>
    </li>
  );

  const groups = [
    { title: '赛事介绍', rows: data.contestIntros?.map(item =>
      row(`/contest/intro/${item.categoryId}`, item.name)) },
    { title: '赛事', rows: data.contestSignups?.map(item => {
      const status = eventPhase(item, now);
      return row(`/contest/signup/${item.eventId}`, item.name,
        <Tag color={status.color}>{status.text}</Tag>);
    }) },
    { title: '比赛外榜', rows: data.contestBoards?.map(item => {
      const start = eventInstant(item.actualStartTime || item.eventStart);
      const end = eventInstant(item.actualEndTime || item.eventEnd);
      const text = now < start ? '即将开始' : now >= end ? '已结束' : '进行中';
      return row(`/contest/board/${item.boardId}`, item.name, text);
    }) },
    { title: '校队公告', rows: data.notices?.map(item => {
      const category = noticeCategory(item.type);
      return row(`/${category.type}/${item.infoId}`, item.title,
        <><Tag color={category.color}>{category.label}</Tag>{item.createTime?.slice(0, 10)}</>);
    }) },
    { title: '培训', rows: data.trainings?.map(item => row(`/training/${item.trainId}`, item.name)) },
    { title: '用户', rows: data.users?.map(item =>
      row(`/profile/${item.userId}`, userDisplayName(item), `#${item.userId}`,
        <Avatar src={item.avatarUrl} icon={<UserOutlined />} />)) },
  ].filter(group => group.rows?.length);

  if (!groups.length) return <Empty description="没有匹配的结果" />;
  return groups.map(({ title, rows }) => (
    <section className={styles.group} key={title}>
      <h2>{title}</h2>
      <ul>{rows}</ul>
    </section>
  ));
}

function SearchContent() {
  const keyword = useSearchParams().get('keyword')?.trim() || '';
  const router = useRouter();

  useEffect(() => {
    document.title = keyword ? `${keyword} · 全站搜索 · BESTI ACM` : '全站搜索 · BESTI ACM';
  }, [keyword]);

  return (
    <div className={styles.page}>
      <h1>全站搜索</h1>
      <form role="search" onSubmit={event => {
        event.preventDefault();
        const query = String(new FormData(event.currentTarget).get('keyword') || '').trim();
        router.push(query ? `/search?keyword=${encodeURIComponent(query)}` : '/search');
      }}>
        <Input key={keyword} name="keyword" size="large" defaultValue={keyword} allowClear
          autoFocus={!keyword} aria-label="搜索关键词" placeholder="搜索公告、赛事、培训或用户"
          onClear={() => { if (keyword) router.push('/search'); }} />
        <Button type="primary" htmlType="submit" size="large" icon={<SearchOutlined />}>搜索</Button>
      </form>
      {keyword && (
        <div aria-live="polite">
          <p className={styles.summary}>“{keyword}”的搜索结果</p>
          <Results key={keyword} keyword={keyword} />
        </div>
      )}
    </div>
  );
}

export default function SearchPage() {
  return (
    <>
      <SiteHeader />
      <main className="content-page-shell">
        <Suspense fallback={<Skeleton active />}>
          <SearchContent />
        </Suspense>
      </main>
    </>
  );
}
