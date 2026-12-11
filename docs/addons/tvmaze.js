// ==AlRaadAddon==
// @name TVMaze
// @version 2
// @hosts api.tvmaze.com
// @types TvSeries
// @provides home,detail,streams,search
// ==/AlRaadAddon==

// مثال شغال بالواجهة الكاملة: صفوف في الرئيسية، وصفحة تفاصيل بحلقات، وزر تشغيل.
// TVMaze مجاني ومفيهوش بث، فزر التشغيل بيرجّع بث تجريبي (Big Buck Bunny) عشان تشوف
// المشغّل شغال. أي إضافة حقيقية بترجّع روابط البث بتاعتها في streams.

var API = 'https://api.tvmaze.com';
var DEMO = 'https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8';

function text(value) {
  return value === null || value === undefined ? '' : String(value);
}

function strip(html) {
  return text(html).replace(/<[^>]*>/g, '').replace(/\s+/g, ' ').trim();
}

function pad(number) {
  var n = Number(number) || 0;
  return n < 10 ? '0' + n : String(n);
}

function idOf(url) {
  var parts = text(url).split('?')[0].replace(/\/+$/, '').split('/');
  return parts[parts.length - 1];
}

function posterOf(show) {
  var image = (show && show.image) || {};
  return text(image.medium || image.original || '');
}

function itemOf(show, label) {
  var entry = show || {};
  return {
    title: label || text(entry.name),
    url: API + '/shows/' + text(entry.id),
    poster: posterOf(entry),
    year: text(entry.premiered).slice(0, 4),
    description: strip(entry.summary)
  };
}

// صفوف الرئيسية: حلقات النهاردة، ومسلسلات مقترحة.
function home() {
  var rows = [];

  try {
    var schedule = AlRaadAddon.http.json(API + '/schedule?country=US');
    var latest = [];
    for (var i = 0; i < schedule.length && latest.length < 20; i++) {
      var episode = schedule[i] || {};
      var show = episode.show || (episode._embedded && episode._embedded.show) || {};
      if (!show.id) continue;
      latest.push(
        itemOf(show, text(show.name) + ' · S' + pad(episode.season) + 'E' + pad(episode.number))
      );
    }
    if (latest.length) rows.push({ title: 'حلقات النهاردة', items: latest });
  } catch (error) {
    AlRaadAddon.log('جدول النهاردة مش راضي يتحمّل: ' + error);
  }

  var shows = AlRaadAddon.http.json(API + '/shows?page=0');
  var popular = [];
  for (var j = 0; j < shows.length && popular.length < 20; j++) {
    popular.push(itemOf(shows[j]));
  }
  if (popular.length) rows.push({ title: 'مسلسلات مقترحة', items: popular });

  AlRaadAddon.log('الصفوف: ' + rows.length);
  return { rows: rows };
}

// صفحة تفاصيل: البوستر الكبير والوصف وآخر ٢٠ حلقة.
function detail(url) {
  var id = idOf(url);
  var show = AlRaadAddon.http.json(API + '/shows/' + id);
  var episodes = AlRaadAddon.http.json(API + '/shows/' + id + '/episodes');

  var list = [];
  var start = Math.max(0, episodes.length - 20);
  for (var i = episodes.length - 1; i >= start; i--) {
    var episode = episodes[i] || {};
    list.push({
      title: 'S' + pad(episode.season) + 'E' + pad(episode.number) + ' · ' + text(episode.name),
      url: API + '/episodes/' + text(episode.id),
      season: episode.season,
      episode: episode.number,
      poster: posterOf(episode)
    });
  }

  var image = show.image || {};
  return {
    title: text(show.name),
    url: API + '/shows/' + text(show.id),
    poster: text(image.original || image.medium || ''),
    description: strip(show.summary),
    year: text(show.premiered).slice(0, 4),
    genres: show.genres || [],
    episodes: list
  };
}

// TVMaze مالوش بث، فبنرجّع بث تجريبي عشان زر التشغيل يبان شغال.
function streams(url) {
  AlRaadAddon.log('بث تجريبي للعنصر: ' + text(url));
  return [{ url: DEMO, label: 'بث تجريبي', quality: '720p', format: 'hls' }];
}

function search(query) {
  var url = API + '/search/shows?q=' + encodeURIComponent(text(query));
  var rows = AlRaadAddon.http.json(url);
  AlRaadAddon.log('نتايج: ' + rows.length);
  return rows.map(function (row) {
    return itemOf(row.show || {});
  });
}
