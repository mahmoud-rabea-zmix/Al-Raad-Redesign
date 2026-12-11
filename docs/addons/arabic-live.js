// ==AlRaadAddon==
// @name قنوات عربية مباشرة
// @version 1
// @hosts raw.githubusercontent.com
// @types TvSeries,Movie
// @provides home,detail,streams
// ==/AlRaadAddon==

// النموذج: إضافة TVgarden (Famelack) مفتوحة المصدر من مستودع re-3arabi
// (TVgarden/src/main/kotlin/com/tvgarden/tvgarden.kt). هي بتقرأ قائمة قنوات JSON
// عامة، بتجمّعها صفوف بالبلد، وبتشغّل رابط HLS بتاع كل قناة زي ما هو من غير أي
// استخراج. نفس المنطق هنا بالجافاسكربت على نفس مصدر البيانات.

var DATA = 'https://raw.githubusercontent.com/famelack/famelack-data/refs/heads/main/tv/categories/all.json';
var CACHE_KEY = 'channels.v1';
var PER_ROW = 20;

var COUNTRIES = [
  ['sa', 'السعودية'],
  ['ae', 'الإمارات'],
  ['eg', 'مصر'],
  ['qa', 'قطر'],
  ['kw', 'الكويت'],
  ['iq', 'العراق'],
  ['lb', 'لبنان'],
  ['jo', 'الأردن'],
  ['sy', 'سوريا'],
  ['ma', 'المغرب'],
  ['tn', 'تونس'],
  ['om', 'عُمان'],
  ['bh', 'البحرين'],
  ['dz', 'الجزائر'],
  ['ly', 'ليبيا'],
  ['ye', 'اليمن'],
  ['sd', 'السودان'],
  ['ps', 'فلسطين']
];

function countryName(code) {
  for (var i = 0; i < COUNTRIES.length; i++) {
    if (COUNTRIES[i][0] === code) return COUNTRIES[i][1];
  }
  return '';
}

function isArabic(code) {
  return countryName(code) !== '';
}

// القناة بنتحفظ بس لو ليها رابط HLS مباشر، لأن ده اللي المشغّل بيفهمه.
function loadChannels() {
  var cached = AlRaadAddon.storage.get(CACHE_KEY, '');
  if (cached) {
    try {
      var stored = JSON.parse(cached);
      if (stored && stored.length) return stored;
    } catch (error) {
      AlRaadAddon.log('الكاش مش مقروء، هنحمّل من جديد');
    }
  }

  var all = AlRaadAddon.http.json(DATA);
  var kept = [];
  for (var i = 0; i < all.length; i++) {
    var channel = all[i] || {};
    var country = String(channel.country || '').toLowerCase();
    if (!isArabic(country)) continue;
    var sources = (channel.sources && channel.sources.streams) || [];
    var streams = [];
    for (var j = 0; j < sources.length; j++) {
      if (/^https?:\/\/[^\s]+\.m3u8(\?|$)/i.test(String(sources[j]))) streams.push(String(sources[j]));
    }
    if (!streams.length) continue;
    kept.push({
      id: String(channel.nanoid || ''),
      name: String(channel.name || ''),
      country: country,
      streams: streams,
      geo: channel.isGeoBlocked === true
    });
  }
  AlRaadAddon.log('قنوات عربية: ' + kept.length);
  AlRaadAddon.storage.set(CACHE_KEY, JSON.stringify(kept));
  return kept;
}

function byId(list, id) {
  for (var i = 0; i < list.length; i++) {
    if (list[i].id === id) return list[i];
  }
  return null;
}

function idOf(url) {
  return String(url || '').replace(/^live:/, '').trim();
}

function itemOf(channel) {
  return {
    title: channel.name,
    url: 'live:' + channel.id,
    description: 'بث مباشر'
  };
}

function home() {
  var list = loadChannels();
  var rows = [];
  for (var i = 0; i < COUNTRIES.length; i++) {
    var code = COUNTRIES[i][0];
    var ofCountry = [];
    for (var j = 0; j < list.length; j++) {
      if (list[j].country === code) ofCountry.push(list[j]);
    }
    if (!ofCountry.length) continue;
    // اللي مش محجوب جغرافيًا الأول، وبعدين بالاسم.
    ofCountry.sort(function (a, b) {
      if (a.geo !== b.geo) return a.geo ? 1 : -1;
      return String(a.name).localeCompare(String(b.name), 'ar');
    });
    var items = [];
    for (var k = 0; k < ofCountry.length && k < PER_ROW; k++) items.push(itemOf(ofCountry[k]));
    rows.push({ title: 'قنوات ' + COUNTRIES[i][1], items: items });
  }
  return { rows: rows };
}

function detail(url) {
  var channel = byId(loadChannels(), idOf(url));
  if (!channel) return { title: 'قناة مباشرة', url: url, description: 'القناة مش موجودة في القائمة' };
  var place = countryName(channel.country);
  return {
    title: channel.name,
    url: url,
    description: 'بث مباشر' + (place ? ' • ' + place : '') + (channel.geo ? ' • قد تكون محجوبة خارج بلدها' : ''),
    episodes: []
  };
}

function streams(url) {
  var channel = byId(loadChannels(), idOf(url));
  if (!channel) return [];
  var links = [];
  for (var i = 0; i < channel.streams.length; i++) {
    links.push({ url: channel.streams[i], label: channel.name, quality: '', format: 'hls' });
  }
  return links;
}
