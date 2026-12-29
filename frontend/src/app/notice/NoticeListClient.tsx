"use client";

import { Alert, Button, Empty, Input, Pagination, Skeleton, Tag } from 'antd';
import { EyeOutlined, SearchOutlined, UserOutlined } from '@ant-design/icons';
import axios from 'axios';
import dayjs from 'dayjs';
import { useEffect, useState } from 'react';
import SiteHeader from '../components/SiteHeader';
import { noticeCategory } from '@/lib/notice-category';
import Link from 'next/link';
import styles from './page.module.css';

interface NoticeItem {
  infoId: number | string;
  title: string;
  type: string;
  content?: string;
  createTime?: string;
  publisherName?: string;
  viewCount?: number;
}

const stripMarkdown = (value?: string) =>
  (value || '')
    .replace(/!\[[^\]]*\]\([^)]+\)/g, '')
    .replace(/\[([^\]]+)\]\([^)]+\)/g, '$1')
    .replace(/<[^>]+>/g, '')
    .replace(/[#*_`>\-[\]()]/g, '')
    .replace(/\s+/g, ' ')
    .trim();

const pageSize = 10;
type PageData = { records: NoticeItem[]; total: number };

function NoticeResults({ page, keyword, onPageChange }: {
  page: number; keyword: string; onPageChange: (page: number) => void;
}) {
  const [data, setData] = useState<PageData | null>(null);
  const [failed, setFailed] = useState(false);
  const [retry, setRetry] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    axios.get<{ code: number; data?: PageData }>('/api/notice/list', {
      params: { type: 'all', current: page, size: pageSize, keyword: keyword || undefined },
      signal: controller.signal, timeout: 15000,
    }).then(({ data }) => {
      if (controller.signal.aborted) return;
      if (data.code !== 200 || !data.data || !Array.isArray(data.data.records)) throw new Error('Invalid notice response');
      setData(data.data);
    }).catch(() => {
      if (!controller.signal.aborted) setFailed(true);
    });
    return () => controller.abort();
  }, [page, keyword, retry]);

  if (failed) return <Alert type="warning" showIcon title="公告加载失败"
    action={<Button onClick={() => { setFailed(false); setRetry(n => n + 1); }}>重新加载</Button>} />;
  if (!data) return <Skeleton active paragraph={{ rows: 8 }} />;
  if (!data.records.length) return <Empty description={keyword ? '没有匹配的公告' : '暂无公告'} />;

  return (
    <>
      <ul className={styles.list}>
        {data.records.map(item => {
          const category = noticeCategory(item.type);
          const summary = stripMarkdown(item.content).slice(0, 128);
          return (
            <li key={item.infoId}>
              <Link className={styles.row} href={`/${category.type}/${item.infoId}`}>
                <div className={styles.title}>
                  <Tag color={category.color}>{category.label}</Tag>
                  <h2>{item.title}</h2>
                </div>
                {summary && <p>{summary}</p>}
                <div className={styles.meta}>
                  <span><UserOutlined /> {item.publisherName || '校队'}</span>
                  {item.createTime && dayjs(item.createTime).isValid() &&
                    <time dateTime={item.createTime.replace(' ', 'T')}>{dayjs(item.createTime).format('YYYY-MM-DD')}</time>}
                  <span><EyeOutlined /> {item.viewCount || 0} 次浏览</span>
                </div>
              </Link>
            </li>
          );
        })}
      </ul>
      {data.total > pageSize &&
        <Pagination align="center" current={page} total={Number(data.total)} responsive showLessItems
          pageSize={pageSize} showSizeChanger={false} onChange={onPageChange} style={{ marginTop: 20 }} />}
    </>
  );
}

export default function NoticeListClient() {
  const [page, setPage] = useState(1);
  const [input, setInput] = useState('');
  const [keyword, setKeyword] = useState('');

  useEffect(() => {
    const query = input.trim();
    if (query === keyword) return;
    const timer = window.setTimeout(() => {
      setPage(1);
      setKeyword(query);
    }, 300);
    return () => window.clearTimeout(timer);
  }, [input, keyword]);

  return (
    <>
      <SiteHeader />
      <main className="content-page-shell">
        <div className={styles.page}>
          <header>
            <h1>校队公告</h1>
            <Input className={styles.search} prefix={<SearchOutlined />} allowClear
              aria-label="搜索公告标题" placeholder="搜索公告标题" value={input}
              onChange={event => setInput(event.target.value)} />
          </header>
          <NoticeResults key={`${page}:${keyword}`} page={page} keyword={keyword} onPageChange={next => {
            setPage(next);
            window.scrollTo({ top: 0 });
          }} />
        </div>
      </main>
    </>
  );
}
