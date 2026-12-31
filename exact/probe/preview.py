# The previews of the library (specs/005) as LibreOffice 26.2.7.3 makes them: the first page or slide painted as
# app.folio.exact.edit.SnapshotEngine paints it, a password answered with none, and other spreadsheets saved as xlsx.
#   python3 -u preview.py <folder for the documents and pictures>
import os, sys, time, ctypes as C
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from lok import *
from docx import Document
from docx.enum.section import WD_ORIENT
from openpyxl import Workbook
from openpyxl.styles import Font, PatternFill, Alignment, Border, Side
from pptx import Presentation
from PIL import Image

SIG.update({'paintPartTile': (None, [V, I, I, I, I, I, I, I, I]), 'setDocumentPassword': (None, [S, S]),
            'registerCallback': (None, [V, V]), 'getTileMode': (I, [])})
out = sys.argv[1]
os.makedirs(out, exist_ok=True)
line = 'Съешь ещё этих мягких французских булок, да выпей чаю. '

text = Document()
text.add_heading('Договор поставки № 17', 0)
for i in range(30):
    text.add_paragraph('%d. ' % (i + 1) + line * 3)
table = text.add_table(3, 3)
table.style = 'Table Grid'
text.save(out + '/text.docx')
wide = Document()
s = wide.sections[0]
s.orientation = WD_ORIENT.LANDSCAPE
s.page_width, s.page_height = s.page_height, s.page_width
wide.add_heading('Альбомная страница', 1)
wide.add_paragraph(line * 6)
wide.save(out + '/wide.docx')
Document().save(out + '/empty.docx')

slides = Presentation()
slide = slides.slides.add_slide(slides.slide_layouts[0])
slide.shapes.title.text = 'Отчёт за год'
slide.placeholders[1].text = line
slides.save(out + '/slides.pptx')

book = Workbook()
hidden = book.active
hidden.title = 'Скрытый'
hidden['A1'] = 'не должен быть виден'
hidden.sheet_state = 'hidden'
book.create_sheet('Пустой')
sheet = book.create_sheet('Расходы')
sheet.column_dimensions['D'].width = 24
sheet['D30'], sheet['E30'], sheet['F30'] = 'Статья', 'Сумма', 'Дата'
thin = Side(style='thin')
for cell in sheet[30][3:6]:
    cell.font = Font(bold=True, color='FFFFFF')
    cell.fill = PatternFill('solid', fgColor='4472C4')
    cell.alignment = Alignment(horizontal='center')
    cell.border = Border(bottom=thin)
import datetime
for i in range(1, 2000):
    sheet.cell(30 + i, 4, 'Очень длинное название статьи расходов %d' % i)
    sheet.cell(30 + i, 5, i * 1234.5).number_format = '#,##0.00 [$₽-419]'
    sheet.cell(30 + i, 6, datetime.date(2026, 1, 1) + datetime.timedelta(i)).number_format = 'dd.mm.yyyy'
sheet.merge_cells('D28:F28')
sheet['D28'] = 'Итоги'
book.active = 2
book.save(out + '/sheet.xlsx')

o = start()
o.setOptionalFeatures(3)
password = {'asked': False}


def answer(kind, payload, data):
    if kind in (20, 21):
        password['asked'] = True
        o.setDocumentPassword(payload, None)


keep = CB(answer)
o.registerCallback(C.cast(keep, V), None)


def load(name):
    began = time.time()
    p = o.documentLoadWithOptions('file://' + out + '/' + name, 'Language=ru-RU')
    if not p:
        print(name, 'NOT LOADED', 'password asked' if password['asked'] else o.getError())
        return None
    d = Obj(p, DN)
    d.initializeForRendering('{".uno:SpellOnline":{"type":"boolean","value":"false"}}')
    d.opened = time.time() - began
    return d


def save(d, name, kind, options=''):
    d.saveAs('file://' + out + '/' + name, kind, options)


def picture(name):
    password['asked'] = False
    d = load(name)
    if d is None:
        return
    kind = d.getDocumentType()
    if kind == 1:
        save(d, name + '.xlsx', 'xlsx')
        print(name, 'load %.2f s, spreadsheet, saved as xlsx %d bytes' % (d.opened, os.path.getsize(out + '/' + name + '.xlsx')))
    else:
        x, y = 0, 0
        if kind == 0:
            x, y, w, h = [int(n) for n in d.getPartPageRectangles().split(';')[0].split(',')]
        else:
            a, b = C.c_long(), C.c_long()
            d.getDocumentSize(C.byref(a), C.byref(b))
            w, h = a.value, b.value
        width = 480
        height = max(1, min(width * 2, width * h // w))
        area = min(h, height * w // width)
        pixels = C.create_string_buffer(width * height * 4)
        began = time.time()
        d.paintPartTile(C.cast(pixels, V), 0, 0, width, height, x, y, w, area)
        mode = 'BGRA' if d.getTileMode() == 1 else 'RGBA'
        image = Image.frombuffer('RGBA', (width, height), pixels.raw, 'raw', mode, 0, 1)
        white = Image.new('RGB', (width, height), 'white')
        white.paste(image, mask=image.split()[3])
        white.save(out + '/' + name + '.png')
        ink = sum(1 for p in white.getdata() if min(p) < 240)
        print(name, 'load %.2f s, paint %.2f s, %dx%d twips, %dx%d px, %d pixels of ink' % (d.opened, time.time() - began, w, h, width, height, ink))
    d.destroy()


# The other formats, made by the engine itself
for source, targets in (('text.docx', (('text.doc', 'doc'), ('text.odt', 'odt'), ('text.rtf', 'rtf'))),
                        ('slides.pptx', (('slides.ppt', 'ppt'),)),
                        ('sheet.xlsx', (('sheet.xls', 'xls'), ('sheet.ods', 'ods')))):
    d = load(source)
    for name, kind in targets:
        save(d, name, kind)
    d.destroy()
for source, name, kind in (('text.docx', 'locked.docx', 'docx'), ('text.docx', 'locked.doc', 'doc'),
                           ('sheet.xlsx', 'locked.xlsx', 'xlsx'), ('sheet.xlsx', 'locked.xls', 'xls'),
                           ('slides.pptx', 'locked.ppt', 'ppt'), ('text.docx', 'locked.odt', 'odt')):
    d = load(source)
    save(d, name, kind, ',Password=secretPASSWORDEND')
    d.destroy()
with open(out + '/damaged.docx', 'wb') as f:
    f.write(open(out + '/text.docx', 'rb').read()[:3000])

for name in ('text.docx', 'text.doc', 'text.odt', 'text.rtf', 'wide.docx', 'empty.docx', 'slides.pptx', 'slides.ppt',
             'sheet.xls', 'sheet.ods'):
    picture(name)
for name in ('locked.docx', 'locked.doc'):
    picture(name)
print('memory of this process, MB:', rss())
os._exit(0)
