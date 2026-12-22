import Link from 'next/link';
import TeamBrand from './TeamBrand';

export default function SiteFooter() {
  return (
    <footer className="site-footer">
      <div className="site-footer-inner">
        <Link href="/" className="site-footer-brand" aria-label="北京电子科技学院 ACM 校队首页">
          <TeamBrand size={52} />
        </Link>
      </div>
    </footer>
  );
}
