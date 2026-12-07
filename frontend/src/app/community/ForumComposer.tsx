"use client";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { Button, message } from "antd";
import { PictureOutlined } from "@ant-design/icons";
import { teamApi } from "@/lib/besti";
import styles from "./forum.module.css";

const imageRef = /\[\[forum-image:([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\]\]/g;
const maxImageBytes = 5 * 1024 * 1024;
type DraftImage = { id: string; marker: string; file?: File };
export type ForumDraft = { text: string; images: DraftImage[] };

function nextMarker(used: Set<string>) {
  let n = 1;
  while (used.has("【图片" + n + "】")) n++;
  const marker = "【图片" + n + "】";
  used.add(marker);
  return marker;
}

export function forumDraft(content = ""): ForumDraft {
  const images = new Map<string, DraftImage>();
  const used = new Set(content.match(/【图片\d+】/g) || []);
  const text = content.replace(imageRef, (_, id: string) => {
    if (!images.has(id)) images.set(id, { id, marker: nextMarker(used) });
    return images.get(id)!.marker;
  });
  return { text, images: [...images.values()] };
}

function serialize(draft: ForumDraft) {
  const byMarker = new Map(draft.images.map(image => [image.marker, image.id]));
  return draft.text.replace(/【图片\d+】/g, marker => {
    const id = byMarker.get(marker);
    return id ? "[[forum-image:" + id + "]]" : marker;
  });
}

export async function saveForumContent(path: string, method: "POST" | "PUT", draft: ForumDraft,
    maxLength: number, fields: Record<string, string> = {}) {
  const content = serialize(draft);
  if (!content.trim() || content.length > maxLength)
    throw new Error("请填写内容，正文和插图合计不能超过 " + maxLength + " 字符");
  const payload = { ...fields, content };
  const files = draft.images.filter(image => image.file && draft.text.includes(image.marker));
  if (!files.length) return teamApi(path, method, payload);
  const data = new FormData();
  data.append("payload", new Blob([JSON.stringify(payload)], { type: "application/json" }));
  for (const image of files) data.append("images", image.file!, image.id);
  return teamApi(path + "/with-images", method, data);
}

function InlinePicture({ id, file, number }: { id: string; file?: File; number: number }) {
  const [preview, setPreview] = useState("");
  useEffect(() => {
    if (!file) return;
    const url = URL.createObjectURL(file);
    setPreview(url);
    return () => URL.revokeObjectURL(url);
  }, [file]);
  const src = file ? preview : "/api/team-space/forum-images/" + id;
  if (!src) return null;
  return <a href={src} target="_blank" rel="noreferrer" className={styles.picture} title="查看大图">
    {/* Use the viewer's session directly. A shared image optimizer cannot authorize this request. */}
    {/* eslint-disable-next-line @next/next/no-img-element */}
    <img src={src} alt={"插图 " + number} loading="lazy" />
  </a>;
}

export function ForumBody({ content, images = [] }: { content: string; images?: DraftImage[] }) {
  const parts: ReactNode[] = [];
  let offset = 0, number = 0;
  for (const match of content.matchAll(imageRef)) {
    parts.push(content.slice(offset, match.index));
    const id = match[1];
    parts.push(<InlinePicture key={id + ":" + number} number={++number} id={id}
      file={images.find(image => image.id === id)?.file} />);
    offset = match.index + match[0].length;
  }
  parts.push(content.slice(offset));
  return <div className={styles.body}>{parts}</div>;
}

type ComposerProps = {
  id?: string;
  value?: ForumDraft;
  onChange?: (value: ForumDraft) => void;
  label: string;
  rows: number;
  maxLength: number;
  placeholder?: string;
};

export function ForumComposer({ id, value = forumDraft(), onChange, label, rows, maxLength, placeholder }: ComposerProps) {
  const area = useRef<HTMLTextAreaElement>(null);
  const picker = useRef<HTMLInputElement>(null);
  const active = value.images.filter(image => value.text.includes(image.marker));
  const insert = (files: File[]) => {
    if (!files.length) return;
    const start = area.current?.selectionStart ?? value.text.length;
    const end = area.current?.selectionEnd ?? start;
    const before = value.text.slice(0, start), after = value.text.slice(end);
    const kept = active.filter(image => (before + after).includes(image.marker));
    if (kept.length + files.length > 8) return void message.error("每篇帖子或回复最多插入 8 张图片");
    if (files.some(f => !["image/png", "image/jpeg"].includes(f.type)))
      return void message.error("请选择 PNG 或 JPEG 图片");
    if (files.some(f => f.size > maxImageBytes))
      return void message.error("每张图片不能超过 5 MB");
    if ([...files, ...kept.flatMap(i => i.file ? [i.file] : [])].reduce((sum, f) => sum + f.size, 0) > 4 * maxImageBytes)
      return void message.error("一次提交的图片总大小不能超过 20 MB");
    const used = new Set(value.text.match(/【图片\d+】/g) || []);
    const added = files.map(file => ({ id: crypto.randomUUID(), marker: nextMarker(used), file }));
    const marks = added.map(image => image.marker).join("\n");
    const next = { text: before + marks + after, images: [...kept, ...added] };
    if (serialize(next).length > maxLength) return void message.error("插图后内容超过长度限制");
    onChange?.(next);
    requestAnimationFrame(() => {
      area.current?.focus();
      area.current?.setSelectionRange(start + marks.length, start + marks.length);
    });
  };
  return <div className={styles.composer}>
    <textarea id={id} aria-label={label} className={styles.input} rows={rows}
      value={value.text} placeholder={placeholder} maxLength={maxLength} ref={area}
      onChange={e => onChange?.({ ...value, text: e.target.value })}
      onPaste={e => {
        const files = [...e.clipboardData.items].filter(item => item.kind === "file")
          .map(item => item.getAsFile()).filter((file): file is File => file !== null);
        if (files.length) { e.preventDefault(); insert(files); }
      }} />
    <div className={styles.tools}>
      <Button size="small" htmlType="button" icon={<PictureOutlined />} onClick={() => picker.current?.click()}>插入图片</Button>
      <span>可直接粘贴截图 · PNG / JPEG，每张最多 5 MB</span>
    </div>
    <input ref={picker} type="file" hidden multiple accept="image/png,image/jpeg" onChange={e => {
      insert(Array.from(e.currentTarget.files || []));
      e.currentTarget.value = "";
    }} />
    {active.length > 0 && <div className={styles.preview}>
      <div className={styles.caption}>发布预览</div>
      <ForumBody content={serialize(value)} images={active} />
    </div>}
  </div>;
}
