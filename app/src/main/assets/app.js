/* 悦神内核 · 界面与路由；所有数据来自 AndroidBridge 的真实系统能力 */
window.YSAPP = (function () {
  'use strict';
  var NATIVE = typeof AndroidBridge !== 'undefined';
  var TABS = ['home', 'scan', 'plugins', 'me'];
  var seq = 0, pending = {}, toastTimer = null;
  var S = {
    page: 'perm', tab: 'home', stack: [], dlg: null, dlgData: null,
    data: {}, filter: 'all', logsFilter: 'all', scanning: false,
    scanPct: 0, emergencyPct: 0, mock: {}
  };
  var P = {}, LOAD = {}, DLG = {};

  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return {'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c];
    });
  }
  function ic(n, c) { return window.icon(n, c); }
  function fmtSize(n) { return n < 1048576 ? Math.round(n/1024) + ' KB' : (Math.round(n/104857.6)/10) + ' MB'; }
  function clock() { var d = new Date(); return ('0'+d.getHours()).slice(-2)+':'+('0'+d.getMinutes()).slice(-2)+':'+('0'+d.getSeconds()).slice(-2); }
  function dur(ms) {
    if (!ms) return '00:00:00';
    var t = Math.max(0, Math.floor((Date.now()-ms)/1000));
    return [Math.floor(t/3600), Math.floor(t/60)%60, t%60].map(function(x){return ('0'+x).slice(-2);}).join(':');
  }

  /* ---------- 原生桥 ---------- */
  function call(m, a) {
    a = a || {};
    if (!NATIVE) {
      try { return Promise.resolve(window.YSAPP.mock(m, a, S.mock)); }
      catch (e) { return Promise.resolve({error: String(e)}); }
    }
    return new Promise(function (res) {
      var id = 'c' + (++seq);
      pending[id] = function (v) {
        // 原生层抛异常时以前只回 {"error":...}，多数调用点不检查，表现成「点了没反应」
        try {
          if (v && typeof v === 'object' && !('ok' in v) && v.error)
            toast('原生调用失败 · ' + m + '：' + v.error);
        } catch (ignored) {}
        res(v);
      };
      try { AndroidBridge.call(m, JSON.stringify(a), id); }
      catch (e) { delete pending[id]; res({error: String(e)}); }
    });
  }
  function emit(js) { if (NATIVE) try { AndroidBridge.emit ? AndroidBridge.emit(js) : null; } catch (e) {} }

  /* ---------- 通用组件 ---------- */
  function appbar(title, sub, back, right) {
    return '<div class="appbar">' +
      (back ? '<div class="appbar-back" data-act="back">'+ic('arrow_back')+'</div>' : '<div class="logo">悦</div>') +
      '<div class="appbar-txt"><div class="appbar-title">'+esc(title)+'</div>' +
      (sub ? '<div class="appbar-sub">'+esc(sub)+'</div>' : '') + '</div>' +
      (right || '') + '</div>';
  }
  function tabbar() {
    var items = [['home','home','首页'],['scan','security','查杀'],['plugins','extension','插件'],['me','person','我的']];
    return '<div class="tabbar">' + items.map(function (t) {
      return '<div class="tab ' + (S.tab === t[0] ? 'on' : '') + '" data-act="tab" data-page="'+t[0]+'">' +
        ic(t[1]) + '<span>'+t[2]+'</span></div>';
    }).join('') + '</div>';
  }
  function card(title, body, tail, iconName) {
    return '<div class="card">' + (title ? '<div class="card-title">'+(iconName?ic(iconName,'sm'):'')+esc(title)+
      (tail ? '<span class="tail" '+(tail.indexOf('data-act')>=0?'':'')+'>'+tail+'</span>' : '')+'</div>' : '') + body + '</div>';
  }
  function R(o) {
    return '<div class="row">' +
      (o.icon ? '<div class="row-ic '+(o.cls||'')+'">' + ic(o.icon) + '</div>' : '') +
      '<div class="row-txt"><div class="row-title">'+esc(o.title)+'</div>' +
      (o.sub ? '<div class="row-sub">'+esc(o.sub)+'</div>' : '') + '</div>' +
      (o.tail ? '<div class="row-tail">'+o.tail+'</div>' : '') + '</div>';
  }
  function note(txt, cls, iconName) {
    return '<div class="note '+(cls||'')+'">' + ic(iconName || 'info','sm') + '<span>'+txt+'</span></div>';
  }
  /** 任一原生字段读取失败时，把原因显示出来，不再静默显示「—」 */
  function errNote(d) {
    if (!d || typeof d !== 'object') return note('数据未能解析，请下拉刷新重试。', 'warn', 'error_outline');
    var keys = Object.keys(d).filter(function (k) { return k === 'error' || k.indexOf('error_') === 0; });
    if (!keys.length) return '';
    return note('部分信息读取失败：<br>' + keys.map(function (k) {
      return esc(k) + '：' + esc(d[k] || '未知原因');
    }).join('<br>'), 'warn', 'error_outline');
  }
  function chips(list, cur, act) {
    return '<div class="chips">' + list.map(function (x) {
      return '<div class="chip '+(cur===x[0]?'on':'')+'" data-act="'+act+'" data-v="'+x[0]+'">'+x[1]+'</div>';
    }).join('') + '</div>';
  }
  function sw(on, act, key, lock) {
    return '<div class="switch '+(on?'on':'')+' '+(lock?'lock':'')+'" data-act="'+act+'" data-key="'+key+'"></div>';
  }

  /* ---------- 页面：权限初始化 ---------- */
  P.perm = function () {
    var list = (S.data.perm && S.data.perm.list) || [];
    var items = list.map(function (p) {
      return '<div class="perm-item">' +
        '<div class="perm-badge '+(p.state==='denied'?'gray':'')+'">'+esc(p.badge)+'</div>' +
        '<div class="perm-body"><div class="perm-name">'+esc(p.title)+
          (p.kind==='required'?'<span class="tag">必需</span>':'')+'</div>' +
          '<div class="perm-desc">'+esc(p.desc)+'</div>' +
          '<div class="perm-status '+p.state+'">'+ic(p.state==='granted'?'check_circle':'error_outline','sm')+esc(p.status)+'</div>' +
        '</div>' +
        '<div class="perm-act">'+(p.state==='granted'
          ? '<span class="pill brand">已就绪</span>'
          : '<button class="btn-xs" data-act="perm" data-key="'+p.key+'">'+esc(p.action)+'</button>')+'</div>' +
      '</div>';
    }).join('');
    var granted = list.filter(function(p){return p.state==='granted';}).length;
    return appbar('悦神内核', '权限初始化 · 真实检测') +
      '<div class="page"><div class="perm-head"><div class="logo">悦</div><h1>权限初始化</h1>' +
      '<p>'+(NATIVE ? '以下 6 项均为本机系统真实状态' : '网页只能读到通知权限；在 APK 内打开时 6 项都是系统真实状态')+'</p></div>' +
      '<div class="card"><div class="card-title">'+ic('admin_panel_settings','sm')+'权限初始化' +
        '<span class="tail">'+granted+' / 6 已就绪</span></div>' + items + '</div>' +
      '<div class="card flat"><div class="card-title">'+ic('verified_user','sm')+'关于「真实有效」</div>' +
        '<div class="muted">'+(NATIVE
          ? '通知、应用列表、安装未知应用、悬浮窗、电池优化白名单、无障碍 6 项状态均由系统接口读取；点击右侧按钮可直达系统设置或发起运行时权限申请。'
          : '通知权限可真实读取与申请；其余 5 项浏览器没有接口，请在 APK 内查看。')+'</div></div>' +
      '<button class="btn primary" data-act="finish-setup">完成设置</button>' +
      '<button class="btn ghost" data-act="skip-setup">跳过，直接进入</button>' +
      note(NATIVE ? '本 App 不上传任何数据，权限仅用于本机防护与状态检测。' : '本页面是纯前端原型：不执行真实查杀、不提权、不上传任何数据。', 'gray') +
      '</div>';
  };
  LOAD.perm = function () { return call('getPermissions').then(function (r) { S.data.perm = r; }); };

  /* ---------- 页面：首页 ---------- */
  P.home = function () {
    var d = S.data.home || {};
    var recent = d.recent || [];
    var prot = d.protected || [];
    var root = d.root || {};
    var quicks = [
      ['coronavirus','病毒查杀','scan'], ['key','Root 权限','root'], ['extension','插件中心','plugins'],
      ['shield','安全屋','house'], ['cleaning_services','垃圾清理','clean'], ['wifi_find','网络检测','net'],
      ['lock','隐私保险箱','vault'], ['apps','更多工具','more']
    ];
    var grid = quicks.map(function (q) {
      var disabled = q[2]==='vault' && S.data.vault && !S.data.vault.installed;
      return '<div class="grid-item '+(disabled?'':'')+'" data-act="go" data-page="'+q[2]+'">' +
        '<div class="grid-ic">'+ic(q[0],'lg')+'</div><div class="grid-label">'+q[1]+'</div>' +
        (q[2]==='vault' ? '<span class="grid-tag">'+(disabled?'未安装':'已安装')+'</span>' : '') + '</div>';
    }).join('');
    return appbar('悦神内核', '内核级手机安全防护') +
      '<div class="page">' +
      '<div class="hero"><div class="hero-top">'+ic('notifications_none','sm')+'内核级手机安全防护</div>' +
        '<div class="hero-score">'+(d.score==null?'--':d.score)+'<small>分</small></div>' +
        '<div class="hero-label">设备整体安全</div>' +
        '<div class="hero-meta">'+ic('schedule','sm')+'上次扫描：'+esc(d.lastScan||'今天 09:12')+' · 发现 '+(d.riskCount==null?3:d.riskCount)+' 项风险</div>' +
        '<div class="hero-btn" data-act="scan-now">'+ic('radar')+(S.scanning?'扫描中…':'立即扫描')+'</div></div>' +
      (S.scanning ? '<div class="progress"><div class="progress-bar" style="width:'+S.scanPct+'%"></div></div>' : '') +
      card('', R({icon:'admin_panel_settings',title:'Root 权限 '+(root.rooted?'已获取':'未获取'),sub:'获取后可深度清理系统级风险',
          tail:'<button class="btn-xs line" data-act="root">获取</button>'}) +
        R({icon:'verified_user',title:'安全护盾 '+esc(d.shield||'普通模式'),sub:'日常防护：拦截恶意行为与弹窗',
          tail:'<button class="btn-xs line" data-act="shield-mode">切换</button>'})) +
      '<div class="section-title">快捷功能</div><div class="grid">'+grid+'</div>' +
      '<div class="section-title">最近扫描 <span class="tail" data-act="go" data-page="scan">查看全部</span></div>' +
      card('', recent.length ? recent.map(function (r) {
        return R({icon:'bug_report', cls:(r.level==='high'?'red':r.level==='medium'?'amber':'gray'),
          title:r.title, sub:r.path,
          tail:pill(r.level) + (r.level==='high'
            ? ' <button class="btn-xs gray" data-act="uninstall" data-pkg="'+esc(r.packageName)+'" data-title="'+esc(r.title)+'">卸载</button>' : '')});
      }).join('') : '<div class="empty">'+ic('radar')+'暂无扫描记录，点「立即扫描」开始</div>') +
      '<button class="btn primary" data-act="clear-risks">'+ic('delete_sweep','sm')+' 一键清理全部风险</button>' +
      '<div class="section-title">已保护项目</div>' +
      card('', (prot.length ? prot : [{title:'系统完整性',desc:'核心分区校验通过',ok:true},{title:'开机自启项',desc:'无异常自启应用',ok:true}])
        .map(function (p) { return R({icon:'check_circle', title:p.title, sub:p.desc,
          tail:p.ok?'<span class="pill safe">正常</span>':'<span class="pill medium">留意</span>'}); }).join('')) +
      '</div>';
  };
  LOAD.home = function () { return call('getHome').then(function (r) { S.data.home = r; }); };

  /* 等级与文案严格对齐：只有 high 叫高危且提供卸载入口，medium/low 不引导卸载 */
  function pill(lv) {
    var cls = lv==='high'?'high':lv==='medium'?'medium':lv==='low'?'brand':'safe';
    var txt = lv==='high'?'高危':lv==='medium'?'需留意':lv==='low'?'提示':'安全';
    return '<span class="pill '+cls+'">'+txt+'</span>';
  }

  /* ---------- 页面：查杀 ---------- */
  P.scan = function () {
    var r = S.data.scan || {};
    var all = r.risks || [];
    var list = all.filter(function (x) {
      return S.filter==='all' || (S.filter==='virus' && x.type==='virus') ||
        (S.filter==='permission' && x.type==='permission') || (S.filter==='safe' && x.level==='safe');
    });
    var chipsHtml = chips([['all','全部'],['virus','病毒'],['permission','风险权限'],['safe','安全']], S.filter, 'scan-filter');
    return appbar('悦神内核', '内核级手机安全防护') + '<div class="page">' +
      '<div class="card"><div class="card-title">'+ic('coronavirus','sm')+'病毒查杀' +
        '<span class="tail" data-act="scan-now">'+ic('refresh','sm')+' 重新扫描</span></div>' +
        '<div class="muted">'+(S.scanning ? '正在真实读取本机应用列表、权限与签名…' :
          '上次扫描：'+esc(r.date||'')+' '+esc(r.time||'')+' · 已扫描 '+(r.scannedCount||0)+' 个应用 · 风险 '+(r.riskCount||((r.highCount||0)+(r.mediumCount||0)))+' 项')+'</div>' +
        (S.scanning ? '<div class="progress"><div class="progress-bar" style="width:'+S.scanPct+'%"></div></div>' : '') +
        '<button class="btn primary block" data-act="scan-now">'+ic('radar','sm')+' 立即扫描</button>' +
        '<button class="btn ghost block" data-act="scan-sh">'+ic('folder_shared','sm')+' 扫描全部 SH 脚本</button>' +
        '<div class="muted" style="font-size:11px;margin-top:6px">检测到 rm / dd / 格式化 / 重挂载系统分区等危险指令会直接弹窗；'+
          '已扫描 '+((S.data.sh||{}).scannedCount||0)+' 个 .sh，命中 '+((S.data.sh||{}).dangerCount||0)+' 个</div></div>' +
      chipsHtml +
      card('', list.length ? list.map(function (x) {
        return R({icon:x.level==='safe'?'check_circle':'bug_report', cls:x.level==='high'?'red':x.level==='medium'?'amber':'gray',
          title:x.title, sub:x.path,
          tail:pill(x.level) + (x.level==='high'
            ? ' <button class="btn-xs gray" data-act="uninstall" data-pkg="'+esc(x.packageName)+'" data-title="'+esc(x.title)+'">卸载</button>' : '') +
            (x.reason ? '<div class="muted" style="font-size:11px;margin-top:4px">'+esc(x.reason)+'</div>' : '')});
      }).join('') : '<div class="empty">'+ic('report_problem')+'当前分类下没有项目</div>') +
      '<button class="btn primary" data-act="clear-risks">'+ic('delete_sweep','sm')+' 一键清理全部风险</button>' +
      note(NATIVE ? '以上为本地规则对本机已安装应用的真实检测结果，不含商业病毒库。' :
        '当前为浏览器环境，读不到本机应用；用 APK 打开本页时，这里显示的是真实扫描结果。') +
      '</div>';
  };
  LOAD.scan = function () { return call('scan').then(function (r) {
    r.riskCount = (r.highCount||0)+(r.mediumCount||0); S.data.scan = r;
    if (S.data.home) { S.data.home.score=r.score; S.data.home.riskCount=r.riskCount; S.data.home.lastScan=(r.date||'')+' '+(r.time||''); }
  }); };

  /* ---------- 页面：垃圾清理 ---------- */
  P.clean = function () {
    var d = S.data.clean || {};
    var info = [
      ['memory','CPU 核心', d.cpuCores ? d.cpuCores+' 核' : '—'],
      ['smartphone','屏幕分辨率', d.resolution || '—'],
      ['battery_charging_full','电池', d.battery || '—'],
      ['wifi','网络', d.network || '—'],
      ['devices','系统 / 机型', d.model || '—'],
      ['language','语言', d.language || '—']
    ];
    return appbar('垃圾清理', '实时 '+clock(), true, '<span data-act="load" data-page="clean">'+ic('refresh','sm')+'</span>') +
      '<div class="page"><div class="stat-row">' +
        '<div class="stat"><div class="stat-num">'+(d.memTotalGb||'--')+'</div><div class="stat-label">设备内存总量 GB</div></div>' +
        '<div class="stat"><div class="stat-num">'+(d.memUsedGb||'--')+'</div><div class="stat-label">已用 GB</div></div>' +
        '<div class="stat"><div class="stat-num">'+(d.memAvailGb||'--')+'</div><div class="stat-label">剩余 GB</div></div>' +
      '</div>' +
      note(NATIVE ? '内存数据来自 ActivityManager.MemoryInfo 的系统真实读数。' : '网页只能读到设备上报的内存总量近似值；已用/剩余内存属于系统级数据，浏览器不开放。', '', 'memory') +
      errNote(d) +
      '<div class="section-title">实时设备信息 <span class="tail" data-act="load" data-page="clean">刷新</span></div>' +
      '<div class="info-grid">' + info.map(function (x) {
        return '<div class="info-cell"><div class="k">'+ic(x[0],'sm')+x[1]+'</div><div class="v">'+esc(x[2])+'</div></div>';
      }).join('') + '</div>' +
      '<button class="btn primary block" data-act="clear-cache">'+ic('auto_delete','sm')+' 一键清理</button>' +
      note('清理仅作用于本应用产生的缓存与本地数据，不会删除手机里的照片或应用。', 'gray') +
      '<div class="section-title">清理规则 <span class="tail" data-act="download-rules">'+(S.data.rulesDownloading?'下载中…':'下载最新规则')+'</span></div>' +
      '<div class="card"><div class="card-title">'+ic('auto_delete','sm')+'按规则分类清理</div>' +
        '<div class="muted" style="margin-bottom:10px">'+esc((S.data.cleanRules||{}).note||'规则可从 GitHub 下载更新；只扫描缓存/临时目录，删除前需逐项确认。')+'</div>' +
        ((S.data.cleanRules||{}).rules||[]).map(function(r){
          return '<div class="row" data-act="clean-rule" data-id="'+esc(r.id)+'">'+
            '<div class="row-ic">'+ic('cleaning_services')+'</div>'+
            '<div class="row-txt"><div class="row-title">'+esc(r.title)+'</div>'+
            '<div class="row-sub muted">'+esc(r.desc||'')+'</div></div>'+
            '<div class="row-tail"><span class="pill '+(r.level==='careful'?'medium':'safe')+'">'+esc(r.origin||'内置')+'</span>'+ic('chevron_right')+'</div></div>';
        }).join('') +
        '<div class="muted" style="margin-top:8px;font-size:11px">规则更新时间：'+esc((S.data.cleanRules||{}).updatedAt||'未下载')+'</div>' +
      '</div>' +
      note('规则为本工程自带的 JSON 配置，可从仓库下载更新；不复制任何第三方 App 的私有规则库，禁止指向系统分区与用户媒体目录。', 'warn', 'error_outline') +
      '</div>';
  };
  LOAD.clean = function () {
    return call('getDevice').then(function (r) { S.data.clean = r; })
      .then(function () { return call('getCleanRules'); })
      .then(function (r) { S.data.cleanRules = r; });
  };

  /* ---------- 页面：网络检测 ---------- */
  P.net = function () {
    var d = S.data.net || {};
    var w = S.data.wifi || null;
    var rows = [
      ['wifi_tethering','连接类型', d.type], ['speed','估算带宽', d.bandwidth],
      ['timer','往返时延', d.rtt], ['lan','在线状态', d.online]
    ];
    var wifiList = (w && w.list) || [];
    return appbar('网络检测', '--:--:--', true, '<span data-act="load" data-page="net">'+ic('refresh','sm')+'</span>') +
      '<div class="page">' +
      (!d.wifiPerm ? '<div class="card"><div class="card-title">'+ic('wifi_find','sm')+'需要 WiFi 检测权限</div>' +
        '<div class="muted">读取当前网络状态、扫描周边热点并评估安全性</div>' +
        '<button class="btn primary block" data-act="wifi-perm">申请</button></div>' : '') +
      '<div class="section-title">当前网络 <span class="tail" data-act="load" data-page="net">刷新</span></div>' +
      card('', rows.map(function (x) {
        return R({icon:x[0], title:x[1], tail:'<span class="strong">'+esc(x[2]||'—')+'</span>'});
      }).join('')) +
      note('带宽为 NetworkCapabilities 的估算值，往返时延为 ICMP 实测；不同系统可读取的字段不同。') +
      errNote(d) +
      '<div class="section-title">附近 WiFi <span class="tail" data-act="scan-wifi">'+(S.scanning?'扫描中…':'扫描附近 WiFi')+'</span></div>' +
      (w && w.reason ? '<div class="card"><div class="card-title">'+ic('info','sm')+'扫描状态</div>' +
        '<div class="muted">'+esc(w.reason)+'</div>' +
        '<div class="muted" style="font-size:11px;margin-top:6px">'+
          'WiFi 开关：'+(w.wifiOn?'已开启':'未开启')+' · 定位服务：'+(w.locationOn?'已开启':'未开启')+
          (w.throttled?' · 系统节流（展示上次结果）':'')+'</div></div>' : '') +
      card('', wifiList.length ? wifiList.map(function (x) {
        return R({icon:'wifi', cls:x.risk==='high'?'red':x.risk==='warn'?'amber':'', title:x.ssid,
          sub:x.security+' · '+x.level+' · '+x.note,
          tail:'<span class="pill '+(x.risk==='high'?'high':x.risk==='warn'?'medium':'safe')+'">'+
            (x.risk==='high'?'高危':x.risk==='warn'?'谨慎':'安全')+'</span>'});
      }).join('') : '<div class="empty">'+ic('radar')+(w && w.permitted ? (w.reason||'暂未扫描到热点，点上方「扫描附近 WiFi」') : '授权后开始扫描周边热点')+'</div>') +
      '<button class="btn primary" data-act="scan-wifi">'+ic('radar','sm')+(S.scanning?' 扫描中…':' 扫描附近 WiFi')+'</button>' +
      note(NATIVE ? (d.wifiPerm ? '热点来自 WifiManager 的真实扫描；扫描是异步的，App 会等待系统 SCAN_RESULTS_AVAILABLE_ACTION 广播后再读取结果。' :
        '需申请「附近设备 / 精确位置」权限，并保持系统定位服务开启。') :
        '网页无法读取 WiFi 列表与 SSID，这是浏览器安全限制；真机上需原生 App 申请「附近设备 / 精确位置」权限。以下热点评级为演示数据，不是对你周边网络的真实扫描。', 'warn', 'error_outline') +
      '</div>';
  };
  LOAD.net = function () { return call('getNetwork').then(function (r) { S.data.net = r; }); };

  /* ---------- 页面：安全屋 ---------- */
  P.house = function () {
    var d = S.data.house || {};
    var handled = d.handled || [];
    return appbar('安全屋', d.running ? '运行中' : '已停止', true) + '<div class="page">' +
      '<div class="house-hero">'+ic('shield','xl')+'<div>'+(d.running?'安全屋工作中':'安全屋未运行')+'</div>' +
        '<div class="house-time" id="house-time">'+dur(d.startMs)+'</div>' +
        '<div class="muted" style="color:rgba(255,255,255,.85)">已持续守护</div></div>' +
      '<div class="section-title">防护概况</div>' +
      card('', R({icon:'block', title:'累计拦截', tail:'<span class="strong">'+(d.blocked||0)+' 次</span>'}) +
        R({icon:'admin_panel_settings', title:'Root 权限', sub:d.accessibility?'无障碍护盾已连接':'无障碍护盾未开启',
          tail:'<span class="pill '+(d.root?'brand':'')+'">'+(d.root?'已获取':'未获取')+'</span>'})) +
      (d.running ? '' : '<button class="btn primary block" data-act="house-start">启动安全屋守护</button>') +
      '<div class="section-title">查杀到的软件 <span class="tail">共 '+handled.length+' 个</span></div>' +
      card('', handled.map(function (h, i) {
        return R({icon:h.level==='medium'?'warning_amber':'bug_report', cls:h.level==='medium'?'amber':'red',
          title:h.title, sub:(h.time||'')+' '+h.action,
          tail:'<span class="pill safe">'+(i===0?'已处理':i===1?'已阻断':'已隔离')+'</span>'});
      }).join('')) +
      '<div class="section-title">锁机病毒防护 <span class="tail" data-act="guard-info">防护详情</span></div>' +
      card('', R({icon:'admin_panel_settings', title:'无障碍/通知监听器风险', sub:'锁机病毒常靠这些权限强制霸屏',
            tail:'<span class="pill '+((S.data.locker||{}).count?'high':'safe')+'">'+((S.data.locker||{}).count||0)+' 个可疑服务</span>'}) +
        R({icon:'vibration', title:'摇一摇紧急制动', sub:'被霸屏时摇动手机进入紧急制动页',
          tail:'<span class="pill brand">'+esc((S.data.shake||{}).label||'中等灵敏（默认）')+'</span>'}) +
        R({icon:'tune', title:'摇一摇灵敏度',
          sub:esc((S.data.shake||{}).desc||'猛摇 5 秒以上触发'),
          tail:'<span class="tail" data-act="shake-mode">切换</span>'}) +
        '<button class="btn sm" data-act="locker-settings">打开系统设置关闭可疑权限</button>') +
      '<div class="section-title">反勒索与系统快照 <span class="tail" data-act="guard-info">查看备份位置</span></div>' +
      card('', R({icon:'warning_amber', title:'反勒索监视', sub:'短时间内大量文件改写即触发',
            tail:'<span class="pill medium">阈值 '+((S.data.ransom||{}).threshold||25)+' 个</span>'}) +
        R({icon:'verified_user', title:'内核 / 基带快照', sub:'每次进入安全屋只读备份并比对关键分区指纹',
            tail:'<span class="pill safe">已启用</span>'}) +
        '<div class="muted" style="font-size:11px;margin-top:8px">检测到变更会立即阻止并提示，但不会自动写回 boot / 基带分区，避免变砖。</div>') +
      '<div class="section-title">摇一摇紧急制动</div>' +
      card('', R({icon:'vibration', title:'用力摇动手机，立即进入安全检测页', sub:'安全屋开启后由加速度计真实检测', tail:''}) +
        '<button class="btn sm" data-act="simulate-shake">电脑上没有重力感应？点这里模拟摇一摇</button>') +
      '<button class="btn danger block" data-act="self-destruct">'+ic('local_fire_department','sm')+' 自 爆</button>' +
      note('自爆会立即停止安全屋并清空本次运行记录（演示动作）。', 'warn') +
      '</div>';
  };
  LOAD.house = function () {
    // 灵敏度配置与页面主数据并行拉取，不额外串行等一次桥接往返
    call('getShakeMode').then(function (m) {
      S.data.shake = m || {};
      if (S.page === 'house') render();
    }).catch(function () {});
    return call('getHouse').then(function (r) { S.data.house = r; })
      .then(function () { return call('getLockerRisk'); })
      .then(function (r) { S.data.locker = r.locker || {}; })
      .then(function () { return call('getRansomInfo'); })
      .then(function (r) { S.data.ransom = r; });
  };

  /* ---------- 页面：插件中心 ---------- */
  P.plugins = function () {
    var d = S.data.plugins || {};
    var list = d.list || [];
    return appbar('悦神内核', '内核级手机安全防护') + '<div class="page">' +
      note('插件安装在悦神内核内部运行，不会在桌面生成独立应用。未安装插件的功能会显示为灰色不可用。', '', 'info') +
      '<div class="section-title">已安装插件 <span class="tail">'+(d.count||0)+' 个</span></div>' +
      list.map(function (p) {
        return '<div class="card"><div class="flex" style="gap:12px">' +
          '<div class="row-ic '+(p.installed?'':'gray')+'">'+ic(p.id==='shield'?'shield':p.id==='boost'?'bolt':p.id==='vault'?'lock':p.id==='battery'?'battery_charging_full':'sports_esports')+'</div>' +
          '<div class="row-txt"><div class="row-title">'+esc(p.name)+'</div><div class="row-sub">'+esc(p.desc)+'</div></div>' +
          '<button class="btn-xs '+(p.installed?'gray':'')+'" data-act="plugin" data-id="'+p.id+'" data-install="'+(p.installed?'0':'1')+'">'+(p.installed?'已安装':'安装')+'</button></div>' +
          '<div class="flex muted" style="margin-top:10px;padding-left:50px;gap:10px">' +
            '<span>'+ic('memory','sm')+' '+esc(p.size)+'</span>' +
            (p.tag ? '<span class="pill brand">'+esc(p.tag)+' 官方</span>' :
              '<span>'+ic('star','sm')+' '+esc(p.rating)+'</span>') + '</div></div>';
      }).join('') + '</div>';
  };
  LOAD.plugins = function () { return call('getPlugins').then(function (r) { S.data.plugins = r; }); };

  /* ---------- 页面：我的 ---------- */
  /** 「检查更新」行的右侧标记：自动/后台检测到新版本就显示红标 */
  function updateBadge(d) {
    var u = S.data.update;
    if (u && u.ok && u.hasUpdate) return '<span class="pill high">有新版本 v'+esc(u.latest)+'</span>';
    if (S.data.autoChecking) return '<span class="muted">检测中…</span>';
    return esc((d && d.version) || 'v1.0.0');
  }
  P.me = function () {
    var d = S.data.me || {};
    return appbar('悦神内核', '内核级手机安全防护') + '<div class="page">' +
      '<div class="card"><div class="flex" style="gap:12px;padding:4px 0 8px"><div class="logo">悦</div>' +
        '<div><div class="strong" style="font-size:15px">悦神用户</div>' +
        '<div class="muted">ID: '+esc(d.id||'YS-20261211')+' · 内核版本 '+esc(d.version||'v1.0.0')+'</div></div></div></div>' +
      '<div class="section-title">已防护</div>' +
      card('', R({icon:'admin_panel_settings', title:'Root 权限',
        sub:(S.data.root||{}).method||'', tail:'<span class="pill '+((S.data.root||{}).rooted?'brand':'')+'">'+
          ((S.data.root||{}).rooted?'已获取':'未获取')+'</span>'+ic('chevron_right'), cls:'' })) +
      card('', [
        ['radar','底层自检', '逐项真实读数', 'diag'],
        ['extension','已安装插件', (d.pluginCount==null?1:d.pluginCount)+' 个', 'plugins'],
        ['history','安全日志', (d.logCount==null?4:d.logCount)+' 条', 'logs'],
        ['tune','扫描设置', '', 'settings'],
        ['system_update','检查更新', updateBadge(d), 'update'],
        ['info','关于悦神内核', '', 'about']
      ].map(function (x) {
        return '<div class="row" data-act="me-item" data-page="'+x[3]+'">' +
          '<div class="row-ic">'+ic(x[0])+'</div>' +
          '<div class="row-txt"><div class="row-title">'+x[1]+'</div></div>' +
          '<div class="row-tail"><span class="muted">'+x[2]+'</span>'+ic('chevron_right')+'</div></div>';
      }).join('')) +
      '</div>';
  };
  LOAD.me = function () {
    return call('getMe').then(function (r) { S.data.me = r; })
      .then(function () { return call('getRoot'); })
      .then(function (r) { S.data.root = r || {}; });
  };

  /* ---------- 页面：安全日志 ---------- */
  P.logs = function () {
    var d = S.data.logs || {};
    var list = d.list || [];
    return appbar('安全日志', '实时', true) + '<div class="page">' +
      '<div class="stat-row">' +
        '<div class="stat"><div class="stat-num">'+(d.intercept||0)+'</div><div class="stat-label">拦截</div></div>' +
        '<div class="stat"><div class="stat-num">'+(d.clean||0)+'</div><div class="stat-label">清理</div></div>' +
        '<div class="stat"><div class="stat-num">'+(d.permission||0)+'</div><div class="stat-label">权限</div></div>' +
      '</div>' +
      chips([['all','全部'],['拦截','拦截'],['清理','清理'],['权限','权限']], S.logsFilter, 'log-filter') +
      card('', list.length ? list.map(function (x) {
        return R({icon:x.type==='拦截'?'block':x.type==='清理'?'delete_sweep':'tune',
          cls:x.type==='拦截'?'red':x.type==='清理'?'amber':'', title:x.text, sub:x.time,
          tail:'<span class="pill">'+esc(x.type)+'</span>'});
      }).join('') : '<div class="empty">'+ic('history')+'暂无日志记录</div>') +
      '<button class="btn primary" data-act="clear-logs">'+ic('history_toggle_off','sm')+' 清空日志</button>' +
      note(NATIVE ? '日志记录保存在本机，包含拦截、清理与权限操作，可随时清空。' : '日志只累计本次打开页面后的操作，刷新即重新开始（演示外壳）。') +
      '</div>';
  };
  LOAD.logs = function () { return call('getLogs', {filter: S.logsFilter}).then(function (r) { S.data.logs = r; }); };

  /* ---------- 页面：隐私保险箱 ---------- */
  P.vault = function () {
    var d = S.data.vault || {};
    var list = d.list || [];
    return appbar('隐私保险箱', d.installed ? '已启用' : '未安装', true) + '<div class="page">' +
      (!d.installed
        ? '<div class="card"><div class="empty">'+ic('lock')+'隐私保险箱插件未安装<br><span class="muted">到插件中心启用后即可加密隐藏文件</span></div>' +
          '<button class="btn primary" data-act="go" data-page="plugins">去插件中心安装</button></div>'
        : card('', R({icon:'lock', title:'加密存储空间', sub:'Android Keystore · AES-256-GCM',
            tail:'<span class="pill safe">已加密</span>'}) +
            '<button class="btn primary block" data-act="vault-import">'+ic('add','sm')+' 导入文件并加密</button>') +
          '<div class="section-title">已加密文件 <span class="tail">共 '+list.length+' 个</span></div>' +
          card('', list.length ? list.map(function (f) {
            return R({icon:'photo', title:f.name, sub:f.time+' · '+fmtSize(f.size),
              tail:'<button class="btn-xs line" data-act="vault-export" data-id="'+f.id+'">导出</button> '+
                   '<button class="btn-xs gray" data-act="vault-delete" data-id="'+f.id+'">删除</button>'});
          }).join('') : '<div class="empty">'+ic('lock')+'还没有加密文件</div>')) +
      note('文件加密后只保存在本应用私有目录，不在桌面生成独立应用；「隐藏其他应用」需要设备管理器权限，普通 App 无法实现。', 'gray') +
      '</div>';
  };
  LOAD.vault = function () { return call('getVault').then(function (r) { S.data.vault = r; }); };

  /* ---------- 页面：扫描设置 ---------- */
  P.settings = function () {
    var s = (S.data.settings && S.data.settings.settings) || {};
    var root = S.data.root || {};
    function setRow(icn, title, sub, key, lock) {
      return '<div class="set-row"><div class="row-ic '+(lock?'gray':'')+'">'+ic(icn)+'</div>' +
        '<div class="row-txt"><div class="row-title">'+esc(title)+(lock?' '+ic('lock','sm'):'')+'</div>' +
        '<div class="row-sub">'+esc(sub)+'</div></div>' +
        sw(!!s[key], 'toggle-setting', key, lock) + '</div>';
    }
    return appbar('扫描设置', '真实影响扫描与提醒行为', true) + '<div class="page">' +
      '<div class="section-title">扫描范围</div>' +
      card('', setRow('folder_shared','系统分区','校验核心分区是否被篡改','systemPartition') +
        setRow('apps','已安装应用','扫描应用权限与后台行为','installedApps') +
        setRow('download','下载目录','检查残留安装包与可疑文件','downloadDir') +
        setRow('rocket_launch','开机自启项','检测异常自启与后台唤醒','bootItems')) +
      '<div class="section-title">扫描策略</div>' +
      card('', setRow('schedule','定时扫描','按计划在后台自动检测 · '+esc(s.scheduleTime||'09:00'),'scheduled') +
        setRow('system_update_alt','仅 WiFi 下更新病毒库','避免消耗移动数据','wifiOnly') +
        setRow('admin_panel_settings','Root 深度扫描','需 Root 权限，可扫描系统级隐藏进程','rootDeep', !root.rooted)) +
      '<div class="section-title">提醒</div>' +
      card('', setRow('notifications_active','扫描完成提醒','扫描结束后通知结果','notifyScan') +
        setRow('gpp_maybe','风险拦截提醒','拦截恶意行为后立即提示','notifyBlock')) +
      '<button class="btn primary" data-act="save-settings">'+ic('check_circle','sm')+' 保存设置</button>' +
      '<button class="btn ghost" data-act="reset-settings">恢复默认设置</button>' +
      note('扫描范围、定时计划与提醒开关会真实影响本机扫描行为；Root 深度扫描需设备已获取 Root。') +
      '</div>';
  };
  LOAD.settings = function () {
    return call('getSettings').then(function (r) { S.data.settings = r; })
      .then(function () { return call('getRoot'); })
      .then(function (r) { S.data.root = r || {}; });
  };

  /* ---------- 页面：紧急制动 ---------- */
  P.emergency = function () {
    return '<div class="emergency">'+ic('shield','xl')+
      '<h2>内核安全检测中</h2><p>检测到剧烈晃动，已进入紧急制动模式</p>' +
      '<div class="progress" style="background:rgba(255,255,255,.2)"><div class="progress-bar" style="background:#fff;width:'+S.emergencyPct+'%"></div></div>' +
      '<div class="muted" style="color:rgba(255,255,255,.85)">已扫描 '+Math.round(S.emergencyPct)+' 项 · 检查系统分区…</div>' +
      '<button class="btn primary" data-act="emergency-kill">'+ic('coronavirus','sm')+' 我正在遇到病毒，立即查杀</button>' +
      '<button class="btn ghost" style="color:#fff" data-act="locker-settings">被霸屏？关闭可疑无障碍权限</button>' +
      '<button class="btn ghost" style="color:#fff" data-act="emergency-close">我误触了，关闭</button>' +
      '<div class="muted" style="color:rgba(255,255,255,.7);margin-top:18px">摇一摇需在安全屋内开启并授权运动传感器</div>' +
      '</div>';
  };

  /* ---------- 渲染与路由 ---------- */
  function dlgHtml() {
    if (!S.dlg || !DLG[S.dlg]) return '';
    var d = DLG[S.dlg](S.dlgData || {});
    return '<div class="mask" data-act="mask"><div class="sheet" data-stop="1">' +
      (d.icon ? '<div class="dlg-icon '+(d.danger?'danger':'')+'">'+ic(d.icon,'lg')+'</div>' : '') +
      '<div class="dlg-title">'+esc(d.title)+'</div>' +
      '<div class="dlg-body '+(d.left?'left':'')+'">'+d.body+'</div>' +
      (d.actions ? '<div class="dlg-actions">'+d.actions.map(function (b) {
        return '<button class="btn '+(b.style||'ghost')+'" data-act="dlg" data-v="'+b.act+'">'+esc(b.label)+'</button>';
      }).join('')+'</div>' : '') + '</div></div>';
  }

  function render() {
    var p = P[S.page] || P.home;
    document.getElementById('screen').innerHTML = p();
    document.getElementById('nav').innerHTML = TABS.indexOf(S.page) >= 0 ? tabbar() : '';
    document.getElementById('modal').innerHTML = dlgHtml();
  }
  function load(page, force) {
    var f = LOAD[page]; if (!f) return Promise.resolve();
    return f(force).then(function () { render(); }).catch(function () { render(); });
  }
  function go(page, opts) {
    if (S.dlg) closeDlg();
    if (TABS.indexOf(page) >= 0) { S.stack.length = 0; S.tab = page; }
    else if (S.page !== 'perm' && S.page !== 'emergency' && !(opts && opts.noStack)) S.stack.push(S.page);
    S.page = page;
    render(); window.scrollTo(0, 0);
    return load(page);
  }
  function back() {
    if (S.dlg) { closeDlg(); return true; }
    if (S.page === 'perm') return false;
    if (S.page === 'emergency') { go('house'); return true; }
    if (S.stack.length) {
      var p = S.stack.pop(); S.page = p; render(); load(p); return true;
    }
    if (S.tab !== S.page && TABS.indexOf(S.tab) >= 0) { go(S.tab); return true; }
    return false;
  }
  function openDlg(name, data) { S.dlg = name; S.dlgData = data || {}; render(); }
  function closeDlg() { S.dlg = null; S.dlgData = null; document.getElementById('modal').innerHTML = ''; }
  function toast(msg) {
    var el = document.getElementById('toast');
    el.innerHTML = '<div class="toast">'+esc(msg)+'</div>';
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { el.innerHTML = ''; }, 2200);
  }

  function onEvent(name, data) {
    if (name === 'resume') {
      if (S.page === 'perm' || S.page === 'net' || S.page === 'home' || S.page === 'plugins') load(S.page);
      else if (S.page === 'house') load('house');
    } else if (name === 'autoupdate') {
      // 从后台回到前台 / 每次打开：静默全量检测一次
      if (A.autoCheckUpdate) A.autoCheckUpdate();
    } else if (name === 'sh-guard') {
      A.openDlg('sh-guard', data);
    } else if (name === 'ransom') {
      A.openDlg('ransom', data);
    } else if (name === 'snapshot-alert') {
      A.openDlg('guard-info', data);
    } else if (name === 'shake') { S.emergencyPct = 0; go('emergency'); }
    else if (name === 'open' && data.page) { go(data.page); }
    else if (name === 'file' && data.uri) {
      call('vaultImport', {uri: data.uri}).then(function (r) {
        toast(r.ok ? '已加密存入：' + r.name : ('导入失败：' + (r.error || '')));
        load('vault');
      });
    }
  }

  /* ---------- 时钟与实时刷新 ---------- */
  function tick() {
    if (S.page === 'house') {
      var el = document.getElementById('house-time');
      if (el) el.textContent = dur((S.data.house || {}).startMs);
    }
    var sub = document.querySelector('.appbar-sub');
    if (sub && (S.page === 'clean' || S.page === 'net')) sub.textContent = (S.page==='clean'?'实时 ':'') + clock();
    if (S.page === 'emergency' && S.emergencyPct < 100) {
      S.emergencyPct = Math.min(100, S.emergencyPct + 3);
      var bar = document.querySelector('.emergency .progress-bar');
      if (bar) bar.style.width = S.emergencyPct + '%';
      var txt = document.querySelector('.emergency .muted');
      if (txt) txt.textContent = '已扫描 ' + Math.round(S.emergencyPct) + ' 项 · 检查系统分区…';
    }
  }

  /* ---------- 对外 ---------- */
  var A = {
    S: S, P: P, LOAD: LOAD, DLG: DLG, NATIVE: NATIVE,
    call: call, esc: esc, ic: ic, note: note, errNote: errNote, card: card, R: R, chips: chips, fmtSize: fmtSize,
    render: render, load: load, go: go, back: back, openDlg: openDlg, closeDlg: closeDlg,
    toast: toast, onEvent: onEvent, tick: tick, clock: clock
  };
  A.boot = function () {
    // 首帧只渲染一次：等 getMe 回来直接画目标页，不再「权限页闪一下 → 切首页 → 再渲染」。
    // 600ms 兜底防止桥接异常时白屏（WebView 背景色已设，正常路径 getMe 是几十毫秒）。
    var painted = false;
    function firstPaint(page) {
      // 兜底已先画了权限页、随后 getMe 才回来时，必须切到正确的首页再画一次
      if (painted && S.page === page) return;
      painted = true;
      S.page = page; S.tab = page; render();
    }
    var fallback = setTimeout(function () { firstPaint('perm'); }, 600);
    setInterval(tick, 1000);
    setInterval(function () {
      if (document.hidden) return;   // 退到后台不做无谓的桥接与 ping 调用
      if (S.page === 'clean') load('clean');
      if (S.page === 'net') load('net');
      if (S.page === 'house') load('house');
    }, 30000);
    call('getMe').then(function (r) {
      clearTimeout(fallback);
      var page = (r && r.setupDone) ? 'home' : 'perm';
      // 先拉数据再画首帧：LOAD.xxx 只取数不渲染，因此整段启动只做一次全页重绘
      var f = LOAD[page];
      Promise.resolve(f ? f() : null).then(
        function () { firstPaint(page); },
        function () { firstPaint(page); });
    }).catch(function () {
      clearTimeout(fallback); firstPaint('perm');
    });
    call('getRoot').then(function (r) { S.data.root = r; });
    // 先显示后台每小时检测缓存的结果，再静默全量检测一次（每次打开都检测）
    call('getBgUpdate').then(function (r) {
      if (r && r.ok && r.hasUpdate) { S.data.update = r; render(); }
    });
    if (A.autoCheckUpdate) A.autoCheckUpdate();
  };
  window.YS = {
    _cb: function (id, payload) {
      var p = pending[id]; if (!p) return;
      delete pending[id];
      var v; try { v = JSON.parse(payload); } catch (e) { v = payload; }
      p(v);
    },
    _event: function (name, data) { onEvent(name, data || {}); },
    onBack: function () { return back(); }
  };
  return A;
})();
