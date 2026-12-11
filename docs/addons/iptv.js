// ==AlRaadAddon==
// @name IPTV
// @version 1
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

var CHANNELS_KEY = 'channels.v1';
var SOURCE_KEY = 'source.v1';
var PER_ROW = 20;
var MAX_ROWS = 8;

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

function parseM3u(text) {
  var lines = String(text).split(/\r?\n/);
  var channels = [];
  var pending = null;
  for (var i = 0; i < lines.length; i++) {
    var line = lines[i].trim();
    if (!line) continue;
    if (line.indexOf('#EXTINF') === 0) {
      var group = /group-title="([^"]*)"/i.exec(line);
      var logo = /tvg-logo="([^"]*)"/i.exec(line);
      pending = {
        name: clean(line.substring(line.lastIndexOf(',') + 1)) || 'قناة',
        group: group ? clean(group[1]) : '',
        logo: logo ? logo[1].trim() : ''
      };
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

function loadChannels() {
  var cached = AlRaadAddon.storage.get(CHANNELS_KEY, '');
  if (cached) {
    try {
      var stored = JSON.parse(cached);
      if (stored && stored.length) return stored;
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
  AlRaadAddon.storage.set(CHANNELS_KEY, JSON.stringify(channels));
  AlRaadAddon.storage.set(SOURCE_KEY, source);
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
  var rows = [];
  for (var j = 0; j < order.length && rows.length < MAX_ROWS; j++) {
    var list = groups[order[j]].slice(0, PER_ROW).map(itemOf);
    if (list.length) rows.push({ title: order[j], items: list });
  }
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
  return [{ url: target, label: channel.name, format: format }];
}
