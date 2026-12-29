import { useMemo, useState } from 'react';
import { Alert, Button, Checkbox, Empty, Grid, Input, Select, Table, Tag } from 'antd';
import type { TableColumnsType } from 'antd';
import { ImportOutlined, SearchOutlined, StarFilled } from '@ant-design/icons';
import { contestStageLabels } from '@/lib/besti-members';
import { filterRows, readyIds } from './resultsImport';
import type { Preview, ResultRow, Status } from './resultsImport';
import styles from './resultsImport.module.css';

const states = {
  ready: { name: '可导入', color: 'success', hint: '' },
  duplicate: { name: '重复', color: 'default', hint: '已存在相同成绩' },
  unmatched: { name: '未匹配', color: 'warning', hint: '请核对参赛者姓名和实名信息' },
  conflict: { name: '有冲突', color: 'error', hint: '请核对已有记录和原始成绩' },
  invalid: { name: '无效', color: 'error', hint: '请检查原始数据' },
};
const statuses = Object.keys(states) as Status[];

function eventCell(row: ResultRow) {
  const stage = row.stage === 'preliminary' ? '预选赛' : contestStageLabels[row.stage] || row.stage;
  return <>
    <strong>{row.event || '缺少赛事名称'}</strong>
    <div className={styles.detail}>{[row.date, row.family, stage, row.division].filter(Boolean).join(' · ')}</div>
    <div className={styles.detail}>{row.source}</div>
  </>;
}

function peopleCell(row: ResultRow) {
  return <>
    {row.team && <div>{row.team}</div>}
    <div>{row.members.join('、') || '未提供姓名'}</div>
    {row.members.length > 0 && <div className={styles.detail}>已匹配 {row.matched} / {row.members.length} 人</div>}
  </>;
}

function resultCell(row: ResultRow) {
  const metrics = [
    row.score != null && `${row.score} 分`,
    row.rank != null && `第 ${row.rank} 名`,
    row.solved != null && `通过 ${row.solved} 题`,
    row.penalty != null && `罚时 ${row.penalty}`,
  ].filter(Boolean);
  return <>
    <div>
      {row.starred && <StarFilled aria-label="打星" className={styles.star} />}
      {row.starred && !row.result?.includes('打星') && '打星 · '}
      {row.result || '—'}
    </div>
    {!!metrics.length && <div className={styles.detail}>{metrics.join(' · ')}</div>}
  </>;
}

function statusCell(row: ResultRow) {
  const { color, name, hint } = states[row.status];
  return <>
    <Tag color={color}>{name}</Tag>
    {(row.message || hint) && <div className={styles.detail}>{row.message || hint}</div>}
  </>;
}

const columns: TableColumnsType<ResultRow> = [
  { title: '赛事与来源', key: 'event', render: (_, row) => eventCell(row) },
  { title: '参赛者', key: 'members', width: '21%', render: (_, row) => peopleCell(row) },
  { title: '成绩', key: 'result', width: '18%', render: (_, row) => resultCell(row) },
  { title: '核对结果', key: 'status', width: '23%', render: (_, row) => statusCell(row) },
];

const mobileColumns: TableColumnsType<ResultRow> = [{
  title: '成绩明细', key: 'details',
  render: (_, row) => <div className={styles.mobileRecord}>
    <div>{eventCell(row)}</div>
    <div>{peopleCell(row)}</div>
    <div>{resultCell(row)}</div>
    <div>{statusCell(row)}</div>
  </div>,
}];

interface Props {
  preview: Preview;
  saving: boolean;
  updating?: boolean;
  onConfirm: (selected: ReadonlySet<number>) => void;
}

export default function PreviewTable({ preview, saving, updating, onConfirm }: Props) {
  const { items, warnings, scanned } = preview;
  const { md } = Grid.useBreakpoint();
  const eligible = useMemo(() => readyIds(items), [items]);
  const [filter, setStatus] = useState<Status | 'all'>();
  const [keyword, setKeyword] = useState('');
  const [page, setPage] = useState(1);
  // IDs remain stable when the server fills in an event date. Keep manual exclusions across rechecks.
  const [excluded, setExcluded] = useState(() => new Set<number>());
  const selected = useMemo(() => new Set(eligible.filter(id => !excluded.has(id))), [eligible, excluded]);
  function choose(ids: ReadonlySet<number>) {
    setExcluded(previous => {
      const next = new Set(previous);
      for (const id of eligible) {
        if (ids.has(id)) next.delete(id);
        else next.add(id);
      }
      return next;
    });
  }
  const counts = useMemo(() => {
    const totals = { ready: 0, duplicate: 0, unmatched: 0, conflict: 0, invalid: 0 };
    for (const item of items) totals[item.status]++;
    return totals;
  }, [items]);
  const filters = [
    { value: 'all' as const, label: `全部 ${items.length}` },
    ...statuses.filter(value => counts[value] > 0 && counts[value] < items.length).map(value => ({
      value, label: `${states[value].name} ${counts[value]}`,
    })),
  ];
  const status = filters.some(option => option.value === filter) && filter
    ? filter : eligible.length && eligible.length < items.length ? 'ready' : 'all';
  const rows = useMemo(() => filterRows(items, status, keyword), [items, status, keyword]);
  const hidden = selected.size - rows.filter(row => selected.has(row.id)).length;
  const skipped = [
    counts.duplicate && `${counts.duplicate} 条已收录或重复`,
    counts.unmatched && `${counts.unmatched} 条未匹配实名账号`,
    counts.conflict && `${counts.conflict} 条有冲突`,
    counts.invalid && `${counts.invalid} 条信息不完整或无效`,
  ].filter(Boolean).join('，');

  return <section aria-label="成绩预览" className={styles.preview}>
    {scanned && eligible.length > 0 && <Alert type="warning" showIcon title="扫描件已自动识别，建议核对将要导入的姓名、组别和奖项。" />}
    {warnings.length > 0 && <Alert type="warning" showIcon title={warnings[0]}
      description={warnings.length > 1 && <details>
        <summary>另有 {warnings.length - 1} 条提示</summary>
        {warnings.slice(1).map((warning, index) => <p key={index}>{warning}</p>)}
      </details>} />}
    <div className={styles.toolbar}>
      <h3>{eligible.length ? `可导入 ${eligible.length} 条成绩` : '本批没有可导入的成绩'}</h3>
      {eligible.length > 0 && <span className={styles.detail}>预览有效期 15 分钟</span>}
    </div>
    {skipped && <div className={styles.summary} role="status">{skipped}，已自动跳过。</div>}
    {(filters.length > 1 || items.length > 10) && <div className={styles.filterBar}>
      {filters.length > 1 && (md ? <div role="group" aria-label="按核对结果筛选" className={styles.filters}>
        {filters.map(option => <Button key={option.value} size="small"
          type={status === option.value ? 'primary' : 'text'} aria-pressed={status === option.value}
          onClick={() => { setStatus(option.value); setPage(1); }}
        >{option.label}</Button>)}
      </div> : <Select aria-label="按核对结果筛选" options={filters} value={status}
        onChange={value => { setStatus(value); setPage(1); }} />)}
      <Input allowClear className={styles.search} prefix={<SearchOutlined />} placeholder="搜索当前列表"
        aria-label="搜索成绩" value={keyword} onChange={event => { setKeyword(event.target.value); setPage(1); }} />
    </div>}
    {eligible.length > 0 && <div className={styles.commitBar}>
      <div className={styles.options}>
        <Checkbox checked={!!eligible.length && selected.size === eligible.length}
          indeterminate={selected.size > 0 && selected.size < eligible.length}
          disabled={saving || updating || !eligible.length}
          onChange={event => choose(new Set(event.target.checked ? eligible : []))}
        >全选可导入项（{eligible.length} 条）</Checkbox>
        <span className={styles.detail} aria-live="polite">
          {hidden > 0 ? `已选项中有 ${hidden} 条不在当前筛选内` : ''}
        </span>
      </div>
      <Button type="primary" icon={<ImportOutlined />} disabled={!selected.size || updating}
        loading={saving} onClick={() => onConfirm(selected)}
      >{saving ? '正在导入' : `一键导入 ${selected.size} 条`}</Button>
    </div>}
    <Table<ResultRow>
      size="small" tableLayout="fixed" className={styles.table} rowKey="id"
      columns={md ? columns : mobileColumns} dataSource={rows}
      locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE}
        description={items.length ? '没有符合筛选条件的成绩' : '未读取到本校成绩，请检查赛事和来源'} /> }}
      rowSelection={!eligible.length ? undefined : {
        columnWidth: 40, preserveSelectedRowKeys: true, selectedRowKeys: [...selected],
        getTitleCheckboxProps: () => ({ 'aria-label': '选择本页可导入的成绩' }),
        getCheckboxProps: row => ({
          disabled: saving || updating || row.status !== 'ready',
          'aria-label': `选择第 ${row.id} 条成绩`,
        }),
        onChange: keys => choose(new Set(keys.map(Number))),
      }}
      pagination={{
        current: Math.min(page, Math.max(1, Math.ceil(rows.length / 10))),
        onChange: setPage, defaultPageSize: 10, hideOnSinglePage: true,
        size: 'small', simple: !md, showSizeChanger: false, showLessItems: true,
      }}
    />
  </section>;
}
