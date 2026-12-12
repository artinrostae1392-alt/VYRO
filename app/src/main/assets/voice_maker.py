# VYRO VoiceMaker — Persian/English single and multi-speaker speech.
import os, re, json, asyncio, time, hashlib, zipfile, urllib.request

CHAT_KEY = re.sub(r'[^A-Za-z0-9_-]+', '_', str(globals().get('CHAT_ID','private')))[:40] or 'private'
STATE_PATH = os.path.join(DOWNLOAD_DIR, 'voice_maker_' + CHAT_KEY + '.json')
MAX_TEXT = 6000
VOICES = {
 'female': {'fa':'fa-IR-DilaraNeural','en':'en-US-AriaNeural'},
 'male': {'fa':'fa-IR-FaridNeural','en':'en-US-GuyNeural'},
 'robot': {'fa':'fa-IR-FaridNeural','en':'en-US-EricNeural'},
 'child': {'fa':'fa-IR-DilaraNeural','en':'en-US-AnaNeural'},
 'boy': {'fa':'fa-IR-FaridNeural','en':'en-US-ChristopherNeural'},
 'girl': {'fa':'fa-IR-DilaraNeural','en':'en-US-AnaNeural'}
}
TYPE_FA = {'female':'زن','male':'مرد','robot':'ربات','child':'کودک','boy':'پسر بچه','girl':'دختر بچه'}
DEFAULTS = {'language':'auto','voice':'female','rate':0,'pitch':0,'style':'friendly','mode':'single',
 'speaker_voices':{'1':'female','2':'male','3':'girl','4':'boy','5':'robot'}}
STYLES = {'formal':(0,0),'friendly':(0,0),'calm':(-12,-3),'energetic':(12,4),'news':(-2,-1)}
STYLE_FA = {'formal':'رسمی','friendly':'دوستانه','calm':'آرام','energetic':'پرانرژی','news':'خبری'}

def _state():
 try:
  with open(STATE_PATH,'r',encoding='utf-8') as f: data=json.load(f)
 except Exception: data={}
 data.setdefault('settings',{})
 for k,v in DEFAULTS.items():
  if k not in data['settings']: data['settings'][k]=v
 if not isinstance(data['settings'].get('speaker_voices'),dict): data['settings']['speaker_voices']=dict(DEFAULTS['speaker_voices'])
 data.setdefault('history',[]); data.setdefault('pending',False)
 return data

def _save(data):
 os.makedirs(DOWNLOAD_DIR,exist_ok=True)
 tmp=STATE_PATH+'.tmp'
 with open(tmp,'w',encoding='utf-8') as f: json.dump(data,f,ensure_ascii=False)
 os.replace(tmp,STATE_PATH)

def _keyboard(message,rows):
 return 'KEYBOARD:'+json.dumps({'text':message,'buttons':rows},ensure_ascii=False)

def _api(method,payload):
 token=str(globals().get('BOT_TOKEN','')).strip()
 platform=str(globals().get('BOT_PLATFORM','telegram')).lower()
 if not token: return {}
 base='https://api.telegram.org/bot'+token+'/' if platform=='telegram' else 'https://botapi.rubika.ir/v3/'+token+'/'
 req=urllib.request.Request(base+method,data=json.dumps(payload,ensure_ascii=False).encode(),headers={'Content-Type':'application/json'})
 with urllib.request.urlopen(req,timeout=10) as r: result=json.loads(r.read(200000).decode())
 if platform=='telegram':
  if not result.get('ok'): raise RuntimeError(result.get('description','Telegram API error'))
  return result.get('result',{})
 if str(result.get('status','')).upper()!='OK': raise RuntimeError(result.get('status_det') or result.get('message') or 'Rubika API error')
 return result.get('data',{})

def _progress_start():
 try:
  result=_api('sendMessage',{'chat_id':str(CHAT_ID),'text':'🎙 در حال آماده‌سازی ویس\n[░░░░░░░░░░] ۰٪'})
  return str(result.get('message_id') or '') or None
 except Exception: return None

def _progress(mid,p,label='در حال ساخت ویس'):
 if not mid: return
 p=max(0,min(100,int(p))); bar='█'*(p//10)+'░'*(10-p//10)
 digits=str(p).translate(str.maketrans('0123456789','۰۱۲۳۴۵۶۷۸۹'))
 try: _api('editMessageText',{'chat_id':str(CHAT_ID),'message_id':str(mid),'text':'🎙 '+label+'\n['+bar+'] '+digits+'٪'})
 except Exception: pass

def _language(text,setting):
 if setting in ('fa','en'): return setting
 return 'fa' if re.search(r'[\u0600-\u06FF]',text or '') else 'en'

def _voice(kind,lang): return VOICES.get(kind,VOICES['female']).get(lang,VOICES['female']['fa'])

def _rate_pitch(s,kind):
 sr,sp=STYLES.get(s.get('style','friendly'),(0,0))
 rate=max(-50,min(50,int(s.get('rate',0))+sr))
 pitch=max(-50,min(50,int(s.get('pitch',0))+sp))
 if kind=='robot': pitch=max(-50,pitch-12)
 if kind in ('child','boy','girl'): pitch=min(50,pitch+12)
 return ('+' if rate>=0 else '')+str(rate)+'%',('+' if pitch>=0 else '')+str(pitch)+'Hz'

async def _make_mp3(text,voice,rate,pitch,path,callback=None):
 import edge_tts
 words=max(1,len(re.findall(r'\S+',text))); seen=0; last=0
 with open(path,'wb') as out:
  tts=edge_tts.Communicate(text,voice,rate=rate,pitch=pitch)
  async for part in tts.stream():
   if part.get('type')=='audio': out.write(part.get('data',b''))
   elif part.get('type')=='WordBoundary':
    seen+=1; pct=20+int(65*min(seen,words)/words)
    if callback and pct>=last+5: callback(pct); last=pct
 if not os.path.isfile(path) or os.path.getsize(path)<500: raise RuntimeError('فایل MP3 ساخته نشد یا خالی است.')

def _parse_speakers(text):
 matches=list(re.finditer(r'(?im)^\s*(?:گوینده|speaker)\s*([1-5])\s*[:：]\s*',text))
 if len(matches)<2: return None
 result={}
 for i,m in enumerate(matches):
  end=matches[i+1].start() if i+1<len(matches) else len(text)
  part=text[m.end():end].strip()
  if part: result.setdefault(m.group(1),[]).append(part)
 return result

def _create(text,data):
 text=(text or '').strip()
 if not text: return 'TEXT:متن خالی است.'
 if len(text)>MAX_TEXT: return 'TEXT:حداکثر طول متن ۶۰۰۰ نویسه است.'
 s=data['settings']; mid=_progress_start(); made=[]
 try:
  os.makedirs(DOWNLOAD_DIR,exist_ok=True)
  groups=_parse_speakers(text)
  if s.get('mode')=='multi' and not groups: raise ValueError('برای چندگوینده متن را با «گوینده ۱: ...» و «گوینده ۲: ...» بفرست.')
  lang=_language(text,s.get('language','auto'))
  stamp=hashlib.sha256((text+str(time.time_ns())).encode()).hexdigest()[:12]
  if groups:
   if not 2<=len(groups)<=5: raise ValueError('تعداد گوینده‌ها باید بین ۲ تا ۵ باشد.')
   output=os.path.join(DOWNLOAD_DIR,'VYRO_MultiVoice_'+stamp+'.zip')
   total=len(groups)
   for idx,(number,parts) in enumerate(sorted(groups.items(),key=lambda x:int(x[0]))):
    kind=s.get('speaker_voices',{}).get(number,'female')
    if kind not in VOICES: kind='female'
    rate,pitch=_rate_pitch(s,kind)
    path=os.path.join(DOWNLOAD_DIR,'Speaker_'+number+'.mp3')
    _progress(mid,10+int(75*idx/total),'ساخت گوینده '+number)
    cb=lambda p,n=idx: _progress(mid,10+int(75*(n+p/100)/total),'ساخت گوینده '+number)
    asyncio.run(_make_mp3('\n'.join(parts),_voice(kind,lang),rate,pitch,path,cb))
    made.append(path)
   _progress(mid,90,'ساخت فایل ZIP')
   with zipfile.ZipFile(output,'w',zipfile.ZIP_DEFLATED) as z:
    for path in made: z.write(path,os.path.basename(path))
   for path in made:
    try: os.remove(path)
    except Exception: pass
   label='چندگوینده ZIP'
  else:
   kind=s.get('voice','female'); rate,pitch=_rate_pitch(s,kind)
   output=os.path.join(DOWNLOAD_DIR,'VYRO_Voice_'+stamp+'.mp3')
   _progress(mid,10,'آماده‌سازی متن')
   asyncio.run(_make_mp3(text,_voice(kind,lang),rate,pitch,output,lambda p:_progress(mid,p,'تبدیل متن به MP3')))
   label=_voice(kind,lang)
  data['history'].insert(0,{'path':output,'text':text[:90],'voice':label,'time':int(time.time())})
  data['history']=data['history'][:15]; data['pending']=False; _save(data)
  _progress(mid,96,'ارسال فایل')
  return 'FILE:'+output
 except Exception as e:
  data['pending']=False; _save(data)
  for path in made:
   try: os.remove(path)
   except Exception: pass
  _progress(mid,100,'ساخت ناموفق بود')
  return 'TEXT:ساخت ویس ناموفق بود: '+str(e)[:200]

def _menu(data,msg='🎙 ویس‌ساز VYRO آماده است!'):
 s=data['settings']; mode='چندگوینده' if s.get('mode')=='multi' else 'تک‌گوینده'
 lang={'fa':'فارسی','en':'English','auto':'تشخیص خودکار'}.get(s.get('language'),'تشخیص خودکار')
 voice=TYPE_FA.get(s.get('voice'),'زن'); style=STYLE_FA.get(s.get('style'),'دوستانه')
 caption=msg+'\n\n🎛 '+mode+' • 🌐 '+lang+'\n🎧 '+voice+' • 🎭 '+style+'\n⚡ سرعت '+str(s.get('rate',0))+'٪ • زیر و بمی '+str(s.get('pitch',0))+'Hz'
 return _keyboard(caption,[
  ['🎙 ساخت ویس','🎭 حالت چندگوینده'],
  ['👩 زن','👨 مرد','🤖 ربات'],
  ['🧒 کودک','👦 پسر بچه','👧 دختر بچه'],
  ['🌐 خودکار','🇮🇷 فارسی','🇬🇧 English'],
  ['🐢 آرام','⚡ پرانرژی','📰 خبری'],
  ['🎚 سرعت -10','🎚 سرعت +10','⏺ سرعت عادی'],
  ['🔊 زیر و بمی -5','🔊 زیر و بمی +5','🔊 زیر و بمی عادی'],
  ['📚 تاریخچه','❓ راهنما']
 ])

def handle_message(text):
 msg=(text or '').strip(); data=_state(); s=data['settings']
 if msg in ('/start','بازگشت به منو'): data['pending']=False; _save(data); return _menu(data)
 if msg in ('❓ راهنما','/help'):
  return 'TEXT:برای چندگوینده متن را این‌طور بفرست:\nگوینده ۱: سلام\nگوینده ۲: سلام، خوبی؟\nتا ۵ گوینده.\nتغییر صدای گوینده: /speaker 1 robot\nانواع: female, male, robot, child, boy, girl\nسرعت: /rate 15 • زیر و بمی: /pitch -5'
 if msg in ('🎙 ساخت ویس','ساخت ویس'): data['pending']=True; _save(data); return 'TEXT:متنت را بفرست. برای چندگوینده از قالب «گوینده ۱: ...» استفاده کن.'
 if msg in ('🎭 حالت چندگوینده','چندگوینده'): s['mode']='single' if s.get('mode')=='multi' else 'multi'; _save(data); return _menu(data,'حالت تغییر کرد.')
 voices={'👩 زن':'female','👨 مرد':'male','🤖 ربات':'robot','🧒 کودک':'child','👦 پسر بچه':'boy','👧 دختر بچه':'girl'}
 if msg in voices: s['voice']=voices[msg]; _save(data); return _menu(data,'نوع صدا تغییر کرد.')
 langs={'🌐 خودکار':'auto','🇮🇷 فارسی':'fa','🇬🇧 English':'en'}
 if msg in langs: s['language']=langs[msg]; _save(data); return _menu(data,'زبان تغییر کرد.')
 styles={'🐢 آرام':'calm','⚡ پرانرژی':'energetic','📰 خبری':'news'}
 if msg in styles: s['style']=styles[msg]; _save(data); return _menu(data,'سبک گفتار تغییر کرد.')
 if msg.startswith('🎚 سرعت '):
  try: s['rate']=max(-50,min(50,int(msg.split()[-1].replace('+',''))))
  except Exception: return 'TEXT:سرعت باید بین ۵۰- تا ۵۰+ باشد.'
  _save(data); return _menu(data,'سرعت تغییر کرد.')
 if msg.startswith('🔊 زیر و بمی '):
  try: s['pitch']=max(-50,min(50,int(msg.split()[-1].replace('+',''))))
  except Exception: return 'TEXT:زیر و بمی باید بین ۵۰- تا ۵۰+ باشد.'
  _save(data); return _menu(data,'زیر و بمی تغییر کرد.')
 if msg.startswith('/speaker '):
  try:
   _,num,kind=msg.split()
   if num not in ('1','2','3','4','5') or kind not in VOICES: raise ValueError()
   s['speaker_voices'][num]=kind; s['mode']='multi'; _save(data); return _menu(data,'صدای گوینده '+num+' تغییر کرد.')
  except Exception: return 'TEXT:نمونه: /speaker 1 female'
 if msg.startswith('/rate '):
  try: s['rate']=max(-50,min(50,int(msg.split()[1])))
  except Exception: return 'TEXT:نمونه /rate 15'
  _save(data); return _menu(data,'سرعت تغییر کرد.')
 if msg.startswith('/pitch '):
  try: s['pitch']=max(-50,min(50,int(msg.split()[1])))
  except Exception: return 'TEXT:نمونه /pitch -5'
  _save(data); return _menu(data,'زیر و بمی تغییر کرد.')
 if msg=='📚 تاریخچه':
  items=data.get('history',[])
  if not items: return 'TEXT:تاریخچه خالی است.'
  return 'TEXT:📚 تاریخچه:\n'+'\n'.join(str(i+1)+'. '+x.get('text','ویس')[:45] for i,x in enumerate(items[:10]))+'\nبرای ارسال دوباره: ارسال ۱'
 if msg.startswith('ارسال '):
  try:
   path=data['history'][int(msg.split()[1])-1]['path']
   if os.path.isfile(path): return 'FILE:'+path
  except Exception: pass
  return 'TEXT:این فایل در تاریخچه پیدا نشد.'
 if msg.startswith('/voice '): return _create(msg[7:],data)
 if data.get('pending') and msg: return _create(msg,data)
 return _menu(data,'برای شروع «ساخت ویس» را بزن.')

def handle_file(path):
 return 'TEXT:برای ساخت ویس، متن را ارسال کن.'
