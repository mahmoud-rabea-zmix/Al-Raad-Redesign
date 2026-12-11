// ==AlRaadAddon==
// @name سكاي نيوز عربية
// @version 1
// @hosts www.skynewsarabia.com
// @types TvSeries,Movie
// @provides home,detail,streams
// ==/AlRaadAddon==

// النموذج: إضافات كشط HTML مفتوحة المصدر في re-3arabi (زي Akwam.kt و Faselhd.kt):
// بتقرأ الصفحة، بتاخد قائمة العناصر بمُحدِّدات (selectors)، وبتفتح صفحة العنصر
// عشان توصل لمصدر الفيديو. هنا نفس السلسلة بالجافاسكربت: الصفحة الرئيسية للصفوف،
// صفحة الخبر للتفاصيل، وجوّه صفحة الخبر بنلاقي رابط m3u8 بتاع الفيديو.
//
// الموقع مش بيحتاج كوكيز ولا تحدي Cloudflare، فمفيش أي حاجة مخزّنة أو محلولة هنا.

var SITE = 'https://www.skynewsarabia.com';
var LIVE_ITEM = SITE + '/live';
var LIVE_PAGE = SITE + '/livestream-البث-المباشر';
var PER_ROW = 20;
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
  var pattern = new RegExp('<meta[^>]+(?:property|name)=["\']' + property + '["\'][^>]+content=["\']([^"\']*)["\']', 'i');
  var found = pattern.exec(htmlText);
  return found ? clean(found[1]) : '';
}

function m3u8In(htmlText) {
  var found = String(htmlText).match(/https?:\/\/[^"'\s\\]+\.m3u8[^"'\s\\]*/i);
  return found ? found[0] : '';
}

function liveStream() {
  var stored = AlRaadAddon.storage.get('live.stream', '');
  if (stored) return stored;
  var found = m3u8In(html(LIVE_PAGE));
  if (found) AlRaadAddon.storage.set('live.stream', found);
  return found;
}

// عناصر الصفحة الرئيسية: كل خبر جوه <a>، والعنوان في h3، والصورة في img.
function itemsOf(htmlText) {
  var pattern = /<a href="(https:\/\/www\.skynewsarabia\.com\/[a-z0-9_-]+\/\d+-[^"]+)"[^>]*>([\s\S]{0,3000}?)<\/a>/g;
  var items = [];
  var seen = {};
  var match = pattern.exec(htmlText);
  while (match !== null && items.length < PER_ROW) {
    var url = match[1];
    var block = match[2];
    var title = '';
    var header = /<h3[^>]*class="[^"]*comp_3_group_item_header[^"]*"[^>]*>([\s\S]*?)<\/h3>/.exec(block);
    if (header) title = clean(header[1]);
    if (!title) {
      var anyHeader = /<h3[^>]*>([\s\S]*?)<\/h3>/.exec(block);
      if (anyHeader) title = clean(anyHeader[1]);
    }
    if (title && !seen[url]) {
      seen[url] = true;
      var image = /<img[^>]+src="([^"]+\.(?:jpeg|jpg|png|webp))"/i.exec(block);
      items.push({
        title: title,
        url: url,
        poster: image ? image[1] : '',
        description: ''
      });
    }
    match = pattern.exec(htmlText);
  }
  return items;
}

function home() {
  var rows = [];
  var live = liveStream();
  if (live) {
    rows.push({
      title: 'مباشر',
      items: [{ title: 'سكاي نيوز عربية - البث المباشر', url: LIVE_ITEM, description: 'القناة مباشرة الآن' }]
    });
  }
  var news = itemsOf(html(SITE + '/'));
  AlRaadAddon.log('أخبار: ' + news.length);
  if (news.length) rows.push({ title: 'أحدث الأخبار', items: news });
  return { rows: rows };
}

function detail(url) {
  if (url === LIVE_ITEM) {
    var page = html(LIVE_PAGE);
    return {
      title: 'سكاي نيوز عربية - البث المباشر',
      url: LIVE_ITEM,
      poster: meta(page, 'og:image'),
      description: 'قناة سكاي نيوز عربية، بث مباشر.',
      episodes: []
    };
  }

  var page = html(url);
  var title = meta(page, 'og:title');
  var description = meta(page, 'og:description');
  if (!description) {
    var paragraph = /<p[^>]*>([\s\S]{40,400}?)<\/p>/.exec(page);
    if (paragraph) description = clean(paragraph[1]);
  }
  var video = m3u8In(page);
  var episodes = [];
  if (video) episodes.push({ title: 'فيديو الخبر', url: video });
  return {
    title: title || 'خبر',
    url: url,
    poster: meta(page, 'og:image'),
    description: description,
    episodes: episodes
  };
}

function streams(url) {
  if (/\.m3u8/i.test(String(url))) {
    return [{ url: url, label: 'فيديو', format: 'hls' }];
  }
  if (url === LIVE_ITEM) {
    var live = liveStream();
    return live ? [{ url: live, label: 'البث المباشر', format: 'hls' }] : [];
  }
  var video = m3u8In(html(url));
  if (!video) return [];
  return [{ url: video, label: 'فيديو الخبر', format: 'hls' }];
}
