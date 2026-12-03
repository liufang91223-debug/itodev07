#!/usr/bin/env python3
"""Read-only source comparison. Route presence is evidence, never a claim of behavior parity."""
import ast
import collections
import hashlib
import html
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
reference = json.loads((ROOT / 'migration/reference.json').read_text())
LEGACY = (ROOT / reference['reference_root']).resolve()
if not LEGACY.is_dir():
    raise SystemExit('缺少旧项目参考副本，无法重新核对源代码。')
baseline = json.loads((ROOT / 'migration/endpoint-inventory.json').read_text())
verification = json.loads((ROOT / 'migration/verification.json').read_text())
policy = json.loads((ROOT / 'migration/parity-review.json').read_text())

def normalize(path):
    return re.sub(r'\{[^{}]+\}', '{}', path).rstrip('/')

def expand(path):
    match = re.search(r'\{[^{}:]+:([^{}]+)\}', path)
    if match and re.fullmatch(r'[a-zA-Z0-9_-]+(?:\|[a-zA-Z0-9_-]+)+', match[1]):
        return [p for value in match[1].split('|') for p in expand(path[:match.start()] + value + path[match.end():])]
    return [path]

current = []
specs = (ROOT / 'backend/src/main/java/cn/iot/platform/catalog/Resources.java').read_text()
generic_specs = {}
spec_starts = list(re.finditer(r'Map\.entry\(\s*"([\w-]+)"', specs))
for index, start in enumerate(spec_starts):
    chunk = specs[start.end():spec_starts[index+1].start() if index+1<len(spec_starts) else specs.index('private final Db db')]
    client = re.search(r',\s*(true|false),', chunk)
    generic_specs[start[1]] = {'client': bool(client and client[1] == 'true'), 'writable': not bool(re.search(r',\s*Map\.of\(\),\s*Set\.of\(\)', chunk))}
for file in sorted((ROOT / 'backend/src/main/java').rglob('*Controller.java')):
    source = file.read_text()
    # Remove comments before scanning annotations (not a Java semantic parser).
    clean = re.sub(r'/\*.*?\*/|//[^\n]*', lambda m: '\n' * m[0].count('\n'), source, flags=re.S)
    class_pos = clean.find('class ')
    prefix = re.search(r'@RequestMapping\s*\((.*?)\)', clean[:class_pos], re.S)
    prefixes = re.findall(r'"([^"\n]+)"', prefix[1]) if prefix else ['']
    for match in re.finditer(r'@(Get|Post|Put|Delete|Patch)Mapping(?:\s*\((.*?)\))?', clean[class_pos:], re.S):
        paths = re.findall(r'"([^"\n]+)"', match[2] or '') or ['']
        for prefix_path in prefixes:
            for path in paths:
                # Generic resources are concrete only when registered in Resources.SPECS.
                for concrete in expand(prefix_path + path):
                    if '{resource}' in concrete:
                        names = [name for name, spec in generic_specs.items() if (not concrete.startswith('/api/v1/client/') or spec['client']) and (match[1] == 'Get' or not concrete.startswith('/api/v1/client/') and spec['writable'])]
                        paths_concrete = [concrete.replace('{resource}', n) for n in names]
                    else:
                        paths_concrete = [concrete]
                    for result in paths_concrete:
                        current.append({'method': match[1].upper(), 'path': result, 'source': str(file.relative_to(ROOT)), 'line': clean[:class_pos + match.start()].count('\n') + 1,
                                        'generic_dispatch': '{resource}' in concrete})
by_route = collections.defaultdict(list)
for item in current:
    by_route[(item['method'], normalize(item['path']))].append(item)

trees = {}
def parse(file):
    if file not in trees: trees[file] = ast.parse((LEGACY/file).read_text(encoding='utf-8-sig'))
    return trees[file]

def request_model(file,name,seen=None):
    seen=set() if seen is None else seen
    if (file,name) in seen: return None
    seen.add((file,name))
    tree=parse(file)
    model=next((n for n in tree.body if isinstance(n,ast.ClassDef) and n.name==name),None)
    if model:
        fields={}
        for base in model.bases:
            if isinstance(base,ast.Name) and base.id not in {'BaseModel','SQLModel','Base'}:
                parent=request_model(file,base.id,seen)
                if parent: fields.update({f['name']:f for f in parent['fields']})
        for n in model.body:
            if isinstance(n,ast.AnnAssign) and isinstance(n.target,ast.Name):
                fields[n.target.id]={'name':n.target.id,'type':ast.unparse(n.annotation),'default':ast.unparse(n.value) if n.value else None}
        return {'model':name,'source':file,'line':model.lineno,'fields':list(fields.values())}
    for node in tree.body:
        if not isinstance(node,ast.ImportFrom) or not node.module: continue
        imported=next((alias.name for alias in node.names if (alias.asname or alias.name)==name),None)
        if not imported: continue
        if node.level:
            base=(LEGACY/file).parent
            for _ in range(node.level-1): base=base.parent
            target=base/Path(*node.module.split('.'))
        elif node.module.startswith('app.'):
            target=LEGACY/'apps/server'/Path(*node.module.split('.'))
        else: continue
        for candidate in (target.with_suffix('.py'),target/'__init__.py'):
            if candidate.is_file(): return request_model(str(candidate.relative_to(LEGACY)),imported,seen)
    return None

endpoints = []
for old in baseline:
    file = old['source']
    tree = parse(file)
    function = next((n for n in ast.walk(tree) if isinstance(n, (ast.FunctionDef, ast.AsyncFunctionDef)) and n.name == old['function']), None)
    models = {n.name:n for n in tree.body if isinstance(n, ast.ClassDef)}
    parameters, requests = [], []
    if function:
        positional=function.args.posonlyargs+function.args.args
        defaults={arg.arg:default for arg,default in zip(positional[-len(function.args.defaults):],function.args.defaults)} if function.args.defaults else {}
        defaults.update({arg.arg:default for arg,default in zip(function.args.kwonlyargs,function.args.kw_defaults) if default is not None})
        for arg in function.args.args + function.args.kwonlyargs:
            if arg.arg not in {'request', 'db', 'current_user', 'current_agent', 'admin'}:
                annotation = ast.unparse(arg.annotation) if arg.annotation else ''
                parameters.append({'name': arg.arg, 'type':annotation,'default':ast.unparse(defaults[arg.arg]) if arg.arg in defaults else None})
                if re.fullmatch(r'[A-Z]\w+',annotation):
                    model=request_model(file,annotation)
                    if model: requests.append(model)
    key = f"{old['method']} {old['path']}"
    alias = policy.get('endpoint_aliases', {}).get(key)
    method, path = alias.split(' ',1) if alias else (old['method'],old['path'])
    candidates = by_route.get((method, normalize(path)), [])
    contract = verification['legacy_contracts'].get(key,{})
    status = 'contract_verified' if contract.get('status') == 'verified' else 'route_candidate_requires_behavior_review' if candidates else 'no_route_match_requires_migration_review'
    endpoints.append({**old, 'status':status, 'new_alias':alias, 'current_sources':candidates, 'legacy_parameters':parameters, 'legacy_request_models':requests, 'legacy_description':ast.get_docstring(function) if function else None})

resource_source = (ROOT / 'frontend/src/resources.ts').read_text()
resource_starts = list(re.finditer(r'^  (?:"([\w-]+)"|([\w]+)): \{',resource_source,re.M))
resources = {'admin':set(), 'client':set()}
for index, start in enumerate(resource_starts):
    chunk = resource_source[start.end():resource_starts[index+1].start() if index+1<len(resource_starts) else len(resource_source)]
    name = start[1] or start[2]
    if not re.search(r'\bclientOnly:\s*true',chunk): resources['admin'].add(name)
    if re.search(r'\bclient:\s*true',chunk): resources['client'].add(name)
admin_config = (LEGACY / 'apps/admin/src/router/routeConfig.ts').read_text()
pages = []
admin_pages = {m[1]: {'module':m[2], 'label':m[3], 'component':m[4], 'route_mounted':False} for m in re.finditer(r"\{ path: '([^']+)', module: '([^']+)', menuLabel: '([^']+)', pageName: '([^']+)'",admin_config)}
app_source = (LEGACY / 'apps/admin/src/App.tsx').read_text()
app_source = re.sub(r'\{/\*.*?\*/\}', '', app_source, flags=re.S)
for match in re.finditer(r'<Route path="([^"*]+)" element=\{lazyPage\(\(\) => import\(\'\./pages/([^\']+)\'\)', app_source):
    path, component = match.groups(); path='/'+path.lstrip('/')
    admin_pages.setdefault(path, {'module':'原路由中存在，菜单配置未登记','label':policy.get('admin_labels',{}).get(component,component),'component':component})['route_mounted']=True
admin_pages['/'] = {'module':'首页','label':'首页','component':'Dashboard','route_mounted':True}
# These entries are rendered inside a mounted customer detail page rather than <Route>.
agent_detail = (LEGACY / 'apps/admin/src/pages/AgentDetail/index.tsx').read_text()
left_tabs = re.search(r'const leftTabs\s*=\s*\[(.*?)\n  \];',agent_detail,re.S)
for match in re.finditer(r"key: '([^']+)', label: '([^']+)'",left_tabs[1] if left_tabs else ''):
    key,label = match.groups()
    render = re.search(r"leftTab === '"+re.escape(key)+r"' && <([A-Z]\w+)",agent_detail)
    if render:
        admin_pages['/agents/:id/'+key] = {'module':'客户详情内页','label':label,'component':'AgentDetail/'+render[1],'route_mounted':True,'entry_kind':'nested_tab'}
for match in re.finditer(r"key: '([^']+)', label: '([^']+)', children: <([A-Z]\w+)",agent_detail):
    key,label,component = match.groups()
    admin_pages['/agents/:id#'+key] = {'module':'客户详情标签','label':label,'component':'AgentDetail/'+component,'route_mounted':True,'entry_kind':'nested_tab'}
for path, details in admin_pages.items():
    mapped = policy['admin_page_map'].get(path, path.lstrip('/').replace('_','-'))
    present = mapped in resources['admin'] or mapped in {'dashboard','settings'}
    status = 'entry_present_details_require_review' if present else 'entry_missing' if details['route_mounted'] else 'legacy_menu_only_requires_review'
    pages.append({'area':'admin','legacy_path':path,'label':details['label'],'module':details['module'],'legacy_component':details['component'],'legacy_route_mounted':details['route_mounted'],'entry_kind':details.get('entry_kind','route' if details['route_mounted'] else 'menu_only'),'current_resource':mapped if present else None,'status':status,'review':policy.get('page_notes',{}).get('admin:'+path,'')})
client_source = (LEGACY / 'apps/client-desktop/src/router.tsx').read_text()
for line in client_source.splitlines():
    match=re.search(r"path: '([^']+)'",line)
    components=[c for c in re.findall(r'<([A-Z][A-Za-z0-9]+)\s*/>',line) if c!='PageLoading']
    if not match or not components: continue
    path,component = match[1],components[-1]
    if path == '/login': continue
    mapped = policy['client_page_map'].get(path,path)
    present = mapped in resources['client'] or mapped in {'dashboard','settings'}
    pages.append({'area':'client','legacy_path':path,'label':policy.get('client_labels',{}).get(component,component),'legacy_component':component,'current_resource':mapped if present else None,'status':'entry_present_details_require_review' if present else 'entry_missing','review':policy.get('page_notes',{}).get('client:'+path,'')})

legacy_form_fields, legacy_tabs, frontend_hashes = [], [], {}
attribute = r'(?:"[^"\n]*"|\x27[^\x27\n]*\x27|\{(?:[^{}]|\{[^{}]*\})*\})'
for area,directory in [('admin','admin'),('client','client-desktop')]:
    for file in sorted((LEGACY/f'apps/{directory}/src').rglob('*.tsx')):
        source=file.read_text();relative=str(file.relative_to(LEGACY))
        frontend_hashes[relative]=hashlib.sha256(file.read_bytes()).hexdigest()
        # JSX comment blocks do not represent reachable forms; preserve line numbers.
        clean=re.sub(r'\{/\*.*?\*/\}',lambda m:'\n'*m[0].count('\n'),source,flags=re.S)
        for item in re.finditer(r'<Form\.Item\b(.*?)>',clean,re.S):
            name=re.search(r'\bname\s*=\s*('+attribute+')',item[1])
            if not name: continue
            label=re.search(r'\blabel\s*=\s*('+attribute+')',item[1])
            legacy_form_fields.append({'area':area,'source':relative,'line':clean[:item.start()].count('\n')+1,'field_expression':name[1],'label':label[1] if label else '', 'required_rule_in_tag':bool(re.search(r'\brequired\s*:\s*true',item[1])),'status':'source_inventory_requires_behavior_review'})
        for tab in re.finditer(r"\bkey:\s*['\"]([\w-]+)['\"],\s*label:\s*['\"]([^'\"]+)['\"]",clean):
            legacy_tabs.append({'area':area,'source':relative,'line':clean[:tab.start()].count('\n')+1,'key':tab[1],'label':tab[2],'status':'source_inventory_requires_behavior_review'})

report = {'scope':'源码全量枚举；路由候选不代表功能或权限等价，未执行的行为不得标为通过。表单字段和标签为源码候选，动态生成与未挂载组件须结合页面逐项验收。', 'reference_root':reference['reference_root'], 'legacy_source_hashes':{file:hashlib.sha256((LEGACY/file).read_bytes()).hexdigest() for file in sorted(trees)},'legacy_frontend_hashes':frontend_hashes,
          'counts':{'legacy_endpoints':len(endpoints),'legacy_page_entries':len(pages),'legacy_form_field_candidates':len(legacy_form_fields),'legacy_tab_candidates':len(legacy_tabs),'current_controller_route_candidates':len(current),'legacy_route_status':dict(collections.Counter(e['status'] for e in endpoints)),'legacy_page_status':dict(collections.Counter(p['status'] for p in pages))},
          'review_findings':policy['findings'],'current_additions_for_confirmation':policy['additions'],'pages':pages,'legacy_form_fields':legacy_form_fields,'legacy_tabs':legacy_tabs,'endpoints':endpoints}
(ROOT / 'migration/parity-audit.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n')

def table(headers,rows):
    return '<table><thead><tr>'+''.join('<th>'+html.escape(h)+'</th>' for h in headers)+'</tr></thead><tbody>'+''.join('<tr>'+''.join('<td>'+html.escape(str(c) if c is not None and c != '' else '—')+'</td>' for c in row)+'</tr>' for row in rows)+'</tbody></table>'

status_labels = {'implemented_verified':'本次补齐并通过所列测试','partial':'部分迁移','missing_workflow':'业务流程缺失','missing_executor':'执行器缺失','requires_review':'旧实现待甄别','external_validation_pending':'等待外部验收','source_inventory_requires_behavior_review':'源码候选，未验证完整行为','entry_present_details_require_review':'有入口，行为仍需核对','entry_missing':'入口缺失','legacy_menu_only_requires_review':'仅菜单配置，需确认旧功能','route_candidate_requires_behavior_review':'有同路径候选，未验证契约','no_route_match_requires_migration_review':'无同路径候选，需核对重命名或迁移','contract_verified':'完整契约已验证'}
def status(value): return status_labels.get(value,value)
def request_fields(endpoint):
    parts = [p['name']+': '+p['type']+(' = '+p['default'] if p['default'] is not None else '') for p in endpoint['legacy_parameters']]
    parts += [model['model']+' { '+', '.join(f['name']+': '+f['type']+(' = '+f['default'] if f['default'] is not None else '') for f in model['fields'])+' }' for model in endpoint['legacy_request_models']]
    return '\n'.join(parts)

sections = [('已发现的业务差异', table(['模块','状态','差异与处理'],[(f['module'],status(f['status']),f['detail']) for f in policy['findings']])),
            ('新版新增或改变的行为，待确认',table(['功能','处理','说明'],[(a['name'],a['status'],a['detail']) for a in policy['additions']])),
            ('旧页面逐项登记',table(['端','旧页面','原路径或内页','新版入口','核对状态','说明'],[(p['area'],p['label'],p['legacy_path'],p['current_resource'],status(p['status']),p['review']) for p in pages])),
            ('旧表单字段候选',table(['端','原文件与行号','字段表达式','标签','标签中声明必填','状态'],[(f['area'],f"{f['source']}:{f['line']}",f['field_expression'],f['label'],'是' if f['required_rule_in_tag'] else '需结合运行时规则核对',status(f['status'])) for f in legacy_form_fields])),
            ('旧页内标签候选',table(['端','原文件与行号','标识','标签','状态'],[(f['area'],f"{f['source']}:{f['line']}",f['key'],f['label'],status(f['status'])) for f in legacy_tabs])),
            (f'{len(endpoints)} 个旧接口逐项登记',table(['方法','旧接口','源文件与行号','新版候选','核对状态','旧请求字段与用途'],[(e['method'],e['path'],f"{e['source']}:{e['line']}",'; '.join(s['source']+':'+str(s['line']) for s in e['current_sources']),status(e['status']),request_fields(e)+'\n'+(e['legacy_description'] or '') ) for e in endpoints]))]
doc = '''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>新旧项目功能核对</title><style>body{font:14px/1.7 system-ui;margin:24px;color:#17212b}h1,h2{font-weight:500}input{font:inherit;padding:10px;width:min(90%,640px)}table{border-collapse:collapse;width:100%;margin:16px 0}th,td{padding:10px;border:1px solid #dce3e8;text-align:left;vertical-align:top;overflow-wrap:anywhere}th{background:#eff7f4;font-weight:500}section{overflow:auto}nav{display:flex;flex-wrap:wrap;gap:20px}.hint{padding:16px;background:#fff4d7}small{color:#536270}</style><h1>新旧项目功能核对</h1><p class="hint">这是源码核对台账，当前尚未完成全部等价迁移。入口存在、数据库有表或路由匹配，均不能作为业务通过依据。真实运营商联调和旧生产数据对账需独立验收。</p>'''
doc += f"<p>登记旧接口 {len(endpoints)} 个，旧页面及客户详情内页 {len(pages)} 项；完整旧接口契约验证 {sum(e['status']=='contract_verified' for e in endpoints)} 个。其余均保留待核对状态。本次修复的专项测试不等于旧接口全量契约验收。</p><nav>"+''.join(f'<a href="#s{i}">{html.escape(name)}</a>' for i,(name,_) in enumerate(sections))+'</nav><p><label>搜索全部台账 <input id="search" placeholder="输入模块、接口或页面名称"></label></p>'
doc += ''.join(f'<section id="s{i}"><h2>{html.escape(name)}</h2>{body}</section>' for i,(name,body) in enumerate(sections))
doc += '<script>document.querySelector("#search").addEventListener("input",e=>{let q=e.target.value.toLowerCase();document.querySelectorAll("tbody tr").forEach(r=>r.hidden=!r.textContent.toLowerCase().includes(q));});</script></html>'
(ROOT / 'migration/parity-audit.html').write_text(doc)
print(json.dumps(report['counts'],ensure_ascii=False,indent=2))
print('已生成 migration/parity-audit.json 与可搜索的 migration/parity-audit.html。')
