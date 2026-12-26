'use client';

import Link from 'next/link';
import { Button, Dropdown } from 'antd';
import { DownOutlined } from '@ant-design/icons';

type Action = { href: string; label: string };

export default function MoreActions({ items }: { items: (Action | false | undefined)[] }) {
  const links = items.filter((item): item is Action => Boolean(item));
  if (!links.length) return null;

  return (
    <Dropdown
      trigger={['click']}
      placement="bottomRight"
      menu={{
        items: links.map(({ href, label }) => ({
          key: href,
          label: <Link href={href} style={{ fontSize: 14 }}>{label}</Link>,
        })),
      }}
    >
      <Button type="text" aria-haspopup="menu" style={{ color: '#47637d', fontSize: 14, paddingInline: 10 }}>
        更多操作 <DownOutlined style={{ fontSize: 11 }} />
      </Button>
    </Dropdown>
  );
}
