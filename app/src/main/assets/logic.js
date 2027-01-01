/* 交互逻辑、弹窗与浏览器预览用的演示数据（APK 内全部替换为真实系统能力） */
(function () {
  'use strict';
  var A = window.YSAPP, S = A.S, DLG = A.DLG;

  /* ================= 演示数据（仅浏览器环境） ================= */
  var RISKS = [
    {id:'r1', title:'广告插件 · AdSdk', path:'/data/app/com.adsdk.core', type:'virus', level:'high', packageName:'com.adsdk.core'},
    {id:'r2', title:'风险权限 · 后台读取通讯录', path:'/data/app/com.unknown.tool', type:'permission', level:'high', packageName:'com.unknown.tool'},
    {id:'r3', title:'工具_v3.apk', path:'/data/app/com.tool.v3', type:'virus', level:'medium', packageName:'com.tool.v3'},
    {id:'s1', title:'安全 · 系统浏览器', path:'/system/app/Browser', type:'safe', level:'safe', packageName:'com.android.browser'}
  ];
  var PERMS = [
    {key:'notify',badge:'知',title:'通知权限',desc:'弹出风险拦截、扫描结果与防护提醒',status:'未开启',state:'denied',action:'开启',kind:'required'},
    {key:'applist',badge:'列',title:'应用列表权限',desc:'由清单 queries / QUERY_ALL_PACKAGES 声明，应用内无法再手动开关',status:'当前环境读不到，需在 App 内打开',state:'denied',action:'需 App',kind:'declaration'},
    {key:'install',badge:'装',title:'安装未知应用权限',desc:'拦截静默安装、校验安装包签名',status:'当前环境读不到，需在 App 内打开',state:'denied',action:'需 App',kind:'setting'},
    {key:'overlay',badge:'窗',title:'悬浮窗权限',desc:'在桌面与其他应用之上显示拦截提示与防护悬浮球',status:'当前环境读不到，需在 App 内打开',state:'denied',action:'需 App',kind:'setting'},
    {key:'battery',badge:'电',title:'电池优化白名单',desc:'加入白名单后，后台防护不会被系统杀进程',status:'当前环境读不到，需在 App 内打开',state:'denied',action:'需 App',kind:'setting'},
    {key:'access',badge:'障',title:'无障碍权限',desc:'识别恶意弹窗、自动跳过广告，是本产品的核心能力',status:'当前环境读不到，需在 App 内打开',state:'denied',action:'需 App',kind:'required'}
  ];
  var PLUGINS = [
    {id:'shield',name:'安全护盾',desc:'实时拦截恶意弹窗、后台唤醒',size:'1.8MB',tag:'官方',rating:''},
    {id:'boost',name:'内核加速',desc:'调度后台进程，降低卡顿',size:'2.4MB',tag:'',rating:'4.8'},
    {id:'vault',name:'隐私保险箱',desc:'加密隐藏照片、文件与应用',size:'3.1MB',tag:'',rating:'4.6'},
    {id:'battery',name:'电池守护',desc:'监控异常耗电与充电安全',size:'1.2MB',tag:'',rating:'4.5'},
    {id:'game',name:'游戏模式',desc:'游戏免打扰、网络与性能优先',size:'2.0MB',tag:'',rating:'4.7'}
  ];
  var SHAKE_OPTS = [
['super','超级灵敏','摇一下就触发','vibration',0,11],
['normal','中等灵敏（默认）','猛摇 5 秒以上触发','shield',5000,13],
['strict','最不灵敏','疯狂猛烈摇动 30 秒以上触发','lock',30000,16]
];
var SETTINGS = {systemPartition:true,installedApps:true,downloadDir:true,bootItems:true,
    scheduled:true,scheduleTime:'09:00',wifiOnly:true,rootDeep:false,notifyScan:true,notifyBlock:true};
  var WIFI = [
    {ssid:'YS-Guest-2.4G',bssid:'',level:'-42 dBm',security:'WPA2',risk:'safe',note:'加密方式安全'},
    {ssid:'CMCC-Free',bssid:'',level:'-67 dBm',security:'开放网络',risk:'high',note:'不建议连接，存在被嗅探风险'},
    {ssid:'TP-LINK_8890',bssid:'',level:'-75 dBm',security:'WPA',risk:'warn',note:'加密较弱，谨慎连接'}
  ];
  function houseDefault() {
    return {running:false,startMs:0,blocked:3,root:false,accessibility:false,
      handled:[
        {title:'广告插件 AdSdk',action:'拦截并卸载 · 高危',level:'high',time:'09:41'},
        {title:'风险权限工具',action:'阻止后台读取通讯录',level:'high',time:'09:52'},
        {title:'工具_v3.apk',action:'隔离到安全屋沙箱',level:'medium',time:'10:03'}
      ]};
  }
  S.mock = {
    setupDone:false, perms:PERMS, shield:'normal', plugins:['shield'], score:86,
    risks:RISKS.slice(), wifiPerm:false, wifi:WIFI, shakeMode:'normal', settings:Object.assign({},SETTINGS),
    vault:[], house:houseDefault(),
    logs:[
      {time:'09:12',type:'权限',text:'权限初始化完成'},
      {time:'09:41',type:'拦截',text:'拦截广告插件 AdSdk'},
      {time:'09:52',type:'拦截',text:'阻止后台读取通讯录'},
      {time:'10:03',type:'清理',text:'隔离工具_v3.apk 到安全屋沙箱'}
    ]
  };

  A.mock = function (m, a, M) {
    var now = new Date();
    var hhmm = ('0'+now.getHours()).slice(-2)+':'+('0'+now.getMinutes()).slice(-2);
    switch (m) {
      case 'getMe': return {id:'YS-20261211',version:'v1.0.2',shield:'普通模式',pluginCount:M.plugins.length,logCount:M.logs.length,setupDone:M.setupDone};
      case 'getPermissions': return {list:M.perms.map(function(p){return Object.assign({},p);})};
      case 'requestPermission': {
        M.perms.forEach(function(p){ if(p.key===a.key){p.state='granted';p.status='已开启（演示状态）';} });
        return {opened:true, requested:true};
      }
      case 'finishSetup': M.setupDone=true; return {ok:true,done:true};
      case 'getHome': return {score:M.score,time:hhmm,date:'今天',riskCount:M.risks.filter(function(r){return r.level!=='safe';}).length,
        scannedCount:86,lastScan:'今天 09:12',shield:'普通模式',shieldMode:M.shield,
        root:{rooted:false,method:'未检测到 Root 环境',canDeepScan:false},
        protected:[{title:'系统完整性',desc:'核心分区校验通过',ok:true},{title:'开机自启项',desc:'无异常自启应用',ok:true}],
        recent:M.risks.slice(0,3)};
      case 'scan': return {score:M.score,time:hhmm,date:'今天',scannedCount:86,
        highCount:M.risks.filter(function(r){return r.level==='high';}).length,
        mediumCount:M.risks.filter(function(r){return r.level==='medium';}).length,
        risks:M.risks.slice(),protected:[{title:'系统完整性',desc:'核心分区校验通过',ok:true},
          {title:'开机自启项',desc:'无异常自启应用',ok:true}]};
      case 'getRoot': case 'refreshRoot': return {rooted:false,suPresent:false,testKeys:false,
        method:'未检测到 Root 环境',canDeepScan:false,note:'本页面不会真实执行提权操作，仅检测设备 Root 状态。'};
      case 'getShield': return {mode:M.shield,accessibility:false};
      case 'setShield': if(a.mode==='super') return {ok:false,needRoot:true,error:'超强模式需要 Root 权限，当前设备未获取'};
        M.shield=a.mode; return {ok:true,mode:a.mode};
      case 'uninstall': M.risks=M.risks.filter(function(r){return r.packageName!==a.pkg;}); return {ok:true,opened:true};
      case 'clearAllRisks': {
        var n=M.risks.filter(function(r){return r.level!=='safe';}).length;
        M.risks=M.risks.filter(function(r){return r.level==='safe';}); M.score=98;
        return {ok:true,count:n,freed:2437120,note:'仅隔离记录与清理本应用缓存；卸载其他应用需经系统卸载页确认'};
      }
      case 'getDevice': return {memTotalGb:8,memUsedGb:5.2,memAvailGb:2.8,cpuCores:8,
        resolution:'1080 × 2400 px',battery:'76%',network:'WiFi',model:'演示设备 · Android 14',language:'中文'};
      case 'clearCache': return {ok:true,freed:2437120,text:'2.3 MB'};
      case 'getNetwork': return {wifiPerm:M.wifiPerm,type:'WiFi',bandwidth:'86 Mbps（估算）',rtt:'28 ms',online:'已联网'};
      case 'requestWifi': M.wifiPerm=true; return {ok:true,requested:true,locationOn:true,hint:''};
      case 'scanWifi': return {ok:M.wifiPerm,permitted:M.wifiPerm,list:M.wifiPerm?M.wifi.slice():[],
        wifiOn:true,locationOn:true,scanStarted:true,throttled:false,cached:false,
        count:M.wifiPerm?M.wifi.length:0,
        reason:M.wifiPerm?('扫描完成，共 '+M.wifi.length+' 个热点'):'未获得「附近设备 / 精确位置」权限，请先申请'};
      case 'getHouse': return Object.assign({},M.house);
      case 'startHouse': M.house.running=true; M.house.startMs=Date.now(); return {ok:true,running:true};
      case 'stopHouse': M.house.running=false; M.house.startMs=0; return {ok:true,stopped:true};
      case 'selfDestruct': M.house=houseDefault(); M.house.handled=[{title:'暂无查杀记录',action:'持续守护中',level:'safe',time:'—'}];
        return {ok:true,stopped:true};
      case 'simulateShake': setTimeout(function(){A.onEvent('shake');},120); return {ok:true,shaken:true};
      case 'getPlugins': return {count:M.plugins.length,list:PLUGINS.map(function(p){
        return Object.assign({},p,{installed:M.plugins.indexOf(p.id)>=0});})};
      case 'installPlugin': if(M.plugins.indexOf(a.id)<0)M.plugins.push(a.id); return {ok:true,installed:true};
      case 'uninstallPlugin': M.plugins=M.plugins.filter(function(x){return x!==a.id;}); return {ok:true,installed:false};
      case 'getLogs': {
        var l=M.logs.filter(function(x){return a.filter==='all'||a.filter===x.type;}).slice().reverse();
        return {list:l,intercept:3,clean:M.logs.filter(function(x){return x.type==='清理';}).length,
          permission:M.logs.filter(function(x){return x.type==='权限';}).length};
      }
      case 'clearLogs': M.logs=[]; return {ok:true,cleared:true};
      case 'getVault': return {installed:M.plugins.indexOf('vault')>=0,list:M.vault.slice()};
      case 'openFilePicker': {
        M.vault.push({id:'demo'+Date.now(),name:'演示照片.jpg',size:358400,time:'刚刚',encrypted:true});
        return {ok:true,started:true};
      }
      case 'vaultImport': M.vault.push({id:'demo'+Date.now(),name:'演示文件',size:102400,time:'刚刚',encrypted:true});
        return {ok:true,name:'演示文件'};
      case 'vaultDelete': M.vault=M.vault.filter(function(f){return f.id!==a.id;}); return {ok:true};
      case 'vaultExport': return {ok:true,path:'Android/data/cn.yueshen.kernel/files/Download/演示文件'};
      case 'getShakeMode': return {mode:M.shakeMode,label:SHAKE_OPTS.filter(function(o){return o[0]===M.shakeMode;})[0][1],
        desc:SHAKE_OPTS.filter(function(o){return o[0]===M.shakeMode;})[0][2],
        holdMs:SHAKE_OPTS.filter(function(o){return o[0]===M.shakeMode;})[0][4],
        profiles:SHAKE_OPTS.map(function(o){return {key:o[0],label:o[1],desc:o[2],holdMs:o[4],threshold:o[5]};})};
      case 'setShakeMode': M.shakeMode=SHAKE_OPTS.filter(function(o){return o[0]===a.mode;})[0]?a.mode:'normal';
        return {ok:true,mode:M.shakeMode};
      case 'getSettings': return {settings:Object.assign({},M.settings)};
      case 'saveSettings': M.settings=Object.assign({},a.settings); return {ok:true,saved:true};
      case 'resetSettings': M.settings=Object.assign({},SETTINGS); return {ok:true,settings:M.settings};
      case 'checkUpdate': {
        // 浏览器演示：把每一个镜像站都列出来，官方源失败、多个镜像可用
        var ms=['https://gh-proxy.com/','https://ghproxy.net/','https://hub.gitmirror.com/',
          'https://gh.llkk.cc/','https://moeyy.cn/gh-proxy/','https://ghproxy.homeboyc.cn/'];
        var tried=[];
        if(!a.forceMirror) tried.push({source:'GitHub 官方源',mirror:'',ok:false,latencyMs:6000,error:'连接超时'});
        ms.forEach(function(m,i){
          var ok=(i===2||i===3), host=m.split('/')[2];
          tried.push({source:'国内镜像 · '+host,mirror:m,ok:ok,latencyMs:ok?(i===2?328:410):4000,
            error:ok?undefined:(i===0?'HTTP 502':'连接超时'),fastest:i===2});
        });
        var avail=tried.filter(function(t){return t.ok;}).length;
        var src='https://hub.gitmirror.com/';
        var raw='https://raw.githubusercontent.com/Linyutian742/yueshen-app/main/update/update.json';
        return {ok:true,checked:true,allProbed:true,fastest:true,current:'1.0.1',currentCode:2,
          latest:'1.0.2',hasUpdate:true,source:'国内镜像 · hub.gitmirror.com',
          sourceUrl:src+raw,mirror:src,mirrorUsed:true,latencyMs:328,
          totalCount:tried.length,availableCount:avail,totalMs:6000+4000*4+328+410,
          publishedAt:'2027-01-01',
          changelog:['更新链路测试版本','验证检查更新、版本号比对、镜像切换与下载安装','修复系统信息读取与中文乱码问题'],
          releasesPage:'https://github.com/Linyutian742/yueshen-app/releases',
          apkUrl:src+'https://github.com/Linyutian742/yueshen-app/releases/download/v1.0.2/yueshen-kernel-v1.0.2.apk',
          tried:tried,
          message:'发现新版本 v1.0.2 · 已检测 '+tried.length+' 个源，可用 '+avail+' 个，选用最快的 国内镜像 · hub.gitmirror.com（演示）'};
      }
      case 'getUpdateSources': return {owner:'Linyutian742',repo:'yueshen-app',version:'1.0.2',
        rawJson:'https://raw.githubusercontent.com/Linyutian742/yueshen-app/main/update/update.json',
        releasesPage:'https://github.com/Linyutian742/yueshen-app/releases',
        mirrors:['https://gh-proxy.com/','https://ghproxy.net/','https://hub.gitmirror.com/'],
        lastSource:'https://gh-proxy.com/'};
      case 'getBgUpdate': return {};
      case 'scanSh': return {ok:true,rooted:false,scannedCount:2,dangerCount:1,systemTouchCount:1,
        scope:'演示数据：真机为外部存储 + 应用私有目录（Root 下含系统侧脚本）',
        files:[
          {path:'/sdcard/Download/cleanup.sh',size:2048,level:'critical',systemTouch:true,
            preview:'#!/system/bin/sh',
            hits:[{cmd:'rm -rf',desc:'递归强制删除',level:'critical'},{cmd:'dd if=',desc:'块设备直写',level:'critical'}]},
          {path:'/sdcard/Documents/backup.sh',size:512,level:'medium',systemTouch:true,
            preview:'cp /data/local/tmp/x /system/bin/x',hits:[]}
        ]};
      case 'shAllow': return {ok:true,message:'已放行该脚本（演示）'};
      case 'shBlock': return {ok:true,message:'已记入黑名单并提示（演示）'};
      case 'getCleanRules': return {ok:true,updatedAt:'演示（未下载）',
        note:'规则可从 GitHub 下载更新；只扫描缓存/临时目录，删除前需逐项确认。',
        url:'https://raw.githubusercontent.com/Linyutian742/yueshen-app/main/update/clean-rules.json',
        rules:[{id:'app_cache',title:'应用缓存',desc:'本应用与 WebView 产生的缓存',level:'safe',origin:'内置'},
          {id:'apk_residue',title:'安装包残留',desc:'下载目录里的临时安装包',level:'careful',origin:'内置'},
          {id:'log_files',title:'日志文件',desc:'本应用运行日志',level:'safe',origin:'内置'}]};
      case 'downloadCleanRules': return {ok:true,count:4,skipped:0,source:'国内镜像 · hub.gitmirror.com',
        message:'已下载 4 条清理规则（演示），全部通过安全校验'};
      case 'scanCleanRule': return {ok:true,ruleId:a.ruleId,title:'应用缓存',level:'safe',count:2,size:262144,
        items:[{path:'/data/data/cn.yueshen.kernel/cache/a.tmp',name:'a.tmp',size:131072},
          {path:'/data/data/cn.yueshen.kernel/cache/b.log',name:'b.log',size:131072}],
        message:'共 2 个候选，需逐项确认后才会删除（演示）'};
      case 'applyCleanRule': return {ok:true,freed:131072,count:1,message:'已清理 1 个文件（演示）'};
      case 'getRansomInfo': return {ok:true,threshold:25,last:{},
        note:'基于可访问目录的文件变更统计；不读取文件内容，也无法阻断内核级加密行为。'};
      case 'getSnapshot': return {ok:true,backupDir:'/data/data/cn.yueshen.kernel/files/system_backup',
        snapshot:{at:'2026-12-13 15:00:00',rooted:false,kernel:'5.10.198-android12',baseband:'MOLY.LR12A.R2.MP',
          boot:{backedUp:false,attempted:false}},
        restoreNote:'还原必须由你在 fastboot / recovery 下手动完成：本应用不会写回 boot、基带或任何系统分区，避免误操作变砖。'};
      case 'enterSafeHouse': return {ok:true,guarding:true,message:'已进入安全屋（演示）',
        snapshot:{changed:false,changes:[]},locker:{count:0,services:[],advice:'锁机病毒通常在拿到无障碍/设备管理器权限后强制霸屏。安全屋保留摇一摇紧急制动。'}};
      case 'getLockerRisk': return {ok:true,locker:{count:0,services:[],
        advice:'锁机病毒通常在拿到无障碍/设备管理器权限后强制霸屏。安全屋保留摇一摇紧急制动：用力摇动可立即进入紧急制动页，并可跳转系统设置关闭可疑无障碍服务。'}};
      case 'openAccessibility': return {ok:true,opened:true};
      case 'diagnostics': return {ok:true,rooted:false,ms:12,at:'演示时间',
        message:'演示环境：以下为示例读数，真机上为 Java 原生层逐项真实状态',
        items:[
          {name:'su',title:'su 执行层',ok:true,value:'uid 输出：(空) · 12ms',error:''},
          {name:'root',title:'Root 授权',ok:false,value:'未获得 uid 0',error:'浏览器无 su，需在 APK 内检测'},
          {name:'device',title:'设备信息（真实读数）',ok:true,value:'cpuCores=8  resolution=1080 x 2400 px  language=中文',error:''},
          {name:'perms',title:'系统权限',ok:true,value:'1/6 已就绪',error:''},
          {name:'network',title:'网络读数',ok:true,value:'WiFi · 带宽 未提供 · RTT —',error:''},
          {name:'house',title:'安全屋 / 护盾',ok:true,value:'服务 未运行 · 无障碍 未连接',error:''},
          {name:'encoding',title:'中文编码链路',ok:true,value:'悦神内核 · 内核级手机安全防护 · 中文正常',error:''}
        ]};
      case 'downloadUpdate': return {ok:true,downloadId:1,message:'已开始下载，完成后会打开系统安装确认页（演示）'};
      case 'notify': return {ok:true,sent:true};
      case 'exit': return {ok:true,exited:true};
      default: return {};
    }
  };

  /* ================= 弹窗 ================= */
  function opts() {
    var root = S.data.root || {};
    return [
      ['normal','普通模式','拦截恶意弹窗、后台唤醒与风险权限','verified_user',false],
      ['simple','简单模式','只拦明显风险，最省电，几乎不占资源','bolt',false],
      ['super','超强模式','系统级深度拦截，跨应用监控（需 Root 权限）','admin_panel_settings',!root.rooted]
    ];
  }
  DLG['shield-mode'] = function () {
    return {title:'安全护盾模式', icon:'verified_user', left:true,
      body:'<div class="muted" style="margin-bottom:12px;text-align:center">切换拦截强度，超强模式需要 Root 权限</div>' +
        opts().map(function (o) {
          return '<div class="opt '+(S.data.home && S.data.home.shieldMode===o[0]?'on':'')+'" data-act="shield-pick" data-v="'+o[0]+'">' +
            '<div class="opt-ic">'+A.ic(o[3],'lg')+'</div><div><div class="opt-title">'+o[1]+(o[4]?' '+A.ic('lock','sm')+'</div>':'</div>')+
            '<div class="opt-desc">'+o[2]+'</div></div></div>';
        }).join('') + (A.S.data.home ? '' : ''),
      actions:[{label:'关闭',act:'cancel',style:'ghost'}]};
  };
  DLG['shake-mode'] = function () {
    var cur = (A.S.data.shake || {}).mode || 'normal';
    return {title:'摇一摇灵敏度', icon:'vibration', left:true,
      body:'<div class="muted" style="margin-bottom:12px;text-align:center">仅影响安全屋的紧急制动触发条件</div>' +
        (function(list){
          return list.map(function (o) {
            return '<div class="opt '+(cur===o.key?'on':'')+'" data-act="shake-pick" data-v="'+o.key+'">' +
              '<div class="opt-ic">'+A.ic('vibration','lg')+'</div><div>' +
              '<div class="opt-title">'+A.esc(o.label)+'</div>' +
              '<div class="opt-desc">'+A.esc(o.desc)+'</div></div></div>';
          }).join('');
        })((A.S.data.shake||{}).profiles || SHAKE_OPTS.map(function(o){
          return {key:o[0],label:o[1],desc:o[2]};})),
      actions:[{label:'关闭',act:'cancel',style:'ghost'}]};
  };
  DLG.uninstall = function (d) {
    return {title:'确认卸载', icon:'delete_forever', danger:true,
      body:'将打开系统卸载确认页。卸载应用可能影响系统功能或丢失数据，请确认这是你要移除的软件。<br><span class="muted">'+A.esc(d.title||'')+'</span>' +
        '<br><span class="muted">'+(A.NATIVE?'将打开系统卸载确认页，由你最终确认':'演示环境下仅移除本条记录')+'</span>',
      actions:[{label:'取消',act:'cancel',style:'ghost'},{label:'立即卸载',act:'uninstall_confirm',style:'danger'}]};
  };
  DLG.root = function () {
    return {title:'获取 Root 权限', icon:'key',
      body:'Root 会开放系统最高权限，可能影响保修与系统稳定性。<br>' +
        (A.NATIVE ? '本 App 只检测设备 Root 状态，不会真实执行提权操作。' : '此页面仅为界面外壳，不会真实执行提权操作。'),
      actions:[{label:'取消',act:'cancel',style:'ghost'},{label:'继续申请',act:'root_confirm',style:'primary'}]};
  };
  DLG['wifi-perm'] = function () {
    return {title:'申请 WiFi 检测权限', icon:'wifi_lock', left:true,
      body:'<div class="muted" style="margin-bottom:10px">用于读取网络状态、扫描周边热点</div>' +
        '<div class="card flat" style="text-align:left"><b>Android 原生 App 需要申请：</b><br>' +
        '· 附近设备（NEARBY_WIFI_DEVICES）<br>· 精确位置（ACCESS_FINE_LOCATION，系统强制要求）<br>· 网络状态（ACCESS_WIFI_STATE）<br>· 系统定位服务开关需保持开启（多数 ROM 强制要求）</div>' +
        '<div class="muted" style="text-align:left;margin-top:10px">' +
        (A.NATIVE ? '点击「立即申请」将弹出系统权限框；授权后可真实扫描周边热点。' :
          '网页无法弹出系统权限框，也无法读取 WiFi 列表。点「演示授权」只记录一个界面状态，用于走通后续流程。')+'</div>',
      actions:[{label:'取消',act:'cancel',style:'ghost'},{label:A.NATIVE?'立即申请':'演示授权',act:'wifi_confirm',style:'primary'}]};
  };
  DLG['self-destruct'] = function () {
    return {title:'确认自爆？', icon:'local_fire_department', danger:true,
      body:'安全屋会立即停止，本次运行时长与查杀记录将被清空。<br>此操作在演示中不可撤销。',
      actions:[{label:'取消',act:'cancel',style:'ghost'},{label:'确认自爆',act:'self_confirm',style:'danger'}]};
  };
  DLG['clear-logs'] = function () {
    return {title:'清空安全日志？', icon:'history_toggle_off', danger:true,
      body:'本次打开页面后的拦截、清理与权限记录将被清除，演示中不可撤销。',
      actions:[{label:'取消',act:'cancel',style:'ghost'},{label:'确认清空',act:'logs_confirm',style:'danger'}]};
  };
  DLG['plugin-install'] = function (d) {
    return {title:'安装内部插件', icon:'extension',
      body:'「'+A.esc(d.name||'该插件')+'」将安装在悦神内核内部运行，不会在桌面生成独立应用。',
      actions:[{label:'取消',act:'cancel',style:'ghost'},{label:'安装',act:'plugin_confirm',style:'primary'}]};
  };
  DLG.about = function () {
    return {title:'悦神内核', icon:'verified_user',
      body:'内核级手机安全防护 · 演示外壳<br>界面版本：v2.0（补齐功能页）<br>内核版本：v1.0.2<br>' +
        '已安装插件：'+((S.data.plugins||{}).count||1)+' 个<br>演示 ID：YS-20261211<br><br>' +
        '<span class="muted">'+(A.NATIVE ? '真实防护能力由本机系统权限提供，不执行提权、不上传任何数据。' :
        '本页面是纯前端原型：不执行真实查杀、不提权、不上传任何数据。真实防护需打包为原生 App 并申请系统权限。')+'</span>',
      actions:[{label:'关闭',act:'cancel',style:'ghost'},{label:'检查更新',act:'update_open',style:'primary'}]};
  };
  function triedHtml(r) {
    return '<div class="muted" style="text-align:left"><b>源探测记录</b>' +
      (r.totalCount ? ' <span class="muted">（已检测 '+r.totalCount+' 个 · 可用 '+(r.availableCount||0)+' 个 · 总耗时 '+(r.totalMs||0)+'ms）</span>' : '') +
      '<br>' + (r.tried||[]).map(function(t){
        return (t.ok?'✓ ':'✗ ')+A.esc(t.source)+' · '+(t.latencyMs||0)+'ms' +
          (t.ok?' <span class="pill safe">可用</span>'+(t.fastest?' <span class="pill brand">最快，本次选用</span>':'')
               :' <span class="muted">'+A.esc(t.error||'失败')+'</span>');
      }).join('<br>') + '</div>';
  }
  DLG.update = function () {
    var r = S.data.update, loading = S.data.updateLoading;
    var head = '<div class="flex" style="justify-content:center;gap:6px;margin-bottom:8px">' +
      '<span class="pill brand">当前 v' + A.esc((r && r.current) || '1.0.2') + '</span>' +
      (r && r.latest ? '<span class="pill '+(r.hasUpdate?'high':'safe')+'">最新 v'+A.esc(r.latest)+'</span>' : '') +
      '</div>';
    var body = head;
    if (loading) {
      body += '<div class="muted">正在逐个检测 GitHub 官方源与全部国内镜像…<br><span style="font-size:11px">全部探测完才会选出最快的可用源</span></div>' +
        '<div class="progress"><div class="progress-bar" style="width:35%"></div></div>';
    } else if (!r || !r.ok) {
      body += '<div class="muted">' + A.esc((r && r.message) || '检测未完成') + '</div>';
      if (r && r.tried && r.tried.length) body += '<div style="margin-top:8px">' + triedHtml(r) + '</div>';
    } else {
      body += '<div class="card flat" style="text-align:left;margin:0 0 10px">' +
        '<div class="flex-between"><span class="muted">更新源</span><span class="strong">'+A.esc(r.source)+'</span></div>' +
        '<div class="flex-between" style="margin-top:6px"><span class="muted">响应耗时</span><span>'+(r.latencyMs||0)+' ms</span></div>' +
        (r.mirrorUsed ? '<div class="flex-between" style="margin-top:6px"><span class="muted">切换方式</span><span class="pill medium">已自动切国内镜像</span></div>' : '') +
        (r.publishedAt ? '<div class="flex-between" style="margin-top:6px"><span class="muted">发布日期</span><span>'+A.esc(r.publishedAt)+'</span></div>' : '') +
        '</div>';
      var cl = r.changelog || [];
      if (cl.length) body += '<div class="muted" style="text-align:left;margin-bottom:8px"><b>更新内容</b><br>' +
        cl.map(function(x){return '· '+A.esc(x);}).join('<br>')+'</div>';
      body += triedHtml(r);
      body += '<div class="muted" style="margin-top:8px">'+A.esc(r.message)+'</div>';
    }
    var acts = [{label:'关闭',act:'cancel',style:'ghost'},{label:'切换镜像重试',act:'update_mirror'}];
    if (r && r.ok && r.hasUpdate && r.apkUrl) acts.push({label:'下载更新',act:'update_download',style:'primary'});
    else acts.push({label:'重新检测',act:'update_recheck',style:'primary'});
    return {title:'检查更新', icon:'system_update', left:true, body:body, actions:acts};
  };
  DLG.more = function () {
    var items = [['shield','安全护盾','house'],['history','安全日志','logs'],['tune','扫描设置','settings'],
      ['cleaning_services','垃圾清理','clean'],['wifi_find','网络检测','net'],['lock','隐私保险箱','vault']];
    return {title:'更多工具', icon:'apps', left:true,
      body:'<div class="muted" style="margin-bottom:10px">快捷功能中未列出的工具入口</div>' +
        items.map(function (x) {
          return '<div class="opt" data-act="more-go" data-page="'+x[2]+'"><div class="opt-ic">'+A.ic(x[0],'lg')+'</div>' +
            '<div><div class="opt-title">'+x[1]+'</div></div>'+A.ic('chevron_right')+'</div>';
        }).join(''),
      actions:[{label:'关闭',act:'cancel',style:'ghost'}]};
  };
  DLG['scan-result'] = function (d) {
    return {title:'扫描完成', icon:'radar',
      body:'设备整体安全 <b style="font-size:22px;color:#0f9d8a">'+(d.score||'--')+' 分</b><br>' +
        '已扫描 '+(d.scannedCount||0)+' 个应用 · 发现 '+(d.riskCount||0)+' 项风险<br>' +
        '<span class="muted">'+(A.NATIVE?'结果来自本机已安装应用、权限与签名的真实检测':'演示数据')+'</span>',
      actions:[{label:'知道了',act:'cancel',style:'primary'}]};
  };

  /* ============ SH 脚本查杀 / 安全屋守卫 / 反勒索 / 清理规则 ============ */
  function hitList(f) {
    return (f.hits||[]).map(function(h){
      return '<div class="flex-between" style="margin-top:4px"><span>'+A.esc(h.cmd)+' <span class="muted">'+A.esc(h.desc)+'</span></span>'+
        '<span class="pill '+(h.level==='critical'?'high':'medium')+'">'+(h.level==='critical'?'致命':'高危')+'</span></div>';
    }).join('');
  }
  DLG['sh-danger'] = function (d) {
    var files = d.files || [];
    return {title:'发现危险 SH 脚本', icon:'bug_report', danger:true, left:true,
      body:'<div class="note warn" style="text-align:left">扫描了 '+(d.scannedCount||0)+' 个 .sh 脚本，其中 '+
        (d.dangerCount||0)+' 个含 rm / dd / 格式化 / 重挂载等危险指令。只做静态文本检测，不会执行脚本。</div>'+
        '<div class="muted" style="margin:8px 0">'+A.esc(d.scope||'')+'</div>'+
        files.map(function(f){
          return '<div class="card flat" style="text-align:left;margin:0 0 9px">'+
            '<div class="strong" style="word-break:break-all;font-size:11.5px">'+A.esc(f.path)+'</div>'+
            '<div class="muted" style="font-size:11px;margin-top:3px">'+A.esc(f.preview||'')+'</div>'+
            hitList(f)+(f.systemTouch?'<div class="pill high" style="display:inline-block;margin-top:6px">涉及系统文件写入</div>':'')+
            '</div>';
        }).join(''),
      actions:[{label:'知道了',act:'cancel',style:'ghost'},
        {label:'查看防护详情',act:'guard-info',style:'primary'}]};
  };
  DLG['sh-guard'] = function (d) {
    return {title:'安全屋 · 脚本修改系统文件', icon:'shield', danger:true, left:true,
      body:'<div class="note warn" style="text-align:left">安全屋检测到 SH 脚本涉及系统文件写入。'+
        '可选择放行，或尽力阻止执行（Root 下终止相关进程并引导关闭无障碍权限）。</div>'+
        '<div class="card flat" style="text-align:left;margin:10px 0">'+
          '<div class="strong" style="word-break:break-all;font-size:11.5px">'+A.esc(d.path||'')+'</div>'+
          '<div class="muted" style="font-size:11px;margin-top:3px">'+A.esc(d.preview||'')+'</div>'+hitList(d)+
        '</div>'+
        '<div class="muted" style="font-size:11px;text-align:left">普通 App 无法做内核级拦截；若脚本由系统服务拉起，请在系统设置关闭可疑应用的无障碍与自启权限。</div>',
      actions:[{label:'放行',act:'sh-allow',style:'ghost'},
        {label:'阻止执行',act:'sh-block',style:'danger'}]};
  };
  DLG['ransom'] = function (d) {
    return {title:'反勒索 · 大量文件修改', icon:'warning_amber', danger:true, left:true,
      body:'<div class="note warn" style="text-align:left">一个观察周期内检测到 <b>'+(d.count||0)+
        '</b> 个文件被改写/新增（新增 '+(d.added||0)+' · 消失 '+(d.deleted||0)+'），已超过阈值，'+
        '本轮自动清理已中止并通知。</div>'+
        ((d.sample||[]).length?'<div class="muted" style="text-align:left;margin-top:10px"><b>部分样本</b><br>'+
          (d.sample||[]).map(function(x){return '· '+A.esc(x);}).join('<br>')+'</div>':'')+
        '<div class="muted" style="margin-top:10px;text-align:left">这是基于文件变更统计的启发式检测，'+
        '无法阻断内核级加密行为。建议立即断网、停止可疑应用权限并检查备份。</div>',
      actions:[{label:'知道了',act:'cancel',style:'ghost'},
        {label:'查看防护详情',act:'guard-info',style:'primary'}]};
  };
  DLG['guard-info'] = function () {
    var lk = S.data.locker || {}, rs = S.data.ransom || {}, sn = S.data.snapshot || {};
    return {title:'安全屋防护详情', icon:'shield', left:true,
      body:'<div class="card flat" style="text-align:left;margin:0 0 10px">'+
        '<div class="flex-between"><span class="muted">可疑无障碍/监听器</span><span class="strong">'+(lk.count||0)+' 个</span></div>'+
        '<div class="flex-between" style="margin-top:6px"><span class="muted">反勒索阈值</span><span>'+(rs.threshold||25)+' 个文件/周期</span></div>'+
        '<div class="flex-between" style="margin-top:6px"><span class="muted">系统快照</span><span class="pill safe">只读备份</span></div>'+
        '</div>'+
        ((lk.services||[]).length?'<div class="muted" style="text-align:left;margin-bottom:8px"><b>可疑服务</b><br>'+
          (lk.services||[]).map(function(x){return '· '+A.esc(x);}).join('<br>')+'</div>':'')+
        '<div class="muted" style="text-align:left">'+A.esc(lk.advice||'')+'</div>'+
        '<div class="muted" style="text-align:left;margin-top:8px"><b>备份位置</b><br>'+A.esc(sn.backupDir||'')+
        '<br><span style="font-size:11px">'+A.esc(sn.restoreNote||'检测到变更会阻止并提示，但不会自动写回 boot / 基带分区，避免变砖。')+'</span></div>',
      actions:[{label:'关闭',act:'cancel',style:'ghost'},
        {label:'关闭可疑权限',act:'locker-settings',style:'primary'}]};
  };
  DLG.diagnostics = function () {
    var r = S.data.diag;
    var body;
    if (!r) {
      body = '<div class="muted">正在逐项读取本机真实状态…</div>'+
        '<div class="progress"><div class="progress-bar" style="width:35%"></div></div>';
    } else if (!r.ok) {
      body = '<div class="note warn">'+A.esc(r.message||'自检失败')+'</div>'+
        (r.items||[]).map(diagRow).join('');
    } else {
      body = '<div class="note '+(r.rooted?'':'warn')+'">'+A.esc(r.message||'')+
        ' · '+A.esc(r.at||'')+' · '+ (r.ms||0) +'ms</div>'+
        (r.items||[]).map(diagRow).join('')+
        '<div class="muted" style="margin-top:8px;font-size:11px">以上为 Java 原生层逐项真实读数；'+
        '若某项显示失败原因，说明该项被系统或 Root 管理器限制，其余项不受影响。</div>';
    }
    return {title:'底层自检', icon:'radar', left:true, body:body,
      actions:[{label:'关闭',act:'cancel',style:'ghost'},{label:'重新自检',act:'diag',style:'primary'}]};
  };
  function diagRow(x) {
    return '<div class="card flat" style="text-align:left;margin:0 0 8px">'+
      '<div class="flex-between"><span class="strong">'+A.esc(x.title)+'</span>'+
      '<span class="pill '+(x.ok?'safe':'high')+'">'+(x.ok?'正常':'失败')+'</span></div>'+
      '<div class="muted" style="font-size:11px;margin-top:4px;word-break:break-all">'+A.esc(x.value)+'</div>'+
      (x.error?'<div class="muted" style="font-size:11px;color:#c2410c">原因：'+A.esc(x.error)+'</div>':'')+
      '</div>';
  }
  DLG['clean-rule'] = function (d) {
    var s = S.data.cleanRuleScan || {}, items = s.items || [], sel = S.data.cleanRuleSelected || {};
    var picked = Object.keys(sel).filter(function(k){return sel[k];});
    return {title:'规则清理 · '+A.esc(d.title||s.title||''), icon:'auto_delete', left:true,
      body:'<div class="muted" style="margin-bottom:8px">'+A.esc(s.message||'正在扫描…')+
        '（共 '+items.length+' 项 · '+A.fmtSize(s.size||0)+'）'+
        '<br>需要逐项勾选后才会删除，绝不自动清理。</div>'+
        (items.length ? items.map(function(x){
          return '<div class="opt '+(sel[x.path]?'on':'')+'" data-act="clean-toggle" data-id="'+A.esc(x.path)+'">'+
            '<div class="opt-ic">'+A.ic('download','lg')+'</div>'+
            '<div><div class="opt-title" style="font-size:12px;word-break:break-all">'+A.esc(x.name||x.path)+'</div>'+
            '<div class="opt-desc">'+A.fmtSize(x.size||0)+'</div></div>'+
            '<span class="pill '+(sel[x.path]?'brand':'')+'">'+(sel[x.path]?'已选':'未选')+'</span></div>';
        }).join('') : '<div class="empty">'+A.ic('auto_delete')+'该规则下没有可清理的临时文件</div>'),
      actions:[{label:'关闭',act:'cancel',style:'ghost'},
        {label:'确认清理选中 ('+picked.length+')',act:'clean-confirm',style:'primary'}]};
  };

  /* ================= 更新检测 ================= */
  function openUpdate() {
    A.openDlg('update');
    runUpdateCheck(false);
  }
  /** silent=true 用于「每次打开 / 后台回来 / 每小时后台检测」：不弹窗、不打断界面；
   *  自动与手动走的是同一个 checkUpdate，因此都是把每一个镜像站都检测一遍。 */
  function runUpdateCheck(forceMirror, silent) {
    if (!silent) { S.data.update = null; S.data.updateLoading = true; A.render(); }
    else S.data.autoChecking = true;
    return A.call('checkUpdate', {forceMirror: !!forceMirror}).then(function (r) {
      S.data.update = r || {ok:false, message:'检测无返回'};
      S.data.updateLoading = false; S.data.autoChecking = false;
      A.render();
      if (!silent && !S.data.update.ok) A.toast('全部更新源均未连上，可点「切换镜像重试」');
      if (silent && S.data.update.ok && S.data.update.hasUpdate)
        A.toast('发现新版本 v'+S.data.update.latest+'，可在「我的 → 检查更新」查看');
    });
  }
  A.autoCheckUpdate = function () {
    // 正在手动检测或弹窗开着时，不让自动结果覆盖界面
    if (S.data.updateLoading || S.data.autoChecking || S.dlg === 'update') return;
    return runUpdateCheck(false, true);
  };

  /* ================= 交互 ================= */
  function scanAnim() {
    S.scanning = true; S.scanPct = 0; A.render();
    var t = setInterval(function () {
      S.scanPct = Math.min(92, S.scanPct + 9);
      var bar = document.querySelector('.progress-bar');
      if (bar) bar.style.width = S.scanPct + '%';
    }, 140);
    return t;
  }

  function handleDlg(v) {
    var d = S.dlgData || {};
    A.closeDlg();
    switch (v) {
      case 'cancel': case 'update_close': return;
      case 'uninstall_confirm':
        A.call('uninstall', {pkg:d.pkg}).then(function () {
          A.toast('已打开系统卸载确认页'); A.load(S.page);
        }); return;
      case 'root_confirm': A.call('refreshRoot').then(function (r) {
        A.toast(r.rooted ? 'Root 可用：'+r.method : (r.method||'未检测到 Root 环境')+'，本 App 不会提权');
        A.load(S.page === 'settings' ? 'settings' : S.page);
      }); return;
      case 'wifi_confirm': A.call('requestWifi').then(function () {
        A.toast(A.NATIVE?'正在申请系统权限':'演示授权已记录，可扫描热点'); A.load('net');
      }); return;
      case 'self_confirm': A.call('selfDestruct').then(function () {
        A.toast('安全屋已停止，运行记录已清空'); A.load('house');
      }); return;
      case 'logs_confirm': A.call('clearLogs').then(function () {
        A.toast('安全日志已清空'); A.load('logs'); A.load('me');
      }); return;
      case 'plugin_confirm': A.call('installPlugin', {id:d.id}).then(function (r) {
        A.toast(r.ok ? (r.note || '插件已启用') : '启用失败'); A.load('plugins'); A.load('vault');
      }); return;
      case 'update_open': openUpdate(); return;
      case 'update_recheck': runUpdateCheck(false); return;
      case 'update_mirror': runUpdateCheck(true); A.toast('正在逐个探测国内镜像…'); return;
      case 'update_download': A.call('downloadUpdate', {apkUrl:(S.data.update||{}).apkUrl||''})
        .then(function (r) { A.toast(r.ok ? r.message : ('下载失败：'+(r.error||''))); }); return;
      case 'diag': S.data.diag = null; A.openDlg('diagnostics');
        A.call('diagnostics').then(function (r) { S.data.diag = r; A.render(); }); return;
      case 'guard-info': A.call('getSnapshot').then(function (r) {
        S.data.snapshot = r; A.openDlg('guard-info');
      }); return;
      case 'sh-allow': A.call('shAllow', {path:d.path}).then(function (r) { A.toast(r.message||'已放行'); }); return;
      case 'sh-block': A.call('shBlock', {path:d.path}).then(function (r) { A.toast(r.message||'已阻止'); }); return;
      case 'clean-confirm': {
        var sel = S.data.cleanRuleSelected || {}, picked = Object.keys(sel).filter(function (k) { return sel[k]; });
        if (!picked.length) { A.toast('请先勾选要清理的文件'); return; }
        A.call('applyCleanRule', {ruleId:d.ruleId, selected:picked}).then(function (r) {
          A.toast(r.message || '清理完成'); S.data.cleanRuleSelected = {}; A.load('clean');
        }); return;
      }
    }
  }

  A.onAct = function (act, el) {
    var v = el.getAttribute('data-v'), key = el.getAttribute('data-key'),
        id = el.getAttribute('data-id'), page = el.getAttribute('data-page'),
        pkg = el.getAttribute('data-pkg'), title = el.getAttribute('data-title');
    switch (act) {
      case 'back': A.back(); break;
      case 'tab': A.go(page); break;
      case 'go':
        if (page === 'root') { A.openDlg('root'); return; }
        if (page === 'more') { A.openDlg('more'); return; }
        A.go(page); break;
      case 'perm': A.call('requestPermission', {key:key}).then(function (r) {
        A.toast(r.note || (A.NATIVE ? '已打开系统设置/权限申请' : '演示授权已记录'));
        A.load('perm');
      }); break;
      case 'finish-setup': A.call('finishSetup').then(function () { A.go('home'); }); break;
      case 'skip-setup': A.go('home'); break;
      case 'scan-now': {
        if (S.scanning) return;
        var t = scanAnim();
        A.call('scan').then(function (r) {
          clearInterval(t); S.scanning = false; S.scanPct = 100;
          S.data.scan = r; r.riskCount = (r.highCount||0)+(r.mediumCount||0);
          if (S.data.home) { S.data.home.score=r.score; S.data.home.riskCount=r.riskCount;
            S.data.home.lastScan=(r.date||'')+' '+(r.time||''); S.data.home.recent=(r.risks||[]).slice(0,3); }
          A.render();
          // 病毒查杀同时扫描所有 .sh；只要命中 rm 等危险指令就直接弹窗
          A.call('scanSh').then(function (sh) {
            S.data.sh = sh || {};
            if (sh && sh.ok && (sh.dangerCount||0) > 0) A.openDlg('sh-danger', sh);
            else A.openDlg('scan-result', {score:r.score,scannedCount:r.scannedCount,riskCount:r.riskCount});
          });
        });
        break;
      }
      case 'scan-filter': S.filter = v; A.render(); break;
      case 'clear-risks': A.call('clearAllRisks').then(function (r) {
        A.toast('已处理 '+(r.count||0)+' 项风险，清理缓存 '+A.fmtSize(r.freed||0));
        A.load(S.page === 'scan' ? 'scan' : 'home');
      }); break;
      case 'uninstall': A.openDlg('uninstall', {pkg:pkg,title:title}); break;
      case 'shield-mode': A.openDlg('shield-mode'); break;
      case 'shake-mode': A.openDlg('shake-mode'); break;
      case 'shake-pick': A.call('setShakeMode', {mode:v}).then(function (r) {
        A.closeDlg();
        A.toast('摇一摇灵敏度已切换'); A.load('house');
      }); break;
      case 'shield-pick': A.call('setShield', {mode:v}).then(function (r) {
        if (!r.ok) { A.toast(r.error || '切换失败'); return; }
        A.closeDlg(); A.toast('安全护盾已切换'); A.load('home');
      }); break;
      case 'root': A.openDlg('root'); break;
      case 'diag': S.data.diag = null; A.openDlg('diagnostics');
        A.call('diagnostics').then(function (r) { S.data.diag = r; A.render(); }); break;
      case 'me-item':
        if (page === 'update') openUpdate();
        else if (page === 'about') A.openDlg('about');
        else if (page === 'diag') A.onAct('diag', el({}));
        else A.go(page);
        break;
      case 'load': A.load(page); break;
      case 'scan-sh': A.call('scanSh').then(function (r) {
        S.data.sh = r; A.toast(r.ok ? ('已扫描 '+(r.scannedCount||0)+' 个 .sh 脚本，发现 '+(r.dangerCount||0)+' 个含危险指令') : '扫描失败');
        if (r.ok && (r.dangerCount||0) > 0) A.openDlg('sh-danger', r);
      }); break;
      case 'download-rules': {
        if (S.data.rulesDownloading) return;
        S.data.rulesDownloading = true; A.render();
        A.call('downloadCleanRules').then(function (r) {
          S.data.rulesDownloading = false;
          A.toast(r.ok ? r.message : ('下载失败：'+(r.message||'')));
          A.load('clean');
        }); break;
      }
      case 'clean-rule': A.call('scanCleanRule', {ruleId:id}).then(function (r) {
        S.data.cleanRuleScan = r; S.data.cleanRuleSelected = {};
        A.openDlg('clean-rule', {ruleId:id, title:r.title||''});
      }); break;
      case 'clean-toggle': {
        var sel = S.data.cleanRuleSelected || {}; sel[id] = !sel[id];
        S.data.cleanRuleSelected = sel; A.render(); break;
      }
      case 'guard-info': A.call('getSnapshot').then(function (r) {
        S.data.snapshot = r; A.openDlg('guard-info');
      }); break;
      case 'locker-settings': A.call('openAccessibility').then(function () {
        A.toast('已打开系统无障碍设置，请关闭可疑服务');
      }); break;
      case 'clear-cache': A.call('clearCache').then(function (r) {
        A.toast('已清理本应用缓存 '+r.text); A.load('clean');
      }); break;
      case 'wifi-perm': A.openDlg('wifi-perm'); break;
      case 'scan-wifi': A.call('scanWifi').then(function (r) {
        S.data.wifi = r; A.render();
        A.toast(r.permitted ? (r.reason||('扫描到 '+(r.list||[]).length+' 个热点')) : (r.reason||'需要先申请 WiFi 检测权限'));
      }); break;
      case 'house-start': A.call('startHouse').then(function (r) {
        A.toast(r && r.ok ? '安全屋已启动' : ('启动失败：' + ((r && r.error) || '未知原因')));
        A.load('house');
      }); break;
      case 'simulate-shake': A.call('simulateShake'); break;
      case 'self-destruct': A.openDlg('self-destruct'); break;
      case 'plugin': {
        if (el.getAttribute('data-install') === '1') {
          var name = ((S.data.plugins||{}).list||[]).filter(function(p){return p.id===id;})[0];
          A.openDlg('plugin-install', {id:id, name:name?name.name:''});
        } else {
          A.call('uninstallPlugin', {id:id}).then(function () { A.toast('插件已停用'); A.load('plugins'); A.load('vault'); });
        }
        break;
      }
      case 'log-filter': S.logsFilter = v; A.load('logs'); break;
      case 'clear-logs': A.openDlg('clear-logs'); break;
      case 'toggle-setting': {
        var st = S.data.settings && S.data.settings.settings;
        if (!st) return;
        if (key === 'rootDeep' && !(S.data.root||{}).rooted) { A.toast('Root 深度扫描需要 Root 权限'); return; }
        st[key] = !st[key]; A.render(); break;
      }
      case 'save-settings': A.call('saveSettings', {settings:(S.data.settings||{}).settings||{}})
        .then(function () { A.toast('设置已保存并生效'); A.load('settings'); }); break;
      case 'reset-settings': A.call('resetSettings').then(function (r) {
        S.data.settings = {settings:r.settings}; A.toast('已恢复默认设置'); A.render();
      }); break;
      case 'vault-import': A.call('openFilePicker').then(function () {
        if (!A.NATIVE) { A.toast('已加密存入：演示照片.jpg'); A.load('vault'); }
      }); break;
      case 'vault-delete': A.call('vaultDelete', {id:id}).then(function () { A.toast('已删除加密文件'); A.load('vault'); }); break;
      case 'vault-export': A.call('vaultExport', {id:id}).then(function (r) {
        A.toast(r.ok ? '已解密导出到：'+r.path : ('导出失败：'+(r.error||'')));
      }); break;
      case 'emergency-kill': A.call('scan').then(function () { A.toast('已执行本地规则查杀'); A.go('scan'); }); break;
      case 'emergency-close': A.go('house'); break;
      case 'more-go': A.closeDlg(); A.go(page); break;
      case 'mask': A.closeDlg(); break;
      case 'dlg': handleDlg(v); break;
    }
  };

  document.addEventListener('click', function (e) {
    var el = e.target.closest('[data-act]');
    if (!el) return;
    if (el.getAttribute('data-stop')) return;
    if (el.getAttribute('data-act') === 'mask' && e.target.closest('.sheet')) return;
    A.onAct(el.getAttribute('data-act'), el);
  }, false);

  A.boot();
})();
