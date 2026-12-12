// ==AlRaadAddon==
// @name ماي سيما
// @version 3
// @hosts mycima.recipes, *.mycima.recipes, mycima.directory, *.mycima.directory, govid.live, *.govid.live
// @types Movie,TvSeries
// @provides home,detail,streams,search
// ==/AlRaadAddon==

// النموذج: إضافة MyCimaProvider مفتوحة المصدر من re-3arabi
// (MyCimaProvider/src/main/kotlin/com/mycima/MyCimaProvider.kt): بتقرا الصفحات
// العادية (GridItem / Thumb--GridItem) للقوائم، وصفحة العمل للتفاصيل، و ul#watch
// لسيرفرات المشاهدة. هنا نفس المسار بالجافاسكربت، وبعد السيرفر بنكمل خطوة زيادة:
// صفحة السيرفر ← الإطار المدمج ← رابط m3u8 المستخرَج من الصفحة.
//
// الموقع مش بيحتاج تسجيل دخول ولا تحدي متصفح، والصفحات كلها HTML عادي.

var SITE = 'https://mycima.recipes';
var REFERER = 'https://govid.live/';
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
    .replace(/&laquo;/g, '«')
    .replace(/&raquo;/g, '»')
    .replace(/\s+/g, ' ')
    .trim();
}

function meta(htmlText, property) {
  var found = new RegExp('<meta[^>]+(?:property|name)=["\']' + property + '["\'][^>]+content=["\']([^"\']*)["\']', 'i').exec(htmlText);
  return found ? clean(found[1]) : '';
}

// كل بوستر في أي لستة: الرابط والعنوان والصورة. اللستة بتتقسّم على كارت كل عنصر.
function itemsOf(htmlText, limit) {
  var chunks = String(htmlText).split('<div class="GridItem">');
  var items = [];
  var seen = {};
  for (var i = 1; i < chunks.length; i++) {
    var chunk = chunks[i];
    var link = /<a[^>]+href="([^"]+)"/i.exec(chunk);
    if (!link) continue;
    var url = link[1];
    if (seen[url]) continue;
    var title = '';
    var titled = /<a[^>]+title="([^"]*)"/i.exec(chunk);
    if (titled) title = clean(titled[1]);
    if (!title) {
      var strong = /<strong[^>]*>([\s\S]*?)<\/strong>/i.exec(chunk);
      if (strong) title = clean(strong[1]);
    }
    if (!title) continue;
    var image = /data-lazy-style="[^"]*url\(([^)]+)\)/i.exec(chunk) || /<img[^>]+src="([^"]+)"/i.exec(chunk);
    seen[url] = true;
    items.push({
      title: title,
      url: url,
      poster: image ? image[1].replace(/&amp;/g, '&').trim() : '',
      description: ''
    });
    if (limit && items.length >= limit) break;
  }
  return items;
}

function row(url, title, limit) {
  try {
    var items = itemsOf(html(url), limit);
    return items.length ? { title: title, items: items } : null;
  } catch (error) {
    AlRaadAddon.log('صف ' + title + ' مش راضي يتحمّل: ' + error);
    return null;
  }
}

function home() {
  var rows = [];
  var latest = row(SITE + '/', 'أحدث الإضافات', 30);
  if (latest) rows.push(latest);
  var movies = row(SITE + '/movies/', 'أفلام', 30);
  if (movies) rows.push(movies);
  var series = row(SITE + '/series/', 'مسلسلات', 30);
  if (series) rows.push(series);
  AlRaadAddon.log('صفوف: ' + rows.length);
  return { rows: rows };
}

// حلقات المسلسل: صفحة المسلسل بتحتوي قايمة الحلقات جوه div.EpisodesList (HTML عادي،
// من غير أي طلب زيادة). لو مفيش قايمة، نرجّع لستة فاضية والتطبيق يعرض العمل نفسه.
function decodeSlug(url) {
  var text = String(url || '');
  try {
    text = decodeURIComponent(text);
  } catch (error) {
    return text;
  }
  text = text.replace(/\/?$/, '');
  text = text.substring(text.lastIndexOf('/') + 1);
  return clean(text.replace(/-/g, ' '));
}

function episodesOf(htmlText, pageUrl) {
  var block = /<div[^>]*class="EpisodesList"[^>]*>/i.exec(String(htmlText));
  if (!block) return [];
  var from = block.index + block[0].length;
  var scope = String(htmlText).substring(from, from + 60000);
  var stop = scope.search(/<div[^>]*class="(?:Seasons|SeasonsList|Pagination|Comments)/i);
  if (stop > 0) scope = scope.substring(0, stop);
  var episodes = [];
  var seen = {};
  var pattern = /<a[^>]+href="([^"]+)"([^>]*)>/gi;
  var match = pattern.exec(scope);
  while (match !== null && episodes.length < 120) {
    var url = match[1];
    var rest = match[2] || '';
    if (url && url !== pageUrl && url.indexOf('/season/') < 0 && url.indexOf('#') !== 0 && !seen[url]) {
      seen[url] = true;
      var titled = /title="([^"]*)"/i.exec(rest);
      var title = titled ? clean(titled[1]) : '';
      if (!title) title = decodeSlug(url);
      if (title) episodes.push({ title: title, url: url });
    }
    match = pattern.exec(scope);
  }
  return episodes;
}

function detail(url) {
  var page = html(url);
  var title = meta(page, 'og:title') || clean((/<title[^>]*>([\s\S]*?)<\/title>/i.exec(page) || ['', ''])[1]);
  var description = meta(page, 'og:description');
  if (!description) {
    var story = /<div[^>]*class="[^"]*(?:StoryMovieContent|Story|story)[^"]*"[^>]*>([\s\S]*?)<\/div>/i.exec(page);
    if (story) description = clean(story[1]).slice(0, 700);
  }
  var year = /<span[^>]*class="year"[^>]*>\(?\s*(\d{4})\s*\)?/i.exec(page);
  var genres = [];
  var genreBlock = /<div[^>]*class="[^"]*StoryMovieTags[^"]*"[^>]*>([\s\S]*?)<\/div>/i.exec(page);
  if (genreBlock) {
    var genrePattern = /<a[^>]*>([\s\S]{1,40}?)<\/a>/g;
    var genreMatch = genrePattern.exec(genreBlock[1]);
    while (genreMatch !== null) {
      var value = clean(genreMatch[1]);
      if (value) genres.push(value);
      genreMatch = genrePattern.exec(genreBlock[1]);
    }
  }
  return {
    title: title,
    url: url,
    poster: meta(page, 'og:image') || meta(page, 'twitter:image') || (/(?:data-lazy-style|background-image)[^>]*url\(([^)]+)\)/i.exec(page) || ['', ''])[1].replace(/&amp;/g, ''),
    description: description,
    year: year ? year[1] : '',
    genres: genres,
    episodes: episodesOf(page, url)
  };
}

// البحث: صفحة البحث في الموقع بترسم النتايج بالجافاسكربت، لكن نفس البحث ليه تغذية RSS
// عادية (XML) على نفس المسار، ودي اللي بتشتغل بطلب عادي من غير متصفح ولا تحدي.
function searchItems(feedText, limit) {
  var items = [];
  var seen = {};
  var pattern = /<item>([\s\S]*?)<\/item>/gi;
  var match = pattern.exec(feedText);
  while (match !== null && items.length < limit) {
    var block = match[1];
    var title = clean((/<title>([\s\S]*?)<\/title>/i.exec(block) || ['', ''])[1]);
    var link = ((/<link>([\s\S]*?)<\/link>/i.exec(block) || ['', ''])[1] || '').trim();
    var description =
      clean((/<description>([\s\S]*?)<\/description>/i.exec(block) || ['', ''])[1])
        .replace(/The post[\s\S]*$/, '')
        .trim()
        .slice(0, 300);
    var image = /<img[^>]+src="([^"]+)"/i.exec(block);
    if (title && link && !seen[link]) {
      seen[link] = true;
      items.push({ title: title, url: link, poster: image ? image[1] : '', description: description });
    }
    match = pattern.exec(feedText);
  }
  return items;
}

function search(query) {
  var term = String(query || '').trim();
  if (!term) return [];
  var feed = html(SITE + '/search/' + encodeURIComponent(term) + '/feed/rss2/');
  var items = searchItems(feed, 24);
  AlRaadAddon.log('نتايج «' + term + '»: ' + items.length);
  return items;
}

// سلسلة الاستخراج: صفحة العمل ← سيرفر المشاهدة ← صفحة السيرفر ← الإطار ← رابط m3u8.
function watchServers(htmlText) {
  var servers = [];
  var list = /<ul[^>]*id="watch"[^>]*>([\s\S]*?)<\/ul>/i.exec(htmlText);
  var scope = list ? list[1] : htmlText;
  var pattern = /data-watch="([^"]+)"[^>]*>([\s\S]{0,120}?)<\/li>/gi;
  var match = pattern.exec(scope);
  while (match !== null) {
    servers.push({ url: match[1], name: clean(match[2]) });
    match = pattern.exec(scope);
  }
  if (!servers.length) {
    var any = /data-watch="([^"]+)"/gi.exec(scope);
    while (any !== null) {
      servers.push({ url: any[1], name: '' });
      any = /data-watch="([^"]+)"/gi.exec(scope);
    }
  }
  return servers;
}

function hexToText(value) {
  var out = '';
  for (var i = 0; i + 1 < value.length; i += 2) {
    out += String.fromCharCode(parseInt(value.substring(i, i + 2), 16));
  }
  return out;
}

function streamFromEmbed(embedUrl) {
  var page = html(embedUrl);
  var frame = /<iframe[^>]+src="([^"]+)"/i.exec(page);
  var target = frame ? frame[1] : embedUrl;
  if (target.indexOf('//') === 0) target = 'https:' + target;
  var inner = target === embedUrl ? page : html(target);
  var blobs = inner.match(/["']([0-9a-fA-F]{40,})["']/g) || [];
  for (var i = 0; i < blobs.length; i++) {
    var hex = blobs[i].replace(/^["']|["']$/g, '');
    if (hex.length % 2 !== 0) continue;
    var decoded = hexToText(hex);
    if (/^https?:\/\/[^\s]+\.(?:m3u8|mp4)/i.test(decoded)) return decoded;
  }
  var direct = /https?:\/\/[^"'\s\\]+\.m3u8[^"'\s\\]*/i.exec(inner);
  return direct ? direct[0] : '';
}

function streams(url) {
  var page = url.indexOf('watch.php') >= 0 ? html(url) : html(url);
  var servers = watchServers(page);
  AlRaadAddon.log('سيرفرات: ' + servers.length);
  for (var i = 0; i < servers.length; i++) {
    var target = servers[i].url;
    if (target.indexOf('//') === 0) target = 'https:' + target;
    try {
      var stream = streamFromEmbed(target);
      if (stream) {
        return [
          {
            url: stream,
            label: servers[i].name || 'سيرفر',
            format: /\.m3u8/i.test(stream) ? 'hls' : 'mp4',
            headers: { 'Referer': REFERER }
          }
        ];
      }
    } catch (error) {
      AlRaadAddon.log('سيرفر مش راضي يفتح: ' + target + ' — ' + error);
    }
  }
  return [];
}
