"""回归查询详情动效。以 APK 真实资源运行，离线注入合成数据，采集触摸前后的逐帧状态。"""
import argparse, mimetypes
from datetime import datetime,timezone
from pathlib import Path
from urllib.parse import urlsplit
from zipfile import ZipFile
from playwright.sync_api import sync_playwright, expect

parser=argparse.ArgumentParser()
parser.add_argument('--apk',required=True)
parser.add_argument('--trace',action='store_true')
parser.add_argument('--frame',type=Path)
args=parser.parse_args()
archive=ZipFile(args.apk)
origin="https://appassets.androidplatform.net"
unexpected=[]
errors=[]

def handle(route):
    name=urlsplit(route.request.url).path[1:]
    if route.request.url.startswith(origin+"/assets/www/") and name in archive.namelist():
        mime={'.js':'text/javascript','.css':'text/css'}.get(Path(name).suffix,mimetypes.guess_type(name)[0])
        return route.fulfill(body=archive.read(name),content_type=mime)
    if name=='favicon.ico':return route.fulfill(status=204)
    unexpected.append(name)
    return route.abort()

init=r"""
const term='2026-2027-1';
window.ScheduleBridge={getState:()=>JSON.stringify({courses:[],term}),getOtaState:()=>'{}',setSystemBars:()=>{}};
window.calls=0;
window.AcademicBridge={query:(kind,id)=>{
    window.calls++;
    const rows=Array.from({length:10},(_,i)=>({
      title: i===1?'测试课程名称较长以测试两行显示和底部滚动的情况':'测试科目'+(i+1),
      term,code:'MC'+i,room:'A-1-201',teacher:'测试教师',session:'期末00'+i,type:'期末',
      date:'2027-01-'+(10+i),start:'09:00',end:'11:00',campus:'测试校区',examCampus:'测试校区',
      score:'80',grade:'B+',credits:'2',points:'3.5',nature:'学科课程',property:'必修'
    }));
    setTimeout(()=>window.onAcademicResult(id,JSON.stringify({[kind]:rows,terms:[term],activeTerm:kind==='grades'?'':term})),20);
},cancel:()=>{}};
window.beginTrace=el=>{
  const q=s=>document.querySelector(s);
  const list=q('.query-content'),holder=q('.record-list'),button=el;
  const log=[];
  window.motionTrace=log;
  const t0=performance.now();
  const sample=()=>{
    const root=q('.sheet-root'),mask=q('.sheet-mask'),sheet=q('.sheet-panel');
    const alpha=n=>n?+getComputedStyle(n).opacity:0;
    const y=n=>n?Math.round(n.getBoundingClientRect().top):null;
    log.push([Math.round(performance.now()-t0),list.scrollTop,y(holder),alpha(holder),alpha(button),
      alpha(root),alpha(mask),alpha(sheet),y(sheet),sheet?.scrollTop,document.scrollingElement.scrollTop]);
    if(log===window.motionTrace && performance.now()-t0<950)requestAnimationFrame(sample);
  };
  sample();
};
"""
def start(browser,width=394,height=786,dark=False,reduce=False):
    p=browser.new_page(viewport={'width':width,'height':height},has_touch=True,is_mobile=width<1000,
                       timezone_id="Asia/Shanghai",locale="zh-CN",service_workers="block",
                       color_scheme="dark" if dark else "light",reduced_motion="reduce" if reduce else "no-preference")
    p.on("pageerror",lambda e:errors.append(str(e)))
    p.route('**/*',handle)
    p.set_default_timeout(3500)
    p.clock.set_fixed_time(datetime(2026,12,28,6,0,tzinfo=timezone.utc))
    p.add_init_script(init)
    p.goto(origin+"/assets/www/index.html")
    return p
def open_page(p,kind):
    p.locator('.shortcut.'+kind).tap()
    p.locator('.record-list').wait_for()
    p.wait_for_timeout(500)
def trace(p,target,action=None):
    target.evaluate('el=>window.beginTrace(el)')
    if action: action()
    else: target.tap()
    p.wait_for_timeout(430)
    frames=p.evaluate('window.motionTrace')
    if args.trace:
        print("ms scroll listY listAlpha buttonAlpha rootAlpha maskAlpha panelAlpha panelY panelScroll pageScroll")
        for i,r in enumerate(frames):
            if i==0 or r[1:]!=frames[i-1][1:]:
                print(*[round(n,3) if isinstance(n,float) else n for n in r])
    return frames
def midframe(p,target):
    p.evaluate("""()=>document.addEventListener("click",()=>{
      setTimeout(()=>{
        for(const a of document.getAnimations()){
          if(a.effect?.target?.closest('.sheet-root')){
             a.pause();a.currentTime=87;
          }
        }
      },50);
    },{once:true,capture:true})""")
    target.tap()
    p.wait_for_timeout(160)
    p.screenshot(path=args.frame)

def check(frames,opening,reduce):
    assert len(frames)>=3
    assert len({(r[1],r[2],r[10]) for r in frames})==1, "scroll position jumped"
    assert all(r[3]==1 for r in frames), "list restarted its animation"
    present=[r for r in frames if r[8]!=None]
    assert present and all(r[5]==1 and r[7]==1 for r in present), "transparent content"
    assert all(r[9]==0 for r in present), "sheet scrolled on its own"
    if opening:
        assert all(r[4]==1 for r in frames), "tapped row blinked"
    assert (frames[-1][8] is not None)==opening
    motion=[r[8] for r in present]
    alpha=[r[6] for r in present]
    if not opening:
        motion.reverse()
        alpha.reverse()
    if reduce:
        assert len(set(motion))==1,motion
        assert set(alpha)=={1}
    else:
        assert len(set(motion))>=3, motion
        assert all(a>=b-1 for a,b in zip(motion,motion[1:])),motion
        assert all(a<=b+0.01 for a,b in zip(alpha,alpha[1:])),alpha

with sync_playwright() as pw:
    b=pw.chromium.launch(channel='chrome',headless=True)
    for width,height,dark,reduce,kind,target in [
        (394,786,False,False,'exams','first'), (394,786,True,False,'exams','next'),
        (320,630,True,False,'exams','last'), (420,860,False,False,'grades','first'),
        (390,765,False,True,'exams','first'), (1120,820,False,False,'exams','first')
    ]:
        p=start(b,width,height,dark,reduce)
        open_page(p,kind)
        rows=p.locator('.record-list .record')
        row=rows.first
        if target=='next':row=p.locator('.exam-next')
        if target=='last':
            p.locator('.query-content').evaluate('n=>n.scrollTop=n.scrollHeight')
            row=rows.last
        row.scroll_into_view_if_needed()
        p.wait_for_timeout(100)
        scroll=p.locator('.query-content').evaluate('n=>n.scrollTop')
        opening=trace(p,row)
        check(opening,True,reduce)
        expect(p.locator('.sheet-panel')).to_be_focused()
        closer=p.locator('.sheet-close')
        action=None
        if target=='last':action=lambda:p.evaluate("window.__handleAndroidBack()")
        elif target=='next':action=lambda:p.touchscreen.tap(15,23)
        closing=trace(p,closer,action)
        check(closing,False,reduce)
        assert p.locator('.query-content').evaluate('n=>n.scrollTop')==scroll
        assert p.evaluate("window.calls")==1
        print('PASS',width,kind,target,'dark',dark,'reduce',reduce,'frames',len(opening),len(closing),flush=True)
        if args.frame and width==394 and target=='first':
            midframe(p,row)
        p.close()
    p=start(b)
    open_page(p,"exams")
    for i in range(4):
        p.locator(".exam-row").nth(i).tap()
        p.wait_for_timeout(85)
        p.evaluate("window.__handleAndroidBack()")
        expect(p.locator(".sheet-root")).to_have_count(0)
        expect(p.locator(".query-frame")).not_to_have_attribute('inert','')
    p.locator(".exam-next").tap()
    expect(p.locator(".sheet-title")).to_have_text("测试科目1")
    expect(p.locator(".sheet-panel")).to_be_focused()
    assert p.evaluate("window.calls")==1
    print("PASS interrupted opening x4 and reopen, one query only")
    b.close()
archive.close()
assert not unexpected and not errors,(unexpected,errors)
