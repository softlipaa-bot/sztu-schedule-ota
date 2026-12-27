"""离线验收 APK 内原始 Web 资源和教务读取脚本。所有网址都在 Chromium 内截获，本脚本不接触学校。"""
import argparse, json, mimetypes
from pathlib import Path
from urllib.parse import urlsplit
from zipfile import ZipFile
from playwright.sync_api import sync_playwright, expect

parser=argparse.ArgumentParser()
parser.add_argument("--apk",type=Path,required=True)
args=parser.parse_args()
app="https://appassets.androidplatform.net"
portal="https://jwxt.sztu.edu.cn"
home=portal+"/jsxsd/framework/xsMain.htmlx"
auth="https://auth.sztu.edu.cn/idp/authcenter/ActionAuthChain?entityId=jiaowu"
unexpected=[]
errors=[]
archive=ZipFile(args.apk)
reader=archive.read("assets/read-academic.js").decode('utf-8-sig')
script="config=>("+reader+")(config)"
def table(head,rows):
    def row(fields,tag):
        return "<tr>"+"".join(f"<{tag}>{n}</{tag}>" for n in fields)+"</tr>"
    return "<table><thead>"+row(head.split(),"th")+"</thead><tbody>"+"".join(row(fields,"td") for fields in rows)+"</tbody></table>"

grades="所修门数:2 所修总学分:3 平均学分绩点:4.00 平均学分绩:88 已获得学分:3 专业绩点排名/专业总人数:12/77"+table(
    "序号 开课学期 课程编号 课程名称 成绩 总评成绩 成绩标识 学分 总学时 绩点 补重学期 考核方式 考试性质 课程属性 课程性质 通选课类别",[
    [1,"2026-2027-1","T01","模拟课程甲",88,"A","","3",54,4,"","考试","正常考试","必修","学科课程",""],
    [2,"2026-2027-1","T02","模拟课程乙","通过","","",0,6,"","","考查","正常考试","必修","通识课程",""]])
exam_headers="序号 校区 考试校区 考试场次 课程编号 课程名称 授课教师 考试时间 考场 座位号 准考证号 备注 操作"
exams=table(exam_headers,[
    [1,"模拟校园","模拟校园","期末001","T01","模拟课程甲","测试教师","2027-01-11<br>09:00~11:00","A-100","9","","","备注"],
    [2,"模拟校园","模拟校园","期末002","T02","模拟课程乙","测试教师","2027-01-11<br>14:30～16:30","B-201","","","","备注"]])
def school_page(kind):
    grade=kind=="grades"
    label="开课学期 课程性质 课程名称" if grade else "学年学期 学期类别"
    options=("<option>全部学期</option>" if grade else "")+"<option selected>2025-2026-1</option><option>2026-2027-1</option>"
    html=grades if grade else exams
    placeholder = "暂无数据"+table("序号 开课学期 课程编号 课程名称 成绩 学分",[]) if grade else ""
    trigger='<div id=go><i>&#xe615;</i>查 询</div>' if grade else '<button id=go type=button>查 询</button>'
    report='<iframe id=report src="/jsxsd/mock/table"></iframe>' if grade else '<article id=report></article>'
    output="document.querySelector('#report').contentDocument.body" if grade else "document.querySelector('#report')"
    return f"""<form>{label}<select id=term>{options}</select>{trigger}</form>{report}
    <script>document.querySelector('#go').addEventListener('click',()=>{{{output}.innerHTML={json.dumps(html,ensure_ascii=False)};}});</script>"""
def menu(kind):
    a,b,c=("学籍成绩","我的成绩","课程成绩查询") if kind=="grades" else ("考试报名","我的考试","考试安排查询")
    return f"""<nav><div onclick="document.getElementById('sub').hidden=false"><i></i>{a}</div>
      <div hidden id="sub" onclick="document.getElementById('last').hidden=false">{b}<i></i>
      <ul hidden id=last><li><a href="/jsxsd/mock/{kind}" target="content"><span>{c}</span></a></li></ul></div></nav>
      <iframe name="content" src="/jsxsd/mock/welcome"></iframe>"""

pages={auth:'<input type=password><button onclick="location.href=\''+home+'#\'">完成模拟登录</button>',
       portal+"/jsxsd/mock/welcome":"欢迎",
       portal+"/jsxsd/mock/table":"暂无数据"+table("序号 开课学期 课程编号 课程名称 成绩 学分",[]),portal+"/jsxsd/mock/grades":school_page("grades"),portal+"/jsxsd/mock/exams":school_page("exams")}
def handle(route):
    url=route.request.url.split("#")[0]
    if url.startswith(app+"/assets/www/"):
        name=urlsplit(url).path[1:]
        if name in archive.namelist():
            mime={'.js':'text/javascript','.css':'text/css'}.get(Path(name).suffix,mimetypes.guess_type(name)[0])
            return route.fulfill(body=archive.read(name),content_type=mime)
    if url in pages:
        return route.fulfill(body=pages[url],content_type="text/html; charset=utf-8")
    if url.endswith("favicon.ico"): return route.fulfill(status=204)
    unexpected.append(url)
    return route.abort()

with sync_playwright() as pw:
    browser=pw.chromium.launch(channel="chrome",headless=True)
    ctx=browser.new_context(viewport={"width":390,"height":844},timezone_id="Asia/Shanghai",locale="zh-CN",service_workers="block")
    ctx.route("**/*",handle)
    ctx.set_default_timeout(3500)
    ui,web=ctx.new_page(),ctx.new_page()
    for page in (ui,web):
        page.on("pageerror",lambda err:errors.append(str(err)))
    ui.add_init_script("""window.AcademicBridge={query:(...args)=>window.requestArgs=args,cancel:id=>window.cancelID=id};
        window.ScheduleBridge={getState:()=>JSON.stringify({courses:[],term:"2026-2027-1",emptyTerm:false}),getOtaState:()=>"{}",setSystemBars:()=>{}};""")
    ui.bring_to_front()
    ui.goto(app+"/assets/www/index.html")
    expect(ui.locator(".agenda-empty")).to_contain_text("还没有课表")
    for body,step in [('<pre>{"flag1":2,"msgContent":"请先登录系统"}</pre>',"login"),
        ('<pre>{"flag1":"2","msgContent":"璇峰厛鐧诲綍绯荤粺"}</pre>',"login"),
        ('<pre>{"flag1":2,"msgContent":"请求失败"}</pre>',"wait"),
        ('<form><input type=password></form>',"login"),("会话已过期，请重新登录","login"),
        ('<iframe src="/jsxsd/mock/expired"></iframe>',"login"),("","wait")]:
        pages[home]=body
        pages[portal+"/jsxsd/mock/expired"]="请先登录系统"
        web.goto(home)
        assert web.evaluate(script,{"kind":"exams","level":-1})["step"]==step,step
    print("PASS expired session, JSON, incorrect encoding, password, nested login, blank and unrelated error")
    for kind,name in [('grades','成绩查询'),('exams','考试安排')]:
        ui.locator('.shortcut.'+kind).click()
        ui.wait_for_function("k=>window.requestArgs?.[0]===k",arg=kind)
        which,id,term,manual=ui.evaluate("window.requestArgs")
        assert not manual and term==("" if kind=="grades" else "2026-2027-1")
        pages[home]=menu(kind)
        web.bring_to_front()
        web.goto(auth)
        assert web.evaluate(script,{"kind":kind})["step"]=="wait"
        web.get_by_role("button",name="完成模拟登录").click()
        web.wait_for_url(home+"*")
        cfg={"kind":kind,"term":term,"level":-1,"queried":False}
        assert web.evaluate(script,{**cfg,"passive":True})["step"]=="wait"
        steps=[]
        for _ in range(20):
            data=web.evaluate(script,cfg)
            step=data["step"]
            steps.append(step)
            if step=="menu": cfg["level"]=data["level"]
            if step=="selected":cfg["selected"]=True
            if step=="queried":cfg["queried"]=True
            if step=="done":break
            web.wait_for_timeout(70)
        assert step=="done" and steps.count("menu")==3 and steps.count("queried")==1 and "selected" in steps, (data,steps)
        payload=data["payload"]
        assert web.evaluate(script,cfg)==data and not payload["incomplete"] and len(payload[kind])==2
        assert web.evaluate(script,{**cfg,"manual":True})["step"]=="done"
        ui.bring_to_front()
        ui.evaluate("v=>window.onAcademicResult(v[0],JSON.stringify(v[1]))",[id,payload])
        if kind=="grades":
            assert "2025-2026-1" in payload["terms"]
            assert payload["summary"]["gpa"]=="4.00" and payload["summary"]["average"]=="88" and payload["summary"]["rank"]=="12"
            expect(ui.locator('.grade-row')).to_have_count(2)
            expect(ui.locator('.grade-summary')).to_contain_text("4.00")
            ui.get_by_role("button",name="隐藏成绩").click()
            expect(ui.locator('.grade-row').first).not_to_contain_text("88")
        else:
            e=payload[kind][1]
            assert (e['date'],e['start'],e['end'],e['room'],e["term"])==("2027-01-11","14:30","16:30","B-201","2026-2027-1")
            expect(ui.locator('.query-content')).to_contain_text('模拟课程甲')
            expect(ui.locator('.query-content')).to_contain_text('模拟课程乙')
        ui.get_by_role("button",name="返回今日").click()
        expect(ui.locator(".query-view")).to_have_count(0)
        print("PASS",kind," -> ".join(steps),"-> APK frontend")
    pages[home]='学年学期 学期类别 暂无数据'+table(exam_headers,[])
    web.goto(home)
    assert web.evaluate(script,{"kind":"exams","term":"","queried":True,"acceptEmpty":False})["step"]=="wait"
    assert web.evaluate(script,{"kind":"exams","term":"","queried":True,"acceptEmpty":True})["payload"]["exams"]==[]
    ui.locator('.shortcut.grades').click()
    ui.wait_for_function("()=>window.requestArgs[0]==='grades'")
    ui.evaluate("""()=>window.onAcademicResult(window.requestArgs[1],JSON.stringify({cancelled:true}))""")
    expect(ui.locator('.query-view')).to_have_count(0)
    assert not errors and not unexpected,(errors,unexpected)
    print("PASS no exams, interrupted login, no network traffic or JavaScript errors")
    browser.close()
archive.close()
