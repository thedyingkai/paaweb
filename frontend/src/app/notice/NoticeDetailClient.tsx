"use client";

import { Alert, Button, Card, Divider, Skeleton } from 'antd';
import {
  ClockCircleOutlined,
  DownloadOutlined,
  EyeOutlined,
  LeftOutlined,
  UserOutlined
} from '@ant-design/icons';
import axios from 'axios';
import Link from 'next/link';
import { useEffect, useState } from 'react';
import SiteHeader from '../components/SiteHeader';
import MarkdownContent from '../components/content/MarkdownContent';
import styles from './page.module.css';

interface Attachment {
  fileId: string | number;
  name: string;
}

interface NoticeDetail {
  title: string;
  publisherName?: string;
  createTime?: string;
  viewCount?: number;
  content?: string;
  attachments?: Attachment[];
}

interface NoticeDetailClientProps {
  id: string;
}

function NoticeContent({ id }: NoticeDetailClientProps) {
  const [data, setData] = useState<NoticeDetail | null>();
  const [retry, setRetry] = useState(0);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    axios.get<{ code: number; data?: NoticeDetail }>(`/api/notice/detail/${encodeURIComponent(id)}`, {
      signal: controller.signal, timeout: 15000,
    }).then(({ data }) => {
      if (!controller.signal.aborted) setData(data.code === 200 && data.data ? data.data : null);
    }).catch(() => {
      if (!controller.signal.aborted) setFailed(true);
    });
    return () => controller.abort();
  }, [id, retry]);

  if (failed) return <Alert type="warning" showIcon title="公告加载失败"
    action={<Button onClick={() => { setFailed(false); setRetry(n => n + 1); }}>重新加载</Button>} />;
  if (data === undefined) return <Skeleton active paragraph={{ rows: 10 }} />;
  if (!data) return <div className="bits-empty">公告不存在或暂时无法访问</div>;

  return (
    <article className={styles.detail}>
      <header>
        <h1>{data.title}</h1>
        <div className={styles.meta}>
          <span><UserOutlined /> {data.publisherName || '校队'}</span>
          {data.createTime && <time dateTime={data.createTime.replace(' ', 'T')}><ClockCircleOutlined /> {data.createTime}</time>}
          <span><EyeOutlined /> {data.viewCount || 0} 次浏览</span>
        </div>
      </header>
      <Divider />
      <div className="center-readable">
        <MarkdownContent content={data.content} />
      </div>
      {!!data.attachments?.length && (
        <>
          <Divider />
          <div className="attachment-panel">
            <strong><DownloadOutlined /> 附件下载</strong>
            {data.attachments.map(file => (
              <a key={file.fileId} href={`/api/file/download/${encodeURIComponent(file.fileId)}`}>{file.name}</a>
            ))}
          </div>
        </>
      )}
    </article>
  );
}

export default function NoticeDetailClient({ id }: NoticeDetailClientProps) {
  return (
    <>
      <SiteHeader />
      <main className="content-page-shell">
        <Card className="detail-card" variant="borderless" style={{ width: 'min(980px, 100%)', margin: '0 auto' }}>
          <Link href="/notice" style={{ color: '#1764bf' }}><LeftOutlined /> 全部公告</Link>
          <NoticeContent key={id} id={id} />
        </Card>
      </main>
    </>
  );
}
