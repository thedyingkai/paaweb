import ShowcaseClient from './ShowcaseClient';
import { loadHomeData } from './home-data';

export const dynamic = 'force-dynamic';

async function fetchHomeContents() {
  const baseUrl = process.env.API_URL || 'http://localhost:8080';
  const initialNow = Date.now();
  const initialData = await loadHomeData(async path => {
    const response = await fetch(`${baseUrl}${path}`, {
      cache: 'no-store',
      signal: AbortSignal.timeout(5000),
    });
    if (!response.ok) throw new Error(`Failed to fetch ${path}`);
    return response.json();
  }, initialNow);
  return { initialData, initialNow };
}

export default async function Page() {
  const { initialData, initialNow } = await fetchHomeContents();
  const bestHonorIds = (process.env.HOME_BEST_HONOR_IDS || '').split(',').map(id => id.trim()).filter(Boolean);

  return <ShowcaseClient initialData={initialData} initialNow={initialNow} bestHonorIds={bestHonorIds} />;
}
