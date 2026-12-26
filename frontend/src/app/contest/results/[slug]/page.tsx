import { notFound, redirect } from 'next/navigation';
import { resultsUrl, type Board } from '@/lib/competitions';
import ActivityLayout from '../../ContestNav';
import { ArchivedBoard } from '../ArchivedResults';

export default async function ResultPage({params}: {params:Promise<{slug:string}>}) {
  const {slug} = await params;
  // Keep old bookmarks usable, even for archived matches with no registration.
  if (slug.startsWith('history-')) redirect(resultsUrl(slug));
  const archive = await fetch((process.env.API_URL || 'http://backend:8080') + '/leaderboard/archive',
    {cache: 'no-store'}).then(r => r.json()).catch(() => null);
  if (Array.isArray(archive?.data) && !archive.data.some((b: Board) => b.slug === slug)) notFound();
  if (archive?.data?.some((b:Board) => b.slug === slug && b.format === 'xcpc')) {
    redirect(resultsUrl(slug, 'xcpc'));
  }
  return <ActivityLayout><section className="activity-content"><ArchivedBoard slug={slug} /></section></ActivityLayout>;
}
