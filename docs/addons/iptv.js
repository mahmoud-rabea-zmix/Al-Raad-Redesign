// ==AlRaadAddon==
// @name IPTV
// @version 2
// @hosts iptv-org.github.io
// @types TvSeries,Movie
// @provides home,detail,streams
// @setting m3u|رابط قائمة M3U|url|
// @setting server|سيرفر Xtream|url|
// @setting username|اسم المستخدم|text|
// @setting password|كلمة المرور|password|
// ==/AlRaadAddon==

// قنوات IPTV من مصدرين، وانت تختار واحد منهم من إعدادات الإضافة:
// 1) رابط قائمة M3U جاهزة.
// 2) Xtream Codes: سيرفر + اسم مستخدم + كلمة مرور.
//
// القيم بتتخزن في مساحة الإضافة دي لوحدها على الجهاز. الملف ده مش بيطبعها ولا بيبعتها
// لأي مكان، والطلب بيتعمل للمضيف اللي انت كتبته في الإعدادات بس.

var CHANNELS_KEY = 'channels.v2';
var STAMP_KEY = 'stamp.v2';
var SOURCE_KEY = 'source.v2';

function setting(key) {
  var value = AlRaadAddon.storage.get(key, '');
  return value === null || value === undefined ? '' : String(value).trim();
}

function clean(text) {
  return String(text || '').replace(/\s+/g, ' ').trim();
}

function base(server) {
  return String(server || '').replace(/\/+$/, '');
}

// ---------- M3U ----------

function titleOf(line) {
  // العنوان هو اللي بعد أول فاصلة بره علامات التنصيص، مش آخر فاصلة.
  var inQuotes = false;
  for (var i = 0; i < line.length; i++) {
    var character = line.charAt(i);
    if (character === '"') {
      inQuotes = !inQuotes;
    } else if (character === ',' && !inQuotes) {
      return clean(line.substring(i + 1));
    }
  }
  return '';
}

function attributesOf(line) {
  var attributes = {};
  var pattern = /([\w-]+)="([^"]*)"/g;
  var match = pattern.exec(line);
  while (match !== null) {
    attributes[match[1].toLowerCase()] = match[2];
    match = pattern.exec(line);
  }
  return attributes;
}

function parseM3u(text) {
  var lines = String(text).split(/\r?\n/);
  var channels = [];
  var pending = null;
  var lastGroup = '';
  for (var i = 0; i < lines.length; i++) {
    var line = lines[i].trim();
    if (!line) continue;
    if (line.indexOf('#EXTINF') === 0) {
      var attributes = attributesOf(line);
      pending = {
        name: titleOf(line) || clean(attributes['tvg-name']) || 'قناة',
        group: clean(attributes['group-title']) || lastGroup,
        logo: String(attributes['tvg-logo'] || '').trim(),
        headers: {}
      };
    } else if (line.indexOf('#EXTGRP:') === 0) {
      // #EXTGRP بيحدد القسم لما EXTINF مفيهوش group-title، وبيجي قبل EXTINF أو بعده.
      lastGroup = clean(line.substring('#EXTGRP:'.length));
      if (pending) pending.group = lastGroup || pending.group;
    } else if (line.indexOf('#EXTVLCOPT:') === 0 && pending) {
      // كتير من قوايم IPTV بتحدد User-Agent أو Referer لكل قناة.
      var option = line.substring('#EXTVLCOPT:'.length);
      var split = option.indexOf('=');
      var key = (split > 0 ? option.substring(0, split) : '').trim().toLowerCase();
      var value = split > 0 ? option.substring(split + 1).trim() : '';
      if (key === 'http-user-agent') pending.headers['User-Agent'] = value;
      if (key === 'http-referrer' || key === 'http-referer') pending.headers['Referer'] = value;
    } else if (line.charAt(0) !== '#' && pending) {
      pending.url = line;
      pending.id = 'm3u-' + channels.length;
      channels.push(pending);
      pending = null;
    }
  }
  return channels;
}

function m3uChannels(link) {
  var text = AlRaadAddon.http.get(link);
  var channels = parseM3u(text);
  AlRaadAddon.log('قنوات في القائمة: ' + channels.length);
  return channels;
}

// ---------- Xtream Codes ----------

function xtreamApi(server, username, password, action) {
  return (
    base(server) +
    '/player_api.php?username=' + encodeURIComponent(username) +
    '&password=' + encodeURIComponent(password) +
    (action ? '&action=' + action : '')
  );
}

function xtreamChannels(server, username, password) {
  var categories = AlRaadAddon.http.json(xtreamApi(server, username, password, 'get_live_categories')) || [];
  var names = {};
  for (var i = 0; i < categories.length; i++) {
    names[String(categories[i].category_id)] = clean(categories[i].category_name);
  }
  var live = AlRaadAddon.http.json(xtreamApi(server, username, password, 'get_live_streams')) || [];
  var channels = [];
  for (var j = 0; j < live.length; j++) {
    var entry = live[j] || {};
    var id = String(entry.stream_id || '');
    if (!id) continue;
    // الرابط بيتكوّن وقت التشغيل بس، ومش بيتخزن.
    channels.push({
      id: 'xt-' + id,
      name: clean(entry.name) || ('قناة ' + id),
      group: names[String(entry.category_id)] || 'قنوات',
      logo: entry.stream_icon || '',
      url: ''
    });
  }
  AlRaadAddon.log('قنوات Xtream: ' + channels.length);
  return channels;
}

function xtreamStreamUrl(id) {
  var server = setting('server');
  var username = setting('username');
  var password = setting('password');
  return base(server) + '/live/' + encodeURIComponent(username) + '/' + encodeURIComponent(password) + '/' + id + '.m3u8';
}

// ---------- المشترك ----------

function hash(text) {
  var value = 5381;
  for (var i = 0; i < text.length; i++) value = ((value << 5) + value + text.charCodeAt(i)) | 0;
  return String(value);
}

function settingsStamp() {
  return hash([setting('m3u'), setting('server'), setting('username'), setting('password')].join('|'));
}

// القائمة بتتخزن مضغوطة (مصفوفات) عشان قوايم كبيرة متتقلش على التخزين.
var CACHE_LIMIT = 6 * 1024 * 1024;

function packChannels(channels) {
  var packed = [];
  for (var i = 0; i < channels.length; i++) {
    var channel = channels[i];
    var headers = channel.headers && Object.keys(channel.headers).length ? JSON.stringify(channel.headers) : '';
    packed.push([channel.id, channel.name, channel.group, channel.logo || '', channel.url || '', headers]);
  }
  return packed;
}

function unpackChannels(packed) {
  var channels = [];
  for (var i = 0; i < packed.length; i++) {
    var row = packed[i];
    if (!row) continue;
    var headers = {};
    if (row[5]) {
      try {
        headers = JSON.parse(row[5]);
      } catch (error) {
        headers = {};
      }
    }
    channels.push({ id: row[0], name: row[1], group: row[2], logo: row[3], url: row[4], headers: headers });
  }
  return channels;
}

function loadChannels() {
  var stamp = settingsStamp();
  var cached = AlRaadAddon.storage.get(CHANNELS_KEY, '');
  // القائمة المحفوظة بتترمي أول ما أي إعداد يتغير، وإلا هتفضل قائمة قديمة.
  if (cached && AlRaadAddon.storage.get(STAMP_KEY, '') !== stamp) cached = '';
  if (cached) {
    try {
      var stored = JSON.parse(cached);
      if (stored && stored.length) return stored[0] && stored[0].id ? stored : unpackChannels(stored);
    } catch (error) {
      AlRaadAddon.log('الكاش مش مقروء، هنحمّل من جديد');
    }
  }
  var m3u = setting('m3u');
  var channels = [];
  var source = '';
  if (m3u) {
    channels = m3uChannels(m3u);
    source = 'm3u';
  } else if (setting('server') && setting('username') && setting('password')) {
    channels = xtreamChannels(setting('server'), setting('username'), setting('password'));
    source = 'xtream';
  }
  var packed = JSON.stringify(packChannels(channels));
  if (packed.length <= CACHE_LIMIT) {
    AlRaadAddon.storage.set(CHANNELS_KEY, packed);
    AlRaadAddon.storage.set(SOURCE_KEY, source);
    AlRaadAddon.storage.set(STAMP_KEY, stamp);
  } else {
    // قائمة أضخم من إن التخزين يستوعبها: بتتحفظ الأقسام بس، والقناة بتتحمّل عند الطلب.
    AlRaadAddon.storage.set(CHANNELS_KEY, '');
    AlRaadAddon.log('القائمة كبيرة أوي على التخزين: ' + packed.length);
  }
  return channels;
}

function byId(channels, id) {
  for (var i = 0; i < channels.length; i++) {
    if (channels[i].id === id) return channels[i];
  }
  return null;
}

function itemOf(channel) {
  return { title: channel.name, url: channel.id, poster: channel.logo, description: channel.group };
}

function home() {
  var channels = loadChannels();
  if (!channels.length) {
    return {
      rows: [
        {
          title: 'الإعدادات مطلوبة',
          items: [
            {
              title: 'افتح إعدادات الإضافة وحط رابط M3U أو بيانات Xtream',
              url: 'setup',
              description: 'من الإضافات، دوس «إعدادات» جنب اسم الإضافة'
            }
          ]
        }
      ]
    };
  }
  var groups = {};
  var order = [];
  for (var i = 0; i < channels.length; i++) {
    var key = channels[i].group || 'بدون تصنيف';
    if (!groups[key]) {
      groups[key] = [];
      order.push(key);
    }
    groups[key].push(channels[i]);
  }
  // أكبر الأقسام الأول، و«بدون تصنيف» آخر واحد.
  order.sort(function (a, b) {
    var none = a === 'بدون تصنيف' ? 1 : 0;
    var noneB = b === 'بدون تصنيف' ? 1 : 0;
    if (none !== noneB) return none - noneB;
    return groups[b].length - groups[a].length;
  });
  // كل الأقسام وكل القنوات، من غير أي سقف: القائمة كلها بتوصل للتطبيق.
  var rows = [];
  for (var j = 0; j < order.length; j++) {
    var list = groups[order[j]].map(itemOf);
    if (list.length) rows.push({ title: order[j], items: list });
  }
  AlRaadAddon.log('أقسام: ' + rows.length + ' — قنوات: ' + channels.length);
  return { rows: rows };
}

function detail(url) {
  if (url === 'setup') {
    return {
      title: 'الإعدادات مطلوبة',
      url: url,
      description: 'افتح الإضافات، دوس «إعدادات» جنب IPTV، وحط رابط قائمة M3U أو بيانات Xtream. القيم بتفضل على الجهاز.',
      episodes: []
    };
  }
  var channel = byId(loadChannels(), String(url));
  if (!channel) return { title: 'قناة', url: url, description: '', episodes: [] };
  return {
    title: channel.name,
    url: url,
    poster: channel.logo,
    description: channel.group,
    episodes: []
  };
}

function streams(url) {
  if (url === 'setup') return [];
  var channel = byId(loadChannels(), String(url));
  if (!channel) return [];
  var target = channel.id.indexOf('xt-') === 0 ? xtreamStreamUrl(channel.id.substring(3)) : channel.url;
  if (!target) return [];
  var format = /\.m3u8(\?|$)/i.test(target) ? 'hls' : /\.mp4(\?|$)/i.test(target) ? 'mp4' : 'hls';
  var link = { url: target, label: channel.name, format: format };
  if (channel.headers && Object.keys(channel.headers).length) link.headers = channel.headers;
  return [link];
}
