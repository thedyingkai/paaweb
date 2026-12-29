"use client";

import { Card, Empty, Select, Segmented, Skeleton, Typography } from 'antd';
import ReactECharts from 'echarts-for-react';
import dayjs from 'dayjs';
import { useMemo, useState } from 'react';

import { ratingExtras, ratingSeries, ratingValue, type RatingHistoryItem, type RatingSeries } from '@/lib/competition-points';
import styles from './ProfileDataAnalysis.module.css';

const { Title } = Typography;

interface PlatformStat {
  name: string;
  count: number;
  color?: string;
}

interface DashboardData {
  totalSolved?: number;
  last7DaysSolved?: number;
  last30DaysSolved?: number;
  lastYearSolved?: number;
  platformStats?: PlatformStat[];
  dailyHeatmap?: [string, number][];
  maxDifficultyHeatmap?: [string, number][];
}

interface ProfileDataAnalysisProps {
  loading?: boolean;
  dashboard: DashboardData | null;
  ratingHistory: RatingHistoryItem[];
}

const ratingColorMap: Record<RatingSeries, string> = {
  总分: '#1677ff',
  XCPC: '#fa8c16',
  蓝桥杯: '#7c3aed',
  天梯赛: '#008ca3',
  刷题: '#13a366'
};

const ProfileDataAnalysis = ({ loading, dashboard, ratingHistory }: ProfileDataAnalysisProps) => {
  const [ratingType, setRatingType] = useState<RatingSeries>('总分');
  const [heatYear, setHeatYear] = useState(dayjs().year());
  const latest = ratingHistory.at(-1);
  const extras = latest && ratingType === '总分' ? ratingExtras(latest) : null;

  const ratingOption = useMemo(() => {
    const recent = ratingHistory.slice(-8);
    const color = ratingColorMap[ratingType];
    return {
      tooltip: { trigger: 'axis', confine: true },
      grid: { left: 8, right: 12, top: 24, bottom: 12, containLabel: true },
      xAxis: {
        type: 'category',
        data: recent.map(item => item.termName || item.contestName || '记录'),
        boundaryGap: true,
        axisLabel: { rotate: recent.length > 2 ? 24 : 0, hideOverlap: true, width: 100, overflow: 'truncate', color: '#526c81' }
      },
      yAxis: { type: 'value', axisLabel: { color: '#6d8495' }, splitLine: { lineStyle: { color: 'rgba(120,180,220,0.18)' } } },
      series: [{
        name: ratingType,
        data: recent.map(item => ratingValue(item, ratingType)),
        type: 'line',
        smooth: false,
        symbol: 'circle',
        symbolSize: 7,
        itemStyle: { color },
        areaStyle: {
          color: {
            type: 'linear',
            x: 0,
            y: 0,
            x2: 0,
            y2: 1,
            colorStops: [
              { offset: 0, color: `${color}66` },
              { offset: 1, color: `${color}00` }
            ]
          }
        }
      }]
    };
  }, [ratingHistory, ratingType]);

  const getHeatmapOption = (source: [string, number][] = [], isDifficulty: boolean) => ({
    tooltip: {
      position: 'top',
      confine: true,
      formatter: (params: { data: [string, number] }) => (
        isDifficulty ? `${params.data[0]} 最大难度：${params.data[1] === 0 ? 'N/A（当日通过题目均无难度数据）' : params.data[1]}` : `${params.data[0]}：${params.data[1]} 题`
      )
    },
    visualMap: isDifficulty ? {
      type: 'piecewise',
      orient: 'horizontal',
      left: 'center',
      bottom: 0,
      pieces: [
        { gte: 3000, label: '3000+', color: '#aa0000' },
        { min: 2400, max: 2999, label: 'Red+', color: '#ff3333' },
        { min: 1900, max: 2399, label: 'Master', color: '#ff88ff' },
        { min: 1600, max: 1899, label: 'Expert', color: '#aaaaff' },
        { min: 1200, max: 1599, label: 'Pupil', color: '#77d977' },
        { min: 1, max: 1199, label: 'Newbie', color: '#d2dae2' },
        { value: 0, label: 'N/A', color: '#000000' }
      ],
      textStyle: { color: '#6d8495', fontSize: 10 }
    } : {
      type: 'piecewise',
      orient: 'horizontal',
      left: 'center',
      bottom: 0,
      pieces: [
        { gte: 5, label: '5 题及以上', color: '#216e39' },
        { min: 3, max: 4, label: '3-4', color: '#30a14e' },
        { min: 1, max: 2, label: '1-2', color: '#9be9a8' },
        { value: 0, label: '0 题', color: '#e8eef3' }
      ],
      textStyle: { color: '#6d8495', fontSize: 10 }
    },
    calendar: {
      top: 26,
      left: 38,
      right: 22,
      cellSize: ['auto', 14],
      range: String(heatYear),
      itemStyle: { color: '#e8eef3', borderWidth: 2, borderColor: 'rgba(255,255,255,0.9)' },
      yearLabel: { show: false },
      dayLabel: { nameMap: ['日', '一', '二', '三', '四', '五', '六'], firstDay: 1, color: '#526c81' },
      monthLabel: { nameMap: Array.from({length: 12}, (_, i) => (i + 1) + '月'), color: '#526c81' },
      splitLine: { show: false }
    },
    series: [{ type: 'heatmap', coordinateSystem: 'calendar', data: source }]
  });

  const yearOptions = Array.from({ length: 5 }, (_, index) => dayjs().year() - index).map(year => ({
    value: year,
    label: `${year}年`
  }));

  return (
    <Skeleton loading={loading} active paragraph={{ rows: 8 }}>
      <div className={`profile-analysis ${styles.analysis}`}>
        <Card className="soft-panel analysis-chart-card" variant="borderless">
          <div className="panel-title-row profile-rating-header">
            <Title level={4}>个人积分趋势</Title>
            <Segmented<RatingSeries>
              aria-label="积分项目"
              value={ratingType}
              onChange={setRatingType}
              options={[...ratingSeries]}
            />
          </div>
          {latest ? (
            <>
              <div className={styles.summary}>
                <span>{latest.termName || latest.contestName || '最近记录'} · {ratingType}</span>
                <strong>{ratingValue(latest, ratingType)} 分</strong>
                {!!extras?.other && <span>含其他赛事及证书 {extras.other} 分</span>}
                {!!extras?.unitemized && <span>含未提供分项的历史积分 {extras.unitemized} 分</span>}
              </div>
              <ReactECharts option={ratingOption} style={{ height: 'clamp(260px, 48vw, 340px)' }} />
            </>
          ) : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无积分记录" />}
        </Card>

        <Card className="soft-panel analysis-chart-card" variant="borderless">
          <div className="panel-title-row">
            <Title level={4}>年度刷题热力图</Title>
            <Select aria-label="刷题年份" value={heatYear} onChange={setHeatYear} options={yearOptions} style={{ width: 104 }} />
          </div>
          {dashboard ? (
            <div className={styles.calendar} tabIndex={0} role="region" aria-label={`${heatYear} 年刷题热力图`}>
              <div className="heatmap-title">每日解题数</div>
              <ReactECharts option={getHeatmapOption(dashboard.dailyHeatmap, false)} style={{ height: 180, minWidth: 580 }} />
              <div className="heatmap-title">每日最大难度</div>
              <ReactECharts option={getHeatmapOption(dashboard.maxDifficultyHeatmap, true)} style={{ height: 180, minWidth: 580 }} />
            </div>
          ) : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无刷题数据" />}
        </Card>
      </div>
    </Skeleton>
  );
};

export default ProfileDataAnalysis;
