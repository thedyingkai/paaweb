"use client";

import {
  Alert,
  Card,
  Empty,
  Input,
  List,
  Skeleton,
  Tag,
  Typography,
  Pagination,
} from "antd";
import { EyeOutlined, SearchOutlined, UserOutlined } from "@ant-design/icons";
import axios from "axios";
import dayjs from "dayjs";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import SiteHeader from "../components/SiteHeader";
import { noticeCategory } from "@/lib/notice-category";
import Link from "next/link";

const { Title, Text } = Typography;

interface NoticeItem {
  infoId: number | string;
  title: string;
  type: string;
  content?: string;
  createTime?: string;
  publisherName?: string;
  viewCount?: number;
}

const stripMarkdown = (value?: string) =>
  (value || "")
    .replace(/[#*_`>\-[\]()]/g, "")
    .replace(/\s+/g, " ")
    .trim();

const pageSize = 10;

const NoticeListClient = () => {
  const router = useRouter();
  const [page, setPage] = useState(1);
  const [total, setTotal] = useState(0);
  const [failed, setFailed] = useState(false);
  const [keyword, setKeyword] = useState("");
  const [debouncedKeyword, setDebouncedKeyword] = useState("");
  const [list, setList] = useState<NoticeItem[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setPage(1);
      setDebouncedKeyword(keyword.trim());
    }, 300);
    return () => window.clearTimeout(timer);
  }, [keyword]);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setFailed(false);
    axios
      .get<{ code: number; data?: { records: NoticeItem[]; total: number } }>(
        "/api/notice/list",
        {
          params: {
            type: "all",
            current: page,
            size: pageSize,
            keyword: debouncedKeyword || undefined,
          },
          signal: controller.signal,
        },
      )
      .then(({ data }) => {
        if (controller.signal.aborted) return;
        if (data.code !== 200 || !data.data) throw new Error();
        setList(data.data.records);
        setTotal(Number(data.data.total));
      })
      .catch(() => {
        if (!controller.signal.aborted) setFailed(true);
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [page, debouncedKeyword]);

  return (
    <>
      <SiteHeader />
      <main className="content-page-shell">
        <Card
          className="bits-card notice-list-card"
          variant="borderless"
          style={{ width: "min(980px, 100%)", margin: "0 auto" }}
        >
          <div
            className="notice-toolbar"
            style={{
              display: "flex",
              alignItems: "center",
              justifyContent: "space-between",
              flexWrap: "wrap",
              gap: 12,
              marginBottom: 20,
            }}
          >
            <Title level={1} style={{ fontSize: 26, margin: 0 }}>
              校队公告
            </Title>
            <Input
              className="bits-input notice-search"
              prefix={<SearchOutlined />}
              allowClear
              aria-label="搜索公告标题"
              placeholder="搜索公告标题"
              value={keyword}
              onChange={(event) => setKeyword(event.target.value)}
              style={{ width: 260, maxWidth: "100%" }}
            />
          </div>
          <Skeleton loading={loading} active paragraph={{ rows: 8 }}>
            {failed ? (
              <Alert type="warning" title="公告加载失败，请稍后重试" />
            ) : list.length === 0 ? (
              <Empty
                description={debouncedKeyword ? "没有匹配的公告" : "暂无公告"}
              />
            ) : (
              <List
                className="notice-list"
                dataSource={list}
                renderItem={(item) => {
                  const active = noticeCategory(item.type);
                  const href = "/" + active.type + "/" + item.infoId;
                  return (
                    <List.Item
                      key={item.infoId}
                      className="notice-row"
                      onClick={() => router.push(href)}
                    >
                      <div className="notice-row-body">
                        <div className="notice-row-title">
                          <Tag color={active.color}>{active.label}</Tag>
                          <Link
                            href={href}
                            onClick={(e) => e.stopPropagation()}
                            style={{ color: "inherit", textDecoration: "none" }}
                          >
                            <strong>{item.title}</strong>
                          </Link>
                        </div>
                        <p>
                          {stripMarkdown(item.content).slice(0, 128) ||
                            "暂无摘要"}
                        </p>
                        <div className="notice-meta">
                          <Text>
                            <UserOutlined /> {item.publisherName || "校队"}
                          </Text>
                          <Text>
                            {dayjs(item.createTime).isValid()
                              ? dayjs(item.createTime).format("YYYY-MM-DD")
                              : "时间未知"}
                          </Text>
                          <Text>
                            <EyeOutlined /> {item.viewCount || 0}
                          </Text>
                        </div>
                      </div>
                    </List.Item>
                  );
                }}
              />
            )}
          </Skeleton>
          {!failed && total > pageSize && (
            <Pagination
              align="center"
              current={page}
              total={total}
              pageSize={pageSize}
              showSizeChanger={false}
              onChange={setPage}
              style={{ marginTop: 20 }}
            />
          )}
        </Card>
      </main>
    </>
  );
};

export default NoticeListClient;
