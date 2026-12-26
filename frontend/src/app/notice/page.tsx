import { Metadata } from 'next';
import NoticeListClient from './NoticeListClient';

export const metadata: Metadata = {
  title: { absolute: '校队公告' },
};

export default function NoticePage() {
  return <NoticeListClient />;
}
