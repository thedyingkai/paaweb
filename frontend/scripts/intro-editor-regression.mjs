// Run with node scripts/intro-editor-regression.mjs. No browser or backend required.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import ts from 'typescript';
import React from 'react';

const require = createRequire(import.meta.url);
const modules = new Map();
function load(file) {
  const source = readFileSync(new URL('../src/' + file, import.meta.url), 'utf8');
  const code = ts.transpileModule(source, {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX, esModuleInterop: true },
  }).outputText;
  const api = {};
  new Function('require', 'exports', code)(name => name.endsWith('.css') ? {} : modules.get(name) || require(name), api);
  return api;
}

let next, slots, effects, tree, loaded, conflict, posted;
const react = {
  ...React,
  useState(initial) {
    const i = next++;
    if (!(i in slots)) slots[i] = initial;
    return [slots[i], value => { slots[i] = typeof value === 'function' ? value(slots[i]) : value; }];
  },
  useEffect(callback) { effects.push(callback); },
  useRef: React.createRef,
  useCallback: callback => callback,
};
modules.set('react', react);
modules.set('axios', {
  get: async () => ({ data: { code: 200, data: { content: loaded, revision: 'r1' } } }),
  post: async (url, body) => {
    assert.equal(url, '/api/intro/update');
    posted = body;
    if (conflict) throw {response: {status: 409, data: {msg: '档案已更新'}}};
    return {data: {code: 200, data: 'r2'}};
  },
  isAxiosError: error => Boolean(error.response),
});
modules.set('antd', {
  Form: { useForm: () => [{}] },
  Input: {Search: 'Search'},
  Typography: {Text: 'Text'},
  Upload: 'Upload', Alert: 'Alert', Button: 'Button', Pagination: 'Pagination',
  message: {success() {}, error(msg) {assert.fail(msg);}},
});
for (const name of ['@/types/user','@/app/components/content/SecureMarkdownEditor','./components/ImportPreview','@/utils/excelImport','@ant-design/icons']) {
  modules.set(name, {});
}
for (const path of ['utils/errorMessage','lib/besti-members','lib/site-photos']) {
  modules.set('@/' + path, load(path + '.ts'));
}
const Editor = load('app/admin/_legacy/IntroManagement.tsx').default;
function render() {
  next = 0;
  effects = [];
  tree = Editor({initialCategory:'honors'});
}
async function mount(content) {
  slots = [];
  loaded = content;
  conflict = false;
  render();
  assert.ok(tree.props.extra.props.disabled);
  effects.forEach(effect => effect());
  await Promise.resolve();
  render();
}
function find(type) {
  const found = [];
  function visit(node) {
    if (!React.isValidElement(node)) return;
    if (node.type === type) found.push(node.props);
    React.Children.forEach(node.props.children, visit);
  }
  visit(tree);
  return found;
}

await mount('[{}]');
assert.ok(tree.props.extra.props.disabled);
assert.equal(find('Alert')[0].type, 'error');
const rows = Array.from({length:13}, (_, i) => ({
  uid:'item' + i, title:'比赛' + i, team:'队' + i, members:['队员' + i], family:'ICPC', rank:i + 1, imageUrl:'',
}));
await mount(JSON.stringify(rows));
assert.equal(find('section').length, 10);
assert.ok(find('Button').some(button => button.href === '/admin/results-import'));
assert.ok(!find('Button').some(button => button.children === '移除'));
find('Pagination')[0].onChange(2);
render();
assert.equal(find('section').length, 3);
find('Search')[0].onChange({target:{value:'队员12'}});
render();
assert.equal(find('section').length, 1);
const upload = find('Upload')[0];
assert.equal(upload.beforeUpload({name:'demo.jpg',size:1200}),true);
render();
assert.ok(tree.props.extra.props.disabled);
upload.onChange({file:{status:'done',response:{code:200,data:{fileId:42,sizes:[{fileId:42,width:1600,height:900}]}}}});
render();
await tree.props.extra.props.onClick();
assert.equal(posted.revision,'r1');
const saved = JSON.parse(posted.content);
assert.deepEqual(saved.slice(0,12),rows.slice(0,12));
assert.equal(saved[12].imageUrl,'/api/file/image/42');
assert.equal(saved[12].rank,13);
assert.deepEqual(saved[12].members,['队员12']);
render();
conflict = true;
await tree.props.extra.props.onClick();
render();
assert.equal(posted.revision,'r2');
assert.ok(tree.props.extra.props.disabled);
assert.equal(find('Alert')[0].title,'档案已更新');
assert.equal(find('section').length,1);
console.log('Intro editor regression passed');
