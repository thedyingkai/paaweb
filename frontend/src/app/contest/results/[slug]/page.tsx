import ActivityLayout from '../../ContestNav';
import { ArchivedBoard } from '../ArchivedResults';

export default async function ResultPage({params}: {params:Promise<{slug:string}>}) {
  const {slug} = await params;
  return <ActivityLayout><section className="activity-content"><ArchivedBoard slug={slug} /></section></ActivityLayout>;
}
