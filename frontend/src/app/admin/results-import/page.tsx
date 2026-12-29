'use client';

import { useEffect, useEffectEvent, useRef, useState } from 'react';
import Link from 'next/link';
import dayjs from 'dayjs';
import { contestStageLabels } from '@/lib/besti-members';
import {
  Alert, Button, ConfigProvider, DatePicker, Dropdown, Input, Progress, Result, Pagination, Segmented, Spin, Typography, Upload, message,
} from 'antd';
import zhCN from 'antd/locale/zh_CN';
import {
  CloudUploadOutlined, DownOutlined, DownloadOutlined, FileOutlined, LinkOutlined, ReloadOutlined,
} from '@ant-design/icons';
import PreviewTable from './PreviewTable';
import RecentImports from './RecentImports';
import {
  checkSource, confirmImport, errorText, extensions, families, fillDate, getPreview, getTemplate, isStationUrl, pastedTable, templates,
} from './resultsImport';
import type { Family, Preview, Receipt, Source, Template } from './resultsImport';
import styles from './resultsImport.module.css';

type Batch =
  | { phase: 'idle' }
  | { phase: 'reading'; source: Source; percent: number }
  | { phase: 'preview' | 'saving'; source: Source; preview: Preview }
  | { phase: 'error'; source?: Source; reason: string }
  | { phase: 'done'; receipt: Receipt };

const extraFormats = {
  自动: 'PDF、DOCX、JSON，可混合上传',
  蓝桥杯: '蓝桥杯获奖名单 PDF（含扫描件）',
  XCPC: 'XCPCIO 赛站 JSON 或校队 records.json',
  天梯赛: '全国个人奖名单 DOCX 或文字版 PDF',
};
const stageHints = {
  自动: '已在赛事全称中写明的赛种、阶段和蓝桥杯组别可以留空。支持在同一张表中混合填写。',
  蓝桥杯: 'D 列填省赛或国赛，E 列填组别。每名选手一行。',
  XCPC: 'D 列填 ICPC 或 CCPC，E 列填阶段。每队一行，多名队员用顿号分隔。',
  天梯赛: '仅导入全国个人奖。D 列填国赛或留空，E 列填个人奖或留空。每名选手一行。',
};

function SourceName({ source }: { source: Source }) {
  if (typeof source === 'string') return <span><LinkOutlined /> {source}</span>;
  if (source.length === 1) return <span><FileOutlined /> {source[0].name}</span>;
  return <details>
    <summary>已选择 {source.length} 个文件</summary>
    {source.map((file, index) => <div key={index}><FileOutlined /> {file.name}</div>)}
  </details>;
}

function MissingDates({ preview, disabled, onChange }: {
  preview: Preview;
  disabled: boolean;
  onChange: (group: number, date: string | null) => void;
}) {
  const [page, setPage] = useState(1);
  const groups = preview.dateGroups ?? [];
  if (!groups.length) return null;
  const offset = (page - 1) * 5;
  return <section className={styles.dates} aria-label="补充比赛日期">
    <strong>补充比赛日期</strong>
    {groups.slice(offset, offset + 5).map(group => <div key={group.id} className={styles.date}>
      <label htmlFor={'event-date-' + group.id}>{group.event}
        <span className={styles.detail}>{[group.family, contestStageLabels[group.stage], group.count + ' 条'].filter(Boolean).join(' · ')}</span>
      </label>
      <DatePicker id={'event-date-' + group.id} placeholder="选择比赛日期"
        value={group.date ? dayjs(group.date) : null} status={group.date ? undefined : 'warning'}
        disabledDate={value => value.isAfter(dayjs(), 'day') || value.year() < 1970}
        format="YYYY-MM-DD" disabled={disabled} onChange={value => onChange(group.id, value?.format('YYYY-MM-DD') ?? null)} />
    </div>)}
    {groups.length > 5 && <Pagination size="small" simple current={page} pageSize={5} total={groups.length}
      showSizeChanger={false} onChange={setPage} />}
  </section>;
}

export default function ResultsImportPage() {
  const [family, setFamily] = useState<Family>('自动');
  const [updating, setUpdating] = useState(false);
  const [url, setUrl] = useState('');
  const [batch, setBatch] = useState<Batch>({ phase: 'idle' });
  const [downloading, setDownloading] = useState(false);
  const [notice, context] = message.useMessage();
  const active = useRef<AbortController | null>(null);
  const confirming = useRef(false);
  const saving = batch.phase === 'saving';
  const source = 'source' in batch ? batch.source : undefined;
  const acceptsLink = family === '自动' || family === 'XCPC';
  const choosing = batch.phase === 'idle' || batch.phase === 'error';

  useEffect(() => () => active.current?.abort(), []);

  const pasteSource = useEffectEvent((event: ClipboardEvent) => {
    const target = event.target;
    if (event.defaultPrevented || (target instanceof HTMLElement && target.id !== 'xcpc-url' &&
      (target.isContentEditable || target.closest('input, textarea')))) return;
    const text = event.clipboardData?.getData('text/plain');
    if (!text) return;
    if (acceptsLink && isStationUrl(text)) {
      event.preventDefault();
      setUrl(text.trim());
      void read(text.trim());
      return;
    }
    const table = pastedTable(text);
    if (table) {
      event.preventDefault();
      void read([table]);
    }
  });

  useEffect(() => {
    if (!choosing) return;
    const listener = (event: ClipboardEvent) => pasteSource(event);
    window.addEventListener('paste', listener);
    return () => window.removeEventListener('paste', listener);
  }, [choosing]);

  useEffect(() => {
    if (batch.phase !== 'preview') return;
    const timer = window.setTimeout(() => {
      setBatch(current => current === batch
        ? { phase: 'error', source: batch.source, reason: '预览已超过 15 分钟，请重新预览后导入' }
        : current);
    }, 15 * 60 * 1000);
    return () => window.clearTimeout(timer);
  }, [batch]);

  function reset() {
    active.current?.abort();
    setBatch({ phase: 'idle' });
  }

  function changeSource() {
    reset();
    setUrl('');
  }

  async function download(template: Template) {
    setDownloading(true);
    try {
      const blob = await getTemplate(template);
      const link = document.createElement('a');
      link.href = URL.createObjectURL(blob);
      link.download = `${template}成绩导入模板.xlsx`;
      link.click();
      window.setTimeout(() => URL.revokeObjectURL(link.href), 1000);
    } catch (error) {
      notice.error(errorText(error, '模板下载失败，请稍后重试'));
    } finally {
      setDownloading(false);
    }
  }

  async function read(input: Source, category = family) {
    if (confirming.current) return;
    active.current?.abort();
    if (Array.isArray(input)) setUrl('');
    const reason = checkSource(category, input);
    if (reason) {
      setBatch({ phase: 'error', reason });
      return;
    }
    const controller = new AbortController();
    active.current = controller;
    setBatch({ phase: 'reading', source: input, percent: 0 });
    try {
      const preview = await getPreview(category, input, undefined, controller.signal, percent => {
        if (!controller.signal.aborted) {
          setBatch(current => current.phase === 'reading' && current.source === input ? { ...current, percent } : current);
        }
      });
      if (!controller.signal.aborted) setBatch({ phase: 'preview', source: input, preview });
    } catch (error) {
      if (!controller.signal.aborted) {
        setBatch({ phase: 'error', source: input, reason: errorText(error, '读取失败，请检查来源和网络后重新预览') });
      }
    } finally {
      if (active.current === controller) active.current = null;
    }
  }

  async function updateDate(group: number, date: string | null) {
    if (batch.phase !== 'preview' || confirming.current || active.current) return;
    const controller = new AbortController();
    active.current = controller;
    setUpdating(true);
    try {
      const preview = await fillDate(batch.preview.token, group, date, controller.signal);
      if (!controller.signal.aborted) setBatch({ ...batch, preview });
    } catch (error) {
      if (!controller.signal.aborted) {
        setBatch({ phase: 'error', source: batch.source, reason: errorText(error, '未能补充日期，请重新预览') });
      }
    } finally {
      if (active.current === controller) active.current = null;
      setUpdating(false);
    }
  }

  async function submit(selected: ReadonlySet<number>) {
    if (batch.phase !== 'preview' || confirming.current || active.current) return;
    confirming.current = true;
    setBatch({ ...batch, phase: 'saving' });
    try {
      const receipt = await confirmImport(batch.preview, selected);
      setUrl('');
      setBatch({ phase: 'done', receipt });
    } catch (error) {
      setBatch({
        phase: 'error', source: batch.source,
        reason: errorText(error, '未能确认导入结果，请核对已导入的成绩后重新预览'),
      });
    } finally {
      confirming.current = false;
    }
  }

  return <ConfigProvider locale={zhCN}>
    {context}
    <div className={styles.page}>
      <div className={styles.heading}>
        <Typography.Title level={2} style={{ margin: 0 }}>成绩导入</Typography.Title>
        {batch.phase !== 'done' && <Dropdown trigger={['click']} disabled={saving || downloading} menu={{
          items: templates.map(template => ({
            key: template, label: `${template}模板`, onClick: () => download(template),
          })),
        }}>
          <Button icon={<DownloadOutlined />} loading={downloading}>下载模板 <DownOutlined /></Button>
        </Dropdown>}
      </div>
      {batch.phase === 'done' ? <Result status="success" title={`已导入 ${batch.receipt.imported} 条成绩`}
        subTitle={`批次 ${batch.receipt.batchId} · 已关联 ${batch.receipt.linked} 人次`}
        extra={<div className={styles.resultActions}>
          <Button type="primary" onClick={reset}>继续导入</Button>
          <Link href="/honor">查看荣誉墙</Link>
          <Link href="/admin/history-awards">历史战绩归属</Link>
        </div>} /> : <>
        <div className={styles.settings}>
          <Segmented<Family> size="large" block aria-label="赛事类别" options={[...families]}
            value={family} disabled={saving || updating || batch.phase === 'reading'} onChange={value => {
              setFamily(value);
              if (source && !checkSource(value, source)) {
                void read(source, value);
              } else {
                changeSource();
              }
            }} />
        </div>

        {batch.phase === 'error' && <Alert showIcon type="error" title={batch.reason}
          description={source && <SourceName source={source} />}
          action={source && <Button size="small" icon={<ReloadOutlined />} onClick={() => read(source)}>重新预览</Button>} />}

        {choosing && <>
          <Upload.Dragger multiple showUploadList={false} className={styles.upload}
            accept={{ format: extensions[family].join(','), filter: 'native' }}
            onDrop={event => {
              if (!acceptsLink || event.dataTransfer.files.length) return;
              const text = event.dataTransfer.getData('text/plain').trim();
              if (isStationUrl(text)) {
                setUrl(text);
                void read(text);
              }
            }}
            beforeUpload={(file, files) => {
              // Ant Design 逐文件回调，整批文件只提交一次，避免漏掉不支持的格式。
              if (file === files[0]) void read(files);
              return Upload.LIST_IGNORE;
            }}
          >
            <CloudUploadOutlined className={styles.cloud} />
            <p className={styles.prompt}>点击选择或拖放成绩文件</p>
            <p>支持 Excel、CSV、TSV、ZIP、{extraFormats[family]}</p>
            <p className={styles.detail}>也可复制含表头的成绩表，直接粘贴到此页</p>
            <p className={styles.limit}>最多 8 个文件 · 单个不超过 10 MiB · 合计不超过 32 MiB</p>
          </Upload.Dragger>
          {acceptsLink && <form className={styles.urlForm} onSubmit={event => {
            event.preventDefault();
            void read(url.trim());
          }}>
            <label htmlFor="xcpc-url">或粘贴 XCPCIO 赛站链接</label>
            <div className={styles.urlFields}>
              <Input id="xcpc-url" allowClear prefix={<LinkOutlined />} placeholder="https://board.xcpcio.com/icpc/51st/nanchang"
                value={url} onChange={event => { reset(); setUrl(event.target.value); }} />
              <Button htmlType="submit" type="primary" disabled={!url.trim()}>读取</Button>
            </div>
          </form>}
          <details className={styles.guide}>
            <summary>支持哪些格式？</summary>
            <p>多份成绩可直接拖入 ZIP，无需解压。解压后每批最多 32 个文件，其中扫描件最多 8 份。大小限制同上。</p>
            {acceptsLink && <p>XCPCIO 可以粘贴赛站链接，或一起拖入同一站的 config.json、team.json、run.json 和对应的 organizations.json（如有）。多个赛站请每站使用一个 ZIP。</p>}
            <p>Excel 读取所有可见成绩表。表格按列名识别，列顺序不限。保留学校列时只读北京电子科技学院的记录。缺少日期可在预览中按比赛补填。</p>
            <p>{stageHints[family]} Excel 公式请先粘贴为值。</p>
          </details>
        </>}

        {batch.phase === 'reading' && <div className={styles.progress} role="status">
          <Spin />
          <strong>{typeof batch.source === 'string' ? '正在读取赛站成绩' :
            batch.percent < 100 ? '正在上传文件' : '正在解析成绩并匹配参赛者'}</strong>
          <SourceName source={batch.source} />
          {Array.isArray(batch.source) && batch.percent < 100 && <Progress percent={batch.percent} size="small" />}
          <Button onClick={reset}>取消读取</Button>
        </div>}

        {(batch.phase === 'preview' || batch.phase === 'saving') && <>
          <div className={styles.source}>
            <SourceName source={batch.source} />
            <Button size="small" disabled={saving || updating} onClick={changeSource}>更换来源</Button>
          </div>
          <MissingDates preview={batch.preview} disabled={saving || updating} onChange={updateDate} />
          <PreviewTable saving={saving} updating={updating} preview={batch.preview} onConfirm={submit} />
        </>}
      </>}
      <RecentImports lastBatchId={batch.phase === 'done' ? batch.receipt.batchId : undefined} />
    </div>
  </ConfigProvider>;
}
