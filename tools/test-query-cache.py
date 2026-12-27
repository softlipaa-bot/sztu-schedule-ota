"""Exercise the packaged view's read/refresh/clear contract with a simulated local bridge."""
import argparse, mimetypes
from pathlib import Path
from urllib.parse import urlsplit
from zipfile import ZipFile
from playwright.sync_api import sync_playwright,expect
parser=argparse.ArgumentParser()
parser.add_argument('--apk',required=True)
args=parser.parse_args()
archive=ZipFile(args.apk)
origin='https://appassets.androidplatform.net'
errors=[]
def handle(route):
    path=urlsplit(route.request.url).path[1:]
    if route.request.url.startswith(origin+'/assets/www/') and path in archive.namelist():
        mime={'.js':'text/javascript','.css':'text/css'}.get(Path(path).suffix,mimetypes.guess_type(path)[0])
        return route.fulfill(body=archive.read(path),content_type=mime)
    if path=='favicon.ico':return route.fulfill(status=204)
    errors.append(path)
    return route.abort()
init="""
const term='2026-2027-1';
window.ScheduleBridge={getState:()=>JSON.stringify({courses:[],term}),getOtaState:()=>'{}',setSystemBars:()=>{}};
window.calls=[];
window.saved={};
window.AcademicBridge={
  load:(kind,id,t)=>{
    const s=window.saved[kind+t];
    if(s)setTimeout(()=>window.onAcademicResult(id,JSON.stringify({...s,cached:true})),4);
    else window.AcademicBridge.query(kind,id,t,false);
  },
  clearSaved:()=>{window.saved={};window.onAcademicCleared(true)},
  cancel:id=>window.cancelled=id,
  query:(kind,id,t,manual)=>{
    const n=window.calls.push([kind,t,manual]);
    const rows=[{title:"第"+n+"次查询",term:t||term,code:"TMP",score:"80",points:"3",credits:"2",date:"2027-02-01",start:"09:00",end:"11:00",type:"期末"}];
    const payload={activeTerm:t,[kind]:rows,terms:[term,'2025-2026-1'],updatedAt:Date.now()};
    setTimeout(()=>{
      if(!window.fail)window.saved[kind+t]=payload;
      window.onAcademicResult?.(id,JSON.stringify(window.fail?{error:"离线"}:payload))
    },window.delay||30);
  }
};
"""
with sync_playwright() as pw:
 b=pw.chromium.launch(channel="chrome",headless=True)
 p=b.new_page(viewport={"width":360,"height":760},has_touch=True,timezone_id="Asia/Shanghai")
 p.set_default_timeout(4500)
 p.on("pageerror",lambda e:errors.append(str(e)))
 p.route('**/*',handle)
 p.add_init_script(init)
 p.goto(origin+'/assets/www/index.html')
 def enter(kind,n):
    p.locator('.shortcut.'+kind).tap()
    expect(p.locator('.query-content')).to_contain_text('第'+str(n)+'次查询')
 def close():
    p.get_by_label('返回今日').tap()
    expect(p.locator('.query-view')).to_have_count(0)
 def calls(n):
    assert p.evaluate("window.calls.length")==n,p.evaluate("window.calls")
 for i,kind in enumerate(["grades","exams"]):
    n=1+3*i
    enter(kind,n)
    expect(p.locator('.query-stamp')).to_contain_text('更新于')
    close()
    enter(kind,n)
    expect(p.locator('.query-stamp')).to_contain_text('本地记录')
    p.wait_for_timeout(380)
    calls(n)
    select=p.get_by_label('查询学期')
    select.select_option('2025-2026-1')
    expect(p.locator('.query-content')).to_contain_text('第'+str(n+1)+'次查询')
    select.select_option('' if not i else '2026-2027-1')
    expect(p.locator('.query-content')).to_contain_text('第'+str(n)+'次查询')
    calls(n+1)
    p.get_by_label('重新查询').tap()
    expect(p.locator('.query-content')).to_contain_text('第'+str(n+2)+'次查询')
    calls(n+2)
    close()
    enter(kind,n+2)
    calls(n+2)
    close()
    print('PASS',kind,'first load, local reentry, term switch, manual refresh and reuse')
 p.evaluate('window.delay=500; window.fail=true')
 enter('exams',6)
 p.get_by_label('重新查询').tap()
 p.wait_for_timeout(220)
 expect(p.locator('.query-content')).to_contain_text('第6次查询')
 expect(p.locator('.update-warning')).to_contain_text('离线')
 expect(p.locator('.query-content')).to_contain_text('第6次查询')
 close()
 enter('exams',6)
 calls(7)
 close()
 p.get_by_label('设置',exact=True).tap()
 p.get_by_role('menuitem',name='登录与同步').tap()
 p.get_by_role('button',name='清除查询缓存').tap()
 p.get_by_role('button',name='取消',exact=True).tap()
 assert p.evaluate('Object.keys(window.saved).length')==4
 p.get_by_role('button',name='清除查询缓存').tap()
 p.get_by_role('button',name='确认清除所有学期').tap()
 expect(p.locator('.cache-actions')).to_contain_text('已清除')
 assert p.evaluate('Object.keys(window.saved).length')==0
 assert not errors,errors
 print('PASS failure preserves results, cancel and confirm clear, no external requests')
 b.close()
archive.close()
