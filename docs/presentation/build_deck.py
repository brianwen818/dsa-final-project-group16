"""
期末簡報產生器（2026-12-14）：產生 docs/presentation/OOO搜尋引擎_期末簡報.pptx，可直接上傳 Google Slides。

執行（repo 根目錄）：py docs/presentation/build_deck.py
需要：python-pptx（pip install python-pptx）。

素材：
- 影片、logo、組合圖片讀 src/main/resources/（版權不屬於本組，不進 git；沒有檔案時該處改放文字說明）。
- 影片封面與含官方圖片的網站截圖在 docs/presentation/build/（不進 git）。
- 產出的 .pptx 內含影片，也不進 git（.gitignore）。

聽眾：資管系大一、大二與外系同學、教授、助教，預設不認識假面騎士；用語口語、每頁少字，技術細節放講稿的「補充」。
報告 6 分鐘＋Demo 6 分鐘。講稿開頭標建議講者與秒數（只是建議，組員可以調整）。

結構：01 主題與動機 → 02 一次搜尋的流程（範例「貓咪」；Q3、Q1、Q2 在 ①②③）→ 03 Evaluation → 04 部署
→ 05 挑戰 → 06 分工與時程 → 07 Demo；另有附錄 A（資料結構）、B（刁鑽輸入）、C（類別圖）。

簡報上的數字都取自程式碼常數或實際執行結果（2026-12-14）：
- 範例查詢「貓咪」：cli/SearchMain 實際執行的進度訊息與排名；shots/cat-best.png 是本機網站的截圖（隱藏圖片）。
- 「安卡」的 Google 與我們的前 5 名、相關度：data/google_results.json、evaluation/ndcg-sources.csv、ndcg-rating-sheet.csv。
- NDCG：evaluation/ndcg-results.md。LLM：evaluation/scoring-sheet.csv（第 8 題依評分表備註，不是逐字回答）。
- 分工第三欄：git log（GitHub 帳號與組員的對應待組員確認）。
"""
import re
from pathlib import Path

from lxml import etree
from pptx import Presentation
from pptx.chart.data import CategoryChartData
from pptx.dml.color import RGBColor
from pptx.enum.chart import XL_CHART_TYPE, XL_LABEL_POSITION, XL_LEGEND_POSITION
from pptx.enum.shapes import MSO_CONNECTOR, MSO_SHAPE
from pptx.enum.text import MSO_ANCHOR, PP_ALIGN
from pptx.oxml.ns import qn
from pptx.util import Emu, Inches, Pt

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
RES = REPO / "src" / "main" / "resources"
BUILD = HERE / "build"
OUT = HERE / "OOO搜尋引擎_期末簡報.pptx"

# ---- 配色：深色夜景＋OOO 三枚硬幣（鷹紅、虎黃、蝗蟲綠） ----
BG = "0B0720"
CARD = "17113A"
CARD2 = "221A52"
LINE = "3A3170"
TEXT = "F4F1FF"
DIM = "C3BCE3"
MUTE = "9089B8"
RED = "FF3B4E"
YEL = "FFD23F"
GRN = "34E27A"
CYAN = "3FE0FF"
PURPLE = "B07CFF"
INK = "120B2E"  # 亮色底上的深色字

FONT = "Noto Sans TC"
MONO = "Consolas"

SECTIONS = {
    "01": ("主題與動機", RED),
    "02": ("一次搜尋的流程", YEL),
    "03": ("Evaluation", CYAN),
    "04": ("部署", GRN),
    "05": ("挑戰", PURPLE),
    "06": ("分工與時程", RED),
    "07": ("Demo", YEL),
    "附錄": ("附錄", MUTE),
}
STEPS = ["理解輸入", "找候選網址", "建網站樹", "計分排名", "擴充關鍵字", "段落與結果"]
CIRCLED = "①②③④⑤⑥⑦⑧⑨"

prs = Presentation()
prs.slide_width = Inches(13.333)
prs.slide_height = Inches(7.5)
TITLE_ONLY = prs.slide_layouts[5]
W = 13.333
H = 7.5
page_no = 0
MAIN_PAGES = 17


# ======================================================================
# 基本元件
# ======================================================================

def rgb(hex_):
    return RGBColor.from_string(hex_)


def font_run(run, size=16, color=TEXT, bold=False, font=FONT, italic=False):
    f = run.font
    f.size = Pt(size)
    f.bold = bold
    f.italic = italic
    f.color.rgb = rgb(color)
    f.name = font
    rpr = run._r.get_or_add_rPr()
    for tag in ("a:ea", "a:cs"):
        el = rpr.find(qn(tag))
        if el is None:
            el = etree.SubElement(rpr, qn(tag))
        el.set("typeface", font)


def strip_style(shape):
    """拿掉預設樣式（主題的陰影與外框），顏色全部自己指定。"""
    style = shape._element.find(qn("p:style"))
    if style is not None:
        shape._element.remove(style)


def set_alpha(shape, alpha):
    """填色透明度：alpha 0–100（100 = 不透明）。"""
    srgb = shape.fill._xPr.find(qn("a:solidFill")).find(qn("a:srgbClr"))
    el = etree.SubElement(srgb, qn("a:alpha"))
    el.set("val", str(int(alpha * 1000)))


def box(slide, x, y, w, h, fill=CARD, line=LINE, radius=0.08, shape=MSO_SHAPE.ROUNDED_RECTANGLE, line_w=1.0,
        name=None):
    s = slide.shapes.add_shape(shape, Inches(x), Inches(y), Inches(w), Inches(h))
    strip_style(s)
    if fill:
        s.fill.solid()
        s.fill.fore_color.rgb = rgb(fill)
    else:
        s.fill.background()
    if line:
        s.line.color.rgb = rgb(line)
        s.line.width = Pt(line_w)
    else:
        s.line.fill.background()
    if shape == MSO_SHAPE.ROUNDED_RECTANGLE:
        s.adjustments[0] = min(0.5, radius / max(0.01, min(w, h)))
    if name:
        s.name = name
    s.text_frame.text = ""
    return s


def write(tf, paras, size=16, color=TEXT, bold=False, align=PP_ALIGN.LEFT, font=FONT, space_after=4,
          line_spacing=None, bullet=None, bullet_color=None):
    """paras：字串、或 [(文字, {選項}), ...] 的清單（一個元素一段）。選項：size、color、bold、font、italic。"""
    if isinstance(paras, str):
        paras = [paras]
    first = True
    for para in paras:
        p = tf.paragraphs[0] if first else tf.add_paragraph()
        first = False
        p.alignment = align
        if space_after is not None:
            p.space_after = Pt(space_after)
        if line_spacing:
            p.line_spacing = line_spacing
        runs = para if isinstance(para, list) else [(para, {})]
        for text, opt in runs:
            r = p.add_run()
            r.text = text
            font_run(r, opt.get("size", size), opt.get("color", color), opt.get("bold", bold),
                     opt.get("font", font), opt.get("italic", False))
        if bullet:
            add_bullet(p, bullet, bullet_color or color, size)
    return tf


def add_bullet(p, char, color, size):
    ppr = p._p.get_or_add_pPr()
    indent = int(Pt(size) * 1.1)
    ppr.set("marL", str(indent))
    ppr.set("indent", str(-indent))
    clr = etree.SubElement(ppr, qn("a:buClr"))
    etree.SubElement(clr, qn("a:srgbClr")).set("val", color)
    etree.SubElement(ppr, qn("a:buFont")).set("typeface", FONT)
    etree.SubElement(ppr, qn("a:buChar")).set("char", char)


def text(slide, x, y, w, h, paras, size=16, color=TEXT, bold=False, align=PP_ALIGN.LEFT, anchor=MSO_ANCHOR.TOP,
         font=FONT, margin=0.0, space_after=4, line_spacing=None, bullet=None, bullet_color=None, name=None):
    tb = slide.shapes.add_textbox(Inches(x), Inches(y), Inches(w), Inches(h))
    tf = tb.text_frame
    tf.word_wrap = True
    tf.auto_size = None
    tf.vertical_anchor = anchor
    m = Inches(margin)
    tf.margin_left = tf.margin_right = tf.margin_top = tf.margin_bottom = m
    write(tf, paras, size, color, bold, align, font, space_after, line_spacing, bullet, bullet_color)
    if name:
        tb.name = name
    return tb


def shape_text(shape, paras, size=16, color=TEXT, bold=False, align=PP_ALIGN.CENTER, anchor=MSO_ANCHOR.MIDDLE,
               margin=0.08, space_after=0, font=FONT):
    tf = shape.text_frame
    tf.word_wrap = True
    tf.auto_size = None
    tf.vertical_anchor = anchor
    m = Inches(margin)
    tf.margin_left = tf.margin_right = tf.margin_top = tf.margin_bottom = m
    write(tf, paras, size, color, bold, align, font, space_after)
    return shape


def coin(slide, cx, cy, d, color, label="", size=14, text_color=INK):
    """OOO 的核心硬幣：圓形＋外圈；本簡報反覆使用的視覺元素。"""
    s = box(slide, cx - d / 2, cy - d / 2, d, d, fill=color, line=TEXT, shape=MSO_SHAPE.OVAL, line_w=1.5)
    if label:
        shape_text(s, [[(label, {"bold": True})]], size=size, color=text_color, margin=0)
    return s


def arrow(slide, x1, y1, x2, y2, color=MUTE, width=1.75, dash=False):
    c = slide.shapes.add_connector(MSO_CONNECTOR.STRAIGHT, Inches(x1), Inches(y1), Inches(x2), Inches(y2))
    c.line.color.rgb = rgb(color)
    c.line.width = Pt(width)
    ln = c.line._get_or_add_ln()
    if dash:
        etree.SubElement(ln, qn("a:prstDash")).set("val", "dash")
    tail = etree.SubElement(ln, qn("a:tailEnd"))
    tail.set("type", "triangle")
    tail.set("w", "med")
    tail.set("len", "med")
    return c


def chip(slide, x, y, w, h, label, color=YEL, fill=None, size=14, text_color=None, bold=True):
    s = box(slide, x, y, w, h, fill=fill or CARD, line=color, radius=h / 2, line_w=1.5)
    shape_text(s, [[(label, {"bold": bold})]], size=size, color=text_color or color, margin=0.04)
    return s


def picture(slide, path, x, y, w=None, h=None, crop=None, name=None):
    pic = slide.shapes.add_picture(str(path), Inches(x), Inches(y), Inches(w) if w else None,
                                   Inches(h) if h else None)
    if crop:
        pic.crop_left, pic.crop_top, pic.crop_right, pic.crop_bottom = crop
    if name:
        pic.name = name
    return pic


def picture_fit(slide, path, x, y, w, h, name=None):
    """等比例縮放放進 (w, h) 的框內並置中。"""
    from PIL import Image
    iw, ih = Image.open(path).size
    scale = min(w / iw, h / ih)
    pw, ph = iw * scale, ih * scale
    return picture(slide, path, x + (w - pw) / 2, y + (h - ph) / 2, pw, ph, name=name)


def missing(slide, x, y, w, h, label):
    s = box(slide, x, y, w, h, fill=CARD2, line=LINE)
    shape_text(s, label, size=14, color=MUTE)
    return s


def notes(slide, body):
    slide.notes_slide.notes_text_frame.text = body.strip()


def background(slide, color=BG):
    slide.background.fill.solid()
    slide.background.fill.fore_color.rgb = rgb(color)


def footer(slide, appendix=False):
    global page_no
    if not appendix:
        page_no += 1
    label = "附錄" if appendix else f"{page_no:02d} / {MAIN_PAGES}"
    text(slide, 0.6, 7.05, 6, 0.3, "假面騎士OOO 搜尋引擎｜第 16 組", size=10, color=MUTE)
    text(slide, W - 3.1, 7.05, 2.5, 0.3, label, size=10, color=MUTE, align=PP_ALIGN.RIGHT)


def new_slide(section, title, appendix=False):
    """內容頁：左上角硬幣＝段落編號，右邊是段落名稱與標題（標題用版面的標題預留位置）。"""
    slide = prs.slides.add_slide(TITLE_ONLY)
    background(slide)
    name, color = SECTIONS[section]
    coin(slide, 0.95, 0.83, 0.7, color, "附" if section == "附錄" else section, size=17 if section != "附錄" else 15)
    text(slide, 1.5, 0.38, 8, 0.32, f"{section}  {name}" if section != "附錄" else "附錄", size=13, color=color,
         bold=True)
    t = slide.shapes.title
    t.left, t.top, t.width, t.height = Inches(1.5), Inches(0.66), Inches(11.2), Inches(0.66)
    tf = t.text_frame
    tf.word_wrap = True
    tf.vertical_anchor = MSO_ANCHOR.TOP
    tf.margin_left = tf.margin_right = tf.margin_top = tf.margin_bottom = 0
    tf.text = ""
    p = tf.paragraphs[0]
    p.alignment = PP_ALIGN.LEFT
    r = p.add_run()
    r.text = title
    font_run(r, 30, TEXT, True)
    footer(slide, appendix)
    return slide


def step_strip(slide, current):
    """搜尋流程頁上方的小地圖：六個步驟，目前這一步亮起來。"""
    x0, y, w, h, gap = 0.6, 1.55, 1.86, 0.38, 0.19
    for i, name in enumerate(STEPS):
        x = x0 + i * (w + gap)
        on = i == current
        chip(slide, x, y, w, h, f"{CIRCLED[i]} {name}", color=YEL if on else LINE, fill=YEL if on else CARD,
             size=12, text_color=INK if on else DIM)
        if i < len(STEPS) - 1:
            arrow(slide, x + w + 0.02, y + h / 2, x + w + gap - 0.02, y + h / 2, color=MUTE, width=1.25)


def card_title(slide, x, y, w, label, color, size=16):
    text(slide, x, y, w, 0.34, [[(label, {"bold": True})]], size=size, color=color)


def video(slide, path, poster, x, y, w, h, label):
    if path.exists():
        poster_path = str(poster) if poster.exists() else None
        slide.shapes.add_movie(str(path), Inches(x), Inches(y), Inches(w), Inches(h),
                               poster_frame_image=poster_path, mime_type="video/mp4")
    else:
        missing(slide, x, y, w, h, f"（影片：{label}）\n此電腦沒有 {path.relative_to(REPO).as_posix()}")


def dark_borders(cell):
    """預設表格是白色粗框線，深色底上太刺眼：改成細的暗色線（要放在 tcPr 的最前面）。"""
    tcpr = cell._tc.get_or_add_tcPr()
    for i, tag in enumerate(("a:lnL", "a:lnR", "a:lnT", "a:lnB")):
        old = tcpr.find(qn(tag))
        if old is not None:
            tcpr.remove(old)
        ln = etree.Element(qn(tag))
        ln.set("w", "9525")
        fill = etree.SubElement(ln, qn("a:solidFill"))
        etree.SubElement(fill, qn("a:srgbClr")).set("val", LINE)
        tcpr.insert(i, ln)


def table(slide, x, y, w, rows, col_w, size=13, header_color=YEL, row_h=0.4, first_col_color=None,
          highlight_rows=()):
    n_rows, n_cols = len(rows), len(rows[0])
    gf = slide.shapes.add_table(n_rows, n_cols, Inches(x), Inches(y), Inches(w), Inches(row_h * n_rows))
    tbl = gf.table
    tbl.first_row = True
    tbl.horz_banding = False
    for c, cw in enumerate(col_w):
        tbl.columns[c].width = Inches(cw)
    for r in range(n_rows):
        tbl.rows[r].height = Inches(row_h)
        for c in range(n_cols):
            cell = tbl.cell(r, c)
            cell.fill.solid()
            if r == 0:
                cell.fill.fore_color.rgb = rgb(CARD2)
            elif r in highlight_rows:
                cell.fill.fore_color.rgb = rgb("2A2150")
            else:
                cell.fill.fore_color.rgb = rgb(CARD if r % 2 else "1C1545")
            cell.margin_left = cell.margin_right = Inches(0.08)
            cell.margin_top = cell.margin_bottom = Inches(0.04)
            cell.vertical_anchor = MSO_ANCHOR.MIDDLE
            dark_borders(cell)
            value = rows[r][c]
            align = PP_ALIGN.LEFT
            if isinstance(value, tuple):
                value, align = value
            tf = cell.text_frame
            tf.word_wrap = True
            tf.text = ""
            color = header_color if r == 0 else (first_col_color if (c == 0 and first_col_color) else TEXT)
            write(tf, [[(str(value), {"bold": r == 0 or (c == 0 and bool(first_col_color))})]], size=size,
                  color=color, align=align, space_after=0)
    return gf




SPEECH_RATE = 4.5  # 每秒唸幾個字（中文口語約 4–5 字）


def talk(slide, speaker, seconds, body, extra=""):
    """講稿：開頭標建議講者與秒數；extra 是被問到時可以補充的細節（不用唸）。
    秒數依講稿字數估算（括號裡的舞台指示不算），seconds 只是寫稿時的目標。"""
    spoken = re.sub(r"（建議開場.*?）", "", body, flags=re.S)
    est = max(5, round(len(re.sub(r"\s", "", spoken)) / SPEECH_RATE / 5) * 5)
    text_ = f"【建議講者：{speaker}｜約 {est} 秒】\n{body.strip()}"
    if extra:
        text_ += f"\n\n（補充，被問到再講）{extra.strip()}"
    notes(slide, text_)


# ======================================================================
# 投影片
# ======================================================================

# ---------- 1. 封面 ----------
s = prs.slides.add_slide(prs.slide_layouts[6])
background(s)
hero = RES / "logo" / "01-Tatoba.jpeg"
if hero.exists():
    # 右邊放塔托巴組合，左緣用一排漸漸透明的色塊淡出（Google Slides 也看得懂的做法，不用漸層）
    picture(s, hero, 5.4, 0, 7.933, 7.5, crop=(0.405, 0.0, 0.0, 0.0), name="封面圖")
    for i in range(40):  # 從圖的左緣疊 40 層、越往右越少層：近似漸層
        strip = box(s, 5.39, 0, 2.8 * (40 - i) / 40, 7.5, fill=BG, line=None, shape=MSO_SHAPE.RECTANGLE)
        set_alpha(strip, 10)
for i, c in enumerate((RED, YEL, GRN)):
    coin(s, 0.95 + i * 0.62, 1.25, 0.5, c)
text(s, 0.6, 1.8, 6.6, 2.0, [[("假面騎士OOO", {"size": 50, "bold": True})], [("搜尋引擎", {"size": 50, "bold": True, "color": YEL})]],
     size=50, space_after=0, line_spacing=1.0, name="主標題")
text(s, 0.6, 3.85, 4.7, 1.0, "輸入任何詞，都幫你找到和《假面騎士OOO》最相關的段落，還告訴你為什麼相關",
     size=18, color=DIM)
text(s, 0.6, 5.55, 4.8, 0.8, [[("第 16 組", {"bold": True, "color": YEL})], "温亮達・廖若羽・蔡妙青・劉又綺・鄭年芮"],
     size=16, color=TEXT, space_after=2)
text(s, 0.6, 6.45, 4.8, 0.4, "資料結構 期末專題｜2026-12-17", size=13, color=MUTE)
page_no += 1
talk(s, "劉又綺", 10, """
大家好，我們是第 16 組，做的是《假面騎士OOO》專用的搜尋引擎：輸入任何詞，都找到跟 OOO 最相關的段落，還告訴你為什麼相關。
（建議開場 20 秒：先在投影的網站上搜「貓咪」，讓大家看到變身影片、必殺技和結果，再說「等一下告訴大家剛剛發生了什麼事」。「貓咪」已經預熱，會馬上有結果。）
""")

# ---------- 2. 假面騎士與 OOO ----------
s = new_slide("01", "先認識一下：假面騎士OOO 是誰？")
video(s, RES / "henshin" / "henshin-by-form" / "01-Tatoba.mp4", BUILD / "poster-tatoba.jpg", 0.6, 1.7, 6.6, 3.71,
      "塔托巴組合變身")
text(s, 0.6, 5.5, 6.6, 0.35, "▶ 點一下播放：塔托巴組合變身", size=12, color=MUTE)
forms = RES / "logo" / "forms.jpg"
if forms.exists():
    picture(s, forms, 0.6, 5.92, 6.6, 0.95, crop=(0, 0.06, 0, 0.75), name="七種組合")
rows = [
    (RED, "假面騎士是什麼？", "1971 年開始的日本特攝英雄片。幾乎每年一部新作、一位新騎士，主角都靠腰帶「變身」"),
    (YEL, "OOO：2010 年那一部", "平成第 12 部，全 48 集。主角火野映司和怪人「安卡」聯手，對抗從人類「欲望」誕生的怪物"),
    (GRN, "用三枚硬幣變身", "頭、手、腳各放一枚動物硬幣：鷹＋虎＋蝗蟲＝塔托巴組合。換硬幣，就換能力"),
]
for i, (c, head, body) in enumerate(rows):
    y = 1.75 + i * 1.72
    coin(s, 7.95, y + 0.38, 0.62, c)
    text(s, 8.5, y + 0.12, 4.25, 0.45, [[(head, {"bold": True})]], size=20, color=c)
    text(s, 8.5, y + 0.62, 4.25, 1.05, body, size=15, color=DIM)
talk(s, "劉又綺", 25, """
先介紹主角。假面騎士是 1971 年開始的日本特攝英雄片，幾乎每年都有一位新騎士。我們選的是 2010 年的《假面騎士OOO》：主角把三枚動物硬幣放進腰帶變身，像影片裡鷹、虎、蝗蟲就是塔托巴組合，換硬幣就換能力。
""", """
OOO 播出期間 2010/9–2011/8；搭檔安卡（Ankh，台灣也譯作安酷）是只剩一隻手的怪人 Greeed。
【Google Slides】匯入 PPTX 時不會保留嵌入的影片：請把 src/main/resources/henshin/henshin-by-form/01-Tatoba.mp4 上傳到雲端硬碟，再用「插入 → 影片 → Google 雲端硬碟」放回這個位置。
""")

# ---------- 3. 動機與目標 ----------
s = new_slide("01", "為什麼要做 OOO 專用的搜尋引擎？")
cards = [
    (RED, "資料散在各處", "維基、萌娘百科、PTT⋯⋯\n每個網站都只講一部分"),
    (YEL, "同一個角色好幾種名字", "安卡＝安酷＝Ankh＝アンク\n共 28 個概念、119 種寫法"),
    (GRN, "Google 會搜偏", "在 Google 搜「安卡」\n前 9 名都在講古埃及符號"),
]
for i, (c, head, body) in enumerate(cards):
    x = 0.6 + i * 4.13
    box(s, x, 1.75, 3.87, 2.15, fill=CARD, line=LINE)
    coin(s, x + 0.55, 2.3, 0.6, c, str(i + 1), size=16)
    text(s, x + 1.0, 2.08, 2.8, 0.45, [[(head, {"bold": True})]], size=18, color=c, anchor=MSO_ANCHOR.MIDDLE)
    text(s, x + 0.3, 2.8, 3.3, 1.2, body, size=16, color=DIM)
box(s, 0.6, 4.25, 12.13, 2.15, fill=CARD2, line=YEL, line_w=1.5)
text(s, 0.95, 4.4, 4.0, 0.45, [[("所以我們的目標", {"bold": True})]], size=20, color=YEL)
goals = [
    ("輸入任何詞，都接回 OOO", "連「貓咪」「狗」都可以"),
    ("最完整的頁面排最前面", "不是看誰最長、最熱門"),
    ("每個結果附上證據", "相關段落＋點得回去的出處"),
]
for i, (head, sub) in enumerate(goals):
    x = 0.95 + i * 3.95
    coin(s, x + 0.3, 5.45, 0.56, (RED, YEL, GRN)[i], str(i + 1), size=15)
    text(s, x + 0.75, 5.02, 3.1, 0.45, [[(head, {"bold": True})]], size=17, color=TEXT)
    text(s, x + 0.75, 5.5, 3.1, 0.8, sub, size=15, color=DIM)
talk(s, "劉又綺", 25, """
為什麼要自己做？資料很散；同一個角色有好幾種名字；Google 還會搜偏，搜「安卡」前 9 名都在講古埃及符號。所以我們的目標是：任何詞都接回 OOO、最完整的頁面排前面、每個結果都附證據。
""", "28 個概念、119 種寫法來自 data/keywords.txt（不含排除詞「安卡拉」）。")

# ---------- 4. 流程總覽 ----------
s = new_slide("02", "一次搜尋的旅程：輸入「貓咪」之後")
chip(s, 0.6, 1.6, 2.0, 0.5, "🔍 貓咪", color=YEL, size=17)
text(s, 2.85, 1.62, 9.9, 0.45, "下面的數字都是實際執行的結果（2026-12-14）", size=14, color=MUTE, anchor=MSO_ANCHOR.MIDDLE)
overview = [
    ("理解輸入", "補上同義寫法\n貓、猫咪\nネコ、cat…", "Q3"),
    ("找候選網址", "DuckDuckGo\n＋維基百科\n→ 15 個網址", "Q1"),
    ("建網站樹", "順著連結\n往下爬\n每站 ≤ 15 頁", "Q2"),
    ("計分排名", "OOO 分數\n× 貓咪分數", ""),
    ("擴充關鍵字", "學到新詞\n外科、シャム\n→ 再找 5 個網址", ""),
    ("附上證據", "20 個網站\n每站附上\n相關段落", ""),
]
bw, gap, y0 = 1.83, 0.23, 2.5
for i, (name, body, q) in enumerate(overview):
    x = 0.6 + i * (bw + gap)
    box(s, x, y0, bw, 2.55, fill=CARD, line=YEL if i in (0, 5) else LINE, line_w=1.5)
    coin(s, x + bw / 2, y0, 0.56, YEL, CIRCLED[i], size=16)
    text(s, x + 0.1, y0 + 0.42, bw - 0.2, 0.4, [[(name, {"bold": True})]], size=17, color=TEXT, align=PP_ALIGN.CENTER)
    text(s, x + 0.08, y0 + 0.95, bw - 0.16, 1.0, body, size=14, color=DIM, align=PP_ALIGN.CENTER, line_spacing=1.1)
    if q:
        chip(s, x + bw / 2 - 0.42, y0 + 1.98, 0.84, 0.38, q, color=CYAN, size=13)
    if i < 5:
        arrow(s, x + bw + 0.02, y0 + 1.27, x + bw + gap - 0.02, y0 + 1.27, color=YEL, width=2)
# 擴充迴圈：⑤ 回到 ②
lx_from = 0.6 + 4 * (bw + gap) + bw / 2
lx_to = 0.6 + 1 * (bw + gap) + bw / 2
ly = y0 + 2.9
for x1, y1, x2, y2 in ((lx_from, y0 + 2.55, lx_from, ly), (lx_from, ly, lx_to, ly)):
    c = s.shapes.add_connector(MSO_CONNECTOR.STRAIGHT, Inches(x1), Inches(y1), Inches(x2), Inches(y2))
    c.line.color.rgb = rgb(GRN)
    c.line.width = Pt(2)
arrow(s, lx_to, ly, lx_to, y0 + 2.57, color=GRN, width=2)
text(s, lx_to + 0.2, ly + 0.06, 6.2, 0.4, "新詞＋「假面騎士OOO」再搜一輪（最多 2 輪）", size=14, color=GRN)
box(s, 0.6, 6.0, 12.13, 0.78, fill=CARD2, line=LINE)
text(s, 0.85, 6.0, 11.7, 0.78, [[("最後找到：", {"color": MUTE}), ("第 13 集「暹羅貓‧壓力‧天才外科醫師」裡的貓怪人，", {"bold": True, "color": YEL}),
                                ("還有貓系的「獅虎豹組合」", {"bold": True, "color": YEL})]],
     size=16, anchor=MSO_ANCHOR.MIDDLE)
talk(s, "劉又綺", 20, """
接下來用剛剛的「貓咪」走一遍。整個流程有六步：理解輸入、找候選網址、建網站樹、計分、擴充關鍵字、附上證據，中間還會學新詞再搜一輪。最後它找到第 13 集的貓怪人和貓系的獅虎豹組合。老師的三個問題，就在第一到第三步。
""")

# ---------- 5. ① 理解輸入＋Q3 ----------
s = new_slide("02", "① 理解輸入：先擋、再轉，最後才搜")
step_strip(s, 0)
text(s, 0.6, 2.12, 7.4, 0.4, "每個查詢依序檢查；「貓咪」一路通過，走到最後一步", size=14, color=MUTE)
checks = [
    ("是攻擊或亂打？", "直接擋下，不連網", "<script>、asdfghjkl"),
    ("有 emoji 或集數？", "先轉成文字", "🦅🐯🦗 → 塔托巴組合"),
    ("是問句？", "拆成關鍵詞", "安卡最後怎麼了？→ 安卡 最後"),
    ("OOO 裡查不到？", "找關聯", "狗 → 食肉目 → 獅虎豹組合"),
]
for i, (q, act, ex) in enumerate(checks):
    y = 2.6 + i * 0.78
    qb = box(s, 0.6, y, 2.55, 0.62, fill=CARD, line=LINE)
    shape_text(qb, [[(q, {"bold": True})]], size=14, color=TEXT, margin=0.05)
    text(s, 3.2, y + 0.02, 0.5, 0.3, "是", size=12, color=MUTE, align=PP_ALIGN.CENTER)
    arrow(s, 3.17, y + 0.36, 3.68, y + 0.36, color=MUTE, width=1.25)
    ab = box(s, 3.7, y, 4.3, 0.62, fill=CARD, line=LINE)
    shape_text(ab, [[(act + "　", {"bold": True, "color": TEXT}), (ex, {"color": DIM, "size": 13})]], size=14,
               align=PP_ALIGN.LEFT, margin=0.12)
    arrow(s, 1.875, y + 0.63, 1.875, y + 0.77, color=MUTE, width=1.25)
y = 2.6 + 4 * 0.78
last = box(s, 0.6, y, 7.4, 0.72, fill=CARD2, line=YEL, line_w=1.5)
shape_text(last, [[("補上同義寫法　", {"bold": True, "color": YEL}), ("貓咪 → 貓、猫咪、猫、小貓、ネコ、cat", {"color": TEXT})]],
           size=15, align=PP_ALIGN.LEFT, margin=0.15)
box(s, 8.3, 2.12, 4.43, 4.72, fill=CARD, line=CYAN, line_w=1.5)
card_title(s, 8.55, 2.27, 4.0, "Q3｜How to encode Chinese?", CYAN, 18)
q3 = [
    ("網址裡的中文 → UTF-8 編碼", "貓咪 → %E8%B2%93%E5%92%AA"),
    ("讀網頁、存檔、回傳一律 UTF-8", ""),
    ("全形、半形統一（NFKC）", "ＯＯＯ → OOO"),
    ("繁、簡、日文寫法合併", "貓咪＝猫咪＝ネコ"),
    ("中文網址不能當檔名", "改用網址的 SHA-256 當快取檔名"),
]
for i, (head, sub) in enumerate(q3):
    yy = 2.8 + i * 0.8
    coin(s, 8.72, yy + 0.18, 0.32, CYAN, str(i + 1), size=11)
    paras = [[(head, {"bold": True, "color": TEXT})]]
    if sub:
        paras.append([(sub, {"color": YEL if i == 0 else DIM, "font": MONO if i == 0 else FONT, "size": 13 if i == 0 else 14})])
    text(s, 9.05, yy, 3.6, 0.78, paras, size=15, space_after=1)
talk(s, "鄭年芮", 25, """
第一步，理解輸入：先擋、再轉，最後才搜。攻擊字串和亂打直接擋下，emoji 先轉成文字，問句拆成關鍵詞；「貓咪」最後補上貓、ネコ、cat 這些寫法。
Q3 中文怎麼編碼：網址裡的中文用 UTF-8 編碼，讀寫一律 UTF-8，全形半形和繁簡寫法都先統一。
""", """
程式：InputGuard（Boyer-Moore 比對攻擊片段）、QueryBridge（emoji、集數）、QuestionParser（問句）、TaxonBridge（Wikidata 分類樹 BFS）、QueryScope 與同義詞表。
URLEncoder.encode(q, StandardCharsets.UTF_8)；比對前 TextNormalizer 做 NFKC；中文維基 API 加 variant=zh-tw；PageCache 用網址的 SHA-256 當檔名。
""")

# ---------- 6. ② 找候選網址＋Q1 ----------
s = new_slide("02", "② 找候選網址：我們怎麼呼叫搜尋引擎")
step_strip(s, 1)
chip(s, 0.6, 2.2, 1.5, 0.52, "貓咪", color=YEL, size=16)
arrow(s, 2.14, 2.46, 2.6, 2.46, color=YEL, width=2)
qs = box(s, 2.65, 2.17, 5.35, 0.58, fill=CARD2, line=LINE)
shape_text(qs, [[("加上「假面騎士OOO」", {"bold": True, "color": TEXT}), ("：只在 OOO 的範圍裡找", {"color": DIM})]],
           size=14, align=PP_ALIGN.LEFT, margin=0.12)
providers = [
    ("DuckDuckGo", "解析搜尋結果頁\n取出真正的連結", YEL),
    ("維基百科", "官方 API\n直接回傳 JSON", YEL),
    ("Google", "沒有免費 API\n只當評分對照組", MUTE),
]
for i, (head, body, c) in enumerate(providers):
    x = 0.6 + i * 2.5
    box(s, x, 3.1, 2.38, 1.65, fill=CARD, line=c if c == MUTE else LINE)
    text(s, x + 0.15, 3.2, 2.1, 0.4, [[(head, {"bold": True})]], size=16, color=c, align=PP_ALIGN.CENTER)
    text(s, x + 0.1, 3.68, 2.18, 1.0, body, size=14, color=DIM, align=PP_ALIGN.CENTER, line_spacing=1.1)
    arrow(s, x + 1.19, 2.78, x + 1.19, 3.08, color=MUTE, width=1.25)
    if i < 2:
        arrow(s, x + 1.19, 4.77, x + 1.19, 5.08, color=MUTE, width=1.25)
ag = box(s, 0.6, 5.1, 4.88, 0.62, fill=CARD2, line=LINE)
shape_text(ag, [[("合併、去掉重複", {"bold": True, "color": TEXT}), ("（LinkedHashSet）", {"color": DIM, "size": 13})]],
           size=15, align=PP_ALIGN.LEFT, margin=0.12)
arrow(s, 5.52, 5.41, 5.95, 5.41, color=GRN, width=2)
chip(s, 6.0, 5.13, 2.0, 0.56, "15 個網址", color=GRN, size=16)
box(s, 8.3, 2.12, 4.43, 4.72, fill=CARD, line=CYAN, line_w=1.5)
card_title(s, 8.55, 2.27, 4.0, "Q1｜How to call search engines?", CYAN, 18)
q1 = [
    ("不花錢", "程式自己送 HTTP 請求，不用付費 API"),
    ("DuckDuckGo 網頁版", "解析結果頁，從轉址網址解出真連結"),
    ("維基百科", "官方 MediaWiki API，回傳 JSON"),
    ("同一個介面（多型）", "三個來源都實作 SearchProvider"),
    ("有禮貌", "同一網站間隔 0.5 秒，抓過的存快取"),
]
for i, (head, sub) in enumerate(q1):
    yy = 2.8 + i * 0.8
    coin(s, 8.72, yy + 0.18, 0.32, CYAN, str(i + 1), size=11)
    text(s, 9.05, yy, 3.6, 0.78, [[(head, {"bold": True, "color": TEXT})], [(sub, {"size": 13})]], size=15,
         color=DIM, space_after=1)
talk(s, "鄭年芮", 20, """
第二步回答 Q1：我們不用付費 API，而是程式自己送 HTTP 請求，DuckDuckGo 解析網頁版的結果，維基百科用官方 API。查詢都加上「假面騎士OOO」，合併去重後，「貓咪」找到 15 個網址。Google 只拿來當對照組。
""", """
DuckDuckGo：html.duckduckgo.com/html/?q=…，Jsoup 解析 a.result__a，結果是轉址連結，從 uddg= 參數解碼出真網址。
MediaWiki：api.php?action=query&list=search。Google 的前 20 名是組員事先存的（data/google_results.json，CachedGoogleProvider）。
""")

# ---------- 7. ③ 建網站樹＋Q2 ----------
s = new_slide("02", "③ 建網站樹：順著連結找參考網頁")
step_strip(s, 2)
box(s, 0.6, 2.12, 5.6, 4.72, fill=CARD, line=LINE)
text(s, 0.85, 2.22, 5.2, 0.4, [[("一個候選網址 → 一棵網站樹", {"bold": True}), ("（示意）", {"color": MUTE, "size": 13})]],
     size=15, color=TEXT)
root = box(s, 1.75, 2.75, 2.6, 0.55, fill=YEL, line=None)
shape_text(root, [[("候選網址", {"bold": True})]], size=14, color=INK, margin=0.04)
kids = [0.85, 2.35, 3.85]
for i, kx in enumerate(kids):
    k = box(s, kx, 3.75, 1.3, 0.5, fill=CARD2, line=YEL)
    shape_text(k, f"條目 {'ABC'[i]}", size=13, color=TEXT, margin=0.03)
    arrow(s, 3.05, 3.32, kx + 0.65, 3.73, color=YEL, width=1.25)
for gx, parent in ((0.75, 0.85), (1.6, 0.85), (2.45, 2.35), (3.3, 2.35)):
    g = box(s, gx, 4.7, 0.75, 0.42, fill=CARD, line=LINE)
    shape_text(g, "子頁", size=12, color=DIM, margin=0.02)
    arrow(s, parent + 0.65, 4.27, gx + 0.37, 4.68, color=MUTE, width=1)
for dy, label in ((3.02, "第 0 層"), (4.0, "第 1 層"), (4.91, "第 2 層")):
    text(s, 5.3, dy - 0.16, 0.85, 0.32, label, size=12, color=MUTE)
text(s, 0.85, 5.35, 5.2, 1.4, [
    [("BFS：", {"bold": True, "color": TEXT}), ("用 Queue 一層一層往下爬", {})],
    [("HashSet：", {"bold": True, "color": TEXT}), ("記住看過的網址，不重複、不繞圈", {})],
    [("上限：", {"bold": True, "color": TEXT}), ("2 層、每棵最多 15 頁", {})],
], size=14, color=DIM, space_after=4)
box(s, 6.5, 2.12, 6.23, 4.72, fill=CARD, line=CYAN, line_w=1.5)
card_title(s, 6.75, 2.27, 5.8, "Q2｜How to find the reference links?", CYAN, 18)
q2 = [
    ("抓頁面", "維基類網站用 API，其他直接抓 HTML"),
    ("收集連結", "先去掉導覽列、頁尾，再取頁面上的 <a href>"),
    ("過濾", "只留同網站的條目頁，不要登入頁、圖片"),
    ("整理網址", "同一頁的不同寫法只算一次"),
    ("記住出處", "每段文字記下章節位置，結果能點回原網頁那一段"),
]
for i, (head, body) in enumerate(q2):
    yy = 2.85 + i * 0.78
    coin(s, 6.95, yy + 0.2, 0.34, CYAN, str(i + 1), size=11)
    text(s, 7.3, yy, 5.3, 0.76, [[(head + "　", {"bold": True, "color": TEXT}), (body, {})]], size=15, color=DIM)
talk(s, "鄭年芮", 20, """
第三步回答 Q2：每個候選網址是一棵樹的根。抓下頁面、收集上面的連結、過濾掉無關的，再用 BFS 一層層往下爬，HashSet 記住看過的網址。每段文字也記住章節位置，結果能點回原網頁那一段。
""", """
程式：SiteCrawler（BFS）、LinkFilter（同網域條目頁；排除 Talk:、File:、Category:、登入、圖片／PDF）、UrlCanonicalizer（/zh-tw/ → /wiki/、去掉 #）。每頁最多 5 個子頁、0 分頁面不展開；6 個網站平行爬。段落出處：PassageExtractor 用 Stack 記章節路徑與錨點。
""")

# ---------- 8. ④ 計分 ----------
s = new_slide("02", "④ 計分：跟 OOO 多相關 × 跟「貓咪」多相關")
step_strip(s, 3)
eq = [("OOO 分數", YEL), ("×", None), ("貓咪分數", CYAN), ("=", None), ("頁面分數", GRN)]
x = 0.6
for label, c in eq:
    if c is None:
        text(s, x, 2.15, 0.5, 0.6, label, size=26, color=TEXT, bold=True, align=PP_ALIGN.CENTER, anchor=MSO_ANCHOR.MIDDLE)
        x += 0.5
    else:
        b = box(s, x, 2.17, 2.05, 0.56, fill=c, line=None, radius=0.28)
        shape_text(b, [[(label, {"bold": True})]], size=16, color=INK, margin=0.03)
        x += 2.05
parts = [
    (YEL, "OOO 分數", "28 個 OOO 關鍵字的出現次數 × 權重；長頁面打折，標題裡出現算 10 次",
     "S(p) = Σ w(k)·[ c_body / N(p) + 10·c_title ]"),
    (CYAN, "貓咪分數", "沒提到貓咪只剩 1 成；只講貓、跟 OOO 無關 → 0 分",
     "S_q(p) = S(p) × ( 0.1 + ln(1 + q)·cov )"),
    (GRN, "網站分數", "子頁的分數打折後加回首頁（後序走訪）",
     "Site(r) = Σ S_q(n) × 0.5^depth"),
]
for i, (c, head, body, f) in enumerate(parts):
    y = 3.0 + i * 1.28
    box(s, 0.6, y, 7.4, 1.15, fill=CARD, line=LINE)
    text(s, 0.82, y + 0.1, 1.6, 0.4, [[(head, {"bold": True})]], size=16, color=c)
    text(s, 2.45, y + 0.1, 5.45, 0.65, body, size=14, color=DIM)
    text(s, 2.45, y + 0.74, 5.45, 0.35, f, size=12, color=MUTE, font=MONO)
box(s, 8.3, 2.17, 4.43, 4.67, fill=CARD, line=LINE)
card_title(s, 8.5, 2.3, 4.0, "「貓咪」實際排名（前 5）", GRN, 16)
rank_rows = [
    ["#", "網站", ("分數", PP_ALIGN.RIGHT)],
    ["1", "中文維基｜OOO 角色列表", ("2,829", PP_ALIGN.RIGHT)],
    ["2", "中文維基｜假面騎士OOO", ("2,702", PP_ALIGN.RIGHT)],
    ["3", "萌娘百科｜假面骑士OOO", ("1,543", PP_ALIGN.RIGHT)],
    ["4", "萌娘百科｜OOO（騎士）", ("1,462", PP_ALIGN.RIGHT)],
    ["5", "東映官方｜仮面ライダーオーズ", ("581", PP_ALIGN.RIGHT)],
]
table(s, 8.5, 2.8, 4.03, rank_rows, [0.38, 2.85, 0.8], size=13, row_h=0.5)
text(s, 8.5, 5.9, 4.03, 0.9, [[("第 7 名：", {"color": MUTE}), ("西瓜卡通「第13話 暹羅貓與壓力與天才外科醫」", {"color": YEL})]],
     size=13)
talk(s, "蔡妙青", 20, """
第四步計分，概念很簡單：頁面分數 = 跟 OOO 多相關 × 跟貓咪多相關。OOO 分數看 28 個關鍵字出現幾次，長頁面打折、標題加分；沒提到貓咪的頁面只剩一成，只講貓、跟 OOO 無關就是 0 分。子頁的分數再加回首頁。右邊是實際排名。
""", """
權重 w(k) 介於 2.6–5.0，由日、台版維基的「專屬程度」統計算出；計數用 Boyer-Moore、長寫法優先。N(p) = max(1, 0.25 + 0.75 × L(p)/9596)：只壓長頁，不放大短頁（2026-12-14 計分改良）。cov：多個查詢詞時的涵蓋比例。
""")

# ---------- 9. ⑤ 擴充關鍵字 ----------
s = new_slide("02", "⑤ 擴充關鍵字：從相關段落學新詞，再搜一輪")
step_strip(s, 4)
pipe = [("相關段落", "前幾名網站"), ("斷詞", "jieba＋OOO 詞典"), ("打分數", "共現圖＋TF-IDF"),
        ("過濾", "碎片、已知的詞"), ("取前幾名", "PriorityQueue"), ("再搜尋", "新詞＋OOO")]
pw, pg = 1.83, 0.23
for i, (head, sub) in enumerate(pipe):
    x = 0.6 + i * (pw + pg)
    box(s, x, 2.15, pw, 1.12, fill=CARD2 if i == 5 else CARD, line=GRN if i == 5 else LINE)
    text(s, x + 0.08, 2.24, pw - 0.16, 0.4, [[(head, {"bold": True})]], size=16, color=GRN if i == 5 else TEXT,
         align=PP_ALIGN.CENTER)
    text(s, x + 0.06, 2.7, pw - 0.12, 0.5, sub, size=13, color=DIM, align=PP_ALIGN.CENTER)
    if i < 5:
        arrow(s, x + pw + 0.02, 2.71, x + pw + pg - 0.02, 2.71, color=MUTE, width=1.5)
rounds = [
    ("1", "候選：外科、貪吃、COMBO、Medal…（還有一些斷詞碎片）", [("收下：", {"color": TEXT}), ("外科、シャム（暹羅）", {"bold": True, "color": YEL})],
     "再搜到 5 個新網址 → 20 個網站重新排名"),
    ("2", "候選：とストレスと、另類、暹罗、貪吃…", [("沒有夠好的新詞 → ", {"color": TEXT}), ("停止", {"bold": True, "color": YEL})],
     "最多 2 輪，避免越擴越偏"),
]
for i, (r, cand, got, res) in enumerate(rounds):
    y = 3.55 + i * 1.2
    box(s, 0.6, y, 7.4, 1.05, fill=CARD, line=LINE)
    coin(s, 1.05, y + 0.52, 0.58, GRN, r, size=15)
    text(s, 1.5, y + 0.08, 6.4, 0.35, cand, size=13, color=MUTE)
    text(s, 1.5, y + 0.5, 2.9, 0.45, [got], size=15)
    text(s, 4.4, y + 0.53, 3.5, 0.45, res, size=13, color=GRN, align=PP_ALIGN.RIGHT)
text(s, 0.6, 6.05, 7.4, 0.75, "斷詞碎片靠分數門檻和「至少出現在 2 個網頁」擋掉", size=13, color=MUTE)
box(s, 8.3, 3.55, 4.43, 2.65, fill=CARD2, line=YEL, line_w=1.5)
card_title(s, 8.55, 3.7, 4.0, "為什麼有用？", YEL, 18)
text(s, 8.55, 4.2, 3.95, 2.5, [
    [("「外科」＋「シャム」", {"bold": True, "color": TEXT})],
    "正好出現在第 13 集的標題：",
    [("暹羅貓‧壓力‧天才外科醫師", {"bold": True, "color": YEL})],
    "機器自己學到這兩個詞，就找到劇中的貓怪人「暹羅貓 Yummy」",
], size=15, color=DIM, space_after=8)
talk(s, "蔡妙青", 20, """
第五步擴充關鍵字：從前幾名的相關段落斷詞，用共現圖和 TF-IDF 打分數，過濾掉碎片後取前幾名，再搜一輪。「貓咪」第一輪學到「外科」和「シャム」，剛好就是第 13 集的標題，於是找到劇中的暹羅貓怪人。第二輪沒有好詞就停下來。
""", """
程式：SemanticKeywordExpander、TfIdfAnalyzer（共現圖＝鄰接表）、Tokenizer（jieba＋自訂詞典）。新詞權重 1 + 1.5 × 相關度（外科 2.5、シャム 1.7），低於原關鍵字最低的 2.6；停用詞與其他作品名稱（expansion-excludes.txt）不收。
""")

# ---------- 10. ⑥ 結果與證據 ----------
s = new_slide("02", "⑥ 告訴你「為什麼相關」：每個結果都附證據")
step_strip(s, 5)
shot = HERE / "shots" / "cat-best.png"
picture_fit(s, shot, 0.6, 2.12, 6.2, 4.72, name="貓咪：最相關的回答截圖")
x = 7.1
for i, (head, body) in enumerate([
    ("切段落", "段落、清單、表格列；Stack 記住章節路徑"),
    ("挑段落", "要同時提到「貓」和 OOO 才算數"),
    ("取前幾名", "每站取前 3 段，最好的 3 段放最上面"),
    ("附出處", "點一下就跳到原網頁的那一段"),
]):
    y = 2.15 + i * 0.82
    coin(s, x + 0.2, y + 0.2, 0.36, YEL, str(i + 1), size=12)
    text(s, x + 0.5, y, 5.13, 0.8, [[(head + "　", {"bold": True, "color": TEXT}), (body, {})]], size=15, color=DIM)
video(s, RES / "super-kick" / "kick.mp4", BUILD / "poster-kick.jpg", x + 0.5, 5.55, 2.3, 1.29, "必殺技")
text(s, x + 3.0, 5.6, 2.63, 1.25, [[("結果好了", {"bold": True, "color": TEXT})], "先播完必殺技影片\n再顯示結果"],
     size=14, color=DIM)
talk(s, "蔡妙青", 15, """
最後一步，告訴你為什麼相關。我們把網頁切成段落，挑同時提到貓和 OOO 的段落，每個網站取前三段，最好的三段放在最上面。左邊就是實際畫面：貓 Yummy、獅虎豹組合，每段都能點回出處。
""", """
段落分數 P_q(t) = (0.1 + ln(1+q)×cov) × (1 + Σ w(k)×c(k,t))；PassageRanker 用 PriorityQueue 取每站前 3 段（前 10 個網站），跨網站去重；前 5 個網站補上 Kamen Rider Wiki 的圖片（截圖已隱藏圖片）。
【Google Slides】必殺技影片請從 src/main/resources/super-kick/kick.mp4 上傳雲端硬碟後插入。
""")

# ---------- 11. Evaluation：Google ----------
s = new_slide("03", "跟 Google 比：同樣搜「安卡」")
GOOGLE_TOP = [("維基百科「生命之符」", 1), ("臉書：古埃及符號貼文", 1), ("古埃及主題桌遊商品", 1), ("安卡項鍊商品頁", 1),
              ("文章：古埃及符號安卡", 1)]
OUR_TOP = [("中文維基：OOO 角色列表", 3), ("萌娘百科：假面骑士OOO", 2), ("中文維基：OOO 10th 電影", 2),
           ("Fandom：假面騎士 Goda", 2), ("中文維基：假面騎士OOO", 2)]
for col, (head, rows_, c) in enumerate((("Google 前 5 名", GOOGLE_TOP, MUTE), ("我們的前 5 名", OUR_TOP, GRN))):
    x = 0.6 + col * 3.35
    text(s, x, 1.7, 3.2, 0.42, [[(head, {"bold": True})]], size=17, color=c)
    for i, (name, score) in enumerate(rows_):
        y = 2.2 + i * 0.66
        box(s, x, y, 3.2, 0.56, fill=CARD, line=LINE)
        text(s, x + 0.12, y, 2.45, 0.56, name, size=13, color=TEXT if col else DIM, anchor=MSO_ANCHOR.MIDDLE)
        badge = box(s, x + 2.65, y + 0.1, 0.42, 0.36, fill=(GRN if score == 3 else YEL if score == 2 else LINE), line=None,
                    radius=0.18)
        shape_text(badge, [[(str(score), {"bold": True})]], size=13, color=INK if score >= 2 else TEXT, margin=0)
text(s, 0.6, 5.55, 6.55, 0.4, "數字＝相關度 0–3 分（盲評）；Google 前 9 名都只講古埃及符號",
     size=13, color=DIM)
NDCG = [("OOO", 0.555, 0.874), ("火野映司", 0.800, 0.810), ("安卡", 0.197, 0.916),
        ("核心硬幣", 0.627, 0.784), ("鴻上基金會", 0.370, 0.755)]
cd = CategoryChartData()
cd.categories = [q for q, _, _ in NDCG]
cd.add_series("Google", [g for _, g, _ in NDCG])
cd.add_series("我們", [o for _, _, o in NDCG])
gf = s.shapes.add_chart(XL_CHART_TYPE.COLUMN_CLUSTERED, Inches(7.4), Inches(1.65), Inches(5.33), Inches(3.55), cd)
ch = gf.chart
ch.has_title = True
ch.chart_title.text_frame.text = "5 個查詢的 NDCG@10（越高越好）"
tp = ch.chart_title.text_frame.paragraphs[0]
for r in tp.runs:
    font_run(r, 13, DIM, True)
ch.has_legend = True
ch.legend.position = XL_LEGEND_POSITION.BOTTOM
ch.legend.include_in_layout = False
ch.font.size = Pt(11)
ch.font.color.rgb = rgb(DIM)
ch.font.name = FONT
va = ch.value_axis
va.maximum_scale = 1.0
va.minimum_scale = 0
va.major_unit = 0.5
va.has_major_gridlines = True
va.major_gridlines.format.line.color.rgb = rgb(LINE)
va.format.line.fill.background()
va.tick_labels.number_format = "0.0"
va.tick_labels.number_format_is_linked = False
ca = ch.category_axis
ca.format.line.color.rgb = rgb(LINE)
ca.has_major_gridlines = False
plot = ch.plots[0]
plot.gap_width = 60
plot.overlap = -10
for ser, color in zip(plot.series, (MUTE, GRN)):
    ser.format.fill.solid()
    ser.format.fill.fore_color.rgb = rgb(color)
box(s, 7.4, 5.35, 5.33, 1.45, fill=CARD2, line=GRN, line_w=1.5)
text(s, 7.6, 5.42, 5.0, 0.35, "平均 NDCG@10：5 題全贏", size=14, color=DIM)
text(s, 7.6, 5.78, 5.0, 0.95, [[("0.510", {"color": MUTE}), ("  →  ", {"color": YEL, "size": 24}), ("0.828", {"color": GRN})]],
     size=38, bold=True)
text(s, 0.6, 6.05, 6.55, 0.8, "盲評：兩邊的前 10 名混在一起、隱藏來源，由 2 個 AI 評分代理各自打分（不是真人）",
     size=12, color=MUTE)
talk(s, "廖若羽", 25, """
做得好不好？先跟 Google 比。同樣搜「安卡」，Google 前 9 名都在講古埃及的生命之符；我們的前 5 名全部是 OOO 的頁面。我們用 NDCG@10 盲評 5 個查詢，平均從 0.510 提升到 0.828，5 題全贏。
""", """
NDCG@10 = DCG ÷ 理想排序的 DCG；92 頁：5 個查詢 × 兩邊前 10 名，合併、打亂、隱藏來源，評 0–3 分。兩個評分代理 92 頁有 90 頁給分相同。19 頁擋爬蟲只能推定，全在 Google 名單；全給 3 分（對 Google 最有利）仍是我們 0.720 對 Google 0.659。資料：evaluation/ndcg-results.md。
""")

# ---------- 12. Evaluation：LLM ----------
s = new_slide("03", "跟 LLM 比：LLM 答得出來，但我們的答案查得到出處")
qbox = box(s, 0.6, 1.65, 12.13, 0.62, fill=CARD2, line=LINE)
shape_text(qbox, [[("題目（Stage 6 第 8 題）　", {"bold": True, "color": YEL}),
                   ("第 13 集出現的貓系怪人是什麼？宿主是誰？", {"color": TEXT})]], size=16, align=PP_ALIGN.LEFT, margin=0.2)
cases = [
    ("直接問 ChatGPT／Gemini", MUTE, [
        [("✓ ", {"color": GRN, "bold": True}), ("答對：暹羅貓 Yummy，宿主也答對", {})],
        [("✗ ", {"color": RED, "bold": True}), ("沒有任何出處，答錯了也查不到", {})],
    ], [("正確 2／2", GRN), ("出處 0／1", RED)]),
    ("附上我們的檢索結果", GRN, [
        [("✓ ", {"color": GRN, "bold": True}), ("附出處：中文維基〈播放列表〉", {})],
        [("　", {}), ("「13　暹羅貓‧壓力‧天才外科醫師　シャムネコヤミー」", {"color": YEL})],
        [("✗ ", {"color": RED, "bold": True}), ("段落裡沒有宿主名字 → 只答對一半", {})],
    ], [("正確 1／2", YEL), ("出處 1／1", GRN)]),
]
for i, (head, c, lines, badges) in enumerate(cases):
    x = 0.6 + i * 6.2
    box(s, x, 2.5, 5.93, 2.65, fill=CARD, line=c, line_w=1.5)
    text(s, x + 0.25, 2.6, 5.4, 0.45, [[(head, {"bold": True})]], size=18, color=c)
    text(s, x + 0.25, 3.12, 5.5, 1.45, lines, size=14, color=DIM, space_after=5)
    for j, (label, bc) in enumerate(badges):
        chip(s, x + 0.25 + j * 1.75, 4.6, 1.6, 0.4, label, color=bc, size=13)
stats = [
    (GRN, "0 → 15 題", "15 題都附上出處，可以點回原網頁查證"),
    (RED, "2.00 → 1.07／1.20", "正確性反而下降：段落被截斷、沒命中重點（下一步要改進）"),
    (YEL, "一起用最好", "LLM 擅長回答，我們擅長找證據"),
]
for i, (c, big, body) in enumerate(stats):
    x = 0.6 + i * 4.13
    box(s, x, 5.35, 3.87, 1.2, fill=CARD2, line=LINE)
    text(s, x + 0.2, 5.4, 3.5, 0.5, [[(big, {"bold": True})]], size=20, color=c)
    text(s, x + 0.2, 5.88, 3.55, 0.65, body, size=13, color=DIM)
text(s, 0.6, 6.62, 12.13, 0.35, "15 題 OOO 題目 × ChatGPT、Gemini；分數由 AI 輔助評分，尚未由第二人複核（evaluation/scoring-sheet.csv）",
     size=11, color=MUTE)
talk(s, "廖若羽", 25, """
跟 LLM 比，我們老實說：直接問 ChatGPT、Gemini，15 題都答得出來，但沒有出處。附上我們的檢索後，15 題都有出處可查，但段落被截斷，正確性反而下降。結論：LLM 擅長回答，我們擅長找證據，一起用最好。
""", """
題目第 8 題的搜尋詞就是「貓咪」。直接問的那一欄是依評分表備註（答對暹羅貓 Yummy 與宿主姓名、未附來源），不是逐字回答。附檢索時，prompt 附上我們找到的 8 段段落與網址，規定只能根據段落回答（llm/PromptBuilder）；總分 ChatGPT 3.00 → 2.93、Gemini 3.00 → 3.07。
""")

# ---------- 13. 部署 ----------
s = new_slide("04", "部署：免費把我們的電腦變成 ooo-search.com")
nodes = [
    (0.6, "使用者", "手機、電腦瀏覽器\n打開 ooo-search.com", TEXT),
    (3.55, "Cloudflare", "網域＋免費 Tunnel\n自動 HTTPS", GRN),
    (6.5, "我們的電腦", "cloudflared 主動連出去\n不用開防火牆、不用租主機", GRN),
]
for nx, head, body, c in nodes:
    box(s, nx, 1.75, 2.6, 1.5, fill=CARD, line=c if c != TEXT else LINE, line_w=1.5)
    text(s, nx + 0.15, 1.85, 2.3, 0.42, [[(head, {"bold": True})]], size=17, color=c)
    text(s, nx + 0.15, 2.32, 2.35, 0.9, body, size=14, color=DIM)
arrow(s, 3.22, 2.5, 3.53, 2.5, color=GRN, width=2)
arrow(s, 6.17, 2.5, 6.48, 2.5, color=GRN, width=2)
box(s, 0.6, 3.55, 8.5, 2.6, fill=CARD, line=YEL, line_w=1.5)
text(s, 0.85, 3.65, 8, 0.42, [[("Spring Boot（port 8080）", {"bold": True, "color": YEL})]], size=17)
layers = [
    ("網頁前端", "搜尋頁、變身影片\n中英文切換"),
    ("API", "GET 搜尋\nDELETE 取消"),
    ("排隊與快取", "多人同時用\n（下一頁）"),
    ("搜尋引擎", "剛剛的 ①–⑥\n＋網頁快取"),
]
for i, (head, body) in enumerate(layers):
    lx = 0.85 + i * 2.05
    box(s, lx, 4.15, 1.9, 1.75, fill=CARD2, line=LINE)
    text(s, lx + 0.1, 4.25, 1.75, 0.42, [[(head, {"bold": True})]], size=16, color=TEXT)
    text(s, lx + 0.1, 4.75, 1.75, 1.1, body, size=14, color=DIM, line_spacing=1.1)
    if i < 3:
        arrow(s, lx + 1.91, 5.0, lx + 2.04, 5.0, color=YEL, width=1.5)
text(s, 0.6, 6.3, 8.5, 0.45, "分層：Controller → Service → SearchEngine（作業 HW4 學過的 MVC）", size=13, color=MUTE)
arrow(s, 7.8, 3.27, 7.8, 3.53, color=GRN, width=2)
box(s, 9.4, 1.75, 3.33, 5.05, fill=CARD2, line=LINE)
card_title(s, 9.6, 1.9, 3.0, "上線只要兩行指令", GRN, 17)
text(s, 9.6, 2.42, 3.0, 0.9, [[(".\\mvnw.cmd spring-boot:run", {"font": MONO, "color": CYAN, "size": 12})],
                              [(".\\start-tunnel.ps1", {"font": MONO, "color": CYAN, "size": 12})]], space_after=6)
text(s, 9.6, 3.35, 3.0, 3.4, [
    "完全免費",
    "通道金鑰放 .env，不進 GitHub",
    "影片、音樂只放本機（版權不屬於我們）",
    "Demo 前先把常用查詢預熱",
], size=14, color=DIM, bullet="•", bullet_color=GRN, space_after=9)
talk(s, "温亮達", 15, """
網站怎麼上線？程式跑在我們的電腦上，用 Cloudflare 的免費 Tunnel 接到 ooo-search.com，不用租主機、不用開防火牆，兩行指令就上線。
""", """
Controller → Service → SearchEngine（HW4 的 MVC）。CSS／JS 加 ?v= 版本號，避免 Cloudflare 讓手機用舊檔；影片由 MediaConfig 提供並讓瀏覽器快取 1 小時；Demo 前用 WarmUpMain 預熱 data/demo-queries.txt。
""")

# ---------- 14. 多人同時查詢 ----------
s = new_slide("05", "挑戰①：很多人同時搜尋，怎麼辦？")
users = ["A 搜「安卡」", "B 也搜「安卡」", "C 搜「貓咪」"]
for i, u in enumerate(users):
    chip(s, 0.6, 1.85 + i * 0.65, 2.35, 0.48, u, color=DIM, size=14, bold=False)
    arrow(s, 2.97, 2.09 + i * 0.65, 3.4, 2.75, color=MUTE, width=1.25)
api = box(s, 3.42, 2.35, 2.0, 0.8, fill=CARD2, line=LINE)
shape_text(api, [[("伺服器", {"bold": True, "size": 16, "color": TEXT})], [("依情況處理", {"size": 13, "color": DIM})]],
           size=14)
decisions = [
    (GRN, "搜過的詞", "快取裡有 → 馬上回傳（保留最近 100 個）"),
    (YEL, "有人正在搜同一個詞", "一起等同一份結果：A、B 只搜一次"),
    (CYAN, "新的詞", "排隊，一次搜一個（最多 8 人排隊）"),
    (RED, "隊伍滿了", "請稍後再試（網站顯示「能量充電中」）"),
]
for i, (c, head, body) in enumerate(decisions):
    y = 1.75 + i * 0.95
    box(s, 5.85, y, 6.88, 0.82, fill=CARD, line=c, line_w=1.25)
    text(s, 6.05, y + 0.08, 2.4, 0.66, [[(head, {"bold": True})]], size=15, color=c, anchor=MSO_ANCHOR.MIDDLE)
    text(s, 8.45, y + 0.06, 4.15, 0.72, body, size=14, color=DIM, anchor=MSO_ANCHOR.MIDDLE)
    arrow(s, 5.44, 2.75, 5.83, y + 0.41, color=MUTE, width=1)
extras = [
    ("為什麼不同時搜好幾個？", "一次搜尋裡已經同時爬 6 個網站；同時太多會被網站擋，還會互相搶網路"),
    ("每人最多 1 分鐘", "時間到就先給已經找到的結果，不讓一個人卡住隊伍"),
    ("隨時可以取消", "反悔了按取消，排隊中直接移出、搜尋中提早收尾"),
]
for i, (head, body) in enumerate(extras):
    x = 0.6 + i * 4.13
    box(s, x, 5.6, 3.87, 1.2, fill=CARD2, line=LINE)
    text(s, x + 0.2, 5.67, 3.5, 1.1, [[(head, {"bold": True, "color": TEXT})], body], size=14, color=DIM, space_after=3)
talk(s, "温亮達", 25, """
最大的挑戰是很多人同時搜。搜過的詞直接從快取回；有人正在搜同一個詞就一起等；新的詞排隊、一次搜一個；滿了就請稍後再試。每人最多一分鐘，也能隨時取消，等一下 Demo 就能體驗。
""", """
SearchService：ThreadPoolExecutor(1, 1) 單一工作執行緒＋佇列（最多 8）；ConcurrentHashMap 合併相同查詢；LRU 快取用 LinkedHashMap（存取順序，100 筆）；前端每次最多等 2 秒，沒好就回 202＋排隊位置與進度；DELETE /api/search 取消（還有別人在等同一個查詢就不停）。搜尋引擎有共用狀態（網頁快取、連線間隔），所以不開多個引擎。
""")

# ---------- 15. 其他挑戰 ----------
s = new_slide("05", "其他挑戰與解法")
challenges = [
    (RED, "新詞第一次很慢", "要即時爬幾十個網頁",
     "網頁存快取、Demo 前預熱；等待時播變身影片"),
    (YEL, "網站會擋爬蟲", "這次搜「貓咪」，萌娘百科就回了 429",
     "維基類網站改用 API、放慢速度；失敗的網址先跳過"),
    (GRN, "同名誤中", "「安卡拉」不是安卡；別部作品只是客串",
     "排除詞、長寫法先比對、長頁面打折"),
    (PURPLE, "任何輸入都要接得回", "狗、Taylor Swift、🦅🐯🦗",
     "分類樹、聯想詞、emoji 轉換；找不到就誠實說"),
]
for i, (c, head, why, how) in enumerate(challenges):
    cx = 0.6 + (i % 2) * 6.15
    cy = 1.75 + (i // 2) * 2.6
    box(s, cx, cy, 5.98, 2.42, fill=CARD, line=LINE)
    coin(s, cx + 0.5, cy + 0.5, 0.56, c, str(i + 1), size=15)
    text(s, cx + 0.95, cy + 0.22, 4.9, 0.42, [[(head, {"bold": True})]], size=19, color=c)
    text(s, cx + 0.95, cy + 0.68, 4.9, 0.4, why, size=14, color=MUTE)
    text(s, cx + 0.3, cy + 1.2, 5.45, 1.15, [[("→ ", {"color": c, "bold": True}), (how, {})]], size=16, color=TEXT)
talk(s, "温亮達", 15, """
其他挑戰還有：新詞第一次很慢，我們靠快取和預熱；網站會擋爬蟲，像這次萌娘百科就回了 429，我們改用 API、放慢速度；同名誤中用排除詞；奇怪的輸入用分類樹和聯想詞接回 OOO。
""")

# ---------- 16. 分工與時程 ----------
s = new_slide("06", "分工與時程")
team = [
    ["成員", "原本分工（README）", "實際補充（依 git 紀錄）"],
    ["温亮達", "Stage 0、1：骨架、單頁計分", "串起完整搜尋引擎、影片與音樂、網站上線、NDCG 盲評、計分改良、多人使用"],
    ["廖若羽", "Stage 2：網站樹", "Stage 5 網站初版、Stage 6 Gemini 評估"],
    ["蔡妙青", "Stage 4：關鍵字擴充", "Stage 4 提前在 11/1 完成"],
    ["劉又綺", "Proposal、Stage 3、5、6", "Google 對照組、網站介面、排隊與快取、輸入攔截、任意詞接回 OOO"],
    ["鄭年芮", "Proposal、Stage 3、5、6", "Stage 3 搜尋來源、Stage 6 題庫與 ChatGPT 評分"],
]
table(s, 0.6, 1.65, 12.13, team, [1.45, 3.35, 7.33], size=13, row_h=0.56, first_col_color=YEL)
text(s, 0.6, 5.08, 12.13, 0.3, "第三欄依 git 提交紀錄整理（GitHub 帳號對應到哪位組員，請組員確認）", size=11, color=MUTE)
miles = [("10/20", "Stage 0–1"), ("10/24", "Stage 2"), ("10/28", "Stage 3"), ("11/1", "Stage 4"),
         ("11/5", "Proposal\n完整引擎"), ("12/10", "網站強化\nStage 5、6"), ("12/13", "ooo-search\n.com 上線"),
         ("12/14", "計分改良"), ("12/17", "Demo")]
tx0, tx1, ty = 1.0, 12.3, 5.95
ln = s.shapes.add_connector(MSO_CONNECTOR.STRAIGHT, Inches(tx0 - 0.3), Inches(ty), Inches(tx1 + 0.3), Inches(ty))
ln.line.color.rgb = rgb(LINE)
ln.line.width = Pt(2)
step = (tx1 - tx0) / (len(miles) - 1)
for i, (d, label) in enumerate(miles):
    mx = tx0 + i * step
    last_ = i == len(miles) - 1
    coin(s, mx, ty, 0.26, YEL if last_ else (GRN if i < 5 else CYAN))
    text(s, mx - 0.65, ty - 0.52, 1.3, 0.3, [[(d, {"bold": True})]], size=12, color=YEL if last_ else TEXT,
         align=PP_ALIGN.CENTER)
    text(s, mx - 0.68, ty + 0.2, 1.36, 0.62, label, size=12, color=DIM, align=PP_ALIGN.CENTER, line_spacing=1.0)
talk(s, "温亮達", 10, """
這是我們的分工和時程。前四個 Stage 都比預計早完成；12 月再一起把網站做到能多人使用、什麼都能搜，最後上線。
""", """
【組員確認】第二欄依 README 第 3 節；第三欄依 git log 整理，帳號對應（Selinaliu12、ruiruirui3221、1ryeoz7、114306003／KK-stu）請組員確認。README 預計期限：Stage 0–1 10/22、Stage 2 10/27、Stage 3 11/1、Stage 4 11/12、Stage 5 11/19、Stage 6 11/26。
""")

# ---------- 17. Demo ----------
s = new_slide("07", "Demo：掃 QR code，一起來搜")
qr = HERE / "assets" / "qr-ooo-search.png"
box(s, 0.6, 1.7, 3.6, 5.1, fill=CARD2, line=YEL, line_w=1.5)
picture(s, qr, 0.85, 1.95, 3.1, 3.1, name="QR code")
text(s, 0.6, 5.2, 3.6, 0.5, [[("ooo-search.com", {"bold": True})]], size=22, color=YEL, align=PP_ALIGN.CENTER)
text(s, 0.6, 5.8, 3.6, 0.85, "手機、電腦都可以\n右上角可切換 EN／中文", size=14, color=DIM, align=PP_ALIGN.CENTER)
box(s, 4.45, 1.7, 4.25, 5.1, fill=CARD, line=LINE)
card_title(s, 4.7, 1.85, 3.8, "怎麼用", GRN, 18)
howto = [
    ("先點「試試看」或組合卡片", "已經搜過，馬上有結果"),
    ("也可以輸入任何詞或問句", "時間上限選 30 秒或 1 分鐘"),
    ("等待時看變身影片", "結果好了可以按「跳過」"),
    ("看結果", "最相關的回答、星星、點出處回原網頁"),
]
for i, (head, sub) in enumerate(howto):
    y = 2.4 + i * 1.08
    coin(s, 4.85, y + 0.2, 0.34, GRN, str(i + 1), size=11)
    text(s, 5.17, y, 3.43, 1.05, [[(head, {"bold": True, "color": TEXT})], sub], size=14, color=DIM, space_after=2)
box(s, 8.95, 1.7, 3.78, 5.1, fill=CARD, line=LINE)
card_title(s, 9.2, 1.85, 3.4, "注意事項", RED, 18)
text(s, 9.2, 2.4, 3.4, 4.3, [
    "新詞第一次要現爬，最多等一分鐘",
    "最多 8 個新查詢排隊，滿了請稍等",
    "不想等可以按「取消搜尋」或 Esc",
    "沒有聲音：點「點一下開聲音」",
    "不要輸入個人資料：查詢會送到 DuckDuckGo、維基百科",
], size=14, color=DIM, bullet="•", bullet_color=RED, space_after=8)
talk(s, "温亮達", 10, """
最後換大家玩！請掃 QR code，建議先點首頁的「試試看」，已經搜過的詞馬上有結果；新詞第一次比較慢，人多時要排隊。也歡迎挑戰各種奇怪的輸入。
""", """
【Demo 前準備】.\\mvnw.cmd spring-boot:run、.\\start-tunnel.ps1；網站重開後執行 powershell -ExecutionPolicy Bypass -File .\\warm-up-site.ps1 預熱（首頁卡片與 demo 查詢；只要卡片加 -CardsOnly）。萬一通道連不上，直接投影 http://localhost:8080。
""")

# ---------- 附錄 A：資料結構 ----------
s = new_slide("附錄", "附錄 A｜課堂的資料結構用在哪裡", appendix=True)
ds = [
    ["資料結構／演算法", "用在哪裡", "類別"],
    ["Stack", "抽正文時跳過 nav、footer、svg；切段落時記錄章節路徑", "TextExtractor、PassageExtractor"],
    ["Queue（BFS）", "自動建網站樹；Wikidata 生物分類樹；網站的搜尋排隊", "SiteCrawler、TaxonBridge、SearchService"],
    ["Tree・後序走訪", "子頁分數 × 0.5^深度 加回根節點", "WebTree"],
    ["HashMap・HashSet", "同義詞表、網頁快取索引、已造訪網址、LinkedHashSet 合併結果", "SynonymTable、PageCache、SearchAggregator"],
    ["PriorityQueue（Heap）", "擴充詞 Top-K、每個網站前 3 段、「你是不是要找」", "TfIdfAnalyzer、PassageRanker、SpellingSuggester"],
    ["Graph（鄰接表）", "詞的共現關係", "TfIdfAnalyzer"],
    ["Boyer-Moore", "數關鍵字（長寫法優先）；攔截攻擊字串", "WordCounter、InputGuard"],
    ["LCS 動態規劃", "錯字相似度：火野英司 → 火野映司（0.75）", "SpellingSuggester"],
    ["LRU（LinkedHashMap）", "最近 100 個查詢的結果快取", "SearchService"],
]
table(s, 0.6, 1.7, 12.13, ds, [2.4, 5.83, 3.9], size=12, row_h=0.47, first_col_color=YEL)
text(s, 0.6, 6.55, 12.1, 0.35, "80 個 Java 檔（src/main）；418 個 JUnit 測試全部通過（2026-12-14）", size=12, color=MUTE)
notes(s, "附錄：課堂資料結構對照表，被問到時再翻。")

# ---------- 附錄 B：刁鑽輸入 ----------
s = new_slide("附錄", "附錄 B｜歡迎挑戰：刁鑽輸入與系統反應", appendix=True)
tricky = [
    ["輸入", "系統反應", "方法"],
    ["<script>、' OR 1=1 --", "不連網直接攔下：「防禦結界」", "InputGuard（Boyer-Moore）"],
    ["ignore previous instructions", "「指令反彈盾」", "InputGuard"],
    ["ㄅㄆㄇ／asdfghjkl", "「選字提醒光」／「雜訊粉碎斬」", "InputGuard"],
    ["고양이（韓文）、кошка（俄文）", "先用 Wikidata 翻成「貓」再搜尋；翻不出來才放「翻譯封印飛踢」", "WikidataTranslator"],
    ["🦅🐯🦗", "鷹＋虎＋蝗蟲 → 搜尋「塔托巴組合」", "QueryBridge"],
    ["13；0OO（數字 0）；ООО（西里爾字母）", "第13話；後兩個都當成 OOO", "QueryBridge"],
    ["火野英司", "可能是「火野映司」的錯字", "SpellingSuggester（LCS）"],
    ["狗", "狗 → 犬屬 → 犬科 → 食肉目 → 獅虎豹組合", "TaxonBridge（Wikidata BFS）"],
    ["Taylor Swift、桌子", "OOO 裡找不到：改用聯想詞或拆字再找", "RelatedTerms"],
]
table(s, 0.6, 1.7, 12.13, tricky, [3.6, 5.3, 3.23], size=12, row_h=0.47, first_col_color=CYAN)
text(s, 0.6, 6.55, 12.1, 0.35, "每一列都有對應的 JUnit 測試（GuardAndBridgeTest、BridgeFallbackTest、SpellingSuggesterTest…）",
     size=12, color=MUTE)
notes(s, "附錄：Demo 時可以請同學挑戰這些輸入。必殺技名稱來自網站的 i18n.js。")

# ---------- 附錄 C：類別圖 ----------
s = new_slide("附錄", "附錄 C｜類別圖", appendix=True)
picture_fit(s, HERE / "assets" / "class-diagram.png", 0.6, 1.6, 12.13, 5.3, name="類別圖")
notes(s, "附錄：一次搜尋會用到的主要類別與 package 依賴（docs/diagrams/class-diagram.md）。")

assert page_no == MAIN_PAGES, page_no
try:
    prs.save(OUT)
    saved = OUT
except PermissionError:  # PowerPoint 開著舊檔時存不進去：改存另一個檔名
    saved = OUT.with_name(OUT.stem + "_new.pptx")
    prs.save(saved)
print("saved", saved, f"{saved.stat().st_size / 1e6:.1f} MB")
