# VYRO VoiceMaker — Persian/English TTS, multi-speaker, history and media tools.
# Per-chat settings/history. Requires VYRO handle_message and handle_file hooks.
import os, re, json, asyncio, time, hashlib

CHAT_KEY = re.sub(r'[^A-Za-z0-9_-]+', '_', str(globals().get('CHAT_ID', 'private')))[:40] or 'private'
STATE_PATH = os.path.join(DOWNLOAD_DIR, 'voice_maker_' + CHAT_KEY + '.json')
MAX_TEXT = 3000
VOICES = {
    'female': {'fa':'fa-IR-DilaraNeural','en':'en-US-JennyNeural'},
    'male': {'fa':'fa-IR-FaridNeural','en':'en-US-GuyNeural'},
}
LANGUAGES = {'fa':'فارسی','en':'English','de':'Deutsch','fr':'Français','es':'Español','tr':'Türkçe','ru':'Русский','ar':'العربية'}
EFFECTS = {
    'صدای بم':'deep', 'صدای زیر':'high', 'رباتی':'robot', 'آهسته':'slow',
    'سریع':'fast', 'چیپمانک':'chipmunk', 'اکو':'echo', 'رادیویی':'radio'
}
DEFAULTS = {'language':'fa','voice':'female','style':'natural','rate':0,'pitch':0,'target_language':'en','source_language':'fa'}

def _state():
    try:
        with open(STATE_PATH, 'r', encoding='utf-8') as f: data = json.load(f)
    except Exception: data = {}
    data.setdefault('settings', dict(DEFAULTS))
    for key, value in DEFAULTS.items(): data['settings'].setdefault(key, value)
    data.setdefault('history', [])
    data.setdefault('pending_action', '')
    return data

def _save(data):
    os.makedirs(DOWNLOAD_DIR, exist_ok=True)
    tmp = STATE_PATH + '.tmp'
    with open(tmp, 'w', encoding='utf-8') as f: json.dump(data, f, ensure_ascii=False)
    os.replace(tmp, STATE_PATH)

def _keyboard(message, rows):
    return 'KEYBOARD:' + json.dumps({'text':message,'buttons':rows}, ensure_ascii=False)

def _remember(data, path, text, voice, title=''):
    data['history'].insert(0, {'file':os.path.basename(path),'path':path,'text':text[:100],
                               'voice':voice,'title':title or text[:32] or 'Voice','time':int(time.time())})
    data['history'] = data['history'][:50]
    _save(data)

async def _tts(text, voice, rate, pitch, path):
    import edge_tts
    await edge_tts.Communicate(text, voice, rate=rate, pitch=pitch).save(path)

def _create_voice(text, data, title=''):
    if not text.strip(): return 'TEXT:متنی برای تبدیل به صدا وارد نشده است.'
    if len(text) > MAX_TEXT: return 'TEXT:حداکثر طول متن ۳۰۰۰ نویسه است.'
    s = data['settings']
    lang = s.get('language','fa') if s.get('language') in ('fa','en') else 'fa'
    voice = VOICES[s.get('voice','female')][lang]
    rate_value = int(s.get('rate',0))
    rate = ('+' if rate_value >= 0 else '') + str(rate_value) + '%'
    pitch_value = int(s.get('pitch',0))
    pitch = ('+' if pitch_value >= 0 else '') + str(pitch_value) + 'Hz'
    digest = hashlib.sha256((text+voice+rate+pitch+str(time.time_ns())).encode()).hexdigest()[:12]
    path = os.path.join(DOWNLOAD_DIR, 'voice_'+digest+'.mp3')
    try:
        os.makedirs(DOWNLOAD_DIR, exist_ok=True)
        asyncio.run(_tts(text, voice, rate, pitch, path))
        if not os.path.isfile(path) or os.path.getsize(path) < 500: raise RuntimeError('خروجی صوتی خالی است.')
        _remember(data,path,text,voice,title)
        if s.get('style') == 'robot': return 'VOICE_EFFECT:'+path+'|robot'
        return 'FILE:'+path
    except Exception as exc:
        try:
            if os.path.exists(path): os.remove(path)
        except Exception: pass
        return 'TEXT:ساخت ویس ناموفق بود: '+str(exc)[:180]

def _make_dialogue(raw, data):
    lines = [x.strip() for x in raw.splitlines() if x.strip()]
    if not 2 <= len(lines) <= 5:
        return 'TEXT:گفت‌وگو باید ۲ تا ۵ خط داشته باشد؛ هر خط speaker|text باشد. نمونه:\nfemale|سلام!\nmale|خوبی؟'
    segments=[]
    for line in lines:
        if '|' not in line: return 'TEXT:فرمت هر خط باید speaker|text باشد.'
        speaker, text = line.split('|',1)
        speaker=speaker.strip().lower(); text=text.strip()
        if speaker not in ('female','male') or not text: return 'TEXT:گوینده باید female یا male باشد و متن خالی نباشد.'
        segments.append((speaker,text))
    if sum(len(t) for _,t in segments)>MAX_TEXT: return 'TEXT:مجموع متن بیشتر از ۳۰۰۰ نویسه است.'
    s=data['settings']; lang=s.get('language','fa') if s.get('language') in ('fa','en') else 'fa'
    rate=('%+d' % int(s.get('rate',0)))+'%'
    pitch=('%+d' % int(s.get('pitch',0)))+'Hz'
    output=os.path.join(DOWNLOAD_DIR,'dialogue_'+hashlib.sha256((raw+str(time.time_ns())).encode()).hexdigest()[:12]+'.mp3')
    parts=[]
    try:
        for i,(speaker,text) in enumerate(segments):
            part=output+'.'+str(i)+'.mp3'
            asyncio.run(_tts(text,VOICES[speaker][lang],rate,pitch,part)); parts.append(part)
        with open(output,'wb') as target:
            for part in parts:
                with open(part,'rb') as source: chunk=source.read()
                if chunk.startswith(b'ID3') and len(chunk)>=10:
                    size=((chunk[6]&127)<<21)|((chunk[7]&127)<<14)|((chunk[8]&127)<<7)|(chunk[9]&127)
                    chunk=chunk[10+size:]
                target.write(chunk)
        if os.path.getsize(output)<1000: raise RuntimeError('فایل گفت‌وگو ساخته نشد.')
        _remember(data,output,'گفت‌وگوی چندگوینده','multi-speaker','گفت‌وگوی چندگوینده')
        return 'FILE:'+output
    except Exception as exc:
        try:
            if os.path.exists(output): os.remove(output)
        except Exception: pass
        return 'TEXT:ساخت گفت‌وگو ناموفق بود: '+str(exc)[:180]
    finally:
        for part in parts:
            try: os.remove(part)
            except Exception: pass

def _history(data, query=''):
    items=data.get('history',[])
    if query: items=[x for x in items if query.casefold() in (x.get('title','')+' '+x.get('text','')).casefold()]
    if not items: return 'TEXT:موردی در تاریخچه پیدا نشد.'
    lines=['📚 تاریخچه ویس‌ها:']
    for i,item in enumerate(items[:10],1): lines.append(str(i)+'. '+item.get('title',item.get('text','ویس'))+' — '+item.get('voice',''))
    lines += ['', 'دستورات: جستجو در تاریخچه: عبارت | حذف تاریخچه: شماره | تغییر نام: شماره | نام | ارسال مجدد: شماره']
    return 'TEXT:'+'\n'.join(lines)

def _history_action(msg,data):
    if msg.startswith('جستجو در تاریخچه:'): return _history(data,msg.split(':',1)[1].strip())
    if msg.startswith('ارسال مجدد:'):
        try: item=data['history'][int(msg.split(':',1)[1].strip())-1]; path=item.get('path','')
        except Exception: return 'TEXT:شماره تاریخچه معتبر نیست.'
        return 'FILE:'+path if path and os.path.isfile(path) else 'TEXT:فایل این مورد دیگر وجود ندارد.'
    if msg.startswith('حذف تاریخچه:'):
        try: index=int(msg.split(':',1)[1].strip())-1; item=data['history'].pop(index)
        except Exception: return 'TEXT:شماره تاریخچه معتبر نیست.'
        try:
            path=item.get('path','')
            if path and os.path.isfile(path): os.remove(path)
        except Exception: pass
        _save(data); return 'TEXT:مورد انتخاب‌شده از تاریخچه حذف شد.'
    if msg.startswith('تغییر نام:'):
        try:
            part=msg.split(':',1)[1]; number,title=part.split('|',1)
            data['history'][int(number.strip())-1]['title']=title.strip()[:40]
        except Exception: return 'TEXT:فرمت صحیح: تغییر نام: شماره | نام جدید'
        _save(data); return 'TEXT:نام مورد تاریخچه تغییر کرد.'
    return None

def _help():
    return ('🎙 <b>VYRO VoiceMaker</b>\n\n'
            'ساخت ویس فارسی/انگلیسی، صدای زن/مرد، سبک طبیعی/رباتی، سرعت و زیر و بمی، گفت‌وگوی چندگوینده، تغییر افکت فایل صوتی، ترجمه صوتی، تبدیل PDF و تاریخچه.\n'
            'حداکثر متن هر خروجی: ۳۰۰۰ نویسه.')

def handle_message(text):
    msg=(text or '').strip(); data=_state(); s=data['settings']
    if msg in ('/start','/help'):
        data['pending_action']=''; _save(data)
        return _keyboard('🎙 به VoiceMaker خوش آمدی. یکی از بخش‌ها را انتخاب کن:',[
            ['🎙 ساخت ویس','🗣 گفت‌وگوی چندگوینده'],
            ['🎤 انتخاب صدا','🎭 سبک گفتار'],
            ['⚡ سرعت و زیر و بمی','🌐 زبان'],
            ['🎚 تغییر صدا','🌍 مترجم صوتی'],
            ['📄 تبدیل PDF به صدا','📚 تاریخچه'],
            ['⚙️ تنظیمات','❔ راهنما']])
    if msg in ('❔ راهنما','/help'): return 'TEXT:'+_help()
    if msg=='🎙 ساخت ویس':
        data['pending_action']='text'; _save(data)
        return 'TEXT:متن را بفرست. برای ساخت ویس انگلیسی، زبان را از منوی زبان روی English بگذار.'
    if msg=='🗣 گفت‌وگوی چندگوینده':
        data['pending_action']='dialogue'; _save(data)
        return 'TEXT:۲ تا ۵ خط بفرست؛ هر خط به شکل female|متن یا male|متن.\nنمونه:\nfemale|سلام!\nmale|حالت چطوره؟'
    if msg=='🎤 انتخاب صدا':
        return _keyboard('گوینده پیش‌فرض را انتخاب کن:',[['صدای زنانه','صدای مردانه'],['بازگشت به منو']])
    if msg=='صدای زنانه': s['voice']='female'; _save(data); return 'TEXT:صدای زنانه انتخاب شد.'
    if msg=='صدای مردانه': s['voice']='male'; _save(data); return 'TEXT:صدای مردانه انتخاب شد.'
    if msg=='🎭 سبک گفتار':
        return _keyboard('سبک گفتار را انتخاب کن:',[['طبیعی','رباتی'],['بازگشت به منو']])
    if msg=='طبیعی': s['style']='natural'; _save(data); return 'TEXT:سبک طبیعی انتخاب شد.'
    if msg=='رباتی': s['style']='robot'; _save(data); return 'TEXT:سبک رباتی انتخاب شد.'
    if msg=='⚡ سرعت و زیر و بمی':
        return _keyboard('سرعت گفتار را انتخاب کن:',[['سرعت -۴۰٪','سرعت -۲۰٪','سرعت عادی'],['سرعت +۲۰٪','سرعت +۴۰٪'],['زیر و بمی -۲۰Hz','زیر و بمی عادی','زیر و بمی +۲۰Hz'],['بازگشت به منو']])
    speed={'سرعت -۴۰٪':-40,'سرعت -۲۰٪':-20,'سرعت عادی':0,'سرعت +۲۰٪':20,'سرعت +۴۰٪':40}
    if msg in speed: s['rate']=speed[msg]; _save(data); return 'TEXT:سرعت ذخیره شد: '+msg
    pitch={'زیر و بمی -۲۰Hz':-20,'زیر و بمی عادی':0,'زیر و بمی +۲۰Hz':20}
    if msg in pitch: s['pitch']=pitch[msg]; _save(data); return 'TEXT:زیر و بمی ذخیره شد: '+msg
    if msg=='🌐 زبان':
        return _keyboard('زبان ساخت ویس را انتخاب کن:',[['فارسی','English'],['بازگشت به منو']])
    if msg=='فارسی': s['language']='fa'; _save(data); return 'TEXT:زبان فارسی انتخاب شد.'
    if msg=='English': s['language']='en'; _save(data); return 'TEXT:English voice selected.'
    if msg=='🎚 تغییر صدا':
        return _keyboard('یکی از ۸ افکت را انتخاب کن؛ سپس فایل صوتی یا ویس را ارسال کن:',[['صدای بم','صدای زیر'],['رباتی','آهسته'],['سریع','چیپمانک'],['اکو','رادیویی'],['بازگشت به منو']])
    if msg in EFFECTS:
        data['pending_action']='effect:'+EFFECTS[msg]; _save(data)
        return 'TEXT:حالا فایل صوتی یا پیام Voice را بفرست تا افکت روی آن اعمال شود.'
    if msg=='🌍 مترجم صوتی':
        return _keyboard('زبان مقصد ترجمه صوتی را انتخاب کن:',[['ترجمه به فارسی','ترجمه به انگلیسی'],['ترجمه به آلمانی','ترجمه به فرانسوی'],['ترجمه به ترکی','ترجمه به عربی'],['بازگشت به منو']])
    targets={'ترجمه به فارسی':'fa','ترجمه به انگلیسی':'en','ترجمه به آلمانی':'de','ترجمه به فرانسوی':'fr','ترجمه به ترکی':'tr','ترجمه به عربی':'ar'}
    if msg in targets:
        s['target_language']=targets[msg]; data['pending_action']='translate'; _save(data)
        return 'TEXT:فایل صوتی یا Voice را بفرست. گفتار تشخیص داده می‌شود، ترجمه می‌شود و MP3 ترجمه‌شده را دریافت می‌کنی.'
    if msg=='📄 تبدیل PDF به صدا':
        data['pending_action']='pdf'; _save(data)
        return 'TEXT:فایل PDF متنی را ارسال کن؛ متن آن به MP3 تبدیل می‌شود. PDF اسکن‌شده ممکن است قابل استخراج نباشد.'
    if msg=='📚 تاریخچه': return _history(data)
    action=_history_action(msg,data)
    if action is not None: return action
    if msg=='⚙️ تنظیمات':
        return 'TEXT:تنظیمات فعلی: زبان='+s['language']+'، صدا='+s['voice']+'، سبک='+s['style']+'، سرعت='+str(s['rate'])+'٪، زیر و بمی='+str(s['pitch'])+'Hz'
    if msg=='بازگشت به منو':
        return _keyboard('منوی اصلی VoiceMaker:',[['🎙 ساخت ویس','🗣 گفت‌وگوی چندگوینده'],['🎤 انتخاب صدا','🎭 سبک گفتار'],['⚡ سرعت و زیر و بمی','🌐 زبان'],['🎚 تغییر صدا','🌍 مترجم صوتی'],['📄 تبدیل PDF به صدا','📚 تاریخچه'],['⚙️ تنظیمات','❔ راهنما']])
    pending=data.get('pending_action','')
    if pending=='text' and msg:
        data['pending_action']=''; _save(data); return _create_voice(msg,data)
    if pending=='dialogue' and '|' in msg:
        data['pending_action']=''; _save(data); return _make_dialogue(msg,data)
    if msg.startswith('/voice '): return _create_voice(msg[7:].strip(),data)
    if msg.startswith('صدا:'): return _create_voice(msg.split(':',1)[1].strip(),data)
    return 'TEXT:از دکمه‌های منو استفاده کن یا /start را بفرست.'

def handle_file(file_path):
    data=_state(); action=data.get('pending_action','')
    if not os.path.isfile(file_path): return 'TEXT:فایل ورودی پیدا نشد.'
    if os.path.getsize(file_path)>20*1024*1024: return 'TEXT:حجم فایل ورودی بیشتر از ۲۰ مگابایت است.'
    data['pending_action']=''; _save(data)
    if action.startswith('effect:'): return 'VOICE_EFFECT:'+file_path+'|'+action.split(':',1)[1]
    if action=='translate': return 'AUDIO_TRANSLATE:'+file_path+'|'+data['settings'].get('target_language','en')+'|'+data['settings'].get('source_language','fa')
    if action=='pdf':
        try:
            from pypdf import PdfReader
            reader=PdfReader(file_path)
            text='\n'.join((page.extract_text() or '') for page in reader.pages[:30]).strip()
            if not text: return 'TEXT:متنی از PDF استخراج نشد؛ ممکن است فایل اسکن‌شده باشد.'
            return _create_voice(text[:MAX_TEXT],data,'PDF to voice')
        except Exception as exc: return 'TEXT:تبدیل PDF ناموفق بود: '+str(exc)[:180]
    return 'TEXT:ابتدا از منو مشخص کن فایل برای کدام عملیات است.'
