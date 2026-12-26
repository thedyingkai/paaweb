export function noticeCategory(type: string) {
  if (type === 'news') return { type, label: '新闻', color: 'cyan' };
  if (type === 'publicity') return { type, label: '公示', color: 'orange' };
  return { type: 'notice', label: '通知', color: 'blue' };
}
