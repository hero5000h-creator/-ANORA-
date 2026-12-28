"""All words of the site, Arabic and English side by side, so the two pages cannot drift apart.
Every pair is (Arabic, English). Pictures live in docs/s/ar and docs/s/en under the same names."""

PLAY = "https://play.google.com/store/apps/details?id=app.anora.quran"
MS = "https://apps.microsoft.com/detail/9PJQ4C88P5XQ"
ACCOUNT = "7164088093"

UI = {
 "lang": ("ar", "en"), "dir": ("rtl", "ltr"), "name": ("أنورا", "ANORA"),
 "title": ("أنورا: القرآن الكريم", "ANORA: the Holy Quran"),
 "desc": ("مصحف المدينة على هاتفك وحاسوبك، يتابع تلاوتك كلمةً كلمة وينبّهك على الخطأ. مجاني بلا إعلانات.",
          "The Madinah mushaf on your phone and computer. It follows your recitation word by word and shows you where you slipped. Free, with no ads."),
 "other": ("English", "العربية"), "otherhref": ("en/", "../"), "otherlang": ("en", "ar"),
 "skip": ("انتقل إلى المحتوى", "Skip to content"),
 "menu": ("القائمة", "Menu"), "close": ("إغلاق", "Close"), "get": ("حمّل أنورا", "Get ANORA"),
 "play": ("احصل عليه من Google Play", "Get it on Google Play"), "ms": ("احصل عليه من Microsoft Store", "Get it from Microsoft Store"),
 "on": ("متوفّر على", "Get it on"),
 "h1": ("القرآن معك من الفجر إلى العشاء", "The Quran with you from Fajr to Isha"),
 "sun": ("ساعة اليوم", "Time of day"),
 "free": ("مجاني، وبلا إعلانات", "Free, with no ads"),
}

# the day of the first screen: hour, chapter it leads to, its name, picture, line
HOURS = [
 (("الفجر", "Fajr"), "prayer", ("الأذكار والصلاة", "Adhkar and prayer"), "adhkar", ("أذكار الصباح على هاتفك، وعدّاد يحسب معك.", "Morning adhkar on your phone, with a counter that keeps up.")),
 (("الضحى", "Duha"), "mushaf", ("المصحف", "Mushaf"), "land-page", ("اقلب الهاتف، فيُفتح المصحف صفحتين.", "Turn the phone sideways and the mushaf opens to two pages.")),
 (("الظهر", "Dhuhr"), "listen", ("الاستماع والتفسير", "Listening and tafsir"), "fold-ltf", ("استمع على المطوي، والتفسير ينتقل مع القارئ.", "Listen on your foldable while the tafsir moves with the reciter.")),
 (("العصر", "Asr"), "hifz", ("الحفظ والمراجعة", "Memorisation"), "tab-plan", ("خطة الحفظ والمراجعة على اللوحي، مقسومة على أيامك.", "Your memorisation plan on the tablet, split over your days.")),
 (("المغرب", "Maghrib"), "recite", ("التلاوة", "Recitation"), "video:recite", ("اقرأ بصوتك، فيمتلئ الحبر مع كل كلمة.", "Recite aloud and the ink fills in with each word.")),
 (("العشاء", "Isha"), "words", ("كلمات القرآن", "Words of the Quran"), "desk-page-night", ("ورق ليلي على الحاسوب، يريح عينيك آخر اليوم.", "Night paper on your computer, easy on the eyes at the end of the day.")),
]
MENU = [("more", ("كل الميزات", "Every feature")), ("devices", ("الأجهزة", "Devices")), ("looks", ("ألوان الورق", "Paper colours")),
        ("faq", ("أسئلة شائعة", "Questions")), ("donate", ("ادعم أنورا", "Support ANORA"))]

# where the gold thread lands on each picture, in percent of the Arabic one. A third value True: the English picture is not mirrored there
SPOT = {"page": (50, 62, 1), "tajweed": (50, 50, 1), "fold-sheet": (75, 60), "big": (50, 40, 1), "flow2": (50, 45, 1), "desk-search": (25, 25), "tab-hl-p": (50, 25, 1), "share": (50, 38), "info": (50, 45),
 "video:recite": (36, 40, 1), "rmhome": (80, 31), "tab-rmhome-p": (80, 31), "r-mistake": (52, 46, 1), "r-tajweed": (72, 39, 1), "r-similar": (87, 81), "sum": (50, 76), "rec": (25, 96),
 "tab-play": (88, 64, 1), "desk-reciters": (50, 45), "repeat": (50, 78), "echo": (50, 93), "fold-ltf": (25, 74),
 "memo": (50, 45, 1), "plan": (50, 78), "weak": (50, 50), "fold-mut": (25, 45, 1), "mutall": (50, 60), "quiz": (50, 88), "journey": (50, 17), "khatma": (50, 33),
 "adhkar": (50, 41), "prayer": (50, 30), "qibla": (50, 30), "dhikr": (50, 33), "tasbih": (50, 63)}

# chapters with notes in the margin: id, dark, title, items (picture, title, text); picture may be a pair, "video:" plays the recording
PINS = [
 ("mushaf", False, ("المصحف كما تعرفه", "The mushaf as you know it"), [
  ("page", ("صفحات مصحف المدينة", "The pages of the Madinah mushaf"),
   ("٦٠٤ صفحات برواية حفص عن عاصم، تقلبها بإصبعك كالمصحف الورقي.", "604 pages, Hafs from Asim, turned with your finger like a printed mushaf.")),
  ("tajweed", ("ألوان التجويد", "Tajweed colours"),
   ("أحكام التجويد ملوّنة على الصفحة نفسها، وتطفئها متى شئت.", "Tajweed rules coloured on the page itself. Turn them off whenever you like.")),
  ("fold-sheet", ("ثمانية تفاسير", "The ayah and its meaning"),
   ("اضغط مطوّلاً على الآية: الميسّر والمختصر والسعدي والجلالين وابن كثير والبغوي والطبري والقرطبي.",
    "Press and hold an ayah for its English meaning by Saheeh International or Rowwad, with footnotes, and eight tafsirs in Arabic.")),
  (("big", "flow2"), ("خط كبير مريح", "Ayah by ayah in English"),
   ("النص بحروف واسعة تكبّرها كما تحب، لمن يتعبه الخط الصغير.", "One ayah at a time with its meaning under it, on light or night paper.")),
  ("desk-search", ("بحث بلا تشكيل", "Search the Quran"),
   ("اكتب الكلمة كما تنطقها، أو «حزب ١٠» أو «صفحة ٢٠٠»، وتصل إليها مباشرة.", "Type an Arabic word without vowel marks, or a page, juz or hizb number, and go straight to it.")),
  ("tab-hl-p", ("تظليل وعلامات وملاحظات", "Highlights, marks and notes"),
   ("ستة ألوان تسمّيها بنفسك، وخاطرة تكتبها عند الآية، وكلها مجموعة في سجلّك.", "Six colours you can name yourself, a note beside any ayah, all gathered in your record.")),
  ("share", ("مشاركة صورةً أو فيديو", "Share as a picture or a video"),
   ("آية أو عدة آيات في بطاقة جميلة، أو مقطع تُكتب فيه الآية مع صوت القارئ.", "One ayah or several on a fine card, or a clip where the ayah is written along with the reciter.")),
  ("info", ("بطاقة السورة والمفضّلة", "Surah card and favourites"),
   ("سبب التسمية والموضوع وعدد الآيات، وسورك المفضّلة في أول الفهرس.", "Why it has its name, its theme and its length, with your favourite surahs first in the index.")),
 ]),
 ("recite", True, ("اقرأ بصوتك، وأنورا يتابعك", "Recite aloud, and ANORA follows"), [
  ("video:recite", ("يتابعك كلمةً كلمة", "It follows you word by word"),
   ("تقرأ بصوتك فيمتلئ الحبر مع كل كلمة. هذا تسجيل من التطبيق نفسه.", "Recite aloud and the ink fills in with each word. This is a recording of the app itself.")),
  ("tab-rmhome-p", ("أربع طرق للتلاوة", "Four ways to recite"),
   ("اقرأ والنص ظاهر، أو سمّع من حفظك، أو استمع ثم ردّد، أو استمع فقط.", "Read with the text shown, recite from memory, listen then repeat, or just listen.")),
  ("r-mistake", ("بطاقة الخطأ", "The mistake card"),
   ("الكلمة الصحيحة بصوت القارئ، وتلاوتك بجانبها، لتسمع الفرق وتقارن.", "The right word in the reciter's voice beside your own, so you can hear the difference.")),
  ("r-tajweed", ("حكم التجويد في موضعه", "The tajweed rule, right there"),
   ("يظهر اسم الحكم وطريقة نطقه حين تصل إلى الكلمة.", "The rule's name and how to say it appear when you reach the word.")),
  ("r-similar", ("تنبيه الآيات المتشابهة", "Similar ayah alerts"),
   ("عند آية لها نظيرة، يخبرك أين نظيرتها وأين تختلفان.", "When an ayah has a twin, it tells you where the twin is and where the two differ.")),
  ("sum", ("ملخّص بعد كل تلاوة", "A summary after each recitation"),
   ("دقّتك وأخطاؤك ومدة تلاوتك، لتعرف ما تراجعه.", "Your accuracy, your slips and your time, so you know what to review.")),
  ("rec", ("تسجيلاتي", "My recordings"),
   ("أضف تسجيل صلاة إمامك، فيجد أنورا آياته ويقسمه إلى ركعاته ويضيء كل كلمة.", "Add a recording of your imam's prayer. ANORA finds its ayahs, splits it into rak'ahs and lights each word.")),
 ]),
 ("listen", True, ("استمع والكلمة مضاءة", "Listen, with each word lit"), [
  ("tab-play", ("مع القارئ كلمةً كلمة", "Word by word with the reciter"),
   ("تتلوّن الآية وتضيء الكلمة المقروءة، وتنقلب الصفحة وحدها، والتلاوة مستمرة والشاشة مطفأة.",
    "The ayah is tinted, the word being read is lit and the page turns by itself. It plays on with the screen off.")),
  ("desk-reciters", ("٤١ قارئاً", "41 reciters"),
   ("الحصري والمنشاوي وعبد الباسط والعفاسي وغيرهم، وتحمّل ما تشاء لتسمعه بلا إنترنت.",
    "Al-Husary, Al-Minshawi, Abdul Basit, Alafasy and more. Download what you like and listen offline.")),
  (("repeat", "echo"), ("تكرار مقطع للحفظ", "Repeat a passage"),
   ("من آية إلى آية، وكم مرة تتكرر، وبأي سرعة، مع مهلة لترديدك.", "From one ayah to another, as many times as you need, slower or faster, with a pause for you to repeat.")),
  ("fold-ltf", ("التفسير أثناء الاستماع", "Tafsir while you listen"),
   ("تفسير الآية المقروءة في بطاقة تحت الصفحة، ينتقل مع القارئ.", "The tafsir of the ayah being read sits on a card under the page and moves along with the reciter. It is in Arabic.")),
 ]),
]

HIFZ = {
 "h": ("احفظ ثم راجع في وقته", "Memorise, then review on time"),
 "p": ("حين تتقن صفحة يعيدها أنورا إليك بعد يوم، ثم بعد ثلاثة، ثم تتباعد المواعيد حتى تثبت.",
       "Once you know a page, ANORA brings it back after one day, then three, then further apart until it stays."),
 "days": ("أيام المراجعة", "Review days"), "day": ("بعد {} يوم", "Day {}"),
 "cards": [
  ("memo", "eye-off", ("وضع الحفظ", "Memorise mode"), ("تختفي الكلمات وتظهر واحدةً واحدة بلمسة، مع أول حرف للتلميح.", "Words hide and come back one tap at a time, with a first-letter hint.")),
  ("plan", "calendar-check", ("خطة الحفظ والمراجعة", "Memorisation plan"), ("يومك مقسوم إلى حفظ جديد ومراجعة قريبة ومراجعة بعيدة.", "Your day split into new memorisation, recent review and older review.")),
  ("weak", "list-checks", ("كلماتي الضعيفة", "My weak words"), ("كل كلمة أخطأت فيها، تتدرّب عليها حتى تتقنها.", "Every word you slipped on, ready to practise until you know it.")),
  ("fold-mut", "shuffle", ("المتشابهات ملوّنة", "Similar ayahs in colour"), ("الآيات المتشابهة في اللفظ ملوّنة على الصفحة، والمس الكلمة لترى نظيرتها.", "Ayahs with similar wording are coloured on the page. Tap a word to see its twin.")),
  ("mutall", "layers", ("كل المتشابهات", "All similar ayahs"), ("مرتّبة بالأجزاء، من قائمة الحفّاظ أو كاملة.", "Sorted by juz, from the huffaz' list or the full list.")),
  ("quiz", "circle-help", ("اختبرني", "Test me"), ("عشرة أسئلة سريعة، أو موضع من محفوظك تكمل منه بصوتك.", "Ten quick questions, or a place from what you know to carry on from aloud.")),
  ("journey", "route", ("رحلتي مع الحفظ", "My memorisation journey"), ("حالة كل سورة، وتثبت بتسميعها صحيحةً دون مساعدة.", "Where each surah stands. It counts once you recite it right without help.")),
  ("khatma", "book-open", ("الختمة وورد اليوم", "Khatma and daily wird"), ("نقسّم الختمة على أيامك، ونخبرك هل أنت على الخطة.", "The khatma split over your days, and a line that tells you if you are on plan.")),
 ],
}

WIDGETS = {"h": ("أنورا على شاشتك الرئيسية", "ANORA on your home screen"),
           "p": ("أدوات لأندرويد: مواقيت الصلاة، وذكر الوقت، وآية اليوم، ومسبحة بلمسة واحدة.",
                 "Android widgets: prayer times, the dhikr of the hour, ayah of the day, and a tasbih at a tap.")}

PRAYER = {"h": ("الصلاة والأذكار في وقتها", "Prayer and adhkar, on time"),
 "p": ("المواقيت والقبلة تُحسب على جهازك، وموقعك لا يخرج منه.", "Times and qibla are worked out on your device. Your location never leaves it."),
 "items": [
  ("adhkar", ("مواقيت الصلاة", "Prayer times"), ("مدينتك وطريقة الحساب التي تتبعها، والوقت الباقي على الصلاة القادمة.", "Your city, your calculation method, and the time left to the next prayer.")),
  ("prayer", ("الأذان والتذكير", "Adhan and reminders"), ("تنبيه عند دخول الوقت أو الأذان كاملاً، وتذكير بعده إن أردت.", "An alert or the full adhan when the time comes, and a reminder after it if you want one.")),
  ("qibla", ("اتجاه القبلة", "Qibla"), ("بوصلة تشير إلى مكة من مكانك.", "A compass that points to Makkah from where you stand.")),
  ("dhikr", ("أذكار حصن المسلم", "Adhkar from Hisn al-Muslim"), ("الصباح والمساء والنوم وما بعد الصلاة، مع تخريج كل ذكر.", "Morning, evening, sleep and after prayer, each with its source and an English meaning.")),
  ("tasbih", ("المسبحة", "Tasbih"), ("المس الشاشة أو اسحب الخرز، ويبقى عدّك محفوظاً.", "Tap the screen or pull the beads. Your count is kept.")),
 ]}

WORDS = {"h": ("تعلّم كلمات القرآن", "Learn the words of the Quran"),
 "wh": ("كلمة بكلمة", "Word by word"), "wp": ("الآية كلمةً كلمة، بمعنى كل كلمة وجذرها وصرفها، وتسمعها على مهل.", "The ayah one word at a time, with each word's meaning and root in Arabic, read slowly for you."),
 "sh": ("سماء القرآن", "Quran Sky"), "sp": ("١٦٥١ جذراً، كل جذر نجمة. تتعلّمه فتضيء نجمته بالذهب.", "1,651 roots, and every root is a star. Learn one and its star turns gold."),
 "try": ("المس نجمة لترى كلمتها.", "Tap a star to see its word."), "root": ("من الجذر «{r}»، ورد {n}", "From the root {r}, occurs {n}")}

LOOKS = {"h": ("اختر لون الورق", "Choose your paper"), "p": ("أو اتركه تلقائياً: نهاري في النهار، وليلي بعد المغرب.", "Or leave it on automatic: day paper in daylight, night paper after maghrib."),
 "items": [("page", "#fffdf8", "#ffffff", ("فاتح", "Light")), ("page-sepia", "#f3e7d3", "#f8f0e2", ("دافئ", "Warm")), ("page-night", "#23262a", "#e9ebec", ("ليلي", "Night")),
           ("page-black", "#000000", "#e6e6e6", ("أسود", "Black")), ("page-sky", "#101a33", "#e4e9f4", ("سماء", "Sky"))]}

DEVICES = {"h": ("المصحف على قدر شاشتك", "A mushaf that fits your screen"),
 "p": ("اسحب المقبض الذهبي، ويتّسع الورق من الهاتف إلى الحاسوب.", "Pull the gold handle and the paper widens from phone to computer."), "aria": ("حجم الشاشة", "Screen size"),
 "items": [("page", ("هاتف", "Phone"), ("صفحة كاملة واضحة، تقرؤها بيد واحدة.", "One full, clear page, easy to read with one hand.")),
           ("land-page", ("هاتف بالعرض", "Phone, sideways"), ("المصحف مفتوحاً أمامك، صفحةً بجانب صفحة.", "The mushaf open in front of you, page beside page.")),
           ("fold-sheet", ("مطوي", "Foldable"), ("الصفحة في جهة، والتفسير في الجهة الأخرى.", "The page on one half, its meaning on the other.")),
           ("tab-page", ("لوحي", "Tablet"), ("صفحتان متقابلتان بحجم المصحف، وعلى Chromebook أيضاً.", "Two facing pages at the size of a printed mushaf, on Chromebooks too.")),
           ("desk-page-night", ("حاسوب", "Computer"), ("على Windows من Microsoft Store، بلوحة المفاتيح والفأرة.", "On Windows from the Microsoft Store, with keyboard and mouse."))]}

MORE = {"h": ("وكل هذا معك", "And all of this too"), "items": [
  ("pen-line", ("الكتابة بالقلم", "Write with a pen"), ("اكتب الآيات بيدك فوق صفحة باهتة على الأجهزة ذات القلم.", "Trace the ayahs by hand over a faint page, on devices with a pen.")),
  ("wifi-off", ("بلا إنترنت", "Works offline"), ("المصحف وأغلب الميزات تعمل دون اتصال.", "The mushaf and most features need no connection.")),
  ("cloud-rain", ("صوت خلفي هادئ", "Quiet background sound"), ("مطر أو نسيم أو أمواج، ويهدأ حين تسمع التلاوة.", "Rain, breeze or waves, softer when a recitation plays.")),
  ("timer", ("تقليب تلقائي", "Automatic page turn"), ("الصفحة تنقلب وحدها بالسرعة التي تختارها.", "Pages turn by themselves at the pace you choose.")),
  ("wind", ("قراءة هادئة", "Calm reading"), ("تختفي الأشرطة وتبقى الصفحة وحدها.", "The bars go away and only the page stays.")),
  ("map", ("خريطة المصحف", "Mushaf map"), ("ما قرأته من الأجزاء، ودقائقك وأيام مداومتك.", "The juz you have read, your minutes and your streak.")),
  ("sparkle", ("بطاقة اليوم", "Today's card"), ("ورد اليوم، والكهف يوم الجمعة، والملك ليلاً.", "Your wird, Al-Kahf on Friday and Al-Mulk at night.")),
  ("history", ("تابع من حيث توقّفت", "Pick up where you stopped"), ("آخر صفحة وآخر الأماكن، وعلامة للصفحة.", "Your last page, recent places and a page bookmark.")),
  ("search", ("اقرأ من أي موضع", "Start from anywhere"), ("ابدأ التلاوة، فيعرف أنورا الآية ويتابعك منها.", "Start reciting. ANORA finds the ayah and follows from there.")),
  ("palette", ("مظهر على ذوقك", "Make it yours"), ("شكل الصفحة وإطار السورة ولون الجلد وحركة التقليب.", "Page shape, surah frame, cover colour and page-turn style.")),
  ("type", ("خط واجهة أكبر", "Larger interface text"), ("ثلاثة أحجام، ووضع بسيط يبقي الأساسيات فقط.", "Three sizes, and a simple mode that keeps only the basics.")),
  ("gauge", ("خفيف على الأجهزة القديمة", "Light on older phones"), ("يخفّف الحركة وحده عند توفير البطارية.", "It eases its motion by itself on battery saver.")),
  ("save", ("نسخة من بياناتك", "Back up your data"), ("علاماتك وحفظك وختمتك في ملف تنقله إلى جهاز آخر.", "Marks, memorisation and khatma in one file you can move to another device.")),
  ("languages", ("عربي وإنكليزي", "Arabic and English"), ("الواجهة ومعاني الآيات بالإنكليزية لمن يحتاجها.", "The whole interface in either language, changed in settings.")),
  ("bug", ("تقرير خطأ بيدك", "Report a problem"), ("تقرأ التقرير كاملاً، ولا يُرسل إلا بضغطتك.", "You read the whole report first, and nothing is sent until you press send.")),
  ("circle-help", ("دليل داخل التطبيق", "A guide inside"), ("شرح لكل ميزة، وجولة سريعة في البداية.", "Every feature explained, and a quick tour at the start.")),
 ]}

TRUST = {"h": ("تلاوتك تُسمع على جهازك", "Your recitation is heard on your device"),
 "p": ("أنورا يتعرّف على صوتك داخل هاتفك. لا حساب ولا إعلانات، وعلاماتك وملاحظاتك محفوظة عندك وحدك. ومحرّك المتابعة يرسل إحصاءات استعمال مجهولة بلا صوت، وتطفئها من الإعدادات.",
       "ANORA recognises your voice on the phone itself. No account and no ads, and your marks and notes stay with you. The recitation engine sends anonymous usage statistics without any audio, and you can turn that off in settings."),
 "note": ("وهو برنامج قد يخطئ، فلا يغني عن معلّم متقن.", "It is software and can be wrong, so it does not replace a qualified teacher."),
 "link": ("سياسة الخصوصية", "Privacy policy")}

DONATE = {"h": ("ساعد أنورا على الوصول إلى أجهزة أخرى", "Help ANORA reach more devices"),
 "p": ("أنورا مجاني وسيبقى كذلك. تبرّعك يعين على تحسينه وإطلاقه على أجهزة أخرى، ولا يفتح أي ميزة، فكلها لك.",
       "ANORA is free and will stay free. A donation helps improve it and bring it to more devices. Every feature is already yours, so it opens nothing extra."),
 "l": ("رقم الحساب", "Account number"), "copy": ("نسخ الرقم", "Copy number"), "ok": ("نُسخ الرقم", "Copied"),
 "dua": ("ودعاؤك أحبّ إلينا.", "And your dua is dearer to us.")}

FAQ = {"h": ("أسئلة شائعة", "Common questions"), "items": [
 (("هل أنورا مجاني فعلاً؟", "Is ANORA really free?"), ("نعم، بكل ميزاته وبلا إعلانات. التبرّع اختياري ولا يفتح شيئاً.", "Yes, every feature, with no ads. Donating is optional and changes nothing in the app.")),
 (("هل يعمل بلا إنترنت؟", "Does it work offline?"), ("المصحف والبحث والحفظ والأذكار والمواقيت تعمل دون اتصال. وتحتاج الإنترنت لتنزيل التلاوات وتفسيري الطبري والقرطبي ومحرّك المتابعة أول مرة.",
   "The mushaf, search, memorisation, adhkar and prayer times all do. You need a connection to download recitations, two of the longer tafsirs and, the first time, the recitation engine.")),
 (("ما الرواية والطبعة؟", "Which reading and print is it?"), ("رواية حفص عن عاصم، بترتيب صفحات مصحف المدينة النبوية في ٦٠٤ صفحات.", "Hafs from Asim, with the 604-page layout of the Madinah mushaf.")),
 (("هل يغني عن المعلّم؟", "Can it replace a teacher?"), ("لا. هو يعينك على المراجعة بين الدروس، وقد يخطئ. والقرآن يؤخذ بالمشافهة عن معلّم متقن.", "No. It helps you review between lessons, and it can be wrong. The Quran is learnt by ear from a qualified teacher.")),
 (("على أي الأجهزة يعمل؟", "Which devices does it run on?"), ("هواتف أندرويد وأجهزتها اللوحية والقابلة للطي وChromebook من Google Play، وحواسيب Windows من Microsoft Store.", "Android phones, tablets, foldables and Chromebooks from Google Play, and Windows computers from the Microsoft Store.")),
 (("ما الذي بالإنكليزية؟", "How much of it is in English?"), ("الواجهة كلها ومعاني الآيات من صحيح إنترناشونال أو مركز رواد، وأذكار حصن المسلم. أما التفاسير ومعاني الكلمات فبالعربية.",
   "The whole interface, the meanings of the ayahs (Saheeh International or Rowwad, from QuranEnc.com) and the adhkar. The tafsirs and the word meanings are in Arabic.")),
 (("وجدت خطأً، كيف أبلّغ؟", "I found a mistake. How do I report it?"), ("من المزيد، ثم «أرسل تقرير خطأ». وفي لوحة كل آية زر للتبليغ عن خطأ في النص أو التفسير أو الصوت.", "Open More, then the problem report. Every ayah panel also has a button to report an error in the text, tafsir or audio.")),
 ]}

END = {"h": ("ابدأ من حيث توقّفت", "Begin where you left off"), "p": ("نزّل أنورا وافتح المصحف.", "Download ANORA and open the mushaf."),
 "foot": ("لا تنسونا من صالح دعائكم.", "Please keep us in your duas."), "by": ("تطوير مصطفى نصير عبد العكيدي", "Made by Mustafa Naseer Abd Al-Ukaidi")}

PRIVACY = {"title": ("سياسة الخصوصية | أنورا", "Privacy policy | ANORA"), "back": ("العودة إلى الموقع", "Back to the site"), "desc": ("ما الذي يبقى على جهازك، وما الذي يتصل بالإنترنت في أنورا.", "What stays on your device, and what goes online, in ANORA.")}
