// ==AlRaadAddon==
// @name ايجي ديد
// @version 1
// @hosts egydead.life, *.egydead.life, streamhg.com, *.streamhg.com, wishembed.pro, *.wishembed.pro, dwish.net, *.dwish.net, embedwish.com, *.embedwish.com
// @types Movie,TvSeries
// @provides home,detail,streams
// ==/AlRaadAddon==

// النموذج: إضافة EgyDead مفتوحة المصدر من re-3arabi
// (Egydead/src/main/kotlin/com/egydead/egydeadProvider.kt). نفس المسار:
// الرئيسية من /h2/ بمُحدِّدات section.main-section و li.movieItem، والتفاصيل من
// وسوم og وصفحة العمل، وروابط التشغيل من صفحة المشاهدة (?view=watch) ثم من صفحة
// السيرفر المدمج.
//
// الموقع بيحمي نفسه بـ Cloudflare: التطبيق بيحل التحدي مرة واحدة في WebView مخفي،
// والكوكي اللي بيطلع منه بيتبعت مع كل طلب هنا — فمفيش كوكي متخزن في الملف ده.

var SITE = 'https://egydead.life';
var HEADERS = { 'Accept-Language': 'ar,en;q=0.8' };

function html(url) {
  return AlRaadAddon.http.get(url, HEADERS);
}

function clean(text) {
  return String(text || '')
    .replace(/<[^>]*>/g, ' ')
    .replace(/&nbsp;/g, ' ')
    .replace(/&amp;/g, '&')
    .replace(/&quot;/g, '"')
    .replace(/&#39;/g, "'")
    .replace(/\s+/g, ' ')
    .trim();
}

function absolute(url, base) {
  var value = String(url || '').trim();
  if (!value) return '';
  if (/^https?:\/\//i.test(value)) return value;
  if (value.indexOf('//') === 0) return 'https:' + value;
  if (value.charAt(0) === '/') return SITE + value;
  return SITE + '/' + value;
}

function meta(htmlText, property) {
  var found = new RegExp('<meta[^>]+(?:property|name)=["\']' + property + '["\'][^>]+content=["\']([^"\']*)["\']', 'i').exec(htmlText);
  return found ? clean(found[1]) : '';
}

function itemsIn(block) {
  var items = [];
  var pattern = /<li[^>]*class="[^"]*movieItem[^"]*"[^>]*>([\s\S]*?)<\/li>/gi;
  var match = pattern.exec(block);
  while (match !== null) {
    var inner = match[1];
    var href = /<a[^>]+href="([^"]+)"/i.exec(inner);
    var title = /<h1[^>]*class="[^"]*BottomTitle[^"]*"[^>]*>([\s\S]*?)<\/h1>/i.exec(inner);
    var image = /<img[^>]+(?:data-src|src)="([^"]+)"/i.exec(inner);
    if (href && title) {
      items.push({
        title: clean(title[1]),
        url: absolute(href[1]),
        poster: image ? absolute(image[1]) : '',
        description: ''
      });
    }
    match = pattern.exec(block);
  }
  return items;
}

function home() {
  var page = html(SITE + '/h2/');
  var rows = [];
  var sections = page.split(/<section[^>]*class="[^"]*main-section[^"]*"/i);
  for (var i = 1; i < sections.length && rows.length < 8; i++) {
    var block = sections[i];
    var title = /<h1[^>]*class="[^"]*TitleMaster[^"]*"[^>]*>([\s\S]*?)<\/h1>/i.exec(block);
    var items = itemsIn(block).slice(0, 20);
    if (items.length) {
      rows.push({ title: title ? clean(title[1]) : 'قسم ' + i, items: items });
    }
  }
  if (!rows.length) {
    var fallback = itemsIn(page).slice(0, 20);
    if (fallback.length) rows.push({ title: 'أحدث الإضافات', items: fallback });
  }
  AlRaadAddon.log('صفوف: ' + rows.length);
  return { rows: rows };
}

function episodesOf(page) {
  var episodes = [];
  var list = /<div[^>]*class="[^"]*(?:EpsList|episodes-list)[^"]*"[^>]*>([\s\S]*?)<\/div>/i.exec(page);
  if (!list) return episodes;
  var pattern = /<a[^>]+href="([^"]+)"[^>]*>([\s\S]{0,200}?)<\/a>/gi;
  var match = pattern.exec(list[1]);
  while (match !== null) {
    var url = absolute(match[1]);
    var title = clean(match[2]);
    if (url && title && url.indexOf('/season/') < 0) {
      episodes.push({ title: title, url: url });
    }
    match = pattern.exec(list[1]);
  }
  return episodes;
}

function detail(url) {
  var page = html(url);
  var title = meta(page, 'og:title') || clean((/<title[^>]*>([\s\S]*?)<\/title>/i.exec(page) || ['', ''])[1]);
  var description = meta(page, 'og:description');
  if (!description) {
    var story = /<div[^>]*class="[^"]*singleStory[^"]*"[^>]*>([\s\S]*?)<\/div>/i.exec(page);
    if (story) description = clean(story[1]).slice(0, 600);
  }
  var year = /السنه[\s\S]{0,80}?<a[^>]*>(\d{4})<\/a>/i.exec(page);
  var episodes = episodesOf(page);
  return {
    title: title,
    url: url,
    poster: meta(page, 'og:image'),
    description: description,
    year: year ? year[1] : '',
    genres: [],
    episodes: episodes
  };
}

// سلسلة الاستخراج: صفحة المشاهدة ← السيرفرات ← صفحة السيرفر ← رابط التشغيل.
// صفحة المشاهدة بتفتح بـ POST زي ما الإضافة الأصلية بتعمل.
function watchPage(url) {
  var watchUrl = url + (url.indexOf('?') >= 0 ? '&' : '?') + 'view=watch';
  var page = AlRaadAddon.http.post(watchUrl, 'View=1', HEADERS);
  var servers = [];
  var pattern = /<li[^>]*>([\s\S]{0,400}?)<\/li>/gi;
  var match = pattern.exec(page);
  while (match !== null) {
    var inner = match[1];
    var href = /href="([^"]+)"/i.exec(inner);
    if (href && /https?:\/\//i.test(absolute(href[1]))) {
      var name = clean((/<p[^>]*>([\s\S]*?)<\/p>/i.exec(inner) || ['', ''])[1]);
      servers.push({ url: absolute(href[1]), name: name });
    }
    match = pattern.exec(page);
  }
  return servers;
}

function streams(url) {
  var servers = watchPage(url);
  AlRaadAddon.log('سيرفرات: ' + servers.length);
  var links = [];
  for (var i = 0; i < servers.length && links.length < 4; i++) {
    var server = servers[i];
    var embed;
    try {
      embed = html(server.url);
    } catch (error) {
      AlRaadAddon.log('سيرفر مش راضي يفتح: ' + server.url + ' — ' + error);
      continue;
    }
    var found = String(embed).match(/https?:\/\/[^"'\s\\]+\.(?:m3u8|mp4)[^"'\s\\]*/gi) || [];
    for (var j = 0; j < found.length; j++) {
      links.push({
        url: found[j].replace(/\\\//g, '/'),
        label: server.name || 'سيرفر',
        format: /\.m3u8/i.test(found[j]) ? 'hls' : 'mp4',
        headers: { 'Referer': server.url }
      });
    }
  }
  return links;
}
