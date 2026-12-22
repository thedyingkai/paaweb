"use client";

import { useState } from "react";
import { Image } from "antd";
import { PictureOutlined, TrophyOutlined } from "@ant-design/icons";
import styles from "./HonorPhotos.module.css";

export type HonorPhotoData = {
  title?: string;
  imageUrl?: string;
  medalUrl?: string;
};

export default function HonorPhotos({ item, mode, medalFirst = false }: {
  item: HonorPhotoData;
  mode: "cover" | "links" | "detail";
  medalFirst?: boolean;
}) {
  const [current, setCurrent] = useState<number | null>(null);
  const photos = [
    ...(item.imageUrl ? [{ src: item.imageUrl, label: "现场" }] : []),
    ...(item.medalUrl && item.medalUrl !== item.imageUrl ? [{ src: item.medalUrl, label: "奖牌" }] : []),
  ].map(p => ({ ...p, alt: [item.title, p.label].filter(Boolean).join(" · ") }));
  if (!photos.length) return null;
  if (medalFirst && photos.length === 2) photos.reverse();
  const first = photos[0];
  return (
    <div className={styles[mode]}>
      {mode === "cover" && (
        <button type="button" className={styles.main} onClick={() => setCurrent(0)} aria-label={`查看大图，${first.alt}`}>
          <img className={styles.backdrop} src={first.src} alt="" aria-hidden="true" />
          <img className={styles.photo} src={first.src} alt={first.alt} />
        </button>
      )}
      {photos.map((photo, index) => {
        if (mode === "cover" && (!index || medalFirst)) return null;
        return (
          <button key={photo.src} type="button" className={styles.open} aria-label={`查看${photo.label}，${item.title || "比赛"}`} onClick={() => setCurrent(index)}>
            {mode === "detail"
              ? <img loading="lazy" src={photo.src} alt={photo.alt} />
              : <>{photo.label === "奖牌" ? <TrophyOutlined /> : <PictureOutlined />}{mode === "cover" ? "看奖牌" : photo.label}</>}
          </button>
        );
      })}
      <Image.PreviewGroup
        items={photos.map(({ src, alt }) => ({ src, alt }))}
        preview={{
          open: current !== null,
          current: current ?? 0,
          onChange: index => setCurrent(index),
          onOpenChange: open => { if (!open) setCurrent(null); },
        }}
      />
    </div>
  );
}
