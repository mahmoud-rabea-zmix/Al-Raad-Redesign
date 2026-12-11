// ==AlRaadAddon==
// @name قالب سحب صفحات
// @version 1
// @hosts example.com
// @types Movie,TvSeries
// @provides search
// ==/AlRaadAddon==

// قالب لسحب نتايج البحث من صفحة HTML عربية.
// غيّر @hosts لموقعك، وغيّر الرابط والـ selectors حسب شكل الصفحة.
// افتح صفحة البحث في المتصفح، وشوف اسم الكلاس اللي حوالين كل نتيجة، وحطه هنا.

async function search(query) {
  var url = 'https://example.com/search?q=' + encodeURIComponent(query);
  var html = AlRaadAddon.http.get(url, { 'Accept-Language': 'ar' });

  // DOMParser موجود جوه محرك الإضافة، فبتقدر تتعامل مع الصفحة كـ DOM.
  var doc = new DOMParser().parseFromString(html, 'text/html');
  var cards = doc.querySelectorAll('.post-item, article, .result');
  var items = [];

  for (var i = 0; i < cards.length; i++) {
    var card = cards[i];
    var link = card.querySelector('a[href]');
    var image = card.querySelector('img');
    var title = (card.querySelector('h2, h3, .title') || link || {}).textContent || '';
    if (!link) continue;
    items.push({
      title: title.trim(),
      url: link.getAttribute('href'),
      poster: image ? image.getAttribute('src') : null
    });
  }

  AlRaadAddon.log('اتقري ' + cards.length + ' كارت، واتجمع ' + items.length);
  return items;
}
