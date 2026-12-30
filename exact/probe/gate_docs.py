# Makes the documents of the C5 gate, src/debug/assets/edit-gate. Needs python-docx, openpyxl, python-pptx.
#   python gate_docs.py <folder>
import sys
from docx import Document
from docx.shared import Pt
from openpyxl import Workbook
from pptx import Presentation
from pptx.util import Inches

folder = sys.argv[1]
line = 'Съешь ещё этих мягких французских булок, да выпей чаю. '

text = Document()
text.styles['Normal'].font.name = 'Times New Roman'
text.styles['Normal'].font.size = Pt(14)
for chapter in range(1, 21):
    text.add_heading('Глава %d' % chapter, 1)
    for i in range(16):
        paragraph = text.add_paragraph('%d.%d. ' % (chapter, i + 1) + line * 8)
        paragraph.add_run('Жирный конец абзаца.').bold = True
    table = text.add_table(4, 3)
    table.style = 'Table Grid'
    for row in table.rows:
        for cell in row.cells:
            cell.text = 'Ячейка'
text.save(folder + '/text.docx')

book = Workbook()
sheet = book.active
sheet.title = 'Расходы'
sheet.append(['Статья', 'Январь', 'Февраль', 'Март', 'Всего'])
for i in range(2, 3002):
    sheet.append(['Статья %d' % (i - 1), i * 10, i * 11, i * 12, '=SUM(B%d:D%d)' % (i, i)])
sheet.column_dimensions['A'].width = 24
book.create_sheet('Второй')
book.save(folder + '/sheet.xlsx')

slides = Presentation()
slides.slide_width, slides.slide_height = Inches(13.333), Inches(7.5)
for i in range(10):
    slide = slides.slides.add_slide(slides.slide_layouts[1])
    slide.shapes.title.text = 'Слайд %d' % (i + 1)
    slide.placeholders[1].text = 'Первый пункт\nВторой пункт\n' + line
slides.save(folder + '/slides.pptx')
