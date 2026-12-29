"use client";

import React, { useEffect, useRef, useState, useCallback } from 'react';
import { Table, Card, Button, Tag, Space, Input, message, Popconfirm, Tooltip } from 'antd';
import { PlusOutlined, SearchOutlined, EditOutlined, TeamOutlined, DeleteOutlined, ReloadOutlined, SettingOutlined } from '@ant-design/icons';
import { useNavigate } from '@/app/admin/_legacy/router';
import axios from 'axios';
import { eventInstant, type EventItem } from '@/lib/competitions';
import { eventPhase, eventSignupCount } from '@/utils/eventSignup';
import ExternalBoardManagerModal from './ExternalBoardManagerModal';
import { contestTypeText } from '@/utils/contestDisplay';

type ManagedEvent = EventItem & { type: string };

const EventManager: React.FC = () => {
    const navigate = useNavigate();
    const [list, setList] = useState<ManagedEvent[]>([]);
    const [loading, setLoading] = useState(false);
    const [keyword, setKeyword] = useState('');
    const [configModalVisible, setConfigModalVisible] = useState(false);
    const [currentEvent, setCurrentEvent] = useState<ManagedEvent | null>(null);
    const requestId = useRef(0);

    const fetchData = useCallback(async () => {
        const id = ++requestId.current;
        setLoading(true);
        try {
            const res = await axios.get<{ code: number; data: ManagedEvent[]; msg?: string }>('/api/event/list');
            if (id !== requestId.current) return;
            if (res.data.code !== 200) {
                message.error(res.data.msg || '获取赛事失败');
                return;
            }
            const now = Date.now();
            const sorted = (res.data.data ?? []).map(event => {
                const { order, status } = eventPhase(event, now);
                const time = status === 'registering'
                    ? (event.signupEnd ? eventInstant(event.signupEnd) : Number.MAX_SAFE_INTEGER)
                    : status === 'pending' ? eventInstant(event.signupStart)
                    : status === 'waiting' ? eventInstant(event.eventStart)
                    : status === 'ongoing' ? eventInstant(event.eventEnd) : -eventInstant(event.eventEnd);
                return { event, order, time };
            }).sort((a, b) => a.order - b.order || a.time - b.time);
            setList(sorted.map(row => row.event));
        } catch {
            if (id === requestId.current) message.error('获取赛事失败，请重试');
        } finally {
            if (id === requestId.current) setLoading(false);
        }
    }, []);

    const invalidateList = useCallback(() => { requestId.current++; }, []);
    useEffect(() => {
        const timer = window.setTimeout(fetchData, 0);
        return () => {
            window.clearTimeout(timer);
            invalidateList();
        };
    }, [fetchData, invalidateList]);

    const handleDelete = async (eventId: number) => {
        try {
            const res = await axios.post('/api/event/delete', { eventId });
            if (res.data.code === 200) {
                message.success('删除成功');
                fetchData();
            } else {
                message.error(res.data.msg);
            }
        } catch {
            message.error('操作失败');
        }
    };

    const handleOpenConfig = (record: ManagedEvent) => {
        setCurrentEvent(record);
        setConfigModalVisible(true);
    };

    const filteredList = list.filter(item => item.name.toLowerCase().includes(keyword.toLowerCase()));

    const columns = [
        { title: 'ID', dataIndex: 'eventId', width: 60 },
        { title: '赛事名称', dataIndex: 'name', width: 200, ellipsis: true },
        { 
            title: '赛制', 
            dataIndex: 'type', 
            width: 190,
            render: (val: string, record: ManagedEvent) => {
                if (val === 'XCPC') return <Tag color="geekblue">{contestTypeText(val)}</Tag>;
                if (val === 'GPLT') return <Tag color="purple">{contestTypeText(val)}</Tag>;
                if (val === 'LANQIAO') return <Tag color="cyan">{contestTypeText(val)}</Tag>;
                return record.isTeam === 1 ? <Tag color="blue">团队赛</Tag> : <Tag color="orange">个人赛</Tag>;
            }
        },
        { 
            title: '状态', 
            width: 120,
            render: (_: unknown, record: ManagedEvent) => {
                const status = eventPhase(record);
                return <Tag color={status.color}>{status.text}</Tag>;
            }
        },
        { 
            title: '报名', 
            width: 120,
            render: (_: unknown, record: ManagedEvent) => (
                <span>{eventSignupCount(record.signupCount, record.maxSignup, record.isTeam)}</span>
            )
        },
        {
            title: '操作',
            key: 'action',
            fixed: 'right' as const,
            width: 320,
            render: (_: unknown, record: ManagedEvent) => (
                <Space>
                    <Tooltip title="基本信息编辑">
                        <Button 
                            type="primary" 
                            size="small" 
                            icon={<EditOutlined />} 
                            onClick={() => navigate(`/admin/contest/edit/${record.eventId}`)}
                        />
                    </Tooltip>
                    
                    <Tooltip title="管理本场比赛的多个外榜">
                        <Button 
                            size="small" 
                            style={{ borderColor: '#fa8c16', color: '#fa8c16' }}
                            icon={<SettingOutlined />}
                            onClick={() => handleOpenConfig(record)}
                        >
                            外榜管理
                        </Button>
                    </Tooltip>

                    <Tooltip title="报名名单管理">
                        <Button 
                            size="small" 
                            style={{ borderColor: '#52c41a', color: '#52c41a' }}
                            icon={<TeamOutlined />} 
                            onClick={() => navigate(`/admin/contest/signups/${record.eventId}`)}
                        >
                            名单
                        </Button>
                    </Tooltip>

                    <Popconfirm title={`确定删除「${record.name}」？`} onConfirm={() => handleDelete(record.eventId)}>
                        <Button danger size="small" icon={<DeleteOutlined />} />
                    </Popconfirm>
                </Space>
            )
        }
    ];

    return (
        <Card title="比赛发布与管理" extra={
            <Space>
                <Button icon={<ReloadOutlined />} onClick={fetchData}>刷新</Button>
                <Button type="primary" icon={<PlusOutlined />} onClick={() => navigate('/admin/contest/publish')}>发布新赛事</Button>
            </Space>
        }>
            <div style={{ marginBottom: 16 }}>
                <Input 
                    placeholder="搜索赛事名称" 
                    prefix={<SearchOutlined />} 
                    style={{ maxWidth: 300, width: '100%' }}
                    value={keyword}
                    onChange={e => setKeyword(e.target.value)}
                />
            </div>
            <Table 
                rowKey="eventId"
                columns={columns} 
                dataSource={filteredList} 
                loading={loading}
                scroll={{ x: 1200 }}
            />

            {currentEvent && (
                <ExternalBoardManagerModal
                    eventId={currentEvent.eventId}
                    eventName={currentEvent.name}
                    eventType={currentEvent.type}
                    open={configModalVisible}   
                    onCancel={() => {           
                        setConfigModalVisible(false);
                        setCurrentEvent(null);
                        fetchData();
                    }}
                />
            )}
        </Card>
    );
};

export default EventManager;
