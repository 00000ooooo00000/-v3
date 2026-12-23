import os, sys, time, tempfile, threading, subprocess, tkinter as tk
from tkinter import ttk
import yt_dlp

BASE = getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__)))
os.environ["PATH"] = BASE + os.pathsep + os.environ["PATH"]
OUT = os.path.join(os.path.expanduser("~"), "Downloads")
DATA = os.path.join(os.environ.get("APPDATA", os.path.expanduser("~")), "DirectPlayer")
COOKIE = os.path.join(DATA, "x.txt")
NOWIN = getattr(subprocess, "CREATE_NO_WINDOW", 0)

def login_window():
    import webview
    w = webview.create_window("X 로그인", "https://x.com/i/flow/login", width=600, height=800)
    def watch():
        while True:
            time.sleep(2)
            jar = {k: m.value for c in (w.get_cookies() or []) for k, m in c.items()}
            if "auth_token" in jar and "ct0" in jar:
                os.makedirs(DATA, exist_ok=True)
                with open(COOKIE, "w", encoding="utf-8") as f:
                    f.write("# Netscape HTTP Cookie File\n")
                    for k, v in jar.items():
                        f.write(f".x.com\tTRUE\t/\tTRUE\t2147483647\t{k}\t{v}\n")
                w.destroy(); return
    webview.start(watch)

if "--login" in sys.argv:
    login_window(); sys.exit()

root = tk.Tk(); root.title("직통 영상 플레이어"); root.geometry("580x500")
url, status, up = tk.StringVar(), tk.StringVar(value="링크를 넣고 확인을 누르세요"), tk.BooleanVar()

def say(t): root.after(0, status.set, t)

def extract(link, opts, download=False):
    tw = any(h in link for h in ("twitter.com/", "x.com/"))
    if tw:
        opts = {**opts, "format": "b[protocol=https]/bv*+ba/b", "playlist_items": "1"}
        if os.path.exists(COOKIE): opts["cookiefile"] = COOKIE
    def go(o):
        with yt_dlp.YoutubeDL(o) as y:
            info = y.extract_info(link, download=download)
        return next(iter(info["entries"])) if info.get("entries") is not None else info
    try: return go(opts)
    except Exception as first:
        if not tw: raise
        try: return go({**opts, "extractor_args": {"twitter": {"api": ["syndication"]}}})
        except Exception: raise first

PLAY = {"format": "bv*+ba/b", "format_sort": ["res:1080", "vcodec:h264"], "noplaylist": True}

def headers(f): return "".join(f"{k}: {v}\r\n" for k, v in f.get("http_headers", {}).items())

def check(link):
    info = extract(link, PLAY)
    video = (info.get("requested_formats") or [info])[0]
    src = info.get("thumbnail")
    png = os.path.join(tempfile.gettempdir(), "vp_thumb.png")
    cmd = ["ffmpeg", "-y", "-loglevel", "error"] + ([] if src else ["-headers", headers(video)])
    ok = subprocess.run(cmd + ["-i", src or video["url"], "-frames:v", "1", "-vf", "scale=480:270:force_original_aspect_ratio=decrease", png], creationflags=NOWIN).returncode == 0
    def show():
        if url.get().strip() != link: return
        if ok:
            img = tk.PhotoImage(file=png); thumb.config(image=img, text=""); thumb.image = img
        else: thumb.config(image="", text="미리보기 없음")
        for b in (bplay, bdown): b.state(["!disabled"])
    root.after(0, show)
    say("연결 확인: " + (info.get("title") or "")[:80])

def play(link):
    info = extract(link, PLAY)
    cmd = ["ffmpeg", "-loglevel", "error"]
    for f in info.get("requested_formats") or [info]:
        cmd += ["-headers", headers(f), "-i", f["url"]]
    src = subprocess.Popen(cmd + ["-c", "copy", "-f", "matroska", "pipe:1"], stdout=subprocess.PIPE, creationflags=NOWIN)
    say("재생 중 (Space: 일시정지, F: 전체화면)")
    subprocess.run(["ffplay", "-autoexit", "-loglevel", "error", "-x", "1280", "-"], stdin=src.stdout, creationflags=NOWIN)
    src.kill(); say("재생 종료")

def download(link):
    def hook(d):
        if d["status"] == "downloading": say("받는 중 " + d.get("_percent_str", ""))
    opts = {"format": "bv*+ba/b", "merge_output_format": "mkv", "noplaylist": True,
            "outtmpl": os.path.join(OUT, "%(title).50B [%(id)s].%(ext)s"), "progress_hooks": [hook]}
    info = extract(link, opts, download=True)
    path = info["requested_downloads"][0]["filepath"]
    if up.get() and (info.get("height") or 0) < 2160:
        say("4K로 업스케일 중... 오래 걸립니다")
        subprocess.run(["ffmpeg", "-y", "-i", path, "-vf", "scale=-2:2160:flags=lanczos,unsharp=5:5:0.6",
                        "-c:v", "libx264", "-crf", "18", "-c:a", "copy", os.path.splitext(path)[0] + "_4K.mkv"],
                       check=True, creationflags=NOWIN)
    say("저장 완료: " + OUT)

def run(fn):
    link = url.get().strip()
    if not link.startswith("http"): return say("http로 시작하는 링크를 넣어주세요")
    def work():
        try: say("처리 중..."); fn(link)
        except Exception as e: say("실패: " + str(e)[:300])
    threading.Thread(target=work, daemon=True).start()

def login(_):
    say("로그인 창에서 X에 로그인하세요")
    cmd = [sys.executable] + ([] if getattr(sys, "frozen", False) else [__file__]) + ["--login"]
    subprocess.run(cmd, env={**os.environ, "PYINSTALLER_RESET_ENVIRONMENT": "1"})
    say("로그인 완료" if os.path.exists(COOKIE) else "로그인이 저장되지 않았습니다")

def logout():
    if os.path.exists(COOKIE): os.remove(COOKIE)
    say("로그아웃했습니다")

def reset(*_):
    thumb.config(image="", text="")
    for b in (bplay, bdown): b.state(["disabled"])

top = ttk.Frame(root); top.pack(fill="x", padx=12, pady=12)
ttk.Entry(top, textvariable=url).pack(side="left", fill="x", expand=True)
ttk.Button(top, text="확인", command=lambda: run(check)).pack(side="left", padx=(8, 0))
thumb = ttk.Label(root, anchor="center"); thumb.pack(fill="both", expand=True)
bar = ttk.Frame(root); bar.pack(pady=6)
bplay = ttk.Button(bar, text="▶ 바로 재생", command=lambda: run(play)); bplay.pack(side="left", padx=6)
bdown = ttk.Button(bar, text="⬇ 최고화질 다운로드", command=lambda: run(download)); bdown.pack(side="left", padx=6)
ttk.Checkbutton(root, text="다운로드 후 4K 업스케일", variable=up).pack()
acc = ttk.Frame(root); acc.pack(pady=6)
ttk.Button(acc, text="X 로그인", command=lambda: threading.Thread(target=login, args=(0,), daemon=True).start()).pack(side="left", padx=6)
ttk.Button(acc, text="X 로그아웃", command=logout).pack(side="left")
ttk.Label(root, textvariable=status, wraplength=550).pack(pady=6)
url.trace_add("write", reset); reset()
root.mainloop()
