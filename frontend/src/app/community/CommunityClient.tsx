"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import {
  Alert,
  Button,
  Card,
  Avatar,
  Empty,
  Form,
  Input,
  List,
  Modal,
  Pagination,
  Popconfirm,
  Select,
  Space,
  Spin,
  Tag,
  message,
} from "antd";
import Link from "next/link";
import { LeftOutlined, MessageOutlined } from "@ant-design/icons";
import MoreActions from "../components/MoreActions";
import styles from "./forum.module.css";
import SiteHeader from "../components/SiteHeader";
import { TeamIdentity, teamApi, teamError } from "@/lib/besti";
import { ForumBody, ForumComposer, forumDraft, saveForumContent, type ForumDraft } from "./ForumComposer";

const categories: Record<string, string> = {
  discussion: "日常讨论",
  training: "训练答疑",
  experience: "参赛经验",
  announcement: "校队公告",
};
type Topic = {
  id: number;
  author_id: number;
  author_name: string;
  title: string;
  content: string;
  category: string;
  pinned: boolean;
  locked: boolean;
  updated_at: string;
  created_at: string;
  reply_count: number;
};
type Reply = {
  id: number;
  author_id: number;
  author_name: string;
  content: string;
  created_at: string;
};
const date = (v: string) =>
  new Date(v).toLocaleString("zh-CN", { hour12: false });
export default function CommunityClient() {
  const [me, setMe] = useState<TeamIdentity>();
  const [accessError, setAccessError] = useState("");
  const [loading, setLoading] = useState(true);
  const [topics, setTopics] = useState<Topic[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [category, setCategory] = useState("");
  const [keyword, setKeyword] = useState("");
  const [active, setActive] = useState<Topic>();
  const [replies, setReplies] = useState<Reply[]>([]);
  const [replyPage, setReplyPage] = useState(1);
  const [replyTotal, setReplyTotal] = useState(0);
  const [replyText, setReplyText] = useState<ForumDraft>(() => forumDraft());
  const [editor, setEditor] = useState(false);
  const [editing, setEditing] = useState<Topic>();
  const [form] = Form.useForm();
  const [busy, setBusy] = useState(false);
  const [replyEdit, setReplyEdit] = useState<Reply>();
  const [replyEditText, setReplyEditText] = useState<ForumDraft>(() => forumDraft());
  useEffect(() => {
    teamApi<TeamIdentity>("/me")
      .then((identity) => {
        if (identity.communityAccess) setMe(identity);
        else setAccessError("校队交流区只向任期内的校队成员和交流区管理员开放。");
      })
      .catch((e) => setAccessError(teamError(e)))
      .finally(() => setLoading(false));
  }, []);
  const topicRequest = useRef(0);
  const load = useCallback(async () => {
    if (!me) return;
    const key = ++topicRequest.current;
    setLoading(true);
    try {
      const r = await teamApi<{ items: Topic[]; total: number }>(
        `/topics?page=${page}&category=${encodeURIComponent(category)}&keyword=${encodeURIComponent(keyword)}`,
      );
      if (key !== topicRequest.current) return;
      setTopics(r.items);
      setTotal(r.total);
    } catch (e) {
      if (key === topicRequest.current) message.error(teamError(e));
    } finally {
      if (key === topicRequest.current) setLoading(false);
    }
  }, [me, page, category, keyword]);
  useEffect(() => {
    // Cancel a superseded topic request before dispatch when filters change together.
    let active = true;
    queueMicrotask(() => { if (active) void load(); });
    return () => { active = false; };
  }, [load]);
  const selected = useRef<number | null>(null);
  const request = useRef(0);
  const previousScroll = useRef<number | null>(null);
  const loadReplies = useCallback(async (id: number, p: number) => {
    const generation = ++request.current;
    const r = await teamApi<{ items: Reply[]; total: number }>(
      `/topics/${id}/replies?page=${p}`,
    );
    if (generation !== request.current || selected.current !== id) return;
    setReplyPage(p);
    setReplies(r.items);
    setReplyTotal(r.total);
  }, []);
  const openTopic = useCallback(async (id: number) => {
    try {
      const topic = await teamApi<Topic>("/topics/" + id);
      if (selected.current !== id) return;
      setActive(topic);
      await loadReplies(id, 1);
    } catch (e) {
      if (selected.current === id) message.error(teamError(e));
    }
  }, [loadReplies]);
  useEffect(() => {
    if (!me) return;
    function followTopic() {
      const match = /^#topic-(\d+)$/.exec(location.hash);
      const id = match ? Number(match[1]) : null;
      if (selected.current === id) return;
      selected.current = id;
      setActive(undefined);
      setReplies([]);
      setReplyTotal(0);
      setReplyText(forumDraft());
      setReplyEdit(undefined);
      if (id) {
        previousScroll.current = window.scrollY;
        void openTopic(id);
      } else {
        const y = previousScroll.current ?? 0;
        previousScroll.current = null;
        requestAnimationFrame(() => window.scrollTo({ top: y, behavior: "instant" }));
      }
    }
    followTopic();
    window.addEventListener("hashchange", followTopic);
    return () => window.removeEventListener("hashchange", followTopic);
  }, [me, openTopic]);
  const activeId = active?.id;
  useEffect(() => {
    if (activeId) window.scrollTo({ top: 0, behavior: "instant" });
  }, [activeId]);

  const edit = (t?: Topic) => {
    form.resetFields();
    setEditing(t);
    form.setFieldsValue(
      t
        ? { category: t.category, title: t.title, content: forumDraft(t.content) }
        : { category: "discussion", content: forumDraft() },
    );
    setEditor(true);
  };
  const save = async (v: {
    category: string;
    title: string;
    content: ForumDraft;
  }) => {
    setBusy(true);
    try {
      await saveForumContent(
        editing ? `/topics/${editing.id}` : "/topics",
        editing ? "PUT" : "POST",
        v.content, 20000, { category: v.category, title: v.title },
      );
      setEditor(false);
      await load();
      if (editing && active?.id === editing.id) await openTopic(editing.id);
      message.success("帖子已保存");
    } catch (e) {
      message.error(teamError(e));
    } finally {
      setBusy(false);
    }
  };
  const sendReply = async () => {
    if (!active) return;
    setBusy(true);
    try {
      await saveForumContent(`/topics/${active.id}/replies`, "POST", replyText, 10000);
      setReplyText(forumDraft());
      const last = Math.ceil((replyTotal + 1) / 50);
      setReplyPage(last);
      await loadReplies(active.id, last);
      await load();
    } catch (e) {
      message.error(teamError(e));
    } finally {
      setBusy(false);
    }
  };
  const moderate = async (flags: { pinned: boolean; locked: boolean }) => {
    if (!active) return;
    try {
      await teamApi(`/topics/${active.id}/moderate`, "POST", flags);
      setActive({ ...active, ...flags });
      await load();
    } catch (e) {
      message.error(teamError(e));
    }
  };
  return (
    <>
      <SiteHeader />
      <main className={styles.page}>
        <div hidden={!!active}>
          <header className={styles.heading}>
            <h1>校队交流区</h1>
            {me && <MoreActions items={[
              {href: "/team-planner", label: "组队与报名"},
              {href: "/team-space", label: "我的参赛档案"},
            ]} />}
          </header>
          {accessError ? (
            <Alert
              type="info"
              showIcon
              title={accessError}
              description={
                <Space>
                  <Link href="/login">登录账号</Link>
                  <Link href="/team-space">我的参赛档案</Link>
                  <Link href="/contest/signup">查看公开赛事</Link>
                </Space>
              }
            />
          ) : !me ? (
            <Spin />
          ) : (
            <Card>
              {me.teamMember && (
                <a href="/api/team-space/reimbursement.pdf" target="_blank" rel="noreferrer"
                  className={styles.internalFile}>
                  外出参赛及费用报销实施细则（征求意见稿）<span>PDF ↗</span>
                </a>
              )}
              <div className={styles.filters}>
                <Select
                  aria-label="讨论板块"
                  style={{ width: "100%" }}
                  value={category}
                  onChange={(v) => {
                    setCategory(v);
                    setPage(1);
                  }}
                  options={[
                    { value: "", label: "全部板块" },
                    ...Object.entries(categories).map(([value, label]) => ({
                      value,
                      label,
                    })),
                  ]}
                />
                <Input.Search
                  aria-label="搜索讨论"
                  placeholder="搜索帖子标题"
                  allowClear
                  onSearch={(v) => {
                    setKeyword(v);
                    setPage(1);
                  }}
                  style={{ width: "100%" }}
                />
                <Button type="primary" onClick={() => edit()}>
                  发起讨论
                </Button>
              </div>
              <List
                loading={loading}
                dataSource={topics}
                locale={{
                  emptyText: (
                    <Empty description="还没有讨论，来分享你的第一个问题或经验" />
                  ),
                }}
                renderItem={(t) => (
                  <List.Item>
                    <a className={styles.topic} href={"#topic-" + t.id}>
                      <Avatar size={38}>{t.author_name?.slice(0,1)}</Avatar>
                      <div>
                        <div className={styles.meta}>
                          <b>{t.author_name}</b>
                          <time>{date(t.updated_at)}</time>
                          <span>{categories[t.category]}</span>
                        </div>
                        <h2>
                          {t.pinned && <Tag color="red">置顶</Tag>}
                          {t.locked && <Tag>已锁定</Tag>}
                          {t.title}
                        </h2>
                      </div>
                      <span className={styles.count}><MessageOutlined /> {t.reply_count}</span>
                    </a>
                  </List.Item>
                )}
              />
              <Pagination
                style={{ marginTop: 20 }}
                hideOnSinglePage
                current={page}
                pageSize={30}
                total={total}
                showSizeChanger={false}
                onChange={setPage}
              />
            </Card>
          )}
        </div>
        {active && me && (
          <article className={styles.thread}>
            <a className={styles.back} href="#list"><LeftOutlined /> 返回交流区</a>
            <div className={styles.post}>
              <header className={styles.author}>
                <Avatar size={44}>{active.author_name?.slice(0,1)}</Avatar>
                <div>
                  <strong>{active.author_name}</strong>
                  <div className={styles.meta}>
                    <time>{date(active.created_at)}</time>
                    <span>{categories[active.category]}</span>
                    {active.pinned && <Tag color="red">置顶</Tag>}
                    {active.locked && <Tag>已锁定</Tag>}
                  </div>
                </div>
              </header>
              <h1>{active.title}</h1>
              <ForumBody content={active.content} />
              <div className={styles.actions}>
                {active.author_id === me.userId && (
                  <Button
                    onClick={() => edit(active)}
                    disabled={active.locked && !me.moderator}
                  >
                    编辑帖子
                  </Button>
                )}
                {(active.author_id === me.userId || me.moderator) && (
                  <Popconfirm
                    title="删除帖子及其回复？"
                    onConfirm={async () => {
                      try {
                        await teamApi(`/topics/${active.id}`, "DELETE");
                        location.replace("#list");
                        await load();
                      } catch (e) {
                        message.error(teamError(e));
                      }
                    }}
                  >
                    <Button danger>删除帖子</Button>
                  </Popconfirm>
                )}
                {me.moderator && (
                  <>
                    <Button
                      onClick={() =>
                        moderate({
                          pinned: !active.pinned,
                          locked: active.locked,
                        })
                      }
                    >
                      {active.pinned ? "取消置顶" : "置顶"}
                    </Button>
                    <Button
                      onClick={() =>
                        moderate({
                          pinned: active.pinned,
                          locked: !active.locked,
                        })
                      }
                    >
                      {active.locked ? "解除锁定" : "锁定讨论"}
                    </Button>
                  </>
                )}
              </div>
            </div>
            <section className={styles.comments}>
              <h2>评论 <small>{replyTotal}</small></h2>
              {active.locked ? (
                <Alert
                  style={{ marginBottom: 16 }}
                  title="此讨论已锁定，暂时不能回复。"
                />
              ) : (
                <div style={{ marginBottom: 16 }}>
                  <ForumComposer
                    label="回复内容"
                    rows={3}
                    value={replyText}
                    onChange={setReplyText}
                    maxLength={10000}
                    placeholder="写下你的回复…"
                  />
                  <Button
                    type="primary"
                    style={{ marginTop: 12 }}
                    loading={busy}
                    disabled={!replyText.text.trim()}
                    onClick={sendReply}
                  >
                    发表回复
                  </Button>
                </div>
              )}
              <List
                dataSource={replies}
                locale={{ emptyText: "暂无回复" }}
                renderItem={(r) => (
                  <List.Item className={styles.reply}>
                    <Avatar size={34}>{r.author_name?.slice(0,1)}</Avatar>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <Space wrap>
                        <strong>{r.author_name}</strong>
                        {r.author_id === active.author_id && <Tag color="blue">楼主</Tag>}
                        <span style={{ color: "#6b7280" }}>
                          {date(r.created_at)}
                        </span>
                        {r.author_id === me.userId && (
                          <Button
                            size="small"
                            type="link"
                            disabled={active.locked && !me.moderator}
                            onClick={() => {
                              setReplyEdit(r);
                              setReplyEditText(forumDraft(r.content));
                            }}
                          >
                            编辑
                          </Button>
                        )}
                        {(r.author_id === me.userId || me.moderator) && (
                          <Popconfirm
                            title="删除回复？"
                            onConfirm={async () => {
                              try {
                                await teamApi(`/replies/${r.id}`, "DELETE");
                                await loadReplies(active.id, replies.length === 1 ? Math.max(1, replyPage-1) : replyPage);
                                await load();
                              } catch (e) {
                                message.error(teamError(e));
                              }
                            }}
                          >
                            <Button size="small" type="link" danger>
                              删除
                            </Button>
                          </Popconfirm>
                        )}
                      </Space>
                      <ForumBody content={r.content} />
                    </div>
                  </List.Item>
                )}
              />
              <Pagination
                hideOnSinglePage
                current={replyPage}
                pageSize={50}
                total={replyTotal}
                showSizeChanger={false}
                onChange={async (p) => {
                  try {
                    await loadReplies(active.id, p);
                  } catch (e) {
                    message.error(teamError(e));
                  }
                }}
              />
            </section>
          </article>
        )}
        <Modal
          title={editing ? "编辑帖子" : "发起讨论"}
          open={editor}
          onCancel={() => setEditor(false)}
          footer={null}
          width={700}
          destroyOnHidden
        >
          <Form form={form} layout="vertical" onFinish={save}>
            <Form.Item
              name="category"
              label="板块"
              rules={[{ required: true }]}
            >
              <Select
                options={Object.entries(categories)
                  .filter(([v]) => v !== "announcement" || me?.moderator)
                  .map(([value, label]) => ({ value, label }))}
              />
            </Form.Item>
            <Form.Item
              name="title"
              label="标题"
              rules={[{ required: true, whitespace: true, max: 200 }]}
            >
              <Input maxLength={200} />
            </Form.Item>
            <Form.Item
              name="content"
              label="正文"
              rules={[{ validator: (_, draft?: ForumDraft) => draft?.text.trim()
                ? Promise.resolve() : Promise.reject(new Error("请填写正文或插入图片")) }]}
            >
              <ForumComposer label="正文" rows={10} maxLength={20000} placeholder="写下你想讨论的内容…" />
            </Form.Item>
            <Button type="primary" htmlType="submit" loading={busy}>
              发布
            </Button>
          </Form>
        </Modal>
        <Modal
          title="编辑回复"
          open={!!replyEdit}
          onCancel={() => setReplyEdit(undefined)}
          confirmLoading={busy}
          onOk={async () => {
            if (!replyEdit || !active) return;
            setBusy(true);
            try {
              await saveForumContent(`/replies/${replyEdit.id}`, "PUT", replyEditText, 10000);
              setReplyEdit(undefined);
              await loadReplies(active.id, replyPage);
            } catch (e) {
              message.error(teamError(e));
            } finally {
              setBusy(false);
            }
          }}
        >
          <ForumComposer label="编辑回复内容"
            rows={7}
            maxLength={10000}
            value={replyEditText}
            onChange={setReplyEditText}
          />
        </Modal>
      </main>
    </>
  );
}
