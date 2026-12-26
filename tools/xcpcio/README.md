# XCPCIO 榜单

站内榜单使用 [XCPCIO v0.85.4](https://github.com/XCPCIO/XCPCIO/tree/84dacae07884d90f6db6d6664e55f8552524ef08/packages/apps/board) 的 Vue 应用。保留上游榜单模板、布局、样式和交互。独立页面由 `frontend/src/app/standings/[slug]/route.ts` 返回，应用资源和许可文件位于 `frontend/public/xcpcio`。站点构建直接使用这些资源。

## 更新编译文件

使用 Node 24，在本目录执行以下命令。将第二行的目录替换为上述提交的源码根目录，使用干净的 `.build` 目录。

```sh
npm install --legacy-peer-deps
node prepare.mjs /path/to/XCPCIO
cd .build
node ../node_modules/vite/bin/vite.js build
```

将 `.build/dist` 中除 `index.html` 以外的文件及 `.build/dist-extra` 中的文件同步至 `frontend/public/xcpcio`，一并更新哈希资源和依赖许可证。回到本目录执行 `node test.mjs`。入口和动态模块必须加载同一个 `/xcpcio/board.js` 地址，单独给入口加查询参数会导致 Vue 路由初始化两次。

## 数据

- 归档场次使用 `/api/leaderboard/archive/{slug}/xcpc`。部署时应用 `SQL/migration_besti_result_boards.sql`，在 `besti_result_feed` 中按场次保存公开的 `contest`、`teams`、`submissions`。使用公开榜单标识，移除私有账号和证件信息。
- 若总榜有独立公布的名次与奖牌，按公布顺序提供 `standings`，包含 `id`、`rank`、`medal`。过题数和罚时由原版引擎计算。分组时由引擎排行，回放时不套用终榜结果。
- 历史赛事优先打开已有的 XCPCIO 原榜。只有汇总成绩的场次按校队已收录的成绩展示，无逐题提交和回放数据。
- IOI 计分榜沿用原有页面。站内公开的 XCPC 实时榜从已有榜单接口读取快照，每 30 秒刷新。
