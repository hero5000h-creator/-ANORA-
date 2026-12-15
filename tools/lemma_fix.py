#!/usr/bin/env python3
"""Proofread the lemma list of data/words.json (the corpus spells some lemmas cut short).

Shown as whole words in «سماء القرآن» and the word explorer, so a lemma must be a complete word:
- past verbs stored with a stray damma or sukun (ذاقُ, أَكْمَلْ) get their fatha: ذاقَ, أَكْمَلَ
- doubled verbs (أَحْبَبْ) are joined: أَحَبَّ; weak endings (جَرَيْ, بَلَوْ, مَشَ) become جَرَى, بَلَا, مَشَى
- verbs that are only ever an imperative or a cut present (اغْسِلُ, يَسْتَفْتُ) show their most used word in the
  Quran itself (يَسْتَفْتُونَكَ), without its leading conjunction, unless DICT gives their dictionary form (اغْسِلُ → غَسَلَ;
  the sheikh's review of council round 49: a lemma is the dictionary form in plain spelling, not an inflected Uthmani word)
- nouns written with an open ta in the mushaf (امْرَأَت) get their ta marbuta: امْرَأَة
Run again any time: it only changes what still needs it. Prints every change.
"""
import json,unicodedata as U,re,collections
import sys,os
P=os.path.join(os.path.dirname(__file__),'..','data','words.json')
d=json.load(open(P,encoding='utf-8'))
H='ً-ْٰۖ-ۭـ'
occ=collections.defaultdict(list)
for a in d['a']:
  for w in a.split(' '):
    r,l,m,sg=w.split(',');r=int(r,36)-1;l=int(l,36)-1;m=int(m,36);sg=[int(x,36) for x in sg.split('.')]
    if r<0 or l<0:continue
    segs=[d['s'][x].rsplit('|',1) for x in sg]
    occ[l].append((''.join(t for t,_ in segs[m:]),d['d'][int(segs[m][1])],r))
N=lambda s:U.normalize('NFC',s)
def bare(s):return re.sub('['+H+']','',N(s))
MAN={'كِيدُ':'كادَ','عَنَت':'عَنَت','لَقُ':'لَقِيَ','عُذْ':'عاذَ','شَقُ':'شَقِيَ','لُمْ':'لامَ','زُرْ':'زارَ','عَنِ':'عَنِتَ','مَكَّ':'مَكَّنَ','أَلَ':'أَلانَ'}
DICT={'اسْتَعِينُ': 'اسْتَعانَ', 'تَعْثَ': 'عَثِيَ', 'تُفادُ': 'فادَى', 'يَتَمَنَّ': 'تَمَنَّى', 'راعِ': 'راعَى', 'هاتُ': 'هاتِ', 'يَصُمْ': 'صامَ', 'كَبِّرْ': 'كَبَّرَ', 'باشِرُ': 'باشَرَ', 'سَرِّحُ': 'سَرَّحَ', 'تَراضَ': 'تَراضَى', 'صُرْ': 'صارَ', 'يَبْخَسْ': 'بَخَسَ', 'اسْتَشْهِدُ': 'اسْتَشْهَدَ', 'تَعالَ': 'تَعالَى', 'يَأْلُ': 'أَلا', 'يَخْذُلْ': 'خَذَلَ', 'صابِرُ': 'صابَرَ', 'رابِطُ': 'رابَطَ', 'عاشِرُ': 'عاشَرَ', 'اهْجُرْ': 'هَجَرَ', 'امْسَحُ': 'مَسَحَ', 'يَعْدُ': 'عَدا', 'اصْطادُ': 'اصْطادَ', 'اغْسِلُ': 'غَسَلَ', 'يُنفَ': 'نَفَى', 'اقْتَدِهْ': 'اقْتَدَى', 'نَسْتَدْرِجُ': 'اسْتَدْرَجَ', 'اسْتَعِذْ': 'اسْتَعاذَ', 'أَنصِتُ': 'أَنْصَتَ', 'اثْبُتُ': 'ثَبَتَ', 'سِيحُ': 'ساحَ', 'خَلُّ': 'خَلَّى', 'يُرْضُ': 'أَرْضَى', 'اغْلُظْ': 'غَلُظَ', 'يَلُ': 'وَلِيَ', 'ارْتَقِبْ': 'ارْتَقَبَ', 'اطْرَحُ': 'طَرَحَ', 'أَسْتَخْلِصْ': 'اسْتَخْلَصَ', 'فا': 'فَم', 'اجْنُبْ': 'جَنَبَ', 'اخْفِضْ': 'خَفَضَ', 'اصْدَعْ': 'صَدَعَ', 'تُصاحِبْ': 'صاحَبَ', 'تُساقِطْ': 'ساقَطَ', 'تَساقَطَ': 'ساقَطَ', 'اصْطَبِرْ': 'اصْطَبَرَ', 'اخْلَعْ': 'خَلَعَ', 'اضْمُمْ': 'ضَمَّ', 'حَرِّقُ': 'حَرَّقَ', 'يَسْلُبْ': 'سَلَبَ', 'اخْسَأُ': 'خَسَأَ', 'اجْلِدُ': 'جَلَدَ', 'نَكِّرُ': 'نَكَّرَ', 'اقْصِدْ': 'قَصَدَ', 'باعِدْ': 'باعَدَ', 'امْتازُ': 'امْتازَ', 'نُنَكِّسْ': 'نَكَّسَ', 'يَرْتَقُ': 'ارْتَقَى', 'الْغَ': 'لَغا', 'أَبْشِرُ': 'أَبْشَرَ', 'يُوبِقْ': 'أَوْبَقَ', 'يُلاقُ': 'لاقَى', 'اعْتِلُ': 'عَتَلَ', 'يُحْفِ': 'أَحْفَى', 'تَواصَ': 'تَواصَى', 'يَطْمِثْ': 'طَمَثَ', 'الْتَمِسُ': 'الْتَمَسَ', 'انشُزُ': 'نَشَزَ', 'اعْتَبِرُ': 'اعْتَبَرَ', 'فارِقُ': 'فارَقَ', 'نَسِمُ': 'وَسَمَ', 'تَنادَ': 'تَنادَى', 'صَلُّ': 'صَلَّى', 'تَحَرَّ': 'تَحَرَّى', 'انْحَرْ': 'نَحَرَ'}
MAN.update(DICT)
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
    if not re.search('[ُْ]$',w) or w.endswith('تْ'):return w,''
    if not past:
      if w.endswith('ُ') and re.match('^[يت][َُ]',w):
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
  for k,a,b in ch:print(k,a,'→',b)
  print(len(ch),'lemmas fixed')
  if ch:
    with open(P,'w',encoding='utf-8') as fh:json.dump(d,fh,ensure_ascii=False,separators=(',',':'))
if __name__=='__main__':main()
