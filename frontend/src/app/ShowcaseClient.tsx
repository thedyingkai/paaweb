"use client";
import { noticeCategory } from '@/lib/notice-category';
import type { EventItem } from '@/lib/competitions';
import { eventPhase, eventTimeText } from '@/utils/eventSignup';
import { loadHomeData, trainingStatus, type HomeData, type CarouselItem, type NoticeItem, type TrainingItem } from './home-data';
import { responsivePhoto } from '@/lib/site-photos';
import React, { useEffect, useState, useRef, useCallback, useMemo } from 'react';
import { Card, Row, Col, Button, Empty, Tag } from 'antd';
import {
    TrophyOutlined,
    SettingOutlined,
    ArrowRightOutlined,
    ArrowDownOutlined,
    UserOutlined,
    BookOutlined,
    ClockCircleOutlined,
} from '@ant-design/icons';
import axios from 'axios';
import dayjs from 'dayjs';
import SiteHeader from './components/SiteHeader';
import HomeHonors from './components/HomeHonors';
import { memberRoles, memberRoleKey } from '@/lib/besti-members';
import { buildMemberCards, type MemberAppointment } from '@/lib/member-cards';
import MemberCard from './components/MemberCard';
import Link from 'next/link';

const defaultBgs = ['/paa-background.svg'];

function TeamSlide({ item, active, load, index, onUnavailable }: {
    item: CarouselItem; active: boolean; load: boolean; index: number; onUnavailable: (url: string) => void;
}) {
    const source = item.imageSizes?.[item.imageSizes.length - 1];
    const attrs = responsivePhoto(item.imageUrl, item.imageSizes, '100vw');
    const max = source && source.url === item.imageUrl ? source : undefined;
    const [failed, setFailed] = useState(false);
    const picture = failed ? { src: item.imageUrl } : attrs;
    // The photo itself never grows past its native size. Only the margins
    // on very wide or tall screens need a separate background.
    return (
        // The CMS provides its own responsive srcSet and original-file fallback.
        <div data-slide={index + 1} className={`bg-slider-image team-slide ${active ? 'active' : ''}`} aria-hidden={!active}>
            {load && <>
                {/* eslint-disable-next-line @next/next/no-img-element */}
                <img className="team-slide-fill" {...picture} alt="" aria-hidden="true" decoding="async"
                    fetchPriority={index === 0 ? 'high' : 'auto'} />
                {/* eslint-disable-next-line @next/next/no-img-element */}
                <img
                    className="team-slide-photo"
                    {...picture}
                    fetchPriority={index === 0 ? 'high' : 'auto'}
                    alt={item.title || `校队比赛照片 ${index + 1}`}
                    decoding="async"
                    onError={event => {
                        const image = event.currentTarget;
                        if (!failed && image.currentSrc !== image.src) setFailed(true);
                        else onUnavailable(item.imageUrl);
                    }}
                    style={{
                        objectPosition: `center ${item.focusY ?? 50}%`,
                        maxWidth: max?.width, maxHeight: max?.height,
                    }}
                />
            </>}
        </div>
    );
}

interface ShowcaseProps {
    initialData: HomeData;
    initialNow: number;
    bestHonorIds: string[];
}

const defaultDeptOrder = memberRoles.map(role => role.value);

const sortCadres = (members: MemberAppointment[]) => {
    return [...members].sort((a, b) => {
        const indexA = defaultDeptOrder.indexOf(memberRoleKey(a.department, a.position));
        const indexB = defaultDeptOrder.indexOf(memberRoleKey(b.department, b.position));

        if (indexA !== -1 && indexB !== -1 && indexA !== indexB) return indexA - indexB;
        if (indexA !== -1 && indexB === -1) return -1;
        if (indexA === -1 && indexB !== -1) return 1;
        if (a.department !== b.department) return String(a.department).localeCompare(String(b.department));
        return (a.sortOrder || 0) - (b.sortOrder || 0);
    });
};

const sortDepartments = (departments: string[]) => {
    return [...departments].sort((a, b) => {
        const indexA = defaultDeptOrder.indexOf(a);
        const indexB = defaultDeptOrder.indexOf(b);
        if (indexA !== -1 && indexB !== -1) return indexA - indexB;
        if (indexA !== -1) return -1;
        if (indexB !== -1) return 1;
        return a.localeCompare(b);
    });
};

const ShowcaseHome: React.FC<ShowcaseProps> = ({ initialData, initialNow, bestHonorIds }) => {
    const sectionRefs = useRef<Array<HTMLElement | null>>([]);
    const [heroVisible, setHeroVisible] = useState(true);
    const [visibleSections, setVisibleSections] = useState<Set<number>>(() => new Set([0]));
    const [data, setData] = useState(initialData);
    const [now, setNow] = useState(initialNow);
    const [currentBgIndex, setCurrentBgIndex] = useState(0);
    const carouselRef = useRef<HTMLDivElement>(null);
    const [previousBgIndex, setPreviousBgIndex] = useState(0);
    const welcomeVisible = heroVisible && currentBgIndex === 0;
    const [unavailableSlides, setUnavailableSlides] = useState<Set<string>>(() => new Set());
    const slides = useMemo(() => (data.carousel || []).filter(item => item.imageUrl && !unavailableSlides.has(item.imageUrl)),
        [data.carousel, unavailableSlides]);
    const skipPhoto = useCallback((url: string) => {
        setUnavailableSlides(old => new Set(old).add(url));
        setCurrentBgIndex(0);
    }, []);
    const cadreList = useMemo(() => sortCadres(data.members || []), [data.members]);
    const departments = useMemo(() => sortDepartments([...new Set(cadreList.map(member =>
        memberRoleKey(member.department, member.position)))]), [cadreList]);
    const [department, setSelectedDept] = useState('');
    const selectedDept = departments.includes(department) ? department : departments[0] || '';
    const visibleCadres = useMemo(() => buildMemberCards(cadreList, selectedDept), [cadreList, selectedDept]);
    const backgroundSlideCount = (slides.length || defaultBgs.length) + 1;

    useEffect(() => {
        const timer = window.setInterval(() => setNow(Date.now()), 30000);
        return () => window.clearInterval(timer);
    }, []);

    useEffect(() => {
        if (!Object.values(initialData).includes(null)) return;
        const controller = new AbortController();
        void loadHomeData(async path => {
            const response = await axios.get('/api' + path, { signal: controller.signal, timeout: 15000 });
            return response.data;
        }, Date.now(), initialData).then(result => {
            if (!controller.signal.aborted) setData(result);
        });
        return () => controller.abort();
    }, [initialData]);

    // Load one slide ahead and let the previous frame finish fading out.
    useEffect(() => {
        if (!heroVisible || backgroundSlideCount <= 1) return;
        let cancelled = false;
        const bgTimer = window.setTimeout(async () => {
            const next = (currentBgIndex + 1) % backgroundSlideCount;
            const incoming = carouselRef.current?.querySelector<HTMLImageElement>(`[data-slide="${next}"] .team-slide-photo`);
            if (incoming) {
                // onError switches to the original when a smaller rendition fails.
                try {
                    await incoming.decode();
                } catch {
                    await new Promise(resolve => window.requestAnimationFrame(resolve));
                    if (cancelled) return;
                    try {
                        await incoming.decode();
                    } catch {
                        if (!cancelled) skipPhoto(slides[next - 1].imageUrl);
                        return;
                    }
                }
            }
            if (!cancelled) {
                setPreviousBgIndex(currentBgIndex);
                setCurrentBgIndex(next);
            }
        }, 6000);
        return () => { cancelled = true; window.clearTimeout(bgTimer); };
    }, [heroVisible, backgroundSlideCount, currentBgIndex, slides, skipPhoto]);

    const setSectionRef = useCallback((index: number) => (element: HTMLElement | null) => {
        sectionRefs.current[index] = element;
    }, []);

    // The mobile hero is shorter than the viewport. Keep its carousel running
    // while it is in view, including when restoring the page from history.
    useEffect(() => {
        const hero = sectionRefs.current[0];
        if (!hero) return;
        const observer = new IntersectionObserver(([entry]) => {
            setHeroVisible(entry.isIntersecting);
        }, { rootMargin: '-60px 0px 0px', threshold: 0.01 });
        observer.observe(hero);
        return () => observer.disconnect();
    }, []);

    useEffect(() => {
        const observer = new IntersectionObserver((entries) => {
            const enteredSections = entries
                .filter((entry) => entry.isIntersecting)
                .map((entry) => Number(entry.target.getAttribute('data-showcase-section')))
                .filter(Number.isInteger);

            if (enteredSections.length === 0) return;
            setVisibleSections((currentSections) => {
                const nextSections = new Set(currentSections);
                enteredSections.forEach((index) => nextSections.add(index));
                return nextSections.size === currentSections.size ? currentSections : nextSections;
            });
        }, { threshold: 0.01, rootMargin: '0px 0px -5% 0px' });

        sectionRefs.current.forEach((section) => {
            if (section) observer.observe(section);
        });

        return () => observer.disconnect();
    }, []);

    const scrollToSection = (index: number) => {
        const behavior = window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth';
        if (index === 0) window.scrollTo({ top: 0, behavior });
        else sectionRefs.current[index]?.scrollIntoView({ behavior, block: 'start' });
    };

    const mainTitleColor = '#1f1f1f';
    const mainTitleOutline = 'none';
    const gradientTextStroke = 'none';

    const subtitleColor = '#595959';
    const subtitleOutline = 'none';

    const tagBg = 'rgba(24, 144, 255, 0.08)';
    const tagBorder = '1px solid rgba(24, 144, 255, 0.15)';
    const tagTextColor = '#1890ff';

    const scrollTextShadow = 'none';
    const scrollTextColor = '#526981';
    const gearsShadow = 'none';

    const renderEmpty = (text: string) => (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={text} style={{ padding: '20px 0' }} />
    );

    const renderNoticeCard = (item: NoticeItem) => {
        const category = noticeCategory(item.type);
        return (
            <Link key={item.infoId} href={'/' + category.type + '/' + item.infoId} className="showcase-notice">
                <Tag color={category.color} style={{ margin:0 }}>{category.label}</Tag>
                <strong>{item.title}</strong>
                {item.createTime && dayjs(item.createTime).isValid() && <time>{dayjs(item.createTime).format('YYYY-MM-DD')}</time>}
            </Link>
        );
    };

    const renderTrainingCard = (item: TrainingItem) => {
        const status = trainingStatus(item, now);
        return (
            <Link key={item.trainId} href={`/training/${item.trainId}`} className="showcase-activity">
                <div>
                    <strong>{item.name}</strong>
                    <Tag color={status.color}>{status.text}</Tag>
                </div>
                <div>
                    <span><UserOutlined /> 讲师：{item.teacherName || '待定'}</span>
                    <span><ClockCircleOutlined /> 开课：{eventTimeText(item.trainStart).slice(5)}</span>
                </div>
            </Link>
        );
    };

    const renderLocalEventCard = (item: EventItem) => {
        const status = eventPhase(item, now);
        return (
            <Link key={item.eventId} href={`/contest/signup/${item.eventId}`} className="showcase-activity">
                <div>
                    <strong>{item.name}</strong>
                    <Tag color={status.color}>{status.text}</Tag>
                </div>
                <div>
                    {item.signupMode === 'squad' && <Tag color="blue">仅限现役校队成员</Tag>}
                    <span><ClockCircleOutlined /> 比赛：{eventTimeText(item.eventStart).slice(5)}</span>
                </div>
            </Link>
        );
    };

    return (
        <div className="showcase-root" style={{ position: 'relative', width: '100%', minHeight: '100vh', overflow: 'visible' }}>
            {/* Homepage layout and first-screen transitions */}
            <style>{`

                .showcase-font-title {
                    font-family: 'Space Grotesk', 'Outfit', -apple-system, sans-serif;
                    letter-spacing: -0.5px;
                }
                .showcase-font-body {
                    font-family: 'Outfit', -apple-system, sans-serif;
                }

                .showcase-scroll-container {
                    height: auto;
                    overflow: visible;
                    scroll-behavior: smooth;
                    position: relative;
                    z-index: 10;
                }
                .showcase-cadres-scroll::-webkit-scrollbar {
                    width: 6px;
                }
                .showcase-cadres-scroll::-webkit-scrollbar-thumb {
                    background: rgba(24, 144, 255, 0.3);
                    border-radius: 3px;
                }
                .showcase-cadres-scroll::-webkit-scrollbar-track {
                    background: transparent;
                }

                .showcase-section {
                    position: relative;
                    padding: 30px 20px;
                    scroll-margin-top: 70px;
                }
                .showcase-section:last-child { padding-bottom: 56px; }
                .showcase-hero-section {
                    height: 100vh;
                    min-height: 320px;
                    overflow: hidden;
                    padding: 72px 20px 20px;
                }
                .showcase-section-heading-row,
                .showcase-schedule-heading {
                    display: flex;
                    align-items: center;
                    justify-content: space-between;
                    gap: 10px;
                    color: #142e4c;
                }
                .showcase-section-heading-row {
                    border-bottom: 1px solid #cbddea;
                    padding-block: 0 14px;
                    margin-bottom: 18px;
                }
                .showcase-section-heading-row h2 {
                    margin: 0;
                    font-size: 32px;
                    font-weight: 800;
                    line-height: 1.4;
                }
                .showcase-section-heading-row a, .showcase-schedule-heading a {
                    color: #1466c1;
                    font-size: 15px;
                    white-space: nowrap;
                }
                .showcase-section-heading-row a:hover, .showcase-schedule-heading a:hover { color: #004995; }
                .showcase-schedule-grid {
                    display: grid;
                    grid-template-columns: repeat(2, minmax(0, 1fr));
                    gap: 20px;
                }
                .showcase-schedule-heading h3 {
                    display: flex;
                    align-items: center;
                    gap: 8px;
                    font-size: 18px;
                    margin: 0;
                }
                .showcase-section .ant-card { min-width: 0; border-radius: 14px; }
                .showcase-section .ant-card-body { padding: 16px 22px 8px; }
                .showcase-section .ant-card-body > a {
                    color: #243d57;
                    padding-block: 12px;
                    overflow-wrap: anywhere;
                }
                .showcase-section .ant-card-body > a + a { border-top: 1px solid #e7eef5; }
                .showcase-section .ant-card-body > a:is(:hover, :focus-visible) { color: #1466c1; }
                .showcase-notice {
                    display: grid;
                    grid-template-columns: auto minmax(0, 1fr) auto;
                    gap: 4px 10px;
                    align-items: center;
                }
                .showcase-notice time, .showcase-activity > div + div { color: #526981; font-size: 13px; }
                .showcase-activity { display: block; }
                .showcase-activity > div { display: flex; align-items: flex-start; gap: 6px 12px; }
                .showcase-activity > div + div { margin-top: 6px; flex-wrap: wrap; }
                .showcase-activity .ant-tag { flex-shrink: 0; margin: 0; }
                .showcase-activity strong, .showcase-notice strong {
                    display: -webkit-box;
                    flex: 1;
                    font-size: 15px;
                    overflow: hidden;
                    -webkit-box-orient: vertical;
                    -webkit-line-clamp: 2;
                }
                @media (max-width: 540px) {
                    .showcase-notice { align-items: start; grid-template-columns: auto minmax(0, 1fr); }
                    .showcase-notice time { grid-column: 2; }
                }
                .showcase-hero-action a {
                    display: inline-flex;
                    align-items: center;
                    min-height: 48px;
                    padding-inline: 28px;
                    border: 1px solid #d9d9d9;
                    border-radius: 24px;
                    color: #262626;
                    background: rgba(255, 255, 255, .8);
                }
                .showcase-hero-action a:hover { color: #1466c1; border-color: currentColor; }
                .showcase-scroll-cue { border: 0; background: transparent; }
                @media (max-height: 650px) {
                    .showcase-scroll-cue { display: none !important; }
                }
                @media (min-width: 769px) and (max-height: 530px) {
                    .showcase-hero-content { padding: 0 !important; }
                    .showcase-hero-title { font-size: clamp(24px, 7vh, 38px) !important; }
                    .showcase-hero-subtitle, .showcase-hero-title, .showcase-hero-tag { margin-bottom: 8px !important; }
                }
                @media (prefers-reduced-motion: reduce) {
                    .showcase-root .reveal-item, .showcase-root .bg-slider-image { transition: none !important; }
                    .showcase-root .spin-cw, .showcase-root .spin-ccw { animation: none !important; }
                }

                /* Responsive layout for mobile */
                @media (max-width: 768px) {
                    .aurora-container {
                        position: absolute !important;
                        top: 60px !important;
                        left: 0 !important;
                        height: auto !important;
                        min-height: 0 !important;
                        aspect-ratio: 16 / 9;
                        max-height: none;
                        margin-top: 0;
                        background: transparent !important;
                    }
                    .aurora-container .bg-slider-image {
                        background-size: cover;
                        background-repeat: no-repeat;
                        background-position: center center;
                    }
                    .showcase-section {
                        height: auto;
                        min-height: 0;
                        padding: 20px 16px;
                        scroll-margin-top: 60px;
                    }
                    .showcase-section.showcase-hero-section {
                        width: 100%;
                        aspect-ratio: 16 / 9;
                        margin-top: 60px;
                        padding: 6px 12px;
                        min-height: 178px;
                    }
                    .showcase-hero-content {
                        width: 100% !important;
                        padding: 6px 0 !important;
                    }
                    .showcase-hero-tag {
                        padding: 1px 8px !important;
                        margin-bottom: 7px !important;
                        font-size: 11px !important;
                        line-height: 18px !important;
                    }
                    .showcase-hero-title {
                        margin-bottom: 5px !important;
                        font-size: clamp(24px, 7vw, 34px) !important;
                        line-height: 1.1 !important;
                    }
                    .showcase-hero-subtitle {
                        margin-bottom: 12px !important;
                        font-size: clamp(12px, 3.5vw, 15px) !important;
                        line-height: 1.3 !important;
                        letter-spacing: 1.5px !important;
                    }
                    .showcase-hero-action a {
                        min-height: 34px;
                        padding-inline: 14px !important;
                        font-size: 12px !important;
                    }
                    .showcase-scroll-cue {
                        display: none !important;
                    }
                    .showcase-section-heading-row h2 { font-size: 24px; }
                    .showcase-section-heading-row a, .showcase-schedule-heading a { font-size: 14px; }
                    .showcase-section-heading-row { margin-bottom: 12px; }
                    .showcase-section .ant-card-body { padding: 12px 14px 6px; }
                    .showcase-cadres-scroll {
                        max-height: none !important;
                        overflow-y: visible !important;
                    }
                    .showcase-schedule-grid {
                        grid-template-columns: minmax(0, 1fr);
                        gap: 16px;
                    }
                }

                /* Staggered revealing animation keyframes */
                .reveal-item {
                    opacity: 0;
                    transform: translateY(40px);
                    transition: opacity 0.8s cubic-bezier(0.16, 1, 0.3, 1), transform 0.8s cubic-bezier(0.16, 1, 0.3, 1);
                }
                .section-active .reveal-item {
                    opacity: 1;
                    transform: translateY(0);
                }
                .reveal-delay-1 { transition-delay: 0.1s; }
                .reveal-delay-2 { transition-delay: 0.2s; }
                .reveal-delay-3 { transition-delay: 0.3s; }
                .reveal-delay-4 { transition-delay: 0.4s; }
                .reveal-delay-5 { transition-delay: 0.5s; }

                /* Background image crossfade slider */
                .bg-slider-image {
                    position: absolute;
                    top: 0;
                    left: 0;
                    width: 100%;
                    height: 100%;
                    background-size: cover;
                    background-position: center;
                    transition: opacity 1.8s ease-in-out, transform 8s ease-out;
                    opacity: 0;
                    z-index: 1;
                }
                .bg-slider-image.active {
                    opacity: 1.0;
                    transform: scale(1.05);
                }

                .bg-slider-image.team-slide {
                    transform: none;
                    overflow: hidden;
                    background: #13253b;
                }
                .team-slide img {
                    position: absolute;
                    inset: 0;
                    margin: auto;
                    width: 100%;
                    height: 100%;
                    object-fit: cover;
                }
                .team-slide-fill {
                    transform: scale(1.08);
                    filter: blur(26px) brightness(.55);
                }
                .team-slide-photo {
                    z-index: 1;
                }
                @media (min-width: 769px) {
                    .bg-slider-image.team-slide {
                        top: 70px;
                        height: calc(100% - 70px);
                    }
                    .team-slide .team-slide-photo {
                        width: min(100%, calc((100vh - 70px) * 2.05));
                    }
                }
                @media (min-width: 769px) and (max-width: 992px) {
                    .bg-slider-image.team-slide { top: 60px; height: calc(100% - 60px); }
                }
                @media (min-width: 769px) and (max-aspect-ratio: 5/4) {
                    .team-slide .team-slide-photo {
                        object-fit: contain;
                        object-position: center !important;
                    }
                }

                /* Gear rotating animations */
                @keyframes rotate-cw {
                    0% { transform: rotate(0deg); }
                    100% { transform: rotate(360deg); }
                }
                @keyframes rotate-ccw {
                    0% { transform: rotate(0deg); }
                    100% { transform: rotate(-360deg); }
                }
                .spin-cw {
                    animation: rotate-cw 12s linear infinite;
                }
                .spin-ccw {
                    animation: rotate-ccw 9s linear infinite;
                }

            `}</style>

            {/* 2. Global Ferrofluid background and first-screen image carousel container */}
            <div ref={carouselRef} className="aurora-container" style={{
                position: 'absolute',
                width: '100%',
                height: '100vh',
                top: 0,
                left: 0,
                overflow: 'hidden',
                background: 'transparent',
                zIndex: 1
            }}>

                {/* Background layers only visible on the first screen (fades out as you scroll down) */}
                <div style={{
                    opacity: heroVisible ? 1 : 0,
                    transition: 'opacity 0.8s ease-in-out',
                    width: '100%',
                    height: '100%',
                    position: 'relative',
                    zIndex: 2
                }}>
                    {/* Welcome Slide Background (Slide 0) */}
                    <div
                        className={`bg-slider-image ${currentBgIndex === 0 ? 'active' : ''}`}
                        style={{
                            background: 'transparent',
                            zIndex: 1
                        }}
                    >
                        {/* Grid overlay */}
                        <div style={{
                            position: 'absolute',
                            top: 0,
                            left: 0,
                            width: '100%',
                            height: '100%',
                            backgroundImage: 'linear-gradient(rgba(0,0,0,0.02) 1px, transparent 1px), linear-gradient(90deg, rgba(0,0,0,0.02) 1px, transparent 1px)',
                            backgroundSize: '50px 50px',
                            backgroundPosition: 'center center',
                            opacity: 0.6
                        }} />
                    </div>

                    {/* Image Slides */}
                    {slides.length > 0 ? (
                        slides.map((item, idx) => (
                            <TeamSlide
                                key={`${idx}-${item.imageUrl}`}
                                item={item}
                                index={idx}
                                onUnavailable={skipPhoto}
                                active={idx + 1 === currentBgIndex}
                                load={idx + 1 === currentBgIndex || idx === currentBgIndex || idx + 1 === previousBgIndex}
                            />
                        ))
                    ) : (
                        defaultBgs.map((url, idx) => (
                            <div
                                key={idx}
                                className={`bg-slider-image ${idx === currentBgIndex - 1 ? 'active' : ''}`}
                                style={{ backgroundImage: `url(${url})` }}
                            />
                        ))
                    )}

                </div>
            </div>

            <SiteHeader onBrandClick={() => scrollToSection(0)} />

            {/* 4. Free scrolling sections container */}
            <main className="showcase-scroll-container">
                {/* Section 1: Hero Welcome Screen */}
                <section id="home" ref={setSectionRef(0)} data-showcase-section="0" className={`showcase-section showcase-hero-section ${visibleSections.has(0) ? 'section-active' : ''}`} style={{ zIndex: 10, textAlign: 'center', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                    <div style={{
                            background: 'transparent',
                            padding: '48px 40px',
                            maxWidth: 880,
                            width: 'calc(100% - 48px)',
                            margin: '0 auto',
                            display: 'flex',
                            flexDirection: 'column',
                            alignItems: 'center',
                            zIndex: 5,
                            opacity: welcomeVisible ? 1 : 0,
                            transform: welcomeVisible ? 'translateY(0)' : 'translateY(-20px)',
                            transition: 'opacity 0.8s cubic-bezier(0.16, 1, 0.3, 1), transform 0.8s cubic-bezier(0.16, 1, 0.3, 1)',
                            pointerEvents: welcomeVisible ? 'auto' : 'none'
                        }} className="reveal-item showcase-hero-content" inert={!welcomeVisible}>
                        <Tag
                            className="reveal-item showcase-hero-tag"
                            style={{
                                fontSize: 13,
                                padding: '4px 16px',
                                borderRadius: 20,
                                marginBottom: 20,
                                border: tagBorder,
                                background: tagBg,
                                color: tagTextColor,
                                fontWeight: 600,
                                transition: 'all 0.5s ease'
                            }}
                        >
                            北京电子科技学院 · ACM 校队
                        </Tag>

                        <h1
                            className="reveal-item reveal-delay-1 showcase-font-title showcase-hero-title"
                            style={{
                                fontSize: 'calc(24px + 2.5vw)',
                                fontWeight: 800,
                                color: mainTitleColor,
                                lineHeight: 1.2,
                                margin: '0 0 16px 0',
                                textShadow: mainTitleOutline,
                                transition: 'all 0.5s ease'
                            }}
                        >
                            Welcome to <br/>
                            <span
                                style={{
                                    background: 'linear-gradient(90deg, #1890ff 0%, #13c2c2 100%)',
                                    WebkitBackgroundClip: 'text',
                                    WebkitTextFillColor: 'transparent',
                                    WebkitTextStroke: gradientTextStroke,
                                    transition: 'all 0.5s ease'
                                }}
                            >
                                BESTI ACM
                            </span>
                        </h1>

                        <p
                            className="reveal-item reveal-delay-2 showcase-font-title showcase-hero-subtitle"
                            style={{
                                fontSize: 'calc(14px + 0.6vw)',
                                color: subtitleColor,
                                fontWeight: 600,
                                letterSpacing: 3,
                                marginBottom: 36,
                                textShadow: subtitleOutline,
                                transition: 'all 0.5s ease'
                            }}
                        >
                            欢迎来到北京电子科技学院 ACM 校队
                        </p>

                        <div className="reveal-item reveal-delay-3 showcase-hero-action" style={{ display: 'flex', gap: 16, flexWrap: 'wrap', justifyContent: 'center' }}>
                            <Link href="/intro">了解校队简介</Link>
                        </div>
                    </div>

                    {/* Rotating SVG gears indicator at bottom */}
                    <button type="button" aria-label="下滑查看荣誉墙" disabled={!welcomeVisible} className="reveal-item reveal-delay-4 showcase-scroll-cue" style={{
                            position: 'absolute',
                            bottom: '40px',
                            left: '50%',
                            display: 'flex',
                            flexDirection: 'column',
                            alignItems: 'center',
                            cursor: 'pointer',
                            zIndex: 30,
                            opacity: welcomeVisible ? 1 : 0,
                            transform: welcomeVisible ? 'translateX(-50%) translateY(0)' : 'translateX(-50%) translateY(20px)',
                            transition: 'opacity 0.8s cubic-bezier(0.16, 1, 0.3, 1), transform 0.8s cubic-bezier(0.16, 1, 0.3, 1)',
                            pointerEvents: welcomeVisible ? 'auto' : 'none'
                        }} onClick={() => scrollToSection(1)}>
                        <span
                            style={{
                                display: 'flex',
                                alignItems: 'center',
                                height: 40,
                                width: 80,
                                justifyContent: 'center',
                                position: 'relative',
                                filter: gearsShadow,
                                transition: 'filter 0.5s ease'
                            }}
                        >
                            <SettingOutlined className="spin-cw" style={{ fontSize: 32, color: '#1890ff', position: 'absolute', left: 16 }} />
                            <SettingOutlined className="spin-ccw" style={{ fontSize: 20, color: '#13c2c2', position: 'absolute', left: 42, top: 4 }} />
                        </span>
                        <span
                            className="showcase-font-body"
                            style={{
                                fontSize: 12,
                                color: scrollTextColor,
                                letterSpacing: 2,
                                marginTop: 4,
                                display: 'flex',
                                alignItems: 'center',
                                gap: 4,
                                textShadow: scrollTextShadow,
                                transition: 'all 0.5s ease'
                            }}
                        >
                            下滑探索 <ArrowDownOutlined style={{ fontSize: 10 }} />
                        </span>
                    </button>
                </section>

                {/* Section 2: Association Honors */}
                <section id="honor" ref={setSectionRef(1)} data-showcase-section="1" className={`showcase-section showcase-honors-section ${visibleSections.has(1) ? 'section-active' : ''}`} style={{ zIndex: 10 }}>
                    <HomeHonors records={data.honors || []} bestIds={bestHonorIds} loadPhotos={visibleSections.has(1)} />
                </section>

                {/* Section 3: Association News */}
                <section id="notice" ref={setSectionRef(2)} data-showcase-section="2" className={`showcase-section ${visibleSections.has(2) ? 'section-active' : ''}`} style={{ zIndex: 10 }}>
                    <div style={{ maxWidth: 1200, margin: '0 auto', width: '100%' }}>
                        <div className="reveal-item showcase-section-heading-row">
                            <h2>校队公告</h2>
                            <Link href="/notice">全部公告 <ArrowRightOutlined /></Link>
                        </div>
                        <Card className="reveal-item reveal-delay-1" variant="borderless">
                            {data.notices?.length ? data.notices.map(renderNoticeCard) : renderEmpty(data.notices ? '暂无公告' : '公告暂时无法加载')}
                        </Card>
                    </div>
                </section>

                {/* Section 4: Trainings and Contests */}
                <section id="schedule" ref={setSectionRef(3)} data-showcase-section="3" className={`showcase-section ${visibleSections.has(3) ? 'section-active' : ''}`} style={{ zIndex: 10 }}>
                    <div style={{ maxWidth: 1200, margin: '0 auto', width: '100%' }}>
                        <div className="reveal-item showcase-section-heading-row">
                            <h2>近期安排</h2>
                            <Link href="/team-space">个人自愿登记 <ArrowRightOutlined /></Link>
                        </div>
                        <div className="showcase-schedule-grid reveal-item reveal-delay-1">
                            <Card variant="borderless">
                                <div className="showcase-schedule-heading">
                                    <h3><BookOutlined /> 近期培训</h3>
                                    <Link href="/training">全部培训</Link>
                                </div>
                                {data.trainings?.length ? data.trainings.map(renderTrainingCard) : renderEmpty(data.trainings ? '暂无培训' : '培训暂时无法加载')}
                            </Card>
                            <Card variant="borderless">
                                <div className="showcase-schedule-heading">
                                    <h3><TrophyOutlined /> 校队组织赛事</h3>
                                    <Link href="/competitions">全部赛事</Link>
                                </div>
                                {data.events?.length ? data.events.map(renderLocalEventCard) : renderEmpty(data.events ? '暂无赛事' : '赛事暂时无法加载')}
                            </Card>
                        </div>
                    </div>
                </section>

                <section id="member" ref={setSectionRef(4)} data-showcase-section="4" className={`showcase-section ${visibleSections.has(4) ? 'section-active' : ''}`}>
                    <div style={{ maxWidth: 1200, margin: '0 auto', width: '100%' }}>
                        <div className="reveal-item showcase-section-heading-row">
                            <h2>校队成员</h2>
                            <Link href="/member">历届校队成员 <ArrowRightOutlined /></Link>
                        </div>

                        {cadreList.length === 0 ? (
                            <div className="reveal-item reveal-delay-1">
                                <Empty description={data.members ? '暂无成员职务数据' : '成员暂时无法加载'} />
                            </div>
                        ) : (
                            <>
                                {/* Department Switch Tabs */}
                                <div style={{ display: 'flex', justifyContent: 'center', gap: 10, marginBottom: 22, flexWrap: 'wrap' }} className="reveal-item reveal-delay-1">
                                    {departments.map(dept => (
                                            <Button
                                                key={dept}
                                                type={selectedDept === dept ? "primary" : "default"}
                                                shape="round"
                                                aria-pressed={selectedDept === dept}
                                                onClick={() => setSelectedDept(dept)}
                                                style={selectedDept === dept ? {
                                                    background: 'linear-gradient(135deg, #13c2c2 0%, #1890ff 100%)',
                                                    border: 'none',
                                                    boxShadow: '0 4px 10px rgba(24, 144, 255, 0.2)',
                                                    color: '#fff',
                                                    fontWeight: 600
                                                } : {
                                                    background: 'rgba(255, 255, 255, 0.6)',
                                                    backdropFilter: 'blur(5px)',
                                                    border: '1px solid #d9d9d9',
                                                    color: '#595959'
                                                }}
                                            >
                                                {memberRoles.find(role => role.value === dept)?.label || dept}
                                            </Button>
                                        ))
                                    }
                                </div>

                                {/* Active Department Members Grid */}
                                <Row gutter={[20, 20]} className="reveal-item reveal-delay-2 showcase-cadres-scroll" justify="center" style={{ maxHeight: 'max(380px, 55vh)', overflowY: 'auto', padding: '10px 4px' }}>
                                    {visibleCadres.map(member => (
                                        <Col xs={24} sm={12} md={6} key={member.key}>
                                            <MemberCard member={member} />
                                        </Col>
                                    ))}
                                </Row>
                            </>
                        )}

                    </div>
                </section>

            </main>
        </div>
    );
};

export default ShowcaseHome;
