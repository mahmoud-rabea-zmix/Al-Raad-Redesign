// ==AlRaadAddon==
// @name TVMaze
// @version 1
// @hosts api.tvmaze.com
// @types TvSeries
// ==/AlRaadAddon==

// مثال شغال: بحث عن مسلسل بالعربي أو بالإنجليزي عبر واجهة TVMaze المجانية.
// جرّبه من شاشة الإضافات: تفاصيل الإضافة ثم «جرّب» بكلمة زي «باب الحارة».

async function search(query) {
  var url = 'https://api.tvmaze.com/search/shows?q=' + encodeURIComponent(query);
  var rows = AlRaadAddon.http.json(url);
  AlRaadAddon.log('نتايج: ' + rows.length);
  return rows.map(function (row) {
    var show = row.show || {};
    var image = show.image || {};
    return {
      title: show.name || '',
      url: show.url || '',
      poster: image.medium || '',
      year: (show.premiered || '').slice(0, 4),
      description: (show.summary || '').replace(/<[^>]*>/g, '')
    };
  });
}
