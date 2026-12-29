import { useEffect, useState } from 'react';
import { Alert, Button, Empty, Spin, Table } from 'antd';
import { errorText, getHistory } from './resultsImport';
import type { HistoryItem } from './resultsImport';
import styles from './resultsImport.module.css';

function HistoryTable() {
  const [records, setRecords] = useState<HistoryItem[]>();
  const [error, setError] = useState('');

  useEffect(() => {
    const controller = new AbortController();
    getHistory(controller.signal).then(setRecords).catch(cause => {
      if (!controller.signal.aborted) setError(errorText(cause, '读取导入记录失败，请重试'));
    });
    return () => controller.abort();
  }, []);

  if (error) return <Alert showIcon type="error" title={error} />;
  if (!records) return <Spin />;
  return <Table<HistoryItem>
    className={styles.table} size="small" tableLayout="fixed" rowKey="batchId"
    dataSource={records} pagination={false}
    locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无导入记录" /> }}
    columns={[
      { title: '批次', render: (_, row) => <><strong>{row.family}</strong> #{row.batchId}</> },
      { title: '时间与操作人', width: '39%', render: (_, row) => <>{row.createdAt}<div className={styles.detail}>{row.operator}</div></> },
      { title: '导入结果', width: '34%', render: (_, row) => <>{row.imported} 条<div className={styles.detail}>关联 {row.linked} 人次</div></> },
    ]}
  />;
}

export default function RecentImports({ lastBatchId }: { lastBatchId?: number }) {
  const [open, setOpen] = useState(false);
  const [refresh, setRefresh] = useState(0);
  return <details className={styles.history} onToggle={event => setOpen(event.currentTarget.open)}>
    <summary>最近导入</summary>
    {open && <>
      <div className={styles.source}>
        <span className={styles.detail}>最近 20 批 · 北京时间</span>
        <Button type="link" size="small" onClick={() => setRefresh(value => value + 1)}>刷新</Button>
      </div>
      <HistoryTable key={`${lastBatchId}-${refresh}`} />
    </>}
  </details>;
}
