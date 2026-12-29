import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import ts from 'typescript';

// Use the installed TypeScript compiler so the regression also runs on Node 22 without type stripping.
const require = createRequire(import.meta.url);
const calls = [];
let response;
const axios = {
  get: async (url, config) => { calls.push({ url, config }); return { data: response }; },
  post: async (url, body, config) => { calls.push({ url, body, config }); return { data: response }; },
  isAxiosError: error => !!error?.isAxiosError,
};

function compile(file, dependencies = {}) {
  const source = readFileSync(new URL(`../src/${file}`, import.meta.url), 'utf8');
  const { outputText } = ts.transpileModule(source, {
    fileName: file, compilerOptions: {
      module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022,
      esModuleInterop: true, jsx: ts.JsxEmit.ReactJSX,
    },
  });
  const exports = {};
  const load = id => dependencies[id] ?? require(id);
  new Function('require', 'exports', outputText)(load, exports);
  return exports;
}

const { loginDestination } = compile('lib/loginDestination.ts');
for (const route of ['/admin/results-import', '/history-awards?uid=aabbccdd']) {
  assert.equal(loginDestination('?redirect=' + encodeURIComponent(route)), route);
}
for (const value of ['https://example.org', '//other.invalid', '/login', '/api/user/me', '/a/..//example.org', '/\\other.invalid', '']) {
  assert.equal(loginDestination('?redirect=' + encodeURIComponent(value)), '/');
}

const dir = 'app/admin/results-import/';
const api = compile(dir + 'resultsImport.ts', { axios });
const { checkSource, confirmImport, errorText, filterRows, getHistory, getPreview, getTemplate, readyIds } = api;
const base = '/api/admin/results-import';
const mib = 1024 * 1024;
const file = (name, size = 10) => ({ name, size });
const station = 'https://board.xcpcio.com/icpc/51st/nanchang';

const copied = '赛事全称\t比赛日期\t姓名\t奖项\r\n蓝桥杯全国总决赛\t2026-06-06\t示例\t一等奖\r\n';
const pasted = api.pastedTable(copied);
assert.equal(pasted.name, '粘贴成绩.tsv');
assert.equal(await pasted.text(), copied);
assert.equal(api.pastedTable('赛事,队名,排名\n区域赛,示例队,1').name, '粘贴成绩.csv');
assert.equal(api.pastedTable('赛事名称\t获奖者姓名（必填）\t获奖等次\n天梯赛\t示例\t一等奖').name, '粘贴成绩.tsv');
assert.equal(api.pastedTable('比赛名称,队伍名,正式排名\n区域赛,示例队,1').name, '粘贴成绩.csv');
assert.equal(api.pastedTable('赛事,考生姓名,奖等\n蓝桥杯省赛大学B组,甲,省一').name, '粘贴成绩.csv');
assert.equal(api.pastedTable('赛事,队名,排名\n' + '\n'.repeat(10000)), undefined);
for (const text of [station, '姓名\t分数\n甲\t100', '比赛,队伍,备注\n甲,乙,丙', '赛事,姓名,奖项\n']) {
  assert.equal(api.pastedTable(text), undefined);
}

assert.deepEqual(api.families, ['自动', '蓝桥杯', 'XCPC', '天梯赛']);
assert.deepEqual(api.templates, ['蓝桥杯', 'XCPC', '天梯赛']);
assert.equal(checkSource('自动', [file('蓝桥杯.PDF'), file('赛站.json'), file('天梯赛.docx')]), undefined);
for (const family of api.families) {
  assert.equal(checkSource(family, ['book.xls', 'book.XLSX', '表.csv', '表.tsv'].map(name => file(name))), undefined);
  assert.equal(checkSource(family, [file('a.csv'), file('分科名单.ZIP')]), undefined);
  assert.match(checkSource(family, [file('a.csv'), file('b.exe')]), /b.exe/);
}
for (const [family, allowed, rejected] of [
  ['蓝桥杯', ['list.PDF'], ['list.docx', 'board.json']],
  ['天梯赛', ['list.pdf', 'list.docx'], ['board.json']],
  ['XCPC', ['board.json'], ['list.docx', 'list.pdf']],
]) {
  for (const name of allowed) assert.equal(checkSource(family, [file(name)]), undefined);
  for (const name of rejected) assert.ok(checkSource(family, [file(name)]));
}
assert.ok(checkSource('蓝桥杯', []));
assert.ok(checkSource('蓝桥杯', [file('空.csv', 0)]));
assert.equal(checkSource('蓝桥杯', Array(8).fill(file('a.csv', 4 * mib))), undefined);
assert.ok(checkSource('蓝桥杯', Array(9).fill(file('a.csv'))));
assert.ok(checkSource('蓝桥杯', [file('a.csv', 10 * mib + 1)]));
assert.ok(checkSource('蓝桥杯', Array(4).fill(file('a.csv', 8 * mib + 1))));
assert.equal(checkSource('XCPC', station), undefined);
assert.equal(checkSource('自动', station), undefined);
for (const value of [
  station, 'https://board.xcpcio.com/ccpc/2024/site_name/', 'https://xcpcio.com/board/data/icpc/51st/nanchang/config.json',
]) assert.equal(api.isStationUrl(value), true);
for (const value of [
  'https://board.xcpcio.com/', 'https://board.xcpcio.com/ccpc/2024/', 'https://xcpcio.com/ccpc/2024/test',
  'https://board.xcpcio.com@other.invalid/icpc/51st/nanchang', 'https://board.xcpcio.com/icpc/51st/bad/path',
  station + ' \n' + station, station + '\r\n其他文字',
]) assert.equal(api.isStationUrl(value), false);
assert.ok(checkSource('天梯赛', station));
assert.ok(checkSource('XCPC', 'https://board.xcpcio.com.example.org/icpc/51st/nanchang'));
assert.ok(checkSource('XCPC', station.replace('https:', 'http:')));

const signal = new AbortController().signal;
const original = {
  family: 'ICPC', event: '测试区域赛', date: '2026-01-01', stage: 'regional', division: '',
  source: '样例.csv 第 2 行', team: '示例队', members: ['选手甲', '选手乙'], matched: 2,
  result: '银牌', starred: false, score: 0, solved: 0, penalty: 0, message: '',
};
const items = ['ready', 'duplicate', 'unmatched', 'conflict', 'invalid', 'ready'].map((status, index) => ({
  ...original, id: index + 1, status, message: status === 'unmatched' ? '请核对同名选手' : '',
}));
const preview = { token: 'preview-only', warnings: ['请核对名单'], scanned: true, items };
const ok = data => ({ code: 200, msg: 'success', data });
const files = [new File(['A'], '首份.csv'), new File(['B'], '第二份.tsv')];
let percent;
response = ok(preview);
assert.equal(await getPreview('XCPC', files, '2026-01-01', signal, p => { percent = p; }), preview);
const upload = calls.at(-1);
assert.equal(upload.url, base + '/preview');
assert.deepEqual([...upload.body.keys()], ['family', 'date', 'files', 'files']);
assert.equal(upload.body.get('family'), 'XCPC');
assert.equal(upload.body.get('date'), '2026-01-01');
assert.deepEqual(upload.body.getAll('files').map(entry => entry.name), files.map(entry => entry.name));
assert.equal(upload.config.signal, signal);
upload.config.onUploadProgress({ loaded: 2, total: 5 });
assert.equal(percent, 40);
await getPreview('XCPC', ` ${station} `, undefined, signal, () => {});
assert.deepEqual([...calls.at(-1).body], [['family', 'XCPC'], ['url', station]]);
const mixed = ['蓝桥杯.pdf', '赛站.json', '天梯赛.docx'].map(name => new File(['data'], name));
await getPreview('自动', mixed, undefined, signal, () => {});
assert.deepEqual([...calls.at(-1).body.keys()], ['family', 'files', 'files', 'files']);
assert.equal(calls.at(-1).body.get('family'), '自动');
assert.deepEqual(calls.at(-1).body.getAll('files').map(entry => entry.name), mixed.map(entry => entry.name));
await api.fillDate(preview.token, 3, '2026-04-12', signal);
assert.deepEqual(calls.at(-1), {
  url: base + '/date', body: { token: preview.token, group: 3, date: '2026-04-12' }, config: { signal },
});

assert.deepEqual(readyIds(items), [1, 6]);
assert.deepEqual(filterRows(items, 'ready', ' icpc '), [items[0], items[5]]);
assert.deepEqual(filterRows(items, 'all', '').map(row => row.id), [1, 6, 2, 3, 4, 5]);
assert.deepEqual(filterRows(items, 'unmatched', '同名'), [items[2]]);
assert.equal(filterRows(items, 'all', '选手乙').length, 6);
assert.deepEqual(filterRows(items, 'all', '不存在的队伍'), []);
const receipt = { batchId: 9, imported: 1, linked: 2 };
response = ok(receipt);
assert.equal(await confirmImport(preview, new Set([2, 3, 4, 5, 6, 99])), receipt);
assert.equal(calls.at(-1).url, base + '/confirm');
assert.deepEqual(calls.at(-1).body, { token: preview.token, ids: [6] });
const combined = {
  ...preview, token: 'mixed-batch',
  items: [
    { ...items[0], family: '蓝桥杯' }, { ...items[1], family: 'CCPC' },
    { ...items[5], family: '天梯赛' }, { ...items[0], family: 'ICPC', id: 8 },
  ],
};
response = ok({ batchId: 10, imported: 3, linked: 4 });
const callsBeforeMixed = calls.length;
const combinedReceipt = await confirmImport(combined, new Set([1, 2, 6, 8]));
assert.equal(combinedReceipt.imported, 3);
assert.equal(calls.length, callsBeforeMixed + 1);
assert.deepEqual(calls.at(-1).body, { token: 'mixed-batch', ids: [1, 6, 8] });
const before = calls.length;
await assert.rejects(confirmImport(preview, new Set([2, 3, 4, 5, 99])), /没有可导入/);
assert.equal(calls.length, before);
response = { code: 409, msg: '该批已提交' };
await assert.rejects(confirmImport(preview, new Set([1])), /该批已提交/);
assert.match(errorText({ isAxiosError: true, response: { status: 409 } }, '失败'), /重新预览/);
response = { code: 500, msg: '来源无法识别' };
await assert.rejects(getPreview('XCPC', station, undefined, signal, () => {}), /来源无法识别/);

response = new Blob(['PK']);
assert.equal(await getTemplate('天梯赛'), response);
assert.deepEqual(calls.at(-1), { url: base + '/template', config: { params: { family: '天梯赛' }, responseType: 'blob' } });
response = new Blob(['{"msg":"模板错误"}'], { type: 'application/json' });
await assert.rejects(getTemplate('XCPC'), /模板错误/);
response = ok([{ ...receipt, family: 'XCPC', operator: '测试员', createdAt: '2026-01-01 12:00' }]);
assert.deepEqual(await getHistory(signal), response.data);
assert.equal(calls.at(-1).url, base + '/history');

const dependencies = {
  './resultsImport': api, './resultsImport.module.css': {},
  '@/lib/besti-members': compile('lib/besti-members.ts'),
};
dependencies['./PreviewTable'] = compile(dir + 'PreviewTable.tsx', dependencies);
dependencies['./RecentImports'] = compile(dir + 'RecentImports.tsx', dependencies);
const Page = compile(dir + 'page.tsx', dependencies).default;
const textOf = (component, props) => renderToStaticMarkup(createElement(component, props)).replace(/<[^>]*>/g, '');
const page = textOf(Page);
for (const name of [...api.families, '下载模板', '最近导入', '可混合上传', '粘贴 XCPCIO']) assert.ok(page.includes(name), name);
assert.ok(page.includes('所有可见成绩表'));
assert.ok(page.includes('organizations.json'));
assert.ok(!page.includes('补充比赛日期'));
const table = textOf(dependencies['./PreviewTable'].default, { preview, saving: false, onConfirm() {} });
assert.ok(table.indexOf('一键导入 2 条') < table.indexOf(original.event), '操作按钮应在长名单之前');
for (const hint of ['扫描件', '请核对名单', '1 条未匹配实名账号', '一键导入 2 条', '0 分', '通过 0 题', '罚时 0']) {
  assert.ok(table.includes(hint), hint);
}
assert.ok(!table.includes('请核对同名选手'), '默认只展开可以导入的记录');
const blocked = textOf(dependencies['./PreviewTable'].default, {
  preview: { ...preview, items: items.slice(1, 5), warnings: [], scanned: false },
  saving: false, onConfirm() {},
});
assert.ok(blocked.includes('本批没有可导入的成绩'));
assert.ok(blocked.includes('请核对同名选手'));
assert.ok(!blocked.includes('一键导入 0 条'));
const duplicates = textOf(dependencies['./PreviewTable'].default, {
  preview: { ...preview, items: [items[1]], warnings: [] }, saving: false, onConfirm() {},
});
assert.ok(duplicates.includes('1 条已收录或重复，已自动跳过。'));
assert.ok(!duplicates.includes('全选可导入项') && !duplicates.includes('建议核对'));
assert.ok(!blocked.includes('扫描件'));
console.log('成绩导入回归通过，已检查自动识别与混合上传请求、赛站链接、文件限制、预览筛选、确认、模板、历史记录与页面渲染。');
