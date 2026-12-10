# سكربتات المستخدم — دليل الاستخدام

السكربت بيتشغّل جوه صفحة الموقع نفسه، مش جوه التطبيق. تقدر تلزق أي كود
JavaScript من أي مكان (ChatGPT، Tampermonkey، منتدى، أي حتة) وتحفظه، وبيشتغل
زي ما هو. الهيدر بتاع Tampermonkey والأغلفة زي `<script>` بيتشالوا لوحدهم،
والتعليقات بأي لغة عادي.

الـ API اللي تحت **اختياري**. السكربت اللي مش بيستخدمه بيشتغل برضه، بس مش
هيظهر لك أي نتايج.

## العزل: كل سكربت لوحده

- كل سكربت ليه نتايجه لوحده، ومحدش بيشوف نتايج التاني.
- كل سكربت ليه تخزين خاص بيه (`AlRaad.storage`)، منفصل تمامًا عن أي سكربت تاني.
- لو حصلت غلطة في سكربت، بتتسجل في نتايجه هو بس، والباقي بيكمل عادي.
- لو حصل إن الكود اتنده من حتة مش معروف تبع مين (مثلًا كود جوه الصفحة نفسها)،
  السطر بيتحفظ في سطر منفصل اسمه "غير منسوب" ومش بيتحط تحت أي سكربت.
- التطبيق بيحفظ **آخر 3 تشغيلات** لكل سكربت، و**آخر 50 سطر** في كل تشغيل.

## الدوال

| الدالة | بتعمل إيه |
| --- | --- |
| `AlRaad.version` | إصدار الـ API (`'1.0'`) |
| `AlRaad.script.name` | اسم السكربت زي ما هو محفوظ في التطبيق |
| `AlRaad.page.url` / `.title` / `.host` | عنوان الصفحة الحالية واسمها والدومين |
| `AlRaad.report(label, value)` | يسجّل سطر في نتايج السكربت (اللي هيظهر في شاشة السكربت) |
| `AlRaad.log(...)` | زي `console.log`، وبيسجّل السطر في النتايج كمان |
| `AlRaad.error(message)` | يسجّل إن السكربت وقع، وبيظهر بالأحمر في النتايج |
| `AlRaad.storage.get(key, fallback)` | يقرا قيمة من تخزين السكربت (نص دايمًا) |
| `AlRaad.storage.set(key, value)` | يكتب قيمة |
| `AlRaad.storage.remove(key)` | يمسح قيمة |
| `AlRaad.storage.keys()` | كل المفاتيح اللي السكربت ده كتبها |
| `AlRaad.video()` | أول عنصر `<video>` في الصفحة، أو `null` |
| `AlRaad.videos()` | كل عناصر الفيديو في الصفحة |
| `AlRaad.waitForVideo(ms)` | Promise بيرجع عنصر الفيديو أول ما يظهر (افتراضي 30 ثانية) |
| `AlRaad.overlay(content)` | بانل صغير فوق الصفحة باسم السكربت، وبيرجع `{el, body, set, text, remove}` |
| `AlRaad.on('ready', cb)` | لما الصفحة تجهز (لو جاهزة، بينده فورًا) |
| `AlRaad.on('video', cb)` | لما يظهر فيديو في الصفحة |
| `AlRaad.on('destroy', cb)` | لما المستخدم يمشي من الصفحة |

`report` و`log` و`error` و`overlay` كلهم بيرجعوا نفس الكائن، فينفع تسلسل:
`AlRaad.report('x', 1).report('y', 2)`.

دوال Tampermonkey متوفرة كمان وبتشتغل على تخزين السكربت نفسه:
`GM_addStyle`, `GM_log`, `GM_setValue`, `GM_getValue`, `GM_deleteValue`,
`GM_listValues`, `GM_xmlhttpRequest`, `GM_openInTab`, `unsafeWindow`, و`GM` ككائن.

## أمثلة

### 1. منع الإعلانات (زي اللي بيجي من ChatGPT)

```js
// بيمسح الإعلانات من الصفحة ويسجّل اللي اتمسح
const selectors = [
  '[id^="google_ads"]', 'ins.adsbygoogle', '[class*="ad-slot"]',
  '[class*="advertisement"]', 'iframe[src*="doubleclick"]',
];

let removed = 0;
function sweep() {
  selectors.forEach((sel) => {
    document.querySelectorAll(sel).forEach((el) => {
      el.remove();
      removed++;
    });
  });
}

sweep();
new MutationObserver(sweep).observe(document.documentElement, { childList: true, subtree: true });

AlRaad.report('إعلانات اتمسحت', removed);
```

### 2. سرعة الفيديو محفوظة

```js
AlRaad.on('video', async (video) => {
  const speed = parseFloat(AlRaad.storage.get('speed', '1.5'));
  video.playbackRate = speed;
  AlRaad.report('السرعة', speed);
});

// تحكم سريع من بانل صغير
const panel = AlRaad.overlay(
  '<button data-s="1">1x</button> <button data-s="1.5">1.5x</button> <button data-s="2">2x</button>'
);
panel.body.addEventListener('click', (e) => {
  const s = e.target.dataset.s;
  if (!s) return;
  AlRaad.storage.set('speed', s);
  const v = AlRaad.video();
  if (v) v.playbackRate = Number(s);
  panel.set('السرعة: ' + s);
});
```

### 3. مؤقت على الصفحة

```js
const panel = AlRaad.overlay('عدّى 0 ثانية');
let seconds = 0;
setInterval(() => {
  seconds++;
  panel.text('عدّى ' + seconds + ' ثانية');
}, 1000);
AlRaad.report('بدأ المؤقت', AlRaad.page.host);
```

### 4. وضع ليلي

```js
GM_addStyle('html{filter:invert(1) hue-rotate(180deg);} img,video{filter:invert(1) hue-rotate(180deg);}');
AlRaad.report('الوضع الليلي', 'شغال على ' + AlRaad.page.host);
```

## قالب prompt لأي موديل AI

> اكتب لي سكربت JavaScript بيشتغل جوه صفحة الموقع (مش إضافة) وبيستخدم واجهة
> اسمها `AlRaad` المتاحة جوه الصفحة:
> `AlRaad.report(label, value)` لتسجيل سطر في النتايج،
> `AlRaad.storage.get/set/remove/keys` لتخزين خاص بالسكربت،
> `AlRaad.video()` و`AlRaad.videos()` و`AlRaad.waitForVideo(ms)` للفيديو،
> `AlRaad.overlay(html)` لباكس صغير فوق الصفحة،
> `AlRaad.on('ready' | 'video' | 'destroy', cb)` للـ lifecycle.
> الكود لازم يشتغل لوحده من غير أي إعداد، ويستحمل الصفحة اللي بتتغير
> (استخدم `MutationObserver` لو محتاج)، وما يعملش غلط لو عنصر مش موجود.
> المطلوب: [اكتب طلبك هنا].

## ملاحظات

- السكربتات بتشتغل في الصفحات `http`/`https` بس.
- السكربت بيكمل شغله لو المستخدم دخل وضع ملء الشاشة (الفيديو مش بيتقفل ولا بيتفصل).
- تعديل كود السكربت بيمسح نتايجه القديمة، عشان اللي تشوفه يكون من الكود الحالي.
- مسح السكربت بيمسح نتايجه وتخزينه مع بعض.

---

# User scripts — guide (English)

A user script runs inside the website's own page, never inside the app. Paste any
JavaScript from anywhere (ChatGPT, Tampermonkey, a forum), save it, and it runs as
it is: Tampermonkey metadata blocks and `<script>` wrappers are stripped, comments
in any language are fine, and top-level `await` works.

The API below is **optional**. A script that does not use it still runs; it just
shows no results.

## Isolation

- Every script has its own results and its own storage; nothing is shared.
- An error is recorded against the script that threw it, and other scripts keep running.
- Code that cannot be attributed to a script goes to a separate "unattributed"
  row and is never filed under a script.
- The app keeps the last 3 runs per script and the last 50 lines per run.
- Editing a script's code clears its old results; deleting a script clears its
  results and its storage.

## API

| Call | What it does |
| --- | --- |
| `AlRaad.version` | API version (`'1.0'`) |
| `AlRaad.script.name` | the script's saved name |
| `AlRaad.page.url` / `.title` / `.host` | current page URL, title, host |
| `AlRaad.report(label, value)` | add a line to this script's results |
| `AlRaad.log(...)` | console.log plus a results line |
| `AlRaad.error(message)` | record that the script failed (shown in red) |
| `AlRaad.storage.get(key, fallback)` / `.set` / `.remove` / `.keys()` | private per-script storage (string values) |
| `AlRaad.video()` / `.videos()` | first video element / all video elements, or `null` |
| `AlRaad.waitForVideo(ms)` | promise resolving to the video element when it appears (30s default) |
| `AlRaad.overlay(content)` | small panel above the page, returns `{el, body, set, text, remove}` |
| `AlRaad.on('ready' \| 'video' \| 'destroy', cb)` | lifecycle hooks; returns an unsubscribe function |

`report`, `log`, `error` and `overlay` return the handle, so calls chain.

Tampermonkey helpers are available and backed by the script's own storage:
`GM_addStyle`, `GM_log`, `GM_setValue`, `GM_getValue`, `GM_deleteValue`,
`GM_listValues`, `GM_xmlhttpRequest`, `GM_openInTab`, `unsafeWindow`, and `GM`.

## Notes

- Scripts run on `http`/`https` pages only.
- A script keeps running when the page goes fullscreen; the WebView is never
  detached or paused.
- `window.AlRaad` answers with the handle of the script whose code is running at
  that moment, including inside timers, event listeners and promise callbacks, so
  one script cannot report as another. The same handle is also available as the
  local `AlRaad`.
