// Inventory source evidence only. A matching label never proves backend behavior.
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
const root = path.resolve(import.meta.dirname, '..');
const require = createRequire(path.join(root, 'frontend/package.json'));
const ts = require('typescript');
const legacy = path.resolve(root, JSON.parse(fs.readFileSync(path.join(root, 'migration/reference.json'))).reference_root);
const pages = JSON.parse(fs.readFileSync(path.join(root, 'migration/parity-audit.json'))).pages;
const text = n => n && (ts.isStringLiteral(n) || ts.isNumericLiteral(n)) ? n.text : null;
function evidence(file) {
  if (!fs.existsSync(file)) return null;
  const source = fs.readFileSync(file, 'utf8');
  const tree = ts.createSourceFile(file, source, ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
  const columns = [], controls = [], buttons = [];
  const line = n => tree.getLineAndCharacterOfPosition(n.getStart()).line + 1;
  function context(n) {
    for (let p = n.parent; p; p = p.parent) {
      if (ts.isJsxElement(p) && /^(Modal|Drawer)$/.test(p.openingElement.tagName.getText(tree))) return 'dialog';
    }
    return 'page-or-nested-table';
  }
  function visit(n) {
    if (ts.isObjectLiteralExpression(n)) {
      const props = Object.fromEntries(n.properties.filter(ts.isPropertyAssignment).map(p => [p.name.getText(tree).replace(/['"]/g,''), p.initializer]));
      if (text(props.title) && (text(props.dataIndex) || text(props.key))) columns.push({label:text(props.title),key:text(props.dataIndex)||text(props.key),line:line(n),context:context(n)});
    }
    if (ts.isJsxSelfClosingElement(n) || ts.isJsxOpeningElement(n)) {
      const tag = n.tagName.getText(tree);
      const attrs = Object.fromEntries(n.attributes.properties.filter(ts.isJsxAttribute).map(a => [a.name.getText(tree), a.initializer]));
      if (/^(Input|Input\.Search|Select|DatePicker|DatePicker\.RangePicker|RangePicker|Cascader)$/.test(tag)) {
        const holder = text(attrs.placeholder) || attrs.placeholder?.getText(tree);
        const binding = attrs.value?.getText(tree);
        if (holder || binding) controls.push({tag,placeholder:holder||null,binding:binding||null,line:line(n),context:context(n)});
      }
      if (tag === 'Button' && ts.isJsxOpeningElement(n)) {
        const label = n.parent.children.filter(c => ts.isJsxText(c)).map(c=>c.text.trim()).join(' ').trim();
        if (label) buttons.push({label,line:line(n),context:context(n)});
      }
    }
    ts.forEachChild(n, visit);
  }
  visit(tree);
  return {source:path.relative(legacy,file),columns,controls,buttons};
}
const result = pages.map(p => ({...p, evidence:evidence(path.join(legacy, 'apps', p.area === 'admin' ? 'admin' : 'client-desktop', 'src/pages', p.legacy_component+'.tsx'))}));
fs.writeFileSync(path.join(root,'migration/list-parity.json'),JSON.stringify({scope:'Source inventory; nested tables and dialog controls are explicitly marked. Backend parity requires integration tests.',pages:result},null,2)+'\n');
const md = ['# 管理端与客户端列表对照索引','','本清单提取老项目源码中的列、控件和按钮，包含嵌套表；来源行号可复查。列名或路由匹配不代表功能已完成，联调状态另见 docs/list-parity.md。',''];
for (const p of result) {
  if (!p.evidence || !p.evidence.columns.length) continue;
  const e=p.evidence;
  md.push(`## ${p.area} · ${p.label} · ${p.legacy_component}`,`当前入口：${p.current_resource||'未迁移独立入口'}；老源码：${e.source}`,'',
    '列：'+e.columns.map(c=>`${c.label}（${c.key}，L${c.line}）`).join('、'),'',
    '页面控件：'+e.controls.filter(c=>c.context!=='dialog').map(c=>`${c.placeholder||c.binding}（L${c.line}）`).join('、'),'',
    '页面按钮：'+e.buttons.filter(c=>c.context!=='dialog').map(c=>`${c.label}（L${c.line}）`).join('、'),'');
}
fs.writeFileSync(path.join(root,'migration/list-parity.md'),md.join('\n')+'\n');
console.log(JSON.stringify({pages:result.length,sourceFiles:result.filter(p=>p.evidence).length,withTables:result.filter(p=>p.evidence?.columns.length).length,output:'migration/list-parity.{json,md}'}));
