#!/usr/bin/env python3
"""Proofread the lemma list of data/words.json (the corpus spells some lemmas cut short).

Shown as whole words in «سماء القرآن» and the word explorer, so a lemma must be a complete word:
- past verbs stored with a stray damma or sukun (ذاقُ, أَكْمَلْ) get their fatha: ذاقَ, أَكْمَلَ
- doubled verbs (أَحْبَبْ) are joined: أَحَبَّ; weak endings (جَرَيْ, بَلَوْ, مَشَ) become جَرَى, بَلَا, مَشَى
- verbs that are only ever an imperative or a cut present (اغْسِلُ, يَسْتَفْتُ) show their most used word in the
  Quran itself (يَسْتَفْتُونَكَ), without its leading conjunction, unless DICT gives their dictionary form (اغْسِلُ → غَسَلَ;
  the sheikh's review of council round 49: a lemma is the dictionary form in plain spelling, not an inflected Uthmani word)
- nouns written with an open ta in the mushaf (امْرَأَت) get their ta marbuta: امْرَأَة
- a few corpus lemmas join two different words (SPLIT): their words are moved to a lemma of their own
- the sheikh's review of round 54: wrong rule outputs (أَسَلَ → أَسالَ, ثُقِفَ → ثَقِفَ), forms still inflected or in mushaf
  spelling (يَطْهُرْنَ → طَهُرَ, يَرْجُوا۟ → رَجا, يَسْتَنۢبِطُ → اسْتَنْبَطَ), cut pasts (أَعْلَن → أَعْلَنَ) and doubled pasts
  ending in damma and shadda (عَضُّ → عَضَّ: NFC puts the damma before the shadda)
Run again any time: it only changes what still needs it. Prints every change.
DICT and MAN are keyed by the lemma as the corpus spells it, before any rule here. The data now holds the tool's
output, so a new entry for a lemma the rules already changed only applies from the corpus file:
  git show 68ce47f:data/words.json > data/words.json && python3 tools/lemma_fix.py
(68ce47f is the last commit before this tool; the run then rebuilds every fix, old and new.)
"""
import json,unicodedata as U,re,collections
import sys,os
P=os.path.join(os.path.dirname(__file__),'..','data','words.json')
d=json.load(open(P,encoding='utf-8'))
H='ً-ْٰۖ-ۭـ'
N=lambda s:U.normalize('NFC',s)
# lemma id: (its names, corpus and fixed), [(pattern searched in "word|description", target)]; target is a
# lemma id or a new lemma's text (reused if a lemma of that text and root already exists)
SPLIT={
  333:(('عَصا',),[(r'\|فعل','عَصَى')]),            # عَصَاكَ the staff (root عصو) / عَصَوْا disobeyed (root عصي)
  257:(('لَبَسْ','لَبَسَ'),[('لْبَسُ','لَبِسَ')]),     # يَلْبِسُونَ mix up (لَبَسَ) / يَلْبَسُونَ wear (لَبِسَ)
  2552:(('قَدِمْ','قَدِمَ'),[('قْدُمُ','قَدَمَ')]),     # وَقَدِمْنَا (قَدِمَ) / يَقْدُمُ قَوْمَهُ (قَدَمَ)
  3974:(('تَمارَ','تَمارَى','يُمَارُونَ'),[('مَارُونَ|مَٰرُونَ',3022)]),  # يُمَارُونَ، تُمَٰرُونَهُ are مارَى (فاعَلَ), lemma 3022
}
def b36(n):
  t=''
  while True:
    n,k=divmod(n,36);t='0123456789abcdefghijklmnopqrstuvwxyz'[k]+t
    if not n:return t
def split():
  out=[]
  for i,(names,rules) in SPLIT.items():
    if N(d['l'][i]) not in {N(x) for x in names}:print('split skipped, lemma',i,'is',d['l'][i]);continue
    for ai,a in enumerate(d['a']):
      ws=a.split(' ')
      for j,w in enumerate(ws):
        r,l,m,sg=w.split(',')
        if int(l,36)-1!=i:continue
        segs=[d['s'][int(x,36)].rsplit('|',1) for x in sg.split('.')]
        txt=N(''.join(t for t,_ in segs))+'|'+d['d'][int(segs[int(m,36)][1])]
        for pat,to in rules:
          if not re.search(pat,txt):continue
          if isinstance(to,str):
            same=[k for k,x in enumerate(d['l']) if N(x)==N(to) and any(int(v.split(',')[0],36)==int(r,36) and int(v.split(',')[1],36)-1==k for b in d['a'] for v in b.split(' '))]
            if same:to=same[0]
            else:d['l'].append(N(to));to=len(d['l'])-1
          ws[j]=','.join((r,b36(to+1),m,sg));out.append((d['l'][i],to,txt.split('|')[0]));break
      d['a'][ai]=' '.join(ws)
  return out
SP=split()
occ=collections.defaultdict(list)
for a in d['a']:
  for w in a.split(' '):
    r,l,m,sg=w.split(',');r=int(r,36)-1;l=int(l,36)-1;m=int(m,36);sg=[int(x,36) for x in sg.split('.')]
    if r<0 or l<0:continue
    segs=[d['s'][x].rsplit('|',1) for x in sg]
    occ[l].append((''.join(t for t,_ in segs[m:]),d['d'][int(segs[m][1])],r))
def bare(s):return re.sub('['+H+']','',N(s))
MAN={'كِيدُ':'كادَ','عَنَت':'عَنَت','لَقُ':'لَقِيَ','عُذْ':'عاذَ','شَقُ':'شَقِيَ','لُمْ':'لامَ','زُرْ':'زارَ','عَنِ':'عَنِتَ','مَكَّ':'مَكَّنَ','أَلَ':'أَلانَ'}
DICT={'اسْتَعِينُ': 'اسْتَعانَ', 'تَعْثَ': 'عَثِيَ', 'تُفادُ': 'فادَى', 'يَتَمَنَّ': 'تَمَنَّى', 'راعِ': 'راعَى', 'هاتُ': 'هاتِ', 'يَصُمْ': 'صامَ', 'كَبِّرْ': 'كَبَّرَ', 'باشِرُ': 'باشَرَ', 'سَرِّحُ': 'سَرَّحَ', 'تَراضَ': 'تَراضَى', 'صُرْ': 'صارَ', 'يَبْخَسْ': 'بَخَسَ', 'اسْتَشْهِدُ': 'اسْتَشْهَدَ', 'تَعالَ': 'تَعالَى', 'يَأْلُ': 'أَلا', 'يَخْذُلْ': 'خَذَلَ', 'صابِرُ': 'صابَرَ', 'رابِطُ': 'رابَطَ', 'عاشِرُ': 'عاشَرَ', 'اهْجُرْ': 'هَجَرَ', 'امْسَحُ': 'مَسَحَ', 'يَعْدُ': 'عَدا', 'اصْطادُ': 'اصْطادَ', 'اغْسِلُ': 'غَسَلَ', 'يُنفَ': 'نَفَى', 'اقْتَدِهْ': 'اقْتَدَى', 'نَسْتَدْرِجُ': 'اسْتَدْرَجَ', 'اسْتَعِذْ': 'اسْتَعاذَ', 'أَنصِتُ': 'أَنْصَتَ', 'اثْبُتُ': 'ثَبَتَ', 'سِيحُ': 'ساحَ', 'خَلُّ': 'خَلَّى', 'يُرْضُ': 'أَرْضَى', 'اغْلُظْ': 'غَلُظَ', 'يَلُ': 'وَلِيَ', 'ارْتَقِبْ': 'ارْتَقَبَ', 'اطْرَحُ': 'طَرَحَ', 'أَسْتَخْلِصْ': 'اسْتَخْلَصَ', 'فا': 'فَم', 'اجْنُبْ': 'جَنَبَ', 'اخْفِضْ': 'خَفَضَ', 'اصْدَعْ': 'صَدَعَ', 'تُصاحِبْ': 'صاحَبَ', 'تُساقِطْ': 'ساقَطَ', 'تَساقَطَ': 'ساقَطَ', 'اصْطَبِرْ': 'اصْطَبَرَ', 'اخْلَعْ': 'خَلَعَ', 'اضْمُمْ': 'ضَمَّ', 'حَرِّقُ': 'حَرَّقَ', 'يَسْلُبْ': 'سَلَبَ', 'اخْسَأُ': 'خَسَأَ', 'اجْلِدُ': 'جَلَدَ', 'نَكِّرُ': 'نَكَّرَ', 'اقْصِدْ': 'قَصَدَ', 'باعِدْ': 'باعَدَ', 'امْتازُ': 'امْتازَ', 'نُنَكِّسْ': 'نَكَّسَ', 'يَرْتَقُ': 'ارْتَقَى', 'الْغَ': 'لَغا', 'أَبْشِرُ': 'أَبْشَرَ', 'يُوبِقْ': 'أَوْبَقَ', 'يُلاقُ': 'لاقَى', 'اعْتِلُ': 'عَتَلَ', 'يُحْفِ': 'أَحْفَى', 'تَواصَ': 'تَواصَى', 'يَطْمِثْ': 'طَمَثَ', 'الْتَمِسُ': 'الْتَمَسَ', 'انشُزُ': 'نَشَزَ', 'اعْتَبِرُ': 'اعْتَبَرَ', 'فارِقُ': 'فارَقَ', 'نَسِمُ': 'وَسَمَ', 'تَنادَ': 'تَنادَى', 'صَلُّ': 'صَلَّى', 'تَحَرَّ': 'تَحَرَّى', 'انْحَرْ': 'نَحَرَ'}
DICT.update({
  # round 54, wrong rule outputs: the active verb is the lemma when the Quran has it
  'أَسَلْ':'أَسالَ','ثُقِفُ':'ثَقِفَ','أُغْرِقُ':'أَغْرَقَ','أُعِيدُ':'أَعادَ','قُتِّلُ':'قَتَّلَ','وُقِفُ':'وَقَفَ','أُتْرِفُ':'أَتْرَفَ','مُزِّقْ':'مَزَّقَ',
  'تَمارَ':'تَمارَى','انفَضُّ':'انْفَضَّ',
  # forms still inflected
  'يَطْهُرْ':'طَهُرَ','يُؤْلُ':'آلَى','يُرْضِعْ':'أَرْضَعَ','نُنشِزُ':'أَنْشَزَ','يُؤَدِّ':'أَدَّى','أُعِيذُ':'أَعاذَ','يَلْ':'لَوَى','نُداوِلُ':'داوَلَ',
  'شاوِرْ':'شاوَرَ','يَسْتَخْفُ':'اسْتَخْفَى','يَسْتَفْتُ':'اسْتَفْتَى','يُراءُ':'راءَى','يَتَناهَ':'تَناهَى','يَمْتَرُ':'امْتَرَى','يَلْعَبْ':'لَعِبَ',
  'تَنْهَرْ':'نَهَرَ','شارِكْ':'شارَكَ','يُهَيِّئْ':'هَيَّأَ','تُمارِ':'مارَى','حُلُّ':'حَلَّى','يَسْطُ':'سَطا','كاتِبُ':'كاتَبَ','يَزْنُ':'زَنَى',
  'تَصْطَلُ':'اصْطَلَى','أَوْزِعْ':'أَوْزَعَ','تُمْسُ':'أَمْسَى','تَخْضَعْ':'خَضَعَ','تَبَرَّجْ':'تَبَرَّجَ','يَدَّعُ':'ادَّعَى','أَكْفِلْ':'أَكْفَلَ',
  'نَتَجاوَزُ':'تَجاوَزَ','تُورُ':'أَوْرَى','سابِقُ':'سابَقَ','يَحِضْ':'حاضَ','يَسْتَثْنُ':'اسْتَثْنَى','يَسْتَوْفُ':'اسْتَوْفَى','أَمْهِلْ':'أَمْهَلَ',
  'نُقْرِئُ':'أَقْرَأَ','يَثْنُ':'ثَنَى',
  # pasts that lost their last vowel
  'أَعْلَن':'أَعْلَنَ','أَكْنَن':'أَكَنَّ','تَدايَن':'تَدايَنَ','لِن':'لانَ','عَقَّد':'عَقَّدَ','فَرَّط':'فَرَّطَ','طَرَد':'طَرَدَ','تَواعَد':'تَواعَدَ',
  'أَثْخَن':'أَثْخَنَ','حَصَد':'حَصَدَ','أَسْكَن':'أَسْكَنَ','آذَن':'آذَنَ','عَبَّد':'عَبَّدَ','مَهَّد':'مَهَّدَ','يَغْتَب':'اغْتابَ','يَحْزُن':'حَزِنَ',
  # misspelt
  'أَوْصا':'أَوْصَى','تَلَى':'تَلا','زَكَى':'زَكا','حَىَّ':'حَيِيَ',
  # mushaf marks left in the lemma
  'يَسْتَحْىِۦ':'اسْتَحْيا','يَرْجُوا۟':'رَجا','يَدْرَؤُا۟':'دَرَأَ','تَفْتَؤُا۟':'فَتِئَ','أَشْكُوا۟':'شَكا','يَتَفَيَّؤُا۟':'تَفَيَّأَ','أَتَوَكَّؤُا۟':'تَوَكَّأَ',
  'تَظْمَؤُا۟':'ظَمِئَ','يَعْبَؤُا۟':'عَبَأَ','يُنَشَّؤُا۟':'نَشَّأَ','نَسْفَعًۢ':'سَفَعَ','يَسْتَنۢبِطُ':'اسْتَنْبَطَ','يَسْتَنۢبِئُ':'اسْتَنْبَأَ',
  'يَنۢبَغِي':'انْبَغَى','تَنۢبُتُ':'نَبَتَ','أَنۢبَأَ':'أَنْبَأَ','أَنۢبَتَ':'أَنْبَتَ','انۢبَجَسَتْ':'انْبَجَسَ',
  # cut jussives and imperatives
  'دَعْ':'وَدَعَ','يَأْنِ':'أَنَى','يَعْشُ':'عَشا','يَسْرِ':'سَرَى','يَشْفِ':'شَفَى','يَلِتْ':'لاتَ','يَأْتَلِ':'ائْتَلَى','أَلَتْ':'أَلَتَ',
  'أَصْبُ':'صَبا','تَقْفُ':'قَفا','عَيِي':'عَيِيَ','هُزِّ':'هَزَّ','حَرِّضِ':'حَرَّضَ','ابْلَعِ':'بَلَعَ','أَقْلِعِ':'أَقْلَعَ','أَوِّبِ':'أَوَّبَ',
  'مَهِّلِ':'مَهَّلَ','أَفْرِغْ':'أَفْرَغَ','ثَبَّتْ':'ثَبَّتَ','شَرِّدْ':'شَرَّدَ','أَجْلِبْ':'أَجْلَبَ',
})
MAN.update(DICT)
MAN={N(k):v for k,v in MAN.items()}
def fix(l):
  w=N(d['l'][l]);O=occ[l]
  if w in MAN:return N(MAN[w]),'man'
  if not O:return w,''
  pos=[p for _,p,_ in O];root=d['r'][O[0][2]];verb=sum('فعل' in p for p in pos)>len(pos)/2
  past=any('ماض' in p for p in pos)
  form=re.sub('[ۖ-ۭ]','',N(collections.Counter(t for t,_,_ in O).most_common(1)[0][0]))
  if verb:
    if root[-1] in 'وي' and bare(w)[-1] not in 'ويىا' and not re.search('تْ$|تِ$',w):
      if w.endswith('َ') and not re.match('^[يتن][َُ]',w):return w+('ا' if root[-1]=='و' and len(bare(w))==2 else 'ى'),'weakP'
      return form,'weakF'
    if not re.search('[ُْ]ّ?$',w) or w.endswith('تْ'):return w,''
    if not past:
      if re.search('ُّ?$',w) and re.match('^[يت][َُ]',w):
        if root[-1] in 'وي' and bare(w)[-1] not in 'ويىا':return form,'weak'
        return w,'present'
      return form,'form'
    if re.search('َّ?يْ$',w) or re.search('َيْ$',w):f=re.sub('يْ$','ى',w);k='pastY'
    elif re.search('َوْ$',w):f=w[:-2]+'ا';k='pastW'
    else:
      m=re.match(r'^(.*?)([^'+H+'])ْ?([^'+H+'])َ\3ْ$',w)
      if m and False:pass
      m=re.match(r'^(.*)([^'+H+r'])َ\2ْ$',w)
      if m:
        pre=m.group(1);pre=re.sub('ْ$','َ',pre)
        f=pre+m.group(2)+'َّ';k='dbl'
      elif w.endswith('ّ'):f=N(w[:-2]+'َّ');k='dbl'
      else:f=w[:-1]+'َ';k='past'
    if len(bare(f))+N(f).count('ّ')<3:return form,'short'
    return f,k
  if re.search('َت$',w) or re.search('يَّت$',w):return w[:-1]+'ة','ta'
  return w,''

def main():
  ch=[]
  for l in sorted(occ):
    f,k=fix(l)
    if f!=N(d['l'][l]):ch.append((k,d['l'][l],f));d['l'][l]=f
  for a,b,t in SP:print('split',a,'→',d['l'][b],t)
  for k,a,b in ch:print(k,a,'→',b)
  print(len(ch),'lemmas fixed')
  if ch or SP:
    with open(P,'w',encoding='utf-8') as fh:json.dump(d,fh,ensure_ascii=False,separators=(',',':'))
if __name__=='__main__':main()
